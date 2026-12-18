#!/usr/bin/env bash
# Run only the two native external-editor cases on the disposable CI emulator.
# Deadline applies to each separate runner, not to the entire test class: a wedged
# first case must fail and leave evidence without hiding the second case.
set -euo pipefail
out=${1:?usage: offline_editor_gate.sh OUTPUT_DIR}
pkg=com.humming.keyboard.debug
class=com.humming.keyboard.VoiceEditorIntegrationTest
runner=$pkg.test/androidx.test.runner.AndroidJUnitRunner
control() { timeout --kill-after=3s 15s adb "$@"; }
[[ "$(control shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || exit 1
# Caller already disabled networking. The native tests independently check no active network.
mkdir -p "$out"
: > "$out/offline_editor.txt"
status=0
for method in localAudioReachesOnlyOriginalEditorExactlyOnce switchedEditorNeedsExplicitInsertAndProtectedEditorCannotRecover; do
  prefix="$out/offline_editor_${method}"
  log="${prefix}.runner.txt"
  echo "offline_editor: starting $method (4-minute deadline)"
  rc=0
  timeout --kill-after=5s 4m adb shell am instrument -w -r \
    -e humming.editorFixture true -e class "$class#$method" "$runner" > "$log" 2>&1 || rc=$?
  cat "$log" >> "$out/offline_editor.txt"
  # An ignored test can still end with OK; require this named case to actually complete.
  if [[ "$rc" == 0 ]] && tr -d '\r' < "$log" | awk -v method="$method" -v cls="$class" '
    /^INSTRUMENTATION_STATUS: class=/ { c=substr($0,index($0,"=")+1) }
    /^INSTRUMENTATION_STATUS: test=/ { t=substr($0,index($0,"=")+1) }
    /^INSTRUMENTATION_STATUS_CODE:/ {
      if ($2 == "0" && c == cls && t == method) passes++
      else if ($2 < 0) bad=1
      c=""; t=""
    }
    /^OK \(1 test\)$/ { ok=1 }
    /^INSTRUMENTATION_CODE: -1$/ { finished=1 }
    /^FAILURES!!!|INSTRUMENTATION_(FAILED|ABORTED):/ { bad=1 }
    END { exit !(passes==1 && ok && finished && !bad) }'; then
    echo "offline_editor: PASS $method"
    continue
  fi
  status=1
  echo "offline_editor: FAIL $method (adb/timeout exit $rc); see ${log##*/}"
  tail -n 25 "$log"
  # Only fixed diagnostic markers from this androidTest fixture. No audio, editor
  # contents, broad logcat or screenshots from other apps are collected here.
  control logcat -d -s HummingEditorTest:I '*:S' | grep -F "case=$method " > "${prefix}.phases.txt" || true
  control shell dumpsys activity activities | grep -F 'VoiceFixtureEditorActivity' \
    | head -c 12000 > "${prefix}.activity.txt" || true
  # adb's host-side timeout doesn't necessarily stop on-device instrumentation.
  # In this emulator-only gate never kill a non-fixture/release package.
  control shell am force-stop "$pkg" || true
  control shell am force-stop "$pkg.test" || true
done
exit "$status"
