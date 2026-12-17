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
 * Tests of the tileset edits, against the edited tilesets the server's tests write as TSX files too.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import {
  addWangColor,
  addWangSet,
  patternsOf,
  payloadOf,
  removeWangColor,
  removeWangSet,
  setAnimation,
  setCollision,
  setPayload,
  setProbability,
  setTileClass,
  setTileProperties,
  setWangId,
  setWangSetType,
  storedTile,
  updateWangColor,
  updateWangSet,
  wangIdOf,
  withTile,
} from "./edits.ts";
import type { Raw, WangSetType } from "./edits.ts";

/** The folder of the edited tilesets, shared with the server's tests. */
const EDITED = new URL("../../../../test/resources/edited/", import.meta.url);

/** One edit of a case, as `cases.json` names it. */
type Edit = Readonly<Record<string, unknown>> & { readonly op: string };

/**
 * Applies one edit of a case.
 *
 * @param content - the stored tileset
 * @param edit - the edit
 * @returns the next content
 */
function apply(content: Raw, edit: Edit): Raw {
  const tile = Number(edit.tile);
  switch (edit.op) {
    case "setAnimation":
      return setAnimation(content, tile, edit.frames as { tileId: number; duration: number }[]);
    case "setTileClass":
      return setTileClass(content, tile, String(edit.className));
    case "setProbability":
      return setProbability(content, tile, Number(edit.probability));
    case "setTileProperties":
      return setTileProperties(content, tile, edit.properties as unknown[]);
    case "addWangSet":
      return addWangSet(content, String(edit.name), edit.type as WangSetType);
    case "addWangColor":
      return addWangColor(content, Number(edit.set), String(edit.name), String(edit.color));
    case "setWangId":
      return setWangId(content, Number(edit.set), tile, edit.ids as number[]);
    case "removeWangColor":
      return removeWangColor(content, Number(edit.set), Number(edit.color));
    case "setCollision":
      return setCollision(content, tile, edit.objects as Raw[], () => String(edit.layerId));
    case "resizeFirstCollision": {
      const objects = ((storedTile(content, tile)?.collision as Raw | undefined)?.objects ?? []) as Raw[];
      return setCollision(content, tile, objects.map((entry, index) => (index === 0 ? { ...entry, width: Number(edit.width) } : entry)), () => "unused");
    }
    default:
      throw new Error(`unknown edit ${edit.op}`);
  }
}

/**
 * Reads a JSON file of the shared folder.
 *
 * @param name - the file name
 * @returns the parsed JSON
 */
function json(name: string): unknown {
  return JSON.parse(readFileSync(new URL(name, EDITED), "utf8"));
}

/** A small stored tileset of a sheet. */
const SHEET: Raw = { name: "Meadow", tileCount: 16, columns: 4, tiles: [{ id: 3, type: "Rock", probability: 1, properties: [], animation: [] }], wangSets: [] };

describe("edits of a tileset", () => {
  for (const entry of json("cases.json") as { readonly name: string; readonly edits: readonly Edit[] }[]) {
    test(`edits ${entry.name} into the content the server writes as Tiled would`, () => {
      let content = json(`${entry.name}.before.json`) as Raw;
      for (const edit of entry.edits) {
        content = apply(content, edit);
      }
      assert.deepEqual(content, json(`${entry.name}.after.json`));
    });
  }

  test("keeps tiles in the order of their ids and leaves out a tile that carries nothing any more", () => {
    const classed = setTileClass(SHEET, 1, "Grass");
    assert.deepEqual(
      (classed.tiles as Raw[]).map((tile) => tile.id),
      [1, 3],
    );
    const plain = setTileClass(classed, 3, "");
    assert.deepEqual(
      (plain.tiles as Raw[]).map((tile) => tile.id),
      [1],
    );
    assert.equal(setTileClass(SHEET, 7, ""), SHEET, "a tile that would carry nothing is not created");
    assert.equal(setTileClass(SHEET, 3, "Rock"), SHEET, "an unchanged value records nothing");
  });

  test("keeps every field it does not know, and a frame's own fields while the frame is unchanged", () => {
    const stored: Raw = { ...SHEET, tiles: [{ id: 2, type: "", probability: 1, properties: [], animation: [{ tileId: 2, duration: 100, form: { kept: 1 } }], form: { order: ["id"] } }] };
    const next = setAnimation(stored, 2, [
      { tileId: 2, duration: 100 },
      { tileId: 3, duration: 50 },
    ]);
    const tile = storedTile(next, 2);
    assert.deepEqual(tile?.form, { order: ["id"] });
    assert.deepEqual(tile?.animation, [{ tileId: 2, duration: 100, form: { kept: 1 } }, { tileId: 3, duration: 50 }]);
    assert.throws(() => setAnimation(stored, 2, [{ tileId: -1, duration: 5 }]), RangeError);
    assert.throws(() => setProbability(stored, 2, -0.5), RangeError);
    assert.throws(() => setProbability(stored, 2, Number.NaN), RangeError);
  });

  test("numbers new collision shapes after the group's highest Tiled id and removes an empty group", () => {
    const one = setCollision(SHEET, 3, [{ x: 0, y: 0, width: 4, height: 4 }], () => "layer-1");
    const two = setCollision(one, 3, [...((storedTile(one, 3)?.collision as Raw).objects as Raw[]), { x: 8, y: 8, width: 2, height: 2 }], () => "unused");
    const shapes = (storedTile(two, 3)?.collision as Raw).objects as Raw[];
    assert.deepEqual(
      shapes.map((shape) => shape.tmxId),
      [1, 2],
    );
    assert.equal(((storedTile(two, 3)?.collision as Raw).layer as Raw).id, "layer-1");
    assert.equal(storedTile(setCollision(two, 3, [], () => "unused"), 3)?.collision, undefined);
  });

  test("sets, replaces and removes a contributed payload, and a tile that held only it goes with it", () => {
    const masked = setPayload(SHEET, 5, "core.glazz2d:mask", 1, { kind: "solid", rows: ["#."] });
    assert.deepEqual(payloadOf(masked, 5, "core.glazz2d:mask"), { $payload: "core.glazz2d:mask", version: 1, data: { kind: "solid", rows: ["#."] } });
    assert.equal(setPayload(masked, 5, "core.glazz2d:mask", 1, { kind: "solid", rows: ["#."] }), masked);
    const changed = setPayload(masked, 5, "core.glazz2d:mask", 1, { kind: "solid", rows: [".#"] });
    assert.deepEqual((payloadOf(changed, 5, "core.glazz2d:mask")?.data as Raw).rows, [".#"]);
    assert.equal(storedTile(setPayload(changed, 5, "core.glazz2d:mask", 1, null), 5), undefined);
    assert.throws(() => setPayload(SHEET, 5, "x:y", 0, {}), RangeError);
  });

  test("withTile hands an unchanged tileset back", () => {
    assert.equal(
      withTile(SHEET, 3, (tile) => tile),
      SHEET,
    );
  });
});

describe("terrain sets", () => {
  /** A corner set with two terrains and one marked tile. */
  const corners = setWangId(addWangColor(addWangColor(addWangSet(SHEET, "Paths", "corner"), 0, "Dirt", "#ff0000"), 0, "Sand", "#00ff00"), 0, 4, [0, 1, 0, 2, 0, 1, 0, 1]);

  test("reads, changes and clears a tile's marks, keeping marked tiles in the order of their ids", () => {
    assert.deepEqual(wangIdOf(corners, 0, 4), [0, 1, 0, 2, 0, 1, 0, 1]);
    assert.deepEqual(wangIdOf(corners, 0, 5), [0, 0, 0, 0, 0, 0, 0, 0]);
    const more = setWangId(corners, 0, 1, [0, 1, 0, 1, 0, 1, 0, 1]);
    assert.deepEqual(
      ((more.wangSets as Raw[])[0]?.tiles as Raw[]).map((tile) => tile.tileId),
      [1, 4],
    );
    assert.deepEqual((setWangId(more, 0, 4, [0, 0, 0, 0, 0, 0, 0, 0]).wangSets as Raw[])[0]?.tiles, [{ tileId: 1, wangId: "0,1,0,1,0,1,0,1" }]);
    assert.throws(() => setWangId(corners, 0, 4, [0, 3, 0, 0, 0, 0, 0, 0]), RangeError, "a terrain the set lacks");
    assert.throws(() => setWangId(corners, 0, 4, [0, 1]), RangeError);
  });

  test("a new kind keeps every mark, as Tiled does, so switching back restores the set", () => {
    const edged = setWangId(corners, 0, 6, [1, 1, 0, 0, 0, 0, 0, 0]);
    const asEdges = setWangSetType(edged, 0, "edge");
    assert.deepEqual(wangIdOf(asEdges, 0, 6), [1, 1, 0, 0, 0, 0, 0, 0]);
    assert.deepEqual(wangIdOf(asEdges, 0, 4), [0, 1, 0, 2, 0, 1, 0, 1], "a tile with corners only stays in the set");
    assert.deepEqual(setWangSetType(asEdges, 0, "corner").wangSets, edged.wangSets);
  });

  test("renames sets and terrains, and removes a set", () => {
    const renamed = updateWangColor(updateWangSet(corners, 0, { name: "Roads", tile: 4 }), 0, 2, { name: "Gravel", probability: 0.5 });
    const set = (renamed.wangSets as Raw[])[0] as Raw;
    assert.equal(set.name, "Roads");
    assert.equal(set.tile, 4);
    assert.deepEqual((set.colors as Raw[])[1], { name: "Gravel", className: "", color: "#00ff00", tile: -1, probability: 0.5, properties: [] });
    assert.equal(updateWangColor(corners, 0, 9, { name: "x" }), corners, "a terrain the set lacks changes nothing");
    assert.deepEqual(removeWangSet(corners, 0).wangSets, []);
  });

  test("lists the combinations no tile carries", () => {
    const patterns = patternsOf(corners, 0);
    assert.equal(patterns?.total, 16);
    assert.equal(patterns?.covered, 1);
    assert.equal(patternsOf(setWangId(corners, 0, 4, [0, 1, 0, 2, 0, 1, 0, 0]), 0)?.covered, 0, "a tile with an empty corner covers no combination");
    const full = setWangId(corners, 0, 4, [0, 1, 0, 2, 0, 1, 0, 1]);
    const filled = setWangId(full, 0, 5, [0, 1, 0, 1, 0, 1, 0, 1]);
    const listed = patternsOf(filled, 0);
    assert.equal(listed?.covered, 2);
    assert.equal(listed?.missing.length, 14);
    assert.deepEqual(listed?.missing[0], [0, 1, 0, 1, 0, 1, 0, 2]);
    const few = patternsOf(filled, 0, 3);
    assert.equal(few?.missing.length, 3);
    assert.equal(few?.more, true);
    assert.equal(patternsOf(addWangSet(SHEET, "Empty", "mixed"), 0), null);
  });
});
