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
 * The cells a tool reaches: lines, rectangles, ellipses and circles between two cells, and the contiguous area a fill
 * or a magic wand takes, on every orientation.
 *
 * @remarks
 * Rectangles, ellipses and circles are laid out in the map's cell coordinates, as Tiled lays them out, so on an
 * isometric map a rectangle is a diamond on screen. A line follows the screen: on orthogonal and isometric maps it is
 * the straight run of cells between the two (Bresenham's), on staggered and hexagonal maps the cells under the segment
 * between the two cells' middles, found through the geometry's hit test. Neighbors are those across a cell's sides:
 * four on square and diamond grids, four on staggered ones (the diagonals of the index grid) and six on hexagons,
 * read from the geometry once per parity.
 *
 * @packageDocumentation
 */

import type { Cell } from "../render/geometry.ts";
import type { MapGeometry } from "../render/orientation.ts";

/**
 * The most cells one edit writes, by any tool or action, and the most a selection holds: 100 slices of 1,000 cells,
 * within the server's burst of operations per person. Beyond it the tool refuses before it sends anything.
 */
export const MAX_EDIT_CELLS = 100_000;

/** The most cells a fill or a wand takes; beyond it the tool refuses and says so. */
export const MAX_AREA_CELLS = MAX_EDIT_CELLS;

/** The most cells one shape, line or circle may cover. */
export const MAX_SHAPE_CELLS = MAX_EDIT_CELLS;

/** The most cells a stamp holds, as taken from the map or copied: 256 by 256. */
export const MAX_STAMP_CELLS = 65_536;

/** A rectangle of cells, `x1` and `y1` inclusive. */
export interface CellBox {
  /** The leftmost column. */
  readonly x0: number;
  /** The top row. */
  readonly y0: number;
  /** The rightmost column. */
  readonly x1: number;
  /** The bottom row. */
  readonly y1: number;
}

/**
 * Returns the box two cells span.
 *
 * @param a - one corner
 * @param b - the other
 * @returns the box
 */
export function boxOf(a: Cell, b: Cell): CellBox {
  return { x0: Math.min(a.x, b.x), y0: Math.min(a.y, b.y), x1: Math.max(a.x, b.x), y1: Math.max(a.y, b.y) };
}

/**
 * Returns the cells of a filled rectangle.
 *
 * @param a - one corner
 * @param b - the other
 * @returns the cells, row by row
 */
export function rectangleCells(a: Cell, b: Cell): Cell[] {
  const box = boxOf(a, b);
  const cells: Cell[] = [];
  for (let y = box.y0; y <= box.y1; y++) {
    for (let x = box.x0; x <= box.x1; x++) {
      cells.push({ x, y });
    }
  }
  return cells;
}

/**
 * Returns the cells of a filled ellipse inside the box two cells span, as Tiled's shape fill draws one.
 *
 * @param a - one corner of the box
 * @param b - the other
 * @returns the cells whose middle lies within the ellipse, row by row; at least the cells of a box one cell thin
 */
export function ellipseCells(a: Cell, b: Cell): Cell[] {
  const box = boxOf(a, b);
  const rx = (box.x1 - box.x0 + 1) / 2;
  const ry = (box.y1 - box.y0 + 1) / 2;
  const cx = box.x0 + rx;
  const cy = box.y0 + ry;
  const cells: Cell[] = [];
  for (let y = box.y0; y <= box.y1; y++) {
    for (let x = box.x0; x <= box.x1; x++) {
      const nx = (x + 0.5 - cx) / rx;
      const ny = (y + 0.5 - cy) / ry;
      if (nx * nx + ny * ny <= 1 || rx <= 1 || ry <= 1) {
        cells.push({ x, y });
      }
    }
  }
  return cells;
}

/**
 * Returns the cells of an ellipse's outline inside the box two cells span: the cells of the filled ellipse that have a
 * side-neighbor outside it.
 *
 * @param a - one corner of the box
 * @param b - the other
 * @returns the outline's cells, row by row
 */
export function ellipseOutline(a: Cell, b: Cell): Cell[] {
  const filled = ellipseCells(a, b);
  const inside = new Set(filled.map((cell) => `${String(cell.x)},${String(cell.y)}`));
  return filled.filter(({ x, y }) => !inside.has(`${String(x - 1)},${String(y)}`) || !inside.has(`${String(x + 1)},${String(y)}`) || !inside.has(`${String(x)},${String(y - 1)}`) || !inside.has(`${String(x)},${String(y + 1)}`));
}

/**
 * Returns the cells of a circle around a middle cell through another, as an outline: the ellipse in the square box
 * whose half side is the larger distance along an axis.
 *
 * @param middle - the middle
 * @param edge - a cell on the circle
 * @returns the outline's cells
 */
export function circleOutline(middle: Cell, edge: Cell): Cell[] {
  const radius = Math.max(Math.abs(edge.x - middle.x), Math.abs(edge.y - middle.y));
  return ellipseOutline({ x: middle.x - radius, y: middle.y - radius }, { x: middle.x + radius, y: middle.y + radius });
}

/**
 * Returns the cells of a straight run between two cells in the map's cell coordinates (Bresenham's line).
 *
 * @param a - the start
 * @param b - the end
 * @returns the cells from start to end, each once
 */
export function bresenham(a: Cell, b: Cell): Cell[] {
  const cells: Cell[] = [];
  const dx = Math.abs(b.x - a.x);
  const dy = -Math.abs(b.y - a.y);
  const sx = a.x < b.x ? 1 : -1;
  const sy = a.y < b.y ? 1 : -1;
  let error = dx + dy;
  let x = a.x;
  let y = a.y;
  for (;;) {
    cells.push({ x, y });
    if (x === b.x && y === b.y) {
      return cells;
    }
    const twice = 2 * error;
    if (twice >= dy) {
      error += dy;
      x += sx;
    }
    if (twice <= dx) {
      error += dx;
      y += sy;
    }
  }
}

/**
 * Returns the cells of a line between two cells as the screen shows it: Bresenham's run on orthogonal and isometric
 * maps, and on staggered and hexagonal ones the cells under the segment between the two middles, sampled at a quarter
 * of a cell.
 *
 * @param geometry - the map's geometry
 * @param a - the start
 * @param b - the end
 * @returns the cells from start to end, each once
 */
export function lineCells(geometry: MapGeometry, a: Cell, b: Cell): Cell[] {
  if (geometry.orientation === "orthogonal" || geometry.orientation === "isometric") {
    return bresenham(a, b);
  }
  const from = middleOf(geometry, a);
  const to = middleOf(geometry, b);
  const length = Math.hypot(to.x - from.x, to.y - from.y);
  const step = Math.max(1, Math.min(geometry.cellWidth, geometry.cellHeight) / 4);
  const count = Math.max(1, Math.ceil(length / step));
  const cells: Cell[] = [a];
  const seen = new Set([`${String(a.x)},${String(a.y)}`]);
  for (let index = 1; index <= count; index++) {
    const t = index / count;
    const cell = geometry.cellAt({ x: from.x + (to.x - from.x) * t, y: from.y + (to.y - from.y) * t });
    const key = `${String(cell.x)},${String(cell.y)}`;
    if (!seen.has(key)) {
      seen.add(key);
      cells.push(cell);
    }
  }
  return cells;
}

/**
 * Returns a cell's middle in map pixels.
 *
 * @param geometry - the map's geometry
 * @param cell - the cell
 * @returns the middle
 */
export function middleOf(geometry: MapGeometry, cell: Cell): { readonly x: number; readonly y: number } {
  const points = geometry.cellPolygon(cell.x, cell.y);
  const sum = points.reduce((total, point) => ({ x: total.x + point.x, y: total.y + point.y }), { x: 0, y: 0 });
  return { x: sum.x / Math.max(1, points.length), y: sum.y / Math.max(1, points.length) };
}

/**
 * The neighbors of a cell across its sides, as offsets by the parity of its column and row.
 */
export class Neighbors {
  /** The offsets by `(x & 1) * 2 + (y & 1)`. */
  private readonly offsets: readonly (readonly (readonly [number, number])[])[];

  /**
   * Reads the neighbors of a grid from its geometry.
   *
   * @param geometry - the map's geometry
   */
  constructor(geometry: MapGeometry) {
    if (geometry.orientation === "orthogonal" || geometry.orientation === "isometric") {
      const four: readonly (readonly [number, number])[] = [[1, 0], [-1, 0], [0, 1], [0, -1]];
      this.offsets = [four, four, four, four];
      return;
    }
    // Staggered and hexagonal grids repeat every two columns and rows; the cells across each side of a cell near
    // the origin give the offsets for every cell of the same parity.
    const parities: (readonly [number, number])[][] = [];
    for (const [px, py] of [[2, 2], [2, 3], [3, 2], [3, 3]] as const) {
      const polygon = geometry.cellPolygon(px, py);
      const middle = middleOf(geometry, { x: px, y: py });
      const found: (readonly [number, number])[] = [];
      for (let index = 0; index < polygon.length; index++) {
        const p = polygon[index];
        const q = polygon[(index + 1) % polygon.length];
        if (p === undefined || q === undefined || (p.x === q.x && p.y === q.y)) {
          continue;
        }
        const mx = (p.x + q.x) / 2;
        const my = (p.y + q.y) / 2;
        // A point just across the side's middle lies in the neighbor.
        const across = geometry.cellAt({ x: mx + (mx - middle.x) * 0.2, y: my + (my - middle.y) * 0.2 });
        const offset = [across.x - px, across.y - py] as const;
        if ((offset[0] !== 0 || offset[1] !== 0) && !found.some((known) => known[0] === offset[0] && known[1] === offset[1])) {
          found.push(offset);
        }
      }
      parities.push(found);
    }
    this.offsets = parities;
  }

  /**
   * Returns the offsets of a cell's neighbors.
   *
   * @param x - the column
   * @param y - the row
   * @returns the offsets to add to the cell
   */
  of(x: number, y: number): readonly (readonly [number, number])[] {
    return this.offsets[(x & 1) * 2 + (y & 1)] ?? [];
  }
}

/** Where a contiguous area stopped short. */
export type AreaProblem = "too-large" | "not-loaded";

/**
 * Finds the contiguous area of cells with the same value as a start cell, as a bucket fill or a magic wand takes it.
 *
 * @remarks
 * A cell whose chunk is not loaded ends the search with `not-loaded`, since what it holds is not known; more than
 * {@link MAX_AREA_CELLS} cells end it with `too-large`. Outside a finite map nothing is taken.
 *
 * @param start - the start cell
 * @param read - the value of a cell, or `null` while not loaded
 * @param neighbors - the grid's neighbors
 * @param inside - whether a cell is on the map
 * @param limit - the most cells, {@link MAX_AREA_CELLS} by default
 * @returns the cells, in the order found, or the reason none are given
 */
export function contiguousArea(
  start: Cell,
  read: (x: number, y: number) => number | null,
  neighbors: Neighbors,
  inside: (x: number, y: number) => boolean,
  limit = MAX_AREA_CELLS,
): { readonly cells: Cell[] } | { readonly problem: AreaProblem } {
  const value = read(start.x, start.y);
  if (value === null) {
    return { problem: "not-loaded" };
  }
  if (!inside(start.x, start.y)) {
    return { cells: [] };
  }
  const seen = new Set<number>([cellKey(start.x, start.y)]);
  const cells: Cell[] = [];
  const queue: number[] = [start.x, start.y];
  for (let head = 0; head < queue.length; head += 2) {
    const x = queue[head] ?? 0;
    const y = queue[head + 1] ?? 0;
    cells.push({ x, y });
    if (cells.length > limit) {
      return { problem: "too-large" };
    }
    for (const [dx, dy] of neighbors.of(x, y)) {
      const nx = x + dx;
      const ny = y + dy;
      const key = cellKey(nx, ny);
      if (seen.has(key) || !inside(nx, ny)) {
        continue;
      }
      seen.add(key);
      const next = read(nx, ny);
      if (next === null) {
        return { problem: "not-loaded" };
      }
      if (next === value) {
        queue.push(nx, ny);
      }
    }
  }
  return { cells };
}

/** The offset that makes a coordinate of the grid's range non-negative in {@link cellKey}. */
const KEY_OFFSET = 2 ** 24;

/**
 * Packs a cell into one number, for sets of cells; coordinates up to 2^24 either way.
 *
 * @param x - the column
 * @param y - the row
 * @returns the key
 */
export function cellKey(x: number, y: number): number {
  return (x + KEY_OFFSET) * 2 ** 25 + (y + KEY_OFFSET);
}

/**
 * Unpacks a key of {@link cellKey}.
 *
 * @param key - the key
 * @returns the cell
 */
export function cellOfKey(key: number): Cell {
  return { x: Math.floor(key / 2 ** 25) - KEY_OFFSET, y: (key % 2 ** 25) - KEY_OFFSET };
}

/**
 * Orders cells chunk by chunk and row by row inside a chunk, so the slices of a large stroke each touch few chunks.
 *
 * @param cells - the cells with their values
 * @returns the same cells, sorted
 */
export function chunkOrder<T extends readonly [number, number, number]>(cells: readonly T[]): T[] {
  return [...cells].sort((a, b) => {
    const ay = Math.floor(a[1] / 32);
    const by = Math.floor(b[1] / 32);
    if (ay !== by) {
      return ay - by;
    }
    const ax = Math.floor(a[0] / 32);
    const bx = Math.floor(b[0] / 32);
    return ax !== bx ? ax - bx : a[1] !== b[1] ? a[1] - b[1] : a[0] - b[0];
  });
}
