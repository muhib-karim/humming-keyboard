"""Platform selection for pull requests. No GitHub credentials or API calls needed."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(__file__))
from ci_areas import changed_areas  # noqa: E402


class CiAreasTest(unittest.TestCase):
    def test_docs_and_empty_diff(self):
        self.assertEqual(changed_areas(b""), set())
        self.assertEqual(changed_areas(b"docs/ios/build.md\0README.md\0"), set())

    def test_core_and_coverage(self):
        self.assertEqual(changed_areas(b"core/src/lib.rs\0"), {"desktop"})
        self.assertEqual(changed_areas(b"scripts/coverage_summary.py\0"), {"keyboard"})

    def test_shared_vectors_and_gate(self):
        for path in (b"core/testdata/example.json", b".github/workflows/ci.yml", b"scripts/ci_areas.py"):
            with self.subTest(path=path):
                self.assertEqual(changed_areas(path + b"\0"), {"keyboard", "desktop", "ios"})

    def test_platform_workflows_and_sources(self):
        for area in ("keyboard", "desktop", "ios"):
            with self.subTest(area=area):
                self.assertEqual(changed_areas(f".github/workflows/{area}.yml\0".encode()), {area})
                self.assertEqual(changed_areas(f"{area}/বাংলা words\0".encode()), {area})

    def test_both_sides_of_rename_without_splitting_newlines(self):
        paths = b"keyboard/old.txt\0ios/new.txt\0docs/example\ndesktop/not-a-path\0"
        self.assertEqual(changed_areas(paths), {"keyboard", "ios"})
