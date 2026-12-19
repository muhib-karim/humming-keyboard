import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";

import { banglaTransliterateJs } from "../src/humming-core-bridge.ts";
import {
  catchupDigestFallback,
  filterSegmentsBySpeaker,
  isGenericMeetingTitle,
  suggestMeetingTitle,
} from "../src/meeting-helpers.ts";
import {
  METER_FLOOR,
  WAVE_BAR_COUNT,
  describeCapture,
  draftTail,
  formatElapsed,
  isLockedStatus,
  meterHeight,
  waveShape,
} from "../src/overlay-model.ts";
import {
  THEME_STORAGE_KEY,
  applyTheme,
  normalizeTheme,
  readStoredTheme,
  saveTheme,
} from "../src/theme.ts";

const desktopDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");

test("overlay-model formats timer, RMS meter, capture states, and rolling draft", () => {
  assert.equal(formatElapsed(0), "0:00");
  assert.equal(formatElapsed(65), "1:05");
  assert.equal(meterHeight(0), METER_FLOOR);
  assert.equal(meterHeight(Number.NaN), METER_FLOOR);
  assert.ok(meterHeight(0.05) > METER_FLOOR && meterHeight(0.05) <= 1);

  assert.deepEqual(describeCapture({ state: "recording", message: "Whisper active" }, "dictate"), {
    state: "recording",
    mode: "whisper",
    label: "Listening",
    hint: "",
  });
  assert.deepEqual(describeCapture({ state: "transcribing", message: "Rewriting selection" }, "dictate"), {
    state: "processing",
    mode: "command",
    label: "Processing",
    hint: "",
  });
  assert.equal(describeCapture({ state: "no_model" }, "dictate").state, "error");
  assert.ok(draftTail("word ".repeat(30)).startsWith("… "));

  assert.equal(isLockedStatus({ state: "recording", message: "Listening (locked · tap to stop)" }), true);
  assert.equal(isLockedStatus({ state: "recording", message: "Listening" }), false);

  const activeBars = waveShape(0.8, 1.2, WAVE_BAR_COUNT, false);
  assert.equal(activeBars.length, WAVE_BAR_COUNT);
  assert.ok(activeBars.every((h) => h >= METER_FLOOR && h <= 1));
  const peakCenter = Math.max(activeBars[3], activeBars[4], activeBars[5]);
  const peakEdge = Math.max(activeBars[0], activeBars[WAVE_BAR_COUNT - 1]);
  assert.ok(peakCenter > peakEdge, `expected center peak ${peakCenter} > edge peak ${peakEdge}`);

  const busyBars = waveShape(0, 0.7, WAVE_BAR_COUNT, true);
  assert.equal(busyBars.length, WAVE_BAR_COUNT);
  assert.ok(busyBars.every((h) => h >= METER_FLOOR && h <= 1));
  assert.ok(busyBars.some((h) => h > METER_FLOOR));
});

test("Avro Bangla bridge transliterates phonetic Latin deterministically offline", () => {
  assert.equal(banglaTransliterateJs(""), "");
  assert.equal(banglaTransliterateJs("ami bangla likhi"), "আমি বাংলা লিখি");
  assert.equal(banglaTransliterateJs("shOnar bangla 2026"), "শোনার বাংলা ২০২৬");
  assert.equal(banglaTransliterateJs("dhonnObad"), "ধন্নোবাদ");
});

test("theme helpers normalize, persist, and toggle data-theme and color-scheme meta", () => {
  assert.equal(normalizeTheme("light"), "light");
  assert.equal(normalizeTheme("dark"), "dark");
  assert.equal(normalizeTheme("auto"), "system");
  assert.equal(normalizeTheme(null), "system");

  const backing = new Map();
  const storage = {
    getItem: (k) => backing.get(k) ?? null,
    setItem: (k, v) => backing.set(k, v),
    removeItem: (k) => backing.delete(k),
  };

  assert.equal(readStoredTheme(storage), "system");
  saveTheme("dark", storage);
  assert.equal(backing.get(THEME_STORAGE_KEY), "dark");
  assert.equal(readStoredTheme(storage), "dark");
  saveTheme("system", storage);
  assert.equal(backing.has(THEME_STORAGE_KEY), false);

  const meta = { content: "light dark" };
  const buttons = [
    {
      dataset: { themeChoice: "system" },
      active: false,
      attrs: {},
      classList: { toggle: (_cls, v) => { buttons[0].active = v; } },
      setAttribute: (k, v) => { buttons[0].attrs[k] = v; },
    },
    {
      dataset: { themeChoice: "dark" },
      active: false,
      attrs: {},
      classList: { toggle: (_cls, v) => { buttons[1].active = v; } },
      setAttribute: (k, v) => { buttons[1].attrs[k] = v; },
    },
  ];
  const mockDoc = {
    documentElement: { dataset: {} },
    querySelector: (sel) => (sel === 'meta[name="color-scheme"]' ? meta : null),
    querySelectorAll: (sel) => (sel === "[data-theme-choice]" ? buttons : []),
  };

  applyTheme("dark", mockDoc);
  assert.equal(mockDoc.documentElement.dataset.theme, "dark");
  assert.equal(meta.content, "dark");
  assert.equal(buttons[0].active, false);
  assert.equal(buttons[1].active, true);
  assert.equal(buttons[1].attrs["aria-pressed"], "true");

  applyTheme("system", mockDoc);
  assert.equal("theme" in mockDoc.documentElement.dataset, false);
  assert.equal(meta.content, "light dark");
  assert.equal(buttons[0].active, true);
});

test("meeting helpers filter speakers, detect generic titles, suggest titles, and build catchup", () => {
  const segments = [
    { ts_ms: 1, elapsed_s: 15, speaker: "You", text: "Earlier intro before window." },
    { ts_ms: 2, elapsed_s: 500, speaker: "You", text: "We decided to ship Q4 Android release. Is telemetry ready?" },
    { ts_ms: 3, elapsed_s: 900, speaker: "Remote", text: "I will send the Android latency report by Friday." },
  ];
  assert.equal(filterSegmentsBySpeaker(segments, "all").length, 3);
  assert.equal(filterSegmentsBySpeaker(segments, "you").length, 2);
  assert.equal(filterSegmentsBySpeaker(segments, "remote").length, 1);

  assert.equal(isGenericMeetingTitle("Meeting #1"), true);
  assert.equal(isGenericMeetingTitle("  meeting #42 "), true);
  assert.equal(isGenericMeetingTitle("Q4 Product Sync"), false);

  const meeting = {
    id: 5,
    title: "Meeting #5",
    notes: "Q4 Android latency targets",
    segments,
  };
  const title = suggestMeetingTitle(meeting);
  assert.ok(title.includes("Android"), title);
  assert.ok(title.includes("Q4"), title);

  const catchup = catchupDigestFallback(meeting, 10);
  assert.ok(catchup.includes("Last 10m (2 of 3 segments)"));
  assert.ok(!catchup.includes("Earlier intro before window"));
  assert.ok(catchup.includes("**[You]**: 1 segments"));
  assert.ok(catchup.includes("**[Remote]**: 1 segments"));
  assert.ok(catchup.includes("Is telemetry ready?"));
  assert.ok(catchup.includes("We decided to ship Q4 Android release"));
  assert.ok(catchup.includes("I will send the Android latency report by Friday"));
});

test("desktop HTML and CSS preserve smoke contracts and DESIGN.md v3.0 Atelier tokens", () => {
  const indexHtml = fs.readFileSync(path.join(desktopDir, "index.html"), "utf8");
  const overlayHtml = fs.readFileSync(path.join(desktopDir, "overlay.html"), "utf8");
  const styleCss = fs.readFileSync(path.join(desktopDir, "src/style.css"), "utf8");
  const overlayCss = fs.readFileSync(path.join(desktopDir, "src/overlay.css"), "utf8");

  for (const id of [
    "version", "paths", "status-pill", "model-list", "try-btn",
    "tab-home", "try-workspace", "try-meter", "dictation-recovery",
    "theme-switcher", "mtg-speaker-filter", "mtg-catchup", "mtg-download-json",
    "mtg-autotitle", "bangla-in", "bangla-out", "bangla-copy",
  ]) {
    assert.ok(indexHtml.includes(`id="${id}"`), `Missing #${id} in index.html`);
  }
  assert.ok(indexHtml.includes('class="tab active"'), "Expected #tab-home.active");
  assert.ok(indexHtml.includes('class="model') || styleCss.includes(".model"), "Expected .model contract");
  assert.ok(indexHtml.includes('name="color-scheme"'), "Expected color-scheme meta in index.html");
  assert.ok(overlayHtml.includes('name="color-scheme"'), "Expected color-scheme meta in overlay.html");

  for (const html of [indexHtml, overlayHtml]) {
    assert.equal(/<script\b(?![^>]*\bsrc=)/i.test(html), false, "Inline scripts violate CSP");
    assert.equal(/fonts\.googleapis|fonts\.gstatic|cdn\./i.test(html), false, "External CDNs prohibited");
  }

  for (const token of ["#FAF8F5", "#0E0D0F", "#A02E4F", "#E56B8A", "--font-display", "--font-mono", "tabular-nums"]) {
    assert.ok(styleCss.includes(token), `Missing ${token} in style.css`);
  }
  for (const token of ["#FFFFFF", "#161518", "#B8385C", "#E56B8A", "#C42344", "#FF5270", "prefers-reduced-motion: reduce", "tabular-nums"]) {
    assert.ok(overlayCss.includes(token), `Missing ${token} in overlay.css`);
  }
  for (const banned of ["#6366F1", "#7B61FF", "#3D8BFF"]) {
    assert.equal(styleCss.toUpperCase().includes(banned), false, `Banned color ${banned} in style.css`);
    assert.equal(overlayCss.toUpperCase().includes(banned), false, `Banned color ${banned} in overlay.css`);
  }
});
