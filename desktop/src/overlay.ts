import { listen } from "@tauri-apps/api/event";
import {
  describeCapture, draftTail, formatElapsed, HISTORY_LENGTH,
  meterHeight, METER_FLOOR, METER_TIMEOUT_MS,
} from "./overlay-model";
import type { CaptureState, Mode, OverlayStatus } from "./overlay-model";

const bars = Array.from(document.querySelectorAll<HTMLElement>("#meter i"));
const status = document.getElementById("status")!;
const modeLabel = document.getElementById("mode")!;
const timer = document.getElementById("timer")!;
const detail = document.getElementById("detail")!;
const detailLabel = document.getElementById("detail-label")!;
const detailText = document.getElementById("detail-text")!;
const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

let state: CaptureState = "ready";
let mode: Mode = "dictate";
let startedAt: number | undefined;
let tick: number | undefined;
let lastLevelAt = 0;
let meterDeadline: number | undefined;
const history = Array<number>(HISTORY_LENGTH).fill(METER_FLOOR);

function paintMeter() {
  bars.forEach((bar, i) => {
    bar.style.setProperty("--level", history[i].toFixed(3));
  });
}

function clearMeter() {
  window.clearTimeout(meterDeadline);
  meterDeadline = undefined;
  history.fill(METER_FLOOR);
  paintMeter();
}

function expireMeter() {
  const remaining = METER_TIMEOUT_MS - (performance.now() - lastLevelAt);
  if (state === "recording" && remaining > 0) {
    meterDeadline = window.setTimeout(expireMeter, remaining);
  } else {
    clearMeter();
  }
}

function updateTimer() {
  if (startedAt === undefined || state !== "recording") return;
  const elapsedMs = Math.max(0, performance.now() - startedAt);
  timer.textContent = formatElapsed(Math.floor(elapsedMs / 1000));
  tick = window.setTimeout(updateTimer, 1000 - elapsedMs % 1000);
}

function setDetail(label: string, text: string) {
  detail.hidden = !text;
  detail.dataset.kind = label === "Draft" ? "draft" : "hint";
  detailLabel.textContent = label;
  detailText.textContent = text;
}

function onStatus(value: OverlayStatus) {
  const previous = state;
  const next = describeCapture(value, mode);
  state = next.state;
  mode = next.mode;
  document.body.dataset.state = state;
  document.body.dataset.mode = mode;
  if (status.textContent !== next.label) status.textContent = next.label;
  const nextMode = mode === "command" ? "Command" : mode === "whisper" ? "Whisper" : "Dictate";
  if (modeLabel.textContent !== nextMode) modeLabel.textContent = nextMode;
  modeLabel.hidden = state !== "recording" && value.state !== "transcribing";

  if (state === "recording") {
    if (previous === "recording") return;
    startedAt = performance.now();
    timer.hidden = false;
    setDetail("", "");
    clearMeter();
    updateTimer();
    return;
  }

  window.clearTimeout(tick);
  clearMeter();
  // A transcription can take time, but the timer describes capture, not work.
  const finishing = value.state === "transcribing" && startedAt !== undefined;
  if (finishing && previous === "recording" && startedAt !== undefined) {
    timer.textContent = formatElapsed(Math.floor((performance.now() - startedAt) / 1000));
  }
  timer.hidden = !finishing;
  if (!finishing) startedAt = undefined;
  setDetail(next.hint ? "Next" : "", next.hint);
}

function onLevel(rms: number) {
  if (state !== "recording" || reduceMotion.matches || !Number.isFinite(rms)) return;
  history.shift();
  history.push(meterHeight(rms));
  paintMeter();
  lastLevelAt = performance.now();
  if (meterDeadline === undefined) meterDeadline = window.setTimeout(expireMeter, METER_TIMEOUT_MS);
}

// If motion preferences change during capture, discard old samples rather
// than revealing a stale meter when animations are enabled again.
reduceMotion.addEventListener("change", clearMeter);

void Promise.all([
  listen<number>("level", ({ payload }) => onLevel(payload)),
  listen<string>("partial-transcript", ({ payload }) => {
    if (state === "recording") setDetail("Draft", draftTail(payload));
  }),
  listen<OverlayStatus>("status", ({ payload }) => onStatus(payload)),
]).catch((error: unknown) => {
  onStatus({ state: "error" });
  console.error("Humming overlay could not subscribe to dictation status", error);
});
