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
 * Tests that a rank always fits between two others and is one the server accepts.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { choicesOf } from "../testing/random.ts";

import { compareRanks, FIRST_RANK, rankBetween, ranksBetween } from "./rank.ts";

/** What the server accepts as a rank. */
const RANK = /^[0-9A-Za-z]{0,4095}[1-9A-Za-z]$/u;

test("the first rank is the one the server gives a new point", () => {
  assert.equal(rankBetween(null, null), FIRST_RANK);
  assert.equal(FIRST_RANK, "V");
});

test("nothing fits between equal ranks or against the order", () => {
  assert.throws(() => rankBetween("V", "V"), RangeError);
  assert.throws(() => rankBetween("W", "V"), RangeError);
});

test("ranks stay short when points are only ever added at an end", () => {
  let last = FIRST_RANK;
  let first = FIRST_RANK;
  for (let count = 0; count < 2_000; count += 1) {
    const later = rankBetween(last, null);
    const earlier = rankBetween(null, first);
    assert.ok(compareRanks(last, later) < 0 && compareRanks(earlier, first) < 0);
    last = later;
    first = earlier;
  }
  assert.ok(last.length <= 40 && first.length <= 40, `${String(last.length)} and ${String(first.length)}`);
});

const SEEDS = seedRange(1, 400, 60);

test(`a rank between two lies between them and is valid, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const choices = choicesOf(seed);
    const ranks: string[] = [];
    for (let step = 0; step < 300; step += 1) {
      // Often the same few places, where ranks grow longest.
      const at = choices.chance(0.5) ? Math.min(ranks.length, 3) : choices.below(ranks.length + 1);
      const before = ranks[at - 1] ?? null;
      const after = ranks[at] ?? null;
      const rank = rankBetween(before, after);
      assert.match(rank, RANK, `seed ${String(seed)}, step ${String(step)}`);
      assert.ok((before === null || compareRanks(before, rank) < 0) && (after === null || compareRanks(rank, after) < 0), `seed ${String(seed)}, step ${String(step)}: ${rank}`);
      ranks.splice(at, 0, rank);
    }
  }
});

test("several ranks between two ascend, stay between them and stay short", () => {
  for (const [before, after] of [[null, null], ["V", null], [null, "1"], ["V", "W"], ["V", "V1"]] as const) {
    const ranks = ranksBetween(before, after, 100);
    assert.equal(ranks.length, 100);
    for (const [at, rank] of ranks.entries()) {
      assert.match(rank, RANK);
      assert.ok(at === 0 ? before === null || compareRanks(before, rank) < 0 : compareRanks(ranks[at - 1] ?? "", rank) < 0);
      assert.ok(after === null || compareRanks(rank, after) < 0);
      assert.ok(rank.length <= 12, rank);
    }
  }
  assert.deepEqual(ranksBetween("V", "W", 0), []);
});

test("nothing comes before an empty rank or one of zeros, which says so instead of looping", () => {
  assert.throws(() => rankBetween(null, ""), RangeError);
  assert.throws(() => rankBetween(null, "000"), RangeError);
});
