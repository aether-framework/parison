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
 * Changes of several entries of a project's tree as one change: folders, documents and files moved or deleted
 * together, as the explorer does with a selection.
 *
 * @remarks
 * Every entry is checked as a single change of it would be. One refusal refuses the whole request and nothing
 * changes; the problem document then names the entry in its members `entry` and `id` ({@link refusedEntry}).
 *
 * @packageDocumentation
 */

import { ApiError, request } from "./client.ts";
import type { ReferencingDocument } from "./files.ts";

/** What an entry of the tree is. */
export type EntryKind = "folder" | "document" | "file";

/** A folder, document or file with the version the client read. */
export interface EntryReference {
  /** What it is. */
  readonly entry: EntryKind;
  /** Its id. */
  readonly id: string;
  /** The version the client read. */
  readonly version: number;
}

/** One move of several: an entry and the folder it goes into. */
export interface EntryMove extends EntryReference {
  /** The folder it goes into, `null` for the top of the project. */
  readonly folder: string | null;
}

/** An entry after a move of several. */
export interface MovedEntry {
  /** What it is. */
  readonly entry: EntryKind;
  /** Its id. */
  readonly id: string;
  /** The folder it is in now, `null` at the top. */
  readonly folder: string | null;
  /** The folder it was in, `null` for the top; moving it back there with {@link MovedEntry.version} undoes it. */
  readonly from: string | null;
  /** Its name. */
  readonly name: string;
  /** Its version now. */
  readonly version: number;
}

/** What a deletion of several entries took. */
export interface EntriesDeleted {
  /** The id that undoes it with {@link undoEntryDeletion}, once, for a day. */
  readonly deletion: string;
  /** How many folders went, those below the chosen ones included. */
  readonly folders: number;
  /** How many documents went, those inside the chosen folders included. */
  readonly documents: number;
  /** How many files went, those inside the chosen folders included. */
  readonly files: number;
}

/** What undoing a deletion of several entries brought back. */
export interface EntriesRestored {
  /** How many folders came back. */
  readonly folders: number;
  /** How many documents came back. */
  readonly documents: number;
  /** How many files came back. */
  readonly files: number;
  /** How many of the chosen entries came back with a number added, since their name was taken meanwhile. */
  readonly renamed: number;
  /**
   * How many documents came back with values taken over, since a document they were built on was deleted after them.
   */
  readonly kept: number;
}

/** A document built on one that a deletion would take, with what would become of it. */
export interface DocumentHolder {
  /** The document. */
  readonly document: ReferencingDocument;
  /**
   * `KEEPS`: it takes over what it was given. `LOSES`: what it points at is missing afterwards. `LOCKED`: the person
   * may not change it, so it can keep nothing and the deletion stays refused.
   */
  readonly outcome: "KEEPS" | "LOSES" | "LOCKED";
}

/** A document a deletion would take although others are built on it. */
export interface HeldDocument {
  /** The document id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** Its module id. */
  readonly module: string;
  /** Its document type. */
  readonly type: string;
  /** The documents the person sees that are built on it. */
  readonly holders: readonly DocumentHolder[];
  /** Whether documents the person does not see are built on it too; the deletion then stays refused. */
  readonly others: boolean;
}

/** The problem type of a deletion refused because other documents are built on one it would take. */
export const DOCUMENT_IN_USE = "urn:parison:problem:document-in-use";

/**
 * Reads the documents a deletion was refused for because others are built on them.
 *
 * @example
 * ```ts
 * deleteEntries(projectId, entries).catch((reason: unknown) => {
 *   const held = documentsInUse(reason);   // [{ name: "Elder", holders: [...], others: false }] or null
 * });
 * ```
 *
 * @param reason - what a deletion failed with
 * @returns the documents, or `null` for any other failure and for a refusal that names none
 */
export function documentsInUse(reason: unknown): readonly HeldDocument[] | null {
  if (!(reason instanceof ApiError) || reason.type !== DOCUMENT_IN_USE) {
    return null;
  }
  const documents = (reason.body as { documents?: unknown } | undefined)?.documents;
  return Array.isArray(documents) && documents.length > 0 ? (documents as HeldDocument[]) : null;
}

/**
 * Moves several entries as one change: all of them, or none.
 *
 * @example
 * ```ts
 * const { moved } = await moveEntries(projectId, [{ entry: "document", id: cave.id, version: cave.version, folder: shared.id }]);
 * // Undo: send each one back where it came from.
 * await moveEntries(projectId, moved.map((entry) => ({ entry: entry.entry, id: entry.id, version: entry.version, folder: entry.from })));
 * ```
 *
 * @param projectId - the project id
 * @param moves - the moves, made in this order
 * @returns every entry after the move, in the order given
 */
export function moveEntries(projectId: string, moves: readonly EntryMove[]): Promise<{ readonly moved: readonly MovedEntry[] }> {
  return request("POST", `/api/v1/projects/${projectId}/entries/moves`, { moves });
}

/**
 * Deletes several entries as one deletion, a folder with everything inside it.
 *
 * @param projectId - the project id
 * @param entries - what to delete
 * @param force - delete files that documents outside the deletion use; only owners and administrators may
 * @param confirmed - the ids of the documents built on what goes that the person was shown and agreed to; each takes
 *   over what it was given, in the same step
 * @returns what went, with the id that undoes it
 * @throws `ApiError` with 409 `document-in-use` when documents that `confirmed` does not name are built on one of the
 *   entries; read it with {@link documentsInUse}
 * @throws `ApiError` with 409 `file-in-use` when documents outside the deletion use one of its files and `force` is
 *   not set; read it with `filesInUse` of the files API
 */
export function deleteEntries(projectId: string, entries: readonly EntryReference[], force: boolean = false, confirmed?: readonly string[]): Promise<EntriesDeleted> {
  return request("POST", `/api/v1/projects/${projectId}/entries/deletions`, confirmed === undefined ? { entries, force } : { entries, force, confirmedUsers: confirmed });
}

/**
 * Undoes a deletion of several entries, once, within a day.
 *
 * @param projectId - the project id
 * @param deletion - the id from {@link EntriesDeleted.deletion}
 * @returns what came back
 */
export function undoEntryDeletion(projectId: string, deletion: string): Promise<EntriesRestored> {
  return request("POST", `/api/v1/projects/${projectId}/entries/deletions/${deletion}/undo`);
}

/**
 * Reads which entry a refusal of several names.
 *
 * @param error - what a request failed with
 * @returns the entry's id, or `null` when the refusal names none
 */
export function refusedEntry(error: unknown): string | null {
  if (!(error instanceof ApiError) || typeof error.body !== "object" || error.body === null) {
    return null;
  }
  const { id } = error.body as { id?: unknown };
  return typeof id === "string" ? id : null;
}
