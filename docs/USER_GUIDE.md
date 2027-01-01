# Humming user guide

How to install Humming, turn on the keyboard, dictate, adjust the settings, keep it up to date, and fix common
problems. For a hands-on check after installation, use the [device checklist](DEVICE_CHECKS.md).

- [1. Install](#1-install)
- [2. Turn on the keyboard (Android)](#2-turn-on-the-keyboard-android)
- [3. Voice typing](#3-voice-typing)
- [4. Settings](#4-settings)
- [5. Updates](#5-updates)
- [6. Troubleshooting](#6-troubleshooting)

## 1. Install

All installers are attached to the [latest GitHub Release](https://github.com/muhib-karim/humming-keyboard/releases/latest)
together with `SHA256SUMS.txt`; the files the apps update from are also served from
https://muhib-karim.github.io/humming-keyboard/updates/. Which file belongs to which
platform, and which version each platform is on, is listed in the README under
[Download and install](../README.md#install).

**Checking a download.** Compare the file's SHA-256 with its line in `SHA256SUMS.txt`:
`sha256sum <file>` (Linux), `shasum -a 256 <file>` (macOS) or `certutil -hashfile <file> SHA256` (Windows).

### Android (8.0 or later)

1. Download `Humming-<version>.apk` on the phone.
2. Open it. Android asks you to allow "install unknown apps" for your browser or file manager; allow it and install.
3. Open Humming and follow the setup (next section).

The [release APK](../.github/workflows/android-release.yml) targets 64-bit ARM phones (`arm64-v8a`).
For an x86_64 emulator, use a [debug build](../README.md#build-from-source), which includes both architectures.

### iPhone and iPad (iOS 16 or later)

Humming for iOS is an unsigned `.ipa` that you sign with your own free Apple ID through Sideloadly, AltStore or
Xcode. Full steps, the 7-day re-signing limit and how to turn on the keyboard are in
[IOS_SIDELOAD.md](IOS_SIDELOAD.md). For offline dictation the on-device English model must be installed:
**Settings > General > Keyboard > Dictation Languages > English**.

### Windows, macOS and Linux

| System | Install | First launch |
|---|---|---|
| Windows 10/11 x64 | Run the setup `.exe` (or `.msi`) | SmartScreen: **More info** > **Run anyway**. Allow desktop apps to use the microphone. |
| macOS 11+ | Open the `.dmg`, drag Humming to Applications | Open once, then **System Settings > Privacy & Security > Open Anyway**. Allow the microphone, and allow Humming under **Privacy & Security > Accessibility** so it can paste. |
| Linux x86-64 | `chmod +x Humming_*_amd64.AppImage` and run it, or `sudo apt install ./Humming_*_amd64.deb` | Choose a microphone in Settings. Under Wayland, test **Try it here** before relying on global shortcuts or automatic paste. |

The Windows and macOS builds are not signed with a paid certificate, which is why the system warns once. See
[Install](../README.md#install) table in the README for details.

## 2. Turn on the keyboard (Android)

Open the Humming app. The setup walks you through:

1. **Enable Humming**: tap **Open System Settings** and enable "Humming" in Android's *Language & Input* settings.
   Android requires every custom keyboard to be enabled separately.
2. **Select Humming**: tap **Switch Keyboard** and pick Humming in the input selector.
3. On Android 13 and later, Humming asks for permission to show crash-report notifications. This is optional.

Then tap **Start Customizing** to open Settings. You can switch keyboards at any time with the keyboard-switch key
or Android's keyboard picker.

Tap the mic, allow microphone access if asked, then **tap the mic again** to start. The Fast model
downloads once (104 MB). To prepare before going offline, open **Settings > Voice**, download the model
and wait for **Offline voice is ready**.

## 3. Voice typing

### Android

1. Tap the mic in the keyboard's toolbar. The voice panel opens.
2. Talk. With **Live text while speaking** on (the default), your words appear in the text field as an underlined
   draft that is corrected in place as Humming hears more.
3. Tap the mic again to stop. The final, cleaned-up text is typed once. **Cancel** removes the draft from the
   field but can still leave a local history entry. Enable **Voice incognito** before dictating to skip history.

There is no length limit. While you dictate, a "Humming is listening" notification keeps the microphone running
even if you turn the screen off or switch apps; you can tap **Stop** there too.

**Voice commands** (always on-device; the same on Android, desktop and iPhone from 1.7):
- "scratch that", "delete that" or "undo that", said as its own sentence, removes the sentence before it.
- "bullet point" (or "next bullet") starts a list item (1.7): "groceries bullet point eggs bullet point milk" types
  "Groceries:" and then "- Eggs" and "- Milk" on their own lines. A list said as "first, ... second, ..." or
  "number one, ... number two, ..." becomes bullets too. "The second bullet point" inside a sentence stays as words.
- "new line" and "new paragraph".
- Spoken punctuation: "comma", "full stop", "question mark", "exclamation mark", and from 1.7 "colon", "semicolon",
  "open quote" / "close quote", "open bracket" / "close bracket", "ellipsis" (or "dot dot dot").
- "delete last word" or "scratch the last word" (1.7) removes the word you said before it.

**Dictating into existing text** (1.7): Humming fits the words to the sentence around the cursor. In the middle of a
sentence a common first word is lowercased ("I told him" + "The plan works" gives "I told him the plan works"), no
space is added after an opening bracket or quote, and the final period is dropped when the text after the cursor
carries on. Names, "I" and your custom words keep their capitals.

**Clean mode** (on by default) removes fillers ("um", "uh") and stutters and applies self-corrections: "ten, no,
fifteen minutes" becomes "15 minutes". **Remove filler words** (1.7, on by default, inside Clean mode) can be turned off
to keep "um", "uh" and "you know". **Accuracy mode** (off by default) is stricter: it also removes hedge
fillers such as "like", "basically" or "you know" when they are set off by commas, and never removes a "like" that
carries meaning ("I like it" stays).

**Gboard hand-off.** If Gboard is installed and enabled, long-pressing the mic offers **Gboard voice typing**, which
switches to Gboard. Gboard's keyboard-switch key brings you back. A plain tap on the mic always uses Humming.

### iPhone and iPad

Dictate in the **Humming app**, not the keyboard. Allow **Speech Recognition** and **Microphone** when
asked. Tap **Start dictation**, speak, then tap **Stop dictation**. Use **Clear** before starting a fresh note;
otherwise the app can keep adding to the existing text.

If the app and extension share data, choose Humming in your destination app and tap **Insert your latest
dictation** above the keys. If a sideloaded build cannot share text, choose **Copy & use in keyboard** in
Humming, then use your destination app's normal Paste command. Only the keyboard's own **Paste** button
requires **Allow Full Access**.

### Windows, macOS and Linux

1. Under **Dictation > Speech engine**, choose **Download** next to Fast. Wait for **ready**. If you downloaded
   another model, select **Use** next to it.
2. In **Try it here**, choose **Start talking**, speak, then **Stop and transcribe**. The result appears
   in Humming without pasting elsewhere. The default history setting still saves the text.
3. Focus a blank note. Hold **Ctrl+Shift+Space** (**Cmd+Shift+Space** on macOS), speak and release. Keep
   the note focused until the text appears. For hands-free recording after the first press, switch
   **Settings > Trigger mode** to **Press to start, press again to stop** and select **Save**.

## 4. Settings

### Android: Settings > Voice

| Setting | What it does |
|---|---|
| Voice model | Preselected from the phone's RAM and language: **Best** (482 MB) for English on ~6 GB phones, **Fast** (104 MB, default) on mid-range phones, **Multilingual** (488 MB) for 25 European languages on ~6 GB phones, otherwise the matching **TinyASR** pack. Models that need more RAM than the phone has are hidden and the recommended one is listed first. **TinyASR** adds 73 languages across 38 small packs (about 33–45 MB each; Bengali, Hindi, Arabic, Chinese and more); each row lists every language in its pack. Voice settings shows the pack for the phone's language; **Show all 38 language packs** lists the rest. Multi-language packs detect the spoken language automatically. Dictation follows the **active keyboard's language** (the Bangla keyboard uses the Bangla pack even if an English model is selected), preferring a model that is already downloaded; switching keyboards does not force a new download. Tap a model to download and activate it in one step; each downloaded row shows a compressed-drive symbol (green check = active, grey = downloaded) and a delete (×) button that asks for confirmation. |
| Bangla script for English words | On by default. When the active keyboard is Bangla, English words in dictation are written in phonetic Bangla letters (for example `phone` → `ফোন`); turn off to keep English words in English script. The speech model still decides which language is recognized. |
| Download on Wi-Fi only | The model download waits for Wi-Fi. |
| Live text while speaking | On (default): an underlined draft while you talk. Off: nothing appears until you stop. |
| Clean up speech | Clean mode, described above. On by default. |
| Remove filler words | Drops um, uh, er, hmm and "you know" between commas (1.7). On by default. |
| Accuracy mode | Stricter clean-up on top of Clean mode. Off by default. |
| Bluetooth headset mic | Records from a connected Bluetooth headset. |
| Voice incognito | Keeps no voice history for new dictations. The keyboard's incognito mode turns this on too. It does not disable Online speech recognition. |
| Keep dictation history | Controls how long local text and audio stay on the phone (default: one month). Changing this can delete older entries immediately; **Never save** prunes existing history too. |
| Speech engine | **Offline (recommended)**: runs on the phone and works in airplane mode. **Online**: uses the phone's own speech service (usually Google), which sends audio off the phone, also in incognito. |
| Custom words | Names, jargon and brands Humming should always spell your way, one per line. A line written `spoken -> written` replaces what you say (1.7): `cube cuddle -> kubectl`, `my sig -> Best, Sam`. Add ` @app` to use a line in one app only. |
| AI clean-up (optional, your own key) | After you stop, the finished text (never audio) is sent to Gemini, OpenAI or Groq with your own API key. Off by default, never in incognito; the key is stored encrypted on the phone. |

### Android: other settings

Every option is searchable (**Settings > Search**) and can be exported to a file (**Settings > Other > Backup**, and
**Restore** to import). The main groups are Languages & layouts, Theme, Keyboard, Smartbar, Typing (including
**Prediction**), Gestures, Clipboard, Emoji and Stickers & GIFs, Privacy, Updates, Other and About:

- **Voice**: model (Fast / Best / Multilingual), download on Wi-Fi only, delete, Clean mode, Accuracy mode, Bluetooth mic, voice incognito,
  history retention, personal dictionary.
- **Languages & layouts**: add languages and layouts (QWERTY, QWERTZ, AZERTY and more).
- **Theme**: light / dark / AMOLED, day and night themes, accent colour, background photo and dim, theme editor
  (colours, fonts, key shapes).
- **Keyboard**: height, key spacing, font size, number row, long-press symbols and delay, one-handed, split,
  floating, bottom offset; **Input feedback**: sound and vibration.
- **Smartbar**: toolbar buttons (add, remove, reorder), voice button size.
- **Typing**: suggestions, **Prediction** (autocorrect strength, next word, smart prediction strength, weight of
  your own typing, suggestions shown (3-5), best suggestion in the middle or first, learn from my typing, emoji),
  text shortcuts, auto-capitalisation, double-space period, personal dictionary.
- **Gestures**: glide typing and its trail, swipe gestures, space-bar trackpad.
- **Clipboard**: history and retention. **Emoji**: skin tone, history, emoji suggestions; **Stickers & GIFs**:
  the panel, stickers per row, your own stickers, online GIF search and whether it may run in incognito.
- **Privacy**: incognito, learning, clear learned words, block offensive words, what uses the network.
- **Other**: backup / restore to a file, app theme. **About**: licences.

### Bangla phonetic typing (1.7)

Settings > Languages & layouts > add **Bengali (Bangladesh)** and choose the **QWERTY** layout. Type romanised Bangla
the way Avro and Ridmik users do: each word is offered in Bangla script in the suggestion strip and space or
punctuation types it; the Latin word stays one tap away. Capitals follow the Avro convention: `T D N R` and
`Th Dh Rh Sh` for the retroflex and other consonants, `I U O` for long or full vowels (`ami bangla likhi` →
আমি বাংলা লিখি, `Taka` → টাকা). A vowel after a consonant becomes its sign, `o` after a consonant is the inherent vowel,
and consonants in a row are joined. The fixed Bengali layout is still available.

### Desktop settings

Choose **Lite**, **Fast**, **Balanced**, **Best** or **Multilingual** under **Dictation > Speech engine**.
On a fresh install the 30 MB Lite model may download first. In **Settings** you can change shortcuts,
microphone, insertion method, overlay, recording limit and history. Select **Save** to apply changes.

For local processing without AI, leave **Provider** set to **Off**. A remote AI provider can receive selected
text, commands and meeting content even when regular dictation polish is off.
See [desktop privacy and network access](../desktop/README.md#privacy-and-network-access).

## 5. Updates

| Platform | How to update |
|---|---|
| Android (APK) | **Settings > Updates**. "Check for updates automatically" and "Download and install updates automatically" are off by default; when you turn them on, Humming checks at most every 6 hours and downloads on Wi-Fi. It verifies the APK's SHA-256 and signing certificate, then Android always asks you to confirm with one tap. The first time, allow Humming to install apps. **Check for updates** checks now. |
| Android (Google Play) | Play installs updates. |
| Windows, Linux AppImage, macOS (from its first 1.6 build) | **Settings > Updates**. With **Automatically install updates** on (default), Humming installs signed updates and restarts, never in the middle of a dictation. Off: **Install now** appears when an update is available. |
| Linux .deb | Humming tells you a new version is out; install the new `.deb` yourself, or use the AppImage for automatic updates. |
| iPhone / iPad | No automatic updates. Download the new `.ipa` and sideload it again. |

Moving from 1.5.0 to 1.6.0 needs one manual install, because 1.5.0 has no updater.

## 6. Troubleshooting

| Problem | What to do |
|---|---|
| "Voice isn't available on this device" (Android) | The release APK targets ARM64. On an x86_64 emulator, use the debug build. |
| The speech model does not download | With **Download on Wi-Fi only** on, the download waits for Wi-Fi. Check the connection, or turn the option off in Settings > Voice. |
| The mic does nothing / no permission prompt | Allow the microphone for Humming in Android's app settings, then tap the mic again. |
| The Gboard option is missing on long-press | It only appears when Gboard is installed and enabled as a keyboard. |
| An update is downloaded but not installed (Android) | Android needs you to allow Humming to install apps and to confirm the update with one tap. |
| The keyboard crashed | The crash screen shows the error log; it is never sent automatically. You can copy it to include in a bug report. |
| macOS says Humming "cannot be opened" or is from an unidentified developer | **System Settings > Privacy & Security > Open Anyway** (one time). |
| macOS: the text is not pasted | Allow Humming under **System Settings > Privacy & Security > Accessibility**. |
| Windows: "Windows protected your PC" | **More info** > **Run anyway** (one time). |
| Desktop: the shortcut does nothing | Test **Try it here**. If that works, choose **Settings > Record a shortcut**, pick an unused combination, then **Save**. If it fails too, check microphone permissions, the selected microphone and model. |
| Linux: text does not paste on Wayland | Use **Try it here** and copy the output manually, or copy from **History** if enabled. |
| iPhone: no text above the keyboard | In Humming choose **Copy & use in keyboard**, then paste in the destination app. Some sideloaded builds cannot share the transcript with the keyboard extension. |
| iPhone: Humming stopped opening | Apps signed with a free Apple ID expire after 7 days. Re-sign it with Sideloadly, AltStore or Xcode; your settings are kept. |
| iPhone: dictation refuses to start | Install the on-device English model: **Settings > General > Keyboard > Dictation Languages > English**. Humming does not fall back to Apple's servers. |

Still stuck? See [CONTRIBUTING.md](../CONTRIBUTING.md) for how to report a bug.
