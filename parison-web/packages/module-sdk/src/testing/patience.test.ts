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
 * Tests of the limits of tests: unchanged on a developer's machine, longer on CI, and in the same order on both.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { afterEach, describe, test } from "node:test";

import { patience } from "./patience.ts";

/** The value of `CI` this process started with. */
const STARTED_WITH = process.env.CI;

/**
 * Sets `CI` for one test.
 *
 * @param value - the value, or `undefined` to unset it
 */
function runWith(value: string | undefined): void {
  if (value === undefined) {
    delete process.env.CI;
  } else {
    process.env.CI = value;
  }
}

describe("patience", () => {
  afterEach(() => {
    runWith(STARTED_WITH);
  });

  for (const value of [undefined, "", "false"]) {
    test(`leaves a limit as it is when CI is ${value === undefined ? "unset" : JSON.stringify(value)}`, () => {
      runWith(value);

      assert.equal(patience(1), 1);
      assert.equal(patience(10_000), 10_000);
      assert.equal(patience(2_400_000), 2_400_000);
    });
  }

  for (const value of ["true", "1"]) {
    test(`waits twenty times as long, and at most ten minutes longer, when CI is "${value}"`, () => {
      runWith(value);

      assert.equal(patience(1_000), 20_000);
      assert.equal(patience(10_000), 200_000);
      assert.equal(patience(60_000), 660_000);
      assert.equal(patience(2_400_000), 3_000_000);
    });
  }

  test("keeps a shorter limit shorter than a longer one on CI", () => {
    runWith("true");
    const limits = [1_000, 5_000, 10_000, 30_000, 31_000, 32_000, 60_000, 120_000, 600_000].map(patience);

    assert.deepEqual(limits, [20_000, 100_000, 200_000, 600_000, 620_000, 632_000, 660_000, 720_000, 1_200_000]);
  });
});
