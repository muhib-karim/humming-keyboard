//! Offline botless meeting notepad: captures continuous audio chunks (mic or system loopback device), transcribes
//! them locally with the loaded Parakeet engine, pairs timestamped segments with the user's own Markdown notes, and
//! synthesizes structured digests via local Ollama, optional BYOK LLM, or a deterministic 100%-offline fallback.

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(default)]
pub struct MeetingSegment {
    pub ts_ms: u64,
    pub elapsed_s: u64,
    pub speaker: String,
    pub text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(default)]
pub struct Meeting {
    pub id: u64,
    pub title: String,
    pub started_ms: u64,
    pub ended_ms: Option<u64>,
    pub notes: String,
    pub summary: String,
    pub template: String,
    pub segments: Vec<MeetingSegment>,
}

impl Default for Meeting {
    fn default() -> Self {
        Self {
            id: 0,
            title: String::new(),
            started_ms: 0,
            ended_ms: None,
            notes: String::new(),
            summary: String::new(),
            template: "summary".into(),
            segments: Vec::new(),
        }
    }
}

pub struct MeetingStore {
    path: PathBuf,
    pub items: Vec<Meeting>,
}

impl MeetingStore {
    pub fn load(path: PathBuf) -> Self {
        let items = std::fs::read_to_string(&path)
            .ok()
            .and_then(|s| serde_json::from_str::<Vec<Meeting>>(&s).ok())
            .unwrap_or_default();
        Self { path, items }
    }

    pub fn path(&self) -> &Path {
        &self.path
    }

    fn save(&self) {
        if let Some(dir) = self.path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        let tmp = self.path.with_extension("json.tmp");
        if let Ok(body) = serde_json::to_string_pretty(&self.items) {
            if std::fs::write(&tmp, body).is_ok() {
                let _ = std::fs::rename(&tmp, &self.path);
            }
        }
    }

    pub fn create(&mut self, title: String, started_ms: u64) -> Meeting {
        let id = self.items.iter().map(|m| m.id).max().unwrap_or(0) + 1;
        let title = if title.trim().is_empty() { format!("Meeting #{id}") } else { title.trim().to_string() };
        let m = Meeting { id, title, started_ms, ..Meeting::default() };
        self.items.insert(0, m.clone());
        self.save();
        m
    }

    pub fn get(&self, id: u64) -> Option<Meeting> {
        self.items.iter().find(|m| m.id == id).cloned()
    }

    pub fn append_segment(&mut self, id: u64, seg: MeetingSegment) -> Option<Meeting> {
        let m = self.items.iter_mut().find(|m| m.id == id)?;
        m.segments.push(seg);
        let out = m.clone();
        self.save();
        Some(out)
    }

    pub fn update_notes(&mut self, id: u64, title: Option<String>, notes: String) -> Option<Meeting> {
        let m = self.items.iter_mut().find(|m| m.id == id)?;
        if let Some(t) = title {
            if !t.trim().is_empty() {
                m.title = t.trim().to_string();
            }
        }
        m.notes = notes;
        let out = m.clone();
        self.save();
        Some(out)
    }

    pub fn set_summary(&mut self, id: u64, template: String, summary: String) -> Option<Meeting> {
        let m = self.items.iter_mut().find(|m| m.id == id)?;
        m.template = template;
        m.summary = summary;
        let out = m.clone();
        self.save();
        Some(out)
    }

    pub fn finish(&mut self, id: u64, ended_ms: u64) -> Option<Meeting> {
        let m = self.items.iter_mut().find(|m| m.id == id)?;
        m.ended_ms = Some(ended_ms);
        let out = m.clone();
        self.save();
        Some(out)
    }

    pub fn delete(&mut self, id: u64) {
        self.items.retain(|m| m.id != id);
        self.save();
    }

    /// Cross-meeting search: ranks matching notes and transcript segments across all saved meetings by keyword hits.
    pub fn search_context(&self, query: &str, max_hits: usize) -> Vec<String> {
        let terms: Vec<String> = query
            .to_lowercase()
            .split(|c: char| !c.is_alphanumeric())
            .filter(|w| w.len() >= 2)
            .map(|w| w.to_string())
            .collect();
        if terms.is_empty() {
            return Vec::new();
        }
        let mut scored: Vec<(usize, String)> = Vec::new();
        for m in &self.items {
            for line in m.notes.lines().map(|l| l.trim()).filter(|l| !l.is_empty()) {
                let low = line.to_lowercase();
                let score = terms.iter().filter(|t| low.contains(t.as_str())).count();
                if score > 0 {
                    scored.push((score + 1, format!("[{} · Note] {}", m.title, line)));
                }
            }
            for seg in &m.segments {
                let low = seg.text.to_lowercase();
                let score = terms.iter().filter(|t| low.contains(t.as_str())).count();
                if score > 0 {
                    scored.push((score, format!("[{} · {}] {}", m.title, format_seg_tag(seg), seg.text.trim())));
                }
            }
        }
        scored.sort_by(|a, b| b.0.cmp(&a.0));
        scored.into_iter().take(max_hits).map(|(_, s)| s).collect()
    }
}

pub fn format_timestamp(elapsed_s: u64) -> String {
    let h = elapsed_s / 3600;
    let m = (elapsed_s % 3600) / 60;
    let s = elapsed_s % 60;
    if h > 0 {
        format!("{h:02}:{m:02}:{s:02}")
    } else {
        format!("{m:02}:{s:02}")
    }
}

pub fn format_seg_tag(seg: &MeetingSegment) -> String {
    let ts = format_timestamp(seg.elapsed_s);
    let spk = seg.speaker.trim();
    if spk.is_empty() {
        ts
    } else {
        format!("{ts} · {spk}")
    }
}

pub fn transcript_text(meeting: &Meeting) -> String {
    meeting
        .segments
        .iter()
        .map(|s| format!("[{}] {}", format_seg_tag(s), s.text.trim()))
        .collect::<Vec<_>>()
        .join("\n")
}

/// Action-item cue phrases for deterministic 100%-offline meeting digests when no LLM is configured.
const ACTION_CUES: &[&str] = &[
    "action item",
    "todo",
    "to-do",
    "follow up",
    "follow-up",
    "will send",
    "i'll send",
    "i will",
    "we should",
    "we need to",
    "need to ",
    "let's ",
    "make sure",
    "deadline",
    "by monday",
    "by tuesday",
    "by wednesday",
    "by thursday",
    "by friday",
    "next week",
    "assign",
    "owner",
];

const DECISION_CUES: &[&str] = &[
    "decided",
    "decision",
    "agreed",
    "agree to",
    "approved",
    "let's go with",
    "we'll go with",
    "we will go with",
    "settled on",
    "confirmed",
    "finalized",
    "ship it",
    "go ahead with",
];

const QUESTION_CUES: &[&str] = &[
    "open question",
    "tbd",
    "not sure",
    "unclear",
    "blocked on",
    "blocker",
];

const TITLE_STOPWORDS: &[&str] = &[
    "the", "and", "for", "that", "this", "with", "from", "have", "has", "had",
    "was", "were", "are", "is", "be", "been", "being", "will", "would", "could",
    "should", "can", "may", "might", "must", "shall", "not", "but", "yet", "nor",
    "or", "if", "then", "else", "when", "where", "while", "what", "which", "who",
    "whom", "whose", "why", "how", "all", "any", "both", "each", "few", "more",
    "most", "other", "some", "such", "than", "too", "very", "just", "only", "also",
    "even", "still", "into", "onto", "upon", "over", "under", "about", "after",
    "before", "between", "during", "through", "above", "below", "near", "here",
    "there", "now", "well", "yeah", "yes", "no", "okay", "ok", "um", "uh", "like",
    "actually", "basically", "really", "literally", "kind", "sort", "thing",
    "things", "stuff", "going", "gonna", "wanna", "need", "needs", "needed",
    "want", "wanted", "make", "made", "take", "took", "give", "gave", "get", "got",
    "see", "saw", "know", "knew", "think", "thought", "look", "looked", "let",
    "lets", "let's", "say", "said", "tell", "told", "ask", "asked", "you", "your",
    "yours", "we", "our", "ours", "they", "their", "theirs", "he", "him", "his",
    "she", "her", "hers", "it", "its", "meeting", "notes", "note", "segment",
    "segments", "remote", "today", "tomorrow", "yesterday", "week", "month",
    "day", "time",
];

fn split_sentences_keep_punct(text: &str) -> Vec<&str> {
    let mut out = Vec::new();
    let mut start = 0usize;
    for (idx, ch) in text.char_indices() {
        if matches!(ch, '.' | '!' | '?' | '\n') {
            let end = if ch == '\n' { idx } else { idx + ch.len_utf8() };
            let slice = text[start..end].trim();
            if !slice.is_empty() {
                out.push(slice);
            }
            start = idx + ch.len_utf8();
        }
    }
    let tail = text[start..].trim();
    if !tail.is_empty() {
        out.push(tail);
    }
    out
}

fn extract_actions_from(segments: &[&MeetingSegment]) -> Vec<String> {
    let mut out = Vec::new();
    for seg in segments {
        for raw in seg.text.split(['.', '!', '?', '\n']) {
            let s = raw.trim();
            if s.split_whitespace().count() < 3 {
                continue;
            }
            let lower = s.to_lowercase();
            if ACTION_CUES.iter().any(|c| lower.contains(c)) {
                out.push(format!("- [{}] {}", format_seg_tag(seg), s));
            }
        }
    }
    out
}

fn extract_actions(meeting: &Meeting) -> Vec<String> {
    let refs: Vec<&MeetingSegment> = meeting.segments.iter().collect();
    extract_actions_from(&refs)
}

fn extract_decisions_from(segments: &[&MeetingSegment]) -> Vec<String> {
    let mut out = Vec::new();
    for seg in segments {
        for raw in seg.text.split(['.', '!', '?', '\n']) {
            let s = raw.trim();
            if s.split_whitespace().count() < 3 {
                continue;
            }
            let lower = s.to_lowercase();
            if DECISION_CUES.iter().any(|c| lower.contains(c)) {
                out.push(format!("- [{}] {}", format_seg_tag(seg), s));
            }
        }
    }
    out
}

fn extract_questions_from(segments: &[&MeetingSegment]) -> Vec<String> {
    let mut out = Vec::new();
    for seg in segments {
        for s in split_sentences_keep_punct(&seg.text) {
            if s.split_whitespace().count() < 3 {
                continue;
            }
            let lower = s.to_lowercase();
            if s.ends_with('?') || QUESTION_CUES.iter().any(|c| lower.contains(c)) {
                out.push(format!("- [{}] {}", format_seg_tag(seg), s));
            }
        }
    }
    out
}

/// Deterministic offline catch-up digest over the most recent `window_minutes`
/// (or all segments if `window_minutes == 0`), highlighting key decisions, open
/// questions, action items, and `[You]` / `[Remote]` speaker breakdown.
pub fn catchup_digest(meeting: &Meeting, window_minutes: u64) -> String {
    let title = if meeting.title.trim().is_empty() {
        "Untitled Meeting"
    } else {
        meeting.title.trim()
    };
    let mut md = format!("# Catch-up — {title}\n\n");
    if meeting.segments.is_empty() {
        if !meeting.notes.trim().is_empty() {
            md.push_str("## Your Notes\n\n");
            md.push_str(meeting.notes.trim());
            md.push_str("\n\n");
        }
        md.push_str("_(No transcript segments recorded yet.)_\n");
        return md;
    }

    let windowed: Vec<&MeetingSegment> = if window_minutes == 0 {
        meeting.segments.iter().collect()
    } else {
        let window_secs = window_minutes.saturating_mul(60);
        let max_elapsed = meeting.segments.iter().map(|s| s.elapsed_s).max().unwrap_or(0);
        if max_elapsed > 0 {
            let cutoff = max_elapsed.saturating_sub(window_secs);
            meeting.segments.iter().filter(|s| s.elapsed_s >= cutoff).collect()
        } else {
            let max_ts = meeting.segments.iter().map(|s| s.ts_ms).max().unwrap_or(0);
            if max_ts > 0 {
                let cutoff_ms = max_ts.saturating_sub(window_secs.saturating_mul(1000));
                meeting.segments.iter().filter(|s| s.ts_ms >= cutoff_ms).collect()
            } else {
                meeting.segments.iter().collect()
            }
        }
    };

    if window_minutes == 0 {
        md.push_str(&format!("_Window: Full meeting ({} segments)_\n\n", windowed.len()));
    } else {
        md.push_str(&format!(
            "_Window: Last {window_minutes}m ({} of {} segments)_\n\n",
            windowed.len(),
            meeting.segments.len()
        ));
    }

    let mut you_segs = 0usize;
    let mut you_words = 0usize;
    let mut remote_segs = 0usize;
    let mut remote_words = 0usize;
    let mut other_segs = 0usize;
    let mut other_words = 0usize;
    for seg in &windowed {
        let wc = seg.text.split_whitespace().count();
        let spk = seg.speaker.trim();
        if spk.eq_ignore_ascii_case("you") {
            you_segs += 1;
            you_words += wc;
        } else if spk.eq_ignore_ascii_case("remote") {
            remote_segs += 1;
            remote_words += wc;
        } else {
            other_segs += 1;
            other_words += wc;
        }
    }

    md.push_str("## Speaker Breakdown\n\n");
    md.push_str(&format!("- **[You]**: {you_segs} segments · {you_words} words\n"));
    md.push_str(&format!("- **[Remote]**: {remote_segs} segments · {remote_words} words\n"));
    if other_segs > 0 {
        md.push_str(&format!("- **[Unlabeled]**: {other_segs} segments · {other_words} words\n"));
    }
    md.push('\n');

    let decisions = extract_decisions_from(&windowed);
    md.push_str("## Key Decisions\n\n");
    if decisions.is_empty() {
        md.push_str("- _(No explicit decisions detected in this window.)_\n\n");
    } else {
        for d in decisions {
            md.push_str(&d);
            md.push('\n');
        }
        md.push('\n');
    }

    let questions = extract_questions_from(&windowed);
    md.push_str("## Open Questions\n\n");
    if questions.is_empty() {
        md.push_str("- _(No open questions detected in this window.)_\n\n");
    } else {
        for q in questions {
            md.push_str(&q);
            md.push('\n');
        }
        md.push('\n');
    }

    let actions = extract_actions_from(&windowed);
    md.push_str("## Action Items\n\n");
    if actions.is_empty() {
        md.push_str("- _(No explicit action cues detected in this window.)_\n\n");
    } else {
        for a in actions {
            md.push_str(&a);
            md.push('\n');
        }
        md.push('\n');
    }

    md.push_str("## Recent Highlights\n\n");
    let skip = windowed.len().saturating_sub(6);
    for seg in &windowed[skip..] {
        md.push_str(&format!("- **[{}]** {}\n", format_seg_tag(seg), seg.text.trim()));
    }

    if !meeting.notes.trim().is_empty() {
        md.push_str("\n## Your Notes\n\n");
        md.push_str(meeting.notes.trim());
        md.push('\n');
    }
    md
}

fn preserve_or_titlecase(display: &str) -> String {
    let has_upper = display.chars().any(|c| c.is_ascii_uppercase());
    if has_upper {
        return display.to_string();
    }
    let mut chars = display.chars();
    match chars.next() {
        Some(first) => format!("{}{}", first.to_uppercase(), chars.as_str()),
        None => String::new(),
    }
}

/// Extracts a concise short title from the top non-stopword terms/topics in
/// manual notes and transcript segments.
pub fn suggest_title(meeting: &Meeting) -> String {
    // (score, first_seen, preferred_display)
    let mut stats: HashMap<String, (usize, usize, String)> = HashMap::new();
    let mut seen_order = 0usize;

    let mut ingest = |text: &str, weight: usize| {
        for raw in text.split_whitespace() {
            let tok = raw.trim_matches(|c: char| !c.is_alphanumeric() && c != '-' && c != '\'');
            let tok = tok.trim_matches('-');
            if tok.is_empty() {
                continue;
            }
            let len = tok.chars().count();
            let is_code = len == 2
                && tok.chars().all(|c| c.is_ascii_alphanumeric())
                && tok.chars().all(|c| c.is_ascii_uppercase() || c.is_ascii_digit());
            if len < 3 && !is_code {
                continue;
            }
            if tok.chars().all(|c| c.is_ascii_digit()) {
                continue;
            }
            let key = tok.to_lowercase();
            if TITLE_STOPWORDS.contains(&key.as_str()) {
                continue;
            }
            let order = seen_order;
            seen_order += 1;
            let entry = stats.entry(key).or_insert_with(|| (0, order, tok.to_string()));
            entry.0 += weight;
            let tok_upper = tok.chars().filter(|c| c.is_ascii_uppercase()).count();
            let cur_upper = entry.2.chars().filter(|c| c.is_ascii_uppercase()).count();
            if tok_upper > cur_upper {
                entry.2 = tok.to_string();
            }
        }
    };

    ingest(&meeting.notes, 2);
    for seg in &meeting.segments {
        ingest(&seg.text, 1);
    }

    if stats.is_empty() {
        let existing = meeting.title.trim();
        return if existing.is_empty() {
            format!("Meeting #{}", meeting.id.max(1))
        } else {
            existing.to_string()
        };
    }

    let mut ranked: Vec<(String, usize, usize, String)> = stats
        .into_iter()
        .map(|(k, (score, first, display))| (k, score, first, display))
        .collect();
    ranked.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.2.cmp(&b.2)).then_with(|| a.0.cmp(&b.0)));

    let mut parts: Vec<String> = Vec::new();
    let mut total_len = 0usize;
    for (_, _, _, display) in ranked.into_iter().take(4) {
        let word = preserve_or_titlecase(&display);
        let next_len = total_len + if parts.is_empty() { 0 } else { 1 } + word.len();
        if !parts.is_empty() && next_len > 48 {
            break;
        }
        total_len = next_len;
        parts.push(word);
    }
    parts.join(" ")
}

/// Deterministic offline synthesis (zero network, zero LLM required).
pub fn offline_digest(meeting: &Meeting, template: &str) -> String {
    let mut md = String::new();
    md.push_str(&format!("# {}\n\n", meeting.title));
    if !meeting.notes.trim().is_empty() {
        md.push_str("## Your Notes\n\n");
        md.push_str(meeting.notes.trim());
        md.push_str("\n\n");
    }
    let actions = extract_actions(meeting);
    if !actions.is_empty() || template == "actions" {
        md.push_str("## Action Items\n\n");
        if actions.is_empty() {
            md.push_str("- _(No explicit action cues detected in transcript.)_\n\n");
        } else {
            for a in actions {
                md.push_str(&a);
                md.push('\n');
            }
            md.push('\n');
        }
    }
    md.push_str("## Key Moments\n\n");
    if meeting.segments.is_empty() {
        md.push_str("_(No transcript segments recorded yet.)_\n");
    } else {
        for seg in &meeting.segments {
            md.push_str(&format!("- **[{}]** {}\n", format_seg_tag(seg), seg.text.trim()));
        }
    }
    md
}

pub fn synthesis_prompt(template: &str) -> &'static str {
    match template {
        "actions" => "You synthesize meeting notes and transcripts into a crisp Markdown list of Action Items (with owner and deadline if stated), Open Questions, and Decisions. Prioritize items the user noted themselves. Reply with Markdown only.",
        "decisions" => "You synthesize meeting notes and transcripts into Technical Decisions, Trade-offs Discussed, Risks, and Next Steps in Markdown. Ground every point in the user's notes and transcript; do not invent facts. Reply with Markdown only.",
        "followup" => "You synthesize meeting notes and transcripts into a concise 1-on-1 Follow-up: Highlights, Coaching/Feedback, Blockers, and Commitments in Markdown. Reply with Markdown only.",
        _ => "You synthesize a user's rough meeting notes together with the full transcript into clean, structured Markdown: Executive Summary, Key Discussion Points, Decisions, and Action Items. Treat the user's manual notes as the highest-priority signal and flesh them out with accurate details from the transcript without inventing facts. Reply with Markdown only.",
    }
}

pub fn to_markdown(meeting: &Meeting) -> String {
    let mut out = String::new();
    if !meeting.summary.trim().is_empty() {
        out.push_str(meeting.summary.trim());
        out.push_str("\n\n---\n\n");
    } else {
        out.push_str(&format!("# {}\n\n", meeting.title));
        if !meeting.notes.trim().is_empty() {
            out.push_str("## Notes\n\n");
            out.push_str(meeting.notes.trim());
            out.push_str("\n\n");
        }
    }
    out.push_str("## Transcript\n\n");
    let tx = transcript_text(meeting);
    if tx.is_empty() {
        out.push_str("_(Empty transcript)_\n");
    } else {
        out.push_str(&tx);
        out.push('\n');
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn timestamp_formatting() {
        assert_eq!(format_timestamp(0), "00:00");
        assert_eq!(format_timestamp(65), "01:05");
        assert_eq!(format_timestamp(3661), "01:01:01");
    }

    #[test]
    fn store_persists_segments_notes_and_summary() {
        let dir = std::env::temp_dir().join(format!("humming-meetings-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let path = dir.join("meetings.json");
        let mut store = MeetingStore::load(path.clone());
        let m = store.create("Sprint Review".into(), 1_700_000_000_000);
        store.append_segment(
            m.id,
            MeetingSegment {
                ts_ms: 1_700_000_015_000,
                elapsed_s: 15,
                speaker: "Remote".into(),
                text: "We need to ship the Android fix by Friday.".into(),
            },
        );
        store.update_notes(m.id, None, "- check CI gate\n- verify banner".into());
        let digest = offline_digest(&store.get(m.id).unwrap(), "summary");
        assert!(digest.contains("## Your Notes"));
        assert!(digest.contains("check CI gate"));
        assert!(digest.contains("## Action Items"));
        assert!(digest.contains("[00:15 · Remote] We need to ship the Android fix by Friday"));
        store.set_summary(m.id, "summary".into(), digest);

        let reloaded = MeetingStore::load(path);
        assert_eq!(reloaded.items.len(), 1);
        assert_eq!(reloaded.items[0].title, "Sprint Review");
        assert_eq!(reloaded.items[0].segments.len(), 1);
        assert_eq!(reloaded.items[0].segments[0].speaker, "Remote");
        let md = to_markdown(&reloaded.items[0]);
        assert!(md.contains("## Transcript"));
        assert!(md.contains("[00:15 · Remote]"));
        let hits = reloaded.search_context("Android Friday fix", 5);
        assert!(!hits.is_empty());
        assert!(hits[0].contains("Sprint Review"));
        assert_eq!(
            format_seg_tag(&MeetingSegment { ts_ms: 0, elapsed_s: 5, speaker: String::new(), text: String::new() }),
            "00:05"
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn catchup_digest_windows_and_breaks_down_speakers() {
        let meeting = Meeting {
            id: 4,
            title: "Android Release Sync".into(),
            started_ms: 1_700_000_000_000,
            ended_ms: None,
            notes: "- Confirm release cut".into(),
            summary: String::new(),
            template: "summary".into(),
            segments: vec![
                MeetingSegment {
                    ts_ms: 1_700_000_000_000,
                    elapsed_s: 10,
                    speaker: "You".into(),
                    text: "Earlier warm up discussion before the window.".into(),
                },
                MeetingSegment {
                    ts_ms: 1_700_000_400_000,
                    elapsed_s: 400,
                    speaker: "You".into(),
                    text: "We decided to freeze the Android branch tonight. Is CI green yet?".into(),
                },
                MeetingSegment {
                    ts_ms: 1_700_000_900_000,
                    elapsed_s: 900,
                    speaker: "Remote".into(),
                    text: "I will send the signed APK by Friday.".into(),
                },
            ],
        };

        let digest = catchup_digest(&meeting, 10);
        assert!(digest.contains("# Catch-up — Android Release Sync"));
        assert!(digest.contains("Last 10m (2 of 3 segments)"));
        assert!(!digest.contains("Earlier warm up discussion"));
        assert!(digest.contains("- **[You]**: 1 segments · 12 words"));
        assert!(digest.contains("- **[Remote]**: 1 segments · 8 words"));
        assert!(digest.contains("## Key Decisions"));
        assert!(digest.contains("We decided to freeze the Android branch tonight"));
        assert!(digest.contains("## Open Questions"));
        assert!(digest.contains("Is CI green yet?"));
        assert!(digest.contains("## Action Items"));
        assert!(digest.contains("I will send the signed APK by Friday"));
        assert!(digest.contains("## Your Notes"));

        let full = catchup_digest(&meeting, 0);
        assert!(full.contains("Full meeting (3 segments)"));
        assert!(full.contains("Earlier warm up discussion"));

        let empty = Meeting { id: 9, title: "Meeting #9".into(), ..Meeting::default() };
        assert!(catchup_digest(&empty, 10).contains("No transcript segments recorded yet."));
    }

    #[test]
    fn suggest_title_extracts_top_topics_and_falls_back() {
        let meeting = Meeting {
            id: 2,
            title: "Meeting #2".into(),
            notes: "Q4 Android latency targets".into(),
            segments: vec![
                MeetingSegment {
                    ts_ms: 1,
                    elapsed_s: 5,
                    speaker: "You".into(),
                    text: "Let's review the Android latency benchmark and Q4 release.".into(),
                },
                MeetingSegment {
                    ts_ms: 2,
                    elapsed_s: 15,
                    speaker: "Remote".into(),
                    text: "Latency on Android looks great for Q4.".into(),
                },
            ],
            ..Meeting::default()
        };
        let suggested = suggest_title(&meeting);
        assert!(suggested.contains("Q4"), "{suggested}");
        assert!(suggested.contains("Android"), "{suggested}");
        assert!(suggested.contains("Latency"), "{suggested}");

        let empty = Meeting { id: 7, title: "Meeting #7".into(), ..Meeting::default() };
        assert_eq!(suggest_title(&empty), "Meeting #7");
    }
}
