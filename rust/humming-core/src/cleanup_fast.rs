//! Zero-regex, single-pass fast dictation cleanup: filler removal, repeat dedup, and spacing normalization.

use crate::spoken_numbers::spoken_numbers;

const KEEP_DOUBLED: &[&str] = &[
    "had", "that", "very", "really", "so", "no", "bye", "ha", "haha", "go", "too", "more", "knock",
    "yeah", "yes",
];
const DISCOURSE_OPENERS: &[&str] = &[
    "well", "so", "okay", "ok", "yes", "no", "yeah", "nope", "hey", "hi", "hello", "oh",
    "actually", "basically", "honestly", "wait", "finally", "first", "second", "third",
];

fn is_repeat_char_seq(bytes: &[u8], ch: u8) -> usize {
    let mut n = 0;
    while n < bytes.len() && bytes[n] == ch {
        n += 1;
    }
    n
}

fn is_filler_word(core: &str) -> bool {
    if core.is_empty() || !core.is_ascii() {
        return false;
    }
    // Preserve acronym "ER" (emergency room).
    if core == "ER" {
        return false;
    }
    let lower = core.to_ascii_lowercase();
    let b = lower.as_bytes();
    match b[0] {
        b'u' => {
            if b.len() < 2 {
                return false;
            }
            // u+m+
            let us = is_repeat_char_seq(b, b'u');
            let rest = &b[us..];
            if rest.is_empty() {
                return false;
            }
            if rest[0] == b'm' {
                let ms = is_repeat_char_seq(rest, b'm');
                return ms == rest.len();
            }
            // u+h+m*
            if rest[0] == b'h' {
                let hs = is_repeat_char_seq(rest, b'h');
                let after_h = &rest[hs..];
                return after_h.iter().all(|&c| c == b'm');
            }
            false
        }
        b'e' => {
            let es = is_repeat_char_seq(b, b'e');
            let rest = &b[es..];
            if rest.is_empty() || rest[0] != b'r' {
                return false;
            }
            let rs = is_repeat_char_seq(rest, b'r');
            let after_r = &rest[rs..];
            if after_r.is_empty() {
                // Match "er" (not "err" verb).
                return es == 1 && rs == 1;
            }
            // e+r+m+
            after_r.iter().all(|&c| c == b'm')
        }
        b'a' => {
            // a+h+
            let a_s = is_repeat_char_seq(b, b'a');
            let rest = &b[a_s..];
            !rest.is_empty() && rest.iter().all(|&c| c == b'h')
        }
        b'h' => {
            // h+m+
            let hs = is_repeat_char_seq(b, b'h');
            let rest = &b[hs..];
            !rest.is_empty() && rest.iter().all(|&c| c == b'm')
        }
        b'm' => {
            // m+h*m+ (length >= 2)
            let m1 = is_repeat_char_seq(b, b'm');
            let rest = &b[m1..];
            if rest.is_empty() {
                return m1 >= 2;
            }
            let hs = is_repeat_char_seq(rest, b'h');
            let after_h = &rest[hs..];
            !after_h.is_empty() && after_h.iter().all(|&c| c == b'm')
        }
        _ => false,
    }
}

fn split_token_affixes(tok: &str) -> (&str, &str, &str) {
    let lead_end = tok
        .char_indices()
        .find(|(_, c)| c.is_alphanumeric())
        .map_or(tok.len(), |(i, _)| i);
    let rest = &tok[lead_end..];
    if rest.is_empty() {
        return (tok, "", "");
    }
    let tail_start = rest
        .char_indices()
        .rev()
        .find(|(_, c)| c.is_alphanumeric())
        .map_or(0, |(i, c)| i + c.len_utf8());
    (&tok[..lead_end], &rest[..tail_start], &rest[tail_start..])
}

/// Removes standalone filler tokens (`um`, `uh`, `er`, `erm`, `ah`, `hmm`, `mhm`) while preserving line breaks.
pub fn remove_fillers_fast(text: &str) -> String {
    text.split('\n')
        .map(|line| {
            let mut kept: Vec<String> = Vec::new();
            for tok in line.split_whitespace() {
                let (lead, core, tail) = split_token_affixes(tok);
                if lead.is_empty()
                    && is_filler_word(core)
                    && tail.chars().all(|c| c == ',' || c == '.')
                {
                    if tail.contains(',') {
                        if let Some(prev) = kept.last_mut() {
                            if prev.ends_with(',') {
                                let bare = prev
                                    .trim_matches(|c: char| !c.is_alphanumeric())
                                    .to_ascii_lowercase();
                                if !DISCOURSE_OPENERS.contains(&bare.as_str()) {
                                    prev.pop();
                                }
                            }
                        }
                    }
                    continue;
                }
                kept.push(tok.to_string());
            }
            kept.join(" ")
        })
        .collect::<Vec<_>>()
        .join("\n")
}

/// Collapses consecutive duplicate alphabetic words per line while keeping legitimate doubles and sentence breaks.
pub fn remove_repeats_fast(text: &str) -> String {
    let core = |t: &str| {
        t.trim_end_matches([',', '.', ';', ':', '!', '?'])
            .to_lowercase()
    };
    text.split('\n')
        .map(|line| {
            let mut toks: Vec<&str> = Vec::new();
            for t in line.split_whitespace() {
                if let Some(prev) = toks.last().copied() {
                    let (pc, cc) = (core(prev), core(t));
                    if pc == cc
                        && !cc.is_empty()
                        && cc
                            .chars()
                            .all(|ch| ch.is_alphabetic() || ch == '\'' || ch == '\u{2019}')
                        && !KEEP_DOUBLED.contains(&cc.as_str())
                        && !prev.trim_end_matches(',').ends_with(['.', '!', '?'])
                    {
                        *toks.last_mut().expect("non-empty") = t;
                        continue;
                    }
                }
                toks.push(t);
            }
            toks.join(" ")
        })
        .collect::<Vec<_>>()
        .join("\n")
}

fn normalize_line_spacing(line: &str) -> String {
    let trimmed = line.trim_matches([' ', '\t']);
    if trimmed.is_empty() {
        return String::new();
    }
    let chars: Vec<char> = trimmed.chars().collect();
    let mut out = String::with_capacity(trimmed.len());
    let mut i = 0;
    let mut pending_space = false;

    while i < chars.len() {
        let ch = chars[i];
        if ch == ' ' || ch == '\t' {
            pending_space = !out.is_empty();
            i += 1;
            continue;
        }
        if matches!(ch, ',' | '.' | '!' | '?' | ';' | ':') {
            // Drop whitespace before punctuation.
            pending_space = false;
            out.push(ch);
            // Peek next non-space char to decide whether to enforce a space after punctuation.
            if let Some(&next) = chars.get(i + 1) {
                let need_space = match ch {
                    ',' => next.is_ascii_alphabetic(),
                    ';' | '!' | '?' => next.is_ascii_alphanumeric(),
                    ':' => next.is_ascii_alphabetic(),
                    _ => false,
                };
                if need_space {
                    pending_space = true;
                }
            }
            i += 1;
            continue;
        }
        if pending_space {
            out.push(' ');
            pending_space = false;
        }
        out.push(ch);
        i += 1;
    }
    out
}

/// Removes spaces before `,.!?;:`, collapses repeated spaces, and restores missing space after `,;!?` (and `:` before letters).
pub fn normalize_spacing_fast(text: &str) -> String {
    text.split('\n')
        .map(normalize_line_spacing)
        .collect::<Vec<_>>()
        .join("\n")
}

/// Combined single-call fast cleanup pipeline.
/// Runs `spoken_numbers` before `remove_repeats` so digit runs (`five five five ...`) and years (`twenty twenty six`) are preserved.
pub fn fast_cleanup_pass(
    text: &str,
    remove_fillers: bool,
    remove_repeats: bool,
    spoken_nums: bool,
    protected: &[&str],
) -> String {
    if text.trim().is_empty() {
        return String::new();
    }
    let mut out = if remove_fillers {
        remove_fillers_fast(text)
    } else {
        text.to_string()
    };
    if spoken_nums {
        out = spoken_numbers(&out, protected);
    }
    if remove_repeats {
        out = remove_repeats_fast(&out);
    }
    normalize_spacing_fast(&out)
}
