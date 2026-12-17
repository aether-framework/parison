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
 * The regions of cells and object units a map view keeps loaded for each layer, from the camera.
 *
 * @packageDocumentation
 */

import { layerShift } from "../../render/geometry.ts";
import type { LayerPlacement, WorldRect } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { LayerJson, MapHeadJson } from "../../model/head.ts";
import type { MapStage } from "./stage.ts";

/**
 * Returns each layer's offset and parallax with those of its groups, as the renderer flattens them.
 *
 * @param head - the map's head
 * @returns the placements by layer id
 */
export function placementsOf(head: MapHeadJson): ReadonlyMap<string, LayerPlacement> {
  const out = new Map<string, LayerPlacement>();
  const visit = (layers: readonly LayerJson[], parent: LayerPlacement): void => {
    for (const layer of layers) {
      const placement = {
        offsetX: parent.offsetX + layer.offsetX,
        offsetY: parent.offsetY + layer.offsetY,
        parallaxX: parent.parallaxX * layer.parallaxX,
        parallaxY: parent.parallaxY * layer.parallaxY,
      };
      out.set(layer.id, placement);
      visit(layer.layers, placement);
    }
  };
  visit(head.layers, { offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 });
  return out;
}

/** The cells of a chunk along each side, as the grids store them. */
const CHUNK = 32;

/** The size of an object bucket, in the objects' units. */
const BUCKET = 512;

/**
 * The most chunk positions the shown tile and data layers of a map may have together to be loaded whole, in the
 * background: 4,096 chunks are 16 MiB of cells in the client, Starely's master with its six tile layers about half of
 * it. The renderer then bakes the whole map's far level while the view is idle, so zooming out never shows empty
 * ground, and the overview is complete. Layers beyond the budget load what the view shows.
 */
export const WHOLE_MAP_CHUNKS = 4096;

/**
 * Returns how many chunk positions a layer of a finite map has.
 *
 * @param map - the map's size
 * @param subdivision - the cells per tile of a data layer; 1 otherwise
 * @returns the chunk positions, or `Infinity` for an infinite map
 */
export function chunkPositions(map: { readonly width: number; readonly height: number; readonly infinite?: boolean }, subdivision: number): number {
  if (map.infinite === true) {
    return Number.POSITIVE_INFINITY;
  }
  return Math.ceil((map.width * subdivision) / CHUNK) * Math.ceil((map.height * subdivision) / CHUNK);
}

/**
 * Chooses the layers whose cells are loaded whole: the shown tile and data layers, the topmost first, while their chunk
 * positions together stay within {@link WHOLE_MAP_CHUNKS}.
 *
 * @param map - the map's size
 * @param layers - the shown tile and data layers, the topmost first, with their subdivision
 * @returns the ids of the layers to load whole
 */
export function wholeLayers(
  map: { readonly width: number; readonly height: number; readonly infinite?: boolean },
  layers: readonly { readonly id: string; readonly subdivision: number }[],
): ReadonlySet<string> {
  const out = new Set<string>();
  let used = 0;
  for (const layer of layers) {
    const positions = chunkPositions(map, layer.subdivision);
    if (used + positions <= WHOLE_MAP_CHUNKS) {
      used += positions;
      out.add(layer.id);
    }
  }
  return out;
}

/** The most chunks along each side a layer loads around the view's middle when the map is too large to load whole. */
export const MAX_CHUNK_SIDE = 64;

/**
 * The most object buckets along each side a layer loads around the view's middle. Zoomed far out, a large map's
 * object layers would otherwise load every bucket (Starely's master holds 186,065 objects); the objects near the
 * middle load, the rest when the view comes closer.
 */
export const MAX_BUCKET_SIDE = 10;

/**
 * Returns a range of units around a middle, cut to a most length.
 *
 * @param from - the first unit
 * @param to - the last unit, inclusive
 * @param most - the most units
 * @returns the cut range
 */
function cut(from: number, to: number, most: number): readonly [number, number] {
  if (to - from + 1 <= most) {
    return [from, to];
  }
  const middle = Math.floor((from + to) / 2);
  const start = middle - Math.floor(most / 2);
  return [start, start + most - 1];
}

/**
 * Returns the region of cells or object units to keep loaded for a layer, aligned to chunks, as text so that equal
 * regions compare equal.
 *
 * @remarks
 * The cells of a layer chosen to load whole (see {@link wholeLayers}) are loaded whole, whatever the view shows; other
 * layers load what the view shows, widened by one chunk and cut to {@link MAX_CHUNK_SIDE} chunks per side. Objects load for what the view shows, widened by one bucket and cut to {@link MAX_BUCKET_SIDE} buckets per
 * side around the middle.
 *
 * @param stage - the stage
 * @param placement - the layer's offset and parallax
 * @param kind - `cells` for a tile or data layer, `objects` for an object layer
 * @param subdivision - the cells per tile of a data layer; 1 otherwise
 * @param whole - whether the layer's cells load whole
 * @returns the region as `x,y,width,height`, or the empty text before the view has a camera
 */
export function regionKey(stage: MapStage, placement: LayerPlacement, kind: "cells" | "objects", subdivision: number, whole = false): string {
  const camera = stage.camera;
  const geometry = stage.mapGeometry;
  const size = stage.viewSize;
  const map = stage.mapShape;
  if (camera === null || geometry === null || map === null || size.width <= 0) {
    return "";
  }
  if (kind === "cells" && whole && map.infinite !== true) {
    const across = Math.ceil((map.width * subdivision) / CHUNK);
    const down = Math.ceil((map.height * subdivision) / CHUNK);
    return `0,0,${across * CHUNK},${down * CHUNK}`;
  }
  const shift = layerShift(placement, camera, { ...size, pixelRatio: 1 }, map.parallaxOriginX, map.parallaxOriginY);
  const rect: WorldRect = { x: camera.x - shift.x, y: camera.y - shift.y, width: size.width / camera.zoom, height: size.height / camera.zoom };
  if (kind === "objects") {
    const area = objectArea(geometry, rect);
    const [x0, x1] = cut(Math.floor(area.x / BUCKET) - 1, Math.floor((area.x + area.width) / BUCKET) + 1, MAX_BUCKET_SIDE);
    const [y0, y1] = cut(Math.floor(area.y / BUCKET) - 1, Math.floor((area.y + area.height) / BUCKET) + 1, MAX_BUCKET_SIDE);
    return `${x0 * BUCKET},${y0 * BUCKET},${(x1 - x0 + 1) * BUCKET},${(y1 - y0 + 1) * BUCKET}`;
  }
  const range = geometry.cellRange(rect);
  const [x0, x1] = cut(Math.floor((range.x0 * subdivision) / CHUNK) - 1, Math.floor(((range.x1 + 1) * subdivision - 1) / CHUNK) + 1, MAX_CHUNK_SIDE);
  const [y0, y1] = cut(Math.floor((range.y0 * subdivision) / CHUNK) - 1, Math.floor(((range.y1 + 1) * subdivision - 1) / CHUNK) + 1, MAX_CHUNK_SIDE);
  return `${x0 * CHUNK},${y0 * CHUNK},${(x1 - x0 + 1) * CHUNK},${(y1 - y0 + 1) * CHUNK}`;
}

/**
 * Returns the rectangle in the objects' own units that covers a world rectangle: the same on orthogonal maps, the
 * inverse of Tiled's projection on the others.
 *
 * @param geometry - the map's geometry
 * @param rect - the world rectangle
 * @returns the rectangle in object units
 */
export function objectArea(geometry: MapGeometry, rect: WorldRect): WorldRect {
  const [a, b, c, d, e, f] = geometry.objectMatrix();
  const det = a * d - b * c;
  if (det === 0) {
    return rect;
  }
  const corners = [
    { x: rect.x, y: rect.y },
    { x: rect.x + rect.width, y: rect.y },
    { x: rect.x, y: rect.y + rect.height },
    { x: rect.x + rect.width, y: rect.y + rect.height },
  ].map(({ x, y }) => ({ x: (d * (x - e) - c * (y - f)) / det, y: (-b * (x - e) + a * (y - f)) / det }));
  const xs = corners.map((point) => point.x);
  const ys = corners.map((point) => point.y);
  const minX = Math.min(...xs);
  const minY = Math.min(...ys);
  return { x: minX, y: minY, width: Math.max(...xs) - minX, height: Math.max(...ys) - minY };
}
