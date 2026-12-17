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
 * The hooks views use to show suggestions: a project's inbox, a document's suggestions, and how a change is named.
 *
 * @packageDocumentation
 */

import type { JsonPath, Suggestion, SuggestionsState } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useSyncExternalStore } from "react";
import { useTranslation } from "react-i18next";

import { folderKeys, getFolders } from "@/api/folders";
import { getDocuments, keys } from "@/api/parison";
import { useResource } from "@/data/resource";
import { findDocument, moduleRuntime, suggestionInbox } from "@/modules/runtime/runtime";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";

import type { DescribeContext } from "./describe";
import type { InboxState, SuggestionInbox } from "./inbox";

/** Nothing known, for a host without suggestions. */
const NONE: SuggestionsState = Object.freeze({ status: "ready", suggestions: Object.freeze([]) as readonly Suggestion[] });

/**
 * Follows a project's inbox of suggestions while the component is mounted, and watches the project on the live
 * channel so the server tells about every document of it.
 *
 * @param projectId - the project
 * @returns the inbox and what it knows
 */
export function useSuggestionInbox(projectId: string): { readonly inbox: SuggestionInbox; readonly state: InboxState } {
  const inbox = suggestionInbox();
  const subscribe = useCallback((listener: () => void) => inbox.subscribe(projectId, listener), [inbox, projectId]);
  const read = useCallback(() => inbox.state(projectId), [inbox, projectId]);
  const state = useSyncExternalStore(subscribe, read, read);
  useEffect(() => {
    // Watching the project is what makes the server send its suggestion messages for documents not open here.
    const live = moduleRuntime().bridge.live?.() ?? null;
    return live === null ? undefined : live.subscribePeople(projectId, () => undefined);
  }, [projectId]);
  return { inbox, state };
}

/**
 * Counts what waits in a project's inbox: the suggestions that can be accepted and the stale ones.
 *
 * @param projectId - the project
 * @returns the counts
 */
export function useSuggestionCounts(projectId: string): { readonly open: number; readonly stale: number } {
  const { state } = useSuggestionInbox(projectId);
  return useMemo(() => {
    let open = 0;
    let stale = 0;
    for (const suggestion of state.suggestions) {
      if (suggestion.status === "OPEN") {
        open += 1;
      } else if (suggestion.status === "STALE") {
        stale += 1;
      }
    }
    return { open, stale };
  }, [state]);
}

/**
 * Follows one document's suggestions through the shell's suggestions, the same the module views read.
 *
 * @param projectId - the project
 * @param documentId - the document
 * @returns what is known of them
 */
export function useDocumentSuggestionState(projectId: string, documentId: string): SuggestionsState {
  const host = moduleRuntime().bridge.suggestions?.() ?? null;
  const subscribe = useCallback(
    (listener: () => void) => (host === null ? () => undefined : host.subscribe(projectId, documentId, listener)),
    [host, projectId, documentId],
  );
  const read = useCallback(() => (host === null ? NONE : host.state(projectId, documentId)), [host, projectId, documentId]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Returns what naming a change needs in a project: the shell's strings, the names of its documents and folders, and
 * the document types' own words for places in documents open in this tab.
 *
 * @param projectId - the project
 * @returns the context
 */
export function useDescribeContext(projectId: string): DescribeContext {
  const { t } = useTranslation();
  const documents = useResource(keys.documents(projectId), () => getDocuments(projectId));
  const folders = useResource(folderKeys.tree(projectId), () => getFolders(projectId));
  const titleOf = useDocumentTitles();
  return useMemo((): DescribeContext => {
    const byId = new Map((documents.data ?? []).map((document) => [document.id, document]));
    const folderById = new Map((folders.data?.folders ?? []).map((folder) => [folder.id, folder.name]));
    return {
      t: (key, values) => t(key, values ?? {}),
      documentName: (documentId) => {
        const document = byId.get(documentId);
        return document === undefined ? null : titleOf(document);
      },
      documentFolder: (documentId) => {
        const document = byId.get(documentId);
        return document === undefined ? undefined : (document.folder ?? null);
      },
      folderName: (folderId) => (folderId === null ? null : (folderById.get(folderId) ?? null)),
      describePlace: (documentId: string, path: JsonPath) => findDocument(documentId)?.describePlace?.(path) ?? null,
      describeEffect: (documentId, path, before, after) => findDocument(documentId)?.describeEffect?.(path, before, after) ?? null,
    };
  }, [documents.data, folders.data, titleOf, t]);
}
