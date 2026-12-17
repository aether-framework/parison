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
 * How the content history names a place in a document, and which leaves differ between two contents.
 *
 * @remarks
 * The server records one change per leaf property a save changed, and names the leaf by a history path: segments
 * introduced by `/`, each a property name or the element of an array whose elements are all objects with a unique
 * string `id`, written as that id in braces. In a property name `~` is written `~0`, `/` is `~1` and `{` is `~2`; in an
 * id `~` is `~0` and `/` is `~1`. An array that is not such an array is one leaf, and empty objects and arrays have no
 * leaves. The server and these functions pass the same shared cases, so a view can build the path of what it shows
 * and compare it with the paths the history returns.
 *
 * A place in an array keyed otherwise, by a number or by another property (as the store's merge names it, such as
 * `{ id: 12, key: "tileId" }`), is written with its key and type, `{=tileId:n12}` or `{=id:n12}` or `{=name:sspeed}`,
 * so it never reads as a string id. A string id that itself begins with `=` is written in that form too,
 * `{=id:s=...}`, so it never reads as a typed segment. The server keeps such arrays as one leaf, so these paths name
 * no change of the history; they exist so that different places never share a path.
 *
 * Content is JSON, so a property may be named like a member of `Object.prototype` (`constructor`, `toString`,
 * `__proto__`): only own properties are ever read here.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../contracts/document.ts";

/**
 * One leaf whose value differs between two contents.
 *
 * @category History
 */
export interface LeafChange {
  /** The leaf's history path. */
  readonly path: string;
  /** Whether the leaf exists in the earlier content. */
  readonly hadBefore: boolean;
  /** The leaf's earlier value; `undefined` when {@link LeafChange.hadBefore} is `false`. */
  readonly before: unknown;
  /** Whether the leaf exists in the later content. */
  readonly hasAfter: boolean;
  /** The leaf's later value; `undefined` when {@link LeafChange.hasAfter} is `false`. */
  readonly after: unknown;
}

/**
 * Escapes a property name or an id for a history path.
 *
 * @param text - the name or id
 * @param property - `true` for a property name, which also escapes `{`
 * @returns the escaped text
 */
function escape(text: string, property: boolean): string {
  let escaped = "";
  for (const character of text) {
    if (character === "~") {
      escaped += "~0";
    } else if (character === "/") {
      escaped += "~1";
    } else if (character === "{" && property) {
      escaped += "~2";
    } else {
      escaped += character;
    }
  }
  return escaped;
}

/**
 * Reverses {@link escape}.
 *
 * @param text - the escaped text
 * @param property - `true` for a property name
 * @param path - the whole path, for the message
 * @returns the plain text
 * @throws SyntaxError if the text has an unknown escape or, in a property name, an unescaped `{`
 */
function unescape(text: string, property: boolean, path: string): string {
  let plain = "";
  for (let index = 0; index < text.length; index++) {
    const character = text[index];
    if (character === "{" && property) {
      throw new SyntaxError(`A property name in "${path}" has an opening brace that is not written as ~2.`);
    }
    if (character !== "~") {
      plain += character;
      continue;
    }
    const code = text[index + 1];
    if (code === "0") {
      plain += "~";
    } else if (code === "1") {
      plain += "/";
    } else if (code === "2" && property) {
      plain += "{";
    } else {
      throw new SyntaxError(`"${path}" has an unknown escape after "~"; write "~" as ~0, "/" as ~1${property ? ' and "{" as ~2' : ""}.`);
    }
    index++;
  }
  return plain;
}

/**
 * Writes a place as a history path.
 *
 * @example
 * ```ts
 * historyPath(["entries", { id: "019a" }, "texts", "ja", "text"]); // "/entries/{019a}/texts/ja/text"
 * historyPath([]);                                                  // "" — the whole content
 * ```
 *
 * @param segments - the place, from the root down
 * @returns the history path; the empty string for the root
 * @throws TypeError if a segment is an array index, which the history does not name: give elements an `id`; or if a
 *   segment's key is not a plain name of letters, digits and underscores
 *
 * @category History
 */
export function historyPath(segments: JsonPath): string {
  let path = "";
  for (const segment of segments) {
    if (typeof segment === "number") {
      throw new TypeError("The content history names array elements by their id, not by an index; give the elements an id.");
    }
    if (typeof segment === "string") {
      path += `/${escape(segment, true)}`;
    } else if (typeof segment.id === "string" && (segment.key ?? "id") === "id" && !segment.id.startsWith("=")) {
      path += `/{${escape(segment.id, false)}}`;
    } else {
      const key = segment.key ?? "id";
      if (!KEY_NAME.test(key)) {
        throw new TypeError(`The key "${key}" cannot be written in a history path; use letters, digits and underscores.`);
      }
      path += `/{=${key}:${typeof segment.id === "number" ? `n${String(segment.id)}` : `s${escape(segment.id, false)}`}}`;
    }
  }
  return path;
}

/** The key names a typed element segment can carry. */
const KEY_NAME = /^[A-Za-z_][A-Za-z0-9_]*$/;

/** A typed element segment: its key, its type (`n` for a number, `s` for a string) and its value. */
const TYPED_SEGMENT = /^=([A-Za-z_][A-Za-z0-9_]*):([ns])(.*)$/s;

/**
 * Reads a history path back into its segments.
 *
 * @example
 * ```ts
 * parseHistoryPath("/entries/{019a}/texts/ja"); // ["entries", { id: "019a" }, "texts", "ja"]
 * ```
 *
 * @param path - the history path
 * @returns the segments; property names as strings, elements as `{ id }`
 * @throws SyntaxError if the path does not start with `/`, has an unknown escape, or an element segment lacks its
 *   closing brace
 *
 * @category History
 */
export function parseHistoryPath(path: string): JsonPath {
  if (path === "") {
    return [];
  }
  if (!path.startsWith("/")) {
    throw new SyntaxError(`A history path starts with "/"; "${path}" does not.`);
  }
  return path
    .slice(1)
    .split("/")
    .map((text) => {
      if (text.startsWith("{")) {
        if (text.length < 2 || !text.endsWith("}")) {
          throw new SyntaxError(`The element segment "${text}" of "${path}" does not end with "}".`);
        }
        const inner = text.slice(1, -1);
        const typed = TYPED_SEGMENT.exec(inner);
        if (typed !== null) {
          const [, key = "id", type, value = ""] = typed;
          const id = type === "n" ? Number(value) : unescape(value, false, path);
          return key === "id" ? { id } : { id, key };
        }
        return { id: unescape(inner, false, path) };
      }
      return unescape(text, true, path);
    });
}

/**
 * Tells whether a history path names a place at or below another.
 *
 * @example
 * ```ts
 * isWithinPath("/entries/{a}/texts/ja/text", "/entries/{a}"); // true
 * isWithinPath("/entries/{ab}", "/entries/{a}");              // false
 * ```
 *
 * @param path - the path to test
 * @param prefix - the place it may be in; the empty string is the whole content
 * @returns `true` when `path` equals `prefix` or lies below it
 * @category History
 */
export function isWithinPath(path: string, prefix: string): boolean {
  return path === prefix || path.startsWith(`${prefix}/`);
}

/** What a value is for the walk: missing, an object, an array of objects with unique string ids, or a leaf. */
type Shape = "absent" | "object" | "identified" | "leaf";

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
 * Returns an object's own property, never a member it inherits from `Object.prototype`.
 *
 * @param value - the object, or anything else
 * @param name - the property
 * @returns the own value; `undefined` when the value is no object or has no own property of that name
 */
function own(value: unknown, name: string): unknown {
  return isObject(value) && Object.hasOwn(value, name) ? value[name] : undefined;
}

/**
 * Classifies a value.
 *
 * @param value - the value; `undefined` is absent
 * @returns its shape
 */
function shape(value: unknown): Shape {
  if (value === undefined) {
    return "absent";
  }
  if (isObject(value)) {
    return "object";
  }
  if (Array.isArray(value)) {
    const ids = new Set<string>();
    for (const element of value as readonly unknown[]) {
      const id = own(element, "id");
      if (typeof id !== "string" || ids.has(id)) {
        return "leaf";
      }
      ids.add(id);
    }
    return "identified";
  }
  return "leaf";
}

/**
 * Tells whether two JSON values are equal, objects regardless of property order.
 *
 * @param left - one value
 * @param right - the other
 * @returns `true` when both are equal
 */
function same(left: unknown, right: unknown): boolean {
  if (Object.is(left, right)) {
    return true;
  }
  if (Array.isArray(left) || Array.isArray(right)) {
    return Array.isArray(left) && Array.isArray(right) && left.length === right.length && left.every((each, index) => same(each, right[index]));
  }
  if (isObject(left) && isObject(right)) {
    const keys = Object.keys(left).filter((key) => left[key] !== undefined);
    return keys.length === Object.keys(right).filter((key) => right[key] !== undefined).length && keys.every((key) => same(left[key], own(right, key)));
  }
  return false;
}

/**
 * Lists the defined properties of an object.
 *
 * @param value - the object, or `undefined`
 * @returns its property names in order
 */
function names(value: unknown): string[] {
  return isObject(value) ? Object.keys(value).filter((key) => value[key] !== undefined) : [];
}

/**
 * Maps the elements of an identified array by id.
 *
 * @param value - the array, or `undefined`
 * @returns the elements by id, in order
 */
function elements(value: unknown): Map<string, unknown> {
  const byId = new Map<string, unknown>();
  if (Array.isArray(value)) {
    for (const element of value as readonly unknown[]) {
      byId.set(own(element, "id") as string, element);
    }
  }
  return byId;
}

/**
 * Collects every leaf of a value.
 *
 * @param path - the value's path
 * @param value - the value
 * @param leaves - the map to add to
 */
function flatten(path: string, value: unknown, leaves: Map<string, unknown>): void {
  switch (shape(value)) {
    case "absent":
      return;
    case "object":
      for (const name of names(value)) {
        flatten(`${path}/${escape(name, true)}`, own(value, name), leaves);
      }
      return;
    case "identified":
      for (const [id, element] of elements(value)) {
        flatten(`${path}${historyPath([{ id }])}`, element, leaves);
      }
      return;
    case "leaf":
      leaves.set(path, value);
  }
}

/**
 * Walks two values and adds the leaves that differ.
 *
 * @param path - the place of both
 * @param before - the earlier value
 * @param after - the later value
 * @param changes - the list to add to
 */
function walk(path: string, before: unknown, after: unknown, changes: LeafChange[]): void {
  if (same(before, after)) {
    return;
  }
  const earlier = shape(before);
  const later = shape(after);
  const both = (kind: Shape): boolean => (earlier === kind || earlier === "absent") && (later === kind || later === "absent");
  if (both("object")) {
    for (const name of new Set([...names(before), ...names(after)])) {
      walk(`${path}/${escape(name, true)}`, own(before, name), own(after, name), changes);
    }
    return;
  }
  if (both("identified")) {
    const first = elements(before);
    const second = elements(after);
    for (const id of new Set([...first.keys(), ...second.keys()])) {
      walk(`${path}${historyPath([{ id }])}`, first.get(id), second.get(id), changes);
    }
    return;
  }
  const first = new Map<string, unknown>();
  flatten(path, before, first);
  const second = new Map<string, unknown>();
  flatten(path, after, second);
  for (const leaf of new Set([...first.keys(), ...second.keys()])) {
    const hadBefore = first.has(leaf);
    const hasAfter = second.has(leaf);
    if (hadBefore !== hasAfter || !same(first.get(leaf), second.get(leaf))) {
      changes.push({ path: leaf, hadBefore, before: first.get(leaf), hasAfter, after: second.get(leaf) });
    }
  }
}

/**
 * Lists the leaves that differ between two contents, as the server's journal records them.
 *
 * @remarks
 * The fake host journals its saves with this function, so a module's tests see the same history the server would
 * write.
 *
 * @example
 * ```ts
 * leafChanges({ title: "a" }, { title: "b", count: 1 });
 * // [{ path: "/title", hadBefore: true, before: "a", hasAfter: true, after: "b" },
 * //  { path: "/count", hadBefore: false, before: undefined, hasAfter: true, after: 1 }]
 * ```
 *
 * @param before - the earlier content; `undefined` for none
 * @param after - the later content; `undefined` for none
 * @returns the changed leaves, the earlier content's order first, then leaves that are new
 * @category History
 */
export function leafChanges(before: unknown, after: unknown): readonly LeafChange[] {
  const changes: LeafChange[] = [];
  walk("", before, after, changes);
  return changes;
}
