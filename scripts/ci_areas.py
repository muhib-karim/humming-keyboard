"""Select platform jobs from git diff --no-renames --name-only -z, or --all for a manual run."""
import argparse
import os
import sys


AREAS = ("keyboard", "desktop", "ios")
ALL_FILES = {".github/workflows/ci.yml", "scripts/ci_areas.py", "scripts/test_ci_areas.py"}


def changed_areas(paths):
    changed = set()
    for raw in paths.split(b"\0"):
        path = os.fsdecode(raw)
        if path in ALL_FILES or path.startswith("core/testdata/"):
            return set(AREAS)
        if path == "scripts/coverage_summary.py":
            changed.add("keyboard")
        if path.startswith("core/"):
            changed.add("desktop")
        for area in AREAS:
            if path.startswith(area + "/") or path == f".github/workflows/{area}.yml":
                changed.add(area)
    return changed


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--all", action="store_true", help="test every platform")
    selected = AREAS if parser.parse_args().all else changed_areas(sys.stdin.buffer.read())
    for name in AREAS:
        print(f"{name}={'true' if name in selected else 'false'}")
