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
 * Moving the clock of the preview by the person's hand: jumping to a time, stepping by step, skipping like a player.
 *
 * @packageDocumentation
 */

import { compare, held } from "./clock.ts";
import type { Position, Track } from "./clock.ts";

/**
 * Counts the milliseconds of a position from the start, all legs played one after another.
 *
 * @param track - the track
 * @param position - the position
 * @returns the milliseconds, for a strip or a slider
 */
export function timeOf(track: Track, position: Position): number {
  const now = held(track, position);
  return (track.legs[now.leg]?.start ?? 0) + now.millis;
}

/**
 * Finds the position of milliseconds from the start. A time where one leg ends and the next begins is the end of the
 * first, where the scene waits.
 *
 * @param track - the track
 * @param time - the milliseconds
 * @returns the position, held to the track
 */
export function positionAt(track: Track, time: number): Position {
  const leg = track.legs.findIndex((each) => each.start + each.length >= time);
  if (leg === -1) return held(track, { leg: track.legs.length - 1, millis: Number.MAX_SAFE_INTEGER });
  return held(track, { leg, millis: time - (track.legs[leg]?.start ?? 0) });
}

/**
 * Finds the next mark to step forward to.
 *
 * @param track - the track
 * @param position - where the scene stands
 * @returns the first mark after it, or `null` at the last
 */
export function nextMark(track: Track, position: Position): Position | null {
  return track.marks.find((mark) => compare(mark, position) > 0) ?? null;
}

/**
 * Finds the mark to step back to.
 *
 * @param track - the track
 * @param position - where the scene stands
 * @returns the last mark before it, or `null` at the first
 */
export function previousMark(track: Track, position: Position): Position | null {
  return track.marks.findLast((mark) => compare(mark, position) < 0) ?? null;
}

/**
 * Finds where skipping like a player leads: to the next choice, where it waits, or else to the end.
 *
 * @param track - the track
 * @param position - where the scene stands
 * @param isChoice - tells whether a step is a choice
 * @returns the end of the leg that waits at the next choice, or of the last leg; the position itself while it waits at a choice
 */
export function skipTarget(track: Track, position: Position, isChoice: (step: string) => boolean): Position {
  const now = held(track, position);
  const leg = track.legs.findIndex((each, index) => index >= now.leg && (each.stop.kind === "end" || isChoice(each.stop.step)));
  const at = leg === -1 ? track.legs.length - 1 : leg;
  return { leg: at, millis: track.legs[at]?.length ?? 0 };
}
