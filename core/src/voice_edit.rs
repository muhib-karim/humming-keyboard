//! D5: voice-command editing ("change Tuesday to Wednesday").

use crate::text_cleanup::capitalize_first;
use once_cell::sync::Lazy;
use regex::Regex;

#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Enum))]
pub enum EditCommand { Replace { target: String, replacement: String }, Delete { target: String }, Capitalize { target: String }, Undo }

#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct EditOutcome { pub text: String, pub start: u32, pub old_len: u32, pub inserted: String }

const MAX_WORDS: usize = 14;
macro_rules! lazy_re { ($($n:ident => $p:expr),* $(,)?) => { $(static $n: Lazy<Regex> = Lazy::new(|| Regex::new($p).unwrap());)* }; }
lazy_re! {
    LEAD => r"(?i)^(?:(?:um+|uh+|okay|ok|so|please|hey humming|humming)[,\s]+)+",
    TRAIL => r"(?i)(?:[,\s]+please)?[\s.!?,]*$",
    RE_REPLACE => r#"(?i)^(?:change|replace|switch)\s+["“]?(.+?)["”]?\s+(?:to|with|into)\s+["“]?(.+?)["”]?$"#,
    RE_DELETE => r#"(?i)^(?:delete|remove|erase)\s+(?:the\s+word\s+)?["“]?(.+?)["”]?$"#,
    RE_CAP => r#"(?i)^(?:capitalize|capitalise)\s+(?:the\s+word\s+)?["“]?(.+?)["”]?$"#,
    RE_UNDO => r"(?i)^(?:undo(?:\s+that)?|scratch\s+that|delete\s+that|undo\s+the\s+last\s+(?:bit|part|sentence))$",
}

pub fn parse_command(utterance: &str) -> Option<EditCommand> {
    let t = TRAIL.replace(&LEAD.replace(utterance.trim(), ""), "").trim().to_string();
    if t.is_empty() || t.split_whitespace().count() > MAX_WORDS { return None; }
    if RE_UNDO.is_match(&t) { return Some(EditCommand::Undo); }
    if let Some(c) = RE_REPLACE.captures(&t) {
        let (a, b) = (c[1].trim(), c[2].trim());
        return (!a.is_empty() && !b.is_empty() && a.to_lowercase() != b.to_lowercase())
            .then(|| EditCommand::Replace { target: a.to_string(), replacement: b.to_string() });
    }
    if let Some(c) = RE_CAP.captures(&t) { return Some(EditCommand::Capitalize { target: c[1].trim().to_string() }); }
    RE_DELETE.captures(&t).map(|c| EditCommand::Delete { target: c[1].trim().to_string() })
}

fn find_last(text: &str, target: &str) -> Option<(usize, usize)> {
    let re = Regex::new(&format!(r"(?i)(?:^|\b|\s){}(?:\b|$)", regex::escape(target))).ok()?;
    let (mut last, mut pos) = (None, 0);
    while pos <= text.len() {
        let Some(m) = re.find_at(text, pos) else { break };
        last = Some((m.start() + m.as_str().len() - m.as_str().trim_start().len(), m.end()));
        pos = if m.end() > m.start() { m.start() + text[m.start()..].chars().next().map_or(1, char::len_utf8) } else { m.end() + 1 };
    }
    last
}

fn match_case(original: &str, replacement: &str) -> String {
    let mut alphas = original.chars().filter(|c| c.is_alphabetic());
    if alphas.clone().count() > 1 && alphas.all(|c| c.is_uppercase()) { return replacement.to_uppercase(); }
    if original.chars().next().is_some_and(char::is_uppercase) && !replacement.chars().any(char::is_uppercase) { return capitalize_first(replacement); }
    replacement.to_string()
}

fn chars(s: &str) -> u32 { s.chars().count() as u32 }

pub fn apply_command(text: &str, cmd: &EditCommand) -> Option<EditOutcome> {
    match cmd {
        EditCommand::Undo => None,
        EditCommand::Replace { target, replacement } => {
            let (s, e) = find_last(text, target)?;
            let ins = match_case(&text[s..e], replacement);
            Some(EditOutcome { text: format!("{}{ins}{}", &text[..s], &text[e..]), start: chars(&text[..s]), old_len: chars(&text[s..e]), inserted: ins })
        }
        EditCommand::Capitalize { target } => {
            let (s, e) = find_last(text, target)?;
            let ins = text[s..e].split(' ').map(capitalize_first).collect::<Vec<_>>().join(" ");
            Some(EditOutcome { text: format!("{}{ins}{}", &text[..s], &text[e..]), start: chars(&text[..s]), old_len: chars(&text[s..e]), inserted: ins })
        }
        EditCommand::Delete { target } => {
            let (mut s, mut e) = find_last(text, target)?;
            let (before, after) = (&text[..s], &text[e..]);
            if before.ends_with(' ') && (after.is_empty() || after.starts_with(' ') || after.starts_with(|c: char| ",.!?;:".contains(c))) { s -= 1; }
            else if after.starts_with(' ') { e += 1; }
            Some(EditOutcome { text: format!("{}{}", &text[..s], &text[e..]), start: chars(&text[..s]), old_len: chars(&text[s..e]), inserted: String::new() })
        }
    }
}

pub fn voice_command(text: &str, utterance: &str) -> Option<(EditCommand, Option<EditOutcome>)> {
    let cmd = parse_command(utterance)?;
    if cmd == EditCommand::Undo { return Some((cmd, None)); }
    Some((cmd.clone(), Some(apply_command(text, &cmd)?)))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[derive(serde::Deserialize)]
    struct Vector { text: String, utterance: String, command: bool, #[serde(default)] expect: Option<String>, #[serde(default)] undo: bool }

    #[test] fn shared_vectors() {
        let vs: Vec<Vector> = serde_json::from_str(include_str!("../testdata/voice_edit_vectors.json")).unwrap();
        assert!(vs.len() >= 30);
        for v in vs {
            let got = voice_command(&v.text, &v.utterance);
            if !v.command { assert!(got.is_none(), "false positive: {:?} on {:?}", v.utterance, v.text); continue; }
            let (cmd, out) = got.unwrap_or_else(|| panic!("missed command {:?} on {:?}", v.utterance, v.text));
            if v.undo { assert_eq!(cmd, EditCommand::Undo); continue; }
            let out = out.unwrap();
            assert_eq!(out.text, v.expect.clone().unwrap(), "utterance {:?}", v.utterance);
            let orig: Vec<char> = v.text.chars().collect();
            let rebuilt: String = orig[..out.start as usize].iter().collect::<String>() + &out.inserted + &orig[(out.start + out.old_len) as usize..].iter().collect::<String>();
            assert_eq!(rebuilt, out.text, "span mismatch for {:?}", v.utterance);
        }
    }
    #[test] fn long_sentence_is_never_a_command() {
        assert!(parse_command("change of plans we are going to the beach to meet with Sam and his family later today after lunch").is_none());
    }
    #[test] fn unicode_offsets_are_chars() {
        let o = voice_command("café is open", "change open to closed").unwrap().1.unwrap();
        assert_eq!((o.start, o.text.as_str()), (8, "café is closed"));
    }
}
