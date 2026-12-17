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
 * The map's objects as the server stores them in its object buckets, turned into what the renderer draws and what
 * the inspector and the object list show.
 *
 * @packageDocumentation
 */

import type { ObjectShapeName, RenderObject, RenderText } from "../render/layers/layers.ts";
import { readProperties } from "./head.ts";
import type { PropertyJson } from "./head.ts";

/** An object as the inspector shows it: what the renderer draws, its Tiled id and its custom properties. */
export interface MapObjectInfo extends RenderObject {
  /** The id Tiled gives it, or 0. */
  readonly tmxId: number;
  /** The template it is an instance of, as written; empty for none. */
  readonly template: string;
  /** Its custom properties. */
  readonly properties: readonly PropertyJson[];
}

/** The shapes by the names the server writes. */
const SHAPES: ReadonlySet<string> = new Set(["rectangle", "ellipse", "point", "polygon", "polyline", "text", "capsule"]);

/** The converted objects by the stored value, so an unchanged object keeps its identity for the renderer. */
const converted = new WeakMap<object, MapObjectInfo>();

/**
 * Returns a number of a stored object, or a fallback.
 *
 * @param value - the stored value
 * @param fallback - the number when it is none
 * @returns the number
 */
function num(value: unknown, fallback: number): number {
  return typeof value === "number" && Number.isFinite(value) ? value : fallback;
}

/**
 * Reads the text of a text object.
 *
 * @param value - the stored text
 * @returns the text, or `undefined`
 */
function readText(value: unknown): RenderText | undefined {
  if (typeof value !== "object" || value === null) {
    return undefined;
  }
  const json = value as Record<string, unknown>;
  const hAlign = json.hAlign;
  const vAlign = json.vAlign;
  return {
    text: typeof json.text === "string" ? json.text : "",
    ...(typeof json.fontFamily === "string" ? { fontFamily: json.fontFamily } : {}),
    ...(typeof json.pixelSize === "number" ? { pixelSize: json.pixelSize } : {}),
    ...(typeof json.color === "string" ? { color: cssColor(json.color) } : {}),
    ...(json.bold === true ? { bold: true } : {}),
    ...(json.italic === true ? { italic: true } : {}),
    ...(hAlign === "left" || hAlign === "center" || hAlign === "right" || hAlign === "justify" ? { hAlign } : {}),
    ...(vAlign === "top" || vAlign === "center" || vAlign === "bottom" ? { vAlign } : {}),
  };
}

/**
 * Turns a color as Tiled writes it (`#AARRGGBB` or `#RRGGBB`) into CSS.
 *
 * @param color - the color
 * @returns the CSS color; the text itself when it is no such color
 */
export function cssColor(color: string): string {
  const hex = color.startsWith("#") ? color.slice(1) : color;
  if (/^[0-9a-fA-F]{8}$/.test(hex)) {
    return `#${hex.slice(2)}${hex.slice(0, 2)}`;
  }
  return /^[0-9a-fA-F]{6}$/.test(hex) ? `#${hex}` : color;
}

/**
 * Turns a stored object into what the renderer draws and the inspector shows; the same stored value gives the same
 * result, so the renderer sees which objects changed.
 *
 * @param id - the object's stable id
 * @param stored - the object as its bucket stores it
 * @returns the object
 */
export function mapObjectOf(id: string, stored: object): MapObjectInfo {
  const cached = converted.get(stored);
  if (cached !== undefined && cached.id === id) {
    return cached;
  }
  const json = stored as Record<string, unknown>;
  const shapeName = typeof json.shape === "string" && SHAPES.has(json.shape) ? (json.shape as ObjectShapeName) : "rectangle";
  const flat = Array.isArray(json.points) ? json.points.filter((value): value is number => typeof value === "number") : [];
  const points: { x: number; y: number }[] = [];
  for (let index = 0; index + 1 < flat.length; index += 2) {
    points.push({ x: flat[index] as number, y: flat[index + 1] as number });
  }
  const text = shapeName === "text" ? readText(json.text) : undefined;
  const object: MapObjectInfo = {
    id,
    x: num(json.x, 0),
    y: num(json.y, 0),
    width: num(json.width, 0),
    height: num(json.height, 0),
    rotation: num(json.rotation, 0),
    shape: shapeName,
    gid: num(json.gid, 0) >>> 0,
    visible: json.visible !== false,
    opacity: num(json.opacity, 1),
    ...(points.length > 0 ? { points } : {}),
    ...(text === undefined ? {} : { text }),
    ...(typeof json.order === "string" ? { order: json.order } : {}),
    ...(typeof json.name === "string" && json.name !== "" ? { name: json.name } : {}),
    ...(typeof json.type === "string" && json.type !== "" ? { type: json.type } : {}),
    tmxId: num(json.tmxId, 0),
    template: typeof json.template === "string" ? json.template : "",
    properties: readProperties(json.properties),
  };
  converted.set(stored, object);
  return object;
}

/** The properties that hold a name for people, in the order they are preferred. */
const DISPLAY_PROPERTIES: readonly string[] = ["displayName", "display_name", "title", "label"];

/**
 * Turns a name written for machines into words: underscores and hyphens become spaces, words joined in camel case
 * part, and the first letter is upper case. `chimney_market_inn` reads "Chimney market inn".
 *
 * @param name - the name
 * @returns the words
 */
export function humanize(name: string): string {
  const words = name
    .replace(/([a-z0-9])([A-Z])/g, "$1 $2")
    .replace(/[_-]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  return words === "" ? name : words.charAt(0).toLocaleUpperCase() + words.slice(1);
}

/**
 * Returns the name people read for an object: a display name from its properties when it has one, else its name
 * made readable. The name as written stays the machine name, shown beside it.
 *
 * @param object - the object
 * @returns the name for people, or `null` for an object without any
 */
export function displayNameOf(object: MapObjectInfo): string | null {
  for (const key of DISPLAY_PROPERTIES) {
    const property = object.properties.find((candidate) => candidate.name === key && candidate.value.trim() !== "");
    if (property !== undefined) {
      return property.value.trim();
    }
  }
  return object.name === undefined ? null : humanize(object.name);
}

/**
 * Converts every object of a layer, keeping the identity of those whose stored value is the same as before.
 *
 * @param objects - the stored objects by id
 * @returns the objects by id
 */
export function mapObjectsOf(objects: ReadonlyMap<string, object>): ReadonlyMap<string, MapObjectInfo> {
  const out = new Map<string, MapObjectInfo>();
  for (const [id, stored] of objects) {
    out.set(id, mapObjectOf(id, stored));
  }
  return out;
}
