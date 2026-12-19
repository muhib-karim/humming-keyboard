//! Optional authenticated local HTTP transcription & cleanup service on 127.0.0.1 (off by default).

use humming_core_fast::autocorrect::{damerau_levenshtein, AutocorrectEngine};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::fs::OpenOptions;
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock};
use std::time::Duration;

const MAX_BODY_BYTES: usize = 32 * 1024 * 1024;
pub const MAX_STREAMS: usize = 4;
pub const MAX_STREAM_SAMPLES: usize = 16_000 * 600;
pub const STREAM_TTL_MS: u64 = 300_000;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct DiscoveryInfo {
    pub port: u16,
    pub token: String,
    pub api_version: u32,
    pub version: String,
    pub pid: u32,
    pub base_url: String,
    pub mcp: String,
}

/// Writes `local-api.json` atomically with owner-only `0600` permissions on Unix.
pub fn write_discovery_file(dir: &Path, port: u16, token: &str, version: &str) -> Result<PathBuf, String> {
    std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    let info = DiscoveryInfo {
        port, token: token.into(), api_version: 1, version: version.into(),
        pid: std::process::id(), base_url: format!("http://127.0.0.1:{port}"), mcp: "/mcp".into(),
    };
    let body = serde_json::to_vec_pretty(&info).map_err(|e| e.to_string())?;
    let (tmp, dest) = (dir.join("local-api.json.tmp"), dir.join("local-api.json"));
    let _ = std::fs::remove_file(&tmp);
    let mut opts = OpenOptions::new();
    opts.write(true).create(true).truncate(true);
    #[cfg(unix)]
    { use std::os::unix::fs::OpenOptionsExt; opts.mode(0o600); }
    let mut f = opts.open(&tmp).map_err(|e| e.to_string())?;
    f.write_all(&body).and_then(|_| f.flush()).and_then(|_| f.sync_all()).map_err(|e| e.to_string())?;
    drop(f);
    std::fs::rename(&tmp, &dest).map_err(|e| e.to_string())?;
    Ok(dest)
}

pub fn read_discovery_file(dir: &Path) -> Option<DiscoveryInfo> {
    serde_json::from_str(&std::fs::read_to_string(dir.join("local-api.json")).ok()?).ok()
}

pub fn remove_discovery_file(dir: &Path) {
    let _ = std::fs::remove_file(dir.join("local-api.json"));
    let _ = std::fs::remove_file(dir.join("local-api.json.tmp"));
}

pub fn resolve_stream_route(path: &str) -> Option<(&str, &str)> {
    let (id, action) = path.strip_prefix("/v1/streams/")?.split_once('/')?;
    (!id.is_empty() && !id.contains('/') && matches!(action, "audio" | "finish")).then_some((id, action))
}

struct StreamSession { sample_rate: u32, clean: bool, app: Option<String>, samples_16k: Vec<f32>, last_touch_ms: u64 }

pub struct StreamStore {
    sessions: Mutex<HashMap<String, StreamSession>>,
    next_id: AtomicU64,
    max_streams: usize,
    max_samples: usize,
    ttl_ms: u64,
}

impl Default for StreamStore {
    fn default() -> Self { Self::with_limits(MAX_STREAMS, MAX_STREAM_SAMPLES, STREAM_TTL_MS) }
}

impl StreamStore {
    pub fn with_limits(max_streams: usize, max_samples: usize, ttl_ms: u64) -> Self {
        Self { sessions: Mutex::new(HashMap::new()), next_id: AtomicU64::new(0), max_streams, max_samples, ttl_ms }
    }
    fn lock(&self) -> Result<MutexGuard<'_, HashMap<String, StreamSession>>, String> {
        self.sessions.lock().map_err(|_| "stream store lock poisoned".to_string())
    }
    fn evict_expired(&self, map: &mut HashMap<String, StreamSession>, now_ms: u64) {
        map.retain(|_, s| now_ms.saturating_sub(s.last_touch_ms) <= self.ttl_ms);
    }
    pub fn create(&self, sample_rate: u32, clean: bool, app: Option<String>, now_ms: u64) -> Result<String, String> {
        if !(8_000..=192_000).contains(&sample_rate) { return Err("sample_rate must be between 8000 and 192000 Hz".into()); }
        let mut map = self.lock()?;
        self.evict_expired(&mut map, now_ms);
        if map.len() >= self.max_streams { return Err(format!("too many active streams (max {})", self.max_streams)); }
        let id = format!("s{}-{now_ms}", self.next_id.fetch_add(1, Ordering::Relaxed) + 1);
        map.insert(id.clone(), StreamSession { sample_rate, clean, app, samples_16k: Vec::new(), last_touch_ms: now_ms });
        Ok(id)
    }
    pub fn append_bytes(&self, id: &str, raw_bytes: &[u8], now_ms: u64) -> Result<usize, String> {
        let session_rate = {
            let mut map = self.lock()?;
            self.evict_expired(&mut map, now_ms);
            map.get(id).map(|s| s.sample_rate).ok_or_else(|| format!("stream {id} not found"))?
        };
        let (pcm, rate) = if raw_bytes.get(0..4) == Some(b"RIFF") { parse_wav_bytes(raw_bytes)? }
            else { (raw_bytes.chunks_exact(2).map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0).collect(), session_rate) };
        let chunk_16k = if rate == 16_000 { pcm } else { humming_core::dsp::resample_sinc(&pcm, rate, 16_000) };
        let mut map = self.lock()?;
        let s = map.get_mut(id).ok_or_else(|| format!("stream {id} not found"))?;
        if s.samples_16k.len().saturating_add(chunk_16k.len()) > self.max_samples { return Err("stream audio buffer limit exceeded".into()); }
        s.samples_16k.extend_from_slice(&chunk_16k);
        s.last_touch_ms = now_ms;
        Ok(s.samples_16k.len())
    }
    pub fn snapshot_tail(&self, id: &str, max_samples: usize) -> Result<Vec<f32>, String> {
        let map = self.lock()?;
        let s = map.get(id).ok_or_else(|| format!("stream {id} not found"))?;
        Ok(s.samples_16k[s.samples_16k.len().saturating_sub(max_samples)..].to_vec())
    }
    pub fn finish(&self, id: &str) -> Result<(Vec<f32>, bool, Option<String>), String> {
        let s = self.lock()?.remove(id).ok_or_else(|| format!("stream {id} not found"))?;
        Ok((s.samples_16k, s.clean, s.app))
    }
}

#[derive(Debug)]
pub struct HttpRequest { pub method: String, pub path: String, pub query: HashMap<String, String>, pub headers: HashMap<String, String>, pub body: Vec<u8> }
pub struct HttpResponse { pub status: u16, pub body: String }

impl HttpResponse {
    pub fn json(status: u16, v: &Value) -> Self { Self { status, body: v.to_string() } }
    pub fn err(status: u16, msg: impl Into<String>) -> Self { Self::json(status, &json!({ "error": msg.into() })) }
}

pub fn generate_token() -> String {
    use sha2::{Digest, Sha256};
    use std::collections::hash_map::RandomState;
    use std::hash::{BuildHasher, Hasher};
    static COUNTER: AtomicU64 = AtomicU64::new(0);
    let mut h = Sha256::new();
    #[cfg(unix)]
    if let Ok(mut f) = std::fs::File::open("/dev/urandom") {
        let mut rnd = [0u8; 32];
        if f.read_exact(&mut rnd).is_ok() { h.update(rnd); }
    }
    for salt in 0u64..4 {
        let mut hasher = RandomState::new().build_hasher();
        hasher.write_u64(salt);
        h.update(hasher.finish().to_le_bytes());
    }
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or(0);
    h.update(now.to_le_bytes());
    h.update(std::process::id().to_le_bytes());
    h.update(COUNTER.fetch_add(1, Ordering::Relaxed).to_le_bytes());
    hex::encode(&h.finalize()[..16])
}

pub fn constant_time_eq(a: &[u8], b: &[u8]) -> bool {
    a.len() == b.len() && a.iter().zip(b).fold(0u8, |d, (&x, &y)| d | (x ^ y)) == 0
}

pub fn authorized(req: &HttpRequest, expected_token: &str) -> bool {
    if expected_token.is_empty() { return false; }
    let Some(val) = req.headers.get("authorization") else { return false };
    let Some(tok) = val.strip_prefix("Bearer ").or_else(|| val.strip_prefix("bearer ")) else { return false };
    constant_time_eq(tok.trim().as_bytes(), expected_token.as_bytes())
}

const CORE_ENGLISH_LEXICON: &[&str] = &[
    "accuracy", "benchmark", "branch", "browser", "clipboard", "commit", "deploy", "dictionary", "document",
    "hello", "history", "humming", "keyboard", "keyboards", "latency", "meeting", "meetings", "message",
    "microphone", "offline", "parakeet", "phonetic", "project", "refactor", "release", "schedule", "settings",
    "shortcut", "summary", "template", "terminal", "testing", "transcript", "transliterate", "update", "whisper",
    "window", "workspace", "world",
];

fn base_autocorrect() -> &'static AutocorrectEngine {
    static ENGINE: OnceLock<AutocorrectEngine> = OnceLock::new();
    ENGINE.get_or_init(|| {
        let mut lex = String::new();
        for &w in CORE_ENGLISH_LEXICON { lex.push_str(w); lex.push_str("\t1000\n"); }
        for &w in humming_core::vocab::DEV_VOCAB_PACK {
            if !w.contains(char::is_whitespace) { lex.push_str(w); lex.push_str("\t500\n"); }
        }
        AutocorrectEngine::from_lexicon(&lex)
    })
}

pub fn autocorrect_words(word: &str, max_dist: usize, limit: usize, extra_terms: &[String]) -> Vec<String> {
    let q = word.trim();
    if q.is_empty() { return Vec::new(); }
    let (dist, lim) = ((max_dist as u32).clamp(1, 3), limit.clamp(1, 20));
    let base = base_autocorrect().suggest(q, dist, lim);
    if extra_terms.is_empty() { return base.into_iter().map(|s| s.word).collect(); }
    let mut merged: HashMap<String, (u32, u32)> = base.into_iter().map(|s| (s.word, (s.distance, s.freq))).collect();
    let q_low = q.to_ascii_lowercase();
    for t in extra_terms {
        let trimmed = t.trim();
        if trimmed.is_empty() || trimmed.contains(char::is_whitespace) { continue; }
        let w = trimmed.to_ascii_lowercase();
        let d = damerau_levenshtein(&q_low, &w);
        if d <= dist { merged.entry(w).and_modify(|e| { e.0 = e.0.min(d); e.1 = e.1.max(2000); }).or_insert((d, 2000)); }
    }
    let mut ranked: Vec<(String, u32, u32)> = merged.into_iter().map(|(w, (d, f))| (w, d, f)).collect();
    ranked.sort_by(|a, b| a.1.cmp(&b.1).then_with(|| b.2.cmp(&a.2)).then_with(|| a.0.cmp(&b.0)));
    ranked.truncate(lim);
    ranked.into_iter().map(|(w, _, _)| w).collect()
}

pub fn handle_bangla(body: &[u8]) -> HttpResponse {
    let Ok(parsed) = serde_json::from_slice::<Value>(body) else { return HttpResponse::err(400, "invalid JSON"); };
    let Some(text) = parsed["text"].as_str() else { return HttpResponse::err(400, "JSON body must include text string"); };
    HttpResponse::json(200, &json!({ "bangla": humming_core_fast::bangla::transliterate(text) }))
}

pub fn handle_autocorrect(body: &[u8], extra_terms: &[String]) -> HttpResponse {
    let Ok(parsed) = serde_json::from_slice::<Value>(body) else { return HttpResponse::err(400, "invalid JSON"); };
    let Some(word) = parsed["word"].as_str() else { return HttpResponse::err(400, "JSON body must include word string"); };
    let (max_dist, limit) = (parsed["max_dist"].as_u64().unwrap_or(2) as usize, parsed["limit"].as_u64().unwrap_or(5) as usize);
    HttpResponse::json(200, &json!({ "suggestions": autocorrect_words(word, max_dist, limit, extra_terms) }))
}

pub fn handle_process<F>(body: &[u8], process: F) -> HttpResponse
where
    F: FnOnce(&Value) -> Result<Value, String>,
{
    let Ok(parsed) = serde_json::from_slice::<Value>(body) else { return HttpResponse::err(400, "invalid JSON"); };
    match process(&parsed) {
        Ok(val) => HttpResponse::json(200, &val),
        Err(msg) => HttpResponse::err(400, msg),
    }
}

fn downmix(raw: &[u8], width: usize, ch: usize, decode: impl Fn(&[u8]) -> f32) -> Vec<f32> {
    raw.chunks_exact(width * ch).map(|f| f.chunks_exact(width).map(&decode).sum::<f32>() / ch as f32).collect()
}

pub fn parse_wav_bytes(data: &[u8]) -> Result<(Vec<f32>, u32), String> {
    if data.len() < 44 || &data[0..4] != b"RIFF" || &data[8..12] != b"WAVE" { return Err("not a valid RIFF/WAVE file".into()); }
    let (mut pos, mut fmt_tag, mut channels, mut sample_rate, mut bits, mut audio_slice) = (12usize, 0u16, 0u16, 0u32, 0u16, None);
    while pos + 8 <= data.len() {
        let id = &data[pos..pos + 4];
        let size = u32::from_le_bytes([data[pos + 4], data[pos + 5], data[pos + 6], data[pos + 7]]) as usize;
        let (start, end) = (pos + 8, (pos + 8).saturating_add(size).min(data.len()));
        if id == b"fmt " && end - start >= 16 {
            fmt_tag = u16::from_le_bytes([data[start], data[start + 1]]);
            channels = u16::from_le_bytes([data[start + 2], data[start + 3]]);
            sample_rate = u32::from_le_bytes([data[start + 4], data[start + 5], data[start + 6], data[start + 7]]);
            bits = u16::from_le_bytes([data[start + 14], data[start + 15]]);
        } else if id == b"data" { audio_slice = Some(&data[start..end]); break; }
        pos = end + (size & 1);
    }
    let raw = audio_slice.ok_or_else(|| "WAV missing data chunk".to_string())?;
    if channels == 0 || sample_rate == 0 { return Err("WAV missing valid fmt chunk".into()); }
    let samples = match (fmt_tag, bits) {
        (1, 16) => downmix(raw, 2, channels as usize, |c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0),
        (3, 32) => downmix(raw, 4, channels as usize, |c| f32::from_le_bytes([c[0], c[1], c[2], c[3]])),
        _ => return Err(format!("unsupported WAV format (tag={fmt_tag}, bits={bits}); send 16-bit PCM or 32-bit float")),
    };
    Ok((samples, sample_rate))
}

pub fn read_request(stream: &mut TcpStream) -> Result<HttpRequest, String> {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
    let (mut buf, mut tmp) = (Vec::with_capacity(4096), [0u8; 4096]);
    let header_end = loop {
        if buf.len() > 64 * 1024 { return Err("headers too large".into()); }
        let n = stream.read(&mut tmp).map_err(|e| e.to_string())?;
        if n == 0 { return Err("unexpected EOF".into()); }
        buf.extend_from_slice(&tmp[..n]);
        if let Some(idx) = buf.windows(4).position(|w| w == b"\r\n\r\n") { break idx; }
    };
    let head = std::str::from_utf8(&buf[..header_end]).map_err(|_| "invalid UTF-8 headers")?;
    let mut lines = head.split("\r\n");
    let mut parts = lines.next().ok_or("empty request")?.split_whitespace();
    let (method, target) = (parts.next().ok_or("missing method")?.to_string(), parts.next().ok_or("missing target")?);
    let (path, query) = match target.split_once('?') {
        Some((p, q)) => (p.to_string(), q.split('&').filter_map(|x| x.split_once('=')).filter(|(k, _)| !k.is_empty()).map(|(k, v)| (k.into(), v.replace("%20", " "))).collect()),
        None => (target.to_string(), HashMap::new()),
    };
    let headers: HashMap<String, String> = lines.filter_map(|l| l.split_once(':')).map(|(k, v)| (k.trim().to_ascii_lowercase(), v.trim().into())).collect();
    let content_len: usize = headers.get("content-length").and_then(|v| v.parse().ok()).unwrap_or(0);
    if content_len > MAX_BODY_BYTES { return Err("request body exceeds 32 MB limit".into()); }
    let mut body = buf[header_end + 4..].to_vec();
    while body.len() < content_len {
        let want = (content_len - body.len()).min(tmp.len());
        let n = stream.read(&mut tmp[..want]).map_err(|e| e.to_string())?;
        if n == 0 { break; }
        body.extend_from_slice(&tmp[..n]);
    }
    body.truncate(content_len);
    Ok(HttpRequest { method, path, query, headers, body })
}

fn write_response(stream: &mut TcpStream, resp: HttpResponse) {
    let reason = match resp.status {
        200 => "OK", 202 => "Accepted", 400 => "Bad Request", 401 => "Unauthorized",
        404 => "Not Found", 405 => "Method Not Allowed", 503 => "Service Unavailable", _ => "Internal Server Error",
    };
    let raw = format!("HTTP/1.1 {} {}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}", resp.status, reason, resp.body.len(), resp.body);
    let _ = stream.write_all(raw.as_bytes());
}

pub struct ServerHandle { stop: Arc<AtomicBool>, pub port: u16 }
impl ServerHandle { pub fn stop(&self) { self.stop.store(true, Ordering::SeqCst); } }

pub fn start<F>(port: u16, handler: F) -> Result<ServerHandle, String>
where
    F: Fn(HttpRequest) -> HttpResponse + Send + Sync + 'static,
{
    let listener = TcpListener::bind(("127.0.0.1", port)).map_err(|e| format!("cannot bind 127.0.0.1:{port}: {e}"))?;
    let actual_port = listener.local_addr().map(|a| a.port()).unwrap_or(port);
    listener.set_nonblocking(true).map_err(|e| e.to_string())?;
    let (stop, active, handler) = (Arc::new(AtomicBool::new(false)), Arc::new(AtomicUsize::new(0)), Arc::new(handler));
    let flag = stop.clone();
    std::thread::Builder::new().name("humming-local-api".into()).spawn(move || {
        while !flag.load(Ordering::SeqCst) {
            match listener.accept() {
                Ok((mut stream, _)) => {
                    let _ = stream.set_nonblocking(false);
                    let _ = stream.set_write_timeout(Some(Duration::from_secs(10)));
                    if active.fetch_add(1, Ordering::AcqRel) >= 32 {
                        active.fetch_sub(1, Ordering::AcqRel);
                        write_response(&mut stream, HttpResponse::err(503, "server busy"));
                        continue;
                    }
                    let (h, active_ref) = (handler.clone(), active.clone());
                    if std::thread::Builder::new().name("humming-local-api-conn".into()).spawn(move || {
                        let resp = read_request(&mut stream).map(|r| h(r)).unwrap_or_else(|e| HttpResponse::err(400, e));
                        write_response(&mut stream, resp);
                        active_ref.fetch_sub(1, Ordering::AcqRel);
                    }).is_err() { active.fetch_sub(1, Ordering::AcqRel); }
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => std::thread::sleep(Duration::from_millis(50)),
                Err(_) => break,
            }
        }
    }).map_err(|e| e.to_string())?;
    Ok(ServerHandle { stop, port: actual_port })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn make_pcm16_wav(samples: &[i16], rate: u32, channels: u16) -> Vec<u8> {
        let dl = (samples.len() * 2) as u32;
        let mut out = Vec::with_capacity(44 + dl as usize);
        out.extend_from_slice(b"RIFF"); out.extend_from_slice(&(36 + dl).to_le_bytes());
        out.extend_from_slice(b"WAVEfmt "); out.extend_from_slice(&16u32.to_le_bytes());
        out.extend_from_slice(&1u16.to_le_bytes()); out.extend_from_slice(&channels.to_le_bytes());
        out.extend_from_slice(&rate.to_le_bytes()); out.extend_from_slice(&(rate * channels as u32 * 2).to_le_bytes());
        out.extend_from_slice(&(channels * 2).to_le_bytes()); out.extend_from_slice(&16u16.to_le_bytes());
        out.extend_from_slice(b"data"); out.extend_from_slice(&dl.to_le_bytes());
        for &s in samples { out.extend_from_slice(&s.to_le_bytes()); }
        out
    }

    #[test]
    fn parses_mono_and_stereo_wav_bytes() {
        let (s, r) = parse_wav_bytes(&make_pcm16_wav(&[0, 16384, -16384], 16_000, 1)).unwrap();
        assert_eq!((r, s.len()), (16_000, 3));
        assert!((s[1] - 0.5).abs() < 1e-3);
        let (s2, r2) = parse_wav_bytes(&make_pcm16_wav(&[16384, -16384, 16384, 16384], 48_000, 2)).unwrap();
        assert_eq!((r2, s2.len()), (48_000, 2));
        assert!(s2[0].abs() < 1e-3 && (s2[1] - 0.5).abs() < 1e-3);
    }

    #[test]
    fn loopback_server_enforces_bearer_auth() {
        let token = "secret-token-123".to_string();
        let tok_clone = token.clone();
        let srv = start(0, move |req| {
            if req.method == "GET" && req.path == "/health" { return HttpResponse::json(200, &json!({ "ok": true })); }
            if !authorized(&req, &tok_clone) { return HttpResponse::err(401, "unauthorized"); }
            HttpResponse::json(200, &json!({ "path": req.path, "len": req.body.len() }))
        }).unwrap();
        let base = format!("http://127.0.0.1:{}", srv.port);
        assert_eq!(serde_json::from_str::<Value>(&ureq::get(&format!("{base}/health")).call().unwrap().into_string().unwrap()).unwrap()["ok"], true);
        assert!(matches!(ureq::post(&format!("{base}/v1/cleanup")).send_string("{}"), Err(ureq::Error::Status(401, _))));
        let authed = ureq::post(&format!("{base}/v1/cleanup")).set("Authorization", &format!("Bearer {token}")).send_string(r#"{"text":"hi"}"#).unwrap().into_string().unwrap();
        assert_eq!(serde_json::from_str::<Value>(&authed).unwrap()["path"], "/v1/cleanup");
        srv.stop();
    }

    #[test]
    fn bangla_and_autocorrect_handlers_work() {
        let b = handle_bangla(br#"{"text":"ami bangladesh"}"#);
        assert_eq!((b.status, serde_json::from_str::<Value>(&b.body).unwrap()["bangla"].as_str(), handle_bangla(b"{bad").status), (200, Some("আমি বাংলাদেশ"), 400));
        let a = handle_autocorrect(br#"{"word":"keybaord","max_dist":2,"limit":3}"#, &[]);
        assert_eq!((a.status, serde_json::from_str::<Value>(&a.body).unwrap()["suggestions"][0].as_str()), (200, Some("keyboard")));
        let custom = handle_autocorrect(br#"{"word":"anthropik","max_dist":2,"limit":3}"#, &["Anthropic".into()]);
        assert_eq!((custom.status, serde_json::from_str::<Value>(&custom.body).unwrap()["suggestions"][0].as_str(), handle_autocorrect(b"{bad", &[]).status), (200, Some("anthropic"), 400));
    }

    #[test]
    fn process_handler_validates_json_and_forwards_payload() {
        assert_eq!(handle_process(b"{bad", |_| Ok(json!({}))).status, 400);
        assert_eq!(handle_process(br#"{}"#, |_| Err("JSON body must include text string".into())).status, 400);
        let ok = handle_process(br#"{"text":"um hi","profile":"chat"}"#, |v| {
            assert_eq!((v["text"].as_str(), v["profile"].as_str()), (Some("um hi"), Some("chat")));
            Ok(json!({ "text": "Hi", "profile": "chat", "changed": true }))
        });
        let body: Value = serde_json::from_str(&ok.body).unwrap();
        assert_eq!((ok.status, body["text"].as_str(), body["profile"].as_str(), body["changed"].as_bool()), (200, Some("Hi"), Some("chat"), Some(true)));
    }

    #[test]
    fn discovery_file_round_trip_and_unix_mode_0600() {
        let dir = std::env::temp_dir().join(format!("humming-discovery-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let path = write_discovery_file(&dir, 17831, "tok-abc-123", "3.1.0").unwrap();
        assert!(path.exists());
        #[cfg(unix)]
        { use std::os::unix::fs::PermissionsExt; assert_eq!(std::fs::metadata(&path).unwrap().permissions().mode() & 0o777, 0o600); }
        let info = read_discovery_file(&dir).expect("read discovery file");
        assert_eq!((info.port, info.token.as_str(), info.api_version, info.version.as_str(), info.pid, info.base_url.as_str(), info.mcp.as_str()),
            (17831, "tok-abc-123", 1, "3.1.0", std::process::id(), "http://127.0.0.1:17831", "/mcp"));
        remove_discovery_file(&dir);
        assert!(read_discovery_file(&dir).is_none());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn stream_store_lifecycle_and_cap() {
        assert_eq!(resolve_stream_route("/v1/streams/s1-100/audio"), Some(("s1-100", "audio")));
        assert_eq!(resolve_stream_route("/v1/streams/s1-100/finish"), Some(("s1-100", "finish")));
        assert_eq!((resolve_stream_route("/v1/streams//audio"), resolve_stream_route("/v1/streams/s1/other")), (None, None));
        let store = StreamStore::with_limits(MAX_STREAMS, 2_000, STREAM_TTL_MS);
        let id1 = store.create(16_000, true, Some("Slack".into()), 1_000).unwrap();
        let pcm_bytes: Vec<u8> = [0i16, 16384, -16384, 8192].iter().flat_map(|s| s.to_le_bytes()).collect();
        assert_eq!(store.append_bytes(&id1, &pcm_bytes, 1_100).unwrap(), 4);
        assert_eq!(store.append_bytes(&id1, &make_pcm16_wav(&vec![16384i16; 480], 48_000, 1), 1_200).unwrap(), 164);
        assert_eq!(store.snapshot_tail(&id1, 100).unwrap().len(), 100);
        let (samples, clean, app) = store.finish(&id1).unwrap();
        assert_eq!((samples.len(), clean, app.as_deref()), (164, true, Some("Slack")));
        assert!(store.finish(&id1).is_err());
        for i in 0..MAX_STREAMS { store.create(16_000, false, None, 2_000 + i as u64).unwrap(); }
        assert!(store.create(16_000, false, None, 2_100).is_err());
        let after_ttl = store.create(16_000, false, None, 2_000 + STREAM_TTL_MS + 100).unwrap();
        assert!(store.append_bytes(&after_ttl, &vec![0u8; 4_002], 2_000 + STREAM_TTL_MS + 101).is_err());
        let _ = store.finish(&after_ttl);
    }
}
