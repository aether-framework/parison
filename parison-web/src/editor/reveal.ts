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
 * Asking the explorer to show a folder or a document: open the folders on the way, bring the row into view and give it
 * the focus.
 *
 * @remarks
 * The path bar's folders, "since your last visit" and a tab's "Show in explorer" ask for it from outside the explorer. On a narrow screen the
 * explorer is a sheet that is not mounted until it opens, so a request waits here until a tree of its project takes it,
 * and the frame listens to open the sheet.
 *
 * @packageDocumentation
 */

/** What a tree is asked to show: a folder, or a document in its folder. */
export interface RevealTarget {
  /** The folder, or the document's folder; `null` for a document at the top of the project. */
  readonly folderId: string | null;
  /** The document to show inside the folder; absent to show the folder itself. */
  readonly documentId?: string;
}

/** A folder or document some part of the page asked the explorer to show. */
export interface RevealRequest extends RevealTarget {
  /** The project. */
  readonly projectId: string;
}

/** The request no tree has taken yet. */
let pending: RevealRequest | null = null;

/** Who hears of new requests: the trees and the frame. */
const listeners = new Set<(request: RevealRequest) => void>();

/**
 * Asks the explorer to show a folder, or a document in its folder.
 *
 * @example
 * ```ts
 * requestReveal(project.id, folder.id); // the tree opens "Chapters" and focuses "01 Harbor"
 * requestReveal(project.id, document.folder ?? null, document.id); // ... and focuses the document inside it
 * ```
 *
 * @param projectId - the project
 * @param folderId - the folder, or the document's folder; `null` for a document at the top
 * @param documentId - the document to show; absent to show the folder itself
 */
export function requestReveal(projectId: string, folderId: string | null, documentId?: string): void {
  const request: RevealRequest = { projectId, folderId, ...(documentId === undefined ? {} : { documentId }) };
  pending = request;
  for (const listener of [...listeners]) {
    listener(request);
  }
}

/**
 * Takes the waiting request of a project, so only one tree acts on it.
 *
 * @param projectId - the project of the tree
 * @returns what to show, or `null` when nothing waits for this project
 */
export function takeReveal(projectId: string): RevealTarget | null {
  if (pending === null || pending.projectId !== projectId) {
    return null;
  }
  const { folderId, documentId } = pending;
  pending = null;
  return { folderId, ...(documentId === undefined ? {} : { documentId }) };
}

/**
 * Hears of every request from now on.
 *
 * @param listener - called with each request
 * @returns a function that stops listening
 */
export function subscribeReveal(listener: (request: RevealRequest) => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
