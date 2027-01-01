import importlib.util
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def load_generator():
    spec = importlib.util.spec_from_file_location("generate_tinyasr_catalog", ROOT / "scripts/generate_tinyasr_catalog.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


class GenerateTinyAsrCatalogTest(unittest.TestCase):
    def test_committed_catalogs_match_generator_output(self):
        gen = load_generator()
        self.assertEqual(
            (ROOT / "desktop/src-tauri/src/tinyasr_catalog.rs").read_text(),
            gen.rust_catalog(),
            "tinyasr_catalog.rs is stale; run python3 scripts/generate_tinyasr_catalog.py",
        )
        self.assertEqual(
            (ROOT / "keyboard/app/src/main/kotlin/com/humming/keyboard/TinyAsrModels.kt").read_text(),
            gen.kotlin_catalog(),
            "TinyAsrModels.kt is stale; run python3 scripts/generate_tinyasr_catalog.py",
        )
        self.assertEqual(
            (ROOT / "ios/App/TinyAsrCatalog.swift").read_text(),
            gen.swift_catalog(),
            "TinyAsrCatalog.swift is stale; run python3 scripts/generate_tinyasr_catalog.py",
        )

    def test_every_pack_is_present_and_unique(self):
        gen = load_generator()
        ids = [p["suffix"] for p in gen.DATA["packs"]]
        self.assertEqual(len(ids), 38)
        self.assertEqual(len(set(ids)), 38)
        rust = gen.rust_catalog()
        kotlin = gen.kotlin_catalog()
        swift = gen.swift_catalog()
        for pack in gen.DATA["packs"]:
            self.assertIn(pack["sha256"], rust)
            self.assertIn(pack["sha256"], kotlin)
            self.assertIn(pack["sha256"], swift)

    def test_kotlin_long_string_wrap_stays_under_limit(self):
        gen = load_generator()
        wrapped = gen._wrap_kt_str("            ", "x" * 180)
        self.assertTrue(all(len(line) <= 120 for line in wrapped))
        tail = wrapped[-1]
        self.assertTrue(tail.endswith('",'), tail)


if __name__ == "__main__":
    unittest.main()
