import Foundation
import SwiftUI
import UIKit

/// State the app and the keyboard extension share: the latest dictation, through an App Group when the signing
/// identity carries one, otherwise each side's own defaults (the keyboard then offers the clipboard instead).
enum SharedStore {
    static let groupID = "group.com.humming.ios"
    static let defaults: UserDefaults = UserDefaults(suiteName: groupID) ?? .standard
    private static let latestKey = "latest_dictation"

    static var latestDictation: String {
        get { defaults.string(forKey: latestKey) ?? "" }
        set { defaults.set(newValue, forKey: latestKey) }
    }

    /// One-way cleanup of retired external-edit settings and raw speech, from the app process only.
    static func clearLegacyVoiceEdit() {
        defaults.removeObject(forKey: "voice_edit")
        defaults.removeObject(forKey: "latest_utterance")
    }
}

/// Humming's colours: the same tokens as Android and desktop (docs/BRAND.md "Design tokens").
enum Brand {
    /// Brand fill: icons, rings, tints. Not for small text (3.6:1 on white).
    static let accent = Color(red: 0xE5 / 255, green: 0x48 / 255, blue: 0x6B / 255)
    /// Filled controls with white text (4.95:1).
    static let accentStrong = Color(red: 0xC9 / 255, green: 0x3A / 255, blue: 0x5B / 255)
    /// Accent text: #C93A5B on light (4.6:1+), #F0607F on dark (5.5:1+).
    static let accentText = Color(UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 0xF0 / 255, green: 0x60 / 255, blue: 0x7F / 255, alpha: 1)
            : UIColor(red: 0xC9 / 255, green: 0x3A / 255, blue: 0x5B / 255, alpha: 1)
    })
    static let ink = Color(red: 0x0F / 255, green: 0x0F / 255, blue: 0x13 / 255)
}
