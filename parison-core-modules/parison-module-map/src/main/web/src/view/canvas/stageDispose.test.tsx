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
 * Tests that a stage that ended stays quiet: a frame or a timer that still arrives afterwards draws nothing and tells
 * nobody, because the page it would touch may already be gone.
 *
 * @packageDocumentation
 */

import { describe, expect, test, vi } from "vitest";

import { fakeStage } from "../fixture.test-support.ts";
import { MapStage, type StageEnvironment } from "./stage.ts";

/**
 * An environment whose frames are held by the test and whose cancel does nothing, as a frame already on its way is.
 *
 * @param frames - receives the callbacks asked for
 * @param contexts - counts the times the view's context was asked for
 * @returns the environment
 */
function heldFrames(frames: Array<() => void>, contexts: { count: number }): StageEnvironment {
  const base = fakeStage();
  return {
    ...base,
    context: (canvas) => {
      contexts.count += 1;
      return base.context(canvas);
    },
    frame: (callback) => frames.push(callback),
    cancel: () => undefined,
  };
}

describe("a stage that ended", () => {
  test("a frame that still arrives draws nothing", () => {
    const frames: Array<() => void> = [];
    const contexts = { count: 0 };
    const stage = new MapStage(heldFrames(frames, contexts));
    stage.attach(document.createElement("canvas"), null);
    stage.resize({ width: 320, height: 240 }, 1, { x: 0, y: 0 });
    expect(frames.length).toBeGreaterThan(0);

    stage.dispose();
    for (const frame of frames.splice(0)) {
      frame();
    }

    expect(contexts.count).toBe(0);
  });

  test("a change after the end tells no listener", () => {
    const stage = new MapStage(fakeStage());
    stage.dispose();
    const listener = vi.fn();
    stage.subscribe(listener);

    stage.setHover({ x: 1, y: 1 });

    expect(listener).not.toHaveBeenCalled();
  });
});
