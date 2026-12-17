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

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { remembered } from "./remembered.ts";

const WORDS = { minute: "Time of day", weekday: "Day of the week", period: "Part of the day", on: "set", off: "not set" };

describe("what the game remembers, in words", () => {
  test("the clock is a time of day, never a count of minutes in braces", () => {
    assert.deepEqual(remembered("minute", { integer: 1200 }, "en", WORDS), { name: "Time of day", value: "20:00" });
    assert.deepEqual(remembered("minute", { integer: 0 }, "en", WORDS), { name: "Time of day", value: "00:00" });
    assert.deepEqual(remembered("minute", { integer: 1505 }, "en", WORDS), { name: "Time of day", value: "01:05" });
  });

  test("texts and numbers lose the type the server tagged them with, numbers read in the person's language", () => {
    assert.deepEqual(remembered("weekday", { text: "monday" }, "en", WORDS), { name: "Day of the week", value: "monday" });
    assert.deepEqual(remembered("variable:gold", { integer: 12500 }, "de", WORDS), { name: "gold", value: "12.500" });
    assert.deepEqual(remembered("variable:speed", { decimal: 1.5 }, "en", WORDS), { name: "speed", value: "1.5" });
    assert.deepEqual(remembered("input:mood", { text: "calm" }, "en", WORDS), { name: "mood", value: "calm" });
  });

  test("a flag is set or not set, and a value that is not there is a dash", () => {
    assert.deepEqual(remembered("flag:met_guard", { integer: 1 }, "en", WORDS), { name: "met_guard", value: "set" });
    assert.deepEqual(remembered("flag:met_guard", { integer: 0 }, "en", WORDS), { name: "met_guard", value: "not set" });
    assert.deepEqual(remembered("period", undefined, "en", WORDS), { name: "Part of the day", value: "–" });
  });

  test("plain values from an older server still read, and an unknown shape is shown rather than lost", () => {
    assert.deepEqual(remembered("gold", 5, "en", WORDS), { name: "gold", value: "5" });
    assert.deepEqual(remembered("fact:npc.mara/mood", { odd: [1] }, "en", WORDS), { name: "npc.mara/mood", value: '{"odd":[1]}' });
  });
});
