# Changelog

## [4.0.0] - 2027-01-01

Humming 4.0 ships the Atelier v4.0 design foundation and cuts the generated TinyASR catalog code
by three quarters across desktop, Android and iOS, while hardening Android model downloads and correcting iOS copy.
Versions: Android `4.0.0` (`versionCode 4000`), desktop / core / `humming-core-fast` `4.0.0`, iOS
`4.0.0` (build `4000`).

- **TinyASR catalog consolidation**: one data-driven `scripts/generate_tinyasr_catalog.py` now emits
  the Rust, Kotlin and Swift catalogs from `scripts/tinyasr_packs.json`. The three generated files
  shrink from 1,493 to 375 lines with identical 38-pack metadata (ids, labels, URLs, pinned SHA-256
  checksums, download/disk sizes, languages and direct-file lists). A new
  `scripts/test_generate_tinyasr_catalog.py` fails if checked-in catalogs drift from the generator.
- **Atelier v4.0 design system**: `DESIGN.md` updated to v4.0 with the unified easing/state-motion
  contract, tactile press detent, and patterns adapted from OrbUI, Transitions.dev, Bencho, Awesmos
  and EvilCharts. iOS surface timing curves now use the v4.0 `cubic-bezier(0.22, 1, 0.36, 1)` ease.
- **Android downloads**: merged `DirectModelDownload.kt` into `ModelDownload.kt`, deduplicated
  stream/HTTP/progress constants, fixed negative byte accounting when re-downloading a wrong-size
  file, cleaned stale `.part`/`.chunks` files for already-valid targets, and wrapped worker failures
  as `IOException` so archive fallback still runs.
- **Android voice UI and Spoken Numbers**: voice settings copy now derives its language count
  (73 languages across 38 packs) and size range from the catalog instead of hardcoded stale numbers;
  removed dead `toggleClean` and `Context.dp`; added a fast candidate guard in Spoken Numbers.
- **iOS accuracy and state**: privacy copy now says the only network use is downloading the optional
  TinyASR packs the user chooses, the language count is corrected to 73 across 38 packs, and
  deleting the active speech pack clears the stored pack selection.
- **Docs and repository hygiene**: corrected language counts in architecture, user-guide and
  offline-verification docs; documented all version files (including lockfiles) in the release
  runbook; removed dead `desktop/src/level-meter.ts`, `rust/humming-core/bench/bench_parity.mjs` and
  `rust/humming-core/include/humming_core.h`.

## [3.9.1] - 2026-12-31

Bangla dictation now writes English speech in phonetic Bangla letters, and the editor integration test no
longer misses the recovery controls after Compose replaces the voice panel. Versions: Android `3.9.1`
(`versionCode 3901`), desktop / core / `humming-core-fast` `3.9.1`, iOS `3.9.1` (build `3901`).

- **Bangla keyboard, phonetic Bangla for English speech**: the Bengali TinyASR pack's English words are now
  transliterated to readable phonetic Bangla using a bundled 25,000-word English pronunciation dictionary
  (a CMUdict subset) plus common-word overrides. For example, speaking `in the phonetic in Bangla keyboard`
  on a Bangla keyboard produces `ইন দ্য ফোনেটিক ইন বাংলা কিবোর্ড`, and mixed Bangla/English keeps the Bangla
  words and converts only the English words. This replaces the previous Avro-only mapping that produced
  spellings such as `উন্দের্স্তান্দ`. A new **Bangla script for English words** setting (on by default) can
  keep English words in English instead. Bangla speech recognition itself is unchanged and still runs on
  the downloaded Bangla TinyASR pack.
- **Emulator editor gate**: UIAutomator now re-queries the Compose voice panel once when its cached
  accessibility tree misses the "Insert dictation" recovery control, matching the visible screen.

## [3.9.0] - 2026-12-31

Voice settings refinement: one-tap model download + activation, delete confirmation, clearer downloaded/active marks. Versions: Android `3.9.0` (`versionCode 3900`), desktop / core / `humming-core-fast` `3.9.0`, iOS `3.9.0` (build `3900`).

- **Tap a model = download + activate**: tapping any model or TinyASR pack selects it and starts its download immediately (or activates it at once when already on the phone). The separate "Download XX MB" button in the top card is gone; the card shows progress and status instead.
- **Delete confirmation**: the × on a downloaded model now asks "Delete <model>?" with the disk size before removing it, then clears the saved choice if it was the active one.
- **Clearer row layout**: the status mark and × sit in the title row with their own space, so text can no longer run under them. A downloaded model shows a grey local-storage (drive) icon; the active model shows a green check.

## [3.8.0] - 2026-12-31

One-tap updates, per-model delete/status in the voice list, and installed-first model switching. Versions: Android `3.8.0` (`versionCode 3800`), desktop / core / `humming-core-fast` `3.8.0`, iOS `3.8.0` (build `3800`).

- **One-tap Android update**: after the download, Android's install dialog opens automatically (no second in-app "Install" tap), and "Install now" reopens the pending dialog without downloading again. The Updates tab now explains the wait: confirm the dialog, then "Installing the update… Google Play Protect is verifying the app. This usually takes 15–30 seconds — please wait." with a progress bar.
- **Voice model list**: every downloaded model has a status symbol (green = active, grey = downloaded) and its own delete (×) button on the right; the top-of-page delete button is gone. Deleting the selected model clears the choice.
- **Installed models win when switching keyboards**: when the chosen model cannot recognize the active keyboard's language, the best already-downloaded model for that language is used before asking for a download — e.g. an English keyboard with Multilingual installed no longer prompts for Best. With no saved choice, the best installed model for the language is used.
- **Bangla dictation fix**: removed the forced Latin-to-Bangla transliteration of the Bengali TinyASR pack's English words (it produced unreadable spellings such as "ডএস ইত উন্দের্স্তান্দ…"); the pack's own mixed output is kept, with Bangla in Bengali script and English words in English.

## [3.7.0] - 2026-12-31

Dictation now follows the keyboard's language, the pack list shows every language, and Bangla keyboards get Bangla script for English words. Versions: Android `3.7.0` (`versionCode 3700`), desktop / core / `humming-core-fast` `3.7.0`, iOS `3.7.0` (build `3700`).

- **Dictation follows the active keyboard language**: `ModelStore.current()` now picks a model that recognizes the active subtype's language — e.g. the Bangla keyboard uses the Bangla TinyASR pack even while an English Parakeet model is selected. This is why Bangla speech produced nothing while English worked before: the English model was active. Live dictation, Quick Dictation and the model prewarmer all use the language-aware selection.
- **Bangla keyboard, Bangla script**: with a Bangla keyboard, Latin-script words in the recognized text are transliterated to phonetic Bangla (`BanglaPhonetic.transliterateLatinWords`), so mixed Bangla/English dictation comes out in Bangla letters.
- **All languages in the pack list**: TinyASR rows show every language of the pack in full (no more "English, Spanish +2"); long names wrap on screen. Each row keeps its one-line summary (single/multi-language, auto-detect, size, "On phone").

## [3.6.0] - 2026-12-31

Voice settings become compact and hardware-aware, and the FlorisBoard base picks up upstream fixes. Versions: Android `3.6.0` (`versionCode 3600`), desktop / core / `humming-core-fast` `3.6.0`, iOS `3.6.0` (build `3600`).

- **Voice settings model picker**: TinyASR rows are compact now (short name, language coverage, size, "On phone"); long pack names are abbreviated ("Bulgarian, Serbian +4") and the size label no longer squeezes into a vertical letter column. Models that need more RAM than the phone has are hidden, the recommended model is listed first, and TinyASR shows the pack for the phone's language with the full list behind "Show all 38 language packs".
- **Hardware- and language-aware preselection**: `recommended()` uses the phone's RAM and language — Best on 6 GB English phones, Fast on mid-range phones, Multilingual for the 25 European languages on 6 GB phones, otherwise the matching TinyASR pack (including lower-RAM European phones and English below 2.5 GB). `resolve()` falls back to that recommendation instead of always Fast.
- **FlorisBoard base sync (v0.6.0-alpha02 data and fixes)**: Emoji 17 / CLDR 48 emoji data, the S Pen/Stylus text-key input fix, and the Czech "o" / Slovak "u" long-press popup fixes. The upstream IME window rework is left for a later rebase because Humming's floating-keyboard layer replaces it.

## [3.5.1] - 2026-12-31

Fixes the TinyASR Android crash and simplifies choosing a TinyASR language pack. Versions: Android `3.5.1` (`versionCode 3501`), desktop / core / `humming-core-fast` `3.5.1`, iOS `3.5.1` (build `3501`).

- **Android TinyASR crash fix**: the JNI bridge returned a pointer to the engine but treated it as a pointer to an `Arc`, so the first native call after loading a TinyASR pack dereferenced garbage and killed the keyboard process. The handle is now a plain `Box<TinyAsrEngine>` raw pointer, and every JNI entry point catches Rust panics and reports them as a Java error instead of aborting the app.
- **Android Voice settings**: TinyASR now shows one pack suggested for the phone's language, with a "Show all 38 language packs" toggle, instead of listing all 38 packs at once. Each pack is a separate upstream TinyASR model (30-40 MB) covering one language group (there is no single all-language model); multi-language packs detect the spoken language automatically.

## [3.5.0] - 2026-12-31

Adds TinyASR multilingual offline dictation to Android, desktop and iOS: 75 languages in small language packs, with tinylid automatic language detection for multi-language packs, while English and the 25 European languages stay on Parakeet. Versions: Android `3.5.0` (`versionCode 3500`), desktop / core / `humming-core-fast` `3.5.0`, iOS `3.5.0` (build `3500`).

- **TinyASR multilingual dictation (Android, desktop, iOS)**: 38 offline language packs (75 languages, 30–40 MB each) from Telegram's Apache-2.0 TinyASR, vendored in `core/third_party/tinyasr` (commit `c2e03f2`, with the live-session bound for upstream issue #127). English and the 25 European languages stay on Parakeet; other languages (Bengali, Hindi, Arabic, Chinese, …) and smaller European languages Parakeet handles poorly use TinyASR, with automatic per-language routing on Android.
  - `core`: safe Rust wrapper (`tinyasr_engine.rs`), C ABI (`tinyasr_ffi.rs`, `include/humming_tinyasr.h`) and JNI bridge (`tinyasr_jni.rs`). Full-context transcription, optional tinylid language detection for multi-language packs, custom words as context phrases.
  - Android: `TinyAsrEngine` (JNI), 38-pack catalog (`TinyAsrModels.kt`), gzip unpack after SHA-256-pinned direct downloads, locale-aware recommended model, custom-word hints, model picker section.
  - Desktop: `Engine` abstraction over sherpa-onnx and TinyASR, 38-pack catalog, gzip unpack, TinyASR smoke test in CI.
  - iOS: TinyASR static library, 38-pack catalog with in-app download and verification, `TinyAsrPacksView` engine picker, live partials and final transcription in `Dictation`.
  - CI builds `libhumming_core.so` for Android ABIs with the NDK and the iOS static libraries (device + universal simulator).

## [3.4.3] - 2026-12-19

Brings zero-unpack parallel direct model downloads, RAM-aware first-run model selection, and faster standby wake to Desktop, hardens iOS cold-launch handoff and audio lifecycle recovery, and guards the Android emulator smoke test against blank-screen flakes. Versions: Android `3.4.3` (`versionCode 3403`), desktop / core / `humming-core-fast` `3.4.3`, iOS `3.4.3` (build `3403`).

- **Desktop Parallel Direct Downloads & RAM-Aware Auto Selection (`desktop/`)**:
  - Ported zero-unpack **4-stream parallel HTTP Range** direct downloads (`ModelFile`, `BEST_DIRECT`, `MULTI_DIRECT`) with pinned immutable Hugging Face commits, cross-host redirect Range preservation, `.chunks` resume, per-file SHA-256 verification, atomic staging commit (Windows-safe file replacement), and automatic fallback to streaming `.tar.bz2` archives on transport/HTTP errors (never falling back on checksum mismatches).
  - Added cross-platform cached RAM detection (`total_ram_mb()` via `/proc/meminfo` on Linux, `sysctlbyname("hw.memsize")` on macOS, `GlobalMemoryStatusEx` on Windows), wired `recommended()` into first-run setup defaults when `settings.json` does not yet exist, and exposed `transfer_bytes` and `recommended` in `list_models` and the Desktop UI (`Recommended` pill + accurate transfer sizes).
  - Skipped redundant dummy `warmup()` inference during synchronous on-demand wake (`ensure_engine_sync()`), keeping warmup strictly on the background `load_engine()` thread.
  - Added 6 unit tests covering pinned descriptors, redirect resolution, `/proc/meminfo` parsing + RAM scaling, 4-stream parallel redirected Range downloads, `.chunks` resume, fatal checksum mismatch skipping archive fallback, and transport fallback to `.tar.bz2`.
- **iOS Cold-Launch Handoff & Audio Lifecycle Hardening (`ios/`)**:
  - Wired `dictation.settings = settings` inside `HummingApp.init()` and before `startFromKeyboardHandoff()` in `RootView.onOpenURL` so cold-launch `humming://dictate` handoffs immediately honor user settings and custom words.
  - Added `AVAudioSession.interruptionNotification`, `AVAudioSession.routeChangeNotification` (`.oldDeviceUnavailable`), and `UIApplication.didEnterBackgroundNotification` observers in `Dictation.swift` (cleaned up in `deinit`) to finish/preserve active recordings or abort pending permission setup, and called `engine.reset()` in `releaseMicrophone()` to clear stale Bluetooth/route format caches.
  - Added `testInterruptionAndBackgroundTransitionsPreservePartialOrAbortPrepare` in `DictationSessionTests.swift`.
- **Android Emulator Smoke Reliability (`keyboard/`)**: Relaunched Humming in `ImeSmokeTest.homePreviewField()` if another package holds focus (matching `openInputMethodSettingsAndFindHumming()`), and added `KEYCODE_WAKEUP` + `wm dismiss-keyguard` at startup in `emulator_run.sh`.

## [3.4.2] - 2026-12-19

Fixes the Android `ForegroundServiceDidNotStartInTimeException` crash in `DictationService` reported on Android 17 (`sdk=37`) and eliminates initial keyboard and voice activation stalls. Versions: Android `3.4.2` (`versionCode 3402`), desktop / core / `humming-core-fast` `3.4.2`, iOS `3.4.2` (build `3402`).

- **Dictation Foreground Service Crash Fix (`keyboard/`)**: Switched `DictationService.begin()` from `Context.startForegroundService()` to `Context.startService()` so Android never imposes a fatal 5 s `fgRequired` deadline if microphone foreground-service promotion is refused (Android 14–17 while-in-use IME restrictions), if dictation stops before `onStartCommand()` executes, or if the main thread stalls under memory pressure. `onStartCommand()` still promotes immediately to `FOREGROUND_SERVICE_TYPE_MICROPHONE` when allowed, cleanly stops on `ACTION_STOP`, null intents, rapid `begin()` → `end()`, or promotion failure, and removes the foreground notification on destroy. Removed obsolete `SDK_INT >= O` guards (`minSdk = 26`).
- **Faster Initial Loading & Activation (`keyboard/`)**:
  - Snapshotted `NlpManager.providers` before slow dictionary I/O in `preload()` so main-thread `runBlocking` suggestion lookups no longer freeze the UI for 1–2 s on first keyboard open.
  - Added `DeferredSegmenter` in `StreamingSession.kt` to initialize `SileroSegmenter` (`libsherpa-onnx-jni.so` + `silero_vad.onnx`) on the background `humming-stt` thread instead of blocking the main thread on the first mic tap.
  - Stopped `CoreLoader.shouldUnloadOnTrim()` from evicting the idle speech model on `TRIM_MEMORY_UI_HIDDEN` (level 20) whenever the keyboard hides, and made `VoiceModelPrewarmer` reloadable after genuine memory trims with a `400 ms` delay (`0 ms` right after download) at `NORM_PRIORITY - 1` without redundant `warmup()` lock stalls.
  - Cached `ModelStore.totalRamMb()` and short-circuited `ModelDownloader.ensure()` before `ConnectivityManager` IPC when the model is already ready.
  - Prioritized `FlorisPreferenceStore.initAndroid` on `Dispatchers.IO`, moved stale-only `cacheDir` cleanup (>30 s) off the main thread in `FlorisApplication.init()`, and moved `DefaultEmojiCompatConfig.create()` + `load()` off the main thread in `FlorisEmojiCompat` (keeping `EmojiCompat.reset()` on `Main.immediate`).
  - Initialized Android 14+ enabled/selected IME state synchronously in `InputMethodUtils`, refreshed immediately on `Lifecycle.Event.ON_RESUME`, and lowered poll delay from `500 ms` to `200 ms`.
- **Regression Tests (`keyboard/`)**: Added 6 Robolectric tests in `DictationServiceTest.kt`, 4 unit tests in `DeferredSegmenterTest.kt`, and `TRIM_MEMORY_UI_HIDDEN` / `CoreLoader.isLoaded()` assertions in `VoiceMemoryTest.kt`.

## [3.4.1] - 2026-12-19

Eliminates the 60–90 second post-download BZip2 unpacking wait on Android first-run setup. Versions: Android `3.4.1` (`versionCode 3401`), desktop / core / `humming-core-fast` `3.4.1`, iOS `3.4.1` (build `3401`).

- **Zero-Unpack Parallel Direct Model Downloads (`keyboard/`)**: Added `DirectModelDownload.kt` (`DirectModelOps`, `ParallelRangeFetcher`, `openHttpWithRedirects`) and pinned immutable Hugging Face commit descriptors (`VoiceModel.directFiles`) for **Best** (`parakeet-tdt-0.6b-v2-int8`) and **Multilingual** (`parakeet-tdt-0.6b-ultra-int8`). Models now download raw `.onnx` + `tokens.txt` files directly over **4 parallel HTTP Range streams** with per-chunk `.chunks` resume, cross-host redirect preservation, and per-file SHA-256 verification (~0.5 s) — **0 seconds of BZip2 unpacking**. Falls back automatically to GitHub `.tar.bz2` if direct download fails with a transport/HTTP error.
- **Single-Pass Concurrent Streaming `.tar.bz2` Unpack (`keyboard/`)**: Replaced the 3 sequential archive passes (download → disk SHA-256 → disk BZip2 unpack) with a single overlapped `PipedOutputStream`/`PipedInputStream` pipeline so **Fast** (`104 MB`) and archive fallbacks hash and decompress live as bytes arrive.
- **Accurate Transfer Sizes & CI Hardening (`keyboard/`, `.github/workflows/`)**: Displayed `VoiceModel.transferBytes` in Android Voice settings and progress messages; added 3-attempt Gradle retry loop in `android-release.yml` for transient KSP plugin resolution blips.

## [3.4.0] - 2026-12-19

First-run model download stall fix, RAM-aware auto model selection with **Parakeet 0.6B Ultra** multilingual upgrade, cleaner Settings copy, upstream **FlorisBoard** (`v0.5.2` → `v0.6.0-alpha02`) fixes, and multi-platform reliability fixes across Android, iOS, Desktop, Core, and Rust. Versions: Android `3.4.0` (`versionCode 3400`), desktop / core / `humming-core-fast` `3.4.0`, iOS `3.4.0` (build `3400`).

- **96% Model Download/Unpack Stall Fix & Auto Selection (`keyboard/`, `desktop/`)**: Replaced hardcoded `96%` stall during pure-Java BZip2 unpacking with stage-aware progress (`downloading` 0–85%, `verifying` 85–89%, `unpacking` 90–99%, `ready` 100%), `256 KB` buffers, concatenated multi-stream BZip2 (`decompressConcatenated = true` / `MultiBzDecoder`), early tar exit once required files are extracted, atomic `.unpacking` staging, pre-flight disk-space check, scoped 15-minute `PARTIAL_WAKE_LOCK`, Wi-Fi re-check on retry, `OutOfMemoryError`-safe `state.running` cleanup, and model-switch cancellation. Added RAM/locale-aware automatic model selection (`VoiceModels.recommended`, `models::recommended_for_ram_mb`).
- **Top 3 Model Catalog Upgrade (`keyboard/`, `desktop/`)**: Upgraded `MULTI` from `parakeet-tdt-0.6b-v3-int8` to **`parakeet-tdt-0.6b-ultra-int8`** (`487 MB`, SHA-256 `d216b71d…37c09`, `670.6 MB` unpacked), alongside `FAST` (`parakeet_tdt_ctc_110m-en-36000-int8`, `104 MB`) and `BEST` (`parakeet-tdt-0.6b-v2-int8`, `482 MB`).
- **Cleaner Settings Copy (`keyboard/`, `desktop/`)**: Removed unnecessary Bangla-not-available disclaimers in Android and Desktop Voice settings (Avro Bangla phonetic typing/utilities/CLI/MCP remain unchanged), added `"Recommended"` badge on Android, disabled dependent cleanup toggles when cleanup is off, clarified `"Online (Connected)"`, added AI cleanup engine hint, indexed 7 missing Voice settings entries, and refreshed `UpdatesScreen` install permission on resume.
- **Upstream FlorisBoard & Fork Fixes (`keyboard/`)**: Backported composing/suggestion guard (PR #3195), clipboard sensitive dedup (PR #3194), Compose display text memoization & 5,000-char cap (PR #3303), fixed `clearHistory()` deleting pinned images, `MediaMetadataRetriever` leak & `LazyVerticalStaggeredGrid` keys, null-safe `FlorisImeSizing` insets, dark/light navigation bar icons, `NlpManager` `isInstanceAlive` typo, glide-typing zero-length/`NaN` guard, `EmojiPaletteView` hoisted `LaunchedEffect`, and `{clipboard}` snippet expansion.
- **iOS, Desktop, Core & Rust Fixes (`ios/`, `desktop/`, `core/`, `rust/humming-core/`)**: Added iOS `#+=` second symbols page, fixed mic long-press double-fire, cleared stale `latestDictation` after `VoiceEdit`, reset `inlineVoiceActive` on `.unavailable`, and set `IsASCIICapable: true`. Wired `humming-core-fast::spoken_numbers` into `core/src/text_cleanup.rs`, synced `KEEP_DOUBLED` in `cleanup_fast.rs`, preserved `last_text` across `history_enabled = false`, emitted `engine-loaded` for `#provider-badge`, persisted meeting device selects with `meeting_system_device` fallback, blocked updater restart during active meetings, fixed CLI MCP proxy error fallback, cleared clipboard sentinel on `grab_selection`, removed duplicate WebAudio start/stop cues, handled `lite` prefetch in `model-progress`, added `Esc` cancel in hotkey recorder, and expanded `Ctrl/Cmd+K` palette selector.

## [3.3.2] - 2026-12-19

Universal Android editor compatibility and automatic background media pause/resume during dictation. Versions: Android `3.3.2` (`versionCode 3302`), desktop / core / `humming-core-fast` `3.3.2`, iOS `3.3.2` (build `3302`).

- **Universal Editor Compatibility (`keyboard/`)**: Removed the `"This editor does not expose a safe insertion point"` blocker so dictation now works across Microsoft Copilot, WebViews, React Native, Flutter, Chrome inputs, and custom Compose editors. `InputConnection.readDictationCaret()` now tries `getSurroundingText`, falls back cleanly to `getExtractedText`, checks `getSelectedText` (still rejecting active selections), and permits best-effort capture/commit when an editor omits caret metadata (`DictationCaret.Rejected.UNKNOWN`) or restarts its `InputConnection` wrapper for the same target. Switching fields/apps and entering protected/password fields remain strictly guarded.
- **Automatic Media Pause & Resume (`keyboard/`)**: Added `DictationAudioFocus` (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` with `USAGE_ASSISTANT` + `CONTENT_TYPE_SPEECH`) and **Pause media while dictating** (`Prefs.KEY_PAUSE_MEDIA`, **ON** by default) in Voice Settings. Background videos, YouTube PiP, music, and podcasts now pause automatically when dictation starts (Offline, Connected, and Quick Settings sheet) and resume when capture stops or cancels.

## [3.3.1] - 2026-12-19

Full-width, ultra-responsive symmetric dot-matrix waveform strip across Android, iOS, Desktop, and Rust Core. Versions: Android `3.3.1` (`versionCode 3301`), desktop / core / `humming-core-fast` `3.3.1`, iOS `3.3.1` (build `3301`).

- **Full-Width Dictation Waveform Strip (`keyboard/`, `ios/`)**: During active normal-motion dictation, the capsule pill left of `✕` and `✓` now dedicates **100% of its width** to the live 7-row dot-matrix waveform (removing the `[Connected]`/`[On-device]` badge, `"Listening"` label, live draft text, and timer clutter while preserving TalkBack route semantics, reduced-motion calm status fallback, and synthetic debug preview labels). Also applies to Android's Quick Settings bottom sheet and iOS `DictateView`'s bottom dock.
- **Bold Symmetric Column-Fill & 31 FPS Metering (`keyboard/`, `ios/`, `desktop/`, `rust/humming-core/`)**: Replaced the single-dot sine curve with a symmetric vertical column-fill waveform featuring alpha-scaled dot radii (`1.45dp` / `1.45pt`), tighter vertical spacing, seamless `2π/0.55` phase wrapping, **96-sample** Android / **64-sample** iOS level buffers, **32 ms (~31 FPS)** `WavRecorder` read chunks and `VoiceLevelMeter` updates (`LEVEL_GAIN = 20.0`), **32 ms** iOS level timer, and a perceptual `sqrt` RMS curve for Android Connected (`SpeechRecognizer`) mode.

## [3.3.0] - 2026-12-19

Unified **Hex-style Suggestion-Strip Dot-Matrix Voice UI** across all five platforms (keys stay stationary and visible while dictating), shared **Spoken Numbers ITN** (57 cross-platform parity vectors), **FastAnything** zero-regex core extensions, **Ctrl/Cmd+K Quick Palette**, **Tray Speech Model Switcher**, **`POST /v1/process` + 11-tool MCP**, and Hex mobile keyboard ergonomics (`SteadyStrip`, spacebar trackpad, delete-slide, undo dictation, `JustCopied`, push-to-talk, Quick Settings tile, offline synthesized sound cues). Versions: Android `3.3.0` (`versionCode 3300`), desktop / core / `humming-core-fast` `3.3.0`, iOS `3.3.0` (build `3300`).

- **Unified Suggestion-Strip 7-Row Dot-Matrix Voice Scope (`DESIGN.md` v3.1, `keyboard/`, `ios/`, `desktop/`, `rust/humming-core/`)**:
  - **Android IME:** Removed full-keyboard voice replacement so keys never vanish or jump height; tapping/holding the mic smoothly morphs the `Smartbar` (`220ms` Atelier easing, instant under reduced motion) into a hairline capsule well with live status/draft + 7-row scrolling Rose Garnet dot-matrix scope (`VoiceDotScope.kt`), `✕` cancel (also cancels active transcription), and `✓` finish/spinner circle in the mic slot. Added `FLAG_KEEP_SCREEN_ON` during active capture, `tap` (hands-free) / `hold >= 350ms` (push-to-talk) / `slide > 14dp` (engine menu), and **Undo dictation** chip (`15s` TTL, cleared on typing).
  - **iOS App & Keyboard Extension:** Replaced full-keyboard `VoiceOrbView` replacement with the matching `40pt` top suggestion-strip morph (`DotScopeView.swift`, 30 fps `TimelineView` + `Canvas`, zero dots under `accessibilityReduceMotion`), keeping QWERTY/Symbols keys visible and stationary. Updated `DictateView.swift` bottom dock to the same Atelier capsule bar.
  - **Desktop Overlay & Workspace:** Replaced 9-bar meter in `overlay.html` and `#try-meter` in `index.html` with the shared 60fps `devicePixelRatio`-scaled 7-row `<canvas>` scope (`dot-scope.ts`) plus locked-state `✕` cancel / `✓` finish buttons (`cancel_capture` / `stop_capture`, toggling `set_ignore_cursor_events(!locked)`).
- **Shared Spoken Numbers ITN & FastAnything Zero-Regex Core (`core/`, `rust/humming-core/`, `keyboard/`, `ios/`)**: Added **57** canonical parity vectors in `core/testdata/spoken_numbers_vectors.json`, implemented zero-regex `spoken_numbers.rs`, `dot_scope.rs`, and `cleanup_fast.rs` (C-ABI + WASM exports, zero new crates), wired `humming-core-fast` into `core/src/cleanup.rs` (with `CleanupOpts.spoken_numbers`), and ported rule-for-rule parity to `SpokenNumbers.kt` and `SpokenNumbers.swift` (protecting dictionary entries, mid-sentence proper nouns, arithmetic clauses, and existing digits; zero `Pattern.UNICODE_CHARACTER_CLASS`).
- **Hex Mobile Ergonomics (`keyboard/`, `ios/`)**: Added `SteadyStrip` (keeps surviving suggestions stationary while extending a word prefix), **JustCopied** 2-minute fresh-copy paste chip (Android), **SwipeAction.START_DICTATION** (hold spacebar to dictate), accelerating **HeldDeleteWords** (`500 -> 90 ms` floor), **opt-in synthesized offline `DictationSounds`** (`AudioTrack` / WebAudio, zero asset bloat, `120ms` head mute guard), **opt-in `QuickDictationTile`** Quick Settings tile + bottom sheet (Android, zero network APIs), iOS spacebar trackpad cursor slide, and iOS delete-key slide-left word delete.
- **Hex v3.9 Desktop Parity (`desktop/`)**: Added **`Ctrl/Cmd+K` Quick Settings & Command Palette** (`quick-palette.ts`, accent-/case-insensitive search with row highlighting), **System Tray `"Speech model"` submenu** (`CheckMenuItem` instant switcher), **`POST /v1/process`** local HTTP endpoint + **`humming_process_text`** MCP tool (now **11 MCP tools**), and synthesized WebAudio sound cues (`sound-cues.ts`).

## [3.2.0] - 2026-12-19

Zero-CVE security upgrade (`sherpa-onnx 2.0.4` + `tauri 2.13.1` / `gtk 0.19.0` / `webkit2gtk 3.1.0` / `glib 0.22.11` / `zip 9.9.0`), full iOS **Auto-Correct & Cancel-on-Erase** completing Issue #33 across both Android & iPhone/iPad, and release/Pages mirror race hardening. Versions: Android `3.2.0` (`versionCode 3200`), desktop / core `3.2.0`, iOS `3.2.0` (build `3200`).

- **Zero-CVE Dependency & Speech Engine Upgrade (`desktop/`, `keyboard/`)**: Upgraded `sherpa-onnx` from `1.13.8` to `2.0.4` across desktop (`sherpa-onnx-sys 2.0.4`) and Android (`sherpa-onnx-2.0.4.aar`, SHA-256 `1a0408dd…05efc`, `javap`-verified compatible with `LocalEngine.kt` & `StreamingSession.kt`), and upgraded `tauri` to `2.13.1` (`tauri-build 2.8.1`, `tray-icon 0.27.0`, `gtk 0.19.0`, `webkit2gtk 3.1.0`, `glib 0.22.11`, `zip 9.9.0`). Completely removed `zip 2.4.2` and `glib 0.18.5`, eliminating all 4 open Dependabot alerts (`#6` critical, `#7` high, `#8` medium, `#1` medium → `0` alerts). `npm audit` clean (`0 vulnerabilities`).
- **iOS Auto-Correct & Cancel-on-Erase (`ios/`, Issue #33)**: Added `AutoCorrectUndo`, `AutoCorrectEngine` (53 curated English typo/contraction rules, `DevVocab.canonicalTerm(for:)` casing reuse, and single-word `spoken -> written` overrides), and `AutoCorrectSession` to `HummingCore`. Wired `SharedStore`, `AppSettings`, Atelier `SettingsView` toggles (**Auto-correct on Space**, **Cancel autocorrect on erase**), `KeyboardViewController` (with `textDidChange` sync & document/selection guards), and `KeyboardTab` preview. Added **16 unit tests** in `AutoCorrectUndoTests.swift` and `testKeyboardPreviewAutoCorrectAndCancelOnErase()` in `DictationSmokeTests.swift`.
- **Release Pipeline & Homepage Hardening (`.github/workflows/`, `README.md`, `play/site/`, `scripts/`)**: Added tag-pinned `release_tag` input to `pages.yml` invoked by `release.yml` plus `Cache-Control: no-cache` 24×20s feed polling to eliminate the CDN race on final releases; bumped `desktop.yml` `rust-cache` key to `v5-sherpa`; added dark/light Atelier banners, Launch Poster, 5-platform release dock graphic, CTA buttons, and direct release download links across `README.md` and `play/site/`.
- **Colab Ultra Verification**: Verified on Ubuntu 24.04.5 LTS (`glib-2.0 2.80.0`, `webkit2gtk-4.1 2.52.6`): `core` `81/81`, `rust/humming-core` `6/6` + `wasm32`, `desktop` `npm run build` + `0` vulnerabilities, `desktop/src-tauri` `104/104`, real-clip Parakeet E2E on `sherpa-onnx 2.0.4` (`load_ms=1917`, `stt_ms=615`), headless PulseAudio dual-track E2E (`version="3.2.0"`, 10 MCP tools, Whisper `-30.00 -> -21.94 dBFS`), `ktlint 1.7.1`, and `detekt 1.23.8`.

## [3.1.0] - 2026-12-18

Developer CLI & MCP parity release adding **Smart Hold + Double-Tap Lock**, direct **WAV file transcription**, smart per-app formatting profiles (`auto_app_profiles`), `0.8 s` adaptive overlay drafts, `humming` CLI + `humming mcp` stdio server, `local-api.json` discovery, `POST /v1/streams`, **10-tool** HTTP `/mcp`, and backend-preferred History Markdown/JSON export. Versions: Android `3.1.0` (`versionCode 3100`), desktop / core `3.1.0`, iOS `3.1.0` (build `3100`).

- **Developer CLI, Stdio MCP & Streaming API (`desktop/`)**: Added `humming` CLI (`transcribe`, `mcp` stdio JSON-RPC 2.0 server), `local-api.json` discovery, `POST /v1/streams`, **10 MCP tools** on `POST /mcp`, a one-click **Copy stdio MCP** button (`#api-copy-stdio-mcp`), and updated Settings API documentation covering `/v1/streams`, `/v1/bangla`, and `/v1/autocorrect`.
- **Smart Hold + Double-Tap Lock, WAV Transcription & Per-App Formatting (`desktop/`)**: Added `"smart"` trigger mode (`Smart: hold to talk, double-tap to lock hands-free`) in Settings, `0.8 s` adaptive live overlay draft previews, a secondary **Transcribe WAV** file action (`#try-file-btn` / `#try-file-in`) in the Dictation workspace calling `transcribe_wav_bytes`, and `auto_app_profiles` (`Code`, `Terminal`, `Chat`, `Formal`) in Settings Text Cleanup.
- **History Export, Screen Harness & Competitive Benchmarks (`desktop/`, `docs/ci/desktop_screens.mjs`, `COMPETITORS.md`)**: Added **Export .json** (`#hist-export-json`) alongside `#hist-export`, preferring backend `export_history_markdown` / `export_history_json` with client fallbacks; aligned `docs/ci/desktop_screens.mjs` to `3.1.0` (`mode: "smart"`, `auto_app_profiles: true`, WAV and history export mocks); updated `COMPETITORS.md` honestly against the latest `anomalyco/hex` release.

- **Visual Atelier Showcase Upgrade (`README.md`, `play/site/`, `docs/showcase-*.png`, `scripts/`)**: Upgraded the GitHub repository landing page and `play/site/` around dark Obsidian Velour and light Archival Alabaster (`DESIGN.md`) showcase renders (`showcase-platforms`, `showcase-features`, `showcase-pipeline`, `showcase-benchmarks`), a live SVG `<symbol>` 10-mode sandbox, Atelier walkthrough strips, and updated brand graphics (`banner.png`, `social-preview.png`, `poster.png`, `feature-graphic-1024x500.png`).
- **Hot-Path Optimization, Code Reduction & Colab Verification (`core/`, `rust/humming-core/`, `desktop/`, `ios/`, `keyboard/`, `play/site/`)**: Reduced first-party code across the 8 main subsystems from `30,598` to `18,523` lines (`-39.5%` vs `origin/main`: `core/src` `-49.3%`, `rust/humming-core/src` `-40.9%`, `desktop/src-tauri/src` `-40.3%`, `desktop` UI `-44.5%`, `play/site` `-49.0%`, SVG renderers `-45.9%`, `ios` Swift `-46.6%`, `com/humming` Kotlin `-19.0%`) with unified `api_dispatch.rs`, O(1) phrase/vocab indexes, flat `f32` sinc resampling, and zero dropped features or tests. Verified on Colab Pro (`core` `81/81`, `humming-core-fast` `6/6` + `wasm32`, `desktop/src-tauri` `104/104` + TS `vite build`, `ktlint 1.7.1`, `detekt 1.23.8`, Playwright 9-viewport QA `0` overflow / `0` broken images), with release CPU microbenchmarks (`5.06 us/op` dev vocab, `109.04 us/op` text cleanup, `1626.92 us/op` 1s 48->16 kHz sinc resample, `6231.25 us/op` 10s 16 kHz conditioning, `232.45 us/op` 10s VAD, `0.75 us/op` Bangla sentence, `0.54 us/op` autocorrect).

## [3.0.0] - 2026-12-17

Production release unifying all 5 platforms around **Atelier Ink & Alabaster** (`DESIGN.md` v3.0), **FastAnything** (`humming-core-fast`) acceleration wired into `humming-core` and desktop, consolidated cross-platform cleanup (`text_cleanup`), 3-way Rust/Kotlin/Swift parity vectors (`dev_vocab`, `bangla`, `snippet`), **Botless Meeting Notepad Pro**, offline Avro Bangla utilities across all clients, Android emulator & Issue #33 reliability hardening, and the multi-condition CPU + NVIDIA Tesla T4 GPU benchmark suite. Versions: Android `3.0.0` (`versionCode 3000`), desktop / core / `humming-core-fast` `3.0.0`, iOS `3.0.0` (build `3000`).

- **FastAnything (`humming-core-fast`) Integration & Ponytail Deduplication (`core/`, `desktop/src-tauri/`, `rust/humming-core/`)**: Consolidated desktop's duplicated `text_cleanup.rs` into `humming_core::text_cleanup` (`desktop/src-tauri/src/text_cleanup.rs` re-exports `humming_core::text_cleanup::*`), wired `humming_core_fast::autocorrect::damerau_levenshtein` + `OnceLock` Soundex/first-char buckets into `core/src/vocab.rs` (82 compound phrase rules, 153 dev terms, 432 stop-word guards), added single-pass `{date}`/`{time}`/`{clipboard}` snippet expansion and `AppProfile` formatting, added desktop HTTP routes `POST /v1/bangla` & `POST /v1/autocorrect`, registered Tauri IPC commands (`transliterate_bangla`, `autocorrect_suggest`, `catchup_meeting`, `suggest_meeting_title`, `export_meeting_json`), and expanded the opt-in `127.0.0.1` MCP JSON-RPC 2.0 server from 5 to **8 tools** (`humming_transliterate_bangla`, `humming_autocorrect`, `humming_catchup_meeting`).
- **3-Way Cross-Platform Parity (`core/testdata/`, `keyboard/`, `ios/HummingCore/`)**: Ported `DevVocab` (82 phrase rules + `"ci cd"`, 153 pack terms, 432 stop words, Soundex, bounded OSA transposition distance), `BanglaPhonetic`, and `{date}`/`{time}`/`{clipboard}` snippet expansion + non-English locale guards to iOS `HummingCore` (`DevVocab.swift`, `BanglaPhonetic.swift`, `TextCleanup.swift`) and Android (`DevVocab.kt`, `TextCleanup.kt`), verified against shared `core/testdata/{dev_vocab_vectors,bangla_vectors,snippet_vectors}.json` (`24`, `55`, `12` vectors).
- **Botless Meeting Notepad Pro & Offline Avro Bangla UI (`desktop/`, `ios/`)**: Added `meetings::catchup_digest`, `meetings::suggest_title`, `History::export_markdown`/`export_json`, speaker track filter (`All` / `[You]` / `[Remote]`), **Catch Me Up**, auto-title suggestion, JSON export, an offline **Avro Bangla Phonetic Utility** card on Desktop, and an expandable **Bangla Phonetic Quick Pad** on iOS.
- **Unified Atelier Ink & Alabaster Design System (`DESIGN.md` v3.0, `docs/BRAND.md`, `desktop/`, `keyboard/`, `ios/`, `play/site/`, `scripts/render_social_preview.py`)**: Aligned light (`#FAF8F5` / `#FFFFFF` / `#A02E4F`) and dark (`#0E0D0F` / `#161518` / `#E56B8A`) tokens with `System` / `Light` / `Dark` toggles across Desktop, Overlay (`overlay.html`/`overlay.css`), iOS, Android (updating `humming_light`, `humming_dark`, `humming_amoled` and adding `humming_atelier_light` & `humming_obsidian_dark` — all 5 verified `>= 4.5:1`), the 10-mode GitHub Pages site (`play/site/`), and regenerated Obsidian Velour PNGs (`banner.png`, `social-preview.png`, `poster.png`, `feature-graphic-1024x500.png`).
- **Colab v3.0 Benchmarks & Headless E2E (`docs/bench/v3-*.json`, `v2-colab-multicondition-wer.json`, `v2.1-ab-gate.json`)**: Verified `core` (`81/81`), `rust/humming-core` (`6/6`), `desktop/src-tauri` (`91/91`), FastAnything WASM parity & speedups (`v3-fastanything-bench.json`: **289.01x** 8k BK-Tree autocorrect `1429.92 -> 4.95 us/op`, **5.86x** Bangla 200-sentence batch `1437.48 -> 245.15 us/op`, **1.47x** 10 s VAD `276.96 -> 187.80 us/op`), expanded `vocab.rs` A/B (`v3-ab-gate.json`, `-5.47%` Fast `16.42% -> 10.95%` & `-2.48%` Best `11.44% -> 8.96%` with `gTTS` fallback vs neural `edge-tts` in `v2.1-ab-gate.json`, `0.00%` clean/test-other regression), headless PulseAudio virtual-loopback E2E (`v3-colab-headless-e2e.json`: `version: "3.0.0"`, `8` MCP tools, Whisper `-30.00 -> -21.94 dBFS`), and Playwright 9-viewport Atelier site QA (`0` overflow, `0` broken images, `0` console errors).
- **Android Emulator, Issue #33 & Signal Foundations (`keyboard/ci/`, `androidTest/`, `core/src/dsp.rs`)**: Fixed the Compose recomposition race and clickable-parent UIAutomator selector in `VoiceEditorIntegrationTest` / `VoiceFixtureEditorActivity`, added WAV header + 3-attempt download retry in `emulator_run.sh`, added `AutoCorrectUndoTest` coverage for hardware space commits and non-collapsed cursor updates (Issue #33), plus Hann-windowed sinc resampling, always-on 80 Hz HPF, idle model RAM unload, `cpal` audio chimes, CSPRNG local API tokens, and the 8-model 7-condition CPU + NVIDIA Tesla T4 GPU benchmark suite.

## [2.0.0] - 2026-11-27

Dual-track botless Meeting Notepad (Windows WASAPI output loopback + Unix/Mac monitor), built-in local MCP JSON-RPC 2.0
server, live rolling overlay draft preview, Whisper Mode (`-54 dB` VAD + auto-gain), local productivity stats, focused
window-title AI context, interactive 8-mode homepage, v2.0 launch graphics, and streamlined agent/script tooling.
Versions: Android 2.0.0 (versionCode 2000), desktop and core 2.0.0, iOS 2.0.0 (build 2000).

- **Dual-track botless Meeting Notepad (`audio.rs`, `meetings.rs`, `lib.rs`)**: capture your microphone (`[You]`) and
  system audio (`[Remote]`) simultaneously — using native Windows WASAPI output loopback (`cpal` output config via
  `build_input_stream`) or PipeWire/BlackHole monitor inputs on Linux/macOS — with a live recording audio meter,
  speaker-tagged transcript/digests/Ask citations, and one-click `.md` file download.
- **Built-in Local MCP Server & Expanded HTTP API (`mcp.rs`, `local_api.rs`)**: opt-in `127.0.0.1` Bearer-authenticated
  server adds `POST /mcp` (JSON-RPC 2.0 exposing `humming_list_meetings`, `humming_get_meeting`,
  `humming_search_meetings`, `humming_list_history`, and `humming_cleanup_text`), `GET /v1/meetings`, and
  `GET /v1/history`, plus a one-click `Copy MCP config` button in Settings for Claude Desktop and Cursor.
- **Live Overlay Draft Words & Whisper Mode (`audio.rs`, `stt.rs`, `overlay.ts`)**: optional non-blocking 1.4-second
  rolling partial transcript preview inside the expanded `360x88` frosted overlay pill, serialized via `SherpaEngine`
  `decode_lock` / `try_transcribe`; Whisper Mode lowers VAD to `-54 dB` and applies automatic gain boost (`apply_whisper_gain`)
  for quiet speech without clipping normal dictation.
- **Local Productivity Stats & Window-Title Context (`history.rs`, `focus.rs`, `llm.rs`)**: Home tab displays live
  on-device `Words dictated`, `Avg WPM`, `Time saved`, and `Median speed`, plus active inference accelerator badge;
  Command Mode and AI polish optionally forward normalized active window titles to local Ollama / BYOK models; History
  adds Markdown export and Dictionary adds starter per-app tone presets.
- **Repo Hygiene, Skills & Script Polish (`AGENTS.md`, `.agents/skills/`, `scripts/`, `quality.yml`)**: consolidated
  agent rules into `AGENTS.md` + 5 on-demand workflow skills, fixed unclosed file handles (`ResourceWarning`) across
  release/site Python scripts, unified script discovery in `quality.yml`, and reduced verbose CI log spam.
- **Website & Launch Graphics (`play/site/`, `docs/poster.png`, `docs/banner.png`)**: updated `play/site/` with the
  v2.0 bento architecture grid, 8-mode interactive pipeline demo, and regenerated brand graphics & desktop screenshots.

## [1.9.0] - 2026-11-27

Command Mode, Per-App Tone, Offline Botless Meeting Notepad, Cross-Meeting Q&A, Local HTTP API, GPU provider toggle,
Re-paste shortcut, glassmorphic overlay, Android ICU regex crash fix, and refreshed homepage/poster. Versions: Android
1.9.0 (versionCode 1900), desktop and core 1.9.0, iOS 1.9.0 (build 1900).

- **Desktop Command Mode, Per-App Tone & Local Ollama / BYOK AI (`llm.rs`)**: select text in any app and hold
  `Ctrl+Shift+E` / `Cmd+Shift+E` to rewrite it by voice using 100% local Ollama, optional BYOK OpenAI/Anthropic/Gemini
  (HTTPS enforced for remote hosts), or deterministic offline `VoiceEdit` fallback; added per-app tone rules (offline
  casual/bullets + optional AI polish), CSV dictionary import/export, and one-click "Teach word" in History.
- **Desktop Offline Botless Meeting Notepad & Ask Across Meetings (`meetings.rs`)**: new Meetings tab with continuous
  12-second chunked Parakeet transcription (mic or system loopback/monitor device, zero call bots), split-pane manual
  notes + live timestamped transcript, template-based Markdown synthesis (Ollama, BYOK, or deterministic offline
  action-item digest), cross-meeting cited search/Q&A ("Ask across all meetings"), and one-click Markdown copy.
- **Desktop Re-paste Shortcut, GPU Execution Provider & Local HTTP API (`local_api.rs`, `stt.rs`)**: global re-paste
  last dictation shortcut (`Ctrl+Shift+V` / `Cmd+Shift+V`), optional CoreML / DirectML / CUDA provider selector with
  automatic CPU fallback, and opt-in `127.0.0.1` Bearer-token HTTP API (`GET /health`, `POST /v1/transcribe`,
  `POST /v1/cleanup`).
- **Desktop UX & Overlay**: glassmorphic animated floating pill (`overlay.css` / `overlay.ts`) with live elapsed timer,
  11-bar mirrored waveform, and distinct Listening / Command Mode / Rewriting states; brand SVG waveform icon in
  sidebar; "Meeting Notepad" and "Copy last dictation" tray actions.
- **Android offline dictation crash fix (#22)**: removed `Pattern.UNICODE_CHARACTER_CLASS` from `VoiceEdit.kt`
  (unsupported on Android's ICU regex engine, where it threw `IllegalArgumentException` on first offline dictation),
  replaced `\b` with explicit Unicode word boundaries (`[\p{L}\p{M}\p{N}_]`), added Unicode target unit tests in
  `VoiceEditTest.kt`, and added an Android 14 emulator check (`ImeSmokeTest.voiceEditRunsOnAndroidArt`).
- **Android crash dialog copy fix (#22)**: `CrashDialogActivity` now uses a short clipboard label
  (`"Humming crash report"`), caps oversized clipboard text safely at 200,000 characters, and catches clipboard
  errors instead of crashing when copying large logs.
- **Competitor binary teardown, banner, poster, and interactive homepage**: added primary-source teardowns & verified
  installer sizes (Humming vs Hex by Anomaly, Granola, Wispr Flow, Typeless) in `COMPETITORS.md`; generated v1.9
  `docs/banner.png`, `docs/poster.png`, `docs/social-preview.png`, and `play/graphics/feature-graphic-1024x500.png`;
  added interactive 6-mode pipeline demo and animated sound-wave hero to `play/site/index.html`.

## [1.8.1] - 2026-11-25

Fixes from the November 2026 production audit. Versions: Android 1.8.1 (versionCode 1801), desktop and core 1.8.1,
iOS 1.8.1 (build 1801).

- **Partial model downloads (Android)**: when a model download stream ends early (truncated transfer),
  `ModelStore.download` now checks the downloaded byte count before SHA-256 verification and keeps the `.part` file
  for HTTP `Range` resume instead of deleting it as a checksum mismatch (#24).

- **Update host**: new builds read their update feeds from the GitHub Pages site
  (`https://muhib-karim.github.io/humming-keyboard/updates/`), which `pages.yml` deploys and checks, instead of
  `humming-keyboard.pages.dev`, which no workflow deployed: it still served the 1.7.1 feeds after 1.8.0 was released, so
  installed apps were not offered 1.8.0. Versions 1.6 to 1.8.0 keep asking the old host; what to do about it is in
  `docs/RELEASING.md` ("Legacy update host"). On Android the About screen's repository, issue and changelog links, and
  on desktop the "download it from" hint, now point at the public GitHub repository. The privacy policy names the new
  host.
- **Release checks**: after a deploy, `pages.yml` waits until each live feed is the file it just deployed (the 1.8.0
  release run had checked a cached 1.7.1 feed and passed) and verifies every desktop bundle the site serves against
  its signature (`verify_updater.py --base-url`).
- **One gate for pull requests**: `ci.yml` runs the quality checks (ktlint, detekt, gitleaks, website, script tests)
  on every pull request and each platform's tests when its code, or the shared test vectors, changed; its `gate` job
  is the single status check to require on `main`. Before, the platform workflows were skipped by their path filters
  on unrelated pull requests, so they could not be required, and `main` required nothing. Pull request builds no
  longer receive the updater signing key. `screens.yml` and `wer-bench.yml` no longer start on every release tag.
- **Custom words (Android)**: a replacement whose written side starts with "@", such as `at sign -> @` or
  `my handle -> @muhib`, was read as an app tag with nothing to type and the whole line was ignored. It now works; an
  app tag after it (`my handle -> @muhib @slack`) still applies.
- **Clean-up (Android, desktop, iPhone)**: the word "ER", written in capitals by the speech engine, was removed as
  the filler "er" ("She went to the ER." became "She went to the."). Only "er" and "Er" count as the filler now. Same
  change and tests in `TextCleanup.kt`, `text_cleanup.rs` and `TextCleanup.swift`.
- **Core clean-up**: the "Actually, no, ..." sentence restart measured where to cut in a lowercased copy of the
  sentence and cut the original there. After a character whose lowercase form is longer ("İ") the result was wrong
  ("... at tfour o'clock?"), or the core panicked when the cut fell inside a character. Offsets now come from an
  ASCII-lowercased copy, which keeps every byte position.
- **Edit by voice (desktop, core)**: "replace Émile with émile" was treated as a command by the Rust core, because it
  compared the two sides ignoring ASCII case only; the desktop app then deleted and retyped the same text and dropped
  the words. A case-only change is now refused for any alphabet, as on Android and iPhone. The shared test set has
  36 cases.
- **Best model download**: on 7 November 2026 the sherpa-onnx project replaced
  `sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2` on its `asr-models` release (now 482,440,461 bytes). The SHA-256
  and size pinned in the Android and desktop apps no longer matched, so new downloads of the Best model were refused
  (nothing unverified was installed; a model already on the device kept working). The apps now pin the new file,
  `6fc4426b54aa549a0019b8a75b8dea59164e71790a37ac56a045ad57f915f714`. `wer-bench.yml` carries the same pin and size:
  on CI it downloads the archive, checks both, and decodes LibriSpeech with the files the apps load
  (`encoder.int8.onnx`, `decoder.int8.onnx`, `joiner.int8.onnx`, `tokens.txt`, same folder name, same sherpa-onnx
  1.13.8). It now fails if a model it downloaded is missing from its report or decodes nonsense.
- **Multilingual model download**: the same happened to `sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2`, replaced
  upstream three minutes later (now 487,211,443 bytes), so new downloads of the Multilingual model were refused too.
  The apps now pin `1495e91b59d7fc53ddca91f3431758ec99f8fa253fdb0e1e851be0f72b14b0f9`, the digest GitHub reports for the
  asset. This model was not in `wer-bench.yml`, which is why CI did not report it; it is now, with the same checks.
- **Documentation**: the README gains a Quickstart and the lint, core, desktop and script-test commands, and no longer
  says that Humming cannot edit text by voice or that offline voice is English only (both changed in 1.8). Several
  documents still said that GitHub Actions does not run and that the repository is private; corrected.

## [1.8.0] - 2026-10-28

Edit by voice on every platform, two more speech models, every model measured side by side, and the open-source
desktop apps Handy and Amical in the comparison. Versions: Android 1.8.0 (versionCode 1800), desktop and core 1.8.0,
iOS 1.8.0 (build 1800).

- **Edit by voice (gap D5)**: a whole utterance such as "change Tuesday to Wednesday", "replace X with Y", "delete the
  word X", "capitalize X" or "undo that" edits the text already there instead of being typed. Safety rules: the
  command must be the whole utterance (a leading "um" / "okay" or a trailing "please" is ignored), at most 14 words,
  and the named word must exist in the text (the closest whole-word match before the cursor is edited); otherwise the
  words are typed as ordinary dictation. One rule set: `core/src/voice_edit.rs` (Rust, also exposed through the FFI),
  ported to Kotlin (`VoiceEdit.kt`) and Swift (`VoiceEdit.swift`); all three run the same 35 shared test cases in
  `core/testdata/voice_edit_vectors.json`. Each platform has an "Edit by voice" switch, on by default.
  - Commands are read from the recording's own raw words, before clean-up, so a clean-up rule can't create or hide
    one.
  - Android: edits up to 1,000 characters before the cursor through the input connection; when that window is cut
    from a longer field, a match at its very start is refused (it may be the middle of a word). "Undo that" removes
    the keyboard's own last dictated text, from this or an earlier recording, only in the same field (same input
    session) and only if it still sits right before the cursor.
  - iPhone: the keyboard extension edits the text before the cursor, reading the command from the latest recording
    only (not the whole accumulated dictation), once per recording. iOS may hand the keyboard only part of the field,
    so a match at the very start of that text is refused.
  - Desktop: edits only Humming's own last insertion. Limits, because desktop Humming can't see what you do in the
    app afterwards: the focused app must be known both when the text was typed and now, and be the same (checked
    again right before any Backspace); text counts as Humming's only if it went into the app the dictation started
    in; typing or moving the cursor yourself in that same app within the window is not detected; the edit must come within 30 seconds of the insertion; one edit per insertion
    (after it, Humming forgets the text). Backspace counts are whole characters (one press for an emoji such as a
    family emoji). If typing fails, the memory of the last insertion is dropped.
- **Multilingual model**: NVIDIA Parakeet TDT 0.6B v3 (int8, sherpa-onnx), 25 European languages, on Android and
  desktop, offered on devices with at least 6 GB of memory, with a SHA-256 check on download. Transcription only for
  non-English speech: the English clean-up rules (fillers, self-corrections, spoken commands, lists) are switched off
  for its output (and whenever it is the model actually loaded), which only gets spacing and your own dictionary, so a
  German "Er" is not removed as a filler and a Polish "i" is not capitalised. Licence attribution in `keyboard/LICENSES.md`.
- **Balanced model (desktop)**: Moonshine base (int8). Uses less memory than Fast (379 MB vs 478 MB peak), at slightly
  lower accuracy (3.11 % vs 2.72 % word error rate) and slightly slower (real-time factor 0.0376 vs 0.0299); for
  laptops short on memory. Fast stays the default everywhere.
- **Benchmarks**: every model measured in one run with the apps' own engine (sherpa-onnx 1.13.8) on LibriSpeech
  test-clean (first 200 clips): word error rate Best 1.77 %, Multilingual 2.24 %, Fast 2.72 %, Balanced 3.11 %,
  Lite 4.51 %, with real-time factor, median latency and peak memory, in `docs/BENCHMARKS.md` (raw output in
  `docs/bench/local-20261028-*`). `keyboard/ci/wer_bench.py` knows the two new models. Streaming models were looked at
  and not added yet; the reasons are in `docs/BENCHMARKS.md`.
- **Comparison**: `COMPETITORS.md` adds the open-source desktop apps Handy and Amical, and marks voice editing as
  built and tested, citing the test files.
- **Tests and checks for this release**: `docs/TESTING_v1.8.md` lists every command and its result.

## [1.7.1] - 2026-10-22

Checked on a real Android emulator, measured, and gated. No new features; nothing users do changes except one fix in
language switching.

- **Status**: on branch `upgrade/v1.7.1`, every workflow green in CI. It becomes the 1.7.1 release when `v1.7.1` is
  tagged after review; `release.yml` then builds the signed APK and attaches it to the GitHub Release.
- **Version**: one version everywhere: Android 1.7.1 (versionCode 1701), desktop and core 1.7.1, iOS 1.7.1 (build 1701).
- **Fix: language key after removing a language (Android)**: if the active language had just been removed from the
  list, the language key switched to the built-in default, which might not be in the list at all. It now goes to the
  first language in the list. The next/previous rule is a pure, unit-tested `SubtypeCycle` (`SubtypeCycleTest`).
- **Security (CodeQL findings)**: unpacking a voice-model archive now also refuses any entry whose normalised path
  would leave the model directory (zip slip; the name check before it already rejected `..`), with
  `ModelPolicyTest` cases for `../`, `a/../../` and a same-prefix sibling folder. The developer tools' logcat dump runs
  `/system/bin/logcat` by absolute path. Backup rules are unchanged (keyboard settings and themes only) and now tested
  to never name models, voice settings, clipboard or history. Certificate pinning was not added, and the reasons are
  in `docs/ci/STATIC_ANALYSIS.md`. No CodeQL alerts are open on the branch.
- **Emulator smoke test** (`android-emulator.yml`, `ImeSmokeTest`): on an Android 14 emulator, Humming is switched on
  as the keyboard, Android's keyboard settings and Humming's settings are opened, the first-run setup is finished and
  "hello" is typed by tapping Humming's own keys; screenshots of every step are saved as artifacts.
- **Measured on the emulator** (run 39713465586, image `system-images;android-34;google_apis;x86_64`, 22 October
  2026): cold start to first frame 605 ms (median of 10, release build settings), Fast voice model first load
  1,017 ms and reload 867 ms (`ModelLoadBenchTest`, through the app's own download, SHA-256 check and engine). Raw
  output in `docs/bench/emulator-run39713465586/`. Phone timings are not measured.
- **More unit tests** (34 new, all passing in CI): model download, resume, verification and unpacking against a local
  HTTP server (`ModelStoreTest`), every voice setting and the history-retention migration on real SharedPreferences
  (`PrefsTest`, Robolectric 4.16.1), language switching (`SubtypeCycleTest`), each clean-up stage and the audio
  helpers (`TextPostProcessingTest`). Line coverage of `com.humming.keyboard` 42.2 % → 48.2 % (JaCoCo, now reported by
  `keyboard.yml`; `docs/ci/COVERAGE.md`).
- **Quality gates in CI**: ktlint 1.7.1 and detekt 1.23.8 (`quality.yml`) and Android lint (`keyboard.yml`), each with
  a committed baseline holding only the findings that existed before 1.7.1 (a missing baseline fails); gitleaks over
  the whole history; CodeQL for Java/Kotlin with the `security-extended` suite (`codeql.yml`,
  `.github/codeql/codeql-config.yml`); Dependabot for Gradle and GitHub Actions. How each baseline
  was made: `docs/ci/STATIC_ANALYSIS.md`.
- **CI on upgrade branches**: `keyboard.yml`, `android-release.yml` and the new workflows also run on `upgrade/**`
  pushes, so a branch is checked before review.
- **Docs and website**: README with the emulator screenshots, numbers, quality badges and a code-backed architecture
  diagram (`docs/android-architecture.html`); the website's "Measured" section shows the same screenshots and numbers,
  and no longer calls 1.7 a release candidate.

## 1.7.0: Bangla phonetic typing, dictation lists and replacements, a premium look
- **Status**: final release, tagged `v1.7.0` and published as the latest GitHub release; its update files are mirrored to
  the website's update feeds. Everything below is unit-tested in CI; it was not built on the development machine.
- **Version**: one version everywhere: Android 1.7.0 (versionCode 1700), desktop and core 1.7.0, iOS 1.7.0 (build 1700).
- **Bangla phonetic typing (Android)**: add Bengali with a QWERTY layout and type romanised Bangla the Avro / Ridmik way
  (`ami bangla likhi` → আমি বাংলা লিখি). The Bangla word is the auto-commit suggestion (space or punctuation types it)
  and the Latin word stays one tap away. Rule-based, written for Humming: reph, ra-, ya- and ba-phala, ং / ঙ, জ্ঞ, ক্ষ,
  Avro capitals, Bangla digits (`BanglaPhonetic`, `BanglaPhoneticTest`).
- **Dictation fits the sentence (Android)**: dictating into the middle of a line lowercases a common first word, adds
  no space after an opening bracket, quote, `@` or `#`, and drops the final period when the text after the cursor
  carries on; names, "I", acronyms and custom words keep their capitals (`DictationJoin`, `DictationJoinTest`).
- **Dictation lists (Android, desktop, iOS)**: say "bullet point" (or "next bullet") to start a list item:
  "groceries bullet point eggs bullet point milk" → "Groceries:" with "- Eggs" and "- Milk" on their own lines. A
  spoken "first, ... second, ..." or "number one, ... number two, ..." list becomes bullets too (desktop had this;
  Android and iOS now match). "the second bullet point" in a sentence stays prose (`ListFormat.kt`, `ListFormat.swift`,
  `text_cleanup::bullet_list`; `ListFormatTest`, `ListFormatTests`).
- **Replacements in custom words (Android, iOS)**: a custom-words line written `spoken -> written` (or `→`) replaces
  what the recogniser heard ("cube cuddle -> kubectl", "my sig -> Best, Sam"), whole words, any case; Android's
  ` @app` tags work on these lines too. Desktop already had spoken → written entries.
- **Remove filler words switch (Android, iOS)**: um, uh, er, hmm and ", you know," are still removed by default; the
  new switch keeps them. Desktop already had it.
- **"Scratch that" / "delete that" as its own sentence (desktop, iOS)**: removes the sentence before it, as on
  Android ("Book Friday. Scratch that. Book Saturday." → "Book Saturday.").
- **More spoken punctuation (Android, desktop, iOS)**: "colon", "semicolon", "open/close quote", "open/close bracket",
  "ellipsis" / "dot dot dot", and "delete last word" / "scratch the last word". Commas a punctuating engine puts around
  these commands are absorbed, and a line break before an opening quote or bracket is kept. Same rules and test
  sentences in `TextCleanup.kt`, `text_cleanup.rs` and `TextCleanup.swift`.
- **Accessibility**: the voice panel's Clean / Verbatim chip has a 48 dp touch target and is announced as a switch with
  its state; the orb and cancel are announced as buttons; light-theme pill text and accent text now meet WCAG AA
  (4.5:1) on Android, desktop (`--accent-strong`, `--accent-ink`, per-theme pill colours, focus ring, reduced motion)
  and iOS (`Brand.accentStrong`, `Brand.accentText`). Tokens documented in `docs/BRAND.md`.
- **Security**: the exported "copy image to clipboard" share target only opens other apps' `content://` URIs, never
  `file://` or Humming's own providers (`SharedUriPolicy`, `SharedUriPolicyTest`).
- **Performance**: the recording dot blinks in the draw phase instead of recomposing the voice panel every frame.
- **Website**: rebuilt GitHub Pages home page with real captures, an honest comparison table, per-platform downloads,
  APK verification, FAQ, social image, favicons, sitemap, robots.txt and a 404 page; no third-party requests.
  `pages.yml` checks every link before deploying (`scripts/check_site.py`).
- **Docs**: `COMPETITORS.md` (teardown of Gboard, SwiftKey, Fleksy, Typewise, Ridmik, Avro, Bijoy, OpenBangla, and
  of the dictation apps Wispr Flow, Typeless, Superwhisper, Aqua Voice, Willow, MacWhisper and Apple / Google dictation,
  with sources and ranked gap lists), README rewrite, user guide for the new features, design tokens, design audit,
  Android review, codebase map.
- **Release plumbing**: `assemble_release.py` accepts `-rcN` tags, names files with the full version, reports every
  platform and fails naming each missing file (with an explicit `RELEASE_ALLOW_MISSING` opt-out), and writes
  `release.env`; dry-run tests in `scripts/test_assemble_release.py`. `release.yml` publishes one release with every
  platform, marks `-rc` tags as pre-releases and only mirrors final releases. `desktop.yml` builds unsigned installers
  instead of failing when the updater key is unavailable (fork pull requests), and still requires it for tags.

## 1.6.3 (release candidate): voice never types placeholder text, accurate README, reproducible WER bench
- **Status**: release candidate on `main`; it becomes the 1.6.3 release when its GitHub Release is published.
- **Version**: Android 1.6.3 (versionCode 1603). Desktop stays 1.6.0, iOS unchanged.
- **Open source**: the repository is licensed Apache-2.0 and is made public with this release (root LICENSE and NOTICE; desktop and core manifests now say Apache-2.0); docs and site updated to match; the privacy page lists GitHub contact routes instead of an email address.
- **Desktop models shown honestly**: Lite (Moonshine tiny, MIT, fetched first on a first run) is documented, and the
  model list says "word error rate not measured" for Lite instead of 0 % (`models.rs` `wer_pct: None`). A settings
  file from desktop 1.6.0 or earlier holding a 300 s cap is read as "no limit" (deliberate; see desktop/README.md).
- **Voice never types placeholder text**: a phone whose CPU the on-device engine is not built for used to fall back
  silently to the internal test mode, which typed "[mock] Humming heard ... of audio" into the field. The mic now
  always uses the on-device engine and shows "Voice isn't available on this device" instead; test mode only runs when
  set on purpose in a debuggable build (`Prefs.resolveMode`, `ModePolicyTest`).
- **README made accurate**: every network use listed,
  including the update check that is on by default; FUTO Keyboard, Handy and Superwhisper added as offline
  alternatives; unverified "no keyboard" claims about Wispr Flow and Typeless removed; the CI WER run's output is
  committed under `docs/bench/`, plus a re-run with every reference and hypothesis.
- **Docs, accurate to the code**: privacy policy dated 14 October 2026 (Online voice mode also runs in incognito;
  Android backup in the short version; AI clean-up in the internet permission; desktop update checks 45 seconds after
  launch and every 4 hours, which Settings cannot switch off; GitHub private vulnerability reporting as the private
  route for privacy requests). Desktop dictation is documented as having no length limit by default (an optional cap
  in Settings), as in the code, instead of "up to 15 minutes". CI claims say what is configured, what ran before
  5 October 2026 and what runs now. `keyboard/LICENSES.md` says it covers the Android keyboard only and that the
  English neural model's trained weights ship.
- **Benchmark tooling**: `keyboard/ci/fetch_librispeech_sample.py` streams a fixed LibriSpeech sample (about 30 MB
  instead of 350 MB); `wer_bench.py` skips empty sets and can write per-utterance results (`WER_PER_UTT`).

## 1.6.2: clean live dictation, a "Live text while speaking" switch, no FlorisBoard store left in Settings
- **Dictation, fixed**: while you talk, your words now appear in the text field as an underlined draft (composing
  text, the way Gboard shows voice typing) that is corrected in place as Humming hears more, and the final text is
  typed once when you stop. Before 1.6.2, words were committed to the field as you spoke; when the final clean-up
  changed words that were already typed and the app could not confirm them in the field, the corrected words were
  added after the old ones, so some words showed up twice. Now nothing is committed until you stop, so that cannot
  happen. Cancel leaves the field exactly as it was.
- **New switch: Settings > Voice > Live text while speaking** (on by default, replaces "Type as you talk"). Off:
  nothing appears while you talk, and the whole text is typed once when you stop.
- **Settings > Addons & Extensions**: no more link to the FlorisBoard Addons Store or its update search (Humming's
  themes, layouts and language packs are built in and update with the app; you can still import an extension file).
  Built-in extensions show "Built-in" instead of their internal `org.florisboard.*` ID, and theme and language-pack
  details are readable ("Authors", "Night theme", "Language") instead of developer fields. Internal IDs are unchanged,
  so settings and themes carry over.
- **About, setup, crash screen**: the Changelog, Website (was "Repository"), Privacy policy and crash-report links now
  go to Humming's own public site (humming-keyboard.pages.dev, with a changelog page) and privacy policy instead of
  FlorisBoard's. The one credit line stays in About:
  "Android keyboard built on FlorisBoard (Apache 2.0)". The extra credit in Settings > Voice was removed, as were two
  links to FlorisBoard's GitHub (a feedback thread and an internal key-code table in the theme editor).
- **Voice and sticker settings shortcuts, fixed**: tapping the dictation panel when the speech model is not downloaded
  yet, or "+" in the sticker panel, opened an "Import extension" screen instead of Settings > Voice or Settings >
  Stickers & GIFs. They now open the right settings page. (This was in 1.6.0 and 1.6.1 too; found by the 1.6.2 audit.)
- Android version 1.6.2 (versionCode 1602). Desktop and iOS are unchanged.

## 1.6.1: Humming everywhere in the app, new icon, pink everywhere
- **Android**: every place the app showed the name "FlorisBoard" or "Floris" now says Humming: the setup and home
  screen warnings, the crash dialog, crash notifications and the crash report header, the About screen icon
  description and licence line, the theme source label, and the notification-permission explanation, in every
  translation. The built-in themes are now called Humming Day, Humming Night, Humming Pure Night (each also Borderless
  and Material You). The app name, launcher and keyboard (IME) name were already Humming.
- **New Android app icon**: the Humming icon (white sound-wave bars on the pink gradient) replaces the FlorisBoard
  icon on the launcher, the round and themed (monochrome) icons, the splash screen, Settings and About, for the
  stable, beta and debug builds.
- **Pink everywhere**: Android now uses the Humming pink (`#E5486B`) like desktop, iOS, the site and the Play
  graphics: the default accent of Settings and the keyboard (it no longer falls back to FlorisBoard green or the
  wallpaper colour; you can still pick another in Settings), the Humming Light/Dark/AMOLED keyboard themes, the mic
  button and dictation panel, the crash screen and the notification tint. `docs/BRAND.md` lists the colours and
  icon files.
- **Credit**: the About screen and the README now say "Android keyboard built on FlorisBoard (Apache 2.0)".
  FlorisBoard's LICENSE, notices and copyright headers are unchanged. Internal package names, class names and IDs
  (`dev.patrickgold.florisboard`, `org.florisboard.*` extension and theme IDs) are unchanged, so settings, themes and
  dictionaries carry over and 1.6.0 updates in place.
- Android version 1.6.1 (versionCode 1601). Desktop and iOS are unchanged and stay at 1.6.0.

## 1.6.0: Humming updates itself
- **Desktop (Windows, macOS, Linux AppImage)**: built-in, signed self-update (not the Linux .deb, which only shows that a new version is out; macOS updates itself from its first 1.6 build on). Humming checks for a new version 45
  seconds after it starts, every 4 hours and on **Settings > Updates > Check for updates**. With **Automatically
  install updates** on (the default) it downloads the update, installs it and restarts, and it waits if you are in the
  middle of a dictation or a model download. Off: it shows "Update available" and an **Install now** button. Updates
  are verified against the minisign (Ed25519) public key built into the app before they are installed. A Linux .deb
  install cannot replace itself, so there Humming only says that a new version is out.
- **Android (sideloaded APK)**: **Settings > Updates**, with "Check for updates automatically" and "Download and
  install updates automatically" (both on by default) and a **Check for updates** button. Humming checks at most every
  6 hours, downloads a newer APK on Wi-Fi, checks its SHA-256 against `SHA256SUMS.txt` and its signing certificate
  (the release key, `8C:8B:...:1F:C6`), then hands it to Android's PackageInstaller. Android asks you to confirm the
  update with one tap: an app installed outside the Play Store cannot install itself silently. On Android 12+, once
  Humming has installed an update itself, Android may install later ones without asking; that is Android's call. The
  Google Play bundle has no updater and no REQUEST_INSTALL_PACKAGES permission (Play updates it).
- **iOS**: no automatic updates. An unsigned, sideloaded .ipa cannot update itself; sideload the new one.
- **Release pipeline**: pushing a `v*` tag runs `release.yml`, which builds every platform, verifies every updater
  signature, writes `latest.json`, `android.json` and `SHA256SUMS.txt`, creates the GitHub Release, and mirrors the
  update files to a public site (`/updates/`), so the apps need no GitHub login. The website deploy then checks
  the live feed's signatures (`scripts/verify_updater.py`). The website gets a Download section.
- **Built without GitHub Actions**: Actions can't run on this private repository right now, so 1.6.0 was built on
  Linux build machines outside GitHub: the Android APK and Play AAB (signed with the release key, certificate
  `8C:8B:...:1F:C6`), the Linux AppImage and .deb, and the Windows NSIS setup .exe (cross-compiled from Linux with
  cargo-xwin). Every updater signature was checked against the app's public key before upload. Not in 1.6.0: the
  macOS .dmg and the iOS .ipa (Apple's tools need a Mac) and the Windows .msi (WiX needs Windows); their 1.5.0 files
  stay the current ones. `release.yml` still builds everything when Actions are available.
- **Update mirror on Cloudflare Pages**: the update feeds (`latest.json`, `android.json`, `SHA256SUMS.txt`, the `.sig`
  files) and every installer are served from https://humming-keyboard.pages.dev/updates/ (free, no GitHub login).
  Installers are bigger than a Pages file may be, so the site redirects each one to a short-lived download link for
  the release file; the app still checks every signature or SHA-256 itself. Moving from 1.5.0 to 1.6.0 is one manual
  install (1.5.0 has no updater); from 1.6.0 on, updates arrive by themselves.
- Versions: 1.6.0 (Android versionCode 1600; desktop 1.6.0; iOS build 1600 in the source).

## 1.4.0: iOS, accuracy mode, one version everywhere
- **iOS (new, `ios/`)**: a SwiftUI app plus the Humming keyboard extension, for iPhone and iPad (iOS 16+). Dictation
  runs on Apple's on-device recogniser with on-device recognition required (no server fallback), with the same
  clean-up rules as Android and desktop (a Swift port, tested on Linux and on the iOS simulator). No length limit:
  recognition restarts phrase by phrase. Released as an unsigned `.ipa` for sideloading (docs/IOS_SIDELOAD.md);
  CI (`ios.yml`) runs the tests, takes simulator screenshots and builds the `.ipa`.
- **Accuracy mode** (Android, desktop, iOS; off by default): stricter on-device clean-up on top of Clean mode. It
  also removes hedge fillers ("like", "basically", "actually", "you know", "I mean") when they are set off by commas,
  extra hesitation sounds (ah, mm) and a spoken "period" at the end, and never touches a "like" that carries meaning.
  Same rules and the same tests on all three platforms.
- **One version**: Android 1.4.0 (versionCode 1400), desktop 1.4.0 and iOS 1.4.0 (build 1400).
- **README and website**: banner, screenshots of every platform from CI (desktop ones now generated by `screens.yml`,
  replacing six links that pointed at missing images), walkthrough GIFs, an at-a-glance feature table, a measured
  WER/latency table next to what Wispr Flow, Typeless and Gboard Rambler publish, and a home page on GitHub Pages.

## M8: Humming for Windows and macOS, signed Android release (desktop 0.1.0; merged after 1.2.0, included in 1.3.0)
Desktop (new, `desktop/`)
- Humming for Windows and macOS (Tauri v2): push-to-talk dictation into any app, on-device Parakeet speech
  recognition (sherpa-onnx, the same engine as Android) and the shared text clean-up from `core/`.
- The installers are unsigned for now: a universal macOS `.dmg` and Windows `.msi` and setup `.exe`. README.md
  explains the one-time "how to open it" step on each system. CI builds both on every push (`desktop.yml`).

Android
- Release signing: when the upload key is supplied through repository secrets, `android-release.yml` builds a signed
  release APK and AAB and checks the certificate SHA-256 against the published fingerprint (docs/RELEASE_SIGNING.md).
  Without the key, builds stay signed with the development key exactly as before.
- Word lists: one personal name removed from the German, English, French and Italian frequency lists.

Docs and web
- docs/RELEASE_SIGNING.md, docs/FIREBASE_SETUP.md (prep only, no keys), and `landing/`, an app-link page with
  `.well-known/assetlinks.json` for the upload certificate.

## 1.2.0: Humming Keyboard M7
Prediction
- An on-device neural next-word model for English: a small word-level LSTM (16,000 words, 128-dim embeddings, 256 hidden units, int8 weights, a 2.7 MB file) that reads the whole
  sentence so far. Humming's own Kotlin code runs it (no native library, no network). It is blended with the word
  tables and with what you type. Held-out next-word top-3 accuracy (sentences no model saw): 30.2 % in 1.1,
  36.5 % now. "Smart prediction strength" sets the blend (0 turns the model off).
- Next-word prediction in German, Spanish, French, Italian and Portuguese, from Tatoeba (CC BY 2.0 FR) and
  Common Voice (CC0) sentences: held-out top-3 German 22.1 %, Spanish 26.4 %, French 25.9 %, Italian 24.8 %, Portuguese 25.3 % (1.1 had no next-word data for them: 1-5 %).
- The benchmark runs as a unit test on every build (PredictionBenchmarkTest), and a second test checks the Kotlin
  model gives the trainer's probabilities.
- Settings: smart prediction strength, weight of your own typing, suggestions shown (3 to 5), best suggestion in the
  middle or first.

Stickers & GIFs (off until you turn it on)
- A sticker panel with 32 built-in stickers (from Noto Emoji images, Apache-2.0), your own imported images, and a
  search box with its own letter keys.
- Optional online GIF search through Openverse: openly licensed GIFs, no account or key. It says exactly what it
  sends (only the words in its search box), shows each GIF's licence and creator, and stays off in incognito unless
  you allow it. Settings > Stickers & GIFs; also listed on the Privacy screen.

Everything customisable
- New settings: key repeat speed and double-tap speed (both were fixed system values), voice button size, toolbar
  animation, stickers per row. All are found by Settings search and saved by Backup.
- CustomisationAuditTest fails the unit-test run if any user preference has no control in Settings.

Build and data
- `keyboard/lm/` builds the tables, the benchmark sentences and the neural model from the corpora (the lm-build
  workflow); only counts and trained weights ship, never sentences.
- Speed: a next-word prediction with the neural model takes 19.5 ms in the JVM benchmark; the model adds 2.7 MB to the APK.
- The upstream theme-engine tests (lib:snygg) compile and pass again: they imported two colour schemes the upstream
  tree lacks, now test fixtures, so a plain `./gradlew testDebugUnitTest` runs every module's tests (216).

Tests: PredictionBenchmarkTest, CustomisationAuditTest, StickersTest.

## 1.1.0: Humming Keyboard M6
Prediction (rewritten)
- A real word-prediction engine replaces the upstream stub and the M4/M5 test list (`com.humming.keyboard.predict`):
  - English: 156k words with blended frequencies (AOSP LatinIME word list, Apache-2.0, plus Tatoeba counts);
    next-word statistics from Tatoeba English sentences (CC BY 2.0 FR), boosted for everyday chat phrases.
  - German, Spanish, French, Italian and Portuguese: 60k-word AOSP dictionaries. A language without a dictionary
    gets no suggestions instead of English ones.
  - One scorer for completions, keyboard-aware typo correction and context; autocorrect with Off / Mild / Normal /
    Aggressive strength and a runner-up margin; apostrophe fixes (dont -> don't).
  - Learns the words and word pairs you type, per language, on the phone only (never in incognito); long-press a
    suggestion to forget it; "Clear learned words" in Privacy.
- A Gboard-style three-slot strip: the best guess in the middle, what you typed in quotes, no duplicates.
  "Sounds gre" used to show gre | grew | great with grew as the autocorrect; it now shows "gre" | great | grew.
- Emoji in the strip ("pizza" offers 🍕), emoji search with ":heart", text shortcuts ("omw" -> your phrase).
- Glide typing uses the real dictionary; its settings are back in Gestures.

Everything on together
- Number row on by default, one-handed mode, a floating keyboard you drag by its handle, split in landscape,
  AMOLED black theme, a background photo with dimming, sound and vibration, long-press symbols, clipboard grid,
  edit shortcuts, trackpad, incognito, voice, and multiple languages: all work at the same time, not as modes.
- The emoji panel opens on smileys when nothing has been used yet.

Settings
- Settings search (every setting by name or keyword) that opens ready to type.
- A Prediction group (autocorrect strength, next word, learning, emoji), a Privacy screen, Text shortcuts,
  Background image, Floating keyboard.
- Backup and restore to a file now carry the voice settings, learned words (all languages) and the background photo.

Accessibility and audit (see AUDIT.md)
- TalkBack reads every key ("Shift", "Delete", "Space", letters) and a double-tap types it.
- Every text/background pair in the Humming themes meets WCAG AA 4.5:1 (checked by ThemeContrastTest).
- Settings writes no longer block the UI thread; the floating keyboard saves its position once per drag.
- The phone release APK is arm64-only (13 MB smaller); debug builds keep x86_64 for the emulator.
- The voice model (about 200 MB of native memory once loaded) is unloaded when Android reports low memory and no
  dictation is using it; the next dictation reloads it in about a second.
- Typo search scans only the first-letter buckets a typo can reach (same results, about 6x less work).
- The app is called Humming everywhere (the settings home and toasts said FlorisBoard); adding a first language keeps
  English; incognito shows a clear icon in the toolbar.

Tests: PredictorTest, MultilingualTest, SettingsTest, HummingFloatTest, HummingA11yTest, ThemeContrastTest,
VoiceMemoryTest.

## 1.0.0: Humming Keyboard M5
Voice
- The whisper.cpp engine is replaced with NVIDIA Parakeet on sherpa-onnx 1.13.8, chosen by a 73-clip bake-off.
  - Fast (default): Parakeet TDT-CTC 110M int8, 3.7% WER.
  - Best: Parakeet TDT 0.6B v2 int8, 2.6% WER.
  - For comparison: FUTO small.en ACFT 5.4%, whisper base.en 6.1%.
- Silero VAD cuts phrases for the live preview. Text is committed once, on Done.
- Model manager (Settings > Voice):
  - choose Fast or Best, with each model's size on disk;
  - delete a model;
  - "Download on Wi-Fi only";
  - downloads pinned to SHA-256;
  - an Offline badge on the voice panel.
- Bluetooth headset microphone support.
- Long-press the mic to switch to Gboard voice typing. The option only shows when Gboard is enabled, and it uses
  Gboard's voice subtype when Gboard declares one (`GboardHandoff`, `GboardHandoffTest`).
- NetworkAuditTest: only `ModelDownload.kt` may use a network API, and the voice path has none.

Typing
- Clipboard history is on by default, shown as a 2-column grid with timestamps, and keeps 100 items for up to a week.
- Edit shortcuts on long-press: a select all, c copy, x cut, v paste, z undo, y redo. An edit toolbar sits in the
  suggestion bar.
- The space-bar trackpad also moves the cursor up and down.
- Split keyboard in landscape and on tablets.
- Incognito mode also pauses voice history and clipboard history.

CI
- Offline proof on an emulator: airplane mode on, Wi-Fi off, no default network, ping failing. Cold start, a real
  dictation committed, and the screen recorded.
- Gboard hand-off run on a Google Play emulator image.
- Release APK job (R8, development-key signed).
- 70 unit tests.

## M3.1 (unreleased)
- Dictation no longer inserts text while you talk. Root cause: each live partial was written into the app's field as
  composing text, which WhatsApp/Chrome/Messages draw like typed text and commit on any selection or focus change.
  Live text now shows only in the keyboard's own grey preview line; the field gets one commit when you tap Done
  (`DictationOutput`, `DictationOutputTest`: a 90 s session makes zero commits before stop). The mic cap (now 15 min)
  only stops the microphone; closing the keyboard mid-dictation saves the text to History instead of inserting it.
- Material 3 look: Material You dynamic colour (Android 12+), light/dark, rounded keys with ripple press states,
  tonal function keys, accent enter key, a listening panel (pulsing dot, timer, live waveform, Done button) in place
  of the suggestion strip while dictating. Robolectric snapshot test (`KeyboardSnapshotTest`, run with
  HUMMING_SNAPSHOT_DIR) renders the keyboard to PNGs.
- Clean mode (Rambler-style, on by default; Settings switch for word-for-word): retracted sentences ("scratch that",
  "never mind"), "actually, no" restarts, amount restarts ("ten minutes, uh, fifteen minutes"), fillers between
  commas, stutters with apostrophes, "$500, no, $600", spoken lists ("first, ... second, ...") become bullets.
  CLEAN_SET.md: 18/20 exact (was 5/20), 40 character edits (was 293).
- FEATURES.md: parity matrix vs FUTO Keyboard, Gboard, Gboard Rambler, SwiftKey.

## M3 (unreleased)
Latency first, then typing basics and the head-to-head kit. All numbers below are x86_64 host-box numbers from
`core/ci/stream_bench.py` and `core/ci/bench.py` (M3_BENCH.md), not phone numbers.

- Stop->text on 10-15 s dictations, keyboard pipeline simulated on the host with the real engine and models:
  base.en-q8_0 (the arm64 phone model) median 0.73 s, p90 2.6 s; M2 decode path (base.en) median 3.7 s, p90 4.8 s.
- Cleanup: "three, no, four pm" that base.en writes as "3.0.4 pm" is now read as a self-correction ("4pm").
  Host 20-clip set with base.en-q8_0 goes from 6/95 to 3/95 (3.2%); 5-min clip unchanged at 0.1447.
- Typing: next-word strip starts from a bundled seed list (`assets/next_words_seed.tsv`, hand-written, a few hundred
  common pairs); learned pairs rank above it. Autocorrect cost model: a dropped vowel, swapped vowels and a letter
  moved two places cost less. The 20 fixed misspellings and 10 next-word prefixes of the head-to-head are unit tests
  (20/20, 10/10 on the logic).
- Native library variant choice (`CoreLoader.pickVariant`) is pure and unit-tested; the choice is logged as
  `HUMMING_CORE_LIB` before the first engine call.
- `core/ci/stream_bench.py` (new) and `bench.py --resume`.

## 1.0.1 - 2026-09-28
Patch release: release hygiene only, no functional changes to the keyboard.

- versionName 1.0.1, versionCode 101.
- The MANIFEST generator (`android/ci/manifest.py`) reads versionName, versionCode, minSdk and targetSdk from
  `android/app/build.gradle.kts` instead of having 1.0.0/100 hardcoded.
- README install line points at `humming-v1.0.1.apk` from the v1.0.1 GitHub Release.
- The release APK is signed by CI with the same release key as 1.0.0, so it installs over 1.0.0.
- The release APK is now byte-reproducible (two clean builds give the same sha256): the Android Gradle plugin's
  encrypted dependency-info block is no longer embedded; it was the only difference between two builds.
- The emulator proof (CI job `emulator-proof`, items 1-6) is re-run by CI on this tag; `evidence/` still holds the
  v1.0.0 run 36350013869.
