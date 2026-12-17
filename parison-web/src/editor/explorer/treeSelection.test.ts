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
 * Tests of the explorer's selection worked out without React: one row, toggling, ranges in the order shown, all,
 * pruning what is gone, and leaving out what a selected folder holds.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { clickIntent, isSelectable, NO_SELECTION, pruneSelection, selectAll, selectOnly, selectRange, toggleKey, topmost } from "./treeSelection.ts";

/** The rows shown, in order: a folder with a document, the quiet line, a document, a file. */
const ORDER = ["f:son", "d:cave", "o:f-son", "d:grove", "k:readme"];

describe("the selection", () => {
  it("selects folders, documents and files, not the rows that group or count", () => {
    assert.deepEqual(ORDER.map(isSelectable), [true, true, false, true, true]);
    assert.equal(selectOnly("o:f-son"), NO_SELECTION);
    assert.equal(selectOnly("m:acme.tilemap").keys.size, 0);
  });

  it("selects one row alone and makes it the anchor", () => {
    const selection = selectOnly("d:cave");
    assert.deepEqual([...selection.keys], ["d:cave"]);
    assert.equal(selection.anchor, "d:cave");
  });

  it("toggles a row in and out, moving the anchor to it", () => {
    const two = toggleKey(selectOnly("d:cave"), "k:readme");
    assert.deepEqual([...two.keys].sort(), ["d:cave", "k:readme"]);
    assert.equal(two.anchor, "k:readme");
    const one = toggleKey(two, "d:cave");
    assert.deepEqual([...one.keys], ["k:readme"]);
    assert.equal(one.anchor, "d:cave");
    assert.equal(toggleKey(one, "o:f-son"), one);
  });

  it("selects a range in the order shown, either way, skipping rows that cannot be selected", () => {
    const down = selectRange(selectOnly("d:cave"), "k:readme", ORDER);
    assert.deepEqual([...down.keys], ["d:cave", "d:grove", "k:readme"]);
    assert.equal(down.anchor, "d:cave");
    const up = selectRange(down, "f:son", ORDER);
    assert.deepEqual([...up.keys], ["f:son", "d:cave"]);
    assert.equal(up.anchor, "d:cave");
  });

  it("starts a range at the row itself without an anchor shown", () => {
    assert.deepEqual([...selectRange(NO_SELECTION, "d:grove", ORDER).keys], ["d:grove"]);
    assert.deepEqual([...selectRange({ keys: new Set(), anchor: "d:gone" }, "d:grove", ORDER).keys], ["d:grove"]);
    const unknown = selectOnly("d:cave");
    assert.equal(selectRange(unknown, "d:elsewhere", ORDER), unknown);
  });

  it("selects every row shown that can be selected, keeping the person's row as the anchor", () => {
    const all = selectAll(ORDER, "d:grove");
    assert.deepEqual([...all.keys], ["f:son", "d:cave", "d:grove", "k:readme"]);
    assert.equal(all.anchor, "d:grove");
    assert.equal(selectAll(ORDER, "o:f-son").anchor, "f:son");
    assert.equal(selectAll([], null).keys.size, 0);
  });

  it("forgets rows that are gone and keeps the same selection when nothing is", () => {
    const selection = selectRange(selectOnly("d:cave"), "k:readme", ORDER);
    assert.equal(pruneSelection(selection, new Set(ORDER)), selection);
    const pruned = pruneSelection(selection, new Set(["d:grove", "k:readme"]));
    assert.deepEqual([...pruned.keys], ["d:grove", "k:readme"]);
    assert.equal(pruned.anchor, null);
  });

  it("leaves out what a selected folder holds, at any depth", () => {
    const above: Record<string, string[]> = { "d:cave": ["f:caves", "f:son"], "f:caves": ["f:son"] };
    assert.deepEqual(topmost(["d:cave", "f:son", "d:grove"], (key) => above[key] ?? []), ["f:son", "d:grove"]);
    assert.deepEqual(topmost(["d:cave", "f:caves"], (key) => above[key] ?? []), ["f:caves"]);
  });

  it("reads a click with Shift as a range, with Ctrl or Command as a toggle, else as one row", () => {
    assert.equal(clickIntent({ shiftKey: true, ctrlKey: true, metaKey: false }), "range");
    assert.equal(clickIntent({ shiftKey: false, ctrlKey: true, metaKey: false }), "toggle");
    assert.equal(clickIntent({ shiftKey: false, ctrlKey: false, metaKey: true }), "toggle");
    assert.equal(clickIntent({ shiftKey: false, ctrlKey: false, metaKey: false }), "only");
  });
});
