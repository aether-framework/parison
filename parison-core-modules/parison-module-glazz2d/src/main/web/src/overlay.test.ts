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
 * Tests of what the shader preview hands the map's painter: veils kept to the map, words on everything drawn, and no
 * particles under reduced motion.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { MapPainter } from "@parison-api/core.map";

import { preview } from "./overlay.ts";
import type { PreviewData } from "./overlay.ts";
import { lookOf } from "./shader.ts";

/**
 * Makes a painter that records what is drawn and refuses items without words, as the map's painter does.
 *
 * @returns the painter and what it drew
 */
function recorder(): { readonly painter: MapPainter; readonly drawn: { kind: string; at: unknown }[] } {
  const drawn: { kind: string; at: unknown }[] = [];
  const record = (kind: string) => (at: unknown, ...rest: unknown[]) => {
    const style = rest[rest.length - 1] as { readonly description?: string };
    if (typeof style?.description !== "string" || style.description === "") {
      throw new Error(`A ${kind} needs a description`);
    }
    drawn.push({ kind, at });
  };
  const painter = { cell: record("cell"), rect: record("rect"), polygon: record("polygon"), path: record("path"), circle: record("circle"), icon: record("icon"), sprite: record("sprite"), label: record("label") } as unknown as MapPainter;
  return { painter, drawn };
}

/**
 * Makes the overlay's data for a look.
 *
 * @param still - whether reduced motion is asked for
 * @returns the data
 */
function data(still: boolean): PreviewData {
  const look = lookOf({}, "night", "rain", null);
  return { look, words: look.veils.map((veil) => veil.effect), still, bounds: { x: 0, y: 0, width: 100, height: 50 }, fallingWord: "Rain", note: null };
}

test("veils keep to the map, and image tiles beyond it get none", () => {
  const { painter, drawn } = recorder();
  preview.drawChunk?.(painter, { x: 64, y: 32, width: 64, height: 64, chunkX: 1, chunkY: 1 }, data(false));
  preview.drawChunk?.(painter, { x: 128, y: 0, width: 64, height: 64, chunkX: 2, chunkY: 0 }, data(false));
  assert.deepEqual(
    drawn.map((item) => item.at),
    data(false).look.veils.map(() => ({ x: 64, y: 32, width: 36, height: 18 })),
  );
});

test("falling rain is drawn with words, and not at all under reduced motion", () => {
  const moving = recorder();
  preview.drawLive?.(moving.painter, { x: 0, y: 0, width: 100, height: 50 }, data(false), 500);
  assert.ok(moving.drawn.length > 0);
  const still = recorder();
  preview.drawLive?.(still.painter, { x: 0, y: 0, width: 100, height: 50 }, data(true), 500);
  assert.equal(still.drawn.length, 0);
});

test("a missing world clock is said where the light would be", () => {
  const none = { ...data(false), look: lookOf({}, "off", "clear", null), words: [] };
  assert.equal(preview.hit?.({ x: 0, y: 0 }, none), null);
  assert.deepEqual(preview.hit?.({ x: 0, y: 0 }, { ...none, note: "No clock" }), { label: "No clock" });
});
