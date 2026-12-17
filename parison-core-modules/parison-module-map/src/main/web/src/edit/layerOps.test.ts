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
 * Tests of the layer tree's changes on the stored head: places as Tiled's raise and lower find them, moves into and
 * out of groups, new layers with every member the server requires, copies without the original's file form, and a
 * whole session of changes on the golden map, whose result the server's tests write as the TMX file Tiled writes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import { allLayers, copyLayer, copyParts, findLayer, insertLayer, loweredPlace, moveLayer, newLayer, nextTmxId, raisedPlace, removeLayer, restoreLayer, setLayerFields } from "./layerOps.ts";
import type { NewLayerKind } from "./layerOps.ts";

/** The folder of the shared fixtures. */
const RESOURCES = new URL("../../../../test/resources/", import.meta.url);

/**
 * Reads a JSON resource.
 *
 * @param name - the path under the resources
 * @returns the parsed JSON
 */
function json(name: string): unknown {
  return JSON.parse(readFileSync(new URL(name, RESOURCES), "utf8"));
}

/**
 * Returns a head's layers as `name` lines, the topmost first as the panel shows them, indented by depth.
 *
 * @param head - the head
 * @returns the lines
 */
function tree(head: unknown): string[] {
  const out: string[] = [];
  const walk = (layers: readonly unknown[], depth: number): void => {
    for (const layer of [...layers].reverse() as Record<string, unknown>[]) {
      out.push(`${"  ".repeat(depth)}${String(layer["name"])}`);
      walk((layer["layers"] as unknown[] | undefined) ?? [], depth + 1);
    }
  };
  walk(((head as Record<string, unknown>)["layers"] as unknown[] | undefined) ?? [], 0);
  return out;
}

/**
 * Returns the id of a layer by name.
 *
 * @param head - the head
 * @param name - the name
 * @returns the id
 */
function idOf(head: unknown, name: string): string {
  const found = allLayers(head).find((entry) => entry.layer["name"] === name);
  assert.ok(found !== undefined, `a layer ${name}`);
  return String(found.layer["id"]);
}

/**
 * Applies a change that must succeed.
 *
 * @param next - the result of the change
 * @returns the new head
 */
function done(next: unknown): unknown {
  assert.ok(next !== null, "the change applies");
  return next;
}

/** A small head: a group with a tile layer, an image layer, and two object layers. */
const HEAD = {
  width: 4,
  height: 3,
  nextLayerId: 5,
  layers: [
    { id: "g", tmxId: 1, kind: "GROUP", name: "Terrain", layers: [{ id: "t", tmxId: 2, kind: "TILES", name: "Ground", layers: [] }] },
    { id: "o", tmxId: 3, kind: "OBJECTS", name: "Places", layers: [] },
    { id: "i", tmxId: 4, kind: "IMAGE", name: "Sky", layers: [] },
  ],
};

describe("the layer tree's changes", () => {
  test("raising walks up a list, into the group above at its bottom, and out of the top of a group", () => {
    let head: unknown = HEAD;
    assert.deepEqual(raisedPlace(head, "t"), { parent: null, index: 1 }, "out of the group, right above it");
    head = done(moveLayer(head, "t", raisedPlace(head, "t") ?? { parent: null, index: 0 }));
    assert.deepEqual(tree(head), ["Sky", "Places", "Ground", "Terrain"]);
    assert.deepEqual(loweredPlace(head, "t"), { parent: "g", index: 0 }, "into the group below, at its top");
    assert.equal(raisedPlace(head, "i"), null, "the topmost layer goes nowhere");
    assert.equal(loweredPlace(HEAD, "g"), null, "the bottommost layer goes nowhere");
  });

  test("a move never puts a group into itself or what it holds, and removing leaves no hole", () => {
    assert.equal(moveLayer(HEAD, "g", { parent: "g", index: 0 }), null);
    const removed = removeLayer(HEAD, "t");
    assert.ok(removed !== null);
    assert.deepEqual((findLayer(removed.head, "g")?.layer["layers"] as unknown[]).length, 0);
    assert.deepEqual(removed.removed.place, { parent: "g", index: 0 });
  });

  test("a new layer carries every member the server's codec requires, is as large as the map when it holds tiles, and counts the next id on", () => {
    for (const kind of ["TILES", "OBJECTS", "IMAGE", "GROUP"] as NewLayerKind[]) {
      const layer = newLayer(HEAD, kind, "n", nextTmxId(HEAD), "New");
      for (const member of ["id", "tmxId", "kind", "name", "className", "width", "height", "visible", "locked", "opacity", "offsetX", "offsetY", "parallaxX", "parallaxY", "repeatX", "repeatY"]) {
        assert.ok(member in layer, `${kind} has ${member}`);
      }
      assert.equal(layer["width"], kind === "TILES" ? 4 : 0);
    }
    const head = done(insertLayer(HEAD, newLayer(HEAD, "TILES", "n", 5, "New"), { parent: null, index: 9 }));
    assert.equal((head as Record<string, unknown>)["nextLayerId"], 6);
    assert.equal(insertLayer(head, newLayer(HEAD, "TILES", "n", 6, "Again"), { parent: null, index: 0 }), null, "an id is never taken twice");
  });

  test("the next Tiled id passes every id in use, for a head that did not count them", () => {
    assert.equal(nextTmxId({ nextLayerId: 2, layers: [{ id: "x", tmxId: 7, layers: [] }] }), 8);
    assert.equal(nextTmxId({ layers: [] }), 1);
  });

  test("a copy has new ids, the name it is given, none of the original's file form, and its cells written anew", () => {
    const original = { id: "t", tmxId: 2, kind: "TILES", name: "Ground", form: { order: ["id"] }, data: { encoding: "base64", compression: "zlib", chunks: [{ x: 0 }], kept: [{ at: "" }], form: {} }, layers: [] };
    let counter = 0;
    const copy = copyLayer(original, () => `c${String(++counter)}`, 9, "Ground copy");
    assert.deepEqual(copy.layer, { id: "c1", tmxId: 9, kind: "TILES", name: "Ground copy", data: { encoding: "base64", chunks: [], kept: [], compression: "zlib" }, layers: [] });
    assert.deepEqual([...copy.mapping], [["t", "c1"]]);
    assert.equal(copy.nextTmxId, 10);
  });

  test("copied objects get new stable ids and Tiled ids in drawing order, past the map's next id and past their own", () => {
    let counter = 0;
    const copied = copyParts(
      new Map<string, unknown>([
        ["objects/o/0,0", { b: { tmxId: 3, name: "B", order: "00001" }, a: { tmxId: 9, name: "A", order: "00000" } }],
        ["tiles/t/0,0", { cells: "x" }],
        ["tiles/other/0,0", { cells: "y" }],
      ]),
      new Map([["o", "O"], ["t", "T"]]),
      4,
      () => `n${String(++counter)}`,
    );
    assert.deepEqual(Object.fromEntries(copied.parts), { "objects/O/0,0": { n1: { tmxId: 10, name: "A", order: "00000" }, n2: { tmxId: 11, name: "B", order: "00001" } }, "tiles/T/0,0": { cells: "x" } });
    assert.equal(copied.nextObjectId, 12);
  });
});

/** The stable ids the session below gives, in order. */
const IDS = ["019a0000-0000-7000-8000-000000000101", "019a0000-0000-7000-8000-000000000102", "019a0000-0000-7000-8000-000000000103", "019a0000-0000-7000-8000-000000000104", "019a0000-0000-7000-8000-000000000105"];

/**
 * Plays a session of layer changes on the golden map as a Tiled user makes them: three new layers and a group, a
 * rename, settings, moves into a group and within one, a duplicate with its objects, and a deletion.
 *
 * @returns the stored map after it
 */
export function layerSession(): { readonly head: unknown; readonly parts: Record<string, unknown> } {
  const golden = json("golden/map-v1.json") as { readonly head: unknown; readonly parts: Record<string, unknown> };
  const ids = [...IDS];
  const take = (): string => ids.shift() ?? "";
  let head = golden.head;
  const add = (kind: NewLayerKind, name: string, above: string | null): void => {
    const found = above === null ? null : findLayer(head, above);
    const place = found === null ? { parent: null, index: Number.MAX_SAFE_INTEGER } : { parent: found.place.parent, index: found.place.index + 1 };
    head = done(insertLayer(head, newLayer(head, kind, take(), nextTmxId(head), name), place));
  };
  add("TILES", "Tile Layer 2", idOf(head, "Floor"));
  add("OBJECTS", "Object Layer 3", null);
  add("IMAGE", "Image Layer 2", null);
  add("GROUP", "Group 2", null);
  head = done(setLayerFields(head, idOf(head, "Tile Layer 2"), { name: "Details" }));
  head = done(setLayerFields(head, idOf(head, "Details"), { opacity: 0.5, offsetX: 8, tintColor: "#ff0000", visible: false, locked: true }));
  head = done(moveLayer(head, idOf(head, "Empty"), { parent: idOf(head, "Group 2"), index: 0 }));
  head = done(moveLayer(head, idOf(head, "Floor"), raisedPlace(head, idOf(head, "Floor")) ?? { parent: null, index: 0 }));
  const things = findLayer(head, idOf(head, "Things"));
  assert.ok(things !== null);
  const copy = copyLayer(things.layer, take, nextTmxId(head), "Things copy");
  head = done(insertLayer(head, copy.layer, { parent: things.place.parent, index: things.place.index + 1 }));
  let counter = 0x200;
  const copied = copyParts(new Map(Object.entries(golden.parts)), copy.mapping, (head as Record<string, number>)["nextObjectId"] ?? 1, () => `019a0000-0000-7000-8000-000000000${(counter++).toString(16)}`);
  head = { ...(head as Record<string, unknown>), nextObjectId: copied.nextObjectId };
  head = done(removeLayer(head, idOf(head, "Object Layer 3"))?.head ?? null);
  return { head, parts: { ...golden.parts, ...Object.fromEntries(copied.parts) } };
}

describe("a session of layer changes on the golden map", () => {
  test("ends in the stored map the server's tests write as Tiled writes the file", () => {
    const after = layerSession();
    assert.deepEqual(tree(after.head), ["Group 2", "  Empty", "Image Layer 2", "Things copy", "Things", "Ground", "  Sky", "  Floor", "  Details"]);
    assert.deepEqual(after, json("edited/layers.after.json"));
  });
});

/**
 * Returns a small layer.
 *
 * @param id - the id, which is the name as well
 * @param layers - a group's layers
 * @returns the layer
 */
function small(id: string, layers?: readonly Record<string, unknown>[]): Record<string, unknown> {
  return layers === undefined ? { id, name: id, kind: "OBJECTS" } : { id, name: id, kind: "GROUP", layers };
}

describe("bringing a removed layer back", () => {
  const group = small("group", [small("a"), small("b"), small("inner", [small("c"), small("d")])]);

  test("a missing group comes back whole, at its place", () => {
    const back = restoreLayer({ layers: [small("x"), small("y")] }, group, { parent: null, index: 1 });
    assert.deepEqual(tree(back?.head), ["y", "group", "  inner", "    d", "    c", "  b", "  a", "x"]);
    assert.deepEqual([...(back?.restored ?? [])].sort(), ["a", "b", "c", "d", "group", "inner"]);
    assert.deepEqual(back?.layer, group);
  });

  test("a group that is back with a part of what it held gets the rest, in order", () => {
    const back = restoreLayer({ layers: [small("group", [small("inner", [small("c")])])] }, group, { parent: null, index: 0 });
    assert.deepEqual([...(back?.restored ?? [])].sort(), ["a", "b", "d"]);
    assert.deepEqual(allLayers(back?.head).map((entry) => entry.layer["id"]).sort(), ["a", "b", "c", "d", "group", "inner"]);
    assert.equal(findLayer(back?.head, "a")?.place.parent, "group");
    assert.deepEqual(findLayer(back?.head, "d")?.place, { parent: "inner", index: 1 });
    assert.deepEqual(findLayer(back?.head, "b")?.place.index, (findLayer(back?.head, "a")?.place.index ?? 0) + 1);
  });

  test("an inner layer someone moved out stays where it is, as it is now", () => {
    const moved = { ...small("b"), name: "renamed" };
    const back = restoreLayer({ layers: [moved] }, group, { parent: null, index: 1 });
    assert.deepEqual(tree(back?.head), ["group", "  inner", "    d", "    c", "  a", "renamed"]);
    assert.equal(allLayers(back?.head).filter((entry) => entry.layer["id"] === "b").length, 1);
  });

  test("nothing comes back twice", () => {
    assert.equal(restoreLayer({ layers: [group] }, group, { parent: null, index: 0 }), null);
    assert.equal(restoreLayer({ layers: [small("a")] }, small("a"), { parent: null, index: 0 }), null);
  });
});
