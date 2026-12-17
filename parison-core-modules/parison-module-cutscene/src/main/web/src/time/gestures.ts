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
 * What a drag, a stretch or a key in the strip writes. The strip stores no time of day: it changes the order, what a
 * step starts together with, a delay or a length, each with the edits the list and the details use, as one change.
 *
 * @packageDocumentation
 */

import type { SceneStepJson, StepKindJson } from "../api.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { stepOf, stepsIn } from "../edit/place.ts";
import { joined } from "../edit/scene.ts";
import { startOf, Starts } from "../edit/start.ts";
import { changeField, changeProperty, changeStart, moveSteps } from "../edit/steps.ts";
import type { SceneContent } from "../scene/document.ts";
import type { ScenePoint, Timeline } from "../timeline/timeline.ts";

/** The longest a length or a delay set in the strip can be: ten minutes. */
export const MOST_MILLIS = 600_000;

/** The slowest and the fastest pace of a walk, in pixels per second. */
export const PACE = [1, 2_000] as const;

/** A gesture in the strip. */
export type Gesture =
  /** Dropped on a step's end, or with `null` at the beginning of its own place: the order changes, it starts on its own. */
  | { readonly kind: "after"; readonly step: string; readonly target: string | null }
  /** Dropped on a step's start: it starts together with that step, after a delay if one is given. */
  | { readonly kind: "with"; readonly step: string; readonly target: string; readonly delay?: number }
  /** Dragged with Ctrl: the milliseconds between the step it starts from and itself. */
  | { readonly kind: "delay"; readonly step: string; readonly delay: number }
  /** An edge dragged: how long it takes; for a walk its pace, so that place and way stay. */
  | { readonly kind: "length"; readonly step: string; readonly millis: number };

/** A place a step can be moved to by keyboard, one of {@link slotsOf}. */
export interface Slot {
  /** Behind a step, or together with it. */
  readonly kind: "after" | "with";
  /** The step; `null` with `after` for the beginning of the place. */
  readonly target: string | null;
  /** Whether the step stands there now. */
  readonly here: boolean;
}

/**
 * Keeps a number of milliseconds between none and the most.
 *
 * @param millis - the milliseconds
 * @returns them, whole
 */
function bounded(millis: number): number {
  return Math.round(Math.min(MOST_MILLIS, Math.max(0, millis)));
}

/**
 * Measures a way.
 *
 * @param route - its points in pixels
 * @returns its length in pixels
 */
export function routeLength(route: readonly ScenePoint[]): number {
  let length = 0;
  for (let index = 1; index < route.length; index += 1) {
    const [from, to] = [route[index - 1] as ScenePoint, route[index] as ScenePoint];
    length += Math.hypot(to.x - from.x, to.y - from.y);
  }
  return length;
}

/**
 * Tells how a step's length is set in the strip.
 *
 * @param step - the step
 * @param kinds - the kinds by type
 * @param timeline - when everything happens, for the way of a walk
 * @returns `length` for its own length, a field of its data, `pace` with the length of its way in pixels, or `null`
 *   where it has no edge: it waits for the player, takes no time, or nobody knows its way yet
 */
export function stretchOf(
  step: SceneStepJson,
  kinds: ReadonlyMap<string, StepKindJson>,
  timeline: Timeline | null,
): { readonly by: "length" } | { readonly by: "field"; readonly field: string } | { readonly by: "pace"; readonly pixels: number } | null {
  const length = kinds.get(step.step?.$payload ?? "")?.length;
  if (length === undefined) return null;
  if (length.kind === "millis" || length.kind === "unknown") return { by: "length" };
  const field = length.fields?.[0];
  if (length.kind === "field" && field !== undefined) return { by: "field", field };
  if (length.kind !== "way") return null;
  const pixels = routeLength(timeline?.steps[step.id]?.route ?? []);
  return pixels > 0 ? { by: "pace", pixels } : null;
}

/**
 * Turns a gesture into the edit it means.
 *
 * @param scene - the scene as it is now
 * @param gesture - the gesture
 * @param kinds - the kinds by type
 * @param timeline - when everything happens, for the way of a walk; `null` while nobody worked it out
 * @returns the edit, one change of the document; `null` where the gesture means nothing, such as stretching a line
 */
export function gestureEdit(scene: SceneContent, gesture: Gesture, kinds: ReadonlyMap<string, StepKindJson>, timeline: Timeline | null): SceneEdit | null {
  const step = stepOf(scene.steps, gesture.step);
  if (step === undefined) return null;
  switch (gesture.kind) {
    case "after": {
      const target = gesture.target === null ? null : stepOf(scene.steps, gesture.target);
      if (target === undefined || target === step) return null;
      const spot = target === null ? { in: step.in, after: null } : { in: target.in, after: target.id };
      return joined([changeStart(step.id, null), moveSteps([step.id], spot)]);
    }
    case "with": {
      const target = stepOf(scene.steps, gesture.target);
      if (target === undefined || target === step) return null;
      const start = { with: target.id, ...(gesture.delay === undefined ? {} : { delay: bounded(gesture.delay) }) };
      if (new Starts(scene.steps).holds(step, target.id)) return changeStart(step.id, start);
      return { ...joined([moveSteps([step.id], { in: target.in, after: target.id }), changeStart(step.id, start)]), name: "together" };
    }
    case "delay": {
      const start = startOf(step);
      const siblings = stepsIn(scene.steps, step.in);
      const above = siblings[siblings.indexOf(step) - 1];
      if (start === null && above === undefined) return null;
      const anchor = start?.with === undefined ? { after: start?.after ?? above?.id } : { with: start.with };
      return changeStart(step.id, { ...anchor, delay: bounded(gesture.delay) });
    }
    case "length": {
      const how = stretchOf(step, kinds, timeline);
      const millis = bounded(gesture.millis);
      if (how === null) return null;
      if (how.by === "length") return changeProperty(step.id, "length", millis);
      if (how.by === "field") return changeField(step.id, how.field, millis);
      const pace = Math.round((how.pixels / Math.max(millis, 1)) * 10_000) / 10;
      return changeField(step.id, "pace", Math.min(PACE[1], Math.max(PACE[0], pace)));
    }
  }
}

/**
 * Lists the places a step can be moved to by keyboard: the beginning of its place, then together with and behind each
 * other step there, in order.
 *
 * @param scene - the scene
 * @param id - the step
 * @returns the slots; empty for a step that is not there
 */
export function slotsOf(scene: SceneContent, id: string): readonly Slot[] {
  const step = stepOf(scene.steps, id);
  if (step === undefined) return [];
  const siblings = stepsIn(scene.steps, step.in);
  const start = startOf(step);
  const above = siblings[siblings.indexOf(step) - 1]?.id ?? null;
  const slots: Slot[] = [{ kind: "after", target: null, here: above === null }];
  for (const other of siblings) {
    if (other === step) continue;
    slots.push({ kind: "with", target: other.id, here: start?.with === other.id });
    slots.push({ kind: "after", target: other.id, here: start?.with === undefined && above === other.id });
  }
  return slots;
}
