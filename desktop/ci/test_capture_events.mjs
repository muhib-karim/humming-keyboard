import assert from "node:assert/strict";
import { test } from "node:test";
import { CaptureEventGate, recordingClock } from "../src/capture-events.ts";

test("ordered capture accepts draft only while recording", () => {
  const gate = new CaptureEventGate();
  assert.equal(gate.allows(7), false);
  assert.equal(gate.status(7, "recording"), true);
  assert.equal(gate.allows(7), true);
  assert.equal(gate.status(7, "transcribing"), true);
  assert.equal(gate.allows(7), false);
  assert.equal(gate.status(7, "ready"), true);
  assert.equal(gate.status(7, "transcribing"), false);
  assert.equal(gate.status(7, "recording"), false);
  assert.equal(gate.allows(7), false);
});

test("terminal first permanently seals that id even without a visible start", () => {
  for (const terminal of ["ready", "error", "no_model"]) {
    const gate = new CaptureEventGate();
    assert.equal(gate.status(7, terminal), true);
    assert.equal(gate.status(7, "recording"), false);
    assert.equal(gate.status(7, "transcribing"), false);
    assert.equal(gate.allows(7), false);
    assert.equal(gate.status(8, "recording"), true);
    assert.equal(gate.allows(8), true);
  }
});

test("processing first seals drafts and stale, duplicate or generic status cannot advance it", () => {
  const gate = new CaptureEventGate();
  assert.equal(gate.status(0, "recording"), false);
  assert.equal(gate.status(5, "transcribing"), true);
  assert.equal(gate.status(5, "recording"), false);
  assert.equal(gate.allows(5), false);
  assert.equal(gate.status(6, "recording"), true);
  assert.equal(gate.status(5, "error"), false);
  assert.equal(gate.status(6, "loading"), false);
  assert.equal(gate.status(6, "recording"), false);
  assert.equal(gate.allows(6), true);
});

test("direct replacement cancels the old chain; delayed cancelled and ended ticks cannot reschedule", () => {
  let time = 0;
  let id = 0;
  const active = new Map();
  const captures = [];
  const clock = recordingClock(
    () => time,
    (callback, delay) => { active.set(++id, { callback, delay }); return id; },
    (handle) => active.delete(handle),
    (seconds) => captures.push(seconds),
  );

  clock.start();
  assert.equal(active.size, 1);
  const old = [...active.values()][0].callback;
  time = 500;
  clock.start();
  assert.equal(active.size, 1);
  assert.deepEqual(captures, [0, 0]);
  old(); // Simulate an already dispatched timeout that couldn't be removed from the queue.
  assert.equal(active.size, 1);
  assert.deepEqual(captures, [0, 0]);

  const [currentId, current] = [...active.entries()][0];
  time = 1820;
  active.delete(currentId);
  current.callback();
  assert.deepEqual(captures, [0, 0, 1]);
  assert.equal(active.size, 1);
  const scheduled = [...active.values()][0];
  assert.equal(scheduled.delay, 680);
  assert.equal(clock.stop(), 1);
  assert.equal(active.size, 0);
  scheduled.callback();
  assert.equal(active.size, 0);
  assert.deepEqual(captures, [0, 0, 1]);
});
