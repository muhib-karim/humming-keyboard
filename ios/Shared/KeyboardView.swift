import HummingCore
import SwiftUI
import UIKit

/// Humming keyboard layout shared between the keyboard extension and the app's Keyboard tab preview.
/// Keys remain visible and stationary during dictation; only the 40pt top suggestion strip morphs.
struct KeyboardView: View {
    var dictation: String
    var showGlobe: Bool
    var canPaste: Bool = false
    var onInsert: (String) -> Void
    var onBackspace: () -> Void
    var onNextKeyboard: () -> Void = {}
    var onPaste: () -> Void = {}
    var onInsertDictation: ((String) -> Void)? = nil
    var suggestions: [String] = []
    var onSelectSuggestion: ((String) -> Void)? = nil
    var canUndoDictation: Bool = false
    var onUndoDictation: (() -> Void)? = nil
    var onDismissUndo: (() -> Void)? = nil
    var onMoveCursor: ((Int) -> Void)? = nil
    var onDeleteWord: (() -> Void)? = nil
    var voicePhase: DictationSession.Phase = .idle
    var voicePartial: String = ""
    var voiceLevels: [Float] = []
    var voiceLevel: Float = 0
    var voiceTick: Int = 0
    var voiceHandoffNotice: String? = nil
    var onMicTap: (() -> Void)? = nil
    var onMicHoldStart: (() -> Void)? = nil
    var onMicHoldEnd: (() -> Void)? = nil
    var onVoiceCancel: (() -> Void)? = nil
    var onDismissNotice: (() -> Void)? = nil

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shifted = true
    @State private var numbers = false
    @State private var moreSymbols = false
    @State private var spaceDragged = false
    @State private var spaceLastStep = 0
    @State private var deleteWordArmed = false
    @State private var micPressed = false
    @State private var isMicHeld = false
    @State private var micHoldWork: DispatchWorkItem?

    private let letters = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    private let symbols = ["1234567890", "-/:;()$&@\"", ".,?!'"]
    private let altSymbols = ["[]{}#%^*+=", "_\\|~<>€£¥•", ".,?!'"]

    private var hasSuggestions: Bool { suggestions.contains { !$0.isEmpty } }

    var body: some View {
        let rows = numbers ? (moreSymbols ? altSymbols : symbols) : letters
        VStack(spacing: 8) {
            strip
                .animation(
                    reduceMotion ? nil : .timingCurve(0.22, 1, 0.36, 1, duration: 0.22),
                    value: voicePhase
                )
            row(rows[0])
            row(rows[1]).padding(.horizontal, numbers ? 0 : 16)
            HStack(spacing: 6) {
                keyBtn(
                    numbers ? (moreSymbols ? "123" : "#+=") : (shifted ? "\u{21E7}" : "\u{21EA}"),
                    size: 16,
                    fill: Brand.line,
                    width: 44
                ) {
                    if numbers { moreSymbols.toggle() } else { shifted.toggle() }
                }
                row(rows[2])
                deleteKey
            }
            HStack(spacing: 6) {
                keyBtn(numbers ? "ABC" : "123", size: 16, fill: Brand.line, width: 52) {
                    numbers.toggle()
                    if !numbers { moreSymbols = false }
                }
                if showGlobe { keyBtn("\u{1F310}", size: 16, fill: Brand.line, width: 44, action: onNextKeyboard) }
                spaceKey
                keyBtn("return", size: 16, weight: .semibold, color: .white, fill: Brand.accentStrong, border: Brand.accentStrong, width: 80) { onInsert("\n") }
            }
        }
        .padding(.horizontal, 4).padding(.vertical, 6).background(Brand.surfaceSecondary)
        .overlay(alignment: .top) { AtelierHairline() }
        .onDisappear {
            micHoldWork?.cancel()
            micHoldWork = nil
            micPressed = false
            isMicHeld = false
        }
    }

    @ViewBuilder
    private var strip: some View {
        Group {
            if voicePhase != .idle {
                activeVoiceStrip
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .trailing)))
            } else if let notice = voiceHandoffNotice {
                handoffNoticeStrip(notice)
                    .transition(.opacity)
            } else {
                idleStrip
                    .transition(.opacity)
            }
        }
        .frame(height: 40)
        .padding(.horizontal, 4)
    }

    private var activeVoiceStrip: some View {
        HStack(spacing: 6) {
            Button { onVoiceCancel?() } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(Brand.ink)
                    .frame(width: 28, height: 28)
                    .background(Circle().fill(Brand.line))
                    .frame(width: 36, height: 36)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Cancel dictation")

            Group {
                if !reduceMotion && !isUnavailableVoicePhase {
                    DotScopeView(phase: voicePhase, levels: voiceLevels, tick: voiceTick)
                        .frame(maxWidth: .infinity, minHeight: 32, maxHeight: 32)
                } else {
                    Text(voiceStripText)
                        .font(.footnote.weight(voicePartial.isEmpty ? .regular : .medium))
                        .foregroundColor(voicePartial.isEmpty ? Brand.muted : Brand.ink)
                        .lineLimit(1)
                        .truncationMode(.head)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(.horizontal, !reduceMotion && !isUnavailableVoicePhase ? 8 : 12)
            .frame(height: 34)
            .frame(maxWidth: .infinity)
            .background {
                Capsule()
                    .fill(Brand.surface)
                    .overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) }
            }

            Button { onMicTap?() } label: {
                Group {
                    if voicePhase == .finishing || voicePhase == .preparing {
                        ProgressView()
                            .progressViewStyle(.circular)
                            .tint(.white)
                            .scaleEffect(0.7)
                    } else if case .unavailable = voicePhase {
                        Image(systemName: "mic.fill")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundColor(.white)
                    } else {
                        Image(systemName: "checkmark")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(.white)
                    }
                }
                .frame(width: 28, height: 28)
                .background(Circle().fill(Brand.accentStrong))
                .frame(width: 36, height: 36)
                .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .disabled(voicePhase == .finishing)
            .accessibilityLabel("Finish dictation")
        }
    }

    private func handoffNoticeStrip(_ notice: String) -> some View {
        HStack(spacing: 8) {
            Text(notice)
                .font(.caption)
                .foregroundColor(Brand.ink)
                .lineLimit(1)
                .truncationMode(.tail)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button { onDismissNotice?() } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(Brand.muted)
                    .frame(width: 24, height: 24)
                    .background(Circle().fill(Brand.line))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Dismiss notice")
        }
        .padding(.leading, 12)
        .padding(.trailing, 5)
        .frame(height: 34)
        .frame(maxWidth: .infinity)
        .background {
            Capsule()
                .fill(Brand.surface)
                .overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) }
        }
    }

    private var idleStrip: some View {
        HStack(spacing: 6) {
            if canUndoDictation {
                undoDictationStrip
            } else if hasSuggestions {
                suggestionsStrip
            } else if !dictation.isEmpty {
                Button { (onInsertDictation ?? onInsert)(dictation) } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "waveform")
                        Text(dictation).lineLimit(1).truncationMode(.tail)
                    }
                    .font(.footnote.weight(.semibold)).foregroundColor(.white)
                    .padding(.horizontal, 12).padding(.vertical, 7)
                    .background(Capsule().fill(Brand.accentStrong))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Insert your latest dictation")
                Spacer(minLength: 0)
            } else if canPaste {
                Button(action: onPaste) {
                    Label("Paste", systemImage: "doc.on.clipboard")
                        .font(.footnote.weight(.semibold))
                        .foregroundColor(Brand.accentText)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background {
                            Capsule()
                                .fill(Brand.surface)
                                .overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) }
                        }
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Paste")
                Spacer(minLength: 0)
            } else {
                Label("Dictate in the Humming app, then tap here to insert", systemImage: "mic")
                    .font(.footnote).foregroundColor(Brand.muted).lineLimit(1)
                Spacer(minLength: 0)
            }

            if canPaste && !dictation.isEmpty && !canUndoDictation && !hasSuggestions {
                Button(action: onPaste) {
                    Image(systemName: "doc.on.clipboard")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundColor(Brand.accentText)
                        .frame(width: 30, height: 30)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Paste")
            }

            if onMicTap != nil || onMicHoldStart != nil {
                micButton
            }
        }
    }

    private var undoDictationStrip: some View {
        HStack(spacing: 6) {
            Button { onUndoDictation?() } label: {
                Label("Undo dictation", systemImage: "arrow.uturn.backward")
                    .font(.footnote.weight(.semibold))
                    .foregroundColor(Brand.accentText)
                    .padding(.horizontal, 12)
                    .frame(height: 30)
                    .background {
                        Capsule()
                            .fill(Brand.surface)
                            .overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) }
                    }
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Undo dictation")

            Button { onDismissUndo?() } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(Brand.muted)
                    .frame(width: 24, height: 24)
                    .background(Circle().fill(Brand.line))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Dismiss undo")

            Spacer(minLength: 0)
        }
    }

    private var suggestionsStrip: some View {
        HStack(spacing: 0) {
            ForEach(0..<SteadyStrip.slotCount, id: \.self) { index in
                let slot = index < suggestions.count ? suggestions[index] : ""
                if index > 0 {
                    Rectangle()
                        .fill(Brand.line)
                        .frame(width: 1, height: 18)
                        .accessibilityHidden(true)
                }
                if !slot.isEmpty {
                    Button { onSelectSuggestion?(slot) } label: {
                        Text(slot)
                            .font(.footnote.weight(index == 1 ? .semibold : .regular))
                            .foregroundColor(index == 1 ? Brand.accentText : Brand.ink)
                            .lineLimit(1)
                            .truncationMode(.tail)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Suggestion \(slot)")
                } else {
                    Color.clear
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .accessibilityHidden(true)
                }
            }
        }
        .frame(maxWidth: .infinity)
    }

    private var micButton: some View {
        Image(systemName: "mic.fill")
            .font(.system(size: 13, weight: .semibold))
            .foregroundColor(.white)
            .frame(width: 28, height: 28)
            .background(Circle().fill(Brand.accentStrong))
            .scaleEffect(isMicHeld ? 0.92 : 1)
            .frame(width: 36, height: 36)
            .contentShape(Circle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        guard !micPressed else { return }
                        micPressed = true
                        guard onMicHoldStart != nil || onMicHoldEnd != nil else { return }
                        let work = DispatchWorkItem {
                            guard micPressed else { return }
                            isMicHeld = true
                            if let start = onMicHoldStart {
                                start()
                            } else {
                                onMicTap?()
                            }
                        }
                        micHoldWork?.cancel()
                        micHoldWork = work
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35, execute: work)
                    }
                    .onEnded { _ in
                        micHoldWork?.cancel()
                        micHoldWork = nil
                        let wasHeld = isMicHeld
                        micPressed = false
                        isMicHeld = false
                        if wasHeld {
                            if let end = onMicHoldEnd {
                                end()
                            } else {
                                onMicTap?()
                            }
                        } else {
                            onMicTap?()
                        }
                    }
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Dictate with Humming")
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { onMicTap?() }
    }

    private var spaceKey: some View {
        Text("space")
            .font(.system(size: 16, weight: .regular))
            .foregroundColor(spaceDragged ? Brand.accentText : Brand.ink)
            .frame(maxWidth: .infinity, minHeight: 42)
            .atelierSurface(fill: Brand.surface, border: spaceDragged ? Brand.accent : Brand.lineStrong, radius: 6)
            .contentShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let dx = value.translation.width
                        let dy = value.translation.height
                        if !spaceDragged {
                            guard abs(dx) >= 8, abs(dx) > abs(dy) else { return }
                            spaceDragged = true
                        }
                        let step = Int((dx / 10).rounded(.towardZero))
                        let delta = step - spaceLastStep
                        if delta != 0 {
                            spaceLastStep = step
                            UISelectionFeedbackGenerator().selectionChanged()
                            onMoveCursor?(delta)
                        }
                    }
                    .onEnded { _ in
                        let didDrag = spaceDragged
                        spaceDragged = false
                        spaceLastStep = 0
                        if !didDrag {
                            onInsert(" ")
                        }
                    }
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("space")
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { onInsert(" ") }
    }

    private var deleteKey: some View {
        Text("\u{232B}")
            .font(.system(size: 16, weight: .regular))
            .foregroundColor(deleteWordArmed ? Brand.accentText : Brand.ink)
            .frame(width: 44, height: 42)
            .atelierSurface(
                fill: deleteWordArmed ? Brand.accent.opacity(0.18) : Brand.line,
                border: deleteWordArmed ? Brand.accent : Brand.lineStrong,
                radius: 6
            )
            .contentShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        deleteWordArmed = value.translation.width <= -24 && abs(value.translation.width) > abs(value.translation.height)
                    }
                    .onEnded { value in
                        let shouldDeleteWord = value.translation.width <= -24 && abs(value.translation.width) > abs(value.translation.height)
                        deleteWordArmed = false
                        if shouldDeleteWord {
                            UISelectionFeedbackGenerator().selectionChanged()
                            if let onDeleteWord = onDeleteWord {
                                onDeleteWord()
                            } else {
                                onBackspace()
                            }
                        } else {
                            onBackspace()
                        }
                    }
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\u{232B}")
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { onBackspace() }
    }

    private var isUnavailableVoicePhase: Bool {
        if case .unavailable = voicePhase { return true }
        return false
    }

    private var voiceStripText: String {
        if !voicePartial.isEmpty { return voicePartial }
        switch voicePhase {
        case .listening: return "Listening"
        case .preparing: return "Starting"
        case .finishing: return "Finishing"
        case .unavailable(let message): return message
        case .idle: return ""
        }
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
