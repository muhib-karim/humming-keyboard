export type SpeakerFilter = "all" | "you" | "remote";

export interface MeetingSegmentLike {
  ts_ms: number;
  elapsed_s: number;
  speaker?: string;
  text: string;
}

export interface MeetingLike {
  id: number;
  title: string;
  notes: string;
  segments: readonly MeetingSegmentLike[];
}

export function filterSegmentsBySpeaker<T extends MeetingSegmentLike>(
  segments: readonly T[],
  filter: SpeakerFilter,
): T[] {
  if (filter === "all") return [...segments];
  return segments.filter((seg) => (seg.speaker ?? "").trim().toLowerCase() === filter);
}

export function isGenericMeetingTitle(title: string): boolean {
  const trimmed = title.trim();
  return trimmed === "" || /^Meeting\s*#\d+$/i.test(trimmed);
}

const TITLE_STOPWORDS = new Set([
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
]);

function countUpper(s: string): number {
  let n = 0;
  for (let i = 0; i < s.length; i += 1) {
    const code = s.charCodeAt(i);
    if (code >= 65 && code <= 90) n += 1;
  }
  return n;
}

function preserveOrTitlecase(display: string): string {
  if (countUpper(display) > 0) return display;
  return display.charAt(0).toUpperCase() + display.slice(1);
}

export function suggestMeetingTitle(meeting: MeetingLike): string {
  const stats = new Map<string, { score: number; first: number; display: string }>();
  let seen = 0;

  const ingest = (text: string, weight: number) => {
    for (const raw of text.split(/\s+/)) {
      const tok = raw.replace(/^[^a-zA-Z0-9']+|[^a-zA-Z0-9']+$/g, "").replace(/^-+|-+$/g, "");
      if (!tok) continue;
      const isCode = /^[A-Z0-9]{2}$/.test(tok);
      if (tok.length < 3 && !isCode) continue;
      if (/^\d+$/.test(tok)) continue;
      const key = tok.toLowerCase();
      if (TITLE_STOPWORDS.has(key)) continue;
      const order = seen++;
      const existing = stats.get(key);
      if (!existing) {
        stats.set(key, { score: weight, first: order, display: tok });
      } else {
        existing.score += weight;
        if (countUpper(tok) > countUpper(existing.display)) existing.display = tok;
      }
    }
  };

  ingest(meeting.notes || "", 2);
  for (const seg of meeting.segments) ingest(seg.text || "", 1);

  if (!stats.size) {
    const fallback = (meeting.title || "").trim();
    return fallback || `Meeting #${Math.max(1, meeting.id || 1)}`;
  }

  const ranked = Array.from(stats.entries()).sort((a, b) => {
    if (b[1].score !== a[1].score) return b[1].score - a[1].score;
    if (a[1].first !== b[1].first) return a[1].first - b[1].first;
    return a[0].localeCompare(b[0]);
  });

  const parts: string[] = [];
  let len = 0;
  for (const [, meta] of ranked.slice(0, 4)) {
    const word = preserveOrTitlecase(meta.display);
    const nextLen = len + (parts.length ? 1 : 0) + word.length;
    if (parts.length && nextLen > 48) break;
    len = nextLen;
    parts.push(word);
  }
  return parts.join(" ");
}

const ACTION_CUES = [
  "action item", "todo", "to-do", "follow up", "follow-up", "will send", "i'll send",
  "i will", "we should", "we need to", "need to ", "let's ", "make sure", "deadline",
  "by monday", "by tuesday", "by wednesday", "by thursday", "by friday", "next week",
  "assign", "owner",
];

const DECISION_CUES = [
  "decided", "decision", "agreed", "agree to", "approved", "let's go with",
  "we'll go with", "we will go with", "settled on", "confirmed", "finalized",
  "ship it", "go ahead with",
];

const QUESTION_CUES = ["open question", "tbd", "not sure", "unclear", "blocked on", "blocker"];

function fmtTimestamp(elapsedS: number): string {
  const s = Math.max(0, Math.floor(elapsedS));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  const pad = (n: number) => String(n).padStart(2, "0");
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(rem)}` : `${pad(m)}:${pad(rem)}`;
}

function fmtSegTag(seg: MeetingSegmentLike): string {
  const ts = fmtTimestamp(seg.elapsed_s);
  const spk = (seg.speaker ?? "").trim();
  return spk ? `${ts} · ${spk}` : ts;
}

function splitSentencesKeepPunct(text: string): string[] {
  const out: string[] = [];
  const re = /[^.!?\n]+[.!?]?/g;
  let match: RegExpExecArray | null;
  while ((match = re.exec(text)) !== null) {
    const s = match[0].trim();
    if (s) out.push(s);
  }
  return out;
}

export function catchupDigestFallback(meeting: MeetingLike, windowMinutes = 10): string {
  const title = (meeting.title || "").trim() || "Untitled Meeting";
  const lines: string[] = [`# Catch-up — ${title}`, ""];

  if (!meeting.segments.length) {
    if ((meeting.notes || "").trim()) {
      lines.push("## Your Notes", "", meeting.notes.trim(), "");
    }
    lines.push("_(No transcript segments recorded yet.)_");
    return lines.join("\n");
  }

  let windowed: MeetingSegmentLike[];
  if (windowMinutes <= 0) {
    windowed = [...meeting.segments];
  } else {
    const windowSecs = windowMinutes * 60;
    const maxElapsed = meeting.segments.reduce((m, s) => Math.max(m, s.elapsed_s), 0);
    if (maxElapsed > 0) {
      const cutoff = Math.max(0, maxElapsed - windowSecs);
      windowed = meeting.segments.filter((s) => s.elapsed_s >= cutoff);
    } else {
      const maxTs = meeting.segments.reduce((m, s) => Math.max(m, s.ts_ms), 0);
      if (maxTs > 0) {
        const cutoffMs = Math.max(0, maxTs - windowSecs * 1000);
        windowed = meeting.segments.filter((s) => s.ts_ms >= cutoffMs);
      } else {
        windowed = [...meeting.segments];
      }
    }
  }

  lines.push(
    windowMinutes <= 0
      ? `_Window: Full meeting (${windowed.length} segments)_`
      : `_Window: Last ${windowMinutes}m (${windowed.length} of ${meeting.segments.length} segments)_`,
    "",
  );

  let youSegs = 0; let youWords = 0;
  let remoteSegs = 0; let remoteWords = 0;
  let otherSegs = 0; let otherWords = 0;
  for (const seg of windowed) {
    const wc = (seg.text || "").trim().split(/\s+/).filter(Boolean).length;
    const spk = (seg.speaker ?? "").trim().toLowerCase();
    if (spk === "you") { youSegs += 1; youWords += wc; }
    else if (spk === "remote") { remoteSegs += 1; remoteWords += wc; }
    else { otherSegs += 1; otherWords += wc; }
  }

  lines.push(
    "## Speaker Breakdown",
    "",
    `- **[You]**: ${youSegs} segments · ${youWords} words`,
    `- **[Remote]**: ${remoteSegs} segments · ${remoteWords} words`,
  );
  if (otherSegs > 0) {
    lines.push(`- **[Unlabeled]**: ${otherSegs} segments · ${otherWords} words`);
  }
  lines.push("");

  const decisions: string[] = [];
  const questions: string[] = [];
  const actions: string[] = [];

  for (const seg of windowed) {
    const tag = fmtSegTag(seg);
    for (const raw of (seg.text || "").split(/[.!?\n]+/)) {
      const s = raw.trim();
      if (s.split(/\s+/).length < 3) continue;
      const lower = s.toLowerCase();
      if (DECISION_CUES.some((c) => lower.includes(c))) decisions.push(`- [${tag}] ${s}`);
      if (ACTION_CUES.some((c) => lower.includes(c))) actions.push(`- [${tag}] ${s}`);
    }
    for (const s of splitSentencesKeepPunct(seg.text || "")) {
      if (s.split(/\s+/).length < 3) continue;
      const lower = s.toLowerCase();
      if (s.endsWith("?") || QUESTION_CUES.some((c) => lower.includes(c))) {
        questions.push(`- [${tag}] ${s}`);
      }
    }
  }

  lines.push("## Key Decisions", "");
  lines.push(...(decisions.length ? decisions : ["- _(No explicit decisions detected in this window.)_"]), "");

  lines.push("## Open Questions", "");
  lines.push(...(questions.length ? questions : ["- _(No open questions detected in this window.)_"]), "");

  lines.push("## Action Items", "");
  lines.push(...(actions.length ? actions : ["- _(No explicit action cues detected in this window.)_"]), "");

  lines.push("## Recent Highlights", "");
  for (const seg of windowed.slice(-6)) {
    lines.push(`- **[${fmtSegTag(seg)}]** ${seg.text.trim()}`);
  }

  if ((meeting.notes || "").trim()) {
    lines.push("", "## Your Notes", "", meeting.notes.trim());
  }

  return lines.join("\n");
}
