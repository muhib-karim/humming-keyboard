/// <reference lib="es2022.intl" />

export type Mode = "dictate" | "whisper" | "command";
export type CaptureState = "ready" | "recording" | "processing" | "error";
export type OverlayStatus = { state: string; message?: string };

export const HISTORY_LENGTH = 5;
export const WAVE_BAR_COUNT = 9;
export const DOT_SCOPE_ROWS = 7;
export const METER_FLOOR = 0.13;
export const METER_TIMEOUT_MS = 250;

/** Map actual RMS readings to a speech-friendly, bounded dBFS meter. */
export function meterHeight(rms: number): number {
  if (!Number.isFinite(rms) || rms <= 0) return METER_FLOOR;
  const gain = Math.max(0, Math.min(1, (20 * Math.log10(rms) + 58) / 46));
  return METER_FLOOR + (1 - METER_FLOOR) * gain;
}

export function isLockedStatus(status: OverlayStatus): boolean {
  return /\blocked\b/i.test(status.message || "");
}

/** Symmetric center-weighted Wispr Flow waveform bars bounded in [METER_FLOOR, 1]. */
export function waveShape(level: number, phase: number, barCount = WAVE_BAR_COUNT, busy = false): number[] {
  const n = Math.max(1, Math.floor(barCount));
  const mid = (n - 1) / 2;
  const amp = Number.isFinite(level) ? Math.max(0, Math.min(1, level)) : 0;
  const bars: number[] = [];
  for (let i = 0; i < n; i++) {
    const dist = mid === 0 ? 1 : 1 - Math.abs(i - mid) / (mid + 1);
    const wave = 0.42 + 0.58 * Math.abs(Math.sin(phase + i * 0.72));
    const h = busy
      ? METER_FLOOR + 0.34 * dist * (0.35 + 0.65 * Math.abs(Math.sin(phase * 0.8 + i * 0.6)))
      : METER_FLOOR + (0.09 + amp * 0.78) * wave * (0.4 + 0.6 * dist);
    bars.push(Math.max(METER_FLOOR, Math.min(1, h)));
  }
  return bars;
}

export const formatElapsed = (seconds: number): string =>
  `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;

export function describeCapture(status: OverlayStatus, activeMode: Mode) {
  const msg = (status.message || "").toLowerCase();
  const mode: Mode = /command|rewriting/.test(msg) ? "command" : msg.includes("whisper") ? "whisper" : status.state === "transcribing" ? activeMode : "dictate";
  let state: CaptureState = "ready", label = "Ready", hint = "";
  switch (status.state) {
    case "recording": state = "recording"; label = "Listening"; break;
    case "transcribing": state = "processing"; label = "Processing"; break;
    case "loading": state = "processing"; label = "Getting ready"; break;
    case "no_model": state = "error"; label = "Model needed"; hint = "Choose a speech model in Humming."; break;
    case "error": state = "error"; label = "Could not finish"; hint = "Open Humming for details."; break;
  }
  return { state, mode, label, hint };
}

// Keep the newest words; older webviews without Segmenter still preserve surrogate pairs.
const segmenter = typeof Intl.Segmenter === "function" ? new Intl.Segmenter(undefined, { granularity: "grapheme" }) : undefined;
export function draftTail(text: string): string {
  const clean = text.trim(), limit = 64;
  if (clean.length <= limit) return clean;
  const units = segmenter ? Array.from(segmenter.segment(clean), ({ segment }) => segment) : Array.from(clean);
  if (units.length <= limit) return clean;
  const clipped = units.length - (limit - 2), tail = units.slice(clipped);
  const split = !/\s/u.test(units[clipped - 1]) && !/\s/u.test(tail[0]) ? tail.slice(0, 12).findIndex((u) => /\s/u.test(u)) : -1;
  return `… ${tail.slice(split + 1).join("").trimStart()}`;
}
