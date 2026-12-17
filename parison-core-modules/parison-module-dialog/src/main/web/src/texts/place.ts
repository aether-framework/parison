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
 * Where the words of a line or an answer belong in a conversation, so that a line somebody deleted while the person
 * was writing in it can be put back with their words.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "@parison/module-sdk";

/** What separates the node from the answer in the name of an answer's text. */
const ANSWER = ".a.";

/**
 * Names the text of a line.
 *
 * @param node - the id of the line's node
 * @returns the name, as the server's text owner lists it
 */
export function lineSlot(node: string): string {
  return `n.${node}`;
}

/**
 * Names the text of an answer.
 *
 * @param node - the id of the choice's node
 * @param answer - the id of the answer
 * @returns the name, as the server's text owner lists it
 */
export function answerSlot(node: string, answer: string): string {
  return `n.${node}${ANSWER}${answer}`;
}

/**
 * Finds where the words of a text belong: the node of a line, or the answer inside the node of a choice.
 *
 * @remarks
 * Ids are made by the editor and hold no dot, so the name splits without doubt.
 *
 * @param slot - the name of the text, as {@link lineSlot} or {@link answerSlot} make it
 * @returns the place in the content, or `null` for a name that is neither
 */
export function placeOf(slot: string): JsonPath | null {
  if (!slot.startsWith("n.") || slot.length === 2) return null;
  const rest = slot.slice(2);
  const split = rest.indexOf(ANSWER);
  if (split < 0) return rest.includes(".") ? null : ["nodes", { id: rest }];
  const node = rest.slice(0, split);
  const answer = rest.slice(split + ANSWER.length);
  if (node === "" || answer === "" || answer.includes(".")) return null;
  return ["nodes", { id: node }, "choice", "answers", { id: answer }];
}
