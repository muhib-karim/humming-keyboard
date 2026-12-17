#!/usr/bin/env python3
"""Render Atelier Ink & Alabaster brand graphics from real repo captures.

Outputs:
  - docs/banner.png (1600x640)
  - docs/social-preview.png (1280x640)
  - docs/poster.png (1600x2000)
  - play/graphics/feature-graphic-1024x500.png (1024x500)

Uses Python stdlib + rsvg-convert (librsvg2-bin) with zero heavy glow blobs.
"""
import argparse
import base64
import html
import os
import shutil
import struct
import subprocess
import textwrap

SERIF = "Noto Serif, Liberation Serif, DejaVu Serif, serif"
SANS = "Liberation Sans, DejaVu Sans, sans-serif"
MONO = "Liberation Mono, DejaVu Sans Mono, monospace"

# Atelier Obsidian Velour tokens (DESIGN.md v3.0 / docs/BRAND.md)
BG = "#0E0D0F"
SURFACE = "#161518"
LINE = "#2A2730"
LINE_STRONG = "#3E3A46"
FG = "#F4F1EC"
MUTED = "#A39D95"
ACCENT = "#E56B8A"
ACCENT_STRONG = "#C23E61"
ACCENT_INK = "#EE7D99"
OK = "#56D496"


def read_png_b64_and_size(path):
    with open(path, "rb") as fh:
        data = fh.read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"Expected PNG image: {path}")
    w, h = struct.unpack(">II", data[16:24])
    return base64.b64encode(data).decode("ascii"), w, h


def svg_header(w, h, defs=""):
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">\n'
        f"  <defs>\n"
        f'    <filter id="matteShadow" x="-15%" y="-15%" width="140%" height="140%">\n'
        f'      <feDropShadow dx="0" dy="14" stdDeviation="16" flood-color="#000000" flood-opacity="0.52"/>\n'
        f"    </filter>\n"
        f"{defs}"
        f"  </defs>\n"
        f'  <rect width="{w}" height="{h}" fill="{BG}"/>\n'
    )


def approx_char_px(size, mono=False):
    return size * (0.61 if mono else 0.54)


def icon_block(root, x, y, sz, clip_id="iconClip"):
    b64, _, _ = read_png_b64_and_size(os.path.join(root, "play/graphics/icon-512.png"))
    rx = round(sz * 0.22)
    clip = f'    <clipPath id="{clip_id}"><rect x="{x}" y="{y}" width="{sz}" height="{sz}" rx="{rx}"/></clipPath>\n'
    el = (
        f'  <image x="{x}" y="{y}" width="{sz}" height="{sz}" '
        f'href="data:image/png;base64,{b64}" clip-path="url(#{clip_id})" preserveAspectRatio="xMidYMid slice"/>\n'
        f'  <rect x="{x}" y="{y}" width="{sz}" height="{sz}" rx="{rx}" fill="none" stroke="{LINE_STRONG}" stroke-width="1"/>\n'
    )
    return clip, el


def device_frame(path, x, y, *, target_w=None, target_h=None, pad=8, outer_r=26, inner_r=20, clip_id="devClip"):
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
    clip = f'    <clipPath id="{clip_id}"><rect x="{ix}" y="{iy}" width="{inner_w}" height="{inner_h}" rx="{inner_r}"/></clipPath>\n'
    el = (
        f'  <g filter="url(#matteShadow)">\n'
        f'    <rect x="{x}" y="{y}" width="{fw}" height="{fh}" rx="{outer_r}" fill="{SURFACE}" stroke="{LINE_STRONG}" stroke-width="1.5"/>\n'
        f'    <image x="{ix}" y="{iy}" width="{inner_w}" height="{inner_h}" href="data:image/png;base64,{b64}" clip-path="url(#{clip_id})" preserveAspectRatio="xMidYMid meet"/>\n'
        f"  </g>\n"
    )
    return clip, el


def waveform_svg(x0, y_mid, bars=16, step=9):
    heights = [8, 16, 26, 14, 32, 20, 12, 24, 14, 28, 18, 10, 22, 12, 24, 12]
    out = []
    for i in range(bars):
        bh = heights[i % len(heights)]
        x = x0 + i * step
        y = y_mid - bh // 2
        fill = ACCENT if i % 3 == 1 else ACCENT_STRONG
        out.append(f'  <rect x="{x}" y="{y}" width="4" height="{bh}" rx="2" fill="{fill}"/>')
    return "\n".join(out) + "\n"


def chips_svg(x0, y, items, *, font_size=14, h=34, gap=10):
    cx = x0
    parts = []
    for label in items:
        cw = round(len(label) * approx_char_px(font_size, mono=True) + 28)
        parts.append(
            f'  <rect x="{cx}" y="{y}" width="{cw}" height="{h}" rx="4" fill="{SURFACE}" stroke="{LINE_STRONG}" stroke-width="1"/>'
        )
        parts.append(
            f'  <text x="{cx + cw / 2:.1f}" y="{y + h * 0.66:.1f}" text-anchor="middle" '
            f'font-family="{MONO}" font-size="{font_size}" font-weight="600" fill="{FG}">{html.escape(label)}</text>'
        )
        cx += cw + gap
    return "\n".join(parts) + "\n", cx


def status_pill_svg(x, y, text, *, font_size=13, h=32):
    w = round(len(text) * approx_char_px(font_size, mono=True) + 40)
    return (
        f'  <rect x="{x}" y="{y}" width="{w}" height="{h}" rx="4" fill="{SURFACE}" stroke="{LINE_STRONG}" stroke-width="1"/>\n'
        f'  <circle cx="{x + 15}" cy="{y + h / 2:.1f}" r="4" fill="{OK}"/>\n'
        f'  <text x="{x + 27}" y="{y + h * 0.66:.1f}" font-family="{MONO}" font-size="{font_size}" font-weight="600" fill="{FG}">{html.escape(text)}</text>\n',
        w,
    )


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
        raise RuntimeError(f"rsvg-convert failed for {out_path}: {proc.stderr.decode('utf-8', 'replace')}")


def render_banner(root):
    w, h = 1600, 640
    c_icon, el_icon = icon_block(root, 68, 60, 64, "bannerIcon")
    c_desk, el_desk = device_frame(
        os.path.join(root, "docs/screenshots/desktop_home_dark.png"),
        930, 56, target_w=465, pad=7, outer_r=14, inner_r=10, clip_id="bannerDesk",
    )
    c_ios, el_ios = device_frame(
        os.path.join(root, "docs/screenshots/ios_dictate_dark.png"),
        1346, 126, target_h=430, pad=7, outer_r=26, inner_r=20, clip_id="bannerIos",
    )
    c_and, el_and = device_frame(
        os.path.join(root, "docs/screenshots/emulator_keyboard.png"),
        1120, 104, target_h=470, pad=7, outer_r=26, inner_r=20, clip_id="bannerAnd",
    )
    pill_svg, _ = status_pill_svg(402, 76, "v3.0  ·  OFFLINE BY DEFAULT  ·  APACHE-2.0", font_size=13, h=32)
    chips, end_cx = chips_svg(68, 424, ("Android", "iOS", "Windows", "macOS", "Linux"), font_size=14, h=34, gap=10)

    body = (
        f'  <rect x="24" y="24" width="{w - 48}" height="{h - 48}" rx="6" fill="none" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <rect x="24" y="24" width="{w - 48}" height="3" rx="1.5" fill="{ACCENT_STRONG}"/>\n'
        f"{el_icon}"
        f'  <text x="150" y="108" font-family="{SERIF}" font-size="46" font-weight="700" fill="{FG}">Humming</text>\n'
        f"{pill_svg}"
        f'  <line x1="68" y1="146" x2="882" y2="146" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <text x="68" y="220" font-family="{SERIF}" font-size="60" font-weight="600" letter-spacing="-1.2" fill="{FG}">Speak naturally.</text>\n'
        f'  <text x="68" y="288" font-family="{SERIF}" font-size="60" font-weight="600" letter-spacing="-1.2" fill="{ACCENT}">Typed on your silicon.</text>\n'
        f'  <text x="68" y="346" font-family="{SANS}" font-size="19" fill="{MUTED}">Parakeet offline ASR · FastAnything core · Dual-Track Meetings · 127.0.0.1 MCP</text>\n'
        f'  <text x="68" y="378" font-family="{SANS}" font-size="19" fill="{MUTED}">8.9 MB Win · Zero account · Zero telemetry · Zero word caps</text>\n'
        f"{chips}"
        f"{waveform_svg(end_cx + 12, 441, bars=16, step=9)}"
        f'  <rect x="68" y="486" width="814" height="88" rx="4" fill="{SURFACE}" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <line x1="339" y1="486" x2="339" y2="574" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <line x1="610" y1="486" x2="610" y2="574" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <text x="90" y="523" font-family="{MONO}" font-size="22" font-weight="700" fill="{OK}">0.31% WER</text>\n'
        f'  <text x="90" y="551" font-family="{SANS}" font-size="14" fill="{MUTED}">Best 0.6B int8 CPU (test-clean)</text>\n'
        f'  <text x="361" y="523" font-family="{MONO}" font-size="22" font-weight="700" fill="{ACCENT}">0.030 RTF</text>\n'
        f'  <text x="361" y="551" font-family="{SANS}" font-size="14" fill="{MUTED}">Fast 110M CPU · 0.93% WER</text>\n'
        f'  <text x="632" y="523" font-family="{MONO}" font-size="22" font-weight="700" fill="{FG}">1.08% WER</text>\n'
        f'  <text x="632" y="551" font-family="{SANS}" font-size="14" fill="{MUTED}">Multi 25 EU (test-other)</text>\n'
        f"{el_desk}{el_ios}{el_and}"
        "</svg>\n"
    )
    out = os.path.join(root, "docs/banner.png")
    render_svg(svg_header(w, h, c_icon + c_desk + c_ios + c_and) + body, out, w, h)
    return out, (w, h)


def render_social(root):
    w, h = 1280, 640
    c_icon, el_icon = icon_block(root, 60, 60, 60, "socialIcon")
    c_ios, el_ios = device_frame(
        os.path.join(root, "docs/screenshots/ios_dictate_dark.png"),
        1004, 86, target_h=476, pad=7, outer_r=26, inner_r=20, clip_id="socialIos",
    )
    c_and, el_and = device_frame(
        os.path.join(root, "docs/screenshots/emulator_keyboard.png"),
        762, 58, target_h=522, pad=7, outer_r=26, inner_r=20, clip_id="socialAnd",
    )
    pill_svg, _ = status_pill_svg(60, 140, "v3.0  ·  OFFLINE BY DEFAULT  ·  APACHE-2.0", font_size=13, h=30)
    chips, _ = chips_svg(60, 424, ("Android", "iOS", "Windows", "macOS", "Linux"), font_size=13, h=32, gap=8)

    body = (
        f'  <rect x="22" y="22" width="{w - 44}" height="{h - 44}" rx="6" fill="none" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <rect x="22" y="22" width="{w - 44}" height="3" rx="1.5" fill="{ACCENT_STRONG}"/>\n'
        f"{el_icon}"
        f'  <text x="138" y="104" font-family="{SERIF}" font-size="44" font-weight="700" fill="{FG}">Humming</text>\n'
        f"{pill_svg}"
        f'  <text x="60" y="238" font-family="{SERIF}" font-size="52" font-weight="600" letter-spacing="-1.1" fill="{FG}">Speak naturally.</text>\n'
        f'  <text x="60" y="298" font-family="{SERIF}" font-size="52" font-weight="600" letter-spacing="-1.1" fill="{ACCENT}">Typed on your silicon.</text>\n'
        f'  <text x="60" y="354" font-family="{SANS}" font-size="18" fill="{MUTED}">Parakeet offline ASR · FastAnything · Botless Meetings · MCP</text>\n'
        f'  <text x="60" y="384" font-family="{SANS}" font-size="18" fill="{MUTED}">Zero account · Zero telemetry · Zero word caps</text>\n'
        f"{chips}"
        f'  <rect x="60" y="486" width="664" height="88" rx="4" fill="{SURFACE}" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <line x1="281" y1="486" x2="281" y2="574" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <line x1="502" y1="486" x2="502" y2="574" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <text x="80" y="523" font-family="{MONO}" font-size="20" font-weight="700" fill="{OK}">0.31% WER</text>\n'
        f'  <text x="80" y="550" font-family="{SANS}" font-size="13" fill="{MUTED}">Best 0.6B int8 CPU</text>\n'
        f'  <text x="301" y="523" font-family="{MONO}" font-size="20" font-weight="700" fill="{ACCENT}">0.030 RTF</text>\n'
        f'  <text x="301" y="550" font-family="{SANS}" font-size="13" fill="{MUTED}">Fast 110M · 0.93% WER</text>\n'
        f'  <text x="522" y="523" font-family="{MONO}" font-size="20" font-weight="700" fill="{FG}">8.9 MB Win</text>\n'
        f'  <text x="522" y="550" font-family="{SANS}" font-size="13" fill="{MUTED}">Apache-2.0 · 5 platforms</text>\n'
        f"{el_ios}{el_and}"
        "</svg>\n"
    )
    out = os.path.join(root, "docs/social-preview.png")
    render_svg(svg_header(w, h, c_icon + c_ios + c_and) + body, out, w, h)
    return out, (w, h)


def poster_card_svg(x, y, w, h, kicker, title, body_text):
    wrapped = textwrap.wrap(body_text, width=56)[:4]
    lines = "".join(
        f'  <text x="{x + 30}" y="{y + 116 + idx * 28}" font-family="{SANS}" font-size="19" fill="{MUTED}">{html.escape(line)}</text>\n'
        for idx, line in enumerate(wrapped)
    )
    return (
        f'  <text x="{x + 30}" y="{y + 42}" font-family="{MONO}" font-size="13" font-weight="700" letter-spacing="1.2" fill="{ACCENT_INK}">{html.escape(kicker)}</text>\n'
        f'  <text x="{x + 30}" y="{y + 78}" font-family="{SERIF}" font-size="27" font-weight="600" fill="{FG}">{html.escape(title)}</text>\n'
        f"{lines}"
    )


def render_poster(root):
    w, h = 1600, 2000
    c_icon, el_icon = icon_block(root, 80, 74, 86, "posterIcon")
    c_mtg, el_mtg = device_frame(
        os.path.join(root, "docs/screenshots/desktop_meetings_dark.png"),
        80, 586, target_w=850, pad=8, outer_r=16, inner_r=11, clip_id="posterMtg",
    )
    c_ios, el_ios = device_frame(
        os.path.join(root, "docs/screenshots/ios_dictate_dark.png"),
        1266, 622, target_h=546, pad=8, outer_r=28, inner_r=22, clip_id="posterIos",
    )
    c_and, el_and = device_frame(
        os.path.join(root, "docs/screenshots/emulator_keyboard.png"),
        966, 566, target_h=602, pad=8, outer_r=28, inner_r=22, clip_id="posterAnd",
    )
    pill_svg, _ = status_pill_svg(1024, 98, "v3.0  ·  OFFLINE BY DEFAULT  ·  APACHE-2.0", font_size=15, h=38)
    chips, end_cx = chips_svg(80, 464, ("Android", "iOS", "Windows", "macOS", "Linux"), font_size=16, h=40, gap=12)

    cards = [
        ("01 · MEETINGS", "Dual-Track Botless Meetings + Catch Me Up",
         "Zero call bots. Captures your mic [You] and OS loopback or monitor [Remote] simultaneously, with speaker filters, Markdown digests, and 10m Catch Me Up."),
        ("02 · DEVELOPER API", "Loopback MCP (127.0.0.1, 8 tools) & HTTP API",
         "Opt-in Bearer-authenticated JSON-RPC 2.0 POST /mcp server plus /v1/transcribe, /v1/cleanup, /v1/meetings, and /v1/history for Claude and Cursor."),
        ("03 · CORE & DSP", "FastAnything (humming-core-fast) & Sinc DSP",
         "Zero-HashMap Avro Bangla phonetic engine, BK-tree autocorrect, vocab.rs developer fusion, 80 Hz high-pass filter, and Hann-windowed sinc resampling."),
        ("04 · VOICE & MOBILE", "Command Mode, Whisper Mode & Mobile IME",
         "Ctrl/Cmd+Shift+E selection rewrite via Ollama, BYOK, or VoiceEdit; -54 dB Whisper Mode auto-gain; plus full FlorisBoard Android IME and iOS extension."),
    ]
    gx, gy, gw, gh = 80, 1236, 1440, 424
    cw, ch = gw // 2, gh // 2
    card_svgs = (
        f'  <rect x="{gx}" y="{gy}" width="{gw}" height="{gh}" rx="6" fill="{SURFACE}" stroke="{LINE}" stroke-width="1.5"/>\n'
        f'  <line x1="{gx + cw}" y1="{gy}" x2="{gx + cw}" y2="{gy + gh}" stroke="{LINE}" stroke-width="1.5"/>\n'
        f'  <line x1="{gx}" y1="{gy + ch}" x2="{gx + gw}" y2="{gy + ch}" stroke="{LINE}" stroke-width="1.5"/>\n'
    )
    for idx, (kicker, title, text_body) in enumerate(cards):
        col, row = idx % 2, idx // 2
        card_svgs += poster_card_svg(gx + col * cw, gy + row * ch, cw, ch, kicker, title, text_body)

    my, mh = 1704, 174
    metrics = [
        ("0.31% WER", "Parakeet 0.6B v2 Best (CPU)", "LibriSpeech test-clean (n=30)", OK),
        ("0.030 RTF", "Parakeet 110M Fast (0.93%)", "11x faster than small.en CPU", ACCENT),
        ("1.08% WER", "Parakeet 0.6B v3 Multi (25 EU)", "LibriSpeech test-other (n=30)", FG),
        ("$0 · Apache-2.0", "No account · No telemetry", "5 platforms · SHA-256 verified", OK),
    ]
    mw = gw // 4
    metric_svg = f'  <rect x="{gx}" y="{my}" width="{gw}" height="{mh}" rx="6" fill="{SURFACE}" stroke="{LINE_STRONG}" stroke-width="1.5"/>\n'
    for i, (val, l1, l2, col) in enumerate(metrics):
        if i > 0:
            metric_svg += f'  <line x1="{gx + i * mw}" y1="{my}" x2="{gx + i * mw}" y2="{my + mh}" stroke="{LINE}" stroke-width="1.5"/>\n'
        mx = gx + i * mw + 28
        metric_svg += (
            f'  <text x="{mx}" y="{my + 62}" font-family="{MONO}" font-size="32" font-weight="700" fill="{col}">{html.escape(val)}</text>\n'
            f'  <text x="{mx}" y="{my + 104}" font-family="{SANS}" font-size="18" font-weight="600" fill="{FG}">{html.escape(l1)}</text>\n'
            f'  <text x="{mx}" y="{my + 134}" font-family="{MONO}" font-size="14" fill="{MUTED}">{html.escape(l2)}</text>\n'
        )

    body = (
        f'  <rect x="28" y="28" width="{w - 56}" height="{h - 56}" rx="8" fill="none" stroke="{LINE}" stroke-width="1.5"/>\n'
        f'  <rect x="28" y="28" width="{w - 56}" height="4" rx="2" fill="{ACCENT_STRONG}"/>\n'
        f"{el_icon}"
        f'  <text x="188" y="136" font-family="{SERIF}" font-size="60" font-weight="700" fill="{FG}">Humming</text>\n'
        f"{pill_svg}"
        f'  <text x="80" y="274" font-family="{SERIF}" font-size="80" font-weight="600" letter-spacing="-1.6" fill="{FG}">Speak naturally.</text>\n'
        f'  <text x="80" y="364" font-family="{SERIF}" font-size="80" font-weight="600" letter-spacing="-1.6" fill="{ACCENT}">Typed on your silicon.</text>\n'
        f'  <text x="80" y="426" font-family="{SANS}" font-size="24" fill="{MUTED}">Private voice keyboard, FastAnything core, dual-track Meeting Notepad &amp; loopback MCP.</text>\n'
        f"{chips}"
        f"{waveform_svg(end_cx + 18, 484, bars=22, step=11)}"
        f"{el_mtg}{el_ios}{el_and}"
        f"{card_svgs}"
        f"{metric_svg}"
        f'  <text x="80" y="1934" font-family="{MONO}" font-size="17" fill="{MUTED}">muhib-karim.github.io/humming-keyboard   ·   github.com/muhib-karim/humming-keyboard   ·   AMD EPYC 7B12 &amp; NVIDIA Tesla T4 bench</text>\n'
        "</svg>\n"
    )
    out = os.path.join(root, "docs/poster.png")
    render_svg(svg_header(w, h, c_icon + c_mtg + c_ios + c_and) + body, out, w, h)
    return out, (w, h)


def render_feature_graphic(root):
    w, h = 1024, 500
    c_icon, el_icon = icon_block(root, 56, 54, 72, "featIcon")
    c_and, el_and = device_frame(
        os.path.join(root, "docs/screenshots/emulator_keyboard.png"),
        754, 34, target_h=432, pad=7, outer_r=24, inner_r=18, clip_id="featAnd",
    )
    body = (
        f'  <rect x="18" y="18" width="{w - 36}" height="{h - 36}" rx="6" fill="{SURFACE}" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <rect x="18" y="18" width="4" height="{h - 36}" rx="2" fill="{ACCENT_STRONG}"/>\n'
        f"{el_icon}"
        f'  <text x="148" y="96" font-family="{SERIF}" font-size="44" font-weight="700" fill="{FG}">Humming</text>\n'
        f'  <text x="148" y="122" font-family="{MONO}" font-size="12" font-weight="600" letter-spacing="1.4" fill="{ACCENT_INK}">OFFLINE VOICE KEYBOARD · v3.0</text>\n'
        f'  <line x1="56" y1="152" x2="700" y2="152" stroke="{LINE}" stroke-width="1"/>\n'
        f'  <text x="56" y="224" font-family="{SERIF}" font-size="52" font-weight="600" letter-spacing="-1.0" fill="{FG}">Speak naturally.</text>\n'
        f'  <text x="56" y="284" font-family="{SERIF}" font-size="52" font-weight="600" letter-spacing="-1.0" fill="{ACCENT}">Stays on your phone.</text>\n'
        f'  <text x="56" y="344" font-family="{SANS}" font-size="20" fill="{MUTED}">NVIDIA Parakeet offline · Edit by voice · Avro Bangla phonetic</text>\n'
        f'  <circle cx="62" cy="382" r="4" fill="{OK}"/>\n'
        f'  <text x="76" y="388" font-family="{MONO}" font-size="15" font-weight="600" fill="{OK}">Free · Zero ads · NetworkAuditTest · Apache-2.0</text>\n'
        f'  <text x="56" y="442" font-family="{SANS}" font-size="15" fill="{MUTED}">Android 8.0+ keyboard built on FlorisBoard</text>\n'
        f"{el_and}"
        "</svg>\n"
    )
    out = os.path.join(root, "play/graphics/feature-graphic-1024x500.png")
    render_svg(svg_header(w, h, c_icon + c_and) + body, out, w, h)
    return out, (w, h)


def main():
    default_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    ap = argparse.ArgumentParser(description="Render Humming Atelier banner, social preview, launch poster, and Play feature graphic.")
    ap.add_argument("root", nargs="?", default=default_root, help="Repository root (default: auto-detected)")
    args = ap.parse_args()
    for fn in (render_banner, render_social, render_poster, render_feature_graphic):
        path, size = fn(args.root)
        print(f"wrote {os.path.relpath(path, args.root)} ({size[0]}x{size[1]})")


if __name__ == "__main__":
    main()
