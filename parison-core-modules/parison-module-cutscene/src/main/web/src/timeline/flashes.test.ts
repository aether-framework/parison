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
 * The flash limit over the whole timeline: neighboring flashes counted together as the server's check counts them,
 * and the times each flash may be shown so that no second ever holds more than three, by the server's measure and by
 * the pulses actually drawn.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { calmed, mostTimes, overLimit, peaksFit, windowHolds } from "./flashes.ts";
import type { FlashBurst } from "./flashes.ts";

/** The seeds of the seeded tests. */
const SEEDS = seedRange(1, 400, 60);

/**
 * Makes a burst.
 *
 * @param step - its step
 * @param from - when it starts
 * @param length - how long it takes
 * @param times - how often it flashes
 * @param stretch - its stretch
 * @returns the burst
 */
function burst(step: string, from: number, length: number, times: number, stretch = 0): FlashBurst {
  return { step, stretch, from, length, times };
}

/**
 * Makes a stream of numbers from a seed.
 *
 * @param seed - the seed
 * @returns a function giving a number from 0 to below 1
 */
function randomOf(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

describe("neighboring flashes", () => {
  test("two flashes right after two others are four in a second, though neither step goes over alone", () => {
    assert.deepEqual([...overLimit([burst("a", 0, 300, 2), burst("b", 300, 300, 2)])].sort(), ["a", "b"]);
  });

  test("three in each of two seconds, a gap, or another stretch keep them apart", () => {
    assert.equal(overLimit([burst("a", 0, 1_000, 3), burst("b", 1_000, 1_000, 3)]).size, 0);
    assert.equal(overLimit([burst("a", 0, 300, 2), burst("b", 2_300, 300, 2)]).size, 0);
    assert.equal(overLimit([burst("a", 0, 300, 2), burst("b", 300, 300, 2, 1)]).size, 0);
  });

  test("a step alone keeps the limit it always had", () => {
    assert.deepEqual([...overLimit([burst("a", 0, 300, 4)])], ["a"]);
    assert.equal(overLimit([burst("a", 0, 1_400, 4)]).size, 0);
    assert.equal(mostTimes([burst("a", 0, 1_400, 9)], "a"), 4);
    assert.equal(mostTimes([burst("a", 0, 300, 9)], "a"), 3);
  });

  test("the most a flash may flash beside its neighbors leaves room for them", () => {
    const bursts = [burst("a", 0, 300, 2), burst("b", 300, 300, 2)];
    assert.equal(mostTimes(bursts, "b"), 1);
    assert.equal(mostTimes([burst("a", 0, 300, 3), burst("b", 300, 300, 2)], "b"), 0);
  });

  test("calmed, the first keeps its times and the later ones get what is left", () => {
    const calm = calmed([burst("a", 0, 300, 3), burst("b", 300, 300, 3), burst("c", 2_000, 300, 3)]);
    assert.deepEqual(Object.fromEntries(calm), { a: 3, b: 0, c: 3 });
  });
});

describe(`seeded timelines ${seedsTitle(SEEDS, 400)}`, () => {
  /**
   * Makes random bursts, some overlapping, some right after each other.
   *
   * @param seed - the seed
   * @returns the bursts
   */
  function randomBursts(seed: number): FlashBurst[] {
    const random = randomOf(seed);
    let at = 0;
    return Array.from({ length: 1 + Math.floor(random() * 9) }, (_, index): FlashBurst => {
      const length = Math.floor(random() * 2_500);
      const made = burst(`s${String(index)}`, at, length, 1 + Math.floor(random() * 20), random() < 0.1 ? 1 : 0);
      at += random() < 0.3 ? 0 : Math.floor(random() * (length + 400));
      return made;
    });
  }

  test("calmed, no second holds more than three flashes, by the check's measure and by the pulses drawn", () => {
    for (const seed of SEEDS) {
      const bursts = randomBursts(seed);
      const calm = calmed(bursts);
      const shown = bursts.map((each) => ({ ...each, times: calm.get(each.step) ?? -1 }));
      for (const each of shown) {
        const stored = bursts.find((one) => one.step === each.step)?.times ?? 0;
        assert.ok(each.times >= 0 && each.times <= stored, `seed ${String(seed)} ${each.step} ${String(each.times)} of ${String(stored)}`);
      }
      assert.ok(windowHolds(shown), `seed ${String(seed)} a window holds too much`);
      assert.ok(peaksFit(shown), `seed ${String(seed)} four pulses in a second`);
      assert.equal(overLimit(shown).size, 0, `seed ${String(seed)} still over`);
    }
  });

  test("whatever is not over the limit is shown as stored", () => {
    for (const seed of SEEDS) {
      const bursts = randomBursts(seed);
      if (overLimit(bursts).size > 0 || !peaksFit(bursts)) continue;
      const calm = calmed(bursts);
      for (const each of bursts) assert.equal(calm.get(each.step), each.times, `seed ${String(seed)} ${each.step}`);
    }
  });
});
