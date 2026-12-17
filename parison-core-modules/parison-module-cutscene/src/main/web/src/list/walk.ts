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
 * What the keys and the menu of the list do with steps, worked out from its rows.
 *
 * @packageDocumentation
 */

import type { Spot } from "../edit/edit.ts";
import type { Row, StepRow } from "./rows.ts";

/**
 * Returns the steps from one row to another.
 *
 * @param rows - the rows
 * @param from - the step the marking began at
 * @param to - the step it goes to
 * @returns the ids, the one it goes to last
 */
export function between(rows: readonly Row[], from: string, to: string): readonly string[] {
  const steps = rows.filter((row) => row.is === "step").map((row) => row.step.id);
  const [start, end] = [steps.indexOf(from), steps.indexOf(to)];
  if (start === -1 || end === -1) return [to];
  return start <= end ? steps.slice(start, end + 1) : steps.slice(end, start + 1).toReversed();
}

/**
 * Returns where steps go when they are moved by one place.
 *
 * @param rows - the rows
 * @param ids - the steps
 * @param down - whether they go down
 * @returns the spot; out of the step they lie in at the edge of a way, or `null` at the edge of the scene
 */
export function nextSpot(rows: readonly Row[], ids: readonly string[], down: boolean): Spot | null {
  const steps = rows.filter((row): row is StepRow => row.is === "step");
  const marked = steps.filter((row) => ids.includes(row.step.id));
  const edge = down ? marked.at(-1) : marked[0];
  if (edge === undefined) return null;
  const spotBeside = (row: StepRow): Spot | null => {
    if (down && row.below !== null) return { in: row.place, after: row.below };
    if (!down && row.above !== null) return { in: row.place, after: row.beyond };
    const holder = row.place === undefined ? undefined : steps.find((each) => each.step.id === row.place?.step);
    if (holder === undefined) return null;
    return { in: holder.place, after: down ? holder.step.id : holder.above };
  };
  // A step that lies in another marked one moves with it.
  const inner = (row: StepRow): StepRow => {
    const holder = row.place === undefined ? undefined : marked.find((each) => each.step.id === row.place?.step);
    return holder === undefined ? row : inner(holder);
  };
  return spotBeside(inner(edge));
}

/**
 * Returns the row behind which a field for the next line stands.
 *
 * @param rows - the rows
 * @param spot - where the line will go
 * @returns the index of that row, or -1 when its place is not among the rows
 */
export function rowBefore(rows: readonly Row[], spot: Spot): number {
  const at = typeof spot.after === "string" ? rows.findIndex((row) => row.is === "step" && row.step.id === spot.after) : -1;
  const above = rows[at];
  if (above !== undefined) {
    const next = rows.findIndex((row, index) => index > at && row.level <= above.level);
    return (next === -1 ? rows.length : next) - 1;
  }
  return rows.findIndex((row) => row.is === "end" && row.place.step === spot.in?.step && row.place.outcome === spot.in.outcome);
}
