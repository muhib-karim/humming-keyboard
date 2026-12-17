#!/usr/bin/env python3
"""Stage assembled Humming assets, verify GitHub's SHA-256s, then publish once."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time


class ReleaseError(RuntimeError):
    pass


def gh(*args, allow_missing=False):
    result = subprocess.run(["gh", *args], capture_output=True, text=True, check=False)
    if result.returncode:
        if allow_missing and result.stderr.strip() == "release not found":
            return None
        raise ReleaseError(f"gh {' '.join(args[:2])} failed: {result.stderr.strip()}")
    return result.stdout


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return "sha256:" + digest.hexdigest()


def stable_version(tag):
    match = re.fullmatch(r"v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", tag)
    if not match:
        raise ReleaseError(f"Unexpected stable release tag {tag!r}; expected vX.Y.Z")
    return tuple(map(int, match.groups()))


def require_new_stable_version(repo, tag):
    candidate = stable_version(tag)
    pages = json.loads(gh("api", f"repos/{repo}/releases?per_page=100", "--paginate", "--slurp"))
    if not isinstance(pages, list) or not pages or not all(isinstance(page, list) for page in pages):
        raise ReleaseError("Unable to verify the repository's published stable releases")
    published = []
    for page in pages:
        for release in page:
            if (not isinstance(release, dict) or type(release.get("draft")) is not bool
                    or type(release.get("prerelease")) is not bool or not isinstance(release.get("tag_name"), str)):
                raise ReleaseError("Unexpected release metadata; not publishing")
            if not release["draft"] and not release["prerelease"]:
                previous = release["tag_name"]
                published.append((stable_version(previous), previous))
    if published:
        previous_version, previous = max(published)
        if candidate <= previous_version:
            raise ReleaseError(f"{tag} does not advance the published stable version {previous}")


def publish(repo, tag, prerelease, directory, notes):
    tag_match = re.fullmatch(r"v\d+\.\d+\.\d+(?:-([0-9A-Za-z.-]+))?", tag)
    if not tag_match or bool(tag_match[1]) != prerelease:
        raise ReleaseError("The release tag and PRERELEASE output do not agree")
    if not notes.is_file():
        raise ReleaseError("Release notes are missing")
    files = {path.name: path.resolve() for path in sorted(directory.iterdir())}
    if "SHA256SUMS.txt" not in files or len(files) < 2:
        raise ReleaseError("Release assets or SHA256SUMS.txt are missing")
    expected = {name: sha256(path) for name, path in files.items()}

    def release(*args, **kwargs):
        return gh("release", *args, "--repo", repo, **kwargs)

    def status():
        response = release("view", tag, "--json", "apiUrl,isDraft,isPrerelease", allow_missing=True)
        return None if response is None else json.loads(response)

    def compare(state, require_all):
        # REST exposes asset digests even when the installed gh version does not export them.
        prefix = f"https://api.github.com/repos/{repo}/releases/"
        url = state["apiUrl"]
        if not url.startswith(prefix) or not url[len(prefix):].isdigit():
            raise ReleaseError("GitHub returned an unexpected release URL")
        assets = json.loads(gh("api", url.removeprefix("https://api.github.com/") + "/assets?per_page=100"))
        seen = set()
        for asset in assets:
            name = asset["name"]
            if name in seen or name not in expected:
                raise ReleaseError(f"{tag} has an unexpected or duplicate asset: {name}")
            if asset.get("state") != "uploaded" or asset.get("digest") != expected[name]:
                raise ReleaseError(f"{tag}/{name} is incomplete or differs from the assembled file")
            seen.add(name)
        missing = sorted(expected.keys() - seen)
        if require_all and missing:
            raise ReleaseError(f"{tag} is missing assets: {', '.join(missing)}")
        return missing

    state = status()
    if state is not None and not state["isDraft"]:
        # Never edit the notes, replace a download, or mark an older release latest on rerun.
        if state["isPrerelease"] != prerelease:
            raise ReleaseError(f"Published {tag} does not match the expected release type")
        compare(state, require_all=True)
        print(f"{tag} is already published with the expected assets; left unchanged.")
        return

    if not prerelease:
        require_new_stable_version(repo, tag)

    if state is None:
        release("create", tag, "--verify-tag", "--draft", "--latest=false",
                "--title", f"Humming {tag[1:]}", "--notes-file", str(notes))
        # A newly created draft can take a moment to appear in the tag lookup.
        for attempt in range(5):
            state = status()
            if state is not None:
                break
            if attempt < 4:
                time.sleep(2)
    if state is None or not state["isDraft"]:
        raise ReleaseError(f"Could not verify that {tag} is a draft; not uploading assets")

    missing = compare(state, require_all=False)
    if missing:
        release("upload", tag, *(str(files[name]) for name in missing))
    verified = status()
    if verified is None or not verified["isDraft"] or verified["apiUrl"] != state["apiUrl"]:
        raise ReleaseError(f"{tag} changed while staging; not publishing")
    compare(verified, require_all=True)
    # Recheck after staging: a separately managed release might have appeared during upload.
    if not prerelease:
        require_new_stable_version(repo, tag)
    release("edit", tag, "--draft=false", f"--prerelease={str(prerelease).lower()}",
            f"--latest={str(not prerelease).lower()}", "--notes-file", str(notes))
    published = status()
    if (published is None or published["isDraft"] or published["apiUrl"] != state["apiUrl"]
            or published["isPrerelease"] != prerelease):
        raise ReleaseError(f"Could not confirm publication of {tag}")
    compare(published, require_all=True)
    print(f"Published {tag} with {len(expected)} verified assets.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("assets", type=Path)
    parser.add_argument("notes", type=Path)
    args = parser.parse_args()
    try:
        prerelease = os.environ["PRERELEASE"]
        if prerelease not in ("true", "false"):
            raise ReleaseError("PRERELEASE must be true or false")
        publish(os.environ["GITHUB_REPOSITORY"], os.environ["GITHUB_REF_NAME"],
                prerelease == "true", args.assets, args.notes)
    except (ReleaseError, KeyError, OSError, ValueError) as exc:
        print(f"Release not verified: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
