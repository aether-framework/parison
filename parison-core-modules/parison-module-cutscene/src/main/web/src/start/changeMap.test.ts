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
 * Tests that a scene that moves to another map keeps its steps, takes along what has the same name there, and asks again
 * for exactly the rest.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { CORE_KINDS } from "../scene/coreKinds.ts";
import type { SceneContent } from "../scene/document.ts";
import { changeMap, leftOver, pairsOf } from "./changeMap.ts";
import { triggerOf } from "./trigger.ts";

/** The kinds of steps by type. */
const KINDS = new Map(CORE_KINDS.map((kind) => [kind.type, kind]));

/**
 * Makes a spot at a named place of the village.
 *
 * @param object - the place
 * @returns the spot
 */
function at(object: string): object {
  return { at: "place", location: { map: { document: "village" }, object }, layer: "ground" };
}

/** A scene with a place in every spot one can stand in. */
const SCENE = {
  key: "k",
  map: { document: "village" },
  trigger: { kind: "enter", place: at("gate"), once: true },
  cast: [{ id: "tom", who: { extra: "Tom" }, from: at("well") }],
  steps: [
    { id: "a", step: { $payload: "core.cutscene:walk", version: 1, data: { who: "tom", to: at("gate"), pace: 80 } } },
    { id: "b", step: { $payload: "core.cutscene:walk", version: 1, data: { who: "tom", to: { at: "cell", map: { document: "village" }, x: 3, y: 4 } } } },
    { id: "c", step: { $payload: "core.cutscene:walk", version: 1, data: { who: "tom", to: { at: "near", who: "tom" } } } },
    { id: "x", step: { $payload: "acme.sky:fireworks", version: 1, data: { to: at("gate") } } },
  ],
} as unknown as SceneContent;

test("places go along by a name that stands once on both maps", () => {
  const pairs = pairsOf(new Map([["1", "Gate"], ["2", "Well"], ["3", "Tree"], ["4", "Tree"], ["5", ""]]), new Map([["a", "Gate"], ["b", "Tree"], ["c", ""]]));
  assert.deepEqual([...pairs], [["1", "a"]]);
});

test("what has no place of its name is asked for again, and nothing else changes", () => {
  const pairs = new Map([["gate", "door"]]);
  assert.deepEqual(leftOver(SCENE, KINDS, pairs), { steps: ["b"], cast: ["tom"], trigger: false });
  const after = changeMap("village", "house", KINDS, pairs).apply(SCENE);
  const there = { at: "place", location: { map: { document: "house" }, object: "door" }, layer: "ground" };
  assert.deepEqual(triggerOf(after), { kind: "enter", place: there, once: true });
  assert.deepEqual(after.cast, [{ id: "tom", who: { extra: "Tom" } }]);
  assert.deepEqual(after.steps.map((step) => step.step?.data), [{ who: "tom", to: there, pace: 80 }, { who: "tom" }, { who: "tom", to: { at: "near", who: "tom" } }, { to: at("gate") }]);
  assert.equal(after.steps[3], SCENE.steps[3], "a step nobody can read stays as it is");
});

test("a map that cannot be read leaves every spot, and a colleague's other map is never written over", () => {
  const after = changeMap("village", "house", KINDS, null).apply(SCENE);
  assert.deepEqual(after.steps, SCENE.steps);
  assert.equal(changeMap("village", "house", KINDS, null).refused(after), "changed");
  assert.equal(changeMap(null, "house", KINDS, null).refused(SCENE), "changed");
});
