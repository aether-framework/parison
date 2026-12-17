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
 * Tests applying a calendar preset to the world settings against a model: the calendar becomes the preset's, its clock
 * rate included, every binding the project had stays as it was, and a preset binding arrives only where its dimension
 * was free.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CalendarJson, VariantBindingJson, WorldSettingsJson } from "../api.ts";
import { applyPreset, readCalendar } from "./world.ts";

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

/** The plain calendar. */
const PLAIN: CalendarJson = {
  day: { start: 0, end: 1440 },
  weekdays: [{ key: "monday", name: "Monday" }],
  periodKind: "SEASONS",
  periods: [],
};

/** An engine calendar with its own clock. */
const ENGINE: CalendarJson = {
  day: { start: 300, end: 1740 },
  weekdays: [{ key: "mon", name: "Monday" }],
  periodKind: "SEASONS",
  periods: [{ key: "spring", name: "Spring", days: 28 }],
  secondsPerMinute: 1,
};

/** The dimensions the random cases draw from. */
const DIMENSIONS = ["season", "weather", "fest", "day", "mood"] as const;

/**
 * Makes random bindings with distinct dimensions.
 *
 * @param next - the random source
 * @param marker - tells the bindings of one side from the other's
 * @returns the bindings
 */
function bindings(next: () => number, marker: string): VariantBindingJson[] {
  return DIMENSIONS.filter(() => next() < 0.5).map((dimension) =>
    next() < 0.5 ? { dimension, source: "PERIOD" } : { dimension, source: "INPUT", name: `core.${marker}/${dimension}` });
}

test("a calendar with a clock rate is still read as a calendar", () => {
  assert.deepEqual(readCalendar(ENGINE), ENGINE);
});

test("applying a preset without bindings replaces only the calendar", () => {
  const settings: WorldSettingsJson = { calendar: PLAIN, flags: [], variables: [], bindings: [{ dimension: "fest", source: "PERIOD" }] };
  const applied = applyPreset(settings, { calendar: ENGINE });
  assert.deepEqual(applied, { ...settings, calendar: ENGINE });
});

const SEEDS = seedRange(1, 400, 40);

test(`applying a preset keeps every own binding and adds the preset's only on free dimensions, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const next = random(seed);
    const own = bindings(next, "own");
    const offered = bindings(next, "preset");
    const settings: WorldSettingsJson = { calendar: PLAIN, flags: [], variables: [], bindings: own };
    const applied = applyPreset(settings, { calendar: ENGINE, bindings: offered });
    assert.deepEqual(applied.calendar, ENGINE, `seed ${seed}`);
    assert.deepEqual(applied.bindings.slice(0, own.length), own, `seed ${seed}: own bindings stay first and unchanged`);
    const taken = new Set(own.map((binding) => binding.dimension));
    assert.deepEqual(applied.bindings.slice(own.length), offered.filter((binding) => !taken.has(binding.dimension)), `seed ${seed}`);
    assert.equal(new Set(applied.bindings.map((binding) => binding.dimension)).size, applied.bindings.length, `seed ${seed}: one binding per dimension`);
    assert.deepEqual(applyPreset(applied, { calendar: ENGINE, bindings: offered }), applied, `seed ${seed}: applying twice changes nothing more`);
  }
});
