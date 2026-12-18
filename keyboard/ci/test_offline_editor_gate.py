"""Host-only checks of the exact watchdog entry point; never uses an actual Android device."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

GATE = Path(__file__).with_name("offline_editor_gate.sh")
FIRST = "localAudioReachesOnlyOriginalEditorExactlyOnce"
SECOND = "switchedEditorNeedsExplicitInsertAndProtectedEditorCannotRecover"

ADB = """#!/bin/bash
echo "$*" >> "$CALLS"
case "$1 $2 $3" in
  'shell getprop ro.kernel.qemu') echo "${QEMU:-1}";;
  'shell am instrument')
    for arg in "$@"; do [[ "$arg" == *"#"* ]] && spec=$arg; done
    method=${spec#*#}
    cls=${spec%#*}
    if [[ "$method" == "$FIRST_CASE" ]]; then
      case "$SCENARIO" in
        hung) exec sleep 10;;
        wrong) method=notTheRightCase;;
        skipped) code=-3;;
        crashed) echo 'INSTRUMENTATION_FAILED: Process crashed.'; exit 1;;
        aborted) echo 'INSTRUMENTATION_ABORTED: runner aborted';;
      esac
    fi
    printf 'INSTRUMENTATION_STATUS: class=%s\r\nINSTRUMENTATION_STATUS: test=%s\r\n' "$cls" "$method"
    printf 'INSTRUMENTATION_STATUS_CODE: %s\r\nOK (1 test)\r\n' "${code:-0}"
    [[ "$method:$SCENARIO" == "$FIRST_CASE:partial" ]] || echo 'INSTRUMENTATION_CODE: -1'
    if [[ "$method:$SCENARIO" == "$FIRST_CASE:nonzero" ]]; then exit 1; fi
    ;;
  *) :;;
esac
"""

# Exercise GNU timeout and its actual return code without a four-minute test.
TIMEOUT = """#!/bin/bash
if [[ "$2" == 4m ]]; then set -- "$1" 0.20s "${@:3}"; fi
exec /usr/bin/timeout "$@"
"""


class EditorGateTest(unittest.TestCase):
    def run_gate(self, scenario, qemu=True):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            out = root / "out"
            calls = root / "calls.txt"
            for name, script in (("adb", ADB), ("timeout", TIMEOUT)):
                path = root / name
                path.write_text(script)
                path.chmod(0o755)
            env = dict(os.environ, PATH=tmp + os.pathsep + os.environ["PATH"],
                       QEMU="1" if qemu else "0", SCENARIO=scenario,
                       FIRST_CASE=FIRST, CALLS=str(calls))
            r = subprocess.run(["bash", str(GATE), str(out)], env=env,
                               capture_output=True, text=True, timeout=8)
            return r, calls.read_text(), sorted(p.name for p in out.glob("*"))

    def test_both_named_successes_required(self):
        r, calls, files = self.run_gate("ok")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(calls.count("shell am instrument"), 2)
        self.assertNotIn("force-stop", calls)
        self.assertIn("offline_editor.txt", files)

    def test_failures_and_timeout_never_masked_by_second_pass(self):
        for failure in ("hung", "wrong", "skipped", "crashed", "aborted", "partial", "nonzero"):
            with self.subTest(failure=failure):
                r, calls, files = self.run_gate(failure)
                self.assertNotEqual(r.returncode, 0, r.stdout + r.stderr)
                self.assertIn("PASS " + SECOND, r.stdout)
                self.assertIn("FAIL " + FIRST, r.stdout)
                if failure == "hung":
                    self.assertIn("exit 124", r.stdout)
                self.assertIn("shell am force-stop com.humming.keyboard.debug\n", calls)
                self.assertIn("offline_editor_" + FIRST + ".phases.txt", files)

    def test_refuses_non_emulator(self):
        r, calls, files = self.run_gate("ok", qemu=False)
        self.assertNotEqual(r.returncode, 0)
        self.assertNotIn("instrument", calls)
        self.assertNotIn("force-stop", calls)
        self.assertEqual(files, [])


if __name__ == "__main__":
    unittest.main()
