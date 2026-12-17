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
 * Tests of the object tools without a browser: order keys as the server makes them, reordering, the selection,
 * snapping and new objects on every orientation, resizing, turning and vertices, the clipboard, and the gestures of
 * the object session with and without a drag.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { beforeEach, describe, test } from "node:test";

import type { LiveJson } from "@parison/module-sdk";

import { mapObjectOf } from "../../model/objects.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { MapGeometry } from "../../render/orientation.ts";
import type { WorldPoint } from "../../render/geometry.ts";
import type { GridShape } from "../../render/orientation.ts";
import { clearObjectClipboard, copyObjects, objectClipboard, pastedObjects } from "./clipboard.ts";
import { between, keyOnTop, reorder } from "./order.ts";
import { objectMarks } from "../../view/canvas/objectMarks.ts";
import { ObjectSelection } from "./selection.ts";
import type { ObjectRef } from "./selection.ts";
import { NO_OBJECT_MODIFIERS, ObjectSession } from "./session.ts";
import type { ObjectEdit, ObjectPreview, ObjectSessionHost, ObjectWord } from "./session.ts";
import { dragAngle, insertVertex, moveVertex, newObject, objectSpaceOf, removeVertex, resizeChanges, turnChanges } from "./shapes.ts";
import type { ObjectPoint, SnapMode } from "./shapes.ts";

/** An orthogonal map of 16 by 16 pixel cells. */
const ORTHOGONAL: GridShape = { width: 20, height: 20, tileWidth: 16, tileHeight: 16 };

/** An isometric map of 64 by 32 pixel cells. */
const ISOMETRIC: GridShape = { width: 10, height: 10, tileWidth: 64, tileHeight: 32, orientation: "isometric" };

/** A hexagonal map, staggered along y. */
const HEXAGONAL: GridShape = { width: 10, height: 10, tileWidth: 32, tileHeight: 28, orientation: "hexagonal", staggerAxis: "y", staggerIndex: "odd", hexSideLength: 14 };

/**
 * Returns an object as the view shows it.
 *
 * @param id - its id
 * @param stored - its stored form
 * @returns the object
 */
function object(id: string, stored: Record<string, LiveJson>): MapObjectInfo {
  return mapObjectOf(id, stored);
}

describe("order keys", () => {
  test("make keys between two as the server does", () => {
    assert.equal(between("00000", "00001"), "00000V");
    assert.ok(between("00001", "") > "00001");
    assert.throws(() => between("", "00000"), "nothing lies below the first key of an import");
    assert.throws(() => between("00001", "00000"));
    assert.throws(() => between("a", "a0"));
    assert.ok(keyOnTop([{ id: "a", order: "00003" }, { id: "b", order: "00001" }]) > "00003");
  });

  test("raise and lower move a selection past one neighbor, top and bottom past all, keeping their own order", () => {
    const layer = [
      { id: "a", order: "00000" },
      { id: "b", order: "00001" },
      { id: "c", order: "00002" },
      { id: "d", order: "00003" },
    ];
    const sorted = (keys: Map<string, string>): string[] =>
      [...layer].map((entry) => ({ id: entry.id, order: keys.get(entry.id) ?? entry.order })).sort((x, y) => (x.order < y.order ? -1 : 1)).map((entry) => entry.id);
    assert.deepEqual(sorted(reorder(layer, new Set(["b"]), "raise")), ["a", "c", "b", "d"]);
    assert.deepEqual(sorted(reorder(layer, new Set(["c"]), "lower")), ["a", "c", "b", "d"]);
    assert.deepEqual(sorted(reorder(layer, new Set(["a", "b"]), "top")), ["c", "d", "a", "b"]);
    assert.deepEqual(sorted(reorder(layer, new Set(["c", "d"]), "bottom")), ["c", "d", "a", "b"]);
    assert.deepEqual(sorted(reorder(layer, new Set(["b", "c"]), "raise")), ["a", "d", "b", "c"]);
    assert.equal(reorder(layer, new Set(["d"]), "top").size, 0, "already on top");
    assert.equal(reorder(layer, new Set(["d"]), "raise").size, 0);
  });

  test("a run moved below the lowest key of an import moves that object up first", () => {
    const layer = [
      { id: "a", order: "00000" },
      { id: "b", order: "00001" },
      { id: "c", order: "00002" },
    ];
    const keys = reorder(layer, new Set(["c"]), "bottom");
    const final = layer.map((entry) => ({ id: entry.id, order: keys.get(entry.id) ?? entry.order })).sort((x, y) => (x.order < y.order ? -1 : 1));
    assert.deepEqual(final.map((entry) => entry.id), ["c", "a", "b"]);
    assert.equal(keys.size, 2);
  });

  test("objects that share a key, as files without a drawing order have, still reorder", () => {
    const layer = [
      { id: "a", order: "00000" },
      { id: "b", order: "00000" },
    ];
    const keys = reorder(layer, new Set(["a"]), "top");
    assert.ok((keys.get("a") ?? "") > "00000");
  });
});

describe("the selection", () => {
  test("holds ids per layer and changes by new values", () => {
    const one = ObjectSelection.of([{ layerId: "doors", id: "a" }]);
    const two = one.with([{ layerId: "npcs", id: "b" }]);
    assert.equal(one.size, 1);
    assert.equal(two.size, 2);
    assert.deepEqual(two.layers(), ["doors", "npcs"]);
    assert.deepEqual(two.toggle({ layerId: "doors", id: "a" }).refs(), [{ layerId: "npcs", id: "b" }]);
    assert.equal(two.without([{ layerId: "doors", id: "a" }, { layerId: "npcs", id: "b" }]), ObjectSelection.EMPTY);
    assert.deepEqual(one.single(), { layerId: "doors", id: "a" });
    assert.equal(two.single(), null);
    assert.ok(two.equals(ObjectSelection.of([{ layerId: "npcs", id: "b" }, { layerId: "doors", id: "a" }])));
    assert.equal(two.filter(() => true), two);
  });
});

describe("object space", () => {
  test("snaps to cells, half cells and pixels on an orthogonal map", () => {
    const space = objectSpaceOf(new MapGeometry(ORTHOGONAL));
    const point = { x: 21.4, y: 9.6 };
    assert.deepEqual(space.snap(point, "cell"), { x: 16, y: 16 });
    assert.deepEqual(space.snap(point, "half"), { x: 24, y: 8 });
    assert.deepEqual(space.snap(point, "pixel"), { x: 21, y: 10 });
    assert.deepEqual(space.step("half"), { x: 8, y: 8 });
  });

  test("works in Tiled's projected space on an isometric map: a cell is a cell height along both axes", () => {
    const space = objectSpaceOf(new MapGeometry(ISOMETRIC));
    assert.deepEqual(space.cell, { width: 32, height: 32 });
    assert.deepEqual(space.snap({ x: 40, y: 50 }, "cell"), { x: 32, y: 64 });
    // The object space's origin is the map's top corner, in the middle of the map's width in pixels.
    assert.deepEqual(space.toWorld({ x: 0, y: 0 }), { x: 320, y: 0 });
    const back = space.toObject(space.toWorld({ x: 32, y: 64 }));
    assert.ok(Math.abs(back.x - 32) < 1e-9 && Math.abs(back.y - 64) < 1e-9);
  });

  test("snaps to the geometry's own cells on a hexagonal map", () => {
    const geometry = new MapGeometry(HEXAGONAL);
    const space = objectSpaceOf(geometry);
    const origin = geometry.cellOrigin(3, 3);
    assert.deepEqual(space.snap({ x: origin.x + 2, y: origin.y + 1 }, "cell"), { x: origin.x, y: origin.y });
    const rect = geometry.cellRect(3, 3);
    assert.deepEqual(space.snap({ x: rect.x + rect.width / 2 + 1, y: rect.y + rect.height / 2 - 1 }, "half"), { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 });
  });
});

describe("new objects", () => {
  test("are made for every insert tool, with the box between two corners or the click size", () => {
    const options = { order: "00005", text: "Text", clickSize: { width: 16, height: 16 } };
    assert.deepEqual(newObject("rectangle", [{ x: 48, y: 32 }, { x: 16, y: 0 }], options), { x: 16, y: 0, order: "00005", width: 32, height: 32 });
    assert.deepEqual(newObject("ellipse", [{ x: 16, y: 16 }, { x: 16, y: 16 }], options), { x: 16, y: 16, order: "00005", width: 16, height: 16, shape: "ellipse" });
    assert.deepEqual(newObject("point", [{ x: 3, y: 4 }], options), { x: 3, y: 4, order: "00005", shape: "point" });
    assert.deepEqual(newObject("polygon", [{ x: 10, y: 10 }, { x: 20, y: 10 }, { x: 20, y: 20 }], options), { x: 10, y: 10, order: "00005", shape: "polygon", points: [0, 0, 10, 0, 10, 10] });
    assert.equal(newObject("polygon", [{ x: 10, y: 10 }, { x: 20, y: 10 }], options), null);
    assert.deepEqual(newObject("polyline", [{ x: 10, y: 10 }, { x: 20, y: 10 }], options), { x: 10, y: 10, order: "00005", shape: "polyline", points: [0, 0, 10, 0] });
    assert.deepEqual(newObject("tile", [{ x: 32, y: 48 }], { ...options, tile: { gid: 7, width: 16, height: 24 } }), { x: 32, y: 48, order: "00005", gid: 7, width: 16, height: 24 });
    assert.equal(newObject("tile", [{ x: 32, y: 48 }], options), null);
    const text = newObject("text", [{ x: 0, y: 0 }, { x: 64, y: 16 }], options);
    assert.equal(text?.shape, "text");
    assert.equal((text?.text as Record<string, LiveJson>).text, "Text");
    assert.equal((text?.text as Record<string, LiveJson>).kerning, true);
  });
});

describe("changing objects", () => {
  const space = objectSpaceOf(new MapGeometry(ORTHOGONAL));

  test("a resize moves the dragged side and keeps the opposite one, with or without a turn", () => {
    const box = object("a", { x: 16, y: 16, width: 32, height: 16, order: "0" });
    assert.deepEqual(resizeChanges(box, "se", { x: 64, y: 48 }, space, "bottomleft"), { x: 16, y: 16, width: 48, height: 32 });
    assert.deepEqual(resizeChanges(box, "nw", { x: 0, y: 0 }, space, "bottomleft"), { x: 0, y: 0, width: 48, height: 32 });
    assert.deepEqual(resizeChanges(box, "e", { x: 80, y: 999 }, space, "bottomleft"), { x: 16, y: 16, width: 64, height: 16 });
    const turned = object("b", { x: 0, y: 0, width: 10, height: 10, rotation: 90, order: "0" });
    // Turned a quarter clockwise, the box's right side points down: its east handle is dragged further down.
    assert.deepEqual(resizeChanges(turned, "e", { x: 0, y: 20 }, space, "bottomleft"), { x: 0, y: 0, width: 20, height: 10 });
    assert.equal(resizeChanges(object("p", { x: 1, y: 1, shape: "point", order: "0" }), "se", { x: 9, y: 9 }, space, "bottomleft"), null);
  });

  test("a resize scales the points of a polygon and keeps a tile object anchored as its tileset says", () => {
    const polygon = object("a", { x: 10, y: 10, shape: "polygon", points: [0, 0, 10, 0, 10, 10], order: "0" });
    assert.deepEqual(resizeChanges(polygon, "e", { x: 40, y: 10 }, space, "bottomleft"), { points: [0, 0, 30, 0, 30, 10] });
    const tile = object("t", { x: 16, y: 32, gid: 3, width: 16, height: 16, order: "0" });
    assert.deepEqual(resizeChanges(tile, "ne", { x: 48, y: 0 }, space, "bottomleft"), { x: 16, y: 32, width: 32, height: 32 });
  });

  test("a turn goes about a center, a point only moves, and the handle's angle snaps to 15 degrees", () => {
    const box = object("a", { x: 0, y: 0, width: 10, height: 10, order: "0" });
    assert.deepEqual(turnChanges(box, 90, { x: 5, y: 5 }, space), { x: 10, y: 0, rotation: 90 });
    assert.deepEqual(turnChanges(object("b", { x: 0, y: 0, width: 4, height: 4, rotation: 170, order: "0" }), 20, { x: 0, y: 0 }, space).rotation, -170);
    assert.deepEqual(turnChanges(object("p", { x: 10, y: 0, shape: "point", order: "0" }), 180, { x: 0, y: 0 }, space), { x: -10, y: 0 });
    assert.equal(dragAngle({ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 10, y: 10 }, false), 45);
    assert.equal(dragAngle({ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 10, y: 1 }, false), 0);
  });

  test("vertices move, are added and removed, and a polygon keeps three", () => {
    const polygon = object("a", { x: 10, y: 10, shape: "polygon", points: [0, 0, 10, 0, 10, 10], order: "0" });
    assert.deepEqual(moveVertex(polygon, 1, { x: 30, y: 10 }), { points: [0, 0, 20, 0, 10, 10] });
    assert.deepEqual(insertVertex(polygon, 0, { x: 15, y: 5 }), { points: [0, 0, 5, -5, 10, 0, 10, 10] });
    assert.equal(removeVertex(polygon, 0), null);
    const turned = object("b", { x: 0, y: 0, shape: "polyline", rotation: 90, points: [0, 0, 10, 0, 20, 0], order: "0" });
    // Turned a quarter, the polyline points down; a vertex dragged in map space is stored in its own coordinates.
    assert.deepEqual(moveVertex(turned, 2, { x: 0, y: 30 }), { points: [0, 0, 10, 0, 30, 0] });
    assert.deepEqual(removeVertex(turned, 1), { points: [0, 0, 20, 0] });
  });
});

describe("the clipboard", () => {
  beforeEach(() => clearObjectClipboard());

  test("keeps copies without their Tiled ids and pastes them on top with an offset", () => {
    copyObjects("map", [{ x: 10, y: 10, tmxId: 4, order: "00001", name: "Door" }, { x: 30, y: 10, tmxId: 5, order: "00002" }]);
    const clipboard = objectClipboard();
    assert.ok(clipboard !== null);
    assert.deepEqual(clipboard.middle, { x: 20, y: 10 });
    const pasted = pastedObjects(clipboard, { x: 16, y: 0 }, "00009");
    assert.equal(pasted.length, 2);
    assert.deepEqual({ ...pasted[0], order: undefined }, { x: 26, y: 10, order: undefined, name: "Door" });
    assert.ok((pasted[0]?.order as string) > "00009");
    assert.ok((pasted[1]?.order as string) > (pasted[0]?.order as string));
  });
});

/** A host over objects in memory that records what the session does. */
class FakeHost implements ObjectSessionHost {
  readonly layers = new Map<string, Map<string, Record<string, LiveJson>>>([["doors", new Map()], ["npcs", new Map()]]);
  readonly sent: { readonly edits: readonly ObjectEdit[]; readonly label: string; readonly tag?: string }[] = [];
  readonly said: string[] = [];
  readonly refused: string[] = [];
  previewValue: ObjectPreview | null = null;
  current: ObjectSelection = ObjectSelection.EMPTY;
  snapMode: SnapMode = "cell";
  locked = new Set<string>();
  stampTile: { gid: number; width: number; height: number } | null = null;
  /** The map's document id. */
  map = "map";
  /** The tileset documents the map uses, with their first gids. */
  uses: { readonly tileset: string; readonly firstGid: number }[] = [];
  private counter = 0;
  readonly geometry = new MapGeometry(ORTHOGONAL);
  readonly objectSpace = objectSpaceOf(this.geometry);

  space() {
    return this.objectSpace;
  }
  target() {
    return this.locked.has("doors") ? { refusal: "Doors is locked" } : { layerId: "doors", name: "Doors" };
  }
  lockedWhy(layerId: string) {
    return this.locked.has(layerId) ? `${layerId} is locked` : null;
  }
  objects(layerId: string) {
    return new Map([...(this.layers.get(layerId) ?? new Map<string, Record<string, LiveJson>>())].map(([id, stored]) => [id, mapObjectOf(id, stored)]));
  }
  stored(layerId: string, id: string) {
    return this.layers.get(layerId)?.get(id) ?? null;
  }
  hits(point: ObjectPoint): readonly ObjectRef[] {
    const found: { ref: ObjectRef; order: string }[] = [];
    for (const [layerId, objects] of this.layers) {
      for (const [id] of objects) {
        const shown = this.objects(layerId).get(id) as MapObjectInfo;
        const width = Math.max(shown.width, 4);
        const height = Math.max(shown.height, 4);
        if (point.x >= shown.x && point.x <= shown.x + width && point.y >= shown.y && point.y <= shown.y + height) {
          found.push({ ref: { layerId, id }, order: shown.order ?? "" });
        }
      }
    }
    return found.sort((a, b) => (a.order < b.order ? 1 : -1)).map((entry) => entry.ref);
  }
  within(a: WorldPoint, b: WorldPoint): readonly ObjectRef[] {
    const x0 = Math.min(a.x, b.x);
    const x1 = Math.max(a.x, b.x);
    const y0 = Math.min(a.y, b.y);
    const y1 = Math.max(a.y, b.y);
    return [...this.layers].flatMap(([layerId, objects]) =>
      [...objects.keys()].filter((id) => {
        const shown = this.objects(layerId).get(id) as MapObjectInfo;
        return shown.x <= x1 && shown.x + shown.width >= x0 && shown.y <= y1 && shown.y + shown.height >= y0;
      }).map((id) => ({ layerId, id })),
    );
  }
  near(a: ObjectPoint, b: ObjectPoint) {
    return Math.hypot(a.x - b.x, a.y - b.y) <= 3;
  }
  turnHandle(top: ObjectPoint) {
    return { x: top.x, y: top.y - 20 };
  }
  selection() {
    return this.current;
  }
  select(next: ObjectSelection) {
    this.current = next;
  }
  snap() {
    return this.snapMode;
  }
  alignment() {
    return "bottomleft" as const;
  }
  tile() {
    return this.stampTile;
  }
  text() {
    return "Text";
  }
  newId() {
    this.counter += 1;
    return `new${String(this.counter)}`;
  }
  mapId() {
    return this.map;
  }
  tileSource(gid: number) {
    const use = [...this.uses].sort((a, b) => b.firstGid - a.firstGid).find((entry) => entry.firstGid <= gid);
    return use === undefined ? null : { tileset: use.tileset, local: gid - use.firstGid, name: use.tileset };
  }
  gidFor(tileset: string, local: number) {
    const use = this.uses.find((entry) => entry.tileset === tileset);
    return use === undefined ? null : use.firstGid + local;
  }
  edit(edits: readonly ObjectEdit[], label: string, tag?: string) {
    this.sent.push({ edits, label, ...(tag === undefined ? {} : { tag }) });
    // The server takes every edit as it comes.
    for (const edit of edits) {
      const layer = this.layers.get(edit.layerId) as Map<string, Record<string, LiveJson>>;
      if (edit.action === "delete") {
        layer.delete(edit.id);
      } else if (edit.action === "create") {
        layer.set(edit.id, { ...edit.value });
      } else {
        layer.set(edit.id, { ...layer.get(edit.id), ...edit.value });
      }
    }
  }
  preview(preview: ObjectPreview | null) {
    this.previewValue = preview;
  }
  words(key: ObjectWord, values?: Readonly<Record<string, string | number>>) {
    return values === undefined ? key : `${key} ${JSON.stringify(values)}`;
  }
  shapeName(shape: string) {
    return shape;
  }
  say(text: string) {
    this.said.push(text);
  }
  refuse(text: string) {
    this.refused.push(text);
  }
}

describe("the object session", () => {
  const none = NO_OBJECT_MODIFIERS;
  beforeEach(() => clearObjectClipboard());

  test("places a rectangle by a drag, and by two clicks, over the cells under the pointer at both ends, and selects it", () => {
    const host = new FakeHost();
    const session = new ObjectSession(host);
    session.setTool("rectangle");
    session.press({ x: 15, y: 17 }, none);
    session.drag({ x: 40, y: 40 }, none);
    assert.ok(host.previewValue?.draft !== null);
    session.release({ x: 47, y: 49 }, none);
    // The press lies in cell (0, 1), near its right edge, and the release in cell (2, 3): the box covers both cells.
    assert.deepEqual(host.sent[0]?.edits[0]?.value, { x: 0, y: 16, order: "V", width: 48, height: 48 });
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "new1" }]);
    assert.equal(host.previewValue, null);

    session.press({ x: 64, y: 64 }, none);
    session.release({ x: 64, y: 64 }, none);
    assert.equal(host.sent.length, 1, "the first click only starts the box");
    session.press({ x: 96, y: 80 }, none);
    session.release({ x: 96, y: 80 }, none);
    assert.deepEqual(host.sent[1]?.edits[0]?.value, { x: 64, y: 64, order: "k", width: 48, height: 32 });
  });

  test("a box drawn with the pointer low and right inside its cells covers exactly those cells, at every snap", () => {
    for (const [snap, cell] of [["cell", 16], ["half", 8], ["pixel", 1]] as const) {
      const host = new FakeHost();
      host.snapMode = snap;
      const session = new ObjectSession(host);
      session.setTool("rectangle");
      // Press near the bottom-right of the square (1, 1), release near the bottom-right of the square (3, 2).
      const low = cell - 0.1;
      session.press({ x: cell + low, y: cell + low }, none);
      session.drag({ x: 3 * cell + low, y: 2 * cell + low }, none);
      const shown = host.previewValue?.corner;
      session.release({ x: 3 * cell + low, y: 2 * cell + low }, none);
      const value = host.sent[0]?.edits[0]?.value as { x: number; y: number; width: number; height: number } | undefined;
      assert.deepEqual({ x: value?.x, y: value?.y, width: value?.width, height: value?.height }, { x: cell, y: cell, width: 3 * cell, height: 2 * cell }, `snap ${snap}`);
      assert.deepEqual(shown, { x: cell, y: cell }, `the preview starts at the pressed square, snap ${snap}`);
    }
  });

  test("a click low and right inside a cell, then one inside another, covers both cells", () => {
    const host = new FakeHost();
    const session = new ObjectSession(host);
    session.setTool("ellipse");
    session.press({ x: 31, y: 31 }, none);
    session.release({ x: 31.5, y: 31.5 }, none);
    assert.equal(host.sent.length, 0, "a click that stays in its cell only starts the box");
    session.press({ x: 47, y: 47 }, none);
    session.release({ x: 47, y: 47 }, none);
    assert.deepEqual(host.sent[0]?.edits[0]?.value, { x: 16, y: 16, order: "V", shape: "ellipse", width: 32, height: 32 });
  });

  test("a tile object clicked low and right inside a cell stands on that cell", () => {
    const host = new FakeHost();
    host.stampTile = { gid: 9, width: 16, height: 16 };
    const session = new ObjectSession(host);
    session.setTool("tile");
    session.press({ x: 31.9, y: 31.9 }, none);
    session.release({ x: 31.9, y: 31.9 }, none);
    assert.deepEqual(host.sent[0]?.edits[0]?.value, { x: 16, y: 32, order: "V", gid: 9, width: 16, height: 16 });
  });

  test("places a polygon by clicks, closed by a click on its first point, and a polyline by Enter", () => {
    const host = new FakeHost();
    const session = new ObjectSession(host);
    session.setTool("polygon");
    for (const point of [{ x: 0, y: 0 }, { x: 32, y: 0 }, { x: 32, y: 32 }, { x: 1, y: 1 }]) {
      session.press(point, none);
      session.release(point, none);
    }
    assert.deepEqual(host.sent[0]?.edits[0]?.value, { x: 0, y: 0, order: "V", shape: "polygon", points: [0, 0, 32, 0, 32, 32] });
    session.setTool("polyline");
    session.apply({ x: 0, y: 48 }, none);
    session.apply({ x: 48, y: 48 }, none);
    assert.equal(session.finish(), true);
    assert.equal(host.sent[1]?.edits[0]?.value?.shape, "polyline");
    assert.equal(session.finish(), false);
  });

  test("places a point and a tile object by a click, and says a tile object needs a stamp", () => {
    const host = new FakeHost();
    const session = new ObjectSession(host);
    session.setTool("tile");
    session.apply({ x: 20, y: 20 }, none);
    assert.equal(host.sent.length, 0);
    assert.match(host.refused[0] ?? "", /noTile/);
    host.stampTile = { gid: 9, width: 16, height: 32 };
    session.apply({ x: 20, y: 20 }, none);
    // The tile object stands on the cell at (20, 20): its bottom-left corner is that cell's.
    assert.deepEqual(host.sent[0]?.edits[0]?.value, { x: 16, y: 32, order: "V", gid: 9, width: 16, height: 32 });
    session.setTool("point");
    session.press({ x: 7, y: 7 }, { ...none, ctrl: true });
    session.release({ x: 7, y: 7 }, { ...none, ctrl: true });
    assert.deepEqual(host.sent[1]?.edits[0]?.value, { x: 7, y: 7, order: "k", shape: "point" }, "Ctrl frees the snap");
  });

  test("moves a selection by a drag as one step, snapping the pressed object", () => {
    const host = new FakeHost();
    host.layers.get("doors")?.set("a", { x: 16, y: 16, width: 16, height: 16, order: "1" });
    host.layers.get("doors")?.set("b", { x: 64, y: 16, width: 16, height: 16, order: "2" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "doors", id: "a" }, { layerId: "doors", id: "b" }]));
    session.press({ x: 20, y: 20 }, none);
    session.drag({ x: 37, y: 22 }, none);
    assert.equal(host.previewValue?.ghosts.length, 2);
    session.release({ x: 37, y: 22 }, none);
    assert.equal(host.sent.length, 1);
    assert.equal(host.sent[0]?.label, 'done.moved {"count":2}');
    assert.deepEqual(host.sent[0]?.edits.map((edit) => edit.value), [{ x: 32, y: 16 }, { x: 80, y: 16 }]);
  });

  test("selects by click, Shift and Ctrl, the rubber band, and Alt and a click through stacked objects", () => {
    const host = new FakeHost();
    host.layers.get("doors")?.set("a", { x: 0, y: 0, width: 32, height: 32, order: "1" });
    host.layers.get("npcs")?.set("b", { x: 8, y: 8, width: 16, height: 16, order: "2" });
    host.layers.get("doors")?.set("c", { x: 100, y: 100, width: 16, height: 16, order: "3" });
    const session = new ObjectSession(host);
    session.press({ x: 10, y: 10 }, none);
    session.release({ x: 10, y: 10 }, none);
    assert.deepEqual(host.current.refs(), [{ layerId: "npcs", id: "b" }]);
    session.apply({ x: 15, y: 15 }, none);
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "a" }], "Enter chooses the object below");
    session.press({ x: 105, y: 105 }, { ...none, shift: true });
    session.release({ x: 105, y: 105 }, { ...none, shift: true });
    assert.equal(host.current.size, 2);
    session.press({ x: 105, y: 105 }, { ...none, ctrl: true });
    session.release({ x: 105, y: 105 }, { ...none, ctrl: true });
    assert.equal(host.current.size, 1);
    session.press({ x: 90, y: 90 }, none);
    session.drag({ x: 130, y: 130 }, none);
    assert.ok(host.previewValue?.band !== null);
    session.release({ x: 130, y: 130 }, none);
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "c" }]);
    session.press({ x: 300, y: 300 }, none);
    session.release({ x: 300, y: 300 }, none);
    assert.equal(host.current.size, 0, "a click on nothing clears the selection");
  });

  test("Alt and a click takes a selected object away and otherwise keeps the selection; it never replaces it", () => {
    const host = new FakeHost();
    host.layers.get("doors")?.set("a", { x: 0, y: 0, width: 32, height: 32, order: "1" });
    host.layers.get("npcs")?.set("b", { x: 8, y: 8, width: 16, height: 16, order: "2" });
    host.layers.get("doors")?.set("c", { x: 100, y: 100, width: 16, height: 16, order: "3" });
    const session = new ObjectSession(host);
    const all = [{ layerId: "doors", id: "a" }, { layerId: "npcs", id: "b" }, { layerId: "doors", id: "c" }];
    host.select(ObjectSelection.of(all));
    const altClick = (x: number, y: number): void => {
      session.press({ x, y }, { ...none, alt: true });
      session.release({ x, y }, { ...none, alt: true });
    };
    altClick(15, 15);
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "a" }, { layerId: "doors", id: "c" }], "the topmost selected object there goes");
    altClick(15, 15);
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "c" }], "then the one below it");
    altClick(15, 15);
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "c" }], "an object not selected is not added");
    altClick(300, 300);
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "c" }], "a click on nothing keeps the selection");
    // Seeded: whatever is selected and wherever Alt clicks, the selection only ever shrinks, by at most one object.
    for (let seed = 1; seed <= 40; seed++) {
      let state = seed;
      const next = (bound: number): number => {
        state = (state * 1103515245 + 12345) % 2147483648;
        return state % bound;
      };
      host.select(ObjectSelection.of(all.filter(() => next(2) === 1)));
      for (let step = 0; step < 6; step++) {
        const before = host.current.refs();
        altClick(next(140), next(140));
        const after = host.current.refs();
        assert.ok(after.every((ref) => before.some((old) => old.layerId === ref.layerId && old.id === ref.id)), `seed ${seed}: nothing is added`);
        assert.ok(after.length >= before.length - 1, `seed ${seed}: at most one object goes`);
      }
    }
  });

  test("moves by keys, turns, reorders, duplicates and deletes the selection as steps, and refuses locked layers", () => {
    const host = new FakeHost();
    host.layers.get("doors")?.set("a", { x: 16, y: 16, width: 16, height: 16, order: "1" });
    host.layers.get("doors")?.set("b", { x: 64, y: 16, width: 16, height: 16, order: "2" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "doors", id: "a" }]));
    session.nudge(1, 0, false);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { x: 32, y: 16 });
    host.snapMode = "pixel";
    session.nudge(0, 1, true);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { x: 32, y: 20 });
    session.turnSelection(90);
    assert.equal(host.sent.at(-1)?.edits[0]?.value?.rotation, 90);
    session.reorder("top");
    assert.ok((host.sent.at(-1)?.edits[0]?.value?.order as string) > "2");
    session.duplicate();
    assert.equal(host.sent.at(-1)?.tag, "paste");
    assert.deepEqual(host.current.refs(), [{ layerId: "doors", id: "new1" }]);
    assert.equal(host.stored("doors", "new1")?.tmxId, undefined);
    host.select(ObjectSelection.of([{ layerId: "doors", id: "a" }, { layerId: "doors", id: "b" }]));
    host.locked.add("doors");
    const before = host.sent.length;
    session.deleteSelection();
    assert.equal(host.sent.length, before, "nothing is sent on a locked layer");
    assert.match(host.refused.at(-1) ?? "", /locked/);
    host.locked.clear();
    session.deleteSelection();
    assert.equal(host.sent.at(-1)?.edits.length, 2);
    assert.equal(host.sent.at(-1)?.tag, "delete");
    assert.equal(host.current.size, 0);
  });

  test("copies, cuts and pastes through the page's clipboard, at a point or one cell further", () => {
    const host = new FakeHost();
    host.layers.get("npcs")?.set("a", { x: 16, y: 16, width: 16, height: 16, order: "1", tmxId: 3, name: "Mira" });
    const session = new ObjectSession(host);
    session.paste(null);
    assert.match(host.refused.at(-1) ?? "", /nothingCopied/);
    host.select(ObjectSelection.of([{ layerId: "npcs", id: "a" }]));
    assert.equal(session.copy(), true);
    session.paste(null);
    const pasted = host.sent.at(-1)?.edits[0];
    assert.equal(pasted?.layerId, "doors", "a paste goes to the target layer");
    assert.deepEqual({ x: pasted?.value?.x, y: pasted?.value?.y, name: pasted?.value?.name, tmxId: pasted?.value?.tmxId }, { x: 32, y: 32, name: "Mira", tmxId: undefined });
    session.paste({ x: 100, y: 100 });
    assert.deepEqual({ x: host.sent.at(-1)?.edits[0]?.value?.x, y: host.sent.at(-1)?.edits[0]?.value?.y }, { x: 96, y: 96 });
    host.select(ObjectSelection.of([{ layerId: "npcs", id: "a" }]));
    session.cut();
    assert.equal(host.sent.at(-1)?.tag, "cut");
    assert.equal(host.layers.get("npcs")?.size, 0);
  });

  test("a tool taken out of the session is withdrawn and gets no further input", () => {
    const host = new FakeHost();
    const session = new ObjectSession(host);
    const heard: string[] = [];
    session.register("ext:a", { press: () => heard.push("press"), cancel: () => { heard.push("cancel"); return true; } });
    session.setTool("ext:a");
    session.press({ x: 1, y: 1 }, none);
    session.unregister("ext:a");
    session.press({ x: 2, y: 2 }, none);
    assert.deepEqual(heard, ["press", "cancel"]);
  });

  test("a paste after a cut lands where the objects were; after a copy, a cell further", () => {
    const host = new FakeHost();
    host.layers.get("doors")?.set("a", { x: 16, y: 16, width: 16, height: 16, order: "1", name: "Mira" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "doors", id: "a" }]));
    session.cut();
    session.paste(null);
    const back = host.sent.at(-1)?.edits[0]?.value;
    assert.deepEqual({ x: back?.x, y: back?.y }, { x: 16, y: 16 });
    host.select(ObjectSelection.of([{ layerId: "doors", id: host.sent.at(-1)?.edits[0]?.id ?? "" }]));
    session.copy();
    session.paste(null);
    const further = host.sent.at(-1)?.edits[0]?.value;
    assert.deepEqual({ x: further?.x, y: further?.y }, { x: 32, y: 32 });
  });

  test("a tile object pasted into another map takes the gid of its tile there, flips kept", () => {
    const host = new FakeHost();
    host.uses = [{ tileset: "ground", firstGid: 1 }, { tileset: "trees", firstGid: 65 }];
    host.layers.get("npcs")?.set("t", { x: 16, y: 32, width: 16, height: 16, order: "1", gid: (70 | 0x80000000) >>> 0 });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "npcs", id: "t" }]));
    session.copy();
    host.map = "other";
    host.uses = [{ tileset: "trees", firstGid: 1 }];
    session.paste(null);
    assert.equal(host.sent.at(-1)?.edits[0]?.value?.gid, (6 | 0x80000000) >>> 0);
  });

  test("a tile object is not pasted into a map that does not use its tileset, and the refusal says so", () => {
    const host = new FakeHost();
    host.uses = [{ tileset: "ground", firstGid: 1 }, { tileset: "trees", firstGid: 65 }];
    host.layers.get("npcs")?.set("t", { x: 16, y: 32, width: 16, height: 16, order: "1", gid: 70 });
    host.layers.get("npcs")?.set("r", { x: 48, y: 32, width: 16, height: 16, order: "2" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "npcs", id: "t" }, { layerId: "npcs", id: "r" }]));
    session.copy();
    host.map = "other";
    host.uses = [{ tileset: "ground", firstGid: 1 }];
    const before = host.sent.length;
    session.paste(null);
    assert.equal(host.sent.length, before);
    assert.match(host.refused.at(-1) ?? "", /refused\.tilesetMissing/);
  });

  test("references pasted into another map follow the pasted objects and are cleared otherwise, and the words say so", () => {
    const host = new FakeHost();
    const ref = (name: string, target: string, value: string): Record<string, LiveJson> => ({ name, type: "object", value, object: target });
    host.layers.get("npcs")?.set("a", {
      x: 16, y: 16, width: 16, height: 16, order: "1",
      properties: [
        ref("home", "b", "7"),
        ref("friend", "far", "9"),
        { name: "route", type: "class", propertyType: "route", members: [ref("next", "far", "9"), ref("back", "b", "7")] },
        { name: "stops", type: "list", items: [ref("", "far", "9")] },
      ],
    });
    host.layers.get("npcs")?.set("b", { x: 32, y: 16, width: 16, height: 16, order: "2" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "npcs", id: "a" }, { layerId: "npcs", id: "b" }]));
    session.copy();
    host.map = "other";
    session.paste(null);
    const edits = host.sent.at(-1)?.edits ?? [];
    const copyOfB = edits[1]?.id;
    const properties = edits[0]?.value?.properties as Record<string, LiveJson>[];
    assert.deepEqual(properties[0], { name: "home", type: "object", value: "0", object: copyOfB as string });
    assert.deepEqual(properties[1], { name: "friend", type: "object", value: "0" });
    const members = properties[2]?.members as Record<string, LiveJson>[];
    assert.deepEqual(members, [{ name: "next", type: "object", value: "0" }, { name: "back", type: "object", value: "0", object: copyOfB as string }]);
    assert.deepEqual(properties[3]?.items, [{ name: "", type: "object", value: "0" }]);
    assert.match(host.said.at(-1) ?? "", /done\.referencesCleared \{"count":3\}/);
  });

  test("references pasted into the same map stay as they are", () => {
    const host = new FakeHost();
    host.layers.get("npcs")?.set("a", { x: 16, y: 16, width: 16, height: 16, order: "1", properties: [{ name: "home", type: "object", value: "7", object: "b" }] });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "npcs", id: "a" }]));
    session.copy();
    session.paste(null);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value?.properties, [{ name: "home", type: "object", value: "7", object: "b" }]);
  });

  test("resizes and turns by the handles, and edits vertices by drag, click and keys", () => {
    const host = new FakeHost();
    host.layers.get("doors")?.set("a", { x: 16, y: 16, width: 32, height: 32, order: "1" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "doors", id: "a" }]));
    session.press({ x: 48, y: 48 }, none);
    session.drag({ x: 64, y: 64 }, none);
    session.release({ x: 64, y: 64 }, none);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { x: 16, y: 16, width: 48, height: 48 });
    // The turn handle sits above the top middle.
    session.press({ x: 40, y: -4 }, none);
    session.drag({ x: 100, y: 40 }, none);
    session.release({ x: 100, y: 40 }, none);
    assert.equal(host.sent.at(-1)?.label, 'done.turned {"count":1}');

    host.layers.get("doors")?.set("p", { x: 0, y: 0, shape: "polygon", points: [0, 0, 32, 0, 32, 32], order: "2" });
    host.select(ObjectSelection.of([{ layerId: "doors", id: "p" }]));
    assert.equal(session.setVertexMode(true), true);
    session.press({ x: 32, y: 0 }, none);
    session.drag({ x: 48, y: 0 }, none);
    session.release({ x: 48, y: 0 }, none);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { points: [0, 0, 48, 0, 32, 32] });
    // A click on a vertex chooses it, a click elsewhere moves it there.
    session.press({ x: 32, y: 32 }, none);
    session.release({ x: 32, y: 32 }, none);
    assert.equal(session.chosenVertex, 2);
    session.press({ x: 0, y: 32 }, none);
    session.release({ x: 0, y: 32 }, none);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { points: [0, 0, 48, 0, 0, 32] });
    session.chooseVertex(0);
    session.nudge(1, 0, false);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { points: [16, 0, 48, 0, 0, 32] });
    session.chooseVertex(1);
    assert.equal(session.removeChosenVertex(), true);
    assert.match(host.refused.at(-1) ?? "", /lastPoint/);
    assert.equal(session.cancel(), true);
    assert.equal(session.chosenVertex, null);
  });

  test("works in projected space on an isometric map: a drag moves objects by whole cells of object space", () => {
    const host = new FakeHost();
    Object.assign(host, { objectSpace: objectSpaceOf(new MapGeometry(ISOMETRIC)) });
    host.layers.get("doors")?.set("a", { x: 32, y: 32, width: 32, height: 32, order: "1" });
    const session = new ObjectSession(host);
    host.select(ObjectSelection.of([{ layerId: "doors", id: "a" }]));
    session.nudge(1, 1, false);
    assert.deepEqual(host.sent.at(-1)?.edits[0]?.value, { x: 64, y: 64 });
  });
});

describe("the marks of the object tools", () => {
  test("ring a point, outline the selection in the map's geometry, and tag the others' selections with their names", () => {
    const space = objectSpaceOf(new MapGeometry(ISOMETRIC));
    const objects = new Map<string, MapObjectInfo>([
      ["p", object("p", { x: 32, y: 32, shape: "point", order: "0" })],
      ["r", object("r", { x: 0, y: 0, width: 32, height: 32, order: "1" })],
    ]);
    const markup = objectMarks({
      project: (_layer, world) => world,
      space,
      alignment: "bottom",
      geometry: space.geometry,
      objects: (_layer, id) => objects.get(id),
      selection: ObjectSelection.of([{ layerId: "l", id: "r" }]),
      handles: null,
      chosenVertex: null,
      preview: null,
      previewLayer: "l",
      peers: [{ key: "c1", label: "Mira · 1 selected", refs: [{ layerId: "l", id: "p" }] }],
    });
    // The rectangle of 32 by 32 in projected space is a diamond on the screen: its top corner is the map's top corner.
    assert.match(markup, /points="320,0 352,16 320,32 288,16"/);
    assert.match(markup, /<circle cx="320" cy="32" r="9"/);
    assert.match(markup, />Mira · 1 selected<\/text>/);
  });
});
