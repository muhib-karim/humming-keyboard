import HummingCore
import SwiftUI
import UIKit

struct KeyboardTab: View {
    @EnvironmentObject var dictation: Dictation
    @State private var tryText = ""
    @State private var banglaPadExpanded = false
    @State private var banglaInput = ""
    @State private var copiedBangla: String?

    private var banglaOutput: String {
        BanglaPhonetic.transliterate(banglaInput)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Turn on the Humming keyboard")
                            .font(.system(.title3, design: .serif).weight(.semibold))
                            .foregroundColor(Brand.ink)
                        VStack(alignment: .leading, spacing: 10) {
                            Step(n: 1, text: "Open Settings > General > Keyboard > Keyboards.")
                            Step(n: 2, text: "Tap Add New Keyboard and choose Humming.")
                            Step(n: 3, text: "Optional: tap Humming > Allow Full Access to paste what you copied. Humming has no network code either way.")
                            Step(n: 4, text: "In any app, hold the globe key and pick Humming. Dictate here, then tap the rose strip to insert.")
                        }
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(cardBackground)

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Try it")
                            .font(.system(.headline, design: .serif).weight(.semibold))
                            .foregroundColor(Brand.ink)
                        Text(tryText.isEmpty ? "Type with the keyboard below, or tap the strip to insert your dictation." : tryText)
                            .foregroundColor(tryText.isEmpty ? Brand.muted : Brand.ink)
                            .accessibilityIdentifier("keyboard-preview-output")
                            .frame(maxWidth: .infinity, minHeight: 60, alignment: .topLeading)
                            .padding(12)
                            .background {
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .fill(Brand.surfaceSecondary)
                                    .overlay {
                                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                                            .strokeBorder(Brand.line, lineWidth: 1)
                                    }
                            }
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(cardBackground)

                    banglaQuickPad
                }
                .frame(maxWidth: 600)
                .padding(16)
                .frame(maxWidth: .infinity)
            }
            .background(Brand.paper)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                KeyboardView(
                    dictation: dictation.committed,
                    showGlobe: true,
                    onInsert: { tryText += $0 },
                    onBackspace: { if !tryText.isEmpty { tryText.removeLast() } }
                )
            }
            .navigationTitle("Keyboard")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(Brand.paper, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
        }
    }

    private var banglaQuickPad: some View {
        DisclosureGroup(isExpanded: $banglaPadExpanded) {
            VStack(alignment: .leading, spacing: 10) {
                TextField("e.g. ami bangla likhi", text: $banglaInput)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(10)
                    .foregroundColor(Brand.ink)
                    .background {
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .fill(Brand.surfaceSecondary)
                            .overlay {
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .strokeBorder(Brand.line, lineWidth: 1)
                            }
                    }
                    .accessibilityIdentifier("bangla-phonetic-input")

                Text(banglaOutput.isEmpty ? "Bangla Unicode script appears live as you type." : banglaOutput)
                    .foregroundColor(banglaOutput.isEmpty ? Brand.muted : Brand.ink)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, minHeight: 52, alignment: .topLeading)
                    .padding(10)
                    .background {
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .fill(Brand.surfaceSecondary)
                            .overlay {
                                RoundedRectangle(cornerRadius: 8, style: .continuous)
                                    .strokeBorder(Brand.line, lineWidth: 1)
                            }
                    }
                    .accessibilityIdentifier("bangla-phonetic-output")

                HStack(spacing: 14) {
                    let copied = !banglaOutput.isEmpty && copiedBangla == banglaOutput
                    Button {
                        UIPasteboard.general.string = banglaOutput
                        copiedBangla = banglaOutput
                    } label: {
                        Label(copied ? "Copied" : "Copy Bangla", systemImage: copied ? "checkmark" : "doc.on.doc")
                            .frame(minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .tint(Brand.accentText)
                    .disabled(banglaOutput.isEmpty)

                    Button {
                        tryText += banglaOutput
                    } label: {
                        Label("Insert", systemImage: "text.insert")
                            .frame(minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .tint(Brand.accentText)
                    .disabled(banglaOutput.isEmpty)

                    Button(role: .destructive) {
                        banglaInput = ""
                        copiedBangla = nil
                    } label: {
                        Label("Clear", systemImage: "trash")
                            .frame(minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .disabled(banglaInput.isEmpty)
                }
            }
            .padding(.top, 10)
        } label: {
            HStack(spacing: 8) {
                Text("Bangla Phonetic Quick Pad")
                    .font(.system(.headline, design: .serif).weight(.semibold))
                    .foregroundColor(Brand.ink)
                Spacer(minLength: 8)
                Text("Avro · Offline")
                    .font(.system(.caption, design: .monospaced).weight(.medium))
                    .foregroundColor(Brand.muted)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background {
                        Capsule()
                            .fill(Brand.surfaceSecondary)
                            .overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) }
                    }
            }
        }
        .tint(Brand.accentText)
        .padding(16)
        .background(cardBackground)
    }

    private var cardBackground: some View {
        RoundedRectangle(cornerRadius: 12, style: .continuous)
            .fill(Brand.surface)
            .overlay {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(Brand.line, lineWidth: 1)
            }
    }
}

struct Step: View {
    var n: Int
    var text: String
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Text("\(n)")
                .font(.system(.caption, design: .monospaced).weight(.bold))
                .foregroundColor(.white)
                .frame(width: 22, height: 22)
                .background(Circle().fill(Brand.accentStrong))
            Text(text)
                .font(.subheadline)
                .foregroundColor(Brand.ink)
        }
    }
}
