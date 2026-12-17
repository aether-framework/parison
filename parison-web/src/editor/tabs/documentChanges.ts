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
 * What the editor refreshes after a document was created, renamed or deleted, and where the editor goes when the
 * open document is gone.
 *
 * @packageDocumentation
 */

import { keys } from "@/api/parison";
import { invalidate } from "@/data/resource";

/** Where the open tabs of a project are remembered in this browser; the editor's tabs write it. */
const TABS_KEY = "parison.tabs.";

/**
 * Marks everything stale that names a project's documents: the project's document list, the recently opened
 * documents and the latest changes, so no list keeps an old name or a deleted document.
 *
 * @example
 * ```ts
 * await renameDocument(projectId, id, name, version);
 * documentsChanged(projectId);
 * ```
 *
 * @param projectId - the project whose documents changed
 */
export function documentsChanged(projectId: string): void {
  invalidate(keys.documents(projectId));
  invalidate(keys.recentDocuments);
  invalidate(keys.changes);
}

/**
 * Finds the document the editor shows when a document that is open in a tab goes away: the tab after it, else the
 * one before it, as closing the tab would.
 *
 * @remarks
 * The tabs are read from this browser's storage, where the editor keeps them; tabs of documents that no longer exist
 * are skipped. Without storage, or when the document had no tab, there is no neighbor.
 *
 * @example
 * ```ts
 * const next = neighborTab(projectId, deleted.id, new Set(documents.map((document) => document.id)));
 * navigate(next === null ? `/projects/${projectId}` : `/projects/${projectId}/documents/${next}`);
 * ```
 *
 * @param projectId - the project
 * @param documentId - the document that goes away
 * @param existing - the ids of the documents that still exist, the one going away among them or not
 * @returns the id of the neighbor's document, or `null` if there is none
 */
export function neighborTab(projectId: string, documentId: string, existing: ReadonlySet<string>): string | null {
  let stored: unknown;
  try {
    stored = JSON.parse(window.localStorage.getItem(TABS_KEY + projectId) ?? "[]");
  } catch {
    return null;
  }
  if (!Array.isArray(stored)) {
    return null;
  }
  const open = stored.filter((id): id is string => typeof id === "string" && (id === documentId || existing.has(id)));
  const index = open.indexOf(documentId);
  if (index < 0) {
    return null;
  }
  const rest = open.filter((id) => id !== documentId);
  return rest[Math.min(index, rest.length - 1)] ?? null;
}
