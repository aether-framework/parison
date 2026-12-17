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
 * Tests where the schedule editor finds other schedules: the reuse picker offers every other plan with the reason it is
 * refused, and the environment sees the draft in place of the stored schedule.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { ALWAYS } from "./schedule.ts";
import type { PlanJson, ScheduleJson } from "./schedule.ts";
import { asSchedule, reusedNames, reuseTargets, scheduleEnv } from "./targets.ts";
import type { PlanOwner } from "./targets.ts";

/** The edited character. */
const MIRA = "019a0000-0000-7000-8000-000000000001";

/** Another character. */
const TOM = "019a0000-0000-7000-8000-000000000002";

/**
 * Builds a plan with no stops.
 *
 * @param id - the plan's id
 * @param name - the plan's name
 * @param body - the plan's body
 * @returns the plan
 */
function plan(id: string, name: string, body: PlanJson["body"] = { stops: [] }): PlanJson {
  return { id, name, when: ALWAYS, body };
}

/**
 * Builds a schedule of one plan set.
 *
 * @param plans - the set's plans
 * @returns the schedule
 */
function schedule(...plans: PlanJson[]): ScheduleJson {
  return { planSets: [{ id: `set-${plans[0]?.id ?? "none"}`, name: "Every day", when: ALWAYS, plans, onNoPlan: "STAY_HOME" }] };
}

const MIRA_DRAFT = schedule(plan("work", "Work"), plan("rain", "Rainy day"));

/** Tom's "Copy" reuses Mira's "Rainy day". */
const OWNERS: readonly PlanOwner[] = [
  { id: MIRA, name: "Mira (stored)", schedule: schedule(plan("old", "Stored only")) },
  { id: TOM, name: "Tom", schedule: schedule(plan("copy", "Copy", { reuse: { character: { document: MIRA }, plan: "rain" } })) },
  { id: "019a0000-0000-7000-8000-000000000003", name: "Nobody", schedule: undefined },
];

test("the picker offers the draft's own plans first, then the others', never the plan itself", () => {
  const env = scheduleEnv(MIRA, OWNERS);
  const targets = reuseTargets(MIRA_DRAFT, "work", "Mira", OWNERS, env);
  assert.deepEqual(
    targets.map((target) => [target.owner, target.plan]),
    [
      ["Mira", "Rainy day"],
      ["Tom", "Copy"],
    ],
  );
});

test("a plan that leads back is offered but refused as a loop", () => {
  const env = scheduleEnv(MIRA, OWNERS);
  const targets = reuseTargets(MIRA_DRAFT, "rain", "Mira", OWNERS, env);
  assert.deepEqual(
    targets.map((target) => [target.plan, target.refusal]),
    [
      ["Work", null],
      ["Copy", "cycle"],
    ],
  );
});

test("the environment reads the draft for the edited document and the stored schedules for the rest", () => {
  const env = scheduleEnv(MIRA, OWNERS);
  assert.equal(env.schedules(MIRA_DRAFT)(MIRA), MIRA_DRAFT);
  assert.equal(env.schedules(MIRA_DRAFT)(TOM), OWNERS[1]?.schedule);
  assert.equal(env.schedules(MIRA_DRAFT)("elsewhere"), undefined);
});

test("a reused plan is named with its owner, and a gone one is not", () => {
  const env = scheduleEnv(MIRA, OWNERS);
  assert.deepEqual(reusedNames({ character: { document: TOM }, plan: "copy" }, MIRA_DRAFT, "Mira", OWNERS, env), {
    plan: "Copy",
    owner: "Tom",
  });
  assert.deepEqual(reusedNames({ character: { document: MIRA }, plan: "rain" }, MIRA_DRAFT, "Mira", OWNERS, env), {
    plan: "Rainy day",
    owner: "Mira",
  });
  assert.equal(reusedNames({ character: { document: TOM }, plan: "gone" }, MIRA_DRAFT, "Mira", OWNERS, env), undefined);
});

test("only a value with plan sets reads as a schedule", () => {
  assert.equal(asSchedule(MIRA_DRAFT), MIRA_DRAFT);
  assert.equal(asSchedule(undefined), undefined);
  assert.equal(asSchedule(null), undefined);
  assert.equal(asSchedule({ planSets: "no" }), undefined);
});
