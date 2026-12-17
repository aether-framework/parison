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
 * The hook through which a view reads and changes its document.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useSyncExternalStore } from "react";

import type { DocumentHandle } from "../contracts/document.ts";
import type { DocumentStoreSnapshot } from "../contracts/host.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";
import { useViewScope } from "../host/bridge-helpers.ts";

/**
 * Returns the document the view is mounted for, typed by its document type; the component re-renders on every change.
 *
 * @remarks
 * The document lives in a store the shell owns and every view of the document shares: content, undo history, unsaved
 * state, saving and the local backup. A view never fetches its document and never calls the server for it.
 *
 * Saving is automatic: after 800 ms without a change, at the latest 4 s after the first unsaved change, when the view
 * unmounts, when the page is hidden and before the user switches tabs. If someone else saved in between, the store
 * merges per property and the later writer wins; the user whose change was replaced is told in a toast named with
 * `describe`. Changes are never merged across data versions.
 *
 * The store parses, names and checks the content with the options of the document type, given to `documentType`;
 * the view passes only the type. While a view is mounted, the store also re-reads the document every 30 s and when
 * the window regains focus. An error thrown by the type's `parse` or `validate` is thrown from this hook, so the
 * view's error boundary shows it, until a later parse and check succeed or the boundary's retry clears it with the
 * store's `clearFault`.
 *
 * A document whose type is stored in parts is opened with its head alone: its content here is `{ head, parts: {} }`,
 * however large the document is, and `change` is refused with a console warning, since saving that content whole
 * would remove every part. Such a view reads and changes its parts with `useDocumentParts`, `useGrid` and
 * `useObjectSet`.
 *
 * @example
 * ```tsx
 * export function TableEditor(): ReactElement {
 *   const table = useDocument(TABLE);
 *   return <Grid table={table.content} readOnly={!table.canEdit} onEdit={(update) => table.change(update)} />;
 * }
 * ```
 *
 * @typeParam T - the content of the document
 * @param type - the document type the view edits
 * @returns the handle of the document
 * @throws Error if called outside a module view, or if `type` is not the type of the mounted document
 * @category Document
 */
export function useDocument<T>(type: DocumentTypeRef<T>): DocumentHandle<T> {
  const { scope } = useViewScope("useDocument");
  const store = scope.store;
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const getSnapshot = useCallback((): DocumentStoreSnapshot => store.getSnapshot(), [store]);
  const snapshot = useSyncExternalStore(subscribe, getSnapshot, getSnapshot);

  useEffect(() => store.attachView(), [store]);

  if (snapshot.summary.module !== type.module || snapshot.summary.type !== type.name) {
    throw new Error(
      `useDocument(${type.module}/${type.name}) was called in a view of a ${snapshot.summary.module}/${snapshot.summary.type} document; pass the document type of the view.`,
    );
  }
  const fault = store.fault();
  if (fault !== null) {
    throw fault.error;
  }
  // The store parsed the content with the type's options, so the handle holds content of the view's type.
  return snapshot.handle as DocumentHandle<T>;
}
