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
 * Where rows dragged by their grip land when they are let go over another row, and the one change that puts them there.
 *
 * @packageDocumentation
 */

import type { Inside, SceneEdit, Spot } from "../edit/edit.ts";
import { joined } from "../edit/scene.ts";
import { moveSteps, together } from "../edit/steps.ts";
import type { Row } from "./rows.ts";

/** Where the line of a drop stands at its row: above it, around it, or below it. */
export type DropEdge = "above" | "on" | "below";

/**
 * What a drop does, to be said while dragging.
 *
 * @remarks
 * - `after`: the steps come after a step.
 * - `with`: they come after a step and start together with it.
 * - `into`: they go into a way, first when it is let go over the way, last over its end.
 * - `start`: they go first in the scene.
 */
export type DropSays =
  | { readonly kind: "after"; readonly step: string }
  | { readonly kind: "with"; readonly step: string }
  | { readonly kind: "into"; readonly place: Inside }
  | { readonly kind: "start" };

/** A place to let dragged rows go. */
export interface Drop {
  /** The key of the row the line stands at. */
  readonly key: string;
  /** Where the line stands at that row. */
  readonly edge: DropEdge;
  /** Where the steps go. */
  readonly spot: Spot;
  /** The step they start together with; `null` when they start as they did. */
  readonly with: string | null;
  /** What the drop does. */
  readonly says: DropSays;
}

/**
 * Returns where rows land when they are let go over a row.
 *
 * @param rows - the rows of the list
 * @param key - the row under the pointer
 * @param share - how far down that row the pointer is, from 0 at its top to 1 at its bottom
 * @param ids - the steps that are dragged; several of them never start together with one
 * @returns the drop; `null` over a row that takes none, such as one being dragged or the row that adds an answer
 */
export function dropAt(rows: readonly Row[], key: string, share: number, ids: readonly string[]): Drop | null {
  const row = rows.find((each) => each.key === key);
  if (row === undefined) return null;
  if (row.is === "way") {
    const place = { step: row.step, outcome: row.outcome };
    return { key, edge: "below", spot: { in: place, after: null }, with: null, says: { kind: "into", place } };
  }
  if (row.is === "end") return { key, edge: "above", spot: { in: row.place }, with: null, says: { kind: "into", place: row.place } };
  if (row.is !== "step" || ids.includes(row.step.id)) return null;
  const alone = ids.length === 1;
  const edge: DropEdge = alone ? (share < 1 / 3 ? "above" : share > 2 / 3 ? "below" : "on") : share < 1 / 2 ? "above" : "below";
  if (edge !== "above") return { key, edge, spot: { in: row.place, after: row.step.id }, with: edge === "on" ? row.step.id : null, says: { kind: edge === "on" ? "with" : "after", step: row.step.id } };
  const says: DropSays = row.above !== null ? { kind: "after", step: row.above } : row.place === undefined ? { kind: "start" } : { kind: "into", place: row.place };
  return { key, edge, spot: { in: row.place, after: row.above }, with: null, says };
}

/**
 * Returns the one change that lets dragged steps go at a drop, refused for the same reasons as a move by keys.
 *
 * @param ids - the dragged steps
 * @param drop - where they go
 * @returns the change, undone at once
 */
export function dropEdit(ids: readonly string[], drop: Drop): SceneEdit {
  const move = moveSteps(ids, drop.spot);
  const first = ids[0];
  return drop.with === null || first === undefined ? move : joined([move, together(first)]);
}
