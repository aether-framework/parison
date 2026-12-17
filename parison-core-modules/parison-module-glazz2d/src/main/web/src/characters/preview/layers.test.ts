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
 * Tests of the preview layers: they draw the foot box and the emote bubble from the character's Glazz2D values or
 * the engine's, change nothing they are handed, and draw nothing they cannot place.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { PreviewLayerContext } from "../npcSlots.ts";
import { drawEmote, drawFoot, emoteAnchor, footBox } from "./layers.ts";

/** A call on the fake context. */
interface Call {
  /** The method or property. */
  readonly name: string;
  /** Its arguments or value. */
  readonly args: readonly unknown[];
}

/**
 * Creates a canvas context that records every call and property write.
 *
 * @returns the context and the calls
 */
function recording(): { readonly context: CanvasRenderingContext2D; readonly calls: Call[] } {
  const calls: Call[] = [];
  const context = new Proxy({} as Record<string, unknown>, {
    get: (_target, name) => (name === "canvas" ? undefined : (...args: unknown[]) => void calls.push({ name: String(name), args })),
    set: (_target, name, value) => {
      calls.push({ name: `=${String(name)}`, args: [value] });
      return true;
    },
  }) as unknown as CanvasRenderingContext2D;
  return { context, calls };
}

/**
 * Freezes a value and everything in it.
 *
 * @param value - the value
 * @returns the value
 */
function deepFreeze<T>(value: T): T {
  if (typeof value === "object" && value !== null) {
    Object.values(value).forEach(deepFreeze);
    Object.freeze(value);
  }
  return value;
}

/**
 * Creates the layer context of a 32 by 48 frame with feet at 12..20, 40..44.
 *
 * @param context - the canvas context
 * @param aspects - the character's aspects
 * @returns the layer context
 */
function layerOf(context: CanvasRenderingContext2D, aspects?: Record<string, unknown>): PreviewLayerContext {
  const rig = deepFreeze({ frameWidth: 32, frameHeight: 48, foot: { x: 12, y: 40, width: 8, height: 4 } });
  return { context, rig, animation: "walk", direction: "down", ...(aspects === undefined ? {} : { aspects: deepFreeze(aspects) }) };
}

test("the foot box is the engine's size centered on the rig's feet without own values", () => {
  assert.deepEqual(footBox(layerOf(recording().context)), { x: 11, y: 40, width: 10, height: 4 });
});

test("the foot box follows the character's own size", () => {
  const layer = layerOf(recording().context, { "core.glazz2d:engine": { foot_width: 6, foot_height: 2 } });
  assert.deepEqual(footBox(layer), { x: 13, y: 41, width: 6, height: 2 });
});

test("the emote anchor is the feet plus the offset, or the top of the frame for the engine's place", () => {
  assert.deepEqual(emoteAnchor(layerOf(recording().context)), { x: 16, y: 0, own: false });
  const layer = layerOf(recording().context, { "core.glazz2d:engine": { emote_x: 4, emote_y: -30 } });
  assert.deepEqual(emoteAnchor(layer), { x: 20, y: 12, own: true });
});

test("drawing changes nothing it is handed and only draws", () => {
  for (const aspects of [undefined, { "core.glazz2d:engine": { foot_width: 6, emote_x: 3, emote_y: -20, later: [1] } }, { "core.glazz2d:engine": "odd" }]) {
    const before = JSON.stringify(aspects);
    const { context, calls } = recording();
    const layer = layerOf(context, aspects);
    drawFoot(layer);
    drawEmote(layer);
    assert.equal(JSON.stringify(aspects), before);
    assert.ok(calls.some((call) => call.name === "strokeRect"));
    assert.ok(calls.some((call) => call.name === "stroke"));
    const allowed = new Set(["=strokeStyle", "=lineWidth", "setLineDash", "strokeRect", "beginPath", "moveTo", "lineTo", "closePath", "stroke", "roundRect", "rect"]);
    for (const call of calls) {
      assert.ok(allowed.has(call.name), call.name);
    }
  }
});
