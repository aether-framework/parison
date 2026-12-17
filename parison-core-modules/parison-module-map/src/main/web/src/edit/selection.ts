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
 * A selection of cells: what the rectangle, the magic wand and the same-tile tool pick, combined as Tiled combines
 * them, and what copy, cut, delete and the fills inside it work on.
 *
 * @packageDocumentation
 */

import type { Cell } from "../render/geometry.ts";
import { cellKey, cellOfKey } from "./shapes.ts";
import type { CellBox } from "./shapes.ts";
import type { Stamp } from "./stamp.ts";

/**
 * How a new pick combines with the selection, as image and map editors combine it: Shift adds, Alt takes away, Ctrl
 * (or ⌘) toggles, Shift and Alt together keep only what both hold; Tiled's Shift and Ctrl together intersect too.
 */
export type SelectionMode = "replace" | "add" | "subtract" | "toggle" | "intersect";

/**
 * Returns the mode the modifier keys ask for.
 *
 * @param keys - whether Shift, Ctrl (or ⌘) and Alt are held; a missing Alt counts as not held
 * @returns the mode
 */
export function selectionMode(keys: { readonly shift: boolean; readonly ctrl: boolean; readonly alt?: boolean | undefined }): SelectionMode {
  const alt = keys.alt === true;
  if (keys.shift && (keys.ctrl || alt)) {
    return "intersect";
  }
  if (alt) {
    return "subtract";
  }
  return keys.shift ? "add" : keys.ctrl ? "toggle" : "replace";
}

/**
 * An immutable set of cells.
 */
export class CellSelection {
  /** The empty selection. */
  static readonly EMPTY: CellSelection = new CellSelection(new Set());

  /** The cells, packed. */
  private readonly keys: ReadonlySet<number>;
  /** The box around them, computed once. */
  private boxCache: CellBox | null | undefined;

  /**
   * Makes a selection.
   *
   * @param keys - the packed cells
   */
  private constructor(keys: ReadonlySet<number>) {
    this.keys = keys;
  }

  /**
   * Makes a selection of cells.
   *
   * @param cells - the cells
   * @returns the selection
   */
  static of(cells: Iterable<Cell>): CellSelection {
    const keys = new Set<number>();
    for (const cell of cells) {
      keys.add(cellKey(cell.x, cell.y));
    }
    return keys.size === 0 ? CellSelection.EMPTY : new CellSelection(keys);
  }

  /**
   * Returns the number of cells.
   *
   * @returns the size
   */
  get size(): number {
    return this.keys.size;
  }

  /**
   * Tells whether a cell is selected.
   *
   * @param x - the column
   * @param y - the row
   * @returns `true` when it is
   */
  has(x: number, y: number): boolean {
    return this.keys.has(cellKey(x, y));
  }

  /**
   * Returns the cells.
   *
   * @returns the cells, in no particular order
   */
  cells(): Cell[] {
    return [...this.keys].map(cellOfKey);
  }

  /**
   * Returns the cells inside a box, walking whichever is smaller: the selection or the box.
   *
   * @param box - the box, its far edges included
   * @returns the selected cells in it
   */
  cellsIn(box: CellBox): Cell[] {
    const area = (box.x1 - box.x0 + 1) * (box.y1 - box.y0 + 1);
    if (area >= this.keys.size) {
      return this.cells().filter(({ x, y }) => x >= box.x0 && x <= box.x1 && y >= box.y0 && y <= box.y1);
    }
    const out: Cell[] = [];
    for (let y = box.y0; y <= box.y1; y++) {
      for (let x = box.x0; x <= box.x1; x++) {
        if (this.keys.has(cellKey(x, y))) {
          out.push({ x, y });
        }
      }
    }
    return out;
  }

  /**
   * Returns the box around the cells.
   *
   * @returns the box, or `null` when empty
   */
  box(): CellBox | null {
    if (this.boxCache !== undefined) {
      return this.boxCache;
    }
    let box: { x0: number; y0: number; x1: number; y1: number } | null = null;
    for (const key of this.keys) {
      const { x, y } = cellOfKey(key);
      if (box === null) {
        box = { x0: x, y0: y, x1: x, y1: y };
      } else {
        box.x0 = Math.min(box.x0, x);
        box.y0 = Math.min(box.y0, y);
        box.x1 = Math.max(box.x1, x);
        box.y1 = Math.max(box.y1, y);
      }
    }
    this.boxCache = box;
    return box;
  }

  /**
   * Combines cells with the selection.
   *
   * @param cells - the cells picked
   * @param mode - how they combine
   * @returns the new selection
   */
  combine(cells: Iterable<Cell>, mode: SelectionMode): CellSelection {
    const picked = CellSelection.of(cells);
    switch (mode) {
      case "replace":
        return picked;
      case "add": {
        const keys = new Set(this.keys);
        for (const key of picked.keys) {
          keys.add(key);
        }
        return new CellSelection(keys);
      }
      case "subtract": {
        const keys = new Set([...this.keys].filter((key) => !picked.keys.has(key)));
        return keys.size === 0 ? CellSelection.EMPTY : new CellSelection(keys);
      }
      case "toggle": {
        // Each picked cell flips: selected ones leave, the others join.
        const keys = new Set(this.keys);
        for (const key of picked.keys) {
          if (!keys.delete(key)) {
            keys.add(key);
          }
        }
        return keys.size === 0 ? CellSelection.EMPTY : new CellSelection(keys);
      }
      default: {
        const keys = new Set([...this.keys].filter((key) => picked.keys.has(key)));
        return keys.size === 0 ? CellSelection.EMPTY : new CellSelection(keys);
      }
    }
  }

  /**
   * Copies the selected cells of a layer as a stamp: the box around them, with holes where a cell is not selected or
   * holds nothing.
   *
   * @param read - the value of a cell, or `null` while not loaded
   * @returns the stamp, or `null` when the selection is empty or a cell is not loaded
   */
  copy(read: (x: number, y: number) => number | null): Stamp | null {
    const box = this.box();
    if (box === null) {
      return null;
    }
    const width = box.x1 - box.x0 + 1;
    const height = box.y1 - box.y0 + 1;
    const cells = new Uint32Array(width * height);
    for (const key of this.keys) {
      const { x, y } = cellOfKey(key);
      const value = read(x, y);
      if (value === null) {
        return null;
      }
      cells[(y - box.y0) * width + (x - box.x0)] = value;
    }
    return { width, height, cells };
  }
}
