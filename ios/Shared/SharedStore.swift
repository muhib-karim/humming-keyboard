import Foundation
import SwiftUI
import UIKit

/// State shared between the app and keyboard extension via the App Group when signed, or local defaults otherwise.
enum SharedStore {
    static let groupID = "group.com.humming.ios"
    static let defaults: UserDefaults = UserDefaults(suiteName: groupID) ?? .standard
    static var autoCorrect: Bool {
        get { defaults.object(forKey: "auto_correct") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "auto_correct") }
    }
    static var cancelAutoCorrectOnErase: Bool {
        get { defaults.object(forKey: "cancel_autocorrect_on_erase") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "cancel_autocorrect_on_erase") }
    }
    static var customWords: [String] {
        get { defaults.stringArray(forKey: "custom_words") ?? [] }
        set { defaults.set(newValue, forKey: "custom_words") }
    }
    static var voiceEdit: Bool {
        get { defaults.object(forKey: "voice_edit") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "voice_edit") }
    }
    static var latestDictation: String {
        get { defaults.string(forKey: "latest_dictation") ?? "" }
        set { defaults.set(newValue, forKey: "latest_dictation") }
    }
    static var latestUtterance: String {
        get { defaults.string(forKey: "latest_utterance") ?? "" }
        set { defaults.set(newValue, forKey: "latest_utterance") }
    }
}

/// Humming's Atelier Ink & Alabaster tokens (`DESIGN.md` v3.0).
enum Brand {
    static let paper = adaptive(0xFAF8F5, 0x0E0D0F), surface = adaptive(0xFFFFFF, 0x161518)
    static let surfaceSecondary = adaptive(0xF2EFEA, 0x1F1D22), line = adaptive(0xE5E0D8, 0x2A2730)
    static let lineStrong = adaptive(0xCBC3B7, 0x3E3A46), ink = adaptive(0x181715, 0xF4F1EC)
    static let muted = adaptive(0x5C5750, 0xA39D95), accent = adaptive(0xB8385C, 0xE56B8A)
    static let accentStrong = adaptive(0xA02E4F, 0xC23E61), accentText = adaptive(0x9A2B4B, 0xEE7D99)
    static let ok = adaptive(0x15693F, 0x56D496), rec = adaptive(0xC42344, 0xFF5270)

    private static func adaptive(_ lightHex: UInt32, _ darkHex: UInt32) -> Color {
        Color(UIColor { traits in
            let hex = traits.userInterfaceStyle == .dark ? darkHex : lightHex
            return UIColor(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
                           blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
        })
    }
}

struct AtelierHeading: View {
    let text: String; var style: Font.TextStyle = .headline; var color: Color = Brand.ink
    var body: some View { Text(text).font(.system(style, design: .serif).weight(.semibold)).foregroundColor(color).textCase(nil) }
}

struct AtelierHairline: View {
    var color: Color = Brand.line
    var body: some View { Rectangle().fill(color).frame(height: 1).allowsHitTesting(false).accessibilityHidden(true) }
}

struct AtelierPill: View {
    let text: String
    var body: some View {
        Text(text).font(.system(.caption, design: .monospaced).weight(.medium)).foregroundColor(Brand.muted)
            .padding(.horizontal, 8).padding(.vertical, 3)
            .background { Capsule().fill(Brand.surfaceSecondary).overlay { Capsule().strokeBorder(Brand.line, lineWidth: 1) } }
    }
}

extension View {
    func atelierSurface(fill: Color = Brand.surface, border: Color = Brand.line, radius: CGFloat = 12) -> some View {
        background {
            RoundedRectangle(cornerRadius: radius, style: .continuous).fill(fill)
                .overlay { RoundedRectangle(cornerRadius: radius, style: .continuous).strokeBorder(border, lineWidth: 1) }
                .accessibilityHidden(true)
        }
    }
    func atelierCard(fill: Color = Brand.surface, border: Color = Brand.line) -> some View {
        padding(16).frame(maxWidth: .infinity, alignment: .leading).atelierSurface(fill: fill, border: border)
    }
}
