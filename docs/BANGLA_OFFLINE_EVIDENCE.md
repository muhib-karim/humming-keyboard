# Bangla offline feasibility screen (2026-12-17)

**Decision:** prototype a separately selectable Bangla model using the official
Bengali sherpa-onnx Zipformer export on Android and desktop. Do not advertise
Bangla as shipped, switch the English default, turn on cloud processing, or
call any model the overall “best” from this screen.

## What the apps actually offer

- Humming [Android at edb00f5](https://github.com/muhib-karim/humming-keyboard/blob/edb00f52179b4a696be6acfc737dc58d9646719d/keyboard/app/src/main/kotlin/com/humming/keyboard/VoiceModels.kt)
  ships Fast (Parakeet 110M, English), Best (Parakeet 0.6B v2, English), and
  Multilingual (Parakeet v3, [25 European languages, no Bengali](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3)).
  [Desktop](https://github.com/muhib-karim/humming-keyboard/blob/edb00f52179b4a696be6acfc737dc58d9646719d/desktop/src-tauri/src/models.rs)
  also has English Moonshine Lite and Balanced. The Bangla keyboard and
  romanized-text transliteration are not speech recognition. Humming
  [iOS](https://github.com/muhib-karim/humming-keyboard/blob/edb00f52179b4a696be6acfc737dc58d9646719d/ios/App/Dictation.swift)
  uses Apple Speech with `en-US` and requires on-device recognition. OS locale
  support alone [does not prove offline support](https://developer.apple.com/documentation/speech/sfspeechrecognizer/supportedlocales()).
- [Anomaly’s Hex](https://github.com/anomalyco/hex) separates a language
  preference from a local model picker. Its pinned
  [catalog source](https://github.com/anomalyco/hex/blob/de371f6562756c39a92fc48a0e58cc24cead28ea/src/transcription/definitions.rs)
  marks its local Whisper large-v3-turbo as multilingual with optional
  language hint; the
  [Q8_0 artifact declaration](https://github.com/anomalyco/hex/blob/de371f6562756c39a92fc48a0e58cc24cead28ea/src/transcription/artifacts.rs)
  gives 886,381,824 bytes. [OpenAI's tokenizer](https://github.com/openai/whisper/blob/main/whisper/tokenizer.py)
  includes Bangla/Bengali `bn`, and Hex
  [documents a language hint for its local CLI](https://github.com/anomalyco/hex/blob/de371f6562756c39a92fc48a0e58cc24cead28ea/docs/cli.md).
  This is source-level support, not a run of Hex in Bengali. Hex’s documented
  optional rewrite hooks are separate from local ASR; select a local route if
  neither audio nor its text may leave the device. Hex’s
  [Qwen3-ASR 0.6B/1.7B alternative](https://huggingface.co/Qwen/Qwen3-ASR-0.6B)
  does not list Bengali in its recognition-language table.

## Measured screening, not a general accuracy ranking

Same published public [Google FLEURS `bn_in` test fixtures](https://huggingface.co/datasets/google/fleurs/tree/14b46a200cec86ab4cf963c5c0b4661ef343f34a/data/bn_in)
(CC BY 4.0), 12 distinct sentence IDs, 139.56 s, 202 reference words. The pinned
TSV has only MALE labels and no per-speaker ID, so this is not a representative
sample across gender, speakers, Bangladesh varieties, code-switching, accents
or rooms. Inputs are prerecorded 16 kHz mono WAVs. Same Linux x86_64 AMD EPYC
9V45 CPU, 2 recognizer threads, sherpa-onnx 1.13.8. One warm-up. No app UI,
microphone, VAD/cleanup, hotkeys, paste, Android or iPhone runtime was used.
Word scoring uses NFC, punctuation removal, case-folding and whitespace
normalization, preserving Bengali combining marks. The character metric
scores grapheme clusters, excluding spaces.

| Model and artifact | Runtime files (MiB) | Linux whole-process peak RSS (MiB) | Bengali-script outputs | WER | Grapheme error | Warm p50 / p95 processing, ms |
|---|---:|---:|---:|---:|---:|---:|
| Humming Fast English (unsupported control) | 125.56 | 363.72 | 0/12 | 102.970% | 165.512% | 240 / 391 |
| **Bengali Zipformer** | **89.76** | **201.49** | **12/12** | **18.812%** | **7.426%** | **309 / 420** |
| Whisper Tiny multilingual, sherpa int8 export, forced bn | 98.81 | 415.81 | 0/12 | 183.663% | 179.703% | 698 / 1,097 |
| Whisper Small multilingual, sherpa int8 export, forced bn | 358.09 | 1,251.93 | 0/12 (9 blank) | 101.485% | 121.947% | 4,588 / 6,137 |

Percentages above 100 are possible because insertions count as errors.
The Whisper rows are negative evidence for these exact exports and runtime
settings on this tiny deck, **not** a claim that all Whisper or Hex cannot
recognize Bangla. Stock Whisper [MIT](https://github.com/openai/whisper/blob/main/LICENSE)
supports the language at the tokenizer level; exported weights, reference
quality, model size, task settings and language routing are separate variables.
A heavier [GGML Turbo Q5_0 variant is 547 MiB on disk](https://huggingface.co/ggerganov/whisper.cpp/blob/main/README.md),
but this and Hex’s Q8_0 were not run. Do not infer their RAM or phone latency.

The original [Alpha Cephei Vosk Bengali Zipformer card](https://huggingface.co/alphacep/vosk-model-small-streaming-bn)
declares Apache-2.0 and reports its own 20.6% FLEURS score. That is not our
benchmark. [Sherpa’s official conversion documentation](https://k2-fsa.github.io/sherpa/onnx/pretrained_models/online-transducer/zipformer-transducer-models.html#sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09-bengali)
links that source and supplies the release asset tested here. Its archive is
87,289,525 bytes. The exact four runtime files total 94,119,939 bytes.
The archive’s selected encoder, decoder and joiner are the ordinary ONNX
files, not advertised here as int8. Preserve the source attribution and
confirm archived notices and weight redistribution terms before inclusion.
Model assets, not recognizer RAM, determine the one-time download. Measure
transient unpack free space separately.

**Measured offline proof:** after downloading public files, the replay
blocked Linux socket creation, connecting and message-send system calls
with libseccomp before importing inference libraries. Both IPv4 and IPv6
socket opens were asserted to fail with EPERM. Audio and text never needed
a hosted API. This covers the replay process, not a claim that a future
Humming mobile integration is network-isolated.

## Encoder quantization and decoding: development and held-out comparison

No model was trained on the test fixtures. The experiment quantized only the
original encoder's MatMul weights (dynamic per-channel QInt8, using ONNX
Runtime 1.23.2), leaving decoder, joiner, tokens and recognition locale
unchanged. The reproduced encoder is 26,585,710 bytes, SHA-256
`9a4b590f319690e71ed5da2ffd06d367cc4611bef9c20a134b1dc0dfbc3ec770`.
Total runtime files are 29,711,504 bytes, down from 94,119,939 (68.4% smaller).
This is an experimental derived model, not a published download.

Used 12 seeded [SUBAK.KO](https://huggingface.co/datasets/SUST-CSE-Speech/SUBAK.KO)
validation clips (126.86 s, 250 words) to choose among four options. Rejected
options with blank clips or warm processing p50 over 1.75× the FP32 greedy
reference; among admissible options, chose lowest normalized errors, then
smaller files, then lower p50. Configurations were frozen before any test
scores. No test outcomes were used for model, beam, cleanup, or threshold
selection. Independence from the upstream model's pretraining data is
unknown. All fixtures are existing public licensed recordings.

| Development option | Errors / words | WER | Warm p50, ms | Process peak MiB |
|---|---:|---:|---:|---:|
| FP32 greedy (baseline) | 70/250 | 28.0% | 307 | 197.01 |
| FP32 beam 4 | 64/250 | 25.6% | 284 | 194.81 |
| Encoder INT8 greedy | 71/250 | 28.4% | 225 | 130.02 |
| Encoder INT8 beam 4 (selected) | 63/250 | 25.2% | 231 | 131.10 |

| Closed test, 12 clips each | FP32 greedy WER | INT8 beam 4 WER | Error counts | Warm p50, baseline → selected |
|---|---:|---:|---:|---:|
| SUBAK.KO Bangladesh, 131.74 s / 236 words | 30.085% | 29.661% | 71 → 70 | 292 → 259 ms |
| SPRING-INX Indian Bangla–English code mix, 114.47 s / 266 words | 50.752% | 49.248% | 135 → 131 | 227 → 225 ms |

Subak test fixture IDs are from its official test split. Validation/test
samples were restricted to distinct filename-derived speaker codes and aliases
and distinct reference strings in our local selection; these keys do not
establish independently verified speaker identity. The code-mix deck is from
the [released SPRING-INX test subset](https://huggingface.co/datasets/ehzawad/bengali-stt-benchmark-testsets),
audio and transcript by SPRING Lab, IIT Madras (CC BY 4.0, attribution as
specified there). The headline word score uses the provided mixed-script
reference. Using the provided Bengali-script alternative yields **44.141% →
42.578%**, still far short of reliable code-switching. Literal whitespace WER
and punctuation-normalized scores are recorded separately. No text rewriting
was used for either model.

All four closed-test launches independently repeated the same file hashes and
per-clip error counts in fresh no-network processes. Whole Python RSS was
193–196 MiB for FP32 and ~130.5 MiB for the candidate. These are small,
speech-only Linux tests; timing is not Android responsiveness or stop-to-paste
latency. The modest accuracy delta is not statistically established across
speakers/domains. Keep the official FP32 model as the simpler initial Android
trial while measuring the smaller candidate on actual devices. See
[exact runs and manifest](bench/bangla-offline-20261217.json).

The exact Whisper exports used in the initial screen are confirmed multilingual
(their ONNX metadata maps `bn` to token 50302). Both sherpa recognizers passed
the `bn` hint and `transcribe` task into the instantiated configuration
and both worked on the same separate English positive control. This rules out
an English-only artifact and a dead loader; it does not rule out a
language-decoding issue in that export/runtime, or establish the behavior of
Whisper in a different runtime.

## Implementation and release gate

1. A language-first voice picker plus verified capability catalog:
   show `বাংলা / Bangla`, model download size, (after setup) local status,
   non-default candidate and disk/RAM tests; distinguish keyboard typing,
   dictation, translation, formatting, and model runtime. Use an explicit
   download/activation and a truthful unsupported state per language.
   Preserve the current model when an install fails. Treat `bn-BD` and
   `bn-IN` as locale aliases for routing only, not proven dialect coverage.
2. Use an opt-in `Bangla (preview)` Zipformer route after pinning and
   verifying model/archive files. “OnlineRecognizer” in sherpa names its
   incremental decoder, not a network service. Start by feeding captured PCM
   locally into a distinct adapter with thread/scratch buffer guardrails,
   release/flush/cancel tests, and zero cloud fallback. Avoid English cleanup,
   command phrases, and vocabulary transformations on Bangla raw output
   until each is explicitly supported and tested. Check model-switch behavior
   and keep just one heavy recognizer resident on phones.
3. On actual low/mid-spec Android and supported desktop OSes, run the same
   synthetic and public challenge files (Bangladesh and Indian Bengali, quiet,
   room noise, and Bangla/English mixing after verifying dataset rights), plus
   real microphone recordings where testers knowingly opt in. Report cold
   and warm timings independently, peak native memory, source UTF-8 fidelity
   and exact insertion/focus/clipboard/session closure. With model preloaded
   and networking denied, use the real Dictation button, global shortcut
   and Android IME. Test missing/corrupt model and permission-denied paths.
   No general claims until that gate passes.
4. Keep iOS separate. A locale picker using Apple Speech is only valid on
   devices where `supportsOnDeviceRecognition` is true for that selected
   locale. Otherwise evaluate an embedded local recognizer with actual iPhone
   memory checks and app/keyboard UX. Do not silently switch to a service.

## Reproduce

The evidence archive has only scripts, fixture IDs/hashes and aggregate and
per-clip scores; it contains no audio, model, reference text or hypotheses.
Download the public FLEURS archives separately and verify fingerprints in
`input-archives.sha256`; use the official sherpa-onnx release model archives
identified there. Extract only the exact model files listed in each JSON into
a local directory. Use Python 3.12 on Linux with libseccomp.so.2, and install
the pinned dependencies in `requirements.txt`. Save the FLEURS source files
as `fleurs-test.tsv` and `fleurs-test.tar.gz`. Run
`python prepare_fleurs.py`, then `python evaluate.py <model-id> /path/to/model-dir`
for each model listed. The latter refuses to infer if the Linux no-network
filter cannot be applied. Per-file source hashes and deterministic selection
are recorded without retaining any Bengali utterance text in the archive.

Use `scripts/quantize_bangla_encoder.py BASE_MODEL_DIR NEW_CANDIDATE_DIR` to
rebuild the experimental encoder. Use
`scripts/bench_bangla_offline.py bengali-zipformer MODEL_DIR --deck DECK_DIR --beam 1 --output RUN.json`
for the baseline; use the candidate directory and `--beam 4` to replay the
frozen variant. A deck directory contains local 16 kHz WAVs named in
`fixtures.json`, with source metadata in `source.json`. Use the public clip
IDs and hashes from the result JSON; do not commit these WAVs or transcripts.
The optional validation/test deck preparation and environment pin files live
in the standalone evidence archive used for this audit. All quantization
provenance and runtime/reporting limits are recorded before any deployment.
