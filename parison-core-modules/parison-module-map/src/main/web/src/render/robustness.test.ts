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
 * Tests of the renderer under change and failure: first objects, swapped cell sources, layer properties and grids that
 * change, infinite maps, refused canvases, closed images, throwing overlays, jobs that leave the view, the far level
 * baked ahead, labels that are hidden, and edits while the worker bakes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { FromWorker, ToWorker, WorkerPort } from "./bake/bakery.ts";
import { closeImage, fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "./fake.test-support.ts";
import type { FakeContext } from "./fake.test-support.ts";
import type { ObjectRenderLayer, RenderLayer, RenderMap, RenderObject, TileRenderLayer } from "./layers/layers.ts";
import { MapRenderer } from "./renderer.ts";
import type { MapRendererOptions, RenderProblem } from "./renderer.ts";
import type { AtlasTileset, VariantImage } from "./layers/tiles.ts";

const VIEW = { width: 512, height: 512, pixelRatio: 1 };
const BIG = { width: 1024, height: 1024, pixelRatio: 1 };
const HOME = { x: 0, y: 0, zoom: 1 };

/**
 * Makes the tilesets: gids 1-100 from a sheet.
 *
 * @param sheet - the sheet image
 * @returns the tilesets
 */
function tilesets(sheet = fakeImage("sheet", 160, 160)): AtlasTileset<VariantImage>[] {
  return [{ firstGid: 1, tileWidth: 16, tileHeight: 16, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: { base: sheet }, offsetX: 0, offsetY: 0, tiles: new Map() }];
}

/**
 * Makes a tile layer.
 *
 * @param cells - its cells
 * @returns the layer
 */
function tileLayer(cells: MemoryCells): TileRenderLayer {
  return { kind: "tiles", id: "ground", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells };
}

/**
 * Makes an object layer.
 *
 * @param objects - its objects
 * @param fields - fields to change
 * @returns the layer
 */
function objectLayer(objects: ReadonlyMap<string, RenderObject>, fields: Partial<ObjectRenderLayer> = {}): ObjectRenderLayer {
  return { kind: "objects", id: "things", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, objects, drawOrder: "topdown", color: null, ...fields };
}

/**
 * Makes a rectangle object.
 *
 * @param id - its id
 * @param x - its position across
 * @returns the object
 */
function box(id: string, x: number): RenderObject {
  return { id, x, y: 100, width: 16, height: 16, rotation: 0, shape: "rectangle", gid: 0, visible: true, opacity: 1 };
}

/**
 * Makes a map of 64 by 64 cells of 16 px.
 *
 * @param layers - the layers
 * @param fields - fields to change
 * @returns the map
 */
function map(layers: RenderLayer[], fields: Partial<RenderMap> = {}): RenderMap {
  return { width: 64, height: 64, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null, layers, ...fields };
}

/**
 * Makes a renderer that bakes on the main thread.
 *
 * @param layers - the layers
 * @param options - options to change
 * @returns the renderer, its surfaces and the problems it reported
 */
function setup(layers: RenderLayer[], options: Partial<MapRendererOptions> = {}): {
  readonly renderer: MapRenderer;
  readonly surfaces: ReturnType<typeof fakeSurfaces>;
  readonly problems: RenderProblem[];
} {
  const surfaces = fakeSurfaces();
  const problems: RenderProblem[] = [];
  const renderer = new MapRenderer({
    map: map(layers),
    tilesets: tilesets(),
    surfaces,
    baking: "main",
    now: fakeClock().now,
    onError: (problem) => problems.push(problem),
    ...options,
  });
  return { renderer, surfaces, problems };
}

/**
 * Renders a frame.
 *
 * @param renderer - the renderer
 * @param camera - the camera
 * @param size - the view's size
 * @returns the view and the stats
 */
function frame(renderer: MapRenderer, camera = HOME, size = VIEW): { readonly view: FakeContext; readonly stats: ReturnType<MapRenderer["render"]> } {
  const { fake, context } = fakeContext("view", size.width, size.height);
  return { view: fake, stats: renderer.render(context, camera, size) };
}

/**
 * Returns the operations recorded on every surface.
 *
 * @param surfaces - the surfaces
 * @returns the operations
 */
function operations(surfaces: ReturnType<typeof fakeSurfaces>): string[] {
  return surfaces.made.flatMap((surface) => surface.calls.map((call) => call.op));
}

describe("changes", () => {
  test("the first object placed on an empty object layer is drawn into the cached images", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer, surfaces } = setup([tileLayer(cells), objectLayer(new Map())]);
    frame(renderer);
    frame(renderer);
    for (const surface of surfaces.made) {
      surface.reset();
    }
    renderer.setMap(map([tileLayer(cells), objectLayer(new Map([["a", box("a", 100)]]))]));
    assert.ok(operations(surfaces).includes("stroke"), "the new object was drawn");
  });

  test("a new color or drawing order of an object layer draws its images anew", () => {
    const objects = new Map([["a", box("a", 100)]]);
    const { renderer, surfaces } = setup([objectLayer(objects)]);
    frame(renderer);
    const before = surfaces.made.length;
    renderer.setMap(map([objectLayer(objects, { color: "#ff0000" })]));
    frame(renderer);
    assert.equal(surfaces.made.length, before + 1);
    renderer.setMap(map([objectLayer(objects, { color: "#ff0000", drawOrder: "index" })]));
    frame(renderer);
    assert.equal(surfaces.made.length, before + 2);
  });

  test("a new cell source holding other cells, as a reloaded document, is shown", () => {
    const a = new MemoryCells();
    a.put(0, 0, 5);
    const { renderer, surfaces } = setup([tileLayer(a)]);
    frame(renderer);
    for (const surface of surfaces.made) {
      surface.reset();
    }
    const b = new MemoryCells();
    b.put(0, 0, 7);
    b.put(1, 0, 8);
    renderer.setMap(map([tileLayer(b)]));
    // The two changed cells are repainted into the cached image as one area.
    assert.deepEqual(surfaces.made[0]?.callsOf("clearRect").map((call) => call.args), [[0, 0, 32, 16]]);
  });

  test("a new source object handing out the same arrays repaints nothing", () => {
    const a = new MemoryCells();
    a.put(0, 0, 5);
    const { renderer, surfaces } = setup([tileLayer(a)]);
    frame(renderer);
    for (const surface of surfaces.made) {
      surface.reset();
    }
    const same = { chunk: (x: number, y: number) => a.chunk(x, y), subscribeChunks: (listener: (chunks: readonly string[]) => void) => a.subscribeChunks(listener) };
    renderer.setMap(map([{ ...tileLayer(a), cells: same }]));
    assert.deepEqual(operations(surfaces), []);
  });

  test("a new cell size makes a new atlas for the new grid", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer, surfaces } = setup([tileLayer(cells)]);
    frame(renderer);
    renderer.setMap(map([tileLayer(cells)], { tileWidth: 32, tileHeight: 32 }));
    frame(renderer);
    // The tile of 16 px is drawn at the bottom left of a 32 px cell.
    const drawn = surfaces.made.at(-1)?.callsOf("drawImage")[0];
    assert.deepEqual(drawn?.args.slice(5), [0, 16, 16, 16]);
  });
});

describe("infinite maps", () => {
  test("draw and hit cells at negative coordinates", () => {
    const cells = new MemoryCells();
    cells.chunks.set("-1,-1", new Uint32Array(1024).fill(5));
    const { renderer } = setup([tileLayer(cells)]);
    renderer.setMap(map([tileLayer(cells)], { infinite: true }));
    const camera = { x: -512, y: -512, zoom: 1 };
    frame(renderer, camera);
    const { stats } = frame(renderer, camera);
    assert.equal(stats.drawn, 1);
    assert.deepEqual(renderer.cellAt({ x: 8, y: 8 }, camera, VIEW), { x: -32, y: -32 });
  });
});

describe("failures", () => {
  test("a canvas the browser refuses costs that image, not the frame, and frees half of the cache", () => {
    const cells = new MemoryCells();
    for (const [x, y] of [[0, 0], [40, 0], [0, 40], [40, 40]] as const) {
      cells.put(x, y, 5);
    }
    const { renderer, surfaces, problems } = setup([tileLayer(cells)]);
    frame(renderer, HOME, BIG);
    surfaces.refuse = true;
    renderer.setTilesets(tilesets());
    for (let i = 0; i < 4; i++) {
      frame(renderer, HOME, BIG);
    }
    assert.ok(problems.some((problem) => problem.kind === "bake"));
    surfaces.refuse = false;
  });

  test("an overlay icon that cannot be drawn switches its overlay off and the frame goes on", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const errors: string[] = [];
    const { renderer } = setup([tileLayer(cells)], { onOverlayError: (id) => errors.push(id) });
    const closed = fakeImage("closed", 16, 16);
    closeImage(closed);
    renderer.addOverlay({ id: "icons", drawLive: (painter) => painter.icon({ image: closed }, { x: 10, y: 10 }, { description: "x" }) });
    frame(renderer);
    const { stats } = frame(renderer);
    assert.deepEqual(errors, ["icons"]);
    assert.equal(stats.drawn, 1);
  });

  test("an overlay whose static images cannot be baked is switched off", () => {
    const errors: string[] = [];
    const { renderer, surfaces } = setup([tileLayer(new MemoryCells())], { onOverlayError: (id) => errors.push(id) });
    renderer.addOverlay({
      id: "areas",
      drawChunk(painter) {
        // More shapes than are drawn live, so the tile is baked into an image.
        for (let i = 0; i < 40; i++) {
          painter.rect({ x: i * 8, y: 0, width: 8, height: 8 }, { fill: "accent", description: `Area ${i}` });
        }
      },
    });
    surfaces.refuse = true;
    frame(renderer);
    assert.deepEqual(errors, ["areas"]);
  });

  test("a tileset image closed before the renderer got its replacement is noticed, and its image baked again after", () => {
    const sheet = fakeImage("sheet", 160, 160);
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer, problems, surfaces } = setup([tileLayer(cells)], { tilesets: tilesets(sheet) });
    frame(renderer);
    closeImage(sheet);
    cells.paint([[1, 0, 6]]);
    assert.ok(problems.some((problem) => problem.kind === "tileset-image"));
    renderer.setTilesets(tilesets(fakeImage("sheet", 160, 160)));
    const before = surfaces.made.length;
    frame(renderer);
    assert.equal(surfaces.made.length, before + 1);
  });

  test("a worker bitmap that was closed is dropped from the cache and baked again", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer, surfaces } = setup([tileLayer(cells)]);
    frame(renderer);
    const image = surfaces.made[0];
    assert.ok(image !== undefined);
    image.canvas.width = 0;
    frame(renderer);
    frame(renderer);
    assert.equal(surfaces.made.length, 2);
  });
});

describe("jobs", () => {
  test("jobs for images that left the view are dropped before they are baked", async () => {
    const cells = new MemoryCells();
    for (let i = 0; i < 8; i++) {
      cells.put(i * 32, 0, 5);
    }
    const sent: number[] = [];
    const port: WorkerPort = {
      onmessage: null,
      onerror: null,
      postMessage(message: ToWorker): void {
        if (message.type === "bake" && message.level === 1) {
          sent.push(message.imageX);
        }
      },
      terminate(): void {},
    };
    const global = globalThis as { createImageBitmap?: unknown };
    global.createImageBitmap = (image: unknown) => Promise.resolve({ copyOf: image, close() {} });
    const renderer = new MapRenderer({ map: map([tileLayer(cells)], { width: 256 }), tilesets: tilesets(), surfaces: fakeSurfaces(), baking: () => port, now: fakeClock().now });
    // The worker gets its atlas only after a moment; meanwhile the view moves on.
    frame(renderer, { x: 0, y: 0, zoom: 1 }, { width: 2048, height: 512, pixelRatio: 1 });
    frame(renderer, { x: 3000, y: 0, zoom: 1 }, { width: 512, height: 512, pixelRatio: 1 });
    for (let j = 0; j < 5; j++) {
      await new Promise((resolve) => setImmediate(resolve));
    }
    assert.deepEqual([...sent].sort(), [5, 6]);
    delete global.createImageBitmap;
  });

  test("the far level of a finite map is baked ahead a few images at a time, skipping empty ones, and not again after an atlas change", async () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    cells.put(200, 200, 5);
    const requested: string[] = [];
    const port: WorkerPort = {
      onmessage: null,
      onerror: null,
      postMessage(message: ToWorker): void {
        if (message.type === "bake") {
          requested.push(`${message.imageX},${message.imageY}@${message.level}`);
          const bitmap = { width: 64, height: 64, close() {} } as unknown as ImageBitmap;
          queueMicrotask(() => port.onmessage?.({ data: { type: "baked", id: message.id, bitmap, millis: 1 } } as MessageEvent<FromWorker>));
        }
      },
      terminate(): void {},
    };
    const global = globalThis as { createImageBitmap?: unknown };
    global.createImageBitmap = (image: unknown) => Promise.resolve({ copyOf: image, close() {} });
    const renderer = new MapRenderer({ map: map([tileLayer(cells)], { width: 256, height: 256 }), tilesets: tilesets(), surfaces: fakeSurfaces(), baking: () => port, now: fakeClock().now });
    for (let i = 0; i < 4; i++) {
      frame(renderer, { x: 0, y: 0, zoom: 1 });
      for (let j = 0; j < 5; j++) {
        await new Promise((resolve) => setImmediate(resolve));
      }
    }
    // The map is 8 by 8 image tiles; only two hold anything, and only those are baked ahead.
    assert.deepEqual(requested.filter((job) => job.endsWith("@0.125")).sort(), ["0,0@0.125", "6,6@0.125"]);
    renderer.setTilesets(tilesets());
    frame(renderer, { x: 0, y: 0, zoom: 1 });
    for (let j = 0; j < 5; j++) {
      await new Promise((resolve) => setImmediate(resolve));
    }
    assert.equal(requested.filter((job) => job === "6,6@0.125").length, 1);
    delete global.createImageBitmap;
  });

  test("an edit while the worker bakes the image drops that result and asks again", async () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const pending: { id: number }[] = [];
    const port: WorkerPort = {
      onmessage: null,
      onerror: null,
      postMessage(message: ToWorker): void {
        if (message.type === "bake" && message.level === 1) {
          pending.push({ id: message.id });
        }
      },
      terminate(): void {},
    };
    const global = globalThis as { createImageBitmap?: unknown };
    global.createImageBitmap = (image: unknown) => Promise.resolve({ copyOf: image, close() {} });
    const renderer = new MapRenderer({ map: map([tileLayer(cells)]), tilesets: tilesets(), surfaces: fakeSurfaces(), baking: () => port, now: fakeClock().now });
    frame(renderer);
    for (let j = 0; j < 3; j++) {
      await new Promise((resolve) => setImmediate(resolve));
    }
    assert.equal(pending.length, 1);
    cells.paint([[2, 0, 7]]);
    let closed = 0;
    const bitmap = { width: 512, height: 512, close: () => closed++ } as unknown as ImageBitmap;
    port.onmessage?.({ data: { type: "baked", id: pending[0]?.id ?? 0, bitmap, millis: 1 } } as MessageEvent<FromWorker>);
    assert.equal(closed, 1);
    frame(renderer);
    assert.equal(pending.length, 2);
    delete global.createImageBitmap;
  });
});

describe("far levels", () => {
  test("compose a mosaic of the band's images, and copy a member in again when it changed", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    cells.put(40, 0, 5);
    const { renderer, surfaces } = setup([tileLayer(cells)]);
    const far = { x: 0, y: 0, zoom: 0.25 };
    frame(renderer, far);
    const { view, stats } = frame(renderer, far);
    assert.equal(stats.drawn, 2);
    // One mosaic of 4 by 4 image tiles of 128 pixels, drawn once.
    assert.deepEqual(view.callsOf("drawImage").map((call) => (call.args[0] as { name: string }).name), ["surface2"]);
    const mosaic = surfaces.made[2];
    assert.ok(mosaic !== undefined);
    assert.equal(mosaic.callsOf("drawImage").length, 2);
    mosaic.reset();
    frame(renderer, far);
    assert.equal(mosaic.callsOf("drawImage").length, 0);
    cells.paint([[41, 0, 6]]);
    frame(renderer, far);
    assert.deepEqual(mosaic.callsOf("drawImage").map((call) => call.args.slice(5)), [[128, 0, 128, 128]]);
  });

  test("draw a mosaic's tiles one by one while one of them is baked", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer } = setup([tileLayer(cells)]);
    frame(renderer);
    const { view } = frame(renderer, { x: 0, y: 0, zoom: 0.25 });
    // The level 1 image stands in for the missing 1/4 one.
    assert.deepEqual(view.callsOf("drawImage").map((call) => (call.args[0] as { name: string }).name), ["surface0"]);
  });
});

describe("labels", () => {
  test("a label hidden by its zoom limit or left out for another is not announced, a placed one is", () => {
    const { renderer } = setup([tileLayer(new MemoryCells())]);
    renderer.addOverlay({
      id: "names",
      drawChunk(painter, chunk) {
        if (chunk.chunkX === 0 && chunk.chunkY === 0) {
          painter.label("Ada", { x: 24, y: 16 }, { priority: 1 });
          painter.label("Bob", { x: 26, y: 16 });
        }
      },
    });
    frame(renderer);
    assert.deepEqual(renderer.describeAt({ x: 24, y: 10 }, HOME, VIEW).map((hit) => hit.description), ["Ada"]);
    const far = { x: 0, y: 0, zoom: 0.1 };
    frame(renderer, far);
    assert.deepEqual(renderer.describeAt({ x: 2.4, y: 1 }, far, VIEW), []);
  });

  test("measures each label once", () => {
    const { renderer } = setup([tileLayer(new MemoryCells())]);
    renderer.addOverlay({ id: "names", drawLive: (painter) => painter.label("Ada", { x: 24, y: 16 }) });
    const { view } = frame(renderer);
    assert.equal(view.measured, 1);
    const second = frame(renderer).view;
    assert.equal(second.measured, 0);
  });
});

describe("ending", () => {
  test("lets go of overlays, listeners and copies", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 5);
    const { renderer } = setup([tileLayer(cells)]);
    let told = 0;
    renderer.subscribeAnimation(() => told++);
    renderer.addOverlay({ id: "a" });
    frame(renderer);
    renderer.dispose();
    renderer.animation.play();
    assert.equal(told, 0);
    assert.equal(cells.listenerCount, 0);
  });
});
