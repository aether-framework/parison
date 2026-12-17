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
 * Tests of the map geometry in every orientation, and of drawing the module's corpus maps of each orientation and an
 * infinite map: tiles land at the map pixels Tiled puts them, in Tiled's order, and the cell under a point is found.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { describe, test } from "node:test";

import { destination, fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "./fake.test-support.ts";
import type { FakeContext } from "./fake.test-support.ts";
import { applyAffine, invertAffine, MapGeometry } from "./orientation.ts";
import type { GridShape } from "./orientation.ts";
import { MapRenderer } from "./renderer.ts";
import { readCorpusMap } from "./tmx.test-support.ts";

/**
 * Returns the path of a corpus file of the module.
 *
 * @param name - the file's name in `corpus/features`
 * @returns the path
 */
function corpus(name: string): string {
  return fileURLToPath(new URL(`../../../../test/resources/corpus/features/${name}`, import.meta.url));
}

const ISOMETRIC: GridShape = { width: 4, height: 4, tileWidth: 32, tileHeight: 16, orientation: "isometric" };
const STAGGERED: GridShape = { width: 2, height: 2, tileWidth: 32, tileHeight: 16, orientation: "staggered", staggerAxis: "x", staggerIndex: "even" };
const HEXAGONAL: GridShape = { width: 3, height: 3, tileWidth: 28, tileHeight: 24, orientation: "hexagonal", hexSideLength: 14, staggerAxis: "y", staggerIndex: "odd" };
const HEX_X: GridShape = { width: 3, height: 3, tileWidth: 24, tileHeight: 28, orientation: "hexagonal", hexSideLength: 14, staggerAxis: "x", staggerIndex: "odd" };

describe("cells in map pixels", () => {
  test("orthogonal: a grid of rectangles, negative cells too", () => {
    const geometry = new MapGeometry({ width: 4, height: 4, tileWidth: 16, tileHeight: 8 });
    assert.deepEqual(geometry.cellOrigin(3, 2), { x: 48, y: 16 });
    assert.deepEqual(geometry.cellOrigin(-1, -2), { x: -16, y: -16 });
    assert.deepEqual(geometry.pixelBounds(), { x: 0, y: 0, width: 64, height: 32 });
  });

  test("isometric: diamonds from a top corner half the map's height in cells to the right", () => {
    const geometry = new MapGeometry(ISOMETRIC);
    assert.deepEqual(geometry.cellOrigin(0, 0), { x: 48, y: 0 });
    assert.deepEqual(geometry.cellOrigin(3, 0), { x: 96, y: 24 });
    assert.deepEqual(geometry.cellOrigin(0, 3), { x: 0, y: 24 });
    assert.deepEqual(geometry.cellOrigin(3, 3), { x: 48, y: 48 });
    assert.deepEqual(geometry.pixelBounds(), { x: 0, y: 0, width: 128, height: 64 });
    assert.deepEqual(geometry.cellPolygon(0, 0), [{ x: 64, y: 0 }, { x: 80, y: 8 }, { x: 64, y: 16 }, { x: 48, y: 8 }]);
  });

  test("staggered along x, even columns shifted down by half a cell", () => {
    const geometry = new MapGeometry(STAGGERED);
    assert.deepEqual(geometry.cellOrigin(0, 0), { x: 0, y: 8 });
    assert.deepEqual(geometry.cellOrigin(1, 0), { x: 16, y: 0 });
    assert.deepEqual(geometry.cellOrigin(0, 1), { x: 0, y: 24 });
    assert.deepEqual(geometry.cellOrigin(1, 1), { x: 16, y: 16 });
    assert.deepEqual(geometry.pixelBounds(), { x: 0, y: 0, width: 48, height: 40 });
  });

  test("hexagonal along y, odd rows shifted right, rows a side and an offset apart", () => {
    const geometry = new MapGeometry(HEXAGONAL);
    assert.deepEqual(geometry.cellOrigin(0, 0), { x: 0, y: 0 });
    assert.deepEqual(geometry.cellOrigin(2, 0), { x: 56, y: 0 });
    assert.deepEqual(geometry.cellOrigin(0, 1), { x: 14, y: 19 });
    assert.deepEqual(geometry.cellOrigin(2, 2), { x: 56, y: 38 });
    assert.deepEqual(geometry.cellOrigin(-1, -1), { x: -14, y: -19 });
    assert.deepEqual(geometry.pixelBounds(), { x: 0, y: 0, width: 98, height: 62 });
    assert.deepEqual(geometry.cellPolygon(0, 0), [
      { x: 14, y: 0 }, { x: 28, y: 5 }, { x: 28, y: 19 }, { x: 14, y: 24 }, { x: 0, y: 19 }, { x: 0, y: 5 },
    ]);
  });

  test("hexagonal along x, odd columns shifted down, columns a side and an offset apart", () => {
    const geometry = new MapGeometry(HEX_X);
    assert.deepEqual(geometry.cellOrigin(1, 0), { x: 19, y: 14 });
    assert.deepEqual(geometry.cellOrigin(2, 1), { x: 38, y: 28 });
    assert.deepEqual(geometry.pixelBounds(), { x: 0, y: 0, width: 62, height: 98 });
  });

  test("evens odd cell sizes on staggered and hexagonal maps, as Tiled does", () => {
    const geometry = new MapGeometry({ ...STAGGERED, tileWidth: 33, tileHeight: 17 });
    assert.deepEqual([geometry.cellWidth, geometry.cellHeight], [32, 16]);
  });
});

describe("the cell under a point", () => {
  for (const [name, shape] of [
    ["orthogonal", { width: 4, height: 4, tileWidth: 16, tileHeight: 8 }],
    ["isometric", ISOMETRIC],
    ["staggered", STAGGERED],
    ["staggered along y, odd", { ...STAGGERED, staggerAxis: "y", staggerIndex: "odd" }],
    ["hexagonal along y", HEXAGONAL],
    ["hexagonal along x", HEX_X],
  ] as const) {
    test(`${name}: is the cell whose outline holds the point, for every cell around the origin`, () => {
      const geometry = new MapGeometry(shape);
      for (let y = -4; y <= 4; y++) {
        for (let x = -4; x <= 4; x++) {
          const polygon = geometry.cellPolygon(x, y);
          const center = { x: polygon.reduce((sum, p) => sum + p.x, 0) / polygon.length, y: polygon.reduce((sum, p) => sum + p.y, 0) / polygon.length };
          assert.deepEqual(geometry.cellAt(center), { x, y }, `cell ${x},${y}`);
          // A point just inside the top corner of the outline belongs to the cell too.
          const top = polygon[0];
          assert.ok(top !== undefined);
          assert.deepEqual(geometry.cellAt({ x: top.x + (center.x - top.x) * 0.1, y: top.y + (center.y - top.y) * 0.1 }), { x, y }, `near the top of ${x},${y}`);
        }
      }
    });

    test(`${name}: a point low and right inside a cell, near any corner of its outline, is still that cell`, () => {
      const geometry = new MapGeometry(shape);
      for (let y = -3; y <= 3; y++) {
        for (let x = -3; x <= 3; x++) {
          const polygon = geometry.cellPolygon(x, y);
          const center = { x: polygon.reduce((sum, p) => sum + p.x, 0) / polygon.length, y: polygon.reduce((sum, p) => sum + p.y, 0) / polygon.length };
          polygon.forEach((corner, index) => {
            const near = { x: corner.x + (center.x - corner.x) * 0.05, y: corner.y + (center.y - corner.y) * 0.05 };
            assert.deepEqual(geometry.cellAt(near), { x, y }, `near corner ${String(index)} of ${String(x)},${String(y)}`);
          });
        }
      }
    });
  }

  test("lies on a finite map only within its size; an infinite map holds every cell", () => {
    assert.equal(new MapGeometry(ISOMETRIC).contains({ x: -1, y: 0 }), false);
    assert.equal(new MapGeometry({ ...ISOMETRIC, infinite: true }).contains({ x: -1, y: 0 }), true);
  });
});

describe("drawing order", () => {
  /**
   * Returns the cells a geometry visits in a range.
   *
   * @param shape - the grid
   * @returns the cells as `x,y`
   */
  const order = (shape: GridShape): string[] => {
    const cells: string[] = [];
    new MapGeometry(shape).forEachCell({ x0: 0, y0: 0, x1: 1, y1: 1 }, (x, y) => cells.push(`${x},${y}`));
    return cells;
  };

  test("orthogonal follows the render order", () => {
    const base = { width: 2, height: 2, tileWidth: 16, tileHeight: 16 };
    assert.deepEqual(order(base), ["0,0", "1,0", "0,1", "1,1"]);
    assert.deepEqual(order({ ...base, renderOrder: "right-up" }), ["0,1", "1,1", "0,0", "1,0"]);
    assert.deepEqual(order({ ...base, renderOrder: "left-down" }), ["1,0", "0,0", "1,1", "0,1"]);
    assert.deepEqual(order({ ...base, renderOrder: "left-up" }), ["1,1", "0,1", "1,0", "0,0"]);
  });

  test("isometric goes along the screen's rows, left to right", () => {
    assert.deepEqual(order(ISOMETRIC), ["0,0", "0,1", "1,0", "1,1"]);
  });

  test("staggered along x draws the shifted columns of a row after the others; along y row by row", () => {
    assert.deepEqual(order(STAGGERED), ["1,0", "0,0", "1,1", "0,1"]);
    assert.deepEqual(order(HEXAGONAL), ["0,0", "1,0", "0,1", "1,1"]);
  });

  test("ignores the render order on other orientations, as Tiled does", () => {
    assert.deepEqual(order({ ...HEXAGONAL, renderOrder: "left-up" }), ["0,0", "1,0", "0,1", "1,1"]);
  });
});

describe("objects of isometric maps", () => {
  test("are stored in cell heights along the diagonals and projected to map pixels", () => {
    const matrix = new MapGeometry(ISOMETRIC).objectMatrix();
    assert.deepEqual(applyAffine(matrix, { x: 16, y: 0 }), { x: 80, y: 8 });
    assert.deepEqual(applyAffine(matrix, { x: 0, y: 16 }), { x: 48, y: 8 });
    assert.deepEqual(applyAffine(invertAffine(matrix), { x: 80, y: 8 }), { x: 16, y: 0 });
    assert.deepEqual(new MapGeometry(ISOMETRIC).defaultObjectAlignment(), "bottom");
    assert.deepEqual(new MapGeometry(HEXAGONAL).objectMatrix(), [1, 0, 0, 1, 0, 0]);
  });
});

/**
 * Draws a corpus map and returns the tile rectangles the image tile at the origin received, in order.
 *
 * @param name - the corpus file
 * @param camera - the camera
 * @param image - which surface holds the image tile asked about, by order of creation
 * @returns the renderer and the tile rectangles in map pixels of that image
 */
function drawCorpus(name: string, camera = { x: 0, y: 0, zoom: 1 }, image = 0): { renderer: MapRenderer; rects: string[] } {
  const map = readCorpusMap(corpus(name));
  const cells = new MemoryCells();
  for (const [key, gid] of map.cells) {
    const [x, y] = key.split(",").map(Number);
    cells.put(x ?? 0, y ?? 0, gid);
  }
  const surfaces = fakeSurfaces();
  const renderer = new MapRenderer({
    map: {
      ...map.shape,
      parallaxOriginX: 0,
      parallaxOriginY: 0,
      backgroundColor: null,
      layers: [{ kind: "tiles", id: "layer", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells }],
    },
    tilesets: [{
      firstGid: 1,
      tileWidth: map.tileset.tileWidth,
      tileHeight: map.tileset.tileHeight,
      columns: 8,
      tileCount: 64,
      margin: 0,
      spacing: 0,
      image: { base: fakeImage("sheet", 8 * map.tileset.tileWidth, 8 * map.tileset.tileHeight) },
      offsetX: map.tileset.offsetX,
      offsetY: map.tileset.offsetY,
      tiles: new Map(),
    }],
    surfaces,
    baking: "main",
    now: fakeClock().now,
  });
  const view = fakeContext("view", 512, 512);
  renderer.render(view.context, camera, { width: 512, height: 512, pixelRatio: 1 });
  const baked: FakeContext | undefined = surfaces.made[image];
  assert.ok(baked !== undefined, "an image was baked");
  return {
    renderer,
    rects: baked.callsOf("drawImage").map(destination).map((rect) => `${rect.x},${rect.y} ${rect.width}x${rect.height}`),
  };
}

describe("the corpus maps", () => {
  test("isometric.tmx: diamonds at Tiled's positions with the tileset's offset, along the screen's rows", () => {
    const { rects, renderer } = drawCorpus("isometric.tmx");
    // Cell 0,0 first, then 0,1 left of 1,0 on the next row of the screen; 3,0 on the right, 0,3 on the left.
    assert.deepEqual(rects.slice(0, 3), ["48,8 32x16", "32,16 32x16", "64,16 32x16"]);
    assert.ok(rects.includes("96,32 32x16"));
    assert.ok(rects.includes("0,32 32x16"));
    assert.equal(rects.length, 12);
    assert.deepEqual(renderer.cellAt({ x: 64, y: 4 }, { x: 0, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 }), { x: 0, y: 0 });
    assert.deepEqual(renderer.cellAt({ x: 112, y: 32 }, { x: 0, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 }), { x: 3, y: 0 });
  });

  test("staggered.tmx: even columns shifted down, the shifted ones drawn after their row's others", () => {
    const { rects, renderer } = drawCorpus("staggered.tmx");
    assert.deepEqual(rects, ["0,8 32x16", "16,16 32x16", "0,24 32x16"]);
    assert.deepEqual(renderer.cellAt({ x: 32, y: 24 }, { x: 0, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 }), { x: 1, y: 1 });
  });

  test("hexagonal.tmx: odd rows shifted right, rows 19 pixels apart, drawn row by row whatever its render order", () => {
    const { rects, renderer } = drawCorpus("hexagonal.tmx");
    assert.deepEqual(rects, ["0,0 28x24", "28,0 28x24", "56,0 28x24", "42,19 28x24", "70,19 28x24", "0,38 28x24", "56,38 28x24"]);
    assert.deepEqual(renderer.cellAt({ x: 56, y: 31 }, { x: 0, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 }), { x: 1, y: 1 });
  });

  test("infinite.tmx: the chunk at -4,-4 is drawn and hit at negative coordinates", () => {
    const camera = { x: -128, y: -128, zoom: 1 };
    const { rects, renderer } = drawCorpus("infinite.tmx", camera, 1);
    assert.deepEqual(rects, ["448,448 16x16", "464,464 16x16"]);
    assert.deepEqual(renderer.cellAt({ x: 72, y: 72 }, camera, { width: 512, height: 512, pixelRatio: 1 }), { x: -4, y: -4 });
  });
});
