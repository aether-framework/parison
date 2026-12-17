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
 * The marks of a comment while a person draws them: rectangles and cells, lassos, arrows and sketches, by drag or by
 * clicks and keys alone.
 *
 * @remarks
 * Kept free of React and the DOM, so every gesture is tested alone. A drag is a press, moves and a release; a click
 * that did not move, and Enter at the keyboard cursor, is a tap, which does the same work in steps: a rectangle of one
 * cell that Shift and a tap stretch, a lasso whose corners are tapped one by one and closed with `finish`, an arrow
 * from one tap to the next.
 *
 * @packageDocumentation
 */

import type { Cell, WorldPoint } from "../render/geometry.ts";
import { MAX_CELLS, MAX_MARKS, MAX_POINTS, roundPixel, SKETCH_COLORS, sizeOf } from "./region.ts";
import type { MarkKind, RegionMark, RegionPoint } from "./region.ts";

/** Where a gesture is: the cell under it and the world point. */
export interface DraftPoint {
  /** The cell. */
  readonly cell: Cell;
  /** The world point. */
  readonly world: WorldPoint;
}

/** The gesture in progress, drawn as a preview. */
export type DraftPending =
  | { readonly kind: "rect"; readonly anchor: Cell; readonly to: Cell }
  | { readonly kind: "cells"; readonly cells: readonly RegionPoint[] }
  | { readonly kind: "lasso"; readonly points: readonly RegionPoint[]; readonly tapped: boolean }
  | { readonly kind: "arrow"; readonly from: RegionPoint; readonly to: RegionPoint; readonly tapped: boolean }
  | { readonly kind: "sketch"; readonly points: readonly RegionPoint[] };

/** What a step of drawing did, for the words a screen reader hears. */
export type DraftOutcome = "added" | "extended" | "started" | "point" | "removed" | "full" | "none";

/** The narrowest width of a sketch's stroke, and the default. */
export const SKETCH_WIDTH = 3;

/**
 * Turns a world point into a stored point.
 *
 * @param point - the point
 * @returns `[x, y]` rounded to a tenth of a pixel
 */
function stored(point: WorldPoint): RegionPoint {
  return [roundPixel(point.x), roundPixel(point.y)];
}

/**
 * The marks a person draws for one comment.
 */
export class CommentDraft {
  /** The marks drawn so far. */
  private drawn: RegionMark[] = [];
  /** The gesture in progress. */
  private current: DraftPending | null = null;
  /** The kind of mark the next gesture draws. */
  private kindValue: MarkKind = "rect";
  /** The color of the next sketch. */
  private colorValue: string = SKETCH_COLORS[0]?.color ?? "#ffe240";
  /** Who listens for changes. */
  private readonly listeners = new Set<() => void>();
  /** Grows with every change. */
  private versionValue = 0;

  /**
   * The marks drawn so far.
   *
   * @returns the marks
   */
  get marks(): readonly RegionMark[] {
    return this.drawn;
  }

  /**
   * The gesture in progress, or `null`.
   *
   * @returns the gesture, or `null`
   */
  get pending(): DraftPending | null {
    return this.current;
  }

  /**
   * The kind of mark the next gesture draws.
   *
   * @returns the kind
   */
  get kind(): MarkKind {
    return this.kindValue;
  }

  /**
   * The color of the next sketch.
   *
   * @returns the color, `#rrggbb`
   */
  get color(): string {
    return this.colorValue;
  }

  /**
   * Grows with every change, for a renderer that compares.
   *
   * @returns the version
   */
  get version(): number {
    return this.versionValue;
  }

  /**
   * Listens for changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Chooses the kind of mark; a gesture in progress ends as it is.
   *
   * @param kind - the kind
   */
  setKind(kind: MarkKind): void {
    if (kind !== this.kindValue) {
      this.finish();
      this.kindValue = kind;
      this.changed();
    }
  }

  /**
   * Chooses the color of sketches.
   *
   * @param color - `#rrggbb`
   */
  setColor(color: string): void {
    this.colorValue = color;
    this.changed();
  }

  /**
   * Starts a drag, after the pointer moved past the slop.
   *
   * @param at - where the drag started
   * @param shift - whether Shift is held: a rectangle then stretches the last one
   */
  press(at: DraftPoint, shift: boolean): void {
    switch (this.kindValue) {
      case "rect": {
        const last = this.drawn.at(-1);
        if (shift && last?.kind === "rect") {
          this.drawn = this.drawn.slice(0, -1);
          this.current = { kind: "rect", anchor: { x: last.x, y: last.y }, to: at.cell };
        } else {
          this.current = { kind: "rect", anchor: at.cell, to: at.cell };
        }
        break;
      }
      case "cells":
        this.current = { kind: "cells", cells: [[at.cell.x, at.cell.y]] };
        break;
      case "lasso":
        this.current = { kind: "lasso", points: [stored(at.world)], tapped: false };
        break;
      case "arrow":
        this.current = { kind: "arrow", from: stored(at.world), to: stored(at.world), tapped: false };
        break;
      case "sketch":
        this.current = { kind: "sketch", points: [stored(at.world)] };
        break;
    }
    this.changed();
  }

  /**
   * Follows a drag.
   *
   * @param at - where the pointer is
   */
  drag(at: DraftPoint): void {
    const pending = this.current;
    if (pending === null) {
      return;
    }
    switch (pending.kind) {
      case "rect":
        if (pending.to.x === at.cell.x && pending.to.y === at.cell.y) {
          return;
        }
        this.current = { ...pending, to: at.cell };
        break;
      case "cells":
        if (pending.cells.some(([x, y]) => x === at.cell.x && y === at.cell.y) || pending.cells.length >= MAX_CELLS) {
          return;
        }
        this.current = { kind: "cells", cells: [...pending.cells, [at.cell.x, at.cell.y]] };
        break;
      case "lasso":
      case "sketch": {
        const point = stored(at.world);
        const last = pending.points.at(-1);
        if ((last !== undefined && last[0] === point[0] && last[1] === point[1]) || pending.points.length >= MAX_POINTS) {
          return;
        }
        this.current = { ...pending, points: [...pending.points, point] };
        break;
      }
      case "arrow":
        this.current = { ...pending, to: stored(at.world) };
        break;
    }
    this.changed();
  }

  /**
   * Ends a drag where the pointer was let go.
   *
   * @param at - where it ended
   * @returns what it did
   */
  release(at: DraftPoint): DraftOutcome {
    this.drag(at);
    const pending = this.current;
    if (pending === null) {
      return "none";
    }
    this.current = null;
    switch (pending.kind) {
      case "rect":
        return this.add({
          kind: "rect",
          x: Math.min(pending.anchor.x, pending.to.x),
          y: Math.min(pending.anchor.y, pending.to.y),
          width: Math.abs(pending.to.x - pending.anchor.x) + 1,
          height: Math.abs(pending.to.y - pending.anchor.y) + 1,
        });
      case "cells":
        return this.addCells(pending.cells);
      case "lasso":
        return pending.points.length >= 3 ? this.add({ kind: "lasso", points: pending.points }) : this.drop();
      case "sketch":
        return this.add({ kind: "sketch", points: pending.points, color: this.colorValue, width: SKETCH_WIDTH });
      case "arrow":
        return pending.from[0] === pending.to[0] && pending.from[1] === pending.to[1] ? this.drop() : this.add({ kind: "arrow", from: pending.from, to: pending.to });
    }
  }

  /**
   * Does a step without a drag: a click that did not move, or Enter at the keyboard cursor.
   *
   * @param at - where
   * @param shift - whether Shift is held: a rectangle then stretches the last one to here
   * @returns what it did
   */
  tap(at: DraftPoint, shift: boolean): DraftOutcome {
    switch (this.kindValue) {
      case "rect": {
        const last = this.drawn.at(-1);
        if (shift && last?.kind === "rect") {
          const x0 = Math.min(last.x, at.cell.x);
          const y0 = Math.min(last.y, at.cell.y);
          const x1 = Math.max(last.x + last.width - 1, at.cell.x);
          const y1 = Math.max(last.y + last.height - 1, at.cell.y);
          this.drawn = [...this.drawn.slice(0, -1), { kind: "rect", x: x0, y: y0, width: x1 - x0 + 1, height: y1 - y0 + 1 }];
          this.changed();
          return "extended";
        }
        return this.add({ kind: "rect", x: at.cell.x, y: at.cell.y, width: 1, height: 1 });
      }
      case "cells":
        return this.toggleCell(at.cell);
      case "lasso": {
        const pending = this.current?.kind === "lasso" && this.current.tapped ? this.current : null;
        this.current = { kind: "lasso", points: [...(pending?.points ?? []), stored(at.world)], tapped: true };
        this.changed();
        return pending === null ? "started" : "point";
      }
      case "arrow": {
        const pending = this.current?.kind === "arrow" && this.current.tapped ? this.current : null;
        if (pending === null) {
          this.current = { kind: "arrow", from: stored(at.world), to: stored(at.world), tapped: true };
          this.changed();
          return "started";
        }
        this.current = { ...pending, to: stored(at.world) };
        return this.release(at);
      }
      case "sketch": {
        const pending = this.current?.kind === "sketch" ? this.current : null;
        this.current = { kind: "sketch", points: [...(pending?.points ?? []), stored(at.world)] };
        this.changed();
        return pending === null ? "started" : "point";
      }
    }
  }

  /**
   * Moves the end of a tapped arrow or the last corner of a tapped lasso to the pointer, as a preview.
   *
   * @param at - where the pointer is
   */
  hover(at: DraftPoint): void {
    const pending = this.current;
    if (pending?.kind === "arrow" && pending.tapped) {
      this.current = { ...pending, to: stored(at.world) };
      this.changed();
    }
  }

  /**
   * Ends a gesture made of taps: closes a lasso and ends a sketch drawn point by point.
   *
   * @returns what it did
   */
  finish(): DraftOutcome {
    const pending = this.current;
    if (pending === null) {
      return "none";
    }
    if (pending.kind === "lasso") {
      this.current = null;
      return pending.points.length >= 3 ? this.add({ kind: "lasso", points: pending.points }) : this.drop();
    }
    if (pending.kind === "sketch") {
      this.current = null;
      return this.add({ kind: "sketch", points: pending.points, color: this.colorValue, width: SKETCH_WIDTH });
    }
    this.current = null;
    return this.drop();
  }

  /**
   * Cancels the gesture in progress.
   *
   * @returns `true` if there was one
   */
  cancel(): boolean {
    if (this.current === null) {
      return false;
    }
    this.current = null;
    this.changed();
    return true;
  }

  /**
   * Takes the last mark away.
   *
   * @returns `removed`, or `none` when there was no mark
   */
  undo(): DraftOutcome {
    if (this.cancel()) {
      return "removed";
    }
    if (this.drawn.length === 0) {
      return "none";
    }
    this.drawn = this.drawn.slice(0, -1);
    this.changed();
    return "removed";
  }

  /**
   * Takes away the marks a comment was posted with, and keeps the marks drawn while it was being posted.
   *
   * @param posted - the marks as they were when the comment was posted
   */
  discard(posted: readonly RegionMark[]): void {
    const gone = new Set(posted);
    const kept = this.drawn.filter((mark) => !gone.has(mark));
    if (kept.length !== this.drawn.length) {
      this.drawn = kept;
      this.changed();
    }
  }

  /**
   * Starts again with no marks.
   */
  clear(): void {
    this.drawn = [];
    this.current = null;
    this.changed();
  }

  /**
   * Adds a mark, within the limits.
   *
   * @param mark - the mark
   * @returns `added`, or `full` when the limits are reached
   */
  private add(mark: RegionMark): DraftOutcome {
    const size = sizeOf([...this.drawn, mark]);
    if (this.drawn.length >= MAX_MARKS || size.cells > MAX_CELLS || size.points > MAX_POINTS) {
      this.changed();
      return "full";
    }
    this.drawn = [...this.drawn, mark];
    this.changed();
    return "added";
  }

  /**
   * Adds cells to the last mark of cells, or as a new one.
   *
   * @param cells - the cells
   * @returns what it did
   */
  private addCells(cells: readonly RegionPoint[]): DraftOutcome {
    const last = this.drawn.at(-1);
    if (last?.kind === "cells") {
      const seen = new Set(last.cells.map(([x, y]) => `${String(x)},${String(y)}`));
      const merged = [...last.cells, ...cells.filter(([x, y]) => !seen.has(`${String(x)},${String(y)}`))];
      if (sizeOf(this.drawn).cells - last.cells.length + merged.length > MAX_CELLS) {
        this.changed();
        return "full";
      }
      this.drawn = [...this.drawn.slice(0, -1), { kind: "cells", cells: merged }];
      this.changed();
      return "extended";
    }
    return this.add({ kind: "cells", cells });
  }

  /**
   * Marks a cell, or takes it out of the last mark of cells.
   *
   * @param cell - the cell
   * @returns what it did
   */
  private toggleCell(cell: Cell): DraftOutcome {
    const last = this.drawn.at(-1);
    if (last?.kind === "cells" && last.cells.some(([x, y]) => x === cell.x && y === cell.y)) {
      const rest = last.cells.filter(([x, y]) => x !== cell.x || y !== cell.y);
      this.drawn = rest.length === 0 ? this.drawn.slice(0, -1) : [...this.drawn.slice(0, -1), { kind: "cells", cells: rest }];
      this.changed();
      return "removed";
    }
    return this.addCells([[cell.x, cell.y]]);
  }

  /**
   * Ends a gesture that drew nothing.
   *
   * @returns `none`
   */
  private drop(): DraftOutcome {
    this.changed();
    return "none";
  }

  /**
   * Tells the listeners.
   */
  private changed(): void {
    this.versionValue += 1;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}
