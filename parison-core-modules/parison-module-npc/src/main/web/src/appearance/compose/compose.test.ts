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
 * Runs the shared draw-list cases, which the server's bake runs as well, so the preview and an export draw a character
 * the same way; and checks with seeded random variants that the pick of the day is stable.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { seedRange } from "@parison/module-sdk/testing";

import { drawList, effectiveLook, frameRect, overPixels, pickVariant, recolorPixels, roll, sheetSize } from "./compose.ts";
import type { FrameRect, Layer, LookJson, RigJson, VariantPick } from "./compose.ts";

/** A variant of a pick case. */
interface CaseVariant extends VariantPick {
  readonly holds: boolean;
}

/** The shared cases. */
interface Cases {
  readonly rig: { readonly document: string; readonly content: RigJson };
  readonly sheetSize: { readonly width: number; readonly height: number };
  readonly drawList: readonly { readonly name: string; readonly look: LookJson; readonly expect: readonly Layer[] }[];
  readonly effective: readonly {
    readonly name: string;
    readonly base: LookJson;
    readonly variant: LookJson;
    readonly expect: LookJson;
  }[];
  readonly frames: readonly {
    readonly animation: string;
    readonly direction: string;
    readonly index: number;
    readonly expect: FrameRect | null;
  }[];
  readonly variants: readonly {
    readonly name: string;
    readonly characterId: string;
    readonly day: number;
    readonly variants: readonly CaseVariant[];
    readonly expect: string | null;
  }[];
  readonly rolls: readonly { readonly characterId: string; readonly day: number; readonly expect: number }[];
  readonly pixels: readonly {
    readonly name: string;
    readonly below: readonly string[];
    readonly layers: readonly { readonly pixels: readonly string[]; readonly recolor: Readonly<Record<string, string>> }[];
    readonly expect: readonly string[];
  }[];
}

const CASES = JSON.parse(
  readFileSync(new URL("../../../../../test/resources/appearance/drawlist-cases.json", import.meta.url), "utf8"),
) as Cases;
const RIG = CASES.rig.content;

/**
 * Reads `#aarrggbb` pixels.
 *
 * @param hex - the pixels
 * @returns the pixels as unsigned ARGB
 */
function pixels(hex: readonly string[]): Uint32Array {
  return Uint32Array.from(hex, (value) => Number.parseInt(value.slice(1), 16) >>> 0);
}

test("the sheet of the rig is as large as the cases say", () => {
  assert.deepStrictEqual(sheetSize(RIG), CASES.sheetSize);
});

for (const drawCase of CASES.drawList) {
  test(`draw list: ${drawCase.name}`, () => {
    assert.deepStrictEqual(drawList(RIG, drawCase.look), drawCase.expect);
  });
}

for (const effectiveCase of CASES.effective) {
  test(`effective look: ${effectiveCase.name}`, () => {
    assert.deepStrictEqual(effectiveLook(effectiveCase.base, effectiveCase.variant), effectiveCase.expect);
    assert.deepStrictEqual(effectiveLook(effectiveCase.base, undefined), effectiveCase.base);
  });
}

test("frames are found where the cases say", () => {
  for (const frame of CASES.frames) {
    assert.deepStrictEqual(frameRect(RIG, frame.animation, frame.direction, frame.index), frame.expect ?? undefined);
  }
});

test("rolls are the numbers the cases say", () => {
  for (const rolled of CASES.rolls) assert.equal(roll(rolled.characterId, rolled.day), rolled.expect);
});

for (const variantCase of CASES.variants) {
  test(`variant pick: ${variantCase.name}`, () => {
    const holds = (variant: CaseVariant): boolean => variant.holds;
    const picked = pickVariant(variantCase.variants, holds, variantCase.characterId, variantCase.day);
    assert.equal(picked?.id ?? null, variantCase.expect);
    const reversed = pickVariant([...variantCase.variants].reverse(), holds, variantCase.characterId, variantCase.day);
    assert.equal(reversed?.id ?? null, variantCase.expect);
  });
}

for (const pixelCase of CASES.pixels) {
  test(`pixels: ${pixelCase.name}`, () => {
    const canvas = pixels(pixelCase.below);
    for (const layer of pixelCase.layers) {
      const above = pixels(layer.pixels);
      recolorPixels(above, layer.recolor);
      overPixels(canvas, above);
    }
    assert.deepStrictEqual(canvas, pixels(pixelCase.expect));
  });
}

/**
 * A small deterministic generator for the seeded rounds.
 *
 * @param seed - the seed
 * @returns the next number in `0..1` on each call
 */
function random(seed: number): () => number {
  let state = seed >>> 0 || 1;
  return () => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) / 0x100000000;
  };
}

for (const seed of seedRange(1, 300, 20)) {
  test(`seed ${String(seed)}: the pick of a day is stable and follows the rules`, () => {
    const next = random(seed);
    for (let round = 0; round < 100; round++) {
      const variants: CaseVariant[] = [];
      const count = Math.floor(next() * 6);
      for (let index = 0; index < count; index++) {
        variants.push({
          id: `01900000-0000-7000-8000-${(round * 16 + index).toString(16).padStart(12, "0")}`,
          precedence: Math.floor(next() * 3),
          weight: 1 + Math.floor(next() * 5),
          holds: next() < 0.6,
        });
      }
      const holds = (variant: CaseVariant): boolean => variant.holds;
      const character = `01900000-0000-7000-8000-${seed.toString(16).padStart(12, "0")}`;
      const day = Math.floor(next() * 1000) - 10;
      const picked = pickVariant(variants, holds, character, day);
      const holding = variants.filter(holds);
      assert.equal(picked === undefined, holding.length === 0);
      if (picked === undefined) continue;
      const top = Math.max(...holding.map((variant) => variant.precedence));
      assert.ok(picked.holds);
      assert.equal(picked.precedence, top);
      assert.equal(pickVariant(variants, holds, character, day), picked);
      const shuffled = [...variants].sort(() => next() - 0.5);
      assert.equal(pickVariant(shuffled, holds, character, day)?.id, picked.id);
      const losersChanged = variants.map((variant) =>
        variant.holds && variant.precedence === top ? variant : { ...variant, weight: variant.weight + 7 },
      );
      assert.equal(pickVariant(losersChanged, holds, character, day)?.id, picked.id);
    }
  });
}
