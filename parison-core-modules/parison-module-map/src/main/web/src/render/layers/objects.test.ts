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
 * Tests of objects and their index: frames and bounds of every shape, drawing order, hits from the model, text
 * wrapping, and the chunks an object is listed in.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { fakeImage } from "../fake.test-support.ts";
import { ObjectIndex } from "../hit.ts";
import type { RenderObject } from "./layers.ts";
import { hitsObject, objectBounds, objectFrame, sortForDrawing, wrapText } from "./objects.ts";
import { MapGeometry } from "../orientation.ts";
import { TileAtlas } from "./tiles.ts";

const ATLAS = new TileAtlas([{
  firstGid: 1,
  tileWidth: 16,
  tileHeight: 32,
  columns: 1,
  tileCount: 1,
  margin: 0,
  spacing: 0,
  image: fakeImage("sheet", 16, 32),
  offsetX: 0,
  offsetY: 0,
  tiles: new Map(),
}], 16, 16);

/**
 * Makes an object.
 *
 * @param fields - fields to change
 * @returns the object
 */
function object(fields: Partial<RenderObject>): RenderObject {
  return { id: "o", x: 0, y: 0, width: 0, height: 0, rotation: 0, shape: "rectangle", gid: 0, visible: true, opacity: 1, ...fields };
}

describe("object frames and bounds", () => {
  test("anchor tile objects at their bottom left at the tile's size, or the object's", () => {
    assert.deepEqual(objectFrame(object({ gid: 1, x: 100, y: 100 }), ATLAS), { x: 100, y: 68, width: 16, height: 32 });
    assert.deepEqual(objectFrame(object({ gid: 1, x: 100, y: 100, width: 32, height: 64 }), ATLAS), { x: 100, y: 36, width: 32, height: 64 });
  });

  test("span a polygon's points and mark a point with a small square", () => {
    const polygon = object({ shape: "polygon", x: 10, y: 10, points: [{ x: -5, y: 0 }, { x: 5, y: -2 }, { x: 0, y: 8 }] });
    assert.deepEqual(objectFrame(polygon, ATLAS), { x: 5, y: 8, width: 10, height: 10 });
    assert.deepEqual(objectFrame(object({ shape: "point", x: 10, y: 10 }), ATLAS), { x: 6, y: 6, width: 8, height: 8 });
  });

  test("widen by the widest outline, eight world pixels at the farthest level and one more, and cover the turned frame", () => {
    assert.deepEqual(objectBounds(object({ width: 10, height: 4 }), ATLAS), { x: -9, y: -9, width: 28, height: 22 });
    const turned = objectBounds(object({ width: 10, height: 4, rotation: 90 }), ATLAS);
    assert.deepEqual([turned.x, turned.y, turned.width, turned.height].map((value) => Math.round(value * 1000) / 1000), [-13, -9, 22, 28]);
  });

  test("on an isometric map project shapes and stand tile objects upright at their projected anchor", () => {
    const matrix = new MapGeometry({ width: 4, height: 4, tileWidth: 32, tileHeight: 16, orientation: "isometric" }).objectMatrix();
    // A 16 by 16 square at the origin of object space is the diamond of cell 0,0: 48..80 across, 0..16 down.
    assert.deepEqual(objectBounds(object({ width: 16, height: 16 }), ATLAS, matrix), { x: 39, y: -9, width: 50, height: 34 });
    assert.equal(hitsObject(object({ width: 16, height: 16 }), { x: 64, y: 8 }, ATLAS, 0, matrix), true);
    assert.equal(hitsObject(object({ width: 16, height: 16 }), { x: 50, y: 2 }, ATLAS, 0, matrix), false);
    // A tile object at 16,16 of object space stands on 64,16, its bottom left there.
    assert.deepEqual(objectFrame(object({ gid: 1, x: 16, y: 16 }), ATLAS, matrix), { x: 64, y: -16, width: 16, height: 32 });
  });
});

describe("drawing order", () => {
  test("is by bottom edge for top-down layers and by order key for index layers, ids breaking ties", () => {
    const a = object({ id: "a", y: 50, height: 10, order: "b" });
    const b = object({ id: "b", y: 10, height: 10, order: "a" });
    const c = object({ id: "c", y: 10, height: 10, order: "a" });
    assert.deepEqual(sortForDrawing([a, c, b], "topdown", ATLAS).map((item) => item.id), ["b", "c", "a"]);
    assert.deepEqual(sortForDrawing([a, c, b], "index", ATLAS).map((item) => item.id), ["b", "c", "a"]);
  });
});

describe("hits", () => {
  test("follow each shape", () => {
    const ellipse = object({ shape: "ellipse", width: 20, height: 10 });
    assert.equal(hitsObject(ellipse, { x: 10, y: 5 }, ATLAS, 0), true);
    assert.equal(hitsObject(ellipse, { x: 1, y: 1 }, ATLAS, 0), false);
    const line = object({ shape: "polyline", points: [{ x: 0, y: 0 }, { x: 100, y: 0 }] });
    assert.equal(hitsObject(line, { x: 50, y: 3 }, ATLAS, 4), true);
    assert.equal(hitsObject(line, { x: 50, y: 5 }, ATLAS, 4), false);
    const point = object({ shape: "point", x: 10, y: 10 });
    assert.equal(hitsObject(point, { x: 13, y: 10 }, ATLAS, 1), true);
    assert.equal(hitsObject(point, { x: 20, y: 10 }, ATLAS, 1), false);
    const triangle = object({ shape: "polygon", points: [{ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 0, y: 10 }] });
    assert.equal(hitsObject(triangle, { x: 2, y: 2 }, ATLAS, 0), true);
    assert.equal(hitsObject(triangle, { x: 8, y: 8 }, ATLAS, 0), false);
    assert.equal(hitsObject(object({ width: 10, height: 10, visible: false }), { x: 5, y: 5 }, ATLAS, 0), false);
  });

  test("turn the point into the object's frame", () => {
    const turned = object({ width: 40, height: 10, rotation: 90, x: 100, y: 100 });
    assert.equal(hitsObject(turned, { x: 95, y: 130 }, ATLAS, 0), true);
    assert.equal(hitsObject(turned, { x: 130, y: 105 }, ATLAS, 0), false);
  });
});

describe("text", () => {
  test("wraps at spaces and line breaks of every kind", () => {
    const measure = (line: string): number => line.length;
    assert.deepEqual(wrapText("one two three", 7, measure), ["one two", "three"]);
    assert.deepEqual(wrapText("a\r\nb\rc\nd", 100, measure), ["a", "b", "c", "d"]);
    assert.deepEqual(wrapText("unbreakable", 3, measure), ["unbreakable"]);
    assert.deepEqual(wrapText("no wrap", 0, measure), ["no wrap"]);
  });
});

describe("the object index", () => {
  test("lists an object in every chunk it touches and moves it", () => {
    const index = new ObjectIndex();
    index.set("wide", { x: 500, y: 10, width: 30, height: 10 });
    assert.deepEqual([...index.inChunk(0, 0)], ["wide"]);
    assert.deepEqual([...index.inChunk(1, 0)], ["wide"]);
    index.set("wide", { x: 600, y: 600, width: 10, height: 10 });
    assert.deepEqual([...index.inChunk(0, 0)], []);
    assert.deepEqual([...index.inChunk(1, 1)], ["wide"]);
    assert.equal(index.size, 1);
  });

  test("finds objects near a point and forgets removed ones", () => {
    const index = new ObjectIndex();
    index.set("a", { x: 10, y: 10, width: 10, height: 10 });
    index.set("b", { x: 100, y: 100, width: 10, height: 10 });
    assert.deepEqual(index.near({ x: 22, y: 15 }, 3), ["a"]);
    assert.deepEqual(index.near({ x: 22, y: 15 }, 1), []);
    assert.deepEqual(index.remove("a"), { x: 10, y: 10, width: 10, height: 10 });
    assert.equal(index.remove("a"), undefined);
    assert.deepEqual(index.near({ x: 15, y: 15 }, 0), []);
  });

  test("lists objects outside the map, at negative coordinates too, in their own image tiles", () => {
    const index = new ObjectIndex();
    index.set("out", { x: -100, y: 5000, width: 10, height: 10 });
    assert.deepEqual([...index.inChunk(-1, 9)], ["out"]);
    assert.deepEqual([...index.inChunk(0, 9)], []);
  });

  test("lists an object larger than 4,096 image tiles as touching every tile", () => {
    const index = new ObjectIndex();
    index.set("huge", { x: -1e6, y: -1e6, width: 2e6, height: 2e6 });
    assert.deepEqual([...index.inChunk(123, -456)], ["huge"]);
    assert.deepEqual(index.near({ x: 5, y: 5 }, 0), ["huge"]);
    index.remove("huge");
    assert.deepEqual([...index.inChunk(123, -456)], []);
  });
});
