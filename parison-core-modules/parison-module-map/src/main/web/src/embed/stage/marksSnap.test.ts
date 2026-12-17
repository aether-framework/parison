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
 * Tests of where a mark on an embedded stage settles: feet stand on the cell the stage's handle says, in every map
 * orientation; a place wins over a cell only within reach; keys never get stuck; and the edge pulls only outward.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import { MapGeometry } from "../../render/orientation.ts";
import type { GridShape } from "../../render/orientation.ts";
import { edgeSpeed, EDGE_SPEED, footOf, markUnder, standsIn, stopAfter, stopUnder } from "./marksSnap.ts";
import type { MarkPlace, MarkStep } from "./marksSnap.ts";

/** The shape of an orthogonal map of 40 by 40 cells of 16 pixels. */
const ORTHOGONAL: GridShape = { orientation: "orthogonal", width: 40, height: 40, tileWidth: 16, tileHeight: 16, infinite: false, staggerAxis: "y", staggerIndex: "odd", hexSideLength: 0 };

/** A geometry of every orientation. */
const GEOMETRIES = [
  ORTHOGONAL,
  { ...ORTHOGONAL, orientation: "isometric", tileWidth: 32 },
  { ...ORTHOGONAL, orientation: "staggered", tileWidth: 32 },
  { ...ORTHOGONAL, orientation: "hexagonal", hexSideLength: 8 },
].map((shape) => new MapGeometry(shape as GridShape));

/** The orthogonal geometry. */
const SQUARE = new MapGeometry(ORTHOGONAL);

/** One cell to the right. */
const RIGHT: MarkStep = { dx: 1, dy: 0, far: false, fine: false };

/**
 * Makes a place.
 *
 * @param id - its id
 * @param x - where it is across
 * @param y - where it is down
 * @returns the place
 */
function place(id: string, x: number, y: number): MarkPlace {
  return { ref: { map: { document: "map" }, object: id }, name: id, at: { x, y }, cell: SQUARE.cellAt({ x, y }) };
}

describe("cells", () => {
  test("feet on a cell stand in that cell, in every orientation, and a drag from there by nothing stays", () => {
    const random = seeded(3);
    for (const geometry of GEOMETRIES) {
      for (let run = 0; run < 200; run++) {
        const cell = { x: Math.floor(random() * 60) - 10, y: Math.floor(random() * 60) - 10 };
        const foot = footOf(geometry, cell);
        assert.deepEqual(standsIn(geometry, foot), cell, geometry.orientation);
        const stop = stopUnder(geometry, foot, { snap: "cell", free: false, places: [], zoom: 1 });
        assert.deepEqual({ at: stop.to.at, cell: stop.to.cell }, { at: foot, cell }, geometry.orientation);
      }
    }
  });

  test("the arrows walk cell by cell and back again, in every orientation", () => {
    for (const geometry of GEOMETRIES) {
      let at = footOf(geometry, { x: 5, y: 6 });
      for (const [dx, dy, far] of [[1, 0, false], [0, 1, false], [1, 0, true], [-1, 0, true], [0, -1, false], [-1, 0, false]] as const) {
        at = stopAfter(geometry, at, { dx, dy, far, fine: false }, "cell", []).to.at;
      }
      assert.deepEqual(at, footOf(geometry, { x: 5, y: 6 }), geometry.orientation);
    }
  });

  test("a hand halfway to the next cell decides, up as well as down", () => {
    const under = (y: number): number | undefined => stopUnder(SQUARE, { x: 40, y }, { snap: "cell", free: false, places: [], zoom: 1 }).to.cell?.y;
    assert.deepEqual([under(48 - 7), under(48 + 7), under(48 + 9), under(48 - 9)], [2, 2, 3, 1]);
  });
});

describe("places", () => {
  const door = place("door", 100, 100);

  test("a place wins within twelve screen pixels, whatever the zoom, and only for marks that ask for it", () => {
    const at = (x: number, zoom: number, snap: "place" | "cell" = "place"): string | undefined => stopUnder(SQUARE, { x, y: 100 }, { snap, free: false, places: [door], zoom }).to.place?.object;
    assert.equal(at(112, 1), "door");
    assert.equal(at(113, 1), undefined);
    assert.equal(at(106, 2), "door");
    assert.equal(at(107, 2), undefined);
    assert.equal(at(100, 1, "cell"), undefined);
  });

  test("the nearest of several wins, and the mark stands at the place itself", () => {
    const stop = stopUnder(SQUARE, { x: 106, y: 100 }, { snap: "place", free: false, places: [door, place("well", 109, 100)], zoom: 1 });
    assert.deepEqual(stop.to, { at: { x: 109, y: 100 }, cell: { x: 6, y: 6 }, place: { map: { document: "map" }, object: "well" } });
  });

  test("moving freely settles on whole pixels and on nothing else", () => {
    const stop = stopUnder(SQUARE, { x: 100.4, y: 99.6 }, { snap: "place", free: true, places: [door], zoom: 1 });
    assert.deepEqual(stop.to, { at: { x: 100, y: 100 }, cell: { x: 6, y: 6 }, place: null });
  });

  test("keys settle on the place of the cell they reach and go on from its cell", () => {
    const corner = place("corner", 96, 96);
    const reached = stopAfter(SQUARE, footOf(SQUARE, { x: 5, y: 6 }), RIGHT, "place", [corner]);
    assert.equal(reached.to.place?.object, "corner");
    const on = stopAfter(SQUARE, reached.to.at, RIGHT, "place", [corner]);
    assert.deepEqual(on.to, { at: footOf(SQUARE, { x: 7, y: 6 }), cell: { x: 7, y: 6 }, place: null });
  });

  test("keys without snapping move by eight pixels, forty and one", () => {
    const from = { x: 50, y: 50 };
    assert.deepEqual(stopAfter(SQUARE, from, RIGHT, "none", []).to.at, { x: 58, y: 50 });
    assert.deepEqual(stopAfter(SQUARE, from, { ...RIGHT, far: true }, "none", []).to.at, { x: 90, y: 50 });
    assert.deepEqual(stopAfter(SQUARE, from, { ...RIGHT, fine: true }, "cell", []).to.at, { x: 51, y: 50 });
  });
});

describe("presses and edges", () => {
  test("the selected mark wins, then the nearest, then the one on top", () => {
    const mark = (id: string, distance: number, selected = false): { id: string; distance: number; selected: boolean } => ({ id, distance, selected });
    assert.equal(markUnder([mark("a", 9, true), mark("b", 1)])?.id, "a");
    assert.equal(markUnder([mark("a", 2), mark("b", 8)])?.id, "a");
    assert.equal(markUnder([mark("a", 2), mark("b", 2)])?.id, "b");
    assert.equal(markUnder([]), null);
  });

  test("the view follows only near the edge, faster the further out", () => {
    const size = { width: 300, height: 200 };
    const middle = { x: 150, y: 100 };
    assert.deepEqual(edgeSpeed({ x: 200, y: 100 }, middle, size), { x: 0, y: 0 });
    assert.ok(edgeSpeed({ x: 290, y: 100 }, middle, size).x > 0);
    assert.ok(edgeSpeed({ x: 10, y: 100 }, middle, size).x < 0);
    assert.equal(edgeSpeed({ x: 150, y: 900 }, middle, size).y, EDGE_SPEED);
  });

  test("a mark taken close to the edge pulls the view only once it is moved further out", () => {
    const size = { width: 300, height: 200 };
    const pressed = { x: 290, y: 100 };
    assert.equal(edgeSpeed(pressed, pressed, size).x, 0);
    assert.equal(edgeSpeed({ x: 285, y: 100 }, pressed, size).x, 0);
    assert.ok(edgeSpeed({ x: 298, y: 100 }, pressed, size).x > 0);
  });
});
