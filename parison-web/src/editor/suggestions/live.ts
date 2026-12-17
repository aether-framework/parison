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
 * How the live channel's word that suggestions changed reaches the shell: the project's inbox and the suggestions of
 * the documents views show.
 *
 * @packageDocumentation
 */

import type { LiveHost } from "@parison/module-sdk/host";

/** What reads suggestions again when the live channel says they changed. */
export interface SuggestionReaders {
  /** The project's inbox. */
  readonly inbox: {
    /** Reads a project's suggestions again shortly. */
    refresh(projectId: string): void;
    /** Reads every followed project's suggestions again. */
    refreshAll(): void;
  };
  /** The suggestions of the documents views show. */
  readonly documents: {
    /** Reads a document's suggestions again, if a view shows them. */
    refresh(projectId: string, documentId: string): void;
    /** Reads the suggestions of every document a view shows again. */
    refreshAll(): void;
  };
}

/**
 * Returns what the live channel calls when the server says suggestions changed.
 *
 * @remarks
 * A document's message reaches the document's suggestions and the project's inbox; a message without a document, a
 * proposed creation, reaches the inbox alone. Each only reads if someone looks at what it reads.
 *
 * @param readers - the inbox and the documents' suggestions
 * @returns the callback for the live channel's `suggestionsChanged`
 */
export function forwardSuggestionsChanged(readers: SuggestionReaders): (projectId: string, documentId: string | null) => void {
  return (projectId, documentId) => {
    if (documentId !== null) {
      readers.documents.refresh(projectId, documentId);
    }
    readers.inbox.refresh(projectId);
  };
}

/**
 * Reads every suggestion someone looks at again whenever the live channel is back after it was down.
 *
 * @remarks
 * Messages the server sent while the channel was down never arrive; reading again is the only way to learn what
 * changed meanwhile. The first connection reads nothing extra: the views read when they subscribe.
 *
 * @param live - the live channel
 * @param readers - the inbox and the documents' suggestions
 * @returns a function that stops following the channel
 */
export function refreshSuggestionsOnReconnect(live: Pick<LiveHost, "status" | "subscribeStatus">, readers: SuggestionReaders): () => void {
  let online = live.status() === "online";
  let everOnline = online;
  return live.subscribeStatus(() => {
    const now = live.status() === "online";
    if (now && !online && everOnline) {
      readers.inbox.refreshAll();
      readers.documents.refreshAll();
    }
    everOnline ||= now;
    online = now;
  });
}
