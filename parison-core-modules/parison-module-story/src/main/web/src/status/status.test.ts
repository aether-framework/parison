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
 * Tests of what the status of a story reports: counts that add up, parts in the order of the shape, loose ends in the
 * order of the story, and moments nobody touched for a while, oldest first.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { readStory } from "../graph/reading.ts";
import { randomStory } from "../testing/stories.ts";

import { UNTOUCHED_DAYS, UNTOUCHED_SHOWN, storyStatus } from "./status.ts";

const DAY = 86_400_000;
const NOW = Date.UTC(2026, 11, 15, 12);

const SEEDS = seedRange(1, 400, 60);

test(`the counts of a random story add up to its moments, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const { story, points, arcs } = randomStory(seed);
    const reading = readStory(story, points, arcs, { characters: null, flags: null });
    const status = storyStatus(reading, [], NOW);
    const { idea, drafted, agreed, other } = status.counts;
    assert.equal(idea + drafted + agreed + other, reading.moments.length, `seed ${String(seed)}`);
    assert.deepEqual(status.parts.map((part) => part.id), reading.slots.map((slot) => slot.id), `seed ${String(seed)}`);
  }
});

test("a moment untouched for long enough is reported with its days, oldest first, and a recent one is not", () => {
  const point = (id: string, title: string, state: string) => ({ id, version: 1, name: title, content: { title, summary: "", slotId: "", rank: id, threads: [], people: [], flags: [], state, notes: [], serves: [] } });
  const reading = readStory(null, [point("A", "Old", "idea"), point("B", "Older", "agreed"), point("C", "New", "drafted"), point("D", "Odd", "later-kind")] as never, [], { characters: null, flags: null });
  const changed = [
    { id: "A", updatedAt: new Date(NOW - UNTOUCHED_DAYS * DAY).toISOString() },
    { id: "B", updatedAt: new Date(NOW - 40 * DAY).toISOString() },
    { id: "C", updatedAt: new Date(NOW - (UNTOUCHED_DAYS - 1) * DAY).toISOString() },
    { id: "D", updatedAt: "not a time" },
  ];

  const status = storyStatus(reading, changed, NOW);

  assert.deepEqual(status.counts, { idea: 1, drafted: 1, agreed: 1, other: 1 });
  assert.deepEqual(status.untouched.shown.map(({ id, days }) => [id, days]), [["B", 40], ["A", UNTOUCHED_DAYS]]);
  assert.equal(status.untouched.more, 0);
});

test("only the oldest untouched moments are listed, and the rest are counted", () => {
  const many = Array.from({ length: UNTOUCHED_SHOWN + 3 }, (_, index) => ({ id: `M${String(index).padStart(3, "0")}`, version: 1, name: "", content: { title: `M${String(index)}`, summary: "", slotId: "", rank: `M${String(index).padStart(3, "1")}`, threads: [], people: [], flags: [], state: "idea", notes: [], serves: [] } }));
  const reading = readStory(null, many as never, [], { characters: null, flags: null });
  const changed = many.map(({ id }, index) => ({ id, updatedAt: new Date(NOW - (UNTOUCHED_DAYS + index) * DAY).toISOString() }));

  const status = storyStatus(reading, changed, NOW);

  assert.equal(status.untouched.shown.length, UNTOUCHED_SHOWN);
  assert.equal(status.untouched.shown[0]?.days, UNTOUCHED_DAYS + UNTOUCHED_SHOWN + 2);
  assert.equal(status.untouched.more, 3);
});
