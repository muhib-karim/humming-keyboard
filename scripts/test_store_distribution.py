"""Tests for store_distribution.py. Run: python3 -m unittest scripts/test_store_distribution.py"""
import json
import os
import sys
import urllib.parse
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import store_distribution as stores  # noqa: E402

EXE_SHA = "b77d7ac47a57a105c35bb19ba1d6b7de04db4c4121ba15e94976b5560a6b1438"


class ObtainiumTest(unittest.TestCase):
    def test_redirect_url_round_trips_the_config(self):
        url = stores.obtainium_redirect_url()
        self.assertTrue(url.startswith(stores.OBTAINIUM_REDIRECT + "?r=obtainium://app/"))
        encoded = url.split("obtainium://app/", 1)[1]
        config = json.loads(urllib.parse.unquote(encoded))
        self.assertEqual(config, {
            "id": "com.humming.keyboard",
            "url": "https://github.com/muhib-karim/humming-keyboard",
            "author": "Muhib Karim",
            "name": "Humming",
        })

    def test_directory_entry_matches_obtainium_apps_schema(self):
        entry = stores.obtainium_directory_entry()
        self.assertEqual(entry["config"], stores.obtainium_config())
        self.assertTrue(entry["icon"].startswith("https://"))
        self.assertTrue(entry["categories"])
        self.assertEqual(set(entry["categories"]), {"keyboard", "utilities"})
        self.assertTrue(entry["description"]["en"])


class WinGetTest(unittest.TestCase):
    def setUp(self):
        self.files = stores.winget_manifests("3.4.3", EXE_SHA, "2026-12-20")

    def test_three_manifests_with_the_expected_fields(self):
        self.assertEqual(set(self.files), {
            "MuhibKarim.Humming.yaml",
            "MuhibKarim.Humming.installer.yaml",
            "MuhibKarim.Humming.locale.en-US.yaml",
        })
        version = self.files["MuhibKarim.Humming.yaml"]
        self.assertIn("PackageIdentifier: MuhibKarim.Humming", version)
        self.assertIn("PackageVersion: 3.4.3", version)
        self.assertIn("ManifestType: version", version)
        installer = self.files["MuhibKarim.Humming.installer.yaml"]
        self.assertIn("- Architecture: x64", installer)
        self.assertIn("InstallerType: nullsoft", installer)
        self.assertIn("InstallerSha256: " + EXE_SHA.upper(), installer)
        self.assertIn("Humming_3.4.3_x64-setup.exe", installer)
        self.assertIn("ReleaseDate: 2026-12-20", installer)
        locale = self.files["MuhibKarim.Humming.locale.en-US.yaml"]
        self.assertIn("License: Apache-2.0", locale)
        self.assertIn("PackageLocale: en-US", locale)
        self.assertIn("ManifestVersion: 1.28.0", locale)

    def test_sha_prefix_is_accepted_and_lowercase_is_normalised(self):
        files = stores.winget_manifests("3.4.3", "sha256:" + EXE_SHA, "2026-12-20")
        self.assertIn("InstallerSha256: " + EXE_SHA.upper(), files["MuhibKarim.Humming.installer.yaml"])

    def test_invalid_inputs_are_rejected(self):
        with self.assertRaises(ValueError):
            stores.winget_manifests("3.4.3-rc1", EXE_SHA, "2026-12-20")
        with self.assertRaises(ValueError):
            stores.winget_manifests("3.4.3", "not-a-sha", "2026-12-20")
        with self.assertRaises(ValueError):
            stores.winget_manifests("3.4.3", EXE_SHA, "20-12-2026")


class AltStoreTest(unittest.TestCase):
    def setUp(self):
        self.src = stores.altstore_source(
            "3.4.3", "3403", "Humming_3.4.3_unsigned.ipa", 1009749, "sha256:" + EXE_SHA.upper(),
            "2026-12-20T00:39:46Z", "Cross-platform parity release.",
        )

    def test_source_matches_altstore_sidestore_schema(self):
        self.assertEqual(self.src["identifier"], "com.humming.ios.source")
        self.assertEqual(self.src["sourceURL"], stores.ALTSTORE_SOURCE_URL)
        self.assertEqual(len(self.src["apps"]), 1)
        app = self.src["apps"][0]
        self.assertEqual(app["bundleIdentifier"], "com.humming.ios")
        self.assertEqual(app["tintColor"], "#B8385C")
        self.assertEqual(len(app["versions"]), 1)
        v = app["versions"][0]
        self.assertEqual(v["version"], "3.4.3")
        self.assertEqual(v["buildVersion"], "3403")
        self.assertEqual(v["size"], 1009749)
        self.assertEqual(v["sha256"], EXE_SHA)
        self.assertEqual(v["minOSVersion"], "16.0")
        self.assertTrue(v["downloadURL"].endswith("/v3.4.3/Humming_3.4.3_unsigned.ipa"))
        self.assertIn("NSMicrophoneUsageDescription", app["appPermissions"]["privacy"])

    def test_add_urls_encode_source_url(self):
        enc = urllib.parse.quote(stores.ALTSTORE_SOURCE_URL, safe="")
        self.assertEqual(stores.altstore_add_url(), f"altstore://source?url={enc}")
        self.assertEqual(stores.sidestore_add_url(), f"sidestore://source?url={enc}")

    def test_invalid_inputs_are_rejected(self):
        for kwargs in (
            dict(version="3.4.3-rc1"),
            dict(ipa_size=0),
            dict(ipa_sha256="bad-hash"),
            dict(release_date="20-12-2026"),
            dict(ipa_name="../evil.ipa"),
            dict(build_version=""),
        ):
            params = dict(
                version="3.4.3", build_version="3403", ipa_name="Humming_3.4.3_unsigned.ipa",
                ipa_size=100, ipa_sha256=EXE_SHA, release_date="2026-12-20T00:39:46Z",
            )
            params.update(kwargs)
            with self.assertRaises(ValueError):
                stores.altstore_source(**params)


if __name__ == "__main__":
    unittest.main()
