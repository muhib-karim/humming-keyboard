#!/usr/bin/env bash
# Humming 2.x: everything the CI emulator does (android-emulator.yml), from the repository root, with the APKs built:
#   bash keyboard/ci/emulator_run.sh <out dir>
# 1. ModelLoadBenchTest: downloads the Fast voice model through the app and times three loads (model_load.json).
# 2. VoicePipelineE2eTest: pushes a real 16 kHz speech WAV fixture to /data/local/tmp/humming/voice_fixture.wav
#    (bypassing -noaudio missing emulator mic hardware), verifies silence gate + Parakeet decode + cleanup, and
#    captures post-voice PSS memory (voice_e2e.json + meminfo_after_voice.txt).
# 3. ImeSmokeTest + HummingE2eTest: enables Humming, completes onboarding, navigates Privacy & Typing settings,
#    verifies Bangla phonetic & AutoCorrectUndo on ART, and exercises typing, Delete and the microphone dialog.
# 4. Cold start & idle PSS of the release-like "benchmark" build: one warmup launch, then ten `am start -W`
#    cold launches after force-stop (cold_start.txt + meminfo_idle.txt).
# Exits non-zero when a test fails; the measurements and screenshots are kept either way.
set -euo pipefail

OUT=${1:-emulator-out}
mkdir -p "$OUT"
APKS=keyboard/app/build/outputs/apk
PKG=com.humming.keyboard.debug
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
BENCH_PKG=com.humming.keyboard
LAUNCHER=$BENCH_PKG/dev.patrickgold.florisboard.SettingsLauncherAlias
COLD_RUNS=10
FIXTURE_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2"

adb wait-for-device
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell wm dismiss-keyguard || true
adb shell settings put secure anr_show_background 0 || true
adb shell mkdir -p /data/local/tmp/humming
adb shell getprop ro.build.fingerprint > "$OUT/device.txt"
echo "device: $(cat "$OUT/device.txt")"
adb install -r -g "$(ls $APKS/debug/*.apk | head -1)" > /dev/null
adb install -r -g "$(ls $APKS/androidTest/debug/*.apk | head -1)" > /dev/null
adb install -r -g "$(ls $APKS/benchmark/*.apk | head -1)" > /dev/null

# Prepare a real 16 kHz mono WAV fixture inside app-private filesDir/ci (avoids Android 14 SELinux blocks on /data/local/tmp).
valid_wav() {
  local wav=$1
  [ -s "$wav" ] || return 1
  local size
  size=$(wc -c < "$wav" | tr -d '[:space:]')
  [ "$size" -gt 44 ] || return 1
  local magic
  magic=$(dd if="$wav" bs=4 count=1 2>/dev/null || true)
  [ "$magic" = "RIFF" ]
}

if ! valid_wav "$OUT/voice_fixture.wav"; then
  rm -f "$OUT/voice_fixture.wav"
  for attempt in 1 2 3; do
    echo "voice_fixture: fetching archive (attempt $attempt/3)"
    rm -rf "$OUT/fixture_tmp"
    mkdir -p "$OUT/fixture_tmp"
    if curl -fsSL --retry 3 --retry-delay 5 --connect-timeout 20 --max-time 180 \
      -o "$OUT/fixture_tmp/model.tar.bz2" "$FIXTURE_URL" \
      && tar xjf "$OUT/fixture_tmp/model.tar.bz2" -C "$OUT/fixture_tmp" --wildcards '*/test_wavs/*'; then
      WAV=$(find "$OUT/fixture_tmp" -name '*.wav' | sort | head -1 || true)
      if [ -n "$WAV" ] && valid_wav "$WAV"; then
        cp "$WAV" "$OUT/voice_fixture.wav"
        rm -rf "$OUT/fixture_tmp"
        break
      fi
      echo "voice_fixture: extracted WAV missing or invalid on attempt $attempt" >&2
    else
      echo "voice_fixture: download/extract failed on attempt $attempt" >&2
    fi
    rm -rf "$OUT/fixture_tmp"
    [ "$attempt" -lt 3 ] && sleep 5
  done
fi
if ! valid_wav "$OUT/voice_fixture.wav"; then
  echo "failed to fetch or validate voice_fixture.wav from $FIXTURE_URL" >&2
  exit 1
fi
echo "voice_fixture: validated $(wc -c < "$OUT/voice_fixture.wav" | tr -d '[:space:]') bytes"
adb push "$OUT/voice_fixture.wav" /data/local/tmp/humming/voice_fixture.wav > /dev/null
adb shell "cat /data/local/tmp/humming/voice_fixture.wav | run-as $PKG sh -c 'mkdir -p files/ci && cat > files/ci/voice_fixture.wav'"
[ "$(adb shell "run-as $PKG test -s files/ci/voice_fixture.wav && echo ok" | tr -d '\r')" = ok ] || { echo "failed to stage voice_fixture.wav"; exit 1; }

instrument() { # name, am instrument arguments...
  local name=$1; shift
  local rc=0
  local -a run=(adb shell am instrument -w -r "$@" "$RUNNER")
  if [ -n "${INSTRUMENT_TIMEOUT:-}" ]; then
    run=(timeout --kill-after=5s "$INSTRUMENT_TIMEOUT" "${run[@]}")
  fi
  "${run[@]}" > "$OUT/$name.txt" 2>&1 || rc=$?
  local verdict
  verdict=$(grep '^OK (' "$OUT/$name.txt" | head -1 | tr -d '\r') || verdict=
  if [ "$rc" = 0 ] && [ -n "$verdict" ] && [ "$verdict" = "${INSTRUMENT_EXPECTED_OK:-$verdict}" ] \
    && ! grep -q 'FAILURES!!!' "$OUT/$name.txt"; then
    echo "$name: OK ($verdict)"
    return 0
  else
    echo "$name: FAILED (adb/timeout exit $rc; log: $OUT/$name.txt)"
    tail -n 30 "$OUT/$name.txt" || true
    return 1
  fi
}
private_file() { # path inside the debug app's files dir, destination (exec-out mixes in the device's stderr, so check first)
  if [ "$(adb shell "run-as $PKG test -s files/$1 && echo present" | tr -d '\r')" = present ]; then
    adb exec-out run-as "$PKG" cat "files/$1" > "$2"
  fi
}

status=0
instrument model_load -e humming.modelBench true -e class com.humming.keyboard.ModelLoadBenchTest || status=1
private_file ci/model_load.json "$OUT/model_load.json"

instrument voice_e2e -e humming.voiceE2e true -e class com.humming.keyboard.VoicePipelineE2eTest || status=1
private_file ci/voice_e2e.json "$OUT/voice_e2e.json"
adb shell dumpsys meminfo "$PKG" > "$OUT/meminfo_after_voice.txt" || true

instrument smoke -e class com.humming.keyboard.ImeSmokeTest || status=1
instrument humming_e2e -e class com.humming.keyboard.HummingE2eTest || status=1
INSTRUMENT_TIMEOUT=2m INSTRUMENT_EXPECTED_OK='OK (1 test)' instrument voice_recovery_semantics \
  -e class com.humming.keyboard.VoiceRecoveryActionSemanticsTest || status=1

# Revoking can terminate a running app, so reset permission between instrumentation invocations.
MIC_PERMISSION=android.permission.RECORD_AUDIO
adb shell pm revoke "$PKG" "$MIC_PERMISSION"
adb shell pm clear-permission-flags "$PKG" "$MIC_PERMISSION" user-set user-fixed
instrument mic_permission -e humming.micPermission true \
  -e class 'com.humming.keyboard.ImeSmokeTest#microphonePermissionCanBeDeniedThenGrantedFromTheKeyboard' || status=1
# The stage uses the real IME and Fast model; only the microphone is replaced with the staged public PCM.
# Refuse to switch networking on a physical/owned device if this emulator-only script is ever reused.
offline_editor() (
  control() { timeout --kill-after=3s 15s adb "$@"; }
  [ "$(control shell getprop ro.kernel.qemu | tr -d '\r')" = "1" ] || exit 1
  trap 'control shell cmd connectivity airplane-mode disable >/dev/null && control shell svc wifi enable && control shell svc data enable' EXIT
  control shell cmd connectivity airplane-mode enable || exit 1
  control shell svc wifi disable || exit 1
  control shell svc data disable || exit 1
  control shell settings get global airplane_mode_on | tr -d '\r' | grep -qx 1 || exit 1
  control shell pm grant "$PKG" "$MIC_PERMISSION" || exit 1
  bash keyboard/ci/offline_editor_gate.sh "$OUT" || exit 1
)
offline_editor || status=1
for case in localAudioReachesOnlyOriginalEditorExactlyOnce switchedEditorNeedsExplicitInsertAndProtectedEditorCannotRecover; do
  for suffix in txt xml png stack.txt; do
    evidence=offline_editor_${case}.${suffix}
    private_file "ci/$evidence" "$OUT/$evidence"
  done
done

private_file ci/failure_hierarchy.xml "$OUT/failure_hierarchy.xml"
adb pull /data/local/tmp/humming "$OUT/screens" > /dev/null || status=1

adb shell am start -W -n "$LAUNCHER" > /dev/null
sleep 5
adb shell dumpsys meminfo "$BENCH_PKG" > "$OUT/meminfo_idle.txt" || true
: > "$OUT/cold_start.txt"
for i in $(seq 1 "$COLD_RUNS"); do
  adb shell am force-stop "$BENCH_PKG"
  sleep 2
  adb shell am start -W -n "$LAUNCHER" >> "$OUT/cold_start.txt"
  sleep 3
done
echo "cold_start: recorded $COLD_RUNS runs in $OUT/cold_start.txt"
adb shell am force-stop "$BENCH_PKG"
adb logcat -d -s HUMMING:V > "$OUT/logcat-humming.txt" || true
exit $status
