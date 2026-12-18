#!/usr/bin/env python3
"""Render Atelier Ink & Alabaster v3.0 visual showcase graphics (dark + light).

Outputs under docs/:
  - docs/showcase-platforms-dark.png   (1600x920)
  - docs/showcase-platforms-light.png  (1600x920)
  - docs/showcase-pipeline-dark.png    (1600x760)
  - docs/showcase-pipeline-light.png   (1600x760)
  - docs/showcase-benchmarks-dark.png  (1600x840)
  - docs/showcase-benchmarks-light.png (1600x840)

Uses Python stdlib + rsvg-convert (librsvg2-bin) with zero heavy glow blobs,
strict 1px architectural hairlines, and dynamic benchmark values read from
docs/bench/*.json.
"""
import argparse
import base64
from decimal import Decimal, ROUND_HALF_UP
import html
import json
import math
import os
import shutil
import struct
import subprocess

SERIF = "Noto Serif, Liberation Serif, DejaVu Serif, serif"
SANS = "Liberation Sans, DejaVu Sans, sans-serif"
MONO = "Liberation Mono, DejaVu Sans Mono, monospace"

THEMES = {
    "dark": {
        "name": "Obsidian Velour",
        "bg": "#0E0D0F",
        "card": "#161518",
        "recessed": "#1F1D22",
        "border": "#2A2730",
        "border_strong": "#3E3A46",
        "ink": "#F4F1EC",
        "muted": "#A39D95",
        "accent": "#E56B8A",
        "accent_ink": "#EE7D99",
        "accent_strong": "#C23E61",
        "accent_tint": "#2A1820",
        "ok": "#56D496",
        "ok_tint": "#14261E",
        "rec": "#FF5270",
        "bar_neutral": "#5A5563",
        "shadow_op": "0.44",
    },
    "light": {
        "name": "Archival Alabaster",
        "bg": "#FAF8F5",
        "card": "#FFFFFF",
        "recessed": "#F2EFEA",
        "border": "#E5E0D8",
        "border_strong": "#CFC8BD",
        "ink": "#181715",
        "muted": "#5C5750",
        "accent": "#A02E4F",
        "accent_ink": "#9A2B4B",
        "accent_strong": "#A02E4F",
        "accent_tint": "#F8ECEF",
        "ok": "#15693F",
        "ok_tint": "#E8F4EE",
        "rec": "#C42344",
        "bar_neutral": "#B4ACA0",
        "shadow_op": "0.10",
    },
}


def read_png_b64_and_size(path):
    with open(path, "rb") as fh:
        data = fh.read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"Expected PNG image: {path}")
    w, h = struct.unpack(">II", data[16:24])
    return base64.b64encode(data).decode("ascii"), w, h


def load_json(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def render_svg(svg, out_path, w, h):
    rsvg = shutil.which("rsvg-convert")
    if not rsvg:
        raise FileNotFoundError("rsvg-convert is required (install librsvg2-bin)")
    proc = subprocess.run(
        [rsvg, "-w", str(w), "-h", str(h), "-f", "png", "-o", out_path],
        input=svg.encode("utf-8"),
        capture_output=True,
    )
    if proc.returncode != 0:
        raise RuntimeError(
            f"rsvg-convert failed for {out_path}: {proc.stderr.decode('utf-8', 'replace')}"
        )


def svg_open(w, h, t, defs=""):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">\n'
        f"  <defs>\n"
        f'    <filter id="matteShadow" x="-12%" y="-12%" width="130%" height="135%">\n'
        f'      <feDropShadow dx="0" dy="8" stdDeviation="9" flood-color="#000000" flood-opacity="{t["shadow_op"]}"/>\n'
        f"    </filter>\n"
        f"{defs}"
        f"  </defs>\n"
        f'  <rect width="{w}" height="{h}" fill="{t["bg"]}"/>\n'
        f'  <rect x="20" y="20" width="{w - 40}" height="{h - 40}" rx="6" fill="none" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <rect x="20" y="20" width="{w - 40}" height="3" rx="1.5" fill="{t["accent_strong"]}"/>\n'
    )


def status_pill_svg(x, y, w, h, text, t, dot_color=None):
    dot = dot_color or t["ok"]
    return (
        f'  <rect x="{x}" y="{y}" width="{w}" height="{h}" rx="4" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1"/>\n'
        f'  <circle cx="{x + 15}" cy="{y + h / 2:.1f}" r="4" fill="{dot}"/>\n'
        f'  <text x="{x + 27}" y="{y + h * 0.65:.1f}" font-family="{MONO}" font-size="11.5" font-weight="600" fill="{t["ink"]}">{html.escape(text)}</text>\n'
    )


def device_frame(
    path,
    x,
    y,
    t,
    *,
    target_w=None,
    target_h=None,
    pad=6,
    outer_r=14,
    inner_r=9,
    clip_id="devClip",
    shadow=True,
):
    b64, sw, sh = read_png_b64_and_size(path)
    if target_h is not None:
        inner_h = target_h - pad * 2
        inner_w = round(sw * inner_h / sh)
    elif target_w is not None:
        inner_w = target_w - pad * 2
        inner_h = round(sh * inner_w / sw)
    else:
        raise ValueError("Provide target_w or target_h")
    fw = inner_w + pad * 2
    fh = inner_h + pad * 2
    ix = x + pad
    iy = y + pad
    clip = (
        f'    <clipPath id="{clip_id}">'
        f'<rect x="{ix}" y="{iy}" width="{inner_w}" height="{inner_h}" rx="{inner_r}"/>'
        f"</clipPath>\n"
    )
    filt = ' filter="url(#matteShadow)"' if shadow else ""
    el = (
        f'  <g{filt}>\n'
        f'    <rect x="{x}" y="{y}" width="{fw}" height="{fh}" rx="{outer_r}" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1.25"/>\n'
        f'    <image x="{ix}" y="{iy}" width="{inner_w}" height="{inner_h}" '
        f'href="data:image/png;base64,{b64}" clip-path="url(#{clip_id})" preserveAspectRatio="xMidYMid meet"/>\n'
        f'    <rect x="{ix}" y="{iy}" width="{inner_w}" height="{inner_h}" rx="{inner_r}" fill="none" stroke="{t["border"]}" stroke-width="0.75"/>\n'
        f"  </g>\n"
    )
    return clip, el, fw, fh


def render_platforms(root, mode):
    w, h = 1600, 920
    t = THEMES[mode]
    is_dark = mode == "dark"

    meetings_src = os.path.join(
        root, "docs/screenshots", "desktop_meetings_dark.png" if is_dark else "desktop_meetings.png"
    )
    home_src = os.path.join(
        root, "docs/screenshots", "desktop_home_dark.png" if is_dark else "desktop_home.png"
    )
    and_src = os.path.join(root, "docs/screenshots/emulator_typed.png")
    strip_src = os.path.join(root, "docs/screenshots/emulator_voice_listening.png")
    ios_src = os.path.join(
        root, "docs/screenshots", "ios_dictate_dark.png" if is_dark else "ios_dictate.png"
    )

    c_mtg, el_mtg, _, _ = device_frame(
        meetings_src, 52, 170, t, target_w=816, pad=6, outer_r=12, inner_r=8, clip_id=f"mtg_{mode}"
    )
    c_home, el_home, _, _ = device_frame(
        home_src, 68, 584, t, target_w=326, pad=5, outer_r=10, inner_r=6, clip_id=f"home_{mode}"
    )
    c_and, el_and, _, _ = device_frame(
        and_src, 948, 170, t, target_h=518, pad=6, outer_r=24, inner_r=18, clip_id=f"and_{mode}"
    )
    c_ios, el_ios, _, _ = device_frame(
        ios_src, 1251, 176, t, target_h=628, pad=7, outer_r=28, inner_r=22, clip_id=f"ios_{mode}"
    )

    # Cropped viewport of emulator_voice_listening.png (540x1200) isolating rows y=604..754
    strip_b64, sw_s, sh_s = read_png_b64_and_size(strip_src)
    crop_x, crop_y, crop_w, crop_h = 924, 725, 288, 80
    scaled_h = crop_w * sh_s / sw_s  # 640.0
    img_y = crop_y - 604.0 * scaled_h / sh_s
    strip_clip_id = f"strip_{mode}"
    c_strip = (
        f'    <clipPath id="{strip_clip_id}">'
        f'<rect x="{crop_x}" y="{crop_y}" width="{crop_w}" height="{crop_h}" rx="5"/>'
        f"</clipPath>\n"
    )
    el_strip = (
        f'  <g filter="url(#matteShadow)">\n'
        f'    <rect x="916" y="700" width="304" height="114" rx="10" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1.25"/>\n'
        f'    <text x="928" y="717" font-family="{MONO}" font-size="9.5" font-weight="700" letter-spacing="0.8" fill="{t["accent_ink"]}">ATELIER INLINE VOICE STRIP</text>\n'
        f'    <circle cx="1174" cy="713" r="3" fill="{t["rec"]}"/>\n'
        f'    <text x="1208" y="717" text-anchor="end" font-family="{MONO}" font-size="9.5" font-weight="600" fill="{t["muted"]}">Live</text>\n'
        f'    <image x="{crop_x}" y="{img_y:.2f}" width="{crop_w}" height="{scaled_h:.2f}" '
        f'href="data:image/png;base64,{strip_b64}" clip-path="url(#{strip_clip_id})" preserveAspectRatio="none"/>\n'
        f'    <rect x="{crop_x}" y="{crop_y}" width="{crop_w}" height="{crop_h}" rx="5" fill="none" stroke="{t["border"]}" stroke-width="1"/>\n'
        f"  </g>\n"
    )

    # Atelier Floating Overlay Pill (clean 1px matte hairline, zero blurry glow)
    bars_x = (676, 683, 690, 697, 704)
    bars_h = (10, 22, 16, 26, 12)
    wave_bars = "".join(
        f'    <rect x="{bx}" y="{781 - bh / 2:.1f}" width="3.5" height="{bh}" rx="1.75" '
        f'fill="{t["accent"] if idx % 2 == 0 else t["accent_strong"]}"/>\n'
        for idx, (bx, bh) in enumerate(zip(bars_x, bars_h))
    )
    overlay_pill = (
        f'  <g filter="url(#matteShadow)">\n'
        f'    <rect x="418" y="754" width="450" height="54" rx="27" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1.25"/>\n'
        f'    <circle cx="442" cy="781" r="4.5" fill="{t["rec"]}"/>\n'
        f'    <text x="456" y="786" font-family="{SANS}" font-size="14" font-weight="600" fill="{t["ink"]}">Listening</text>\n'
        f'    <text x="530" y="786" font-family="{MONO}" font-size="13.5" font-weight="600" fill="{t["muted"]}">·  0:12</text>\n'
        f'    <rect x="602" y="768" width="58" height="26" rx="13" fill="{t["recessed"]}" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'    <text x="631" y="785" text-anchor="middle" font-family="{MONO}" font-size="11.5" font-weight="600" fill="{t["accent_ink"]}">Clean</text>\n'
        f"{wave_bars}"
        f'    <line x1="724" y1="767" x2="724" y2="795" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'    <text x="850" y="785" text-anchor="end" font-family="{MONO}" font-size="11" font-weight="600" fill="{t["muted"]}">Ctrl+Shift+Space</text>\n'
        f"  </g>\n"
    )

    home_tag = (
        f'  <rect x="76" y="564" width="128" height="22" rx="4" fill="{t["recessed"]}" stroke="{t["border_strong"]}" stroke-width="1"/>\n'
        f'  <text x="140" y="579" text-anchor="middle" font-family="{MONO}" font-size="10.5" font-weight="700" fill="{t["ink"]}">DICTATION HOME</text>\n'
    )

    header = (
        f'  <text x="52" y="62" font-family="{MONO}" font-size="12" font-weight="700" letter-spacing="1.4" fill="{t["accent_ink"]}">01 · MULTI-PLATFORM WORKSPACE</text>\n'
        f'  <text x="52" y="98" font-family="{SERIF}" font-size="30" font-weight="600" letter-spacing="-0.6" fill="{t["ink"]}">One offline voice architecture across five operating systems.</text>\n'
        f'{status_pill_svg(1238, 56, 310, 34, "REAL v3.0 CAPTURES · ZERO MOCKUPS", t)}'
        f'  <line x1="52" y1="118" x2="1548" y2="118" stroke="{t["border"]}" stroke-width="1"/>\n'
    )

    col_headers = (
        f'  <line x1="898" y1="134" x2="898" y2="822" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <line x1="1234" y1="134" x2="1234" y2="822" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <text x="52" y="154" font-family="{MONO}" font-size="12" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">WINDOWS · MACOS · LINUX</text>\n'
        f'  <text x="868" y="154" text-anchor="end" font-family="{SANS}" font-size="12.5" fill="{t["muted"]}">Meeting Notepad · Dictation · Floating Overlay</text>\n'
        f'  <text x="916" y="154" font-family="{MONO}" font-size="12" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">ANDROID 14 IME</text>\n'
        f'  <text x="1220" y="154" text-anchor="end" font-family="{SANS}" font-size="12" fill="{t["muted"]}">FlorisBoard + Voice</text>\n'
        f'  <text x="1250" y="154" font-family="{MONO}" font-size="12" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">IPHONE &amp; IPAD</text>\n'
        f'  <text x="1548" y="154" text-anchor="end" font-family="{SANS}" font-size="12" fill="{t["muted"]}">Dictate + Keyboard</text>\n'
    )

    footer = (
        f'  <rect x="52" y="836" width="1496" height="46" rx="4" fill="{t["card"]}" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <text x="72" y="864" font-family="{MONO}" font-size="13" font-weight="600" fill="{t["ink"]}">5 Platforms · Windows / macOS / Linux / Android 8+ / iPhone &amp; iPad</text>\n'
        f'  <line x1="844" y1="846" x2="844" y2="872" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <circle cx="868" cy="859" r="4" fill="{t["ok"]}"/>\n'
        f'  <text x="882" y="864" font-family="{MONO}" font-size="13" font-weight="600" fill="{t["ok"]}">100% On-Device by Default</text>\n'
        f'  <line x1="1248" y1="846" x2="1248" y2="872" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <text x="1528" y="864" text-anchor="end" font-family="{MONO}" font-size="13" font-weight="600" fill="{t["muted"]}">Apache-2.0 · v3.0.0</text>\n'
    )

    svg = (
        svg_open(w, h, t, c_mtg + c_home + c_and + c_ios + c_strip)
        + header
        + col_headers
        + el_mtg
        + el_home
        + home_tag
        + overlay_pill
        + el_and
        + el_strip
        + el_ios
        + footer
        + "</svg>\n"
    )
    out = os.path.join(root, f"docs/showcase-platforms-{mode}.png")
    render_svg(svg, out, w, h)
    return out, (w, h)


def render_pipeline(root, mode, bench_fast):
    w, h = 1600, 760
    t = THEMES[mode]

    by_key = {}
    for row in bench_fast["results"]:
        wl = row["workload"].lower()
        if "bk-tree" in wl:
            by_key["bktree"] = row
        elif "bangla" in wl:
            by_key["bangla"] = row
        elif "vad" in wl:
            by_key["vad"] = row

    stages = [
        {
            "idx": "[01]",
            "layer": "INPUT",
            "title": "Capture",
            "subtitle": "Mic + OS Loopback",
            "bullets": [
                "[You] local microphone",
                "[Remote] WASAPI / PipeWire",
                "Whisper Mode (-54 dB VAD)",
                "Dual-track meeting capture",
                "Zero call bots joined",
            ],
            "tag": "16 kHz / 48 kHz PCM",
            "highlight": False,
        },
        {
            "idx": "[02]",
            "layer": "DSP",
            "title": "dsp.rs",
            "subtitle": "80 Hz HPF + Sinc Resample",
            "bullets": [
                "80 Hz high-pass filter",
                "Cuts hum & desk rumble",
                "Hann-windowed sinc 16 kHz",
                "Energy + ZCR framing VAD",
                "Optional noise suppressor",
            ],
            "tag": "Zero alloc · 10 ms frames",
            "highlight": False,
        },
        {
            "idx": "[03]",
            "layer": "INFERENCE",
            "title": "ONNX ASR",
            "subtitle": "Parakeet CPU int8",
            "bullets": [
                "Fast 110M TDT-CTC",
                "  0.030 RTF · 0.93% WER",
                "Best 0.6B v2 (English)",
                "  0.31% clean WER on CPU",
                "Multi 0.6B v3 (25 EU)",
            ],
            "tag": "sherpa-onnx · SHA-256",
            "highlight": True,
        },
        {
            "idx": "[04]",
            "layer": "CORE",
            "title": "FastAnything Core",
            "subtitle": "humming-core-fast",
            "bullets": [
                "DevVocab tech-term fusion",
                "Snippets & voice triggers",
                "Zero-HashMap Avro Bangla",
                "BK-Tree autocorrect (8k)",
                "VoiceEdit + Command Mode",
            ],
            "tag": "Rust native + WASM parity",
            "highlight": True,
        },
        {
            "idx": "[05]",
            "layer": "DELIVERY",
            "title": "Output",
            "subtitle": "App · Digest · MCP",
            "bullets": [
                "Types into focused app",
                "  Ctrl/Cmd+Shift+Space",
                "Meeting Markdown digest",
                "  + 10m Catch Me Up",
                "127.0.0.1 MCP (8 tools)",
            ],
            "tag": "Opt-in Bearer · Loopback",
            "highlight": False,
        },
    ]

    header = (
        f'  <text x="52" y="62" font-family="{MONO}" font-size="12" font-weight="700" letter-spacing="1.4" fill="{t["accent_ink"]}">02 · ZERO-CLOUD SIGNAL &amp; FASTANYTHING ARCHITECTURE</text>\n'
        f'  <text x="52" y="98" font-family="{SERIF}" font-size="30" font-weight="600" letter-spacing="-0.6" fill="{t["ink"]}">From microphone &amp; OS loopback to clean text — 100% on-device.</text>\n'
        f'{status_pill_svg(1212, 56, 336, 34, "ZERO CLOUD ROUND-TRIP · RUST + WASM", t)}'
        f'  <line x1="52" y1="120" x2="1548" y2="120" stroke="{t["border"]}" stroke-width="1"/>\n'
    )

    x0, y0, cw, ch, gap = 52, 148, 272, 366, 34
    nodes_svg = []
    for i, st in enumerate(stages):
        cx = x0 + i * (cw + gap)
        stroke_col = t["border_strong"] if st["highlight"] else t["border"]
        nodes_svg.append(
            f'  <rect x="{cx}" y="{y0}" width="{cw}" height="{ch}" rx="6" fill="{t["card"]}" stroke="{stroke_col}" stroke-width="1.25"/>\n'
        )
        nodes_svg.append(
            f'  <path d="M {cx + 6} {y0} H {cx + cw - 6} a 6 6 0 0 1 6 6 V {y0 + 44} H {cx} V {y0 + 6} a 6 6 0 0 1 6 -6 z" fill="{t["recessed"]}"/>\n'
        )
        if st["highlight"]:
            nodes_svg.append(
                f'  <rect x="{cx}" y="{y0}" width="{cw}" height="3" rx="1.5" fill="{t["accent_strong"]}"/>\n'
            )
        nodes_svg.append(
            f'  <line x1="{cx}" y1="{y0 + 44}" x2="{cx + cw}" y2="{y0 + 44}" stroke="{t["border"]}" stroke-width="1"/>\n'
            f'  <text x="{cx + 18}" y="{y0 + 27}" font-family="{MONO}" font-size="12" font-weight="700" fill="{t["accent_ink"]}">{html.escape(st["idx"])}</text>\n'
            f'  <text x="{cx + cw - 18}" y="{y0 + 27}" text-anchor="end" font-family="{MONO}" font-size="11" font-weight="600" letter-spacing="0.8" fill="{t["muted"]}">{html.escape(st["layer"])}</text>\n'
            f'  <text x="{cx + 18}" y="{y0 + 80}" font-family="{SERIF}" font-size="22" font-weight="600" fill="{t["ink"]}">{html.escape(st["title"])}</text>\n'
            f'  <text x="{cx + 18}" y="{y0 + 104}" font-family="{MONO}" font-size="12.5" font-weight="600" fill="{t["accent_ink"]}">{html.escape(st["subtitle"])}</text>\n'
            f'  <line x1="{cx + 18}" y1="{y0 + 122}" x2="{cx + cw - 18}" y2="{y0 + 122}" stroke="{t["border"]}" stroke-width="1"/>\n'
        )
        for bi, line in enumerate(st["bullets"]):
            ly = y0 + 150 + bi * 29
            is_sub = line.startswith("  ")
            txt = line.strip()
            if is_sub:
                nodes_svg.append(
                    f'  <text x="{cx + 30}" y="{ly}" font-family="{MONO}" font-size="12.5" font-weight="600" fill="{t["ok"]}">{html.escape(txt)}</text>\n'
                )
            else:
                nodes_svg.append(
                    f'  <circle cx="{cx + 22}" cy="{ly - 4}" r="2.2" fill="{t["accent"]}"/>\n'
                    f'  <text x="{cx + 32}" y="{ly}" font-family="{SANS}" font-size="13.5" fill="{t["ink"]}">{html.escape(txt)}</text>\n'
                )
        # Bottom stage tag pill
        nodes_svg.append(
            f'  <rect x="{cx + 16}" y="{y0 + ch - 46}" width="{cw - 32}" height="30" rx="4" fill="{t["recessed"]}" stroke="{t["border"]}" stroke-width="1"/>\n'
            f'  <text x="{cx + cw / 2:.1f}" y="{y0 + ch - 27}" text-anchor="middle" font-family="{MONO}" font-size="11.5" font-weight="600" fill="{t["muted"]}">{html.escape(st["tag"])}</text>\n'
        )

        # Hairline connector arrow to next node
        if i < len(stages) - 1:
            ax1 = cx + cw + 3
            ax2 = cx + cw + gap - 4
            ay = y0 + ch // 2
            nodes_svg.append(
                f'  <line x1="{ax1}" y1="{ay}" x2="{ax2 - 6}" y2="{ay}" stroke="{t["accent"]}" stroke-width="1.5"/>\n'
                f'  <polygon points="{ax2},{ay} {ax2 - 8},{ay - 4.5} {ax2 - 8},{ay + 4.5}" fill="{t["accent"]}"/>\n'
            )

    boundary = (
        f'  <line x1="52" y1="544" x2="1548" y2="544" stroke="{t["border_strong"]}" stroke-width="1" stroke-dasharray="4 4"/>\n'
        f'  <rect x="492" y="530" width="616" height="28" rx="4" fill="{t["bg"]}" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <circle cx="516" cy="544" r="3.5" fill="{t["ok"]}"/>\n'
        f'  <text x="810" y="548" text-anchor="middle" font-family="{MONO}" font-size="11" font-weight="600" letter-spacing="0.8" fill="{t["ok"]}">LOCAL EXECUTION BOUNDARY · ZERO OUTBOUND PACKETS DURING DICTATION</text>\n'
    )

    bk = by_key["bktree"]
    bn = by_key["bangla"]
    vd = by_key["vad"]
    callouts = [
        (
            f'{bk["speedup_x"]:.2f}×',
            "BK-Tree WASM",
            f'8k lexicon: {bk["before_us"]:.2f} → {bk["after_us"]:.2f} us/op',
            t["accent"],
        ),
        (
            f'{bn["speedup_x"]:.2f}×',
            "Avro Bangla",
            f'200 sentences: {bn["before_us"]:.2f} → {bn["after_us"]:.2f} us/op',
            t["accent"],
        ),
        (
            f'{vd["speedup_x"]:.2f}×',
            "10s VAD",
            f'Power+ZCR: {vd["before_us"]:.2f} → {vd["after_us"]:.2f} us/op',
            t["ink"],
        ),
        (
            "0",
            "Network Telemetry",
            "Offline by default · NetworkAuditTest",
            t["ok"],
        ),
    ]
    my, mh = 574, 138
    mw = 1496 // 4
    callout_svg = [
        f'  <rect x="52" y="{my}" width="1496" height="{mh}" rx="6" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1.25"/>\n'
    ]
    for i, (val, title, sub, col) in enumerate(callouts):
        mx = 52 + i * mw
        if i > 0:
            callout_svg.append(
                f'  <line x1="{mx}" y1="{my}" x2="{mx}" y2="{my + mh}" stroke="{t["border"]}" stroke-width="1"/>\n'
            )
        callout_svg.append(
            f'  <text x="{mx + 26}" y="{my + 52}" font-family="{MONO}" font-size="34" font-weight="700" fill="{col}">{html.escape(val)}</text>\n'
            f'  <text x="{mx + 26}" y="{my + 86}" font-family="{SANS}" font-size="16" font-weight="600" fill="{t["ink"]}">{html.escape(title)}</text>\n'
            f'  <text x="{mx + 26}" y="{my + 112}" font-family="{MONO}" font-size="12" fill="{t["muted"]}">{html.escape(sub)}</text>\n'
        )

    svg = svg_open(w, h, t) + header + "".join(nodes_svg) + boundary + "".join(callout_svg) + "</svg>\n"
    out = os.path.join(root, f"docs/showcase-pipeline-{mode}.png")
    render_svg(svg, out, w, h)
    return out, (w, h)


def render_benchmarks(root, mode, bench_wer, bench_ab, bench_fast):
    w, h = 1600, 840
    t = THEMES[mode]

    header = (
        f'  <text x="52" y="60" font-family="{MONO}" font-size="12" font-weight="700" letter-spacing="1.4" fill="{t["accent_ink"]}">03 · DATA-DRIVEN MULTI-CONDITION BENCHMARKS</text>\n'
        f'  <text x="52" y="95" font-family="{SERIF}" font-size="29" font-weight="600" letter-spacing="-0.6" fill="{t["ink"]}">CPU int8 accuracy &amp; speed vs. Whisper GPU, plus FastAnything v3.</text>\n'
        f'{status_pill_svg(1104, 54, 444, 34, "AMD EPYC 7B12 (CPU) · TESLA T4 (GPU) · LIBRISPEECH", t)}'
        f'  <line x1="52" y1="112" x2="1548" y2="112" stroke="{t["border"]}" stroke-width="1"/>\n'
    )

    # Panel A: Clean Accuracy (WER %, lower is better)
    pa_x, pa_y, pa_w, pa_h = 52, 128, 736, 336
    wer_rows = [
        ("Humming Best (CPU)", "humming_best", t["ok"], True),
        ("Humming Multi (CPU)", "humming_multi", t["accent"], True),
        ("Humming Fast (CPU)", "humming_fast", t["accent"], True),
        ("faster-whisper large-v3-turbo (T4 GPU)", "faster_whisper_large_v3_turbo_gpu", t["bar_neutral"], False),
        ("faster-whisper small.en (CPU)", "faster_whisper_small_en_cpu", t["bar_neutral"], False),
    ]
    panel_a = [
        f'  <rect x="{pa_x}" y="{pa_y}" width="{pa_w}" height="{pa_h}" rx="6" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1"/>\n',
        f'  <text x="{pa_x + 24}" y="{pa_y + 30}" font-family="{MONO}" font-size="11.5" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">PANEL A · CLEAN ACCURACY (WER %, LOWER IS BETTER)</text>\n',
        f'  <text x="{pa_x + pa_w - 24}" y="{pa_y + 30}" text-anchor="end" font-family="{MONO}" font-size="11" fill="{t["muted"]}">test-clean (n=30)</text>\n',
        f'  <line x1="{pa_x}" y1="{pa_y + 44}" x2="{pa_x + pa_w}" y2="{pa_y + 44}" stroke="{t["border"]}" stroke-width="1"/>\n',
    ]
    track_w = pa_w - 48  # 688
    max_wer = 2.20
    for idx, (label, key, fill_col, is_humming) in enumerate(wer_rows):
        val = bench_wer["models"][key]["conditions"]["clean"]["wer_pct"]
        ry = pa_y + 72 + idx * 51
        bar_w = max(8.0, track_w * (val / max_wer))
        lbl_weight = "600" if is_humming else "400"
        lbl_col = t["ink"] if is_humming else t["muted"]
        val_col = fill_col if is_humming else t["muted"]
        panel_a.append(
            f'  <text x="{pa_x + 24}" y="{ry}" font-family="{SANS}" font-size="13.5" font-weight="{lbl_weight}" fill="{lbl_col}">{html.escape(label)}</text>\n'
            f'  <text x="{pa_x + pa_w - 24}" y="{ry}" text-anchor="end" font-family="{MONO}" font-size="13.5" font-weight="700" fill="{val_col}">{val:.2f}%</text>\n'
            f'  <rect x="{pa_x + 24}" y="{ry + 9}" width="{track_w}" height="12" rx="3" fill="{t["recessed"]}"/>\n'
            f'  <rect x="{pa_x + 24}" y="{ry + 9}" width="{bar_w:.1f}" height="12" rx="3" fill="{fill_col}"/>\n'
        )

    # Panel B: Transcription Speed (RTF, lower is faster)
    pb_x, pb_y, pb_w, pb_h = 812, 128, 736, 336
    rtf_rows = [
        ("Humming Lite (CPU)", "humming_lite", t["ok"], True),
        ("Humming Fast (CPU)", "humming_fast", t["accent"], True),
        ("faster-whisper large-v3-turbo (T4 GPU)", "faster_whisper_large_v3_turbo_gpu", t["bar_neutral"], False),
        ("Humming Multi (CPU)", "humming_multi", t["accent"], True),
        ("Humming Best (CPU)", "humming_best", t["accent"], True),
        ("faster-whisper small.en (CPU)", "faster_whisper_small_en_cpu", t["bar_neutral"], False),
    ]
    panel_b = [
        f'  <rect x="{pb_x}" y="{pb_y}" width="{pb_w}" height="{pb_h}" rx="6" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1"/>\n',
        f'  <text x="{pb_x + 24}" y="{pb_y + 30}" font-family="{MONO}" font-size="11.5" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">PANEL B · TRANSCRIPTION SPEED (RTF, LOWER IS FASTER)</text>\n',
        f'  <text x="{pb_x + pb_w - 24}" y="{pb_y + 30}" text-anchor="end" font-family="{MONO}" font-size="11" fill="{t["muted"]}">Real-Time Factor</text>\n',
        f'  <line x1="{pb_x}" y1="{pb_y + 44}" x2="{pb_x + pb_w}" y2="{pb_y + 44}" stroke="{t["border"]}" stroke-width="1"/>\n',
    ]
    max_rtf = 0.36
    for idx, (label, key, fill_col, is_humming) in enumerate(rtf_rows):
        val = bench_wer["models"][key]["conditions"]["clean"]["rtf"]
        val_disp = Decimal(str(val)).quantize(Decimal("0.001"), rounding=ROUND_HALF_UP)
        rt_mult = 1.0 / val
        ry = pb_y + 68 + idx * 43
        bar_w = max(8.0, track_w * (val / max_rtf))
        lbl_weight = "600" if is_humming else "400"
        lbl_col = t["ink"] if is_humming else t["muted"]
        val_col = fill_col if is_humming else t["muted"]
        panel_b.append(
            f'  <text x="{pb_x + 24}" y="{ry}" font-family="{SANS}" font-size="13.5" font-weight="{lbl_weight}" fill="{lbl_col}">{html.escape(label)}</text>\n'
            f'  <text x="{pb_x + pb_w - 24}" y="{ry}" text-anchor="end" font-family="{MONO}" font-size="13" font-weight="700" fill="{val_col}">{val_disp} RTF ({rt_mult:.1f}× RT)</text>\n'
            f'  <rect x="{pb_x + 24}" y="{ry + 8}" width="{track_w}" height="10" rx="3" fill="{t["recessed"]}"/>\n'
            f'  <rect x="{pb_x + 24}" y="{ry + 8}" width="{bar_w:.1f}" height="10" rx="3" fill="{fill_col}"/>\n'
        )

    # Panel C: Bottom full-width container split into FastAnything WASM Speedups (left) + DevVocab A/B (right)
    pc_x, pc_y, pc_w, pc_h = 52, 482, 1496, 316
    split_x = 800
    panel_c = [
        f'  <rect x="{pc_x}" y="{pc_y}" width="{pc_w}" height="{pc_h}" rx="6" fill="{t["card"]}" stroke="{t["border_strong"]}" stroke-width="1"/>\n',
        f'  <line x1="{split_x}" y1="{pc_y}" x2="{split_x}" y2="{pc_y + pc_h}" stroke="{t["border"]}" stroke-width="1"/>\n',
        f'  <text x="{pc_x + 24}" y="{pc_y + 30}" font-family="{MONO}" font-size="11.5" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">PANEL C1 · FASTANYTHING WASM SPEEDUPS</text>\n',
        f'  <text x="{split_x - 24}" y="{pc_y + 30}" text-anchor="end" font-family="{MONO}" font-size="11" fill="{t["muted"]}">log10 scale · 100% Rust/WASM parity</text>\n',
        f'  <line x1="{pc_x}" y1="{pc_y + 44}" x2="{pc_x + pc_w}" y2="{pc_y + 44}" stroke="{t["border"]}" stroke-width="1"/>\n',
    ]

    # Left block: FastAnything WASM Speedups (sorted descending by speedup_x)
    fast_sorted = sorted(bench_fast["results"], key=lambda r: r["speedup_x"], reverse=True)
    name_map = {
        "Autocorrect": "8k BK-Tree Autocorrect",
        "Bangla": "Bangla 200-Sentence",
        "VAD": "10s VAD Framing",
    }
    wasm_track_w = (split_x - pc_x) - 48  # 700
    max_log = math.log10(300.0)
    for idx, row in enumerate(fast_sorted):
        short_name = next((v for k, v in name_map.items() if k in row["workload"]), row["workload"])
        sp = row["speedup_x"]
        bef = row["before_us"]
        aft = row["after_us"]
        ry = pc_y + 74 + idx * 64
        bar_w = max(14.0, wasm_track_w * (math.log10(max(1.01, sp)) / max_log))
        bar_col = t["accent"] if sp >= 5.0 else t["ink"]
        pill_bg = t["accent_tint"] if sp >= 5.0 else t["recessed"]
        pill_fg = t["accent_ink"] if sp >= 5.0 else t["ink"]
        panel_c.append(
            f'  <text x="{pc_x + 24}" y="{ry}" font-family="{SANS}" font-size="14" font-weight="600" fill="{t["ink"]}">{html.escape(short_name)}</text>\n'
            f'  <text x="{split_x - 122}" y="{ry}" text-anchor="end" font-family="{MONO}" font-size="12" fill="{t["muted"]}">{bef:.2f} → {aft:.2f} us/op</text>\n'
            f'  <rect x="{split_x - 110}" y="{ry - 15}" width="86" height="22" rx="4" fill="{pill_bg}" stroke="{t["border"]}" stroke-width="1"/>\n'
            f'  <text x="{split_x - 67}" y="{ry}" text-anchor="middle" font-family="{MONO}" font-size="12" font-weight="700" fill="{pill_fg}">{sp:.2f}×</text>\n'
            f'  <rect x="{pc_x + 24}" y="{ry + 11}" width="{wasm_track_w}" height="14" rx="3" fill="{t["recessed"]}"/>\n'
            f'  <rect x="{pc_x + 24}" y="{ry + 11}" width="{bar_w:.1f}" height="14" rx="3" fill="{bar_col}"/>\n'
        )
    # Log10 scale axis at bottom of C1
    axis_y = pc_y + 276
    panel_c.append(
        f'  <line x1="{pc_x + 24}" y1="{axis_y}" x2="{pc_x + 24 + wasm_track_w}" y2="{axis_y}" stroke="{t["border"]}" stroke-width="1"/>\n'
    )
    for tick_val, tick_lbl in ((1.0, "1×"), (10.0, "10×"), (100.0, "100×"), (300.0, "300×")):
        tx = pc_x + 24 + wasm_track_w * (math.log10(tick_val) / max_log)
        anchor = "start" if tick_val == 1.0 else ("end" if tick_val == 300.0 else "middle")
        panel_c.append(
            f'  <line x1="{tx:.1f}" y1="{axis_y - 3}" x2="{tx:.1f}" y2="{axis_y + 3}" stroke="{t["border_strong"]}" stroke-width="1"/>\n'
            f'  <text x="{tx:.1f}" y="{axis_y + 18}" text-anchor="{anchor}" font-family="{MONO}" font-size="11" fill="{t["muted"]}">{tick_lbl}</text>\n'
        )

    # Right block: DevVocab A/B (v3-ab-gate.json)
    ab_date = bench_ab["date_utc"][:10]
    ab_fast = bench_ab["models"]["humming_fast"]["vocab_ab"]
    ab_best = bench_ab["models"]["humming_best"]["vocab_ab"]
    ab_rows = [
        ("Humming Fast (110M CPU)", ab_fast["tech_dev_vocab"]),
        ("Humming Best (0.6B CPU)", ab_best["tech_dev_vocab"]),
    ]
    panel_c.append(
        f'  <text x="{split_x + 24}" y="{pc_y + 30}" font-family="{MONO}" font-size="11.5" font-weight="700" letter-spacing="1.0" fill="{t["accent_ink"]}">PANEL C2 · DEVVOCAB A/B (v3-ab-gate.json, {html.escape(ab_date)})</text>\n'
        f'  <text x="{pc_x + pc_w - 24}" y="{pc_y + 30}" text-anchor="end" font-family="{MONO}" font-size="11" fill="{t["muted"]}">Tech terms WER %</text>\n'
    )
    ab_track_w = 576.0
    max_ab_wer = 18.0
    for idx, (m_label, stats) in enumerate(ab_rows):
        raw_w = stats["asr_raw_wer"]
        aft_w = stats["after_vocab_wer"]
        dlt_w = stats["delta_wer"]
        by = pc_y + 72 + idx * 84
        raw_bw = ab_track_w * (raw_w / max_ab_wer)
        aft_bw = ab_track_w * (aft_w / max_ab_wer)
        panel_c.append(
            f'  <text x="{split_x + 24}" y="{by}" font-family="{SANS}" font-size="14" font-weight="600" fill="{t["ink"]}">{html.escape(m_label)}</text>\n'
            f'  <text x="{pc_x + pc_w - 114}" y="{by}" text-anchor="end" font-family="{MONO}" font-size="13" font-weight="600" fill="{t["ink"]}">{raw_w:.2f}% → {aft_w:.2f}%</text>\n'
            f'  <rect x="{pc_x + pc_w - 102}" y="{by - 15}" width="78" height="22" rx="4" fill="{t["ok_tint"]}" stroke="{t["border"]}" stroke-width="1"/>\n'
            f'  <text x="{pc_x + pc_w - 63}" y="{by}" text-anchor="middle" font-family="{MONO}" font-size="12" font-weight="700" fill="{t["ok"]}">{dlt_w:.2f}%</text>\n'
            # Raw bar
            f'  <text x="{split_x + 24}" y="{by + 23}" font-family="{MONO}" font-size="11" fill="{t["muted"]}">ASR raw</text>\n'
            f'  <rect x="{split_x + 116}" y="{by + 13}" width="{ab_track_w:.0f}" height="10" rx="3" fill="{t["recessed"]}"/>\n'
            f'  <rect x="{split_x + 116}" y="{by + 13}" width="{raw_bw:.1f}" height="10" rx="3" fill="{t["bar_neutral"]}"/>\n'
            # After DevVocab bar
            f'  <text x="{split_x + 24}" y="{by + 42}" font-family="{MONO}" font-size="11" font-weight="600" fill="{t["ok"]}">+ DevVocab</text>\n'
            f'  <rect x="{split_x + 116}" y="{by + 32}" width="{ab_track_w:.0f}" height="10" rx="3" fill="{t["recessed"]}"/>\n'
            f'  <rect x="{split_x + 116}" y="{by + 32}" width="{aft_bw:.1f}" height="10" rx="3" fill="{t["ok"]}"/>\n'
        )

    # Bottom regression & methodology note inside C2
    note_y = pc_y + 240
    fast_cln = ab_fast["clean"]["after_vocab_wer"]
    fast_oth = ab_fast["test_other"]["after_vocab_wer"]
    best_cln = ab_best["clean"]["after_vocab_wer"]
    best_oth = ab_best["test_other"]["after_vocab_wer"]
    panel_c.append(
        f'  <rect x="{split_x + 24}" y="{note_y}" width="700" height="58" rx="4" fill="{t["recessed"]}" stroke="{t["border"]}" stroke-width="1"/>\n'
        f'  <circle cx="{split_x + 40}" cy="{note_y + 20}" r="4" fill="{t["ok"]}"/>\n'
        f'  <text x="{split_x + 52}" y="{note_y + 24}" font-family="{MONO}" font-size="12" font-weight="600" fill="{t["ok"]}">'
        f'0.00% clean/other regression (Fast {fast_cln:.2f}%/{fast_oth:.2f}%, Best {best_cln:.2f}%/{best_oth:.2f}%)</text>\n'
        f'  <text x="{split_x + 40}" y="{note_y + 45}" font-family="{SANS}" font-size="11.5" fill="{t["muted"]}">'
        f'Note: v3 A/B gate used gTTS fallback corpus (vs. v2.1 edge-tts); raw &amp; DevVocab paired on identical WAVs.</text>\n'
    )

    svg = svg_open(w, h, t) + header + "".join(panel_a) + "".join(panel_b) + "".join(panel_c) + "</svg>\n"
    out = os.path.join(root, f"docs/showcase-benchmarks-{mode}.png")
    render_svg(svg, out, w, h)
    return out, (w, h)


def main():
    default_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    ap = argparse.ArgumentParser(description="Render v3.0 visual showcase PNGs in dark & light themes.")
    ap.add_argument("root", nargs="?", default=default_root, help="Repository root (default: auto-detected)")
    args = ap.parse_args()

    bench_wer = load_json(os.path.join(args.root, "docs/bench/v2-colab-multicondition-wer.json"))
    bench_ab = load_json(os.path.join(args.root, "docs/bench/v3-ab-gate.json"))
    bench_fast = load_json(os.path.join(args.root, "docs/bench/v3-fastanything-bench.json"))

    outputs = []
    for mode in ("dark", "light"):
        outputs.append(render_platforms(args.root, mode))
        outputs.append(render_pipeline(args.root, mode, bench_fast))
        outputs.append(render_benchmarks(args.root, mode, bench_wer, bench_ab, bench_fast))

    for path, size in outputs:
        print(f"wrote {os.path.relpath(path, args.root)} ({size[0]}x{size[1]})")


if __name__ == "__main__":
    main()
