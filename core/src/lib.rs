//! humming-core: the shared Humming dictation pipeline.

#[cfg(feature = "ffi")]
uniffi::setup_scaffolding!();

pub mod audio;
pub mod cleanup;
pub mod dsp;
mod engine;
mod error;
#[cfg(feature = "ffi")]
pub mod ffi;
pub mod model;
pub mod text_cleanup;
#[cfg(feature = "tinyasr")]
pub mod tinyasr_engine;
#[cfg(feature = "jni")]
mod tinyasr_jni;
#[cfg(feature = "tinyasr-ffi")]
mod tinyasr_ffi;
pub mod vad;
pub mod vocab;
pub mod voice_edit;

pub use cleanup::{cleanup, CleanupOpts, DictionaryEntry};
pub use engine::{Dictation, Engine, EngineConfig, Segment, SpeedOpts, Timing, Transcript};
pub use error::CoreError;
pub use vad::VadConfig;
pub use voice_edit::{apply_command, parse_command, voice_command, EditCommand, EditOutcome};

/// The sample rate the engine works at. Other rates are resampled on the way in.
pub const SAMPLE_RATE: u32 = 16_000;

#[cfg(test)]
mod vector_tests {
    #[derive(serde::Deserialize)]
    struct BanglaVec { input: String, expected: String }

    #[derive(serde::Deserialize)]
    struct SpokenNumberVec {
        input: String,
        expected: String,
        #[serde(default)]
        protected_terms: Vec<String>,
    }

    #[test]
    fn shared_bangla_vectors_match_fast_core() {
        let rows: Vec<BanglaVec> = serde_json::from_str(include_str!("../testdata/bangla_vectors.json")).unwrap();
        assert!(rows.len() >= 30);
        for row in rows {
            assert_eq!(humming_core_fast::bangla::transliterate(&row.input), row.expected, "bangla mismatch for {:?}", row.input);
        }
    }

    #[test]
    fn shared_spoken_numbers_vectors_match_fast_core() {
        let rows: Vec<SpokenNumberVec> = serde_json::from_str(include_str!("../testdata/spoken_numbers_vectors.json")).unwrap();
        assert!(rows.len() >= 40);
        for row in rows {
            let refs: Vec<&str> = row.protected_terms.iter().map(String::as_str).collect();
            assert_eq!(
                humming_core_fast::spoken_numbers::spoken_numbers(&row.input, &refs),
                row.expected,
                "spoken_numbers mismatch for {:?}",
                row.input
            );
        }
    }
}
