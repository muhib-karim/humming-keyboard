//! Zero-allocation Energy + ZCR Voice Activity Detection (VAD) framing.

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct VadParams {
    pub threshold_db: f32,
    pub frame_ms: u32,
    pub min_speech_ms: u32,
    pub padding_ms: u32,
    /// Optional upper bound on zero-crossing rate (0.0..1.0) to reject pure high-frequency clicks/hiss.
    pub max_zcr: f32,
}

impl Default for VadParams {
    fn default() -> Self {
        Self { threshold_db: -40.0, frame_ms: 30, min_speech_ms: 150, padding_ms: 200, max_zcr: 0.65 }
    }
}

/// Detect speech sample ranges `[start, end)` padded and merged.
pub fn speech_ranges(samples: &[f32], sample_rate: u32, cfg: &VadParams) -> Vec<(usize, usize)> {
    if samples.is_empty() || sample_rate == 0 { return Vec::new(); }
    let ms = |m: u32| (sample_rate as u64 * m as u64 / 1000) as usize;
    let (frame, min_len, pad) = (ms(cfg.frame_ms.max(1)).max(1), ms(cfg.min_speech_ms), ms(cfg.padding_ms));
    // Exact linear-power threshold matching `20 * log10(sqrt(mean_sq) + 1e-10) > threshold_db`
    let rms_thresh = (10.0f64.powf(cfg.threshold_db as f64 / 20.0) - 1e-10).max(0.0);
    let power_thresh = (rms_thresh * rms_thresh) as f32;
    let check_zcr = cfg.max_zcr < 1.0;

    let (mut raw, mut run_start) = (Vec::new(), None);
    for (i, chunk) in samples.chunks(frame).enumerate() {
        let (start, len) = (i * frame, chunk.len() as f32);
        let voiced = if !check_zcr {
            chunk.iter().map(|&s| s * s).sum::<f32>() / len > power_thresh
        } else {
            let (mut sum_sq, mut zc, mut prev_pos) = (0.0f32, 0u32, chunk[0] >= 0.0);
            for &s in chunk {
                sum_sq += s * s;
                let pos = s >= 0.0;
                zc += u32::from(pos != prev_pos);
                prev_pos = pos;
            }
            sum_sq / len > power_thresh && (zc as f32 / len) <= cfg.max_zcr
        };
        match (voiced, run_start) {
            (true, None) => run_start = Some(start),
            (false, Some(s)) => { raw.push((s, start)); run_start = None; }
            _ => {}
        }
    }
    if let Some(s) = run_start { raw.push((s, samples.len())); }

    let mut out: Vec<(usize, usize)> = Vec::new();
    for (s, e) in raw.into_iter().filter(|(s, e)| e - s >= min_len) {
        let (s, e) = (s.saturating_sub(pad), (e + pad).min(samples.len()));
        match out.last_mut() {
            Some(last) if s <= last.1 => last.1 = last.1.max(e),
            _ => out.push((s, e)),
        }
    }
    out
}
