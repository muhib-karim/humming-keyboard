use std::{slice, str};

use crate::autocorrect::AutocorrectEngine;
use crate::bangla::transliterate;
use crate::cleanup_fast::fast_cleanup_pass;
use crate::command::classify_command;
use crate::dot_scope::{dot_scope_frame, DotScopeMode, DOT_SCOPE_ROWS};
use crate::spoken_numbers::spoken_numbers;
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

unsafe fn read_utf8<'a>(ptr: *const u8, len: usize) -> &'a str {
    if ptr.is_null() || len == 0 { return ""; }
    str::from_utf8(slice::from_raw_parts(ptr, len)).unwrap_or("")
}

unsafe fn write_bytes(bytes: &[u8], out_ptr: *mut u8, out_cap: usize) -> usize {
    if !out_ptr.is_null() && out_cap > 0 {
        let n = bytes.len().min(out_cap);
        slice::from_raw_parts_mut(out_ptr, n).copy_from_slice(&bytes[..n]);
    }
    bytes.len()
}

/// # Safety
/// Caller must pass valid UTF-8 input slice and writable `out_ptr` of capacity `out_cap`.
#[no_mangle]
pub unsafe extern "C" fn humming_bangla_transliterate(
    input_ptr: *const u8, input_len: usize, out_ptr: *mut u8, out_cap: usize,
) -> usize {
    write_bytes(transliterate(read_utf8(input_ptr, input_len)).as_bytes(), out_ptr, out_cap)
}

/// # Safety
/// Caller must pass a valid UTF-8 lexicon buffer (`word\tfreq\n`).
#[no_mangle]
pub unsafe extern "C" fn humming_autocorrect_new(lexicon_ptr: *const u8, lexicon_len: usize) -> *mut HummingAutocorrectHandle {
    Box::into_raw(Box::new(HummingAutocorrectHandle {
        inner: AutocorrectEngine::from_lexicon(read_utf8(lexicon_ptr, lexicon_len)),
    }))
}

/// # Safety
/// `handle` must be null or a pointer returned by `humming_autocorrect_new`.
#[no_mangle]
pub unsafe extern "C" fn humming_autocorrect_free(handle: *mut HummingAutocorrectHandle) {
    if !handle.is_null() { drop(Box::from_raw(handle)); }
}

/// # Safety
/// Caller must pass a valid handle, UTF-8 query buffer, and writable output buffer.
#[no_mangle]
pub unsafe extern "C" fn humming_autocorrect_suggest(
    handle: *const HummingAutocorrectHandle, word_ptr: *const u8, word_len: usize,
    max_dist: u32, limit: usize, out_ptr: *mut u8, out_cap: usize,
) -> usize {
    let Some(h) = handle.as_ref() else { return 0 };
    let suggs = h.inner.suggest(read_utf8(word_ptr, word_len), max_dist, limit);
    let joined: String = suggs.iter().map(|s| s.word.as_str()).collect::<Vec<_>>().join("\t");
    write_bytes(joined.as_bytes(), out_ptr, out_cap)
}

/// # Safety
/// Caller must pass a valid UTF-8 utterance buffer.
#[no_mangle]
pub unsafe extern "C" fn humming_command_classify(utterance_ptr: *const u8, utterance_len: usize) -> i32 {
    classify_command(read_utf8(utterance_ptr, utterance_len)).code()
}

/// # Safety
/// Caller must pass valid `samples_ptr` of length `sample_len` and writable `out_ranges` of length `out_cap`.
#[no_mangle]
pub unsafe extern "C" fn humming_vad_speech_ranges(
    samples_ptr: *const f32, sample_len: usize, sample_rate: u32,
    threshold_db: f32, frame_ms: u32, min_speech_ms: u32, padding_ms: u32,
    out_ranges: *mut HummingVadRange, out_cap: usize,
) -> usize {
    if samples_ptr.is_null() || sample_len == 0 { return 0; }
    let cfg = VadParams { threshold_db, frame_ms, min_speech_ms, padding_ms, max_zcr: 0.65 };
    let ranges = speech_ranges(slice::from_raw_parts(samples_ptr, sample_len), sample_rate, &cfg);
    if !out_ranges.is_null() && out_cap > 0 {
        for (slot, &(start, end)) in slice::from_raw_parts_mut(out_ranges, ranges.len().min(out_cap)).iter_mut().zip(&ranges) {
            *slot = HummingVadRange { start, end };
        }
    }
    ranges.len()
}

/// # Safety
/// Caller must pass valid UTF-8 input slice and writable `out_ptr` of capacity `out_cap`.
#[no_mangle]
pub unsafe extern "C" fn humming_spoken_numbers(
    input_ptr: *const u8, input_len: usize, out_ptr: *mut u8, out_cap: usize,
) -> usize {
    write_bytes(spoken_numbers(read_utf8(input_ptr, input_len), &[]).as_bytes(), out_ptr, out_cap)
}

/// # Safety
/// Caller must pass valid UTF-8 input and comma-separated protected terms slices, and writable `out_ptr`.
#[no_mangle]
pub unsafe extern "C" fn humming_spoken_numbers_protected(
    input_ptr: *const u8, input_len: usize,
    protected_csv_ptr: *const u8, protected_len: usize,
    out_ptr: *mut u8, out_cap: usize,
) -> usize {
    let csv = read_utf8(protected_csv_ptr, protected_len);
    let terms: Vec<&str> = csv.split(',').map(str::trim).filter(|s| !s.is_empty()).collect();
    write_bytes(spoken_numbers(read_utf8(input_ptr, input_len), &terms).as_bytes(), out_ptr, out_cap)
}

/// # Safety
/// Caller must pass valid UTF-8 input slice and writable `out_ptr` of capacity `out_cap`.
/// `flags`: bit 0 = remove_fillers, bit 1 = remove_repeats, bit 2 = spoken_numbers.
#[no_mangle]
pub unsafe extern "C" fn humming_cleanup_fast(
    input_ptr: *const u8, input_len: usize, flags: u32, out_ptr: *mut u8, out_cap: usize,
) -> usize {
    let out = fast_cleanup_pass(
        read_utf8(input_ptr, input_len),
        (flags & 1) != 0,
        (flags & 2) != 0,
        (flags & 4) != 0,
        &[],
    );
    write_bytes(out.as_bytes(), out_ptr, out_cap)
}

/// # Safety
/// Caller must pass either null `levels_ptr` or valid slice of length `levels_len`,
/// and either null `out_alphas` (to query required length) or writable buffer of capacity `out_cap`.
/// Returns required element count (`cols * 7`).
#[no_mangle]
pub unsafe extern "C" fn humming_dot_scope_frame(
    levels_ptr: *const f32, levels_len: usize, cols: usize, tick: u32, mode: u32,
    out_alphas: *mut f32, out_cap: usize,
) -> usize {
    let Some(needed) = cols.checked_mul(DOT_SCOPE_ROWS) else { return 0 };
    if needed == 0 || out_alphas.is_null() || out_cap < needed {
        return needed;
    }
    let levels = if levels_ptr.is_null() || levels_len == 0 {
        &[]
    } else {
        slice::from_raw_parts(levels_ptr, levels_len)
    };
    let out = slice::from_raw_parts_mut(out_alphas, needed);
    dot_scope_frame(levels, cols, tick, DotScopeMode::from_u32(mode), out);
    needed
}
