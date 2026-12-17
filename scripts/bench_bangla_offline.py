"""Offline Bangla candidate screening; no audio/text is published or transmitted."""
import argparse
import ctypes
import errno
import json
from pathlib import Path
import platform
import resource
import socket
import statistics
import sys
import time
import unicodedata


def deny_network():
    # Before any native inference library or thread starts. These processes
    # inherit only already-open terminal streams, no network descriptors.
    lib = ctypes.CDLL("libseccomp.so.2")
    lib.seccomp_init.argtypes = [ctypes.c_uint32]
    lib.seccomp_init.restype = ctypes.c_void_p
    lib.seccomp_syscall_resolve_name.argtypes = [ctypes.c_char_p]
    lib.seccomp_rule_add.argtypes = [
        ctypes.c_void_p, ctypes.c_uint32, ctypes.c_int, ctypes.c_uint,
    ]
    lib.seccomp_load.argtypes = [ctypes.c_void_p]
    lib.seccomp_release.argtypes = [ctypes.c_void_p]
    allow, blocked = 0x7fff0000, 0x00050000 | errno.EPERM
    ctx = lib.seccomp_init(allow)
    if not ctx:
        raise OSError("libseccomp unavailable")
    applied = []
    try:
        for name in ("socket", "socketcall", "socketpair", "connect", "sendto", "sendmsg", "sendmmsg", "io_uring_setup"):
            nr = lib.seccomp_syscall_resolve_name(name.encode())
            if nr < 0:
                continue
            if lib.seccomp_rule_add(ctx, blocked, nr, 0):
                raise OSError(f"Could not block syscall {name}")
            applied.append(name)
        if lib.seccomp_load(ctx):
            raise OSError("Could not enforce no-network system-call filter")
    finally:
        lib.seccomp_release(ctx)
    for family in (socket.AF_INET, socket.AF_INET6):
        try:
            with socket.socket(family, socket.SOCK_STREAM):
                raise RuntimeError("network socket unexpectedly opened")
        except OSError as error:
            if error.errno != errno.EPERM:
                raise
    return applied


DENIED_SYSCALLS = deny_network()
import jiwer
import numpy as np
from rapidfuzz.distance import Levenshtein
import regex
import sherpa_onnx
import soundfile as sf

root = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("model", choices=["humming-fast-en", "bengali-zipformer", "whisper-tiny-int8", "whisper-small-int8"])
parser.add_argument("model_dir", type=Path)
parser.add_argument("--deck", type=Path, required=True)
parser.add_argument("--beam", type=int, choices=[1, 4, 8], default=1)
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
fixtures = args.deck
manifest = json.loads((fixtures / "fixtures.json").read_text())
source_path = fixtures / "source.json"
fixture_source = json.loads(source_path.read_text()) if source_path.exists() else {
    "source": "Google FLEURS bn_in", "revision": "14b46a200cec86ab4cf963c5c0b4661ef343f34a", "license": "CC BY 4.0", "split":"test",
    "purpose": "initial candidate screen; never used for decoding/quantization choice",
}
name, model_dir = args.model, args.model_dir
files = []


def get(file):
    path = model_dir / file
    files.append(path)
    return str(path)


started = time.monotonic()
if name == "humming-fast-en":
    rec = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
        model=get("model.int8.onnx"), tokens=get("tokens.txt"), num_threads=2, provider="cpu",
    )
elif name == "bengali-zipformer":
    rec = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=get("tokens.txt"), encoder=get("encoder.onnx"), decoder=get("decoder.onnx"), joiner=get("joiner.onnx"),
        num_threads=2, sample_rate=16000, feature_dim=80, enable_endpoint_detection=False,
        model_type="zipformer2", provider="cpu",
        decoding_method="greedy_search" if args.beam == 1 else "modified_beam_search", max_active_paths=args.beam,
    )
elif name in {"whisper-tiny-int8", "whisper-small-int8"}:
    variant = "tiny" if name == "whisper-tiny-int8" else "small"
    rec = sherpa_onnx.OfflineRecognizer.from_whisper(
        encoder=get(f"{variant}-encoder.int8.onnx"), decoder=get(f"{variant}-decoder.int8.onnx"),
        tokens=get(f"{variant}-tokens.txt"), language="bn", task="transcribe", num_threads=2, provider="cpu",
    )
else:
    raise ValueError(name)
load_ms = (time.monotonic() - started) * 1000


def decode(pcm):
    s = rec.create_stream()
    if name != "bengali-zipformer":
        s.accept_waveform(16000, pcm)
        rec.decode_stream(s)
        return s.result.text
    for start in range(0, len(pcm), 1600):
        s.accept_waveform(16000, pcm[start : start + 1600])
        while rec.is_ready(s):
            rec.decode_stream(s)
    s.accept_waveform(16000, np.zeros(6400, dtype=np.float32))
    s.input_finished()
    while rec.is_ready(s):
        rec.decode_stream(s)
    return rec.get_result(s)


def normalize(text):
    text = unicodedata.normalize("NFC", text).casefold()
    return " ".join("".join("" if unicodedata.category(c) == "Cf" else " " if unicodedata.category(c).startswith("P") else c
                            for c in text).split())


def clusters(text):
    return regex.findall(r"\X", text.replace(" ", ""))


def bangla(text):
    return bool(regex.search(r"\p{Script=Bengali}", text))


rows = []
first, _ = sf.read(fixtures / manifest[0]["wav"], dtype="float32")
decode(first)
for clip in manifest:
    pcm, sr = sf.read(fixtures / clip["wav"], dtype="float32")
    assert sr == 16000
    rt = time.monotonic()
    hyp = decode(pcm)
    dt = time.monotonic() - rt
    ref, candidate = normalize(clip["reference"]), normalize(hyp)
    if not ref:
        raise RuntimeError("empty reference")
    words = jiwer.process_words(ref, candidate)
    ca, cb = clusters(ref), clusters(candidate)
    # Literal whitespace WER keeps punctuation; normalize both sides only in
    # the other metric. This benchmark doesn't mutate the product's text.
    literal = jiwer.process_words(" ".join(clip["reference"].split()), " ".join(hyp.split()))
    alt = clip.get("reference_bengali_script")
    alternate = jiwer.process_words(normalize(alt), candidate) if alt else None
    rows.append({
        **{k: clip[k] for k in (
            "id", "wav_sha256", "audio_seconds", "source_id", "fetched_asset_sha256", "source_record_hash",
            "speaker_key_hash", "recorded_gender", "source_pcm_sha256",
        ) if k in clip},
        "raw_word_errors": literal.substitutions + literal.deletions + literal.insertions,
        "raw_reference_words": literal.substitutions + literal.deletions + literal.hits,
        "alt_bn_script_word_errors": (alternate.substitutions + alternate.deletions + alternate.insertions) if alternate else 0,
        "alt_bn_script_word_count": (alternate.substitutions + alternate.deletions + alternate.hits) if alternate else 0,
        "reference_words": len(ref.split()), "word_errors": words.substitutions + words.deletions + words.insertions,
        "reference_graphemes": len(ca), "grapheme_errors": Levenshtein.distance(ca, cb),
        "decode_ms": round(dt * 1000, 3), "has_bengali": bangla(hyp), "empty": not bool(candidate),
    })
sumcol = lambda key: sum(r[key] for r in rows)
ms = [r["decode_ms"] for r in rows]
result = {
    "name": name, "conditions": "Linux same host CPU, 2 threads, warm model; no app cleanup, GUI, mic, or device integration",
    "cpu": next((l.split(":",1)[1].strip() for l in Path("/proc/cpuinfo").read_text().splitlines() if l.startswith("model name")), ""),
    "system": platform.platform(), "runtime": "sherpa-onnx 1.13.8",
    "public_fixture": fixture_source,
    "beam": args.beam, "weights_variant": model_dir.name,
    "network_proof": {"ipv4_ipv6_socket_creation_denied": True, "linux_seccomp_denied": DENIED_SYSCALLS},
    "used_model_bytes": {f.name: f.stat().st_size for f in files},
    "load_ms": round(load_ms, 2), "peak_rss_mib": round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024, 2),
    "clips": len(rows), "audio_seconds": round(sumcol("audio_seconds"), 2), "bangla_script_clips": sumcol("has_bengali"),
    "empty_clips": sumcol("empty"), "reference_words": sumcol("reference_words"), "word_errors": sumcol("word_errors"),
    "raw_whitespace_word_error_rate_pct": round(100 * sumcol("raw_word_errors") / sumcol("raw_reference_words"), 3),
    "alternative_bengali_script_word_error_rate_pct": round(100 * sumcol("alt_bn_script_word_errors") / sumcol("alt_bn_script_word_count"), 3) if sumcol("alt_bn_script_word_count") else None,
    "word_error_rate_pct": round(100 * sumcol("word_errors") / sumcol("reference_words"), 3),
    "grapheme_cluster_error_rate_pct": round(100 * sumcol("grapheme_errors") / sumcol("reference_graphemes"), 3),
    "p50_processing_ms": round(statistics.median(ms), 2), "p95_processing_ms": round(float(np.percentile(ms, 95)), 2),
    "rtf": round(sum(ms)/1000/sumcol("audio_seconds"), 4), "clip_manifest_and_scores": rows,
}
with args.output.open("x", encoding="utf-8") as handle:
    json.dump(result, handle, ensure_ascii=False, indent=2)
    handle.write("\n")
print(json.dumps({k: v for k, v in result.items() if k != "clip_manifest_and_scores"}, ensure_ascii=False, indent=2))
