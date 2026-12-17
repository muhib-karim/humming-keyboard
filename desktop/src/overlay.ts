import { listen } from "@tauri-apps/api/event";

const bars = document.getElementById("bars")!;
const modeChip = document.getElementById("mode-chip")!;
const timer = document.getElementById("timer")!;
const preview = document.getElementById("preview")!;
const N = 5;
const MID = (N - 1) / 2;
for (let i = 0; i < N; i++) bars.appendChild(document.createElement("i"));
const els = Array.from(bars.children) as HTMLElement[];
let level = 0;
let smooth = 0;
let startedAt = Date.now();

listen<number>("level", (e) => {
  level = Math.min(1, Math.sqrt(e.payload * 8));
});
listen<string>("partial-transcript", (e) => {
  const clean = (e.payload || "").trim();
  if (!clean) {
    preview.hidden = true;
    preview.textContent = "";
    document.body.classList.remove("has-preview");
    return;
  }
  preview.textContent = clean.length > 56 ? "…" + clean.slice(-55).trimStart() : clean;
  preview.hidden = false;
  document.body.classList.add("has-preview");
});
listen<{ state: string; message?: string }>("status", (e) => {
  const st = e.payload.state;
  const msg = e.payload.message || "";
  const lower = msg.toLowerCase();
  const isCmd = lower.includes("command") || lower.includes("rewriting");
  const isWhisper = lower.includes("whisper");
  document.body.classList.toggle("busy", st === "transcribing");
  document.body.classList.toggle("command", isCmd);
  if (st === "recording") {
    startedAt = Date.now();
    modeChip.textContent = isCmd ? "COMMAND" : isWhisper ? "WHISPER" : "DICTATE";
  } else if (st === "transcribing") {
    modeChip.textContent = isCmd ? "REWRITE" : "WORKING";
  } else {
    modeChip.textContent = "DICTATE";
    preview.hidden = true;
    preview.textContent = "";
    document.body.classList.remove("has-preview");
  }
});

let t = 0;
function frame() {
  t += 0.16;
  smooth += (level - smooth) * 0.28;
  const busy = document.body.classList.contains("busy");
  const sec = Math.max(0, Math.floor((Date.now() - startedAt) / 1000));
  timer.textContent = `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, "0")}`;
  els.forEach((el, i) => {
    const dist = 1 - Math.abs(i - MID) / (MID + 1.0);
    const wave = 0.38 + 0.62 * Math.abs(Math.sin(t + i * 0.85));
    const h = busy
      ? 0.30 + 0.42 * dist * Math.abs(Math.sin(t * 0.75 + i * 0.65))
      : Math.max(0.28, 0.28 + smooth * wave * (0.45 + 0.55 * dist));
    el.style.transform = `scaleY(${Math.min(1, h).toFixed(3)})`;
  });
  level *= 0.90;
  requestAnimationFrame(frame);
}
frame();
