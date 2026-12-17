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
 * Tests where the cast view says a character is at a moment of the day.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { axisMinute, nowOf } from "./today.ts";
import type { SimulatedDayJson } from "./today.ts";

/** A day with a walk from home to the bakery and work there. */
const DAY: SimulatedDayJson = {
  character: "mira",
  plan: "workday",
  spans: [
    { walking: false, from: 360, until: 480, place: "town#home" },
    { walking: true, from: 480, until: 500, late: 0 },
    { walking: false, from: 500, until: 1080, stop: "s1", place: "town#bakery", activity: "cast#bake" },
    { walking: true, from: 1080, until: 1100, late: 12 },
    { walking: false, from: 1100, until: 1800, stop: "s2", place: "harbor#pier" },
  ],
};

test("a visit says where and what", () => {
  assert.deepEqual(nowOf(DAY, 600), { kind: "at", map: "town", activity: "bake", home: false });
});

test("the first visit without a stop is home", () => {
  assert.deepEqual(nowOf(DAY, 400), { kind: "at", map: "town", activity: null, home: true });
});

test("a walk says where it goes and how late it arrives", () => {
  assert.deepEqual(nowOf(DAY, 490), { kind: "walking", to: "town", late: 0 });
  assert.deepEqual(nowOf(DAY, 1090), { kind: "walking", to: "harbor", late: 12 });
});

test("a span's end belongs to the next span", () => {
  assert.deepEqual(nowOf(DAY, 480), { kind: "walking", to: "town", late: 0 });
});

test("no plan says why", () => {
  assert.deepEqual(nowOf({ character: "c", noPlan: "NO_PLAN_SET", outcome: "STAY_HOME", spans: [] }, 600), { kind: "noPlan", reason: "NO_PLAN_SET", home: true });
  assert.deepEqual(nowOf({ character: "c", noPlan: null, plan: "p", spans: [] }, 600), { kind: "unknown" });
});

test("a moment outside every span is unknown", () => {
  assert.deepEqual(nowOf(DAY, 100), { kind: "unknown" });
});

test("a clock minute before the day starts belongs to the end of the game day", () => {
  assert.equal(axisMinute(300, 360), 1740);
  assert.equal(axisMinute(360, 360), 360);
  assert.equal(axisMinute(700, 360), 700);
  assert.equal(axisMinute(100, 0), 100);
});
