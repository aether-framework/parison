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
 * Conditions as data: reading a stored value, finding a place in the tree, and the edits the condition editor makes.
 *
 * @remarks
 * Every edit returns a new tree and touches only the place it names; a place that does not exist, or an edit that would
 * nest deeper than storage allows, returns the tree unchanged. Nothing here drops a term the person did not remove.
 *
 * @packageDocumentation
 */

import type { ConditionJson, SubjectJson, TermConditionJson } from "../api.ts";

/** How deep conditions nest in storage. */
export const MAX_CONDITION_DEPTH = 32;

/** A step into a condition: the index of a part of all or any, or into the condition a not negates. */
export type ConditionStep = number | "not";

/** A place in a condition: the steps from the root. */
export type ConditionPath = readonly ConditionStep[];

/** A group: all or any of some conditions. */
export type GroupJson = { readonly all: readonly ConditionJson[] } | { readonly any: readonly ConditionJson[] };

/**
 * Tells whether a condition is a group.
 *
 * @param condition - the condition
 * @returns `true` for all and any
 */
export function isGroup(condition: ConditionJson): condition is GroupJson {
  return "all" in condition || "any" in condition;
}

/**
 * Tells whether a condition is a term.
 *
 * @param condition - the condition
 * @returns `true` for a term
 */
export function isTerm(condition: ConditionJson): condition is TermConditionJson {
  return "term" in condition;
}

/**
 * Returns the parts of a group.
 *
 * @param group - the group
 * @returns its parts
 */
export function partsOf(group: GroupJson): readonly ConditionJson[] {
  return "all" in group ? group.all : group.any;
}

/**
 * Returns a group of the same kind with other parts.
 *
 * @param group - the group
 * @param parts - the parts
 * @returns the new group
 */
function withParts(group: GroupJson, parts: readonly ConditionJson[]): GroupJson {
  return "all" in group ? { all: parts } : { any: parts };
}

/**
 * Tells whether a value is a subject.
 *
 * @param value - the value
 * @returns `true` for a subject
 */
function isSubject(value: unknown): value is SubjectJson {
  if (value === "this" || value === "here" || value === "player") {
    return true;
  }
  if (typeof value !== "object" || value === null || Object.keys(value).length !== 1) {
    return false;
  }
  const character = (value as { readonly character?: unknown }).character;
  return typeof character === "object" && character !== null && typeof (character as { readonly document?: unknown }).document === "string";
}

/**
 * Tells whether a value is a condition the server stores, nesting at most {@link MAX_CONDITION_DEPTH} deep.
 *
 * @param value - the value
 * @param depth - how deep the value lies
 * @returns `true` for a condition
 */
export function isCondition(value: unknown, depth = 0): value is ConditionJson {
  if (depth > MAX_CONDITION_DEPTH || typeof value !== "object" || value === null || Array.isArray(value)) {
    return false;
  }
  const keys = Object.keys(value);
  const record = value as Record<string, unknown>;
  if (keys.length === 1 && (keys[0] === "all" || keys[0] === "any")) {
    const parts = record[keys[0]];
    return Array.isArray(parts) && parts.every((part) => isCondition(part, depth + 1));
  }
  if (keys.length === 1 && keys[0] === "not") {
    return isCondition(record.not, depth + 1);
  }
  if (typeof record.term !== "string" || !/^[^/]+\/[^/]+$/.test(record.term) || !isSubject(record.subject)) {
    return false;
  }
  if (record.params !== undefined && (typeof record.params !== "object" || record.params === null || Array.isArray(record.params))) {
    return false;
  }
  return keys.every((key) => key === "term" || key === "subject" || key === "params");
}

/**
 * Returns how deep a condition nests, counted as the server counts: one level per group with parts and per not.
 *
 * @param condition - the condition
 * @returns the depth, 0 for a term
 */
export function depthOf(condition: ConditionJson): number {
  if (isGroup(condition)) {
    const parts = partsOf(condition);
    return parts.length === 0 ? 0 : 1 + Math.max(...parts.map(depthOf));
  }
  if ("not" in condition) {
    return depthOf(condition.not) + 1;
  }
  return 0;
}

/**
 * Returns the condition at a place.
 *
 * @param condition - the root
 * @param path - the place
 * @returns the condition there, or `null` when there is none
 */
export function conditionAt(condition: ConditionJson, path: ConditionPath): ConditionJson | null {
  let here: ConditionJson = condition;
  for (const step of path) {
    if (step === "not") {
      if (!("not" in here)) {
        return null;
      }
      here = here.not;
    } else {
      if (!isGroup(here)) {
        return null;
      }
      const part = partsOf(here)[step];
      if (part === undefined) {
        return null;
      }
      here = part;
    }
  }
  return here;
}

/**
 * Replaces the condition at a place.
 *
 * @param condition - the root
 * @param path - the place
 * @param update - makes the new condition from the old one
 * @returns the new root; the same root when the place does not exist or the result nests too deep
 */
export function updateAt(condition: ConditionJson, path: ConditionPath, update: (old: ConditionJson) => ConditionJson): ConditionJson {
  const replaced = replace(condition, path, 0, update);
  if (replaced === null || replaced === condition) {
    return condition;
  }
  return depthOf(replaced) > MAX_CONDITION_DEPTH ? condition : replaced;
}

/**
 * Replaces the condition at a place, step by step.
 *
 * @param here - the condition at this step
 * @param path - the place
 * @param index - the step
 * @param update - makes the new condition
 * @returns the new condition, or `null` when the place does not exist
 */
function replace(here: ConditionJson, path: ConditionPath, index: number, update: (old: ConditionJson) => ConditionJson): ConditionJson | null {
  if (index === path.length) {
    return update(here);
  }
  const step = path[index];
  if (step === "not") {
    if (!("not" in here)) {
      return null;
    }
    const inner = replace(here.not, path, index + 1, update);
    return inner === null ? null : { not: inner };
  }
  if (step === undefined || !isGroup(here)) {
    return null;
  }
  const parts = partsOf(here);
  const part = parts[step];
  if (part === undefined) {
    return null;
  }
  const inner = replace(part, path, index + 1, update);
  return inner === null ? null : withParts(here, parts.map((each, at) => (at === step ? inner : each)));
}

/**
 * Adds a condition to the group at a place.
 *
 * @param condition - the root
 * @param groupPath - the group's place
 * @param added - the condition to add
 * @param index - where among the parts; the end by default
 * @returns the new root, unchanged when there is no group there or it would nest too deep
 */
export function insertAt(condition: ConditionJson, groupPath: ConditionPath, added: ConditionJson, index?: number): ConditionJson {
  return updateAt(condition, groupPath, (group) => {
    if (!isGroup(group)) {
      return group;
    }
    const parts = [...partsOf(group)];
    parts.splice(index === undefined ? parts.length : Math.max(0, Math.min(index, parts.length)), 0, added);
    return withParts(group, parts);
  });
}

/**
 * Removes the condition at a place from its group; a condition under a not goes with its not.
 *
 * @param condition - the root
 * @param path - the place, which must lie in a group
 * @returns the new root, unchanged when the place is not a part of a group
 */
export function removeAt(condition: ConditionJson, path: ConditionPath): ConditionJson {
  let cut = path.length;
  while (cut > 0 && path[cut - 1] === "not") {
    cut--;
  }
  const step = path[cut - 1];
  if (typeof step !== "number") {
    return condition;
  }
  return updateAt(condition, path.slice(0, cut - 1), (group) => {
    if (!isGroup(group) || partsOf(group)[step] === undefined) {
      return group;
    }
    return withParts(group, partsOf(group).filter((_, at) => at !== step));
  });
}

/**
 * Moves a part of a group by one place.
 *
 * @param condition - the root
 * @param path - the part's place
 * @param by - `-1` up, `1` down
 * @returns the new root, unchanged at the group's edge
 */
export function moveAt(condition: ConditionJson, path: ConditionPath, by: -1 | 1): ConditionJson {
  const step = path[path.length - 1];
  if (typeof step !== "number") {
    return condition;
  }
  return updateAt(condition, path.slice(0, -1), (group) => {
    if (!isGroup(group)) {
      return group;
    }
    const parts = [...partsOf(group)];
    const target = step + by;
    const moved = parts[step];
    if (moved === undefined || target < 0 || target >= parts.length) {
      return group;
    }
    parts.splice(step, 1);
    parts.splice(target, 0, moved);
    return withParts(group, parts);
  });
}

/**
 * Switches the group at a place between all and any, keeping its parts.
 *
 * @param condition - the root
 * @param path - the group's place
 * @param kind - the new kind
 * @returns the new root
 */
export function setGroupKind(condition: ConditionJson, path: ConditionPath, kind: "all" | "any"): ConditionJson {
  return updateAt(condition, path, (group) => (isGroup(group) ? (kind === "all" ? { all: partsOf(group) } : { any: partsOf(group) }) : group));
}

/**
 * Puts a part into a group, over the part that is there or in front of it.
 *
 * @param condition - the root
 * @param groupPath - the group's place
 * @param part - the part
 * @param index - where it goes
 * @param over - whether it replaces the part there
 * @returns the new root, or the same one when the place is no group or the result would nest deeper than stored
 *   conditions may
 */
export function placeAt(condition: ConditionJson, groupPath: ConditionPath, part: ConditionJson, index: number, over: boolean): ConditionJson {
  return over ? updateAt(condition, [...groupPath, index], () => part) : insertAt(condition, groupPath, part, index);
}

/**
 * Tells whether two stored conditions are the same; the order of an object's properties does not matter.
 *
 * @param left - a condition or a value in one
 * @param right - the other
 * @returns whether they are equal
 */
export function sameCondition(left: unknown, right: unknown): boolean {
  if (Object.is(left, right)) {
    return true;
  }
  if (typeof left !== "object" || typeof right !== "object" || left === null || right === null || Array.isArray(left) !== Array.isArray(right)) {
    return false;
  }
  const mine = Object.entries(left);
  const theirs = right as Record<string, unknown>;
  return mine.length === Object.keys(right).length && mine.every(([key, value]) => Object.hasOwn(theirs, key) && sameCondition(value, theirs[key]));
}

/**
 * Negates the condition at a place, or takes the negation away: `x` becomes `not x`, `not x` becomes `x`.
 *
 * @param condition - the root
 * @param path - the place
 * @returns the new root
 */
export function toggleNot(condition: ConditionJson, path: ConditionPath): ConditionJson {
  return updateAt(condition, path, (here) => ("not" in here ? here.not : { not: here }));
}

/**
 * Returns the root group the editor shows: an empty all for no condition, a group as it is, and any other condition
 * as the only part of an all.
 *
 * @param value - the stored condition, or `undefined`
 * @returns the group
 */
export function rootGroup(value: ConditionJson | undefined): GroupJson {
  if (value === undefined) {
    return { all: [] };
  }
  return isGroup(value) ? value : { all: [value] };
}

/**
 * Returns the server's text of a place, such as `all[1].not`, for matching the server's issues to the editor's rows.
 *
 * @param condition - the root
 * @param path - the place
 * @returns the text; `""` for the root
 */
export function issuePath(condition: ConditionJson, path: ConditionPath): string {
  const parts: string[] = [];
  let here: ConditionJson | null = condition;
  for (const step of path) {
    if (here === null) {
      break;
    }
    if (step === "not") {
      parts.push("not");
    } else if (isGroup(here)) {
      parts.push(`${"all" in here ? "all" : "any"}[${step}]`);
    }
    here = conditionAt(here, [step]);
  }
  return parts.join(".");
}
