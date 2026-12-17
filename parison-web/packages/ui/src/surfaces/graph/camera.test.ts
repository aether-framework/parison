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
 * Tests of the graph's camera: what a person looks at stays there, and nobody loses the picture.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { countInView, fitPicture, followNode, holdPicture, laneNameTop, nextNode, READABLE_ZOOM, reveal, startPicture, stepZoom, wheel, zoomAbout } from "./camera.ts";

const VIEW = { width: 800, height: 400 };
const PICTURE = { width: 3000, height: 900 };

test("zooming keeps the point under the pointer in its place", () => {
  const before = { x: -120, y: 40, zoom: 0.8 };
  const at = { x: 300, y: 200 };
  const after = zoomAbout(before, 1.5, at);
  assert.ok(Math.abs((at.x - before.x) / before.zoom - (at.x - after.x) / after.zoom) < 1e-9);
  assert.ok(Math.abs((at.y - before.y) / before.zoom - (at.y - after.y) / after.zoom) < 1e-9);
  assert.equal(zoomAbout(before, 99, at).zoom, 2);
  assert.equal(zoomAbout(before, Number.NaN, at).zoom, 1);
});

test("the wheel zooms, and a sideways swipe or Shift moves", () => {
  const camera = { x: 0, y: 0, zoom: 1 };
  const still = { deltaX: 0, deltaY: 0, deltaMode: 0, ctrlKey: false, shiftKey: false };
  assert.ok(wheel(camera, { ...still, deltaY: -100 }, { x: 0, y: 0 }, 400).zoom > 1);
  assert.deepEqual(wheel(camera, { ...still, deltaX: 30, deltaY: 10 }, { x: 0, y: 0 }, 400), { x: -30, y: -10, zoom: 1 });
  assert.deepEqual(wheel(camera, { ...still, deltaY: 50, shiftKey: true }, { x: 0, y: 0 }, 400), { x: -50, y: 0, zoom: 1 });
});

test("the steps walk up and down and end", () => {
  assert.equal(stepZoom(1, 1), 1.25);
  assert.equal(stepZoom(1, -1), 0.8);
  assert.equal(stepZoom(2, 1), 2);
  assert.equal(stepZoom(0.2, -1), 0.2);
});

test("a part of the picture always stays in the view", () => {
  for (const far of [-1e6, 1e6]) {
    const held = holdPicture({ x: far, y: far, zoom: 1 }, PICTURE, VIEW);
    assert.ok(held.x < VIEW.width && held.x + PICTURE.width > 0);
    assert.ok(held.y < VIEW.height && held.y + PICTURE.height > 0);
  }
});

test("a picture begins at its first node, readable, and fits whole when asked", () => {
  const start = startPicture(PICTURE, { x: 0, y: 60, width: 184, height: 80 }, VIEW);
  assert.deepEqual(start, { x: 16, y: 16, zoom: READABLE_ZOOM });
  const wide = startPicture(PICTURE, { x: 1400, y: 0, width: 200, height: 80 }, VIEW);
  assert.equal(wide.x + 1500 * READABLE_ZOOM, 400, "the first node stands in the middle");
  const fit = fitPicture(PICTURE, VIEW);
  assert.ok(fit.x >= 0 && fit.x + PICTURE.width * fit.zoom <= VIEW.width);
  assert.equal(fitPicture({ width: 100, height: 100 }, VIEW).zoom, 1, "a small picture is not blown up");
});

test("a node stays in place when the picture around it changes, without empty room before the beginning", () => {
  const camera = { x: -300, y: 40, zoom: 0.5 };
  assert.deepEqual(followNode(camera, { x: 800, y: 100 }, { x: 1000, y: 100 }), { x: -400, y: 40, zoom: 0.5 });
  assert.deepEqual(followNode(camera, { x: 2000, y: 400 }, { x: 800, y: 100 }), { x: 16, y: 40, zoom: 0.5 });
});

test("showing a node moves as little as needed", () => {
  const camera = { x: 0, y: 0, zoom: 1 };
  assert.equal(reveal(camera, { x: 100, y: 100, width: 184, height: 80 }, VIEW), camera);
  assert.equal(reveal(camera, { x: 900, y: 100, width: 184, height: 80 }, VIEW).x, 800 - 44 - 184 - 900);
  assert.ok(Number.isFinite(reveal(camera, { x: 900, y: 100, width: 184, height: 80 }, { width: 100, height: 50 }).x));
});

test("the arrow keys follow a row before they leave it", () => {
  const box = (x: number, y: number) => ({ x, y, width: 100, height: 50 });
  const nodes = new Map([["a", box(0, 0)], ["b", box(400, 0)], ["c", box(150, 200)]]);
  assert.equal(nextNode(nodes, "a", "ArrowRight"), "b");
  assert.equal(nextNode(nodes, "a", "ArrowDown"), "c");
  assert.equal(nextNode(nodes, "a", "ArrowLeft"), null);
  assert.equal(nextNode(nodes, "b", "Home"), "a");
  assert.equal(nextNode(nodes, "a", "End"), "c");
});

test("a picture too wide for the smallest zoom is fitted by its height, and keeps the place being read", () => {
  const wide = { width: 98000, height: 400 };
  const reading = { x: -20000, y: 0, zoom: 1 };
  const fit = fitPicture(wide, VIEW, reading);
  assert.ok(fit.zoom > 0.9, "not an unreadable strip");
  assert.ok(Math.abs((VIEW.width / 2 - fit.x) / fit.zoom - (VIEW.width / 2 - reading.x) / reading.zoom) < 1e-6, "the middle keeps its place");
  assert.equal(fitPicture(wide, VIEW).x, VIEW.width / 2 - ((VIEW.width / 2 - 16) / fit.zoom) * fit.zoom, "without a place it begins at the left");
  assert.equal(countInView([{ x: 0, y: 0, width: 100, height: 50 }, { x: 5000, y: 0, width: 100, height: 50 }], { x: 0, y: 0, zoom: 1 }, VIEW), 1);
});

test("a picture first fits the width, but never below the size at which titles stay readable", () => {
  const first = { x: 12, y: 40, width: 216, height: 80 };
  const near = startPicture({ width: 900, height: 300 }, first, VIEW);
  assert.ok(near.zoom >= READABLE_ZOOM && near.zoom < 1, "a little too wide: it shrinks to fit");
  assert.ok(near.x >= 0 && near.x + 900 * near.zoom <= VIEW.width, "and is seen whole");
  assert.equal(startPicture({ width: 700, height: 300 }, first, VIEW).zoom, 1, "a picture that fits is not shrunk");
  const long = startPicture({ width: 2400, height: 300 }, first, VIEW);
  assert.equal(long.zoom, READABLE_ZOOM, "a long one keeps readable titles");
  assert.equal(long.x, 16, "and begins at its beginning, so the rest is cut off at the edge and plainly goes on");
});

test("a picture that fits the view at a readable zoom opens whole, with nothing cut off below", () => {
  const first = { x: 0, y: 0, width: 184, height: 80 };
  const start = startPicture({ width: 700, height: 450 }, first, VIEW);
  assert.ok(start.zoom >= READABLE_ZOOM && start.zoom < 1);
  assert.ok(start.y >= 0 && start.y + 450 * start.zoom <= VIEW.height, "the last row is in the view");
  assert.equal(startPicture({ width: 2400, height: 900 }, first, VIEW).zoom, READABLE_ZOOM, "a large one still keeps readable titles");
});

test("the name of a row has clear room above the first node at every zoom, or it gives way", () => {
  for (let zoom = 0.2; zoom <= 2; zoom += 0.05) {
    const lane = { cards: 80 * zoom };
    const at = laneNameTop(lane.cards, 18, 26);
    if (at !== null) assert.ok(at + 18 + 8 <= lane.cards + 1e-9, `at zoom ${zoom.toFixed(2)} the name ends at least 8px above the cards`);
  }
  assert.notEqual(laneNameTop(80, 18, 26), null, "there is room at a readable zoom");
  assert.equal(laneNameTop(30, 18, 26), null, "when there is none the name does not sit on the cards");
});
