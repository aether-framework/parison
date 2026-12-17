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
 * Names the places of a scene in people's words for the shell: a cast member by the character's name, a step by its
 * number. The shell asks while the scene is open, so the names its cast read are at hand.
 *
 * @packageDocumentation
 */

import type { ContentContext, JsonPath, JsonPathSegment } from "@parison/module-sdk";

import { messages } from "../messages.ts";
import type { PLACE } from "../messages/place.ts";
import { isObject, type SceneContent } from "./document.ts";
import { outlineOf, type OutlineStep } from "./outline.ts";

/** The names of the characters an open scene has read, by the id of their document. */
const NAMES = new Map<string, string>();

/**
 * Keeps the name a scene read for a character, so that the shell can name the cast member by it.
 *
 * @param character - the id of the character's document
 * @param name - the character's name; an empty name is forgotten
 */
export function rememberCharacterName(character: string, name: string): void {
  if (name === "") NAMES.delete(character);
  else NAMES.set(character, name);
}

/**
 * Finds the element of a list a path segment points at: by its place in the list or by its id. The server's checks
 * name a place by its position as text ("/cast/1/who"), so a segment of digits that is no element's id is a position.
 *
 * @param list - the list
 * @param segment - the segment
 * @returns the element and its place, or `undefined` when there is none
 */
function elementAt<T>(list: readonly T[], segment: JsonPathSegment | undefined): { readonly value: T; readonly index: number } | undefined {
  if (typeof segment === "number") return segment >= 0 && segment < list.length ? { value: list[segment] as T, index: segment } : undefined;
  const id = isObject(segment) ? segment.id : segment;
  if (id === undefined) return undefined;
  const index = list.findIndex((each) => isObject(each) && each.id === id);
  if (index >= 0) return { value: list[index] as T, index };
  return typeof id === "string" && /^\d+$/.test(id) ? elementAt(list, Number(id)) : undefined;
}

/** A key of the texts that name a place: the words of places, and the player as a speaker. */
type PlaceKey = `place.${keyof (typeof PLACE)["en"]}` | "speaker.player";

/**
 * Names a cast member as the scene's list does: the player, an extra by their name, a character by the name read.
 *
 * @param who - what the member stores as who it is
 * @param language - the language to name in
 * @returns the name
 */
function memberName(who: unknown, language: string): string {
  const t = (key: PlaceKey): string => messages.translate(key, {}, language);
  if (!isObject(who)) return t("place.character");
  if (who.player === true) return t("speaker.player");
  if (typeof who.extra === "string" && who.extra !== "") return who.extra;
  const document = isObject(who.character) ? who.character.document : undefined;
  return (typeof document === "string" ? NAMES.get(document) : undefined) ?? t("place.character");
}

/**
 * Finds the number a stored step shows in the scene's list.
 *
 * @param steps - the outline's rows, in their order
 * @param index - the step's place in the stored list
 * @returns the number, or `undefined` when the outline has no such row
 */
function numberOf(steps: readonly OutlineStep[], index: number): number | undefined {
  for (const row of steps) {
    if (row.index === index) return row.number;
    for (const way of row.ways) {
      const inside = numberOf(way.steps, index);
      if (inside !== undefined) return inside;
    }
  }
  return undefined;
}

/**
 * Names a place of a scene for people. A place it does not know is named as the scene, never by its path.
 *
 * @param path - the place
 * @param content - the scene as it is now
 * @param context - the language to name in
 * @returns the name
 */
export function describeScenePlace(path: JsonPath, content: SceneContent, context: ContentContext): string {
  const t = (key: PlaceKey, values: Readonly<Record<string, string>> = {}): string => messages.translate(key, values, context.language);
  const [top, next] = path;
  if (top === "cast") {
    const member = elementAt(content.cast, next);
    if (member !== undefined) return t("place.member", { name: memberName(member.value.who, context.language) });
  } else if (top === "steps") {
    const step = elementAt(content.steps, next);
    if (step !== undefined) {
      const outline = outlineOf(content.steps);
      const number = numberOf(outline.steps, step.index) ?? numberOf(outline.loose, step.index) ?? step.index + 1;
      return t("place.step", { number: String(number) });
    }
  } else if (top === "map" || top === "trigger" || top === "key" || top === "world") {
    return t(`place.${top}`);
  }
  return t("place.scene");
}
