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
 * Stable keys for the rows of a condition, so a row keeps what is typed in it while other rows move or go, whoever
 * moves or removes them.
 *
 * @packageDocumentation
 */

import type { ConditionJson } from "../api.ts";
import { isGroup, isTerm, partsOf, sameCondition, type ConditionPath } from "../model/condition.ts";

/** How many removed parts an editor remembers, to know one that an undo brings back. */
const REMEMBERED = 50;

/** The keys given so far. They belong to the conditions, not to an editor, so a row is the same when its page opens again. */
const keys = new WeakMap<ConditionJson, string>();

/** The number of the last key. */
let counter = 0;

/**
 * Returns the key of a part, giving it a new one the first time.
 *
 * @param node - the part
 * @returns the key
 */
export function keyOf(node: ConditionJson): string {
  let key = keys.get(node);
  if (key === undefined) {
    counter += 1;
    key = `row-${String(counter)}`;
    keys.set(node, key);
  }
  return key;
}

/**
 * Gives a part the key of the one it replaces, unless it has one.
 *
 * @param from - the old part
 * @param to - the new part
 */
function pass(from: ConditionJson, to: ConditionJson): void {
  if (from !== to && !keys.has(to)) {
    keys.set(to, keyOf(from));
  }
}

/**
 * Carries the keys along the path of an edit to the parts that replaced them; parts the edit did not touch keep their
 * objects and so their keys.
 *
 * @param before - the condition before the edit
 * @param after - the condition after it
 * @param path - the place that was edited
 */
export function carryKeys(before: ConditionJson, after: ConditionJson, path: ConditionPath): void {
  let from: ConditionJson | undefined = before;
  let to: ConditionJson | undefined = after;
  pass(from, to);
  for (const step of path) {
    if (step === "not") {
      from = "not" in from ? from.not : undefined;
      to = "not" in to ? to.not : undefined;
    } else {
      from = isGroup(from) ? partsOf(from)[step] : undefined;
      to = isGroup(to) ? partsOf(to)[step] : undefined;
    }
    if (from === undefined || to === undefined) {
      return;
    }
    pass(from, to);
  }
}

/**
 * Tells what a part asks, whatever it answers: the test's id, or that it is a group.
 *
 * @param part - the part
 * @returns the kind
 */
function kindOf(part: ConditionJson): string {
  return "not" in part ? kindOf(part.not) : isTerm(part) ? part.term : "group";
}

/**
 * Finds out which parts of a condition that arrived are the parts it had before, and gives them their keys.
 *
 * @remarks
 * A condition's parts carry no id. An equal part is the same part, wherever it is now. Of the others, the parts of one
 * kind are the old ones in their order when there are as many as before. With another number nobody can tell which one
 * went, so all of them count as removed: text typed in one is then asked about, never put into another.
 *
 * @param before - the condition before
 * @param after - the condition that arrived
 * @param removed - the parts that went, newest last; takes the ones that go now
 */
export function matchKeys(before: ConditionJson, after: ConditionJson, removed: ConditionJson[]): void {
  pass(before, after);
  if ("not" in before && "not" in after) {
    matchKeys(before.not, after.not, removed);
    return;
  }
  if (!isGroup(before) || !isGroup(after)) {
    return;
  }
  const old = [...partsOf(before)];
  const pairs: (readonly [ConditionJson, ConditionJson])[] = [];
  // Takes the partner of each part out of the old ones, and returns the parts that have none.
  const pair = (parts: readonly ConditionJson[], from: ConditionJson[], same: (each: ConditionJson, part: ConditionJson) => boolean): readonly ConditionJson[] =>
    parts.filter((part) => {
      const at = from.findLastIndex((each) => same(each, part));
      if (at >= 0) pairs.push([from.splice(at, 1)[0] as ConditionJson, part]);
      return at < 0;
    });
  const sameKey = (each: ConditionJson, part: ConditionJson): boolean => keys.has(each) && keys.get(each) === keys.get(part);
  let arrived = pair(partsOf(after), old, sameKey);
  arrived = pair([...arrived].reverse(), old, sameCondition).toReversed();
  for (const kind of new Set(old.map(kindOf))) {
    const left = old.filter((part) => kindOf(part) === kind);
    const now = arrived.filter((part) => kindOf(part) === kind);
    if (left.length === now.length) {
      left.forEach((part, at) => pairs.push([part, now[at] as ConditionJson]));
      arrived = arrived.filter((part) => !now.includes(part));
    } else {
      removed.push(...left);
    }
  }
  // A part that an undo brings back is the one that went.
  pair(pair(arrived, removed, sameKey), removed, sameCondition);
  removed.splice(0, removed.length - REMEMBERED);
  for (const [from, to] of pairs) {
    matchKeys(from, to, removed);
  }
}
