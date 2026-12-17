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
 * Says in words what a change of a character's day plans does, for the person who reviews a suggestion: which plan
 * sets and plans come and go, and which stops at which times.
 *
 * @packageDocumentation
 */

import type { PlanJson, PlanSetJson, ScheduleJson, StopJson, StopTimeJson } from "./schedule.ts";
import { clockText } from "./time.ts";

/**
 * Translates a key of the effect words.
 *
 * @param key - the key below `effect`
 * @param values - the values of its placeholders
 * @returns the text
 */
export type EffectWords = (key: string, values?: Readonly<Record<string, string | number>>) => string;

/** The most items one list names before it says how many more there are. */
const LIST_LIMIT = 3;

/**
 * Reads day plans from a stored value, or none when it is not one.
 *
 * @param value - the stored value
 * @returns the plan sets, empty when there are none
 */
function planSetsOf(value: unknown): readonly PlanSetJson[] {
  if (typeof value !== "object" || value === null) return [];
  const sets = (value as Partial<ScheduleJson>).planSets;
  return Array.isArray(sets) ? sets : [];
}

/**
 * Names a stop's time: "leaving at 09:00" or "arriving by 09:00".
 *
 * @param time - the stop's time
 * @param say - the words
 * @returns the words
 */
function timeWords(time: StopTimeJson, say: EffectWords): string {
  return "leaveAt" in time ? say("leave", { clock: clockText(time.leaveAt) }) : say("arrive", { clock: clockText(time.arriveBy) });
}

/**
 * Joins words into a list that names at most a few and counts the rest.
 *
 * @param items - the words
 * @param say - the words of the list
 * @returns the list
 */
function listWords(items: readonly string[], say: EffectWords): string {
  const named = items.length > LIST_LIMIT ? [...items.slice(0, LIST_LIMIT), say("more", { count: items.length - LIST_LIMIT })] : items;
  if (named.length < 2) return named.join("");
  return `${named.slice(0, -1).join(say("comma"))}${say("and")}${named.at(-1) ?? ""}`;
}

/**
 * Returns a plan's own stops, or `null` for a plan that reuses another.
 *
 * @param plan - the plan
 * @returns the stops
 */
function stopsOf(plan: PlanJson): readonly StopJson[] | null {
  return "stops" in plan.body ? plan.body.stops : null;
}

/**
 * Names the stops of a plan as a list of times.
 *
 * @param stops - the stops
 * @param say - the words
 * @returns the words
 */
function stopList(stops: readonly StopJson[], say: EffectWords): string {
  return say("stopsAt", { list: listWords(stops.map((stop) => timeWords(stop.time, say)), say) });
}

/**
 * Says what changes inside a plan that is there before and after.
 *
 * @param before - the plan before
 * @param after - the plan after
 * @param say - the words
 * @returns the changes, empty when nothing a person sees changes
 */
function planChanges(before: PlanJson, after: PlanJson, say: EffectWords): string[] {
  const changes: string[] = [];
  if (before.name !== after.name) changes.push(say("renamePlan", { from: before.name, to: after.name }));
  const was = stopsOf(before);
  const now = stopsOf(after);
  const inside: string[] = [];
  if (was !== null && now === null) {
    inside.push(say("toReuse"));
  } else if (was === null && now !== null) {
    inside.push(now.length === 0 ? say("toStops", { stops: "" }) : say("toStops", { stops: stopList(now, say) }));
  } else if (was !== null && now !== null) {
    const old = new Map(was.map((stop) => [stop.id, stop]));
    const kept = new Set(now.map((stop) => stop.id));
    for (const stop of now) {
      const earlier = old.get(stop.id);
      if (earlier === undefined) {
        inside.push(say("addStop", { time: timeWords(stop.time, say) }));
      } else if (JSON.stringify(earlier.time) !== JSON.stringify(stop.time)) {
        inside.push(say("moveStop", { from: timeWords(earlier.time, say), to: timeWords(stop.time, say) }));
      } else if (JSON.stringify(earlier) !== JSON.stringify(stop)) {
        inside.push(say("changeStop", { time: timeWords(stop.time, say) }));
      }
    }
    for (const stop of was) {
      if (!kept.has(stop.id)) inside.push(say("removeStop", { time: timeWords(stop.time, say) }));
    }
  }
  if (inside.length > 0) changes.push(say("inPlan", { name: after.name, changes: listWords(inside, say) }));
  return changes;
}

/**
 * Says what one plan set's change does to its plans.
 *
 * @param before - the set before
 * @param after - the set after
 * @param say - the words
 * @returns the changes
 */
function setChanges(before: PlanSetJson, after: PlanSetJson, say: EffectWords): string[] {
  const changes: string[] = [];
  if (before.name !== after.name) changes.push(say("renameSet", { from: before.name, to: after.name }));
  const old = new Map(before.plans.map((plan) => [plan.id, plan]));
  const kept = new Set(after.plans.map((plan) => plan.id));
  for (const plan of after.plans) {
    const earlier = old.get(plan.id);
    if (earlier === undefined) {
      changes.push(planAdded(plan, say));
    } else {
      changes.push(...planChanges(earlier, plan, say));
    }
  }
  for (const plan of before.plans) {
    if (!kept.has(plan.id)) changes.push(say("removePlan", { name: plan.name }));
  }
  const order = (plans: readonly PlanJson[]): string => plans.map((plan) => plan.id).filter((id) => old.has(id) && kept.has(id)).join("\n");
  if (order(before.plans) !== order(after.plans)) changes.push(say("reorder"));
  return changes;
}

/**
 * Says that a plan comes, with its stops.
 *
 * @param plan - the new plan
 * @param say - the words
 * @returns the words
 */
function planAdded(plan: PlanJson, say: EffectWords): string {
  const stops = stopsOf(plan);
  if (stops === null) return say("addPlanReuse", { name: plan.name });
  return stops.length === 0 ? say("addPlan", { name: plan.name }) : say("addPlanStops", { name: plan.name, stops: stopList(stops, say) });
}

/**
 * Says what replacing a character's day plans with other ones does: plan sets and plans added, removed and renamed,
 * and inside a plan the stops added, removed and moved, by their times.
 *
 * @remarks
 * Plan sets, plans and stops are matched by id, so a renamed plan reads as renamed, not as one removed and another
 * added. A value that is not day plans reads as none. The words follow the interface language through `say`.
 *
 * @param before - the day plans before, as stored
 * @param after - the day plans the change would store
 * @param say - the words, translated
 * @returns the effect, starting with a verb
 */
export function scheduleEffect(before: unknown, after: unknown, say: EffectWords): string {
  const was = planSetsOf(before);
  const now = planSetsOf(after);
  const old = new Map(was.map((set) => [set.id, set]));
  const kept = new Set(now.map((set) => set.id));
  const changes: string[] = [];
  for (const set of now) {
    const earlier = old.get(set.id);
    if (earlier === undefined) {
      changes.push(say("addSet", { name: set.name }), ...set.plans.map((plan) => planAdded(plan, say)));
    } else {
      changes.push(...setChanges(earlier, set, say));
    }
  }
  for (const set of was) {
    if (!kept.has(set.id)) changes.push(say("removeSet", { name: set.name }));
  }
  return changes.length === 0 ? say("nothing") : changes.join(say("separator"));
}
