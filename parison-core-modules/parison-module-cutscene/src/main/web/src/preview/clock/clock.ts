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
 * The clock of the preview: where a scene stands, how it goes on, and what is to be seen there.
 *
 * @remarks
 * Everything here is worked out from a {@link Timeline} alone, so playing, jumping and stepping back ask nobody, also
 * offline. A scene is played in **legs**, one per stretch on the ways taken; each leg ends in a wait for the player,
 * or with the scene. A {@link Position} is a leg and the milliseconds in it, so the end of a leg, where the scene
 * waits, is a moment of its own, apart from the beginning of the next.
 *
 * The picture at a position depends on nothing but the timeline and the position: it is the same played, scrubbed or
 * jumped to. The picture and sound of the preview read {@link pictureAt}; nothing here guesses a time the server did
 * not know. Where knowing ends inside a leg, the leg ends there and says why.
 *
 * @packageDocumentation
 */

import type { Playhead } from "../../here/here.ts";
import { applied } from "../../timeline/timeline.ts";
import type { SceneMoment, SceneTime, TimedStep, Timeline, Unknown } from "../../timeline/timeline.ts";

/** How a leg ends. */
export type Stop =
  /** The scene waits for the player at a step, such as a line or a choice, until the person goes on. */
  | { readonly kind: "wait"; readonly step: string }
  /** The scene is over, or nothing more of it is known. */
  | { readonly kind: "end" };

/** One stretch on the ways taken, as it is played. */
export interface Leg {
  /** The stretch, an index of {@link Timeline.stretches}. */
  readonly stretch: number;
  /** Milliseconds of all legs before it, played one after another. */
  readonly start: number;
  /** How long it is played; where knowing ends inside it, up to there. */
  readonly length: number;
  /** How it ends. */
  readonly stop: Stop;
  /** Why not everything in it is known, with the first step it depends on; absent when everything is. */
  readonly unknown?: Unknown;
}

/** A scene as it is played. */
export interface Track {
  /** The legs in the order they are played; at least one. */
  readonly legs: readonly Leg[];
  /** The milliseconds of all legs together. */
  readonly length: number;
  /** Where stepping forward and back stops, in order: the start, every start of a step, every end of a leg. */
  readonly marks: readonly Position[];
}

/** Where a scene stands. */
export interface Position {
  /** The leg, an index of {@link Track.legs}. */
  readonly leg: number;
  /** Milliseconds since the leg began, from 0 to its length. */
  readonly millis: number;
}

/** A step that is to be seen at a moment. */
export interface RunningStep {
  /** The id of the step. */
  readonly step: string;
  /** Milliseconds since it began, at most its length. */
  readonly ms: number;
  /** How long it takes; `null` where it waits for the player or nobody knows. */
  readonly length: number | null;
}

/** What is to be seen and heard at a moment. */
export interface Picture {
  /** The world just before the latest step that began, or after the scene once it is over. */
  readonly moment: SceneMoment;
  /**
   * The steps under way, in the order of the scene, and those that ended after the latest step began: their last
   * milliseconds are not in {@link Picture.moment} yet. Apply what they show on top of it, in this order.
   */
  readonly running: readonly RunningStep[];
  /** Why the scene is not known from here on; absent while it is. */
  readonly unknown?: Unknown;
  /** Whether the scene is over and its end is known. */
  readonly over: boolean;
}

/** What has been worked out once for a timeline. */
interface Worked {
  /** Its track. */
  readonly track: Track;
  /** The moment before each step, by id. */
  readonly moments: ReadonlyMap<string, SceneMoment>;
  /** The leg of each played stretch, by stretch. */
  readonly legOf: ReadonlyMap<number, number>;
}

/** What was worked out, by timeline; a new answer of the server is a new object. */
const WORKED = new WeakMap<Timeline, Worked>();

/**
 * Tells whether a time is known and lies in a stretch.
 *
 * @param time - the time
 * @param stretch - the stretch
 * @returns its milliseconds there, or `null`
 */
function inStretch(time: SceneTime, stretch: number): number | null {
  return time.known && time.stretch === stretch ? time.millis : null;
}

/**
 * Finds the first thing nobody knows among the reached steps of a stretch, waits for the player left aside.
 *
 * @param timeline - the timeline
 * @param stretch - the stretch
 * @returns it, or `undefined`
 */
function firstUnknown(timeline: Timeline, stretch: number): Unknown | undefined {
  for (const id of timeline.order) {
    const step = timeline.steps[id];
    if (step === undefined || !step.reached) continue;
    for (const time of [step.from, step.to]) {
      if (!time.known && time.why !== "player" && time.stretch === stretch) return time;
    }
  }
  return undefined;
}

/**
 * Works out the legs, the moments and the marks of a timeline.
 *
 * @param timeline - the timeline
 * @returns them
 */
function work(timeline: Timeline): Worked {
  const played = timeline.stretches.flatMap((stretch, index) => (stretch.taken ? [index] : []));
  if (played.length === 0) played.push(0);
  const legOf = new Map(played.map((stretch, leg) => [stretch, leg]));
  const reached = timeline.order.flatMap((id) => {
    const step = timeline.steps[id];
    return step?.reached === true ? [[id, step] as const] : [];
  });
  const legs: Leg[] = [];
  let start = 0;
  for (const [leg, stretch] of played.entries()) {
    const next = played[leg + 1];
    const opened = next === undefined ? undefined : timeline.stretches[next]?.opened;
    const length = timeline.stretches[stretch]?.length;
    const waiting = length !== undefined && !length.known && length.why === "player" ? timeline.steps[length.step] : undefined;
    const waitsFrom = waiting === undefined ? null : inStretch(waiting.from, stretch);
    const known = reached.flatMap(([, step]) => [inStretch(step.from, stretch), inStretch(step.to, stretch)]).filter((millis) => millis !== null);
    const playable = length?.known === true ? length.millis : (waitsFrom ?? Math.max(0, ...known));
    const unknown = firstUnknown(timeline, stretch) ?? (length !== undefined && !length.known && length.why !== "player" ? length : undefined);
    const stop: Stop = opened === undefined ? { kind: "end" } : { kind: "wait", step: opened.step };
    legs.push({ stretch, start, length: playable, stop, ...(unknown === undefined ? {} : { unknown }) });
    start += playable;
  }
  const moments = new Map<string, SceneMoment>();
  for (const id of timeline.order) {
    const before = timeline.steps[id]?.before;
    if (before === undefined) continue;
    moments.set(id, applied(before.since === undefined ? timeline.start : (moments.get(before.since) ?? timeline.start), before));
  }
  const marks = new Map<string, Position>([["0:0", { leg: 0, millis: 0 }]]);
  for (const [, step] of reached) {
    const leg = step.from.known ? legOf.get(step.from.stretch) : undefined;
    const length = leg === undefined ? undefined : legs[leg]?.length;
    if (leg !== undefined && length !== undefined && step.from.known) marks.set(`${String(leg)}:${String(Math.min(step.from.millis, length))}`, { leg, millis: Math.min(step.from.millis, length) });
  }
  legs.forEach((leg, index) => marks.set(`${String(index)}:${String(leg.length)}`, { leg: index, millis: leg.length }));
  const track: Track = { legs, length: start, marks: [...marks.values()].sort(compare) };
  return { track, moments, legOf };
}

/**
 * Returns what was worked out for a timeline, working it out the first time.
 *
 * @param timeline - the timeline
 * @returns it
 */
function worked(timeline: Timeline): Worked {
  let found = WORKED.get(timeline);
  if (found === undefined) {
    found = work(timeline);
    WORKED.set(timeline, found);
  }
  return found;
}

/**
 * Orders two positions.
 *
 * @param left - the one
 * @param right - the other
 * @returns below 0 when the one comes first, 0 when they are the same
 */
export function compare(left: Position, right: Position): number {
  return left.leg - right.leg || left.millis - right.millis;
}

/**
 * Returns how a timeline is played.
 *
 * @param timeline - the timeline
 * @returns its track, the same object for the same timeline
 */
export function trackOf(timeline: Timeline): Track {
  return worked(timeline).track;
}

/**
 * Holds a position to a track.
 *
 * @param track - the track
 * @param position - the position, maybe outside it
 * @returns the nearest position on it
 */
export function held(track: Track, position: Position): Position {
  const leg = Math.min(Math.max(0, position.leg), track.legs.length - 1);
  return { leg, millis: Math.min(Math.max(0, position.millis), track.legs[leg]?.length ?? 0) };
}

/**
 * Lets time pass. The clock never runs past the end of a leg: there it waits, or the scene ends.
 *
 * @param track - the track
 * @param position - where the scene stands
 * @param ms - how many milliseconds pass
 * @returns where it stands then
 */
export function advance(track: Track, position: Position, ms: number): Position {
  const now = held(track, position);
  return held(track, { leg: now.leg, millis: now.millis + Math.max(0, ms) });
}

/**
 * Tells how the scene stops at a position.
 *
 * @param track - the track
 * @param position - the position
 * @returns how its leg ends when the position is that end, else `null`
 */
export function stopAt(track: Track, position: Position): Stop | null {
  const leg = track.legs[position.leg];
  return leg !== undefined && position.millis >= leg.length ? leg.stop : null;
}

/**
 * Goes on after a wait: to the beginning of the next leg.
 *
 * @param track - the track
 * @param position - where the scene waits
 * @returns the beginning of the next leg, or `null` at the last one
 */
export function goOn(track: Track, position: Position): Position | null {
  return position.leg + 1 < track.legs.length ? { leg: position.leg + 1, millis: 0 } : null;
}

/**
 * Finds the latest reached step that began in a leg up to a moment.
 *
 * @param timeline - the timeline
 * @param position - the position, on the track
 * @returns its id and step, or `undefined` when none began in the leg yet
 */
function latest(timeline: Timeline, position: Position): readonly [string, TimedStep] | undefined {
  const leg = trackOf(timeline).legs[position.leg];
  if (leg === undefined) return undefined;
  for (const id of timeline.order.toReversed()) {
    const step = timeline.steps[id];
    const from = step?.reached === true ? inStretch(step.from, leg.stretch) : null;
    if (step !== undefined && from !== null && from <= position.millis) return [id, step];
  }
  return undefined;
}

/**
 * Says where a position is in words of steps, as {@link Playhead} keeps it for the list and the strip.
 *
 * @param timeline - the timeline
 * @param position - the position
 * @returns the latest step that began, with the milliseconds since; before any, the beginning of the scene, or the
 *   wait that opened the leg
 */
export function playheadOf(timeline: Timeline, position: Position): Playhead {
  const { track } = worked(timeline);
  const now = held(track, position);
  const found = latest(timeline, now);
  if (found !== undefined && found[1].from.known) return { step: found[0], millis: now.millis - found[1].from.millis };
  const before = track.legs[now.leg - 1]?.stop;
  return before?.kind === "wait" ? { step: before.step, millis: 0 } : { step: null, millis: now.millis };
}

/**
 * Finds the position of a playhead.
 *
 * @param timeline - the timeline
 * @param playhead - the playhead
 * @returns the position, held to its leg; `null` for a step that is not played along these ways or not in the timeline
 */
export function positionOf(timeline: Timeline, playhead: Playhead): Position | null {
  const { track, legOf } = worked(timeline);
  if (playhead.step === null) return held(track, { leg: 0, millis: playhead.millis });
  const step = timeline.steps[playhead.step];
  if (step?.reached !== true) return null;
  const leg = step.from.stretch === undefined ? undefined : legOf.get(step.from.stretch);
  if (leg === undefined) return null;
  return held(track, { leg, millis: step.from.known ? step.from.millis + playhead.millis : Number.MAX_SAFE_INTEGER });
}

/**
 * Returns what is to be seen and heard at a position.
 *
 * @param timeline - the timeline
 * @param position - the position
 * @returns the picture; the same for the same timeline and position, however the clock got there
 */
export function pictureAt(timeline: Timeline, position: Position): Picture {
  const { track, moments } = worked(timeline);
  const now = held(track, position);
  const leg = track.legs[now.leg];
  const found = latest(timeline, now);
  const atEnd = leg !== undefined && now.millis >= leg.length;
  const unknown = atEnd ? leg.unknown : undefined;
  const over = atEnd && leg.stop.kind === "end" && unknown === undefined;
  const opened = track.legs[now.leg - 1]?.stop;
  const base = found === undefined ? (opened?.kind === "wait" ? moments.get(opened.step) : undefined) : moments.get(found[0]);
  const since = found !== undefined && found[1].from.known ? found[1].from.millis : 0;
  const after = timeline.after.since === undefined ? undefined : moments.get(timeline.after.since);
  const moment = over ? applied(after ?? timeline.start, timeline.after) : (base ?? timeline.start);
  const running: RunningStep[] = [];
  if (!over && leg !== undefined) {
    for (const id of timeline.order) {
      const step = timeline.steps[id];
      const from = step?.reached === true ? inStretch(step.from, leg.stretch) : null;
      if (step === undefined || from === null || from > now.millis) continue;
      const to = inStretch(step.to, leg.stretch);
      if (to !== null && to < since) continue;
      const length = step.length.known ? step.length.millis : null;
      running.push({ step: id, ms: Math.min(now.millis - from, length ?? Number.MAX_SAFE_INTEGER), length });
    }
  }
  return { moment, running, ...(unknown === undefined ? {} : { unknown }), over };
}
