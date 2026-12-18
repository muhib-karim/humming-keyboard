//! Edit by voice on desktop (1.8, D5): edits only Humming's own last insertion in the same app.

use humming_core::{parse_command, voice_command, EditCommand};
use unicode_segmentation::UnicodeSegmentation;

pub const EDIT_WINDOW_MS: u64 = 30_000;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Action { Insert(String), Replace { backspaces: usize, text: String }, Nothing }

#[derive(Debug, Default, Clone)]
pub struct LastInsert { text: String, app: Option<String>, at_ms: u64 }

fn chars(s: &str) -> usize { s.chars().count() }
fn graphemes(s: &str) -> usize { s.graphemes(true).count() }
fn cluster_cut(s: &str, n: usize) -> Option<usize> {
    let byte = s.char_indices().nth(n).map(|(b, _)| b).unwrap_or(s.len());
    (byte == s.len() || s.grapheme_indices(true).any(|(b, _)| b == byte)).then_some(byte)
}

impl LastInsert {
    fn ours(&self, app: Option<&str>, now_ms: u64) -> bool {
        let same_app = matches!((self.app.as_deref(), app), (Some(a), Some(b)) if a == b);
        !self.text.is_empty() && same_app && now_ms >= self.at_ms && now_ms - self.at_ms <= EDIT_WINDOW_MS
    }

    pub fn plan(&self, spoken: &str, dictation: &str, app: Option<&str>, enabled: bool, now_ms: u64) -> Action {
        let spoken = spoken.trim();
        let plain = || if dictation.trim().is_empty() { Action::Nothing } else { Action::Insert(dictation.to_string()) };
        if !enabled || spoken.is_empty() { return plain(); }
        if !self.ours(app, now_ms) { return if parse_command(spoken) == Some(EditCommand::Undo) { Action::Nothing } else { plain() }; }
        match voice_command(&self.text, spoken) {
            Some((EditCommand::Undo, _)) => Action::Replace { backspaces: graphemes(&self.text), text: String::new() },
            Some((_, Some(out))) => {
                let keep = (out.start as usize).min(chars(&self.text));
                match (cluster_cut(&self.text, keep), cluster_cut(&out.text, keep)) {
                    (Some(old_cut), Some(new_cut)) => Action::Replace { backspaces: graphemes(&self.text[old_cut..]), text: out.text[new_cut..].to_string() },
                    _ => Action::Nothing,
                }
            }
            _ => plain(),
        }
    }

    pub fn commit(&mut self, action: &Action, app: Option<&str>, now_ms: u64) {
        match action {
            Action::Insert(t) => if let Some(a) = app { self.text = t.clone(); self.app = Some(a.to_string()); self.at_ms = now_ms; } else { self.forget(); },
            Action::Replace { .. } => self.forget(),
            Action::Nothing => {}
        }
    }
    pub fn forget(&mut self) { self.text.clear(); self.app = None; self.at_ms = 0; }
}

#[cfg(test)]
mod tests {
    use super::*;
    const T0: u64 = 1_000_000;

    #[derive(serde::Deserialize)]
    struct Vector { text: String, utterance: String, command: bool, #[serde(default)] expect: Option<String>, #[serde(default)] undo: bool }

    fn typed(t: &str, app: &str) -> LastInsert { let mut l = LastInsert::default(); l.commit(&Action::Insert(t.into()), Some(app), T0); l }
    fn apply(before: &str, a: &Action) -> String {
        match a {
            Action::Replace { backspaces, text } => { let mut s: String = before.graphemes(true).take(graphemes(before) - backspaces).collect(); s.push_str(text); s }
            Action::Insert(t) => format!("{before}{t}"),
            Action::Nothing => before.to_string(),
        }
    }

    #[test] fn shared_vectors_edit_only_our_last_insertion() {
        let vs: Vec<Vector> = serde_json::from_str(include_str!("../../../core/testdata/voice_edit_vectors.json")).unwrap();
        assert!(vs.len() >= 30);
        for v in vs {
            let a = typed(&v.text, "Notes").plan(&v.utterance, &v.utterance, Some("Notes"), true, T0 + 1_000);
            if !v.command { assert_eq!(a, Action::Insert(v.utterance.clone())); continue; }
            match &a { Action::Replace { backspaces, .. } => assert!(*backspaces <= graphemes(&v.text)), other => panic!("missed command {:?} -> {other:?}", v.utterance) }
            assert_eq!(apply(&v.text, &a), if v.undo { String::new() } else { v.expect.clone().unwrap() });
        }
    }
    #[test] fn replace_retypes_only_the_changed_tail() {
        assert_eq!(typed("see you Tuesday at noon", "Mail").plan("change Tuesday to Wednesday", "Change Tuesday to Wednesday. ", Some("Mail"), true, T0 + 5),
            Action::Replace { backspaces: "Tuesday at noon".len(), text: "Wednesday at noon".into() });
    }
    #[test] fn other_app_or_switched_off_is_plain_dictation() {
        let (l, d, c) = (typed("see you Tuesday", "Mail"), "Change Tuesday to Wednesday. ", "change Tuesday to Wednesday");
        assert_eq!((l.plan(c, d, Some("Slack"), true, T0), l.plan(c, d, Some("Mail"), false, T0), l.plan("change Friday to Monday", d, Some("Mail"), true, T0)),
            (Action::Insert(d.into()), Action::Insert(d.into()), Action::Insert(d.into())));
    }
    #[test] fn unknown_app_never_edits() {
        let (mut l, d) = (LastInsert::default(), "Change Tuesday to Wednesday. ");
        l.commit(&Action::Insert("see you Tuesday".into()), None, T0);
        assert_eq!(l.plan("change Tuesday to Wednesday", d, None, true, T0), Action::Insert(d.into()));
        let l = typed("see you Tuesday", "Mail");
        assert_eq!((l.plan("change Tuesday to Wednesday", d, None, true, T0), l.plan("undo that", "", None, true, T0)), (Action::Insert(d.into()), Action::Nothing));
    }
    #[test] fn edits_expire_and_happen_once() {
        let (mut l, d, c) = (typed("see you Tuesday", "Mail"), "Change Tuesday to Wednesday. ", "change Tuesday to Wednesday");
        assert_eq!(l.plan(c, d, Some("Mail"), true, T0 + EDIT_WINDOW_MS + 1), Action::Insert(d.into()));
        let a = l.plan(c, d, Some("Mail"), true, T0 + EDIT_WINDOW_MS);
        assert!(matches!(a, Action::Replace { .. }));
        l.commit(&a, Some("Mail"), T0 + EDIT_WINDOW_MS);
        assert_eq!((l.plan("change Wednesday to Thursday", "x", Some("Mail"), true, T0 + EDIT_WINDOW_MS), l.plan("undo that", "", Some("Mail"), true, T0 + EDIT_WINDOW_MS)),
            (Action::Insert("x".into()), Action::Nothing));
    }
    #[test] fn backspaces_count_grapheme_clusters() {
        let fam = "\u{1F468}\u{200D}\u{1F469}\u{200D}\u{1F467}\u{200D}\u{1F466}";
        assert_eq!(typed(&format!("hi {fam} "), "Chat").plan("undo that", "", Some("Chat"), true, T0), Action::Replace { backspaces: 5, text: String::new() });
        let a = typed(&format!("see you Tuesday {fam}"), "Chat").plan("change Tuesday to Wednesday", "x", Some("Chat"), true, T0);
        assert_eq!((a.clone(), apply(&format!("see you Tuesday {fam}"), &a)), (Action::Replace { backspaces: "Tuesday ".len() + 1, text: format!("Wednesday {fam}") }, format!("see you Wednesday {fam}")));
        let a = typed("cafe\u{301} au lait", "Notes").plan("delete lait", "", Some("Notes"), true, T0);
        assert_eq!(apply("cafe\u{301} au lait", &a).trim_end(), "cafe\u{301} au");
    }
    #[test] fn undo_with_nothing_of_ours_types_nothing() {
        assert_eq!(LastInsert::default().plan("undo that", "", Some("Mail"), true, T0), Action::Nothing);
        let mut l = typed("hello there ", "Mail");
        let a = l.plan("undo that", "", Some("Mail"), true, T0);
        assert_eq!(a, Action::Replace { backspaces: 12, text: String::new() });
        l.commit(&a, Some("Mail"), T0);
        assert_eq!(l.plan("undo that", "", Some("Mail"), true, T0), Action::Nothing);
    }
    #[test] fn silence_types_nothing_and_forget_drops_ownership() {
        let mut l = typed("café au lait", "Notes");
        assert_eq!(l.plan("", "", Some("Notes"), true, T0), Action::Nothing);
        assert!(matches!(l.plan("delete lait", "", Some("Notes"), true, T0), Action::Replace { .. }));
        l.forget();
        assert_eq!(l.plan("delete lait", "Delete lait.", Some("Notes"), true, T0), Action::Insert("Delete lait.".into()));
    }
}
