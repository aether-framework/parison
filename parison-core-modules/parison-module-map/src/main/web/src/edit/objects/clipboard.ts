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
 * Copies of objects for copy, cut, paste and duplicate: one clipboard for the page, so a copy taken in one map pastes
 * into another map open beside it.
 *
 * @packageDocumentation
 */

import type { LiveJson } from "@parison/module-sdk";

import { between } from "./order.ts";
import { tidy } from "./shapes.ts";
import type { ObjectChanges, ObjectPoint } from "./shapes.ts";

/** The tile a copied tile object shows, by its tileset document and its id there, so another map can find it. */
export interface CopiedTile {
  /** The tileset document. */
  readonly tileset: string;
  /** The tile's id in the tileset. */
  readonly local: number;
  /** The tileset's name people read, for the words of a refused paste. */
  readonly name: string;
}

/** Where a copied object lay: its layer and stable id in the map it was copied from. */
export interface CopiedOrigin {
  /** The layer. */
  readonly layerId: string;
  /** The object's stable id. */
  readonly id: string;
}

/** What was copied: the stored objects, without their Tiled ids, and where they lay. */
export interface ObjectClipboard {
  /** The map they were copied from. */
  readonly mapId: string;
  /** The objects as stored, in drawing order, without their Tiled ids. */
  readonly objects: readonly ObjectChanges[];
  /** Where each object lay, in the order of {@link ObjectClipboard.objects}; empty when not known. */
  readonly origins: readonly CopiedOrigin[];
  /**
   * The tile each tile object shows, in the order of {@link ObjectClipboard.objects}: `null` for an object without a
   * tile, `undefined` for a tile no tileset document holds (an embedded tileset); empty when not known.
   */
  readonly tiles: readonly (CopiedTile | null | undefined)[];
  /** The middle of their anchors, where a paste at a point puts the middle. */
  readonly middle: ObjectPoint;
}

/** The flip bits of a gid, which a tile object keeps when its gid is renumbered for another map. */
const FLIP_BITS = 0xf0000000;

/** The gid without its flip bits. */
const GID_BITS = 0x0fffffff;

/** The page's clipboard of objects. */
let held: ObjectClipboard | null = null;

/**
 * Returns what was copied in this page.
 *
 * @returns the copy, or `null`
 */
export function objectClipboard(): ObjectClipboard | null {
  return held;
}

/**
 * Keeps a copy of objects as the page's clipboard.
 *
 * @param mapId - the map they were copied from
 * @param objects - the stored objects, in drawing order
 * @param origins - where each object lay, in the same order; may be left out
 * @param tileSource - finds the tileset document and local id of a gid without flip bits, `null` when no tileset
 *   document holds it; may be left out when no copied object shows a tile
 * @returns the copy, or `null` when nothing was given
 */
export function copyObjects(
  mapId: string,
  objects: readonly Readonly<Record<string, LiveJson>>[],
  origins: readonly CopiedOrigin[] = [],
  tileSource?: (gid: number) => CopiedTile | null,
): ObjectClipboard | null {
  if (objects.length === 0) {
    return null;
  }
  const tiles = objects.map((object): CopiedTile | null | undefined => {
    const gid = typeof object.gid === "number" ? (object.gid & GID_BITS) >>> 0 : 0;
    if (gid === 0) {
      return null;
    }
    return tileSource?.(gid) ?? undefined;
  });
  const kept = objects.map((object) => {
    const copy: ObjectChanges = { ...object };
    // A copy is a new object: the server gives it a Tiled id of its own when it is created.
    delete copy.tmxId;
    delete copy.form;
    return copy;
  });
  const xs = kept.map((object) => (typeof object.x === "number" ? object.x : 0));
  const ys = kept.map((object) => (typeof object.y === "number" ? object.y : 0));
  held = {
    mapId,
    objects: kept,
    origins: origins.length === objects.length ? [...origins] : [],
    tiles,
    middle: { x: (Math.min(...xs) + Math.max(...xs)) / 2, y: (Math.min(...ys) + Math.max(...ys)) / 2 },
  };
  return held;
}

/**
 * Forgets the page's clipboard; for tests.
 */
export function clearObjectClipboard(): void {
  held = null;
}

/**
 * Returns the objects a paste creates: each copied object moved by an offset, with an order key above the layer's
 * top in the order they were copied.
 *
 * @param clipboard - the copy
 * @param offset - how far to move them, in object space
 * @param top - the order key of the layer's topmost object, empty for an empty layer
 * @returns the objects to create, in order
 */
export function pastedObjects(clipboard: ObjectClipboard, offset: ObjectPoint, top: string): ObjectChanges[] {
  let low = top;
  return clipboard.objects.map((object) => {
    const order = between(low, "");
    low = order;
    const x = typeof object.x === "number" ? object.x : 0;
    const y = typeof object.y === "number" ? object.y : 0;
    return { ...object, x: tidy(x + offset.x), y: tidy(y + offset.y), order };
  });
}

/** The objects of a paste made fit for another map, or why they cannot be. */
export type AdaptedPaste =
  | {
      /** The objects to create, their tiles and references renumbered for the target map. */
      readonly objects: readonly ObjectChanges[];
      /** How many object references were cleared because their target was not pasted with them. */
      readonly cleared: number;
    }
  | {
      /** The tileset the target map does not use, or `null` for a tileset embedded in the source map. */
      readonly missingTileset: CopiedTile | null;
    };

/**
 * Makes pasted objects fit for a map other than the one they were copied from, as Tiled does: a tile object's gid is
 * renumbered to its tile in the target map, its flip bits kept, and an object reference (in properties, class members
 * and list items alike) follows its target when that was pasted with it and is cleared (`value` `"0"`, no `object`)
 * otherwise, since the stable id would name nothing in the target map.
 *
 * @param clipboard - the copy
 * @param objects - the objects {@link pastedObjects} made of it, in the same order
 * @param newIds - the stable ids the pasted objects get, in the same order
 * @param gidFor - finds the first gid of a tileset document's tile in the target map, `null` when it is not used there
 * @returns the objects, or the tileset the target map lacks
 */
export function adaptForMap(
  clipboard: ObjectClipboard,
  objects: readonly ObjectChanges[],
  newIds: readonly string[],
  gidFor: (tileset: string, local: number) => number | null,
): AdaptedPaste {
  const renamed = new Map<string, string>();
  clipboard.origins.forEach((origin, index) => {
    const id = newIds[index];
    if (id !== undefined) {
      renamed.set(origin.id, id);
    }
  });
  let cleared = 0;
  const adapted: ObjectChanges[] = [];
  for (let index = 0; index < objects.length; index++) {
    const object = objects[index] as ObjectChanges;
    let next: ObjectChanges = object;
    const tile = clipboard.tiles[index];
    if (typeof object.gid === "number" && (object.gid & GID_BITS) !== 0) {
      if (tile === null || tile === undefined) {
        return { missingTileset: null };
      }
      const gid = gidFor(tile.tileset, tile.local);
      if (gid === null) {
        return { missingTileset: tile };
      }
      next = { ...next, gid: ((object.gid & FLIP_BITS) | (gid & GID_BITS)) >>> 0 };
    }
    if (Array.isArray(object.properties)) {
      const found = repointed(object.properties, renamed);
      cleared += found.cleared;
      next = { ...next, properties: found.properties };
    }
    adapted.push(next);
  }
  return { objects: adapted, cleared };
}

/**
 * Re-points the object references of properties, their class members and list items included.
 *
 * @param properties - the stored properties
 * @param renamed - the new stable id of each pasted object, by its old one
 * @returns the properties and how many references were cleared
 */
function repointed(properties: readonly LiveJson[], renamed: ReadonlyMap<string, string>): { readonly properties: LiveJson[]; readonly cleared: number } {
  let cleared = 0;
  const out = properties.map((entry): LiveJson => {
    if (entry === null || typeof entry !== "object" || Array.isArray(entry)) {
      return entry;
    }
    let property: Record<string, LiveJson> = { ...(entry as Readonly<Record<string, LiveJson>>) };
    for (const nested of ["members", "items"] as const) {
      const list = property[nested];
      if (Array.isArray(list)) {
        const found = repointed(list, renamed);
        cleared += found.cleared;
        property = { ...property, [nested]: found.properties };
      }
    }
    if (property.type === "object") {
      const target = typeof property.object === "string" ? renamed.get(property.object) : undefined;
      if (target !== undefined) {
        property = { ...property, object: target, value: "0" };
      } else if (property.object !== undefined || (typeof property.value === "string" && property.value !== "" && property.value !== "0")) {
        // A reference kept only as Tiled's number names an object of the other map too, so it goes as well.
        property = { ...property, value: "0" };
        delete property.object;
        cleared += 1;
      }
    }
    return property;
  });
  return { properties: out, cleared };
}
