<p align="center">
  <a href="https://muhib-karim.github.io/humming-keyboard/">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/banner.png">
      <source media="(prefers-color-scheme: light)" srcset="docs/banner-light.png">
      <img src="docs/banner.png" alt="Humming Keyboard v3.3 — Speak naturally. Typed on your silicon." width="100%">
    </picture>
  </a>
</p>

<div align="center">

# Humming Keyboard

**Offline voice typing, suggestion-strip dot-matrix UI, dual-track meetings, native CLI & 11-tool MCP — on your silicon.**

<p align="center">
  <a href="#download"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/brand/btn-download-dark.svg"><source media="(prefers-color-scheme: light)" srcset="docs/assets/brand/btn-download-light.svg"><img src="docs/assets/brand/btn-download-dark.svg" alt="Download v3.3.0" height="40"></picture></a>&nbsp;
  <a href="https://muhib-karim.github.io/humming-keyboard/"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/brand/btn-site-dark.svg"><source media="(prefers-color-scheme: light)" srcset="docs/assets/brand/btn-site-light.svg"><img src="docs/assets/brand/btn-site-dark.svg" alt="Live Website and Sandbox" height="40"></picture></a>&nbsp;
  <a href="https://github.com/muhib-karim/humming-keyboard/releases/tag/v3.3.0"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/brand/btn-releases-dark.svg"><source media="(prefers-color-scheme: light)" srcset="docs/assets/brand/btn-releases-light.svg"><img src="docs/assets/brand/btn-releases-dark.svg" alt="All 16 Release Assets" height="40"></picture></a>&nbsp;
  <a href="#benchmarks"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/assets/brand/btn-benchmarks-dark.svg"><source media="(prefers-color-scheme: light)" srcset="docs/assets/brand/btn-benchmarks-light.svg"><img src="docs/assets/brand/btn-benchmarks-dark.svg" alt="Benchmarks and Proof" height="40"></picture></a>
</p>

[Website](https://muhib-karim.github.io/humming-keyboard/) · [Download](#download) · [Gallery](#screenshots) · [Benchmarks](#benchmarks) · [Compare](#compare) · [Launch Poster](#poster) · [User Guide](docs/USER_GUIDE.md)

[![Release](https://img.shields.io/github/v/release/muhib-karim/humming-keyboard?style=flat-square&color=A02E4F&labelColor=181715&label=Release)](https://github.com/muhib-karim/humming-keyboard/releases) [![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-181715?style=flat-square&labelColor=5C5750)](LICENSE) [![Platforms](https://img.shields.io/badge/Platforms-Win%20%C2%B7%20macOS%20%C2%B7%20Linux%20%C2%B7%20Android%20%C2%B7%20iOS-181715?style=flat-square&labelColor=5C5750)](#download) [![Offline Dictation](https://img.shields.io/badge/Dictation-100%25%20Offline%20%C2%B7%20Zero%20Telemetry-15693F?style=flat-square&labelColor=181715)](#privacy)

</div>

After setup, speech recognition and cleanup run on your device with zero account or telemetry. [See what connects and when](#privacy).

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-platforms-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-platforms-light.png">
    <img src="docs/showcase-platforms-dark.png" alt="Humming v3.3 across Windows, macOS, Linux, Android 14 IME, and iPhone" width="100%">
  </picture>
</p>

## Download v3.3.0 & Quickstart

<a id="download"></a><a id="install"></a>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-downloads-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-downloads-light.png">
    <img src="docs/showcase-downloads-dark.png" alt="Humming v3.3.0 multi-platform installers for Android, iOS, Windows, macOS, and Linux" width="100%">
  </picture>
</p>

| Platform | Direct Download (`v3.3.0`) | Alternate / Guide | First-Run Notes |
|---|---|---|---|
| **Android** 8.0+ (ARM64) | [`Humming-3.3.0.apk`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming-3.3.0.apk) (`~34.8 MB`) | [`Humming-3.3.0.aab`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming-3.3.0.aab) (`~39.1 MB`) | Enable Humming keyboard, grant mic, tap mic to fetch Fast (`104 MB`). |
| **iPhone / iPad** (iOS 16+) | [`Humming_3.3.0_unsigned.ipa`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_unsigned.ipa) (`~0.8 MB`) | [Sideload guide](docs/IOS_SIDELOAD.md) | Sideload with AltStore / Sideloadly / Xcode using Apple on-device speech. |
| **Windows** 10/11 x64 | [`Humming_3.3.0_x64-setup.exe`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_x64-setup.exe) (`~8.7 MB`) | [`Humming_3.3.0_x64_en-US.msi`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_x64_en-US.msi) (`~12.3 MB`) | Native WASAPI loopback; SmartScreen → **More info** → **Run anyway**. |
| **macOS** 11+ (Universal) | [`Humming_3.3.0_universal.dmg`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_universal.dmg) (`~25.5 MB`) | [`Humming_3.3.0_universal.app.tar.gz`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_universal.app.tar.gz) (`~26.1 MB`) | Drag to Applications, allow Mic & Accessibility; Open Anyway once. |
| **Linux** x86-64 | [`Humming_3.3.0_amd64.AppImage`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_amd64.AppImage) (`~95.3 MB`) | [`Humming_3.3.0_amd64.deb`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/Humming_3.3.0_amd64.deb) (`~18.7 MB`) | `chmod +x` AppImage or `sudo apt install`; PipeWire loopback built in. |

**Verified artifacts:** [`SHA256SUMS.txt`](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.3.0/SHA256SUMS.txt) · [`v3.3.0` Release Notes (16 assets)](https://github.com/muhib-karim/humming-keyboard/releases/tag/v3.3.0) · Live feeds: [`latest.json`](https://muhib-karim.github.io/humming-keyboard/updates/latest.json) · [`android.json`](https://muhib-karim.github.io/humming-keyboard/updates/android.json)

### Quickstart & Native CLI

<a id="quickstart"></a>

Desktop dictation: hold `Ctrl+Shift+Space` (`Cmd+Shift+Space` on macOS) or double-tap for **Smart Lock**. On terminal / agents:

```sh
humming transcribe call.wav --json     # offline WAV speech-to-text on your CPU/GPU
humming mcp                            # 11-tool MCP JSON-RPC 2.0 server over stdio
humming cleanup "um ship at 3, no 4pm" # deterministic Clean Mode + DevVocab transform
humming bangla "ami bangla likhi"      # Avro phonetic Bangla -> আমি বাংলা লিখি
humming status                         # check local-api.json loopback server & models
```

<details>
<summary><strong>SHA-256 Checksums, Android Signing Certificate &amp; Update Channels</strong></summary>

```sh
sha256sum -c SHA256SUMS.txt --ignore-missing
apksigner verify --print-certs Humming-3.3.0.apk
# Signer #1 certificate SHA-256 digest:
# 8c8b68bbe63aa42a856159aaa5b0c90cd954eef78a980d39bcb66941753e1fc6
```

- Android APK & AAB releases are CI-gated against upload cert `8C:8B:68:BB:...:3E:1F:C6` ([docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md)).
- Update feeds (`latest.json`, `android.json`) are generated by [`scripts/assemble_release.py`](scripts/assemble_release.py) and mirrored to `https://muhib-karim.github.io/humming-keyboard/updates/` (desktop verifies Ed25519 minisign; Android checks SHA-256 + signer; `.deb` notifies; sideloaded `.ipa` updates manually; [docs/RELEASING.md](docs/RELEASING.md)).

</details>

## What's New in v3.3

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-features-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-features-light.png">
    <img src="docs/showcase-features-dark.png" alt="Humming v3.3 capabilities: Botless Meetings, CLI and 11-tool MCP, Smart Double-Tap Lock, DevVocab, and Android Avro Bangla" width="100%">
  </picture>
</p>

- **Unified Suggestion-Strip 7-Row Dot-Matrix Voice UI (All 5 Platforms)**: Tapping or holding the mic keeps keyboard keys stationary and visible while morphing the top suggestion strip into an Atelier Rose Garnet dot-matrix waveform (`VoiceDotScope.kt`, `DotScopeView.swift`, `dot-scope.ts`) with `✕` cancel, `✓` finish/spinner, and reduced-motion safety.
- **Shared Spoken Numbers ITN & FastAnything Core (`core/testdata/spoken_numbers_vectors.json`)**: 57 cross-platform ITN parity vectors + zero-regex `spoken_numbers.rs`, `dot_scope.rs`, and `cleanup_fast.rs` (Rust + C-ABI + WASM, zero new crates).
- **Hex Mobile & Desktop Parity**: `SteadyStrip` slot stabilization, `JustCopied` fresh-copy chip, spacebar hold-to-dictate & iOS trackpad cursor slide, delete-slide word deletion, accelerating `HeldDeleteWords`, Undo dictation chip, opt-in Quick Settings tile & synthesized sound cues, **`Ctrl/Cmd+K` Quick Palette**, **Tray Speech Model Switcher**, and **`POST /v1/process` + 11-tool MCP**.
- **Zero-CVE `sherpa-onnx 2.0.4` & `tauri 2.13.1` Stack**: Inherited from `v3.2.0` (`0` open Dependabot alerts), dual-track botless meetings, and Fat-LTO Rust + WASM (**289.01×** BK-Tree autocorrect, **5.86×** Avro Bangla, **1.47×** VAD, **-5.47%** Tech WER).

## Walkthroughs & Screenshots

<a id="screenshots"></a>

| Desktop Dictation | Android 14 Dictation | iPhone Walkthrough |
|:---:|:---:|:---:|
| <a href="docs/screenshots/desktop_dictation.gif"><img src="docs/screenshots/desktop_dictation.gif" width="300" alt="Desktop dictation walkthrough GIF"></a> | <a href="docs/screenshots/android_dictation.gif"><img src="docs/screenshots/android_dictation.gif" width="175" alt="Android dictation walkthrough GIF"></a> | <a href="docs/screenshots/ios_walkthrough.gif"><img src="docs/screenshots/ios_walkthrough.gif" width="175" alt="iOS dictation walkthrough GIF"></a> |

| Desktop (Win · macOS · Linux) | Android 14 IME (Inline Voice Strip) | iPhone (iOS 16+ App & Extension) |
|:---:|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop_meetings_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/desktop_meetings.png"><img src="docs/screenshots/desktop_meetings_dark.png" width="330" alt="Desktop Dual-Track Meeting Notepad"></picture> | <img src="docs/screenshots/emulator_voice_listening.png" width="190" alt="Android 14 Atelier inline voice strip listening"> | <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/ios_dictate_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/ios_dictate.png"><img src="docs/screenshots/ios_dictate_dark.png" width="190" alt="iPhone on-device dictation app"></picture> |

<details>
<summary><strong>More Captures (Desktop Home, Settings, Android Typed &amp; iPhone Keyboard)</strong></summary>

| Desktop Home | Desktop Settings | Android Typed | iPhone Keyboard |
|:---:|:---:|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop_home_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/desktop_home.png"><img src="docs/screenshots/desktop_home_dark.png" width="240" alt="Desktop Home"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop_settings_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/desktop_settings.png"><img src="docs/screenshots/desktop_settings_dark.png" width="240" alt="Desktop Settings"></picture> | <img src="docs/screenshots/emulator_typed.png" width="140" alt="Android typed field"> | <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/ios_keyboard_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/ios_keyboard.png"><img src="docs/screenshots/ios_keyboard_dark.png" width="140" alt="iOS keyboard extension"></picture> |

</details>

## Signal Flow & Benchmarks

<a id="benchmarks"></a>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-pipeline-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-pipeline-light.png">
    <img src="docs/showcase-pipeline-dark.png" alt="Humming v3.3 on-device pipeline: Capture, 80 Hz HPF + Sinc DSP, ONNX ASR, FastAnything Core, and Output" width="100%">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-benchmarks-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-benchmarks-light.png">
    <img src="docs/showcase-benchmarks-dark.png" alt="Humming v3.3 WER accuracy, 8.7 MB installer footprint, FastAnything WASM speedups, and DevVocab A/B gate" width="100%">
  </picture>
</p>

| Model & Runtime | `test-clean` (n=30) | `test-other` (n=30) | `noisy_5db` | `tech_dev_vocab` | Clean RTF | Peak Memory |
|---|---:|---:|---:|---:|---:|---:|
| **Humming Best** (Parakeet 0.6B v2 int8, CPU) | **0.31%** | 1.51% | 11.23% (11.02% HPF) | 9.95% → 8.96% | 0.104 | 1,236 MB RSS |
| **Humming Multi** (Parakeet 0.6B v3 int8, CPU · 25 EU) | 0.62% | **1.08%** | 12.74% (11.88% HPF) | 9.95% → 8.96% | 0.090 | 1,259 MB RSS |
| **Humming Fast** (Parakeet 110M int8, CPU default) | 0.93% | 2.38% | 22.68% (21.81% HPF) | 14.93% → 13.43% | 0.030 | 480 MB RSS |
| **Humming Lite** (Moonshine v2 tiny int8, CPU) | 3.42% | 9.29% | 60.26% | 17.41% | **0.025** | **184 MB RSS** |
| `faster-whisper large-v3-turbo` (T4 GPU float16) | 1.09% | 1.73% | **10.37%** | **5.97%** | 0.041 | 1,815 MB VRAM |

> **Methodology & honest scope:** Multi-condition figures measured on AMD EPYC 7B12 (CPU) & NVIDIA Tesla T4 (GPU) in [`v2-colab-multicondition-wer.json`](docs/bench/v2-colab-multicondition-wer.json); treat small splits (`±0.5%`) carefully. CUDA `large-v3-turbo` still leads on dense synthetic dev jargon (`5.97%` vs `8.96%`) and 5 dB babble (`10.37%` vs `11.02%`).

<details>
<summary><strong>Full Raw Benchmark Tables (200-Clip LibriSpeech, 8-Model Matrix, v3 A/B Gate, FastAnything WASM &amp; Android Emulator)</strong></summary>

- **Full 200-clip CPU run (`sherpa-onnx 1.13.8`, 28 Oct 2026)**: Best **1.77% WER** (`0.0949` RTF, `671 ms`, `482 MB`), Multi **2.24%** (`0.0956` RTF, `487 MB`), Fast **2.72%** (`0.0299` RTF, `217 ms`, `104 MB`), Balanced **3.11%** (`0.0376` RTF, `111 MB`), Lite **4.51%** (`0.0206` RTF, `30 MB`) — raw outputs in [`docs/BENCHMARKS.md`](docs/BENCHMARKS.md), [`docs/bench/ci-37204875974-wer.json`](docs/bench/ci-37204875974-wer.json), and [`AUDIT.md`](AUDIT.md).
- **8-Model Multi-Condition + Whisper -30 dB Gain**: `faster-whisper small.en` CPU (`2.02%` clean, `0.336` RTF, `810 MB` RSS), `base.en` CPU (`3.11%` clean, `0.227` RTF); Whisper `-30 dB` gain improves Best `0.47% → 0.31%` and Fast `1.24% → 1.09%`.
- **v3 A/B Gate ([`v3-ab-gate.json`](docs/bench/v3-ab-gate.json), 2026-12-18)**: Expanded `vocab.rs` cuts `tech_dev_vocab` (`gTTS` fallback vs `edge-tts` in [`v2.1-ab-gate.json`](docs/bench/v2.1-ab-gate.json)) by **`-5.47%`** on Fast (`16.42% → 10.95%`) and **`-2.48%`** on Best (`11.44% → 8.96%`) with `0.00%` clean/other regression; 80 Hz HPF reduces Fast `noisy_5db` (`22.68% → 20.73%`).
- **FastAnything WASM Parity ([`v3-fastanything-bench.json`](docs/bench/v3-fastanything-bench.json))**: 8k BK-Tree Autocorrect **289.01×** (`1429.92 → 4.95 µs/op`), Avro Bangla 200-sentence **5.86×** (`1437.48 → 245.15 µs/op`), 10s VAD **1.47×** (`276.96 → 187.80 µs/op`).
- **Headless E2E & Android 14 Emulator ([`v3-colab-headless-e2e.json`](docs/bench/v3-colab-headless-e2e.json), [`emulator-run39713465586/`](docs/bench/emulator-run39713465586/))**: Cold start `605 ms` median, Fast model load `1,017 ms` (`867 ms` reload), first decode `97 ms`; PulseAudio virtual loopback discovers `[You]`/`[Remote]` and boosts Whisper `-30.00 → -21.94 dBFS`.

</details>

## How Humming Compares

<a id="compare"></a>

| Product | Offline Default | Mobile IME & iOS | Botless Meetings | CLI, Streams & Local MCP | Win `.exe` Size | Price & License |
|---|---|---|---|---|---:|---|
| **Humming v3.3** | ✅ Parakeet / Apple on-device | ✅ Android IME + iOS | ✅ Dual-track `[You]`+`[Remote]` | ✅ CLI, `/v1/process`, `/v1/streams`, **11-tool MCP** | **8.7 MB** | **$0 · Apache-2.0** |
| **Hex (Anomaly)** | ✅ Local Rust + GPU | ◐ Mobile in dev / TestFlight | ◐ Labs Meetings (macOS) | ✅ CLI, `hex mcp` stdio, `/streams` | 77.2 MB | $0 · MIT |
| **Superwhisper** | ✅ Local models | ◐ App · No full IME | ◐ File transcription | — None | Closed | Free local / $8.49 mo |
| **Wispr Flow** | — Cloud ASR | ◐ Cloud keyboard | ◐ Cloud Notetaker | — None | Closed | 2k/wk free / $12–15 mo |
| **Granola** | — Cloud ASR + LLM | ◐ Companion only | ◐ Cloud · No call bot | ◐ Cloud MCP | 171.4 MB | Freemium / Paid |
| **Handy** | ✅ Whisper / Parakeet | — Desktop only | — None | — None | Open | $0 · MIT |

> Verified from public docs & release feeds in **[COMPETITORS.md](COMPETITORS.md)**. **Where Humming still trails:** offline Bangla voice dictation isn't available yet (Avro Bangla is phonetic typing), desktop commits final text on hotkey release with rolling overlay drafts rather than token-by-token live paste into external editors, macOS remote meeting audio requires a virtual loopback device (BlackHole), and iOS ships as an unsigned sideload IPA.

## v3.3 Launch Poster

<a id="poster"></a>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/poster.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/poster-light.png">
    <img src="docs/poster.png" alt="Humming Keyboard v3.3 Launch Poster" width="100%">
  </picture>
</p>

## Privacy, Build & Release Index

<details id="privacy">
<summary><strong>Privacy, Network Audit &amp; Loopback Security</strong></summary>

No account, no analytics, no ads, and no Humming cloud ASR. Full policy: [privacy policy](https://muhib-karim.github.io/humming-keyboard/privacy.html) ([play/PRIVACY_POLICY.md](play/PRIVACY_POLICY.md)).

- **Static & Loopback Isolation**: Android CI runs `NetworkAuditTest` to reject unapproved network APIs outside model download, opt-in Openverse GIF search, opt-in BYOK AI text cleanup, and opt-in update checks. Desktop HTTP (`/v1/transcribe`, `/v1/process`, `/v1/cleanup`, `/v1/streams`, `/v1/meetings`, `/v1/history`) and 11-tool MCP (`POST /mcp`) bind strictly to `127.0.0.1` with `local-api.json` Bearer auth; `humming mcp` runs strictly on stdio.
- **Optional Internet Features (off by default)**: one-time sherpa-onnx SHA-256 model download; opt-in APK / desktop update checks; Openverse GIF search words; BYOK AI text cleanup/synthesis (text only, never audio; disabled in incognito); Android OS Online voice mode (passes audio to phone speech service, including password/incognito unless Offline is kept). See [desktop/README.md#privacy-and-network-access](desktop/README.md#privacy-and-network-access).

</details>

<details id="build-from-source">
<summary><strong>Build from Source &amp; CI Workflows</strong></summary>

```sh
git clone https://github.com/muhib-karim/humming-keyboard.git && cd humming-keyboard
(cd keyboard && sh gradlew :app:testDebugUnitTest :app:assembleDebug)   # Android (JDK 17, SDK 36)
(cd core && cargo test --no-default-features --lib)                    # shared Rust core
(cd rust/humming-core && cargo test --locked --lib)                    # FastAnything core
(cd desktop && npm ci && npm run build && cd src-tauri && cargo test)  # Tauri v2 desktop + CLI
(cd ios/HummingCore && swift test)                                     # Swift core rules
python3 -m unittest discover -s scripts -p 'test_*.py'                 # release & site checks
```

CI (`.github/workflows/`): `ci.yml`, `keyboard.yml`, `android-emulator.yml`, `quality.yml` (ktlint, detekt, gitleaks, site check), `codeql.yml`, `android-release.yml`, `desktop.yml`, `ios.yml`, `screens.yml`, `wer-bench.yml`, `release.yml`, `pages.yml`.

</details>

<details>
<summary><strong>Earlier Releases (v3.1 → v1.7) &amp; Documentation Index</strong></summary>

- **Release History ([`CHANGELOG.md`](CHANGELOG.md))**: `v3.1` added `humming` CLI + `humming mcp` stdio, `/v1/streams`, 10-tool MCP, Smart Double-Tap Lock, WAV transcription, and Atelier visual showcase; `v3.0` introduced FastAnything (`humming-core-fast`), 3-way `DevVocab` + Bangla + Snippet parity, Dual-Track Catch Me Up, and Atelier Ink & Alabaster; `v2.0` added Dual-Track Botless Meetings, loopback MCP, live overlay drafts, and Whisper Mode; `v1.9` added Command Mode and local HTTP API; `v1.8` added VoiceEdit across 36 vectors + Parakeet Multilingual; `v1.7.x` added spoken lists, Avro Bangla QWERTY, and Android 14 CI emulator gates.
- **Docs**: [User Guide](docs/USER_GUIDE.md) · [Architecture](docs/ARCHITECTURE.md) · [Benchmarks](docs/BENCHMARKS.md) · [Brand & Design](docs/BRAND.md) · [Release Readiness](docs/RELEASE_READINESS.md) · [Device Checks](docs/DEVICE_CHECKS.md) · [Static Analysis](docs/ci/STATIC_ANALYSIS.md) · [Coverage](docs/ci/COVERAGE.md) · [All Docs](docs/README.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [Code of Conduct](CODE_OF_CONDUCT.md).

</details>

## Support & Licence

Free and **Apache-2.0** ([`LICENSE`](LICENSE), [`NOTICE`](NOTICE)). Support independent development & code-signing certificates via **[Buy Me a Coffee](https://buymeacoffee.com/muhib.karim)**.

- **FlorisBoard** (Apache-2.0): Copyright (C) 2020-2025 The FlorisBoard Contributors ([`keyboard/LICENSE`](keyboard/LICENSE), [`keyboard/NOTICE-HUMMING.md`](keyboard/NOTICE-HUMMING.md); Humming is not affiliated with FlorisBoard).
- **Speech & Core Stack**: **NVIDIA Parakeet** (`CC-BY-4.0`) via **sherpa-onnx** (Apache-2.0), **ONNX Runtime** (MIT), **Silero VAD** (MIT), **AOSP** word lists (Apache-2.0), **Tatoeba** (CC BY 2.0 FR) & **Mozilla Common Voice** (CC0) counts (`hlm_en.bin`), **Noto Emoji** (Apache-2.0) + **Bangers** (OFL-1.1), clean-room Avro Bangla phonetic conventions, and [`keyboard/LICENSES.md`](keyboard/LICENSES.md).
