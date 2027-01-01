# Verify Humming's offline promise

**Design proposal and release checklist, not a claim that the session policy is
already implemented.** Audit baseline: draft commit `edb00f5`. Run each check
again on the signed release candidate. [Device checks](DEVICE_CHECKS.md) cover
the ordinary mic/editor path; this document adds data-routing and failure checks.

## What the current builds do

| Surface | Default speech and edits | Explicitly enabled alternatives and limits |
| --- | --- | --- |
| Android | Local speech model after a verified download; rules-based clean-up. Fast and Best are English; Multilingual is English plus 24 other European languages. Optional TinyASR packs add 73 languages across 38 packs (about 33–45 MB each, including Bangla); multi-language packs detect the spoken language automatically. | Online speech hands audio to the phone's recognition service. AI clean-up can send text independently, even when the speech engine is Offline; it is off by default and skipped in incognito. Incognito controls history, not Online speech. Bengali phonetic typing is not Bengali dictation. |
| iPhone/iPad | The app requires Apple's on-device English recognition. If unavailable, it stops instead of switching to a server. | Record in the app, then insert through the keyboard's local handoff when available, or copy and paste. Test each actual signing/App Group path. |
| Windows/macOS/Linux | Speech and basic edits are local. The AI provider and regular dictation AI polish are off by default. | A configured remote AI provider can receive dictation polish, selection and app/window context, or meeting text, depending on the task and settings. Ollama defaults to a local endpoint; the endpoint and model matter. |

Speech-model downloads and version checks are **separate from dictation**. The
Android GitHub APK's automatic checks are off by default; desktop checks even
when automatic installation is off. Downloads and checks can reveal ordinary
connection metadata. Do not put speech, transcripts, editor context, history,
or device/user identifiers into update or model requests. The OS may back up
settings separately, and a destination editor may sync text after insertion.

## One session policy to implement

**On-device** is the default and always available in the recorder surface.
Capture, recognize, clean, edit and insert locally; no delegation to an online
recognizer, cloud text tool, or fallback to either. If a local model, language,
permission, or input device is unavailable, explain it and offer a local setup
action or a manual copy fallback. Mark readability, history and network state
separately: storing local history is not the same as sending data out.

**Connected** is explicit and scoped: the user separately enables Audio to
the named speech service, Text to the named AI provider, or both where supported.
Say what will leave the device, including any optional selection, title or app
context, before the first send and in the recording/command surface. Microphone
permission and an existing provider key are not authorization to share data.
Keep old model choices, providers, keys and history preferences; for existing
opt-ins, surface the saved choices and ask the user to continue in Connected
rather than deleting the settings or silently changing the route. Preserve
local/incognito retention controls, and force local-only in password fields or
fields that request private keyboard handling; if unavailable, do not record.

1. **One policy snapshot per capture or command.** Resolve mode, permitted data
   classes, destination, privacy context, language/model and session identity
   before input begins. No mid-session upgrade. Switching to On-device,
   cancellation, focus loss or private-field changes revoke pending requests;
   reject results from prior sessions. Do not re-send failed data to a different
   service. A remote text failure keeps the local transcript when one exists.
2. **Enforce at the dispatch boundaries, not only in the UI.** Android guards
   both the OS speech-service launch and transcript clean-up using the same
   session policy. Desktop guards all text-provider entry points: normal
   polish, selection Commands, meeting synthesis/questions, and any local
   API callers that invoke those features. iOS keeps on-device recognition
   required and exposed as such. The built-in On-device path never needs a
   third-party service. If offering a separate same-device model, require a
   verified local model and loopback endpoint without remote redirects; a local
   endpoint label alone does not prove what another process will do.
3. **Separate transport and evidence.** Give model/update requests their own
   allowlisted clients and content-free schemas. Add structured local test
   events for policy outcome and destination class, not captured text/audio.
   Keep the Android source audit as a lint check; it cannot prove runtime
   behavior or inspect the Android recognition service's connection.

## Release checks

| Run | Required evidence |
| --- | --- |
| On-device, disconnected | On the signed Android APK and iOS app, and native Windows/macOS/Linux builds, finish setup online, disconnect Wi-Fi/cellular or wired network, relaunch without a warm model, and dictate into a blank local note. Verify mic readiness, one insertion or explicit platform handoff, no duplicates/stale text, safe cleanup, then repeat after model unload. |
| On-device, connected | On an isolated test device with network available, use made-up fixture text. Assert no speech-service launch or remote transcript request in instrumented route tests; observe destination/request types for app-owned traffic and relevant OS services. Known model/update requests are recorded separately. An airplane-mode pass or encrypted packet trace alone does not prove what was attempted or sent. |
| Failure and transitions | Missing/corrupt model, unsupported language, permission denied/regranted, session cancelled, field switched/private, history disabled, old Connected settings migrated, or provider selected then revoked. No content leaves under the local policy. Do not silently insert the wrong language, use a remote fallback, or change user settings. |
| Connected without uploading real data | Use fakes or a controlled local test sink to prove only the selected payload class reaches the chosen destination. Verify a reachable provider is not called without opt-in. Check failure, cancel and revert-to-local paths. No personal audio or transcript is sent to a real provider in the test. |

Record candidate SHA, OS/device, model version/hash, signing route, UI state,
test fixtures, observed destination class and Pass/Fail/Blocked/Not run. Treat
an unapproved audio/text dispatch, unknown fallback, or wrong-field insertion
as a release blocker. A simulator pass cannot substitute for a microphone
and routing check on a real signed install.

## Two milestones

1. **Prove the existing offline journey.** Make setup actionable (permission,
   model, download progress/retry and readiness); display the active session
   mode; finish local-path, boundary and real-device checks. Use one visual
   hierarchy from menus to recorder, with an honest measured mic level only
   while recording and actionable error states. Preserve advanced controls
   in a consistent location rather than deleting them.
2. **Qualify an optional Bangla speech pack.** Existing Bangla phonetic typing
   is unchanged. Pin a redistributable offline candidate and compatible
   engine; compare it with a second viable candidate on fixed Bengali fixtures
   (Bangladesh accents, mixed Bangla/English, names, numerals, quiet/noisy speech).
   Report character/word errors, dropped intent, time, RAM and cold/warm results
   on representative Android and desktop hardware. Expose a clear language
   choice, never apply English clean-up to Bangla by default, and ship the
   optional pack only after licensing and real-device evidence. Keep iOS
   unsupported until an actual offline path passes on a physical device.

## README and website wording

Safe now: **“Dictation and basic clean-up run on your device by default after
setup. Optional connected tools are labeled separately. Model downloads and
update checks may connect without sending dictation content.”** Add the scope
of supported languages and a link to [the device checks](DEVICE_CHECKS.md).

At the audited draft SHA, qualify the README's “Works fully offline” comparison
with model setup, supported languages and optional remote tools. Its privacy
section correctly calls Android automatic APK checks opt-in, but
[the site privacy summary](../play/site/privacy.html) describes them as on by
default; align it with Android code and keep the desktop distinction. Do not
describe “audio and transcript stay local” as a property of the *current*
Android engine switch alone. Use the stronger **On-device session** promise
only once the dispatch guards and evidence above are in place.
