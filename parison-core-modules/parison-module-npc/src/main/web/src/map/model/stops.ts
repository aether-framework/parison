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
 * Schedule stops as the map shows them: where a character's stop stands on a map, whether this character's own
 * schedule holds it, and the one change the map makes to it, which points it at another place.
 *
 * @packageDocumentation
 */

import type { CharacterJson, JsonValue } from "../../editor/inherit/model/inheritance.ts";
import { applySchedule, findPlan, stopsOf } from "../../schedule/model/schedule.ts";
import type { ScheduleJson, StopJson } from "../../schedule/model/schedule.ts";
import { asSchedule } from "../../schedule/model/targets.ts";
import type { SimulatedDayJson } from "../../schedule/model/wire.ts";

import { footPoint, splitPlace } from "./whereabouts.ts";
import type { MapGrid, PixelPoint } from "./whereabouts.ts";

/** Where a stop's definition lives. */
export type StopHome =
  | {
      /** The character's own schedule holds it. */
      readonly kind: "own";
      /** The id of the plan that holds it. */
      readonly plan: string;
      /** The stop as stored. */
      readonly stop: StopJson;
    }
  | {
      /** Another document holds it: an archetype it inherits from, or a character whose plan it reuses. */
      readonly kind: "elsewhere";
      /** The name of that document, as people know it. */
      readonly owner: string;
    };

/** A stop of a character on the map, where the person can grab it. */
export interface StopMarker {
  /** The character's document id. */
  readonly character: string;
  /** The character's name. */
  readonly name: string;
  /** The stop's id. */
  readonly stop: string;
  /** The place it stands at, as `map#object`. */
  readonly place: string;
  /** The point it is drawn at: the feet of its cell. */
  readonly point: PixelPoint;
  /** Where its definition lives; `null` when no schedule the map knows holds it. */
  readonly home: StopHome | null;
}

/** A stop the person moved on the map, waiting to be written to the character's document. */
export interface StopMove {
  /** The character's document id. */
  readonly character: string;
  /** The character's name when the person moved the stop, for telling them of it; moves kept before have none. */
  readonly name?: string;
  /** The plan that holds the stop. */
  readonly plan: string;
  /** The stop's id. */
  readonly stop: string;
  /** The stop as it was when the person grabbed it; the move is dropped when the stored one differs. */
  readonly before: StopJson;
  /** The map document's id of the new place. */
  readonly map: string;
  /** The object id of the new place. */
  readonly object: string;
  /** The id of the project of the map it was made on; a move without one belongs to the map that is open. */
  readonly project?: string;
  /**
   * Where earlier moves of the stop, replaced by this one, took it: each may be in the document already or never
   * arrive there, so the stop is taken from any of these places as well.
   */
  readonly through?: readonly StopPlace[];
}

/** A place on a map. */
export interface StopPlace {
  /** The map document's id. */
  readonly map: string;
  /** The object's id on that map. */
  readonly object: string;
}

/**
 * Puts a stop at a place.
 *
 * @param stop - the stop
 * @param place - the place
 * @returns the stop there, otherwise as it was
 */
function stopAt(stop: StopJson, place: StopPlace): StopJson {
  return { ...stop, at: { map: { document: place.map }, object: place.object } };
}

/**
 * Tells whether a stop is as a move may find it: as the person grabbed it, or where an earlier move of theirs took it.
 * Once there was an earlier move, only the place counts: what else someone changed while it was being saved, such as
 * the time, stays as it is.
 *
 * @param stop - the stop
 * @param move - the move
 * @returns `false` when someone else changed the stop
 */
function isExpected(stop: StopJson, move: StopMove): boolean {
  const through = move.through ?? [];
  if (through.length === 0) return JSON.stringify(stop) === JSON.stringify(move.before);
  return [move.before, ...through.map((place) => stopAt(stop, place))].some((each) => JSON.stringify(stop.at) === JSON.stringify(each.at));
}

/**
 * Lets a move take the place of one that still waits, wherever the first one got to: made and saved, made and lost
 * with the page, or not made yet.
 *
 * @param earlier - the waiting move
 * @param later - the new move of the same stop
 * @returns the new move, which goes through the places of the waiting one; as it was when the person grabbed a stop
 *   that someone changed since
 */
export function followUp(earlier: StopMove, later: StopMove): StopMove {
  const through = [...(earlier.through ?? []), { map: earlier.map, object: earlier.object }];
  const joined = { ...later, before: earlier.before, through };
  return earlier.plan === later.plan && isExpected(later.before, joined) ? joined : later;
}

/**
 * Lets a move follow one that was stored while the person held the stop: they grabbed it before that and let it go
 * after, so it stands where the stored move took it. Places before that count no more: a stop found there was put
 * there by someone else.
 *
 * @param stored - the last stored move of the stop
 * @param later - the new move of the same stop
 * @returns the new move, which takes the stop from the stored place too; as it was when the person grabbed the stop
 *   where it stands now, or a stop that someone changed
 */
export function followStored(stored: StopMove, later: StopMove): StopMove {
  const last = { map: stored.map, object: stored.object };
  const grabbed = isExpected(later.before, { ...stored, through: [...(stored.through ?? []), last] });
  return stored.plan === later.plan && grabbed ? { ...later, through: [last] } : later;
}

/** The radius, in map pixels, within which a press grabs a stop marker. */
export const GRAB_RADIUS = 10;

/**
 * Finds a stop in a schedule.
 *
 * @param schedule - the schedule, or `undefined` for none
 * @param stop - the stop's id
 * @returns the plan's id and the stop, or `null` when no plan of the schedule lists it among its own stops
 */
export function locateStop(schedule: ScheduleJson | undefined, stop: string): { readonly plan: string; readonly stop: StopJson } | null {
  for (const set of schedule?.planSets ?? []) {
    for (const plan of set.plans) {
      const found = stopsOf(plan).find((each) => each.id === stop);
      if (found !== undefined) return { plan: plan.id, stop: found };
    }
  }
  return null;
}

/**
 * Lists the stops the characters visit on a map during the simulated day, one marker per character and stop, in the
 * order the days and their spans come.
 *
 * @param days - the simulated days
 * @param grid - the map's grid
 * @param name - the name of a character
 * @param home - where a character's stop is defined
 * @returns the markers; none on a map that is not orthogonal
 */
export function markersOn(
  days: readonly SimulatedDayJson[],
  grid: MapGrid,
  name: (character: string) => string,
  home: (character: string, stop: string) => StopHome | null,
): readonly StopMarker[] {
  const markers: StopMarker[] = [];
  const seen = new Set<string>();
  for (const day of days) {
    for (const span of day.spans) {
      if (span.walking || span.stop == null || span.place == null || span.cell == null) continue;
      if (splitPlace(span.place)?.map !== grid.id) continue;
      const key = `${day.character}/${span.stop}`;
      if (seen.has(key)) continue;
      const point = footPoint(span.cell, grid);
      if (point === null) continue;
      seen.add(key);
      markers.push({ character: day.character, name: name(day.character), stop: span.stop, place: span.place, point, home: home(day.character, span.stop) });
    }
  }
  return markers;
}

/**
 * Finds the marker nearest to a point within the grab radius.
 *
 * @param markers - the markers
 * @param at - the point
 * @returns the marker, or `null` when none is near enough
 */
export function markerAt(markers: readonly StopMarker[], at: PixelPoint): StopMarker | null {
  let best: StopMarker | null = null;
  let distance = GRAB_RADIUS * GRAB_RADIUS;
  for (const marker of markers) {
    const dx = marker.point.x - at.x;
    const dy = marker.point.y - at.y;
    const here = dx * dx + dy * dy;
    if (here <= distance) {
      best = marker;
      distance = here;
    }
  }
  return best;
}

/**
 * Points a stop of a schedule at another place.
 *
 * @remarks
 * The move is dropped, and the schedule returned as it is, when the plan or the stop is gone or the stored stop is no
 * longer the one the person grabbed or moved before: a change that arrived meanwhile is never written over.
 * @param schedule - the character's own schedule
 * @param move - the move
 * @param self - the character's document id
 * @returns the changed schedule, or the same object when nothing changes
 */
export function moveStop(schedule: ScheduleJson, move: StopMove, self: string): ScheduleJson {
  const stored = stopsOf(findPlan(schedule, move.plan)).find((each) => each.id === move.stop);
  if (stored === undefined || !isExpected(stored, move)) return schedule;
  const stop = stopAt(stored, move);
  return applySchedule(schedule, { kind: "changeStop", plan: move.plan, stop }, { self, schedules: () => () => undefined });
}

/**
 * Applies a move to a character document's content: to the schedule the character holds itself.
 *
 * @param content - the character's stored content
 * @param move - the move
 * @returns the changed content, or the same object when the move is dropped (see {@link moveStop})
 */
export function applyMove(content: CharacterJson, move: StopMove): CharacterJson {
  const schedule = asSchedule(content.values?.schedule);
  if (schedule === undefined) return content;
  const next = moveStop(schedule, move, move.character);
  if (next === schedule) return content;
  return { ...content, values: { ...content.values, schedule: next as unknown as JsonValue } };
}

/**
 * Tells whether a character's own schedule has a stop where a move put it, and otherwise as the person grabbed it;
 * after an earlier move of the stop only the place counts, as for {@link moveStop}.
 *
 * @param content - the character's stored content
 * @param move - the move
 * @returns `true` when the move is in the content already
 */
export function isMoved(content: CharacterJson, move: StopMove): boolean {
  const schedule = asSchedule(content.values?.schedule);
  const stored = schedule === undefined ? undefined : stopsOf(findPlan(schedule, move.plan)).find((each) => each.id === move.stop);
  if (stored === undefined) return false;
  const there = stopAt((move.through ?? []).length === 0 ? move.before : stored, move);
  return JSON.stringify(stored) === JSON.stringify(there);
}
