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
 * Drives the schedule model with seeded random edit sequences, valid and invalid ones, as a person clicking around
 * and an outside change merging in would, and checks after every step against an independent model:
 *
 * - a stored stop stays exactly as it was, in its plan, unless the step named it, removed its plan or plan set, or
 *   turned its plan into a reuse with the person's word;
 * - plan sets and plans keep their order unless the step moved exactly that one by one place; additions go last and
 *   removals take only what they name;
 * - no plan ever reuses plans in a loop, also through another character's plans;
 * - a refused step returns the same object, and a step that changes something leaves the input untouched.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { ALWAYS, applySchedule, expandPlan, stopsOf } from "./schedule.ts";
import type { PlanRefJson, ScheduleAction, ScheduleEnv, ScheduleJson, StopJson } from "./schedule.ts";

/** The seeds of the long run. */
const SEEDS = 400;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 40);

/** Steps per sequence. */
const STEPS = 200;

/** The character being edited. */
const SELF = "019a0000-0000-7000-8000-000000000001";

/** Another character whose plans reuse the edited one's. */
const OTHER = "019a0000-0000-7000-8000-000000000002";

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Returns every stop of plans with stops, by `plan|stop`, as JSON text.
 *
 * @param schedule - the schedule
 * @returns the stops
 */
function stopsByPlan(schedule: ScheduleJson): Map<string, string> {
  const result = new Map<string, string>();
  for (const set of schedule.planSets) {
    for (const plan of set.plans) {
      for (const each of stopsOf(plan)) result.set(`${plan.id}|${each.id}`, JSON.stringify(each));
    }
  }
  return result;
}

/**
 * Returns the order of plan sets and their plans.
 *
 * @param schedule - the schedule
 * @returns the set ids, and the plan ids per set
 */
function order(schedule: ScheduleJson): { readonly sets: string[]; readonly plans: Map<string, string[]> } {
  return {
    sets: schedule.planSets.map((set) => set.id),
    plans: new Map(schedule.planSets.map((set) => [set.id, set.plans.map((plan) => plan.id)])),
  };
}

/**
 * Applies the move the oracle expects to a list.
 *
 * @param list - the list
 * @param id - the id to move
 * @param by - minus one or one
 * @returns the moved list, or the same list when the move cannot be made
 */
function moved(list: readonly string[], id: string, by: number): string[] {
  const index = list.indexOf(id);
  const to = index + by;
  if (index < 0 || to < 0 || to >= list.length) return [...list];
  const copy = [...list];
  copy.splice(index, 1);
  copy.splice(to, 0, id);
  return copy;
}

/**
 * Finds the plan set that holds a plan.
 *
 * @param schedule - the schedule
 * @param plan - the plan's id
 * @returns the set's id, or `undefined`
 */
function setOf(schedule: ScheduleJson, plan: string): string | undefined {
  return schedule.planSets.find((set) => set.plans.some((each) => each.id === plan))?.id;
}

test(`no edit sequence loses a stored stop, reorders plans unasked or closes a reuse loop, ${seedsTitle(RUN, SEEDS)}`, () => {
  for (const seed of RUN) {
    const random = prng(seed);
    const pick = <T>(list: readonly T[]): T | undefined => list[Math.floor(random() * list.length)];
    let counter = 0;
    const fresh = (): string => `id-${seed}-${counter++}`;
    // The other character reuses plans the edited one may or may not have; its own plan "o-base" has stops.
    const otherReuses: PlanRefJson[] = [];
    const others = (): ScheduleJson => ({
      planSets: [
        {
          id: "o-set",
          name: "Always",
          when: ALWAYS,
          onNoPlan: "ABSENT",
          plans: [
            { id: "o-base", name: "Base", when: ALWAYS, body: { stops: [] } },
            ...otherReuses.map((target, index) => ({ id: `o-${index}`, name: `Copy ${index}`, when: ALWAYS, body: { reuse: target } })),
          ],
        },
      ],
    });
    const env: ScheduleEnv = { self: SELF, schedules: () => (document) => (document === OTHER ? others() : undefined) };
    let schedule: ScheduleJson = { planSets: [] };
    for (let step = 0; step < STEPS; step++) {
      const where = `seed ${seed} step ${step}`;
      const plans = schedule.planSets.flatMap((set) => set.plans);
      const planIds = [...plans.map((plan) => plan.id), "missing-plan"];
      const setIds = [...schedule.planSets.map((set) => set.id), "missing-set"];
      const roll = Math.floor(random() * 16);
      const plan = pick(planIds) ?? "missing-plan";
      const set = pick(setIds) ?? "missing-set";
      const stopIds = [...stopsOf(plans.find((each) => each.id === plan)).map((each) => each.id), "missing-stop"];
      const stopId = pick(stopIds) ?? "missing-stop";
      const time = random() < 0.5 ? { leaveAt: Math.floor(random() * 3000) } : { arriveBy: Math.floor(random() * 3000) };
      const newStop: StopJson = { id: random() < 0.1 ? stopId : fresh(), at: { map: { document: "m" }, object: `o${Math.floor(random() * 4)}` }, time };
      const name = random() < 0.15 ? " " : `Name ${Math.floor(random() * 5)}`;
      const by = random() < 0.5 ? -1 : 1;
      const target: PlanRefJson = random() < 0.6
        ? { character: { document: SELF }, plan: pick(planIds) ?? plan }
        : { character: { document: OTHER }, plan: pick(["o-base", ...otherReuses.map((_ref, index) => `o-${index}`), "o-none"]) ?? "o-base" };
      let action: ScheduleAction;
      switch (roll) {
        case 0: action = { kind: "addSet", id: random() < 0.1 ? set : fresh(), name }; break;
        case 1: action = { kind: "renameSet", set, name }; break;
        case 2: action = { kind: "moveSet", set, by }; break;
        case 3: action = { kind: "removeSet", set }; break;
        case 4: action = { kind: "addPlan", set, id: random() < 0.1 ? plan : fresh(), name }; break;
        case 5: action = { kind: "renamePlan", plan, name }; break;
        case 6: action = { kind: "movePlan", plan, by }; break;
        case 7: action = { kind: "removePlan", plan }; break;
        case 8: case 9: action = { kind: "addStop", plan, stop: newStop }; break;
        case 10: action = { kind: "changeStop", plan, stop: { ...newStop, id: stopId } }; break;
        case 11: action = { kind: "moveStop", plan, stop: stopId, by }; break;
        case 12: action = { kind: "removeStop", plan, stop: stopId }; break;
        case 13: action = { kind: "reuse", plan, target, discardStops: random() < 0.5 }; break;
        case 14: action = { kind: "ownStops", plan }; break;
        default: {
          // An outside change: the other character starts reusing one of the edited character's plans.
          otherReuses.push({ character: { document: SELF }, plan });
          action = { kind: "planWhen", plan, when: random() < 0.5 ? ALWAYS : { not: ALWAYS } };
        }
      }
      const before = schedule;
      const frozen = JSON.stringify(before);
      const stopsBefore = stopsByPlan(before);
      const orderBefore = order(before);
      const after = applySchedule(before, action, env);
      assert.equal(JSON.stringify(before), frozen, `${where}: the input was changed`);
      if (JSON.stringify(after) === frozen) assert.equal(after, before, `${where}: a step that changes nothing returns the same object`);

      // Stops: each stored stop is still there unless the step named it or took its plan.
      const stopsAfter = stopsByPlan(after);
      for (const [key, json] of stopsBefore) {
        const [planId, id] = key.split("|") as [string, string];
        const named =
          (action.kind === "removeStop" && action.plan === planId && action.stop === id)
          || (action.kind === "changeStop" && action.plan === planId && action.stop.id === id)
          || (action.kind === "removePlan" && action.plan === planId)
          || (action.kind === "removeSet" && setOf(before, planId) === action.set)
          || (action.kind === "reuse" && action.plan === planId && action.discardStops === true);
        if (!named) assert.equal(stopsAfter.get(key), json, `${where}: stop ${key} was lost or changed by ${action.kind}`);
        if (action.kind === "changeStop" && action.plan === planId && action.stop.id === id) {
          // A change is stored whole or, when refused, not at all; the stop never vanishes.
          assert.equal(stopsAfter.get(key), after === before ? json : JSON.stringify(action.stop), `${where}: the changed stop`);
        }
      }
      // Stops of one plan keep their order unless a stop of that plan was moved.
      for (const each of after.planSets.flatMap((s) => s.plans)) {
        const old = before.planSets.flatMap((s) => s.plans).find((p) => p.id === each.id);
        if (old === undefined || (action.kind === "moveStop" && action.plan === each.id)) continue;
        const kept = stopsOf(each).map((s) => s.id).filter((id) => stopsOf(old).some((s) => s.id === id));
        const was = stopsOf(old).map((s) => s.id).filter((id) => kept.includes(id));
        assert.deepEqual(kept, was, `${where}: the stops of ${each.id} changed order`);
      }

      // Order of plan sets and plans.
      const orderAfter = order(after);
      let expectedSets = orderBefore.sets;
      if (action.kind === "moveSet") expectedSets = moved(orderBefore.sets, action.set, action.by);
      if (action.kind === "removeSet") expectedSets = orderBefore.sets.filter((id) => id !== action.set);
      if (action.kind === "addSet" && orderAfter.sets.length > orderBefore.sets.length) expectedSets = [...orderBefore.sets, action.id];
      assert.deepEqual(orderAfter.sets, expectedSets, `${where}: plan sets reordered by ${action.kind}`);
      for (const setId of orderAfter.sets) {
        const was = orderBefore.plans.get(setId) ?? [];
        let expected = was;
        if (action.kind === "movePlan" && was.includes(action.plan)) expected = moved(was, action.plan, action.by);
        if (action.kind === "removePlan") expected = was.filter((id) => id !== action.plan);
        if (action.kind === "addPlan" && action.set === setId && (orderAfter.plans.get(setId)?.length ?? 0) > was.length) expected = [...was, action.id];
        assert.deepEqual(orderAfter.plans.get(setId), expected, `${where}: plans of ${setId} reordered by ${action.kind}`);
      }

      // No reuse loop, ever, as long as the step was the editor's (outside changes may make one; the editor must not).
      if (action.kind === "reuse" && after !== before) {
        assert.notEqual(expandPlan(after, action.plan, env).failure, "REUSE_CYCLE", `${where}: reuse closed a loop`);
      }
      schedule = after;
    }
  }
});
