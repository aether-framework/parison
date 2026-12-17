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
 * Tests the birthday picker's reading of the world calendar, with a seeded run of calendars that change under stored
 * birthdays: the stored season or month is always offered once and chosen, what no longer fits is named, and a typed
 * day past the end of the chosen period is refused.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import type { CalendarJson } from "@parison-api/core.world";
import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { birthdayPicker, firstBirthday, readDay, readPeriod } from "./birthday.ts";
import type { BirthdayJson } from "./social.ts";

/** Seeds 1 to 200; an ordinary run takes 60. */
const SEEDS = seedRange(1, 200, 60);

/**
 * A deterministic random source.
 *
 * @param seed - the seed
 * @returns a function answering a number below its bound
 */
function randomOf(seed: number): (bound: number) => number {
  let state = seed >>> 0 || 1;
  return (bound) => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) % bound;
  };
}

/**
 * Makes a calendar with the given periods.
 *
 * @param periods - key and days of each period
 * @returns the calendar
 */
function calendarOf(periods: readonly (readonly [string, number])[]): CalendarJson {
  return {
    day: { start: 360, end: 1320 },
    weekdays: [{ key: "mon", name: "Monday" }],
    periodKind: "SEASONS",
    periods: periods.map(([key, days]) => ({ key, name: key.toUpperCase(), days })),
  };
}

test("without a calendar, or one without seasons or months, the season is typed", () => {
  assert.deepEqual(birthdayPicker(null, { period: "spring", day: 3 }), { kind: "free" });
  assert.deepEqual(birthdayPicker(calendarOf([]), undefined), { kind: "free" });
  assert.equal(firstBirthday(null), null, "nothing is stored before the person named a season");
  assert.equal(firstBirthday(calendarOf([])), null);
  assert.deepEqual(firstBirthday(calendarOf([["summer", 28]])), { period: "summer", day: 1 });
});

test("what a person types is stored as the server takes it, or refused", () => {
  // The server's tests read the same cases and prove that every stored birthday passes the character's rules.
  const file = new URL("../../../../../../test/resources/social/typed-birthdays.json", import.meta.url);
  const cases = JSON.parse(readFileSync(file, "utf8")) as readonly { readonly period: string; readonly day: string; readonly stored?: BirthdayJson }[];
  for (const typed of cases) {
    const period = readPeriod(typed.period);
    const day = readDay(typed.day, null);
    const stored = typeof period === "object" && typeof day === "number" ? { period: period.key, day } : undefined;
    assert.deepEqual(stored, typed.stored, JSON.stringify(typed));
  }
});

test("a typed day is a whole number within the chosen period", () => {
  const summer = { key: "summer", name: "Summer", days: 28, inCalendar: true };
  assert.equal(readDay(" 7 ", summer), 7);
  assert.equal(readDay("28", summer), 28);
  assert.equal(readDay("29", summer), "pastEnd");
  assert.equal(readDay("0", summer), "notDay");
  assert.equal(readDay("2.5", summer), "notDay");
  assert.equal(readDay("", summer), "notDay");
  assert.equal(readDay("40", { key: "gone", name: "gone", days: null, inCalendar: false }), 40);
});

test(`a stored birthday is always offered and named as it no longer fits, ${seedsTitle(SEEDS, 200)}`, () => {
  const keys = ["spring", "summer", "autumn", "winter", "frost"];
  for (const seed of SEEDS) {
    const random = randomOf(seed);
    let birthday: BirthdayJson | undefined;
    for (let step = 0; step < 60; step++) {
      const context = `seed ${seed}, step ${step}`;
      const periods = keys.filter(() => random(3) !== 0).map((key) => [key, 1 + random(40)] as const);
      const calendar = random(6) === 0 ? null : calendarOf(periods);
      if (random(4) === 0) birthday = random(5) === 0 ? undefined : { period: keys[random(keys.length)] ?? "spring", day: 1 + random(45) };
      const picker = birthdayPicker(calendar, birthday);
      if (calendar === null || periods.length === 0) {
        assert.equal(picker.kind, "free", context);
        continue;
      }
      assert.equal(picker.kind, "calendar", context);
      if (picker.kind !== "calendar") continue;
      assert.deepEqual(
        picker.periods.filter((choice) => choice.inCalendar).map((choice) => choice.key),
        periods.map(([key]) => key),
        `${context}: the calendar's periods in order`,
      );
      if (birthday === undefined) {
        assert.equal(picker.period, null, context);
        assert.equal(picker.misfit, null, context);
        continue;
      }
      const stored = birthday;
      assert.equal(picker.periods.filter((choice) => choice.key === stored.period).length, 1, `${context}: the stored period offered once`);
      assert.equal(picker.period?.key, stored.period, `${context}: the stored period chosen`);
      const found = periods.find(([key]) => key === stored.period);
      if (found === undefined) assert.deepEqual(picker.misfit, { kind: "period", key: stored.period }, context);
      else if (stored.day > found[1]) assert.deepEqual(picker.misfit, { kind: "day", name: stored.period.toUpperCase(), day: stored.day, days: found[1] }, context);
      else assert.equal(picker.misfit, null, context);
      const typed = 1 + random(45);
      const read = readDay(String(typed), picker.period);
      if (found !== undefined && typed > found[1]) assert.equal(read, "pastEnd", context);
      else assert.equal(read, typed, context);
    }
  }
});
