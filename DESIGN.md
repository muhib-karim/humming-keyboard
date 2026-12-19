---
version: "3.1"
name: Humming Keyboard — Atelier Ink & Alabaster Design System
aesthetic: Quiet editorial hardware craft (Anthropic archival warmth × Apple restraint × Teenage Engineering telemetry) — warm Alabaster paper & Obsidian Velour canvases, 1px architectural hairlines, native serif display headings paired with crisp system sans and tabular monospace telemetry, and restrained Rose Garnet accents.
---

# Humming Keyboard — Design System (`DESIGN.md` v3.1)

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
| `--accent` | `#B8385C` | `#E56B8A` | Live 5-bar voice meter, active state indicator, focus ring |
| `--accent-strong` | `#A02E4F` | `#C23E61` | Primary filled CTA button (`#FFFFFF` text: 7.00:1 light / 5.05:1 dark) |
| `--accent-pressed` | `#842340` | `#A83252` | Pressed button & active tinted control (`#FFFFFF` text: 9.15:1 / 6.48:1) |
| `--accent-ink` | `#9A2B4B` | `#EE7D99` | Inline links, micro-kicker labels, active tab accents (>= 6.39:1) |
| `--ok` | `#15693F` | `#56D496` | Verified offline / SHA-256 / pass status only (never accent) |
| `--rec` | `#C42344` | `#FF5270` | Live recording state dot & stop pulse only |

### Explicit Anti-Slop Prohibitions
- **Zero purple/indigo bleed** (`#6366F1`, `#7B61FF`, `#3D8BFF` banned).
- **Zero radial aurora blobs or `blur()` neon glows** behind heroes, cards, or overlays.
- **Zero AI-hype pills, badge walls, or emoji bullet lists** (`"Granola Killer"`, shields.io clutter, decorative emoji headers).
- **Zero third-party font CDNs or inline HTML styles/scripts** (`scripts/check_site.py` enforces `default-src 'self'; style-src 'self'; script-src 'self'`).
- **Zero unmeasured decorative animations**: voice level meters respond to measured audio amplitude and obey `prefers-reduced-motion: reduce`.

## 2. Typography & Scale

100% native OS font stacks (zero external font network requests, zero FOIT/CLS):
- `--font-display`: `"Iowan Old Style", "Palatino Linotype", "Book Antiqua", Palatino, Georgia, serif`
- `--font-sans`: `system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif`
- `--font-mono`: `ui-monospace, "SFMono-Regular", "JetBrains Mono", Menlo, Consolas, monospace`

| Role | Face | Size | Tracking | Weight | Use |
|---|---|---|---|---|---|
| Hero Display (`h1`) | `--font-display` | `clamp(2.6rem, 5.2vw, 4.75rem)` | `-0.035em` | `500` | Tight editorial headline (`line-height: 1.02`) |
| Section Index | `--font-mono` | `0.75rem` | `+0.10em` | `600` | Numbered technical markers (`01`, `02`, `03`…) |
| Section Heading (`h2`) | `--font-display` | `clamp(1.65rem, 2.8vw, 2.5rem)` | `-0.025em` | `500` | Editorial section titles |
| Desktop Page Title (`h1`) | `--font-display` | `24px` | `-0.025em` | `600` | Desktop workspace screen headings |
| Body | `--font-sans` | `0.95rem`–`1.05rem` | `0` | `400` | Calm technical copy, max `62ch` measure |
| Telemetry / Tables / `kbd` | `--font-mono` | `0.8125rem` (`tabular-nums`) | `0` | `500` | WER%, RTF, ms latency, SHA-256 checksums, shortcuts |

## 3. Motion Craft & Design References
- Primary UI easing: `cubic-bezier(0.16, 1, 0.3, 1)`; micro hover/press `140ms`, view transitions `220ms`, calm staggered reveals `40–60ms` (never linear walls of motion).
- Respect `@media (prefers-reduced-motion: reduce)` across Web, Desktop, Overlay, Android (`ValueAnimator.areAnimatorsEnabled()`), and iOS (`accessibilityReduceMotion`).
- **Design Studio Rule 6 live references adapted:**
  - `orbui.dev` — explicit semantic voice state machine (`idle`, `preparing`, `listening`, `processing`, `error`) driving distinct amplitude/breath/sweep cues.
  - `transitions.dev` — compositor-friendly eased suggestion-strip morph (`220ms` cubic-bezier) and strict reduced-motion halt with zero layout shift.

## 4. Platform Surface Contracts

1. **GitHub Pages Site (`play/site/`):** Editorial container (`max-width: 1160px`), sticky translucent header with `System / Light / Dark` theme switcher (`localStorage` + `prefers-color-scheme`), asymmetric Hero Split (editorial display headline + live interactive pipeline playground + try-it-live client preview), Platform Showcase Gallery (real unedited Android/Desktop/iOS captures), tabular Benchmarks from `docs/bench/`, honest Competitor Comparison, multi-platform Downloads hydrated independently from `/updates/{latest,android}.json`, Privacy & Security proof, FAQ.
2. **Desktop Shell (`desktop/`):** Fixed `196px` navigation rail with `System / Light / Dark` toggle in the footer, `1px solid var(--line)` hairline structure, `680px` single-column inspector views (`1020px` wide Meetings split workspace), editorial serif page headers, monospace `kbd` shortcut caps, speaker-filterable Meeting Notepad with one-click Catch-up digest, and offline Avro Bangla phonetic utility.
3. **Floating Voice Overlay (`desktop/overlay.html`):** Matte pill (`var(--surface)`, `1px solid var(--line)`, radius `999px` / `14px`), live recording dot (`var(--rec)`), mode tag (`Dictate` / `Whisper` / `Command`), `Locked` pill + clickable `✕`/`✓` actions when locked, **7-row scrolling Atelier Rose Garnet dot-matrix waveform** (`<canvas id="scope">` in `dot-scope.ts`), tabular elapsed timer, optional 2-line rolling draft (`bdi dir="auto"`). Zero outer glow aura.
4. **Android IME & Suggestion-Strip Dot-Matrix Voice Bar (`keyboard/`):** 5 curated themes (`Humming Light`, `Humming Dark`, `Humming AMOLED`, `Humming Atelier Light`, `Humming Obsidian Dark`), all verified by `HummingThemeTest` and `ThemeContrastTest` (>= 4.5:1 WCAG AA). Dictation morphs **strictly inside the `Smartbar` suggestion strip** while keeping keyboard keys stationary and visible: hairline capsule well with live status/draft + 7-row Rose Garnet dot-matrix scope (`VoiceDotScope.kt`), `✕` cancel, and `✓` finish/spinner circle in the mic slot.
5. **iOS App & Keyboard Extension (`ios/`):** `Brand` tokens in `SharedStore.swift` matching Archival Alabaster / Obsidian Velour / Rose Garnet across `DictateView`, `SettingsView`, `KeyboardTab`, and `KeyboardView`, sharing the same **7-row scrolling Atelier dot-matrix waveform** (`DotScopeView.swift`) inside the `40pt` top suggestion strip (keys always visible) and `DictateView` bottom capsule dock.
