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
 * The steps of a scene one after another, as the list shows them, and the ways on from each.
 *
 * @packageDocumentation
 */

import type { Outline, OutlineStep } from "../scene/outline.ts";

/** Where a step stands among the others. */
export interface Standing {
  /** The step with its ways. */
  readonly row: OutlineStep;
  /** The steps it stands among, all in the same place. */
  readonly siblings: readonly OutlineStep[];
  /** Its place among them. */
  readonly index: number;
  /** The step it lies in, or `null` at the top of the scene. */
  readonly holder: string | null;
}

/**
 * Walks through a scene from top to bottom, into every way.
 *
 * @param outline - the scene in reading order
 * @returns where each step stands, by id, in reading order; the first one wins when two share an id
 */
export function standings(outline: Outline): ReadonlyMap<string, Standing> {
  const all = new Map<string, Standing>();
  const walk = (siblings: readonly OutlineStep[], holder: string | null): void => {
    siblings.forEach((row, index) => {
      if (!all.has(row.step.id)) all.set(row.step.id, { row, siblings, index, holder });
      for (const way of row.ways) walk(way.steps, row.step.id);
    });
  };
  walk(outline.steps, null);
  walk(outline.loose, null);
  return all;
}

/**
 * Returns the step that comes after another.
 *
 * @param all - where each step stands
 * @param id - the step
 * @param outcome - the way to take through it; absent to go on behind it
 * @returns the next step, or `null` at the end of the scene
 */
export function stepAfter(all: ReadonlyMap<string, Standing>, id: string, outcome?: string): string | null {
  const way = outcome === undefined ? undefined : all.get(id)?.row.ways.find((each) => each.outcome === outcome)?.steps[0];
  if (way !== undefined) return way.step.id;
  for (let at: string | null = id; at !== null; ) {
    const here: Standing | undefined = all.get(at);
    const next = here?.siblings[here.index + 1];
    if (next !== undefined) return next.step.id;
    at = here?.holder ?? null;
  }
  return null;
}

/**
 * Returns the step that comes before another: the one above it in the same place, or the one it lies in.
 *
 * @param all - where each step stands
 * @param id - the step
 * @returns the step, or `null` at the beginning
 */
export function stepBefore(all: ReadonlyMap<string, Standing>, id: string): string | null {
  const here = all.get(id);
  return here === undefined ? null : (here.siblings[here.index - 1]?.step.id ?? here.holder);
}
