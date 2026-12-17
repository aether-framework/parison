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
 * Tests of the fake's live operations on parts: whom its acknowledgment names as the writer of a cell.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { LiveJson } from "../contracts/live.ts";
import { applyFakePartOp, type FakeWriters } from "./fakeParts.ts";

test("tells a cell an undo put back apart from one nobody knows, as the server does", () => {
  const writers: FakeWriters = new Map();
  const parts: Record<string, unknown> = {};
  /**
   * Applies a `grid.set` on the ground and keeps its parts.
   *
   * @param username - who paints
   * @param data - the stroke, its cells and what it asks
   * @returns what only the sender is told
   */
  const paint = (username: string, data: Readonly<Record<string, LiveJson>>): LiveJson | undefined => {
    const outcome = applyFakePartOp(parts, "grid.set", { part: "tiles", layer: "ground", ...data }, { id: username, username, displayName: username }, writers);
    assert.ok("parts" in outcome);
    outcome.parts.forEach((content, key) => {
      parts[key] = content;
    });
    return outcome.echo;
  };
  paint("bea", { stroke: "b1", cells: [1, 1, 5] });
  paint("bea", { stroke: "b2", cells: [1, 1, 7, 4, 1, 7] });
  paint("ada", { stroke: "a1", cells: [2, 1, 5] });
  paint("bea", { stroke: "u1", undoes: "b2", cells: [1, 1, 5], expect: [7] });
  const echo = paint("ada", { stroke: "a2", own: ["a1"], cells: [1, 1, 5, 2, 1, 6, 3, 1, 5, 4, 1, 5] }) as { readonly own: LiveJson };
  assert.deepEqual(echo.own, [1, 1, -1, 2, 1, 1, 3, 1, 0], "put back, Ada's own, nobody known, and nothing for Bea's");
});

test("gives a cell whose upper stroke is undone back to the stroke beneath, as the server does", () => {
  const writers: FakeWriters = new Map();
  const parts: Record<string, unknown> = {};
  const paint = (username: string, data: Readonly<Record<string, LiveJson>>): unknown => {
    const outcome = applyFakePartOp(parts, "grid.set", { part: "tiles", layer: "ground", ...data }, { id: username, username, displayName: username }, writers);
    assert.ok("parts" in outcome);
    outcome.parts.forEach((content, key) => {
      parts[key] = content;
    });
    return (outcome.echo as { readonly kept?: unknown }).kept;
  };
  paint("ada", { stroke: "a1", cells: [1, 1, 5, 2, 1, 5] });
  paint("bea", { stroke: "b1", cells: [1, 1, 5] });
  paint("ada", { stroke: "a2", cells: [1, 1, 7, 2, 1, 7] });
  paint("ada", { stroke: "u2", undoes: "a2", cells: [1, 1, 5, 2, 1, 5], expect: [7, 7] });
  assert.deepEqual(paint("ada", { stroke: "u1", undoes: "a1", cells: [1, 1, 0, 2, 1, 0], expect: [5, -6] }), [1, 1], "Bea's equal tile stays, Ada's own goes");
  assert.deepEqual(paint("ada", { stroke: "a3", cells: [] }), undefined, "nothing to write is fine");
  // a5 was taken back before a6 went out, so it does not lie beneath a6.
  paint("ada", { stroke: "a4", cells: [4, 1, 5] });
  paint("ada", { stroke: "a5", cells: [4, 1, 5] });
  paint("ada", { stroke: "a6", own: ["a5"], cells: [4, 1, 5] });
  paint("ada", { stroke: "u6", undoes: "a6", cells: [4, 1, 5], expect: [5] });
  assert.deepEqual(paint("ada", { stroke: "u4", undoes: "a4", cells: [4, 1, 0], expect: [-6] }), undefined, "the cell is a4's again");
});

test("late painting leaves what somebody else changed since its painter saw it, as the server does", () => {
  const writers: FakeWriters = new Map();
  const parts: Record<string, unknown> = {};
  const person = (username: string) => ({ id: username, username, displayName: username });
  let version = 0;
  const apply = (username: string, kind: string, data: Readonly<Record<string, LiveJson>>, late = false) => {
    const outcome = applyFakePartOp(parts, kind, { part: "tiles", layer: "ground", stroke: `s${String(version)}`, ...data }, person(username), writers, ++version, late);
    assert.ok("parts" in outcome);
    outcome.parts.forEach((content, key) => {
      parts[key] = content;
    });
    return { echo: outcome.echo as { readonly covered?: unknown }, data: outcome.data as { readonly cells?: unknown; readonly except?: unknown; readonly seen?: unknown } };
  };
  apply("ada", "grid.set", { cells: [0, 0, 1] });
  apply("bea", "grid.set", { cells: [1, 0, 2, 2, 0, 2] });
  const late = apply("ada", "grid.set", { seen: 1, cells: [0, 0, 5, 1, 0, 5, 2, 0, 5, 3, 0, 5] }, true);
  assert.deepEqual([late.echo.covered, late.data.cells, late.data.seen], [[1, 0, 2], [0, 0, 5, 3, 0, 5], undefined]);
  const erased = apply("ada", "grid.clear", { seen: 1, x: 0, y: 0, width: 4, height: 1 }, true);
  assert.deepEqual([erased.echo.covered, erased.data.except], [[1, 0, 2], [1, 0, 2]]);
  assert.equal(apply("ada", "grid.set", { seen: 2, cells: [1, 0, 5] }, true).echo.covered, undefined, "seen before, so meant");
  assert.equal(apply("bea", "grid.set", { seen: 0, cells: [1, 0, 6] }).echo.covered, undefined, "somebody online paints as ever");
});
