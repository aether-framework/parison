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
 * Tests of the map view's camera, its opening view and the regions its layers load.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { MapGeometry } from "../../render/orientation.ts";
import { centerCamera, clampZoom, fitCamera, holdMap, keepInView, MAX_ZOOM, MIN_ZOOM, panBy, stepZoom, viewRect, wheelStep, wheelZoom, zoomAbout, zoomPercent } from "./camera.ts";
import { objectArea } from "./regions.ts";
import { openingCamera } from "./stage.ts";

const VIEW = { width: 1000, height: 600 };

describe("the wheel, the same in every layout", () => {
  test("zooms with the wheel, faster with a pinch, and moves with a sideways swipe", () => {
    assert.deepEqual(wheelStep({ deltaX: 0, deltaY: 100, deltaMode: 0, ctrlKey: false }, 600), { kind: "zoom", delta: 100 });
    assert.deepEqual(wheelStep({ deltaX: 0, deltaY: -3, deltaMode: 1, ctrlKey: false }, 600), { kind: "zoom", delta: -48 });
    assert.deepEqual(wheelStep({ deltaX: 0, deltaY: 2, deltaMode: 0, ctrlKey: true }, 600), { kind: "zoom", delta: 8 });
    assert.deepEqual(wheelStep({ deltaX: 5, deltaY: 1, deltaMode: 0, ctrlKey: false }, 600), { kind: "pan", dx: -5, dy: -1 });
    assert.deepEqual(wheelStep({ deltaX: 1, deltaY: 0, deltaMode: 2, ctrlKey: false }, 600), { kind: "pan", dx: -600, dy: -0 });
  });
});

describe("zoom", () => {
  test("steps walk Tiled's ladder and stop at its ends", () => {
    assert.equal(stepZoom(1, 1), 1.5);
    assert.equal(stepZoom(1, -1), 0.75);
    assert.equal(stepZoom(0.9, 1), 1);
    assert.equal(stepZoom(MAX_ZOOM, 1), MAX_ZOOM);
    assert.equal(stepZoom(MIN_ZOOM, -1), MIN_ZOOM);
    assert.equal(clampZoom(Number.NaN), 1);
    assert.equal(clampZoom(1000), MAX_ZOOM);
  });

  test("about a point keeps the world point under it", () => {
    const camera = { x: 100, y: 50, zoom: 1 };
    const at = { x: 300, y: 200 };
    const next = zoomAbout(camera, 2, at);
    assert.equal(next.zoom, 2);
    assert.equal(camera.x + at.x / camera.zoom, next.x + at.x / next.zoom);
    assert.equal(camera.y + at.y / camera.zoom, next.y + at.y / next.zoom);
  });

  test("by the wheel is smooth, bounded and goes both ways", () => {
    assert.ok(wheelZoom(1, -100) > 1);
    assert.ok(wheelZoom(1, 100) < 1);
    assert.equal(wheelZoom(1, -100000), wheelZoom(1, -200));
    assert.equal(zoomPercent(0.0625), 6.3);
    assert.equal(zoomPercent(1.5), 150);
  });
});

describe("placing the camera", () => {
  test("fit centers the whole rectangle with room at the edges", () => {
    const camera = fitCamera({ x: 0, y: 0, width: 2000, height: 600 }, VIEW, 0);
    assert.equal(camera.zoom, 0.5);
    const rect = viewRect(camera, VIEW);
    assert.equal(rect.x + rect.width / 2, 1000);
    assert.equal(rect.y + rect.height / 2, 300);
  });

  test("every finite map opens whole, an infinite one at its origin", () => {
    assert.equal(openingCamera({ x: 0, y: 0, width: 800, height: 480 }, VIEW).zoom > 1, true);
    const master = openingCamera({ x: 0, y: 0, width: 720 * 16, height: 480 * 16 }, VIEW);
    const shown = viewRect(master, VIEW);
    assert.ok(shown.x <= 0 && shown.y <= 0 && shown.x + shown.width >= 720 * 16 && shown.y + shown.height >= 480 * 16);
    assert.deepEqual(openingCamera(null, VIEW), centerCamera({ x: 0, y: 0 }, 1, VIEW));
  });

  test("panning never loses a finite map, and never holds an infinite one", () => {
    const bounds = { x: 0, y: 0, width: 400, height: 400 };
    const far = panBy({ x: 0, y: 0, zoom: 1 }, 5000, 5000);
    const held = holdMap(far, bounds, VIEW);
    const rect = viewRect(held, VIEW);
    assert.ok(rect.x + rect.width >= 64 && rect.y + rect.height >= 64);
    assert.equal(holdMap(far, null, VIEW), far);
  });

  test("the keyboard cursor stays in view with a margin, and nothing moves when it is", () => {
    const camera = { x: 0, y: 0, zoom: 1 };
    assert.equal(keepInView(camera, { x: 100, y: 100, width: 16, height: 16 }, VIEW), camera);
    const moved = keepInView(camera, { x: 1200, y: 100, width: 16, height: 16 }, VIEW, 48);
    assert.equal(moved.x, 1200 + 16 + 48 - 1000);
    assert.equal(moved.y, 0);
  });
});

describe("object areas", () => {
  test("are the world rectangle on orthogonal maps and its projection back on isometric ones", () => {
    const flat = new MapGeometry({ width: 10, height: 10, tileWidth: 16, tileHeight: 16 });
    assert.deepEqual(objectArea(flat, { x: 10, y: 20, width: 30, height: 40 }), { x: 10, y: 20, width: 30, height: 40 });
    const iso = new MapGeometry({ width: 10, height: 10, tileWidth: 32, tileHeight: 16, orientation: "isometric" });
    const area = objectArea(iso, { x: 0, y: 0, width: 320, height: 160 });
    assert.ok(area.width > 0 && area.height > 0);
  });
});
