#!/usr/bin/env python3
"""Render Atelier Ink & Alabaster brand graphics, logos, badges, and store banners from real repo captures."""
import argparse, os, shutil, sys, textwrap

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from _svg_atelier import (  # noqa: E402
    DARK_THEME as T, MONO, SANS, SERIF, THEMES, chips_svg, device_frame, esc, icon_block,
    line, metric_strip, overlay_pill_svg, read_app_version, rect, render_svg, status_pill, svg_open, txt,
)
from generate_badges import render as render_badge_svg  # noqa: E402

PLATFORM_ICONS = {
    "android": '<path d="M5.5 9.2h9a1 1 0 0 1 1 1v4.6a1 1 0 0 1-1 1h-1v2a1 1 0 0 1-2 0v-2h-3v2a1 1 0 0 1-2 0v-2h-1a1 1 0 0 1-1-1v-4.6a1 1 0 0 1 1-1z"/><path d="M6.2 7.8A4.2 4.2 0 0 1 13.8 7.8"/><line x1="7.1" y1="3.4" x2="8.2" y2="5.1"/><line x1="12.9" y1="3.4" x2="11.8" y2="5.1"/><line x1="3.4" y1="10.2" x2="3.4" y2="14.2"/><line x1="16.6" y1="10.2" x2="16.6" y2="14.2"/>',
    "macos": '<rect x="3" y="3.8" width="14" height="9.8" rx="1.6"/><line x1="6.8" y1="16.4" x2="13.2" y2="16.4"/><line x1="10" y1="13.6" x2="10" y2="16.4"/><path d="M7.5 8.7h5" opacity="0.7"/>',
    "windows": '<rect x="3" y="3.5" width="6.2" height="5.8" rx="0.8"/><rect x="10.8" y="3.5" width="6.2" height="5.8" rx="0.8"/><rect x="3" y="10.7" width="6.2" height="5.8" rx="0.8"/><rect x="10.8" y="10.7" width="6.2" height="5.8" rx="0.8"/>',
    "linux": '<polyline points="3.5 6.8 7.6 10 3.5 13.2"/><line x1="9.4" y1="13.2" x2="16.2" y2="13.2"/><rect x="2" y="3.5" width="16" height="13" rx="2" opacity="0.45"/>',
    "ios": '<rect x="5.2" y="2.2" width="9.6" height="15.6" rx="2"/><line x1="8.4" y1="4.4" x2="11.6" y2="4.4"/><circle cx="10" cy="15.1" r="0.7" fill="currentColor"/>',
}

STORE_GLYPHS = {
    "github": '<circle cx="8" cy="8" r="5.6" fill="none" stroke="currentColor" stroke-width="1.35"/><path d="M5.6 11.4c0-1.2.8-1.9 2.4-1.9s2.4.7 2.4 1.9" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/><circle cx="6.5" cy="7.2" r="0.8" fill="currentColor"/><circle cx="9.5" cy="7.2" r="0.8" fill="currentColor"/>',
    "obtainium": '<circle cx="8" cy="8" r="5.5" fill="none" stroke="currentColor" stroke-width="1.35"/><path d="M8 4.8v5.2m0 0l-2.3-2.3M8 10l2.3-2.3" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"/>',
    "homebrew": '<rect x="3.5" y="4.5" width="7.2" height="8.2" rx="1.2" fill="none" stroke="currentColor" stroke-width="1.3"/><path d="M10.7 6.2h1.5a1.3 1.3 0 0 1 0 2.6h-1.5M5.3 4.5V3.4h3.6v1.1" fill="none" stroke="currentColor" stroke-width="1.25" stroke-linecap="round"/>',
    "scoop": '<path d="M3 9.2h7.6a2.4 2.4 0 0 1-2.4 2.4H5.4A2.4 2.4 0 0 1 3 9.2z" fill="none" stroke="currentColor" stroke-width="1.3"/><line x1="10.4" y1="8.8" x2="13.4" y2="5.2" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/>',
    "appimage": '<polygon points="8,2.2 13,5.1 13,10.9 8,13.8 3,10.9 3,5.1" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><circle cx="8" cy="8" r="1.8" fill="currentColor"/>',
    "altstore": '<polygon points="8,2.3 13.5,12.6 2.5,12.6" fill="none" stroke="currentColor" stroke-width="1.35" stroke-linejoin="round"/><line x1="5.3" y1="9.6" x2="10.7" y2="9.6" stroke="currentColor" stroke-width="1.25"/>',
    "komi": '<path d="M3.2 4.6h9.6l-.8 7.8H4z" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path d="M5.8 4.6a2.2 2.2 0 0 1 4.4 0" fill="none" stroke="currentColor" stroke-width="1.25"/>',
    "winget": '<rect x="2.8" y="2.8" width="4.5" height="4.5" rx="0.7" fill="currentColor"/><rect x="8.7" y="2.8" width="4.5" height="4.5" rx="0.7" fill="currentColor" opacity="0.7"/><rect x="2.8" y="8.7" width="4.5" height="4.5" rx="0.7" fill="currentColor" opacity="0.7"/><rect x="8.7" y="8.7" width="4.5" height="4.5" rx="0.7" fill="currentColor"/>',
    "macupdate": '<circle cx="8" cy="8" r="5.5" fill="none" stroke="currentColor" stroke-width="1.35"/><path d="M5.3 8.1l1.9 2 3.5-3.9" fill="none" stroke="currentColor" stroke-width="1.35" stroke-linecap="round" stroke-linejoin="round"/>',
    "fdroid": '<rect x="3.4" y="4.2" width="9.2" height="8.2" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.3"/><line x1="5.6" y1="2.4" x2="6.6" y2="4.2" stroke="currentColor" stroke-width="1.25" stroke-linecap="round"/><line x1="10.4" y1="2.4" x2="9.4" y2="4.2" stroke="currentColor" stroke-width="1.25" stroke-linecap="round"/><circle cx="6.2" cy="8.2" r="0.9" fill="currentColor"/><circle cx="9.8" cy="8.2" r="0.9" fill="currentColor"/>',
    "play": '<polygon points="4.3,2.8 13,8 4.3,13.2" fill="none" stroke="currentColor" stroke-width="1.35" stroke-linejoin="round"/>',
    "linuxpkg": '<rect x="3" y="3.5" width="10" height="9" rx="1.4" fill="none" stroke="currentColor" stroke-width="1.3"/><line x1="3" y1="6.8" x2="13" y2="6.8" stroke="currentColor" stroke-width="1.2"/><circle cx="5.4" cy="5.1" r="0.6" fill="currentColor"/>',
}


def stats_for(t):
    return [
        ("0.31% WER", "Parakeet 0.6B CPU", t["ok"]),
        ("8.7 MB", "Win x64 installer", t["accent"]),
        ("0 TELEMETRY", "100% offline default", t["ink"]),
    ]


def logo_mark_inner(x, y, sz):
    s = sz / 64.0
    bars = [
        (13, 26, 5, 12, 2.5),
        (21.5, 20, 5, 24, 2.5),
        (29.5, 13, 5, 38, 2.5),
        (37.5, 20, 5, 24, 2.5),
        (46, 26, 5, 12, 2.5),
    ]
    rects = "".join(
        f'<rect x="{bx}" y="{by}" width="{bw}" height="{bh}" rx="{rx}"/>'
        for bx, by, bw, bh, rx in bars
    )
    return (
        f'  <g transform="translate({x},{y}) scale({s:.5f})">\n'
        f'    <rect width="64" height="64" rx="14" fill="url(#humLogoGrad)"/>\n'
        f'    <g fill="#FFFFFF">{rects}</g>\n'
        f'  </g>\n'
    )


def render_banner(root, mode="dark"):
    ver, _ = read_app_version(root)
    w, h, t, is_dark = 1600, 640, THEMES[mode], mode == "dark"
    desk_shot = "desktop_home_dark.png" if is_dark else "desktop_home.png"
    ios_shot = "ios_dictate_dark.png" if is_dark else "ios_dictate.png"
    c_icon, el_icon = icon_block(root, 56, 56, 56, t, f"bannerIcon_{mode}")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots", desk_shot), 750, 200, t, target_w=396, pad=5, outer_r=12, inner_r=8, clip_id=f"bannerDesk_{mode}")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 1162, 148, t, target_h=390, pad=5, outer_r=22, inner_r=17, clip_id=f"bannerAnd_{mode}")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots", ios_shot), 1356, 148, t, target_h=390, pad=5, outer_r=22, inner_r=17, clip_id=f"bannerIos_{mode}")
    pill_svg, _ = status_pill(358, 68, f"v{ver} · 5 PLATFORMS · APACHE-2.0", t, font_size=12, h=32)
    bx, by, bw, bh = 732, 56, 822, 528
    body = (el_icon + txt(126, 96, "Humming", SERIF, 40, t["ink"], "700") + pill_svg + line(56, 132, 700, 132, t["border"])
            + txt(56, 206, "Speak naturally.", SERIF, 56, t["ink"], "600", ls="-1.2")
            + txt(56, 272, "Typed on your silicon.", SERIF, 56, t["accent"], "600", ls="-1.2")
            + overlay_pill_svg(56, 336, t, width=548, height=56, hint="2× Tap") + metric_strip(56, 456, 644, 108, stats_for(t), t)
            + rect(bx, by, bw, bh, t["backdrop"], t["border"], 1, 8)
            + txt(bx + 20, by + 28, "WINDOWS · MACOS · LINUX · ANDROID 14 · IPHONE", MONO, 11, t["accent_ink"], "700", ls="1.0")
            + txt(bx + bw - 20, by + 28, "REAL CAPTURES", MONO, 11, t["muted"], "600", "end")
            + line(bx, by + 44, bx + bw, by + 44, t["border"]) + el_desk + el_and + el_ios + "</svg>\n")
    out = os.path.join(root, "docs/banner.png" if is_dark else "docs/banner-light.png")
    render_svg(svg_open(w, h, t, c_icon + c_desk + c_and + c_ios, frame_pad=24, shadow_dy=10, shadow_blur=12, shadow_op=t["shadow_op"]) + body, out, w, h)
    return out, (w, h)


def render_landing_banner(root):
    ver, _ = read_app_version(root)
    w, h, t = 1280, 640, THEMES["light"]
    c_icon, el_icon = icon_block(root, 48, 48, 52, t, "landIcon")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots/desktop_dictation_preview.png"), 698, 160, t, target_w=534, pad=6, outer_r=14, inner_r=9, clip_id="landDesk")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 516, 178, t, target_h=396, pad=6, outer_r=24, inner_r=18, clip_id="landAnd")
    pill_svg, _ = status_pill(48, 122, f"v{ver} · FREE & OPEN SOURCE", t, font_size=11.5, h=28)
    body = (el_icon + txt(114, 86, "Humming", SERIF, 38, t["ink"], "700") + pill_svg
            + txt(48, 232, "Say it.", SERIF, 62, t["ink"], "600", ls="-1.4")
            + txt(48, 298, "See it typed.", SERIF, 62, t["accent"], "600", ls="-1.4")
            + txt(48, 352, "Offline voice typing for your phone and desktop.", SANS, 20, t["muted"])
            + txt(48, 382, "Android · iOS · macOS · Windows · Linux", MONO, 13, t["accent_ink"], "600")
            + metric_strip(48, 464, 456, 102, [
                ("0.31% WER", "Parakeet 0.6B", t["ok"]),
                ("8.7 MB", "Windows x64", t["accent"]),
                ("APACHE-2.0", "No account", t["ink"]),
            ], t, val_size=20, sub_size=12, pad_x=18, val_y=44, sub_y=72)
            + el_desk + el_and + "</svg>\n")
    out = os.path.join(root, "play/site/assets/landing-banner.png")
    render_svg(svg_open(w, h, t, c_icon + c_desk + c_and, frame_pad=18, shadow_dy=10, shadow_blur=14, shadow_op="0.14") + body, out, w, h)
    return out, (w, h)


def render_social(root):
    ver, _ = read_app_version(root)
    w, h = 1280, 640
    c_icon, el_icon = icon_block(root, 54, 54, 56, T, "socialIcon")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 766, 114, T, target_h=446, pad=6, outer_r=24, inner_r=18, clip_id="socialAnd")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots/ios_dictate_dark.png"), 996, 114, T, target_h=446, pad=6, outer_r=24, inner_r=18, clip_id="socialIos")
    pill_svg, _ = status_pill(54, 130, f"v{ver} · 5 PLATFORMS · APACHE-2.0", T, font_size=12.5, h=30)
    bx, by, bw, bh = 748, 54, 480, 532
    body = (el_icon + txt(126, 95, "Humming", SERIF, 42, T["ink"], "700") + pill_svg
            + txt(54, 224, "Speak naturally.", SERIF, 50, T["ink"], "600", ls="-1.1")
            + txt(54, 284, "Typed on your silicon.", SERIF, 50, T["accent"], "600", ls="-1.1")
            + overlay_pill_svg(54, 342, T, width=540, height=54, hint="2× Tap") + metric_strip(54, 458, 662, 108, stats_for(T), T)
            + rect(bx, by, bw, bh, T["backdrop"], T["border"], 1, 8)
            + txt(bx + 20, by + 27, "ANDROID 14 IME · IPHONE ON-DEVICE", MONO, 11, T["accent_ink"], "700", ls="0.9")
            + line(bx, by + 42, bx + bw, by + 42, T["border"]) + el_and + el_ios + "</svg>\n")
    out = os.path.join(root, "docs/social-preview.png")
    render_svg(svg_open(w, h, T, c_icon + c_and + c_ios, frame_pad=22, shadow_dy=10, shadow_blur=12, shadow_op=T["shadow_op"]) + body, out, w, h)
    return out, (w, h)


def render_poster(root, mode="dark"):
    ver, _ = read_app_version(root)
    w, h, t, is_dark = 1600, 2000, THEMES[mode], mode == "dark"
    desk_shot = "desktop_home_dark.png" if is_dark else "desktop_home.png"
    ios_shot = "ios_dictate_dark.png" if is_dark else "ios_dictate.png"
    c_icon, el_icon = icon_block(root, 80, 72, 82, t, f"posterIcon_{mode}")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots", desk_shot), 112, 571, t, target_w=796, pad=7, outer_r=14, inner_r=9, clip_id=f"posterDesk_{mode}")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 936, 571, t, target_h=554, pad=7, outer_r=26, inner_r=20, clip_id=f"posterAnd_{mode}")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots", ios_shot), 1222, 571, t, target_h=554, pad=7, outer_r=26, inner_r=20, clip_id=f"posterIos_{mode}")
    pill_svg, _ = status_pill(1152, 92, f"v{ver} · 5 PLATFORMS · APACHE-2.0", t, font_size=14, h=38)
    chips, _ = chips_svg(80, 444, ("Android", "iOS", "Windows", "macOS", "Linux"), t, font_size=15, h=42, gap=12)
    cards = [
        ("01 · SMART LOCK & DSP", "Double-Tap Lock, 80 Hz HPF & Sinc", "Hold Ctrl/Cmd+Shift+Space or double-tap to lock hands-free. Anti-aliased sinc DSP, -54 dB Whisper Mode, and Dev Vocab."),
        ("02 · BOTLESS MEETINGS", "Dual-Track Meetings + Catch Me Up", "Zero call bots. Captures mic [You] and OS loopback [Remote] simultaneously with speaker filters and Markdown digests."),
        ("03 · CLI, STREAMS & MCP", "Native CLI, /v1/process & 11-Tool MCP", "Offline WAV transcription via humming CLI, humming mcp stdio, local-api.json discovery, and 127.0.0.1 Bearer HTTP API."),
        ("04 · STORE DISTRIBUTION", "One Tag. Every Store & Channel.", "Auto-publishes to GitHub Releases, Obtainium, Homebrew, Scoop, AppImageHub & AltStore/SideStore source on every stable tag."),
    ]
    gx, gy, gw, gh = 80, 1208, 1440, 432
    cw, ch = gw // 2, gh // 2
    card_svgs = rect(gx, gy, gw, gh, t["card"], t["border"], 1.5, 6) + line(gx + cw, gy, gx + cw, gy + gh, t["border"], 1.5) + line(gx, gy + ch, gx + gw, gy + ch, t["border"], 1.5)
    for idx, (kicker, title, text_body) in enumerate(cards):
        cx, cy = gx + (idx % 2) * cw, gy + (idx // 2) * ch
        card_svgs += txt(cx + 30, cy + 42, kicker, MONO, 13, t["accent_ink"], "700", ls="1.2") + txt(cx + 30, cy + 80, title, SERIF, 27, t["ink"], "600")
        card_svgs += "".join(txt(cx + 30, cy + 120 + i * 28, ln, SANS, 19, t["muted"]) for i, ln in enumerate(textwrap.wrap(text_body, width=54)[:3]))
    metrics = [("0.31% WER", "Parakeet 0.6B v2 CPU", "LibriSpeech test-clean", t["ok"]), ("8.7 MB", "Win x64 installer", "20× smaller than Granola", t["accent"]),
               ("289.01×", "FastAnything BK-Tree", "5.86× Avro Bangla WASM", t["ink"]), ("$0 · Apache-2.0", "No account · No telemetry", "5 platforms · SHA-256", t["ok"])]
    metric_svg = metric_strip(gx, 1684, gw, 180, metrics, t, val_size=32, sub_size=18, pad_x=28, val_y=64, sub_y=108, sub2_y=138, sub2_size=14, sw=1.5)
    body = (el_icon + txt(182, 132, "Humming", SERIF, 58, t["ink"], "700") + pill_svg
            + txt(80, 260, "Speak naturally.", SERIF, 76, t["ink"], "600", ls="-1.5")
            + txt(80, 346, "Typed on your silicon.", SERIF, 76, t["accent"], "600", ls="-1.5")
            + txt(80, 404, "Unified dot-matrix strip UI, parallel model downloads, dual-track meetings, CLI & MCP.", SANS, 23, t["muted"])
            + chips + overlay_pill_svg(972, 437, t, width=548, height=56, hint="2× Tap")
            + rect(80, 540, 1440, 616, t["backdrop"], t["border"], 1, 10) + el_desk + el_and + el_ios + card_svgs + metric_svg
            + txt(80, 1930, f"muhib-karim.github.io/humming-keyboard   ·   github.com/muhib-karim/humming-keyboard   ·   v{ver}", MONO, 16, t["muted"]) + "</svg>\n")
    out = os.path.join(root, "docs/poster.png" if is_dark else "docs/poster-light.png")
    render_svg(svg_open(w, h, t, c_icon + c_desk + c_and + c_ios, frame_pad=28, frame_rx=8, accent_h=4, shadow_dy=10, shadow_blur=12, shadow_op=t["shadow_op"]) + body, out, w, h)
    return out, (w, h)


def render_feature_graphic(root):
    _, mm = read_app_version(root)
    w, h = 1024, 500
    c_icon, el_icon = icon_block(root, 56, 54, 68, T, "featIcon")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 760, 34, T, target_h=432, pad=7, outer_r=24, inner_r=18, clip_id="featAnd")
    body = (rect(18, 18, w - 36, h - 36, T["card"], T["border"], 1, 6) + rect(18, 18, 4, h - 36, T["accent_strong"], rx=2)
            + el_icon + txt(142, 95, "Humming", SERIF, 42, T["ink"], "700")
            + txt(142, 120, f"OFFLINE VOICE KEYBOARD · v{mm}", MONO, 12, T["accent_ink"], "600", ls="1.4") + line(56, 150, 704, 150, T["border"])
            + txt(56, 224, "Speak naturally.", SERIF, 52, T["ink"], "600", ls="-1.0")
            + txt(56, 284, "Stays on your phone.", SERIF, 52, T["accent"], "600", ls="-1.0")
            + txt(56, 344, "Parakeet offline ASR · Voice edit · Avro Bangla", SANS, 20, T["muted"])
            + f'  <circle cx="62" cy="384" r="4" fill="{T["ok"]}"/>\n'
            + txt(76, 389, "Free · Zero ads · NetworkAuditTest · Apache-2.0", MONO, 14.5, T["ok"], "600")
            + txt(56, 440, "Android 8.0+ keyboard built on FlorisBoard", SANS, 15, T["muted"]) + el_and + "</svg>\n")
    out = os.path.join(root, "play/graphics/feature-graphic-1024x500.png")
    render_svg(svg_open(w, h, T, c_icon + c_and, shadow_dy=10, shadow_blur=12, shadow_op="0.48", draw_frame=False) + body, out, w, h)
    return out, (w, h)


def render_store_banners(root):
    ver, _ = read_app_version(root)
    brand_dir = os.path.join(root, "docs/assets/brand")
    os.makedirs(brand_dir, exist_ok=True)
    channels = [
        ("github", "GitHub Releases", "All 5 · Live", "live"),
        ("obtainium", "Obtainium", "Android · 1-click", "live"),
        ("homebrew", "Homebrew Tap", "macOS · Live", "live"),
        ("scoop", "Scoop Bucket", "Windows · Live", "live"),
        ("appimage", "AppImageHub", "Linux · Live", "live"),
        ("altstore", "AltStore / Side", "iOS source · Live", "live"),
        ("komi", "Komi Store", "Auto discovery", "review"),
        ("winget", "WinGet", "PR #518453 · Review", "review"),
        ("macupdate", "MacUpdate", f"v{ver} · Review", "review"),
        ("fdroid", "F-Droid / Izzy", "Metadata ready", "queued"),
        ("play", "Google Play", "Token-gated", "queued"),
        ("linuxpkg", "Flathub/Snap/AUR", "Enrollment queued", "queued"),
    ]
    written = []
    for mode in ("dark", "light"):
        t = THEMES[mode]
        w, h = 1280, 256
        defs = (
            '    <linearGradient id="humLogoGrad" x1="0" y1="0" x2="0" y2="1">'
            '<stop offset="0" stop-color="#C83E67"/><stop offset="1" stop-color="#9E295E"/>'
            '</linearGradient>\n'
        )
        out_parts = [
            f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}" '
            f'role="img" aria-label="Automatic multi-store distribution for Humming v{ver}: GitHub Releases, Obtainium, Homebrew, Scoop, AppImageHub, AltStore and SideStore live; Komi Store, WinGet and MacUpdate in review; F-Droid, IzzyOnDroid, Google Play, Flathub, Snap and AUR queued.">\n'
            f'  <defs>\n{defs}  </defs>\n'
            + rect(0, 0, w, h, t["bg"])
            + rect(12, 12, w - 24, h - 24, t["card"], t["border"], 1.25, 8)
            + rect(12, 12, w - 24, 3, t["accent_strong"], rx=1.5)
            + logo_mark_inner(36, 36, 30)
            + txt(76, 55, "MULTI-STORE DISTRIBUTION", MONO, 11, t["accent_ink"], "700", ls="1.2")
            + txt(36, 102, "One tag.", SERIF, 38, t["ink"], "600", ls="-0.8")
            + txt(36, 142, "Every store.", SERIF, 38, t["accent"], "600", ls="-0.8")
            + txt(36, 173, f"Every final v{ver} tag builds once and fans out", SANS, 13, t["muted"])
            + txt(36, 191, "automatically across all five platforms.", SANS, 13, t["muted"])
            + f'  <circle cx="42" cy="218" r="3.5" fill="{t["ok"]}"/>\n'
            + txt(51, 222, "Live", MONO, 10.5, t["ink"], "600")
            + f'  <circle cx="102" cy="218" r="3.5" fill="{t["accent"]}"/>\n'
            + txt(111, 222, "Review / Discovery", MONO, 10.5, t["ink"], "600")
            + f'  <circle cx="256" cy="218" r="3.5" fill="none" stroke="{t["muted"]}" stroke-width="1.4"/>\n'
            + txt(265, 222, "Queued / Token", MONO, 10.5, t["muted"], "600")
            + line(424, 30, 424, 226, t["border"])
        ]
        gx0, gy0, cw, ch, gap_x, gap_y = 444, 34, 193, 56, 10, 10
        for idx, (glyph, name, sub, state) in enumerate(channels):
            col, row = idx % 4, idx // 4
            cx = gx0 + col * (cw + gap_x)
            cy = gy0 + row * (ch + gap_y)
            if state == "live":
                stroke, bg, dot_el, ic_col = t["border_strong"], t["recessed"], f'  <circle cx="{cx + 49}" cy="{cy + 38}" r="3" fill="{t["ok"]}"/>\n', t["accent_ink"]
            elif state == "review":
                stroke, bg, dot_el, ic_col = t["border"], t["recessed"], f'  <circle cx="{cx + 49}" cy="{cy + 38}" r="3" fill="{t["accent"]}"/>\n', t["accent"]
            else:
                stroke, bg, dot_el, ic_col = t["border"], t["bg"], f'  <circle cx="{cx + 49}" cy="{cy + 38}" r="2.8" fill="none" stroke="{t["muted"]}" stroke-width="1.2"/>\n', t["muted"]
            glyph_svg = STORE_GLYPHS[glyph].replace("currentColor", ic_col)
            out_parts.append(
                rect(cx, cy, cw, ch, bg, stroke, 1, 6)
                + rect(cx + 10, cy + 14, 28, 28, t["card"], t["border"], 1, 6)
                + f'  <g transform="translate({cx + 16},{cy + 20})">{glyph_svg}</g>\n'
                + txt(cx + 46, cy + 25, name, SANS, 12.2, t["ink"], "700")
                + dot_el
                + txt(cx + 57, cy + 41.5, sub, MONO, 9.8, t["muted"], "600")
            )
        out_parts.append("</svg>\n")
        out_path = os.path.join(brand_dir, f"banner-stores-{mode}.svg")
        with open(out_path, "w", encoding="utf-8", newline="\n") as fh:
            fh.write("".join(out_parts))
        written.append((out_path, (w, h)))
    shutil.copyfile(os.path.join(brand_dir, "banner-stores-dark.svg"), os.path.join(brand_dir, "banner-stores.svg"))
    written.append((os.path.join(brand_dir, "banner-stores.svg"), (1280, 256)))
    return written


def render_brand_svgs(root):
    ver, _ = read_app_version(root)
    brand_dir = os.path.join(root, "docs/assets/brand")
    os.makedirs(brand_dir, exist_ok=True)
    written = []
    grad_def = (
        '  <defs><linearGradient id="humLogoGrad" x1="0" y1="0" x2="0" y2="1">'
        '<stop offset="0" stop-color="#C83E67"/><stop offset="1" stop-color="#9E295E"/>'
        '</linearGradient></defs>\n'
    )
    logo_path = os.path.join(brand_dir, "logo-mark.svg")
    with open(logo_path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(
            '<svg xmlns="http://www.w3.org/2000/svg" width="128" height="128" viewBox="0 0 128 128" '
            'role="img" aria-label="Humming logo">\n' + grad_def + logo_mark_inner(0, 0, 128) + '</svg>\n'
        )
    written.append((logo_path, (128, 128)))

    for mode in ("dark", "light"):
        t = THEMES[mode]
        w, h = 600, 96
        wp = os.path.join(brand_dir, f"wordmark-{mode}.svg")
        with open(wp, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(
                f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}" '
                f'role="img" aria-label="Humming Keyboard — Offline voice typing across 5 platforms">\n'
                + grad_def
                + logo_mark_inner(28, 18, 60)
                + line(108, 22, 108, 74, t["border_strong"], 1.25)
                + txt(128, 52, "Humming Keyboard", SERIF, 38, t["ink"], "700", ls="-0.8")
                + txt(130, 74, f"OFFLINE VOICE TYPING  ·  5 PLATFORMS  ·  v{ver}", MONO, 11.2, t["accent_ink"], "700", ls="1.1")
                + '</svg>\n'
            )
        written.append((wp, (w, h)))

    for key, body in PLATFORM_ICONS.items():
        ip = os.path.join(brand_dir, f"icon-{key}.svg")
        with open(ip, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(
                f'<svg xmlns="http://www.w3.org/2000/svg" width="20" height="20" viewBox="0 0 20 20" '
                f'fill="none" stroke="#C23E61" stroke-width="1.55" stroke-linecap="round" stroke-linejoin="round" '
                f'role="img" aria-label="{key}">{body}</svg>\n'
            )
        written.append((ip, (20, 20)))

    badges = {
        "badge-release.svg": render_badge_svg("Release", f"v{ver}", "#C23E61", "#FFFFFF"),
        "badge-license.svg": render_badge_svg("License", "Apache-2.0", "#1F1D22", "#F4F1EC"),
        "badge-platforms.svg": render_badge_svg("Platforms", "5 Native", "#A02E4F", "#FFFFFF"),
        "badge-stores.svg": render_badge_svg("Stores", "Auto-Fanout", "#1F1D22", "#EE7D99"),
        "badge-offline.svg": render_badge_svg("Privacy", "100% On-Device", "#15693F", "#FFFFFF"),
    }
    for fname, svg in badges.items():
        bp = os.path.join(brand_dir, fname)
        with open(bp, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(svg)
        written.append((bp, (0, 28)))
    return written


def render_cta_buttons(root):
    ver, _ = read_app_version(root)
    brand_dir = os.path.join(root, "docs/assets/brand")
    os.makedirs(brand_dir, exist_ok=True)
    specs = [
        ("btn-download", f"Download v{ver}", 172, True),
        ("btn-site", "Live Website & Sandbox", 204, False),
        ("btn-releases", "All 16 Release Assets", 190, False),
        ("btn-benchmarks", "Benchmarks & Proof", 174, False),
    ]
    written = []
    for mode in ("dark", "light"):
        t = THEMES[mode]
        for stem, label, bw, primary in specs:
            fill = t["accent_strong"] if primary else t["card"]
            stroke = t["accent_strong"] if primary else t["border_strong"]
            fg = "#FFFFFF" if primary else t["ink"]
            svg = (
                f'<svg xmlns="http://www.w3.org/2000/svg" width="{bw}" height="40" viewBox="0 0 {bw} 40" role="img" aria-label="{esc(label)}">\n'
                f'  <rect x="0.75" y="0.75" width="{bw - 1.5}" height="38.5" rx="6" fill="{fill}" stroke="{stroke}" stroke-width="1.25"/>\n'
                f'  <text x="{bw / 2:.1f}" y="24.5" text-anchor="middle" font-family="{SANS}" font-size="13.5" font-weight="600" fill="{fg}">{esc(label)}</text>\n'
                f'</svg>\n'
            )
            out = os.path.join(brand_dir, f"{stem}-{mode}.svg")
            with open(out, "w", encoding="utf-8", newline="\n") as fh:
                fh.write(svg)
            written.append((out, (bw, 40)))
    return written


def main():
    ap = argparse.ArgumentParser(description="Render Humming Atelier banners, logos, badges, social preview, launch poster, Play feature graphic, and CTA buttons.")
    ap.add_argument("root", nargs="?", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))), help="Repository root (default: auto-detected)")
    args = ap.parse_args()
    outputs = [
        render_banner(args.root, "dark"),
        render_banner(args.root, "light"),
        render_landing_banner(args.root),
        render_social(args.root),
        render_poster(args.root, "dark"),
        render_poster(args.root, "light"),
        render_feature_graphic(args.root),
        *render_brand_svgs(args.root),
        *render_store_banners(args.root),
        *render_cta_buttons(args.root),
    ]
    for path, size in outputs:
        print(f"wrote {os.path.relpath(path, args.root)} ({size[0]}x{size[1]})")


if __name__ == "__main__":
    main()
