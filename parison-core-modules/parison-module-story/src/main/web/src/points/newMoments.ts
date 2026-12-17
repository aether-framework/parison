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
 * Moments on their way into the story: what the person wrote down quickly, until the server has each of them.
 *
 * @packageDocumentation
 */

import { orderPoints, placeAt } from "../model/points.ts";
import type { StoryPoint } from "../model/points.ts";
import { compareRanks } from "../model/rank.ts";

import type { Anchor, NewMoment } from "./keptMoments.ts";

/**
 * Splits what the person typed or pasted into moments: one a line, blank lines left out.
 *
 * @param text - the text
 * @returns the sentences
 */
export function sentencesOf(text: string): readonly string[] {
  return text.split(/\r\n|\r|\n/).map((line) => line.trim()).filter((line) => line !== "");
}

/**
 * Gives sentences the places they will have.
 *
 * @param points - the moments of the story
 * @param queue - the moments already on their way
 * @param sentences - what the person wrote
 * @param options - where they go, and what makes ids and the random ends of ranks
 * @returns the new moments, and the anchor for the next sentence
 */
export function writeDown(
  points: readonly StoryPoint[],
  queue: readonly NewMoment[],
  sentences: readonly string[],
  options: {
    /** The moment they go after; `null` for the end of the list. */
    readonly after: Anchor | null;
    /** Makes a document id. */
    readonly newId: () => string;
    /** Makes a few digits nobody else makes at the same time; they must not end in `0`. */
    readonly newTail: () => string;
  },
): {
  /** The moments of the sentences, in their order. */
  readonly written: readonly NewMoment[];
  /** Where the next sentence goes; `null` for the end of the list. */
  readonly after: Anchor | null;
} {
  const stored = new Set(points.map((point) => point.id));
  const written: NewMoment[] = [];
  const order = [...orderPoints([...points, ...queue.filter((entry) => !stored.has(entry.id)).map(asPoint)])];
  let after = options.after;
  for (const title of sentences) {
    const at = after?.rank;
    const next = at === undefined ? -1 : order.findIndex((point) => compareRanks(point.content.rank, at) > 0);
    const index = next === -1 ? order.length : next;
    const place = placeAt(order, index);
    const entry: NewMoment = {
      id: options.newId(),
      title,
      // Two people who write at the same moment would otherwise choose the same place.
      rank: place.rank + options.newTail(),
      slotId: after?.slotId ?? "",
      moved: place.moved.filter((change) => stored.has(change.id)),
      open: [],
      state: "waiting",
      reason: "",
    };
    written.push(entry);
    const behind = order.findIndex((point) => compareRanks(point.content.rank, entry.rank) > 0);
    order.splice(behind === -1 ? order.length : behind, 0, asPoint(entry));
    after = after === null ? null : { rank: entry.rank, slotId: entry.slotId, title };
  }
  return { written, after };
}

/**
 * Shows a moment on its way as one of the list.
 *
 * @param entry - the moment
 * @returns the point it becomes
 */
export function asPoint(entry: NewMoment): StoryPoint {
  return {
    id: entry.id,
    content: { title: entry.title, summary: "", slotId: entry.slotId, rank: entry.rank, threads: [], people: [], flags: [], state: "idea", notes: [], serves: [] },
  };
}
