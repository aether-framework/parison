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
 * Tests of the review order of a map's suggestions: changes of the map first, then oldest first and by layer, stepping
 * round the end, the item that takes a decided one's place, runs by tool call, and what a decision is summed up as.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { cellsSuggestionFixture, documentSuggestionFixture, objectSuggestionFixture, staleFixture } from "@parison/module-sdk/testing";
import type { Suggestion } from "@parison/module-sdk";

import { mapGhostsOf } from "./ghosts.ts";
import { proposesCell, reviewItemsOf, runsOf, stepFrom, successorOf, summaryOf } from "./review.ts";
import type { ReviewItem } from "./review.ts";

/** The map. */
const DOCUMENT = "00000000-0000-4000-8000-00000000d001";

/** The layers, topmost first. */
const ORDER = ["roof", "ground"];

/**
 * Makes an open cell suggestion.
 *
 * @param id - its id
 * @param layer - its layer
 * @param created - when it was proposed
 * @param callId - its tool call
 * @param chunkX - its chunk's column
 * @returns the suggestion
 */
function cells(id: string, layer: string, created: string, callId = `call-${id}`, chunkX = 0): Suggestion {
  return cellsSuggestionFixture({ layer, chunkX, chunkY: 0 }, [{ x: 1, y: 2, base: 0, value: 5 }], { id, callId, created });
}

/**
 * Returns the items of suggestions.
 *
 * @param suggestions - the suggestions
 * @returns the items
 */
function items(suggestions: readonly Suggestion[]): ReviewItem[] {
  return reviewItemsOf(mapGhostsOf(suggestions, DOCUMENT), suggestions, DOCUMENT, ORDER);
}

describe("the review of a map's suggestions", () => {
  test("lists changes of the map first, then the oldest first, at the same time the topmost layer first", () => {
    const list = items([
      cells("late", "ground", "2026-12-05T12:00:00Z"),
      cells("early-ground", "ground", "2026-12-05T10:00:00Z", "same"),
      cells("early-roof", "roof", "2026-12-05T10:00:00Z", "same"),
      objectSuggestionFixture({ layer: "ground", id: "o1" }, "objects.move", { x: 1, y: 2 }, { x: 0, y: 0 }, { id: "obj", created: "2026-12-05T11:00:00Z" }),
      documentSuggestionFixture("Harbor", 3, { id: "doc", created: "2026-12-05T13:00:00Z" }),
    ]);
    assert.deepEqual(
      list.map((item) => item.ids[0]),
      ["doc", "early-roof", "early-ground", "obj", "late"],
    );
    assert.deepEqual(list.map((item) => item.kind), ["document", "cells", "cells", "object", "cells"]);
  });

  test("makes one item of the chunks of one call on one layer, and keeps its outdated chunks apart", () => {
    const list = items([cells("a", "ground", "2026-12-05T10:00:00Z", "run", 0), cells("b", "ground", "2026-12-05T10:00:01Z", "run", 1), staleFixture(cells("c", "ground", "2026-12-05T10:00:02Z", "run", 2))]);
    assert.deepEqual(list.map((item) => [item.status, item.ids]), [["OPEN", ["a", "b"]], ["STALE", ["c"]]]);
    const first = list[0];
    assert.ok(first?.kind === "cells");
    assert.equal(proposesCell(first, { x: 33, y: 2 }), true);
    assert.equal(proposesCell(first, { x: 2, y: 2 }), false);
    const runs = runsOf(list);
    assert.equal(runs.length, 1);
    assert.equal(runs[0]?.open, 1);
  });

  test("steps round the end both ways, and starts at either end", () => {
    const list = items([cells("a", "ground", "2026-12-05T10:00:00Z"), cells("b", "ground", "2026-12-05T11:00:00Z"), cells("c", "ground", "2026-12-05T12:00:00Z")]);
    const keys = list.map((item) => item.key);
    assert.equal(stepFrom(list, null, 1), keys[0]);
    assert.equal(stepFrom(list, null, -1), keys[2]);
    assert.equal(stepFrom(list, keys[2] ?? null, 1), keys[0]);
    assert.equal(stepFrom(list, keys[0] ?? null, -1), keys[2]);
    assert.equal(stepFrom(list, "gone", 1), keys[0]);
    assert.equal(stepFrom([], null, 1), null);
  });

  test("goes on with the item that took a decided one's place, or the last when it was the last", () => {
    const all = [cells("a", "ground", "2026-12-05T10:00:00Z"), cells("b", "ground", "2026-12-05T11:00:00Z"), cells("c", "ground", "2026-12-05T12:00:00Z")];
    const before = items(all);
    const keys = before.map((item) => item.key);
    assert.equal(successorOf(before, items([all[0] as Suggestion, all[2] as Suggestion]), keys[1] as string), keys[2]);
    assert.equal(successorOf(before, items([all[0] as Suggestion, all[1] as Suggestion]), keys[2] as string), keys[1]);
    assert.equal(successorOf(before, items([]), keys[0] as string), null);
    assert.equal(successorOf(before, before, keys[1] as string), keys[1]);
    // Accepting a run takes the items after it as well: the next one left is shown.
    assert.equal(successorOf(before, items([all[0] as Suggestion]), keys[1] as string), keys[0]);
  });

  test("sums up a decision: applied, turned outdated, and each refusal once", () => {
    assert.deepEqual(
      summaryOf([
        { status: "accepted", version: 4 },
        { status: "accepted", version: 5 },
        { status: "stale" },
        { status: "refused", reason: "Not yours" },
        { status: "refused", reason: "Not yours" },
      ]),
      { accepted: 2, stale: 1, refused: ["Not yours"] },
    );
  });
});
