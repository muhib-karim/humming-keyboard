# Competitive validation

Humming's goal is fast, reliable dictation that works offline after setup. This is
a test protocol, not a result or a claim that Humming is the fastest or most
accurate app. Compare the exact candidate with the latest public Humming
release first, then compare products that support the same task.

## Comparison lanes

| Lane | Comparator | Conditions |
| --- | --- | --- |
| Android offline keyboard | [WhisperType Keyboard](https://f-droid.org/en/packages/me.trion.whispertype/) | Same physical ARM64 phone and text field, each app's recommended local model, airplane mode after setup. |
| Desktop offline dictation | [Handy](https://github.com/cjpais/Handy) on Windows, macOS and Linux; [Amical local](https://amical.ai/docs/quick-start) on Windows and macOS | Each OS gets its own comparison. Use the shipped default local model, then a matched model where available to isolate app overhead. Record X11 vs Wayland on Linux. |
| Connected dictation | [Wispr Flow](https://docs.wisprflow.ai/articles/2772472373-what-is-flow), [Typeless](https://www.typeless.com/blog/typeless-vs-wispr-flow), [Fireflies Talk](https://guide.fireflies.ai/articles/2746276962-fireflies-talk-talk-instead-of-type-in-any-app) and [Amical mobile](https://amical.ai/blog/best-open-source-dictation-apps) | Same supported device, network and target app. Measure online separately. Wispr Flow and Typeless require connectivity; Amical mobile uses cloud speech. Verify Fireflies Talk's offline behavior rather than assuming it. |
| iOS offline dictation | Built-in Dictation if the chosen system language works offline on that device | Record device, locale and verified on-device availability. Time through text in the target field, including any app-to-keyboard or copy/paste handoff. |
| Meeting capture | [Fireflies Notetaker](https://fireflies.ai/notetaker) and [Granola](https://www.granola.ai/ai-note-taker) | Separate from live dictation. Compare capture/setup, first usable notes, speaker attribution, omissions and grounded action items on the same staged meeting. |

Competitor references checked 2026-12-17; verify the exact versions and modes
before running. Use public speech fixtures and local synthetic examples only.
Do not buy plans, create accounts or upload audio to a service for this pass.
Leave a lane unmeasured if it depends on those steps.

## First physical Android pass

Use the signed APK built from the exact candidate SHA. Record device, Android
version, APK checksum and CI run. On a fresh install, enable/select Humming and
download the default model. In a blank local note:

1. Deny the mic permission once. Verify a recovery path, then grant it and
   retry. The denial must not leave the keyboard stuck in recording.
2. With Wi-Fi and cellular disconnected, dictate “the blue train leaves on
   Tuesday”. Stop and confirm it lands exactly once.
3. Dictate “um, meet at three, no, four p.m.” with Clean mode. Verify the final
   time is 4 p.m. Say “do not send this to Alex” and verify the negation and
   recipient are preserved.
4. Change fields or apps mid-recording. Verify no late text lands in a different
   field, then start a clean recording. Cancel and also test an empty recording.

Record pass/fail and the exact symptom, not personal text. See
[device checks](DEVICE_CHECKS.md) for broader native release coverage.

## Reproduce the measurements

1. **Engine accuracy:** Start with the existing [speech bench](BENCHMARKS.md)
   and [WER harness](../keyboard/ci/wer_bench.py). Freeze a manifest of
   [LibriSpeech](https://openslr.org/12) test-clean/test-other IDs across speakers
   and hash each fixture. Add seeded noise and quiet versions plus licensed or
   local synthetic dictation containing names, negation, numbers, dates,
   self-corrections and formatting. Score raw transcription and intended cleaned
   output against separate references. Report WER by condition and language;
   do not use the existing English-only normalizer for non-English text or
   rely on punctuation-stripped WER to evaluate intent.
2. **App experience:** Replay the same clips through the same microphone path
   into an empty local text field on each platform. Use a fixed clip order with
   rotated product order. Record hardware, model and build hashes, mic, OS,
   language, network, power mode and screen conditions. Reset process/model state
   for cold trials; label warm trials separately. Take at least 30 paired runs
   per cold/warm setting; report n, p50 and p95, including failure counts.
   Measure start-to-ready, speech-start-to-first-visible-text (or no draft),
   stop-to-final insertion, duplicate/drop rate, and corrections needed. Record
   CPU/PSS or RSS and energy under a repeatable workload when measurable; don't
   compare PSS to RSS or emulator battery estimates to physical-phone energy.
3. **Evidence:** Use Android's [injected-WAV test](../keyboard/app/src/androidTest/kotlin/com/humming/keyboard/VoicePipelineE2eTest.kt)
   and [emulator metrics](../scripts/emulator_metrics.py) for repeatable CI
   regressions. They do not exercise a real mic or prove user-visible latency.
   The decoder harness measures model I/O; the old/new desktop audio fixture
   measures DSP. Neither can rank the full apps. Store per-fixture inputs,
   expected/observed output, timings and failures alongside a summary. Don't
   treat timeouts as fast runs or blend figures across devices.

## Decision rules

- **No-go for a platform:** unsigned or unverified deliverable; no physical
  installation/permission/mic check; offline mode sends audio or cannot complete
  its supported flow after setup; reproducible late, duplicate, lost or
  wrong-field insertion; changed negation, time or recipient caused by cleanup
  on the intent fixtures. Report “not measured” when evidence is missing.
- **Investigate any regression:** pre-register practical margins after the
  public-release baseline is stable; compare paired measurements and show
  uncertainty rather than declaring tiny differences wins. Report conflicting
  results, not just the fastest sample or cleanest speech.
- **Publish only bounded claims:** name the apps/versions, hardware, dates,
  task, mode and corpus; link raw results and say what remains untested.
  A component win, offline availability, or one good device is not an overall
  competitor win.
