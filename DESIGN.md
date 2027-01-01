---
version: "4.0"
name: Humming Keyboard — Atelier Ink & Alabaster Design System
aesthetic: Quiet editorial hardware craft (archival warmth x tactile hardware restraint x live telemetry) — warm Alabaster paper & Obsidian Velour canvases, 1px architectural hairlines, native serif display headings paired with crisp system sans and tabular monospace telemetry, and restrained Rose Garnet accents.
---

# Humming Keyboard — Design System (`DESIGN.md` v4.0)

Grounded in `docs/BRAND.md`. Applies a single unified Atelier Ink & Alabaster design language across **GitHub Pages (`play/site/`)**, **Desktop (`desktop/`)**, **Floating Voice Overlay (`desktop/overlay.html`)**, **Android IME & Voice Strip (`keyboard/`)**, and **iOS App & Keyboard (`ios/`)**.

## 1. Visual Theme & Color Roles

Strict token discipline across light and dark modes. Zero raw hex overrides in components; all text/surface pairs verified >= 4.5:1 WCAG AA (most >= 6.0:1).

| Token | Light ("Archival Alabaster") | Dark ("Obsidian Velour") | Role |
|---|---|---|---|
| `--bg` | `#FAF8F5` | `#0E0D0F` | Primary page & app canvas |
| `--surface` / `--card` | `#FFFFFF` | `#161518` | Elevated card, table row, inspector surface |
| `--surface-2` | `#F2EFEA` | `#1F1D22` | Recessed tabs, code blocks, table headers, desktop secondary surfaces |
| `--line` | `#E5E0D8` | `#2A2730` | 1px structural hairline divider (no muddy box shadows) |
| `--line-strong` | `#CBC3B7` | `#3E3A46` | Active control border & keyboard keycap outline |
| `--fg` | `#181715` | `#F4F1EC` | Primary headings, dictated transcript copy |
| `--muted` | `#5C5750` | `#A39D95` | Labels, metadata, captions (>= 6.2:1 contrast) |
| `--accent` | `#B8385C` | `#E56B8A` | Live dot-matrix voice scope, active state indicator, focus ring |
| `--accent-strong` | `#A02E4F` | `#C23E61` | Primary filled CTA button (`#FFFFFF` text: 7.00:1 light / 5.05:1 dark) |
| `--accent-pressed` | `#842340` | `#A83252` | Pressed button & active tinted control (`#FFFFFF` text: 9.15:1 / 6.48:1) |
| `--accent-ink` | `#9A2B4B` | `#EE7D99` | Inline links, micro-kicker labels, active tab accents (>= 6.39:1) |
| `--ok` | `#15693F` | `#56D496` | Verified offline / SHA-256 / pass status only (never accent) |
| `--rec` | `#C42344` | `#FF5270` | Live recording state dot & stop pulse only |

### Explicit Anti-Slop Prohibitions
- **Zero purple/indigo bleed** (`#6366F1`, `#7B61FF`, `#3D8BFF` banned).
- **Zero radial aurora blobs or `blur()` neon glows** behind heroes, cards, or overlays.
- **Zero AI-hype pills, badge walls, or emoji bullet lists** (no shields.io clutter, no decorative emoji headers).
- **Zero third-party font CDNs or inline HTML styles/scripts** (`scripts/check_site.py` enforces `default-src 'self'; style-src 'self'; script-src 'self'`).
- **Zero unmeasured decorative animations**: voice scopes respond to measured audio amplitude and obey `prefers-reduced-motion: reduce`.

## 2. Typography & Scale

100% native OS font stacks (zero external font network requests, zero FOIT/CLS):
- `--font-display`: `"Iowan Old Style", "Palatino Linotype", "Book Antiqua", Palatino, Georgia, serif`
- `--font-sans`: `system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif`
- `--font-mono`: `ui-monospace, "SFMono-Regular", "JetBrains Mono", Menlo, Consolas, monospace`

| Role | Face | Size | Tracking | Weight | Use |
|---|---|---|---|---|---|
| Hero Display (`h1`) | `--font-display` | `clamp(2.6rem, 5.2vw, 4.75rem)` | `-0.035em` | `500` | Tight editorial headline (`line-height: 1.02`) |
| Section Index | `--font-mono` | `0.75rem` | `+0.10em` | `600` | Numbered technical markers (`01`, `02`, `03`...) |
| Section Heading (`h2`) | `--font-display` | `clamp(1.65rem, 2.8vw, 2.5rem)` | `-0.025em` | `500` | Editorial section titles |
| Desktop Page Title (`h1`) | `--font-display` | `24px` | `-0.025em` | `600` | Desktop workspace screen headings |
| Body | `--font-sans` | `0.95rem`-`1.05rem` | `0` | `400` | Calm technical copy, max `62ch` measure |
| Telemetry / Tables / `kbd` | `--font-mono` | `0.8125rem` | `+0.01em` | `500` | `font-variant-numeric: tabular-nums` |

## 3. Live Design References & Adapted Patterns (v4.0)

Consulted live before the v4.0 refresh; patterns adapted to Atelier Ink & Alabaster without copying code:
1. **OrbUI (`https://orbui.dev/`)** — Continuous voice & agent state choreography (`idle -> listening -> processing -> ready -> error`) inside a fixed-geometry capsule so state transitions feel alive without layout jump.
2. **Transitions.dev (`https://transitions.dev/`)** — Crisp, interruptible UI transitions (`160ms-220ms`, `cubic-bezier(0.22, 1, 0.36, 1)`) strictly animating compositor-only `transform` and `opacity`, with instant fallback under `prefers-reduced-motion: reduce`.
3. **Bencho (`https://bencho.dev/`)** — Direct-manipulation tactile micro-interactions: subtle `0.97` active press detent, crisp filter chips and segmented switches, inline shortcut keycap reveal, and zero-modal friction.
4. **Awesmos (`https://awesmos.com/`)** — Asymmetric editorial hero staging with framed hardware captures, generous negative space, and hairline-ruled bento/download grids.
5. **EvilCharts (`https://evilcharts.com/`)** — High-contrast tabular monospace telemetry, crisp baseline rules, and immediate scan hierarchy for benchmarks and model metrics.

## 4. Motion & Micro-Interaction Contract

- **Easing**: `--ease-atelier: cubic-bezier(0.22, 1, 0.36, 1)` across CSS, Compose (`CubicBezierEasing(0.22f, 1f, 0.36f, 1f)`), and SwiftUI (`Animation.timingCurve(0.22, 1, 0.36, 1, duration: 0.2)`).
- **Durations**: `120ms` micro press/hover, `180ms-220ms` state morph & tab/panel switch, `0ms` when reduced motion is enabled.
- **Tactile press**: Interactive buttons/chips use subtle scale detent (`0.97-0.98`) on press and crisp `2px` `--accent` focus-visible rings (`offset: 2px`).
- **Compositor discipline**: Animate only `transform`, `opacity`, and canvas pixel alpha; never animate `width`, `height`, `top`, `left`, or `box-shadow` in hot loops.

## 5. Platform Surface Contracts

1. **GitHub Pages Site (`play/site/`):** Single unified Atelier v4 stylesheet (`max-width: 1160px`), sticky translucent header with `System / Light / Dark` theme switcher (`localStorage` + `prefers-color-scheme`), asymmetric Hero Split with hardware-framed Android & Desktop captures, hairline-ruled Downloads hydrated from `updates/{latest,android}.json`, Store Distribution matrix, Product Tour, Sandbox (`sandbox.html`), Privacy (`privacy.html`), and FAQ.
2. **Desktop Shell (`desktop/`):** Fixed `196px` navigation rail with `Ctrl/Cmd+K` Quick Palette trigger and `System / Light / Dark` toggle in the footer, `1px solid var(--line)` hairline structure, `680px` single-column inspector views (`1020px` wide Meetings split workspace), editorial serif page headers, monospace `kbd` shortcut caps, speaker-filterable Meeting Notepad with one-click Catch-up digest, and offline Avro Bangla phonetic utility.
3. **Floating Voice Overlay (`desktop/overlay.html`):** Matte pill (`var(--surface)`, `1px solid var(--line)`, radius `999px` / `14px`), live recording dot (`var(--rec)`), mode tag (`Dictate` / `Whisper` / `Command`), `Locked` pill + clickable cancel/finish actions when locked, **7-row scrolling Atelier Rose Garnet dot-matrix waveform** (`<canvas id="scope">` in `dot-scope.ts`), tabular elapsed timer, optional 2-line rolling draft (`bdi dir="auto"`). Zero outer glow aura.
4. **Android IME & Suggestion-Strip Dot-Matrix Voice Bar (`keyboard/`):** 5 curated themes (`Humming Light`, `Humming Dark`, `Humming AMOLED`, `Humming Atelier Light`, `Humming Obsidian Dark`), all verified by `HummingThemeTest` and `ThemeContrastTest` (>= 4.5:1 WCAG AA). Dictation morphs **strictly inside the `Smartbar` suggestion strip** while keeping keyboard keys stationary and visible: hairline capsule well with live status/draft + 7-row Rose Garnet dot-matrix scope (`VoiceDotScope.kt`), cancel, and finish/spinner circle in the mic slot.
5. **iOS App & Keyboard Extension (`ios/`):** `Brand` tokens in `SharedStore.swift` matching Archival Alabaster / Obsidian Velour / Rose Garnet across `DictateView`, `SettingsView`, `KeyboardTab`, and `KeyboardView`, sharing the same **7-row scrolling Atelier dot-matrix waveform** (`DotScopeView.swift`) inside the `40pt` top suggestion strip (keys always visible) and `DictateView` bottom capsule dock.
