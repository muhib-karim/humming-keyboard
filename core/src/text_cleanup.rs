//! Dictation cleanup: a line-for-line port of the Android keyboard's `TextCleanup.kt`, so a sentence dictated on
//! the phone and on the desktop comes out the same. Order: drop non-speech/hallucinations -> fillers -> spoken
//! punctuation and "delete last word" -> leading discourse markers -> self-corrections ("3, no, 4pm" -> "4pm") -> repeated words ->
//! dictionary casing -> compact times -> capitals and final punctuation -> "delete that" said as its own sentence
//! (Android's `VoiceCommands.kt`). `bullet_list` (1.7) is Android's `ListFormat.bullets`, run by `finalize_text`.
//!
//! Also provides deterministic voice snippet variable expansion (`{date}`, `{time}`, `{clipboard}`) and
//! offline per-app profile detection/formatting (`Code`, `Terminal`, `Chat`, `Formal`).
//!
//! Uses `fancy_regex` because the Kotlin patterns need look-around and back-references.

use fancy_regex::{Captures, Regex};
use once_cell::sync::Lazy;

const W: &str = r"[\p{L}\p{M}\p{N}_']";
const UNIT: &str = r"(?:[ap]\.?\s?m\.?|o'?clock|%|percent|dollars?|bucks|minutes?|mins?|hours?|days?|weeks?|k|kg|km|miles?)";

fn re(p: &str) -> Regex {
    Regex::new(p).unwrap_or_else(|e| panic!("bad cleanup pattern {p}: {e}"))
}

static NON_SPEECH: Lazy<Regex> = Lazy::new(|| {
    re(r"(?i)\[[^\]]*\]|\((?:[^)]*(?:music|applause|silence|blank|inaudible|laugh)[^)]*)\)|\*[^*]+\*")
});
// "ER" in capitals is the emergency room, not the hesitation "er": (?-i:[Ee]r) matches only "er" and "Er".
static FILLER: Lazy<Regex> =
    Lazy::new(|| re(&format!(r"(?i)(?<!{W})(?:um+|uh+|erm+|(?-i:[Ee]r)|hmm+)(?!{W})[,.]?\s*")));
static YOU_KNOW: Lazy<Regex> = Lazy::new(|| re(r"(?i),?\s*\byou know\b,\s*"));
static LEADING: Lazy<Regex> = Lazy::new(|| re(r"(?i)^(?:(?:so|well|okay|ok|like|right)\s*,\s*)+"));
static MARKER: Lazy<Regex> = Lazy::new(|| {
    re(r"(?i),\s*(no wait|wait,? no|sorry,? i mean|i mean|sorry|no|scratch that|make that|or rather)\s*,?\s+")
});
static NO_FUSED: Lazy<Regex> =
    Lazy::new(|| re(r"(?i)(?<![\d.])(\d{1,2})\.0\.(\d{1,2}(?::\d\d)?\s*(?:[ap]\.?\s?m\.?|o'?clock))(?!\w)"));
static NO_MISHEARD: Lazy<Regex> = Lazy::new(|| {
    re(&format!(r"(?i)(?<![\w.])(\d+(?:[.:]\d+)?)\s*[,.]?\s*(?:no|oh|know|nope)\s*[,.]?\s+(\d+(?:[.:]\d+)?\s*{UNIT})(?!\w)"))
});
static SPOKEN: Lazy<Vec<(Regex, &'static str)>> = Lazy::new(|| {
    vec![
        (re(r"(?i)\s*\bquestion mark\b"), "?"),
        (re(r"(?i)\s*\bexclamation (?:mark|point)\b"), "!"),
        (re(r"(?i)\s*\bfull stop\b"), "."),
        (re(r"(?i)\s*\bnew paragraph\b\s*"), "\n\n"),
        (re(r"(?i)\s*\bnew line\b\s*"), "\n"),
        (re(r"(?i)\s*\bcomma\b"), ","),
        // 1.7: the same additions as Android and iOS. "period" and "dash" stay out: too often meant as words.
        (re(r"(?i)\s*\bsemicolon\b"), ";"),
        (re(r"(?i)\s*\bcolon\b"), ":"),
        // Openers and closers also take the commas a punctuating engine puts around them, and keep a preceding line break.
        (re(r"(?i)[ \t]*\b(?:open|begin) quotes?\b[,.]?\s*"), " \""),
        (re(r"(?i)[ \t]*,?[ \t]*\b(?:(?:close|end) quotes?|unquote)\b"), "\""),
        (re(r"(?i)[ \t]*,?[ \t]*\bopen (?:bracket|paren|parenthesis)\b[,.]?\s*"), " ("),
        (re(r"(?i)[ \t]*,?[ \t]*\bclose (?:bracket|paren|parenthesis)\b"), ")"),
        (re(r"(?i)\s*\b(?:ellipsis|dot dot dot)\b"), "..."),
    ]
});
// "delete last word" / "scratch the last word" removes the word said before it (or just itself at the start).
static DELETE_WORD: Lazy<Regex> =
    Lazy::new(|| re(r"(?i)(?<![\p{L}\p{M}\p{N}'’])[\p{L}\p{M}\p{N}'’]+[,.!?]?\s+(?:delete|scratch) (?:the )?last word\b[,.!?]?"));
static DELETE_WORD_START: Lazy<Regex> =
    Lazy::new(|| re(r"(?i)^\s*(?:(?:delete|scratch) (?:the )?last word\b[,.!?]?\s*)+"));
// Accuracy mode (strict): hedge words that are only filler when set off by commas, extra hesitation sounds, a spoken
// "period" at the very end, and doubled punctuation. Same rules as Android and iOS.
static STRICT_FILLER: Lazy<Regex> = Lazy::new(|| re(&format!(r"(?i)(?<!{W})(?:ah+|eh+|mm+|mhm|hm+)(?!{W})[,.]?\s*")));
static STRICT_HEDGE: Lazy<Regex> = Lazy::new(|| {
    re(r"(?i),\s*(?:like|basically|actually|literally|honestly|sort of|kind of|i mean|you see|anyway)\s*,\s*")
});
static STRICT_LEADING: Lazy<Regex> = Lazy::new(|| {
    re(r"(?i)(^|[.?!]\s+)(?:(?:basically|actually|honestly|i mean|you know|anyway|anyways|so yeah)\s*,\s*)+")
});
static STRICT_TRAILING: Lazy<Regex> = Lazy::new(|| re(r"(?i),\s*(?:you know|i guess|or something)\s*(?=[.?!]|$)"));
static STRICT_PERIOD: Lazy<Regex> = Lazy::new(|| re(r"(?i)\s*\bperiod\s*$"));
static DOUBLED: Lazy<Regex> = Lazy::new(|| re(r"([,;:])\s*([,.?!;:])"));
static SENT_END: Lazy<Regex> = Lazy::new(|| re(r"[.?!;\n]"));
static SPACES: Lazy<Regex> = Lazy::new(|| re(r"[ \t]+"));
static WS: Lazy<Regex> = Lazy::new(|| re(r"\s+"));
static NON_WORD: Lazy<Regex> = Lazy::new(|| re(r"[^\p{L}\p{N}_']"));
static NORM_STRIP: Lazy<Regex> = Lazy::new(|| re(r"[^\p{L}\p{N}\s]"));
static DOUBLE_PAIR: Lazy<Regex> = Lazy::new(|| re(r"(?i)\b(\p{L}+ \p{L}+) \1\b"));
static TIME_AMPM: Lazy<Regex> =
    Lazy::new(|| re(r"(?<![\p{L}\p{N}])(\d{1,2}(?::\d{2})?)\s?([AaPp])\.?\s?[Mm](?=[\s,.;!?]|$)"));
// 1.7: "bullet point" starts a list item; "delete that" said as its own sentence removes the sentence before it.
static BULLET: Lazy<Regex> =
    Lazy::new(|| re(r"(?i)[ \t]*[,;:]?[ \t]*\b(?:(?:next|new) bullet(?: point)?|bullet point)\b[,.;:]?[ \t]*"));
/// A marker after one of these words is the thing itself ("the second bullet point"), not a command.
const NOT_AFTER: &[&str] = &[
    "a", "an", "the", "this", "that", "these", "those", "each", "every", "another", "my", "your", "his", "her", "its", "our",
    "their", "which", "what", "no", "any", "some", "first", "second", "third", "last", "one",
];
static DELETE_SENTENCE: Lazy<Regex> =
    Lazy::new(|| re(r"(?i)^(?:ok(?:ay)?,? )?(?:delete|scratch|undo|remove) (?:that|the last sentence)$"));
// A mark only ends a sentence before a space or the end, so "3.50" stays one sentence.
static SENTENCE: Lazy<Regex> = Lazy::new(|| re(r"(?:[^.!?]|[.!?](?!\s|$))+(?:[.!?]+(?=\s|$)|$)"));
static NEWLINE_INDENT: Lazy<Regex> = Lazy::new(|| re(r"\n[ \t]+"));
static SPACE_BEFORE_PUNCT: Lazy<Regex> = Lazy::new(|| re(r"\s+([,.?!;:])"));
static SPACE_AFTER_PUNCT: Lazy<Regex> = Lazy::new(|| re(r"([,;:])(?=[^\s\d])"));
static LONE_I: Lazy<Regex> = Lazy::new(|| re(&format!(r"(?<!{W})i(?!{W})")));
// A sentence may open with a quote or bracket ("\"hello" -> "\"Hello").
static SENTENCE_START: Lazy<Regex> = Lazy::new(|| re(r#"(^|[.?!]\s+|\n)(["(]?)(\p{Ll})"#));
static SENTENCE_SPLIT: Lazy<Regex> = Lazy::new(|| re(r"(?<=[.?!])\s+"));

const KEEP_REPEAT: &[&str] =
    &["had", "that", "very", "really", "so", "no", "bye", "ha", "haha", "go", "too", "more", "knock", "yeah", "yes"];
const QUESTION_START: &[&str] = &[
    "what", "why", "how", "when", "where", "who", "which", "is", "are", "do", "does", "did", "can", "could", "would",
    "will", "should", "shall", "may", "am", "was", "were", "have", "has",
];
/// Classic speech-model outputs on silence or noise; a transcript that is only one of these inserts nothing.
const HALLUCINATIONS: &[&str] = &[
    "thank you for watching",
    "thanks for watching",
    "thank you so much for watching",
    "please subscribe",
    "like and subscribe",
    "you",
];

/// Which rule groups run. `Opts::default()` is everything on, which is what Android runs.
#[derive(Debug, Clone, Copy)]
pub struct Opts {
    pub remove_fillers: bool,
    pub voice_commands: bool,
    pub self_corrections: bool,
    /// Accuracy mode: the strict rules (hedge fillers set off by commas, a final spoken "period").
    pub strict: bool,
}

impl Default for Opts {
    fn default() -> Self {
        Self { remove_fillers: true, voice_commands: true, self_corrections: true, strict: false }
    }
}

fn replace_all(r: &Regex, text: &str, rep: &str) -> String {
    r.replace_all(text, rep).into_owned()
}

pub fn apply(raw: &str, dictionary: &[String], o: Opts) -> String {
    let mut t = replace_all(&NON_SPEECH, raw, "");
    if is_hallucination(&t) {
        return String::new();
    }
    let strict = o.strict && o.remove_fillers;
    if o.remove_fillers {
        t = replace_all(&FILLER, &t, "");
        if strict {
            t = replace_all(&STRICT_FILLER, &t, "");
        }
        t = replace_all(&YOU_KNOW, &t, " ");
    }
    if o.voice_commands {
        for (r, rep) in SPOKEN.iter() {
            t = replace_all(r, &t, rep);
        }
        t = delete_last_word(&t);
    }
    if strict {
        t = replace_all(&STRICT_PERIOD, &t, ".");
        t = replace_all(&STRICT_TRAILING, &t, "");
        t = replace_all(&STRICT_HEDGE, &t, " ");
        t = replace_all(&STRICT_LEADING, &t, "$1");
    }
    t = collapse_spaces(&t);
    if o.remove_fillers {
        t = replace_all(&LEADING, &t, "");
    }
    if o.self_corrections {
        t = self_correct(&t);
    }
    t = remove_repeats(&t);
    t = apply_dictionary(&t, dictionary);
    t = compact_times(&t);
    if strict {
        t = replace_all(&DOUBLED, &t, "$2");
    }
    let out = finish(&t);
    if o.voice_commands {
        retract_sentences(&out)
    } else {
        out
    }
}

/// "Book Friday. Scratch that. Book Saturday." -> "Book Saturday." The command must be the whole sentence
/// ("delete that", "scratch that", "undo that", "remove that", "delete the last sentence", optionally after "okay,").
pub fn retract_sentences(text: &str) -> String {
    let mut out: Vec<&str> = Vec::new();
    let mut changed = false;
    for m in SENTENCE.find_iter(text).filter_map(|m| m.ok()) {
        let s = m.as_str();
        if s.trim().is_empty() {
            continue;
        }
        let bare = s.trim().trim_end_matches(|c: char| ".!?,".contains(c)).trim();
        if DELETE_SENTENCE.is_match(bare).unwrap_or(false) {
            out.pop();
            changed = true;
        } else {
            out.push(s);
        }
    }
    if changed {
        out.concat().trim().to_string()
    } else {
        text.to_string()
    }
}

fn trim_item(s: &str) -> String {
    s.trim().trim_end_matches(|c: char| ",.;:".contains(c)).trim().to_string()
}

fn capitalize(s: &str) -> String {
    let mut c = s.chars();
    match c.next() {
        Some(f) => f.to_uppercase().collect::<String>() + c.as_str(),
        None => String::new(),
    }
}

/// "Groceries bullet point eggs bullet point milk." -> "Groceries:\n- Eggs\n- Milk"; None when there is no item.
/// The last item ends at its line break and the rest of the text follows the list.
pub fn bullet_list(text: &str) -> Option<String> {
    static PARAGRAPH: Lazy<Regex> = Lazy::new(|| re(r"\r?\n[ \t\r]*\n"));
    if let Some(m) = PARAGRAPH.find(text).ok().flatten() {
        let (head, tail) = (&text[..m.start()], &text[m.end()..]);
        let (a, b) = (bullet_list(head), bullet_list(tail));
        return if a.is_none() && b.is_none() {
            None
        } else {
            Some(format!("{}{}{}", a.as_deref().unwrap_or(head), m.as_str(), b.as_deref().unwrap_or(tail)))
        };
    }
    let mut parts: Vec<&str> = Vec::new();
    let mut from = 0;
    for m in BULLET.find_iter(text).filter_map(|m| m.ok()) {
        let prev = text[..m.start()].split_whitespace().last().unwrap_or("");
        if NOT_AFTER.contains(&prev.to_lowercase().as_str()) {
            continue;
        }
        parts.push(&text[from..m.start()]);
        from = m.end();
    }
    parts.push(&text[from..]);
    if parts.len() < 2 {
        return None;
    }
    let last = parts.len() - 1;
    let mut items: Vec<String> = Vec::new();
    let mut tail = String::new();
    for (i, p) in parts.iter().enumerate().skip(1) {
        let mut item = p.to_string();
        if let Some(nl) = p.find('\n') {
            if i == last {
                tail = p[nl..].to_string();
                item = p[..nl].to_string();
            } else {
                item = p.split_whitespace().collect::<Vec<_>>().join(" ");
            }
        }
        let mut item = trim_item(&item);
        if let Some(head) = item.strip_suffix(" and") {
            item = trim_item(head);
        }
        if !item.is_empty() {
            items.push(capitalize(&item));
        }
    }
    if items.is_empty() {
        return None;
    }
    let mut intro = parts[0].trim().to_string();
    let end = intro.chars().last();
    match end {
        Some(c) if c.is_alphanumeric() => intro.push(':'),
        Some(',') | Some(';') => {
            intro.pop();
            intro.push(':');
        }
        _ => {}
    }
    let head = if intro.is_empty() { String::new() } else { format!("{intro}\n") };
    Some(format!("{head}- {}{tail}", items.join("\n- ")))
}

/// "4 pm", "4 p.m.", "10:30 AM" -> "4pm", "10:30am" (the way people type times).
pub fn compact_times(input: &str) -> String {
    TIME_AMPM
        .replace_all(input, |c: &Captures| format!("{}{}m", &c[1], c[2].to_lowercase()))
        .into_owned()
}

/// Multilingual model (1.8): the words may not be English, so none of the English rules run (no fillers,
/// self-corrections, spoken commands, repeats, times, casing or end punctuation): only non-speech tags are
/// dropped, spaces collapsed and the user's own dictionary applied. "Kot i pies" stays "Kot i pies".
pub fn neutral(raw: &str, dictionary: &[String]) -> String {
    let t = replace_all(&NON_SPEECH, raw, "");
    apply_dictionary(collapse_spaces(&t).trim(), dictionary)
}

pub fn is_hallucination(text: &str) -> bool {
    let n = normalize(text);
    HALLUCINATIONS.contains(&n.as_str()) || n.starts_with("subtitles by") || n.starts_with("transcribed by")
}

fn normalize(s: &str) -> String {
    let lower = s.to_lowercase();
    let stripped = replace_all(&NORM_STRIP, &lower, "");
    replace_all(&WS, stripped.trim(), " ")
}

fn bare(token: &str) -> String {
    replace_all(&NON_WORD, token, "").to_lowercase()
}

fn collapse_spaces(s: &str) -> String {
    replace_all(&SPACES, s, " ").trim().to_string()
}

fn first_is_upper(s: &str) -> bool {
    s.chars().next().map(|c| c.is_uppercase()).unwrap_or(false)
}

/// "meet at 3, no, 4pm" -> "meet at 4pm"; "to John, sorry, I mean Jane" -> "to Jane".
pub fn self_correct(input: &str) -> String {
    let fused = replace_all(&NO_FUSED, input, "${1}, no, ${2}");
    let mut text = replace_all(&NO_MISHEARD, &fused, "${1}, no, ${2}");
    for _ in 0..5 {
        let Ok(Some(caps)) = MARKER.captures(&text) else { return text };
        let whole = caps.get(0).expect("match");
        let marker = caps[1].to_lowercase();
        let pre = &text[..whole.start()];
        let boundary = [pre.rfind(". "), pre.rfind("? "), pre.rfind("! "), pre.rfind('\n')].into_iter().flatten().max();
        let head = match boundary {
            None => "",
            Some(b) if pre.as_bytes()[b] == b'\n' => &pre[..b + 1],
            Some(b) => &pre[..b + 2],
        };
        let seg = &pre[head.len()..];
        let post = &text[whole.end()..];
        let end = SENT_END.find(post).ok().flatten().map(|m| m.start());
        let (y, tail) = match end {
            Some(e) => (&post[..e], &post[e..]),
            None => (post, ""),
        };
        let bw: Vec<&str> = seg.split_whitespace().collect();
        let yw: Vec<&str> = y.split_whitespace().collect();
        if bw.is_empty() || yw.is_empty() {
            return text;
        }
        let y0 = bare(yw[0]);
        let mut cut = bw.iter().rposition(|w| bare(w) == y0);
        if cut.is_none() && yw[0].chars().any(|c| c.is_ascii_digit()) {
            cut = bw.iter().rposition(|w| w.chars().any(|c| c.is_ascii_digit()));
        }
        if cut.is_none() && first_is_upper(yw[0]) {
            cut = (1..bw.len()).rev().find(|&i| first_is_upper(bw[i]));
        }
        let cut = match cut {
            Some(c) => c,
            None => {
                // A bare "no" with no clear slot to replace is probably a real "no": leave the sentence alone.
                if marker == "no" {
                    return text;
                }
                let n = if yw.len() == 1 { 1 } else { yw.len().min(bw.len() - 1) };
                if bw.len() > 1 {
                    bw.len().saturating_sub(n)
                } else {
                    0
                }
            }
        };
        let mut words: Vec<&str> = bw[..cut].to_vec();
        words.extend(yw.iter());
        text = format!("{}{}{}", head, words.join(" "), tail);
    }
    text
}

fn is_word_char(c: char) -> bool {
    c.is_alphanumeric() || c == '\''
}

/// "I I think we we should go" -> "I think we should go"; "we should we should go" -> "we should go".
pub fn remove_repeats(input: &str) -> String {
    let mut out: Vec<String> = Vec::new();
    for tok in input.split(' ') {
        if let Some(prev) = out.last() {
            let a = bare(prev);
            let b = bare(tok);
            let prev_ends_clause = prev.chars().last().map(|c| ",.?!;:".contains(c)).unwrap_or(false);
            if !a.is_empty() && a == b && !KEEP_REPEAT.contains(&a.as_str()) && !prev_ends_clause {
                let trailing = match tok.char_indices().filter(|(_, c)| is_word_char(*c)).last() {
                    Some((i, c)) => &tok[i + c.len_utf8()..],
                    None => tok,
                };
                let kept = prev.trim_end_matches(|c: char| !is_word_char(c)).to_string();
                let last = out.len() - 1;
                out[last] = kept + trailing;
                continue;
            }
        }
        out.push(tok.to_string());
    }
    replace_all(&DOUBLE_PAIR, &out.join(" "), "${1}")
}

/// Dictionary terms win over whatever casing the engine produced ("okonkwo" -> "Okonkwo").
pub fn apply_dictionary(input: &str, terms: &[String]) -> String {
    let mut t = input.to_string();
    for raw in terms {
        let term = raw.trim();
        if term.is_empty() {
            continue;
        }
        let body = term.split_whitespace().map(fancy_regex::escape).collect::<Vec<_>>().join(r"\s+");
        if let Ok(r) = Regex::new(&format!(r"(?i)(?<!{W}){body}(?!{W})")) {
            t = r.replace_all(&t, |_: &Captures| term.to_string()).into_owned();
        }
    }
    t
}

/// "I love cats delete last word dogs" -> "I love dogs"; repeated commands remove one word each.
pub fn delete_last_word(input: &str) -> String {
    let mut t = input.to_string();
    for _ in 0..5 {
        let next = replace_all(&DELETE_WORD, &replace_all(&DELETE_WORD_START, &t, ""), "");
        if next == t {
            break;
        }
        t = next;
    }
    t
}

/// Capitalize sentence starts and ensure final sentence punctuation without disturbing URLs/times.
fn apply_sentence_cap_and_punct(input: &str) -> String {
    let mut t = SENTENCE_START
        .replace_all(input, |c: &Captures| format!("{}{}{}", &c[1], &c[2], c[3].to_uppercase()))
        .into_owned();
    if let Some(last) = t.chars().last() {
        if last.is_alphanumeric() || last == '\'' || last == '"' {
            let start = SENTENCE_SPLIT.find_iter(&t).filter_map(|m| m.ok()).map(|m| m.end()).last().unwrap_or(0);
            let last_sentence = &t[start..];
            let first = last_sentence.split(' ').next().map(bare).unwrap_or_default();
            t.push(if QUESTION_START.contains(&first.as_str()) { '?' } else { '.' });
        }
    }
    t
}

/// Applies sentence-start capitalization and final sentence punctuation without disturbing URLs/times.
pub fn ensure_sentence_end(input: &str) -> String {
    apply_sentence_cap_and_punct(input)
}

/// Spacing around punctuation, standalone "i", sentence capitals, and a final mark when one is missing.
pub fn finish(input: &str) -> String {
    let mut t = collapse_spaces(input);
    t = replace_all(&NEWLINE_INDENT, &t, "\n");
    t = replace_all(&SPACE_BEFORE_PUNCT, &t, "${1}");
    t = replace_all(&SPACE_AFTER_PUNCT, &t, "${1} ");
    t = replace_all(&LONE_I, &t, "I");
    apply_sentence_cap_and_punct(&t)
}

/// Formats a Unix timestamp (seconds since 1970-01-01T00:00:00Z) as `(YYYY-MM-DD, HH:MM)` in UTC.
pub fn format_utc_date_time(unix_secs: u64) -> (String, String) {
    let days = (unix_secs / 86_400) as i64;
    let secs_of_day = unix_secs % 86_400;
    let hour = secs_of_day / 3_600;
    let minute = (secs_of_day % 3_600) / 60;

    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = y + if m <= 2 { 1 } else { 0 };

    (format!("{year:04}-{m:02}-{d:02}"), format!("{hour:02}:{minute:02}"))
}

/// Expands `{date}`, `{time}`, and optional `{clipboard}` placeholders in a single pass
/// (case-insensitive on the placeholder name). Clipboard contents are never re-scanned.
pub fn expand_snippets(text: &str, date_str: &str, time_str: &str, clipboard: Option<&str>) -> String {
    if !text.contains('{') {
        return text.to_string();
    }
    let bytes = text.as_bytes();
    let mut out = String::with_capacity(text.len());
    let mut i = 0usize;
    let mut last_copied = 0usize;

    while i < bytes.len() {
        if bytes[i] == b'{' {
            let max_end = (i + 12).min(bytes.len());
            let mut close = None;
            let mut j = i + 1;
            while j < max_end {
                if bytes[j] == b'{' {
                    break;
                }
                if bytes[j] == b'}' {
                    close = Some(j);
                    break;
                }
                j += 1;
            }
            if let Some(end) = close {
                let name = &text[i + 1..end];
                let replacement = if name.eq_ignore_ascii_case("date") {
                    Some(date_str)
                } else if name.eq_ignore_ascii_case("time") {
                    Some(time_str)
                } else if name.eq_ignore_ascii_case("clipboard") {
                    clipboard
                } else {
                    None
                };
                if let Some(rep) = replacement {
                    out.push_str(&text[last_copied..i]);
                    out.push_str(rep);
                    i = end + 1;
                    last_copied = i;
                    continue;
                }
            }
        }
        i += 1;
    }
    out.push_str(&text[last_copied..]);
    out
}

/// Deterministic offline per-app formatting profile.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AppProfile {
    #[default]
    Default,
    Code,
    Terminal,
    Chat,
    Formal,
}

fn has_token(tokens: &[&str], candidates: &[&str]) -> bool {
    tokens.iter().any(|t| candidates.contains(t))
}

fn has_substr(norm: &str, candidates: &[&str]) -> bool {
    candidates.iter().any(|c| norm.contains(c))
}

/// Maps a focused app/process name to a deterministic offline formatting profile.
pub fn detect_app_profile(app_name: Option<&str>) -> AppProfile {
    let Some(raw) = app_name else {
        return AppProfile::Default;
    };
    let lower = raw.trim().to_lowercase();
    let norm = lower
        .strip_suffix(".exe")
        .or_else(|| lower.strip_suffix(".app"))
        .unwrap_or(&lower)
        .trim();
    if norm.is_empty() {
        return AppProfile::Default;
    }
    let tokens: Vec<&str> = norm.split(|c: char| !c.is_alphanumeric()).filter(|t| !t.is_empty()).collect();

    if has_substr(
        norm,
        &[
            "terminal",
            "iterm",
            "wezterm",
            "alacritty",
            "ghostty",
            "konsole",
            "powershell",
            "windowsterminal",
        ],
    ) || has_token(&tokens, &["kitty", "warp", "pwsh", "cmd", "wt", "hyper", "tmux"])
    {
        return AppProfile::Terminal;
    }

    if has_substr(
        norm,
        &[
            "vscode",
            "cursor",
            "windsurf",
            "xcode",
            "intellij",
            "pycharm",
            "webstorm",
            "clion",
            "rustrover",
            "goland",
            "android studio",
            "studio64",
            "neovim",
            "sublime",
        ],
    ) || has_token(&tokens, &["code", "zed", "idea", "nvim", "vim", "emacs", "fleet"])
    {
        return AppProfile::Code;
    }

    if has_substr(
        norm,
        &[
            "slack",
            "discord",
            "telegram",
            "whatsapp",
            "imessage",
            "messenger",
            "mattermost",
            "wechat",
        ],
    ) || has_token(&tokens, &["signal", "messages", "teams", "element", "zulip", "line"])
    {
        return AppProfile::Chat;
    }

    if has_substr(
        norm,
        &[
            "outlook",
            "thunderbird",
            "superhuman",
            "gmail",
            "winword",
            "libreoffice",
        ],
    ) || has_token(
        &tokens,
        &["mail", "spark", "word", "pages", "docs", "writer", "notion", "linear", "jira"],
    ) {
        return AppProfile::Formal;
    }

    AppProfile::Default
}

/// Applies deterministic offline formatting rules for `profile` without requiring an LLM.
pub fn apply_app_profile(text: &str, profile: AppProfile) -> String {
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    match profile {
        AppProfile::Default | AppProfile::Code => trimmed.to_string(),
        AppProfile::Terminal => {
            let without_period = if trimmed.ends_with('.') && !trimmed.ends_with("...") {
                trimmed.trim_end_matches('.')
            } else {
                trimmed
            };
            without_period.to_lowercase()
        }
        AppProfile::Chat => {
            let single_sentence = !trimmed.contains('\n')
                && trimmed.matches(['.', '!', '?']).count() <= 1
                && trimmed.ends_with('.')
                && !trimmed.ends_with("...");
            if single_sentence && trimmed.split_whitespace().count() <= 18 {
                trimmed.trim_end_matches('.').to_string()
            } else {
                trimmed.to_string()
            }
        }
        AppProfile::Formal => apply_sentence_cap_and_punct(trimmed),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn clean(s: &str) -> String {
        apply(s, &[], Opts::default())
    }

    #[test]
    fn fillers_and_capitals() {
        assert_eq!(clean("um so i think we should go"), "So I think we should go.");
    }

    // "ER" in capitals is a word. It used to be deleted as the filler "er": "She went to the ER." -> "She went to the."
    #[test]
    fn the_word_er_is_not_the_filler_er() {
        assert_eq!(clean("she went to the ER"), "She went to the ER.");
        assert_eq!(clean("She went to the ER. It was busy."), "She went to the ER. It was busy.");
        assert_eq!(clean("er, I think so"), "I think so.");
        assert_eq!(clean("Er, I think so."), "I think so.");
    }

    #[test]
    fn self_correction_with_time() {
        assert_eq!(clean("let's meet at 3, no, 4 pm"), "Let's meet at 4pm.");
    }

    #[test]
    fn self_correction_names() {
        assert_eq!(clean("send it to John, sorry, I mean Jane"), "Send it to Jane.");
    }

    #[test]
    fn real_no_is_kept() {
        assert_eq!(clean("I said no, thanks"), "I said no, thanks.");
    }

    #[test]
    fn repeats() {
        assert_eq!(remove_repeats("I I think we we should go"), "I think we should go");
        assert_eq!(remove_repeats("we should we should go"), "we should go");
        assert_eq!(remove_repeats("that that is fine"), "that that is fine");
    }

    #[test]
    fn spoken_punctuation_and_questions() {
        assert_eq!(clean("is it ready question mark new line yes"), "Is it ready?\nYes.");
        assert_eq!(clean("what time is it"), "What time is it?");
    }

    #[test]
    fn hallucinations_insert_nothing() {
        assert_eq!(clean("Thank you for watching."), "");
        assert_eq!(clean("[MUSIC]"), "");
    }

    #[test]
    fn dictionary_casing() {
        assert_eq!(apply("ask okonkwo about github", &["Okonkwo".into(), "GitHub".into()], Opts::default()), "Ask Okonkwo about GitHub.");
    }

    fn strict(s: &str) -> String {
        apply(s, &[], Opts { strict: true, ..Opts::default() })
    }

    #[test]
    fn accuracy_mode_removes_hedge_fillers() {
        assert_eq!(
            strict("So, um, I was, like, thinking we could, you know, meet at 3, no, 4pm"),
            "I was thinking we could meet at 4pm."
        );
        assert_eq!(strict("Basically, the build is, honestly, fine"), "The build is fine.");
        assert_eq!(strict("We ship on Friday, you know."), "We ship on Friday.");
        assert_eq!(strict("ah, mm, let's go"), "Let's go.");
        assert_eq!(strict("send the report period"), "Send the report.");
    }

    #[test]
    fn accuracy_mode_keeps_meaningful_words() {
        assert_eq!(strict("I like this one"), "I like this one.");
        assert_eq!(strict("it looks like rain"), "It looks like rain.");
        assert_eq!(strict("it is actually done"), "It is actually done.");
        assert_eq!(strict("the period ends in May"), "The period ends in May.");
        assert_eq!(clean("it was, like, huge"), "It was, like, huge.");
        assert_eq!(strict("it was, like, huge"), "It was huge.");
    }

    #[test]
    fn verbatim_switches() {
        let o = Opts { remove_fillers: false, voice_commands: false, self_corrections: false, strict: false };
        assert_eq!(apply("um new line", &[], o), "Um new line.");
    }

    // 1.7: the same spoken punctuation and "delete last word" cases as Android's TextCleanupTest.kt.
    #[test]
    fn spoken_colon_semicolon_quotes_brackets_ellipsis() {
        assert_eq!(clean("note colon buy milk"), "Note: buy milk.");
        assert_eq!(clean("first semicolon second"), "First; second.");
        assert_eq!(clean("he said open quote hi close quote"), "He said \"hi\".");
        assert_eq!(clean("open quote hello end quote"), "\"Hello\".");
        assert_eq!(clean("call me open bracket maybe close bracket tomorrow"), "Call me (maybe) tomorrow.");
        assert_eq!(clean("wait dot dot dot"), "Wait...");
        assert_eq!(clean("wait ellipsis"), "Wait...");
        assert_eq!(clean("the colonel quotes semicolons"), "The colonel quotes semicolons.");
    }

    #[test]
    fn delete_last_word() {
        assert_eq!(clean("I love cats delete last word dogs"), "I love dogs.");
        assert_eq!(clean("I love big cats delete last word delete last word dogs"), "I love dogs.");
        assert_eq!(clean("see you soon. Scratch the last word."), "See you.");
        assert_eq!(clean("delete last word"), "");
        assert_eq!(clean("delete last word hello"), "Hello.");
        let o = Opts { remove_fillers: false, voice_commands: false, self_corrections: false, strict: false };
        assert_eq!(apply("cats delete last word", &[], o), "Cats delete last word.");
    }

    #[test]
    fn delete_last_word_includes_combining_marks() {
        assert_eq!(clean("আমার delete last word"), "");
        assert_eq!(clean("আমি delete last word"), "");
        assert_eq!(clean("Keep cafe\u{0301} delete last word"), "Keep.");
        assert_eq!(clean("Keep আমার. Scratch the last word."), "Keep.");
        assert_eq!(clean("আমার আমি delete last word delete last word"), "");
    }

    #[test]
    fn delete_last_word_includes_apostrophes() {
        assert_eq!(clean("Keep don't delete last word"), "Keep.");
        assert_eq!(clean("Keep don’t delete last word"), "Keep.");
        assert_eq!(clean("Keep don’t. Scratch the last word."), "Keep.");
        assert_eq!(clean("আমি’ও delete last word"), "");
    }

    #[test]
    fn repeated_delete_commands_at_start_do_not_overlap() {
        assert_eq!(clean("delete last word delete last word hello"), "Hello.");
        assert_eq!(clean("scratch the last word delete last word scratch last word hello"), "Hello.");
        assert_eq!(clean("delete last word delete last word"), "");
    }

    #[test]
    fn dictionary_does_not_split_combining_marks() {
        assert_eq!(apply_dictionary("cafe cafe\u{0301}", &["CAFE".into()]), "CAFE cafe\u{0301}");
        assert_eq!(apply_dictionary("a\u{0301}cat cat", &["CAT".into()]), "a\u{0301}cat CAT");
    }

    #[test]
    fn openers_keep_line_breaks_and_absorb_engine_commas() {
        assert_eq!(clean("first line new line open quote hello close quote"), "First line\n\"Hello\".");
        assert_eq!(clean("He said, open quote, hi, close quote."), "He said, \"hi\".");
        assert_eq!(clean("Call me, open bracket, maybe, close bracket, tomorrow."), "Call me (maybe), tomorrow.");
        assert_eq!(clean("can you remove the last word of the title"), "Can you remove the last word of the title?");
    }

    // 1.7: "bullet point" lists (the same cases as Android's ListFormatTest.kt) and "delete that" said as its own
    // sentence (Android's VoiceCommands).
    #[test]
    fn bullet_points_become_list_items() {
        assert_eq!(bullet_list("Groceries bullet point eggs bullet point milk.").as_deref(), Some("Groceries:\n- Eggs\n- Milk"));
        assert_eq!(bullet_list("Bullet point, eggs. Bullet point, milk.").as_deref(), Some("- Eggs\n- Milk"));
        assert_eq!(
            bullet_list("Here is the plan. Bullet point call Sam next bullet book the room.").as_deref(),
            Some("Here is the plan.\n- Call Sam\n- Book the room")
        );
        assert_eq!(bullet_list("Groceries bullet point eggs bullet point.").as_deref(), Some("Groceries:\n- Eggs"));
        assert_eq!(bullet_list("To do bullet point milk.\n\nThanks.").as_deref(), Some("To do:\n- Milk\n\nThanks."));
    }

    #[test]
    fn bullet_point_in_prose_is_not_a_marker() {
        assert_eq!(bullet_list("Bullet points."), None);
        assert_eq!(bullet_list("Use bullet points here."), None);
        assert_eq!(bullet_list("The second bullet point is wrong."), None);
        assert_eq!(bullet_list("Fix the bullet point on slide two."), None);
        assert_eq!(bullet_list("See you soon."), None);
    }

    #[test]
    fn paragraphs_end_lists_before_later_markers() {
        assert_eq!(
            bullet_list("Bullet point eggs.\n\nThanks.\n\nBullet point milk.").as_deref(),
            Some("- Eggs\n\nThanks.\n\n- Milk")
        );
        assert_eq!(
            bullet_list("Bullet point eggs.\n \t\nThanks.\n\nBullet point milk.").as_deref(),
            Some("- Eggs\n \t\nThanks.\n\n- Milk")
        );
    }

    #[test]
    fn delete_that_removes_the_sentence_before() {
        assert_eq!(clean("Book Friday. Scratch that. Book Saturday."), "Book Saturday.");
        assert_eq!(clean("I am late. Okay, delete that."), "");
        assert_eq!(clean("Delete that."), "");
        assert_eq!(clean("Can you delete that file?"), "Can you delete that file?");
        let o = Opts { voice_commands: false, ..Opts::default() };
        assert_eq!(apply("Book Friday. Scratch that. Book Saturday.", &[], o), "Book Friday. Scratch that. Book Saturday.");
    }

    #[test]
    fn delete_that_keeps_following_text_and_edits_lists_before_formatting() {
        assert_eq!(clean("Book Friday. Delete that. Book Saturday."), "Book Saturday.");
        assert_eq!(
            bullet_list(&clean("Groceries bullet point eggs. Bullet point milk. Delete that. Bullet point bread.")).as_deref(),
            Some("Groceries:\n- Eggs\n- Bread")
        );
        assert_eq!(
            bullet_list(&clean("Groceries bullet point eggs. Bullet point milk. Delete that.")).as_deref(),
            Some("Groceries:\n- Eggs")
        );
    }

    // Review fixes, the same cases as Android's ListFormatTest / VoiceCommandsTest.
    #[test]
    fn bullet_review_fixes() {
        assert_eq!(bullet_list("Groceries bullet point eggs new bullet point milk.").as_deref(), Some("Groceries:\n- Eggs\n- Milk"));
        assert_eq!(bullet_list("Her bullet point was wrong."), None);
        assert_eq!(bullet_list("Which bullet point is it?"), None);
        assert_eq!(bullet_list("The next bullet point is wrong."), None);
        assert_eq!(bullet_list("Groceries bullet point eggs and next bullet milk.").as_deref(), Some("Groceries:\n- Eggs\n- Milk"));
    }

    #[test]
    fn decimals_do_not_end_a_sentence() {
        assert_eq!(clean("It costs 3.50. Delete that."), "");
        assert_eq!(clean("It costs 3.50. Fine."), "It costs 3.50. Fine.");
    }

    #[test]
    fn utc_date_time_formatting() {
        assert_eq!(format_utc_date_time(0), ("1970-01-01".into(), "00:00".into()));
        assert_eq!(format_utc_date_time(1_700_000_000), ("2023-11-14".into(), "22:13".into()));
        assert_eq!(format_utc_date_time(1_709_164_800), ("2024-02-29".into(), "00:00".into()));
    }

    #[test]
    fn shared_snippet_vectors() {
        #[derive(serde::Deserialize)]
        struct VecRow {
            input: String,
            date: String,
            time: String,
            clipboard: Option<String>,
            expected: String,
        }
        let raw = include_str!("../testdata/snippet_vectors.json");
        let rows: Vec<VecRow> = serde_json::from_str(raw).unwrap();
        assert!(rows.len() >= 10);
        for r in rows {
            let got = expand_snippets(&r.input, &r.date, &r.time, r.clipboard.as_deref());
            assert_eq!(got, r.expected, "snippet mismatch for {:?}", r.input);
        }
    }

    #[test]
    fn app_profile_detection_and_formatting() {
        assert_eq!(detect_app_profile(Some("VS Code")), AppProfile::Code);
        assert_eq!(detect_app_profile(Some("Code.exe")), AppProfile::Code);
        assert_eq!(detect_app_profile(Some("iTerm2")), AppProfile::Terminal);
        assert_eq!(detect_app_profile(Some("gnome-terminal")), AppProfile::Terminal);
        assert_eq!(detect_app_profile(Some("Slack")), AppProfile::Chat);
        assert_eq!(detect_app_profile(Some("Linear")), AppProfile::Formal);
        assert_eq!(detect_app_profile(Some("Outlook")), AppProfile::Formal);
        assert_eq!(detect_app_profile(None), AppProfile::Default);

        assert_eq!(apply_app_profile("Run GitHub CI.", AppProfile::Code), "Run GitHub CI.");
        assert_eq!(apply_app_profile("Run GitHub CI.", AppProfile::Terminal), "run github ci");
        assert_eq!(apply_app_profile("Sounds good.", AppProfile::Chat), "Sounds good");
        assert_eq!(apply_app_profile("Are we good?", AppProfile::Chat), "Are we good?");
        assert_eq!(apply_app_profile("hello team", AppProfile::Formal), "Hello team.");
        assert_eq!(apply_app_profile("check https://example.com", AppProfile::Formal), "Check https://example.com.");
    }
}
