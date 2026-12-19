import HummingCore
import SwiftUI
import UIKit

/// Humming keyboard extension: inserts latest app dictation and routes voice-edit commands via `VoiceEdit`.
final class KeyboardViewController: UIInputViewController {
    private var host: UIHostingController<KeyboardView>?
    private var lastDictationInsert: String?
    private var lastDictationDocument: UUID?
    private let autoCorrectSession = AutoCorrectSession()
    private var isApplyingEdit = false
    private var handoffNotice: String?

    override func viewDidLoad() {
        super.viewDidLoad()
        let h = UIHostingController(rootView: makeView())
        h.view.translatesAutoresizingMaskIntoConstraints = false
        h.view.backgroundColor = .clear
        addChild(h); view.addSubview(h.view); h.didMove(toParent: self)
        let height = h.view.heightAnchor.constraint(equalToConstant: 270)
        height.priority = .defaultHigh
        NSLayoutConstraint.activate([
            h.view.leadingAnchor.constraint(equalTo: view.leadingAnchor), h.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            h.view.topAnchor.constraint(equalTo: view.topAnchor), h.view.bottomAnchor.constraint(equalTo: view.bottomAnchor), height,
        ])
        host = h
    }

    override func viewWillAppear(_ animated: Bool) { super.viewWillAppear(animated); host?.rootView = makeView() }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        guard !isApplyingEdit else { return }
        autoCorrectSession.syncContext(textDocumentProxy.documentContextBeforeInput ?? "")
    }

    private func makeView() -> KeyboardView {
        KeyboardView(
            dictation: pendingDictation(), showGlobe: needsInputModeSwitchKey, canPaste: hasFullAccess,
            onInsert: { [weak self] s in self?.applyInsert(s) },
            onBackspace: { [weak self] in self?.applyBackspace() },
            onNextKeyboard: { [weak self] in self?.advanceToNextInputMode() },
            onPaste: { [weak self] in
                guard let self = self, let s = UIPasteboard.general.string else { return }
                self.autoCorrectSession.invalidatePending()
                self.textDocumentProxy.insertText(s)
            },
            onInsertDictation: { [weak self] s in self?.insertDictation(s) },
            voiceHandoffNotice: handoffNotice,
            onMicTap: { [weak self] in self?.handleMicTap() },
            onDismissNotice: { [weak self] in self?.showHandoffNotice(nil) }
        )
    }

    private func showHandoffNotice(_ message: String?) {
        handoffNotice = message
        host?.rootView = makeView()
    }

    private func handleMicTap() {
        guard hasFullAccess else {
            showHandoffNotice("Enable Allow Full Access in Settings > Keyboards > Humming for one-tap mic handoff, or dictate in the Humming app.")
            return
        }
        guard let url = URL(string: "humming://dictate") else { return }
        extensionContext?.open(url) { [weak self] opened in
            guard !opened else { return }
            DispatchQueue.main.async {
                guard let self = self else { return }
                if !self.openViaResponderChain(url) {
                    self.showHandoffNotice("Couldn't open Humming automatically. Open the Humming app to dictate.")
                }
            }
        }
    }

    private func openViaResponderChain(_ url: URL) -> Bool {
        let selOptions = NSSelectorFromString("openURL:options:completionHandler:")
        let selLegacy = NSSelectorFromString("openURL:")
        var responder: UIResponder? = self
        while let current = responder {
            if current.responds(to: selOptions) {
                let method = current.method(for: selOptions)
                typealias OpenFn = @convention(c) (AnyObject, Selector, NSURL, NSDictionary, AnyObject?) -> Void
                let open = unsafeBitCast(method, to: OpenFn.self)
                open(current, selOptions, url as NSURL, NSDictionary(), nil)
                return true
            }
            if current.responds(to: selLegacy) {
                _ = current.perform(selLegacy, with: url)
                return true
            }
            responder = current.next
        }
        return false
    }

    private func applyInsert(_ s: String) {
        let proxy = textDocumentProxy
        if !(proxy.selectedText ?? "").isEmpty {
            autoCorrectSession.invalidatePending()
            isApplyingEdit = true
            defer { isApplyingEdit = false }
            proxy.insertText(s)
            return
        }
        let before = proxy.documentContextBeforeInput ?? ""
        let effect = autoCorrectSession.handleInsert(
            s, contextBefore: before, documentID: proxy.documentIdentifier,
            autoCorrectEnabled: SharedStore.autoCorrect,
            cancelOnEraseEnabled: SharedStore.cancelAutoCorrectOnErase,
            customWords: SharedStore.customWords
        )
        isApplyingEdit = true
        defer { isApplyingEdit = false }
        for _ in 0..<effect.deleteCount { proxy.deleteBackward() }
        if !effect.insertText.isEmpty { proxy.insertText(effect.insertText) }
    }

    private func applyBackspace() {
        let proxy = textDocumentProxy, before = proxy.documentContextBeforeInput ?? ""
        let hasSelection = !(proxy.selectedText ?? "").isEmpty
        let effect = autoCorrectSession.handleBackspace(
            contextBefore: before, hasSelection: hasSelection, documentID: proxy.documentIdentifier,
            cancelOnEraseEnabled: SharedStore.autoCorrect && SharedStore.cancelAutoCorrectOnErase
        )
        isApplyingEdit = true
        defer { isApplyingEdit = false }
        for _ in 0..<effect.deleteCount { proxy.deleteBackward() }
        if !effect.insertText.isEmpty { proxy.insertText(effect.insertText) }
    }

    private func pendingDictation() -> String {
        let cleaned = SharedStore.latestDictation, spoken = SharedStore.latestUtterance
        return (cleaned.isEmpty && SharedStore.voiceEdit && VoiceEdit.parse(spoken) != nil) ? spoken : cleaned
    }

    private func insertDictation(_ s: String) {
        autoCorrectSession.invalidatePending()
        let proxy = textDocumentProxy, before = proxy.documentContextBeforeInput ?? "", spoken = SharedStore.latestUtterance
        if SharedStore.voiceEdit, !spoken.isEmpty, let r = VoiceEdit.voiceCommand(text: before, utterance: spoken, truncated: true) {
            if let out = r.outcome {
                let edit = VoiceEdit.fieldEdit(before: before, outcome: out)
                for _ in 0..<edit.deleteCount { proxy.deleteBackward() }
                if !edit.insert.isEmpty { proxy.insertText(edit.insert) }
            } else {
                let owned = VoiceEdit.ownedInsert(lastDictationInsert, insertDocument: lastDictationDocument, currentDocument: proxy.documentIdentifier)
                for _ in 0..<VoiceEdit.undoCount(before: before, lastInsert: owned) { proxy.deleteBackward() }
            }
            lastDictationInsert = nil; lastDictationDocument = nil; SharedStore.latestUtterance = ""
            return
        }
        proxy.insertText(s); lastDictationInsert = s; lastDictationDocument = proxy.documentIdentifier
    }
}
