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
 * Where steps lie in a scene, read from the stored list.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { isObject } from "../scene/document.ts";
import { waysOf } from "../scene/outline.ts";
import { MOST_DEPTH } from "./edit.ts";
import type { Inside, Refusal, Spot } from "./edit.ts";
import { without } from "./without.ts";

/**
 * Finds a step.
 *
 * @param steps - the stored steps
 * @param id - its id
 * @returns the step, or `undefined`
 */
export function stepOf(steps: readonly SceneStepJson[], id: string): SceneStepJson | undefined {
  return steps.find((step) => isObject(step) && step.id === id);
}

/**
 * Tells whether two steps or spots lie in the same place.
 *
 * @param left - where the one lies
 * @param right - where the other lies
 * @returns whether it is the same way through the same step, or the scene itself for both
 */
export function samePlace(left: Inside | undefined, right: Inside | undefined): boolean {
  return left?.step === right?.step && left?.outcome === right?.outcome;
}

/**
 * Returns the steps that lie directly in a place, in order.
 *
 * @param steps - the stored steps
 * @param place - the place; `undefined` for the scene itself
 * @returns the steps
 */
export function stepsIn(steps: readonly SceneStepJson[], place: Inside | undefined): readonly SceneStepJson[] {
  return steps.filter((step) => isObject(step) && samePlace(step.in, place));
}

/**
 * Returns steps with everything that lies in them.
 *
 * @param steps - the stored steps
 * @param ids - the steps
 * @returns the ids of all of them
 */
export function withInner(steps: readonly SceneStepJson[], ids: Iterable<string>): ReadonlySet<string> {
  const all = new Set(ids);
  const inner = new Map<string, string[]>();
  for (const step of steps) {
    if (!isObject(step) || !isObject(step.in)) continue;
    const list = inner.get(step.in.step);
    if (list === undefined) inner.set(step.in.step, [step.id]);
    else list.push(step.id);
  }
  // A set that grows while it is walked hands out what was added, each id once.
  for (const id of all) for (const each of inner.get(id) ?? []) all.add(each);
  return all;
}

/**
 * Returns the outermost of some steps: those that lie in none of the others.
 *
 * @param steps - the stored steps
 * @param ids - the steps
 * @returns the outermost ones, in stored order
 */
export function outermost(steps: readonly SceneStepJson[], ids: readonly string[]): readonly SceneStepJson[] {
  const chosen = new Set(ids);
  const inner = withInner(steps, chosen);
  const byId = new Map(steps.filter(isObject).map((step) => [(step as unknown as SceneStepJson).id, step as unknown as SceneStepJson]));
  const held = (step: SceneStepJson): boolean => {
    const seen = new Set<string>([step.id]);
    for (let at = step.in; isObject(at); at = byId.get(at.step)?.in) {
      if (chosen.has(at.step) && !seen.has(at.step)) return true;
      if (seen.has(at.step) || !inner.has(at.step)) return false;
      seen.add(at.step);
    }
    return false;
  };
  return steps.filter((step) => isObject(step) && chosen.has(step.id) && !held(step));
}

/**
 * Returns how many steps lie around a place.
 *
 * @param steps - the stored steps
 * @param place - the place
 * @returns the number, 0 for the scene itself
 */
export function depthOf(steps: readonly SceneStepJson[], place: Inside | undefined): number {
  const seen = new Set<string>();
  for (let at = place; isObject(at) && !seen.has(at.step); at = stepOf(steps, at.step)?.in) seen.add(at.step);
  return seen.size;
}

/**
 * Returns how many levels lie below some steps.
 *
 * @param steps - the stored steps
 * @param ids - the outermost steps
 * @returns the number, 0 when nothing lies in them
 */
export function heightOf(steps: readonly SceneStepJson[], ids: readonly string[]): number {
  let height = 0;
  const seen = new Set(ids);
  for (let level = new Set(ids); ; height += 1) {
    const next = new Set(steps.filter((step) => isObject(step) && isObject(step.in) && level.has(step.in.step) && !seen.has(step.id)).map((step) => step.id));
    if (next.size === 0) return height;
    for (const id of next) seen.add(id);
    level = next;
  }
}

/**
 * Tells whether a place is no longer there: its step, or the way through it, such as an answer somebody deleted.
 *
 * @param steps - the steps
 * @param place - the place; absent for the scene itself
 * @returns whether it is gone; the ways of a step only its module knows count as there
 */
export function isGone(steps: readonly SceneStepJson[], place: Inside | undefined): boolean {
  if (place === undefined) return false;
  const holder = stepOf(steps, place.step);
  return holder === undefined || waysOf(holder)?.includes(place.outcome) === false;
}

/**
 * Tells whether steps can lie in a place.
 *
 * @param steps - the stored steps
 * @param place - the place
 * @param height - how many levels lie below the steps that come there
 * @returns why not, or `null`
 */
export function refusedAt(steps: readonly SceneStepJson[], place: Inside | undefined, height: number): Refusal | null {
  if (isGone(steps, place)) return "gone";
  return depthOf(steps, place) + height > MOST_DEPTH ? "too-deep" : null;
}

/**
 * Puts steps into the stored list so that they come right after the spot's neighbor, behind everything that lies in it.
 * No other step changes.
 *
 * @param steps - the stored steps, without the ones put in
 * @param spot - the spot; when its neighbor is gone, the steps come last in the place
 * @param added - the steps, the outermost ones already naming the place
 * @returns the new list
 */
export function putAt(steps: readonly SceneStepJson[], spot: Spot, added: readonly SceneStepJson[]): readonly SceneStepJson[] {
  const siblings = stepsIn(steps, spot.in);
  const known = spot.after === undefined ? siblings.length - 1 : spot.after === null ? -1 : siblings.findIndex((step) => step.id === spot.after);
  const before = spot.after !== null && known === -1 ? siblings.length - 1 : known;
  const previous = siblings[before];
  const next = siblings[before + 1];
  let index = next === undefined ? steps.length : steps.indexOf(next);
  if (previous !== undefined) {
    const held = withInner(steps, [previous.id]);
    index = Math.min(index, steps.findLastIndex((step) => isObject(step) && held.has(step.id)) + 1);
  } else if (next === undefined && spot.in !== undefined) {
    const holder = spot.in.step;
    const held = withInner(steps, [holder]);
    index = steps.findLastIndex((step) => isObject(step) && held.has(step.id)) + 1;
  }
  return [...steps.slice(0, index), ...added, ...steps.slice(index)];
}

/**
 * Returns a step with another place.
 *
 * @param step - the step
 * @param place - the place; `undefined` for the scene itself
 * @returns the same step when it lies there already
 */
export function placed(step: SceneStepJson, place: Inside | undefined): SceneStepJson {
  if (samePlace(step.in, place)) return step;
  const rest = without(step, "in");
  return (place === undefined ? rest : { ...rest, in: { step: place.step, outcome: place.outcome } }) as unknown as SceneStepJson;
}
