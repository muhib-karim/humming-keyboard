//! C ABI over [`crate::tinyasr_engine`] for the Apple clients. See `core/include/humming_tinyasr.h`.
//!
//! Strings returned by these functions are heap-allocated and must be released with
//! `humming_tinyasr_string_free`. Every function tolerates null pointers and never panics across the boundary.

use crate::tinyasr_engine::{TinyAsrEngine, SAMPLE_RATE};
use std::ffi::{c_char, CStr, CString};
use std::path::Path;

fn write_err(msg: &str, err: *mut c_char, err_len: usize) {
    if err.is_null() || err_len == 0 {
        return;
    }
    let bytes = msg.as_bytes();
    let n = bytes.len().min(err_len - 1);
    unsafe {
        std::ptr::copy_nonoverlapping(bytes.as_ptr(), err as *mut u8, n);
        *err.add(n) = 0;
    }
}

unsafe fn c_str<'a>(p: *const c_char) -> Option<&'a str> {
    if p.is_null() {
        return None;
    }
    CStr::from_ptr(p).to_str().ok()
}

unsafe fn to_c_string(value: String) -> *mut c_char {
    CString::new(value.replace('\0', " ")).map(CString::into_raw).unwrap_or(std::ptr::null_mut())
}

/// Loads a pack. `lid` may be null. Returns null (and fills `err`) on failure.
#[no_mangle]
pub extern "C" fn humming_tinyasr_load(
    asr: *const c_char,
    vad: *const c_char,
    lid: *const c_char,
    threads: u32,
    err: *mut c_char,
    err_len: usize,
) -> *mut TinyAsrEngine {
    let result = (|| -> Result<TinyAsrEngine, String> {
        let asr = unsafe { c_str(asr) }.ok_or_else(|| "missing model path".to_string())?;
        let vad = unsafe { c_str(vad) }.ok_or_else(|| "missing VAD path".to_string())?;
        let lid = unsafe { c_str(lid) }.filter(|s| !s.trim().is_empty());
        TinyAsrEngine::load(Path::new(asr), Path::new(vad), lid.map(Path::new), threads.max(1) as usize)
    })();
    match result {
        Ok(engine) => Box::into_raw(Box::new(engine)),
        Err(msg) => {
            write_err(&msg, err, err_len);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "C" fn humming_tinyasr_free(engine: *mut TinyAsrEngine) {
    if !engine.is_null() {
        // SAFETY: pointer returned by `humming_tinyasr_load`.
        unsafe { drop(Box::from_raw(engine)); }
    }
}

/// Comma-separated language codes of the loaded pack. Free with `humming_tinyasr_string_free`.
#[no_mangle]
pub extern "C" fn humming_tinyasr_languages(engine: *const TinyAsrEngine) -> *mut c_char {
    if engine.is_null() {
        return std::ptr::null_mut();
    }
    let e = unsafe { &*engine };
    unsafe { to_c_string(e.languages().join(",")) }
}

/// Language detected by `tinylid` in 16 kHz mono audio (empty when no detector or no speech). Free the result.
#[no_mangle]
pub extern "C" fn humming_tinyasr_detect(engine: *const TinyAsrEngine, samples: *const f32, n: usize) -> *mut c_char {
    if engine.is_null() || samples.is_null() || n == 0 {
        return std::ptr::null_mut();
    }
    let e = unsafe { &*engine };
    let pcm = unsafe { std::slice::from_raw_parts(samples, n) };
    unsafe { to_c_string(e.detect_language(pcm).unwrap_or_default()) }
}

/// Transcribe finished 16 kHz mono audio. `lang` may be null (single-language pack or tinylid detection);
/// `phrases` is an optional newline-separated list of custom words. Returns the text (free it) or null on failure.
#[no_mangle]
pub extern "C" fn humming_tinyasr_transcribe(
    engine: *const TinyAsrEngine,
    samples: *const f32,
    n: usize,
    lang: *const c_char,
    beam: u32,
    phrases: *const c_char,
) -> *mut c_char {
    if engine.is_null() || samples.is_null() || n == 0 {
        return std::ptr::null_mut();
    }
    let e = unsafe { &*engine };
    let pcm = unsafe { std::slice::from_raw_parts(samples, n) };
    let lang = unsafe { c_str(lang) }.filter(|s| !s.trim().is_empty());
    let phrases: Vec<String> = unsafe { c_str(phrases) }
        .unwrap_or("")
        .lines()
        .map(str::trim)
        .filter(|p| !p.is_empty())
        .map(str::to_string)
        .collect();
    match e.transcribe(lang, pcm, beam.max(1) as usize, &phrases) {
        Ok(res) => unsafe { to_c_string(res.text) },
        Err(_) => std::ptr::null_mut(),
    }
}

/// Releases a string returned by the functions above.
#[no_mangle]
pub extern "C" fn humming_tinyasr_string_free(value: *mut c_char) {
    if !value.is_null() {
        // SAFETY: pointer produced by `CString::into_raw` in this module.
        unsafe { drop(CString::from_raw(value)); }
    }
}

#[no_mangle]
pub extern "C" fn humming_tinyasr_version() -> u32 {
    tinyasr::version()
}

#[no_mangle]
pub extern "C" fn humming_tinyasr_sample_rate() -> u32 {
    SAMPLE_RATE
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn null_inputs_are_safe() {
        assert!(humming_tinyasr_languages(std::ptr::null()).is_null());
        assert!(humming_tinyasr_detect(std::ptr::null(), std::ptr::null(), 0).is_null());
        humming_tinyasr_free(std::ptr::null_mut());
        humming_tinyasr_string_free(std::ptr::null_mut());
        assert!(humming_tinyasr_load(std::ptr::null(), std::ptr::null(), std::ptr::null(), 1, std::ptr::null_mut(), 0).is_null());
    }

    #[test]
    fn errors_are_reported_into_the_buffer() {
        let mut buf = [0i8; 128];
        let e = humming_tinyasr_load(std::ptr::null(), std::ptr::null(), std::ptr::null(), 1, buf.as_mut_ptr(), buf.len());
        assert!(e.is_null());
        let msg = unsafe { CStr::from_ptr(buf.as_ptr()) }.to_str().unwrap();
        assert!(msg.contains("model path"));
    }
}
