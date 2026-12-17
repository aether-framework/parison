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
 * The simulated day as the day preview walks it: its steps, its time window, the step of a minute and the way on one
 * map.
 *
 * @packageDocumentation
 */

import type { CellPointJson, SimulatedDayJson } from "./wire.ts";

/** One step of the day: a stay or a walk. */
export interface WalkStep {
  /** The first minute. */
  readonly from: number;
  /** The minute after the last. */
  readonly until: number;
  /** Whether the character walks. */
  readonly walking: boolean;
  /** The activity of a stay as `cast#activity`, or `null`. */
  readonly activity: string | null;
  /** The maps the step lies on, in order, each once in a row. */
  readonly maps: readonly string[];
}

/** A stay on a map. */
export interface WalkStay {
  /** The cell. */
  readonly cell: CellPointJson;
  /** Its activity as `cast#activity`, or `null`. */
  readonly activity: string | null;
}

/**
 * Reads the map of a place.
 *
 * @param place - the place as `map#object`, or nothing
 * @returns the map's id, or `null`
 */
function mapOfPlace(place: string | null | undefined): string | null {
  if (place == null) return null;
  const hash = place.indexOf("#");
  return hash <= 0 ? null : place.slice(0, hash);
}

/**
 * Lists the steps of a day.
 *
 * @param day - the simulated day
 * @returns the steps, in the day's order
 */
export function stepsOf(day: SimulatedDayJson): WalkStep[] {
  return day.spans.map((span) => {
    const maps: string[] = [];
    if (span.walking) {
      for (const stretch of span.stretches) {
        if (stretch.cells.length > 0 && maps.at(-1) !== stretch.map) maps.push(stretch.map);
      }
    } else {
      const map = mapOfPlace(span.place);
      if (map !== null) maps.push(map);
    }
    return { from: span.from, until: span.until, walking: span.walking, activity: span.walking ? null : (span.activity ?? null), maps };
  });
}

/**
 * Returns the minutes a day's steps cover.
 *
 * @param day - the simulated day
 * @returns the first minute and the last, or `null` for a day without steps
 */
export function windowOf(day: SimulatedDayJson): { readonly start: number; readonly end: number } | null {
  const first = day.spans[0];
  const last = day.spans.at(-1);
  if (first === undefined || last === undefined) return null;
  return { start: first.from, end: Math.max(first.from, last.until - 1) };
}

/**
 * Finds the step a minute falls in.
 *
 * @param day - the simulated day
 * @param minute - the minute
 * @returns the step's index, or `-1`
 */
export function stepAt(day: SimulatedDayJson, minute: number): number {
  return day.spans.findIndex((span) => minute >= span.from && minute < span.until);
}

/**
 * Returns the way a day walks on one map: the cells of each stretch on it.
 *
 * @param day - the simulated day
 * @param map - the map document's id
 * @returns the stretches' cells, in the day's order
 */
export function routeOn(day: SimulatedDayJson, map: string): CellPointJson[][] {
  const route: CellPointJson[][] = [];
  for (const span of day.spans) {
    if (!span.walking) continue;
    for (const stretch of span.stretches) {
      if (stretch.map === map && stretch.cells.length > 0) route.push([...stretch.cells]);
    }
  }
  return route;
}

/**
 * Returns the stays of a day on one map.
 *
 * @param day - the simulated day
 * @param map - the map document's id
 * @returns the stays with a cell, in the day's order
 */
export function staysOn(day: SimulatedDayJson, map: string): WalkStay[] {
  const stays: WalkStay[] = [];
  for (const span of day.spans) {
    if (span.walking || span.cell == null || mapOfPlace(span.place) !== map) continue;
    stays.push({ cell: span.cell, activity: span.activity ?? null });
  }
  return stays;
}
