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
 * Checks what the overlay of characters draws: it follows the clock, draws only what the view shows, draws sheet
 * looks with a frame of the rig, rings the visitors of the marked place, and says who is under the pointer.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { ImageFrame, ImageStyle, MapPainter, PaintImage, WorldPoint } from "@parison-api/core.map";

import type { RigJson } from "../../appearance/compose/compose.ts";
import type { SimulatedDayJson } from "../../schedule/model/wire.ts";

import { drawCharacters, hitCharacters, placeFigures, stageFigure } from "./figures.ts";
import type { CharactersOnMap } from "./figures.ts";

/** A drawn item. */
interface Drawn {
  /** The painter's method. */
  readonly kind: string;
  /** Where. */
  readonly at: WorldPoint;
  /** The description. */
  readonly description: string;
  /** The frame of an image. */
  readonly frame?: ImageFrame | null;
}

/**
 * Makes a painter that records what is drawn.
 *
 * @returns the painter and its record
 */
function recorder(): { readonly painter: MapPainter; readonly drawn: Drawn[] } {
  const drawn: Drawn[] = [];
  const ignore = (): void => undefined;
  const painter = {
    cell: ignore,
    rect: ignore,
    polygon: ignore,
    path: ignore,
    icon: ignore,
    sprite: ignore,
    tile: ignore,
    circle: (at: WorldPoint, _radius: number, style: { readonly description: string }) => drawn.push({ kind: "circle", at, description: style.description }),
    label: (_text: string, at: WorldPoint, style?: { readonly description?: string }) => drawn.push({ kind: "label", at, description: style?.description ?? "" }),
    image: (_source: PaintImage, frame: ImageFrame | null, at: WorldPoint, style: ImageStyle) => drawn.push({ kind: "image", at, description: style.description, frame }),
  } as unknown as MapPainter;
  return { painter, drawn };
}

/** The baker stays at the bakery till 8:00 and walks east to the well by 8:20. */
const BAKER: SimulatedDayJson = {
  character: "baker",
  reused: [],
  misses: [],
  spans: [
    { walking: false, from: 0, until: 480, stop: "s1", place: "m1#bakery", cell: { x: 2, y: 2 }, late: 0, cost: 0, stretches: [] },
    { walking: true, from: 480, until: 500, stop: "s2", late: 0, cost: 0, stretches: [{ map: "m1", cells: [{ x: 2, y: 2 }, { x: 3, y: 2 }, { x: 4, y: 2 }] }] },
    { walking: false, from: 500, until: 1440, stop: "s2", place: "m1#well", cell: { x: 4, y: 2 }, late: 0, cost: 0, stretches: [] },
  ],
};

/** A rig of 16 by 32 frames with a still and a walking animation. */
const RIG = {
  frameWidth: 16,
  frameHeight: 32,
  columns: 4,
  foot: { x: 4, y: 28, width: 8, height: 4 },
  directions: [
    { key: "south", name: "South" },
    { key: "east", name: "East" },
  ],
  animations: [
    { key: "idle", name: "Idle", first: 0, frames: 1, durations: [100], directions: ["south", "east"], loop: true },
    { key: "walk", name: "Walk", first: 1, frames: 3, durations: [100], directions: ["south", "east"], loop: true },
  ],
  bodyTypes: [],
  slots: [],
  parts: [],
  rules: [],
  palettes: [],
} as unknown as RigJson;

/**
 * Makes the overlay's data.
 *
 * @param over - what differs
 * @returns the data
 */
function data(over: Partial<CharactersOnMap>): CharactersOnMap {
  return {
    grid: { id: "m1", orientation: "orthogonal", tileWidth: 16, tileHeight: 16 },
    days: [BAKER],
    minute: 100,
    names: new Map([["baker", "Baker"]]),
    looks: new Map(),
    misses: new Map(),
    markers: [],
    mark: null,
    words: { figure: (name) => name, doing: (where) => (where.walking ? "On the way" : "Here"), stop: (marker) => `Stop of ${marker.name}`, miss: (name, reason) => `${name}: ${reason}` },
    ...over,
  };
}

/** A view over the whole small map. */
const ALL = { x: 0, y: 0, width: 512, height: 512 };

test("the overlay follows the clock: the figure stands at the bakery, walks, and stands at the well", () => {
  const at = (minute: number): WorldPoint | undefined => {
    const { painter, drawn } = recorder();
    drawCharacters(painter, ALL, data({ minute }), 0);
    return drawn.find((each) => each.kind === "circle")?.at;
  };
  assert.deepEqual(at(100), { x: 40, y: 43 });
  assert.deepEqual(at(490), { x: 56, y: 43 });
  assert.deepEqual(at(600), { x: 72, y: 43 });
});

test("only figures in view are drawn", () => {
  const { painter, drawn } = recorder();
  drawCharacters(painter, { x: 200, y: 200, width: 100, height: 100 }, data({}), 0);
  assert.deepEqual(drawn, []);
});

test("a sheet look is drawn with a frame of its rig, walking frames following the time and the heading", () => {
  const looks = new Map([["baker", { image: null, rig: RIG }]]);
  const { painter, drawn } = recorder();
  drawCharacters(painter, ALL, data({ looks, minute: 485 }), 250);
  const image = drawn.find((each) => each.kind === "image");
  assert.ok(image !== undefined);
  assert.deepEqual(image.at, { x: 40, y: 48 }, "the feet stand on the cell's bottom middle");
  assert.ok(image.frame !== undefined && image.frame !== null);
  // Walking east, the third frame of the walk at 250 ms.
  const { painter: still, drawn: stood } = recorder();
  drawCharacters(still, ALL, data({ looks, minute: 100 }), 250);
  assert.notDeepEqual(stood.find((each) => each.kind === "image")?.frame, image.frame);
});

test("the visitors of the marked place are ringed, and the pointer finds the figure, else the stop", () => {
  const { painter, drawn } = recorder();
  drawCharacters(painter, ALL, data({ mark: "m1#bakery" }), 0);
  assert.equal(drawn.filter((each) => each.kind === "circle").length, 2, "a ring and the figure");
  const { painter: other, drawn: plain } = recorder();
  drawCharacters(other, ALL, data({ mark: "m1#well" }), 0);
  assert.equal(plain.filter((each) => each.kind === "circle").length, 1);
  assert.deepEqual(hitCharacters({ x: 40, y: 43 }, data({})), { label: "Baker", description: "Here" });
  const marker = { character: "baker", name: "Baker", stop: "s2", place: "m1#well", point: { x: 300, y: 300 }, home: null };
  assert.deepEqual(hitCharacters({ x: 301, y: 299 }, data({ markers: [marker] })), { label: "Stop of Baker" });
  assert.equal(hitCharacters({ x: 200, y: 200 }, data({ markers: [marker] })), null);
});

test("a figure without a drawable look is a dot that says why, on the map and under the pointer", () => {
  const misses = new Map([["baker", "noLook" as const]]);
  const { painter, drawn } = recorder();
  drawCharacters(painter, ALL, data({ misses }), 0);
  const dot = drawn.find((each) => each.kind === "circle");
  assert.ok(dot !== undefined);
  assert.equal(dot.description, "Baker · Baker: noLook");
  assert.deepEqual(hitCharacters({ x: 40, y: 43 }, data({ misses })), { label: "Baker", description: "Here · Baker: noLook" });
});

test("a figure with a composed look draws no dot and no reason", () => {
  const looks = new Map([["baker", { image: null, rig: RIG }]]);
  const { painter, drawn } = recorder();
  drawCharacters(painter, ALL, data({ looks, misses: new Map([["baker", "loading" as const]]) }), 0);
  assert.deepEqual(drawn.map((each) => each.kind), ["image"], "a look that is there wins over a stale reason");
  assert.equal(drawn[0]?.description, "Baker");
});

test("a figure for a map stage shows the same frame the overlay draws, and without a look no picture but its name", () => {
  const looks = new Map([["baker", { image: null, rig: RIG }]]);
  const { painter, drawn } = recorder();
  drawCharacters(painter, ALL, data({ looks, minute: 485 }), 250);
  const [placed] = placeFigures(data({ looks, minute: 485 }));
  assert.ok(placed !== undefined);
  const figure = stageFigure("baker", "Baker", placed, placed.look, 250);
  const image = drawn.find((each) => each.kind === "image");
  assert.deepEqual({ foot: figure.foot, frame: figure.frame }, { foot: image?.at, frame: image?.frame });
  assert.equal(figure.name, "Baker");
  assert.deepEqual(stageFigure("baker", "Baker", placed, undefined, 250), { id: "baker", name: "Baker", foot: placed.foot, image: null });
  // A rig without animations has no frame to show either.
  assert.deepEqual(stageFigure("baker", "Baker", placed, { image: null, rig: { ...RIG, animations: [] } }, 250), { id: "baker", name: "Baker", foot: placed.foot, image: null });
});
