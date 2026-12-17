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
 * Adding, changing, moving and removing steps.
 *
 * @packageDocumentation
 */

import type { SceneStepJson, StepPayloadJson } from "../api.ts";
import { isObject } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import { edit, MOST_STEPS } from "./edit.ts";
import type { EditName, Inside, Refusal, SceneEdit, Spot } from "./edit.ts";
import { heightOf, outermost, placed, putAt, refusedAt, stepOf, stepsIn, withInner } from "./place.ts";
import { rehang, starting, startOf, Starts } from "./start.ts";
import type { StepStart } from "./start.ts";
import { without } from "./without.ts";

/**
 * Returns a scene with other steps.
 *
 * @param scene - the scene
 * @param steps - the steps
 * @returns the scene, the same object when the steps are the same list
 */
export function withSteps(scene: SceneContent, steps: readonly SceneStepJson[]): SceneContent {
  return steps === scene.steps ? scene : { ...scene, steps };
}

/**
 * Adds a step. When the place it was meant for is gone by now, it comes last in the scene: what somebody wrote never
 * lands where nobody sees it.
 *
 * @param step - the step with a new id, from `stableId()`
 * @param spot - where; absent for the end of the scene
 * @param name - what the undo history calls it
 * @returns the edit, which marks the step
 */
export function addStep(step: { readonly id: string; readonly step: StepPayloadJson } & Readonly<Record<string, unknown>>, spot: Spot = {}, name: EditName = "add"): SceneEdit {
  return edit({ name, mark: [step.id] }, (scene) => {
    if (stepOf(scene.steps, step.id) !== undefined) return "nothing";
    if (scene.steps.length >= MOST_STEPS) return "too-many-steps";
    const refused = refusedAt(scene.steps, spot.in, 0);
    if (refused !== null && refused !== "gone") return refused;
    const at = refused === "gone" ? {} : spot;
    return withSteps(scene, putAt(scene.steps, at, [placed(step as SceneStepJson, at.in)]));
  });
}

/**
 * Changes one step. Its id and its place stay whatever the function returns.
 *
 * @param id - the step
 * @param update - returns the changed step, or the same one for no change; keeps what it does not know
 * @param about - the name in the undo history and what joins typing into one entry
 * @returns the edit
 */
export function changeStep(id: string, update: (step: SceneStepJson) => SceneStepJson, about: { readonly name?: EditName; readonly coalesce?: string } = {}): SceneEdit {
  return edit({ name: "change", ...about }, (scene) => {
    const step = stepOf(scene.steps, id);
    if (step === undefined) return "gone";
    const changed = update(step);
    if (changed === step) return "nothing";
    const kept = placed({ ...changed, id }, step.in);
    return withSteps(scene, scene.steps.map((each) => (each === step ? kept : each)));
  });
}

/**
 * Changes one field of what a step does. Every other field stays, also one this version does not know.
 *
 * @param id - the step
 * @param field - the name of the field
 * @param value - the value; `undefined` takes the field away
 * @returns the edit; typing into the same field is undone together
 */
export function changeField(id: string, field: string, value: unknown): SceneEdit {
  return changeStep(
    id,
    (step) => {
      if (!isObject(step.step)) return step;
      const data = isObject(step.step.data) ? step.step.data : {};
      if (JSON.stringify(data[field]) === JSON.stringify(value)) return step;
      return { ...step, step: { ...step.step, data: value === undefined ? without(data, field) : { ...data, [field]: value } } };
    },
    { coalesce: `${id}.${field}` },
  );
}

/**
 * Changes a property of the step itself, beside what it does: its note, its length, whether what follows waits for it.
 *
 * @param id - the step
 * @param property - the property
 * @param value - the value; `undefined` takes it away
 * @returns the edit
 */
export function changeProperty(id: string, property: "note" | "length" | "holds", value: unknown): SceneEdit {
  return changeStep(
    id,
    (step) => {
      const { [property]: before, ...others } = step as SceneStepJson & Readonly<Record<string, unknown>>;
      if (JSON.stringify(before) === JSON.stringify(value)) return step;
      return (value === undefined ? others : { ...step, [property]: value }) as SceneStepJson;
    },
    { name: property === "note" ? "note" : "change", coalesce: `${id}.${property}` },
  );
}

/**
 * Moves steps to another spot, with everything that lies in them, in the order they stand now.
 *
 * @param ids - the steps; one that lies in another of them goes with it
 * @param spot - where
 * @returns the edit, which leaves the marks alone
 */
export function moveSteps(ids: readonly string[], spot: Spot): SceneEdit {
  return edit({ name: "move", count: ids.length }, (scene) => {
    const roots = outermost(scene.steps, ids);
    if (roots.length === 0) return "gone";
    const moved = withInner(scene.steps, ids);
    if (spot.in !== undefined && moved.has(spot.in.step)) return "into-itself";
    const refused = refusedAt(scene.steps, spot.in, heightOf(scene.steps, roots.map((step) => step.id)));
    // Steps that lost their place together may still change their order among themselves.
    const staying = roots.every((step) => step.in?.step === spot.in?.step && step.in?.outcome === spot.in?.outcome);
    if (refused !== null && !(refused === "gone" && staying)) return refused;
    const ancestor = spotBefore(scene.steps, spot, new Set(roots.map((step) => step.id)));
    const taken = scene.steps.filter((step) => isObject(step) && moved.has(step.id)).map((step) => (roots.includes(step) ? placed(step, spot.in) : step));
    const rest = scene.steps.filter((step) => !isObject(step) || !moved.has(step.id));
    const steps = rehang(scene.steps, putAt(rest, ancestor, taken), new Set(roots.map((step) => step.id)));
    const unchanged = steps.length === scene.steps.length && steps.every((step, index) => step === scene.steps[index]);
    return unchanged ? "nothing" : withSteps(scene, steps);
  });
}

/**
 * Names a spot by a neighbor that stays.
 *
 * @param steps - the stored steps
 * @param spot - the spot, whose neighbor may be one of the steps that move
 * @param moving - the steps that move
 * @returns the same spot behind the next neighbor above that stays
 */
function spotBefore(steps: readonly SceneStepJson[], spot: Spot, moving: ReadonlySet<string>): Spot {
  if (typeof spot.after !== "string" || !moving.has(spot.after)) return spot;
  const siblings = stepsIn(steps, spot.in);
  const at = siblings.findIndex((step) => step.id === spot.after);
  return { ...spot, after: siblings.slice(0, Math.max(at, 0)).findLast((step) => !moving.has(step.id))?.id ?? null };
}

/**
 * Removes steps with everything that lies in them.
 *
 * @param ids - the steps
 * @param name - `cut` when they go to the clipboard
 * @returns the edit
 */
export function removeSteps(ids: readonly string[], name: "remove" | "cut" = "remove"): SceneEdit {
  return edit({ name, count: ids.length }, (scene) => {
    const gone = withInner(scene.steps, ids.filter((id) => stepOf(scene.steps, id) !== undefined));
    if (gone.size === 0) return "gone";
    return withSteps(scene, rehang(scene.steps, scene.steps.filter((step) => !isObject(step) || !gone.has(step.id)), new Set()));
  });
}

/**
 * Removes a step and keeps what lies in it: the steps of its ways take its place, one way after the other.
 *
 * @param id - the step
 * @param ways - the outcomes in the order people see them; steps in any other way follow
 * @returns the edit, which marks the steps that were in it
 */
export function dissolveStep(id: string, ways: readonly string[]): SceneEdit {
  return edit({ name: "dissolve" }, (scene) => {
    const holder = stepOf(scene.steps, id);
    if (holder === undefined) return "gone";
    const inner = scene.steps.filter((step) => isObject(step) && step.in?.step === id);
    const rank = (step: SceneStepJson): number => (ways.includes(step.in?.outcome ?? "") ? ways.indexOf(step.in?.outcome ?? "") : ways.length);
    const roots = inner.toSorted((left, right) => rank(left) - rank(right));
    const all = withInner(scene.steps, [id]);
    const taken = roots.flatMap((root) => {
      const held = withInner(scene.steps, [root.id]);
      return scene.steps.filter((step) => isObject(step) && held.has(step.id)).map((step) => (step === root ? placed(step, holder.in) : step));
    });
    const siblings = stepsIn(scene.steps, holder.in);
    const rest = scene.steps.filter((step) => !isObject(step) || !all.has(step.id));
    const steps = putAt(rest, { in: holder.in, after: siblings[siblings.indexOf(holder) - 1]?.id ?? null }, taken);
    return withSteps(scene, rehang(scene.steps, steps, new Set()));
  });
}

/**
 * Lets a step start together with the one above it, or joins the ones that already start together with that one.
 *
 * @param id - the step
 * @returns the edit
 */
export function together(id: string): SceneEdit {
  return edit({ name: "together" }, (scene) => {
    const step = stepOf(scene.steps, id);
    if (step === undefined) return "gone";
    const siblings = stepsIn(scene.steps, step.in);
    const above = siblings[siblings.indexOf(step) - 1];
    if (above === undefined) return "not-together";
    const starts = new Starts(scene.steps);
    const head = starts.head(above.id);
    if (starts.head(id) === head) return "nothing";
    return withSteps(scene, scene.steps.map((each) => (each === step ? starting(each, { with: head }) : each)));
  });
}

/**
 * Lets a step start on its own again, once everything before it is over. The steps below it that started together with
 * the same one go with it, so a group is cut in two at the step.
 *
 * @param id - the step
 * @returns the edit
 */
export function apart(id: string): SceneEdit {
  return edit({ name: "apart" }, (scene) => {
    const step = stepOf(scene.steps, id);
    if (step === undefined) return "gone";
    const starts = new Starts(scene.steps);
    const head = starts.head(id);
    if (head === id) return startOf(step) === null ? "nothing" : withSteps(scene, scene.steps.map((each) => (each === step ? starting(each, null) : each)));
    const own = starts.delay(id);
    const siblings = stepsIn(scene.steps, step.in);
    const below = new Set(siblings.slice(siblings.indexOf(step) + 1).filter((each) => starts.head(each.id) === head).map((each) => each.id));
    const cut = (each: SceneStepJson): SceneStepJson => {
      if (each === step) return starting(each, null);
      const start = startOf(each);
      const anchor = start?.with ?? start?.after ?? "";
      // One that hangs on a step that comes along keeps doing so.
      if (start === null || !below.has(each.id) || below.has(anchor) || anchor === id) return each;
      return starting(each, { with: id, delay: starts.delay(each.id) - own });
    };
    return withSteps(scene, scene.steps.map(cut));
  });
}

/**
 * Sets when a step starts, such as a delay behind the ones it starts with.
 *
 * @param id - the step
 * @param start - the start, or `null` for a step of its own
 * @returns the edit
 */
export function changeStart(id: string, start: StepStart | null): SceneEdit {
  return edit({ name: "change", coalesce: `${id}.start` }, (scene): SceneContent | Refusal => {
    const step = stepOf(scene.steps, id);
    if (step === undefined) return "gone";
    const anchor = start?.with ?? start?.after;
    if (anchor !== undefined && !new Starts(scene.steps).holds(step, anchor)) return "not-together";
    const changed = starting(step, start);
    return JSON.stringify(changed) === JSON.stringify(step) ? "nothing" : withSteps(scene, scene.steps.map((each) => (each === step ? changed : each)));
  });
}

/**
 * Returns the spot right behind a step, in the same place.
 *
 * @param steps - the stored steps
 * @param id - the step; `null` or one that is gone for the end of the scene
 * @returns the spot
 */
export function behind(steps: readonly SceneStepJson[], id: string | null): Spot & { readonly in?: Inside | undefined } {
  const step = id === null ? undefined : stepOf(steps, id);
  return step === undefined ? {} : { in: step.in, after: step.id };
}
