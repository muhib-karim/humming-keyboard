<p align="center"><a href="https://muhib-karim.github.io/humming-keyboard/"><img src="docs/banner.png" alt="Humming Keyboard v3.0 — Speak naturally. Typed on your silicon." width="100%"></a></p>

<div align="center">

# Humming Keyboard

**Offline voice typing, right where you write.**

Speak a message, note, or list on Windows, macOS, Linux, Android, and iPhone — transcribed and cleaned on your own silicon, with no account required.

[Website](https://muhib-karim.github.io/humming-keyboard/) · [Download v3.0.0](#install) · [Multi-Platform Gallery](#screenshots) · [Benchmarks](#benchmarks) · [Privacy](#privacy) · [Quickstart](#quickstart) · [User Guide](docs/USER_GUIDE.md)

[![Release](https://img.shields.io/github/v/release/muhib-karim/humming-keyboard?style=flat-square&color=A02E4F&labelColor=181715&label=Release)](https://github.com/muhib-karim/humming-keyboard/releases) [![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-181715?style=flat-square&labelColor=5C5750)](LICENSE) [![Platforms](https://img.shields.io/badge/Platforms-Win%20%C2%B7%20macOS%20%C2%B7%20Linux%20%C2%B7%20Android%20%C2%B7%20iOS-181715?style=flat-square&labelColor=5C5750)](#install) [![Offline Dictation](https://img.shields.io/badge/Dictation-100%25%20Offline%20%C2%B7%20Zero%20Telemetry-15693F?style=flat-square&labelColor=181715)](#privacy)

</div>

After setup, speech recognition and Clean mode run on your device by default. Model downloads and update checks are separate from dictation. [See what connects and when](#privacy).

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-platforms-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-platforms-light.png">
    <img src="docs/showcase-platforms-dark.png" alt="Humming v3.0 across Windows, macOS, Linux, Android 14 IME, and iPhone" width="100%">
  </picture>
</p>

## From speech to text

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-pipeline-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-pipeline-light.png">
    <img src="docs/showcase-pipeline-dark.png" alt="Humming v3.0 on-device speech-to-text pipeline: Audio capture, 80 Hz HPF and Silero VAD, Parakeet ASR on sherpa-onnx, DevVocab and Clean Mode rules, and direct insertion" width="100%">
  </picture>
</p>

| Mode | Spoken input → Result | How it runs |
|---|---|---|
| **Clean Mode** | `"Um, meet at 3, no, 4pm."` → `"Meet at 4pm."` | Built-in cleanup rules remove fillers, stutters, and self-corrections; turn Clean mode off to keep verbatim speech. |
| **Dev Vocab** | `"Deploy with cube cuddle and graph Q L over gRPC protobuff"` → `"Deploy with kubectl and GraphQL over gRPC Protobuf"` | 82 compound phrase rules, 153 dev terms, 432 stop-word guards, OSA transposition matching, plus custom `spoken -> written` entries and `{date}`/`{time}`/`{clipboard}` snippets. |
| **Command Mode & Voice Edit** | `"change Tuesday to Wednesday"` or highlight + hold `Ctrl+Shift+E` (`Cmd+Shift+E` on Mac) + `"make this shorter"` | Deterministic offline `VoiceEdit` on all platforms; optional local Ollama or BYOK rewrite on desktop. |
| **Botless Meetings** | Mic (`[You]`) + OS loopback (`[Remote]` via WASAPI / PipeWire / BlackHole) → split-pane Notes + Live Transcript | Speaker filters, **Catch Me Up** digests, and Ask Across Meetings with `[Title · MM:SS · Speaker]` citations — zero call bots, zero cloud audio. |
| **Avro Bangla** | `ami bangla likhi` → `আমি বাংলা লিখি` | Offline Avro phonetic transliteration across Android QWERTY, Desktop utility card, and iOS Quick Pad (phonetic typing, not Bangla voice dictation). |

- **Android:** Tap the mic in the Humming keyboard, speak, then tap again to finish in the active text field.
- **iPhone and iPad:** Dictate in the Humming app, then insert the result using the keyboard extension or copy and paste.
- **Windows, macOS and Linux:** Hold a shortcut to dictate into the focused app, or use **Try it here** in Humming.
  Automatic paste depends on system permissions and desktop environment.

[See the app screens](#screenshots) · [Compare speech models and test results](#benchmarks)

## Highlights

- **Offline after setup.** Android and desktop can dictate in English or use the Multilingual model for English
  and 24 other European languages. Bangla phonetic typing on Android is not Bangla dictation. iPhone and iPad
  require Apple's on-device U.S. English recogniser and do not fall back to online recognition.
- **No account or word quota.** On desktop you can set a recording limit. Longer dictations use more memory
  because desktop buffers audio until you stop.
- **Drafts while you speak.** Android and desktop can preview words as you dictate; on iPhone the draft appears
  in the Humming app.
- **Clean text.** Clean mode removes fillers and stutters and applies self-corrections ("3, no, 4pm" → "4pm");
  Accuracy mode also removes hedge fillers. Lists by voice, "scratch that", custom words with spoken → written
  replacements, spoken punctuation and voice commands on all platforms.
- **A full keyboard on Android.** Prediction in six languages with an on-device neural model for English, glide typing,
  emoji search, stickers, clipboard history, themes, one-handed, floating and split layouts. Built on FlorisBoard.
- **Measured accuracy.** 1.77 % (Best), 2.24 % (Multilingual, 25 EU languages) and 2.72 % (Fast, default) word error
  rate on LibriSpeech test-clean (200 clips), with the script and raw output in this repository ([Benchmarks](#benchmarks)).
- **Private, and checked in code.** No analytics, no ads. An Android source test checks app and library files for
  direct network APIs outside a short list. It is not a runtime network monitor ([Privacy](#privacy)).

### New in 3.0: FastAnything Engine, 3-Way Parity, Meeting Notepad Pro & Atelier Design

- **Unified Shared Core & FastAnything (`core/`, `rust/humming-core/`, `desktop/`)**: Consolidated text cleanup into `humming_core::text_cleanup`, wired `humming-core-fast` into `core/src/vocab.rs` (`OnceLock` buckets + Damerau-Levenshtein) and desktop runtime (`POST /v1/bangla`, `POST /v1/autocorrect`, 8-tool MCP `/mcp` server adding `humming_transliterate_bangla`, `humming_autocorrect`, and `humming_catchup_meeting`), and added single-pass `{date}`/`{time}`/`{clipboard}` snippets + per-app `AppProfile` formatting.
- **3-Way Platform Parity & Shared Vectors (`core/testdata/`, `keyboard/`, `ios/HummingCore/`)**: Synchronized `DevVocab` (82 compound phrase rules, 153 dev terms, 432 stop-word guards, OSA transposition matching), Avro `BanglaPhonetic`, and `{date}`/`{time}`/`{clipboard}` snippets across Rust, Kotlin, and Swift (`core/testdata/{dev_vocab,bangla,snippet}_vectors.json`).
- **Botless Meeting Notepad Pro & Offline Bangla Utilities (`desktop/`, `ios/`)**: Added speaker track filtering (`All`/`[You]`/`[Remote]`), **Catch Me Up** timed digests, smart title suggestions, `.json` + `.md` exports, an offline **Avro Bangla Phonetic Utility** card on Desktop, and a collapsible **Bangla Phonetic Quick Pad** on iOS.
- **Atelier Ink & Alabaster (`DESIGN.md` v3.0, `play/site/`)**: Unified light/dark design tokens (`System`/`Light`/`Dark` toggle) across Desktop, matte floating Overlay pill, iOS, 5 WCAG-verified Android themes (adding `humming_atelier_light` & `humming_obsidian_dark`), regenerated brand graphics, and the 10-mode interactive GitHub Pages site.
- **Signal Processing, Reliability & Multi-Condition Benchmark (`core/src/dsp.rs`, `docs/bench/`)**: Hann-windowed sinc resampling, always-on 80 Hz HPF, idle model RAM unload, `cpal` audio cues, hardened Android emulator Compose waiting & `AutoCorrectUndo` tests, plus the committed v2.1 8-model CPU + NVIDIA Tesla T4 GPU benchmark ([`v2-colab-multicondition-wer.json`](docs/bench/v2-colab-multicondition-wer.json): `humming_best` **0.31% clean**, `humming_multi` **1.08% test-other**) and v3.0 Colab verification:
  - [`v3-fastanything-bench.json`](docs/bench/v3-fastanything-bench.json) (`wasm-node`, `parity_verified: true`): **289.01x** faster 8k BK-Tree autocorrect (`1429.92 -> 4.95 us/op`), **5.86x** faster Bangla 200-sentence batch (`1437.48 -> 245.15 us/op`), **1.47x** faster 10 s VAD (`276.96 -> 187.80 us/op`).
  - [`v3-ab-gate.json`](docs/bench/v3-ab-gate.json) (`AMD EPYC 7B12`, `2026-12-18`): expanded `vocab.rs` lowers `tech_dev_vocab` by **`-5.47%`** on `humming_fast` (`16.42% -> 10.95%`) and **`-2.48%`** on `humming_best` (`11.44% -> 8.96%`) with `0.00%` clean/test-other regression (`clean` `0.93%` / `0.31%`, `test_other` `2.59%` / `1.51%`; note `tech_dev_vocab` used `gTTS` fallback vs neural `edge-tts` in [`v2.1-ab-gate.json`](docs/bench/v2.1-ab-gate.json)), and 80 Hz HPF reduces `noisy_5db` on Fast (`22.68% -> 20.73%`).
  - [`v3-colab-headless-e2e.json`](docs/bench/v3-colab-headless-e2e.json) + workspace suites: `core` **81/81**, `rust/humming-core` **6/6**, `desktop/src-tauri` **91/91**, headless PulseAudio virtual-loopback E2E (`version: "3.0.0"`, `8` MCP tools, Whisper `-30.00 -> -21.94 dBFS`), and Playwright 9-viewport QA (`0` overflow / `0` errors).

<details>
<summary><strong>New in 2.0: Dual-Track Botless Meetings, Built-in Local MCP, Live Drafts &amp; Whisper Mode</strong></summary>

- **Dual-track botless Meeting Notepad (`audio.rs`, `meetings.rs`)**: capture your mic (`[You]`) and system audio
  (`[Remote]`) simultaneously: via native Windows WASAPI output loopback or Unix/macOS monitor/BlackHole inputs: with
  a live audio meter, `[Title · MM:SS · Speaker]` Ask citations, and one-click `.md` download. Zero call bots, zero cloud audio.
- **Built-in Local MCP Server (`mcp.rs`, `local_api.rs`)**: opt-in `127.0.0.1` Bearer-auth server adds JSON-RPC 2.0
  `POST /mcp` (`humming_list_meetings`, `humming_get_meeting`, `humming_search_meetings`, `humming_list_history`,
  `humming_cleanup_text`), `GET /v1/meetings`, and `GET /v1/history`, plus one-click `Copy MCP config` for Claude/Cursor.
- **Live Overlay Drafts & Whisper Mode (`stt.rs`, `overlay.ts`)**: watch rolling 1.4 s non-blocking draft words inside
  the `360x88` frosted overlay pill, and toggle Whisper Mode (`-54 dB` VAD + auto-gain) for soft late-night voice.
- **Local Productivity Stats & Window Context (`history.rs`, `focus.rs`, `llm.rs`)**: Home shows on-device Words
  Dictated, Avg WPM, Time Saved, and Median Latency alongside the active accelerator badge (`CPU`/`CoreML`/`DirectML`/`CUDA`);
  Command Mode and AI polish optionally forward the active window title to local Ollama / BYOK; Dictionary includes
  starter per-app tone presets; History supports `.md` export.
- **Repo hygiene & v2.0 Launch Poster**: consolidated `AGENTS.md` + 5 `.agents/skills/`, zero-warning script checks, and
  updated [docs/poster.png](docs/poster.png) + interactive 8-mode homepage.

</details>

<details>
<summary><strong>New in 1.9: Command Mode, Offline Botless Meetings, Local HTTP API, GPU Provider &amp; Android ICU Fix</strong></summary>

- **Command Mode & Per-App Tone** (desktop): highlight text in any app, hold `Ctrl+Shift+E` (`Cmd+Shift+E` on Mac),
  and speak your edit ("make this shorter", "polite email reply", "change Tuesday to Thursday"). Runs via **100% local
  Ollama**, optional BYOK OpenAI / Anthropic / Gemini (HTTPS enforced for remote hosts), or deterministic offline
  `VoiceEdit` fallback. Per-app tone rules (`Slack -> casual`, `Mail -> email`, `Code -> technical`) plus CSV
  dictionary import/export and one-click **"Teach word"** from History.
- **Offline Botless Meeting Notepad & Ask Across Meetings** (desktop): zero call bots, zero cloud audio. Captures 12s
  chunks from mic or OS loopback/monitor device into a split-pane workspace (**Your Notes** + **Live Transcript**),
  synthesizes structured Markdown via local Ollama / BYOK / deterministic offline digest, and searches across every
  saved meeting with `[Title · MM:SS]` citations.
- **Re-Paste Shortcut, GPU Accelerator & Local HTTP API** (desktop): global re-paste last dictation shortcut
  (`Ctrl+Shift+V` / `Cmd+Shift+V`), optional CoreML / DirectML / CUDA provider with automatic CPU fallback, glassmorphic
  animated floating pill with live elapsed timer, and an opt-in `127.0.0.1` Bearer-auth HTTP API (`/health`,
  `/v1/transcribe`, `/v1/cleanup`).
- **Android offline dictation crash fix (#22)**: removed unsupported `Pattern.UNICODE_CHARACTER_CLASS` from
  `VoiceEdit.kt` (verified on Android 14 emulator via `ImeSmokeTest.voiceEditRunsOnAndroidArt`) and hardened
  `CrashDialogActivity` clipboard copy for large logs.
- **Launch poster**: [docs/poster.png](docs/poster.png).

</details>

<details>
<summary><strong>New in 1.8: edit by voice, two more speech models, Handy and Amical compared</strong></summary>

- **Edit by voice** on Android, iPhone and desktop. Say a whole utterance such as "change Tuesday to Wednesday",
  "delete the word really", "capitalize monday" or "undo that", and Humming edits the text you already have instead of
  typing the words. It only acts when the whole utterance is the command (at most 14 words) and the word you name is
  really there; otherwise the words are typed as normal dictation ("change the oil to synthetic" stays text). One rule
  set in the shared Rust core, ported to Kotlin and Swift, all checked against the same 36 test cases
  (`core/testdata/voice_edit_vectors.json`). On desktop it edits only Humming's own last insertion, in the same app.
  On by default, with a switch ("Edit by voice") on every platform.
- **Two new speech models.** *Multilingual* (NVIDIA Parakeet TDT 0.6B v3, int8) types 25 European languages on Android
  and desktop (phones with 6 GB of memory or more); the English clean-up rules are switched off for it. *Balanced* on
  desktop (Moonshine base, int8) uses less memory than Fast, at slightly lower accuracy and speed. Fast stays the
  default.
- **Every model measured in one run** with the app's own speech engine (LibriSpeech test-clean, first 200 clips): Best
  1.77 %, Multilingual 2.24 %, Fast 2.72 %, Balanced 3.11 %, Lite 4.51 % word error rate, with speed and memory, in
  [docs/BENCHMARKS.md](docs/BENCHMARKS.md).
- **Compared with the open-source desktop apps Handy and Amical** in [COMPETITORS.md](COMPETITORS.md).

</details>

<details>
<summary><strong>New in 1.7.1: checked on a real Android, measured, gated</strong></summary>

No new features; 1.7.1 proves what 1.7.0 does ([changelog](CHANGELOG.md)).

- **An emulator test for every keyboard change** ([`android-emulator.yml`](.github/workflows/android-emulator.yml), on
  pushes and pull requests that touch `keyboard/`): Android 14
  emulator, Humming switched on as the keyboard, its settings opened, "hello" typed by tapping its own keys. The
  screenshots below come from that job, only scaled down.
- **Measured on that emulator**: cold start and voice-model load time ([table](#on-an-android-emulator)).
- **More unit tests** for model download and verification, settings, language switching and each clean-up step:
  line coverage of Humming's own Android code 42.2 % → 48.2 % ([docs/ci/COVERAGE.md](docs/ci/COVERAGE.md)).
- **Quality gates**: ktlint, detekt and Android lint (with baselines of the issues that predate 1.7.1), gitleaks over
  the whole history, CodeQL, Dependabot ([docs/ci/STATIC_ANALYSIS.md](docs/ci/STATIC_ANALYSIS.md)).

</details>

<details>
<summary><strong>New in 1.7: dictation lists, Bangla phonetic typing &amp; accessibility</strong></summary>

From the teardowns of [keyboards](COMPETITORS.md#gap-list-ranked) and [dictation apps](COMPETITORS.md#dictation-gap-list-ranked):

- **Dictation like the dictation apps** (Android, desktop, iPhone): say "bullet point" to start a list item, or dictate
  "first, ... second, ..." and get bullets; "scratch that" drops the sentence before it; a custom-words line
  `spoken -> written` replaces what you say (`cube cuddle -> kubectl`, `my sig -> Best, Sam`); filler removal has its
  own switch, on by default.
- **Bangla phonetic typing**: add Bengali with a QWERTY layout and type the way Avro and Ridmik users do
  (`ami bangla likhi` → আমি বাংলা লিখি); space or punctuation types the Bangla word, the Latin word stays one tap away.
- **Dictation that fits the sentence**: dictating into the middle of a line lowercases a common first word, skips the
  space after an opening bracket or quote, and drops the final period when the sentence carries on.
- **More spoken punctuation**: "colon", "semicolon", "open/close quote", "open/close bracket", "ellipsis" and
  "delete last word", the same on Android, desktop and iPhone.
- **Accessibility and security**: AA contrast tokens on every platform, a 48 dp Clean/Verbatim switch with TalkBack
  roles, and the exported "copy to clipboard" share target no longer opens Humming's own files.

</details>

## Screenshots

### Desktop — Windows, macOS & Linux

Theme-adaptive captures automatically match GitHub light and dark mode.

| Home & On-Device Telemetry | Meeting Notepad Pro (Dual-Track) | Settings, Local API & MCP |
|:---:|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop_home_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/desktop_home.png"><img src="docs/screenshots/desktop_home_dark.png" width="320" alt="Desktop Home in Atelier Ink and Alabaster"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop_meetings_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/desktop_meetings.png"><img src="docs/screenshots/desktop_meetings_dark.png" width="320" alt="Desktop offline dual-track Meeting Notepad Pro"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop_settings_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/desktop_settings.png"><img src="docs/screenshots/desktop_settings_dark.png" width="320" alt="Desktop settings, AI polish, local HTTP API and MCP server"></picture> |

### Android 14 IME — Atelier Ink & Alabaster

| Typed Output & Smartbar | Atelier Voice Strip (Listening) | Settings Home |
|:---:|:---:|:---:|
| <img src="docs/screenshots/emulator_typed.png" width="210" alt="Android 14 emulator typing with Humming keyboard"> | <img src="docs/screenshots/emulator_voice_listening.png" width="210" alt="Android v3.0 Atelier voice strip listening"> | <img src="docs/screenshots/emulator_settings_home.png" width="210" alt="Android settings home on emulator"> |

### iPhone — iOS 16+ App & Keyboard Extension

| Dictate App (Offline Speech) | Keyboard Extension | Settings & Bangla Quick Pad |
|:---:|:---:|:---:|
| <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/ios_dictate_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/ios_dictate.png"><img src="docs/screenshots/ios_dictate_dark.png" width="210" alt="iPhone app: clean text and offline badge"></picture> | <picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/ios_keyboard_dark.png"><source media="(prefers-color-scheme: light)" srcset="docs/screenshots/ios_keyboard.png"><img src="docs/screenshots/ios_keyboard_dark.png" width="210" alt="iPhone keyboard extension in Atelier Ink and Alabaster"></picture> | <img src="docs/screenshots/ios_settings.png" width="210" alt="iPhone Humming settings screen"> |

### Walkthroughs

| Desktop Dictation | Android Dictation | iPhone Walkthrough |
|:---:|:---:|:---:|
| <a href="docs/screenshots/desktop_dictation.gif"><img src="docs/screenshots/desktop_dictation.gif" width="300" alt="Desktop dictation walkthrough GIF"></a> | <a href="docs/screenshots/android_dictation.gif"><img src="docs/screenshots/android_dictation.gif" width="180" alt="Android dictation walkthrough GIF"></a> | <a href="docs/screenshots/ios_walkthrough.gif"><img src="docs/screenshots/ios_walkthrough.gif" width="180" alt="iOS dictation walkthrough GIF"></a> |

<details>
<summary><strong>More captures &amp; v3.0 Launch Poster</strong></summary>

| Desktop History | Desktop Dictionary & Snippets | Emulator Keyboard Field | iPhone Listening |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/desktop_history.png" width="240" alt="Desktop dictation history"> | <img src="docs/screenshots/desktop_dictionary.png" width="240" alt="Desktop dictionary, DevVocab and snippets"> | <img src="docs/screenshots/emulator_keyboard.png" width="140" alt="Humming Android keyboard open in test field"> | <img src="docs/screenshots/ios_listening.png" width="140" alt="iPhone dictation listening state"> |

<p align="center"><img src="docs/poster.png" alt="Humming Keyboard v3.0 Launch Poster" width="100%"></p>

</details>

The v3.0 emulator, iOS simulator, and desktop captures show the live Atelier Ink & Alabaster UI (the walkthrough GIFs show recorded/scripted sample flows, not a live microphone).

Watch the [Android](docs/screenshots/android_dictation.gif), [iOS](docs/screenshots/ios_walkthrough.gif), or
[desktop](docs/screenshots/desktop_dictation.gif) walkthrough.
[Browse more captures](docs/screenshots/) · [Read the user guide](docs/USER_GUIDE.md).

## Install

Every file is on the [GitHub Releases page](https://github.com/muhib-karim/humming-keyboard/releases) with a
`SHA256SUMS.txt`. Release candidates (such as 1.7.0-rc1) are marked **pre-release** and are not "latest" until the
final version is published; each release lists exactly which platforms it contains. Step-by-step help for every
platform is in the [user guide](docs/USER_GUIDE.md).

| Platform | File | Install |
|---|---|---|
| **Android** 8.0+ (ARM64) | `Humming-<version>.apk` | Open the APK, allow "install unknown apps" for your browser or file manager, install. Open Humming and follow the two steps (enable the keyboard, switch to it). Allow microphone access, then tap the mic again to download Fast (104 MB). |
| **iPhone / iPad** (iOS 16+) | `Humming_<version>_unsigned.ipa` | Sideload with your own free Apple ID (Sideloadly, AltStore or Xcode; re-sign every 7 days), then add the keyboard in Settings > General > Keyboard. Guide: [docs/IOS_SIDELOAD.md](docs/IOS_SIDELOAD.md). |
| **Windows** 10/11 x64 | `Humming_<version>_x64-setup.exe` or `_x64_en-US.msi` | Run the installer. SmartScreen: **More info** > **Run anyway** (unsigned build). |
| **macOS** 11+ (Apple silicon and Intel) | `Humming_<version>_universal.dmg` | Drag to Applications, open once, then **System Settings > Privacy & Security > Open Anyway**. Allow Microphone and Accessibility. |
| **Linux** x86-64 | `Humming_<version>_amd64.AppImage` or `.deb` | `chmod +x` the AppImage and run it, or `sudo apt install ./Humming_<version>_amd64.deb`. If shortcuts or automatic paste fail under Wayland, use **Try it here** and copy the text, or use **History** if enabled. |

### Verify the Android APK

```sh
sha256sum -c SHA256SUMS.txt --ignore-missing        # the APK's checksum matches the release
apksigner verify --print-certs Humming-*.apk        # keep only one APK here; check the signer below
# Signer #1 certificate SHA-256 digest:
# 8c8b68bbe63aa42a856159aaa5b0c90cd954eef78a980d39bcb66941753e1fc6
```

The release workflow checks that the APK and the AAB are both signed with this upload certificate (`8C:8B:68:BB:...:3E:1F:C6`, [docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md)); the in-app
updater refuses an APK signed with any other key.

### Updates

| Platform | What happens |
|---|---|
| Windows, macOS, Linux AppImage | Checks 45 s after start and every 4 hours; installs signed updates (minisign, Ed25519) and restarts, never mid-dictation. Turn automatic installation off in Settings > Updates. |
| Linux .deb | Shows that a new version is out (a .deb cannot replace itself). |
| Android APK | Checks at most every 6 hours; downloads on Wi-Fi, verifies SHA-256 and the signing certificate, then Android asks you to confirm. |
| Android (Play bundle) | Updated by Play; no self-updater, no install permission. |
| iPhone / iPad | No automatic updates for a sideloaded app: sideload the new `.ipa`. |

Feeds (`latest.json`, `android.json`) are written by [`scripts/assemble_release.py`](scripts/assemble_release.py) and
mirrored by `pages.yml` to `https://muhib-karim.github.io/humming-keyboard/updates/`, where the apps read them; release
candidates are not mirrored. Versions 1.6 to 1.8.0 read `humming-keyboard.pages.dev` instead
([legacy update host](docs/RELEASING.md#legacy-update-host-versions-16-to-180)). How a release is cut:
[docs/RELEASING.md](docs/RELEASING.md).

## Quickstart

**Try offline dictation.** Choose the [installer for your device](#install). Start with a blank note
and say “The blue train leaves on Tuesday.” Check that the sentence appears once.

- **Android:** Enable and select Humming, then tap the mic. If asked, allow microphone access and **tap again**.
  Wait for the Fast model (104 MB) to download. Tap the mic again to stop.
- **iPhone / iPad:** Dictate in the Humming **app**, not the keyboard extension. Stop, then use the keyboard's
  **Insert your latest dictation** button if available, or copy and paste the result.
- **Desktop:** On **Dictation**, download Fast under **Speech engine**. When ready, use **Try it here** before testing
  the global shortcut in an editor: hold `Ctrl+Shift+Space` (`Cmd+Shift+Space` on Mac) and release to insert.

[First-run help and troubleshooting](docs/USER_GUIDE.md) · [Device test checklist](docs/DEVICE_CHECKS.md)

**Build and test it.** Clone once. Run only the lines for your platform in a POSIX shell. See
[Build from source](#build-from-source) for toolchains and Windows notes.

```sh
git clone https://github.com/muhib-karim/humming-keyboard.git && cd humming-keyboard
(cd keyboard && sh gradlew :app:testDebugUnitTest)                  # Android keyboard
(cd core && cargo test --no-default-features --lib)                # shared Rust core
(cd rust/humming-core && cargo test --locked --lib)                # acceleration library
(cd desktop && npm ci && npm run build && cd src-tauri && cargo test)
(cd ios/HummingCore && swift test)                                 # Swift rules, not the iOS app
python3 -m unittest discover -s scripts -p 'test_*.py'               # release, site and CI scripts
```

CI runs relevant checks on pull requests when platform code changes.
[What CI checks](CONTRIBUTING.md#what-ci-checks-on-a-pull-request) · [Workflow runs](https://github.com/muhib-karim/humming-keyboard/actions).

## Benchmarks

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/showcase-benchmarks-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/showcase-benchmarks-light.png">
    <img src="docs/showcase-benchmarks-dark.png" alt="Humming v3.0 WER accuracy, FastAnything speedups, and multi-condition benchmark results" width="100%">
  </picture>
</p>

All five downloadable models measured side by side in one run (28 October 2026) with the exact runtime the apps ship
(**sherpa-onnx 1.13.8**, CPU, 2 threads) on LibriSpeech **test-clean** (first 200 clips, mean 9.1 s). Lower is better.
Full method, re-pinned archive hashes (10 November 2026), and raw per-utterance JSONL output:
**[docs/BENCHMARKS.md](docs/BENCHMARKS.md)** and [`docs/bench/`](docs/bench/).

| Model | Platforms | Download | WER (test-clean, 200) | Real-time factor | Median latency | Load | Peak RSS |
|---|---|---:|---:|---:|---:|---:|---:|
| **Best**: Parakeet TDT 0.6B v2 int8 | Android (6 GB+), Desktop | 482 MB | **1.77 %** | 0.0949 | 671 ms | 2.38 s | 1,266 MB |
| **Multilingual**: Parakeet TDT 0.6B v3 int8 (25 EU) | Android (6 GB+), Desktop | 487 MB | **2.24 %** | 0.0956 | 695 ms | 2.43 s | 1,129 MB |
| **Fast (default)**: Parakeet TDT-CTC 110M int8 | Android, Desktop | 104 MB | **2.72 %** | 0.0299 | 217 ms | 1.06 s | 478 MB |
| **Balanced**: Moonshine v2 base int8 | Desktop | 111 MB | **3.11 %** | 0.0376 | 300 ms | 0.85 s | 379 MB |
| **Lite**: Moonshine v2 tiny int8 | Desktop | 30 MB | **4.51 %** | 0.0206 | 157 ms | 0.44 s | 174 MB |

<details>
<summary><strong>Earlier CI run (4 October 2026, test-clean + test-other)</strong></summary>

Measured by CI ([`wer-bench.yml`](.github/workflows/wer-bench.yml), run 37204875974, AMD EPYC 9V74, 2 threads). Raw
output committed in [`docs/bench/ci-37204875974-wer.json`](docs/bench/ci-37204875974-wer.json) and
[`docs/bench/ci-37204875974-bench.log`](docs/bench/ci-37204875974-bench.log).

| Model | WER test-clean (200 clips) | WER test-other (100 clips) | Real-time factor | Median time to text | Model load |
|---|---|---|---|---|---|
| **Fast** (default): Parakeet TDT-CTC 110M int8, 104 MB | **2.78 %** | **4.20 %** | 0.043 (23x real time) | 312 ms clean · 217 ms other | 1.16 s |
| **Best**: Parakeet TDT 0.6B v2 int8, 482 MB | **1.68 %** | **3.12 %** | 0.177 (6x real time) | 1314 ms clean · 937 ms other | 2.13 s |

</details>

The sample is fixed (first 200 test-clean utterances by ID), so treat WER as ±0.5 points. These are desktop-CPU
figures; phone speed is not measured here, so no phone latency is claimed. See also the **8-model CPU + NVIDIA Tesla T4
GPU multi-condition audit** and **v3.0 Colab verification** in
[`AUDIT.md`](AUDIT.md), [`docs/bench/v2-colab-multicondition-wer.json`](docs/bench/v2-colab-multicondition-wer.json),
[`docs/bench/v2.1-ab-gate.json`](docs/bench/v2.1-ab-gate.json),
[`docs/bench/v3-ab-gate.json`](docs/bench/v3-ab-gate.json),
[`docs/bench/v3-fastanything-bench.json`](docs/bench/v3-fastanything-bench.json), and
[`docs/bench/v3-colab-headless-e2e.json`](docs/bench/v3-colab-headless-e2e.json).

Run it yourself: `python3 keyboard/ci/fetch_librispeech_sample.py bench test-clean 200`, then
`python3 keyboard/ci/wer_bench.py <models_dir> bench/LibriSpeech wer.json 200 0` (needs `sherpa-onnx==1.13.8 jiwer soundfile`).

### 8-Model Multi-Condition CPU + NVIDIA Tesla T4 GPU Audit

Measured on identical 7-condition audio (`clean` n=30, `test_other` n=30, `noisy_10db` n=30 babble+office, `noisy_5db` n=30, `whisper_minus30db` raw & Humming gain n=30, `tech_dev_vocab` n=20 `edge-tts en-US-GuyNeural`) in [`docs/bench/v2-colab-multicondition-wer.json`](docs/bench/v2-colab-multicondition-wer.json) on AMD EPYC 7B12 (CPU) and NVIDIA Tesla T4 (15,360 MiB VRAM, CUDA fp16 baselines).

| Model | Clean | Test-Other | Noisy 10 dB | Noisy 5 dB | Whisper -30 dB (Raw → Gain) | Tech Dev Vocab | RTF (Clean) | Memory |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| **Humming Best** (Parakeet 0.6B v2 int8, CPU) | **0.31 %** | 1.51 % | **2.16 %** | 11.23 % | 0.47 % → **0.31 %** | 9.95 % | 0.1041 | 1,236.2 MB RSS |
| **Humming Multi** (Parakeet 0.6B v3 int8, CPU) | 0.62 % | **1.08 %** | 3.02 % | 12.74 % | 0.62 % → 0.47 % | 9.95 % | 0.0895 | 1,258.6 MB RSS |
| **Humming Fast** (Parakeet 110M int8, CPU) | 0.93 % | 2.38 % | 5.62 % | 22.68 % | 1.24 % → 1.09 % | 14.93 % | 0.0300 | 479.9 MB RSS |
| **Humming Lite** (Moonshine v2 tiny int8, CPU) | 3.42 % | 9.29 % | 30.02 % | 60.26 % | 3.57 % → 3.26 % | 17.41 % | **0.0253** | **183.6 MB RSS** |
| faster-whisper base.en (CPU int8) | 3.11 % | 4.97 % | 10.80 % | 30.02 % | 2.80 % → 3.26 % | 11.44 % | 0.2268 | 529.7 MB RSS |
| faster-whisper small.en (CPU int8) | 2.02 % | 3.24 % | 4.75 % | 18.79 % | 2.02 % → 2.17 % | 8.96 % | 0.3360 | 810.4 MB RSS |
| faster-whisper small.en (CUDA fp16, T4) | 2.02 % | 3.67 % | 4.75 % | 19.44 % | 2.02 % → 2.02 % | 8.96 % | 0.0323 | 599 MB VRAM |
| faster-whisper large-v3-turbo (CUDA fp16, T4) | 1.09 % | 1.73 % | 2.81 % | **10.37 %** | 1.09 % → 1.09 % | **5.97 %** | 0.0412 | 1,815 MB VRAM |

### v3.0 A/B Gate: `vocab.rs` & 80 Hz HPF

Committed in [`docs/bench/v3-ab-gate.json`](docs/bench/v3-ab-gate.json) (AMD EPYC 7B12, `2026-12-18`). Note that `tech_dev_vocab` in `v3-ab-gate.json` used `gTTS` fallback synthesis rather than neural `edge-tts` (`en-US-GuyNeural`) used in [`docs/bench/v2.1-ab-gate.json`](docs/bench/v2.1-ab-gate.json), so absolute raw WER differs while within-run A/B deltas compare identical clips.

| Model | `vocab.rs` Clean | `vocab.rs` Test-Other | `vocab.rs` Tech Dev Vocab (Raw → After, Δ) | 80 Hz HPF Noisy 10 dB | 80 Hz HPF Noisy 5 dB |
|---|---:|---:|---:|---:|---:|
| **Humming Fast** | 0.93 % → 0.93 % (`0.00 %`) | 2.59 % → 2.59 % (`0.00 %`) | 16.42 % → 10.95 % (**`-5.47 %`**) | 5.40 % → **5.18 %** | 22.68 % → **20.73 %** |
| **Humming Best** | 0.31 % → 0.31 % (`0.00 %`) | 1.51 % → 1.51 % (`0.00 %`) | 11.44 % → 8.96 % (**`-2.48 %`**) | 2.16 % → 2.59 % | 11.02 % → 11.88 % |

### v3.0 FastAnything Acceleration & Headless E2E Verification

Committed in [`docs/bench/v3-fastanything-bench.json`](docs/bench/v3-fastanything-bench.json) (`wasm-node`, `parity_verified: true`) and [`docs/bench/v3-colab-headless-e2e.json`](docs/bench/v3-colab-headless-e2e.json):

| Workload | Before | After | Speedup |
|---|---:|---:|---:|
| Autocorrect 8k Lexicon (Linear JS → BK-Tree WASM) | 1,429.92 µs/op | 4.95 µs/op | **289.01x** |
| Bangla Phonetic 200-Sentence Batch | 1,437.48 µs/op | 245.15 µs/op | **5.86x** |
| VAD 10 s 16 kHz Framing (`sqrt+log10` JS → Power+ZCR WASM) | 276.96 µs/op | 187.80 µs/op | **1.47x** |

- **Headless PulseAudio Virtual-Loopback E2E** (`version: "3.0.0"`): `fast` model loaded in `1,176 ms`, dictated at `161` avg WPM (`120 ms` median latency), discovered `humming_virtual_sink_monitor` dual-track `[You]`/`[Remote]` meeting audio, served `8` MCP tools (`2024-11-05`), executed offline Command Mode (`"change today to tomorrow"` → `Replace { backspaces: 6, text: "tomorrow." }`), and boosted Whisper Mode input from `-30.00` to `-21.94 dBFS` (`125,600` → `159,520` VAD-kept samples).
- **Workspace Suites & Visual QA**: `core` **81/81**, `rust/humming-core` **6/6**, `desktop/src-tauri` **91/91**, and Playwright 9-viewport QA (`0` overflow / `0` console/page errors).

### On an Android emulator

Measured by [`android-emulator.yml`](.github/workflows/android-emulator.yml) run 39713465586 on 22 October 2026 (commit
`33a14bb`), emulator image `system-images;android-34;google_apis;x86_64` on a GitHub-hosted x86-64 runner. The raw
output is committed: [`docs/bench/emulator-run39713465586/`](docs/bench/emulator-run39713465586/).

| Measurement | Result |
|---|---:|
| Cold start to first frame (`am start -W`, release build settings: R8 and resource shrinking; median of 10, after one uncounted launch) | 605 ms (528 to 1,329) |
| Fast voice model, first load (`SherpaEngine`, 2 threads) | 1,017 ms |
| Fast voice model, reload (median of 2) | 867 ms |
| First decode of 1 s of silence | 97 ms |

An emulator on a shared runner is not a phone: use these numbers to compare builds over time, not to predict your
phone. Phone timings are **not measured** here.

| Settings, after the first-run setup | The keyboard opens in the test field | "hello", typed key by key by the test |
|:---:|:---:|:---:|
| <img src="docs/screenshots/emulator_settings_home.png" width="220" alt="Humming's settings home on the emulator"> | <img src="docs/screenshots/emulator_keyboard.png" width="220" alt="The Humming keyboard open under the Try out your setup field"> | <img src="docs/screenshots/emulator_typed.png" width="220" alt="hello typed into the field with Humming's keys"> |

<details>
<summary><strong>Why Parakeet: the bake-off</strong></summary>

Same 73 clips for every engine (48 LibriSpeech test-clean, 25 test-other), desktop CPU, 2 threads.

| Engine | WER clean | WER other | WER all | RTF | Download |
|---|---:|---:|---:|---:|---:|
| **Parakeet TDT 0.6B v2 int8 (Humming Best)** | 2.0% | 4.4% | **2.6%** | 0.092 | 482 MB |
| **Parakeet TDT-CTC 110M int8 (Humming Fast)** | 2.6% | 6.6% | **3.7%** | **0.028** | 104 MB |
| FUTO Whisper small.en ACFT q8 | 3.6% | 10.0% | 5.4% | 0.259 | ~260 MB |
| Whisper base.en q8 (whisper.cpp) | 4.4% | 10.7% | 6.1% | 0.228 | 82 MB |
| FUTO Whisper base.en ACFT q8 | 4.5% | 14.1% | 7.1% | 0.072 | 82 MB |
| FUTO Whisper tiny.en ACFT q8 | 7.9% | 16.3% | 10.2% | 0.032 | 44 MB |

A one-off development run whose script and raw outputs are not in this repository: treat it as indicative and use the
CI table above for claims. With 73 clips, gaps under about half a point are noise.

</details>

## How Humming compares

| | **Humming** | Gboard | Microsoft SwiftKey | Ridmik (Bangla) |
|---|---|---|---|---|
| Offline voice typing | **Yes**, after setup (English; 25 total languages with Multilingual on Android and desktop) | Pixel 6 or later, 6 languages | Not in the stable app; an on-device English mode is reported in a beta | No, uses Google's speech service |
| Published accuracy | **WER 1.77 % (Best) · 2.24 % (Multi) · 2.72 % (Fast)** | Not published | Not published | Not published |
| Telemetry | **None** | Usage statistics; federated learning on by default | Typing data opt-in; voice clips opt-out | Play label: may collect personal info and IDs |
| Voice limits | **None** | Rambler: "usage limits", no numbers | None documented | None documented |
| Desktop app | **Windows, macOS, Linux** | No | No | No |
| Price / ads | **Free, no ads** | Free | Free; ads on Android | Free; ads and IAP on Android |
| Open source | **Apache-2.0** | No | No | No |

Public sources only, checked 17 October 2026; Fleksy, Typewise, Avro, Bijoy and OpenBangla, every source, and the
ranked gap list are in **[COMPETITORS.md](COMPETITORS.md)**. Where Humming trails: offline voice is English only on
iPhone and with the default model (Multilingual adds 24 other European languages on Android and desktop), and
Gboard and SwiftKey support far more typing languages and install from the stores.

| Dictation apps | **Humming 3.0** | Wispr Flow | Typeless | Hex (Anomaly) | Granola | Superwhisper |
|---|---|---|---|---|---|---|
| Works offline | **Yes** for dictation after setup (English; 25 total with Multilingual on Android/desktop) | No, cloud only | No, cloud only (zero retention) | **Yes**, local models (GPU & CPU) | No, cloud ASR + cloud LLM | Yes, local models |
| Published accuracy | **1.77 % Best · 2.24 % Multi · 2.72 % Fast** (LibriSpeech test-clean, raw output committed) | Charts only; 8.7 % measured by Superwhisper | Not published | Not published | Not published | 6.6 % WER (own 8-set bench) |
| Command Mode & voice edit | **Both**: offline `VoiceEdit` + **Command Mode** (window context, local Ollama or BYOK) | Command Mode (Pro, desktop) | Speak-to-edit on selection | Custom pipelines / OpenCode rewrite | Post-call AI chat | On selected text |
| Live draft & Whisper mode | **Both**: rolling overlay words + **Whisper Mode** (`-54 dB` auto-gain) | Cloud live draft | Whisper mode | Live streaming (desktop) | Live call transcript | Pro live stream |
| Per-app tone & CSV dictionary | **Yes**: per-app tone presets (offline casual/bullets + AI polish), snippets, **CSV import/export** | Auto-tone, auto-learn & snippets | Tone, dictionary & CSV import | Per-app QuickJS pipelines & vocab | Custom note templates | Custom modes & replacements |
| Dual-track botless meetings | **Yes** (desktop): **100 % offline** `[You]` + `[Remote]` (WASAPI / monitor), Ask Across Meetings | Wispr Notetaker (cloud) | No | Labs: Meetings (macOS beta) | **Core product** (cloud, no call bot) | File transcription |
| Local API & built-in MCP | **Both**: `127.0.0.1` Bearer HTTP API + **MCP JSON-RPC 2.0 (`/mcp`)** | No | No | HTTP service + TS SDK (no MCP) | Cloud MCP only | No |
| GPU acceleration | **Yes**: CoreML / DirectML / CUDA toggle + automatic CPU fallback | Cloud GPU | Cloud GPU | **Yes**: Metal / Vulkan | Cloud | Yes (CoreML) |
| Verified desktop binary size | **8.9 MB** Win `.exe` · **25.2 MB** Mac `.dmg` · **17.7 MB** Linux `.deb` (v1.9.0) | Closed installer | Closed installer | 77.2 MB Win `.exe` · 33.5 MB Mac `.dmg` · 35.7 MB `.deb` (v3.5.0) | 171.4 MB Win `.exe` · 271.2 MB Mac `.zip` (v7.853.5) | Closed installer |
| Platforms | **Android, iPhone, Windows, macOS, Linux** | Mac, Windows, iOS, Android (no Linux) | macOS, Windows, Linux, iOS, Android | macOS, Windows, Linux (mobile in dev/TestFlight) | macOS, Windows, iOS, Watch | macOS, Windows, iOS, Android |
| Price & licence | **Free, Apache-2.0**, no word cap | Free 2k words/wk; $12–15/mo | Limited free; $12/mo yr / $30 mo | **Free, MIT** | Freemium / paid tiers | Free local; $8.49/mo |

Published error rates come from different test sets and are not comparable (Superwhisper 6.6 % on its own 8-set
benchmark, Aqua 5.55 % with the set not stated, Humming 1.77–2.72 % on LibriSpeech test-clean). Installer sizes above
were verified directly from GitHub Releases (`muhib-karim/humming-keyboard` v1.9.0, `anomalyco/hex` v3.5.0) and
Granola's public update feeds (`api.granola.ai`, v7.853.5) on 27 November 2026. Aqua Voice, Willow, MacWhisper, Handy,
Amical, Apple, Google, plus every source and architectural teardown:
**[COMPETITORS.md#dictation-apps](COMPETITORS.md#dictation-apps)**. Where Humming still trails: desktop ASR decodes the
final utterance on hotkey release (while previewing rolling drafts every ~1.4 s in the overlay) rather than
token-by-token live paste into target apps (Hex's strength); macOS remote meeting audio requires a virtual loopback
device (BlackHole / Loopback) whereas Windows uses native WASAPI loopback and Linux uses PipeWire monitor out of the box.
Offline Bangla dictation isn't available. Android's optional Online mode may offer other languages, depending on
phone and speech service, and can send the audio to that service.

<details>
<summary><strong>Against dictation apps: Wispr Flow, Typeless, Gboard Rambler</strong></summary>

Checked on the vendors' own pages on 4 October 2026. Prices are per user per month.

| | **Humming** | Wispr Flow | Typeless | Gboard Rambler |
|---|---|---|---|---|
| Works offline | **Yes** for supported dictation after setup | No: "Transcription always occurs on the cloud" [1] | No: uses cloud LLM providers [2] | Limited: offline keeps basic clean-up and punctuation only [12] |
| Where your voice goes | **Stays on the device** (opt-in Online mode on Android uses the phone's speech service) | Wispr's cloud [1] | Cloud, "zero data retention" [2] | Google; "never saved, stored, or shared" [12] |
| Price | **Free**, Apache-2.0 | Free tier; Pro $12-15 [5] | Free tier; Pro $12 yearly / $30 monthly [6] | Free with Gboard |
| Free-tier limit | **None** | 2,000 words/week desktop, 1,000/week mobile [5] | "Limited words" [6] | None stated |
| Longest dictation | **No limit** on Android and iOS (desktop: none by default) | 20 min desktop [7], 5 min Android [8] | 9 min [9] | Not stated |
| Platforms | **Android, iOS, Windows, macOS, Linux** | Mac, Windows, iOS, Android [5] | macOS, Windows, iOS, Android [6] | Pixel 11 phones only [12] |
| Languages | English offline, plus 24 more European languages with the Multilingual model (Android, desktop); Online mode: the phone's languages | 100+ [5][10] | 100+ [6] | A listed set of major languages [12] |
| Published WER | **2.78 % / 1.68 %** (LibriSpeech, this repo) | Chart on Wispr's own data, no figures in text [13] | Not published | Not published |

Other offline options: **FUTO Keyboard** (Android, "100% Offline, 100% Private" [16]; its Whisper models were measured
against Parakeet in the bake-off below), **Handy** (desktop, MIT, Whisper or Parakeet [17]) and **Superwhisper**
(states it "works offline"; paid Pro tier [18]).

[1] https://wisprflow.ai/data-controls ·
[2] https://www.typeless.com/data-controls ·
[5] https://wisprflow.ai/pricing ·
[6] https://www.typeless.com/pricing ·
[7] https://docs.wisprflow.ai/articles/4841123325-longer-dictation-sessions-now-up-to-20-minutes ·
[8] https://docs.wisprflow.ai/articles/6391241694-use-flow-hands-free ·
[9] https://www.typeless.com/help/troubleshooting/dictation-limit ·
[10] https://docs.wisprflow.ai/articles/6409258247-supported-languages ·
[12] https://support.google.com/pixelphone/answer/17468539 ·
[13] https://wisprflow.ai/canto ·
[16] https://keyboard.futo.org/ ·
[17] https://github.com/cjpais/Handy ·
[18] https://superwhisper.com/
</details>

## Privacy

No account, no analytics, no ads, and no cloud speech engine of Humming's own. Full policy:
[privacy policy](https://muhib-karim.github.io/humming-keyboard/privacy.html) (source:
[play/PRIVACY_POLICY.md](play/PRIVACY_POLICY.md)).

- **Android's Offline speech engine runs locally.** `NetworkAuditTest` checks app and library Kotlin/Java files for
  direct network APIs outside `ModelDownload.kt`, `GifSearch.kt`, `LlmCleanup.kt` and `AppUpdate.kt`. Its voice-path
  assertions are static source checks, not a runtime firewall or a check on the phone's Online speech service.
  The separate AI clean-up setting can send text even when the speech engine is Offline.
- **Downloads, updates and optional network features:**
  1. the one-time speech model download from the sherpa-onnx GitHub release, checked against a pinned SHA-256 (Wi-Fi
     only if you choose);
  2. the update check of the sideloaded APK (automatic checks off by default; opt in under Settings > Updates,
     and Android asks before installing) and the desktop app (checks even when automatic installation is off).
     These checks do not send dictation content; the update host can see ordinary connection metadata;
  3. Android GIF search (off by default, off in incognito unless allowed): only the words typed in its search box, to Openverse;
  4. Android AI clean-up with your own key (off by default, never in incognito): the dictated **text**, never audio;
  5. Android Online mode (off by default): hands **audio** to the phone's own speech service. Incognito does not switch it off,
     and neither does a password field: dictating into a password field in Online mode still sends that audio there
     (Humming keeps no history or AI clean-up of it). Use the default offline mode for anything secret.
- **Desktop**: with **Provider** set to **Off** (default), dictation and rule-based edits need no AI service.
  A configured remote provider can receive text from Command Mode, meeting summaries and questions. Regular
  dictation has a separate AI polish switch. App names and window titles can accompany commands and polish.
  See [what is stored and shared](desktop/README.md#privacy-and-network-access).
- **Android backup**: if Android's device backup is on, Android may copy Humming's settings and personal dictionary
  to your Google account; Humming itself sends nothing.
- **iPhone and iPad**: Humming requests Apple's on-device U.S. English (`en-US`) recogniser. If it is unavailable,
  Humming does not switch to online recognition.

## Architecture

| Directory | What it is |
|---|---|
| [`keyboard/`](keyboard/) | Android keyboard: a fork of FlorisBoard v0.5.2 (Kotlin, Jetpack Compose). Humming's code is in `com.humming.keyboard`; changes to upstream are listed in [`keyboard/NOTICE-HUMMING.md`](keyboard/NOTICE-HUMMING.md). |
| [`desktop/`](desktop/) | Windows, macOS and Linux app (Tauri v2: Rust back end, TypeScript UI). |
| [`ios/`](ios/) | iPhone and iPad app and keyboard extension (SwiftUI), clean-up rules as the `HummingCore` Swift package. |
| [`core/`](core/) | Shared Rust crate (VAD, audio helpers, clean-up, spoken lists, edit-by-voice rules; optional whisper.cpp). |
| [`play/`](play/) | Website (`play/site/`, GitHub Pages), privacy policy, Google Play listing material. |
| [`scripts/`](scripts/) | Release assembly, update-signature verification, site assembly and checks (Python). |
| [`docs/`](docs/) | Documentation, screenshots, benchmark outputs, audits. |

### Android dictation flow (in development for 2.1)

This diagram covers the 2.1 development branch, not the current public release.

```mermaid
flowchart LR
    Mic[Microphone<br/>16 kHz mono] --> VAD[Silero VAD<br/>cut at pauses]
    VAD --> ASR[Parakeet on sherpa-onnx<br/>on-device]
    ASR --> Clean[Clean-up rules<br/>Clean / Accuracy mode,<br/>custom words, voice commands, lists]
    Clean --> Join[Fit to the sentence<br/>around the cursor]
    ASR --> Preview[Partial words in the keyboard strip<br/>not yet inserted]
    Join --> Commit[Final text at the original field<br/>or keep a recovery draft]
```

For comparison, the legacy Android pipeline illustration links to its source in the
[interactive version](docs/android-architecture.html). It predates the 2.1 recording strip and recovery flow.
Open it from a clone; GitHub shows HTML as source.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/android-architecture-dark.png">
  <img src="docs/images/android-architecture-light.png" alt="Android dictation path: You tap the mic key in FlorisImeService, the voice panel starts WavRecorder with voice activity detection, speech segments go to SherpaEngine (Parakeet, on-device), which loads the model files; raw text goes to TextCleanup, then DictationJoin and Output commit it into the app you type in. The voice panel saves History; the keyboard asks the Predictor for suggestions. ModelStore downloads the model once over HTTPS from the sherpa-onnx GitHub release, verifies and unpacks it." width="100%">
</picture>

Every module, the dictation pipeline step by step, the update channel and CI: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
A file-level map: [docs/ci/CODEBASE_MAP.md](docs/ci/CODEBASE_MAP.md).

| Area | Technology |
|---|---|
| Android | Kotlin, Jetpack Compose, FlorisBoard v0.5.2, sherpa-onnx 1.13.8, Silero VAD v4, min SDK 26, target SDK 36 |
| Speech models | NVIDIA Parakeet TDT-CTC 110M int8 (Fast), Parakeet TDT 0.6B v2 int8 (Best), Parakeet TDT 0.6B v3 int8 (Multilingual); desktop also Moonshine v2 base (Balanced) and tiny (Lite) |
| Prediction | Dictionaries and next-word tables for six languages, an int8 word-level LSTM run by Humming's own Kotlin code |
| Desktop | Tauri v2, Rust (sherpa-onnx, cpal, arboard, enigo, tauri-plugin-updater), TypeScript + Vite |
| iOS | SwiftUI, Apple Speech with on-device recognition required, XcodeGen, Swift package `HummingCore` |
| Release and CI | GitHub Actions, Python release scripts, GitHub Pages |

## Rust Acceleration Core (`rust/humming-core`)

`rust/humming-core` provides a fat-LTO Rust acceleration library (`cdylib`/`staticlib` + C header `include/humming_core.h` + `wasm-pack` web/nodejs bindings + 100%-parity TypeScript fallback in `desktop/src/humming-core-bridge.ts`):

- **Avro Bangla Phonetic Transliteration (`src/bangla.rs`)**: Zero-`HashMap` byte-prefix state machine matching all 44 `BanglaPhoneticTest.kt` vectors (**7.05x faster**: `2,483.46 µs → 352.32 µs` per 200-sentence batch).
- **Trie + BK-Tree Autocorrect (`src/autocorrect.rs`)**: Stack-allocated Damerau-Levenshtein (edit distance ≤ 2) lookup with frequency-weighted ranking across an 8,000-word lexicon (**339.89x faster**: `2,227.46 µs → 6.55 µs`).
- **Command-Mode Intent Parser & Energy+ZCR VAD (`src/command.rs`, `src/vad.rs`)**: Zero-regex deterministic intent classification and precomputed linear-power + ZCR VAD framing (**2.22x faster** on 10 s 16 kHz audio: `565.91 µs → 255.24 µs`).
- **Security & Hot-Path Hardening**: Replaced predictable timestamp/PID token seeding in `desktop/src-tauri/src/local_api.rs` with OS CSPRNG (`/dev/urandom` + OS-seeded `RandomState`), bounded loopback worker concurrency (max 32 + 10 s write timeout), eliminated per-frame `sqrt`/`log10` in `core/src/vad.rs`, and removed redundant allocations in `BanglaPhonetic.kt` and `VoiceCommands.kt`.

## Build from source

Requirements and every platform in detail: [desktop/README.md](desktop/README.md),
[docs/IOS_SIDELOAD.md](docs/IOS_SIDELOAD.md) (the Xcode route), [keyboard/ci/README.md](keyboard/ci/README.md) (the
keyboard's CI scripts) and [docs/RELEASING.md](docs/RELEASING.md).

Start each command at the repository root. Parentheses keep each directory change local to that command.
On Windows, use Git Bash for these examples or run `.\gradlew.bat :app:testDebugUnitTest` from `keyboard`
in PowerShell. The desktop build also needs the [native dependencies](desktop/README.md#build).

```sh
# Android (JDK 17, Android SDK platform 36, build-tools 35.0.0)
(cd keyboard && sh gradlew :app:testDebugUnitTest :app:assembleDebug)

# Kotlin style gates (Bash, Java 17, curl and sha256sum)
bash keyboard/ci/static_checks.sh ktlint
bash keyboard/ci/static_checks.sh detekt

# Desktop (Node 20+, Rust stable and the platform toolchain)
(cd desktop && npm ci && npm run build && cd src-tauri && cargo test)
(cd desktop && npm run tauri dev)    # after npm ci; launches the app until you quit

# Shared core and separate acceleration library (Rust stable)
(cd core && cargo test --no-default-features --lib)
(cd rust/humming-core && cargo test --locked --lib)

# Swift package tests (macOS or Linux), then app project (macOS, Xcode 16+, XcodeGen)
(cd ios/HummingCore && swift test)
(cd ios && xcodegen generate && open Humming.xcodeproj)

# Release, site and CI scripts (Python 3, no packages needed)
python3 -m unittest discover -s scripts -p 'test_*.py'
```

Android debug APKs appear under `keyboard/app/build/outputs/apk/debug/`. For a release build, run the
[device checks](docs/DEVICE_CHECKS.md) too: a successful build cannot confirm microphone routing or typing into another app.

The sherpa-onnx Android library is downloaded once during the build and checked against a pinned SHA-256; speech
models are not in the APK. Without the release-signing environment variables, the release build is signed with the
development key ([docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md)).

CI (`.github/workflows/`): `ci.yml` (every pull request: the quality checks always, each platform's tests when its
code changed; its `gate` job is the check `main` should require), `keyboard.yml` (Android unit tests with coverage,
Android lint, APKs),
`android-emulator.yml` (smoke test and measurements on an emulator), `quality.yml` (ktlint, detekt, gitleaks, site
check), `codeql.yml`, `android-release.yml` (signed APK and AAB),
`desktop.yml` (installers for every desktop platform), `ios.yml` (tests, screenshots, unsigned `.ipa`), `screens.yml`,
`wer-bench.yml`, `release.yml` (a tagged release end to end) and `pages.yml` (website and update mirror).

## Support Humming

Humming is free and Apache-2.0 with no ads, accounts, or telemetry. If it saves you time—and you want to help fund official Apple and Microsoft code-signing certificates—you can support development on **[Buy Me a Coffee](https://buymeacoffee.com/muhib.karim)**:

- **Buy a Coffee ($5+):** Help keep Humming independent and offline by default across all 5 platforms.
- **Pro Vocabulary Packs ($19):** 628 verified `spoken -> written` rules across 12 specialist domains (Kubernetes/Docker, AWS/GCP/Azure, Python/AI/ML, TypeScript/Web, Rust/Go, SQL, Git/Linux, AppSec, Product, Finance, Medical, Legal) packaged for 1-click Desktop v2.0 CSV import + Android custom words.
- **Supporter + Custom Domain Pack ($49):** All 12 Pro Packs + priority GitHub issue triage + a custom domain vocabulary CSV tailored to your stack within 24 hours.

<p align="center">
  <a href="https://buymeacoffee.com/muhib.karim" target="_blank" rel="noopener noreferrer">
    <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me a Coffee" height="48">
  </a>
</p>

## Documentation

| Document | Contents |
|---|---|
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | Install, enable the keyboard, voice typing, settings, updates, troubleshooting |
| [COMPETITORS.md](COMPETITORS.md) | Teardown against Gboard, SwiftKey, Fleksy, Typewise, Ridmik, Avro, Bijoy and the dictation apps (Wispr Flow, Typeless, Superwhisper, Aqua Voice, Willow, MacWhisper, Apple, Google); ranked gap lists |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modules, the dictation pipeline, the update channel, CI |
| [docs/BRAND.md](docs/BRAND.md) | Colours, icon, design tokens across Android, desktop, iOS and the site |
| [docs/RELEASING.md](docs/RELEASING.md) | Versioning, signing, release assets, update feeds, tagging |
| [docs/RELEASE_READINESS.md](docs/RELEASE_READINESS.md) | Release checklist, test evidence, and remaining device and signing checks |
| [docs/ci/STATIC_ANALYSIS.md](docs/ci/STATIC_ANALYSIS.md) | Every CI quality gate, and how the lint baselines were made |
| [docs/BENCHMARKS.md](docs/BENCHMARKS.md) | Every speech model measured side by side (1.8): word error rate, speed, memory |
| [docs/TESTING_v1.8.md](docs/TESTING_v1.8.md) | What was tested for 1.8, with commands and results |
| [docs/ci/COVERAGE.md](docs/ci/COVERAGE.md) | Unit-test coverage before and after 1.7.1, and what the new tests cover |
| [docs/IOS_SIDELOAD.md](docs/IOS_SIDELOAD.md) | Installing the unsigned iOS build |
| [docs/README.md](docs/README.md) | Index of all documentation, audits and CI notes |

## Contributing and security

- [CONTRIBUTING.md](CONTRIBUTING.md): bugs, features and pull requests.
- [SECURITY.md](SECURITY.md): report vulnerabilities privately through GitHub Security Advisories.
- [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md): Contributor Covenant 2.1.

## Tech stack

- **Android keyboard:** Kotlin, Jetpack Compose, Room, built on FlorisBoard
- **Desktop app:** Tauri (Rust) with a TypeScript + Vite frontend
- **Shared core:** Rust (Cargo)
- **Tests and CI:** JUnit, `cargo test`, GitHub Actions

## Licence and credits

Humming is licensed under the **Apache License 2.0** ([`LICENSE`](LICENSE), [`NOTICE`](NOTICE)), covering the whole
repository: the Android keyboard (`keyboard/`, which keeps the FlorisBoard copy in
[`keyboard/LICENSE`](keyboard/LICENSE)), the desktop app, the shared core and the iOS app. The repository is public
from the 1.6.3 release.

- **FlorisBoard** (Apache-2.0): the keyboard base. Copyright (C) 2020-2025 The FlorisBoard Contributors; upstream
  licence and headers kept, changes listed in [`keyboard/NOTICE-HUMMING.md`](keyboard/NOTICE-HUMMING.md). Humming is not
  affiliated with the FlorisBoard project. Android keyboard built on FlorisBoard (Apache 2.0).
- **NVIDIA Parakeet** TDT-CTC 110M and TDT 0.6B v2: model weights under **CC-BY-4.0**
  (https://creativecommons.org/licenses/by/4.0/); ONNX int8 export by the sherpa-onnx project, used unmodified.
- **sherpa-onnx** (Apache-2.0, k2-fsa): the speech runtime. **ONNX Runtime** (MIT), **Silero VAD** (MIT), Apache
  Commons Compress (Apache-2.0), the AOSP word lists (Apache-2.0).
- Prediction data: **Tatoeba** sentences (CC BY 2.0 FR) and **Mozilla Common Voice** sentence lists (CC0); only
  aggregated counts and the English neural model `hlm_en.bin` (trained on them; Tatoeba's attribution applies) ship.
- Stickers: rendered from **Noto Emoji** (Apache-2.0) with captions in **Bangers** (OFL-1.1).
- Bangla phonetic rules: written for Humming from the common Avro-style conventions; no Avro code or rule data is
  included.

No GPL code is included in the Android app. [`keyboard/LICENSES.md`](keyboard/LICENSES.md) lists each third-party
component of the Android keyboard; for the desktop app, core and iOS app the dependencies and licences are those
declared in `desktop/src-tauri/Cargo.toml`, `desktop/package.json`, `core/Cargo.toml` and their lock files.
