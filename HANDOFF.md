# Handoff — Humming Keyboard v3.0.0

Updated: 2026-12-17  
Release target: `v3.0.0` (`versionCode 3000`, branch `feat/humming-v3-production`)

## Current Objective

Ship **Humming v3.0.0** unifying FastAnything (`humming-core-fast`) acceleration across `core` and desktop, consolidated cleanup (`humming_core::text_cleanup`), 3-way Rust/Kotlin/Swift parity (`core/testdata/{dev_vocab,bangla,snippet}_vectors.json`), **Botless Meeting Notepad Pro** (`catchup_digest`, `suggest_title`, speaker filter, `.json` export), Offline Avro Bangla utilities across Desktop & iOS, **Atelier Ink & Alabaster** (`DESIGN.md` v3.0) across all 5 platforms + `play/site/`, Android emulator & Issue #33 reliability hardening, and official `v3.0.0` release + GitHub Pages deployment.

## Completed v3.0.0 Work

1. **Shared Rust Core, FastAnything & Desktop Backend (`core/`, `desktop/src-tauri/`, `rust/humming-core/`)**
   - Consolidated desktop's duplicated `text_cleanup.rs` into `humming_core::text_cleanup` + added single-pass `{date}`/`{time}`/`{clipboard}` snippets and `AppProfile` (`Code`, `Terminal`, `Chat`, `Formal`).
   - Wired `humming-core-fast` (`rust/humming-core`) into `core/src/vocab.rs` (82 compound phrase rules, 153 dev terms, `OnceLock` buckets + Damerau-Levenshtein) and desktop HTTP/MCP (`POST /v1/bangla`, `POST /v1/autocorrect`, 8 MCP tools adding `humming_transliterate_bangla`, `humming_autocorrect`, `humming_catchup_meeting`, plus Tauri IPC commands `transliterate_bangla`, `autocorrect_suggest`, `catchup_meeting`, `suggest_meeting_title`, `export_meeting_json`).
2. **3-Way Cross-Platform Parity & Android/iOS Hardening (`core/testdata/`, `keyboard/`, `ios/HummingCore/`)**
   - Added shared vector suites `core/testdata/{dev_vocab_vectors,bangla_vectors,snippet_vectors}.json` (`24`, `55`, `12` vectors) and synced `DevVocab`, `BanglaPhonetic`, and `TextCleanup` across Rust, Android Kotlin, and iOS Swift `HummingCore`.
   - Fixed the Compose recomposition race in `VoiceEditorIntegrationTest` / `VoiceFixtureEditorActivity`, hardened `emulator_run.sh` WAV fetching/validation, and added `AutoCorrectUndoTest` Issue #33 regression coverage.
3. **Atelier Ink & Alabaster UI, Website & Manifests `3.0.0`**
   - Applied `DESIGN.md` v3.0 + `docs/BRAND.md` across Desktop + Overlay, iOS app/keyboard, Android (5 WCAG-verified themes including `humming_atelier_light` & `humming_obsidian_dark`), `play/site/`, and regenerated PNGs via `scripts/render_social_preview.py`.
   - Bumped versions to `3.0.0` (`3000`) across `keyboard/gradle.properties`, `desktop/src-tauri/{tauri.conf.json,Cargo.toml,Cargo.lock}`, `desktop/package*.json`, `core/{Cargo.toml,Cargo.lock}`, `rust/humming-core/{Cargo.toml,Cargo.lock}`, and `ios/project.yml`.

## Historical v2.0.0 Reference (2026-11-27)

## Completed Work

1. **Desktop v2.0.0 Backend (zero new crates)**
   - **Dual-track botless Meeting Notepad (`audio.rs`, `meetings.rs`, `lib.rs`)**: `loopback_devices()` + `start_loopback()` captures system audio (`[Remote]`, using Windows `cpal` WASAPI `default_output_config()` + `build_input_stream()` or Unix/Mac monitor/BlackHole) simultaneously with the mic (`[You]`), adds speaker tags (`format_seg_tag`) across transcripts, digests, and `ask_meetings`, plus live level metering and `.md` download.
   - **Built-in Local MCP Server & Expanded HTTP API (`mcp.rs`, `local_api.rs`, `lib.rs`)**: `POST /mcp` JSON-RPC 2.0 endpoint on `127.0.0.1` with Bearer auth exposing `humming_list_meetings`, `humming_get_meeting`, `humming_search_meetings`, `humming_list_history`, and `humming_cleanup_text`; plus `GET /v1/meetings`, `GET /v1/history`, and one-click `Copy MCP config` in Settings.
   - **Live Overlay Drafts & Whisper Mode (`stt.rs`, `audio.rs`, `overlay.*`)**: `SherpaEngine` `decode_lock` + non-blocking `try_transcribe` streams 1.4 s rolling draft words into the `360x88` frosted overlay pill (`partial-transcript`); `whisper_mode` applies `apply_whisper_gain` and `-54 dB` VAD threshold.
   - **Local Usage Stats & Window Context (`history.rs`, `focus.rs`, `llm.rs`)**: `History::stats()` powers 4 Home stat tiles (`Words dictated`, `Avg WPM`, `Time saved`, `Median speed`) alongside the active accelerator badge; `focused_window_title()` adds optional window-title context for local Ollama / BYOK Command Mode & AI polish.
2. **Repo Hygiene, Skills & Script Cleanups**
   - Consolidated `AGENTS.md` (single source of truth; `CLAUDE.md` points to it) and created 5 on-demand workflow skills under `.agents/skills/humming-*/SKILL.md`.
   - Fixed unclosed file handles (`ResourceWarning`) across `scripts/{assemble_release,verify_updater,check_site,test_assemble_release}.py`, added `argparse` to site scripts, added `scripts/test_site_scripts.py`, switched `.github/workflows/quality.yml` to `unittest discover`, and reduced `gitleaks` / `emulator_run.sh` log verbosity.
3. **Interactive Homepage, Brand Graphics & Version `2.0.0`**
   - Updated `play/site/{index.html,privacy.html,assets/site.css,assets/site.js}`, `play/PRIVACY_POLICY.md`, `COMPETITORS.md`, `README.md`, `CHANGELOG.md`, `docs/ci/desktop_screens.mjs`, and `scripts/render_social_preview.py` (`docs/{banner,poster,social-preview}.png` + `play/graphics/feature-graphic-1024x500.png`).
   - Bumped versions to `2.0.0` (`2000`) across `keyboard/gradle.properties`, `desktop/src-tauri/{tauri.conf.json,Cargo.toml,Cargo.lock}`, `desktop/package*.json`, `core/{Cargo.toml,Cargo.lock}`, and `ios/project.yml`.

## Relevant File Paths

- Desktop Rust backend: `desktop/src-tauri/src/{audio.rs,focus.rs,history.rs,lib.rs,llm.rs,local_api.rs,mcp.rs,meetings.rs,settings.rs,stt.rs}`
- Desktop frontend & overlay: `desktop/{index.html,overlay.html}`, `desktop/src/{main.ts,style.css,overlay.ts,overlay.css}`
- Agent guide & skills: `AGENTS.md`, `CLAUDE.md`, `.agents/skills/humming-*/SKILL.md`
- Scripts & CI: `scripts/*.py`, `.github/workflows/quality.yml`, `keyboard/ci/emulator_run.sh`
- Website & brand assets: `play/site/`, `play/PRIVACY_POLICY.md`, `docs/{banner,poster,social-preview}.png`, `docs/screenshots/`, `play/graphics/feature-graphic-1024x500.png`
