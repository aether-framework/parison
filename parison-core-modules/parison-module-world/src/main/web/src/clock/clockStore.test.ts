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
 * Tests the shared clock against a model that counts absolute minutes: whatever a person and the running clock do, no
 * minute is lost or doubled, the time always fits its day window, bad values change nothing, and listeners hear every
 * change and nothing else.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { DayWindowJson, VariableValueJson } from "../api.ts";
import { absoluteMinute, GAME_DAY_MINUTES, timeAt } from "../model/time.ts";
import { createClockStore, MAX_SPEED, type ClockScheduler } from "./clockStore.ts";

/** A scheduler the test moves by hand. */
class HandScheduler implements ClockScheduler {
  /** The time in milliseconds. */
  public at = 0;
  /** The running callback, if any. */
  public running: (() => void) | null = null;

  /**
   * Returns the time.
   *
   * @returns the milliseconds
   */
  public now(): number {
    return this.at;
  }

  /**
   * Runs a callback until cancelled.
   *
   * @param step - the callback
   * @returns cancels it
   */
  public every(step: () => void): () => void {
    assert.equal(this.running, null, "the clock never runs two timers");
    this.running = step;
    return () => {
      this.running = null;
    };
  }

  /**
   * Lets time pass and runs the callback once.
   *
   * @param ms - the milliseconds
   */
  public pass(ms: number): void {
    this.at += ms;
    this.running?.();
  }
}

/**
 * A small seeded random generator (mulberry32).
 *
 * @param seed - the seed
 * @returns a function returning numbers in [0, 1)
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const WINDOWS: readonly DayWindowJson[] = [
  { start: 0, end: 1440 },
  { start: 300, end: 1740 },
  { start: 360, end: 1320 },
  { start: 1439, end: 2879 },
];

const SEEDS = seedRange(1, 400, 30);

test(`the clock never loses or doubles a minute and always fits its day, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const next = random(seed);
    const pick = <T>(items: readonly T[]): T => items[Math.floor(next() * items.length)] as T;
    const scheduler = new HandScheduler();
    const store = createClockStore(scheduler);
    let window: DayWindowJson = { start: 0, end: 1440 };
    // The model: an absolute minute with its unspent fraction, and what is assumed.
    let absolute = 0;
    let fraction = 0;
    let playing = false;
    let speed = store.moment().speed;
    const flags = new Map<string, boolean>();
    const variables = new Map<string, VariableValueJson>();
    const inputs = new Map<string, string>();
    let heard = 0;
    store.subscribe(() => heard++);
    for (let step = 0; step < 80; step++) {
      const before = store.moment();
      const heardBefore = heard;
      const action = Math.floor(next() * 11);
      const context = `seed ${seed}, step ${step}, action ${action}`;
      switch (action) {
        case 0: {
          const minutes = Math.floor(next() * 6000) - 3000;
          store.advance(minutes);
          absolute += minutes;
          break;
        }
        case 1: {
          const day = Math.floor(next() * 400) - 200;
          const minute = Math.floor(next() * GAME_DAY_MINUTES);
          store.setTime({ day, minute });
          absolute = day * 1440 + minute;
          fraction = 0;
          break;
        }
        case 2: {
          // Values that are not a game time change nothing.
          store.setTime(pick([{ day: 1.5, minute: 3 }, { day: 1, minute: -1 }, { day: 1, minute: 2880 }, { day: Number.NaN, minute: 1 }, null as never]));
          store.advance(pick([0.5, Number.NaN, Number.POSITIVE_INFINITY]));
          break;
        }
        case 3:
          playing = next() < 0.6;
          store.setPlaying(playing);
          if (!playing) {
            fraction = 0;
          }
          break;
        case 4: {
          const ms = Math.floor(next() * 3000);
          if (playing) {
            const passed = fraction + (speed * ms) / 1000;
            absolute += Math.floor(passed);
            fraction = passed - Math.floor(passed);
          }
          scheduler.pass(ms);
          break;
        }
        case 5: {
          const wanted = pick([0, 1, 7, 60, 2000, 0.5, Number.NaN]);
          store.setSpeed(wanted);
          if (Number.isFinite(wanted)) {
            speed = Math.min(MAX_SPEED, Math.max(1, Math.round(wanted)));
          }
          break;
        }
        case 6: {
          window = pick(WINDOWS);
          store.setWindow(window);
          break;
        }
        case 7: {
          const id = pick(["a", "b", "c"]);
          const value = pick([true, false, null]);
          store.setFlag(id, value);
          if (value === null) {
            flags.delete(id);
          } else {
            flags.set(id, value);
          }
          break;
        }
        case 8: {
          const id = pick(["x", "y"]);
          const value = pick<VariableValueJson | null>([{ integer: 3 }, { text: "calm" }, null]);
          store.setVariable(id, value);
          if (value === null) {
            variables.delete(id);
          } else {
            variables.set(id, value);
          }
          break;
        }
        case 9: {
          const id = pick(["acme.weather/weather", "acme.weather/wind"]);
          const value = pick(["rain", "clear", null]);
          store.setInput(id, value);
          if (value === null) {
            inputs.delete(id);
          } else {
            inputs.set(id, value);
          }
          break;
        }
        default:
          // Nothing happens: the moment stays the same object and nobody is told.
          break;
      }
      // The clock never runs before the start of the first game day.
      if (absolute < window.start) {
        absolute = window.start;
        fraction = 0;
      }
      const moment = store.moment();
      assert.ok(moment.time.day >= 0, `${context}: no day before the first`);
      assert.deepEqual(moment.time, timeAt(window, absolute), context);
      assert.equal(absoluteMinute(moment.time), absolute, context);
      assert.ok(moment.time.minute >= window.start && moment.time.minute < window.start + 1440, `${context}: the minute lies in its day`);
      assert.equal(moment.playing, playing, context);
      assert.equal(moment.speed, speed, context);
      assert.deepEqual(moment.flags, Object.fromEntries(flags), context);
      assert.deepEqual(moment.variables, Object.fromEntries(variables), context);
      assert.deepEqual(moment.inputs, Object.fromEntries(inputs), context);
      assert.equal(scheduler.running !== null, playing, `${context}: a timer runs exactly while playing`);
      if (moment === before) {
        assert.equal(heard, heardBefore, `${context}: no change, no news`);
      } else {
        assert.notDeepEqual(moment, before, `${context}: a new moment is a change`);
        assert.equal(heard, heardBefore + 1, `${context}: one change, one news`);
      }
    }
    store.dispose();
    assert.equal(scheduler.running, null, `seed ${seed}: a disposed clock stops its timer`);
  }
});

test("a listener that throws does not keep the others from hearing", (context) => {
  const told = context.mock.method(console, "error", () => undefined);
  const store = createClockStore(new HandScheduler());
  let heard = 0;
  store.subscribe(() => {
    throw new Error("broken");
  });
  const stop = store.subscribe(() => heard++);
  store.advance(5);
  stop();
  store.advance(5);
  assert.equal(heard, 1);
  assert.equal(told.mock.callCount(), 2, "each failure is told");
});

test("a world whose day starts later moves an untouched clock to its first morning", () => {
  const store = createClockStore(new HandScheduler());
  store.setWindow({ start: 360, end: 1560 });
  assert.deepEqual(store.moment().time, { day: 0, minute: 360 });
  store.setTime({ day: -3, minute: 500 });
  assert.deepEqual(store.moment().time, { day: 0, minute: 360 }, "before the first day is the first morning");
  store.advance(-10);
  assert.deepEqual(store.moment().time, { day: 0, minute: 360 });
});

test("a day window that is not one is ignored", () => {
  const store = createClockStore(new HandScheduler());
  store.setTime({ day: 2, minute: 100 });
  store.setWindow({ start: 600, end: 500 });
  assert.deepEqual(store.moment().time, { day: 2, minute: 100 });
  store.setWindow({ start: 300, end: 1740 });
  assert.deepEqual(store.moment().time, { day: 1, minute: 1540 }, "01:40 belongs to the night of the day before");
});
