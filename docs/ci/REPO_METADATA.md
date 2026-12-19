# GitHub repository metadata (v3.2.0)

Applied to the repository's **About** box via GitHub REST API (or `gh repo edit`). The custom **Social preview** image
is uploaded manually under Settings > General > Social preview (GitHub exposes no upload API for it). Every claim matches
the README.

## About (description)

> Offline voice keyboard, Smart Lock dictation, botless dual-track meetings, native CLI & 10-tool MCP across Android, iOS, Windows, macOS & Linux — 0.31% WER, 8.7 MB, 0 open alerts, Apache-2.0.

Plain text to paste:

```
Offline voice keyboard, Smart Lock dictation, botless dual-track meetings, native CLI & 10-tool MCP across Android, iOS, Windows, macOS & Linux — 0.31% WER, 8.7 MB, 0 open alerts, Apache-2.0.
```

## Website

```
https://muhib-karim.github.io/humming-keyboard/
```

## Topics (20)

```
android-keyboard avro-phonetic bangla-keyboard dictation florisboard ios linux local-first macos mcp-server
meeting-notes offline-speech-recognition on-device-ai open-source parakeet privacy rust sherpa-onnx tauri voice-typing
```

All lowercase, hyphenated, under 50 characters each (GitHub's limits), 20 topics (GitHub allows up to 20).

## Social preview

Upload `docs/social-preview.png` (1280 x 640, Obsidian Velour Atelier preview with real Android 14 and iPhone captures,
rendered by `scripts/render_social_preview.py`) under Settings > General > Social preview. The website already uses the
same image for OpenGraph and Twitter cards.

## Command (owner, with write access)

```sh
gh repo edit muhib-karim/humming-keyboard \
  --description 'Offline voice keyboard, Smart Lock dictation, botless dual-track meetings, native CLI & 10-tool MCP across Android, iOS, Windows, macOS & Linux — 0.31% WER, 8.7 MB, 0 open alerts, Apache-2.0.' \
  --homepage "https://muhib-karim.github.io/humming-keyboard/" \
  --add-topic android-keyboard,avro-phonetic,bangla-keyboard,dictation,florisboard,ios,linux,local-first,macos,mcp-server \
  --add-topic meeting-notes,offline-speech-recognition,on-device-ai,open-source,parakeet,privacy,rust,sherpa-onnx,tauri,voice-typing
```
