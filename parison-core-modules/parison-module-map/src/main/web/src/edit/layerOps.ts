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
 * The changes of the map's layer tree as Tiled makes them, on the head in the form the server stores it: adding,
 * removing, moving, duplicating and grouping layers, and changing a layer's settings.
 *
 * @remarks
 * Every function takes the stored head and returns a new one, leaving everything it does not change exactly as it was,
 * members it does not know included, so a later data version survives an edit. A layer is found by its stable id at
 * any depth of groups. A place in the tree is a parent group (`null` for the map itself) and an index in its list of
 * layers, which is stored bottom first, as Tiled writes it; the panel shows the list the other way round.
 *
 * A new layer gets the map's next Tiled id and raises it, as Tiled numbers layers, and carries every member the
 * server's layer codec requires. A duplicate is a fresh layer: new stable and Tiled ids, Tiled's name ("Ground copy"),
 * and none of the original's file form, so it is written as Tiled writes a new layer.
 *
 * @packageDocumentation
 */

/** A JSON object as stored. */
type Json = Readonly<Record<string, unknown>>;

/** The kinds of layers a person adds, as the server stores them. */
export type NewLayerKind = "TILES" | "OBJECTS" | "IMAGE" | "GROUP";

/** A place in the layer tree: a group, or the map itself, and an index in its list, bottom first. */
export interface LayerPlace {
  /** The group, or `null` for the map's own list. */
  readonly parent: string | null;
  /** The index in the list, 0 at the bottom. */
  readonly index: number;
}

/** A layer found in the head, with where it is. */
export interface FoundLayer {
  /** The layer as stored. */
  readonly layer: Json;
  /** Where it is. */
  readonly place: LayerPlace;
}

/**
 * Returns a value as an object, or `null`.
 *
 * @param value - the value
 * @returns the object, or `null` for anything else
 */
function asObject(value: unknown): Json | null {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Json) : null;
}

/**
 * Returns the list of layers of an object, the map's or a group's.
 *
 * @param holder - the map's head or a group
 * @returns the list, empty when there is none
 */
function listOf(holder: Json): readonly unknown[] {
  const layers = holder["layers"];
  return Array.isArray(layers) ? layers : [];
}

/**
 * Returns the stable id of a stored layer.
 *
 * @param layer - the layer
 * @returns its id, or `null`
 */
function idOf(layer: unknown): string | null {
  const id = asObject(layer)?.["id"];
  return typeof id === "string" ? id : null;
}

/**
 * Finds a layer by its stable id.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @returns the layer and its place, or `null`
 */
export function findLayer(head: unknown, layerId: string): FoundLayer | null {
  const root = asObject(head);
  if (root === null) {
    return null;
  }
  const walk = (holder: Json, parent: string | null): FoundLayer | null => {
    const list = listOf(holder);
    for (let index = 0; index < list.length; index++) {
      const layer = asObject(list[index]);
      if (layer === null) {
        continue;
      }
      if (layer["id"] === layerId) {
        return { layer, place: { parent, index } };
      }
      const inner = walk(layer, idOf(layer));
      if (inner !== null) {
        return inner;
      }
    }
    return null;
  };
  return walk(root, null);
}

/**
 * Lists every layer of the head, groups before what they hold.
 *
 * @param head - the head as stored
 * @returns the layers with their places
 */
export function allLayers(head: unknown): FoundLayer[] {
  const out: FoundLayer[] = [];
  const walk = (holder: Json, parent: string | null): void => {
    listOf(holder).forEach((entry, index) => {
      const layer = asObject(entry);
      if (layer !== null) {
        out.push({ layer, place: { parent, index } });
        walk(layer, idOf(layer));
      }
    });
  };
  const root = asObject(head);
  if (root !== null) {
    walk(root, null);
  }
  return out;
}

/**
 * Returns the head with the list of one holder replaced.
 *
 * @param head - the head as stored
 * @param parent - the group, or `null` for the map's own list
 * @param update - computes the new list from the old one
 * @returns the new head, or `null` when the group is not in the head or is no group
 */
function withList(head: unknown, parent: string | null, update: (list: readonly unknown[]) => unknown[]): unknown {
  const root = asObject(head);
  if (root === null) {
    return null;
  }
  if (parent === null) {
    return { ...root, layers: update(listOf(root)) };
  }
  const found = findLayer(head, parent);
  if (found === null || found.layer["kind"] !== "GROUP") {
    return null;
  }
  return replaceLayer(head, parent, { ...found.layer, layers: update(listOf(found.layer)) });
}

/**
 * Returns the head with one layer replaced, wherever it is.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @param next - its new stored form
 * @returns the new head, or `null` when the layer is not in the head
 */
function replaceLayer(head: unknown, layerId: string, next: Json): unknown {
  const root = asObject(head);
  if (root === null) {
    return null;
  }
  let found = false;
  const walk = (list: readonly unknown[]): unknown[] =>
    list.map((entry) => {
      if (found) {
        return entry;
      }
      const layer = asObject(entry);
      if (layer === null) {
        return entry;
      }
      if (layer["id"] === layerId) {
        found = true;
        return next;
      }
      if (Array.isArray(layer["layers"])) {
        const inner = walk(layer["layers"] as unknown[]);
        return found ? { ...layer, layers: inner } : entry;
      }
      return entry;
    });
  const layers = walk(listOf(root));
  return found ? { ...root, layers } : null;
}

/**
 * Returns the Tiled id the next new layer gets: the map's next id, raised past every id in use, and at least 1.
 *
 * @param head - the head as stored
 * @returns the id
 */
export function nextTmxId(head: unknown): number {
  const stored = asObject(head)?.["nextLayerId"];
  let next = typeof stored === "number" && Number.isInteger(stored) ? stored : 0;
  for (const { layer } of allLayers(head)) {
    const tmxId = layer["tmxId"];
    if (typeof tmxId === "number" && tmxId >= next) {
      next = tmxId + 1;
    }
  }
  return Math.max(1, next);
}

/**
 * Returns the head with its next layer id counted on past one used.
 *
 * @param head - the head as stored
 * @param used - the Tiled id just given
 * @returns the new head
 */
function countedOn(head: unknown, used: number): unknown {
  const root = asObject(head);
  if (root === null) {
    return head;
  }
  const stored = root["nextLayerId"];
  return typeof stored === "number" && stored > used ? root : { ...root, nextLayerId: used + 1 };
}

/**
 * Counts the layers of one kind in the whole tree, as Tiled counts them to name a new layer.
 *
 * @param head - the head as stored
 * @param kind - the kind
 * @returns how many there are
 */
export function countOfKind(head: unknown, kind: NewLayerKind): number {
  return allLayers(head).filter((entry) => entry.layer["kind"] === kind).length;
}

/**
 * Builds a new, empty layer in the form the server stores it, with every member its codec requires.
 *
 * @remarks
 * A tile layer is as large as the map and writes its cells as CSV, as Tiled's new layers do; the other kinds have no
 * size. Nothing optional is set, so the file gets exactly the attributes Tiled writes for a new layer.
 *
 * @param head - the head as stored, for the map's size
 * @param kind - the kind
 * @param id - the new layer's stable id
 * @param tmxId - its Tiled id
 * @param name - its name
 * @returns the layer
 */
export function newLayer(head: unknown, kind: NewLayerKind, id: string, tmxId: number, name: string): Json {
  const root = asObject(head) ?? {};
  const tiles = kind === "TILES";
  const width = tiles && typeof root["width"] === "number" ? root["width"] : 0;
  const height = tiles && typeof root["height"] === "number" ? root["height"] : 0;
  return {
    id,
    tmxId,
    kind,
    name,
    className: "",
    width,
    height,
    visible: true,
    locked: false,
    opacity: 1,
    offsetX: 0,
    offsetY: 0,
    parallaxX: 1,
    parallaxY: 1,
    properties: [],
    ...(tiles ? { data: { encoding: "csv", chunks: [], kept: [] } } : {}),
    repeatX: false,
    repeatY: false,
    layers: [],
  };
}

/**
 * Tells whether a place exists in the head: its group is there and is a group, and its index lies within the list
 * (at its end included).
 *
 * @param head - the head as stored
 * @param place - the place
 * @returns `true` when a layer can be put there
 */
function placeExists(head: unknown, place: LayerPlace): boolean {
  if (place.parent === null) {
    const root = asObject(head);
    return root !== null && place.index >= 0 && place.index <= listOf(root).length;
  }
  const group = findLayer(head, place.parent);
  return group !== null && group.layer["kind"] === "GROUP" && place.index >= 0 && place.index <= listOf(group.layer).length;
}

/**
 * Inserts a layer at a place, and counts the map's next layer id past its Tiled ids.
 *
 * @param head - the head as stored
 * @param layer - the layer, with a stable id the head does not have yet
 * @param place - where it goes; an index past the end puts it on top
 * @returns the new head, or `null` when the place's group is not in the head or the id is taken
 */
export function insertLayer(head: unknown, layer: Json, place: LayerPlace): unknown {
  const id = idOf(layer);
  if (id === null || findLayer(head, id) !== null) {
    return null;
  }
  for (const inner of allLayers({ layers: [layer] })) {
    const innerId = idOf(inner.layer);
    if (innerId !== id && innerId !== null && findLayer(head, innerId) !== null) {
      return null;
    }
  }
  const next = withList(head, place.parent, (list) => {
    const index = Math.max(0, Math.min(list.length, place.index));
    return [...list.slice(0, index), layer, ...list.slice(index)];
  });
  if (next === null) {
    return null;
  }
  let counted: unknown = next;
  for (const inner of allLayers({ layers: [layer] })) {
    const tmxId = inner.layer["tmxId"];
    if (typeof tmxId === "number" && tmxId > 0) {
      counted = countedOn(counted, tmxId);
    }
  }
  return counted;
}

/**
 * Finds a remembered place again: right above the layer that was below it, where that one still is in the same group;
 * else the same index, as far as the list reaches; and the map's own list when the group is gone.
 *
 * @param head - the head as stored
 * @param place - the place as it was
 * @param below - the layer that was right below, or `null`
 * @returns the place now
 */
export function placeAgain(head: unknown, place: LayerPlace, below: string | null): LayerPlace {
  const parentThere = place.parent === null || findLayer(head, place.parent)?.layer["kind"] === "GROUP";
  const parent = parentThere ? place.parent : null;
  if (below !== null) {
    const found = findLayer(head, below);
    if (found !== null && found.place.parent === parent) {
      return { parent, index: found.place.index + 1 };
    }
  }
  return { parent, index: parentThere ? place.index : Number.MAX_SAFE_INTEGER };
}

/**
 * Puts a removed layer back, and of a group whatever it held that the map does not have by now.
 *
 * @remarks
 * Parts of a removed group can be in the map already: the server keeps a layer whose objects documents use, and
 * another person can have brought one back. Such a layer stays as it is and where it is, and only what is still
 * missing comes back, into its group where that is there.
 *
 * @param head - the head as stored
 * @param layer - the layer as it was removed, with what it held
 * @param place - where it goes when it is missing itself
 * @returns the new head, the layer as the head has it now and the ids that came back, a group's layers included; or
 *   `null` when the layer and everything it held is there already or the place's group is not
 */
export function restoreLayer(head: unknown, layer: Json, place: LayerPlace): { readonly head: unknown; readonly layer: Json; readonly restored: readonly string[] } | null {
  const id = idOf(layer);
  if (id === null) {
    return null;
  }
  const restored: string[] = [];
  let next = head;
  const missing = (entry: unknown): boolean => {
    const inner = idOf(entry);
    return inner === null || findLayer(head, inner) === null;
  };
  // The layer without the inner layers the map has by now; those are looked through afterwards.
  const without = (entry: Json): Json =>
    Array.isArray(entry["layers"])
      ? { ...entry, layers: listOf(entry).filter(missing).map((inner) => (asObject(inner) === null ? inner : without(inner as Json))) }
      : entry;
  const visit = (entry: Json, where: LayerPlace): void => {
    const entryId = idOf(entry);
    if (entryId === null) {
      return;
    }
    if (findLayer(next, entryId) === null) {
      const bare = without(entry);
      const withIt = insertLayer(next, bare, where);
      if (withIt === null) {
        return;
      }
      next = withIt;
      restored.push(...allLayers({ layers: [bare] }).flatMap((each) => idOf(each.layer) ?? []));
    }
    let below: string | null = null;
    listOf(entry).forEach((inner, index) => {
      const object = asObject(inner);
      if (object !== null) {
        visit(object, placeAgain(next, { parent: entryId, index: below === null ? 0 : index }, below));
        below = idOf(object) ?? below;
      }
    });
  };
  visit(layer, place);
  const now = findLayer(next, id);
  return restored.length === 0 || now === null ? null : { head: next, layer: now.layer, restored };
}

/**
 * Removes a layer, and with a group what it holds.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @returns the new head, the removed layer and where it was, or `null` when it is not in the head
 */
export function removeLayer(head: unknown, layerId: string): { readonly head: unknown; readonly removed: FoundLayer } | null {
  const found = findLayer(head, layerId);
  if (found === null) {
    return null;
  }
  const next = withList(head, found.place.parent, (list) => list.filter((_, index) => index !== found.place.index));
  return next === null ? null : { head: next, removed: found };
}

/**
 * Moves a layer to another place, into or out of groups.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @param place - where it goes, its index counted in the target list without the layer itself
 * @returns the new head, or `null` when the layer or the target group is not there, or a group would go into itself
 */
export function moveLayer(head: unknown, layerId: string, place: LayerPlace): unknown {
  const found = findLayer(head, layerId);
  if (found === null) {
    return null;
  }
  if (place.parent !== null && (place.parent === layerId || allLayers({ layers: [found.layer] }).some((entry) => idOf(entry.layer) === place.parent))) {
    return null;
  }
  const removed = removeLayer(head, layerId);
  if (removed === null || !placeExists(removed.head, place)) {
    return null;
  }
  return withList(removed.head, place.parent, (list) => [...list.slice(0, place.index), found.layer, ...list.slice(place.index)]);
}

/**
 * Returns where Tiled's "Raise layer" (Ctrl+Shift+Up) puts a layer: up one in its list; into a group right above it,
 * at that group's bottom; or, at the top of a group, out of it, right above the group.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @returns the place, or `null` when the layer is already the topmost of the map
 */
export function raisedPlace(head: unknown, layerId: string): LayerPlace | null {
  const found = findLayer(head, layerId);
  if (found === null) {
    return null;
  }
  const siblings = found.place.parent === null ? listOf(asObject(head) ?? {}) : listOf(findLayer(head, found.place.parent)?.layer ?? {});
  const above = asObject(siblings[found.place.index + 1]);
  if (above !== null) {
    if (above["kind"] === "GROUP") {
      return { parent: idOf(above), index: 0 };
    }
    return { parent: found.place.parent, index: found.place.index + 1 };
  }
  if (found.place.parent === null) {
    return null;
  }
  const group = findLayer(head, found.place.parent);
  return group === null ? null : { parent: group.place.parent, index: group.place.index + 1 };
}

/**
 * Returns where Tiled's "Lower layer" (Ctrl+Shift+Down) puts a layer: down one in its list; into a group right below
 * it, at that group's top; or, at the bottom of a group, out of it, right below the group.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @returns the place, its index counted without the layer, or `null` when the layer is the bottommost of the map
 */
export function loweredPlace(head: unknown, layerId: string): LayerPlace | null {
  const found = findLayer(head, layerId);
  if (found === null) {
    return null;
  }
  const siblings = found.place.parent === null ? listOf(asObject(head) ?? {}) : listOf(findLayer(head, found.place.parent)?.layer ?? {});
  const below = asObject(siblings[found.place.index - 1]);
  if (below !== null) {
    if (below["kind"] === "GROUP") {
      return { parent: idOf(below), index: listOf(below).length };
    }
    return { parent: found.place.parent, index: found.place.index - 1 };
  }
  if (found.place.parent === null) {
    return null;
  }
  const group = findLayer(head, found.place.parent);
  return group === null ? null : { parent: group.place.parent, index: group.place.index };
}

/**
 * Changes settings of a layer: a member set to `undefined` is removed, as an unset tint is.
 *
 * @param head - the head as stored
 * @param layerId - the layer
 * @param fields - the members and their new values
 * @returns the new head, or `null` when the layer is not in the head
 */
export function setLayerFields(head: unknown, layerId: string, fields: Readonly<Record<string, unknown>>): unknown {
  const found = findLayer(head, layerId);
  if (found === null) {
    return null;
  }
  const merged: Record<string, unknown> = { ...found.layer, ...fields };
  const next = Object.fromEntries(Object.entries(merged).filter(([, value]) => value !== undefined));
  return replaceLayer(head, layerId, next);
}

/**
 * Copies a layer and what it holds as fresh layers: new stable and Tiled ids, without the original's file form.
 *
 * @param layer - the stored layer
 * @param ids - gives a new stable id per call
 * @param firstTmxId - the first Tiled id to give
 * @param name - the copy's name; the layers inside a group keep theirs
 * @returns the copy, the stable ids it maps (original to copy) and the next free Tiled id
 */
export function copyLayer(layer: Json, ids: () => string, firstTmxId: number, name: string): { readonly layer: Json; readonly mapping: ReadonlyMap<string, string>; readonly nextTmxId: number } {
  const mapping = new Map<string, string>();
  let tmxId = firstTmxId;
  const copy = (source: Json, top: boolean): Json => {
    const id = ids();
    const from = idOf(source);
    if (from !== null) {
      mapping.set(from, id);
    }
    const next: Record<string, unknown> = { ...structuredClone(source), id, tmxId: tmxId++ };
    if (top) {
      next["name"] = name;
    }
    delete next["form"];
    const data = asObject(source["data"]);
    if (data !== null) {
      // Tiled writes a copy's cells anew: its encoding stays, the original's chunks, kept texts and form do not.
      const fresh: Record<string, unknown> = { encoding: data["encoding"] ?? "csv", chunks: [], kept: [] };
      if (data["compression"] !== undefined) {
        fresh["compression"] = data["compression"];
      }
      next["data"] = fresh;
    }
    next["layers"] = listOf(source).flatMap((inner) => {
      const object = asObject(inner);
      return object === null ? [] : [copy(object, false)];
    });
    return next;
  };
  const result = copy(layer, true);
  return { layer: result, mapping, nextTmxId: tmxId };
}

/**
 * Tells whether two stored layers are the same, apart from where they are.
 *
 * @param left - one layer
 * @param right - the other
 * @returns `true` when they hold the same members and values
 */
export function sameLayer(left: unknown, right: unknown): boolean {
  return canonical(left) === canonical(right);
}

/**
 * Prints a value with sorted object members, so equal values print equally.
 *
 * @param value - the value
 * @returns the text
 */
function canonical(value: unknown): string {
  if (Array.isArray(value)) {
    return `[${value.map(canonical).join(",")}]`;
  }
  const object = asObject(value);
  if (object !== null) {
    return `{${Object.keys(object)
      .filter((key) => object[key] !== undefined)
      .sort()
      .map((key) => `${JSON.stringify(key)}:${canonical(object[key])}`)
      .join(",")}}`;
  }
  return JSON.stringify(value) ?? "undefined";
}

/**
 * Copies the stored content of layers for their copies, as Tiled duplicates layers: cells as they are, objects with
 * new stable ids and the map's next Tiled ids, counted on from the map's next object id and past every Tiled id the
 * copied objects have.
 *
 * @param parts - the stored parts of the copied layers, by key (`tiles/<layer>/…`, `data/…`, `objects/…`)
 * @param mapping - the copies' ids by the originals' ids
 * @param nextObjectId - the map's next object id
 * @param ids - gives a new stable id per call
 * @returns the parts of the copies by key, and the map's next object id after them
 */
export function copyParts(parts: ReadonlyMap<string, unknown>, mapping: ReadonlyMap<string, string>, nextObjectId: number, ids: () => string): { readonly parts: ReadonlyMap<string, unknown>; readonly nextObjectId: number } {
  let next = Math.max(1, nextObjectId);
  for (const [key, value] of parts) {
    if (key.startsWith("objects/") && asObject(value) !== null) {
      for (const object of Object.values(value as Json)) {
        const tmxId = asObject(object)?.["tmxId"];
        if (typeof tmxId === "number" && tmxId >= next) {
          next = tmxId + 1;
        }
      }
    }
  }
  const copied = new Map<string, unknown>();
  // Objects are numbered in the order they are drawn in, layer by layer, as Tiled numbers a duplicate's objects.
  const objects: { readonly target: string; readonly object: Json }[] = [];
  for (const key of [...parts.keys()].sort()) {
    const value = parts.get(key);
    const [kind = "", from = "", ...rest] = key.split("/");
    const to = mapping.get(from);
    if (to === undefined) {
      continue;
    }
    const target = [kind, to, ...rest].join("/");
    const bucket = asObject(value);
    if (kind === "objects" && bucket !== null) {
      copied.set(target, {});
      for (const object of Object.values(bucket)) {
        const found = asObject(object);
        if (found !== null) {
          objects.push({ target, object: found });
        }
      }
    } else {
      copied.set(target, structuredClone(value));
    }
  }
  const drawn = (entry: { readonly target: string; readonly object: Json }): string => `${entry.target.split("/")[1] ?? ""}\u0000${String(entry.object["order"] ?? "")}`;
  objects.sort((left, right) => (drawn(left) < drawn(right) ? -1 : drawn(left) > drawn(right) ? 1 : Number(left.object["tmxId"] ?? 0) - Number(right.object["tmxId"] ?? 0)));
  for (const { target, object } of objects) {
    const bucket = copied.get(target) as Record<string, unknown>;
    bucket[ids()] = { ...structuredClone(object), tmxId: next++ };
  }
  return { parts: copied, nextObjectId: next };
}
