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
 * The rows of the list: the steps of a scene with their ways, flat, as they stand below one another on the screen.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { CHOICE } from "../edit/answers.ts";
import type { Inside } from "../edit/edit.ts";
import { startOf } from "../edit/start.ts";
import type { Outline, OutlineStep, OutlineWay } from "../scene/outline.ts";

/** What every row has. */
interface RowBase {
  /** Tells it from every other row. */
  readonly key: string;
  /** How deep it stands, counted from 1. */
  readonly level: number;
}

/** A step. */
export interface StepRow extends RowBase {
  /** What it is. */
  readonly is: "step";
  /** The step. */
  readonly step: SceneStepJson;
  /** Its number in reading order. */
  readonly number: number;
  /** Where it lies. */
  readonly place: Inside | undefined;
  /** The step above it in the same place, or `null`. */
  readonly above: string | null;
  /** The step above that one, or `null`. */
  readonly beyond: string | null;
  /** The step below it in the same place, or `null`. */
  readonly below: string | null;
  /** Whether it starts together with the step above. */
  readonly together: boolean;
  /** The outcomes of the ways through it; empty for most steps. */
  readonly ways: readonly string[];
  /** Whether what happens in it is hidden. */
  readonly folded: boolean;
  /** Whether it lies too deep to show what happens in it here, so that it opens on its own. */
  readonly deep: boolean;
}

/** The head of a way through a step, such as an answer. */
export interface WayRow extends RowBase {
  /** What it is. */
  readonly is: "way";
  /** The step it belongs to. */
  readonly step: string;
  /** The way. */
  readonly outcome: string;
  /** The number of the answer; absent when the step is no choice. */
  readonly answer: number | undefined;
}

/** The place at the end of a way where a person goes on writing. */
export interface EndRow extends RowBase {
  /** What it is. */
  readonly is: "end";
  /** The way. */
  readonly place: Inside;
  /** Whether nothing happens there yet. */
  readonly empty: boolean;
}

/** The last row of a choice. */
export interface AnswerRow extends RowBase {
  /** What it is. */
  readonly is: "answer";
  /** The choice. */
  readonly step: string;
}

/** A row of the list. */
export type Row = StepRow | WayRow | EndRow | AnswerRow;

/** How deep steps lie, counted in ways, and how deep they may lie before a block opens on its own. */
export interface Depth {
  /** How many ways they lie in. */
  readonly now: number;
  /** From how many ways on a block is one row that opens on its own. */
  readonly most: number;
}

/**
 * Returns the rows below the steps of one place.
 *
 * @param steps - the steps
 * @param place - where they lie
 * @param level - how deep they stand
 * @param folded - the ids of the steps whose ways are hidden
 * @param canEdit - whether there are rows to write in
 * @param seen - the keys of the rows above, to tell two steps with one id apart
 * @param depth - how many ways they lie in, and below that how many more are shown
 * @returns the rows
 */
export function rowsIn(steps: readonly OutlineStep[], place: Inside | undefined, level: number, folded: ReadonlySet<string>, canEdit: boolean, seen: Set<string>, depth: Depth): readonly Row[] {
  return steps.flatMap((each, index): readonly Row[] => {
    const { step, ways } = each;
    const deep = ways.length > 0 && depth.now >= depth.most;
    const hidden = folded.has(step.id) || deep;
    // The id and not the place in the list: a field somebody types in has to stay when a step comes in above it.
    const key = seen.has(step.id) ? `${step.id}#${String(each.index)}` : step.id;
    seen.add(step.id);
    const row: StepRow = {
      is: "step",
      key,
      level,
      step,
      number: each.number,
      place,
      above: steps[index - 1]?.step.id ?? null,
      beyond: steps[index - 2]?.step.id ?? null,
      below: steps[index + 1]?.step.id ?? null,
      together: startOf(step) !== null,
      ways: ways.map((way) => way.outcome),
      folded: hidden && ways.length > 0 && !deep,
      deep,
    };
    if (hidden) return [row];
    const choice = step.step?.$payload === CHOICE && canEdit;
    return [row, ...ways.flatMap((way) => rowsOfWay(step.id, key, way, level + 1, folded, canEdit, seen, { now: depth.now + 1, most: depth.most })), ...(choice ? [{ is: "answer", key: `${key}+`, level: level + 1, step: step.id } as const] : [])];
  });
}

/**
 * Returns the rows of a way through a step.
 *
 * @param step - the step
 * @param parent - the key of its row
 * @param way - the way
 * @param level - how deep its head stands
 * @param folded - the ids of the steps whose ways are hidden
 * @param canEdit - whether there are rows to write in
 * @param seen - the keys of the rows above, to tell two steps with one id apart
 * @param depth - how many ways its steps lie in, and below that how many more are shown
 * @returns the rows
 */
function rowsOfWay(step: string, parent: string, way: OutlineWay, level: number, folded: ReadonlySet<string>, canEdit: boolean, seen: Set<string>, depth: Depth): readonly Row[] {
  const place: Inside = { step, outcome: way.outcome };
  const key = `${parent}/${way.outcome}`;
  return [
    { is: "way", key, level, step, outcome: way.outcome, answer: way.answer },
    ...rowsIn(way.steps, place, level + 1, folded, canEdit, seen, depth),
    ...(canEdit ? [{ is: "end", key: `${key}/end`, level: level + 1, place, empty: way.steps.length === 0 } as const] : []),
  ];
}

/**
 * Returns the rows of a scene.
 *
 * @param outline - the scene in reading order
 * @param folded - the ids of the steps whose ways are hidden
 * @param canEdit - whether there are rows to write in
 * @param most - from how many ways on a block is one row that opens on its own; every way is shown when absent
 * @returns the rows of the scene and those of the steps without a place
 */
export function rowsOf(outline: Outline, folded: ReadonlySet<string>, canEdit: boolean, most = Number.POSITIVE_INFINITY): { readonly rows: readonly Row[]; readonly loose: readonly Row[] } {
  const seen = new Set<string>();
  const depth = { now: 0, most };
  return { rows: rowsIn(outline.steps, undefined, 1, folded, canEdit, seen, depth), loose: rowsIn(outline.loose, undefined, 1, folded, canEdit, seen, depth) };
}

/**
 * Tells whether two rows look the same. A step that was read again is another object with the same content.
 *
 * @param left - a row
 * @param right - a row
 * @returns whether nothing in them differs
 */
export function sameRow(left: Row, right: Row): boolean {
  if (left === right) return true;
  const one = left as unknown as Readonly<Record<string, unknown>>;
  const other = right as unknown as Readonly<Record<string, unknown>>;
  const keys = Object.keys(one);
  return keys.length === Object.keys(other).length && keys.every((key) => one[key] === other[key] || (typeof one[key] === "object" && JSON.stringify(one[key]) === JSON.stringify(other[key])));
}
