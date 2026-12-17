"""Exercise the IPA manifest check without Xcode, downloads or a real IPA."""

from io import BytesIO
from pathlib import Path
import plistlib
import unittest
import warnings
from zipfile import ZipFile

from scripts import check_ios_privacy_manifest as privacy


class PackagedPrivacyTest(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[1] / "ios" / "Privacy"
        self.entries = [(name, (root / bundle / "PrivacyInfo.xcprivacy").read_bytes())
                        for name, bundle in zip(privacy.MANIFEST_PATHS, ("App", "Keyboard"))]

    def archive(self, entries):
        buffer = BytesIO()
        with ZipFile(buffer, "w") as ipa:
            for name, payload in entries:
                ipa.writestr(name, payload)
        buffer.seek(0)
        return buffer

    def test_both_real_source_manifests_at_the_packaged_paths(self):
        privacy.verify_ipa(self.archive(self.entries))

    def test_either_misplaced_manifest_fails(self):
        for i, (name, payload) in enumerate(self.entries):
            with self.subTest(name=name):
                entries = self.entries.copy()
                entries[i] = (name.replace("PrivacyInfo", "Resources/PrivacyInfo"), payload)
                with self.assertRaisesRegex(ValueError, "expected exactly one"):
                    privacy.verify_ipa(self.archive(entries))

    def test_invalid_reasons_and_invalid_plist_fail(self):
        name, _ = self.entries[1]
        changed = plistlib.loads(self.entries[1][1])
        changed["NSPrivacyAccessedAPITypes"][0]["NSPrivacyAccessedAPITypeReasons"] = ["CA92.1"]
        for payload in (plistlib.dumps(changed), b"not a plist"):
            with self.subTest(payload=payload[:8]):
                with self.assertRaises(ValueError):
                    privacy.verify_ipa(self.archive([self.entries[0], (name, payload)]))

    def test_duplicate_archive_entry_fails(self):
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with self.assertRaisesRegex(ValueError, "expected exactly one"):
                privacy.verify_ipa(self.archive([*self.entries, self.entries[1]]))


if __name__ == "__main__":
    unittest.main()
