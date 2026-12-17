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
 * Holds the stage of the preview to the timeline: walkers on their route, the camera between the moments it knows, less
 * motion honored, and nothing drawn that the moment does not place.
 *
 * @remarks
 * The seeded walks have routes of up to six corners and are looked at from many positions; each test prints its seed
 * when it fails.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../../api.ts";
import type { SceneMoment, ScenePoint, TimedStep, Timeline } from "../../timeline/timeline.ts";
import { pictureAt } from "../clock/clock.ts";
import { alongRoute, memoryAround, stagePicture } from "./scenePicture.ts";
import type { Motion } from "./scenePicture.ts";

/** The timeline the server worked out for the replay fixture. */
const FIXTURE = JSON.parse(readFileSync(new URL("../../../../../test/resources/replay/timeline.json", import.meta.url), "utf8")) as Timeline;

/** Full motion. */
const MOVING: Motion = { reduced: false, cameraMoves: false };

/** Less motion, camera moves cut. */
const STILL: Motion = { reduced: true, cameraMoves: false };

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
 * Makes a timeline of one walk and one camera move side by side, then a step after them.
 *
 * @param route - the walk's route
 * @param length - how long both take
 * @param map - the map, or none
 * @returns the timeline
 */
function walkOf(route: readonly ScenePoint[], length: number, map: string | null = "village"): Timeline {
  const first = route[0] as ScenePoint;
  const last = route.at(-1) as ScenePoint;
  const start: SceneMoment = {
    ...(map === null ? {} : { map }),
    people: { mira: { where: "here", ...(map === null ? {} : { map }), at: first }, gone: { where: "away" }, bo: { where: "here" } },
    facts: {},
    camera: { at: { x: 0, y: 0 }, zoom: 1 },
    sounds: {},
    variant: {},
    unsure: [],
  };
  const time = (millis: number): TimedStep["from"] => ({ known: true, stretch: 0, millis });
  const step = (from: number, to: number, change: TimedStep["before"], more: Partial<TimedStep> = {}): TimedStep => ({
    from: time(from), to: time(to), length: { known: true, millis: to - from }, reached: true, waitsFor: [], ways: [], before: change, assumes: [], rests: [], ...more,
  });
  const steps: Record<string, TimedStep> = {
    walk: step(0, length, {}, { route }),
    pan: step(0, length, { since: "walk", people: { mira: { where: "here", ...(map === null ? {} : { map }), at: last } } }),
    next: step(length, length + 100, { since: "pan", camera: { at: { x: 100, y: 50 }, zoom: 2 } }),
  };
  return { of: "seeded", steps, order: ["walk", "pan", "next"], stretches: [{ length: { known: true, millis: length + 100 }, taken: true }], end: time(length + 100), rests: [], start, after: { since: "next" } };
}

/**
 * Tells how far a point lies from a route.
 *
 * @param route - the route
 * @param point - the point
 * @returns the distance
 */
function offRoute(route: readonly ScenePoint[], point: ScenePoint): number {
  let best = Infinity;
  for (let index = 1; index < route.length; index++) {
    const [a, b] = [route[index - 1] as ScenePoint, route[index] as ScenePoint];
    const span = (b.x - a.x) ** 2 + (b.y - a.y) ** 2;
    const share = span === 0 ? 0 : Math.max(0, Math.min(1, ((point.x - a.x) * (b.x - a.x) + (point.y - a.y) * (b.y - a.y)) / span));
    best = Math.min(best, Math.hypot(point.x - (a.x + share * (b.x - a.x)), point.y - (a.y + share * (b.y - a.y))));
  }
  return best;
}

describe("the stage of the replay fixture", () => {
  test("stands the walker halfway down her route halfway through the walk, facing the way she goes", () => {
    const shown = stagePicture(FIXTURE, pictureAt(FIXTURE, { leg: 0, millis: 250 }), [], MOVING, null);
    assert.equal(shown.map, "village");
    const mira = shown.people.find((person) => person.id === "mira");
    assert.deepEqual(mira?.at, { x: 24, y: 40 });
    assert.equal(mira?.facing, "SOUTH");
    assert.equal(mira?.walking, 250);
    assert.deepEqual(
      shown.people.map((person) => person.id),
      ["mira", "jon"],
      "somebody without a place or away is not drawn",
    );
  });

  test("with less motion the walker stays on the corner she passed last and does not walk", () => {
    const mira = stagePicture(FIXTURE, pictureAt(FIXTURE, { leg: 0, millis: 250 }), [], STILL, null).people.find((person) => person.id === "mira");
    assert.deepEqual(mira?.at, { x: 24, y: 24 });
    assert.equal(mira?.walking, null);
  });

  test("the camera of an instant move is where the move ends", () => {
    const shown = stagePicture(FIXTURE, pictureAt(FIXTURE, { leg: 0, millis: 900 }), [], MOVING, null);
    assert.deepEqual(shown.camera, { at: { x: 24, y: 72 }, zoom: 2 });
  });
});

describe("a scene without a map", () => {
  test("shows no map and nobody on it", () => {
    const timeline = walkOf([{ x: 0, y: 0 }, { x: 10, y: 0 }], 1_000, null);
    const shown = stagePicture(timeline, pictureAt(timeline, { leg: 0, millis: 500 }), [], MOVING, null);
    assert.equal(shown.map, null);
    assert.equal(shown.people.find((person) => person.id === "gone"), undefined);
  });
});

describe("memories", () => {
  const steps = [
    { id: "m", step: { $payload: "core.cutscene:memory", version: 1, data: { name: "Ten years ago" } } },
    { id: "in", in: { step: "m", outcome: "inside" }, step: { $payload: "core.cutscene:wait", version: 1, data: {} } },
    { id: "deep", in: { step: "in", outcome: "then" }, step: { $payload: "core.cutscene:wait", version: 1, data: {} } },
    { id: "out", step: { $payload: "core.cutscene:wait", version: 1, data: {} } },
  ] as unknown as readonly SceneStepJson[];

  test("a step inside a memory, however deep, lies in it; one after it does not", () => {
    assert.equal(memoryAround(steps, "deep")?.id, "m");
    assert.equal(memoryAround(steps, "m")?.id, "m");
    assert.equal(memoryAround(steps, "out"), null);
    assert.equal(memoryAround(steps, null), null);
  });

  test("a step that names itself as its place does not hang", () => {
    const loop = [{ id: "a", in: { step: "a", outcome: "then" }, step: { $payload: "core.cutscene:wait", version: 1, data: {} } }] as unknown as readonly SceneStepJson[];
    assert.equal(memoryAround(loop, "a"), null);
  });
});

describe("seeded walks", () => {
  const seeds = seedRange(1, 300, 30);

  test(`a walker is always on her route at an even pace, at corners only with less motion ${seedsTitle(seeds, 300)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const route = Array.from({ length: 2 + Math.floor(random() * 5) }, () => ({ x: Math.round(random() * 400), y: Math.round(random() * 400) }));
      const length = 100 + Math.floor(random() * 4_000);
      const timeline = walkOf(route, length);
      for (let probe = 0; probe < 20; probe++) {
        const millis = Math.floor((probe / 19) * length);
        const picture = pictureAt(timeline, { leg: 0, millis });
        const moving = stagePicture(timeline, picture, [], MOVING, null);
        const mira = moving.people.find((person) => person.id === "mira");
        assert.ok(mira !== undefined, `seed ${String(seed)}: the walker is drawn`);
        assert.ok(offRoute(route, mira.at) < 1e-6, `seed ${String(seed)}: on her route at ${String(millis)}`);
        assert.deepEqual(stagePicture(timeline, pictureAt(structuredClone(timeline), { leg: 0, millis }), [], MOVING, null).people, moving.people, `seed ${String(seed)}: the same moment, the same stage`);
        assert.deepEqual(mira.at, millis >= length ? route.at(-1) : alongRoute(route, millis / length, false).at, `seed ${String(seed)}: at an even pace`);
        const still = stagePicture(timeline, picture, [], STILL, null).people.find((person) => person.id === "mira");
        assert.ok(still !== undefined && route.some((corner) => corner.x === still.at.x && corner.y === still.at.y), `seed ${String(seed)}: on a corner`);
        assert.equal(still.walking, null);
      }
    }
  });

  test(`with less motion the camera is never between two places, unless camera moves are asked for ${seedsTitle(seeds, 300)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const length = 100 + Math.floor(random() * 4_000);
      const timeline = walkOf([{ x: 0, y: 0 }, { x: 5, y: 5 }], length);
      const millis = 1 + Math.floor(random() * (length - 2));
      const picture = pictureAt(timeline, { leg: 0, millis });
      assert.deepEqual(stagePicture(timeline, picture, [], STILL, null).camera, { at: { x: 100, y: 50 }, zoom: 2 }, `seed ${String(seed)}: a cut`);
      assert.equal(stagePicture(timeline, picture, [], STILL, null).shake, null);
      const glide = stagePicture(timeline, picture, [], { reduced: true, cameraMoves: true }, null).camera;
      assert.ok(glide !== null && glide.at.x > 0 && glide.at.x < 100 && glide.zoom > 1 && glide.zoom < 2, `seed ${String(seed)}: a move`);
      assert.deepEqual(stagePicture(timeline, picture, [], MOVING, null).camera, glide);
    }
  });

  test(`the cut stands where a camera move ends, whatever the person asked for ${seedsTitle(seeds, 300)}`, () => {
    for (const seed of seeds) {
      const random = randomOf(seed);
      const length = 100 + Math.floor(random() * 4_000);
      const timeline = walkOf([{ x: 0, y: 0 }, { x: 5, y: 5 }], length);
      const picture = pictureAt(timeline, { leg: 0, millis: 1 + Math.floor(random() * (length - 2)) });
      for (const motion of [STILL, MOVING, { reduced: true, cameraMoves: true }]) {
        assert.deepEqual(stagePicture(timeline, picture, [], motion, null).cut, { at: { x: 100, y: 50 }, zoom: 2 }, `seed ${String(seed)}`);
      }
    }
  });
});

describe("routes", () => {
  test("a route of one point, or of points on top of each other, stays there", () => {
    assert.deepEqual(alongRoute([{ x: 3, y: 4 }], 0.5, false).at, { x: 3, y: 4 });
    assert.deepEqual(alongRoute([{ x: 3, y: 4 }, { x: 3, y: 4 }], 0.5, false).at, { x: 3, y: 4 });
  });
});

