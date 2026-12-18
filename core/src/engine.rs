use crate::cleanup::{cleanup, CleanupOpts};
use crate::dsp::resample_sinc;
use crate::text_cleanup::normalize;
use crate::vad::{self, VadConfig};
use crate::{CoreError, SAMPLE_RATE};
use std::{borrow::Cow, path::PathBuf, time::Instant};

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct EngineConfig {
    pub model_path: PathBuf, pub language: Option<String>, pub vad: VadConfig, pub threads: Option<u32>,
    pub cleanup: CleanupOpts, pub initial_prompt: Option<String>, pub speed: SpeedOpts,
}

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct SpeedOpts {
    pub dynamic_audio_ctx: bool, pub audio_ctx_pad_ms: u32, pub min_audio_ctx: u32,
    pub temperature_fallback: bool, pub single_segment: bool, pub no_timestamps: bool,
}

impl Default for SpeedOpts {
    fn default() -> Self {
        Self { dynamic_audio_ctx: true, audio_ctx_pad_ms: 1000, min_audio_ctx: 512, temperature_fallback: false, single_segment: true, no_timestamps: true }
    }
}

impl SpeedOpts {
    pub fn m2() -> Self {
        Self { dynamic_audio_ctx: false, audio_ctx_pad_ms: 0, min_audio_ctx: 0, temperature_fallback: true, single_segment: false, no_timestamps: false }
    }
    pub fn audio_ctx_for(&self, n_samples: usize) -> i32 {
        if !self.dynamic_audio_ctx { return 0; }
        let ms = n_samples as u64 * 1000 / SAMPLE_RATE as u64 + self.audio_ctx_pad_ms as u64;
        let frames = ((((ms * 50 + 999) / 1000) as u32 + 31) / 32 * 32).max(self.min_audio_ctx);
        if frames >= 1500 { 0 } else { frames as i32 }
    }
}

impl EngineConfig {
    pub fn new(model_path: impl Into<PathBuf>) -> Self {
        Self {
            model_path: model_path.into(), language: Some("en".into()), vad: VadConfig::default(),
            threads: None, cleanup: CleanupOpts::default(), initial_prompt: None, speed: SpeedOpts::default(),
        }
    }
    #[cfg(feature = "whisper")]
    fn thread_count(&self) -> i32 {
        let cores = std::thread::available_parallelism().map_or(2, |n| n.get() as u32);
        self.threads.unwrap_or_else(|| cores.min(4)).max(1) as i32
    }
}

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct Segment { pub start_ms: u64, pub end_ms: u64, pub text: String }

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct Transcript {
    pub text: String, pub segments: Vec<Segment>, pub ms: u64, pub audio_ms: u64,
    pub speech_ms: u64, pub language: Option<String>, pub timing: Timing,
}

#[derive(Debug, Clone, Default, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct Timing {
    pub state_ms: u64, pub mel_ms: u64, pub encode_ms: u64, pub decode_ms: u64,
    pub audio_ctx: u32, pub threads: u32, pub encoder_passes: u32, pub decode_steps: u32, pub retried: u32,
}

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct Dictation { pub raw: Transcript, pub text: String, pub cleanup_ms: u64 }

pub struct Engine {
    cfg: EngineConfig,
    #[cfg(feature = "whisper")]
    ctx: whisper_rs::WhisperContext,
    #[cfg(feature = "whisper")]
    state: std::sync::Mutex<Option<whisper_rs::WhisperState>>,
}

impl Engine {
    pub fn new(cfg: EngineConfig) -> Result<Self, CoreError> {
        #[cfg(not(feature = "whisper"))]
        { let _ = cfg; Err(CoreError::SttUnavailable) }
        #[cfg(feature = "whisper")]
        {
            if !cfg.model_path.is_file() { return Err(CoreError::ModelNotFound(cfg.model_path.clone())); }
            whisper_rs::install_logging_hooks();
            let mut params = whisper_rs::WhisperContextParameters::default();
            params.use_gpu(cfg!(any(feature = "metal", feature = "coreml")));
            let ctx = whisper_rs::WhisperContext::new_with_params(&cfg.model_path, params).map_err(|e| CoreError::ModelLoad(e.to_string()))?;
            Ok(Self { cfg, ctx, state: std::sync::Mutex::new(None) })
        }
    }

    pub fn config(&self) -> &EngineConfig { &self.cfg }

    pub fn transcribe_pcm(&self, samples: &[f32], sample_rate: u32) -> Result<Transcript, CoreError> {
        let started = Instant::now();
        if sample_rate == 0 { return Err(CoreError::Audio("sample rate is 0".into())); }
        let audio_ms = samples.len() as u64 * 1000 / sample_rate as u64;
        let pcm: Cow<[f32]> = if sample_rate == SAMPLE_RATE { Cow::Borrowed(samples) } else { Cow::Owned(resample_sinc(samples, sample_rate, SAMPLE_RATE)) };
        let mut speech = if self.cfg.vad.enabled { vad::trim(&pcm, SAMPLE_RATE, &self.cfg.vad) } else { pcm.into_owned() };
        let speech_ms = speech.len() as u64 * 1000 / SAMPLE_RATE as u64;
        if speech.is_empty() {
            return Ok(Transcript {
                text: String::new(), segments: Vec::new(), ms: started.elapsed().as_millis() as u64,
                audio_ms, speech_ms: 0, language: self.cfg.language.clone(), timing: Timing::default(),
            });
        }
        let min_len = SAMPLE_RATE as usize * 11 / 10;
        if speech.len() < min_len { speech.resize(min_len, 0.0); }
        let (segments, language, timing) = self.run_stt(&speech)?;
        let mut text = segments.iter().map(|s| s.text.as_str()).collect::<Vec<_>>().join(" ").trim().to_string();
        if is_hallucination(&text, 0.0) { text.clear(); }
        Ok(Transcript { text, segments, ms: started.elapsed().as_millis() as u64, audio_ms, speech_ms, language, timing })
    }

    pub fn warmup(&self) -> Result<Timing, CoreError> {
        let pcm: Vec<f32> = (0..SAMPLE_RATE as usize * 2).map(|i| (i as f32 * 0.05).sin() * 1e-4).collect();
        Ok(self.run_stt(&pcm)?.2)
    }

    pub fn dictate(&self, samples: &[f32], sample_rate: u32) -> Result<Dictation, CoreError> {
        let raw = self.transcribe_pcm(samples, sample_rate)?;
        let t = Instant::now();
        let text = cleanup(&raw.text, &self.cfg.cleanup);
        Ok(Dictation { raw, text, cleanup_ms: t.elapsed().as_millis() as u64 })
    }

    #[cfg(feature = "whisper")]
    fn run_stt(&self, audio: &[f32]) -> Result<(Vec<Segment>, Option<String>, Timing), CoreError> {
        let (segs, lang, timing) = self.run_stt_pass(audio, false)?;
        let text = segs.iter().map(|s| s.text.as_str()).collect::<Vec<_>>().join(" ");
        if timing.audio_ctx >= 1500 || !looks_looping(&text, audio.len() as f32 / SAMPLE_RATE as f32) {
            return Ok((segs, lang, timing));
        }
        let (segs2, lang2, mut t2) = self.run_stt_pass(audio, true)?;
        t2.state_ms += timing.state_ms; t2.mel_ms += timing.mel_ms; t2.encode_ms += timing.encode_ms;
        t2.decode_ms += timing.decode_ms; t2.encoder_passes += timing.encoder_passes; t2.decode_steps += timing.decode_steps;
        t2.retried = 1;
        Ok((segs2, lang2, t2))
    }

    #[cfg(feature = "whisper")]
    fn run_stt_pass(&self, audio: &[f32], full_window: bool) -> Result<(Vec<Segment>, Option<String>, Timing), CoreError> {
        use whisper_rs::{FullParams, SamplingStrategy};
        let mut timing = Timing::default();
        let mut guard = self.state.lock().unwrap_or_else(|p| p.into_inner());
        if guard.is_none() {
            let t = Instant::now();
            *guard = Some(self.ctx.create_state().map_err(|e| CoreError::Transcribe(e.to_string()))?);
            timing.state_ms = t.elapsed().as_millis() as u64;
        }
        let state = guard.as_mut().expect("state");
        let (sp, lang) = (&self.cfg.speed, self.cfg.language.as_deref().unwrap_or("auto"));
        let mut params = FullParams::new(SamplingStrategy::Greedy { best_of: 1 });
        let threads = self.cfg.thread_count();
        params.set_n_threads(threads); params.set_language(Some(lang));
        params.set_print_special(false); params.set_print_progress(false);
        params.set_print_realtime(false); params.set_print_timestamps(false);
        params.set_no_context(true); params.set_suppress_blank(true);
        let long = audio.len() > SAMPLE_RATE as usize * 29;
        let audio_ctx = if full_window { 0 } else { sp.audio_ctx_for(audio.len()) };
        if audio_ctx > 0 { params.set_audio_ctx(audio_ctx); }
        if !sp.temperature_fallback && !full_window { params.set_temperature_inc(0.0); }
        if sp.no_timestamps && !long { params.set_no_timestamps(true); }
        if sp.single_segment && !long { params.set_single_segment(true); }
        let prompt = self.cfg.initial_prompt.clone().filter(|p| !p.is_empty())
            .or_else(|| crate::cleanup::dictionary_prompt(&self.cfg.cleanup.dictionary));
        if let Some(prompt) = prompt.as_deref() { params.set_initial_prompt(prompt); }
        let mut probe = Probe::default();
        unsafe {
            let ptr = &mut probe as *mut Probe as *mut std::ffi::c_void;
            params.set_start_encoder_callback(Some(probe_encoder_begin));
            params.set_start_encoder_callback_user_data(ptr);
            params.set_filter_logits_callback(Some(probe_logits));
            params.set_filter_logits_callback_user_data(ptr);
        }
        let t_full = Instant::now();
        if let Err(e) = state.full(params, audio) { *guard = None; return Err(CoreError::Transcribe(e.to_string())); }
        let total = t_full.elapsed();
        let first_enc = probe.first_enc.map_or(total, |t| t.duration_since(t_full));
        timing.mel_ms = first_enc.as_millis() as u64;
        timing.encode_ms = probe.enc.as_millis() as u64;
        timing.decode_ms = total.saturating_sub(first_enc).saturating_sub(probe.enc).as_millis() as u64;
        timing.audio_ctx = if audio_ctx > 0 { audio_ctx as u32 } else { 1500 };
        timing.threads = threads as u32; timing.encoder_passes = probe.passes; timing.decode_steps = probe.steps;
        let mut out = Vec::new();
        for seg in state.as_iter() {
            let text = seg.to_str_lossy().map_err(|e| CoreError::Transcribe(e.to_string()))?;
            let text = text.trim();
            if text.is_empty() || is_non_speech_tag(text) || is_hallucination(text, seg.no_speech_probability()) { continue; }
            out.push(Segment { start_ms: seg.start_timestamp().max(0) as u64 * 10, end_ms: seg.end_timestamp().max(0) as u64 * 10, text: text.to_string() });
        }
        let language = match self.cfg.language.as_deref() {
            Some(l) if l != "auto" => Some(l.to_string()),
            _ => whisper_rs::get_lang_str(state.full_lang_id_from_state()).map(str::to_string),
        };
        Ok((out, language, timing))
    }

    #[cfg(not(feature = "whisper"))]
    fn run_stt(&self, _audio: &[f32]) -> Result<(Vec<Segment>, Option<String>, Timing), CoreError> { Err(CoreError::SttUnavailable) }
}

#[cfg(feature = "whisper")]
#[derive(Default)]
struct Probe { first_enc: Option<Instant>, enc_begin: Option<Instant>, enc: std::time::Duration, passes: u32, steps: u32 }

#[cfg(feature = "whisper")]
unsafe extern "C" fn probe_encoder_begin(_: *mut whisper_rs::WhisperSysContext, _: *mut whisper_rs::WhisperSysState, ud: *mut std::ffi::c_void) -> bool {
    let p = &mut *(ud as *mut Probe);
    let now = Instant::now();
    if p.first_enc.is_none() { p.first_enc = Some(now); }
    p.enc_begin = Some(now); p.passes += 1; true
}

#[cfg(feature = "whisper")]
unsafe extern "C" fn probe_logits(_: *mut whisper_rs::WhisperSysContext, _: *mut whisper_rs::WhisperSysState, _: *const whisper_rs::WhisperTokenData, _: std::os::raw::c_int, _: *mut f32, ud: *mut std::ffi::c_void) {
    let p = &mut *(ud as *mut Probe);
    p.steps += 1;
    if let Some(b) = p.enc_begin.take() { p.enc += b.elapsed(); }
}

const HALLUCINATIONS: &[&str] = &[
    "thank you for watching", "thanks for watching", "thank you for watching and see you next time",
    "thank you so much for watching", "please subscribe", "please like and subscribe", "like and subscribe",
    "subscribe to my channel", "see you in the next video", "subtitles by the amaraorg community", "transcription by castingwords",
];
const WEAK_HALLUCINATIONS: &[&str] = &["thank you", "thanks", "you", "bye", "okay", "so"];

pub(crate) fn is_hallucination(text: &str, no_speech_prob: f32) -> bool {
    let n = normalize(text);
    if n.is_empty() { return false; }
    HALLUCINATIONS.contains(&n.as_str()) || n.contains("amaraorg") || n.starts_with("subtitles by")
        || (no_speech_prob > 0.6 && WEAK_HALLUCINATIONS.contains(&n.as_str()))
}

#[cfg(any(feature = "whisper", test))]
fn is_non_speech_tag(text: &str) -> bool {
    let t = text.trim();
    (t.starts_with('[') && t.ends_with(']')) || (t.starts_with('(') && t.ends_with(')'))
}

#[cfg(any(feature = "whisper", test))]
pub(crate) fn looks_looping(text: &str, audio_s: f32) -> bool {
    let words: Vec<String> = text.split_whitespace().map(|w| w.trim_matches(|c: char| !c.is_alphanumeric()).to_lowercase()).filter(|w| !w.is_empty()).collect();
    let n = words.len();
    if n as f32 > audio_s * 4.5 + 6.0 { return true; }
    (2..=8usize).take_while(|&len| n >= len * 3).any(|len| {
        (0..=n - len * 3).any(|i| words[i..i + len] == words[i + len..i + 2 * len] && words[i..i + len] == words[i + 2 * len..i + 3 * len])
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn tags_filtered() {
        assert!(is_non_speech_tag("[BLANK_AUDIO]") && is_non_speech_tag(" (music) ") && !is_non_speech_tag("hello (world)"));
    }
    #[test] fn hallucinations_dropped() {
        for (t, p, exp) in [("Thank you for watching!", 0.0, true), (" Thanks for watching. ", 0.1, true), ("Subtitles by the Amara.org community", 0.0, true), ("Please like and subscribe.", 0.0, true), ("Thank you for watching the kids tonight.", 0.0, false), ("Thank you.", 0.1, false), ("Thank you.", 0.9, true), ("", 0.9, false)] {
            assert_eq!(is_hallucination(t, p), exp);
        }
    }
    #[test] fn missing_model_is_a_clear_error() {
        let err = Engine::new(EngineConfig::new("/nonexistent/ggml-none.bin")).err().expect("must fail");
        #[cfg(feature = "whisper")] assert!(matches!(err, CoreError::ModelNotFound(_)));
        #[cfg(not(feature = "whisper"))] assert!(matches!(err, CoreError::SttUnavailable));
    }
    #[test] fn engine_is_send_sync() { fn check<T: Send + Sync>() {} check::<Engine>(); }
    #[test] fn flags_repeats_and_overlong_text() {
        assert!(looks_looping("What time is it? What time is it? What time is it? What time is it?", 3.0));
        assert!(looks_looping("See You See You See You See You See.", 2.0));
        assert!(!looks_looping("I think that the plan is good.", 2.5));
        assert!(!looks_looping("Please send the quarterly report to the whole team by Friday afternoon.", 4.0));
        assert!(!looks_looping("no no that is fine", 2.0));
    }
}
