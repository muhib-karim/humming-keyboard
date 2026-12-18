#!/usr/bin/env python3
"""Render Atelier Ink & Alabaster brand graphics from real repo captures."""
import argparse, os, sys, textwrap

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from _svg_atelier import (  # noqa: E402
    DARK_THEME as T, MONO, SANS, SERIF, chips_svg, device_frame, icon_block,
    line, metric_strip, overlay_pill_svg, rect, render_svg, status_pill, svg_open, txt,
)

STATS = [("0.31% WER", "Parakeet 0.6B CPU", T["ok"]), ("9.5 MB", "Win x64 installer", T["accent"]), ("0 TELEMETRY", "100% offline default", T["ink"])]


def render_banner(root):
    w, h = 1600, 640
    c_icon, el_icon = icon_block(root, 56, 56, 56, T, "bannerIcon")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots/desktop_home_dark.png"), 750, 200, T, target_w=396, pad=5, outer_r=12, inner_r=8, clip_id="bannerDesk")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 1162, 148, T, target_h=390, pad=5, outer_r=22, inner_r=17, clip_id="bannerAnd")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots/ios_dictate_dark.png"), 1356, 148, T, target_h=390, pad=5, outer_r=22, inner_r=17, clip_id="bannerIos")
    pill_svg, _ = status_pill(358, 68, "v3.1 · 5 PLATFORMS · APACHE-2.0", T, font_size=12, h=32)
    bx, by, bw, bh = 732, 56, 822, 528
    body = (el_icon + txt(126, 96, "Humming", SERIF, 40, T["ink"], "700") + pill_svg + line(56, 132, 700, 132, T["border"])
            + txt(56, 206, "Speak naturally.", SERIF, 56, T["ink"], "600", ls="-1.2")
            + txt(56, 272, "Typed on your silicon.", SERIF, 56, T["accent"], "600", ls="-1.2")
            + overlay_pill_svg(56, 336, T, width=548, height=56, hint="2× Tap") + metric_strip(56, 456, 644, 108, STATS, T)
            + rect(bx, by, bw, bh, T["backdrop"], T["border"], 1, 8)
            + txt(bx + 20, by + 28, "WINDOWS · MACOS · LINUX · ANDROID 14 · IPHONE", MONO, 11, T["accent_ink"], "700", ls="1.0")
            + txt(bx + bw - 20, by + 28, "REAL CAPTURES", MONO, 11, T["muted"], "600", "end")
            + line(bx, by + 44, bx + bw, by + 44, T["border"]) + el_desk + el_and + el_ios + "</svg>\n")
    out = os.path.join(root, "docs/banner.png")
    render_svg(svg_open(w, h, T, c_icon + c_desk + c_and + c_ios, frame_pad=24, shadow_dy=10, shadow_blur=12, shadow_op="0.48") + body, out, w, h)
    return out, (w, h)


def render_social(root):
    w, h = 1280, 640
    c_icon, el_icon = icon_block(root, 54, 54, 56, T, "socialIcon")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 766, 114, T, target_h=446, pad=6, outer_r=24, inner_r=18, clip_id="socialAnd")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots/ios_dictate_dark.png"), 996, 114, T, target_h=446, pad=6, outer_r=24, inner_r=18, clip_id="socialIos")
    pill_svg, _ = status_pill(54, 130, "v3.1 · 5 PLATFORMS · APACHE-2.0", T, font_size=12.5, h=30)
    bx, by, bw, bh = 748, 54, 480, 532
    body = (el_icon + txt(126, 95, "Humming", SERIF, 42, T["ink"], "700") + pill_svg
            + txt(54, 224, "Speak naturally.", SERIF, 50, T["ink"], "600", ls="-1.1")
            + txt(54, 284, "Typed on your silicon.", SERIF, 50, T["accent"], "600", ls="-1.1")
            + overlay_pill_svg(54, 342, T, width=540, height=54, hint="2× Tap") + metric_strip(54, 458, 662, 108, STATS, T)
            + rect(bx, by, bw, bh, T["backdrop"], T["border"], 1, 8)
            + txt(bx + 20, by + 27, "ANDROID 14 IME · IPHONE ON-DEVICE", MONO, 11, T["accent_ink"], "700", ls="0.9")
            + line(bx, by + 42, bx + bw, by + 42, T["border"]) + el_and + el_ios + "</svg>\n")
    out = os.path.join(root, "docs/social-preview.png")
    render_svg(svg_open(w, h, T, c_icon + c_and + c_ios, frame_pad=22, shadow_dy=10, shadow_blur=12, shadow_op="0.48") + body, out, w, h)
    return out, (w, h)


def render_poster(root):
    w, h = 1600, 2000
    c_icon, el_icon = icon_block(root, 80, 72, 82, T, "posterIcon")
    c_desk, el_desk, _, _ = device_frame(os.path.join(root, "docs/screenshots/desktop_home_dark.png"), 112, 571, T, target_w=796, pad=7, outer_r=14, inner_r=9, clip_id="posterDesk")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 936, 571, T, target_h=554, pad=7, outer_r=26, inner_r=20, clip_id="posterAnd")
    c_ios, el_ios, _, _ = device_frame(os.path.join(root, "docs/screenshots/ios_dictate_dark.png"), 1222, 571, T, target_h=554, pad=7, outer_r=26, inner_r=20, clip_id="posterIos")
    pill_svg, _ = status_pill(1176, 92, "v3.1 · 5 PLATFORMS · APACHE-2.0", T, font_size=14, h=38)
    chips, _ = chips_svg(80, 444, ("Android", "iOS", "Windows", "macOS", "Linux"), T, font_size=15, h=42, gap=12)
    cards = [
        ("01 · SMART LOCK & DSP", "Double-Tap Lock, 80 Hz HPF & Sinc", "Hold Ctrl/Cmd+Shift+Space or double-tap to lock hands-free. Anti-aliased sinc DSP, -54 dB Whisper Mode, and Dev Vocab."),
        ("02 · BOTLESS MEETINGS", "Dual-Track Meetings + Catch Me Up", "Zero call bots. Captures mic [You] and OS loopback [Remote] simultaneously with speaker filters and Markdown digests."),
        ("03 · CLI, STREAMS & MCP", "Native CLI, /v1/streams & 10-Tool MCP", "Offline WAV transcription via humming CLI, humming mcp stdio, local-api.json discovery, and 127.0.0.1 Bearer HTTP API."),
        ("04 · FASTANYTHING & MOBILE", "289× WASM Core + Android & iPhone", "Rust + WASM parity for BK-Tree autocorrect and Avro Bangla phonetic input across FlorisBoard Android IME and iOS."),
    ]
    gx, gy, gw, gh = 80, 1208, 1440, 432
    cw, ch = gw // 2, gh // 2
    card_svgs = rect(gx, gy, gw, gh, T["card"], T["border"], 1.5, 6) + line(gx + cw, gy, gx + cw, gy + gh, T["border"], 1.5) + line(gx, gy + ch, gx + gw, gy + ch, T["border"], 1.5)
    for idx, (kicker, title, text_body) in enumerate(cards):
        cx, cy = gx + (idx % 2) * cw, gy + (idx // 2) * ch
        card_svgs += txt(cx + 30, cy + 42, kicker, MONO, 13, T["accent_ink"], "700", ls="1.2") + txt(cx + 30, cy + 80, title, SERIF, 27, T["ink"], "600")
        card_svgs += "".join(txt(cx + 30, cy + 120 + i * 28, ln, SANS, 19, T["muted"]) for i, ln in enumerate(textwrap.wrap(text_body, width=54)[:3]))
    metrics = [("0.31% WER", "Parakeet 0.6B v2 CPU", "LibriSpeech test-clean", T["ok"]), ("9.5 MB", "Win x64 installer", "18× smaller than Granola", T["accent"]),
               ("289.01×", "FastAnything BK-Tree", "5.86× Avro Bangla WASM", T["ink"]), ("$0 · Apache-2.0", "No account · No telemetry", "5 platforms · SHA-256", T["ok"])]
    metric_svg = metric_strip(gx, 1684, gw, 180, metrics, T, val_size=32, sub_size=18, pad_x=28, val_y=64, sub_y=108, sub2_y=138, sub2_size=14, sw=1.5)
    body = (el_icon + txt(182, 132, "Humming", SERIF, 58, T["ink"], "700") + pill_svg
            + txt(80, 260, "Speak naturally.", SERIF, 76, T["ink"], "600", ls="-1.5")
            + txt(80, 346, "Typed on your silicon.", SERIF, 76, T["accent"], "600", ls="-1.5")
            + txt(80, 404, "Offline ASR, FastAnything core, dual-track meetings, native CLI & 10-tool MCP.", SANS, 23, T["muted"])
            + chips + overlay_pill_svg(972, 437, T, width=548, height=56, hint="2× Tap")
            + rect(80, 540, 1440, 616, T["backdrop"], T["border"], 1, 10) + el_desk + el_and + el_ios + card_svgs + metric_svg
            + txt(80, 1930, "muhib-karim.github.io/humming-keyboard   ·   github.com/muhib-karim/humming-keyboard   ·   v3.1.0", MONO, 16, T["muted"]) + "</svg>\n")
    out = os.path.join(root, "docs/poster.png")
    render_svg(svg_open(w, h, T, c_icon + c_desk + c_and + c_ios, frame_pad=28, frame_rx=8, accent_h=4, shadow_dy=10, shadow_blur=12, shadow_op="0.48") + body, out, w, h)
    return out, (w, h)


def render_feature_graphic(root):
    w, h = 1024, 500
    c_icon, el_icon = icon_block(root, 56, 54, 68, T, "featIcon")
    c_and, el_and, _, _ = device_frame(os.path.join(root, "docs/screenshots/emulator_voice_listening.png"), 760, 34, T, target_h=432, pad=7, outer_r=24, inner_r=18, clip_id="featAnd")
    body = (rect(18, 18, w - 36, h - 36, T["card"], T["border"], 1, 6) + rect(18, 18, 4, h - 36, T["accent_strong"], rx=2)
            + el_icon + txt(142, 95, "Humming", SERIF, 42, T["ink"], "700")
            + txt(142, 120, "OFFLINE VOICE KEYBOARD · v3.1", MONO, 12, T["accent_ink"], "600", ls="1.4") + line(56, 150, 704, 150, T["border"])
            + txt(56, 224, "Speak naturally.", SERIF, 52, T["ink"], "600", ls="-1.0")
            + txt(56, 284, "Stays on your phone.", SERIF, 52, T["accent"], "600", ls="-1.0")
            + txt(56, 344, "Parakeet offline ASR · Voice edit · Avro Bangla", SANS, 20, T["muted"])
            + f'  <circle cx="62" cy="384" r="4" fill="{T["ok"]}"/>\n'
            + txt(76, 389, "Free · Zero ads · NetworkAuditTest · Apache-2.0", MONO, 14.5, T["ok"], "600")
            + txt(56, 440, "Android 8.0+ keyboard built on FlorisBoard", SANS, 15, T["muted"]) + el_and + "</svg>\n")
    out = os.path.join(root, "play/graphics/feature-graphic-1024x500.png")
    render_svg(svg_open(w, h, T, c_icon + c_and, shadow_dy=10, shadow_blur=12, shadow_op="0.48", draw_frame=False) + body, out, w, h)
    return out, (w, h)


def main():
    ap = argparse.ArgumentParser(description="Render Humming Atelier banner, social preview, launch poster, and Play feature graphic.")
    ap.add_argument("root", nargs="?", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))), help="Repository root (default: auto-detected)")
    args = ap.parse_args()
    for fn in (render_banner, render_social, render_poster, render_feature_graphic):
        path, size = fn(args.root)
        print(f"wrote {os.path.relpath(path, args.root)} ({size[0]}x{size[1]})")


if __name__ == "__main__":
    main()
