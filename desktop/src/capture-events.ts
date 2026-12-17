/** Only explicit, owned recording updates may advance this gate. Never feed it general app status. */
export class CaptureEventGate {
  private newest = 0;
  private rank = -1;

  status(id: number, state: string): boolean {
    const rank = state === "recording" ? 0
      : state === "transcribing" ? 1
      : state === "ready" || state === "error" || state === "no_model" ? 2
      : -1;
    if (rank < 0 || !Number.isSafeInteger(id) || id <= 0 || id < this.newest) return false;
    if (id === this.newest && rank <= this.rank) return false;
    this.newest = id;
    this.rank = rank;
    return true;
  }

  allows(id: number): boolean {
    return id === this.newest && this.rank === 0;
  }
}

/** A replacement invalidates the old callback even if it was already queued when cancelled. */
export function recordingClock(
  now: () => number,
  schedule: (callback: () => void, delay: number) => number,
  cancel: (handle: number) => void,
  display: (seconds: number) => void,
) {
  let startedAt: number | undefined;
  let pending: number | undefined;
  let generation = 0;

  function elapsed(): number | undefined {
    return startedAt === undefined ? undefined : Math.max(0, now() - startedAt);
  }

  function stop(): number | undefined {
    const ms = elapsed();
    ++generation;
    if (pending !== undefined) cancel(pending);
    pending = undefined;
    startedAt = undefined;
    return ms === undefined ? undefined : Math.floor(ms / 1000);
  }

  function start() {
    stop();
    startedAt = now();
    const owner = generation;
    function tick() {
      if (generation !== owner) return;
      const ms = elapsed();
      if (ms === undefined) return;
      display(Math.floor(ms / 1000));
      if (generation === owner) pending = schedule(tick, 1000 - ms % 1000);
    }
    tick();
  }

  return { start, stop };
}
