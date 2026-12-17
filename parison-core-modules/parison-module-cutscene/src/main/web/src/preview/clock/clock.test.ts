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
 * Holds the clock of the preview to one picture per moment: played, scrubbed or jumped to, the same.
 *
 * @remarks
 * The seeded timelines have stretches of steps that run side by side, waits at lines and choices, a stretch whose end
 * nobody knows, and steps that are not played. Each test prints its seed when it fails.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { applied } from "../../timeline/timeline.ts";
import type { MomentChange, SceneMoment, SceneTime, TimedStep, Timeline, Unknown } from "../../timeline/timeline.ts";
import { advance, goOn, pictureAt, playheadOf, positionOf, stopAt, trackOf } from "./clock.ts";
import { nextMark, positionAt, previousMark, skipTarget, timeOf } from "./moves.ts";
import type { Position, Track } from "./clock.ts";

/**
 * Makes a stream of numbers from a seed.
 *
 * @param seed - the seed
 * @returns a function giving a number from 0 to below 1
 */
function randomOf(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/** The moment before every generated scene. */
const START: SceneMoment = { people: {}, facts: {}, camera: { zoom: 1 }, sounds: {}, variant: {}, unsure: [] };

/**
 * Makes a known time.
 *
 * @param stretch - the stretch
 * @param millis - the milliseconds in it
 * @returns the time
 */
function at(stretch: number, millis: number): SceneTime {
  return { known: true, stretch, millis };
}

/**
 * Makes a timeline as the server could answer it: stretches of steps, each but the last ending in a wait, sometimes a
 * stretch whose end nobody knows, and steps on a way not taken.
 *
 * @param random - the numbers
 * @returns the timeline, and which steps are choices
 */
function randomTimeline(random: () => number): { readonly timeline: Timeline; readonly choices: ReadonlySet<string> } {
  const steps: Record<string, TimedStep> = {};
  const order: string[] = [];
  const choices = new Set<string>();
  const stretches: Timeline["stretches"][number][] = [];
  const count = 1 + Math.floor(random() * 4);
  let opened: Unknown | undefined;
  let since: string | undefined;
  const add = (id: string, step: Omit<TimedStep, "waitsFor" | "ways" | "before" | "assumes" | "rests">): void => {
    const before: MomentChange = { ...(since === undefined ? {} : { since }), facts: { [`variable:${id}`]: { integer: order.length } } };
    steps[id] = { waitsFor: [], ways: [], before, assumes: [], rests: [], ...step };
    order.push(id);
    since = id;
  };
  for (let stretch = 0; stretch < count; stretch++) {
    let end = 0;
    let lost: Unknown | undefined;
    for (let index = 0; index < 1 + Math.floor(random() * 5); index++) {
      const id = `s${String(stretch)}-${String(index)}`;
      // What a wait opens starts at once: the step after it.
      const first = stretch > 0 && index === 0;
      const from = first || random() < 0.5 ? end : Math.floor(random() * (end + 1));
      if (lost !== undefined && !first) {
        add(id, { from: { ...lost, stretch }, to: { ...lost, stretch }, length: { known: true, millis: 100 }, reached: true });
        continue;
      }
      if (random() < 0.1) {
        lost = { known: false, why: random() < 0.5 ? "no-map" : "a-reason-of-a-newer-server", step: id };
        add(id, { from: at(stretch, from), to: { ...lost, stretch }, length: lost, reached: true });
        continue;
      }
      const length = Math.floor(random() * 3000);
      add(id, { from: at(stretch, from), to: at(stretch, from + length), length: { known: true, millis: length }, reached: first || random() > 0.1 });
      if (steps[id]?.reached === true) end = Math.max(end, from + length);
    }
    const last = stretch === count - 1;
    if (last) {
      stretches.push({ ...(opened === undefined ? {} : { opened }), length: lost ?? { known: true, millis: end }, taken: true });
      break;
    }
    const wait = `w${String(stretch)}`;
    if (random() < 0.5) choices.add(wait);
    const waits: Unknown = { known: false, why: "player", step: wait };
    add(wait, { from: lost === undefined ? at(stretch, end) : { ...lost, stretch }, to: { ...waits, stretch }, length: waits, reached: true, ...(choices.has(wait) ? {} : { reading: Math.floor(random() * 4000) }) });
    stretches.push({ ...(opened === undefined ? {} : { opened }), length: waits, taken: true });
    opened = waits;
  }
  stretches.push({ opened: { known: false, why: "player", step: order[0] ?? "" }, length: { known: true, millis: 500 }, taken: false });
  add("untaken", { from: at(stretches.length - 1, 0), to: at(stretches.length - 1, 500), length: { known: true, millis: 500 }, reached: false });
  const timeline: Timeline = { of: "seeded", steps, order, stretches, end: { known: false, why: "player", step: order[0] ?? "" }, rests: [], start: START, after: { ...(since === undefined ? {} : { since }), facts: { after: { integer: 1 } } } };
  return { timeline, choices };
}

/**
 * Plays a scene through with ticks of any length, going on at every wait, as the person watching it would.
 *
 * @param track - the scene's track
 * @param random - the numbers
 * @returns every position the clock stood at, in order
 */
function played(track: Track, random: () => number): readonly Position[] {
  const seen: Position[] = [];
  let now: Position | null = { leg: 0, millis: 0 };
  for (let ticks = 0; now !== null && ticks < 10_000; ticks++) {
    seen.push(now);
    now = stopAt(track, now) === null ? advance(track, now, 1 + Math.floor(random() * 400)) : goOn(track, now);
  }
  return seen;
}

/**
 * Reads the server's own example.
 *
 * @returns the timeline the server's test pins
 */
function example(): Timeline {
  return JSON.parse(readFileSync(new URL("../../../../../test/resources/replay/timeline.json", import.meta.url), "utf8")) as Timeline;
}

describe("the picture at a moment is the same played, scrubbed or jumped to", () => {
  const seeds = seedRange(1, 400, 40);

  test(`play with any ticks, then jump and scrub to each moment ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const { timeline } = randomTimeline(random);
      const track = trackOf(timeline);
      const positions = played(track, random);
      const pictures = positions.map((position) => pictureAt(timeline, position));
      const elsewhere = positions.toSorted(() => random() - 0.5);
      positions.forEach((position, index) => {
        const said = `seed ${String(seed)}, leg ${String(position.leg)} at ${String(position.millis)} ms`;
        pictureAt(timeline, elsewhere[index] ?? position);
        const jumped = positionAt(track, timeOf(track, position));
        if (jumped.leg === position.leg) assert.deepEqual(pictureAt(timeline, jumped), pictures[index], `${said}: jumped`);
        const head = playheadOf(timeline, position);
        assert.deepEqual(positionOf(timeline, head), position, `${said}: the playhead ${JSON.stringify(head)} leads back`);
        assert.deepEqual(pictureAt(timeline, { ...position }), pictures[index], `${said}: scrubbed`);
      });
    }
  });

  test(`ticks add up: two ticks go as far as one of their sum within a part ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const track = trackOf(randomTimeline(random).timeline);
      for (const [index, leg] of track.legs.entries()) {
        const first = Math.floor(random() * 2000);
        const second = Math.floor(random() * 2000);
        const once = advance(track, { leg: index, millis: 0 }, first + second);
        assert.deepEqual(advance(track, advance(track, { leg: index, millis: 0 }, first), second), once, `seed ${String(seed)}, leg ${String(index)}`);
        assert.ok(once.millis <= leg.length, `seed ${String(seed)}: no tick runs past the end of a part`);
      }
    }
  });

  test(`watching passes every wait once and ends at the end ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const { timeline } = randomTimeline(random);
      const track = trackOf(timeline);
      const positions = played(track, random);
      const waits = positions.map((position) => stopAt(track, position)).filter((stop) => stop?.kind === "wait");
      assert.equal(waits.length, track.legs.length - 1, `seed ${String(seed)}`);
      const last = positions.at(-1);
      assert.ok(last !== undefined && stopAt(track, last)?.kind === "end", `seed ${String(seed)}`);
      assert.equal(pictureAt(timeline, last).over, track.legs.at(-1)?.unknown === undefined, `seed ${String(seed)}: over only where the end is known`);
      assert.ok(Object.values(timeline.steps).every((step) => step.reached || !pictureAt(timeline, last).running.some((running) => timeline.steps[running.step] === step)));
    }
  });

  test(`skipping like a player stops only at choices and at the end ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const { timeline, choices } = randomTimeline(random);
      const track = trackOf(timeline);
      let now: Position = { leg: 0, millis: 0 };
      const stops: string[] = [];
      for (let guard = 0; guard < 20; guard++) {
        now = skipTarget(track, now, (step) => choices.has(step));
        const stop = stopAt(track, now);
        assert.ok(stop !== null, `seed ${String(seed)}`);
        stops.push(stop.kind === "wait" ? stop.step : "end");
        const next = stop.kind === "end" ? null : goOn(track, now);
        if (next === null) break;
        now = next;
      }
      const expected = track.legs.flatMap((leg) => (leg.stop.kind === "wait" && choices.has(leg.stop.step) ? [leg.stop.step] : leg.stop.kind === "end" ? ["end"] : []));
      assert.deepEqual(stops, expected, `seed ${String(seed)}`);
    }
  });

  test(`stepping forward and back visits the same marks in both directions ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const track = trackOf(randomTimeline(randomOf(seed)).timeline);
      const forward: Position[] = [];
      for (let now: Position | null = { leg: 0, millis: 0 }; now !== null; now = nextMark(track, now)) forward.push(now);
      const backward: Position[] = [];
      for (let now: Position | null = forward.at(-1) ?? null; now !== null; now = previousMark(track, now)) backward.push(now);
      assert.deepEqual(backward.toReversed(), forward, `seed ${String(seed)}`);
      assert.deepEqual(forward, track.marks, `seed ${String(seed)}`);
    }
  });
});

describe("the server's own example", () => {
  const timeline = example();
  const track = trackOf(timeline);

  test("plays up to the choice, then up to the line, then up to where nothing more is known", () => {
    assert.deepEqual(
      track.legs.map((leg) => [leg.stretch, leg.length, leg.stop.kind === "wait" ? leg.stop.step : "end", leg.unknown?.step ?? null]),
      [
        [0, 2900, "ask", null],
        [1, 250, "line", null],
        [2, 0, "end", "hidden"],
      ],
    );
    assert.equal(track.length, 3150);
  });

  test("shows the walk under way, and the world before it as the server stands for it", () => {
    const moments = JSON.parse(readFileSync(new URL("../../../../../test/resources/replay/moments.json", import.meta.url), "utf8")) as { readonly before: Readonly<Record<string, SceneMoment>> };
    const picture = pictureAt(timeline, { leg: 0, millis: 950 });
    assert.deepEqual(picture.moment, moments.before.stroll);
    assert.deepEqual(
      picture.running.find((running) => running.step === "stroll"),
      { step: "stroll", ms: 50, length: 2000 },
    );
    assert.equal(picture.running.some((running) => running.step === "free"), false, "a walk that ended before the step it led to is in the moment");
  });

  test("waits at the line with the line on the stage, and says where knowing ends", () => {
    const waiting = { leg: 1, millis: 250 };
    assert.deepEqual(stopAt(track, waiting), { kind: "wait", step: "line" });
    assert.ok(pictureAt(timeline, waiting).running.some((running) => running.step === "line" && running.length === null));
    assert.deepEqual(goOn(track, waiting), { leg: 2, millis: 0 });
    const last = pictureAt(timeline, { leg: 2, millis: 0 });
    assert.equal(last.unknown?.step, "hidden");
    assert.equal(last.over, false, "a scene whose end nobody knows is never shown as over");
  });

  test("a step on a way not taken or with no known start has no place on the clock", () => {
    assert.equal(positionOf(timeline, { step: "goes", millis: 0 }), null);
    assert.equal(positionOf(timeline, { step: "never", millis: 0 }), null);
    assert.deepEqual(positionOf(timeline, { step: "dance", millis: 0 }), { leg: 2, millis: 0 });
    assert.deepEqual(positionOf(timeline, { step: "ask", millis: 5000 }), { leg: 0, millis: 2900 });
    assert.deepEqual(positionOf(timeline, { step: null, millis: 0 }), { leg: 0, millis: 0 });
  });

  test("scrubbing to the moment of a wait shows the wait, not what comes after it", () => {
    assert.deepEqual(positionAt(track, 2900), { leg: 0, millis: 2900 });
    assert.deepEqual(positionAt(track, 2901), { leg: 1, millis: 1 });
    assert.deepEqual(positionAt(track, 99_999), { leg: 2, millis: 0 });
    assert.deepEqual(positionAt(track, -5), { leg: 0, millis: 0 });
  });
});

describe("what goes wrong", () => {
  test("a scene without steps is over at once and its picture is the world before it", () => {
    const empty: Timeline = { of: "", steps: {}, order: [], stretches: [{ length: { known: true, millis: 0 }, taken: true }], end: at(0, 0), rests: [], start: START, after: {} };
    const track = trackOf(empty);
    assert.deepEqual(stopAt(track, { leg: 0, millis: 0 }), { kind: "end" });
    assert.deepEqual(pictureAt(empty, { leg: 0, millis: 0 }), { moment: START, running: [], over: true });
  });

  test("an answer that names no stretch at all still gives one part to stand on", () => {
    const none: Timeline = { of: "", steps: {}, order: [], stretches: [], end: at(0, 0), rests: [], start: START, after: {} };
    assert.equal(trackOf(none).legs.length, 1);
    assert.deepEqual(positionOf(none, { step: "gone", millis: 0 }), null);
  });

  test("a position outside the track is held to it", () => {
    const track = trackOf(example());
    assert.deepEqual(advance(track, { leg: 9, millis: -3 }, 10), { leg: 2, millis: 0 });
    assert.deepEqual(applied(START, {}), START);
  });
});
