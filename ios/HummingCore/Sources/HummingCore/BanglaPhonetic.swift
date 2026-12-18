import Foundation

/// Avro-style Bangla phonetic transliterator with 100% parity to
/// `rust/humming-core/src/bangla.rs` and `keyboard/app/src/main/kotlin/com/humming/keyboard/BanglaPhonetic.kt`.
public enum BanglaPhonetic {
    private static let hasanta = "\u{09CD}" // ্

    @inline(__always)
    private static func isAsciiAlpha(_ v: UInt32) -> Bool {
        (0x41...0x5A).contains(v) || (0x61...0x7A).contains(v)
    }

    @inline(__always)
    private static func isAsciiDigit(_ v: UInt32) -> Bool {
        (0x30...0x39).contains(v)
    }

    @inline(__always)
    private static func isVowelLetter(_ v: UInt32) -> Bool {
        switch v {
        case 0x61, 0x65, 0x69, 0x6F, 0x75, // a, e, i, o, u
             0x41, 0x45, 0x49, 0x4F, 0x55: // A, E, I, O, U
            return true
        default:
            return false
        }
    }

    @inline(__always)
    private static func isKeptCapital(_ v: UInt32) -> Bool {
        switch v {
        case 0x4F, 0x49, 0x55, 0x54, 0x44, 0x4E, 0x52, 0x53: // O, I, U, T, D, N, R, S
            return true
        default:
            return false
        }
    }

    /// True for a plain Latin-only word eligible for Bangla phonetic transliteration.
    public static func isPhoneticInput(_ word: String) -> Bool {
        !word.isEmpty && word.utf8.allSatisfy { (0x41...0x5A).contains($0) || (0x61...0x7A).contains($0) }
    }

    private static func normalizeScalars(_ latin: String) -> [UInt32] {
        let raw = Array(latin.unicodeScalars)
        var out: [UInt32] = []
        out.reserveCapacity(raw.count)
        for (i, scalar) in raw.enumerated() {
            let v = scalar.value
            if (0x41...0x5A).contains(v) {
                let keep = isKeptCapital(v) || (v == 0x47 && i > 0 && raw[i - 1].value == 0x4E) // 'G' after 'N'
                out.append(keep ? v : v + 32)
            } else {
                out.append(v)
            }
        }
        return out
    }

    @inline(__always)
    private static func matchVowel(_ s: [UInt32], at i: Int) -> (len: Int, full: String, sign: String)? {
        let n = s.count - i
        if n >= 3 && s[i] == 0x72 && s[i + 1] == 0x72 && s[i + 2] == 0x69 { // "rri"
            return (3, "\u{098B}", "\u{09C3}") // ঋ, ৃ
        }
        if n >= 2 {
            let a = s[i], b = s[i + 1]
            if a == 0x4F && b == 0x49 { return (2, "\u{0990}", "\u{09C8}") } // "OI" -> ঐ, ৈ
            if a == 0x4F && b == 0x55 { return (2, "\u{0994}", "\u{09CC}") } // "OU" -> ঔ, ৌ
            if a == 0x6F && b == 0x6F { return (2, "\u{0989}", "\u{09C1}") } // "oo" -> উ, ু
            if a == 0x65 && b == 0x65 { return (2, "\u{0988}", "\u{09C0}") } // "ee" -> ঈ, ী
        }
        switch s[i] {
        case 0x61: return (1, "\u{0986}", "\u{09BE}") // 'a' -> আ, া
        case 0x69: return (1, "\u{0987}", "\u{09BF}") // 'i' -> ই, ি
        case 0x49: return (1, "\u{0988}", "\u{09C0}") // 'I' -> ঈ, ী
        case 0x75: return (1, "\u{0989}", "\u{09C1}") // 'u' -> উ, ু
        case 0x55: return (1, "\u{098A}", "\u{09C2}") // 'U' -> ঊ, ূ
        case 0x65: return (1, "\u{098F}", "\u{09C7}") // 'e' -> এ, ে
        case 0x4F: return (1, "\u{0993}", "\u{09CB}") // 'O' -> ও, ো
        case 0x6F: return (1, "\u{0985}", "")         // 'o' -> অ, ""
        default: return nil
        }
    }

    @inline(__always)
    private static func matchConsonant(_ s: [UInt32], at i: Int) -> (len: Int, text: String)? {
        let n = s.count - i
        if n >= 3 {
            let a = s[i], b = s[i + 1], c = s[i + 2]
            if a == 0x6B && b == 0x6B && c == 0x68 { return (3, "\u{0995}\u{09CD}\u{09B7}") } // "kkh" -> ক্ষ
            if a == 0x63 && b == 0x68 && c == 0x68 { return (3, "\u{099B}") }                 // "chh" -> ছ
        }
        if n >= 2 {
            let a = s[i], b = s[i + 1]
            switch (a, b) {
            case (0x6B, 0x68): return (2, "\u{0996}") // "kh" -> খ
            case (0x67, 0x67): return (2, "\u{099C}\u{09CD}\u{099E}") // "gg" -> জ্ঞ
            case (0x67, 0x68): return (2, "\u{0998}") // "gh" -> ঘ
            case (0x4E, 0x67): return (2, "\u{0999}") // "Ng" -> ঙ
            case (0x4E, 0x47): return (2, "\u{099E}") // "NG" -> ঞ
            case (0x63, 0x68): return (2, "\u{099A}") // "ch" -> চ
            case (0x6A, 0x68): return (2, "\u{099D}") // "jh" -> ঝ
            case (0x54, 0x68): return (2, "\u{09A0}") // "Th" -> ঠ
            case (0x44, 0x68): return (2, "\u{09A2}") // "Dh" -> ঢ
            case (0x74, 0x68): return (2, "\u{09A5}") // "th" -> থ
            case (0x64, 0x68): return (2, "\u{09A7}") // "dh" -> ধ
            case (0x70, 0x68): return (2, "\u{09AB}") // "ph" -> ফ
            case (0x62, 0x68): return (2, "\u{09AD}") // "bh" -> ভ
            case (0x52, 0x68): return (2, "\u{09A2}\u{09BC}") // "Rh" -> ঢ় (U+09A2 U+09BC)
            case (0x53, 0x68): return (2, "\u{09B7}") // "Sh" -> ষ
            case (0x73, 0x68): return (2, "\u{09B6}") // "sh" -> শ
            default: break
            }
        }
        switch s[i] {
        case 0x6B, 0x71: return (1, "\u{0995}") // 'k', 'q' -> ক
        case 0x78:       return (1, "\u{0995}\u{09CD}\u{09B8}") // 'x' -> ক্স
        case 0x67:       return (1, "\u{0997}") // 'g' -> গ
        case 0x63:       return (1, "\u{099A}") // 'c' -> চ
        case 0x6A:       return (1, "\u{099C}") // 'j' -> জ
        case 0x54:       return (1, "\u{099F}") // 'T' -> ট
        case 0x44:       return (1, "\u{09A1}") // 'D' -> ড
        case 0x4E:       return (1, "\u{09A3}") // 'N' -> ণ
        case 0x74:       return (1, "\u{09A4}") // 't' -> ত
        case 0x64:       return (1, "\u{09A6}") // 'd' -> দ
        case 0x6E:       return (1, "\u{09A8}") // 'n' -> ন
        case 0x66:       return (1, "\u{09AB}") // 'f' -> ফ
        case 0x70:       return (1, "\u{09AA}") // 'p' -> প
        case 0x76:       return (1, "\u{09AD}") // 'v' -> ভ
        case 0x62:       return (1, "\u{09AC}") // 'b' -> ব
        case 0x6D:       return (1, "\u{09AE}") // 'm' -> ম
        case 0x7A:       return (1, "\u{09AF}") // 'z' -> য
        case 0x72:       return (1, "\u{09B0}") // 'r' -> র
        case 0x6C:       return (1, "\u{09B2}") // 'l' -> ল
        case 0x52:       return (1, "\u{09A1}\u{09BC}") // 'R' -> ড় (U+09A1 U+09BC)
        case 0x53:       return (1, "\u{09B6}") // 'S' -> শ
        case 0x73:       return (1, "\u{09B8}") // 's' -> স
        case 0x68:       return (1, "\u{09B9}") // 'h' -> হ
        default:         return nil
        }
    }

    /// Transliterate romanized Bangla into Bangla Unicode script (100% parity with `bangla.rs` and `BanglaPhonetic.kt`).
    public static func transliterate(_ latin: String) -> String {
        if latin.isEmpty { return "" }
        let s = normalizeScalars(latin)
        var out = ""
        out.reserveCapacity(s.count * 2)
        var afterConsonant = false
        var joinable = false
        var wordStart = true
        var i = 0

        while i < s.count {
            let b = s[i]
            if isAsciiDigit(b) {
                if let digit = Unicode.Scalar(0x09E6 + (b - 0x30)) {
                    out.unicodeScalars.append(digit)
                }
                afterConsonant = false
                joinable = false
                wordStart = true
                i += 1
                continue
            }
            if !isAsciiAlpha(b) {
                if let scalar = Unicode.Scalar(b) {
                    out.unicodeScalars.append(scalar)
                }
                afterConsonant = false
                joinable = false
                wordStart = true
                i += 1
                continue
            }

            if wordStart && i + 2 <= s.count && b == 0x6F { // 'o'
                if s[i + 1] == 0x69 { // "oi"
                    out += "\u{0990}" // ঐ
                    afterConsonant = false
                    joinable = false
                    wordStart = false
                    i += 2
                    continue
                }
                if s[i + 1] == 0x75 { // "ou"
                    out += "\u{0994}" // ঔ
                    afterConsonant = false
                    joinable = false
                    wordStart = false
                    i += 2
                    continue
                }
            }

            if i + 2 <= s.count && b == 0x6E && s[i + 1] == 0x67 { // "ng"
                let nextIsVowel = (i + 2 < s.count) && isVowelLetter(s[i + 2])
                if nextIsVowel {
                    if joinable { out += hasanta }
                    out += "\u{0999}" // ঙ
                    afterConsonant = true
                    joinable = true
                } else {
                    out += "\u{0982}" // ং
                    afterConsonant = false
                    joinable = false
                }
                wordStart = false
                i += 2
                continue
            }

            if b == 0x79 || b == 0x77 { // 'y' or 'w'
                if joinable {
                    out += hasanta
                    out += (b == 0x79) ? "\u{09AF}" : "\u{09AC}" // য : ব
                    afterConsonant = true
                    joinable = false
                } else if b == 0x79 {
                    out += "\u{09AF}\u{09BC}" // য় (U+09AF U+09BC)
                    afterConsonant = true
                    joinable = false
                } else if i + 1 < s.count && isVowelLetter(s[i + 1]) {
                    out += "\u{0993}\u{09AF}\u{09BC}" // ওয় (U+0993 U+09AF U+09BC)
                    afterConsonant = true
                    joinable = false
                } else {
                    out += "\u{0993}" // ও
                    afterConsonant = false
                    joinable = false
                }
                wordStart = false
                i += 1
                continue
            }

            // Longest-match-first across VOWELS then CONSONANTS (lengths 3, 2, 1)
            let vMatch = matchVowel(s, at: i)
            let cMatch = matchConsonant(s, at: i)
            let vLen = vMatch?.len ?? 0
            let cLen = cMatch?.len ?? 0

            if vLen >= cLen && vLen > 0, let vm = vMatch {
                out += afterConsonant ? vm.sign : vm.full
                afterConsonant = false
                joinable = false
                wordStart = false
                i += vm.len
            } else if cLen > 0, let cm = cMatch {
                if joinable { out += hasanta }
                out += cm.text
                afterConsonant = true
                joinable = true
                wordStart = false
                i += cm.len
            } else {
                if let scalar = Unicode.Scalar(b) {
                    out.unicodeScalars.append(scalar)
                }
                afterConsonant = false
                joinable = false
                wordStart = false
                i += 1
            }
        }

        return out
    }
}
