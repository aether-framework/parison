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
 * Tests of following the world clock: the moment of the day, the weather and the season come from the clock's moment,
 * a choice other than following keeps its value, an absent clock or an unknown weather falls back, and the key a view
 * redraws on changes only when the look can change.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { followed, redrawKey, snapped, WEATHER_INPUT } from "./follow.ts";
import type { MomentLike } from "./worldClock.ts";

/**
 * Creates a moment of the clock.
 *
 * @param day - the game day
 * @param minute - the minute since the day's midnight
 * @param inputs - the chosen inputs
 * @param speed - game minutes per second
 * @returns the moment
 */
function moment(day: number, minute: number, inputs: Record<string, string> = {}, speed = 1): MomentLike {
  return { time: { day, minute }, playing: true, speed, inputs };
}

test("following takes the moment of the day, the weather and the season from the clock", () => {
  const view = followed({ time: "clock", weather: "clock", season: "clock" }, moment(30, 720 + 1440, { [WEATHER_INPUT]: "snow" }));
  assert.deepEqual(view, { at: 0.5, weather: "snow", season: "summer", missing: false });
});

test("choices other than following keep their value", () => {
  const view = followed({ time: "evening", weather: "rain", season: "none" }, moment(100, 0));
  assert.deepEqual(view, { at: 0.77, weather: "rain", season: null, missing: false });
});

test("without a clock the followed choices fall back and say so; an unknown weather is clear", () => {
  assert.deepEqual(followed({ time: "clock", weather: "clock", season: "clock" }, null), { at: null, weather: "clear", season: null, missing: true });
  assert.equal(followed({ time: "off", weather: "clock", season: "none" }, moment(0, 300, { [WEATHER_INPUT]: "hail" })).weather, "clear");
  assert.equal(followed({ time: "off", weather: "clear", season: "none" }, null).missing, false);
});

test("the seasons follow the engine's calendar of four seasons of 28 days", () => {
  const seasons = [0, 27, 28, 56, 84, 111, 112].map((day) => followed({ time: "off", weather: "clear", season: "clock" }, moment(day, 0)).season);
  assert.deepEqual(seasons, ["spring", "spring", "summer", "fall", "winter", "winter", "spring"]);
});

test("the redraw key changes with the light, not with every minute", () => {
  const settings = { time: "clock", weather: "clock", season: "clock" } as const;
  assert.equal(redrawKey(settings, moment(0, 600)), redrawKey(settings, moment(0, 603)));
  assert.notEqual(redrawKey(settings, moment(0, 600)), redrawKey(settings, moment(0, 640)));
  assert.notEqual(redrawKey(settings, moment(0, 600)), redrawKey(settings, moment(0, 600, { [WEATHER_INPUT]: "rain" })));
  const fast = moment(0, 600, {}, 1440);
  assert.equal(redrawKey(settings, fast), redrawKey(settings, moment(0, 700, {}, 1440)));
  const still = { time: "noon", weather: "clear", season: "none" } as const;
  assert.equal(redrawKey(still, moment(0, 0)), redrawKey(still, moment(50, 999, { [WEATHER_INPUT]: "rain" })));
});

test("a snapped moment draws the same light for every minute of its step", () => {
  const settings = { time: "clock", weather: "clear", season: "none" } as const;
  assert.equal(followed(settings, snapped(moment(0, 603))).at, followed(settings, snapped(moment(0, 609))).at);
  assert.equal(followed(settings, snapped(moment(0, 600))).at, 600 / 1440);
});
