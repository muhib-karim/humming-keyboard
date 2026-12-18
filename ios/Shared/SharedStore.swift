import Foundation
import SwiftUI
import UIKit

/// State the app and the keyboard extension share: the latest dictation, through an App Group when the signing
/// identity carries one, otherwise each side's own defaults (the keyboard then offers the clipboard instead).
enum SharedStore {
    static let groupID = "group.com.humming.ios"
    static let defaults: UserDefaults = UserDefaults(suiteName: groupID) ?? .standard
    private static let latestKey = "latest_dictation"

    private static let voiceEditKey = "voice_edit"
    /// Edit by voice (1.8, default on): a dictated "change X to Y", "delete X", "capitalize X" or "undo that" edits
    /// the text before the cursor instead of being typed (HummingCore VoiceEdit, same rules as Android and the core).
    static var voiceEdit: Bool {
        get { defaults.object(forKey: voiceEditKey) as? Bool ?? true }
        set { defaults.set(newValue, forKey: voiceEditKey) }
    }

    static var latestDictation: String {
        get { defaults.string(forKey: latestKey) ?? "" }
        set { defaults.set(newValue, forKey: latestKey) }
    }

    private static let utteranceKey = "latest_utterance"
    /// The raw words of the latest recording (every recognition chunk since the mic was turned on), before
    /// clean-up (1.8): what edit by voice reads, so an
    /// earlier recording in `latestDictation` or a clean-up rule can't turn dictation into a command or hide one.
    static var latestUtterance: String {
        get { defaults.string(forKey: utteranceKey) ?? "" }
        set { defaults.set(newValue, forKey: utteranceKey) }
    }
}

/// Humming's Atelier Ink & Alabaster tokens: the same palette as Android, desktop, and web (`DESIGN.md` v3.0).
enum Brand {
    /// Primary page & app canvas: Archival Alabaster `#FAF8F5` (light) / Obsidian Velour `#0E0D0F` (dark).
    static let paper = adaptive(0xFAF8F5, 0x0E0D0F)
    /// Elevated card & surface: `#FFFFFF` (light) / `#161518` (dark).
    static let surface = adaptive(0xFFFFFF, 0x161518)
    /// Recessed secondary surface: `#F2EFEA` (light) / `#1F1D22` (dark).
    static let surfaceSecondary = adaptive(0xF2EFEA, 0x1F1D22)
    /// 1px structural hairline divider: `#E5E0D8` (light) / `#2A2730` (dark).
    static let line = adaptive(0xE5E0D8, 0x2A2730)
    /// Active control & keycap border: `#CBC3B7` (light) / `#3E3A46` (dark).
    static let lineStrong = adaptive(0xCBC3B7, 0x3E3A46)
    /// Primary headings & dictated copy: `#181715` (light) / `#F4F1EC` (dark).
    static let ink = adaptive(0x181715, 0xF4F1EC)
    /// Labels, metadata & captions: `#5C5750` (light) / `#A39D95` (dark).
    static let muted = adaptive(0x5C5750, 0xA39D95)
    /// Rose Garnet accent (live voice meter, active state, focus ring): `#B8385C` (light) / `#E56B8A` (dark).
    static let accent = adaptive(0xB8385C, 0xE56B8A)
    /// Primary filled CTA button & Enter key with white text: `#A02E4F` (light) / `#C23E61` (dark).
    static let accentStrong = adaptive(0xA02E4F, 0xC23E61)
    /// Inline links, micro-kickers & active tab accents: `#9A2B4B` (light) / `#EE7D99` (dark).
    static let accentText = adaptive(0x9A2B4B, 0xEE7D99)
    /// Verified offline / pass status only: `#15693F` (light) / `#56D496` (dark).
    static let ok = adaptive(0x15693F, 0x56D496)
    /// Live recording state dot only: `#C42344` (light) / `#FF5270` (dark).
    static let rec = adaptive(0xC42344, 0xFF5270)

    private static func adaptive(_ lightHex: UInt32, _ darkHex: UInt32) -> Color {
        Color(UIColor { traits in
            let hex = traits.userInterfaceStyle == .dark ? darkHex : lightHex
            return UIColor(
                red: CGFloat((hex >> 16) & 0xFF) / 255,
                green: CGFloat((hex >> 8) & 0xFF) / 255,
                blue: CGFloat(hex & 0xFF) / 255,
                alpha: 1
            )
        })
    }
}
