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
 * Tests of putting one place of a tree back as another version has it.
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { placeAsIn } from "./layersBack.ts";

/** Two things whose steps count from 1 each, so an id names one step of each thing. */
const THINGS = {
  things: [
    { id: "one", steps: [{ id: 1, text: "x" }, { id: 2, text: "y" }] },
    { id: "two", steps: [{ id: 1, text: "z" }] },
  ],
};

/** The place of the first step of the first thing. */
const FIRST = ["things", { id: "one" }, "steps", { id: 1 }] as const;

/**
 * Takes the changed element, for a tree in which nothing is merged.
 *
 * @param _base - the version it started from
 * @param mine - the changed element
 * @returns the changed element
 */
const changed = (_base: unknown, mine: unknown): unknown => mine;

describe("placeAsIn", () => {
  test("puts a removed element back in its own list, and leaves the one with the same id in another list", () => {
    const removed = { things: [{ id: "one", steps: [{ id: 2, text: "y" }] }, THINGS.things[1]] };
    assert.deepEqual(placeAsIn(THINGS, removed, FIRST, changed), THINGS);
  });

  test("takes an added element away, and leaves the one with the same id in another list", () => {
    const removed = { things: [{ id: "one", steps: [{ id: 2, text: "y" }] }, THINGS.things[1]] };
    assert.deepEqual(placeAsIn(removed, THINGS, FIRST, changed), removed);
  });

  test("moves an element that lies elsewhere back to its place", () => {
    const before = { layers: [{ id: "a", layers: [{ id: "c" }] }, { id: "b", layers: [] }] };
    const moved = { layers: [{ id: "a", layers: [] }, { id: "b", layers: [{ id: "c" }] }] };
    assert.deepEqual(placeAsIn(before, moved, ["layers", { id: "a" }, "layers", { id: "c" }], changed), before);
  });
});
