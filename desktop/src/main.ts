import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { describeCapture } from "./overlay-model";
import { makeLevelMeter } from "./level-meter";
import { banglaTransliterateJs } from "./humming-core-bridge";
import { initTheme } from "./theme";
import {
  catchupDigestFallback,
  filterSegmentsBySpeaker,
  isGenericMeetingTitle,
  suggestMeetingTitle,
  type SpeakerFilter,
} from "./meeting-helpers";

initTheme();

type Dict = { spoken: string; written: string; apps?: string[] };
type ToneRule = { apps: string[]; tone: string; instructions: string };
type MeetingSegment = { ts_ms: number; elapsed_s: number; speaker?: string; text: string };
type Meeting = { id: number; title: string; started_ms: number; ended_ms: number | null; notes: string; summary: string; template: string; segments: MeetingSegment[] };
type UsageStats = { total_dictations: number; total_words: number; total_audio_ms: number; avg_wpm: number; time_saved_secs: number; median_latency_ms: number };
type Settings = {
  hotkey: string; command_hotkey: string; repaste_hotkey: string; stt_provider: string; mode: string; model: string;
  clean_mode: boolean; remove_fillers: boolean; self_corrections: boolean; voice_commands: boolean; voice_edit: boolean;
  format_lists: boolean; accuracy_mode: boolean; dictionary: Dict[]; tone_rules: ToneRule[];
  insert_method: string; restore_clipboard: boolean;
  paste_delay_ms: number; trailing_space: boolean; input_device: string; meeting_device: string; meeting_system_device: string;
  whisper_mode: boolean; live_preview: boolean; show_overlay: boolean;
  launch_at_login: boolean; history_enabled: boolean; history_limit: number; max_seconds: number;
  quick_start?: boolean; auto_update: boolean;
  llm_provider: string; llm_endpoint: string; llm_model: string; llm_api_key: string; llm_polish_dictation: boolean;
  local_api_enabled: boolean; local_api_port: number; local_api_token: string;
  dev_vocab_pack: boolean; vocab_fuzzy_threshold: number; noise_suppression: boolean; model_unload_mins: number; audio_feedback: boolean;
  auto_app_profiles?: boolean;
  schema: number; // settings file format; kept as received so one-time migrations do not run again
};
type UpdateStatus = { state: string; current: string; latest: string | null; notes: string | null; message: string; done: number; total: number; last_checked: number; can_install: boolean };
type Status = { state: string; message: string };
type Model = { id: string; label: string; blurb: string; download_bytes: number; disk_bytes: number; ram_mb: number; wer_pct: number | null; downloaded: boolean; active: boolean };
type Entry = { id: number; ts: number; text: string; raw: string; audio_ms: number; latency_ms: number; model: string; inserted: boolean };
type DictationEvent = { entry: Entry; to_focused_app: boolean; error: string | null };

const $ = <T extends HTMLElement = HTMLElement>(sel: string) => document.querySelector(sel) as T;
const isMac = navigator.userAgent.includes("Mac");
let settings: Settings;
let history: Entry[] = [];
let meetings: Meeting[] = [];
let selectedMeetingId: number | null = null;
let recordingMeetingId: number | null = null;
let speakerFilter: SpeakerFilter = "all";
let liveCatchup: { meetingId: number; text: string } | null = null;
let downloading: string | null = null;
let downloadError = "";
let lastPackError = "";
let testing = false;
let tryPending = false;
let captureStatus: Status = { state: "loading", message: "Starting Humming…" };

function esc(s: string): string {
  return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
}
function prettyHotkey(h: string): string {
  return h
    .replace(/CommandOrControl|CmdOrCtrl/g, isMac ? "Cmd" : "Ctrl")
    .replace(/\bAlt\b/g, isMac ? "Option" : "Alt")
    .replace(/\+/g, " + ");
}
function mb(n: number): string { return `${(n / 1e6).toFixed(0)} MB`; }
function fmtSaved(sec: number): string {
  if (sec < 60) return `${sec}s`;
  if (sec < 3600) return `${(sec / 60).toFixed(1)}m`;
  return `${(sec / 3600).toFixed(1)}h`;
}
function downloadText(filename: string, text: string, mime: string) {
  const blob = new Blob([text], { type: mime });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  URL.revokeObjectURL(a.href);
}
async function loadStats() {
  const st = await invoke<UsageStats>("get_usage_stats");
  if (!st) return;
  $("#stat-words").textContent = st.total_words.toLocaleString();
  $("#stat-wpm").textContent = String(st.avg_wpm);
  $("#stat-saved").textContent = fmtSaved(st.time_saved_secs);
  $("#stat-lat").textContent = st.median_latency_ms > 0 ? `${st.median_latency_ms} ms` : "—";
}

// ---------------- navigation ----------------
function show(tab: string) {
  document.querySelectorAll<HTMLButtonElement>("nav.side button[data-tab]").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
  document.querySelectorAll<HTMLElement>(".tab").forEach((s) => s.classList.toggle("active", s.id === `tab-${tab}`));
  if (tab === "history") loadHistory();
  if (tab === "meetings") loadMeetings();
}
document.querySelectorAll<HTMLButtonElement>("nav.side button[data-tab]").forEach((b) => b.addEventListener("click", () => show(b.dataset.tab!)));

// ---------------- status ----------------
const tryMeter = makeLevelMeter($("#try-meter"));

function renderTryActions() {
  const { state } = captureStatus;
  const btn = $<HTMLButtonElement>("#try-btn");
  const ownRecording = state === "recording" && testing;
  btn.disabled = tryPending || !(state === "ready" || state === "error" || ownRecording);
  btn.textContent = ownRecording || (tryPending && testing) ? "Stop and transcribe" : "Start talking";
  $("#try-workspace").dataset.capture = ownRecording ? "recording" : state === "recording" ? "external" : state;
  if (!ownRecording) tryMeter.reset();
}

function renderStatus(s: Status) {
  captureStatus = s;
  const label = s.state === "no_model" ? "Setup needed" : describeCapture(s, "dictate").label;
  const pill = $("#status-pill");
  if (pill.textContent !== label) pill.textContent = label;
  pill.className = `pill ${s.state}`;
  const fallback = s.state === "recording" ? (testing ? "Speak now. Stop to see your transcript." : "Dictating into another app.")
    : s.state === "no_model" ? "A one-time language download is needed before you can dictate offline."
    : s.state === "transcribing" ? "Turning your speech into text."
    : s.state === "ready" ? "Microphone is off until you start." : "";
  $("#status-msg").textContent = s.state === "recording" || s.state === "no_model" ? fallback : s.message || fallback;
  finishPackFailure();
  $("#speech-setup-link").hidden = s.state !== "no_model" && !downloadError;
  if (testing && ["ready", "error", "no_model"].includes(s.state)) testing = false;
  renderTryActions();
}

// ---------------- unconfirmed insert recovery ----------------
const recoveryPanel = $("#dictation-recovery");
const recoveryCopy = $<HTMLButtonElement>("#dictation-recovery-copy");
const recoveryFeedback = $("#dictation-recovery-feedback");
let recoveryId: number | null = null;
let recoveryTimer: number | undefined;
let recoveryFetch = 0;

function hideCopyOffer() {
  clearTimeout(recoveryTimer);
  recoveryId = null;
  recoveryPanel.hidden = true;
  recoveryFeedback.textContent = "";
}

async function refreshCopyOffer() {
  const fetch = ++recoveryFetch;
  const offer = await invoke<[id: number, remainingMs: number] | null>("dictation_copy_offer").catch(() => null);
  if (fetch !== recoveryFetch) return;
  hideCopyOffer();
  if (!offer || offer[1] <= 0) return;
  const [id, remainingMs] = offer;
  recoveryId = id;
  recoveryCopy.disabled = false;
  recoveryPanel.hidden = false;
  recoveryTimer = window.setTimeout(() => {
    if (recoveryId === id) hideCopyOffer();
    void invoke("dismiss_dictation_copy_offer", { id }).catch(() => {});
  }, remainingMs);
}

recoveryCopy.addEventListener("click", async () => {
  const id = recoveryId;
  if (id === null || recoveryCopy.disabled) return;
  recoveryCopy.disabled = true;
  recoveryFeedback.textContent = "";
  try {
    await invoke("copy_unconfirmed_dictation", { id });
    if (recoveryId !== id) return;
    recoveryFeedback.textContent = "Copied to your system clipboard.";
    clearTimeout(recoveryTimer);
    recoveryTimer = window.setTimeout(() => {
      if (recoveryId === id) hideCopyOffer();
    }, 2200);
  } catch {
    if (recoveryId !== id) return;
    recoveryCopy.disabled = false;
    recoveryFeedback.textContent = "Couldn't copy. If the offer is still active, you can try again.";
  }
});

$("#dictation-recovery-dismiss").addEventListener("click", () => {
  const id = recoveryId;
  if (id === null) return;
  recoveryFetch += 1;
  hideCopyOffer();
  void invoke("dismiss_dictation_copy_offer", { id }).catch(() => {});
});

// ---------------- models ----------------
const packDownload = $<HTMLButtonElement>("#speech-pack-download");
const packProgress = $<HTMLProgressElement>("#speech-pack-progress");

function packLanguage(model: Model): string {
  return model.id === "multi" ? "English + 24 European languages" : "English";
}

function renderSpeechPack(models: Model[]) {
  const installed = models.find((m) => m.active && m.downloaded)
    ?? [...models].reverse().find((m) => m.downloaded);
  const recommended = models.find((m) => m.id === "fast");
  $("#speech-language").textContent = installed ? packLanguage(installed) : "English · Recommended";
  $("#speech-pack-status").textContent = downloadError || (downloading
    ? (installed ? "Downloading another pack. Your installed pack is still available." : "Downloading the language pack…")
    : installed ? "Installed on this computer." : recommended ? `One-time ${mb(recommended.download_bytes)} download.` : "No language packs available.");
  packDownload.hidden = !recommended || !!installed;
  packDownload.disabled = !!downloading;
  packDownload.textContent = downloading ? "Downloading…" : "Download English";
  packProgress.hidden = !downloading;
}

function finishPackFailure() {
  // A Quick Start (Lite) warning emits model-error alone. Only a failed
  // requested download also puts native capture into the matching error state.
  if (!downloading || !lastPackError || captureStatus.state !== "error" || captureStatus.message !== lastPackError) return;
  downloading = null;
  downloadError = "Couldn't download the language pack. Check your connection and try again.";
  $("#speech-setup-link").hidden = false;
  void loadModels();
}

async function startPackDownload(id: string) {
  if (downloading) return;
  downloading = id;
  downloadError = lastPackError = "";
  packProgress.removeAttribute("value");
  try {
    await loadModels();
    await invoke("download_model", { id });
  } catch {
    downloading = null;
    downloadError = "Couldn't start the download. Please try again.";
    await loadModels();
  }
}

packDownload.addEventListener("click", () => void startPackDownload("fast"));

async function loadModels() {
  const models = await invoke<Model[]>("list_models");
  renderSpeechPack(models);
  $("#model-list").innerHTML = models.map((m) => `
    <div class="model ${m.active ? "active" : ""}">
      <div><b>${esc(m.label)}</b> <span class="muted">${packLanguage(m)} &middot; ${mb(m.download_bytes)} download &middot; ${m.wer_pct == null ? "word error rate not measured" : `${m.wer_pct}% word error rate`} &middot; ~${m.ram_mb} MB RAM</span><br/><span class="muted small">${esc(m.blurb)}</span>
      </div>
      <div class="row">
        ${m.downloaded
          ? (m.active ? `<span class="pill ready">selected</span>` : `<button data-use="${m.id}" aria-label="Use ${esc(m.label)}">Use</button>`) + ` <button class="link" data-del="${m.id}" aria-label="Delete ${esc(m.label)}">Delete</button>`
          : `<button data-get="${m.id}" aria-label="Download ${esc(m.label)}" ${downloading ? "disabled" : ""}>${m.id === downloading ? "Downloading…" : "Download"}</button>`}
      </div>
    </div>`).join("");
  document.querySelectorAll<HTMLButtonElement>("[data-get]").forEach((b) => b.addEventListener("click", () => void startPackDownload(b.dataset.get!)));
  document.querySelectorAll<HTMLButtonElement>("[data-use]").forEach((b) => b.addEventListener("click", async () => {
    settings = await invoke<Settings>("save_settings", { settings: { ...settings, model: b.dataset.use! } });
    fillSettings();
    loadModels();
  }));
  document.querySelectorAll<HTMLButtonElement>("[data-del]").forEach((b) => b.addEventListener("click", async () => {
    if (!confirm("Delete this model from disk?")) return;
    await invoke("delete_model", { id: b.dataset.del });
    loadModels();
  }));
}

// ---------------- try it ----------------
function showTryResult(text: string, raw = "") {
  $("#try-empty").hidden = Boolean(text);
  $("#try-out").textContent = text;
  $("#try-raw").textContent = raw;
  const source = $<HTMLDetailsElement>("#try-source");
  source.hidden = !raw;
  if (!raw) source.open = false;
}

$("#try-btn").addEventListener("click", async () => {
  if (tryPending) return;
  tryPending = true;
  const stopping = testing;
  if (!stopping) {
    testing = true;
    showTryResult("");
  }
  renderTryActions();
  try {
    await invoke(stopping ? "test_stop" : "test_start");
    renderStatus(await invoke<Status>("get_status"));
  } catch (e) {
    testing = false;
    showTryResult(String(e));
  } finally {
    tryPending = false;
    renderTryActions();
  }
});

// ---------------- history ----------------
async function loadHistory() {
  history = await invoke<Entry[]>("get_history");
  renderHistory();
}
function renderHistory() {
  const q = $<HTMLInputElement>("#hist-search").value.trim().toLowerCase();
  const rows = q ? history.filter((h) => h.text.toLowerCase().includes(q)) : history;
  $("#hist-count").textContent = `${history.length} dictation${history.length === 1 ? "" : "s"} kept on this computer`;
  $("#hist-list").innerHTML = rows.map((h) => `
    <li>
      <div class="meta">${new Date(h.ts).toLocaleString()} &middot; ${(h.audio_ms / 1000).toFixed(1)} s audio &middot; ready in ${(h.latency_ms / 1000).toFixed(2)} s${h.inserted ? "" : " &middot; not pasted"}</div>
      <div class="text">${esc(h.text)}</div>
      <div class="row"><button data-copy="${h.id}">Copy</button><button data-teach="${h.id}">Teach word</button><button class="link" data-rm="${h.id}">Delete</button></div>
    </li>`).join("") || `<li class="muted">Nothing yet. Hold the shortcut and say something.</li>`;
  document.querySelectorAll<HTMLButtonElement>("[data-copy]").forEach((b) => b.addEventListener("click", async () => {
    const h = history.find((x) => x.id === Number(b.dataset.copy));
    if (h) { await invoke("copy_text", { text: h.text }); b.textContent = "Copied"; setTimeout(() => (b.textContent = "Copy"), 1200); }
  }));
  document.querySelectorAll<HTMLButtonElement>("[data-teach]").forEach((b) => b.addEventListener("click", async () => {
    const h = history.find((x) => x.id === Number(b.dataset.teach));
    if (!h) return;
    const spoken = prompt("Misheard word or phrase (optional — leave blank to only enforce spelling/casing):", "") ?? "";
    const written = prompt("Correct spelling Humming should write:", h.text.split(/\s+/)[0] || "");
    if (!written || !written.trim()) return;
    settings = await invoke<Settings>("save_settings", {
      settings: { ...settings, dictionary: [...settings.dictionary, { spoken: spoken.trim(), written: written.trim(), apps: [] }] },
    });
    renderDict();
    b.textContent = "Learned";
    setTimeout(() => (b.textContent = "Teach word"), 1500);
  }));
  document.querySelectorAll<HTMLButtonElement>("[data-rm]").forEach((b) => b.addEventListener("click", async () => {
    await invoke("delete_history", { id: Number(b.dataset.rm) });
    loadHistory();
  }));
}
$("#hist-search").addEventListener("input", renderHistory);
$("#hist-export").addEventListener("click", () => {
  const q = $<HTMLInputElement>("#hist-search").value.trim().toLowerCase();
  const rows = q ? history.filter((h) => h.text.toLowerCase().includes(q)) : history;
  const md = ["# Humming Dictation History", "", ...rows.map((h) => `- **${new Date(h.ts).toLocaleString()}** (${(h.audio_ms / 1000).toFixed(1)}s): ${h.text}`)].join("\n");
  downloadText("humming-history.md", md, "text/markdown;charset=utf-8");
});
$("#hist-clear").addEventListener("click", async () => {
  if (confirm("Delete the whole history?")) { await invoke("clear_history"); loadHistory(); loadStats(); }
});

// ---------------- dictionary ----------------
function renderDict() {
  $("#dict-list").innerHTML = settings.dictionary.map((d, i) => `
    <li class="row between"><span>${d.spoken ? `"${esc(d.spoken)}" &rarr; ` : ""}<b>${esc(d.written)}</b>${d.apps && d.apps.length ? ` <span class="muted small">only in ${esc(d.apps.join(", "))}</span>` : ""}</span>
    <button class="link" data-dict="${i}">Remove</button></li>`).join("") || `<li class="muted">No words yet.</li>`;
  document.querySelectorAll<HTMLButtonElement>("[data-dict]").forEach((b) => b.addEventListener("click", async () => {
    const dictionary = settings.dictionary.filter((_, i) => i !== Number(b.dataset.dict));
    settings = await invoke<Settings>("save_settings", { settings: { ...settings, dictionary } });
    renderDict();
  }));
}
$("#dict-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const spoken = $<HTMLInputElement>("#dict-spoken").value.trim();
  const written = $<HTMLInputElement>("#dict-written").value.trim();
  if (!written) return;
  const apps = $<HTMLInputElement>("#dict-apps").value.split(",").map((a) => a.trim()).filter(Boolean);
  settings = await invoke<Settings>("save_settings", { settings: { ...settings, dictionary: [...settings.dictionary, { spoken, written, apps }] } });
  $<HTMLInputElement>("#dict-apps").value = "";
  $<HTMLInputElement>("#dict-spoken").value = "";
  $<HTMLInputElement>("#dict-written").value = "";
  renderDict();
});
$("#clean-btn").addEventListener("click", async () => {
  $("#clean-out").textContent = await invoke<string>("preview_cleanup", { text: $<HTMLTextAreaElement>("#clean-in").value });
});

// ---------------- offline Avro Bangla phonetic utility ----------------
let banglaReqSeq = 0;
const banglaIn = $<HTMLInputElement>("#bangla-in");
const banglaOut = $<HTMLOutputElement>("#bangla-out");
const banglaBadge = $("#bangla-engine-badge");
const banglaCopyBtn = $<HTMLButtonElement>("#bangla-copy");

async function updateBanglaPreview() {
  const raw = banglaIn.value;
  const seq = ++banglaReqSeq;
  if (!raw) {
    banglaOut.textContent = "";
    banglaBadge.textContent = "offline";
    return;
  }
  const instant = banglaTransliterateJs(raw);
  banglaOut.textContent = instant;
  banglaBadge.textContent = "offline · bridge";
  try {
    const nativeOut = await invoke<string>("transliterate_bangla", { text: raw });
    if (seq !== banglaReqSeq) return;
    if (typeof nativeOut === "string" && nativeOut.length > 0) {
      banglaOut.textContent = nativeOut;
      banglaBadge.textContent = "offline · native";
    }
  } catch {
    // Bridge fallback already rendered synchronously.
  }
}
banglaIn.addEventListener("input", () => void updateBanglaPreview());
banglaCopyBtn.addEventListener("click", async () => {
  const text = banglaOut.textContent?.trim() || "";
  if (!text) return;
  await invoke("copy_text", { text }).catch(() => navigator.clipboard?.writeText(text));
  banglaCopyBtn.textContent = "Copied";
  window.setTimeout(() => (banglaCopyBtn.textContent = "Copy Bangla"), 1400);
});

// ---------------- CSV dictionary import/export & per-app tone rules ----------------
function renderTones() {
  const rules = settings.tone_rules ?? [];
  $("#tone-list").innerHTML = rules.map((r, i) => `
    <li class="row between"><span><b>${esc(r.tone)}</b>${r.apps.length ? ` in <span class="muted">${esc(r.apps.join(", "))}</span>` : ` <span class="muted">(all apps)</span>`}${r.instructions ? ` &middot; <span class="muted small">${esc(r.instructions)}</span>` : ""}</span>
    <button class="link" data-tone="${i}">Remove</button></li>`).join("") || `<li class="muted">No tone rules yet. Example: Slack, Discord &rarr; Casual.</li>`;
  document.querySelectorAll<HTMLButtonElement>("[data-tone]").forEach((b) => b.addEventListener("click", async () => {
    const tone_rules = (settings.tone_rules ?? []).filter((_, i) => i !== Number(b.dataset.tone));
    settings = await invoke<Settings>("save_settings", { settings: { ...settings, tone_rules } });
    renderTones();
  }));
}
$("#tone-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const apps = $<HTMLInputElement>("#tone-apps").value.split(",").map((a) => a.trim()).filter(Boolean);
  const tone = $<HTMLSelectElement>("#tone-style").value;
  const instructions = $<HTMLInputElement>("#tone-inst").value.trim();
  const tone_rules = [...(settings.tone_rules ?? []), { apps, tone, instructions }];
  settings = await invoke<Settings>("save_settings", { settings: { ...settings, tone_rules } });
  $<HTMLInputElement>("#tone-apps").value = "";
  $<HTMLInputElement>("#tone-inst").value = "";
  renderTones();
});
$("#tone-presets").addEventListener("click", async () => {
  const starter: ToneRule[] = [
    { apps: ["Slack", "Discord"], tone: "casual", instructions: "" },
    { apps: ["Mail", "Outlook"], tone: "email", instructions: "Keep sign-offs concise" },
    { apps: ["Code", "Terminal"], tone: "code", instructions: "" },
  ];
  const existing = settings.tone_rules ?? [];
  const key = (r: ToneRule) => `${r.apps.join(",").toLowerCase()}:${r.tone}`;
  const seen = new Set(existing.map(key));
  const added = starter.filter((r) => !seen.has(key(r)));
  if (!added.length) return;
  settings = await invoke<Settings>("save_settings", { settings: { ...settings, tone_rules: [...existing, ...added] } });
  renderTones();
});
$("#dict-export-btn").addEventListener("click", () => {
  const rows = [["spoken", "written", "apps"], ...settings.dictionary.map((d) => [d.spoken || "", d.written, (d.apps || []).join(";")])];
  const csv = rows.map((r) => r.map((c) => `"${c.replace(/"/g, '""')}"`).join(",")).join("\n");
  downloadText("humming-dictionary.csv", csv, "text/csv;charset=utf-8");
});
$("#dict-import-btn").addEventListener("click", () => $<HTMLInputElement>("#dict-csv-file").click());
$<HTMLInputElement>("#dict-csv-file").addEventListener("change", async (ev) => {
  const file = (ev.target as HTMLInputElement).files?.[0];
  if (!file) return;
  const text = await file.text();
  const added: Dict[] = [];
  for (const rawLine of text.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.toLowerCase().startsWith("spoken,") || line.toLowerCase().startsWith('"spoken"')) continue;
    const cols = line.split(",").map((c) => c.trim().replace(/^"|"$/g, "").replace(/""/g, '"'));
    const spoken = cols.length >= 2 ? cols[0] : "";
    const written = cols.length >= 2 ? cols[1] : cols[0];
    const apps = cols[2] ? cols[2].split(";").map((a) => a.trim()).filter(Boolean) : [];
    if (written) added.push({ spoken, written, apps });
  }
  if (added.length) {
    settings = await invoke<Settings>("save_settings", { settings: { ...settings, dictionary: [...settings.dictionary, ...added] } });
    renderDict();
  }
  $("#dict-csv-msg").textContent = `Imported ${added.length} entries.`;
  setTimeout(() => ($("#dict-csv-msg").textContent = ""), 4000);
});

// ---------------- offline botless meetings (1.9) ----------------
function fmtElapsed(sec: number): string {
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = sec % 60;
  const pad = (n: number) => String(n).padStart(2, "0");
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}
async function loadMeetings() {
  meetings = (await invoke<Meeting[]>("list_meetings")) ?? [];
  recordingMeetingId = (await invoke<number | null>("active_meeting_id")) ?? null;
  if (selectedMeetingId == null && meetings.length) selectedMeetingId = meetings[0].id;
  if (selectedMeetingId != null && !meetings.some((m) => m.id === selectedMeetingId)) {
    selectedMeetingId = meetings[0]?.id ?? null;
  }
  renderMeetings();
}
function renderMeetings() {
  const rec = recordingMeetingId != null;
  const pill = $("#mtg-pill");
  pill.textContent = rec ? "recording offline · no bot" : "offline · no bot";
  pill.className = `pill ${rec ? "recording" : "ready"}`;
  const meter = document.querySelector<HTMLElement>("#mtg-meter");
  if (meter) meter.hidden = !rec;
  const toggle = $<HTMLButtonElement>("#mtg-toggle");
  toggle.textContent = rec ? "Stop meeting" : "Start meeting";
  $("#mtg-list").innerHTML = meetings.map((m) => `
    <li><button data-mtg="${m.id}" class="${m.id === selectedMeetingId ? "active" : ""}">
      <span class="mtg-name">${m.id === recordingMeetingId ? "● " : ""}${esc(m.title)}</span>
      <span class="mtg-date">${new Date(m.started_ms).toLocaleDateString()} &middot; ${m.segments.length} segs</span>
    </button></li>`).join("") || `<li class="muted small">No meetings yet.</li>`;
  document.querySelectorAll<HTMLButtonElement>("[data-mtg]").forEach((b) => b.addEventListener("click", () => {
    selectedMeetingId = Number(b.dataset.mtg);
    renderMeetings();
  }));
  const cur = meetings.find((m) => m.id === selectedMeetingId) ?? null;
  const notesEl = $<HTMLTextAreaElement>("#mtg-notes");
  const txEl = $("#mtg-transcript");
  const sumEl = $("#mtg-summary");
  const autoTitleBtn = $<HTMLButtonElement>("#mtg-autotitle");
  const catchupPanel = $("#mtg-catchup-panel");
  const catchupOut = $("#mtg-catchup-out");
  if (!cur) {
    notesEl.value = "";
    notesEl.disabled = true;
    autoTitleBtn.hidden = true;
    catchupPanel.hidden = true;
    catchupOut.textContent = "";
    txEl.innerHTML = `<div class="muted small">Start a meeting to record and transcribe locally. Choose your mic and optional system audio loopback (WASAPI on Windows; monitor/BlackHole on Linux/Mac) above.</div>`;
    $("#mtg-seg-count").textContent = "0 segments";
    sumEl.textContent = "";
    return;
  }
  notesEl.disabled = false;
  autoTitleBtn.hidden = !isGenericMeetingTitle(cur.title);
  if (document.activeElement !== notesEl) notesEl.value = cur.notes;
  $<HTMLSelectElement>("#mtg-template").value = cur.template || "summary";
  const visibleSegs = filterSegmentsBySpeaker(cur.segments, speakerFilter);
  $("#mtg-seg-count").textContent = speakerFilter === "all"
    ? `${cur.segments.length} segment${cur.segments.length === 1 ? "" : "s"}`
    : `${visibleSegs.length} of ${cur.segments.length} segment${cur.segments.length === 1 ? "" : "s"}`;
  const emptyTxMsg = cur.segments.length === 0
    ? "Listening… transcript chunks land here automatically every 12 seconds."
    : `No ${speakerFilter === "you" ? "[You]" : "[Remote]"} segments in this meeting yet.`;
  txEl.innerHTML = visibleSegs.map((s) => {
    const spk = s.speaker?.trim();
    const badge = spk ? `<span class="spk ${spk.toLowerCase() === "you" ? "you" : "remote"}">${esc(spk)}</span>` : "";
    return `<div class="mtg-seg"><span class="ts">[${fmtElapsed(s.elapsed_s)}]</span>${badge}${esc(s.text)}</div>`;
  }).join("") || `<div class="muted small">${emptyTxMsg}</div>`;
  if (liveCatchup && liveCatchup.meetingId === cur.id) {
    catchupPanel.hidden = false;
    catchupOut.textContent = liveCatchup.text;
  } else {
    catchupPanel.hidden = true;
    catchupOut.textContent = "";
  }
  sumEl.textContent = cur.summary || "Click Synthesize to merge your notes and transcript into structured Markdown (uses local Ollama / BYOK AI if configured, or deterministic offline digest).";
}
document.querySelectorAll<HTMLButtonElement>("[data-speaker-filter]").forEach((btn) => {
  btn.addEventListener("click", () => {
    speakerFilter = (btn.dataset.speakerFilter as SpeakerFilter) || "all";
    document.querySelectorAll<HTMLButtonElement>("[data-speaker-filter]").forEach((b) => {
      const active = b === btn;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    renderMeetings();
  });
});
let notesTimer: number | null = null;
$<HTMLTextAreaElement>("#mtg-notes").addEventListener("input", () => {
  if (selectedMeetingId == null) return;
  const id = selectedMeetingId;
  const notes = $<HTMLTextAreaElement>("#mtg-notes").value;
  $("#mtg-save-state").textContent = "Saving…";
  if (notesTimer != null) window.clearTimeout(notesTimer);
  notesTimer = window.setTimeout(async () => {
    const updated = await invoke<Meeting | null>("update_meeting_notes", { id, title: null, notes });
    if (updated) {
      meetings = meetings.map((m) => (m.id === updated.id ? updated : m));
      $("#mtg-save-state").textContent = "Saved";
    }
  }, 400);
});
$("#mtg-toggle").addEventListener("click", async () => {
  try {
    if (recordingMeetingId != null) {
      const m = await invoke<Meeting | null>("stop_meeting");
      recordingMeetingId = null;
      if (m) { meetings = [m, ...meetings.filter((x) => x.id !== m.id)]; selectedMeetingId = m.id; }
    } else {
      const title = $<HTMLInputElement>("#mtg-title").value.trim();
      const device = $<HTMLSelectElement>("#mtg-device").value || null;
      const systemDevice = document.querySelector<HTMLSelectElement>("#mtg-sys-device")?.value || null;
      const m = await invoke<Meeting>("start_meeting", { title, device, systemDevice });
      recordingMeetingId = m.id;
      selectedMeetingId = m.id;
      meetings = [m, ...meetings.filter((x) => x.id !== m.id)];
      $<HTMLInputElement>("#mtg-title").value = "";
    }
    renderMeetings();
  } catch (e) { alert(String(e)); }
});
$("#mtg-synth").addEventListener("click", async () => {
  if (selectedMeetingId == null) return;
  const btn = $<HTMLButtonElement>("#mtg-synth");
  btn.disabled = true; btn.textContent = "Synthesizing…";
  try {
    const template = $<HTMLSelectElement>("#mtg-template").value;
    const updated = await invoke<Meeting>("synthesize_meeting", { id: selectedMeetingId, template });
    meetings = meetings.map((m) => (m.id === updated.id ? updated : m));
    renderMeetings();
  } catch (e) { alert(String(e)); }
  finally { btn.disabled = false; btn.textContent = "Synthesize"; }
});
$("#mtg-catchup").addEventListener("click", async () => {
  if (selectedMeetingId == null) return;
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  if (!cur) return;
  const btn = $<HTMLButtonElement>("#mtg-catchup");
  btn.disabled = true; btn.textContent = "Catching up…";
  try {
    const digest = await invoke<string>("catchup_meeting", { id: cur.id, windowMinutes: 10 }).catch(() => "");
    const text = digest && digest.trim() ? digest : catchupDigestFallback(cur, 10);
    liveCatchup = { meetingId: cur.id, text };
    renderMeetings();
  } finally {
    btn.disabled = false; btn.textContent = "Catch Me Up (last 10m)";
  }
});
$("#mtg-catchup-copy").addEventListener("click", async () => {
  const text = $("#mtg-catchup-out").textContent?.trim() || "";
  if (!text) return;
  await invoke("copy_text", { text }).catch(() => navigator.clipboard?.writeText(text));
  const btn = $<HTMLButtonElement>("#mtg-catchup-copy");
  btn.textContent = "Copied";
  window.setTimeout(() => (btn.textContent = "Copy"), 1400);
});
$("#mtg-catchup-close").addEventListener("click", () => {
  liveCatchup = null;
  renderMeetings();
});
$("#mtg-autotitle").addEventListener("click", async () => {
  if (selectedMeetingId == null) return;
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  if (!cur) return;
  const btn = $<HTMLButtonElement>("#mtg-autotitle");
  btn.disabled = true;
  try {
    const remoteTitle = await invoke<string>("suggest_meeting_title", { id: cur.id }).catch(() => "");
    const candidate = remoteTitle && remoteTitle.trim() ? remoteTitle.trim() : suggestMeetingTitle(cur);
    if (!candidate || isGenericMeetingTitle(candidate)) {
      $("#mtg-save-state").textContent = "Add notes or transcript first";
      return;
    }
    const updated = await invoke<Meeting | null>("update_meeting_notes", { id: cur.id, title: candidate, notes: cur.notes });
    if (updated) {
      meetings = meetings.map((m) => (m.id === updated.id ? updated : m));
      $("#mtg-save-state").textContent = "Title updated";
      renderMeetings();
    }
  } finally {
    btn.disabled = false;
  }
});
$("#mtg-export").addEventListener("click", async () => {
  if (selectedMeetingId == null) return;
  const md = await invoke<string>("export_meeting_markdown", { id: selectedMeetingId });
  await invoke("copy_text", { text: md });
  const btn = $<HTMLButtonElement>("#mtg-export");
  btn.textContent = "Copied Markdown";
  setTimeout(() => (btn.textContent = "Copy Markdown"), 1500);
});
$("#mtg-download").addEventListener("click", async () => {
  if (selectedMeetingId == null) return;
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  const md = await invoke<string>("export_meeting_markdown", { id: selectedMeetingId });
  const slug = (cur?.title || "meeting").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "meeting";
  downloadText(`${slug}.md`, md, "text/markdown;charset=utf-8");
});
$("#mtg-download-json").addEventListener("click", async () => {
  if (selectedMeetingId == null) return;
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  if (!cur) return;
  const remoteJson = await invoke<string>("export_meeting_json", { id: selectedMeetingId }).catch(() => "");
  const json = remoteJson && remoteJson.trim() ? remoteJson : JSON.stringify(cur, null, 2);
  const slug = (cur.title || "meeting").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "meeting";
  downloadText(`${slug}.json`, json, "application/json;charset=utf-8");
});
$("#mtg-del").addEventListener("click", async () => {
  if (selectedMeetingId == null || !confirm("Delete this meeting?")) return;
  await invoke("delete_meeting", { id: selectedMeetingId });
  selectedMeetingId = null;
  loadMeetings();
});
$("#mtg-ask-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const q = $<HTMLInputElement>("#mtg-ask-q").value.trim();
  if (!q) return;
  const btn = $<HTMLButtonElement>("#mtg-ask-btn");
  const out = $("#mtg-ask-out");
  btn.disabled = true; btn.textContent = "Searching…";
  out.hidden = false; out.textContent = "Searching across all saved meetings…";
  try {
    out.textContent = await invoke<string>("ask_meetings", { query: q });
  } catch (e) { out.textContent = String(e); }
  finally { btn.disabled = false; btn.textContent = "Ask"; }
});

// ---------------- settings ----------------
const form = $<HTMLFormElement>("#settings-form");
function fillSettings() {
  for (const el of Array.from(form.elements) as HTMLInputElement[]) {
    const k = el.name as keyof Settings;
    if (!k || !(k in settings)) continue;
    const v = settings[k];
    if (el.type === "checkbox") el.checked = Boolean(v);
    else el.value = String(v);
  }
  $("#hk-hint").textContent = prettyHotkey(settings.hotkey);
  $("#cmd-hk-hint").textContent = prettyHotkey(settings.command_hotkey);
  $("#command-shortcut").hidden = !settings.command_hotkey;
  const kbdHk = document.querySelector("#kbd-hotkey");
  if (kbdHk) kbdHk.textContent = prettyHotkey(settings.hotkey) || "off";
  const kbdCmd = document.querySelector("#kbd-cmd-hotkey");
  if (kbdCmd) kbdCmd.textContent = settings.command_hotkey ? prettyHotkey(settings.command_hotkey) : "off";
  const kbdRepaste = document.querySelector("#kbd-repaste-hotkey");
  if (kbdRepaste) kbdRepaste.textContent = settings.repaste_hotkey ? prettyHotkey(settings.repaste_hotkey) : "off";
  const cmdHint = document.querySelector("#cmd-hk-hint");
  if (cmdHint) cmdHint.textContent = settings.command_hotkey ? prettyHotkey(settings.command_hotkey) : "off";
  const tokView = document.querySelector<HTMLInputElement>("#api-token-view");
  if (tokView) tokView.value = settings.local_api_token || "";
  renderDict();
  renderTones();
}
async function loadDevices() {
  const [devices, loopbacks] = await Promise.all([
    invoke<string[]>("list_input_devices"),
    invoke<string[]>("list_loopback_devices").catch(() => [] as string[]),
  ]);
  const opts = `<option value="">System default</option>` + devices.map((d) => `<option>${esc(d)}</option>`).join("");
  const sel = form.elements.namedItem("input_device") as HTMLSelectElement;
  sel.innerHTML = opts;
  sel.value = settings.input_device;
  const mtgSel = document.querySelector<HTMLSelectElement>("#mtg-device");
  if (mtgSel) { mtgSel.innerHTML = opts; mtgSel.value = settings.meeting_device || ""; }
  const sysSel = document.querySelector<HTMLSelectElement>("#mtg-sys-device");
  if (sysSel) {
    const allSys = Array.from(new Set([...(loopbacks || []), ...devices]));
    sysSel.innerHTML = `<option value="">System audio: Off (mic only)</option>` + allSys.map((d) => `<option>${esc(d)}</option>`).join("");
    sysSel.value = settings.meeting_system_device || "";
  }
}
form.addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const next: Settings = { ...settings };
  const rec = next as unknown as Record<string, unknown>;
  for (const el of Array.from(form.elements) as HTMLInputElement[]) {
    const k = el.name;
    if (!k || !(k in next)) continue;
    rec[k] = el.type === "checkbox" ? el.checked : el.type === "number" ? Number(el.value) : el.value;
  }
  try {
    settings = await invoke<Settings>("save_settings", { settings: next });
    fillSettings();
    $("#settings-msg").textContent = "Saved.";
  } catch (e) {
    $("#settings-msg").textContent = String(e);
  }
  setTimeout(() => ($("#settings-msg").textContent = ""), 4000);
});
// Record a shortcut: press the keys you want while the button is armed.
$("#hk-record").addEventListener("click", () => {
  const btn = $<HTMLButtonElement>("#hk-record");
  btn.textContent = "Press the keys now...";
  const onKey = (e: KeyboardEvent) => {
    e.preventDefault();
    if (["Control", "Shift", "Alt", "Meta"].includes(e.key)) return;
    const parts: string[] = [];
    if (e.ctrlKey || e.metaKey) parts.push(isMac && e.metaKey ? "Command" : "Control");
    if (e.altKey) parts.push("Alt");
    if (e.shiftKey) parts.push("Shift");
    parts.push(e.code.replace(/^Key/, "").replace(/^Digit/, ""));
    (form.elements.namedItem("hotkey") as HTMLInputElement).value = parts.join("+");
    btn.textContent = "Record a shortcut";
    window.removeEventListener("keydown", onKey, true);
  };
  window.addEventListener("keydown", onKey, true);
});

const isLinux = !isMac && navigator.userAgent.includes("Linux");
function renderTips() {
  if (isLinux) {
    $("#tips").innerHTML = `<h2>First run on Linux</h2><ul>
        <li>AppImage: make it executable (<code>chmod +x Humming_*.AppImage</code>) and run it. Debian/Ubuntu: <code>sudo apt install ./Humming_*_amd64.deb</code>.</li>
        <li>Pasting into other apps works on X11 sessions and XWayland apps. On a pure Wayland session auto-paste may not land; every dictation is kept in History, one click to copy.</li>
        <li>Allow the microphone if your desktop asks (PipeWire / PulseAudio).</li></ul>`;
    return;
  }
  $("#tips").innerHTML = isMac
    ? `<h2>First run on a Mac</h2><ul>
        <li>Allow the microphone when asked.</li>
        <li>Allow Humming in System Settings &rarr; Privacy &amp; Security &rarr; <b>Accessibility</b>, so it can paste for you.</li>
        <li>This test build is unsigned: right-click the app and choose Open the first time.</li></ul>`
    : `<h2>First run on Windows</h2><ul>
        <li>Allow microphone access in Settings &rarr; Privacy &amp; security &rarr; Microphone ("Let desktop apps access your microphone").</li>
        <li>This test build is unsigned: on the SmartScreen prompt choose More info &rarr; Run anyway.</li>
        <li>Apps running as administrator only accept pasted text from Humming if Humming also runs as administrator.</li></ul>`;
}

// ---------------- updates (1.6) ----------------
function renderUpdate(u: UpdateStatus) {
  let msg = u.message || "";
  if (u.state === "downloading" && u.total > 0) msg = `${msg} (${Math.round((100 * u.done) / u.total)}%)`;
  if (u.state === "idle") msg = `Version ${u.current}. Humming checks for updates on its own every few hours.`;
  if (u.state === "up_to_date" && u.last_checked) msg = `${msg} (${u.current}, checked ${new Date(u.last_checked * 1000).toLocaleTimeString()})`;
  $("#upd-msg").textContent = msg;
  $<HTMLButtonElement>("#upd-install").hidden = !(u.state === "available" && u.can_install);
  const busy = ["checking", "downloading", "installing", "restarting"].includes(u.state);
  $<HTMLButtonElement>("#upd-check").disabled = busy;
  $<HTMLButtonElement>("#upd-install").disabled = busy;
}
$("#upd-check").addEventListener("click", async () => {
  try { renderUpdate(await invoke<UpdateStatus>("check_for_updates", { install: false })); } catch (e) { $("#upd-msg").textContent = String(e); }
});
$("#upd-install").addEventListener("click", async () => {
  try { renderUpdate(await invoke<UpdateStatus>("check_for_updates", { install: true })); } catch (e) { $("#upd-msg").textContent = String(e); }
});
$("#llm-test").addEventListener("click", async () => {
  $("#llm-msg").textContent = "Testing…";
  try {
    const out = await invoke<string>("test_llm");
    $("#llm-msg").textContent = `OK: "${out}"`;
  } catch (e) { $("#llm-msg").textContent = String(e); }
});
$("#api-copy-mcp").addEventListener("click", async () => {
  const port = settings.local_api_port || 17831;
  const tok = settings.local_api_token || "<token>";
  const cfg = JSON.stringify({
    mcpServers: {
      humming: {
        url: `http://127.0.0.1:${port}/mcp`,
        headers: { Authorization: `Bearer ${tok}` },
      },
    },
  }, null, 2);
  await invoke("copy_text", { text: cfg });
  const btn = $<HTMLButtonElement>("#api-copy-mcp");
  btn.textContent = "Copied MCP";
  setTimeout(() => (btn.textContent = "Copy MCP config"), 1400);
});
$("#api-copy-curl").addEventListener("click", async () => {
  const port = settings.local_api_port || 17831;
  const tok = settings.local_api_token || "<token>";
  const cmd = `curl -sS -X POST http://127.0.0.1:${port}/v1/transcribe -H "Authorization: Bearer ${tok}" --data-binary @clip.wav`;
  await invoke("copy_text", { text: cmd });
  const btn = $<HTMLButtonElement>("#api-copy-curl");
  btn.textContent = "Copied";
  setTimeout(() => (btn.textContent = "Copy curl"), 1400);
});
$("#api-regen").addEventListener("click", async () => {
  try { settings = await invoke<Settings>("regenerate_api_token"); fillSettings(); } catch (e) { alert(String(e)); }
});

// ---------------- boot ----------------
async function boot() {
  settings = await invoke<Settings>("get_settings");
  fillSettings();
  renderTips();
  const info = await invoke<{ version: string; os: string; arch: string; provider: string; models_dir: string; history_file: string }>("app_info");
  $("#version").textContent = `v${info.version} · ${info.os} ${info.arch}`;
  $("#paths").textContent = `Models: ${info.models_dir} · History: ${info.history_file}`;
  const pbadge = document.querySelector("#provider-badge");
  if (pbadge && info.provider) {
    pbadge.textContent = info.provider.toUpperCase();
    $<HTMLElement>("#provider-badge").hidden = false;
  }
  renderStatus(await invoke<Status>("get_status"));
  loadStats();
  await loadModels();
  loadDevices();

  await listen<Status>("status", (e) => renderStatus(e.payload));
  await listen<number>("level", (e) => {
    if (testing && captureStatus.state === "recording") tryMeter.sample(e.payload);
  });
  await listen<UpdateStatus>("update-status", (e) => renderUpdate(e.payload));
  renderUpdate(await invoke<UpdateStatus>("update_status"));
  await listen<string>("navigate", (e) => show(e.payload));
  await listen<number>("meeting-level", (e) => {
    const fill = document.querySelector<HTMLElement>("#mtg-meter-fill");
    if (fill) fill.style.width = `${Math.min(100, Math.round(Math.sqrt(e.payload * 8) * 100))}%`;
  });
  await listen<{ id: string; done: number; total: number }>("model-progress", (e) => {
    const { id, done, total } = e.payload;
    if (id !== downloading || total <= 0) return;
    packProgress.max = total;
    packProgress.value = Math.min(done, total);
  });
  await listen<string>("model-downloaded", (e) => {
    // Quick Start can install Lite before the requested pack finishes.
    if (e.payload === downloading) { downloading = null; downloadError = lastPackError = ""; }
    void loadModels();
  });
  await listen<string>("model-error", (e) => {
    lastPackError = e.payload;
    finishPackFailure();
  });
  await listen<Meeting>("meeting-updated", (e) => {
    const m = e.payload;
    meetings = [m, ...meetings.filter((x) => x.id !== m.id)];
    if (selectedMeetingId == null) selectedMeetingId = m.id;
    if (document.querySelector("#tab-meetings.active")) renderMeetings();
  });
  await listen("dictation-copy-offer", () => void refreshCopyOffer());
  void refreshCopyOffer();
  await listen<DictationEvent>("dictation", (e) => {
    if (!e.payload.to_focused_app) {
      showTryResult(e.payload.error || e.payload.entry.text || "No speech detected. Try speaking a little closer to the microphone.", e.payload.entry.raw);
    }
    loadStats();
    if (document.querySelector("#tab-history.active")) loadHistory();
  });
}
boot();
