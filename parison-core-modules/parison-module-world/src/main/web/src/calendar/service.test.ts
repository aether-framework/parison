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
 * Tests that the calendar service shows the world's calendar, follows its changes and never shows an outdated one.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { WorldSettingsJson } from "../api.ts";
import { EMPTY_SETTINGS } from "../model/time.ts";
import { createWorldCalendar } from "./service.ts";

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

/** A world with four seasons of 28 days. */
const SEASONS: WorldSettingsJson = {
  ...EMPTY_SETTINGS,
  calendar: {
    ...EMPTY_SETTINGS.calendar,
    periodKind: "SEASONS",
    periods: ["spring", "summer", "fall", "winter"].map((key) => ({ key, name: key, days: 28 })),
  },
};

test("the calendar is the world's, and a change of the world shows after the next read", async () => {
  let settings: WorldSettingsJson = SEASONS;
  let changed: (() => void) | null = null;
  let heard = 0;
  const calendar = createWorldCalendar({
    documents: async () => [{ id: "w", name: "World", content: settings }] as never,
    subscribe: (listener) => {
      changed = listener;
      return () => undefined;
    },
  });
  assert.equal(calendar.calendar(), null, "nothing is known before the first read");
  calendar.subscribe(() => heard++);
  await settle();
  const first = calendar.calendar();
  assert.deepEqual(first?.periods.map((period) => [period.key, period.days]), [["spring", 28], ["summer", 28], ["fall", 28], ["winter", 28]]);
  assert.equal(heard, 1);
  assert.equal(calendar.calendar(), first, "the same object until it changes");
  assert.ok(changed !== null);
  (changed as () => void)();
  await settle();
  assert.equal(calendar.calendar(), first, "an equal read keeps the object and wakes nobody");
  assert.equal(heard, 1);
  settings = { ...SEASONS, calendar: { ...SEASONS.calendar, periods: [{ key: "dry", name: "Dry", days: 90 }] } };
  (changed as () => void)();
  await settle();
  assert.deepEqual(calendar.calendar()?.periods, [{ key: "dry", name: "Dry", days: 90 }]);
  assert.equal(heard, 2);
});

test("a season reads in the person's language until someone renames it", () => {
  const calendar = createWorldCalendar({ documents: async () => [], subscribe: () => () => undefined });
  const read = (name: string, language: string): string | undefined => calendar.periodName?.({ key: "spring", name }, language);
  assert.equal(read("Spring", "en"), "Spring");
  assert.equal(read("Spring", "de"), "Frühling");
  assert.equal(read("Spring", "ja"), "春");
  assert.equal(read("Lenz", "de"), "Lenz");
});

test("a failed or unreadable read keeps the calendar shown", async () => {
  let fail = false;
  let content: unknown = SEASONS;
  let changed: (() => void) | null = null;
  const calendar = createWorldCalendar({
    documents: async () => (fail ? Promise.reject(new Error("offline")) : [{ id: "w", name: "World", content }] as never),
    subscribe: (listener) => {
      changed = listener;
      return () => undefined;
    },
  });
  await settle();
  const shown = calendar.calendar();
  assert.ok(shown !== null);
  fail = true;
  (changed as unknown as () => void)();
  await settle();
  assert.equal(calendar.calendar(), shown);
  fail = false;
  content = { calendar: "not a calendar" };
  (changed as unknown as () => void)();
  await settle();
  assert.equal(calendar.calendar(), shown);
});

test("a read that answers after a newer one never replaces the newer calendar", async () => {
  const pending: ((content: WorldSettingsJson) => void)[] = [];
  let changed: (() => void) | null = null;
  const calendar = createWorldCalendar({
    documents: () => new Promise((resolve) => pending.push((content) => resolve([{ id: "w", name: "World", content }] as never))),
    subscribe: (listener) => {
      changed = listener;
      return () => undefined;
    },
  });
  (changed as unknown as () => void)();
  assert.equal(pending.length, 2);
  const newer = { ...SEASONS, calendar: { ...SEASONS.calendar, periods: [{ key: "dry", name: "Dry", days: 90 }] } };
  pending[1]?.(newer);
  await settle();
  pending[0]?.(SEASONS);
  await settle();
  assert.deepEqual(calendar.calendar()?.periods, newer.calendar.periods);
});

test("a world without a document shows no calendar", async () => {
  const calendar = createWorldCalendar({ documents: async () => [], subscribe: () => () => undefined });
  await settle();
  assert.equal(calendar.calendar(), null);
});
