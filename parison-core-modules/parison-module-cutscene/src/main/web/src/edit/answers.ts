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
 * The answers of a choice: adding, removing and ordering them.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { isObject } from "../scene/document.ts";
import { edit, MOST_ANSWERS } from "./edit.ts";
import type { SceneEdit } from "./edit.ts";
import { stepOf, withInner } from "./place.ts";
import { rehang } from "./start.ts";
import { withSteps } from "./steps.ts";

/** The kind of a choice. */
export const CHOICE = "core.cutscene:choice";

/** An answer as it is stored; fields this version does not know stay. */
export interface AnswerJson {
  /** The id, unique in the choice. */
  readonly id: string;
}

/**
 * Returns the answers of a choice.
 *
 * @param step - the step
 * @returns the answers; none when it is no choice
 */
export function answersOf(step: SceneStepJson): readonly AnswerJson[] {
  const data = step.step?.$payload === CHOICE ? step.step.data : undefined;
  return isObject(data) && Array.isArray(data.answers) ? (data.answers as unknown[]).filter((answer): answer is AnswerJson & Readonly<Record<string, unknown>> => isObject(answer) && typeof answer.id === "string") : [];
}

/**
 * Returns a choice with other answers.
 *
 * @param step - the choice
 * @param answers - the answers
 * @returns the step
 */
function answering(step: SceneStepJson, answers: readonly AnswerJson[]): SceneStepJson {
  const data = isObject(step.step?.data) ? step.step.data : {};
  return { ...step, step: { ...step.step, data: { ...data, answers } } } as SceneStepJson;
}

/**
 * Adds an answer.
 *
 * @param id - the choice
 * @param answer - the answer with a new id
 * @param after - the answer it comes after; absent or gone for the last place
 * @returns the edit
 */
export function addAnswer(id: string, answer: AnswerJson, after?: string): SceneEdit {
  return edit({ name: "addAnswer" }, (scene) => {
    const step = stepOf(scene.steps, id);
    if (step?.step?.$payload !== CHOICE) return "gone";
    const answers = answersOf(step);
    if (answers.some((each) => each.id === answer.id)) return "nothing";
    if (answers.length >= MOST_ANSWERS) return "too-many-answers";
    const found = after === undefined ? -1 : answers.findIndex((each) => each.id === after);
    const at = found === -1 ? answers.length : found + 1;
    return withSteps(scene, scene.steps.map((each) => (each === step ? answering(each, answers.toSpliced(at, 0, answer)) : each)));
  });
}

/**
 * Removes an answer with the steps in it.
 *
 * @param id - the choice
 * @param answer - the id of the answer
 * @returns the edit
 */
export function removeAnswer(id: string, answer: string): SceneEdit {
  return edit({ name: "removeAnswer" }, (scene) => {
    const step = stepOf(scene.steps, id);
    const answers = step === undefined ? [] : answersOf(step);
    if (step === undefined || !answers.some((each) => each.id === answer)) return "gone";
    const inner = scene.steps.filter((each) => isObject(each) && each.in?.step === id && each.in.outcome === answer).map((each) => each.id);
    const gone = withInner(scene.steps, inner);
    const left = scene.steps.filter((each) => !isObject(each) || !gone.has(each.id)).map((each) => (each === step ? answering(each, answers.filter((one) => one.id !== answer)) : each));
    return withSteps(scene, rehang(scene.steps, left, new Set()));
  });
}

/**
 * Moves an answer among the others; what lies in it goes with it.
 *
 * @param id - the choice
 * @param answer - the id of the answer
 * @param after - the answer it comes after, or `null` for the first place
 * @returns the edit
 */
export function moveAnswer(id: string, answer: string, after: string | null): SceneEdit {
  return edit({ name: "moveAnswer" }, (scene) => {
    const step = stepOf(scene.steps, id);
    const answers = step === undefined ? [] : answersOf(step);
    const moved = answers.find((each) => each.id === answer);
    if (moved === undefined || after === answer || (after !== null && !answers.some((each) => each.id === after))) return moved === undefined ? "gone" : "nothing";
    const rest = answers.filter((each) => each !== moved);
    const next = rest.toSpliced(after === null ? 0 : rest.findIndex((each) => each.id === after) + 1, 0, moved);
    if (next.every((each, index) => each === answers[index])) return "nothing";
    return withSteps(scene, scene.steps.map((each) => (each === step ? answering(each, next) : each)));
  });
}
