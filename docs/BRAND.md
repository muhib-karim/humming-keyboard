# Humming Brand — Atelier Ink & Alabaster (`v3.0`)

One coherent look on every platform: warm Archival Alabaster paper (light), deep Obsidian Velour (dark), crisp white sound-wave bars, and Rose Garnet accents (`#A02E4F` / `#B8385C` light, `#E56B8A` dark).

## Colours

| Name | Hex | Use |
|---|---|---|
| Brand Rose Garnet | `#B8385C` | Primary fill accent, live voice bars, focus rings on light surfaces |
| Gradient top | `#C83E67` | App icon and hero emblem top / start |
| Gradient bottom | `#9E295E` | App icon and hero emblem bottom / end |
| Garnet strong (light CTA) | `#A02E4F` | Filled buttons & Enter key with `#FFFFFF` text (**7.00:1** WCAG AAA contrast) |
| Garnet pressed | `#842340` | Pressed buttons and active states with `#FFFFFF` text (**9.15:1**) |
| Garnet ink (light text) | `#9A2B4B` | Inline links and micro-kicker labels on `#FAF8F5` (**7.02:1**) |
| Rose light (dark accent) | `#E56B8A` | Accent, waveforms, and focus rings on dark surfaces (**6.28:1** on `#0E0D0F`) |
| Rose strong (dark CTA) | `#C23E61` | Filled buttons with `#FFFFFF` text on dark surfaces (**5.05:1**) |
| Rose ink (dark text) | `#EE7D99` | Inline links and active indicators on dark surfaces (**7.41:1**) |
| Alabaster paper | `#FAF8F5` | Primary light canvas (`#FFFFFF` cards, `#F2EFEA` recessed stone, `#E5E0D8` hairlines) |
| Obsidian Velour | `#0E0D0F` | Primary dark canvas (`#161518` cards, `#1F1D22` slate, `#2A2730` hairlines) |
| Success | `#15693F` / `#56D496` | Verified offline / SHA-256 / pass status only; never as an accent |
| Recording | `#C42344` / `#FF5270` | The live-recording dot only |

## Design tokens

One token set, three layers, five implementations (`DESIGN.md` is the canonical layout/motion contract; `docs/BRAND.md` records cross-platform token bindings). Every text/surface pair meets WCAG AA (>= 4.5:1), verified automatically on Android via `ThemeContrastTest`.

### Semantic tokens

| Role | Android IME (Snygg) | Android voice panel (Compose) | Desktop (CSS) | iOS (SwiftUI) | Website (CSS) |
|---|---|---|---|---|---|
| Accent fill | `--primary` / `--primary-variant` | `accentStart` → `accentEnd` | `--accent` | `Brand.accent` | `--accent` |
| Filled control (white text) | `--primary-strong` (Enter key) | `VoiceStripColors.ink` / `accentStrong` | `--accent-strong` | `Brand.accentStrong` | `--accent-strong` |
| Accent text | `--primary-text` | `accentText` | `--accent-ink` | `Brand.accentText` | `--accent-ink` |
| Background | `--background` | `background` | `--bg` | `Brand.paper` | `--bg` |
| Surface / card | `--surface` | `surface` | `--card` / `--surface` | `Brand.surface` | `--surface` |
| Text | `--on-surface` | `onBackground` | `--fg` | `.primary` / `Brand.ink` | `--fg` |
| Secondary text | `--on-surface-variant` | `secondary` | `--muted` | `.secondary` / `Brand.muted` | `--muted` |
| Success | — | `ok` | `--ok` | `Brand.ok` | `--ok` |
| Recording dot | — | `rec` | `--rec` | `Brand.rec` | `--rec` |

Sources of truth: `DESIGN.md`, `keyboard/app/src/main/assets/ime/theme/org.florisboard.themes/stylesheets/humming_*.json` (guarded by `HummingThemeTest` and `ThemeContrastTest`), `HummingPalette` in `keyboard/app/src/main/kotlin/dev/patrickgold/florisboard/ime/voice/HummingVoice.kt` & `VoicePanel.kt`, `:root` in `desktop/src/style.css`, `Brand` in `ios/Shared/SharedStore.swift`, `:root` in `play/site/assets/site.css`.

### Type scale

System faces everywhere (`Iowan Old Style` / `Palatino` / `Georgia` for editorial display headings; `system-ui` / Roboto / SF Pro / Segoe UI for UI controls; system monospace with `tabular-nums` for telemetry): zero external font hosts.

### Motion, touch & accessibility
- Easing: `cubic-bezier(0.16, 1, 0.3, 1)`, `140ms` fast / `220ms` base, `prefers-reduced-motion: reduce` disables spatial motion across every platform.
- Touch targets: >= 48 dp Android, >= 44 pt iOS, >= 44 px Web controls.
- Focus ring: `2px solid var(--accent)`, `2px` offset (`:focus-visible`).

## Icon

White rounded bars (5 bars, heights short-medium-tall-medium-short) on the Rose Garnet icon background (`#C83E67` -> `#9E295E`).

| Platform | Files |
|---|---|
| Android | `keyboard/app/src/main/res/drawable/ic_humming_background.xml`, `ic_humming_foreground.xml`, `ic_app_icon_{stable,beta,debug}_{foreground,monochrome}.xml`, `mipmap-*/ic_app_icon_*.png`, `keyboard/app/src/main/ic_app_icon_*-playstore.png` |
| Desktop | `desktop/src-tauri/icons/` (`icon.png`, `.icns`, `.ico`, tray icons) |
| iOS | `ios/App/Assets.xcassets/AppIcon.appiconset/` |
| Play / web | `play/graphics/icon-512.png`, `play/graphics/feature-graphic-1024x500.png`, `landing/icon.png` |

## Do & Don't

- **Do** use Rose Garnet (`#A02E4F` / `#B8385C` light, `#E56B8A` dark) strictly for primary actions, active waveforms, and links; keep surfaces calm Archival Alabaster (`#FAF8F5`) and Obsidian Velour (`#0E0D0F`).
- **Do** credit the Android base as: "Android keyboard built on FlorisBoard (Apache 2.0)".
- **Don't** reintroduce FlorisBoard green (`#4CAF50`), orange (`#FF9800`), legacy purple/indigo gradients (`#7B61FF` / `#6366F1` / `#3D8BFF`), radial aurora blobs, or third-party font CDNs.
