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
 * The painting of a person that arrived late and met newer painting of somebody else, or was refused: kept in the browser's storage
 * until the person decides about it.
 *
 * @packageDocumentation
 */

import type { GridCell, GridRegion } from "./model.ts";
import { makeRoom } from "../document/store/backup.ts";

/**
 * The prefix of the storage key of the covered cells of a person in a document:
 * `parison.live.covered.v1:<username>:<documentId>`. It names the person, so nobody else who signs in to the same
 * browser sees them or sends them.
 */
export const COVERED_KEY_PREFIX = "parison.live.covered.v1";

/** A cell kept for the person. */
export interface KeptCell {
  /** The cell with the person's value. */
  readonly cell: GridCell;
  /** When the person painted it, in milliseconds: of two paintings of a cell, also of two tabs, the later one is kept. */
  readonly made: number;
}

/** The covered cells by layer `part/layer`, then by `x,y`. */
type CoveredLayers = Map<string, Map<string, KeptCell>>;

/**
 * Reads the covered cells from their stored text.
 *
 * @param text - the text, or `null` for none
 * @returns the cells; none for a text that holds something else
 */
function parsed(text: string | null): CoveredLayers {
  const layers: CoveredLayers = new Map();
  let value: unknown;
  try {
    value = text === null ? null : JSON.parse(text);
  } catch {
    return layers;
  }
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return layers;
  }
  for (const [target, strokes] of Object.entries(value as Readonly<Record<string, unknown>>)) {
    const cells = new Map<string, KeptCell>();
    for (const [time, runs] of Object.entries(typeof strokes === "object" && strokes !== null ? (strokes as Readonly<Record<string, unknown>>) : {})) {
      if (!Array.isArray(runs) || !runs.every((each) => typeof each === "number")) {
        continue;
      }
      const made = Number(time);
      for (let at = 0; at + 3 < runs.length; at += 4) {
        const [x = 0, y = 0, length = 0, painted = 0] = runs.slice(at, at + 4);
        for (let column = x; column < x + length; column++) {
          cells.set(`${String(column)},${String(y)}`, { cell: [column, y, painted], made });
        }
      }
    }
    if (cells.size > 0) {
      layers.set(target, cells);
    }
  }
  return layers;
}

/**
 * Writes the covered cells as text: per layer and time of painting, runs of one value along a row,
 * `[x, y, length, value, …]`.
 *
 * @param layers - the cells
 * @returns the text, or `null` for none
 */
function written(layers: CoveredLayers): string | null {
  if (layers.size === 0) {
    return null;
  }
  const stored: Record<string, Record<string, number[]>> = {};
  for (const [target, cells] of layers) {
    const strokes: Record<string, number[]> = {};
    let [nextX, row, value, time] = [0, 0, -1, -1];
    for (const { cell, made } of [...cells.values()].sort((left, right) => left.made - right.made || left.cell[1] - right.cell[1] || left.cell[0] - right.cell[0])) {
      const runs = (strokes[String(made)] ??= []);
      if (time === made && value === cell[2] && row === cell[1] && nextX === cell[0]) {
        runs[runs.length - 2] = (runs.at(-2) ?? 0) + 1;
      } else {
        runs.push(cell[0], cell[1], 1, cell[2]);
      }
      [nextX, row, value, time] = [cell[0] + 1, cell[1], cell[2], made];
    }
    stored[target] = strokes;
  }
  return JSON.stringify(stored);
}

/** A cell kept, or `null` for one let go, with the time of the painting kept, or of the latest one let go. */
interface Change {
  /** The cell, or `null` for one let go. */
  readonly cell: GridCell | null;
  /** When the person painted it; a later painting of the place is none of this change's business. */
  readonly made: number;
}

/** What a page changed and the storage has not taken yet, by layer and `x,y`. */
type Unsaved = Map<string, Map<string, Change>>;

/** Per page, told apart by its live channel, and storage key, what the storage has not taken: it outlives the open map. */
const PAGES = new WeakMap<object, Map<string, Unsaved>>();

/** The cells that only this page has, whose loss the browser asks about before the page goes. */
const AT_RISK = new Set<Unsaved>();

/**
 * Lets the browser ask before the page goes, as it alone has cells kept for the person.
 *
 * @param event - the browser's event
 */
function askBeforeLeaving(event: Event): void {
  event.preventDefault();
}

/**
 * Tells whether a page alone has cells kept for the person.
 *
 * @param unsaved - what the storage has not taken
 * @returns `true` when any is a cell kept, not one let go
 */
function keepsAny(unsaved: Unsaved): boolean {
  return [...unsaved.values()].some((cells) => [...cells.values()].some(({ cell }) => cell !== null));
}

/**
 * Makes the browser ask before the page goes for as long as it alone has cells kept for the person.
 *
 * @param unsaved - what the storage has not taken
 */
function guardLeaving(unsaved: Unsaved): void {
  const page = globalThis as { readonly addEventListener?: typeof addEventListener; readonly removeEventListener?: typeof removeEventListener };
  if (keepsAny(unsaved)) {
    AT_RISK.add(unsaved);
    page.addEventListener?.("beforeunload", askBeforeLeaving);
  } else if (AT_RISK.delete(unsaved) && AT_RISK.size === 0) {
    page.removeEventListener?.("beforeunload", askBeforeLeaving);
  }
}

/**
 * The cells a person painted without a connection that somebody else had painted anew before they arrived, or that
 * were refused when they did, with one value per cell, the one the person painted last in any of their tabs.
 *
 * @remarks
 * The storage is the truth, shared by the person's tabs: every change starts from what it holds at that moment. What
 * it does not take stays in this page, laid over what it holds, so neither tab writes over the other's cells, and goes
 * into it with the next change or {@link CoveredCells.save}. It lasts as long as the page, also when the map is closed
 * and opened again, and the browser asks before the page goes.
 */
export class CoveredCells {
  /** Returns the browser's storage, or `null` without one. */
  private readonly storage: () => Storage | null;
  /** The storage key, or `null` without a person. */
  private readonly key: string | null;
  /** The text the cells were read from or written as. */
  private text: string | null = null;
  /** The cells: those of the storage with this page's own changes laid over them. */
  private layers: CoveredLayers = new Map();
  /** What this page changed and the storage has not taken yet. */
  private readonly mine: Unsaved;

  /**
   * Creates the cells' keeper and reads what the storage has, and what the page has besides it.
   *
   * @param storage - returns the browser's storage, or `null` without one
   * @param key - the storage key, or `null` without a person
   * @param page - what stands for the page, its live channel; `null` keeps nothing beyond this keeper
   */
  constructor(storage: () => Storage | null, key: string | null, page: object | null = null) {
    this.storage = storage;
    this.key = key;
    const kept = page === null ? null : (PAGES.get(page) ?? new Map<string, Unsaved>());
    this.mine = (key === null ? undefined : kept?.get(key)) ?? new Map();
    if (page !== null && kept !== null && key !== null) {
      PAGES.set(page, kept.set(key, this.mine));
    }
    this.refresh();
    this.overlay();
  }

  /**
   * Tells whether the page alone has cells kept for the person, so they are gone with it.
   *
   * @returns `true` when the storage did not take some
   */
  get atRisk(): boolean {
    return keepsAny(this.mine);
  }

  /**
   * Reads the cells again when another tab changed them.
   *
   * @returns whether they changed
   */
  refresh(): boolean {
    if (this.key === null) {
      return false;
    }
    let text: string | null;
    try {
      text = this.storage()?.getItem(this.key) ?? null;
    } catch {
      return false;
    }
    if (text === this.text) {
      return false;
    }
    this.text = text;
    this.layers = parsed(text);
    this.overlay();
    return true;
  }

  /**
   * Lays what the storage has not taken over what it holds, except where that was painted later, in another tab.
   */
  private overlay(): void {
    for (const [target, changes] of this.mine) {
      const held = this.layers.get(target) ?? new Map<string, KeptCell>();
      for (const [key, { cell, made }] of changes) {
        if ((held.get(key)?.made ?? -Infinity) > made) {
          continue;
        }
        if (cell === null) {
          held.delete(key);
        } else {
          held.set(key, { cell, made });
        }
      }
      if (held.size > 0) {
        this.layers.set(target, held);
      } else {
        this.layers.delete(target);
      }
    }
  }

  /**
   * Notes changes until the storage has them, except where a later painting was noted.
   *
   * @param target - the layer as `part/layer`
   * @param changes - the changes by `x,y`
   */
  private change(target: string, changes: Iterable<readonly [string, Change]>): void {
    const noted = this.mine.get(target) ?? new Map<string, Change>();
    for (const [key, change] of changes) {
      if ((noted.get(key)?.made ?? -Infinity) <= change.made) {
        noted.set(key, change);
      }
    }
    if (noted.size > 0) {
      this.mine.set(target, noted);
    }
  }

  /**
   * Returns the layers with covered cells.
   *
   * @returns the layers as `part/layer`
   */
  targets(): readonly string[] {
    return [...this.layers.keys()];
  }

  /**
   * Returns a layer's covered cells.
   *
   * @param target - the layer as `part/layer`
   * @returns the cells by `x,y`
   */
  of(target: string): ReadonlyMap<string, KeptCell> {
    return this.layers.get(target) ?? new Map();
  }

  /**
   * Keeps covered cells, each in place of one painted earlier at its place.
   *
   * @param target - the layer as `part/layer`
   * @param cells - the cells
   * @param made - when the person painted them, in milliseconds
   * @returns `false` when the storage did not take them, so they last as long as this page
   */
  hold(target: string, cells: Iterable<GridCell>, made: number): boolean {
    this.change(target, [...cells].map((cell) => [`${String(cell[0])},${String(cell[1])}`, { cell, made }] as const));
    return this.save();
  }

  /**
   * Lets go of covered cells the person decided about.
   *
   * @param target - the layer as `part/layer`
   * @param keys - the cells as `x,y`
   * @param until - the time of the painting that decided; what was painted later stays; everything goes when absent
   * @returns the cells that were kept until now
   */
  drop(target: string, keys: Iterable<string>, until = Infinity): GridCell[] {
    this.refresh();
    const held = this.of(target);
    const dropped = [...new Set(keys)].flatMap((key) => {
      const kept = held.get(key);
      return kept === undefined || kept.made > until ? [] : [[key, kept] as const];
    });
    if (dropped.length > 0) {
      this.change(target, dropped.map(([key, { made }]) => [key, { cell: null, made }] as const));
      this.save();
    }
    return dropped.map(([, { cell }]) => cell);
  }

  /**
   * Writes what the storage has not taken yet into it, over what it holds now.
   *
   * @returns whether nothing is left that this page alone has
   */
  save(): boolean {
    if (this.mine.size === 0) {
      return true;
    }
    this.refresh();
    this.overlay();
    const text = written(this.layers);
    const key = this.key;
    let storage: Storage | null = null;
    try {
      storage = this.storage();
    } catch {
      // A browser that refuses the storage keeps the cells in the page.
    }
    if (key !== null && storage !== null) {
      const room = storage;
      const write = (): boolean => {
        try {
          if (text === null) {
            room.removeItem(key);
          } else {
            room.setItem(key, text);
          }
          this.text = text;
          this.mine.clear();
          return true;
        } catch {
          return false;
        }
      };
      if (!write()) {
        makeRoom(room, write, key);
      }
    }
    guardLeaving(this.mine);
    return !this.atRisk;
  }
}

/**
 * Returns the box around cells.
 *
 * @param cells - the cells, at least one
 * @returns the box
 */
export function boxOf(cells: Iterable<GridCell>): GridRegion {
  let [left, top, right, bottom] = [Infinity, Infinity, -Infinity, -Infinity];
  for (const [x, y] of cells) {
    left = Math.min(left, x);
    top = Math.min(top, y);
    right = Math.max(right, x);
    bottom = Math.max(bottom, y);
  }
  return { x: left, y: top, width: right - left + 1, height: bottom - top + 1 };
}
