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
 * The project's inbox of suggestions: every change agents proposed in a project, read from the server while someone
 * looks at it, read again when the live channel says they changed, and decided one by one or a whole run at a time.
 *
 * @packageDocumentation
 */

import type { HostClock, Suggestion, SuggestionAcceptance } from "@parison/module-sdk";

import {
  acceptCallSuggestions,
  acceptSuggestion,
  clearStaleSuggestions,
  getProjectSuggestions,
  rejectCallSuggestions,
  rejectSuggestion,
} from "../../api/suggestions.ts";

/** The requests the inbox is made of; the server's by default, a fake in tests. */
export interface InboxRequests {
  /** Reads the project's open and stale suggestions, oldest first. */
  readonly list: (projectId: string) => Promise<readonly Suggestion[]>;
  /** Accepts one. */
  readonly accept: (projectId: string, id: string) => Promise<SuggestionAcceptance>;
  /** Rejects one, open or stale. */
  readonly reject: (projectId: string, id: string) => Promise<void>;
  /** Accepts every open one of a tool call in the project, each on its own. */
  readonly acceptCall: (projectId: string, callId: string) => Promise<Readonly<Record<string, SuggestionAcceptance>>>;
  /** Rejects every open and stale one of a tool call in the project and says how many. */
  readonly rejectCall: (projectId: string, callId: string) => Promise<number>;
  /** Rejects every stale one of the project and says how many. */
  readonly clearStale: (projectId: string) => Promise<number>;
}

/** The requests against the real server. */
export const SERVER_INBOX: InboxRequests = {
  list: (projectId) => getProjectSuggestions(projectId),
  accept: acceptSuggestion,
  reject: rejectSuggestion,
  acceptCall: (projectId, callId) => acceptCallSuggestions(projectId, null, callId),
  rejectCall: (projectId, callId) => rejectCallSuggestions(projectId, null, callId),
  clearStale: (projectId) => clearStaleSuggestions(projectId, null),
};

/** What the inbox knows of a project's suggestions. */
export interface InboxState {
  /** `loading` until the first read answers, `failed` while the last read could not be made. */
  readonly status: "loading" | "ready" | "failed";
  /** The open and stale suggestions, oldest first; what was known before, while a read fails. */
  readonly suggestions: readonly Suggestion[];
}

/**
 * What became of accepting a whole run.
 */
export interface RunAcceptance {
  /** How many were applied. */
  readonly accepted: number;
  /** How many had gone out of date and were left as they are. */
  readonly stale: number;
  /** How many the server refused, with the first reason. */
  readonly refused: number;
  /** The first refusal's reason, or `null` without one. */
  readonly reason: string | null;
}

/**
 * The inbox of every project someone looks at.
 */
export interface SuggestionInbox {
  /**
   * Returns what is known of a project's suggestions; the same object until they change.
   *
   * @param projectId - the project
   * @returns the state
   */
  state(projectId: string): InboxState;
  /**
   * Follows a project's suggestions; the first listener starts the read, the last one ends following them.
   *
   * @param projectId - the project
   * @param listener - called after the state changed
   * @returns a function that stops listening
   */
  subscribe(projectId: string, listener: () => void): () => void;
  /**
   * Reads a project's suggestions again shortly, if someone follows them: the live channel said they changed.
   *
   * @remarks
   * Messages that arrive close together, as when an agent proposes many changes in one call, lead to one read.
   *
   * @param projectId - the project
   */
  refresh(projectId: string): void;
  /** Reads every followed project's suggestions again, as after the live channel was back. */
  refreshAll(): void;
  /**
   * Accepts one suggestion; a suggestion the inbox knows as stale is never sent, it is reported stale at once.
   *
   * @param projectId - the project
   * @param suggestion - the suggestion, as the inbox showed it
   * @returns what became of it
   * @throws Error when the server could not be reached
   */
  accept(projectId: string, suggestion: Suggestion): Promise<SuggestionAcceptance>;
  /**
   * Rejects one suggestion, open or stale.
   *
   * @param projectId - the project
   * @param id - the suggestion
   * @returns a promise that settles when it is rejected
   * @throws Error when the server could not be reached or refused
   */
  reject(projectId: string, id: string): Promise<void>;
  /**
   * Accepts every open suggestion of one run, each on its own: those whose base still holds are applied, the others
   * turn stale.
   *
   * @param projectId - the project
   * @param callId - the run's tool call
   * @returns the counts
   * @throws Error when the server could not be reached or refused
   */
  acceptRun(projectId: string, callId: string): Promise<RunAcceptance>;
  /**
   * Rejects every suggestion of one run.
   *
   * @param projectId - the project
   * @param callId - the run's tool call
   * @returns how many were rejected
   * @throws Error when the server could not be reached or refused
   */
  rejectRun(projectId: string, callId: string): Promise<number>;
  /**
   * Rejects every stale suggestion of the project at once.
   *
   * @param projectId - the project
   * @returns how many were rejected
   * @throws Error when the server could not be reached or refused
   */
  clearStale(projectId: string): Promise<number>;
}

/** The options of {@link createSuggestionInbox}. */
export interface SuggestionInboxOptions {
  /** The requests; the server's by default. */
  readonly requests?: InboxRequests;
  /** The clock that delays the reads live messages ask for; the browser's timers by default. */
  readonly clock?: Pick<HostClock, "schedule">;
  /**
   * Called after every decision made in the inbox, with the documents it touched, so the document views read their
   * suggestions again at once.
   *
   * @param projectId - the project
   * @param documentIds - the documents, `null` for a whole run or the project's stale suggestions
   */
  readonly decided?: (projectId: string, documentIds: readonly string[] | null) => void;
}

/** How long the inbox waits after a live message before it reads, so a burst of messages makes one read. */
export const INBOX_REFRESH_DELAY_MS = 120;

/** What is kept per project. */
interface Entry {
  /** The state views read. */
  state: InboxState;
  /** The listeners. */
  readonly listeners: Set<() => void>;
  /** Counts the reads, so an older answer never replaces a newer one. */
  sequence: number;
  /** Cancels the delayed read a live message asked for, or `null`. */
  pending: (() => void) | null;
}

/** Before the first answer. */
const LOADING: InboxState = Object.freeze({ status: "loading", suggestions: Object.freeze([]) as readonly Suggestion[] });

/** The browser's timers. */
const TIMERS: Pick<HostClock, "schedule"> = {
  schedule(callback, delayMs) {
    const timer = setTimeout(callback, delayMs);
    return () => clearTimeout(timer);
  },
};

/**
 * Creates the inbox.
 *
 * @remarks
 * A project's suggestions are read when its first listener subscribes and forgotten when its last one leaves. Every
 * read is numbered, and only the answer of the latest read counts: an answer that took longer than a later one can
 * never bring back a suggestion that was decided or turned stale meanwhile. A failed read keeps what was known and
 * says `failed`; the next message or decision reads again. Every decision reads again, settled or failed, so a
 * suggestion that turned stale or was decided by someone else shows as it is.
 *
 * @param options - the requests, the clock and who else hears of decisions
 * @returns the inbox
 */
export function createSuggestionInbox(options: SuggestionInboxOptions = {}): SuggestionInbox {
  const requests = options.requests ?? SERVER_INBOX;
  const clock = options.clock ?? TIMERS;
  const entries = new Map<string, Entry>();
  const tell = (entry: Entry): void => {
    for (const listener of [...entry.listeners]) {
      listener();
    }
  };
  const read = (projectId: string): void => {
    const entry = entries.get(projectId);
    if (entry === undefined) {
      return;
    }
    entry.pending?.();
    entry.pending = null;
    entry.sequence += 1;
    const asked = entry.sequence;
    requests.list(projectId).then(
      (suggestions) => {
        if (entries.get(projectId) === entry && entry.sequence === asked) {
          entry.state = Object.freeze({ status: "ready", suggestions: Object.freeze([...suggestions]) });
          tell(entry);
        }
      },
      () => {
        if (entries.get(projectId) === entry && entry.sequence === asked) {
          entry.state = Object.freeze({ status: "failed", suggestions: entry.state.suggestions });
          tell(entry);
        }
      },
    );
  };
  const decided = (projectId: string, documentIds: readonly string[] | null): void => {
    read(projectId);
    options.decided?.(projectId, documentIds);
  };
  /**
   * Runs a decision and reads again afterwards, whatever its outcome.
   *
   * @param projectId - the project
   * @param documentIds - the documents it touches, or `null` for several
   * @param decision - the request
   * @returns its answer
   */
  const deciding = async <T>(projectId: string, documentIds: readonly string[] | null, decision: () => Promise<T>): Promise<T> => {
    try {
      return await decision();
    } finally {
      decided(projectId, documentIds);
    }
  };
  const known = (projectId: string, id: string): Suggestion | undefined =>
    entries.get(projectId)?.state.suggestions.find((each) => each.id === id);
  return {
    state: (projectId) => entries.get(projectId)?.state ?? LOADING,
    subscribe(projectId, listener) {
      let entry = entries.get(projectId);
      const first = entry === undefined;
      if (entry === undefined) {
        entry = { state: LOADING, listeners: new Set(), sequence: 0, pending: null };
        entries.set(projectId, entry);
      }
      const subscribed = entry;
      const own = (): void => listener();
      subscribed.listeners.add(own);
      if (first) {
        read(projectId);
      }
      return () => {
        subscribed.listeners.delete(own);
        if (subscribed.listeners.size === 0 && entries.get(projectId) === subscribed) {
          subscribed.pending?.();
          entries.delete(projectId);
        }
      };
    },
    refresh(projectId) {
      const entry = entries.get(projectId);
      if (entry === undefined || entry.pending !== null) {
        return;
      }
      entry.pending = clock.schedule(() => {
        entry.pending = null;
        read(projectId);
      }, INBOX_REFRESH_DELAY_MS);
    },
    refreshAll() {
      for (const projectId of [...entries.keys()]) {
        read(projectId);
      }
    },
    async accept(projectId, suggestion) {
      // What the inbox last read wins over the caller's copy: a suggestion known stale is never sent.
      const latest = known(projectId, suggestion.id) ?? suggestion;
      if (latest.status === "STALE") {
        return { status: "stale" };
      }
      return deciding(projectId, latest.documentId === null ? null : [latest.documentId], () => requests.accept(projectId, latest.id));
    },
    reject(projectId, id) {
      const documentId = known(projectId, id)?.documentId ?? null;
      return deciding(projectId, documentId === null ? null : [documentId], () => requests.reject(projectId, id));
    },
    acceptRun(projectId, callId) {
      return deciding(projectId, null, async () => {
        const results = Object.values(await requests.acceptCall(projectId, callId));
        const refused = results.filter((result) => result.status === "refused");
        const first = refused[0];
        return {
          accepted: results.filter((result) => result.status === "accepted").length,
          stale: results.filter((result) => result.status === "stale").length,
          refused: refused.length,
          reason: first?.status === "refused" ? first.reason : null,
        };
      });
    },
    rejectRun(projectId, callId) {
      return deciding(projectId, null, () => requests.rejectCall(projectId, callId));
    },
    clearStale(projectId) {
      return deciding(projectId, null, () => requests.clearStale(projectId));
    },
  };
}
