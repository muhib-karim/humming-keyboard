import hashlib
import json
from pathlib import Path
import os
import subprocess
import tempfile
import textwrap
import unittest

from scripts.verify_pages_mirror import plan, verify
from scripts.assemble_release import FEED


class PagesMirrorTest(unittest.TestCase):
    TAG = "v2.1.0"
    APK = "Humming-2.1.0.apk"
    APP = "Humming_2.1.0_amd64.AppImage"
    PLATFORMS = {"linux-x86_64", "linux-x86_64-appimage"}

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.site = Path(temp.name)

    @staticmethod
    def sha(data):
        return hashlib.sha256(data).hexdigest()

    def fixture(self, android=True, desktop=True, app_url=None, apk=None, version=None, signature="signed",
                remove_manifest_entry=None, android_hash=None):
        shipped, mirrored = {}, {}
        if android:
            apk_bytes = b"fake APK"
            shipped["Humming-2.1.0.aab"] = b"not mirrored"
            mirrored[self.APK] = apk_bytes
            mirrored["android.json"] = json.dumps({
                "versionName": version or "2.1.0", "versionCode": 2101,
                "apk": apk or self.APK, "sha256": android_hash or self.sha(apk_bytes),
            }).encode()
        if desktop:
            shipped["Humming_2.1.0_amd64.deb"] = b"not mirrored"
            mirrored[self.APP] = b"fake desktop bundle"
            mirrored[self.APP + ".sig"] = b"signed\n"
            mirrored["latest.json"] = json.dumps({
                "version": version or "2.1.0",
                "platforms": {p: {"signature": signature, "url": app_url or FEED + self.APP} for p in self.PLATFORMS},
            }).encode()
        shipped.update(mirrored)
        shipped["Humming_2.1.0_unsigned.ipa"] = b"not mirrored"
        if remove_manifest_entry:
            del shipped[remove_manifest_entry]
        manifest = "".join(f"{self.sha(v)}  {k}\n" for k, v in sorted(shipped.items())).encode()
        (self.site / "SHA256SUMS.txt").write_bytes(manifest)
        for name, contents in mirrored.items():
            (self.site / name).write_bytes(contents)
        return self.sha(manifest)

    def validate(self, digest, tag=TAG):
        return verify(self.site, tag, *plan(self.site, tag, digest))

    def test_exact_release_covers_both_feeds(self):
        self.assertEqual(self.validate(self.fixture()), self.APK)

    def test_expected_android_only(self):
        self.assertEqual(self.validate(self.fixture(desktop=False)), self.APK)

    def test_expected_desktop_only(self):
        self.assertEqual(self.validate(self.fixture(android=False)), "")

    def test_ios_only_never_deploys_empty_update_directory(self):
        with self.assertRaisesRegex(ValueError, "required update feed"):
            self.validate(self.fixture(android=False, desktop=False))

    def test_untrusted_manifest_or_prerelease_rejected(self):
        good = self.fixture()
        with self.assertRaisesRegex(ValueError, "differs from the assembled release"):
            self.validate("f" * 64)
        with self.assertRaisesRegex(ValueError, "requires a final"):
            self.validate(good, tag=self.TAG + "-rc1")

    def test_missing_manifest_entry_rejected(self):
        with self.assertRaisesRegex(ValueError, "required update feed or mirror asset"):
            self.validate(self.fixture(remove_manifest_entry=self.APP + ".sig"))

    def test_missing_download_or_corrupt_apk_rejected(self):
        digest = self.fixture()
        (self.site / self.APK).write_bytes(b"different bytes")
        with self.assertRaisesRegex(ValueError, "hash mismatch"):
            self.validate(digest)
        (self.site / self.APK).unlink()
        with self.assertRaisesRegex(ValueError, "missing mirror file"):
            self.validate(digest)

    def test_stale_feed_rejected_even_if_checksummed(self):
        with self.assertRaisesRegex(ValueError, "Android feed"):
            self.validate(self.fixture(version="2.0.0"))
        with self.assertRaisesRegex(ValueError, "desktop feed version"):
            digest = self.fixture(version="2.0.0", android=False)
            (self.site / "android.json").unlink()
            (self.site / self.APK).unlink()
            self.validate(digest)

    def test_feed_can_only_reference_its_exact_release_assets(self):
        for kw, error in (
            ({"app_url": "https://example.invalid/" + self.APP}, "desktop feed reference"),
            ({"signature": "unrelated signature"}, "desktop feed reference"),
            ({"apk": "../" + self.APK}, "Android feed"),
            ({"android_hash": "0" * 64}, "Android feed"),
        ):
            with self.subTest(kw=kw), self.assertRaisesRegex(ValueError, error):
                self.validate(self.fixture(**kw))

    def test_ordinary_publish_requires_missing_platforms_explicitly_allowed(self):
        digest = self.fixture()  # Android + Linux; macOS and Windows were not included.
        with self.assertRaisesRegex(ValueError, "without explicit permission: macos, windows"):
            plan(self.site, self.TAG, digest, "ios")
        self.assertEqual(verify(self.site, self.TAG, *plan(self.site, self.TAG, digest, "macos, windows")), self.APK)

    def test_fake_gh_ordinary_lookup_is_fail_closed(self):
        workflow = Path(__file__).resolve().parents[1] / ".github/workflows/pages.yml"
        step = workflow.read_text().split("      - name: Select and pin the final release\n", 1)[1].split("\n      - ", 1)[0]
        body = textwrap.dedent(step.split("        run: |\n", 1)[1])
        gh = r'''
gh() {
  case "$1:$2" in
    api:repos/testing/fake/releases/latest)
      if [ "$LOOKUP_FAIL" = 1 ]; then return 1; fi
      printf '%s\n' "$LATEST"
      ;;
    release:list)
      if [ "$HISTORY_FAIL" = 1 ]; then return 1; fi
      printf '%s\n' "$HISTORY"
      ;;
    *) return 71 ;;
  esac
}
'''
        env = dict(os.environ, GITHUB_EVENT_NAME="push", GITHUB_REF="refs/heads/main", GITHUB_REF_NAME="main",
                   GITHUB_REPOSITORY="testing/fake", RELEASE_TAG="", MANIFEST_SHA256="", GITHUB_OUTPUT=str(self.site / "output"),
                   LOOKUP_FAIL="0", HISTORY_FAIL="0", HISTORY="[]")
        digest = "a" * 64
        latest = {"tag_name": self.TAG, "draft": False, "prerelease": False,
                  "assets": [{"name": "SHA256SUMS.txt", "state": "uploaded", "digest": "sha256:" + digest}]}
        def dry(**overrides):
            return subprocess.run(["bash", "-c", gh + body], cwd=self.site,
                                  env=env | {"LATEST": json.dumps(latest)} | overrides, text=True, capture_output=True)
        success = dry()
        self.assertEqual(success.returncode, 0, success.stdout + success.stderr)
        self.assertEqual((self.site / "output").read_text(), f"tag={self.TAG}\nmanifest_sha256={digest}\n")

        for overrides, error in (
            ({"LOOKUP_FAIL": "1"}, "No published final release"),
            ({"LOOKUP_FAIL": "1", "HISTORY_FAIL": "1"}, "Could not verify the latest final release"),
            ({"LOOKUP_FAIL": "1", "HISTORY": '[{"tagName":"v2.1.0"}]'}, "Could not verify the latest final release"),
            ({"LATEST": json.dumps(latest | {"assets": []})}, ""),
        ):
            with self.subTest(overrides=overrides):
                (self.site / "output").unlink(missing_ok=True)
                failed = dry(**overrides)
                self.assertNotEqual(failed.returncode, 0)
                self.assertFalse((self.site / "output").exists())
                self.assertIn(error, failed.stdout)
