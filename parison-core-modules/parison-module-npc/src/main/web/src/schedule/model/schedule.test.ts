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
 * Tests the schedule editor's model: plan sets and plans keep the order the person gives them, stops are added,
 * changed, moved and removed one at a time, reuse never closes a loop, and a refused change returns the same object.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { clockText, parseClock } from "./time.ts";
import { ALWAYS, applySchedule, expandPlan, findPlan, otherTime, outOfOrder, reuseRefusal, stopsOf } from "./schedule.ts";
import type { ScheduleEnv, ScheduleJson, StopJson } from "./schedule.ts";

/** The character being edited. */
const SELF = "019a0000-0000-7000-8000-000000000001";

/** Another character whose plans can be reused. */
const OTHER = "019a0000-0000-7000-8000-000000000002";

/** The market place. */
const MARKET = { map: { document: "019a0000-0000-7000-8000-0000000000a1" }, object: "019a0000-0000-7000-8000-0000000000b1" };

/**
 * Makes a stop.
 *
 * @param id - its id
 * @param time - its time
 * @returns the stop
 */
function stop(id: string, time: StopJson["time"]): StopJson {
  return { id, at: MARKET, time };
}

/** The other character's schedule: one plan with stops and one that reuses a plan of the edited character. */
const OTHERS: ScheduleJson = {
  planSets: [
    {
      id: "o-set",
      name: "Always",
      when: ALWAYS,
      onNoPlan: "STAY_HOME",
      plans: [
        { id: "o-work", name: "Work", when: ALWAYS, body: { stops: [stop("o-1", { leaveAt: 480 })] } },
        { id: "o-copy", name: "Copy", when: ALWAYS, body: { reuse: { character: { document: SELF }, plan: "rain" } } },
      ],
    },
  ],
};

/** The environment: the other character as stored. */
const ENV: ScheduleEnv = { self: SELF, schedules: () => (document) => (document === OTHER ? OTHERS : undefined) };

/**
 * Builds a schedule with one plan set "Weekdays" and two plans, "Sunny" with stops and "Rain".
 *
 * @returns the schedule
 */
function start(): ScheduleJson {
  let schedule: ScheduleJson = { planSets: [] };
  schedule = applySchedule(schedule, { kind: "addSet", id: "set", name: "Weekdays" }, ENV);
  schedule = applySchedule(schedule, { kind: "addPlan", set: "set", id: "sunny", name: "Sunny" }, ENV);
  schedule = applySchedule(schedule, { kind: "addPlan", set: "set", id: "rain", name: "Rain" }, ENV);
  schedule = applySchedule(schedule, { kind: "addStop", plan: "sunny", stop: stop("s1", { arriveBy: 540 }) }, ENV);
  return applySchedule(schedule, { kind: "addStop", plan: "sunny", stop: stop("s2", { leaveAt: 720 }) }, ENV);
}

test("a plan set gets plans in the order they are added, each with its stops", () => {
  const schedule = start();
  assert.deepEqual(schedule.planSets.map((set) => set.name), ["Weekdays"]);
  assert.deepEqual(schedule.planSets[0]?.plans.map((plan) => plan.id), ["sunny", "rain"]);
  assert.deepEqual(stopsOf(findPlan(schedule, "sunny")).map((each) => each.id), ["s1", "s2"]);
  assert.deepEqual(stopsOf(findPlan(schedule, "rain")), []);
  assert.equal(schedule.planSets[0]?.onNoPlan, "STAY_HOME");
});

test("plans and plan sets move one place at a time and only when asked", () => {
  let schedule = start();
  schedule = applySchedule(schedule, { kind: "movePlan", plan: "rain", by: -1 }, ENV);
  assert.deepEqual(schedule.planSets[0]?.plans.map((plan) => plan.id), ["rain", "sunny"]);
  const same = applySchedule(schedule, { kind: "movePlan", plan: "rain", by: -1 }, ENV);
  assert.equal(same, schedule, "the first plan cannot move up");
  schedule = applySchedule(schedule, { kind: "addSet", id: "set2", name: "Winter" }, ENV);
  schedule = applySchedule(schedule, { kind: "moveSet", set: "set2", by: -1 }, ENV);
  assert.deepEqual(schedule.planSets.map((set) => set.id), ["set2", "set"]);
});

test("a refused change returns the same schedule", () => {
  const schedule = start();
  assert.equal(applySchedule(schedule, { kind: "addSet", id: "x", name: "  " }, ENV), schedule, "blank name");
  assert.equal(applySchedule(schedule, { kind: "addSet", id: "set", name: "Again" }, ENV), schedule, "taken id");
  assert.equal(applySchedule(schedule, { kind: "addPlan", set: "nope", id: "p", name: "P" }, ENV), schedule, "no set");
  assert.equal(applySchedule(schedule, { kind: "addStop", plan: "sunny", stop: stop("s1", { leaveAt: 1 }) }, ENV), schedule, "taken stop id");
  assert.equal(applySchedule(schedule, { kind: "addStop", plan: "sunny", stop: stop("s9", { leaveAt: 2880 }) }, ENV), schedule, "time out of range");
  assert.equal(applySchedule(schedule, { kind: "renamePlan", plan: "sunny", name: "" }, ENV), schedule, "blank plan name");
  assert.equal(applySchedule(schedule, { kind: "renamePlan", plan: "sunny", name: "Sunny" }, ENV), schedule, "no change");
  assert.equal(applySchedule(schedule, { kind: "removeStop", plan: "rain", stop: "s1" }, ENV), schedule, "stop of another plan");
});

test("a stop changes in place and keeps its id and position", () => {
  let schedule = start();
  schedule = applySchedule(schedule, { kind: "changeStop", plan: "sunny", stop: stop("s1", { leaveAt: 500 }) }, ENV);
  assert.deepEqual(stopsOf(findPlan(schedule, "sunny")), [stop("s1", { leaveAt: 500 }), stop("s2", { leaveAt: 720 })]);
  schedule = applySchedule(schedule, { kind: "moveStop", plan: "sunny", stop: "s2", by: -1 }, ENV);
  assert.deepEqual(stopsOf(findPlan(schedule, "sunny")).map((each) => each.id), ["s2", "s1"]);
  assert.deepEqual(outOfOrder(stopsOf(findPlan(schedule, "sunny"))), ["s1"]);
});

test("reusing a plan with stops needs the person's word, and the stops go only then", () => {
  const schedule = start();
  const target = { character: { document: SELF }, plan: "rain" };
  assert.equal(applySchedule(schedule, { kind: "reuse", plan: "sunny", target }, ENV), schedule);
  const reused = applySchedule(schedule, { kind: "reuse", plan: "sunny", target, discardStops: true }, ENV);
  assert.deepEqual(findPlan(reused, "sunny")?.body, { reuse: target });
  const back = applySchedule(reused, { kind: "ownStops", plan: "sunny" }, ENV);
  assert.deepEqual(findPlan(back, "sunny")?.body, { stops: [] });
});

test("reuse that would close a loop is refused, also through another character", () => {
  let schedule = start();
  const toSunny = { character: { document: SELF }, plan: "sunny" };
  schedule = applySchedule(schedule, { kind: "reuse", plan: "rain", target: toSunny }, ENV);
  assert.deepEqual(findPlan(schedule, "rain")?.body, { reuse: toSunny });
  const toRain = { character: { document: SELF }, plan: "rain" };
  assert.equal(reuseRefusal(schedule, "sunny", toRain, ENV), "cycle");
  assert.equal(applySchedule(schedule, { kind: "reuse", plan: "sunny", target: toRain, discardStops: true }, ENV), schedule);
  assert.equal(reuseRefusal(schedule, "sunny", { character: { document: SELF }, plan: "sunny" }, ENV), "self");
  // The other character's "Copy" reuses "rain", and "rain" reuses "sunny": "sunny" reusing "Copy" would loop.
  const toCopy = { character: { document: OTHER }, plan: "o-copy" };
  assert.equal(reuseRefusal(schedule, "sunny", toCopy, ENV), "cycle");
  assert.equal(reuseRefusal(schedule, "sunny", { character: { document: OTHER }, plan: "o-work" }, ENV), null);
  assert.equal(reuseRefusal(schedule, "sunny", { character: { document: OTHER }, plan: "gone" }, ENV), "missing");
});

test("a plan's reuse chain is followed to its stops", () => {
  let schedule = start();
  schedule = applySchedule(schedule, { kind: "reuse", plan: "rain", target: { character: { document: OTHER }, plan: "o-work" } }, ENV);
  const expansion = expandPlan(schedule, "rain", ENV);
  assert.equal(expansion.failure, null);
  assert.deepEqual(expansion.stops.map((each) => each.id), ["o-1"]);
  assert.deepEqual(expansion.chain.map((ref) => ref.plan), ["o-work"]);
});

test("removing a plan set takes only its own plans", () => {
  let schedule = start();
  schedule = applySchedule(schedule, { kind: "addSet", id: "set2", name: "Winter" }, ENV);
  schedule = applySchedule(schedule, { kind: "addPlan", set: "set2", id: "cold", name: "Cold" }, ENV);
  schedule = applySchedule(schedule, { kind: "removeSet", set: "set" }, ENV);
  assert.deepEqual(schedule.planSets.map((set) => set.id), ["set2"]);
  assert.equal(findPlan(schedule, "cold")?.name, "Cold");
});

test("clock times read and write, the next day included", () => {
  assert.equal(clockText(0), "00:00");
  assert.equal(clockText(545), "09:05");
  assert.equal(clockText(1500), "01:00");
  assert.equal(parseClock("9:05"), 545);
  assert.equal(parseClock("0905"), 545);
  assert.equal(parseClock("24:00"), null);
  assert.equal(parseClock("12:60"), null);
  assert.equal(parseClock("abc"), null);
  assert.equal(parseClock(""), null);
});

test("the other time of a stop comes from the walk that reaches it", () => {
  const walk = { walking: true, from: 500, until: 532, stop: "s1", late: 0, cost: 40, stretches: [] };
  assert.deepEqual(otherTime(stop("s1", { arriveBy: 540 }), [walk]), { kind: "leave", minute: 500, late: 0 });
  assert.deepEqual(otherTime(stop("s1", { leaveAt: 500 }), [walk]), { kind: "arrive", minute: 532, late: 0 });
  assert.equal(otherTime(stop("s2", { leaveAt: 500 }), [walk]), null);
});
