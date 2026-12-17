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
 * The map view's own overlays, drawn through the renderer's painter and baked with the map: the chunk grid and the
 * data layers.
 *
 * @packageDocumentation
 */

import { IMAGE_SIZE } from "../../render/geometry.ts";
import type { ChunkRect, WorldPoint, WorldRect } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { MapPainter } from "../../render/painter.ts";
import type { LegendEntryJson } from "../../model/head.ts";
import { cssColor } from "../../model/objects.ts";
import type { LayerGrid } from "../content.ts";
import type { StageOverlay } from "./stage.ts";

/**
 * Reads a chunk key `x,y`.
 *
 * @param key - the key
 * @returns the chunk, or `null` for text that is no key
 */
function parseChunkKeyOf(key: string): { readonly chunkX: number; readonly chunkY: number } | null {
  const match = /^(-?\d+),(-?\d+)$/.exec(key);
  return match === null ? null : { chunkX: Number(match[1]), chunkY: Number(match[2]) };
}

/** What the chunk grid says, in the reader's language. */
export interface ChunkGridWords {
  /**
   * Describes a chunk for screen readers.
   *
   * @param x - the chunk column
   * @param y - the chunk row
   * @returns the words
   */
  readonly chunk: (x: number, y: number) => string;
}

/**
 * Returns the cells a world rectangle meets, kept inside a finite map.
 *
 * @param geometry - the map's geometry
 * @param rect - the rectangle
 * @returns the inclusive range, or `null` when it holds no cell of the map
 */
function cellsIn(geometry: MapGeometry, rect: WorldRect): { x0: number; y0: number; x1: number; y1: number } | null {
  const range = geometry.cellRange(rect);
  if (geometry.shape.infinite === true) {
    return range;
  }
  const x0 = Math.max(0, range.x0);
  const y0 = Math.max(0, range.y0);
  const x1 = Math.min(geometry.shape.width - 1, range.x1);
  const y1 = Math.min(geometry.shape.height - 1, range.y1);
  return x0 > x1 || y0 > y1 ? null : { x0, y0, x1, y1 };
}

/**
 * Returns the outline of a block of cells in world pixels: a rectangle, a diamond on isometric maps, and the bounding
 * rectangle of the block's cells on staggered and hexagonal ones.
 *
 * @param geometry - the map's geometry
 * @param x0 - the first column
 * @param y0 - the first row
 * @param x1 - the last column, inclusive
 * @param y1 - the last row, inclusive
 * @returns the corners
 */
export function blockOutline(geometry: MapGeometry, x0: number, y0: number, x1: number, y1: number): WorldPoint[] {
  if (geometry.orientation === "isometric") {
    const top = geometry.cellPolygon(x0, y0)[0];
    const right = geometry.cellPolygon(x1, y0)[1];
    const bottom = geometry.cellPolygon(x1, y1)[2];
    const left = geometry.cellPolygon(x0, y1)[3];
    if (top !== undefined && right !== undefined && bottom !== undefined && left !== undefined) {
      return [top, right, bottom, left];
    }
  }
  const rects = [geometry.cellRect(x0, y0), geometry.cellRect(x1, y0), geometry.cellRect(x0, y1), geometry.cellRect(x1, y1)];
  const left = Math.min(...rects.map((rect) => rect.x));
  const top = Math.min(...rects.map((rect) => rect.y));
  const right = Math.max(...rects.map((rect) => rect.x + rect.width));
  const bottom = Math.max(...rects.map((rect) => rect.y + rect.height));
  return [
    { x: left, y: top },
    { x: right, y: top },
    { x: right, y: bottom },
    { x: left, y: bottom },
  ];
}

/**
 * Makes the chunk grid: the borders of blocks of cells, with their coordinates as labels.
 *
 * @param geometry - the map's geometry
 * @param size - the block's columns and rows
 * @param words - what the grid says
 * @returns the overlay
 */
export function chunkGridOverlay(geometry: MapGeometry, size: { readonly width: number; readonly height: number }, words: ChunkGridWords): StageOverlay {
  return {
    id: "core.map.chunk-grid",
    drawChunk(painter: MapPainter, tile: ChunkRect): void {
      const cells = cellsIn(geometry, tile);
      if (cells === null) {
        return;
      }
      for (let cy = Math.floor(cells.y0 / size.height); cy <= Math.floor(cells.y1 / size.height); cy++) {
        for (let cx = Math.floor(cells.x0 / size.width); cx <= Math.floor(cells.x1 / size.width); cx++) {
          let x1 = (cx + 1) * size.width - 1;
          let y1 = (cy + 1) * size.height - 1;
          if (geometry.shape.infinite !== true) {
            x1 = Math.min(x1, geometry.shape.width - 1);
            y1 = Math.min(y1, geometry.shape.height - 1);
          }
          const outline = blockOutline(geometry, cx * size.width, cy * size.height, x1, y1);
          const description = words.chunk(cx, cy);
          painter.polygon(outline, { stroke: "paper", lineWidth: 3, opacity: 0.55, description });
          painter.polygon(outline, { stroke: "ink", lineWidth: 1, opacity: 0.8, dashed: true, description });
          const corner = outline[0];
          if (corner !== undefined) {
            painter.label(`${String(cx)}, ${String(cy)}`, { x: corner.x + geometry.cellWidth * 1.5, y: corner.y + geometry.cellHeight * 1.5 }, { description, size: 12, priority: -1, minZoom: 0.125 });
          }
        }
      }
    },
  };
}

/** A data layer as its overlay draws it. */
export interface DataLayerDrawing {
  /** The layer's id. */
  readonly id: string;
  /** The layer's name. */
  readonly name: string;
  /** Its cells. */
  readonly grid: LayerGrid;
  /** The cells per tile along each axis. */
  readonly subdivision: number;
  /** The meaning of values. */
  readonly legend: readonly LegendEntryJson[];
  /** Its opacity. */
  readonly opacity: number;
}

/** The colors a value without a legend color takes, by value, so neighbors differ. */
const FALLBACK_COLORS: readonly string[] = ["#2397bc", "#8e6a05", "#ad5cde", "#009180", "#c64396", "#4a4da9"];

/**
 * Returns the color and words of a data value.
 *
 * @param layer - the layer
 * @param value - the value, not 0
 * @param unnamed - the words of a value the legend does not name
 * @returns the CSS color and the value's name
 */
function legendOf(layer: DataLayerDrawing, value: number, unnamed: (value: number) => string): { readonly color: string; readonly name: string } {
  const entry = layer.legend.find((candidate) => candidate.value === value);
  const color = entry?.color === null || entry?.color === undefined ? (FALLBACK_COLORS[value % FALLBACK_COLORS.length] ?? "#2397bc") : cssColor(entry.color);
  return { color, name: entry === undefined || entry.name === "" ? unnamed(value) : entry.name };
}

/**
 * Makes the overlay of the visible data layers: each cell with a value in its legend's color, runs of equal cells in
 * a row drawn as one rectangle. On maps that are not orthogonal, a data layer at tile resolution draws each cell in
 * its own shape; a subdivided one is drawn on orthogonal maps only.
 *
 * @param geometry - the map's geometry
 * @param layers - the visible data layers, bottom first
 * @param words - the words of a cell, and of a value the legend does not name
 * @returns the overlay
 */
export function dataLayersOverlay(
  geometry: MapGeometry,
  layers: readonly DataLayerDrawing[],
  words: { readonly cell: (layer: string, value: string) => string; readonly unnamed: (value: number) => string },
): StageOverlay {
  return {
    id: "core.map.data-layers",
    drawChunk(painter: MapPainter, tile: ChunkRect): void {
      const cells = cellsIn(geometry, tile);
      if (cells === null) {
        return;
      }
      for (const layer of layers) {
        const sub = layer.subdivision;
        if (geometry.orientation !== "orthogonal") {
          if (sub !== 1) {
            continue;
          }
          for (let y = cells.y0; y <= cells.y1; y++) {
            for (let x = cells.x0; x <= cells.x1; x++) {
              const value = layer.grid.cell(x, y) ?? 0;
              if (value !== 0) {
                const { color, name } = legendOf(layer, value, words.unnamed);
                painter.cell(x, y, { fill: { css: color }, opacity: 0.45 * layer.opacity, description: words.cell(layer.name, name) });
              }
            }
          }
          continue;
        }
        const width = geometry.cellWidth / sub;
        const height = geometry.cellHeight / sub;
        for (let y = cells.y0 * sub; y < (cells.y1 + 1) * sub; y++) {
          let runStart = 0;
          let runValue = 0;
          const flush = (end: number): void => {
            if (runValue !== 0) {
              const { color, name } = legendOf(layer, runValue, words.unnamed);
              painter.rect(
                { x: runStart * width, y: y * height, width: (end - runStart) * width, height },
                { fill: { css: color }, opacity: 0.45 * layer.opacity, description: words.cell(layer.name, name) },
              );
            }
          };
          for (let x = cells.x0 * sub; x < (cells.x1 + 1) * sub; x++) {
            const value = layer.grid.cell(x, y) ?? 0;
            if (value !== runValue) {
              flush(x);
              runStart = x;
              runValue = value;
            }
          }
          flush((cells.x1 + 1) * sub);
        }
      }
    },
    subscribe(changed) {
      const stops = layers.map((layer) =>
        layer.grid.subscribeChunks((keys) => {
          const tiles: { chunkX: number; chunkY: number }[] = [];
          for (const key of keys) {
            const chunk = parseChunkKeyOf(key);
            if (chunk === null) {
              continue;
            }
            const sub = layer.subdivision;
            const x0 = Math.floor((chunk.chunkX * 32) / sub);
            const y0 = Math.floor((chunk.chunkY * 32) / sub);
            const x1 = Math.floor((chunk.chunkX * 32 + 31) / sub);
            const y1 = Math.floor((chunk.chunkY * 32 + 31) / sub);
            const a = geometry.cellRect(x0, y0);
            const b = geometry.cellRect(x1, y1);
            for (let iy = Math.floor(Math.min(a.y, b.y) / IMAGE_SIZE); iy <= Math.floor((Math.max(a.y + a.height, b.y + b.height) - 1) / IMAGE_SIZE); iy++) {
              for (let ix = Math.floor(Math.min(a.x, b.x) / IMAGE_SIZE); ix <= Math.floor((Math.max(a.x + a.width, b.x + b.width) - 1) / IMAGE_SIZE); ix++) {
                tiles.push({ chunkX: ix, chunkY: iy });
              }
            }
          }
          if (tiles.length > 0) {
            changed(tiles);
          }
        }),
      );
      return () => {
        for (const stop of stops) {
          stop();
        }
      };
    },
  };
}

/** A point object of a contributed kind, as its icon is drawn. */
export interface KindMark {
  /** Where the object stands, in world pixels. */
  readonly at: WorldPoint;
  /** The paths of the kind's icon. */
  readonly paths: readonly string[];
  /** What it is, in words: the kind and the object's name. */
  readonly description: string;
}

/**
 * Draws the icons of point objects of contributed kinds over their point marks, through the painter.
 *
 * @remarks
 * Icons keep their screen size and are not clipped to an image tile, so each is recorded by the one tile its point
 * lies in.
 *
 * @param marks - the objects to mark
 * @returns the overlay
 */
export function kindIconsOverlay(marks: readonly KindMark[]): StageOverlay {
  return {
    id: "core.map.kind-icons",
    drawChunk(painter: MapPainter, tile: ChunkRect): void {
      for (const mark of marks) {
        if (mark.at.x >= tile.x && mark.at.x < tile.x + tile.width && mark.at.y >= tile.y && mark.at.y < tile.y + tile.height) {
          painter.icon({ paths: mark.paths }, mark.at, { size: 18, color: "ink", description: mark.description });
        }
      }
    },
  };
}
