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
 * Blocks that lie too deep to indent: such a block is one row in the list and opens as its own level, with the path to
 * it above.
 *
 * @packageDocumentation
 */

import { standings } from "../here/order.ts";
import type { Outline, OutlineStep, OutlineWay } from "../scene/outline.ts";
import { rowsIn } from "./rows.ts";
import type { Row } from "./rows.ts";

/** How many ways deep steps are indented; a block in more ways than that opens on its own. */
export const INDENTED = 3;

/** One stop on the way to a step: a block, and the way through it that leads on. */
export interface PathStop {
  /** The block, or at the end the step itself. */
  readonly step: OutlineStep;
  /** The way that leads on; absent for the step itself. */
  readonly way?: OutlineWay;
}

/**
 * Returns the blocks and ways from the top of the scene down to a step.
 *
 * @param outline - the scene in reading order
 * @param id - the step
 * @returns the stops, the step itself last; empty when it is not in the scene
 */
export function pathTo(outline: Outline, id: string): readonly PathStop[] {
  const all = standings(outline);
  const stops: PathStop[] = [];
  const seen = new Set<string>();
  for (let at: string | null = id, below: OutlineStep | null = null; at !== null && !seen.has(at); ) {
    seen.add(at);
    const standing = all.get(at);
    if (standing === undefined) return [];
    const outcome = below?.step.in?.outcome;
    const way = outcome === undefined ? undefined : standing.row.ways.find((each) => each.outcome === outcome);
    stops.unshift(way === undefined ? { step: standing.row } : { step: standing.row, way });
    below = standing.row;
    at = standing.holder;
  }
  return stops;
}

/**
 * Returns the rows of a block opened on its own: the block at the first level, then its ways.
 *
 * @param outline - the scene in reading order
 * @param id - the block
 * @param folded - the ids of the steps whose ways are hidden
 * @param canEdit - whether there are rows to write in
 * @returns the rows; empty when the block is gone
 */
export function rowsInside(outline: Outline, id: string, folded: ReadonlySet<string>, canEdit: boolean): readonly Row[] {
  const standing = standings(outline).get(id);
  if (standing === undefined) return [];
  return rowsIn([standing.row], standing.row.step.in, 1, folded, canEdit, new Set(), { now: 0, most: INDENTED });
}
