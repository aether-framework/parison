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
 * The module's own documents as the UI reads them: characters, archetypes and the project's cast.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ContentContext, DocumentOptions, JsonPath } from "@parison/module-sdk";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { messages } from "../messages.ts";
import { scheduleMessages } from "../schedule/messages.ts";
import { scheduleEffect } from "../schedule/model/effect.ts";
import type { EffectWords } from "../schedule/model/effect.ts";

import { repairCharacter } from "./repair.ts";

/**
 * Returns the effect words of the schedule in a language.
 *
 * @param context - the language
 * @returns the words
 */
function effectWords(context: ContentContext): EffectWords {
  return (key, values) => scheduleMessages.translate(`effect.${key}` as never, values as never, context.language);
}

/**
 * Tells whether a path is a character's day plans as a whole.
 *
 * @param path - the place
 * @returns `true` for `values.schedule`
 */
function isSchedule(path: JsonPath): boolean {
  return path.length === 2 && path[0] === "values" && path[1] === "schedule";
}

/**
 * Names a place in a character's look or its archetype by the section of its editor that shows it, so a problem or a change reads "Look ›
 * Rig" rather than the stored path.
 *
 * @param path - the place
 * @param context - the language
 * @returns the section's name, with the field for a look's rig; `null` for any other place
 */
export function sectionOf(path: JsonPath, context: ContentContext): string | null {
  const word = (key: "editor.look" | "editor.archetype" | "editor.rig"): string => messages.translate(key, {}, context.language);
  if (path[0] === "inherits") return word("editor.archetype");
  if (path[0] !== "values" || path[1] !== "appearance") return null;
  return path[path.length - 1] === "rig" ? `${word("editor.look")} › ${word("editor.rig")}` : word("editor.look");
}

/**
 * How characters and archetypes are read and named for people outside their editor, such as in the review of a
 * suggestion: a look stored with an empty body type is repaired as it is read; the day plans are named by name, and a
 * change of them by the plan sets, plans and stops it adds, removes or moves.
 */
const CHARACTER_OPTIONS: DocumentOptions<CharacterJson> = {
  // A look an earlier editor stored with an empty body type is repaired as it is read, also from a restored backup.
  parse: repairCharacter,
  describe: (path, _content, context) => {
    if (path.length === 0) return effectWords(context)("whole");
    if (path[0] === "values" && path[1] === "schedule") return effectWords(context)("place");
    const section = sectionOf(path, context);
    if (section !== null) return section;
    return path.map((segment) => (typeof segment === "object" ? segment.id : String(segment))).join(".");
  },
  describeChange: (path, current, mine, context) => (isSchedule(path) ? scheduleEffect(current, mine, effectWords(context)) : undefined),
};

/** A character document. */
export const CHARACTER_DOCUMENT = documentType<CharacterJson>("core.npc", "character", CHARACTER_OPTIONS);

/** An archetype document; it has the shape of a character. */
export const ARCHETYPE_DOCUMENT = documentType<CharacterJson>("core.npc", "archetype", CHARACTER_OPTIONS);

/** A role of the cast. */
export interface CastRoleJson {
  /** The key characters name it by. */
  readonly key: string;
  /** What people call it. */
  readonly name: string;
}

/** An entry of the cast with an id: an activity or an expression. */
export interface CastEntryJson {
  /** The id references hold. */
  readonly id: string;
  /** The export key. */
  readonly key: string;
  /** What people call it. */
  readonly name: string;
}

/** The parts of the project's cast this UI reads. */
export interface CastJson {
  /** The roles characters play. */
  readonly roles?: readonly CastRoleJson[];
  /** What characters do at the places of their plans. */
  readonly activities?: readonly CastEntryJson[];
  /** The faces characters make; the first one with a portrait is a character's face. */
  readonly expressions?: readonly CastEntryJson[];
}

/** The project's cast document. */
export const CAST_DOCUMENT = documentType<CastJson>("core.npc", "cast");
