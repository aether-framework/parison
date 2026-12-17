/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * Holds the preview's clock to what the person does: it really waits at a line, never picks an answer silently, and
 * keeps its place when the server answers again or not at all.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { Here } from "../../here/here.ts";
import type { Timeline } from "../../timeline/timeline.ts";
import { PreviewClock } from "./previewClock.ts";

/**
 * Reads the server's own example: a walk, a choice of "stay" (taken) and "go", a line read in 2 seconds, then a step
 * whose map the person may not see.
 *
 * @returns the timeline
 */
function example(): Timeline {
  return JSON.parse(readFileSync(new URL("../../../../../test/resources/replay/timeline.json", import.meta.url), "utf8")) as Timeline;
}

/**
 * Makes a clock with the example.
 *
 * @returns the clock and where the person is
 */
function opened(): { readonly clock: PreviewClock; readonly here: Here } {
  const here = new Here();
  const clock = new PreviewClock(here);
  clock.answered(example(), 1000);
  return { clock, here };
}

/**
 * Reads the step the clock waits at.
 *
 * @param clock - the clock
 * @returns the id of the step, or `null` while time passes or at the end
 */
function waitsAt(clock: PreviewClock): string | null {
  const waiting = clock.waiting();
  return waiting === null || waiting.kind === "end" ? null : waiting.step;
}

test("plays up to the choice and waits there, whatever the ticks", () => {
  const { clock, here } = opened();
  clock.play();
  for (let tick = 0; tick < 100; tick++) clock.tick(97);
  assert.deepEqual(clock.waiting(), { kind: "choice", step: "ask", taken: "stay" });
  assert.equal(here.state().playing, true, "waiting is not pausing: the button reads Go on");
  assert.deepEqual(here.state().playhead, { step: "ask", millis: 0 });
});

test("never picks an answer silently: going on by itself waits at a choice without one", () => {
  const { clock } = opened();
  clock.setByItself(true);
  clock.play();
  for (let tick = 0; tick < 100; tick++) clock.tick(100);
  assert.equal(waitsAt(clock), "ask");
  clock.answer("ask", "stay");
  clock.tick(16);
  clock.tick(16);
  assert.equal(clock.waiting(), null, "an answer picked beforehand is taken by itself");
});

test("at a line it waits for the person, or as long as people read when it goes on by itself", () => {
  const { clock, here } = opened();
  clock.play();
  for (let tick = 0; tick < 40; tick++) clock.tick(100);
  clock.goOn("stay");
  for (let tick = 0; tick < 10; tick++) clock.tick(100);
  assert.deepEqual(clock.waiting(), { kind: "line", step: "line" });
  for (let tick = 0; tick < 100; tick++) clock.tick(100);
  assert.equal(waitsAt(clock), "line", "it really waits");
  clock.setByItself(true);
  clock.tick(1999);
  assert.equal(waitsAt(clock), "line");
  clock.tick(2);
  assert.notEqual(here.state().playhead.step, "line");
});

test("another answer is asked of the server, and the clock goes on once it is worked out", () => {
  const { clock, here } = opened();
  clock.play();
  for (let tick = 0; tick < 40; tick++) clock.tick(100);
  clock.goOn("go");
  assert.deepEqual(clock.state().answers, { ask: "go" });
  assert.equal(waitsAt(clock), "ask", "it waits until the server worked out the other way");
  const other = example();
  const ask = other.steps.ask;
  assert.ok(ask !== undefined);
  const taken: Timeline = { ...other, of: "go", steps: { ...other.steps, ask: { ...ask, ways: ask.ways.map((way) => ({ ...way, taken: way.outcome === "go" })) } } };
  clock.answered(taken, 2000);
  assert.equal(clock.waiting(), null);
  assert.notEqual(here.state().playhead.step, "ask");
});

test("offline the last timeline stays with the time it was worked out, and playing goes on", () => {
  const { clock } = opened();
  clock.failed("offline", null);
  assert.equal(clock.state().timeline?.of, example().of);
  assert.equal(clock.state().asOf, 1000);
  assert.equal(clock.state().status, "offline");
  clock.play();
  clock.tick(500);
  assert.equal(clock.state().status, "offline");
});

test("a refusal is said in the server's words and keeps the last timeline", () => {
  const { clock } = opened();
  clock.failed("refused", "More than 2,000 steps");
  assert.deepEqual([clock.state().status, clock.state().refusal, clock.state().timeline === null], ["refused", "More than 2,000 steps", false]);
});

test("from the top, step by step, skip, and from a step that is not played", () => {
  const { clock, here } = opened();
  clock.skip();
  assert.equal(waitsAt(clock), "ask", "skipping goes to the next choice");
  clock.fromTop();
  assert.deepEqual(here.state().playhead, { step: null, millis: 0 });
  clock.stepForward();
  assert.deepEqual(here.state().playhead, { step: "look", millis: 0 });
  clock.stepBack();
  assert.deepEqual(here.state().playhead, { step: "free", millis: 0 });
  assert.equal(clock.fromHere("goes"), false, "a step on a way not taken is not played");
  assert.equal(clock.fromHere("stroll"), true);
  assert.equal(here.state().playing, true);
});

test("playing stops at the end, and Play starts from the top again", () => {
  const { clock, here } = opened();
  clock.answer("ask", "stay");
  clock.setByItself(true);
  clock.play();
  for (let tick = 0; tick < 200; tick++) clock.tick(100);
  assert.equal(here.state().playing, false);
  assert.equal(clock.waiting()?.kind, "end");
  clock.play();
  assert.deepEqual(here.state().playhead, { step: null, millis: 0 });
});

test("without a timeline nothing moves and nothing breaks", () => {
  const here = new Here();
  const clock = new PreviewClock(here);
  clock.play();
  clock.tick(100);
  clock.skip();
  clock.goOn();
  assert.equal(clock.waiting(), null);
  assert.equal(clock.picture(), null);
  assert.equal(here.state().playing, false);
});

test("a scene that opens with a line shows that line as soon as Play is pressed", () => {
  // The example scene as the server works it out: Mira speaks first, the leg before her line is empty.
  const timeline = JSON.parse(readFileSync(new URL("../../../../../test/resources/replay/opens-with-line.json", import.meta.url), "utf8")) as Timeline;
  const here = new Here();
  const clock = new PreviewClock(here);
  clock.answered(timeline, 1000);
  clock.play();
  assert.deepEqual(clock.waiting(), { kind: "line", step: "mira-asks" });
  assert.deepEqual(here.state().playhead, { step: "mira-asks", millis: 0 }, "the read-along and the list follow the playhead, so it names the line");
  clock.goOn();
  assert.deepEqual(here.state().playhead, { step: "tom-answers", millis: 0 });
  clock.fromTop();
  assert.deepEqual(here.state().playhead, { step: null, millis: 0 }, "paused at the top, nothing has begun yet");
});
