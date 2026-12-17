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
 * The shell's problem lists: what the server lists for a project and its documents, read when followed and again
 * after every store.
 *
 * @packageDocumentation
 */

import type { HostProblems, ListedProblem, ProblemListing } from "@parison/module-sdk";
import type { HostClock } from "@parison/module-sdk/host";

/** One answer of the server: the problems and whether a check has not yet seen the latest stored state. */
export interface ProblemAnswer {
  /** The problems, in the server's order. */
  readonly problems: readonly ListedProblem[];
  /** Whether a check has not yet seen the latest stored state. */
  readonly checking: boolean;
}

/** How the lists are read. */
export interface ProblemRequests {
  /**
   * Reads a list.
   *
   * @param projectId - the project
   * @param documentId - one document, or `null` for the whole project
   * @param signal - aborts the read when a newer one replaces it
   * @returns a promise of the answer; it rejects with a {@link GoneError} when the person may not see the document
   *   (or the project) any more, and with any other error when the server could not be asked
   */
  read(projectId: string, documentId: string | null, signal: AbortSignal): Promise<ProblemAnswer>;
}

/**
 * The read's answer when the document or project is not there for the person: deleted, or hidden from them.
 *
 * @remarks
 * The list empties at once: nothing the person may no longer see stays on screen.
 */
export class GoneError extends Error {
  /**
   * Creates the error.
   */
  constructor() {
    super("The document is not there for this person.");
    this.name = "GoneError";
  }
}

/**
 * The pauses before reading a list again while the server says a check is still running, in milliseconds; after the
 * last, the list waits for the next store or follower.
 *
 * @remarks
 * The server's checks wait a moment after a store and then take up to a few seconds; the pauses grow so a long check
 * costs a handful of reads, not a stream.
 */
export const PROBLEM_RETRY_DELAYS_MS: readonly number[] = Object.freeze([250, 500, 1000, 2000, 4000, 8000]);

/** The shell's problem lists: the host's side, and the calls that say when to read again. */
export interface ProblemStore extends HostProblems {
  /**
   * Says that a document of a project was stored: every followed list of the project is read again, every other one
   * is read when it is followed next. A store can change the problems of other documents too, such as references
   * to what it removed.
   *
   * @param projectId - the project
   * @param documentId - the stored document
   */
  stored(projectId: string, documentId: string): void;
  /** Reads every followed list again, as after a reconnect or when the window comes back; the others on following. */
  refreshAll(): void;
}

/** Options of {@link createProblemStore}. */
export interface ProblemStoreOptions {
  /** How lists are read. */
  readonly requests: ProblemRequests;
  /**
   * The timers for reading again while checks run.
   *
   * @defaultValue the browser's timers
   */
  readonly clock?: Pick<HostClock, "schedule">;
}

/** One list. */
interface Entry {
  state: ProblemListing;
  readonly listeners: Set<() => void>;
  /** The number of the newest read; an answer of an older one is dropped. */
  sequence: number;
  /** Aborts the read under way. */
  controller: AbortController | null;
  /** Cancels the timer that reads again. */
  timer: (() => void) | null;
  /** How many reads in a row answered that a check runs. */
  checkingReads: number;
  /** Whether the list may be out of date and must be read when it is followed next. */
  stale: boolean;
}

/** Nothing known yet. */
const LOADING: ProblemListing = Object.freeze({ status: "loading", problems: Object.freeze([]) as readonly ListedProblem[], checking: false });

/** The list of a document that is not there for the person. */
const GONE: ProblemListing = Object.freeze({ status: "ready", problems: Object.freeze([]) as readonly ListedProblem[], checking: false });

/** The browser's timers. */
const TIMERS: Pick<HostClock, "schedule"> = {
  schedule(callback, delayMs) {
    const timer = setTimeout(callback, delayMs);
    return () => clearTimeout(timer);
  },
};

/**
 * Names a list.
 *
 * @param projectId - the project
 * @param documentId - the document, or `null`
 * @returns the key
 */
function keyOf(projectId: string, documentId: string | null): string {
  return `${projectId}\u0000${documentId ?? ""}`;
}

/**
 * Creates the problem lists.
 *
 * @remarks
 * Each answer replaces its list whole, so a problem the server stopped listing, as one of a document that a folder
 * now hides, is gone with the next answer. Only the answer of the newest read counts: a slow answer that arrives
 * after a newer one is dropped. A failed read keeps the last list and says `failed`; a read the server answers with
 * "not there" empties the list. While the server says a check runs, the list is read again after each of
 * {@link PROBLEM_RETRY_DELAYS_MS}, then it waits for the next store.
 *
 * @param options - how lists are read, and the timers
 * @returns the store
 */
export function createProblemStore(options: ProblemStoreOptions): ProblemStore {
  const clock = options.clock ?? TIMERS;
  const entries = new Map<string, Entry & { readonly projectId: string; readonly documentId: string | null }>();

  const tell = (entry: Entry): void => {
    for (const listener of [...entry.listeners]) {
      listener();
    }
  };

  const settleInto = (entry: Entry, state: ProblemListing): void => {
    entry.state = state;
    tell(entry);
  };

  const read = (entry: Entry & { readonly projectId: string; readonly documentId: string | null }): void => {
    entry.timer?.();
    entry.timer = null;
    entry.controller?.abort();
    const controller = new AbortController();
    entry.controller = controller;
    entry.stale = false;
    entry.sequence += 1;
    const asked = entry.sequence;
    const current = (): boolean => entry.sequence === asked && !controller.signal.aborted;
    let request: Promise<ProblemAnswer>;
    try {
      request = options.requests.read(entry.projectId, entry.documentId, controller.signal);
    } catch (error) {
      request = Promise.reject(error instanceof Error ? error : new Error(String(error)));
    }
    request.then(
      (answer) => {
        if (!current()) {
          return;
        }
        entry.controller = null;
        settleInto(entry, Object.freeze({ status: "ready", problems: Object.freeze([...answer.problems]), checking: answer.checking }));
        if (!answer.checking) {
          entry.checkingReads = 0;
          return;
        }
        const delay = PROBLEM_RETRY_DELAYS_MS[entry.checkingReads];
        entry.checkingReads += 1;
        if (delay !== undefined && entry.listeners.size > 0) {
          entry.timer = clock.schedule(() => {
            entry.timer = null;
            read(entry);
          }, delay);
        }
      },
      (error: unknown) => {
        if (!current()) {
          return;
        }
        entry.controller = null;
        entry.checkingReads = 0;
        settleInto(entry, error instanceof GoneError ? GONE : Object.freeze({ status: "failed", problems: entry.state.problems, checking: false }));
      },
    );
  };

  const fresh = (entry: Entry & { readonly projectId: string; readonly documentId: string | null }): void => {
    entry.checkingReads = 0;
    if (entry.listeners.size > 0) {
      read(entry);
    } else {
      entry.stale = true;
    }
  };

  return {
    state(projectId, documentId) {
      return entries.get(keyOf(projectId, documentId))?.state ?? LOADING;
    },
    subscribe(projectId, documentId, listener) {
      const key = keyOf(projectId, documentId);
      let entry = entries.get(key);
      if (entry === undefined) {
        entry = { projectId, documentId, state: LOADING, listeners: new Set(), sequence: 0, controller: null, timer: null, checkingReads: 0, stale: true };
        entries.set(key, entry);
      }
      const followed = entry;
      // A listener added twice still counts once; wrap it so each subscription stops only itself.
      const own = (): void => listener();
      followed.listeners.add(own);
      if (followed.stale && followed.controller === null) {
        read(followed);
      }
      return () => {
        followed.listeners.delete(own);
        if (followed.listeners.size === 0) {
          // Nobody looks: stop reading, and read again when someone looks next.
          followed.timer?.();
          followed.timer = null;
          followed.controller?.abort();
          followed.controller = null;
          followed.stale = true;
        }
      };
    },
    refresh(projectId, documentId) {
      for (const key of new Set([keyOf(projectId, documentId), keyOf(projectId, null)])) {
        const entry = entries.get(key);
        if (entry !== undefined) {
          fresh(entry);
        }
      }
    },
    stored(projectId) {
      for (const entry of entries.values()) {
        if (entry.projectId === projectId) {
          fresh(entry);
        }
      }
    },
    refreshAll() {
      for (const entry of entries.values()) {
        fresh(entry);
      }
    },
  };
}
