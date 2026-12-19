//! Native `humming` CLI (`status`, `transcribe`, `cleanup`, `bangla`, `mcp`), bypassing GUI flags.

use crate::api_dispatch::{self, ApiBackend};
use crate::history::{Entry, History};
use crate::meetings::{Meeting, MeetingStore};
use crate::settings::Settings;
use crate::stt::SherpaEngine;
use crate::{finalize_text_for, llm, local_api, mcp, models, stt};
use serde_json::{json, Value};
use std::io::{BufRead, Read, Write};
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

const APP_IDENTIFIER: &str = "app.humming.desktop";

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum CliCommand {
    Help, Version, Status { json: bool },
    Transcribe { wav_path: Option<String>, model: Option<String>, raw: bool, app: Option<String>, json: bool },
    Cleanup { text: Option<String>, app: Option<String> }, Bangla { text: Option<String> }, Mcp,
}

#[derive(Debug, Clone)]
pub struct CliDirs { pub data_dir: PathBuf, pub config_dir: PathBuf, pub models_dir: PathBuf }

fn non_empty_env_path(key: &str) -> Option<PathBuf> { std::env::var_os(key).filter(|v| !v.is_empty()).map(PathBuf::from) }

fn default_app_dir(xdg_env: &str, unix_sub: &str) -> PathBuf {
    let _ = (xdg_env, unix_sub);
    #[cfg(target_os = "macos")]
    if let Some(home) = non_empty_env_path("HOME") { return home.join("Library/Application Support").join(APP_IDENTIFIER); }
    #[cfg(target_os = "windows")]
    if let Some(p) = non_empty_env_path("APPDATA").or_else(|| non_empty_env_path("USERPROFILE").map(|h| h.join("AppData/Roaming"))) {
        return p.join(APP_IDENTIFIER);
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    if let Some(xdg) = non_empty_env_path(xdg_env) { return xdg.join(APP_IDENTIFIER); }
    #[cfg(all(unix, not(target_os = "macos")))]
    if let Some(home) = non_empty_env_path("HOME") { return home.join(unix_sub).join(APP_IDENTIFIER); }
    std::env::temp_dir().join(APP_IDENTIFIER)
}

impl CliDirs {
    pub fn resolve() -> Self {
        let data_dir = non_empty_env_path("HUMMING_DATA_DIR").unwrap_or_else(|| default_app_dir("XDG_DATA_HOME", ".local/share"));
        let config_dir = non_empty_env_path("HUMMING_CONFIG_DIR").unwrap_or_else(|| default_app_dir("XDG_CONFIG_HOME", ".config"));
        let models_dir = non_empty_env_path("HUMMING_MODELS_DIR").unwrap_or_else(|| data_dir.join("models"));
        Self { data_dir, config_dir, models_dir }
    }
    pub fn settings_path(&self) -> PathBuf { self.config_dir.join("settings.json") }
    pub fn history_path(&self) -> PathBuf { self.data_dir.join("history.json") }
    pub fn meetings_path(&self) -> PathBuf { self.data_dir.join("meetings.json") }
}

fn take_flag<'a>(rest: &'a [String], i: &mut usize, name: &str) -> Option<&'a str> {
    let arg = rest[*i].as_str();
    if arg == name {
        *i += 1;
        rest.get(*i).map(String::as_str)
    } else {
        arg.strip_prefix(name).and_then(|s| s.strip_prefix('='))
    }
}

fn collect_positional(rest: &[String]) -> Option<String> {
    let pos: Vec<&str> = rest.iter().filter(|a| *a != "--").map(String::as_str).collect();
    (!pos.is_empty() && pos != ["-"]).then(|| pos.join(" "))
}

pub fn parse_cli_args(args: &[String]) -> Option<CliCommand> {
    match args.first()?.as_str() {
        "help" | "--help" | "-h" => Some(CliCommand::Help),
        "version" | "--version" | "-V" => Some(CliCommand::Version),
        "status" => Some(CliCommand::Status { json: args[1..].iter().any(|a| a == "--json") }),
        "transcribe" => Some(parse_transcribe_args(&args[1..])),
        "cleanup" => Some(parse_cleanup_args(&args[1..])),
        "bangla" => Some(CliCommand::Bangla { text: collect_positional(&args[1..]) }),
        "mcp" => Some(CliCommand::Mcp),
        _ => None,
    }
}

fn parse_transcribe_args(rest: &[String]) -> CliCommand {
    let (mut wav_path, mut model, mut raw, mut app, mut json, mut i) = (None, None, false, None, false, 0);
    while i < rest.len() {
        let arg = rest[i].as_str();
        if arg == "--raw" { raw = true; }
        else if arg == "--json" { json = true; }
        else if let Some(v) = take_flag(rest, &mut i, "--model") { model = Some(v.into()); }
        else if let Some(v) = take_flag(rest, &mut i, "--app") { app = Some(v.into()); }
        else if !arg.starts_with('-') && wav_path.is_none() { wav_path = Some(arg.into()); }
        i += 1;
    }
    CliCommand::Transcribe { wav_path, model, raw, app, json }
}

fn parse_cleanup_args(rest: &[String]) -> CliCommand {
    let (mut app, mut pos, mut i) = (None, Vec::new(), 0);
    while i < rest.len() {
        if let Some(v) = take_flag(rest, &mut i, "--app") { app = Some(v.into()); }
        else if rest[i] != "--" { pos.push(rest[i].as_str()); }
        i += 1;
    }
    let text = (!pos.is_empty() && pos != ["-"]).then(|| pos.join(" "));
    CliCommand::Cleanup { text, app }
}

pub fn try_run_cli() -> Option<i32> { Some(execute_command(parse_cli_args(&std::env::args().skip(1).collect::<Vec<_>>())?, &CliDirs::resolve())) }

fn usage_text() -> &'static str {
    concat!(
        "Humming Desktop CLI\n\nUSAGE:\n  humming <COMMAND> [OPTIONS]\n\nCOMMANDS:\n",
        "  status [--json]                                  Show status, daemon info, models, and stats\n",
        "  transcribe <file.wav> [--model <id>] [--raw] [--app <name>] [--json]\n",
        "                                                   Transcribe a local WAV file (reuses running daemon if active)\n",
        "  cleanup [text|-] [--app <name>]                  Clean dictated text with offline/configured rules\n",
        "  bangla [text|-]                                  Transliterate romanized Avro text to Bangla script\n",
        "  mcp                                              Run MCP JSON-RPC 2.0 server over stdio\n",
        "  version | --version | -V                         Print version\n",
        "  help | --help | -h                               Print this help\n"
    )
}

fn probe_daemon(data_dir: &Path) -> Option<(local_api::DiscoveryInfo, Value)> {
    let info = local_api::read_discovery_file(data_dir)?;
    let body = ureq::AgentBuilder::new().timeout(Duration::from_millis(600)).build().get(&format!("{}/health", info.base_url)).call().ok()?.into_string().ok()?;
    let health: Value = serde_json::from_str(&body).ok()?;
    (health["ok"].as_bool() == Some(true)).then_some((info, health))
}

pub fn run_cleanup_text(raw: &str, settings: &Settings, app: Option<&str>) -> String {
    llm::polish_dictation(&finalize_text_for(raw, settings, app), settings, app).trim_end().to_string()
}
pub fn run_bangla_text(raw: &str) -> String { humming_core_fast::bangla::transliterate(raw) }

fn read_text_arg_or_stdin(arg: Option<String>) -> Result<String, String> {
    if let Some(t) = arg { return Ok(t); }
    let mut buf = String::new();
    std::io::stdin().read_to_string(&mut buf).map_err(|e| format!("failed to read stdin: {e}"))?;
    Ok(buf.trim_end_matches(&['\r', '\n'][..]).to_string())
}

fn status_json(dirs: &CliDirs) -> Value {
    let (settings, history) = (Settings::load(&dirs.settings_path()), History::load(dirs.history_path()));
    let downloaded: Vec<&str> = models::CATALOG.iter().filter(|m| models::is_downloaded(&dirs.models_dir, m)).map(|m| m.id).collect();
    let (daemon_running, daemon_url, daemon_health) = match probe_daemon(&dirs.data_dir) {
        Some((info, health)) => (true, Some(info.base_url), Some(health)), None => (false, None, None),
    };
    json!({
        "version": env!("CARGO_PKG_VERSION"),
        "daemon": { "running": daemon_running, "base_url": daemon_url, "health": daemon_health },
        "model": settings.model, "provider": settings.stt_provider, "downloaded_models": downloaded,
        "paths": { "data_dir": dirs.data_dir.display().to_string(), "config_dir": dirs.config_dir.display().to_string(), "models_dir": dirs.models_dir.display().to_string() },
        "stats": history.stats(),
    })
}

fn cmd_status(dirs: &CliDirs, json_out: bool) -> i32 {
    let v = status_json(dirs);
    if json_out { println!("{}", serde_json::to_string_pretty(&v).unwrap_or_else(|_| v.to_string())); return 0; }
    println!("Humming {}", v["version"].as_str().unwrap_or(env!("CARGO_PKG_VERSION")));
    println!("Daemon:  {}", if v["daemon"]["running"].as_bool() == Some(true) { format!("running ({})", v["daemon"]["base_url"].as_str().unwrap_or("")) } else { "offline".into() });
    println!("Model:   {} (provider: {})", v["model"].as_str().unwrap_or(""), v["provider"].as_str().unwrap_or(""));
    let ml: Vec<&str> = v["downloaded_models"].as_array().map(|a| a.iter().filter_map(|x| x.as_str()).collect()).unwrap_or_default();
    println!("Models:  {}", if ml.is_empty() { "none downloaded".into() } else { ml.join(", ") });
    println!("Stats:   {} dictations, {} words, {} WPM", v["stats"]["total_dictations"], v["stats"]["total_words"], v["stats"]["avg_wpm"]);
    0
}

fn daemon_post(info: &local_api::DiscoveryInfo, path: &str, body: &Value) -> Result<Value, String> {
    let txt = ureq::AgentBuilder::new().timeout(Duration::from_secs(120)).build()
        .post(&format!("{}{path}", info.base_url)).set("Authorization", &format!("Bearer {}", info.token))
        .set("Content-Type", "application/json").send_string(&body.to_string())
        .map_err(|e| format!("daemon request failed: {e}"))?.into_string().map_err(|e| e.to_string())?;
    serde_json::from_str(&txt).map_err(|e| format!("invalid daemon response: {e}"))
}

fn transcribe_offline_file(dirs: &CliDirs, wav_path: &str, model_override: Option<&str>, clean: bool, app: Option<&str>) -> Result<Value, String> {
    let mut s = Settings::load(&dirs.settings_path());
    let model_info = if let Some(mid) = model_override {
        let m = models::find(mid).ok_or_else(|| format!("unknown model: {mid}"))?;
        if !models::is_downloaded(&dirs.models_dir, m) { return Err(format!("model '{mid}' is not downloaded in {}", dirs.models_dir.display())); }
        m
    } else {
        models::usable(&s.model, |m| models::is_downloaded(&dirs.models_dir, m))
            .ok_or_else(|| format!("no speech model downloaded in {}", dirs.models_dir.display()))?
    };
    let (samples, rate) = local_api::parse_wav_bytes(&std::fs::read(wav_path).map_err(|e| format!("cannot read {wav_path}: {e}"))?)?;
    let t0 = Instant::now();
    let engine = SherpaEngine::load_with_provider(&dirs.models_dir, model_info, &s.stt_provider)?;
    let pcm = humming_core::dsp::condition_16k_speech(&stt::to_16k(&samples, rate), s.noise_suppression);
    let raw = engine.transcribe(&pcm);
    s.model = model_info.id.to_string();
    let text = if clean { run_cleanup_text(&raw, &s, app) } else { raw.clone() };
    Ok(json!({ "text": text, "raw": raw, "model": model_info.id, "audio_ms": pcm.len() as u64 * 1000 / stt::SAMPLE_RATE as u64, "latency_ms": t0.elapsed().as_millis() as u64 }))
}

fn cmd_transcribe(dirs: &CliDirs, wav_path: Option<String>, model: Option<String>, raw: bool, app: Option<String>, json_out: bool) -> i32 {
    let Some(path) = wav_path else { eprintln!("humming transcribe: missing <file.wav>"); return 2; };
    let clean = !raw;
    let res = if model.is_none() {
        let abs = std::fs::canonicalize(&path).map(|p| p.display().to_string()).unwrap_or_else(|_| path.clone());
        probe_daemon(&dirs.data_dir)
            .and_then(|(info, _)| daemon_post(&info, "/v1/transcribe", &json!({ "wav_path": abs, "clean": clean, "app": app })).ok())
            .map(Ok).unwrap_or_else(|| transcribe_offline_file(dirs, &path, None, clean, app.as_deref()))
    } else { transcribe_offline_file(dirs, &path, model.as_deref(), clean, app.as_deref()) };
    match res {
        Ok(val) => {
            if json_out { println!("{}", serde_json::to_string_pretty(&val).unwrap_or_else(|_| val.to_string())); }
            else { println!("{}", val["text"].as_str().unwrap_or("")); }
            0
        }
        Err(e) => { eprintln!("humming transcribe: {e}"); 1 }
    }
}

struct OfflineCliBackend<'a>(&'a CliDirs);

impl ApiBackend for OfflineCliBackend<'_> {
    fn settings(&self) -> Settings { Settings::load(&self.0.settings_path()) }
    fn meetings_list(&self) -> Vec<Meeting> { MeetingStore::load(self.0.meetings_path()).items }
    fn get_meeting(&self, id: u64) -> Option<Meeting> { MeetingStore::load(self.0.meetings_path()).get(id) }
    fn search_meetings(&self, query: &str, max_hits: usize) -> Vec<String> { MeetingStore::load(self.0.meetings_path()).search_context(query, max_hits) }
    fn history_entries(&self) -> Vec<Entry> { History::load(self.0.history_path()).entries }
    fn status(&self) -> Value { status_json(self.0) }
    fn transcribe_wav_path(&self, path: &str, clean: bool, app: Option<&str>) -> Result<Value, (u16, String)> {
        transcribe_offline_file(self.0, path, None, clean, app).map_err(|e| (400, e))
    }
}

fn proxy_mcp_tool_daemon(info: &local_api::DiscoveryInfo, name: &str, args: &Value) -> Option<Result<String, String>> {
    let parsed = daemon_post(info, &info.mcp, &json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": { "name": name, "arguments": args } })).ok()?;
    if let Some(err) = parsed.get("error").and_then(|e| e.get("message")).and_then(|m| m.as_str()) { return Some(Err(err.to_string())); }
    let text = parsed["result"]["content"][0]["text"].as_str().unwrap_or("").to_string();
    Some(if parsed["result"]["isError"].as_bool() == Some(true) { Err(text) } else { Ok(text) })
}

pub fn run_mcp_stdio_io<R: BufRead, W: Write>(reader: R, writer: W, dirs: &CliDirs) -> std::io::Result<()> {
    let backend = OfflineCliBackend(dirs);
    mcp::run_stdio_io(reader, writer, |name, args| {
        if let Some((info, _)) = probe_daemon(&dirs.data_dir) {
            if let Some(res) = proxy_mcp_tool_daemon(&info, name, args) { return res; }
        }
        api_dispatch::dispatch_mcp_tool(&backend, name, args)
    })
}

fn execute_command(cmd: CliCommand, dirs: &CliDirs) -> i32 {
    match cmd {
        CliCommand::Help => { print!("{}", usage_text()); 0 }
        CliCommand::Version => { println!("humming {}", env!("CARGO_PKG_VERSION")); 0 }
        CliCommand::Status { json } => cmd_status(dirs, json),
        CliCommand::Transcribe { wav_path, model, raw, app, json } => cmd_transcribe(dirs, wav_path, model, raw, app, json),
        CliCommand::Cleanup { text, app } => match read_text_arg_or_stdin(text) {
            Ok(raw) => { println!("{}", run_cleanup_text(&raw, &Settings::load(&dirs.settings_path()), app.as_deref())); 0 }
            Err(e) => { eprintln!("humming cleanup: {e}"); 1 }
        },
        CliCommand::Bangla { text } => match read_text_arg_or_stdin(text) {
            Ok(raw) => { println!("{}", run_bangla_text(&raw)); 0 }
            Err(e) => { eprintln!("humming bangla: {e}"); 1 }
        },
        CliCommand::Mcp => run_mcp_stdio_io(std::io::stdin().lock(), std::io::stdout().lock(), dirs).map(|_| 0).unwrap_or_else(|e| { eprintln!("humming mcp: {e}"); 1 }),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn s(items: &[&str]) -> Vec<String> { items.iter().map(|x| (*x).to_string()).collect() }

    #[test]
    fn parse_cli_ignores_empty_and_gui_hidden_flag() {
        for ignored in [&[][..], &s(&["--hidden"]), &s(&["-psn_0_12345"]), &s(&["--unknown-gui-flag"])] { assert_eq!(parse_cli_args(ignored), None); }
        for a in ["help", "--help", "-h"] { assert_eq!(parse_cli_args(&s(&[a])), Some(CliCommand::Help)); }
        for a in ["version", "--version", "-V"] { assert_eq!(parse_cli_args(&s(&[a])), Some(CliCommand::Version)); }
        assert_eq!(parse_cli_args(&s(&["status", "--json"])), Some(CliCommand::Status { json: true }));
        assert_eq!(parse_cli_args(&s(&["transcribe", "clip.wav", "--model", "fast", "--raw", "--app", "Slack", "--json"])),
            Some(CliCommand::Transcribe { wav_path: Some("clip.wav".into()), model: Some("fast".into()), raw: true, app: Some("Slack".into()), json: true }));
        assert_eq!(parse_cli_args(&s(&["cleanup", "um", "hello", "--app=Code"])), Some(CliCommand::Cleanup { text: Some("um hello".into()), app: Some("Code".into()) }));
        assert_eq!(parse_cli_args(&s(&["bangla", "ami", "bangla"])), Some(CliCommand::Bangla { text: Some("ami bangla".into()) }));
        assert_eq!(parse_cli_args(&s(&["mcp"])), Some(CliCommand::Mcp));
    }

    #[test]
    fn cli_cleanup_and_bangla_work_offline() {
        let settings = Settings { trailing_space: false, ..Settings::default() };
        assert_eq!((run_cleanup_text("um hello world", &settings, None).as_str(), run_bangla_text("ami bangladesh").as_str()), ("Hello world.", "আমি বাংলাদেশ"));
    }

    #[test]
    fn cli_mcp_stdio_runs_tools_without_daemon() {
        let dir = std::env::temp_dir().join(format!("humming-cli-mcp-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let dirs = CliDirs { data_dir: dir.clone(), config_dir: dir.clone(), models_dir: dir.join("models") };
        let input = concat!(
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}\n",
            "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n",
            "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}\n",
            "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"humming_get_status\",\"arguments\":{}}}\n",
            "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"humming_cleanup_text\",\"arguments\":{\"text\":\"um ship it today\"}}}\n",
            "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"tools/call\",\"params\":{\"name\":\"humming_transliterate_bangla\",\"arguments\":{\"text\":\"ami bangla\"}}}\n"
        );
        let mut out = Vec::new();
        run_mcp_stdio_io(std::io::Cursor::new(input.as_bytes()), &mut out, &dirs).unwrap();
        let text = String::from_utf8(out).unwrap();
        let lines: Vec<&str> = text.lines().collect();
        assert_eq!(lines.len(), 5, "expected 5 JSON-RPC responses, got: {text}");
        assert_eq!(serde_json::from_str::<Value>(lines[1]).unwrap()["result"]["tools"].as_array().unwrap().len(), 11);
        let status: Value = serde_json::from_str(lines[2]).unwrap();
        let sb: Value = serde_json::from_str(status["result"]["content"][0]["text"].as_str().unwrap()).unwrap();
        assert_eq!((status["result"]["isError"].as_bool(), sb["version"].as_str(), sb["daemon"]["running"].as_bool()), (Some(false), Some(env!("CARGO_PKG_VERSION")), Some(false)));
        assert_eq!(serde_json::from_str::<Value>(lines[3]).unwrap()["result"]["content"][0]["text"], "Ship it today.");
        assert_eq!(serde_json::from_str::<Value>(lines[4]).unwrap()["result"]["content"][0]["text"], "আমি বাংলা");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
