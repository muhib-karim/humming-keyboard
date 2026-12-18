import Foundation

/// Avro-style Bangla phonetic transliterator (parity with `bangla.rs` and `BanglaPhonetic.kt`).
public enum BanglaPhonetic {
    private static let hasanta = "\u{09CD}" // ্
    private static let vowelScalars = Set("aeiouAEIOU".unicodeScalars.map { $0.value })
    private static let keptCapScalars = Set("OIUTDNRS".unicodeScalars.map { $0.value })
    private static func key(_ s: String) -> UInt32 { s.utf8.reduce(0) { ($0 << 8) | UInt32($1) } }

    private static let vowels: [UInt32: (full: String, sign: String)] = Dictionary(uniqueKeysWithValues: [
        ("rri", ("\u{098B}", "\u{09C3}")), ("OI", ("\u{0990}", "\u{09C8}")), ("OU", ("\u{0994}", "\u{09CC}")),
        ("oo", ("\u{0989}", "\u{09C1}")), ("ee", ("\u{0988}", "\u{09C0}")), ("a", ("\u{0986}", "\u{09BE}")),
        ("i", ("\u{0987}", "\u{09BF}")), ("I", ("\u{0988}", "\u{09C0}")), ("u", ("\u{0989}", "\u{09C1}")),
        ("U", ("\u{098A}", "\u{09C2}")), ("e", ("\u{098F}", "\u{09C7}")), ("O", ("\u{0993}", "\u{09CB}")), ("o", ("\u{0985}", "")),
    ].map { (key($0.0), $0.1) })

    private static let consonants: [UInt32: String] = Dictionary(uniqueKeysWithValues: [
        ("kkh", "\u{0995}\u{09CD}\u{09B7}"), ("chh", "\u{099B}"), ("kh", "\u{0996}"), ("gg", "\u{099C}\u{09CD}\u{099E}"),
        ("gh", "\u{0998}"), ("Ng", "\u{0999}"), ("NG", "\u{099E}"), ("ch", "\u{099A}"), ("jh", "\u{099D}"),
        ("Th", "\u{09A0}"), ("Dh", "\u{09A2}"), ("th", "\u{09A5}"), ("dh", "\u{09A7}"), ("ph", "\u{09AB}"),
        ("bh", "\u{09AD}"), ("Rh", "\u{09A2}\u{09BC}"), ("Sh", "\u{09B7}"), ("sh", "\u{09B6}"),
        ("k", "\u{0995}"), ("q", "\u{0995}"), ("x", "\u{0995}\u{09CD}\u{09B8}"), ("g", "\u{0997}"), ("c", "\u{099A}"),
        ("j", "\u{099C}"), ("T", "\u{099F}"), ("D", "\u{09A1}"), ("N", "\u{09A3}"), ("t", "\u{09A4}"),
        ("d", "\u{09A6}"), ("n", "\u{09A8}"), ("f", "\u{09AB}"), ("p", "\u{09AA}"), ("v", "\u{09AD}"),
        ("b", "\u{09AC}"), ("m", "\u{09AE}"), ("z", "\u{09AF}"), ("r", "\u{09B0}"), ("l", "\u{09B2}"),
        ("R", "\u{09A1}\u{09BC}"), ("S", "\u{09B6}"), ("s", "\u{09B8}"), ("h", "\u{09B9}"),
    ].map { (key($0.0), $0.1) })

    public static func isPhoneticInput(_ word: String) -> Bool {
        !word.isEmpty && word.utf8.allSatisfy { (0x41...0x5A).contains($0) || (0x61...0x7A).contains($0) }
    }

    private static func normalizeScalars(_ latin: String) -> [UInt32] {
        let raw = Array(latin.unicodeScalars)
        return raw.enumerated().map { i, scalar in
            let v = scalar.value
            guard (0x41...0x5A).contains(v) else { return v }
            return (keptCapScalars.contains(v) || (v == 0x47 && i > 0 && raw[i - 1].value == 0x4E)) ? v : v + 32
        }
    }

    public static func transliterate(_ latin: String) -> String {
        if latin.isEmpty { return "" }
        let s = normalizeScalars(latin)
        var out = ""; out.reserveCapacity(s.count * 2)
        var afterConsonant = false, joinable = false, wordStart = true, i = 0
        while i < s.count {
            let b = s[i]
            if (0x30...0x39).contains(b) || !((0x41...0x5A).contains(b) || (0x61...0x7A).contains(b)) {
                if let scalar = Unicode.Scalar((0x30...0x39).contains(b) ? (0x09E6 + b - 0x30) : b) { out.unicodeScalars.append(scalar) }
                afterConsonant = false; joinable = false; wordStart = true; i += 1; continue
            }
            if wordStart && i + 1 < s.count && b == 0x6F && (s[i + 1] == 0x69 || s[i + 1] == 0x75) {
                out += s[i + 1] == 0x69 ? "\u{0990}" : "\u{0994}"
                afterConsonant = false; joinable = false; wordStart = false; i += 2; continue
            }
            if i + 1 < s.count && b == 0x6E && s[i + 1] == 0x67 { // "ng"
                if i + 2 < s.count && vowelScalars.contains(s[i + 2]) {
                    if joinable { out += hasanta }
                    out += "\u{0999}"; afterConsonant = true; joinable = true
                } else {
                    out += "\u{0982}"; afterConsonant = false; joinable = false
                }
                wordStart = false; i += 2; continue
            }
            if b == 0x79 || b == 0x77 { // 'y' or 'w'
                if joinable { out += hasanta + (b == 0x79 ? "\u{09AF}" : "\u{09AC}"); afterConsonant = true }
                else if b == 0x79 { out += "\u{09AF}\u{09BC}"; afterConsonant = true }
                else if i + 1 < s.count && vowelScalars.contains(s[i + 1]) { out += "\u{0993}\u{09AF}\u{09BC}"; afterConsonant = true }
                else { out += "\u{0993}"; afterConsonant = false }
                joinable = false; wordStart = false; i += 1; continue
            }
            let k2: UInt32 = (i + 1 < s.count && s[i + 1] < 0x80) ? ((b << 8) | s[i + 1]) : 0
            let k3: UInt32 = (k2 != 0 && i + 2 < s.count && s[i + 2] < 0x80) ? ((k2 << 8) | s[i + 2]) : 0
            var matched = false
            for (len, k) in [(3, k3), (2, k2), (1, b)] where k != 0 {
                if let vm = vowels[k] { out += afterConsonant ? vm.sign : vm.full; afterConsonant = false; joinable = false; i += len; matched = true; break }
                if let cm = consonants[k] { if joinable { out += hasanta }; out += cm; afterConsonant = true; joinable = true; i += len; matched = true; break }
            }
            if !matched {
                if let scalar = Unicode.Scalar(b) { out.unicodeScalars.append(scalar) }
                afterConsonant = false; joinable = false; i += 1
            }
            wordStart = false
        }
        return out
    }
}
