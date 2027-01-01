import HummingCore
import SwiftUI
import UIKit

struct KeyboardTab: View {
    @EnvironmentObject var dictation: Dictation
    @EnvironmentObject var settings: AppSettings
    @State private var tryText = ""
    @State private var cursorOffset = 0
    @State private var autoCorrectSession = AutoCorrectSession()
    @State private var steadyStrip = SteadyStrip()
    @State private var suggestions: [String] = []
    @State private var lastDictationInsert: String?
    @State private var inlineVoiceActive = false
    @State private var holdStartedVoice = false
    @State private var baselineCommitted = ""
    @State private var banglaPadExpanded = false
    @State private var banglaInput = ""
    @State private var copiedBangla: String?

    private static let steps = [
        "Open Settings > General > Keyboard > Keyboards.",
        "Tap Add New Keyboard and choose Humming.",
        "Optional: tap Humming > Allow Full Access to paste what you copied. The only network use is downloading the optional TinyASR speech packs you choose.",
        "In any app, hold the globe key and pick Humming. Dictate here, then tap the rose strip to insert.",
    ]

    private var banglaOutput: String { BanglaPhonetic.transliterate(banglaInput) }
    private var canUndoDictation: Bool {
        VoiceEdit.undoCount(before: splitAtCursor().before, lastInsert: lastDictationInsert) > 0
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    VStack(alignment: .leading, spacing: 12) {
                        AtelierHeading(text: "Turn on the Humming keyboard", style: .title3)
                        ForEach(Array(Self.steps.enumerated()), id: \.offset) { idx, text in
                            HStack(alignment: .top, spacing: 10) {
                                Text("\(idx + 1)").font(.system(.caption, design: .monospaced).weight(.bold))
                                    .foregroundColor(.white).frame(width: 22, height: 22).background(Circle().fill(Brand.accentStrong))
                                Text(text).font(.subheadline).foregroundColor(Brand.ink)
                            }
                        }
                    }
                    .atelierCard()

                    VStack(alignment: .leading, spacing: 10) {
                        AtelierHeading(text: "Try it")
                        previewOutput
                            .accessibilityIdentifier("keyboard-preview-output")
                            .frame(maxWidth: .infinity, minHeight: 60, alignment: .topLeading).padding(12)
                            .atelierSurface(fill: Brand.surfaceSecondary, radius: 10)
                    }
                    .atelierCard()

                    banglaQuickPad
                }
                .frame(maxWidth: 600).padding(16).frame(maxWidth: .infinity)
            }
            .background(Brand.paper)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                KeyboardView(
                    dictation: dictation.committed,
                    showGlobe: true,
                    onInsert: applyPreviewInsert,
                    onBackspace: applyPreviewBackspace,
                    onInsertDictation: { insertAtCursor($0, recordDictation: true) },
                    suggestions: suggestions,
                    onSelectSuggestion: applySuggestion,
                    canUndoDictation: canUndoDictation,
                    onUndoDictation: undoLastDictation,
                    onDismissUndo: { lastDictationInsert = nil },
                    onMoveCursor: movePreviewCursor,
                    onDeleteWord: applyPreviewDeleteWord,
                    voicePhase: inlineVoiceActive ? dictation.phase : .idle,
                    voicePartial: dictation.partial,
                    voiceLevels: dictation.waveLevels,
                    voiceLevel: dictation.currentLevel,
                    voiceTick: dictation.levelTick,
                    onMicTap: handleMicTap,
                    onMicHoldStart: handleMicHoldStart,
                    onMicHoldEnd: handleMicHoldEnd,
                    onVoiceCancel: {
                        inlineVoiceActive = false
                        holdStartedVoice = false
                        dictation.cancelCurrent()
                    }
                )
            }
            .onChange(of: dictation.phase) { newPhase in
                guard inlineVoiceActive else { return }
                if case .unavailable = newPhase {
                    inlineVoiceActive = false
                    holdStartedVoice = false
                    return
                }
                guard newPhase == .idle else { return }
                let latest = dictation.committed
                let appended: String
                if latest.hasPrefix(baselineCommitted) {
                    appended = String(latest.dropFirst(baselineCommitted.count)).trimmingCharacters(in: .whitespaces)
                } else {
                    appended = latest
                }
                if !appended.isEmpty {
                    let before = splitAtCursor().before
                    let sep = (!before.isEmpty && !before.hasSuffix(" ") && !before.hasSuffix("\n")) ? " " : ""
                    insertAtCursor(sep + appended, recordDictation: true)
                }
                inlineVoiceActive = false
                holdStartedVoice = false
            }
            .atelierNavBar("Keyboard")
        }
    }

    @ViewBuilder
    private var previewOutput: some View {
        if tryText.isEmpty {
            Text("Type with the keyboard below, or tap the strip to insert your dictation.")
                .foregroundColor(Brand.muted)
        } else {
            let clamped = max(0, min(tryText.count, cursorOffset))
            if clamped < tryText.count {
                let parts = splitAtCursor()
                (Text(parts.before).foregroundColor(Brand.ink)
                    + Text("|").foregroundColor(Brand.accent)
                    + Text(parts.after).foregroundColor(Brand.ink))
            } else {
                Text(tryText).foregroundColor(Brand.ink)
            }
        }
    }

    private var banglaQuickPad: some View {
        DisclosureGroup(isExpanded: $banglaPadExpanded) {
            VStack(alignment: .leading, spacing: 10) {
                TextField("e.g. ami bangla likhi", text: $banglaInput)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .foregroundColor(Brand.ink).padBox().accessibilityIdentifier("bangla-phonetic-input")

                Text(banglaOutput.isEmpty ? "Bangla Unicode script appears live as you type." : banglaOutput)
                    .foregroundColor(banglaOutput.isEmpty ? Brand.muted : Brand.ink).textSelection(.enabled)
                    .frame(maxWidth: .infinity, minHeight: 52, alignment: .topLeading).padBox()
                    .accessibilityIdentifier("bangla-phonetic-output")

                HStack(spacing: 14) {
                    let copied = !banglaOutput.isEmpty && copiedBangla == banglaOutput
                    padBtn(copied ? "Copied" : "Copy Bangla", copied ? "checkmark" : "doc.on.doc", disabled: banglaOutput.isEmpty) {
                        UIPasteboard.general.string = banglaOutput; copiedBangla = banglaOutput
                    }
                    padBtn("Insert", "text.insert", disabled: banglaOutput.isEmpty) {
                        insertAtCursor(banglaOutput, recordDictation: false)
                    }
                    Button(role: .destructive) { banglaInput = ""; copiedBangla = nil } label: {
                        Label("Clear", systemImage: "trash").frame(minHeight: 44)
                    }.buttonStyle(.borderless).disabled(banglaInput.isEmpty)
                }
            }
            .padding(.top, 10)
        } label: {
            HStack(spacing: 8) { AtelierHeading(text: "Bangla Phonetic Quick Pad"); Spacer(minLength: 8); AtelierPill(text: "Avro · Offline") }
        }
        .tint(Brand.accentText).atelierCard()
    }

    private func handleMicTap() {
        if !inlineVoiceActive {
            inlineVoiceActive = true
            baselineCommitted = dictation.committed
        }
        dictation.toggle()
    }

    private func handleMicHoldStart() {
        guard !inlineVoiceActive, dictation.phase == .idle else { return }
        holdStartedVoice = true
        handleMicTap()
    }

    private func handleMicHoldEnd() {
        guard holdStartedVoice else { return }
        holdStartedVoice = false
        if dictation.phase == .listening || dictation.phase == .preparing {
            dictation.toggle()
        }
    }

    private func splitAtCursor() -> (before: String, after: String) {
        let clamped = max(0, min(tryText.count, cursorOffset))
        let idx = tryText.index(tryText.startIndex, offsetBy: clamped)
        return (String(tryText[..<idx]), String(tryText[idx...]))
    }

    private func setPreview(before: String, after: String) {
        tryText = before + after
        cursorOffset = before.count
        refreshSuggestions(before: before)
    }

    private func refreshSuggestions(before: String) {
        guard let word = AutoCorrectEngine.extractTrailingWord(from: before) else {
            steadyStrip.reset()
            suggestions = []
            return
        }
        suggestions = steadyStrip.update(typedWord: word, customWords: settings.customWords)
    }

    private func insertAtCursor(_ text: String, recordDictation: Bool) {
        autoCorrectSession.invalidatePending()
        var parts = splitAtCursor()
        parts.before += text
        lastDictationInsert = recordDictation && !text.isEmpty ? text : nil
        setPreview(before: parts.before, after: parts.after)
    }

    private func applyPreviewInsert(_ text: String) {
        var parts = splitAtCursor()
        let effect = autoCorrectSession.handleInsert(
            text, contextBefore: parts.before,
            autoCorrectEnabled: settings.autoCorrect,
            cancelOnEraseEnabled: settings.cancelAutoCorrectOnErase,
            customWords: settings.customWords
        )
        if effect.deleteCount > 0 { parts.before.removeLast(min(effect.deleteCount, parts.before.count)) }
        parts.before += effect.insertText
        lastDictationInsert = nil
        setPreview(before: parts.before, after: parts.after)
    }

    private func applyPreviewBackspace() {
        var parts = splitAtCursor()
        let effect = autoCorrectSession.handleBackspace(
            contextBefore: parts.before, hasSelection: false,
            cancelOnEraseEnabled: settings.autoCorrect && settings.cancelAutoCorrectOnErase
        )
        if effect.deleteCount > 0 { parts.before.removeLast(min(effect.deleteCount, parts.before.count)) }
        parts.before += effect.insertText
        lastDictationInsert = nil
        setPreview(before: parts.before, after: parts.after)
    }

    private func applyPreviewDeleteWord() {
        var parts = splitAtCursor()
        let count = Self.previousWordDeleteCount(in: parts.before)
        guard count > 0 else { return }
        autoCorrectSession.invalidatePending()
        parts.before.removeLast(min(count, parts.before.count))
        lastDictationInsert = nil
        setPreview(before: parts.before, after: parts.after)
    }

    private func movePreviewCursor(_ delta: Int) {
        let next = max(0, min(tryText.count, cursorOffset + delta))
        guard next != cursorOffset else { return }
        cursorOffset = next
        autoCorrectSession.invalidatePending()
        lastDictationInsert = nil
        refreshSuggestions(before: splitAtCursor().before)
    }

    private func applySuggestion(_ replacement: String) {
        var parts = splitAtCursor()
        if let word = AutoCorrectEngine.extractTrailingWord(from: parts.before) {
            parts.before.removeLast(min(word.count, parts.before.count))
        }
        parts.before += replacement + " "
        autoCorrectSession.invalidatePending()
        lastDictationInsert = nil
        setPreview(before: parts.before, after: parts.after)
    }

    private func undoLastDictation() {
        var parts = splitAtCursor()
        let count = VoiceEdit.undoCount(before: parts.before, lastInsert: lastDictationInsert)
        guard count > 0 else { lastDictationInsert = nil; return }
        parts.before.removeLast(min(count, parts.before.count))
        lastDictationInsert = nil
        autoCorrectSession.invalidatePending()
        setPreview(before: parts.before, after: parts.after)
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

    private func padBtn(_ title: String, _ icon: String, disabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) { Label(title, systemImage: icon).frame(minHeight: 44) }
            .buttonStyle(.borderless).tint(Brand.accentText).disabled(disabled)
    }
}

private extension View {
    func padBox() -> some View { padding(10).atelierSurface(fill: Brand.surfaceSecondary, radius: 8) }
}
