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
 * Tests of the painter: recorded calls with their words, world and screen sizes, semantic colors, label placement
 * and hits.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { fakeContext, fakeImage } from "./fake.test-support.ts";
import {
  DARK_THEME,
  LIGHT_THEME,
  MapPainter,
  MIN_LABEL_SIZE,
  cssOf,
  describeItem,
  drawScreenItems,
  drawWorldItems,
  isWorldSized,
  itemHits,
  placeLabels,
} from "./painter.ts";
import type { PaintItem } from "./painter.ts";
import { MapGeometry } from "./orientation.ts";
import { TileAtlas } from "./layers/tiles.ts";

const GEOMETRY = new MapGeometry({ width: 64, height: 64, tileWidth: 16, tileHeight: 16 });

const ATLAS = new TileAtlas([{
  firstGid: 1,
  tileWidth: 16,
  tileHeight: 16,
  columns: 1,
  tileCount: 1,
  margin: 0,
  spacing: 0,
  image: fakeImage("sheet", 16, 16),
  offsetX: 0,
  offsetY: 0,
  tiles: new Map(),
}], 16, 16);

/**
 * Measures six tenths of the size per character, as the fake context does.
 *
 * @param text - the text
 * @param size - the size
 * @returns the width
 */
function measure(text: string, size: number): number {
  return text.length * size * 0.6;
}

describe("the painter", () => {
  test("records every kind of call with its words", () => {
    const painter = new MapPainter(GEOMETRY);
    painter.cell(2, 3, { fill: "progress", description: "Walkable" });
    painter.polygon([{ x: 0, y: 0 }, { x: 10, y: 0 }, { x: 0, y: 10 }], { stroke: "accent", description: "Forage area: apples" });
    painter.path([{ x: 0, y: 0 }, { x: 10, y: 10 }], { stroke: "ink", description: "Route of Ada" });
    painter.circle({ x: 5, y: 5 }, 40, { fill: { css: "#ffcc00" }, opacity: 0.3, description: "Lantern light" });
    painter.icon({ paths: ["M0 0h24"] }, { x: 1, y: 1 }, { description: "Spot of Ada" });
    painter.sprite(1, { x: 0, y: 16 }, { description: "Barrel" });
    painter.label("Ada", { x: 1, y: 1 });
    assert.deepEqual(painter.items.map((item) => item.kind), ["rect", "polygon", "polygon", "circle", "icon", "sprite", "label"]);
    assert.deepEqual(painter.items[0]?.kind === "rect" ? painter.items[0].rect : null, { x: 32, y: 48, width: 16, height: 16 });
    assert.deepEqual(painter.items.map(describeItem), ["Walkable", "Forage area: apples", "Route of Ada", "Lantern light", "Spot of Ada", "Barrel", "Ada"]);
    assert.deepEqual(painter.items.map(isWorldSized), [true, true, true, true, false, true, false]);
  });

  test("draws a cell in its own shape: a diamond on an isometric map, a hexagon on a hexagonal one", () => {
    const iso = new MapPainter(new MapGeometry({ width: 4, height: 4, tileWidth: 32, tileHeight: 16, orientation: "isometric" }));
    iso.cell(0, 0, { fill: "accent", description: "Start" });
    const hex = new MapPainter(new MapGeometry({ width: 3, height: 3, tileWidth: 28, tileHeight: 24, orientation: "hexagonal", hexSideLength: 14 }));
    hex.cell(0, 0, { fill: "accent", description: "Start" });
    const [diamond] = iso.items;
    const [hexagon] = hex.items;
    assert.deepEqual(diamond?.kind === "polygon" ? diamond.points : null, [{ x: 64, y: 0 }, { x: 80, y: 8 }, { x: 64, y: 16 }, { x: 48, y: 8 }]);
    assert.equal(hexagon?.kind === "polygon" ? hexagon.points.length : 0, 6);
  });

  test("refuses items without words, and malformed shapes", () => {
    const painter = new MapPainter(GEOMETRY);
    assert.throws(() => painter.rect({ x: 0, y: 0, width: 1, height: 1 }, { fill: "ink", description: "  " }), /needs a description/);
    assert.throws(() => painter.polygon([{ x: 0, y: 0 }, { x: 1, y: 1 }], { description: "x" }), /at least three points/);
    assert.throws(() => painter.path([{ x: 0, y: 0 }], { description: "x" }), /at least two points/);
    assert.throws(() => painter.circle({ x: 0, y: 0 }, -1, { description: "x" }), /at least 0/);
    painter.label(" ", { x: 0, y: 0 });
    assert.equal(painter.items.length, 0);
  });

  test("copies the points it is given", () => {
    const painter = new MapPainter(GEOMETRY);
    const at = { x: 1, y: 2 };
    painter.label("A", at);
    at.x = 99;
    assert.deepEqual(painter.items[0]?.kind === "label" ? painter.items[0].at : null, { x: 1, y: 2 });
  });
});

describe("colors", () => {
  test("resolve by meaning in each theme, and CSS as given", () => {
    assert.equal(cssOf("accent", LIGHT_THEME), "#145ec1");
    assert.equal(cssOf("accent", DARK_THEME), "#2a71d6");
    assert.equal(cssOf("missing", LIGHT_THEME), "#ea52a8");
    assert.equal(cssOf({ css: "#010203" }, DARK_THEME), "#010203");
  });
});

describe("drawing items", () => {
  test("draws shapes in world space with outlines of screen-pixel width, and skips icons and labels", () => {
    const painter = new MapPainter(GEOMETRY);
    painter.rect({ x: 0, y: 0, width: 32, height: 32 }, { fill: "done", stroke: "ink", lineWidth: 2, dashed: true, opacity: 0.5, description: "Done" });
    painter.label("A", { x: 0, y: 0 });
    painter.sprite(1, { x: 0, y: 16 }, { description: "Barrel" });
    painter.sprite(7, { x: 0, y: 16 }, { description: "Missing tile" });
    const { fake, context } = fakeContext("c", 100, 100);
    drawWorldItems(context, painter.items, LIGHT_THEME, ATLAS, 0.5);
    const fill = fake.callsOf("fill")[0];
    assert.equal(fill?.fill, "#40a252");
    assert.equal(fill?.alpha, 0.5);
    assert.deepEqual(fake.callsOf("setLineDash")[0]?.args, [[4, 3]]);
    assert.equal(fake.lineWidth, 1);
    assert.equal(fake.callsOf("drawImage").length, 1);
    assert.equal(fake.callsOf("fillText").length, 0);
    assert.equal(fake.callsOf("fillRect").length, 4);
  });

  test("draws labels on a halo of the paper color, in device pixels", () => {
    const { fake, context } = fakeContext("c", 200, 200);
    const label: Extract<PaintItem, { kind: "label" }> = { kind: "label", text: "Ada", at: { x: 50, y: 50 }, style: { color: "accent" } };
    const placed = placeLabels([label], { x: 0, y: 0, zoom: 1 }, 100, 100, measure);
    drawScreenItems(context, [], placed, { x: 0, y: 0, zoom: 1 }, 2, DARK_THEME);
    assert.equal(fake.callsOf("strokeText")[0]?.transform[0], 2);
    assert.equal(fake.strokeStyle, DARK_THEME.colors.paper);
    assert.equal(fake.callsOf("fillText")[0]?.fill, DARK_THEME.colors.accent);
  });
});

describe("placing labels", () => {
  /**
   * Makes a label.
   *
   * @param text - the text
   * @param x - its world x
   * @param priority - its priority
   * @param minZoom - its zoom limit
   * @returns the label
   */
  const label = (text: string, x: number, priority = 0, minZoom?: number): Extract<PaintItem, { kind: "label" }> => ({
    kind: "label",
    text,
    at: { x, y: 100 },
    style: { priority, ...(minZoom === undefined ? {} : { minZoom }) },
  });

  test("places higher priority first and leaves out a label that would overlap", () => {
    const placed = placeLabels([label("Bakery", 100), label("Well", 110, 2), label("Inn", 300)], { x: 0, y: 0, zoom: 1 }, 1000, 1000, measure);
    assert.deepEqual(placed.map((item) => item.item.text), ["Well", "Inn"]);
  });

  test("hides labels below their zoom limit instead of shrinking them, and those outside the view", () => {
    const camera = { x: 0, y: 0, zoom: 0.2 };
    const placed = placeLabels([label("Far", 100), label("Always", 100, 0, 0), label("Outside", 99_999, 0, 0)], camera, 1000, 1000, measure);
    assert.deepEqual(placed.map((item) => item.item.text), ["Always"]);
    assert.equal(placed[0]?.box.height, 12 + 4);
  });

  test("never draws a label smaller than the minimum size", () => {
    const placed = placeLabels([{ kind: "label", text: "Tiny", at: { x: 10, y: 50 }, style: { size: 6 } }], { x: 0, y: 0, zoom: 1 }, 100, 100, measure);
    assert.equal(placed[0]?.box.height, MIN_LABEL_SIZE + 4);
  });
});

describe("hits", () => {
  test("find circles, closed polygons, paths near their line, and icons by their screen size", () => {
    const painter = new MapPainter(GEOMETRY);
    painter.circle({ x: 0, y: 0 }, 10, { description: "c" });
    painter.polygon([{ x: 0, y: 0 }, { x: 100, y: 0 }, { x: 0, y: 100 }], { description: "p" });
    painter.path([{ x: 0, y: 0 }, { x: 100, y: 0 }], { description: "r" });
    painter.icon({ paths: [] }, { x: 200, y: 200 }, { size: 16, description: "i" });
    const [circle, polygon, path, icon] = painter.items as PaintItem[];
    const hits = (item: PaintItem | undefined, x: number, y: number, zoom = 1): boolean =>
      item !== undefined && itemHits(item, { x, y }, ATLAS, zoom, measure, 2);
    assert.equal(hits(circle, 7, 7), true);
    assert.equal(hits(circle, 9, 9), false);
    assert.equal(hits(polygon, 20, 20), true);
    assert.equal(hits(polygon, 60, 60), false);
    assert.equal(hits(path, 50, 1.5), true);
    assert.equal(hits(path, 50, 3), false);
    assert.equal(hits(icon, 207, 207), true);
    assert.equal(hits(icon, 207, 207, 2), false);
  });
});
