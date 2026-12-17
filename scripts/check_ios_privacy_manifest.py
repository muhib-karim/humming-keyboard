#!/usr/bin/env python3
"""Check Humming's declared privacy resources in a packaged IPA, not App Store compliance."""

import argparse
import plistlib
import sys
from xml.parsers.expat import ExpatError
from zipfile import BadZipFile, ZipFile

MANIFEST_PATHS = (
    "Payload/Humming.app/PrivacyInfo.xcprivacy",
    "Payload/Humming.app/PlugIns/HummingKeyboard.appex/PrivacyInfo.xcprivacy",
)
EXPECTED = {
    "NSPrivacyTracking": False,
    "NSPrivacyTrackingDomains": [],
    "NSPrivacyCollectedDataTypes": [],
    "NSPrivacyAccessedAPITypes": [{
        "NSPrivacyAccessedAPIType": "NSPrivacyAccessedAPICategoryUserDefaults",
        # SharedStore uses the App Group suite, with app-private defaults as fallback.
        "NSPrivacyAccessedAPITypeReasons": ["1C8F.1", "CA92.1"],
    }],
}


def verify_ipa(path):
    with ZipFile(path) as ipa:
        for name in MANIFEST_PATHS:
            entries = [entry for entry in ipa.infolist() if entry.filename == name]
            if len(entries) != 1 or entries[0].file_size > 64 * 1024:
                raise ValueError(f"{name}: expected exactly one bounded manifest")
            try:
                manifest = plistlib.loads(ipa.read(entries[0]))
            except (ExpatError, plistlib.InvalidFileException, ValueError) as exc:
                raise ValueError(f"{name}: invalid property list") from exc
            if manifest != EXPECTED or manifest["NSPrivacyTracking"] is not False:
                raise ValueError(f"{name}: privacy declarations differ from the audited declarations")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ipa")
    args = parser.parse_args(argv)
    try:
        verify_ipa(args.ipa)
    except (BadZipFile, OSError, RuntimeError, ValueError) as exc:
        print(f"iOS privacy manifests not verified: {exc}", file=sys.stderr)
        return 1
    print("Verified packaged privacy manifests for Humming and HummingKeyboard.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
