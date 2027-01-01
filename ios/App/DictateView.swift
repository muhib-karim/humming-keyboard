import Combine
import HummingCore
import SwiftUI
import UIKit

struct DictateView: View {
    @EnvironmentObject var dictation: Dictation
    @EnvironmentObject var settings: AppSettings
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var copiedText: String?

    private var palette: DictatePalette { DictatePalette(highContrast: contrast == .increased) }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 22) { recordingStatus; transcriptSurface }
                    .frame(maxWidth: 600).padding(.horizontal, 16).padding(.vertical, 18).frame(maxWidth: .infinity)
            }
            .background(Brand.paper)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                voiceDock.frame(maxWidth: 600).padding(.horizontal, 16).padding(.vertical, 10).frame(maxWidth: .infinity)
                    .background(Brand.paper).overlay(alignment: .top) { AtelierHairline(color: palette.line) }
            }
            .atelierNavBar("Humming")
        }
    }

    private var recordingStatus: some View {
        let listening = dictation.phase == .listening
        return VStack(alignment: .leading, spacing: 8) {
            modeLabels
            HStack(spacing: 8) {
                if listening { Circle().fill(Brand.rec).frame(width: 8, height: 8).accessibilityHidden(true) }
                AtelierHeading(text: phaseCopy.title, style: .title2, color: listening ? Brand.accentText : Brand.ink)
                    .accessibilityAddTraits(.isHeader).accessibilityIdentifier("dictation-status")
            }
            Text(phaseCopy.detail).font(.subheadline).foregroundColor(palette.muted).fixedSize(horizontal: false, vertical: true)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private var modeLabels: some View {
        if settings.accuracyMode {
            AdaptiveRow(16, 6) {
                offlineLabel
                Text("Accuracy mode").font(.footnote.weight(.medium)).foregroundColor(palette.muted)
            }
        } else { offlineLabel }
    }

    private var offlineLabel: some View {
        HStack(spacing: 5) {
            Image(systemName: "lock").foregroundColor(Brand.ok)
            Text("\(dictation.languageLabel) · On-device").foregroundColor(palette.muted)
        }
        .font(.footnote.weight(.medium)).accessibilityElement(children: .ignore)
        .accessibilityLabel("\(dictation.languageLabel), on-device").accessibilityIdentifier("dictation-language")
    }

    private var voiceDock: some View {
        let active = dictation.phase == .preparing || dictation.phase == .listening || dictation.phase == .finishing
        return HStack(spacing: 10) {
            if active {
                Button { dictation.cancelCurrent() } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(Brand.ink)
                        .frame(width: 34, height: 34)
                        .background(Circle().fill(Brand.line))
                        .frame(width: 44, height: 44)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Cancel dictation")
            }

            Group {
                if !reduceMotion && active {
                    DotScopeView(phase: dictation.phase, levels: dictation.waveLevels, tick: dictation.levelTick)
                        .frame(maxWidth: .infinity, minHeight: 32, maxHeight: 32)
                } else {
                    HStack(spacing: 10) {
                        if dictation.phase == .listening {
                            DictationElapsedLabel(color: palette.muted)
                        } else {
                            Text(phaseCopy.capsuleHint)
                                .font(.system(.caption, design: .monospaced).weight(.medium))
                                .foregroundColor(palette.muted)
                                .lineLimit(1)
                        }
                        Spacer(minLength: 4)
                    }
                }
            }
            .padding(.horizontal, !reduceMotion && active ? 10 : 14)
            .frame(height: 44)
            .frame(maxWidth: .infinity)
            .background {
                Capsule()
                    .fill(Brand.surface)
                    .overlay { Capsule().strokeBorder(palette.line, lineWidth: 1) }
            }

            Button { dictation.toggle() } label: {
                Group {
                    if dictation.phase == .finishing || dictation.phase == .preparing {
                        ProgressView()
                            .progressViewStyle(.circular)
                            .tint(.white)
                            .scaleEffect(0.85)
                    } else {
                        Image(systemName: phaseCopy.icon)
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundColor(.white)
                    }
                }
                .frame(width: 44, height: 44)
                .background(Circle().fill(Brand.accentStrong))
                .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(dictation.phase == .finishing)
            .accessibilityLabel(phaseCopy.action)
            .accessibilityIdentifier("mic")
        }
        .animation(reduceMotion ? nil : .timingCurve(0.22, 1, 0.36, 1, duration: 0.22), value: dictation.phase)
    }

    private var transcriptSurface: some View {
        VStack(alignment: .leading, spacing: 14) {
            AtelierHeading(text: "Transcript").accessibilityAddTraits(.isHeader)
            transcript.font(.body).lineSpacing(5).frame(maxWidth: .infinity, minHeight: 106, alignment: .topLeading)
            AtelierHairline(color: palette.line)
            AdaptiveRow(14, 4) { copyButton; clearButton }
        }.atelierCard(fill: Brand.surface, border: palette.line)
    }

    private var copyButton: some View {
        let copied = copiedText == dictation.committed
        return Button {
            UIPasteboard.general.string = dictation.committed; SharedStore.latestDictation = dictation.committed; copiedText = dictation.committed
        } label: { Label(copied ? "Copied" : "Copy text", systemImage: copied ? "checkmark" : "doc.on.doc").frame(minHeight: 44) }
        .buttonStyle(.borderless).tint(Brand.accentText)
        .accessibilityHint("Copies the transcript so you can paste it into another app.")
        .disabled(dictation.committed.isEmpty || dictation.phase == .finishing)
    }

    private var clearButton: some View {
        Button(role: .destructive) { dictation.clear(); copiedText = nil } label: {
            Label("Clear", systemImage: "trash").frame(minHeight: 44)
        }.buttonStyle(.borderless).disabled(!dictation.canClear)
    }

    @ViewBuilder private var transcript: some View {
        if dictation.committed.isEmpty && dictation.partial.isEmpty {
            Text("Your words will appear here as you speak.").foregroundColor(palette.muted)
        } else {
            (Text(dictation.committed).foregroundColor(Brand.ink)
                + Text(dictation.committed.isEmpty || dictation.partial.isEmpty ? "" : " ")
                + Text(dictation.partial).foregroundColor(palette.muted)).textSelection(.enabled)
        }
    }

    private var phaseCopy: (title: String, detail: String, action: String, icon: String, capsuleHint: String) {
        switch dictation.phase {
        case .idle: return ("Ready to dictate", "Tap Start to turn speech into text on this device.", "Start dictation", "mic.fill", "Ready")
        case .preparing: return ("Checking access", "Humming is checking speech and microphone permissions.", "Cancel", "xmark", "Starting")
        case .listening: return ("Listening", "Tap Stop when you’re done. Your words stay on this device.", "Stop dictation", "checkmark", "Listening")
        case .finishing: return ("Microphone off", "Finishing the last words on this device.", "Finishing dictation", "hourglass", "Finishing")
        case .unavailable(let message): return ("Dictation unavailable", message, "Try again", "arrow.clockwise", "Unavailable")
        }
    }
}

private struct AdaptiveRow<Content: View>: View {
    let hSpacing, vSpacing: CGFloat
    @ViewBuilder let content: () -> Content
    init(_ hSpacing: CGFloat, _ vSpacing: CGFloat, @ViewBuilder content: @escaping () -> Content) {
        self.hSpacing = hSpacing; self.vSpacing = vSpacing; self.content = content
    }
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: hSpacing, content: content).fixedSize(horizontal: true, vertical: false)
            VStack(alignment: .leading, spacing: vSpacing, content: content)
        }
    }
}

private struct DictatePalette {
    let highContrast: Bool
    var muted: Color { highContrast ? Brand.ink : Brand.muted }
    var line: Color { highContrast ? Brand.ink.opacity(0.48) : Brand.line }
}

private struct DictationElapsedLabel: View {
    let color: Color
    @State private var startedAt = Date()
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()
    @State private var now = Date()

    var body: some View {
        let secs = max(0, Int(now.timeIntervalSince(startedAt)))
        Text(String(format: "%d:%02d", secs / 60, secs % 60))
            .font(.system(.caption, design: .monospaced).weight(.medium))
            .monospacedDigit()
            .foregroundColor(color)
            .onReceive(timer) { now = $0 }
            .onAppear { startedAt = Date(); now = startedAt }
    }
}
