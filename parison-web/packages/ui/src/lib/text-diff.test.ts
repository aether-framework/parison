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
 * Tests of the text difference: words, graphemes, and the limits.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { DIFF_PIECE_LIMIT, diffPieces, diffsByGrapheme, diffText, isDenseDiff, type TextDiffPart } from "./text-diff.ts";

/**
 * Joins the runs of one side back into its text.
 *
 * @param parts - the runs
 * @param side - which side
 * @returns the text
 */
function side(parts: readonly TextDiffPart[], side: "before" | "after"): string {
  return parts.filter((part) => part.kind === "same" || part.kind === (side === "before" ? "removed" : "added")).map((part) => part.text).join("");
}

describe("diffText", () => {
  test("compares by word in languages with spaces", () => {
    assert.deepEqual(diffText("Light the fire", "Light the big fire", "en"), [
      { kind: "same", text: "Light the " },
      { kind: "added", text: "big " },
      { kind: "same", text: "fire" },
    ]);
    assert.deepEqual(diffText("Feuer", "Flamme", "de"), [
      { kind: "removed", text: "Feuer" },
      { kind: "added", text: "Flamme" },
    ]);
  });

  test("compares Japanese by grapheme and keeps an emoji whole", () => {
    const parts = diffText("火を灯せ！", "灯火を上げろ！", "ja");
    assert.equal(side(parts, "before"), "火を灯せ！");
    assert.equal(side(parts, "after"), "灯火を上げろ！");
    assert.ok(parts.some((part) => part.kind === "same" && part.text.includes("火を")));
    assert.deepEqual(diffPieces("👩‍👩‍👧火", "ja"), ["👩‍👩‍👧", "火"]);
    assert.equal(diffsByGrapheme("zh-Hant"), true);
    assert.equal(diffsByGrapheme("en"), false);
  });

  test("handles empty sides and equal texts", () => {
    assert.deepEqual(diffText("", "Fire!", "en"), [{ kind: "added", text: "Fire!" }]);
    assert.deepEqual(diffText("Fire!", "", "en"), [{ kind: "removed", text: "Fire!" }]);
    assert.deepEqual(diffText("Same", "Same", "en"), [{ kind: "same", text: "Same" }]);
  });

  test("replaces huge changed middles whole instead of comparing them", () => {
    const before = Array.from({ length: DIFF_PIECE_LIMIT + 5 }, (_, index) => `a${index}`).join(" ");
    const after = Array.from({ length: DIFF_PIECE_LIMIT + 5 }, (_, index) => `b${index}`).join(" ");
    const parts = diffText(before, after, "en");
    assert.equal(side(parts, "before"), before);
    assert.equal(side(parts, "after"), after);
    assert.ok(parts.length <= 3);
  });

  test("calls a difference dense when most of it changed in many places", () => {
    assert.equal(isDenseDiff(diffText("Light the fire", "Light the big fire", "en")), false);
    assert.equal(isDenseDiff(diffText("one two three four five", "uno dos tres cuatro cinco", "en")), true);
  });
});
