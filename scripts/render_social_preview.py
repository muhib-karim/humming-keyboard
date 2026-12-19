#!/usr/bin/env python3
"""Render Atelier Ink & Alabaster brand graphics from real repo captures."""
import argparse, os, sys, textwrap

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from _svg_atelier import (  # noqa: E402
    DARK_THEME as T, MONO, SANS, SERIF, THEMES, chips_svg, device_frame, esc, icon_block,
    line, metric_strip, overlay_pill_svg, rect, render_svg, status_pill, svg_open, txt,
)


def stats_for(t):
    return [
        ("0.31% WER", "Parakeet 0.6B CPU", t["ok"]),
        ("8.7 MB", "Win x64 installer", t["accent"]),
        ("0 TELEMETRY", "100% offline default", t["ink"]),
    ]


def render_banner(root, mode="dark"):
    w, h, t, is_dark = 1600, 640, THEMES[mode], mode == "dark"
    desk_shot = "desktop_home_dark.png" if is_dark else "desktop_home.png"
    ios_shot = "ios_dictate_dark.png" if is_dark else "ios_dictate.png"
    c_icon, el_icon = icon_block(root, 56, 56, 56, t, f"bannerIcon_{mode}")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots", desk_shot), 750, 200, t, target_w=396, pad=5, outer_r=12, inner_r=8, clip_id=f"bannerDesk_{mode}")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 1162, 148, t, target_h=390, pad=5, outer_r=22, inner_r=17, clip_id=f"bannerAnd_{mode}")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots", ios_shot), 1356, 148, t, target_h=390, pad=5, outer_r=22, inner_r=17, clip_id=f"bannerIos_{mode}")
    pill_svg, _ = status_pill(358, 68, "v3.3 · 5 PLATFORMS · APACHE-2.0", t, font_size=12, h=32)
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


def render_social(root):
    w, h = 1280, 640
    c_icon, el_icon = icon_block(root, 54, 54, 56, T, "socialIcon")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 766, 114, T, target_h=446, pad=6, outer_r=24, inner_r=18, clip_id="socialAnd")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots/ios_dictate_dark.png"), 996, 114, T, target_h=446, pad=6, outer_r=24, inner_r=18, clip_id="socialIos")
    pill_svg, _ = status_pill(54, 130, "v3.3 · 5 PLATFORMS · APACHE-2.0", T, font_size=12.5, h=30)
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
    w, h, t, is_dark = 1600, 2000, THEMES[mode], mode == "dark"
    desk_shot = "desktop_home_dark.png" if is_dark else "desktop_home.png"
    ios_shot = "ios_dictate_dark.png" if is_dark else "ios_dictate.png"
    c_icon, el_icon = icon_block(root, 80, 72, 82, t, f"posterIcon_{mode}")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots", desk_shot), 112, 571, t, target_w=796, pad=7, outer_r=14, inner_r=9, clip_id=f"posterDesk_{mode}")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 936, 571, t, target_h=554, pad=7, outer_r=26, inner_r=20, clip_id=f"posterAnd_{mode}")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots", ios_shot), 1222, 571, t, target_h=554, pad=7, outer_r=26, inner_r=20, clip_id=f"posterIos_{mode}")
    pill_svg, _ = status_pill(1176, 92, "v3.3 · 5 PLATFORMS · APACHE-2.0", t, font_size=14, h=38)
    chips, _ = chips_svg(80, 444, ("Android", "iOS", "Windows", "macOS", "Linux"), t, font_size=15, h=42, gap=12)
    cards = [
        ("01 · SMART LOCK & DSP", "Double-Tap Lock, 80 Hz HPF & Sinc", "Hold Ctrl/Cmd+Shift+Space or double-tap to lock hands-free. Anti-aliased sinc DSP, -54 dB Whisper Mode, and Dev Vocab."),
        ("02 · BOTLESS MEETINGS", "Dual-Track Meetings + Catch Me Up", "Zero call bots. Captures mic [You] and OS loopback [Remote] simultaneously with speaker filters and Markdown digests."),
        ("03 · CLI, STREAMS & MCP", "Native CLI, /v1/process & 11-Tool MCP", "Offline WAV transcription via humming CLI, humming mcp stdio, local-api.json discovery, and 127.0.0.1 Bearer HTTP API."),
        ("04 · FASTANYTHING & MOBILE", "289× WASM Core + Android & iPhone", "Rust + WASM parity for BK-Tree autocorrect and Avro Bangla phonetic input across FlorisBoard Android IME and iOS."),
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
            + txt(80, 404, "Unified dot-matrix strip UI, offline ASR, dual-track meetings, CLI & 11-tool MCP.", SANS, 23, t["muted"])
            + chips + overlay_pill_svg(972, 437, t, width=548, height=56, hint="2× Tap")
            + rect(80, 540, 1440, 616, t["backdrop"], t["border"], 1, 10) + el_desk + el_and + el_ios + card_svgs + metric_svg
            + txt(80, 1930, "muhib-karim.github.io/humming-keyboard   ·   github.com/muhib-karim/humming-keyboard   ·   v3.3.0", MONO, 16, t["muted"]) + "</svg>\n")
    out = os.path.join(root, "docs/poster.png" if is_dark else "docs/poster-light.png")
    render_svg(svg_open(w, h, t, c_icon + c_desk + c_and + c_ios, frame_pad=28, frame_rx=8, accent_h=4, shadow_dy=10, shadow_blur=12, shadow_op=t["shadow_op"]) + body, out, w, h)
    return out, (w, h)


def render_feature_graphic(root):
    w, h = 1024, 500
    c_icon, el_icon = icon_block(root, 56, 54, 68, T, "featIcon")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 760, 34, T, target_h=432, pad=7, outer_r=24, inner_r=18, clip_id="featAnd")
    body = (rect(18, 18, w - 36, h - 36, T["card"], T["border"], 1, 6) + rect(18, 18, 4, h - 36, T["accent_strong"], rx=2)
            + el_icon + txt(142, 95, "Humming", SERIF, 42, T["ink"], "700")
            + txt(142, 120, "OFFLINE VOICE KEYBOARD · v3.3", MONO, 12, T["accent_ink"], "600", ls="1.4") + line(56, 150, 704, 150, T["border"])
            + txt(56, 224, "Speak naturally.", SERIF, 52, T["ink"], "600", ls="-1.0")
            + txt(56, 284, "Stays on your phone.", SERIF, 52, T["accent"], "600", ls="-1.0")
            + txt(56, 344, "Parakeet offline ASR · Voice edit · Avro Bangla", SANS, 20, T["muted"])
            + f'  <circle cx="62" cy="384" r="4" fill="{T["ok"]}"/>\n'
            + txt(76, 389, "Free · Zero ads · NetworkAuditTest · Apache-2.0", MONO, 14.5, T["ok"], "600")
            + txt(56, 440, "Android 8.0+ keyboard built on FlorisBoard", SANS, 15, T["muted"]) + el_and + "</svg>\n")
    out = os.path.join(root, "play/graphics/feature-graphic-1024x500.png")
    render_svg(svg_open(w, h, T, c_icon + c_and, shadow_dy=10, shadow_blur=12, shadow_op="0.48", draw_frame=False) + body, out, w, h)
    return out, (w, h)


def render_cta_buttons(root):
    brand_dir = os.path.join(root, "docs/assets/brand")
    os.makedirs(brand_dir, exist_ok=True)
    specs = [
        ("btn-download", "Download v3.3.0", 160, True),
        ("btn-site", "Live Website & Sandbox", 198, False),
        ("btn-releases", "All 16 Release Assets", 184, False),
        ("btn-benchmarks", "Benchmarks & Proof", 168, False),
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
            with open(out, "w", encoding="utf-8") as fh:
                fh.write(svg)
            written.append((out, (bw, 40)))
    return written


def main():
    ap = argparse.ArgumentParser(description="Render Humming Atelier banner, social preview, launch poster, Play feature graphic, and CTA buttons.")
    ap.add_argument("root", nargs="?", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))), help="Repository root (default: auto-detected)")
    args = ap.parse_args()
    outputs = [
        render_banner(args.root, "dark"),
        render_banner(args.root, "light"),
        render_social(args.root),
        render_poster(args.root, "dark"),
        render_poster(args.root, "light"),
        render_feature_graphic(args.root),
        *render_cta_buttons(args.root),
    ]
    for path, size in outputs:
        print(f"wrote {os.path.relpath(path, args.root)} ({size[0]}x{size[1]})")


if __name__ == "__main__":
    main()
