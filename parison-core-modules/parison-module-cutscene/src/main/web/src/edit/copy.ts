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
 * Copying steps and pasting them, here or into another scene, with new ids.
 *
 * @packageDocumentation
 */

import type { SceneStepJson } from "../api.ts";
import { isObject } from "../scene/document.ts";
import type { CastMemberJson, SceneContent } from "../scene/document.ts";
import { answerTextOf, textOf } from "../texts/sceneTexts.ts";
import type { CopiedText, TextCopy } from "../texts/sceneTexts.ts";
import { answersOf, CHOICE } from "./answers.ts";
import { edit, MOST_STEPS } from "./edit.ts";
import type { SceneEdit, Spot } from "./edit.ts";
import { heightOf, outermost, placed, putAt, refusedAt, withInner } from "./place.ts";
import { starting, startOf, Starts } from "./start.ts";
import { withSteps } from "./steps.ts";

/** What the clipboard holds: whole steps and the people in them. */
export interface SceneClip {
  /** Tells it apart from any other text on the clipboard. */
  readonly parison: "core.cutscene/steps";
  /** The version of this form. */
  readonly version: 1;
  /** The id of the scene's document they were copied from. */
  readonly scene: string;
  /** The steps in stored order; the outermost ones lie in no place. */
  readonly steps: readonly SceneStepJson[];
  /** The cast of that scene, as far as the steps name it. */
  readonly cast: readonly CastMemberJson[];
  /** Their words by name; a text that could not be read is missing. */
  readonly words: Readonly<Record<string, CopiedText>>;
}

/** What the types of the steps start with that Parison itself brings. Of those only a line and a choice have words. */
const OWN = "core.cutscene:";

/** The type of a spoken line. */
const LINE = "core.cutscene:line";

/**
 * Returns the names of the texts that copied steps can have, so that they can be read first.
 *
 * @param scene - the scene
 * @param ids - the steps
 * @returns the names; a step of another module may have a text too
 */
export function namesIn(scene: SceneContent, ids: readonly string[]): readonly string[] {
  const all = withInner(scene.steps, ids);
  return scene.steps
    .filter((step) => isObject(step) && all.has(step.id))
    .flatMap((step) => [...(step.step?.$payload === LINE || step.step?.$payload.startsWith(OWN) === false ? [textOf(step.id)] : []), ...answersOf(step).map((answer) => answerTextOf(step.id, answer.id))]);
}

/**
 * Copies steps with everything that lies in them.
 *
 * @param id - the id of the scene's document
 * @param scene - the scene
 * @param ids - the steps
 * @param wordsOf - returns the words of a text, such as `texts.clip`; read those of {@link namesIn} first
 * @returns the clip, or `null` when none of them is there
 */
export function copySteps(id: string, scene: SceneContent, ids: readonly string[], wordsOf: (name: string) => CopiedText | null = () => null): SceneClip | null {
  const roots = outermost(scene.steps, ids);
  if (roots.length === 0) return null;
  const all = withInner(scene.steps, ids);
  const steps = scene.steps.filter((step) => isObject(step) && all.has(step.id)).map((step) => (roots.includes(step) ? placed(step, undefined) : step));
  const named = JSON.stringify(steps);
  const names = steps.flatMap((step) => [textOf(step.id), ...answersOf(step).map((answer) => answerTextOf(step.id, answer.id))]);
  const words = Object.fromEntries(names.map((name) => [name, wordsOf(name)] as const).filter((each): each is readonly [string, CopiedText] => each[1] !== null));
  return { parison: "core.cutscene/steps", version: 1, scene: id, steps, cast: scene.cast.filter((member) => isObject(member) && named.includes(JSON.stringify(member.id))), words };
}

/**
 * Reads a clip from the clipboard's text.
 *
 * @param text - the text
 * @returns the clip, or `null` for any other text
 */
export function readClip(text: string): SceneClip | null {
  if (!text.includes("core.cutscene/steps")) return null;
  try {
    const read: unknown = JSON.parse(text);
    if (!isObject(read) || read.parison !== "core.cutscene/steps" || read.version !== 1 || typeof read.scene !== "string" || !Array.isArray(read.steps)) return null;
    const steps = (read.steps as unknown[]).filter((step) => isObject(step) && typeof step.id === "string") as unknown as SceneStepJson[];
    const cast = (Array.isArray(read.cast) ? (read.cast as unknown[]) : []).filter((member) => isObject(member) && typeof member.id === "string") as unknown as CastMemberJson[];
    const words = Object.fromEntries(Object.entries(isObject(read.words) ? read.words : {}).filter((each): each is [string, CopiedText & Readonly<Record<string, unknown>>] => isObject(each[1]) && typeof each[1].text === "string"));
    return steps.length === 0 || new Set(steps.map((step) => step.id)).size !== steps.length ? null : { parison: "core.cutscene/steps", version: 1, scene: read.scene, steps, cast, words };
  } catch {
    return null;
  }
}

/** An edit that pastes, with the words to store beside it. */
export interface PasteEdit extends SceneEdit {
  /** The texts of the new steps. */
  readonly texts: readonly TextCopy[];
}

/**
 * Pastes steps with new ids. What started together still does, and everything the editor does not know stays as it is.
 * When the place it was meant for is gone by now, the steps come last in the scene.
 *
 * @param clip - the steps
 * @param spot - where
 * @param newId - makes a new id, such as `stableId`
 * @returns the edit, which marks the pasted steps
 */
export function pasteSteps(clip: SceneClip, spot: Spot, newId: () => string): PasteEdit {
  const ids = new Map(clip.steps.map((step) => [step.id, newId()]));
  const answers = new Map(clip.steps.flatMap((step) => answersOf(step).map((answer) => [answerTextOf(step.id, answer.id), newId()] as const)));
  const starts = new Starts(clip.steps);
  const texts: TextCopy[] = [];
  const bring = (from: string, to: string): void => {
    const text = Object.hasOwn(clip.words, from) ? clip.words[from] : undefined;
    if (text !== undefined) texts.push({ to, text });
  };
  const roots: string[] = [];
  const steps = clip.steps.map((step): SceneStepJson => {
    const id = ids.get(step.id) ?? step.id;
    bring(textOf(step.id), textOf(id));
    let copy = { ...step, id };
    if (step.step?.$payload === CHOICE && isObject(step.step.data)) {
      const renamed = answersOf(step).map((answer) => {
        const fresh = answers.get(answerTextOf(step.id, answer.id)) ?? answer.id;
        bring(answerTextOf(step.id, answer.id), answerTextOf(id, fresh));
        return { ...answer, id: fresh };
      });
      copy = { ...copy, step: { ...step.step, data: { ...step.step.data, answers: renamed } } };
    }
    const holder = step.in === undefined ? undefined : ids.get(step.in.step);
    if (step.in === undefined || holder === undefined) roots.push(id);
    else copy = { ...copy, in: { ...step.in, step: holder, outcome: answers.get(answerTextOf(step.in.step, step.in.outcome)) ?? step.in.outcome } };
    const start = startOf(step);
    if (start === null) return copy;
    const anchor = start.with ?? start.after ?? "";
    if (!starts.holds(step, anchor)) return starting(copy, null);
    const named = ids.get(anchor) ?? anchor;
    return starting(copy, { ...start, ...(start.with === undefined ? { after: named } : { with: named }) });
  });
  const pasted = edit({ name: "paste", count: roots.length, mark: roots }, (scene) => {
    if (scene.steps.some((step) => isObject(step) && step.id === steps[0]?.id)) return "nothing";
    if (scene.steps.length + steps.length > MOST_STEPS) return "too-many-steps";
    const refused = refusedAt(scene.steps, spot.in, heightOf(steps, roots));
    if (refused !== null && refused !== "gone") return refused;
    const at = refused === "gone" ? {} : spot;
    const added = steps.map((step) => (roots.includes(step.id) ? placed(step, at.in) : step));
    const strangers = clip.cast.filter((member) => !scene.cast.some((known) => isObject(known) && known.id === member.id));
    return { ...withSteps(scene, putAt(scene.steps, at, added)), ...(strangers.length === 0 ? {} : { cast: [...scene.cast, ...strangers] }) };
  });
  return { ...pasted, texts };
}
