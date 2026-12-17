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
 * Checks where characters stand at a minute against the server's rule, and that the overlay draws only what the view
 * shows.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { SimulatedDayJson, SimulatedSpanJson } from "../../schedule/model/wire.ts";

import { figureRect, figuresOn, footOf, footPoint, inView, lookDirection, mapAt, movingAt, positionAt, splitPlace } from "./whereabouts.ts";
import type { MapGrid, PixelRect } from "./whereabouts.ts";

/** A map of 16 by 16 pixel cells. */
const GRID: MapGrid = { id: "m1", orientation: "orthogonal", tileWidth: 16, tileHeight: 16 };

/**
 * Makes a span.
 *
 * @param over - what differs from a stay
 * @returns the span
 */
function span(over: Partial<SimulatedSpanJson>): SimulatedSpanJson {
  return { walking: false, from: 0, until: 0, late: 0, cost: 0, stretches: [], ...over };
}

/**
 * Makes a simulated day.
 *
 * @param character - the character
 * @param spans - its spans
 * @returns the day
 */
function day(character: string, spans: readonly SimulatedSpanJson[]): SimulatedDayJson {
  return { character, reused: [], spans, misses: [] };
}

/** Stays at the bakery till 8:00, walks three cells (one through a door) till 8:30, then stays at the well. */
const BAKER = day("baker", [
  span({ from: 0, until: 480, stop: "s1", place: "m1#bakery", cell: { x: 2, y: 3 }, facing: "SOUTH", activity: "c#bake" }),
  span({
    walking: true,
    from: 480,
    until: 510,
    stop: "s2",
    stretches: [
      { map: "m1", cells: [{ x: 2, y: 3 }, { x: 3, y: 3 }] },
      { map: "m2", cells: [{ x: 0, y: 0 }] },
    ],
  }),
  span({ from: 510, until: 1440, stop: "s2", place: "m2#well", cell: { x: 0, y: 0 } }),
]);

test("a visit stands on its cell and faces its stop's direction", () => {
  const where = positionAt(BAKER, 100);
  assert.ok(where !== null);
  assert.deepEqual([where.map, where.cell, where.walking, where.place, where.activity], ["m1", { x: 2, y: 3 }, false, "m1#bakery", "c#bake"]);
  assert.equal(lookDirection(where), "south");
});

test("a walk advances through its cells by the share of its time, across maps", () => {
  // Three cells over thirty minutes: index = floor(elapsed * 2 / 30).
  assert.deepEqual(positionAt(BAKER, 480)?.cell, { x: 2, y: 3 });
  const start = positionAt(BAKER, 480);
  assert.ok(start !== null);
  assert.equal(lookDirection(start), "east");
  assert.deepEqual(positionAt(BAKER, 495)?.cell, { x: 3, y: 3 });
  assert.equal(positionAt(BAKER, 495)?.map, "m1");
  assert.equal(positionAt(BAKER, 495)?.next, null, "the next cell lies on another map");
  assert.equal(positionAt(BAKER, 509)?.map, "m1");
  assert.equal(positionAt(BAKER, 510)?.map, "m2");
});

test("a minute outside every span places nobody", () => {
  assert.equal(positionAt(BAKER, 1440), null);
  assert.equal(positionAt(day("x", []), 0), null);
});

test("a walk of one cell or no time does not divide by zero", () => {
  const still = day("x", [span({ walking: true, from: 10, until: 10, stretches: [{ map: "m1", cells: [{ x: 1, y: 1 }] }] })]);
  assert.equal(positionAt(still, 10), null, "an empty span covers no minute");
  const one = day("x", [span({ walking: true, from: 10, until: 11, stretches: [{ map: "m1", cells: [{ x: 1, y: 1 }] }] })]);
  assert.deepEqual(positionAt(one, 10)?.cell, { x: 1, y: 1 });
  const none = day("x", [span({ walking: true, from: 10, until: 20, stretches: [] })]);
  assert.equal(positionAt(none, 12), null);
});

test("a visit without a place or with a malformed one places nobody", () => {
  assert.equal(positionAt(day("x", [span({ from: 0, until: 5, cell: { x: 0, y: 0 } })]), 1), null);
  assert.equal(positionAt(day("x", [span({ from: 0, until: 5, place: "#o", cell: { x: 0, y: 0 } })]), 1), null);
  assert.equal(splitPlace("m#"), null);
  assert.deepEqual(splitPlace("m#o#p"), { map: "m", object: "o#p" });
});

test("only the characters on the map are listed, in their order", () => {
  const smith = day("smith", [span({ from: 0, until: 1440, place: "m1#forge", cell: { x: 9, y: 9 } })]);
  assert.deepEqual(figuresOn([BAKER, smith], "m1", 100).map((where) => where.character), ["baker", "smith"]);
  assert.deepEqual(figuresOn([BAKER, smith], "m1", 600).map((where) => where.character), ["smith"]);
  assert.deepEqual(figuresOn([BAKER, smith], "m2", 600).map((where) => where.character), ["baker"]);
});

test("a figure's feet stand at the bottom middle of its cell", () => {
  assert.deepEqual(footPoint({ x: 2, y: 3 }, GRID), { x: 40, y: 64 });
  assert.equal(footPoint({ x: 2, y: 3 }, { ...GRID, orientation: "isometric" }), null);
  assert.deepEqual(figureRect({ x: 40, y: 64 }, 16, 32), { x: 32, y: 32, width: 16, height: 32 });
});

test("culling keeps every figure that touches the view and drops every one that does not", () => {
  const view: PixelRect = { x: 100, y: 100, width: 200, height: 100 };
  const cells = [];
  for (let y = 0; y < 30; y++) for (let x = 0; x < 30; x++) cells.push({ x, y });
  const rect = (cell: { x: number; y: number }): PixelRect => figureRect(footPoint(cell, GRID) ?? { x: NaN, y: NaN }, 16, 32);
  const kept = new Set(inView(cells, rect, view));
  for (const cell of cells) {
    const r = rect(cell);
    const touches = r.x <= 300 && r.x + r.width >= 100 && r.y <= 200 && r.y + r.height >= 100;
    assert.equal(kept.has(cell), touches, `cell ${String(cell.x)},${String(cell.y)}`);
  }
  // A tall figure whose feet stand below the view still shows its head.
  assert.equal(inView([{ x: 10, y: 13 }], rect, view).length, 1);
  assert.equal(inView([{ x: 10, y: 14 }], rect, view).length, 0);
});

test("a smooth walk lies between two cells by the share of the minute, a stepped one stands on the cell", () => {
  // Cells (2,3) -> (3,3) on m1, then (0,0) on m2; three cells over thirty minutes, a step every fifteen minutes.
  const smooth = movingAt(BAKER, 487.5, true);
  assert.ok(smooth !== null);
  assert.deepEqual([smooth.where.cell, smooth.where.next, smooth.along], [{ x: 2, y: 3 }, { x: 3, y: 3 }, 0.5]);
  assert.deepEqual(footOf(smooth, GRID), { x: 48, y: 64 });
  const stepped = movingAt(BAKER, 487.5, false);
  assert.ok(stepped !== null);
  assert.equal(stepped.along, 0);
  assert.deepEqual(footOf(stepped, GRID), { x: 40, y: 64 });
  assert.deepEqual(stepped.where, positionAt(BAKER, 487), "a stepped position is the server's position of the minute");
});

test("a smooth walk never slides toward a cell on another map: it stands on its cell until the door", () => {
  const before = movingAt(BAKER, 505, true);
  assert.ok(before !== null);
  assert.deepEqual([before.where.map, before.where.cell, before.where.next, before.along], ["m1", { x: 3, y: 3 }, null, 0]);
  const after = movingAt(BAKER, 509.9, true);
  assert.ok(after !== null);
  assert.equal(after.where.map, "m1");
  const through = movingAt(BAKER, 510, true);
  assert.ok(through !== null);
  assert.deepEqual([through.where.map, through.where.place], ["m2", "m2#well"]);
});

test("the map of a minute is the map its span stands on, else the nearest one before it, else the first", () => {
  assert.equal(mapAt(BAKER, 100), "m1");
  assert.equal(mapAt(BAKER, 600), "m2");
  const gap = day("gap", [span({ from: 300, until: 400, place: "m1#a", cell: { x: 0, y: 0 } }), span({ from: 500, until: 600, place: "m2#b", cell: { x: 0, y: 0 } })]);
  assert.equal(mapAt(gap, 450), "m1", "between spans the last map stays");
  assert.equal(mapAt(gap, 100), "m1", "before the day the first map shows");
  assert.equal(mapAt(gap, 700), "m2");
  assert.equal(mapAt(day("none", []), 100), null);
  assert.equal(mapAt(day("nowhere", [span({ from: 0, until: 100 })]), 50), null, "a span without a place names no map");
});
