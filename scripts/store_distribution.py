#!/usr/bin/env python3
"""Store distribution metadata for Humming releases.

One source of truth for the store channels that consume a GitHub release:

  python3 scripts/store_distribution.py obtainium-link
  python3 scripts/store_distribution.py obtainium-json [out]
  python3 scripts/store_distribution.py altstore-link
  python3 scripts/store_distribution.py sidestore-link
  python3 scripts/store_distribution.py altstore-json <version> --build <n> --ipa <name> --size <bytes> --sha256 <hex> --date <iso> [--notes <text>] [--out <path>]
  python3 scripts/store_distribution.py winget <version> --sha256 <hex> --date <YYYY-MM-DD> --out <dir>

The Obtainium link opens the official Obtainium redirect page with the app config encoded, so one tap
adds Humming to Obtainium; from then on Obtainium updates it from the GitHub release feed. The WinGet
manifests use the NSIS setup executable from the same release (the MSI stays available for direct
downloads).
"""
import argparse
import json
import re
from pathlib import Path
import sys
import urllib.parse

REPOSITORY = "muhib-karim/humming-keyboard"
REPOSITORY_URL = "https://github.com/" + REPOSITORY
PACKAGE_ID = "com.humming.keyboard"
APP_NAME = "Humming"
AUTHOR = "Muhib Karim"
WEBSITE = "https://muhib-karim.github.io/humming-keyboard/"
IOS_BUNDLE_ID = "com.humming.ios"
IOS_MIN_OS = "16.0"
ALTSTORE_SOURCE_ID = "com.humming.ios.source"
ALTSTORE_SOURCE_URL = WEBSITE + "updates/altstore.json"
WINGET_IDENTIFIER = "MuhibKarim.Humming"
WINGET_SCHEMA = "1.28.0"
OBTAINIUM_REDIRECT = "https://apps.obtainium.imranr.dev/redirect.html"

SHORT_DESCRIPTION = "Offline voice typing for your phone and desktop."
LONG_DESCRIPTION = (
    "Humming turns speech into text on your own device. Hold the desktop shortcut or tap the Android "
    "keyboard mic, talk, and see your words typed into the app you are already using. Speech models run "
    "locally with sherpa-onnx, so dictation works offline. Free and open source (Apache-2.0), built on "
    "FlorisBoard for Android."
)
TAGS = ["dictation", "keyboard", "offline", "speech-to-text", "tauri", "voice-typing"]

_SHA256 = re.compile(r"^[0-9a-fA-F]{64}$")
_VERSION = re.compile(r"^\d+\.\d+\.\d+$")
_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_ISO_DATE = re.compile(r"^\d{4}-\d{2}-\d{2}(?:T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2}))?$")


def obtainium_config():
    """The app config Obtainium imports (stable GitHub releases only)."""
    return {
        "id": PACKAGE_ID,
        "url": REPOSITORY_URL,
        "author": AUTHOR,
        "name": APP_NAME,
    }


def obtainium_redirect_url():
    """One-click add-to-Obtainium URL, using the official redirect page."""
    payload = json.dumps(obtainium_config(), separators=(",", ":"), ensure_ascii=False)
    return OBTAINIUM_REDIRECT + "?r=obtainium://app/" + urllib.parse.quote(payload, safe="")


def obtainium_directory_entry():
    """Entry for the crowdsourced apps.obtainium.imranr.dev directory (PR when the repo qualifies)."""
    return {
        "config": obtainium_config(),
        "icon": "https://raw.githubusercontent.com/" + REPOSITORY + "/main/play/graphics/icon-512.png",
        "categories": ["keyboard", "utilities"],
        "description": {"en": SHORT_DESCRIPTION + " " + LONG_DESCRIPTION},
    }


def download_url(version, filename):
    return f"https://github.com/{REPOSITORY}/releases/download/v{version}/{filename}"


def altstore_add_url():
    """One-tap add URL for AltStore Classic."""
    return "altstore://source?url=" + urllib.parse.quote(ALTSTORE_SOURCE_URL, safe="")


def sidestore_add_url():
    """One-tap add URL for SideStore."""
    return "sidestore://source?url=" + urllib.parse.quote(ALTSTORE_SOURCE_URL, safe="")


def altstore_source(version, build_version, ipa_name, ipa_size, ipa_sha256, release_date, notes=""):
    """AltStore Classic / SideStore v2 compliant source JSON dict for Humming iOS."""
    if not _VERSION.match(version):
        raise ValueError(f"not a Humming release version: {version}")
    sha256 = ipa_sha256.removeprefix("sha256:").lower()
    if not _SHA256.match(sha256):
        raise ValueError(f"not a sha256 hex digest: {ipa_sha256}")
    size = int(ipa_size)
    if size <= 0:
        raise ValueError(f"IPA size must be positive: {ipa_size}")
    if not _ISO_DATE.match(release_date):
        raise ValueError(f"not an ISO-8601 date: {release_date}")
    if not ipa_name or "/" in ipa_name or "\\" in ipa_name:
        raise ValueError(f"invalid IPA filename: {ipa_name}")
    build_str = str(build_version).strip()
    if not build_str:
        raise ValueError("build_version must not be empty")
    desc = (notes or f"Humming {version}").strip()[:2000]
    return {
        "name": APP_NAME,
        "identifier": ALTSTORE_SOURCE_ID,
        "subtitle": SHORT_DESCRIPTION,
        "description": LONG_DESCRIPTION,
        "iconURL": WEBSITE + "icon-512.png",
        "headerURL": WEBSITE + "img/banner.png",
        "website": WEBSITE,
        "tintColor": "#B8385C",
        "sourceURL": ALTSTORE_SOURCE_URL,
        "apps": [
            {
                "name": APP_NAME,
                "bundleIdentifier": IOS_BUNDLE_ID,
                "developerName": AUTHOR,
                "subtitle": "Offline voice typing with Apple on-device speech.",
                "localizedDescription": LONG_DESCRIPTION,
                "iconURL": WEBSITE + "icon-512.png",
                "tintColor": "#B8385C",
                "screenshotURLs": [
                    WEBSITE + "img/ios_dictate.png",
                    WEBSITE + "img/ios_dictate_dark.png",
                    WEBSITE + "img/ios_keyboard.png",
                    WEBSITE + "img/ios_settings.png",
                ],
                "versions": [
                    {
                        "version": version,
                        "buildVersion": build_str,
                        "date": release_date,
                        "localizedDescription": desc,
                        "downloadURL": download_url(version, ipa_name),
                        "size": size,
                        "sha256": sha256,
                        "minOSVersion": IOS_MIN_OS,
                    }
                ],
                "appPermissions": {
                    "entitlements": ["com.apple.security.application-groups"],
                    "privacy": {
                        "NSMicrophoneUsageDescription": (
                            "Humming listens while you dictate. Your voice is recognised on this iPhone and never leaves it."
                        ),
                        "NSSpeechRecognitionUsageDescription": (
                            "Humming turns your speech into text with on-device recognition only."
                        ),
                    },
                },
            }
        ],
        "news": [],
    }


def winget_manifests(version, exe_sha256, release_date):
    """The three WinGet manifest files for MuhibKarim.Humming (x64 NSIS setup, per-user scope)."""
    if not _VERSION.match(version):
        raise ValueError(f"not a Humming release version: {version}")
    sha256 = exe_sha256.removeprefix("sha256:").upper()
    if not _SHA256.match(sha256):
        raise ValueError(f"not a sha256 hex digest: {exe_sha256}")
    if not _DATE.match(release_date):
        raise ValueError(f"not a YYYY-MM-DD date: {release_date}")
    exe = f"Humming_{version}_x64-setup.exe"
    schema = f"https://aka.ms/winget-manifest"
    notes_url = f"https://github.com/{REPOSITORY}/releases/tag/v{version}"
    version_yaml = "\n".join([
        f"# yaml-language-server: $schema={schema}.version.{WINGET_SCHEMA}.schema.json",
        "",
        f"PackageIdentifier: {WINGET_IDENTIFIER}",
        f"PackageVersion: {version}",
        "DefaultLocale: en-US",
        "ManifestType: version",
        f"ManifestVersion: {WINGET_SCHEMA}",
        "",
    ])
    installer_yaml = "\n".join([
        f"# yaml-language-server: $schema={schema}.installer.{WINGET_SCHEMA}.schema.json",
        "",
        f"PackageIdentifier: {WINGET_IDENTIFIER}",
        f"PackageVersion: {version}",
        "UpgradeBehavior: install",
        f"ReleaseDate: {release_date}",
        "Installers:",
        "- Architecture: x64",
        "  InstallerType: nullsoft",
        "  Scope: user",
        f"  InstallerUrl: {download_url(version, exe)}",
        f"  InstallerSha256: {sha256}",
        f"  ProductCode: {APP_NAME}",
        "  InstallationMetadata:",
        "    DefaultInstallLocation: '%LocalAppData%\\Humming'",
        "ManifestType: installer",
        f"ManifestVersion: {WINGET_SCHEMA}",
        "",
    ])
    locale_yaml = "\n".join([
        f"# yaml-language-server: $schema={schema}.defaultLocale.{WINGET_SCHEMA}.schema.json",
        "",
        f"PackageIdentifier: {WINGET_IDENTIFIER}",
        f"PackageVersion: {version}",
        "PackageLocale: en-US",
        f"Publisher: {AUTHOR}",
        "PublisherUrl: https://github.com/muhib-karim",
        f"PublisherSupportUrl: https://github.com/{REPOSITORY}/issues",
        f"PackageName: {APP_NAME}",
        f"PackageUrl: {WEBSITE}",
        "License: Apache-2.0",
        f"LicenseUrl: https://github.com/{REPOSITORY}/blob/main/LICENSE",
        f"ShortDescription: {SHORT_DESCRIPTION}",
        "Description: |-",
        f"  {LONG_DESCRIPTION}",
        f"Moniker: {APP_NAME.lower()}",
        "Tags:",
        *[f"- {tag}" for tag in TAGS],
        f"ReleaseNotesUrl: {notes_url}",
        "ManifestType: defaultLocale",
        f"ManifestVersion: {WINGET_SCHEMA}",
        "",
    ])
    return {
        f"{WINGET_IDENTIFIER}.yaml": version_yaml,
        f"{WINGET_IDENTIFIER}.installer.yaml": installer_yaml,
        f"{WINGET_IDENTIFIER}.locale.en-US.yaml": locale_yaml,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("obtainium-link", help="print the one-click Obtainium redirect URL")
    json_parser = sub.add_parser("obtainium-json", help="print the Obtainium directory entry JSON")
    json_parser.add_argument("out", nargs="?", type=Path, help="write to this file instead of stdout")
    sub.add_parser("altstore-link", help="print the one-tap AltStore source URL")
    sub.add_parser("sidestore-link", help="print the one-tap SideStore source URL")
    altstore = sub.add_parser("altstore-json", help="write the AltStore / SideStore source JSON")
    altstore.add_argument("version")
    altstore.add_argument("--build", required=True, help="iOS CURRENT_PROJECT_VERSION build number")
    altstore.add_argument("--ipa", required=True, help="release IPA filename")
    altstore.add_argument("--size", required=True, type=int, help="IPA size in bytes")
    altstore.add_argument("--sha256", required=True, help="SHA-256 hex digest of the IPA")
    altstore.add_argument("--date", required=True, help="release date (YYYY-MM-DD or ISO-8601 UTC)")
    altstore.add_argument("--notes", default="", help="release notes text")
    altstore.add_argument("--out", type=Path, help="write to this file instead of stdout")
    winget = sub.add_parser("winget", help="write the WinGet manifest files")
    winget.add_argument("version")
    winget.add_argument("--sha256", required=True, help="SHA-256 of Humming_<version>_x64-setup.exe")
    winget.add_argument("--date", required=True, help="release date, YYYY-MM-DD")
    winget.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    if args.command == "obtainium-link":
        print(obtainium_redirect_url())
    elif args.command == "obtainium-json":
        text = json.dumps(obtainium_directory_entry(), indent=4, ensure_ascii=False) + "\n"
        if args.out:
            args.out.parent.mkdir(parents=True, exist_ok=True)
            args.out.write_text(text, encoding="utf-8")
        else:
            sys.stdout.write(text)
    elif args.command == "altstore-link":
        print(altstore_add_url())
    elif args.command == "sidestore-link":
        print(sidestore_add_url())
    elif args.command == "altstore-json":
        data = altstore_source(args.version, args.build, args.ipa, args.size, args.sha256, args.date, args.notes)
        text = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
        if args.out:
            args.out.parent.mkdir(parents=True, exist_ok=True)
            args.out.write_text(text, encoding="utf-8")
        else:
            sys.stdout.write(text)
    elif args.command == "winget":
        for name, text in winget_manifests(args.version, args.sha256, args.date).items():
            args.out.mkdir(parents=True, exist_ok=True)
            (args.out / name).write_text(text, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
