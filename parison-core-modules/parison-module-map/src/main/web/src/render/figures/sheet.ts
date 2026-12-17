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
 * A sheet that holds many small pictures: one canvas, divided into slots that are taken and given back.
 *
 * @remarks
 * Drawing a hundred slots of one canvas is much cheaper than drawing a hundred canvases, and a slot that is kept needs
 * no drawing at all. The sheet starts small, doubles when it is full, and stops at {@link SHEET_WIDTH} by
 * {@link SHEET_HEIGHT} pixels, so its memory is bounded whatever is put on it.
 *
 * @packageDocumentation
 */

import type { Surface, SurfaceFactory } from "../surface.ts";

/** The sheet's greatest width in pixels. */
export const SHEET_WIDTH = 2048;

/** The sheet's greatest height in pixels; a full sheet takes 8 MiB. */
export const SHEET_HEIGHT = 1024;

/** The side of a new sheet in pixels. */
const FIRST_SIDE = 512;

/** Slots are rounded up to multiples of this many pixels, so that figures of about the same size share slots. */
const STEP = 16;

/** For how many uses without any slot the canvas is kept. */
const IDLE_ROUNDS = 120;

/** A place on the sheet. */
export interface SheetSlot {
  /** The left edge in pixels. */
  readonly x: number;
  /** The top edge in pixels. */
  readonly y: number;
  /** The room across in pixels, at least what was asked for. */
  readonly width: number;
  /** The room down in pixels, at least what was asked for. */
  readonly height: number;
}

/** A row of slots. */
interface Shelf {
  /** The top edge. */
  readonly y: number;
  /** The height. */
  readonly height: number;
  /** Where the next slot starts. */
  x: number;
}

/** One canvas with many slots. */
export class SlotSheet {
  /** Makes the canvas. */
  private readonly surfaces: SurfaceFactory;
  /** The canvas, or `null` before the first slot. */
  private made: Surface | null = null;
  /** The rows, top first. */
  private shelves: Shelf[] = [];
  /** The slots given back. */
  private free: SheetSlot[] = [];
  /** The area of the slots in use. */
  private area = 0;
  /** Whether the last slot asked for was refused. */
  private refused = false;
  /** How often {@link SlotSheet.settle} met an empty sheet in a row. */
  private idle = 0;

  /**
   * Makes a sheet without a canvas yet.
   *
   * @param surfaces - makes the canvas
   */
  constructor(surfaces: SurfaceFactory) {
    this.surfaces = surfaces;
  }

  /**
   * Returns the bytes the canvas takes.
   *
   * @returns the bytes; 0 without a canvas
   */
  get bytes(): number {
    return this.made === null ? 0 : this.made.canvas.width * this.made.canvas.height * 4;
  }

  /**
   * Returns the canvas the slots lie on. It is another one after the sheet grew, so it is asked for at every use.
   *
   * @returns the canvas and its context
   * @throws Error when no slot was taken yet
   */
  get surface(): Surface {
    if (this.made === null) {
      throw new Error("The sheet has no canvas before its first slot");
    }
    return this.made;
  }

  /**
   * Takes a slot. What it holds is undefined.
   *
   * @param width - the least width in pixels
   * @param height - the least height in pixels
   * @returns the slot, or `null` when the sheet has no room left for it
   */
  take(width: number, height: number): SheetSlot | null {
    const w = Math.ceil(width / STEP) * STEP;
    const h = Math.ceil(height / STEP) * STEP;
    const slot = w > SHEET_WIDTH || h > SHEET_HEIGHT ? null : this.reuse(w, h) ?? this.place(w, h);
    if (slot === null) {
      // A slot that is larger than the sheet would not fit when it was empty, so tidying up would not help.
      this.refused = w <= SHEET_WIDTH && h <= SHEET_HEIGHT;
      return null;
    }
    this.refused = false;
    this.area += slot.width * slot.height;
    return slot;
  }

  /**
   * Gives a slot back.
   *
   * @param slot - the slot, taken from this sheet since it was last cleared
   */
  release(slot: SheetSlot): void {
    this.area -= slot.width * slot.height;
    this.free.push(slot);
  }

  /**
   * Tidies up between two rounds of use: an empty sheet forgets its rows, and one that stayed empty for long its
   * canvas.
   *
   * @returns `true` when the sheet refused a slot though more than half of it is unused; clearing it and taking all
   *   slots anew makes room
   */
  settle(): boolean {
    if (this.area > 0) {
      this.idle = 0;
      const crumbled = this.refused && this.area < (SHEET_WIDTH * SHEET_HEIGHT) / 2;
      this.refused = false;
      return crumbled;
    }
    this.shelves = [];
    this.free = [];
    this.refused = false;
    this.idle++;
    if (this.idle > IDLE_ROUNDS) {
      this.made = null;
    }
    return false;
  }

  /**
   * Forgets every slot and, when asked to, the canvas.
   *
   * @param canvas - whether the canvas goes too, such as after the browser took its memory
   */
  clear(canvas = true): void {
    this.shelves = [];
    this.free = [];
    this.area = 0;
    this.refused = false;
    if (canvas) {
      this.made = null;
    }
  }

  /**
   * Finds the smallest slot given back that is large enough and not wasteful.
   *
   * @param w - the width
   * @param h - the height
   * @returns the slot, or `null`
   */
  private reuse(w: number, h: number): SheetSlot | null {
    let best = -1;
    let least = w * h * 2 + 1;
    for (const [index, slot] of this.free.entries()) {
      const area = slot.width * slot.height;
      if (slot.width >= w && slot.height >= h && area < least) {
        best = index;
        least = area;
      }
    }
    return best === -1 ? null : this.free.splice(best, 1)[0] ?? null;
  }

  /**
   * Places a new slot in a row that fits, in a new row, or on a larger canvas.
   *
   * @param w - the width
   * @param h - the height
   * @returns the slot, or `null` when the largest canvas is full
   */
  private place(w: number, h: number): SheetSlot | null {
    this.made ??= this.surfaces.create(FIRST_SIDE, FIRST_SIDE);
    for (;;) {
      const { width, height } = this.made.canvas;
      let shelf = this.shelves.find((row) => row.height >= h && row.height <= h * 1.5 && row.x + w <= width);
      if (shelf === undefined) {
        const last = this.shelves[this.shelves.length - 1];
        const y = last === undefined ? 0 : last.y + last.height;
        if (w <= width && y + h <= height) {
          shelf = { y, height: h, x: 0 };
          this.shelves.push(shelf);
        }
      }
      if (shelf !== undefined) {
        const slot = { x: shelf.x, y: shelf.y, width: w, height: shelf.height };
        shelf.x += w;
        return slot;
      }
      if (!this.grow(this.made)) {
        return null;
      }
    }
  }

  /**
   * Doubles the canvas and keeps what is on it.
   *
   * @param old - the canvas
   * @returns `false` when it has its greatest size
   */
  private grow(old: Surface): boolean {
    const { width, height } = old.canvas;
    if (width >= SHEET_WIDTH && height >= SHEET_HEIGHT) {
      return false;
    }
    const wider = width <= height;
    const next = this.surfaces.create(wider ? width * 2 : width, wider ? height : height * 2);
    if (this.area > 0) {
      next.context.drawImage(old.canvas, 0, 0);
    }
    this.made = next;
    return true;
  }
}
