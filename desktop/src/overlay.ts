import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { describeCapture, draftTail, formatElapsed, isLockedStatus } from "./overlay-model";
import { makeDotScope } from "./dot-scope";
import { CaptureEventGate, recordingClock } from "./capture-events";
import { initTheme } from "./theme";
import type { CaptureState, Mode, OverlayStatus } from "./overlay-model";

initTheme();

const strip = document.querySelector<HTMLElement>(".bar")!;
const status = document.getElementById("status")!;
const modeLabel = document.getElementById("mode")!;
const lockBadge = document.getElementById("lock-badge")!;
const lockControls = document.getElementById("lock-controls")!;
const cancelBtn = document.getElementById("btn-cancel") as HTMLButtonElement;
const finishBtn = document.getElementById("btn-finish") as HTMLButtonElement;
const timer = document.getElementById("timer")!;
const detail = document.getElementById("detail")!;
const detailText = document.getElementById("detail-text")!;
const capture = new CaptureEventGate();
let state: CaptureState = "ready", mode: Mode = "dictate", draft = "";

const scope = makeDotScope(document.getElementById("scope") as HTMLCanvasElement, (present) => {
  strip.dataset.input = present ? "live" : "waiting";
});

cancelBtn.addEventListener("click", () => { void invoke("cancel_capture").catch(() => {}); });
finishBtn.addEventListener("click", () => { void invoke("stop_capture").catch(() => {}); });
const clock = recordingClock(
  () => performance.now(),
  (cb, delay) => window.setTimeout(cb, delay),
  (h) => window.clearTimeout(h),
  (secs) => { timer.textContent = formatElapsed(secs); },
);

function setDetail(kind: "draft" | "hint", text: string) {
  detail.hidden = !text; detail.dataset.kind = kind; detailText.textContent = text;
}
function renderRecordingDetail() {
  if (draft) setDetail("draft", draft);
  else setDetail("hint", "");
}

function onStatus(value: OverlayStatus & { capture_id: number }) {
  if (!capture.status(value.capture_id, value.state)) return;
  const next = describeCapture(value, mode);
  state = next.state; mode = next.mode;
  document.body.dataset.state = state; document.body.dataset.mode = mode;
  if (status.textContent !== next.label) status.textContent = next.label;
  const nextMode = mode === "command" ? "Command" : mode === "whisper" ? "Whisper" : "Dictate";
  if (modeLabel.textContent !== nextMode) modeLabel.textContent = nextMode;
  modeLabel.hidden = mode === "dictate" || (state !== "recording" && value.state !== "transcribing");
  const locked = state === "recording" && isLockedStatus(value);
  lockBadge.hidden = !locked;
  lockControls.hidden = !locked;

  if (state === "recording") {
    timer.hidden = false; draft = "";
    scope.setMode("recording");
    renderRecordingDetail();
    clock.start();
    return;
  }
  const seconds = clock.stop();
  draft = "";
  const finishing = value.state === "transcribing";
  if (finishing && seconds !== undefined) timer.textContent = formatElapsed(seconds);
  timer.hidden = !(finishing && seconds !== undefined);
  scope.setMode(finishing ? "processing" : "idle");
  setDetail("hint", finishing ? "Finishing your words…" : next.hint);
}

void Promise.all([
  listen<[number, number]>("capture-level", ({ payload: [id, rms] }) => { if (capture.allows(id)) scope.sample(rms); }),
  listen<[number, string]>("partial-transcript", ({ payload: [id, text] }) => { if (capture.allows(id)) { draft = draftTail(text); renderRecordingDetail(); } }),
  listen<OverlayStatus & { capture_id: number }>("capture-status", ({ payload }) => onStatus(payload)),
]).catch((error: unknown) => {
  clock.stop(); state = "error"; document.body.dataset.state = state;
  status.textContent = "Could not finish"; timer.hidden = true; modeLabel.hidden = true; lockBadge.hidden = true; lockControls.hidden = true; scope.setMode("idle");
  setDetail("hint", "Open Humming for details.");
  console.error("Humming overlay could not subscribe to dictation status", error);
});
