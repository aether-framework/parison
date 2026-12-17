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
 * What a field has to know about its place in a document that others change too: which open choice holds the person's
 * text, and whether the element the text is in, such as a note, is still there.
 *
 * @packageDocumentation
 */

import { conflictsAt } from "@parison/module-sdk";
import type { ChangeOptions, DocumentConflict, DocumentHandle, DocumentHistory, JsonPath } from "@parison/module-sdk";

/**
 * Reads the value at a place.
 *
 * @param content - the content
 * @param path - the place
 * @returns the value, or `undefined` if the place is not there
 */
export function valueAt(content: unknown, path: JsonPath): unknown {
  let value = content;
  for (const segment of path) {
    if (typeof value !== "object" || value === null) return undefined;
    if (typeof segment !== "object") value = Object.hasOwn(value, segment) ? (value as Record<string | number, unknown>)[segment] : undefined;
    else if (Array.isArray(value)) value = value.find((element: unknown) => valueAt(element, [segment.key ?? "id"]) === segment.id);
    else return undefined;
  }
  return value;
}

/**
 * Finds the element on the way to a place that is not there anymore, such as the note of a text.
 *
 * @param content - the content
 * @param path - the place
 * @returns the path of the outermost missing element, or `null` if every element on the way is there
 */
export function missingElement(content: unknown, path: JsonPath): JsonPath | null {
  const at = path.findIndex((segment, index) => typeof segment === "object" && valueAt(content, path.slice(0, index + 1)) === undefined);
  return at === -1 ? null : path.slice(0, at + 1);
}

/**
 * Finds the open choice that holds what the person wrote at a place: one about the text itself, or one about what the
 * text is in. When a colleague removes a note, the choice is about the note, with the person's text inside it.
 *
 * @remarks
 * A choice between two orders of a list holds no text: its elements can still be edited, so it does not count.
 *
 * @param conflicts - the open choices of the document
 * @param path - the place of the text
 * @returns the choice, or `undefined` for none
 */
export function holdingConflict(conflicts: readonly DocumentConflict[], path: JsonPath): DocumentConflict | undefined {
  return conflictsAt(conflicts, path).find((entry) => entry.path.length <= path.length && !onlyOrder(entry));
}

/**
 * Tells whether a choice is about nothing but the order of a list.
 *
 * @param conflict - the choice
 * @returns `true` if both versions hold the very same elements
 */
function onlyOrder({ mine, theirs }: DocumentConflict): boolean {
  return Array.isArray(mine) && Array.isArray(theirs) && mine.length === theirs.length && mine.every((element) => theirs.includes(element));
}

/**
 * Names the state of the undo history, to tell the person's own steps from what colleagues change: only the person's
 * own change, undo or redo gives the history another state.
 *
 * @param history - the history of the document
 * @returns the state, to compare with an earlier one
 */
export function historyState({ canUndo, canRedo, undoLabel, redoLabel }: DocumentHistory): string {
  return JSON.stringify([canUndo, canRedo, undoLabel ?? null, redoLabel ?? null]);
}

/** A text in a document, as the field that shows it knows it. */
export interface PlacedText<T> {
  /** The place of the text. */
  readonly path: JsonPath;
  /** The content as the field last showed it while the text was still in it. */
  readonly seen: T;
  /** Returns the content with another text at the place, everything else kept. */
  readonly write: (content: T, text: string) => T;
}

/**
 * Returns the content a field reads its text from: the person's own version. If what the text is in is not there
 * anymore, it is what is saved, when only the person removed it, and else what the field showed last.
 *
 * @typeParam T - the content of the document
 * @param document - the document
 * @param place - the text
 * @returns the content
 */
export function shownContent<T>(document: DocumentHandle<T>, { path, seen }: Pick<PlacedText<T>, "path" | "seen">): T {
  if (missingElement(document.held, path) === null) return document.held;
  return missingElement(document.content, path) === null ? document.content : seen;
}

/**
 * Takes what the person types in a field. It goes into the document; into the person's version, while a choice about
 * the place is open; and into a new choice, if a colleague removed what the text is in.
 *
 * @typeParam T - the content of the document
 * @param document - the document
 * @param place - the text
 * @param next - the text as it is now
 * @param options - how the change is named and joined in the undo history
 * @returns `false` if the text was not taken: the document is read-only, or a lock holds the place, which a message says
 */
export function typeText<T>(document: DocumentHandle<T>, place: PlacedText<T>, next: string, options: ChangeOptions): boolean {
  const { path, write } = place;
  if (!document.canEdit) return false;
  const base = shownContent(document, place);
  const conflict = holdingConflict(document.conflicts, path);
  const gone = missingElement(document.held, path);
  if (conflict !== undefined) conflict.setMine(conflict.path.length === path.length ? next : valueAt(write(base, next), conflict.path));
  else if (gone !== null) return document.hold(gone, valueAt(write(base, next), gone));
  else {
    const outcome = document.change((content) => write(content, next), options);
    return outcome === "applied" || outcome === "unchanged";
  }
  return true;
}
