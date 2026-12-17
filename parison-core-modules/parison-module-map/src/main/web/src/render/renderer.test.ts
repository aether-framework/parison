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
 * Tests of the renderer as a whole, on fake contexts: composing cached chunks, stand-ins, patching edits, eviction,
 * animation under an allowance and reduced motion, bands, variants, hit tests, overlays and the worker.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { FromWorker, ToWorker, WorkerPort } from "./bake/bakery.ts";
import { destination, fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "./fake.test-support.ts";
import type { FakeContext } from "./fake.test-support.ts";
import type { ImageRenderLayer, ObjectRenderLayer, RenderLayer, RenderMap, RenderObject, TileRenderLayer } from "./layers/layers.ts";
import { MapRenderer } from "./renderer.ts";
import type { MapRendererOptions } from "./renderer.ts";
import type { AtlasTile, AtlasTileset, VariantImage } from "./layers/tiles.ts";

const SHEET = fakeImage("sheet", 160, 160);
const VIEW = { width: 512, height: 512, pixelRatio: 1 };
const BIG = { width: 1024, height: 1024, pixelRatio: 1 };
const HOME = { x: 0, y: 0, zoom: 1 };

/**
 * Makes the tilesets: gids 1-100 from a sheet; gid 3 animates with frames of 100 ms.
 *
 * @returns the tilesets
 */
function tilesets(): AtlasTileset<VariantImage>[] {
  return [{
    firstGid: 1,
    tileWidth: 16,
    tileHeight: 16,
    columns: 10,
    tileCount: 100,
    margin: 0,
    spacing: 0,
    image: { base: SHEET },
    offsetX: 0,
    offsetY: 0,
    tiles: new Map<number, AtlasTile<VariantImage>>([[2, { animation: [{ tileId: 2, duration: 100 }, { tileId: 3, duration: 100 }] }]]),
  }];
}

/**
 * Makes a tile layer.
 *
 * @param id - the id
 * @param cells - its cells
 * @param fields - fields to change
 * @returns the layer
 */
function tileLayer(id: string, cells: MemoryCells, fields: Partial<TileRenderLayer> = {}): TileRenderLayer {
  return { kind: "tiles", id, visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells, ...fields };
}

/**
 * Makes a map of 64 by 64 cells (2 by 2 chunks) of 16 px.
 *
 * @param layers - the layers
 * @returns the map
 */
function map(layers: RenderLayer[]): RenderMap {
  return { width: 64, height: 64, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: "#101010", layers };
}

/**
 * Makes a renderer that bakes on the main thread with fake surfaces and a fake clock.
 *
 * @param layers - the map's layers
 * @param options - options to change
 * @returns the renderer, its surfaces and clock
 */
function setup(layers: RenderLayer[], options: Partial<MapRendererOptions> = {}): {
  readonly renderer: MapRenderer;
  readonly surfaces: ReturnType<typeof fakeSurfaces>;
  readonly clock: ReturnType<typeof fakeClock>;
} {
  const surfaces = fakeSurfaces();
  const clock = fakeClock();
  const renderer = new MapRenderer({ map: map(layers), tilesets: tilesets(), surfaces, baking: "main", now: clock.now, ...options });
  return { renderer, surfaces, clock };
}

/**
 * Renders a frame into a fresh fake view.
 *
 * @param renderer - the renderer
 * @param camera - the camera
 * @param size - the view's size
 * @returns the view's fake context and the frame's stats
 */
function frame(renderer: MapRenderer, camera = HOME, size = VIEW): { readonly view: FakeContext; readonly stats: ReturnType<MapRenderer["render"]> } {
  const { fake, context } = fakeContext("view", size.width, size.height);
  const stats = renderer.render(context, camera, size);
  return { view: fake, stats };
}

/**
 * Returns the names of the images a view drew.
 *
 * @param view - the view
 * @returns the names in order
 */
function images(view: FakeContext): string[] {
  return view.callsOf("drawImage").map((call) => (call.args[0] as { name: string }).name);
}

describe("composing chunks", () => {
  test("bakes the visible chunks within the allowance and draws them at their device rectangles", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    cells.put(40, 40, 5);
    const { renderer } = setup([tileLayer("ground", cells)]);
    const first = frame(renderer, HOME, BIG);
    assert.equal(first.stats.missing, 2);
    assert.equal(first.view.callsOf("fillRect")[0]?.fill, "#101010");
    const second = frame(renderer, HOME, BIG);
    assert.equal(second.stats.missing, 0);
    assert.equal(second.stats.drawn, 2);
    assert.deepEqual(second.view.callsOf("drawImage").map(destination), [
      { x: 0, y: 0, width: 512, height: 512 },
      { x: 512, y: 512, width: 512, height: 512 },
    ]);
    assert.equal(second.stats.quality, "3ms@1x");
  });

  test("bakes no image where a band holds nothing", () => {
    const { renderer, surfaces } = setup([tileLayer("ground", new MemoryCells())]);
    frame(renderer, HOME, BIG);
    const { stats } = frame(renderer, HOME, BIG);
    assert.equal(surfaces.made.length, 0);
    assert.equal(stats.missing, 0);
    assert.equal(renderer.needsFrame(), false);
  });

  test("shows another level as a stand-in while the wanted level is baked", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer } = setup([tileLayer("ground", cells)]);
    frame(renderer, HOME, BIG);
    frame(renderer, HOME, BIG);
    const zoomed = frame(renderer, { x: 0, y: 0, zoom: 0.5 }, BIG);
    assert.equal(zoomed.stats.level, 0.5);
    assert.equal(zoomed.stats.missing, 1);
    assert.equal(zoomed.stats.drawn, 1);
    const [standIn] = zoomed.view.callsOf("drawImage");
    assert.deepEqual(standIn?.args.slice(1, 5), [0, 0, 512, 512]);
    assert.deepEqual(standIn !== undefined ? destination(standIn) : null, { x: 0, y: 0, width: 256, height: 256 });
    assert.equal(frame(renderer, { x: 0, y: 0, zoom: 0.5 }, BIG).stats.missing, 0);
  });

  test("evicts the least recently used chunks beyond the budget and frees them", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    cells.put(40, 0, 5);
    cells.put(40, 40, 5);
    // The budget holds two images beside the scratch surfaces and the copies of cells.
    const { renderer, surfaces } = setup([tileLayer("ground", cells)], { cacheBytes: 2 * 512 * 512 * 4 + 2 * 512 * 512 * 4 + 3 * 8192 });
    frame(renderer, { x: 0, y: 0, zoom: 2 });
    frame(renderer, { x: 600, y: 0, zoom: 2 });
    assert.equal(surfaces.made[0]?.canvas.width, 512);
    frame(renderer, { x: 600, y: 600, zoom: 2 });
    assert.equal(surfaces.made[0]?.canvas.width, 1);
    assert.equal(frame(renderer, { x: 600, y: 600, zoom: 2 }).stats.cacheBytes, 2 * 512 * 512 * 4);
  });

  test("counts what lives beside the cache against the budget: copies of cells, scratch surfaces", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer } = setup([tileLayer("ground", cells)]);
    frame(renderer);
    // Scratch: two 512 by 512 surfaces; one chunk of cells kept twice (the copy and the array last seen).
    assert.equal(frame(renderer).stats.otherBytes, 2 * 512 * 512 * 4 + 32 * 32 * 4 * 2);
  });
});

describe("edits", () => {
  test("patch the changed cells into every cached level without baking the chunk again", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer, surfaces } = setup([tileLayer("ground", cells)]);
    frame(renderer);
    frame(renderer);
    frame(renderer, { x: 0, y: 0, zoom: 0.5 });
    const made = surfaces.made.length;
    for (const surface of surfaces.made) {
      surface.reset();
    }
    // Two cells close together are repainted as one area; two far apart one by one.
    cells.paint([[3, 4, 7], [5, 4, 8]]);
    cells.paint([[3, 10, 7], [20, 10, 8]]);
    assert.equal(surfaces.made.length, made);
    const level1 = surfaces.made.find((surface) => surface.canvas.width === 512 && surface.callsOf("clearRect").length > 0);
    const level2 = surfaces.made.find((surface) => surface.canvas.width === 256 && surface.callsOf("clearRect").length > 0);
    assert.deepEqual(level1?.callsOf("clearRect").map((call) => call.args), [[48, 64, 48, 16], [48, 160, 16, 16], [320, 160, 16, 16]]);
    assert.deepEqual(level2?.callsOf("clearRect").map((call) => call.args), [[24, 32, 24, 8], [24, 80, 8, 8], [160, 80, 8, 8]]);
    assert.equal(frame(renderer).stats.missing, 0);
  });

  test("bake a chunk again when many cells changed, showing the old image meanwhile", () => {
    const cells = new MemoryCells();
    cells.put(31, 31, 5);
    const { renderer, surfaces } = setup([tileLayer("ground", cells)]);
    frame(renderer);
    frame(renderer);
    const before = surfaces.made.length;
    const painted: [number, number, number][] = [];
    for (let i = 0; i < 200; i++) {
      painted.push([i % 32, Math.floor(i / 32), 5]);
    }
    cells.paint(painted);
    const next = frame(renderer);
    assert.equal(next.stats.missing, 0);
    assert.ok(surfaces.made.length > before);
  });

  test("bake a chunk that loads after it was first shown", () => {
    const cells = new MemoryCells();
    const { renderer, surfaces } = setup([tileLayer("ground", cells)]);
    frame(renderer);
    const before = surfaces.made.length;
    cells.paint([[1, 1, 5]]);
    frame(renderer);
    assert.equal(surfaces.made.length, before + 1);
  });

  test("redraw objects that moved, and find them where they are", () => {
    const barrel: RenderObject = { id: "barrel", x: 100, y: 100, width: 16, height: 16, rotation: 0, shape: "rectangle", gid: 0, visible: true, opacity: 1 };
    const layer: ObjectRenderLayer = {
      kind: "objects", id: "things", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
      objects: new Map([["barrel", barrel]]), drawOrder: "topdown", color: null,
    };
    const { renderer, surfaces } = setup([layer]);
    frame(renderer);
    frame(renderer);
    for (const surface of surfaces.made) {
      surface.reset();
    }
    const moved = { ...barrel, x: 200 };
    renderer.setMap(map([{ ...layer, objects: new Map([["barrel", moved]]) }]));
    const cleared = surfaces.made.flatMap((surface) => surface.callsOf("clearRect").map((call) => call.args));
    // Each area is widened by the widest outline an object has at any level.
    assert.deepEqual(cleared, [[91, 91, 34, 34], [191, 91, 34, 34]]);
    assert.deepEqual(renderer.objectsAt({ x: 205, y: 105 }, HOME, VIEW).map((hit) => hit.object.id), ["barrel"]);
    assert.deepEqual(renderer.objectsAt({ x: 105, y: 105 }, HOME, VIEW), []);
  });
});

describe("animation", () => {
  test("starts paused on the first frame under reduced motion and plays on request", () => {
    const cells = new MemoryCells();
    cells.put(2, 2, 3);
    const { renderer, clock } = setup([tileLayer("sea", cells)], { reducedMotion: true });
    assert.equal(renderer.animation.playing, false);
    frame(renderer);
    // The chunk's image was baked at the end of the first frame; the second steps it to the paused time once.
    assert.equal(frame(renderer).stats.animated, 1);
    clock.advance(500);
    assert.equal(frame(renderer).stats.animated, 0);
    assert.equal(renderer.needsFrame(), false);
    renderer.animation.play();
    assert.equal(renderer.animation.playing, true);
    clock.advance(100);
    assert.equal(frame(renderer).stats.animated, 1);
    assert.equal(renderer.needsFrame(), true);
    renderer.animation.pause();
    clock.advance(100);
    assert.equal(frame(renderer).stats.animated, 0);
  });

  test("steps a chunk's image in place: clears the animated cells and draws every layer again in them alone", () => {
    const ground = new MemoryCells();
    const sea = new MemoryCells();
    ground.put(2, 2, 5);
    ground.put(3, 3, 5);
    sea.put(2, 2, 3);
    sea.put(3, 2, 3);
    const { renderer, surfaces, clock } = setup([tileLayer("ground", ground), tileLayer("sea", sea)]);
    frame(renderer);
    const base = surfaces.made[0];
    assert.ok(base !== undefined);
    base.reset();
    clock.advance(150);
    frame(renderer);
    const clip = base.callsOf("clip")[0];
    // The two animated cells form one run, row 2 from column 2, clipped in chunk-image pixels.
    assert.deepEqual(clip?.clips, [{ x: 32, y: 32, width: 32, height: 16 }]);
    assert.deepEqual(base.callsOf("drawImage").map((call) => [call.args[1], destination(call).x, destination(call).y]), [
      [64, 32, 32],
      [48, 32, 32],
      [48, 48, 32],
    ]);
    assert.equal(surfaces.made.length, 1);
  });

  test("steps the due chunks oldest first within the allowance, at least one a frame, so none freezes", () => {
    const cells = new MemoryCells();
    for (const [x, y] of [[0, 0], [40, 0], [0, 40], [40, 40]] as const) {
      cells.put(x, y, 3);
    }
    let time = 0;
    const { renderer } = setup([tileLayer("sea", cells)], { now: () => (time += 3) });
    frame(renderer, HOME, BIG);
    const counts: number[] = [];
    const waiting: number[] = [];
    for (let i = 0; i < 8; i++) {
      time += 100;
      const { stats } = frame(renderer, HOME, BIG);
      counts.push(stats.animated);
      waiting.push(stats.animationsWaiting);
    }
    assert.ok(counts.every((count) => count >= 1 && count < 4), counts.join(","));
    assert.ok(waiting.some((count) => count > 0));
    assert.ok(counts.reduce((sum, count) => sum + count, 0) >= 8);
  });
});

describe("bands and variants", () => {
  test("dims every layer but the highlighted one", () => {
    const a = new MemoryCells();
    const b = new MemoryCells();
    a.put(0, 0, 5);
    b.put(0, 0, 6);
    const { renderer } = setup([tileLayer("a", a), tileLayer("b", b)]);
    renderer.setHighlight("b");
    frame(renderer, HOME, BIG);
    const { view } = frame(renderer, HOME, BIG);
    const alphas = view.callsOf("drawImage").map((call) => call.alpha);
    assert.deepEqual(alphas, [0.35, 1]);
  });

  test("shows a layer bound to a variant only while it is selected, and swaps image layers' images", () => {
    const winter = new MemoryCells();
    winter.put(0, 0, 5);
    const snow = fakeImage("snow", 64, 64);
    const sky = fakeImage("sky", 64, 64);
    const image: ImageRenderLayer = {
      kind: "image", id: "sky", visible: true, opacity: 0.5, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
      image: { base: sky, variants: [{ dimension: "season", value: "winter", image: snow }] }, repeatX: false, repeatY: false,
    };
    const { renderer } = setup([image, tileLayer("snow", winter, { variant: { dimension: "season", value: "winter" } })]);
    frame(renderer, HOME, BIG);
    assert.deepEqual(images(frame(renderer, HOME, BIG).view), ["sky"]);
    assert.equal(frame(renderer, HOME, BIG).view.callsOf("drawImage")[0]?.alpha, 0.5);
    renderer.setVariants(new Map([["season", "winter"]]));
    frame(renderer, HOME, BIG);
    const shown = images(frame(renderer, HOME, BIG).view);
    assert.equal(shown[0], "snow");
    assert.equal(shown.length, 2);
  });

  test("repeats an image layer across the view", () => {
    const image: ImageRenderLayer = {
      kind: "image", id: "sky", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
      image: { base: fakeImage("sky", 256, 512) }, repeatX: true, repeatY: false,
    };
    const { renderer } = setup([image]);
    const { view } = frame(renderer, { x: 100, y: 0, zoom: 1 });
    // One fill with a pattern, whatever the zoom, instead of a copy per repetition.
    assert.equal(view.callsOf("drawImage").length, 0);
    assert.deepEqual(view.callsOf("createPattern").map((call) => call.args[1]), ["repeat-x"]);
    const fill = view.callsOf("fillRect")[1];
    assert.deepEqual(fill?.args, [0, 0, 512, 512]);
    assert.deepEqual((fill?.fill as unknown as { transform: unknown }).transform, { a: 1, b: 0, c: 0, d: 1, e: -100, f: 0 });
    const far = frame(renderer, { x: 0, y: 0, zoom: 0.125 }).view;
    assert.equal(far.callsOf("fillRect").length, 2);
  });
});

describe("hit tests", () => {
  test("find the cell under a point, with the zoom and a layer's parallax", () => {
    const { renderer } = setup([tileLayer("far", new MemoryCells(), { parallaxX: 0.5, parallaxY: 1 })]);
    const camera = { x: 100, y: 50, zoom: 2 };
    assert.deepEqual(renderer.cellAt({ x: 10, y: 10 }, camera, VIEW), { x: 6, y: 3 });
    // The view's center is at 100 + 128 = 228 across; half parallax shifts the layer by 114.
    assert.deepEqual(renderer.cellAt({ x: 300, y: 10 }, camera, VIEW), { x: 15, y: 3 });
    assert.deepEqual(renderer.cellAt({ x: 300, y: 10 }, camera, VIEW, "far"), { x: 8, y: 3 });
    assert.equal(renderer.cellAt({ x: 10, y: 10 }, camera, VIEW, "far"), null);
    assert.equal(renderer.cellAt({ x: -400, y: 0 }, HOME, VIEW), null);
  });

  test("find objects topmost first, rotated ones by their shape", () => {
    const objects = new Map<string, RenderObject>([
      ["low", { id: "low", x: 0, y: 0, width: 64, height: 64, rotation: 0, shape: "rectangle", gid: 0, visible: true, opacity: 1 }],
      ["high", { id: "high", x: 10, y: 30, width: 40, height: 40, rotation: 0, shape: "ellipse", gid: 0, visible: true, opacity: 1 }],
      ["turned", { id: "turned", x: 100, y: 100, width: 40, height: 10, rotation: 90, shape: "rectangle", gid: 0, visible: true, opacity: 1 }],
      ["hidden", { id: "hidden", x: 0, y: 0, width: 64, height: 64, rotation: 0, shape: "rectangle", gid: 0, visible: false, opacity: 1 }],
    ]);
    const layer: ObjectRenderLayer = {
      kind: "objects", id: "things", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
      objects, drawOrder: "topdown", color: null,
    };
    const { renderer } = setup([layer]);
    // Drawn top-down by their bottom edges, the ellipse (bottom 70) is drawn after the rectangle (bottom 64).
    assert.deepEqual(renderer.objectsAt({ x: 30, y: 40 }, HOME, VIEW).map((hit) => hit.object.id), ["high", "low"]);
    assert.deepEqual(renderer.objectsAt({ x: 60, y: 60 }, HOME, VIEW).map((hit) => hit.object.id), ["low"]);
    assert.deepEqual(renderer.objectsAt({ x: 95, y: 130 }, HOME, VIEW).map((hit) => hit.object.id), ["turned"]);
    assert.deepEqual(renderer.objectsAt({ x: 130, y: 105 }, HOME, VIEW).map((hit) => hit.object.id), []);
  });
});

describe("overlays", () => {
  test("record their static part once per chunk, bake it, and draw labels on every frame", () => {
    let recorded = 0;
    const { renderer } = setup([tileLayer("ground", new MemoryCells())]);
    renderer.addOverlay({
      id: "spots",
      drawChunk(painter, chunk) {
        recorded++;
        if (chunk.chunkX === 0 && chunk.chunkY === 0) {
          painter.cell(1, 1, { fill: "accent", description: "Spot of Ada" });
          painter.label("Ada", { x: 24, y: 16 });
        }
      },
    });
    frame(renderer);
    const { view } = frame(renderer);
    assert.equal(recorded, 1);
    assert.deepEqual(view.callsOf("fillText").map((call) => call.args[0]), ["Ada"]);
    assert.deepEqual(renderer.describeAt({ x: 20, y: 20 }, HOME, VIEW), [{ overlayId: "spots", description: "Spot of Ada" }]);
    renderer.invalidateOverlay("spots", [{ chunkX: 0, chunkY: 0 }]);
    frame(renderer);
    assert.equal(recorded, 2);
  });

  test("draw a shape that every image tile it meets records once per tile, clipped to that tile", () => {
    const { renderer } = setup([tileLayer("ground", new MemoryCells())]);
    renderer.addOverlay({
      id: "region",
      drawChunk(painter) {
        // Recorded by both tiles it meets, as an overlay that draws a large area does.
        painter.rect({ x: 480, y: 0, width: 64, height: 64 }, { fill: "progress", opacity: 0.2, description: "Comment" });
      },
    });
    const { view } = frame(renderer, { x: 256, y: 0, zoom: 1 });
    assert.equal(view.callsOf("fill").length, 2);
    assert.equal(view.callsOf("clip").length, 2);
  });

  test("switch an overlay off that throws, report it, and go on drawing the map", () => {
    const errors: string[] = [];
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer } = setup([tileLayer("ground", cells)], { onOverlayError: (id) => errors.push(id) });
    renderer.addOverlay({
      id: "broken",
      drawLive() {
        throw new Error("boom");
      },
    });
    frame(renderer);
    const { stats } = frame(renderer);
    assert.deepEqual(errors, ["broken"]);
    assert.equal(stats.drawn, 1);
    assert.throws(() => renderer.addOverlay({ id: "broken" }), /already on the map/);
  });

  test("draw live items in world space on every frame", () => {
    const { renderer } = setup([tileLayer("ground", new MemoryCells())]);
    const remove = renderer.addOverlay({
      id: "cursor",
      drawLive(painter) {
        painter.rect({ x: 16, y: 16, width: 16, height: 16 }, { stroke: "accent", description: "Cursor of Ada" });
      },
    });
    const { view } = frame(renderer, { x: 0, y: 0, zoom: 2 });
    const stroke = view.callsOf("stroke")[0];
    assert.equal(stroke?.transform[0], 2);
    assert.equal(renderer.needsFrame(), true);
    remove();
    assert.equal(frame(renderer).view.callsOf("stroke").length, 0);
  });
});

describe("the worker", () => {
  /** A worker that bakes nothing but answers every bake with a fake bitmap. */
  class EchoWorker implements WorkerPort {
    /** Receives answers. */
    onmessage: ((event: MessageEvent<FromWorker>) => void) | null = null;
    /** Receives failures. */
    onerror: ((event: ErrorEvent) => void) | null = null;
    /** The bitmaps handed out. */
    readonly bitmaps: { closed: number; name: string }[] = [];

    /**
     * Answers a bake at once.
     *
     * @param message - the message
     */
    postMessage(message: ToWorker): void {
      if (message.type === "bake") {
        const bitmap = { closed: 0, name: `bitmap${message.imageX},${message.imageY}@${message.level}`, width: 512 * message.level, height: 512 * message.level, close() { this.closed++; } };
        this.bitmaps.push(bitmap);
        queueMicrotask(() => this.onmessage?.({ data: { type: "baked", id: message.id, bitmap: bitmap as unknown as ImageBitmap, millis: 1 } } as MessageEvent<FromWorker>));
      }
    }

    /**
     * Does nothing.
     */
    terminate(): void {}
  }

  test("bakes in the worker, prefetches the far level, and copies a bitmap into a surface to patch it", async () => {
    // Node has no createImageBitmap, with which the worker gets copies of the tileset images; stand one in.
    const global = globalThis as { createImageBitmap?: unknown };
    global.createImageBitmap = (image: unknown) => Promise.resolve({ copyOf: image, close() {} });
    const worker = new EchoWorker();
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const surfaces = fakeSurfaces();
    const renderer = new MapRenderer({ map: map([tileLayer("ground", cells)]), tilesets: tilesets(), surfaces, baking: () => worker, now: fakeClock().now });
    assert.equal(renderer.bakingIn, "worker");
    frame(renderer);
    for (let i = 0; i < 5; i++) {
      await new Promise((resolve) => setImmediate(resolve));
    }
    const { stats } = frame(renderer);
    assert.equal(stats.missing, 0);
    assert.ok(worker.bitmaps.some((bitmap) => bitmap.name.endsWith("@0.125")));
    cells.paint([[1, 1, 6]]);
    const patched = worker.bitmaps.find((bitmap) => bitmap.name === "bitmap0,0@1");
    assert.equal(patched?.closed, 1);
    renderer.dispose();
    assert.ok(worker.bitmaps.every((bitmap) => bitmap.closed === 1));
    assert.equal(cells.listenerCount, 0);
    delete global.createImageBitmap;
  });
});

describe("the renderer's life", () => {
  test("needs no frame when nothing moves, bakes or animates", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer } = setup([tileLayer("ground", cells)]);
    frame(renderer);
    frame(renderer);
    assert.equal(renderer.needsFrame(), false);
  });

  test("tells the view when a change waits to be shown", () => {
    let told = 0;
    const cells = new MemoryCells();
    const { renderer } = setup([tileLayer("ground", cells)], { onInvalidate: () => told++ });
    frame(renderer);
    const before = told;
    cells.paint([[1, 1, 5]]);
    renderer.setHighlight("ground");
    assert.equal(told, before + 2);
  });

  test("tints an image layer once, multiplying and cutting back to its alpha", () => {
    const image: ImageRenderLayer = {
      kind: "image", id: "sky", visible: true, opacity: 1, tint: "#ff0000", offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
      image: { base: fakeImage("sky", 64, 64) }, repeatX: false, repeatY: false,
    };
    const { renderer, surfaces } = setup([image]);
    frame(renderer);
    frame(renderer);
    assert.equal(surfaces.made.length, 1);
    const tinted = surfaces.made[0];
    assert.deepEqual(tinted?.calls.filter((call) => call.op !== "clearRect").map((call) => `${call.op}:${call.composite}`), [
      ...Array.from({ length: 9 }, () => "drawImage:source-over"),
      "fillRect:multiply",
      "drawImage:destination-in",
    ]);
  });

  test("keeps the tinted copy of an image layer through a new atlas, and holds one copy per layer", () => {
    const sky: ImageRenderLayer = {
      kind: "image", id: "sky", visible: true, opacity: 1, tint: "#ff0000", offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
      image: { base: fakeImage("sky", 64, 64) }, repeatX: false, repeatY: false,
    };
    const { renderer, surfaces } = setup([sky]);
    const one = frame(renderer).stats.otherBytes;
    renderer.setTilesets(tilesets());
    renderer.setVariants(new Map([["season", "winter"]]));
    frame(renderer);
    assert.equal(surfaces.made.length, 1, "a new atlas and a variant leave the copy");
    renderer.setMap(map([{ ...sky, image: { base: fakeImage("sky2", 64, 64) } }]));
    frame(renderer);
    assert.equal(surfaces.made.length, 2, "another image makes another copy");
    renderer.setMap(map([{ ...sky, image: { base: fakeImage("sky3", 64, 64) }, tint: "#00ff00" }]));
    const changed = frame(renderer);
    assert.equal(surfaces.made.length, 3, "another tint makes another copy");
    assert.equal(changed.stats.otherBytes, one, "the copy of the old tint is gone");
    renderer.setMap(map([]));
    assert.equal(frame(renderer).stats.otherBytes, one - 64 * 64 * 4, "a layer that is gone keeps no copy");
  });

  test("bakes on the main thread again when the worker fails, taking over its jobs", async () => {
    const global = globalThis as { createImageBitmap?: unknown };
    global.createImageBitmap = (image: unknown) => Promise.resolve({ copyOf: image, close() {} });
    const port: WorkerPort = {
      onmessage: null,
      onerror: null,
      postMessage(message: ToWorker): void {
        if (message.type === "bake") {
          // The worker crashes on its first job.
          queueMicrotask(() => port.onerror?.({} as ErrorEvent));
        }
      },
      terminate(): void {},
    };
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const renderer = new MapRenderer({ map: map([tileLayer("ground", cells)]), tilesets: tilesets(), surfaces: fakeSurfaces(), baking: () => port, now: fakeClock().now });
    frame(renderer);
    for (let i = 0; i < 5; i++) {
      await new Promise((resolve) => setImmediate(resolve));
    }
    assert.equal(renderer.bakingIn, "main");
    frame(renderer);
    assert.equal(frame(renderer).stats.missing, 0);
    delete global.createImageBitmap;
  });

  test("ends once, and refuses to draw after", () => {
    const cells = new MemoryCells();
    const { renderer } = setup([tileLayer("ground", cells)]);
    frame(renderer);
    renderer.dispose();
    renderer.dispose();
    assert.equal(cells.listenerCount, 0);
    assert.throws(() => frame(renderer), /disposed/);
  });
});
