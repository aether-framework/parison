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
 * Tests that the project clock follows the world's day window and survives reads that fail.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { WorldSettingsJson } from "../api.ts";
import { EMPTY_SETTINGS } from "../model/time.ts";
import type { ClockScheduler } from "./clockStore.ts";
import { createWorldClock } from "./service.ts";

/** A scheduler whose timer never fires. */
const STILL: ClockScheduler = { now: () => 0, every: () => () => undefined };

/**
 * Waits until pending promise callbacks have run.
 *
 * @returns a promise
 */
async function settle(): Promise<void> {
  for (let round = 0; round < 5; round++) {
    await Promise.resolve();
  }
}

test("the clock shows its moment in the world's day window and follows a change of it", async () => {
  let settings: WorldSettingsJson = { ...EMPTY_SETTINGS, calendar: { ...EMPTY_SETTINGS.calendar, day: { start: 300, end: 1740 } } };
  let changed: (() => void) | null = null;
  const clock = createWorldClock({
    documents: async () => [{ id: "w", name: "World", content: settings }] as never,
    subscribe: (listener) => {
      changed = listener;
      return () => undefined;
    },
  }, STILL);
  await settle();
  clock.setTime({ day: 3, minute: 1500 });
  assert.deepEqual(clock.moment().time, { day: 3, minute: 1500 });
  settings = EMPTY_SETTINGS;
  assert.ok(changed !== null);
  (changed as () => void)();
  await settle();
  assert.deepEqual(clock.moment().time, { day: 4, minute: 60 }, "the same instant, in the plain day");
});

test("a world that cannot be read keeps the clock running in the plain day", async () => {
  const clock = createWorldClock({ documents: async () => Promise.reject(new Error("offline")), subscribe: () => () => undefined }, STILL);
  await settle();
  clock.setTime({ day: 0, minute: 600 });
  assert.deepEqual(clock.moment().time, { day: 0, minute: 600 });
});
