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
 * Comparing JSON documents: equality in canonical form and the places where two contents differ.
 *
 * @remarks
 * Document content is JSON: objects, arrays, strings, numbers, booleans and `null`. Both functions compare in the
 * canonical form, in which a property whose value is `undefined` counts as absent, so `{ note: undefined }` equals
 * `{}`. Neither looks into unchanged subtrees: two values that are the same object are equal without a walk. With
 * structural sharing, which every `change` produces, a comparison of a 5,000-entry table after one keystroke walks one
 * path and compares the other entries by identity only. Content that lost its identity, such as a fresh read from the
 * server, is compared deeply.
 *
 * Internal to the SDK.
 *
 * @packageDocumentation
 */

import type { JsonPath, JsonPathSegment } from "../../contracts/document.ts";

/**
 * A JSON object as the comparison sees it.
 */
export type JsonObject = { readonly [key: string]: unknown };

/**
 * The key properties the default rule matches array elements by, in the order it tries them.
 */
export const DEFAULT_ARRAY_KEYS: readonly string[] = Object.freeze(["id"]);

/**
 * Tells whether a value can key an array element: a string, or a finite number.
 *
 * @param value - the value
 * @returns `true` for a string or a finite number
 */
function isKeyValue(value: unknown): value is string | number {
  return typeof value === "string" || (typeof value === "number" && Number.isFinite(value));
}

/**
 * Returns the property every element of an array is keyed by under the default rule: the first of
 * {@link DEFAULT_ARRAY_KEYS} that every element is an object with, as a string or a finite number that no other
 * element has (see {@link hasKey}).
 *
 * @param array - the array
 * @returns the property, or `null` when the array is empty or not keyed
 */
export function defaultKeyOf(array: readonly unknown[]): string | null {
  return array.length === 0 ? null : (DEFAULT_ARRAY_KEYS.find((name) => hasKey(array, name)) ?? null);
}

/**
 * Tells whether a property keys the elements of an array: every element is an object with a key value there, and no
 * two elements have the same one.
 *
 * @remarks
 * A key that repeats, as it does for a moment while a view duplicates a row, names more than one element, so a place
 * written with it could be read as another element's. Such an array is therefore not keyed at all: comparing and
 * merging take it as one value, and an `{ id }` segment always names exactly one element. The string `"1"` and the
 * number `1` are different keys.
 *
 * @param array - the array
 * @param name - the property
 * @returns `true` when every element has a key value of its own
 */
export function hasKey(array: readonly unknown[], name: string): boolean {
  const seen = new Set<string | number>();
  for (const element of array) {
    const key = isJsonObject(element) ? ownValue(element, name) : undefined;
    if (!isKeyValue(key) || seen.has(key)) {
      return false;
    }
    seen.add(key);
  }
  return true;
}

/**
 * Returns the property the non-empty arrays of a place share as their default key.
 *
 * @param arrays - the arrays of the place, such as base, mine and theirs
 * @returns the property, or `null` when one of them is not keyed or they are keyed differently
 */
export function sharedKeyOf(arrays: readonly (readonly unknown[])[]): string | null {
  let shared: string | null = null;
  for (const array of arrays) {
    if (array.length === 0) {
      continue;
    }
    const name = defaultKeyOf(array);
    if (name === null || (shared !== null && name !== shared)) {
      return null;
    }
    shared = name;
  }
  return shared;
}

/**
 * Returns the path segment of the element with a key.
 *
 * @param key - the element's key from {@link elementKeys}
 * @param name - the key property
 * @returns `{ id }`, with `key` when the property is not `id`
 */
export function segmentOf(key: string, name: string): JsonPathSegment {
  const id = idOfKey(key);
  return name === "id" ? { id } : { id, key: name };
}

/**
 * How an array is merged and compared element by element.
 *
 * @remarks
 * - `empty`: no elements; compatible with every other kind.
 * - `id`: every element is an object keyed by a string or numeric `id` that no other element has (see
 *   {@link defaultKeyOf}); elements are matched by key.
 * - `set`: every element is a string, a number or a boolean, and no value repeats; elements are matched by value.
 * - `plain`: anything else, among it an array of objects in which an `id` repeats; the array is one value.
 */
export type ArrayKind = "empty" | "id" | "set" | "plain";

/**
 * Tells whether a value is a plain JSON object rather than an array, `null` or a primitive.
 *
 * @param value - the value
 * @returns `true` for an object that is not an array
 */
export function isJsonObject(value: unknown): value is JsonObject {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Returns an object's own property, never one it inherits.
 *
 * @remarks
 * JSON content can have keys named like the members of `Object.prototype`, such as `constructor`, `toString` or
 * `__proto__`; reading them with `object[key]` would find the inherited member where the content has none.
 *
 * @param object - the object
 * @param key - the property
 * @returns the own value, or `undefined` when the object has no own property of that name
 */
export function ownValue(object: JsonObject, key: string): unknown {
  return Object.hasOwn(object, key) ? object[key] : undefined;
}

/**
 * Sets a property of an object under construction as an own data property, also for the key `__proto__`, which a
 * plain assignment would turn into a change of the prototype.
 *
 * @param target - the object
 * @param key - the property
 * @param value - the value
 */
export function setOwnValue(target: Record<string, unknown>, key: string, value: unknown): void {
  if (key === "__proto__") {
    Object.defineProperty(target, key, { value, enumerable: true, writable: true, configurable: true });
  } else {
    target[key] = value;
  }
}

/**
 * Returns the matching key of every element of a keyed array: its key value as JSON text, so that the string `"1"`
 * and the number `1` are different keys.
 *
 * @param array - the array, keyed by `name` (see {@link hasKey})
 * @param name - the key property
 * @returns the keys, unique, in the array's order
 */
export function elementKeys(array: readonly JsonObject[], name: string = "id"): string[] {
  return array.map((element) => JSON.stringify(ownValue(element, name) ?? null));
}

/**
 * Returns the key value an element key of {@link elementKeys} stands for.
 *
 * @param key - the key
 * @returns the string or number
 */
export function idOfKey(key: string): string | number {
  return JSON.parse(key) as string | number;
}

/**
 * Classifies an array for matching its elements.
 *
 * @param array - the array
 * @returns the kind
 */
export function arrayKind(array: readonly unknown[]): ArrayKind {
  if (array.length === 0) {
    return "empty";
  }
  if (defaultKeyOf(array) !== null) {
    return "id";
  }
  if (isJsonObject(array[0])) {
    return "plain";
  }
  const values = new Set<unknown>();
  for (const element of array) {
    const type = typeof element;
    if ((type !== "string" && type !== "number" && type !== "boolean") || values.has(element)) {
      return "plain";
    }
    values.add(element);
  }
  return "set";
}

/**
 * Tells whether two JSON values are equal in canonical form.
 *
 * @remarks
 * Identical values are equal at once, at every level. Object properties are compared regardless of their order, and
 * a property set to `undefined` equals an absent one. Array elements are compared in order.
 *
 * @param left - one value
 * @param right - the other value
 * @returns `true` when both values are equal
 */
export function deepEqual(left: unknown, right: unknown): boolean {
  if (Object.is(left, right)) {
    return true;
  }
  if (Array.isArray(left)) {
    if (!Array.isArray(right) || left.length !== right.length) {
      return false;
    }
    for (let index = 0; index < left.length; index++) {
      if (!deepEqual(left[index], right[index])) {
        return false;
      }
    }
    return true;
  }
  if (isJsonObject(left)) {
    if (!isJsonObject(right)) {
      return false;
    }
    let leftCount = 0;
    for (const key of Object.keys(left)) {
      const value = left[key];
      if (value === undefined) {
        continue;
      }
      leftCount++;
      if (!deepEqual(value, ownValue(right, key))) {
        return false;
      }
    }
    let rightCount = 0;
    for (const key of Object.keys(right)) {
      if (right[key] !== undefined) {
        rightCount++;
      }
    }
    return leftCount === rightCount;
  }
  return false;
}

/**
 * Lists the places where two contents differ, from the root down.
 *
 * @remarks
 * Objects are compared per property and arrays of objects with ids of their own per id, so a place inside such an
 * array is named with an `{ id }` segment, which names exactly one element in both contents; every other array that
 * differs is one place, among them an array in which an id repeats on either side. A place that exists on one side only
 * is listed once, not with everything below it. Unchanged subtrees are skipped by identity before they are walked.
 *
 * @example
 * ```ts
 * diff({ title: "a", tags: ["x"] }, { title: "b", tags: ["x"] }); // [["title"]]
 * ```
 *
 * @param before - the earlier content
 * @param after - the later content
 * @returns the places that differ, in the order of the walk; empty when both are equal
 */
export function diff(before: unknown, after: unknown): JsonPath[] {
  const places: JsonPath[] = [];
  collect(before, after, [], places);
  return places;
}

/**
 * Walks two values and adds every place where they differ.
 *
 * @param before - the earlier value
 * @param after - the later value
 * @param path - the place of both values
 * @param places - the list to add to
 */
function collect(before: unknown, after: unknown, path: JsonPathSegment[], places: JsonPath[]): void {
  if (Object.is(before, after)) {
    return;
  }
  if (isJsonObject(before) && isJsonObject(after)) {
    for (const key of Object.keys(before)) {
      if (before[key] !== undefined) {
        collect(before[key], ownValue(after, key), [...path, key], places);
      }
    }
    for (const key of Object.keys(after)) {
      if (after[key] !== undefined && ownValue(before, key) === undefined) {
        places.push([...path, key]);
      }
    }
    return;
  }
  if (Array.isArray(before) && Array.isArray(after)) {
    const name = sharedKeyOf([before, after]);
    if (name !== null) {
      collectById(before as readonly JsonObject[], after as readonly JsonObject[], name, path, places);
      return;
    }
  }
  if (!deepEqual(before, after)) {
    places.push(path);
  }
}

/**
 * Compares two keyed arrays element by element, and their order.
 *
 * @param before - the earlier array
 * @param after - the later array
 * @param name - the key property
 * @param path - the place of the arrays
 * @param places - the list to add to
 */
function collectById(before: readonly JsonObject[], after: readonly JsonObject[], name: string, path: JsonPathSegment[], places: JsonPath[]): void {
  const beforeKeys = elementKeys(before, name);
  const afterKeys = elementKeys(after, name);
  const afterByKey = new Map<string, JsonObject>();
  after.forEach((element, index) => afterByKey.set(afterKeys[index] as string, element));
  const kept: string[] = [];
  before.forEach((element, index) => {
    const key = beforeKeys[index] as string;
    const segment = segmentOf(key, name);
    const counterpart = afterByKey.get(key);
    if (counterpart === undefined) {
      places.push([...path, segment]);
    } else {
      kept.push(key);
      collect(element, counterpart, [...path, segment], places);
    }
  });
  const beforeSet = new Set(beforeKeys);
  const keptSet = new Set(kept);
  const afterKept: string[] = [];
  for (const key of afterKeys) {
    if (keptSet.has(key)) {
      afterKept.push(key);
    } else if (!beforeSet.has(key)) {
      places.push([...path, segmentOf(key, name)]);
    }
  }
  if (kept.some((key, index) => afterKept[index] !== key)) {
    places.push(path);
  }
}

/**
 * Returns the later content with every subtree that equals the earlier one replaced by the earlier one's object.
 *
 * @remarks
 * Content from the server arrives as fresh objects, so without this every element of a large table would look
 * changed to a view that memoizes by identity. Objects are matched per property and arrays of objects with ids per id;
 * a walk costs one deep comparison of both contents.
 *
 * @typeParam T - the content
 * @param previous - the earlier content
 * @param next - the later content
 * @returns `previous` when both are equal, otherwise `next` or a copy of it that reuses equal subtrees of `previous`
 */
export function shareStructure<T>(previous: unknown, next: T): T {
  return share(previous, next) as T;
}

/**
 * Shares the equal subtrees of one value.
 *
 * @param previous - the earlier value
 * @param next - the later value
 * @returns the shared value
 */
function share(previous: unknown, next: unknown): unknown {
  if (Object.is(previous, next)) {
    return previous;
  }
  if (isJsonObject(previous) && isJsonObject(next)) {
    let reusedAll = true;
    let changed = false;
    const result: Record<string, unknown> = {};
    for (const key of Object.keys(next)) {
      const value = next[key];
      if (value === undefined) {
        changed = true;
        continue;
      }
      const earlier = ownValue(previous, key);
      const shared = share(earlier, value);
      setOwnValue(result, key, shared);
      if (shared !== earlier) {
        reusedAll = false;
      }
      if (shared !== value) {
        changed = true;
      }
    }
    if (reusedAll && deepEqual(previous, next)) {
      return previous;
    }
    return changed ? result : next;
  }
  if (Array.isArray(previous) && Array.isArray(next)) {
    const name = next.length === 0 ? null : sharedKeyOf([previous, next]);
    if (name !== null) {
      const previousKeys = elementKeys(previous as readonly JsonObject[], name);
      const byKey = new Map<string, unknown>(previous.map((element: unknown, index) => [previousKeys[index] as string, element]));
      const nextKeys = elementKeys(next as readonly JsonObject[], name);
      const result = next.map((element: unknown, index) => share(byKey.get(nextKeys[index] as string), element));
      if (result.length === previous.length && result.every((element, index) => element === previous[index])) {
        return previous;
      }
      return result.every((element, index) => element === next[index]) ? next : result;
    }
    return deepEqual(previous, next) ? previous : next;
  }
  return deepEqual(previous, next) ? previous : next;
}

/**
 * Tells whether two paths name the same place.
 *
 * @param left - one path
 * @param right - the other path
 * @returns `true` when both have the same segments
 */
export function samePath(left: JsonPath, right: JsonPath): boolean {
  return left.length === right.length && left.every((segment, index) => sameSegment(segment, right[index]));
}

/**
 * Tells whether two path segments are the same.
 *
 * @param left - one segment
 * @param right - the other segment, or `undefined` past the end of a path
 * @returns `true` when both are equal
 */
function sameSegment(left: JsonPathSegment, right: JsonPathSegment | undefined): boolean {
  if (typeof left === "object") {
    return typeof right === "object" && right.id === left.id && (right.key ?? "id") === (left.key ?? "id");
  }
  return left === right;
}

/**
 * Returns a copy of content with one place set to a value, following `{ id }` segments into keyed arrays; the content
 * itself is not modified.
 *
 * @param content - the content
 * @param path - the place, which must exist up to its last segment
 * @param value - the value, or `undefined` to remove the place
 * @returns the new content, or the content itself when a step of the path does not exist
 */
export function withValueAt(content: unknown, path: JsonPath, value: unknown): unknown {
  const [segment, ...rest] = path;
  if (segment === undefined) {
    return value;
  }
  if (typeof segment === "string") {
    if (!isJsonObject(content)) {
      return content;
    }
    const next = rest.length === 0 ? value : withValueAt(ownValue(content, segment), rest, value);
    const copy: Record<string, unknown> = {};
    for (const key of Object.keys(content)) {
      if (key !== segment) {
        setOwnValue(copy, key, content[key]);
      }
    }
    if (next !== undefined) {
      setOwnValue(copy, segment, next);
    }
    return copy;
  }
  if (!Array.isArray(content)) {
    return content;
  }
  const index = typeof segment === "number"
    ? segment
    : content.findIndex((element: unknown) => isJsonObject(element) && ownValue(element, segment.key ?? "id") === segment.id);
  if (index < 0 || index >= content.length) {
    return content;
  }
  const copy = [...content];
  if (rest.length === 0 && value === undefined && typeof segment === "object") {
    // A keyed element set to absent leaves the array, as an absent property leaves an object; a hole would be stored
    // as null.
    copy.splice(index, 1);
    return copy;
  }
  copy[index] = rest.length === 0 ? value : withValueAt(content[index], rest, value);
  return copy;
}

/**
 * Reads the value at a place, following `{ id }` segments into arrays of objects with ids.
 *
 * @param content - the content
 * @param path - the place
 * @returns the value, or `undefined` when the place does not exist
 */
export function valueAt(content: unknown, path: JsonPath): unknown {
  let current: unknown = content;
  for (const segment of path) {
    if (typeof segment === "object") {
      if (!Array.isArray(current)) {
        return undefined;
      }
      const name = segment.key ?? "id";
      current = current.find((element: unknown) => isJsonObject(element) && ownValue(element, name) === segment.id);
    } else if (typeof segment === "number") {
      current = Array.isArray(current) ? current[segment] : undefined;
    } else {
      current = isJsonObject(current) ? ownValue(current, segment) : undefined;
    }
    if (current === undefined) {
      return undefined;
    }
  }
  return current;
}
