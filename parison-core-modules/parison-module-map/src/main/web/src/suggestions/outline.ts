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
 * The outline of a set of cells: the edges between a cell of the set and a cell outside it, joined into closed
 * loops, in any of the map's cell shapes.
 *
 * @packageDocumentation
 */

import type { WorldPoint } from "../render/paintTypes.ts";

/** The cells an outline is drawn around, and how their shapes lie in the world. */
export interface OutlineGrid {
  /**
   * Returns a cell's corners in world pixels, in order around it.
   *
   * @param x - the column
   * @param y - the row
   * @returns the corners
   */
  readonly corners: (x: number, y: number) => readonly WorldPoint[];
  /**
   * Returns the cell a world point lies in.
   *
   * @param point - the point
   * @returns the cell
   */
  readonly cellAt: (point: WorldPoint) => { readonly x: number; readonly y: number };
  /**
   * Whether the cells are squares or rectangles in rows and columns, their corners top left, top right, bottom right
   * and bottom left: neighbors are then found by their coordinates, without a lookup in the world, which keeps large
   * areas fast.
   */
  readonly square?: boolean;
}

/** The neighbors across a square cell's edges, in the order of its corners: above, right, below, left. */
const SQUARE_SIDES: readonly (readonly [number, number])[] = [
  [0, -1],
  [1, 0],
  [0, 1],
  [-1, 0],
];

/** How far past an edge's middle its neighbor is looked up, in world pixels: well inside the next cell. */
const PROBE = 0.5;

/**
 * A set of cells, kept as a bitmap per 32 by 32 chunk, so even hundreds of thousands of cells are added and looked up
 * quickly: neighbors mostly share a chunk, and the last chunk looked at is kept at hand.
 */
export class CellSet {
  /** The bitmaps by chunk, `x,y`. */
  private readonly chunks = new Map<string, Uint8Array>();
  /** The column of the chunk looked at last. */
  private lastX = Number.NaN;
  /** Its row. */
  private lastY = Number.NaN;
  /** Its bitmap, or `null` when it holds no cell. */
  private last: Uint8Array | null = null;

  /**
   * Returns a chunk's bitmap.
   *
   * @param cx - the chunk's column
   * @param cy - the chunk's row
   * @param make - whether to make it when missing
   * @returns the bitmap, or `null`
   */
  private chunk(cx: number, cy: number, make: boolean): Uint8Array | null {
    if (cx === this.lastX && cy === this.lastY && (this.last !== null || !make)) {
      return this.last;
    }
    const key = `${cx},${cy}`;
    let bits = this.chunks.get(key) ?? null;
    if (bits === null && make) {
      bits = new Uint8Array(1024);
      this.chunks.set(key, bits);
    }
    this.lastX = cx;
    this.lastY = cy;
    this.last = bits;
    return bits;
  }

  /**
   * Adds a cell.
   *
   * @param x - the column
   * @param y - the row
   * @returns `true` when it was not in the set before
   */
  add(x: number, y: number): boolean {
    const bits = this.chunk(Math.floor(x / 32), Math.floor(y / 32), true) as Uint8Array;
    const index = (y & 31) * 32 + (x & 31);
    if (bits[index] === 1) {
      return false;
    }
    bits[index] = 1;
    return true;
  }

  /**
   * Returns whether a cell is in the set.
   *
   * @param x - the column
   * @param y - the row
   * @returns `true` when it is
   */
  has(x: number, y: number): boolean {
    const bits = this.chunk(Math.floor(x / 32), Math.floor(y / 32), false);
    return bits !== null && bits[(y & 31) * 32 + (x & 31)] === 1;
  }
}

/**
 * Makes the key of a point, to a hundredth of a pixel, so the corners two cells share meet.
 *
 * @param point - the point
 * @returns the key
 */
function pointKey(point: WorldPoint): string {
  return `${Math.round(point.x * 100)},${Math.round(point.y * 100)}`;
}

/**
 * Returns the outline around a set of cells.
 *
 * @remarks
 * An edge is part of the outline when the cell across it is not in the set; the edges are then joined end to end. A
 * set with holes or several parts gets one loop per border. Costs one neighbor lookup per cell edge, so it stays
 * linear in the number of cells; on square cells the lookup is by coordinates alone.
 *
 * @param grid - the cell shapes
 * @param cells - the cells
 * @returns the loops, each a list of corners; closed, the last corner joined to the first
 */
export function outlineOf(grid: OutlineGrid, cells: readonly { readonly x: number; readonly y: number }[]): WorldPoint[][] {
  const inSet = new CellSet();
  for (const cell of cells) {
    inSet.add(cell.x, cell.y);
  }
  const edges: { readonly a: WorldPoint; readonly b: WorldPoint }[] = [];
  for (const cell of cells) {
    if (grid.square === true) {
      // Inside a large area most cells have all four neighbors; their corners are never needed.
      let open = 0;
      for (let side = 0; side < 4; side++) {
        const [dx, dy] = SQUARE_SIDES[side] as readonly [number, number];
        if (!inSet.has(cell.x + dx, cell.y + dy)) {
          open |= 1 << side;
        }
      }
      if (open !== 0) {
        const corners = grid.corners(cell.x, cell.y);
        for (let side = 0; side < 4; side++) {
          if ((open & (1 << side)) !== 0) {
            edges.push({ a: corners[side] as WorldPoint, b: corners[(side + 1) % 4] as WorldPoint });
          }
        }
      }
      continue;
    }
    const corners = grid.corners(cell.x, cell.y);
    let cx = 0;
    let cy = 0;
    for (const corner of corners) {
      cx += corner.x;
      cy += corner.y;
    }
    cx /= corners.length;
    cy /= corners.length;
    for (let index = 0; index < corners.length; index++) {
      const a = corners[index] as WorldPoint;
      const b = corners[(index + 1) % corners.length] as WorldPoint;
      const mx = (a.x + b.x) / 2;
      const my = (a.y + b.y) / 2;
      const dx = mx - cx;
      const dy = my - cy;
      const length = Math.hypot(dx, dy);
      if (length === 0) {
        continue;
      }
      const across = grid.cellAt({ x: mx + (dx / length) * PROBE, y: my + (dy / length) * PROBE });
      if (!inSet.has(across.x, across.y)) {
        edges.push({ a, b });
      }
    }
  }
  return joinEdges(edges);
}

/**
 * Joins edges end to end into loops.
 *
 * @param edges - the edges, each from `a` to `b`
 * @returns the loops; a chain that does not close is returned as it is
 */
function joinEdges(edges: readonly { readonly a: WorldPoint; readonly b: WorldPoint }[]): WorldPoint[][] {
  const from = new Map<string, number[]>();
  edges.forEach((edge, index) => {
    for (const key of [pointKey(edge.a), pointKey(edge.b)]) {
      const list = from.get(key) ?? [];
      list.push(index);
      from.set(key, list);
    }
  });
  const used = new Uint8Array(edges.length);
  const loops: WorldPoint[][] = [];
  for (let start = 0; start < edges.length; start++) {
    if (used[start] === 1) {
      continue;
    }
    used[start] = 1;
    const first = edges[start] as { readonly a: WorldPoint; readonly b: WorldPoint };
    const loop: WorldPoint[] = [first.a];
    let at = first.b;
    const home = pointKey(first.a);
    for (;;) {
      const key = pointKey(at);
      if (key === home) {
        break;
      }
      loop.push(at);
      const next = (from.get(key) ?? []).find((index) => used[index] === 0);
      if (next === undefined) {
        break;
      }
      used[next] = 1;
      const edge = edges[next] as { readonly a: WorldPoint; readonly b: WorldPoint };
      at = pointKey(edge.a) === key ? edge.b : edge.a;
    }
    loops.push(simplify(loop));
  }
  return loops;
}

/**
 * Drops corners that lie on a straight line between their neighbors, so a long straight border is one segment.
 *
 * @param loop - the corners of a loop
 * @returns the corners that turn
 */
function simplify(loop: readonly WorldPoint[]): WorldPoint[] {
  if (loop.length < 4) {
    return [...loop];
  }
  const out: WorldPoint[] = [];
  for (let index = 0; index < loop.length; index++) {
    const before = loop[(index + loop.length - 1) % loop.length] as WorldPoint;
    const here = loop[index] as WorldPoint;
    const after = loop[(index + 1) % loop.length] as WorldPoint;
    const cross = (here.x - before.x) * (after.y - here.y) - (here.y - before.y) * (after.x - here.x);
    if (Math.abs(cross) > 1e-6) {
      out.push(here);
    }
  }
  return out.length >= 3 ? out : [...loop];
}
