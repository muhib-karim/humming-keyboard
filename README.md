<a href="https://muhib-karim.github.io/humming-keyboard/"><img src="play/site/assets/landing-banner.png" width="1280" alt="Humming: Say it. See it typed. Real screenshots of the desktop dictation app and Android voice keyboard."></a>

# Humming Keyboard

**Offline voice typing for your phone and desktop.** Dictate a quick reply on Android or talk through a draft at your desk. Once offline speech is set up, Humming can turn your voice into text on your device. Free and open source.

[![Release: v3.4.3](docs/assets/brand/badge-release.svg)](https://github.com/muhib-karim/humming-keyboard/releases/tag/v3.4.3)
[![humming-keyboard GitHub release downloads across all releases](https://img.shields.io/github/downloads/muhib-karim/humming-keyboard/total?label=GitHub%20release%20downloads&style=flat-square&color=38BDF8)](https://github.com/muhib-karim/humming-keyboard/releases)
[![Licence: Apache 2.0](docs/assets/brand/badge-license.svg)](LICENSE)
[![Platforms: 5](docs/assets/brand/badge-platforms.svg)](#download)
[![Stores: every tag](docs/assets/brand/badge-stores.svg)](#stores)

<a href="#stores"><img src="docs/assets/brand/banner-stores.svg" width="1280" alt="Auto-distributed on every tag: GitHub Releases, Obtainium, Komi Store, Homebrew, Scoop, WinGet and Google Play, with F-Droid, IzzyOnDroid, Flathub, Snap, AUR and Chocolatey queued behind one-time enrollments."></a>

**[↓ Download the signed Android APK](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming-3.4.3.apk)** · [All platforms](#download) · [Product site](https://muhib-karim.github.io/humming-keyboard/)

## Download

<a id="install"></a>

These links download **v3.4.3** directly from GitHub. See the [latest release](https://github.com/muhib-karim/humming-keyboard/releases/latest) for release notes and the full asset list.

- **Android 8+ (ARM64)** · [Signed APK](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming-3.4.3.apk). Install it, enable Humming as a keyboard and download a speech model for offline use. Also on [Obtainium](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://app/%7B%22id%22%3A%22com.humming.keyboard%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmuhib-karim%2Fhumming-keyboard%22%2C%22author%22%3A%22Muhib%20Karim%22%2C%22name%22%3A%22Humming%22%7D), [Komi Store](https://komistore.app/) and every channel in [Stores](#stores). **F-Droid: queued for one-time enrollment · Google Play: token-gated.**
- **macOS 11+ (Apple silicon and Intel)** · [DMG](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming_3.4.3_universal.dmg). Ad-hoc signed, not notarised. The [setup guide](docs/USER_GUIDE.md#windows-macos-and-linux) explains the first-launch prompt.
- **Windows 10/11 (x64)** · [EXE](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming_3.4.3_x64-setup.exe) or [MSI](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming_3.4.3_x64_en-US.msi). Unsigned; SmartScreen may warn.
- **Linux (x86-64)** · [AppImage](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming_3.4.3_amd64.AppImage) or [DEB](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming_3.4.3_amd64.deb) for Debian/Ubuntu.
- **iPhone and iPad (iOS/iPadOS 16+)** · [Unsigned IPA](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/Humming_3.4.3_unsigned.ipa). Sign it with your own Apple ID and follow the [sideload guide](docs/IOS_SIDELOAD.md). No App Store listing.

[Setup guide](docs/USER_GUIDE.md) · [SHA-256 checksums](https://github.com/muhib-karim/humming-keyboard/releases/download/v3.4.3/SHA256SUMS.txt) · [Signing and verification](docs/RELEASE_SIGNING.md)

<a id="stores"></a>

## Published everywhere, automatically

Every tagged release is built once and fanned out on the tag push — no manual store uploads. The full channel
matrix and the one-time enrollment steps are in [docs/STORE_DISTRIBUTION.md](docs/STORE_DISTRIBUTION.md).

| Store / channel | Platforms | Status | How it gets each release |
|---|---|---|---|
| [GitHub Releases](https://github.com/muhib-karim/humming-keyboard/releases/latest) | all five | **Live** | `release.yml` publishes every signed asset, update feed and `SHA256SUMS.txt` |
| [Obtainium](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://app/%7B%22id%22%3A%22com.humming.keyboard%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmuhib-karim%2Fhumming-keyboard%22%2C%22author%22%3A%22Muhib%20Karim%22%2C%22name%22%3A%22Humming%22%7D) | Android | **Live** | one-click add; Obtainium updates straight from the GitHub release feed |
| [Komi Store](https://komistore.app/) | Android, Windows, macOS, Linux | **Auto** | indexed from the release platform topics and installers |
| [Homebrew tap](https://github.com/muhib-karim/homebrew-humming) | macOS | **Live** | `brew tap muhib-karim/humming && brew install --cask humming`; the tap syncs `Casks/humming.rb` hourly |
| [Scoop bucket](https://github.com/muhib-karim/scoop-humming) | Windows | **Live** | `scoop bucket add humming https://github.com/muhib-karim/scoop-humming` then `scoop install humming`; synced hourly |
| WinGet (`MuhibKarim.Humming`) | Windows | **Token-gated** | `stores.yml` submits a winget-pkgs PR on every final release once `WINGET_TOKEN` is set |
| Google Play | Android | **Token-gated** | `stores.yml` uploads the `.aab` on every final release once `PLAY_SERVICE_ACCOUNT_JSON` is set |
| F-Droid · IzzyOnDroid · Flathub · Snap · AUR · Chocolatey | Android / Linux / Windows | **Queued** | one-time enrollments; after acceptance every tag is built and published automatically |

## See it work

<a id="screenshots"></a>

### At your desk

Hold the shortcut to dictate into the app you're already using. Double-tap it to keep the mic open hands-free.

<a href="docs/screenshots/desktop_dictation.gif"><img src="docs/screenshots/desktop_dictation_preview.png" width="640" alt="Humming desktop Dictation view, with the microphone controls and a transcribed sentence"></a>

[Watch the desktop walkthrough (GIF)](docs/screenshots/desktop_dictation.gif)

### On your phone

On Android, dictate from the keyboard or switch back to the keys. On iPhone and iPad, dictate in the Humming app using Apple's on-device speech on supported devices and languages.

<a href="docs/screenshots/android_dictation.gif"><img src="docs/screenshots/emulator_voice_listening.png" width="134" alt="Android emulator capture: listening with the Humming keyboard open in a test field"></a>
<a href="docs/screenshots/ios_walkthrough.gif"><img src="docs/screenshots/ios_dictate.png" width="134" alt="Humming on iPhone: the Dictate screen with a sample transcript"></a>

[Android walkthrough (GIF)](docs/screenshots/android_dictation.gif) · [iPhone walkthrough (GIF)](docs/screenshots/ios_walkthrough.gif)

## Beyond dictation

- **Cleanup and vocabulary.** Remove spoken filler, apply custom words or turn speech into lists. [Try the text-only sandbox](https://muhib-karim.github.io/humming-keyboard/sandbox.html#demo).
- **Bangla phonetic typing on Android.** Type Bangla using Latin keys with Avro-style transliteration. [Read the user guide](docs/USER_GUIDE.md).
- **Meetings without a bot.** Capture your mic and system audio as separate tracks on Windows and Linux. [See the meeting notepad](docs/screenshots/desktop_meetings.png).
- **Local CLI and MCP.** Transcribe WAV files from your terminal or connect to Humming from your tools. [Read the desktop docs](desktop/README.md).

<a id="quickstart"></a>

## Privacy and source

Offline dictation processes audio on your device after setup. Model downloads and optional online features need a connection. Android’s optional online speech mode uses your device’s speech provider. [Privacy policy](play/PRIVACY_POLICY.md) · [Desktop network access](desktop/README.md#privacy-and-network-access)

[Architecture](docs/ARCHITECTURE.md) · [Benchmarks and methods](docs/BENCHMARKS.md) · [Release history](CHANGELOG.md) · [All docs](docs/README.md)

<a id="build-from-source"></a>

**Build or contribute:** [Android source](keyboard/) · [iOS source](ios/) · [Desktop source and build instructions](desktop/) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

<details>
<summary>Local build and test commands</summary>

```sh
git clone https://github.com/muhib-karim/humming-keyboard.git
cd humming-keyboard
(cd keyboard && sh gradlew :app:testDebugUnitTest :app:assembleDebug)  # Android: JDK 17, SDK 36
(cd core && cargo test --no-default-features --lib)
(cd rust/humming-core && cargo test --locked --lib)
(cd desktop && npm ci && npm run build && cd src-tauri && cargo test)
(cd ios/HummingCore && swift test)  # Swift core rules
python3 -m unittest discover -s scripts -p 'test_*.py'
```

</details>

Humming is licensed under [Apache-2.0](LICENSE). The Android keyboard builds on FlorisBoard and is not affiliated with it. See [NOTICE](NOTICE), [FlorisBoard attribution](keyboard/NOTICE-HUMMING.md) and [third-party licences](keyboard/LICENSES.md).
