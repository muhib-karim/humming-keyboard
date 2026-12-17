import { listen } from "@tauri-apps/api/event";
import { describeCapture, draftTail, formatElapsed } from "./overlay-model";
import { makeLevelMeter } from "./level-meter";
import type { CaptureState, Mode, OverlayStatus } from "./overlay-model";

const meter = makeLevelMeter(document.getElementById("meter")!);
const status = document.getElementById("status")!;
const modeLabel = document.getElementById("mode")!;
const timer = document.getElementById("timer")!;
const detail = document.getElementById("detail")!;
const detailLabel = document.getElementById("detail-label")!;
const detailText = document.getElementById("detail-text")!;

let state: CaptureState = "ready";
let mode: Mode = "dictate";
let startedAt: number | undefined;
let tick: number | undefined;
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
    meter.reset();
    updateTimer();
    return;
  }

  window.clearTimeout(tick);
  meter.reset();
  // A transcription can take time, but the timer describes capture, not work.
  const finishing = value.state === "transcribing" && startedAt !== undefined;
  if (finishing && previous === "recording" && startedAt !== undefined) {
    timer.textContent = formatElapsed(Math.floor((performance.now() - startedAt) / 1000));
  }
  timer.hidden = !finishing;
  if (!finishing) startedAt = undefined;
  setDetail(next.hint ? "Next" : "", next.hint);
}

void Promise.all([
  listen<number>("level", ({ payload }) => {
    if (state === "recording") meter.sample(payload);
  }),
  listen<string>("partial-transcript", ({ payload }) => {
    if (state === "recording") setDetail("Draft", draftTail(payload));
  }),
  listen<OverlayStatus>("status", ({ payload }) => onStatus(payload)),
]).catch((error: unknown) => {
  onStatus({ state: "error" });
  console.error("Humming overlay could not subscribe to dictation status", error);
});
