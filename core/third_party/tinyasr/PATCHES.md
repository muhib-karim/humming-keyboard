# Local patches to TinyASR

Upstream: https://github.com/dkaraush/tinyasr

Vendored at commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` (Apache-2.0, after the 29 December 2026 licence change).
Only `src/`, `include/`, `Cargo.toml` and `LICENSE` are kept here; the multi-gigabyte model repository is not.

## 1. Bound the open region when the VAD hears speech but no words come out (upstream issue #127)

`src/session.rs::commit`: `CAP` is checked only when the re-decoded open region holds more than one word. A sound the
VAD takes for speech but the recognizer writes no words on (humming, a stuck microphone) never freezes, so memory and
re-decode time grow without bound (0.9 GB at 30 s, 5.6 GB at 120 s in the report). We cut at the longest pause when
there is one; otherwise we keep the streamed words heard so far and drop the audio, restarting the region. Taken from
the patch proposed in https://github.com/dkaraush/tinyasr/issues/127.

Remove this patch if upstream fixes the issue in a later pinned revision.
