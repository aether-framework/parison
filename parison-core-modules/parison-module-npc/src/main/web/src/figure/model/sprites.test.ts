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

import assert from "node:assert/strict";
import { test } from "node:test";

import type { PaintImage } from "@parison-api/core.map";

import type { AssetRefJson, LookJson, RigJson } from "../../appearance/compose/compose.ts";

import { planLooks, resolveLooks, sheetsOf, SpriteCache } from "./sprites.ts";
import type { FigureWant, SheetState, SpriteIo } from "./sprites.ts";

/** A sheet as the test decodes it: its words and width. */
interface FakeBitmap {
  /** The words, row by row. */
  readonly words: Uint32Array;
  /** The width in pixels. */
  readonly width: number;
}

/** What the fake renderer made: the composed words and size. */
interface Rendered {
  /** The words. */
  readonly words: Uint32Array;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** A rig of 2x1 frames, two columns, one idle frame and one walking frame. */
const RIG = {
  frameWidth: 2,
  frameHeight: 1,
  columns: 2,
  foot: { x: 0, y: 0, width: 2, height: 1 },
  directions: [{ key: "south", name: "South" }],
  animations: [
    { key: "idle", name: "Idle", first: 0, frames: 1, durations: [100], directions: ["south"], loop: true },
    { key: "walk", name: "Walk", first: 1, frames: 1, durations: [100], directions: ["south"], loop: true },
  ],
  bodyTypes: [],
  slots: [
    { key: "body", name: "Body", required: true },
    { key: "hat", name: "Hat", required: false },
  ],
  parts: [
    { id: "plain", slot: "body", name: "Plain", sheet: { asset: "body.png" }, bodyTypes: [], palettes: [] },
    { id: "cap", slot: "hat", name: "Cap", sheet: { asset: "cap.png" }, bodyTypes: [], palettes: [] },
  ],
  rules: [],
  palettes: [],
} as unknown as RigJson;

const RED = 0xffff0000;
const BLUE = 0xff0000ff;

/** A whole sheet of the rig (4x1) in red. */
const BODY: FakeBitmap = { words: Uint32Array.of(RED, RED, RED, RED), width: 4 };
/** A cap that covers only the first pixel of each frame. */
const CAP: FakeBitmap = { words: Uint32Array.of(BLUE, 0, BLUE, 0), width: 4 };

/**
 * Makes a look drawn from one sheet.
 *
 * @param asset - the sheet's asset
 * @returns the look
 */
function sheetLook(asset: string): LookJson {
  return { sheet: { rig: { rig: { document: "rig-1" } }, sheet: { asset }, recolors: {} } } as unknown as LookJson;
}

/** A look of parts: the plain body and the cap. */
const DRESSED = {
  layered: {
    rig: { rig: { document: "rig-1" } },
    parts: {
      body: { part: { rig: { document: "rig-1" }, part: "plain" } },
      hat: { part: { rig: { document: "rig-1" }, part: "cap" } },
    },
    locked: false,
    recolors: {},
  },
} as unknown as LookJson;

/**
 * Asks for a character's figure.
 *
 * @param character - the character
 * @param look - its look, if any
 * @param rig - its rig, or `null` when it is not found
 * @returns the want
 */
function want(character: string, look: LookJson | undefined, rig: RigJson | null = RIG): FigureWant {
  return { character, look, rig: rig === null ? undefined : { key: "rig-1@3", content: rig } };
}

/**
 * Makes the test's io, counting what it renders.
 *
 * @param canvas - whether the browser could read and draw pixels
 * @returns the io and the renders so far
 */
function io(canvas = true): { readonly io: SpriteIo<FakeBitmap>; readonly rendered: Rendered[] } {
  const rendered: Rendered[] = [];
  return {
    rendered,
    io: {
      pixels: (bitmap) => (canvas ? bitmap : undefined),
      render: (words, width, height) => {
        if (!canvas) return null;
        const made = { words, width, height };
        rendered.push(made);
        return made as unknown as PaintImage;
      },
    },
  };
}

/**
 * Answers the decoded sheets.
 *
 * @param sheets - the bitmaps by asset, or a state for an asset that has none
 * @returns the reader
 */
function states(sheets: Readonly<Record<string, FakeBitmap | SheetState<FakeBitmap>>>): (ref: AssetRefJson) => SheetState<FakeBitmap> {
  return (ref) => {
    const found = sheets[ref.asset];
    if (found === undefined) return { status: "not-available" };
    return "status" in found ? found : { status: "available", bitmap: found, revision: 1 };
  };
}

test("a look of parts is drawn as the look studio composes it: each layer over the one below", () => {
  const plans = planLooks([want("mira", DRESSED)]);
  assert.deepEqual(sheetsOf(plans).map((ref) => ref.asset), ["body.png", "cap.png"]);
  const { io: through, rendered } = io();
  const result = resolveLooks(plans, states({ "body.png": BODY, "cap.png": CAP }), new SpriteCache(), through);
  assert.equal(result.misses.size, 0);
  assert.ok(result.looks.has("mira"));
  assert.equal(rendered.length, 1);
  const sheet = rendered[0];
  assert.ok(sheet !== undefined);
  assert.deepEqual([sheet.width, sheet.height], [4, 1], "the whole sheet of the rig is composed, every animation on it");
  assert.deepEqual([...sheet.words], [BLUE, RED, BLUE, RED]);
  assert.equal(result.looks.get("mira")?.rig, RIG);
});

test("a look drawn from a sheet is drawn from that sheet", () => {
  const { io: through, rendered } = io();
  const result = resolveLooks(planLooks([want("tom", sheetLook("tom.png"))]), states({ "tom.png": CAP }), new SpriteCache(), through);
  assert.ok(result.looks.has("tom"));
  assert.deepEqual([...(rendered[0]?.words ?? [])], [BLUE, 0, BLUE, 0]);
});

test("many characters of one look share one composed sheet, and the next frame composes nothing again", () => {
  const cache = new SpriteCache();
  const { io: through, rendered } = io();
  const plans = planLooks([want("a", DRESSED), want("b", DRESSED), want("c", sheetLook("tom.png"))]);
  const read = states({ "body.png": BODY, "cap.png": CAP, "tom.png": CAP });
  const first = resolveLooks(plans, read, cache, through);
  assert.equal(rendered.length, 2, "two looks, two compositions");
  assert.equal(first.looks.get("a")?.image, first.looks.get("b")?.image);
  const again = resolveLooks(planLooks([want("a", DRESSED), want("b", DRESSED), want("c", sheetLook("tom.png"))]), read, cache, through);
  assert.equal(rendered.length, 2, "a second pass reuses the cache");
  assert.equal(again.looks.get("c")?.image, first.looks.get("c")?.image);
});

test("a new revision of a sheet is composed anew", () => {
  const cache = new SpriteCache();
  const { io: through, rendered } = io();
  const plans = planLooks([want("tom", sheetLook("tom.png"))]);
  resolveLooks(plans, states({ "tom.png": CAP }), cache, through);
  resolveLooks(plans, states({ "tom.png": { status: "available", bitmap: BODY, revision: 2 } }), cache, through);
  assert.equal(rendered.length, 2);
  assert.deepEqual([...(rendered[1]?.words ?? [])], [RED, RED, RED, RED]);
});

test("the cache keeps within its budget and drops the sheet used longest ago", () => {
  const cache = new SpriteCache(8);
  const { io: through, rendered } = io();
  const read = states({ "a.png": BODY, "b.png": CAP, "c.png": BODY });
  const pass = (asset: string): void => {
    resolveLooks(planLooks([want(asset, sheetLook(asset))]), read, cache, through);
  };
  pass("a.png");
  pass("b.png");
  pass("a.png");
  assert.equal(rendered.length, 2);
  pass("c.png");
  assert.equal(cache.pixels, 8, "two sheets of four pixels fit a budget of eight");
  pass("a.png");
  assert.equal(rendered.length, 3, "the sheet used last stayed");
  pass("b.png");
  assert.equal(rendered.length, 4, "the sheet used longest ago went");
});

test("a character without a drawable look falls back with the reason", () => {
  const empty = { layered: { rig: { rig: { document: "rig-1" } }, parts: {}, locked: false, recolors: {} } } as unknown as LookJson;
  const still = { ...RIG, animations: [] } as unknown as RigJson;
  const plans = planLooks([
    want("none", undefined),
    want("lost", DRESSED, null),
    { character: "early", look: DRESSED, rig: "loading" },
    want("bare", empty),
    want("still", sheetLook("tom.png"), still),
    want("coming", sheetLook("slow.png")),
    want("broken", sheetLook("broken.png")),
    want("gone", sheetLook("gone.png")),
  ]);
  const read = states({
    "tom.png": CAP,
    "slow.png": { status: "loading" },
    "broken.png": { status: "failed" },
  });
  const { io: through, rendered } = io();
  const result = resolveLooks(plans, read, new SpriteCache(), through);
  assert.equal(result.looks.size, 0);
  assert.equal(rendered.length, 0);
  assert.deepEqual(Object.fromEntries(result.misses), {
    none: "noLook",
    lost: "noRig",
    early: "loading",
    bare: "noPictures",
    still: "noMotion",
    coming: "loading",
    broken: "failed",
    gone: "failed",
  });
});

test("a browser that cannot read pixels draws dots and says why", () => {
  const { io: through } = io(false);
  const result = resolveLooks(planLooks([want("tom", sheetLook("tom.png"))]), states({ "tom.png": CAP }), new SpriteCache(), through);
  assert.equal(result.misses.get("tom"), "noCanvas");
});

test("a sheet that is still loading among loaded ones holds the figure back until all are there", () => {
  const { io: through, rendered } = io();
  const result = resolveLooks(planLooks([want("mira", DRESSED)]), states({ "body.png": BODY, "cap.png": { status: "loading" } }), new SpriteCache(), through);
  assert.equal(result.misses.get("mira"), "loading");
  assert.equal(rendered.length, 0, "no half-dressed figure is cached");
});
