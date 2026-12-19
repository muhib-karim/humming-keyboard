//! Dictation cleanup (`TextCleanup.kt` parity), snippet expansion, and offline per-app profiles.

use fancy_regex::{Captures as FCaptures, Regex as FRegex};
use once_cell::sync::Lazy;
use regex::{Captures, Regex};
use std::borrow::Cow;

const W: &str = r"[\p{L}\p{M}\p{N}_']";
const UNIT: &str = r"(?:[ap]\.?\s?m\.?|o'?clock|%|percent|dollars?|bucks|minutes?|mins?|hours?|days?|weeks?|k|kg|km|miles?)";

fn re(p: &str) -> Regex { Regex::new(p).unwrap_or_else(|e| panic!("bad regex {p}: {e}")) }
fn fre(p: &str) -> FRegex { FRegex::new(p).unwrap_or_else(|e| panic!("bad fancy regex {p}: {e}")) }

pub(crate) fn apply_re(r: &Regex, s: &mut String, rep: &str) { if let Cow::Owned(next) = r.replace_all(s, rep) { *s = next; } }
fn apply_fre(r: &FRegex, s: &mut String, rep: &str) { if let Cow::Owned(next) = r.replace_all(s, rep) { *s = next; } }

macro_rules! lazy_re {
    ($($name:ident => $pat:expr),* $(,)?) => { $(static $name: Lazy<Regex> = Lazy::new(|| re($pat));)* };
}
macro_rules! lazy_fre {
    ($($name:ident => $pat:expr),* $(,)?) => { $(static $name: Lazy<FRegex> = Lazy::new(|| fre($pat));)* };
}

lazy_re! {
    NON_SPEECH => r"(?i)\[[^\]]*\]|\((?:[^)]*(?:music|applause|silence|blank|inaudible|laugh)[^)]*)\)|\*[^*]+\*",
    YOU_KNOW => r"(?i),?\s*\byou know\b,\s*",
    LEADING => r"(?i)^(?:(?:so|well|okay|ok|like|right)\s*,\s*)+",
    MARKER => r"(?i),\s*(no wait|wait,? no|sorry,? i mean|i mean|sorry|no|scratch that|make that|or rather)\s*,?\s+",
    SPOKEN => concat!(
        r"(?i)(?:\s*\b(question mark|exclamation (?:mark|point)|full stop|comma|semicolon|colon|ellipsis|dot dot dot)\b",
        r"|\s*\b(new paragraph|new line)\b\s*|[ \t]*\b((?:open|begin) quotes?)\b[,.]?\s*",
        r"|[ \t]*,?[ \t]*\b((?:(?:close|end) quotes?|unquote))\b",
        r"|[ \t]*,?[ \t]*\b(open (?:bracket|paren|parenthesis))\b[,.]?\s*|[ \t]*,?[ \t]*\b(close (?:bracket|paren|parenthesis))\b)"
    ),
    DELETE_WORD_START => r"(?i)^\s*(?:(?:delete|scratch) (?:the )?last word\b[,.!?]?\s*)+",
    STRICT_HEDGE => r"(?i),\s*(?:like|basically|actually|literally|honestly|sort of|kind of|i mean|you see|anyway)\s*,\s*",
    STRICT_LEADING => r"(?i)(^|[.?!]\s+)(?:(?:basically|actually|honestly|i mean|you know|anyway|anyways|so yeah)\s*,\s*)+",
    STRICT_TRAILING => r"(?i),\s*(?:you know|i guess|or something)\s*([.?!]|$)",
    STRICT_PERIOD => r"(?i)\s*\bperiod\s*$",
    DOUBLED => r"([,;:])\s*([,.?!;:])",
    BULLET => r"(?i)[ \t]*[,;:]?[ \t]*\b(?:(?:next|new) bullet(?: point)?|bullet point)\b[,.;:]?[ \t]*",
    PARAGRAPH => r"\r?\n[ \t\r]*\n",
    DELETE_SENTENCE => r"(?i)^(?:ok(?:ay)?,? )?(?:delete|scratch|undo|remove) (?:that|the last sentence)$",
    NEWLINE_INDENT => r"\n[ \t]+",
    SPACE_BEFORE_PUNCT => r"\s+([,.?!;:])",
    SENTENCE_START => r#"(^|[.?!]\s+|\n)(["(]?)(\p{Ll})"#,
    SENTENCE_SPLIT => r"[.?!]\s+",
}
lazy_fre! {
    FILLER => &format!(r"(?i)(?<!{W})(?:um+|uh+|erm+|(?-i:[Ee]r)|hmm+)(?!{W})[,.]?\s*"),
    NO_FUSED => r"(?i)(?<![\d.])(\d{1,2})\.0\.(\d{1,2}(?::\d\d)?\s*(?:[ap]\.?\s?m\.?|o'?clock))(?!\w)",
    NO_MISHEARD => &format!(r"(?i)(?<![\w.])(\d+(?:[.:]\d+)?)\s*[,.]?\s*(?:no|oh|know|nope)\s*[,.]?\s+(\d+(?:[.:]\d+)?\s*{UNIT})(?!\w)"),
    DELETE_WORD => r"(?i)(?<![\p{L}\p{M}\p{N}'’])[\p{L}\p{M}\p{N}'’]+[,.!?]?\s+(?:delete|scratch) (?:the )?last word\b[,.!?]?",
    STRICT_FILLER => &format!(r"(?i)(?<!{W})(?:ah+|eh+|mm+|mhm|hm+)(?!{W})[,.]?\s*"),
    DOUBLE_PAIR => r"(?i)\b(\p{L}+ \p{L}+) \1\b",
    TIME_AMPM => r"(?<![\p{L}\p{N}])(\d{1,2}(?::\d{2})?)\s?([AaPp])\.?\s?[Mm](?=[\s,.;!?]|$)",
    SENTENCE => r"(?:[^.!?]|[.!?](?!\s|$))+(?:[.!?]+(?=\s|$)|$)",
    SPACE_AFTER_PUNCT => r"([,;:])(?=[^\s\d])",
    LONE_I => &format!(r"(?<!{W})i(?!{W})"),
}

const NOT_AFTER: &[&str] = &[
    "a", "an", "the", "this", "that", "these", "those", "each", "every", "another", "my", "your", "his", "her", "its",
    "our", "their", "which", "what", "no", "any", "some", "first", "second", "third", "last", "one",
];
const KEEP_REPEAT: &[&str] = &["had", "that", "very", "really", "so", "no", "bye", "ha", "haha", "go", "too", "more", "knock", "yeah", "yes"];
const QUESTION_START: &[&str] = &[
    "what", "why", "how", "when", "where", "who", "which", "is", "are", "do", "does", "did", "can", "could", "would",
    "will", "should", "shall", "may", "am", "was", "were", "have", "has",
];
const HALLUCINATIONS: &[&str] = &["thank you for watching", "thanks for watching", "thank you so much for watching", "please subscribe", "like and subscribe", "you"];

#[derive(Debug, Clone, Copy)]
pub struct Opts { pub remove_fillers: bool, pub voice_commands: bool, pub self_corrections: bool, pub strict: bool, pub spoken_numbers: bool }
impl Default for Opts {
    fn default() -> Self { Self { remove_fillers: true, voice_commands: true, self_corrections: true, strict: false, spoken_numbers: true } }
}

fn apply_spoken(s: &mut String) {
    if let Cow::Owned(next) = SPOKEN.replace_all(s, |c: &Captures| {
        match c.iter().skip(1).flatten().next().map_or("", |m| m.as_str()).to_ascii_lowercase().as_str() {
            "question mark" => "?", "exclamation mark" | "exclamation point" => "!", "full stop" => ".",
            "new paragraph" => "\n\n", "new line" => "\n", "comma" => ",", "semicolon" => ";", "colon" => ":",
            "open quote" | "open quotes" | "begin quote" | "begin quotes" => " \"",
            "close quote" | "close quotes" | "end quote" | "end quotes" | "unquote" => "\"",
            "open bracket" | "open paren" | "open parenthesis" => " (",
            "close bracket" | "close paren" | "close parenthesis" => ")",
            _ => "...",
        }
    }) { *s = next; }
}

pub fn apply(raw: &str, dictionary: &[String], o: Opts) -> String {
    let mut t = NON_SPEECH.replace_all(raw, "").into_owned();
    if is_hallucination(&t) { return String::new(); }
    let strict = o.strict && o.remove_fillers;
    if o.remove_fillers {
        apply_fre(&FILLER, &mut t, "");
        if strict { apply_fre(&STRICT_FILLER, &mut t, ""); }
        apply_re(&YOU_KNOW, &mut t, " ");
    }
    if o.voice_commands { apply_spoken(&mut t); t = delete_last_word(&t); }
    if strict {
        apply_re(&STRICT_PERIOD, &mut t, "."); apply_re(&STRICT_TRAILING, &mut t, "$1");
        apply_re(&STRICT_HEDGE, &mut t, " "); apply_re(&STRICT_LEADING, &mut t, "$1");
    }
    t = collapse_spaces(&t);
    if o.remove_fillers { apply_re(&LEADING, &mut t, ""); }
    if o.self_corrections { t = self_correct(&t); }
    let mut t = remove_repeats(&t);
    if o.spoken_numbers {
        let protected: Vec<&str> = dictionary.iter().map(String::as_str).collect();
        t = humming_core_fast::spoken_numbers::spoken_numbers(&t, &protected);
    }
    t = apply_dictionary(&t, dictionary);
    t = compact_times(&t);
    if strict { apply_re(&DOUBLED, &mut t, "$2"); }
    let out = finish(&t);
    if o.voice_commands { retract_sentences(&out) } else { out }
}

/// "Book Friday. Scratch that. Book Saturday." -> "Book Saturday."
pub fn retract_sentences(text: &str) -> String {
    let (mut out, mut changed) = (Vec::new(), false);
    for m in SENTENCE.find_iter(text).filter_map(|m| m.ok()) {
        let s = m.as_str();
        if s.trim().is_empty() { continue; }
        if DELETE_SENTENCE.is_match(s.trim().trim_end_matches(|c: char| ".!?,".contains(c)).trim()) {
            out.pop(); changed = true;
        } else { out.push(s); }
    }
    if changed { out.concat().trim().to_string() } else { text.to_string() }
}

pub(crate) fn capitalize_first(s: &str) -> String {
    let mut c = s.chars();
    c.next().map_or_else(String::new, |f| f.to_uppercase().collect::<String>() + c.as_str())
}

/// "Groceries bullet point eggs bullet point milk." -> "Groceries:\n- Eggs\n- Milk".
pub fn bullet_list(text: &str) -> Option<String> {
    if let Some(m) = PARAGRAPH.find(text) {
        let (head, tail) = (&text[..m.start()], &text[m.end()..]);
        let (a, b) = (bullet_list(head), bullet_list(tail));
        return (a.is_some() || b.is_some())
            .then(|| format!("{}{}{}", a.as_deref().unwrap_or(head), m.as_str(), b.as_deref().unwrap_or(tail)));
    }
    let trim_item = |s: &str| s.trim().trim_end_matches([',', '.', ';', ':']).trim().to_string();
    let (mut parts, mut from) = (Vec::new(), 0);
    for m in BULLET.find_iter(text) {
        let prev = text[..m.start()].split_whitespace().last().unwrap_or("");
        if !NOT_AFTER.contains(&prev.to_lowercase().as_str()) { parts.push(&text[from..m.start()]); from = m.end(); }
    }
    parts.push(&text[from..]);
    if parts.len() < 2 { return None; }
    let (last, mut items, mut tail) = (parts.len() - 1, Vec::new(), String::new());
    for (i, p) in parts.iter().enumerate().skip(1) {
        let mut item = match p.find('\n') {
            Some(nl) if i == last => { tail = p[nl..].to_string(); p[..nl].to_string() }
            Some(_) => p.split_whitespace().collect::<Vec<_>>().join(" "),
            None => p.to_string(),
        };
        item = trim_item(&item);
        if let Some(head) = item.strip_suffix(" and") { item = trim_item(head); }
        if !item.is_empty() { items.push(capitalize_first(&item)); }
    }
    if items.is_empty() { return None; }
    let mut intro = parts[0].trim().to_string();
    match intro.chars().last() {
        Some(c) if c.is_alphanumeric() => intro.push(':'),
        Some(',' | ';') => { intro.pop(); intro.push(':'); }
        _ => {}
    }
    Some(format!("{}- {}{tail}", if intro.is_empty() { String::new() } else { format!("{intro}\n") }, items.join("\n- ")))
}

pub fn compact_times(input: &str) -> String {
    TIME_AMPM.replace_all(input, |c: &FCaptures| format!("{}{}m", &c[1], c[2].to_lowercase())).into_owned()
}

pub fn neutral(raw: &str, dictionary: &[String]) -> String {
    apply_dictionary(&collapse_spaces(&NON_SPEECH.replace_all(raw, "")), dictionary)
}

pub fn is_hallucination(text: &str) -> bool {
    let n = normalize(text);
    HALLUCINATIONS.contains(&n.as_str()) || n.starts_with("subtitles by") || n.starts_with("transcribed by")
}

pub(crate) fn normalize(s: &str) -> String {
    let (mut out, mut space) = (String::with_capacity(s.len()), false);
    for ch in s.chars().flat_map(char::to_lowercase) {
        if ch.is_alphanumeric() {
            if space && !out.is_empty() { out.push(' '); }
            out.push(ch); space = false;
        } else if ch.is_whitespace() { space = true; }
    }
    out
}

fn bare(token: &str) -> String {
    token.chars().filter(|c| c.is_alphanumeric() || *c == '_' || *c == '\'').flat_map(char::to_lowercase).collect()
}

fn collapse_spaces(s: &str) -> String {
    let (mut out, mut prev_sp) = (String::with_capacity(s.len()), false);
    for ch in s.trim().chars() {
        if ch == ' ' || ch == '\t' { if !prev_sp { out.push(' '); prev_sp = true; } } else { out.push(ch); prev_sp = false; }
    }
    out
}

/// "meet at 3, no, 4pm" -> "meet at 4pm"; "to John, sorry, I mean Jane" -> "to Jane".
pub fn self_correct(input: &str) -> String {
    let mut text = NO_FUSED.replace_all(input, "${1}, no, ${2}").into_owned();
    apply_fre(&NO_MISHEARD, &mut text, "${1}, no, ${2}");
    let first_upper = |s: &str| s.chars().next().is_some_and(char::is_uppercase);
    for _ in 0..5 {
        let Some(caps) = MARKER.captures(&text) else { return text };
        let whole = caps.get(0).expect("match");
        let marker = caps[1].to_lowercase();
        let pre = &text[..whole.start()];
        let boundary = [pre.rfind(". "), pre.rfind("? "), pre.rfind("! "), pre.rfind('\n')].into_iter().flatten().max();
        let head = match boundary { None => "", Some(b) if pre.as_bytes()[b] == b'\n' => &pre[..b + 1], Some(b) => &pre[..b + 2] };
        let post = &text[whole.end()..];
        let (y, tail) = post.find(['.', '?', '!', ';', '\n']).map_or((post, ""), |e| (&post[..e], &post[e..]));
        let (bw, yw): (Vec<&str>, Vec<&str>) = (pre[head.len()..].split_whitespace().collect(), y.split_whitespace().collect());
        if bw.is_empty() || yw.is_empty() { return text; }
        let y0 = bare(yw[0]);
        let cut = bw.iter().rposition(|w| bare(w) == y0)
            .or_else(|| yw[0].chars().any(|c| c.is_ascii_digit()).then(|| bw.iter().rposition(|w| w.chars().any(|c| c.is_ascii_digit()))).flatten())
            .or_else(|| first_upper(yw[0]).then(|| (1..bw.len()).rev().find(|&i| first_upper(bw[i]))).flatten());
        let cut = match cut {
            Some(c) => c,
            None if marker == "no" => return text,
            None => if bw.len() > 1 { bw.len().saturating_sub(if yw.len() == 1 { 1 } else { yw.len().min(bw.len() - 1) }) } else { 0 },
        };
        let mut words: Vec<&str> = bw[..cut].to_vec();
        words.extend(yw);
        text = format!("{head}{}{tail}", words.join(" "));
    }
    text
}

fn is_word_char(c: char) -> bool { c.is_alphanumeric() || c == '\'' }

pub fn remove_repeats(input: &str) -> String {
    let mut out: Vec<String> = Vec::new();
    for tok in input.split(' ') {
        if let Some(prev) = out.last() {
            let (a, b) = (bare(prev), bare(tok));
            if !a.is_empty() && a == b && !KEEP_REPEAT.contains(&a.as_str()) && !prev.chars().last().is_some_and(|c| ",.?!;:".contains(c)) {
                let trailing = tok.char_indices().filter(|(_, c)| is_word_char(*c)).last().map_or(tok, |(i, c)| &tok[i + c.len_utf8()..]);
                let kept = prev.trim_end_matches(|c: char| !is_word_char(c)).to_string();
                let last = out.len() - 1;
                out[last] = kept + trailing;
                continue;
            }
        }
        out.push(tok.to_string());
    }
    DOUBLE_PAIR.replace_all(&out.join(" "), "${1}").into_owned()
}

pub fn apply_dictionary(input: &str, terms: &[String]) -> String {
    let mut t = input.to_string();
    for term in terms.iter().map(|s| s.trim()).filter(|s| !s.is_empty()) {
        let body = term.split_whitespace().map(fancy_regex::escape).collect::<Vec<_>>().join(r"\s+");
        if let Ok(r) = FRegex::new(&format!(r"(?i)(?<!{W}){body}(?!{W})")) {
            if let Cow::Owned(next) = r.replace_all(&t, |_: &FCaptures| term.to_string()) { t = next; }
        }
    }
    t
}

pub fn delete_last_word(input: &str) -> String {
    let mut t = input.to_string();
    for _ in 0..5 {
        let prev = t.clone();
        apply_re(&DELETE_WORD_START, &mut t, "");
        apply_fre(&DELETE_WORD, &mut t, "");
        if t == prev { break; }
    }
    t
}

fn apply_sentence_cap_and_punct(input: &str) -> String {
    let mut t = SENTENCE_START.replace_all(input, |c: &Captures| format!("{}{}{}", &c[1], &c[2], c[3].to_uppercase())).into_owned();
    if t.chars().last().is_some_and(|c| c.is_alphanumeric() || c == '\'' || c == '"') {
        let start = SENTENCE_SPLIT.find_iter(&t).map(|m| m.end()).last().unwrap_or(0);
        let first = t[start..].split(' ').next().map(bare).unwrap_or_default();
        t.push(if QUESTION_START.contains(&first.as_str()) { '?' } else { '.' });
    }
    t
}

pub fn ensure_sentence_end(input: &str) -> String { apply_sentence_cap_and_punct(input) }

pub fn finish(input: &str) -> String {
    let mut t = collapse_spaces(input);
    apply_re(&NEWLINE_INDENT, &mut t, "\n");
    apply_re(&SPACE_BEFORE_PUNCT, &mut t, "${1}");
    apply_fre(&SPACE_AFTER_PUNCT, &mut t, "${1} ");
    apply_fre(&LONE_I, &mut t, "I");
    apply_sentence_cap_and_punct(&t)
}

pub fn format_utc_date_time(unix_secs: u64) -> (String, String) {
    let (days, secs) = ((unix_secs / 86_400) as i64, unix_secs % 86_400);
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let (d, m) = (doy - (153 * mp + 2) / 5 + 1, if mp < 10 { mp + 3 } else { mp - 9 });
    let year = yoe + era * 400 + i64::from(m <= 2);
    (format!("{year:04}-{m:02}-{d:02}"), format!("{:02}:{:02}", secs / 3_600, (secs % 3_600) / 60))
}

pub fn expand_snippets(text: &str, date_str: &str, time_str: &str, clipboard: Option<&str>) -> String {
    if !text.contains('{') { return text.to_string(); }
    let (bytes, mut out, mut i, mut last) = (text.as_bytes(), String::with_capacity(text.len()), 0usize, 0usize);
    while i < bytes.len() {
        if bytes[i] == b'{' {
            if let Some(end) = ((i + 1)..(i + 12).min(bytes.len())).take_while(|&j| bytes[j] != b'{').find(|&j| bytes[j] == b'}') {
                let name = &text[i + 1..end];
                let rep = if name.eq_ignore_ascii_case("date") { Some(date_str) }
                    else if name.eq_ignore_ascii_case("time") { Some(time_str) }
                    else if name.eq_ignore_ascii_case("clipboard") { clipboard } else { None };
                if let Some(r) = rep { out.push_str(&text[last..i]); out.push_str(r); i = end + 1; last = i; continue; }
            }
        }
        i += 1;
    }
    out.push_str(&text[last..]);
    out
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AppProfile { #[default] Default, Code, Terminal, Chat, Formal }

pub fn detect_app_profile(app_name: Option<&str>) -> AppProfile {
    let Some(raw) = app_name else { return AppProfile::Default };
    let lower = raw.trim().to_lowercase();
    let norm = lower.strip_suffix(".exe").or_else(|| lower.strip_suffix(".app")).unwrap_or(&lower).trim();
    if norm.is_empty() { return AppProfile::Default; }
    let tokens: Vec<&str> = norm.split(|c: char| !c.is_alphanumeric()).filter(|t| !t.is_empty()).collect();
    let table: &[(AppProfile, &[&str], &[&str])] = &[
        (AppProfile::Terminal, &["terminal", "iterm", "wezterm", "alacritty", "ghostty", "konsole", "powershell", "windowsterminal"],
            &["kitty", "warp", "pwsh", "cmd", "wt", "hyper", "tmux"]),
        (AppProfile::Code, &["vscode", "cursor", "windsurf", "xcode", "intellij", "pycharm", "webstorm", "clion", "rustrover", "goland", "android studio", "studio64", "neovim", "sublime"],
            &["code", "zed", "idea", "nvim", "vim", "emacs", "fleet"]),
        (AppProfile::Chat, &["slack", "discord", "telegram", "whatsapp", "imessage", "messenger", "mattermost", "wechat"],
            &["signal", "messages", "teams", "element", "zulip", "line"]),
        (AppProfile::Formal, &["outlook", "thunderbird", "superhuman", "gmail", "winword", "libreoffice"],
            &["mail", "spark", "word", "pages", "docs", "writer", "notion", "linear", "jira"]),
    ];
    table.iter().find(|(_, subs, toks)| subs.iter().any(|c| norm.contains(c)) || tokens.iter().any(|t| toks.contains(t)))
        .map_or(AppProfile::Default, |x| x.0)
}

pub fn apply_app_profile(text: &str, profile: AppProfile) -> String {
    let trimmed = text.trim();
    if trimmed.is_empty() { return String::new(); }
    match profile {
        AppProfile::Default | AppProfile::Code => trimmed.to_string(),
        AppProfile::Terminal => (if trimmed.ends_with('.') && !trimmed.ends_with("...") { trimmed.trim_end_matches('.') } else { trimmed }).to_lowercase(),
        AppProfile::Chat => if !trimmed.contains('\n') && trimmed.matches(['.', '!', '?']).count() <= 1 && trimmed.ends_with('.') && !trimmed.ends_with("...") && trimmed.split_whitespace().count() <= 18 {
            trimmed.trim_end_matches('.').to_string()
        } else { trimmed.to_string() },
        AppProfile::Formal => apply_sentence_cap_and_punct(trimmed),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn clean(s: &str) -> String { apply(s, &[], Opts::default()) }
    fn strict(s: &str) -> String { apply(s, &[], Opts { strict: true, ..Opts::default() }) }

    #[test] fn fillers_and_capitals() { assert_eq!(clean("um so i think we should go"), "So I think we should go."); }
    #[test] fn the_word_er_is_not_the_filler_er() {
        for (i, e) in [("she went to the ER", "She went to the ER."), ("She went to the ER. It was busy.", "She went to the ER. It was busy."), ("er, I think so", "I think so."), ("Er, I think so.", "I think so.")] { assert_eq!(clean(i), e); }
    }
    #[test] fn self_correction_with_time() { assert_eq!(clean("let's meet at 3, no, 4 pm"), "Let's meet at 4pm."); }
    #[test] fn self_correction_names() { assert_eq!(clean("send it to John, sorry, I mean Jane"), "Send it to Jane."); }
    #[test] fn real_no_is_kept() { assert_eq!(clean("I said no, thanks"), "I said no, thanks."); }
    #[test] fn repeats() {
        for (i, e) in [("I I think we we should go", "I think we should go"), ("we should we should go", "we should go"), ("that that is fine", "that that is fine")] { assert_eq!(remove_repeats(i), e); }
    }
    #[test] fn spoken_punctuation_and_questions() {
        assert_eq!(clean("is it ready question mark new line yes"), "Is it ready?\nYes.");
        assert_eq!(clean("what time is it"), "What time is it?");
    }
    #[test] fn hallucinations_insert_nothing() { assert_eq!((clean("Thank you for watching."), clean("[MUSIC]")), ("".into(), "".into())); }
    #[test] fn dictionary_casing() { assert_eq!(apply("ask okonkwo about github", &["Okonkwo".into(), "GitHub".into()], Opts::default()), "Ask Okonkwo about GitHub."); }
    #[test] fn accuracy_mode_removes_hedge_fillers() {
        for (i, e) in [
            ("So, um, I was, like, thinking we could, you know, meet at 3, no, 4pm", "I was thinking we could meet at 4pm."),
            ("Basically, the build is, honestly, fine", "The build is fine."), ("We ship on Friday, you know.", "We ship on Friday."),
            ("ah, mm, let's go", "Let's go."), ("send the report period", "Send the report."),
        ] { assert_eq!(strict(i), e); }
    }
    #[test] fn accuracy_mode_keeps_meaningful_words() {
        for (i, e) in [("I like this one", "I like this one."), ("it looks like rain", "It looks like rain."), ("it is actually done", "It is actually done."), ("the period ends in May", "The period ends in May."), ("it was, like, huge", "It was huge.")] { assert_eq!(strict(i), e); }
        assert_eq!(clean("it was, like, huge"), "It was, like, huge.");
    }
    #[test] fn verbatim_switches() {
        let o = Opts { remove_fillers: false, voice_commands: false, self_corrections: false, strict: false, spoken_numbers: false };
        assert_eq!(apply("um new line", &[], o), "Um new line.");
    }
    #[test] fn spoken_numbers_integration() {
        assert_eq!(clean("twenty five dollars"), "$25.");
        let off = Opts { spoken_numbers: false, ..Opts::default() };
        assert_eq!(apply("twenty five dollars", &[], off), "Twenty five dollars.");
    }
    #[test] fn spoken_colon_semicolon_quotes_brackets_ellipsis() {
        for (i, e) in [
            ("note colon buy milk", "Note: buy milk."), ("first semicolon second", "First; second."),
            ("he said open quote hi close quote", "He said \"hi\"."), ("open quote hello end quote", "\"Hello\"."),
            ("call me open bracket maybe close bracket tomorrow", "Call me (maybe) tomorrow."),
            ("wait dot dot dot", "Wait..."), ("wait ellipsis", "Wait..."), ("the colonel quotes semicolons", "The colonel quotes semicolons."),
        ] { assert_eq!(clean(i), e); }
    }
    #[test] fn delete_last_word() {
        for (i, e) in [
            ("I love cats delete last word dogs", "I love dogs."), ("I love big cats delete last word delete last word dogs", "I love dogs."),
            ("see you soon. Scratch the last word.", "See you."), ("delete last word", ""), ("delete last word hello", "Hello."),
        ] { assert_eq!(clean(i), e); }
        let o = Opts { remove_fillers: false, voice_commands: false, self_corrections: false, strict: false, spoken_numbers: false };
        assert_eq!(apply("cats delete last word", &[], o), "Cats delete last word.");
    }
    #[test] fn delete_last_word_includes_combining_marks() {
        for (i, e) in [("আমার delete last word", ""), ("আমি delete last word", ""), ("Keep cafe\u{0301} delete last word", "Keep."), ("Keep আমার. Scratch the last word.", "Keep."), ("আমার আমি delete last word delete last word", "")] { assert_eq!(clean(i), e); }
    }
    #[test] fn delete_last_word_includes_apostrophes() {
        for (i, e) in [("Keep don't delete last word", "Keep."), ("Keep don’t delete last word", "Keep."), ("Keep don’t. Scratch the last word.", "Keep."), ("আমি’ও delete last word", "")] { assert_eq!(clean(i), e); }
    }
    #[test] fn repeated_delete_commands_at_start_do_not_overlap() {
        for (i, e) in [("delete last word delete last word hello", "Hello."), ("scratch the last word delete last word scratch last word hello", "Hello."), ("delete last word delete last word", "")] { assert_eq!(clean(i), e); }
    }
    #[test] fn dictionary_does_not_split_combining_marks() {
        assert_eq!(apply_dictionary("cafe cafe\u{0301}", &["CAFE".into()]), "CAFE cafe\u{0301}");
        assert_eq!(apply_dictionary("a\u{0301}cat cat", &["CAT".into()]), "a\u{0301}cat CAT");
    }
    #[test] fn openers_keep_line_breaks_and_absorb_engine_commas() {
        for (i, e) in [
            ("first line new line open quote hello close quote", "First line\n\"Hello\"."),
            ("He said, open quote, hi, close quote.", "He said, \"hi\"."),
            ("Call me, open bracket, maybe, close bracket, tomorrow.", "Call me (maybe), tomorrow."),
            ("can you remove the last word of the title", "Can you remove the last word of the title?"),
        ] { assert_eq!(clean(i), e); }
    }
    #[test] fn bullet_points_become_list_items() {
        for (i, e) in [
            ("Groceries bullet point eggs bullet point milk.", "Groceries:\n- Eggs\n- Milk"),
            ("Bullet point, eggs. Bullet point, milk.", "- Eggs\n- Milk"),
            ("Here is the plan. Bullet point call Sam next bullet book the room.", "Here is the plan.\n- Call Sam\n- Book the room"),
            ("Groceries bullet point eggs bullet point.", "Groceries:\n- Eggs"),
            ("To do bullet point milk.\n\nThanks.", "To do:\n- Milk\n\nThanks."),
        ] { assert_eq!(bullet_list(i).as_deref(), Some(e)); }
    }
    #[test] fn bullet_point_in_prose_is_not_a_marker() {
        for s in ["Bullet points.", "Use bullet points here.", "The second bullet point is wrong.", "Fix the bullet point on slide two.", "See you soon."] { assert_eq!(bullet_list(s), None); }
    }
    #[test] fn paragraphs_end_lists_before_later_markers() {
        assert_eq!(bullet_list("Bullet point eggs.\n\nThanks.\n\nBullet point milk.").as_deref(), Some("- Eggs\n\nThanks.\n\n- Milk"));
        assert_eq!(bullet_list("Bullet point eggs.\n \t\nThanks.\n\nBullet point milk.").as_deref(), Some("- Eggs\n \t\nThanks.\n\n- Milk"));
    }
    #[test] fn delete_that_removes_the_sentence_before() {
        for (i, e) in [("Book Friday. Scratch that. Book Saturday.", "Book Saturday."), ("I am late. Okay, delete that.", ""), ("Delete that.", ""), ("Can you delete that file?", "Can you delete that file?")] { assert_eq!(clean(i), e); }
        let o = Opts { voice_commands: false, ..Opts::default() };
        assert_eq!(apply("Book Friday. Scratch that. Book Saturday.", &[], o), "Book Friday. Scratch that. Book Saturday.");
    }
    #[test] fn delete_that_keeps_following_text_and_edits_lists_before_formatting() {
        assert_eq!(clean("Book Friday. Delete that. Book Saturday."), "Book Saturday.");
        assert_eq!(bullet_list(&clean("Groceries bullet point eggs. Bullet point milk. Delete that. Bullet point bread.")).as_deref(), Some("Groceries:\n- Eggs\n- Bread"));
        assert_eq!(bullet_list(&clean("Groceries bullet point eggs. Bullet point milk. Delete that.")).as_deref(), Some("Groceries:\n- Eggs"));
    }
    #[test] fn bullet_review_fixes() {
        assert_eq!(bullet_list("Groceries bullet point eggs new bullet point milk.").as_deref(), Some("Groceries:\n- Eggs\n- Milk"));
        for s in ["Her bullet point was wrong.", "Which bullet point is it?", "The next bullet point is wrong."] { assert_eq!(bullet_list(s), None); }
        assert_eq!(bullet_list("Groceries bullet point eggs and next bullet milk.").as_deref(), Some("Groceries:\n- Eggs\n- Milk"));
    }
    #[test] fn decimals_do_not_end_a_sentence() {
        assert_eq!(clean("It costs 3.50. Delete that."), "");
        assert_eq!(clean("It costs 3.50. Fine."), "It costs 3.50. Fine.");
    }
    #[test] fn utc_date_time_formatting() {
        assert_eq!(format_utc_date_time(0), ("1970-01-01".into(), "00:00".into()));
        assert_eq!(format_utc_date_time(1_700_000_000), ("2023-11-14".into(), "22:13".into()));
        assert_eq!(format_utc_date_time(1_709_164_800), ("2024-02-29".into(), "00:00".into()));
    }
    #[test] fn shared_snippet_vectors() {
        #[derive(serde::Deserialize)]
        struct VecRow { input: String, date: String, time: String, clipboard: Option<String>, expected: String }
        let rows: Vec<VecRow> = serde_json::from_str(include_str!("../testdata/snippet_vectors.json")).unwrap();
        assert!(rows.len() >= 10);
        for r in rows { assert_eq!(expand_snippets(&r.input, &r.date, &r.time, r.clipboard.as_deref()), r.expected, "snippet mismatch for {:?}", r.input); }
    }
    #[test] fn app_profile_detection_and_formatting() {
        for (app, prof) in [(Some("VS Code"), AppProfile::Code), (Some("Code.exe"), AppProfile::Code), (Some("iTerm2"), AppProfile::Terminal), (Some("gnome-terminal"), AppProfile::Terminal), (Some("Slack"), AppProfile::Chat), (Some("Linear"), AppProfile::Formal), (Some("Outlook"), AppProfile::Formal), (None, AppProfile::Default)] { assert_eq!(detect_app_profile(app), prof); }
        for (inp, prof, exp) in [("Run GitHub CI.", AppProfile::Code, "Run GitHub CI."), ("Run GitHub CI.", AppProfile::Terminal, "run github ci"), ("Sounds good.", AppProfile::Chat, "Sounds good"), ("Are we good?", AppProfile::Chat, "Are we good?"), ("hello team", AppProfile::Formal, "Hello team."), ("check https://example.com", AppProfile::Formal, "Check https://example.com.")] { assert_eq!(apply_app_profile(inp, prof), exp); }
    }
}
