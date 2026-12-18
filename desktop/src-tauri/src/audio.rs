//! Microphone & loopback capture: opens the audio stream only while recording.

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use humming_core::dsp::SincResampler;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

struct Session { stop_tx: mpsc::Sender<()>, join: JoinHandle<()>, buf: Arc<Mutex<CaptureBuffer>>, rate: u32, started: Instant }

#[derive(Default)]
pub struct Recorder { session: Mutex<Option<Session>> }

pub fn input_devices() -> Vec<String> {
    cpal::default_host().input_devices().map(|d| d.filter_map(|x| x.name().ok()).collect()).unwrap_or_default()
}

pub fn loopback_devices() -> Vec<String> {
    #[cfg(target_os = "windows")]
    {
        let mut out = vec!["System Audio (Default Output)".to_string()];
        if let Ok(devs) = cpal::default_host().output_devices() {
            out.extend(devs.filter_map(|d| d.name().ok().map(|n| format!("[System] {n}"))));
        }
        out
    }
    #[cfg(target_os = "macos")]
    {
        input_devices().into_iter().filter(|n| {
            let l = n.to_lowercase();
            ["blackhole", "loopback", "soundflower", "virtual", "monitor", "aggregate"].iter().any(|k| l.contains(k))
        }).collect()
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        input_devices().into_iter().filter(|n| { let l = n.to_lowercase(); l.contains("monitor") || l.contains("loopback") }).collect()
    }
}

pub fn apply_whisper_gain(samples: &[f32]) -> Vec<f32> {
    if samples.is_empty() { return Vec::new(); }
    let rms = (samples.iter().map(|&s| s * s).sum::<f32>() / samples.len() as f32).sqrt();
    if rms < 1e-4 { return samples.to_vec(); }
    let gain = (0.08 / rms).clamp(1.0, 4.5);
    if gain <= 1.05 { return samples.to_vec(); }
    samples.iter().map(|&s| (s * gain).clamp(-0.95, 0.95)).collect()
}

fn synthesize_cue_pcm(is_start: bool, sample_rate: u32) -> Vec<f32> {
    let n = (sample_rate as usize * if is_start { 64 } else { 56 }) / 1000;
    if n == 0 { return Vec::new(); }
    let (f0, f1, mid, mut phase) = if is_start { (660.0f32, 880.0f32, n / 2, 0.0f32) } else { (587.33, 440.0, n / 2, 0.0) };
    (0..n).map(|i| {
        phase += 2.0 * std::f32::consts::PI * if i < mid { f0 } else { f1 } / (sample_rate as f32);
        phase.sin() * 0.5 * (1.0 - (2.0 * std::f32::consts::PI * (i as f32) / (n as f32)).cos()) * 0.055
    }).collect()
}

pub fn play_cue(is_start: bool) {
    let _ = std::thread::Builder::new().name("humming-cue".into()).spawn(move || {
        let Some(dev) = cpal::default_host().default_output_device() else { return };
        let Ok(cfg) = dev.default_output_config() else { return };
        let (rate, channels) = (cfg.sample_rate().0.max(8_000), cfg.channels().max(1) as usize);
        let pcm = synthesize_cue_pcm(is_start, rate);
        if pcm.is_empty() { return; }
        let (pos, stream_cfg) = (Arc::new(AtomicUsize::new(0)), cpal::StreamConfig { channels: cfg.channels(), sample_rate: cfg.sample_rate(), buffer_size: cpal::BufferSize::Default });
        macro_rules! cue_stream {
            ($t:ty, $conv:expr) => {{
                let pos_cb = pos.clone();
                dev.build_output_stream(&stream_cfg, move |data: &mut [$t], _| {
                    let cur = pos_cb.fetch_add(data.len() / channels, Ordering::SeqCst);
                    for (idx, frame) in data.chunks_mut(channels).enumerate() {
                        let v = $conv(pcm.get(cur + idx).copied().unwrap_or(0.0));
                        for ch in frame.iter_mut() { *ch = v; }
                    }
                }, |_| {}, None)
            }};
        }
        let stream = match cfg.sample_format() {
            cpal::SampleFormat::I16 => cue_stream!(i16, |s: f32| (s.clamp(-1.0, 1.0) * (i16::MAX as f32)) as i16),
            cpal::SampleFormat::F32 => cue_stream!(f32, |s: f32| s),
            _ => return,
        };
        if let Ok(s) = stream { if s.play().is_ok() { std::thread::sleep(Duration::from_millis(85)); } }
    });
}

fn sample_cap(max_seconds: u32) -> usize {
    if max_seconds == 0 { usize::MAX } else { crate::stt::SAMPLE_RATE as usize * max_seconds as usize }
}

struct CaptureBuffer { down: SincResampler, samples: Vec<f32>, cap: usize }
impl CaptureBuffer {
    fn new(rate: u32, cap: usize) -> Self { Self { down: SincResampler::new(rate, crate::stt::SAMPLE_RATE), samples: Vec::with_capacity(cap.min(16_000 * 30)), cap } }
    fn push(&mut self, input: &[f32]) { self.down.push(input, &mut self.samples, self.cap); }
    fn finish(&mut self) -> Vec<f32> { self.down.finish(&mut self.samples, self.cap); std::mem::take(&mut self.samples) }
}

fn to_mono<T: Copy>(data: &[T], channels: usize, conv: impl Fn(T) -> f32, mono: &mut Vec<f32>) {
    mono.clear();
    mono.extend(data.chunks(channels.max(1)).map(|frame| {
        frame.iter().map(|&s| { let v = conv(s); if v.is_finite() { v.clamp(-1.0, 1.0) } else { 0.0 } }).sum::<f32>() / frame.len() as f32
    }));
}

fn select_input<T>(name: &str, loopback: bool, find_named: impl FnOnce(&str) -> Option<T>, default: impl FnOnce() -> Option<T>) -> Option<T> {
    let named = (!name.is_empty()).then(|| find_named(name)).flatten();
    if loopback { named } else { named.or_else(default) }
}

impl Recorder {
    pub fn is_recording(&self) -> bool { self.session.lock().map(|s| s.is_some()).unwrap_or(false) }
    pub fn start(&self, device_name: &str, max_seconds: u32, level: impl Fn(f32) + Send + 'static) -> Result<(), String> {
        self.start_internal(device_name, false, max_seconds, level)
    }
    pub fn start_meeting_loopback(&self, requested: Option<&str>) -> Result<bool, String> {
        let Some(name) = requested.map(str::trim).filter(|d| !d.is_empty() && !d.eq_ignore_ascii_case("off")) else { return Ok(false); };
        self.start_loopback(name, 0, |_| {}).map_err(|e| format!("Could not open system audio device \"{name}\": {e}"))?;
        Ok(true)
    }
    pub fn start_loopback(&self, device_name: &str, max_seconds: u32, level: impl Fn(f32) + Send + 'static) -> Result<(), String> {
        self.start_internal(device_name, true, max_seconds, level)
    }

    fn start_internal(&self, device_name: &str, loopback: bool, max_seconds: u32, level: impl Fn(f32) + Send + 'static) -> Result<(), String> {
        let mut guard = self.session.lock().map_err(|_| "recorder lock poisoned".to_string())?;
        if guard.is_some() { return Ok(()); }
        let ((stop_tx, stop_rx), (ready_tx, ready_rx), device_name) = (mpsc::channel(), mpsc::channel(), device_name.to_string());
        let join = std::thread::Builder::new().name("humming-mic".into()).spawn(move || {
            let (host, clean) = (cpal::default_host(), device_name.trim());
            let (device, config) = if cfg!(target_os = "windows") && loopback {
                let clean = clean.strip_prefix("[System] ").unwrap_or(clean);
                let dev = if clean.is_empty() || clean == "System Audio (Default Output)" { host.default_output_device() }
                    else { host.output_devices().ok().and_then(|mut it| it.find(|d| d.name().is_ok_and(|n| n == clean))) };
                let Some(device) = dev else { let _ = ready_tx.send(Err("no system audio output device found".into())); return; };
                let Ok(config) = device.default_output_config().map_err(|e| { let _ = ready_tx.send(Err(format!("the system audio device cannot be opened: {e}"))); }) else { return; };
                (device, config)
            } else {
                let Some(device) = select_input(clean, loopback, |name| host.input_devices().ok()?.find(|d| d.name().is_ok_and(|n| n == name)), || host.default_input_device()) else {
                    let msg = if loopback { "the selected system audio input is unavailable; select a monitor or turn system audio off" } else { "no microphone found" };
                    let _ = ready_tx.send(Err(msg.into())); return;
                };
                let Ok(config) = device.default_input_config().map_err(|e| {
                    let _ = ready_tx.send(Err(format!("the {} cannot be opened: {e}", if loopback { "system audio input" } else { "microphone" })));
                }) else { return; };
                (device, config)
            };
            let (rate, channels, fmt) = (config.sample_rate().0, config.channels() as usize, config.sample_format());
            let (buf, stream_cfg): (_, cpal::StreamConfig) = (Arc::new(Mutex::new(CaptureBuffer::new(rate, sample_cap(max_seconds)))), config.into());
            macro_rules! build {
                ($t:ty, $conv:expr) => {{
                    let (b, mut mono, mut last, mut acc, mut n) = (buf.clone(), Vec::new(), Instant::now(), 0.0f32, 0usize);
                    device.build_input_stream(&stream_cfg, move |data: &[$t], _| {
                        to_mono(data, channels, $conv, &mut mono);
                        acc += mono.iter().map(|s| s * s).sum::<f32>(); n += mono.len();
                        if let Ok(mut v) = b.lock() { v.push(&mono); }
                        if last.elapsed() >= Duration::from_millis(50) && n > 0 { level((acc / n as f32).sqrt()); acc = 0.0; n = 0; last = Instant::now(); }
                    }, |e| eprintln!("humming: microphone stream error: {e}"), None)
                }};
            }
            let stream = match fmt {
                cpal::SampleFormat::F32 => build!(f32, |s: f32| s),
                cpal::SampleFormat::I16 => build!(i16, |s: i16| s as f32 / 32768.0),
                cpal::SampleFormat::U16 => build!(u16, |s: u16| (s as f32 - 32768.0) / 32768.0),
                cpal::SampleFormat::I32 => build!(i32, |s: i32| s as f32 / 2_147_483_648.0),
                other => { let _ = ready_tx.send(Err(format!("unsupported microphone sample format {other:?}"))); return; }
            };
            let Ok(stream) = stream.map_err(|e| { let _ = ready_tx.send(Err(format!("the microphone cannot be opened: {e}"))); }) else { return; };
            if let Err(e) = stream.play() { let _ = ready_tx.send(Err(format!("the microphone cannot start: {e}"))); return; }
            let _ = ready_tx.send(Ok(buf));
            let _ = stop_rx.recv();
            drop(stream);
        }).map_err(|e| e.to_string())?;

        let buf = match ready_rx.recv_timeout(Duration::from_secs(5)) {
            Ok(Ok(r)) => r,
            Ok(Err(e)) => { let _ = join.join(); return Err(e); }
            Err(_) => { let _ = stop_tx.send(()); return Err("the microphone did not start within 5 s".into()); }
        };
        *guard = Some(Session { stop_tx, join, buf, rate: crate::stt::SAMPLE_RATE, started: Instant::now() });
        Ok(())
    }

    pub fn stop(&self) -> Option<(Vec<f32>, u32, u64)> {
        let s = self.session.lock().ok()?.take()?;
        let _ = s.stop_tx.send(());
        let _ = s.join.join();
        let samples = s.buf.lock().ok()?.finish();
        Some((samples, s.rate, s.started.elapsed().as_millis() as u64))
    }

    pub fn drain(&self) -> Option<(Vec<f32>, u32, u64)> {
        let g = self.session.lock().ok()?;
        let s = g.as_ref()?;
        let samples = std::mem::take(&mut s.buf.lock().ok()?.samples);
        Some((samples, s.rate, s.started.elapsed().as_millis() as u64))
    }

    pub fn snapshot_tail(&self, max_samples: usize) -> Option<(Vec<f32>, u32, u64)> {
        let g = self.session.lock().ok()?;
        let s = g.as_ref()?;
        let buf = s.buf.lock().ok()?;
        Some((buf.samples[buf.samples.len().saturating_sub(max_samples)..].to_vec(), s.rate, s.started.elapsed().as_millis() as u64))
    }
}

#[cfg(test)]
mod tests {
    use super::{apply_whisper_gain, sample_cap, select_input, synthesize_cue_pcm, to_mono, CaptureBuffer};

    #[test] fn cue_synthesis_handles_start_and_stop() {
        let (start, stop) = (synthesize_cue_pcm(true, 16_000), synthesize_cue_pcm(false, 16_000));
        assert!(start.len() > 500 && stop.len() > 500 && start.iter().chain(&stop).all(|s| s.is_finite() && s.abs() <= 0.1));
    }
    #[test] fn no_cap_by_default_and_seconds_to_samples_otherwise() {
        assert_eq!((sample_cap(0), sample_cap(60)), (usize::MAX, crate::stt::SAMPLE_RATE as usize * 60));
    }
    #[test] fn streaming_resampler_matches_rate_and_has_no_cap() {
        let (mut d, block) = (CaptureBuffer::new(48_000, usize::MAX), vec![0.25f32; 480]);
        for _ in 0..6_000 { d.push(&block); }
        let out = d.finish();
        assert!((out.len() as i64 - 960_000).abs() <= 1 && (out[1234] - 0.25).abs() < 1e-6);
        let mut d = CaptureBuffer::new(44_100, usize::MAX);
        d.push(&vec![0.0f32; 44_100]);
        assert!((d.finish().len() as i64 - 16_000).abs() <= 1);
    }
    #[test] fn meeting_mic_only_never_starts_system_capture() {
        let recorder = super::Recorder::default();
        for requested in [None, Some(""), Some("  "), Some("off"), Some(" Off ")] {
            assert_eq!(recorder.start_meeting_loopback(requested), Ok(false));
            assert!(!recorder.is_recording());
        }
    }
    #[test] fn missing_loopback_never_opens_the_default_microphone() {
        for name in ["", "disconnected monitor"] {
            assert_eq!(select_input::<u8>(name, true, |_| None, || panic!("opened a microphone")), None);
            assert_eq!(select_input(name, false, |_| None, || Some(1)), Some(1));
        }
        assert_eq!((select_input("monitor", true, |_| Some(2), || Some(1)), select_input("mic", false, |_| Some(3), || Some(1))), (Some(2), Some(3)));
    }
    #[test] fn downmix_reuses_output_and_does_not_poison_meter_with_bad_samples() {
        let mut mono = vec![42.0];
        to_mono(&[0.5, 0.25, f32::NAN, 0.5, 0.25], 2, |s| s, &mut mono);
        assert_eq!(mono, [0.375, 0.25, 0.25]);
        to_mono(&[i16::MIN, 0], 1, |s| s as f32 / 32768.0, &mut mono);
        assert_eq!(mono, [-1.0, 0.0]);
    }
    #[test] fn mic_capture_flushes_tail_and_respects_the_recording_limit() {
        let mut capture = CaptureBuffer::new(48_000, 159);
        capture.push(&[0.5; 480]);
        assert!(capture.samples.len() < 159);
        let samples = capture.finish();
        assert_eq!(samples.len(), 159);
        assert!(samples.iter().all(|s| (*s - 0.5).abs() < 1e-6) && capture.finish().is_empty());
    }
    #[test] fn whisper_gain_boosts_faint_speech_and_keeps_silence_or_normal_speech() {
        assert_eq!(apply_whisper_gain(&[0.0; 100]), vec![0.0; 100]);
        let boosted = apply_whisper_gain(&[0.01f32, -0.01, 0.01, -0.01]);
        assert!((boosted[0] - 0.045).abs() < 1e-4 && boosted.iter().all(|s| s.abs() <= 0.95));
        let normal = vec![0.3f32, -0.3, 0.3, -0.3];
        assert_eq!(apply_whisper_gain(&normal), normal);
    }
}
