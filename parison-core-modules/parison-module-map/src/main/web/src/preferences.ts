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
 * The Map module's preferences: each person's saved views of the project's maps, the overlays they switched on, and
 * the view they left each map in.
 *
 * @remarks
 * Kept free of React and the UI kit, so the module's entry stays small.
 *
 * @packageDocumentation
 */

import { definePreferences, preference } from "@parison/module-sdk";

import { MODULE_ID } from "./documents.ts";
import { DEFAULT_COLLISION_COLOR, readCollisionColor } from "./tileset/tile/collisionColor.ts";

/** A saved view of a map: where the person looked, at which zoom, with which variants. */
export interface NamedView {
  /** The name the person gave it. */
  readonly name: string;
  /** The world x at the view's middle. */
  readonly x: number;
  /** The world y at the view's middle. */
  readonly y: number;
  /** The zoom. */
  readonly zoom: number;
  /** The chosen value per variant dimension. */
  readonly variants: Readonly<Record<string, string>>;
}

/** The saved views by map document id. */
export type NamedViews = Readonly<Record<string, readonly NamedView[]>>;

/** The most views a person keeps per map, so the preference stays far below its 16 KiB. */
export const MAX_VIEWS_PER_MAP = 12;

/** The longest name of a view. */
export const MAX_VIEW_NAME = 60;

/** The most maps a person keeps views of; the views of the map used longest ago go first. */
export const MAX_MAPS = 40;

/** The most variant dimensions a view keeps, and the longest text of one. */
const MAX_VARIANTS = 8;

/** The longest text of a variant's dimension or value. */
const MAX_VARIANT_TEXT = 64;

/**
 * The most UTF-8 bytes the stored views may take as JSON, below the 16 KiB a module's preferences hold per scope
 * (which the server counts in UTF-8), leaving room for the module's other preferences.
 */
export const MAX_VIEWS_BYTES = 12_000;

/** Counts UTF-8 bytes, as the server does. */
const UTF8 = new TextEncoder();

/**
 * Returns the size of a value's JSON in UTF-8 bytes.
 *
 * @param value - the value
 * @returns the bytes
 */
export function jsonBytes(value: unknown): number {
  return UTF8.encode(JSON.stringify(value)).length;
}

/** The farthest a view's middle may lie from the origin, in world pixels. */
const MAX_COORDINATE = 1e9;

/**
 * Reads one saved view.
 *
 * @param raw - the stored value
 * @returns the view, or `undefined` for one it does not understand
 */
function readView(raw: unknown): NamedView | undefined {
  if (typeof raw !== "object" || raw === null) {
    return undefined;
  }
  const json = raw as Record<string, unknown>;
  const { name, x, y, zoom } = json;
  if (typeof name !== "string" || typeof x !== "number" || typeof y !== "number" || typeof zoom !== "number") {
    return undefined;
  }
  if (!Number.isFinite(x) || !Number.isFinite(y) || Math.abs(x) > MAX_COORDINATE || Math.abs(y) > MAX_COORDINATE || !(zoom > 0) || !Number.isFinite(zoom)) {
    return undefined;
  }
  const variants: Record<string, string> = {};
  if (typeof json.variants === "object" && json.variants !== null && !Array.isArray(json.variants)) {
    for (const [key, value] of Object.entries(json.variants).slice(0, MAX_VARIANTS)) {
      if (typeof value === "string" && key.length <= MAX_VARIANT_TEXT && value.length <= MAX_VARIANT_TEXT) {
        variants[key] = value;
      }
    }
  }
  return { name: name.slice(0, MAX_VIEW_NAME), x, y, zoom: Math.min(16, Math.max(1 / 32, zoom)), variants };
}

/**
 * Reads the stored saved views, dropping entries it does not understand.
 *
 * @param raw - the stored value
 * @returns the views by map
 */
export function readNamedViews(raw: unknown): NamedViews | undefined {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return undefined;
  }
  const out: Record<string, NamedView[]> = {};
  for (const [map, list] of Object.entries(raw).slice(-MAX_MAPS)) {
    if (Array.isArray(list)) {
      const views = list.map(readView).filter((view): view is NamedView => view !== undefined).slice(0, MAX_VIEWS_PER_MAP);
      if (views.length > 0) {
        out[map] = views;
      }
    }
  }
  return out;
}

/**
 * Returns the stored views with one map's list replaced, kept within bounds: the map moves to the end (the most
 * recently used), empty lists are dropped, and the maps used longest ago go while the views hold more than
 * {@link MAX_MAPS} maps or {@link MAX_VIEWS_BYTES} bytes of JSON.
 *
 * @remarks
 * Views of a map the person cannot see right now are kept: a map in the trash, in a folder hidden from them for a
 * while, or not yet in a list that has not caught up may come back, and nothing in the browser tells for sure that a
 * map is gone for good. Only the limits ever drop a map's views, the longest unused first.
 *
 * @param all - the stored views
 * @param map - the map whose views change
 * @param views - its new views
 * @returns the new value to store
 */
export function withViews(all: NamedViews, map: string, views: readonly NamedView[]): NamedViews {
  const entries = Object.entries(all).filter(([id, list]) => id !== map && list.length > 0);
  if (views.length > 0) {
    entries.push([map, views.slice(0, MAX_VIEWS_PER_MAP)]);
  }
  while (entries.length > 0 && (entries.length > MAX_MAPS || jsonBytes(Object.fromEntries(entries)) > MAX_VIEWS_BYTES)) {
    if (entries.length === 1) {
      const only = entries[0];
      if (only === undefined || only[1].length <= 1) {
        break;
      }
      entries[0] = [only[0], only[1].slice(1)];
      continue;
    }
    entries.shift();
  }
  return Object.fromEntries(entries);
}

/** The most overlays whose switch is kept. */
const MAX_OVERLAY_SWITCHES = 64;

/** The longest overlay key kept, `<module id>:<contribution id>`. */
const MAX_OVERLAY_KEY = 160;

/**
 * Reads the person's overlay switches, leaving out what is not a key with a truth value and keeping the last
 * {@link MAX_OVERLAY_SWITCHES}.
 *
 * @param raw - the stored value
 * @returns the switches by overlay key, or `undefined` when the value is no object
 */
export function readOverlaySwitches(raw: unknown): Readonly<Record<string, boolean>> | undefined {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) {
    return undefined;
  }
  const out: Record<string, boolean> = {};
  for (const [key, value] of Object.entries(raw).slice(-MAX_OVERLAY_SWITCHES)) {
    if (typeof value === "boolean" && key.length <= MAX_OVERLAY_KEY) {
      out[key] = value;
    }
  }
  return out;
}

/** The view a person keeps of one map, as it is stored. */
export interface RememberedView {
  /** Layers shown or hidden apart from the map's own visibility, by id. */
  readonly visible: Readonly<Record<string, boolean>>;
  /** Layers with an opacity apart from the map's own, by id. */
  readonly opacity: Readonly<Record<string, number>>;
  /** The chosen value per variant dimension. */
  readonly variants: Readonly<Record<string, string>>;
  /** Whether comment pins show on the map. */
  readonly comments: boolean;
  /** Whether the changes agents proposed show on the map, see-through over their layers. */
  readonly suggestions: boolean;
  /** The layer shown alone and the layers' settings from before, so showing them all again works after a reload. */
  readonly solo: RememberedSolo | null;
  /** The layers of markers "Hide markers" hid, which "Show markers" brings back; `null` while it hides none. */
  readonly markers: readonly string[] | null;
}

/** A layer shown alone, with the settings from before it was. */
export interface RememberedSolo {
  /** The layer shown alone. */
  readonly layer: string;
  /** The layers shown or hidden before, by id. */
  readonly visible: Readonly<Record<string, boolean>>;
  /** The layers' opacity before, by id. */
  readonly opacity: Readonly<Record<string, number>>;
}

/** The most layers a remembered view keeps a setting of, far more than any map has. */
const MAX_LAYERS = 2000;

/** The longest layer id or variant text a remembered view keeps. */
const MAX_TEXT = 128;

/**
 * Reads a stored remembered view, leaving out what it does not understand.
 *
 * @param raw - the stored value
 * @returns the view, `null` when none is kept, or `undefined` for a value that is no view
 */
export function readRememberedView(raw: unknown): RememberedView | null | undefined {
  if (raw === null) {
    return null;
  }
  if (typeof raw !== "object" || Array.isArray(raw)) {
    return undefined;
  }
  const json = raw as Record<string, unknown>;
  const entries = (value: unknown): [string, unknown][] =>
    typeof value === "object" && value !== null && !Array.isArray(value) ? Object.entries(value).filter(([key]) => key.length <= MAX_TEXT).slice(0, MAX_LAYERS) : [];
  const visible = (value: unknown): Record<string, boolean> =>
    Object.fromEntries(entries(value).filter((entry): entry is [string, boolean] => typeof entry[1] === "boolean"));
  const opacity = (value: unknown): Record<string, number> =>
    Object.fromEntries(
      entries(value).filter((entry): entry is [string, number] => typeof entry[1] === "number" && Number.isFinite(entry[1]) && entry[1] >= 0 && entry[1] <= 1),
    );
  const solo = json.solo;
  const layer = typeof solo === "object" && solo !== null ? (solo as Record<string, unknown>).layer : undefined;
  return {
    visible: visible(json.visible),
    opacity: opacity(json.opacity),
    variants: Object.fromEntries(entries(json.variants).filter((entry): entry is [string, string] => typeof entry[1] === "string" && entry[1].length <= MAX_TEXT)),
    comments: json.comments !== false,
    suggestions: json.suggestions !== false,
    solo:
      typeof layer === "string" && layer.length <= MAX_TEXT
        ? { layer, visible: visible((solo as Record<string, unknown>).visible), opacity: opacity((solo as Record<string, unknown>).opacity) }
        : null,
    markers: Array.isArray(json.markers)
      ? json.markers.filter((id): id is string => typeof id === "string" && id.length <= MAX_TEXT).slice(0, MAX_LAYERS)
      : null,
  };
}

/** Where a person left a map: the camera, the layer they painted on, the tool, the tileset and the stamp. */
export interface RememberedPlace {
  /** The world x at the view's left edge. */
  readonly x: number;
  /** The world y at the view's top edge. */
  readonly y: number;
  /** The zoom. */
  readonly zoom: number;
  /** The active layer's id, or `null`. */
  readonly layer: string | null;
  /** The tool. */
  readonly tool: string | null;
  /** The index of the tileset shown in the Tilesets tab. */
  readonly tileset: number;
  /** The stamp, its cells row by row, or `null` while none was picked. */
  readonly stamp: { readonly width: number; readonly height: number; readonly cells: readonly number[] } | null;
}

/** The most cells of a stamp a place keeps; a larger stamp is not kept, so the preference stays small. */
export const MAX_KEPT_STAMP_CELLS = 256;

/**
 * Reads where a person left a map, as stored.
 *
 * @param raw - the stored value
 * @returns the place, `null` when none is kept, or `undefined` for a value that is no place
 */
export function readRememberedPlace(raw: unknown): RememberedPlace | null | undefined {
  if (raw === null) {
    return null;
  }
  if (typeof raw !== "object" || Array.isArray(raw)) {
    return undefined;
  }
  const json = raw as Record<string, unknown>;
  const { x, y, zoom } = json;
  if (typeof x !== "number" || typeof y !== "number" || typeof zoom !== "number" || !Number.isFinite(x) || !Number.isFinite(y) || Math.abs(x) > MAX_COORDINATE || Math.abs(y) > MAX_COORDINATE || !(zoom > 0) || !Number.isFinite(zoom)) {
    return undefined;
  }
  const text = (value: unknown): string | null => (typeof value === "string" && value.length > 0 && value.length <= 200 ? value : null);
  const stampRaw = json.stamp as Record<string, unknown> | null | undefined;
  let stamp: RememberedPlace["stamp"] = null;
  if (typeof stampRaw === "object" && stampRaw !== null) {
    const { width, height, cells } = stampRaw;
    if (
      typeof width === "number" && typeof height === "number" && Number.isInteger(width) && Number.isInteger(height) && width > 0 && height > 0
      && width * height <= MAX_KEPT_STAMP_CELLS && Array.isArray(cells) && cells.length === width * height
      && cells.every((cell) => typeof cell === "number" && Number.isInteger(cell) && cell >= 0 && cell <= 0xffffffff)
    ) {
      stamp = { width, height, cells: cells as number[] };
    }
  }
  const tileset = typeof json.tileset === "number" && Number.isInteger(json.tileset) && json.tileset >= 0 && json.tileset < 1000 ? json.tileset : 0;
  return { x, y, zoom: Math.min(16, Math.max(1 / 32, zoom)), layer: text(json.layer), tool: text(json.tool), tileset, stamp };
}

/**
 * The person's preferences in the Map module: saved views and overlay switches per project, per map the view they
 * left it in and where they were on it, whether they put away the first hint on how the map works, whether they want to see
 * the camera moves of a scene although they asked for less motion, and the color they
 * see collision in, which is theirs alone and never part of a document.
 */
export const preferences = definePreferences(MODULE_ID, {
  views: preference.json<NamedViews>(readNamedViews, { scope: "project", default: {} }),
  overlays: preference.json<Readonly<Record<string, boolean>>>(readOverlaySwitches, { scope: "project", default: {} }),
  view: preference.json<RememberedView | null>(readRememberedView, { scope: "document", default: null }),
  place: preference.json<RememberedPlace | null>(readRememberedPlace, { scope: "document", default: null }),
  firstHintDone: preference.boolean({ scope: "person", default: false, control: "none" }),
  playCameraMoves: preference.boolean({ scope: "person", default: false, control: "none" }),
  collisionColor: preference.json<string>(readCollisionColor, { scope: "person", default: DEFAULT_COLLISION_COLOR }),
});
