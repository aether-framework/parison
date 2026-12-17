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
 * The flash limit over the whole timeline, as the server's check measures it.
 *
 * @remarks
 * More than three flashes in any one second can cause seizures, whether one step flashes them or two steps one right
 * after the other. A flash is two changes of brightness; the changes of a step are spread evenly over its length (all
 * at its start when it takes no time), and every second of a stretch counts whatever falls into it. The problems list
 * finds the steps that go over with {@link overLimit}; the stage shows each flash only as often as {@link calmed}
 * allows, which also keeps the pulses it draws at most three in any second.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { isObject } from "../scene/document.ts";
import type { Timeline } from "./timeline.ts";

/** The type of a flash step. */
const FLASH = "core.cutscene:flash";

/** The most changes of brightness in a second: three flashes. */
const MOST_CHANGES = 6;

/** The second the changes are counted in, in milliseconds. */
const WINDOW = 1_000;

/** How often a flash may flash at most, as its field allows. */
const MOST_TIMES = 20;

/** What lies below counting. */
const EPSILON = 1e-9;

/** A flash step placed on the timeline. */
export interface FlashBurst {
  /** The step's id. */
  readonly step: string;
  /** The stretch it lies in; flashes in different stretches are never counted together. */
  readonly stretch: number;
  /** When it starts in its stretch, in milliseconds. */
  readonly from: number;
  /** How long it takes, in milliseconds; 0 for a moment. */
  readonly length: number;
  /** How often it flashes. */
  readonly times: number;
}

/**
 * Returns how many changes of a burst fall into the second from a start.
 *
 * @param burst - the burst
 * @param start - where the second starts
 * @returns the changes, spread evenly over its length
 */
function within(burst: FlashBurst, start: number): number {
  const close = start + WINDOW;
  const changes = 2 * burst.times;
  if (burst.length <= 0) return burst.from >= start && burst.from <= close ? changes : 0;
  const overlap = Math.min(burst.from + burst.length, close) - Math.max(burst.from, start);
  return overlap <= 0 ? 0 : (changes * overlap) / burst.length;
}

/**
 * Returns the seconds to look at: the count changes only where a second's edge meets a burst's edge.
 *
 * @param bursts - the bursts of one stretch
 * @returns the starts of the seconds
 */
function startsOf(bursts: readonly FlashBurst[]): readonly number[] {
  return bursts.flatMap((each) => [each.from, each.from + each.length, each.from - WINDOW, each.from + each.length - WINDOW]);
}

/**
 * Groups bursts by their stretch.
 *
 * @param bursts - the bursts
 * @returns the bursts of each stretch
 */
function byStretch(bursts: readonly FlashBurst[]): readonly (readonly FlashBurst[])[] {
  const groups = new Map<number, FlashBurst[]>();
  for (const each of bursts) groups.set(each.stretch, [...(groups.get(each.stretch) ?? []), each]);
  return [...groups.values()];
}

/**
 * Finds the steps that flash too often, alone or together with what runs right before, after or beside them.
 *
 * @param bursts - the flashes on the timeline
 * @returns the ids of the steps that lie in a second of more than three flashes
 */
export function overLimit(bursts: readonly FlashBurst[]): ReadonlySet<string> {
  const over = new Set<string>();
  for (const group of byStretch(bursts)) {
    for (const start of startsOf(group)) {
      const parts = group.filter((each) => within(each, start) > EPSILON);
      if (parts.reduce((sum, each) => sum + within(each, start), 0) > MOST_CHANGES + EPSILON) for (const each of parts) over.add(each.step);
    }
  }
  return over;
}

/**
 * Tells whether no second holds more than three flashes.
 *
 * @param bursts - the flashes on the timeline
 * @returns whether every second keeps the limit
 */
export function windowHolds(bursts: readonly FlashBurst[]): boolean {
  return overLimit(bursts).size === 0;
}

/**
 * Tells whether the pulses the stage draws keep the limit: a flash lights up and goes out once in each equal part of
 * its length, brightest in the middle, and no four of those middles may lie within one second.
 *
 * @param bursts - the flashes on the timeline
 * @returns whether no second holds four pulses
 */
export function peaksFit(bursts: readonly FlashBurst[]): boolean {
  for (const group of byStretch(bursts)) {
    const peaks = group.flatMap((each) => Array.from({ length: Math.max(0, each.times) }, (_, index) => each.from + ((index + 0.5) * each.length) / each.times)).sort((one, other) => one - other);
    for (let index = 3; index < peaks.length; index += 1) if ((peaks[index] as number) - (peaks[index - 3] as number) < WINDOW - 1e-6) return false;
  }
  return true;
}

/**
 * Returns how often a flash may flash while the others keep theirs, so that no second goes over the limit.
 *
 * @param bursts - the flashes on the timeline
 * @param step - the flash's step
 * @returns the times, 0 when even one flash would go over beside the others
 */
export function mostTimes(bursts: readonly FlashBurst[], step: string): number {
  const others = bursts.filter((each) => each.step !== step);
  const self = bursts.find((each) => each.step === step);
  if (self === undefined) return 0;
  for (let times = MOST_TIMES; times > 0; times -= 1) {
    const trial = [...others, { ...self, times }];
    if (windowHolds(trial)) return times;
  }
  return 0;
}

/**
 * Works out how often each flash may be shown: in order of time, each keeps as many of its stored times as fit beside
 * the ones before it, by the check's measure and by the pulses drawn. A flash that is already within the limit with
 * everything around it keeps all its times.
 *
 * @param bursts - the flashes on the timeline
 * @returns the times to show, by step id; 0 for a flash that does not fit at all
 */
export function calmed(bursts: readonly FlashBurst[]): ReadonlyMap<string, number> {
  const shown = new Map<string, number>();
  const placed: FlashBurst[] = [];
  const ordered = [...bursts].sort((one, other) => one.stretch - other.stretch || one.from - other.from);
  for (const each of ordered) {
    let times = Math.max(0, Math.min(MOST_TIMES, each.times));
    while (times > 0 && !(windowHolds([...placed, { ...each, times }]) && peaksFit([...placed, { ...each, times }]))) times -= 1;
    shown.set(each.step, times);
    if (times > 0) placed.push({ ...each, times });
  }
  return shown;
}

/**
 * Places the flash steps that the timeline knows the time of: those reached on the way the timeline follows, with a
 * known start and length.
 *
 * @param timeline - the timeline
 * @param steps - the scene's steps, for what each flash stores
 * @param counts - which flashes count, by their data
 * @param times - how often a flash flashes, by its data
 * @returns the bursts, in the timeline's order
 */
export function burstsOf(
  timeline: Timeline,
  steps: readonly SceneStepJson[],
  counts: (data: Record<string, unknown>) => boolean,
  times: (data: Record<string, unknown>) => number,
): readonly FlashBurst[] {
  const byId = new Map(steps.filter(isObject).map((step) => [step.id, step]));
  const bursts: FlashBurst[] = [];
  for (const id of timeline.order) {
    const step = byId.get(id);
    const timed = timeline.steps[id];
    if (step?.step?.$payload !== FLASH || timed?.reached !== true || !timed.from.known || !timed.length.known) continue;
    const data = isObject(step.step.data) ? step.step.data : {};
    if (counts(data)) bursts.push({ step: id, stretch: timed.from.stretch, from: timed.from.millis, length: Math.max(0, timed.length.millis), times: times(data) });
  }
  return bursts;
}
