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
 * Who a person chose to talk in a new conversation, before anything is stored.
 *
 * @packageDocumentation
 */

import type { ParticipantJson } from "../api.ts";
import { isObject } from "../script/document.ts";

/** Who was chosen so far. */
export interface Choices {
  /** The ids of the characters, in the order they were chosen. */
  readonly characters: readonly string[];
  /** The names of those without a character page, in the order they were written down. */
  readonly extras: readonly string[];
  /** A name that is written but not added yet. */
  readonly typed: string;
}

/** Nobody chosen yet. */
export const NOBODY: Choices = { characters: [], extras: [], typed: "" };

/**
 * Tells whether nothing was chosen or typed.
 *
 * @param choices - the choices
 * @returns whether there is nothing to lose
 */
export function isNobody(choices: Choices): boolean {
  return choices.characters.length === 0 && choices.extras.length === 0 && choices.typed.trim() === "";
}

/**
 * Adds the name that is written to those without a character page.
 *
 * @param choices - the choices
 * @returns the choices without a half-written name; the same name counts once
 */
export function withTyped(choices: Choices): Choices {
  const name = choices.typed.trim();
  return { ...choices, typed: "", extras: name === "" || choices.extras.includes(name) ? choices.extras : [...choices.extras, name] };
}

/**
 * Returns who talks: everybody who was chosen, and the player, who is always there.
 *
 * @param choices - the choices
 * @param newId - makes an id
 * @returns the cast; the first of it says the first line
 */
export function castOf(choices: Choices, newId: () => string): readonly ParticipantJson[] {
  const { characters, extras } = withTyped(choices);
  return [
    ...characters.map((document) => ({ id: newId(), who: { character: { document, type: "character" } } })),
    ...extras.map((extra) => ({ id: newId(), who: { extra } })),
    { id: newId(), who: { player: true } },
  ];
}

/**
 * Writes the choices down as a text that waits with the document.
 *
 * @param choices - the choices
 * @returns the text
 */
export function writeChoices(choices: Choices): string {
  return JSON.stringify(choices);
}

/**
 * Reads choices that waited with the document.
 *
 * @param text - the text, or `undefined` when none waited
 * @returns the choices; nobody when the text is something else
 */
export function readChoices(text: string | undefined): Choices {
  if (text === undefined) return NOBODY;
  const texts = (list: unknown): readonly string[] => (Array.isArray(list) ? list.filter((each) => typeof each === "string") : []);
  try {
    const read: unknown = JSON.parse(text);
    return isObject(read) ? { characters: texts(read.characters), extras: texts(read.extras), typed: typeof read.typed === "string" ? read.typed : "" } : NOBODY;
  } catch {
    return NOBODY;
  }
}
