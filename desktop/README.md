# Humming for Windows, macOS and Linux

Hold `Ctrl+Shift+Space` (`Cmd+Shift+Space` on macOS), speak and release to insert your words in the focused app.
Speech recognition runs locally on sherpa-onnx. No Humming account or AI provider is required.

New here? Start with [First run](#first-run). If you want to check a build, use the
[device checklist](../docs/DEVICE_CHECKS.md).

## Privacy and network access

- **Models and updates:** Humming downloads speech models from GitHub and checks their SHA-256. The updater checks
  for new versions even when automatic installation is off.
- **Local history:** on by default, including **Try it here**. Entries can include both raw and cleaned text.
  To stop adding entries, uncheck **Keep a history on this computer** and **Save**. Delete older entries in
  **History**. Saved meetings are separate.
- **AI:** leave **Settings > Provider** set to **Off** to use local rules only. Ollama defaults to localhost;
  check the endpoint if you change it. A remote provider can receive selected text and instructions in Command
  Mode, meeting titles, notes and transcripts for summaries, or a question and matching excerpts for answers.
  Regular dictation uses the provider only if you also enable **Also polish regular dictations with AI**.
  Commands and polish can include the focused app and window title. The AI requests contain text, not audio.
- **Local HTTP API & MCP Server:** off by default. When enabled, local clients with the bearer token can read
  saved meetings and dictation history. Keep the token, copied MCP configuration and settings file private.

## What it does

| Feature | Status |
|---|---|
| Push-to-talk on a global shortcut (default `Ctrl+Shift+Space` / `Cmd+Shift+Space`), or press-to-toggle | yes |
| Paste into the focused app (clipboard + Ctrl/Cmd+V, attempts to restore previous clipboard text), or type key by key | yes |
| Offline speech-to-text: Parakeet Fast (110M) / Multilingual (0.6B v3) / Best (0.6B v2) on sherpa-onnx, as on Android, plus Lite and Balanced (Moonshine tiny 30 MB / base 111 MB, desktop only); downloaded on first run with a SHA-256 check, Lite first by default (quick start) | yes |
| Clean mode (Android rules): fillers, self-corrections ("3, no, 4pm" -> "4pm"), repeats, "4 pm" -> "4pm", capitals, final ? or . | yes |
| Spoken lists -> bullets ("first, eggs, second, milk") | yes (desktop extra, can be turned off) |
| Verbatim mode | yes |
| Voice commands: new line, new paragraph, period, comma, question mark... | yes |
| Personal dictionary: fixed spellings ("Okonkwo", "GitHub") and phrase replacements | yes |
| Long dictation (no limit by default; an optional cap in Settings; decoded after you stop, in <= 25 s windows cut at pauses, <= 8 s with Lite and Balanced) | yes |
| History on this computer: search, copy, delete, clear | yes |
| Tray / menu bar app, listening overlay with a live mic level | yes |
| Settings: shortcut (with a recorder), mode, microphone, paste method, overlay, start at login | yes |
| In-app "Try it" box (transcribe without pasting) and a cleanup tester | yes |
| Languages other than English | yes, with the optional Multilingual model (Parakeet v3: 25 European languages, detected automatically); English clean-up rules are skipped |
| Command Mode: select text and hold `Ctrl+Shift+E` (`Cmd+Shift+E` on Mac) | Offline rules for “change X to Y”, “delete X”, “capitalize X”; free-form edits require a configured AI provider |
| Meeting Notepad | Mic only by default; optional system audio with a compatible loopback or monitor source |
| Auto-update | yes (1.6): signed Tauri updater, Settings > Updates; checks 45 s after launch and every 4 hours. Exceptions: the Linux .deb only shows that a new version is out, and macOS updates itself from its first 1.6 build on. See the main README |
| Code signing / notarisation | not yet (needs the owner's certificates) |

## Models

| Model | Download (approx.) | Use it for |
|---|---|---|
| Lite | 30 MB | Short English notes, smallest download |
| Fast (default) | 104 MB | Everyday English dictation |
| Balanced | 111 MB | English dictation with less memory than Fast in the [benchmark](../docs/BENCHMARKS.md) |
| Best | 482 MB | English dictation with the lowest word error rate in that benchmark |
| Multilingual | 488 MB | English and 24 other European languages |

[Benchmark data](../docs/BENCHMARKS.md) compares all five models on 200 English clips. It does not measure
accuracy in other languages. Current archive sizes and hashes are in [models.rs](src-tauri/src/models.rs).

**Quick start (on by default).** With no model installed, downloading a model other than Lite also fetches
Lite first. You can use it while the larger model downloads. If your preferred model shows **Use** rather
than **in use**, select it before dictating.

**Old 5-minute caps (deliberate).** A settings file written by desktop 1.6.0 or earlier has no `schema` field. If it
holds `max_seconds = 300`, it is read once as "no limit" (`Settings::sanitized` in `src-tauri/src/settings.rs`): before
1.3.0, 300 was the default and cannot be told apart from a chosen 300, and 1.3.0 to 1.6.0 already rewrote 300 to "no
limit" on every load and save, so no such file can hold a 5-minute cap chosen there. If you want a 5-minute cap, set it
again in Settings; from the first desktop release after 1.6.0, a chosen cap (300 included) is kept.

Archives come from the sherpa-onnx GitHub release (`asr-models`), are checked against the same pinned size and
SHA-256 as the Android app (`src-tauri/src/models.rs`), and only the files the engine needs are unpacked into the
app data folder (`HUMMING_MODELS_DIR` overrides it). Weights: Parakeet CC-BY-4.0 (NVIDIA), Moonshine MIT (Moonshine AI); ONNX export and runtime:
sherpa-onnx (Apache-2.0), ONNX Runtime (MIT).

## Build

Use Node 20+, Rust stable and your platform's build tools. The first native build downloads the
sherpa-onnx static libraries. See [desktop CI](../.github/workflows/desktop.yml) for the exact build matrix.

- **macOS:** Xcode command line tools. A universal build needs both Rust targets:
  `rustup target add aarch64-apple-darwin x86_64-apple-darwin`.
- **Windows:** Visual Studio Build Tools with C++ support.
- **Ubuntu 22.04:** the [Linux CI job](../.github/workflows/desktop.yml) installs `libwebkit2gtk-4.1-dev`,
  `libayatana-appindicator3-dev`, `librsvg2-dev`, `libasound2-dev`, `libxdo-dev`, `libssl-dev`, `cmake` and
  `clang`; packaging also uses `patchelf` and `file`.

From the repository root in a POSIX shell:

```sh
cd desktop
npm ci
npm run build             # type-check and build the interface
(cd src-tauri && cargo test)
npm run tauri dev         # launch the native app, not just the Vite web server
```

For a local installer without the release team's updater key, run the following **from `desktop/`**.
This overrides updater artifact generation for this invocation only; do not distribute it as an official update.

```sh
npm run tauri build -- --config '{"bundle":{"createUpdaterArtifacts":false}}'
```

CI (`.github/workflows/desktop.yml`) type-checks and unit-tests on Linux, then builds an unsigned universal macOS
`.dmg`, Windows `.msi` + setup `.exe` and a Linux AppImage + `.deb`, uploaded as workflow artifacts with
`SHA256SUMS.txt`. Desktop 1.6.0 was built outside Actions (see the CHANGELOG); 1.8.0 was built by this workflow
through `release.yml`.

## How to open it (the builds are unsigned)

The Windows and macOS builds are **unsigned**: they are not signed with an Apple Developer ID or a Microsoft
code-signing certificate yet, so the operating system warns on first launch. Check the installer against the release's
`SHA256SUMS.txt` and proceed only if you trust the source.

**macOS** (universal `.dmg`, Apple silicon and Intel)
1. Open the `.dmg` and drag Humming to Applications.
2. Open Humming. macOS blocks the first open ("cannot be opened" / "could not verify"). Click Done.
3. Go to **System Settings > Privacy & Security**, scroll down, and click **Open Anyway** next to Humming.
4. Confirm with Open (and your password). From then on it opens normally.

Apple's guide: https://support.apple.com/en-us/102445

**Windows** (`.msi` or the setup `.exe`)
1. Run the installer.
2. SmartScreen shows "Windows protected your PC" with an unknown publisher. Click **More info**.
3. Click **Run anyway** and finish the installer.

When GitHub Actions runs, `desktop.yml` builds both installers on every push that touches `desktop/` or `core/`
(artifacts `humming-desktop-macos-universal` and `humming-desktop-windows-x64`, each with a `SHA256SUMS.txt`). Signing options are in `../docs/RELEASE_SIGNING.md`.

## First run

1. On **Dictation > Speech engine**, choose **Download** next to Fast and wait for **ready**. Allow microphone
   access. On macOS, give Humming **Accessibility** permission for automatic insertion as well.
2. In **Try it here**, click **Start talking**, say a sentence, then **Stop and transcribe**. Compare the result
   with **What the model heard**. This test does not paste into another app.
3. In a blank note, use `Ctrl+Shift+Space` (`Cmd+Shift+Space` on Mac). Keep the same field focused until the text appears.
   Ordinary dictation skips insertion when a capture-start app check is still pending or when the two
   app observations disagree. It offers the text for explicit copy instead. Matching app names cannot
   distinguish two fields or windows of the same app, or a switch during delivery. When neither app
   observation is available (for example, on pure Wayland or when a focus lookup fails), the selected
   paste/type method remains best effort. A sent keystroke is not proof the editor accepted the text.
   If holding keys is difficult, switch **Settings > Trigger mode** to **Press to start, press again to stop**, then **Save**.
4. If a shortcut conflicts with another app, use **Record a shortcut** and **Save**. If the shortcut or
   automatic insertion is unavailable (for example, under Wayland), copy the result from **Try it here** or
   **History** if enabled. If Humming reports that it couldn't confirm an ordinary dictation was inserted,
   check the target first. In Humming, **Copy to clipboard** is available for up to two minutes even when
   History is off. Recovery doesn't auto-copy or retry insertion. It doesn't hold selection rewrites or
   edit commands, and another recording clears the offer.

## Layout

```
desktop/
  index.html, overlay.html, src/*.ts|css   UI (Vite + TypeScript, no framework)
  src-tauri/src/lib.rs                     app state, hotkey, dictation flow, tray, commands
  src-tauri/src/audio.rs                   microphone capture (cpal), mono f32, live level
  src-tauri/src/insert.rs                  paste / type into the focused app (arboard + enigo)
  src-tauri/src/models.rs                  Parakeet models: download, SHA-256 check, unpack
  src-tauri/src/stt.rs                     sherpa-onnx recognizer, long-audio windows, resampling
  src-tauri/src/text_cleanup.rs            port of the Android TextCleanup.kt rules (+ tests)
  src-tauri/src/settings.rs, history.rs    JSON files in the app config / data folders
```
