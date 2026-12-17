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
 * Where a step names people of the cast, and how those names change.
 *
 * @packageDocumentation
 */

import type { SceneStepJson, StepKindJson } from "../api.ts";
import { without } from "../edit/without.ts";
import { isObject } from "../scene/document.ts";

/** The type of a field that names somebody in the cast. */
const MEMBER = "core.cutscene/cast-member";

/** The type of a field that names a spot, which can be beside somebody. */
const SPOT = "core.cutscene/spot";

/** The fields that hold one entry for each member of the cast. */
const BY_MEMBER: ReadonlySet<unknown> = new Set(["core.cutscene/looks", "core.cutscene/places"]);

/** Gives somebody another id, or `undefined` where nobody takes their place; the same id for anybody else. */
export type Renaming = (member: string) => string | undefined;

/**
 * Changes who stands beside whom in a spot.
 *
 * @param spot - the stored spot
 * @param rename - the new ids
 * @returns the spot, the same one when it names nobody who changes, or `undefined` when it lay beside somebody who goes
 */
export function renameInSpot(spot: unknown, rename: Renaming): unknown {
  if (!isObject(spot) || spot.at !== "near" || typeof spot.who !== "string") return spot;
  const who = rename(spot.who);
  return who === spot.who ? spot : who === undefined ? undefined : { ...spot, who };
}

/** What changes on the way through the fields of a step. */
interface Change {
  /** The new ids of people. */
  readonly member: Renaming;
  /** The new spots; `undefined` where none is left. */
  readonly spot: (spot: unknown) => unknown;
}

/**
 * Changes the names of people in a value of a field.
 *
 * @param type - the type of the field, as its kind declares it
 * @param value - the stored value
 * @param change - what changes
 * @returns the value, the same one when nobody in it changes, or `undefined` when the field stands empty now
 */
function renameInValue(type: unknown, value: unknown, change: Change): unknown {
  if (!isObject(type)) return value;
  if (type.custom === MEMBER) return typeof value === "string" ? change.member(value) : value;
  if (type.custom === SPOT) return change.spot(value);
  if (BY_MEMBER.has(type.custom) && isObject(value)) return renameKeys(value, type.custom === "core.cutscene/places", change);
  if (type.kind === "group" && isObject(value)) return renameInFields(type.fields, value, change);
  if (type.kind === "list" && Array.isArray(value)) {
    const items = (value as readonly unknown[]).map((item) => renameInValue(type.item, item, change));
    return items.every((item, index) => item === value[index]) ? value : items.filter((item) => item !== undefined);
  }
  return value;
}

/**
 * Changes the names of an object with one entry for each person. An entry the new person has already counts more.
 *
 * @param entries - the entries by person
 * @param spots - whether the entries are spots, which name people themselves
 * @param change - what changes
 * @returns the entries, the same object when nothing changes
 */
function renameKeys(entries: Readonly<Record<string, unknown>>, spots: boolean, change: Change): Readonly<Record<string, unknown>> {
  let changed = false;
  const next: Record<string, unknown> = {};
  for (const [member, value] of Object.entries(entries)) {
    const to = change.member(member);
    const entry = spots ? change.spot(value) : value;
    if (to !== member || entry !== value) changed = true;
    if (to === undefined || entry === undefined || (to !== member && Object.hasOwn(entries, to))) continue;
    next[to] = entry;
  }
  return changed ? next : entries;
}

/**
 * Changes the names of people in the fields of an object.
 *
 * @param fields - the fields, as the kind declares them
 * @param values - the stored values
 * @param change - what changes
 * @returns the values, the same object when nobody in them changes
 */
function renameInFields(fields: unknown, values: Readonly<Record<string, unknown>>, change: Change): Readonly<Record<string, unknown>> {
  let now = values;
  for (const field of Array.isArray(fields) ? (fields as unknown[]).filter(isObject) : []) {
    const name = String(field.id);
    if (!Object.hasOwn(now, name)) continue;
    const value = renameInValue(field.type, now[name], change);
    if (value === now[name]) continue;
    now = value === undefined ? without(now, name) : { ...now, [name]: value };
  }
  return now;
}

/**
 * Changes the names of people in a step.
 *
 * @param step - the step
 * @param kinds - the kinds of steps; a step of a kind that is not there is never touched, because nobody knows where it
 *   names people
 * @param rename - the new ids
 * @returns the step, the same object when nobody in it changes
 */
export function renameInStep(step: SceneStepJson, kinds: ReadonlyMap<string, StepKindJson>, rename: Renaming): SceneStepJson {
  return changeInStep(step, kinds, { member: rename, spot: (spot) => renameInSpot(spot, rename) });
}

/**
 * Changes the spots in a step, such as the target of a walk or where people stand in a memory.
 *
 * @param step - the step
 * @param kinds - the kinds of steps
 * @param spot - the new spots; `undefined` leaves the field open
 * @returns the step, the same object when no spot changes
 */
export function changeSpots(step: SceneStepJson, kinds: ReadonlyMap<string, StepKindJson>, spot: (spot: unknown) => unknown): SceneStepJson {
  return changeInStep(step, kinds, { member: (member) => member, spot });
}

/**
 * Changes people and spots in a step of a known kind.
 *
 * @param step - the step
 * @param kinds - the kinds of steps
 * @param change - what changes
 * @returns the step, the same object when nothing changes
 */
function changeInStep(step: SceneStepJson, kinds: ReadonlyMap<string, StepKindJson>, change: Change): SceneStepJson {
  const payload = step.step;
  const schema = payload === undefined ? undefined : kinds.get(payload.$payload)?.schema;
  if (payload === undefined || !isObject(schema) || !isObject(payload.data)) return step;
  const data = renameInFields(schema.fields, payload.data, change);
  return data === payload.data ? step : { ...step, step: { ...payload, data } };
}

/**
 * Lists the people a step names.
 *
 * @param step - the step
 * @param kinds - the kinds of steps
 * @returns their ids in the cast, whether or not they are in it
 */
export function peopleOf(step: SceneStepJson, kinds: ReadonlyMap<string, StepKindJson>): ReadonlySet<string> {
  const found = new Set<string>();
  renameInStep(step, kinds, (member) => {
    found.add(member);
    return member;
  });
  return found;
}

/**
 * Lists the people who do something in a step, such as the one who walks or speaks. Somebody a target lies beside is not
 * among them.
 *
 * @param step - the step
 * @param kinds - the kinds of steps
 * @returns their ids in the cast
 */
export function doersOf(step: SceneStepJson, kinds: ReadonlyMap<string, StepKindJson>): readonly string[] {
  const schema = kinds.get(step.step?.$payload ?? "")?.schema;
  const data = step.step?.data;
  if (!isObject(schema) || !Array.isArray(schema.fields) || !isObject(data)) return [];
  return (schema.fields as unknown[])
    .filter(isObject)
    .filter((field) => isObject(field.type) && field.type.custom === MEMBER)
    .map((field) => data[String(field.id)])
    .filter((member) => typeof member === "string");
}
