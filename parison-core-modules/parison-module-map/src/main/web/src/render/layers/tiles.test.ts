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
 * Tests of the atlas: gids and their flip bits, sheets and image collections, animations, the reach of large tiles,
 * flipped drawing and variant images.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { destination, fakeContext, fakeImage } from "../fake.test-support.ts";
import {
  FLIP_DIAGONAL,
  FLIP_HORIZONTAL,
  FLIP_VERTICAL,
  ROTATE_HEXAGONAL,
  TileAtlas,
  chooseImage,
  drawSprite,
  objectSpriteRect,
  resolveVariants,
  tileBounds,
} from "./tiles.ts";
import type { AtlasTile, AtlasTileset, VariantImage } from "./tiles.ts";

const SHEET = fakeImage("sheet", 100, 50);
const TREE = fakeImage("tree", 32, 48);

/**
 * Makes a tileset.
 *
 * @param fields - fields to change
 * @returns the tileset
 */
function tileset(fields: Partial<AtlasTileset> = {}): AtlasTileset {
  return {
    firstGid: 1,
    tileWidth: 16,
    tileHeight: 16,
    columns: 5,
    tileCount: 10,
    margin: 2,
    spacing: 1,
    image: SHEET,
    offsetX: 0,
    offsetY: 0,
    tiles: new Map(),
    ...fields,
  };
}

describe("the atlas", () => {
  test("finds a sheet tile's source rectangle with margin and spacing", () => {
    const atlas = new TileAtlas([tileset()], 16, 16);
    const sprite = atlas.sprite(8);
    assert.ok(sprite !== null);
    // Local id 7: column 2, row 1.
    assert.deepEqual([sprite.sx, sprite.sy, sprite.sw, sprite.sh], [36, 19, 16, 16]);
  });

  test("picks the tileset with the largest first gid at or below the gid, flip bits ignored", () => {
    const second = tileset({ firstGid: 11, image: fakeImage("second", 16, 16), columns: 1, tileCount: 1 });
    const atlas = new TileAtlas([second, tileset()], 16, 16);
    assert.equal(atlas.tilesetOf(10), atlas.tilesets[0]);
    assert.equal(atlas.tilesetOf((11 | FLIP_HORIZONTAL) >>> 0), second);
    assert.equal(atlas.tilesetOf(0), null);
  });

  test("cannot draw ids beyond the tileset, unloaded sheets or gids without a tileset", () => {
    const atlas = new TileAtlas([tileset({ firstGid: 5 }), tileset({ firstGid: 100, image: null })], 16, 16);
    assert.equal(atlas.sprite(15), null);
    assert.equal(atlas.sprite(100), null);
    assert.equal(atlas.sprite(3), null);
  });

  test("draws image-collection tiles from their own image or sub-rectangle", () => {
    const tiles = new Map<number, AtlasTile>([
      [0, { image: TREE }],
      [1, { image: TREE, rect: { x: 0, y: 16, width: 32, height: 32 } }],
    ]);
    const atlas = new TileAtlas([tileset({ columns: 0, image: null, tiles, tileCount: 2 })], 16, 16);
    const whole = atlas.sprite(1);
    const part = atlas.sprite(2);
    assert.deepEqual([whole?.sw, whole?.sh, whole?.width, whole?.height], [32, 48, 32, 48]);
    assert.deepEqual([part?.sy, part?.sh], [16, 32]);
  });

  test("scales tiles to the cell when the tileset renders at grid size", () => {
    const tiles = new Map<number, AtlasTile>([[0, { image: TREE }]]);
    const stretched = new TileAtlas([tileset({ columns: 0, image: null, tiles, renderSize: "grid" })], 16, 16).sprite(1);
    const fitted = new TileAtlas([tileset({ columns: 0, image: null, tiles, renderSize: "grid", fillMode: "preserve-aspect-fit" })], 16, 16).sprite(1);
    assert.deepEqual([stretched?.width, stretched?.height], [16, 16]);
    assert.deepEqual([fitted?.width, fitted?.height], [32 / 3, 16]);
  });

  test("knows how far large tiles and offsets reach beyond their cell", () => {
    const tiles = new Map<number, AtlasTile>([[0, { image: TREE }]]);
    const atlas = new TileAtlas([tileset({ columns: 0, image: null, tiles, offsetX: -4, offsetY: 2 })], 16, 16);
    // 48 px at most after a diagonal flip, drawn from x -4: 4 px left, 28 px right, 30 px up and 2 px down, in pixels.
    assert.deepEqual(atlas.overhang(), { left: 4, right: 28, up: 30, down: 2 });
    assert.deepEqual(new TileAtlas([tileset()], 16, 16).overhang(), { left: 0, right: 0, up: 0, down: 0 });
    assert.equal(atlas.clipsTiles(), false);
  });

  test("follows tiles at most eight cells beyond their own and says when it clips larger ones", () => {
    const huge = fakeImage("huge", 16, 400);
    const atlas = new TileAtlas([tileset({ columns: 0, image: null, tiles: new Map([[0, { image: huge }]]) })], 16, 16);
    assert.equal(atlas.overhang().up, 128);
    assert.equal(atlas.clipsTiles(), true);
  });

  test("centers a tile fitted to the cell, and anchors tile objects as the map's orientation does by default", () => {
    const tiles = new Map<number, AtlasTile>([[0, { image: TREE }]]);
    const fitted = new TileAtlas([tileset({ columns: 0, image: null, tiles, renderSize: "grid", fillMode: "preserve-aspect-fit" })], 16, 16).sprite(1);
    assert.deepEqual([fitted?.offsetX, fitted?.offsetY], [(16 - 32 / 3) / 2, 0]);
    assert.equal(new TileAtlas([tileset()], 16, 16, 0, "bottom").sprite(1)?.objectAlignment, "bottom");
    assert.equal(new TileAtlas([tileset({ objectAlignment: "topleft" })], 16, 16, 0, "bottom").sprite(1)?.objectAlignment, "topleft");
  });

  test("runs animations by their frames' durations, keeping the cell's flip bits", () => {
    const tiles = new Map<number, AtlasTile>([[2, { animation: [{ tileId: 2, duration: 100 }, { tileId: 3, duration: 300 }, { tileId: 4, duration: 0 }] }]]);
    const atlas = new TileAtlas([tileset({ tiles })], 16, 16);
    const flipped = (3 | FLIP_VERTICAL) >>> 0;
    assert.equal(atlas.isAnimated(3), true);
    assert.equal(atlas.isAnimated(4), false);
    assert.equal(atlas.frameAt(3, 0), 3);
    assert.equal(atlas.frameAt(3, 99), 3);
    assert.equal(atlas.frameAt(3, 100), 4);
    assert.equal(atlas.frameAt(3, 399), 4);
    assert.equal(atlas.frameAt(3, 400), 3);
    assert.equal(atlas.frameAt(flipped, 150), (4 | FLIP_VERTICAL) >>> 0);
    assert.equal(atlas.frameAt(4, 150), 4);
  });

  test("says when an animation next changes its frame", () => {
    const tiles = new Map<number, AtlasTile>([[0, { animation: [{ tileId: 0, duration: 100 }, { tileId: 1, duration: 300 }] }]]);
    const atlas = new TileAtlas([tileset({ tiles })], 16, 16);
    assert.equal(atlas.nextChange(1, 0), 100);
    assert.equal(atlas.nextChange(1, 100), 400);
    assert.equal(atlas.nextChange(1, 399), 400);
    assert.equal(atlas.nextChange(1, 1250), 1300);
    assert.equal(atlas.nextChange(2, 50), Infinity);
  });
});

describe("drawing tiles", () => {
  test("anchors a tile at its cell's bottom left, with the tileset's offset", () => {
    const sprite = new TileAtlas([tileset({ columns: 0, image: null, tiles: new Map([[0, { image: TREE }]]), offsetX: 3, offsetY: 1 })], 16, 16).sprite(1);
    assert.ok(sprite !== null);
    assert.deepEqual(tileBounds(sprite, 1, 160, 96), { x: 163, y: 49, width: 32, height: 48 });
    assert.deepEqual(tileBounds(sprite, (1 | FLIP_DIAGONAL) >>> 0, 160, 96), { x: 163, y: 65, width: 48, height: 32 });
  });

  test("flips horizontally and vertically within the rectangle", () => {
    const sprite = new TileAtlas([tileset()], 16, 16).sprite(1);
    assert.ok(sprite !== null);
    const { fake, context } = fakeContext("c", 100, 100);
    drawSprite(context, sprite, (1 | FLIP_HORIZONTAL) >>> 0, 32, 48, 16, 16);
    const [call] = fake.callsOf("drawImage");
    assert.ok(call !== undefined);
    assert.deepEqual(destination(call), { x: 32, y: 48, width: 16, height: 16 });
    assert.equal(call.transform[0], -1);
    assert.equal(call.transform[3], 1);
  });

  test("flips diagonally as a transpose, then horizontally: a quarter turn clockwise", () => {
    const sprite = new TileAtlas([tileset()], 16, 16).sprite(1);
    assert.ok(sprite !== null);
    const { fake, context } = fakeContext("c", 100, 100);
    drawSprite(context, sprite, (1 | FLIP_DIAGONAL | FLIP_HORIZONTAL) >>> 0, 0, 0, 16, 16);
    const [call] = fake.callsOf("drawImage");
    assert.ok(call !== undefined);
    // The source's top-left corner (local -8, -8) lands at the destination's top-right corner.
    const [a, b, c, d, e, f] = call.transform;
    assert.deepEqual([a * -8 + c * -8 + e, b * -8 + d * -8 + f], [16, 0]);
    assert.equal(fake.calls.at(-1)?.op, "drawImage");
  });

  test("on hexagonal maps turns tiles as Tiled does: the diagonal bit by 60 degrees, bit 28 by 120, after the flips", () => {
    const sprite = new TileAtlas([tileset()], 16, 16).sprite(1);
    assert.ok(sprite !== null);
    // A plain tile keeps its box; a turn keeps the size and the middle, and its box is that of the turned tile.
    assert.deepEqual(tileBounds(sprite, 1, 0, 16, true), { x: 0, y: 0, width: 16, height: 16 });
    const turned = tileBounds(sprite, (1 | FLIP_DIAGONAL) >>> 0, 0, 16, true);
    assert.ok(Math.abs(turned.x + turned.width / 2 - 8) < 1e-9 && Math.abs(turned.y + turned.height / 2 - 8) < 1e-9);
    assert.ok(Math.abs(turned.width - 16 * (Math.cos(Math.PI / 3) + Math.sin(Math.PI / 3))) < 1e-9);
    for (const [flags, degrees] of [[FLIP_DIAGONAL, 60], [ROTATE_HEXAGONAL, 120], [FLIP_DIAGONAL | ROTATE_HEXAGONAL, 180]] as const) {
      const { fake, context } = fakeContext("c", 100, 100);
      const gid = (1 | flags | FLIP_HORIZONTAL) >>> 0;
      const box = tileBounds(sprite, gid, 0, 16, true);
      drawSprite(context, sprite, gid, box.x, box.y, box.width, box.height, true);
      const [call] = fake.callsOf("drawImage");
      assert.ok(call !== undefined);
      // Qt's fragment: translate(middle) · rotate(turn) · scale(-1, 1); the image's local x axis maps to (−cos, −sin).
      const radians = (degrees * Math.PI) / 180;
      const [a, b, , , e, f] = call.transform;
      assert.ok(Math.abs(a + Math.cos(radians)) < 1e-9 && Math.abs(b + Math.sin(radians)) < 1e-9, `turn ${String(degrees)}`);
      assert.ok(Math.abs(e - 8) < 1e-9 && Math.abs(f - 8) < 1e-9);
      assert.deepEqual((call.args as number[]).slice(5, 9), [-8, -8, 16, 16]);
    }
  });

  test("places tile objects by the tileset's alignment", () => {
    const sprite = new TileAtlas([tileset({ objectAlignment: "center" })], 16, 16).sprite(1);
    assert.ok(sprite !== null);
    assert.deepEqual(objectSpriteRect(sprite, { x: 100, y: 100 }, 0, 0), { x: 92, y: 92, width: 16, height: 16 });
    const bottomLeft = new TileAtlas([tileset()], 16, 16).sprite(1);
    assert.ok(bottomLeft !== null);
    assert.deepEqual(objectSpriteRect(bottomLeft, { x: 100, y: 100 }, 32, 8), { x: 100, y: 92, width: 32, height: 8 });
  });
});

describe("variant images", () => {
  const winter = fakeImage("winter", 100, 50);
  const image: VariantImage = {
    base: SHEET,
    variants: [
      { dimension: "season", value: "winter", image: winter },
      { dimension: "season", value: "autumn", image: null },
    ],
  };

  test("pick the selected variant's image, and the base otherwise or while the variant is not loaded", () => {
    assert.equal(chooseImage(image, new Map([["season", "winter"]])), winter);
    assert.equal(chooseImage(image, new Map([["season", "autumn"]])), SHEET);
    assert.equal(chooseImage(image, new Map()), SHEET);
  });

  test("swap the sheets and tile images of tilesets", () => {
    const tiles = new Map<number, AtlasTile<VariantImage>>([[0, { image }]]);
    const [resolved] = resolveVariants([{ ...tileset(), image, tiles }], new Map([["season", "winter"]]));
    assert.equal(resolved?.image, winter);
    assert.equal(resolved?.tiles.get(0)?.image, winter);
  });
});
