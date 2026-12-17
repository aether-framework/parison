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
 * Tests of the geometry of marking terrains on a tile.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { placeAt, placesInReadingOrder, terrainColor, tracePlace, wholeTile } from "./terrain.ts";

describe("terrain marks", () => {
  test("a point names the corner, the edge or, on a mixed set, the place of the three by three grid it lies in", () => {
    assert.equal(placeAt("corner", 0.1, 0.1), 7);
    assert.equal(placeAt("corner", 0.9, 0.1), 1);
    assert.equal(placeAt("corner", 0.9, 0.9), 3);
    assert.equal(placeAt("corner", 0.1, 0.9), 5);
    assert.equal(placeAt("edge", 0.5, 0.1), 0);
    assert.equal(placeAt("edge", 0.9, 0.5), 2);
    assert.equal(placeAt("edge", 0.5, 0.95), 4);
    assert.equal(placeAt("edge", 0.05, 0.5), 6);
    assert.equal(placeAt("mixed", 0.1, 0.1), 7);
    assert.equal(placeAt("mixed", 0.5, 0.1), 0);
    assert.equal(placeAt("mixed", 0.5, 0.5), null);
    assert.equal(placeAt("mixed", 0.1, 0.5), 6);
  });

  test("a whole tile is every place of the set's kind", () => {
    assert.deepEqual(wholeTile("corner", 2), [0, 2, 0, 2, 0, 2, 0, 2]);
    assert.deepEqual(wholeTile("edge", 1), [1, 0, 1, 0, 1, 0, 1, 0]);
    assert.deepEqual(wholeTile("mixed", 3), [3, 3, 3, 3, 3, 3, 3, 3]);
  });

  test("traces a corner as a quarter and an edge as a triangle toward the middle", () => {
    const points: [number, number][] = [];
    const path = { moveTo: (x: number, y: number) => points.push([x, y]), lineTo: (x: number, y: number) => points.push([x, y]), closePath: () => undefined };
    tracePlace(path, "corner", 3);
    assert.deepEqual(points, [
      [0.5, 0.5],
      [1, 0.5],
      [1, 1],
      [0.5, 1],
    ]);
    points.length = 0;
    tracePlace(path, "edge", 0);
    assert.deepEqual(points, [
      [0, 0],
      [1, 0],
      [0.5, 0.5],
    ]);
  });

  test("lists a tile's places top left first, as people read it", () => {
    assert.deepEqual(placesInReadingOrder("corner"), [7, 1, 5, 3]);
    assert.deepEqual(placesInReadingOrder("edge"), [0, 6, 2, 4]);
    assert.equal(placesInReadingOrder("mixed").length, 8);
  });

  test("reads Tiled's colors with and without alpha", () => {
    assert.equal(terrainColor("#ff0000"), "#ff0000");
    assert.equal(terrainColor("#80112233"), "#112233");
    assert.equal(terrainColor("red"), "#808080");
    assert.equal(terrainColor(undefined), "#808080");
  });
});
