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
 * The edits of a character's arc, as pure functions that keep every field they do not know.
 *
 * @packageDocumentation
 */

import type { CharacterRef } from "@parison-api/core.npc";

import type { ArcJson, StoryRoleKey } from "../api.ts";

/** An arc nobody has written anything about yet. */
export const EMPTY_ARC: ArcJson = { role: "other", want: "", lack: "", flaw: "", matters: "", voice: "", change: "" };

/** The questions of an arc, in the order they are asked. */
export const ARC_QUESTIONS = ["want", "lack", "flaw", "matters", "voice", "change"] as const;

/** A question of an arc. */
export type ArcQuestion = (typeof ARC_QUESTIONS)[number];

/**
 * Answers a question of an arc.
 *
 * @param arc - the arc
 * @param question - the question
 * @param answer - the answer, as typed
 * @returns the arc
 */
export function answerArc(arc: ArcJson, question: ArcQuestion, answer: string): ArcJson {
  return arc[question] === answer ? arc : { ...arc, [question]: answer };
}

/**
 * Says what the character is to the story.
 *
 * @param arc - the arc
 * @param role - the role
 * @returns the arc
 */
export function setArcRole(arc: ArcJson, role: StoryRoleKey): ArcJson {
  return arc.role === role ? arc : { ...arc, role };
}

/**
 * Says whose arc it is. What was written stays.
 *
 * @param arc - the arc
 * @param character - the character
 * @returns the arc
 */
export function setArcCharacter(arc: ArcJson, character: CharacterRef): ArcJson {
  return arc.character?.character.document === character.character.document ? arc : { ...arc, character };
}
