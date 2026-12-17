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
 * Tests of the life of a stage: it follows a change of the motion setting but keeps what the person chose, draws no
 * frame while it does not run and nothing changes, and stops while the browser has taken its canvas.
 *
 * @packageDocumentation
 */

import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import type { MapRenderer } from "../../render/renderer.ts";
import { fakeStage } from "../fixture.test-support.ts";
import { MapStage } from "./stage.ts";

/** An empty map. */
const MAP = { width: 8, height: 8, tileWidth: 16, tileHeight: 16, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null, layers: [] };

/** No tilesets, the same list every time. */
const NONE: readonly never[] = [];

/** A stage with its canvas and what it drew. */
interface Made {
  /** The stage. */
  readonly stage: MapStage;
  /** Its canvas. */
  readonly canvas: HTMLCanvasElement;
  /** The renderer. */
  readonly renderer: () => MapRenderer;
  /** Returns the frames drawn since the last call. */
  readonly frames: () => number;
}

/**
 * Makes a stage that shows an empty map.
 *
 * @param reducedMotion - whether the person asks for less motion
 * @returns the stage
 */
function make(reducedMotion = false): Made {
  const base = fakeStage();
  let made: MapRenderer | null = null;
  let count = 0;
  const stage = new MapStage({
    ...base,
    renderer: (options) => {
      made = base.renderer(options);
      const render = made.render.bind(made);
      made.render = (...args) => {
        count++;
        return render(...args);
      };
      return made;
    },
  });
  const canvas = document.createElement("canvas");
  stage.attach(canvas, null);
  stage.startAt("fit");
  stage.resize({ width: 320, height: 240 }, 1);
  stage.setScene(MAP, NONE, { reducedMotion });
  return {
    stage,
    canvas,
    renderer: () => made as unknown as MapRenderer,
    frames: () => {
      const frames = count;
      count = 0;
      return frames;
    },
  };
}

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("motion", () => {
  test("a change of the motion setting pauses and plays the animations", () => {
    const { stage, renderer } = make();
    expect(renderer().animation.playing).toBe(true);
    stage.setScene(MAP, NONE, { reducedMotion: true });
    expect(renderer().animation.playing).toBe(false);
    expect(stage.status().playing).toBe(false);
    stage.setScene(MAP, NONE, { reducedMotion: false });
    expect(renderer().animation.playing).toBe(true);
  });

  test("what the person chose stays until the setting asks for less motion", () => {
    const { stage, renderer } = make();
    stage.setPlaying(false);
    stage.setScene(MAP, NONE, { reducedMotion: true });
    stage.setScene(MAP, NONE, { reducedMotion: false });
    expect(renderer().animation.playing).toBe(false);
    stage.setPlaying(true);
    stage.setScene(MAP, NONE, { reducedMotion: true });
    expect(renderer().animation.playing).toBe(false);
    stage.setPlaying(true);
    stage.setScene(MAP, NONE, { reducedMotion: true });
    expect(renderer().animation.playing).toBe(true);
  });
});

describe("a stage that does not run", () => {
  test("draws no frame in a second in which nothing changes, and one for each change", () => {
    const { stage, frames, renderer } = make();
    stage.setOverlay({ id: "figures", drawLive: () => undefined });
    vi.advanceTimersByTime(100);
    expect(frames()).toBeGreaterThan(5);
    stage.setRunning(false);
    vi.advanceTimersByTime(100);
    frames();
    vi.advanceTimersByTime(1000);
    expect(frames()).toBe(0);
    expect(renderer().animation.playing).toBe(false);
    stage.request();
    vi.advanceTimersByTime(1000);
    expect(frames()).toBe(1);
    stage.setRunning(true);
    vi.advanceTimersByTime(100);
    expect(frames()).toBeGreaterThan(5);
    expect(renderer().animation.playing).toBe(true);
  });

  test("is told before its first scene, and the motion setting does not start it", () => {
    const base = fakeStage();
    let renderer: MapRenderer | null = null;
    const stage = new MapStage({ ...base, renderer: (options) => (renderer = base.renderer(options)) });
    stage.setRunning(false);
    stage.setScene(MAP, NONE, { reducedMotion: true });
    stage.setScene(MAP, NONE, { reducedMotion: false });
    expect((renderer as unknown as MapRenderer).animation.playing).toBe(false);
  });
});

describe("a canvas the browser took", () => {
  test("no frame is drawn while it is gone; when it is back, every surface is made anew", () => {
    const { stage, canvas, frames, renderer } = make();
    stage.setOverlay({ id: "figures", drawLive: () => undefined });
    vi.advanceTimersByTime(50);
    const lost = vi.spyOn(renderer(), "surfacesLost");
    const event = new Event("contextlost", { cancelable: true });
    canvas.dispatchEvent(event);
    // A canceled loss is never restored.
    expect(event.defaultPrevented).toBe(false);
    expect(stage.status().lost).toBe(true);
    frames();
    stage.request();
    vi.advanceTimersByTime(1000);
    expect(frames()).toBe(0);
    canvas.dispatchEvent(new Event("contextrestored"));
    expect(stage.status().lost).toBe(false);
    expect(lost).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(50);
    expect(frames()).toBeGreaterThan(0);
  });

  test("a canvas that comes back while the stage is scrolled away is drawn when it returns", () => {
    const { stage, canvas, frames } = make();
    canvas.dispatchEvent(new Event("contextlost"));
    stage.attach(null, null);
    canvas.dispatchEvent(new Event("contextrestored"));
    stage.attach(canvas, null);
    vi.advanceTimersByTime(10);
    expect(stage.status().lost).toBe(false);
    expect(frames()).toBeGreaterThan(0);
  });

  test("another canvas is drawn at once, and the lost one no longer counts", () => {
    const { stage, canvas, frames } = make();
    canvas.dispatchEvent(new Event("contextlost"));
    const next = document.createElement("canvas");
    stage.attach(next, null);
    vi.advanceTimersByTime(10);
    expect(frames()).toBeGreaterThan(0);
    canvas.dispatchEvent(new Event("contextlost"));
    expect(stage.status().lost).toBe(false);
  });

  test("an ended stage hears nothing of its canvas", () => {
    const { stage, canvas } = make();
    stage.dispose();
    canvas.dispatchEvent(new Event("contextlost"));
    expect(stage.status().lost).toBe(false);
  });
});

describe("figures between the layers", () => {
  test("given before the first scene are asked for once there is one, with every frame while the stage runs", () => {
    const stage = new MapStage(fakeStage());
    let asked = 0;
    stage.setFigures(() => {
      asked++;
      return [];
    });
    expect(stage.depth().from).toBe("none");
    stage.attach(document.createElement("canvas"), null);
    stage.startAt("fit");
    stage.resize({ width: 320, height: 240 }, 1);
    vi.advanceTimersByTime(100);
    expect(asked).toBe(0);
    stage.setScene(MAP, NONE, { reducedMotion: true });
    vi.advanceTimersByTime(100);
    expect(asked).toBeGreaterThan(5);
    stage.setRunning(false);
    vi.advanceTimersByTime(100);
    asked = 0;
    vi.advanceTimersByTime(1000);
    expect(asked).toBe(0);
    stage.setRunning(true);
    stage.setFigures(null);
    vi.advanceTimersByTime(1000);
    expect(asked).toBe(0);
  });
});
