import HummingCore
import SwiftUI

/// Humming keyboard layout shared between the keyboard extension and the app's Keyboard tab preview.
struct KeyboardView: View {
    var dictation: String
    var showGlobe: Bool
    var canPaste: Bool = false
    var onInsert: (String) -> Void
    var onBackspace: () -> Void
    var onNextKeyboard: () -> Void = {}
    var onPaste: () -> Void = {}
    var onInsertDictation: ((String) -> Void)? = nil
    var voicePhase: DictationSession.Phase = .idle
    var voicePartial: String = ""
    var voiceLevels: [Float] = []
    var voiceLevel: Float = 0
    var voiceHandoffNotice: String? = nil
    var onMicTap: (() -> Void)? = nil
    var onVoiceCancel: (() -> Void)? = nil
    var onDismissNotice: (() -> Void)? = nil

    @State private var shifted = true
    @State private var numbers = false
    private let letters = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    private let symbols = ["1234567890", "-/:;()$&@\"", ".,?!'"]

    private var showingVoice: Bool { voicePhase != .idle || voiceHandoffNotice != nil }

    var body: some View {
        let rows = numbers ? symbols : letters
        Group {
            if showingVoice {
                inScopeVoicePanel
            } else {
                VStack(spacing: 8) {
                    strip
                    row(rows[0])
                    row(rows[1]).padding(.horizontal, numbers ? 0 : 16)
                    HStack(spacing: 6) {
                        keyBtn(numbers ? "#+=" : (shifted ? "\u{21E7}" : "\u{21EA}"), size: 16, fill: Brand.line, width: 44) {
                            if !numbers { shifted.toggle() }
                        }
                        row(rows[2])
                        keyBtn("\u{232B}", size: 16, fill: Brand.line, width: 44, action: onBackspace)
                    }
                    HStack(spacing: 6) {
                        keyBtn(numbers ? "ABC" : "123", size: 16, fill: Brand.line, width: 52) { numbers.toggle() }
                        if showGlobe { keyBtn("\u{1F310}", size: 16, fill: Brand.line, width: 44, action: onNextKeyboard) }
                        keyBtn("space", size: 16) { onInsert(" ") }
                        keyBtn("return", size: 16, weight: .semibold, color: .white, fill: Brand.accentStrong, border: Brand.accentStrong, width: 80) { onInsert("\n") }
                    }
                }
            }
        }
        .padding(.horizontal, 4).padding(.vertical, 6).background(Brand.surfaceSecondary)
        .overlay(alignment: .top) { AtelierHairline() }
    }

    private var inScopeVoicePanel: some View {
        VStack(spacing: 10) {
            if let notice = voiceHandoffNotice {
                Spacer(minLength: 0)
                AtelierPill(text: "On-device")
                Text(notice)
                    .font(.subheadline)
                    .foregroundColor(Brand.ink)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 20)
                Button("Back to keyboard") { onDismissNotice?() }
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 10)
                    .background(Capsule().fill(Brand.accentStrong))
                Spacer(minLength: 0)
            } else {
                HStack(spacing: 8) {
                    AtelierPill(text: "On-device")
                    Spacer(minLength: 0)
                    if voicePhase == .listening {
                        Circle().fill(Brand.rec).frame(width: 8, height: 8).accessibilityHidden(true)
                    }
                    Text(voiceStatusTitle)
                        .font(.footnote.weight(.semibold))
                        .foregroundColor(voicePhase == .listening ? Brand.accentText : Brand.ink)
                }
                .padding(.horizontal, 10)
                .padding(.top, 4)

                ScrollView {
                    Text(voiceTranscriptText)
                        .font(voicePartial.isEmpty ? .subheadline : .body.weight(.medium))
                        .foregroundColor(voicePartial.isEmpty ? Brand.muted : Brand.ink)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 12)
                }
                .frame(maxHeight: .infinity)

                HStack {
                    Button { onVoiceCancel?() } label: {
                        Text("Cancel")
                            .font(.subheadline.weight(.medium))
                            .foregroundColor(Brand.ink)
                            .frame(minWidth: 72, minHeight: 44, alignment: .leading)
                    }
                    .buttonStyle(.plain)
                    .disabled(voicePhase == .finishing)

                    Spacer(minLength: 0)

                    VoiceOrbView(
                        phase: voicePhase,
                        levels: voiceLevels,
                        level: voiceLevel,
                        actionLabel: voiceOrbActionLabel,
                        diameter: 88
                    ) { onMicTap?() }

                    Spacer(minLength: 0)

                    if voicePhase == .listening {
                        Button { onMicTap?() } label: {
                            Text("Stop")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(Brand.surface)
                                .padding(.horizontal, 16)
                                .frame(minWidth: 72, minHeight: 40)
                                .background(Capsule().fill(Brand.ink))
                        }
                        .buttonStyle(.plain)
                    } else {
                        Spacer().frame(width: 72)
                    }
                }
                .padding(.horizontal, 10)
                .padding(.bottom, 4)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 256)
    }

    private var voiceStatusTitle: String {
        switch voicePhase {
        case .listening: return "Listening"
        case .preparing: return "Checking access"
        case .finishing: return "Finishing"
        case .unavailable: return "Unavailable"
        case .idle: return "Ready"
        }
    }

    private var voiceOrbActionLabel: String {
        switch voicePhase {
        case .listening: return "Stop dictation"
        case .preparing: return "Cancel dictation startup"
        case .finishing: return "Finishing dictation"
        case .unavailable: return "Try again"
        case .idle: return "Start dictation"
        }
    }

    private var voiceTranscriptText: String {
        if !voicePartial.isEmpty { return voicePartial }
        switch voicePhase {
        case .listening: return "Speak now…"
        case .preparing: return "Checking microphone access…"
        case .finishing: return "Finishing your words…"
        case .unavailable(let message): return message
        case .idle: return ""
        }
    }

    private var strip: some View {
        HStack(spacing: 8) {
            if !dictation.isEmpty {
                Button { (onInsertDictation ?? onInsert)(dictation) } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "waveform")
                        Text(dictation).lineLimit(1).truncationMode(.tail)
                    }
                    .font(.footnote.weight(.semibold)).foregroundColor(.white)
                    .padding(.horizontal, 12).padding(.vertical, 7)
                    .background(Capsule().fill(Brand.accentStrong))
                }
                .accessibilityLabel("Insert your latest dictation")
            } else {
                Label("Dictate in the Humming app, then tap here to insert", systemImage: "mic")
                    .font(.footnote).foregroundColor(Brand.muted).lineLimit(1)
            }
            Spacer(minLength: 0)
            if canPaste {
                Button(action: onPaste) { Image(systemName: "doc.on.clipboard").foregroundColor(Brand.accentText) }
                    .accessibilityLabel("Paste")
            }
            if let onMicTap = onMicTap {
                Button(action: onMicTap) {
                    Image(systemName: "mic.fill")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundColor(.white)
                        .frame(width: 28, height: 28)
                        .background(Circle().fill(Brand.accentStrong))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Dictate with Humming")
            }
        }
        .frame(height: 32).padding(.horizontal, 6)
    }

    private func row(_ chars: String) -> some View {
        HStack(spacing: 6) {
            ForEach(Array(chars), id: \.self) { c in
                let s = shifted && !numbers ? String(c).uppercased() : String(c)
                keyBtn(s, size: 22) { onInsert(s); if shifted && !numbers { shifted = false } }
            }
        }
    }

    private func keyBtn(_ label: String, size: CGFloat, weight: Font.Weight = .regular, color: Color = Brand.ink,
                        fill: Color = Brand.surface, border: Color = Brand.lineStrong, width: CGFloat? = nil,
                        action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.system(size: size, weight: weight)).foregroundColor(color)
                .frame(minWidth: width, maxWidth: width ?? .infinity, minHeight: 42, maxHeight: width == nil ? nil : 42)
                .atelierSurface(fill: fill, border: border, radius: 6)
        }
        .buttonStyle(.plain).accessibilityLabel(label)
    }
}
