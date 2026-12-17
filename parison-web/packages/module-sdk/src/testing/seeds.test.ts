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
 * Tests of the seeds of seeded tests: the share of an ordinary run, every seed in the long run, and a refused value.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { afterEach, describe, test } from "node:test";

import { seedRange, seedRun, seedShare, seedsTitle } from "./seeds.ts";

/** The value of `PARISON_SEEDS` this process started with. */
const STARTED_WITH = process.env.PARISON_SEEDS;

/**
 * Sets `PARISON_SEEDS` for one test.
 *
 * @param value - the value, or `undefined` to unset it
 */
function runWith(value: string | undefined): void {
  if (value === undefined) {
    delete process.env.PARISON_SEEDS;
  } else {
    process.env.PARISON_SEEDS = value;
  }
}

describe("the seeds of seeded tests", () => {
  afterEach(() => {
    runWith(STARTED_WITH);
  });

  test("an ordinary run takes the first seeds, the same on every call", () => {
    for (const value of [undefined, "", "gate"]) {
      runWith(value);
      assert.equal(seedRun(), "gate");
      assert.deepEqual(seedRange(11, 100, 3), [11, 12, 13]);
      assert.deepEqual(seedShare([5, 1, 9, 4], 2), [5, 1]);
      assert.deepEqual(seedShare([5, 1, 9, 4], 2), [5, 1]);
    }
  });

  test("the long run takes every seed", () => {
    runWith("all");
    assert.equal(seedRun(), "all");
    assert.deepEqual(seedRange(11, 5, 3), [11, 12, 13, 14, 15]);
    assert.deepEqual(seedShare([5, 1, 9, 4], 2), [5, 1, 9, 4]);
  });

  test("a share at least as long as the list takes the whole list", () => {
    runWith("gate");
    assert.deepEqual(seedShare([5, 1], 2), [5, 1]);
    assert.deepEqual(seedShare([5, 1], 9), [5, 1]);
  });

  test("a mistyped run and an empty share are refused", () => {
    runWith("ALL");
    assert.throws(() => seedRun(), /PARISON_SEEDS is "ALL"/);
    runWith("gate");
    assert.throws(() => seedShare([1, 2], 0), RangeError);
    assert.throws(() => seedShare([1, 2], 1.5), RangeError);
  });

  test("a title names the seeds of the share or the whole range", () => {
    assert.equal(seedsTitle([1, 2, 3], 200), "seeds 1 to 3 of 200");
    assert.equal(seedsTitle([7, 8], 2), "all 2 seeds from 7");
    assert.equal(seedsTitle([], 2), "no seeds");
  });
});
