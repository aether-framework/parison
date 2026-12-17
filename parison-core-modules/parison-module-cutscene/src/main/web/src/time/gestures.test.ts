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
 * Seeded tests of what a gesture in the strip writes: it is an edit of the list, it loses and doubles no step, and only
 * a move in the order changes the order or touches another step.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { SceneStepJson, StepKindJson } from "../api.ts";
import { stepOf, stepsIn } from "../edit/place.ts";
import { choicesOf, randomEdit, STRANGE } from "../edit/randomEdit.ts";
import { startOf, Starts } from "../edit/start.ts";
import { changeField, changeProperty, changeStart } from "../edit/steps.ts";
import type { SceneContent } from "../scene/document.ts";
import { outlineOf } from "../scene/outline.ts";
import type { Timeline } from "../timeline/timeline.ts";
import { gestureEdit, slotsOf } from "./gestures.ts";
import type { Gesture } from "./gestures.ts";

/** The kinds the tests know, with how long each takes. */
const KINDS: ReadonlyMap<string, StepKindJson> = new Map(
  (
    [
      ["core.cutscene:line", { kind: "until-player" }],
      ["core.cutscene:choice", { kind: "until-player" }],
      ["core.cutscene:if", { kind: "instant" }],
      ["core.cutscene:camera", { kind: "millis", millis: 1000 }],
      ["core.cutscene:wait", { kind: "field", fields: ["millis"] }],
      ["core.cutscene:walk", { kind: "way", fields: ["who", "to", "pace"] }],
    ] as const
  ).map(([type, length]) => [type, { type, version: 1, title: {}, sentence: {}, container: false, schema: {}, length }]),
);

/** A walk of 100 pixels, in a timeline that knows its way. */
const WALK_TIMELINE = {
  steps: { d: { route: [{ x: 0, y: 0 }, { x: 60, y: 80 }], length: { known: true, millis: 2000 } } },
} as unknown as Timeline;

/**
 * Makes a step.
 *
 * @param id - its id
 * @param type - the kind's name after `core.cutscene:`
 * @param more - other fields
 * @returns the step
 */
function step(id: string, type = "camera", more: Readonly<Record<string, unknown>> = {}): SceneStepJson {
  return { id, step: { $payload: `core.cutscene:${type}`, version: 1, data: {} }, ...more } as SceneStepJson;
}

/**
 * Makes a scene.
 *
 * @param steps - its steps
 * @returns the scene
 */
function scene(...steps: SceneStepJson[]): SceneContent {
  return { key: "s", cast: [], steps } as unknown as SceneContent;
}

/**
 * Picks a gesture at random.
 *
 * @param now - the scene
 * @param random - the choices
 * @returns the gesture
 */
function randomGesture(now: SceneContent, random: ReturnType<typeof choicesOf>): Gesture {
  const { id } = random.pick(now.steps);
  const target = random.pick(now.steps).id;
  switch (random.int(4)) {
    case 0:
      return { kind: "after", step: id, target };
    case 1:
      return { kind: "with", step: id, target, ...(random.chance(0.5) ? { delay: random.int(3000) } : {}) };
    case 2:
      return { kind: "delay", step: id, delay: random.int(3000) - 500 };
    default:
      return { kind: "length", step: id, millis: random.int(5000) };
  }
}

/**
 * Checks what holds for every gesture.
 *
 * @param before - the scene before
 * @param after - the scene after
 * @param gesture - the gesture
 */
function check(before: SceneContent, after: SceneContent, gesture: Gesture): void {
  const ids = after.steps.map((each) => each.id);
  assert.deepEqual(new Set(ids), new Set(before.steps.map((each) => each.id)), "no step is lost or added");
  assert.equal(new Set(ids).size, ids.length, "every step is there once");
  assert.deepEqual(outlineOf(after.steps).loose, [], "every step keeps a place");
  if (after === before) return;
  const starts = new Starts(after.steps);
  for (const each of after.steps) {
    const start = startOf(each);
    if (start !== null) assert.ok(starts.holds(each, start.with ?? start.after ?? ""), `${each.id} starts with a step above it in its place`);
  }
  const moves = gesture.kind === "after" || gesture.kind === "with";
  const old = new Map(before.steps.map((each) => [each.id, each]));
  for (const each of after.steps) {
    if (each.id === gesture.step) continue;
    if (moves) {
      // A move may hang others on the step they started from through the moved one; nothing else of theirs changes.
      assert.deepEqual({ ...each, start: null }, { ...old.get(each.id), start: null }, `${each.id} changes no more than when it starts`);
    } else assert.equal(each, old.get(each.id), `${each.id} is untouched`);
  }
  if (!moves) assert.deepEqual(ids, before.steps.map((each) => each.id), "only a move changes the order");
  const moved = stepOf(after.steps, gesture.step);
  const target = "target" in gesture && gesture.target !== null ? stepOf(after.steps, gesture.target) : undefined;
  if (gesture.kind === "after" && moved !== undefined && target !== undefined) {
    const siblings = stepsIn(after.steps, target.in);
    assert.equal(siblings[siblings.indexOf(target) + 1]?.id, moved.id, "it stands right behind the step it was dropped on");
    assert.equal(startOf(moved), null, "and starts on its own");
  }
  if (gesture.kind === "with" && target !== undefined) assert.equal(starts.head(gesture.step), starts.head(gesture.target), "it starts together with it");
}

describe("a gesture in the strip", () => {
  const seeds = seedRange(1, 400, 40);
  test(`is an edit of the list that loses nothing, and only a move changes the order ${seedsTitle(seeds, 400)}`, () => {
    for (const seed of seeds) {
      const random = choicesOf(seed);
      let now = scene(step("hello", "line"), step("cam"), step("sky", "camera", { step: STRANGE }));
      for (let count = 0; count < 25; count += 1) now = randomEdit(now, random).apply(now);
      for (let count = 0; count < 30 && now.steps.length > 0; count += 1) {
        const gesture = randomGesture(now, random);
        const done = gestureEdit(now, gesture, KINDS, null);
        const after = done === null ? now : done.apply(now);
        try {
          check(now, after, gesture);
          if (done !== null) assert.deepEqual(done.apply(now), after, "the same gesture gives the same scene");
        } catch (broken) {
          throw new Error(`seed ${String(seed)}, gesture ${String(count)}: ${JSON.stringify(gesture)}\n${JSON.stringify(now.steps)}`, { cause: broken });
        }
        now = after;
      }
    }
  });

  test("writes what the list writes for the same thing", () => {
    const now = scene(step("a"), step("b"), step("c", "wait"), step("d", "walk"));
    const same = (gesture: Gesture, expected: SceneContent): void => {
      const done = gestureEdit(now, gesture, KINDS, WALK_TIMELINE);
      assert.deepEqual(done?.apply(now), expected, JSON.stringify(gesture));
    };
    same({ kind: "with", step: "b", target: "a", delay: 600 }, changeStart("b", { with: "a", delay: 600 }).apply(now));
    same({ kind: "delay", step: "b", delay: 400 }, changeStart("b", { after: "a", delay: 400 }).apply(now));
    same({ kind: "length", step: "a", millis: 1500 }, changeProperty("a", "length", 1500).apply(now));
    same({ kind: "length", step: "c", millis: 1500 }, changeField("c", "millis", 1500).apply(now));
    same({ kind: "length", step: "d", millis: 4000 }, changeField("d", "pace", 25).apply(now));
  });

  test("dropped on a later step's start moves behind it and starts with it, in one change", () => {
    const now = scene(step("a"), step("b"), step("c"));
    const done = gestureEdit(now, { kind: "with", step: "a", target: "c" }, KINDS, null);
    assert.deepEqual(done?.apply(now).steps.map((each) => [each.id, startOf(each)]), [["b", null], ["c", null], ["a", { with: "c" }]]);
  });

  test("a line, a choice and a step whose way is not known have no length to drag", () => {
    const now = scene(step("say", "line"), step("ask", "choice"), step("walk", "walk"), step("if", "if"));
    for (const id of ["say", "ask", "walk", "if"]) assert.equal(gestureEdit(now, { kind: "length", step: id, millis: 900 }, KINDS, null), null, id);
  });

  test("a delay never crosses a break, and the first step has nothing to wait for", () => {
    const now = scene(step("first"), step("say", "line"), step("after"));
    assert.equal(gestureEdit(now, { kind: "delay", step: "first", delay: 300 }, KINDS, null), null);
    const done = gestureEdit(now, { kind: "delay", step: "after", delay: 300 }, KINDS, null);
    assert.deepEqual(startOf(stepOf(done?.apply(now).steps ?? [], "after") as SceneStepJson), { after: "say", delay: 300 });
  });

  test("the slots by keyboard are every place before and beside the steps of its place, in order", () => {
    const now = scene(step("a"), step("b", "camera", { start: { with: "a" } }), step("c"));
    const slots = slotsOf(now, "c");
    assert.deepEqual(
      slots.map((slot) => `${slot.kind}:${slot.target}`),
      ["after:null", "with:a", "after:a", "with:b", "after:b"],
    );
    assert.equal(slots.findIndex((slot) => slot.here), 4, "it stands behind b now");
  });
});
