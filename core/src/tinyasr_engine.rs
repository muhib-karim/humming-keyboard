//! Safe wrapper over the vendored TinyASR engine (Apache-2.0, `third_party/tinyasr`).
//!
//! One model pack is loaded at a time (~100 MB RAM, 30-40 MB download). A recognition takes exactly one language:
//! the caller passes it when the pack is single-language, or we ask `tinylid` (loaded from `tinylid.bin` beside the
//! model) to pick among the languages the pack names. Full-context `Transcription` is used for finished audio: it
//! runs the VAD and the full-context pass over the recording, keeps ~2-3 MB of audio in memory and is not affected
//! by the live-session growth fixed in `third_party/tinyasr/PATCHES.md`.

use std::path::Path;
use std::sync::Mutex;
use std::time::Instant;

use tinyasr::{lid, Models, Transcription, Word};

/// Sample rate every input buffer must be in (16 kHz mono f32).
pub const SAMPLE_RATE: u32 = 16_000;

/// A finished transcription.
#[derive(Debug, Clone)]
pub struct TinyAsrResult {
    pub text: String,
    /// The model's own code for the language that was recognized.
    pub language: String,
    pub stt_ms: u64,
}

struct Inner {
    models: Models,
    lid: Option<lid::Model>,
}

impl Inner {
    fn transcribe(
        &mut self,
        languages: &[String],
        lang: Option<&str>,
        samples: &[f32],
        beam: usize,
        phrases: &[String],
    ) -> Result<TinyAsrResult, String> {
        let t0 = Instant::now();
        let language = match lang.map(str::trim).filter(|l| !l.is_empty()) {
            Some(l) => l.to_string(),
            None if languages.len() == 1 => languages[0].clone(),
            None => detect_with(self.lid.as_ref(), languages, samples)
                .ok_or_else(|| "could not detect the spoken language".to_string())?,
        };
        let mut transcription = Transcription::new(&self.models, &language, beam.clamp(1, 8))
            .map_err(|e| format!("could not start recognition: {e}"))?;
        let refs: Vec<&str> = phrases.iter().map(String::as_str).filter(|p| !p.trim().is_empty()).collect();
        if !refs.is_empty() {
            transcription.set_context_phrases(&refs, 0.0);
        }
        for chunk in samples.chunks(SAMPLE_RATE as usize / 2) {
            transcription.push(chunk);
        }
        transcription.finish();
        let mut words: Vec<Word> = Vec::new();
        for piece in &mut transcription {
            words.extend(piece);
        }
        Ok(TinyAsrResult {
            text: join_words(&words),
            language: transcription.lang().to_string(),
            stt_ms: t0.elapsed().as_millis() as u64,
        })
    }
}

/// Thread-safe handle to one loaded TinyASR pack.
pub struct TinyAsrEngine {
    inner: Mutex<Inner>,
    languages: Vec<String>,
    pub load_ms: u64,
}

impl TinyAsrEngine {
    /// Load a pack (`*.tzf`, uncompressed) with its Silero VAD (`silero_vad.onnx`). `lid_path` is optional: when it
    /// is present and the pack names more than one language, recognition without an explicit language asks `tinylid`.
    pub fn load(asr: &Path, vad: &Path, lid_path: Option<&Path>, threads: usize) -> Result<Self, String> {
        if !asr.is_file() {
            return Err(format!("the speech model is missing: {}", asr.display()));
        }
        if !vad.is_file() {
            return Err(format!("the voice activity model is missing: {}", vad.display()));
        }
        let t0 = Instant::now();
        let mut models = Models::load_file(asr, vad).map_err(|e| format!("could not load the speech model: {e}"))?;
        if threads > 1 {
            models.set_threads(threads.min(8));
        }
        let languages: Vec<String> = models.langs().into_iter().map(str::to_string).collect();
        if languages.is_empty() {
            return Err("the speech model names no language".to_string());
        }
        let lid = match lid_path {
            Some(p) if p.is_file() && languages.len() > 1 => {
                let mut m = lid::Model::from_file(p).map_err(|e| format!("could not load the language detector: {e}"))?;
                let vad_bytes = std::fs::read(vad).map_err(|e| format!("cannot read {}: {e}", vad.display()))?;
                m.set_vad(&vad_bytes).map_err(|e| format!("could not bind the language detector: {e}"))?;
                if threads > 1 {
                    m.set_threads(threads.min(8));
                }
                Some(m)
            }
            _ => None,
        };
        Ok(Self { inner: Mutex::new(Inner { models, lid }), languages, load_ms: t0.elapsed().as_millis() as u64 })
    }

    /// The codes of the languages this pack recognizes.
    pub fn languages(&self) -> Vec<String> {
        self.languages.clone()
    }

    /// Engine version and model API version, for diagnostics.
    pub fn version(&self) -> u32 {
        tinyasr::version()
    }

    /// Runs the language detector over finished audio among the pack's languages (None when no detector is loaded or
    /// the audio holds no speech).
    pub fn detect_language(&self, samples: &[f32]) -> Option<String> {
        let g = self.inner.lock().ok()?;
        detect_with(g.lid.as_ref(), &self.languages, samples)
    }

    /// Transcribe finished 16 kHz mono audio. `lang` is one of `languages()`; when `None`, the pack's single
    /// language is used, or `tinylid` picks one. `phrases` bias the decoder toward custom words.
    pub fn transcribe(
        &self,
        lang: Option<&str>,
        samples: &[f32],
        beam: usize,
        phrases: &[String],
    ) -> Result<TinyAsrResult, String> {
        let mut g = self.inner.lock().map_err(|_| "the speech engine lock is poisoned".to_string())?;
        g.transcribe(&self.languages, lang, samples, beam, phrases)
    }

    /// Like [`Self::transcribe`] without waiting for a running recognition (live previews skip a busy engine).
    pub fn try_transcribe(
        &self,
        lang: Option<&str>,
        samples: &[f32],
        beam: usize,
        phrases: &[String],
    ) -> Option<Result<TinyAsrResult, String>> {
        let mut g = self.inner.try_lock().ok()?;
        Some(g.transcribe(&self.languages, lang, samples, beam, phrases))
    }
}

fn detect_with(lid: Option<&lid::Model>, languages: &[String], samples: &[f32]) -> Option<String> {
    let model = lid?;
    let refs: Vec<&str> = languages.iter().map(String::as_str).collect();
    model.detect(samples, &refs).map(|(lang, _)| lang)
}

/// Joins recognized words: a space appears before a word unless it says it joins the previous one (Chinese, Khmer,
/// or punctuation the model wrote as its own piece).
pub fn join_words(words: &[Word]) -> String {
    let mut out = String::new();
    for w in words {
        let text = w.text.trim();
        if text.is_empty() {
            continue;
        }
        if !out.is_empty() && !w.join {
            out.push(' ');
        }
        out.push_str(text);
    }
    out.trim().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn word(text: &str, join: bool) -> Word {
        Word { text: text.into(), start: 0.0, end: 0.0, join }
    }

    #[test]
    fn words_join_with_spaces_except_flagged_ones() {
        assert_eq!(join_words(&[word("Hello,", false), word("world", false), word(".", true)]), "Hello, world.");
        assert_eq!(join_words(&[word("你", false), word("好", true)]), "你好");
        assert_eq!(join_words(&[]), "");
    }

    #[test]
    fn missing_model_is_an_error() {
        let e = TinyAsrEngine::load(Path::new("/nonexistent/model.tzf"), Path::new("/nonexistent/vad.onnx"), None, 2);
        assert!(e.err().unwrap_or_default().contains("missing"));
    }

    #[test]
    fn sample_rate_is_16k() {
        assert_eq!(SAMPLE_RATE, tinyasr::SAMPLE_RATE);
    }
}
