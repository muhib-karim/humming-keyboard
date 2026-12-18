//! Pure-Rust speech DSP chain: 80 Hz Butterworth HPF, Hann-windowed sinc resampler, and soft noise-floor suppression.

use std::f32::consts::PI;

const SINC_HALF_TAPS: usize = 8;
const MAX_TAPS: usize = 64;
const TAP_MASK: usize = MAX_TAPS - 1;

#[inline]
fn finite_pcm(s: f32) -> f32 { if s.is_finite() { s } else { 0.0 } }

/// Removes sub-80 Hz rumble and DC thumps in-place using a 2nd-order Butterworth high-pass biquad.
pub fn high_pass_80hz_in_place(samples: &mut [f32], sample_rate: u32) {
    if samples.len() < 4 || sample_rate <= 400 { for s in samples { *s = finite_pcm(*s); } return; }
    let (sin_w, cos_w) = (2.0 * PI * 80.0 / sample_rate as f32).sin_cos();
    let alpha = sin_w / std::f32::consts::SQRT_2;
    let a0 = 1.0 + alpha;
    let (b0, b1, b2, a1, a2) = ((1.0 + cos_w) * 0.5 / a0, -(1.0 + cos_w) / a0, (1.0 + cos_w) * 0.5 / a0, -2.0 * cos_w / a0, (1.0 - alpha) / a0);
    let (mut x1, mut x2, mut y1, mut y2) = (0.0f32, 0.0f32, 0.0f32, 0.0f32);
    for slot in samples {
        let x = finite_pcm(*slot);
        let y = finite_pcm(b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2);
        (x2, x1, y2, y1) = (x1, x, y1, y);
        *slot = y;
    }
}

pub fn high_pass_80hz(samples: &[f32], sample_rate: u32) -> Vec<f32> {
    let mut out = samples.to_vec();
    high_pass_80hz_in_place(&mut out, sample_rate);
    out
}

pub struct SincResampler {
    from: u64, to: u64, phases: u64, stride: usize, kernels: Vec<f32>,
    history: [f32; MAX_TAPS], received: u64, next: u64,
}

impl SincResampler {
    pub fn new(from_hz: u32, to_hz: u32) -> Self {
        let (from, to) = (u64::from(from_hz), u64::from(to_hz));
        let (mut phases, mut stride, mut kernels) = (0u64, 0usize, Vec::new());
        if from != 0 && to != 0 && from != to {
            let (mut a, mut b) = (from, to);
            while b != 0 { (a, b) = (b, a % b); }
            phases = (to / a).min(512);
            let cutoff = (to as f64 / from as f64).min(1.0) * 0.92;
            let half = (SINC_HALF_TAPS as f64 / cutoff).ceil().min((MAX_TAPS / 2) as f64) as i32;
            stride = 2 * half as usize;
            kernels.reserve(phases as usize * stride);
            let mut raw = Vec::with_capacity(stride);
            for p in 0..phases {
                raw.clear();
                let (frac, mut sum) = (p as f64 / phases as f64, 0.0f64);
                for j in (1 - half)..=half {
                    let d = j as f64 - frac;
                    let x = std::f64::consts::PI * d * cutoff;
                    let sinc = if x.abs() < 1e-7 { cutoff } else { cutoff * x.sin() / x };
                    let w = sinc * 0.5 * (1.0 + (std::f64::consts::PI * d / half as f64).cos());
                    sum += w; raw.push(w);
                }
                let inv = if sum.abs() > 1e-9 { 1.0 / sum } else { 0.0 };
                kernels.extend(raw.iter().map(|&w| (w * inv) as f32));
            }
        }
        Self { from, to, phases, stride, kernels, history: [0.0; MAX_TAPS], received: 0, next: 0 }
    }

    pub fn push(&mut self, input: &[f32], out: &mut Vec<f32>, cap: usize) {
        if self.kernels.is_empty() { out.extend(input.iter().take(cap.saturating_sub(out.len())).copied().map(finite_pcm)); return; }
        let half = (self.stride / 2) as u64;
        for &s in input {
            self.history[self.received as usize & TAP_MASK] = finite_pcm(s);
            self.received += 1;
            while self.next / self.to + half < self.received { self.emit(out, cap); }
        }
    }

    pub fn finish(&mut self, out: &mut Vec<f32>, cap: usize) {
        if self.received == 0 { return; }
        let count = ((self.received * self.to + self.from / 2) / self.from).max(1);
        while self.next / self.from < count { self.emit(out, cap); }
        (self.next, self.received) = (0, 0);
    }

    fn emit(&mut self, out: &mut Vec<f32>, cap: usize) {
        if out.len() < cap {
            let center = self.next / self.to;
            let phase = ((self.next % self.to) * self.phases / self.to) as usize;
            let weights = &self.kernels[phase * self.stride..(phase + 1) * self.stride];
            let left = (self.stride / 2 - 1) as u64;
            let (first, skip) = (center.saturating_sub(left), left.saturating_sub(center) as usize);
            let available = (self.received - first).min(MAX_TAPS as u64) as usize;
            let sample = if skip == 0 && available >= self.stride {
                weights.iter().enumerate().map(|(i, &w)| self.history[(first as usize).wrapping_add(i) & TAP_MASK] * w).sum()
            } else {
                let (mut acc, mut sum) = (0.0f32, 0.0f32);
                for (i, &w) in weights[skip..].iter().take(available).enumerate() {
                    acc += self.history[(first as usize).wrapping_add(i) & TAP_MASK] * w; sum += w;
                }
                if sum.abs() > 1e-9 { acc / sum } else { 0.0 }
            };
            out.push(sample.clamp(-1.0, 1.0));
        }
        self.next += self.from;
    }
}

pub fn resample_sinc(samples: &[f32], from_hz: u32, to_hz: u32) -> Vec<f32> {
    if samples.is_empty() { return Vec::new(); }
    let mut resampler = SincResampler::new(from_hz, to_hz);
    let len = if from_hz == 0 || to_hz == 0 { samples.len() } else { (samples.len() as f64 * to_hz as f64 / from_hz as f64).round().max(1.0) as usize };
    let mut out = Vec::with_capacity(len);
    resampler.push(samples, &mut out, len);
    resampler.finish(&mut out, len);
    out
}

fn suppress_noise_floor_in_place(samples: &mut [f32], sample_rate: u32) {
    if samples.len() < 320 || sample_rate == 0 { return; }
    let (frame_len, mut pos, mut frame_rms) = (((sample_rate as usize) / 50).max(160), 0, Vec::new());
    let hop = frame_len / 2;
    while pos + frame_len <= samples.len() {
        frame_rms.push((samples[pos..pos + frame_len].iter().map(|&s| s * s).sum::<f32>() / frame_len as f32).sqrt());
        pos += hop;
    }
    if frame_rms.len() < 4 { return; }
    let mut sorted = frame_rms.clone();
    sorted.sort_by(|a, b| a.total_cmp(b));
    let (noise_rms, peak_rms) = (sorted[sorted.len() * 15 / 100].max(1e-7), sorted[sorted.len() - 1]);
    if peak_rms < 1e-5 || peak_rms / noise_rms > 25.0 { return; }

    let hann: Vec<f32> = (0..frame_len).map(|k| 0.5 * (1.0 - (2.0 * PI * k as f32 / frame_len as f32).cos())).collect();
    let (mut gain_curve, mut norm_curve, mut smooth_g) = (vec![0.0f32; samples.len()], vec![0.0f32; samples.len()], 1.0f32);
    for (idx, &rms) in frame_rms.iter().enumerate() {
        let snr = (rms / noise_rms).max(1.0);
        let target_g = if snr <= 1.25 { 0.28 } else { (0.28 + 0.72 * ((snr - 1.0) / snr).clamp(0.0, 1.0)).clamp(0.28, 1.0) };
        smooth_g = 0.65 * smooth_g + 0.35 * target_g;
        let (start, end) = (idx * hop, (idx * hop + frame_len).min(samples.len()));
        let full = end - start == frame_len;
        for j in start..end {
            let w = if full { hann[j - start] } else { 0.5 * (1.0 - (2.0 * PI * (j - start) as f32 / (end - start) as f32).cos()) };
            gain_curve[j] += smooth_g * w; norm_curve[j] += w;
        }
    }
    for (i, s) in samples.iter_mut().enumerate() {
        let g = if norm_curve[i] > 1e-6 { gain_curve[i] / norm_curve[i] } else { smooth_g };
        *s = (*s * g.clamp(0.28, 1.0)).clamp(-1.0, 1.0);
    }
}

pub fn suppress_noise_floor(samples: &[f32], sample_rate: u32) -> Vec<f32> {
    let mut out = samples.to_vec();
    suppress_noise_floor_in_place(&mut out, sample_rate);
    out
}

pub fn condition_16k_speech(samples: &[f32], noise_suppression: bool) -> Vec<f32> {
    let mut out = samples.to_vec();
    high_pass_80hz_in_place(&mut out, 16_000);
    if noise_suppression { suppress_noise_floor_in_place(&mut out, 16_000); }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn high_pass_attenuates_dc_and_preserves_speech_band() {
        assert!(high_pass_80hz(&vec![0.4f32; 8_000], 16_000)[4000..].iter().all(|s| s.abs() < 1e-3));
        let tone: Vec<f32> = (0..4_000).map(|i| 0.5 * (2.0 * PI * 1000.0 * i as f32 / 16_000.0).sin()).collect();
        let rms = (high_pass_80hz(&tone, 16_000)[1000..].iter().map(|s| s * s).sum::<f32>() / 3000.0).sqrt();
        assert!(rms > 0.32, "expected ~0.353 RMS, got {rms}");
    }
    #[test] fn sinc_resampler_preserves_dc_and_rejects_high_frequency_alias() {
        let out_dc = resample_sinc(&vec![0.5f32; 48_000], 48_000, 16_000);
        assert_eq!(out_dc.len(), 16_000);
        assert!((out_dc[500] - 0.5).abs() < 1e-4);
        let hf: Vec<f32> = (0..48_000).map(|i| 0.8 * (2.0 * PI * 14_000.0 * i as f32 / 48_000.0).sin()).collect();
        let down = resample_sinc(&hf, 48_000, 16_000);
        let residual = (down[200..15_800].iter().map(|s| s * s).sum::<f32>() / 15_600.0).sqrt();
        assert!(residual < 0.05, "alias leakage too high: {residual}");
    }
    #[test] fn bad_pcm_cannot_silence_the_rest_of_an_utterance() {
        let mut pcm = vec![0.0; 3_200];
        (pcm[16], pcm[32], pcm[47], pcm[1_500]) = (f32::NAN, f32::INFINITY, f32::NEG_INFINITY, 0.75);
        for rate in [16_000, 44_100, 48_000] {
            let out = condition_16k_speech(&resample_sinc(&pcm, rate, 16_000), true);
            assert!(out.iter().all(|s| s.is_finite()) && out[400..].iter().any(|s| s.abs() > 0.1));
        }
        assert!(high_pass_80hz(&pcm, 16_000)[1_500] > 0.5);
    }
    #[test] fn streaming_preserves_speech_and_rejects_aliases_across_callback_boundaries() {
        for rate in [44_100, 48_000, 96_000] {
            let input: Vec<f32> = (0..rate).map(|i| { let t = 2.0 * std::f64::consts::PI * i as f64 / rate as f64; (0.4 * (1000.0 * t).sin() + 0.5 * (14_000.0 * t).sin()) as f32 }).collect();
            let (mut stream, mut out) = (SincResampler::new(rate, 16_000), Vec::new());
            for chunk in input.chunks(127) { stream.push(chunk, &mut out, usize::MAX); }
            stream.finish(&mut out, usize::MAX);
            assert_eq!(out.len(), 16_000);
            assert_eq!(out, resample_sinc(&input, rate, 16_000));
            let err: f64 = out.iter().enumerate().take(15_980).skip(20).map(|(i, &s)| (f64::from(s) - 0.4 * (2.0 * std::f64::consts::PI * i as f64 / 16.0).sin()).powi(2)).sum();
            assert!((err / 15_960.0).sqrt() < 0.01);
        }
    }
    #[test] fn streaming_handles_drains_short_recordings_reuse_and_cap() {
        for rate in [8_000, 16_000, 44_100, 48_000] {
            let mut stream = SincResampler::new(rate, 16_000);
            for len in [0, 1, 28, 29, 479, 999] {
                let (input, mut out, mut drained) = (vec![0.5; len], Vec::new(), Vec::new());
                for chunk in input.chunks(11) { stream.push(chunk, &mut out, usize::MAX); drained.append(&mut out); }
                stream.finish(&mut drained, usize::MAX); stream.finish(&mut drained, usize::MAX);
                assert_eq!(drained.len(), ((len as f64 * 16_000.0 / rate as f64).round() as usize).max(usize::from(len > 0)));
                assert!(drained.iter().all(|s| (*s - 0.5).abs() < 1e-5));
            }
            let mut capped = Vec::new();
            stream.push(&[0.25; 480], &mut capped, 159);
            stream.finish(&mut capped, 159);
            assert_eq!(capped.len(), 159);
        }
    }
    #[test] fn noise_suppressor_reduces_stationary_floor_while_keeping_speech() {
        let mut sig = vec![0.0f32; 16_000];
        for (i, s) in sig.iter_mut().enumerate() {
            *s = (if i % 2 == 0 { 0.04 } else { -0.04 }) + if (6_000..10_000).contains(&i) { 0.35 * (2.0 * PI * 440.0 * i as f32 / 16_000.0).sin() } else { 0.0 };
        }
        let cleaned = suppress_noise_floor(&sig, 16_000);
        let quiet_in = sig[1_000..4_000].iter().map(|s| s.abs()).sum::<f32>() / 3_000.0;
        let quiet_out = cleaned[1_000..4_000].iter().map(|s| s.abs()).sum::<f32>() / 3_000.0;
        let speech_out = cleaned[7_000..9_000].iter().map(|s| s.abs()).sum::<f32>() / 2_000.0;
        assert!(quiet_out < quiet_in * 0.55 && speech_out > 0.15);
    }
}
