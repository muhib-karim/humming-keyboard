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
        return samples.iter().copied().map(finite_pcm).collect();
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
        // Never let one invalid device sample poison all following biquad feedback.
        let x = finite_pcm(x);
        let y = finite_pcm(b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2);
        x2 = x1;
        x1 = x;
        y2 = y1;
        y1 = y;
        out.push(y);
    }
    out
}

fn finite_pcm(s: f32) -> f32 {
    if s.is_finite() { s } else { 0.0 }
}

const MAX_TAPS: usize = 64;

/// Stateful Hann-windowed sinc for file import and live mic / loopback capture.
/// Holds at most 64 input samples between callbacks. A small lookahead lets us
/// use the same centered filter on both paths, without padding at chunk edges.
pub struct SincResampler {
    from: u64,
    to: u64,
    kernels: Vec<Vec<f64>>,
    history: [f32; MAX_TAPS],
    received: u64,
    // Input time of the next output, in 1/to units of an input sample.
    // Integer arithmetic avoids cumulative drift on long 44.1 kHz recordings.
    next: u64,
}

impl SincResampler {
    pub fn new(from_hz: u32, to_hz: u32) -> Self {
        let (from, to) = (u64::from(from_hz), u64::from(to_hz));
        let mut kernels = Vec::new();
        if from != 0 && to != 0 && from != to {
            // Only one phase at 48 -> 16 kHz, 160 phases at 44.1 -> 16 kHz.
            // Bound the table for unusual rates. No trig or filter allocation in push().
            let (mut a, mut b) = (from, to);
            while b != 0 {
                (a, b) = (b, a % b);
            }
            let phases = (to / a).min(512);
            let cutoff = (to as f64 / from as f64).min(1.0) * 0.92;
            let half = (SINC_HALF_TAPS as f64 / cutoff).ceil().min((MAX_TAPS / 2) as f64) as i32;
            for p in 0..phases {
                let fraction = p as f64 / phases as f64;
                let mut weights = Vec::with_capacity(2 * half as usize);
                for j in (1 - half)..=half {
                    let d = j as f64 - fraction;
                    let x = std::f64::consts::PI * d * cutoff;
                    let sinc = if x.abs() < 1e-7 { cutoff } else { cutoff * x.sin() / x };
                    let hann = 0.5 * (1.0 + (std::f64::consts::PI * d / half as f64).cos());
                    weights.push(sinc * hann);
                }
                kernels.push(weights);
            }
        }
        Self { from, to, kernels, history: [0.0; MAX_TAPS], received: 0, next: 0 }
    }

    /// Append ready output, leaving the last half-window pending. `cap` is a
    /// maximum output buffer length; use usize::MAX for continuous recording.
    pub fn push(&mut self, input: &[f32], out: &mut Vec<f32>, cap: usize) {
        if self.kernels.is_empty() {
            out.extend(input.iter().take(cap.saturating_sub(out.len())).copied().map(finite_pcm));
            return;
        }
        let half = (self.kernels[0].len() / 2) as u64;
        for &s in input {
            self.history[self.received as usize % MAX_TAPS] = finite_pcm(s);
            self.received += 1;
            while self.next / self.to + half < self.received {
                self.emit(out, cap);
            }
        }
    }

    /// Flush the final half-window exactly once, then reset for the next recording.
    pub fn finish(&mut self, out: &mut Vec<f32>, cap: usize) {
        if self.received == 0 {
            return;
        }
        let count = ((self.received * self.to + self.from / 2) / self.from).max(1);
        while self.next / self.from < count {
            self.emit(out, cap);
        }
        self.next = 0;
        self.received = 0;
    }

    fn emit(&mut self, out: &mut Vec<f32>, cap: usize) {
        if out.len() < cap {
            let center = self.next / self.to;
            let phase = (self.next % self.to) * self.kernels.len() as u64 / self.to;
            let weights = &self.kernels[phase as usize];
            // At the recording boundaries only, normalize over the available samples.
            let left = (weights.len() / 2 - 1) as u64;
            let first = center.saturating_sub(left);
            let skip = left.saturating_sub(center) as usize;
            let available = (self.received - first).min(MAX_TAPS as u64) as usize;
            let mut acc = 0.0;
            let mut sum = 0.0;
            for (i, &w) in weights[skip..].iter().take(available).enumerate() {
                acc += f64::from(self.history[(first as usize).wrapping_add(i) % MAX_TAPS]) * w;
                sum += w;
            }
            let sample = if sum.abs() > 1e-9 { acc / sum } else { 0.0 };
            out.push(sample.clamp(-1.0, 1.0) as f32);
        }
        self.next += self.from;
    }
}

/// Resamples mono PCM with the same anti-aliasing filter as the live capture path.
pub fn resample_sinc(samples: &[f32], from_hz: u32, to_hz: u32) -> Vec<f32> {
    if samples.is_empty() {
        return Vec::new();
    }
    let mut resampler = SincResampler::new(from_hz, to_hz);
    let len = if from_hz == 0 || to_hz == 0 {
        samples.len()
    } else {
        (samples.len() as f64 * to_hz as f64 / from_hz as f64).round().max(1.0) as usize
    };
    let mut out = Vec::with_capacity(len);
    resampler.push(samples, &mut out, len);
    resampler.finish(&mut out, len);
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
    fn bad_pcm_cannot_silence_the_rest_of_an_utterance() {
        let mut pcm = vec![0.0; 3_200];
        pcm[16] = f32::NAN;
        pcm[32] = f32::INFINITY;
        pcm[47] = f32::NEG_INFINITY;
        pcm[1_500] = 0.75;
        for rate in [16_000, 44_100, 48_000] {
            let out = condition_16k_speech(&resample_sinc(&pcm, rate, 16_000), true);
            assert!(out.iter().all(|s| s.is_finite()));
            assert!(out[400..].iter().any(|s| s.abs() > 0.1), "lost speech at {rate}");
        }
        let direct = high_pass_80hz(&pcm, 16_000);
        assert!(direct[1_500] > 0.5);
    }

    #[test]
    fn streaming_preserves_speech_and_rejects_aliases_across_callback_boundaries() {
        for rate in [44_100, 48_000, 96_000] {
            let input: Vec<f32> = (0..rate)
                .map(|i| {
                    let t = 2.0 * std::f64::consts::PI * i as f64 / rate as f64;
                    (0.4 * (1000.0 * t).sin() + 0.5 * (14_000.0 * t).sin()) as f32
                })
                .collect();
            let mut stream = SincResampler::new(rate, 16_000);
            let mut out = Vec::new();
            for chunk in input.chunks(127) {
                stream.push(chunk, &mut out, usize::MAX);
            }
            stream.finish(&mut out, usize::MAX);
            assert_eq!(out.len(), 16_000);
            assert_eq!(out, resample_sinc(&input, rate, 16_000));
            // A linear 48 -> 16 kHz decimator folds the 14 kHz tone into a loud 2 kHz tone.
            let error = out.iter().enumerate().take(15_980).skip(20).map(|(i, &s)| {
                let want = 0.4 * (2.0 * std::f64::consts::PI * i as f64 / 16.0).sin();
                (f64::from(s) - want).powi(2)
            }).sum::<f64>();
            let rms = (error / 15_960.0).sqrt();
            assert!(rms < 0.01, "{rate} Hz: RMS error {rms}");
        }
    }

    #[test]
    fn streaming_handles_drains_short_recordings_reuse_and_cap() {
        for rate in [8_000, 16_000, 44_100, 48_000] {
            let mut stream = SincResampler::new(rate, 16_000);
            for len in [0, 1, 28, 29, 479, 999] {
                let input = vec![0.5; len];
                let mut out = Vec::new();
                let mut drained = Vec::new();
                for chunk in input.chunks(11) {
                    stream.push(chunk, &mut out, usize::MAX);
                    drained.append(&mut out);
                }
                stream.finish(&mut drained, usize::MAX);
                stream.finish(&mut drained, usize::MAX);
                let want = ((len as f64 * 16_000.0 / rate as f64).round() as usize)
                    .max(usize::from(len > 0));
                assert_eq!(drained.len(), want);
                assert!(drained.iter().all(|s| (*s - 0.5).abs() < 1e-5));
            }
            let mut capped = Vec::new();
            stream.push(&[0.25; 480], &mut capped, 159);
            stream.finish(&mut capped, 159);
            assert_eq!(capped.len(), 159);
        }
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
