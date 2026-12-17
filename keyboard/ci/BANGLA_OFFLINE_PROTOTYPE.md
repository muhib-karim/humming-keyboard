# Android offline Bangla prototype

This opt-in Android instrumentation test does not change the keyboard, enable a model in any APK,
or add a network call. It uses the sherpa-onnx 1.13.8 Android AAR already pinned by the app,
with a real 16 kHz Bangla WAV from the model archive instead of a microphone.
Sherpa calls the API `OnlineRecognizer` because it processes chunks, not because it needs Internet.
The test rejects missing or corrupt input before loading JNI, checks airplane mode and the absence
of Internet-capable Android networks, checks for Bengali-script letters, and passes the unmodified
transcript to the existing single-commit logic through a fake editor. No speech or transcript is logged.

## Run the opt-in gate

1. Obtain the
   [pinned sherpa-onnx Bangla model archive](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09.tar.bz2)
   on the host (87,289,525 bytes). Archive SHA-256:
   `1bc89d81ee33ba7ddef8454736aeeb55e3cc1593274272485c6da342202b4b18`.
   The script also checks the extracted files individually. Do not commit these assets to the app.
2. Build and install the fresh debug app and its matching debug instrumentation APK.
   From the repository root:
   `(cd keyboard && ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest)`
   then install both APKs with `adb install -r <apk-path>` (under
   `keyboard/app/build/outputs/apk/debug` and `keyboard/app/build/outputs/apk/androidTest/debug`).
   Use an x86_64 emulator or an arm64 test phone connected over USB, not Wi-Fi.
3. On that test device, turn airplane mode on and Wi-Fi off. Disconnect Ethernet or any other
   Internet route. If more than one device is attached, select the intended adb serial with
   `ANDROID_SERIAL`. With the device offline, run:
   `bash keyboard/ci/bangla_offline_prototype.sh /path/to/archive.tar.bz2`.
   It must report **2 passing tests**. The `HUMMING` log tag records load/decode time and process PSS.
   The host may use `--verify-only` to verify the archive without adb. The script never toggles
   device networking or alters the installed stable app. After testing, remove only the staged test files:
   `adb shell run-as com.humming.keyboard.debug rm -r files/ci/bangla-prototype`.

The model is from [Alpha Cephei's Apache-2.0 Vosk Bengali model card](https://huggingface.co/alphacep/vosk-model-small-streaming-bn)
and the [sherpa conversion](https://k2-fsa.github.io/sherpa/onnx/pretrained_models/online-transducer/zipformer-transducer-models.html#sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09-bengali).
This gate uses the upstream sample locally, not as an app asset. Before redistributing
anything, preserve the upstream README, attribution, Apache-2.0 license and any applicable notices.

The test proves native fixture decoding only where it runs. It is not an accuracy benchmark,
a live microphone test, an editor interoperability test, or a full network traffic audit.
Before offering Bangla in a shipping APK, test actual arm64 microphones and low-memory devices,
standard and regional Bangla as well as code-switching, and capture clean no-fallback offline
sessions through the IME. Use representative reference transcripts and report word and grapheme error rates.

## Optional pull-request emulator job

Changes to this prototype can run `android-bangla-prototype` on a same-repository pull request,
without dispatching or publishing from the default branch. It builds only the debug app and test APKs
on a disposable API 34 AOSP x86_64 Android emulator. The host fetches and verifies the upstream
FP32 archive before inference. On the emulator, the job requires root on the AOSP debug image,
installs IPv4 and IPv6 output-blocking rules for both app/test UIDs, enables airplane mode,
and disables Wi-Fi and mobile data. It checks both rule sets before and after inference.
The instrumentation also checks for no Internet-capable Android networks. Missing prerequisites fail
the experiment, never fall back to a connected run, and do not block a release.
The artifact contains logs and measurements, never model files, APKs, audio, or transcripts.

This job does not cover arm64. Use the USB test above on an arm64 phone as a separate check;
passing a hosted x86_64 run says nothing about real microphone capture or arm64 device latency.
