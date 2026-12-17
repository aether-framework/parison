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
 * Tests of what an embedding view changes of a running renderer: the base variants, whether live overlays keep it
 * drawing, its share of the memory, and a canvas memory the browser took.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { fakeClock, fakeContext, fakeImage, fakeSurfaces, MemoryCells } from "./fake.test-support.ts";
import type { TileRenderLayer } from "./layers/layers.ts";
import { MapRenderer } from "./renderer.ts";
import type { MapRendererOptions } from "./renderer.ts";

/** The view of the tests. */
const VIEW = { width: 512, height: 512, pixelRatio: 1 };

/** The camera of the tests. */
const HOME = { x: 0, y: 0, zoom: 1 };

/**
 * Makes a renderer of one tile layer with an animated tile in view.
 *
 * @param options - options to change
 * @param layer - fields of the layer to change
 * @returns the renderer, its surfaces and a function that draws a frame
 */
function setup(options: Partial<MapRendererOptions> = {}, layer: Partial<TileRenderLayer> = {}): {
  readonly renderer: MapRenderer;
  readonly surfaces: ReturnType<typeof fakeSurfaces>;
  readonly frame: (zoom?: number) => ReturnType<MapRenderer["render"]>;
} {
  const cells = new MemoryCells();
  cells.put(2, 2, 3);
  const surfaces = fakeSurfaces();
  const renderer = new MapRenderer({
    map: {
      width: 256, height: 256, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null,
      layers: [{ kind: "tiles", id: "ground", visible: true, opacity: 1, tint: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1, cells, ...layer }],
    },
    tilesets: [{
      firstGid: 1, tileWidth: 16, tileHeight: 16, columns: 10, tileCount: 100, margin: 0, spacing: 0, image: { base: fakeImage("sheet", 160, 160) }, offsetX: 0, offsetY: 0,
      tiles: new Map([[2, { animation: [{ tileId: 2, duration: 100 }, { tileId: 3, duration: 100 }] }]]),
    }],
    surfaces,
    baking: "main",
    now: fakeClock().now,
    ...options,
  });
  return { renderer, surfaces, frame: (zoom = 1) => renderer.render(fakeContext("view", 512, 512).context, { ...HOME, zoom }, VIEW) };
}

describe("a running renderer", () => {
  test("takes new base variants: a layer bound to the base shows", () => {
    const { renderer, frame } = setup({}, { variant: { dimension: "season", value: "summer" } });
    frame();
    assert.equal(frame().drawn, 0);
    renderer.setVariants(new Map(), new Map([["season", "summer"]]));
    frame();
    assert.ok(frame().drawn > 0);
    renderer.setVariants(new Map(), new Map([["season", "winter"]]));
    frame();
    assert.equal(frame().drawn, 0);
  });

  test("needs no frame for a live overlay once live drawing is off, and needs it again when it is on", () => {
    const { renderer, frame } = setup({ reducedMotion: true });
    renderer.addOverlay({ id: "figures", drawLive: () => undefined });
    frame();
    frame();
    assert.equal(renderer.needsFrame(), true);
    renderer.setLive(false);
    frame();
    assert.equal(renderer.needsFrame(), false);
    renderer.setLive(true);
    assert.equal(renderer.needsFrame(), true);
  });

  test("gives memory back at once when its budget shrinks", () => {
    const { renderer, frame } = setup({ reducedMotion: true });
    frame();
    frame();
    frame(0.5);
    // The near level's images and the far one's are both kept.
    const full = frame(0.5).cacheBytes;
    renderer.setBudget(4);
    const left = frame(0.5);
    assert.ok(left.cacheBytes < full);
    assert.equal(left.missing, 0);
  });

  test("draws every image anew after the browser took its surfaces", () => {
    let asked = 0;
    const { renderer, surfaces, frame } = setup({ reducedMotion: true, onInvalidate: () => asked++ });
    frame();
    frame();
    assert.equal(frame().missing, 0);
    const made = surfaces.made.length;
    asked = 0;
    renderer.surfacesLost();
    assert.ok(asked > 0);
    assert.ok(frame().missing > 0);
    assert.ok(surfaces.made.length > made);
    assert.equal(frame().missing, 0);
  });
});
