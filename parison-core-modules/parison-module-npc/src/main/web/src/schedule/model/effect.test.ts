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
 * Tests the words a suggested change of day plans is reviewed with.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { scheduleMessages } from "../messages.ts";

import { scheduleEffect } from "./effect.ts";
import type { EffectWords } from "./effect.ts";
import type { PlanJson, ScheduleJson, StopJson } from "./schedule.ts";

/**
 * Returns the effect words in a language.
 *
 * @param language - the language
 * @returns the words
 */
function words(language: string): EffectWords {
  return (key, values) => scheduleMessages.translate(`effect.${key}` as never, values as never, language);
}

const EN = words("en");

/**
 * Makes a stop.
 *
 * @param id - its id
 * @param time - when
 * @returns the stop
 */
function stop(id: string, time: StopJson["time"]): StopJson {
  return { id, at: { map: { document: "map-1" }, object: "door" }, time };
}

/**
 * Makes a plan with stops.
 *
 * @param id - its id
 * @param name - its name
 * @param stops - its stops
 * @returns the plan
 */
function plan(id: string, name: string, stops: readonly StopJson[]): PlanJson {
  return { id, name, when: { always: {} }, body: { stops } };
}

/**
 * Makes day plans of one set.
 *
 * @param plans - the set's plans
 * @returns the day plans
 */
function day(plans: readonly PlanJson[]): ScheduleJson {
  return { planSets: [{ id: "set-1", name: "Every day", when: { always: {} }, plans, onNoPlan: "STAY_HOME" }] };
}

test("a new plan is named with its stops' times", () => {
  const after = day([plan("p-1", "Market day", [stop("s-1", { arriveBy: 540 }), stop("s-2", { leaveAt: 720 })])]);
  assert.equal(scheduleEffect(day([]), after, EN), "adds the plan “Market day” with stops arriving by 09:00 and leaving at 12:00");
});

test("day plans made from nothing name the plan set and its plans", () => {
  const after = day([plan("p-1", "Work", [])]);
  assert.equal(scheduleEffect(undefined, after, EN), "adds the plan set “Every day”; adds the plan “Work”");
});

test("inside a plan, added, moved and removed stops are named by their times", () => {
  const before = day([plan("p-1", "Market day", [stop("s-1", { arriveBy: 540 }), stop("s-2", { leaveAt: 720 })])]);
  const after = day([plan("p-1", "Market day", [stop("s-1", { arriveBy: 570 }), stop("s-3", { leaveAt: 1020 })])]);
  assert.equal(
    scheduleEffect(before, after, EN),
    "in “Market day”, changes the stop arriving by 09:00 to arriving by 09:30, adds a stop leaving at 17:00 and removes the stop leaving at 12:00",
  );
});

test("a renamed plan reads as renamed, not as removed and added", () => {
  const before = day([plan("p-1", "Work", [])]);
  const after = day([plan("p-1", "Bakery", [])]);
  assert.equal(scheduleEffect(before, after, EN), "renames the plan “Work” to “Bakery”");
});

test("a removed plan set and an unchanged value are said plainly", () => {
  assert.equal(scheduleEffect(day([]), { planSets: [] }, EN), "removes the plan set “Every day”");
  assert.equal(scheduleEffect(day([]), day([]), EN), "changes nothing you would notice in the day plans");
});

test("long lists name a few and count the rest", () => {
  const stops = [0, 1, 2, 3, 4].map((hour) => stop(`s-${String(hour)}`, { leaveAt: (8 + hour) * 60 }));
  assert.equal(
    scheduleEffect(day([]), day([plan("p-1", "Busy", stops)]), EN),
    "adds the plan “Busy” with stops leaving at 08:00, leaving at 09:00, leaving at 10:00 and 2 more",
  );
});

test("the words follow the interface language", () => {
  const after = day([plan("p-1", "Markttag", [stop("s-1", { arriveBy: 540 })])]);
  assert.equal(scheduleEffect(day([]), after, words("de")), "fügt den Plan „Markttag“ mit Halten (Ankunft bis 09:00) hinzu");
  assert.equal(scheduleEffect(day([]), after, words("ja")), "予定「Markttag」を追加（立ち寄り先：09:00までに到着）");
});

test("values that are not day plans read as none instead of failing", () => {
  assert.equal(scheduleEffect("nonsense", 42, EN), "changes nothing you would notice in the day plans");
});
