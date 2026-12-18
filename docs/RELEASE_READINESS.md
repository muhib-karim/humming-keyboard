# Release readiness

**Status: CI passed for an earlier draft, not a production sign-off.** The evidence below is for [PR #43](https://github.com/muhib-karim/humming-keyboard/pull/43) at head `c17be887` (PR merge checkout `d5093c7`).
Do not carry this evidence forward to a new head without rerunning the relevant jobs.

## Verified on that draft

| Platform | Evidence | Not verified by that run |
| --- | --- | --- |
| Android | [API 34 Pixel 6 emulator](https://github.com/muhib-karim/humming-keyboard/actions/runs/50043178175): 8 instrumented tests passed (model load, injected WAV and silence, onboarding, editor and typing checks). [Signed APK/AAB](https://github.com/muhib-karim/humming-keyboard/actions/runs/50043178187): upload certificate and signatures verified. | ARM64 handset install/upgrade, permission prompts (permissions were pregranted), real mic/Bluetooth and live editor insertion. |
| iOS/iPadOS | [iPhone 17 Pro simulator, iOS 26.2](https://github.com/muhib-karim/humming-keyboard/actions/runs/50043178288/job/154270980723): 69 tests passed, app and extension built, demo screenshots generated, unsigned device IPA packaged. | Signed install on iPhone/iPad, real offline speech, App Group handoff and VoiceOver. |
| Linux, Windows, macOS | [Platform CI](https://github.com/muhib-karim/humming-keyboard/actions/runs/50043178288): Linux x64, Windows x64 and macOS universal builds passed. Linux also decoded an audio fixture and ran desktop/core tests. | Clean native installs, live mic, system-wide shortcut and insertion, Windows publisher trust, macOS notarization and updater install. |
| Website and shared tooling | [Quality CI](https://github.com/muhib-karim/humming-keyboard/actions/runs/50043178288): website assembly and script tests, Android static checks, Rust native/C ABI tests and Wasm build passed. | Published site or release. |

## Before approving the next release candidate

- [ ] At the candidate SHA, require Android unit/build/lint, signed APK/AAB and emulator jobs; iOS core,
  simulator app/extension and UI smoke jobs; Linux, Windows and macOS desktop jobs; Rust/Wasm and site
  checks. Confirm the job actually ran rather than skipped, and record the run links and tested SHA.
- [ ] Complete [device dictation checks](DEVICE_CHECKS.md) using the actual candidate on a clean test profile.
  Test cold start and three stop/restart cycles; record OS, CPU, artifact hash and result. Use test speech
  and an unsent note. Check light/dark, large text, reduced motion and assistive navigation.
- [ ] On **ARM64 Android**, verify the signed APK installs and upgrades from the current sideload release
  without losing settings. Deny/regrant the mic, download the model once, then dictate in airplane mode.
  Confirm one insertion on stop and no insertion or text loss when canceling after switching fields.
- [ ] On **iPhone and iPad**, install a correctly signed build using TestFlight or registered devices.
  Verify denied and restored mic/speech permissions, offline app dictation, one insertion through the
  installed keyboard, and the clipboard fallback where App Group sharing is unavailable.
- [ ] On **Windows x64** (setup EXE and MSI), **macOS** (DMG on Apple silicon and Intel if advertised) and
  **Linux x64** (AppImage and DEB; record X11 or Wayland), fresh-install and launch. Use a real mic;
  run the app's test box and then its global shortcut into another editor. Record unsupported
  permissions or shortcuts instead of passing them. Upgrade from the previous shipped package and
  confirm settings survive. For self-updating formats, verify a signed update in an isolated test feed
  and that a bad signature is rejected. Test DEB upgrades manually.
- [ ] Assemble the candidate assets and check each SHA-256 and the desktop updater signatures using
  [the release tooling](RELEASING.md#4-release-assets). Test the download links and feed from staging.
  Do not push a release tag just to test CI: [the tag workflow](../.github/workflows/release.yml) publishes,
  and final tags can update the live site and feed. Keep production publication a separate decision.

## Signing and accounts to confirm

- **Android:** Keep the existing upload/sideload key and pinned certificate. CI used it successfully at
  `c17be887`; verify the same certificate again on the candidate. Keep an offline backup. For optional
  Google Play distribution, confirm a Play Console developer account, the `com.humming.keyboard`
  app entry and Play App Signing enrollment. Use the Play AAB (no self-updater), verify the Play signing
  certificate and update compatibility, then test the internal track. See [Android signing](RELEASE_SIGNING.md#android-keyboard-keyboard).
- **iOS:** A maintainer needs an active Apple Developer Program team and App Store Connect access.
  Select the same team for the app and keyboard extension, confirm the matching bundle IDs and
  `group.com.humming.ios` entitlement in both targets and profiles, and create or verify the matching app
  record before archiving for TestFlight. See [Apple distribution setup](https://developer.apple.com/documentation/xcode/preparing-your-app-for-distribution) and [App Groups](https://developer.apple.com/documentation/xcode/configuring-app-groups).
- **macOS:** The current ad-hoc build is not notarized. For direct distribution, configure a
  **Developer ID Application** identity, hardened runtime and an authenticated notarization path in the
  macOS build. Submit with `notarytool`, staple and validate the ticket, and verify the installed app on a
  clean Mac with Gatekeeper enabled. See [Apple notarization](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution/).
- **Windows:** The current installers do not have Windows publisher signing. Decide the distribution
  channel and configure a trusted Authenticode signing provider, such as Microsoft Artifact Signing
  Public Trust if eligible. Sign and timestamp the final EXE/MSI, verify with `signtool verify /pa`,
  and check the first-run experience on a clean Windows machine. Do not promise instant SmartScreen
  reputation. See [Microsoft signing options](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options).
- **All desktop updates:** Retain the current Tauri updater key. OS publisher signing and updater signing
  are separate; verify updater signatures against the final binaries after OS signing. See
  [release signing](RELEASE_SIGNING.md#desktop-self-update-signing-16).

Account holders should configure credentials directly in their provider or in a restricted [GitHub Actions
environment](https://docs.github.com/en/actions/concepts/workflows-and-actions/deployment-environments).
Keep signing material and passwords out of commits, artifacts, logs and chat. Document only the channel,
account or team role needed, and verification evidence.
