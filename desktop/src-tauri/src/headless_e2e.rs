//! Headless Linux Desktop E2E test harness: deterministic offline tests + `colab_headless_e2e_full` (`#[ignore]`).

use crate::api_dispatch::{self, ApiBackend};
use crate::audio::{apply_whisper_gain, loopback_devices};
use crate::finalize_text_for;
use crate::history::{Entry, History};
use crate::local_api::{parse_wav_bytes, read_discovery_file, remove_discovery_file, start as start_http, write_discovery_file, StreamStore};
use crate::mcp;
use crate::meetings::{offline_digest, to_markdown, Meeting, MeetingSegment, MeetingStore};
use crate::settings::Settings;
use crate::stt::{to_16k, SherpaEngine, SAMPLE_RATE};
use crate::voice_edit::{Action, LastInsert};
use humming_core::vad::{trim as vad_trim, VadConfig};
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

struct HeadlessState {
    settings: Settings, meetings: Mutex<MeetingStore>, history: Mutex<History>,
    streams: Arc<StreamStore>, model_id: String, provider: String,
}

impl ApiBackend for HeadlessState {
    fn settings(&self) -> Settings { self.settings.clone() }
    fn meetings_list(&self) -> Vec<Meeting> { self.meetings.lock().map(|m| m.items.clone()).unwrap_or_default() }
    fn get_meeting(&self, id: u64) -> Option<Meeting> { self.meetings.lock().ok().and_then(|m| m.get(id)) }
    fn search_meetings(&self, query: &str, max_hits: usize) -> Vec<String> { self.meetings.lock().map(|m| m.search_context(query, max_hits)).unwrap_or_default() }
    fn history_entries(&self) -> Vec<Entry> { self.history.lock().map(|h| h.entries.clone()).unwrap_or_default() }
    fn status(&self) -> Value {
        json!({ "version": env!("CARGO_PKG_VERSION"), "status": "ready", "model": self.model_id, "provider": self.provider, "stats": self.history.lock().map(|h| h.stats()).ok() })
    }
    fn health(&self) -> Value {
        json!({ "ok": true, "version": env!("CARGO_PKG_VERSION"), "status": "ready", "model": self.model_id, "provider": self.provider, "mcp": "/mcp" })
    }
    fn transcribe_wav_path(&self, path: &str, _clean: bool, _app: Option<&str>) -> Result<Value, (u16, String)> {
        let (samples, rate) = parse_wav_bytes(&std::fs::read(path).map_err(|e| (400, format!("cannot read wav_path: {e}")))?).map_err(|e| (400, e))?;
        self.transcribe_pcm_16k(to_16k(&samples, rate), false, None)
    }
    fn transcribe_pcm_16k(&self, samples: Vec<f32>, _clean: bool, _app: Option<&str>) -> Result<Value, (u16, String)> {
        Ok(json!({ "text": "", "raw": "", "model": self.model_id, "audio_ms": samples.len() as u64 * 1000 / SAMPLE_RATE as u64, "latency_ms": 0 }))
    }
    fn streams(&self) -> Option<Arc<StreamStore>> { Some(self.streams.clone()) }
}

fn rms_dbfs(samples: &[f32]) -> f32 {
    if samples.is_empty() { return -120.0; }
    20.0 * ((samples.iter().map(|&s| s * s).sum::<f32>() / samples.len() as f32).sqrt() + 1e-10).log10()
}
fn attenuate_dbfs(samples: &[f32], target_dbfs: f32) -> Vec<f32> {
    let rms = (samples.iter().map(|&s| s * s).sum::<f32>() / samples.len().max(1) as f32).sqrt().max(1e-9);
    let scale = 10.0f32.powf(target_dbfs / 20.0) / rms;
    samples.iter().map(|&s| (s * scale).clamp(-0.98, 0.98)).collect()
}
fn get_json(url: &str, tok: Option<&str>) -> Value {
    let req = if let Some(t) = tok { ureq::get(url).set("Authorization", &format!("Bearer {t}")) } else { ureq::get(url) };
    serde_json::from_str(&req.call().unwrap().into_string().unwrap()).unwrap()
}
fn post_json(url: &str, tok: &str, body: &Value) -> Value {
    serde_json::from_str(&ureq::post(url).set("Authorization", &format!("Bearer {tok}")).set("Content-Type", "application/json")
        .send_string(&body.to_string()).unwrap().into_string().unwrap()).unwrap()
}
fn start_headless(state: Arc<HeadlessState>, tok: &str) -> (crate::local_api::ServerHandle, String) {
    let tk = tok.to_string();
    let srv = start_http(0, move |req| api_dispatch::dispatch_http(state.as_ref(), &tk, req)).unwrap();
    let base = format!("http://127.0.0.1:{}", srv.port);
    (srv, base)
}

#[test]
fn headless_whisper_mode_vad_and_gain() {
    let quiet: Vec<f32> = (0..16_000).map(|i| 0.01 * ((i as f32) * 0.1).sin()).collect();
    let whisper_vad = VadConfig { threshold_db: -54.0, min_speech_ms: 90, ..VadConfig::default() };
    assert!(vad_trim(&quiet, 16_000, &VadConfig::default()).is_empty(), "default -40 dB VAD must reject -43 dB tone");
    let kept = vad_trim(&quiet, 16_000, &whisper_vad);
    assert!(!kept.is_empty() && rms_dbfs(&apply_whisper_gain(&kept)) > rms_dbfs(&kept) + 6.0);
}

#[test]
fn headless_command_mode_offline_voice_edit() {
    let (mut last, app) = (LastInsert::default(), Some("code"));
    let insert = last.plan("Let's meet on Tuesday.", "Let's meet on Tuesday.", app, true, 1_000);
    assert_eq!(insert, Action::Insert("Let's meet on Tuesday.".into()));
    last.commit(&insert, app, 1_000);
    assert_eq!(last.plan("change Tuesday to Wednesday", "change Tuesday to Wednesday", app, true, 2_000), Action::Replace { backspaces: 8, text: "Wednesday.".into() });
}

#[test]
fn headless_dual_track_meeting_and_mcp_http_e2e() {
    let dir = std::env::temp_dir().join(format!("humming-headless-e2e-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    let mut store = MeetingStore::load(dir.join("meetings.json"));
    let m = store.create("Headless Architecture Sync".into(), 1_700_000_000_000);
    store.append_segment(m.id, MeetingSegment { ts_ms: 1_700_000_004_000, elapsed_s: 4, speaker: "You".into(), text: "Let us finalize the release notes today.".into() });
    store.append_segment(m.id, MeetingSegment { ts_ms: 1_700_000_012_000, elapsed_s: 12, speaker: "Remote".into(), text: "We need to ship the Android fix by Friday.".into() });
    store.update_notes(m.id, None, "- check CI gate".into());
    let digest = offline_digest(&store.get(m.id).unwrap(), "summary");
    store.set_summary(m.id, "summary".into(), digest);

    let mut hist = History::load(dir.join("history.json"));
    let cleaned = finalize_text_for("um let us ship the release notes today", &Settings::default(), None);
    hist.add(Entry { id: 0, ts: 1_700_000_000_100, text: cleaned.trim().to_string(), raw: "um let us ship the release notes today".into(), audio_ms: 2_500, latency_ms: 180, model: "fast".into(), inserted: true }, 50);

    let state = Arc::new(HeadlessState { settings: Settings::default(), meetings: Mutex::new(store), history: Mutex::new(hist), streams: Arc::new(StreamStore::default()), model_id: "fast".into(), provider: "cpu".into() });
    let tok = "headless-test-token";
    let (srv, base) = start_headless(state, tok);

    let health = get_json(&format!("{base}/health"), None);
    assert_eq!((health["ok"].as_bool(), health["mcp"].as_str()), (Some(true), Some("/mcp")));
    assert!(matches!(ureq::get(&format!("{base}/v1/meetings")).call(), Err(ureq::Error::Status(401, _))));
    let mj = get_json(&format!("{base}/v1/meetings"), Some(tok));
    assert_eq!((mj["meetings"].as_array().unwrap().len(), mj["meetings"][0]["segments"].as_array().unwrap().len()), (1, 2));
    assert_eq!(get_json(&format!("{base}/v1/history"), Some(tok))["entries"].as_array().unwrap().len(), 1);

    let mcp_url = format!("{base}/mcp");
    assert_eq!(post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}))["result"]["protocolVersion"], mcp::PROTOCOL_VERSION);
    assert_eq!(post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":2,"method":"tools/list"}))["result"]["tools"].as_array().unwrap().len(), 11);
    let status_rpc = post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"humming_get_status","arguments":{}}}));
    let sj: Value = serde_json::from_str(status_rpc["result"]["content"][0]["text"].as_str().unwrap()).unwrap();
    assert_eq!((status_rpc["result"]["isError"].as_bool(), sj["model"].as_str(), sj["provider"].as_str()), (Some(false), Some("fast"), Some("cpu")));
    let md_rpc = post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"humming_get_meeting","arguments":{"id":m.id}}}));
    let md = md_rpc["result"]["content"][0]["text"].as_str().unwrap();
    assert!(md.contains("[00:04 · You]") && md.contains("[00:12 · Remote]"));
    assert_eq!(post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"humming_cleanup_text","arguments":{"text":"um hello world"}}}))["result"]["content"][0]["text"], "Hello world.");
    srv.stop();
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn headless_discovery_file_and_streaming_http_routes() {
    let dir = std::env::temp_dir().join(format!("humming-headless-stream-e2e-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    let state = Arc::new(HeadlessState { settings: Settings::default(), meetings: Mutex::new(MeetingStore::load(dir.join("meetings.json"))), history: Mutex::new(History::load(dir.join("history.json"))), streams: Arc::new(StreamStore::default()), model_id: "fast".into(), provider: "cpu".into() });
    let tok = "stream-test-token";
    let (srv, _) = start_headless(state, tok);
    write_discovery_file(&dir, srv.port, tok, env!("CARGO_PKG_VERSION")).unwrap();
    let disc = read_discovery_file(&dir).expect("discovery file readable");
    assert_eq!((disc.port, disc.api_version, disc.mcp.as_str(), get_json(&format!("{}/health", disc.base_url), None)["ok"].as_bool()), (srv.port, 1, "/mcp", Some(true)));

    let created = post_json(&format!("{}/v1/streams", disc.base_url), &disc.token, &json!({ "sample_rate": 16_000, "clean": true, "app": "Terminal" }));
    let stream_id = created["stream_id"].as_str().unwrap().to_string();
    assert_eq!(created["sample_rate"], 16_000);
    let chunk_resp: Value = serde_json::from_str(&ureq::post(&format!("{}/v1/streams/{stream_id}/audio?partial=1", disc.base_url))
        .set("Authorization", &format!("Bearer {}", disc.token)).send_bytes(&vec![0u8; 16_000]).unwrap().into_string().unwrap()).unwrap();
    assert_eq!((chunk_resp["stream_id"].as_str(), chunk_resp["buffered_ms"].as_u64()), (Some(stream_id.as_str()), Some(500)));
    let finished = post_json(&format!("{}/v1/streams/{stream_id}/finish", disc.base_url), &disc.token, &json!({}));
    assert_eq!((finished["audio_ms"].as_u64(), finished["model"].as_str()), (Some(500), Some("fast")));
    assert!(matches!(ureq::post(&format!("{}/v1/streams/{stream_id}/finish", disc.base_url)).set("Authorization", &format!("Bearer {}", disc.token)).send_string(""), Err(ureq::Error::Status(404, _))));
    remove_discovery_file(&dir);
    assert!(read_discovery_file(&dir).is_none());
    srv.stop();
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
#[ignore]
fn colab_headless_e2e_full() {
    let model_dir = PathBuf::from(std::env::var("HUMMING_E2E_MODEL_DIR").expect("HUMMING_E2E_MODEL_DIR"));
    let (models_root, wav_you, wav_remote, out_path) = (
        model_dir.parent().expect("models root").to_path_buf(),
        PathBuf::from(std::env::var("HUMMING_E2E_WAV_YOU").expect("HUMMING_E2E_WAV_YOU")),
        PathBuf::from(std::env::var("HUMMING_E2E_WAV_REMOTE").expect("HUMMING_E2E_WAV_REMOTE")),
        PathBuf::from(std::env::var("HUMMING_E2E_OUT").expect("HUMMING_E2E_OUT")),
    );
    let loopbacks = loopback_devices();
    assert!(!loopbacks.is_empty(), "Expected PulseAudio/ALSA monitor device in loopback_devices()");
    let m = crate::models::find("fast").unwrap();
    let engine = SherpaEngine::load(&models_root, m).expect("load Parakeet Fast model");
    let settings = Settings::default();
    let (you_s, you_r) = humming_core::audio::read_wav(&wav_you).expect("read HUMMING_E2E_WAV_YOU");
    let you_pcm = to_16k(&you_s, you_r);
    let you_raw = engine.transcribe(&you_pcm);
    let you_clean = finalize_text_for(&you_raw, &settings, Some("terminal")).trim().to_string();
    assert!(you_clean.split_whitespace().count() >= 2);
    let (rem_s, rem_r) = humming_core::audio::read_wav(&wav_remote).expect("read HUMMING_E2E_WAV_REMOTE");
    let rem_raw = engine.transcribe(&to_16k(&rem_s, rem_r));
    let rem_clean = finalize_text_for(&rem_raw, &settings, None).trim().to_string();
    assert!(rem_clean.split_whitespace().count() >= 2);

    let quiet_pcm = attenuate_dbfs(&you_pcm, -30.0);
    let (quiet_rms_db, default_kept) = (rms_dbfs(&quiet_pcm), vad_trim(&quiet_pcm, 16_000, &VadConfig::default()));
    let whisper_kept = vad_trim(&quiet_pcm, 16_000, &VadConfig { threshold_db: -54.0, min_speech_ms: 90, ..VadConfig::default() });
    assert!(!whisper_kept.is_empty());
    let boosted = apply_whisper_gain(&whisper_kept);
    let (boosted_rms_db, whisper_raw) = (rms_dbfs(&boosted), engine.transcribe(&boosted));
    assert!(!whisper_raw.trim().is_empty());

    let (mut last, seed) = (LastInsert::default(), "Let's deploy the release today.");
    let act1 = last.plan(seed, seed, Some("terminal"), true, 1_000);
    last.commit(&act1, Some("terminal"), 1_000);
    let cmd_act = last.plan("change today to tomorrow", "change today to tomorrow", Some("terminal"), true, 2_000);
    assert_eq!(cmd_act, Action::Replace { backspaces: 6, text: "tomorrow.".into() });

    let dir = std::env::temp_dir().join(format!("humming-colab-e2e-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    let mut store = MeetingStore::load(dir.join("meetings.json"));
    let mtg = store.create("Colab Virtual-Audio E2E Meeting".into(), 1_700_000_000_000);
    store.append_segment(mtg.id, MeetingSegment { ts_ms: 1_700_000_003_000, elapsed_s: 3, speaker: "You".into(), text: you_clean.clone() });
    store.append_segment(mtg.id, MeetingSegment { ts_ms: 1_700_000_011_000, elapsed_s: 11, speaker: "Remote".into(), text: rem_clean.clone() });
    store.update_notes(mtg.id, None, "- verify headless PulseAudio null-sink".into());
    let digest = offline_digest(&store.get(mtg.id).unwrap(), "summary");
    store.set_summary(mtg.id, "summary".into(), digest.clone());
    let meeting_md = to_markdown(&store.get(mtg.id).unwrap());
    let mut hist = History::load(dir.join("history.json"));
    hist.add(Entry { id: 0, ts: 1_700_000_000_100, text: you_clean.clone(), raw: you_raw.clone(), audio_ms: (you_pcm.len() as u64) * 1000 / 16_000, latency_ms: 120, model: m.id.into(), inserted: true }, 50);
    let stats = hist.stats();

    let state = Arc::new(HeadlessState { settings, meetings: Mutex::new(store), history: Mutex::new(hist), streams: Arc::new(StreamStore::default()), model_id: m.id.into(), provider: engine.active_provider.clone() });
    let tok = "colab-e2e-bearer-token";
    let (srv, base) = start_headless(state, tok);
    let mcp_url = format!("{base}/mcp");
    let (health, meetings_resp, history_resp) = (get_json(&format!("{base}/health"), None), get_json(&format!("{base}/v1/meetings"), Some(tok)), get_json(&format!("{base}/v1/history"), Some(tok)));
    let mcp_init = post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}));
    let mcp_tools = post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":2,"method":"tools/list"}));
    let mcp_get_meeting = post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"humming_get_meeting","arguments":{"id":mtg.id}}}));
    let mcp_cleanup = post_json(&mcp_url, tok, &json!({"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"humming_cleanup_text","arguments":{"text":"um check the pull request, no wait, merge the pull request"}}}));
    srv.stop();
    let _ = std::fs::remove_dir_all(&dir);

    let report = json!({
        "loopback_devices_discovered": loopbacks,
        "engine": { "model": m.id, "provider": engine.active_provider, "load_ms": engine.load_ms },
        "dictation": { "you_raw": you_raw, "you_clean": you_clean, "history_stats": stats },
        "meeting": { "title": "Colab Virtual-Audio E2E Meeting", "remote_raw": rem_raw, "remote_clean": rem_clean, "digest": digest, "markdown_preview": meeting_md },
        "whisper_mode": { "input_rms_dbfs": quiet_rms_db, "default_vad_kept_samples": default_kept.len(), "whisper_vad_kept_samples": whisper_kept.len(), "boosted_rms_dbfs": boosted_rms_db, "boosted_transcript": whisper_raw },
        "command_mode_offline": { "seed": seed, "command": "change today to tomorrow", "action": format!("{cmd_act:?}") },
        "local_api_and_mcp": {
            "health": health, "meetings_count": meetings_resp["meetings"].as_array().map(|a| a.len()).unwrap_or(0),
            "history_count": history_resp["entries"].as_array().map(|a| a.len()).unwrap_or(0),
            "mcp_protocol_version": mcp_init["result"]["protocolVersion"],
            "mcp_tools_count": mcp_tools["result"]["tools"].as_array().map(|a| a.len()).unwrap_or(0),
            "mcp_get_meeting_has_speakers": mcp_get_meeting["result"]["content"][0]["text"].as_str().map(|s| s.contains("[00:03 · You]") && s.contains("[00:11 · Remote]")).unwrap_or(false),
            "mcp_cleanup_result": mcp_cleanup["result"]["content"][0]["text"],
        }
    });
    if let Some(parent) = Path::new(&out_path).parent() { let _ = std::fs::create_dir_all(parent); }
    std::fs::write(&out_path, serde_json::to_string_pretty(&report).unwrap()).expect("write HUMMING_E2E_OUT");
    println!("COLAB_HEADLESS_E2E_OK out={}", out_path.display());
}
