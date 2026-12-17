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
 * Where a mark on an embedded stage goes: the place, cell or pixel it settles on, the next stop of an arrow key, the
 * mark a press means, and how fast the view follows a hand at the edge.
 *
 * @packageDocumentation
 */

import type { Cell, WorldPoint } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { LocationRef } from "../../service/mapsTypes.ts";
import type { StageMark, StageTarget } from "../../stage-api/marks.ts";
import type { Size } from "../../view/canvas/camera.ts";

/** How near a named place must be to the hand for a mark to settle on it, in CSS pixels. */
export const PLACE_REACH = 12;

/** How near the edge the view starts to follow a dragged mark, in CSS pixels. */
export const EDGE = 32;

/** How fast the view follows at the very edge, in CSS pixels per second. */
export const EDGE_SPEED = 600;

/** How far an arrow key moves a mark that settles on nothing, in map pixels. */
const FREE_STEP = 8;

/** How much further an arrow key moves with Shift. */
const FAR = 5;

/** A named place a mark may settle on. */
export interface MarkPlace {
  /** The place, as it is stored. */
  readonly ref: LocationRef;
  /** The name people read; empty for none. */
  readonly name: string;
  /** Where it is, in world pixels. */
  readonly at: WorldPoint;
  /** The cell it is in. */
  readonly cell: Cell;
}

/** A target, with the place's name for people. */
export interface MarkStop {
  /** The target the embedder hears of. */
  readonly to: StageTarget;
  /** The place it settled on, or `null`. */
  readonly place: MarkPlace | null;
}

/** An arrow key with the keys held beside it. */
export interface MarkStep {
  /** The columns to the right. */
  readonly dx: number;
  /** The rows down. */
  readonly dy: number;
  /** Whether Shift is held: five times as far. */
  readonly far: boolean;
  /** Whether Alt is held: one map pixel, on nothing. */
  readonly fine: boolean;
}

/**
 * Returns where the feet of a figure stand that stands on a cell, as the stage's handle says.
 *
 * @param geometry - the map's geometry
 * @param cell - the cell
 * @returns the point in world pixels
 */
export function footOf(geometry: MapGeometry, cell: Cell): WorldPoint {
  const rect = geometry.cellRect(cell.x, cell.y);
  return { x: rect.x + rect.width / 2, y: rect.y + (geometry.orientation === "orthogonal" ? rect.height : rect.height / 2) };
}

/**
 * Returns the cell a point stands in. Feet on the lower edge of an orthogonal cell still stand in it, not in the next.
 *
 * @param geometry - the map's geometry
 * @param point - the point in world pixels
 * @returns the cell
 */
export function standsIn(geometry: MapGeometry, point: WorldPoint): Cell {
  return geometry.cellAt(geometry.orientation === "orthogonal" ? { x: point.x, y: point.y - 0.001 } : point);
}

/**
 * Returns the cell whose {@link footOf} is nearest to a point.
 *
 * @param geometry - the map's geometry
 * @param point - the point in world pixels
 * @returns the cell
 */
function cellNear(geometry: MapGeometry, point: WorldPoint): Cell {
  return geometry.cellAt(geometry.orientation === "orthogonal" ? { x: point.x, y: point.y - geometry.cellHeight / 2 } : point);
}

/**
 * Finds the place nearest to a point.
 *
 * @param places - the places
 * @param point - the point in world pixels
 * @param reach - how far it may be, in world pixels
 * @returns the place, the first of several equally near, or `null`
 */
function nearest(places: readonly MarkPlace[], point: WorldPoint, reach: number): MarkPlace | null {
  let best: MarkPlace | null = null;
  let distance = Infinity;
  for (const place of places) {
    const away = Math.hypot(place.at.x - point.x, place.at.y - point.y);
    if (away <= reach && away < distance) {
      best = place;
      distance = away;
    }
  }
  return best;
}

/**
 * Makes a stop.
 *
 * @param at - the point
 * @param cell - the cell
 * @param place - the place, or `null`
 * @returns the stop, frozen as far as the embedder gets it
 */
function stopAt(at: WorldPoint, cell: Cell, place: MarkPlace | null): MarkStop {
  return { to: Object.freeze({ at: Object.freeze({ x: at.x, y: at.y }), cell: Object.freeze({ x: cell.x, y: cell.y }), place: place === null ? null : place.ref }), place };
}

/**
 * Makes the stop of a mark at a place.
 *
 * @param place - the place
 * @returns the stop
 */
function stopAtPlace(place: MarkPlace): MarkStop {
  return stopAt(place.at, place.cell, place);
}

/**
 * Makes the stop of a mark that settles on nothing: on the nearest whole map pixel.
 *
 * @param geometry - the map's geometry
 * @param point - the point in world pixels
 * @returns the stop
 */
function stopFree(geometry: MapGeometry, point: WorldPoint): MarkStop {
  const at = { x: Math.round(point.x), y: Math.round(point.y) };
  return stopAt(at, standsIn(geometry, at), null);
}

/**
 * Returns where a mark under a pointer settles: on the nearest place in reach, else on the cell whose foot is nearest,
 * else on the map pixel.
 *
 * @param geometry - the map's geometry
 * @param hand - where the pointer holds it, in world pixels
 * @param options - what it settles on, whether the person asked to move freely, the places in view and the zoom
 * @returns the stop
 */
export function stopUnder(
  geometry: MapGeometry,
  hand: WorldPoint,
  options: { readonly snap: StageMark["snap"]; readonly free: boolean; readonly places: readonly MarkPlace[]; readonly zoom: number },
): MarkStop {
  const { snap = "cell", free, places, zoom } = options;
  if (free || snap === "none") {
    return stopFree(geometry, hand);
  }
  const place = snap === "place" ? nearest(places, hand, PLACE_REACH / zoom) : null;
  if (place !== null) {
    return stopAtPlace(place);
  }
  const cell = cellNear(geometry, hand);
  return stopAt(footOf(geometry, cell), cell, null);
}

/**
 * Returns the next stop of a mark moved by an arrow key: a cell on, at the place in that cell if there is one.
 *
 * @remarks
 * Keys settle on a place only in the cell they reach, whatever the zoom: a reach in screen pixels would hold the mark at
 * a place for several presses on a map seen from afar.
 *
 * @param geometry - the map's geometry
 * @param from - where the mark is, in world pixels
 * @param step - the key
 * @param snap - what the mark settles on
 * @param places - the places in view
 * @returns the stop
 */
export function stopAfter(geometry: MapGeometry, from: WorldPoint, step: MarkStep, snap: StageMark["snap"], places: readonly MarkPlace[]): MarkStop {
  const { dx, dy, far, fine } = step;
  if (fine || snap === "none") {
    const pixels = fine ? 1 : FREE_STEP * (far ? FAR : 1);
    return stopFree(geometry, { x: from.x + dx * pixels, y: from.y + dy * pixels });
  }
  // A mark at a place is in the place's cell, which the edge between two cells alone does not tell.
  const start = (snap === "place" ? nearest(places, from, 0.5)?.cell : undefined) ?? standsIn(geometry, from);
  const cells = far ? FAR : 1;
  const cell = { x: start.x + dx * cells, y: start.y + dy * cells };
  const foot = footOf(geometry, cell);
  const place = snap === "place" ? nearest(places.filter((each) => each.cell.x === cell.x && each.cell.y === cell.y), foot, Infinity) : null;
  return place === null ? stopAt(foot, cell, null) : stopAtPlace(place);
}

/**
 * Chooses the mark a press means where several overlap: the selected one, else the nearest to the pointer, else the one
 * on top.
 *
 * @typeParam T - the mark
 * @param under - the marks under the pointer, the topmost last, each with its distance to the pointer
 * @returns the mark, or `null` when there is none
 */
export function markUnder<T extends { readonly selected: boolean; readonly distance: number }>(under: readonly T[]): T | null {
  let best: T | null = null;
  for (const mark of under) {
    if (best === null || (mark.selected !== best.selected ? mark.selected : mark.distance <= best.distance)) {
      best = mark;
    }
  }
  return best;
}

/**
 * Returns how hard one edge pulls the view.
 *
 * @param distance - how far the pointer is from the edge, below 0 outside the stage
 * @param pressed - how far it was when the mark was taken; a mark taken close to the edge pulls only further out
 * @returns the pull, from 0 to 1
 */
function pull(distance: number, pressed: number): number {
  const from = Math.min(EDGE, Math.max(0, pressed));
  return Math.min(1, Math.max(0, (from - distance) / EDGE));
}

/**
 * Returns how fast the view follows a dragged mark near the stage's edge.
 *
 * @param pointer - where the pointer is, in CSS pixels from the stage's top left
 * @param pressed - where it was when the mark was taken
 * @param size - the stage's size
 * @returns the speed to the right and down, in CSS pixels per second
 */
export function edgeSpeed(pointer: WorldPoint, pressed: WorldPoint, size: Size): WorldPoint {
  const along = (at: number, start: number, length: number): number => (pull(length - at, length - start) - pull(at, start)) * EDGE_SPEED;
  return { x: along(pointer.x, pressed.x, size.width), y: along(pointer.y, pressed.y, size.height) };
}
