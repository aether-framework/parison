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
 * Changes of a tileset document's stored content: a tile's class, probability, properties, animation, collision shapes
 * and contributed data, and the terrain sets (Tiled's wang sets) with their terrains and the corners and edges each
 * tile carries.
 *
 * @remarks
 * Every function is pure: it takes the stored content as the server encodes it and returns the next content, sharing
 * every part it did not change, and returns its argument itself when nothing changes, so the document's store records
 * no step. Fields the view does not know, such as the forms that keep a file's own way of writing, pass through
 * untouched. The result is what Tiled itself keeps: tiles in the order of their ids, a tile that no longer carries
 * anything left out (Tiled writes no `<tile>` for it), terrain tiles in the order of their ids and without a tile whose
 * corners and edges are all empty.
 *
 * @packageDocumentation
 */

/** A JSON object of the stored content. */
export type Raw = Readonly<Record<string, unknown>>;

/** A frame of an animation as stored. */
export interface RawFrame {
  /** The local id of the tile shown. */
  readonly tileId: number;
  /** How long it shows, in milliseconds. */
  readonly duration: number;
}

/** The kinds of terrain sets, as Tiled names them. */
export type WangSetType = "corner" | "edge" | "mixed";

/** The kinds of terrain sets, in Tiled's order. */
export const WANG_SET_TYPES: readonly WangSetType[] = ["corner", "edge", "mixed"];

/**
 * The places of a tile a terrain can be marked on, in the order of Tiled's wang id: the top edge, then clockwise.
 */
export const WANG_PLACES = ["top", "topRight", "right", "bottomRight", "bottom", "bottomLeft", "left", "topLeft"] as const;

/** One place of a tile a terrain can be marked on. */
export type WangPlace = (typeof WANG_PLACES)[number];

/** The places of the corners, by their index in a wang id. */
export const CORNERS: readonly number[] = [1, 3, 5, 7];

/** The places of the edges, by their index in a wang id. */
export const EDGES: readonly number[] = [0, 2, 4, 6];

/** The most terrains a set holds, as in Tiled. */
export const MAX_WANG_COLORS = 254;

/**
 * Reads a JSON object, or an empty one for anything else.
 *
 * @param value - the value
 * @returns the object
 */
function object(value: unknown): Raw {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Raw) : {};
}

/**
 * Reads a JSON array, or an empty one for anything else.
 *
 * @param value - the value
 * @returns the array
 */
function array(value: unknown): readonly unknown[] {
  return Array.isArray(value) ? value : [];
}

/**
 * Returns the stored tiles of a tileset.
 *
 * @param content - the stored tileset
 * @returns its tiles
 */
export function tilesOf(content: unknown): readonly Raw[] {
  return array(object(content).tiles).map(object);
}

/**
 * Returns the stored tile with an id, if the tileset keeps one.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @returns the tile, or `undefined` when the tileset keeps nothing for it
 */
export function storedTile(content: unknown, id: number): Raw | undefined {
  return tilesOf(content).find((tile) => tile.id === id);
}

/**
 * Tells whether a stored tile carries anything Tiled would write, or a contributed payload.
 *
 * @param tile - the stored tile
 * @returns whether it does
 */
function carries(tile: Raw): boolean {
  return (
    (typeof tile.type === "string" && tile.type !== "") ||
    (typeof tile.probability === "number" && tile.probability !== 1) ||
    array(tile.properties).length > 0 ||
    tile.image !== undefined ||
    tile.collision !== undefined ||
    tile.rect !== undefined ||
    array(tile.animation).length > 0 ||
    array(tile.payloads).length > 0
  );
}

/**
 * Changes one tile: creates it when the tileset keeps nothing for it yet, keeps the tiles in the order of their ids,
 * and leaves it out when it carries nothing any more.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param update - computes the next tile from the current one, without modifying it
 * @returns the next content, or `content` itself when the tile did not change
 */
export function withTile(content: unknown, id: number, update: (tile: Raw) => Raw): Raw {
  const tileset = object(content);
  const tiles = tilesOf(tileset);
  const index = tiles.findIndex((tile) => tile.id === id);
  const before = index < 0 ? { id, type: "", probability: 1, properties: [], animation: [] } : (tiles[index] as Raw);
  const after = update(before);
  if (after === before) {
    return tileset;
  }
  const kept = carries(after);
  if (index < 0) {
    if (!kept) {
      return tileset;
    }
    const next = [...tiles, after].sort((a, b) => Number(a.id) - Number(b.id));
    return { ...tileset, tiles: next };
  }
  const next = kept ? tiles.map((tile, at) => (at === index ? after : tile)) : tiles.filter((_, at) => at !== index);
  return { ...tileset, tiles: next };
}

/**
 * Sets a tile's class.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param className - the class; empty for none
 * @returns the next content
 */
export function setTileClass(content: unknown, id: number, className: string): Raw {
  return withTile(content, id, (tile) => ((tile.type ?? "") === className ? tile : { ...tile, type: className }));
}

/**
 * Sets the chance the terrain brush and random painting pick a tile, relative to the others they choose from.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param probability - the chance, a finite number of at least 0; 1 is the default
 * @returns the next content
 * @throws RangeError if `probability` is negative or not finite
 */
export function setProbability(content: unknown, id: number, probability: number): Raw {
  if (!Number.isFinite(probability) || probability < 0) {
    throw new RangeError(`A tile's probability is a finite number of at least 0, not ${probability}`);
  }
  return withTile(content, id, (tile) => ((tile.probability ?? 1) === probability ? tile : { ...tile, probability }));
}

/**
 * Replaces a tile's custom properties.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param properties - the properties as stored
 * @returns the next content
 */
export function setTileProperties(content: unknown, id: number, properties: readonly unknown[]): Raw {
  return withTile(content, id, (tile) => (tile.properties === properties ? tile : { ...tile, properties }));
}

/**
 * Returns a tile's animation as stored.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @returns the frames, none for a still tile
 */
export function animationOf(content: unknown, id: number): readonly RawFrame[] {
  return array(storedTile(content, id)?.animation)
    .map(object)
    .map((frame) => ({ tileId: Number(frame.tileId), duration: Number(frame.duration) }));
}

/**
 * Returns a tile's collision shapes as stored.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @returns the shapes in their order, none for a tile without a group
 */
export function collisionOf(content: unknown, id: number): readonly Raw[] {
  return array(object(storedTile(content, id)?.collision).objects).map(object);
}

/**
 * Finds a frame of an animation by what a frame is recognized by: the tile it shows, and its place among the frames
 * that show the same tile. Frames have no id in Tiled's file.
 *
 * @param frames - the frames
 * @param tileId - the tile the frame shows
 * @param nth - how many frames showing the same tile stand before it
 * @returns the frame's position, or -1 when there is none
 */
export function frameAt(frames: readonly RawFrame[], tileId: number, nth: number): number {
  let seen = 0;
  for (const [index, frame] of frames.entries()) {
    if (frame.tileId === tileId && seen++ === nth) {
      return index;
    }
  }
  return -1;
}

/**
 * Replaces a tile's animation; no frames make it a still tile again.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param frames - the frames, each a tile of the tileset and a duration of at least 0 ms
 * @returns the next content
 * @throws RangeError if a frame names a negative tile or duration
 */
export function setAnimation(content: unknown, id: number, frames: readonly RawFrame[]): Raw {
  for (const frame of frames) {
    if (!Number.isInteger(frame.tileId) || frame.tileId < 0 || !Number.isInteger(frame.duration) || frame.duration < 0) {
      throw new RangeError("A frame names a tile id and a duration in whole milliseconds, both at least 0");
    }
  }
  return withTile(content, id, (tile) => {
    const current = array(tile.animation).map(object);
    const same = current.length === frames.length && current.every((frame, index) => frame.tileId === frames[index]?.tileId && frame.duration === frames[index]?.duration);
    if (same) {
      return tile;
    }
    // A frame keeps its own stored fields (the file's way of writing it) while it is unchanged.
    const next = frames.map((frame, index) => {
      const old = current[index];
      return old !== undefined && old.tileId === frame.tileId && old.duration === frame.duration ? old : { tileId: frame.tileId, duration: frame.duration };
    });
    return { ...tile, animation: next };
  });
}

/**
 * Replaces the collision shapes of a tile (Tiled's object group of a tile); no shapes remove the group.
 *
 * @remarks
 * A tile without a group gets one as Tiled's collision editor makes it: drawn in index order, without a layer id. An
 * object without a Tiled id gets the next free one of the group, counted from 1, as Tiled numbers a tile's objects.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param objects - the shapes as stored, in their order
 * @param newLayerId - returns a stable id for a new group
 * @returns the next content
 */
export function setCollision(content: unknown, id: number, objects: readonly Raw[], newLayerId: () => string): Raw {
  return withTile(content, id, (tile) => {
    if (objects.length === 0) {
      if (tile.collision === undefined) {
        return tile;
      }
      return without(tile, "collision");
    }
    const collision = object(tile.collision);
    const current = array(collision.objects);
    if (current.length === objects.length && current.every((entry, index) => entry === objects[index])) {
      return tile;
    }
    let next = 1;
    for (const entry of objects) {
      if (typeof entry.tmxId === "number" && entry.tmxId >= next) {
        next = entry.tmxId + 1;
      }
    }
    const numbered = objects.map((entry) => (typeof entry.tmxId === "number" && entry.tmxId > 0 ? entry : { ...entry, tmxId: next++ }));
    const layer = tile.collision === undefined ? newCollisionLayer(newLayerId()) : collision.layer;
    return { ...tile, collision: { ...collision, layer, objects: numbered } };
  });
}

/**
 * Returns the object layer of a new collision group, as the server stores it.
 *
 * @param id - the stable id
 * @returns the layer
 */
function newCollisionLayer(id: string): Raw {
  return {
    id,
    tmxId: 0,
    kind: "OBJECTS",
    name: "",
    className: "",
    width: 0,
    height: 0,
    visible: true,
    locked: false,
    opacity: 1,
    offsetX: 0,
    offsetY: 0,
    parallaxX: 1,
    parallaxY: 1,
    properties: [],
    drawOrder: "index",
    repeatX: false,
    repeatY: false,
    layers: [],
  };
}

/**
 * Returns a tile's payload of a contributed type, if it carries one.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param type - the payload type, such as `core.glazz2d:mask`
 * @returns the stored payload (`{ $payload, version, data }`), or `undefined`
 */
export function payloadOf(content: unknown, id: number, type: string): Raw | undefined {
  const tile = storedTile(content, id);
  return tile === undefined ? undefined : array(tile.payloads).map(object).find((payload) => payload.$payload === type);
}

/**
 * Sets or removes a tile's payload of a contributed type.
 *
 * @param content - the stored tileset
 * @param id - the local id
 * @param type - the payload type
 * @param version - the data version the data is in, at least 1
 * @param data - the data, or `null` to remove the payload
 * @returns the next content
 * @throws RangeError if `version` is not a whole number of at least 1
 */
export function setPayload(content: unknown, id: number, type: string, version: number, data: unknown): Raw {
  if (!Number.isInteger(version) || version < 1) {
    throw new RangeError(`A payload's data version is a whole number of at least 1, not ${version}`);
  }
  return withTile(content, id, (tile) => {
    const payloads = array(tile.payloads).map(object);
    const index = payloads.findIndex((payload) => payload.$payload === type);
    if (data === null) {
      if (index < 0) {
        return tile;
      }
      const rest = payloads.filter((_, at) => at !== index);
      if (rest.length > 0) {
        return { ...tile, payloads: rest };
      }
      return without(tile, "payloads");
    }
    const entry = { $payload: type, version, data };
    const old = payloads[index];
    if (old !== undefined && old.version === version && JSON.stringify(old.data) === JSON.stringify(data)) {
      return tile;
    }
    return { ...tile, payloads: index < 0 ? [...payloads, entry] : payloads.map((payload, at) => (at === index ? entry : payload)) };
  });
}

// ---------------------------------------------------------------------------------------------------------------
// Terrain sets

/**
 * Returns the stored terrain sets of a tileset.
 *
 * @param content - the stored tileset
 * @returns the sets
 */
export function wangSetsOf(content: unknown): readonly Raw[] {
  return array(object(content).wangSets).map(object);
}

/**
 * Reads a wang id as Tiled writes it: eight numbers separated by commas, the terrain of each place (0 for none).
 *
 * @param text - the text
 * @returns the eight numbers; a text of another shape reads as no terrain anywhere
 */
export function parseWangId(text: unknown): number[] {
  if (typeof text !== "string") {
    return [0, 0, 0, 0, 0, 0, 0, 0];
  }
  const parts = text.split(",").map((part) => Number(part.trim()));
  return parts.length === 8 && parts.every((part) => Number.isInteger(part) && part >= 0 && part <= MAX_WANG_COLORS) ? parts : [0, 0, 0, 0, 0, 0, 0, 0];
}

/**
 * Writes a wang id as Tiled does.
 *
 * @param ids - the eight terrains
 * @returns the text
 */
export function formatWangId(ids: readonly number[]): string {
  return ids.join(",");
}

/**
 * Returns the terrains a tile carries in a set.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param tileId - the local id
 * @returns the eight terrains, 0 where it carries none
 */
export function wangIdOf(content: unknown, set: number, tileId: number): number[] {
  const tile = array(wangSetsOf(content)[set]?.tiles).map(object).find((entry) => entry.tileId === tileId);
  return parseWangId(tile?.wangId);
}

/**
 * Changes one terrain set.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param update - computes the next set from the current one, without modifying it
 * @returns the next content, or `content` itself when the set did not change or does not exist
 */
function withWangSet(content: unknown, set: number, update: (current: Raw) => Raw): Raw {
  const tileset = object(content);
  const sets = wangSetsOf(tileset);
  const current = sets[set];
  if (current === undefined) {
    return tileset;
  }
  const next = update(current);
  return next === current ? tileset : { ...tileset, wangSets: sets.map((entry, index) => (index === set ? next : entry)) };
}

/**
 * Adds a terrain set at the end, without terrains.
 *
 * @param content - the stored tileset
 * @param name - the name
 * @param type - corner, edge or mixed
 * @returns the next content
 */
export function addWangSet(content: unknown, name: string, type: WangSetType): Raw {
  const tileset = object(content);
  return { ...tileset, wangSets: [...wangSetsOf(tileset), { name, className: "", type, tile: -1, properties: [], colors: [], tiles: [] }] };
}

/**
 * Removes a terrain set and the marks of every tile in it.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @returns the next content
 */
export function removeWangSet(content: unknown, set: number): Raw {
  const tileset = object(content);
  const sets = wangSetsOf(tileset);
  return set < 0 || set >= sets.length ? tileset : { ...tileset, wangSets: sets.filter((_, index) => index !== set) };
}

/**
 * Renames a terrain set or chooses the tile that shows it.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param changes - the new name, or the local id of the tile that shows it (-1 for none)
 * @returns the next content
 */
export function updateWangSet(content: unknown, set: number, changes: { readonly name?: string; readonly tile?: number }): Raw {
  return withWangSet(content, set, (current) => {
    const name = changes.name ?? current.name;
    const tile = changes.tile ?? current.tile;
    return name === current.name && tile === current.tile ? current : { ...current, name, tile };
  });
}

/**
 * Changes a terrain set's kind. Every mark stays stored, as Tiled keeps them: the kind only says which places count,
 * so marks of places the new kind has none for are not shown or used, and come back when the kind changes back.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param type - the new kind
 * @returns the next content
 */
export function setWangSetType(content: unknown, set: number, type: WangSetType): Raw {
  return withWangSet(content, set, (current) => (current.type === type ? current : { ...current, type }));
}

/**
 * Returns a stored entry without the form of the file it was read from, since its values changed.
 *
 * @param entry - the entry
 * @returns the entry without `form`
 */
function withoutForm(entry: Raw): Raw {
  return entry.form === undefined ? entry : without(entry, "form");
}

/**
 * Returns a stored object without one field.
 *
 * @param entry - the object
 * @param field - the field
 * @returns a copy without the field
 */
function without(entry: Raw, field: string): Raw {
  return Object.fromEntries(Object.entries(entry).filter(([key]) => key !== field));
}

/**
 * Adds a terrain to a set.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param name - the terrain's name
 * @param color - its color as Tiled writes it, such as `#ff0000`
 * @returns the next content
 * @throws RangeError if the set holds 254 terrains already
 */
export function addWangColor(content: unknown, set: number, name: string, color: string): Raw {
  return withWangSet(content, set, (current) => {
    const colors = array(current.colors);
    if (colors.length >= MAX_WANG_COLORS) {
      throw new RangeError(`A terrain set holds at most ${MAX_WANG_COLORS} terrains`);
    }
    return { ...current, colors: [...colors, { name, className: "", color, tile: -1, probability: 1, properties: [] }] };
  });
}

/**
 * Changes a terrain of a set.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param color - the terrain's number, from 1
 * @param changes - the new name, color, probability or showing tile
 * @returns the next content
 */
export function updateWangColor(
  content: unknown,
  set: number,
  color: number,
  changes: { readonly name?: string; readonly color?: string; readonly probability?: number; readonly tile?: number },
): Raw {
  return withWangSet(content, set, (current) => {
    const colors = array(current.colors).map(object);
    const old = colors[color - 1];
    if (old === undefined) {
      return current;
    }
    const next: Raw = { ...old, ...changes };
    if (Object.keys(changes).every((key) => old[key] === next[key])) {
      return current;
    }
    return { ...current, colors: colors.map((entry, index) => (index === color - 1 ? next : entry)) };
  });
}

/**
 * Removes a terrain from a set, as Tiled does: marks of it are cleared and the terrains after it move down by one.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param color - the terrain's number, from 1
 * @returns the next content
 */
export function removeWangColor(content: unknown, set: number, color: number): Raw {
  return withWangSet(content, set, (current) => {
    const colors = array(current.colors);
    if (color < 1 || color > colors.length) {
      return current;
    }
    const tiles = array(current.tiles)
      .map(object)
      .map((tile) => {
        const ids = parseWangId(tile.wangId);
        if (!ids.some((id) => id >= color)) {
          return tile;
        }
        return { ...withoutForm(tile), wangId: formatWangId(ids.map((id) => (id === color ? 0 : id > color ? id - 1 : id))) };
      })
      .filter((tile) => parseWangId(tile.wangId).some((id) => id !== 0));
    return { ...current, colors: colors.filter((_, index) => index !== color - 1), tiles };
  });
}

/**
 * Sets the terrains a tile carries in a set; a tile with no terrain anywhere is left out of the set. Tiles stay in
 * the order of their ids, as Tiled writes them.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param tileId - the local id
 * @param ids - the eight terrains, 0 for none
 * @returns the next content
 * @throws RangeError if `ids` does not hold eight terrains of the set
 */
export function setWangId(content: unknown, set: number, tileId: number, ids: readonly number[]): Raw {
  return withWangSet(content, set, (current) => {
    const count = array(current.colors).length;
    if (ids.length !== 8 || ids.some((id) => !Number.isInteger(id) || id < 0 || id > count)) {
      throw new RangeError(`A tile's terrains are eight numbers from 0 to ${count}`);
    }
    const tiles = array(current.tiles).map(object);
    const index = tiles.findIndex((tile) => tile.tileId === tileId);
    const text = formatWangId(ids);
    const empty = ids.every((id) => id === 0);
    if (index < 0) {
      if (empty) {
        return current;
      }
      return { ...current, tiles: [...tiles, { tileId, wangId: text }].sort((a, b) => Number(a.tileId) - Number(b.tileId)) };
    }
    const old = tiles[index] as Raw;
    if (empty) {
      return { ...current, tiles: tiles.filter((_, at) => at !== index) };
    }
    return old.wangId === text ? current : { ...current, tiles: tiles.map((tile, at) => (at === index ? { ...withoutForm(tile), wangId: text } : tile)) };
  });
}

/**
 * Returns the places a kind of terrain set marks.
 *
 * @param type - the kind
 * @returns the indexes of the places in a wang id
 */
export function placesOf(type: WangSetType): readonly number[] {
  return type === "corner" ? CORNERS : type === "edge" ? EDGES : [0, 1, 2, 3, 4, 5, 6, 7];
}

/** What the patterns view shows of a terrain set. */
export interface WangPatterns {
  /** How many combinations a complete set has. */
  readonly total: number;
  /** How many of them a tile carries. */
  readonly covered: number;
  /** The combinations no tile carries, each as eight terrains, at most `limit` of them; empty when none are listed. */
  readonly missing: readonly (readonly number[])[];
  /** Whether more combinations are missing than are listed. */
  readonly more: boolean;
}

/**
 * Lists the combinations of a terrain set's terrains that no tile carries, as Tiled's patterns view shows them: every
 * way the set's places can each hold one of its terrains.
 *
 * @remarks
 * A mixed set of n terrains has n^8 combinations, so the count is exact but at most `limit` missing ones are listed.
 * Tiles are compared as marked; flipped and turned tiles are not counted.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param limit - how many missing combinations to list at most
 * @returns the patterns, or `null` for a set without terrains
 */
export function patternsOf(content: unknown, set: number, limit = 256): WangPatterns | null {
  const stored = wangSetsOf(content)[set];
  const count = array(stored?.colors).length;
  if (stored === undefined || count === 0) {
    return null;
  }
  const type = (WANG_SET_TYPES as readonly unknown[]).includes(stored.type) ? (stored.type as WangSetType) : "mixed";
  const places = placesOf(type);
  const total = count ** places.length;
  const have = new Set<number>();
  for (const tile of array(stored.tiles).map(object)) {
    const ids = parseWangId(tile.wangId);
    if (places.every((place) => (ids[place] ?? 0) > 0)) {
      have.add(places.reduce((key, place) => key * count + ((ids[place] ?? 1) - 1), 0));
    }
  }
  const missing: number[][] = [];
  let more = false;
  // Walking every combination of a large mixed set would take long; past a few million the list stops at the limit.
  for (let key = 0; key < total; key++) {
    if (have.has(key)) {
      continue;
    }
    if (missing.length >= limit) {
      more = true;
      break;
    }
    const ids = [0, 0, 0, 0, 0, 0, 0, 0];
    let rest = key;
    for (let at = places.length - 1; at >= 0; at--) {
      ids[places[at] as number] = (rest % count) + 1;
      rest = Math.floor(rest / count);
    }
    missing.push(ids);
  }
  return { total, covered: have.size, missing, more };
}
