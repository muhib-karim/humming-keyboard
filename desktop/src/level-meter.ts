import { METER_FLOOR, METER_TIMEOUT_MS, meterHeight, waveShape } from "./overlay-model";

export type MeterMode = "idle" | "recording" | "processing";

/** Smooth 60fps center-weighted waveform driven by native RMS events; halts under reduced motion or idle. */
export function makeLevelMeter(element: HTMLElement, onInput?: (present: boolean) => void) {
  const bars = Array.from(element.querySelectorAll<HTMLElement>("i"));
  const preference = window.matchMedia("(prefers-reduced-motion: reduce)");
  let mode: MeterMode = "idle";
  let targetLevel = 0;
  let smoothLevel = 0;
  let phase = 0;
  let rafId: number | undefined;
  let lastFrame = 0;
  let latest = 0;
  let timeout: number | undefined;

  const drawFlat = () => bars.forEach((bar) => bar.style.setProperty("--level", METER_FLOOR.toFixed(3)));
  const drawFrame = (now: number) => {
    rafId = undefined;
    if (mode === "idle" || preference.matches) {
      drawFlat();
      return;
    }
    const dt = lastFrame > 0 ? Math.min(0.05, Math.max(0.001, (now - lastFrame) / 1000)) : 1 / 60;
    lastFrame = now;
    phase += dt * (mode === "processing" ? 3.2 : 6.4);
    const rate = targetLevel > smoothLevel ? 0.38 : 0.14;
    smoothLevel += (targetLevel - smoothLevel) * rate;
    if (mode === "recording") targetLevel *= 0.92;
    const heights = waveShape(smoothLevel, phase, bars.length, mode === "processing");
    bars.forEach((bar, i) => bar.style.setProperty("--level", heights[i].toFixed(3)));
    rafId = window.requestAnimationFrame(drawFrame);
  };
  const stopLoop = () => {
    if (rafId !== undefined) {
      window.cancelAnimationFrame(rafId);
      rafId = undefined;
    }
    lastFrame = 0;
  };
  const ensureLoop = () => {
    if (mode === "idle" || preference.matches) {
      stopLoop();
      drawFlat();
      return;
    }
    if (rafId === undefined) {
      lastFrame = 0;
      rafId = window.requestAnimationFrame(drawFrame);
    }
  };
  const expire = () => {
    const remaining = METER_TIMEOUT_MS - (performance.now() - latest);
    if (remaining > 0) timeout = window.setTimeout(expire, remaining);
    else {
      timeout = undefined;
      targetLevel = 0;
      onInput?.(false);
    }
  };
  const reset = () => {
    window.clearTimeout(timeout);
    timeout = undefined;
    targetLevel = 0;
    smoothLevel = 0;
    stopLoop();
    drawFlat();
    onInput?.(false);
  };
  const setMode = (next: MeterMode) => {
    mode = next;
    if (next === "idle") reset();
    else ensureLoop();
  };

  preference.addEventListener("change", ensureLoop);
  return {
    reset,
    setMode,
    sample(rms: number) {
      if (!Number.isFinite(rms) || rms < 0) return;
      latest = performance.now();
      if (timeout === undefined) {
        onInput?.(true);
        timeout = window.setTimeout(expire, METER_TIMEOUT_MS);
      }
      if (preference.matches) return;
      const mapped = (meterHeight(rms) - METER_FLOOR) / (1 - METER_FLOOR);
      targetLevel = Math.max(targetLevel * 0.65, mapped);
      if (mode === "idle") mode = "recording";
      ensureLoop();
    },
  };
}
