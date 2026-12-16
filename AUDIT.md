# Humming 2.0.0: Flagship E2E & Multi-Condition Audit (16 December 2026)

Current release readiness audit for **Humming 2.0.0** on branch `chore/v2-flagship-e2e-audit` (PR `#41`), covering:
1. **Multi-condition speech benchmark** ([`docs/bench/v2-colab-multicondition-wer.json`](docs/bench/v2-colab-multicondition-wer.json)) — 4 Humming `sherpa-onnx` models vs 2 `faster-whisper` CPU baselines across 7 real/synthetic conditions (30 clips per speech condition, 20 synthetic neural TTS developer prompts).
2. **Stage 2 headless desktop E2E (PulseAudio virtual null-sink + ALSA monitor) & full workspace verification** ([`docs/bench/v2-colab-headless-e2e.json`](docs/bench/v2-colab-headless-e2e.json), [`docs/bench/v2-colab-headless-e2e.log`](docs/bench/v2-colab-headless-e2e.log)).
3. **GitHub Actions CI & Android Emulator E2E** — run [`49872855165`](https://github.com/muhib-karim/humming-keyboard/actions/runs/49872855165) (`v2.x e2e + measurements (API 34 x86_64)`) and the full PR `#41` suite on commit `9973710`.

## 0. Multi-condition speech benchmark (CPU host; GPU unavailable)

- **CPU Host:** `Linux 6.6.159+` (`x86_64`), `Intel(R) Xeon(R) CPU @ 2.20GHz`, 2 inference threads per isolated subprocess worker (`num_threads=2` / `cpu_threads=2`), `date_utc: 2026-12-16T19:58:44Z`.
- **GPU Host:** `null` — CUDA GPU tiers (`T4` allocation refused / precondition failed; `L4`, `H100`, `A100`, `G4` HTTP 503 capacity unavailable) across both Colab accounts failed during the 2026-12-16T20:29Z–20:56Z UTC pass, so `faster_whisper_small_en_gpu` and `faster_whisper_large_v3_turbo_gpu` could not be measured and only the 6 CPU models are reported.
- **Conditions:** `clean` (LibriSpeech `test-clean`, n=30, 241.7 s total), `test_other` (LibriSpeech `test-other`, n=30, 161.8 s), `noisy_10db` (`test-other` + seeded 4-talker babble & office floor at 10 dB SNR, n=30), `noisy_5db` (5 dB SNR, n=30), `whisper_minus30db_raw` (`test-clean` attenuated to -30 dBFS RMS, n=30), `whisper_minus30db_humming_gain` (-30 dBFS + Humming `apply_whisper_gain`, n=30), `tech_dev_vocab` (`synthetic_neural_tts_dev_vocab`, `edge-tts` `en-US-GuyNeural`, n=20, 94.1 s).

Each cell shows **WER% / RTF / median latency ms** (`gpu_vram_mb` = `null` on CPU):

| Model | Peak RSS (MB) | Load (s) | `clean` (n=30) | `test_other` (n=30) | `noisy_10db` (n=30) | `noisy_5db` (n=30) | `whisper_-30dB_raw` (n=30) | `whisper_-30dB_gain` (n=30) | `tech_dev_vocab` (n=20) |
|---|---:|---:|---|---|---|---|---|---|---|
| `humming_lite` (Moonshine v2 tiny int8, CPU) | 182.6 | 1.21 | 3.42% / 0.0816 / 573.5ms | 6.87% / 0.0884 / 406.4ms | 24.74% / 0.0899 / 390.5ms | 57.22% / 0.0921 / 410.2ms | 3.57% / 0.0769 / 452.0ms | 3.26% / 0.0831 / 563.0ms | 16.92% / 0.0676 / 314.1ms |
| `humming_fast` (Parakeet TDT-CTC 110M int8, CPU) | 472.5 | 1.99 | 0.93% / 0.09 / 651.0ms | 3.61% / 0.0848 / 373.9ms | 8.93% / 0.0852 / 375.6ms | 22.68% / 0.0842 / 353.0ms | 0.93% / 0.0783 / 497.8ms | 1.09% / 0.0859 / 631.3ms | 14.93% / 0.0748 / 336.3ms |
| `humming_best` (Parakeet TDT 0.6B v2 int8, CPU) | 1237.6 | 4.93 | 0.31% / 0.3399 / 2166.2ms | 1.72% / 0.3583 / 1602.0ms | 4.12% / 0.3717 / 1709.6ms | 14.43% / 0.3682 / 1393.7ms | 0.47% / 0.3703 / 2652.4ms | 0.31% / 0.3474 / 2429.3ms | 10.45% / 0.3558 / 1482.7ms |
| `humming_multi` (Parakeet TDT 0.6B v3 int8, CPU) | 1253.6 | 6.66 | 0.78% / 0.3184 / 2271.1ms | 2.58% / 0.3431 / 1616.0ms | 4.98% / 0.3624 / 1728.5ms | 12.54% / 0.356 / 1683.0ms | 0.62% / 0.3408 / 2629.9ms | 0.47% / 0.3189 / 2397.4ms | 9.95% / 0.3891 / 1402.2ms |
| `faster_whisper_base_en_cpu` (CPU int8 baseline) | 617.8 | 6.98 | 2.95% / 0.4373 / 2435.3ms | 6.19% / 0.4281 / 2184.6ms | 13.75% / 0.4273 / 2213.9ms | 36.25% / 0.4388 / 2204.6ms | 3.57% / 0.3562 / 2380.4ms | 3.26% / 0.3567 / 2231.8ms | 10.95% / 0.4632 / 1967.5ms |
| `faster_whisper_small_en_cpu` (CPU int8 baseline) | 1032.5 | 18.15 | 2.02% / 0.99 / 7799.4ms | 5.5% / 1.4072 / 7545.9ms | 7.39% / 1.4818 / 7730.4ms | 26.98% / 1.4364 / 7719.3ms | 2.17% / 0.9964 / 7720.2ms | 2.17% / 0.9655 / 7946.8ms | 8.96% / 1.5408 / 7210.8ms |

Notes:
- On all 6 models, both default `-40 dB` VAD and Whisper `-54 dB` VAD passed 30/30 full-utterance gating on the `-30 dBFS` synthetic whisper clips (raw and gained); clip-level sample retention is measured separately in Stage 2 below.
- `Parakeet 0.6B v3` (`humming_multi`) archive SHA-256 and byte size were re-verified and updated across `.github/workflows/wer-bench.yml`, `desktop/src-tauri/src/models.rs`, `keyboard/app/src/main/kotlin/com/humming/keyboard/VoiceModels.kt`, and `VoiceModelsTest.kt` (`a2bc508667e1016024d4a335627c1f3d866a0b9e70a2279fed299b18e756e3d1`, `488,251,891` bytes / `488 MB`).

## 1. Stage 2 headless desktop E2E & workspace verification

Executed on an isolated Colab CPU runtime (`AMD EPYC 7B12`, 8 vCPU, 50.99 GB RAM, Ubuntu 24.04.5 LTS, `rustc 1.100.1`, `node v22.23.5`, OpenJDK `17.0.21.1`) with PulseAudio virtual null-sink (`humming_virtual_sink`) + ALSA monitor (`humming_virtual_sink_monitor`):

| Suite / Check | Result | Key Evidence |
|---|---|---|
| `core` (`cargo test --no-default-features --lib`) | **38/38 passed** (0 failed, 0 ignored) | `5.88s` |
| `rust/humming-core` (`cargo test`) | **5/5 passed** (0 failed, 0 ignored) | `0.64s` |
| `desktop` frontend (`npm ci && npm run build`) | **passed** | `3.31s` |
| `desktop/src-tauri` (`cargo test`) | **90/90 passed** (0 failed, 1 ignored `colab_headless_e2e_full`) | `98.78s` |
| `headless_e2e::colab_headless_e2e_full` (`--ignored`) | **1/1 passed** | `engine=fast/cpu`, `load_ms=1368`; dictation `avg_wpm=137`, `median_latency_ms=120`; Whisper `-54 dB` VAD kept `56,080` samples vs `-40 dB` `50,160` & boosted RMS `-30.00 -> -21.94 dBFS`; offline Command Mode `"change today to tomorrow"` -> `Replace { backspaces: 6, text: "tomorrow." }`; dual-track `[You]`/`[Remote]` meeting digest via `humming_virtual_sink_monitor`; HTTP `/health` `ok=true` `version=2.0.0` & MCP `2024-11-05` (`5` tools, `mcp_cleanup_result="Check merge the pull request."`, `mcp_get_meeting_has_speakers=true`) |
| `stt::tests::e2e_fast_model_on_a_real_clip` | **1/1 passed** | `load_ms=1107`, `audio_ms=3505`, **`stt_ms=86ms`** |
| Python tests (`scripts/test_*.py`) | **30/30 passed** | `python3 -W error::ResourceWarning` (`0.658s`) |
| Website build & audit (`assemble_site.py` + `check_site.py`) | **passed** | `41 files`, `checked 3 pages, 0 problems` |
| Android static checks (`ktlint` 1.7.1, `detekt` 1.23.8) | **exit 0 / exit 0** | 0 findings outside baseline |
| Android JVM unit tests (`:app:testDebugUnitTest`) | **44 suites / 292 tests / 0 failures / 0 errors / 0 skipped** | `NetworkAuditTest` 5/5, `CustomisationAuditTest` 3/3, `BanglaPhoneticTest` 11/11, `AutoCorrectUndoTest` 10/10 |
| Android APKs (`x86_64`) | **built** | `app-debug.apk` (59,759,442 B), `app-debug-androidTest.apk` (636,055 B) |
| GitHub Actions CI & Android Emulator (PR `#41`, `9973710`) | **16/16 executed checks green** (`ios` & `CodeRabbit` skipped) | Emulator run **`49872855165`** (`v2.x e2e + measurements (API 34 x86_64)`), `gate`, `CodeQL`, `desktop` (Windows/macOS/Linux), `keyboard`, `signed release (APK + AAB)`, `quality` |

## 2. Honest market-readiness verdict (vs Wispr Flow, Superwhisper, Handy, Gboard, VoiceInk)

- **Where Humming 2.0.0 leads or matches flagship peers:**
  - **Accuracy & speed on CPU:** `humming_best` hits **0.31% WER** on `clean` (vs `faster_whisper_small_en_cpu` 2.02% and `base.en` 2.95%) and **1.72%** on `test_other` (vs 5.5% / 6.19%); `humming_fast` delivers **0.93% clean WER at 0.09 RTF** (`86 ms` inference on a `3.5 s` clip in Stage 2 E2E) and `137` WPM pipeline speed.
  - **Privacy & architecture:** 100% offline by default across 5 platforms (Android IME, iOS app/keyboard, Windows/macOS/Linux desktop), zero telemetry (`NetworkAuditTest` 5/5), Whisper Mode (`-54 dB` VAD + auto-gain), offline Command Mode (`VoiceEdit` + Ollama/BYOK), dual-track offline Meeting Notepad, and authenticated local HTTP + MCP (`2024-11-05`) — distinguishing it from cloud-dependent **Wispr Flow** and **Gboard** (pixel-only offline), and giving broader platform reach than desktop-only **Handy** and Apple-only **Superwhisper** / **VoiceInk** (where VoiceInk was not in the Oct 2026 external source audit).
- **Honest gaps still remaining before broad consumer GA:**
  - **Developer jargon (`tech_dev_vocab`):** **9.95% (`humming_multi`)** and **10.45%–16.92%** across Best/Fast/Lite (vs `faster_whisper_small_en_cpu` 8.96%), showing custom-vocabulary biasing / hotword decoding still helps for dense CLI/framework terms.
  - **Heavy babble noise (`noisy_5db`):** **12.54% (`humming_multi`) / 14.43% (`humming_best`) / 22.68% (`humming_fast`) / 57.22% (`humming_lite`)** — Parakeet 0.6B beats both Whisper CPU baselines (`26.98%–36.25%`), while Moonshine tiny (`humming_lite`) degrades sharply under 5 dB multi-talker noise.
  - **Hardware & store verification:** Physical **iOS** and **Windows** hardware testing (and store distribution signing) remain needed outside Linux/Android emulator CI; CUDA GPU benchmark measurements were blocked by Colab GPU capacity refusals in this run.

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
