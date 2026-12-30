"""Shared Atelier Ink & Alabaster SVG rendering primitives and components."""
import base64, html, json, os, shutil, struct, subprocess

SERIF = "Noto Serif, Liberation Serif, DejaVu Serif, serif"
SANS = "Liberation Sans, DejaVu Sans, sans-serif"
MONO = "Liberation Mono, DejaVu Sans Mono, monospace"
BANGLA_SANS = "Noto Sans Bengali, FreeSans, sans-serif"

DARK_THEME = {
    "name": "Obsidian Velour", "bg": "#0E0D0F", "card": "#161518", "recessed": "#1F1D22", "terminal": "#111014", "backdrop": "#121114",
    "border": "#2A2730", "border_strong": "#3E3A46", "ink": "#F4F1EC", "muted": "#A39D95", "accent": "#E56B8A", "accent_ink": "#EE7D99",
    "accent_strong": "#C23E61", "accent_tint": "#2A1820", "ok": "#56D496", "ok_tint": "#14261E", "rec": "#FF5270", "bar_neutral": "#5A5563", "shadow_op": "0.44",
}
LIGHT_THEME = {
    "name": "Archival Alabaster", "bg": "#FAF8F5", "card": "#FFFFFF", "recessed": "#F2EFEA", "terminal": "#19181C", "backdrop": "#F2EFEA",
    "border": "#E5E0D8", "border_strong": "#CFC8BD", "ink": "#181715", "muted": "#5C5750", "accent": "#B8385C", "accent_ink": "#9A2B4B",
    "accent_strong": "#A02E4F", "accent_tint": "#F8ECEF", "ok": "#15693F", "ok_tint": "#E8F4EE", "rec": "#C42344", "bar_neutral": "#B4ACA0", "shadow_op": "0.10",
}
THEMES = {"dark": DARK_THEME, "light": LIGHT_THEME}
esc = html.escape

def read_png_b64_and_size(path):
    with open(path, "rb") as fh:
        data = fh.read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"Expected PNG image: {path}")
    return base64.b64encode(data).decode("ascii"), *struct.unpack(">II", data[16:24])

def load_json(path):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)

def read_app_version(root):
    ver = load_json(os.path.join(root, "desktop/src-tauri/tauri.conf.json"))["version"]
    parts = ver.split(".")
    mm = ".".join(parts[:2]) if len(parts) >= 2 else ver
    return ver, mm

def render_svg(svg, out_path, w, h):
    rsvg = shutil.which("rsvg-convert")
    if not rsvg:
        raise FileNotFoundError("rsvg-convert is required (install librsvg2-bin)")
    proc = subprocess.run([rsvg, "-w", str(w), "-h", str(h), "-f", "png", "-o", out_path], input=svg.encode("utf-8"), capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError(f"rsvg-convert failed for {out_path}: {proc.stderr.decode('utf-8', 'replace')}")

def rect(x, y, w, h, fill, stroke=None, sw=1, rx=0):
    return f'  <rect x="{x}" y="{y}" width="{w}" height="{h}"{f" rx=\"{rx}\"" if rx else ""} fill="{fill}"{f" stroke=\"{stroke}\" stroke-width=\"{sw}\"" if stroke else ""}/>\n'

def line(x1, y1, x2, y2, stroke, sw=1, dash=None):
    return f'  <line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{stroke}" stroke-width="{sw}"{f" stroke-dasharray=\"{dash}\"" if dash else ""}/>\n'

def txt(x, y, s, font=SANS, size=14, fill="#F4F1EC", weight=None, anchor=None, ls=None):
    attrs = "".join(f' {k}="{v}"' for k, v in (("text-anchor", anchor), ("font-weight", weight), ("letter-spacing", ls)) if v)
    return f'  <text x="{x}" y="{y}"{attrs} font-family="{font}" font-size="{size}" fill="{fill}">{esc(s)}</text>\n'

def svg_open(w, h, t=DARK_THEME, defs="", *, frame_pad=20, frame_rx=6, accent_h=3, shadow_dy=8, shadow_blur=9, shadow_op=None, draw_frame=True):
    op = shadow_op if shadow_op is not None else t["shadow_op"]
    out = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">\n  <defs>\n'
           f'    <filter id="matteShadow" x="-15%" y="-15%" width="140%" height="140%"><feDropShadow dx="0" dy="{shadow_dy}" stdDeviation="{shadow_blur}" flood-color="#000000" flood-opacity="{op}"/></filter>\n{defs}  </defs>\n'
           + rect(0, 0, w, h, t["bg"]))
    if draw_frame:
        fw, fh = w - frame_pad * 2, h - frame_pad * 2
        out += rect(frame_pad, frame_pad, fw, fh, "none", t["border"], 1.5 if frame_pad >= 28 else 1, frame_rx) + rect(frame_pad, frame_pad, fw, accent_h, t["accent_strong"], rx=accent_h / 2)
    return out

def icon_block(root, x, y, sz, t=DARK_THEME, clip_id="iconClip"):
    b64, _, _ = read_png_b64_and_size(os.path.join(root, "play/graphics/icon-512.png"))
    rx = round(sz * 0.22)
    return (f'    <clipPath id="{clip_id}"><rect x="{x}" y="{y}" width="{sz}" height="{sz}" rx="{rx}"/></clipPath>\n',
            f'  <image x="{x}" y="{y}" width="{sz}" height="{sz}" href="data:image/png;base64,{b64}" clip-path="url(#{clip_id})" preserveAspectRatio="xMidYMid slice"/>\n' + rect(x, y, sz, sz, "none", t["border_strong"], 1, rx))

def device_frame(path, x, y, t=DARK_THEME, *, target_w=None, target_h=None, pad=6, outer_r=14, inner_r=9, clip_id="devClip", shadow=True):
    b64, sw, sh = read_png_b64_and_size(path)
    if target_h is not None:
        ih, iw = target_h - pad * 2, round(sw * (target_h - pad * 2) / sh)
    elif target_w is not None:
        iw, ih = target_w - pad * 2, round(sh * (target_w - pad * 2) / sw)
    else:
        raise ValueError("Provide target_w or target_h")
    fw, fh, ix, iy = iw + pad * 2, ih + pad * 2, x + pad, y + pad
    clip = f'    <clipPath id="{clip_id}"><rect x="{ix}" y="{iy}" width="{iw}" height="{ih}" rx="{inner_r}"/></clipPath>\n'
    el = (f'  <g{" filter=\"url(#matteShadow)\"" if shadow else ""}>\n  {rect(x, y, fw, fh, t["card"], t["border_strong"], 1.25, outer_r)}'
          f'    <image x="{ix}" y="{iy}" width="{iw}" height="{ih}" href="data:image/png;base64,{b64}" clip-path="url(#{clip_id})" preserveAspectRatio="xMidYMid meet"/>\n'
          f'  {rect(ix, iy, iw, ih, "none", t["border"], 0.75, inner_r)}  </g>\n')
    return clip, el, fw, fh

def cropped_frame(path, vx, vy, vw, vh, sx, sy, sw_crop, sh_crop, t, *, clip_id="cropClip", rx=8):
    b64, sw, sh = read_png_b64_and_size(path)
    sc = min(vw / sw_crop, vh / sh_crop)
    ox, oy = vx + (vw - sw_crop * sc) / 2.0, vy + (vh - sh_crop * sc) / 2.0
    return (f'    <clipPath id="{clip_id}"><rect x="{vx}" y="{vy}" width="{vw}" height="{vh}" rx="{rx}"/></clipPath>\n',
            rect(vx, vy, vw, vh, t["recessed"], rx=rx) + f'  <image x="{ox - sx * sc:.2f}" y="{oy - sy * sc:.2f}" width="{sw * sc:.2f}" height="{sh * sc:.2f}" href="data:image/png;base64,{b64}" clip-path="url(#{clip_id})" preserveAspectRatio="none"/>\n' + rect(vx, vy, vw, vh, "none", t["border_strong"], 1, rx))

def overlay_pill_svg(x, y, t=DARK_THEME, *, width=548, height=56, hint="2× Tap", chip_first=False):
    cy, bars_h = y + height / 2.0, (10, 22, 16, 26, 12)
    bar_x0, step = x + (298 if chip_first else 206), 7 if chip_first else 8
    bars = "".join(f'    <rect x="{bar_x0 + i * step}" y="{cy - bh / 2:.1f}" width="3.5" height="{bh}" rx="1.75" fill="{t["accent"] if i % 2 == 0 else t["accent_strong"]}"/>\n' for i, bh in enumerate(bars_h))
    chip_x, chip_w = (x + 182, 96) if chip_first else (bar_x0 + 70, 112)
    div_x, ch_h = (x + 346, 28) if chip_first else (bar_x0 + 54, 30)
    csz = 11.5 if chip_first else 12
    return (f'  <g filter="url(#matteShadow)">\n  {rect(x, y, width, height, t["card"], t["border_strong"], 1.25, height // 2)}'
            f'    <circle cx="{x + 26}" cy="{cy:.1f}" r="4.5" fill="{t["rec"]}"/>\n'
            f'  {txt(x + 40, f"{cy + 5:.1f}", "Listening", SANS, 14 if chip_first else 15, t["ink"], "600")}'
            f'  {txt(x + (114 if chip_first else 118), f"{cy + 5:.1f}", "· 0:12", MONO, 13.5 if chip_first else 14, t["muted"], "600")}'
            f'{"" if chip_first else bars}  {line(div_x, y + 13, div_x, y + height - 13, t["border"])}'
            f'  {rect(chip_x, y + (height - ch_h) // 2, chip_w, ch_h, t["recessed"], t["border"] if chip_first else t["border_strong"], 1, ch_h // 2)}'
            f'  {txt(f"{chip_x + chip_w / 2:.1f}", f"{cy + 4.5:.1f}", "Smart Lock", MONO, csz, t["accent_ink"], "600", "middle")}'
            f'{bars if chip_first else ""}  {txt(x + width - 24, f"{cy + 4.5:.1f}", hint, MONO, csz, t["muted"], "600", "end")}  </g>\n')

def status_pill(x, y, text, t=DARK_THEME, *, font_size=12.5, h=32, dot_color=None, align="left"):
    w = round(len(text) * (font_size * 0.60) + (40 if align == "right" else 42))
    px = x - w if align == "right" else x
    return (rect(px, y, w, h, t["card"], t["border_strong"], 1, 4) + f'  <circle cx="{px + (14 if align == "right" else 15)}" cy="{y + h / 2:.1f}" r="{3.8 if align == "right" else 4}" fill="{dot_color or t["ok"]}"/>\n'
            + txt(px + (25 if align == "right" else 27), f"{y + h * 0.65:.1f}", text, MONO, font_size, t["ink"], "600")), w

def chips_svg(x0, y, items, t=DARK_THEME, *, font_size=14, h=34, gap=10):
    cx, parts = x0, []
    for label in items:
        cw = round(len(label) * font_size * 0.61 + 28)
        parts.extend((rect(cx, y, cw, h, t["card"], t["border_strong"], 1, 4), txt(f"{cx + cw / 2:.1f}", f"{y + h * 0.66:.1f}", label, MONO, font_size, t["ink"], "600", "middle")))
        cx += cw + gap
    return "".join(parts), cx

def metric_strip(x, y, w, h, items, t=DARK_THEME, *, val_size=24, sub_size=13.5, pad_x=22, val_y=46, sub_y=78, sub2_y=None, sub2_size=14, sw=1):
    cw, parts = w / len(items), [rect(x, y, w, h, t["card"], t["border_strong"], sw, 6)]
    for i, item in enumerate(items):
        sx = x + i * cw
        if i > 0:
            parts.append(line(f"{sx:.1f}", y, f"{sx:.1f}", y + h, t["border"], sw))
        parts.append(txt(f"{sx + pad_x:.1f}", y + val_y, item[0], MONO, val_size, item[-1], "700"))
        parts.append(txt(f"{sx + pad_x:.1f}", y + sub_y, item[1], SANS, sub_size, t["ink"] if sub2_y else t["muted"], "600" if sub2_y else None))
        if sub2_y and len(item) == 4:
            parts.append(txt(f"{sx + pad_x:.1f}", y + sub2_y, item[2], MONO, sub2_size, t["muted"]))
    return "".join(parts)

def bento_card_shell(x, y, w, h, title, badge, t, badge_color=None):
    bw = round(len(badge) * 6.8 + 34)
    bx = x + w - 20 - bw
    return (rect(x, y, w, h, t["card"], t["border_strong"], 1.25, 6)
            + f'  <path d="M {x + 6} {y} H {x + w - 6} a 6 6 0 0 1 6 6 V {y + 46} H {x} V {y + 6} a 6 6 0 0 1 6 -6 z" fill="{t["recessed"]}"/>\n'
            + line(x, y + 46, x + w, y + 46, t["border"]) + txt(x + 20, y + 29, title, SANS, 15.5, t["ink"], "600")
            + rect(bx, y + 10, bw, 26, t["card"], t["border"], 1, 4) + f'  <circle cx="{bx + 13}" cy="{y + 23}" r="3.5" fill="{badge_color or t["ok"]}"/>\n'
            + txt(bx + 23, y + 27.5, badge, MONO, 11, t["ink"], "600"))

def section_header(kicker, title, pill_text, t, *, ky=60, ty=95, title_size=29, pill_y=54, rule_y=112):
    pill, _ = status_pill(1548, pill_y, pill_text, t, font_size=11.5, h=34, align="right")
    return txt(52, ky, kicker, MONO, 12, t["accent_ink"], "700", ls="1.4") + txt(52, ty, title, SERIF, title_size, t["ink"], "600", ls="-0.6") + pill + line(52, rule_y, 1548, rule_y, t["border"])

def keycap_svg(x, y, label, t, w=None):
    kw = w or round(len(label) * 8.4 + 26)
    return rect(x, y, kw, 34, t["card"], t["border_strong"], 1.25, 5) + rect(x + 2, y + 30, kw - 4, 3, t["border"], rx=1.5) + txt(f"{x + kw / 2:.1f}", y + 21.5, label, MONO, 13, t["ink"], "600", "middle"), kw

def h_arrow(x1, y, x2, col, sw=1.5):
    tip, dy = (8, 4.5) if sw <= 1.6 else (10, 5)
    return line(x1, y, x2 - (6 if sw <= 1.6 else 8), y, col, sw) + f'  <polygon points="{x2},{y} {x2 - tip},{y - dy} {x2 - tip},{y + dy}" fill="{col}"/>\n'

def v_arrow(x, y1, y2, col, sw=2):
    return line(x, y1, x, y2 - 6, col, sw) + f'  <polygon points="{x},{y2} {float(x) - 4.5},{y2 - 8} {float(x) + 4.5},{y2 - 8}" fill="{col}"/>\n'
