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
 * Tests of the shared sheet: slots never overlap, keep what is on them while the canvas grows, and the canvas stops
 * growing.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seeded } from "../../chaos.test-support.ts";
import type { Context2D } from "../surface.ts";
import { pixelSurfaces } from "./pixels.test-support.ts";
import type { PixelCanvas } from "./pixels.test-support.ts";
import { SHEET_HEIGHT, SHEET_WIDTH, SlotSheet } from "./sheet.ts";
import type { SheetSlot } from "./sheet.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;

describe("the shared sheet", () => {
  test("gives slots that lie on the canvas and on no other slot, whatever is taken and given back (seeded)", () => {
    for (let seed = 1; seed <= SEEDS; seed++) {
      const random = seeded(seed);
      const sheet = new SlotSheet(pixelSurfaces(false));
      let held: SheetSlot[] = [];
      let refused = 0;
      for (let step = 0; step < 300; step++) {
        if (random() < 0.62) {
          const [width, height] = [1 + Math.floor(random() * 260), 1 + Math.floor(random() * 200)];
          const slot = sheet.take(width, height);
          if (slot === null) {
            refused++;
            assert.equal(sheet.bytes, SHEET_WIDTH * SHEET_HEIGHT * 4, `seed ${seed}: refused before the canvas is as large as it may be`);
            continue;
          }
          const canvas = sheet.surface.canvas;
          assert.ok(slot.width >= width && slot.height >= height);
          assert.ok(slot.x >= 0 && slot.y >= 0 && slot.x + slot.width <= canvas.width && slot.y + slot.height <= canvas.height, `seed ${seed}, step ${step}`);
          const other = held.find((one) => one.x < slot.x + slot.width && slot.x < one.x + one.width && one.y < slot.y + slot.height && slot.y < one.y + one.height);
          assert.equal(other, undefined, `seed ${seed}, step ${step}`);
          held.push(slot);
        } else if (held.length > 0) {
          sheet.release(held.splice(Math.floor(random() * held.length), 1)[0] as SheetSlot);
        }
        assert.ok(sheet.bytes <= SHEET_WIDTH * SHEET_HEIGHT * 4);
        if (step % 100 === 99 && sheet.settle()) {
          sheet.clear(false);
          held = [];
        }
      }
      held.forEach((slot) => sheet.release(slot));
      sheet.settle();
      assert.notEqual(sheet.take(SHEET_WIDTH, SHEET_HEIGHT), null, `seed ${seed}: an empty sheet has all its room again, also after ${refused} refusals`);
    }
  });

  test("keeps what is on its slots while its canvas grows", () => {
    const sheet = new SlotSheet(pixelSurfaces());
    const color = (index: number): string => `rgb(${index * 10} 0 255)`;
    const slots = Array.from({ length: 24 }, (_, index) => {
      const slot = sheet.take(120, 120) as SheetSlot;
      const context: Context2D = sheet.surface.context;
      context.fillStyle = color(index);
      context.fillRect(slot.x, slot.y, 120, 120);
      return slot;
    });
    assert.ok(sheet.bytes > 512 * 512 * 4);
    const canvas = sheet.surface.canvas as unknown as PixelCanvas;
    for (const [index, slot] of slots.entries()) {
      assert.ok(Math.abs((canvas.at(slot.x + 60, slot.y + 60)[0] ?? 0) * 255 - index * 10) < 0.5, `slot ${index}`);
    }
  });

  test("does not call itself crumbled because of a slot that could never fit", () => {
    const sheet = new SlotSheet(pixelSurfaces(false));
    assert.notEqual(sheet.take(100, 100), null);
    assert.equal(sheet.take(10, SHEET_HEIGHT + 1), null);
    assert.equal(sheet.take(SHEET_WIDTH + 1, 10), null);
    assert.equal(sheet.settle(), false);
  });

  test("takes nothing larger than itself, and gives its canvas back once it was long unused", () => {
    const sheet = new SlotSheet(pixelSurfaces(false));
    assert.equal(sheet.bytes, 0);
    assert.equal(sheet.take(SHEET_WIDTH + 1, 10), null);
    sheet.release(sheet.take(100, 100) as SheetSlot);
    sheet.settle();
    assert.ok(sheet.bytes > 0);
    for (let count = 0; count < 130; count++) {
      sheet.settle();
    }
    assert.equal(sheet.bytes, 0);
    assert.notEqual(sheet.take(100, 100), null);
  });
});
