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
 * Edits of a person who is in the middle of writing, picked at random, for tests.
 *
 * @packageDocumentation
 */

import type { ChaosRandom } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../api.ts";
import type { SceneContent } from "../scene/document.ts";
import { addAnswer, answersOf, moveAnswer, removeAnswer } from "./answers.ts";
import { copySteps, pasteSteps } from "./copy.ts";
import type { Inside, SceneEdit, Spot } from "./edit.ts";
import { stepsIn } from "./place.ts";
import { addStep, apart, changeField, changeProperty, changeStart, dissolveStep, moveSteps, removeSteps, together } from "./steps.ts";

/** What a step of a module nobody knows stores, with fields and an order a careless copy would lose. */
export const STRANGE = { $payload: "acme.sky:fireworks", version: 7, z: [1, { b: null, a: "ß" }], data: { rockets: 12, answers: [{ id: "x" }], "": 0 } };

/**
 * Returns the ways through a step of Parison.
 *
 * @param step - the step
 * @returns the outcomes
 */
export function waysThrough(step: SceneStepJson): readonly string[] {
  if (step.step?.$payload === "core.cutscene:if") return ["then", "else"];
  return step.step?.$payload === "core.cutscene:memory" ? ["inside"] : answersOf(step).map((answer) => answer.id);
}

/**
 * Picks an edit.
 *
 * @param scene - the scene
 * @param random - the choices
 * @returns the edit
 */
export function randomEdit(scene: SceneContent, random: ChaosRandom): SceneEdit {
  const places: readonly (Inside | undefined)[] = [undefined, ...scene.steps.flatMap((step) => waysThrough(step).map((outcome) => ({ step: step.id, outcome })))];
  const place = random.pick(places);
  const near = stepsIn(scene.steps, place);
  const spot: Spot = { in: place, ...(random.chance(0.3) ? {} : { after: near.length === 0 || random.chance(0.2) ? null : random.pick(near).id }) };
  const kinds = [
    { $payload: "core.cutscene:line", version: 1, data: {} },
    { $payload: "core.cutscene:choice", version: 1, data: { answers: [{ id: random.id() }, { id: random.id() }] } },
    { $payload: "core.cutscene:if", version: 1, data: {} },
    STRANGE,
  ];
  const added = addStep({ id: random.id(), step: random.pick(kinds) }, spot);
  if (scene.steps.length < 3) return added;
  const { id } = random.pick(scene.steps);
  const some = random.chance(0.5) ? [id] : [id, random.pick(scene.steps).id, random.pick(scene.steps).id];
  const choices = scene.steps.filter((step) => answersOf(step).length > 0);
  const choice = choices.length === 0 ? undefined : random.pick(choices);
  const answer = choice === undefined ? "" : random.pick(answersOf(choice)).id;
  switch (random.int(14)) {
    case 0:
      return removeSteps(some);
    case 1:
      return dissolveStep(id, ["else", "then"]);
    case 2:
    case 3:
    case 4:
      return moveSteps(some, spot);
    case 5:
    case 6:
      return together(id);
    case 7:
      return apart(id);
    case 8: {
      const clip = copySteps("a-scene", scene, some);
      return clip === null ? added : pasteSteps(clip, spot, () => random.id());
    }
    case 9:
      return random.chance(0.5) ? changeProperty(id, "note", `note ${String(random.int(9))}`) : changeField(id, "speaker", `who ${String(random.int(9))}`);
    case 10:
      return changeStart(id, { [random.chance(0.5) ? "with" : "after"]: random.pick(scene.steps).id, delay: random.int(900) });
    case 11:
      return choice === undefined ? added : addAnswer(choice.id, { id: random.id() }, answer);
    case 12:
      return choice === undefined ? added : random.chance(0.5) ? removeAnswer(choice.id, answer) : moveAnswer(choice.id, answer, random.chance(0.3) ? null : random.pick(answersOf(choice)).id);
    default:
      return added;
  }
}

/**
 * Makes choices that are the same for the same seed.
 *
 * @param seed - the seed
 * @returns the choices
 */
export function choicesOf(seed: number): ChaosRandom {
  let state = seed | 0;
  let made = 0;
  const next = (): number => {
    state = (state + 0x6d2b79f5) | 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 2 ** 32;
  };
  return {
    int: (bound) => Math.floor(next() * bound),
    chance: (probability) => next() < probability,
    pick: (items) => items[Math.floor(next() * items.length)] as (typeof items)[number],
    id: () => `s${String(seed)}n${String((made += 1))}`,
  };
}
