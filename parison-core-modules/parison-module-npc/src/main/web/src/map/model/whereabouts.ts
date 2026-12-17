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
 * Where the characters are on a map at a minute of the simulated day, worked out in the browser from the spans the
 * server simulated, and where a figure stands in the map's pixels.
 *
 * The position rule is the server's: the span that covers the minute answers; a visit stands on its cell, a walk on the
 * cell of its route reached by the share of the walk's time that has passed. A character walking through a door
 * leaves this map's figures the moment its route reaches the other map.
 *
 * @packageDocumentation
 */

import type { CellPointJson, SimulatedDayJson, SimulatedSpanJson } from "../../schedule/model/wire.ts";

/** The object kind that places a character or an archetype's instance on a map. */
export const PLACEMENT_KIND = "core.npc:placement";

/** The object kind of a spot a schedule stop stands on after it was moved onto open ground. */
export const SPOT_KIND = "core.npc:spot";

/** The placement's property that names the character's document. */
export const PLACEMENT_CHARACTER = "character";

/** The placement's property that names the archetype's document. */
export const PLACEMENT_ARCHETYPE = "archetype";

/** The placement's property that names the direction it faces. */
export const PLACEMENT_FACING = "facing";

/** A point in the map's pixels. */
export interface PixelPoint {
  /** Across. */
  readonly x: number;
  /** Down. */
  readonly y: number;
}

/** A rectangle in the map's pixels. */
export interface PixelRect {
  /** Its left edge. */
  readonly x: number;
  /** Its top edge. */
  readonly y: number;
  /** Its width. */
  readonly width: number;
  /** Its height. */
  readonly height: number;
}

/** What the overlay needs to know of the map's grid. */
export interface MapGrid {
  /** The map document's id. */
  readonly id: string;
  /** The map's orientation; figures are placed on orthogonal maps. */
  readonly orientation: string;
  /** A cell's width in pixels. */
  readonly tileWidth: number;
  /** A cell's height in pixels. */
  readonly tileHeight: number;
}

/** Where a character is at a minute, on any map. */
export interface Whereabout {
  /** The character's document id. */
  readonly character: string;
  /** The map document's id. */
  readonly map: string;
  /** The cell it stands on. */
  readonly cell: CellPointJson;
  /** The next cell of its walk on the same map, which says where it heads; `null` while it stays. */
  readonly next: CellPointJson | null;
  /** Whether it is walking. */
  readonly walking: boolean;
  /** The stop it is at or walks to, or `null` at home. */
  readonly stop: string | null;
  /** The place it stays at as `map#object`, or `null` while walking. */
  readonly place: string | null;
  /** The direction it faces at a stop, such as `SOUTH`, or `null`. */
  readonly facing: string | null;
  /** The activity it does there, as `cast#activity`, or `null`. */
  readonly activity: string | null;
}

/**
 * Splits a location target `map#object`.
 *
 * @param target - the target
 * @returns the map's and the object's ids, or `null` for a malformed target
 */
export function splitPlace(target: string): { readonly map: string; readonly object: string } | null {
  const hash = target.indexOf("#");
  if (hash <= 0 || hash === target.length - 1) return null;
  return { map: target.slice(0, hash), object: target.slice(hash + 1) };
}

/**
 * Says where a simulated character is at a minute, as the server's `ScheduleDay.positionAt` does.
 *
 * @param day - the simulated day
 * @param minute - the minute since the day's midnight
 * @returns where it is, or `null` outside every span
 */
export function positionAt(day: SimulatedDayJson, minute: number): Whereabout | null {
  return movingAt(day, minute, false)?.where ?? null;
}

/** Where a character is at a moment that may fall between two minutes, and how far it is on its way to the next cell. */
export interface Moving {
  /** Where it is: the cell it last reached. */
  readonly where: Whereabout;
  /**
   * How far it has come from its cell toward the next cell of its walk on the same map, from 0 to below 1; 0 while it
   * stays, at the last cell of a stretch, and for a stepped position.
   */
  readonly along: number;
}

/**
 * Says where a simulated character is at a moment, smoothly between cells or in the server's steps.
 *
 * @remarks
 * Stepped, the moment is cut to its whole minute and the answer is the server's position of that minute. Smooth, the
 * moment keeps its fraction, and a walking figure lies between the cell it reached and the next one by the share of
 * the step that has passed; it never slides toward a cell on another map, so it changes maps at the door.
 *
 * @param day - the simulated day
 * @param minute - the moment, in minutes since the day's midnight, with a fraction when smooth
 * @param smooth - whether the figure glides between cells; `false` where the person asked for less motion
 * @returns where it is, or `null` outside every span
 */
export function movingAt(day: SimulatedDayJson, minute: number, smooth: boolean): Moving | null {
  const at = smooth ? minute : Math.floor(minute);
  for (const span of day.spans) {
    if (at < span.from || at >= span.until) continue;
    if (!span.walking) {
      const where = visiting(day.character, span);
      return where === null ? null : { where, along: 0 };
    }
    return walking(day.character, span, at, smooth);
  }
  return null;
}

/**
 * Returns the point a moving figure's feet stand on: between the bottom middles of its cell and the next by how far it
 * has come.
 *
 * @param moving - where it is
 * @param grid - the map's grid
 * @returns the point, or `null` on a map that is not orthogonal
 */
export function footOf(moving: Moving, grid: MapGrid): PixelPoint | null {
  const from = footPoint(moving.where.cell, grid);
  if (from === null || moving.where.next === null || moving.along <= 0) return from;
  const to = footPoint(moving.where.next, grid);
  if (to === null) return from;
  return { x: from.x + (to.x - from.x) * moving.along, y: from.y + (to.y - from.y) * moving.along };
}

/**
 * Names the map a character's day shows at a minute: the map it stands or walks on, else the map of the last span
 * before the minute, else the first map of the day.
 *
 * @param day - the simulated day
 * @param minute - the minute since the day's midnight
 * @returns the map document's id, or `null` when no span of the day lies on a map
 */
export function mapAt(day: SimulatedDayJson, minute: number): string | null {
  const here = positionAt(day, minute);
  if (here !== null) return here.map;
  let before: string | null = null;
  let first: string | null = null;
  for (const span of day.spans) {
    const start = span.walking ? (span.stretches.find((stretch) => stretch.cells.length > 0)?.map ?? null) : mapOfPlace(span.place);
    const end = span.walking ? (span.stretches.findLast((stretch) => stretch.cells.length > 0)?.map ?? null) : start;
    first ??= start;
    if (span.until <= minute && end !== null) before = end;
  }
  return before ?? first;
}

/**
 * Reads the map of a place.
 *
 * @param place - the place as `map#object`, or nothing
 * @returns the map's id, or `null`
 */
function mapOfPlace(place: string | null | undefined): string | null {
  return place == null ? null : (splitPlace(place)?.map ?? null);
}

/**
 * Places a character at a visit.
 *
 * @param character - the character
 * @param span - the visit
 * @returns where it is, or `null` when the visit names no place or cell
 */
function visiting(character: string, span: SimulatedSpanJson): Whereabout | null {
  const place = span.place == null ? null : splitPlace(span.place);
  if (place === null || span.cell == null) return null;
  return {
    character,
    map: place.map,
    cell: span.cell,
    next: null,
    walking: false,
    stop: span.stop ?? null,
    place: span.place ?? null,
    facing: span.facing ?? null,
    activity: span.activity ?? null,
  };
}

/**
 * Places a character on its walk.
 *
 * @param character - the character
 * @param span - the walk
 * @param minute - the moment, with a fraction when smooth
 * @param smooth - whether the figure lies between cells
 * @returns where it is, or `null` for a walk without cells
 */
function walking(character: string, span: SimulatedSpanJson, minute: number, smooth: boolean): Moving | null {
  const steps: { readonly map: string; readonly cell: CellPointJson }[] = [];
  for (const stretch of span.stretches) {
    for (const cell of stretch.cells) steps.push({ map: stretch.map, cell });
  }
  if (steps.length === 0) return null;
  const elapsed = minute - span.from;
  const length = Math.max(1, span.until - span.from);
  const share = (elapsed * (steps.length - 1)) / length;
  const index = Math.min(steps.length - 1, Math.floor(share));
  const step = steps[index];
  const after = steps[index + 1];
  if (step === undefined) return null;
  const next = after !== undefined && after.map === step.map ? after.cell : null;
  return {
    where: {
      character,
      map: step.map,
      cell: step.cell,
      next,
      walking: true,
      stop: span.stop ?? null,
      place: null,
      facing: null,
      activity: null,
    },
    along: smooth && next !== null ? Math.min(1, Math.max(0, share - index)) : 0,
  };
}

/**
 * Lists the characters on one map at a minute, in the order the days come.
 *
 * @param days - the simulated days
 * @param map - the map document's id
 * @param minute - the minute since the day's midnight
 * @returns where each character on the map is
 */
export function figuresOn(days: readonly SimulatedDayJson[], map: string, minute: number): readonly Whereabout[] {
  const figures: Whereabout[] = [];
  for (const day of days) {
    const where = positionAt(day, minute);
    if (where !== null && where.map === map) figures.push(where);
  }
  return figures;
}

/**
 * Returns the point a figure's feet stand on: the bottom middle of its cell.
 *
 * @param cell - the cell
 * @param grid - the map's grid
 * @returns the point, or `null` on a map that is not orthogonal
 */
export function footPoint(cell: CellPointJson, grid: MapGrid): PixelPoint | null {
  if (grid.orientation !== "orthogonal") return null;
  return { x: cell.x * grid.tileWidth + grid.tileWidth / 2, y: (cell.y + 1) * grid.tileHeight };
}

/**
 * Returns the rectangle a figure of a size covers when its feet stand on a point.
 *
 * @param foot - the feet
 * @param width - the figure's width
 * @param height - the figure's height
 * @returns the rectangle
 */
export function figureRect(foot: PixelPoint, width: number, height: number): PixelRect {
  return { x: foot.x - width / 2, y: foot.y - height, width, height };
}

/**
 * Returns whether two rectangles share area or an edge.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns whether they meet
 */
export function meets(a: PixelRect, b: PixelRect): boolean {
  return a.x <= b.x + b.width && b.x <= a.x + a.width && a.y <= b.y + b.height && b.y <= a.y + a.height;
}

/**
 * Keeps the items whose rectangle meets the view, in their order.
 *
 * @param items - the items
 * @param rect - an item's rectangle
 * @param view - the view
 * @returns the items to draw
 */
export function inView<T>(items: readonly T[], rect: (item: T) => PixelRect, view: PixelRect): readonly T[] {
  return items.filter((item) => meets(rect(item), view));
}

/**
 * Names the direction a figure looks: where its walk heads, else the facing of its stop.
 *
 * @param where - where it is
 * @returns `north`, `east`, `south` or `west`, or `null` for its default
 */
export function lookDirection(where: Whereabout): string | null {
  if (where.next !== null) {
    const dx = where.next.x - where.cell.x;
    const dy = where.next.y - where.cell.y;
    if (dx === 0 && dy === 0) return null;
    if (Math.abs(dx) >= Math.abs(dy)) return dx > 0 ? "east" : "west";
    return dy > 0 ? "south" : "north";
  }
  return where.facing === null ? null : where.facing.toLowerCase();
}
