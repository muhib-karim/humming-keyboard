//! humming-core: the shared Humming dictation pipeline.
//!
//! audio (16 kHz mono f32) → energy VAD trim → whisper.cpp STT → rule-based cleanup.
//! See `INTERFACE.md` for the contract the desktop shell builds against.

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
    struct BanglaVec {
        input: String,
        expected: String,
    }

    #[test]
    fn shared_bangla_vectors_match_fast_core() {
        let raw = include_str!("../testdata/bangla_vectors.json");
        let rows: Vec<BanglaVec> = serde_json::from_str(raw).unwrap();
        assert!(rows.len() >= 30);
        for row in rows {
            assert_eq!(
                humming_core_fast::bangla::transliterate(&row.input),
                row.expected,
                "bangla mismatch for {:?}",
                row.input
            );
        }
    }
}
