# Test dictation on a device

Use this checklist after [installing Humming](USER_GUIDE.md#1-install). These are **checks to run**, not
results. A successful build or a screenshot with simulated speech does not verify a working microphone,
global shortcut or keyboard extension.

## Set up a clean test

- [ ] Use a fresh test profile or spare device. Keep the user's data and settings intact. Record the build
  version or commit, OS, CPU, microphone, speech model and destination editor.
- [ ] Use an empty, unsent local note. Say “The blue train leaves on Tuesday.” Use only made-up text.
  Keep Android's engine on **Offline**, AI clean-up off and the desktop AI provider **Off**.
- [ ] Where the OS asks for microphone access, deny it first. Verify recording does not start and no text
  is inserted. Allow access in the OS settings, retry and check that recording now works. On iOS,
  repeat for **Speech Recognition**. If the OS has no per-app prompt, record that rather than a pass.
- [ ] Finish downloading any required model while online. Then turn off Wi-Fi and mobile data or disconnect
  the test machine from the network. Relaunch Humming and complete the checks below without reconnecting.

## Android

Use a **physical ARM64 phone** for the release APK, real microphone, Bluetooth and screen-off checks.
The [x86_64 emulator test](../.github/workflows/android-emulator.yml) is useful for keyboard setup and
typing but does not replace those checks.

- [ ] Enable and select Humming. Type “hello” in **Try out your setup**. Check **Settings > Voice** says
  **Offline voice is ready**, then use the keyboard mic in the blank note.
- [ ] Say the test sentence and tap **Stop dictating**. With **Live text while speaking** on, check that
  the draft becomes a single final insertion. Turn live text off and check nothing is typed until stop.
- [ ] Put “Keep this” in another field. Start dictation in the original field, switch to the second field
  and cancel. Check the second field remains unchanged. Repeat while hiding the keyboard just after stop;
  check the hidden editor never gets a late insertion.
- [ ] Enable **Voice incognito**, dictate a different sentence, stop and check it did not create a history
  entry. **Cancel** alone is not a history setting.
- [ ] If available, repeat with a Bluetooth headset and with the screen locked. Verify the notification's
  **Stop** action ends recording and no text appears in a different app.

## iPhone and iPad

Use a **physical device** with on-device English recognition and the actual signed app and keyboard extension.
The [simulator walkthrough](../.github/workflows/ios.yml) uses demo text. Test each signing route you ship.

- [ ] In the app, choose **Start dictation**, speak and **Stop dictation**. Check the sentence appears.
  **Clear** the app between fresh notes. While a live draft is visible, clear it and check that recording
  stops and no words reappear. A cancelled permission request must not start a later recording.
- [ ] In your note, select Humming using the globe key. With App Group sharing available, tap **Insert your
  latest dictation** once without using Copy and verify one insertion. Repeat with a sentence like “Delete
  Tuesday.” and verify it is inserted as text and does not delete existing words. External voice edits are off
  on iOS until the signed handoff has been verified. Record any signed/device check not run.
- [ ] Separately test **Copy text** in Humming followed by the note editor's ordinary **Paste**. This fallback
  does not require keyboard **Allow Full Access**. It does not verify App Group sharing.
- [ ] Check the extension works for ordinary typing without **Allow Full Access**. The extension's own
  **Paste** control requires it. Do not enable it just to test ordinary typing.

## Windows, macOS and Linux

Run the **native desktop app** on each OS with a real microphone, an interactive desktop and a text editor.
The browser version of the interface with [mock data](ci/desktop_screens.mjs) cannot verify these paths.

- [ ] On **Dictation**, select **Start talking** in **Try it here**, speak, then **Stop and transcribe**.
  Check that the result and **What the model heard** are populated and no external paste occurs.
- [ ] In the editor, hold `Ctrl+Shift+Space` (`Cmd+Shift+Space` on macOS), speak and release. Keep the
  editor focused. Check one insertion and no stuck modifier keys. Switch **Trigger mode** to
  **Press to start, press again to stop**, **Save** and repeat using two presses.
- [ ] Test silence, then normal speech again. Check silence inserts nothing and the next sentence is not
  clipped. Where available, repeat with a 44.1 kHz input and a 48 kHz input.
- [ ] On macOS, test insertion with **Accessibility** permission. On Windows, check desktop microphone
  access. On Linux, log X11 and Wayland separately. If a shortcut or automatic paste is unavailable,
  verify manual copy from **Try it here**; do not mark automatic insertion as passed.

## Repeat and record

Run three start/stop cycles with different sentences. Confirm the microphone is released each time,
there is no duplicate or stale insertion and recording can restart without relaunching the app.
Check that start, stop and the result are discoverable with TalkBack, VoiceOver or keyboard navigation.
Restore the test device's original settings and connectivity.

Record **Pass**, **Fail**, **Blocked** or **Not run** for each check, separately for each device.
For a failure, include the step, expected and actual result, and whether it repeats. Omit real
dictation, private screenshots, keys and tokens. See [reporting a bug](../CONTRIBUTING.md#reporting-a-bug).
