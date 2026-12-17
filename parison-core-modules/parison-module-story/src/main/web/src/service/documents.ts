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
 * The module's documents as the UI reads and changes them: the story, its points and its arcs.
 *
 * @remarks
 * Each names its places for people, so a notice about a colleague's change or a choice between two versions says
 * "Where does your game take place…" and not a stored path.
 *
 * @packageDocumentation
 */

import { documentType } from "@parison/module-sdk";
import type { ContentContext, JsonPath } from "@parison/module-sdk";

import type { ArcJson, PointJson, StoryJson } from "../api.ts";
import { QUESTIONS, SHAPES, textIn } from "../catalog.ts";
import { messages } from "../messages.ts";

/** How many characters of a note name it. */
const NOTE_NAME = 24;

/** The places of a point that are named by a word of their own. */
const POINT_PLACES = ["title", "summary", "slotId", "rank", "people", "flags", "state", "notes", "serves", "threads"] as const;

/** The places of an arc that are named by a word of their own. */
const ARC_PLACES = ["character", "role", "want", "lack", "flaw", "matters", "voice", "change"] as const;

/**
 * Finds the element of a list a path goes into.
 *
 * @typeParam E - the type of the elements
 * @param elements - the list
 * @param segment - the path's segment into the list
 * @returns the element, or `undefined` if the path stops before or the element is gone
 */
function elementAt<E extends { readonly id: string }>(elements: readonly E[], segment: JsonPath[number] | undefined): E | undefined {
  if (typeof segment === "number") return elements[segment];
  return typeof segment === "object" ? elements.find((element) => element.id === segment.id) : undefined;
}

/**
 * Names a place of the story.
 *
 * @param path - the place
 * @param story - the content
 * @param context - the language
 * @returns the name
 */
export function storyPlace(path: JsonPath, story: StoryJson, context: ContentContext): string {
  const language = context.language;
  const [top, inner] = path;
  if (top === undefined) return messages.translate("place.story", {}, language);
  const question = QUESTIONS.find((entry) => entry.id === (top === "answers" ? inner : top));
  if (question !== undefined) return textIn(question.question, language);
  if (top === "shape") return messages.translate("place.shape", {}, language);
  if (top === "threads") {
    const thread = elementAt(story.threads, inner);
    if (thread === undefined) return messages.translate("place.threads", {}, language);
    return thread.name.trim() === "" ? messages.translate("place.threadUnnamed", {}, language) : messages.translate("place.thread", { name: thread.name }, language);
  }
  if (top === "slots") {
    const slot = elementAt(story.slots, inner);
    const entry = SHAPES.flatMap((shape) => shape.slots).find((candidate) => candidate.id === slot?.shapeSlot);
    return entry === undefined ? messages.translate("place.slotUnknown", {}, language) : messages.translate("place.slot", { name: textIn(entry.label, language) }, language);
  }
  return messages.translate("place.unknown", {}, language);
}

/**
 * Names a place of a point.
 *
 * @param path - the place
 * @param point - the content
 * @param context - the language
 * @returns the name
 */
export function pointPlace(path: JsonPath, point: PointJson, context: ContentContext): string {
  const [top, inner] = path;
  if (top === undefined) return messages.translate("place.point", {}, context.language);
  const note = top === "notes" ? elementAt(point.notes, inner)?.text.trim() : undefined;
  if (note !== undefined && note !== "") {
    const letters = [...note.replace(/\s+/gu, " ")];
    const text = letters.length > NOTE_NAME ? `${letters.slice(0, NOTE_NAME).join("").trimEnd()}…` : letters.join("");
    return messages.translate("place.note", { text }, context.language);
  }
  const place = POINT_PLACES.find((name) => name === top);
  return messages.translate(place === undefined ? "place.unknown" : `place.${place}`, {}, context.language);
}

/**
 * Names a place of an arc.
 *
 * @param path - the place
 * @param _arc - the content, which no name needs
 * @param context - the language
 * @returns the name
 */
export function arcPlace(path: JsonPath, _arc: ArcJson, context: ContentContext): string {
  if (path.length === 0) return messages.translate("place.arc", {}, context.language);
  const place = ARC_PLACES.find((name) => name === path[0]);
  return messages.translate(place === undefined ? "place.unknown" : `place.${place}`, {}, context.language);
}

/** The head of the story, one per project. */
export const STORY_DOCUMENT = documentType<StoryJson>("core.story", "story", { describe: storyPlace });

/** A story point. */
export const POINT_DOCUMENT = documentType<PointJson>("core.story", "point", { describe: pointPlace });

/** The arc of one character. */
export const ARC_DOCUMENT = documentType<ArcJson>("core.story", "arc", { describe: arcPlace });
