//! UniFFI bindings (feature `ffi`): Kotlin for Android, Swift for iOS.

use crate::{CleanupOpts, Dictation, EditCommand, EditOutcome, SpeedOpts, Timing, Transcript, VadConfig};
use std::sync::Arc;

#[derive(Debug, Clone, uniffi::Record)]
pub struct EngineConfig {
    pub model_path: String, pub language: Option<String>, pub vad: VadConfig, pub threads: Option<u32>,
    pub cleanup: CleanupOpts, pub initial_prompt: Option<String>, pub speed: SpeedOpts,
}

impl From<EngineConfig> for crate::EngineConfig {
    fn from(c: EngineConfig) -> Self {
        let mut cfg = crate::EngineConfig::new(c.model_path);
        (cfg.language, cfg.vad, cfg.threads, cfg.cleanup, cfg.initial_prompt, cfg.speed) =
            (c.language, c.vad, c.threads, c.cleanup, c.initial_prompt, c.speed);
        cfg
    }
}

#[derive(Debug, uniffi::Error)]
pub enum CoreError {
    ModelNotFound { path: String }, ModelLoad { detail: String }, SttUnavailable, Audio { detail: String }, Transcribe { detail: String },
}

impl std::fmt::Display for CoreError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::ModelNotFound { path } => write!(f, "whisper model not found at {path}"),
            Self::ModelLoad { detail } => write!(f, "could not load the whisper model: {detail}"),
            Self::SttUnavailable => write!(f, "speech-to-text is not compiled in"),
            Self::Audio { detail } => write!(f, "audio error: {detail}"),
            Self::Transcribe { detail } => write!(f, "transcription failed: {detail}"),
        }
    }
}
impl std::error::Error for CoreError {}

impl From<crate::CoreError> for CoreError {
    fn from(e: crate::CoreError) -> Self {
        match e {
            crate::CoreError::ModelNotFound(p) => Self::ModelNotFound { path: p.display().to_string() },
            crate::CoreError::ModelLoad(detail) => Self::ModelLoad { detail },
            crate::CoreError::SttUnavailable => Self::SttUnavailable,
            crate::CoreError::Audio(detail) => Self::Audio { detail },
            crate::CoreError::Transcribe(detail) => Self::Transcribe { detail },
            #[allow(unreachable_patterns)]
            other => Self::Transcribe { detail: other.to_string() },
        }
    }
}

#[derive(uniffi::Object)]
pub struct Engine { inner: crate::Engine }

#[uniffi::export]
impl Engine {
    #[uniffi::constructor]
    pub fn new(config: EngineConfig) -> Result<Arc<Self>, CoreError> { Ok(Arc::new(Self { inner: crate::Engine::new(config.into())? })) }
    pub fn transcribe_pcm(&self, samples: Vec<f32>, sample_rate: u32) -> Result<Transcript, CoreError> { Ok(self.inner.transcribe_pcm(&samples, sample_rate)?) }
    pub fn dictate(&self, samples: Vec<f32>, sample_rate: u32) -> Result<Dictation, CoreError> { Ok(self.inner.dictate(&samples, sample_rate)?) }
    pub fn warmup(&self) -> Result<Timing, CoreError> { Ok(self.inner.warmup()?) }
}

#[uniffi::export] pub fn default_speed_opts() -> SpeedOpts { SpeedOpts::default() }
#[uniffi::export] pub fn m2_speed_opts() -> SpeedOpts { SpeedOpts::m2() }
#[uniffi::export] pub fn cleanup(text: String, opts: CleanupOpts) -> String { crate::cleanup(&text, &opts) }
#[uniffi::export] pub fn default_cleanup_opts() -> CleanupOpts { CleanupOpts::default() }
#[uniffi::export] pub fn default_vad_config() -> VadConfig { VadConfig::default() }

#[uniffi::export]
pub fn default_engine_config(model_path: String) -> EngineConfig {
    let c = crate::EngineConfig::new(model_path.clone());
    EngineConfig { model_path, language: c.language, vad: c.vad, threads: c.threads, cleanup: c.cleanup, initial_prompt: c.initial_prompt, speed: c.speed }
}

#[uniffi::export] pub fn core_version() -> String { env!("CARGO_PKG_VERSION").to_string() }
#[uniffi::export] pub fn stt_available() -> bool { cfg!(feature = "whisper") }

#[derive(Debug, Clone, uniffi::Record)]
pub struct VoiceEditResult { pub command: EditCommand, pub outcome: Option<EditOutcome> }

#[uniffi::export]
pub fn voice_edit(text: String, utterance: String) -> Option<VoiceEditResult> {
    crate::voice_command(&text, &utterance).map(|(command, outcome)| VoiceEditResult { command, outcome })
}
