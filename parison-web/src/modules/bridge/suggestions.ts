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
 * The shell's side of suggestions: reads a document's suggestions from the server when a view shows them, keeps them
 * per document, and reads again after a decision or whenever the shell learns they changed.
 *
 * @packageDocumentation
 */

import type { HostSuggestions, Suggestion, SuggestionAcceptance, SuggestionsState } from "@parison/module-sdk";

import { acceptCallSuggestions, acceptSuggestion, clearStaleSuggestions, getDocumentSuggestions, rejectSuggestion } from "../../api/suggestions.ts";

/** The requests the suggestions are made of; the server's by default, a fake in tests. */
export interface SuggestionRequests {
  /** Reads a document's open and stale suggestions. */
  readonly list: (projectId: string, documentId: string) => Promise<readonly Suggestion[]>;
  /** Accepts one. */
  readonly accept: (projectId: string, id: string) => Promise<SuggestionAcceptance>;
  /** Rejects one. */
  readonly reject: (projectId: string, id: string) => Promise<void>;
  /** Accepts every open one of a call in a document. */
  readonly acceptAll: (projectId: string, documentId: string, callId: string) => Promise<Readonly<Record<string, SuggestionAcceptance>>>;
  /** Rejects every stale one of a document at once and says how many. */
  readonly clearStale: (projectId: string, documentId: string) => Promise<number>;
}

/** The requests against the real server. */
export const SERVER_SUGGESTIONS: SuggestionRequests = {
  list: getDocumentSuggestions,
  accept: acceptSuggestion,
  reject: rejectSuggestion,
  acceptAll: acceptCallSuggestions,
  clearStale: clearStaleSuggestions,
};

/** The shell's suggestions, with the way to tell them a document's suggestions changed. */
export interface ShellSuggestions extends HostSuggestions {
  /**
   * Reads a document's suggestions again if a view shows them, after the live channel or a save said they changed.
   *
   * @param projectId - the project
   * @param documentId - the document
   */
  refresh(projectId: string, documentId: string): void;
  /**
   * Reads the suggestions of every document a view shows again, as after the live channel was back: messages sent
   * while it was down never arrived.
   */
  refreshAll(): void;
  /**
   * Rejects every stale suggestion of a document at once.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @returns how many were rejected
   */
  clearStale(projectId: string, documentId: string): Promise<number>;
}

/** What else is told when the shell's suggestions change. */
export interface ShellSuggestionsOptions {
  /**
   * Called after every decision made here, settled or failed, so the project's inbox reads its suggestions again.
   *
   * @param projectId - the project the decision was made in
   */
  readonly decided?: (projectId: string) => void;
}

/** What is kept per document. */
interface Entry {
  /** The state views read. */
  state: SuggestionsState;
  /** The listeners. */
  readonly listeners: Set<() => void>;
  /** Counts the reads, so an older answer never replaces a newer one. */
  sequence: number;
}

/** Before the first answer. */
const LOADING: SuggestionsState = Object.freeze({ status: "loading", suggestions: Object.freeze([]) as readonly Suggestion[] });

/**
 * Creates the shell's suggestions.
 *
 * @remarks
 * A document's suggestions are read when its first listener subscribes and forgotten when its last one leaves. A
 * failed read keeps what was known and says `failed`; the next decision or refresh reads again. Every decision reads
 * the document's suggestions again, so one that turned stale or was taken by someone else meanwhile shows as it is.
 *
 * @param requests - the requests, the server's by default
 * @param options - who else hears of decisions
 * @returns the suggestions
 */
export function createShellSuggestions(requests: SuggestionRequests = SERVER_SUGGESTIONS, options: ShellSuggestionsOptions = {}): ShellSuggestions {
  const entries = new Map<string, Entry>();
  const keyOf = (projectId: string, documentId: string): string => `${projectId}\u0000${documentId}`;
  const read = (projectId: string, documentId: string): void => {
    const entry = entries.get(keyOf(projectId, documentId));
    if (entry === undefined) {
      return;
    }
    entry.sequence += 1;
    const asked = entry.sequence;
    requests.list(projectId, documentId).then(
      (suggestions) => {
        if (entry.sequence === asked) {
          entry.state = Object.freeze({ status: "ready", suggestions: Object.freeze([...suggestions]) });
          entry.listeners.forEach((listener) => listener());
        }
      },
      () => {
        if (entry.sequence === asked) {
          entry.state = Object.freeze({ status: "failed", suggestions: entry.state.suggestions });
          entry.listeners.forEach((listener) => listener());
        }
      },
    );
  };
  // The document of a suggestion is not known from its id alone: every document shown is read again after a decision.
  const readAll = (projectId: string | null): void => {
    for (const key of [...entries.keys()]) {
      const [project, documentId] = key.split("\u0000");
      if (project !== undefined && documentId !== undefined && (projectId === null || project === projectId)) {
        read(project, documentId);
      }
    }
  };
  const decided = (projectId: string): void => {
    readAll(projectId);
    options.decided?.(projectId);
  };
  return {
    state: (projectId, documentId) => entries.get(keyOf(projectId, documentId))?.state ?? LOADING,
    subscribe(projectId, documentId, listener) {
      const key = keyOf(projectId, documentId);
      let entry = entries.get(key);
      const first = entry === undefined;
      if (entry === undefined) {
        entry = { state: LOADING, listeners: new Set(), sequence: 0 };
        entries.set(key, entry);
      }
      const subscribed = entry;
      const own = (): void => listener();
      subscribed.listeners.add(own);
      if (first) {
        read(projectId, documentId);
      }
      return () => {
        subscribed.listeners.delete(own);
        if (subscribed.listeners.size === 0 && entries.get(key) === subscribed) {
          entries.delete(key);
        }
      };
    },
    async accept(projectId, id) {
      try {
        return await requests.accept(projectId, id);
      } finally {
        decided(projectId);
      }
    },
    async reject(projectId, id) {
      try {
        await requests.reject(projectId, id);
      } finally {
        decided(projectId);
      }
    },
    async acceptAll(projectId, documentId, callId) {
      try {
        return await requests.acceptAll(projectId, documentId, callId);
      } finally {
        read(projectId, documentId);
        options.decided?.(projectId);
      }
    },
    async clearStale(projectId, documentId) {
      try {
        return await requests.clearStale(projectId, documentId);
      } finally {
        read(projectId, documentId);
        options.decided?.(projectId);
      }
    },
    refresh: read,
    refreshAll: () => readAll(null),
  };
}
