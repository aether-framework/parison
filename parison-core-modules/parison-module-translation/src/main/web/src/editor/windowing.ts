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
 * Row windowing for the grid: where each row starts, and which rows a scroll position shows.
 *
 * @remarks
 * Rows have different heights, because texts wrap. Rows that were on screen have their measured height; the others
 * count with an estimate until they are measured. The arithmetic is pure, so it is tested without a browser; the grid
 * renders only the rows {@link visibleRange} returns, positioned at their {@link RowLayout.offsets}.
 *
 * @packageDocumentation
 */

/**
 * Where the rows of the grid lie.
 */
export interface RowLayout {
  /**
   * The top of every row, plus the bottom of the last one at the end: `offsets[i]` is the top of row `i`, and
   * `offsets[rowCount]` is the height of all rows.
   */
  readonly offsets: Float64Array;
}

/**
 * The rows to render: from `start` (inclusive) to `end` (exclusive).
 */
export interface RowRange {
  /** The first row to render. */
  readonly start: number;
  /** The row after the last one to render. */
  readonly end: number;
}

/**
 * Lays the rows out one below the other.
 *
 * @example
 * ```ts
 * const layout = layoutRows(rowIds, (id) => heights.get(id), 33);
 * const total = layout.offsets[rowIds.length];
 * ```
 *
 * @param rowIds - the rows in display order
 * @param heightOf - the measured height of a row, `undefined` when it was not measured
 * @param estimate - the height of a row that was not measured
 * @returns the layout
 */
export function layoutRows(
  rowIds: readonly string[],
  heightOf: (rowId: string) => number | undefined,
  estimate: number,
): RowLayout {
  const offsets = new Float64Array(rowIds.length + 1);
  let top = 0;
  for (let index = 0; index < rowIds.length; index++) {
    offsets[index] = top;
    top += heightOf(rowIds[index] as string) ?? estimate;
  }
  offsets[rowIds.length] = top;
  return { offsets };
}

/**
 * Finds the row at a height.
 *
 * @param layout - the layout
 * @param y - the height, from the top of the first row
 * @returns the index of the row that covers `y`, clamped to the rows; 0 when there is none
 */
export function rowAt(layout: RowLayout, y: number): number {
  const count = layout.offsets.length - 1;
  if (count <= 0) {
    return 0;
  }
  let low = 0;
  let high = count - 1;
  while (low < high) {
    const middle = (low + high + 1) >> 1;
    if ((layout.offsets[middle] as number) <= y) {
      low = middle;
    } else {
      high = middle - 1;
    }
  }
  return low;
}

/**
 * Returns the rows a viewport shows, with some rows beyond each edge so that a scroll paints no gap.
 *
 * @param layout - the layout
 * @param scrollTop - the top of the viewport, from the top of the first row
 * @param viewport - the height of the viewport
 * @param overscan - how far beyond each edge rows are rendered, in the same unit
 * @returns the range, empty when there are no rows
 */
export function visibleRange(layout: RowLayout, scrollTop: number, viewport: number, overscan: number): RowRange {
  const count = layout.offsets.length - 1;
  if (count <= 0) {
    return { start: 0, end: 0 };
  }
  const start = rowAt(layout, Math.max(0, scrollTop - overscan));
  const last = rowAt(layout, Math.max(0, scrollTop + viewport + overscan));
  return { start, end: Math.min(count, last + 1) };
}

/**
 * Returns the scroll position that brings a row fully into view, moving as little as possible.
 *
 * @param layout - the layout
 * @param index - the row
 * @param scrollTop - the current top of the viewport
 * @param viewport - the height of the viewport below any sticky header
 * @returns the new top of the viewport, `scrollTop` itself if the row is in view already
 */
export function scrollToRow(layout: RowLayout, index: number, scrollTop: number, viewport: number): number {
  const top = layout.offsets[index];
  const bottom = layout.offsets[index + 1];
  if (top === undefined || bottom === undefined) {
    return scrollTop;
  }
  if (top < scrollTop) {
    return top;
  }
  if (bottom > scrollTop + viewport) {
    return Math.min(top, bottom - viewport);
  }
  return scrollTop;
}
