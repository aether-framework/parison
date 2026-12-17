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
 * Tests the marks a marked step puts on the stage, and what dropping one stores.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { SceneStepJson } from "../../api.ts";
import type { SceneContent } from "../../scene/document.ts";
import type { SceneMoment, TimedStep, Timeline } from "../../timeline/timeline.ts";
import { marksOf, spotOf } from "./stageMarks.ts";

/** The words of the marks. */
const WORDS = { walks: (name: string) => `${name} walks here`, camera: "The camera looks here" };

/** The steps of the scene: a walk, a camera move, a wait and a walk by somebody without a place. */
const STEPS = [
  { id: "walk", step: { $payload: "core.cutscene:walk", version: 1, data: { who: "mira", to: { at: "free", map: { document: "village" }, x: 30, y: 40 }, pace: 80 } } },
  { id: "pan", step: { $payload: "core.cutscene:camera", version: 1, data: { to: { at: "free", map: { document: "village" }, x: 90, y: 10 }, zoom: 2 } } },
  { id: "wait", step: { $payload: "core.cutscene:wait", version: 1, data: {} } },
  { id: "lost", step: { $payload: "core.cutscene:walk", version: 1, data: { who: "bo" } } },
] as unknown as readonly SceneStepJson[];

/**
 * Builds a timeline of the steps one after another.
 *
 * @returns the timeline
 */
function timelineOf(): Timeline {
  const start: SceneMoment = { map: "village", people: { mira: { where: "here", map: "village", at: { x: 0, y: 0 } }, bo: { where: "here" } }, facts: {}, camera: { at: { x: 0, y: 0 }, zoom: 1 }, sounds: {}, variant: {}, unsure: [] };
  const time = (millis: number): TimedStep["from"] => ({ known: true, stretch: 0, millis });
  const step = (from: number, change: TimedStep["before"]): TimedStep => ({
    from: time(from), to: time(from + 100), length: { known: true, millis: 100 }, reached: true, waitsFor: [], ways: [], before: change, assumes: [], rests: [],
  });
  return {
    of: "marks",
    steps: {
      walk: step(0, {}),
      pan: step(100, { since: "walk", people: { mira: { where: "here", map: "village", at: { x: 30, y: 40 } } } }),
      wait: step(200, { since: "pan", camera: { at: { x: 90, y: 10 }, zoom: 2 } }),
      lost: step(300, { since: "wait" }),
    },
    order: ["walk", "pan", "wait", "lost"],
    stretches: [{ length: { known: true, millis: 400 }, taken: true }],
    end: time(400),
    rests: [],
    start,
    after: { since: "lost" },
  };
}

/** The scene the steps belong to. */
const SCENE = { key: "scene", cast: [], steps: STEPS } as unknown as SceneContent;

describe("the marks of a marked step", () => {
  test("a walk shows where its walker ends up, named", () => {
    const marks = marksOf(timelineOf(), STEPS, "walk", true, WORDS, (id) => (id === "mira" ? "Mira" : id));
    assert.deepEqual(marks, [{ id: "walk", at: { x: 30, y: 40 }, label: "Mira walks here", kind: "target", movable: true, selected: true, snap: "place" }]);
  });

  test("a camera move shows where the camera looks", () => {
    const marks = marksOf(timelineOf(), STEPS, "pan", false, WORDS, (id) => id);
    assert.deepEqual(marks, [{ id: "pan", at: { x: 90, y: 10 }, label: "The camera looks here", kind: "target", movable: false, selected: true, snap: "place" }]);
  });

  test("a step that goes nowhere, a walker without a place and an unknown step show nothing", () => {
    for (const id of ["wait", "lost", "nobody"]) assert.deepEqual(marksOf(timelineOf(), STEPS, id, true, WORDS, (who) => who), [], id);
  });
});

describe("dropping a mark", () => {
  test("stores a point on the map and keeps the step's other fields", () => {
    const after = spotOf("pan", { at: { x: 12.5, y: 7 }, cell: null, place: null }, "village").apply(SCENE);
    const data = (after.steps[1]?.step as { data: Record<string, unknown> }).data;
    assert.deepEqual(data, { to: { at: "free", map: { document: "village" }, x: 12.5, y: 7 }, zoom: 2 });
  });

  test("stores the place it settled on", () => {
    const place = { map: { document: "village" }, location: "well" } as never;
    const after = spotOf("walk", { at: { x: 1, y: 2 }, cell: null, place }, "village").apply(SCENE);
    const data = (after.steps[0]?.step as { data: Record<string, unknown> }).data;
    assert.deepEqual(data, { who: "mira", to: { at: "place", location: place }, pace: 80 });
  });

  test("stores the cell under it on a map with a grid", () => {
    const after = spotOf("walk", { at: { x: 50, y: 70 }, cell: { x: 3, y: 4 }, place: null }, "village").apply(SCENE);
    const data = (after.steps[0]?.step as { data: Record<string, unknown> }).data;
    assert.deepEqual(data, { who: "mira", to: { at: "cell", map: { document: "village" }, x: 3, y: 4 }, pace: 80 });
  });

  test("changes no other step", () => {
    const after = spotOf("walk", { at: { x: 1, y: 2 }, cell: null, place: null }, "village").apply(SCENE);
    assert.deepEqual(after.steps.slice(1), SCENE.steps.slice(1));
  });
});
