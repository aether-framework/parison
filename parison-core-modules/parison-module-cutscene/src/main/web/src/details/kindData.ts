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
 * Changing what a step does from its form.
 *
 * @packageDocumentation
 */

import { applyFieldChange } from "@parison/module-sdk";
import type { FieldChange } from "@parison/module-sdk";

import type { SceneEdit } from "../edit/edit.ts";
import { edit } from "../edit/edit.ts";
import { stepOf } from "../edit/place.ts";
import { changeStep, withSteps } from "../edit/steps.ts";
import { without } from "../edit/without.ts";
import { isObject } from "../scene/document.ts";

/** The type of the step that turns somebody: to a side or to somebody, and never both. */
const TURN = "core.cutscene:turn";

/** Of two fields only one of which can count, the one that goes when the other is chosen. */
const EITHER: ReadonlyMap<string, string> = new Map([
  ["facing", "toward"],
  ["toward", "facing"],
]);

/**
 * Changes a field of what a step does, as a form reports it. Nothing the form does not show is touched.
 *
 * @remarks
 * The form names the kind of step it was drawn for. When a colleague made the step another kind meanwhile, the change
 * is refused: a value for one kind never lands in another.
 *
 * @param id - the step
 * @param type - the kind the form shows
 * @param change - the field and its new value
 * @returns the edit; typing into the same field is undone together
 */
export function changeData(id: string, type: string, change: FieldChange): SceneEdit {
  const field = String(change.path[0]);
  return edit({ name: "change", coalesce: `${id}.${field}` }, (scene) => {
    const step = stepOf(scene.steps, id);
    if (step === undefined) return "gone";
    if (step.step?.$payload !== type) return "changed";
    let data: Readonly<Record<string, unknown>>;
    try {
      data = applyFieldChange(step.step.data, change);
    } catch {
      // A colleague put something of another form where the change leads to.
      return "changed";
    }
    const other = type === TURN && change.remove !== true ? EITHER.get(field) : undefined;
    if (other !== undefined) data = without(data, other);
    if (JSON.stringify(data) === JSON.stringify(step.step.data)) return "nothing";
    const changed = { ...step, step: { ...step.step, data } };
    return withSteps(scene, scene.steps.map((each) => (each === step ? changed : each)));
  });
}

/**
 * Says under which condition a step happens at all.
 *
 * @param id - the step
 * @param when - the condition; `undefined` for a step that always happens
 * @returns the edit
 */
export function changeWhen(id: string, when: unknown): SceneEdit {
  return changeStep(
    id,
    (step) => {
      if (JSON.stringify(step.when) === JSON.stringify(when)) return step;
      return when === undefined ? (without(step, "when") as typeof step) : { ...step, when };
    },
    { coalesce: `${id}.when` },
  );
}

/**
 * Returns the fields of what a step does.
 *
 * @param step - the step
 * @returns the fields, or `null` when something else than fields is stored, which a form must not write over
 */
export function dataOf(step: { readonly step?: { readonly data?: unknown } }): Readonly<Record<string, unknown>> | null {
  const data = step.step?.data;
  if (data === undefined || data === null) return {};
  return isObject(data) ? data : null;
}
