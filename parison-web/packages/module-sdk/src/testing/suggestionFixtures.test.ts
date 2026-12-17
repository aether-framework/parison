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
 * Tests of the suggestion fixtures: every fixture is a valid suggestion of its kind.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { CellsSuggestion, Suggestion } from "../contracts/suggestions.ts";
import {
  cellsSuggestionFixture,
  documentSuggestionFixture,
  objectSuggestionFixture,
  pathSuggestionFixture,
  staleFixture,
} from "./suggestionFixtures.ts";

/**
 * Checks the invariants of a cell suggestion: same cells in the same order, chunk-local coordinates, 32-bit values.
 *
 * @param suggestion - the suggestion
 */
function assertCells(suggestion: CellsSuggestion): void {
  assert.equal(suggestion.base.length, suggestion.proposed.length);
  assert.equal(suggestion.base.length % 3, 0);
  assert.ok(suggestion.base.length > 0);
  for (let index = 0; index < suggestion.base.length; index += 3) {
    assert.equal(suggestion.base[index], suggestion.proposed[index]);
    assert.equal(suggestion.base[index + 1], suggestion.proposed[index + 1]);
    for (const coordinate of [suggestion.base[index] ?? -1, suggestion.base[index + 1] ?? -1]) {
      assert.ok(Number.isInteger(coordinate) && coordinate >= 0 && coordinate <= 31);
    }
    for (const value of [suggestion.base[index + 2] ?? -1, suggestion.proposed[index + 2] ?? -1]) {
      assert.ok(Number.isInteger(value) && value >= 0 && value <= 0xffff_ffff);
    }
  }
}

/**
 * Checks that a suggestion's target has the fields of its kind.
 *
 * @param suggestion - the suggestion
 */
function assertTarget(suggestion: Suggestion): void {
  switch (suggestion.kind) {
    case "PATH":
      assert.ok(suggestion.target.path.startsWith("/"));
      break;
    case "OBJECT":
      assert.equal(typeof suggestion.target.id, "string");
      break;
    case "CELLS":
      assertCells(suggestion);
      break;
    case "DOCUMENT":
      assert.ok(["create", "delete", "rename", "move"].includes(suggestion.target.action));
      break;
  }
}

describe("suggestion fixtures", () => {
  test("a cell suggestion lists its cells as base and proposal in the grid.set encoding", () => {
    const ghost = cellsSuggestionFixture({ chunkX: 1, chunkY: -2 }, [
      { x: 0, y: 0, base: 0, value: 7 },
      { x: 31, y: 31, base: 0xffff_ffff, value: 0 },
    ]);
    assert.deepEqual(ghost.target, { part: "tiles", layer: "ground", x: 1, y: -2 });
    assert.deepEqual(ghost.base, [0, 0, 0, 31, 31, 0xffff_ffff]);
    assert.deepEqual(ghost.proposed, [0, 0, 7, 31, 31, 0]);
    assert.equal(ghost.status, "OPEN");
    assertTarget(ghost);
  });

  test("a cell suggestion refuses cells outside the chunk, repeated cells and values beyond 32 bits", () => {
    assert.throws(() => cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, []), RangeError);
    assert.throws(() => cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [{ x: 32, y: 0, base: 0, value: 1 }]),
      RangeError);
    assert.throws(() => cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [{ x: 0, y: -1, base: 0, value: 1 }]),
      RangeError);
    assert.throws(() => cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [
      { x: 1, y: 1, base: 0, value: 1 },
      { x: 1, y: 1, base: 0, value: 2 },
    ]), RangeError);
    assert.throws(() => cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [{ x: 0, y: 0, base: 0, value: 2 ** 32 }]),
      RangeError);
  });

  test("an object suggestion carries the live operation with the object's part, layer and id", () => {
    const created = objectSuggestionFixture({ id: "spawn-1" }, "objects.create", { object: { x: 64, y: 32 } }, null);
    assert.equal(created.base, null);
    assert.deepEqual(created.proposed, {
      kind: "objects.create",
      data: { object: { x: 64, y: 32 }, part: "spawns", layer: "objects", id: "spawn-1" },
    });
    const renamed = objectSuggestionFixture({ id: "spawn-1" }, "objects.update", { changes: { name: "Gate" } },
      { name: "Door" });
    assert.deepEqual(renamed.base, { name: "Door" });
    assertTarget(created);
    assertTarget(renamed);
    assert.throws(() => objectSuggestionFixture({ id: "a" }, "objects.update", {}, null), RangeError);
    assert.throws(() => objectSuggestionFixture({ id: "a" }, "objects.create", {}, {}), RangeError);
  });

  test("a path suggestion leaves out an absent base and an absent proposal", () => {
    const added = pathSuggestionFixture("/entries/{019a}/texts/ja/text", undefined, "こんにちは");
    assert.equal("base" in added, false);
    assert.equal(added.proposed, "こんにちは");
    const removed = pathSuggestionFixture("/entries/{019a}/texts/ja/text", "x", undefined);
    assert.equal("proposed" in removed, false);
    assertTarget(added);
  });

  test("a document suggestion and a stale copy keep every other field", () => {
    const rename = documentSuggestionFixture("Harbor", 4, { reason: "Matches the region's name" });
    assert.deepEqual(rename.base, { version: 4 });
    assert.equal(rename.reason, "Matches the region's name");
    const stale = staleFixture(rename);
    assert.equal(stale.status, "STALE");
    assert.deepEqual({ ...stale, status: "OPEN" }, rename);
    assertTarget(stale);
  });
});
