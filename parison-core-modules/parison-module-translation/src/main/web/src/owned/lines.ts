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
 * Finding the line a typed text belongs to in its document, and putting it back when someone deleted it.
 *
 * @remarks
 * A line is found by its place: a JSON path whose elements are named by their ids, such as `["steps", { id: "4f" }]`.
 * Lines lie in blocks and blocks in blocks; when a whole block was deleted, the whole block is what comes back, with
 * the same ids, so that every text and translation finds its line again.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "@parison/module-sdk";

/**
 * A line as it was before it was deleted. It is plain JSON, so it can wait in the browser's storage.
 */
export interface LineMemory {
  /** The outermost element on the line's place, with everything in it. */
  readonly element: unknown;
  /** The ids of the elements before that element, in order. */
  readonly before: readonly string[];
}

/**
 * Returns the id of an element.
 *
 * @param element - the element
 * @returns the id, or `null` when it has none
 */
function idOf(element: unknown): string | null {
  const id = typeof element === "object" && element !== null ? (element as { readonly id?: unknown }).id : undefined;
  return typeof id === "string" ? id : null;
}

/**
 * Returns what lies one step down a path.
 *
 * @param value - the value to step into
 * @param segment - the step
 * @returns the value, or `undefined` when there is none
 */
function step(value: unknown, segment: JsonPath[number]): unknown {
  if (typeof segment === "object") {
    return Array.isArray(value) ? value.find((each) => idOf(each) === segment.id) : undefined;
  }
  return typeof value === "object" && value !== null ? (value as Readonly<Record<string, unknown>>)[String(segment)] : undefined;
}

/**
 * Returns the value at a place.
 *
 * @param content - the document's content
 * @param place - the place
 * @returns the value, or `undefined` when there is none
 */
export function valueAt(content: unknown, place: JsonPath): unknown {
  return place.reduce<unknown>(step, content);
}

/**
 * Remembers a line, to bring it back later.
 *
 * @param content - a content that has the line
 * @param place - the line's place
 * @returns the memory, or `null` when the content has no such line
 */
export function rememberLine(content: unknown, place: JsonPath): LineMemory | null {
  const at = place.findIndex((segment) => typeof segment === "object");
  const elements = at < 0 ? undefined : valueAt(content, place.slice(0, at));
  if (!Array.isArray(elements) || valueAt(content, place) === undefined) {
    return null;
  }
  const id = (place[at] as { readonly id: string }).id;
  const index = elements.findIndex((each) => idOf(each) === id);
  return { element: elements[index], before: elements.slice(0, index).flatMap((each) => idOf(each) ?? []) };
}

/**
 * Finds the outermost element on a line's place that is gone: the line itself, or a block around it.
 *
 * @param content - the document's content
 * @param place - the line's place
 * @returns the place of that element, or `null` when the line is there
 */
export function missingPlace(content: unknown, place: JsonPath): JsonPath | null {
  let value = content;
  for (const [index, segment] of place.entries()) {
    value = step(value, segment);
    if (value === undefined) {
      const element = place.findIndex((each, at) => at >= index && typeof each === "object");
      return element < 0 ? place.slice(0, index + 1) : place.slice(0, element + 1);
    }
  }
  return null;
}

/**
 * Puts a deleted line back: after the nearest element before it that is still there, or first when none is.
 *
 * @remarks
 * Of several deleted blocks around the line only the outermost is put in, as it was, because it holds the others. A
 * line that is back already, such as by a second click or from another tab, stays as it is.
 *
 * @param content - the document's content
 * @param place - the line's place
 * @param memory - the line as it was
 * @returns the content with the line, `content` itself when the line is there, or `null` when it has no place left
 */
export function putBack(content: unknown, place: JsonPath, memory: LineMemory): unknown {
  const missing = missingPlace(content, place);
  if (missing === null) {
    return content;
  }
  const first = place.findIndex((segment) => typeof segment === "object");
  const last = missing.at(-1);
  if (typeof last !== "object") {
    return null;
  }
  // What was inside the remembered element, followed down to the list the missing element was in.
  let element = memory.element;
  let before = memory.before;
  const inner = missing.slice(first + 1);
  if (inner.length > 0) {
    const list = valueAt(memory.element, inner.slice(0, -1));
    const index = Array.isArray(list) ? list.findIndex((each) => idOf(each) === last.id) : -1;
    if (!Array.isArray(list) || index < 0) {
      return null;
    }
    element = list[index];
    before = list.slice(0, index).flatMap((each) => idOf(each) ?? []);
  }
  return insert(content, missing.slice(0, -1), element, before);
}

/**
 * Inserts an element into the list at a place, copying only what lies on the way.
 *
 * @param value - the value the place starts from
 * @param place - the rest of the way to the list
 * @param element - the element
 * @param before - the ids that came before it
 * @returns the changed copy, or `null` when there is no list at the place
 */
function insert(value: unknown, place: JsonPath, element: unknown, before: readonly string[]): unknown {
  const [segment, ...rest] = place;
  if (segment === undefined) {
    if (value !== undefined && !Array.isArray(value)) {
      return null;
    }
    const list: readonly unknown[] = value ?? [];
    const ids = new Set(before);
    const index = list.findLastIndex((each) => ids.has(idOf(each) ?? ""));
    return [...list.slice(0, index + 1), element, ...list.slice(index + 1)];
  }
  const inner = insert(step(value, segment), rest, element, before);
  if (inner === null || typeof value !== "object" || value === null) {
    return null;
  }
  if (typeof segment === "object") {
    return Array.isArray(value) ? value.map((each: unknown) => (idOf(each) === segment.id ? inner : each)) : null;
  }
  return { ...value, [String(segment)]: inner };
}
