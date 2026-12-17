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
 * Tests of how stock weekday and season names read in the person's language, and that names an author set stay.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { PLAIN_CALENDAR, periodName, weekdayName } from "./time.ts";

test("the plain calendar's weekdays read in the person's language while they keep their stock names", () => {
  assert.deepEqual(PLAIN_CALENDAR.weekdays.map((day) => weekdayName(day, "de")), ["Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag"]);
  assert.equal(weekdayName({ key: "mon", name: "Monday" }, "ja"), "月曜日");
  assert.equal(weekdayName({ key: "sun", name: "Sunday" }, "de-CH"), "Sonntag");
  assert.equal(weekdayName({ key: "monday", name: "Monday" }, "en"), "Monday");
  assert.equal(periodName({ key: "spring", name: "Spring" }, "de"), "Frühling");
  assert.equal(periodName({ key: "fall", name: "Fall" }, "ja"), "秋");
});

test("a name the author set is never replaced, even an English one under another key", () => {
  assert.equal(weekdayName({ key: "monday", name: "Moonday" }, "de"), "Moonday");
  assert.equal(weekdayName({ key: "first", name: "Monday" }, "de"), "Monday");
  assert.equal(weekdayName({ key: "constructor", name: "Monday" }, "de"), "Monday");
  assert.equal(periodName({ key: "spring", name: "Lenz" }, "de"), "Lenz");
  assert.equal(periodName({ key: "rain", name: "Rain" }, "ja"), "Rain");
});
