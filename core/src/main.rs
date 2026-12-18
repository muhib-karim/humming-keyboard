//! humming-core CLI.

use humming_core::{audio, cleanup, model, CleanupOpts, CoreError, Engine, EngineConfig};
use std::{path::PathBuf, process::ExitCode, time::Instant};

const USAGE: &str = "usage:
  humming-core transcribe <file.wav> [--model PATH] [--lang en|auto] [--threads N] [--no-cleanup] [--no-vad] [--json]
         speed knobs: [--m2] [--audio-ctx dyn|full] [--pad-ms N] [--min-ctx N] [--fallback|--no-fallback]
                      [--timestamps] [--multi-segment] [--warmup] [--reps N]   (--reps prints one JSON line per run)
  humming-core cleanup \"<text>\"

Model: --model, else $HUMMING_MODEL, else the default data-dir path (see scripts/fetch-model.sh).";

fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().skip(1).collect();
    match args.first().map(String::as_str) {
        Some("transcribe") => transcribe(&args[1..]),
        Some("cleanup") => { println!("{}", cleanup(&args[1..].join(" "), &CleanupOpts::default())); ExitCode::SUCCESS }
        Some("-h" | "--help" | "help") => { println!("{USAGE}"); ExitCode::SUCCESS }
        _ => { eprintln!("{USAGE}"); ExitCode::from(1) }
    }
}

fn err_exit<T>(r: Result<T, CoreError>) -> Result<T, ExitCode> {
    r.map_err(|e| {
        eprintln!("error: {e}");
        ExitCode::from(if matches!(e, CoreError::ModelNotFound(_)) { 2 } else { 1 })
    })
}

fn transcribe(args: &[String]) -> ExitCode {
    let (mut file, mut model_path, mut lang, mut threads) = (None, None, Some("en".into()), None);
    let (mut do_cleanup, mut vad, mut json, mut warmup, mut reps) = (true, true, false, false, 0u32);
    let mut speed = humming_core::SpeedOpts::default();
    let mut it = args.iter();
    while let Some(a) = it.next() {
        match a.as_str() {
            "--model" => model_path = it.next().map(PathBuf::from),
            "--lang" => lang = it.next().map(|l| l.to_string()).filter(|l| l != "auto"),
            "--threads" => threads = it.next().and_then(|t| t.parse().ok()),
            "--no-cleanup" => do_cleanup = false,
            "--no-vad" => vad = false,
            "--json" => json = true,
            "--m2" => speed = humming_core::SpeedOpts::m2(),
            "--audio-ctx" => speed.dynamic_audio_ctx = !matches!(it.next().map(String::as_str), Some("full")),
            "--pad-ms" => speed.audio_ctx_pad_ms = it.next().and_then(|t| t.parse().ok()).unwrap_or(1000),
            "--min-ctx" => speed.min_audio_ctx = it.next().and_then(|t| t.parse().ok()).unwrap_or(0),
            "--fallback" => speed.temperature_fallback = true,
            "--no-fallback" => speed.temperature_fallback = false,
            "--timestamps" => speed.no_timestamps = false,
            "--multi-segment" => speed.single_segment = false,
            "--warmup" => warmup = true,
            "--reps" => reps = it.next().and_then(|t| t.parse().ok()).unwrap_or(1),
            other if other.starts_with("--") => { eprintln!("unknown flag {other}\n{USAGE}"); return ExitCode::from(1); }
            other => file = Some(PathBuf::from(other)),
        }
    }
    let Some(file) = file else { eprintln!("{USAGE}"); return ExitCode::from(1); };

    let mut cfg = EngineConfig::new(model_path.unwrap_or_else(model::default_model_path));
    (cfg.language, cfg.threads, cfg.vad.enabled, cfg.speed) = (lang, threads, vad, speed);
    if !do_cleanup { cfg.cleanup = CleanupOpts::none(); }

    let load = Instant::now();
    let engine = match err_exit(Engine::new(cfg)) { Ok(e) => e, Err(c) => return c };
    let load_ms = load.elapsed().as_millis();
    let (samples, rate) = match err_exit(audio::read_wav(&file)) { Ok(v) => v, Err(c) => return c };

    if warmup || reps > 0 {
        let wt = warmup.then(|| engine.warmup().ok()).flatten();
        for i in 0..reps.max(1) {
            let t = Instant::now();
            let d = match err_exit(engine.dictate(&samples, rate)) { Ok(d) => d, Err(c) => return c };
            println!("{}", serde_json::json!({
                "rep": i, "load_ms": load_ms, "warmup": wt, "wall_ms": t.elapsed().as_millis() as u64,
                "text": d.text, "raw": d.raw.text, "audio_ms": d.raw.audio_ms, "speech_ms": d.raw.speech_ms,
                "stt_ms": d.raw.ms, "cleanup_ms": d.cleanup_ms, "timing": d.raw.timing,
            }));
        }
        return ExitCode::SUCCESS;
    }

    let d = match err_exit(engine.dictate(&samples, rate)) { Ok(d) => d, Err(c) => return c };
    if json {
        match serde_json::to_string_pretty(&d) {
            Ok(s) => println!("{s}"),
            Err(e) => { eprintln!("error: {e}"); return ExitCode::from(1); }
        }
    } else {
        let rtf = if d.raw.audio_ms > 0 { d.raw.ms as f64 / d.raw.audio_ms as f64 } else { 0.0 };
        println!("{}", d.text);
        println!("timing: model_load={}ms audio={}ms speech={}ms stt={}ms cleanup={}ms rtf={:.2} lang={}",
            load_ms, d.raw.audio_ms, d.raw.speech_ms, d.raw.ms, d.cleanup_ms, rtf, d.raw.language.as_deref().unwrap_or("?"));
    }
    ExitCode::SUCCESS
}
