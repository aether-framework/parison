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
 * Tests of setting and removing places in content (a keyed element set to absent leaves its array) and of merging
 * with elements that moved from one keyed array into another.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { withValueAt } from "./diff.ts";

describe("withValueAt", () => {
  test("removes a keyed element set to absent instead of leaving a hole that is stored as null", () => {
    const head = { layers: [{ id: "a" }, { id: "b", layers: [{ id: "c" }, { id: "d" }] }, { id: "e" }] };
    assert.deepEqual(withValueAt(head, ["layers", { id: "b" }, "layers", { id: "c" }], undefined), { layers: [{ id: "a" }, { id: "b", layers: [{ id: "d" }] }, { id: "e" }] });
    assert.deepEqual(withValueAt(head, ["layers", { id: "e" }], undefined), { layers: [{ id: "a" }, head.layers[1]] });
    assert.deepEqual(head.layers.length, 3, "the content itself is not changed");
  });

  test("keeps position-matched elements in place, and removes properties set to absent", () => {
    assert.deepEqual(withValueAt({ list: [1, 2, 3] }, ["list", 1], 9), { list: [1, 9, 3] });
    assert.deepEqual(withValueAt({ a: 1, b: 2 }, ["a"], undefined), { b: 2 });
  });
});

describe("merge with followMoves", () => {
  test("a layer moved into a group on one side and renamed on the other is merged once, in the group, renamed", async () => {
    const { merge } = await import("./merge.ts");
    const base = { layers: [{ id: "g", layers: [] }, { id: "x", name: "X" }] };
    const mine = { layers: [{ id: "g", layers: [{ id: "x", name: "X" }] }] };
    const theirs = { layers: [{ id: "g", layers: [] }, { id: "x", name: "Renamed" }] };
    const result = merge<unknown>(base, mine, theirs, { prefer: "theirs", removalWins: false, followMoves: true });
    assert.deepEqual(result.value, { layers: [{ id: "g", layers: [{ id: "x", name: "Renamed" }] }] });
    assert.deepEqual(result.conflicts, []);
    const plain = merge<unknown>(base, mine, theirs, { prefer: "theirs", removalWins: false });
    assert.equal(JSON.stringify(plain.value).split('"x"').length - 1, 2, "without following, the layer comes out twice");
  });

  test("a layer moved into a group the same side just made, against a rename, lands in the new group renamed", async () => {
    const { merge } = await import("./merge.ts");
    const base = { layers: [{ id: "x", name: "X" }] };
    const mine = { layers: [{ id: "new", name: "Group", layers: [{ id: "x", name: "X" }] }] };
    const theirs = { layers: [{ id: "x", name: "Renamed" }] };
    const result = merge<unknown>(base, mine, theirs, { prefer: "theirs", removalWins: false, followMoves: true });
    assert.deepEqual(result.value, { layers: [{ id: "new", name: "Group", layers: [{ id: "x", name: "Renamed" }] }] });
  });

  test("two sides moving one layer to different groups keep the preferred side's group and report the order", async () => {
    const { merge } = await import("./merge.ts");
    const base = { layers: [{ id: "a", layers: [] }, { id: "b", layers: [] }, { id: "x" }] };
    const mine = { layers: [{ id: "a", layers: [{ id: "x" }] }, { id: "b", layers: [] }] };
    const theirs = { layers: [{ id: "a", layers: [] }, { id: "b", layers: [{ id: "x" }] }] };
    const result = merge<unknown>(base, mine, theirs, { prefer: "theirs", followMoves: true });
    assert.deepEqual(result.value, { layers: [{ id: "a", layers: [] }, { id: "b", layers: [{ id: "x" }] }] });
    assert.deepEqual(result.conflicts.map((conflict) => conflict.kind), ["order"]);
  });

  test("a deletion against a move into another group is a removal against an edit, not lost and not doubled", async () => {
    const { merge } = await import("./merge.ts");
    const base = { layers: [{ id: "g", layers: [] }, { id: "x", name: "X" }] };
    const mine = { layers: [{ id: "g", layers: [] }] };
    const theirs = { layers: [{ id: "g", layers: [{ id: "x", name: "X2" }] }] };
    const result = merge<unknown>(base, mine, theirs, { prefer: "theirs", removalWins: false, followMoves: true });
    assert.deepEqual(result.value, theirs);
    assert.deepEqual(result.conflicts.map((conflict) => conflict.path), [["layers", { id: "g" }, "layers", { id: "x" }]], "the deletion is held at the layer");
  });
});
