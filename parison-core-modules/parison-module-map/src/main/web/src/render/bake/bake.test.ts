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
 * Tests of baking: which tiles a chunk draws and where, its neighbors' tall tiles, animated tiles left out, regions
 * repainted alone, and layers with an opacity or a tint.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { bakeChunk, chunkImageSize, ClosedImageError, scratchFrom } from "./bake.ts";
import type { BakeInput, BakeTileLayer } from "./bake.ts";
import { destination, fakeImage, fakeSurfaces, MemoryCells } from "../fake.test-support.ts";
import type { FakeContext } from "../fake.test-support.ts";
import { MISSING_COLOR, TileAtlas } from "../layers/tiles.ts";
import type { AtlasTile, AtlasTileset } from "../layers/tiles.ts";

const GRID = { width: 100, height: 100, tileWidth: 16, tileHeight: 16 };
const SHEET = fakeImage("sheet", 160, 160);
const TALL = fakeImage("tall", 16, 32);

/**
 * Makes the atlas of the tests: gids 1-100 from a sheet, 101 a tall tile, 3 animated.
 *
 * @returns the atlas
 */
function atlas(): TileAtlas {
  const sheet: AtlasTileset = {
    firstGid: 1,
    tileWidth: 16,
    tileHeight: 16,
    columns: 10,
    tileCount: 100,
    margin: 0,
    spacing: 0,
    image: SHEET,
    offsetX: 0,
    offsetY: 0,
    tiles: new Map<number, AtlasTile>([[2, { animation: [{ tileId: 2, duration: 100 }, { tileId: 3, duration: 100 }] }]]),
  };
  const tall: AtlasTileset = { ...sheet, firstGid: 101, columns: 0, tileCount: 1, image: null, tiles: new Map([[0, { image: TALL }]]) };
  return new TileAtlas([sheet, tall], 16, 16);
}

/**
 * Makes an input of one tile layer.
 *
 * @param cells - the layer's cells
 * @param fields - fields to change
 * @param layer - fields of the layer to change
 * @returns the input
 */
function input(cells: MemoryCells, fields: Partial<BakeInput> = {}, layer: Partial<BakeTileLayer> = {}): BakeInput {
  return {
    shape: GRID,
    imageX: 1,
    imageY: 1,
    level: 1,
    skipAnimated: true,
    layers: [{ kind: "tiles", read: (x, y) => cells.chunk(x, y), opacity: 1, tint: null, ...layer }],
    ...fields,
  };
}

/**
 * Returns the tiles a bake drew, as device rectangles in the chunk image.
 *
 * @param fake - the target
 * @returns the rectangles, in drawing order
 */
function drawn(fake: FakeContext): { readonly x: number; readonly y: number; readonly width: number; readonly height: number }[] {
  return fake.callsOf("drawImage").map(destination);
}

/**
 * Returns a surface a factory made.
 *
 * @param surfaces - the factory
 * @param index - the surface's place in the order they were made
 * @returns its fake context
 */
function made(surfaces: ReturnType<typeof fakeSurfaces>, index: number): FakeContext {
  const surface = surfaces.made[index];
  assert.ok(surface !== undefined, `no surface ${index}`);
  return surface;
}

describe("baking a chunk", () => {
  test("sizes images by the level alone, at most 512 by 512 pixels whatever the cell size", () => {
    assert.deepEqual(chunkImageSize(1), { width: 512, height: 512 });
    assert.deepEqual(chunkImageSize(0.125), { width: 64, height: 64 });
  });

  test("repaints whole image pixels at a level where cells end between pixels, drawing every tile that meets them", () => {
    // 12 px cells at 1/8: cell 43 spans 516..528 world pixels, 0.5..2 image pixels of image tile 1.
    const cells = new MemoryCells();
    for (let x = 40; x < 48; x++) {
      cells.put(x, 40, 5);
    }
    const surfaces = fakeSurfaces();
    const target = surfaces.create(64, 64);
    const shape = { width: 100, height: 100, tileWidth: 12, tileHeight: 12 };
    const twelve = new TileAtlas([{ firstGid: 1, tileWidth: 12, tileHeight: 12, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: SHEET, offsetX: 0, offsetY: 0, tiles: new Map() }], 12, 12);
    bakeChunk(target, scratchFrom((w, h) => surfaces.create(w, h)), twelve, input(cells, { shape, level: 0.125, imageY: 0 }), { x: 516, y: 480, width: 12, height: 12 });
    const fake = made(surfaces, 0);
    // The cleared pixels 0..2 cover world pixels 512..528: cells 42 and 43 are both drawn again.
    assert.deepEqual(fake.cleared, [{ x: 0, y: 60, width: 2, height: 2 }]);
    assert.equal(fake.callsOf("drawImage").length, 2);
  });

  test("widens clip rectangles to whole image pixels, so no clip edge is antialiased", () => {
    const cells = new MemoryCells();
    cells.put(32, 32, 5);
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(64, 64), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells, { level: 0.125, clip: [{ x: 515, y: 515, width: 3, height: 3 }] }));
    assert.deepEqual(made(surfaces, 0).callsOf("drawImage")[0]?.clips, [{ x: 0, y: 0, width: 1, height: 1 }]);
  });

  test("stops at a tileset image that was closed, restoring the context", () => {
    const cells = new MemoryCells();
    cells.put(32, 32, 5);
    const closed = fakeImage("closed", 0, 0);
    const broken = new TileAtlas([{ firstGid: 1, tileWidth: 16, tileHeight: 16, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: closed, offsetX: 0, offsetY: 0, tiles: new Map() }], 16, 16);
    const surfaces = fakeSurfaces();
    const target = surfaces.create(512, 512);
    assert.throws(() => bakeChunk(target, scratchFrom((w, h) => surfaces.create(w, h)), broken, input(cells)), ClosedImageError);
    const fake = made(surfaces, 0);
    assert.deepEqual(fake.transformMatrix, [1, 0, 0, 1, 0, 0]);
  });

  test("draws its cells row by row in chunk-image pixels, and only its own cells", () => {
    const cells = new MemoryCells();
    cells.put(33, 32, 5);
    cells.put(32, 33, 7);
    cells.put(31, 32, 9);
    const surfaces = fakeSurfaces();
    const target = surfaces.create(512, 512);
    const count = bakeChunk(target, scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells));
    assert.equal(count, 2);
    assert.deepEqual(drawn(made(surfaces, 0)), [
      { x: 16, y: 0, width: 16, height: 16 },
      { x: 0, y: 16, width: 16, height: 16 },
    ]);
  });

  test("scales to the level", () => {
    const cells = new MemoryCells();
    cells.put(34, 34, 5);
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(64, 64), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells, { level: 0.125 }));
    assert.deepEqual(drawn(made(surfaces, 0)), [{ x: 4, y: 4, width: 2, height: 2 }]);
  });

  test("draws a neighbor's tall tile that reaches into it, clipped to itself", () => {
    const cells = new MemoryCells();
    cells.put(40, 64, 101);
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(512, 512), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells));
    const fake = made(surfaces, 0);
    // The tile in row 64 (chunk row 2) is 32 px tall and reaches up into the last row of chunk row 1.
    assert.deepEqual(drawn(fake), [{ x: 128, y: 496, width: 16, height: 32 }]);
    assert.deepEqual(fake.callsOf("drawImage")[0]?.clips, [{ x: 0, y: 0, width: 512, height: 512 }]);
  });

  test("leaves animated tiles out for the overlay, or draws a frame of them", () => {
    const cells = new MemoryCells();
    cells.put(32, 32, 3);
    cells.put(33, 32, 1);
    const surfaces = fakeSurfaces();
    const scratch = scratchFrom((w, h) => surfaces.create(w, h));
    bakeChunk(surfaces.create(512, 512), scratch, atlas(), input(cells));
    assert.equal(drawn(made(surfaces, 0)).length, 1);
    bakeChunk(surfaces.create(512, 512), scratch, atlas(), input(cells, { skipAnimated: false, frame: () => 4 }));
    const frames = made(surfaces, 1).callsOf("drawImage");
    assert.equal(frames.length, 2);
    assert.deepEqual(frames.map((call) => call.args.slice(1, 3)), [[48, 0], [48, 0]]);
  });

  test("draws a missing tile as magenta checks", () => {
    const cells = new MemoryCells();
    cells.put(32, 32, 999);
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(512, 512), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells));
    const fills = made(surfaces, 0).callsOf("fillRect");
    assert.equal(fills.length, 4);
    assert.equal(fills[0]?.fill, MISSING_COLOR);
  });

  test("repaints only a region: clears it, clips to it, and draws the cells that touch it", () => {
    const cells = new MemoryCells();
    for (let x = 32; x < 64; x++) {
      cells.put(x, 40, 5);
    }
    const surfaces = fakeSurfaces();
    const target = surfaces.create(512, 512);
    bakeChunk(target, scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells), { x: 40 * 16, y: 40 * 16, width: 16, height: 16 });
    const fake = made(surfaces, 0);
    assert.deepEqual(fake.callsOf("clearRect")[0]?.args, [128, 128, 16, 16]);
    assert.deepEqual(drawn(fake), [{ x: 128, y: 128, width: 16, height: 16 }]);
    assert.deepEqual(fake.callsOf("drawImage")[0]?.clips, [{ x: 128, y: 128, width: 16, height: 16 }]);
  });

  test("lays a translucent layer on from a scratch surface at its opacity", () => {
    const cells = new MemoryCells();
    cells.put(32, 32, 5);
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(512, 512), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells, {}, { opacity: 0.5 }));
    const [target, scratch] = surfaces.made;
    assert.equal(scratch?.callsOf("drawImage").length, 1);
    const laid = target?.callsOf("drawImage") ?? [];
    assert.equal(laid.length, 1);
    assert.equal(laid[0]?.alpha, 0.5);
    assert.equal((laid[0]?.args[0] as { name: string }).name, "surface1");
  });

  test("tints by filling the tiles up, multiplying and cutting back to their alpha, the tint's alpha joining the opacity", () => {
    const cells = new MemoryCells();
    cells.put(32, 32, 5);
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(512, 512), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), input(cells, {}, { tint: "#80ff0000" }));
    const tinted = made(surfaces, 2);
    assert.deepEqual(tinted.calls.filter((call) => call.op === "fillRect" || call.op === "drawImage").map((call) => call.composite), [
      ...Array.from({ length: 9 }, () => "source-over"),
      "multiply",
      "destination-in",
    ]);
    assert.equal(tinted.callsOf("fillRect")[0]?.fill, "rgb(255 0 0)");
    const laid = made(surfaces, 0).callsOf("drawImage");
    assert.equal(laid[0]?.alpha, 128 / 255);
  });

  test("draws an object layer's objects in the order given", () => {
    const surfaces = fakeSurfaces();
    bakeChunk(surfaces.create(512, 512), scratchFrom((w, h) => surfaces.create(w, h)), atlas(), {
      ...input(new MemoryCells()),
      layers: [{
        kind: "objects",
        opacity: 1,
        tint: null,
        color: "#ff0000",
        objects: [
          { id: "a", x: 520, y: 540, width: 0, height: 0, rotation: 0, shape: "rectangle", gid: 5, visible: true, opacity: 1 },
          { id: "b", x: 530, y: 530, width: 10, height: 10, rotation: 0, shape: "rectangle", gid: 0, visible: true, opacity: 1 },
          { id: "c", x: 530, y: 530, width: 10, height: 10, rotation: 0, shape: "rectangle", gid: 0, visible: false, opacity: 1 },
        ],
      }],
    });
    const fake = made(surfaces, 0);
    assert.deepEqual(drawn(fake), [{ x: 8, y: 12, width: 16, height: 16 }]);
    assert.equal(fake.callsOf("stroke").length, 1);
  });
});
