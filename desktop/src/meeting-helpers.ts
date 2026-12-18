export type SpeakerFilter = "all" | "you" | "remote";
export interface MeetingSegmentLike { ts_ms: number; elapsed_s: number; speaker?: string; text: string; }
export interface MeetingLike { id: number; title: string; notes: string; segments: readonly MeetingSegmentLike[]; }

export function filterSegmentsBySpeaker<T extends MeetingSegmentLike>(segments: readonly T[], filter: SpeakerFilter): T[] {
  return filter === "all" ? [...segments] : segments.filter((s) => (s.speaker ?? "").trim().toLowerCase() === filter);
}

export function isGenericMeetingTitle(title: string): boolean {
  const t = title.trim();
  return t === "" || /^Meeting\s*#\d+$/i.test(t);
}

const TITLE_STOPWORDS = new Set(
  ("the and for that this with from have has had was were are is be been being will would could should can may might must shall not but yet nor "
   + "or if then else when where while what which who whom whose why how all any both each few more most other some such than too very just only also "
   + "even still into onto upon over under about after before between during through above below near here there now well yeah yes no okay ok um uh like "
   + "actually basically really literally kind sort thing things stuff going gonna wanna need needs needed want wanted make made take took give gave get got "
   + "see saw know knew think thought look looked let lets let's say said tell told ask asked you your yours we our ours they their theirs he him his "
   + "she her hers it its meeting notes note segment segments remote today tomorrow yesterday week month day time").split(" "),
);
const ACTION_CUES = "action item|todo|to-do|follow up|follow-up|will send|i'll send|i will|we should|we need to|need to |let's |make sure|deadline|by monday|by tuesday|by wednesday|by thursday|by friday|next week|assign|owner".split("|");
const DECISION_CUES = "decided|decision|agreed|agree to|approved|let's go with|we'll go with|we will go with|settled on|confirmed|finalized|ship it|go ahead with".split("|");
const QUESTION_CUES = "open question|tbd|not sure|unclear|blocked on|blocker".split("|");

const countUpper = (s: string) => (s.match(/[A-Z]/g) ?? []).length;
const fmtTs = (sec: number) => {
  const s = Math.max(0, Math.floor(sec)), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), p = (n: number) => String(n).padStart(2, "0");
  return h > 0 ? `${p(h)}:${p(m)}:${p(s % 60)}` : `${p(m)}:${p(s % 60)}`;
};
const segTag = (seg: MeetingSegmentLike) => `${fmtTs(seg.elapsed_s)}${seg.speaker?.trim() ? ` · ${seg.speaker.trim()}` : ""}`;

export function suggestMeetingTitle(meeting: MeetingLike): string {
  const stats = new Map<string, { score: number; first: number; display: string }>();
  let seen = 0;
  const ingest = (text: string, weight: number) => {
    for (const raw of text.split(/\s+/)) {
      const tok = raw.replace(/^[^a-zA-Z0-9']+|[^a-zA-Z0-9']+$/g, "").replace(/^-+|-+$/g, "");
      if (!tok || (tok.length < 3 && !/^[A-Z0-9]{2}$/.test(tok)) || /^\d+$/.test(tok)) continue;
      const key = tok.toLowerCase();
      if (TITLE_STOPWORDS.has(key)) continue;
      const cur = stats.get(key);
      if (!cur) stats.set(key, { score: weight, first: seen++, display: tok });
      else { cur.score += weight; if (countUpper(tok) > countUpper(cur.display)) cur.display = tok; seen += 1; }
    }
  };
  ingest(meeting.notes || "", 2);
  for (const seg of meeting.segments) ingest(seg.text || "", 1);
  if (!stats.size) return (meeting.title || "").trim() || `Meeting #${Math.max(1, meeting.id || 1)}`;
  const ranked = [...stats.entries()].sort((a, b) => b[1].score - a[1].score || a[1].first - b[1].first || a[0].localeCompare(b[0]));
  const parts: string[] = [];
  let len = 0;
  for (const [, meta] of ranked.slice(0, 4)) {
    const word = countUpper(meta.display) > 0 ? meta.display : meta.display.charAt(0).toUpperCase() + meta.display.slice(1);
    const next = len + (parts.length ? 1 : 0) + word.length;
    if (parts.length && next > 48) break;
    len = next;
    parts.push(word);
  }
  return parts.join(" ");
}

export function catchupDigestFallback(meeting: MeetingLike, windowMinutes = 10): string {
  const title = (meeting.title || "").trim() || "Untitled Meeting";
  const lines = [`# Catch-up — ${title}`, ""];
  if (!meeting.segments.length) {
    if ((meeting.notes || "").trim()) lines.push("## Your Notes", "", meeting.notes.trim(), "");
    return [...lines, "_(No transcript segments recorded yet.)_"].join("\n");
  }
  let windowed = [...meeting.segments];
  if (windowMinutes > 0) {
    const winS = windowMinutes * 60, maxE = windowed.reduce((m, s) => Math.max(m, s.elapsed_s), 0);
    if (maxE > 0) windowed = windowed.filter((s) => s.elapsed_s >= Math.max(0, maxE - winS));
    else {
      const maxTs = windowed.reduce((m, s) => Math.max(m, s.ts_ms), 0);
      if (maxTs > 0) windowed = windowed.filter((s) => s.ts_ms >= Math.max(0, maxTs - winS * 1000));
    }
  }
  lines.push(windowMinutes <= 0 ? `_Window: Full meeting (${windowed.length} segments)_` : `_Window: Last ${windowMinutes}m (${windowed.length} of ${meeting.segments.length} segments)_`, "");
  const counts = { you: [0, 0], remote: [0, 0], other: [0, 0] };
  for (const seg of windowed) {
    const wc = (seg.text || "").trim().split(/\s+/).filter(Boolean).length;
    const spk = (seg.speaker ?? "").trim().toLowerCase();
    const bucket = spk === "you" ? counts.you : spk === "remote" ? counts.remote : counts.other;
    bucket[0] += 1; bucket[1] += wc;
  }
  lines.push("## Speaker Breakdown", "", `- **[You]**: ${counts.you[0]} segments · ${counts.you[1]} words`, `- **[Remote]**: ${counts.remote[0]} segments · ${counts.remote[1]} words`);
  if (counts.other[0] > 0) lines.push(`- **[Unlabeled]**: ${counts.other[0]} segments · ${counts.other[1]} words`);
  lines.push("");

  const decisions: string[] = [], questions: string[] = [], actions: string[] = [];
  for (const seg of windowed) {
    const tag = segTag(seg), text = seg.text || "";
    for (const raw of text.split(/[.!?\n]+/)) {
      const s = raw.trim(), lo = s.toLowerCase();
      if (s.split(/\s+/).length < 3) continue;
      if (DECISION_CUES.some((c) => lo.includes(c))) decisions.push(`- [${tag}] ${s}`);
      if (ACTION_CUES.some((c) => lo.includes(c))) actions.push(`- [${tag}] ${s}`);
    }
    for (const raw of text.match(/[^.!?\n]+[.!?]?/g) ?? []) {
      const s = raw.trim(), lo = s.toLowerCase();
      if (s.split(/\s+/).length >= 3 && (s.endsWith("?") || QUESTION_CUES.some((c) => lo.includes(c)))) questions.push(`- [${tag}] ${s}`);
    }
  }
  for (const [heading, items, empty] of [
    ["## Key Decisions", decisions, "- _(No explicit decisions detected in this window.)_"],
    ["## Open Questions", questions, "- _(No open questions detected in this window.)_"],
    ["## Action Items", actions, "- _(No explicit action cues detected in this window.)_"],
  ] as const) lines.push(heading, "", ...(items.length ? items : [empty]), "");
  lines.push("## Recent Highlights", "", ...windowed.slice(-6).map((s) => `- **[${segTag(s)}]** ${s.text.trim()}`));
  if ((meeting.notes || "").trim()) lines.push("", "## Your Notes", "", meeting.notes.trim());
  return lines.join("\n");
}
