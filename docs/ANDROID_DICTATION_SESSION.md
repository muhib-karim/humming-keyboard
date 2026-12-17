# Android dictation session verification

This is the Android runtime contract. A successful native build is not a microphone or accuracy test.

- **On-device** fixes the loaded speech model and route at the mic tap. Audio and transcript do not
  leave the device. A one-time model download is separate from dictation. Completing a download
  cannot open the microphone: the user must tap again in the field they want to use.
- **Connected** deliberately uses Android's speech service and is refused in private sessions.
  Optional AI text polish requires the already-selected provider/key, and is never reachable from
  On-device. A Cancel starts no new decode or polish; it cannot recall speech already sent to a
  speech service. Explicit voice incognito still supports On-device, but sensitive editor fields
  (password or no-personalized-learning) do not allow capture on either route.
- **Preview while speaking** preserves the saved toggle. Words preview inside Humming, never as
  live editor composing text. Stop only edits a still-visible original input generation and
  connection with the original caret and nearby text. A subsequent edit, motion, or focus change
  can safely disarm the original write. Voice edit commands still run only against that guarded
  original destination.
- **Recover** an eligible uninserted transcript with an explicit Insert tap. The draft is held in
  RAM for up to 90 seconds, shows no text in the recovery surface, and is available only in the
  original app at an unselected cursor. A privacy transition, Discard, new session or IME destruction
  drops it. Recovery never writes the clipboard or History. A failed write with an uncertain result
  is not retried. History preferences still apply to ordinary, successful nonprivate insertion.

## Automated checks

From `keyboard/` run:
`bash gradlew :app:testDebugUnitTest --tests '*DictationSessionSafetyTest' --tests '*DictationOutputTest'`.
The controlled regression passes the same 30 partials through legacy composing and preview-only
output: 30 editor composing calls before versus 0 after; both the new Stop and its late duplicate
are tested, with exactly 1 app write. Cancel and a changed generation write 0. These are deterministic
editor-call counts, not a phone latency benchmark.

[Hex Android Preview 2675's source](https://github.com/anomalyco/hex/blob/b174c41f60c4e06052a89055d2693eea7f366658/android/app/src/main/java/ly/anoma/hex/keyboard/HexKeyboard.kt#L612-L680)
is the comparison point for explicit same-app draft recovery. Humming's fresh-caret requirement and
privacy/expiry/drop rules are explicit and directly covered in the unit suite; no claim is made that
this is faster or more accurate than Hex on the same device.

## Phone release gate

Use a debug APK from the exact proposed commit to run the existing emulator permission and
injected-waveform checks. The latter proves model decoding, not a physical microphone or an editor
write. Before signing off the journey, repeat these on a disposable Android test profile with an
installed speech model and a nonprivate test phrase:

1. Select **On-device**, turn airplane mode on and disable Wi-Fi, then open a normal text field with
   `keep this` already typed. Place the caret at the end. Dictate a short phrase: the editor should
   remain `keep this` while the Humming preview and real microphone meter react. Stop: the phrase
   goes to that field exactly once. Repeat with Preview while speaking off; final insertion still works.
2. Repeat, but move the caret or select text with the host editor while recording, then Stop.
   Neither existing text nor selection may be replaced automatically. The generic recovery panel
   must not display the transcript; only a deliberate Insert at a collapsed cursor in the original
   app may use it. Rapidly tap Insert twice: only one insertion. Discard or wait 90 seconds and
   verify recovery is no longer offered. Switch to another app or a sensitive editor during a repeat:
   no insertion, recovered text, or History entry in either case.
3. Cancel after speaking, repeat with the keyboard hidden, and repeat with a model download still
   completing. No automatic restart, clipboard write, new History entry, or draft in the editor.
   With Connected selected, another test in a password input must never turn on the microphone.
4. Check silence and microphone permission denial separately after enabling the candidate:
   silence reports no speech and inserts nothing; denial never starts capture. Confirm the finished
   IME controls are meaningful with TalkBack and a large system font.

If collecting stop-to-insert latency, use only successful final insertions, identical utterances and
punctuation mode, and the same physical phone. Report first preview and stop-to-editor p50/p95
separately; no real-device timing is claimed by the unit regression.
