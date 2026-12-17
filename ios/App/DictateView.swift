import Combine
import HummingCore
import SwiftUI
import UIKit

struct DictateView: View {
    @EnvironmentObject var dictation: Dictation
    @EnvironmentObject var settings: AppSettings
    @State private var copiedText: String?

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
            .background(Color(.systemGroupedBackground))
            .safeAreaInset(edge: .bottom, spacing: 0) {
                primaryAction
                    .frame(maxWidth: 600)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity)
                    .background(.bar)
            }
            .navigationTitle("Humming")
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

    private var offlineChip: some View { Chip(text: "On-device", systemImage: "lock.shield") }
    private var accuracyChip: some View { Chip(text: "Accuracy mode", systemImage: "scope") }

    private var captureCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 5) {
                Label(stateTitle, systemImage: stateIcon)
                    .font(.headline)
                    .accessibilityAddTraits(.isHeader)
                Text(stateDetail)
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            DictationWaveform(listening: dictation.phase == .listening, takeLevel: dictation.takeMicrophoneLevel)
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 20).fill(Color(.secondarySystemGroupedBackground)))
    }

    private var primaryAction: some View {
        Button {
            dictation.toggle()
        } label: {
            Label(micTitle, systemImage: micIcon)
                .font(.headline)
                .fixedSize(horizontal: false, vertical: true)
                .foregroundColor(.white)
                .frame(maxWidth: .infinity, minHeight: 44)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 12).fill(Brand.accentStrong))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("mic")
    }

    private var transcriptCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Transcript").font(.headline).accessibilityAddTraits(.isHeader)
            transcript
                .font(.body)
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .topLeading)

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
        .background(RoundedRectangle(cornerRadius: 20).fill(Color(.secondarySystemGroupedBackground)))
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
                .foregroundColor(.secondary)
        } else {
            (Text(dictation.committed)
                + Text(dictation.committed.isEmpty || dictation.partial.isEmpty ? "" : " ")
                + Text(dictation.partial).foregroundColor(.secondary))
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
        case .idle: return "Your voice stays on this iPhone."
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

private struct Chip: View {
    var text: String
    var systemImage: String
    var body: some View {
        Label(text, systemImage: systemImage)
            .font(.caption.weight(.semibold))
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 10).padding(.vertical, 5)
            .background(Capsule().fill(Brand.accent.opacity(0.10)))
            .foregroundColor(.primary)
    }
}

private struct DictationWaveform: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let listening: Bool
    let takeLevel: () -> Float

    var body: some View {
        Group {
            if listening && !reduceMotion {
                LiveDictationWaveform(takeLevel: takeLevel)
            } else {
                WaveformBars(levels: Array(repeating: 0, count: 15), listening: listening)
            }
        }
        .frame(height: 38)
        .frame(maxWidth: .infinity)
        .background(Capsule().fill(Color(.tertiarySystemFill)))
        .accessibilityHidden(true)
    }
}

private struct LiveDictationWaveform: View {
    let takeLevel: () -> Float
    @State private var levels = Array(repeating: Float(0), count: 15)
    private let timer = Timer.publish(every: 0.1, on: .main, in: .common).autoconnect()

    var body: some View {
        WaveformBars(levels: levels, listening: true)
            .onAppear { _ = takeLevel() }
            .onReceive(timer) { _ in
                levels.removeFirst()
                levels.append(takeLevel())
            }
    }
}

private struct WaveformBars: View {
    let levels: [Float]
    let listening: Bool

    var body: some View {
        HStack(spacing: 4) {
            ForEach(levels.indices, id: \.self) { i in
                Capsule()
                    .fill(listening ? Brand.accentText : Color(.tertiaryLabel))
                    .frame(width: 4, height: 3 + 22 * CGFloat(levels[i]))
            }
        }
    }
}
