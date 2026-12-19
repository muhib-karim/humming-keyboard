import HummingCore
import SwiftUI
import UIKit

/// Humming keyboard extension: inserts latest app dictation and routes voice-edit commands via `VoiceEdit`.
final class KeyboardViewController: UIInputViewController {
    private var host: UIHostingController<KeyboardView>?
    private var lastDictationInsert: String?
    private var lastDictationDocument: UUID?
    private var undoDismissed = false
    private let autoCorrectSession = AutoCorrectSession()
    private var steadyStrip = SteadyStrip()
    private var currentSuggestions: [String] = []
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

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        refreshSuggestions(before: textDocumentProxy.documentContextBeforeInput ?? "")
        host?.rootView = makeView()
    }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        guard !isApplyingEdit else { return }
        let before = textDocumentProxy.documentContextBeforeInput ?? ""
        autoCorrectSession.syncContext(before)
        refreshSuggestions(before: before)
        host?.rootView = makeView()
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
                self.lastDictationInsert = nil; self.lastDictationDocument = nil; self.undoDismissed = false
                let updated = (self.textDocumentProxy.documentContextBeforeInput ?? "") + s
                self.isApplyingEdit = true
                self.textDocumentProxy.insertText(s)
                self.isApplyingEdit = false
                self.refreshSuggestions(before: updated)
                self.host?.rootView = self.makeView()
            },
            onInsertDictation: { [weak self] s in self?.insertDictation(s) },
            suggestions: currentSuggestions,
            onSelectSuggestion: { [weak self] s in self?.applySuggestion(s) },
            canUndoDictation: canUndoDictation(),
            onUndoDictation: { [weak self] in self?.undoLastDictation() },
            onDismissUndo: { [weak self] in
                guard let self = self else { return }
                self.undoDismissed = true
                self.host?.rootView = self.makeView()
            },
            onMoveCursor: { [weak self] delta in self?.moveCursor(by: delta) },
            onDeleteWord: { [weak self] in self?.applyDeleteWord() },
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

    private func canUndoDictation() -> Bool {
        guard !undoDismissed else { return false }
        let proxy = textDocumentProxy
        let before = proxy.documentContextBeforeInput ?? ""
        let owned = VoiceEdit.ownedInsert(lastDictationInsert, insertDocument: lastDictationDocument, currentDocument: proxy.documentIdentifier)
        return VoiceEdit.undoCount(before: before, lastInsert: owned) > 0
    }

    private func refreshSuggestions(before: String) {
        let hasSelection = !(textDocumentProxy.selectedText ?? "").isEmpty
        guard !hasSelection, let word = AutoCorrectEngine.extractTrailingWord(from: before) else {
            steadyStrip.reset()
            currentSuggestions = []
            return
        }
        currentSuggestions = steadyStrip.update(typedWord: word, customWords: SharedStore.customWords)
    }

    private func applyInsert(_ s: String) {
        let proxy = textDocumentProxy
        if !(proxy.selectedText ?? "").isEmpty {
            autoCorrectSession.invalidatePending()
            lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
            isApplyingEdit = true
            proxy.insertText(s)
            isApplyingEdit = false
            refreshSuggestions(before: proxy.documentContextBeforeInput ?? "")
            host?.rootView = makeView()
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
        for _ in 0..<effect.deleteCount { proxy.deleteBackward() }
        if !effect.insertText.isEmpty { proxy.insertText(effect.insertText) }
        isApplyingEdit = false
        lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
        var updatedBefore = before
        if effect.deleteCount > 0 { updatedBefore.removeLast(min(effect.deleteCount, updatedBefore.count)) }
        updatedBefore += effect.insertText
        refreshSuggestions(before: updatedBefore)
        host?.rootView = makeView()
    }

    private func applyBackspace() {
        let proxy = textDocumentProxy, before = proxy.documentContextBeforeInput ?? ""
        let hasSelection = !(proxy.selectedText ?? "").isEmpty
        let effect = autoCorrectSession.handleBackspace(
            contextBefore: before, hasSelection: hasSelection, documentID: proxy.documentIdentifier,
            cancelOnEraseEnabled: SharedStore.autoCorrect && SharedStore.cancelAutoCorrectOnErase
        )
        isApplyingEdit = true
        for _ in 0..<effect.deleteCount { proxy.deleteBackward() }
        if !effect.insertText.isEmpty { proxy.insertText(effect.insertText) }
        isApplyingEdit = false
        lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
        var updatedBefore = before
        if !hasSelection {
            if effect.deleteCount > 0 { updatedBefore.removeLast(min(effect.deleteCount, updatedBefore.count)) }
            updatedBefore += effect.insertText
        }
        refreshSuggestions(before: updatedBefore)
        host?.rootView = makeView()
    }

    private func applyDeleteWord() {
        let proxy = textDocumentProxy
        if !(proxy.selectedText ?? "").isEmpty {
            autoCorrectSession.invalidatePending()
            lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
            isApplyingEdit = true
            proxy.deleteBackward()
            isApplyingEdit = false
            refreshSuggestions(before: proxy.documentContextBeforeInput ?? "")
            host?.rootView = makeView()
            return
        }
        let before = proxy.documentContextBeforeInput ?? ""
        let count = Self.previousWordDeleteCount(in: before)
        guard count > 0 else { return }
        autoCorrectSession.invalidatePending()
        lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
        isApplyingEdit = true
        for _ in 0..<count { proxy.deleteBackward() }
        isApplyingEdit = false
        let updatedBefore = String(before.dropLast(min(count, before.count)))
        refreshSuggestions(before: updatedBefore)
        host?.rootView = makeView()
    }

    private func moveCursor(by delta: Int) {
        guard delta != 0 else { return }
        autoCorrectSession.invalidatePending()
        lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
        isApplyingEdit = true
        textDocumentProxy.adjustTextPosition(byCharacterOffset: delta)
        isApplyingEdit = false
        refreshSuggestions(before: textDocumentProxy.documentContextBeforeInput ?? "")
        host?.rootView = makeView()
    }

    private func applySuggestion(_ replacement: String) {
        let proxy = textDocumentProxy
        let before = proxy.documentContextBeforeInput ?? ""
        let wordCount = AutoCorrectEngine.extractTrailingWord(from: before)?.count ?? 0
        autoCorrectSession.invalidatePending()
        lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
        isApplyingEdit = true
        for _ in 0..<wordCount { proxy.deleteBackward() }
        proxy.insertText(replacement + " ")
        isApplyingEdit = false
        var updatedBefore = String(before.dropLast(min(wordCount, before.count)))
        updatedBefore += replacement + " "
        refreshSuggestions(before: updatedBefore)
        host?.rootView = makeView()
    }

    private func undoLastDictation() {
        let proxy = textDocumentProxy
        let before = proxy.documentContextBeforeInput ?? ""
        let owned = VoiceEdit.ownedInsert(lastDictationInsert, insertDocument: lastDictationDocument, currentDocument: proxy.documentIdentifier)
        let count = VoiceEdit.undoCount(before: before, lastInsert: owned)
        guard count > 0 else {
            lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
            host?.rootView = makeView()
            return
        }
        autoCorrectSession.invalidatePending()
        isApplyingEdit = true
        for _ in 0..<count { proxy.deleteBackward() }
        isApplyingEdit = false
        lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
        let updatedBefore = String(before.dropLast(min(count, before.count)))
        refreshSuggestions(before: updatedBefore)
        host?.rootView = makeView()
    }

    private func pendingDictation() -> String {
        let cleaned = SharedStore.latestDictation, spoken = SharedStore.latestUtterance
        return (cleaned.isEmpty && SharedStore.voiceEdit && VoiceEdit.parse(spoken) != nil) ? spoken : cleaned
    }

    private func insertDictation(_ s: String) {
        autoCorrectSession.invalidatePending()
        let proxy = textDocumentProxy, before = proxy.documentContextBeforeInput ?? "", spoken = SharedStore.latestUtterance
        if SharedStore.voiceEdit, !spoken.isEmpty, let r = VoiceEdit.voiceCommand(text: before, utterance: spoken, truncated: true) {
            isApplyingEdit = true
            var updatedBefore = before
            if let out = r.outcome {
                let edit = VoiceEdit.fieldEdit(before: before, outcome: out)
                for _ in 0..<edit.deleteCount { proxy.deleteBackward() }
                if !edit.insert.isEmpty { proxy.insertText(edit.insert) }
                updatedBefore = out.text
            } else {
                let owned = VoiceEdit.ownedInsert(lastDictationInsert, insertDocument: lastDictationDocument, currentDocument: proxy.documentIdentifier)
                let undo = VoiceEdit.undoCount(before: before, lastInsert: owned)
                for _ in 0..<undo { proxy.deleteBackward() }
                if undo > 0 { updatedBefore.removeLast(min(undo, updatedBefore.count)) }
            }
            isApplyingEdit = false
            lastDictationInsert = nil; lastDictationDocument = nil; undoDismissed = false
            SharedStore.latestDictation = ""; SharedStore.latestUtterance = ""
            refreshSuggestions(before: updatedBefore)
            host?.rootView = makeView()
            return
        }
        isApplyingEdit = true
        proxy.insertText(s)
        isApplyingEdit = false
        lastDictationInsert = s; lastDictationDocument = proxy.documentIdentifier; undoDismissed = false
        refreshSuggestions(before: before + s)
        host?.rootView = makeView()
    }

    private static func previousWordDeleteCount(in before: String) -> Int {
        guard !before.isEmpty else { return 0 }
        var idx = before.endIndex
        var count = 0
        while idx > before.startIndex {
            let prev = before.index(before: idx)
            let ch = before[prev]
            if ch == " " || ch == "\t" {
                idx = prev
                count += 1
            } else {
                break
            }
        }
        guard idx > before.startIndex else { return count }
        let last = before[before.index(before: idx)]
        if last == "\n" {
            return count > 0 ? count : 1
        }
        let isWord = last.isLetter || last.isNumber || last == "'" || last == "\u{2019}"
        while idx > before.startIndex {
            let prev = before.index(before: idx)
            let ch = before[prev]
            if ch.isWhitespace { break }
            let chWord = ch.isLetter || ch.isNumber || ch == "'" || ch == "\u{2019}"
            if chWord != isWord { break }
            idx = prev
            count += 1
        }
        return count
    }
}
