# Humming Keyboard, based on FlorisBoard

This directory is a fork of FlorisBoard (https://github.com/florisboard/florisboard), upstream release
v0.5.2 (commit 2e82060251897226c0739b9f52d1d051b02305fb, 2025-11-28), licensed under the Apache License 2.0
(see `LICENSE` in this directory, kept unchanged). Copyright (C) 2020-2025 The FlorisBoard Contributors.

Synced from upstream v0.6.0-alpha02 (2026-01-22): Emoji 17 / CLDR 48 emoji data, the S Pen/Stylus input fix, and the
Czech "o" / Slovak "u" long-press popup fixes. The upstream IME window rework (new `ime/window` layer replaces
`FlorisImeSizing`, the one-handed panel and the theme UI spec) is not merged: Humming's floating keyboard and theme
changes live in that layer.

Changes made by the Humming project (Apache-2.0 section 4(b) notice):
- Removed the `lib:native` module (an upstream placeholder Rust library that the app did not use).
- Added the Humming voice engine and its UI: on-device dictation with NVIDIA Parakeet models (CC-BY-4.0) run by
  sherpa-onnx (Apache-2.0), Silero VAD, a live transcript, Clean mode, a model manager, and a Gboard voice hand-off.
- Typing additions: word suggestions and autocorrect from the AOSP word list, a clipboard grid with timestamps,
  long-press edit shortcuts, a vertical space-bar trackpad, a split layout, and incognito for voice and clipboard.
- New default look (Humming light/dark themes), app name, icon and application id.
- M6: a new word-prediction engine (`com.humming.keyboard.predict`) replacing the upstream stub: dictionaries with
  frequencies for six languages, next-word statistics, keyboard-aware autocorrect and on-device learning; a three-slot
  suggestion strip with the best guess in the middle; emoji and text shortcuts in the strip; an AMOLED theme, a
  background photo, a floating keyboard, Settings search, a Privacy screen, glide typing settings re-enabled,
  TalkBack labels on every key and contrast fixes.
- 1.2 (M7): an on-device neural next-word model (a word-level int8 LSTM run by our own Kotlin code) blended with the
  n-gram tables, next-word tables for German, Spanish, French, Italian and Portuguese, a sticker & GIF panel (off by
  default; built-in stickers from Noto Emoji images, your own imported stickers, optional keyless GIF search through
  Openverse), and new settings (smart prediction strength, weight of your own typing, suggestions shown, best
  suggestion position, voice button size, stickers per row). Held-out prediction benchmarks run as unit tests.
Every modified upstream file keeps its original licence header. Files added by Humming are marked as such.
