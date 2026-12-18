import { HISTORY_LENGTH, METER_FLOOR, METER_TIMEOUT_MS, meterHeight } from "./overlay-model";

/** Draw the last five native RMS events, never a generated waveform. */
export function makeLevelMeter(element: HTMLElement, onInput?: (present: boolean) => void) {
  const bars = Array.from(element.querySelectorAll<HTMLElement>("i"));
  const preference = window.matchMedia("(prefers-reduced-motion: reduce)");
  const history = Array<number>(HISTORY_LENGTH).fill(METER_FLOOR);
  let latest = 0;
  let timeout: number | undefined;
  const draw = () => {
    bars.forEach((bar, i) => bar.style.setProperty("--level", history[i].toFixed(3)));
  };
  const reset = () => {
    window.clearTimeout(timeout);
    timeout = undefined;
    history.fill(METER_FLOOR);
    draw();
    onInput?.(false);
  };
  const expire = () => {
    const remaining = METER_TIMEOUT_MS - (performance.now() - latest);
    if (remaining > 0) timeout = window.setTimeout(expire, remaining);
    else reset();
  };
  preference.addEventListener("change", reset);
  return {
    reset,
    sample(rms: number) {
      if (!Number.isFinite(rms) || rms < 0) return;
      latest = performance.now();
      if (timeout === undefined) {
        onInput?.(true);
        timeout = window.setTimeout(expire, METER_TIMEOUT_MS);
      }
      if (preference.matches) return;
      history.shift();
      history.push(meterHeight(rms));
      draw();
    },
  };
}
