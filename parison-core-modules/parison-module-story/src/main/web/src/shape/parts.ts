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
 * Edits and places of the parts of a story that belong to no document of their own: an answer taken over into another
 * part, and where a moment written beside a part goes.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "@parison/module-sdk";

import type { StoryJson } from "../api.ts";
import { orderPoints } from "../model/points.ts";
import type { StoryPoint } from "../model/points.ts";
import { answerSlot } from "../model/story.ts";
import type { Anchor } from "../points/keptMoments.ts";

/**
 * Finds where the answer of a part is stored.
 *
 * @param id - the id of the part's slot
 * @returns the place in the story
 */
export function slotPath(id: string): JsonPath {
  return ["slots", { id }, "answer"];
}

/**
 * Copies the answer of one part to another. Nothing is written over: where the other part has an answer, the copy goes
 * below it, and the part it comes from keeps its own.
 *
 * @param story - the story
 * @param from - the id of the slot to copy
 * @param to - the id of the slot that gets the answer
 * @returns the story, unchanged if one of the two is gone or there is nothing to copy
 */
export function copyAnswer(story: StoryJson, from: string, to: string): StoryJson {
  const answer = story.slots.find((slot) => slot.id === from)?.answer ?? "";
  const target = story.slots.find((slot) => slot.id === to);
  if (target === undefined || answer.trim() === "" || from === to) return story;
  return answerSlot(story, to, target.answer.trim() === "" ? answer : `${target.answer}\n\n${answer}`);
}

/**
 * Finds the place of a new moment of a part: after the part's last moment; without one, after the moments of the
 * parts before it; without those, before the moments of the parts after it; and at the end where no part has any.
 *
 * @param points - the moments, also the ones on their way
 * @param parts - the ids of the shape's slots in order
 * @param slotId - the part
 * @returns the place, for the list of moments
 */
export function placeInPart(points: readonly StoryPoint[], parts: readonly string[], slotId: string): Anchor {
  const ordered = orderPoints(points);
  const at = parts.indexOf(slotId);
  const before = new Set(parts.slice(0, Math.max(at, 0)));
  const later = new Set(parts.slice(at + 1));
  const follows = ordered.findIndex((point) => later.has(point.content.slotId));
  const previous = ordered.findLast((point) => point.content.slotId === slotId)
    ?? ordered.findLast((point) => before.has(point.content.slotId))
    ?? (follows === -1 ? ordered.at(-1) : ordered[follows - 1]);
  // Every rank comes after the empty one, so it stands for the very beginning.
  return { rank: previous?.content.rank ?? "", slotId, title: previous?.content.title ?? "" };
}
