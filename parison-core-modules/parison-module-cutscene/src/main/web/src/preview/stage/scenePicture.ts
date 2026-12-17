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
 * What the stage shows at a moment of the preview: who stands where, where the camera looks, and whether it is a memory.
 *
 * @remarks
 * Pure: the same timeline, picture and wishes always give the same answer, so playing, jumping and scrubbing show the
 * same stage. Between two moments the timeline knows, the people walk their route and the camera moves at an even
 * pace. With less motion the camera cuts to where a move ends and walkers stand on the corners of their route.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../../api.ts";
import { stepOf } from "../../edit/place.ts";
import { isObject } from "../../scene/document.ts";
import { applied } from "../../timeline/timeline.ts";
import type { SceneMoment, ScenePoint, Timeline } from "../../timeline/timeline.ts";
import type { Picture } from "../clock/clock.ts";

/** The type of a memory step. */
export const MEMORY = "core.cutscene:memory";

/** The type of a shaking step. */
export const SHAKE = "core.cutscene:shake";

/** How far the picture moves at the strongest shaking, in map pixels. */
const SHAKE_REACH = 6;

/** What the person asked for about motion. */
export interface Motion {
  /** Whether the person asked for less motion. */
  readonly reduced: boolean;
  /** Whether camera moves play even so: an author has to see their own pan. */
  readonly cameraMoves: boolean;
}

/** Somebody on the stage. */
export interface StagePerson {
  /** The id in the cast. */
  readonly id: string;
  /** Where their feet stand, in the map's pixels. */
  readonly at: ScenePoint;
  /** The way they face, as the character's figure names it; absent when nothing turned them. */
  readonly facing?: string;
  /** Their look, or absent for the usual one. */
  readonly look?: string;
  /** Since when they walk, in milliseconds, or `null` while they stand. */
  readonly walking: number | null;
  /** Whether only the last place known is shown, because a step nobody can tell the effect of came before. */
  readonly unsure: boolean;
}

/** Where the camera looks. */
export interface StageCamera {
  /** The middle of the picture, in the map's pixels. */
  readonly at: ScenePoint;
  /** How close, 1 for the usual size. */
  readonly zoom: number;
}

/** What the stage shows at a moment. */
export interface StagePicture {
  /** The id of the map's document, or `null` while the scene shows none: then only the words are to be seen. */
  readonly map: string | null;
  /** Who stands on that map, in the order of the cast as the timeline keeps it. */
  readonly people: readonly StagePerson[];
  /** Where the camera looks, or `null` while it stays with the player or nobody knows. */
  readonly camera: StageCamera | null;
  /**
   * Where the camera looks when its moves are shown as cuts: where a running move ends, else the same as `camera`.
   * The stage picks it once the person asked for less motion and did not turn camera moves on there.
   */
  readonly cut: StageCamera | null;
  /** How far the picture is shaken, or `null`; never with less motion. */
  readonly shake: ScenePoint | null;
  /** Which variant of the map is to be seen, by dimension. */
  readonly variant: Readonly<Record<string, string>>;
  /** The memory the moment lies in, or `null`. */
  readonly memory: SceneStepJson | null;
}

/** What was worked out once for a timeline. */
interface Worked {
  /** The moment before each step. */
  readonly before: ReadonlyMap<string, SceneMoment>;
  /** The moment after each step, where a later one says it. */
  readonly after: ReadonlyMap<string, SceneMoment>;
}

/** What was worked out, by timeline. */
const WORKED = new WeakMap<Timeline, Worked>();

/**
 * Works out the moments before and after each step of a timeline, once.
 *
 * @param timeline - the timeline
 * @returns them
 */
function worked(timeline: Timeline): Worked {
  const known = WORKED.get(timeline);
  if (known !== undefined) return known;
  const before = new Map<string, SceneMoment>();
  const after = new Map<string, SceneMoment>();
  for (const id of timeline.order) {
    const change = timeline.steps[id]?.before;
    if (change === undefined) continue;
    const moment = applied(change.since === undefined ? timeline.start : (before.get(change.since) ?? timeline.start), change);
    before.set(id, moment);
    if (change.since !== undefined && !after.has(change.since)) after.set(change.since, moment);
  }
  const last = timeline.after.since;
  if (last !== undefined && !after.has(last)) after.set(last, applied(before.get(last) ?? timeline.start, timeline.after));
  const found = { before, after };
  WORKED.set(timeline, found);
  return found;
}

/**
 * Returns the world just after a step, as far as a later step or the end of the scene says it.
 *
 * @param timeline - the timeline
 * @param step - the step's id
 * @returns the moment, or `undefined` when nothing says it
 */
export function momentAfter(timeline: Timeline, step: string): SceneMoment | undefined {
  return worked(timeline).after.get(step);
}

/**
 * Finds who walks a route that ends where it began: the one person who stands at its start before and after.
 *
 * @param route - the step's route, if any
 * @param from - the world before the step
 * @param to - the world after the step
 * @param places - the people on the stage
 * @returns the walker, or nobody when the route goes nowhere or more than one person stands there
 */
function roundTrip(route: readonly ScenePoint[] | undefined, from: SceneMoment, to: SceneMoment, places: ReadonlyMap<string, StagePerson>): readonly string[] {
  const start = route?.[0];
  if (route === undefined || start === undefined || route.every((point) => same(point, start))) return [];
  const there = [...places.keys()].filter((id) => {
    const [was, will] = [from.people[id]?.at, to.people[id]?.at];
    return was !== undefined && will !== undefined && same(was, start) && same(will, start);
  });
  return there.length === 1 ? there : [];
}

/**
 * Tells whether two points are the same.
 *
 * @param left - the one
 * @param right - the other
 * @returns whether they are
 */
function same(left: ScenePoint, right: ScenePoint): boolean {
  return left.x === right.x && left.y === right.y;
}

/**
 * Finds the point a share of the way along a route, at an even pace.
 *
 * @param route - the corners of the route, at least one
 * @param share - from 0 at the start to 1 at the end
 * @param corners - whether to stay on the last corner passed instead of between two
 * @returns the point, and the direction of the piece of the route it lies on
 */
export function alongRoute(route: readonly ScenePoint[], share: number, corners: boolean): { readonly at: ScenePoint; readonly dx: number; readonly dy: number } {
  const lengths = route.slice(1).map((point, index) => Math.hypot(point.x - (route[index]?.x ?? 0), point.y - (route[index]?.y ?? 0)));
  const total = lengths.reduce((sum, length) => sum + length, 0);
  let left = Math.min(1, Math.max(0, share)) * total;
  for (const [index, length] of lengths.entries()) {
    const from = route[index] as ScenePoint;
    const to = route[index + 1] as ScenePoint;
    if (left < length || index === lengths.length - 1) {
      const part = length === 0 ? 1 : Math.min(1, left / length);
      const at = corners ? (part >= 1 ? to : from) : { x: from.x + (to.x - from.x) * part, y: from.y + (to.y - from.y) * part };
      return { at, dx: to.x - from.x, dy: to.y - from.y };
    }
    left -= length;
  }
  const only = route.at(-1) ?? { x: 0, y: 0 };
  return { at: only, dx: 0, dy: 0 };
}

/**
 * Names the way somebody walking in a direction faces, as figures name it.
 *
 * @param dx - the step across
 * @param dy - the step down
 * @returns the way, or `undefined` for no step
 */
export function facingOf(dx: number, dy: number): string | undefined {
  if (dx === 0 && dy === 0) return undefined;
  if (Math.abs(dx) > Math.abs(dy)) return dx > 0 ? "EAST" : "WEST";
  return dy > 0 ? "SOUTH" : "NORTH";
}

/**
 * Finds the memory a step lies in.
 *
 * @param steps - the scene's steps
 * @param id - the step
 * @returns the memory step, or `null`
 */
export function memoryAround(steps: readonly SceneStepJson[], id: string | null): SceneStepJson | null {
  const seen = new Set<string>();
  for (let step = id === null ? undefined : stepOf(steps, id); step !== undefined && !seen.has(step.id); ) {
    seen.add(step.id);
    if (step.step?.$payload === MEMORY) return step;
    step = step.in === undefined ? undefined : stepOf(steps, step.in.step);
  }
  return null;
}

/**
 * Works out what the stage shows at a picture of the preview.
 *
 * @param timeline - the timeline the picture belongs to
 * @param picture - the picture at the playhead
 * @param steps - the scene's steps, for what a step's data says
 * @param motion - what the person asked for about motion
 * @param at - the step at the playhead, for the memory it lies in, when nothing runs
 * @returns what the stage shows
 */
export function stagePicture(timeline: Timeline, picture: Picture, steps: readonly SceneStepJson[], motion: Motion, at: string | null): StagePicture {
  const { moment, running } = picture;
  const map = moment.map ?? null;
  const unsure = moment.unsure.includes("map");
  const places = new Map<string, StagePerson>();
  for (const [id, person] of Object.entries(moment.people)) {
    if ((person.where !== "here" && person.where !== "unknown") || person.at === undefined || (person.map ?? map) !== map) continue;
    places.set(id, { id, at: person.at, ...(person.facing === undefined ? {} : { facing: person.facing }), ...(person.look === undefined ? {} : { look: person.look }), walking: null, unsure: unsure || person.where === "unknown" });
  }
  let camera: StageCamera | null = moment.camera.at === undefined ? null : { at: moment.camera.at, zoom: moment.camera.zoom };
  let cut = camera;
  let shake: ScenePoint | null = null;
  const { before, after } = worked(timeline);
  for (const run of running) {
    const from = before.get(run.step);
    const to = after.get(run.step);
    const step = timeline.steps[run.step];
    if (from === undefined || to === undefined || step === undefined) continue;
    const share = run.length === null || run.length <= 0 ? 1 : run.ms / run.length;
    const moved = Object.keys(to.people).filter((id) => {
      const [was, will] = [from.people[id]?.at, to.people[id]?.at];
      return places.has(id) && was !== undefined && will !== undefined && !same(was, will);
    });
    const movers = moved.length > 0 ? moved : roundTrip(step.route, from, to, places);
    for (const id of movers) {
      const was = from.people[id]?.at as ScenePoint;
      const will = to.people[id]?.at as ScenePoint;
      const route = movers.length === 1 && step.route !== undefined && step.route.length > 1 ? step.route : [was, will];
      const done = share >= 1;
      const walk = alongRoute(route, share, motion.reduced);
      const facing = facingOf(walk.dx, walk.dy) ?? to.people[id]?.facing;
      const person = places.get(id) as StagePerson;
      places.set(id, { ...person, at: done ? will : walk.at, ...(facing === undefined ? {} : { facing }), walking: done || motion.reduced ? null : run.ms });
    }
    const [was, will] = [from.camera, to.camera];
    if (was.at !== undefined && will.at !== undefined && (!same(was.at, will.at) || was.zoom !== will.zoom)) {
      const glide = !motion.reduced || motion.cameraMoves;
      const part = glide ? Math.min(1, Math.max(0, share)) : 1;
      camera = { at: { x: was.at.x + (will.at.x - was.at.x) * part, y: was.at.y + (will.at.y - was.at.y) * part }, zoom: was.zoom + (will.zoom - was.zoom) * part };
      cut = { at: will.at, zoom: will.zoom };
    }
    const own = stepOf(steps, run.step);
    if (!motion.reduced && own?.step?.$payload === SHAKE && share < 1) {
      const data = isObject(own.step.data) ? own.step.data : {};
      const strength = typeof data.strength === "number" ? Math.min(1, Math.max(0, data.strength)) : 0.5;
      shake = { x: Math.round(Math.sin(run.ms / 31) * strength * SHAKE_REACH), y: Math.round(Math.cos(run.ms / 23) * strength * SHAKE_REACH) };
    }
  }
  return { map, people: [...places.values()], camera, cut, shake, variant: moment.variant, memory: memoryAround(steps, running.at(-1)?.step ?? at) };
}
