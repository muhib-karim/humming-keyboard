//! Humming desktop shell: global hotkey -> mic -> Parakeet/Moonshine on sherpa-onnx -> cleanup -> focused app.

mod api_dispatch;
mod audio;
pub mod cli;
mod copy_recovery;
mod focus;
mod history;
mod insert;
mod llm;
mod local_api;
mod mcp;
mod meetings;
mod models;
mod settings;
mod stt;
mod text_cleanup;
mod updater;
mod voice_edit;
#[cfg(test)]
mod headless_e2e;
#[cfg(all(test, target_os = "linux"))]
mod native_delivery_e2e;
#[cfg(all(test, any(target_os = "macos", target_os = "windows")))]
mod native_control_fixture;

use api_dispatch::ApiBackend;
use history::{Entry, History};
use serde::Serialize;
use serde_json::{json, Value};
use settings::Settings;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use stt::SherpaEngine;
use tauri::image::Image;
use tauri::menu::{CheckMenuItem, IsMenuItem, Menu, MenuItem, PredefinedMenuItem, Submenu};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, State, WindowEvent};
use tauri_plugin_global_shortcut::{GlobalShortcutExt, ShortcutState};

const TRAY_IDLE: &[u8] = include_bytes!("../icons/tray.png");
const TRAY_REC: &[u8] = include_bytes!("../icons/tray-rec.png");
const DOUBLE_TAP_WINDOW_MS: u64 = 380;
const SHORT_TAP_MS: u64 = 280;

struct LoadedEngine { engine: Arc<SherpaEngine>, key: String }
struct ActiveMeeting { id: u64, started_ms: u64, has_system: bool, stop: Arc<AtomicBool> }

pub struct AppState {
    settings: Mutex<Settings>, settings_path: PathBuf, data_dir: PathBuf, models_dir: PathBuf,
    history: Mutex<History>, copy_recovery: copy_recovery::CopyRecovery,
    meetings: Mutex<meetings::MeetingStore>, active_meeting: Mutex<Option<ActiveMeeting>>,
    meeting_recorder: audio::Recorder, meeting_system_recorder: audio::Recorder, recorder: audio::Recorder,
    engine: Mutex<Option<LoadedEngine>>, status: Mutex<Status>,
    busy: AtomicBool, downloading: AtomicBool, to_focused_app: AtomicBool, command_mode: AtomicBool,
    capture_context: Mutex<Option<Arc<focus::CaptureContext>>>, selection_gate: Arc<focus::SelectionGate>,
    preview_stop: Mutex<Option<Arc<AtomicBool>>>, capture_id: AtomicU64, preview_capture: AtomicU64,
    capture_transition: Mutex<()>, last_insert: Mutex<voice_edit::LastInsert>, last_text: Mutex<Option<String>>,
    local_api: Mutex<Option<local_api::ServerHandle>>, streams: Arc<local_api::StreamStore>,
    smart_trigger: Mutex<SmartTriggerState>, last_used_epoch_ms: AtomicU64, engine_load_lock: Mutex<()>,
}

impl AppState {
    fn settings_snap(&self) -> Settings { self.settings.lock().map(|g| g.clone()).unwrap_or_default() }
    fn status_snap(&self) -> Status { self.status.lock().map(|g| g.clone()).unwrap_or(Status { state: "error".into(), message: String::new() }) }
    fn loaded_engine(&self) -> Option<(Arc<SherpaEngine>, String)> {
        self.engine.lock().ok().and_then(|g| g.as_ref().map(|e| (e.engine.clone(), e.engine.model_id.to_string())))
    }
    fn loaded_info(&self) -> (Option<String>, Option<String>) {
        self.engine.lock().ok().and_then(|g| g.as_ref().map(|e| (Some(e.engine.model_id.to_string()), Some(e.engine.active_provider.clone())))).unwrap_or((None, None))
    }
    fn is_capturing(&self) -> bool { self.recorder.is_recording() || self.busy.load(Ordering::SeqCst) }
    fn stop_preview(&self) { if let Ok(mut g) = self.preview_stop.lock() { if let Some(p) = g.take() { p.store(true, Ordering::SeqCst); } } }
    fn stop_api_server(&self) { if let Ok(mut g) = self.local_api.lock() { if let Some(s) = g.take() { s.stop(); } } }
    fn get_meeting_or_err(&self, id: u64) -> Result<meetings::Meeting, String> {
        self.meetings.lock().ok().and_then(|m| m.get(id)).ok_or_else(|| "meeting not found".to_string())
    }
    fn last_dictation_text(&self) -> Option<String> {
        self.last_text.lock().ok().and_then(|g| g.clone()).filter(|t| !t.is_empty())
            .or_else(|| self.history.lock().ok().and_then(|h| h.entries.first().map(|e| e.text.clone())))
    }
    fn touch_engine(&self) { self.last_used_epoch_ms.store(now_ms(), Ordering::SeqCst); }
    fn reset_smart(&self) { if let Ok(mut st) = self.smart_trigger.lock() { st.reset(); } }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum SmartAction { Noop, Start, StartLocked, Stop }

#[derive(Debug, Default)]
struct SmartTriggerState { press_started_ms: Option<u64>, last_short_release_ms: Option<u64>, locked: bool, command_mode: bool }

impl SmartTriggerState {
    fn press(&mut self, now_ms: u64, recording: bool, cmd: bool) -> SmartAction {
        if recording && self.locked { self.locked = false; self.press_started_ms = None; return SmartAction::Stop; }
        if recording { return SmartAction::Noop; }
        let dbl = self.last_short_release_ms.is_some_and(|t| now_ms.saturating_sub(t) <= DOUBLE_TAP_WINDOW_MS);
        self.locked = dbl; self.command_mode = cmd; self.press_started_ms = Some(now_ms);
        if dbl { self.last_short_release_ms = None; SmartAction::StartLocked } else { SmartAction::Start }
    }
    fn release(&mut self, now_ms: u64, recording: bool) -> SmartAction {
        if !recording { self.press_started_ms = None; return SmartAction::Noop; }
        if self.locked { return SmartAction::Noop; }
        let held = now_ms.saturating_sub(self.press_started_ms.take().unwrap_or(now_ms));
        self.last_short_release_ms = (held < SHORT_TAP_MS).then_some(now_ms);
        SmartAction::Stop
    }
    fn reset(&mut self) { *self = Self::default(); }
}

#[derive(Debug, Clone, Serialize, PartialEq)]
pub struct Status { pub state: String, pub message: String }
#[derive(Clone, Serialize)]
struct CaptureStatus { capture_id: u64, #[serde(flatten)] status: Status }
#[derive(Debug, Clone, Serialize)]
struct ModelRow { #[serde(flatten)] info: models::VoiceModel, transfer_bytes: u64, recommended: bool, downloaded: bool, active: bool }
#[derive(Debug, Clone, Serialize)]
struct Progress { id: String, done: u64, total: u64 }
#[derive(Debug, Clone, Serialize)]
struct DictationEvent { entry: Entry, to_focused_app: bool, error: Option<String> }

pub(crate) fn now_ms() -> u64 { SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0) }

fn set_status(app: &AppHandle, state: &str, message: impl Into<String>) {
    let st = Status { state: state.to_string(), message: message.into() };
    if let Some(s) = app.try_state::<AppState>() { if let Ok(mut g) = s.status.lock() { *g = st.clone(); } }
    if let Some(tray) = app.tray_by_id("main") {
        if let Ok(img) = Image::from_bytes(if state == "recording" { TRAY_REC } else { TRAY_IDLE }) { let _ = tray.set_icon(Some(img)); }
        let tip = if st.message.is_empty() { format!("Humming - {}", st.state) } else { format!("Humming - {}", st.message) };
        let _ = tray.set_tooltip(Some(tip));
    }
    let _ = app.emit("status", st);
}

fn capture_status(app: &AppHandle, capture_id: u64, state: &str, message: impl Into<String>) {
    let message = message.into();
    set_status(app, state, message.clone());
    if capture_id != 0 {
        let _ = app.emit_to("overlay", "capture-status", CaptureStatus { capture_id, status: Status { state: state.into(), message } });
    }
}

fn engine_key(s: &Settings) -> String { format!("{}:{}", s.model, s.stt_provider) }

fn fetch_model(app: &AppHandle, dir: &std::path::Path, info: &'static models::VoiceModel) -> Result<(), String> {
    let (progress_app, pid) = (app.clone(), info.id.to_string());
    set_status(app, "loading", format!("Downloading the {} model", info.label));
    models::download(dir, info, move |done, total| { let _ = progress_app.emit("model-progress", Progress { id: pid.clone(), done, total }); })
}

fn has_usable_model(app: &AppHandle) -> bool {
    let state = app.state::<AppState>();
    models::usable(&state.settings_snap().model, |m| models::is_downloaded(&state.models_dir, m)).is_some()
}

fn install_engine(state: &AppState, info: &'static models::VoiceModel, provider: &str, warmup: bool) -> Result<Arc<SherpaEngine>, String> {
    let loaded = SherpaEngine::load_with_provider(&state.models_dir, info, provider)
        .map_err(|e| format!("Could not load the speech model: {e}"))?;
    if warmup { loaded.warmup(); }
    let arc = Arc::new(loaded);
    if let Ok(mut g) = state.engine.lock() { *g = Some(LoadedEngine { engine: arc.clone(), key: format!("{}:{}", info.id, provider) }); }
    state.touch_engine();
    Ok(arc)
}

fn ensure_engine_sync(app: &AppHandle) -> Result<(Arc<SherpaEngine>, String), String> {
    let state = app.state::<AppState>();
    if let Some(pair) = state.loaded_engine() { state.touch_engine(); return Ok(pair); }
    let _guard = state.engine_load_lock.lock().map_err(|_| "engine lock poisoned".to_string())?;
    if let Some(pair) = state.loaded_engine() { state.touch_engine(); return Ok(pair); }
    let s = state.settings_snap();
    let info = models::usable(&s.model, |m| models::is_downloaded(&state.models_dir, m)).ok_or("Download a speech model first")?;
    if !state.is_capturing() { set_status(app, "loading", format!("Waking {} model", info.label)); }
    let arc = install_engine(&state, info, &s.stt_provider, false)?;
    let _ = app.emit("engine-loaded", arc.active_provider.clone());
    if !state.is_capturing() { set_status(app, "ready", ""); }
    Ok((arc, info.id.to_string()))
}

fn start_idle_unloader(app: AppHandle) {
    let _ = std::thread::Builder::new().name("humming-idle-unloader".into()).spawn(move || loop {
        std::thread::sleep(Duration::from_secs(30));
        let state = app.state::<AppState>();
        let mins = state.settings_snap().model_unload_mins;
        if mins == 0 || state.is_capturing() || state.active_meeting.lock().map(|g| g.is_some()).unwrap_or(false) { continue; }
        let last = state.last_used_epoch_ms.load(Ordering::SeqCst);
        if last > 0 && now_ms().saturating_sub(last) >= (mins as u64) * 60_000 {
            if state.engine.lock().ok().map(|mut g| g.take().is_some()).unwrap_or(false) {
                set_status(&app, "ready", "Model paused in standby to save memory");
            }
        }
    });
}

fn load_engine(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        let state = app.state::<AppState>();
        let Ok(_guard) = state.engine_load_lock.lock() else { return };
        let s = state.settings_snap();
        let Some(picked) = models::find(&s.model) else { return };
        let Some(info) = models::usable(&s.model, |m| models::is_downloaded(&state.models_dir, m)) else {
            if let Ok(mut g) = state.engine.lock() { *g = None; }
            if !state.is_capturing() { set_status(&app, "no_model", format!("Download the {} model to start", picked.label)); }
            return;
        };
        let key = format!("{}:{}", info.id, s.stt_provider);
        if state.engine.lock().map(|g| g.as_ref().is_some_and(|e| e.key == key)).unwrap_or(false) {
            if !state.is_capturing() { set_status(&app, "ready", ""); }
            return;
        }
        if !state.is_capturing() { set_status(&app, "loading", "Loading the speech model"); }
        if let Ok(mut g) = state.engine.lock() { *g = None; }
        match install_engine(&state, info, &s.stt_provider, true) {
            Ok(arc) => {
                let _ = app.emit("engine-loaded", arc.active_provider.clone());
                if !state.is_capturing() { set_status(&app, "ready", ""); }
            }
            Err(e) => if !state.is_capturing() { set_status(&app, "error", e); },
        }
    });
}

fn prepare_speech(samples: &[f32], rate: u32, noise_supp: bool, whisper: bool) -> (Vec<f32>, bool) {
    let mut pcm = humming_core::dsp::condition_16k_speech(&stt::to_16k(samples, rate), noise_supp);
    let vad = if whisper {
        pcm = audio::apply_whisper_gain(&pcm);
        humming_core::VadConfig { threshold_db: -54.0, min_speech_ms: 90, ..humming_core::VadConfig::default() }
    } else { humming_core::VadConfig::default() };
    let has_speech = !humming_core::vad::speech_ranges(&pcm, stt::SAMPLE_RATE, &vad).is_empty();
    (pcm, has_speech)
}

pub fn finalize_text(raw: &str, s: &Settings) -> String { finalize_text_for(raw, s, None) }
pub fn finalize_text_for(raw: &str, s: &Settings, app: Option<&str>) -> String {
    let (d, t) = text_cleanup::format_utc_date_time(now_ms() / 1000);
    finalize_text_with_context(raw, s, app, &d, &t, None)
}

pub fn finalize_text_with_context(raw: &str, s: &Settings, app: Option<&str>, date_str: &str, time_str: &str, clipboard: Option<&str>) -> String {
    let profile = if s.auto_app_profiles { s.resolve_app_profile(app) } else { text_cleanup::AppProfile::Default };
    let active: Vec<&settings::VocabEntry> = s.dictionary.iter().filter(|d| d.applies_to(app)).collect();
    let shadowed: Vec<String> = s.dictionary.iter().filter(|d| !d.applies_to(app))
        .flat_map(|d| [d.spoken.trim().to_lowercase(), d.written.trim().to_lowercase()]).filter(|x| !x.is_empty()).collect();
    let shadowed_refs: Vec<&str> = shadowed.iter().map(String::as_str).collect();
    let phrases: Vec<humming_core::DictionaryEntry> = active.iter().filter(|d| !d.spoken.trim().is_empty()).map(|d| d.to_core()).collect();
    let all_vocab: Vec<humming_core::DictionaryEntry> = active.iter().map(|d| d.to_core()).collect();
    let english = models::english_cleanup(&s.model);
    let replaced = humming_core::vocab::apply_vocab_filtered(
        &humming_core::cleanup::apply_dictionary(raw, &phrases),
        &all_vocab, english && (s.dev_vocab_pack || profile == text_cleanup::AppProfile::Code), s.vocab_fuzzy_threshold, &shadowed_refs,
    );
    let terms: Vec<String> = active.iter().map(|d| d.written.clone()).filter(|w| !w.contains('{') && !w.contains('}')).collect();
    if !english {
        let mut text = text_cleanup::expand_snippets(&text_cleanup::neutral(&replaced, &terms), date_str, time_str, clipboard);
        if s.trailing_space && !text.is_empty() && !text.ends_with('\n') { text.push(' '); }
        return text;
    }
    let opts = if s.clean_mode {
        text_cleanup::Opts { remove_fillers: s.remove_fillers, voice_commands: s.voice_commands, self_corrections: s.self_corrections, strict: s.accuracy_mode, spoken_numbers: true }
    } else { text_cleanup::Opts { remove_fillers: false, voice_commands: s.voice_commands, self_corrections: false, strict: false, spoken_numbers: false } };
    let mut text = text_cleanup::apply(&replaced, &terms, opts);
    let mut is_list = false;
    if s.clean_mode && s.voice_commands { if let Some(l) = text_cleanup::bullet_list(&text) { text = l; is_list = true; } }
    if !is_list && s.clean_mode && s.format_lists { if let Some(l) = humming_core::cleanup::format_spoken_list(&text) { text = l; is_list = true; } }
    let pre = text.clone();
    text = text_cleanup::expand_snippets(&text, date_str, time_str, clipboard);
    if s.clean_mode && !is_list && text != pre { text = text_cleanup::ensure_sentence_end(&text); }
    if profile != text_cleanup::AppProfile::Default { text = text_cleanup::apply_app_profile(&text, profile); }
    if s.trailing_space && !text.is_empty() && !text.ends_with('\n') { text.push(' '); }
    text
}

fn contains_clipboard_var(text: &str) -> bool { text.as_bytes().windows(11).any(|w| w.eq_ignore_ascii_case(b"{clipboard}")) }

fn show_overlay(app: &AppHandle, locked: bool) {
    let Some(w) = app.get_webview_window("overlay") else { return };
    let _ = w.set_ignore_cursor_events(!locked);
    if let Ok(Some(m)) = w.primary_monitor() {
        let sc = m.scale_factor();
        let (ww, wh) = ((360.0 * sc) as i32, (88.0 * sc) as i32);
        let _ = w.set_position(tauri::PhysicalPosition::new(m.position().x + (m.size().width as i32 - ww) / 2, m.position().y + m.size().height as i32 - wh - (96.0 * sc) as i32));
    }
    let _ = w.show();
}

fn hide_overlay(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("overlay") {
        let _ = w.set_ignore_cursor_events(true);
        let _ = w.hide();
    }
}

fn show_main(app: &AppHandle, tab: Option<&str>) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.show(); let _ = w.unminimize(); let _ = w.set_focus();
        if let Some(t) = tab { let _ = app.emit_to("main", "navigate", t.to_string()); }
    }
}

fn start_dictation(app: &AppHandle, to_focused_app: bool, command_mode: bool, locked: bool) -> Result<(), String> {
    let state = app.state::<AppState>();
    let _transition = state.capture_transition.lock().map_err(|_| "Dictation is unavailable.".to_string())?;
    if state.is_capturing() { return Ok(()); }
    state.selection_gate.check_idle().map_err(str::to_owned)?;
    if state.engine.lock().map(|g| g.is_none()).unwrap_or(true) {
        if has_usable_model(app) { load_engine(app); }
        else {
            if to_focused_app { show_main(app, Some("home")); }
            return Err(if state.status_snap().state == "loading" { "The speech model is still loading" } else { "Download a speech model first" }.into());
        }
    }
    state.touch_engine();
    let s = state.settings_snap();
    state.to_focused_app.store(to_focused_app, Ordering::SeqCst);
    state.command_mode.store(command_mode, Ordering::SeqCst);
    state.stop_preview();
    let context = Arc::new(focus::CaptureContext::default());
    let mut context_slot = state.capture_context.lock().map_err(|_| "Cannot track the current dictation session.".to_string())?;
    let started = to_focused_app.then(|| {
        let (tx, rx) = std::sync::mpsc::channel();
        let (probe, gate, restore_cb) = (context.clone(), state.selection_gate.clone(), s.restore_clipboard);
        std::thread::spawn(move || {
            probe.observe_app(focus::focused_app());
            probe.observe_title(focus::focused_window_title());
            if command_mode && rx.recv().is_ok() { probe.probe_selection(&gate, || insert::grab_selection(restore_cb)); }
        });
        tx
    });
    let capture_id = state.capture_id.fetch_add(1, Ordering::SeqCst) + 1;
    let level_app = app.clone();
    state.recorder.start(&s.input_device, s.max_seconds, move |rms| {
        let _ = level_app.emit("level", rms);
        let _ = level_app.emit_to("overlay", "capture-level", (capture_id, rms));
    }).map_err(|e| { set_status(app, "error", e.clone()); e })?;
    *context_slot = Some(context.clone());
    drop(context_slot);
    if let Some(tx) = started { let _ = tx.send(()); }
    if state.copy_recovery.clear() { let _ = app.emit_to("main", "dictation-copy-offer", ()); }
    state.preview_capture.store(capture_id, Ordering::SeqCst);
    let rec_msg = match (command_mode, locked, s.whisper_mode) {
        (true, true, _) => "Command Mode (locked · tap to stop)",
        (true, false, _) => "Command Mode: speak instruction",
        (false, true, true) => "Whisper listening (locked · tap to stop)",
        (false, true, false) => "Listening (locked · tap to stop)",
        (false, false, true) => "Whisper listening",
        (false, false, false) => "Listening",
    };
    capture_status(app, capture_id, "recording", rec_msg);
    if s.audio_feedback { audio::play_cue(true); }
    if s.show_overlay && to_focused_app { show_overlay(app, locked); }
    if s.live_preview && s.show_overlay && to_focused_app && !command_mode {
        let stop_flag = Arc::new(AtomicBool::new(false));
        if let Ok(mut g) = state.preview_stop.lock() { *g = Some(stop_flag.clone()); }
        let (prev_app, whisper_on) = (app.clone(), s.whisper_mode);
        let _ = std::thread::Builder::new().name("humming-live-preview".into()).spawn(move || {
            let (mut last_emitted, mut last_samples_len, mut last_wall_ms) = (String::new(), 0usize, 0u64);
            while !stop_flag.load(Ordering::SeqCst) {
                for _ in 0..8 {
                    if stop_flag.load(Ordering::SeqCst) { return; }
                    std::thread::sleep(Duration::from_millis(100));
                }
                let st = prev_app.state::<AppState>();
                if st.preview_capture.load(Ordering::SeqCst) != capture_id || st.busy.load(Ordering::SeqCst) || !st.recorder.is_recording() { continue; }
                let Some((samples, rate, wall_ms)) = st.recorder.snapshot_tail(16_000 * 12) else { continue };
                if samples.len() < rate as usize { continue; }
                let capped = samples.len() >= 16_000 * 12 && wall_ms.saturating_sub(last_wall_ms) >= 400;
                if last_samples_len > 0 && samples.len().saturating_sub(last_samples_len) < 6_400 && !capped { continue; }
                last_samples_len = samples.len(); last_wall_ms = wall_ms;
                let Some((engine, loaded_model)) = st.loaded_engine() else { continue };
                let mut snap_s = st.settings_snap();
                let (pcm, has_speech) = prepare_speech(&samples, rate, snap_s.noise_suppression, whisper_on);
                if !has_speech { continue; }
                let Some(raw) = engine.try_transcribe(&pcm) else { continue };
                if raw.trim().is_empty() { continue; }
                snap_s.model = loaded_model; snap_s.trailing_space = false;
                let cleaned = finalize_text_for(&raw, &snap_s, context.app_name()).trim().to_string();
                if stop_flag.load(Ordering::SeqCst) || st.preview_capture.load(Ordering::SeqCst) != capture_id { return; }
                if !cleaned.is_empty() && cleaned != last_emitted {
                    last_emitted = cleaned.clone();
                    let _ = prev_app.emit_to("overlay", "partial-transcript", (capture_id, cleaned));
                }
            }
        });
    }
    Ok(())
}

fn stop_dictation(app: &AppHandle) {
    let state = app.state::<AppState>();
    let Ok(_transition) = state.capture_transition.lock() else { return };
    if let Ok(mut st) = state.smart_trigger.lock() {
        if st.locked { st.reset(); } else { st.press_started_ms = None; st.command_mode = false; }
    }
    let released = Instant::now();
    let capture_id = state.preview_capture.swap(0, Ordering::SeqCst);
    state.stop_preview();
    let context = state.capture_context.lock().ok().and_then(|mut slot| slot.take()).unwrap_or_default();
    context.retire_selection();
    let Some((samples, rate, wall_ms)) = state.recorder.stop() else {
        if capture_id != 0 { hide_overlay(app); capture_status(app, capture_id, "ready", ""); }
        return;
    };
    if state.settings_snap().audio_feedback { audio::play_cue(false); }
    let (to_focused_app, command_mode) = (state.to_focused_app.load(Ordering::SeqCst), state.command_mode.swap(false, Ordering::SeqCst));
    if !has_usable_model(app) { hide_overlay(app); capture_status(app, capture_id, "no_model", "Download a speech model first"); return; }
    if wall_ms < 250 || samples.len() < (rate as usize / 4) { hide_overlay(app); capture_status(app, capture_id, "ready", ""); return; }
    state.busy.store(true, Ordering::SeqCst);
    capture_status(app, capture_id, "transcribing", if command_mode { "Rewriting selection" } else { "Transcribing" });
    let app = app.clone();
    tauri::async_runtime::spawn_blocking(move || {
        let state = app.state::<AppState>();
        let (engine, loaded_model) = match ensure_engine_sync(&app) {
            Ok(pair) => pair,
            Err(msg) => { hide_overlay(&app); capture_status(&app, capture_id, "no_model", msg); state.busy.store(false, Ordering::SeqCst); return; }
        };
        let mut s = state.settings_snap();
        s.model = loaded_model;
        let (pcm, has_speech) = prepare_speech(&samples, rate, s.noise_suppression, s.whisper_mode);
        let audio_ms = pcm.len() as u64 * 1000 / stt::SAMPLE_RATE as u64;
        let raw = if has_speech { engine.transcribe(&pcm) } else { String::new() };
        hide_overlay(&app);
        let (observation, focused, title) = (context.app_observation(), context.app_name().map(str::to_owned), context.window_title());
        let (mut error, mut inserted) = (None, false);

        let text = if command_mode && to_focused_app {
            match llm::rewrite_selection_with_context(&context.selection().unwrap_or_default(), &raw, &s, focused.as_deref(), title) {
                Ok(rewritten) => {
                    match insert::insert(&rewritten, &s.insert_method, s.restore_clipboard, s.paste_delay_ms) {
                        Ok(()) => inserted = true,
                        Err(e) => error = Some(format!("{e}. Couldn't confirm delivery of the rewrite. Check the target app before trying again.")),
                    }
                    if let Ok(mut l) = state.last_insert.lock() { l.forget(); }
                    rewritten
                }
                Err(e) => { error = Some(e); String::new() }
            }
        } else {
            let needs_cb = contains_clipboard_var(&raw) || s.dictionary.iter().any(|d| d.applies_to(focused.as_deref()) && contains_clipboard_var(&d.written));
            let clipboard = needs_cb.then(|| arboard::Clipboard::new().ok().and_then(|mut cb| cb.get_text().ok())).flatten();
            let (date_str, time_str) = text_cleanup::format_utc_date_time(now_ms() / 1000);
            let base = finalize_text_with_context(&raw, &s, focused.as_deref(), &date_str, &time_str, clipboard.as_deref());
            let mut polished = llm::polish_dictation_with_context(&base, &s, focused.as_deref(), title);
            if s.trailing_space && !polished.is_empty() && !polished.ends_with('\n') && !polished.ends_with(' ') { polished.push(' '); }
            if to_focused_app {
                let now = now_ms();
                let mut action = state.last_insert.lock().map(|l| l.plan(&raw, &polished, focused.as_deref(), s.voice_edit, now))
                    .unwrap_or_else(|_| voice_edit::Action::Insert(polished.clone()));
                if matches!(action, voice_edit::Action::Replace { .. }) {
                    let now_app = focus::focused_app();
                    if now_app.is_none() || now_app != focused {
                        action = voice_edit::Action::Nothing;
                        error = Some("Edit not applied: the app changed".to_string());
                        if let Ok(mut l) = state.last_insert.lock() { l.forget(); }
                    }
                }
                let put = |t: &str| insert::insert(t, &s.insert_method, s.restore_clipboard, s.paste_delay_ms);
                let mut insert_app = focused.clone();
                let result = match &action {
                    voice_edit::Action::Insert(t) => { insert_app = focus::focused_app(); Some(focus::ordinary_delivery(observation, insert_app.as_deref(), || put(t))) }
                    voice_edit::Action::Replace { backspaces, text: t } => Some(insert::erase(*backspaces).and_then(|()| if t.is_empty() { Ok(()) } else { put(t) }).map_err(focus::DeliveryFailure::Transport)),
                    voice_edit::Action::Nothing => None,
                };
                match result {
                    Some(Ok(())) => {
                        inserted = true;
                        if let Ok(mut l) = state.last_insert.lock() { l.commit(&action, if insert_app == focused { insert_app.as_deref() } else { None }, now); }
                    }
                    Some(Err(e)) => {
                        let offered = if let voice_edit::Action::Insert(text) = &action { state.copy_recovery.offer(text.clone()) } else { false };
                        error = Some(if offered { format!("{} A copy is available in Humming.", e.message()) } else { e.message() });
                        if offered { let _ = app.emit_to("main", "dictation-copy-offer", ()); }
                        if let Ok(mut l) = state.last_insert.lock() { l.forget(); }
                    }
                    None => {}
                }
            }
            polished
        };
        let entry = Entry { id: 0, ts: now_ms(), text: text.trim_end().to_string(), raw, audio_ms, latency_ms: released.elapsed().as_millis() as u64, model: s.model.clone(), inserted };
        if !entry.text.is_empty() {
            if let Ok(mut lt) = state.last_text.lock() { *lt = Some(entry.text.clone()); }
        }
        let entry = if s.history_enabled && !entry.text.is_empty() { state.history.lock().map(|mut h| h.add(entry.clone(), s.history_limit)).unwrap_or(entry) } else { entry };
        match &error { Some(e) => capture_status(&app, capture_id, "error", e.clone()), None => capture_status(&app, capture_id, "ready", "") }
        let mut view_entry = entry;
        if to_focused_app { view_entry.text.clear(); view_entry.raw.clear(); }
        let _ = app.emit_to("main", "dictation", DictationEvent { entry: view_entry, to_focused_app, error });
        state.busy.store(false, Ordering::SeqCst);
    });
}

fn cancel_dictation(app: &AppHandle) {
    let state = app.state::<AppState>();
    let Ok(_transition) = state.capture_transition.lock() else { return };
    if state.busy.load(Ordering::SeqCst) { return; }
    state.reset_smart();
    let capture_id = state.preview_capture.swap(0, Ordering::SeqCst);
    state.stop_preview();
    state.command_mode.store(false, Ordering::SeqCst);
    if let Ok(mut slot) = state.capture_context.lock() {
        if let Some(ctx) = slot.take() { ctx.retire_selection(); }
    }
    let _ = state.recorder.stop();
    hide_overlay(app);
    if capture_id != 0 { capture_status(app, capture_id, "ready", ""); } else { set_status(app, "ready", ""); }
}

fn on_hotkey(app: &AppHandle, pressed: bool, command_mode: bool) {
    let state = app.state::<AppState>();
    let (mode, recording) = (state.settings_snap().mode, state.recorder.is_recording());
    if mode == "smart" {
        let (action, locked_cmd) = {
            let Ok(mut st) = state.smart_trigger.lock() else { return };
            let act = if pressed { st.press(now_ms(), recording, command_mode) } else { st.release(now_ms(), recording) };
            (act, st.command_mode)
        };
        match action {
            SmartAction::Noop => {}
            SmartAction::Start => if let Err(e) = start_dictation(app, true, command_mode, false) { state.reset_smart(); set_status(app, "error", e); },
            SmartAction::StartLocked => match start_dictation(app, true, locked_cmd, true) {
                Ok(()) => if !state.recorder.is_recording() { state.reset_smart(); },
                Err(e) => { state.reset_smart(); set_status(app, "error", e); }
            },
            SmartAction::Stop => stop_dictation(app),
        }
    } else if mode == "toggle" {
        if pressed { if recording { stop_dictation(app); } else if let Err(e) = start_dictation(app, true, command_mode, false) { set_status(app, "error", e); } }
    } else if pressed {
        if !recording { if let Err(e) = start_dictation(app, true, command_mode, false) { set_status(app, "error", e); } }
    } else if recording { stop_dictation(app); }
}

fn repaste_last(app: &AppHandle) {
    let state = app.state::<AppState>();
    let s = state.settings_snap();
    if let Some(t) = state.last_dictation_text().filter(|t| !t.is_empty()) {
        if let Err(e) = insert::insert(&t, &s.insert_method, s.restore_clipboard, s.paste_delay_ms) {
            set_status(app, "error", format!("{e}. Couldn't confirm re-paste. Check the target app or copy manually from History."));
        }
    }
}

fn register_hotkeys(app: &AppHandle, hotkey: &str, command_hotkey: &str, repaste_hotkey: &str) -> Result<(), String> {
    let gs = app.global_shortcut();
    let _ = gs.unregister_all();
    gs.register(hotkey).map_err(|e| format!("cannot use the shortcut \"{hotkey}\": {e}"))?;
    let (hk, cmd, rp) = (hotkey.trim(), command_hotkey.trim(), repaste_hotkey.trim());
    if !cmd.is_empty() && cmd != hk { gs.register(cmd).map_err(|e| format!("cannot use the Command Mode shortcut \"{cmd}\": {e}"))?; }
    if !rp.is_empty() && rp != hk && rp != cmd { gs.register(rp).map_err(|e| format!("cannot use the Re-paste shortcut \"{rp}\": {e}"))?; }
    Ok(())
}

fn sync_local_api(app: &AppHandle) -> Result<(), String> {
    let state = app.state::<AppState>();
    state.stop_api_server();
    let s = state.settings_snap();
    if !s.local_api_enabled { local_api::remove_discovery_file(&state.data_dir); return Ok(()); }
    let (token, app_handle) = (s.local_api_token.clone(), app.clone());
    let srv = local_api::start(s.local_api_port, move |req| api_dispatch::dispatch_http(&LiveApiBackend(&app_handle), &token, req))?;
    let port = srv.port;
    if let Ok(mut g) = state.local_api.lock() { *g = Some(srv); }
    if let Err(e) = local_api::write_discovery_file(&state.data_dir, port, &s.local_api_token, env!("CARGO_PKG_VERSION")) {
        eprintln!("humming: could not write local-api.json: {e}");
    }
    Ok(())
}

fn transcribe_pcm_16k_helper(app: &AppHandle, samples: Vec<f32>, rate: u32, clean: bool, app_name: Option<&str>) -> Result<Value, (u16, String)> {
    let state = app.state::<AppState>();
    let (engine, loaded_model) = ensure_engine_sync(app).map_err(|e| (503, e))?;
    let mut s = state.settings_snap();
    let t0 = Instant::now();
    let pcm_16k = if rate == stt::SAMPLE_RATE { samples } else { stt::to_16k(&samples, rate) };
    let pcm = humming_core::dsp::condition_16k_speech(&pcm_16k, s.noise_suppression);
    let raw = engine.transcribe(&pcm);
    s.model = loaded_model.clone();
    let text = if clean { llm::polish_dictation(&finalize_text_for(&raw, &s, app_name), &s, app_name).trim_end().to_string() } else { raw.clone() };
    Ok(json!({ "text": text, "raw": raw, "model": loaded_model, "audio_ms": pcm.len() as u64 * 1000 / stt::SAMPLE_RATE as u64, "latency_ms": t0.elapsed().as_millis() as u64 }))
}

fn transcribe_wav_bytes_helper(app: &AppHandle, bytes: &[u8], clean: bool, app_name: Option<&str>) -> Result<Value, (u16, String)> {
    let (pcm, sr) = local_api::parse_wav_bytes(bytes).map_err(|e| (400, e))?;
    transcribe_pcm_16k_helper(app, pcm, sr, clean, app_name)
}

fn transcribe_wav_path_helper(app: &AppHandle, path: &str, clean: bool, app_name: Option<&str>) -> Result<Value, (u16, String)> {
    let bytes = std::fs::read(path).map_err(|e| (400, format!("cannot read wav_path: {e}")))?;
    transcribe_wav_bytes_helper(app, &bytes, clean, app_name)
}

struct LiveApiBackend<'a>(&'a AppHandle);

impl ApiBackend for LiveApiBackend<'_> {
    fn settings(&self) -> Settings { self.0.state::<AppState>().settings_snap() }
    fn meetings_list(&self) -> Vec<meetings::Meeting> { self.0.state::<AppState>().meetings.lock().map(|m| m.items.clone()).unwrap_or_default() }
    fn get_meeting(&self, id: u64) -> Option<meetings::Meeting> { self.0.state::<AppState>().meetings.lock().ok().and_then(|m| m.get(id)) }
    fn search_meetings(&self, query: &str, max_hits: usize) -> Vec<String> { self.0.state::<AppState>().meetings.lock().map(|m| m.search_context(query, max_hits)).unwrap_or_default() }
    fn history_entries(&self) -> Vec<Entry> { self.0.state::<AppState>().history.lock().map(|h| h.entries.clone()).unwrap_or_default() }
    fn health(&self) -> Value {
        let st = self.0.state::<AppState>();
        let (model, provider) = st.loaded_info();
        json!({ "ok": true, "version": env!("CARGO_PKG_VERSION"), "status": st.status_snap().state, "model": model, "provider": provider, "mcp": "/mcp" })
    }
    fn status(&self) -> Value {
        let state = self.0.state::<AppState>();
        let (st, s, (loaded_model, provider)) = (state.status_snap(), state.settings_snap(), state.loaded_info());
        let downloaded: Vec<&str> = models::CATALOG.iter().filter(|m| models::is_downloaded(&state.models_dir, m)).map(|m| m.id).collect();
        json!({
            "version": env!("CARGO_PKG_VERSION"), "status": st.state, "message": st.message,
            "configured_model": s.model, "loaded_model": loaded_model,
            "provider": provider.unwrap_or_else(|| s.stt_provider.clone()),
            "downloaded_models": downloaded, "stats": state.history.lock().map(|h| h.stats()).ok(),
        })
    }
    fn transcribe_wav_path(&self, path: &str, clean: bool, app: Option<&str>) -> Result<Value, (u16, String)> { transcribe_wav_path_helper(self.0, path, clean, app) }
    fn transcribe_wav_bytes(&self, bytes: &[u8], clean: bool, app: Option<&str>) -> Result<Value, (u16, String)> { transcribe_wav_bytes_helper(self.0, bytes, clean, app) }
    fn transcribe_pcm_16k(&self, samples: Vec<f32>, clean: bool, app: Option<&str>) -> Result<Value, (u16, String)> { transcribe_pcm_16k_helper(self.0, samples, stt::SAMPLE_RATE, clean, app) }
    fn streams(&self) -> Option<Arc<local_api::StreamStore>> { Some(self.0.state::<AppState>().streams.clone()) }
    fn stream_partial(&self, id: &str, s: &Settings) -> Option<String> {
        let state = self.0.state::<AppState>();
        let tail = state.streams.snapshot_tail(id, 16_000 * 12).ok()?;
        let (engine, loaded_model) = state.loaded_engine()?;
        let raw = engine.try_transcribe(&humming_core::dsp::condition_16k_speech(&tail, s.noise_suppression))?;
        if raw.trim().is_empty() { return None; }
        let mut s_run = s.clone();
        s_run.model = loaded_model; s_run.trailing_space = false;
        let cleaned = finalize_text_for(&raw, &s_run, None).trim().to_string();
        (!cleaned.is_empty()).then_some(cleaned)
    }
}

fn apply_autostart(app: &AppHandle, on: bool) {
    use tauri_plugin_autostart::ManagerExt;
    let _ = if on { app.autolaunch().enable() } else { app.autolaunch().disable() };
}

#[tauri::command] fn get_settings(state: State<'_, AppState>) -> Settings { state.settings_snap() }
#[tauri::command]
fn save_settings(app: AppHandle, state: State<'_, AppState>, settings: Settings) -> Result<Settings, String> {
    let mut new = settings.sanitized();
    if new.local_api_enabled && new.local_api_token.trim().is_empty() { new.local_api_token = local_api::generate_token(); }
    let old = state.settings_snap();
    if (new.hotkey.as_str(), new.command_hotkey.as_str(), new.repaste_hotkey.as_str()) != (old.hotkey.as_str(), old.command_hotkey.as_str(), old.repaste_hotkey.as_str()) {
        if let Err(e) = register_hotkeys(&app, &new.hotkey, &new.command_hotkey, &new.repaste_hotkey) {
            let _ = register_hotkeys(&app, &old.hotkey, &old.command_hotkey, &old.repaste_hotkey);
            return Err(e);
        }
    }
    if new.launch_at_login != old.launch_at_login { apply_autostart(&app, new.launch_at_login); }
    new.save(&state.settings_path)?;
    if let Ok(mut g) = state.settings.lock() { *g = new.clone(); }
    if new.mode != old.mode { state.reset_smart(); }
    if new.model != old.model { refresh_tray_menu(&app); }
    if engine_key(&new) != engine_key(&old) { load_engine(&app); }
    if (new.local_api_enabled, new.local_api_port, &new.local_api_token) != (old.local_api_enabled, old.local_api_port, &old.local_api_token) {
        sync_local_api(&app)?;
    }
    Ok(new)
}
#[tauri::command] fn get_status(state: State<'_, AppState>) -> Status { state.status_snap() }
#[tauri::command] fn list_models(state: State<'_, AppState>) -> Vec<ModelRow> {
    let active = state.settings_snap().model;
    let rec = models::recommended().id;
    models::CATALOG.iter().map(|m| ModelRow {
        info: m.clone(), transfer_bytes: m.transfer_bytes(), recommended: m.id == rec,
        downloaded: models::is_downloaded(&state.models_dir, m), active: m.id == active,
    }).collect()
}
#[tauri::command]
fn download_model(app: AppHandle, state: State<'_, AppState>, id: String) -> Result<(), String> {
    let info = models::find(&id).ok_or_else(|| format!("unknown model {id}"))?;
    if state.downloading.swap(true, Ordering::SeqCst) { return Err("a download is already running".into()); }
    let dir = state.models_dir.clone();
    let quick = state.settings_snap().quick_start && info.id != models::LITE.id && !models::CATALOG.iter().any(|m| models::is_downloaded(&dir, m));
    std::thread::spawn(move || {
        if quick {
            match fetch_model(&app, &dir, &models::LITE) {
                Ok(_) => { refresh_tray_menu(&app); let _ = app.emit("model-downloaded", models::LITE.id.to_string()); load_engine(&app); }
                Err(e) => { let _ = app.emit("model-error", e); }
            }
        }
        let r = fetch_model(&app, &dir, info);
        app.state::<AppState>().downloading.store(false, Ordering::SeqCst);
        match r {
            Ok(_) => { refresh_tray_menu(&app); let _ = app.emit("model-downloaded", id); load_engine(&app); }
            Err(e) => { let _ = app.emit("model-error", e.clone()); set_status(&app, "error", e); }
        }
    });
    Ok(())
}
#[tauri::command]
fn delete_model(app: AppHandle, state: State<'_, AppState>, id: String) -> Result<(), String> {
    let info = models::find(&id).ok_or_else(|| format!("unknown model {id}"))?;
    let active = state.settings_snap().model == id;
    if active { if let Ok(mut g) = state.engine.lock() { *g = None; } }
    models::remove(&state.models_dir, info)?;
    refresh_tray_menu(&app);
    if active { load_engine(&app); }
    Ok(())
}
#[tauri::command] fn list_input_devices() -> Vec<String> { audio::input_devices() }
#[tauri::command] fn list_loopback_devices() -> Vec<String> { audio::loopback_devices() }
#[tauri::command] fn get_usage_stats(state: State<'_, AppState>) -> history::UsageStats { state.history.lock().map(|h| h.stats()).unwrap_or_default() }
#[tauri::command] fn get_history(state: State<'_, AppState>) -> Vec<Entry> { state.history.lock().map(|h| h.entries.clone()).unwrap_or_default() }
#[tauri::command] fn delete_history(state: State<'_, AppState>, id: u64) { if let Ok(mut h) = state.history.lock() { h.delete(id); } }
#[tauri::command] fn clear_history(state: State<'_, AppState>) {
    if let Ok(mut h) = state.history.lock() { h.clear(); }
    if let Ok(mut lt) = state.last_text.lock() { *lt = None; }
}
#[tauri::command] fn export_history_markdown(state: State<'_, AppState>) -> String { state.history.lock().map(|h| h.export_markdown()).unwrap_or_else(|_| "# Humming Dictation History\n\n".into()) }
#[tauri::command] fn export_history_json(state: State<'_, AppState>) -> String { state.history.lock().map(|h| h.export_json()).unwrap_or_else(|_| "[]".into()) }
#[tauri::command]
async fn transcribe_wav_bytes(app: AppHandle, bytes: Vec<u8>, clean: Option<bool>, app_name: Option<String>) -> Result<Value, String> {
    let clean = clean.unwrap_or(true);
    tauri::async_runtime::spawn_blocking(move || transcribe_wav_bytes_helper(&app, &bytes, clean, app_name.as_deref()).map_err(|(_, m)| m)).await.map_err(|e| e.to_string())?
}
#[tauri::command] fn dictation_copy_offer(window: tauri::WebviewWindow, state: State<'_, AppState>) -> Option<(u32, u64)> { (window.label() == "main").then(|| state.copy_recovery.available()).flatten() }
#[tauri::command] fn copy_unconfirmed_dictation(window: tauri::WebviewWindow, state: State<'_, AppState>, id: u32) -> Result<(), String> {
    if window.label() != "main" { return Err("Open Dictation in Humming to copy this result.".into()); }
    state.copy_recovery.copy_with(id, insert::copy)
}
#[tauri::command] fn dismiss_dictation_copy_offer(window: tauri::WebviewWindow, state: State<'_, AppState>, id: u32) { if window.label() == "main" { state.copy_recovery.dismiss(id); } }
#[tauri::command] fn copy_text(text: String) -> Result<(), String> { insert::copy(&text) }
#[tauri::command] fn test_start(app: AppHandle) -> Result<(), String> { start_dictation(&app, false, false, false) }
#[tauri::command] fn test_stop(app: AppHandle) { stop_dictation(&app); }
#[tauri::command] fn stop_capture(app: AppHandle) { stop_dictation(&app); }
#[tauri::command] fn cancel_capture(app: AppHandle) { cancel_dictation(&app); }
#[tauri::command] fn preview_cleanup(state: State<'_, AppState>, text: String) -> String { finalize_text(&text, &state.settings_snap()) }
#[tauri::command]
async fn test_llm(state: State<'_, AppState>) -> Result<String, String> {
    let cfg = llm::LlmConfig::from_settings(&state.settings_snap());
    tauri::async_runtime::spawn_blocking(move || llm::chat(&cfg, "Reply with the cleaned sentence only.", "um so this is uh a quick test of local AI polish")).await.map_err(|e| e.to_string())?
}
#[tauri::command]
fn regenerate_api_token(app: AppHandle, state: State<'_, AppState>) -> Result<Settings, String> {
    let mut s = state.settings_snap();
    s.local_api_token = local_api::generate_token();
    s.save(&state.settings_path)?;
    if let Ok(mut g) = state.settings.lock() { *g = s.clone(); }
    if s.local_api_enabled { sync_local_api(&app)?; }
    Ok(s)
}

fn flush_meeting_chunk(app: &AppHandle, meeting_id: u64, started_ms: u64, speaker: &str, samples: Vec<f32>, rate: u32) {
    if samples.len() < (rate as usize / 2) { return; }
    let state = app.state::<AppState>();
    let Ok((engine, loaded_model)) = ensure_engine_sync(app) else { return };
    let mut s = state.settings_snap();
    let (pcm, has_speech) = prepare_speech(&samples, rate, s.noise_suppression, false);
    if !has_speech { return; }
    let raw = engine.transcribe(&pcm);
    if raw.trim().is_empty() { return; }
    s.model = loaded_model; s.trailing_space = false;
    let text = finalize_text(&raw, &s).trim().to_string();
    if text.is_empty() { return; }
    let now = now_ms();
    let seg = meetings::MeetingSegment { ts_ms: now, elapsed_s: now.saturating_sub(started_ms) / 1000, speaker: speaker.to_string(), text };
    if let Some(u) = state.meetings.lock().ok().and_then(|mut m| m.append_segment(meeting_id, seg)) { let _ = app.emit("meeting-updated", u); }
}

#[tauri::command] fn list_meetings(state: State<'_, AppState>) -> Vec<meetings::Meeting> { state.meetings.lock().map(|m| m.items.clone()).unwrap_or_default() }
#[tauri::command] fn active_meeting_id(state: State<'_, AppState>) -> Option<u64> { state.active_meeting.lock().ok().and_then(|g| g.as_ref().map(|a| a.id)) }
#[tauri::command]
fn start_meeting(app: AppHandle, state: State<'_, AppState>, title: String, device: Option<String>, system_device: Option<String>) -> Result<meetings::Meeting, String> {
    if state.active_meeting.lock().map(|g| g.is_some()).unwrap_or(false) { return Err("a meeting is already recording".into()); }
    ensure_engine_sync(&app).map_err(|_| "Download and load a speech model first".to_string())?;
    let s = state.settings_snap();
    let dev = device.filter(|d| !d.trim().is_empty()).or_else(|| (!s.meeting_device.trim().is_empty()).then(|| s.meeting_device.clone())).unwrap_or_else(|| s.input_device.clone());
    let (started_ms, level_app) = (now_ms(), app.clone());
    state.meeting_recorder.start(&dev, 0, move |rms| { let _ = level_app.emit("meeting-level", rms); })?;
    let sys_dev = system_device.filter(|d| !d.trim().is_empty()).or_else(|| (!s.meeting_system_device.trim().is_empty()).then(|| s.meeting_system_device.clone()));
    let has_sys = state.meeting_system_recorder.start_meeting_loopback(sys_dev.as_deref()).map_err(|e| { let _ = state.meeting_recorder.stop(); e })?;
    let meeting = state.meetings.lock().map_err(|_| "meeting store lock poisoned".to_string())?.create(title, started_ms);
    let stop_flag = Arc::new(AtomicBool::new(false));
    if let Ok(mut g) = state.active_meeting.lock() { *g = Some(ActiveMeeting { id: meeting.id, started_ms, has_system: has_sys, stop: stop_flag.clone() }); }
    let (bg_app, mid, mic_speaker) = (app.clone(), meeting.id, if has_sys { "You" } else { "" });
    std::thread::Builder::new().name("humming-meeting-worker".into()).spawn(move || {
        while !stop_flag.load(Ordering::SeqCst) {
            for _ in 0..120 { if stop_flag.load(Ordering::SeqCst) { return; } std::thread::sleep(Duration::from_millis(100)); }
            let st = bg_app.state::<AppState>();
            if let Some((samples, rate, _)) = st.meeting_recorder.drain() { flush_meeting_chunk(&bg_app, mid, started_ms, mic_speaker, samples, rate); }
            if has_sys { if let Some((samples, rate, _)) = st.meeting_system_recorder.drain() { flush_meeting_chunk(&bg_app, mid, started_ms, "Remote", samples, rate); } }
        }
    }).map_err(|e| e.to_string())?;
    let _ = app.emit("meeting-updated", meeting.clone());
    Ok(meeting)
}
#[tauri::command]
async fn stop_meeting(app: AppHandle) -> Result<Option<meetings::Meeting>, String> {
    let Some(active) = app.state::<AppState>().active_meeting.lock().ok().and_then(|mut g| g.take()) else { return Ok(None) };
    active.stop.store(true, Ordering::SeqCst);
    let st = app.state::<AppState>();
    let (tail_mic, tail_sys) = (st.meeting_recorder.stop(), if active.has_system { st.meeting_system_recorder.stop() } else { None });
    let (mic_speaker, app_bg) = (if active.has_system { "You" } else { "" }, app.clone());
    tauri::async_runtime::spawn_blocking(move || {
        if let Some((s, r, _)) = tail_mic { flush_meeting_chunk(&app_bg, active.id, active.started_ms, mic_speaker, s, r); }
        if let Some((s, r, _)) = tail_sys { flush_meeting_chunk(&app_bg, active.id, active.started_ms, "Remote", s, r); }
        let updated = app_bg.state::<AppState>().meetings.lock().ok().and_then(|mut m| m.finish(active.id, now_ms()));
        if let Some(ref m) = updated { let _ = app_bg.emit("meeting-updated", m.clone()); }
        updated
    }).await.map_err(|e| e.to_string())
}
#[tauri::command] fn update_meeting_notes(state: State<'_, AppState>, id: u64, title: Option<String>, notes: String) -> Option<meetings::Meeting> { state.meetings.lock().ok()?.update_notes(id, title, notes) }
#[tauri::command]
async fn synthesize_meeting(app: AppHandle, state: State<'_, AppState>, id: u64, template: String) -> Result<meetings::Meeting, String> {
    let (meeting, cfg, tpl) = (state.get_meeting_or_err(id)?, llm::LlmConfig::from_settings(&state.settings_snap()), template.clone());
    let summary = tauri::async_runtime::spawn_blocking(move || {
        if cfg.is_configured() {
            let tx = meetings::transcript_text(&meeting);
            let user = format!("Meeting title: {}\n\nUser's manual notes:\n{}\n\nTimestamped transcript:\n{}",
                meeting.title, if meeting.notes.trim().is_empty() { "(none)" } else { meeting.notes.trim() }, if tx.is_empty() { "(none)" } else { tx.as_str() });
            llm::chat(&cfg, meetings::synthesis_prompt(&tpl), &user).unwrap_or_else(|_| meetings::offline_digest(&meeting, &tpl))
        } else { meetings::offline_digest(&meeting, &tpl) }
    }).await.map_err(|e| e.to_string())?;
    let updated = app.state::<AppState>().meetings.lock().map_err(|_| "meeting store lock poisoned".to_string())?.set_summary(id, template, summary).ok_or_else(|| "meeting not found".to_string())?;
    let _ = app.emit("meeting-updated", updated.clone());
    Ok(updated)
}
#[tauri::command] fn export_meeting_markdown(state: State<'_, AppState>, id: u64) -> Result<String, String> { Ok(meetings::to_markdown(&state.get_meeting_or_err(id)?)) }
#[tauri::command] fn export_meeting_json(state: State<'_, AppState>, id: u64) -> Result<String, String> { serde_json::to_string_pretty(&state.get_meeting_or_err(id)?).map_err(|e| e.to_string()) }
#[tauri::command] fn catchup_meeting(state: State<'_, AppState>, id: u64, window_minutes: Option<u64>) -> Result<String, String> { Ok(meetings::catchup_digest(&state.get_meeting_or_err(id)?, window_minutes.unwrap_or(5))) }
#[tauri::command] fn suggest_meeting_title(state: State<'_, AppState>, id: u64) -> Result<String, String> { Ok(meetings::suggest_title(&state.get_meeting_or_err(id)?)) }
#[tauri::command] fn transliterate_bangla(text: String) -> String { humming_core_fast::bangla::transliterate(&text) }
#[tauri::command] fn autocorrect_suggest(state: State<'_, AppState>, word: String, max_dist: usize, limit: usize) -> Vec<String> {
    local_api::autocorrect_words(&word, max_dist, limit, &state.settings_snap().dictionary.into_iter().map(|d| d.written).collect::<Vec<_>>())
}
#[tauri::command] fn delete_meeting(state: State<'_, AppState>, id: u64) { if let Ok(mut m) = state.meetings.lock() { m.delete(id); } }
#[tauri::command]
async fn ask_meetings(state: State<'_, AppState>, query: String) -> Result<String, String> {
    let q = query.trim().to_string();
    if q.is_empty() { return Err("enter a question or search term".into()); }
    let hits = state.meetings.lock().map(|m| m.search_context(&q, 16)).unwrap_or_default();
    if hits.is_empty() { return Ok("No matching notes or transcript segments found across your saved meetings.".into()); }
    let cfg = llm::LlmConfig::from_settings(&state.settings_snap());
    tauri::async_runtime::spawn_blocking(move || {
        let joined = hits.join("\n");
        if cfg.is_configured() {
            let sys = "Answer the user's question using ONLY the meeting excerpts provided below. Cite the meeting title and timestamp in brackets. If the excerpts do not contain the answer, say so clearly.";
            llm::chat(&cfg, sys, &format!("Question: {q}\n\nMeeting excerpts:\n{joined}")).unwrap_or(joined)
        } else { format!("Matching excerpts (offline search):\n\n{joined}") }
    }).await.map_err(|e| e.to_string())
}
#[tauri::command]
fn app_info(state: State<'_, AppState>) -> Value {
    json!({
        "version": env!("CARGO_PKG_VERSION"), "os": std::env::consts::OS, "arch": std::env::consts::ARCH,
        "provider": state.loaded_info().1.unwrap_or_else(|| "cpu".into()), "models_dir": state.models_dir.display().to_string(),
        "history_file": state.history.lock().map(|h| h.path().display().to_string()).unwrap_or_default(),
        "meetings_file": state.meetings.lock().map(|m| m.path().display().to_string()).unwrap_or_default(),
    })
}
#[tauri::command] fn update_status(app: AppHandle) -> updater::UpdateStatus { updater::status(&app) }
#[tauri::command] async fn check_for_updates(app: AppHandle, install: bool) -> Result<updater::UpdateStatus, String> { Ok(updater::run_once(app, install).await) }

fn build_tray_menu(app: &AppHandle) -> tauri::Result<Menu<tauri::Wry>> {
    let (active_model, downloaded_models) = app.try_state::<AppState>()
        .map(|st| {
            let active = st.settings_snap().model;
            let list: Vec<&'static models::VoiceModel> = models::CATALOG
                .iter()
                .filter(|m| models::is_downloaded(&st.models_dir, m))
                .collect();
            (active, list)
        })
        .unwrap_or_else(|| (String::new(), Vec::new()));

    let model_menu = if downloaded_models.is_empty() {
        let empty = MenuItem::with_id(app, "model:none", "No models downloaded", false, None::<&str>)?;
        Submenu::with_id_and_items(app, "speech_model", "Speech model", true, &[&empty])?
    } else {
        let mut items = Vec::with_capacity(downloaded_models.len());
        for m in downloaded_models {
            items.push(CheckMenuItem::with_id(app, format!("model:{}", m.id), m.label, true, m.id == active_model, None::<&str>)?);
        }
        let refs: Vec<&dyn IsMenuItem<tauri::Wry>> = items.iter().map(|i| i as &dyn IsMenuItem<tauri::Wry>).collect();
        Submenu::with_id_and_items(app, "speech_model", "Speech model", true, &refs)?
    };

    let (open, meetings_item, copy_last, history_item, settings_item, sep, quit) = (
        MenuItem::with_id(app, "open", "Open Humming", true, None::<&str>)?,
        MenuItem::with_id(app, "meetings", "Meeting Notepad", true, None::<&str>)?,
        MenuItem::with_id(app, "copy_last", "Copy last dictation", true, None::<&str>)?,
        MenuItem::with_id(app, "history", "History", true, None::<&str>)?,
        MenuItem::with_id(app, "settings", "Settings", true, None::<&str>)?,
        PredefinedMenuItem::separator(app)?,
        MenuItem::with_id(app, "quit", "Quit Humming", true, None::<&str>)?,
    );
    Menu::with_items(app, &[&open, &meetings_item, &model_menu, &copy_last, &history_item, &settings_item, &sep, &quit])
}

fn refresh_tray_menu(app: &AppHandle) {
    if let Some(tray) = app.tray_by_id("main") {
        if let Ok(menu) = build_tray_menu(app) { let _ = tray.set_menu(Some(menu)); }
    }
}

fn switch_model(app: &AppHandle, model_id: &str) {
    let Some(info) = models::find(model_id) else { return };
    let Some(state) = app.try_state::<AppState>() else { return };
    if !models::is_downloaded(&state.models_dir, info) { return; }
    let mut s = state.settings_snap();
    if s.model == info.id { refresh_tray_menu(app); return; }
    s.model = info.id.to_string();
    let s = s.sanitized();
    if let Err(e) = s.save(&state.settings_path) {
        set_status(app, "error", format!("Could not save model choice: {e}"));
        return;
    }
    if let Ok(mut g) = state.settings.lock() { *g = s.clone(); }
    refresh_tray_menu(app);
    let _ = app.emit_to("main", "settings-updated", s);
    load_engine(app);
}

pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| show_main(app, None)))
        .plugin(tauri_plugin_global_shortcut::Builder::new().with_handler(|app, shortcut, event| {
            let s = app.try_state::<AppState>().map(|st| st.settings_snap()).unwrap_or_default();
            let hit = |hk: &str| !hk.trim().is_empty() && hk.trim().parse::<tauri_plugin_global_shortcut::Shortcut>().ok().as_ref() == Some(shortcut);
            if hit(&s.repaste_hotkey) { if event.state() == ShortcutState::Pressed { repaste_last(app); } return; }
            on_hotkey(app, event.state() == ShortcutState::Pressed, hit(&s.command_hotkey));
        }).build())
        .plugin(tauri_plugin_autostart::init(tauri_plugin_autostart::MacosLauncher::LaunchAgent, Some(vec!["--hidden"])))
        .plugin(tauri_plugin_updater::Builder::new().build())
        .setup(|app| {
            #[cfg(target_os = "macos")]
            app.set_activation_policy(tauri::ActivationPolicy::Accessory);
            let handle = app.handle().clone();
            let (config_dir, data_dir) = (app.path().app_config_dir()?, app.path().app_data_dir()?);
            let settings_path = config_dir.join("settings.json");
            let first_run = !settings_path.exists();
            let mut settings = Settings::load(&settings_path);
            if first_run { settings.model = models::recommended().id.into(); }
            if settings.local_api_enabled && settings.local_api_token.trim().is_empty() {
                settings.local_api_token = local_api::generate_token();
                let _ = settings.save(&settings_path);
            }
            let models_dir = std::env::var_os("HUMMING_MODELS_DIR").filter(|d| !d.is_empty()).map(PathBuf::from).unwrap_or_else(|| data_dir.join("models"));
            app.manage(AppState {
                settings: Mutex::new(settings.clone()), settings_path, data_dir: data_dir.clone(), models_dir,
                history: Mutex::new(History::load(data_dir.join("history.json"))), copy_recovery: copy_recovery::CopyRecovery::default(),
                meetings: Mutex::new(meetings::MeetingStore::load(data_dir.join("meetings.json"))), active_meeting: Mutex::new(None),
                meeting_recorder: audio::Recorder::default(), meeting_system_recorder: audio::Recorder::default(), recorder: audio::Recorder::default(),
                engine: Mutex::new(None), status: Mutex::new(Status { state: "loading".into(), message: String::new() }),
                busy: AtomicBool::new(false), downloading: AtomicBool::new(false), to_focused_app: AtomicBool::new(true), command_mode: AtomicBool::new(false),
                capture_context: Mutex::new(None), selection_gate: Arc::new(focus::SelectionGate::default()), preview_stop: Mutex::new(None),
                capture_id: AtomicU64::new(0), preview_capture: AtomicU64::new(0), capture_transition: Mutex::new(()),
                last_insert: Mutex::new(voice_edit::LastInsert::default()), last_text: Mutex::new(None), local_api: Mutex::new(None), streams: Arc::new(local_api::StreamStore::default()),
                smart_trigger: Mutex::new(SmartTriggerState::default()), last_used_epoch_ms: AtomicU64::new(now_ms()), engine_load_lock: Mutex::new(()),
            });
            let menu = build_tray_menu(&handle)?;
            TrayIconBuilder::with_id("main").icon(Image::from_bytes(TRAY_IDLE)?).tooltip("Humming").menu(&menu).show_menu_on_left_click(false)
                .on_menu_event(|app, event| {
                    let id = event.id.as_ref();
                    if let Some(model_id) = id.strip_prefix("model:") {
                        if model_id != "none" { switch_model(app, model_id); }
                        return;
                    }
                    match id {
                        "open" => show_main(app, Some("home")),
                        "meetings" => show_main(app, Some("meetings")),
                        "copy_last" => if let Some(t) = app.state::<AppState>().last_dictation_text() { let _ = insert::copy(&t); },
                        "history" => show_main(app, Some("history")),
                        "settings" => show_main(app, Some("settings")),
                        "quit" => app.exit(0),
                        _ => {}
                    }
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click { button: MouseButton::Left, button_state: MouseButtonState::Up, .. } = event { show_main(tray.app_handle(), None); }
                })
                .build(app)?;
            if let Err(e) = register_hotkeys(&handle, &settings.hotkey, &settings.command_hotkey, &settings.repaste_hotkey) { set_status(&handle, "error", e); }
            if let Err(e) = sync_local_api(&handle) { eprintln!("humming: local API could not start: {e}"); }
            load_engine(&handle);
            start_idle_unloader(handle.clone());
            updater::start_background(&handle);
            let hidden = std::env::args().any(|a| a == "--hidden");
            let have_model = models::find(&settings.model).is_some_and(|m| models::is_downloaded(&app.state::<AppState>().models_dir, m));
            if !hidden || !have_model { show_main(&handle, Some("home")); }
            Ok(())
        })
        .on_window_event(|window, event| { if let WindowEvent::CloseRequested { api, .. } = event { if window.label() == "main" { api.prevent_close(); let _ = window.hide(); } } })
        .invoke_handler(tauri::generate_handler![
            get_settings, save_settings, get_status, list_models, download_model, delete_model, list_input_devices, list_loopback_devices,
            get_usage_stats, get_history, delete_history, clear_history, export_history_markdown, export_history_json, transcribe_wav_bytes,
            dictation_copy_offer, copy_unconfirmed_dictation, dismiss_dictation_copy_offer, copy_text, test_start, test_stop, stop_capture, cancel_capture, preview_cleanup,
            test_llm, regenerate_api_token, list_meetings, active_meeting_id, start_meeting, stop_meeting, update_meeting_notes,
            synthesize_meeting, export_meeting_markdown, export_meeting_json, catchup_meeting, suggest_meeting_title, delete_meeting,
            ask_meetings, transliterate_bangla, autocorrect_suggest, app_info, update_status, check_for_updates
        ])
        .build(tauri::generate_context!()).expect("error while building Humming")
        .run(|app, event| {
            if let tauri::RunEvent::Exit = event {
                if let Some(state) = app.try_state::<AppState>() { state.stop_api_server(); local_api::remove_discovery_file(&state.data_dir); }
            }
        });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn clean_mode_removes_fillers_and_adds_punctuation() {
        let out = finalize_text("um so i think we should ship it", &Settings { trailing_space: false, ..Settings::default() });
        assert!(!out.to_lowercase().starts_with("um") && out.contains("I think") && out.ends_with('.'), "{out}");
    }
    #[test] fn verbatim_mode_keeps_words() {
        assert!(finalize_text("um so i think", &Settings { clean_mode: false, trailing_space: false, ..Settings::default() }).to_lowercase().starts_with("um"));
    }
    #[test] fn trailing_space_is_added_once() {
        let out = finalize_text("hello there", &Settings::default());
        assert!(out.ends_with(". ") || out.ends_with("? ") || out.ends_with("! "), "{out:?}");
    }
    #[test] fn dictionary_applies() {
        let mut s = Settings { trailing_space: false, ..Settings::default() };
        s.dictionary.push(settings::VocabEntry { spoken: "git hub".into(), written: "GitHub".into(), apps: vec![] });
        s.dictionary.push(settings::VocabEntry { spoken: String::new(), written: "Okonkwo".into(), apps: vec![] });
        assert_eq!(finalize_text("push it to git hub for okonkwo", &s), "Push it to GitHub for Okonkwo.");
    }
    #[test] fn multilingual_model_skips_english_cleanup() {
        let s = Settings { trailing_space: false, model: "multi".into(), ..Settings::default() };
        assert_eq!((finalize_text("Er sagt, er kommt morgen", &s).as_str(), finalize_text("Kot i pies", &s).as_str()), ("Er sagt, er kommt morgen", "Kot i pies"));
        assert!(!finalize_text("er so i think", &Settings { trailing_space: false, ..Settings::default() }).to_lowercase().starts_with("er "));
    }
    #[test] fn per_app_dictionary_only_applies_in_its_app() {
        let mut s = Settings { trailing_space: false, ..Settings::default() };
        s.dictionary.push(settings::VocabEntry { spoken: "cube cuddle".into(), written: "kubectl".into(), apps: vec!["Terminal".into()] });
        assert_eq!((finalize_text_for("run cube cuddle now", &s, Some("Terminal")).as_str(), finalize_text_for("run cube cuddle now", &s, Some("Slack")).as_str(), finalize_text("run cube cuddle now", &s).as_str()),
            ("Run kubectl now.", "Run cube cuddle now.", "Run cube cuddle now."));
    }
    #[test] fn dev_vocab_pack_fuses_and_fuzzy_matches_in_english() {
        let mut s = Settings { trailing_space: false, ..Settings::default() };
        assert_eq!(finalize_text("push git hub changes via post gres", &s), "Push GitHub changes via PostgreSQL.");
        s.dictionary.push(settings::VocabEntry { spoken: String::new(), written: "Anthropic".into(), apps: vec![] });
        assert_eq!(finalize_text("call anthropik today", &s), "Call Anthropic today.");
    }
    #[test] fn spoken_list_becomes_bullets() {
        let out = finalize_text("the list is first, eggs, second, milk, third, bread", &Settings { trailing_space: false, ..Settings::default() });
        assert!(out.contains("- Eggs") || out.contains("- eggs"), "{out}");
    }
    #[test] fn bullet_points_become_a_list() {
        let s = Settings { trailing_space: false, ..Settings::default() };
        assert_eq!(finalize_text("groceries bullet point eggs bullet point milk", &s), "Groceries:\n- Eggs\n- Milk");
        assert_eq!(finalize_text("groceries bullet point eggs", &Settings { voice_commands: false, ..s.clone() }), "Groceries bullet point eggs.");
        assert!(!finalize_text("groceries bullet point eggs bullet point milk", &Settings { clean_mode: false, ..s.clone() }).contains("\n- "));
        assert_eq!(finalize_text("Groceries bullet point eggs. Bullet point milk. Delete that. Bullet point bread.", &s), "Groceries:\n- Eggs\n- Bread");
    }
    #[test] fn snippet_variables_expand_deterministically() {
        let mut s = Settings { trailing_space: false, ..Settings::default() };
        s.dictionary.push(settings::VocabEntry { spoken: "my link".into(), written: "{clipboard}".into(), apps: vec![] });
        assert_eq!(finalize_text_with_context("logged on {date} at {time} via my link", &s, None, "2026-12-17", "22:30", Some("https://example.com/issue/7")),
            "Logged on 2026-12-17 at 22:30 via https://example.com/issue/7.");
    }
    #[test] fn auto_app_profiles_format_code_terminal_chat_and_formal() {
        let s = Settings { trailing_space: false, auto_app_profiles: true, dev_vocab_pack: false, ..Settings::default() };
        assert_eq!(finalize_text_with_context("push git hub changes", &s, Some("VS Code"), "2026-12-17", "10:00", None), "Push GitHub changes.");
        assert_eq!(finalize_text_with_context("run git status", &s, Some("Terminal"), "2026-12-17", "10:00", None), "run git status");
        assert_eq!(finalize_text_with_context("sounds good to me", &s, Some("Slack"), "2026-12-17", "10:00", None), "Sounds good to me");
        assert_eq!(finalize_text_with_context("see {clipboard}", &s, Some("Outlook"), "2026-12-17", "10:00", Some("https://example.com")), "See https://example.com.");
    }
    #[test] fn bangla_and_autocorrect_helpers_work() {
        assert_eq!(humming_core_fast::bangla::transliterate("ami bangla"), "আমি বাংলা");
        assert_eq!(local_api::autocorrect_words("keybaord", 2, 3, &[]).first().map(String::as_str), Some("keyboard"));
    }
    #[test] fn smart_trigger_hold_release() {
        let mut st = SmartTriggerState::default();
        assert_eq!((st.press(1_000, false, false), st.release(1_500, true)), (SmartAction::Start, SmartAction::Stop));
        assert!(!st.locked && st.last_short_release_ms.is_none() && st.press(1_600, false, false) == SmartAction::Start && !st.locked);
    }
    #[test] fn smart_trigger_double_tap_locks_and_third_tap_stops() {
        let mut st = SmartTriggerState::default();
        assert_eq!((st.press(1_000, false, false), st.release(1_120, true), st.press(1_300, false, false)), (SmartAction::Start, SmartAction::Stop, SmartAction::StartLocked));
        assert!(st.locked && st.release(1_400, true) == SmartAction::Noop && st.locked);
        assert_eq!((st.press(2_500, true, false), st.locked, st.release(2_600, false)), (SmartAction::Stop, false, SmartAction::Noop));
    }
    #[test] fn smart_trigger_ignores_key_repeats() {
        let mut st = SmartTriggerState::default();
        assert_eq!((st.press(1_000, false, false), st.press(1_050, true, false), st.press(1_100, true, false), st.release(1_500, true)),
            (SmartAction::Start, SmartAction::Noop, SmartAction::Noop, SmartAction::Stop));
    }
    #[test] fn smart_trigger_slow_second_tap_does_not_lock() {
        let mut st = SmartTriggerState::default();
        assert_eq!((st.press(1_000, false, false), st.release(1_100, true), st.press(1_100 + DOUBLE_TAP_WINDOW_MS + 1, false, false)),
            (SmartAction::Start, SmartAction::Stop, SmartAction::Start));
        assert!(!st.locked);
    }
    #[test] fn smart_trigger_resets_after_stop() {
        let mut st = SmartTriggerState::default();
        assert_eq!((st.press(1_000, false, true), st.release(1_100, true), st.press(1_250, false, true)), (SmartAction::Start, SmartAction::Stop, SmartAction::StartLocked));
        assert!(st.locked && st.command_mode);
        st.reset();
        assert!(!st.locked && !st.command_mode && st.press_started_ms.is_none() && st.last_short_release_ms.is_none() && st.press(1_300, false, false) == SmartAction::Start && !st.locked);
    }
}
