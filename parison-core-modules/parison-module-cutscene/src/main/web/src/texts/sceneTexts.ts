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
 * The words of a scene as the editor reads and writes them. They stand in Translation, never in the scene; every place
 * asks for them by name here.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "@parison/module-sdk";

/**
 * The words of one text.
 *
 * @remarks
 * - `loading`: still being read.
 * - `empty`: nobody wrote it.
 * - `stored`: it stands in Translation.
 * - `sending`: typed, on its way.
 * - `waiting`: typed, but not stored: somebody `changed` the same words meanwhile, whose words are `theirs`, or it
 *   `failed` for another reason. `said` is the server's answer in its own words, empty when no answer came. The typed
 *   words stay in the browser until they are stored. Changed ones wait until the person decides in the field.
 * - `elsewhere`: it cannot be read here, so it must not be shown as empty.
 */
export type SceneText =
  | { readonly state: "loading" | "empty" | "elsewhere" }
  | { readonly state: "stored" | "sending"; readonly text: string }
  | { readonly state: "waiting"; readonly text: string; readonly why: "changed"; readonly said: string; readonly theirs: string }
  | { readonly state: "waiting"; readonly text: string; readonly why: "failed"; readonly said: string };

/** Where Translation keeps a text: a row of a table. */
export interface TextRow {
  /** The table. */
  readonly table: { readonly document: string };
  /** The id of the row. */
  readonly entry: string;
}

/** A text on the clipboard. */
export interface CopiedText {
  /** The words. */
  readonly text: string;
  /** Where they stood, so that their translations come along; absent when that is not known. */
  readonly row?: TextRow;
}

/** A copied text and its new name. */
export interface TextCopy {
  /** Its name in this scene. */
  readonly to: string;
  /** The text. */
  readonly text: CopiedText;
}

/**
 * The texts of one scene, for the parts of the editor that show, copy or add words without a field. A field is a
 * `LineText`; it sends what is typed, says where it stands and asks when somebody else changed the same words.
 *
 * @remarks
 * What is typed and not stored yet counts as the text everywhere. It is kept in the browser until the server has it,
 * also over a reload.
 */
export interface SceneTexts {
  /**
   * Returns a text.
   *
   * @param name - its name, from {@link textOf} or {@link answerTextOf}
   * @returns the text, the same object until it changes
   */
  readonly read: (name: string) => SceneText;
  /**
   * Stores the first words of a step or an answer that was just added, at once. Undoing takes the step back, and the
   * words with it, so they are no entry of their own in the undo history.
   *
   * @param name - its name
   * @param text - the words
   */
  readonly begin: (name: string, text: string) => void;
  /**
   * Returns a text for the clipboard.
   *
   * @param name - its name
   * @returns the text, or `null` when there are no words or they cannot be read
   */
  readonly clip: (name: string) => CopiedText | null;
  /**
   * Tells whether the words of a text are known, so that {@link SceneTexts.clip} can tell none from unread ones.
   *
   * @param name - its name
   * @returns whether they are
   */
  readonly known: (name: string) => boolean;
  /**
   * Waits for the words that are not known yet.
   *
   * @param names - the names
   * @returns whether all of them are known now; `false` when they cannot be read here or not soon
   */
  readonly gather: (names: readonly string[]) => Promise<boolean>;
  /**
   * Stores texts that were pasted, with their translations while their row still has the same words.
   *
   * @param copies - the texts, as a paste returns them
   */
  readonly copy: (copies: readonly TextCopy[]) => void;
  /** Sends what failed again. What somebody else changed waits for the person. */
  readonly retry: () => void;
  /**
   * Listens for changes of any text.
   *
   * @param listener - called after a change
   * @returns stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

/**
 * Returns the name of the text of a line.
 *
 * @param step - the id of the step
 * @returns the name
 */
export function textOf(step: string): string {
  return `step.${step}.text`;
}

/**
 * Returns the name of the text of an answer.
 *
 * @param step - the id of the choice
 * @param answer - the id of the answer
 * @returns the name
 */
export function answerTextOf(step: string, answer: string): string {
  return `step.${step}.answer.${answer}`;
}

/**
 * Returns the words of a text.
 *
 * @param text - the text
 * @returns the words, or `null` when there are none or they cannot be read
 */
export function wordsOf(text: SceneText): string | null {
  return "text" in text && text.text !== "" ? text.text : null;
}


/**
 * Returns where the step or the answer of a text stands in the scene, so that a text whose place somebody else took
 * away can be brought back with it.
 *
 * @param name - its name, from {@link textOf} or {@link answerTextOf}
 * @returns the path in the scene's content; elements are named by their id
 */
export function placeOf(name: string): JsonPath {
  const answer = answerOf(name);
  if (answer !== null) return ["steps", { id: answer.step }, "step", "data", "answers", { id: answer.answer }];
  const line = /^step\.(.+)\.text$/.exec(name);
  return ["steps", { id: line?.[1] ?? name }];
}

/**
 * Tells the choice and the answer of the text of an answer.
 *
 * @param name - the name of a text
 * @returns the ids, or `null` for the text of a line
 */
export function answerOf(name: string): { readonly step: string; readonly answer: string } | null {
  const answer = /^step\.(.+)\.answer\.([^.]+)$/.exec(name);
  return answer === null ? null : { step: answer[1] ?? "", answer: answer[2] ?? "" };
}
