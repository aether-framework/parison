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
 * Tests of how the strip lays out a real answer of the server: breaks have a fixed width, a known length is drawn to
 * scale, an unknown one never as a number, and every step of the scene is drawn or counted.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import type { SceneStepJson } from "../api.ts";
import type { SceneContent } from "../scene/document.ts";
import type { SceneLength, Timeline } from "../timeline/timeline.ts";
import { BREAK, layoutOf, lengthWords, OPEN, placeStrip, rulerMarks } from "./layout.ts";

/** The real answer, written by the server's classes. */
const TIMELINE = JSON.parse(readFileSync(new URL("../../../../test/resources/replay/timeline.json", import.meta.url), "utf8")) as Timeline;

/**
 * Makes a step.
 *
 * @param id - its id
 * @param type - the kind's name after `core.cutscene:`
 * @param data - its data
 * @param more - other fields
 * @returns the step
 */
function step(id: string, type: string, data: object = {}, more: object = {}): SceneStepJson {
  return { id, step: { $payload: `core.cutscene:${type}`, version: 1, data }, ...more } as SceneStepJson;
}

/** The scene the answer stands for, and one step written since, which the server has not seen yet. */
const SCENE = {
  key: "test",
  cast: [],
  steps: [
    step("free", "walk", { who: "mira" }),
    step("look", "camera"),
    step("pay", "change"),
    step("ring", "sound-start"),
    step("music", "sound-start"),
    step("then", "memory"),
    step("stroll", "walk", { who: "jon" }, { in: { step: "then", outcome: "inside" } }),
    step("ask", "choice"),
    step("stays", "wait", {}, { in: { step: "ask", outcome: "stay" } }),
    step("goes", "line", {}, { in: { step: "ask", outcome: "go" } }),
    step("line", "line", { speaker: "mira" }),
    step("fresh", "camera"),
    step("hidden", "walk", { who: "bo" }),
    step("never", "wait"),
    { id: "dance", step: { $payload: "acme.sky:dance", version: 1, data: {} } },
    step("if", "if"),
    step("walk", "walk", { who: "jon" }),
    step("end", "end"),
    step("behind", "camera"),
  ],
} as unknown as SceneContent;

/**
 * Tells whether words carry a number.
 *
 * @param words - the key and the values of a text
 * @returns whether a digit is in them
 */
function hasNumber(words: ReturnType<typeof lengthWords>): boolean {
  return /\d/u.test(JSON.stringify(words));
}

test("a wait for the player is a break of one width, whatever the zoom", () => {
  const layout = layoutOf(TIMELINE, SCENE);
  assert.deepEqual(layout.legs.map((leg) => leg.waits), ["ask", "line", null]);
  for (const zoom of [10, 60, 400]) {
    const placed = placeStrip(layout, zoom);
    assert.equal(placed.blocks.get("ask")?.width, BREAK, `ask at ${String(zoom)}`);
    assert.equal(placed.blocks.get("line")?.width, BREAK, `line at ${String(zoom)}`);
  }
});

test("a known length is drawn to scale, and the ruler starts at 0 behind a break", () => {
  const layout = layoutOf(TIMELINE, SCENE);
  const placed = placeStrip(layout, 100);
  assert.equal(placed.blocks.get("stroll")?.width, 200);
  const stays = placed.blocks.get("stays");
  const leg = placed.legs[1];
  assert.ok(stays !== undefined && leg !== undefined);
  assert.equal(stays.x, leg.zero, "the first step behind a break starts at its 0");
  assert.ok(leg.x >= (placed.blocks.get("ask")?.x ?? 0) + BREAK, "a leg begins behind its break");
});

test("an unknown length is never drawn as a number, for any reason, a newer one included", () => {
  const layout = layoutOf(TIMELINE, SCENE);
  const hidden = layout.blocks.find((block) => block.step === "hidden");
  assert.ok(hidden !== undefined && hidden.length !== null && !hidden.length.known);
  assert.equal(hasNumber(lengthWords(hidden.length)), false);
  for (const zoom of [10, 400]) assert.equal(placeStrip(layout, zoom).blocks.get("hidden")?.width, OPEN);
  for (const why of ["player", "module-off", "not-set", "no-way", "no-map", "cannot-tell", "map-shape", "map-size", "too-long", "from-the-future"]) {
    const length: SceneLength = { known: false, why, step: "x9" };
    assert.equal(hasNumber(lengthWords(length)), false, why);
  }
  assert.equal(hasNumber(lengthWords(null)), false, "not worked out yet");
  assert.equal(lengthWords({ known: true, millis: 2400 }).values?.seconds, 2.4);
});

test("a step the server has not seen stands without a number behind the step before it", () => {
  const layout = layoutOf(TIMELINE, SCENE);
  const fresh = layout.blocks.find((block) => block.step === "fresh");
  assert.deepEqual({ leg: fresh?.leg, from: fresh?.from, length: fresh?.length }, { leg: 1, from: null, length: null });
  const offline = layoutOf(null, SCENE);
  assert.equal(offline.legs.length, 1);
  assert.ok(offline.blocks.every((block) => block.from === null && block.length === null));
});

test("every step is drawn or counted as on another way, and nothing overlaps in a row", () => {
  const layout = layoutOf(TIMELINE, SCENE);
  const drawn = new Set(layout.blocks.map((block) => block.step));
  assert.deepEqual(layout.elsewhere, ["goes"]);
  for (const each of SCENE.steps) assert.ok(drawn.has(each.id) !== layout.elsewhere.includes(each.id), each.id);
  assert.equal(layout.blocks.find((block) => block.step === "never")?.reached, false, "not played, drawn faint");
  const placed = placeStrip(layout, 60);
  const rects = layout.blocks.filter((block) => block.leg >= 0 && layout.legs[block.leg]?.waits !== block.step).map((block) => ({ block, at: placed.blocks.get(block.step) }));
  for (const [index, left] of rects.entries()) {
    for (const right of rects.slice(index + 1)) {
      if (left.block.lane !== right.block.lane || left.at?.level !== right.at?.level || left.at === undefined || right.at === undefined) continue;
      assert.ok(left.at.x + left.at.width <= right.at.x || right.at.x + right.at.width <= left.at.x, `${left.block.step} and ${right.block.step}`);
    }
  }
  assert.deepEqual(layout.lanes.slice(0, 3), ["person:mira", "person:jon", "person:bo"], "people first, in the order they appear");
});

test("the ruler counts on across breaks: a leg's marks tell the time since the scene began", () => {
  const layout = layoutOf(TIMELINE, SCENE);
  const [first, second] = layout.legs;
  assert.ok(first !== undefined && second !== undefined);
  assert.equal(first.start, 0);
  assert.equal(second.start, first.millis, "the second leg starts where the first ended");
  assert.deepEqual(rulerMarks({ start: 0, millis: 2_500 }, 1_000), [
    { at: 0, time: 0 },
    { at: 1_000, time: 1_000 },
    { at: 2_000, time: 2_000 },
  ]);
  assert.deepEqual(rulerMarks({ start: 2_700, millis: 2_000 }, 1_000), [
    { at: 0, time: 2_700 },
    { at: 1_300, time: 4_000 },
  ], "a leg begins with its own start, and a round mark too close to it is left out so the two never overlap");
  assert.deepEqual(rulerMarks({ start: 2_000, millis: 0 }, 1_000), [{ at: 0, time: 2_000 }]);
});
