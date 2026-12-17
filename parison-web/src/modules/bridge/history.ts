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
 * The content history as the shell hands it to module views: the server's history endpoints, turned into the SDK's
 * shapes.
 *
 * @remarks
 * The server answers with upper-case kinds and value states and with the person's color index; the SDK speaks in
 * lower-case words and carries the path's segments, so a view compares places without parsing. Nothing here knows a
 * module: every document has a history, and the view decides what to show.
 *
 * @packageDocumentation
 */

import { parseHistoryPath } from "@parison/module-sdk";
import type {
  ContentChangeKind,
  ContentRevision,
  HistoryPerson,
  HistoryQuery,
  HistoryRetention,
  HistoryValue,
  LastChange,
  LiveStroke,
  StrokeCells,
  StrokeQuery,
} from "@parison/module-sdk";

import { getHistory, getLastChanges, getStrokeCells, getStrokes } from "../../api/history.ts";
import { request } from "../../api/client.ts";
import type { SystemHistory, SystemInfo } from "../../api/types.ts";
import type { HistoryLastChange, HistoryPerson as ServerPerson, HistoryRevision, HistoryStroke, HistoryValue as ServerValue } from "../../api/history.ts";

/**
 * The history requests the bridge makes; tests pass their own.
 */
export interface HistoryRequests {
  /**
   * Reads one page of a document's history.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param query - the path, cursor and page size
   * @param signal - aborts the request
   * @returns the server's changes, newest first
   */
  readonly history: (projectId: string, documentId: string, query: HistoryQuery, signal?: AbortSignal) => Promise<readonly HistoryRevision[]>;
  /**
   * Reads the latest change per property under a path.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param prefix - the path
   * @param signal - aborts the request
   * @returns the latest change by path
   */
  readonly lastChanges: (projectId: string, documentId: string, prefix: string, signal?: AbortSignal) => Promise<Readonly<Record<string, HistoryLastChange>>>;
  /**
   * Reads how long the server keeps the history, from its description.
   *
   * @defaultValue absent: the retention is not known
   * @returns the retention as the server describes it
   */
  readonly retention?: () => Promise<SystemHistory>;
  /**
   * Reads one page of a document's stroke journal.
   *
   * @defaultValue absent: the host has no stroke journal
   * @param projectId - the project
   * @param documentId - the document
   * @param query - the cursor and the page size
   * @param signal - aborts the request
   * @returns the server's strokes, newest first
   */
  readonly strokes?: (projectId: string, documentId: string, query: StrokeQuery, signal?: AbortSignal) => Promise<readonly HistoryStroke[]>;
  /**
   * Reads the cells a grid stroke changed.
   *
   * @defaultValue absent: the host has no stroke cells
   * @param projectId - the project
   * @param documentId - the document
   * @param strokeId - the journal entry's id
   * @param signal - aborts the request
   * @returns the cells
   */
  readonly strokeCells?: (projectId: string, documentId: string, strokeId: string, signal?: AbortSignal) => Promise<StrokeCells>;
}

/** The requests against the real server. */
export const SERVER_HISTORY: HistoryRequests = {
  history: (projectId, documentId, query, signal) =>
    getHistory(
      projectId,
      documentId,
      {
        path: query.path,
        limit: query.limit,
        ...(query.before === undefined ? {} : { before: query.before }),
        ...(query.by === undefined ? {} : { by: query.by }),
        ...(query.agent === undefined ? {} : { agent: query.agent }),
        ...(query.since === undefined ? {} : { since: query.since }),
        ...(query.until === undefined ? {} : { until: query.until }),
      },
      signal,
    ),
  lastChanges: (projectId, documentId, prefix, signal) => getLastChanges(projectId, documentId, prefix, signal),
  retention: async () => (await request<SystemInfo>("GET", "/api/v1/system")).history,
  strokeCells: (projectId, documentId, strokeId, signal) => getStrokeCells(projectId, documentId, strokeId, signal),
  strokes: (projectId, documentId, query, signal) =>
    getStrokes(projectId, documentId, { limit: query.limit, ...(query.before === undefined ? {} : { before: query.before }) }, signal),
};

/**
 * Reads one page of a document's stroke journal in the SDK's shape.
 *
 * @param requests - the requests
 * @param projectId - the project
 * @param documentId - the document
 * @param query - the cursor and the page size
 * @param signal - aborts the request
 * @returns the strokes, newest first; none when the requests have no stroke journal
 */
export async function readStrokes(
  requests: HistoryRequests,
  projectId: string,
  documentId: string,
  query: StrokeQuery,
  signal?: AbortSignal,
): Promise<readonly LiveStroke[]> {
  const strokes = (await requests.strokes?.(projectId, documentId, query, signal)) ?? [];
  return strokes.map((stroke) => ({ ...stroke, box: { ...stroke.box }, user: personOf(stroke.user) }));
}

/**
 * Reads how long the server keeps the history and turns it into the SDK's shape.
 *
 * @param requests - the requests
 * @returns the retention, or `null` when the requests cannot read it or the server does not say; never rejects
 */
export async function readHistoryRetention(requests: HistoryRequests): Promise<HistoryRetention | null> {
  try {
    const history = await requests.retention?.();
    if (history === undefined || typeof history.retentionDays !== "number" || typeof history.maxEntriesPerPath !== "number") {
      return null;
    }
    return { days: history.retentionDays, maxPerPath: history.maxEntriesPerPath };
  } catch {
    return null;
  }
}

/**
 * Turns the server's person into the SDK's.
 *
 * @param person - the server's person, or `null`
 * @returns the person, or `null` for a deleted account
 */
function personOf(person: ServerPerson | null): HistoryPerson | null {
  if (person === null) {
    return null;
  }
  // The agent stays with the person: a change an agent made is never shown as its person's alone.
  return { username: person.username, displayName: person.displayName, ...(person.agent === undefined ? {} : { agent: person.agent }) };
}

/**
 * Turns one side of a server change into the SDK's.
 *
 * @param value - the server's side
 * @returns the side
 */
export function historyValueOf(value: ServerValue): HistoryValue {
  switch (value.state) {
    case "ABSENT":
      return { state: "absent" };
    case "TOO_LARGE":
      return { state: "tooLarge", length: value.length ?? 0 };
    default:
      return { state: "present", value: value.value };
  }
}

/**
 * Turns a server change into the SDK's revision.
 *
 * @example
 * ```ts
 * revisionOf({ id: "1", path: "/title", kind: "RESTORE", … }).kind; // "restore"
 * ```
 *
 * @param revision - the server's change
 * @returns the revision
 * @throws SyntaxError if the server sent a malformed path
 */
export function revisionOf(revision: HistoryRevision): ContentRevision {
  return {
    id: revision.id,
    path: revision.path,
    segments: parseHistoryPath(revision.path),
    kind: revision.kind.toLowerCase() as ContentChangeKind,
    revision: revision.revision,
    dataVersion: revision.dataVersion,
    at: revision.at,
    user: personOf(revision.user),
    before: historyValueOf(revision.before),
    after: historyValueOf(revision.after),
    restorable: revision.restorable,
  };
}

/**
 * Reads a page of history and turns it into the SDK's shape.
 *
 * @param requests - the requests
 * @param projectId - the project
 * @param documentId - the document
 * @param query - the path, cursor and page size
 * @param signal - aborts the request
 * @returns the revisions, newest first
 */
export async function readHistory(
  requests: HistoryRequests,
  projectId: string,
  documentId: string,
  query: HistoryQuery,
  signal?: AbortSignal,
): Promise<readonly ContentRevision[]> {
  return (await requests.history(projectId, documentId, query, signal)).map(revisionOf);
}

/**
 * Reads the latest changes and turns them into the SDK's shape.
 *
 * @param requests - the requests
 * @param projectId - the project
 * @param documentId - the document
 * @param prefix - the path
 * @param signal - aborts the request
 * @returns the latest change by path, in the server's order
 */
export async function readLastChanges(
  requests: HistoryRequests,
  projectId: string,
  documentId: string,
  prefix: string,
  signal?: AbortSignal,
): Promise<ReadonlyMap<string, LastChange>> {
  const changes = await requests.lastChanges(projectId, documentId, prefix, signal);
  return new Map(Object.entries(changes).map(([path, change]) => [path, { user: personOf(change.user), at: change.at }]));
}
