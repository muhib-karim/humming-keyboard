---
version: "2.1"
name: Humming Keyboard Design System
aesthetic: Precision offline engineering tool — quiet near-black Ink & paper surfaces, hairline 1px structure, sharp tabular telemetry, and architectural Rose Pink accents restrained to primary actions and live voice meters.
---

# Humming Keyboard — Design System (`DESIGN.md`)

Grounded in `docs/BRAND.md`, adapted with precision engineering layout discipline (Raycast × Linear × Teenage Engineering). Replaces SaaS gradient marketing ornamentation, generic "bento" badge tags, and radial blur blobs with hairline structure, real product proof, and measurable latency/WER telemetry across **Web (`play/site/`)**, **Desktop (`desktop/`)**, and **Floating Voice Overlay**.

## 1. Visual Theme & Color Roles

Strict token discipline across light and dark modes (zero hex literals inside components; all contrast ratios verified >= 4.5:1 AA for text, >= 3:1 for UI/bars).

| Token | Light | Dark | Role |
|---|---|---|---|
| `--bg` | `#F6F6F8` | `#0F0F13` | Primary app & page canvas (Ink `#0F0F13` on dark) |
| `--surface` / `--card` | `#FFFFFF` | `#16161B` | Elevated card, table row, and desktop inspector surface |
| `--surface-2` | `#EFEFF3` | `#1D1D24` | Recessed tab bar, code block, and table header surface |
| `--line` | `#E2E2E9` | `#25252E` | 1px structural hairline divider (no murky box shadows) |
| `--line-strong` | `#C9C9D4` | `#353542` | Active focusable control & keyboard cap border |
| `--fg` | `#16161A` | `#F2F2F6` | Primary headings and dictated transcript copy |
| `--muted` | `#5B5B66` | `#9A9AA6` | Labels, metadata, table subtitles (>= 4.5:1 contrast) |
| `--accent` | `#E5486B` | `#F0607F` | Live 5-bar waveform, active indicator, focus ring |
| `--accent-strong` | `#C93A5B` | `#C93A5B` | Primary filled CTA button (`#FFFFFF` text, 4.95:1 contrast) |
| `--accent-pressed` | `#B03050` | `#B03050` | Button active state & tinted-surface accent text |
| `--accent-ink` | `#B03050` | `#F0607F` | Inline text links and micro-kicker labels |
| `--ok` | `#136B3D` | `#6CE0A2` | Verified offline / SHA-256 / pass status only (never accent) |
| `--rec` | `#FF3B5C` | `#FF4D6A` | Live recording state dot & stop pulse only |

### Explicit Anti-Slop Prohibitions
- **Zero purple/indigo bleed** (`#6366F1`, `#7B61FF`, `#3D8BFF` banned).
- **Zero radial aurora blobs or `blur()` background glows** behind heroes or overlays.
- **Zero AI-hype pills or badge walls** (`"Granola Killer"`, shields.io download pills, emoji bullet lists).
- **Zero third-party font CDNs or inline HTML styles/scripts** (`scripts/check_site.py` enforces `default-src 'self'; style-src 'self'; script-src 'self'`).

## 2. Typography & Scale

Pure system UI sans + system monospace stack (zero external network fetches, zero layout shift):
- `--font-sans`: `system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif`
- `--font-mono`: `ui-monospace, "SFMono-Regular", "JetBrains Mono", Menlo, Consolas, monospace`

| Role | Size | Tracking | Weight | Use |
|---|---|---|---|---|
| Hero Display (`h1`) | `clamp(2.25rem, 4.2vw, 3.6rem)` | `-0.03em` | `700` | Tight 2-line architectural headline (`line-height: 1.04`) |
| Section Index | `0.75rem` mono | `+0.12em` | `600` | Numbered technical markers (`01`, `02`, `03`...) |
| Section Heading (`h2`) | `clamp(1.4rem, 2.4vw, 1.95rem)` | `-0.025em` | `600` | Left-aligned section statements |
| Body | `0.95rem`–`1rem` | `0` | `400` | Calm technical copy, max `62ch` measure |
| Telemetry / Tables | `0.8125rem` (`tabular-nums`) | `0` | `500` | WER%, RTF, ms latency, SHA-256 checksums, shortcuts |

## 3. Architecture & Signature Surfaces

1. **Web (`play/site/`):** Asymmetric editorial container (`max-width: 1160px`, generous breathing room) with crisp `1px solid var(--line)` structural grid — **Hero Split** (statement + primary downloads + non-overlapping Desktop & Android previews), **01 / PIPELINE** (9-tab interactive normalization & workflow switcher), **02 / ARCHITECTURE** (6-column hairline capability matrix), **03 / INTERFACES** (Android / Desktop / iOS captures), **04 / BENCHMARKS** (tabular WER% / RTF / ms metrics from `docs/bench/v2-colab-multicondition-wer.json`), **05 / COMPARISON**, **06 / INSTALL**, **07 / PRIVACY & CODE**, **08 / FUND SIGNING**, **09 / FAQ**.
2. **Desktop Shell (`desktop/`):** Fixed `196px` icon+label navigation rail (`border-right: 1px solid var(--line)`), clean single-column inspector workspace (`max-width: 680px`) with hairline-grouped settings rows, monospace shortcut caps (`kbd`), compact engine badge, and zero noisy nested card shadows.
3. **Floating Voice Overlay (`desktop/overlay.html`):** Matte Ink pill (`#111116`, `1px solid #2A2A34`, radius `999px`) with live recording dot (`#FF4D6A`), concise mode chip (`DICTATE` / `WHISPER` / `COMMAND`), and 5 crisp vertical level bars (`#F0607F`) — no outer pink box-shadow aura.
