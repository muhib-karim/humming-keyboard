export type SoundCue = "start" | "stop" | "done" | "cancel" | "error";

interface ToneStep {
  freq: number;
  offset: number;
  duration: number;
  gain: number;
  type: OscillatorType;
}

const CUE_PATTERNS: Record<SoundCue, readonly ToneStep[]> = {
  start: [
    { freq: 440, offset: 0, duration: 0.09, gain: 0.055, type: "sine" },
    { freq: 554.37, offset: 0.055, duration: 0.11, gain: 0.05, type: "sine" },
  ],
  stop: [
    { freq: 523.25, offset: 0, duration: 0.08, gain: 0.05, type: "sine" },
    { freq: 392, offset: 0.055, duration: 0.11, gain: 0.045, type: "sine" },
  ],
  done: [
    { freq: 587.33, offset: 0, duration: 0.1, gain: 0.045, type: "triangle" },
    { freq: 880, offset: 0.05, duration: 0.16, gain: 0.038, type: "sine" },
  ],
  cancel: [
    { freq: 329.63, offset: 0, duration: 0.08, gain: 0.045, type: "triangle" },
    { freq: 246.94, offset: 0.055, duration: 0.12, gain: 0.04, type: "triangle" },
  ],
  error: [
    { freq: 220, offset: 0, duration: 0.1, gain: 0.05, type: "triangle" },
    { freq: 196, offset: 0.12, duration: 0.14, gain: 0.045, type: "triangle" },
  ],
};

let cachedCtx: AudioContext | null = null;

function audioContext(): AudioContext | null {
  if (typeof window === "undefined") return null;
  const Ctor = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!Ctor) return null;
  try {
    if (!cachedCtx || cachedCtx.state === "closed") cachedCtx = new Ctor();
    return cachedCtx;
  } catch {
    return null;
  }
}

/** Synthesize a quiet harmonic WebAudio cue. Safely no-ops when disabled or blocked. */
export function playSoundCue(cue: SoundCue, enabled = true): void {
  if (!enabled) return;
  const ctx = audioContext();
  if (!ctx) return;
  try {
    if (ctx.state === "suspended") void ctx.resume().catch(() => {});
    const base = ctx.currentTime + 0.005;
    for (const step of CUE_PATTERNS[cue]) {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = step.type;
      osc.frequency.setValueAtTime(step.freq, base + step.offset);

      gain.gain.setValueAtTime(0.0001, base + step.offset);
      gain.gain.exponentialRampToValueAtTime(step.gain, base + step.offset + 0.01);
      gain.gain.exponentialRampToValueAtTime(0.0001, base + step.offset + step.duration);

      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(base + step.offset);
      osc.stop(base + step.offset + step.duration + 0.02);
    }
  } catch {
    /* Ignore WebAudio failures in restricted or headless webviews. */
  }
}
