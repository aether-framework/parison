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
 * Typed functions for the content history of documents: what changed in which property, by whom and when.
 *
 * @remarks
 * Every save of a document's content records one change per leaf property it changed. A property is named by a
 * normalized path: segments introduced by `/`, a property name with `~` written as `~0`, `/` as `~1` and `{` as
 * `~2`, or the element of an array whose elements all have a unique string `id`, written as that id in braces with
 * `~` as `~0` and `/` as `~1`; for example `/entries/{019a…}/texts/ja/text`. A path names that property and
 * everything below it. A person's changes of one property within ten minutes are one change.
 *
 * A save names why it changes the content with the request header {@link CHANGE_KIND_HEADER}; a restore from the
 * history sends `restore`, content read from a file sends `import`, and an ordinary edit sends nothing.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "@parison/module-sdk";
import { request } from "./client.ts";

/** The request header of a content save that names why the content changes. */
export const CHANGE_KIND_HEADER = "Parison-Change-Kind";

/** The values {@link CHANGE_KIND_HEADER} accepts; a save without the header is an `edit`. */
export type ChangeKindLabel = "edit" | "restore" | "import";

/** Why a property changed: an edit, an earlier value written back from the history, or content read from a file. */
export type ContentChangeKind = "EDIT" | "RESTORE" | "IMPORT";

/**
 * What one side of a change holds: `ABSENT` if the property did not exist (before) or was removed (after),
 * `PRESENT` if the value is kept, `TOO_LARGE` if it was longer than 16 KiB of JSON and only its length is kept.
 */
export type HistoryValueState = "ABSENT" | "PRESENT" | "TOO_LARGE";

/** One side of a change: the value before or after it. */
export interface HistoryValue {
  /** What the side holds. */
  readonly state: HistoryValueState;
  /** The JSON value if the state is `PRESENT`, otherwise `null`; a present JSON `null` is a value too. */
  readonly value: unknown;
  /** The length of the value's JSON text in UTF-8 bytes if the state is `TOO_LARGE`, otherwise `null`. */
  readonly length: number | null;
}

/** The person who made a change. */
export interface HistoryPerson {
  /** The login name. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
  /**
   * The person's place among the project's current members ordered by login name, from 0, which picks their color
   * from the people palette; `null` if they are no member of the project any more.
   */
  readonly colorIndex: number | null;
  /** The agent that made the change for the person; absent when the person made it themselves. */
  readonly agent?: AgentReference;
}

/** One change of one property of a document's content. */
export interface HistoryRevision {
  /** The change id; pass it as `before` to read the next page. */
  readonly id: string;
  /** The property's normalized path. */
  readonly path: string;
  /** Why the property changed. */
  readonly kind: ContentChangeKind;
  /** The document's version after the latest save the change covers. */
  readonly revision: number;
  /** The data version the values are in; a change in an older one than the document's cannot be restored. */
  readonly dataVersion: number;
  /** When the latest save the change covers happened, as an ISO 8601 instant. */
  readonly at: string;
  /** Who made the change; `null` for a deleted account, shown as a former member. */
  readonly user: HistoryPerson | null;
  /** The value before the change. */
  readonly before: HistoryValue;
  /** The value after the change. */
  readonly after: HistoryValue;
  /** Whether the value after the change can be written back: it was kept and is in the current data version. */
  readonly restorable: boolean;
}

/** Who changed a property last, and when. */
export interface HistoryLastChange {
  /** Who made the change; `null` for a deleted account. */
  readonly user: HistoryPerson | null;
  /** When the change happened, as an ISO 8601 instant. */
  readonly at: string;
}

/** Which changes to read: under which path, after which change, and how many. */
export interface HistoryQuery {
  /** Only changes at or below this normalized path; the whole content if absent or empty. */
  readonly path?: string;
  /** The id of the last change of the previous page; only older changes follow. */
  readonly before?: string;
  /** The page size, 1 to 1000; 50 if absent. */
  readonly limit?: number;
  /** Only changes by the account with this login name; everyone's if absent. */
  readonly by?: string;
  /** Only changes made by the agent with this connection id; with or without an agent if absent. */
  readonly agent?: string;
  /** Only changes strictly after this ISO 8601 instant. */
  readonly since?: string;
  /** Only changes at or before this ISO 8601 instant. */
  readonly until?: string;
}

/**
 * Returns the address of a document's history, which is also its cache key.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @returns the path of the history resource
 */
export function historyKey(projectId: string, documentId: string): string {
  return `/api/v1/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}/history`;
}

/**
 * Returns the address of one page of a document's history.
 *
 * @example
 * ```ts
 * historyPath("p", "d", { path: "/entries/{019a}/texts/ja", limit: 20 });
 * // "/api/v1/projects/p/documents/d/history?path=%2Fentries%2F%7B019a%7D%2Ftexts%2Fja&limit=20"
 * ```
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param query - the path, the cursor, the page size, the person and the time span; each is left out when absent
 * @returns the path with its query string
 */
export function historyPath(projectId: string, documentId: string, query: HistoryQuery = {}): string {
  const parameters = new URLSearchParams();
  if (query.path !== undefined && query.path !== "") {
    parameters.set("path", query.path);
  }
  if (query.before !== undefined) {
    parameters.set("before", query.before);
  }
  if (query.limit !== undefined) {
    parameters.set("limit", String(query.limit));
  }
  if (query.by !== undefined) {
    parameters.set("by", query.by);
  }
  if (query.agent !== undefined) {
    parameters.set("agent", query.agent);
  }
  if (query.since !== undefined) {
    parameters.set("since", query.since);
  }
  if (query.until !== undefined) {
    parameters.set("until", query.until);
  }
  const suffix = parameters.size === 0 ? "" : `?${parameters.toString()}`;
  return `${historyKey(projectId, documentId)}${suffix}`;
}

/**
 * Returns the address of the latest change per property under a path.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param prefix - only properties at or below this normalized path; the whole content if absent or empty
 * @returns the path with its query string
 */
export function lastChangesPath(projectId: string, documentId: string, prefix?: string): string {
  const base = `${historyKey(projectId, documentId)}/latest`;
  return prefix === undefined || prefix === "" ? base : `${base}?${new URLSearchParams({ prefix }).toString()}`;
}

/**
 * Reads one page of a document's history, newest first.
 *
 * @remarks
 * A page shorter than the limit is the last one. A change that a later save continues moves to that save's time, so
 * a client that pages while someone edits may meet an id again and keeps the newest copy.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param query - the path, the cursor and the page size
 * @param signal - aborts the request
 * @returns the changes, newest first
 * @throws {@link ApiError} with status 404 if the document does not exist or the user is no member, 422 if the path
 *   is malformed, the limit is out of range, `before` names no change of the document or `since` is after `until`
 */
export function getHistory(projectId: string, documentId: string, query: HistoryQuery = {},
                           signal?: AbortSignal): Promise<HistoryRevision[]> {
  return request("GET", historyPath(projectId, documentId, query), undefined, signal);
}

/**
 * Reads who changed each property under a path last, and when.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param prefix - only properties at or below this normalized path; the whole content if absent or empty
 * @param signal - aborts the request
 * @returns the latest change by property path, in ascending path order; properties without a change are missing
 * @throws {@link ApiError} with status 404 if the document does not exist or the user is no member, 422 if the path
 *   is malformed
 */
export function getLastChanges(projectId: string, documentId: string, prefix?: string,
                               signal?: AbortSignal): Promise<Record<string, HistoryLastChange>> {
  return request("GET", lastChangesPath(projectId, documentId, prefix), undefined, signal);
}

/** One stroke of a live edit, as the server lists it. */
export interface HistoryStroke {
  /** The entry id; pass it as `before` to read the next page. */
  readonly id: string;
  /** The client's stroke id. */
  readonly stroke: string;
  /** What the stroke did: paint, fill, clear, create, update, move or delete. */
  readonly kind: string;
  /** The part kind and layer it changed. */
  readonly target: string;
  /** The cells written or objects changed. */
  readonly count: number;
  /** The rectangle it touched: its top left, and at least 1 across and down. */
  readonly box: { readonly x: number; readonly y: number; readonly width: number; readonly height: number };
  /** The document's version after its latest slice. */
  readonly revision: number;
  /** When its first slice was applied. */
  readonly startedAt: string;
  /** When its latest slice was applied. */
  readonly at: string;
  /** Who made it; `null` if the account was deleted. */
  readonly user: HistoryPerson | null;
}

/** The cells a grid stroke changed, as the server lists them. */
export interface HistoryStrokeCells {
  /** The journal entry's id. */
  readonly id: string;
  /** The part kind and layer. */
  readonly target: string;
  /** Column, row, value before and value after, for each cell. */
  readonly cells: readonly number[];
}

/**
 * Reads the cells a grid stroke changed, before and after it.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param strokeId - the journal entry's id
 * @param signal - aborts the request
 * @returns the cells
 * @throws {@link ApiError} with status 404 if the stroke does not exist or the user may not see it, 409 if it has no
 *   cells to read, 422 if it touched more than 64 chunks
 */
export function getStrokeCells(projectId: string, documentId: string, strokeId: string, signal?: AbortSignal): Promise<HistoryStrokeCells> {
  return request("GET", `${historyKey(projectId, documentId)}/strokes/${encodeURIComponent(strokeId)}/cells`, undefined, signal);
}

/**
 * Reads a page of a document's stroke journal, newest first.
 *
 * @param projectId - the project id
 * @param documentId - the document id
 * @param query - the id of the last entry of the previous page, and the page size
 * @param signal - aborts the request
 * @returns the strokes, newest first
 * @throws {@link ApiError} with status 404 if the document does not exist or the user is no member, 422 if the limit
 *   is out of range or `before` names no stroke
 */
export function getStrokes(projectId: string, documentId: string, query: { readonly before?: string; readonly limit?: number } = {},
                           signal?: AbortSignal): Promise<HistoryStroke[]> {
  const parameters = new URLSearchParams();
  if (query.before !== undefined) {
    parameters.set("before", query.before);
  }
  if (query.limit !== undefined) {
    parameters.set("limit", String(query.limit));
  }
  const suffix = parameters.size === 0 ? "" : `?${parameters.toString()}`;
  return request("GET", `${historyKey(projectId, documentId)}/strokes${suffix}`, undefined, signal);
}
