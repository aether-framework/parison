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
 * What each painting tool writes: the cells and their values for a stamp, an eraser, a bucket fill, a shape, a line
 * or a circle, laid out from the stamp and kept inside the map and the selection.
 *
 * @remarks
 * Every function here is pure: it reads the layer through an {@link EditLayer} and returns cells, so the tools are
 * tested without a browser and the view decides how the cells are sent. A plan never holds a cell twice; where two
 * placements of a stamp overlap, the later one wins, as on the map.
 *
 * @packageDocumentation
 */

import type { Cell } from "../render/geometry.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { CellSelection } from "./selection.ts";
import { cellKey, circleOutline, contiguousArea, ellipseCells, lineCells, MAX_AREA_CELLS, MAX_SHAPE_CELLS, rectangleCells } from "./shapes.ts";
import type { AreaProblem, Neighbors } from "./shapes.ts";
import { randomCell, snapOrigin, stampAt, stampOrigin, staggerOf } from "./stamp.ts";
import type { Stagger, Stamp } from "./stamp.ts";

/** A cell to write: column, row and value. */
export type PlannedCell = readonly [x: number, y: number, value: number];

/** The layer a tool works on, as the plans read it. */
export interface EditLayer {
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The neighbors across a cell's sides. */
  readonly neighbors: Neighbors;
  /**
   * Returns a cell's value.
   *
   * @param x - the column
   * @param y - the row
   * @returns the gid with its flags, 0 for empty, `null` while its chunk is not loaded
   */
  readonly read: (x: number, y: number) => number | null;
  /**
   * Tells whether a cell is on the map.
   *
   * @param x - the column
   * @param y - the row
   * @returns `false` outside a finite map
   */
  readonly inside: (x: number, y: number) => boolean;
  /**
   * Visits every loaded cell that holds something, for the same-tile selection.
   *
   * @param visit - called with each cell and its value
   */
  readonly forEachLoaded: (visit: (x: number, y: number, value: number) => void) => void;
}

/** How the brush lays the stamp down. */
export interface Brush {
  /** The stamp. */
  readonly stamp: Stamp;
  /** Whether random mode is on: each cell takes one of the stamp's tiles, weighted by their probability. */
  readonly random: boolean;
  /**
   * Returns a tile's probability.
   *
   * @param gid - the gid without flags
   * @returns the probability, 1 where the tileset sets none
   */
  readonly probability: (gid: number) => number;
  /** Returns a number in [0, 1); `Math.random` outside tests. */
  readonly random01: () => number;
  /**
   * The eraser's side in cells, its own size rather than the stamp's.
   *
   * @defaultValue 1
   */
  readonly eraser?: number;
  /**
   * Whether the stamp is a copy being pasted, so its strokes are told as pastes.
   *
   * @defaultValue `false`
   */
  readonly paste?: boolean;
}

/** Where a plan keeps its cells: inside the map, and inside the selection when there is one. */
export interface Clip {
  /** The layer. */
  readonly layer: EditLayer;
  /** The selection; painting stays inside it while it holds cells. */
  readonly selection: CellSelection;
}

/**
 * Collects planned cells, the later write of a cell winning, and keeps them inside the clip.
 */
export class Plan {
  /** The cells by packed key, in the order first written. */
  private readonly cells = new Map<number, PlannedCell>();
  /** The clip. */
  private readonly clip: Clip;
  /** How many cells were left out because their chunk is not loaded, so their value before is unknown. */
  unloaded = 0;

  /**
   * Starts an empty plan.
   *
   * @param clip - where its cells may go
   */
  constructor(clip: Clip) {
    this.clip = clip;
  }

  /**
   * Writes a cell, unless it lies outside the clip or the value is a hole of a stamp.
   *
   * @param x - the column
   * @param y - the row
   * @param value - the value
   */
  set(x: number, y: number, value: number): void {
    if (!this.clip.layer.inside(x, y) || (this.clip.selection.size > 0 && !this.clip.selection.has(x, y))) {
      return;
    }
    // A cell whose chunk is not loaded is left out: its value before is unknown, so its undo could not put it back.
    if (this.clip.layer.read(x, y) === null) {
      this.unloaded += 1;
      return;
    }
    const key = cellKey(x, y);
    this.cells.delete(key);
    this.cells.set(key, [x, y, value >>> 0]);
  }

  /**
   * Returns the planned cells that change something: those whose value differs from what the layer holds.
   *
   * @returns the cells in the order last written
   */
  changes(): PlannedCell[] {
    return [...this.cells.values()].filter(([x, y, value]) => this.clip.layer.read(x, y) !== value);
  }

  /**
   * Returns the number of cells.
   *
   * @returns the size
   */
  get size(): number {
    return this.cells.size;
  }

  /**
   * Returns the planned cells.
   *
   * @returns the cells in the order last written
   */
  list(): PlannedCell[] {
    return [...this.cells.values()];
  }
}

/**
 * Lays the stamp down with its middle at a cell: each cell of the stamp that is no hole, or a random tile of it per
 * cell in random mode.
 *
 * @param plan - the plan to write to
 * @param brush - the brush
 * @param at - the cell under the pointer
 * @param stagger - how the map staggers, for stamps taken from it; `null` on orthogonal and isometric maps
 */
export function placeStamp(plan: Plan, brush: Brush, at: Cell, stagger: Stagger | null = null): void {
  const { stamp } = brush;
  const origin = stampOrigin(stamp);
  // A stamp taken from a staggered map lands on the parity it was taken at, so its rows keep their shift.
  const corner = snapOrigin(stamp, at.x + origin.dx, at.y + origin.dy, stagger);
  for (let y = 0; y < stamp.height; y++) {
    for (let x = 0; x < stamp.width; x++) {
      const gid = stamp.cells[y * stamp.width + x] ?? 0;
      if (gid === 0) {
        continue;
      }
      const value = brush.random ? randomCell(stamp, brush.probability, brush.random01()) : gid;
      if (value !== 0) {
        plan.set(corner.x + x, corner.y + y, value);
      }
    }
  }
}

/**
 * Erases the cells of the eraser's own square at a cell, its middle under the pointer.
 *
 * @param plan - the plan to write to
 * @param size - the eraser's side in cells, 1 by default as in Tiled
 * @param at - the cell under the pointer
 */
export function placeEraser(plan: Plan, size: number, at: Cell): void {
  const width = Math.max(1, Math.floor(size));
  const height = width;
  const origin = stampOrigin({ width, height, cells: new Uint32Array(0) });
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      plan.set(at.x + origin.dx + x, at.y + origin.dy + y, 0);
    }
  }
}

/**
 * Fills cells with the stamp repeated from an origin, or with random tiles of it.
 *
 * @param plan - the plan to write to
 * @param brush - the brush
 * @param cells - the cells to fill
 * @param origin - the cell the stamp's top left lies on
 */
export function fillWithStamp(plan: Plan, brush: Brush, cells: readonly Cell[], origin: Cell): void {
  for (const cell of cells) {
    const value = brush.random ? randomCell(brush.stamp, brush.probability, brush.random01()) : stampAt(brush.stamp, cell.x - origin.x, cell.y - origin.y);
    if (value !== 0) {
      plan.set(cell.x, cell.y, value);
    }
  }
}

/** A plan's outcome: the cells, or why there are none. */
export type PlanOutcome = { readonly cells: PlannedCell[] } | { readonly problem: AreaProblem };

/**
 * Plans a bucket fill: the contiguous area of cells that hold what the start cell holds, filled with the stamp; when
 * the start cell is selected, the whole selection.
 *
 * @param clip - the layer and the selection
 * @param brush - the brush
 * @param start - the start cell
 * @returns the cells, or why none (too large, or a part of the area not loaded)
 */
export function planBucket(clip: Clip, brush: Brush, start: Cell): PlanOutcome {
  const plan = new Plan(clip);
  if (clip.selection.size > MAX_AREA_CELLS) {
    return { problem: "too-large" };
  }
  if (clip.selection.size > 0 && clip.selection.has(start.x, start.y)) {
    fillWithStamp(plan, brush, clip.selection.cells(), start);
    return outcomeOf(plan);
  }
  const area = contiguousArea(start, clip.layer.read, clip.layer.neighbors, clip.layer.inside);
  if ("problem" in area) {
    return area;
  }
  fillWithStamp(plan, brush, area.cells, start);
  return outcomeOf(plan);
}

/** The shapes of the shape fill, line and circle tools. */
export type ShapeKind = "rectangle" | "ellipse" | "line" | "circle";

/**
 * Plans a shape between two cells: a filled rectangle or ellipse laid with the stamp, or a line or a circle's
 * outline with the stamp placed at each of its cells.
 *
 * @param clip - the layer and the selection
 * @param brush - the brush
 * @param kind - the shape
 * @param from - where it started
 * @param to - where it ends
 * @returns the cells, or `too-large` for a shape of more than {@link MAX_SHAPE_CELLS} cells
 */
export function planShape(clip: Clip, brush: Brush, kind: ShapeKind, from: Cell, to: Cell): PlanOutcome {
  const plan = new Plan(clip);
  const area = (Math.abs(to.x - from.x) + 1) * (Math.abs(to.y - from.y) + 1);
  if ((kind === "rectangle" || kind === "ellipse") && area > MAX_SHAPE_CELLS) {
    return { problem: "too-large" };
  }
  if (kind === "rectangle" || kind === "ellipse") {
    const cells = kind === "rectangle" ? rectangleCells(from, to) : ellipseCells(from, to);
    fillWithStamp(plan, brush, cells, { x: Math.min(from.x, to.x), y: Math.min(from.y, to.y) });
    return outcomeOf(plan);
  }
  const path = kind === "line" ? lineCells(clip.layer.geometry, from, to) : circleOutline(from, to);
  if (path.length * Math.max(1, brush.stamp.width * brush.stamp.height) > MAX_SHAPE_CELLS) {
    return { problem: "too-large" };
  }
  const stagger = staggerOf(clip.layer.geometry.shape);
  for (const cell of path) {
    placeStamp(plan, brush, cell, stagger);
  }
  return outcomeOf(plan);
}

/**
 * Finds the cells the same-tile selection takes: every loaded cell holding the value of the start cell.
 *
 * @param layer - the layer
 * @param start - the cell whose value to look for
 * @returns the cells, or none when the start cell is not loaded
 */
export function sameTileCells(layer: EditLayer, start: Cell): Cell[] {
  const value = layer.read(start.x, start.y);
  if (value === null) {
    return [];
  }
  if (value === 0) {
    return [start];
  }
  const cells: Cell[] = [];
  layer.forEachLoaded((x, y, found) => {
    if (found === value) {
      cells.push({ x, y });
    }
  });
  return cells;
}

/**
 * Returns a plan's outcome: its cells, or "not loaded" when it reached cells that are not loaded yet, so no edit is
 * ever written in part.
 *
 * @param plan - the plan
 * @returns the outcome
 */
function outcomeOf(plan: Plan): PlanOutcome {
  return plan.unloaded > 0 ? { problem: "not-loaded" } : { cells: plan.list() };
}
