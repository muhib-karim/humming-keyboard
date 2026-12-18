"""Offline paired desktop-capture DSP replay on LibriSpeech test-clean."""
from collections import defaultdict
import argparse
import hashlib
from hashlib import sha256
import io
import json
from pathlib import Path, PurePosixPath
import os
import platform
import re
import statistics
import shutil
import subprocess
import tarfile
import time
from tempfile import TemporaryDirectory

import jiwer
import numpy as np
import sherpa_onnx
import soundfile as sf


def clip_selection(archive, speakers=4, each=6):
    collected = []
    seen = set()
    data = {}
    # Pick earliest complete chapters of four distinct speakers in archive
    # order, then lowest six IDs at most 25 s in each. The manifest records
    # bytes and reference so another run can check the exact matched inputs.
    with tarfile.open(archive, mode="r|gz") as tar:
        for member in tar:
            p = PurePosixPath(member.name)
            if len(p.parts) != 5 or not member.isfile() or p.parts[2] in seen:
                continue
            speaker, chapter = p.parts[2:4]
            if p.suffix == ".flac":
                data[p.stem] = tar.extractfile(member).read()
            elif p.name.endswith(".trans.txt"):
                chosen = []
                lines = sorted(tar.extractfile(member).read().decode().strip().splitlines())
                for line in lines:
                    uid, ref = line.split(" ", 1)
                    encoded = data.pop(uid, b"")
                    if not encoded:
                        continue
                    samples, sr = sf.read(io.BytesIO(encoded), dtype="float32")
                    if sr != 16000 or samples.ndim != 1 or not 1 <= len(samples) / sr <= 25:
                        continue
                    chosen.append((uid, ref, samples, sha256(encoded).hexdigest(), speaker, chapter))
                    if len(chosen) == each:
                        break
                if len(chosen) == each:
                    seen.add(speaker)
                    collected.extend(chosen)
                    if len(seen) == speakers:
                        return collected
                for line in lines:
                    data.pop(line.split(" ", 1)[0], None)
    raise RuntimeError("Archive did not contain enough complete labeled chapters")


def invoke_prep(program, option, data):
    return subprocess.check_output([program, option], input=np.asarray(data, dtype="<f4").tobytes())


def pcm(program, option, data):
    return np.frombuffer(invoke_prep(program, option, data), dtype="<f4")


def normalize(text):
    return " ".join(re.sub(r"[^a-z' ]", " ", text.lower().replace("-", " ")).split())


def fast_decode(model, data):
    stream = model.create_stream()
    stream.accept_waveform(16000, data)
    model.decode_stream(stream)
    return stream.result.text


def main(archive, model_dir, prep):
    clips = clip_selection(archive)
    start = time.monotonic()
    model = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
        model=str(model_dir / "model.int8.onnx"), tokens=str(model_dir / "tokens.txt"),
        num_threads=2, provider="cpu",
    )
    load_ms = round((time.monotonic() - start) * 1000, 1)
    fast_decode(model, clips[0][2])  # not timed; one identical warm-up for both paths
    rows = []
    for index, (uid, reference, samples, byte_hash, speaker, chapter) in enumerate(clips):
        source = pcm(prep, "upsample", samples)
        scale = 0.75 / max(0.75, float(np.max(np.abs(source))))
        source = np.asarray(source * scale, dtype=np.float32)
        t = np.arange(source.size, dtype=np.float64) / 48000
        rms = float(np.sqrt(np.mean(source ** 2)))
        for condition, freq in [("clean_48k", 0), ("synthetic_14khz_0db_snr", 14000), ("synthetic_55hz_0db_snr", 55)]:
            input_48k = source
            if freq:
                noise = np.sin(2 * np.pi * freq * t)
                noise *= rms / np.sqrt(np.mean(noise ** 2))
                combined = source + noise
                # Common normalization to prevent input clipping without changing SNR.
                input_48k = np.asarray(combined / max(1.0, float(np.max(np.abs(combined)))), dtype=np.float32)
            variants = ["baseline", "current"] if (index + (freq == 55)) % 2 == 0 else ["current", "baseline"]
            for variant in variants:
                filtered = pcm(prep, variant, input_48k)
                assert filtered.size == samples.size, (uid, variant, filtered.size, samples.size)
                speech = invoke_prep(prep, "has-speech", filtered) == b"true"
                start = time.monotonic()
                text = fast_decode(model, filtered) if speech else ""
                dt = time.monotonic() - start if speech else None
                rows.append({
                    "clip": uid, "speaker": speaker, "chapter": chapter, "flac_sha256": byte_hash,
                    "condition": condition, "variant": variant, "audio_seconds": samples.size / 16000,
                    "reference": reference, "transcript": text, "speech_detected": speech,
                    "decode_ms": None if dt is None else round(dt * 1000, 3),
                })
        print(f"decoded {index + 1}/{len(clips)}", flush=True)
    summary = defaultdict(dict)
    for condition in sorted({x["condition"] for x in rows}):
        for variant in ["baseline", "current"]:
            group = [r for r in rows if r["condition"] == condition and r["variant"] == variant]
            result = jiwer.process_words([normalize(r["reference"]) for r in group],
                                         [normalize(r["transcript"]) for r in group])
            times = [r["decode_ms"] for r in group if r["decode_ms"] is not None]
            summary[condition][variant] = {
                "clips": len(group), "duration_s": round(sum(r["audio_seconds"] for r in group), 3),
                "ref_words": result.hits + result.substitutions + result.deletions,
                "substitutions": result.substitutions, "insertions": result.insertions,
                "deletions": result.deletions, "wer_pct": round(100 * result.wer, 3),
                "decode_ms_p50": round(statistics.median(times), 2) if times else None,
                "decode_ms_p95": round(float(np.percentile(times, 95)), 2) if times else None,
                "vad_skips": sum(not r["speech_detected"] for r in group),
            }
    hw = platform.platform()
    cpuinfo = Path("/proc/cpuinfo")
    cpu = next((v.split(":", 1)[1].strip() for v in cpuinfo.read_text().splitlines()
                if v.startswith("model name")), platform.processor()) if cpuinfo.is_file() else platform.processor()
    execution = {
        "benchmark": "paired live desktop capture frontend; headless ASR, not finished app",
        "baseline": "legacy desktop Down16 linear at 48k→16k, no high pass",
        "current": "desktop SincResampler at 48k→16k + 80 Hz high pass; optional suppression off",
        "common": "same desktop VAD and pinned Fast Parakeet 110M model, sherpa-onnx 1.13.8, CPU, 2 threads; no cleanup",
        "model_archive_sha256": "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b",
        "fixture": "OpenSLR LibriSpeech test-clean; 6 utterances per speaker, 4 distinct speakers, first complete chapters in official archive order",
        "input": "common resampling to simulated 48 kHz capture; extra high tone or rumble only in labeled synthetic scenarios",
        "timing": "in-memory warm model decode only, alternating path order; excludes audio IO, DSP subprocess, VAD, application and paste",
        "host": {"platform": hw, "cpu": cpu, "python": platform.python_version(), "load_ms": load_ms},
        "conditions": summary,
        "manifest": [{"clip": uid, "speaker": sp, "chapter": ch, "flac_sha256": digest}
                     for uid, _, _, digest, sp, ch in clips],
    }
    return execution


def git_text(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args], text=True,
                                   env=os.environ | {"GIT_NO_LAZY_FETCH": "1"})


def verified_model(archive, out):
    expected = "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b"
    with archive.open("rb") as data:
        actual = hashlib.file_digest(data, "sha256").hexdigest()
    if actual != expected:
        raise ValueError(f"Unexpected Fast model SHA-256: {actual}")
    model = out / "model"
    model.mkdir()
    need = {"model.int8.onnx", "tokens.txt"}
    with tarfile.open(archive, mode="r:bz2") as tar:
        for member in tar:
            name = PurePosixPath(member.name).name
            if name in need and member.isfile():
                with (model / name).open("wb") as dst:
                    shutil.copyfileobj(tar.extractfile(member), dst)
                need.remove(name)
                if not need:
                    return model
    raise ValueError(f"Model archive missing {sorted(need)}")


def build_prep(root, baseline, current, temp):
    # Use exact committed audio implementations, not Python equivalents or
    # more recent unstaged edits to the source being benchmarked.
    for commit in (baseline, current):
        models = git_text(root, "show", f"{commit}:desktop/src-tauri/src/models.rs")
        if "17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b" not in models:
            raise ValueError(f"{commit} does not pin the Fast model this harness uses")
    old = git_text(root, "show", f"{baseline}:desktop/src-tauri/src/audio.rs")
    legacy = re.search(r"^struct Down16 \{.*?(?=^fn to_mono)", old, flags=re.M | re.S)
    if not legacy:
        raise ValueError("Baseline must contain the original unfiltered desktop Down16 implementation")
    (temp / "baseline_capture.rs").write_text(legacy[0], encoding="utf-8")
    (temp / "current_dsp.rs").write_text(git_text(root, "show", f"{current}:core/src/dsp.rs"), encoding="utf-8")
    vad = git_text(root, "show", f"{current}:core/src/vad.rs")
    # Serialization attributes only; leave numeric processing untouched.
    vad = vad.replace(", serde::Serialize, serde::Deserialize", "")
    vad = vad.replace('#[cfg_attr(feature = "ffi", derive(uniffi::Record))]\n', "")
    (temp / "common_vad.rs").write_text(vad, encoding="utf-8")
    shutil.copyfile(Path(__file__).with_name("paired_desktop_capture.rs"), temp / "prep.rs")
    exe = temp / "paired-prep"
    subprocess.run(["rustc", "--edition=2021", "-O", str(temp / "prep.rs"), "-o", str(exe)], check=True)
    return str(exe)


def cli():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--librispeech-archive", type=Path, required=True)
    parser.add_argument("--model-archive", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True, help="new JSON aggregate and public fixture manifest")
    parser.add_argument("--baseline", default="v2.0.0", help="Git ref with legacy Down16 desktop capture")
    parser.add_argument("--candidate", default="HEAD", help="Git ref with streaming sinc capture")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]

    def pin(ref):
        return git_text(root, "rev-parse", "--verify", "--end-of-options", f"{ref}^{{commit}}").strip()

    baseline, candidate = pin(args.baseline), pin(args.candidate)
    with TemporaryDirectory(prefix="humming-paired-") as folder:
        temp = Path(folder)
        model = verified_model(args.model_archive, temp)
        prep = build_prep(root, baseline, candidate, temp)
        execution = main(args.librispeech_archive, model, prep)
    execution["revisions"] = {"baseline": baseline, "candidate": candidate}
    # Do not overwrite earlier scores or write any transcript to disk.
    with args.output.open("x", encoding="utf-8") as handle:
        json.dump(execution, handle, indent=2, sort_keys=True)
        handle.write("\n")
    print(json.dumps(execution["conditions"], indent=2, sort_keys=True))


if __name__ == "__main__":
    cli()
