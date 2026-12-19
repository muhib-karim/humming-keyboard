//! Shared HTTP + MCP JSON-RPC dispatch backend across live server (`lib.rs`), CLI (`cli.rs`), and E2E (`headless_e2e.rs`).

use crate::history::Entry;
use crate::local_api::{self, HttpRequest, HttpResponse, StreamStore};
use crate::meetings::{self, Meeting};
use crate::settings::Settings;
use crate::{llm, mcp, stt, text_cleanup};
use serde_json::{json, Value};
use std::sync::Arc;

pub trait ApiBackend {
    fn settings(&self) -> Settings;
    fn meetings_list(&self) -> Vec<Meeting>;
    fn get_meeting(&self, id: u64) -> Option<Meeting>;
    fn search_meetings(&self, query: &str, max_hits: usize) -> Vec<String>;
    fn history_entries(&self) -> Vec<Entry>;
    fn status(&self) -> Value;
    fn transcribe_wav_path(&self, path: &str, clean: bool, app: Option<&str>) -> Result<Value, (u16, String)>;
    fn health(&self) -> Value { self.status() }
    fn transcribe_wav_bytes(&self, _bytes: &[u8], _clean: bool, _app: Option<&str>) -> Result<Value, (u16, String)> { Err((501, "not supported".into())) }
    fn transcribe_pcm_16k(&self, _samples: Vec<f32>, _clean: bool, _app: Option<&str>) -> Result<Value, (u16, String)> { Err((501, "not supported".into())) }
    fn streams(&self) -> Option<Arc<StreamStore>> { None }
    fn stream_partial(&self, _id: &str, _settings: &Settings) -> Option<String> { None }
}

pub fn cleanup_with_context(raw: &str, s: &Settings, app: Option<&str>, clipboard: Option<&str>) -> String {
    let (date_str, time_str) = text_cleanup::format_utc_date_time(crate::now_ms() / 1000);
    let cleaned = crate::finalize_text_with_context(raw, s, app, &date_str, &time_str, clipboard);
    llm::polish_dictation(&cleaned, s, app).trim_end().to_string()
}

fn parse_app_profile(raw: &str) -> Option<text_cleanup::AppProfile> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "default" | "none" => Some(text_cleanup::AppProfile::Default),
        "code" => Some(text_cleanup::AppProfile::Code),
        "terminal" | "shell" => Some(text_cleanup::AppProfile::Terminal),
        "chat" | "casual" => Some(text_cleanup::AppProfile::Chat),
        "formal" | "email" => Some(text_cleanup::AppProfile::Formal),
        _ => None,
    }
}

fn app_profile_name(profile: text_cleanup::AppProfile) -> &'static str {
    match profile {
        text_cleanup::AppProfile::Default => "default",
        text_cleanup::AppProfile::Code => "code",
        text_cleanup::AppProfile::Terminal => "terminal",
        text_cleanup::AppProfile::Chat => "chat",
        text_cleanup::AppProfile::Formal => "formal",
    }
}

pub fn process_text_value(parsed: &Value, settings: &Settings) -> Result<Value, String> {
    let input = parsed["text"].as_str().ok_or_else(|| "JSON body must include text string".to_string())?;
    let app = parsed["app"].as_str().map(str::trim).filter(|s| !s.is_empty());
    let resolved_profile = match parsed["profile"].as_str().map(str::trim).filter(|s| !s.is_empty()) {
        Some(raw) => parse_app_profile(raw).ok_or_else(|| format!("unknown profile: {raw}"))?,
        None if app.is_some() && settings.auto_app_profiles => settings.resolve_app_profile(app),
        None if app.is_some() => text_cleanup::detect_app_profile(app),
        None => text_cleanup::AppProfile::Default,
    };
    let mut s = settings.clone();
    s.trailing_space = false;
    s.auto_app_profiles = false;
    if let Some(rf) = parsed["remove_fillers"].as_bool() { s.remove_fillers = rf; }
    if resolved_profile == text_cleanup::AppProfile::Code { s.dev_vocab_pack = true; }
    let want_spoken = parsed["spoken_numbers"].as_bool().unwrap_or(false);
    let protected: Vec<&str> = s.dictionary.iter().map(|d| d.written.as_str()).collect();
    let prepared = if want_spoken {
        humming_core_fast::spoken_numbers::spoken_numbers(input, &protected)
    } else {
        input.to_string()
    };
    let (date_str, time_str) = text_cleanup::format_utc_date_time(crate::now_ms() / 1000);
    let mut out = crate::finalize_text_with_context(&prepared, &s, app, &date_str, &time_str, None);
    if resolved_profile != text_cleanup::AppProfile::Default {
        out = text_cleanup::apply_app_profile(&out, resolved_profile);
    }
    let changed = out != input;
    Ok(json!({ "text": out, "profile": app_profile_name(resolved_profile), "changed": changed }))
}

fn to_pretty_json<T: serde::Serialize>(v: &T) -> Result<String, String> { serde_json::to_string_pretty(v).map_err(|e| e.to_string()) }
fn req_str<'a>(args: &'a Value, key: &str) -> Result<&'a str, String> { args[key].as_str().ok_or_else(|| format!("missing {key} string")) }
fn req_id(args: &Value) -> Result<u64, String> { args["id"].as_u64().ok_or_else(|| "missing integer id".to_string()) }
fn json_result(res: Result<Value, (u16, String)>) -> HttpResponse {
    match res { Ok(v) => HttpResponse::json(200, &v), Err((c, m)) => HttpResponse::err(c, m) }
}
fn dict_terms(s: Settings) -> Vec<String> { s.dictionary.into_iter().map(|d| d.written).collect() }

pub fn dispatch_mcp_tool<B: ApiBackend>(backend: &B, name: &str, args: &Value) -> Result<String, String> {
    match name {
        "humming_list_meetings" => {
            let limit = args["limit"].as_u64().unwrap_or(20).clamp(1, 100) as usize;
            let rows: Vec<Value> = backend.meetings_list().into_iter().take(limit).map(|m| json!({
                "id": m.id, "title": m.title, "started_ms": m.started_ms, "ended_ms": m.ended_ms,
                "segments": m.segments.len(), "has_summary": !m.summary.trim().is_empty(),
            })).collect();
            to_pretty_json(&rows)
        }
        "humming_get_meeting" => {
            let id = req_id(args)?;
            backend.get_meeting(id).map(|m| meetings::to_markdown(&m)).ok_or_else(|| format!("meeting {id} not found"))
        }
        "humming_search_meetings" => {
            let hits = backend.search_meetings(req_str(args, "query")?, args["max_hits"].as_u64().unwrap_or(12).clamp(1, 50) as usize);
            Ok(if hits.is_empty() { "No matching notes or transcript segments found.".into() } else { hits.join("\n") })
        }
        "humming_list_history" => {
            let limit = args["limit"].as_u64().unwrap_or(20).clamp(1, 100) as usize;
            let q = args["query"].as_str().map(|s| s.trim().to_lowercase()).filter(|s| !s.is_empty());
            let rows: Vec<Entry> = backend.history_entries().into_iter()
                .filter(|e| q.as_deref().map(|p| e.text.to_lowercase().contains(p)).unwrap_or(true)).take(limit).collect();
            to_pretty_json(&rows)
        }
        "humming_cleanup_text" => Ok(cleanup_with_context(req_str(args, "text")?, &backend.settings(), args["app"].as_str(), args["clipboard"].as_str())),
        "humming_process_text" => to_pretty_json(&process_text_value(args, &backend.settings())?),
        "humming_transliterate_bangla" => Ok(humming_core_fast::bangla::transliterate(req_str(args, "text")?)),
        "humming_autocorrect" => {
            let (word, max_dist, limit) = (req_str(args, "word")?, args["max_dist"].as_u64().unwrap_or(2) as usize, args["limit"].as_u64().unwrap_or(5) as usize);
            to_pretty_json(&local_api::autocorrect_words(word, max_dist, limit, &dict_terms(backend.settings())))
        }
        "humming_catchup_meeting" => {
            let (id, win) = (req_id(args)?, args["window_minutes"].as_u64().unwrap_or(5));
            backend.get_meeting(id).map(|m| meetings::catchup_digest(&m, win)).ok_or_else(|| format!("meeting {id} not found"))
        }
        "humming_get_status" => to_pretty_json(&backend.status()),
        "humming_transcribe_file" => {
            let val = backend.transcribe_wav_path(req_str(args, "wav_path")?, args["clean"].as_bool().unwrap_or(true), args["app"].as_str()).map_err(|(_, m)| m)?;
            to_pretty_json(&val)
        }
        other => Err(format!("unknown tool: {other}")),
    }
}

pub fn dispatch_http<B: ApiBackend>(backend: &B, token: &str, req: HttpRequest) -> HttpResponse {
    if req.method == "GET" && req.path == "/health" { return HttpResponse::json(200, &backend.health()); }
    if !local_api::authorized(&req, token) { return HttpResponse::err(401, "missing or invalid Bearer token"); }
    match (req.method.as_str(), req.path.as_str()) {
        ("GET", "/v1/meetings") => HttpResponse::json(200, &json!({ "meetings": backend.meetings_list() })),
        ("GET", "/v1/history") => HttpResponse::json(200, &json!({ "entries": backend.history_entries() })),
        ("POST", "/mcp") => {
            let (status, payload) = mcp::dispatch(&req.body, |n, a| dispatch_mcp_tool(backend, n, a));
            HttpResponse::json(status, &payload)
        }
        ("POST", "/v1/cleanup") => {
            let Ok(body) = serde_json::from_slice::<Value>(&req.body) else { return HttpResponse::err(400, "invalid JSON"); };
            let text = cleanup_with_context(body["text"].as_str().unwrap_or(""), &backend.settings(), body["app"].as_str(), body["clipboard"].as_str());
            HttpResponse::json(200, &json!({ "text": text }))
        }
        ("POST", "/v1/process") => local_api::handle_process(&req.body, |v| process_text_value(v, &backend.settings())),
        ("POST", "/v1/bangla") => local_api::handle_bangla(&req.body),
        ("POST", "/v1/autocorrect") => local_api::handle_autocorrect(&req.body, &dict_terms(backend.settings())),
        ("POST", "/v1/transcribe") => {
            if req.headers.get("content-type").is_some_and(|v| v.to_lowercase().contains("application/json")) {
                let Ok(body) = serde_json::from_slice::<Value>(&req.body) else { return HttpResponse::err(400, "invalid JSON"); };
                let Some(path) = body["wav_path"].as_str() else { return HttpResponse::err(400, "JSON body must include wav_path"); };
                json_result(backend.transcribe_wav_path(path, body["clean"].as_bool().unwrap_or(true), body["app"].as_str()))
            } else {
                let clean = req.query.get("clean").map(|v| v != "false" && v != "0").unwrap_or(true);
                json_result(backend.transcribe_wav_bytes(&req.body, clean, req.query.get("app").map(String::as_str)))
            }
        }
        ("POST", "/v1/streams") => {
            let Some(streams) = backend.streams() else { return HttpResponse::err(404, "not found"); };
            let body: Value = if req.body.is_empty() { json!({}) } else {
                match serde_json::from_slice(&req.body) { Ok(v) => v, Err(e) => return HttpResponse::err(400, format!("invalid JSON: {e}")) }
            };
            let sr = body["sample_rate"].as_u64().unwrap_or(stt::SAMPLE_RATE as u64) as u32;
            match streams.create(sr, body["clean"].as_bool().unwrap_or(true), body["app"].as_str().map(str::to_string), crate::now_ms()) {
                Ok(stream_id) => HttpResponse::json(200, &json!({ "stream_id": stream_id, "sample_rate": sr })),
                Err(e) => HttpResponse::err(400, e),
            }
        }
        ("POST", path) => {
            let Some((id, action)) = local_api::resolve_stream_route(path) else { return HttpResponse::err(404, "not found"); };
            let Some(streams) = backend.streams() else { return HttpResponse::err(404, "not found"); };
            match action {
                "audio" => match streams.append_bytes(id, &req.body, crate::now_ms()) {
                    Ok(total) => {
                        let want_partial = req.query.get("partial").is_some_and(|v| v == "1" || v.eq_ignore_ascii_case("true"));
                        let partial = (want_partial && total >= 8_000).then(|| backend.stream_partial(id, &backend.settings())).flatten();
                        HttpResponse::json(200, &json!({ "stream_id": id, "buffered_ms": total as u64 * 1000 / stt::SAMPLE_RATE as u64, "partial": partial }))
                    }
                    Err(e) => HttpResponse::err(if e.contains("not found") { 404 } else { 400 }, e),
                },
                "finish" => match streams.finish(id) {
                    Ok((samples, clean, app)) => json_result(backend.transcribe_pcm_16k(samples, clean, app.as_deref())),
                    Err(e) => HttpResponse::err(404, e),
                },
                _ => HttpResponse::err(404, "not found"),
            }
        }
        ("GET", _) => HttpResponse::err(404, "not found"),
        _ => HttpResponse::err(405, "method not allowed"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn process_text_applies_cleanup_profile_and_flags() {
        let s = Settings::default();
        let basic = process_text_value(&json!({ "text": "um so i think we should ship it" }), &s).unwrap();
        assert_eq!((basic["profile"].as_str(), basic["changed"].as_bool()), (Some("default"), Some(true)));
        assert!(basic["text"].as_str().unwrap().contains("I think") && !basic["text"].as_str().unwrap().to_lowercase().starts_with("um"));

        let keep_fillers = process_text_value(&json!({ "text": "um so i think", "remove_fillers": false, "spoken_numbers": true }), &s).unwrap();
        assert!(keep_fillers["text"].as_str().unwrap().to_lowercase().starts_with("um"));

        let term = process_text_value(&json!({ "text": "run git status", "profile": "terminal" }), &s).unwrap();
        assert_eq!((term["text"].as_str(), term["profile"].as_str(), term["changed"].as_bool()), (Some("run git status"), Some("terminal"), Some(false)));

        let chat = process_text_value(&json!({ "text": "sounds good to me", "app": "Slack" }), &s).unwrap();
        assert_eq!((chat["text"].as_str(), chat["profile"].as_str(), chat["changed"].as_bool()), (Some("Sounds good to me"), Some("chat"), Some(true)));

        assert!(process_text_value(&json!({}), &s).is_err());
        assert!(process_text_value(&json!({ "text": "hi", "profile": "unknown" }), &s).is_err());
    }
}
