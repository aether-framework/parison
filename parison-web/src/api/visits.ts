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
 * Typed functions for a person's visits to a project and for what other people changed since the previous one.
 *
 * @remarks
 * The server keeps the visit per person and project, so every tab and every device agrees on it. A visit is a run of
 * requests with no pause longer than 30 minutes; the first request after a longer pause starts a new one and makes the
 * end of the one before the **previous visit**. The previous visit does not move while a visit lasts, so a screen and
 * its reload show the same "since your last visit".
 *
 * The changes come from the content history and are module-neutral: they count changed properties of the content of
 * any document, whatever the module and the document type, and say nothing about what a property means. A person's
 * own changes are left out, because they are no news to them.
 *
 * @packageDocumentation
 */

import { request } from "./client.ts";
import type { HistoryPerson } from "./history.ts";
import type { DocumentChange } from "./types.ts";

/** How often a client that stays open should call {@link recordVisit}, in milliseconds: well within the 30 minutes. */
export const VISIT_HEARTBEAT_MS = 10 * 60 * 1000;

/** A person's visit to a project: `POST /api/v1/projects/{p}/visit`. */
export interface ProjectVisit {
  /**
   * When the previous visit ended, as an ISO 8601 instant; `null` on the very first visit. Stable for the whole
   * current visit; pass it as `since` to {@link getChangesSince}, or leave `since` out.
   */
  readonly previousVisitAt: string | null;
  /** When the current visit began, as an ISO 8601 instant. */
  readonly startedAt: string;
}

/** What one person changed in one document after a time. */
export interface DocumentChanges {
  /** The document id. */
  readonly documentId: string;
  /** Who changed it; `null` if the account no longer exists. The color place is `null` for a former member. */
  readonly user: HistoryPerson | null;
  /** How many different properties of the content changed, each once however often it changed. */
  readonly changes: number;
  /** When the latest of the changes happened, as an ISO 8601 instant. */
  readonly latestAt: string;
}

/** What other people changed in a project after a time: `GET /api/v1/projects/{p}/changes`. */
export interface ProjectChanges {
  /**
   * What other people changed in the project's tree in that time, the newest first: documents renamed, moved, deleted
   * or restored, and folders created, renamed, moved, deleted or restored, as far as the reader sees them.
   *
   * @remarks
   * The server always sends it; it is optional so an answer a test makes up may leave it out, which reads as nothing.
   */
  readonly tree?: readonly DocumentChange[];
  /** The time counted from, as an ISO 8601 instant; `null` on the first visit, and then there are no entries. */
  readonly since: string | null;
  /** One entry per document and person, the most recently changed first; empty if nothing changed. */
  readonly entries: readonly DocumentChanges[];
}

/**
 * Returns the address of the visit resource of a project.
 *
 * @param projectId - the project id
 * @returns the path to `POST`
 */
export function visitPath(projectId: string): string {
  return `/api/v1/projects/${encodeURIComponent(projectId)}/visit`;
}

/**
 * Returns the address of the changes of a project, which is also their cache key.
 *
 * @example
 * ```ts
 * changesPath("p");
 * // "/api/v1/projects/p/changes"
 * changesPath("p", "2026-11-24T14:02:00Z");
 * // "/api/v1/projects/p/changes?since=2026-11-24T14%3A02%3A00Z"
 * ```
 *
 * @param projectId - the project id
 * @param since - count from this ISO 8601 instant; the person's previous visit if absent
 * @returns the path with its query string
 */
export function changesPath(projectId: string, since?: string): string {
  const base = `/api/v1/projects/${encodeURIComponent(projectId)}/changes`;
  return since === undefined ? base : `${base}?${new URLSearchParams({ since }).toString()}`;
}

/**
 * Tells the server that the person is working in the project now, and returns their visit.
 *
 * @remarks
 * Call it when a project opens in the browser and again every {@link VISIT_HEARTBEAT_MS} while the page is visible. A
 * client that stops calling makes the next call start a new visit once the pause is longer than 30 minutes.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns when the previous visit ended and when this one began
 * @throws {@link ApiError} with status 404 if the project does not exist or the person is no member
 */
export function recordVisit(projectId: string, signal?: AbortSignal): Promise<ProjectVisit> {
  return request("POST", visitPath(projectId), undefined, signal);
}

/**
 * Reads what other people changed in a project after a time.
 *
 * @remarks
 * Without `since` it counts from the end of the person's previous visit, and answers no entries and a `null` `since`
 * if there was none. Reading is no visit. The server keeps the history for 365 days by default.
 *
 * @param projectId - the project id
 * @param since - count from this ISO 8601 instant; the previous visit if absent
 * @param signal - aborts the request
 * @returns the time counted from and the changes after it
 * @throws {@link ApiError} with status 404 if the project does not exist or the person is no member, 400 if `since`
 *   is no ISO 8601 instant
 */
export function getChangesSince(projectId: string, since?: string, signal?: AbortSignal): Promise<ProjectChanges> {
  return request("GET", changesPath(projectId, since), undefined, signal);
}

/**
 * Groups the entries of a project's changes by document, keeping the server's order inside each group.
 *
 * @remarks
 * A tree row asks for its document's entries to show the avatar of the person who changed it last; the first entry of a
 * group is that person, because the server lists the most recently changed first.
 *
 * @param changes - the changes of a project
 * @returns the entries by document id; documents nobody else changed are missing
 */
export function changesByDocument(changes: ProjectChanges): ReadonlyMap<string, readonly DocumentChanges[]> {
  const grouped = new Map<string, DocumentChanges[]>();
  for (const entry of changes.entries) {
    const group = grouped.get(entry.documentId);
    if (group === undefined) {
      grouped.set(entry.documentId, [entry]);
    } else {
      group.push(entry);
    }
  }
  return grouped;
}

/**
 * Sums the changed properties of a group of entries.
 *
 * @param entries - the entries, for example of one document or of one person
 * @returns the total of their `changes`
 */
export function totalChanges(entries: readonly DocumentChanges[]): number {
  return entries.reduce((sum, entry) => sum + entry.changes, 0);
}
