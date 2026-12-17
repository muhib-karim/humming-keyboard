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
                VStack(alignment: .leading, spacing: 22) {
                    recordingStatus
                    transcriptSurface
                }
                .frame(maxWidth: 600)
                .padding(.horizontal, 16)
                .padding(.vertical, 18)
                .frame(maxWidth: .infinity)
            }
            .background(palette.canvas)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                primaryAction
                    .frame(maxWidth: 600)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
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

    private var recordingStatus: some View {
        VStack(alignment: .leading, spacing: 8) {
            modeLabels
            Text(stateTitle)
                .font(.title2.weight(.semibold))
                .foregroundColor(dictation.phase == .listening ? palette.accent : palette.ink)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("dictation-status")
            Text(stateDetail)
                .font(.subheadline)
                .foregroundColor(palette.muted)
                .fixedSize(horizontal: false, vertical: true)
            if dictation.phase == .listening {
                MeasuredInputLevel(tint: palette.accent, track: palette.line,
                                   takeLevel: dictation.takeMicrophoneLevel)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private var modeLabels: some View {
        if settings.accuracyMode {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 16) {
                    offlineLabel
                    accuracyLabel
                }
                .fixedSize(horizontal: true, vertical: false)
                VStack(alignment: .leading, spacing: 6) {
                    offlineLabel
                    accuracyLabel
                }
            }
        } else {
            offlineLabel
        }
    }

    private var offlineLabel: some View {
        Label("\(Dictation.languageName) · On-device", systemImage: "lock")
            .font(.footnote.weight(.medium))
            .foregroundColor(palette.muted)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(Dictation.languageName), on-device")
            .accessibilityIdentifier("dictation-language")
    }

    private var accuracyLabel: some View {
        Text("Accuracy mode")
            .font(.footnote.weight(.medium))
            .foregroundColor(palette.muted)
    }

    private var primaryAction: some View {
        Button {
            dictation.toggle()
        } label: {
            Label(micTitle, systemImage: micIcon)
                .font(.headline)
                .fixedSize(horizontal: false, vertical: true)
                .foregroundColor(palette.onAccent)
                .frame(maxWidth: .infinity, minHeight: 48)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(palette.accent))
        }
        .buttonStyle(.plain)
        .disabled(dictation.phase == .finishing)
        .accessibilityIdentifier("mic")
    }

    private var transcriptSurface: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Transcript")
                .font(.headline)
                .foregroundColor(palette.ink)
                .accessibilityAddTraits(.isHeader)
            transcript
                .font(.body)
                .lineSpacing(5)
                .frame(maxWidth: .infinity, minHeight: 106, alignment: .topLeading)

            Rectangle()
                .fill(palette.line)
                .frame(height: 1)
                .accessibilityHidden(true)

            ViewThatFits(in: .horizontal) {
                HStack(spacing: 14) {
                    copyButton
                    clearButton
                }
                .fixedSize(horizontal: true, vertical: false)
                VStack(alignment: .leading, spacing: 4) {
                    copyButton
                    clearButton
                }
            }
        }
        .padding(16)
        .background {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(palette.surface)
                .overlay {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .strokeBorder(palette.line, lineWidth: 1)
                }
                .accessibilityHidden(true)
        }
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
        .buttonStyle(.borderless)
        .tint(palette.accent)
        .accessibilityHint("Copies the transcript so you can paste it into another app.")
        .disabled(dictation.committed.isEmpty || dictation.phase == .finishing)
    }

    private var clearButton: some View {
        Button(role: .destructive) {
            dictation.clear()
            copiedText = nil
        } label: {
            Label("Clear", systemImage: "trash")
                .frame(minHeight: 44)
        }
        .buttonStyle(.borderless)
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
        case .finishing: return "Microphone off"
        case .unavailable: return "Dictation unavailable"
        }
    }

    private var stateDetail: String {
        switch dictation.phase {
        case .idle: return "Tap Start to turn speech into text on this device."
        case .preparing: return "Humming is checking speech and microphone permissions."
        case .listening: return "Tap Stop when you’re done. Your words stay on this device."
        case .finishing: return "Finishing the last words on this device."
        case .unavailable(let message): return message
        }
    }

    private var micTitle: String {
        switch dictation.phase {
        case .idle: return "Start dictation"
        case .preparing: return "Cancel"
        case .listening: return "Stop dictation"
        case .finishing: return "Finishing dictation"
        case .unavailable: return "Try again"
        }
    }

    private var micIcon: String {
        switch dictation.phase {
        case .idle: return "mic.fill"
        case .preparing: return "xmark"
        case .listening: return "stop.fill"
        case .finishing: return "hourglass"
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

/// A restrained visual level indicator. No sample means no mark; idle and simulator fixtures do not animate.
private struct MeasuredInputLevel: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var peak: Float?
    let tint: Color
    let track: Color
    let takeLevel: () -> Float?
    private let timer = Timer.publish(every: 0.12, on: .main, in: .common).autoconnect()

    var body: some View {
        if !reduceMotion {
            GeometryReader { geometry in
                if let peak {
                    Capsule().fill(track)
                        .overlay(alignment: .leading) {
                            Capsule().fill(tint)
                                .frame(width: geometry.size.width * CGFloat(peak))
                        }
                }
            }
            .frame(width: 92, height: 4)
            .accessibilityHidden(true)
            .onReceive(timer) { _ in
                peak = takeLevel()
            }
        }
    }
}
