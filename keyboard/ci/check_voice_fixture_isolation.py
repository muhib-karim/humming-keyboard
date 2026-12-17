#!/usr/bin/env python3
"""Fail if a production/similar Android artifact includes the debug voice fixture."""

import argparse
import re
from pathlib import Path
from zipfile import ZipFile

APK_DEX = re.compile(r"classes(?:[0-9]+)?\.dex")
AAB_DEX = re.compile(r"[^/]+/dex/classes(?:[0-9]+)?\.dex")
AAB_MANIFEST = re.compile(r"[^/]+/manifest/AndroidManifest\.xml")
FORBIDDEN = (
    "Lcom/humming/keyboard/TestAudio;",
    "VoiceFixtureEditorActivity",
    "VoiceEditorIntegrationTest",
    "humming-debug-voice-fixture",
)


def check(artifact: Path) -> None:
    with ZipFile(artifact) as package:
        names = package.namelist()
        if artifact.suffix == ".apk":
            dex = [name for name in names if APK_DEX.fullmatch(name)]
            manifests = [name for name in names if name == "AndroidManifest.xml"]
        elif artifact.suffix == ".aab":
            dex = [name for name in names if AAB_DEX.fullmatch(name)]
            manifests = [name for name in names if AAB_MANIFEST.fullmatch(name)]
        else:
            raise ValueError(f"{artifact}: expected an APK or AAB")
        if not dex or not manifests:
            raise ValueError(f"{artifact}: missing DEX or manifest; cannot establish fixture isolation")
        for entry in dex + manifests:
            data = package.read(entry)
            for marker in FORBIDDEN:
                if marker.encode() in data or marker.encode("utf-16-le") in data:
                    raise ValueError(f"{artifact}: debug voice fixture marker {marker} in {entry}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", nargs="+", type=Path)
    for artifact in parser.parse_args().artifacts:
        check(artifact)
        print(f"{artifact}: no debug voice fixture code or editor activity found")


if __name__ == "__main__":
    main()
