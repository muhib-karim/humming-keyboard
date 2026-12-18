import { listen } from "@tauri-apps/api/event";
import { describeCapture, draftTail, formatElapsed } from "./overlay-model";
import { makeLevelMeter } from "./level-meter";
import { CaptureEventGate, recordingClock } from "./capture-events";
import { initTheme } from "./theme";
import type { CaptureState, Mode, OverlayStatus } from "./overlay-model";

initTheme();

const strip = document.querySelector<HTMLElement>(".bar")!;
const meter = makeLevelMeter(document.getElementById("meter")!, onInput);
const status = document.getElementById("status")!;
const modeLabel = document.getElementById("mode")!;
const timer = document.getElementById("timer")!;
const detail = document.getElementById("detail")!;
const detailText = document.getElementById("detail-text")!;

const capture = new CaptureEventGate();
let state: CaptureState = "ready";
let mode: Mode = "dictate";
const clock = recordingClock(
  () => performance.now(),
  (callback, delay) => window.setTimeout(callback, delay),
  (handle) => window.clearTimeout(handle),
  (seconds) => { timer.textContent = formatElapsed(seconds); },
);
let draft = "";
let receivingInput = false;
function setDetail(kind: "draft" | "hint", text: string) {
  detail.hidden = !text;
  detail.dataset.kind = kind;
  detailText.textContent = text;
}

function renderRecordingDetail() {
  if (draft) setDetail("draft", draft);
  else setDetail("hint", receivingInput ? "Speak when you’re ready." : "Waiting for microphone input…");
}

function onInput(present: boolean) {
  receivingInput = present;
  strip.dataset.input = present ? "live" : "waiting";
  if (state === "recording") renderRecordingDetail();
}

function onStatus(value: OverlayStatus & { capture_id: number }) {
  if (!capture.status(value.capture_id, value.state)) return;
  const next = describeCapture(value, mode);
  state = next.state;
  mode = next.mode;
  document.body.dataset.state = state;
  document.body.dataset.mode = mode;
  if (status.textContent !== next.label) status.textContent = next.label;
  const nextMode = mode === "command" ? "Command" : mode === "whisper" ? "Whisper" : "Dictate";
  if (modeLabel.textContent !== nextMode) modeLabel.textContent = nextMode;
  modeLabel.hidden = mode === "dictate" || (state !== "recording" && value.state !== "transcribing");

  if (state === "recording") {
    timer.hidden = false;
    draft = "";
    meter.reset();
    clock.start();
    return;
  }

  const seconds = clock.stop();
  draft = "";
  meter.reset();
  // A transcription can take time, but the timer describes capture, not work.
  const finishing = value.state === "transcribing" && seconds !== undefined;
  if (finishing) timer.textContent = formatElapsed(seconds);
  timer.hidden = !finishing;
  setDetail("hint", value.state === "transcribing" ? "Finishing your words…" : next.hint);
}

void Promise.all([
  listen<[number, number]>("capture-level", ({ payload: [id, rms] }) => {
    if (capture.allows(id)) meter.sample(rms);
  }),
  listen<[number, string]>("partial-transcript", ({ payload: [id, text] }) => {
    if (!capture.allows(id)) return;
    draft = draftTail(text);
    renderRecordingDetail();
  }),
  listen<OverlayStatus & { capture_id: number }>("capture-status", ({ payload }) => onStatus(payload)),
]).catch((error: unknown) => {
  clock.stop();
  state = "error";
  document.body.dataset.state = state;
  status.textContent = "Could not finish";
  timer.hidden = true;
  modeLabel.hidden = true;
  meter.reset();
  setDetail("hint", "Open Humming for details.");
  console.error("Humming overlay could not subscribe to dictation status", error);
});
