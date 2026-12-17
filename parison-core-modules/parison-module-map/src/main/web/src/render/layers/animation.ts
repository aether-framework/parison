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
 * Animated tiles: the clock they run on, which chunks hold them, and which chunks are due for a new frame.
 *
 * @remarks
 * A chunk's image is baked with its animated tiles as stored. When one of them changes frame, the renderer steps the
 * chunk in place: it clears the animated cells and draws every layer of the band again in them alone, at the current
 * frame, so the layers above an animated tile still cover it. Due chunks are stepped oldest first within the frame's
 * allowance; at far zoom levels or under load they wait longer between steps, but they always step.
 *
 * @packageDocumentation
 */

import { IMAGE_SIZE } from "../geometry.ts";
import type { Cell, WorldRect } from "../geometry.ts";
import { cellReader, reachArea } from "../bake/bake.ts";
import type { ChunkReader } from "../bake/bake.ts";
import type { MapGeometry } from "../orientation.ts";
import { tileBounds } from "./tiles.ts";
import type { TileAtlas } from "./tiles.ts";

/**
 * The clock of tile animations, which can be paused and played. Under reduced motion it starts paused on every
 * animation's first frame.
 */
export class AnimationClock {
  /** The animation time when last paused, or at the start. */
  private base: number;
  /** The wall time when it was last played, or `null` while paused. */
  private since: number | null;
  /** Called when it is played or paused. */
  private readonly listeners = new Set<() => void>();

  /**
   * Makes a clock at animation time 0.
   *
   * @param playing - whether it runs from the start; `false` under reduced motion
   * @param now - the wall time in milliseconds
   */
  constructor(playing: boolean, now: number) {
    this.base = 0;
    this.since = playing ? now : null;
  }

  /**
   * Returns whether the clock runs.
   *
   * @returns whether the clock runs
   */
  get playing(): boolean {
    return this.since !== null;
  }

  /**
   * Returns the animation time.
   *
   * @param now - the wall time in milliseconds
   * @returns the animation time in milliseconds; it stands still while paused
   */
  time(now: number): number {
    return this.since === null ? this.base : this.base + Math.max(0, now - this.since);
  }

  /**
   * Runs the clock from where it stands.
   *
   * @param now - the wall time
   */
  play(now: number): void {
    if (this.since === null) {
      this.since = now;
      this.emit();
    }
  }

  /**
   * Stops the clock where it stands.
   *
   * @param now - the wall time
   */
  pause(now: number): void {
    if (this.since !== null) {
      this.base = this.time(now);
      this.since = null;
      this.emit();
    }
  }

  /**
   * Listens for play and pause.
   *
   * @param listener - called after either
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Forgets every listener, when the renderer ends.
   */
  clear(): void {
    this.listeners.clear();
  }

  /**
   * Tells the listeners.
   */
  private emit(): void {
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/**
 * Returns a number that names a cell, for sets of cells; it holds every cell within 33 million of the origin.
 *
 * @param x - the column
 * @param y - the row
 * @returns the key
 */
export function cellKey(x: number, y: number): number {
  return (x + 33_554_432) * 67_108_864 + (y + 33_554_432);
}

/** Where a band's image tile holds animated tiles. */
export interface AnimatedArea {
  /** The index, within the band's layers, of the lowest layer with an animated tile in the image. */
  readonly lowest: number;
  /** The world rectangle the animated tiles cover, clipped to the image. */
  readonly bounds: WorldRect;
  /** The distinct animated gids, for the time of the next frame change. */
  readonly gids: readonly number[];
  /** The number of animated cells. */
  readonly cells: number;
  /** The animated cells by {@link cellKey}, each with the index of the lowest layer animated there. */
  readonly positions: ReadonlyMap<number, number>;
  /** The rectangles a step repaints: rows of animated cells, or the animated tiles' bounds; clipped to the image. */
  readonly rects: readonly WorldRect[];
  /** The cells a step draws again, by {@link cellKey}: every cell whose tile may meet a repainted rectangle. */
  readonly affected: ReadonlySet<number>;
}

/** What an image tile of a band holds. */
export interface ImageScan {
  /** Whether no tile layer of the band has a tile that reaches into the image. */
  readonly empty: boolean;
  /** Where the image holds animated tiles, or `null`. */
  readonly animated: AnimatedArea | null;
}

/**
 * Looks at what a band's tile layers hold in an image tile: whether anything at all, and where animated tiles are,
 * those of cells whose tiles reach in from outside included.
 *
 * @remarks
 * On an orthogonal map whose tiles stay in their cells and whose cells end on whole pixels at every level, a step
 * repaints the rows of animated cells exactly. Everywhere else (other orientations, tiles reaching out of their
 * cells, cell sizes that are not multiples of 8) it repaints the animated tiles' bounds, widened to whole pixels, and
 * draws again every cell whose tile may reach into them.
 *
 * @param atlas - the atlas
 * @param geometry - the map's geometry
 * @param layers - the band's layers: a reader for each tile layer, `null` for object layers
 * @param imageX - the image tile's column
 * @param imageY - the image tile's row
 * @returns what the image holds
 */
export function scanImage(
  atlas: TileAtlas,
  geometry: MapGeometry,
  layers: readonly (ChunkReader | null)[],
  imageX: number,
  imageY: number,
): ImageScan {
  const image = { x: imageX * IMAGE_SIZE, y: imageY * IMAGE_SIZE, width: IMAGE_SIZE, height: IMAGE_SIZE };
  const range = geometry.cellRange(reachArea(image, atlas));
  const th = geometry.cellHeight;
  let lowest = -1;
  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  let empty = true;
  const gids = new Set<number>();
  const positions = new Map<number, number>();
  const tileRects: WorldRect[] = [];
  const cells: Cell[] = [];
  layers.forEach((read, index) => {
    if (read === null) {
      return;
    }
    const cell = cellReader(read);
    for (let y = range.y0; y <= range.y1; y++) {
      for (let x = range.x0; x <= range.x1; x++) {
        const gid = cell(x, y);
        if (gid === 0) {
          continue;
        }
        const origin = geometry.cellOrigin(x, y);
        const sprite = atlas.sprite(gid);
        const bounds = sprite === null
          ? { x: origin.x, y: origin.y, width: geometry.cellWidth, height: th }
          : tileBounds(sprite, gid, origin.x, origin.y + th, geometry.orientation === "hexagonal");
        const clipped = clip(bounds, image);
        if (clipped === null) {
          continue;
        }
        empty = false;
        if (!atlas.isAnimated(gid)) {
          continue;
        }
        lowest = lowest < 0 ? index : Math.min(lowest, index);
        minX = Math.min(minX, clipped.x);
        minY = Math.min(minY, clipped.y);
        maxX = Math.max(maxX, clipped.x + clipped.width);
        maxY = Math.max(maxY, clipped.y + clipped.height);
        gids.add(gid);
        const key = cellKey(x, y);
        if (!positions.has(key)) {
          cells.push({ x, y });
        }
        positions.set(key, Math.min(positions.get(key) ?? index, index));
        tileRects.push(clipped);
      }
    }
  });
  if (lowest < 0) {
    return { empty, animated: null };
  }
  const reach = atlas.overhang();
  const exact = geometry.orientation === "orthogonal"
    && reach.left === 0 && reach.right === 0 && reach.up === 0 && reach.down === 0
    && Number.isInteger(geometry.cellWidth / 8) && Number.isInteger(geometry.cellHeight / 8);
  let rects: WorldRect[];
  let affected: Set<number>;
  if (exact) {
    rects = cellRuns(cells).map((run) => ({ x: run.x * geometry.cellWidth, y: run.y * th, width: run.width * geometry.cellWidth, height: th }));
    affected = new Set(positions.keys());
  } else {
    rects = tileRects;
    affected = new Set();
    // A repainted rectangle is widened to whole pixels, up to 8 world pixels at the farthest level.
    for (const rect of tileRects) {
      const wide = { x: rect.x - 8, y: rect.y - 8, width: rect.width + 16, height: rect.height + 16 };
      const around = geometry.cellRange(reachArea(wide, atlas));
      for (let y = around.y0; y <= around.y1; y++) {
        for (let x = around.x0; x <= around.x1; x++) {
          affected.add(cellKey(x, y));
        }
      }
    }
  }
  return {
    empty: false,
    animated: {
      lowest,
      bounds: { x: minX, y: minY, width: maxX - minX, height: maxY - minY },
      gids: [...gids],
      cells: positions.size,
      positions,
      rects,
      affected,
    },
  };
}

/**
 * Returns the overlap of two rectangles.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns the overlap, or `null`
 */
function clip(a: WorldRect, b: WorldRect): WorldRect | null {
  const x = Math.max(a.x, b.x);
  const y = Math.max(a.y, b.y);
  const x2 = Math.min(a.x + a.width, b.x + b.width);
  const y2 = Math.min(a.y + a.height, b.y + b.height);
  return x2 > x && y2 > y ? { x, y, width: x2 - x, height: y2 - y } : null;
}

/**
 * Joins cells into runs along their rows, for a clip of few rectangles.
 *
 * @param cells - the cells
 * @returns the runs, one row high
 */
export function cellRuns(cells: readonly Cell[]): { readonly x: number; readonly y: number; readonly width: number }[] {
  const sorted = [...cells].sort((a, b) => a.y - b.y || a.x - b.x);
  const runs: { x: number; y: number; width: number }[] = [];
  for (const cell of sorted) {
    const last = runs[runs.length - 1];
    if (last !== undefined && last.y === cell.y && last.x + last.width === cell.x) {
      last.width++;
    } else {
      runs.push({ x: cell.x, y: cell.y, width: 1 });
    }
  }
  return runs;
}

/**
 * Returns when the first of some gids changes frame.
 *
 * @param atlas - the atlas
 * @param gids - the animated gids
 * @param time - the animation time
 * @returns the animation time of the next change; `Infinity` when none animates
 */
export function nextChangeOf(atlas: TileAtlas, gids: readonly number[], time: number): number {
  let next = Infinity;
  for (const gid of gids) {
    next = Math.min(next, atlas.nextChange(gid, time));
  }
  return next;
}

/** When a chunk's animated tiles were last stepped and next change. */
export interface AnimationTiming {
  /** The animation time of the next frame change of its tiles, or `-Infinity` when it must be stepped. */
  readonly nextChange: number;
  /** The wall time it was last stepped, or `-Infinity`. */
  readonly drawnAt: number;
}

/**
 * Returns whether a chunk's animated tiles are due: one of them changed frame, and the chunk waited its interval since
 * it was last stepped. A chunk never stepped is always due.
 *
 * @param timing - the chunk's state
 * @param time - the animation time
 * @param now - the wall time
 * @param interval - the shortest wait between two steps, in milliseconds
 * @returns `true` when due
 */
export function isDue(timing: AnimationTiming, time: number, now: number, interval: number): boolean {
  if (timing.drawnAt === -Infinity) {
    return true;
  }
  return time >= timing.nextChange && now - timing.drawnAt >= interval;
}

/**
 * Orders due chunks for stepping: the longest waiting first, so under a tight allowance every chunk still takes its
 * turn and none freezes.
 *
 * @typeParam T - the chunks
 * @param due - the due chunks
 * @returns a new array, oldest first
 */
export function oldestFirst<T extends AnimationTiming>(due: readonly T[]): T[] {
  return [...due].sort((a, b) => a.drawnAt - b.drawnAt);
}
