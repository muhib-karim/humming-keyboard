export type ScopeMode = "idle" | "recording" | "processing";

export const DOT_SCOPE_DEFAULT_ROWS = 7;
const SCOPE_TIMEOUT_MS = 250;
const SCOPE_PUSH_INTERVAL_S = 0.028;

const clamp01 = (v: number): number => (Number.isFinite(v) ? Math.max(0, Math.min(1, v)) : 0);

/** Map RMS energy into normalized [0, 1] amplitude matching Humming's dBFS meter curve. */
function rmsToLevel(rms: number): number {
  if (!Number.isFinite(rms) || rms <= 0) return 0;
  return clamp01((20 * Math.log10(rms) + 58) / 46);
}

/**
 * Pure per-dot luminance helper for the 7-row scrolling Atelier Rose Garnet scope.
 * `levels` is ordered oldest-to-newest so the latest energy enters at the right edge (`cols - 1`).
 */
export function dotScopeAlpha(
  col: number,
  cols: number,
  rowOffset: number,
  levels: readonly number[],
  tick: number,
  mode: ScopeMode,
  sweepPos: number,
  breath: number,
): number {
  if (mode === "idle" || !Number.isFinite(cols) || cols <= 0 || !Number.isFinite(col) || !Number.isFinite(rowOffset)) {
    return 0;
  }
  const safeCols = Math.max(1, Math.floor(cols));
  const safeCol = Math.floor(col);
  if (safeCol < 0 || safeCol >= safeCols) return 0;

  if (mode === "processing") {
    const pos = Number.isFinite(sweepPos) ? sweepPos : 0;
    const b = clamp01(breath);
    const band = Math.max(0, 1 - Math.abs(safeCol - pos) / Math.max(2.5, safeCols * 0.28));
    const center = Math.max(0, 1 - Math.abs(rowOffset) / 1.8);
    return clamp01((20 + (120 + 75 * b) * band * center) / 255);
  }

  const n = levels.length;
  const idx = n - safeCols + safeCol;
  const level = idx >= 0 && idx < n ? clamp01(levels[idx]) : 0;
  const safeTick = Number.isFinite(tick) ? tick : 0;
  const ripple = 0.72 + 0.28 * Math.sin((safeCol + safeTick) * 0.55);
  const span = level * 3.1 * ripple;
  const lit =
    rowOffset === 0
      ? 0.35 + 0.65 * clamp01(level * ripple)
      : clamp01((span - Math.abs(rowOffset) + 0.85) / 1.85);
  return clamp01((20 + 235 * lit) / 255);
}

/**
 * Shared 60fps devicePixelRatio-scaled HTML5 canvas 7-row dot-matrix waveform scope.
 * Reads computed `--voice` / `--accent` so theme and command mode updates apply automatically.
 */
export function makeDotScope(canvas: HTMLCanvasElement, onInput?: (present: boolean) => void) {
  const ctx = canvas.getContext("2d");
  const preference = window.matchMedia("(prefers-reduced-motion: reduce)");
  const darkMedia = window.matchMedia("(prefers-color-scheme: dark)");
  const rows = DOT_SCOPE_DEFAULT_ROWS;
  const midRow = (rows - 1) / 2;

  let mode: ScopeMode = "idle";
  let targetLevel = 0;
  let smoothLevel = 0;
  let tick = 0;
  let pushAccum = 0;
  let sweepPhase = 0;
  let breathPhase = 0;
  let levels: number[] = [];
  let cols = 0;
  let logicalW = 0;
  let logicalH = 0;
  let currentDpr = 0;
  let rafId: number | undefined;
  let lastFrame = 0;
  let latest = 0;
  let timeout: number | undefined;

  const syncGeometry = () => {
    const cssW = Math.max(36, Math.round(canvas.clientWidth || Number(canvas.getAttribute("width")) || 132));
    const cssH = Math.max(20, Math.round(canvas.clientHeight || Number(canvas.getAttribute("height")) || 28));
    const dpr = Math.min(3, Math.max(1, window.devicePixelRatio || 1));
    if (cssW !== logicalW || cssH !== logicalH || dpr !== currentDpr) {
      logicalW = cssW;
      logicalH = cssH;
      currentDpr = dpr;
      canvas.width = Math.round(cssW * dpr);
      canvas.height = Math.round(cssH * dpr);
      const nextCols = Math.max(9, Math.floor(cssW / 4));
      if (nextCols !== cols) {
        const nextLevels = new Array<number>(nextCols).fill(0);
        const copyCount = Math.min(levels.length, nextCols);
        for (let i = 0; i < copyCount; i++) {
          nextLevels[nextCols - copyCount + i] = levels[levels.length - copyCount + i];
        }
        levels = nextLevels;
        cols = nextCols;
      }
    }
    if (ctx) ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  };

  const resolveColor = () => {
    const style = window.getComputedStyle(canvas);
    const voice = style.getPropertyValue("--voice").trim();
    if (voice) return voice;
    const accent = style.getPropertyValue("--accent").trim();
    if (accent) return accent;
    return darkMedia.matches ? "#E56B8A" : "#B8385C";
  };

  const drawIdleGrid = () => {
    if (!ctx) return;
    syncGeometry();
    ctx.clearRect(0, 0, logicalW, logicalH);
    if (!canvas.hasAttribute("data-idle-grid") || preference.matches || cols <= 0) return;
    const cellW = logicalW / cols;
    const cellH = logicalH / rows;
    const radius = Math.max(0.95, Math.min(1.25, Math.min(cellW, cellH) * 0.28));
    ctx.fillStyle = resolveColor();
    for (let c = 0; c < cols; c++) {
      const cx = (c + 0.5) * cellW;
      for (let r = 0; r < rows; r++) {
        const dist = Math.abs(r - midRow);
        ctx.globalAlpha = dist === 0 ? 0.24 : dist === 1 ? 0.09 : 0.04;
        ctx.beginPath();
        ctx.arc(cx, (r + 0.5) * cellH, radius, 0, Math.PI * 2);
        ctx.fill();
      }
    }
    ctx.globalAlpha = 1;
  };

  const clearCanvas = () => {
    if (mode === "idle") {
      drawIdleGrid();
      return;
    }
    if (!ctx) return;
    syncGeometry();
    ctx.clearRect(0, 0, logicalW, logicalH);
  };

  const draw = () => {
    if (!ctx) return;
    syncGeometry();
    ctx.clearRect(0, 0, logicalW, logicalH);
    if (mode === "idle" || preference.matches || cols <= 0) return;

    const color = resolveColor();
    const cellW = logicalW / cols;
    const cellH = logicalH / rows;
    const radius = Math.max(0.95, Math.min(1.4, Math.min(cellW, cellH) * 0.34));
    const sweepPos = (0.5 - 0.5 * Math.cos(sweepPhase)) * (cols - 1);
    const breath = 0.5 + 0.5 * Math.sin(breathPhase);

    ctx.fillStyle = color;
    for (let c = 0; c < cols; c++) {
      const cx = (c + 0.5) * cellW;
      for (let r = 0; r < rows; r++) {
        const alpha = dotScopeAlpha(c, cols, r - midRow, levels, tick, mode, sweepPos, breath);
        if (alpha <= 0.005) continue;
        ctx.globalAlpha = alpha;
        ctx.beginPath();
        ctx.arc(cx, (r + 0.5) * cellH, radius * (0.75 + 0.35 * alpha), 0, Math.PI * 2);
        ctx.fill();
      }
    }
    ctx.globalAlpha = 1;
  };

  const stopLoop = () => {
    if (rafId !== undefined) {
      window.cancelAnimationFrame(rafId);
      rafId = undefined;
    }
    lastFrame = 0;
  };

  const drawFrame = (now: number) => {
    rafId = undefined;
    if (mode === "idle" || preference.matches) {
      clearCanvas();
      return;
    }
    const dt = lastFrame > 0 ? Math.min(0.05, Math.max(0.001, (now - lastFrame) / 1000)) : 1 / 60;
    lastFrame = now;

    if (mode === "recording") {
      const rate = targetLevel > smoothLevel ? 0.4 : 0.16;
      smoothLevel += (targetLevel - smoothLevel) * rate;
      targetLevel *= 0.91;
      tick += dt * 7.2;
      pushAccum += dt;
      while (pushAccum >= SCOPE_PUSH_INTERVAL_S) {
        pushAccum -= SCOPE_PUSH_INTERVAL_S;
        if (levels.length > 0) {
          levels.shift();
          levels.push(smoothLevel);
        }
      }
    } else {
      sweepPhase += dt * 2.1;
      breathPhase += dt * 3.0;
    }

    draw();
    rafId = window.requestAnimationFrame(drawFrame);
  };

  const ensureLoop = () => {
    if (mode === "idle" || preference.matches) {
      stopLoop();
      drawIdleGrid();
      return;
    }
    if (rafId === undefined) {
      lastFrame = 0;
      rafId = window.requestAnimationFrame(drawFrame);
    }
  };

  const expire = () => {
    const remaining = SCOPE_TIMEOUT_MS - (performance.now() - latest);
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
    pushAccum = 0;
    levels.fill(0);
    stopLoop();
    clearCanvas();
    onInput?.(false);
  };

  const setMode = (next: ScopeMode) => {
    mode = next;
    if (next === "idle") reset();
    else ensureLoop();
  };

  preference.addEventListener("change", ensureLoop);
  clearCanvas();

  return {
    reset,
    setMode,
    sample(rms: number) {
      if (!Number.isFinite(rms) || rms < 0) return;
      latest = performance.now();
      if (timeout === undefined) {
        onInput?.(true);
        timeout = window.setTimeout(expire, SCOPE_TIMEOUT_MS);
      }
      if (preference.matches) return;
      const mapped = rmsToLevel(rms);
      targetLevel = Math.max(targetLevel * 0.65, mapped);
      if (mode === "idle") mode = "recording";
      ensureLoop();
    },
  };
}
