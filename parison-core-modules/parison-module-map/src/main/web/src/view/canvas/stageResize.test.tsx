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
 * Tests of how the map's view follows a change of its box: a pane beside it hidden or shown leaves the map where it
 * is on the screen, a window resized keeps the middle, and the zoom stays either way.
 *
 * @packageDocumentation
 */

import { describe, expect, test } from "vitest";

import { fakeStage } from "../fixture.test-support.ts";
import { MapStage } from "./stage.ts";

/** The width of the explorer beside the editor, as the shell shows it. */
const EXPLORER = 256;

/**
 * A stage with a size, a corner on the page and a camera somewhere on a map without bounds.
 *
 * @returns the stage
 */
function placedStage(): MapStage {
  const stage = new MapStage(fakeStage());
  stage.resize({ width: 800, height: 600 }, 1, { x: 300, y: 60 });
  stage.setCamera({ x: 120, y: 40, zoom: 2 });
  return stage;
}

/**
 * Where a point on the screen shows the map.
 *
 * @param stage - the stage
 * @param screenX - the point's distance from the page's left edge
 * @param origin - the view's left edge on the page
 * @returns the map's x under the point
 */
function mapXAt(stage: MapStage, screenX: number, origin: number): number {
  const camera = stage.camera;
  if (camera === null) {
    throw new Error("the stage has no camera");
  }
  return camera.x + (screenX - origin) / camera.zoom;
}

describe("the map's view when its box changes", () => {
  test("hiding the explorer leaves every tile where it was on the screen and keeps the zoom", () => {
    const stage = placedStage();
    const before = mapXAt(stage, 700, 300);

    stage.resize({ width: 800 + EXPLORER, height: 600 }, 1, { x: 300 - EXPLORER, y: 60 });

    expect(stage.camera?.zoom).toBe(2);
    expect(mapXAt(stage, 700, 300 - EXPLORER)).toBeCloseTo(before, 6);
    expect(stage.camera?.y).toBe(40);
  });

  test("showing the explorer again brings back the very view from before", () => {
    const stage = placedStage();
    stage.resize({ width: 800 + EXPLORER, height: 600 }, 1, { x: 300 - EXPLORER, y: 60 });

    stage.resize({ width: 800, height: 600 }, 1, { x: 300, y: 60 });

    expect(stage.camera).toEqual({ x: 120, y: 40, zoom: 2 });
  });

  test("a window made wider keeps the middle of the map in the middle of the view", () => {
    const stage = placedStage();
    const middle = 120 + 800 / 2 / 2;

    stage.resize({ width: 1000, height: 600 }, 1, { x: 300, y: 60 });

    expect(stage.camera?.zoom).toBe(2);
    expect((stage.camera?.x ?? 0) + 1000 / 2 / 2).toBeCloseTo(middle, 6);
  });

  test("a canvas attached after the size is known gets that size, so its picture is neither stretched nor cut", () => {
    const stage = new MapStage(fakeStage());
    stage.resize({ width: 580, height: 358 }, 2, { x: 0, y: 0 });
    const canvas = document.createElement("canvas");
    stage.attach(canvas, null, null);
    expect([canvas.width, canvas.height]).toEqual([1160, 716]);
    stage.dispose();
  });
});
