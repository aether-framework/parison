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
 * The places of a map the location field offers: its named objects, or those of the kinds the field accepts, read from
 * the object buckets the map has, without opening the map.
 *
 * @remarks
 * The map's part index names its object buckets, so only those are read, in as few requests as the read limits allow.
 * A map with more buckets than {@link MAX_PLACE_BUCKETS} is read up to that many, and says so (`truncated`), so the
 * field can tell the person that some places are not listed.
 *
 * Each place carries how much it means as a place ({@link rankOfPlace}), so the field leads with buildings and doors
 * and keeps machinery a step away, the family a place without a class belongs to, the name people read (an importer's
 * `bld_` prefix left out), the map a passage leads to, and its words for search. The map's object layers that hold
 * machinery only, such as collision or lights, are named so the field's stage can leave them out.
 *
 * @packageDocumentation
 */

import { PART_LIMITS, useModuleParts, useProjectWork } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import { MAP } from "../documents.ts";
import { readHead, walkLayers } from "../model/head.ts";
import type { MapHeadJson } from "../model/head.ts";
import { displayNameOf, humanize, mapObjectOf } from "../model/objects.ts";
import type { MapObjectInfo } from "../model/objects.ts";
import type { WorldPoint } from "../api.ts";
import { objectSpaceOf } from "../edit/objects/shapes.ts";
import { gridShapeOf } from "../model/scene.ts";
import type { Cell } from "../render/geometry.ts";
import { MapGeometry } from "../render/orientation.ts";
import { placementsOf, regionKey } from "../view/canvas/regions.ts";
import type { MapStage } from "../view/canvas/stage.ts";
import { kindOfClass, useObjectKinds } from "../view/inspector/kinds.ts";
import type { ObjectKindInfo } from "../view/inspector/kinds.ts";
import { familyOfPlace, nameWords, rankOfPlace, rankOfWords, withoutPrefix } from "./placeRank.ts";
import type { PlaceFamily, PlaceRank } from "./placeRank.ts";
import type { MarkPlace } from "./stage/marksSnap.ts";

/** The most object buckets read for one map's places. */
export const MAX_PLACE_BUCKETS = 4096;

/** A place of a map. */
export interface MapPlace {
  /** The map document's id. */
  readonly map: string;
  /** The object layer's id. */
  readonly layer: string;
  /** The object layer's name, as the map's head gives it. */
  readonly layerName: string;
  /** The object's stable id. */
  readonly id: string;
  /** The name people read. */
  readonly name: string;
  /** The object, as stored. */
  readonly object: MapObjectInfo;
  /** Where it stands on the map, in world pixels, its layer's offset included. */
  readonly at: WorldPoint;
  /** The cell of the map it is drawn in, which tells places of one name and layer apart. */
  readonly cell: Cell;
  /** Its kind, when another module contributes one for its class. */
  readonly kind: ObjectKindInfo | undefined;
  /** How much it means as a place: places lead, machinery waits until the person asks for everything. */
  readonly rank: PlaceRank;
  /** The family its name tells when it has no class, as a building or a door; `null` otherwise. */
  readonly family: PlaceFamily | null;
  /** The map document a location property of it points at, as a passage's target; `null` for none. */
  readonly leadsTo: string | null;
  /** Its name, stored name, class and kind name in lower case, for search. */
  readonly words: string;
}

/** The places of one map as far as they are read. */
export interface MapPlaces {
  /** `loading` while read, `ready` with the places, `missing` for a map that is not there or hidden, `failed`. */
  readonly status: "loading" | "ready" | "missing" | "failed";
  /** The map's name. */
  readonly name: string;
  /** The places, ordered by name. */
  readonly places: readonly MapPlace[];
  /** The ids of the objects that are read but are no place, such as one without a name. */
  readonly others: ReadonlySet<string>;
  /** Whether the map has more object buckets than were read. */
  readonly truncated: boolean;
  /** The ids of the map's layers a picker's stage shows: all but the object layers that hold machinery only. */
  readonly stageLayers: readonly string[];
}

/** An object of a map with where people point at it. */
interface PlacedObject {
  /** The object layer's id. */
  readonly layer: string;
  /** The object, as stored. */
  readonly object: MapObjectInfo;
  /** Where it stands on the map, in world pixels, its layer's offset included. */
  readonly at: WorldPoint;
  /** The cell it is drawn in. */
  readonly cell: Cell;
}

/** An object the picker read, with its layer's name. */
interface FoundObject extends PlacedObject {
  /** The object layer's name. */
  readonly layerName: string;
}

/** Nothing read yet. */
const LOADING: MapPlaces = Object.freeze({ status: "loading", name: "", places: Object.freeze([]), others: new Set<string>(), truncated: false, stageLayers: Object.freeze([]) });

/**
 * Returns the name people read for an object: its display property, else its stored name made readable without an
 * importer's building prefix.
 *
 * @param object - the object
 * @returns the name, empty for none
 */
export function placeNameOf(object: MapObjectInfo): string {
  const shown = displayNameOf(object);
  if (shown === null) {
    return "";
  }
  return object.name !== undefined && shown === humanize(object.name) ? humanize(withoutPrefix(object.name)) : shown;
}

/**
 * Returns the map document a location property of an object points at.
 *
 * @param object - the object
 * @returns the map document's id, or `null`
 */
function leadsToOf(object: MapObjectInfo): string | null {
  for (const property of object.properties) {
    if (property.document !== null && property.document !== "") {
      return property.document;
    }
  }
  return null;
}

/**
 * Tells whether an object is a place the field offers: of an accepted kind, or, without accepted kinds, named or of a
 * kind that says its objects are locations.
 *
 * @param object - the object
 * @param kinds - the project's kinds
 * @param accepts - the accepted kind ids, or `undefined` for any place
 * @returns whether it is offered
 */
export function isOfferedPlace(object: MapObjectInfo, kinds: readonly ObjectKindInfo[], accepts: readonly string[] | undefined): boolean {
  const kind = kindOfClass(kinds, object.type);
  if (accepts !== undefined && accepts.length > 0) {
    return kind !== undefined && accepts.includes(kind.id);
  }
  return (object.name !== undefined && object.name.trim() !== "") || kind?.location === true;
}

/**
 * Makes the reader of a map's object buckets.
 *
 * @param head - the map's head
 * @returns reads the objects of one bucket; none of one that is damaged
 */
function objectReader(head: MapHeadJson): (part: { readonly key: string; readonly content: unknown }) => readonly PlacedObject[] {
  // A tile object hangs from its bottom left corner on an orthogonal map: its middle is where people point.
  const orthogonal = head.orientation === "orthogonal";
  const geometry = new MapGeometry(gridShapeOf(head));
  const space = objectSpaceOf(geometry);
  const placements = placementsOf(head);
  return ({ key, content }) => {
    const layer = key.split("/")[1] ?? "";
    if (typeof content !== "object" || content === null || Array.isArray(content)) {
      return [];
    }
    const placement = placements.get(layer);
    const out: PlacedObject[] = [];
    for (const [id, stored] of Object.entries(content)) {
      if (typeof stored === "object" && stored !== null) {
        const object = mapObjectOf(id, stored);
        const world = space.toWorld(object);
        const middle = orthogonal && object.gid > 0 ? { x: object.width / 2, y: -object.height / 2 } : { x: 0, y: 0 };
        const at = { x: world.x + middle.x + (placement?.offsetX ?? 0), y: world.y + middle.y + (placement?.offsetY ?? 0) };
        out.push({ layer, object, at, cell: geometry.cellAt(at) });
      }
    }
    return out;
  };
}

/**
 * Reads the places of a map, again when its version rises.
 *
 * @param mapId - the map document's id, or `null` for none
 * @param kinds - the project's kinds
 * @param accepts - the accepted kind ids, or `undefined` for any place
 * @returns the places as far as they are read
 */
export function useMapPlaces(mapId: string | null, kinds: readonly ObjectKindInfo[], accepts: readonly string[] | undefined): MapPlaces {
  const { read, keys } = useModuleParts(MAP);
  const work = useProjectWork();
  const version = mapId === null ? null : (work.documents.find((summary) => summary.id === mapId)?.version ?? null);
  const [objects, setObjects] = useState<{
    readonly key: string;
    readonly status: MapPlaces["status"];
    readonly name: string;
    readonly found: readonly FoundObject[];
    readonly truncated: boolean;
    readonly stageLayers: readonly string[];
  } | null>(null);
  const key = `${mapId ?? ""}@${String(version)}`;

  useEffect(() => {
    if (mapId === null) {
      return undefined;
    }
    let live = true;
    const load = async (): Promise<void> => {
      const head = await read(mapId, { keys: [], head: true });
      const mapHead = head === null ? null : readHead(head.head?.content);
      if (head === null || mapHead === null) {
        if (live) {
          setObjects({ key, status: "missing", name: "", found: [], truncated: false, stageLayers: [] });
        }
        return;
      }
      const layerNames = new Map(walkLayers(mapHead.layers).filter((entry) => entry.layer.kind === "objects").map((entry) => [entry.layer.id, entry.layer.name]));
      const objectLayers = new Set(layerNames.keys());
      // An object layer named for machinery, as Collision, Lights or Ambient, stays off the picker's stage.
      const stageLayers = walkLayers(mapHead.layers)
        .filter((entry) => entry.layer.kind !== "group" && (entry.layer.kind !== "objects" || rankOfWords(nameWords(entry.layer.name)) !== "machinery"))
        .map((entry) => entry.layer.id);
      const objectsIn = objectReader(mapHead);
      const all = ((await keys(mapId, "objects/")) ?? []).filter((each) => objectLayers.has(each.split("/")[1] ?? ""));
      const wanted = all.slice(0, MAX_PLACE_BUCKETS);
      const found: FoundObject[] = [];
      // An object a map stores twice is one place: the value names it by its id, so a second row would be the same choice.
      const known = new Set<string>();
      for (let start = 0; start < wanted.length; start += PART_LIMITS.maxKeysPerRead) {
        const answer = await read(mapId, { keys: wanted.slice(start, start + PART_LIMITS.maxKeysPerRead), head: false });
        for (const part of answer?.parts ?? []) {
          for (const each of objectsIn(part)) {
            if (!known.has(each.object.id)) {
              known.add(each.object.id);
              found.push({ ...each, layerName: layerNames.get(each.layer) ?? "" });
            }
          }
        }
      }
      if (live) {
        setObjects({ key, status: "ready", name: head.summary.name, found, truncated: all.length > wanted.length, stageLayers });
      }
    };
    load().catch(() => {
      if (live) {
        setObjects({ key, status: "failed", name: "", found: [], truncated: false, stageLayers: [] });
      }
    });
    return () => {
      live = false;
    };
  }, [read, keys, mapId, key]);

  const acceptKey = accepts === undefined ? null : accepts.join("\u0000");
  return useMemo(() => {
    if (mapId === null || objects === null || objects.key !== key) {
      return LOADING;
    }
    const accepted = acceptKey === null ? undefined : acceptKey === "" ? [] : acceptKey.split("\u0000");
    const places = objects.found
      .filter((entry) => isOfferedPlace(entry.object, kinds, accepted))
      .map((entry): MapPlace => {
        const kind = kindOfClass(kinds, entry.object.type);
        const name = placeNameOf(entry.object);
        const kindName = kind === undefined ? "" : Object.values(kind.displayName).join(" ");
        return {
          map: mapId,
          layer: entry.layer,
          layerName: entry.layerName,
          id: entry.object.id,
          name,
          object: entry.object,
          at: entry.at,
          cell: entry.cell,
          kind,
          rank: rankOfPlace(entry.object, kinds),
          family: familyOfPlace(entry.object),
          leadsTo: leadsToOf(entry.object),
          words: [name, entry.object.name ?? "", entry.object.type ?? "", kindName].join("\u0000").toLowerCase(),
        };
      })
      .sort((a, b) => a.name.localeCompare(b.name) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
    const others: ReadonlySet<string> = new Set(objects.found.filter((entry) => !isOfferedPlace(entry.object, kinds, accepted)).map((entry) => entry.object.id));
    return Object.freeze({ status: objects.status, name: objects.name, places: Object.freeze(places), others, truncated: objects.truncated, stageLayers: objects.stageLayers });
  }, [mapId, objects, key, kinds, acceptKey]);
}

/** The most object buckets kept of one map's places near the view; beyond them those out of view are forgotten. */
const MAX_NEAR_BUCKETS = 512;

/** The side of an object bucket, in the objects' own units. */
const BUCKET = 512;

/**
 * Reads the places of a map around what a stage shows, as the view moves over it, for marks that settle on them.
 *
 * @remarks
 * The map's object buckets are listed once per version, and only those around the view are read, so that a mark on a
 * large map costs no more than one on a small map. The places of the version before stay until the new ones are read;
 * what could not be read is tried again when the view moves.
 *
 * @param stage - the stage
 * @param mapId - the map document's id
 * @param revision - the map's head and the version it was read at
 * @param accepts - the ids of the kinds that are places, or `undefined` for every kind that is a location
 * @param wanted - whether any mark settles on places; nothing is read otherwise
 * @returns the places read so far, asked for when they are needed, as a place that is read changes nothing that is shown
 */
export function useNearPlaces(
  stage: MapStage,
  mapId: string,
  revision: { readonly head: MapHeadJson; readonly version: number },
  accepts: readonly string[] | undefined,
  wanted: boolean,
): () => readonly MarkPlace[] {
  const { read, keys } = useModuleParts(MAP);
  const kinds = useObjectKinds();
  const found = useRef<readonly PlacedObject[]>([]);
  const { head, version } = revision;

  useEffect(() => {
    if (!wanted) {
      return undefined;
    }
    let live = true;
    const objectsIn = objectReader(head);
    const layers = [...placementsOf(head)].filter(([id]) => walkLayers(head.layers).some((entry) => entry.layer.id === id && entry.layer.kind === "objects"));
    const buckets = new Map<string, readonly PlacedObject[]>();
    const asked = new Set<string>();
    let index: ReadonlySet<string> | null = null;
    let listing = false;
    let looked = "";
    const around = (): readonly string[] =>
      layers.flatMap(([layer, placement]) => {
        const [x = 0, y = 0, width = 0, height = 0] = regionKey(stage, placement, "objects", 1)
          .split(",")
          .map((part) => Number(part) / BUCKET);
        const out: string[] = [];
        for (let row = y; row < y + height; row++) {
          for (let column = x; column < x + width; column++) {
            out.push(`objects/${layer}/${String(column)},${String(row)}`);
          }
        }
        return out;
      });
    const load = async (wantedKeys: readonly string[]): Promise<void> => {
      for (let start = 0; start < wantedKeys.length; start += PART_LIMITS.maxKeysPerRead) {
        const batch = wantedKeys.slice(start, start + PART_LIMITS.maxKeysPerRead);
        try {
          const answer = await read(mapId, { keys: batch, head: false });
          for (const part of answer?.parts ?? []) {
            buckets.set(part.key, objectsIn(part));
          }
        } catch {
          looked = "";
        }
        for (const key of batch) {
          asked.delete(key);
        }
      }
    };
    const look = (): void => {
      const near = around();
      const here = near.join(" ");
      if (here === looked || near.length === 0) {
        return;
      }
      if (index === null) {
        if (!listing) {
          listing = true;
          keys(mapId, "objects/")
            .then((all) => {
              index = new Set(all ?? []);
              if (live) {
                look();
              }
            })
            .catch(() => undefined)
            .finally(() => {
              listing = false;
            });
        }
        return;
      }
      looked = here;
      const listed = index;
      const missing = near.filter((key) => listed.has(key) && !buckets.has(key) && !asked.has(key));
      for (const key of missing) {
        asked.add(key);
      }
      void load(missing).then(() => {
        if (!live) {
          return;
        }
        if (buckets.size > MAX_NEAR_BUCKETS) {
          const keep = new Set(around());
          for (const key of [...buckets.keys()]) {
            if (!keep.has(key)) {
              buckets.delete(key);
            }
          }
        }
        found.current = [...new Map([...buckets.values()].flat().map((each) => [each.object.id, each])).values()];
      });
    };
    look();
    const stop = stage.subscribeCamera(look);
    return () => {
      live = false;
      stop();
    };
  }, [read, keys, stage, mapId, head, version, wanted]);

  return useCallback(
    () =>
      found.current
        .filter(({ object }) => {
          const kind = kindOfClass(kinds, object.type);
          return kind !== undefined && (accepts === undefined ? kind.location : accepts.includes(kind.id));
        })
        .map(({ object, at, cell }) => ({ ref: Object.freeze({ map: Object.freeze({ document: mapId }), object: object.id }), name: placeNameOf(object), at, cell })),
    [kinds, accepts, mapId],
  );
}
