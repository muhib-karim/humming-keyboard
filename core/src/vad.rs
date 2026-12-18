//! Energy-based voice activity detection (M1), delegating to `humming_core_fast::vad`.

use humming_core_fast::vad::{speech_ranges as fast_speech_ranges, VadParams};

#[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[cfg_attr(feature = "ffi", derive(uniffi::Record))]
pub struct VadConfig { pub enabled: bool, pub threshold_db: f32, pub frame_ms: u32, pub min_speech_ms: u32, pub padding_ms: u32 }

impl Default for VadConfig {
    fn default() -> Self { Self { enabled: true, threshold_db: -40.0, frame_ms: 30, min_speech_ms: 150, padding_ms: 200 } }
}

pub fn speech_ranges(samples: &[f32], sample_rate: u32, cfg: &VadConfig) -> Vec<(usize, usize)> {
    fast_speech_ranges(samples, sample_rate, &VadParams {
        threshold_db: cfg.threshold_db, frame_ms: cfg.frame_ms, min_speech_ms: cfg.min_speech_ms, padding_ms: cfg.padding_ms, max_zcr: 1.0,
    })
}

pub fn trim(samples: &[f32], sample_rate: u32, cfg: &VadConfig) -> Vec<f32> {
    if !cfg.enabled { return samples.to_vec(); }
    speech_ranges(samples, sample_rate, cfg).into_iter().flat_map(|(s, e)| samples[s..e].iter().copied()).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    fn tone(n: usize, amp: f32) -> Vec<f32> { (0..n).map(|i| amp * (i as f32 * 0.2).sin()).collect() }

    #[test] fn silence_is_empty() { assert!(trim(&vec![0.0; 16_000], 16_000, &VadConfig::default()).is_empty()); }
    #[test] fn finds_tone_between_silence() {
        let mut s = vec![0.0; 16_000]; s.extend(tone(8_000, 0.3)); s.extend(vec![0.0; 16_000]);
        let r = speech_ranges(&s, 16_000, &VadConfig::default());
        assert_eq!(r.len(), 1);
        assert!(r[0].0 <= 16_000 && r[0].0 >= 16_000 - 3_200 - 480);
        assert!(r[0].1 >= 24_000 && r[0].1 <= 24_000 + 3_200 + 480);
    }
    #[test] fn short_click_dropped() {
        let mut s = vec![0.0; 16_000]; s.extend(tone(480, 0.5)); s.extend(vec![0.0; 16_000]);
        assert!(speech_ranges(&s, 16_000, &VadConfig::default()).is_empty());
    }
}
