//! Speech models (sherpa-onnx exports), pinned by size and SHA-256, with 4-stream direct downloads and streaming archive fallback.

use once_cell::sync::OnceCell;
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Mutex;
use std::time::Duration;

#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Kind { NemoCtc, NemoTransducer, MoonshineV2, TinyAsr }

#[derive(Debug, Clone, Copy)]
pub struct ModelFile {
    pub name: &'static str,
    pub url: &'static str,
    pub bytes: u64,
    pub sha256: &'static str,
}

#[derive(Debug, Clone, Serialize)]
pub struct VoiceModel {
    pub id: &'static str, pub label: &'static str, pub blurb: &'static str, pub url: &'static str,
    pub download_bytes: u64, pub sha256: &'static str, pub dir_name: &'static str,
    pub files: &'static [&'static str], pub disk_bytes: u64, pub ram_mb: u32, pub kind: Kind, pub wer_pct: Option<f32>,
    pub langs: &'static [&'static str], pub language_label: &'static str,
    #[serde(skip)] pub direct_files: &'static [ModelFile],
}

impl VoiceModel {
    pub fn transfer_bytes(&self) -> u64 {
        if self.direct_files.is_empty() { self.download_bytes } else { self.direct_files.iter().map(|f| f.bytes).sum() }
    }
}

const REL: &str = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/";
#[cfg(test)]
const HF: &str = "https://huggingface.co/csukuangfj/";
#[cfg(test)]
const BEST_HF: &str = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/1ab9323565ddb038682214b292f588070a538ce2/";
#[cfg(test)]
const MULTI_HF: &str = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/402e1190ce85b9793118ee223db21fb0d12f52db/";

const BEST_DIRECT: &[ModelFile] = &[
    ModelFile {
        name: "encoder.int8.onnx",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/1ab9323565ddb038682214b292f588070a538ce2/encoder.int8.onnx",
        bytes: 652_184_296,
        sha256: "a32b12d17bbbc309d0686fbbcc2987b5e9b8333a7da83fa6b089f0a2acd651ab",
    },
    ModelFile {
        name: "decoder.int8.onnx",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/1ab9323565ddb038682214b292f588070a538ce2/decoder.int8.onnx",
        bytes: 7_257_753,
        sha256: "b6bb64963457237b900e496ee9994b59294526439fbcc1fecf705b31a15c6b4e",
    },
    ModelFile {
        name: "joiner.int8.onnx",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/1ab9323565ddb038682214b292f588070a538ce2/joiner.int8.onnx",
        bytes: 1_739_080,
        sha256: "7946164367946e7f9f29a122407c3252b680dbae9a51343eb2488d057c3c43d2",
    },
    ModelFile {
        name: "tokens.txt",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/1ab9323565ddb038682214b292f588070a538ce2/tokens.txt",
        bytes: 9_384,
        sha256: "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d",
    },
];

const MULTI_DIRECT: &[ModelFile] = &[
    ModelFile {
        name: "encoder.int8.onnx",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/402e1190ce85b9793118ee223db21fb0d12f52db/encoder.int8.onnx",
        bytes: 652_282_345,
        sha256: "b43072e1b721f18a3df03fcfeb763ff7c4debdf29843598a3aba2f703e2780a3",
    },
    ModelFile {
        name: "decoder.int8.onnx",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/402e1190ce85b9793118ee223db21fb0d12f52db/decoder.int8.onnx",
        bytes: 11_845_274,
        sha256: "1fab98fe6c12aded87d2da66272cc9e148d0a0044ce3850a12fe56302ec4a922",
    },
    ModelFile {
        name: "joiner.int8.onnx",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/402e1190ce85b9793118ee223db21fb0d12f52db/joiner.int8.onnx",
        bytes: 6_355_277,
        sha256: "8a71aaccfdba3d451775507a889afd2257d2e754463fd81095a8c8f290f924c2",
    },
    ModelFile {
        name: "tokens.txt",
        url: "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8/resolve/402e1190ce85b9793118ee223db21fb0d12f52db/tokens.txt",
        bytes: 93_939,
        sha256: "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d",
    },
];

const fn vm(
    id: &'static str, label: &'static str, blurb: &'static str, url: &'static str,
    download_bytes: u64, sha256: &'static str, dir_name: &'static str,
    files: &'static [&'static str], disk_bytes: u64, ram_mb: u32, kind: Kind, wer: f32,
    direct_files: &'static [ModelFile], langs: &'static [&'static str], language_label: &'static str,
) -> VoiceModel {
    VoiceModel { id, label, blurb, url, download_bytes, sha256, dir_name, files, disk_bytes, ram_mb, kind, wer_pct: Some(wer),
        langs, language_label, direct_files }
}

/// A TinyASR pack: no English benchmark number of our own yet, 160 MB RAM, languages routed through tinylid.
const fn tiny(
    id: &'static str, label: &'static str, blurb: &'static str, url: &'static str,
    download_bytes: u64, sha256: &'static str, dir_name: &'static str,
    files: &'static [&'static str], disk_bytes: u64, langs: &'static [&'static str],
    language_label: &'static str, direct_files: &'static [ModelFile],
) -> VoiceModel {
    VoiceModel { id, label, blurb, url, download_bytes, sha256, dir_name, files, disk_bytes, ram_mb: 160,
        kind: Kind::TinyAsr, wer_pct: None, langs, language_label, direct_files }
}

const MULTI_LANGS: &[&str] = &["bg", "hr", "cs", "da", "nl", "en", "et", "fi", "fr", "de", "el", "hu", "it", "lv", "lt", "mt", "pl", "pt", "ro", "ru", "sk", "sl", "es", "sv", "uk"];

pub const LITE: VoiceModel = vm("lite", "Lite", "Moonshine tiny. A 30 MB download, ready in seconds; good for short notes and slower machines.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27.tar.bz2",
    29_858_559, "9ec31b342d8fa3240c3b81b8f82e1cf7e3ac467c93ca5a999b741d5887164f8d", "sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27",
    &["encoder_model.ort", "decoder_model_merged.ort", "tokens.txt"], 44_243_206, 250, Kind::MoonshineV2, 4.5, &[], &["en"], "English");
pub const BALANCED: VoiceModel = vm("balanced", "Balanced", "Moonshine base. A 111 MB download; more accurate than Lite and still light on memory.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-base-en-quantized-2026-02-27.tar.bz2",
    111_266_225, "43232c1d13013d37317163baec3135bd771a186a4356f28c889bab453bb0e891", "sherpa-onnx-moonshine-base-en-quantized-2026-02-27",
    &["encoder_model.ort", "decoder_model_merged.ort", "tokens.txt"], 141_300_566, 400, Kind::MoonshineV2, 3.1, &[], &["en"], "English");
pub const FAST: VoiceModel = vm("fast", "Fast", "Parakeet 110M. Instant and very accurate.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2",
    104_337_827, "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b", "sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8",
    &["model.int8.onnx", "tokens.txt"], 131_662_124, 500, Kind::NemoCtc, 2.7, &[], &["en"], "English");
pub const MULTI: VoiceModel = vm("multi", "Multilingual", "Parakeet 0.6B Ultra. English plus 24 more European languages, detected automatically; wants 8 GB of RAM or more.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8.tar.bz2",
    487_134_290, "d216b71d7f628b3f2f2a20ee7ead39ff0b075984959eb4bf6ddf8dc8da737c09", "sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8",
    &["encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"], 670_576_835, 1200, Kind::NemoTransducer, 2.0, MULTI_DIRECT, MULTI_LANGS, "English + 24 European languages");
pub const BEST: VoiceModel = vm("best", "Best", "Parakeet 0.6B. The most accurate; wants 8 GB of RAM or more.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2",
    482_440_461, "6fc4426b54aa549a0019b8a75b8dea59164e71790a37ac56a045ad57f915f714", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
    &["encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"], 661_190_513, 1300, Kind::NemoTransducer, 1.8, BEST_DIRECT, &["en"], "English");

include!("tinyasr_catalog.rs");

const PARALLEL_STREAMS: usize = 4;
const DEFAULT_PARALLEL_MIN_BYTES: u64 = 8 * 1024 * 1024;
const DIRECT_STREAM_BUF: usize = 256 * 1024;
const CHUNK_PERSIST_INTERVAL: u64 = 1024 * 1024;
const MAX_REDIRECTS: usize = 8;

pub fn english_cleanup(model_id: &str) -> bool { model_id != MULTI.id && !model_id.starts_with("tinyasr-") }

#[cfg(any(target_os = "linux", test))]
fn parse_proc_meminfo_mb(text: &str) -> Option<u64> {
    text.lines().find_map(|line| {
        let rest = line.strip_prefix("MemTotal:")?;
        rest.split_whitespace().next()?.parse::<u64>().ok().map(|kb| kb / 1024)
    })
}

pub fn total_ram_mb() -> u64 {
    static CACHED: OnceCell<u64> = OnceCell::new();
    *CACHED.get_or_init(|| {
        #[cfg(target_os = "linux")]
        {
            return std::fs::read_to_string("/proc/meminfo").ok().as_deref().and_then(parse_proc_meminfo_mb).unwrap_or(0);
        }
        #[cfg(target_os = "macos")]
        {
            extern "C" {
                fn sysctlbyname(
                    name: *const std::ffi::c_char,
                    oldp: *mut std::ffi::c_void,
                    oldlenp: *mut usize,
                    newp: *mut std::ffi::c_void,
                    newlen: usize,
                ) -> std::ffi::c_int;
            }
            let mut bytes: u64 = 0;
            let mut len = std::mem::size_of::<u64>();
            let ok = unsafe {
                sysctlbyname(
                    b"hw.memsize\0".as_ptr().cast(),
                    (&mut bytes as *mut u64).cast(),
                    &mut len,
                    std::ptr::null_mut(),
                    0,
                )
            };
            return if ok == 0 && len == std::mem::size_of::<u64>() { bytes / (1024 * 1024) } else { 0 };
        }
        #[cfg(target_os = "windows")]
        {
            use windows_sys::Win32::System::SystemInformation::{GlobalMemoryStatusEx, MEMORYSTATUSEX};
            let mut status: MEMORYSTATUSEX = unsafe { std::mem::zeroed() };
            status.dwLength = std::mem::size_of::<MEMORYSTATUSEX>() as u32;
            let ok = unsafe { GlobalMemoryStatusEx(&mut status) };
            return if ok != 0 { status.ullTotalPhys / (1024 * 1024) } else { 0 };
        }
        #[cfg(not(any(target_os = "linux", target_os = "macos", target_os = "windows")))]
        { 0 }
    })
}

pub fn recommended_for_ram_mb(ram_mb: u64) -> &'static VoiceModel {
    if ram_mb == 0 { &FAST } else if ram_mb >= 8192 { &BEST } else if ram_mb >= 4096 { &FAST } else { &LITE }
}
pub fn recommended() -> &'static VoiceModel { recommended_for_ram_mb(total_ram_mb()) }
pub fn find(id: &str) -> Option<&'static VoiceModel> { CATALOG.iter().find(|m| m.id == id) }
pub fn dir_for(models_dir: &Path, m: &VoiceModel) -> PathBuf { models_dir.join(m.dir_name) }

pub fn is_downloaded(models_dir: &Path, m: &VoiceModel) -> bool {
    let d = dir_for(models_dir, m);
    m.files.iter().all(|f| std::fs::metadata(d.join(f)).is_ok_and(|md| md.len() > 0))
}

pub fn remove(models_dir: &Path, m: &VoiceModel) -> Result<(), String> {
    let d = dir_for(models_dir, m);
    for f in m.files { let _ = std::fs::remove_file(d.join(f)); }
    let _ = std::fs::remove_dir(&d);
    let _ = std::fs::remove_dir_all(models_dir.join(format!("{}.staging", m.dir_name)));
    let _ = std::fs::remove_file(models_dir.join(format!("{}.tar.bz2.part", m.dir_name)));
    Ok(())
}

struct Metered<R, F: FnMut(u64, u64)> { inner: R, hasher: Sha256, done: u64, total: u64, last_pct: u64, progress: F }
impl<R: Read, F: FnMut(u64, u64)> Read for Metered<R, F> {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        let n = self.inner.read(buf)?;
        if n > 0 {
            self.hasher.update(&buf[..n]);
            self.done += n as u64;
            let pct = self.done * 100 / self.total.max(1);
            if pct != self.last_pct { self.last_pct = pct; (self.progress)(self.done, self.total); }
        }
        Ok(n)
    }
}

struct Tee<R> { inner: R, sink: std::fs::File }
impl<R: Read> Read for Tee<R> {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        let n = self.inner.read(buf)?;
        if n > 0 { self.sink.write_all(&buf[..n])?; }
        Ok(n)
    }
}

pub fn resume_offset(part_len: Option<u64>, total: u64) -> u64 { part_len.filter(|&n| n > 0 && n < total).unwrap_or(0) }

fn resolve_redirect_url(base: &str, location: &str) -> Result<String, String> {
    let loc = location.trim();
    if loc.is_empty() { return Err(format!("redirect missing Location header from {base}")); }
    if loc.starts_with("http://") || loc.starts_with("https://") { return Ok(loc.to_string()); }
    let (scheme, rest) = base.split_once("://").ok_or_else(|| format!("invalid redirect base URL: {base}"))?;
    if loc.starts_with("//") { return Ok(format!("{scheme}:{loc}")); }
    let authority_end = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let origin = format!("{scheme}://{}", &rest[..authority_end]);
    if loc.starts_with('/') { return Ok(format!("{origin}{loc}")); }
    let path_and_more = &rest[authority_end..];
    let path_only = path_and_more.split(['?', '#']).next().unwrap_or("");
    let parent = match path_only.rfind('/') {
        Some(idx) => &path_only[..=idx],
        None => "/",
    };
    Ok(format!("{origin}{parent}{loc}"))
}

fn open_http_with_redirects(url: &str, range: Option<&str>) -> Result<ureq::Response, String> {
    let agent = ureq::AgentBuilder::new()
        .redirects(0)
        .timeout_connect(Duration::from_secs(15))
        .timeout_read(Duration::from_secs(60))
        .build();
    let mut current = url.to_string();
    for _ in 0..=MAX_REDIRECTS {
        let mut req = agent.get(&current).set("User-Agent", "Humming-Desktop");
        if let Some(r) = range { req = req.set("Range", r); }
        let resp = req.call().map_err(|e| format!("HTTP error for {current}: {e}"))?;
        if matches!(resp.status(), 301 | 302 | 303 | 307 | 308) {
            let loc = resp.header("Location").ok_or_else(|| format!("redirect missing Location header from {current}"))?;
            current = resolve_redirect_url(&current, loc)?;
            continue;
        }
        return Ok(resp);
    }
    Err(format!("too many redirects downloading {url}"))
}

#[derive(Debug)]
enum DirectError { Transport(String), Fatal(String) }

struct DirectCtx<'a> {
    total: u64,
    downloaded: AtomicU64,
    reporter: Mutex<(&'a mut (dyn FnMut(u64, u64) + Send), Option<u64>)>,
}

impl<'a> DirectCtx<'a> {
    fn new(total: u64, initial: u64, progress: &'a mut (dyn FnMut(u64, u64) + Send)) -> Self {
        Self { total, downloaded: AtomicU64::new(initial), reporter: Mutex::new((progress, None)) }
    }
    fn report(&self, bytes: u64) {
        let capped = bytes.min(self.total);
        let pct = capped.saturating_mul(100) / self.total.max(1);
        if let Ok(mut g) = self.reporter.lock() {
            if g.1.is_none_or(|prev| pct > prev) {
                g.1 = Some(pct);
                (g.0)(capped, self.total);
            }
        }
    }
    fn add_bytes(&self, delta: u64) {
        let now = self.downloaded.fetch_add(delta, Ordering::Relaxed) + delta;
        self.report(now);
    }
    fn sub_bytes(&self, delta: u64) {
        let _ = self.downloaded.fetch_update(Ordering::Relaxed, Ordering::Relaxed, |cur| Some(cur.saturating_sub(delta)));
    }
}

#[derive(Clone, Copy)]
struct RangeSlice { index: usize, start: u64, end: u64, done: u64 }

fn read_chunks(chunks_file: &Path, file_bytes: u64) -> [u64; PARALLEL_STREAMS] {
    let parsed = std::fs::read_to_string(chunks_file).ok().and_then(|s| {
        let vals: Vec<u64> = s.trim().split(',').filter_map(|p| p.trim().parse().ok()).collect();
        (vals.len() == PARALLEL_STREAMS && vals.iter().all(|&v| v <= file_bytes)).then_some(vals)
    });
    let mut out = [0u64; PARALLEL_STREAMS];
    if let Some(vals) = parsed {
        for (i, v) in vals.into_iter().enumerate() { out[i] = v; }
    }
    out
}

fn persist_chunks(chunks_file: &Path, progress: &[u64; PARALLEL_STREAMS]) {
    let line = progress.iter().map(u64::to_string).collect::<Vec<_>>().join(",");
    let _ = std::fs::write(chunks_file, line);
}

fn sha256_file(path: &Path) -> Result<String, String> {
    let mut f = std::fs::File::open(path).map_err(|e| format!("cannot read {}: {e}", path.display()))?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; DIRECT_STREAM_BUF];
    loop {
        let n = f.read(&mut buf).map_err(|e| format!("cannot hash {}: {e}", path.display()))?;
        if n == 0 { break; }
        hasher.update(&buf[..n]);
    }
    Ok(hex::encode(hasher.finalize()))
}

fn compute_initial_bytes(staging: &Path, files: &[ModelFile]) -> u64 {
    files.iter().map(|file| {
        let target = staging.join(file.name);
        let part = staging.join(format!("{}.part", file.name));
        let chunks = staging.join(format!("{}.chunks", file.name));
        if std::fs::metadata(&target).is_ok_and(|md| md.is_file() && md.len() == file.bytes) {
            file.bytes
        } else if chunks.is_file() && std::fs::metadata(&part).is_ok_and(|md| md.is_file() && md.len() == file.bytes) {
            read_chunks(&chunks, file.bytes).into_iter().sum::<u64>().min(file.bytes)
        } else if let Ok(md) = std::fs::metadata(&part) {
            if md.is_file() && md.len() < file.bytes { md.len() } else { 0 }
        } else { 0 }
    }).sum()
}

fn build_slices(file_bytes: u64, part: &Path, chunks_file: &Path) -> [RangeSlice; PARALLEL_STREAMS] {
    let have_valid_part = chunks_file.is_file() && std::fs::metadata(part).is_ok_and(|md| md.is_file() && md.len() == file_bytes);
    let saved = if have_valid_part { read_chunks(chunks_file, file_bytes) } else { [0u64; PARALLEL_STREAMS] };
    let chunk_size = file_bytes.div_ceil(PARALLEL_STREAMS as u64);
    std::array::from_fn(|idx| {
        let start = (idx as u64) * chunk_size;
        if start >= file_bytes {
            return RangeSlice { index: idx, start: file_bytes, end: file_bytes.saturating_sub(1), done: 0 };
        }
        let end = (((idx + 1) as u64) * chunk_size - 1).min(file_bytes - 1);
        let max_len = end - start + 1;
        RangeSlice { index: idx, start, end, done: saved[idx].min(max_len) }
    })
}

fn write_at_offset(file_mtx: &Mutex<std::fs::File>, pos: u64, data: &[u8]) -> Result<(), String> {
    let mut f = file_mtx.lock().map_err(|_| "file mutex poisoned".to_string())?;
    f.seek(SeekFrom::Start(pos)).map_err(|e| format!("seek failed: {e}"))?;
    f.write_all(data).map_err(|e| format!("write failed: {e}"))
}

fn fetch_parallel(file: &ModelFile, part: &Path, chunks_file: &Path, ctx: &DirectCtx<'_>) -> Result<bool, DirectError> {
    let slices = build_slices(file.bytes, part, chunks_file);
    let progress_arr: [u64; PARALLEL_STREAMS] = std::array::from_fn(|i| slices[i].done);
    let Some(first_pending) = slices.iter().find(|s| s.start + s.done <= s.end).copied() else {
        return Ok(true);
    };
    let probe_range = format!("bytes={}-{}", first_pending.start + first_pending.done, first_pending.end);
    let probe_resp = open_http_with_redirects(file.url, Some(&probe_range)).map_err(DirectError::Transport)?;
    if probe_resp.status() != 206 {
        let reset: u64 = progress_arr.iter().sum();
        if reset > 0 { ctx.sub_bytes(reset); }
        let _ = std::fs::remove_file(part);
        let _ = std::fs::remove_file(chunks_file);
        return Ok(false);
    }
    let f = std::fs::OpenOptions::new().read(true).write(true).create(true).truncate(false).open(part)
        .map_err(|e| DirectError::Transport(format!("cannot open {}: {e}", part.display())))?;
    if f.metadata().map_err(|e| DirectError::Transport(e.to_string()))?.len() != file.bytes {
        f.set_len(file.bytes).map_err(|e| DirectError::Transport(format!("cannot size {}: {e}", part.display())))?;
    }
    let file_mtx = Mutex::new(f);
    let chunk_mtx = Mutex::new(progress_arr);
    let failed = AtomicBool::new(false);
    let first_err: Mutex<Option<String>> = Mutex::new(None);
    let probe_slot = Mutex::new(Some(probe_resp));

    let record_err = |msg: String| {
        failed.store(true, Ordering::Relaxed);
        if let Ok(mut g) = first_err.lock() { if g.is_none() { *g = Some(msg); } }
    };
    let record_err = &record_err;

    std::thread::scope(|scope| {
        for slice in slices {
            let file_mtx = &file_mtx;
            let chunk_mtx = &chunk_mtx;
            let failed = &failed;
            let probe_slot = &probe_slot;
            scope.spawn(move || {
                if slice.start + slice.done > slice.end { return; }
                let resp = if slice.index == first_pending.index {
                    probe_slot.lock().ok().and_then(|mut g| g.take())
                } else {
                    match open_http_with_redirects(file.url, Some(&format!("bytes={}-{}", slice.start + slice.done, slice.end))) {
                        Ok(r) if r.status() == 206 => Some(r),
                        Ok(r) => { record_err(format!("server refused parallel range HTTP {}", r.status())); None }
                        Err(e) => { record_err(e); None }
                    }
                };
                let Some(resp) = resp else { return };
                let mut reader = resp.into_reader();
                let mut buf = vec![0u8; DIRECT_STREAM_BUF];
                let mut done = slice.done;
                let mut since_persist = 0u64;
                let expected_len = slice.end - slice.start + 1;
                while done < expected_len && !failed.load(Ordering::Relaxed) {
                    match reader.read(&mut buf) {
                        Ok(0) => break,
                        Ok(n) => {
                            let allowed = (expected_len - done).min(n as u64) as usize;
                            if let Err(e) = write_at_offset(file_mtx, slice.start + done, &buf[..allowed]) {
                                record_err(e);
                                break;
                            }
                            done += allowed as u64;
                            since_persist += allowed as u64;
                            if let Ok(mut arr) = chunk_mtx.lock() {
                                arr[slice.index] = done;
                                if since_persist >= CHUNK_PERSIST_INTERVAL {
                                    since_persist = 0;
                                    persist_chunks(chunks_file, &arr);
                                }
                            }
                            ctx.add_bytes(allowed as u64);
                        }
                        Err(e) => { record_err(format!("parallel read failed for {}: {e}", file.name)); break; }
                    }
                }
                if done < expected_len && !failed.load(Ordering::Relaxed) {
                    record_err(format!("parallel slice {} ended early for {} ({done}/{expected_len})", slice.index, file.name));
                }
                if let Ok(arr) = chunk_mtx.lock() { persist_chunks(chunks_file, &arr); }
            });
        }
    });
    drop(file_mtx);
    if let Some(err) = first_err.into_inner().ok().flatten() { return Err(DirectError::Transport(err)); }
    if failed.load(Ordering::Relaxed) { return Err(DirectError::Transport(format!("parallel download failed for {}", file.name))); }
    Ok(true)
}

fn fetch_single_stream(file: &ModelFile, part: &Path, chunks_file: &Path, ctx: &DirectCtx<'_>) -> Result<(), DirectError> {
    let _ = std::fs::remove_file(chunks_file);
    let mut existing = std::fs::metadata(part).ok().filter(|md| md.is_file()).map(|md| md.len()).unwrap_or(0);
    if existing > file.bytes {
        ctx.sub_bytes(existing);
        let _ = std::fs::remove_file(part);
        existing = 0;
    }
    if existing == file.bytes { return Ok(()); }
    let range = (existing > 0).then(|| format!("bytes={existing}-"));
    let resp = open_http_with_redirects(file.url, range.as_deref()).map_err(DirectError::Transport)?;
    let status = resp.status();
    if !(200..=299).contains(&status) {
        return Err(DirectError::Transport(format!("model file HTTP {status} for {}", file.name)));
    }
    let append = existing > 0 && status == 206;
    if !append && existing > 0 {
        ctx.sub_bytes(existing);
        let _ = std::fs::remove_file(part);
    }
    let mut out = if append {
        std::fs::OpenOptions::new().append(true).open(part)
    } else {
        std::fs::File::create(part)
    }.map_err(|e| DirectError::Transport(format!("cannot write {}: {e}", part.display())))?;
    let mut reader = resp.into_reader();
    let mut buf = vec![0u8; DIRECT_STREAM_BUF];
    loop {
        let n = reader.read(&mut buf).map_err(|e| DirectError::Transport(format!("download interrupted for {}: {e}", file.name)))?;
        if n == 0 { break; }
        out.write_all(&buf[..n]).map_err(|e| DirectError::Transport(format!("cannot write {}: {e}", part.display())))?;
        ctx.add_bytes(n as u64);
    }
    Ok(())
}

fn replace_file(src: &Path, dst: &Path) -> Result<(), String> {
    if dst.exists() { let _ = std::fs::remove_file(dst); }
    if std::fs::rename(src, dst).is_ok() { return Ok(()); }
    std::fs::copy(src, dst).map_err(|e| format!("cannot move {} to {}: {e}", src.display(), dst.display()))?;
    let _ = std::fs::remove_file(src);
    Ok(())
}

fn commit_staging(staging: &Path, dest: &Path, names: &[&str]) -> Result<(), String> {
    if dest.exists() { let _ = std::fs::remove_dir_all(dest); }
    if std::fs::rename(staging, dest).is_ok() { return Ok(()); }
    std::fs::create_dir_all(dest).map_err(|e| format!("cannot create {}: {e}", dest.display()))?;
    for name in names {
        let src = staging.join(name);
        let dst = dest.join(name);
        std::fs::copy(&src, &dst).map_err(|e| format!("cannot copy {name}: {e}"))?;
    }
    let _ = std::fs::remove_dir_all(staging);
    Ok(())
}

/// TinyASR packs and their VAD arrive gzipped; the engine reads the uncompressed `.tzf` / `.onnx` / `.bin`.
fn gunzip_staging(staging: &Path, files: &[ModelFile]) -> Result<(), DirectError> {
    for f in files {
        let Some(out_name) = f.name.strip_suffix(".gz") else { continue };
        let src = staging.join(f.name);
        let dst = staging.join(out_name);
        let input = std::fs::File::open(&src).map_err(|e| DirectError::Transport(format!("cannot open {}: {e}", f.name)))?;
        let mut decoder = flate2::read::GzDecoder::new(input);
        let mut out = std::fs::File::create(&dst).map_err(|e| DirectError::Transport(format!("cannot create {out_name}: {e}")))?;
        std::io::copy(&mut decoder, &mut out).map_err(|e| DirectError::Transport(format!("cannot unpack {out_name}: {e}")))?;
        drop(out);
        let _ = std::fs::remove_file(&src);
    }
    Ok(())
}

fn download_direct_with_threshold(
    models_dir: &Path,
    m: &VoiceModel,
    parallel_min_bytes: u64,
    progress: &mut (dyn FnMut(u64, u64) + Send),
) -> Result<(), DirectError> {
    std::fs::create_dir_all(models_dir).map_err(|e| DirectError::Transport(format!("cannot create the models folder: {e}")))?;
    let staging = models_dir.join(format!("{}.staging", m.dir_name));
    std::fs::create_dir_all(&staging).map_err(|e| DirectError::Transport(format!("cannot create staging folder: {e}")))?;
    let total = m.transfer_bytes();
    let initial = compute_initial_bytes(&staging, m.direct_files);
    let ctx = DirectCtx::new(total, initial, progress);
    ctx.report(initial);
    for file in m.direct_files {
        let target = staging.join(file.name);
        if std::fs::metadata(&target).is_ok_and(|md| md.is_file() && md.len() == file.bytes) {
            if sha256_file(&target).is_ok_and(|got| got == file.sha256) { continue; }
            let _ = std::fs::remove_file(&target);
            ctx.sub_bytes(file.bytes);
        }
        let part = staging.join(format!("{}.part", file.name));
        let chunks = staging.join(format!("{}.chunks", file.name));
        let used_parallel = if file.bytes >= parallel_min_bytes && PARALLEL_STREAMS > 1 {
            fetch_parallel(file, &part, &chunks, &ctx)?
        } else { false };
        if !used_parallel { fetch_single_stream(file, &part, &chunks, &ctx)?; }
        let got_len = std::fs::metadata(&part).map(|md| md.len()).unwrap_or(0);
        if got_len != file.bytes {
            let _ = std::fs::remove_file(&part);
            let _ = std::fs::remove_file(&chunks);
            return Err(DirectError::Transport(format!("incomplete file download for {} ({got_len} of {} bytes)", file.name, file.bytes)));
        }
        let got_hash = sha256_file(&part).map_err(DirectError::Transport)?;
        if got_hash != file.sha256 {
            let _ = std::fs::remove_file(&part);
            let _ = std::fs::remove_file(&chunks);
            return Err(DirectError::Fatal(format!("the download failed its integrity check ({}, sha256 {got_hash}); please try again", file.name)));
        }
        replace_file(&part, &target).map_err(DirectError::Transport)?;
        let _ = std::fs::remove_file(&chunks);
    }
    if m.kind == Kind::TinyAsr {
        gunzip_staging(&staging, m.direct_files)?;
    }
    commit_staging(&staging, &dir_for(models_dir, m), m.files).map_err(DirectError::Transport)?;
    ctx.report(total);
    Ok(())
}

fn download_with_threshold(models_dir: &Path, m: &VoiceModel, parallel_min_bytes: u64, mut progress: impl FnMut(u64, u64) + Send) -> Result<(), String> {
    if !m.direct_files.is_empty() {
        match download_direct_with_threshold(models_dir, m, parallel_min_bytes, &mut progress) {
            Ok(()) => return Ok(()),
            Err(DirectError::Fatal(e)) => return Err(e),
            Err(DirectError::Transport(e)) if m.kind == Kind::TinyAsr => return Err(format!("the model download failed: {e}")),
            Err(DirectError::Transport(e)) => eprintln!("humming: direct model download failed for {} ({e}); falling back to archive", m.id),
        }
    }
    download_archive(models_dir, m, progress)
}

pub fn download(models_dir: &Path, m: &VoiceModel, progress: impl FnMut(u64, u64) + Send) -> Result<(), String> {
    download_with_threshold(models_dir, m, DEFAULT_PARALLEL_MIN_BYTES, progress)
}

fn download_archive(models_dir: &Path, m: &VoiceModel, progress: impl FnMut(u64, u64)) -> Result<(), String> {
    std::fs::create_dir_all(models_dir).map_err(|e| format!("cannot create the models folder: {e}"))?;
    let archive = models_dir.join(format!("{}.tar.bz2.part", m.dir_name));
    let have = resume_offset(std::fs::metadata(&archive).ok().map(|md| md.len()), m.download_bytes);
    let mut req = ureq::get(m.url).timeout(Duration::from_secs(3600));
    if have > 0 { req = req.set("Range", &format!("bytes={have}-")); }
    let resp = req.call().map_err(|e| format!("download failed: {e}"))?;
    let (earlier, sink): (Box<dyn Read>, std::fs::File) = if have > 0 && resp.status() == 206 {
        let earlier = std::fs::File::open(&archive).map_err(|e| format!("cannot read the partial download: {e}"))?;
        let sink = std::fs::OpenOptions::new().append(true).open(&archive).map_err(|e| format!("cannot write the model: {e}"))?;
        (Box::new(earlier.take(have)), sink)
    } else {
        (Box::new(std::io::empty()), std::fs::File::create(&archive).map_err(|e| format!("cannot write the model: {e}"))?)
    };
    let mut metered = Metered { inner: earlier.chain(Tee { inner: resp.into_reader(), sink }), hasher: Sha256::new(), done: 0, total: m.download_bytes, last_pct: u64::MAX, progress };
    let dest = dir_for(models_dir, m);
    let streamed = match (unpack_stream(&mut metered, &dest, m), std::io::copy(&mut metered, &mut std::io::sink())) {
        (Err(e), _) => Err(e),
        (Ok(()), Err(e)) => Err(format!("download interrupted: {e}")),
        (Ok(()), Ok(_)) => Ok(()),
    };
    if let Err(e) = streamed {
        if metered.done >= m.download_bytes { let _ = std::fs::remove_file(&archive); }
        discard_parts(&dest, m);
        return Err(e);
    }
    let (done, got) = (metered.done, hex::encode(metered.hasher.finalize()));
    if done != m.download_bytes || got != m.sha256 {
        let _ = std::fs::remove_file(&archive);
        discard_parts(&dest, m);
        return Err(format!("the download failed its integrity check ({done} bytes, sha256 {got}); please try again"));
    }
    for f in m.files { replace_file(&dest.join(format!("{f}.part")), &dest.join(f))?; }
    let _ = std::fs::remove_file(&archive);
    let _ = std::fs::remove_dir_all(models_dir.join(format!("{}.staging", m.dir_name)));
    Ok(())
}

fn discard_parts(dest: &Path, m: &VoiceModel) { for f in m.files { let _ = std::fs::remove_file(dest.join(format!("{f}.part"))); } }

fn unpack_stream(reader: &mut dyn Read, dest: &Path, m: &VoiceModel) -> Result<(), String> {
    std::fs::create_dir_all(dest).map_err(|e| e.to_string())?;
    let mut tar = tar::Archive::new(bzip2::read::MultiBzDecoder::new(std::io::BufReader::new(reader)));
    let mut found = 0usize;
    for entry in tar.entries().map_err(|e| format!("bad model archive: {e}"))? {
        let mut entry = entry.map_err(|e| format!("download interrupted or bad archive: {e}"))?;
        let path = entry.path().map_err(|e| e.to_string())?.into_owned();
        let Some(name) = path.file_name().and_then(|n| n.to_str()).map(str::to_string) else { continue };
        if path.parent().and_then(|p| p.file_name()).and_then(|n| n.to_str()) == Some(m.dir_name) && m.files.contains(&name.as_str()) {
            let mut out = std::fs::File::create(dest.join(format!("{name}.part"))).map_err(|e| e.to_string())?;
            std::io::copy(&mut entry, &mut out).map_err(|e| format!("cannot unpack {name}: {e}"))?;
            found += 1;
            if found == m.files.len() { break; }
        }
    }
    if found != m.files.len() { return Err(format!("the model archive is missing files ({found} of {})", m.files.len())); }
    Ok(())
}

pub fn usable(picked: &str, downloaded: impl Fn(&VoiceModel) -> bool) -> Option<&'static VoiceModel> {
    find(picked).filter(|m| downloaded(m))
        .or_else(|| CATALOG.iter().rev().find(|m| m.kind != Kind::TinyAsr && downloaded(m)))
        .or_else(|| CATALOG.iter().rev().find(|m| downloaded(m)))
}

#[allow(dead_code)]
pub fn release_base() -> &'static str { REL }

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{BufRead, BufReader};
    use std::net::TcpListener;
    use std::sync::Arc;

    fn sha256_hex(data: &[u8]) -> String { hex::encode(Sha256::digest(data)) }

    fn make_temp_dir(label: &str) -> PathBuf {
        let nanos = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("hum-models-{label}-{}-{nanos}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn make_tar_bz2(dir_name: &str, files: &[(&str, &[u8])]) -> Vec<u8> {
        let mut tarbuf = Vec::new();
        {
            let mut b = tar::Builder::new(&mut tarbuf);
            for (name, body) in files {
                let mut h = tar::Header::new_gnu();
                h.set_size(body.len() as u64); h.set_mode(0o644); h.set_cksum();
                b.append_data(&mut h, format!("{dir_name}/{name}"), *body).unwrap();
            }
            b.finish().unwrap();
        }
        let mut bz = Vec::new();
        { let mut enc = bzip2::write::BzEncoder::new(&mut bz, bzip2::Compression::fast()); enc.write_all(&tarbuf).unwrap(); enc.finish().unwrap(); }
        bz
    }

    fn parse_range(hdr: Option<&str>, len: usize) -> Option<(usize, usize)> {
        let s = hdr?.strip_prefix("bytes=")?;
        let (a, b) = s.split_once('-')?;
        let start = a.parse::<usize>().ok()?;
        let end = if b.is_empty() { len.checked_sub(1)? } else { b.parse::<usize>().ok()?.min(len.checked_sub(1)?) };
        (start <= end && start < len).then_some((start, end))
    }

    fn spawn_mock_server(handler: impl Fn(&str, Option<&str>) -> (u16, &'static str, Vec<(String, String)>, Vec<u8>) + Send + Sync + 'static) -> (String, std::thread::JoinHandle<()>, Arc<AtomicBool>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        listener.set_nonblocking(true).unwrap();
        let addr = listener.local_addr().unwrap();
        let stop = Arc::new(AtomicBool::new(false));
        let stop_bg = stop.clone();
        let handler = Arc::new(handler);
        let jh = std::thread::spawn(move || {
            while !stop_bg.load(Ordering::Relaxed) {
                match listener.accept() {
                    Ok((mut stream, _)) => {
                        let handler = handler.clone();
                        std::thread::spawn(move || {
                            let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
                            let mut reader = BufReader::new(stream.try_clone().unwrap());
                            let mut first = String::new();
                            if reader.read_line(&mut first).ok().filter(|&n| n > 0).is_none() { return; }
                            let path = first.split_whitespace().nth(1).unwrap_or("/").to_string();
                            let mut range = None;
                            loop {
                                let mut line = String::new();
                                if reader.read_line(&mut line).ok().filter(|&n| n > 0).is_none() { break; }
                                let trimmed = line.trim_end_matches(['\r', '\n']);
                                if trimmed.is_empty() { break; }
                                if let Some((k, v)) = trimmed.split_once(':') {
                                    if k.eq_ignore_ascii_case("range") { range = Some(v.trim().to_string()); }
                                }
                            }
                            let (code, reason, headers, body) = handler(&path, range.as_deref());
                            let mut head = format!("HTTP/1.1 {code} {reason}\r\nContent-Length: {}\r\nConnection: close\r\n", body.len());
                            for (k, v) in headers { head.push_str(&format!("{k}: {v}\r\n")); }
                            head.push_str("\r\n");
                            let _ = stream.write_all(head.as_bytes());
                            let _ = stream.write_all(&body);
                            let _ = stream.flush();
                        });
                    }
                    Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => std::thread::sleep(Duration::from_millis(5)),
                    Err(_) => break,
                }
            }
        });
        (format!("http://{addr}"), jh, stop)
    }

    fn leak_str(s: String) -> &'static str { Box::leak(s.into_boxed_str()) }

    #[test] fn english_cleanup_is_off_only_for_multilingual() {
        assert!(!english_cleanup(MULTI.id));
        for m in CATALOG.iter().filter(|m| m.kind == Kind::TinyAsr) { assert!(!english_cleanup(m.id), "{}", m.id); }
        for m in CATALOG.iter().filter(|m| m.id != MULTI.id && m.kind != Kind::TinyAsr) { assert!(english_cleanup(m.id), "{}", m.id); }
    }
    #[test] fn every_model_has_a_measured_wer_in_the_same_run() {
        let w = |id: &str| find(id).unwrap().wer_pct.unwrap();
        assert!(w("best") < w("multi") && w("multi") < w("fast") && w("fast") < w("balanced") && w("balanced") < w("lite"));
    }
    #[test] fn catalog_matches_android() {
        let legacy: Vec<&str> = CATALOG.iter().filter(|m| m.kind != Kind::TinyAsr).map(|m| m.id).collect();
        assert_eq!(legacy, vec!["lite", "balanced", "fast", "multi", "best"]);
        for m in CATALOG.iter().filter(|m| m.kind != Kind::TinyAsr) {
            assert!(m.sha256.len() == 64 && m.url.starts_with(REL) && m.url.ends_with(&format!("{}.tar.bz2", m.dir_name)));
            assert!(m.files.contains(&"tokens.txt") && m.download_bytes > 0 && m.disk_bytes > m.download_bytes / 2 && m.ram_mb > 0);
            assert!(!m.langs.is_empty() && !m.language_label.is_empty());
        }
        assert_eq!((find("fast").unwrap().kind, find("best").unwrap().kind, find("lite").unwrap().kind, find("balanced").unwrap().kind, find("multi").unwrap().kind),
            (Kind::NemoCtc, Kind::NemoTransducer, Kind::MoonshineV2, Kind::MoonshineV2, Kind::NemoTransducer));
        assert!(LITE.download_bytes < FAST.download_bytes / 3);
    }

    #[test] fn tinyasr_catalog_is_pinned_and_complete() {
        let tiny: Vec<&VoiceModel> = CATALOG.iter().filter(|m| m.kind == Kind::TinyAsr).collect();
        assert_eq!(tiny.len(), 38);
        let base = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/";
        let mut ids = std::collections::HashSet::new();
        for m in &tiny {
            assert!(ids.insert(m.id), "duplicate id {}", m.id);
            assert!(m.id.starts_with("tinyasr-") && m.dir_name.starts_with("tinyasr-"));
            assert!(m.url.starts_with(base) && m.url.ends_with(".tzf.gz"));
            assert!(m.files[0].ends_with(".tzf") && m.files.contains(&"silero_vad.onnx"));
            assert!(m.direct_files.len() == m.files.len());
            assert_eq!(m.download_bytes, m.direct_files.iter().map(|f| f.bytes).sum::<u64>());
            assert!(m.disk_bytes > m.download_bytes);
            assert!(m.wer_pct.is_none() && m.ram_mb > 0 && !m.langs.is_empty() && !m.language_label.is_empty());
            for f in m.direct_files {
                assert!(f.name.ends_with(".gz") && f.url.starts_with(base) && f.url.ends_with(f.name));
                assert!(f.sha256.len() == 64 && f.sha256.bytes().all(|b| b.is_ascii_hexdigit()));
            }
            assert_eq!(m.direct_files.len(), if m.langs.len() > 1 { 3 } else { 2 });
        }
        assert!(find("tinyasr-bn").unwrap().langs.contains(&"bn"));
        assert_eq!(find("tinyasr-bn").unwrap().files, &["bn.tzf", "silero_vad.onnx"]);
        assert_eq!(find("tinyasr-en-ru-uk").unwrap().files, &["en-ru-uk.tzf", "silero_vad.onnx", "tinylid.bin"]);
    }
    #[test] fn direct_files_match_pinned_android_descriptors() {
        assert!(LITE.direct_files.is_empty() && BALANCED.direct_files.is_empty() && FAST.direct_files.is_empty());
        for (m, prefix) in [(&BEST, BEST_HF), (&MULTI, MULTI_HF)] {
            let names: Vec<&str> = m.direct_files.iter().map(|f| f.name).collect();
            assert_eq!(names, m.files);
            assert_eq!(m.transfer_bytes(), m.disk_bytes);
            for f in m.direct_files {
                assert!(f.url.starts_with(HF) && f.url.starts_with(prefix) && f.url.ends_with(f.name));
                assert!(f.sha256.len() == 64 && f.sha256.bytes().all(|b| b.is_ascii_hexdigit()));
            }
        }
    }
    #[test] fn resolves_redirects_across_hosts_and_relative_paths() {
        let base = "https://huggingface.co/org/repo/resolve/abc/model.onnx";
        assert_eq!(resolve_redirect_url(base, "https://cdn.example.com/blob/123?sig=x").unwrap(), "https://cdn.example.com/blob/123?sig=x");
        assert_eq!(resolve_redirect_url(base, "//cdn.example.com/blob/123").unwrap(), "https://cdn.example.com/blob/123");
        assert_eq!(resolve_redirect_url(base, "/api/resolve/model.onnx").unwrap(), "https://huggingface.co/api/resolve/model.onnx");
        assert_eq!(resolve_redirect_url(base, "other.onnx").unwrap(), "https://huggingface.co/org/repo/resolve/abc/other.onnx");
    }
    #[test] fn parses_proc_meminfo_and_scales_recommendation() {
        assert_eq!(parse_proc_meminfo_mb("MemTotal:       16384000 kB\nMemFree: 1000 kB\n"), Some(16000));
        assert_eq!(parse_proc_meminfo_mb("MemFree: 1000 kB\n"), None);
        assert_eq!(recommended_for_ram_mb(0).id, "fast");
        assert_eq!(recommended_for_ram_mb(2048).id, "lite");
        assert_eq!(recommended_for_ram_mb(4096).id, "fast");
        assert_eq!(recommended_for_ram_mb(8192).id, "best");
    }
    #[test] fn resume_offset_ignores_empty_and_complete_parts() {
        assert_eq!((resume_offset(None, 100), resume_offset(Some(0), 100), resume_offset(Some(40), 100), resume_offset(Some(100), 100), resume_offset(Some(140), 100)), (0, 0, 40, 0, 0));
    }
    #[test] fn usable_falls_back_to_a_downloaded_model() {
        assert_eq!(usable("best", |m| m.id == "best").unwrap().id, "best");
        assert_eq!(usable("best", |m| m.id == "lite").unwrap().id, "lite");
        assert_eq!(usable("fast", |m| m.id != "fast").unwrap().id, "best");
        assert!(usable("fast", |_| false).is_none());
    }
    #[test] fn streaming_unpack_extracts_only_needed_files() {
        let bz = make_tar_bz2(LITE.dir_name, &[("encoder_model.ort", b"e"), ("decoder_model_merged.ort", b"d"), ("tokens.txt", b"t"), ("LICENSE", b"l")]);
        let dir = make_temp_dir("unpack");
        let mut rd: &[u8] = &bz;
        unpack_stream(&mut rd, &dir, &LITE).unwrap();
        assert_eq!(std::fs::read_to_string(dir.join("tokens.txt.part")).unwrap(), "t");
        assert!(!dir.join("LICENSE.part").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test] fn direct_parallel_download_follows_redirects_and_preserves_range() {
        let payload: Arc<Vec<u8>> = Arc::new((0..4096u32).map(|i| ((i * 37) % 251) as u8).collect());
        let tok: Arc<Vec<u8>> = Arc::new(b"tok 0\n".to_vec());
        let ranges_seen = Arc::new(Mutex::new(Vec::<String>::new()));
        let (p_srv, t_srv, r_srv) = (payload.clone(), tok.clone(), ranges_seen.clone());
        let (base, jh, stop) = spawn_mock_server(move |path, range| match path {
            "/redir/big.bin" => (302, "Found", vec![("Location".into(), "/cdn/big.bin".into())], vec![]),
            "/cdn/big.bin" => {
                if let Some(r) = range { r_srv.lock().unwrap().push(r.to_string()); }
                match parse_range(range, p_srv.len()) {
                    Some((s, e)) => (206, "Partial Content", vec![("Content-Range".into(), format!("bytes {s}-{e}/{}", p_srv.len()))], p_srv[s..=e].to_vec()),
                    None => (200, "OK", vec![], p_srv.to_vec()),
                }
            }
            "/tokens.txt" => (200, "OK", vec![], t_srv.to_vec()),
            _ => (404, "Not Found", vec![], vec![]),
        });
        let direct = Box::leak(vec![
            ModelFile { name: "big.bin", url: leak_str(format!("{base}/redir/big.bin")), bytes: payload.len() as u64, sha256: leak_str(sha256_hex(&payload)) },
            ModelFile { name: "tokens.txt", url: leak_str(format!("{base}/tokens.txt")), bytes: tok.len() as u64, sha256: leak_str(sha256_hex(&tok)) },
        ].into_boxed_slice());
        let model = vm("t", "T", "T", leak_str(format!("{base}/archive.tar.bz2")), 0, "", "mock-direct", &["big.bin", "tokens.txt"], (payload.len() + tok.len()) as u64, 100, Kind::NemoCtc, 1.0, direct, &["en"], "English");
        let dir = make_temp_dir("parallel");
        let mut updates = Vec::new();
        download_with_threshold(&dir, &model, 1024, |done, total| updates.push((done, total))).unwrap();
        stop.store(true, Ordering::Relaxed);
        let _ = jh.join();
        assert_eq!(std::fs::read(dir.join("mock-direct/big.bin")).unwrap(), *payload);
        assert_eq!(std::fs::read(dir.join("mock-direct/tokens.txt")).unwrap(), *tok);
        assert!(!dir.join("mock-direct.staging").exists());
        assert_eq!(ranges_seen.lock().unwrap().len(), PARALLEL_STREAMS);
        assert_eq!(updates.last().copied(), Some((model.transfer_bytes(), model.transfer_bytes())));
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test] fn direct_parallel_download_resumes_from_chunks() {
        let payload: Arc<Vec<u8>> = Arc::new((0..4000u32).map(|i| (i % 241) as u8).collect());
        let ranges_seen = Arc::new(Mutex::new(Vec::<String>::new()));
        let (p_srv, r_srv) = (payload.clone(), ranges_seen.clone());
        let (base, jh, stop) = spawn_mock_server(move |path, range| match path {
            "/big.bin" => {
                if let Some(r) = range { r_srv.lock().unwrap().push(r.to_string()); }
                match parse_range(range, p_srv.len()) {
                    Some((s, e)) => (206, "Partial Content", vec![("Content-Range".into(), format!("bytes {s}-{e}/{}", p_srv.len()))], p_srv[s..=e].to_vec()),
                    None => (200, "OK", vec![], p_srv.to_vec()),
                }
            }
            _ => (404, "Not Found", vec![], vec![]),
        });
        let direct = Box::leak(vec![
            ModelFile { name: "big.bin", url: leak_str(format!("{base}/big.bin")), bytes: payload.len() as u64, sha256: leak_str(sha256_hex(&payload)) },
        ].into_boxed_slice());
        let model = vm("r", "R", "R", leak_str(format!("{base}/unused.tar.bz2")), 0, "", "mock-resume", &["big.bin"], payload.len() as u64, 100, Kind::NemoCtc, 1.0, direct, &["en"], "English");
        let dir = make_temp_dir("resume");
        let staging = dir.join("mock-resume.staging");
        std::fs::create_dir_all(&staging).unwrap();
        let mut pre = vec![0u8; payload.len()];
        pre[0..500].copy_from_slice(&payload[0..500]);
        pre[1000..2000].copy_from_slice(&payload[1000..2000]);
        std::fs::write(staging.join("big.bin.part"), &pre).unwrap();
        std::fs::write(staging.join("big.bin.chunks"), "500,1000,0,0").unwrap();
        download_with_threshold(&dir, &model, 1024, |_, _| {}).unwrap();
        stop.store(true, Ordering::Relaxed);
        let _ = jh.join();
        assert_eq!(std::fs::read(dir.join("mock-resume/big.bin")).unwrap(), *payload);
        let seen = ranges_seen.lock().unwrap();
        assert!(seen.contains(&"bytes=500-999".to_string()));
        assert!(seen.contains(&"bytes=2000-2999".to_string()));
        assert!(seen.contains(&"bytes=3000-3999".to_string()));
        assert_eq!(seen.len(), 3);
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test] fn direct_checksum_mismatch_is_fatal_and_skips_archive_fallback() {
        let payload: Arc<Vec<u8>> = Arc::new(b"hello world".to_vec());
        let archive_hits = Arc::new(AtomicU64::new(0));
        let (p_srv, a_srv) = (payload.clone(), archive_hits.clone());
        let (base, jh, stop) = spawn_mock_server(move |path, _| match path {
            "/f.bin" => (200, "OK", vec![], p_srv.to_vec()),
            "/fallback.tar.bz2" => { a_srv.fetch_add(1, Ordering::Relaxed); (500, "Err", vec![], vec![]) }
            _ => (404, "Not Found", vec![], vec![]),
        });
        let direct = Box::leak(vec![
            ModelFile { name: "f.bin", url: leak_str(format!("{base}/f.bin")), bytes: payload.len() as u64, sha256: "0000000000000000000000000000000000000000000000000000000000000000" },
        ].into_boxed_slice());
        let model = vm("bad", "Bad", "Bad", leak_str(format!("{base}/fallback.tar.bz2")), 0, "", "mock-bad", &["f.bin"], payload.len() as u64, 100, Kind::NemoCtc, 1.0, direct, &["en"], "English");
        let dir = make_temp_dir("bad-sha");
        let err = download_with_threshold(&dir, &model, 1024, |_, _| {}).unwrap_err();
        stop.store(true, Ordering::Relaxed);
        let _ = jh.join();
        assert!(err.contains("integrity check"), "unexpected err: {err}");
        assert_eq!(archive_hits.load(Ordering::Relaxed), 0);
        let _ = std::fs::remove_dir_all(&dir);
    }
    #[test] fn direct_transport_error_falls_back_to_archive() {
        let content = b"fallback-ok".as_slice();
        let bz = Arc::new(make_tar_bz2("mock-fb", &[("tokens.txt", content)]));
        let bz_hash = sha256_hex(&bz);
        let bz_srv = bz.clone();
        let (base, jh, stop) = spawn_mock_server(move |path, _| match path {
            "/tokens.txt" => (500, "Internal Server Error", vec![], vec![]),
            "/fallback.tar.bz2" => (200, "OK", vec![], bz_srv.to_vec()),
            _ => (404, "Not Found", vec![], vec![]),
        });
        let direct = Box::leak(vec![
            ModelFile { name: "tokens.txt", url: leak_str(format!("{base}/tokens.txt")), bytes: content.len() as u64, sha256: leak_str(sha256_hex(content)) },
        ].into_boxed_slice());
        let model = vm("fb", "Fb", "Fb", leak_str(format!("{base}/fallback.tar.bz2")), bz.len() as u64, leak_str(bz_hash), "mock-fb", &["tokens.txt"], content.len() as u64, 100, Kind::NemoCtc, 1.0, direct, &["en"], "English");
        let dir = make_temp_dir("fallback");
        download_with_threshold(&dir, &model, 1024, |_, _| {}).unwrap();
        stop.store(true, Ordering::Relaxed);
        let _ = jh.join();
        assert_eq!(std::fs::read(dir.join("mock-fb/tokens.txt")).unwrap(), content);
        let _ = std::fs::remove_dir_all(&dir);
    }
}
