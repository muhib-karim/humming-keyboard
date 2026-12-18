"""Headless security regressions for the native X11 test driver."""
import contextlib
import os
from pathlib import Path
import stat
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import native_delivery as driver


class XvfbProcess:
    def poll(self):
        return None


class DriverTests(unittest.TestCase):
    def test_cookie_is_random_private_and_wont_replace_existing_file(self):
        with tempfile.TemporaryDirectory() as root:
            a, b = Path(root) / "auth-a", Path(root) / "auth-b"
            driver.authority_file(a)
            driver.authority_file(b)
            self.assertEqual(stat.S_IMODE(a.stat().st_mode), 0o600)
            self.assertIn(b"MIT-MAGIC-COOKIE-1", a.read_bytes())
            self.assertNotEqual(a.read_bytes(), b.read_bytes())
            with self.assertRaises(FileExistsError):
                driver.authority_file(a)

    def test_only_display_from_owned_child_is_used(self):
        @contextlib.contextmanager
        def fake_child(args, *, env, pass_fds):
            self.assertNotIn("DISPLAY", env)
            self.assertNotIn("XAUTHORITY", env)
            self.assertNotIn("WAYLAND_DISPLAY", env)
            self.assertIn("-displayfd", args)
            self.assertEqual(args[args.index("-nolisten") + 1], "tcp")
            os.write(pass_fds[0], b"73\n")
            yield XvfbProcess()

        with tempfile.TemporaryDirectory() as root, patch.object(driver, "child", fake_child), \
             patch.dict(os.environ, DISPLAY=":999", XAUTHORITY="/unrelated", WAYLAND_DISPLAY="other"), \
             patch.object(driver, "command", return_value="") as handshake:
            with driver.owned_display(Path(root)) as env:
                self.assertEqual(env["DISPLAY"], ":73")
                self.assertEqual(env["XAUTHORITY"], str(Path(root) / "Xauthority"))
                self.assertNotIn("WAYLAND_DISPLAY", env)
            handshake.assert_called_once_with(["xprop", "-root"], env)

    def test_malformed_child_reply_never_reaches_display(self):
        @contextlib.contextmanager
        def fake_child(_args, *, env, pass_fds):
            os.write(pass_fds[0], b":73\n")
            yield XvfbProcess()

        with tempfile.TemporaryDirectory() as root, patch.object(driver, "child", fake_child), \
             patch.object(driver, "command") as handshake:
            with self.assertRaisesRegex(RuntimeError, "owned Xvfb failed to start"):
                with driver.owned_display(Path(root)):
                    self.fail("entered unsafe display")
            handshake.assert_not_called()

    def test_former_private_and_editor_flags_are_not_callable(self):
        for flag in ("--private", "--editor", "--command"):
            result = subprocess.run([sys.executable, driver.__file__, flag], capture_output=True, text=True, timeout=5)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("no arguments", result.stderr)


if __name__ == "__main__":
    unittest.main()
