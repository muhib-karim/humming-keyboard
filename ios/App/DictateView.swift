import Combine
import HummingCore
import SwiftUI
import UIKit

struct DictateView: View {
    @EnvironmentObject var dictation: Dictation
    @EnvironmentObject var settings: AppSettings
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.colorSchemeContrast) private var contrast
    @State private var copiedText: String?

    private var palette: DictatePalette {
        DictatePalette(dark: colorScheme == .dark, highContrast: contrast == .increased)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    modes
                    captureCard
                    transcriptCard
                }
                .frame(maxWidth: 600)
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity)
            }
            .background(palette.canvas)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                primaryAction
                    .frame(maxWidth: 600)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity)
                    .background(palette.canvas)
                    .overlay(alignment: .top) {
                        Rectangle().fill(palette.line).frame(height: 1)
                            .allowsHitTesting(false)
                            .accessibilityHidden(true)
                    }
            }
            .navigationTitle("Humming")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(palette.canvas, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
        }
    }

    @ViewBuilder private var modes: some View {
        if settings.accuracyMode {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) {
                    offlineChip
                    accuracyChip
                }
                .fixedSize(horizontal: true, vertical: false)
                VStack(alignment: .leading, spacing: 8) {
                    offlineChip
                    accuracyChip
                }
            }
        } else {
            offlineChip
        }
    }

    private var offlineChip: some View {
        Chip(text: "\(Dictation.languageName) · On-device", systemImage: "lock.shield", palette: palette)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(Dictation.languageName), on-device")
            .accessibilityIdentifier("dictation-language")
    }
    private var accuracyChip: some View { Chip(text: "Accuracy mode", systemImage: "scope", palette: palette) }

    private var surface: some View {
        RoundedRectangle(cornerRadius: 16, style: .continuous)
            .fill(palette.surface)
            .overlay {
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .strokeBorder(palette.line, lineWidth: 1)
                    .allowsHitTesting(false)
            }
    }

    private var captureCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 5) {
                Label(stateTitle, systemImage: stateIcon)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(dictation.phase == .listening ? palette.accent : palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(stateDetail)
                    .font(.footnote)
                    .foregroundColor(palette.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }

            DictationWaveform(listening: dictation.phase == .listening, palette: palette,
                              takeLevel: dictation.takeMicrophoneLevel)
        }
        .padding(16)
        .background(surface)
    }

    private var primaryAction: some View {
        Button {
            dictation.toggle()
        } label: {
            Label(micTitle, systemImage: micIcon)
                .font(.headline)
                .fixedSize(horizontal: false, vertical: true)
                .foregroundColor(palette.onAccent)
                .frame(maxWidth: .infinity, minHeight: 44)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(palette.accent))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("mic")
    }

    private var transcriptCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Transcript")
                .font(.title3.weight(.semibold))
                .foregroundColor(palette.ink)
                .accessibilityAddTraits(.isHeader)
            transcript
                .font(.body)
                .lineSpacing(4)
                .frame(maxWidth: .infinity, minHeight: 72, alignment: .topLeading)

            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) {
                    copyButton
                    clearButton
                }
                .fixedSize(horizontal: true, vertical: false)
                VStack(alignment: .leading, spacing: 8) {
                    copyButton
                    clearButton
                }
            }
        }
        .padding(16)
        .background(surface)
    }

    private var copyButton: some View {
        let copied = copiedText == dictation.committed
        return Button {
            UIPasteboard.general.string = dictation.committed
            SharedStore.latestDictation = dictation.committed
            copiedText = dictation.committed
        } label: {
            Label(copied ? "Copied" : "Copy text", systemImage: copied ? "checkmark" : "doc.on.doc")
                .frame(minHeight: 44)
        }
        .buttonStyle(.bordered)
        .tint(palette.accent)
        .accessibilityHint("Copies the transcript so you can paste it elsewhere.")
        .disabled(dictation.committed.isEmpty)
    }

    private var clearButton: some View {
        Button(role: .destructive) {
            dictation.clear()
            copiedText = nil
        } label: {
            Label("Clear", systemImage: "trash")
                .frame(minHeight: 44)
        }
        .buttonStyle(.bordered)
        .disabled(!dictation.canClear)
    }

    @ViewBuilder private var transcript: some View {
        if dictation.committed.isEmpty && dictation.partial.isEmpty {
            Text("Your words will appear here as you speak.")
                .foregroundColor(palette.muted)
        } else {
            (Text(dictation.committed).foregroundColor(palette.ink)
                + Text(dictation.committed.isEmpty || dictation.partial.isEmpty ? "" : " ")
                + Text(dictation.partial).foregroundColor(palette.muted))
                .textSelection(.enabled)
        }
    }

    private var stateTitle: String {
        switch dictation.phase {
        case .idle: return "Ready to dictate"
        case .preparing: return "Checking access"
        case .listening: return "Listening"
        case .unavailable: return "Dictation unavailable"
        }
    }

    private var stateIcon: String {
        switch dictation.phase {
        case .idle: return "mic"
        case .preparing: return "hourglass"
        case .listening: return "waveform"
        case .unavailable: return "exclamationmark.circle"
        }
    }

    private var stateDetail: String {
        switch dictation.phase {
        case .idle: return "Your voice stays on this device."
        case .preparing: return "Humming is checking speech and microphone permissions."
        case .listening: return "Speak naturally. Tap Stop when you’re done."
        case .unavailable(let message): return message
        }
    }

    private var micTitle: String {
        switch dictation.phase {
        case .idle: return "Start dictation"
        case .preparing: return "Cancel"
        case .listening: return "Stop dictation"
        case .unavailable: return "Try again"
        }
    }

    private var micIcon: String {
        switch dictation.phase {
        case .idle: return "mic.fill"
        case .preparing: return "xmark"
        case .listening: return "stop.fill"
        case .unavailable: return "arrow.clockwise"
        }
    }
}

/// Shared Humming visual tones. Semantic foreground and accent-fill pairs retain contrast in each appearance.
private struct DictatePalette {
    let canvas: Color
    let surface: Color
    let ink: Color
    let muted: Color
    let line: Color
    let accent: Color
    let onAccent: Color

    init(dark: Bool, highContrast: Bool) {
        canvas = Self.color(dark ? 0x171519 : 0xF6F3EE)
        surface = Self.color(dark ? 0x211F23 : 0xFFFCF8)
        ink = Self.color(dark ? 0xF5F0E9 : 0x191719)
        muted = highContrast ? ink : Self.color(dark ? 0xBDB2AE : 0x61585A)
        line = highContrast ? ink.opacity(0.48) : Self.color(dark ? 0x3B343A : 0xDDD5CE)
        accent = Self.color(dark ? 0xE8A3B3 : 0x963D56)
        onAccent = Self.color(dark ? 0x211F23 : 0xFFFCF8)
    }

    private static func color(_ hex: UInt32) -> Color {
        Color(red: Double((hex >> 16) & 0xFF) / 255,
              green: Double((hex >> 8) & 0xFF) / 255,
              blue: Double(hex & 0xFF) / 255)
    }
}

private struct Chip: View {
    var text: String
    var systemImage: String
    var palette: DictatePalette

    var body: some View {
        Label(text, systemImage: systemImage)
            .font(.caption.weight(.semibold))
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 10).padding(.vertical, 5)
            .background(Capsule().fill(palette.surface))
            .overlay {
                Capsule().strokeBorder(palette.line, lineWidth: 1)
                    .allowsHitTesting(false)
            }
            .foregroundColor(palette.ink)
    }
}

private struct DictationWaveform: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let listening: Bool
    let palette: DictatePalette
    let takeLevel: () -> Float

    var body: some View {
        Group {
            if listening && !reduceMotion {
                LiveDictationWaveform(tint: palette.accent, takeLevel: takeLevel)
            } else {
                WaveformBars(levels: Array(repeating: 0, count: 15), tint: listening ? palette.accent : palette.muted)
            }
        }
        .frame(height: 38)
        .frame(maxWidth: .infinity)
        .background(Capsule().fill(palette.canvas))
        .accessibilityHidden(true)
    }
}

private struct LiveDictationWaveform: View {
    let tint: Color
    let takeLevel: () -> Float
    @State private var levels = Array(repeating: Float(0), count: 15)
    private let timer = Timer.publish(every: 0.1, on: .main, in: .common).autoconnect()

    var body: some View {
        WaveformBars(levels: levels, tint: tint)
            .onAppear { _ = takeLevel() }
            .onReceive(timer) { _ in
                levels.removeFirst()
                levels.append(takeLevel())
            }
    }
}

private struct WaveformBars: View {
    let levels: [Float]
    let tint: Color

    var body: some View {
        HStack(spacing: 4) {
            ForEach(levels.indices, id: \.self) { i in
                Capsule()
                    .fill(tint)
                    .frame(width: 4, height: 3 + 22 * CGFloat(levels[i]))
            }
        }
    }
}
