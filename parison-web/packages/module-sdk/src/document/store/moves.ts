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
 * Elements that moved from one keyed array into another before a three-way merge, such as a layer dragged into a
 * group: the merge follows them, so the element is merged once, where it went, with every side's changes.
 *
 * @remarks
 * Internal to the SDK. The merge matches keyed elements array by array; an element one side took out of one array and
 * put into another would otherwise be merged twice, as a removal in the first and an addition in the second, and come
 * out twice (once with the other side's edits where it was, once unedited where it went), or a deletion by the other
 * side would be lost in silence. Before the merge, each side's and the base's copy of such an element is put where the
 * side that moved it put it; then the merge sees one element in one array.
 *
 * Only elements of arrays the default rule matches by `id` count, whose id names exactly one element in each version,
 * and none of lists that number their elements each on their own, which one id in two lists of one name shows.
 * An element both sides added to different arrays is followed only by a string id: a number may have been taken by two
 * people for two elements at once.
 * An array is named by its owner: the keyed element that holds it, with the property's name, or its path from the
 * root when no keyed element holds it, so a move of the owner does not count as a move of what it holds. When both
 * sides moved an element to different arrays, the preferred side's place wins and the other side's array is reported
 * as an `order` conflict.
 *
 * @packageDocumentation
 */

import type { JsonPathSegment } from "../../contracts/document.ts";
import { isJsonObject } from "./diff.ts";

/** Where a keyed element is: the name of its array, its index, its predecessor's id and the element. */
export interface Spot {
  /** The name of the array: `id:<owner>/<property>`, or `path:<path>` without a keyed owner. */
  readonly array: string;
  /** The path of the array, for a conflict's place. */
  readonly path: readonly JsonPathSegment[];
  /** The element's id. */
  readonly id: string | number;
  /** The id of the element right before it, or `null` at the start. */
  readonly after: string | number | null;
  /** The element. */
  readonly element: Readonly<Record<string, unknown>>;
}

/** The place an element moved to that the merge followed, with the array the other side lost. */
export interface FollowedMove {
  /** The path of the array the preferred side put the element in. */
  readonly path: readonly JsonPathSegment[];
  /** The side whose place won. */
  readonly winner: "mine" | "theirs";
}

/**
 * Tells whether an array is one the default rule matches by `id`.
 *
 * @param list - the array
 * @returns `true` when every element is an object with a string or number `id`
 */
function keyedById(list: readonly unknown[]): boolean {
  return list.length > 0 && list.every((element) => isJsonObject(element) && (typeof element["id"] === "string" || typeof element["id"] === "number"));
}

/**
 * Returns the name a list has in every element that owns one, such as `steps` for the steps of each object.
 *
 * @param array - the name of an array, as {@link Spot.array} gives it
 * @returns the property the array is held in, or the name itself for an array held by no keyed element
 */
function listName(array: string): string {
  return array.startsWith("id:") ? array.slice(array.lastIndexOf("/") + 1) : array;
}

/**
 * Finds every element of a keyed array in a content, the ids that occur more than once, and the lists whose ids
 * repeat from one owner's list to another's.
 *
 * @remarks
 * Lists that number their elements each on their own, such as the steps of every object counting from 1, show that by
 * one id in two such lists. An id there names no single element of the content, so an element of them is never
 * followed from one list into another.
 *
 * @param content - the content
 * @returns the elements by id, the repeated ids, and the names of the lists that number on their own ({@link listName})
 */
export function spotsOf(content: unknown): { readonly spots: Map<string | number, Spot>; readonly repeated: Set<string | number>; readonly ownNumbers: Set<string> } {
  const spots = new Map<string | number, Spot>();
  const repeated = new Set<string | number>();
  const ownNumbers = new Set<string>();
  const walk = (value: unknown, path: JsonPathSegment[], owner: string | number | null): void => {
    if (Array.isArray(value)) {
      const keyed = keyedById(value);
      const property = path.at(-1);
      const array = owner !== null && typeof property === "string" ? `id:${JSON.stringify(owner)}/${property}` : `path:${JSON.stringify(path)}`;
      value.forEach((element: unknown, index) => {
        if (keyed && isJsonObject(element)) {
          const id = element["id"] as string | number;
          const known = spots.get(id);
          if (known !== undefined) {
            repeated.add(id);
            if (known.array !== array && listName(known.array) === listName(array)) {
              ownNumbers.add(listName(array));
            }
          }
          const before = index === 0 ? null : ((value[index - 1] as Readonly<Record<string, unknown>>)["id"] as string | number);
          spots.set(id, { array, path: [...path], id, after: before, element });
          walk(element, [...path, { id }], id);
        } else {
          walk(element, [...path, index], null);
        }
      });
      return;
    }
    if (isJsonObject(value)) {
      for (const key of Object.keys(value)) {
        walk(value[key], [...path, key], owner);
      }
    }
  };
  walk(content, [], null);
  return { spots, repeated, ownNumbers };
}

/**
 * Returns a content with one keyed element taken out of wherever it is and put into an array, right after an element
 * or first.
 *
 * @param content - the content
 * @param id - the element's id
 * @param array - the name of the target array
 * @param after - the id to put it after, or `null` for the start
 * @returns the new content, or `null` when the target array is not in the content
 */
function relocate(content: unknown, id: string | number, array: string, after: string | number | null): unknown {
  // The element as it stands in this content now, with whatever moved inside it already.
  const element = spotsOf(content).spots.get(id)?.element;
  if (element === undefined) {
    return null;
  }
  let placed = false;
  const walk = (value: unknown, path: JsonPathSegment[], owner: string | number | null): unknown => {
    if (Array.isArray(value)) {
      const keyed = value.length === 0 || keyedById(value);
      const property = path.at(-1);
      const name = owner !== null && typeof property === "string" ? `id:${JSON.stringify(owner)}/${property}` : `path:${JSON.stringify(path)}`;
      let list: unknown[] = value.filter((each: unknown) => !(keyed && isJsonObject(each) && each["id"] === id));
      list = list.map((each, index) => (keyed && isJsonObject(each) ? walk(each, [...path, { id: each["id"] as string | number }], each["id"] as string | number) : walk(each, [...path, index], null)));
      if (name === array && keyed && !placed) {
        placed = true;
        const at = after === null ? 0 : list.findIndex((each) => isJsonObject(each) && each["id"] === after) + 1;
        list = [...list.slice(0, at), element, ...list.slice(at)];
      }
      return list.length === value.length && list.every((each, index) => each === value[index]) ? value : list;
    }
    if (isJsonObject(value)) {
      let changed = false;
      const copy: Record<string, unknown> = {};
      for (const key of Object.keys(value)) {
        const next = walk(value[key], [...path, key], owner);
        changed ||= next !== value[key];
        Object.defineProperty(copy, key, { value: next, enumerable: true, writable: true, configurable: true });
      }
      return changed ? copy : value;
    }
    return value;
  };
  const result = walk(content, [], null);
  return placed ? result : null;
}

/** How deep {@link graft} goes into owners only the moving side has. */
const GRAFT_DEPTH = 64;

/**
 * Makes sure a content has an array the moving side has: the array's keyed owner is put in, from the moving side,
 * with that array empty, at its place there, its own array grafted on first; an owner that is there gets the array.
 *
 * @param content - the content
 * @param array - the name of the array
 * @param mover - the moving side's content
 * @param depth - how deep the grafting is
 * @returns the content with the array, or `null` when it cannot be made
 */
function graft(content: unknown, array: string, mover: unknown, depth: number): unknown {
  const present = spotsOf(content);
  const named = (value: unknown): boolean => {
    let found = false;
    const walk = (node: unknown, path: JsonPathSegment[], owner: string | number | null): void => {
      if (found) {
        return;
      }
      if (Array.isArray(node)) {
        const property = path.at(-1);
        const name = owner !== null && typeof property === "string" ? `id:${JSON.stringify(owner)}/${property}` : `path:${JSON.stringify(path)}`;
        found = name === array;
        node.forEach((element: unknown, index) => {
          if (isJsonObject(element) && (typeof element["id"] === "string" || typeof element["id"] === "number")) {
            walk(element, [...path, { id: element["id"] }], element["id"]);
          } else {
            walk(element, [...path, index], null);
          }
        });
        return;
      }
      if (isJsonObject(node)) {
        for (const key of Object.keys(node)) {
          walk(node[key], [...path, key], owner);
        }
      }
    };
    walk(value, [], null);
    return found;
  };
  if (named(content)) {
    return content;
  }
  const match = /^id:(.*)\/([^/]*)$/u.exec(array);
  if (match === null || depth > GRAFT_DEPTH) {
    return null;
  }
  const ownerId = JSON.parse(match[1] as string) as string | number;
  const property = match[2] as string;
  const owner = spotsOf(mover).spots.get(ownerId);
  if (owner === undefined) {
    return null;
  }
  if (present.spots.has(ownerId)) {
    // The owner is there without the array: it gets an empty one.
    const there = present.spots.get(ownerId) as Spot;
    const withArray = { ...there.element, [property]: [] };
    return replaceElement(content, ownerId, withArray);
  }
  const outer = graft(content, owner.array, mover, depth + 1);
  if (outer === null) {
    return null;
  }
  const shell = { ...owner.element, [property]: [] };
  return insertElement(outer, shell, owner.array, owner.after);
}

/**
 * Returns a content with one keyed element replaced.
 *
 * @param content - the content
 * @param id - the element's id
 * @param element - the new element
 * @returns the new content
 */
function replaceElement(content: unknown, id: string | number, element: unknown): unknown {
  if (Array.isArray(content)) {
    return content.map((each: unknown) => (isJsonObject(each) && each["id"] === id ? element : replaceElement(each, id, element)));
  }
  if (isJsonObject(content)) {
    const copy: Record<string, unknown> = {};
    for (const key of Object.keys(content)) {
      Object.defineProperty(copy, key, { value: replaceElement(content[key], id, element), enumerable: true, writable: true, configurable: true });
    }
    return copy;
  }
  return content;
}

/**
 * Returns a content with an element put into a named array, after an element or first.
 *
 * @param content - the content
 * @param element - the element
 * @param array - the name of the array
 * @param after - the id to put it after, or `null`
 * @returns the new content, or `null` when the array is not there
 */
function insertElement(content: unknown, element: unknown, array: string, after: string | number | null): unknown {
  let placed = false;
  const walk = (value: unknown, path: JsonPathSegment[], owner: string | number | null): unknown => {
    if (Array.isArray(value)) {
      const property = path.at(-1);
      const name = owner !== null && typeof property === "string" ? `id:${JSON.stringify(owner)}/${property}` : `path:${JSON.stringify(path)}`;
      let list = value.map((each: unknown, index) =>
        isJsonObject(each) && (typeof each["id"] === "string" || typeof each["id"] === "number") ? walk(each, [...path, { id: each["id"] }], each["id"]) : walk(each, [...path, index], null),
      );
      if (name === array && !placed) {
        placed = true;
        const at = after === null ? 0 : list.findIndex((each) => isJsonObject(each) && each["id"] === after) + 1;
        list = [...list.slice(0, at), element, ...list.slice(at)];
      }
      return list;
    }
    if (isJsonObject(value)) {
      const copy: Record<string, unknown> = {};
      for (const key of Object.keys(value)) {
        Object.defineProperty(copy, key, { value: walk(value[key], [...path, key], owner), enumerable: true, writable: true, configurable: true });
      }
      return copy;
    }
    return value;
  };
  const result = walk(content, [], null);
  return placed ? result : null;
}

/**
 * Tells whether an element holds the owner of an array, so that the element cannot be put into that array.
 *
 * @param content - the content
 * @param id - the element's id
 * @param array - the name of the array
 * @returns `true` when the array belongs to the element or to one inside it
 */
function holdsOwner(content: unknown, id: string | number, array: string): boolean {
  const owner = /^id:(.*)\/[^/]*$/u.exec(array);
  const element = owner === null ? undefined : spotsOf(content).spots.get(id)?.element;
  return owner !== null && element !== undefined && spotsOf([element]).spots.has(JSON.parse(owner[1] as string) as string | number);
}

/**
 * Puts every element one side moved into another array where that side put it, in the base and on the other side,
 * before a three-way merge.
 *
 * @remarks
 * Ids must name one element in the whole content, not one per owner's list. Lists that number on their own are
 * recognized only where one version shows a number in two of them ({@link spotsOf}). Where no version does, such as
 * when one side removes step 5 of one object and adds a new step 5 to another, the two count as one element moved,
 * and the other side's edit of the first lands on the second. No content of Parison's own has such lists today; a
 * module that stores per-owner numbers in parts should give its elements ids unique in the part.
 *
 * @param base - the base
 * @param mine - the local side
 * @param theirs - the other side
 * @param prefer - the side whose place wins when both moved an element to different arrays
 * @returns the three contents to merge, and the moves both sides made differently
 */
export function followMoves(base: unknown, mine: unknown, theirs: unknown, prefer: "mine" | "theirs"): { readonly base: unknown; readonly mine: unknown; readonly theirs: unknown; readonly clashes: readonly FollowedMove[] } {
  const inBase = spotsOf(base);
  const inMine = spotsOf(mine);
  const inTheirs = spotsOf(theirs);
  const clashes: FollowedMove[] = [];
  // An id of lists that number on their own names an element only within its list.
  const isLocal = (...spots: readonly (Spot | undefined)[]): boolean =>
    spots.some((spot) => spot !== undefined && [inBase, inMine, inTheirs].some(({ ownNumbers }) => ownNumbers.has(listName(spot.array))));
  let next = { base, mine, theirs };
  // An element that moves into one it holds, after that one moved out of it, has to wait until that move is followed.
  const waiting = [...inBase.spots];
  let passed = 0;
  while (waiting.length > 0) {
    const [id, was] = waiting.shift() as [string | number, Spot];
    if (inBase.repeated.has(id) || inMine.repeated.has(id) || inTheirs.repeated.has(id)) {
      continue;
    }
    const m = inMine.spots.get(id);
    const t = inTheirs.spots.get(id);
    if (isLocal(was, m, t)) {
      continue;
    }
    const mineMoved = m !== undefined && m.array !== was.array;
    const theirsMoved = t !== undefined && t.array !== was.array;
    if (!mineMoved && !theirsMoved) {
      continue;
    }
    let target: Spot;
    if (mineMoved && theirsMoved && t.array !== m.array) {
      target = prefer === "mine" ? m : t;
      clashes.push({ path: target.path, winner: prefer });
    } else {
      target = (mineMoved ? m : t) as Spot;
    }
    if (passed < waiting.length && [next.base, next.mine, next.theirs].some((content) => holdsOwner(content, id, target.array))) {
      waiting.push([id, was]);
      passed++;
      continue;
    }
    passed = 0;
    const mover = target === m ? next.mine : next.theirs;
    // An array only the moving side has, such as one of a group it just made, is grafted onto every other version
    // first, its owner as the moving side has it, so the owner itself counts as unchanged there.
    const withArray = (content: unknown): unknown => graft(content, target.array, mover, 0) ?? content;
    const move = (content: unknown, spot: Spot | undefined): unknown => {
      const grafted = withArray(content);
      if (spot === undefined || spot.array === target.array) {
        return grafted;
      }
      return relocate(grafted, id, target.array, target.after) ?? content;
    };
    next = { base: move(next.base, was), mine: move(next.mine, m), theirs: move(next.theirs, t) };
  }
  // An element both sides have and the base does not, in different arrays: one side's save of it reached the other
  // before that side moved it on (a save whose answer was lost does that). The preferred side's place wins, reported.
  // A number is no such id: numbers are counted out, by each list or by the document, so two people who added an
  // element at once may have taken the same number for two elements, and following one onto the other loses one.
  for (const [id, m] of inMine.spots) {
    const t = inTheirs.spots.get(id);
    if (typeof id === "number" || inBase.spots.has(id) || t === undefined || t.array === m.array || inMine.repeated.has(id) || inTheirs.repeated.has(id) || isLocal(m, t)) {
      continue;
    }
    const target = prefer === "mine" ? m : t;
    const mover = prefer === "mine" ? next.mine : next.theirs;
    const other = prefer === "mine" ? next.theirs : next.mine;
    const grafted = graft(other, target.array, mover, 0);
    const moved = grafted === null ? null : relocate(grafted, id, target.array, target.after);
    if (moved !== null) {
      const base = graft(next.base, target.array, mover, 0) ?? next.base;
      next = prefer === "mine" ? { ...next, base, theirs: moved } : { ...next, base, mine: moved };
      clashes.push({ path: target.path, winner: prefer });
    }
  }
  return { ...next, clashes };
}
