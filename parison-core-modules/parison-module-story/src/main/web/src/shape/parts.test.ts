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
 * Tests what the parts of a story do with answers and moments.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { StoryJson } from "../api.ts";
import { EMPTY_POINT } from "../model/points.ts";
import type { StoryPoint } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { writeDown } from "../points/newMoments.ts";

import { copyAnswer, placeInPart } from "./parts.ts";

/** A story with an old part and two new ones. */
const STORY: StoryJson = {
  ...EMPTY_STORY,
  slots: [
    { id: "old", shapeSlot: "spine-before", answer: " Juno is late.", state: "open" },
    { id: "empty", shapeSlot: "arrive", answer: " ", state: "ask-later" },
    { id: "full", shapeSlot: "return", answer: "The boat leaves.", state: "open" },
  ],
};

/**
 * Makes a moment.
 *
 * @param rank - its rank, also its id
 * @param slotId - its part
 * @returns the moment
 */
const moment = (rank: string, slotId: string): StoryPoint => ({ id: rank, content: { ...EMPTY_POINT, title: `Moment ${rank}`, rank, slotId } });

/**
 * Writes a moment into a part.
 *
 * @param points - the moments there are
 * @param part - the part
 * @returns the titles in order, after it was written
 */
function written(points: readonly StoryPoint[], part: string): readonly string[] {
  const { written: [entry] } = writeDown(points, [], ["New"], { after: placeInPart(points, ["a", "b", "c"], part), newId: () => "new", newTail: () => "x" });
  assert.ok(entry !== undefined);
  assert.equal(entry.slotId, part);
  return [...points.map((point) => ({ rank: point.content.rank, title: point.content.title })), entry].sort((one, other) => (one.rank < other.rank ? -1 : 1)).map((point) => point.title);
}

void test("a copied answer fills an empty part and goes below what another one says; its source keeps it", () => {
  const filled = copyAnswer(STORY, "old", "empty");
  assert.equal(filled.slots[1]?.answer, " Juno is late.");
  const joined = copyAnswer(STORY, "old", "full");
  assert.equal(joined.slots[2]?.answer, "The boat leaves.\n\n Juno is late.");
  for (const story of [filled, joined]) assert.equal(story.slots[0]?.answer, " Juno is late.");
});

void test("copying nothing, to nowhere or onto itself changes nothing", () => {
  assert.equal(copyAnswer(STORY, "empty", "full"), STORY);
  assert.equal(copyAnswer(STORY, "old", "gone"), STORY);
  assert.equal(copyAnswer(STORY, "gone", "full"), STORY);
  assert.equal(copyAnswer(STORY, "old", "old"), STORY);
});

void test("a moment of a part goes after the part's last one", () => {
  assert.deepEqual(written([moment("B", "a"), moment("D", "b"), moment("F", "b"), moment("H", "c")], "b"), ["Moment B", "Moment D", "Moment F", "New", "Moment H"]);
});

void test("a part without moments gets its first one between the parts around it", () => {
  assert.deepEqual(written([moment("B", "a"), moment("H", "c")], "b"), ["Moment B", "New", "Moment H"]);
  assert.deepEqual(written([moment("B", ""), moment("H", "c")], "b"), ["Moment B", "New", "Moment H"]);
  assert.deepEqual(written([moment("H", "c")], "a"), ["New", "Moment H"]);
  assert.deepEqual(written([moment("H", "")], "a"), ["Moment H", "New"]);
  assert.deepEqual(written([], "a"), ["New"]);
});
