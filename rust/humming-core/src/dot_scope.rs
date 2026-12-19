//! Unified 7-row scrolling Atelier Dot-Matrix waveform math shared across Android, iOS, and Desktop.

pub const DOT_SCOPE_ROWS: usize = 7;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u32)]
pub enum DotScopeMode {
    Idle = 0,
    Preparing = 1,
    Recording = 2,
    Processing = 3,
}

impl DotScopeMode {
    #[inline]
    pub fn from_u32(v: u32) -> Self {
        match v {
            1 => Self::Preparing,
            2 => Self::Recording,
            3 => Self::Processing,
            _ => Self::Idle,
        }
    }
}

/// Stateful 7-row dot-matrix waveform ring matching the Atelier voice strip visuals.
pub struct DotScopeState {
    levels: Vec<f32>,
    tick: u32,
    phase: f32,
}

impl DotScopeState {
    pub fn new(cols: usize) -> Self {
        Self {
            levels: vec![0.0; cols],
            tick: 0,
            phase: 0.0,
        }
    }

    pub fn cols(&self) -> usize {
        self.levels.len()
    }

    pub fn tick(&self) -> u32 {
        self.tick
    }

    pub fn phase(&self) -> f32 {
        self.phase
    }

    pub fn levels(&self) -> &[f32] {
        &self.levels
    }

    pub fn clear(&mut self) {
        self.levels.fill(0.0);
        self.tick = 0;
        self.phase = 0.0;
    }

    /// Advances the scope by one frame and returns `cols * DOT_SCOPE_ROWS` row-major alphas in `[0.0, 1.0]`.
    pub fn step(&mut self, rms: f32, dt: f32, mode: DotScopeMode) -> Vec<f32> {
        let safe_dt = if dt.is_finite() { dt.clamp(0.0, 0.25) } else { 0.0 };
        self.tick = self.tick.wrapping_add(1);
        self.phase = (self.phase + safe_dt * 3.0) % 1024.0;

        let cols = self.levels.len();
        if cols == 0 {
            return Vec::new();
        }
        match mode {
            DotScopeMode::Recording => {
                let safe_rms = if rms.is_finite() { rms.max(0.0) } else { 0.0 };
                let amp = (safe_rms.sqrt() * 3.2).clamp(0.0, 1.0);
                self.levels.copy_within(1.., 0);
                self.levels[cols - 1] = amp;
            }
            DotScopeMode::Idle => {
                self.levels.fill(0.0);
            }
            DotScopeMode::Preparing | DotScopeMode::Processing => {}
        }

        let mut out = vec![0.0f32; cols.saturating_mul(DOT_SCOPE_ROWS)];
        dot_scope_frame(&self.levels, cols, self.tick, mode, &mut out);
        out
    }
}

/// Pure, allocation-free frame renderer writing `cols * DOT_SCOPE_ROWS` row-major alphas in `[0.0, 1.0]`.
pub fn dot_scope_frame(
    levels: &[f32],
    cols: usize,
    tick: u32,
    mode: DotScopeMode,
    out: &mut [f32],
) {
    let Some(needed) = cols.checked_mul(DOT_SCOPE_ROWS) else {
        return;
    };
    if cols == 0 || out.len() < needed {
        return;
    }

    match mode {
        DotScopeMode::Idle => {
            out[..needed].fill(0.0);
        }
        DotScopeMode::Preparing => {
            for col in 0..cols {
                let breath = 0.5 + 0.5 * (tick as f32 * 0.12 + col as f32 * 0.18).sin();
                for row in 0..DOT_SCOPE_ROWS {
                    let y = (row as f32 - 3.0).abs();
                    let alpha = if y == 0.0 {
                        (26.0 + 110.0 * (0.35 + 0.65 * breath)) / 255.0
                    } else if y == 1.0 {
                        (14.0 + 36.0 * breath) / 255.0
                    } else {
                        12.0 / 255.0
                    };
                    out[row * cols + col] = alpha.clamp(0.0, 1.0);
                }
            }
        }
        DotScopeMode::Recording => {
            let offset = cols.saturating_sub(levels.len());
            for col in 0..cols {
                let raw = if col >= offset {
                    levels[col - offset]
                } else {
                    0.0
                };
                let level = if raw.is_finite() {
                    raw.clamp(0.0, 1.0)
                } else {
                    0.0
                };
                let ripple = 0.72 + 0.28 * ((col as f32 + tick as f32) * 0.55).sin();
                let span = level * 3.1 * ripple;
                for row in 0..DOT_SCOPE_ROWS {
                    let y = (row as f32 - 3.0).abs();
                    let lit = if y == 0.0 {
                        0.35 + 0.65 * (level * ripple).clamp(0.0, 1.0)
                    } else {
                        ((span - y + 0.85) / 1.85).clamp(0.0, 1.0)
                    };
                    out[row * cols + col] = ((20.0 + 235.0 * lit) / 255.0).clamp(0.0, 1.0);
                }
            }
        }
        DotScopeMode::Processing => {
            let period = (cols as f32).max(1.0);
            let sweep = (tick as f32 * 0.65) % period;
            let width = (period * 0.18).max(2.0);
            let denom = 2.0 * width * width;
            for col in 0..cols {
                let mut dist = (col as f32 - sweep).abs();
                dist = dist.min(period - dist);
                let glow = (-(dist * dist) / denom).exp();
                for row in 0..DOT_SCOPE_ROWS {
                    let y = (row as f32 - 3.0).abs();
                    let row_falloff = (1.0 - y * 0.35).max(0.0);
                    let base = if y == 0.0 { 36.0 / 255.0 } else { 14.0 / 255.0 };
                    let peak = (210.0 / 255.0) * glow * row_falloff;
                    out[row * cols + col] = (base + peak).clamp(0.0, 1.0);
                }
            }
        }
    }
}
