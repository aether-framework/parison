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
 * Tests of a tile's collision mask as the engine keeps it.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { blankMask, isKind, pixelLine, readMask, solidAt, solidCount, withAll, withPixels } from "./mask.ts";

describe("collision masks", () => {
  test("reads only what the server's codec takes", () => {
    assert.deepEqual(readMask({ kind: "deck", rows: ["#.", ".#"] }), { kind: "deck", rows: ["#.", ".#"] });
    assert.equal(readMask({ kind: "deck", rows: ["#.", "#"] }), null, "rows of different lengths");
    assert.equal(readMask({ kind: "deck", rows: ["#x"] }), null, "a pixel that is neither # nor .");
    assert.equal(readMask({ kind: "deck", rows: [] }), null);
    assert.equal(readMask({ rows: ["#"] }), null);
    assert.equal(readMask(null), null);
    assert.equal(readMask({ kind: "deck", rows: Array.from({ length: 257 }, () => "#") }), null);
  });

  test("paints, fills, clears and inverts pixels, and leaves a mask alone when nothing changes", () => {
    const blank = blankMask("water", 3, 2);
    assert.deepEqual(blank.rows, ["...", "..."]);
    const painted = withPixels(blank, [[0, 0], [2, 1], [9, 9]], true);
    assert.deepEqual(painted.rows, ["#..", "..#"]);
    assert.equal(solidAt(painted, 2, 1), true);
    assert.equal(solidAt(painted, 5, 5), false);
    assert.equal(withPixels(painted, [[0, 0]], true), painted);
    assert.deepEqual(withAll(painted, "invert").rows, [".##", "##."]);
    assert.equal(solidCount(withAll(painted, "fill")), 6);
    assert.equal(solidCount(withAll(painted, "clear")), 0);
    assert.throws(() => blankMask("water", 0, 2), RangeError);
    assert.throws(() => blankMask("water", 257, 2), RangeError);
  });

  test("walks the line between two pixels, so a fast drag leaves no gaps", () => {
    assert.deepEqual(pixelLine([0, 0], [3, 0]), [[0, 0], [1, 0], [2, 0], [3, 0]]);
    assert.deepEqual(pixelLine([2, 2], [0, 1]), [[2, 2], [1, 1], [0, 1]]);
    assert.deepEqual(pixelLine([1, 1], [1, 1]), [[1, 1]]);
  });

  test("takes kinds of lower-case letters, digits, _ and - only", () => {
    assert.equal(isKind("water"), true);
    assert.equal(isKind("stair_2-a"), true);
    assert.equal(isKind("Water"), false);
    assert.equal(isKind(""), false);
    assert.equal(isKind("a".repeat(65)), false);
  });
});
