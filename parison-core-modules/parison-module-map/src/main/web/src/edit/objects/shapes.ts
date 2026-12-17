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
 * The geometry of objects for the object tools: the space objects are stored in, snapping, new objects, and the
 * changes a move, a resize, a turn or an edit of a vertex makes, on every orientation.
 *
 * @remarks
 * Objects are stored in the map's object space, which the renderer maps to map pixels with the geometry's object
 * matrix: map pixels on orthogonal, staggered and hexagonal maps, Tiled's projected space on isometric ones, where both
 * axes count cell heights along the grid's diagonals. Everything here works in object space and asks the geometry for
 * the rest, so no orientation is treated as orthogonal.
 *
 * A tile object is the exception Tiled makes: its anchor is a point of object space, but its sprite is drawn upright
 * in map pixels at the projected anchor, and it turns about that anchor. Its frame (see {@link frameOf}) therefore
 * lives in map pixels.
 *
 * @packageDocumentation
 */

import type { LiveJson } from "@parison/module-sdk";

import type { MapGeometry } from "../../render/orientation.ts";
import type { WorldPoint, WorldRect } from "../../render/geometry.ts";
import type { RenderObject } from "../../render/layers/layers.ts";

/** A point in the map's object space. */
export interface ObjectPoint {
  /** The horizontal coordinate. */
  readonly x: number;
  /** The vertical coordinate. */
  readonly y: number;
}

/** How positions snap: to cells, to half cells, or to whole pixels. A modifier key frees them. */
export type SnapMode = "cell" | "half" | "pixel";

/** The snap modes in the order the bar offers them. */
export const SNAP_MODES: readonly SnapMode[] = ["cell", "half", "pixel"];

/** An affine matrix `[a, b, c, d, e, f]`: `x' = a x + c y + e`, `y' = b x + d y + f`. */
type Affine = readonly [number, number, number, number, number, number];

/**
 * Applies a matrix to a point.
 *
 * @param m - the matrix
 * @param p - the point
 * @returns the mapped point
 */
function apply(m: Affine, p: { readonly x: number; readonly y: number }): WorldPoint {
  return { x: m[0] * p.x + m[2] * p.y + m[4], y: m[1] * p.x + m[3] * p.y + m[5] };
}

/**
 * Inverts a matrix.
 *
 * @param m - the matrix
 * @returns the inverse
 */
function invert(m: Affine): Affine {
  const det = m[0] * m[3] - m[1] * m[2];
  const a = m[3] / det;
  const b = -m[1] / det;
  const c = -m[2] / det;
  const d = m[0] / det;
  return [a, b, c, d, -(a * m[4] + c * m[5]), -(b * m[4] + d * m[5])];
}

/** The object space of a map: how it maps to map pixels, how it snaps, and the size of a cell in it. */
export interface ObjectSpace {
  /** The geometry it was made from. */
  readonly geometry: MapGeometry;
  /** The size of a cell along the axes of object space, the step of the arrow keys at cell snapping. */
  readonly cell: { readonly width: number; readonly height: number };
  /**
   * Maps a point of object space to map pixels.
   *
   * @param point - the point
   * @returns the point in map pixels
   */
  toWorld(point: ObjectPoint): WorldPoint;
  /**
   * Maps a point in map pixels to object space.
   *
   * @param point - the point in map pixels
   * @returns the point in object space
   */
  toObject(point: WorldPoint): ObjectPoint;
  /**
   * Snaps a point of object space.
   *
   * @param point - the point
   * @param mode - the snap mode
   * @returns the snapped point
   */
  snap(point: ObjectPoint, mode: SnapMode): ObjectPoint;
  /**
   * Returns the step one press of an arrow key moves a selection by.
   *
   * @param mode - the snap mode
   * @returns the step along each axis of object space
   */
  step(mode: SnapMode): { readonly x: number; readonly y: number };
  /**
   * Returns the box that covers the snap squares under two points, both included: the square a press lands in and
   * the square a release lands in, wherever inside them the pointer is, as a rectangle of cells is painted. Where
   * object space has no regular grid (staggered and hexagonal maps) the two points snap to their nearest corners
   * instead.
   *
   * @param a - one point, such as where a drag started
   * @param b - the other, such as where it is now
   * @param mode - the snap mode, which sets the size of a square: a cell, half a cell or a pixel
   * @returns the box's top-left and bottom-right corners in object space
   */
  cover(a: ObjectPoint, b: ObjectPoint, mode: SnapMode): readonly [ObjectPoint, ObjectPoint];
}

/**
 * Rounds a coordinate to a thousandth, so snapped and moved positions stay short in the stored text.
 *
 * @param value - the coordinate
 * @returns the rounded coordinate
 */
export function tidy(value: number): number {
  const rounded = Math.round(value * 1000) / 1000;
  return Object.is(rounded, -0) ? 0 : rounded;
}

/**
 * Returns the object space of a map's geometry.
 *
 * @remarks
 * On orthogonal and isometric maps the grid of object space is regular, so a point snaps to the nearest multiple of
 * a cell or half a cell. Staggered and hexagonal maps have no regular grid in pixels; a point snaps to the nearest
 * cell origin (cell snapping) or the nearest origin, middle or edge middle of a cell (half cell snapping), taken from
 * the geometry's own cells around it.
 *
 * @param geometry - the map's geometry
 * @returns the object space
 */
export function objectSpaceOf(geometry: MapGeometry): ObjectSpace {
  const matrix = geometry.objectMatrix() as Affine;
  const inverse = invert(matrix);
  const orientation = geometry.orientation;
  const cell = orientation === "isometric"
    ? { width: geometry.cellHeight, height: geometry.cellHeight }
    : { width: geometry.cellWidth, height: geometry.cellHeight };
  const regular = orientation === "orthogonal" || orientation === "isometric";
  const snap = (point: ObjectPoint, mode: SnapMode): ObjectPoint => {
    if (mode === "pixel") {
      return { x: Math.round(point.x), y: Math.round(point.y) };
    }
    if (regular) {
      const sx = mode === "cell" ? cell.width : cell.width / 2;
      const sy = mode === "cell" ? cell.height : cell.height / 2;
      return { x: tidy(Math.round(point.x / sx) * sx), y: tidy(Math.round(point.y / sy) * sy) };
    }
    const at = geometry.cellAt(point);
    let best: WorldPoint = point;
    let distance = Infinity;
    for (let dy = -1; dy <= 1; dy++) {
      for (let dx = -1; dx <= 1; dx++) {
        const rect = geometry.cellRect(at.x + dx, at.y + dy);
        const candidates: WorldPoint[] = mode === "cell"
          ? [{ x: rect.x, y: rect.y }]
          : [
              { x: rect.x, y: rect.y },
              { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 },
              { x: rect.x + rect.width / 2, y: rect.y },
              { x: rect.x, y: rect.y + rect.height / 2 },
            ];
        for (const candidate of candidates) {
          const d = Math.hypot(candidate.x - point.x, candidate.y - point.y);
          if (d < distance) {
            distance = d;
            best = candidate;
          }
        }
      }
    }
    return { x: tidy(best.x), y: tidy(best.y) };
  };
  return {
    geometry,
    cell,
    toWorld: (point) => apply(matrix, point),
    toObject: (point) => apply(inverse, point),
    snap,
    step: (mode) => (mode === "pixel" ? { x: 1, y: 1 } : mode === "half" ? { x: cell.width / 2, y: cell.height / 2 } : { x: cell.width, y: cell.height }),
    cover: (a, b, mode) => {
      if (!regular) {
        const [p, q] = [snap(a, mode), snap(b, mode)];
        return [{ x: Math.min(p.x, q.x), y: Math.min(p.y, q.y) }, { x: Math.max(p.x, q.x), y: Math.max(p.y, q.y) }];
      }
      // The square under a point is the one its floor names: a point low and right inside a cell is still that cell.
      const sx = mode === "pixel" ? 1 : mode === "half" ? cell.width / 2 : cell.width;
      const sy = mode === "pixel" ? 1 : mode === "half" ? cell.height / 2 : cell.height;
      const x0 = Math.floor(Math.min(a.x, b.x) / sx);
      const y0 = Math.floor(Math.min(a.y, b.y) / sy);
      const x1 = Math.floor(Math.max(a.x, b.x) / sx) + 1;
      const y1 = Math.floor(Math.max(a.y, b.y) / sy) + 1;
      return [{ x: tidy(x0 * sx), y: tidy(y0 * sy) }, { x: tidy(x1 * sx), y: tidy(y1 * sy) }];
    },
  };
}

/** The object fields the tools change. */
export type ObjectChanges = Record<string, LiveJson>;

/**
 * Turns a point about a center.
 *
 * @param point - the point
 * @param center - the center
 * @param degrees - the angle, clockwise
 * @returns the turned point
 */
export function turn(point: { readonly x: number; readonly y: number }, center: { readonly x: number; readonly y: number }, degrees: number): WorldPoint {
  if (degrees === 0) {
    return { x: point.x, y: point.y };
  }
  const radians = (degrees * Math.PI) / 180;
  const cos = Math.cos(radians);
  const sin = Math.sin(radians);
  const dx = point.x - center.x;
  const dy = point.y - center.y;
  return { x: center.x + dx * cos - dy * sin, y: center.y + dx * sin + dy * cos };
}

/**
 * Normalizes an angle to the range Tiled writes, -180 (exclusive) to 180 degrees.
 *
 * @param degrees - the angle
 * @returns the normalized angle, rounded to a thousandth
 */
export function normalAngle(degrees: number): number {
  let angle = ((degrees % 360) + 360) % 360;
  if (angle > 180) {
    angle -= 360;
  }
  return tidy(angle);
}

/** How a tile object's sprite hangs from its anchor. */
export type TileAlignment = "bottomleft" | "bottom";

/**
 * The frame of an object: the unrotated box its handles sit on, relative to its pivot, and the space the frame lives
 * in. Shapes have their frame in object space with the pivot at their position; tile objects in map pixels with the
 * pivot at the projected anchor.
 */
export interface ObjectFrame {
  /** Whether the frame is in map pixels (a tile object) rather than object space. */
  readonly world: boolean;
  /** The pivot the object turns about, in the frame's space. */
  readonly pivot: WorldPoint;
  /** The box relative to the pivot, before the turn. */
  readonly box: WorldRect;
  /** The turn in degrees, clockwise about the pivot. */
  readonly rotation: number;
}

/**
 * Returns the frame of an object.
 *
 * @param object - the object
 * @param space - the object space
 * @param alignment - how tile objects hang from their anchor
 * @returns the frame; a point has an empty box
 */
export function frameOf(object: RenderObject, space: ObjectSpace, alignment: TileAlignment): ObjectFrame {
  if (object.gid !== 0) {
    const width = object.width > 0 ? object.width : space.geometry.cellWidth;
    const height = object.height > 0 ? object.height : space.geometry.cellHeight;
    return {
      world: true,
      pivot: space.toWorld(object),
      box: { x: alignment === "bottom" ? -width / 2 : 0, y: -height, width, height },
      rotation: object.rotation,
    };
  }
  if ((object.shape === "polygon" || object.shape === "polyline") && object.points !== undefined && object.points.length > 0) {
    const xs = object.points.map((point) => point.x);
    const ys = object.points.map((point) => point.y);
    const minX = Math.min(...xs);
    const minY = Math.min(...ys);
    return { world: false, pivot: { x: object.x, y: object.y }, box: { x: minX, y: minY, width: Math.max(...xs) - minX, height: Math.max(...ys) - minY }, rotation: object.rotation };
  }
  if (object.shape === "point") {
    return { world: false, pivot: { x: object.x, y: object.y }, box: { x: 0, y: 0, width: 0, height: 0 }, rotation: 0 };
  }
  return { world: false, pivot: { x: object.x, y: object.y }, box: { x: 0, y: 0, width: object.width, height: object.height }, rotation: object.rotation };
}

/**
 * Maps a point of a frame's local, unrotated coordinates to object space.
 *
 * @param frame - the frame
 * @param local - the point relative to the pivot, before the turn
 * @param space - the object space
 * @returns the point in object space
 */
export function frameToObject(frame: ObjectFrame, local: WorldPoint, space: ObjectSpace): ObjectPoint {
  const placed = turn({ x: frame.pivot.x + local.x, y: frame.pivot.y + local.y }, frame.pivot, frame.rotation);
  return frame.world ? space.toObject(placed) : placed;
}

/**
 * Maps a point of object space to a frame's local, unrotated coordinates.
 *
 * @param frame - the frame
 * @param point - the point in object space
 * @param space - the object space
 * @returns the point relative to the pivot, before the turn
 */
export function objectToFrame(frame: ObjectFrame, point: ObjectPoint, space: ObjectSpace): WorldPoint {
  const inFrame = frame.world ? space.toWorld(point) : point;
  const back = turn(inFrame, frame.pivot, -frame.rotation);
  return { x: back.x - frame.pivot.x, y: back.y - frame.pivot.y };
}

/** A handle of the selection: the eight resize handles of the frame, named by compass. */
export type ResizeHandle = "n" | "ne" | "e" | "se" | "s" | "sw" | "w" | "nw";

/** The resize handles, clockwise from the top. */
export const RESIZE_HANDLES: readonly ResizeHandle[] = ["n", "ne", "e", "se", "s", "sw", "w", "nw"];

/**
 * Returns where a resize handle sits in a frame's local coordinates.
 *
 * @param box - the frame's box
 * @param handle - the handle
 * @returns the local point
 */
export function handlePoint(box: WorldRect, handle: ResizeHandle): WorldPoint {
  const x = handle.includes("w") ? box.x : handle.includes("e") ? box.x + box.width : box.x + box.width / 2;
  const y = handle.includes("n") ? box.y : handle.includes("s") ? box.y + box.height : box.y + box.height / 2;
  return { x, y };
}

/**
 * Tells whether an object can be resized: points cannot, nor objects without a frame.
 *
 * @param object - the object
 * @returns `true` when it has resize handles
 */
export function resizable(object: RenderObject): boolean {
  return object.shape !== "point";
}

/**
 * Returns the changes that resize an object by dragging one of its handles to a point; the opposite side stays where
 * it is. A polygon or polyline scales its points; a tile object keeps its sprite anchored as its tileset says.
 *
 * @param object - the object
 * @param handle - the handle dragged
 * @param to - where the handle is now, in object space
 * @param space - the object space
 * @param alignment - how tile objects hang from their anchor
 * @param keepRatio - whether the box keeps its proportions
 * @returns the changes, or `null` when the object has no size to change
 */
export function resizeChanges(object: RenderObject, handle: ResizeHandle, to: ObjectPoint, space: ObjectSpace, alignment: TileAlignment, keepRatio = false): ObjectChanges | null {
  if (!resizable(object)) {
    return null;
  }
  const frame = frameOf(object, space, alignment);
  const box = frame.box;
  const local = objectToFrame(frame, to, space);
  let left = box.x;
  let top = box.y;
  let right = box.x + box.width;
  let bottom = box.y + box.height;
  if (handle.includes("w")) {
    left = Math.min(local.x, right);
  }
  if (handle.includes("e")) {
    right = Math.max(local.x, left);
  }
  if (handle.includes("n")) {
    top = Math.min(local.y, bottom);
  }
  if (handle.includes("s")) {
    bottom = Math.max(local.y, top);
  }
  if (keepRatio && box.width > 0 && box.height > 0 && handle.length === 2) {
    const scale = Math.max((right - left) / box.width, (bottom - top) / box.height);
    const width = box.width * scale;
    const height = box.height * scale;
    if (handle.includes("w")) {
      left = right - width;
    } else {
      right = left + width;
    }
    if (handle.includes("n")) {
      top = bottom - height;
    } else {
      bottom = top + height;
    }
  }
  const width = right - left;
  const height = bottom - top;
  if (frame.world) {
    // The anchor goes where the sprite's alignment puts it in the new box.
    const anchorLocal = { x: alignment === "bottom" ? left + width / 2 : left, y: bottom };
    const anchor = frameToObject(frame, anchorLocal, space);
    return { x: tidy(anchor.x), y: tidy(anchor.y), width: tidy(width), height: tidy(height) };
  }
  if ((object.shape === "polygon" || object.shape === "polyline") && object.points !== undefined) {
    const sx = box.width === 0 ? 1 : width / box.width;
    const sy = box.height === 0 ? 1 : height / box.height;
    const points = object.points.flatMap((point) => [tidy(left + (point.x - box.x) * sx), tidy(top + (point.y - box.y) * sy)]);
    return { points };
  }
  const origin = frameToObject(frame, { x: left, y: top }, space);
  return { x: tidy(origin.x), y: tidy(origin.y), width: tidy(width), height: tidy(height) };
}

/**
 * Returns the middle of an object's frame in object space, the center a turn by the handle or a key goes about.
 *
 * @param object - the object
 * @param space - the object space
 * @param alignment - how tile objects hang from their anchor
 * @returns the middle
 */
export function middleOf(object: RenderObject, space: ObjectSpace, alignment: TileAlignment): ObjectPoint {
  const frame = frameOf(object, space, alignment);
  return frameToObject(frame, { x: frame.box.x + frame.box.width / 2, y: frame.box.y + frame.box.height / 2 }, space);
}

/**
 * Returns the changes that turn an object by an angle about a center, as Tiled turns a selection: the rotation grows
 * by the angle and the position goes round the center. A point only moves.
 *
 * @param object - the object
 * @param degrees - the angle, clockwise
 * @param center - the center in object space
 * @param space - the object space
 * @returns the changes
 */
export function turnChanges(object: RenderObject, degrees: number, center: ObjectPoint, space: ObjectSpace): ObjectChanges {
  // A tile object turns in map pixels about its projected anchor; a shape in object space about its position.
  const world = object.gid !== 0;
  const pivot = world ? space.toWorld(object) : { x: object.x, y: object.y };
  const middle = world ? space.toWorld(center) : center;
  const moved = turn(pivot, middle, degrees);
  const position = world ? space.toObject(moved) : moved;
  if (object.shape === "point") {
    return { x: tidy(position.x), y: tidy(position.y) };
  }
  return { x: tidy(position.x), y: tidy(position.y), rotation: normalAngle(object.rotation + degrees) };
}

/**
 * Returns the angle a turn handle dragged from one point to another turns by, about a center.
 *
 * @param center - the center
 * @param from - where the drag started
 * @param to - where it is now
 * @param free - whether the angle is free; otherwise it snaps to 15 degrees, as Tiled's does with Shift
 * @returns the angle in degrees, clockwise
 */
export function dragAngle(center: ObjectPoint, from: ObjectPoint, to: ObjectPoint, free: boolean): number {
  const start = Math.atan2(from.y - center.y, from.x - center.x);
  const now = Math.atan2(to.y - center.y, to.x - center.x);
  const degrees = ((now - start) * 180) / Math.PI;
  return free ? tidy(degrees) : Math.round(degrees / 15) * 15;
}

/**
 * Returns the points of a polygon or polyline in object space.
 *
 * @param object - the object
 * @returns the points, empty for other shapes
 */
export function verticesOf(object: RenderObject): ObjectPoint[] {
  if ((object.shape !== "polygon" && object.shape !== "polyline") || object.points === undefined) {
    return [];
  }
  return object.points.map((point) => turn({ x: object.x + point.x, y: object.y + point.y }, object, object.rotation));
}

/**
 * Returns the stored points of an object after some of them moved, in its own unrotated coordinates.
 *
 * @param object - the polygon or polyline
 * @param points - every point in object space, in order
 * @returns the flat list `x, y, x, y …` relative to the object's position
 */
function storedPoints(object: RenderObject, points: readonly ObjectPoint[]): number[] {
  return points.flatMap((point) => {
    const back = turn(point, object, -object.rotation);
    return [tidy(back.x - object.x), tidy(back.y - object.y)];
  });
}

/**
 * Returns the changes that move one vertex of a polygon or polyline.
 *
 * @param object - the object
 * @param index - the vertex
 * @param to - where it goes, in object space
 * @returns the changes, or `null` when there is no such vertex
 */
export function moveVertex(object: RenderObject, index: number, to: ObjectPoint): ObjectChanges | null {
  const points = verticesOf(object);
  if (index < 0 || index >= points.length) {
    return null;
  }
  points[index] = to;
  return { points: storedPoints(object, points) };
}

/**
 * Returns the changes that add a vertex after another one.
 *
 * @param object - the object
 * @param after - the vertex the new one follows
 * @param at - where it goes, in object space
 * @returns the changes, or `null` when there is no such vertex
 */
export function insertVertex(object: RenderObject, after: number, at: ObjectPoint): ObjectChanges | null {
  const points = verticesOf(object);
  if (after < 0 || after >= points.length) {
    return null;
  }
  points.splice(after + 1, 0, at);
  return { points: storedPoints(object, points) };
}

/**
 * Returns the changes that remove a vertex. A polygon keeps at least three, a polyline at least two.
 *
 * @param object - the object
 * @param index - the vertex
 * @returns the changes, or `null` when the vertex cannot go
 */
export function removeVertex(object: RenderObject, index: number): ObjectChanges | null {
  const points = verticesOf(object);
  const least = object.shape === "polygon" ? 3 : 2;
  if (index < 0 || index >= points.length || points.length <= least) {
    return null;
  }
  points.splice(index, 1);
  return { points: storedPoints(object, points) };
}

/**
 * Returns the middles of the segments of a polygon or polyline, where a new vertex can be put.
 *
 * @param object - the object
 * @returns the middles, each with the vertex it follows
 */
export function segmentMiddles(object: RenderObject): { readonly after: number; readonly point: ObjectPoint }[] {
  const points = verticesOf(object);
  const count = object.shape === "polygon" ? points.length : points.length - 1;
  const result: { after: number; point: ObjectPoint }[] = [];
  for (let index = 0; index < count && points.length > 1; index++) {
    const a = points[index] as ObjectPoint;
    const b = points[(index + 1) % points.length] as ObjectPoint;
    result.push({ after: index, point: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } });
  }
  return result;
}

/** The kinds of objects the insert tools make. */
export type NewShape = "rectangle" | "ellipse" | "point" | "polygon" | "polyline" | "tile" | "text";

/** What a new object needs besides its points. */
export interface NewObjectOptions {
  /** Its order key, on top of the layer. */
  readonly order: string;
  /** The tile of a tile object, with its flip bits, and the size its sprite is drawn at. */
  readonly tile?: { readonly gid: number; readonly width: number; readonly height: number };
  /** The words of a new text object. */
  readonly text?: string;
  /** The size a click gives a rectangle, ellipse or text without a drag; one cell by default. */
  readonly clickSize?: { readonly width: number; readonly height: number };
}

/**
 * Returns the stored form of a new object, as the map's object codec reads it.
 *
 * @remarks
 * A rectangle, an ellipse and a text box take the box between two corners; a click without a drag (both corners the
 * same) gives them the click size. A point sits at the first corner. A polygon or polyline takes its points, the first
 * one its position. A tile object is anchored at the first corner with its sprite's size. The Tiled id is left to the
 * server, which numbers every created object.
 *
 * @param shape - what to make
 * @param points - the corners or points in object space, at least one
 * @param options - the order key and what the shape needs
 * @returns the object, or `null` for a polygon of fewer than three points, a polyline of fewer than two, or a tile
 *   object without a tile
 */
export function newObject(shape: NewShape, points: readonly ObjectPoint[], options: NewObjectOptions): ObjectChanges | null {
  const first = points[0];
  if (first === undefined) {
    return null;
  }
  const base: ObjectChanges = { x: tidy(first.x), y: tidy(first.y), order: options.order };
  switch (shape) {
    case "point":
      return { ...base, shape: "point" };
    case "polygon":
    case "polyline": {
      if (points.length < (shape === "polygon" ? 3 : 2)) {
        return null;
      }
      return { ...base, shape, points: points.flatMap((point) => [tidy(point.x - first.x), tidy(point.y - first.y)]) };
    }
    case "tile": {
      const tile = options.tile;
      if (tile === undefined || tile.gid === 0) {
        return null;
      }
      return { ...base, gid: tile.gid >>> 0, width: tidy(tile.width), height: tidy(tile.height) };
    }
    default: {
      const second = points[points.length - 1] ?? first;
      const size = options.clickSize ?? { width: 32, height: 32 };
      const clicked = second.x === first.x && second.y === first.y;
      const x = clicked ? first.x : Math.min(first.x, second.x);
      const y = clicked ? first.y : Math.min(first.y, second.y);
      const width = clicked ? size.width : Math.abs(second.x - first.x);
      const height = clicked ? size.height : Math.abs(second.y - first.y);
      if (width === 0 || height === 0) {
        return null;
      }
      const box: ObjectChanges = { ...base, x: tidy(x), y: tidy(y), width: tidy(width), height: tidy(height) };
      if (shape === "ellipse") {
        return { ...box, shape: "ellipse" };
      }
      if (shape === "text") {
        return {
          ...box,
          shape: "text",
          text: { text: options.text ?? "", wrap: true, bold: false, italic: false, underline: false, strikeout: false, kerning: true },
        };
      }
      return box;
    }
  }
}
