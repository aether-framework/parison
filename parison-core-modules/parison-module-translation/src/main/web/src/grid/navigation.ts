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
 * Keyboard movement in the translation grid, as a pure reducer over the cells people can see.
 *
 * @remarks
 * The keys follow the WAI-ARIA grid pattern:
 *
 * - arrow keys move one cell and stop at the edges;
 * - Home and End move to the first and last cell of the row;
 * - Ctrl+Home and Ctrl+End (⌘ on macOS as well) move to the first cell of the first row and the last cell of the last
 *   row;
 * - PageUp and PageDown move a page of rows and stop at the first and last row;
 * - F8 and Shift+F8 move to the next and previous text that needs work, wrapping around the grid.
 *
 * The reducer knows nothing of entries or locales. A {@link GridView} lists the visible rows and columns by id, after
 * the filter and the hidden columns are applied, and says which cells hold a text that needs work. The focus names its cell by
 * row and column id, so it stays on the same cell when rows are inserted, removed or filtered above it;
 * {@link resolveFocus} moves it to the nearest visible cell when its own row or column disappears.
 *
 * Every focus the reducer returns either names a visible cell or is {@link NO_FOCUS}: the grid has no visible cell, or
 * the focus was never placed. The first movement from {@link NO_FOCUS} places the focus instead of moving it: on the
 * first cell, or for End, Ctrl+End and the F8 keys on the cell they name, so no cell is skipped.
 *
 * @packageDocumentation
 */

/**
 * The visible part of the grid, as the reducer sees it.
 *
 * @example
 * ```ts
 * const view: GridView = {
 *   rowIds: visibleEntries.map((entry) => entry.id),
 *   columnIds: visibleLocales.map((locale) => `text:${locale}`),
 *   pageSize: 20,
 *   needsWork: (rowId, columnId) =>
 *     columnId === `text:${working}` && textState(table, entriesById.get(rowId)!, working) !== "done",
 * };
 * ```
 */
export interface GridView {
  /** The ids of the visible rows, in display order. */
  readonly rowIds: readonly string[];
  /** The ids of the visible columns, in display order. */
  readonly columnIds: readonly string[];
  /** How many rows PageUp and PageDown move; at least 1 is used, and 1 when it is not a number. */
  readonly pageSize: number;
  /**
   * Tells whether a cell holds a text that needs work, the target of F8 and Shift+F8.
   *
   * @defaultValue no cell needs work
   * @param rowId - the row of the cell
   * @param columnId - the column of the cell
   * @returns `true` if the cell holds a text that needs work
   */
  readonly needsWork?: (rowId: string, columnId: string) => boolean;
}

/**
 * The focused cell of the grid.
 *
 * @remarks
 * `rowId` and `columnId` name the cell; both are `null` while no cell is focused, before the focus was ever placed on a
 * cell or while the grid has no visible cell. `rowIndex` and `columnIndex` are the cell's position when the focus was
 * last placed; {@link resolveFocus} uses them to find the nearest cell when the named row or column is no longer
 * visible. Start with {@link NO_FOCUS}, or with {@link focusAt} for the first cell.
 */
export interface GridFocus {
  /** The id of the focused row, or `null` if no cell is focused. */
  readonly rowId: string | null;
  /** The id of the focused column, or `null` if no cell is focused. */
  readonly columnId: string | null;
  /** The index of the focused row among the visible rows when the focus was placed. */
  readonly rowIndex: number;
  /** The index of the focused column among the visible columns when the focus was placed. */
  readonly columnIndex: number;
}

/**
 * A movement of the focus.
 *
 * @remarks
 * - `up`, `down`, `left`, `right`: one cell; at an edge the focus stays.
 * - `rowStart`, `rowEnd`: the first and last cell of the row (Home, End).
 * - `gridStart`, `gridEnd`: the first cell of the first row and the last cell of the last row (Ctrl+Home, Ctrl+End).
 * - `pageUp`, `pageDown`: {@link GridView.pageSize} rows, stopping at the first and last row.
 * - `nextWork`, `previousWork`: the next and previous text that needs work in reading order, wrapping around (F8,
 *   Shift+F8); the focus stays if there is none.
 */
export type NavigationCommand =
  | "up"
  | "down"
  | "left"
  | "right"
  | "rowStart"
  | "rowEnd"
  | "gridStart"
  | "gridEnd"
  | "pageUp"
  | "pageDown"
  | "nextWork"
  | "previousWork";

/**
 * The parts of a keyboard event the reducer reads; a `KeyboardEvent` or React's keyboard event fits.
 */
export interface NavigationKey {
  /** The key, as `KeyboardEvent.key` names it, such as `ArrowDown` or `F8`. */
  readonly key: string;
  /** Whether Ctrl is held. */
  readonly ctrlKey: boolean;
  /** Whether ⌘ (or the Windows key) is held. */
  readonly metaKey: boolean;
  /** Whether Shift is held. */
  readonly shiftKey: boolean;
  /** Whether Alt (or Option) is held. */
  readonly altKey: boolean;
}

/**
 * The result of {@link findWork}.
 */
export interface WorkMatch {
  /** The focus on the text that needs work. */
  readonly focus: GridFocus;
  /** Whether the search passed the end of the grid (or the start, searching backwards) to find it. */
  readonly wrapped: boolean;
}

/**
 * The focus while no cell is focused: before the focus was placed, and while the grid has no visible cell.
 */
export const NO_FOCUS: GridFocus = Object.freeze({ rowId: null, columnId: null, rowIndex: 0, columnIndex: 0 });

/**
 * Tells which movement a key stands for.
 *
 * @remarks
 * Keys with Alt, Shift with anything but F8, and Ctrl or ⌘ with anything but Home and End are not movements; the
 * editor or the browser handles them.
 *
 * @example
 * ```ts
 * function onKeyDown(event: KeyboardEvent<HTMLElement>): void {
 *   const command = commandForKey(event);
 *   if (command !== null) {
 *     event.preventDefault();
 *     setFocus((focus) => navigate(focus, view, command));
 *   }
 * }
 * ```
 *
 * @param event - the key event
 * @returns the movement, or `null` if the key is not one
 */
export function commandForKey(event: NavigationKey): NavigationCommand | null {
  if (event.altKey) {
    return null;
  }
  const control = event.ctrlKey || event.metaKey;
  if (event.key === "F8") {
    return control ? null : event.shiftKey ? "previousWork" : "nextWork";
  }
  if (event.shiftKey) {
    return null;
  }
  if (control) {
    switch (event.key) {
      case "Home":
        return "gridStart";
      case "End":
        return "gridEnd";
      default:
        return null;
    }
  }
  switch (event.key) {
    case "ArrowUp":
      return "up";
    case "ArrowDown":
      return "down";
    case "ArrowLeft":
      return "left";
    case "ArrowRight":
      return "right";
    case "Home":
      return "rowStart";
    case "End":
      return "rowEnd";
    case "PageUp":
      return "pageUp";
    case "PageDown":
      return "pageDown";
    default:
      return null;
  }
}

/**
 * Places the focus on the cell at a position, clamped to the visible cells.
 *
 * @remarks
 * A fractional index is truncated, and an index that is not a number counts as 0.
 *
 * @param view - the visible grid
 * @param rowIndex - the index of the row among the visible rows
 * @param columnIndex - the index of the column among the visible columns
 * @returns the focus, {@link NO_FOCUS} if the grid has no visible cell
 */
export function focusAt(view: GridView, rowIndex: number, columnIndex: number): GridFocus {
  if (isEmpty(view)) {
    return NO_FOCUS;
  }
  const row = clamp(rowIndex, view.rowIds.length);
  const column = clamp(columnIndex, view.columnIds.length);
  return {
    rowId: view.rowIds[row] as string,
    columnId: view.columnIds[column] as string,
    rowIndex: row,
    columnIndex: column,
  };
}

/**
 * Places the focus on a cell named by its ids.
 *
 * @param view - the visible grid
 * @param rowId - the row
 * @param columnId - the column
 * @returns the focus, or `null` if the row or the column is not visible
 */
export function focusOn(view: GridView, rowId: string, columnId: string): GridFocus | null {
  const rowIndex = view.rowIds.indexOf(rowId);
  const columnIndex = view.columnIds.indexOf(columnId);
  return rowIndex < 0 || columnIndex < 0 ? null : { rowId, columnId, rowIndex, columnIndex };
}

/**
 * Brings a focus up to date with the visible grid.
 *
 * @remarks
 * A focus whose row and column are still visible stays on that cell, with its indices updated. A row or column that
 * is no longer visible is replaced by the one now at its last index, or the last one if fewer remain, so the focus is
 * never lost after a removal or a filter that leaves cells. Call it whenever the view changes; the result is `focus`
 * itself when nothing moved.
 *
 * While the grid has no visible cell the result is {@link NO_FOCUS}, and a focus that was never placed stays
 * {@link NO_FOCUS}. To bring the focus back to its cell when a filter that matched nothing is cleared, keep the last
 * focus that named a cell as state and resolve it for each view instead of storing the resolved focus:
 *
 * ```ts
 * const shown = resolveFocus(focus, view); // NO_FOCUS while the filter matches nothing
 * setFocus((last) => {
 *   const next = navigate(last, view, command);
 *   return next === NO_FOCUS ? last : next;
 * });
 * ```
 *
 * @param focus - the focus
 * @param view - the visible grid
 * @returns the focus on a visible cell, {@link NO_FOCUS} if there is none or `focus` was never placed
 */
export function resolveFocus(focus: GridFocus, view: GridView): GridFocus {
  if (isEmpty(view) || !isPlaced(focus)) {
    return NO_FOCUS;
  }
  const rowIndex = indexOrFallback(view.rowIds, focus.rowId, focus.rowIndex);
  const columnIndex = indexOrFallback(view.columnIds, focus.columnId, focus.columnIndex);
  const resolved = focusAt(view, rowIndex, columnIndex);
  return sameFocus(resolved, focus) ? focus : resolved;
}

/**
 * Moves the focus.
 *
 * @remarks
 * The focus is first brought up to date with {@link resolveFocus}, so a stale focus moves from the cell it resolves
 * to. The result is the resolved focus itself when the movement does not move, such as `up` in the first row, and
 * {@link NO_FOCUS} while the grid has no visible cell.
 *
 * A focus that was never placed is placed rather than moved, so the first key never skips a cell: End goes to the
 * end of the first row, Ctrl+End to the last cell, F8 and Shift+F8 to the first and last text that needs work counting every
 * cell, and every other movement to the first cell. If F8 finds nothing, the result stays {@link NO_FOCUS}.
 *
 * @param focus - the current focus
 * @param view - the visible grid
 * @param command - the movement
 * @returns the new focus
 */
export function navigate(focus: GridFocus, view: GridView, command: NavigationCommand): GridFocus {
  if (isEmpty(view)) {
    return NO_FOCUS;
  }
  const lastRow = view.rowIds.length - 1;
  const lastColumn = view.columnIds.length - 1;
  if (!isPlaced(focus)) {
    switch (command) {
      case "rowEnd":
        return focusAt(view, 0, lastColumn);
      case "gridEnd":
        return focusAt(view, lastRow, lastColumn);
      case "nextWork":
        return findWork(NO_FOCUS, view, "forward")?.focus ?? NO_FOCUS;
      case "previousWork":
        return findWork(NO_FOCUS, view, "backward")?.focus ?? NO_FOCUS;
      default:
        return focusAt(view, 0, 0);
    }
  }
  const current = resolveFocus(focus, view);
  const page = Number.isNaN(view.pageSize) ? 1 : Math.max(1, Math.floor(view.pageSize));
  let next: GridFocus;
  switch (command) {
    case "up":
      next = focusAt(view, current.rowIndex - 1, current.columnIndex);
      break;
    case "down":
      next = focusAt(view, current.rowIndex + 1, current.columnIndex);
      break;
    case "left":
      next = focusAt(view, current.rowIndex, current.columnIndex - 1);
      break;
    case "right":
      next = focusAt(view, current.rowIndex, current.columnIndex + 1);
      break;
    case "rowStart":
      next = focusAt(view, current.rowIndex, 0);
      break;
    case "rowEnd":
      next = focusAt(view, current.rowIndex, lastColumn);
      break;
    case "gridStart":
      next = focusAt(view, 0, 0);
      break;
    case "gridEnd":
      next = focusAt(view, lastRow, lastColumn);
      break;
    case "pageUp":
      next = focusAt(view, current.rowIndex - page, current.columnIndex);
      break;
    case "pageDown":
      next = focusAt(view, current.rowIndex + page, current.columnIndex);
      break;
    case "nextWork":
      next = findWork(current, view, "forward")?.focus ?? current;
      break;
    case "previousWork":
      next = findWork(current, view, "backward")?.focus ?? current;
      break;
  }
  return sameFocus(next, current) ? current : next;
}

/**
 * Finds the next or previous text that needs work from the focus, in reading order: along the row, then the next row.
 *
 * @remarks
 * The search starts after the focused cell (before it, backwards), passes the end of the grid to its start and ends on
 * the focused cell itself, so a single text that needs work under the focus is found with `wrapped` set. Use `wrapped` to
 * announce that the search started over. From a focus that was never placed, the search covers every cell from the
 * first (from the last, backwards) and never wraps.
 *
 * @param focus - where the search starts; brought up to date with {@link resolveFocus} first
 * @param view - the visible grid
 * @param direction - which way to search
 * @returns the text that needs work and whether the search wrapped, or `null` if no visible cell holds a text that needs work
 */
export function findWork(
  focus: GridFocus,
  view: GridView,
  direction: "forward" | "backward",
): WorkMatch | null {
  const needsWork = view.needsWork;
  if (needsWork === undefined || isEmpty(view)) {
    return null;
  }
  const columns = view.columnIds.length;
  const cells = view.rowIds.length * columns;
  const step = direction === "forward" ? 1 : -1;
  const current = resolveFocus(focus, view);
  // An unplaced focus sits just before the first cell (after the last, backwards), so one lap visits every cell.
  const start = isPlaced(current) ? current.rowIndex * columns + current.columnIndex : step === 1 ? -1 : cells;
  for (let offset = 1; offset <= cells; offset++) {
    const raw = start + step * offset;
    const cell = ((raw % cells) + cells) % cells;
    const rowIndex = Math.floor(cell / columns);
    const columnIndex = cell % columns;
    if (needsWork(view.rowIds[rowIndex] as string, view.columnIds[columnIndex] as string)) {
      return { focus: focusAt(view, rowIndex, columnIndex), wrapped: raw < 0 || raw >= cells };
    }
  }
  return null;
}

/**
 * Clamps an index to a list's bounds.
 *
 * @param index - the index; `NaN` counts as 0, and an infinite index clamps to the nearer end
 * @param length - the length of the list, at least 1
 * @returns the index between 0 and `length - 1`
 */
function clamp(index: number, length: number): number {
  return Number.isNaN(index) ? 0 : Math.min(Math.max(0, Math.trunc(index)), length - 1);
}

/**
 * Tells whether the grid has no visible cell.
 *
 * @param view - the visible grid
 * @returns `true` if no row or no column is visible
 */
function isEmpty(view: GridView): boolean {
  return view.rowIds.length === 0 || view.columnIds.length === 0;
}

/**
 * Tells whether a focus names a cell, as opposed to {@link NO_FOCUS}.
 *
 * @param focus - the focus
 * @returns `true` if the focus has a row and a column
 */
function isPlaced(focus: GridFocus): boolean {
  return focus.rowId !== null && focus.columnId !== null;
}

/**
 * Finds an id in a list, falling back to a former index.
 *
 * @param ids - the visible ids
 * @param id - the id to find
 * @param fallback - the index to use when the id is not visible
 * @returns the index
 */
function indexOrFallback(ids: readonly string[], id: string | null, fallback: number): number {
  if (id !== null && ids[fallback] === id) {
    return fallback;
  }
  const index = id === null ? -1 : ids.indexOf(id);
  return index < 0 ? fallback : index;
}

/**
 * Tells whether two foci name the same cell at the same position.
 *
 * @param a - one focus
 * @param b - the other focus
 * @returns `true` if both are equal
 */
function sameFocus(a: GridFocus, b: GridFocus): boolean {
  return (
    a.rowId === b.rowId && a.columnId === b.columnId && a.rowIndex === b.rowIndex && a.columnIndex === b.columnIndex
  );
}
