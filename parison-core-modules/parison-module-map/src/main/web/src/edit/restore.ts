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
 * The rule of a restore: a cell of a stroke goes back only where it still holds what the stroke left, so anything
 * painted since stays; a cell whose value is not known yet is neither written nor counted as kept.
 *
 * @packageDocumentation
 */

import type { GridCell } from "@parison/module-sdk";

/**
 * Plans a restore against the cells as they are now: a cell goes back only where it still holds what the stroke left.
 *
 * @param cells - the stroke's cells, four numbers each: column, row, before, after
 * @param read - reads a cell now, `null` where its chunk is not loaded
 * @returns the cells to write back, how many stay because someone painted them since, and how many are unknown
 */
export function restorePlan(
  cells: readonly number[],
  read: (x: number, y: number) => number | null,
): { readonly back: GridCell[]; readonly kept: number; readonly unknown: number } {
  const back: GridCell[] = [];
  let kept = 0;
  let unknown = 0;
  for (let index = 0; index + 3 < cells.length; index += 4) {
    const x = cells[index] ?? 0;
    const y = cells[index + 1] ?? 0;
    const before = cells[index + 2] ?? 0;
    const after = cells[index + 3] ?? 0;
    if (before === after) {
      continue;
    }
    const now = read(x, y);
    if (now === null) {
      unknown += 1;
    } else if (now === after) {
      back.push([x, y, before >>> 0]);
    } else {
      kept += 1;
    }
  }
  return { back, kept, unknown };
}

