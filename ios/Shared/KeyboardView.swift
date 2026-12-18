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

    @State private var shifted = true
    @State private var numbers = false
    private let letters = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
    private let symbols = ["1234567890", "-/:;()$&@\"", ".,?!'"]

    var body: some View {
        let rows = numbers ? symbols : letters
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
        .padding(.horizontal, 4).padding(.vertical, 6).background(Brand.surfaceSecondary)
        .overlay(alignment: .top) { AtelierHairline() }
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
