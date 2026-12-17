# Paired desktop capture replay

This measures whether the audio conditioning changes between tagged
[`v2.0.0`](https://github.com/muhib-karim/humming-keyboard/tree/v2.0.0) and
[`6164a27`](https://github.com/muhib-karim/humming-keyboard/tree/6164a27795750571dfe42ce91757483e95003cb6)
also change the words recognized. It is **not** a comparison between the
finished desktop apps, a physical microphone test, or evidence about peers.

## Recorded results

24 LibriSpeech clips, four speakers, 228.14 s and 652 reference words in each
condition. Same CPU, Fast Parakeet 110M model (same SHA-256-checked archive on
both revisions), sherpa-onnx 1.13.8 with two threads, default energy VAD, no
text cleanup or network processing. The capture input is simulated by
resampling the same 16 kHz public speech to 48 kHz. The candidate's optional
noise suppressor is off. The last two rows add a single explicitly synthetic
tone at clip-level 0 dB SNR.

| Condition | v2.0.0 capture | Current capture | Word errors |
|---|---:|---:|---:|
| Clean speech | 2.607% WER | 2.607% WER | 17 → 17 |
| Synthetic 14 kHz interference | 2.454% | 2.454% | 16 → 16 |
| Synthetic 55 Hz hum | 2.914% | 2.761% | 19 → 18 |

Clean and high-tone word-error counts were unchanged; the one fewer error
under simulated hum is not enough to claim a general accuracy improvement.
Aggregate warm model decode times exclude capture, DSP, app startup,
cleanup, and paste; do not treat them as user-facing latency. See
[raw aggregates and exact clip hashes](bench/paired-desktop-6164a27.json).

## Reproduce offline after downloading fixtures

1. Obtain the official [LibriSpeech test-clean archive](https://www.openslr.org/12/)
   (OpenSLR 12; Vassil Panayotov, Guoguo Chen, Daniel Povey, and Sanjeev
   Khudanpur; CC BY 4.0). No audio, reference text or model weights are
   stored in this repository for the replay.
2. Obtain the
   [Fast Parakeet archive](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2).
   The script rejects it unless the SHA-256 equals
   `17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b`.
3. Use a clone with both source revisions and their blobs available locally
   (`git fetch --tags` if the tag is absent). With Python 3.12 and Rust 1.100.1:

   ```sh
   python -m venv .venv
   . .venv/bin/activate
   python -m pip install sherpa-onnx==1.13.8 numpy==2.2.6 soundfile==0.13.1 jiwer==4.0.0
   python scripts/bench_paired_desktop.py \
       --librispeech-archive /path/to/test-clean.tar.gz \
       --model-archive /path/to/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2 \
       --baseline v2.0.0 --candidate 6164a27795750571dfe42ce91757483e95003cb6 \
       --output /tmp/humming-paired-results.json
   ```

The harness takes the first four distinct speakers with complete eligible
chapters in archive order and the lowest six matching utterance IDs in each.
The adapter compiles the exact tagged v2.0.0 streaming `Down16` and the
candidate's streaming sinc resampler and high-pass filter directly from Git,
then feeds identical 10 ms input blocks. Both use candidate VAD (with only its
serialization attributes removed for standalone `rustc`). One warm-up is
excluded and variant order alternates. These local replay results are not a claim about users' devices, noisy offices, other languages, or peers.
