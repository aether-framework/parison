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
 * Tests of the renderer's geometry: zoom levels, parallax, visible image tiles without clamps, seamless device
 * rectangles and chunk keys.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { NO_SHIFT, deviceRect, imageRect, imagesOf, layerShift, mipLevelFor, parseChunkKey, visibleImages } from "./geometry.ts";

const VIEW = { width: 1200, height: 800, pixelRatio: 1 };

describe("zoom levels", () => {
  test("take the smallest level at or above the device scale, 1 above 1 and 1/8 below it", () => {
    assert.equal(mipLevelFor(4), 1);
    assert.equal(mipLevelFor(1), 1);
    assert.equal(mipLevelFor(0.75), 1);
    assert.equal(mipLevelFor(0.5), 0.5);
    assert.equal(mipLevelFor(0.3), 0.5);
    assert.equal(mipLevelFor(0.25), 0.25);
    assert.equal(mipLevelFor(0.2), 0.25);
    assert.equal(mipLevelFor(0.125), 0.125);
    assert.equal(mipLevelFor(0.01), 0.125);
  });
});

describe("parallax and offsets", () => {
  test("a layer moving with the map is not shifted", () => {
    assert.deepEqual(layerShift(NO_SHIFT, { x: 500, y: 300, zoom: 2 }, VIEW, 0, 0), { x: 0, y: 0 });
  });

  test("a layer fixed to the view moves with the view's center, measured from the parallax origin", () => {
    // The view's center is at 500 + 600 / 2 = 800 across and 300 + 400 / 2 = 500 down.
    const shift = layerShift({ offsetX: 0, offsetY: 0, parallaxX: 0, parallaxY: 0 }, { x: 500, y: 300, zoom: 2 }, VIEW, 100, 0);
    assert.deepEqual(shift, { x: 700, y: 500 });
  });

  test("half parallax moves half as far, and the offset adds", () => {
    const shift = layerShift({ offsetX: 3, offsetY: -4, parallaxX: 0.5, parallaxY: 0.5 }, { x: 0, y: 0, zoom: 1 }, VIEW, 0, 0);
    assert.deepEqual(shift, { x: 303, y: 196 });
  });
});

describe("visible image tiles", () => {
  test("cover the view at zoom 1", () => {
    assert.deepEqual(visibleImages({ x: 0, y: 0, zoom: 1 }, VIEW, { x: 0, y: 0 }), { x0: 0, y0: 0, x1: 2, y1: 1 });
  });

  test("reach to negative coordinates, as an infinite map has them", () => {
    assert.deepEqual(visibleImages({ x: -1000, y: -600, zoom: 1 }, VIEW, { x: 0, y: 0 }), { x0: -2, y0: -2, x1: 0, y1: 0 });
  });

  test("follow the layer's shift and widen by a margin", () => {
    assert.deepEqual(visibleImages({ x: 1024, y: 512, zoom: 1 }, VIEW, { x: 512, y: 0 }, 1), { x0: 0, y0: 0, x1: 4, y1: 3 });
  });

  test("of a rectangle, edges included only when crossed", () => {
    assert.deepEqual(imagesOf({ x: -1, y: 0, width: 513, height: 512 }), { x0: -1, y0: 0, x1: 0, y1: 0 });
    assert.deepEqual(imageRect(-1, 2), { chunkX: -1, chunkY: 2, x: -512, y: 1024, width: 512, height: 512 });
  });
});

describe("device rectangles", () => {
  test("of neighboring image tiles share their edge at any zoom and pixel ratio", () => {
    for (const zoom of [0.33, 0.7, 1.37, 2.5]) {
      for (const pixelRatio of [1, 1.25, 2]) {
        const camera = { x: 13.7, y: 5.1, zoom };
        const left = deviceRect(imageRect(-1, 2), camera, pixelRatio, { x: 0, y: 0 });
        const right = deviceRect(imageRect(0, 2), camera, pixelRatio, { x: 0, y: 0 });
        const below = deviceRect(imageRect(-1, 3), camera, pixelRatio, { x: 0, y: 0 });
        assert.equal(left.x + left.width, right.x, `across at ${zoom} x ${pixelRatio}`);
        assert.equal(left.y + left.height, below.y, `down at ${zoom} x ${pixelRatio}`);
        assert.ok(Number.isInteger(left.x) && Number.isInteger(left.width));
      }
    }
  });

  test("scale with the zoom and the pixel ratio", () => {
    assert.deepEqual(deviceRect({ x: 512, y: 0, width: 512, height: 512 }, { x: 0, y: 0, zoom: 0.5 }, 2, { x: 0, y: 0 }), {
      x: 512,
      y: 0,
      width: 512,
      height: 512,
    });
  });
});

describe("chunk keys", () => {
  test("are read, negative ones too, and malformed ones refused", () => {
    assert.deepEqual(parseChunkKey("3,-2"), { chunkX: 3, chunkY: -2 });
    assert.deepEqual(parseChunkKey("-4,-4"), { chunkX: -4, chunkY: -4 });
    assert.equal(parseChunkKey("3"), null);
    assert.equal(parseChunkKey(",2"), null);
    assert.equal(parseChunkKey("1.5,2"), null);
  });
});
