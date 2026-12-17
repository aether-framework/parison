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
 * The hooks that read a document's content history in a module view: the changes under a place, and who changed
 * each property last.
 *
 * @remarks
 * Both hooks read the history of the view's own document and read it again after every save that reaches the server,
 * the person's own and the ones merged in from others, so an open history shows a change a moment after it was made.
 * Every module's documents have a history; the module only decides which places to ask for and how to show them.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useState, useSyncExternalStore } from "react";

import type { JsonPath } from "../contracts/document.ts";
import { useViewScope } from "../host/bridge-helpers.ts";
import { historyPath } from "./paths.ts";
import type { AgentReference } from "../contracts/agents.ts";
import type { ContentRevision, HistoryPerson, HistoryQuery, LastChange } from "./types.ts";

/** The page size when the caller names none. */
const DEFAULT_PAGE_SIZE = 50;

/**
 * The options of {@link useDocumentHistory}.
 *
 * @category History
 */
export interface DocumentHistoryOptions {
  /**
   * How many changes one page holds, 1 to 1000.
   *
   * @defaultValue 50
   */
  readonly pageSize?: number;
  /**
   * Whether to read at all; a closed history panel passes `false` and costs no request.
   *
   * @defaultValue `true`
   */
  readonly enabled?: boolean;
  /**
   * Only the changes of the person with this login name (the `username` of a change's person), such as "what did Aiko
   * change"; absent for everyone's.
   */
  readonly by?: string;
  /**
   * Only the changes an agent made, the one with this connection id (`AgentReference.connectionId`), such as "what did
   * Claude change for Aiko"; absent for changes with or without an agent. {@link historyAgents} lists the agents of
   * the changes read so far, for a filter.
   */
  readonly agent?: string;
  /**
   * Only the changes strictly after this ISO 8601 instant, such as the end of the person's previous visit; absent for
   * no lower bound.
   */
  readonly since?: string;
  /** Only the changes at or before this ISO 8601 instant; absent for no upper bound. */
  readonly until?: string;
}

/**
 * Whether a history read has an answer yet.
 *
 * - `loading`: the first page is on its way.
 * - `ready`: the changes are there; later reads after a save replace them quietly.
 * - `failed`: the first page could not be read; `retry` tries again.
 * - `off`: the hook was called with `enabled: false`.
 *
 * @category History
 */
export type HistoryStatus = "loading" | "ready" | "failed" | "off";

/**
 * The content history of a place, as {@link useDocumentHistory} returns it.
 *
 * @category History
 */
export interface DocumentHistoryView {
  /** Whether there is an answer yet. */
  readonly status: HistoryStatus;
  /** The changes read so far, newest first, each id once. */
  readonly revisions: readonly ContentRevision[];
  /** Whether older changes may follow; {@link DocumentHistoryView.loadMore} reads them. */
  readonly hasMore: boolean;
  /** Whether an older page is on its way. */
  readonly loadingMore: boolean;
  /** Reads the next older page; does nothing while one is on its way or when there is none. */
  loadMore(): void;
  /** Reads the history again, after a failure for example. */
  retry(): void;
}

/**
 * Returns a version that changes whenever the view's document was saved or took in someone else's save.
 *
 * @param hook - the hook's name, for the error outside a view
 * @returns the version and the view's scope
 */
function useSavedVersion(hook: string): { readonly version: number; readonly projectId: string; readonly documentId: string; readonly bridge: ReturnType<typeof useViewScope>["bridge"] } {
  const { scope, bridge } = useViewScope(hook);
  const store = scope.store;
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const read = useCallback(() => store.getSnapshot().summary.version, [store]);
  const version = useSyncExternalStore(subscribe, read, read);
  return { version, projectId: scope.context.project.id, documentId: scope.context.document.id, bridge };
}

/**
 * Turns a place into its history path.
 *
 * @param path - segments or a history path
 * @returns the history path
 */
function pathOf(path: JsonPath | string): string {
  return typeof path === "string" ? path : historyPath(path);
}

/**
 * Joins two lists of changes, newest first, each id once with its first copy.
 *
 * @param first - the newer list
 * @param second - the older list
 * @returns the joined list
 */
function joinRevisions(first: readonly ContentRevision[], second: readonly ContentRevision[]): readonly ContentRevision[] {
  const seen = new Set<string>();
  const joined: ContentRevision[] = [];
  for (const revision of [...first, ...second]) {
    if (!seen.has(revision.id)) {
      seen.add(revision.id);
      joined.push(revision);
    }
  }
  return joined.sort((left, right) => (left.at === right.at ? (left.id < right.id ? 1 : -1) : left.at < right.at ? 1 : -1));
}

/**
 * Keeps one filter object per filter value, so effects that read it run again only when the value changes.
 *
 * @param key - the filter's key
 * @param fields - the filter's fields for this render
 * @returns the fields first seen with this key
 */
function useFilterFields(key: string, fields: Pick<HistoryQuery, "by" | "agent" | "since" | "until">): Pick<HistoryQuery, "by" | "agent" | "since" | "until"> {
  const [kept, setKept] = useState<{ readonly key: string; readonly fields: Pick<HistoryQuery, "by" | "agent" | "since" | "until"> }>({ key, fields });
  if (kept.key !== key) {
    setKept({ key, fields });
    return fields;
  }
  return kept.fields;
}

/** What {@link useDocumentHistory} keeps between renders. */
interface HistoryState {
  /** The path the state is for. */
  readonly path: string;
  /** Whether there is an answer yet. */
  readonly status: HistoryStatus;
  /** The changes read so far. */
  readonly revisions: readonly ContentRevision[];
  /** Whether older changes may follow. */
  readonly hasMore: boolean;
  /** Whether pages beyond the first were read. */
  readonly paged: boolean;
}

/**
 * Turns the options' person and time span into the query fields to send, and the key that tells two of them apart.
 *
 * @param options - the hook's options
 * @returns the filter fields, and their key
 */
function filterOf(options: DocumentHistoryOptions): { readonly fields: Pick<HistoryQuery, "by" | "agent" | "since" | "until">; readonly key: string } {
  const fields: { by?: string; agent?: string; since?: string; until?: string } = {};
  if (options.by !== undefined) {
    fields.by = options.by;
  }
  if (options.agent !== undefined) {
    fields.agent = options.agent;
  }
  if (options.since !== undefined) {
    fields.since = options.since;
  }
  if (options.until !== undefined) {
    fields.until = options.until;
  }
  return { fields, key: JSON.stringify([fields.by ?? null, fields.agent ?? null, fields.since ?? null, fields.until ?? null]) };
}

/**
 * Reads the content history of a place in the view's document: every change at or below it, newest first.
 *
 * @remarks
 * Pass the place the person is looking at, such as one text of an entry, or a larger place such as the whole entry
 * with all its texts. Each change is one leaf property; a view groups and words them itself, for example by
 * {@link ContentRevision.revision} and person. The hook reads again after every save, keeps the older pages it read,
 * and drops nothing it already shows, so the list does not jump. To restore a value, write it back with
 * `document.change(update, { kind: "restore" })` (see `restoreRevision`); the restore then appears as a new change.
 *
 * Name a person (`by`) or a time span (`since`, `until`) to read only those changes, such as "what Aiko changed since
 * my last visit"; the server filters, so paging stays exact. Changing the filter starts the list again.
 *
 * @example
 * ```tsx
 * function ItemHistory({ itemId }: { readonly itemId: string }) {
 *   const history = useDocumentHistory(["items", { id: itemId }]);
 *   if (history.status !== "ready") return null;
 *   return (
 *     <ol>
 *       {history.revisions.map((revision) => (
 *         <li key={revision.id}>{revision.user?.displayName}: {revision.path}</li>
 *       ))}
 *     </ol>
 *   );
 * }
 * ```
 *
 * @example
 * ```ts
 * // Only what one person changed in the whole document since a time.
 * const changes = useDocumentHistory([], { by: "aiko", since: "2026-11-26T18:00:00Z" });
 * ```
 *
 * @param path - the place, as segments (elements by `{ id }`) or as a history path; `[]` for the whole document
 * @param options - the page size, whether to read at all, and the person and time span to keep
 * @returns the changes read so far, with the controls to read more or again
 * @throws TypeError if the path names an array element by index
 * @throws Error if called outside a module view
 * @category History
 */
export function useDocumentHistory(path: JsonPath | string, options: DocumentHistoryOptions = {}): DocumentHistoryView {
  const { version, projectId, documentId, bridge } = useSavedVersion("useDocumentHistory");
  const place = pathOf(path);
  const filter = filterOf(options);
  const filterKey = filter.key;
  // The fields are rebuilt from the key, so the effects depend on the filter's value, not on a new object each render.
  const fields = useFilterFields(filterKey, filter.fields);
  const key = `${place}\u0000${filterKey}`;
  const enabled = options.enabled ?? true;
  const pageSize = Math.min(1000, Math.max(1, Math.trunc(options.pageSize ?? DEFAULT_PAGE_SIZE)));
  const [state, setState] = useState<HistoryState>({ path: key, status: enabled ? "loading" : "off", revisions: [], hasMore: false, paged: false });
  const [attempt, setAttempt] = useState(0);
  const [moreCursor, setMoreCursor] = useState<string | null>(null);

  // A new place starts empty, so a list never shows another place's changes.
  let current = state;
  if (state.path !== key) {
    current = { path: key, status: enabled ? "loading" : "off", revisions: [], hasMore: false, paged: false };
    setState(current);
  }

  useEffect(() => {
    if (!enabled) {
      return undefined;
    }
    const controller = new AbortController();
    bridge.readHistory(projectId, documentId, { path: place, limit: pageSize, ...fields }, controller.signal).then(
      (page) => {
        if (controller.signal.aborted) {
          return;
        }
        setState((previous) => {
          const older = previous.path === key ? previous : null;
          const paged = older?.paged ?? false;
          return {
            path: key,
            status: "ready",
            revisions: paged && older !== null ? joinRevisions(page, older.revisions) : joinRevisions(page, []),
            hasMore: paged && older !== null ? older.hasMore : page.length >= pageSize,
            paged,
          };
        });
      },
      () => {
        if (controller.signal.aborted) {
          return;
        }
        setState((previous) =>
          previous.path === key && previous.status === "ready" ? previous : { path: key, status: "failed", revisions: [], hasMore: false, paged: false },
        );
      },
    );
    return () => controller.abort();
  }, [bridge, projectId, documentId, key, place, fields, pageSize, enabled, version, attempt]);

  useEffect(() => {
    if (moreCursor === null) {
      return undefined;
    }
    const controller = new AbortController();
    bridge.readHistory(projectId, documentId, { path: place, limit: pageSize, before: moreCursor, ...fields }, controller.signal).then(
      (page) => {
        if (controller.signal.aborted) {
          return;
        }
        setState((previous) =>
          previous.path !== key
            ? previous
            : { ...previous, revisions: joinRevisions(previous.revisions, page), hasMore: page.length >= pageSize, paged: true },
        );
        setMoreCursor(null);
      },
      () => {
        if (!controller.signal.aborted) {
          setMoreCursor(null);
        }
      },
    );
    return () => controller.abort();
  }, [bridge, projectId, documentId, key, place, fields, pageSize, moreCursor]);

  const last = current.revisions.at(-1);
  const loadMore = useCallback(() => {
    if (last !== undefined) {
      setMoreCursor((cursor) => cursor ?? last.id);
    }
  }, [last]);
  const retry = useCallback(() => setAttempt((count) => count + 1), []);

  if (!enabled) {
    return { status: "off", revisions: [], hasMore: false, loadingMore: false, loadMore: () => undefined, retry };
  }
  if (current.status === "off") {
    // Turned on again: the first read is on its way.
    current = { ...current, status: "loading" };
  }
  return {
    status: current.status,
    revisions: current.revisions,
    hasMore: current.hasMore && current.status === "ready",
    loadingMore: moreCursor !== null,
    loadMore: current.hasMore ? loadMore : () => undefined,
    retry,
  };
}

/**
 * Who changed the properties under a place last, as {@link useLastChanges} returns it.
 *
 * @category History
 */
export interface LastChangesView {
  /** Whether there is an answer yet; `failed` keeps the map empty. */
  readonly status: Exclude<HistoryStatus, "off">;
  /** The latest change by history path, in ascending path order; properties without a change are missing. */
  readonly changes: ReadonlyMap<string, LastChange>;
}

/** An empty map, shared so that renders before the answer compare equal. */
const NO_CHANGES: ReadonlyMap<string, LastChange> = new Map();

/**
 * Reads who changed each property under a place last, and when: the one-glance answer to "who touched this".
 *
 * @remarks
 * One request covers a whole subtree, so a list can show "Aiko · 2 h ago" beside every item from one read. Look up a
 * leaf with `changes.get(historyPath([...]))`. Like {@link useDocumentHistory}, it reads again after every save.
 *
 * @example
 * ```tsx
 * const { changes } = useLastChanges(["items"]);
 * const last = changes.get(historyPath(["items", { id: item.id }, "name"]));
 * // last?.user?.displayName, last?.at
 * ```
 *
 * @param prefix - the place, as segments or as a history path; `[]` for the whole document
 * @returns the latest changes
 * @throws TypeError if the place names an array element by index
 * @throws Error if called outside a module view
 * @category History
 */
export function useLastChanges(prefix: JsonPath | string): LastChangesView {
  const { version, projectId, documentId, bridge } = useSavedVersion("useLastChanges");
  const key = pathOf(prefix);
  const [state, setState] = useState<{ readonly path: string; readonly view: LastChangesView }>({ path: key, view: { status: "loading", changes: NO_CHANGES } });
  let current = state;
  if (state.path !== key) {
    current = { path: key, view: { status: "loading", changes: NO_CHANGES } };
    setState(current);
  }

  useEffect(() => {
    const controller = new AbortController();
    bridge.readLastChanges(projectId, documentId, key, controller.signal).then(
      (changes) => {
        if (!controller.signal.aborted) {
          setState({ path: key, view: { status: "ready", changes } });
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setState((previous) => (previous.path === key && previous.view.status === "ready" ? previous : { path: key, view: { status: "failed", changes: NO_CHANGES } }));
        }
      },
    );
    return () => controller.abort();
  }, [bridge, projectId, documentId, key, version]);

  return current.view;
}

/**
 * Lists the agents that made changes among some revisions, each once, in the order they first appear, for a filter
 * such as `HistoryAgentFilter` of `@parison/ui`.
 *
 * @remarks
 * Keep the agents of every page read, not only of the filtered one: once filtered by an agent, the history holds only
 * that agent's changes, and the list would shrink to it.
 *
 * @example
 * ```ts
 * const agents = historyAgents(history.revisions); // [{ connectionId: "c-1", name: "Claude", ... }]
 * ```
 *
 * @param revisions - the revisions, or anything with the person who made it
 * @returns the agents
 * @category History
 */
export function historyAgents(revisions: readonly { readonly user: HistoryPerson | null }[]): readonly AgentReference[] {
  const seen = new Map<string, AgentReference>();
  for (const revision of revisions) {
    const agent = revision.user?.agent;
    if (agent !== undefined && !seen.has(agent.connectionId)) {
      seen.set(agent.connectionId, agent);
    }
  }
  return [...seen.values()];
}
