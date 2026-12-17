#!/usr/bin/env python3
"""Validate the Pages mirror against the manifest from this exact release workflow."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

from scripts.assemble_release import FEED, FILES, PLATFORM_NAMES, sha256_file


def plan(directory, tag, expected_hash, allow_missing=None):
    if not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
        raise ValueError("the Pages mirror requires a final vX.Y.Z tag")
    manifest = (directory / "SHA256SUMS.txt").read_bytes()
    if hashlib.sha256(manifest).hexdigest() != expected_hash:
        raise ValueError("SHA256SUMS.txt differs from the assembled release")
    checksums = {}
    for line in manifest.decode("ascii").splitlines():
        match = re.fullmatch(r"([0-9a-f]{64})  ([A-Za-z0-9][A-Za-z0-9._-]*)", line)
        if not match or match[2] in checksums:
            raise ValueError("unsafe or duplicate release manifest entry")
        checksums[match[2]] = match[1]

    names = {key: template.format(V=tag[1:]) for key, _, _, template, _ in FILES}
    present = {key for key, name in names.items() if name in checksums}
    if allow_missing is not None:
        allowed = {name.strip().lower() for name in allow_missing.split(",") if name.strip()}
        if allowed - PLATFORM_NAMES.keys():
            raise ValueError("unknown RELEASE_ALLOW_MISSING platform")
        missing = {platform for key, platform in (("apk", "android"), ("app", "macos"),
                   ("nsis", "windows"), ("appimage", "linux")) if key not in present} - allowed
        if missing:
            raise ValueError("would remove update platforms without explicit permission: " + ", ".join(sorted(missing)))
    expected = set()
    for keys in ({"apk", "aab"}, {"dmg", "app"}, {"nsis", "msi"}, {"appimage", "deb"}):
        if present & keys and not keys <= present:
            raise ValueError("incomplete platform in release manifest: " + ", ".join(sorted(keys)))
    if "apk" in present:
        expected.update(("android.json", names["apk"]))
    platform_keys = {
        "app": ("darwin-aarch64", "darwin-x86_64", "darwin-aarch64-app", "darwin-x86_64-app"),
        "nsis": ("windows-x86_64", "windows-x86_64-nsis"),
        "msi": ("windows-x86_64-msi",),
        "appimage": ("linux-x86_64", "linux-x86_64-appimage"),
    }
    platforms = {p: names[key] for key, aliases in platform_keys.items() if key in present for p in aliases}
    if platforms:
        expected.add("latest.json")
        expected.update(platforms.values())
        expected.update(name + ".sig" for name in platforms.values())
        if "dmg" in present:
            expected.add(names["dmg"])
    if not expected or expected - checksums.keys() or (checksums.keys() & {"latest.json", "android.json"}) - expected:
        raise ValueError("required update feed or mirror asset missing from release manifest")
    return checksums, expected, platforms


def verify(directory, tag, checksums, expected, platforms):
    files = {p.name for p in directory.iterdir() if p.is_file() and not p.is_symlink()}
    if files != expected | {"SHA256SUMS.txt"}:
        raise ValueError(f"missing mirror file(s): {sorted(expected - files)}; unexpected: {sorted(files - expected - {'SHA256SUMS.txt'})}")
    for name in sorted(expected):
        if sha256_file(directory / name) != checksums[name]:
            raise ValueError(f"hash mismatch for mirrored {name}")

    apk = ""
    if "android.json" in expected:
        feed = json.loads((directory / "android.json").read_bytes())
        apk = f"Humming-{tag[1:]}.apk"
        if (feed.get("versionName") != tag[1:] or type(feed.get("versionCode")) is not int
                or feed["versionCode"] <= 0 or feed.get("apk") != apk or feed.get("sha256") != checksums[apk]):
            raise ValueError("Android feed does not identify the verified release APK")
    if platforms:
        feed = json.loads((directory / "latest.json").read_bytes())
        if feed.get("version") != tag[1:] or set(feed.get("platforms", {})) != platforms.keys():
            raise ValueError("desktop feed version or platform set differs from the release")
        for key, name in platforms.items():
            entry = feed["platforms"][key]
            sig = (directory / (name + ".sig")).read_text(encoding="utf-8").strip()
            if entry.get("url") != FEED + name or not sig or entry.get("signature") != sig:
                raise ValueError(f"desktop feed reference/signature differs for {key}")
    return apk


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("assets", "verify"))
    parser.add_argument("directory", type=Path)
    parser.add_argument("tag")
    parser.add_argument("manifest_sha256")
    parser.add_argument("--allow-missing", help="require every update platform except this configured list")
    args = parser.parse_args()
    try:
        checksums, expected, platforms = plan(args.directory, args.tag, args.manifest_sha256, args.allow_missing)
        if args.mode == "assets":
            print("\n".join(sorted(expected)))
        else:
            print(verify(args.directory, args.tag, checksums, expected, platforms))
    except (OSError, ValueError, AttributeError, TypeError, KeyError) as exc:
        print(f"Pages release mirror not verified: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
