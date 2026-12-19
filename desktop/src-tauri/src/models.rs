//! Speech models (sherpa-onnx exports), pinned by size and SHA-256, streamed and verified on download.

use serde::Serialize;
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Kind { NemoCtc, NemoTransducer, MoonshineV2 }

#[derive(Debug, Clone, Serialize)]
pub struct VoiceModel {
    pub id: &'static str, pub label: &'static str, pub blurb: &'static str, pub url: &'static str,
    pub download_bytes: u64, pub sha256: &'static str, pub dir_name: &'static str,
    pub files: &'static [&'static str], pub disk_bytes: u64, pub ram_mb: u32, pub kind: Kind, pub wer_pct: Option<f32>,
}

const REL: &str = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/";
const fn vm(
    id: &'static str, label: &'static str, blurb: &'static str, url: &'static str,
    download_bytes: u64, sha256: &'static str, dir_name: &'static str,
    files: &'static [&'static str], disk_bytes: u64, ram_mb: u32, kind: Kind, wer: f32,
) -> VoiceModel {
    VoiceModel { id, label, blurb, url, download_bytes, sha256, dir_name, files, disk_bytes, ram_mb, kind, wer_pct: Some(wer) }
}

pub const LITE: VoiceModel = vm("lite", "Lite", "Moonshine tiny. A 30 MB download, ready in seconds; good for short notes and slower machines.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27.tar.bz2",
    29_858_559, "9ec31b342d8fa3240c3b81b8f82e1cf7e3ac467c93ca5a999b741d5887164f8d", "sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27",
    &["encoder_model.ort", "decoder_model_merged.ort", "tokens.txt"], 44_243_206, 250, Kind::MoonshineV2, 4.5);
pub const BALANCED: VoiceModel = vm("balanced", "Balanced", "Moonshine base. A 111 MB download; more accurate than Lite and still light on memory.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-base-en-quantized-2026-02-27.tar.bz2",
    111_266_225, "43232c1d13013d37317163baec3135bd771a186a4356f28c889bab453bb0e891", "sherpa-onnx-moonshine-base-en-quantized-2026-02-27",
    &["encoder_model.ort", "decoder_model_merged.ort", "tokens.txt"], 141_300_566, 400, Kind::MoonshineV2, 3.1);
pub const FAST: VoiceModel = vm("fast", "Fast", "Parakeet 110M. Instant and very accurate. Recommended.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2",
    104_337_827, "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b", "sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8",
    &["model.int8.onnx", "tokens.txt"], 131_662_124, 500, Kind::NemoCtc, 2.7);
pub const MULTI: VoiceModel = vm("multi", "Multilingual", "Parakeet 0.6B Ultra. English plus 24 more European languages, detected automatically; wants 8 GB of RAM or more.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8.tar.bz2",
    487_134_290, "d216b71d7f628b3f2f2a20ee7ead39ff0b075984959eb4bf6ddf8dc8da737c09", "sherpa-onnx-nemo-parakeet-tdt-0.6b-ultra-int8",
    &["encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"], 670_576_835, 1200, Kind::NemoTransducer, 2.0);
pub const BEST: VoiceModel = vm("best", "Best", "Parakeet 0.6B. The most accurate; wants 8 GB of RAM or more.",
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2",
    482_440_461, "6fc4426b54aa549a0019b8a75b8dea59164e71790a37ac56a045ad57f915f714", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
    &["encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"], 661_190_513, 1300, Kind::NemoTransducer, 1.8);

pub const CATALOG: &[VoiceModel] = &[LITE, BALANCED, FAST, MULTI, BEST];

pub fn english_cleanup(model_id: &str) -> bool { model_id != MULTI.id }
pub fn recommended_for_ram_mb(ram_mb: u64) -> &'static VoiceModel {
    if ram_mb >= 8192 { &BEST } else if ram_mb >= 4096 { &FAST } else { &LITE }
}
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

pub fn download(models_dir: &Path, m: &VoiceModel, progress: impl FnMut(u64, u64)) -> Result<(), String> {
    std::fs::create_dir_all(models_dir).map_err(|e| format!("cannot create the models folder: {e}"))?;
    let archive = models_dir.join(format!("{}.tar.bz2.part", m.dir_name));
    let have = resume_offset(std::fs::metadata(&archive).ok().map(|md| md.len()), m.download_bytes);
    let mut req = ureq::get(m.url).timeout(std::time::Duration::from_secs(3600));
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
    for f in m.files { std::fs::rename(dest.join(format!("{f}.part")), dest.join(f)).map_err(|e| e.to_string())?; }
    let _ = std::fs::remove_file(&archive);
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
    find(picked).filter(|m| downloaded(m)).or_else(|| CATALOG.iter().rev().find(|m| downloaded(m)))
}

#[allow(dead_code)]
pub fn release_base() -> &'static str { REL }

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn english_cleanup_is_off_only_for_multilingual() {
        assert!(!english_cleanup(MULTI.id));
        for m in CATALOG.iter().filter(|m| m.id != MULTI.id) { assert!(english_cleanup(m.id), "{}", m.id); }
    }
    #[test] fn every_model_has_a_measured_wer_in_the_same_run() {
        let w = |id: &str| find(id).unwrap().wer_pct.unwrap();
        assert!(w("best") < w("multi") && w("multi") < w("fast") && w("fast") < w("balanced") && w("balanced") < w("lite"));
    }
    #[test] fn catalog_matches_android() {
        assert_eq!((CATALOG.len(), CATALOG.iter().map(|m| m.id).collect::<Vec<_>>()), (5, vec!["lite", "balanced", "fast", "multi", "best"]));
        for m in CATALOG {
            assert!(m.sha256.len() == 64 && m.url.starts_with(REL) && m.url.ends_with(&format!("{}.tar.bz2", m.dir_name)));
            assert!(m.files.contains(&"tokens.txt") && m.download_bytes > 0 && m.disk_bytes > m.download_bytes / 2 && m.ram_mb > 0);
        }
        assert_eq!((find("fast").unwrap().kind, find("best").unwrap().kind, find("lite").unwrap().kind, find("balanced").unwrap().kind, find("multi").unwrap().kind),
            (Kind::NemoCtc, Kind::NemoTransducer, Kind::MoonshineV2, Kind::MoonshineV2, Kind::NemoTransducer));
        assert!(LITE.download_bytes < FAST.download_bytes / 3);
    }
    #[test] fn recommended_model_scales_with_ram() {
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
        let mut tarbuf = Vec::new();
        {
            let mut b = tar::Builder::new(&mut tarbuf);
            for (name, body) in [("encoder_model.ort", "e"), ("decoder_model_merged.ort", "d"), ("tokens.txt", "t"), ("LICENSE", "l")] {
                let data = body.as_bytes();
                let mut h = tar::Header::new_gnu();
                h.set_size(data.len() as u64); h.set_mode(0o644); h.set_cksum();
                b.append_data(&mut h, format!("{}/{}", LITE.dir_name, name), data).unwrap();
            }
            b.finish().unwrap();
        }
        let mut bz = Vec::new();
        { let mut enc = bzip2::write::BzEncoder::new(&mut bz, bzip2::Compression::fast()); enc.write_all(&tarbuf).unwrap(); enc.finish().unwrap(); }
        let dir = std::env::temp_dir().join(format!("hum-unpack-{}", std::process::id()));
        let mut rd: &[u8] = &bz;
        unpack_stream(&mut rd, &dir, &LITE).unwrap();
        assert_eq!(std::fs::read_to_string(dir.join("tokens.txt.part")).unwrap(), "t");
        assert!(!dir.join("LICENSE.part").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }
}
