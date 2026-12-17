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
 * Holds the overlays of the stage to the steps: a fade and the bars stay as the steps before the playhead left them,
 * a flash never goes over the limit the server's check enforces, less motion cuts or softens, and a jump shows what
 * playing from the top shows.
 *
 * @remarks
 * The seeded scenes are random strings of fades, bars, flashes and waits; each test prints its seed when it fails.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../../api.ts";
import { safeFlashes } from "../../details/problems/problems.ts";
import type { SceneMoment, TimedStep, Timeline } from "../../timeline/timeline.ts";
import { pictureAt, playheadOf } from "../clock/clock.ts";
import { FLASH_AREA, MOST_FLASHES, overlayOf, safeTimes } from "./stageOverlay.ts";
import type { StageOverlay } from "./stageOverlay.ts";
import type { Motion } from "./scenePicture.ts";

/** The seeds of the seeded tests. */
const SEEDS = seedRange(1, 300, 60);

/** Full motion. */
const MOVING: Motion = { reduced: false, cameraMoves: false };

/** Less motion. */
const STILL: Motion = { reduced: true, cameraMoves: false };

/** One step of a scene made for a test. */
interface Made {
  /** The step's type. */
  readonly type: "fade" | "bars" | "flash" | "wait";
  /** The step's data. */
  readonly data: Record<string, unknown>;
  /** How long it takes. */
  readonly length: number;
}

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

/**
 * Makes a scene of steps one after another with a gap of 100 ms after each, and its timeline.
 *
 * @param made - the steps
 * @returns the steps, the timeline, and when each step begins
 */
function sceneOf(made: readonly Made[]): { readonly steps: SceneStepJson[]; readonly timeline: Timeline; readonly begins: readonly number[] } {
  const start: SceneMoment = { map: "village", people: {}, facts: {}, camera: { zoom: 1 }, sounds: {}, variant: {}, unsure: [] };
  const time = (millis: number): TimedStep["from"] => ({ known: true, stretch: 0, millis });
  const timed: Record<string, TimedStep> = {};
  const begins: number[] = [];
  let at = 0;
  made.forEach((each, index) => {
    begins.push(at);
    timed[`s${String(index)}`] = {
      from: time(at), to: time(at + each.length), length: { known: true, millis: each.length }, reached: true, waitsFor: [], ways: [], before: index === 0 ? {} : { since: `s${String(index - 1)}` }, assumes: [], rests: [],
    };
    at += each.length + 100;
  });
  const steps = made.map((each, index) => ({ id: `s${String(index)}`, step: { $payload: `core.cutscene:${each.type}`, version: 1, data: each.data } })) as unknown as SceneStepJson[];
  const timeline: Timeline = { of: "overlay", steps: timed, order: steps.map((step) => step.id), stretches: [{ length: { known: true, millis: at }, taken: true }], end: time(at), rests: [], start, after: { since: `s${String(made.length - 1)}` } };
  return { steps, timeline, begins };
}

/**
 * Works out the overlay at a millisecond of the scene's first leg.
 *
 * @param scene - the scene
 * @param millis - the millisecond
 * @param motion - the motion
 * @returns the overlay
 */
function at(scene: ReturnType<typeof sceneOf>, millis: number, motion: Motion = MOVING): StageOverlay {
  const position = { leg: 0, millis };
  return overlayOf(scene.timeline, pictureAt(scene.timeline, position), scene.steps, motion, playheadOf(scene.timeline, position).step);
}

describe("the fade and the bars", () => {
  const scene = sceneOf([
    { type: "fade", data: { covers: true, color: "#112233" }, length: 1000 },
    { type: "wait", data: {}, length: 500 },
    { type: "bars", data: { shown: true }, length: 400 },
    { type: "fade", data: { covers: false }, length: 1000 },
  ]);

  test("a fade deepens while it runs and stays when it is done", () => {
    assert.deepEqual(at(scene, 500).cover, { color: "#112233", alpha: 0.5 });
    assert.deepEqual(at(scene, 1050).cover, { color: "#112233", alpha: 1 });
    assert.deepEqual(at(scene, 1700).cover, { color: "#112233", alpha: 1 }, "during the wait after it");
  });

  test("a fade back lifts the cover, and the bars stay", () => {
    assert.equal(at(scene, 2700).bars, 1);
    assert.equal(at(scene, 2700).cover?.alpha, 0.5, "the cover lifts while the last fade runs");
    assert.equal(at(scene, 4000).cover, null);
    assert.equal(at(scene, 4000).bars, 1);
  });

  test("with less motion both cut at once", () => {
    assert.equal(at(scene, 10, STILL).cover?.alpha, 1);
    assert.equal(at(scene, 1650, STILL).bars, 0, "the bars have not begun");
    assert.equal(at(scene, 1800, STILL).bars, 1);
  });

  test("they tell what they do", () => {
    assert.deepEqual(at(scene, 2000).told, ["faded", "bars"]);
    assert.deepEqual(at(scene, 0).told, []);
  });

  test("a color that is not a plain hex falls back to black", () => {
    const odd = sceneOf([{ type: "fade", data: { color: "red; background:url(x)" }, length: 100 }]);
    assert.equal(at(odd, 100).cover?.color, "#000000");
  });
});

describe("a flash", () => {
  test("lights up and goes out", () => {
    const scene = sceneOf([{ type: "flash", data: { color: "#ff0000", strength: 0.6, times: 1 }, length: 400 }]);
    assert.deepEqual(at(scene, 200).flash, { color: "#ff0000", alpha: 0.6 });
    assert.equal(at(scene, 0).flash, null);
    assert.equal(at(scene, 400).flash, null);
    assert.deepEqual(at(scene, 200).told, ["flash"]);
  });

  test("stored too fast it is shown at the limit and says so", () => {
    const scene = sceneOf([{ type: "flash", data: { strength: 0.8, times: 20 }, length: 1000 }]);
    const rises = Array.from({ length: 1000 }, (_, ms) => at(scene, ms).flash !== null).filter((on, ms, all) => on && (ms === 0 || !all[ms - 1])).length;
    assert.ok(rises <= MOST_FLASHES, `${String(rises)} flashes in a second`);
    assert.deepEqual(at(scene, 160).told, ["flashSlowed"]);
  });

  test("with less motion it is one soft pulse, never brighter than half", () => {
    const scene = sceneOf([{ type: "flash", data: { strength: 1, times: 9 }, length: 600 }]);
    const lights = Array.from({ length: 600 }, (_, ms) => at(scene, ms, STILL).flash?.alpha ?? 0);
    assert.ok(Math.max(...lights) <= 0.5 && Math.max(...lights) > 0.4);
    assert.equal(lights.filter((light, ms) => light > 0 && (lights[ms - 1] ?? 0) === 0).length, 1);
    assert.deepEqual(at(scene, 300, STILL).told, ["flashSoft"]);
  });

  test("its limit is the one of the problems list", () => {
    for (const length of [0, 100, 300, 999, 1000, 1500, 2000, 3999, 10_000]) {
      assert.equal(safeTimes(length), safeFlashes({ id: "x", length } as unknown as SceneStepJson), `${String(length)} ms`);
    }
  });
});

/**
 * Finds the pulses the stage draws over a fifth of the picture or more, sampled every 5 milliseconds.
 *
 * @param scene - the scene
 * @param motion - the motion
 * @returns when each pulse is brightest
 */
function pulsesOf(scene: ReturnType<typeof sceneOf>, motion: Motion): readonly number[] {
  const peaks: number[] = [];
  let best = 0;
  let bestAt = 0;
  const end = scene.timeline.end.known ? scene.timeline.end.millis : 0;
  for (let ms = 0; ms <= end + 5; ms += 5) {
    const light = ms > end ? 0 : (at(scene, ms, motion).flash?.alpha ?? 0);
    if (light > best) {
      best = light;
      bestAt = ms;
    }
    if (light === 0 && best > 0) {
      if (best >= FLASH_AREA) peaks.push(bestAt);
      best = 0;
    }
  }
  return peaks;
}

/**
 * Tells whether no four pulses lie within one second, give or take the sampling.
 *
 * @param peaks - when the pulses are brightest, in order
 * @returns whether every second holds three at most
 */
function threeASecond(peaks: readonly number[]): boolean {
  return peaks.every((peak, index) => index < 3 || peak - (peaks[index - 3] as number) >= 1000 - 15);
}

describe("flashes one after the other", () => {
  test("are shown together never more than three times a second, though each alone would be within it", () => {
    const scene = sceneOf([
      { type: "flash", data: { strength: 1, times: 3 }, length: 300 },
      { type: "flash", data: { strength: 1, times: 3 }, length: 300 },
    ]);
    const peaks = pulsesOf(scene, MOVING);
    assert.ok(threeASecond(peaks), `pulses at ${peaks.join(", ")}`);
    assert.equal(peaks.length, 3, "the first keeps its three");
    assert.deepEqual(at(scene, 550).told, ["flashSlowed"], "the second says that it is calmed");
  });

  test("with less motion each is one soft pulse, and those too keep the limit", () => {
    const scene = sceneOf(Array.from({ length: 6 }, (): Made => ({ type: "flash", data: { strength: 1, times: 2 }, length: 150 })));
    const peaks = pulsesOf(scene, STILL);
    assert.ok(threeASecond(peaks), `pulses at ${peaks.join(", ")}`);
  });
});

describe(`seeded scenes ${seedsTitle(SEEDS, 300)}`, () => {
  /**
   * Makes a random scene.
   *
   * @param seed - the seed
   * @returns the steps
   */
  function randomScene(seed: number): Made[] {
    const random = randomOf(seed);
    return Array.from({ length: 2 + Math.floor(random() * 8) }, (): Made => {
      const pick = random();
      const length = 100 + Math.floor(random() * 2500);
      if (pick < 0.3) return { type: "fade", data: { covers: random() < 0.6, color: random() < 0.5 ? "#ffffff" : "#102030" }, length };
      if (pick < 0.5) return { type: "bars", data: { shown: random() < 0.6 }, length };
      if (pick < 0.8) return { type: "flash", data: { strength: random(), times: 1 + Math.floor(random() * 20) }, length };
      return { type: "wait", data: {}, length };
    });
  }

  test("what is left after each step is what its last fade and bars said, from wherever the playhead jumps", () => {
    for (const seed of SEEDS) {
      const made = randomScene(seed);
      const scene = sceneOf(made);
      const order = made.map((_, index) => index).sort(randomOf(seed + 7)).sort(() => randomOf(seed)() - 0.5);
      for (const index of order) {
        const each = made[index] as Made;
        const settled = at(scene, (scene.begins[index] as number) + each.length + 50);
        const before = made.slice(0, index + 1);
        const fade = before.findLast((step) => step.type === "fade");
        const bars = before.findLast((step) => step.type === "bars");
        assert.equal(settled.cover !== null, fade?.data.covers === true, `seed ${String(seed)} step ${String(index)} cover`);
        assert.equal(settled.bars, bars?.data.shown === true ? 1 : 0, `seed ${String(seed)} step ${String(index)} bars`);
        assert.equal(settled.flash, null, `seed ${String(seed)} step ${String(index)} flash`);
      }
    }
  });

  test("no flash is ever shown faster or brighter than stored, and never more than three a second over a fifth of the picture", () => {
    for (const seed of SEEDS) {
      const made = randomScene(seed);
      const scene = sceneOf(made);
      for (const motion of [MOVING, STILL]) {
        const lit: number[] = [];
        for (let ms = 0; ms < (scene.timeline.end.known ? scene.timeline.end.millis : 0); ms += 5) {
          const flash = at(scene, ms, motion).flash;
          lit.push(flash === null ? 0 : flash.alpha);
        }
        made.forEach((each, index) => {
          if (each.type !== "flash") return;
          const strength = each.data.strength as number;
          const from = Math.floor((scene.begins[index] as number) / 5);
          const part = lit.slice(from, from + Math.ceil(each.length / 5));
          assert.ok(Math.max(...part) <= strength + 1e-9, `seed ${String(seed)} brighter than stored`);
          const rises = part.filter((light, at) => light > 0 && (part[at - 1] ?? 0) === 0).length;
          const perSecond = (rises * 1000) / Math.max(1000, each.length);
          if (strength >= FLASH_AREA) assert.ok(perSecond <= MOST_FLASHES + 1e-9, `seed ${String(seed)} ${String(perSecond)} a second`);
        });
        assert.ok(threeASecond(pulsesOf(scene, motion)), `seed ${String(seed)} four pulses in a second over the whole timeline`);
      }
    }
  });
});
