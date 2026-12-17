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
 * Tests of the rules of a shot: what it shows, where it stops at the map's edge, what it does with values that make no
 * sense, and how its moves become cuts.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import type { StageShot } from "../../stage-api/camera.ts";
import { betweenCameras, centerCamera, viewRect } from "../../view/canvas/camera.ts";
import { cameraOfShot, leavesZoom, MovesToCuts, pictureOf, REST_MS } from "./cameraShot.ts";

/** The stage's size. */
const VIEW = { width: 960, height: 600 };

/** A map of 100 by 100 cells. */
const MAP = { x: 0, y: 0, width: 1600, height: 1600 };

/** The game's picture. */
const FRAME = { width: 480, height: 270 };

/**
 * Returns the middle of what a camera shows.
 *
 * @param shot - the shot
 * @param bounds - the map
 * @returns the middle and the zoom
 */
function middle(shot: StageShot, bounds: typeof MAP | null = MAP): { readonly x: number; readonly y: number; readonly zoom: number } {
  const camera = cameraOfShot(shot, VIEW, bounds, 3);
  const view = viewRect(camera, VIEW);
  return { x: view.x + view.width / 2, y: view.y + view.height / 2, zoom: camera.zoom };
}

describe("the camera of a shot", () => {
  test("fits the game's picture whole into the stage", () => {
    assert.deepEqual(middle({ center: { x: 800, y: 700 }, frame: FRAME }), { x: 800, y: 700, zoom: 2 });
  });

  test("keeps the picture inside a finite map, not the dimmed stage around it, and follows anywhere on an infinite one", () => {
    assert.deepEqual(middle({ center: { x: 0, y: 5000 }, frame: FRAME }), { x: 240, y: 1600 - 135, zoom: 2 });
    assert.deepEqual(middle({ center: { x: 0, y: 5000 }, frame: FRAME }, null), { x: 0, y: 5000, zoom: 2 });
  });

  test("centers a map that is smaller than the picture, along each side on its own", () => {
    assert.deepEqual(middle({ center: { x: 999, y: 10 }, frame: FRAME }, { x: 0, y: 0, width: 320, height: 1600 }), { x: 160, y: 135, zoom: 2 });
  });

  test("without a picture takes its own zoom or keeps the person's", () => {
    assert.equal(middle({ center: { x: 500, y: 500 }, zoom: 1.5 }).zoom, 1.5);
    assert.equal(middle({ center: { x: 500, y: 500 }, zoom: "keep" }).zoom, 3);
    assert.equal(middle({ center: { x: 500, y: 500 } }).zoom, 3);
  });

  test("a picture or a zoom that makes no sense counts as none", () => {
    for (const frame of [{ width: 0, height: 270 }, { width: 480, height: Number.NaN }, { width: Number.POSITIVE_INFINITY, height: 1 }]) {
      assert.equal(pictureOf({ center: { x: 0, y: 0 }, frame }), null);
    }
    assert.equal(leavesZoom({ center: { x: 0, y: 0 }, zoom: Number.NaN }), true);
    assert.equal(leavesZoom({ center: { x: 0, y: 0 }, zoom: -1 }), true);
    assert.equal(leavesZoom({ center: { x: 0, y: 0 }, frame: FRAME }), false);
  });

  test("the picture never leaves a map it fits on (seeded)", () => {
    const random = seeded(7);
    for (let run = 0; run < 500; run++) {
      const bounds = { x: Math.floor(random() * 400) - 200, y: Math.floor(random() * 400) - 200, width: 480 + random() * 2000, height: 270 + random() * 2000 };
      const at = middle({ center: { x: random() * 6000 - 3000, y: random() * 6000 - 3000 }, frame: FRAME }, bounds);
      assert.ok(at.x - 240 >= bounds.x - 1e-6 && at.x + 240 <= bounds.x + bounds.width + 1e-6, `run ${String(run)}`);
      assert.ok(at.y - 135 >= bounds.y - 1e-6 && at.y + 135 <= bounds.y + bounds.height + 1e-6, `run ${String(run)}`);
    }
  });
});

describe("a camera between two", () => {
  test("starts at the one and ends at exactly the other", () => {
    const from = centerCamera({ x: 100, y: 100 }, 1, VIEW);
    const to = centerCamera({ x: 900, y: 300 }, 4, VIEW);
    const start = betweenCameras(from, to, 0, VIEW);
    assert.ok(Math.abs(start.x - from.x) < 1e-9 && Math.abs(start.y - from.y) < 1e-9 && start.zoom === 1);
    assert.deepEqual(betweenCameras(from, to, 1, VIEW), to);
    assert.equal(betweenCameras(from, to, 0.5, VIEW).zoom, 2);
  });
});

describe("moves that become cuts", () => {
  /**
   * Plays a shot that moves along x, a frame every 16 milliseconds.
   *
   * @param at - returns the middle at a time
   * @param until - when to stop
   * @returns what was shown, each with its time, whenever it changed
   */
  function play(at: (time: number) => number, until: number): { readonly time: number; readonly x: number }[] {
    const cuts = new MovesToCuts();
    const shown: { readonly time: number; readonly x: number }[] = [];
    for (let time = 0; time <= until; time += 16) {
      const { shot } = cuts.take({ center: { x: at(time), y: 100 }, frame: FRAME }, time, FRAME);
      if (shot.center.x !== shown.at(-1)?.x) {
        shown.push({ time, x: shot.center.x });
      }
    }
    return shown;
  }

  test("a cut shows in its own frame", () => {
    assert.deepEqual(play((time) => (time < 800 ? 100 : 1000), 2000), [{ time: 0, x: 100 }, { time: 800, x: 1000 }]);
  });

  test("a short move shows its end, not the way there", () => {
    const shown = play((time) => 500 + Math.min(100, Math.max(0, (time - 800) / 10)), 3000);
    assert.equal(shown.at(-1)?.x, 600);
    assert.ok(shown.length <= 3, JSON.stringify(shown));
  });

  test("a long walk turns page by page, and what it follows stays in the middle half", () => {
    const walk = (time: number): number => time / 10;
    const shown = play(walk, 10_000);
    assert.ok(shown.length >= 7 && shown.length <= 11, String(shown.length));
    for (let i = 1; i < shown.length; i++) {
      assert.ok((shown[i]?.x ?? 0) - (shown[i - 1]?.x ?? 0) <= FRAME.width / 4 + 2);
    }
  });

  test("however it moves, a shot at rest is shown after a moment (seeded)", () => {
    for (let seed = 1; seed <= (process.env["PARISON_SEEDS"] === "all" ? 200 : 20); seed++) {
      const random = seeded(seed);
      const cuts = new MovesToCuts();
      let shot: StageShot = { center: { x: 0, y: 0 } };
      let time = 0;
      for (let i = 0; i < 100; i++) {
        time += random() * 100;
        if (random() < 0.7) {
          shot = { center: { x: random() * 300, y: random() * 300 }, ...(random() < 0.3 ? { frame: FRAME } : random() < 0.5 ? { zoom: 1 + random() } : {}) };
        }
        cuts.take(shot, time, FRAME);
      }
      const rested = cuts.take(shot, time + REST_MS, FRAME);
      assert.equal(rested.waiting, false, `seed ${String(seed)}`);
      assert.deepEqual(rested.shot, shot, `seed ${String(seed)}`);
    }
  });
});
