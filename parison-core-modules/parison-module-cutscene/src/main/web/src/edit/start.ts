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
 * Which steps start together, and what becomes of that when one of them moves or goes.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { isObject } from "../scene/document.ts";
import { samePlace } from "./place.ts";
import { without } from "./without.ts";

/** When a step starts, as far as the editor knows it. */
export interface StepStart {
  /** The step it starts with. */
  readonly with?: string;
  /** The step whose end it waits for. */
  readonly after?: string;
  /** Milliseconds until then. */
  readonly delay?: number;
}

/**
 * Returns when a step starts.
 *
 * @param step - the step
 * @returns the start, or `null` for a step that starts once everything before it is over
 */
export function startOf(step: SceneStepJson): StepStart | null {
  const { start } = step as { readonly start?: unknown };
  if (!isObject(start)) return null;
  const anchor = typeof start.with === "string" || typeof start.after === "string";
  return anchor ? (start as StepStart) : null;
}

/**
 * Returns the step a start depends on.
 *
 * @param start - the start
 * @returns its id
 */
function anchorOf(start: StepStart): string {
  return start.with ?? start.after ?? "";
}

/**
 * Returns a step with another start. Fields of the start the editor does not know stay while it keeps one.
 *
 * @param step - the step
 * @param start - the start, or `null` for a step of its own
 * @returns the step
 */
export function starting(step: SceneStepJson, start: StepStart | null): SceneStepJson {
  const { start: stored, ...rest } = step as SceneStepJson & { readonly start?: unknown };
  if (start === null) return stored === undefined ? step : (rest as SceneStepJson);
  const others = isObject(stored) ? without(stored, "with", "after", "delay") : {};
  const { delay, ...anchor } = start;
  return { ...rest, start: { ...others, ...anchor, ...(delay === undefined || delay <= 0 ? {} : { delay }) } } as SceneStepJson;
}

/** A list of steps, read for its starts. */
export class Starts {
  /** The steps by id. */
  readonly byId = new Map<string, SceneStepJson>();

  /** The places in the list by id. */
  readonly index = new Map<string, number>();

  /**
   * Reads a list.
   *
   * @param steps - the stored steps
   */
  constructor(steps: readonly SceneStepJson[]) {
    for (const [index, step] of steps.entries()) {
      if (!isObject(step) || this.byId.has(step.id)) continue;
      this.byId.set(step.id, step);
      this.index.set(step.id, index);
    }
  }

  /**
   * Tells whether a step can depend on another: both lie in the same place and the other comes first.
   *
   * @param step - the step
   * @param anchor - the id of the other
   * @returns whether it can
   */
  holds(step: SceneStepJson, anchor: string): boolean {
    const other = this.byId.get(anchor);
    return other !== undefined && samePlace(other.in, step.in) && (this.index.get(anchor) ?? 0) < (this.index.get(step.id) ?? 0);
  }

  /**
   * Returns the first step of the ones a step starts together with.
   *
   * @param id - the step
   * @returns the id of the first, or its own when it starts alone or first
   */
  head(id: string): string {
    const seen = new Set<string>();
    let at = id;
    while (!seen.has(at)) {
      seen.add(at);
      const step = this.byId.get(at);
      const start = step === undefined ? null : startOf(step);
      if (step === undefined || start === null || !this.holds(step, anchorOf(start))) return at;
      at = anchorOf(start);
    }
    return at;
  }

  /**
   * Returns how long after the first step of the ones it starts together with a step starts.
   *
   * @param id - the step
   * @returns the delays on the way there, in milliseconds
   */
  delay(id: string): number {
    const head = this.head(id);
    const seen = new Set<string>();
    let delay = 0;
    for (let at = id; at !== head && !seen.has(at); ) {
      seen.add(at);
      const step = this.byId.get(at);
      const start = step === undefined ? null : startOf(step);
      if (start === null) break;
      delay += start.delay ?? 0;
      at = anchorOf(start);
    }
    return delay;
  }
}

/**
 * Hangs steps on others after a change took away what they started with: each on what that step itself started with, and
 * where that step was the first, the next of them becomes the first. A step whose start still holds is not touched, and
 * neither is one whose start did not hold before.
 *
 * @param before - the stored steps before the change
 * @param after - the steps after it
 * @param moved - the steps that were moved or pasted: they keep starting with the others only where they still stand
 *   among them
 * @returns the steps, the same list when none changed
 */
export function rehang(before: readonly SceneStepJson[], after: readonly SceneStepJson[], moved: ReadonlySet<string>): readonly SceneStepJson[] {
  const old = new Starts(before);
  const next = new Starts(after);
  const heads = new Map<string, { readonly id: string; readonly delay: number }>();
  let changed = false;
  const result = after.map((step) => {
    const start = isObject(step) ? startOf(step) : null;
    if (start === null) return step;
    const origin = old.byId.get(step.id);
    if (origin === undefined || !old.holds(origin, anchorOf(start))) return step;
    if (next.holds(step, anchorOf(start)) && (!moved.has(step.id) || stands(after, next, step, anchorOf(start)))) return step;
    changed = true;
    const seen = new Set<string>([step.id]);
    let at: StepStart = start;
    let delay = start.delay ?? 0;
    for (;;) {
      const gone = old.byId.get(anchorOf(at));
      const above = gone === undefined ? null : startOf(gone);
      const usable = gone !== undefined && above !== null && old.holds(gone, anchorOf(above)) && !seen.has(gone.id);
      if (!usable) break;
      seen.add(gone.id);
      at = above;
      delay += above.delay ?? 0;
      if (next.holds(step, anchorOf(at)) && (!moved.has(step.id) || stands(after, next, step, anchorOf(at)))) {
        return starting(step, { ...at, delay });
      }
    }
    // What they all started with is gone: the first of them that is left takes its place.
    const key = JSON.stringify([anchorOf(at), step.in?.step, step.in?.outcome]);
    const head = heads.get(key);
    if (head === undefined || (moved.has(step.id) && !stands(after, next, step, head.id))) {
      if (head === undefined) heads.set(key, { id: step.id, delay });
      return starting(step, null);
    }
    return starting(step, { with: head.id, delay: delay - head.delay });
  });
  return changed ? result : after;
}

/**
 * Tells whether a step that was moved stands among the ones it starts with: nothing between them starts on its own.
 *
 * @param steps - the steps in their new order
 * @param starts - the same, read for its starts
 * @param step - the step
 * @param anchor - what it starts with
 * @returns whether it does
 */
function stands(steps: readonly SceneStepJson[], starts: Starts, step: SceneStepJson, anchor: string): boolean {
  const head = starts.head(anchor);
  const from = starts.index.get(anchor) ?? 0;
  const to = starts.index.get(step.id) ?? 0;
  return steps.slice(from + 1, to).every((between) => !isObject(between) || !samePlace(between.in, step.in) || starts.head(between.id) === head);
}
