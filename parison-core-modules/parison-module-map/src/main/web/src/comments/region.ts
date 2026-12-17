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
 * The anchor of comments on maps as the browser reads and writes it: the marks a person drew, the layer, the cells
 * they cover and the view they were drawn in; and the arithmetic on them.
 *
 * @remarks
 * The shape is the server's `core.map:comment-region` in data version 1. Kept free of React, so it is tested alone.
 *
 * @packageDocumentation
 */

import type { CommentAnchorType } from "@parison/module-sdk";

import type { WorldPoint, WorldRect } from "../render/geometry.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { CellBox, CommentRegion, RegionMark, RegionPoint, RegionView } from "./regionTypes.ts";

export type { CellBox, CommentRegion, MarkKind, RegionMark, RegionPoint, RegionView } from "./regionTypes.ts";

/** The anchor type of comments on maps. */
export const REGION: CommentAnchorType = Object.freeze({ type: "core.map:comment-region", version: 1 });

/** The most marks of one region. */
export const MAX_MARKS = 64;

/** The most cells of one region's marks together. */
export const MAX_CELLS = 4096;

/** The most points of one region's marks together. */
export const MAX_POINTS = 16_384;

/** A color of sketches with the key of its name; a sketch is the person's drawing, so its color is data. */
export interface SketchColor {
  /** `#rrggbb`. */
  readonly color: string;
  /** The key of its name under `comments.bar.colors`. */
  readonly name: "yellow" | "red" | "blue" | "violet" | "white";
}

/** The colors a person sketches in, the first by default; they stand out on the greens and grays of tile maps. */
export const SKETCH_COLORS: readonly SketchColor[] = Object.freeze([
  { color: "#ffe240", name: "yellow" },
  { color: "#ff4d4d", name: "red" },
  { color: "#4da6ff", name: "blue" },
  { color: "#c77dff", name: "violet" },
  { color: "#ffffff", name: "white" },
]);

/**
 * Returns the world points of a mark, for its bounds; marks of cells answer their cells' corners.
 *
 * @param mark - the mark
 * @param geometry - the map's geometry
 * @returns the points
 */
function markPoints(mark: RegionMark, geometry: MapGeometry): readonly WorldPoint[] {
  switch (mark.kind) {
    case "rect": {
      const a = geometry.cellRect(mark.x, mark.y);
      const b = geometry.cellRect(mark.x + mark.width - 1, mark.y + mark.height - 1);
      return [
        { x: a.x, y: a.y },
        { x: b.x + b.width, y: b.y + b.height },
      ];
    }
    case "cells":
      return mark.cells.flatMap(([x, y]) => {
        const rect = geometry.cellRect(x, y);
        return [
          { x: rect.x, y: rect.y },
          { x: rect.x + rect.width, y: rect.y + rect.height },
        ];
      });
    case "pin":
      return [{ x: mark.at[0], y: mark.at[1] }];
    case "arrow":
      return [
        { x: mark.from[0], y: mark.from[1] },
        { x: mark.to[0], y: mark.to[1] },
      ];
    case "lasso":
    case "sketch":
      return mark.points.map(([x, y]) => ({ x, y }));
  }
}

/**
 * Returns the world rectangle around marks.
 *
 * @param marks - the marks
 * @param geometry - the map's geometry
 * @returns the rectangle, or `null` for no marks
 */
export function worldBounds(marks: readonly RegionMark[], geometry: MapGeometry): WorldRect | null {
  let x0 = Infinity;
  let y0 = Infinity;
  let x1 = -Infinity;
  let y1 = -Infinity;
  for (const mark of marks) {
    for (const point of markPoints(mark, geometry)) {
      x0 = Math.min(x0, point.x);
      y0 = Math.min(y0, point.y);
      x1 = Math.max(x1, point.x);
      y1 = Math.max(y1, point.y);
    }
  }
  return x0 === Infinity ? null : { x: x0, y: y0, width: x1 - x0, height: y1 - y0 };
}

/**
 * Returns the cells marks cover: the rectangle of cells around them.
 *
 * @example
 * ```ts
 * cellBounds([{ kind: "rect", x: 0, y: 180, width: 9, height: 24 }], geometry); // { x: 0, y: 180, width: 9, height: 24 }
 * ```
 *
 * @param marks - the marks
 * @param geometry - the map's geometry
 * @returns the cells, or `undefined` for no marks
 */
export function cellBounds(marks: readonly RegionMark[], geometry: MapGeometry): CellBox | undefined {
  let x0 = Infinity;
  let y0 = Infinity;
  let x1 = -Infinity;
  let y1 = -Infinity;
  const take = (x: number, y: number): void => {
    x0 = Math.min(x0, x);
    y0 = Math.min(y0, y);
    x1 = Math.max(x1, x);
    y1 = Math.max(y1, y);
  };
  for (const mark of marks) {
    if (mark.kind === "rect") {
      take(mark.x, mark.y);
      take(mark.x + mark.width - 1, mark.y + mark.height - 1);
    } else if (mark.kind === "cells") {
      mark.cells.forEach(([x, y]) => take(x, y));
    } else {
      for (const point of markPoints(mark, geometry)) {
        const cell = geometry.cellAt(point);
        take(cell.x, cell.y);
      }
    }
  }
  return x0 === Infinity ? undefined : { x: x0, y: y0, width: x1 - x0 + 1, height: y1 - y0 + 1 };
}

/**
 * Returns the point a thread's pin stands at: the top left corner of its marks, in world pixels.
 *
 * @param region - the region
 * @param geometry - the map's geometry
 * @returns the point, or `null` for a region without marks
 */
export function pinPoint(region: CommentRegion, geometry: MapGeometry): WorldPoint | null {
  const first = region.marks[0];
  if (first?.kind === "pin") {
    return { x: first.at[0], y: first.at[1] };
  }
  const box = worldBounds(region.marks, geometry);
  return box === null ? null : { x: box.x, y: box.y };
}

/**
 * Tells whether a value is a finite number.
 *
 * @param value - the value
 * @returns whether it is one
 */
function finite(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value);
}

/**
 * Reads a point of a stored mark.
 *
 * @param value - the value, `[x, y]`
 * @returns the point, or `null` when it is no pair of finite numbers
 */
function pointOf(value: unknown): RegionPoint | null {
  return Array.isArray(value) && value.length === 2 && finite(value[0]) && finite(value[1]) ? [value[0], value[1]] : null;
}

/**
 * Reads the points of a stored mark, leaving out those that are no points.
 *
 * @param value - the value
 * @returns the points
 */
function pointsOf(value: unknown): RegionPoint[] {
  return Array.isArray(value)
    ? value.flatMap((each) => {
        const point = pointOf(each);
        return point === null ? [] : [point];
      })
    : [];
}

/**
 * Reads one stored mark, checking every field the drawing reads, since an anchor that no longer decodes on the server
 * comes back as it was stored.
 *
 * @param value - the stored mark
 * @returns the mark, or `null` when the browser cannot draw it
 */
function readMark(value: unknown): RegionMark | null {
  if (typeof value !== "object" || value === null) {
    return null;
  }
  const mark = value as Record<string, unknown>;
  switch (mark["kind"]) {
    case "rect": {
      const { x, y, width, height } = mark;
      return finite(x) && finite(y) && finite(width) && finite(height) && width > 0 && height > 0 ? { kind: "rect", x, y, width, height } : null;
    }
    case "cells": {
      const cells = pointsOf(mark["cells"]);
      return cells.length === 0 ? null : { kind: "cells", cells };
    }
    case "pin": {
      const at = pointOf(mark["at"]);
      return at === null ? null : { kind: "pin", at };
    }
    case "lasso": {
      const points = pointsOf(mark["points"]);
      return points.length === 0 ? null : { kind: "lasso", points };
    }
    case "arrow": {
      const from = pointOf(mark["from"]);
      const to = pointOf(mark["to"]);
      return from === null || to === null ? null : { kind: "arrow", from, to };
    }
    case "sketch": {
      const points = pointsOf(mark["points"]);
      const color = mark["color"];
      const width = mark["width"];
      return points.length === 0 || typeof color !== "string" || !finite(width) || width <= 0 ? null : { kind: "sketch", points, color, width };
    }
    default:
      return null;
  }
}

/**
 * Reads a region that came from the server, leaving out marks the browser does not draw.
 *
 * @param data - the anchor's data in data version 1
 * @returns the region, or `null` when it has no mark the browser knows
 */
export function readRegion(data: unknown): CommentRegion | null {
  if (typeof data !== "object" || data === null) {
    return null;
  }
  const raw = data as { readonly marks?: unknown; readonly layer?: unknown; readonly bounds?: unknown; readonly view?: unknown };
  if (!Array.isArray(raw.marks)) {
    return null;
  }
  const marks = (raw.marks as unknown[]).flatMap((mark) => {
    const read = readMark(mark);
    return read === null ? [] : [read];
  });
  if (marks.length === 0) {
    return null;
  }
  const view = raw.view as RegionView | undefined;
  return {
    marks,
    ...(typeof raw.layer === "string" ? { layer: raw.layer } : {}),
    ...(typeof raw.bounds === "object" && raw.bounds !== null ? { bounds: raw.bounds as CellBox } : {}),
    ...(typeof view === "object" && view !== null && finite(view.zoom) && view.zoom > 0 && finite(view.x) && finite(view.y)
      ? {
          view: {
            x: view.x,
            y: view.y,
            zoom: view.zoom,
            variants: typeof view.variants === "object" && view.variants !== null ? Object.fromEntries(Object.entries(view.variants).filter((entry): entry is [string, string] => typeof entry[1] === "string")) : {},
            layers: Array.isArray(view.layers) ? view.layers.filter((layer): layer is string => typeof layer === "string") : [],
          },
        }
      : {}),
  };
}

/**
 * Counts the cells and points of marks, as the server's limits count them.
 *
 * @param marks - the marks
 * @returns the cells and the points
 */
export function sizeOf(marks: readonly RegionMark[]): { readonly cells: number; readonly points: number } {
  let cells = 0;
  let points = 0;
  for (const mark of marks) {
    if (mark.kind === "cells") {
      cells += mark.cells.length;
    } else if (mark.kind === "lasso" || mark.kind === "sketch") {
      points += mark.points.length;
    } else if (mark.kind === "arrow") {
      points += 2;
    } else if (mark.kind === "pin") {
      points += 1;
    }
  }
  return { cells, points };
}

/**
 * Rounds a world coordinate to a tenth of a pixel, so stored regions stay small.
 *
 * @param value - the coordinate
 * @returns the rounded coordinate
 */
export function roundPixel(value: number): number {
  return Math.round(value * 10) / 10;
}

/**
 * Measures how far a point lies from a line segment.
 *
 * @param point - the point
 * @param from - the segment's start
 * @param to - its end
 * @returns the distance
 */
function segmentDistance(point: WorldPoint, from: RegionPoint, to: RegionPoint): number {
  const dx = to[0] - from[0];
  const dy = to[1] - from[1];
  const length = dx * dx + dy * dy;
  const t = length === 0 ? 0 : Math.max(0, Math.min(1, ((point.x - from[0]) * dx + (point.y - from[1]) * dy) / length));
  return Math.hypot(point.x - (from[0] + t * dx), point.y - (from[1] + t * dy));
}

/**
 * Tells whether a point lies inside a polygon.
 *
 * @param point - the point
 * @param polygon - the corners
 * @returns whether it lies inside
 */
function inside(point: WorldPoint, polygon: readonly RegionPoint[]): boolean {
  let within = false;
  for (let index = 0, previous = polygon.length - 1; index < polygon.length; previous = index++) {
    const a = polygon[index];
    const b = polygon[previous];
    if (a !== undefined && b !== undefined && a[1] > point.y !== b[1] > point.y && point.x < ((b[0] - a[0]) * (point.y - a[1])) / (b[1] - a[1]) + a[0]) {
      within = !within;
    }
  }
  return within;
}

/**
 * Tells whether a place on the map hits a region: a cell it marks, a point inside an area it outlines, or a point near
 * one of its lines.
 *
 * @param region - the region
 * @param cell - the cell of the place, or `null` outside the grid
 * @param world - the place in world pixels
 * @param reach - how near a line must be, in world pixels
 * @returns whether it hits
 */
export function regionHits(region: CommentRegion, cell: { readonly x: number; readonly y: number } | null, world: WorldPoint, reach: number): boolean {
  return region.marks.some((mark) => {
    switch (mark.kind) {
      case "rect":
        return cell !== null && cell.x >= mark.x && cell.x < mark.x + mark.width && cell.y >= mark.y && cell.y < mark.y + mark.height;
      case "cells":
        return cell !== null && mark.cells.some(([x, y]) => x === cell.x && y === cell.y);
      case "pin":
        return Math.hypot(world.x - mark.at[0], world.y - mark.at[1]) <= reach;
      case "lasso":
        return (mark.points.length >= 3 && inside(world, mark.points)) || mark.points.some((point, index) => {
          const next = mark.points[(index + 1) % mark.points.length];
          return next !== undefined && segmentDistance(world, point, next) <= reach;
        });
      case "arrow":
        return segmentDistance(world, mark.from, mark.to) <= reach;
      case "sketch":
        return mark.points.length === 1
          ? mark.points[0] !== undefined && Math.hypot(world.x - mark.points[0][0], world.y - mark.points[0][1]) <= reach + mark.width
          : mark.points.some((point, index) => {
              const next = mark.points[index + 1];
              return next !== undefined && segmentDistance(world, point, next) <= reach + mark.width / 2;
            });
    }
  });
}

/**
 * Tells whether a point lies near a path of world points.
 *
 * @param points - the path
 * @param world - the point
 * @param reach - how near, in world pixels
 * @param closed - whether the path closes back to its start
 * @returns whether it lies that near
 */
export function nearPath(points: readonly WorldPoint[], world: WorldPoint, reach: number, closed: boolean): boolean {
  const count = closed ? points.length : points.length - 1;
  for (let index = 0; index < count; index++) {
    const a = points[index];
    const b = points[(index + 1) % points.length];
    if (a !== undefined && b !== undefined && segmentDistance(world, [a.x, a.y], [b.x, b.y]) <= reach) {
      return true;
    }
  }
  return false;
}
