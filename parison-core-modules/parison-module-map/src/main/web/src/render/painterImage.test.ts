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
 * Tests of image frames on the painter: where a frame lands from its foot point, culling, a bitmap that is missing,
 * loading or closed, malformed calls, and a crowd of frames drawn in one frame of the renderer within its budget.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../chaos.test-support.ts";
import { closeImage, destination, fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "./fake.test-support.ts";
import type { FakeContext } from "./fake.test-support.ts";
import { intersects } from "./geometry.ts";
import type { WorldRect } from "./geometry.ts";
import { TileAtlas } from "./layers/tiles.ts";
import type { TileRenderLayer } from "./layers/layers.ts";
import { MapGeometry } from "./orientation.ts";
import { drawWorldItems, itemBounds, itemHits, isWorldSized, LIGHT_THEME, MapPainter } from "./painter.ts";
import type { PaintItem } from "./painter.ts";
import { FRAME_WORK_BUDGET } from "./quality.ts";
import { MapRenderer } from "./renderer.ts";

const GEOMETRY = new MapGeometry({ width: 64, height: 64, tileWidth: 16, tileHeight: 16 });

const ATLAS = new TileAtlas([], 16, 16);

/** A character sheet: four frames of 16 by 32 across, two rows. */
const SHEET_WIDTH = 64;
const SHEET_HEIGHT = 64;

/**
 * Measures nothing; image frames have no text.
 *
 * @returns 0
 */
function measure(): number {
  return 0;
}

/**
 * Returns an entry of a list, failing the test when it is not there.
 *
 * @param list - the list
 * @param index - the index
 * @returns the entry
 * @throws Error when the list has no such entry
 */
function nth<T>(list: readonly T[], index = 0): T {
  const entry = list[index];
  if (entry === undefined) {
    throw new Error(`No entry ${index} among ${list.length}`);
  }
  return entry;
}

/**
 * Draws items into a fresh fake context at zoom 1.
 *
 * @param items - the items
 * @param cull - the rectangle outside which images are skipped, or none
 * @returns the fake context
 */
function draw(items: readonly PaintItem[], cull?: WorldRect): FakeContext {
  const { fake, context } = fakeContext("view", 1024, 1024);
  drawWorldItems(context, items, LIGHT_THEME, ATLAS, 1, cull);
  return fake;
}

describe("image frames on the painter", () => {
  test("draws a frame of a sheet with its foot point at the anchor", () => {
    const sheet = fakeImage("ada", SHEET_WIDTH, SHEET_HEIGHT);
    const painter = new MapPainter(GEOMETRY);
    painter.image(sheet, { x: 16, y: 32, width: 16, height: 32 }, { x: 100, y: 200 }, { description: "Ada, walking" });
    const [item] = painter.items;
    assert.equal(item?.kind, "image");
    assert.equal(isWorldSized(item as PaintItem), true);
    // Bottom center by default: the feet stand on the point.
    assert.deepEqual(itemBounds(item as PaintItem, ATLAS, 1, measure), { x: 92, y: 168, width: 16, height: 32 });
    const fake = draw(painter.items);
    const [call] = fake.callsOf("drawImage");
    assert.equal((call?.args[0] as { name: string }).name, "ada");
    assert.deepEqual(call?.args.slice(1, 5), [16, 32, 16, 32]);
    assert.deepEqual(destination(nth(fake.callsOf("drawImage"))), { x: 92, y: 168, width: 16, height: 32 });
  });

  test("takes the size, anchor, opacity and mirroring from the style", () => {
    const sheet = fakeImage("ada", SHEET_WIDTH, SHEET_HEIGHT);
    const painter = new MapPainter(GEOMETRY);
    painter.image(sheet, { x: 0, y: 0, width: 16, height: 32 }, { x: 50, y: 50 }, {
      description: "Ada, facing left",
      width: 32,
      height: 64,
      anchor: { x: 0, y: 0 },
      opacity: 0.5,
      flipX: true,
    });
    const fake = draw(painter.items);
    const [call] = fake.callsOf("drawImage");
    assert.deepEqual(destination(nth(fake.callsOf("drawImage"))), { x: 50, y: 50, width: 32, height: 64 });
    assert.equal(call?.alpha, 0.5);
    // Mirrored: the transform turns x around.
    assert.ok((call?.transform[0] ?? 0) < 0);
    // Nothing leaks into what is drawn after.
    const after = draw([...painter.items, { kind: "rect", rect: { x: 0, y: 0, width: 1, height: 1 }, style: { fill: "ink", description: "x" } }]);
    const fill = after.callsOf("fill")[0];
    assert.equal(fill?.alpha, 1);
    assert.equal(fill?.transform[0], 1);
  });

  test("a whole image without a frame, sized by the bitmap", () => {
    const portrait = fakeImage("portrait", 48, 40);
    const painter = new MapPainter(GEOMETRY);
    painter.image(portrait, null, { x: 24, y: 40 }, { description: "Portrait of Ada" });
    assert.deepEqual(itemBounds(nth(painter.items), ATLAS, 1, measure), { x: 0, y: 0, width: 48, height: 40 });
    assert.equal(draw(painter.items).callsOf("drawImage").length, 1);
  });

  test("an asset bitmap state is drawn when available, left out while loading, a placeholder when missing", () => {
    const sheet = fakeImage("ada", SHEET_WIDTH, SHEET_HEIGHT);
    const frame = { x: 0, y: 0, width: 16, height: 32 };
    const painter = new MapPainter(GEOMETRY);
    painter.image({ status: "available", bitmap: sheet }, frame, { x: 8, y: 32 }, { description: "Ada" });
    painter.image({ status: "loading", bitmap: null }, frame, { x: 40, y: 32 }, { description: "Bo" });
    painter.image({ status: "not-available", bitmap: null }, frame, { x: 72, y: 32 }, { description: "Cy" });
    painter.image(null, frame, { x: 104, y: 32 }, { description: "Dee" });
    const fake = draw(painter.items);
    assert.equal(fake.callsOf("drawImage").length, 1);
    // A placeholder is four filled quarters per missing image: two missing images.
    assert.equal(fake.callsOf("fillRect").length, 8);
    // The placeholder covers the frame's place, so the person sees where the character stands.
    assert.deepEqual(fake.callsOf("fillRect")[0]?.args.slice(0, 2), [64, 0]);
    // A loading or missing image is still there for hit tests and words.
    assert.equal(itemHits(nth(painter.items, 1), { x: 40, y: 20 }, ATLAS, 1, measure, 0), true);
  });

  test("a closed bitmap draws the placeholder and the items after it still draw", () => {
    const sheet = fakeImage("ada", SHEET_WIDTH, SHEET_HEIGHT);
    const painter = new MapPainter(GEOMETRY);
    painter.image(sheet, { x: 0, y: 0, width: 16, height: 32 }, { x: 8, y: 32 }, { description: "Ada" });
    painter.image(fakeImage("bo", 16, 32), null, { x: 40, y: 32 }, { description: "Bo" });
    closeImage(sheet);
    const fake = draw(painter.items);
    assert.equal(fake.callsOf("fillRect").length, 4);
    assert.equal(fake.callsOf("drawImage").length, 1);
    assert.equal(fake.depth, 0);
  });

  test("an image whose drawing throws is replaced by the placeholder, its state undone", () => {
    const sheet = fakeImage("ada", SHEET_WIDTH, SHEET_HEIGHT);
    const painter = new MapPainter(GEOMETRY);
    painter.image(sheet, { x: 0, y: 0, width: 16, height: 32 }, { x: 8, y: 32 }, { description: "Ada", flipX: true, opacity: 0.5 });
    const { fake, context } = fakeContext("view", 256, 256);
    fake.drawImage = () => {
      throw new Error("tainted");
    };
    drawWorldItems(context, painter.items, LIGHT_THEME, ATLAS, 1);
    const fills = fake.callsOf("fillRect");
    assert.equal(fills.length, 4);
    // The placeholder is not mirrored, and the context's state is back where it was.
    assert.ok((fills[0]?.transform[0] ?? 0) > 0);
    assert.equal(fake.depth, 0);
  });

  test("refuses malformed calls as every other draw call does", () => {
    const sheet = fakeImage("ada", SHEET_WIDTH, SHEET_HEIGHT);
    const painter = new MapPainter(GEOMETRY);
    const frame = { x: 0, y: 0, width: 16, height: 32 };
    assert.throws(() => painter.image(sheet, frame, { x: 0, y: 0 }, { description: " " }), /needs a description/);
    assert.throws(() => painter.image(sheet, { ...frame, width: 0 }, { x: 0, y: 0 }, { description: "x" }), /frame/);
    assert.throws(() => painter.image(sheet, { ...frame, x: Number.NaN }, { x: 0, y: 0 }, { description: "x" }), /frame/);
    assert.throws(() => painter.image(sheet, frame, { x: Number.POSITIVE_INFINITY, y: 0 }, { description: "x" }), /point/);
    assert.throws(() => painter.image(sheet, frame, { x: 0, y: 0 }, { description: "x", width: -1 }), /size/);
    assert.equal(painter.items.length, 0);
  });

  test("copies the frame and the point it is given", () => {
    const painter = new MapPainter(GEOMETRY);
    const frame = { x: 0, y: 0, width: 16, height: 32 };
    const at = { x: 8, y: 32 };
    painter.image(fakeImage("ada", 64, 64), frame, at, { description: "Ada" });
    frame.x = 48;
    at.x = 500;
    const fake = draw(painter.items);
    assert.deepEqual(fake.callsOf("drawImage")[0]?.args.slice(1, 3), [0, 0]);
    assert.equal(destination(nth(fake.callsOf("drawImage"))).x, 0);
  });
});

describe("culling image frames", () => {
  test("draws exactly the frames that meet the view, whatever their places (seeded)", () => {
    const seeds = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;
    for (let seed = 1; seed <= seeds; seed++) {
      const random = seeded(seed);
      const sheet = fakeImage("crowd", 64, 64);
      const painter = new MapPainter(GEOMETRY);
      const count = 1 + Math.floor(random() * 120);
      for (let i = 0; i < count; i++) {
        const at = { x: Math.floor(random() * 2000) - 500, y: Math.floor(random() * 2000) - 500 };
        const width = 1 + Math.floor(random() * 64);
        const height = 1 + Math.floor(random() * 64);
        painter.image(sheet, { x: 0, y: 0, width: 16, height: 32 }, at, { description: `Figure ${i}`, width, height });
      }
      const view = { x: Math.floor(random() * 400), y: Math.floor(random() * 400), width: 1 + Math.floor(random() * 600), height: 1 + Math.floor(random() * 600) };
      const expected = painter.items.filter((item) => intersects(itemBounds(item, ATLAS, 1, measure), view)).length;
      const fake = draw(painter.items, view);
      assert.equal(fake.callsOf("drawImage").length, expected, `seed ${seed}`);
      assert.equal(draw(painter.items).callsOf("drawImage").length, count, `seed ${seed}, no culling`);
    }
  });
});

describe("a crowd of frames in the renderer", () => {
  /**
   * Makes a renderer of an empty 64 by 64 map whose view context advances a clock on every image drawn.
   *
   * @param cost - the milliseconds one drawn image costs
   * @returns the renderer and a function that renders a frame
   */
  function crowd(cost: number): { readonly renderer: MapRenderer; readonly render: () => { readonly fake: FakeContext; readonly work: number } } {
    const clock = fakeClock();
    const layer: TileRenderLayer = { kind: "tiles", id: "ground", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells: new MemoryCells() };
    const renderer = new MapRenderer({
      map: { width: 64, height: 64, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null, layers: [layer] },
      tilesets: [],
      surfaces: fakeSurfaces(),
      baking: "main",
      now: clock.now,
    });
    return {
      renderer,
      render: () => {
        const { fake, context } = fakeContext("view", 512, 512);
        const original = fake.drawImage.bind(fake);
        fake.drawImage = (...args: unknown[]) => {
          original(...args);
          if ((args[0] as { name?: string }).name === "crowd") {
            clock.advance(cost);
          }
        };
        const stats = renderer.render(context, { x: 0, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 });
        return { fake, work: stats.work };
      },
    };
  }

  test("500 frames at once: only those in view are drawn, and their time counts against the frame's budget", () => {
    const sheet = fakeImage("crowd", 64, 64);
    const { renderer, render } = crowd(0.004);
    renderer.addOverlay({
      id: "who-is-where",
      drawLive(painter) {
        for (let i = 0; i < 500; i++) {
          // Half stand in the view of 512 by 512, half far outside it.
          const inside = i % 2 === 0;
          painter.image(sheet, { x: (i % 4) * 16, y: 0, width: 16, height: 32 }, { x: inside ? 16 + (i % 30) * 16 : 4000 + i, y: inside ? 64 + Math.floor(i / 30) * 16 : 4000 }, { description: `Figure ${i}` });
        }
      },
    });
    const { fake, work } = render();
    const drawn = fake.callsOf("drawImage").filter((call) => (call.args[0] as { name?: string }).name === "crowd");
    assert.equal(drawn.length, 250);
    // The drawing is part of the frame's measured work, which steers the quality ladder.
    assert.ok(Math.abs(work - 250 * 0.004) < 1e-9, `work ${work}`);
    assert.ok(work < FRAME_WORK_BUDGET);
    assert.equal(fake.depth, 0);
  });

  test("a crowd that throws switches only its own overlay off; another overlay's frames still draw", () => {
    const sheet = fakeImage("crowd", 64, 64);
    const errors: string[] = [];
    const clock = fakeClock();
    const layer: TileRenderLayer = { kind: "tiles", id: "ground", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells: new MemoryCells() };
    const renderer = new MapRenderer({
      map: { width: 64, height: 64, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null, layers: [layer] },
      tilesets: [],
      surfaces: fakeSurfaces(),
      baking: "main",
      now: clock.now,
      onOverlayError: (id) => errors.push(id),
    });
    renderer.addOverlay({
      id: "broken",
      drawLive(painter) {
        painter.image(sheet, { x: 0, y: 0, width: 16, height: 32 }, { x: 8, y: 32 }, { description: "" });
      },
    });
    renderer.addOverlay({
      id: "fine",
      drawLive(painter) {
        painter.image(sheet, { x: 0, y: 0, width: 16, height: 32 }, { x: 40, y: 32 }, { description: "Ada" });
      },
    });
    const { fake, context } = fakeContext("view", 512, 512);
    renderer.render(context, { x: 0, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 });
    assert.deepEqual(errors, ["broken"]);
    assert.equal(fake.callsOf("drawImage").filter((call) => (call.args[0] as { name?: string }).name === "crowd").length, 1);
  });
});
