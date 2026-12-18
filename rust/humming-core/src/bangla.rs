//! Zero-HashMap Avro-style Bangla phonetic transliterator with 100% parity to `BanglaPhonetic.kt`.

const HASANTA: &str = "\u{09CD}";

#[inline]
fn is_vowel_letter(b: u8) -> bool {
    matches!(b, b'a' | b'e' | b'i' | b'o' | b'u' | b'A' | b'E' | b'I' | b'O' | b'U')
}

#[inline]
pub fn is_phonetic_input(word: &str) -> bool { !word.is_empty() && word.bytes().all(|b| b.is_ascii_alphabetic()) }

#[inline]
fn match_vowel(s: &[u8]) -> Option<(usize, &'static str, &'static str)> {
    if s.len() >= 3 && &s[..3] == b"rri" { return Some((3, "ঋ", "ৃ")); }
    if s.len() >= 2 {
        match &s[..2] {
            b"OI" => return Some((2, "ঐ", "ৈ")), b"OU" => return Some((2, "ঔ", "ৌ")),
            b"oo" => return Some((2, "উ", "ু")), b"ee" => return Some((2, "ঈ", "ী")), _ => {}
        }
    }
    match s[0] {
        b'a' => Some((1, "আ", "া")), b'i' => Some((1, "ই", "ি")), b'I' => Some((1, "ঈ", "ী")),
        b'u' => Some((1, "উ", "ু")), b'U' => Some((1, "ঊ", "ূ")), b'e' => Some((1, "এ", "ে")),
        b'O' => Some((1, "ও", "ো")), b'o' => Some((1, "অ", "")), _ => None,
    }
}

#[inline]
fn match_consonant(s: &[u8]) -> Option<(usize, &'static str)> {
    if s.len() >= 3 {
        match &s[..3] { b"kkh" => return Some((3, "ক্ষ")), b"chh" => return Some((3, "ছ")), _ => {} }
    }
    if s.len() >= 2 {
        match &s[..2] {
            b"kh" => return Some((2, "খ")), b"gg" => return Some((2, "জ্ঞ")), b"gh" => return Some((2, "ঘ")),
            b"Ng" => return Some((2, "ঙ")), b"NG" => return Some((2, "ঞ")), b"ch" => return Some((2, "চ")),
            b"jh" => return Some((2, "ঝ")), b"Th" => return Some((2, "ঠ")), b"Dh" => return Some((2, "ঢ")),
            b"th" => return Some((2, "থ")), b"dh" => return Some((2, "ধ")), b"ph" => return Some((2, "ফ")),
            b"bh" => return Some((2, "ভ")), b"Rh" => return Some((2, "ঢ়")), b"Sh" => return Some((2, "ষ")),
            b"sh" => return Some((2, "শ")), _ => {}
        }
    }
    match s[0] {
        b'k' | b'q' => Some((1, "ক")), b'x' => Some((1, "ক্স")), b'g' => Some((1, "গ")),
        b'c' => Some((1, "চ")), b'j' => Some((1, "জ")), b'T' => Some((1, "ট")), b'D' => Some((1, "ড")),
        b'N' => Some((1, "ণ")), b't' => Some((1, "ত")), b'd' => Some((1, "দ")), b'n' => Some((1, "ন")),
        b'f' => Some((1, "ফ")), b'p' => Some((1, "প")), b'v' => Some((1, "ভ")), b'b' => Some((1, "ব")),
        b'm' => Some((1, "ম")), b'z' => Some((1, "য")), b'r' => Some((1, "র")), b'l' => Some((1, "ল")),
        b'R' => Some((1, "ড়")), b'S' => Some((1, "শ")), b's' => Some((1, "স")), b'h' => Some((1, "হ")),
        _ => None,
    }
}

#[inline]
fn normalize_into(bytes: &[u8], dst: &mut [u8]) {
    for (i, &b) in bytes.iter().enumerate() {
        let keep = matches!(b, b'O' | b'I' | b'U' | b'T' | b'D' | b'N' | b'R' | b'S')
            || (b == b'G' && i > 0 && bytes[i - 1] == b'N');
        dst[i] = if b.is_ascii_uppercase() && !keep { b + 32 } else { b };
    }
}

/// Transliterate romanized Bangla into Bangla Unicode script (100% parity with `BanglaPhonetic.kt`).
pub fn transliterate(latin: &str) -> String {
    if latin.is_empty() { return String::new(); }
    let bytes = latin.as_bytes();
    let (mut stack_buf, mut heap_buf) = ([0u8; 256], Vec::new());
    let s: &[u8] = if bytes.len() <= stack_buf.len() {
        normalize_into(bytes, &mut stack_buf[..bytes.len()]);
        &stack_buf[..bytes.len()]
    } else {
        heap_buf.resize(bytes.len(), 0);
        normalize_into(bytes, &mut heap_buf);
        &heap_buf
    };

    let mut out = String::with_capacity(latin.len() * 3);
    let (mut after_cons, mut joinable, mut word_start, mut i) = (false, false, true, 0usize);
    while i < s.len() {
        let b = s[i];
        if b.is_ascii_digit() {
            out.push(char::from_u32('০' as u32 + (b - b'0') as u32).unwrap_or('০'));
            (after_cons, joinable, word_start) = (false, false, true);
            i += 1;
        } else if !b.is_ascii_alphabetic() {
            if b < 0x80 { out.push(b as char); i += 1; } else {
                let ch = latin[i..].chars().next().unwrap_or('\u{FFFD}');
                out.push(ch); i += ch.len_utf8();
            }
            (after_cons, joinable, word_start) = (false, false, true);
        } else if word_start && i + 2 <= s.len() && matches!(&s[i..i + 2], b"oi" | b"ou") {
            out.push(if s[i + 1] == b'i' { 'ঐ' } else { 'ঔ' });
            (after_cons, joinable, word_start) = (false, false, false);
            i += 2;
        } else if i + 2 <= s.len() && &s[i..i + 2] == b"ng" {
            if s.get(i + 2).copied().is_some_and(is_vowel_letter) {
                if joinable { out.push_str(HASANTA); }
                out.push('ঙ'); (after_cons, joinable) = (true, true);
            } else {
                out.push('ং'); (after_cons, joinable) = (false, false);
            }
            word_start = false; i += 2;
        } else if b == b'y' || b == b'w' {
            if joinable {
                out.push_str(HASANTA); out.push_str(if b == b'y' { "য" } else { "ব" });
                (after_cons, joinable) = (true, false);
            } else if b == b'y' {
                out.push_str("য়"); (after_cons, joinable) = (true, false);
            } else if s.get(i + 1).copied().is_some_and(is_vowel_letter) {
                out.push_str("ওয়"); (after_cons, joinable) = (true, false);
            } else {
                out.push('ও'); (after_cons, joinable) = (false, false);
            }
            word_start = false; i += 1;
        } else {
            let rem = &s[i..];
            let (vm, cm) = (match_vowel(rem), match_consonant(rem));
            let (vl, cl) = (vm.map_or(0, |(l, _, _)| l), cm.map_or(0, |(l, _)| l));
            if vl >= cl && vl > 0 {
                let (len, full, sign) = vm.unwrap();
                out.push_str(if after_cons { sign } else { full });
                (after_cons, joinable, word_start) = (false, false, false); i += len;
            } else if cl > 0 {
                let (len, text) = cm.unwrap();
                if joinable { out.push_str(HASANTA); }
                out.push_str(text);
                (after_cons, joinable, word_start) = (true, true, false); i += len;
            } else {
                out.push(b as char);
                (after_cons, joinable, word_start) = (false, false, false); i += 1;
            }
        }
    }
    out
}
