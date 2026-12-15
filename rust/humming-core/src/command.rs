//! Zero-regex deterministic Voice Command-Mode intent parser & applicator.
//! Matches both `VoiceCommands.kt` style closing instructions and `core/src/voice_edit.rs`
//! whole-utterance edit commands in linear time with zero dynamic regex compilation.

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
            CommandIntent::None => 0,
            CommandIntent::Undo => 1,
            CommandIntent::Replace { .. } => 2,
            CommandIntent::DeleteWord { .. } => 3,
            CommandIntent::Capitalize { .. } => 4,
            CommandIntent::Formal => 5,
            CommandIntent::Casual => 6,
            CommandIntent::Shorter => 7,
            CommandIntent::Bullets => 8,
            CommandIntent::FixGrammar => 9,
            CommandIntent::Translate { .. } => 10,
        }
    }
}

const MAX_WORDS: usize = 14;

fn strip_leading_fillers(mut s: &str) -> &str {
    loop {
        let trimmed = s.trim_start_matches(|c: char| c.is_whitespace() || c == ',');
        let lower_prefix: String = trimmed.chars().take(16).collect::<String>().to_ascii_lowercase();
        let skip = if lower_prefix.starts_with("hey humming") {
            let rest = &trimmed["hey humming".len()..];
            if rest.starts_with(|c: char| c.is_whitespace() || c == ',') { Some("hey humming".len()) } else { None }
        } else {
            let mut found = None;
            for f in ["okay", "ok", "please", "humming", "so"] {
                if lower_prefix.starts_with(f) {
                    let rest = &trimmed[f.len()..];
                    if rest.starts_with(|c: char| c.is_whitespace() || c == ',') {
                        found = Some(f.len());
                        break;
                    }
                }
            }
            if found.is_none() {
                // um+ / uh+
                let b = trimmed.as_bytes();
                if b.len() >= 3 && b[0].eq_ignore_ascii_case(&b'u') && (b[1].eq_ignore_ascii_case(&b'm') || b[1].eq_ignore_ascii_case(&b'h')) {
                    let target = b[1].to_ascii_lowercase();
                    let mut idx = 1;
                    while idx < b.len() && b[idx].to_ascii_lowercase() == target {
                        idx += 1;
                    }
                    if idx < b.len() && (b[idx].is_ascii_whitespace() || b[idx] == b',') {
                        found = Some(idx);
                    }
                }
            }
            found
        };
        match skip {
            Some(n) => s = &trimmed[n..],
            None => return trimmed,
        }
    }
}

fn strip_trailing(s: &str) -> &str {
    let mut t = s.trim_end_matches(|c: char| c.is_whitespace() || matches!(c, '.' | '!' | '?' | ','));
    let lower = t.to_ascii_lowercase();
    if let Some(prefix) = lower.strip_suffix(" please") {
        t = t[..prefix.len()].trim_end_matches(|c: char| c.is_whitespace() || c == ',');
    }
    t.trim()
}

fn unquote(s: &str) -> &str {
    s.trim()
        .trim_matches(|c: char| matches!(c, '"' | '\u{201C}' | '\u{201D}' | '\''))
        .trim()
}

pub fn classify_command(utterance: &str) -> CommandIntent {
    let stripped = strip_trailing(strip_leading_fillers(utterance.trim()));
    if stripped.is_empty() || stripped.split_whitespace().count() > MAX_WORDS {
        return CommandIntent::None;
    }
    let lower = stripped.to_ascii_lowercase();

    // 1. Undo / retract
    if matches!(
        lower.as_str(),
        "undo"
            | "undo that"
            | "scratch that"
            | "delete that"
            | "remove that"
            | "delete the last sentence"
            | "scratch the last sentence"
            | "undo the last sentence"
            | "remove the last sentence"
            | "undo the last bit"
            | "undo the last part"
    ) {
        return CommandIntent::Undo;
    }

    // 2. Closing rewrite style instructions (VoiceCommands.kt parity)
    if matches!(
        lower.as_str(),
        "make it formal" | "make this formal" | "make that formal"
            | "make it more formal" | "make this more formal" | "make that more formal"
    ) {
        return CommandIntent::Formal;
    }
    if matches!(
        lower.as_str(),
        "make it casual" | "make this casual" | "make that casual"
            | "make it friendly" | "make this friendly" | "make that friendly"
            | "make it relaxed" | "make this relaxed" | "make that relaxed"
            | "make it more casual" | "make this more casual" | "make that more casual"
            | "make it more friendly" | "make this more friendly" | "make that more friendly"
            | "make it more relaxed" | "make this more relaxed" | "make that more relaxed"
    ) {
        return CommandIntent::Casual;
    }
    if matches!(
        lower.as_str(),
        "make it shorter" | "make this shorter" | "make that shorter"
            | "make it concise" | "make this concise" | "make that concise"
            | "make it brief" | "make this brief" | "make that brief"
    ) {
        return CommandIntent::Shorter;
    }
    if matches!(
        lower.as_str(),
        "bullet points"
            | "make it a list" | "make this a list" | "make that a list"
            | "make it a bulleted list" | "make this a bulleted list" | "make that a bulleted list"
            | "make it into a list" | "make this into a list" | "make that into a list"
            | "make it into a bulleted list" | "make this into a bulleted list" | "make that into a bulleted list"
    ) {
        return CommandIntent::Bullets;
    }
    if matches!(
        lower.as_str(),
        "fix grammar" | "fix the grammar" | "fix spelling" | "fix the spelling"
    ) {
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

    // 3. Whole-utterance edit commands (change/replace/switch X to/with/into Y)
    for verb in ["change ", "replace ", "switch "] {
        if let Some(rest_lower) = lower.strip_prefix(verb) {
            let rest = &stripped[verb.len()..];
            for prep in [" to ", " with ", " into "] {
                if let Some(pos) = rest_lower.find(prep) {
                    let target = unquote(&rest[..pos]);
                    let replacement = unquote(&rest[pos + prep.len()..]);
                    if !target.is_empty()
                        && !replacement.is_empty()
                        && target.to_lowercase() != replacement.to_lowercase()
                    {
                        return CommandIntent::Replace {
                            target: target.to_string(),
                            replacement: replacement.to_string(),
                        };
                    }
                    return CommandIntent::None;
                }
            }
        }
    }

    for verb in [
        "capitalize the word ", "capitalise the word ", "capitalize ", "capitalise ",
    ] {
        if lower.starts_with(verb) {
            let target = unquote(&stripped[verb.len()..]);
            if !target.is_empty() {
                return CommandIntent::Capitalize { target: target.to_string() };
            }
        }
    }

    for verb in [
        "delete the word ", "remove the word ", "erase the word ",
        "delete ", "remove ", "erase ",
    ] {
        if lower.starts_with(verb) {
            let target = unquote(&stripped[verb.len()..]);
            if !target.is_empty() {
                return CommandIntent::DeleteWord { target: target.to_string() };
            }
        }
    }

    CommandIntent::None
}
