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
 * Tests what a deletion is said to take along.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { SceneStepJson } from "../api.ts";
import { lossOf } from "./loss.ts";

/**
 * Makes a step.
 *
 * @param id - its id
 * @param type - its kind without the module
 * @param place - the step and way it lies in
 * @returns the step
 */
function step(id: string, type: string, place?: readonly [string, string]): SceneStepJson {
  return { id, ...(place === undefined ? {} : { in: { step: place[0], outcome: place[1] } }), step: { $payload: `core.cutscene:${type}`, version: 1, data: {} } } as SceneStepJson;
}

/** A choice with two lines and an "if" in its answers, a line in the "if", a memory with a line, and a last line. */
const STEPS = [
  step("q", "choice"),
  step("b", "line", ["q", "yes"]),
  step("w", "if", ["q", "no"]),
  step("t", "line", ["w", "then"]),
  step("m", "memory"),
  step("i", "line", ["m", "inside"]),
  step("z", "line"),
];

test("a step without anything in it goes without a question", () => {
  assert.equal(lossOf(STEPS, ["z"]), null);
  assert.equal(lossOf(STEPS, ["t", "z"]), null);
});

test("a block is named by its kind, with every step inside it however deep", () => {
  assert.deepEqual(lossOf(STEPS, ["q"]), { kind: "choice", count: 3 });
  assert.deepEqual(lossOf(STEPS, ["w"]), { kind: "if", count: 1 });
  assert.deepEqual(lossOf(STEPS, ["m"]), { kind: "memory", count: 1 });
});

test("what the person marked along with the block is no loss they were not shown", () => {
  assert.equal(lossOf(STEPS, ["m", "i"]), null);
  assert.equal(lossOf(STEPS, ["q", "b", "w", "t", "q"]), null);
});

test("several marked steps are counted with everything that goes", () => {
  assert.deepEqual(lossOf(STEPS, ["m", "z"]), { kind: "many", count: 3 });
});

test("steps somebody else deleted meanwhile are left out", () => {
  assert.equal(lossOf(STEPS, ["gone"]), null);
  assert.deepEqual(lossOf(STEPS, ["gone", "w"]), { kind: "if", count: 1 });
});
