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
 * Tests of animation timing: the clock and its pause, finding animated tiles, when an overlay is due, and the
 * quality ladder that stretches the steps under load without ever stopping them.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { AnimationClock, cellKey, isDue, nextChangeOf, oldestFirst, scanImage } from "./animation.ts";
import { MapGeometry } from "../orientation.ts";
import { fakeImage, MemoryCells } from "../fake.test-support.ts";
import { QUALITY_LADDER, QualityLadder } from "../quality.ts";
import { TileAtlas } from "./tiles.ts";
import type { AtlasTile } from "./tiles.ts";

/**
 * Makes an atlas whose gid 2 animates with frames of 100 ms and gid 5 with frames of 250 ms.
 *
 * @returns the atlas
 */
function atlas(): TileAtlas {
  return new TileAtlas([{
    firstGid: 1,
    tileWidth: 16,
    tileHeight: 16,
    columns: 10,
    tileCount: 100,
    margin: 0,
    spacing: 0,
    image: fakeImage("sheet", 160, 160),
    offsetX: 0,
    offsetY: 0,
    tiles: new Map<number, AtlasTile>([
      [1, { animation: [{ tileId: 1, duration: 100 }, { tileId: 2, duration: 100 }] }],
      [4, { animation: [{ tileId: 4, duration: 250 }, { tileId: 5, duration: 250 }] }],
    ]),
  }], 16, 16);
}

describe("the animation clock", () => {
  test("runs from 0 when playing", () => {
    const clock = new AnimationClock(true, 1000);
    assert.equal(clock.playing, true);
    assert.equal(clock.time(1250), 250);
  });

  test("starts paused on the first frame under reduced motion, and plays on request", () => {
    const clock = new AnimationClock(false, 1000);
    assert.equal(clock.time(5000), 0);
    clock.play(5000);
    assert.equal(clock.time(5100), 100);
  });

  test("stands still while paused and goes on from there, telling its listeners once per change", () => {
    const clock = new AnimationClock(true, 0);
    let told = 0;
    const stop = clock.subscribe(() => told++);
    clock.pause(300);
    clock.pause(400);
    assert.equal(clock.time(900), 300);
    clock.play(1000);
    clock.play(1100);
    assert.equal(clock.time(1050), 350);
    assert.equal(told, 2);
    stop();
    clock.pause(2000);
    assert.equal(told, 2);
  });
});

describe("finding animated tiles", () => {
  test("finds the lowest animated layer, the area and the distinct gids of a chunk", () => {
    const below = new MemoryCells();
    const above = new MemoryCells();
    below.put(1, 1, 1);
    above.put(3, 2, 2);
    above.put(4, 2, 2);
    above.put(10, 10, 5);
    above.put(40, 10, 2);
    const scan = scanImage(atlas(), new MapGeometry({ width: 100, height: 100, tileWidth: 16, tileHeight: 16 }), [
      (x: number, y: number) => below.chunk(x, y),
      null,
      (x: number, y: number) => above.chunk(x, y),
    ], 0, 0);
    const animated = [cellKey(3, 2), cellKey(4, 2), cellKey(10, 10)];
    assert.deepEqual(scan, {
      empty: false,
      animated: {
        lowest: 2,
        bounds: { x: 48, y: 32, width: 128, height: 144 },
        gids: [2, 5],
        cells: 3,
        positions: new Map(animated.map((key) => [key, 2])),
        // Rows of animated cells, one rectangle for the two neighbors.
        rects: [{ x: 48, y: 32, width: 32, height: 16 }, { x: 160, y: 160, width: 16, height: 16 }],
        affected: new Set(animated),
      },
    });
  });

  test("tells a still image from an empty one, and reaches across chunks at negative coordinates", () => {
    const cells = new MemoryCells();
    cells.put(0, 0, 1);
    cells.put(-1, -1, 2);
    const geometry = new MapGeometry({ width: 100, height: 100, tileWidth: 16, tileHeight: 16, infinite: true });
    assert.deepEqual(scanImage(atlas(), geometry, [(x: number, y: number) => cells.chunk(x, y)], 0, 0), { empty: false, animated: null });
    assert.deepEqual(scanImage(atlas(), geometry, [(x: number, y: number) => cells.chunk(x, y)], 2, 2), { empty: true, animated: null });
    assert.equal(scanImage(atlas(), geometry, [(x: number, y: number) => cells.chunk(x, y)], -1, -1).animated?.cells, 1);
  });

  test("on other orientations repaints the animated tiles' bounds and every cell that may reach into them", () => {
    const cells = new MemoryCells();
    cells.put(2, 2, 2);
    const geometry = new MapGeometry({ width: 8, height: 8, tileWidth: 32, tileHeight: 16, orientation: "isometric" });
    const scan = scanImage(atlas(), geometry, [(x: number, y: number) => cells.chunk(x, y)], 0, 0);
    // Cell 2,2 lies at (128 + 0 - 16, 32); the 16 by 16 tile is drawn at its bottom left.
    assert.deepEqual(scan.animated?.rects, [{ x: 112, y: 32, width: 16, height: 16 }]);
    assert.ok(scan.animated?.affected.has(cellKey(2, 2)));
    assert.ok(scan.animated?.affected.has(cellKey(1, 2)));
    assert.ok(scan.animated?.affected.has(cellKey(3, 3)));
  });

  test("names the next frame change of several tiles", () => {
    assert.equal(nextChangeOf(atlas(), [2, 5], 120), 200);
    assert.equal(nextChangeOf(atlas(), [5], 120), 250);
    assert.equal(nextChangeOf(atlas(), [], 120), Infinity);
  });
});

describe("due overlays", () => {
  test("are due when never drawn, or when a frame changed and the interval passed", () => {
    assert.equal(isDue({ drawnAt: -Infinity, nextChange: -Infinity }, 0, 0, 1000), true);
    assert.equal(isDue({ drawnAt: 1000, nextChange: 200 }, 199, 5000, 0), false);
    assert.equal(isDue({ drawnAt: 1000, nextChange: 200 }, 200, 1000, 0), true);
    assert.equal(isDue({ drawnAt: 1000, nextChange: 200 }, 200, 1099, 100), false);
    assert.equal(isDue({ drawnAt: 1000, nextChange: 200 }, 200, 1100, 100), true);
  });

  test("are taken the longest waiting first", () => {
    const order = oldestFirst([
      { name: "b", drawnAt: 20, nextChange: 0 },
      { name: "new", drawnAt: -Infinity, nextChange: -Infinity },
      { name: "a", drawnAt: 10, nextChange: 0 },
    ]).map((item) => item.name);
    assert.deepEqual(order, ["new", "a", "b"]);
  });
});

describe("the quality ladder", () => {
  test("starts at the best step, with the levels' own intervals", () => {
    const ladder = new QualityLadder();
    assert.equal(ladder.label(), "3ms@1x");
    assert.equal(ladder.interval(1), 0);
    assert.equal(ladder.interval(0.25), 100);
    assert.equal(ladder.interval(0.125), 200);
  });

  test("steps down when the renderer's own work goes over its budget", () => {
    const ladder = new QualityLadder();
    for (let frame = 0; frame < 15; frame++) {
      ladder.record(frame * 16, 6);
    }
    assert.equal(ladder.stepIndex, 1);
    assert.equal(ladder.interval(1), (1000 / 60) * 1.5);
    assert.equal(ladder.interval(0.125), 300);
  });

  test("steps down when frames come late, but not after a pause", () => {
    const late = new QualityLadder();
    for (let frame = 0; frame < 15; frame++) {
      late.record(frame * 40, 1);
    }
    assert.equal(late.stepIndex, 1);
    const paused = new QualityLadder();
    for (let frame = 0; frame < 30; frame++) {
      paused.record(frame * 1000, 1);
    }
    assert.equal(paused.stepIndex, 0);
  });

  test("never goes below its last step, where animations still step", () => {
    const ladder = new QualityLadder();
    for (let frame = 0; frame < 2000; frame++) {
      ladder.record(frame * 16, 50);
    }
    assert.equal(ladder.stepIndex, QUALITY_LADDER.length - 1);
    assert.ok(Number.isFinite(ladder.interval(0.125)));
    assert.equal(ladder.interval(0.125), 1200);
  });

  test("climbs one step after 60 comfortable frames, frames of 2.9 ms counting as comfortable", () => {
    const ladder = new QualityLadder();
    let time = 0;
    for (let frame = 0; frame < 15; frame++) {
      ladder.record((time += 16), 6);
    }
    assert.equal(ladder.stepIndex, 1);
    for (let frame = 0; frame < 59; frame++) {
      ladder.record((time += 16), 2.9);
    }
    assert.equal(ladder.stepIndex, 1);
    ladder.record(time + 16, 2.9);
    assert.equal(ladder.stepIndex, 0);
  });

  test("does not count the gap after a frame that asked for none as late, as when the view draws on demand", () => {
    const ladder = new QualityLadder();
    let time = 0;
    for (let frame = 0; frame < 60; frame++) {
      // Each frame comes 40 ms after one that needed no follower: a slow drag, a wheel step, a worker's answer.
      ladder.record((time += 40), 1, false);
    }
    assert.equal(ladder.stepIndex, 0);
    for (let frame = 0; frame < 15; frame++) {
      ladder.record((time += 40), 1, true);
    }
    assert.equal(ladder.stepIndex, 1);
  });
});
