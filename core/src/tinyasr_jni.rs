//! JNI bridge for the Android keyboard (`com.humming.keyboard.TinyAsrNative`).

use crate::tinyasr_engine::TinyAsrEngine;
use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use std::path::Path;

fn to_string(env: &mut JNIEnv, value: &JString) -> Result<String, String> {
    env.get_string(value).map(|s| s.into()).map_err(|e| e.to_string())
}

fn float_array(env: &mut JNIEnv, samples: &JFloatArray) -> Result<Vec<f32>, String> {
    let len = env.get_array_length(samples).map_err(|e| e.to_string())? as usize;
    let mut pcm = vec![0.0f32; len];
    if len > 0 {
        env.get_float_array_region(samples, 0, &mut pcm).map_err(|e| e.to_string())?;
    }
    Ok(pcm)
}

fn fail(env: &mut JNIEnv, message: String) {
    let _ = env.throw_new("java/lang/IllegalStateException", message);
}

/// Runs one JNI body, turning an error or a Rust panic into a Java exception instead of aborting the IME process.
fn guarded<T>(
    env: &mut JNIEnv,
    fallback: T,
    body: impl FnOnce(&mut JNIEnv) -> Result<T, String>,
) -> T {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| body(env))) {
        Ok(Ok(value)) => value,
        Ok(Err(msg)) => {
            fail(env, msg);
            fallback
        }
        Err(panic) => {
            let detail = if let Some(s) = panic.downcast_ref::<&str>() {
                (*s).to_string()
            } else if let Some(s) = panic.downcast_ref::<String>() {
                s.clone()
            } else {
                "unknown panic".to_string()
            };
            fail(env, format!("the TinyASR engine hit an internal error: {detail}"));
            fallback
        }
    }
}

fn engine_from(ptr: jlong) -> Result<&'static TinyAsrEngine, String> {
    if ptr == 0 {
        return Err("the speech engine is not loaded".to_string());
    }
    // SAFETY: `nativeLoad` returns `Box::into_raw(Box::new(engine))`; the box lives until `nativeFree`.
    Ok(unsafe { &*(ptr as usize as *const TinyAsrEngine) })
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeLoad(
    mut env: JNIEnv,
    _class: JClass,
    asr_path: JString,
    vad_path: JString,
    lid_path: JString,
    threads: jint,
) -> jlong {
    guarded(&mut env, 0, |env| {
        let asr = to_string(env, &asr_path)?;
        let vad = to_string(env, &vad_path)?;
        let lid = to_string(env, &lid_path)?;
        let lid = if lid.trim().is_empty() { None } else { Some(Path::new(lid.as_str())) };
        let engine = TinyAsrEngine::load(Path::new(&asr), Path::new(&vad), lid, threads.max(1) as usize)?;
        Ok(Box::into_raw(Box::new(engine)) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            // SAFETY: pointer returned by `Box::into_raw` in `nativeLoad`.
            unsafe { drop(Box::from_raw(handle as usize as *mut TinyAsrEngine)); }
        }));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeLanguages(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    guarded(&mut env, std::ptr::null_mut(), |env| {
        let langs = engine_from(handle)?.languages().join(",");
        env.new_string(langs).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeDetect(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    samples: JFloatArray,
) -> jstring {
    guarded(&mut env, std::ptr::null_mut(), |env| {
        let pcm = float_array(env, &samples)?;
        let lang = engine_from(handle)?.detect_language(&pcm).unwrap_or_default();
        env.new_string(lang).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeTranscribe(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang: JString,
    samples: JFloatArray,
    beam: jint,
    phrases: JString,
) -> jstring {
    guarded(&mut env, std::ptr::null_mut(), |env| {
        let lang = to_string(env, &lang)?;
        let lang = if lang.trim().is_empty() { None } else { Some(lang) };
        let pcm = float_array(env, &samples)?;
        let phrases_raw = to_string(env, &phrases)?;
        let phrases: Vec<String> = phrases_raw
            .lines()
            .map(str::trim)
            .filter(|p| !p.is_empty())
            .map(str::to_string)
            .collect();
        let res = engine_from(handle)?.transcribe(lang.as_deref(), &pcm, beam.max(1) as usize, &phrases)?;
        env.new_string(res.text).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    guarded(&mut env, std::ptr::null_mut(), |env| {
        env.new_string(tinyasr::version().to_string()).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })
}
