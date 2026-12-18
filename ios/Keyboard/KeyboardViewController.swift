import HummingCore
import SwiftUI
import UIKit

/// Humming keyboard extension: inserts latest app dictation and routes voice-edit commands via `VoiceEdit`.
final class KeyboardViewController: UIInputViewController {
    private var host: UIHostingController<KeyboardView>?
    private var lastDictationInsert: String?
    private var lastDictationDocument: UUID?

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

    private func makeView() -> KeyboardView {
        KeyboardView(
            dictation: pendingDictation(), showGlobe: needsInputModeSwitchKey, canPaste: hasFullAccess,
            onInsert: { [weak self] s in self?.textDocumentProxy.insertText(s) },
            onBackspace: { [weak self] in self?.textDocumentProxy.deleteBackward() },
            onNextKeyboard: { [weak self] in self?.advanceToNextInputMode() },
            onPaste: { [weak self] in if let s = UIPasteboard.general.string { self?.textDocumentProxy.insertText(s) } },
            onInsertDictation: { [weak self] s in self?.insertDictation(s) }
        )
    }

    private func pendingDictation() -> String {
        let cleaned = SharedStore.latestDictation, spoken = SharedStore.latestUtterance
        return (cleaned.isEmpty && SharedStore.voiceEdit && VoiceEdit.parse(spoken) != nil) ? spoken : cleaned
    }

    private func insertDictation(_ s: String) {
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
