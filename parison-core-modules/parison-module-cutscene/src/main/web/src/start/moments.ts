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
 * The moments: two to four steps that stand for something that happens often. They name nobody and say nothing.
 *
 * @packageDocumentation
 */

import type { SceneStepJson, StepKindJson } from "../api.ts";
import { edit } from "../edit/edit.ts";
import type { SceneEdit, Spot } from "../edit/edit.ts";
import { addStep } from "../edit/steps.ts";

/** The moments an empty scene offers. */
export const FIRST_MOMENTS = ["arrives", "speaks", "look", "dark"] as const;

/** Every moment, in the order people choose from. */
export const MOMENTS = [...FIRST_MOMENTS, "conversation", "reveal", "farewell", "memory", "elsewhere"] as const;

/** The name of a moment. */
export type Moment = (typeof MOMENTS)[number];

/** A step of a moment. */
interface Part {
  /** The kind, without the module. */
  readonly kind: string;
  /** What is known already. */
  readonly data?: Readonly<Record<string, unknown>>;
  /** Whether it lies in the step before it that holds others. */
  readonly inside?: boolean;
  /** The step of the moment it starts together with, by its place in the list. */
  readonly with?: number;
}

/** What each moment is made of. */
const PARTS: Readonly<Record<Moment, readonly Part[]>> = {
  arrives: [{ kind: "walk" }, { kind: "line" }],
  speaks: [{ kind: "turn" }, { kind: "line" }],
  look: [{ kind: "camera", data: { zoom: 2 } }, { kind: "wait", data: { millis: 1_000 } }, { kind: "camera" }],
  dark: [{ kind: "fade", data: { covers: true } }, { kind: "wait", data: { millis: 1_000 } }, { kind: "fade", data: { covers: false } }],
  conversation: [{ kind: "turn" }, { kind: "turn", with: 0 }, { kind: "line" }, { kind: "line" }],
  reveal: [{ kind: "camera", data: { zoom: 2 } }, { kind: "place" }, { kind: "wait", data: { millis: 1_000 } }, { kind: "line" }],
  farewell: [{ kind: "line" }, { kind: "walk" }, { kind: "leave" }],
  memory: [{ kind: "fade", data: { covers: true } }, { kind: "memory" }, { kind: "fade", data: { covers: false }, inside: true }, { kind: "line", inside: true }],
  elsewhere: [{ kind: "fade", data: { covers: true } }, { kind: "go-to-map" }, { kind: "fade", data: { covers: false } }],
};

/**
 * Makes the steps of a moment.
 *
 * @param moment - the moment
 * @param kinds - the kinds of steps, which say the version a new step is stored with
 * @param newId - makes an id
 * @returns the steps, the first ones first
 */
export function stepsOf(moment: Moment, kinds: ReadonlyMap<string, StepKindJson>, newId: () => string): readonly SceneStepJson[] {
  const made: SceneStepJson[] = [];
  let holder: string | null = null;
  for (const part of PARTS[moment]) {
    const type = `core.cutscene:${part.kind}`;
    const anchor = part.with === undefined ? undefined : made[part.with]?.id;
    const step: SceneStepJson = {
      id: newId(),
      ...(part.inside === true && holder !== null ? { in: { step: holder, outcome: "inside" } } : {}),
      ...(anchor === undefined ? {} : { start: { with: anchor } }),
      step: { $payload: type, version: kinds.get(type)?.version ?? 1, data: part.data ?? {} },
    };
    if (part.kind === "memory") holder = step.id;
    made.push(step);
  }
  return made;
}

/**
 * Inserts a moment as one edit.
 *
 * @param steps - its steps, from {@link stepsOf}
 * @param spot - where
 * @returns the edit, which marks the first step
 */
export function addMoment(steps: readonly SceneStepJson[], spot: Spot = {}): SceneEdit {
  const first = steps[0]?.id;
  return edit({ name: "moment", ...(first === undefined ? {} : { mark: [first] }) }, (scene) => {
    let now = scene;
    let at: Spot = spot;
    for (const step of steps) {
      const { in: inside, ...rest } = step;
      const adding = addStep(rest as Parameters<typeof addStep>[0], inside === undefined ? at : { in: inside });
      const refused = adding.refused(now);
      if (refused !== null) return refused;
      now = adding.apply(now);
      if (inside === undefined) at = { in: now.steps.find((each) => each.id === step.id)?.in, after: step.id };
    }
    return now;
  });
}
