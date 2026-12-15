//! Zero-HashMap Avro-style Bangla phonetic transliterator with 100% parity to
//! `keyboard/app/src/main/kotlin/com/humming/keyboard/BanglaPhonetic.kt`.

const HASANTA: &str = "\u{09CD}"; // ্

#[inline]
fn is_vowel_letter(b: u8) -> bool {
    matches!(b, b'a' | b'e' | b'i' | b'o' | b'u' | b'A' | b'E' | b'I' | b'O' | b'U')
}

#[inline]
fn is_kept_capital(b: u8) -> bool {
    matches!(b, b'O' | b'I' | b'U' | b'T' | b'D' | b'N' | b'R' | b'S')
}

#[inline]
pub fn is_phonetic_input(word: &str) -> bool {
    !word.is_empty() && word.bytes().all(|b| b.is_ascii_alphabetic())
}

#[inline]
fn match_vowel(slice: &[u8]) -> Option<(usize, &'static str, &'static str)> {
    let n = slice.len();
    if n >= 3 && &slice[..3] == b"rri" {
        return Some((3, "ঋ", "ৃ"));
    }
    if n >= 2 {
        match &slice[..2] {
            b"OI" => return Some((2, "ঐ", "ৈ")),
            b"OU" => return Some((2, "ঔ", "ৌ")),
            b"oo" => return Some((2, "উ", "ু")),
            b"ee" => return Some((2, "ঈ", "ী")),
            _ => {}
        }
    }
    match slice[0] {
        b'a' => Some((1, "আ", "া")),
        b'i' => Some((1, "ই", "ি")),
        b'I' => Some((1, "ঈ", "ী")),
        b'u' => Some((1, "উ", "ু")),
        b'U' => Some((1, "ঊ", "ূ")),
        b'e' => Some((1, "এ", "ে")),
        b'O' => Some((1, "ও", "ো")),
        b'o' => Some((1, "অ", "")),
        _ => None,
    }
}

#[inline]
fn match_consonant(slice: &[u8]) -> Option<(usize, &'static str)> {
    let n = slice.len();
    if n >= 3 {
        match &slice[..3] {
            b"kkh" => return Some((3, "ক্ষ")),
            b"chh" => return Some((3, "ছ")),
            _ => {}
        }
    }
    if n >= 2 {
        match &slice[..2] {
            b"kh" => return Some((2, "খ")),
            b"gg" => return Some((2, "জ্ঞ")),
            b"gh" => return Some((2, "ঘ")),
            b"Ng" => return Some((2, "ঙ")),
            b"NG" => return Some((2, "ঞ")),
            b"ch" => return Some((2, "চ")),
            b"jh" => return Some((2, "ঝ")),
            b"Th" => return Some((2, "ঠ")),
            b"Dh" => return Some((2, "ঢ")),
            b"th" => return Some((2, "থ")),
            b"dh" => return Some((2, "ধ")),
            b"ph" => return Some((2, "ফ")),
            b"bh" => return Some((2, "ভ")),
            b"Rh" => return Some((2, "ঢ়")),
            b"Sh" => return Some((2, "ষ")),
            b"sh" => return Some((2, "শ")),
            _ => {}
        }
    }
    match slice[0] {
        b'k' | b'q' => Some((1, "ক")),
        b'x' => Some((1, "ক্স")),
        b'g' => Some((1, "গ")),
        b'c' => Some((1, "চ")),
        b'j' => Some((1, "জ")),
        b'T' => Some((1, "ট")),
        b'D' => Some((1, "ড")),
        b'N' => Some((1, "ণ")),
        b't' => Some((1, "ত")),
        b'd' => Some((1, "দ")),
        b'n' => Some((1, "ন")),
        b'f' => Some((1, "ফ")),
        b'p' => Some((1, "প")),
        b'v' => Some((1, "ভ")),
        b'b' => Some((1, "ব")),
        b'm' => Some((1, "ম")),
        b'z' => Some((1, "য")),
        b'r' => Some((1, "র")),
        b'l' => Some((1, "ল")),
        b'R' => Some((1, "ড়")),
        b'S' => Some((1, "শ")),
        b's' => Some((1, "স")),
        b'h' => Some((1, "হ")),
        _ => None,
    }
}

/// Normalize Avro capitals on stack/vec without extra UTF-8 re-validation.
fn normalize_ascii_buf(latin: &str, buf: &mut Vec<u8>) {
    buf.clear();
    buf.reserve(latin.len());
    let bytes = latin.as_bytes();
    for (i, &b) in bytes.iter().enumerate() {
        if b.is_ascii_uppercase() {
            let keep = is_kept_capital(b) || (b == b'G' && i > 0 && bytes[i - 1] == b'N');
            buf.push(if keep { b } else { b + 32 });
        } else {
            buf.push(b);
        }
    }
}

/// Transliterate romanized Bangla into Bangla Unicode script (100% parity with `BanglaPhonetic.kt`).
pub fn transliterate(latin: &str) -> String {
    if latin.is_empty() {
        return String::new();
    }
    let mut norm_buf = Vec::new();
    normalize_ascii_buf(latin, &mut norm_buf);
    let s = &norm_buf;
    let mut out = String::with_capacity(latin.len() * 3);
    let mut after_consonant = false;
    let mut joinable = false;
    let mut word_start = true;
    let mut i = 0usize;

    while i < s.len() {
        let b = s[i];
        if b.is_ascii_digit() {
            let digit = char::from_u32('০' as u32 + (b - b'0') as u32).unwrap_or('০');
            out.push(digit);
            after_consonant = false;
            joinable = false;
            word_start = true;
            i += 1;
            continue;
        }
        if !b.is_ascii_alphabetic() {
            if b < 0x80 {
                out.push(b as char);
                i += 1;
            } else {
                // Copy multi-byte UTF-8 scalar intact from original string
                let ch = latin[i..].chars().next().unwrap_or('\u{FFFD}');
                out.push(ch);
                i += ch.len_utf8();
            }
            after_consonant = false;
            joinable = false;
            word_start = true;
            continue;
        }

        if word_start && i + 2 <= s.len() {
            if &s[i..i + 2] == b"oi" {
                out.push('ঐ');
                after_consonant = false;
                joinable = false;
                word_start = false;
                i += 2;
                continue;
            }
            if &s[i..i + 2] == b"ou" {
                out.push('ঔ');
                after_consonant = false;
                joinable = false;
                word_start = false;
                i += 2;
                continue;
            }
        }

        if i + 2 <= s.len() && &s[i..i + 2] == b"ng" {
            let next_is_vowel = s.get(i + 2).copied().is_some_and(is_vowel_letter);
            if next_is_vowel {
                if joinable {
                    out.push_str(HASANTA);
                }
                out.push('ঙ');
                after_consonant = true;
                joinable = true;
            } else {
                out.push('ং');
                after_consonant = false;
                joinable = false;
            }
            word_start = false;
            i += 2;
            continue;
        }

        if b == b'y' || b == b'w' {
            if joinable {
                out.push_str(HASANTA);
                out.push_str(if b == b'y' { "য" } else { "ব" });
                after_consonant = true;
                joinable = false;
            } else if b == b'y' {
                out.push_str("য়");
                after_consonant = true;
                joinable = false;
            } else if s.get(i + 1).copied().is_some_and(is_vowel_letter) {
                out.push_str("ওয়");
                after_consonant = true;
                joinable = false;
            } else {
                out.push('ও');
                after_consonant = false;
                joinable = false;
            }
            word_start = false;
            i += 1;
            continue;
        }

        // Longest-match-first across VOWELS then CONSONANTS (lengths 3, 2, 1)
        let rem = &s[i..];
        let v_match = match_vowel(rem);
        let c_match = match_consonant(rem);

        let v_len = v_match.map(|(l, _, _)| l).unwrap_or(0);
        let c_len = c_match.map(|(l, _)| l).unwrap_or(0);

        if v_len >= c_len && v_len > 0 {
            let (len, full, sign) = v_match.unwrap();
            out.push_str(if after_consonant { sign } else { full });
            after_consonant = false;
            joinable = false;
            word_start = false;
            i += len;
        } else if c_len > 0 {
            let (len, text) = c_match.unwrap();
            if joinable {
                out.push_str(HASANTA);
            }
            out.push_str(text);
            after_consonant = true;
            joinable = true;
            word_start = false;
            i += len;
        } else {
            out.push(b as char);
            after_consonant = false;
            joinable = false;
            word_start = false;
            i += 1;
        }
    }

    out
}
