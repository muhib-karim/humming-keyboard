"""Tests for emulator_metrics.py. Run: python3 -m unittest scripts/test_emulator_metrics.py"""
import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import emulator_metrics  # noqa: E402

AM_START = """Starting: Intent { cmp=com.humming.keyboard/dev.patrickgold.florisboard.SettingsLauncherAlias }
Status: ok
LaunchState: COLD
Activity: com.humming.keyboard/dev.patrickgold.florisboard.app.FlorisAppActivity
TotalTime: 900
WaitTime: 905
Complete
Status: ok
LaunchState: COLD
TotalTime: 700
WaitTime: 702
Complete
Status: ok
LaunchState: COLD
TotalTime: 650
Complete
Status: ok
LaunchState: WARM
TotalTime: 120
Complete
"""

MODEL = {"model": "fast", "download_ms": 41000, "load_ms": [1800, 1200, 1100], "warmup_decode_ms": 150,
         "threads": 4, "abi": "x86_64", "sdk": 34}

MEMINFO_SAMPLE = """Applications Memory Usage (in Kilobytes):
Uptime: 123456 Realtime: 123456

** MEMINFO in pid 4242 [com.humming.keyboard] **
                   Pss  Private  Private  SwapPss      Rss     Heap     Heap     Heap
                 Total    Dirty    Clean    Dirty    Total     Size    Alloc     Free
                ------   ------   ------   ------   ------   ------   ------   ------
  Native Heap    41200    40100      200        0    45000    65536    51200    14336
        TOTAL   102400    81000    12000        0   145000    65536    51200    14336

 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           TOTAL PSS:   102400            TOTAL RSS:   145000
"""


class EmulatorMetricsTest(unittest.TestCase):
    def test_cold_start_counts_only_cold_launches(self):
        c = emulator_metrics.cold_start(AM_START)
        self.assertEqual([900, 700, 650], c["values"])
        self.assertEqual(700, c["median"])
        self.assertEqual((650, 900), (c["min"], c["max"]))
        self.assertEqual(3, c["n"])

    def test_even_count_median_is_the_mean_of_the_middle_two(self):
        self.assertEqual(800, emulator_metrics.median([900, 700, 650, 1000]))

    def test_no_launches_is_an_error(self):
        with self.assertRaises(ValueError):
            emulator_metrics.cold_start("Status: ok\nComplete\n")

    def test_model_load_first_and_repeat(self):
        m = emulator_metrics.model_load(MODEL)
        self.assertEqual(1800, m["first_load_ms"])
        self.assertEqual(1150, m["repeat_load_median_ms"])
        self.assertEqual(150, m["warmup_decode_ms"])

    def test_parse_pss_kb(self):
        self.assertEqual(102400, emulator_metrics.parse_pss_kb(MEMINFO_SAMPLE))
        self.assertIsNone(emulator_metrics.parse_pss_kb("No meminfo here"))

    def test_cli_writes_labelled_json_and_markdown(self):
        with tempfile.TemporaryDirectory() as d:
            with open(os.path.join(d, "cold_start.txt"), "w", encoding="utf-8") as f:
                f.write(AM_START)
            with open(os.path.join(d, "model_load.json"), "w", encoding="utf-8") as f:
                json.dump(MODEL, f)
            with open(os.path.join(d, "meminfo_idle.txt"), "w", encoding="utf-8") as f:
                f.write(MEMINFO_SAMPLE)
            with open(os.path.join(d, "voice_e2e.json"), "w", encoding="utf-8") as f:
                json.dump({"model": "fast", "decode_ms": 240, "pss_kb": 409600}, f)
            out = os.path.join(d, "metrics.json")
            r = subprocess.run([sys.executable, "-I", os.path.join(os.path.dirname(__file__), "emulator_metrics.py"),
                                d, out, "--image", "system-images;android-34;google_apis;x86_64",
                                "--date", "2026-10-22", "--run", "123", "--commit", "abc1234"],
                               capture_output=True, text=True, check=True)
            with open(out, encoding="utf-8") as f:
                j = json.load(f)
            self.assertEqual("system-images;android-34;google_apis;x86_64", j["image"])
            self.assertEqual("2026-10-22", j["date"])
            self.assertEqual(700, j["cold_start_ms"]["median"])
            self.assertEqual(1800, j["model_load"]["first_load_ms"])
            self.assertEqual(100.0, j["pss_idle_mb"])
            self.assertEqual(400.0, j["pss_after_voice_mb"])
            self.assertEqual(240, j["voice_e2e"]["decode_ms"])
            self.assertIn("| Cold start, median of 3 |", r.stdout)
            self.assertIn("| Process PSS (idle benchmark build) | 100.0 MB |", r.stdout)
            self.assertIn("| Voice E2E fixture decode (fast) | 240 ms |", r.stdout)

    def test_missing_model_file_is_reported_not_invented(self):
        with tempfile.TemporaryDirectory() as d:
            with open(os.path.join(d, "cold_start.txt"), "w", encoding="utf-8") as f:
                f.write(AM_START)
            j = emulator_metrics.collect(d, image="img", date="2026-10-22")
            self.assertIsNone(j["model_load"])
            self.assertIsNone(j["voice_e2e"])
            self.assertIsNone(j["pss_idle_mb"])
            self.assertIn("not measured", emulator_metrics.markdown(j))


if __name__ == "__main__":
    unittest.main()
