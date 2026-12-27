#!/usr/bin/env python3
"""Generate the self-hosted brand badges used by the README.

Writes docs/assets/brand/badge-release.svg and badge-downloads.svg straight
from the GitHub releases API, in the Humming brand style (24px, rounded, dark
label on a light value). Unchanged output is left untouched so the workflow
makes no empty commits.

Usage:
    python3 scripts/generate_badges.py [--repo owner/name]
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

API = "https://api.github.com"
OUT = Path("docs/assets/brand")
LABEL_FILL = "#34243d"
VALUE_FILL = "#f1e6fa"
VALUE_TEXT = "#36233c"
HEIGHT = 24
RADIUS = 6
CHAR_W = 6.6


def _get(url: str, token: str = "") -> object:
    req = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json"})
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(req, timeout=30) as resp:  # noqa: S310 - fixed host
        return json.loads(resp.read().decode("utf-8"))


def collect(repo: str, token: str = "") -> dict:
    releases: list[dict] = []
    page = 1
    while page <= 10:
        batch = _get(f"{API}/repos/{repo}/releases?per_page=100&page={page}", token)
        if not isinstance(batch, list) or not batch:
            break
        releases.extend(batch)
        if len(batch) < 100:
            break
        page += 1
    published = [r for r in releases if not r.get("draft")]
    total = sum(int(a.get("download_count") or 0) for r in published for a in r.get("assets") or [])
    latest = next((r for r in published if not r.get("prerelease")), published[0] if published else None)
    return {"repo": repo, "latest_tag": (latest or {}).get("tag_name") or "no release",
            "total_downloads": total, "published_releases": len(published)}


def compact(value: int) -> str:
    if value >= 1_000_000:
        return f"{value / 1_000_000:.1f}M"
    if value >= 10_000:
        return f"{value / 1_000:.1f}k"
    return f"{value:,}"


def _escape(text: str) -> str:
    return (text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;"))


def render(label: str, value: str) -> str:
    label_w = round(len(label) * CHAR_W) + 18
    value_w = round(len(value) * CHAR_W) + 14
    total = label_w + value_w
    label_x = label_w / 2
    value_x = label_w + value_w / 2
    aria = _escape(f"{label}: {value}")
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{total}" height="{HEIGHT}" '
        f'viewBox="0 0 {total} {HEIGHT}" role="img" aria-label="{aria}">'
        f'<rect width="{total}" height="{HEIGHT}" rx="{RADIUS}" fill="{LABEL_FILL}"/>'
        f'<rect x="{label_w}" width="{value_w}" height="{HEIGHT}" rx="{RADIUS}" fill="{VALUE_FILL}"/>'
        f'<path d="M{label_w} 0h6v{HEIGHT}h-6z" fill="{VALUE_FILL}"/>'
        '<g text-anchor="middle" dominant-baseline="central" font-family="Arial,sans-serif" '
        'font-weight="700" font-size="11">'
        f'<text x="{label_x:g}" y="{HEIGHT / 2:g}" fill="#fff">{_escape(label)}</text>'
        f'<text x="{value_x:g}" y="{HEIGHT / 2:g}" fill="{VALUE_TEXT}">{_escape(value)}</text>'
        '</g></svg>\n'
    )


def render_badges(metrics: dict) -> dict[str, str]:
    return {
        "badge-release.svg": render("Release", str(metrics["latest_tag"])),
        "badge-downloads.svg": render("Downloads", compact(int(metrics["total_downloads"]))),
    }


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Generate the Humming brand badges.")
    ap.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", ""))
    ap.add_argument("--metrics-json", default="")
    args = ap.parse_args(argv)
    if args.metrics_json:
        metrics = json.loads(Path(args.metrics_json).read_text(encoding="utf-8"))
    else:
        if "/" not in args.repo:
            print("error: --repo owner/name (or GITHUB_REPOSITORY) is required", file=sys.stderr)
            return 2
        try:
            metrics = collect(args.repo, os.environ.get("GITHUB_TOKEN", ""))
        except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError) as exc:
            print(f"error: GitHub API request failed: {exc}", file=sys.stderr)
            return 1
    OUT.mkdir(parents=True, exist_ok=True)
    changed = []
    for name, svg in render_badges(metrics).items():
        path = OUT / name
        if path.exists() and path.read_text(encoding="utf-8") == svg:
            continue
        path.write_text(svg, encoding="utf-8", newline="\n")
        changed.append(name)
    print(f"release={metrics['latest_tag']} downloads={metrics['total_downloads']}")
    print("updated: " + (", ".join(changed) if changed else "nothing (already current)"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
