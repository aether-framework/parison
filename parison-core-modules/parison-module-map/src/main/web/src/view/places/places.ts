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
 * What the places panel finds: the server's answer to a search, brought up to date with what the view has loaded.
 *
 * @remarks
 * The server searches what is saved. The view may know better: an object renamed, moved or deleted by the person or by
 * someone else whose change has not been saved yet. Every found object the view has loaded is therefore shown as the
 * view has it, and checked against the query again; a found object the view should have loaded but does not have is
 * gone; and a loaded object that matches but the server did not find is added.
 *
 * @packageDocumentation
 */

import type { ObjectSearchHit } from "@parison/module-sdk";

import type { WorldRect } from "../../render/geometry.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { displayNameOf, mapObjectOf } from "../../model/objects.ts";

/** One found object, by its layer. */
export interface Place {
  /** The layer it lies in. */
  readonly layer: string;
  /** The object as the view knows it, or as the server found it when the view has not loaded it. */
  readonly object: MapObjectInfo;
}

/** The stand-ins made for found objects the view has not loaded, by the answer's entry. */
const standIns = new WeakMap<ObjectSearchHit, MapObjectInfo>();

/**
 * Folds a text for comparing as the server does: composed, then upper and lower case in turn, so `Straße` matches
 * `STRASSE`, and umlauts and Japanese compare as written.
 *
 * @param text - the text
 * @returns the folded text
 */
export function foldPlace(text: string): string {
  return text.normalize("NFC").toUpperCase().toLowerCase().normalize("NFC");
}

/**
 * Tells whether an object the view has loaded matches a query, by the texts the server searches: its name, the name in
 * words, its class and its display name.
 *
 * @param object - the object
 * @param query - the query as typed
 * @returns whether it matches
 */
export function placeMatches(object: MapObjectInfo, query: string): boolean {
  const wanted = foldPlace(query.trim());
  if (wanted === "") {
    return false;
  }
  const texts = [object.name, object.name?.replace(/[_-]+/g, " "), object.type, displayNameOf(object)];
  return texts.some((text) => text !== undefined && text !== null && foldPlace(text).includes(wanted));
}

/**
 * Turns a found object the view has not loaded into an object to list and to show: a point at its anchor, with its
 * name, class and display name.
 *
 * @param hit - the server's entry
 * @returns the object
 */
export function standInOf(hit: ObjectSearchHit): MapObjectInfo {
  const known = standIns.get(hit);
  if (known !== undefined) {
    return known;
  }
  const object = mapObjectOf(hit.id, {
    shape: "point",
    x: hit.x,
    y: hit.y,
    ...(hit.name === null ? {} : { name: hit.name }),
    ...(hit.type === null ? {} : { type: hit.type }),
    properties: hit.displayName === null ? [] : [{ name: "displayName", type: "string", value: hit.displayName }],
  });
  standIns.set(hit, object);
  return object;
}

/** What {@link mergePlaces} reads from the view. */
export interface LoadedPlaces {
  /** The object layers that show. */
  readonly shown: ReadonlySet<string>;
  /** The loaded objects of a layer. */
  readonly objects: (layer: string) => ReadonlyMap<string, MapObjectInfo>;
  /** The area whose objects the view has surely loaded for a layer, or `null` when none is. */
  readonly loaded: (layer: string) => WorldRect | null;
}

/**
 * Tells whether a point lies in an area, edges included.
 *
 * @param x - the point's x
 * @param y - the point's y
 * @param area - the area
 * @returns whether it lies in it
 */
export function within(x: number, y: number, area: WorldRect): boolean {
  return x >= area.x && y >= area.y && x <= area.x + area.width && y <= area.y + area.height;
}

/**
 * Brings the server's answer up to date with the view.
 *
 * @param hits - the server's answer
 * @param query - the query
 * @param view - the shown layers, their loaded objects and the area surely loaded
 * @returns the found objects of the shown layers, as the view knows them
 */
export function mergePlaces(hits: readonly ObjectSearchHit[], query: string, view: LoadedPlaces): Place[] {
  const out: Place[] = [];
  const seen = new Set<string>();
  for (const hit of hits) {
    if (!view.shown.has(hit.layer)) {
      continue;
    }
    seen.add(`${hit.layer}\u0000${hit.id}`);
    const live = view.objects(hit.layer).get(hit.id);
    if (live !== undefined) {
      if (placeMatches(live, query)) {
        out.push({ layer: hit.layer, object: live });
      }
      continue;
    }
    // Where the view has loaded every object, one it lacks has been deleted since the search.
    const area = view.loaded(hit.layer);
    if (area !== null && within(hit.x, hit.y, area)) {
      continue;
    }
    out.push({ layer: hit.layer, object: standInOf(hit) });
  }
  for (const layer of view.shown) {
    for (const object of view.objects(layer).values()) {
      if (!seen.has(`${layer}\u0000${object.id}`) && placeMatches(object, query)) {
        out.push({ layer, object });
      }
    }
  }
  return out;
}

/** What became of a found object the person chose. */
export type PlaceCheck = "here" | "gone" | "unsure";

/**
 * Checks a chosen object against the view once the view has moved to it: `here` when the view has it, `gone` when the
 * view has loaded everything there and it is missing, `unsure` while that cannot be told yet.
 *
 * @param place - the chosen object
 * @param view - the loaded objects and the area surely loaded
 * @param loading - whether the view still loads
 * @returns the outcome
 */
export function checkPlace(place: Place, view: LoadedPlaces, loading: boolean): PlaceCheck {
  if (view.objects(place.layer).has(place.object.id)) {
    return "here";
  }
  const area = view.loaded(place.layer);
  if (!loading && area !== null && within(place.object.x, place.object.y, area)) {
    return "gone";
  }
  return "unsure";
}
