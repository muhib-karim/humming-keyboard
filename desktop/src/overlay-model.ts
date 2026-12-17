/// <reference lib="es2022.intl" />

export type Mode = "dictate" | "whisper" | "command";
export type CaptureState = "ready" | "recording" | "processing" | "error";
export type OverlayStatus = { state: string; message?: string };

export const HISTORY_LENGTH = 5;
export const METER_FLOOR = 0.13;
export const METER_TIMEOUT_MS = 250;

/** Map actual RMS readings to a speech-friendly, bounded dBFS meter. */
export function meterHeight(rms: number): number {
  if (!Number.isFinite(rms) || rms <= 0) return METER_FLOOR;
  const db = 20 * Math.log10(rms);
  const gain = Math.max(0, Math.min(1, (db + 58) / 46));
  return METER_FLOOR + (1 - METER_FLOOR) * gain;
}

export function formatElapsed(seconds: number): string {
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

export function describeCapture(status: OverlayStatus, activeMode: Mode) {
  const message = (status.message || "").toLowerCase();
  const mode: Mode = /command|rewriting/.test(message) ? "command"
    : message.includes("whisper") ? "whisper"
    : status.state === "transcribing" ? activeMode : "dictate";
  let state: CaptureState = "ready";
  let label = "Ready";
  let hint = "";
  switch (status.state) {
    case "recording": state = "recording"; label = "Listening"; break;
    case "transcribing": state = "processing"; label = "Processing"; break;
    case "loading": state = "processing"; label = "Getting ready"; break;
    case "no_model": state = "error"; label = "Model needed"; hint = "Choose a speech model in Humming."; break;
    case "error": state = "error"; label = "Could not finish"; hint = "Open Humming for details."; break;
  }
  return { state, mode, label, hint };
}

// Keep the newest words. Older webviews without Segmenter still preserve
// surrogate pairs and use the same native bidirectional text layout.
const segmenter = typeof Intl.Segmenter === "function"
  ? new Intl.Segmenter(undefined, { granularity: "grapheme" })
  : undefined;
export function draftTail(text: string): string {
  const clean = text.trim();
  const limit = 64;
  if (clean.length <= limit) return clean;
  const units = segmenter ? Array.from(segmenter.segment(clean), ({ segment }) => segment) : Array.from(clean);
  if (units.length <= limit) return clean;
  const clipped = units.length - (limit - 2); // Reserve two units for the ellipsis and space.
  const tail = units.slice(clipped);
  // Prefer a nearby word boundary, but keep a grapheme-safe suffix in scripts without spaces.
  const split = !/\s/u.test(units[clipped - 1]) && !/\s/u.test(tail[0])
    ? tail.slice(0, 12).findIndex((unit) => /\s/u.test(unit))
    : -1;
  return `… ${tail.slice(split + 1).join("").trimStart()}`;
}
