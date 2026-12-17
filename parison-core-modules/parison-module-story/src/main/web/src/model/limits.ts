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
 * The limits the server puts on the story's documents. A document over one of them is not saved at all, so the screens
 * say so before it is reached.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "@parison/module-sdk";

/** The most characters one text may have. */
export const TEXT_LIMIT = 100_000;

/** The most entries one list may have, such as the notes of a point. */
export const LIST_LIMIT = 10_000;

/** The most characters the rank of a point may have. */
export const RANK_LIMIT = 4_096;

/** What is over a limit. */
export interface OverLimit {
  /** Where it is in the document. */
  readonly path: JsonPath;
  /** Whether it is a text that is too long or a list with too many entries. */
  readonly kind: "text" | "list";
}

/** From how many characters on a field says how many are left. */
export const TEXT_NEARLY_FULL = 95_000;

/**
 * Finds the first text that is too long or list that has too many entries to be saved. While there is one, the server
 * takes nothing of the document.
 *
 * @param content - the content
 * @param path - the place of the content in the document; none for the whole document
 * @returns what is over its limit, or `null` if everything fits
 */
export function overLimit(content: unknown, path: JsonPath = []): OverLimit | null {
  if (typeof content === "string") return content.length > TEXT_LIMIT ? { path, kind: "text" } : null;
  if (typeof content !== "object" || content === null) return null;
  const list = Array.isArray(content);
  if (list && content.length > LIST_LIMIT) return { path, kind: "list" };
  for (const [key, value] of Object.entries(content)) {
    const id: unknown = typeof value === "object" && value !== null && "id" in value ? value.id : undefined;
    const found = overLimit(value, [...path, !list ? key : typeof id === "string" ? { id } : Number(key)]);
    if (found !== null) return found;
  }
  return null;
}
