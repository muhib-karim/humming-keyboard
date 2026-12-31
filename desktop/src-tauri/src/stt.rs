//! On-device speech-to-text: sherpa-onnx 2.0.4 (Moonshine v2 + Parakeet CTC/TDT) and TinyASR packs, 16 kHz.

use crate::models::{dir_for, Kind, VoiceModel};
use humming_core::tinyasr_engine::TinyAsrEngine;
use sherpa_onnx::{OfflineModelConfig, OfflineMoonshineModelConfig, OfflineNemoEncDecCtcModelConfig, OfflineRecognizer, OfflineRecognizerConfig, OfflineTransducerModelConfig};
use std::path::Path;
use std::sync::Mutex;
use std::time::Instant;

pub const SAMPLE_RATE: u32 = 16_000;
const MAX_WINDOW_S: usize = 25;
pub const MOONSHINE_WINDOW_S: usize = 8;

pub struct SherpaEngine {
    recognizer: OfflineRecognizer, decode_lock: Mutex<()>, max_window_s: usize,
    pub model_id: &'static str, pub active_provider: String, #[cfg_attr(not(test), allow(dead_code))] pub load_ms: u64,
}

pub fn threads() -> i32 { std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2).clamp(1, 4) as i32 }

pub fn provider_candidates(requested: &str) -> Vec<&'static str> {
    let mut out = match requested.trim().to_lowercase().as_str() {
        "coreml" => vec!["coreml"], "cuda" => vec!["cuda"], "directml" => vec!["directml"],
        "auto" => vec![if cfg!(target_os = "macos") { "coreml" } else if cfg!(target_os = "windows") { "directml" } else { "cuda" }],
        _ => vec![],
    };
    if !out.contains(&"cpu") { out.push("cpu"); }
    out
}

impl SherpaEngine {
    #[cfg(test)] pub fn load(models_dir: &Path, m: &'static VoiceModel) -> Result<Self, String> { Self::load_with_provider(models_dir, m, "cpu") }

    pub fn load_with_provider(models_dir: &Path, m: &'static VoiceModel, requested_provider: &str) -> Result<Self, String> {
        if m.kind == Kind::TinyAsr {
            return Err("TinyASR models load through Engine::load_with_provider".to_string());
        }
        let (t0, dir) = (Instant::now(), dir_for(models_dir, m));
        let p = |f: &str| Some(dir.join(f).to_string_lossy().into_owned());
        let build_mc = |prov: &str| {
            let mut mc = OfflineModelConfig { tokens: p("tokens.txt"), num_threads: threads(), provider: Some(prov.into()), ..Default::default() };
            match m.kind {
                Kind::NemoCtc => mc.nemo_ctc = OfflineNemoEncDecCtcModelConfig { model: p("model.int8.onnx"), ..Default::default() },
                Kind::NemoTransducer => {
                    mc.transducer = OfflineTransducerModelConfig { encoder: p("encoder.int8.onnx"), decoder: p("decoder.int8.onnx"), joiner: p("joiner.int8.onnx") };
                    mc.model_type = Some("nemo_transducer".into());
                }
                Kind::MoonshineV2 => mc.moonshine = OfflineMoonshineModelConfig { encoder: p("encoder_model.ort"), merged_decoder: p("decoder_model_merged.ort"), ..Default::default() },
                Kind::TinyAsr => unreachable!("TinyASR models load through Engine::load_with_provider"),
            }
            mc
        };
        let (recognizer, active_provider) = provider_candidates(requested_provider).into_iter()
            .find_map(|prov| OfflineRecognizer::create(&OfflineRecognizerConfig { model_config: build_mc(prov), ..Default::default() }).map(|r| (r, prov.to_string())))
            .ok_or_else(|| "the speech model could not be loaded".to_string())?;
        Ok(Self {
            recognizer, decode_lock: Mutex::new(()),
            max_window_s: if m.kind == Kind::MoonshineV2 { MOONSHINE_WINDOW_S } else { MAX_WINDOW_S },
            model_id: m.id, active_provider, load_ms: t0.elapsed().as_millis() as u64,
        })
    }

    fn decode(&self, samples: &[f32]) -> String {
        if samples.is_empty() { return String::new(); }
        let s = self.recognizer.create_stream();
        s.accept_waveform(SAMPLE_RATE as i32, samples);
        self.recognizer.decode(&s);
        s.get_result().map(|r| r.text.trim().to_string()).unwrap_or_default()
    }

    fn transcribe_unlocked(&self, samples: &[f32]) -> String {
        split_points_max(samples, SAMPLE_RATE as usize, self.max_window_s)
            .windows(2).map(|w| self.decode(&samples[w[0]..w[1]])).filter(|t| !t.is_empty()).collect::<Vec<_>>().join(" ")
    }

    pub fn transcribe(&self, samples: &[f32]) -> String { let _g = self.decode_lock.lock().ok(); self.transcribe_unlocked(samples) }
    pub fn try_transcribe(&self, samples: &[f32]) -> Option<String> { let _g = self.decode_lock.try_lock().ok()?; Some(self.transcribe_unlocked(samples)) }
    pub fn warmup(&self) { let _ = self.decode(&vec![0.0f32; SAMPLE_RATE as usize]); }
}

/// One loaded speech model: the Parakeet/Moonshine path or an installed TinyASR pack.
enum EngineInner {
    Sherpa(SherpaEngine),
    TinyAsr(TinyAsrEngine),
}

pub struct Engine {
    inner: EngineInner,
    pub model_id: &'static str,
    pub active_provider: String,
    #[cfg_attr(not(test), allow(dead_code))]
    pub load_ms: u64,
}

impl Engine {
    pub fn load_with_provider(models_dir: &Path, m: &'static VoiceModel, requested_provider: &str) -> Result<Self, String> {
        if m.kind == Kind::TinyAsr {
            let t0 = Instant::now();
            let dir = dir_for(models_dir, m);
            let asr_name = m.files.first().copied().ok_or_else(|| "the speech model has no recognizer file".to_string())?;
            let vad = dir.join("silero_vad.onnx");
            let lid = dir.join("tinylid.bin");
            let lid = if lid.is_file() { Some(lid.as_path()) } else { None };
            let engine = TinyAsrEngine::load(&dir.join(asr_name), &vad, lid, threads().max(1) as usize)?;
            return Ok(Self { inner: EngineInner::TinyAsr(engine), model_id: m.id, active_provider: "tinyasr".to_string(), load_ms: t0.elapsed().as_millis() as u64 });
        }
        let s = SherpaEngine::load_with_provider(models_dir, m, requested_provider)?;
        let (model_id, active_provider, load_ms) = (s.model_id, s.active_provider.clone(), s.load_ms);
        Ok(Self { inner: EngineInner::Sherpa(s), model_id, active_provider, load_ms })
    }

    pub fn transcribe(&self, samples: &[f32]) -> String {
        match &self.inner {
            EngineInner::Sherpa(s) => s.transcribe(samples),
            EngineInner::TinyAsr(t) => t.transcribe(None, samples, 4, &[]).map(|r| r.text).unwrap_or_default(),
        }
    }

    pub fn try_transcribe(&self, samples: &[f32]) -> Option<String> {
        match &self.inner {
            EngineInner::Sherpa(s) => s.try_transcribe(samples),
            EngineInner::TinyAsr(t) => t.try_transcribe(None, samples, 4, &[]).and_then(Result::ok).map(|r| r.text),
        }
    }

    pub fn warmup(&self) {
        match &self.inner {
            EngineInner::Sherpa(s) => s.warmup(),
            EngineInner::TinyAsr(t) => {
                let lang = t.languages().into_iter().next();
                let _ = t.transcribe(lang.as_deref(), &vec![0.0f32; 16_000], 1, &[]);
            }
        }
    }
}

#[cfg(test)] pub fn split_points(samples: &[f32], rate: usize) -> Vec<usize> { split_points_max(samples, rate, MAX_WINDOW_S) }

pub fn split_points_max(samples: &[f32], rate: usize, max_s: usize) -> Vec<usize> {
    let (max, frame, mut cuts, mut start) = (max_s * rate, rate / 20, vec![0usize], 0usize);
    while samples.len() - start > max {
        let (lo, hi) = (start + max * 2 / 3, start + max);
        let (mut best, mut best_e, mut i) = (hi, f32::MAX, lo);
        while i + frame <= hi {
            let e: f32 = samples[i..i + frame].iter().map(|s| s * s).sum();
            if e < best_e { best_e = e; best = i + frame / 2; }
            i += frame;
        }
        cuts.push(best); start = best;
    }
    cuts.push(samples.len());
    cuts
}

pub fn to_16k(samples: &[f32], rate: u32) -> Vec<f32> {
    if rate == SAMPLE_RATE || samples.is_empty() { samples.to_vec() } else { humming_core::dsp::resample_sinc(samples, rate, SAMPLE_RATE) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn moonshine_windows_stay_under_ten_seconds() {
        let s: Vec<f32> = (0..16_000 * 30).map(|i| ((i as f32) * 0.01).sin() * 0.3).collect();
        let cuts = split_points_max(&s, 16_000, MOONSHINE_WINDOW_S);
        assert!(cuts.windows(2).all(|w| w[1] - w[0] <= 16_000 * MOONSHINE_WINDOW_S) && *cuts.last().unwrap() == s.len());
    }
    #[test] fn short_audio_is_one_window() { assert_eq!(split_points(&vec![0.0; 16_000 * 10], 16_000), vec![0, 160_000]); }
    #[test] fn long_audio_is_cut_into_windows_of_at_most_25_s() {
        let mut s: Vec<f32> = (0..16_000 * 70).map(|i| ((i as f32) * 0.01).sin() * 0.3).collect();
        for x in &mut s[16_000 * 20..16_000 * 20 + 4000] { *x = 0.0; }
        let cuts = split_points(&s, 16_000);
        assert!(cuts.windows(2).all(|w| w[1] - w[0] <= 25 * 16_000) && cuts[1] >= 16_000 * 20 && cuts[1] <= 16_000 * 20 + 4000 && *cuts.last().unwrap() == s.len());
    }
    #[test] fn e2e_fast_model_on_a_real_clip() {
        let Some(wav) = std::env::var_os("HUMMING_E2E_WAV") else { return };
        let (dir, m) = (std::env::temp_dir().join("humming-e2e-models"), crate::models::find("fast").unwrap());
        if !crate::models::is_downloaded(&dir, m) { crate::models::download(&dir, m, |_, _| {}).expect("download"); }
        let engine = SherpaEngine::load(&dir, m).expect("load");
        let (samples, rate) = humming_core::audio::read_wav(Path::new(&wav)).expect("wav");
        let (pcm, t0) = (to_16k(&samples, rate), Instant::now());
        let (raw, stt_ms) = (engine.transcribe(&pcm), t0.elapsed().as_millis());
        let clean = crate::text_cleanup::apply(&raw, &[], crate::text_cleanup::Opts::default());
        println!("E2E load_ms={} audio_ms={} stt_ms={stt_ms}", engine.load_ms, pcm.len() * 1000 / 16_000);
        println!("E2E raw:   {raw}");
        println!("E2E clean: {clean}");
        assert!(raw.split_whitespace().count() >= 3 && (clean.ends_with('.') || clean.ends_with('?') || clean.ends_with('!')));
    }
    #[test] fn tinyasr_e2e_silence() {
        let Some(dir) = std::env::var_os("HUMMING_TINYASR_DIR") else { return };
        let dir = std::path::PathBuf::from(dir);
        let engine = TinyAsrEngine::load(&dir.join("bn.tzf"), &dir.join("silero_vad.onnx"), None, 2).expect("load TinyASR bn");
        assert!(engine.languages().contains(&"bn".to_string()));
        let out = engine.transcribe(Some("bn"), &vec![0.0f32; 16_000], 4, &[]).expect("transcribe");
        assert!(out.text.is_empty(), "silence produced {:?}", out.text);
    }
    #[test] fn resample_48k_to_16k() {
        let r = to_16k(&vec![0.5f32; 48_000], 48_000);
        assert!(r.len() == 16_000 && (r[100] - 0.5).abs() < 1e-6);
    }
    #[test] fn provider_candidates_always_fall_back_to_cpu() {
        assert_eq!((provider_candidates("cpu"), provider_candidates("coreml"), provider_candidates("cuda"), provider_candidates("directml")),
            (vec!["cpu"], vec!["coreml", "cpu"], vec!["cuda", "cpu"], vec!["directml", "cpu"]));
        let auto = provider_candidates("auto");
        assert_eq!((auto.last().copied(), auto.len()), (Some("cpu"), 2));
    }
}
