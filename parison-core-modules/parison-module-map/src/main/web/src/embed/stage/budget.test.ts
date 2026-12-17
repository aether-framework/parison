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
 * Tests of the memory the embedded stages of a page share.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import { HIDDEN_BYTES, LEAST_BYTES, SharedBudget } from "./budget.ts";

/** One mebibyte. */
const MIB = 1024 * 1024;

/**
 * Makes a stage that remembers its part.
 *
 * @returns the stage
 */
function taker(): { bytes: number; setBudget: (bytes: number) => void } {
  const made = { bytes: 0, setBudget: (bytes: number) => void (made.bytes = bytes) };
  return made;
}

describe("the memory of embedded stages", () => {
  test("stages in view divide it, and one out of view keeps little", () => {
    const budget = new SharedBudget(192 * MIB, () => undefined);
    const [a, b, c] = [taker(), taker(), taker()];
    budget.place(a, true);
    assert.equal(a.bytes, 192 * MIB);
    budget.place(b, true);
    budget.place(c, true);
    assert.deepEqual([a.bytes, b.bytes, c.bytes], [64 * MIB, 64 * MIB, 64 * MIB]);
    budget.place(c, false);
    assert.deepEqual([a.bytes, b.bytes, c.bytes], [96 * MIB, 96 * MIB, HIDDEN_BYTES]);
    budget.leave(a);
    assert.equal(b.bytes, 192 * MIB);
  });

  test("a stage alone keeps its images while it is out of view", () => {
    const budget = new SharedBudget(192 * MIB, () => undefined);
    const only = taker();
    budget.place(only, true);
    budget.place(only, false);
    assert.equal(only.bytes, 192 * MIB);
  });

  test("a developer is told once about more than four in view", () => {
    const told: string[] = [];
    const budget = new SharedBudget(192 * MIB, (message) => told.push(message));
    const stages = Array.from({ length: 7 }, taker);
    stages.slice(0, 4).forEach((stage) => budget.place(stage, true));
    assert.equal(told.length, 0);
    stages.slice(4).forEach((stage) => budget.place(stage, true));
    assert.equal(told.length, 1);
    assert.ok(stages.every((stage) => stage.bytes === LEAST_BYTES));
  });

  test("up to four in view never use more than the budget, whatever comes and goes (seeded)", () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const random = seeded(seed);
      const budget = new SharedBudget(192 * MIB, () => undefined);
      const stages = Array.from({ length: 4 }, taker);
      const state = new Map<(typeof stages)[number], boolean>();
      for (let step = 0; step < 40; step++) {
        const stage = stages[Math.floor(random() * 4)] as (typeof stages)[number];
        if (random() < 0.3) {
          budget.leave(stage);
          state.delete(stage);
        } else {
          const visible = random() < 0.6;
          budget.place(stage, visible);
          state.set(stage, visible);
        }
        const shown = [...state].filter(([, visible]) => visible).reduce((sum, [each]) => sum + each.bytes, 0);
        assert.ok(shown <= 192 * MIB, `seed ${String(seed)}, step ${String(step)}`);
        assert.ok([...state.keys()].every((each) => each.bytes >= HIDDEN_BYTES), `seed ${String(seed)}, step ${String(step)}`);
      }
    }
  });
});
