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
 * What the browser keeps of the moments a person is writing down: those the server does not have yet, and the text in
 * the field. What it reads may come from another version of this module or be damaged, and is checked.
 *
 * @packageDocumentation
 */

import { isStableId } from "@parison/module-sdk";

import type { RankChange } from "../model/points.ts";

/** How far a moment on its way is: `waiting` to be sent by itself, `refused` by the server, or `saved`. */
export type NewMomentState = "waiting" | "refused" | "saved";

/** A moment the person wrote down and the list does not have from the server yet. */
export interface NewMoment {
  /** The id its document gets. It is chosen once, so that the server never makes two moments of one sentence. */
  readonly id: string;
  /** What the person wrote. */
  readonly title: string;
  /** Its place. */
  readonly rank: string;
  /** The part of the story it goes into; empty for none. */
  readonly slotId: string;
  /** The moments that need another rank first; empty but in a very worn list. */
  readonly moved: readonly RankChange[];
  /**
   * The requests of which nobody knows yet whether they stored it. Only without any is it certain that the server does
   * not have it.
   */
  readonly open: readonly string[];
  /** How far it is. */
  readonly state: NewMomentState;
  /** What went wrong the last time, for a person; empty for nothing. A `waiting` one is sent again by itself. */
  readonly reason: string;
}

/**
 * Tells whether a moment did not get through the last time, so that its writer may want it back.
 *
 * @param entry - the moment
 * @returns whether the server refused it or its last request failed
 */
export function gotStuck(entry: NewMoment): boolean {
  return entry.state === "refused" || (entry.state === "waiting" && entry.reason !== "");
}

/**
 * Tells whether the server may have a moment although nobody heard so. Written again it would be there twice.
 *
 * @param entry - the moment
 * @returns whether the answer to one of its requests is missing
 */
export function mayBeStored(entry: NewMoment): boolean {
  return entry.open.length > 0;
}

/** The moment after which new ones go. */
export interface Anchor {
  /** Its rank. */
  readonly rank: string;
  /** The part of the story it stands in; new ones join it. */
  readonly slotId: string;
  /** What the person wrote there, to name it. */
  readonly title: string;
}

/** What the person is writing. */
export interface Typed {
  /** The text in the field. */
  readonly text: string;
  /** The moment the next one goes after; `null` for the end of the list. */
  readonly after: Anchor | null;
}

/** A field with nothing in it. */
const NOTHING_TYPED: Typed = { text: "", after: null };

/**
 * Reads a kept moment.
 *
 * @param id - its document id
 * @param text - what was kept
 * @returns the moment, or `null` if the text is none
 */
export function readMoment(id: string, text: string): NewMoment | null {
  if (!isStableId(id)) return null;
  try {
    const value = JSON.parse(text) as Partial<NewMoment>;
    if (typeof value.title !== "string" || typeof value.rank !== "string") return null;
    const moved = Array.isArray(value.moved) ? value.moved.filter((change) => typeof change.id === "string" && typeof change.rank === "string") : [];
    return {
      id,
      title: value.title,
      rank: value.rank,
      slotId: typeof value.slotId === "string" ? value.slotId : "",
      moved,
      open: Array.isArray(value.open) ? value.open.filter((request) => typeof request === "string") : [],
      state: value.state === "refused" ? "refused" : "waiting",
      reason: typeof value.reason === "string" ? value.reason : "",
    };
  } catch {
    return null;
  }
}

/**
 * Reads the kept text of the field.
 *
 * @param text - what was kept; `undefined` for nothing
 * @returns the text and its place, empty if there is none
 */
export function readTyped(text: string | undefined): Typed {
  try {
    const value = JSON.parse(text ?? "null") as Partial<Typed> | null;
    if (typeof value?.text !== "string") return NOTHING_TYPED;
    const { after } = value;
    return { text: value.text, after: typeof after?.rank === "string" && typeof after.slotId === "string" && typeof after.title === "string" ? after : null };
  } catch {
    return NOTHING_TYPED;
  }
}
