//! Headless Linux Desktop E2E test harness.
//!
//! Includes:
//! 1. Always-on deterministic E2E tests covering Whisper Mode (-54 dB VAD + gain), offline Command Mode
//!    (VoiceEdit), dual-track `[You]`/`[Remote]` Meeting Notepad + offline digest + Markdown export, and the
//!    local HTTP + MCP JSON-RPC 2.0 server (`GET /health`, `GET /v1/meetings`, `GET /v1/history`, `POST /mcp`).
//! 2. `colab_headless_e2e_full` (`#[ignore]`): exercises PulseAudio virtual null-sink loopback discovery,
//!    real Parakeet Fast (`SherpaEngine`) decoding on real WAVs, `-30 dB` Whisper Mode recovery, `History::stats`,
//!    dual-track `MeetingStore`, offline `VoiceEdit`, and live TCP HTTP + MCP calls, writing a JSON report.

use crate::audio::{apply_whisper_gain, loopback_devices};
use crate::history::{Entry, History};
use crate::local_api::{authorized, start as start_http, HttpResponse};
use crate::mcp;
use crate::meetings::{offline_digest, to_markdown, MeetingSegment, MeetingStore};
use crate::settings::Settings;
use crate::stt::{to_16k, SherpaEngine};
use crate::voice_edit::{Action, LastInsert};
use crate::{finalize_text_for, llm};
use humming_core::vad::{trim as vad_trim, VadConfig};
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

struct HeadlessState {
    settings: Settings,
    meetings: Mutex<MeetingStore>,
    history: Mutex<History>,
    model_id: String,
    provider: String,
}

fn rms_dbfs(samples: &[f32]) -> f32 {
    if samples.is_empty() {
        return -120.0;
    }
    let mean_sq = samples.iter().map(|&s| s * s).sum::<f32>() / samples.len() as f32;
    20.0 * (mean_sq.sqrt() + 1e-10).log10()
}

fn attenuate_dbfs(samples: &[f32], target_dbfs: f32) -> Vec<f32> {
    let mean_sq = samples.iter().map(|&s| s * s).sum::<f32>() / samples.len().max(1) as f32;
    let rms = mean_sq.sqrt().max(1e-9);
    let target = 10.0f32.powf(target_dbfs / 20.0);
    let scale = target / rms;
    samples.iter().map(|&s| (s * scale).clamp(-0.98, 0.98)).collect()
}

fn dispatch_test_http(state: &Arc<HeadlessState>, token: &str, req: crate::local_api::HttpRequest) -> HttpResponse {
    if req.method == "GET" && req.path == "/health" {
        return HttpResponse::json(
            200,
            &json!({
                "ok": true,
                "version": env!("CARGO_PKG_VERSION"),
                "status": "ready",
                "model": state.model_id,
                "provider": state.provider,
                "mcp": "/mcp",
            }),
        );
    }
    if !authorized(&req, token) {
        return HttpResponse::err(401, "missing or invalid Bearer token");
    }
    match (req.method.as_str(), req.path.as_str()) {
        ("GET", "/v1/meetings") => {
            let items = state.meetings.lock().map(|m| m.items.clone()).unwrap_or_default();
            HttpResponse::json(200, &json!({ "meetings": items }))
        }
        ("GET", "/v1/history") => {
            let entries = state.history.lock().map(|h| h.entries.clone()).unwrap_or_default();
            HttpResponse::json(200, &json!({ "entries": entries }))
        }
        ("POST", "/mcp") => {
            let (status, payload) = mcp::dispatch(&req.body, |name, args| match name {
                "humming_list_meetings" => {
                    let limit = args["limit"].as_u64().unwrap_or(20).clamp(1, 100) as usize;
                    let items = state.meetings.lock().map(|m| m.items.clone()).unwrap_or_default();
                    let rows: Vec<Value> = items
                        .into_iter()
                        .take(limit)
                        .map(|m| {
                            json!({
                                "id": m.id,
                                "title": m.title,
                                "segments": m.segments.len(),
                                "has_summary": !m.summary.trim().is_empty(),
                            })
                        })
                        .collect();
                    serde_json::to_string_pretty(&rows).map_err(|e| e.to_string())
                }
                "humming_get_meeting" => {
                    let id = args["id"].as_u64().ok_or_else(|| "missing integer id".to_string())?;
                    let found = state.meetings.lock().ok().and_then(|m| m.get(id));
                    found.map(|m| to_markdown(&m)).ok_or_else(|| format!("meeting {id} not found"))
                }
                "humming_search_meetings" => {
                    let q = args["query"].as_str().ok_or_else(|| "missing query string".to_string())?;
                    let max_hits = args["max_hits"].as_u64().unwrap_or(12).clamp(1, 50) as usize;
                    let hits = state.meetings.lock().map(|m| m.search_context(q, max_hits)).unwrap_or_default();
                    Ok(if hits.is_empty() { "No matching notes or transcript segments found.".into() } else { hits.join("\n") })
                }
                "humming_list_history" => {
                    let limit = args["limit"].as_u64().unwrap_or(20).clamp(1, 100) as usize;
                    let entries = state.history.lock().map(|h| h.entries.clone()).unwrap_or_default();
                    let rows: Vec<Entry> = entries.into_iter().take(limit).collect();
                    serde_json::to_string_pretty(&rows).map_err(|e| e.to_string())
                }
                "humming_cleanup_text" => {
                    let raw = args["text"].as_str().ok_or_else(|| "missing text string".to_string())?;
                    let app_name = args["app"].as_str();
                    let cleaned = finalize_text_for(raw, &state.settings, app_name);
                    Ok(llm::polish_dictation(&cleaned, &state.settings, app_name).trim_end().to_string())
                }
                other => Err(format!("unknown tool: {other}")),
            });
            HttpResponse::json(status, &payload)
        }
        _ => HttpResponse::err(404, "not found"),
    }
}

#[test]
fn headless_whisper_mode_vad_and_gain() {
    // 1.0 s tone at -43 dBFS: rejected by default -40 dB VAD, captured by Whisper Mode -54 dB VAD + boosted.
    let quiet: Vec<f32> = (0..16_000).map(|i| 0.01 * ((i as f32) * 0.1).sin()).collect();
    let default_vad = VadConfig::default();
    let whisper_vad = VadConfig { threshold_db: -54.0, min_speech_ms: 90, ..VadConfig::default() };

    assert!(vad_trim(&quiet, 16_000, &default_vad).is_empty(), "default -40 dB VAD must reject -43 dB tone");
    let kept = vad_trim(&quiet, 16_000, &whisper_vad);
    assert!(!kept.is_empty(), "Whisper Mode -54 dB VAD must keep -43 dB speech");
    let boosted = apply_whisper_gain(&kept);
    assert!(rms_dbfs(&boosted) > rms_dbfs(&kept) + 6.0);
}

#[test]
fn headless_command_mode_offline_voice_edit() {
    let mut last = LastInsert::default();
    let app = Some("code");
    let insert = last.plan("Let's meet on Tuesday.", "Let's meet on Tuesday.", app, true, 1_000);
    assert_eq!(insert, Action::Insert("Let's meet on Tuesday.".into()));
    last.commit(&insert, app, 1_000);

    let replace = last.plan("change Tuesday to Wednesday", "change Tuesday to Wednesday", app, true, 2_000);
    assert_eq!(replace, Action::Replace { backspaces: 8, text: "Wednesday.".into() });
}

#[test]
fn headless_dual_track_meeting_and_mcp_http_e2e() {
    let dir = std::env::temp_dir().join(format!("humming-headless-e2e-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();

    let mut store = MeetingStore::load(dir.join("meetings.json"));
    let m = store.create("Headless Architecture Sync".into(), 1_700_000_000_000);
    store.append_segment(
        m.id,
        MeetingSegment { ts_ms: 1_700_000_004_000, elapsed_s: 4, speaker: "You".into(), text: "Let us finalize the release notes today.".into() },
    );
    store.append_segment(
        m.id,
        MeetingSegment { ts_ms: 1_700_000_012_000, elapsed_s: 12, speaker: "Remote".into(), text: "We need to ship the Android fix by Friday.".into() },
    );
    store.update_notes(m.id, None, "- check CI gate".into());
    let digest = offline_digest(&store.get(m.id).unwrap(), "summary");
    store.set_summary(m.id, "summary".into(), digest);

    let mut hist = History::load(dir.join("history.json"));
    let cleaned = finalize_text_for("um let us ship the release notes today", &Settings::default(), None);
    hist.add(
        Entry { id: 0, ts: 1_700_000_000_100, text: cleaned.trim().to_string(), raw: "um let us ship the release notes today".into(), audio_ms: 2_500, latency_ms: 180, model: "fast".into(), inserted: true },
        50,
    );

    let state = Arc::new(HeadlessState {
        settings: Settings::default(),
        meetings: Mutex::new(store),
        history: Mutex::new(hist),
        model_id: "fast".into(),
        provider: "cpu".into(),
    });
    let tok = "headless-test-token".to_string();
    let srv = start_http(0, {
        let st = state.clone();
        let tk = tok.clone();
        move |req| dispatch_test_http(&st, &tk, req)
    })
    .unwrap();
    let base = format!("http://127.0.0.1:{}", srv.port);

    let health: Value = serde_json::from_str(&ureq::get(&format!("{base}/health")).call().unwrap().into_string().unwrap()).unwrap();
    assert_eq!(health["ok"], true);
    assert_eq!(health["mcp"], "/mcp");

    let unauth = ureq::get(&format!("{base}/v1/meetings")).call();
    assert!(matches!(unauth, Err(ureq::Error::Status(401, _))));

    let meetings_json: Value = serde_json::from_str(
        &ureq::get(&format!("{base}/v1/meetings")).set("Authorization", &format!("Bearer {tok}")).call().unwrap().into_string().unwrap(),
    )
    .unwrap();
    assert_eq!(meetings_json["meetings"].as_array().unwrap().len(), 1);
    assert_eq!(meetings_json["meetings"][0]["segments"].as_array().unwrap().len(), 2);

    let hist_json: Value = serde_json::from_str(
        &ureq::get(&format!("{base}/v1/history")).set("Authorization", &format!("Bearer {tok}")).call().unwrap().into_string().unwrap(),
    )
    .unwrap();
    assert_eq!(hist_json["entries"].as_array().unwrap().len(), 1);

    let mcp_call = |body: Value| -> Value {
        let s = ureq::post(&format!("{base}/mcp"))
            .set("Authorization", &format!("Bearer {tok}"))
            .send_string(&body.to_string())
            .unwrap()
            .into_string()
            .unwrap();
        serde_json::from_str(&s).unwrap()
    };

    let init = mcp_call(json!({"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}));
    assert_eq!(init["result"]["protocolVersion"], mcp::PROTOCOL_VERSION);

    let tools = mcp_call(json!({"jsonrpc":"2.0","id":2,"method":"tools/list"}));
    assert_eq!(tools["result"]["tools"].as_array().unwrap().len(), 5);

    let got_meeting = mcp_call(json!({"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"humming_get_meeting","arguments":{"id":m.id}}}));
    let md = got_meeting["result"]["content"][0]["text"].as_str().unwrap();
    assert!(md.contains("[00:04 · You]"));
    assert!(md.contains("[00:12 · Remote]"));

    let cleaned_rpc = mcp_call(json!({"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"humming_cleanup_text","arguments":{"text":"um hello world"}}}));
    assert_eq!(cleaned_rpc["result"]["content"][0]["text"].as_str().unwrap(), "Hello world.");

    srv.stop();
    let _ = std::fs::remove_dir_all(&dir);
}

/// Real-model + PulseAudio virtual-sink headless Linux E2E verification on Colab.
#[test]
#[ignore]
fn colab_headless_e2e_full() {
    let model_dir = PathBuf::from(std::env::var("HUMMING_E2E_MODEL_DIR").expect("HUMMING_E2E_MODEL_DIR"));
    let models_root = model_dir.parent().expect("models root").to_path_buf();
    let wav_you = PathBuf::from(std::env::var("HUMMING_E2E_WAV_YOU").expect("HUMMING_E2E_WAV_YOU"));
    let wav_remote = PathBuf::from(std::env::var("HUMMING_E2E_WAV_REMOTE").expect("HUMMING_E2E_WAV_REMOTE"));
    let out_path = PathBuf::from(std::env::var("HUMMING_E2E_OUT").expect("HUMMING_E2E_OUT"));

    let loopbacks = loopback_devices();
    assert!(!loopbacks.is_empty(), "Expected PulseAudio/ALSA monitor device in loopback_devices()");

    let m = crate::models::find("fast").unwrap();
    let engine = SherpaEngine::load(&models_root, m).expect("load Parakeet Fast model");

    let (you_samples, you_rate) = humming_core::audio::read_wav(&wav_you).expect("read HUMMING_E2E_WAV_YOU");
    let you_pcm = to_16k(&you_samples, you_rate);
    let you_raw = engine.transcribe(&you_pcm);
    let settings = Settings::default();
    let you_clean = finalize_text_for(&you_raw, &settings, Some("terminal")).trim().to_string();
    assert!(you_clean.split_whitespace().count() >= 2, "expected multi-word dictation: {you_clean:?}");

    let (rem_samples, rem_rate) = humming_core::audio::read_wav(&wav_remote).expect("read HUMMING_E2E_WAV_REMOTE");
    let rem_pcm = to_16k(&rem_samples, rem_rate);
    let rem_raw = engine.transcribe(&rem_pcm);
    let rem_clean = finalize_text_for(&rem_raw, &settings, None).trim().to_string();
    assert!(rem_clean.split_whitespace().count() >= 2, "expected multi-word remote segment: {rem_clean:?}");

    // Whisper Mode (-30 dBFS signal): compare default -40 dB VAD vs Whisper Mode -54 dB VAD + apply_whisper_gain.
    let quiet_pcm = attenuate_dbfs(&you_pcm, -30.0);
    let quiet_rms_db = rms_dbfs(&quiet_pcm);
    let whisper_vad = VadConfig { threshold_db: -54.0, min_speech_ms: 90, ..VadConfig::default() };
    let default_kept = vad_trim(&quiet_pcm, 16_000, &VadConfig::default());
    let whisper_kept = vad_trim(&quiet_pcm, 16_000, &whisper_vad);
    assert!(!whisper_kept.is_empty(), "Whisper Mode -54 dB VAD must keep -30 dBFS speech");
    let boosted = apply_whisper_gain(&whisper_kept);
    let boosted_rms_db = rms_dbfs(&boosted);
    let whisper_raw = engine.transcribe(&boosted);
    assert!(!whisper_raw.trim().is_empty(), "Whisper Mode boosted decode must be non-empty");

    // Offline VoiceEdit Command Mode fallback.
    let mut last = LastInsert::default();
    let seed = "Let's deploy the release today.";
    let act1 = last.plan(seed, seed, Some("terminal"), true, 1_000);
    last.commit(&act1, Some("terminal"), 1_000);
    let cmd_act = last.plan("change today to tomorrow", "change today to tomorrow", Some("terminal"), true, 2_000);
    assert_eq!(cmd_act, Action::Replace { backspaces: 6, text: "tomorrow.".into() });

    // Dual-track Meeting Notepad + History + HTTP/MCP API.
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
    hist.add(
        Entry { id: 0, ts: 1_700_000_000_100, text: you_clean.clone(), raw: you_raw.clone(), audio_ms: (you_pcm.len() as u64) * 1000 / 16_000, latency_ms: 120, model: m.id.into(), inserted: true },
        50,
    );
    let stats = hist.stats();

    let state = Arc::new(HeadlessState {
        settings,
        meetings: Mutex::new(store),
        history: Mutex::new(hist),
        model_id: m.id.into(),
        provider: engine.active_provider.clone(),
    });
    let tok = "colab-e2e-bearer-token".to_string();
    let srv = start_http(0, {
        let st = state.clone();
        let tk = tok.clone();
        move |req| dispatch_test_http(&st, &tk, req)
    })
    .unwrap();
    let base = format!("http://127.0.0.1:{}", srv.port);

    let health: Value = serde_json::from_str(&ureq::get(&format!("{base}/health")).call().unwrap().into_string().unwrap()).unwrap();
    let meetings_resp: Value = serde_json::from_str(
        &ureq::get(&format!("{base}/v1/meetings")).set("Authorization", &format!("Bearer {tok}")).call().unwrap().into_string().unwrap(),
    ).unwrap();
    let history_resp: Value = serde_json::from_str(
        &ureq::get(&format!("{base}/v1/history")).set("Authorization", &format!("Bearer {tok}")).call().unwrap().into_string().unwrap(),
    ).unwrap();
    let mcp_init: Value = serde_json::from_str(
        &ureq::post(&format!("{base}/mcp")).set("Authorization", &format!("Bearer {tok}")).send_string(&json!({"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}).to_string()).unwrap().into_string().unwrap(),
    ).unwrap();
    let mcp_tools: Value = serde_json::from_str(
        &ureq::post(&format!("{base}/mcp")).set("Authorization", &format!("Bearer {tok}")).send_string(&json!({"jsonrpc":"2.0","id":2,"method":"tools/list"}).to_string()).unwrap().into_string().unwrap(),
    ).unwrap();
    let mcp_get_meeting: Value = serde_json::from_str(
        &ureq::post(&format!("{base}/mcp")).set("Authorization", &format!("Bearer {tok}")).send_string(&json!({"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"humming_get_meeting","arguments":{"id":mtg.id}}}).to_string()).unwrap().into_string().unwrap(),
    ).unwrap();
    let mcp_cleanup: Value = serde_json::from_str(
        &ureq::post(&format!("{base}/mcp")).set("Authorization", &format!("Bearer {tok}")).send_string(&json!({"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"humming_cleanup_text","arguments":{"text":"um check the pull request, no wait, merge the pull request"}}}).to_string()).unwrap().into_string().unwrap(),
    ).unwrap();

    srv.stop();
    let _ = std::fs::remove_dir_all(&dir);

    let report = json!({
        "loopback_devices_discovered": loopbacks,
        "engine": {
            "model": m.id,
            "provider": engine.active_provider,
            "load_ms": engine.load_ms,
        },
        "dictation": {
            "you_raw": you_raw,
            "you_clean": you_clean,
            "history_stats": stats,
        },
        "meeting": {
            "title": "Colab Virtual-Audio E2E Meeting",
            "remote_raw": rem_raw,
            "remote_clean": rem_clean,
            "digest": digest,
            "markdown_preview": meeting_md,
        },
        "whisper_mode": {
            "input_rms_dbfs": quiet_rms_db,
            "default_vad_kept_samples": default_kept.len(),
            "whisper_vad_kept_samples": whisper_kept.len(),
            "boosted_rms_dbfs": boosted_rms_db,
            "boosted_transcript": whisper_raw,
        },
        "command_mode_offline": {
            "seed": seed,
            "command": "change today to tomorrow",
            "action": format!("{cmd_act:?}"),
        },
        "local_api_and_mcp": {
            "health": health,
            "meetings_count": meetings_resp["meetings"].as_array().map(|a| a.len()).unwrap_or(0),
            "history_count": history_resp["entries"].as_array().map(|a| a.len()).unwrap_or(0),
            "mcp_protocol_version": mcp_init["result"]["protocolVersion"],
            "mcp_tools_count": mcp_tools["result"]["tools"].as_array().map(|a| a.len()).unwrap_or(0),
            "mcp_get_meeting_has_speakers": mcp_get_meeting["result"]["content"][0]["text"].as_str().map(|s| s.contains("[00:03 · You]") && s.contains("[00:11 · Remote]")).unwrap_or(false),
            "mcp_cleanup_result": mcp_cleanup["result"]["content"][0]["text"],
        }
    });
    if let Some(parent) = Path::new(&out_path).parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    std::fs::write(&out_path, serde_json::to_string_pretty(&report).unwrap()).expect("write HUMMING_E2E_OUT");
    println!("COLAB_HEADLESS_E2E_OK out={}", out_path.display());
}
