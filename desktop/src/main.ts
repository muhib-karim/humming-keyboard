import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { describeCapture } from "./overlay-model";
import { makeDotScope } from "./dot-scope";
import { mountQuickPalette, type PaletteItem } from "./quick-palette";
import { playSoundCue } from "./sound-cues";
import { banglaTransliterateJs } from "./humming-core-bridge";
import { applyTheme, initTheme, saveTheme, type ThemePreference } from "./theme";
import { catchupDigestFallback, filterSegmentsBySpeaker, isGenericMeetingTitle, suggestMeetingTitle, type SpeakerFilter } from "./meeting-helpers";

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
  insert_method: string; restore_clipboard: boolean; paste_delay_ms: number; trailing_space: boolean;
  input_device: string; meeting_device: string; meeting_system_device: string; whisper_mode: boolean; live_preview: boolean;
  show_overlay: boolean; launch_at_login: boolean; history_enabled: boolean; history_limit: number; max_seconds: number;
  quick_start?: boolean; auto_update: boolean; llm_provider: string; llm_endpoint: string; llm_model: string;
  llm_api_key: string; llm_polish_dictation: boolean; local_api_enabled: boolean; local_api_port: number;
  local_api_token: string; dev_vocab_pack: boolean; vocab_fuzzy_threshold: number; noise_suppression: boolean;
  model_unload_mins: number; audio_feedback: boolean; auto_app_profiles?: boolean; schema: number;
};
type UpdateStatus = { state: string; current: string; latest: string | null; notes: string | null; message: string; done: number; total: number; last_checked: number; can_install: boolean };
type Status = { state: string; message: string };
type Model = { id: string; label: string; blurb: string; download_bytes: number; transfer_bytes?: number; disk_bytes: number; ram_mb: number; wer_pct: number | null; language_label?: string; recommended?: boolean; downloaded: boolean; active: boolean };
type Entry = { id: number; ts: number; text: string; raw: string; audio_ms: number; latency_ms: number; model: string; inserted: boolean };
type DictationEvent = { entry: Entry; to_focused_app: boolean; error: string | null };
type WavTranscribeResult = { text: string; raw?: string; audio_ms?: number; latency_ms?: number; model?: string };

const $ = <T extends HTMLElement = HTMLElement>(sel: string) => document.querySelector(sel) as T;
const $$ = <T extends HTMLElement = HTMLElement>(sel: string, root: ParentNode = document) => Array.from(root.querySelectorAll(sel)) as T[];
const onClick = (sel: string, fn: (ev: Event) => unknown) => document.querySelector(sel)?.addEventListener("click", fn);
const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
const isMac = navigator.userAgent.includes("Mac");
const isLinux = !isMac && navigator.userAgent.includes("Linux");
const prettyHotkey = (h: string) => h.replace(/CommandOrControl|CmdOrCtrl/g, isMac ? "Cmd" : "Ctrl").replace(/\bAlt\b/g, isMac ? "Option" : "Alt").replace(/\+/g, " + ");
const mb = (n: number) => `${(n / 1e6).toFixed(0)} MB`;
const fmtSaved = (sec: number) => sec < 60 ? `${sec}s` : sec < 3600 ? `${(sec / 60).toFixed(1)}m` : `${(sec / 3600).toFixed(1)}h`;
const fmtElapsed = (sec: number) => {
  const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), p = (n: number) => String(n).padStart(2, "0");
  return h > 0 ? `${p(h)}:${p(m)}:${p(sec % 60)}` : `${p(m)}:${p(sec % 60)}`;
};
const slugify = (s?: string) => (s || "meeting").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "meeting";
const flash = (btn: HTMLButtonElement, label: string, restore = btn.textContent || "", ms = 1400) => {
  btn.textContent = label;
  window.setTimeout(() => { btn.textContent = restore; }, ms);
};
const copyText = (text: string) => invoke("copy_text", { text }).catch(() => navigator.clipboard?.writeText(text));
function downloadText(filename: string, text: string, mime: string) {
  const a = Object.assign(document.createElement("a"), { href: URL.createObjectURL(new Blob([text], { type: mime })), download: filename });
  a.click();
  URL.revokeObjectURL(a.href);
}
async function savePatch(patch: Partial<Settings>) {
  settings = await invoke<Settings>("save_settings", { settings: { ...settings, ...patch } });
  return settings;
}
function bindDelegate(containerSel: string, handler: (target: HTMLElement) => unknown) {
  $(containerSel).addEventListener("click", (ev) => {
    const btn = (ev.target as HTMLElement).closest<HTMLElement>("button");
    if (btn) void handler(btn);
  });
}

let settings: Settings, history: Entry[] = [], meetings: Meeting[] = [], modelsCache: Model[] = [];
let selectedMeetingId: number | null = null, recordingMeetingId: number | null = null;
let speakerFilter: SpeakerFilter = "all", liveCatchup: { meetingId: number; text: string } | null = null;
let downloading: string | null = null, downloadError = "", lastPackError = "";
let testing = false, tryPending = false, wavPending = false, bootCompleted = false;
let captureStatus: Status = { state: "loading", message: "Starting Humming…" };

async function loadStats() {
  const st = await invoke<UsageStats>("get_usage_stats");
  if (!st) return;
  $("#stat-words").textContent = st.total_words.toLocaleString();
  $("#stat-wpm").textContent = String(st.avg_wpm);
  $("#stat-saved").textContent = fmtSaved(st.time_saved_secs);
  $("#stat-lat").textContent = st.median_latency_ms > 0 ? `${st.median_latency_ms} ms` : "—";
}

function show(tab: string) {
  $$<HTMLButtonElement>("nav.side button[data-tab]").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
  $$(".tab").forEach((s) => s.classList.toggle("active", s.id === `tab-${tab}`));
  if (tab === "history") void loadHistory();
  if (tab === "meetings") void loadMeetings();
}
$$<HTMLButtonElement>("nav.side button[data-tab]").forEach((b) => b.addEventListener("click", () => show(b.dataset.tab!)));

const tryScope = makeDotScope($<HTMLCanvasElement>("#try-scope"));
function renderTryActions() {
  const { state } = captureStatus, btn = $<HTMLButtonElement>("#try-btn"), fileBtn = $<HTMLButtonElement>("#try-file-btn");
  const ownRec = state === "recording" && testing;
  const label = ownRec || (tryPending && testing) ? "Stop and transcribe" : "Start talking";
  const labelEl = btn.querySelector<HTMLElement>(".try-btn-label");
  btn.disabled = tryPending || wavPending || !(state === "ready" || state === "error" || ownRec);
  if (labelEl) labelEl.textContent = label;
  else btn.textContent = label;
  if (fileBtn) {
    fileBtn.disabled = wavPending || tryPending || !(state === "ready" || state === "error");
    fileBtn.textContent = wavPending ? "Transcribing…" : "Transcribe WAV";
  }
  const processing = wavPending || (state === "transcribing" && testing);
  $("#try-workspace").dataset.capture = wavPending ? "transcribing" : ownRec ? "recording" : state === "recording" ? "external" : state;
  tryScope.setMode(ownRec ? "recording" : processing ? "processing" : "idle");
}

function renderStatus(s: Status) {
  const prevState = captureStatus.state;
  captureStatus = s;
  if (bootCompleted && prevState !== s.state && settings?.audio_feedback) {
    if (prevState === "transcribing" && s.state === "ready") playSoundCue("done", true);
    else if (prevState === "recording" && s.state === "ready") playSoundCue("cancel", true);
    else if (s.state === "error") playSoundCue("error", true);
  }
  const label = s.state === "no_model" ? "Setup needed" : describeCapture(s, "dictate").label, pill = $("#status-pill");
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
const recoveryPanel = $("#dictation-recovery"), recoveryCopy = $<HTMLButtonElement>("#dictation-recovery-copy"), recoveryFeedback = $("#dictation-recovery-feedback");
let recoveryId: number | null = null, recoveryTimer: number | undefined, recoveryFetch = 0;

function hideCopyOffer() { clearTimeout(recoveryTimer); recoveryId = null; recoveryPanel.hidden = true; recoveryFeedback.textContent = ""; }
async function refreshCopyOffer() {
  const fetchId = ++recoveryFetch, offer = await invoke<[number, number] | null>("dictation_copy_offer").catch(() => null);
  if (fetchId !== recoveryFetch) return;
  hideCopyOffer();
  if (!offer || offer[1] <= 0) return;
  const [id, remainingMs] = offer;
  recoveryId = id; recoveryCopy.disabled = false; recoveryPanel.hidden = false;
  recoveryTimer = window.setTimeout(() => { if (recoveryId === id) hideCopyOffer(); void invoke("dismiss_dictation_copy_offer", { id }).catch(() => {}); }, remainingMs);
}
recoveryCopy.addEventListener("click", async () => {
  const id = recoveryId;
  if (id === null || recoveryCopy.disabled) return;
  recoveryCopy.disabled = true; recoveryFeedback.textContent = "";
  try {
    await invoke("copy_unconfirmed_dictation", { id });
    if (recoveryId !== id) return;
    recoveryFeedback.textContent = "Copied to your system clipboard.";
    clearTimeout(recoveryTimer);
    recoveryTimer = window.setTimeout(() => { if (recoveryId === id) hideCopyOffer(); }, 2200);
  } catch {
    if (recoveryId !== id) return;
    recoveryCopy.disabled = false;
    recoveryFeedback.textContent = "Couldn't copy. If the offer is still active, you can try again.";
  }
});
onClick("#dictation-recovery-dismiss", () => {
  if (recoveryId === null) return;
  const id = recoveryId; recoveryFetch += 1; hideCopyOffer();
  void invoke("dismiss_dictation_copy_offer", { id }).catch(() => {});
});

// ---------------- models ----------------
const packDownload = $<HTMLButtonElement>("#speech-pack-download"), packProgress = $<HTMLProgressElement>("#speech-pack-progress");
const packLanguage = (m: Model) => m.language_label ?? (m.id === "multi" ? "English + 24 European languages" : "English");
const modelTransferBytes = (m: Model) => m.transfer_bytes ?? m.download_bytes;
const recommendedModel = (models: Model[]) => models.find((m) => m.recommended) ?? models.find((m) => m.id === "fast");

function renderSpeechPack(models: Model[]) {
  const installed = models.find((m) => m.active && m.downloaded) ?? [...models].reverse().find((m) => m.downloaded);
  const rec = recommendedModel(models);
  $("#speech-language").textContent = installed ? packLanguage(installed) : "English · Recommended";
  $("#speech-pack-status").textContent = downloadError || (downloading
    ? (installed ? "Downloading another pack. Your installed pack is still available." : "Downloading the language pack…")
    : installed ? "Installed on this computer." : rec ? `One-time ${mb(modelTransferBytes(rec))} download.` : "No language packs available.");
  packDownload.hidden = !rec || !!installed; packDownload.disabled = !!downloading;
  packDownload.textContent = downloading ? "Downloading…" : "Download English";
  packProgress.hidden = !downloading;
}
function finishPackFailure() {
  if (!downloading || !lastPackError || captureStatus.state !== "error" || captureStatus.message !== lastPackError) return;
  downloading = null; downloadError = "Couldn't download the language pack. Check your connection and try again.";
  $("#speech-setup-link").hidden = false; void loadModels();
}
async function startPackDownload(id: string) {
  if (downloading) return;
  downloading = id; downloadError = lastPackError = ""; packProgress.removeAttribute("value");
  try { await loadModels(); await invoke("download_model", { id }); }
  catch { downloading = null; downloadError = "Couldn't start the download. Please try again."; await loadModels(); }
}
packDownload.addEventListener("click", () => void startPackDownload(recommendedModel(modelsCache)?.id ?? "fast"));

async function loadModels() {
  const models = await invoke<Model[]>("list_models");
  modelsCache = models;
  renderSpeechPack(models);
  $("#model-list").innerHTML = models.map((m) => `
    <div class="model ${m.active ? "active" : ""}">
      <div><b>${esc(m.label)}</b>${m.recommended ? ` <span class="pill">Recommended</span>` : ""} <span class="muted">${packLanguage(m)} &middot; ${mb(modelTransferBytes(m))} download &middot; ${m.wer_pct == null ? "word error rate not measured" : `${m.wer_pct}% word error rate`} &middot; ~${m.ram_mb} MB RAM</span><br/><span class="muted small">${esc(m.blurb)}</span></div>
      <div class="row">${m.downloaded ? (m.active ? `<span class="pill ready">selected</span>` : `<button data-use="${m.id}" aria-label="Use ${esc(m.label)}">Use</button>`) + ` <button class="link" data-del="${m.id}" aria-label="Delete ${esc(m.label)}">Delete</button>` : `<button data-get="${m.id}" aria-label="Download ${esc(m.label)}" ${downloading ? "disabled" : ""}>${m.id === downloading ? "Downloading…" : "Download"}</button>`}</div>
    </div>`).join("");
}
bindDelegate("#model-list", async (b) => {
  if (b.dataset.get) return startPackDownload(b.dataset.get);
  if (b.dataset.use) { await savePatch({ model: b.dataset.use }); fillSettings(); return loadModels(); }
  if (b.dataset.del && confirm("Delete this model from disk?")) { await invoke("delete_model", { id: b.dataset.del }); return loadModels(); }
});

// ---------------- try it ----------------
function showTryResult(text: string, raw = "") {
  $("#try-empty").hidden = Boolean(text); $("#try-out").textContent = text; $("#try-raw").textContent = raw;
  const src = $<HTMLDetailsElement>("#try-source"); src.hidden = !raw;
  if (!raw) src.open = false;
}
onClick("#try-btn", async () => {
  if (tryPending) return;
  tryPending = true;
  const stopping = testing;
  if (!stopping) { testing = true; showTryResult(""); }
  renderTryActions();
  try { await invoke(stopping ? "test_stop" : "test_start"); renderStatus(await invoke<Status>("get_status")); }
  catch (e) { testing = false; showTryResult(String(e)); }
  finally { tryPending = false; renderTryActions(); }
});
const tryFileBtn = document.querySelector<HTMLButtonElement>("#try-file-btn"), tryFileIn = document.querySelector<HTMLInputElement>("#try-file-in");
if (tryFileBtn && tryFileIn) {
  tryFileBtn.addEventListener("click", () => { if (!wavPending && !tryPending && !tryFileBtn.disabled) tryFileIn.click(); });
  tryFileIn.addEventListener("change", async () => {
    const file = tryFileIn.files?.[0];
    if (!file) return;
    wavPending = true; renderTryActions();
    const msgEl = $("#status-msg");
    if (msgEl) msgEl.textContent = `Transcribing ${file.name}…`;
    try {
      const res = await invoke<WavTranscribeResult | null>("transcribe_wav_bytes", { bytes: Array.from(new Uint8Array(await file.arrayBuffer())), clean: settings.clean_mode });
      showTryResult(res?.text?.trim() || "No speech detected in WAV file.", res?.raw?.trim() || "");
      const timing = typeof res?.audio_ms === "number" && typeof res?.latency_ms === "number" ? ` (${(res.audio_ms / 1000).toFixed(1)} s audio in ${res.latency_ms} ms)` : "";
      if (msgEl) msgEl.textContent = `Transcribed ${file.name}${timing}.`;
      void loadStats();
      if ($("#tab-history.active")) void loadHistory();
    } catch (e) { if (msgEl) msgEl.textContent = `WAV transcription failed: ${String(e)}`; }
    finally { tryFileIn.value = ""; wavPending = false; renderTryActions(); }
  });
}

// ---------------- history ----------------
async function loadHistory() { history = await invoke<Entry[]>("get_history"); renderHistory(); }
const filteredHistory = () => { const q = $<HTMLInputElement>("#hist-search").value.trim().toLowerCase(); return q ? history.filter((h) => h.text.toLowerCase().includes(q)) : history; };
function renderHistory() {
  const rows = filteredHistory();
  $("#hist-count").textContent = `${history.length} dictation${history.length === 1 ? "" : "s"} kept on this computer`;
  $("#hist-list").innerHTML = rows.map((h) => `
    <li>
      <div class="meta">${new Date(h.ts).toLocaleString()} &middot; ${(h.audio_ms / 1000).toFixed(1)} s audio &middot; ready in ${(h.latency_ms / 1000).toFixed(2)} s${h.inserted ? "" : " &middot; not pasted"}</div>
      <div class="text">${esc(h.text)}</div>
      <div class="row"><button data-copy="${h.id}">Copy</button><button data-teach="${h.id}">Teach word</button><button class="link" data-rm="${h.id}">Delete</button></div>
    </li>`).join("") || `<li class="muted">Nothing yet. Hold the shortcut and say something.</li>`;
}
bindDelegate("#hist-list", async (b) => {
  const btn = b as HTMLButtonElement;
  if (btn.dataset.copy) {
    const h = history.find((x) => x.id === Number(btn.dataset.copy));
    if (h) { await invoke("copy_text", { text: h.text }); flash(btn, "Copied", "Copy", 1200); }
  } else if (btn.dataset.teach) {
    const h = history.find((x) => x.id === Number(btn.dataset.teach));
    if (!h) return;
    const spoken = prompt("Misheard word or phrase (optional — leave blank to only enforce spelling/casing):", "") ?? "";
    const written = prompt("Correct spelling Humming should write:", h.text.split(/\s+/)[0] || "");
    if (!written?.trim()) return;
    await savePatch({ dictionary: [...settings.dictionary, { spoken: spoken.trim(), written: written.trim(), apps: [] }] });
    renderDict(); flash(btn, "Learned", "Teach word", 1500);
  } else if (btn.dataset.rm) {
    await invoke("delete_history", { id: Number(btn.dataset.rm) });
    void loadHistory();
  }
});
$("#hist-search").addEventListener("input", renderHistory);
onClick("#hist-export", async () => {
  const remote = await invoke<string | null>("export_history_markdown").catch(() => null);
  const fallback = ["# Humming Dictation History", "", ...filteredHistory().map((h) => `- **${new Date(h.ts).toLocaleString()}** (${(h.audio_ms / 1000).toFixed(1)}s): ${h.text}`)].join("\n");
  downloadText("humming-history.md", remote?.trim() ? remote : fallback, "text/markdown;charset=utf-8");
});
onClick("#hist-export-json", async () => {
  const remote = await invoke<string | null>("export_history_json").catch(() => null);
  downloadText("humming-history.json", remote?.trim() ? remote : JSON.stringify(history, null, 2), "application/json;charset=utf-8");
});
onClick("#hist-clear", async () => { if (confirm("Delete the whole history?")) { await invoke("clear_history"); void loadHistory(); void loadStats(); } });

// ---------------- dictionary, cleanup, Bangla & tone rules ----------------
function renderDict() {
  $("#dict-list").innerHTML = settings.dictionary.map((d, i) => `
    <li class="row between"><span>${d.spoken ? `"${esc(d.spoken)}" &rarr; ` : ""}<b>${esc(d.written)}</b>${d.apps?.length ? ` <span class="muted small">only in ${esc(d.apps.join(", "))}</span>` : ""}</span>
    <button class="link" data-dict="${i}">Remove</button></li>`).join("") || `<li class="muted">No words yet.</li>`;
}
bindDelegate("#dict-list", async (b) => { if (b.dataset.dict) { await savePatch({ dictionary: settings.dictionary.filter((_, i) => i !== Number(b.dataset.dict)) }); renderDict(); } });
$("#dict-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const written = $<HTMLInputElement>("#dict-written").value.trim(), spoken = $<HTMLInputElement>("#dict-spoken").value.trim();
  if (!written) return;
  const apps = $<HTMLInputElement>("#dict-apps").value.split(",").map((a) => a.trim()).filter(Boolean);
  await savePatch({ dictionary: [...settings.dictionary, { spoken, written, apps }] });
  ["#dict-apps", "#dict-spoken", "#dict-written"].forEach((s) => { $<HTMLInputElement>(s).value = ""; });
  renderDict();
});
onClick("#clean-btn", async () => { $("#clean-out").textContent = await invoke<string>("preview_cleanup", { text: $<HTMLTextAreaElement>("#clean-in").value }); });

let banglaReqSeq = 0;
const banglaIn = $<HTMLInputElement>("#bangla-in"), banglaOut = $<HTMLOutputElement>("#bangla-out"), banglaBadge = $("#bangla-engine-badge"), banglaCopyBtn = $<HTMLButtonElement>("#bangla-copy");
banglaIn.addEventListener("input", async () => {
  const raw = banglaIn.value, seq = ++banglaReqSeq;
  if (!raw) { banglaOut.textContent = ""; banglaBadge.textContent = "offline"; return; }
  banglaOut.textContent = banglaTransliterateJs(raw); banglaBadge.textContent = "offline · bridge";
  try {
    const nativeOut = await invoke<string>("transliterate_bangla", { text: raw });
    if (seq === banglaReqSeq && typeof nativeOut === "string" && nativeOut.length > 0) {
      banglaOut.textContent = nativeOut; banglaBadge.textContent = "offline · native";
    }
  } catch { /* bridge already rendered */ }
});
banglaCopyBtn.addEventListener("click", async () => {
  const text = banglaOut.textContent?.trim() || "";
  if (text) { await copyText(text); flash(banglaCopyBtn, "Copied", "Copy Bangla"); }
});

function renderTones() {
  const rules = settings.tone_rules ?? [];
  $("#tone-list").innerHTML = rules.map((r, i) => `
    <li class="row between"><span><b>${esc(r.tone)}</b>${r.apps.length ? ` in <span class="muted">${esc(r.apps.join(", "))}</span>` : ` <span class="muted">(all apps)</span>`}${r.instructions ? ` &middot; <span class="muted small">${esc(r.instructions)}</span>` : ""}</span>
    <button class="link" data-tone="${i}">Remove</button></li>`).join("") || `<li class="muted">No tone rules yet. Example: Slack, Discord &rarr; Casual.</li>`;
}
bindDelegate("#tone-list", async (b) => { if (b.dataset.tone) { await savePatch({ tone_rules: (settings.tone_rules ?? []).filter((_, i) => i !== Number(b.dataset.tone)) }); renderTones(); } });
$("#tone-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const apps = $<HTMLInputElement>("#tone-apps").value.split(",").map((a) => a.trim()).filter(Boolean);
  await savePatch({ tone_rules: [...(settings.tone_rules ?? []), { apps, tone: $<HTMLSelectElement>("#tone-style").value, instructions: $<HTMLInputElement>("#tone-inst").value.trim() }] });
  $<HTMLInputElement>("#tone-apps").value = ""; $<HTMLInputElement>("#tone-inst").value = ""; renderTones();
});
onClick("#tone-presets", async () => {
  const starter: ToneRule[] = [{ apps: ["Slack", "Discord"], tone: "casual", instructions: "" }, { apps: ["Mail", "Outlook"], tone: "email", instructions: "Keep sign-offs concise" }, { apps: ["Code", "Terminal"], tone: "code", instructions: "" }];
  const existing = settings.tone_rules ?? [], key = (r: ToneRule) => `${r.apps.join(",").toLowerCase()}:${r.tone}`, seen = new Set(existing.map(key));
  const added = starter.filter((r) => !seen.has(key(r)));
  if (added.length) { await savePatch({ tone_rules: [...existing, ...added] }); renderTones(); }
});
onClick("#dict-export-btn", () => {
  const rows = [["spoken", "written", "apps"], ...settings.dictionary.map((d) => [d.spoken || "", d.written, (d.apps || []).join(";")])];
  downloadText("humming-dictionary.csv", rows.map((r) => r.map((c) => `"${c.replace(/"/g, '""')}"`).join(",")).join("\n"), "text/csv;charset=utf-8");
});
onClick("#dict-import-btn", () => $<HTMLInputElement>("#dict-csv-file").click());
$<HTMLInputElement>("#dict-csv-file").addEventListener("change", async (ev) => {
  const file = (ev.target as HTMLInputElement).files?.[0];
  if (!file) return;
  const added: Dict[] = [];
  for (const rawLine of (await file.text()).split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.toLowerCase().startsWith("spoken,") || line.toLowerCase().startsWith('"spoken"')) continue;
    const cols = line.split(",").map((c) => c.trim().replace(/^"|"$/g, "").replace(/""/g, '"'));
    const spoken = cols.length >= 2 ? cols[0] : "", written = cols.length >= 2 ? cols[1] : cols[0];
    const apps = cols[2] ? cols[2].split(";").map((a) => a.trim()).filter(Boolean) : [];
    if (written) added.push({ spoken, written, apps });
  }
  if (added.length) { await savePatch({ dictionary: [...settings.dictionary, ...added] }); renderDict(); }
  $("#dict-csv-msg").textContent = `Imported ${added.length} entries.`;
  setTimeout(() => { $("#dict-csv-msg").textContent = ""; }, 4000);
});

// ---------------- offline botless meetings ----------------
const upsertMeeting = (m: Meeting) => { meetings = [m, ...meetings.filter((x) => x.id !== m.id)]; };
async function loadMeetings() {
  meetings = (await invoke<Meeting[]>("list_meetings")) ?? [];
  recordingMeetingId = (await invoke<number | null>("active_meeting_id")) ?? null;
  if (selectedMeetingId == null || !meetings.some((m) => m.id === selectedMeetingId)) selectedMeetingId = meetings[0]?.id ?? null;
  renderMeetings();
}
function renderMeetings() {
  const rec = recordingMeetingId != null, pill = $("#mtg-pill"), meter = document.querySelector<HTMLElement>("#mtg-meter");
  pill.textContent = rec ? "recording offline · no bot" : "offline · no bot"; pill.className = `pill ${rec ? "recording" : "ready"}`;
  if (meter) meter.hidden = !rec;
  $<HTMLButtonElement>("#mtg-toggle").textContent = rec ? "Stop meeting" : "Start meeting";
  $("#mtg-list").innerHTML = meetings.map((m) => `
    <li><button data-mtg="${m.id}" class="${m.id === selectedMeetingId ? "active" : ""}">
      <span class="mtg-name">${m.id === recordingMeetingId ? "● " : ""}${esc(m.title)}</span>
      <span class="mtg-date">${new Date(m.started_ms).toLocaleDateString()} &middot; ${m.segments.length} segs</span>
    </button></li>`).join("") || `<li class="muted small">No meetings yet.</li>`;
  const cur = meetings.find((m) => m.id === selectedMeetingId) ?? null;
  const notesEl = $<HTMLTextAreaElement>("#mtg-notes"), txEl = $("#mtg-transcript"), sumEl = $("#mtg-summary");
  const autoTitleBtn = $<HTMLButtonElement>("#mtg-autotitle"), catchupPanel = $("#mtg-catchup-panel"), catchupOut = $("#mtg-catchup-out");
  if (!cur) {
    notesEl.value = ""; notesEl.disabled = true; autoTitleBtn.hidden = true; catchupPanel.hidden = true; catchupOut.textContent = "";
    txEl.innerHTML = `<div class="muted small">Start a meeting to record and transcribe locally. Choose your mic and optional system audio loopback (WASAPI on Windows; monitor/BlackHole on Linux/Mac) above.</div>`;
    $("#mtg-seg-count").textContent = "0 segments"; sumEl.textContent = ""; return;
  }
  notesEl.disabled = false; autoTitleBtn.hidden = !isGenericMeetingTitle(cur.title);
  if (document.activeElement !== notesEl) notesEl.value = cur.notes;
  $<HTMLSelectElement>("#mtg-template").value = cur.template || "summary";
  const visible = filterSegmentsBySpeaker(cur.segments, speakerFilter);
  $("#mtg-seg-count").textContent = speakerFilter === "all"
    ? `${cur.segments.length} segment${cur.segments.length === 1 ? "" : "s"}`
    : `${visible.length} of ${cur.segments.length} segment${cur.segments.length === 1 ? "" : "s"}`;
  const emptyTx = cur.segments.length === 0 ? "Listening… transcript chunks land here automatically every 12 seconds." : `No ${speakerFilter === "you" ? "[You]" : "[Remote]"} segments in this meeting yet.`;
  txEl.innerHTML = visible.map((s) => {
    const spk = s.speaker?.trim();
    return `<div class="mtg-seg"><span class="ts">[${fmtElapsed(s.elapsed_s)}]</span>${spk ? `<span class="spk ${spk.toLowerCase() === "you" ? "you" : "remote"}">${esc(spk)}</span>` : ""}${esc(s.text)}</div>`;
  }).join("") || `<div class="muted small">${emptyTx}</div>`;
  catchupPanel.hidden = !(liveCatchup && liveCatchup.meetingId === cur.id);
  catchupOut.textContent = catchupPanel.hidden ? "" : liveCatchup!.text;
  sumEl.textContent = cur.summary || "Click Synthesize to merge your notes and transcript into structured Markdown (uses local Ollama / BYOK AI if configured, or deterministic offline digest).";
}
bindDelegate("#mtg-list", (b) => { if (b.dataset.mtg) { selectedMeetingId = Number(b.dataset.mtg); renderMeetings(); } });
$$<HTMLButtonElement>("[data-speaker-filter]").forEach((btn) => btn.addEventListener("click", () => {
  speakerFilter = (btn.dataset.speakerFilter as SpeakerFilter) || "all";
  $$<HTMLButtonElement>("[data-speaker-filter]").forEach((b) => { b.classList.toggle("active", b === btn); b.setAttribute("aria-pressed", String(b === btn)); });
  renderMeetings();
}));
let notesTimer: number | null = null;
$<HTMLTextAreaElement>("#mtg-notes").addEventListener("input", () => {
  if (selectedMeetingId == null) return;
  const id = selectedMeetingId, notes = $<HTMLTextAreaElement>("#mtg-notes").value;
  $("#mtg-save-state").textContent = "Saving…";
  if (notesTimer != null) window.clearTimeout(notesTimer);
  notesTimer = window.setTimeout(async () => {
    const updated = await invoke<Meeting | null>("update_meeting_notes", { id, title: null, notes });
    if (updated) { meetings = meetings.map((m) => (m.id === updated.id ? updated : m)); $("#mtg-save-state").textContent = "Saved"; }
  }, 400);
});
onClick("#mtg-toggle", async () => {
  try {
    if (recordingMeetingId != null) {
      const m = await invoke<Meeting | null>("stop_meeting");
      recordingMeetingId = null;
      if (m) { upsertMeeting(m); selectedMeetingId = m.id; }
    } else {
      const m = await invoke<Meeting>("start_meeting", {
        title: $<HTMLInputElement>("#mtg-title").value.trim(),
        device: $<HTMLSelectElement>("#mtg-device").value || null,
        systemDevice: document.querySelector<HTMLSelectElement>("#mtg-sys-device")?.value || null,
      });
      recordingMeetingId = selectedMeetingId = m.id; upsertMeeting(m); $<HTMLInputElement>("#mtg-title").value = "";
    }
    renderMeetings();
  } catch (e) { alert(String(e)); }
});
onClick("#mtg-synth", async () => {
  if (selectedMeetingId == null) return;
  const btn = $<HTMLButtonElement>("#mtg-synth");
  btn.disabled = true; btn.textContent = "Synthesizing…";
  try {
    const updated = await invoke<Meeting>("synthesize_meeting", { id: selectedMeetingId, template: $<HTMLSelectElement>("#mtg-template").value });
    meetings = meetings.map((m) => (m.id === updated.id ? updated : m)); renderMeetings();
  } catch (e) { alert(String(e)); } finally { btn.disabled = false; btn.textContent = "Synthesize"; }
});
onClick("#mtg-catchup", async () => {
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  if (!cur) return;
  const btn = $<HTMLButtonElement>("#mtg-catchup");
  btn.disabled = true; btn.textContent = "Catching up…";
  try {
    const digest = await invoke<string>("catchup_meeting", { id: cur.id, windowMinutes: 10 }).catch(() => "");
    liveCatchup = { meetingId: cur.id, text: digest?.trim() ? digest : catchupDigestFallback(cur, 10) };
    renderMeetings();
  } finally { btn.disabled = false; btn.textContent = "Catch Me Up (last 10m)"; }
});
onClick("#mtg-catchup-copy", async () => {
  const text = $("#mtg-catchup-out").textContent?.trim() || "";
  if (text) { await copyText(text); flash($<HTMLButtonElement>("#mtg-catchup-copy"), "Copied", "Copy"); }
});
onClick("#mtg-catchup-close", () => { liveCatchup = null; renderMeetings(); });
onClick("#mtg-autotitle", async () => {
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  if (!cur) return;
  const btn = $<HTMLButtonElement>("#mtg-autotitle"); btn.disabled = true;
  try {
    const remote = await invoke<string>("suggest_meeting_title", { id: cur.id }).catch(() => "");
    const title = remote?.trim() || suggestMeetingTitle(cur);
    if (!title || isGenericMeetingTitle(title)) { $("#mtg-save-state").textContent = "Add notes or transcript first"; return; }
    const updated = await invoke<Meeting | null>("update_meeting_notes", { id: cur.id, title, notes: cur.notes });
    if (updated) { meetings = meetings.map((m) => (m.id === updated.id ? updated : m)); $("#mtg-save-state").textContent = "Title updated"; renderMeetings(); }
  } finally { btn.disabled = false; }
});
onClick("#mtg-export", async () => {
  if (selectedMeetingId == null) return;
  await invoke("copy_text", { text: await invoke<string>("export_meeting_markdown", { id: selectedMeetingId }) });
  flash($<HTMLButtonElement>("#mtg-export"), "Copied Markdown", "Copy Markdown", 1500);
});
onClick("#mtg-download", async () => {
  if (selectedMeetingId == null) return;
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  downloadText(`${slugify(cur?.title)}.md`, await invoke<string>("export_meeting_markdown", { id: selectedMeetingId }), "text/markdown;charset=utf-8");
});
onClick("#mtg-download-json", async () => {
  const cur = meetings.find((m) => m.id === selectedMeetingId);
  if (!cur) return;
  const remote = await invoke<string>("export_meeting_json", { id: cur.id }).catch(() => "");
  downloadText(`${slugify(cur.title)}.json`, remote?.trim() ? remote : JSON.stringify(cur, null, 2), "application/json;charset=utf-8");
});
onClick("#mtg-del", async () => {
  if (selectedMeetingId != null && confirm("Delete this meeting?")) { await invoke("delete_meeting", { id: selectedMeetingId }); selectedMeetingId = null; void loadMeetings(); }
});
$("#mtg-ask-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const q = $<HTMLInputElement>("#mtg-ask-q").value.trim();
  if (!q) return;
  const btn = $<HTMLButtonElement>("#mtg-ask-btn"), out = $("#mtg-ask-out");
  btn.disabled = true; btn.textContent = "Searching…"; out.hidden = false; out.textContent = "Searching across all saved meetings…";
  try { out.textContent = await invoke<string>("ask_meetings", { query: q }); }
  catch (e) { out.textContent = String(e); }
  finally { btn.disabled = false; btn.textContent = "Ask"; }
});

// ---------------- settings ----------------
const form = $<HTMLFormElement>("#settings-form");
function fillSettings() {
  for (const el of Array.from(form.elements) as HTMLInputElement[]) {
    const k = el.name as keyof Settings;
    if (!k || !(k in settings)) { if (k && el.type === "checkbox") el.checked = false; continue; }
    if (el.type === "checkbox") el.checked = Boolean(settings[k]);
    else el.value = String(settings[k]);
  }
  const hk = prettyHotkey(settings.hotkey), cmd = settings.command_hotkey ? prettyHotkey(settings.command_hotkey) : "off";
  $("#hk-hint").textContent = hk; $("#cmd-hk-hint").textContent = cmd; $("#command-shortcut").hidden = !settings.command_hotkey;
  const setText = (sel: string, txt: string) => { const el = document.querySelector(sel); if (el) el.textContent = txt; };
  setText("#kbd-hotkey", hk || "off"); setText("#kbd-cmd-hotkey", cmd);
  setText("#kbd-repaste-hotkey", settings.repaste_hotkey ? prettyHotkey(settings.repaste_hotkey) : "off");
  const tokView = document.querySelector<HTMLInputElement>("#api-token-view");
  if (tokView) tokView.value = settings.local_api_token || "";
  renderDict(); renderTones();
}
async function loadDevices() {
  const [devices, loopbacks] = await Promise.all([invoke<string[]>("list_input_devices"), invoke<string[]>("list_loopback_devices").catch(() => [] as string[])]);
  const opts = `<option value="">System default</option>` + devices.map((d) => `<option>${esc(d)}</option>`).join("");
  const sel = form.elements.namedItem("input_device") as HTMLSelectElement; sel.innerHTML = opts; sel.value = settings.input_device;
  const mtgSel = document.querySelector<HTMLSelectElement>("#mtg-device");
  if (mtgSel) {
    mtgSel.innerHTML = opts; mtgSel.value = settings.meeting_device || "";
    mtgSel.onchange = () => { void savePatch({ meeting_device: mtgSel.value }); };
  }
  const sysSel = document.querySelector<HTMLSelectElement>("#mtg-sys-device");
  if (sysSel) {
    sysSel.innerHTML = `<option value="">System audio: Off (mic only)</option>` + [...new Set([...(loopbacks || []), ...devices])].map((d) => `<option>${esc(d)}</option>`).join("");
    sysSel.value = settings.meeting_system_device || "";
    sysSel.onchange = () => { void savePatch({ meeting_system_device: sysSel.value }); };
  }
}
form.addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const next: Settings = { ...settings, auto_app_profiles: Boolean(settings.auto_app_profiles) };
  const rec = next as unknown as Record<string, unknown>;
  for (const el of Array.from(form.elements) as HTMLInputElement[]) {
    if (el.name && el.name in next) rec[el.name] = el.type === "checkbox" ? el.checked : el.type === "number" ? Number(el.value) : el.value;
  }
  try { settings = await invoke<Settings>("save_settings", { settings: next }); fillSettings(); $("#settings-msg").textContent = "Saved."; }
  catch (e) { $("#settings-msg").textContent = String(e); }
  setTimeout(() => { $("#settings-msg").textContent = ""; }, 4000);
});
let activeHotkeyListener: ((e: KeyboardEvent) => void) | null = null;
onClick("#hk-record", () => {
  const btn = $<HTMLButtonElement>("#hk-record");
  if (activeHotkeyListener) {
    window.removeEventListener("keydown", activeHotkeyListener, true);
    activeHotkeyListener = null;
  }
  btn.textContent = "Press the keys now (Esc to cancel)...";
  const onKey = (e: KeyboardEvent) => {
    e.preventDefault();
    if (e.key === "Escape") {
      btn.textContent = "Record a shortcut";
      window.removeEventListener("keydown", onKey, true);
      activeHotkeyListener = null;
      return;
    }
    if (["Control", "Shift", "Alt", "Meta"].includes(e.key)) return;
    const parts: string[] = [];
    if (e.ctrlKey || e.metaKey) parts.push(isMac && e.metaKey ? "Command" : "Control");
    if (e.altKey) parts.push("Alt");
    if (e.shiftKey) parts.push("Shift");
    parts.push(e.code.replace(/^Key/, "").replace(/^Digit/, ""));
    (form.elements.namedItem("hotkey") as HTMLInputElement).value = parts.join("+");
    btn.textContent = "Record a shortcut";
    window.removeEventListener("keydown", onKey, true);
    activeHotkeyListener = null;
  };
  activeHotkeyListener = onKey;
  window.addEventListener("keydown", onKey, true);
});

function renderTips() {
  const [title, items] = isLinux
    ? ["First run on Linux", ["AppImage: make it executable (<code>chmod +x Humming_*.AppImage</code>) and run it. Debian/Ubuntu: <code>sudo apt install ./Humming_*_amd64.deb</code>.", "Pasting into other apps works on X11 sessions and XWayland apps. On a pure Wayland session auto-paste may not land; every dictation is kept in History, one click to copy.", "Allow the microphone if your desktop asks (PipeWire / PulseAudio)."]]
    : isMac
    ? ["First run on a Mac", ["Allow the microphone when asked.", "Allow Humming in System Settings &rarr; Privacy &amp; Security &rarr; <b>Accessibility</b>, so it can paste for you.", "This test build is unsigned: right-click the app and choose Open the first time."]]
    : ["First run on Windows", ['Allow microphone access in Settings &rarr; Privacy &amp; security &rarr; Microphone ("Let desktop apps access your microphone").', "This test build is unsigned: on the SmartScreen prompt choose More info &rarr; Run anyway.", "Apps running as administrator only accept pasted text from Humming if Humming also runs as administrator."]];
  $("#tips").innerHTML = `<h2>${title}</h2><ul>${items.map((li) => `<li>${li}</li>`).join("")}</ul>`;
}

function renderUpdate(u: UpdateStatus) {
  let msg = u.message || "";
  if (u.state === "downloading" && u.total > 0) msg = `${msg} (${Math.round((100 * u.done) / u.total)}%)`;
  if (u.state === "idle") msg = `Version ${u.current}. Humming checks for updates on its own every few hours.`;
  if (u.state === "up_to_date" && u.last_checked) msg = `${msg} (${u.current}, checked ${new Date(u.last_checked * 1000).toLocaleTimeString()})`;
  $("#upd-msg").textContent = msg;
  $<HTMLButtonElement>("#upd-install").hidden = !(u.state === "available" && u.can_install);
  const busy = ["checking", "downloading", "installing", "restarting"].includes(u.state);
  $<HTMLButtonElement>("#upd-check").disabled = busy; $<HTMLButtonElement>("#upd-install").disabled = busy;
}
onClick("#upd-check", async () => { try { renderUpdate(await invoke<UpdateStatus>("check_for_updates", { install: false })); } catch (e) { $("#upd-msg").textContent = String(e); } });
onClick("#upd-install", async () => { try { renderUpdate(await invoke<UpdateStatus>("check_for_updates", { install: true })); } catch (e) { $("#upd-msg").textContent = String(e); } });
onClick("#llm-test", async () => {
  $("#llm-msg").textContent = "Testing…";
  try { $("#llm-msg").textContent = `OK: "${await invoke<string>("test_llm")}"`; } catch (e) { $("#llm-msg").textContent = String(e); }
});
onClick("#api-copy-mcp", async () => {
  const port = settings.local_api_port || 17831, tok = settings.local_api_token || "<token>";
  await copyText(JSON.stringify({ mcpServers: { humming: { url: `http://127.0.0.1:${port}/mcp`, headers: { Authorization: `Bearer ${tok}` } } } }, null, 2));
  flash($<HTMLButtonElement>("#api-copy-mcp"), "Copied MCP", "Copy MCP config");
});
onClick("#api-copy-stdio-mcp", async () => {
  await copyText(JSON.stringify({ mcpServers: { humming: { command: "humming", args: ["mcp"] } } }, null, 2));
  flash($<HTMLButtonElement>("#api-copy-stdio-mcp"), "Copied stdio", "Copy stdio MCP");
});
onClick("#api-copy-curl", async () => {
  const port = settings.local_api_port || 17831, tok = settings.local_api_token || "<token>";
  await copyText(`curl -sS -X POST http://127.0.0.1:${port}/v1/transcribe -H "Authorization: Bearer ${tok}" --data-binary @clip.wav`);
  flash($<HTMLButtonElement>("#api-copy-curl"), "Copied", "Copy curl");
});
onClick("#api-regen", async () => { try { settings = await invoke<Settings>("regenerate_api_token"); fillSettings(); } catch (e) { alert(String(e)); } });

// ---------------- quick palette (Ctrl/Cmd+K) ----------------
const paletteKbd = document.getElementById("palette-kbd");
if (paletteKbd) paletteKbd.textContent = isMac ? "⌘K" : "Ctrl+K";

let highlightTimer: number | undefined;
let highlightedEl: HTMLElement | null = null;
const settingTargets = new Map<string, HTMLElement>();

function highlightTarget(el: HTMLElement) {
  if (highlightTimer !== undefined) window.clearTimeout(highlightTimer);
  highlightedEl?.classList.remove("palette-highlight");
  highlightedEl = el;
  el.scrollIntoView({ behavior: "smooth", block: "center" });
  el.classList.add("palette-highlight");
  el.querySelector<HTMLElement>("input, select, button")?.focus({ preventScroll: true });
  highlightTimer = window.setTimeout(() => {
    el.classList.remove("palette-highlight");
    if (highlightedEl === el) highlightedEl = null;
  }, 1800);
}

function collectPaletteItems(): PaletteItem[] {
  settingTargets.clear();
  const items: PaletteItem[] = [
    { id: "tab:home", label: "Dictation", category: "Tab", aliases: ["home", "voice", "mic", "try"] },
    { id: "tab:meetings", label: "Meetings", category: "Tab", aliases: ["notepad", "transcript", "catchup"] },
    { id: "tab:history", label: "History", category: "Tab", aliases: ["recent", "log", "export"] },
    { id: "tab:dictionary", label: "Dictionary", category: "Tab", aliases: ["vocab", "tone", "bangla", "avro", "cleanup"] },
    { id: "tab:settings", label: "Settings", category: "Tab", aliases: ["preferences", "hotkeys", "api", "mcp", "updates"] },
    { id: "action:dictate", label: testing ? "Stop Dictation" : "Start Dictation", category: "Action", aliases: ["record", "listen", "talk", "stop"] },
    { id: "action:whisper", label: "Toggle Whisper Mode", category: "Action", hint: settings?.whisper_mode ? "On" : "Off", aliases: ["quiet", "soft voice"] },
    { id: "action:clean", label: "Toggle Clean Mode", category: "Action", hint: settings?.clean_mode ? "On" : "Off", aliases: ["verbatim", "fillers", "cleanup"] },
    { id: "action:cues", label: "Toggle Sound Cues", category: "Action", hint: settings?.audio_feedback ? "On" : "Off", aliases: ["chime", "audio feedback", "beep", "mute"] },
    { id: "action:theme:system", label: "Switch Theme: System", category: "Action", aliases: ["appearance", "auto theme"] },
    { id: "action:theme:light", label: "Switch Theme: Light", category: "Action", aliases: ["appearance", "light mode"] },
    { id: "action:theme:dark", label: "Switch Theme: Dark", category: "Action", aliases: ["appearance", "dark mode"] },
    { id: "action:copy_last", label: "Copy Last Dictation", category: "Action", aliases: ["clipboard", "recent", "repaste"] },
  ];

  for (const m of modelsCache) {
    items.push({
      id: `model:${m.id}`,
      label: `Model: ${m.label}`,
      category: "Model",
      hint: m.active ? "Active" : m.downloaded ? "Switch" : "Download",
      keywords: [packLanguage(m), m.id, "speech model"],
      aliases: [m.label, m.id, m.id === "lite" || m.id === "balanced" ? "moonshine" : "parakeet"],
    });
  }

  $$<HTMLElement>("fieldset .setting-row, fieldset label.check", form).forEach((row, idx) => {
    const raw = row.querySelector(".setting-label > span:first-child")?.textContent ?? row.textContent ?? "";
    const label = raw.trim().replace(/\s+/g, " ").slice(0, 76);
    if (!label) return;
    const legend = row.closest("fieldset")?.querySelector("legend")?.textContent?.trim() ?? "";
    const id = `setting:${row.id || `row-${idx}`}`;
    settingTargets.set(id, row);
    const controlName = row.querySelector<HTMLInputElement | HTMLSelectElement>("[name]")?.name ?? "";
    items.push({
      id,
      label,
      category: "Setting",
      hint: legend || undefined,
      keywords: [legend, controlName.replace(/_/g, " ")].filter(Boolean),
      aliases: [legend].filter(Boolean),
    });
  });

  return items;
}

async function runPaletteItem(item: PaletteItem) {
  if (item.id.startsWith("tab:")) { show(item.id.slice(4)); return; }
  if (item.id.startsWith("setting:")) {
    const target = settingTargets.get(item.id);
    show("settings");
    if (target) window.requestAnimationFrame(() => highlightTarget(target));
    return;
  }
  if (item.id.startsWith("model:")) {
    const modelId = item.id.slice(6);
    const model = modelsCache.find((m) => m.id === modelId);
    if (!model) return;
    if (model.downloaded) {
      await savePatch({ model: model.id });
      fillSettings();
      await loadModels();
    } else {
      show("home");
      const details = document.querySelector<HTMLDetailsElement>(".speech-pack-options");
      if (details) details.open = true;
      highlightTarget($("#model-card"));
    }
    return;
  }
  if (item.id === "action:dictate") {
    show("home");
    const tryBtn = $<HTMLButtonElement>("#try-btn");
    if (!tryBtn.disabled) tryBtn.click();
    return;
  }
  if (item.id === "action:whisper" && settings) { await savePatch({ whisper_mode: !settings.whisper_mode }); fillSettings(); return; }
  if (item.id === "action:clean" && settings) { await savePatch({ clean_mode: !settings.clean_mode }); fillSettings(); return; }
  if (item.id === "action:cues" && settings) { await savePatch({ audio_feedback: !settings.audio_feedback }); fillSettings(); return; }
  if (item.id.startsWith("action:theme:")) {
    const next = item.id.slice(13) as ThemePreference;
    saveTheme(next);
    applyTheme(next);
    return;
  }
  if (item.id === "action:copy_last") {
    const rows = await invoke<Entry[]>("get_history").catch(() => [] as Entry[]);
    if (rows[0]?.text) await copyText(rows[0].text);
  }
}

mountQuickPalette({ getItems: collectPaletteItems, onSelect: (item) => { void runPaletteItem(item); } });

// ---------------- boot ----------------
async function boot() {
  settings = await invoke<Settings>("get_settings"); fillSettings(); renderTips();
  const info = await invoke<{ version: string; os: string; arch: string; provider: string; models_dir: string; history_file: string }>("app_info");
  $("#version").textContent = `v${info.version} · ${info.os} ${info.arch}`;
  $("#paths").textContent = `Models: ${info.models_dir} · History: ${info.history_file}`;
  const pbadge = document.querySelector<HTMLElement>("#provider-badge");
  if (pbadge && info.provider) { pbadge.textContent = info.provider.toUpperCase(); pbadge.hidden = false; }
  renderStatus(await invoke<Status>("get_status"));
  bootCompleted = true;
  void loadStats(); await loadModels(); void loadDevices();

  await listen<Status>("status", (e) => renderStatus(e.payload));
  await listen<Settings>("settings-updated", (e) => { settings = e.payload; fillSettings(); void loadModels(); });
  await listen<number>("level", (e) => { if (testing && captureStatus.state === "recording") tryScope.sample(e.payload); });
  await listen<UpdateStatus>("update-status", (e) => renderUpdate(e.payload));
  renderUpdate(await invoke<UpdateStatus>("update_status"));
  await listen<string>("navigate", (e) => show(e.payload));
  await listen<number>("meeting-level", (e) => {
    const fill = document.querySelector<HTMLElement>("#mtg-meter-fill");
    if (fill) fill.style.width = `${Math.min(100, Math.round(Math.sqrt(e.payload * 8) * 100))}%`;
  });
  await listen<string>("engine-loaded", (e) => {
    if (pbadge && e.payload) { pbadge.textContent = e.payload.toUpperCase(); pbadge.hidden = false; }
  });
  await listen<{ id: string; done: number; total: number }>("model-progress", (e) => {
    if (downloading && (e.payload.id === downloading || e.payload.id === "lite") && e.payload.total > 0) {
      packProgress.max = e.payload.total; packProgress.value = Math.min(e.payload.done, e.payload.total);
    }
  });
  await listen<string>("model-downloaded", (e) => { if (e.payload === downloading) { downloading = null; downloadError = lastPackError = ""; } void loadModels(); });
  await listen<string>("model-error", (e) => { lastPackError = e.payload; finishPackFailure(); });
  await listen<Meeting>("meeting-updated", (e) => {
    upsertMeeting(e.payload);
    if (selectedMeetingId == null) selectedMeetingId = e.payload.id;
    if (document.querySelector("#tab-meetings.active")) renderMeetings();
  });
  await listen("dictation-copy-offer", () => void refreshCopyOffer());
  void refreshCopyOffer();
  await listen<DictationEvent>("dictation", (e) => {
    if (!e.payload.to_focused_app) showTryResult(e.payload.error || e.payload.entry.text || "No speech detected. Try speaking a little closer to the microphone.", e.payload.entry.raw);
    void loadStats();
    if (document.querySelector("#tab-history.active")) void loadHistory();
  });
}
void boot();
