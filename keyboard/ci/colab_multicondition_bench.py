#!/usr/bin/env python3
"""Colab GPU real-world multi-condition speech benchmark: Humming (sherpa-onnx) vs faster-whisper.

Benchmarks 4 real audio conditions with isolated per-model subprocesses so peak RSS RAM and GPU VRAM
are measured honestly per model without cross-model memory pollution:
  1. clean: LibriSpeech test-clean (OpenSLR 12, CC BY 4.0)
  2. test_other, noisy_10db, noisy_5db: LibriSpeech test-other + seeded babble/office noise at 10 dB & 5 dB SNR
  3. whisper_minus30db_raw & whisper_minus30db_humming_gain: test-clean attenuated to -30 dBFS RMS,
     comparing raw vs Humming's Whisper Mode (-54 dB VAD + apply_whisper_gain)
  4. tech_dev_vocab: 20 developer/technical prompts synthesized via neural TTS (clearly tagged in output)

Usage:
  python3 keyboard/ci/colab_multicondition_bench.py \
      --models-dir /content/models \
      --librispeech-dir /content/LibriSpeech \
      --out docs/bench/v2-colab-multicondition-wer.json \
      --n-clean 50 --n-other 50
"""
import argparse
import asyncio
import datetime
import glob
import json
import math
import os
import platform
import re
import resource
import site
import statistics
import subprocess
import sys
import time

import jiwer
import numpy as np
import soundfile as sf

SAMPLE_RATE = 16_000

HUMMING_MODELS = {
    "humming_lite": ("Humming Lite (Moonshine v2 tiny int8, CPU)", "sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27"),
    "humming_fast": ("Humming Fast (Parakeet TDT-CTC 110M int8, CPU)", "sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8"),
    "humming_best": ("Humming Best (Parakeet TDT 0.6B v2 int8, CPU)", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"),
    "humming_multi": ("Humming Multi (Parakeet TDT 0.6B v3 int8, CPU)", "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"),
}

WHISPER_MODELS = {
    "faster_whisper_base_en_cpu": ("faster-whisper base.en (CPU int8, Handy/Superwhisper baseline)", "base.en", "cpu", "int8"),
    "faster_whisper_small_en_cpu": ("faster-whisper small.en (CPU int8, Handy/Superwhisper baseline)", "small.en", "cpu", "int8"),
    "faster_whisper_small_en_gpu": ("faster-whisper small.en (CUDA float16)", "small.en", "cuda", "float16"),
    "faster_whisper_large_v3_turbo_gpu": ("faster-whisper large-v3-turbo (CUDA float16)", "large-v3-turbo", "cuda", "float16"),
}

TECH_PROMPTS = [
    ("dev_01", "Deploy the Kubernetes cluster with Helm and verify the ingress controller."),
    ("dev_02", "Run cargo test with no default features in the Rust workspace."),
    ("dev_03", "Migrate the PostgreSQL schema and add an index on user email."),
    ("dev_04", "Compile the WebAssembly module with fat link time optimization."),
    ("dev_05", "Configure TypeScript strict mode and bundle the frontend with Vite."),
    ("dev_06", "Start the local JSON RPC server for MCP tool discovery."),
    ("dev_07", "Authenticate the request using an OAuth2 bearer token header."),
    ("dev_08", "Update the GraphQL resolver to paginate meetings and transcripts."),
    ("dev_09", "Trigger the GitHub Actions workflow on pull requests to main."),
    ("dev_10", "Profile PyTorch inference latency on CUDA with float16 precision."),
    ("dev_11", "Stream mono sixteen kilohertz PCM audio over WebRTC data channels."),
    ("dev_12", "Define the gRPC protobuf service for low latency transcription."),
    ("dev_13", "Launch the containers using Docker Compose and inspect the health check."),
    ("dev_14", "Style the responsive settings drawer using Tailwind CSS utilities."),
    ("dev_15", "Fix the Rust borrow checker lifetime error in the audio callback."),
    ("dev_16", "Verify the SHA two fifty six checksum before unpacking the tar archive."),
    ("dev_17", "Enable Whisper Mode with a minus fifty four decibel voice threshold."),
    ("dev_18", "Load the Parakeet transducer model through sherpa onnx runtime."),
    ("dev_19", "Check the Android emulator cold start time and process memory."),
    ("dev_20", "Use SQLite write ahead logging for local dictation history storage."),
]


def norm(t):
    t = t.lower()
    t = t.replace("-", " ").replace(".", " ").replace("/", " ").replace("_", " ")
    t = re.sub(r"[^a-z0-9' ]", " ", t)
    return re.sub(r"\s+", " ", t).strip()


def librispeech_utterances(root, split, n):
    items = []
    for trans in sorted(glob.glob(os.path.join(root, split, "*", "*", "*.trans.txt"))):
        d = os.path.dirname(trans)
        with open(trans, encoding="utf-8") as f:
            for line in f:
                uid, text = line.strip().split(" ", 1)
                items.append((uid, os.path.join(d, uid + ".flac"), text))
    items.sort()
    return items[:n]


def apply_whisper_gain(samples):
    """Exact port of desktop/src-tauri/src/audio.rs::apply_whisper_gain."""
    if len(samples) == 0:
        return samples
    rms = float(np.sqrt(np.mean(samples.astype(np.float64) ** 2)))
    if rms < 1e-4:
        return samples
    gain = min(max(0.08 / rms, 1.0), 4.5)
    if gain <= 1.05:
        return samples
    return np.clip(samples * gain, -0.95, 0.95).astype(np.float32)


def vad_passes(samples, sr, threshold_db, frame_ms=30, min_speech_ms=150):
    """Exact port of core/src/vad.rs energy threshold check."""
    if len(samples) == 0:
        return False
    frame = max(1, int(sr * frame_ms / 1000))
    min_len = int(sr * min_speech_ms / 1000)
    rms_thresh = max(0.0, (10.0 ** (threshold_db / 20.0)) - 1e-10)
    power_thresh = rms_thresh * rms_thresh
    run = 0
    for i in range(0, len(samples), frame):
        chunk = samples[i:i + frame]
        if float(np.mean(chunk ** 2)) > power_thresh:
            run += len(chunk)
            if run >= min_len:
                return True
        else:
            run = 0
    return False


def mix_babble_noise(clean_samples, pool_clips, snr_db, rng):
    """Build deterministic multi-talker babble + pink office floor and mix at exact RMS SNR."""
    n = len(clean_samples)
    babble = np.zeros(n, dtype=np.float64)
    for _ in range(4):
        src = pool_clips[int(rng.integers(0, len(pool_clips)))]
        if len(src) == 0:
            continue
        offset = int(rng.integers(0, len(src)))
        tiled = np.resize(np.roll(src, offset), n).astype(np.float64)
        babble += tiled * float(rng.uniform(0.6, 1.0))
    # Subtle stationary office floor (filtered white noise)
    white = rng.standard_normal(n)
    b_filt = np.convolve(white, np.ones(8) / 8.0, mode="same")
    noise = babble + 0.15 * b_filt
    sig_rms = float(np.sqrt(np.mean(clean_samples.astype(np.float64) ** 2))) + 1e-9
    noise_rms = float(np.sqrt(np.mean(noise ** 2))) + 1e-9
    target_noise_rms = sig_rms / (10.0 ** (snr_db / 20.0))
    mixed = clean_samples.astype(np.float64) + noise * (target_noise_rms / noise_rms)
    peak = float(np.max(np.abs(mixed)))
    if peak > 0.98:
        mixed = mixed * (0.98 / peak)
    return mixed.astype(np.float32)


def attenuate_to_dbfs(samples, target_dbfs=-30.0):
    rms = float(np.sqrt(np.mean(samples.astype(np.float64) ** 2))) + 1e-9
    target_rms = 10.0 ** (target_dbfs / 20.0)
    scaled = samples.astype(np.float64) * (target_rms / rms)
    return np.clip(scaled, -0.98, 0.98).astype(np.float32)


def resample_linear_16k(samples, sr):
    if samples.ndim > 1:
        samples = np.mean(samples, axis=1)
    if sr == SAMPLE_RATE or len(samples) == 0:
        return samples.astype(np.float32)
    ratio = sr / float(SAMPLE_RATE)
    n = int(len(samples) / ratio)
    idx = np.arange(n, dtype=np.float64) * ratio
    j = np.minimum(np.floor(idx).astype(np.int64), len(samples) - 1)
    j1 = np.minimum(j + 1, len(samples) - 1)
    f = (idx - j).astype(np.float32)
    return (samples[j] + (samples[j1] - samples[j]) * f).astype(np.float32)


def synthesize_tech_vocab(out_dir):
    os.makedirs(out_dir, exist_ok=True)
    items = []
    # Prefer neural Edge TTS (en-US-GuyNeural) -> convert mp3 to 16kHz mono wav via ffmpeg
    async def _gen_edge(uid, text, mp3_path):
        import edge_tts
        comm = edge_tts.Communicate(text, "en-US-GuyNeural")
        await comm.save(mp3_path)

    for uid, text in TECH_PROMPTS:
        wav_path = os.path.join(out_dir, f"{uid}.wav")
        if not os.path.isfile(wav_path):
            mp3_path = os.path.join(out_dir, f"{uid}.mp3")
            try:
                asyncio.run(_gen_edge(uid, text, mp3_path))
            except Exception:
                from gtts import gTTS
                gTTS(text=text, lang="en").save(mp3_path)
            subprocess.run(
                ["ffmpeg", "-y", "-loglevel", "error", "-i", mp3_path, "-ar", "16000", "-ac", "1", wav_path],
                check=True,
            )
            os.remove(mp3_path)
        items.append((uid, wav_path, text))
    return items


def prepare_suites(librispeech_dir, suite_dir, n_clean, n_other):
    manifest_path = os.path.join(suite_dir, "manifest.json")
    if os.path.isfile(manifest_path):
        with open(manifest_path, encoding="utf-8") as f:
            return json.load(f)

    os.makedirs(suite_dir, exist_ok=True)
    clean_items = librispeech_utterances(librispeech_dir, "test-clean", n_clean)
    other_items = librispeech_utterances(librispeech_dir, "test-other", n_other)

    # Load test-other waveforms to form a deterministic babble pool.
    other_waves = []
    for uid, path, text in other_items:
        w, sr = sf.read(path, dtype="float32")
        other_waves.append((uid, resample_linear_16k(w, sr), text))

    rng = np.random.default_rng(20261216)
    pool = [w for _, w, _ in other_waves]

    suites = {
        "clean": {"source": "LibriSpeech test-clean (OpenSLR 12, CC BY 4.0)", "items": []},
        "test_other": {"source": "LibriSpeech test-other (OpenSLR 12, CC BY 4.0)", "items": []},
        "noisy_10db": {"source": "LibriSpeech test-other + seeded 4-talker babble & office floor (10 dB SNR)", "items": []},
        "noisy_5db": {"source": "LibriSpeech test-other + seeded 4-talker babble & office floor (5 dB SNR)", "items": []},
        "whisper_minus30db_raw": {"source": "LibriSpeech test-clean attenuated to -30 dBFS RMS (raw)", "items": []},
        "whisper_minus30db_humming_gain": {"source": "LibriSpeech test-clean attenuated to -30 dBFS RMS + Humming apply_whisper_gain", "items": []},
        "tech_dev_vocab": {"source": "synthetic_neural_tts_dev_vocab (edge-tts en-US-GuyNeural, 16 kHz mono WAV)", "items": []},
    }

    for cond in suites:
        os.makedirs(os.path.join(suite_dir, cond), exist_ok=True)

    for idx, (uid, path, text) in enumerate(clean_items):
        w, sr = sf.read(path, dtype="float32")
        w16 = resample_linear_16k(w, sr)
        c_path = os.path.join(suite_dir, "clean", f"{uid}.wav")
        sf.write(c_path, w16, SAMPLE_RATE, subtype="PCM_16")
        suites["clean"]["items"].append({"id": uid, "wav": c_path, "text": text})
        if idx < min(30, len(clean_items)):
            quiet = attenuate_to_dbfs(w16, -30.0)
            q_path = os.path.join(suite_dir, "whisper_minus30db_raw", f"{uid}.wav")
            sf.write(q_path, quiet, SAMPLE_RATE, subtype="PCM_16")
            suites["whisper_minus30db_raw"]["items"].append({
                "id": uid,
                "wav": q_path,
                "text": text,
                "vad_default_pass": vad_passes(quiet, SAMPLE_RATE, -40.0, 30, 150),
                "vad_whisper_pass": vad_passes(quiet, SAMPLE_RATE, -54.0, 30, 90),
            })

            boosted = apply_whisper_gain(quiet)
            b_path = os.path.join(suite_dir, "whisper_minus30db_humming_gain", f"{uid}.wav")
            sf.write(b_path, boosted, SAMPLE_RATE, subtype="PCM_16")
            suites["whisper_minus30db_humming_gain"]["items"].append({
                "id": uid,
                "wav": b_path,
                "text": text,
                "vad_default_pass": vad_passes(boosted, SAMPLE_RATE, -40.0, 30, 150),
                "vad_whisper_pass": vad_passes(boosted, SAMPLE_RATE, -54.0, 30, 90),
            })

    for uid, w16, text in other_waves:
        o_path = os.path.join(suite_dir, "test_other", f"{uid}.wav")
        sf.write(o_path, w16, SAMPLE_RATE, subtype="PCM_16")
        suites["test_other"]["items"].append({"id": uid, "wav": o_path, "text": text})

        n10 = mix_babble_noise(w16, pool, 10.0, rng)
        n10_path = os.path.join(suite_dir, "noisy_10db", f"{uid}.wav")
        sf.write(n10_path, n10, SAMPLE_RATE, subtype="PCM_16")
        suites["noisy_10db"]["items"].append({"id": uid, "wav": n10_path, "text": text})

        n5 = mix_babble_noise(w16, pool, 5.0, rng)
        n5_path = os.path.join(suite_dir, "noisy_5db", f"{uid}.wav")
        sf.write(n5_path, n5, SAMPLE_RATE, subtype="PCM_16")
        suites["noisy_5db"]["items"].append({"id": uid, "wav": n5_path, "text": text})

    for uid, wav_path, text in synthesize_tech_vocab(os.path.join(suite_dir, "tech_dev_vocab")):
        suites["tech_dev_vocab"]["items"].append({"id": uid, "wav": wav_path, "text": text})

    with open(manifest_path, "w", encoding="utf-8") as f:
        json.dump(suites, f, indent=2)
    return suites


def peak_rss_mb():
    try:
        with open("/proc/self/status", encoding="utf-8") as f:
            for line in f:
                if line.startswith("VmHWM:"):
                    kb = int(line.split()[1])
                    return round(kb / 1024.0, 1)
    except OSError:
        pass
    return round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0, 1)


def sherpa_windows(samples, sr, max_s):
    out, start, mx, fr = [], 0, int(max_s * sr), sr // 20
    while len(samples) - start > mx:
        lo, hi = start + mx * 2 // 3, start + mx
        e = [float(np.sum(samples[i:i + fr] ** 2)) for i in range(lo, hi - fr + 1, fr)]
        cut = lo + int(np.argmin(e)) * fr + fr // 2
        out.append(samples[start:cut])
        start = cut
    out.append(samples[start:])
    return out


def make_sherpa_recognizer(model_key, model_dir):
    import sherpa_onnx
    if model_key == "humming_lite":
        return sherpa_onnx.OfflineRecognizer.from_moonshine_v2(
            encoder=os.path.join(model_dir, "encoder_model.ort"),
            decoder=os.path.join(model_dir, "decoder_model_merged.ort"),
            tokens=os.path.join(model_dir, "tokens.txt"),
            num_threads=2,
        )
    if model_key == "humming_fast":
        return sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
            model=os.path.join(model_dir, "model.int8.onnx"),
            tokens=os.path.join(model_dir, "tokens.txt"),
            num_threads=2,
        )
    return sherpa_onnx.OfflineRecognizer.from_transducer(
        encoder=os.path.join(model_dir, "encoder.int8.onnx"),
        decoder=os.path.join(model_dir, "decoder.int8.onnx"),
        joiner=os.path.join(model_dir, "joiner.int8.onnx"),
        tokens=os.path.join(model_dir, "tokens.txt"),
        num_threads=2,
        model_type="nemo_transducer",
    )


def run_worker(model_key, models_dir, suites):
    gpu_vram_mb = None
    t_load = time.perf_counter()

    if model_key in HUMMING_MODELS:
        label, dirname = HUMMING_MODELS[model_key]
        rec = make_sherpa_recognizer(model_key, os.path.join(models_dir, dirname))
        load_s = round(time.perf_counter() - t_load, 2)
        max_win = 8 if model_key == "humming_lite" else 25

        def transcribe(samples, sr):
            parts = []
            for chunk in sherpa_windows(samples, sr, max_win):
                s = rec.create_stream()
                s.accept_waveform(sr, chunk)
                rec.decode_stream(s)
                parts.append(s.result.text.strip())
            return " ".join(p for p in parts if p)
    else:
        from faster_whisper import WhisperModel
        label, model_size, device, compute_type = WHISPER_MODELS[model_key]
        kwargs = {"device": device, "compute_type": compute_type}
        if device == "cpu":
            kwargs["cpu_threads"] = 2
        fw = WhisperModel(model_size, **kwargs)
        # Warm up 1 s silence so model load/CUDA kernels don't skew utterance 0 latency.
        segs, _ = fw.transcribe(np.zeros(SAMPLE_RATE, dtype=np.float32), language="en", beam_size=1)
        list(segs)
        load_s = round(time.perf_counter() - t_load, 2)

        def transcribe(samples, sr):
            segs, _ = fw.transcribe(samples, language="en", beam_size=1, vad_filter=False)
            return " ".join(seg.text.strip() for seg in segs if seg.text.strip())

    results = {}
    for cond, info in suites.items():
        items = info["items"]
        refs, hyps, lats, audio_s = [], [], [], 0.0
        for item in items:
            samples, sr = sf.read(item["wav"], dtype="float32")
            t1 = time.perf_counter()
            hyp = transcribe(samples, sr)
            lats.append(time.perf_counter() - t1)
            audio_s += len(samples) / float(sr)
            refs.append(norm(item["text"]))
            hyps.append(norm(hyp))

        sorted_lats = sorted(lats)
        p95_idx = min(len(sorted_lats) - 1, int(math.ceil(0.95 * len(sorted_lats))) - 1)
        entry = {
            "n": len(items),
            "wer_pct": round(100.0 * jiwer.wer(refs, hyps), 2),
            "rtf": round(sum(lats) / audio_s, 4) if audio_s > 0 else 0.0,
            "median_latency_ms": round(1000.0 * statistics.median(lats), 1),
            "p95_latency_ms": round(1000.0 * sorted_lats[p95_idx], 1),
            "mean_audio_s": round(audio_s / len(items), 2),
            "total_audio_s": round(audio_s, 1),
        }
        if "vad_default_pass" in items[0]:
            entry["vad_default_minus40db_pass"] = sum(1 for x in items if x["vad_default_pass"])
            entry["vad_whisper_minus54db_pass"] = sum(1 for x in items if x["vad_whisper_pass"])
        results[cond] = entry
        print(f"  [{model_key}] {cond}: WER={entry['wer_pct']}% RTF={entry['rtf']} med={entry['median_latency_ms']}ms", flush=True)

    if model_key.endswith("_gpu"):
        try:
            out = subprocess.check_output(
                ["nvidia-smi", "--query-gpu=memory.used", "--format=csv,noheader,nounits"],
                text=True,
            ).strip()
            if out:
                gpu_vram_mb = int(out.splitlines()[0].strip())
        except Exception:
            pass

    return {
        "label": label,
        "load_s": load_s,
        "peak_rss_mb": peak_rss_mb(),
        "gpu_vram_mb": gpu_vram_mb,
        "conditions": results,
    }


def nvidia_ld_library_path():
    paths = []
    for sp in site.getsitepackages() + [site.getusersitepackages()]:
        for sub in glob.glob(os.path.join(sp, "nvidia", "*", "lib")):
            if os.path.isdir(sub):
                paths.append(sub)
    existing = os.environ.get("LD_LIBRARY_PATH", "")
    if existing:
        paths.append(existing)
    return ":".join(dict.fromkeys(paths))


def hardware_metadata():
    cpu = platform.processor() or platform.machine()
    try:
        with open("/proc/cpuinfo", encoding="utf-8") as f:
            for line in f:
                if line.lower().startswith("model name"):
                    cpu = line.split(":", 1)[1].strip()
                    break
    except OSError:
        pass
    gpu = None
    try:
        gpu = subprocess.check_output(
            ["nvidia-smi", "--query-gpu=name,memory.total", "--format=csv,noheader"],
            text=True,
        ).strip()
    except Exception:
        pass
    return {"os": f"{platform.system()} {platform.release()}", "arch": platform.machine(), "cpu": cpu, "gpu": gpu}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models-dir", required=True)
    ap.add_argument("--librispeech-dir", required=True)
    ap.add_argument("--suite-dir", default="/content/bench_suites")
    ap.add_argument("--out", required=True)
    ap.add_argument("--n-clean", type=int, default=50)
    ap.add_argument("--n-other", type=int, default=50)
    ap.add_argument("--worker-model", help="Internal: run single model in isolated subprocess")
    ap.add_argument("--worker-out", help="Internal: write worker JSON result here")
    args = ap.parse_args()

    suites = prepare_suites(args.librispeech_dir, args.suite_dir, args.n_clean, args.n_other)

    if args.worker_model:
        res = run_worker(args.worker_model, args.models_dir, suites)
        with open(args.worker_out, "w", encoding="utf-8") as f:
            json.dump(res, f, indent=2)
        return

    all_keys = [k for k, (_, d) in HUMMING_MODELS.items() if os.path.isdir(os.path.join(args.models_dir, d))]
    all_keys.extend(WHISPER_MODELS.keys())

    env = os.environ.copy()
    ld_path = nvidia_ld_library_path()
    if ld_path:
        env["LD_LIBRARY_PATH"] = ld_path

    models_report = {}
    for key in all_keys:
        if key.endswith("_gpu"):
            try:
                subprocess.check_call(["nvidia-smi"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            except Exception:
                print(f"Skipping {key}: no CUDA GPU detected", flush=True)
                continue
        worker_out = os.path.join(args.suite_dir, f"worker_{key}.json")
        cmd = [
            sys.executable, __file__,
            "--models-dir", args.models_dir,
            "--librispeech-dir", args.librispeech_dir,
            "--suite-dir", args.suite_dir,
            "--out", args.out,
            "--n-clean", str(args.n_clean),
            "--n-other", str(args.n_other),
            "--worker-model", key,
            "--worker-out", worker_out,
        ]
        print(f"Running isolated benchmark worker: {key}", flush=True)
        subprocess.run(cmd, env=env, check=True)
        with open(worker_out, encoding="utf-8") as f:
            models_report[key] = json.load(f)

    report = {
        "benchmark": "v2-colab-multicondition-wer",
        "date_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "hardware": hardware_metadata(),
        "conditions": {
            k: {"source": v["source"], "n": len(v["items"])}
            for k, v in suites.items()
        },
        "models": models_report,
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(report, f, indent=2)
    print(f"Saved multi-condition benchmark report to {args.out}", flush=True)


if __name__ == "__main__":
    main()
