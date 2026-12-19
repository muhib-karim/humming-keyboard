use wasm_bindgen::prelude::*;

use crate::autocorrect::{AutocorrectEngine, Suggestion};
use crate::bangla::transliterate;
use crate::command::classify_command;
use crate::vad::{speech_ranges, VadParams};

#[wasm_bindgen]
pub fn wasm_bangla_transliterate(latin: &str) -> String { transliterate(latin) }

#[wasm_bindgen]
pub fn wasm_bangla_transliterate_batch(lines: &str) -> String {
    let mut out = String::with_capacity(lines.len() * 3);
    for (i, line) in lines.split('\n').enumerate() {
        if i > 0 { out.push('\n'); }
        out.push_str(&transliterate(line));
    }
    out
}

#[wasm_bindgen]
pub struct WasmAutocorrect {
    inner: AutocorrectEngine,
}

fn join_tab(suggs: Vec<Suggestion>) -> String {
    suggs.into_iter().map(|s| s.word).collect::<Vec<_>>().join("\t")
}

#[wasm_bindgen]
impl WasmAutocorrect {
    #[wasm_bindgen(constructor)]
    pub fn new(lexicon: &str) -> Self { Self { inner: AutocorrectEngine::from_lexicon(lexicon) } }
    pub fn len(&self) -> usize { self.inner.len() }
    pub fn is_empty(&self) -> bool { self.inner.is_empty() }
    pub fn contains_exact(&self, word: &str) -> bool { self.inner.contains_exact(word) }
    pub fn suggest_tab(&self, query: &str, max_dist: u32, limit: usize) -> String {
        join_tab(self.inner.suggest(query, max_dist, limit))
    }
    pub fn complete_prefix_tab(&self, prefix: &str, limit: usize) -> String {
        join_tab(self.inner.complete_prefix(prefix, limit))
    }
}

#[wasm_bindgen]
pub fn wasm_classify_command_json(utterance: &str) -> String {
    serde_json::to_string(&classify_command(utterance)).unwrap_or_else(|_| "\"None\"".to_string())
}

#[wasm_bindgen]
pub fn wasm_classify_command_code(utterance: &str) -> i32 { classify_command(utterance).code() }

/// Returns interleaved `[start0, end0, start1, end1, ...]` speech ranges.
#[wasm_bindgen]
pub fn wasm_vad_speech_ranges(
    samples: &[f32], sample_rate: u32, threshold_db: f32, frame_ms: u32, min_speech_ms: u32, padding_ms: u32,
) -> Vec<u32> {
    let cfg = VadParams { threshold_db, frame_ms, min_speech_ms, padding_ms, max_zcr: 0.65 };
    let ranges = speech_ranges(samples, sample_rate, &cfg);
    let mut out = Vec::with_capacity(ranges.len() * 2);
    for (s, e) in ranges {
        out.push(s as u32);
        out.push(e as u32);
    }
    out
}

#[wasm_bindgen]
pub fn spoken_numbers(text: &str, protected_csv: &str) -> String {
    let terms: Vec<&str> = protected_csv.split(',').map(str::trim).filter(|s| !s.is_empty()).collect();
    crate::spoken_numbers::spoken_numbers(text, &terms)
}

/// `flags`: bit 0 = remove_fillers, bit 1 = remove_repeats, bit 2 = spoken_numbers.
#[wasm_bindgen]
pub fn cleanup_fast(text: &str, flags: u32) -> String {
    crate::cleanup_fast::fast_cleanup_pass(
        text,
        (flags & 1) != 0,
        (flags & 2) != 0,
        (flags & 4) != 0,
        &[],
    )
}

/// Returns `cols * 7` row-major alpha values in `[0.0, 1.0]`.
#[wasm_bindgen]
pub fn dot_scope_frame(levels: &[f32], cols: usize, tick: u32, mode: u32) -> Vec<f32> {
    let Some(needed) = cols.checked_mul(crate::dot_scope::DOT_SCOPE_ROWS) else {
        return Vec::new();
    };
    let mut out = vec![0.0f32; needed];
    crate::dot_scope::dot_scope_frame(
        levels,
        cols,
        tick,
        crate::dot_scope::DotScopeMode::from_u32(mode),
        &mut out,
    );
    out
}
