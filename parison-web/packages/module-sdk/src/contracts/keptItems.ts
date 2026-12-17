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
 * The contract of `useKeptItems`: a list a controlled editor is given, its entries as shown, and what the editor does
 * to bring back one that someone else deleted while the person worked in it.
 *
 * @packageDocumentation
 */

import type { KeptEntry } from "./keptEntries.ts";

/**
 * How {@link useKeptItems} tells the entries apart and brings one back.
 *
 * @typeParam E - an entry of the list
 * @category Document
 */
export interface KeptItemOptions<E extends object> {
  /**
   * The key of an entry, which stays the same while the entry changes.
   *
   * @defaultValue the entry's `id`
   */
  readonly keyOf?: (entry: E) => string;
  /**
   * Puts an entry back into the list, through the editor's normal change path; over the entry with the same key when
   * the list has one again.
   *
   * @param entry - the entry with what the person typed
   * @param at - the place in the list it goes to
   * @returns `false`, at once or as a promise, when it was not stored: the question then stays. Anything else when it
   *   was
   */
  readonly restore: (entry: E, at: number) => unknown;
  /**
   * The place under which the entries waiting for an answer stay with the document, as a key of {@link useDraft}, so
   * that leaving the tab or section does not lose them. Unique within the document; read once, when the list mounts.
   *
   * @defaultValue absent: the entries wait only while the list is on the page
   */
  readonly place?: string | undefined;
}

/**
 * An entry to show, from {@link useKeptItems}.
 *
 * @typeParam E - an entry of the list
 * @category Document
 */
export interface KeptItem<E extends object> extends Pick<KeptEntry<never, E>, "key" | "entry" | "removed" | "ref" | "scope"> {
  /**
   * Takes the changed entry while its question is open; `null` for every other entry, which is changed through the
   * editor's normal change path.
   */
  readonly change: ((next: E) => void) | null;
}
