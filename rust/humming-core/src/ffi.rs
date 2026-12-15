use std::slice;
use std::str;

use crate::autocorrect::AutocorrectEngine;
use crate::bangla::transliterate;
use crate::command::classify_command;
use crate::vad::{speech_ranges, VadParams};

#[repr(C)]
pub struct HummingAutocorrectHandle {
    inner: AutocorrectEngine,
}

#[repr(C)]
#[derive(Clone, Copy, Debug, Default)]
pub struct HummingVadRange {
    pub start: usize,
    pub end: usize,
}

/// # Safety
/// Caller must pass valid UTF-8 input slice and writable `out_ptr` of capacity `out_cap`.
#[no_mangle]
pub unsafe extern "C" fn humming_bangla_transliterate(
    input_ptr: *const u8,
    input_len: usize,
    out_ptr: *mut u8,
    out_cap: usize,
) -> usize {
    let input = read_utf8(input_ptr, input_len);
    let result = transliterate(input);
    let bytes = result.as_bytes();
    if !out_ptr.is_null() && out_cap > 0 {
        let n = bytes.len().min(out_cap);
        slice::from_raw_parts_mut(out_ptr, n).copy_from_slice(&bytes[..n]);
    }
    bytes.len()
}

/// # Safety
/// Caller must pass a valid UTF-8 lexicon buffer (`word\tfreq\n`).
#[no_mangle]
pub unsafe extern "C" fn humming_autocorrect_new(
    lexicon_ptr: *const u8,
    lexicon_len: usize,
) -> *mut HummingAutocorrectHandle {
    let lex = read_utf8(lexicon_ptr, lexicon_len);
    Box::into_raw(Box::new(HummingAutocorrectHandle {
        inner: AutocorrectEngine::from_lexicon(lex),
    }))
}

/// # Safety
/// `handle` must be null or a pointer returned by `humming_autocorrect_new`.
#[no_mangle]
pub unsafe extern "C" fn humming_autocorrect_free(handle: *mut HummingAutocorrectHandle) {
    if !handle.is_null() {
        drop(Box::from_raw(handle));
    }
}

/// # Safety
/// Caller must pass a valid handle, UTF-8 query buffer, and writable output buffer.
#[no_mangle]
pub unsafe extern "C" fn humming_autocorrect_suggest(
    handle: *const HummingAutocorrectHandle,
    word_ptr: *const u8,
    word_len: usize,
    max_dist: u32,
    limit: usize,
    out_ptr: *mut u8,
    out_cap: usize,
) -> usize {
    let Some(h) = handle.as_ref() else {
        return 0;
    };
    let word = read_utf8(word_ptr, word_len);
    let suggs = h.inner.suggest(word, max_dist, limit);
    let joined: String = suggs
        .iter()
        .map(|s| s.word.as_str())
        .collect::<Vec<_>>()
        .join("\t");
    let bytes = joined.as_bytes();
    if !out_ptr.is_null() && out_cap > 0 {
        let n = bytes.len().min(out_cap);
        slice::from_raw_parts_mut(out_ptr, n).copy_from_slice(&bytes[..n]);
    }
    bytes.len()
}

/// # Safety
/// Caller must pass a valid UTF-8 utterance buffer.
#[no_mangle]
pub unsafe extern "C" fn humming_command_classify(
    utterance_ptr: *const u8,
    utterance_len: usize,
) -> i32 {
    let utt = read_utf8(utterance_ptr, utterance_len);
    classify_command(utt).code()
}

/// # Safety
/// Caller must pass valid `samples_ptr` of length `sample_len` and writable `out_ranges` of length `out_cap`.
#[no_mangle]
pub unsafe extern "C" fn humming_vad_speech_ranges(
    samples_ptr: *const f32,
    sample_len: usize,
    sample_rate: u32,
    threshold_db: f32,
    frame_ms: u32,
    min_speech_ms: u32,
    padding_ms: u32,
    out_ranges: *mut HummingVadRange,
    out_cap: usize,
) -> usize {
    if samples_ptr.is_null() || sample_len == 0 {
        return 0;
    }
    let samples = slice::from_raw_parts(samples_ptr, sample_len);
    let cfg = VadParams {
        threshold_db,
        frame_ms,
        min_speech_ms,
        padding_ms,
        max_zcr: 0.65,
    };
    let ranges = speech_ranges(samples, sample_rate, &cfg);
    if !out_ranges.is_null() && out_cap > 0 {
        let dst = slice::from_raw_parts_mut(out_ranges, ranges.len().min(out_cap));
        for (slot, &(start, end)) in dst.iter_mut().zip(ranges.iter()) {
            *slot = HummingVadRange { start, end };
        }
    }
    ranges.len()
}

unsafe fn read_utf8<'a>(ptr: *const u8, len: usize) -> &'a str {
    if ptr.is_null() || len == 0 {
        return "";
    }
    let bytes = slice::from_raw_parts(ptr, len);
    str::from_utf8(bytes).unwrap_or("")
}
