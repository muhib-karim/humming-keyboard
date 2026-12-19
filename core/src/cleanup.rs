//! Rule-based dictation cleanup (M1). Deterministic and conservative.

use crate::text_cleanup::{apply_re, capitalize_first};
use once_cell::sync::Lazy;
use regex::{Captures, Regex};
use std::borrow::Cow;

fn default_true() -> bool { true }

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct CleanupOpts {
    pub remove_fillers: bool, pub capitalize: bool, pub fix_spacing: bool, pub commands: bool,
    pub ensure_final_punctuation: bool, pub remove_repeats: bool, pub self_corrections: bool,
    #[serde(default = "default_true")]
    pub spoken_numbers: bool,
    pub dictionary: Vec<DictionaryEntry>,
}

#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct DictionaryEntry { pub spoken: String, pub written: String }

impl Default for CleanupOpts {
    fn default() -> Self {
        Self {
            remove_fillers: true, capitalize: true, fix_spacing: true, commands: true,
            ensure_final_punctuation: true, remove_repeats: true, self_corrections: true,
            spoken_numbers: true, dictionary: Vec::new(),
        }
    }
}

impl CleanupOpts {
    /// Everything off: `cleanup` returns the input trimmed.
    pub fn none() -> Self {
        Self {
            remove_fillers: false, capitalize: false, fix_spacing: false, commands: false,
            ensure_final_punctuation: false, remove_repeats: false, self_corrections: false,
            spoken_numbers: false, dictionary: Vec::new(),
        }
    }
}

fn re(p: &str) -> Regex { Regex::new(p).expect("static regex") }
macro_rules! lazy_re {
    ($($name:ident => $pat:expr),* $(,)?) => { $(static $name: Lazy<Regex> = Lazy::new(|| re($pat));)* };
}

lazy_re! {
    COMMANDS => r"(?i)\b(new paragraph|new line|question mark|exclamation (?:mark|point)|full stop|period|comma|semicolon|colon)\b",
    YOU_KNOW => r"(?i)(^|[,.!?;:]|\n)\s*you know,",
    SPACES_AROUND_NL => r"[ \t]*\n[ \t]*",
    PUNCT_AFTER_NL => r"\n[ \t]*[,.;:!?]+",
    PUNCT_BEFORE_NL => r",+\n",
    PUNCT_RUN => r"[,.;:!?](?:[ \t]*[,.;:!?])+",
    NO_SPACE_AFTER_PERIOD => r"\.([A-Za-z])",
    LEADING_PUNCT => r"(^|\n)[ \t]*[,.;:]+[ \t]*",
    SELF_CORRECT_STRONG => r"(?i)\b[\w'’$%:.\-]+,?\s+(?:sorry,?\s+i\s+mean|i\s+mean|scratch\s+that)\s*,?\s+",
    SELF_CORRECT_WEAK => r"(\$?\b[\w'’$%:.\-]+),\s+(?:no|wait|no wait|actually|sorry|or rather),\s+([\w'’$%:.\-]+)",
    SELF_CORRECT_TIME_ZERO => r"(?i)\b(?:[01]?\d)\.0\.([01]?\d)\s?([ap]\.?m\b\.?)",
    LEADING_DISCOURSE => r"(?i)(^[\s,]*|[.!?]\s+)(?:so|okay,?\s*so|ok,?\s*so|like|basically|alright,?\s*so),\s*",
    FILLER_IN_COMMAS => r"(\b\w+\s+[\w'’]*[a-z]),\s*(?:u+m+|u+h+m*|e+r+m+|e+r+|h+m+|m+h*m+|you know|like)\s*,\s*([a-z])",
    AMOUNT_RESTART => r"(?i)(\$?\b[\w.]+)\s+([a-z]+),?\s+(?:u+h+|u+m+|e+r+m*|sorry|no|i mean),?\s+(\$?[\w.]+)\s+([a-z]+)\b",
    RETRACT_SENTENCE => r"(?i)(^|[.!?]\s+|\n)[^.!?\n]*[.!?]\s+(?:scratch that|never mind|forget that|delete that|strike that)[.!,]?\s*",
    SENTENCE_RESTART => r"(?i)([^.!?\n]*)([.!?])\s+(?:actually,?\s+no|no,?\s+wait|no,?\s+actually|wait,?\s+no|sorry,?\s+no),?\s+([^.!?\n]+)([.!?]?)",
    LIST_MARKER => r"(?i)(?:^|[\s,.;:])((?:and\s+)?(?:first(?:ly)?|second(?:ly)?|third(?:ly)?|fourth(?:ly)?|fifth(?:ly)?|finally|lastly|number\s+(?:one|two|three|four|five|[1-5])))\b,\s+",
    PARAGRAPH => r"\r?\n[ \t\r]*\n",
    LONE_I => r"\bi\b",
    SENTENCE_START => r"(^|[^.][.!?][ \t]+|\n[ \t]*)([a-z])",
    STARTS_WORD => r"^\w",
    ENDS_WORD => r"\w$",
}

pub fn cleanup(text: &str, opts: &CleanupOpts) -> String {
    let mut s = text.trim().to_string();
    if s.is_empty() { return s; }
    if opts.commands {
        if let Cow::Owned(next) = COMMANDS.replace_all(&s, |c: &Captures| match c[1].to_ascii_lowercase().as_str() {
            "new paragraph" => "\n\n", "new line" => "\n", "question mark" => "?", "comma" => ",",
            "semicolon" => ";", "colon" => ":", "full stop" | "period" => ".", _ => "!",
        }) { s = next; }
    }
    if opts.self_corrections {
        if let Cow::Owned(next) = AMOUNT_RESTART.replace_all(&s, |c: &Captures| {
            let unit = |u: &str| u.to_lowercase().trim_end_matches('s').to_string();
            let num = |w: &str| {
                let l = w.to_lowercase();
                word_kind(w) == WordKind::Number || l.ends_with("teen")
                    || ["twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety", "hundred"].iter().any(|t| l.starts_with(t))
            };
            if num(&c[1]) && num(&c[3]) && unit(&c[2]) == unit(&c[4]) { format!("{} {}", &c[3], &c[4]) } else { c[0].to_string() }
        }) { s = next; }
        while let Cow::Owned(t) = RETRACT_SENTENCE.replace_all(&s, "$1") { if t == s { break; } s = t; }
        s = restart_sentence(&s);
    }
    if opts.remove_fillers {
        apply_re(&FILLER_IN_COMMAS, &mut s, "$1 $2");
        s = humming_core_fast::cleanup_fast::remove_fillers_fast(&s);
        apply_re(&YOU_KNOW, &mut s, "$1");
        for _ in 0..3 { apply_re(&LEADING_DISCOURSE, &mut s, "$1"); }
    }
    if opts.self_corrections { s = apply_self_corrections(&s); }
    if opts.spoken_numbers {
        let protected: Vec<&str> = opts
            .dictionary
            .iter()
            .flat_map(|e| [e.written.trim(), e.spoken.trim()])
            .filter(|t| !t.is_empty())
            .collect();
        s = humming_core_fast::spoken_numbers::spoken_numbers(&s, &protected);
    }
    if opts.remove_repeats { s = remove_repeats(&s); }
    if opts.fix_spacing || opts.commands || opts.remove_fillers {
        apply_re(&PUNCT_AFTER_NL, &mut s, "\n"); apply_re(&SPACES_AROUND_NL, &mut s, "\n"); apply_re(&PUNCT_BEFORE_NL, &mut s, "\n");
        if let Cow::Owned(next) = PUNCT_RUN.replace_all(&s, |c: &Captures| {
            if &c[0] == "..." { "...".into() } else { c[0].chars().filter(|ch| !ch.is_whitespace()).last().map(String::from).unwrap_or_default() }
        }) { s = next; }
        s = s.trim_matches([' ', '\t']).to_string();
        apply_re(&LEADING_PUNCT, &mut s, "$1");
    }
    if opts.fix_spacing {
        s = humming_core_fast::cleanup_fast::normalize_spacing_fast(&s);
        apply_re(&NO_SPACE_AFTER_PERIOD, &mut s, ". $1");
    }
    s = s.trim_matches([' ', '\t']).to_string();
    if opts.capitalize {
        apply_re(&LONE_I, &mut s, "I");
        for _ in 0..2 {
            if let Cow::Owned(next) = SENTENCE_START.replace_all(&s, |c: &Captures| format!("{}{}", &c[1], c[2].to_uppercase())) { s = next; }
        }
    }
    let mut out = s.trim_matches([' ', '\t']).trim_start_matches('\n').to_string();
    if !opts.dictionary.is_empty() { out = apply_dictionary(&out, &opts.dictionary); }
    if opts.fix_spacing { if let Some(l) = format_spoken_list(&out) { return l; } }
    if opts.ensure_final_punctuation && out.chars().last().is_some_and(|c| c.is_alphanumeric() || c == '"' || c == ')') { out.push('.'); }
    out
}

#[derive(PartialEq)]
enum WordKind { Number, Capitalized, Other }

fn word_kind(w: &str) -> WordKind {
    const NUMBER_WORDS: &[&str] = &["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "noon", "midnight"];
    let c = w.trim_matches(|ch: char| ".,;:!?'’".contains(ch));
    let Some(first) = c.chars().next() else { return WordKind::Other };
    if first.is_ascii_digit() || first == '$' || NUMBER_WORDS.contains(&c.to_lowercase().as_str()) { WordKind::Number }
    else if first.is_uppercase() { WordKind::Capitalized } else { WordKind::Other }
}

pub fn apply_self_corrections(text: &str) -> String {
    let mut s = SELF_CORRECT_TIME_ZERO.replace_all(text, "$1$2").into_owned();
    apply_re(&SELF_CORRECT_STRONG, &mut s, "");
    SELF_CORRECT_WEAK.replace_all(&s, |c: &Captures| {
        let (x, y) = (word_kind(&c[1]), word_kind(&c[2]));
        if x != WordKind::Other && x == y { c[2].to_string() } else { c[0].to_string() }
    }).into_owned()
}

fn restart_sentence(text: &str) -> String {
    SENTENCE_RESTART.replace_all(text, |c: &Captures| {
        let (before, lower) = (&c[1], c[1].to_ascii_lowercase());
        match [" at ", " on ", " in ", " to ", " for ", " by ", " from "].iter().filter_map(|p| lower.rfind(p).map(|i| (i, p.len()))).max_by_key(|x| x.0) {
            Some((i, len)) if before.len() - i <= 40 => format!("{}{}{}", &before[..i + len], c[3].trim().trim_end_matches([',', ';']), &c[2]),
            _ => c[0].to_string(),
        }
    }).into_owned()
}

pub fn format_spoken_list(text: &str) -> Option<String> {
    if let Some(m) = PARAGRAPH.find(text) {
        let (head, tail) = (&text[..m.start()], &text[m.end()..]);
        let (a, b) = (format_spoken_list(head), format_spoken_list(tail));
        return (a.is_some() || b.is_some()).then(|| format!("{}{}{}", a.as_deref().unwrap_or(head), m.as_str(), b.as_deref().unwrap_or(tail)));
    }
    const PROSE_BEFORE: &[&str] = &[
        "a", "an", "the", "this", "that", "these", "those", "each", "every", "another", "my", "your", "his", "her", "its",
        "our", "their", "which", "what", "no", "any", "some", "first", "second", "third", "last", "one",
    ];
    let marks: Vec<(usize, usize, String)> = LIST_MARKER.captures_iter(text).filter(|c| {
        let prev = text[..c.get(1).expect("group").start()].split_whitespace().last().unwrap_or("").to_lowercase();
        !PROSE_BEFORE.contains(&prev.as_str())
    }).map(|c| { let m = c.get(1).expect("group"); (m.start(), c.get(0).expect("match").end(), m.as_str().to_lowercase()) }).collect();
    let opener = marks.iter().position(|m| { let w = m.2.trim_start_matches("and ").trim(); w.starts_with("first") || w == "number one" || w == "number 1" })?;
    let rest = &marks[opener..];
    if rest.len() < 2 { return None; }
    let second = rest[1].2.trim_start_matches("and ");
    if !(second.starts_with("second") || second.ends_with("two") || second.ends_with('2') || second == "finally") { return None; }
    let intro = text[..rest[0].0].trim_end().trim_end_matches([',', '.', ';', ':']).trim_end();
    let mut items = Vec::new();
    for (k, m) in rest.iter().enumerate() {
        let raw = text[m.1..rest.get(k + 1).map_or(text.len(), |n| n.0)].trim().trim_end_matches([',', '.', ';', ':', ' ']);
        let raw = raw.strip_suffix(" and").unwrap_or(raw).trim_end_matches(',').trim();
        if raw.is_empty() { return None; }
        items.push(capitalize_first(raw));
    }
    Some(format!("{}- {}", if intro.is_empty() { String::new() } else { format!("{intro}:\n") }, items.join("\n- ")))
}

pub fn remove_repeats(text: &str) -> String {
    humming_core_fast::cleanup_fast::remove_repeats_fast(text)
}

fn phrase_regex(phrase: &str) -> Option<Regex> {
    let p = phrase.trim();
    if p.is_empty() { return None; }
    let body = regex::escape(p).replace("\\ ", r"\s+").replace(' ', r"\s+");
    Regex::new(&format!("(?i){}{}{}", if STARTS_WORD.is_match(p) { r"\b" } else { "" }, body, if ENDS_WORD.is_match(p) { r"\b" } else { "" })).ok()
}

pub fn apply_dictionary(text: &str, entries: &[DictionaryEntry]) -> String {
    let mut s = text.to_string();
    for e in entries {
        let written = e.written.trim();
        if written.is_empty() { continue; }
        let key = if e.spoken.trim().is_empty() { written } else { e.spoken.trim() };
        if let Some(r) = phrase_regex(key) { if let Cow::Owned(next) = r.replace_all(&s, regex::NoExpand(written)) { s = next; } }
    }
    s
}

pub fn dictionary_prompt(entries: &[DictionaryEntry]) -> Option<String> {
    let terms: Vec<&str> = entries.iter().map(|e| e.written.trim()).filter(|w| !w.is_empty()).collect();
    (!terms.is_empty()).then(|| format!("Vocabulary: {}.", terms.join(", ")))
}

#[cfg(test)]
mod tests {
    use super::*;
    fn c(s: &str) -> String { cleanup(s, &CleanupOpts::default()) }

    #[test] fn removes_fillers_and_capitalizes() {
        for (i, e) in [("um so i think uh we should ship it", "So I think we should ship it."), ("Um, hello there.", "Hello there."), ("well, erm, maybe", "Well, maybe.")] { assert_eq!(c(i), e); }
    }
    #[test] fn spoken_commands() {
        for (i, e) in [("hello comma world period how are you question mark", "Hello, world. How are you?"), ("first line new line second line", "First line\nSecond line."), ("intro new paragraph body", "Intro\n\nBody.")] { assert_eq!(c(i), e); }
    }
    #[test] fn absorbs_whisper_punctuation_around_commands() {
        assert_eq!(c("Hello, comma, world. Period."), "Hello, world.");
        assert_eq!(c("Buy milk. New line. Buy bread."), "Buy milk.\nBuy bread.");
    }
    #[test] fn spacing() {
        for (i, e) in [("hello , world .", "Hello, world."), ("wait,what", "Wait, what."), ("version 3.5 is out", "Version 3.5 is out."), ("a  lot   of    space", "A lot of space.")] { assert_eq!(c(i), e); }
    }
    #[test] fn keeps_words_that_contain_fillers() {
        assert_eq!(c("the summer umbrella was humming"), "The summer umbrella was humming.");
        assert_eq!(c("her error"), "Her error.");
    }
    #[test] fn you_know_at_clause_edge() {
        assert_eq!(c("you know, it works"), "It works.");
        assert_eq!(c("I know you know what I mean"), "I know you know what I mean.");
    }
    #[test] fn empty_and_none() {
        assert_eq!(c("   "), "");
        assert_eq!(cleanup("  um hello  ", &CleanupOpts::none()), "um hello");
    }
    #[test] fn short_sentences() {
        for (i, e) in [("so period", "So."), ("hi. how are you? fine! ok", "Hi. How are you? Fine! Ok."), ("i'm here and i'll go", "I'm here and I'll go."), ("hello new line", "Hello\n")] { assert_eq!(c(i), e); }
    }
    #[test] fn stutter_repeats_removed() {
        for (i, e) in [("I I think we we should go", "I think we should go."), ("we, we should", "We should."), ("I know that that is true", "I know that that is true."), ("It is. It is fine", "It is. It is fine.")] { assert_eq!(c(i), e); }
    }
    #[test] fn self_corrections_keep_the_final_value() {
        for (i, e) in [("Let's meet at 3, no, 4pm.", "Let's meet at 4pm."), ("Invite John, sorry, I mean Jane.", "Invite Jane."), ("invite John, I mean Jane", "Invite Jane."), ("Monday, no, Tuesday works", "Tuesday works."), ("call me at five, wait, six", "Call me at six.")] { assert_eq!(c(i), e); }
    }
    #[test] fn self_correction_heard_as_zero() {
        for (i, e) in [("Meet at 3.0.4 pm.", "Meet at 4pm."), ("Meet at 3.0.4pm.", "Meet at 4pm."), ("Version 3.0.4 is out.", "Version 3.0.4 is out."), ("It costs 3.04 dollars.", "It costs 3.04 dollars.")] { assert_eq!(c(i), e); }
    }
    #[test] fn self_corrections_leave_ordinary_no_alone() {
        assert_eq!(c("I said, no, thanks"), "I said, no, thanks.");
        assert_eq!(c("Yes, no, maybe"), "Yes, no, maybe.");
    }
    #[test] fn fillers_repeats_and_corrections_together() { assert_eq!(c("um so I I need uh 3, no, 4 tickets"), "So I need 4 tickets."); }
    #[test] fn dictionary_replaces_and_fixes_case() {
        let opts = CleanupOpts {
            dictionary: vec![DictionaryEntry { spoken: String::new(), written: "GitHub".into() }, DictionaryEntry { spoken: "hum ing".into(), written: "Humming".into() }, DictionaryEntry { spoken: "hum ops".into(), written: "Hum Ops".into() }],
            ..CleanupOpts::default()
        };
        assert_eq!(cleanup("push it to github and tell hum ops about hum ing", &opts), "Push it to GitHub and tell Hum Ops about Humming.");
        assert_eq!(cleanup("githubber stays", &opts), "Githubber stays.");
    }
    #[test] fn dictionary_prompt_lists_terms() {
        assert_eq!(dictionary_prompt(&[DictionaryEntry { spoken: "".into(), written: "Omar".into() }]).as_deref(), Some("Vocabulary: Omar."));
        assert_eq!(dictionary_prompt(&[]), None);
    }
    #[test] fn replacements_do_not_split_combining_marks() {
        for (input, spoken, expected) in [("রাম রামি", "রাম", "X রামি"), ("cafe cafe\u{0301}", "cafe", "X cafe\u{0301}"), ("cafe\u{0301} cafe\u{0301}s", "cafe\u{0301}", "X cafe\u{0301}s"), ("a\u{0301}cat cat", "cat", "a\u{0301}cat X")] {
            assert_eq!(apply_dictionary(input, &[DictionaryEntry { spoken: spoken.into(), written: "X".into() }]), expected);
        }
    }
    #[test] fn p0_acceptance_rules() {
        for (i, e) in [("um, so, uh, I think we should ship it", "I think we should ship it."), ("I I think we we should go", "I think we should go."), ("um, meet at 3, no, 4pm", "Meet at 4pm."), ("send it to John, sorry, I mean Jane", "Send it to Jane."), ("what time is it question mark", "What time is it?"), ("see you soon", "See you soon.")] { assert_eq!(c(i), e); }
        let opts = CleanupOpts { dictionary: vec![DictionaryEntry { spoken: String::new(), written: "Humming".into() }, DictionaryEntry { spoken: String::new(), written: "Okonkwo".into() }], ..CleanupOpts::default() };
        assert_eq!(cleanup("open humming and ping okonkwo", &opts), "Open Humming and ping Okonkwo.");
    }
    #[test] fn discourse_opener_needs_a_comma() {
        for (i, e) in [("so, we ship today. like, maybe tomorrow", "We ship today. Maybe tomorrow."), ("well, maybe", "Well, maybe."), ("so we ship today", "So we ship today."), ("I like, really like it", "I like, really like it.")] { assert_eq!(c(i), e); }
    }
    #[test] fn ellipsis_kept() { assert_eq!(c("well... okay"), "Well... okay."); }
    #[test] fn sentence_restart_keeps_its_place_after_non_ascii_text() {
        for (i, e) in [("Pick up the kids at three thirty? Actually, no, four o'clock.", "Pick up the kids at four o'clock?"), ("İlkay picks up the kids at three thirty? Actually, no, four o'clock.", "İlkay picks up the kids at four o'clock?"), ("İlkay at école? Actually, no, home.", "İlkay at home?")] { assert_eq!(restart_sentence(i), e); }
    }
    #[test] fn clean_set_rule_only() {
        let set: &[(&str, &str)] = &[
            ("Um, so, I think we should meet at 5, no wait, 6.", "I think we should meet at 6."),
            ("Can you uh pick up the kids at three thirty? Actually, no, four o'clock.", "Can you pick up the kids at four o'clock?"),
            ("Let's book the table for Friday. Scratch that. Let's book it for Saturday.", "Let's book it for Saturday."),
            ("I need to buy eggs, milk, I mean oat milk, and bread.", "I need to buy eggs, oat milk, and bread."),
            ("So, basically, the meeting is moved to Tuesday.", "The meeting is moved to Tuesday."),
            ("The shopping list is first, eggs, second, milk, third, bread.", "The shopping list is:\n- Eggs\n- Milk\n- Bread"),
            ("I I I think that's that's a great idea.", "I think that's a great idea."),
            ("Hmm, tell John the report is, you know, almost done.", "Tell John the report is almost done."),
            ("Send it to Sarah, sorry, I mean Rachel.", "Send it to Rachel."),
            ("We have three things to do. Number one, call the bank. Number two, pay rent. Number three, book flights.", "We have three things to do:\n- Call the bank\n- Pay rent\n- Book flights"),
            ("Okay, so, the flight lands at 7.30 pm.", "The flight lands at 7.30 pm."),
            ("Meet me at the cafe on Main Street, or rather the one on Oak Street.", "Meet me at the cafe on Oak Street."),
            ("Uh, the budget is $500, no, $600.", "The budget is $600."),
            ("Well, I was thinking we could, um, go hiking this weekend.", "I was thinking we could go hiking this weekend."),
            ("Remind me to call mom. Never mind. Remind me to text mom.", "Remind me to text mom."),
            ("Please bring, like, snacks and drinks.", "Please bring snacks and drinks."),
            ("The deadline is Monday, wait, Tuesday, at noon.", "The deadline is Tuesday, at noon."),
            ("Erm, can we push the call to 3 pm? Thanks.", "Can we push the call to 3 pm? Thanks."),
            ("For the trip we need first, passports, second, chargers, and finally, sunscreen.", "For the trip we need:\n- Passports\n- Chargers\n- Sunscreen"),
            ("Tell him I'll be there in ten minutes, uh, fifteen minutes.", "Tell him I'll be there in fifteen minutes."),
        ];
        let rule_only = CleanupOpts { spoken_numbers: false, ..CleanupOpts::default() };
        let exact = set.iter().filter(|(inp, want)| cleanup(inp, &rule_only) == *want).count();
        assert!(exact >= 16, "clean set exact {exact}/20");
    }
    #[test] fn spoken_numbers_enabled_by_default_and_togglable() {
        assert!(CleanupOpts::default().spoken_numbers);
        assert!(!CleanupOpts::none().spoken_numbers);
        assert_eq!(c("Can you uh pick up the kids at three thirty? Actually, no, four o'clock."), "Can you pick up the kids at 4 o'clock?");
        assert_eq!(c("Tell him I'll be there in ten minutes, uh, fifteen minutes."), "Tell him I'll be there in 15 minutes.");
        assert_eq!(c("twenty twenty six"), "2026.");
        assert_eq!(c("fifteen thousand"), "15,000.");
        assert_eq!(c("seven fifteen pm"), "7:15 PM.");
        assert_eq!(c("five five five one two three four five six seven"), "555-123-4567.");
        assert_eq!(cleanup("twenty five dogs", &CleanupOpts { spoken_numbers: false, ..CleanupOpts::default() }), "Twenty five dogs.");
        let opts = CleanupOpts {
            dictionary: vec![DictionaryEntry { spoken: "five guys".into(), written: "Five Guys".into() }],
            ..CleanupOpts::default()
        };
        assert_eq!(cleanup("five guys", &opts), "Five Guys.");
    }
    #[test] fn a_second_in_prose_is_not_a_list() {
        assert_eq!(format_spoken_list("First, give me a second, then we can go."), None);
        assert_eq!(format_spoken_list("The list is first, eggs, second, milk.").as_deref(), Some("The list is:\n- Eggs\n- Milk"));
    }
    #[test] fn list_needs_two_markers_with_commas() {
        assert_eq!(c("first line new line second line"), "First line\nSecond line.");
        assert_eq!(c("first, we eat."), "First, we eat.");
    }
    #[test] fn paragraphs_end_spoken_lists_before_later_markers() {
        assert_eq!(format_spoken_list("First, eggs, second, bread.\n\nThanks.\n\nFirst, milk, second, tea.").as_deref(), Some("- Eggs\n- Bread\n\nThanks.\n\n- Milk\n- Tea"));
        assert_eq!(format_spoken_list("First, eggs.\n\nSecond, milk."), None);
    }
}
