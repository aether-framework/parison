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
 * Objects of object layers: where they lie, how they are drawn into a chunk, and whether a point hits them. Hits are
 * computed from the model, never from pixels.
 *
 * @packageDocumentation
 */

import type { WorldPoint, WorldRect } from "../geometry.ts";
import type { RenderObject } from "./layers.ts";
import { applyAffine, invertAffine } from "../orientation.ts";
import type { Affine } from "../orientation.ts";
import type { Context2D } from "../surface.ts";
import { drawPlaceholder, drawSprite, FLIP_DIAGONAL, objectSpriteRect } from "./tiles.ts";
import type { TileAtlas } from "./tiles.ts";

/** Tiled's color of object shapes when the layer names none. */
export const DEFAULT_OBJECT_COLOR = "#a0a0a4";

/** The origin, standing in for a point an index does not reach. */
const ORIGIN: WorldPoint = Object.freeze({ x: 0, y: 0 });

/** The radius of a point object's mark, in world pixels. */
export const POINT_RADIUS = 4;

/** The matrix of maps that store objects in map pixels. */
export const IDENTITY: Affine = [1, 0, 0, 1, 0, 0];

/**
 * How far an object's bounds reach beyond its shape, in world pixels: an outline is one image pixel wide, eight world
 * pixels at the farthest zoom level, and a repaint must cover all of it.
 */
export const OUTLINE_PAD = 9;

/**
 * Returns where a tile object is anchored in map pixels.
 *
 * @param object - the object
 * @param matrix - the map's object matrix
 * @returns the anchor
 */
function anchorOf(object: RenderObject, matrix: Affine): WorldPoint {
  return applyAffine(matrix, object);
}

/**
 * Returns the rectangle an object occupies before rotation: for a tile object in map pixels, upright at its projected
 * anchor; for a shape in the space objects are stored in.
 *
 * @param object - the object
 * @param atlas - the atlas, for the sprite of a tile object
 * @param matrix - the map's object matrix
 * @returns the rectangle
 */
export function objectFrame(object: RenderObject, atlas: TileAtlas, matrix: Affine = IDENTITY): WorldRect {
  if (object.gid !== 0) {
    const anchor = anchorOf(object, matrix);
    const sprite = atlas.sprite(object.gid);
    if (sprite !== null) {
      const diagonal = (object.gid & FLIP_DIAGONAL) !== 0;
      const spriteSized = diagonal ? { ...sprite, width: sprite.height, height: sprite.width } : sprite;
      return objectSpriteRect(spriteSized, anchor, object.width, object.height);
    }
    const width = object.width > 0 ? object.width : 16;
    const height = object.height > 0 ? object.height : 16;
    return { x: anchor.x, y: anchor.y - height, width, height };
  }
  switch (object.shape) {
    case "point":
      return { x: object.x - POINT_RADIUS, y: object.y - POINT_RADIUS, width: POINT_RADIUS * 2, height: POINT_RADIUS * 2 };
    case "polygon":
    case "polyline": {
      const points = object.points ?? [];
      if (points.length === 0) {
        return { x: object.x, y: object.y, width: 0, height: 0 };
      }
      let minX = Infinity;
      let minY = Infinity;
      let maxX = -Infinity;
      let maxY = -Infinity;
      for (const point of points) {
        minX = Math.min(minX, point.x);
        minY = Math.min(minY, point.y);
        maxX = Math.max(maxX, point.x);
        maxY = Math.max(maxY, point.y);
      }
      return { x: object.x + minX, y: object.y + minY, width: maxX - minX, height: maxY - minY };
    }
    default:
      return { x: object.x, y: object.y, width: object.width, height: object.height };
  }
}

/**
 * Returns the axis-aligned bounds of an object in map pixels, with its rotation and projection, widened by
 * {@link OUTLINE_PAD} so its outline is inside at every zoom level.
 *
 * @param object - the object
 * @param atlas - the atlas
 * @param matrix - the map's object matrix
 * @returns the bounds in world pixels
 */
export function objectBounds(object: RenderObject, atlas: TileAtlas, matrix: Affine = IDENTITY): WorldRect {
  const frame = objectFrame(object, atlas, matrix);
  const pad = OUTLINE_PAD;
  const tile = object.gid !== 0;
  const center = tile ? anchorOf(object, matrix) : object;
  const corners = [
    { x: frame.x, y: frame.y },
    { x: frame.x + frame.width, y: frame.y },
    { x: frame.x, y: frame.y + frame.height },
    { x: frame.x + frame.width, y: frame.y + frame.height },
  ].map((corner) => {
    const turned = object.rotation === 0 || object.shape === "point" ? corner : rotate(corner, center, object.rotation);
    return tile ? turned : applyAffine(matrix, turned);
  });
  const xs = corners.map((corner) => corner.x);
  const ys = corners.map((corner) => corner.y);
  const minX = Math.min(...xs);
  const minY = Math.min(...ys);
  return { x: minX - pad, y: minY - pad, width: Math.max(...xs) - minX + 2 * pad, height: Math.max(...ys) - minY + 2 * pad };
}

/**
 * Turns a point around a center.
 *
 * @param point - the point
 * @param center - the center
 * @param degrees - the angle, clockwise
 * @returns the turned point
 */
function rotate(point: WorldPoint, center: WorldPoint, degrees: number): WorldPoint {
  const radians = (degrees * Math.PI) / 180;
  const cos = Math.cos(radians);
  const sin = Math.sin(radians);
  const dx = point.x - center.x;
  const dy = point.y - center.y;
  return { x: center.x + dx * cos - dy * sin, y: center.y + dx * sin + dy * cos };
}

/**
 * Sorts objects in drawing order: by bottom edge for `topdown` (then by order key and id), by order key for `index`.
 *
 * @param objects - the objects
 * @param order - the layer's drawing order
 * @param atlas - the atlas, for the bottom edge of tile objects
 * @param matrix - the map's object matrix
 * @param known - the bounds already computed for an object, such as an index holds; computed when absent
 * @returns a new sorted array
 */
export function sortForDrawing(
  objects: Iterable<RenderObject>,
  order: "topdown" | "index",
  atlas: TileAtlas,
  matrix: Affine = IDENTITY,
  known: (object: RenderObject) => WorldRect | undefined = () => undefined,
): RenderObject[] {
  const list = [...objects];
  const byKey = (a: RenderObject, b: RenderObject): number => {
    const ka = a.order ?? "";
    const kb = b.order ?? "";
    if (ka !== kb) {
      return ka < kb ? -1 : 1;
    }
    return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
  };
  if (order === "index") {
    return list.sort(byKey);
  }
  const bottoms = new Map<RenderObject, number>();
  for (const object of list) {
    const bounds = known(object) ?? objectBounds(object, atlas, matrix);
    bottoms.set(object, bounds.y + bounds.height);
  }
  return list.sort((a, b) => (bottoms.get(a) ?? 0) - (bottoms.get(b) ?? 0) || byKey(a, b));
}

/**
 * Draws an object.
 *
 * @param context - the context in world pixels
 * @param object - the object; hidden objects are skipped
 * @param atlas - the atlas
 * @param color - the layer's shape color
 * @param pixel - the size of one target pixel in world pixels, for outline widths
 * @param matrix - the map's object matrix: tile objects stand upright at their projected anchor, shapes are projected
 * @throws Error when a tile object's image can no longer be drawn
 */
export function drawObject(context: Context2D, object: RenderObject, atlas: TileAtlas, color: string, pixel: number, matrix: Affine = IDENTITY): void {
  if (!object.visible || object.opacity <= 0) {
    return;
  }
  context.save();
  try {
    context.globalAlpha *= object.opacity;
    if (object.gid !== 0) {
      const anchor = anchorOf(object, matrix);
      if (object.rotation !== 0) {
        context.translate(anchor.x, anchor.y);
        context.rotate((object.rotation * Math.PI) / 180);
        context.translate(-anchor.x, -anchor.y);
      }
      const frame = objectFrame(object, atlas, matrix);
      const sprite = atlas.sprite(object.gid);
      if (sprite === null) {
        drawPlaceholder(context, frame.x, frame.y, frame.width, frame.height);
      } else {
        requireDrawable(sprite.image);
        drawSprite(context, sprite, object.gid, frame.x, frame.y, frame.width, frame.height);
      }
      return;
    }
    context.transform(...matrix);
    if (object.rotation !== 0) {
      context.translate(object.x, object.y);
      context.rotate((object.rotation * Math.PI) / 180);
      context.translate(-object.x, -object.y);
    }
    drawShape(context, object, color, pixel);
  } finally {
    context.restore();
  }
}

/**
 * Draws a shape object in the space objects are stored in.
 *
 * @param context - the context, transformed into object space
 * @param object - the object
 * @param color - the shape color
 * @param pixel - one target pixel in world pixels
 */
function drawShape(context: Context2D, object: RenderObject, color: string, pixel: number): void {
  context.lineWidth = pixel;
  context.strokeStyle = color;
  context.fillStyle = color;
  switch (object.shape) {
    case "rectangle":
      fillSoft(context, () => context.rect(object.x, object.y, object.width, object.height));
      break;
    case "ellipse":
    case "capsule":
      fillSoft(context, () => {
        context.ellipse(
          object.x + object.width / 2,
          object.y + object.height / 2,
          Math.max(0, object.width / 2),
          Math.max(0, object.height / 2),
          0,
          0,
          Math.PI * 2,
        );
      });
      break;
    case "point":
      // A point the view marks with its class's icon is drawn by that icon alone.
      if (object.marked !== true) {
        fillSoft(context, () => context.arc(object.x, object.y, POINT_RADIUS, 0, Math.PI * 2));
      }
      break;
    case "polygon":
    case "polyline": {
      const points = object.points ?? [];
      context.beginPath();
      points.forEach((point, index) => {
        if (index === 0) {
          context.moveTo(object.x + point.x, object.y + point.y);
        } else {
          context.lineTo(object.x + point.x, object.y + point.y);
        }
      });
      if (object.shape === "polygon") {
        context.closePath();
        context.globalAlpha *= 0.25;
        context.fill();
        context.globalAlpha /= 0.25;
      }
      context.stroke();
      break;
    }
    case "text":
      drawText(context, object);
      break;
  }
}

/**
 * Throws when an image can no longer be drawn, as a closed bitmap.
 *
 * @param image - the image
 * @throws Error when it has no pixels
 */
function requireDrawable(image: CanvasImageSource): void {
  const sized = image as { width?: unknown };
  if (typeof sized.width === "number" && sized.width <= 0) {
    throw new Error("A tileset image was closed or is broken; the view must hand the renderer its replacement first");
  }
}

/**
 * Fills a shape at a quarter of the current opacity and outlines it, as Tiled shows shapes.
 *
 * @param context - the context
 * @param shape - adds the shape to a fresh path
 */
function fillSoft(context: Context2D, shape: () => void): void {
  context.beginPath();
  shape();
  context.globalAlpha *= 0.25;
  context.fill();
  context.globalAlpha /= 0.25;
  context.stroke();
}

/**
 * Draws a text object inside its rectangle, wrapped at word boundaries and clipped to it.
 *
 * @param context - the context
 * @param object - the text object
 */
function drawText(context: Context2D, object: RenderObject): void {
  const text = object.text;
  if (text === undefined || text.text === "") {
    return;
  }
  const size = text.pixelSize ?? 16;
  context.beginPath();
  context.rect(object.x, object.y, object.width, object.height);
  context.clip();
  context.font = `${text.italic === true ? "italic " : ""}${text.bold === true ? "bold " : ""}${size}px ${text.fontFamily ?? "sans-serif"}`;
  context.fillStyle = text.color ?? "#000000";
  context.textBaseline = "top";
  const lines = wrapText(text.text, object.width, (line) => context.measureText(line).width);
  const height = lines.length * size;
  const top = text.vAlign === "bottom"
    ? object.y + object.height - height
    : text.vAlign === "center"
      ? object.y + (object.height - height) / 2
      : object.y;
  lines.forEach((line, index) => {
    const width = context.measureText(line).width;
    const left = text.hAlign === "right"
      ? object.x + object.width - width
      : text.hAlign === "center"
        ? object.x + (object.width - width) / 2
        : object.x;
    context.fillText(line, left, top + index * size);
  });
}

/**
 * Breaks a text into lines that fit a width, at spaces and at line breaks.
 *
 * @param text - the text
 * @param width - the width; 0 or less keeps each paragraph on one line
 * @param measure - measures a line
 * @returns the lines
 */
export function wrapText(text: string, width: number, measure: (line: string) => number): string[] {
  const lines: string[] = [];
  for (const paragraph of text.split(/\r\n|\r|\n/)) {
    if (width <= 0) {
      lines.push(paragraph);
      continue;
    }
    let line = "";
    for (const word of paragraph.split(" ")) {
      const candidate = line === "" ? word : `${line} ${word}`;
      if (line !== "" && measure(candidate) > width) {
        lines.push(line);
        line = word;
      } else {
        line = candidate;
      }
    }
    lines.push(line);
  }
  return lines;
}

/**
 * Returns whether a world point hits an object, from its shape: inside a rectangle, ellipse, polygon, text or tile
 * object's frame, or within a tolerance of a point or a polyline.
 *
 * @param object - the object
 * @param point - the world point
 * @param atlas - the atlas
 * @param tolerance - how far from a point or a line still hits, in world pixels
 * @param matrix - the map's object matrix
 * @returns `true` when it hits; hidden objects are never hit
 */
export function hitsObject(object: RenderObject, point: WorldPoint, atlas: TileAtlas, tolerance: number, matrix: Affine = IDENTITY): boolean {
  if (!object.visible) {
    return false;
  }
  if (object.gid !== 0) {
    const anchor = anchorOf(object, matrix);
    const turned = object.rotation === 0 ? point : rotate(point, anchor, -object.rotation);
    return inside(objectFrame(object, atlas, matrix), turned);
  }
  const stored = applyAffine(invertAffine(matrix), point);
  const local = object.rotation === 0 ? stored : rotate(stored, object, -object.rotation);
  switch (object.shape) {
    case "point":
      return Math.hypot(local.x - object.x, local.y - object.y) <= Math.max(tolerance, POINT_RADIUS);
    case "ellipse":
    case "capsule": {
      const rx = object.width / 2;
      const ry = object.height / 2;
      if (rx <= 0 || ry <= 0) {
        return false;
      }
      const nx = (local.x - object.x - rx) / rx;
      const ny = (local.y - object.y - ry) / ry;
      return nx * nx + ny * ny <= 1;
    }
    case "polygon":
      return insidePolygon(object, local);
    case "polyline":
      return nearPolyline(object, local, tolerance);
    default:
      return inside({ x: object.x, y: object.y, width: object.width, height: object.height }, local);
  }
}

/**
 * Returns whether a point lies in a rectangle, edges included.
 *
 * @param rect - the rectangle
 * @param point - the point
 * @returns `true` when inside
 */
function inside(rect: WorldRect, point: WorldPoint): boolean {
  return point.x >= rect.x && point.x <= rect.x + rect.width && point.y >= rect.y && point.y <= rect.y + rect.height;
}

/**
 * Returns whether a point lies in a polygon object, by the even-odd rule.
 *
 * @param object - the polygon
 * @param point - the point in the object's unrotated space
 * @returns `true` when inside
 */
function insidePolygon(object: RenderObject, point: WorldPoint): boolean {
  const points = object.points ?? [];
  let result = false;
  for (let i = 0, j = points.length - 1; i < points.length; j = i++) {
    const a = points[i] ?? ORIGIN;
    const b = points[j] ?? ORIGIN;
    const ay = object.y + a.y;
    const by = object.y + b.y;
    const ax = object.x + a.x;
    const bx = object.x + b.x;
    if (ay > point.y !== by > point.y && point.x < ((bx - ax) * (point.y - ay)) / (by - ay) + ax) {
      result = !result;
    }
  }
  return result;
}

/**
 * Returns whether a point lies within a distance of a polyline object.
 *
 * @param object - the polyline
 * @param point - the point in the object's unrotated space
 * @param tolerance - the distance
 * @returns `true` when near
 */
function nearPolyline(object: RenderObject, point: WorldPoint, tolerance: number): boolean {
  const points = object.points ?? [];
  for (let i = 1; i < points.length; i++) {
    const from = points[i - 1] ?? ORIGIN;
    const to = points[i] ?? ORIGIN;
    const a = { x: object.x + from.x, y: object.y + from.y };
    const b = { x: object.x + to.x, y: object.y + to.y };
    const dx = b.x - a.x;
    const dy = b.y - a.y;
    const length = dx * dx + dy * dy;
    const t = length === 0 ? 0 : Math.max(0, Math.min(1, ((point.x - a.x) * dx + (point.y - a.y) * dy) / length));
    if (Math.hypot(point.x - (a.x + t * dx), point.y - (a.y + t * dy)) <= tolerance) {
      return true;
    }
  }
  return false;
}
