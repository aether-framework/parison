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
 * The documents the chaos tests edit: a tileset and a translation table shaped like the real ones, the edits a person
 * can make to them, and the flattening of a document into the places a person can lose a value at.
 *
 * @remarks
 * Test-only. The tileset's `matchArray` repeats the rules of the map module's tileset type (tiles by `id` and terrain
 * marks by `tileId`, both shared; properties by name; collision shapes by `tmxId` with renumbering; animations whole;
 * terrains by position; terrain sets by position while no side changed the terrains, otherwise whole), so the store is
 * driven through every kind of array matching. The table uses the default rule, as the translation module does, and a
 * `validate` that refuses duplicate keys, so a merge can hold the store in review.
 *
 * A place is named after what a person means by it, not after the key the store matches by: a collision shape by the
 * name it was drawn with (its number can be given to another shape, and a merge can renumber it), and an element
 * added under a key that is already there by a mark of its own (`_u`), so two elements with one key stay two places.
 * Where that name differs from the store's key, {@link DocumentView.keyed} also lists the place under the key, because
 * a conflict about "shape 1" shows the person's value there even when shape 1 has become another shape.
 *
 * Nothing here uses the SDK's own path and merge helpers: the reference side of a model-based test must not share
 * code with what it checks.
 *
 * @packageDocumentation
 */

import type { ArrayMatch, ContentProblem, JsonPath, JsonPathSegment } from "../../contracts/document.ts";
import type { DocumentTypeRef } from "../../contracts/module.ts";
import { documentType } from "../../define/define.ts";
import type { Rng } from "./rng.ts";

/** A JSON object. */
type Raw = Readonly<Record<string, unknown>>;

/**
 * Tells whether a value is a JSON object.
 *
 * @param value - the value
 * @returns `true` for an object that is not an array
 */
function isRaw(value: unknown): value is Raw {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * The places of a document with a value a person can type, each under a name that survives reordering: keyed
 * elements are named by their key, position-matched ones by their position. The value is its JSON text.
 */
export type Flat = ReadonlyMap<string, string>;

/** The value of a place that does not exist, in messages and records. */
export const ABSENT = "<absent>";

/**
 * One edit a person makes, as data, so a failing run can be replayed and shrunk.
 *
 * @remarks
 * - `set`: writes a value at a place whose parent exists; with `ensure`, a missing parent object is created first
 *   (a text typed into an entry whose empty texts the server left out).
 * - `add`: inserts an element into an array at a position, unless an element with the same key is there; with `dup`
 *   it is inserted all the same, which makes the key repeat.
 * - `del`: removes the element or property at a place.
 * - `move`: moves the element at a place to a position in its array.
 * - `toggle`: adds a string to an array of strings, or removes it when it is there.
 * - `addShape`: adds a collision shape to a tile under a number, creating the tile's collision first, unless a shape
 *   with the number or the name is there.
 *
 * An edit that no longer applies (its place is gone) changes nothing, which is what replaying a shrunk sequence needs.
 */
export type EditSpec =
  | { readonly k: "set"; readonly path: JsonPath; readonly value: unknown; readonly ensure?: boolean }
  | { readonly k: "add"; readonly path: JsonPath; readonly element: unknown; readonly at: number; readonly key?: string; readonly dup?: boolean }
  | { readonly k: "del"; readonly path: JsonPath }
  | { readonly k: "move"; readonly path: JsonPath; readonly to: number }
  | { readonly k: "toggle"; readonly path: JsonPath; readonly value: string }
  | { readonly k: "addShape"; readonly tile: number; readonly id: number; readonly name: string; readonly x: number };

/**
 * What the generator of edits is given beside the content.
 */
export interface GenerateContext {
  /**
   * Returns a number no other edit of the run uses, to make every typed value unique.
   *
   * @returns the number
   */
  token(): number;
  /** Whether every key an edit introduces must be one nobody else can come up with. */
  readonly unique: boolean;
  /** Whether an element may be added under a key that another element of its array has. */
  readonly repeat: boolean;
  /**
   * Returns the highest number a collision shape of a tile ever had in this person's sight.
   *
   * @remarks
   * A new shape counts on from it, as the file's own counter does, so a person never gives the number of a shape
   * they knew to another shape, while two people who each add a shape without seeing the other's still pick the
   * same number.
   *
   * @param tile - the tile
   * @returns the highest number seen, 0 when none
   */
  shapeFloor(tile: number): number;
}

/**
 * A content as the reference model reads it.
 */
export interface DocumentView {
  /** The places with their values. */
  readonly flat: Flat;
  /**
   * The places whose name is not the store's key, under the key instead: `…/objects/#1` for the collision shape with
   * the number 1.
   */
  readonly keyed: Flat;
  /** For every place that also has a name in {@link DocumentView.keyed}, that name. */
  readonly alias: ReadonlyMap<string, string>;
  /** The elements of every keyed array a person can reorder, by the array's place, in order. */
  readonly orders: ReadonlyMap<string, readonly string[]>;
}

/**
 * A kind of document the chaos tests edit.
 */
export interface ChaosDocument {
  /** The kind's name, in failure messages and deterministic tests. */
  readonly name: "tileset" | "table" | "table with lists";
  /** The document type the stores are opened with. */
  readonly type: DocumentTypeRef<unknown>;
  /** The content every run starts with. */
  readonly initial: unknown;
  /**
   * Lists the places of a content.
   *
   * @param content - the content
   * @returns the places with their values
   */
  flatten(content: unknown): Flat;
  /**
   * Lists the elements of the keyed arrays a person can reorder.
   *
   * @param content - the content
   * @returns the elements' names by the array's place, in order
   */
  orders(content: unknown): ReadonlyMap<string, readonly string[]>;
  /**
   * Lists the places whose name differs from the store's key, under the key.
   *
   * @param content - the content
   * @returns the alias of every such place, and the places under their keys
   */
  keyed(content: unknown): { readonly alias: ReadonlyMap<string, string>; readonly keyed: Flat };
  /**
   * Returns the form the server stores a content in: empty containers the format has no word for are left out.
   *
   * @param content - the content
   * @returns the canonical content
   */
  canonical(content: unknown): unknown;
  /**
   * Makes up one edit a person could make to what they see.
   *
   * @param view - the content the person sees
   * @param rng - the random choices
   * @param context - unique numbers and what the person saw before
   * @returns the edit
   */
  generate(view: unknown, rng: Rng, context: GenerateContext): EditSpec;
  /**
   * Tells whether a content holds one thing twice: an element a person added once that stands in its array under
   * two keys.
   *
   * @param content - the content
   * @returns `true` when an element is there twice
   */
  twice(content: unknown): boolean;
  /**
   * Tells whether the server would refuse a content.
   *
   * @param content - the content
   * @returns the reason, or `null` when the content is valid
   */
  rejects(content: unknown): string | null;
}

// ---------------------------------------------------------------------------------------------------------------------
// Paths

/**
 * Finds the index of the element a segment names.
 *
 * @param array - the array
 * @param segment - a position or a key
 * @returns the index, or -1
 */
function indexOf(array: readonly unknown[], segment: JsonPathSegment): number {
  if (typeof segment === "number") {
    return segment < array.length ? segment : -1;
  }
  if (typeof segment === "object") {
    const key = segment.key ?? "id";
    return array.findIndex((element) => isRaw(element) && element[key] === segment.id);
  }
  return -1;
}

/**
 * Reads the value at a place.
 *
 * @param content - the content
 * @param path - the place
 * @returns the value, or `undefined` when the place does not exist
 */
export function getAt(content: unknown, path: JsonPath): unknown {
  let current = content;
  for (const segment of path) {
    if (Array.isArray(current)) {
      const index = indexOf(current as readonly unknown[], segment);
      current = index < 0 ? undefined : (current as readonly unknown[])[index];
    } else if (isRaw(current) && typeof segment === "string") {
      current = Object.hasOwn(current, segment) ? current[segment] : undefined;
    } else {
      return undefined;
    }
  }
  return current;
}

/**
 * Returns a copy of a content with the value at a place replaced by what a function makes of it.
 *
 * @param content - the content
 * @param path - the place; every step of it must exist, except a last property name
 * @param change - computes the new value from the old; `undefined` removes the property or element
 * @returns the new content, sharing every untouched part, or the content itself when the place cannot be reached
 */
function changeAt(content: unknown, path: JsonPath, change: (value: unknown) => unknown): unknown {
  const [segment, ...rest] = path;
  if (segment === undefined) {
    return change(content);
  }
  if (Array.isArray(content)) {
    const array = content as readonly unknown[];
    const index = indexOf(array, segment);
    if (index < 0) {
      return content;
    }
    const next = changeAt(array[index], rest, change);
    if (next === array[index]) {
      return content;
    }
    return next === undefined ? array.filter((_element, at) => at !== index) : array.map((element, at) => (at === index ? next : element));
  }
  if (isRaw(content) && typeof segment === "string") {
    const has = Object.hasOwn(content, segment);
    if (!has && rest.length > 0) {
      return content;
    }
    const before = has ? content[segment] : undefined;
    const next = changeAt(before, rest, change);
    if (next === before) {
      return content;
    }
    if (next === undefined) {
      return Object.fromEntries(Object.entries(content).filter(([name]) => name !== segment));
    }
    return { ...content, [segment]: next };
  }
  return content;
}

/**
 * Returns a copy of a content with a value at a place, as deciding a conflict for the person's value does: a missing
 * element of a keyed array is added at its end, and `undefined` removes the place.
 *
 * @param content - the content
 * @param path - the place
 * @param value - the value, or `undefined` to remove the place
 * @returns the new content, or the content itself when the place cannot be reached
 */
export function putAt(content: unknown, path: JsonPath, value: unknown): unknown {
  const last = path.at(-1);
  if (value !== undefined && typeof last === "object" && getAt(content, path) === undefined) {
    return changeAt(content, path.slice(0, -1), (array) => (Array.isArray(array) ? [...(array as readonly unknown[]), value] : array));
  }
  return changeAt(content, path, () => value);
}

/**
 * Applies an edit to a content.
 *
 * @param content - the content, left as it is
 * @param edit - the edit
 * @returns the new content, or the content itself when the edit does not apply or changes nothing
 */
export function applyEdit(content: unknown, edit: EditSpec): unknown {
  switch (edit.k) {
    case "set": {
      const parentPath = edit.path.slice(0, -1);
      const parent = getAt(content, parentPath);
      if (parent === undefined && edit.ensure === true && getAt(content, parentPath.slice(0, -1)) !== undefined) {
        return changeAt(changeAt(content, parentPath, () => ({})), edit.path, () => edit.value);
      }
      if (parent === undefined || JSON.stringify(getAt(content, edit.path)) === JSON.stringify(edit.value)) {
        return content;
      }
      return changeAt(content, edit.path, () => edit.value);
    }
    case "add":
      return changeAt(content, edit.path, (array) => {
        if (!Array.isArray(array)) {
          return array;
        }
        const key = edit.key;
        const element = edit.element;
        if (edit.dup !== true && key !== undefined && isRaw(element) && indexOf(array as readonly unknown[], { id: element[key] as string | number, key }) >= 0) {
          return array;
        }
        if (isRaw(element) && element._u !== undefined && (array as readonly unknown[]).some((each) => isRaw(each) && each._u === element._u)) {
          return array;
        }
        const at = Math.min(edit.at, array.length);
        return [...(array as readonly unknown[]).slice(0, at), element, ...(array as readonly unknown[]).slice(at)];
      });
    case "del":
      return getAt(content, edit.path) === undefined ? content : changeAt(content, edit.path, () => undefined);
    case "move":
      return changeAt(content, edit.path.slice(0, -1), (array) => {
        const segment = edit.path.at(-1);
        if (!Array.isArray(array) || segment === undefined) {
          return array;
        }
        const from = indexOf(array as readonly unknown[], segment);
        const to = Math.min(edit.to, array.length - 1);
        if (from < 0 || from === to) {
          return array;
        }
        const rest = (array as readonly unknown[]).filter((_element, at) => at !== from);
        return [...rest.slice(0, to), (array as readonly unknown[])[from], ...rest.slice(to)];
      });
    case "toggle":
      return changeAt(content, edit.path, (array) => {
        if (!Array.isArray(array)) {
          return array;
        }
        return array.includes(edit.value) ? (array as readonly unknown[]).filter((value) => value !== edit.value) : [...(array as readonly unknown[]), edit.value];
      });
    case "addShape":
      return changeAt(content, ["tiles", { id: edit.tile, key: "id" }], (tile) => {
        if (!isRaw(tile)) {
          return tile;
        }
        const objects = isRaw(tile.collision) && Array.isArray(tile.collision.objects) ? (tile.collision.objects as readonly unknown[]) : [];
        if (objects.some((shape) => isRaw(shape) && (shape.name === edit.name || shape.tmxId === edit.id))) {
          return tile;
        }
        return { ...tile, collision: { ...(isRaw(tile.collision) ? tile.collision : {}), objects: [...objects, { tmxId: edit.id, name: edit.name, x: edit.x }] } };
      });
  }
}

/**
 * Names the places a conflict's path covers, as the beginning of their names in a {@link Flat}.
 *
 * @remarks
 * Collision shapes are named by their own name in a {@link Flat}, because merging may renumber them; a path into one
 * shape therefore covers all shapes of its tile.
 *
 * @param path - the conflict's path
 * @returns the beginning the covered places' names share
 */
export function placePrefix(path: JsonPath): string {
  const parts: string[] = [];
  for (const segment of path) {
    if (typeof segment === "object") {
      if (parts.at(-1) === "objects") {
        break;
      }
      parts.push(String(segment.id));
    } else {
      parts.push(String(segment));
    }
  }
  return parts.join("/");
}

/**
 * Tells whether a place lies inside, at or around a covered beginning.
 *
 * @param place - the place's name in a {@link Flat}
 * @param prefix - the beginning from {@link placePrefix}
 * @returns `true` when one names a place inside the other, or both the same
 */
export function covers(place: string, prefix: string): boolean {
  return prefix === "" || place === prefix || place.startsWith(`${prefix}/`) || place.startsWith(`${prefix}~`) || prefix.startsWith(`${place}/`);
}

// ---------------------------------------------------------------------------------------------------------------------
// The tileset

/**
 * Says how an array of the tileset is matched; the rules of the map module's tileset type.
 *
 * @param path - the place of the array
 * @param sides - the array in the base and on both sides
 * @returns how to match, or `undefined` for the default rule
 */
function tilesetMatchArray(path: JsonPath, sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] }): ArrayMatch | undefined {
  const last = path.at(-1);
  if (path.length === 1 && last === "tiles") {
    return { key: "id", shared: true };
  }
  if (last === "properties") {
    return { key: "name" };
  }
  if (last === "animation") {
    return "whole";
  }
  if (last === "tiles" && path.at(-3) === "wangSets") {
    return { key: "tileId", shared: true };
  }
  if (last === "objects" && path.at(-2) === "collision") {
    return {
      key: "tmxId",
      renumber: (element, taken) => {
        let next = 1;
        for (const number of taken) {
          if (typeof number === "number" && number >= next) {
            next = number + 1;
          }
        }
        return isRaw(element) ? { ...element, tmxId: next } : element;
      },
    };
  }
  if (last === "colors" && path.at(-3) === "wangSets") {
    return "index";
  }
  if (path.length === 1 && last === "wangSets") {
    const terrains = (sets: readonly unknown[]): string =>
      JSON.stringify(sets.map((set) => (isRaw(set) && Array.isArray(set.colors) ? set.colors.map((color: unknown) => (isRaw(color) ? [color.name, color.color] : null)) : null)));
    const base = terrains(sides.base);
    return base === terrains(sides.mine) && base === terrains(sides.theirs) ? "index" : "whole";
  }
  return undefined;
}

/** The tileset every run starts with. */
const TILESET_INITIAL: unknown = {
  name: "Terrain",
  tilewidth: 16,
  properties: [
    { name: "biome", type: "string", value: "forest" },
    { name: "author", type: "string", value: "mira" },
  ],
  tiles: [
    { id: 0, probability: 1, type: "grass" },
    { id: 1, probability: 2, animation: [{ tileid: 1, duration: 100 }, { tileid: 2, duration: 100 }] },
    { id: 2, type: "water", collision: { objects: [{ tmxId: 1, name: "s0", x: 0 }] } },
    { id: 3, probability: 3, properties: [{ name: "solid", type: "bool", value: "true" }] },
  ],
  wangSets: [
    {
      name: "Ground",
      type: "corner",
      colors: [{ name: "Grass", color: "#00ff00" }, { name: "Sand", color: "#ffff00" }],
      tiles: [{ tileId: 0, wangId: "0,1,0,1,0,1,0,1" }],
    },
    { name: "Paths", type: "edge", colors: [{ name: "Road", color: "#888888" }], tiles: [] },
  ],
};

/**
 * Names an element of a keyed array for the model: by its key, and by its own mark as well when it was added under
 * a key that was already there.
 *
 * @param element - the element
 * @param key - the property that keys the array
 * @returns the name
 */
function nameOf(element: Raw, key: string): string {
  return element._u === undefined ? String(element[key]) : `${String(element[key])}~u${String(element._u)}`;
}

/**
 * Lists the elements of a keyed array of a content by their names.
 *
 * @param content - the content
 * @param array - the property that holds the array
 * @param key - the property that keys its elements
 * @returns the names, in order
 */
function namesOf(content: unknown, array: string, key: string): readonly string[] {
  const list = isRaw(content) && Array.isArray(content[array]) ? (content[array] as readonly unknown[]) : [];
  return list.filter(isRaw).map((element) => nameOf(element, key));
}

/**
 * Lists the collision shapes of a tileset under their numbers.
 *
 * @param content - the tileset
 * @returns the alias of every shape's place, and the shapes by number
 */
function keyedShapes(content: unknown): { readonly alias: ReadonlyMap<string, string>; readonly keyed: Flat } {
  const alias = new Map<string, string>();
  const keyed = new Map<string, string>();
  for (const tile of isRaw(content) && Array.isArray(content.tiles) ? (content.tiles as readonly unknown[]) : []) {
    const objects = isRaw(tile) && isRaw(tile.collision) && Array.isArray(tile.collision.objects) ? (tile.collision.objects as readonly unknown[]) : [];
    for (const shape of objects) {
      if (isRaw(tile) && isRaw(shape)) {
        const prefix = `tiles/${String(tile.id)}/collision/objects`;
        alias.set(`${prefix}/~${String(shape.name)}`, `${prefix}/#${String(shape.tmxId)}`);
        keyed.set(`${prefix}/#${String(shape.tmxId)}`, JSON.stringify({ x: shape.x }));
      }
    }
  }
  return { alias, keyed };
}

/**
 * Returns a tileset as the server stores it: a tile's collision without shapes and its empty list of properties are
 * left out.
 *
 * @param content - the tileset
 * @returns the canonical tileset
 */
function canonicalTileset(content: unknown): unknown {
  if (!isRaw(content) || !Array.isArray(content.tiles)) {
    return content;
  }
  return {
    ...content,
    tiles: (content.tiles as readonly unknown[]).map((tile) => {
      if (!isRaw(tile)) {
        return tile;
      }
      const { collision, properties, ...rest } = tile;
      const shapes = isRaw(collision) && Array.isArray(collision.objects) ? collision.objects.length : 0;
      return {
        ...rest,
        ...(collision === undefined || shapes === 0 ? {} : { collision }),
        ...(properties === undefined || (Array.isArray(properties) && properties.length === 0) ? {} : { properties }),
      };
    }),
  };
}

/**
 * Lists the places of a tileset.
 *
 * @param content - the tileset
 * @returns the places with their values
 */
function flattenTileset(content: unknown): Flat {
  const flat = new Map<string, string>();
  const put = (place: string, value: unknown): void => {
    if (value !== undefined) {
      flat.set(place, JSON.stringify(value));
    }
  };
  const properties = (prefix: string, list: unknown): void => {
    for (const property of Array.isArray(list) ? (list as readonly unknown[]) : []) {
      if (isRaw(property)) {
        put(`${prefix}/${nameOf(property, "name")}`, { type: property.type, value: property.value });
      }
    }
  };
  if (!isRaw(content)) {
    return flat;
  }
  put("name", content.name);
  put("tilewidth", content.tilewidth);
  properties("properties", content.properties);
  for (const tile of Array.isArray(content.tiles) ? (content.tiles as readonly unknown[]) : []) {
    if (!isRaw(tile)) {
      continue;
    }
    const prefix = `tiles/${String(tile.id)}`;
    put(`${prefix}/@`, 1);
    put(`${prefix}/probability`, tile.probability);
    put(`${prefix}/type`, tile.type);
    put(`${prefix}/animation`, tile.animation);
    properties(`${prefix}/properties`, tile.properties);
    const objects = isRaw(tile.collision) ? tile.collision.objects : undefined;
    for (const shape of Array.isArray(objects) ? (objects as readonly unknown[]) : []) {
      if (isRaw(shape)) {
        put(`${prefix}/collision/objects/~${String(shape.name)}`, { x: shape.x });
      }
    }
  }
  (Array.isArray(content.wangSets) ? (content.wangSets as readonly unknown[]) : []).forEach((set, index) => {
    if (!isRaw(set)) {
      return;
    }
    const prefix = `wangSets/${String(index)}`;
    put(`${prefix}/name`, set.name);
    put(`${prefix}/type`, set.type);
    (Array.isArray(set.colors) ? (set.colors as readonly unknown[]) : []).forEach((color, at) => put(`${prefix}/colors/${String(at)}`, color));
    for (const mark of Array.isArray(set.tiles) ? (set.tiles as readonly unknown[]) : []) {
      if (isRaw(mark)) {
        put(`${prefix}/tiles/${String(mark.tileId)}`, mark.wangId);
      }
    }
  });
  return flat;
}

/**
 * Makes up one edit of a tileset.
 *
 * @param view - the tileset the person sees
 * @param rng - the random choices
 * @param context - unique numbers and what the person saw before
 * @returns the edit
 */
function generateTilesetEdit(view: unknown, rng: Rng, context: GenerateContext): EditSpec {
  const token = (): number => context.token();
  const content = isRaw(view) ? view : {};
  const tiles = (Array.isArray(content.tiles) ? (content.tiles as readonly unknown[]) : []).filter(isRaw);
  const sets = (Array.isArray(content.wangSets) ? (content.wangSets as readonly unknown[]) : []).filter(isRaw);
  const tileProperties = (Array.isArray(content.properties) ? (content.properties as readonly unknown[]) : []).filter(isRaw);
  const text = (): string => `t${String(token())}`;
  // A tile from a small range, so two people often pick the same one, whether it has data yet or not.
  const anyTile = rng.int(6);
  const tile = tiles.length > 0 ? rng.pick(tiles) : undefined;
  const tilePath = (id: unknown): JsonPath => ["tiles", { id: id as number, key: "id" }];
  const setIndex = sets.length > 0 ? rng.int(sets.length) : 0;
  const set = sets[setIndex];
  const propertyName = rng.pick(["biome", "author", "season", "mood"]);
  // An element is addressed by its key, as a view does, unless the key repeats in its array: then by its position.
  const at = (list: readonly Raw[], element: Raw, key: string): JsonPath[number] =>
    list.filter((each) => each[key] === element[key]).length > 1 ? list.indexOf(element) : { id: element[key] as string | number, key };
  const options: (readonly [number, () => EditSpec | null])[] = [
    [3, () => ({ k: "set", path: ["name"], value: text() })],
    [8, () => (tile === undefined ? null : { k: "set", path: [...tilePath(tile.id), "probability"], value: token() })],
    [5, () => (tile === undefined ? null : { k: "set", path: [...tilePath(tile.id), "type"], value: text() })],
    [5, () => (tile === undefined ? null : {
      k: "set",
      path: [...tilePath(tile.id), "animation"],
      value: Array.from({ length: 1 + rng.int(3) }, () => ({ tileid: rng.int(4), duration: token() })),
    })],
    [3, () => {
      const frames = tile !== undefined && Array.isArray(tile.animation) ? tile.animation.length : 0;
      return tile === undefined || frames === 0 ? null : { k: "set", path: [...tilePath(tile.id), "animation", rng.int(frames), "duration"], value: token() };
    }],
    [6, () => ({ k: "add", path: ["tiles"], key: "id", at: rng.int(tiles.length + 1), element: rng.chance(0.5) ? { id: anyTile, probability: token() } : { id: anyTile, type: text() } })],
    [5, () => (tile === undefined ? null : { k: "del", path: tilePath(tile.id) })],
    [4, () => (tile === undefined ? null : { k: "move", path: tilePath(tile.id), to: rng.int(tiles.length) })],
    [5, () => {
      if (tile === undefined) {
        return null;
      }
      const shapes = isRaw(tile.collision) && Array.isArray(tile.collision.objects) ? (tile.collision.objects as readonly unknown[]) : [];
      const highest = shapes.reduce<number>((most, shape) => (isRaw(shape) && typeof shape.tmxId === "number" ? Math.max(most, shape.tmxId) : most), context.shapeFloor(tile.id as number));
      return { k: "addShape", tile: tile.id as number, id: highest + 1, name: `s${String(token())}`, x: token() };
    }],
    [4, () => {
      const shapes = tile !== undefined && isRaw(tile.collision) && Array.isArray(tile.collision.objects) ? (tile.collision.objects as readonly unknown[]).filter(isRaw) : [];
      const shape = shapes.length > 0 ? rng.pick(shapes) : undefined;
      if (tile === undefined || shape === undefined) {
        return null;
      }
      const path: JsonPath = [...tilePath(tile.id), "collision", "objects", { id: shape.tmxId as number, key: "tmxId" }];
      return rng.chance(0.3) ? { k: "del", path } : { k: "set", path: [...path, "x"], value: token() };
    }],
    [4, () => (tile === undefined ? null : {
      k: "add",
      path: [...tilePath(tile.id), "properties"],
      key: "name",
      at: 0,
      element: { name: propertyName, type: "string", value: text() },
    })],
    [4, () => {
      const own = tile !== undefined && Array.isArray(tile.properties) ? (tile.properties as readonly unknown[]).filter(isRaw) : [];
      const property = own.length > 0 ? rng.pick(own) : undefined;
      return tile === undefined || property === undefined ? null : { k: "set", path: [...tilePath(tile.id), "properties", { id: property.name as string, key: "name" }, "value"], value: text() };
    }],
    [5, () => ({ k: "add", path: ["properties"], key: "name", at: rng.int(tileProperties.length + 1), element: { name: propertyName, type: "string", value: text() } })],
    [6, () => {
      const property = tileProperties.length > 0 ? rng.pick(tileProperties) : undefined;
      if (property === undefined) {
        return null;
      }
      const path: JsonPath = ["properties", at(tileProperties, property, "name")];
      const doubled = property._u === undefined && tileProperties.some((each) => each !== property && each.name === property.name);
      return rng.weighted<EditSpec>([[5, { k: "set", path: [...path, "value"], value: text() }], [doubled ? 0 : 2, { k: "del", path }], [2, { k: "move", path, to: rng.int(tileProperties.length) }]]);
    }],
    [context.repeat && tileProperties.length > 0 ? 2 : 0, () => ({
      k: "add",
      path: ["properties"],
      key: "name",
      dup: true,
      at: rng.int(tileProperties.length + 1),
      element: { name: (rng.pick(tileProperties) as Raw).name, type: "string", value: text(), _u: token() },
    })],
    [2, () => {
      const own = tile !== undefined && Array.isArray(tile.properties) ? (tile.properties as readonly unknown[]).filter(isRaw) : [];
      const property = own.length > 0 ? rng.pick(own) : undefined;
      return tile === undefined || property === undefined ? null : { k: "del", path: [...tilePath(tile.id), "properties", { id: property.name as string, key: "name" }] };
    }],
    [7, () => {
      if (set === undefined) {
        return null;
      }
      const marks = (Array.isArray(set.tiles) ? (set.tiles as readonly unknown[]) : []).filter(isRaw);
      const wangId = `${String(token())},0,1,0,1,0,1,0`;
      const mark = marks.find((each) => each.tileId === anyTile);
      if (mark === undefined) {
        return { k: "add", path: ["wangSets", setIndex, "tiles"], key: "tileId", at: marks.length, element: { tileId: anyTile, wangId } };
      }
      const path: JsonPath = ["wangSets", setIndex, "tiles", { id: anyTile, key: "tileId" }];
      return rng.chance(0.25) ? { k: "del", path } : { k: "set", path: [...path, "wangId"], value: wangId };
    }],
    [3, () => (set === undefined ? null : { k: "set", path: ["wangSets", setIndex, "name"], value: text() })],
    [3, () => {
      const colors = set !== undefined && Array.isArray(set.colors) ? set.colors.length : 0;
      if (set === undefined) {
        return null;
      }
      return rng.weighted<EditSpec | null>([
        [3, colors === 0 ? null : { k: "set", path: ["wangSets", setIndex, "colors", rng.int(Math.max(1, colors)), "name"], value: text() }],
        [2, { k: "add", path: ["wangSets", setIndex, "colors"], at: colors, element: { name: text(), color: "#123456" } }],
        [1, colors === 0 ? null : { k: "del", path: ["wangSets", setIndex, "colors", rng.int(Math.max(1, colors))] }],
      ]);
    }],
    [1, () => rng.weighted<EditSpec | null>([
      [2, { k: "add", path: ["wangSets"], at: sets.length, element: { name: text(), type: "corner", colors: [], tiles: [] } }],
      [1, sets.length === 0 ? null : { k: "del", path: ["wangSets", setIndex] }],
    ])],
  ];
  for (;;) {
    const edit = rng.weighted(options)();
    if (edit !== null) {
      return edit;
    }
  }
}

/**
 * Lists the highest number of a collision shape per tile of a tileset.
 *
 * @param content - the tileset
 * @returns the highest shape number by tile id, for the tiles that have shapes
 */
export function shapeNumbers(content: unknown): ReadonlyMap<number, number> {
  const highest = new Map<number, number>();
  for (const tile of isRaw(content) && Array.isArray(content.tiles) ? (content.tiles as readonly unknown[]) : []) {
    const objects = isRaw(tile) && isRaw(tile.collision) && Array.isArray(tile.collision.objects) ? (tile.collision.objects as readonly unknown[]) : [];
    for (const shape of objects) {
      if (isRaw(tile) && typeof tile.id === "number" && isRaw(shape) && typeof shape.tmxId === "number") {
        highest.set(tile.id, Math.max(highest.get(tile.id) ?? 0, shape.tmxId));
      }
    }
  }
  return highest;
}

/**
 * Reads a content for the reference model.
 *
 * @param document - the kind of document
 * @param content - the content
 * @returns its places, the places under the store's keys, and the orders of its arrays
 */
export function viewOf(document: ChaosDocument, content: unknown): DocumentView {
  return { flat: document.flatten(content), ...document.keyed(content), orders: document.orders(content) };
}

/** The tileset, with the map module's rules for its arrays. */
export const TILESET: ChaosDocument = {
  name: "tileset",
  type: documentType<unknown>("chaos.map", "tileset", { matchArray: tilesetMatchArray }),
  initial: TILESET_INITIAL,
  flatten: flattenTileset,
  generate: generateTilesetEdit,
  orders: (content) => new Map([["tiles", namesOf(content, "tiles", "id")], ["properties", namesOf(content, "properties", "name")]]),
  keyed: keyedShapes,
  canonical: canonicalTileset,
  twice: (content) =>
    (isRaw(content) && Array.isArray(content.tiles) ? (content.tiles as readonly unknown[]) : []).some((tile) => {
      const names = (isRaw(tile) && isRaw(tile.collision) && Array.isArray(tile.collision.objects) ? (tile.collision.objects as readonly unknown[]) : []).map((shape) => (isRaw(shape) ? shape.name : undefined));
      return new Set(names).size < names.length;
    }),
  rejects: () => null,
};

// ---------------------------------------------------------------------------------------------------------------------
// The translation table

/** The table every run starts with. */
const TABLE_INITIAL: unknown = {
  sourceLocale: "en",
  locales: ["en", "de"],
  entries: [
    { id: "e1", key: "menu.start", texts: { en: "Start", de: "Starten" }, note: "" },
    { id: "e2", key: "menu.quit", texts: { en: "Quit" }, note: "" },
    { id: "e3", key: "menu.options", texts: { en: "Options", de: "Optionen" }, note: "main menu" },
  ],
};

/**
 * Finds the entries whose key another entry before them has.
 *
 * @param content - the table
 * @returns one problem per repeated key
 */
function duplicateKeys(content: unknown): readonly ContentProblem[] {
  const seen = new Set<unknown>();
  const problems: ContentProblem[] = [];
  for (const entry of isRaw(content) && Array.isArray(content.entries) ? (content.entries as readonly unknown[]) : []) {
    if (isRaw(entry)) {
      if (seen.has(entry.key)) {
        problems.push({ path: ["entries", { id: entry.id as string }, "key"], message: `Duplicate key ${String(entry.key)}` });
      }
      seen.add(entry.key);
    }
  }
  return problems;
}

/**
 * Lists the places of a table.
 *
 * @param content - the table
 * @returns the places with their values
 */
function flattenTable(content: unknown): Flat {
  const flat = new Map<string, string>();
  if (!isRaw(content)) {
    return flat;
  }
  flat.set("sourceLocale", JSON.stringify(content.sourceLocale));
  for (const locale of Array.isArray(content.locales) ? (content.locales as readonly unknown[]) : []) {
    flat.set(`locales/${String(locale)}`, "1");
  }
  for (const entry of Array.isArray(content.entries) ? (content.entries as readonly unknown[]) : []) {
    if (!isRaw(entry)) {
      continue;
    }
    const prefix = `entries/${nameOf(entry, "id")}`;
    flat.set(`${prefix}/@`, "1");
    flat.set(`${prefix}/key`, JSON.stringify(entry.key));
    // An empty note is no note: the server leaves it out.
    if (entry.note !== undefined && entry.note !== "") {
      flat.set(`${prefix}/note`, JSON.stringify(entry.note));
    }
    for (const [language, text] of Object.entries(isRaw(entry.texts) ? entry.texts : {})) {
      flat.set(`${prefix}/texts/${language}`, JSON.stringify(text));
    }
    for (const use of (Array.isArray(entry.uses) ? (entry.uses as readonly unknown[]) : []).filter(isRaw)) {
      flat.set(`${prefix}/uses/${nameOf(use, "id")}/@`, "1");
      flat.set(`${prefix}/uses/${nameOf(use, "id")}/where`, JSON.stringify(use.where));
    }
  }
  return flat;
}

/**
 * Makes up one edit of a table.
 *
 * @param view - the table the person sees
 * @param rng - the random choices
 * @param context - unique numbers, and whether new keys are unique rather than taken from a small pool two people
 *   can both pick from
 * @returns the edit
 */
function generateTableEdit(view: unknown, rng: Rng, context: GenerateContext): EditSpec {
  const token = (): number => context.token();
  const unique = context.unique;
  const content = isRaw(view) ? view : {};
  const entries = (Array.isArray(content.entries) ? (content.entries as readonly unknown[]) : []).filter(isRaw);
  const entry = entries.length > 0 ? rng.pick(entries) : undefined;
  // An entry is addressed by its id, as a view does, unless the id repeats: then by its position.
  const entryPath = (id: unknown): JsonPath => {
    const same = entries.filter((each) => each.id === id);
    return ["entries", same.length > 1 && entry !== undefined && entry.id === id ? entries.indexOf(entry) : { id: id as string }];
  };
  const text = (): string => `t${String(token())}`;
  // Keys from a small pool, never one the person sees in use: only a merge of two people's entries can repeat a key.
  const free = ["menu.load", "menu.save", "menu.back", "menu.help"].filter((key) => !entries.some((each) => each.key === key));
  const key = (): string => (!unique && free.length > 0 && rng.chance(0.7) ? rng.pick(free) : `key.${String(token())}`);
  const options: (readonly [number, () => EditSpec | null])[] = [
    [14, () => (entry === undefined ? null : { k: "set", ensure: true, path: [...entryPath(entry.id), "texts", rng.pick(["en", "de", "fr"])], value: text() })],
    [4, () => (entry === undefined ? null : { k: "set", path: [...entryPath(entry.id), "note"], value: rng.chance(0.25) ? "" : text() })],
    [context.repeat && entry !== undefined ? 2 : 0, () => ({
      k: "add",
      path: ["entries"],
      key: "id",
      dup: true,
      at: rng.int(entries.length + 1),
      element: { id: (entry as Raw).id, key: `key.${String(token())}`, texts: { en: text() }, note: "", _u: token() },
    })],
    [4, () => (entry === undefined ? null : { k: "set", path: [...entryPath(entry.id), "key"], value: key() })],
    [6, () => ({ k: "add", path: ["entries"], key: "id", at: rng.int(entries.length + 1), element: { id: `n${String(token())}`, key: key(), texts: { en: text() }, note: "" } })],
    // The entry a repeated id first belonged to stays while its double is there: with it gone, the double would take
    // over its id, and an edit meant for the one would reach the other.
    [5, () => (entry === undefined || (entry._u === undefined && entries.some((each) => each !== entry && each.id === entry.id)) ? null : { k: "del", path: entryPath(entry.id) })],
    [4, () => (entry === undefined ? null : { k: "move", path: entryPath(entry.id), to: rng.int(entries.length) })],
    [2, () => (entry === undefined ? null : { k: "del", path: [...entryPath(entry.id), "texts", rng.pick(["en", "de", "fr"])] })],
    [2, () => ({ k: "toggle", path: ["locales"], value: rng.pick(["de", "fr", "ja"]) })],
    [1, () => ({ k: "set", path: ["sourceLocale"], value: rng.pick(["en", "de", "fr"]) })],
  ];
  for (;;) {
    const edit = rng.weighted(options)();
    if (edit !== null) {
      return edit;
    }
  }
}

/** The translation table, with the default rule for its arrays and unique keys as its own rule. */
export const TABLE: ChaosDocument = {
  name: "table",
  type: documentType<unknown>("chaos.translation", "table", { validate: (content) => duplicateKeys(content) }),
  initial: TABLE_INITIAL,
  flatten: flattenTable,
  generate: generateTableEdit,
  orders: (content) => new Map([["entries", namesOf(content, "entries", "id")]]),
  keyed: () => ({ alias: new Map(), keyed: new Map() }),
  canonical: (content) =>
    !isRaw(content) || !Array.isArray(content.entries)
      ? content
      : {
          ...content,
          entries: (content.entries as readonly unknown[]).map((entry) => {
            if (!isRaw(entry)) {
              return entry;
            }
            const { note, texts, ...rest } = entry;
            return { ...rest, ...(note === undefined || note === "" ? {} : { note }), ...(texts === undefined || (isRaw(texts) && Object.keys(texts).length === 0) ? {} : { texts }) };
          }),
        },
  twice: (content) => {
    const marks = (isRaw(content) && Array.isArray(content.entries) ? (content.entries as readonly unknown[]) : []).filter(isRaw).map((entry) => entry._u).filter((mark) => mark !== undefined);
    return new Set(marks).size < marks.length;
  },
  rejects: (content) => duplicateKeys(content)[0]?.message ?? null,
};

/**
 * Makes up one edit of a table whose entries may list where they are used.
 *
 * @remarks
 * No entry has that list at first: the first use a person notes creates it, so what differs from the saved content is
 * the list as a whole until it is saved, and each of its elements afterwards.
 *
 * @param view - the table the person sees
 * @param rng - the random choices
 * @param context - what {@link generateTableEdit} is given
 * @returns the edit
 */
function generateListEdit(view: unknown, rng: Rng, context: GenerateContext): EditSpec {
  const entries = (isRaw(view) && Array.isArray(view.entries) ? (view.entries as readonly unknown[]) : []).filter(isRaw);
  if (entries.length === 0 || rng.chance(0.2)) {
    return generateTableEdit(view, rng, context);
  }
  // The first entry only, so that a person comes back to a list they created.
  const entry = entries[0] as Raw;
  const list: JsonPath = ["entries", { id: entry.id as string }, "uses"];
  const noted = (): Raw => ({ id: `u${String(context.token())}`, where: `t${String(context.token())}` });
  const uses = (Array.isArray(entry.uses) ? (entry.uses as readonly unknown[]) : []).filter(isRaw);
  if (uses.length === 0) {
    return { k: "set", path: list, value: [noted()] };
  }
  const path: JsonPath = [...list, { id: rng.pick(uses).id as string }];
  return rng.weighted<() => EditSpec>([
    [4, () => ({ k: "set", path: [...path, "where"], value: `t${String(context.token())}` })],
    [4, () => ({ k: "add", path: list, key: "id", at: uses.length, element: noted() })],
    [1, () => ({ k: "del", path })],
    [1, () => ({ k: "del", path: list })],
  ])();
}

/** The translation table whose entries may list where they are used; no entry has that list before a person adds to it. */
export const TABLE_WITH_LISTS: ChaosDocument = { ...TABLE, name: "table with lists", generate: generateListEdit };
