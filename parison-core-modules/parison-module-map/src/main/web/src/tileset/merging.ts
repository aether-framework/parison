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
 * How two people's changes to one tileset are merged, and how its places are named in the notices about them.
 *
 * @remarks
 * A tileset is saved whole, so two people changing it at once meet in the document store's three-way merge. The
 * default rule already keys the tiles by `id`; this file names the keys the default rule cannot know: terrain marks by
 * `tileId`, properties by name, collision shapes by their number in the file, and terrain sets and their terrains by
 * position while no side changed the list of terrains. An animation is a sequence in which tiles repeat, so it is one
 * value.
 *
 * @packageDocumentation
 */

import type { ArrayMatch, ContentContext, JsonPath, JsonPathSegment } from "@parison/module-sdk";

import { messages } from "../messages.ts";
import { WANG_PLACES } from "./edits.ts";

/** A JSON object as stored. */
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
 * Says how an array of a tileset is matched between two people's versions.
 *
 * @remarks
 * - Tiles are keyed by `id`, and terrain marks (`wangSets[].tiles`) by `tileId`: one per tile. A tile exists before
 *   anyone stores data for it, so two people who each give the same tile something change one tile, field by field.
 * - `properties` (of the tileset, a tile, a terrain set or a terrain) are keyed by name, which Tiled keeps unique.
 * - Collision shapes (`collision.objects`) are keyed by `tmxId`, the number the file gives each. Two people who each
 *   add a shape to the same tile give it the same number; both shapes are kept, the local one renumbered.
 * - Animations (`animation`) are one value: frames have no identity, the same tile often repeats in them, and a frame
 *   matched by its tile would take an edit meant for another.
 * - Terrain sets and terrains have no identity in the file; they are merged by position while no side changed the
 *   list of terrains (names, colors and order). A side that added, removed, renamed, recolored or moved a terrain
 *   renumbers or redefines the marks of its set, so the sets are then merged as one value: one side's sets win and the
 *   conflict is reported, instead of marks landing on the wrong terrain.
 *
 * @param path - the place of the array
 * @param sides - the array in the base and on both sides
 * @returns how to match, or `undefined` for the default rule
 */
export function tilesetMatchArray(path: JsonPath, sides: { readonly base: readonly unknown[]; readonly mine: readonly unknown[]; readonly theirs: readonly unknown[] }): ArrayMatch | undefined {
  const last = path.at(-1);
  if (path.length === 1 && last === "tiles") {
    // A tile exists before anyone gives it data; two people who each give tile 3 something change the same tile.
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
    return { key: "tmxId", renumber: nextShapeNumber };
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

/**
 * Gives a collision shape the next free number, for a shape two people each added under the same number.
 *
 * @param element - the local shape
 * @param taken - the numbers the tile's shapes have on every side
 * @returns the shape with a number no other shape has
 */
function nextShapeNumber(element: unknown, taken: ReadonlySet<unknown>): unknown {
  let next = 1;
  for (const number of taken) {
    if (typeof number === "number" && number >= next) {
      next = number + 1;
    }
  }
  return isRaw(element) ? { ...element, tmxId: next } : element;
}

/**
 * Reads the element a path segment names inside an array.
 *
 * @param array - the array
 * @param segment - the segment
 * @returns the element, or `undefined`
 */
function elementAt(array: unknown, segment: JsonPathSegment | undefined): unknown {
  if (!Array.isArray(array) || segment === undefined) {
    return undefined;
  }
  if (typeof segment === "number") {
    return array[segment];
  }
  if (typeof segment === "object") {
    const key = segment.key ?? "id";
    return array.find((element: unknown) => isRaw(element) && element[key] === segment.id);
  }
  return undefined;
}

/**
 * Returns the value of a path segment that names an element: its key value or its position.
 *
 * @param segment - the segment
 * @returns the value as text
 */
function idOf(segment: JsonPathSegment | undefined): string {
  return typeof segment === "object" ? String(segment.id) : String(segment ?? "");
}

/** The fields of a tile that have a name of their own in the notices. */
const TILE_FIELDS: Readonly<Record<string, string>> = {
  probability: "probability",
  type: "className",
  animation: "animation",
  collision: "collision",
  payloads: "payloads",
  image: "image",
};

/**
 * Names a place of a tileset for people, such as "Probability of tile 12", in the interface language.
 *
 * @param path - the place
 * @param content - the tileset the place is in
 * @param context - the language
 * @returns the name
 */
export function describeTilesetPlace(path: JsonPath, content: unknown, context: ContentContext): string {
  const say = (key: string, values?: Record<string, string>): string => messages.translate(`tilesetEdit.place.${key}` as never, values as never, context.language);
  const tileset = isRaw(content) ? content : {};
  const [first, second, third, fourth] = path;
  if (first === "tiles" && second !== undefined) {
    const id = idOf(second);
    if (third === undefined) {
      return say("tile", { id });
    }
    if (third === "properties") {
      return fourth === undefined ? say("tileProperties", { id }) : say("tileProperty", { id, name: idOf(fourth) });
    }
    const field = TILE_FIELDS[String(third)];
    return say(field === undefined ? "tile" : `field.${field}`, { id });
  }
  if (first === "wangSets" && second === undefined) {
    return say("sets");
  }
  if (first === "wangSets" && second !== undefined) {
    const set = elementAt(tileset.wangSets, second);
    const name = isRaw(set) && typeof set.name === "string" && set.name !== "" ? set.name : String(Number(idOf(second)) + 1);
    if (third === "tiles" && fourth !== undefined) {
      return say("marks", { id: idOf(fourth), set: name });
    }
    if (third === "colors" && fourth !== undefined) {
      const color = isRaw(set) ? elementAt(set.colors, fourth) : undefined;
      return say("terrain", { name: isRaw(color) && typeof color.name === "string" ? color.name : String(Number(idOf(fourth)) + 1), set: name });
    }
    return say("set", { set: name });
  }
  if (first === "properties") {
    return second === undefined ? say("tilesetProperties") : say("tilesetProperty", { name: idOf(second) });
  }
  return say("tileset");
}

/**
 * Lists the terrains of terrain sets, by set name and terrain name.
 *
 * @param sets - the stored terrain sets
 * @returns the set name and the terrain name of every terrain
 */
function terrainsOf(sets: unknown): string[] {
  return (Array.isArray(sets) ? sets : []).flatMap((set: unknown) =>
    isRaw(set) && Array.isArray(set.colors) ? set.colors.map((color: unknown) => (isRaw(color) && typeof color.name === "string" ? color.name : "")) : [],
  );
}

/**
 * Lists the terrain marks of terrain sets, each as its set, tile and marks.
 *
 * @param sets - the stored terrain sets
 * @returns one entry per marked tile
 */
function marksOf(sets: unknown): string[] {
  return (Array.isArray(sets) ? sets : []).flatMap((set: unknown, index: number) =>
    isRaw(set) && Array.isArray(set.tiles) ? set.tiles.map((tile: unknown) => (isRaw(tile) ? `${String(index)}:${String(tile.tileId)}:${String(tile.wangId)}` : "")) : [],
  );
}

/**
 * Says what putting a person's version of the terrain sets back over the current one does, such as "brings in Sand
 * and 2 marks, and removes Lava and 4 marks".
 *
 * @param path - the place
 * @param current - the terrain sets now
 * @param mine - the person's version
 * @param context - the language
 * @param content - the person's version of the tileset, which names the terrains of a tile's marks
 * @returns the words, or `undefined` for a place other than the terrain sets or a tile's marks, or when nothing would
 *   change
 */
export function describeTilesetChange(path: JsonPath, current: unknown, mine: unknown, context: ContentContext, content?: unknown): string | undefined {
  if (path[0] === "wangSets" && path[2] === "tiles" && path.length >= 4) {
    return describeMarks(path, current, mine, context, content);
  }
  if (path.length !== 1 || path[0] !== "wangSets") {
    return undefined;
  }
  const say = (key: string, values?: Record<string, unknown>): string => messages.translate(`tilesetEdit.useMine.${key}` as never, values as never, context.language);
  const terrainsNow = terrainsOf(current);
  const terrainsMine = terrainsOf(mine);
  const back = terrainsMine.filter((name) => !terrainsNow.includes(name));
  const gone = terrainsNow.filter((name) => !terrainsMine.includes(name));
  const marksMine = new Set(marksOf(mine));
  const marksNow = new Set(marksOf(current));
  const marksGone = [...marksNow].filter((mark) => !marksMine.has(mark)).length;
  const marksBack = [...marksMine].filter((mark) => !marksNow.has(mark)).length;
  const list = (items: readonly string[]): string => (items.length < 2 ? items.join("") : `${items.slice(0, -1).join(say("comma"))}${say("and")}${items.at(-1) ?? ""}`);
  const brought = [...back, ...(marksBack > 0 ? [say("marks", { count: marksBack })] : [])];
  const removed = [...gone, ...(marksGone > 0 ? [say("marks", { count: marksGone })] : [])];
  const parts = [...(brought.length > 0 ? [say("bringsIn", { list: list(brought) })] : []), ...(removed.length > 0 ? [say("removes", { list: list(removed) })] : [])];
  return parts.length === 0 ? undefined : parts.join(say("also"));
}

/**
 * Says what putting a person's marks of one tile back over the current ones does, place by place with the terrains'
 * names, such as "sets top right to Sand and top left to no terrain".
 *
 * @param path - the place: a tile's marks in a terrain set, or their wang id
 * @param current - the marks now
 * @param mine - the person's marks
 * @param context - the language
 * @param content - the person's version of the tileset, for the names of the set's terrains
 * @returns the words, or `undefined` when the marks cannot be read or would not change
 */
function describeMarks(path: JsonPath, current: unknown, mine: unknown, context: ContentContext, content: unknown): string | undefined {
  const say = (key: string, values?: Record<string, unknown>): string => messages.translate(`tilesetEdit.useMine.${key}` as never, values as never, context.language);
  const ids = (value: unknown): number[] | null => {
    const text = isRaw(value) ? value.wangId : value;
    if (value === undefined) {
      return [0, 0, 0, 0, 0, 0, 0, 0];
    }
    return typeof text === "string" ? text.split(",").map(Number) : Array.isArray(text) ? text.map(Number) : null;
  };
  const now = ids(current);
  const wanted = ids(mine);
  if (now === null || wanted === null) {
    return undefined;
  }
  const set = elementAt(isRaw(content) ? content.wangSets : undefined, path[1]);
  const names = isRaw(set) && Array.isArray(set.colors) ? set.colors.map((color: unknown) => (isRaw(color) && typeof color.name === "string" ? color.name : "")) : [];
  const items = WANG_PLACES.flatMap((place, index) => {
    const terrain = wanted[index] ?? 0;
    if (terrain === (now[index] ?? 0)) {
      return [];
    }
    const name = terrain === 0 ? say("noTerrain") : (names[terrain - 1] ?? String(terrain));
    const word = messages.translate(`tilesetEdit.terrain.places.${place}` as never, undefined as never, context.language);
    // English names a place inside a sentence in lower case; German and Japanese keep it as it is.
    return [say("placeTo", { place: context.language === "en" ? word.toLowerCase() : word, name })];
  });
  if (items.length === 0) {
    return undefined;
  }
  const list = items.length < 2 ? items.join("") : `${items.slice(0, -1).join(say("comma"))}${say("and")}${items.at(-1) ?? ""}`;
  return say("sets", { list });
}
