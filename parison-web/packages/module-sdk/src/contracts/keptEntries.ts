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
 * The contract of `useKeptEntries`: a list of a document, its entries as shown, and the question about one someone
 * else deleted while the person worked in it.
 *
 * @packageDocumentation
 */

import type { ReactElement, ReactNode } from "react";

import type { ChangeOptions, ChangeOutcome, JsonPath } from "./document.ts";
import type { UserReferenceView } from "./protocol.ts";

/**
 * A list of a document, as given to {@link useKeptEntries}.
 *
 * @typeParam T - the content of the document
 * @typeParam E - an entry of the list
 * @category Document
 */
export interface EntryList<T, E extends object> {
  /** The place of the list in the content, such as `["flags"]`. */
  readonly path: JsonPath;
  /** Reads the list from a content; an empty list where the content has none. */
  readonly read: (content: T) => readonly E[];
  /**
   * The property that tells the entries apart, the same the document type matches the list by.
   *
   * @defaultValue `"id"`
   */
  readonly idKey?: keyof E & string;
  /**
   * The React key of an entry, for a list whose entries can be given another id while the person types it.
   *
   * @defaultValue the entry's id
   */
  readonly rowKey?: (entry: E) => string;
}

/**
 * The question about an entry someone else deleted while the person worked in it.
 *
 * @remarks
 * Someone else can bring the entry back before the person answered, with an undo or because they kept it too. The row
 * then goes on showing the person's version, and the question is which of the two versions stays:
 * {@link RemovedEntry.returned}.
 *
 * @category Document
 */
export interface RemovedEntry {
  /** Who deleted it or, once it is back, who saved the other version; `null` while that is not known. */
  readonly by: UserReferenceView | null;
  /** Whether the document has the entry again, in someone else's version. */
  readonly returned: boolean;
  /** Brings the entry back, at its place and with what the person typed; in place of the other version if there is one. */
  readonly keep: () => void;
  /** Leaves it deleted, or takes the other version; what the person typed goes with it. */
  readonly letGo: () => void;
}

/**
 * An entry to show, from {@link useKeptEntries}.
 *
 * @typeParam T - the content of the document
 * @typeParam E - an entry of the list
 * @category Document
 */
export interface KeptEntry<T, E extends object> {
  /** The React key of its row. */
  readonly key: string;
  /** The entry, with what the person typed since when someone else deleted it. */
  readonly entry: E;
  /** The open question when someone else deleted the entry, also after they brought it back; otherwise `null`. */
  readonly removed: RemovedEntry | null;
  /** Changes the document as `DocumentHandle.change` does; for a deleted entry, changes what the person keeps of it. */
  readonly change: (update: (content: T) => T, options?: ChangeOptions) => ChangeOutcome;
  /** The ref of the row's element, by which the hook knows whether the person types in it. */
  readonly ref: (element: HTMLElement | null) => void;
  /**
   * Wraps the row's fields, so that their open {@link useDraft | drafts} keep the entry too. A list inside an entry of
   * another list keeps both: its drafts count for every entry around.
   */
  readonly scope: (fields: ReactNode) => ReactElement;
}
