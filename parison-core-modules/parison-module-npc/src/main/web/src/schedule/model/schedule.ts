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
 * The schedule editor's model: a character's schedule as stored, and every change the editor makes to it as a pure
 * function. A change the model refuses returns the very same object, so the editor stores nothing for it.
 *
 * @remarks
 * What the model guarantees, and what the seeded chaos test checks: a stored stop stays exactly as it is unless the
 * change names it, removes its plan or plan set, or turns its plan into a reuse with the person's word
 * (`discardStops`); plan sets and plans keep their order unless one of them is moved by one place; additions go last;
 * and a reuse that would lead back to the plan itself, directly or through other plans of any character, is refused.
 *
 * @packageDocumentation
 */

import type { ConditionJson } from "@parison-api/core.world";

import type { ActivityRef, DocumentRefJson, Facing } from "../../api.ts";

import { MINUTE_LIMIT } from "./time.ts";

/** The condition that always holds. */
export const ALWAYS: ConditionJson = { all: [] };

/** The most plans one reuse chain follows, as on the server; a longer chain counts as a loop. */
export const MAX_REUSES = 64;

/** A place on a map: an object of the map, as the map module stores it. */
export interface LocationJson {
  /** The map document. */
  readonly map: DocumentRefJson;
  /** The object's stable id. */
  readonly object: string;
}

/** A reference to a plan of a character or an archetype. */
export interface PlanRefJson {
  /** The document that declares the plan. */
  readonly character: DocumentRefJson;
  /** The plan's stable id. */
  readonly plan: string;
}

/** When a stop happens: the character leaves at a time, or arrives by a time. */
export type StopTimeJson = { readonly leaveAt: number } | { readonly arriveBy: number };

/** A stop of a plan: a place, when, and optionally the facing and what the character does there. */
export interface StopJson {
  /** The stop's stable id. */
  readonly id: string;
  /** The place. */
  readonly at: LocationJson;
  /** When. */
  readonly time: StopTimeJson;
  /** The direction it faces there. */
  readonly facing?: Facing;
  /** What it does there. */
  readonly activity?: ActivityRef;
}

/** What a plan does: its own stops, or the stops of another plan. */
export type PlanBodyJson = { readonly stops: readonly StopJson[] } | { readonly reuse: PlanRefJson };

/** A plan: a name, when it applies and what it does. */
export interface PlanJson {
  /** The plan's stable id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** When it applies. */
  readonly when: unknown;
  /** What it does. */
  readonly body: PlanBodyJson;
}

/** Where a character is when no plan of a set applies. */
export type NoPlanOutcome = "STAY_HOME" | "ABSENT";

/** A plan set: plans weighed in order while the set's condition holds. */
export interface PlanSetJson {
  /** The set's stable id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** When the set applies. */
  readonly when: unknown;
  /** Its plans, in the order they are weighed. */
  readonly plans: readonly PlanJson[];
  /** Where the character is when none of the plans applies. */
  readonly onNoPlan: NoPlanOutcome;
}

/** A character's schedule: plan sets weighed in order; the first whose condition holds decides. */
export interface ScheduleJson {
  /** The plan sets in order. */
  readonly planSets: readonly PlanSetJson[];
}

/** What the model reads beyond the schedule: the edited document and the other documents' schedules. */
export interface ScheduleEnv {
  /** The id of the character or archetype document being edited. */
  readonly self: string;
  /**
   * Returns how to read the schedules of the other documents while the edited one holds a schedule.
   *
   * @param draft - the edited document's schedule
   * @returns a lookup of a document's effective schedule, `undefined` for no such character or archetype
   */
  readonly schedules: (draft: ScheduleJson) => (document: string) => ScheduleJson | undefined;
}

/** A change the editor makes. */
export type ScheduleAction =
  | { readonly kind: "addSet"; readonly id: string; readonly name: string }
  | { readonly kind: "renameSet"; readonly set: string; readonly name: string }
  | { readonly kind: "setWhen"; readonly set: string; readonly when: unknown }
  | { readonly kind: "setOnNoPlan"; readonly set: string; readonly outcome: NoPlanOutcome }
  | { readonly kind: "moveSet"; readonly set: string; readonly by: -1 | 1 }
  | { readonly kind: "removeSet"; readonly set: string }
  | { readonly kind: "addPlan"; readonly set: string; readonly id: string; readonly name: string }
  | { readonly kind: "renamePlan"; readonly plan: string; readonly name: string }
  | { readonly kind: "planWhen"; readonly plan: string; readonly when: unknown }
  | { readonly kind: "movePlan"; readonly plan: string; readonly by: -1 | 1 }
  | { readonly kind: "removePlan"; readonly plan: string }
  | { readonly kind: "addStop"; readonly plan: string; readonly stop: StopJson }
  | { readonly kind: "changeStop"; readonly plan: string; readonly stop: StopJson }
  | { readonly kind: "moveStop"; readonly plan: string; readonly stop: string; readonly by: -1 | 1 }
  | { readonly kind: "removeStop"; readonly plan: string; readonly stop: string }
  | { readonly kind: "reuse"; readonly plan: string; readonly target: PlanRefJson; readonly discardStops?: boolean }
  | { readonly kind: "ownStops"; readonly plan: string }
  | { readonly kind: "restoreSet"; readonly set: PlanSetJson; readonly at: number }
  | { readonly kind: "restorePlan"; readonly set: string; readonly plan: PlanJson; readonly at: number }
  | { readonly kind: "restoreStop"; readonly plan: string; readonly stop: StopJson; readonly at: number };

/** Why a reuse is refused: it reuses the plan itself, closes a loop, or names a plan that does not exist. */
export type ReuseRefusal = "self" | "cycle" | "missing";

/** A plan's reuse chain followed to its stops. */
export interface Expansion {
  /** The stops the plan ends up with; empty when the chain fails. */
  readonly stops: readonly StopJson[];
  /** The plans reused, in the order followed. */
  readonly chain: readonly PlanRefJson[];
  /** Why the chain fails, or `null`. */
  readonly failure: "REUSE_CYCLE" | "REUSE_MISSING" | null;
}

/** The other time of a stop, as the simulated day has it. */
export interface OtherTime {
  /** `leave` for a stop with an arrive-by time, `arrive` for one with a leave-at time. */
  readonly kind: "leave" | "arrive";
  /** The minute on the game day's axis. */
  readonly minute: number;
  /** How many minutes late the character arrives. */
  readonly late: number;
}

/** The part of a simulated span the other time is read from. */
export interface WalkSpan {
  /** Whether the span is a walk. */
  readonly walking: boolean;
  /** When it begins. */
  readonly from: number;
  /** When it ends. */
  readonly until: number;
  /** The stop walked to. */
  readonly stop?: string | null;
  /** The lateness in minutes. */
  readonly late: number;
}

/**
 * Returns a plan's stops, none for a plan that reuses another or for no plan.
 *
 * @param plan - the plan
 * @returns its own stops
 */
export function stopsOf(plan: PlanJson | undefined): readonly StopJson[] {
  return plan !== undefined && "stops" in plan.body ? plan.body.stops : [];
}

/**
 * Finds a plan by id in any plan set.
 *
 * @param schedule - the schedule
 * @param plan - the plan's id
 * @returns the plan, or `undefined`
 */
export function findPlan(schedule: ScheduleJson | undefined, plan: string): PlanJson | undefined {
  for (const set of schedule?.planSets ?? []) {
    const found = set.plans.find((each) => each.id === plan);
    if (found !== undefined) return found;
  }
  return undefined;
}

/**
 * Returns the minute a stop's time names.
 *
 * @param time - the time
 * @returns the minute
 */
export function minuteOf(time: StopTimeJson): number {
  return "leaveAt" in time ? time.leaveAt : time.arriveBy;
}

/**
 * Lists the stops whose time is earlier than the stop before them.
 *
 * @param stops - the stops in order
 * @returns their ids
 */
export function outOfOrder(stops: readonly StopJson[]): readonly string[] {
  const result: string[] = [];
  for (let index = 1; index < stops.length; index++) {
    const previous = stops[index - 1];
    const current = stops[index];
    if (previous !== undefined && current !== undefined && minuteOf(current.time) < minuteOf(previous.time)) result.push(current.id);
  }
  return result;
}

/**
 * Reads the other time of a stop from a simulated day: the departure of the walk that reaches a stop with an arrive-by
 * time, the arrival of the walk to a stop with a leave-at time.
 *
 * @param stop - the stop
 * @param spans - the spans of the simulated day
 * @returns the other time, or `null` when the day has no walk to the stop
 */
export function otherTime(stop: StopJson, spans: readonly WalkSpan[]): OtherTime | null {
  const walk = spans.find((span) => span.walking && span.stop === stop.id);
  if (walk === undefined) return null;
  return "arriveBy" in stop.time ? { kind: "leave", minute: walk.from, late: walk.late } : { kind: "arrive", minute: walk.until, late: walk.late };
}

/**
 * Tells whether a name can be stored: not blank.
 *
 * @param name - the name
 * @returns whether it can
 */
function validName(name: string): boolean {
  return name.trim().length > 0;
}

/**
 * Tells whether a stop can be stored: an id, a place and a time from 0 to 2879.
 *
 * @param stop - the stop
 * @returns whether it can
 */
function validStop(stop: StopJson): boolean {
  const minute = minuteOf(stop.time);
  return stop.id.length > 0 && stop.at.object.length > 0 && stop.at.map.document.length > 0 && Number.isInteger(minute) && minute >= 0 && minute < MINUTE_LIMIT;
}

/**
 * Moves an element of a list by one place.
 *
 * @param list - the list
 * @param index - the element's index
 * @param by - minus one or one
 * @returns the new list, or `null` when it cannot move
 */
function shift<T>(list: readonly T[], index: number, by: -1 | 1): T[] | null {
  const to = index + by;
  if (index < 0 || to < 0 || to >= list.length) return null;
  const copy = [...list];
  const [item] = copy.splice(index, 1);
  if (item === undefined) return null;
  copy.splice(to, 0, item);
  return copy;
}

/**
 * Follows a plan's reuse chain to its stops, as the server does.
 *
 * @param document - the document that declares the plan
 * @param plan - the plan
 * @param lookup - the schedules by document
 * @returns the expansion
 */
function expand(document: string, plan: PlanJson, lookup: (document: string) => ScheduleJson | undefined): Expansion {
  const seen = new Set<string>([`${document}#${plan.id}`]);
  const chain: PlanRefJson[] = [];
  let body = plan.body;
  while ("reuse" in body) {
    const ref = body.reuse;
    if (chain.length >= MAX_REUSES || seen.has(`${ref.character.document}#${ref.plan}`)) return { stops: [], chain, failure: "REUSE_CYCLE" };
    seen.add(`${ref.character.document}#${ref.plan}`);
    const next = findPlan(lookup(ref.character.document), ref.plan);
    if (next === undefined) return { stops: [], chain, failure: "REUSE_MISSING" };
    chain.push(ref);
    body = next.body;
  }
  return { stops: body.stops, chain, failure: null };
}

/**
 * Returns the schedule lookup with the edited document holding a schedule.
 *
 * @param schedule - the edited document's schedule
 * @param env - the environment
 * @returns the lookup
 */
function lookupWith(schedule: ScheduleJson, env: ScheduleEnv): (document: string) => ScheduleJson | undefined {
  const others = env.schedules(schedule);
  return (document) => (document === env.self ? schedule : others(document));
}

/**
 * Follows a plan of the edited schedule through its reuse chain.
 *
 * @param schedule - the edited schedule
 * @param plan - the plan's id
 * @param env - the environment
 * @returns the expansion; a missing plan has no stops and fails as missing
 */
export function expandPlan(schedule: ScheduleJson, plan: string, env: ScheduleEnv): Expansion {
  const found = findPlan(schedule, plan);
  if (found === undefined) return { stops: [], chain: [], failure: "REUSE_MISSING" };
  return expand(env.self, found, lookupWith(schedule, env));
}

/**
 * Tells why a plan cannot reuse another, or that it can.
 *
 * @param schedule - the edited schedule
 * @param plan - the reusing plan's id
 * @param target - the plan to reuse
 * @param env - the environment
 * @returns the refusal, or `null` when the reuse can be stored
 */
export function reuseRefusal(schedule: ScheduleJson, plan: string, target: PlanRefJson, env: ScheduleEnv): ReuseRefusal | null {
  if (target.character.document === env.self && target.plan === plan) return "self";
  const found = findPlan(schedule, plan);
  if (found === undefined) return "missing";
  const trial = replacePlan(schedule, plan, (each) => ({ ...each, body: { reuse: target } }));
  const expansion = expand(env.self, { ...found, body: { reuse: target } }, lookupWith(trial, env));
  if (expansion.failure === "REUSE_CYCLE") return "cycle";
  if (expansion.failure === "REUSE_MISSING" && expansion.chain.length === 0) return "missing";
  return null;
}

/**
 * Replaces one plan wherever it is.
 *
 * @param schedule - the schedule
 * @param plan - the plan's id
 * @param change - makes the new plan; returning the same plan changes nothing
 * @returns the new schedule, or the same one when nothing changed
 */
function replacePlan(schedule: ScheduleJson, plan: string, change: (plan: PlanJson) => PlanJson): ScheduleJson {
  let changed = false;
  const planSets = schedule.planSets.map((set) => {
    const index = set.plans.findIndex((each) => each.id === plan);
    const old = set.plans[index];
    if (old === undefined) return set;
    const next = change(old);
    if (next === old) return set;
    changed = true;
    const plans = [...set.plans];
    plans[index] = next;
    return { ...set, plans };
  });
  return changed ? { ...schedule, planSets } : schedule;
}

/**
 * Replaces one plan set.
 *
 * @param schedule - the schedule
 * @param set - the set's id
 * @param change - makes the new set; returning the same set changes nothing
 * @returns the new schedule, or the same one when nothing changed
 */
function replaceSet(schedule: ScheduleJson, set: string, change: (set: PlanSetJson) => PlanSetJson): ScheduleJson {
  const index = schedule.planSets.findIndex((each) => each.id === set);
  const old = schedule.planSets[index];
  if (old === undefined) return schedule;
  const next = change(old);
  if (next === old) return schedule;
  const planSets = [...schedule.planSets];
  planSets[index] = next;
  return { ...schedule, planSets };
}

/**
 * Replaces the stops of a plan that has its own stops.
 *
 * @param schedule - the schedule
 * @param plan - the plan's id
 * @param change - makes the new stops, or `null` to refuse
 * @returns the new schedule, or the same one when refused
 */
function replaceStops(schedule: ScheduleJson, plan: string, change: (stops: readonly StopJson[]) => readonly StopJson[] | null): ScheduleJson {
  return replacePlan(schedule, plan, (each) => {
    if (!("stops" in each.body)) return each;
    const stops = change(each.body.stops);
    return stops === null ? each : { ...each, body: { stops } };
  });
}

/**
 * Tells whether an id is free for a new plan set or plan.
 *
 * @param schedule - the schedule
 * @param id - the id
 * @returns whether no plan set and no plan has it
 */
function freeId(schedule: ScheduleJson, id: string): boolean {
  return id.length > 0 && !schedule.planSets.some((set) => set.id === id || set.plans.some((plan) => plan.id === id));
}

/**
 * Puts an element back into a list, over the one with the same id when the list has one again.
 *
 * @param list - the list
 * @param item - the element
 * @param at - the place it goes to
 * @returns the new list
 */
function putBack<T extends { readonly id: string }>(list: readonly T[], item: T, at: number): readonly T[] {
  return list.some((each) => each.id === item.id) ? list.map((each) => (each.id === item.id ? item : each)) : list.toSpliced(at, 0, item);
}

/**
 * Applies a change to a schedule.
 *
 * @example
 * ```ts
 * let schedule: ScheduleJson = { planSets: [] };
 * schedule = applySchedule(schedule, { kind: "addSet", id: stableId(), name: "Everyday" }, env);
 * ```
 *
 * @param schedule - the schedule; it is never modified
 * @param action - the change
 * @param env - the edited document and the others' schedules, for reuse
 * @returns the new schedule, or the same object when the change is refused or changes nothing
 */
export function applySchedule(schedule: ScheduleJson, action: ScheduleAction, env: ScheduleEnv): ScheduleJson {
  switch (action.kind) {
    case "addSet":
      if (!validName(action.name) || !freeId(schedule, action.id)) return schedule;
      return { ...schedule, planSets: [...schedule.planSets, { id: action.id, name: action.name.trim(), when: ALWAYS, plans: [], onNoPlan: "STAY_HOME" }] };
    case "renameSet":
      if (!validName(action.name)) return schedule;
      return replaceSet(schedule, action.set, (set) => (set.name === action.name.trim() ? set : { ...set, name: action.name.trim() }));
    case "setWhen":
      return replaceSet(schedule, action.set, (set) => (JSON.stringify(set.when) === JSON.stringify(action.when ?? ALWAYS) ? set : { ...set, when: action.when ?? ALWAYS }));
    case "setOnNoPlan":
      return replaceSet(schedule, action.set, (set) => (set.onNoPlan === action.outcome ? set : { ...set, onNoPlan: action.outcome }));
    case "moveSet": {
      const planSets = shift(schedule.planSets, schedule.planSets.findIndex((set) => set.id === action.set), action.by);
      return planSets === null ? schedule : { ...schedule, planSets };
    }
    case "removeSet": {
      const planSets = schedule.planSets.filter((set) => set.id !== action.set);
      return planSets.length === schedule.planSets.length ? schedule : { ...schedule, planSets };
    }
    case "addPlan":
      if (!validName(action.name) || !freeId(schedule, action.id)) return schedule;
      return replaceSet(schedule, action.set, (set) => ({ ...set, plans: [...set.plans, { id: action.id, name: action.name.trim(), when: ALWAYS, body: { stops: [] } }] }));
    case "renamePlan":
      if (!validName(action.name)) return schedule;
      return replacePlan(schedule, action.plan, (plan) => (plan.name === action.name.trim() ? plan : { ...plan, name: action.name.trim() }));
    case "planWhen":
      return replacePlan(schedule, action.plan, (plan) => (JSON.stringify(plan.when) === JSON.stringify(action.when ?? ALWAYS) ? plan : { ...plan, when: action.when ?? ALWAYS }));
    case "movePlan": {
      const set = schedule.planSets.find((each) => each.plans.some((plan) => plan.id === action.plan));
      if (set === undefined) return schedule;
      const plans = shift(set.plans, set.plans.findIndex((plan) => plan.id === action.plan), action.by);
      return plans === null ? schedule : replaceSet(schedule, set.id, (each) => ({ ...each, plans }));
    }
    case "removePlan": {
      const set = schedule.planSets.find((each) => each.plans.some((plan) => plan.id === action.plan));
      if (set === undefined) return schedule;
      return replaceSet(schedule, set.id, (each) => ({ ...each, plans: each.plans.filter((plan) => plan.id !== action.plan) }));
    }
    case "addStop":
      if (!validStop(action.stop)) return schedule;
      return replaceStops(schedule, action.plan, (stops) => (stops.some((each) => each.id === action.stop.id) ? null : [...stops, action.stop]));
    case "changeStop":
      if (!validStop(action.stop)) return schedule;
      return replaceStops(schedule, action.plan, (stops) => {
        const index = stops.findIndex((each) => each.id === action.stop.id);
        const old = stops[index];
        if (old === undefined || JSON.stringify(old) === JSON.stringify(action.stop)) return null;
        const copy = [...stops];
        copy[index] = action.stop;
        return copy;
      });
    case "moveStop":
      return replaceStops(schedule, action.plan, (stops) => shift(stops, stops.findIndex((each) => each.id === action.stop), action.by));
    case "removeStop":
      return replaceStops(schedule, action.plan, (stops) => {
        const kept = stops.filter((each) => each.id !== action.stop);
        return kept.length === stops.length ? null : kept;
      });
    case "reuse": {
      const plan = findPlan(schedule, action.plan);
      if (plan === undefined || reuseRefusal(schedule, action.plan, action.target, env) !== null) return schedule;
      if ("reuse" in plan.body && JSON.stringify(plan.body.reuse) === JSON.stringify(action.target)) return schedule;
      if (stopsOf(plan).length > 0 && action.discardStops !== true) return schedule;
      return replacePlan(schedule, action.plan, (each) => ({ ...each, body: { reuse: action.target } }));
    }
    case "ownStops":
      return replacePlan(schedule, action.plan, (plan) => ("reuse" in plan.body ? { ...plan, body: { stops: [] } } : plan));
    case "restoreSet": {
      // A plan is in one plan set only: one that was moved meanwhile is back where the person has it.
      const back = new Set(action.set.plans.map((plan) => plan.id));
      const planSets = schedule.planSets.map((set) => (set.plans.some((plan) => back.has(plan.id)) ? { ...set, plans: set.plans.filter((plan) => !back.has(plan.id)) } : set));
      return { ...schedule, planSets: putBack(planSets, action.set, action.at) };
    }
    case "restorePlan":
      return replaceSet(schedule, action.set, (set) => ({ ...set, plans: putBack(set.plans, action.plan, action.at) }));
    case "restoreStop":
      return replaceStops(schedule, action.plan, (stops) => putBack(stops, action.stop, action.at));
  }
}
