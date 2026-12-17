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
 * Random JSON documents, random edits of them, and the helpers property tests need to compare and shrink them.
 *
 * @remarks
 * Test support, not part of the SDK's API. A generated document is an object whose property names say how an array
 * below them is matched (see {@link ArrayKindName} and {@link testMatchArray}), so one `matchArray` function covers
 * every rule. Every value an edit writes is a token, a short string no other place has, so a test can ask "is this
 * person's value still somewhere" without knowing where a merge put it.
 *
 * Nothing here uses the functions under test: paths are positional ({@link RawPath}), and equality is the canonical
 * text of {@link canon}.
 *
 * @packageDocumentation
 */

import type { ArrayMatch, JsonPath } from "../../contracts/document.ts";
import type { Rng } from "../../document/chaos/rng.ts";

/**
 * A place in a document by position: property names and array indexes.
 */
export type RawPath = readonly (string | number)[];

/**
 * How the arrays below a property are matched, read from the beginning of the property's name.
 *
 * @remarks
 * - `ids`: objects with an `id`, matched by the default rule.
 * - `keyed`: objects with a `k`, matched by `{ key: "k" }`.
 * - `renum`: as `keyed`, with a `renumber` function.
 * - `shared`: as `keyed`, with `shared: true`.
 * - `whole`: objects with an `id`, declared one value.
 * - `index`: matched by position.
 * - `set`: unique primitives, matched by the default rule as a set.
 * - `plain`: anything else, one value by the default rule.
 */
export type ArrayKindName = "ids" | "keyed" | "renum" | "shared" | "whole" | "index" | "set" | "plain";

/** Every array kind, in the order {@link kindOfName} tries them. */
const ARRAY_KINDS: readonly ArrayKindName[] = ["ids", "keyed", "renum", "shared", "whole", "index", "set", "plain"];

/** Property names that hold a scalar or an object, among them names that need care in paths and on objects. */
const FREE_NAMES: readonly string[] = ["a", "b", "c", "a/b", "~t", "{x}", "0", "__proto__", "constructor", ""];

/** Property names that hold a container. */
const CONTAINER_NAMES: readonly string[] = ["ids", "keyed", "renum", "shared", "whole", "index", "set", "plain", "o"];

/** The numeric keys elements take. */
const NUMBER_KEYS: readonly number[] = [1, 2, 3, 4, 5, 6, 7];

/** The string keys elements take; none looks like a token. */
const STRING_KEYS: readonly string[] = ["1", "2", "a", "a/b", "~0", ""];

/** What a token looks like: one letter and a number. */
const TOKEN = /^[a-z][0-9]+$/;

/**
 * Tells whether a value is a plain object.
 *
 * @param value - the value
 * @returns `true` for an object that is not an array and not `null`
 */
export function isObject(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Returns the array kind a property name stands for.
 *
 * @param name - the property name
 * @returns the kind, or `null` for a name that says nothing about arrays
 */
export function kindOfName(name: string): ArrayKindName | null {
  return ARRAY_KINDS.find((kind) => name.startsWith(kind)) ?? null;
}

/**
 * Returns the property that keys the elements of an array kind.
 *
 * @param kind - the kind, or `null`
 * @returns `id`, `k`, or `null` for a kind without a key
 */
export function keyOfKind(kind: ArrayKindName | null): string | null {
  if (kind === "ids" || kind === "whole") {
    return "id";
  }
  return kind === "keyed" || kind === "renum" || kind === "shared" ? "k" : null;
}

/**
 * Returns the last property name of a path, which names the array rule of the place.
 *
 * @param path - the path, of either form
 * @returns the name, or `null` when the path has none
 */
export function nameOf(path: readonly unknown[]): string | null {
  for (let index = path.length - 1; index >= 0; index--) {
    const segment = path[index];
    if (typeof segment === "string") {
      return segment;
    }
  }
  return null;
}

/**
 * Gives an element a key no element of the array has, counting up from 100.
 *
 * @param element - the element
 * @param taken - the keys in use
 * @returns the element with a new `k`
 */
function renumber(element: unknown, taken: ReadonlySet<unknown>): unknown {
  let key = 100;
  while (taken.has(key)) {
    key++;
  }
  return Object.fromEntries([...Object.entries(element as Record<string, unknown>).filter(([name]) => name !== "k"), ["k", key]]);
}

/**
 * The `matchArray` option of the generated documents: the rule the last property name of the path stands for.
 *
 * @param path - the place of the array
 * @returns the rule, or `undefined` for the default rule
 */
export function testMatchArray(path: JsonPath): ArrayMatch | undefined {
  const name = nameOf(path);
  switch (name === null ? null : kindOfName(name)) {
    case "keyed":
      return { key: "k" };
    case "renum":
      return { key: "k", renumber };
    case "shared":
      return { key: "k", shared: true };
    case "whole":
      return "whole";
    case "index":
      return "index";
    default:
      return undefined;
  }
}

/**
 * As {@link testMatchArray}, but `renum` arrays are matched like `keyed` ones, for laws that renumbering breaks on
 * purpose.
 *
 * @param path - the place of the array
 * @returns the rule, or `undefined` for the default rule
 */
export function testMatchArrayWithoutRenumber(path: JsonPath): ArrayMatch | undefined {
  const match = testMatchArray(path);
  return typeof match === "object" && match.renumber !== undefined ? { key: match.key } : match;
}

/**
 * Reads the value at a positional path.
 *
 * @param document - the document
 * @param path - the place
 * @returns the value, or `undefined` when the place does not exist
 */
export function getRaw(document: unknown, path: RawPath): unknown {
  let current = document;
  for (const segment of path) {
    if (typeof segment === "number") {
      if (!Array.isArray(current)) {
        return undefined;
      }
      current = current[segment];
    } else {
      if (!isObject(current) || !Object.hasOwn(current, segment)) {
        return undefined;
      }
      current = current[segment];
    }
    if (current === undefined) {
      return undefined;
    }
  }
  return current;
}

/**
 * Returns a copy of a document with one place set, added or removed; the document itself is not modified and
 * everything off the path keeps its identity.
 *
 * @param document - the document
 * @param path - the place; its parent must exist, an array index may be the array's length to append
 * @param value - the value, or `undefined` to remove the property or the element
 * @returns the new document, or the document itself when the place cannot be reached
 */
export function setRaw(document: unknown, path: RawPath, value: unknown): unknown {
  const [head, ...rest] = path;
  if (head === undefined) {
    return value;
  }
  if (typeof head === "number") {
    if (!Array.isArray(document) || head > document.length || (head === document.length && (rest.length > 0 || value === undefined))) {
      return document;
    }
    const current: unknown = document[head];
    const next = rest.length === 0 ? value : setRaw(current, rest, value);
    if (rest.length > 0 && next === current) {
      return document;
    }
    const copy: unknown[] = [...(document as readonly unknown[])];
    if (next === undefined) {
      copy.splice(head, 1);
    } else {
      copy[head] = next;
    }
    return copy;
  }
  if (!isObject(document)) {
    return document;
  }
  const has = Object.hasOwn(document, head);
  if (!has && (rest.length > 0 || value === undefined)) {
    return document;
  }
  const current = has ? document[head] : undefined;
  const next = rest.length === 0 ? value : setRaw(current, rest, value);
  if (rest.length > 0 && next === current) {
    return document;
  }
  const entries: [string, unknown][] = [];
  for (const [key, each] of Object.entries(document)) {
    if (key !== head) {
      entries.push([key, each]);
    } else if (next !== undefined) {
      entries.push([key, next]);
    }
  }
  if (!has && next !== undefined) {
    entries.push([head, next]);
  }
  // Object.fromEntries defines own properties, so a key named __proto__ stays a key.
  return Object.fromEntries(entries);
}

/**
 * Lists every place of a document below its root, parents before their children.
 *
 * @param document - the document
 * @returns the positional paths
 */
export function nodes(document: unknown): RawPath[] {
  const found: RawPath[] = [];
  const walk = (value: unknown, path: RawPath): void => {
    if (Array.isArray(value)) {
      value.forEach((element: unknown, index) => {
        found.push([...path, index]);
        walk(element, [...path, index]);
      });
    } else if (isObject(value)) {
      for (const key of Object.keys(value)) {
        found.push([...path, key]);
        walk(value[key], [...path, key]);
      }
    }
  };
  walk(document, []);
  return found;
}

/**
 * Writes a value as canonical text: object properties sorted by name and a property set to `undefined` left out, so
 * two values are equal JSON exactly when their texts are equal.
 *
 * @param value - the value
 * @returns the text; `undefined`, which is no JSON, is written as `undefined`, a symbol as `symbol`
 */
export function canon(value: unknown): string {
  if (value === undefined) {
    return "undefined";
  }
  if (typeof value === "symbol") {
    return "symbol";
  }
  if (Array.isArray(value)) {
    return `[${value.map((element: unknown) => canon(element)).join(",")}]`;
  }
  if (isObject(value)) {
    const keys = Object.keys(value).filter((key) => value[key] !== undefined).sort();
    return `{${keys.map((key) => `${JSON.stringify(key)}:${canon(value[key])}`).join(",")}}`;
  }
  return JSON.stringify(value);
}

/**
 * Writes a value as canonical text that ignores the order of every array's elements, for comparisons where only the
 * order may differ.
 *
 * @param value - the value
 * @returns the text
 */
export function canonUnordered(value: unknown): string {
  if (Array.isArray(value)) {
    return `[${value.map((element: unknown) => canonUnordered(element)).sort().join(",")}]`;
  }
  if (isObject(value)) {
    const keys = Object.keys(value).sort();
    return `{${keys.map((key) => `${JSON.stringify(key)}:${canonUnordered(value[key])}`).join(",")}}`;
  }
  return canon(value);
}

/**
 * Finds a value that is not JSON: `undefined`, a symbol, a function, a number that is not finite.
 *
 * @param value - the value to search
 * @returns the positional path of the first such value, or `null` when all of it is JSON
 */
export function nonJson(value: unknown): RawPath | null {
  const walk = (each: unknown, path: RawPath): RawPath | null => {
    if (Array.isArray(each)) {
      for (let index = 0; index < each.length; index++) {
        const found = walk(each[index], [...path, index]);
        if (found !== null) {
          return found;
        }
      }
      return null;
    }
    if (isObject(each)) {
      for (const key of Object.keys(each)) {
        const found = walk(each[key], [...path, key]);
        if (found !== null) {
          return found;
        }
      }
      return null;
    }
    const type = typeof each;
    const json = each === null || type === "string" || type === "boolean" || (type === "number" && Number.isFinite(each));
    return json ? null : path;
  };
  return walk(value, []);
}

/**
 * Collects the tokens of a value: the strings edits and the generator wrote as values.
 *
 * @param value - the value
 * @returns the tokens anywhere in it
 */
export function tokensOf(value: unknown): Set<string> {
  const found = new Set<string>();
  const walk = (each: unknown): void => {
    if (typeof each === "string") {
      if (TOKEN.test(each)) {
        found.add(each);
      }
    } else if (Array.isArray(each)) {
      each.forEach(walk);
    } else if (isObject(each)) {
      for (const key of Object.keys(each)) {
        walk(each[key]);
      }
    }
  };
  walk(value);
  return found;
}

/**
 * Says where every token of a document is, with the elements of keyed arrays named by their key (and, for a key that
 * repeats, its occurrence) and all others by their index.
 *
 * @param document - the document
 * @returns each token's place as text; a token that occurs twice keeps its first place
 */
export function tokenPlaces(document: unknown): Map<string, string> {
  const places = new Map<string, string>();
  const walk = (value: unknown, path: RawPath, place: string): void => {
    if (typeof value === "string") {
      if (TOKEN.test(value) && !places.has(value)) {
        places.set(value, place);
      }
    } else if (Array.isArray(value)) {
      const name = nameOf(path);
      const key = keyOfKind(name === null ? null : kindOfName(name));
      const seen = new Map<string, number>();
      value.forEach((element: unknown, index) => {
        const keyed = key !== null && isObject(element) && Object.hasOwn(element, key);
        const text = keyed ? `{${JSON.stringify(element[key])}}` : String(index);
        const count = seen.get(text) ?? 0;
        seen.set(text, count + 1);
        walk(element, [...path, index], `${place}/${count === 0 ? text : `${text}#${String(count)}`}`);
      });
    } else if (isObject(value)) {
      for (const key of Object.keys(value)) {
        walk(value[key], [...path, key], `${place}/${JSON.stringify(key)}`);
      }
    }
  };
  walk(document, [], "");
  return places;
}

/**
 * Copies a value as a save and a read do: through JSON text, so nothing keeps its identity.
 *
 * @typeParam T - the value
 * @param value - the value
 * @returns the copy
 */
export function clone<T>(value: T): T {
  return value === undefined ? value : (JSON.parse(JSON.stringify(value)) as T);
}

/**
 * Freezes a value and everything in it, so a function that modifies its input throws.
 *
 * @typeParam T - the value
 * @param value - the value
 * @returns the value
 */
export function deepFreeze<T>(value: T): T {
  if (typeof value === "object" && value !== null && !Object.isFrozen(value)) {
    Object.freeze(value);
    for (const each of Object.values(value)) {
      deepFreeze(each);
    }
  }
  return value;
}

/**
 * What a generator needs to write values: the counter that numbers the tokens and the letter of who writes.
 */
export interface Writer {
  /** The counter all writers of one case share, so no token repeats. */
  readonly counter: { value: number };
  /** The letter the writer's tokens begin with: `b` for the base, `m` for mine, `t` for theirs. */
  readonly prefix: string;
  /**
   * Whether the writer's edits leave the key of every element of a keyed array as it is. Changing a key is removing
   * one element and adding another, which is a class of its own.
   *
   * @defaultValue false
   */
  readonly keepKeys?: boolean;
}

/**
 * Returns a new token.
 *
 * @param writer - who writes
 * @returns the token
 */
export function token(writer: Writer): string {
  writer.counter.value++;
  return `${writer.prefix}${String(writer.counter.value)}`;
}

/**
 * Generates a scalar: mostly a token, sometimes `null`, a small number, a boolean or the empty string.
 *
 * @param rng - the random choices
 * @param writer - who writes
 * @returns the scalar
 */
function genScalar(rng: Rng, writer: Writer): unknown {
  const roll = rng.next();
  if (roll < 0.78) {
    return token(writer);
  }
  if (roll < 0.84) {
    return null;
  }
  if (roll < 0.9) {
    return rng.int(3);
  }
  return roll < 0.95 ? rng.chance(0.5) : "";
}

/**
 * Generates an element of a keyed array.
 *
 * @param rng - the random choices
 * @param writer - who writes
 * @param keyName - the key property
 * @param key - the key
 * @param depth - how many more levels of containers may follow
 * @returns the element
 */
function genElement(rng: Rng, writer: Writer, keyName: string, key: unknown, depth: number): unknown {
  const entries: [string, unknown][] = [[keyName, key], ["v", token(writer)]];
  if (rng.chance(0.5)) {
    entries.push(["w", token(writer)]);
  }
  if (depth > 0 && rng.chance(0.3)) {
    const name = rng.pick(["o", "set", "ids", "index", "keyed", "plain"]);
    entries.push([name, genNamed(rng, writer, name, depth - 1)]);
  }
  return Object.fromEntries(entries);
}

/**
 * Picks a key for a new element of a keyed array: of the type the array's keys have, mostly one not in use.
 *
 * @param rng - the random choices
 * @param array - the array
 * @param keyName - the key property
 * @returns the key
 */
function pickKey(rng: Rng, array: readonly unknown[], keyName: string): unknown {
  const first = array.find((element) => isObject(element) && Object.hasOwn(element, keyName));
  const sample = isObject(first) ? first[keyName] : undefined;
  const pool: readonly unknown[] = typeof sample === "number" || (typeof sample !== "string" && rng.chance(0.75)) ? NUMBER_KEYS : STRING_KEYS;
  const used = new Set(array.map((element) => (isObject(element) ? element[keyName] : undefined)));
  const free = pool.filter((key) => !used.has(key));
  return free.length > 0 && rng.chance(0.85) ? rng.pick(free) : rng.pick(pool);
}

/**
 * Generates an array of a kind.
 *
 * @param rng - the random choices
 * @param writer - who writes
 * @param kind - the kind
 * @param depth - how many more levels of containers may follow
 * @returns the array
 */
function genArray(rng: Rng, writer: Writer, kind: ArrayKindName, depth: number): unknown[] {
  const length = rng.int(5);
  const keyName = keyOfKind(kind);
  if (keyName !== null) {
    const pool: readonly unknown[] = rng.chance(0.75) ? NUMBER_KEYS : STRING_KEYS;
    return rng.shuffle(pool).slice(0, length).map((key) => genElement(rng, writer, keyName, key, depth));
  }
  if (kind === "set") {
    return rng.chance(0.9) ? Array.from({ length }, () => token(writer)) : Array.from({ length }, (_unused, index) => index);
  }
  if (kind === "index") {
    return rng.chance(0.6)
      ? Array.from({ length }, () => Object.fromEntries([["v", token(writer)], ...(rng.chance(0.4) ? [["w", token(writer)]] : [])]) as unknown)
      : Array.from({ length }, () => (rng.chance(0.2) ? 0 : token(writer)));
  }
  const roll = rng.next();
  if (roll < 0.4) {
    const values: unknown[] = Array.from({ length }, () => token(writer));
    if (length >= 2) {
      values[length - 1] = values[0];
    }
    return values;
  }
  return roll < 0.7 ? Array.from({ length }, () => [token(writer)]) : Array.from({ length }, () => ({ v: token(writer) }));
}

/**
 * Generates the value of a property, as its name says: an array of the name's kind, an object, or a scalar.
 *
 * @param rng - the random choices
 * @param writer - who writes
 * @param name - the property name
 * @param depth - how many more levels of containers may follow
 * @returns the value
 */
function genNamed(rng: Rng, writer: Writer, name: string, depth: number): unknown {
  const kind = kindOfName(name);
  if (kind !== null) {
    return genArray(rng, writer, kind, depth);
  }
  if (name === "o" || (depth > 0 && rng.chance(0.2))) {
    return genObject(rng, writer, depth - 1);
  }
  return genScalar(rng, writer);
}

/**
 * Generates an object.
 *
 * @param rng - the random choices
 * @param writer - who writes
 * @param depth - how many more levels of containers may follow
 * @returns the object, possibly empty
 */
function genObject(rng: Rng, writer: Writer, depth: number): unknown {
  const names = rng.shuffle([...FREE_NAMES, ...(depth > 0 ? CONTAINER_NAMES : [])]).slice(0, rng.int(4));
  return Object.fromEntries(names.map((name) => [name, genNamed(rng, writer, name, depth)]));
}

/**
 * Generates a document: an object with a few containers of different kinds and a few scalar properties.
 *
 * @param rng - the random choices
 * @param writer - who writes
 * @returns the document
 */
export function genDocument(rng: Rng, writer: Writer): unknown {
  const names = [...rng.shuffle(CONTAINER_NAMES).slice(0, 2 + rng.int(3)), ...rng.shuffle(FREE_NAMES).slice(0, 1 + rng.int(2))];
  return Object.fromEntries(rng.shuffle(names).map((name) => [name, genNamed(rng, writer, name, 2)]));
}

/**
 * Applies one random edit to an array: an insert, a removal, a move, a reversal, a duplicate or a swap.
 *
 * @param rng - the random choices
 * @param array - the array
 * @param kind - the array's kind, or `null` for an array under a name that says none
 * @param writer - who writes
 * @returns the edited copy
 */
function mutateArray(rng: Rng, array: readonly unknown[], kind: ArrayKindName | null, writer: Writer): unknown[] {
  const copy = [...array];
  const length = copy.length;
  const keyName = keyOfKind(kind);
  const roll = rng.next();
  if (length === 0 || roll < 0.35) {
    let element: unknown;
    if (keyName !== null) {
      element = genElement(rng, writer, keyName, pickKey(rng, copy, keyName), 0);
    } else if (copy.some((each) => isObject(each))) {
      element = { v: token(writer) };
    } else {
      element = token(writer);
    }
    copy.splice(rng.int(length + 1), 0, element);
    return copy;
  }
  if (roll < 0.5) {
    copy.splice(rng.int(length), 1);
    return copy;
  }
  if (roll < 0.57) {
    copy.splice(rng.int(length + 1), 0, copy[rng.int(length)]);
    return copy;
  }
  if (length < 2) {
    copy.splice(0, 1);
    return copy;
  }
  if (roll < 0.8) {
    const [moved] = copy.splice(rng.int(length), 1);
    copy.splice(rng.int(length), 0, moved);
    return copy;
  }
  if (roll < 0.87) {
    return copy.reverse();
  }
  const at = rng.int(length - 1);
  const held = copy[at];
  copy[at] = copy[at + 1];
  copy[at + 1] = held;
  return copy;
}

/**
 * Applies one random edit to a document and returns the edited copy, sharing everything the edit did not touch.
 *
 * @remarks
 * The edit is one of: a new value for a scalar, a removed property or element, `null`, a change of type between
 * scalar, object and array, an emptied container, a new property, a regenerated container, an array edit (insert,
 * remove, move, reverse, duplicate, swap), or a new key for an element of a keyed array.
 *
 * @param rng - the random choices
 * @param document - the document, an object
 * @param writer - who edits
 * @returns the edited document
 */
export function mutate(rng: Rng, document: unknown, writer: Writer): unknown {
  const all = nodes(document);
  if (all.length === 0 || rng.chance(0.04)) {
    const name = rng.pick([...FREE_NAMES, ...CONTAINER_NAMES]);
    return setRaw(document, [name], genNamed(rng, writer, name, 1));
  }
  const path = rng.pick(all);
  const node = getRaw(document, path);
  const last = path.at(-1);
  const name = nameOf(path) ?? "";
  if (Array.isArray(node) && rng.chance(0.75)) {
    return setRaw(document, path, mutateArray(rng, node as readonly unknown[], typeof last === "string" ? kindOfName(last) : null, writer));
  }
  if (isObject(node) && rng.chance(0.45)) {
    const added = rng.pick([...FREE_NAMES, "v", "w", ...(rng.chance(0.3) ? CONTAINER_NAMES : [])]);
    return setRaw(document, [...path, added], genNamed(rng, writer, added, 1));
  }
  const elementPath = path.slice(0, -1);
  const arrayPath = path.slice(0, -2);
  const array = getRaw(document, arrayPath);
  const arrayName = nameOf(arrayPath);
  if (typeof last === "string" && typeof elementPath.at(-1) === "number" && Array.isArray(array) && arrayName !== null && keyOfKind(kindOfName(arrayName)) === last) {
    if (writer.keepKeys === true) {
      // Edit the element's value instead of its key.
      return setRaw(document, [...elementPath, "v"], token(writer));
    }
    if (rng.chance(0.7)) {
      return setRaw(document, path, pickKey(rng, array as readonly unknown[], last));
    }
  }
  const roll = rng.next();
  if (typeof node !== "object" || node === null) {
    if (roll < 0.6) {
      return setRaw(document, path, token(writer));
    }
    if (roll < 0.77) {
      return setRaw(document, path, undefined);
    }
    if (roll < 0.82) {
      return setRaw(document, path, null);
    }
    if (roll < 0.92) {
      return setRaw(document, path, rng.chance(0.5) ? { a: token(writer) } : [token(writer)]);
    }
    return setRaw(document, path, rng.int(3));
  }
  if (roll < 0.45) {
    return setRaw(document, path, undefined);
  }
  if (roll < 0.6) {
    return setRaw(document, path, Array.isArray(node) ? [] : {});
  }
  if (roll < 0.85) {
    if (rng.chance(0.5)) {
      return setRaw(document, path, token(writer));
    }
    return setRaw(document, path, Array.isArray(node) ? { a: token(writer) } : [token(writer)]);
  }
  return setRaw(document, path, genNamed(rng, writer, name, 1));
}

/**
 * Applies a number of random edits.
 *
 * @param rng - the random choices
 * @param document - the document
 * @param writer - who edits
 * @param count - how many edits
 * @returns the edited document
 */
export function mutateTimes(rng: Rng, document: unknown, writer: Writer, count: number): unknown {
  let current = document;
  for (let step = 0; step < count; step++) {
    current = mutate(rng, current, writer);
  }
  return current;
}

/**
 * A base and two contents derived from it.
 */
export interface Triple {
  /** The content both sides started from. */
  readonly base: unknown;
  /** The local content. */
  readonly mine: unknown;
  /** The other content. */
  readonly theirs: unknown;
}

/**
 * Generates a base and two edited versions of it, frozen.
 *
 * @remarks
 * Each side makes one to three edits. Now and then the other side starts from my first edit, so both made the same
 * change. In most cases the other side is a copy without shared identity, as content read from a server is; in some
 * all three share what they did not change, and in some none shares anything.
 *
 * @param rng - the random choices
 * @returns the triple
 */
export function genTriple(rng: Rng): Triple {
  const counter = { value: 0 };
  const base = genDocument(rng, { counter, prefix: "b" });
  const first = mutate(rng, base, { counter, prefix: "m" });
  let mine = mutateTimes(rng, first, { counter, prefix: "m" }, rng.int(3));
  let theirs = mutateTimes(rng, rng.chance(0.12) ? first : base, { counter, prefix: "t" }, 1 + rng.int(3));
  const sharing = rng.int(4);
  if (sharing > 0) {
    theirs = clone(theirs);
  }
  if (sharing === 3) {
    mine = clone(mine);
  }
  return { base: deepFreeze(base), mine: deepFreeze(mine), theirs: deepFreeze(theirs) };
}

/**
 * Generates a base with one array of three or more elements and two versions that mostly edit that array itself:
 * inserts, removals, moves, reversals, duplicates and swaps, and edits inside its elements.
 *
 * @remarks
 * Two people who work in the same list are what a merge has to get right most often, and a document with many
 * containers rarely has both edit the same one.
 *
 * @param rng - the random choices
 * @param keepKeys - whether no edit may change the key of an element (see {@link Writer.keepKeys})
 * @returns the triple, frozen
 */
export function genFocusedTriple(rng: Rng, keepKeys = false): Triple {
  const counter = { value: 0 };
  const name = rng.pick(ARRAY_KINDS);
  const kind = kindOfName(name) as ArrayKindName;
  let array = genArray(rng, { counter, prefix: "b" }, kind, 1);
  for (let tries = 0; tries < 20 && array.length < 3; tries++) {
    array = genArray(rng, { counter, prefix: "b" }, kind, 1);
  }
  const base: unknown = rng.chance(0.3) ? { [name]: array, a: token({ counter, prefix: "b" }) } : { [name]: array };
  const edit = (document: unknown, writer: Writer): unknown => {
    let current = document;
    const steps = 1 + rng.int(4);
    for (let step = 0; step < steps; step++) {
      const own = getRaw(current, [name]);
      current = Array.isArray(own) && rng.chance(0.5) ? setRaw(current, [name], mutateArray(rng, own as readonly unknown[], kind, writer)) : mutate(rng, current, writer);
    }
    return current;
  };
  const mine = edit(base, { counter, prefix: "m", keepKeys });
  const theirs = edit(base, { counter, prefix: "t", keepKeys });
  return { base: deepFreeze(base), mine: deepFreeze(rng.chance(0.3) ? clone(mine) : mine), theirs: deepFreeze(rng.chance(0.7) ? clone(theirs) : theirs) };
}

/**
 * Generates a triple: a whole document with scattered edits ({@link genTriple}) or one array both sides work in
 * ({@link genFocusedTriple}), half and half.
 *
 * @param rng - the random choices
 * @returns the triple, frozen
 */
export function genAnyTriple(rng: Rng): Triple {
  return rng.chance(0.5) ? genTriple(rng) : genFocusedTriple(rng);
}

/**
 * Writes a triple on three lines, for a failure message.
 *
 * @param triple - the triple
 * @returns the text
 */
export function showTriple(triple: Triple): string {
  return `  base:   ${JSON.stringify(triple.base)}\n  mine:   ${JSON.stringify(triple.mine)}\n  theirs: ${JSON.stringify(triple.theirs)}`;
}

/**
 * Makes a list of documents that fails a check smaller while it still fails.
 *
 * @remarks
 * Tries, until nothing helps or the budget is used up: taking a property of every document as the document;
 * removing a place from every document; removing a place from one document; and putting the first document's value
 * back at a place of a later one, which takes an edit back. A step is kept when the documents got shorter as text and
 * the check still fails.
 *
 * @param documents - the documents, the first being the one the others derive from
 * @param fails - the check; `true` while the failure is still there
 * @param budget - the most calls of the check
 * @returns the smallest failing list found
 */
export function shrinkDocuments(documents: readonly unknown[], fails: (documents: readonly unknown[]) => boolean, budget = 3000): readonly unknown[] {
  // The length as text, plus the places where a later document differs from the first, so taking an edit back counts.
  const size = (list: readonly unknown[]): number => {
    let total = 0;
    list.forEach((each, index) => {
      total += canon(each).length;
      if (index > 0) {
        const paths = new Set([...nodes(each), ...nodes(list[0])].map((path) => JSON.stringify(path)));
        for (const text of paths) {
          const path = JSON.parse(text) as RawPath;
          if (canon(getRaw(each, path)) !== canon(getRaw(list[0], path))) {
            total++;
          }
        }
      }
    });
    return total;
  };
  let current = documents;
  let left = budget;
  let improved = true;
  const attempt = (candidate: readonly unknown[]): boolean => {
    if (left <= 0 || size(candidate) >= size(current)) {
      return false;
    }
    left--;
    let failing: boolean;
    try {
      failing = fails(candidate);
    } catch {
      failing = false;
    }
    if (failing) {
      current = candidate;
    }
    return failing;
  };
  const step = (): boolean => {
    const root = current[0];
    if (isObject(root)) {
      for (const key of Object.keys(root)) {
        if (current.every((each) => isObject(each) && isObject(each[key])) && attempt(current.map((each) => (each as Record<string, unknown>)[key]))) {
          return true;
        }
      }
    }
    const seen = new Set<string>();
    const everywhere: RawPath[] = [];
    for (const each of current) {
      for (const path of nodes(each)) {
        const text = JSON.stringify(path);
        if (!seen.has(text)) {
          seen.add(text);
          everywhere.push(path);
        }
      }
    }
    for (const path of everywhere) {
      if (attempt(current.map((each) => setRaw(each, path, undefined)))) {
        return true;
      }
    }
    for (let index = 0; index < current.length; index++) {
      for (const path of nodes(current[index])) {
        if (attempt(current.map((each, at) => (at === index ? setRaw(each, path, undefined) : each)))) {
          return true;
        }
      }
    }
    for (let index = 1; index < current.length; index++) {
      for (const path of everywhere) {
        const original = getRaw(current[0], path);
        if (original !== undefined && typeof path.at(-1) === "string" && canon(getRaw(current[index], path)) !== canon(original)) {
          if (attempt(current.map((each, at) => (at === index ? setRaw(each, path, original) : each)))) {
            return true;
          }
        }
      }
    }
    return false;
  };
  while (improved && left > 0) {
    improved = step();
  }
  return current;
}

/**
 * Shrinks a triple with {@link shrinkDocuments}.
 *
 * @param triple - the failing triple
 * @param fails - the check; `true` while the failure is still there
 * @returns the smallest failing triple found
 */
export function shrinkTriple(triple: Triple, fails: (triple: Triple) => boolean): Triple {
  const [base, mine, theirs] = shrinkDocuments([triple.base, triple.mine, triple.theirs], ([b, m, t]) => fails({ base: b, mine: m, theirs: t }));
  return { base, mine, theirs };
}

/**
 * Tells whether a document has a keyed array in which a key repeats.
 *
 * @param document - the document
 * @returns `true` when two elements of one array have the same `id` or the same `k`
 */
export function hasRepeatedKey(document: unknown): boolean {
  if (Array.isArray(document)) {
    for (const key of ["id", "k"]) {
      const keys = document.filter((element: unknown) => isObject(element) && Object.hasOwn(element, key)).map((element: unknown) => canon((element as Record<string, unknown>)[key]));
      if (new Set(keys).size < keys.length) {
        return true;
      }
    }
    return document.some((element: unknown) => hasRepeatedKey(element));
  }
  return isObject(document) && Object.values(document).some((each) => hasRepeatedKey(each));
}

/**
 * Counts how often a token occurs in a value.
 *
 * @param value - the value
 * @param wanted - the token
 * @returns the number of places that hold it
 */
export function countToken(value: unknown, wanted: string): number {
  if (Array.isArray(value)) {
    return value.reduce<number>((sum, element: unknown) => sum + countToken(element, wanted), 0);
  }
  if (isObject(value)) {
    return Object.values(value).reduce<number>((sum, each) => sum + countToken(each, wanted), 0);
  }
  return value === wanted ? 1 : 0;
}

/**
 * Two versions of a document.
 */
export interface Pair {
  /** The earlier content. */
  readonly before: unknown;
  /** The later content. */
  readonly after: unknown;
}

/**
 * Generates two versions of a document: a base and an edited version of it, or two versions edited apart.
 *
 * @param rng - the random choices
 * @returns the pair, frozen
 */
export function genPair(rng: Rng): Pair {
  const triple = genAnyTriple(rng);
  return rng.chance(0.6) ? { before: triple.base, after: triple.mine } : { before: triple.mine, after: triple.theirs };
}

/**
 * Writes a pair on two lines, for a failure message.
 *
 * @param pair - the pair
 * @returns the text
 */
export function showPair(pair: Pair): string {
  return `  before: ${JSON.stringify(pair.before)}\n  after:  ${JSON.stringify(pair.after)}`;
}

/**
 * Shrinks a pair with {@link shrinkDocuments}.
 *
 * @param pair - the failing pair
 * @param fails - the check; `true` while the failure is still there
 * @returns the smallest failing pair found
 */
export function shrinkPair(pair: Pair, fails: (pair: Pair) => boolean): Pair {
  const [before, after] = shrinkDocuments([pair.before, pair.after], ([first, second]) => fails({ before: first, after: second }));
  return { before, after };
}

/**
 * Turns a positional path into the path the SDK names the place by: an element of a keyed array whose key is a
 * string or a number that no other element has becomes an `{ id }` segment, every other element stays an index.
 *
 * @param document - the document the path is in
 * @param path - the positional path
 * @returns the path with `{ id }` segments
 */
export function toJsonPath(document: unknown, path: RawPath): JsonPath {
  const segments: (string | number | { id: string | number; key?: string })[] = [];
  let current = document;
  path.forEach((segment, index) => {
    if (typeof segment === "number" && Array.isArray(current)) {
      const name = nameOf(path.slice(0, index));
      const key = keyOfKind(name === null ? null : kindOfName(name));
      const element: unknown = current[segment];
      const own: unknown = key !== null && isObject(element) ? element[key] : undefined;
      const unique = current.filter((each: unknown) => isObject(each) && key !== null && each[key] === own).length === 1;
      const everyKeyed = key !== null && current.every((each: unknown) => isObject(each) && (typeof each[key] === "string" || typeof each[key] === "number"));
      if (key !== null && everyKeyed && unique && (typeof own === "string" || typeof own === "number")) {
        segments.push(key === "id" ? { id: own } : { id: own, key });
      } else {
        segments.push(segment);
      }
      current = element;
    } else {
      segments.push(segment);
      current = isObject(current) && typeof segment === "string" && Object.hasOwn(current, segment) ? current[segment] : undefined;
    }
  });
  return segments;
}
