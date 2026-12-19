import HummingCore
import SwiftUI
import UIKit

struct KeyboardTab: View {
    @EnvironmentObject var dictation: Dictation
    @EnvironmentObject var settings: AppSettings
    @State private var tryText = ""
    @State private var autoCorrectSession = AutoCorrectSession()
    @State private var inlineVoiceActive = false
    @State private var baselineCommitted = ""
    @State private var banglaPadExpanded = false
    @State private var banglaInput = ""
    @State private var copiedBangla: String?

    private static let steps = [
        "Open Settings > General > Keyboard > Keyboards.",
        "Tap Add New Keyboard and choose Humming.",
        "Optional: tap Humming > Allow Full Access to paste what you copied. Humming has no network code either way.",
        "In any app, hold the globe key and pick Humming. Dictate here, then tap the rose strip to insert.",
    ]

    private var banglaOutput: String { BanglaPhonetic.transliterate(banglaInput) }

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
                        Text(tryText.isEmpty ? "Type with the keyboard below, or tap the strip to insert your dictation." : tryText)
                            .foregroundColor(tryText.isEmpty ? Brand.muted : Brand.ink)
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
                    onInsertDictation: { autoCorrectSession.invalidatePending(); tryText += $0 },
                    voicePhase: inlineVoiceActive ? dictation.phase : .idle,
                    voicePartial: dictation.partial,
                    voiceLevels: dictation.waveLevels,
                    voiceLevel: dictation.currentLevel,
                    onMicTap: handleMicTap,
                    onVoiceCancel: {
                        inlineVoiceActive = false
                        dictation.cancelCurrent()
                    }
                )
            }
            .onChange(of: dictation.phase) { newPhase in
                guard inlineVoiceActive, newPhase == .idle else { return }
                let latest = dictation.committed
                let appended: String
                if latest.hasPrefix(baselineCommitted) {
                    appended = String(latest.dropFirst(baselineCommitted.count)).trimmingCharacters(in: .whitespaces)
                } else {
                    appended = latest
                }
                if !appended.isEmpty {
                    autoCorrectSession.invalidatePending()
                    if !tryText.isEmpty && !tryText.hasSuffix(" ") && !tryText.hasSuffix("\n") { tryText += " " }
                    tryText += appended
                }
                inlineVoiceActive = false
            }
            .atelierNavBar("Keyboard")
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
                        autoCorrectSession.invalidatePending()
                        tryText += banglaOutput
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

    private func applyPreviewInsert(_ text: String) {
        let effect = autoCorrectSession.handleInsert(
            text, contextBefore: tryText,
            autoCorrectEnabled: settings.autoCorrect,
            cancelOnEraseEnabled: settings.cancelAutoCorrectOnErase,
            customWords: settings.customWords
        )
        if effect.deleteCount > 0 { tryText.removeLast(min(effect.deleteCount, tryText.count)) }
        tryText += effect.insertText
    }

    private func applyPreviewBackspace() {
        let effect = autoCorrectSession.handleBackspace(
            contextBefore: tryText, hasSelection: false,
            cancelOnEraseEnabled: settings.autoCorrect && settings.cancelAutoCorrectOnErase
        )
        if effect.deleteCount > 0 { tryText.removeLast(min(effect.deleteCount, tryText.count)) }
        tryText += effect.insertText
    }

    private func padBtn(_ title: String, _ icon: String, disabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) { Label(title, systemImage: icon).frame(minHeight: 44) }
            .buttonStyle(.borderless).tint(Brand.accentText).disabled(disabled)
    }
}

private extension View {
    func padBox() -> some View { padding(10).atelierSurface(fill: Brand.surfaceSecondary, radius: 8) }
}
