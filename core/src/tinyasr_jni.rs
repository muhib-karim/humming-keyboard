//! JNI bridge for the Android keyboard (`com.humming.keyboard.TinyAsrNative`).

use crate::tinyasr_engine::TinyAsrEngine;
use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use std::path::Path;
use std::sync::Arc;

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

fn engine_from(ptr: jlong) -> Result<&'static Arc<TinyAsrEngine>, String> {
    if ptr == 0 {
        return Err("the speech engine is not loaded".to_string());
    }
    let its = ptr as usize as *const Arc<TinyAsrEngine>;
    // SAFETY: the pointer comes from `Arc::into_raw` in `native_load` and is only released by `native_free`.
    Ok(unsafe { &*its })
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
    let result = (|| -> Result<jlong, String> {
        let asr = to_string(&mut env, &asr_path)?;
        let vad = to_string(&mut env, &vad_path)?;
        let lid = to_string(&mut env, &lid_path)?;
        let lid = if lid.trim().is_empty() { None } else { Some(Path::new(lid.as_str())) };
        let engine = TinyAsrEngine::load(Path::new(&asr), Path::new(&vad), lid, threads.max(1) as usize)?;
        Ok(Arc::into_raw(Arc::new(engine)) as jlong)
    })();
    match result {
        Ok(ptr) => ptr,
        Err(msg) => {
            fail(&mut env, msg);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeFree(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        // SAFETY: pointer returned by `Arc::into_raw` in `native_load`.
        unsafe { drop(Arc::from_raw(handle as usize as *const TinyAsrEngine)); }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeLanguages(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let result = (|| -> Result<jstring, String> {
        let langs = engine_from(handle)?.languages().join(",");
        env.new_string(langs).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })();
    match result {
        Ok(s) => s,
        Err(msg) => {
            fail(&mut env, msg);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeDetect(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    samples: JFloatArray,
) -> jstring {
    let result = (|| -> Result<jstring, String> {
        let pcm = float_array(&mut env, &samples)?;
        let lang = engine_from(handle)?.detect_language(&pcm).unwrap_or_default();
        env.new_string(lang).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })();
    match result {
        Ok(s) => s,
        Err(msg) => {
            fail(&mut env, msg);
            std::ptr::null_mut()
        }
    }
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
    let result = (|| -> Result<jstring, String> {
        let lang = to_string(&mut env, &lang)?;
        let lang = if lang.trim().is_empty() { None } else { Some(lang) };
        let pcm = float_array(&mut env, &samples)?;
        let phrases_raw = to_string(&mut env, &phrases)?;
        let phrases: Vec<String> = phrases_raw
            .lines()
            .map(str::trim)
            .filter(|p| !p.is_empty())
            .map(str::to_string)
            .collect();
        let res = engine_from(handle)?.transcribe(lang.as_deref(), &pcm, beam.max(1) as usize, &phrases)?;
        env.new_string(res.text).map(|s| s.into_raw()).map_err(|e| e.to_string())
    })();
    match result {
        Ok(s) => s,
        Err(msg) => {
            fail(&mut env, msg);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_humming_keyboard_TinyAsrNative_nativeVersion(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let version = tinyasr::version();
    env.new_string(version.to_string()).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}
