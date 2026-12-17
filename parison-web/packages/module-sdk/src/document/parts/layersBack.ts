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
 * Brings layers back into a head after the server refused to drop them, one by one and in place, so that every other
 * change of the head stays as it is.
 *
 * @remarks
 * Internal to the SDK; the parts store calls it when a save is refused because documents still use a layer's objects.
 *
 * Everything works on the tree as it lies in JSON: an element is an object with an `id` in a list, at any depth, so
 * a layer in a group in a group is found like one at the top, whatever the lists are called.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../../contracts/document.ts";
import { deepEqual, elementKeys, hasKey, isJsonObject, valueAt, withValueAt, type JsonObject } from "../store/diff.ts";
import { placeIn } from "../store/merge.ts";

/**
 * What the person made of an element before they removed it, where that differs from what is stored.
 */
export interface RemovedElement {
  /** The element's id. */
  readonly id: string | number;
  /** The stored element the person's changes started from. */
  readonly base: unknown;
  /** The element as it was when the person removed it. */
  readonly mine: unknown;
}

/**
 * An element that came back.
 */
export interface ElementBack {
  /** The element's id. */
  readonly id: string | number;
  /** The element as it is in the head again. */
  readonly content: unknown;
}

/**
 * Finds the elements of a tree: the objects with an `id` in keyed lists, at any depth.
 *
 * @param root - the tree
 * @returns the path of each element by its id, in document order, an element before what it holds
 */
export function elementPaths(root: unknown): Map<string | number, JsonPath> {
  const found = new Map<string | number, JsonPath>();
  const walk = (value: unknown, path: JsonPath): void => {
    if (Array.isArray(value)) {
      if (value.length === 0 || !hasKey(value, "id")) {
        return;
      }
      for (const element of value as JsonObject[]) {
        const id = element["id"] as string | number;
        const at = [...path, { id }];
        if (!found.has(id)) {
          found.set(id, at);
        }
        walk(element, at);
      }
    } else if (isJsonObject(value)) {
      for (const [key, inner] of Object.entries(value)) {
        if (typeof inner === "object" && inner !== null) {
          walk(inner, [...path, key]);
        }
      }
    }
  };
  walk(root, []);
  return found;
}

/**
 * Notes what an edit removed, so that an element the server does not let go comes back with what the person had made
 * of it. An element the stored tree lacks is noted as well: a save on its way may carry it.
 *
 * @param known - what earlier edits removed, by id; changed in place
 * @param base - the stored tree
 * @param before - the tree before the edit
 * @param after - the tree after the edit
 */
export function noteRemoved(known: Map<string | number, RemovedElement>, base: unknown, before: unknown, after: unknown): void {
  const was = elementPaths(before);
  const is = elementPaths(after);
  let stored: Map<string | number, JsonPath> | null = null;
  for (const [id, path] of was) {
    if (is.has(id)) {
      continue;
    }
    stored ??= elementPaths(base);
    const at = stored.get(id);
    const mine = valueAt(before, path);
    const original = at === undefined ? undefined : valueAt(base, at);
    if (deepEqual(original, mine)) {
      known.delete(id);
    } else {
      known.set(id, { id, base: original, mine });
    }
  }
}

/**
 * Brings removed elements back into a tree from its stored version.
 *
 * @remarks
 * Each element that the tree lacks and the stored version has goes back where it was: into the element that held it,
 * among its former neighbors as {@link placeIn} finds the place. It comes with what the person had changed in it
 * before, merged over the stored element, and with everything it held except what lives elsewhere in the tree by now.
 * Where the element that held it is gone as well, that one comes back with its own settings and nothing else in it.
 * Nothing else of the tree changes, and an element that is there already stays as it is.
 *
 * @param base - the stored tree
 * @param mine - the tree
 * @param ids - the elements to bring back
 * @param removed - what the person had made of removed elements, by id
 * @param mergeElement - merges the person's changes of one element over the stored one
 * @returns the tree, and the elements that came back, in the order of the stored tree
 */
export function bringBack(
  base: unknown,
  mine: unknown,
  ids: readonly (string | number)[],
  removed: ReadonlyMap<string | number, RemovedElement>,
  mergeElement: (base: unknown, mine: unknown, stored: unknown) => unknown,
): { readonly value: unknown; readonly back: readonly ElementBack[] } {
  const stored = elementPaths(base);
  const wanted = new Set(ids);
  const lists = listsOf([...stored].flatMap(([id, path]) => (wanted.has(id) ? [path] : [])));
  const before = treePaths(mine, lists);
  let value = mine;
  for (const [id, path] of stored) {
    const present = treePaths(value, lists);
    if (!wanted.has(id) || present.has(id)) {
      continue;
    }
    // The elements on the way from the top to this one, each with its place in the stored tree.
    const chain = path.flatMap((segment, index) => (typeof segment === "object" ? [{ id: segment.id, end: index + 1 }] : []));
    let next = value;
    let from = chain.length - 1;
    while (from > 0 && !present.has((chain[from - 1] as (typeof chain)[number]).id)) {
      from--;
    }
    const holder = from === 0 ? null : (chain[from - 1] as (typeof chain)[number]);
    let at: JsonPath = holder === null ? [] : (present.get(holder.id) as JsonPath);
    let start = holder === null ? 0 : holder.end;
    for (let index = from; index < chain.length; index++) {
      const link = chain[index] as (typeof chain)[number];
      const list = path.slice(start, link.end - 1);
      const order = valueAt(base, path.slice(0, link.end - 1)) as readonly JsonObject[];
      const original = valueAt(base, path.slice(0, link.end));
      const memo = removed.get(link.id);
      let element = memo === undefined ? original : mergeElement(memo.base, memo.mine, original);
      if (index < chain.length - 1) {
        const inner = path.slice(link.end, (chain[index + 1] as (typeof chain)[number]).end - 1);
        element = withValueAt(element, inner, []);
      }
      element = without(element, lists, present);
      const siblings = keyedList(valueAt(next, [...at, ...list])) ?? [];
      const place = placeIn(elementKeys(siblings), elementKeys(order), JSON.stringify(link.id));
      next = withValueAt(next, [...at, ...list], [...siblings.slice(0, place), element, ...siblings.slice(place)]);
      at = [...at, ...list, { id: link.id }];
      start = link.end;
    }
    value = next;
  }
  const now = treePaths(value, lists);
  const back = [...stored.keys()].filter((id) => wanted.has(id) && !before.has(id) && now.has(id));
  return { value, back: back.map((id) => ({ id, content: valueAt(value, now.get(id) as JsonPath) })) };
}

/**
 * Returns a tree with one place as another version of the tree has it.
 *
 * @remarks
 * For an element of a keyed list the place is the element itself, wherever it lies: one that was moved goes back to
 * its place in the other version and takes along what it holds, and one that is missing is added there again. So
 * taking back one end of a move never leaves the tree without the element. Elements of two lists that share an id,
 * such as steps counted from 1 in every object, stay apart.
 *
 * @param source - the version that has the place as it should be
 * @param target - the tree
 * @param path - the place
 * @param mergeElement - merges the changes of one element over another version of it
 * @returns the tree with the place as in the source
 */
export function placeAsIn(
  source: unknown,
  target: unknown,
  path: JsonPath,
  mergeElement: (base: unknown, mine: unknown, stored: unknown) => unknown,
): unknown {
  const last = path.at(-1);
  if (last === undefined) {
    return source;
  }
  if (typeof last !== "object" || (last.key ?? "id") !== "id") {
    return withValueAt(target, path, valueAt(source, path));
  }
  const lists = listsOf([path]);
  const pathIn = (tree: unknown): JsonPath | undefined => (valueAt(tree, path) === undefined ? treePaths(tree, lists).get(last.id) : path);
  const wanted = pathIn(source);
  const there = pathIn(target);
  if (wanted === undefined || (there !== undefined && JSON.stringify(there) === JSON.stringify(wanted))) {
    return withValueAt(target, path, valueAt(source, path));
  }
  if (there !== undefined && (valueAt(source, there) !== undefined || valueAt(target, wanted) !== undefined)) {
    // One version has both places: two elements of two lists share the id, and neither is the other one moved.
    const list = path.slice(0, -1);
    const siblings = keyedList(valueAt(target, list));
    const element = valueAt(source, path);
    if (element === undefined || siblings === null) {
      return withValueAt(target, path, element);
    }
    const place = placeIn(elementKeys(siblings), elementKeys(valueAt(source, list) as readonly JsonObject[]), JSON.stringify(last.id));
    return withValueAt(target, list, [...siblings.slice(0, place), element, ...siblings.slice(place)]);
  }
  const removed = new Map<string | number, RemovedElement>();
  let rest = target;
  if (there !== undefined) {
    removed.set(last.id, { id: last.id, base: valueAt(source, wanted), mine: valueAt(target, there) });
    rest = withValueAt(target, there, undefined);
  }
  return bringBack(source, rest, [last.id], removed, mergeElement).value;
}

/**
 * Returns an element as it can stand at a place of a tree: without what it held that lives outside that place by now,
 * or the tree would hold it twice.
 *
 * @param element - the element
 * @param tree - the tree
 * @param place - where the element goes
 * @returns the element, the same object when nothing in it lives elsewhere
 */
export function withoutElsewhere(element: unknown, tree: unknown, place: JsonPath): unknown {
  const lists = listsOf([place, ...elementPaths(element).values()]);
  return without(element, lists, treePaths(withValueAt(tree, place, undefined), lists));
}

/**
 * Lists where the elements on some paths lie: the lists that make up the tree those elements belong to.
 *
 * @param paths - the paths of elements
 * @returns each list's path from the top or from the element that holds it, each once
 */
function listsOf(paths: readonly JsonPath[]): JsonPath[] {
  const lists = new Map<string, JsonPath>();
  for (const path of paths) {
    let start = 0;
    path.forEach((segment, index) => {
      if (typeof segment === "object") {
        const list = path.slice(start, index);
        lists.set(JSON.stringify(list), list);
        start = index + 1;
      }
    });
  }
  return [...lists.values()];
}

/**
 * Finds the elements of a tree that lie in the given lists, whatever else in it has an `id`.
 *
 * @param root - the tree
 * @param lists - the paths of the lists, each from the top or from the element that holds the list
 * @returns the path of each element by its id
 */
function treePaths(root: unknown, lists: readonly JsonPath[]): Map<string | number, JsonPath> {
  const found = new Map<string | number, JsonPath>();
  const walk = (holder: unknown, at: JsonPath): void => {
    for (const list of lists) {
      for (const element of keyedList(valueAt(holder, list)) ?? []) {
        const id = element["id"] as string | number;
        const path = [...at, ...list, { id }];
        if (!found.has(id)) {
          found.set(id, path);
          walk(element, path);
        }
      }
    }
  };
  walk(root, []);
  return found;
}

/**
 * Reads a list of elements with ids.
 *
 * @param value - the value where the list should be
 * @returns the list, or `null` when there is none or its elements have no ids
 */
function keyedList(value: unknown): readonly JsonObject[] | null {
  return Array.isArray(value) && (value.length === 0 || hasKey(value, "id")) ? (value as readonly JsonObject[]) : null;
}

/**
 * Returns an element without the elements of the tree inside it that live somewhere else already.
 *
 * @param element - the element
 * @param lists - the paths of the lists that make the tree
 * @param elsewhere - the ids that are taken
 * @returns the element, the same object when nothing in it is taken
 */
function without(element: unknown, lists: readonly JsonPath[], elsewhere: ReadonlyMap<string | number, JsonPath>): unknown {
  let result = element;
  for (const list of lists) {
    const inner = keyedList(valueAt(element, list));
    if (inner === null) {
      continue;
    }
    const kept = inner.filter((each) => !elsewhere.has(each["id"] as string | number)).map((each) => without(each, lists, elsewhere));
    if (kept.length !== inner.length || kept.some((each, index) => each !== inner[index])) {
      result = withValueAt(result, list, kept);
    }
  }
  return result;
}
