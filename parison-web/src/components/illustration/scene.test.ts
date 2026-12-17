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
 * Tests of a scene's timeline: the presets' frames, the pointer, the still frame and the offsets the Web Animations
 * API needs.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { Illustration } from "../../api/types.ts";
import { sceneFrames } from "./scene.ts";

/** A map editor's scene: point at a tile, press, the spawn point appears, then it rests. */
const PLACE: NonNullable<Illustration["scene"]> = {
  steps: [
    { kind: "pointTo", layer: "tile", millis: 600 },
    { kind: "click", millis: 300 },
    { kind: "layerIn", layer: "spawn", millis: 400 },
    { kind: "still", millis: 0 },
    { kind: "hold", millis: 1500 },
  ],
  millis: 2800,
  stillAfter: 3,
  hiddenAtStart: ["spawn"],
};

describe("sceneFrames", () => {
  const frames = sceneFrames(PLACE, new Map([["tile", { x: 96, y: 50 }]]), { x: 80, y: 50 }, 160);

  it("lasts as long as its steps", () => {
    assert.equal(frames.millis, 2800);
  });

  it("starts a layer that appears hidden and fades it in during its step", () => {
    const spawn = frames.layers.get("spawn");
    assert.ok(spawn !== undefined);
    assert.deepEqual(spawn[0], { offset: 0, opacity: 0 });
    assert.deepEqual(spawn.slice(1, 3), [
      { offset: 900 / 2800, opacity: 0 },
      { offset: 1300 / 2800, opacity: 1 },
    ]);
    assert.deepEqual(spawn[spawn.length - 1], { offset: 1, opacity: 1 });
  });

  it("brings the pointer in from below and to the right, to the middle of the layer", () => {
    const pointer = frames.pointer;
    assert.ok(pointer !== null);
    assert.equal(pointer[0]?.opacity, 0);
    assert.ok((pointer[0]?.x ?? 0) > 96 && (pointer[0]?.y ?? 0) > 50);
    const arrived = pointer.find((frame) => frame.offset === 600 / 2800 && frame.opacity === 1);
    assert.deepEqual(arrived && { x: arrived.x, y: arrived.y }, { x: 96, y: 50 });
  });

  it("presses where the pointer is", () => {
    assert.equal(frames.presses.length, 1);
    assert.deepEqual(frames.presses[0]?.at, { x: 96, y: 50 });
    assert.ok(frames.pointer?.some((frame) => frame.scale < 1));
  });

  it("shows the frame at the still mark while it does not play, the result without the pointer", () => {
    assert.equal(frames.still.layers.get("spawn"), 1);
    assert.equal(frames.still.pointer, null);
  });

  it("steps the pointer aside after a press, so the effect it caused is not under it", () => {
    const pointer = frames.pointer ?? [];
    const pressEnd = pointer.findIndex((frame) => frame.offset === 900 / 2800 && frame.scale === 1);
    assert.ok(pressEnd >= 0);
    const after = pointer.slice(pressEnd + 1).filter((frame) => frame.offset > 900 / 2800);
    const last = after.at(-1);
    assert.ok(last !== undefined);
    assert.ok(last.x > 96 && last.y > 50, `the pointer ends at ${last.x}, ${last.y}`);
    // It is out of the way within the effect's step, which ends at 1300.
    const aside = after.find((frame) => frame.x > 96);
    assert.ok(aside !== undefined && aside.offset <= 1300 / 2800);
  });

  it("keeps every offset ascending within 0 and 1", () => {
    for (const list of [...frames.layers.values(), frames.pointer ?? []]) {
      let last = 0;
      for (const frame of list) {
        assert.ok(frame.offset >= last && frame.offset <= 1, `offset ${frame.offset} after ${last}`);
        last = frame.offset;
      }
    }
  });

  it("swaps two layers at once and points at the middle of the picture when a layer cannot be measured", () => {
    const swap = sceneFrames(
      {
        steps: [
          { kind: "pointTo", layer: "unknown", millis: 600 },
          { kind: "swap", layer: "line", to: "translated", millis: 500 },
        ],
        millis: 1100,
        stillAfter: 2,
        hiddenAtStart: ["translated"],
      },
      new Map(),
      { x: 80, y: 50 },
      160,
    );
    assert.equal(swap.layers.get("line")?.at(-1)?.opacity, 0);
    assert.equal(swap.layers.get("translated")?.at(-1)?.opacity, 1);
    const arrived = swap.pointer?.find((frame) => frame.offset === 600 / 1100 && frame.opacity === 1);
    assert.deepEqual(arrived && { x: arrived.x, y: arrived.y }, { x: 80, y: 50 });
  });

  it("has no pointer when the scene never points", () => {
    const plain = sceneFrames({ steps: [{ kind: "layerOut", layer: "a", millis: 400 }], millis: 400, stillAfter: 0, hiddenAtStart: [] }, new Map(), { x: 0, y: 0 }, 100);
    assert.equal(plain.pointer, null);
    assert.equal(plain.still.layers.get("a"), 1);
  });
});
