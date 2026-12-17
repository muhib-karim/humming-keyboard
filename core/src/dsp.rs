//! Pure-Rust speech DSP chain:
//! 1. DC blocking & 80 Hz 2nd-order Butterworth high-pass filter (`high_pass_80hz`).
//! 2. Hann-windowed sinc anti-aliasing resampler (`resample_sinc`) for 48k/44.1k -> 16k.
//! 3. Stationary frame-energy / soft spectral noise-floor suppression (`suppress_noise_floor`),
//!    preserving attack transients and low-level whisper articulation when enabled.

use std::f32::consts::PI;

const SINC_HALF_TAPS: usize = 8;

/// Removes sub-80 Hz rumble, plosive DC thumps, and mains hum using a cascaded
/// 2nd-order Butterworth high-pass biquad tuned for speech @ `sample_rate`.
pub fn high_pass_80hz(samples: &[f32], sample_rate: u32) -> Vec<f32> {
    if samples.len() < 4 || sample_rate <= 400 {
        return samples.to_vec();
    }
    let fs = sample_rate as f32;
    let omega = 2.0 * PI * 80.0 / fs;
    let sin_w = omega.sin();
    let cos_w = omega.cos();
    let alpha = sin_w / std::f32::consts::SQRT_2;

    let b0 = (1.0 + cos_w) * 0.5;
    let b1 = -(1.0 + cos_w);
    let b2 = (1.0 + cos_w) * 0.5;
    let a0 = 1.0 + alpha;
    let a1 = -2.0 * cos_w;
    let a2 = 1.0 - alpha;

    let (b0, b1, b2, a1, a2) = (b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0);

    let mut out = Vec::with_capacity(samples.len());
    let (mut x1, mut x2) = (0.0f32, 0.0f32);
    let (mut y1, mut y2) = (0.0f32, 0.0f32);

    for &x in samples {
        let y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
        x2 = x1;
        x1 = x;
        y2 = y1;
        y1 = y;
        out.push(if y.is_finite() { y } else { 0.0 });
    }
    out
}

/// Resamples mono PCM using a Hann-windowed sinc anti-aliasing filter.
/// Eliminates high-frequency aliasing foldback when downsampling 48 kHz / 44.1 kHz mic audio to 16 kHz.
pub fn resample_sinc(samples: &[f32], from_hz: u32, to_hz: u32) -> Vec<f32> {
    if samples.is_empty() || from_hz == 0 || to_hz == 0 || from_hz == to_hz {
        return samples.to_vec();
    }

    // Fast path for exact integer ratios (48k -> 16k = 3:1).
    let ratio = (to_hz as f64) / (from_hz as f64);
    let out_len = ((samples.len() as f64) * ratio).round().max(1.0) as usize;
    let cutoff = ratio.min(1.0) * 0.92;
    let half_taps = if cutoff < 1.0 {
        ((SINC_HALF_TAPS as f64) / cutoff).ceil() as isize
    } else {
        SINC_HALF_TAPS as isize
    }
    .clamp(8, 32);

    let mut out = Vec::with_capacity(out_len);
    for i in 0..out_len {
        let src_pos = (i as f64) / ratio;
        let center = src_pos.floor() as isize;
        let start = (center - half_taps + 1).max(0);
        let end = (center + half_taps).min((samples.len() as isize) - 1);

        let mut acc = 0.0f64;
        let mut w_sum = 0.0f64;
        for j in start..=end {
            let d = (j as f64) - src_pos;
            let x = d * cutoff;
            let sinc = if x.abs() < 1e-7 {
                cutoff
            } else {
                let px = std::f64::consts::PI * x;
                cutoff * px.sin() / px
            };
            let norm = (d / (half_taps as f64)).clamp(-1.0, 1.0);
            let hann = 0.5 * (1.0 + (std::f64::consts::PI * norm).cos());
            let w = sinc * hann;
            acc += (samples[j as usize] as f64) * w;
            w_sum += w;
        }
        let sample = if w_sum.abs() > 1e-9 { acc / w_sum } else { 0.0 };
        out.push(sample.clamp(-1.0, 1.0) as f32);
    }
    out
}

/// Mild stationary broadband noise-floor attenuation (soft Wiener gain in 20 ms overlapped frames).
/// Estimates ambient noise from the 15th percentile frame RMS across the utterance, then smoothly
/// attenuates only sub-floor background noise (never hard-gating speech syllables).
pub fn suppress_noise_floor(samples: &[f32], sample_rate: u32) -> Vec<f32> {
    if samples.len() < 320 || sample_rate == 0 {
        return samples.to_vec();
    }
    let frame_len = ((sample_rate as usize) / 50).max(160); // 20 ms
    let hop = frame_len / 2; // 50% overlap

    let mut frame_rms = Vec::new();
    let mut pos = 0;
    while pos + frame_len <= samples.len() {
        let slice = &samples[pos..pos + frame_len];
        let sq = slice.iter().map(|&s| s * s).sum::<f32>() / (frame_len as f32);
        frame_rms.push(sq.sqrt());
        pos += hop;
    }
    if frame_rms.len() < 4 {
        return samples.to_vec();
    }

    let mut sorted = frame_rms.clone();
    sorted.sort_by(|a, b| a.total_cmp(b));
    let noise_rms = sorted[sorted.len() * 15 / 100].max(1e-7);
    let peak_rms = sorted[sorted.len() - 1];
    // Skip if recording is already clean (dynamic range > 28 dB) or pure silence.
    if peak_rms < 1e-5 || peak_rms / noise_rms > 25.0 {
        return samples.to_vec();
    }

    let mut gain_curve = vec![0.0f32; samples.len()];
    let mut norm_curve = vec![0.0f32; samples.len()];
    let mut smooth_g = 1.0f32;

    for (idx, &rms) in frame_rms.iter().enumerate() {
        let snr_ratio = (rms / noise_rms).max(1.0);
        // Smooth Wiener-like gain curve floored at 0.28 (-11 dB) so consonants survive intact.
        let target_g = if snr_ratio <= 1.25 {
            0.28
        } else {
            let clean = (snr_ratio - 1.0) / snr_ratio;
            (0.28 + 0.72 * clean.clamp(0.0, 1.0)).clamp(0.28, 1.0)
        };
        smooth_g = 0.65 * smooth_g + 0.35 * target_g;

        let start = idx * hop;
        let end = (start + frame_len).min(samples.len());
        let len = (end - start) as f32;
        for j in start..end {
            let w = 0.5 * (1.0 - (2.0 * PI * ((j - start) as f32) / len).cos());
            gain_curve[j] += smooth_g * w;
            norm_curve[j] += w;
        }
    }

    samples
        .iter()
        .enumerate()
        .map(|(i, &s)| {
            let g = if norm_curve[i] > 1e-6 {
                gain_curve[i] / norm_curve[i]
            } else {
                smooth_g
            };
            (s * g.clamp(0.28, 1.0)).clamp(-1.0, 1.0)
        })
        .collect()
}

/// Full desktop 16 kHz speech conditioning pipeline: high-pass + optional noise-floor suppression.
pub fn condition_16k_speech(samples: &[f32], noise_suppression: bool) -> Vec<f32> {
    let hp = high_pass_80hz(samples, 16_000);
    if noise_suppression {
        suppress_noise_floor(&hp, 16_000)
    } else {
        hp
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn high_pass_attenuates_dc_and_preserves_speech_band() {
        let dc = vec![0.4f32; 8_000];
        let filtered_dc = high_pass_80hz(&dc, 16_000);
        assert!(filtered_dc[4000..].iter().all(|s| s.abs() < 1e-3));

        // 1 kHz speech-band tone should pass with near-unity amplitude.
        let tone: Vec<f32> = (0..4_000)
            .map(|i| 0.5 * (2.0 * PI * 1000.0 * (i as f32) / 16_000.0).sin())
            .collect();
        let filtered_tone = high_pass_80hz(&tone, 16_000);
        let rms = (filtered_tone[1000..].iter().map(|s| s * s).sum::<f32>() / 3000.0).sqrt();
        assert!(rms > 0.32, "expected ~0.353 RMS, got {rms}");
    }

    #[test]
    fn sinc_resampler_preserves_dc_and_rejects_high_frequency_alias() {
        let dc = vec![0.5f32; 48_000];
        let out_dc = resample_sinc(&dc, 48_000, 16_000);
        assert_eq!(out_dc.len(), 16_000);
        assert!((out_dc[500] - 0.5).abs() < 1e-4);

        // 14 kHz tone at 48 kHz exceeds 8 kHz Nyquist of 16 kHz and should be attenuated strongly.
        let hf: Vec<f32> = (0..48_000)
            .map(|i| 0.8 * (2.0 * PI * 14_000.0 * (i as f32) / 48_000.0).sin())
            .collect();
        let down = resample_sinc(&hf, 48_000, 16_000);
        let residual = (down[200..15_800].iter().map(|s| s * s).sum::<f32>() / 15_600.0).sqrt();
        assert!(residual < 0.05, "alias leakage too high: {residual}");
    }

    #[test]
    fn noise_suppressor_reduces_stationary_floor_while_keeping_speech() {
        let mut sig = vec![0.0f32; 16_000];
        for (i, s) in sig.iter_mut().enumerate() {
            let noise = if i % 2 == 0 { 0.04 } else { -0.04 };
            let speech = if (6_000..10_000).contains(&i) {
                0.35 * (2.0 * PI * 440.0 * (i as f32) / 16_000.0).sin()
            } else {
                0.0
            };
            *s = noise + speech;
        }
        let cleaned = suppress_noise_floor(&sig, 16_000);
        let quiet_in = sig[1_000..4_000].iter().map(|s| s.abs()).sum::<f32>() / 3_000.0;
        let quiet_out = cleaned[1_000..4_000].iter().map(|s| s.abs()).sum::<f32>() / 3_000.0;
        let speech_out = cleaned[7_000..9_000].iter().map(|s| s.abs()).sum::<f32>() / 2_000.0;
        assert!(quiet_out < quiet_in * 0.55, "quiet_in={quiet_in}, quiet_out={quiet_out}");
        assert!(speech_out > 0.15, "speech attenuated too much: {speech_out}");
    }
}
