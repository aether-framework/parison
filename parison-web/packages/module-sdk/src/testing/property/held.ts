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
 * What a document store does with the conflicts of a merge, as far as it is arithmetic on content: which value it
 * holds for the person, and what "keep mine" writes.
 *
 * @remarks
 * Test support, not part of the SDK's API. This is the one place where the property tests depend on how the store
 * reads a merge's result; a change of that reading is a change here and nowhere else. The store keeps the functions
 * it uses for this to itself, so they are written out again: a conflict's values are read with `valueAt` at the
 * conflict's path (the person's from their content, the other from the merged content), or at the array on the way
 * in which a key repeats, "keep mine" writes the person's value at that path, adding or removing the element of a
 * keyed array where the path ends in one (an element it adds goes among its neighbors in the person's version of
 * the array, placed as the merge places an element only one side has), and for
 * a conflict about order it sorts the merged array into the person's order. A conflict about the order of a set,
 * which the merge reports as `order` without a key, is read here as the merge means it: the elements are their own
 * keys and only their order is decided. For two different elements both sides added under one key to an array that
 * can renumber (`added`), "keep mine" puts the person's element beside the other one under a new key and replaces
 * nothing.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../../contracts/document.ts";
import { deepEqual, isJsonObject, ownValue, samePath, valueAt, withValueAt } from "../../document/store/diff.ts";
import { placeIn, type MatchArray, type MergeConflict } from "../../document/store/merge.ts";
import { testMatchArray } from "./json.ts";

/**
 * Gives an element a key that is not in use, as a document type's `renumber` does.
 */
export type Renumber = (element: unknown, taken: ReadonlySet<unknown>) => unknown;

/**
 * A conflict with the values a store holds for it.
 */
export interface Held {
  /** The place. */
  readonly path: JsonPath;
  /** The person's value, `undefined` when they removed the place; for an order conflict, their array. */
  readonly mine: unknown;
  /** What the merged content holds at the place, `undefined` when it is removed. */
  readonly theirs: unknown;
  /** What the place held in the base, `undefined` when it did not exist. */
  readonly origin: unknown;
  /** For a conflict about order only: the property that keys the array's elements, or `null` for a set. */
  readonly order?: string | null;
  /**
   * Set for two different elements both sides added under one key to an array that can renumber: keeping mine then
   * keeps both, mine under a key of its own.
   */
  readonly added?: true;
  /**
   * For a place that is an element of a keyed array: the keys of the person's version of that array, in order, so an
   * element "keep mine" brings back goes among the person's neighbors.
   */
  readonly neighbors?: readonly unknown[];
}

/**
 * Lists the keys of a keyed array or of a set in order.
 *
 * @param array - the array, or anything else
 * @param key - the key property, or `null` for a set, whose elements are their own keys
 * @returns the keys, empty for a value that is not an array
 */
function keysOf(array: unknown, key: string | null): unknown[] {
  if (!Array.isArray(array)) {
    return [];
  }
  return key === null ? [...(array as readonly unknown[])] : array.map((element: unknown) => (isJsonObject(element) ? ownValue(element, key) : undefined));
}

/**
 * Returns the key of one element.
 *
 * @param element - the element
 * @param key - the key property, or `null` for a set
 * @returns the key
 */
function keyOf(element: unknown, key: string | null): unknown {
  if (key === null) {
    return element;
  }
  return isJsonObject(element) ? ownValue(element, key) : undefined;
}

/**
 * Tells whether two keyed arrays, or two sets, have their common elements in the same order.
 *
 * @param left - one array
 * @param right - the other
 * @param key - the key property, or `null` for a set
 * @returns `true` when the keys both have come in the same order
 */
export function sameKeyOrder(left: unknown, right: unknown, key: string | null): boolean {
  const rightKeys = keysOf(right, key);
  const leftKeys = keysOf(left, key);
  const common = leftKeys.filter((each) => rightKeys.includes(each));
  return deepEqual(common, rightKeys.filter((each) => leftKeys.includes(each)));
}

/**
 * Puts the elements of a keyed array or of a set into the order of another version of it.
 *
 * @param content - the content
 * @param path - the place of the array
 * @param order - the version whose order to take
 * @param key - the key property, or `null` for a set
 * @returns the content with the array reordered; elements the order does not know come after the rest
 */
export function reorderAt(content: unknown, path: JsonPath, order: unknown, key: string | null): unknown {
  const array: unknown = valueAt(content, path);
  if (!Array.isArray(array)) {
    return content;
  }
  const wanted = keysOf(order, key);
  const rank = (element: unknown): number => {
    const at = wanted.indexOf(keyOf(element, key));
    return at < 0 ? wanted.length : at;
  };
  const sorted = array.map((element: unknown, index: number) => ({ element, index })).sort((left, right) => rank(left.element) - rank(right.element) || left.index - right.index);
  if (sorted.every((entry, index) => entry.index === index)) {
    return content;
  }
  return path.length === 0 ? sorted.map((entry) => entry.element) : withValueAt(content, path, sorted.map((entry) => entry.element));
}

/**
 * Returns a copy of content with one place set, adding or removing the element of a keyed array where the path ends
 * in one.
 *
 * @param content - the content
 * @param path - the place
 * @param value - the value, or `undefined` to remove the place
 * @param neighbors - for an element the array does not have: the keys of the version of the array it comes from, in
 *   order, so it goes among its neighbors there; it goes to the end when omitted
 * @returns the new content, or the content itself when the place cannot be reached
 */
export function putAt(content: unknown, path: JsonPath, value: unknown, neighbors?: readonly unknown[]): unknown {
  const last = path.at(-1);
  if (typeof last === "object") {
    const parentPath = path.slice(0, -1);
    const parent: unknown = valueAt(content, parentPath);
    if (Array.isArray(parent)) {
      const key = last.key ?? "id";
      const index = parent.findIndex((element: unknown) => isJsonObject(element) && ownValue(element, key) === last.id);
      if (index < 0 && value === undefined) {
        return content;
      }
      const place = index >= 0 || neighbors === undefined ? parent.length : placeIn(keysOf(parent, key), neighbors, last.id, { last: true });
      const next: unknown[] = value === undefined
        ? parent.filter((_element: unknown, at: number) => at !== index)
        : index < 0
          ? [...(parent as readonly unknown[]).slice(0, place), value, ...(parent as readonly unknown[]).slice(place)]
          : parent.map((element: unknown, at: number) => (at === index ? value : element));
      return withValueAt(content, parentPath, next);
    }
  }
  return withValueAt(content, path, value);
}

/**
 * Returns the place a store holds a merge's conflict at: the conflict's own path, or, where the path passes an
 * element whose key repeats in its array on any side, that array, since the key then names more than one element.
 *
 * @param conflict - the merge's conflict
 * @param base - the content both sides started from
 * @param mine - the person's content
 * @param merged - the merged content
 * @returns the place, and whether it is the conflict's own path
 */
export function heldPlace(conflict: MergeConflict, base: unknown, mine: unknown, merged: unknown): { readonly path: JsonPath; readonly own: boolean } {
  const repeated = conflict.path.findIndex((segment, at) => {
    if (typeof segment !== "object") {
      return false;
    }
    const key = segment.key ?? "id";
    return [mine, base, merged].some((content) => keysOf(valueAt(content, conflict.path.slice(0, at)), key).filter((each) => each === segment.id).length > 1);
  });
  return repeated >= 0 ? { path: conflict.path.slice(0, repeated), own: false } : { path: conflict.path, own: true };
}

/**
 * Returns the conflicts a store holds after a merge: every reported place whose value in the merged content is not
 * the person's, at the place {@link heldPlace} gives, once per place and value.
 *
 * @param base - the content both sides started from
 * @param mine - the person's content
 * @param merged - the merged content
 * @param conflicts - the conflicts the merge reported
 * @returns the held conflicts, in the merge's order
 */
export function holdAll(base: unknown, mine: unknown, merged: unknown, conflicts: readonly MergeConflict[]): Held[] {
  const held: Held[] = [];
  for (const conflict of conflicts) {
    const place = heldPlace(conflict, base, mine, merged);
    const own: unknown = valueAt(mine, place.path);
    const theirs: unknown = valueAt(merged, place.path);
    const order = place.own && conflict.kind === "order" ? (conflict.key ?? null) : undefined;
    if (order === undefined ? deepEqual(theirs, own) : sameKeyOrder(theirs, own, order)) {
      continue;
    }
    if (held.some((each) => samePath(each.path, place.path) && each.order === order && deepEqual(each.mine, own))) {
      continue;
    }
    const added = place.own && conflict.kind === "added" ? true : undefined;
    const last = place.path.at(-1);
    const neighbors = order === undefined && typeof last === "object" ? keysOf(valueAt(mine, place.path.slice(0, -1)), last.key ?? "id") : [];
    held.push({
      path: place.path,
      mine: own,
      theirs,
      origin: valueAt(base, place.path),
      ...(order === undefined ? {} : { order }),
      ...(added === undefined ? {} : { added }),
      ...(typeof last === "object" && neighbors.includes(last.id) ? { neighbors } : {}),
    });
  }
  return held;
}

/**
 * Puts the person's element beside the element at a place, under a new key from the `renumber` of the array's match.
 *
 * @param content - the content
 * @param held - the conflict, of two elements both sides added
 * @param matchArray - how the document's arrays are matched
 * @returns the content with both elements, the person's after the other; with the person's element under its own
 *   key at the end when the other is gone, and in place of the other when the array cannot renumber
 */
function addBeside(content: unknown, held: Held, matchArray: MatchArray): unknown {
  const parentPath = held.path.slice(0, -1);
  const parent: unknown = valueAt(content, parentPath);
  const last = held.path.at(-1);
  if (typeof last !== "object" || !Array.isArray(parent)) {
    return content;
  }
  const elements = parent as readonly unknown[];
  const match = matchArray(parentPath, { base: elements, mine: elements, theirs: elements });
  const renumber: Renumber | undefined = typeof match === "object" ? match.renumber : undefined;
  if (renumber === undefined) {
    return putAt(content, held.path, held.mine);
  }
  const key = last.key ?? "id";
  const taken = new Set(keysOf(elements, key));
  const at = elements.findIndex((element) => keyOf(element, key) === last.id);
  // The other element is gone meanwhile: the key is free, and the person's element takes it.
  if (at < 0) {
    return putAt(content, held.path, held.mine, held.neighbors);
  }
  const next = [...elements.slice(0, at + 1), renumber(held.mine, taken), ...elements.slice(at + 1)];
  return parentPath.length === 0 ? next : withValueAt(content, parentPath, next);
}

/**
 * Decides one conflict for the person: writes their value, or their order, into the content, or adds their element
 * beside the other one where both added one under the same key and the array can renumber.
 *
 * @param content - the content
 * @param held - the conflict
 * @param matchArray - how the document's arrays are matched, for the `renumber` of an array both sides added to
 * @returns the content with the person's side, or the content itself when the place cannot be reached
 */
export function keepMine(content: unknown, held: Held, matchArray: MatchArray = testMatchArray): unknown {
  if (held.added !== undefined) {
    return addBeside(content, held, matchArray);
  }
  return held.order === undefined ? putAt(content, held.path, held.mine, held.neighbors) : reorderAt(content, held.path, held.mine, held.order);
}

/**
 * Decides conflicts for the person one after the other, in the order given.
 *
 * @param content - the content
 * @param held - the conflicts
 * @returns the content with the person's side of each
 */
export function keepAll(content: unknown, held: readonly Held[]): unknown {
  return held.reduce((current, each) => keepMine(current, each), content);
}
