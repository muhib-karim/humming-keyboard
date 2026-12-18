# Humming 3.0.0 & 2.1.0: Flagship E2E, Vocab/DSP A/B & CPU + Tesla T4 GPU Audit (17 December 2026)

### v3.0.0 Colab Verification & Workspace Suites (`2026-12-18`, `feat/humming-v3-production`)
- **Cross-Platform Shared Core & 8-Tool MCP:** Consolidated desktop `text_cleanup.rs` into `humming_core::text_cleanup`, wired `humming-core-fast` into `core/src/vocab.rs` (82 compound phrase rules, 153 dev terms, `OnceLock` Soundex/first-char buckets, bounded OSA Damerau-Levenshtein) and desktop HTTP/MCP (`POST /v1/bangla`, `POST /v1/autocorrect`, 8 MCP tools adding `humming_transliterate_bangla`, `humming_autocorrect`, `humming_catchup_meeting`), and added single-pass `{date}`/`{time}`/`{clipboard}` snippets + `AppProfile`.
- **FastAnything WASM Parity & Speedups ([`docs/bench/v3-fastanything-bench.json`](docs/bench/v3-fastanything-bench.json), `wasm-node`):** `parity_verified: true` across Bangla phonetic, 8k BK-Tree autocorrect, Command Mode parser, and 10 s VAD:
  - Autocorrect 8k Lexicon (Linear JS -> BK-Tree WASM): `1429.92 -> 4.95 us/op` (**`289.01x`**)
  - Bangla Phonetic 200-Sentence Batch: `1437.48 -> 245.15 us/op` (**`5.86x`**)
  - VAD 10s 16kHz Framing (sqrt+log10 JS -> Power+ZCR WASM): `276.96 -> 187.80 us/op` (**`1.47x`**)
- **v3.0 DSP & Developer Vocabulary A/B Gate ([`docs/bench/v3-ab-gate.json`](docs/bench/v3-ab-gate.json), `AMD EPYC 7B12`, `2026-12-18T00:07:38Z`):**
  - `humming_fast`: `clean` `0.93% -> 0.93%` (`0.0%`), `test_other` `2.59% -> 2.59%` (`0.0%`), `tech_dev_vocab` **`16.42% -> 10.95%` (`-5.47%`)**, `noisy_5db` HPF80 `22.68% -> 20.73%` (`20.95%` w/ NS).
  - `humming_best`: `clean` `0.31% -> 0.31%` (`0.0%`), `test_other` `1.51% -> 1.51%` (`0.0%`), `tech_dev_vocab` **`11.44% -> 8.96%` (`-2.48%`)** (`noisy_5db` `11.02% -> 11.88%` on `n=30` vs v2.1; `clean` & `test_other` unchanged).
  - *Methodology disclosure:* `v3-ab-gate.json` used `gTTS` fallback for the 20 synthetic `tech_dev_vocab` prompts (because the Colab kernel already ran an asyncio event loop), whereas the v2.1 baseline [`docs/bench/v2.1-ab-gate.json`](docs/bench/v2.1-ab-gate.json) used neural `edge-tts` (`en-US-GuyNeural`).
- **v3.0 Workspace Suites, Headless E2E & Visual QA ([`docs/bench/v3-colab-headless-e2e.json`](docs/bench/v3-colab-headless-e2e.json), [`docs/bench/v3-colab-headless-e2e.log`](docs/bench/v3-colab-headless-e2e.log)):**
  - `core` (`--locked --no-default-features --lib`): **81/81 passed**; `rust/humming-core` (`--locked --lib`): **6/6 passed**; `desktop/src-tauri` (`--locked --lib`): **91/91 passed**; `stt::tests::e2e_fast_model_on_a_real_clip`: **1/1 passed**; `headless_e2e::colab_headless_e2e_full`: **1/1 passed** (`version: "3.0.0"`, `engine=fast/cpu`, `load_ms=1176`, `mcp_tools_count=8`, `mcp_protocol_version="2024-11-05"`, `mcp_get_meeting_has_speakers=true`, `loopback_devices_discovered=["humming_virtual_sink_monitor"]`, Whisper `-30.00 -> -21.94 dBFS`, `159,520` vs `125,600` VAD samples).
  - **3-Way Parity, Site & Static Checks:** Shared `core/testdata/{dev_vocab,bangla,snippet}_vectors.json` (`24` / `55` / `12` vectors) verified across Rust, Kotlin, and Swift; Playwright site QA passed across all **9 viewports** (`scrollWidth == innerWidth`, `0` broken images, `0` console/request errors); `check_site.py` `0 problems`, `43/43` Python script tests, `9/9` desktop Node tests, `ktlint 1.7.1`, `detekt 1.23.8`, and multi-OS CI gates passed.

## Baseline 2.1.0 Audit Reference (`docs/bench/v2-colab-multicondition-wer.json`, `v2.1-ab-gate.json`)

Committed multi-condition and headless E2E measurements below come from the v2.1.0 Colab baseline (`2026-12-17T00:20:24Z`), covering:
1. **Multi-condition speech benchmark** ([`docs/bench/v2-colab-multicondition-wer.json`](docs/bench/v2-colab-multicondition-wer.json)) — 4 Humming `sherpa-onnx` CPU models vs 2 `faster-whisper` CPU baselines + 2 `faster-whisper` CUDA `float16` GPU baselines (`NVIDIA Tesla T4`) across 7 real/synthetic conditions (`n=30` per speech split, `n=20` synthetic neural TTS developer prompts).
2. **Exact Rust `humming_core` DSP & Developer Vocabulary A/B gate** ([`docs/bench/v2.1-ab-gate.json`](docs/bench/v2.1-ab-gate.json)) — comparing raw vs `high_pass_80hz` vs `suppress_noise_floor`, measuring `vocab.rs` post-ASR WER delta across `clean`, `test_other`, and `tech_dev_vocab`, and probing `sherpa-onnx 2.0.4` hotword support.
3. **Stage 2 headless desktop E2E (PulseAudio virtual null-sink + ALSA monitor) & workspace verification** ([`docs/bench/v2-colab-headless-e2e.json`](docs/bench/v2-colab-headless-e2e.json), [`docs/bench/v2-colab-headless-e2e.log`](docs/bench/v2-colab-headless-e2e.log)).

## 0. Multi-condition speech benchmark (AMD EPYC CPU + NVIDIA Tesla T4 GPU)

- **CPU Host:** `Linux 6.6.159+` (`x86_64`), `AMD EPYC 7B12`, isolated per-model subprocess workers, `date_utc: 2026-12-17T00:20:24Z`.
- **GPU Host:** `Tesla T4, 15360 MiB` (`faster_whisper_small_en_gpu` & `faster_whisper_large_v3_turbo_gpu`, CUDA `float16`), measured on the identical 7-condition suite.
- **Conditions:** `clean` (LibriSpeech `test-clean`, n=30, 241.7 s total), `test_other` (LibriSpeech `test-other`, n=30, 188.4 s), `noisy_10db` (`test-other` + seeded 4-talker babble & office floor at 10 dB SNR, n=30), `noisy_5db` (5 dB SNR, n=30), `whisper_minus30db_raw` (`test-clean` attenuated to -30 dBFS RMS, n=30), `whisper_minus30db_humming_gain` (-30 dBFS + Humming `apply_whisper_gain`, n=30), `tech_dev_vocab` (`synthetic_neural_tts_dev_vocab`, `edge-tts` `en-US-GuyNeural`, n=20, 94.1 s).

Each cell shows **WER% / RTF / median latency ms** (`gpu_vram_mb` = `null` on CPU):

| Model | RSS / VRAM (MB) | Load (s) | `clean` (n=30) | `test_other` (n=30) | `noisy_10db` (n=30) | `noisy_5db` (n=30) | `whisper_-30dB_raw` | `whisper_-30dB_gain` | `tech_dev_vocab` (n=20) |
|---|---:|---:|---|---|---|---|---|---|---|
| `humming_lite` (Moonshine v2 tiny int8, CPU) | 183.6 / — | 0.59 | 3.42% / 0.0253 / 187.0ms | 9.29% / 0.0239 / 98.5ms | 30.02% / 0.024 / 99.8ms | 60.26% / 0.0246 / 103.0ms | 3.57% / 0.0243 / 184.5ms | 3.26% / 0.0243 / 178.8ms | 17.41% / 0.0223 / 103.0ms |
| `humming_fast` (Parakeet TDT-CTC 110M int8, CPU) | 479.9 / — | 1.79 | 0.93% / 0.03 / 220.0ms | 2.38% / 0.029 / 130.8ms | 5.62% / 0.0291 / 128.5ms | 22.68% / 0.0292 / 130.2ms | 1.24% / 0.0287 / 207.7ms | 1.09% / 0.0294 / 228.4ms | 14.93% *(13.43% +vocab)* / 0.0301 / 139.7ms |
| `humming_best` (Parakeet TDT 0.6B v2 int8, CPU) | 1236.2 / — | 2.90 | 0.31% / 0.1041 / 756.0ms | 1.51% / 0.1032 / 474.4ms | 2.16% / 0.1045 / 470.0ms | 11.23% / 0.1013 / 455.6ms | 0.47% / 0.1017 / 739.5ms | 0.31% / 0.1031 / 749.2ms | 9.95% *(8.96% +vocab)* / 0.1038 / 478.3ms |
| `humming_multi` (Parakeet TDT 0.6B v3 int8, CPU) | 1258.6 / — | 2.18 | 0.62% / 0.0895 / 653.2ms | 1.08% / 0.0895 / 399.6ms | 3.02% / 0.0902 / 401.8ms | 12.74% / 0.0898 / 417.5ms | 0.62% / 0.0888 / 642.4ms | 0.47% / 0.089 / 634.4ms | 9.95% *(8.96% +vocab)* / 0.0903 / 419.5ms |
| `faster_whisper_base_en_cpu` (CPU int8) | 529.7 / — | 5.70 | 3.11% / 0.2268 / 1551.0ms | 4.97% / 0.1396 / 834.5ms | 10.8% / 0.1426 / 839.9ms | 30.02% / 0.1683 / 875.6ms | 2.8% / 0.179 / 952.3ms | 3.26% / 0.1807 / 955.6ms | 11.44% / 0.1772 / 831.3ms |
| `faster_whisper_small_en_cpu` (CPU int8) | 810.4 / — | 7.09 | 2.02% / 0.336 / 2642.5ms | 3.24% / 0.4059 / 2448.2ms | 4.75% / 0.4091 / 2461.8ms | 18.79% / 0.4023 / 2430.9ms | 2.02% / 0.3439 / 2612.7ms | 2.17% / 0.3337 / 2597.5ms | 8.96% / 0.5172 / 2433.7ms |
| `faster_whisper_small_en_gpu` (CUDA float16) | 988.6 / 599 | 6.78 | 2.02% / 0.0323 / 174.1ms | 3.67% / 0.0217 / 117.9ms | 4.75% / 0.0255 / 148.0ms | 19.44% / 0.0227 / 125.5ms | 2.02% / 0.0209 / 156.8ms | 2.02% / 0.023 / 180.9ms | 8.96% / 0.025 / 116.9ms |
| `faster_whisper_large_v3_turbo_gpu` (CUDA float16) | 1994.2 / 1815 | 20.23 | 1.09% / 0.0412 / 323.7ms | 1.73% / 0.0506 / 311.4ms | 2.81% / 0.0519 / 314.5ms | 10.37% / 0.0526 / 318.2ms | 1.09% / 0.0429 / 342.0ms | 1.09% / 0.0437 / 346.4ms | **5.97%** / 0.07 / 328.6ms |

### DSP & Developer Vocabulary A/B (`docs/bench/v2.1-ab-gate.json`)

- **Always-on 80 Hz HPF (`high_pass_80hz`) vs opt-in `suppress_noise_floor`:** Across `noisy_5db`, `high_pass_80hz` improves WER on all 3 models (`humming_fast` 22.68% -> **21.81%**, `humming_best` 11.23% -> **11.02%**, `humming_multi` 12.74% -> **11.88%**) while leaving `clean` intact (`0.93%`, `0.31%`, `0.62% -> 0.47%`). Enabling `suppress_noise_floor` slightly regresses `noisy_5db` on `best` (11.88%) and `multi` (13.82%), so `noise_suppression` remains **opt-in (`false` by default)**.
- **Developer Vocabulary + Compound Fusion (`core/src/vocab.rs`):** With stop-word and singular/plural inflection guards active, `vocab.rs` produces **0.00% WER regression** on `clean` and `test_other` across all 3 models while improving `tech_dev_vocab` by **`-1.49%` (`14.93% -> 13.43%`) on `humming_fast`** and **`-1.00%` (`9.95% -> 8.96%`) on `humming_best` & `humming_multi`** — matching `faster_whisper_small_en_gpu` (`8.96%`) purely on CPU.
- **Hotword decoding probe (`sherpa-onnx 2.0.4`):** `OfflineRecognizer.from_transducer` exposes `hotwords_file` and `hotwords_score`, providing a direct future acoustic-biasing path to close the remaining gap against `large-v3-turbo` (`5.97%` on `tech_dev_vocab`).

## 1. Stage 2 headless desktop E2E & workspace verification

Executed on an isolated Colab CPU runtime (`AMD EPYC 7B12`) with PulseAudio virtual null-sink (`humming_virtual_sink`) + ALSA monitor (`humming_virtual_sink_monitor`), plus Android CI runs from PR `#41`:

| Suite / Check | Result | Key Evidence |
|---|---|---|
| `core` (`cargo test --no-default-features --lib`) | **47/47 passed** (0 failed, 0 ignored) | Includes `vocab.rs` & `dsp.rs` (`0.21s`) |
| `rust/humming-core` (`cargo test`) | **5/5 passed** (0 failed, 0 ignored) | C-ABI + Bangla/autocorrect acceleration |
| `desktop` frontend (`npm run build`) | **passed** | `DESIGN.md` desktop + overlay UI (`1.6s`) |
| `desktop/src-tauri` (`cargo test`) | **93/93 passed** (0 failed, 1 ignored `colab_headless_e2e_full`) | Includes `settings`, `vocab`, `dsp`, `mcp` (`0.67s`) |
| `headless_e2e::colab_headless_e2e_full` (`--ignored`) | **1/1 passed** | `engine=fast/cpu`, `load_ms=1067`; dictation `avg_wpm=161`, `median_latency_ms=120`; Whisper `-54 dB` VAD kept `159,520` samples vs `-40 dB` `125,600` & boosted RMS `-30.00 -> -21.94 dBFS`; offline Command Mode `"change today to tomorrow"` -> `Replace { backspaces: 6, text: "tomorrow." }`; dual-track `[You]`/`[Remote]` meeting digest via `humming_virtual_sink_monitor`; HTTP `/health` `ok=true` `version=2.1.0` & MCP `2024-11-05` (`5` tools, `mcp_cleanup_result="Check merge the pull request."`, `mcp_get_meeting_has_speakers=true`) |
| `stt::tests::e2e_fast_model_on_a_real_clip` | **1/1 passed** | `load_ms=1616`, `audio_ms=10435`, **`stt_ms=265ms`** |
| Android static & JVM checks (`ktlint` 1.7.1, `detekt` 1.23.8, `:app:testDebugUnitTest`) | **passed** | Verified on Colab Stage A & Emulator CI (`49872855165`) |
| Website build & tests (`assemble_site.py` + `check_site.py` + `test_*.py`) | **passed** | `41 files`, `checked 3 pages, 0 problems`, `0 ResourceWarning` |

## 2. Honest market-readiness verdict (vs Wispr Flow, Superwhisper, Handy, Gboard, VoiceInk)

- **Where Humming 2.1.0 leads or matches flagship peers (including CUDA `large-v3-turbo`):**
  - **Accuracy on clean & `test_other`:** On CPU, `humming_best` (**0.31% clean / 1.51% other**) and `humming_multi` (**0.62% clean / 1.08% other**) beat `faster_whisper_large_v3_turbo_gpu` running on an NVIDIA Tesla T4 (`1.09% clean / 1.73% other`) and outperform `faster_whisper_small_en_cpu` (`2.02% / 3.24%`).
  - **Speed & developer terms:** `humming_fast` delivers **0.93% clean WER at 0.030 RTF** (`~33x` real-time on EPYC CPU; `0.09` on Xeon), matching `faster_whisper_small_en_gpu` on latency ratio without requiring a GPU, while `humming_best` + `vocab.rs` matches `small.en` (`8.96%`) on `tech_dev_vocab`.
  - **Privacy & architecture:** 100% offline by default across 5 platforms (Android IME, iOS app/keyboard, Windows/macOS/Linux desktop), zero telemetry (`NetworkAuditTest` 5/5), anti-aliased sinc resampling + 80 Hz HPF, idle model RAM auto-unload, Whisper Mode (`-54 dB` VAD + auto-gain), offline Command Mode (`VoiceEdit` + Ollama/BYOK), dual-track offline Meeting Notepad, and authenticated local HTTP + MCP (`2024-11-05`).
- **Honest remaining gaps:**
  - **Heavy babble noise & dense jargon vs 809M-param GPU Whisper:** `faster_whisper_large_v3_turbo_gpu` still leads on `tech_dev_vocab` (**5.97%** vs Humming Best/Multi **8.96%** w/ `vocab.rs`) and edges out `humming_best` on `noisy_5db` (`10.37%` vs `11.02%` w/ 80 Hz HPF); `humming_lite` (Moonshine tiny) degrades sharply under 5 dB babble (`60.26%`).
  - **Hardware & store signing:** Physical **iOS** and **Windows** workstation QA and paid Apple Developer / EV Authenticode store-distribution certificates remain outside Linux/Android emulator CI.

---

# Humming Keyboard: full audit (M7, version 1.2.0)

> **Archived: this is the 1.2.0 audit (M7), kept as a historical record. It is not the current state.** Sections 0 to 10
> describe the app and CI as they were at 1.2.0 and are superseded by "Remaining" in the Findings summary at the end
> and by the main README. In particular: where section 3 says gitleaks ran on every push and section 9 says the
> customisation check ran with the unit tests, that is how CI was configured at 1.2; GitHub Actions stopped starting jobs
> during 1.2 (see Remaining) and has not run on this repository since 5 October 2026. The performance figures in
> section 4 are from the CI emulator only; nothing was measured on a phone, and earlier wording that "a real phone is
> faster" was an expectation, not a measurement.

Scope: the Android keyboard in `keyboard/` (a FlorisBoard fork, Apache-2.0) at the M7 release commit `bb644b3` (code; the only later change is this audit), its CI
(`.github/workflows/keyboard.yml`, `.github/workflows/lm-build.yml`), the JVM unit tests and benchmark of the release
build of `bb644b3` (a Linux build machine running `./gradlew testDebugUnitTest :app:assembleRelease`), and the emulator evidence from CI run 36676272085 (1.2 on d137a7b, before the neural model was added;
GitHub Actions was unavailable for the later commits, see Remaining).
M6 numbers come from the M6 audit (CI run 36665067290). Severity: High = must fix before a public release,
Medium = fix now, Low = known and acceptable, listed honestly. Every High and Medium finding is fixed in M7 unless
marked otherwise.

## 0. What M7 changed, measured

| Goal | M6 (1.1.0) | M7 (1.2.0) |
|---|---|---|
| English next-word, held-out top-3 (sentences no model saw, 11,341 words) | 30.2 % (word tables) | **36.5 %** (neural model + tables) |
| English, Common Voice half only (new to both versions) | 23.2 % | **27.3 %** |
| German / Spanish / French / Italian / Portuguese next-word top-3 | 1.3–4.6 % (no next-word data) | **22.1–26.4 %** |
| Suggestion time per key press, human pace, CI emulator (median) | 147 ms | **55.6 ms** (limit 150 ms; 106 ms on a slower emulator host; measured before the model was added, which costs 8.4 ms per new word on the JVM) |
| Memory (PSS) after dictation, voice model loaded | 442 MB | 484 MB (before the model; it adds 2.7 MB) |
| Memory (PSS) after Android's low-memory signal | 282 MB | 338 MB |
| Phone release APK (arm64) | 25.4 MB | **32.8 MB** (limit 40 MB) |
| GIF / stickers | none | sticker panel, your own stickers, opt-in keyless GIF search |
| Settings with no control (hard-coded) | not checked | **0** user preferences without a control (CustomisationAuditTest) |
| JVM unit tests | 95 | 216 |

## 1. Privacy and network

What touches the network, and nothing else (enforced by `NetworkAuditTest`, which fails the unit-test run if any other
source file uses a network API):

- **The one-time voice model download** (`ModelDownload.kt`): unchanged from M6. Pinned URLs on the sherpa-onnx
  GitHub release, SHA-256 checked, Wi-Fi only by default.
- **New in 1.2, off by default: GIF search** (`GifSearch.kt`). It runs only after the user turns on "Online GIF
  search" in Settings > Stickers & GIFs, where the notice says what is sent and to whom. It sends only the words
  typed into the sticker panel's own search box, to Openverse (`api.openverse.org`, no account, no key, no cookies),
  over HTTPS only, with a fixed User-Agent and no device identifiers. In incognito it is off unless "Allow GIF search
  in incognito" is also on (off by default). Downloads are HTTPS-only and capped at 6 MB per GIF. The Privacy screen
  lists both switches.
- The neural next-word model is bundled in the APK and runs in Humming's own Kotlin code: no download, no native
  library, no network. Prediction, learning, clipboard and dictation never leave the phone.
- Finding (Medium, fixed in M7): the GIF search asked Openverse for 24 results per page; Openverse refuses more than
  20 without an account (HTTP 401), so every search showed "No openly licensed GIFs". The CI screenshot of the GIF
  panel caught it. It now asks for 20 (`StickersTest` checks), and a failed request says "Couldn't reach Openverse"
  instead of "no GIFs".
- Low: Openverse results are openly licensed (CC0, public domain, CC BY), but the content itself is whatever
  creators uploaded; `mature=false` is sent and each result shows its licence, creator and source.

## 2. Permissions

Unchanged from M6, and no new permission in 1.2: `RECORD_AUDIO` (asked on first dictation), `INTERNET` (the model
download; since 1.2 also the opt-in GIF search), `ACCESS_NETWORK_STATE` (Wi-Fi-only download), `MODIFY_AUDIO_SETTINGS`
(Bluetooth headset microphone), `VIBRATE`, `POST_NOTIFICATIONS` (upstream). Your own stickers are chosen with the
system document picker (`OpenMultipleDocuments`, no storage permission) and copied into the app's private storage.

## 3. Security

- The model file is parsed by `HummingLm` with a magic header and size checks (`require` on the vocabulary size);
  it is a bundled asset, not a downloaded file.
- GIF search: HTTPS only (`require(url.startsWith("https://"))` for the search and every download), size cap,
  and Android's `HttpURLConnection` does not follow a redirect from HTTPS to plain HTTP.
- Stickers are shared with the target app through the app's `FileProvider` (content URIs, no file paths), only
  through the editor's own image-commit API; apps that do not accept images get a toast, not a crash.
- gitleaks was clean on every push while CI ran (see the archive notice above); the release APK is still signed with a development key (see Remaining).

## 4. Performance (CI emulator, x86_64 with software rendering; not measured on a phone, which is expected but not shown to be faster)

Measured by `screens.py` on the CI emulator (Android 15, x86_64, software GPU) in run 36676272085 (commit d137a7b: all of 1.2
except the neural model; the model adds one LSTM step per new word, 8.4 ms on the JVM). Emulator hosts vary: run
36678145109 of the next commit measured a paced median of 106 ms and a 29 s voice-model load against 11 s here.

| Measure | M6 | M7 |
|---|---|---|
| Suggestion time per key press, typed at a human pace | median 147 ms, p90 264 ms | median **55.6 ms**, p90 171 ms, max 214 ms |
| Suggestion time per key press, adb bursts (overlapping) | median 183 ms | median 84 ms |
| Neural model per new word on the JVM (build machine, benchmark) | — | 8.4 ms per next-word guess (19.5 ms on a busier run) |
| Whole predictor per key press on the JVM (`PredictorTest.fastEnough`, best of 5 passes) | — | 23.1 ms (limit 40 ms) |
| First suggestion after install | 11.3 s | 4.3 s |
| Keyboard cold start | 16.5 s | 9.0 s |
| Settings cold start | 4.8 s | 4.6 s |
| PSS after dictation (voice model loaded) | 442 MB | 484 MB |
| PSS after the low-memory signal | 282 MB | 338 MB |

The neural model costs 2.7 MB of heap (int8 weights kept as bytes) and one LSTM step per new word; each
sentence prefix's state is cached, so typing letters inside a word costs nothing extra.

APK size: phone release APK (arm64) **32.8 MB** (M6 25.4 MB). New in 1.2: the five next-word tables
(about 12 MB uncompressed), the neural model (2.7 MB) and 32 stickers.

## 5. Accessibility

Unchanged from M6 (keys labelled for TalkBack, every Humming theme pair ≥ 4.5:1). New in 1.2: the sticker panel's
stickers carry content descriptions (their caption), the GIF results carry their titles, and the search box has its
own letter keys (the main keyboard is replaced while the panel is open). Low, remaining: as in M6, the strip does not
announce "best guess" or "autocorrect".

## 6. Crash and ANR risk

- CI emulator run 36676272085: every feature including the sticker panel, sticker search, GIF search and the five new
  languages' next-word, with **0 entries** in the crash buffer and **0 ANRs** from the keyboard.
- The model loads with the predictor, once per process, off the main thread; if it is missing or corrupt the
  predictor falls back to the tables (`runCatching`).
- GIF search runs on `Dispatchers.IO` with 8 s timeouts; a failure shows a message, never an exception.

## 7. Licences

All code is Apache-2.0 and no GPL code is included; no FUTO code or model is used. New in 1.2 (all recorded in
`keyboard/LICENSES.md`, `NOTICE-HUMMING.md`, `assets/predict/NOTICE.txt` and `assets/stickers/NOTICE.txt`):

| Component | Licence | Obligation |
|---|---|---|
| Humming neural next-word model `hlm_en.bin` (trained by `keyboard/lm/train.py`) | Apache-2.0 (Humming's own weights) | keep the notice |
| Tatoeba German, Spanish, French, Italian, Portuguese (and English) sentences, only counts and weights ship | CC BY 2.0 FR | attribution (done) |
| Mozilla Common Voice sentence lists | CC0 1.0 | none |
| Noto Emoji images (the 32 built-in stickers) | Apache-2.0 | credit (done) |
| Bangers font (sticker captions drawn with it; the font is not shipped) | SIL OFL 1.1 | credit (done) |
| Openverse (optional online search; nothing from it ships) | service; results CC0 / PD / CC BY | each result shows licence, creator, source |

Everything from M6 is unchanged (FlorisBoard Apache-2.0, sherpa-onnx Apache-2.0, ONNX Runtime MIT, Parakeet
CC-BY-4.0 downloaded not bundled, Silero VAD MIT, AOSP word lists Apache-2.0, Unicode CLDR).

## 8. Test coverage

216 JVM unit tests, all passing, in the release build of `bb644b3` (a Linux build machine running
`./gradlew testDebugUnitTest :app:assembleRelease`), plus the emulator suites (`screens.py`, `handoff.py`).
New in M7: `PredictionBenchmarkTest` (held-out top-3 for English before/after and for the five new languages, the
neural model's Kotlin inference against the trainer's reference probabilities, sorted tables),
`CustomisationAuditTest` (every user preference has a Settings control; key timings), `StickersTest` (sticker index,
GIF permission rules, the Openverse request and parser).

## 9. Customisation audit (goal 4)

Method: every preference declared in `AppPrefs.kt` was checked for a control in a Settings screen, and the keyboard
code was read for fixed values a user would want to change. At 1.2 the check ran in every unit-test run
(`CustomisationAuditTest`): 164 preferences, all with a control except 21 internal ones (developer
overlays, version stamps, the floating keyboard's saved position, the toolbar's expanded state).

The owner's list, and where each lives:

| Asked for | Setting |
|---|---|
| Prediction strength | Typing > Prediction: autocorrect strength (Off/Mild/Normal/Aggressive), smart prediction strength (0-100, 0 = neural model off), weight of your own typing |
| Suggestion count | Typing > Prediction: suggestions shown (3-5); best suggestion in the middle or first |
| Key height | Keyboard: height (portrait and landscape), key spacing, font size, bottom offset, one-handed scale |
| Themes and colours | Theme: light/dark/AMOLED, day/night schedule, accent colour, background photo and dim, theme editor (every colour, font, key shape) |
| Sounds | Keyboard > Input feedback: sound on/off, volume, per event (press, long press, repeat, swipe) |
| Haptics | Keyboard > Input feedback: vibration on/off, mode, duration, strength, per event |
| Long-press delay | Keyboard: long-press delay (100-700 ms) |
| Layouts | Languages & layouts: any number of languages, each with its layout (QWERTY, QWERTZ, AZERTY, …) |

New in 1.2 (were fixed in code): **key repeat speed** (20-200 ms between repeats while Delete is held; was the
system's 50 ms) and **double-tap speed** (150-800 ms for double-space period and Shift caps lock; was the system's
300 ms), plus voice button size, toolbar animation, stickers per row, and the four prediction settings above. All
are found by Settings search and carried by Backup & restore.

Remaining fixed values, judged not worth a setting: the space-bar swipe-up distance for its action (tied to the swipe
distance threshold, which is a setting), the GIF request timeout, and the voice pipeline's silence threshold.

## 10. Gap list vs Gboard, SwiftKey and FUTO

| Area | Humming M7 | Gboard | SwiftKey | FUTO Keyboard |
|---|---|---|---|---|
| Dictation | Parakeet on-device, 3.7% WER (Fast), fully offline | cloud + on-device, best-in-class | cloud (Microsoft) | Whisper on-device, 5.4% WER (our bench) |
| Prediction quality | small on-device LSTM + word tables + learning (36.5 % top-3 held-out) | large neural LM, best | strong personal LM | transformer LM on-device, very good |
| Next-word languages | 6 (en neural; de/es/fr/it/pt tables) | 900+ | 700+ | many, downloadable |
| Glide typing | yes (statistical, dictionary-fed) | best | very good | good |
| Emoji search | ":word" in the strip, emoji suggestions | search box in panel | search box | search box |
| GIF / stickers | built-in + your own stickers; opt-in keyless GIF search (Openverse, openly licensed only) | yes (Tenor, online) | yes (online) | no |
| Clipboard | grid, timestamps, retention | yes | yes (cloud sync) | yes |
| Themes | light/dark/AMOLED/custom colour/photo/editor | yes | yes | yes |
| Privacy | offline by design, no telemetry; GIF search opt-in | cloud features, telemetry | cloud account | offline, no telemetry |
| Licence | Apache-2.0 | proprietary | proprietary | source-first, non-commercial |

What would close the next gaps: a bigger neural model (or a small transformer) trained on more conversational text,
neural models for the other five languages, the GIF catalogue (Openverse has far fewer reaction GIFs than Tenor or
Giphy, which need API keys), and an emoji search box inside the emoji panel.

## Findings summary

Fixed in M7:
- Portuguese (and the other new languages) offered English words ("a | for | to") after an unseen word: the fallback list was English for every language; it is now the language's own most frequent words (ForeignStripTest).
- English words leaking into the German to Portuguese word lists (Tatoeba sentences quote English): demoted in the lexicons with `keyboard/lm/demote_english.py`.
- The table builder now filters banned words itself and refills each context's list after filtering, so no context is left short.
- Online GIF search returned nothing ("No openly licensed GIFs for cat"): Openverse refuses anonymous requests for more than 20 results; page size is now 20, and a failed request says it couldn't reach the service instead of claiming there are no GIFs.
- Key repeat speed and double-tap speed were fixed system values; both are settings now.
- CI language screenshots were one word behind (adb typed in a burst); they now type word by word at a typing pace.

Remaining (Low, or needs a person):
- Low: the neural model covers English only; German to Portuguese use word tables (held-out top-3 above), not a neural model.
- Low: Openverse has few reaction GIFs compared with Tenor or Giphy (both need API keys), so GIF search is thin.
- Low: the emoji panel has no search box of its own (":word" search in the suggestion strip works).
- Needs a person: install and type on a real phone (all numbers here are from the CI emulator).
- Medium, blocked: GitHub Actions on the repo's account stopped starting jobs at 06:59Z (billing), so commits from 9edbf51 on were built and unit-tested on a separate Linux build machine, not in CI, and the emulator suites (`screens.py`, `handoff.py`) have not run with the neural model. Re-run the keyboard workflow on the release commit once Actions is back.
- Low: the release APK is signed with a development key; a real release needs the owner's signing key.
