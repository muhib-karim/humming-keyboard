//! Zero-regex deterministic Voice Command-Mode intent parser & applicator.

#[cfg(feature = "wasm")]
use serde::Serialize;

#[derive(Clone, Debug, PartialEq, Eq)]
#[cfg_attr(feature = "wasm", derive(Serialize))]
pub enum CommandIntent {
    None,
    Undo,
    Replace { target: String, replacement: String },
    DeleteWord { target: String },
    Capitalize { target: String },
    Formal,
    Casual,
    Shorter,
    Bullets,
    FixGrammar,
    Translate { language: String },
}

impl CommandIntent {
    pub fn code(&self) -> i32 {
        match self {
            Self::None => 0, Self::Undo => 1, Self::Replace { .. } => 2,
            Self::DeleteWord { .. } => 3, Self::Capitalize { .. } => 4,
            Self::Formal => 5, Self::Casual => 6, Self::Shorter => 7,
            Self::Bullets => 8, Self::FixGrammar => 9, Self::Translate { .. } => 10,
        }
    }
}

const MAX_WORDS: usize = 14;

#[inline]
fn strip_ci_prefix<'a>(s: &'a str, p: &str) -> Option<&'a str> {
    let b = s.as_bytes();
    (b.len() > p.len() && b[..p.len()].eq_ignore_ascii_case(p.as_bytes())
        && (b[p.len()].is_ascii_whitespace() || b[p.len()] == b','))
        .then(|| &s[p.len()..])
}

fn strip_leading_fillers(mut s: &str) -> &str {
    loop {
        let t = s.trim_start_matches(|c: char| c.is_whitespace() || c == ',');
        if let Some(rest) = ["hey humming", "okay", "ok", "please", "humming", "so"].iter().find_map(|p| strip_ci_prefix(t, p)) {
            s = rest; continue;
        }
        let b = t.as_bytes();
        if b.len() >= 3 && b[0].eq_ignore_ascii_case(&b'u') && matches!(b[1] | 32, b'm' | b'h') {
            let mut idx = 1;
            while idx < b.len() && (b[idx] | 32) == (b[1] | 32) { idx += 1; }
            if idx < b.len() && (b[idx].is_ascii_whitespace() || b[idx] == b',') { s = &t[idx..]; continue; }
        }
        return t;
    }
}

fn strip_trailing(s: &str) -> &str {
    let mut t = s.trim_end_matches(|c: char| c.is_whitespace() || matches!(c, '.' | '!' | '?' | ','));
    let b = t.as_bytes();
    if b.len() >= 7 && b[b.len() - 7..].eq_ignore_ascii_case(b" please") {
        t = t[..b.len() - 7].trim_end_matches(|c: char| c.is_whitespace() || c == ',');
    }
    t.trim()
}

fn unquote(s: &str) -> &str {
    s.trim().trim_matches(|c: char| matches!(c, '"' | '\u{201C}' | '\u{201D}' | '\'')).trim()
}

pub fn classify_command(utterance: &str) -> CommandIntent {
    let stripped = strip_trailing(strip_leading_fillers(utterance.trim()));
    if stripped.is_empty() || stripped.split_whitespace().count() > MAX_WORDS { return CommandIntent::None; }
    let lower = stripped.to_ascii_lowercase();

    if matches!(lower.as_str(),
        "undo" | "undo that" | "scratch that" | "delete that" | "remove that"
        | "delete the last sentence" | "scratch the last sentence" | "undo the last sentence"
        | "remove the last sentence" | "undo the last bit" | "undo the last part"
    ) { return CommandIntent::Undo; }
    if lower == "bullet points" { return CommandIntent::Bullets; }
    if let Some(rest) = ["make it ", "make this ", "make that "].iter().find_map(|p| lower.strip_prefix(p)) {
        match rest {
            "formal" | "more formal" => return CommandIntent::Formal,
            "casual" | "friendly" | "relaxed" | "more casual" | "more friendly" | "more relaxed" => return CommandIntent::Casual,
            "shorter" | "concise" | "brief" => return CommandIntent::Shorter,
            "a list" | "a bulleted list" | "into a list" | "into a bulleted list" => return CommandIntent::Bullets,
            _ => {}
        }
    }
    if matches!(lower.as_str(), "fix grammar" | "fix the grammar" | "fix spelling" | "fix the spelling") {
        return CommandIntent::FixGrammar;
    }
    for prefix in [
        "translate it into ", "translate this into ", "translate that into ", "translate into ",
        "translate it to ", "translate this to ", "translate that to ", "translate to ",
    ] {
        if lower.starts_with(prefix) {
            let lang = stripped[prefix.len()..].trim();
            if !lang.is_empty() && lang.bytes().all(|b| b.is_ascii_alphabetic()) {
                return CommandIntent::Translate { language: lang.to_string() };
            }
        }
    }
    for verb in ["change ", "replace ", "switch "] {
        if let Some(rest_lower) = lower.strip_prefix(verb) {
            let rest = &stripped[verb.len()..];
            for prep in [" to ", " with ", " into "] {
                if let Some(pos) = rest_lower.find(prep) {
                    let (target, replacement) = (unquote(&rest[..pos]), unquote(&rest[pos + prep.len()..]));
                    if !target.is_empty() && !replacement.is_empty() && target.to_lowercase() != replacement.to_lowercase() {
                        return CommandIntent::Replace { target: target.to_string(), replacement: replacement.to_string() };
                    }
                    return CommandIntent::None;
                }
            }
        }
    }
    for verb in ["capitalize the word ", "capitalise the word ", "capitalize ", "capitalise "] {
        if lower.starts_with(verb) {
            let target = unquote(&stripped[verb.len()..]);
            if !target.is_empty() { return CommandIntent::Capitalize { target: target.to_string() }; }
        }
    }
    for verb in ["delete the word ", "remove the word ", "erase the word ", "delete ", "remove ", "erase "] {
        if lower.starts_with(verb) {
            let target = unquote(&stripped[verb.len()..]);
            if !target.is_empty() { return CommandIntent::DeleteWord { target: target.to_string() }; }
        }
    }
    CommandIntent::None
}
