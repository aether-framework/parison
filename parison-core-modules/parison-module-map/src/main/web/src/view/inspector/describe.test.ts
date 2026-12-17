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
 * Tests of which layers show and of the words for a cell, without a browser.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { readHead } from "../../model/head.ts";
import { NO_SETTINGS } from "../../model/scene.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { LayerGrid } from "../content.ts";
import { cellContent, describeCell, shownLayers } from "./describe.ts";

/**
 * Translates into English outside React.
 *
 * @param key - the key
 * @param values - the placeholders' values
 * @returns the text
 */
function english(key: string, values?: Record<string, unknown>): string {
  return messages.translate(key as never, values as never, "en");
}

/** The English strings outside React. */
const t = english as unknown as MapT;

const HEAD = readHead({
  width: 8,
  height: 8,
  tilesets: [{ firstGid: 1, source: "", embedded: { name: "Meadow", tileCount: 4, columns: 2, tiles: [{ id: 1, type: "Grass" }] } }],
  layers: [
    { id: "group", kind: "GROUP", name: "Summer things", variant: { dimension: "season", value: "summer" }, layers: [{ id: "flowers", kind: "TILES", name: "Flowers" }] },
    { id: "hidden", kind: "TILES", name: "Hidden", visible: false },
    { id: "ground", kind: "TILES", name: "" },
  ],
});

/**
 * Returns a layer's cells with one value set.
 *
 * @param x - the column
 * @param y - the row
 * @param value - the value
 * @returns the cells
 */
function gridWith(x: number, y: number, value: number): LayerGrid {
  const cells = new Uint32Array(32 * 32);
  cells[y * 32 + x] = value;
  const grid = new LayerGrid();
  grid.serve({ chunk: (cx, cy) => (cx === 0 && cy === 0 ? cells : null), subscribeChunks: () => () => undefined });
  return grid;
}

describe("which layers show", () => {
  test("a group's variant binds its layers, and hidden layers stay hidden", () => {
    assert.ok(HEAD !== null);
    const summer = shownLayers(HEAD, NO_SETTINGS, new Map([["season", "summer"]]));
    assert.deepEqual([...summer].sort(), ["flowers", "ground", "group"]);
    const winter = shownLayers(HEAD, NO_SETTINGS, new Map([["season", "winter"]]));
    assert.deepEqual([...winter], ["ground"]);
    const shownHere = shownLayers(HEAD, { visible: new Map([["hidden", true], ["group", false]]), opacity: new Map() }, new Map([["season", "summer"]]));
    assert.deepEqual([...shownHere].sort(), ["ground", "hidden"]);
  });
});

describe("the words for a cell", () => {
  test("name the topmost layers first, with tile classes, and say when nothing is there", () => {
    assert.ok(HEAD !== null);
    const grids = new Map([
      ["flowers", gridWith(1, 1, 2)],
      ["ground", gridWith(1, 1, 1)],
    ]);
    const shown = shownLayers(HEAD, NO_SETTINGS, new Map([["season", "summer"]]));
    const content = cellContent(HEAD, new Map(), { x: 1, y: 1 }, (id) => grids.get(id) ?? new LayerGrid(), shown, [], () => undefined);
    assert.equal(describeCell(t, content, { x: 1, y: 1 }, true), "Cell 1, 1. Unnamed layer: Meadow tile 0. Flowers: Grass (Meadow, tile 1).");
    const empty = cellContent(HEAD, new Map(), { x: 5, y: 5 }, (id) => grids.get(id) ?? new LayerGrid(), shown, [], () => undefined);
    assert.equal(describeCell(t, empty, { x: 5, y: 5 }, false), "Cell 5, 5. Nothing painted.");
    assert.equal(describeCell(t, null, null, false), "Outside the map.");
  });
});
