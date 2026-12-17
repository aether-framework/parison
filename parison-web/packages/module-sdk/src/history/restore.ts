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
 * Writing a value from the content history back into a document's content.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../contracts/document.ts";
import type { ContentRevision, HistoryValue } from "./types.ts";

/**
 * Tells whether a value is a plain JSON object.
 *
 * @param value - the value
 * @returns `true` for an object that is not an array and not `null`
 */
function isObject(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Tells whether a value is a list the history names elements in: every element an object with a string `id` of its
 * own that no other element has. Any other list is one leaf, in which no element can be found or added.
 *
 * @param value - the value
 * @returns `true` for such a list, the empty one included
 */
function isIdentified(value: unknown): boolean {
  if (!Array.isArray(value)) {
    return false;
  }
  const ids = new Set<string>();
  for (const element of value as readonly unknown[]) {
    const id = isObject(element) && Object.hasOwn(element, "id") ? element["id"] : undefined;
    if (typeof id !== "string" || ids.has(id)) {
      return false;
    }
    ids.add(id);
  }
  return true;
}

/**
 * Returns a copy of a value with one leaf set or removed, copying only the containers on the way.
 *
 * @param value - the container, or `undefined` where none exists yet
 * @param segments - the remaining place
 * @param leaf - the leaf's new value; `undefined` removes it
 * @returns the changed value
 * @throws TypeError if a segment is an array index or an element keyed otherwise than by a string id, or the content
 *   has another shape on the way: no object where a property is named, or no list of identified elements where an
 *   element is
 */
function withLeaf(value: unknown, segments: JsonPath, leaf: unknown): unknown {
  if (segments.length === 0) {
    return leaf;
  }
  const [head, ...rest] = segments;
  if (typeof head === "number" || head === undefined) {
    throw new TypeError("The content history names array elements by their id, not by an index.");
  }
  if (typeof head === "string") {
    if (value !== undefined && !isObject(value)) {
      throw new TypeError(`The content has no object where "${head}" should be.`);
    }
    const object = value ?? {};
    // Own properties only: a name like "toString" must not find the member every object inherits.
    const current: unknown = Object.hasOwn(object, head) ? object[head] : undefined;
    const next = withLeaf(current, rest, leaf);
    if (next === current && Object.hasOwn(object, head) === (next !== undefined)) {
      return value;
    }
    if (next === undefined) {
      return Object.fromEntries(Object.entries(object).filter(([key]) => key !== head));
    }
    return { ...object, [head]: next };
  }
  if (typeof head.id !== "string" || (head.key ?? "id") !== "id") {
    throw new TypeError("The content history names array elements by a string id only.");
  }
  if (value !== undefined && !isIdentified(value)) {
    throw new TypeError(`The content has no list of elements with ids where the element ${head.id} should be.`);
  }
  const list = (value ?? []) as readonly Readonly<Record<string, unknown>>[];
  const index = list.findIndex((element) => element["id"] === head.id);
  if (index < 0) {
    return leaf === undefined ? value : [...list, withLeaf({ id: head.id }, rest, leaf)];
  }
  const next = withLeaf(list[index], rest, leaf);
  if (next === list[index]) {
    return value;
  }
  const copy: unknown[] = [...list];
  copy[index] = next;
  return copy;
}

/**
 * Returns what one side of a change holds, for writing back.
 *
 * @param side - the side
 * @returns the value; `undefined` for an absent property
 * @throws RangeError if the value was too large to keep
 */
function valueOf(side: HistoryValue): unknown {
  switch (side.state) {
    case "absent":
      return undefined;
    case "present":
      return structuredClone(side.value);
    case "tooLarge":
      throw new RangeError("The value was too large to keep in the history and cannot be restored.");
  }
}

/**
 * Returns the content with one change's property set back to the value it had after (or before) that change.
 *
 * @remarks
 * Pass the result to `document.change` with `kind: "restore"`, so that it is saved as a restore, appears as a new
 * change in the history and can be undone like any edit. A property that the change removed is removed again; a
 * missing element on the way is added with its id. Only the containers on the way are copied, so everything else
 * keeps its identity.
 *
 * @example
 * ```ts
 * document.change((current) => restoreRevision(current, revision), { label: t("history.restore"), kind: "restore" });
 * ```
 *
 * @typeParam T - the content
 * @param content - the current content
 * @param revision - the change to go back to; it must be {@link ContentRevision.restorable}
 * @param side - `after` for the value the change wrote, `before` for the one it replaced
 * @returns the changed content
 * @throws RangeError if the change is not restorable or the value was too large to keep
 * @throws TypeError if the content no longer has the shape the path goes through
 * @category History
 */
export function restoreRevision<T>(content: T, revision: ContentRevision, side: "before" | "after" = "after"): T {
  if (!revision.restorable) {
    throw new RangeError(`The change ${revision.id} is from an earlier version of the module and cannot be restored.`);
  }
  return withLeaf(content, revision.segments, valueOf(revision[side])) as T;
}
