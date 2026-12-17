# Humming product roadmap: better offline dictation

Research snapshot: 17 December 2026. This is a product plan, not comparative
performance evidence. A competitor's docs establish what it offers, not how
well it works on a Humming test phone.

**The job:** Start speaking with confidence, see useful feedback, end with the
words you meant in the right place, and know what stayed on the device. Choose
a language first. A recognizable mic, a good model and a polished overlay
are each necessary but none is enough on its own.

## What to learn, and where to draw the line

| Workflow | Documented examples | Humming decision |
| --- | --- | --- |
| First working dictation | [Hex Android Preview](https://anoma.ly/hex/android) uses one setup page, changes its main button to the next requirement, and finishes in a test field. [Typeless setup](https://www.typeless.com/help/installation-and-setup) distinguishes mic access from insertion access. | Guide permission, verified model download and keyboard/shortcut selection with one next action; finish with an actual local note. State why something is blocked. Don't mark “Listening” before receiving audio or tell the user to bypass OS protections. |
| Recording in place | [Gboard Advanced](https://support.google.com/gboard/answer/11197787) and [SwiftKey on Android](https://support.microsoft.com/en-us/swiftkey-keyboard/how-do-i-use-voice-to-text-with-microsoft-swiftkey-keyboard) support typing while dictating. [Hex desktop](https://github.com/anomalyco/hex#how-it-works) has a hold–release loop and separately configurable tap mode. | Keep the usual keys and focus. Give one clear Start/Stop action, plus Cancel. Use a visible selected language and a measured mic level only during capture. Let users keep their established gesture and shortcut. |
| Draft, correction and commit | [Gboard](https://support.google.com/gboard/answer/11197787) lets users select a misheard word and speak, type or spell its replacement. [Hex releases](https://github.com/anomalyco/hex/releases) distinguish streaming from batch/fallback behavior. [Wispr insertion help](https://docs.wisprflow.ai/articles/7971211038-fix-text-not-pasting-after-dictation) distinguishes recognition from paste failure. | Show partial and final text as different states. Only commit to the original, eligible editor; after lost focus offer Copy or explicit Insert instead of late paste. Preserve surrounding text and user edits. A correction is not permission to Send or Clear All. |
| Clean-up and vocabulary | [Typeless Dictate](https://www.typeless.com/help/quickstart/dictate) separates dictation from editing and removes filler; its [dictionary](https://www.typeless.com/help/quickstart/history-and-dictionary) surfaces learned and manual terms. [Hex Output](https://github.com/anomalyco/hex/blob/dev/README.md) separates recognition, rules and optional rewriting. | Ship safe local Clean/Verbatim and a targeted, undoable edit first. Make local vocabulary visible and editable. Don't assume every correction is a word to learn or stack silent contextual rewrites. |
| Privacy and failure | [Wispr Flow Android](https://docs.wisprflow.ai/articles/6344532666-android-system-requirements) documents a connection requirement; [Typeless](https://www.typeless.com/blog/typeless-vs-wispr-flow) requires internet for dictation. [Gboard Advanced](https://support.google.com/gboard/answer/11197787) identifies exceptions for features like Fix it. | Make local recognition and editing genuinely usable offline, keep remote processing separately and explicitly enabled, and explain exactly what is sent for that action. Don't copy account-first onboarding, silent network fallback or unsignaled audio retention. |
| Offline benchmarks | [WhisperType](https://f-droid.org/en/packages/me.trion.whispertype/) is an Android keyboard with offline dictation; [Handy](https://github.com/cjpais/Handy) and [Amical local](https://amical.ai/docs/quick-start) are desktop comparators. [Fireflies Talk](https://guide.fireflies.ai/articles/2746276962-fireflies-talk-talk-instead-of-type-in-any-app) is a direct dictation comparator, separate from Fireflies meeting notes. | Compare like for like. Test full voice-to-field workflows on the same device and clips, not one app's model benchmark against another app's UI. Document iOS app/keyboard handoff as its own workflow. |

Google's Advanced mode is limited to supported Pixel devices and six listed
languages. [Gboard Rambler](https://support.google.com/pixelphone/answer/17468539?hl=en-AU)
is separate: it presents final text after Done rather than live words, and basic
cleanup can work offline but complex edits need a connection. Google's
[Bengali basic speech announcement](https://blog.google/products-and-platforms/products/search/type-less-talk-more/)
does not establish offline Bengali on current devices. Microsoft's multimodal
voice UI and Android's legacy Google input path are distinct; don't infer
on-device processing from the keyboard staying visible.

Hex mobile Preview isn't proof of desktop feature parity. The released
[Android Preview speech catalog](https://github.com/anomalyco/hex/blob/b174c41f60c4e06052a89055d2693eea7f366658/android/app/src/main/java/ly/anoma/hex/speech/SpeechOptions.kt#L29-L56)
doesn't list Bangla, independent of what desktop Whisper models can do.
Optional scripts and rewrites are not equivalent to Hex's local engine. Apple's
[custom keyboard restrictions](https://developer.apple.com/library/archive/documentation/General/Conceptual/ExtensibilityPG/CustomKeyboard.html)
are why we verify Humming's local iOS app-to-keyboard handoff instead of
promising the same recorder surface as Apple's own keyboard.

## Delivery order and acceptance

**1. Make the first voice session reliable, beautiful and honest.** On Android,
the next action stays in one place from Enable keyboard to Retry download to
Try a note. On desktop, permission, mic route and installed model are visible
beside Try it, not buried in unrelated settings; mirror real app/keyboard handoff
on iOS. Use the same recorder hierarchy: language and processing mode in small
type, a stable recording control, then draft and status. A restrained mic meter
reflects real input, then stops. Text, not motion or color alone, explains
Ready, Listening, Processing, Not inserted or No speech. Give Stop and Cancel
screen-reader names and honor reduced motion.

*Gate:* On each supported signed install, a tester reaches an offline local note
with no account or manual detour after setup. Deny/re-grant permission, lose
audio, interrupt a model download, switch input source, then repeat. Start/stop
changes exactly once, no stuck mic/overlay, no fabricated waveform, no stale
text. Check narrow Android and desktop layouts, dark/light, large text,
keyboard navigation and TalkBack/VoiceOver. See [device checks](DEVICE_CHECKS.md).

**2. Make editing predictable and prove On-device.** One active editor session
owns the draft; typing or a cursor/app change must not be overwritten by
late recognizer work. Expose Clear/Copy/Undo only in the relevant context.
Show a recoverable unsent result if it couldn't be inserted, without enabling
history or sending data. Local vocabulary changes are explicit. Never treat
spoken words as authorization to send messages or replace an unrelated field.
Run the session policy and network evidence in
[offline verification](OFFLINE_VERIFICATION.md).

*Gate:* Test several successive drafts, interruption, cursor edits, focus loss,
permission and private fields, app restart, intentional silence, and
time/name/negation edits. Exactly one commit to the original field or a clear,
manual fallback. Verbatim means no intentional clean-up. Clean mode retains
meaning; neither mode silently escalates to connected processing.

**3. Qualify Bangla as a language, not another quality label.** Explore this in
parallel while tightening the recorder. No current shipped Humming model
supports offline Bangla dictation. Verify a lightweight, redistributable
streaming Bengali candidate and an accurate Whisper-family baseline (weights,
runtime, license and packed size). Report actual meter and model startup, WER
and character error, code-switching, CPU/RAM and output script quality. Use
both Bangladeshi and other Bengali speakers; don't equate a small public
`bn_in` sample with Bangladesh performance. Keep typing-layout selection
independent. Display an explicit language pack choice and preserve existing
English options; suppress English-only cleanup on Bangla.

*Gate:* Required language scripts and intent tests, reproducible accuracy on a
consented/licensed corpus, bounded memory and real-device speed on Android and
desktop. Ship nothing based on the word “Multilingual” or a supported language
in an upstream tokenizer alone.

**4. Optimize once the loop is trustworthy.** Experiment with real local
streaming and a lightweight provisional preview on a supported model. Keep
batch fallback local; do not enable direct live insertion in editors until
composition, recovery and accessibility tests pass. Prioritize shorter
time-to-usable-text over a faster-looking waveform. Compare installed builds
using the [competitive validation protocol](COMPETITIVE_VALIDATION.md):
same hardware/fixtures, cold and warm p50/p95, accuracy, failed insertion,
memory and energy. Meetings get their own protocol.

*Gate:* Report paired improvement or regression for named versions and
conditions. Website and README show actual app screens and only validated
claims. No switch to a signer, store release, live site or vendor account
as a side effect of an experiment.
