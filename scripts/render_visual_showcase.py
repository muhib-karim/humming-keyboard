#!/usr/bin/env python3
"""Render Atelier Ink & Alabaster visual showcase graphics (dark + light).

Outputs under docs/:
  - docs/showcase-platforms-{dark,light}.png   (1600x920)
  - docs/showcase-features-{dark,light}.png    (1600x880)
  - docs/showcase-pipeline-{dark,light}.png    (1600x600)
  - docs/showcase-benchmarks-{dark,light}.png  (1600x780)
"""
import argparse
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from _svg_atelier import (  # noqa: E402
    BANGLA_SANS, MONO, SANS, SERIF, THEMES, bento_card_shell, cropped_frame,
    device_frame, h_arrow, keycap_svg, line, load_json, metric_strip,
    overlay_pill_svg, read_app_version, rect, render_svg, section_header, svg_open, txt, v_arrow,
)

STAGE_ICONS = {
    "mic": '<rect x="8" y="2" width="8" height="12" rx="4"/><path d="M4 11a8 8 0 0 0 16 0"/><line x1="12" y1="19" x2="12" y2="23"/>',
    "wave": '<path d="M2 12h3l2.5-6 4 12 3.5-8 2.5 2H22"/>',
    "cpu": '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
    "bolt": '<polygon points="13 2 4 14 11 14 10 22 20 10 13 10 13 2"/>',
    "term": '<polyline points="4 17 10 11 4 5"/><line x1="12" y1="19" x2="20" y2="19"/>',
}


def panel_box(x, y, w, h, left, right, t):
    return (
        rect(x, y, w, h, t["card"], t["border_strong"], 1, 6)
        + txt(x + 24, y + 28, left, MONO, 11.5, t["accent_ink"], "700", ls="1.0")
        + txt(x + w - 24, y + 28, right, MONO, 11, t["muted"], anchor="end")
        + line(x, y + 42, x + w, y + 42, t["border"])
    )


def render_platforms(root, mode):
    ver, mm = read_app_version(root)
    w, h, t, is_dark = 1600, 920, THEMES[mode], mode == "dark"
    shot = lambda name: os.path.join(root, "docs/screenshots", name)
    c_home, el_home, hw, _ = device_frame(shot("desktop_home_dark.png" if is_dark else "desktop_home.png"), 52, 168, t, target_w=816, pad=6, outer_r=12, inner_r=8, clip_id=f"home_{mode}")
    c_and, el_and, _, _ = device_frame(shot("emulator_voice_listening.png"), 919, 168, t, target_h=640, pad=6, outer_r=26, inner_r=20, clip_id=f"and_{mode}")
    c_ios, el_ios, _, _ = device_frame(shot("ios_dictate_dark.png" if is_dark else "ios_dictate.png"), 1250, 168, t, target_h=640, pad=6, outer_r=26, inner_r=20, clip_id=f"ios_{mode}")
    header = section_header("01 · MULTI-PLATFORM WORKSPACE", "Five platforms. One quiet craft.", f"REAL v{mm} CAPTURES · ZERO MOCKUPS", t, ky=62, ty=98, title_size=30, pill_y=56, rule_y=118)
    cols = line(896, 134, 896, 822, t["border"]) + line(1234, 134, 1234, 822, t["border"]) + "".join(
        txt(x1, 152, k, MONO, 12, t["accent_ink"], "700", ls="1.0") + txt(x2, 152, sub, SANS, sz, t["muted"], anchor="end")
        for x1, k, x2, sub, sz in (
            (52, "WINDOWS · MACOS · LINUX", 868, "Dictation · Smart Lock · Overlay", 12.5),
            (916, "ANDROID 14 IME", 1216, "Inline Voice Strip", 12),
            (1250, "IPHONE & IPAD", 1548, "On-Device Dictation", 12),
        )
    )
    footer = (
        rect(52, 838, 1496, 44, t["card"], t["border"], 1, 4)
        + txt(72, 865, f"v{ver} · Windows · macOS · Linux · Android 8+ · iPhone & iPad · Apache-2.0", MONO, 13, t["ink"], "600")
        + f'  <circle cx="1296" cy="860" r="4" fill="{t["ok"]}"/>\n'
        + txt(1310, 865, "100% On-Device by Default", MONO, 13, t["ok"], "600")
    )
    pill = overlay_pill_svg(52 + (hw - 536) // 2, 752, t, width=536, height=54, hint="Ctrl+Shift+Space", chip_first=True)
    svg = svg_open(w, h, t, c_home + c_and + c_ios) + header + cols + el_home + pill + el_and + el_ios + footer + "</svg>\n"
    out = os.path.join(root, f"docs/showcase-platforms-{mode}.png")
    render_svg(svg, out, w, h)
    return out, (w, h)


def render_features(root, mode):
    _, mm = read_app_version(root)
    w, h, t, is_dark = 1600, 880, THEMES[mode], mode == "dark"
    meetings_src = os.path.join(root, "docs/screenshots", "desktop_meetings_dark.png" if is_dark else "desktop_meetings.png")
    typed_src = os.path.join(root, "docs/screenshots/emulator_typed.png")
    header = section_header(f"02 · STUDIO CAPABILITIES · v{mm}", "Built for meetings, terminals, and multilingual typing.", "ON-DEVICE BY DEFAULT · ZERO CLOUD BOTS", t)
    cw, ch = 736, 350
    c1x, c1y, c2x, c2y, c3x, c3y, c4x, c4y = 52, 130, 812, 130, 52, 504, 812, 504

    c_crop1, el_crop1 = cropped_frame(meetings_src, c1x + 20, c1y + 62, 696, 268, 198, 340, 888, 340, t, clip_id=f"featMtg_{mode}", rx=6)
    card1 = bento_card_shell(c1x, c1y, cw, ch, "Botless Dual-Track Meetings", "Catch Me Up · 10m", t, t["ok"]) + el_crop1

    tx, ty, tw, th = c2x + 20, c2y + 62, 696, 268
    term_cmds = [
        (66, "$ humming transcribe call.wav --json", "#F4F1EC", 13.5, "600", 0),
        (90, '{"text":"Deploy kubectl over gRPC.","rtf":0.030}', "#56D496", 12.5, None, 0),
        (140, "$ humming mcp", "#F4F1EC", 13.5, "600", 0),
        (164, "● stdio ready · 11 tools · protocol 2024-11-05", "#EE7D99", 12.5, None, 0),
        (214, '$ curl -H "Authorization: Bearer $TOKEN" \\', "#F4F1EC", 13, "600", 0),
        (236, "http://127.0.0.1:47821/v1/streams   →   200 OK · local-api.json", "#A39D95", 12.5, None, 16),
    ]
    card2 = (
        bento_card_shell(c2x, c2y, cw, ch, "Native CLI, /v1/streams & 11-Tool MCP", "127.0.0.1 · local-api.json", t, t["accent"])
        + rect(tx, ty, tw, th, t["terminal"], t["border_strong"], 1, 6)
        + rect(tx, ty, tw, 32, "#1F1D22", rx=6)
        + line(tx, ty + 32, tx + tw, ty + 32, "#2E2B36")
        + "".join(f'  <circle cx="{tx + dx}" cy="{ty + 16}" r="4" fill="#4A4554"/>\n' for dx in (18, 32, 46))
        + txt(tx + tw - 16, ty + 20, "humming-cli · local loopback", MONO, 11, "#A39D95", anchor="end")
        + line(tx + 20, ty + 112, tx + tw - 20, ty + 112, "#26232D")
        + line(tx + 20, ty + 186, tx + tw - 20, ty + 186, "#26232D")
        + "".join(txt(tx + 20 + pad, ty + dy, s, MONO, sz, col, wt) for dy, s, col, sz, wt, pad in term_cmds)
    )

    kx, ky, vx, vy = c3x + 20, c3y + 62, c3x + 20, c3y + 178
    keys = "".join(keycap_svg(kx + dx, ky + 18, lbl, t, w=kw)[0] for dx, lbl, kw in ((20, "Ctrl", 62), (102, "Shift", 72), (194, "Space", 88), (378, "2× Tap", 92)))
    vocab_rows = [
        (42, "“cube cuddle over gRPC”", "kubectl over gRPC", t["ok_tint"], t["ok"]),
        (96, "“post gres on graph Q L”", "PostgreSQL on GraphQL", t["accent_tint"], t["accent_ink"]),
    ]
    card3 = (
        bento_card_shell(c3x, c3y, cw, ch, "Smart Double-Tap Lock & Dev Vocab", "-5.47% Tech WER", t, t["ok"])
        + rect(kx, ky, 338, 100, t["recessed"], t["border"], 1, 6)
        + rect(kx + 358, ky, 338, 100, t["recessed"], t["border"], 1, 6)
        + keys
        + txt(kx + 92, ky + 40, "+", MONO, 14, t["muted"], anchor="middle")
        + txt(kx + 184, ky + 40, "+", MONO, 14, t["muted"], anchor="middle")
        + txt(kx + 20, ky + 80, "Hold · Push-to-Talk dictation", MONO, 11.5, t["muted"], "600")
        + rect(kx + 486, ky + 18, 186, 34, t["card"], t["accent_strong"], 1, 17)
        + f'  <circle cx="{kx + 504}" cy="{ky + 35}" r="4" fill="{t["rec"]}"/>\n'
        + txt(kx + 516, ky + 39.5, "Smart Lock Active", MONO, 12, t["accent_ink"], "600")
        + txt(kx + 378, ky + 80, "Double-tap to lock hands-free", MONO, 11.5, t["muted"], "600")
        + rect(vx, vy, 696, 152, t["recessed"], t["border"], 1, 6)
        + txt(vx + 20, vy + 26, "DEVVOCAB PHRASE FUSION · core/src/vocab.rs", MONO, 11, t["accent_ink"], "700", ls="0.9")
        + "".join(
            rect(vx + 20, vy + dy, 290, 40, t["card"], t["border"], 1, 4)
            + txt(vx + 34, vy + dy + 25, spoken, SANS, 14, t["muted"])
            + h_arrow(vx + 322, vy + dy + 20, vx + 370, t["accent"], 2)
            + rect(vx + 384, vy + dy, 292, 40, bg_c, t["border_strong"], 1, 4)
            + txt(vx + 400, vy + dy + 25, norm, MONO, 14, fg_c, "700")
            for dy, spoken, norm, bg_c, fg_c in vocab_rows
        )
    )

    c_crop4, el_crop4 = cropped_frame(typed_src, c4x + 20, c4y + 62, 266, 268, 0, 628, 540, 544, t, clip_id=f"featTyped_{mode}", rx=8)
    ax, ay, aw = c4x + 306, c4y + 62, 410
    card4 = (
        bento_card_shell(c4x, c4y, cw, ch, "Android 14 IME + Avro Bangla", "5.86× FastAnything", t, t["accent"])
        + el_crop4
        + rect(ax, ay, aw, 164, t["recessed"], t["border"], 1, 6)
        + txt(ax + 20, ay + 26, "AVRO BANGLA PHONETIC · QWERTY", MONO, 11, t["accent_ink"], "700", ls="0.9")
        + rect(ax + 20, ay + 40, aw - 40, 38, t["card"], t["border"], 1, 4)
        + txt(ax + 34, ay + 64, "ami bangla likhi", MONO, 15, t["muted"], "600")
        + v_arrow(f"{ax + aw / 2:.1f}", ay + 83, ay + 104, t["accent"], 2)
        + rect(ax + 20, ay + 108, aw - 40, 44, t["card"], t["border_strong"], 1, 4)
        + txt(ax + 34, ay + 137, "আমি বাংলা লিখি", BANGLA_SANS, 22, t["ink"], "600")
        + rect(ax, ay + 180, 197, 88, t["recessed"], t["border"], 1, 6)
        + txt(ax + 18, ay + 214, "6 Languages", MONO, 18, t["ink"], "700")
        + txt(ax + 18, ay + 242, "On-device neural", SANS, 13, t["muted"])
        + rect(ax + 213, ay + 180, 197, 88, t["recessed"], t["border"], 1, 6)
        + txt(ax + 231, ay + 214, "FlorisBoard", MONO, 18, t["ok"], "700")
        + txt(ax + 231, ay + 242, "Apache-2.0 · 5 themes", SANS, 13, t["muted"])
    )
    svg = svg_open(w, h, t, c_crop1 + c_crop4) + header + card1 + card2 + card3 + card4 + "</svg>\n"
    out = os.path.join(root, f"docs/showcase-features-{mode}.png")
    render_svg(svg, out, w, h)
    return out, (w, h)


def render_pipeline(root, mode, bench_fast):
    w, h, t = 1600, 600, THEMES[mode]
    by_key = {k: r for r in bench_fast["results"] for k in ("bk-tree", "bangla", "vad") if k in r["workload"].lower()}
    stages = [
        ("[01]", "Capture", "Mic + OS Loopback", "mic", ["[You] + [Remote]", "Whisper -54 dB"], "16 / 48 kHz PCM", False),
        ("[02]", "DSP", "80 Hz HPF + Sinc", "wave", ["80 Hz rumble cut", "Hann sinc resample"], "Zero-alloc frames", False),
        ("[03]", "ONNX ASR", "Parakeet CPU int8", "cpu", ["0.31% Best · 0.030 Fast", "Moonshine 184 MB Lite"], "sherpa-onnx", True),
        ("[04]", "FastAnything", "humming-core-fast", "bolt", ["DevVocab · Snippets", "BK-Tree + Avro Bangla"], "Rust + WASM parity", True),
        ("[05]", "Output", "App · CLI · MCP", "term", ["Types at cursor", "11-tool MCP · /v1/process"], "127.0.0.1 loopback", False),
    ]
    header = section_header("03 · ON-DEVICE SIGNAL FLOW", "Microphone to clean text — entirely on your silicon.", "ZERO CLOUD ROUND-TRIP", t, rule_y=114)
    x0, y0, cw, ch, gap, nodes = 52, 136, 272, 248, 34, []
    for i, (idx, title, sub, icon, bullets, tag, hi) in enumerate(stages):
        cx = x0 + i * (cw + gap)
        nodes.append(
            rect(cx, y0, cw, ch, t["card"], t["border_strong"] if hi else t["border"], 1.25, 6)
            + f'  <path d="M {cx + 6} {y0} H {cx + cw - 6} a 6 6 0 0 1 6 6 V {y0 + 40} H {cx} V {y0 + 6} a 6 6 0 0 1 6 -6 z" fill="{t["recessed"]}"/>\n'
            + (rect(cx, y0, cw, 3, t["accent_strong"], rx=1.5) if hi else "")
            + line(cx, y0 + 40, cx + cw, y0 + 40, t["border"])
            + txt(cx + 18, y0 + 25, idx, MONO, 12, t["accent_ink"], "700")
            + f'  <g transform="translate({cx + cw - 40},{y0 + 8})" fill="none" stroke="{t["accent"] if hi else t["muted"]}" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round">{STAGE_ICONS[icon]}</g>\n'
            + txt(cx + 18, y0 + 76, title, SERIF, 22, t["ink"], "600")
            + txt(cx + 18, y0 + 100, sub, MONO, 12.5, t["accent_ink"], "600")
            + line(cx + 18, y0 + 116, cx + cw - 18, y0 + 116, t["border"])
            + "".join(f'  <circle cx="{cx + 22}" cy="{y0 + 140 + bi * 26}" r="2.2" fill="{t["accent"]}"/>\n' + txt(cx + 32, y0 + 144 + bi * 26, bl, SANS, 13.5, t["ink"]) for bi, bl in enumerate(bullets))
            + rect(cx + 16, y0 + ch - 44, cw - 32, 28, t["recessed"], t["border"], 1, 4)
            + txt(f"{cx + cw / 2:.1f}", y0 + ch - 26, tag, MONO, 11.5, t["muted"], "600", "middle")
            + (h_arrow(cx + cw + 3, y0 + ch // 2, cx + cw + gap - 4, t["accent"]) if i < len(stages) - 1 else "")
        )
    b_text = "LOCAL EXECUTION BOUNDARY · ZERO OUTBOUND PACKETS"
    b_pw = round(len(b_text) * 7.2 + 46)
    b_px = (w - b_pw) // 2
    boundary = (
        line(52, 416, 1548, 416, t["border_strong"], 1, "4 4")
        + rect(b_px, 402, b_pw, 28, t["bg"], t["border_strong"], 1, 4)
        + f'  <circle cx="{b_px + 16}" cy="416" r="3.8" fill="{t["ok"]}"/>\n'
        + txt(b_px + 28, 420, b_text, MONO, 11, t["ok"], "600", ls="0.6")
    )
    bk, bn, vd = by_key["bk-tree"], by_key["bangla"], by_key["vad"]
    callouts = [
        (f'{bk["speedup_x"]:.2f}×', "BK-Tree WASM", f'{bk["before_us"]:.2f} → {bk["after_us"]:.2f} us/op', t["accent"]),
        (f'{bn["speedup_x"]:.2f}×', "Avro Bangla", f'{bn["before_us"]:.2f} → {bn["after_us"]:.2f} us/op', t["accent"]),
        (f'{vd["speedup_x"]:.2f}×', "10s VAD", f'{vd["before_us"]:.2f} → {vd["after_us"]:.2f} us/op', t["ink"]),
        ("0", "Network Telemetry", "Offline by default", t["ok"]),
    ]
    callout_svg = metric_strip(52, 446, 1496, 114, callouts, t, val_size=30, sub_size=15.5, pad_x=26, val_y=44, sub_y=73, sub2_y=96, sub2_size=12, sw=1.25)
    out = os.path.join(root, f"docs/showcase-pipeline-{mode}.png")
    render_svg(svg_open(w, h, t) + header + "".join(nodes) + boundary + callout_svg + "</svg>\n", out, w, h)
    return out, (w, h)


def render_benchmarks(root, mode, bench_wer, bench_ab, bench_fast):
    _, mm = read_app_version(root)
    w, h, t = 1600, 780, THEMES[mode]
    header = section_header("04 · DATA-DRIVEN BENCHMARKS", "CPU int8 accuracy, 8.7 MB footprint, and FastAnything v3.", "LIBRISPEECH · INSTALLERS · WASM", t, ky=58, ty=92, pill_y=52, rule_y=110)

    pa_x, pa_y, pa_w, track_w = 52, 126, 736, 688
    panel_a = [panel_box(pa_x, pa_y, pa_w, 308, "PANEL A · CLEAN ACCURACY (WER %, LOWER IS BETTER)", "test-clean (n=30)", t)]
    wer_rows = [
        ("Humming Best (CPU)", "humming_best", t["ok"], True),
        ("Humming Multi (CPU)", "humming_multi", t["accent"], True),
        ("Humming Fast (CPU)", "humming_fast", t["accent"], True),
        ("faster-whisper large-v3-turbo (T4 GPU)", "faster_whisper_large_v3_turbo_gpu", t["bar_neutral"], False),
        ("faster-whisper small.en (CPU)", "faster_whisper_small_en_cpu", t["bar_neutral"], False),
    ]
    for idx, (label, key, fill_col, hi) in enumerate(wer_rows):
        val, ry = bench_wer["models"][key]["conditions"]["clean"]["wer_pct"], pa_y + 68 + idx * 46
        panel_a.append(
            txt(pa_x + 24, ry, label, SANS, 13.5, t["ink"] if hi else t["muted"], "600" if hi else "400")
            + txt(pa_x + pa_w - 24, ry, f"{val:.2f}%", MONO, 13.5, fill_col if hi else t["muted"], "700", "end")
            + rect(pa_x + 24, ry + 8, track_w, 11, t["recessed"], rx=3)
            + rect(pa_x + 24, ry + 8, f"{max(8.0, track_w * (val / 2.20)):.1f}", 11, fill_col, rx=3)
        )

    pb_x, pb_y, pb_w = 812, 126, 736
    panel_b = [panel_box(pb_x, pb_y, pb_w, 308, "PANEL B · DESKTOP INSTALLER FOOTPRINT", "Windows x64 .exe (MB)", t)]
    size_rows = [
        (f"Humming v{mm} (Win x64 .exe)", 8.7, "20× smaller vs Granola", t["ok"], True),
        ("Hex (Anomaly v3.5.0 Win .exe)", 77.2, "", t["bar_neutral"], False),
        ("Granola (v7.853.5 Win .exe)", 171.4, "", t["bar_neutral"], False),
    ]
    for idx, (label, mb, badge, fill_col, hi) in enumerate(size_rows):
        ry = pb_y + 76 + idx * 58
        b_svg = (rect(pb_x + pb_w - 262, ry - 15, 168, 22, t["ok_tint"], t["border"], 1, 4) + txt(pb_x + pb_w - 178, ry, badge, MONO, 11, t["ok"], "700", "middle")) if badge else ""
        panel_b.append(
            txt(pb_x + 24, ry, label, SANS, 14, t["ink"] if hi else t["muted"], "600" if hi else "400") + b_svg
            + txt(pb_x + pb_w - 24, ry, f"{mb:.1f} MB", MONO, 14, fill_col if hi else t["muted"], "700", "end")
            + rect(pb_x + 24, ry + 10, track_w, 14, t["recessed"], rx=3)
            + rect(pb_x + 24, ry + 10, f"{max(14.0, track_w * (mb / 180.0)):.1f}", 14, fill_col, rx=3)
        )
    panel_b.append(rect(pb_x + 24, pb_y + 248, track_w, 42, t["recessed"], t["border"], 1, 4) + txt(pb_x + 40, pb_y + 273, "Verified from GitHub Releases & Granola feeds · Speech models download on demand", MONO, 11.5, t["muted"]))

    pc_x, pc_y, pc_w, pc_h, split_x = 52, 454, 1496, 286, 800
    panel_c = [
        panel_box(pc_x, pc_y, pc_w, pc_h, "PANEL C1 · FASTANYTHING WASM SPEEDUPS", "Tech terms WER %", t),
        line(split_x, pc_y, split_x, pc_y + pc_h, t["border"]),
        txt(split_x - 24, pc_y + 28, "log10 scale · 100% Rust/WASM parity", MONO, 11, t["muted"], anchor="end"),
        txt(split_x + 24, pc_y + 28, f'PANEL C2 · DEVVOCAB A/B (v3-ab-gate.json, {bench_ab["date_utc"][:10]})', MONO, 11.5, t["accent_ink"], "700", ls="1.0"),
    ]
    name_map = {"Autocorrect": "8k BK-Tree Autocorrect", "Bangla": "Bangla 200-Sentence", "VAD": "10s VAD Framing"}
    wasm_tw, max_log = (split_x - pc_x) - 48, math.log10(300.0)
    for idx, row in enumerate(sorted(bench_fast["results"], key=lambda r: r["speedup_x"], reverse=True)):
        sp, ry = row["speedup_x"], pc_y + 70 + idx * 56
        short = next((v for k, v in name_map.items() if k in row["workload"]), row["workload"])
        hi = sp >= 5.0
        panel_c.append(
            txt(pc_x + 24, ry, short, SANS, 14, t["ink"], "600")
            + txt(split_x - 122, ry, f'{row["before_us"]:.2f} → {row["after_us"]:.2f} us/op', MONO, 12, t["muted"], anchor="end")
            + rect(split_x - 110, ry - 15, 86, 22, t["accent_tint"] if hi else t["recessed"], t["border"], 1, 4)
            + txt(split_x - 67, ry, f"{sp:.2f}×", MONO, 12, t["accent_ink"] if hi else t["ink"], "700", "middle")
            + rect(pc_x + 24, ry + 10, wasm_tw, 12, t["recessed"], rx=3)
            + rect(pc_x + 24, ry + 10, f"{max(14.0, wasm_tw * (math.log10(max(1.01, sp)) / max_log)):.1f}", 12, t["accent"] if hi else t["ink"], rx=3)
        )
    axis_y = pc_y + 246
    panel_c.append(line(pc_x + 24, axis_y, pc_x + 24 + wasm_tw, axis_y, t["border"]))
    for tv, tl in ((1.0, "1×"), (10.0, "10×"), (100.0, "100×"), (300.0, "300×")):
        tx_pos = f"{pc_x + 24 + wasm_tw * (math.log10(tv) / max_log):.1f}"
        anc = "start" if tv == 1.0 else ("end" if tv == 300.0 else "middle")
        panel_c.append(line(tx_pos, axis_y - 3, tx_pos, axis_y + 3, t["border_strong"]) + txt(tx_pos, axis_y + 18, tl, MONO, 11, t["muted"], anchor=anc))

    ab_fast, ab_best = bench_ab["models"]["humming_fast"]["vocab_ab"], bench_ab["models"]["humming_best"]["vocab_ab"]
    for idx, (m_lbl, st) in enumerate((("Humming Fast (110M CPU)", ab_fast["tech_dev_vocab"]), ("Humming Best (0.6B CPU)", ab_best["tech_dev_vocab"]))):
        raw_w, aft_w, dlt_w, by = st["asr_raw_wer"], st["after_vocab_wer"], st["delta_wer"], pc_y + 70 + idx * 78
        panel_c.append(
            txt(split_x + 24, by, m_lbl, SANS, 14, t["ink"], "600")
            + txt(pc_x + pc_w - 114, by, f"{raw_w:.2f}% → {aft_w:.2f}%", MONO, 13, t["ink"], "600", "end")
            + rect(pc_x + pc_w - 102, by - 15, 78, 22, t["ok_tint"], t["border"], 1, 4)
            + txt(pc_x + pc_w - 63, by, f"{dlt_w:.2f}%", MONO, 12, t["ok"], "700", "middle")
            + txt(split_x + 24, by + 22, "ASR raw", MONO, 11, t["muted"])
            + rect(split_x + 116, by + 12, 576, 10, t["recessed"], rx=3)
            + rect(split_x + 116, by + 12, f"{576.0 * (raw_w / 18.0):.1f}", 10, t["bar_neutral"], rx=3)
            + txt(split_x + 24, by + 40, "+ DevVocab", MONO, 11, t["ok"], "600")
            + rect(split_x + 116, by + 30, 576, 10, t["recessed"], rx=3)
            + rect(split_x + 116, by + 30, f"{576.0 * (aft_w / 18.0):.1f}", 10, t["ok"], rx=3)
        )
    ny = pc_y + 226
    fc, fo, bc, bo = ab_fast["clean"]["after_vocab_wer"], ab_fast["test_other"]["after_vocab_wer"], ab_best["clean"]["after_vocab_wer"], ab_best["test_other"]["after_vocab_wer"]
    panel_c.append(
        rect(split_x + 24, ny, 700, 44, t["recessed"], t["border"], 1, 4)
        + f'  <circle cx="{split_x + 40}" cy="{ny + 22}" r="4" fill="{t["ok"]}"/>\n'
        + txt(split_x + 52, ny + 26, f"0.00% clean/other regression (Fast {fc:.2f}%/{fo:.2f}%, Best {bc:.2f}%/{bo:.2f}%)", MONO, 12, t["ok"], "600")
    )
    out = os.path.join(root, f"docs/showcase-benchmarks-{mode}.png")
    render_svg(svg_open(w, h, t) + header + "".join(panel_a) + "".join(panel_b) + "".join(panel_c) + "</svg>\n", out, w, h)
    return out, (w, h)


def render_downloads(root, mode):
    ver, _ = read_app_version(root)
    w, h, t = 1600, 500, THEMES[mode]
    header = section_header(f"05 · MULTI-PLATFORM RELEASES · v{ver}", "Native installers for all five platforms.", "16 VERIFIED ASSETS · SHA-256", t, ky=60, ty=95, title_size=29, pill_y=54, rule_y=112)
    cards_data = [
        ("Android", "ARM64", "Android 8.0+ · Signed APK", "~34.9 MB", f"Humming-{ver}.apk", "Obtainium · Play AAB (~39.2 MB)", "Dot-Matrix Strip + Parakeet", t["ok"]),
        ("iPhone & iPad", "iOS 16+", "Sideload · Unsigned IPA", "~1.0 MB", f"Humming_{ver}_unsigned.ipa", "AltStore / SideStore Source", "Dot-Matrix Strip + Bangla", t["accent"]),
        ("Windows", "x64", "Windows 10 / 11 · NSIS", "~8.7 MB", f"Humming_{ver}_x64-setup.exe", "Scoop · MSI (~12.3 MB) · .sig", "WASAPI + Ctrl+K + 11-tool MCP", t["ok"]),
        ("macOS", "Universal", "macOS 11+ · ARM + Intel", "~25.6 MB", f"Humming_{ver}_universal.dmg", "Homebrew Tap · .tar.gz (~26.2 MB)", "Apple Silicon + CoreML", t["ok"]),
        ("Linux", "x86-64", "Debian / Ubuntu / AppImage", "~18.7 MB", f"Humming_{ver}_amd64.deb", "AppImageHub · AppImage (~95.4 MB)", "PipeWire + Ctrl+K + CLI", t["ok"]),
    ]
    x0, y0, cw, ch, gap, els = 52, 138, 286, 236, 16.5, []
    for i, (name, arch, sub, size, fname, alt, note, dot_col) in enumerate(cards_data):
        cx = x0 + i * (cw + gap)
        sz_col = t["ok"] if dot_col == t["ok"] else t["accent_ink"]
        arch_w = round(len(arch) * 6.8 + 26)
        ax = cx + cw - 16 - arch_w
        els.append(
            rect(cx, y0, cw, ch, t["card"], t["border_strong"], 1.25, 6)
            + f'  <path d="M {cx + 6} {y0} H {cx + cw - 6} a 6 6 0 0 1 6 6 V {y0 + 42} H {cx} V {y0 + 6} a 6 6 0 0 1 6 -6 z" fill="{t["recessed"]}"/>\n'
            + line(cx, y0 + 42, cx + cw, y0 + 42, t["border"])
            + txt(cx + 16, y0 + 26.5, name, SANS, 14.5, t["ink"], "600")
            + rect(ax, y0 + 9, arch_w, 24, t["card"], t["border"], 1, 4)
            + f'  <circle cx="{ax + 10}" cy="{y0 + 21}" r="3" fill="{dot_col}"/>\n'
            + txt(ax + 19, y0 + 25, arch, MONO, 10.5, t["ink"], "600")
            + txt(cx + 16, y0 + 68, sub, MONO, 11, t["muted"])
            + txt(cx + 16, y0 + 106, size, MONO, 28, sz_col, "700")
            + rect(cx + 16, y0 + 122, cw - 32, 32, t["recessed"], t["border"], 1, 4)
            + txt(f"{cx + cw / 2:.1f}", y0 + 142, fname, MONO, 10.5, t["ink"], "600", "middle")
            + txt(cx + 16, y0 + 178, alt, MONO, 10.8, t["muted"])
            + line(cx + 16, y0 + 194, cx + cw - 16, y0 + 194, t["border"])
            + txt(cx + 16, y0 + 217, note, SANS, 12.2, t["ink"])
        )
    footer = (
        rect(52, 396, 1496, 56, t["card"], t["border_strong"], 1, 6)
        + f'  <circle cx="76" cy="424" r="4" fill="{t["ok"]}"/>\n'
        + txt(90, 428.5, "SHA256SUMS.txt  ·  Ed25519 Tauri Minisign  ·  Android Cert 8C:8B:68:BB…3E:1F:C6  ·  Apache-2.0 · Zero Telemetry", MONO, 12, t["ok"], "600")
        + txt(1524, 428.5, f"releases/tag/v{ver}", MONO, 12, t["accent_ink"], "700", "end")
    )
    out = os.path.join(root, f"docs/showcase-downloads-{mode}.png")
    render_svg(svg_open(w, h, t) + header + "".join(els) + footer + "</svg>\n", out, w, h)
    return out, (w, h)


def main():
    default_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    ap = argparse.ArgumentParser(description="Render Atelier visual showcase PNGs in dark & light themes.")
    ap.add_argument("root", nargs="?", default=default_root, help="Repository root (default: auto-detected)")
    args = ap.parse_args()
    bench_wer = load_json(os.path.join(args.root, "docs/bench/v2-colab-multicondition-wer.json"))
    bench_ab = load_json(os.path.join(args.root, "docs/bench/v3-ab-gate.json"))
    bench_fast = load_json(os.path.join(args.root, "docs/bench/v3-fastanything-bench.json"))
    for mode in ("dark", "light"):
        for path, size in (render_platforms(args.root, mode), render_features(args.root, mode), render_pipeline(args.root, mode, bench_fast), render_benchmarks(args.root, mode, bench_wer, bench_ab, bench_fast), render_downloads(args.root, mode)):
            print(f"wrote {os.path.relpath(path, args.root)} ({size[0]}x{size[1]})")


if __name__ == "__main__":
    main()
