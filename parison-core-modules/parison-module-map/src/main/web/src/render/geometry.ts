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
 * The geometry of the map renderer: world, chunk and screen coordinates, the camera, the zoom levels chunks are kept
 * at, and the integer device rectangles that make neighboring chunks meet without seams.
 *
 * @remarks
 * Three spaces are in play. **World** coordinates are the map's own pixels: cell `(x, y)` covers
 * `[x * tileWidth, (x + 1) * tileWidth)` across. **Screen** coordinates are CSS pixels of the view, origin at its top
 * left. **Device** coordinates are the canvas's backing pixels, screen times the device pixel ratio. A layer with
 * parallax or an offset is shifted in world space before the camera applies; {@link layerShift} gives that shift.
 *
 * @packageDocumentation
 */

export type { ChunkRect, WorldPoint, WorldRect } from "./paintTypes.ts";
import type { ChunkRect, WorldPoint, WorldRect } from "./paintTypes.ts";

/** The cells along each side of a chunk, the unit of storage and live sync. */
export const CHUNK_CELLS = 32;

/**
 * The side of an image tile in map pixels: the unit of the render cache. Images are square regions of the map as it
 * is drawn, whatever the orientation and the cell size, so an image never exceeds 512 by 512 pixels at any level.
 */
export const IMAGE_SIZE = 512;

/**
 * A zoom level a chunk is kept at: the number of chunk-image pixels per world pixel.
 */
export type MipLevel = 1 | 0.5 | 0.25 | 0.125;

/** The zoom levels chunks are kept at, nearest first. */
export const MIP_LEVELS: readonly MipLevel[] = [1, 0.5, 0.25, 0.125];

/** A point in screen pixels (CSS pixels of the view, origin at its top left). */
export interface ScreenPoint {
  /** The distance from the view's left edge. */
  readonly x: number;
  /** The distance from the view's top edge. */
  readonly y: number;
}

/** A cell of the grid. */
export interface Cell {
  /** The column. */
  readonly x: number;
  /** The row. */
  readonly y: number;
}

/** An inclusive range of image tiles or cells. */
export interface ChunkRange {
  /** The first column. */
  readonly x0: number;
  /** The first row. */
  readonly y0: number;
  /** The last column; smaller than `x0` when the range is empty. */
  readonly x1: number;
  /** The last row; smaller than `y0` when the range is empty. */
  readonly y1: number;
}

/** Where the view looks. */
export interface Camera {
  /** The world x at the view's left edge, for a layer without parallax. */
  readonly x: number;
  /** The world y at the view's top edge, for a layer without parallax. */
  readonly y: number;
  /** Screen pixels per world pixel; greater than 0. */
  readonly zoom: number;
}

/** The size of the view. */
export interface ViewSize {
  /** The width in CSS pixels. */
  readonly width: number;
  /** The height in CSS pixels. */
  readonly height: number;
  /** Device pixels per CSS pixel, such as 1 or 2. */
  readonly pixelRatio: number;
}

/** How a layer moves against the camera. */
export interface LayerPlacement {
  /** The layer's offset across, in world pixels. */
  readonly offsetX: number;
  /** The layer's offset down, in world pixels. */
  readonly offsetY: number;
  /** How fast the layer follows the camera across: 1 with the map, 0 fixed to the view. */
  readonly parallaxX: number;
  /** How fast the layer follows the camera down. */
  readonly parallaxY: number;
}

/** A layer that moves with the map and has no offset. */
export const NO_SHIFT: LayerPlacement = Object.freeze({ offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 });

/**
 * Returns the zoom level to draw chunks at for a device scale: the smallest level at or above it, so chunks are
 * reduced while drawn and never enlarged from a coarser image; below 1/8, the level 1/8.
 *
 * @param deviceScale - device pixels per world pixel, the zoom times the pixel ratio
 * @returns the level
 */
export function mipLevelFor(deviceScale: number): MipLevel {
  let chosen: MipLevel = 1;
  for (const level of MIP_LEVELS) {
    if (level >= deviceScale - 1e-9) {
      chosen = level;
    }
  }
  return chosen;
}

/**
 * Returns how far a layer is shifted in world pixels, from its offset and its parallax: Tiled's rule, the distance of
 * the view's center from the parallax origin times one minus the factor, plus the offset.
 *
 * @param layer - the layer's placement
 * @param camera - the camera
 * @param view - the view's size
 * @param originX - the map's parallax origin across, in world pixels
 * @param originY - the map's parallax origin down
 * @returns the shift to add to a world point of the layer before the camera applies
 */
export function layerShift(layer: LayerPlacement, camera: Camera, view: ViewSize, originX: number, originY: number): WorldPoint {
  const centerX = camera.x + view.width / camera.zoom / 2;
  const centerY = camera.y + view.height / camera.zoom / 2;
  return {
    x: layer.offsetX + (centerX - originX) * (1 - layer.parallaxX),
    y: layer.offsetY + (centerY - originY) * (1 - layer.parallaxY),
  };
}

/**
 * Returns the rectangle of an image tile in world pixels.
 *
 * @param imageX - the image tile's column
 * @param imageY - the image tile's row
 * @returns the rectangle
 */
export function imageRect(imageX: number, imageY: number): ChunkRect {
  return { chunkX: imageX, chunkY: imageY, x: imageX * IMAGE_SIZE, y: imageY * IMAGE_SIZE, width: IMAGE_SIZE, height: IMAGE_SIZE };
}

/**
 * Returns the image tiles a view shows of one layer. Nothing is clamped: an infinite map has content at negative
 * coordinates, and a tile without content costs one look.
 *
 * @param camera - the camera
 * @param view - the view's size
 * @param shift - the layer's shift from {@link layerShift}
 * @param margin - extra tiles around the view on every side
 * @returns the range
 */
export function visibleImages(camera: Camera, view: ViewSize, shift: WorldPoint, margin = 0): ChunkRange {
  const left = camera.x - shift.x;
  const top = camera.y - shift.y;
  const right = left + view.width / camera.zoom;
  const bottom = top + view.height / camera.zoom;
  return {
    x0: Math.floor(left / IMAGE_SIZE) - margin,
    y0: Math.floor(top / IMAGE_SIZE) - margin,
    x1: Math.ceil(right / IMAGE_SIZE) - 1 + margin,
    y1: Math.ceil(bottom / IMAGE_SIZE) - 1 + margin,
  };
}

/**
 * Returns the image tiles a world rectangle touches.
 *
 * @param rect - the rectangle
 * @returns the range
 */
export function imagesOf(rect: WorldRect): ChunkRange {
  return {
    x0: Math.floor(rect.x / IMAGE_SIZE),
    y0: Math.floor(rect.y / IMAGE_SIZE),
    x1: Math.floor((rect.x + Math.max(0, rect.width) - 1e-9) / IMAGE_SIZE),
    y1: Math.floor((rect.y + Math.max(0, rect.height) - 1e-9) / IMAGE_SIZE),
  };
}

/** A rectangle in whole device pixels. */
export interface DeviceRect {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/**
 * Returns the camera a frame is drawn with: the given one, moved by less than a device pixel so that the world's origin
 * lies on a whole one.
 *
 * @remarks
 * Cached images land on whole device pixels while figures are drawn where they stand. With this camera both are rounded
 * from the same origin, so a figure that stands still never trembles against the ground in a slow pan. The camera
 * a person moves keeps its exact place; only drawing uses this one.
 *
 * @param camera - the camera
 * @param pixelRatio - device pixels per CSS pixel
 * @returns the camera to draw with; the given one when it is there already
 */
export function snapCamera(camera: Camera, pixelRatio: number): Camera {
  const origin = deviceOrigin(camera, pixelRatio);
  const scale = camera.zoom * pixelRatio;
  const x = origin.x / scale;
  const y = origin.y / scale;
  return x === camera.x && y === camera.y ? camera : { x, y, zoom: camera.zoom };
}

/**
 * Returns how many whole device pixels the view's top left corner lies from the world's origin.
 *
 * @param camera - the camera
 * @param pixelRatio - device pixels per CSS pixel
 * @returns the distance in device pixels
 */
export function deviceOrigin(camera: Camera, pixelRatio: number): WorldPoint {
  const scale = camera.zoom * pixelRatio;
  // Halves go down, so that what lies on a whole pixel of the world is rounded as it is with the exact camera.
  return { x: 0 - Math.round(-camera.x * scale), y: 0 - Math.round(-camera.y * scale) };
}

/**
 * Returns where a world rectangle lands on the canvas in whole device pixels, rounding each edge on its own, so two
 * rectangles that share an edge in the world share it on the canvas at every zoom, with neither a gap nor an overlap.
 *
 * @param rect - the rectangle in world pixels
 * @param camera - the camera
 * @param pixelRatio - device pixels per CSS pixel
 * @param shift - the layer's shift
 * @returns the device rectangle
 */
export function deviceRect(rect: WorldRect, camera: Camera, pixelRatio: number, shift: WorldPoint): DeviceRect {
  const scale = camera.zoom * pixelRatio;
  const x = Math.round((rect.x + shift.x - camera.x) * scale);
  const y = Math.round((rect.y + shift.y - camera.y) * scale);
  const x2 = Math.round((rect.x + rect.width + shift.x - camera.x) * scale);
  const y2 = Math.round((rect.y + rect.height + shift.y - camera.y) * scale);
  return { x, y, width: x2 - x, height: y2 - y };
}

/**
 * Returns the world point under a screen point, on a layer with the given shift.
 *
 * @param point - the screen point
 * @param camera - the camera
 * @param shift - the layer's shift; {@link NO_SHIFT}'s zero shift for the map itself
 * @returns the world point
 */
export function worldAt(point: ScreenPoint, camera: Camera, shift: WorldPoint = { x: 0, y: 0 }): WorldPoint {
  return { x: camera.x + point.x / camera.zoom - shift.x, y: camera.y + point.y / camera.zoom - shift.y };
}

/**
 * Returns whether two world rectangles overlap with a positive area.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns `true` when they overlap
 */
export function intersects(a: WorldRect, b: WorldRect): boolean {
  return a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height;
}

/**
 * Returns the key of a chunk position, `x,y`, as the grid SDK names chunks.
 *
 * @param chunkX - the chunk column
 * @param chunkY - the chunk row
 * @returns the key
 */
export function chunkKey(chunkX: number, chunkY: number): string {
  return `${chunkX},${chunkY}`;
}

/**
 * Reads a chunk key `x,y`.
 *
 * @param key - the key
 * @returns the chunk column and row, or `null` for a malformed key
 */
export function parseChunkKey(key: string): { readonly chunkX: number; readonly chunkY: number } | null {
  const comma = key.indexOf(",");
  if (comma < 1) {
    return null;
  }
  const chunkX = Number(key.slice(0, comma));
  const chunkY = Number(key.slice(comma + 1));
  if (!Number.isInteger(chunkX) || !Number.isInteger(chunkY)) {
    return null;
  }
  return { chunkX, chunkY };
}
