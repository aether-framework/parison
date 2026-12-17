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
 * Tests of which frame a figure shows: each frame as long as its rig says, the same picture for the same moment, and
 * a picture for every pose.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import test from "node:test";

import type { RigJson } from "../../appearance/compose/compose.ts";
import { framesOf } from "../../appearance/studio/model/preview.ts";
import type { Facing } from "../types.ts";

import { figureOf } from "./figure.ts";
import { frameAt } from "./frame.ts";

/** A rig with a still, a walk of unequal frames in two directions and a bow that does not repeat. */
const RIG = {
  frameWidth: 16,
  frameHeight: 24,
  columns: 4,
  foot: { x: 4, y: 20, width: 8, height: 2 },
  directions: [{ key: "south", name: "South" }, { key: "east", name: "East" }],
  animations: [
    { key: "idle", name: "Idle", first: 0, frames: 2, durations: [500], directions: ["south"], loop: true },
    { key: "walk", name: "Walk", first: 4, frames: 3, durations: [100, 50, 200], directions: ["south", "east"], loop: true },
    { key: "bow", name: "Bow", first: 10, frames: 2, durations: [80, 40], directions: ["south"], loop: false },
  ],
  bodyTypes: [],
  slots: [],
  parts: [],
  rules: [],
  palettes: [],
} as unknown as RigJson;

/** The composed sheet; only its identity matters. */
const SHEET = {} as HTMLCanvasElement;

/**
 * Finds an animation of the rig.
 *
 * @param key - its key
 * @returns the animation
 */
function animationOf(key: string): RigJson["animations"][number] {
  const found = RIG.animations.find((each) => each.key === key);
  assert.ok(found);
  return found;
}

/** The figure over the rig. */
const FIGURE = figureOf({ image: SHEET, rig: RIG }, null);

test("each frame shows for its own duration, and a looping animation starts over", () => {
  const walk = animationOf("walk");
  assert.deepEqual([0, 99, 100, 149, 150, 349, 350, 450].map((ms) => frameAt(walk, ms)), [0, 0, 1, 1, 2, 2, 0, 1]);
});

test("an animation that does not repeat holds its last frame", () => {
  const bow = animationOf("bow");
  assert.deepEqual([0, 79, 80, 120, 1e9, Infinity].map((ms) => frameAt(bow, ms)), [0, 0, 1, 1, 1, 1]);
});

test("a time that is none shows the first frame, and a duration of zero does not stop the figure", () => {
  const walk = animationOf("walk");
  assert.deepEqual([-1, Number.NaN, -Infinity].map((ms) => frameAt(walk, ms)), [0, 0, 0]);
  assert.equal(frameAt({ ...walk, durations: [0, 0, 0] }, 4), 1);
  assert.equal(frameAt({ ...walk, durations: [] }, 250), 2);
});

test("the figure cuts the frames the look studio previews, at the point its feet stand on", () => {
  const drawing = FIGURE.at({ animation: "walk", facing: "EAST" }, 120);
  assert.equal(drawing.image, SHEET);
  assert.deepEqual(drawing.frame, framesOf(RIG, "walk", "east")[1]?.rect);
  assert.deepEqual(drawing.style, { width: 16, height: 24, anchor: { x: 0.5, y: 22 / 24 } });
  assert.equal(drawing.animation, "walk");
});

test("without an animation, and with one the rig does not have, the figure stands still and says so", () => {
  for (const animation of [null, "fly"]) {
    const drawing = FIGURE.at({ animation, facing: "SOUTH" }, 700);
    assert.deepEqual(drawing.frame, framesOf(RIG, "idle", "south")[0]?.rect);
    assert.equal(drawing.animation, null);
  }
});

test("a way the animation does not face shows the first way it has", () => {
  assert.deepEqual(FIGURE.at({ animation: "bow", facing: "NORTH" }, 0).frame, framesOf(RIG, "bow", "south")[0]?.rect);
});

test("any order of moments shows the same pictures", () => {
  const poses = (["walk", "bow", null] as const).flatMap((animation) => (["EAST", "SOUTH"] as Facing[]).map((facing) => ({ animation, facing })));
  const moments = poses.flatMap((pose) => [0, 60, 130, 333, 5000].map((ms) => ({ pose, ms })));
  const forward = moments.map(({ pose, ms }) => FIGURE.at(pose, ms));
  const backward = [...moments].reverse().map(({ pose, ms }) => FIGURE.at(pose, ms)).reverse();
  assert.deepEqual(backward, forward);
});
