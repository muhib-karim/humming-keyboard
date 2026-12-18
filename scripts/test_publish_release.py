"""Test release publication against a fake gh process, with no token or network."""

import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

from scripts import publish_release


REPO = "example/humming"
API_URL = f"https://api.github.com/repos/{REPO}/releases/123"


class FakeGitHub:
    def __init__(self):
        self.draft = None  # None = absent; True = draft; False = published.
        self.prerelease = False
        self.assets = {}
        self.writes = []
        self.corrupt_upload = False
        self.lookup_error = None

    def asset(self, path):
        path = Path(path)
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        self.assets[path.name] = {"name": path.name, "state": "uploaded", "digest": "sha256:" + digest}

    def run(self, command, **kwargs):
        assert command[0] == "gh", command
        op = command[1:3]
        if op == ["release", "view"]:
            if self.lookup_error:
                return subprocess.CompletedProcess(command, 1, "", self.lookup_error)
            if self.draft is None:
                return subprocess.CompletedProcess(command, 1, "", "release not found\n")
            payload = {"apiUrl": API_URL, "isDraft": self.draft, "isPrerelease": self.prerelease}
        elif op == ["api", f"repos/{REPO}/releases/123/assets?per_page=100"]:
            payload = list(self.assets.values())
        else:
            self.writes.append(command)
            if op == ["release", "create"]:
                assert self.draft is None and "--draft" in command and "--verify-tag" in command, command
                self.draft = True
            elif op == ["release", "upload"]:
                assert self.draft is True and "--clobber" not in command, command
                for path in command[4:-2]:
                    assert Path(path).name not in self.assets, command
                    self.asset(path)
                    if self.corrupt_upload:
                        self.assets[Path(path).name]["digest"] = None
            elif op == ["release", "edit"]:
                assert self.draft is True and "--draft=false" in command, command
                self.draft = False
                self.prerelease = "--prerelease=true" in command
            else:
                raise AssertionError(command)
            payload = {}
        return subprocess.CompletedProcess(command, 0, json.dumps(payload), "")


class PublishReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.out = root / "out"
        self.out.mkdir()
        self.asset = self.out / "Humming.apk"
        self.asset.write_bytes(b"fake Android package")
        self.sums = self.out / "SHA256SUMS.txt"
        self.sums.write_text("test manifest", encoding="utf-8")
        self.notes = root / "NOTES.md"
        self.notes.write_text("Notes.", encoding="utf-8")
        self.github = FakeGitHub()

    def run_cli(self, tag="v1.2.3", prerelease=False):
        stdout, stderr = io.StringIO(), io.StringIO()
        env = dict(GITHUB_REPOSITORY=REPO, GITHUB_REF_NAME=tag, PRERELEASE=str(prerelease).lower())
        argv = ["publish_release.py", str(self.out), str(self.notes)]
        with (patch.dict(os.environ, env), patch.object(sys, "argv", argv),
              patch.object(publish_release.subprocess, "run", self.github.run),
              contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr)):
            code = publish_release.main()
        return code, stdout.getvalue() + stderr.getvalue()

    def ops(self):
        return [command[2] for command in self.github.writes]

    def test_first_release_publishes_after_staging_verified_assets(self):
        code, text = self.run_cli()
        self.assertEqual(code, 0, text)
        self.assertEqual(self.ops(), ["create", "upload", "edit"])
        self.assertIn("--latest=true", self.github.writes[-1])
        self.assertFalse(self.github.draft)

    def test_candidate_is_not_latest(self):
        code, text = self.run_cli("v1.2.3-rc1", prerelease=True)
        self.assertEqual(code, 0, text)
        self.assertIn("--latest=false", self.github.writes[-1])
        self.assertTrue(self.github.prerelease)

    def test_existing_draft_uploads_only_missing_verified_assets(self):
        self.github.draft = True
        self.github.asset(self.asset)
        code, text = self.run_cli()
        self.assertEqual(code, 0, text)
        self.assertEqual(self.ops(), ["upload", "edit"])
        self.assertIn(str(self.sums), self.github.writes[0])
        self.assertNotIn(str(self.asset), self.github.writes[0])

    def test_public_matching_release_is_read_only(self):
        self.github.draft = False
        self.github.asset(self.asset)
        self.github.asset(self.sums)
        code, text = self.run_cli()
        self.assertEqual(code, 0, text)
        self.assertIn("left unchanged", text)
        self.assertEqual(self.ops(), [])

    def test_mismatching_release_assets_are_never_overwritten(self):
        for is_draft in (False, True):
            with self.subTest(is_draft=is_draft):
                self.github.draft = is_draft
                self.github.asset(self.asset)
                self.github.assets[self.asset.name]["digest"] = "sha256:" + "0" * 64
                code, text = self.run_cli()
                self.assertEqual(code, 1, text)
                self.assertIn("differs", text)
                self.assertEqual(self.ops(), [])

    def test_missing_uploaded_digest_leaves_release_as_draft(self):
        self.github.corrupt_upload = True
        code, text = self.run_cli()
        self.assertEqual(code, 1, text)
        self.assertIn("incomplete", text)
        self.assertEqual(self.ops(), ["create", "upload"])
        self.assertTrue(self.github.draft)

    def test_unexpected_draft_asset_blocks_publication(self):
        self.github.draft = True
        self.github.assets["extra.zip"] = {"name": "extra.zip"}
        code, text = self.run_cli()
        self.assertEqual(code, 1, text)
        self.assertIn("unexpected", text)
        self.assertEqual(self.ops(), [])

    def test_lookup_error_does_not_try_to_create_a_release(self):
        self.github.lookup_error = "HTTP 503: retry later"
        code, text = self.run_cli()
        self.assertEqual(code, 1, text)
        self.assertIn("HTTP 503", text)
        self.assertEqual(self.ops(), [])


if __name__ == "__main__":
    unittest.main()
