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
 * The document protocol between the shell and the server as the document store sees it: reads, saves, migrations,
 * typed problems and the local backup.
 *
 * @remarks
 * Every read and every save carries the document's data version. The server refuses content in another data version
 * than the installed module's, and the store never merges across data versions.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "./agents.ts";
import type { JsonPath } from "./document.ts";
import type { ReferenceUser } from "./references.ts";

/**
 * Why the server or the network refused a document request.
 *
 * @remarks
 * The first four come from the problem `type` the server sends with a 409 (see {@link PROBLEM_TYPES}); the others
 * come from the status:
 *
 * - `version-conflict` (409): the sent `version` is outdated; the store re-reads, merges and saves again.
 * - `data-version` (409): the document or the sent content has another data version than the installed module.
 * - `migration-failed` (409): migrating the document on read failed.
 * - `module-missing` (409): the module is not installed or failed to load.
 * - `rejected` (422, 400, 413, 415 and every other 4xx not named here): the server refuses the request as it is,
 *   for example because the module rejects the content or the content is too large, and the 409
 *   `urn:parison:problem:parts-removed` of a whole save that would remove the parts of a document stored in parts;
 *   sending it again unchanged does not help, so the store does not retry by itself.
 * - `unauthenticated` (401): the session expired.
 * - `forbidden` (403): the user's role no longer allows the request, or the request lacked a valid XSRF token; the
 *   host cannot tell the two apart, so the store keeps the changes, refreshes the permissions and retries, and turns
 *   read-only only once the refreshed permissions no longer allow editing.
 * - `write-refused` (403 with the problem `type` {@link WRITE_REFUSED_TYPE}): the person may change the document, but
 *   not every place the save changes, because a module or scope rule narrows them (only Japanese, for example).
 *   Nothing was stored; {@link ProblemResult.refused} names the places. The store keeps the person's values at those
 *   places for them to decide, and saves the rest again.
 * - `gone` (404, 410): the document, or its project, no longer exists for this user: it was deleted, or the user is no
 *   longer a member of the project.
 * - `network` (no response, 408): the server could not be reached, or the request was aborted or timed out.
 * - `server`: any other failure: a 5xx, 429, a 409 without one of the known problem types, or the 403 that asks the
 *   person to agree to the server's legal documents first, which takes no access away: the changes are kept and tried
 *   again. With a `Retry-After`
 *   header, as 429 and 503 send it, the retry waits at least that long ({@link ProblemResult.retryAfterMs}).
 *
 * `problemFromResponse` of `@parison/module-sdk/host` applies this table to a response.
 */
export type ProblemKind =
  | "version-conflict"
  | "data-version"
  | "migration-failed"
  | "module-missing"
  | "rejected"
  | "unauthenticated"
  | "forbidden"
  | "write-refused"
  | "gone"
  | "network"
  | "server";

/** The problem kinds the server names in a problem's `type`. */
export type ServerProblemKind = "version-conflict" | "data-version" | "migration-failed" | "module-missing";

/** The prefix of every problem `type` the server sends. */
export const PROBLEM_TYPE_PREFIX = "urn:parison:problem:";

/**
 * The problem `type` URI of each server problem kind, as it appears in a problem response.
 *
 * @example
 * ```ts
 * PROBLEM_TYPES["version-conflict"]; // "urn:parison:problem:version-conflict"
 * ```
 */
export const PROBLEM_TYPES: Readonly<Record<ServerProblemKind, string>> = Object.freeze({
  "version-conflict": `${PROBLEM_TYPE_PREFIX}version-conflict`,
  "data-version": `${PROBLEM_TYPE_PREFIX}data-version`,
  "migration-failed": `${PROBLEM_TYPE_PREFIX}migration-failed`,
  "module-missing": `${PROBLEM_TYPE_PREFIX}module-missing`,
});

/**
 * The problem `type` of a 403 that refuses some of the places a write changes, because a module or scope rule narrows
 * the writer's access; the problem lists them in `refused`.
 *
 * @category Document
 */
export const WRITE_REFUSED_TYPE = `${PROBLEM_TYPE_PREFIX}write-refused`;

/**
 * One change a write held that the server refused, as a `write-refused` problem names it.
 *
 * @remarks
 * A change of a whole document names its place as a history path (`/entries/{019a}/texts/ja/text`); a change of a
 * document stored in parts names the part, and the object for a change of one object of an object set. A refused
 * place of such a document's head is named as a history path below `/head`.
 *
 * @category Document
 */
export type RefusedChangeView =
  | {
      /** The place, as a history path. */
      readonly path: string;
    }
  | {
      /** The part's key. */
      readonly part: string;
      /** The object's id, or `null` for the part as a whole. */
      readonly objectId: string | null;
    };

/**
 * A layer a save of a document's head would have dropped although documents use objects on it, as an `edit-refused`
 * problem names it in `usedLayers`.
 *
 * @category Document
 */
export interface UsedLayerView {
  /** The name of the part kind whose objects are used, such as `objects`. */
  readonly kind: string;
  /** The layer's id in the head. */
  readonly layer: string;
  /** The documents the person sees that use the layer's objects, each once, by name. */
  readonly documents: readonly ReferenceUser[];
}

/**
 * A problem response as the server sends it (RFC 9457, `application/problem+json`).
 */
export interface ProblemDocument {
  /**
   * One of {@link PROBLEM_TYPES} for the typed problems.
   *
   * @defaultValue "about:blank" when absent
   */
  readonly type?: string;
  /** A short summary of the kind of problem. */
  readonly title?: string;
  /** The HTTP status. */
  readonly status: number;
  /** What went wrong in this case and how to fix it, in English. */
  readonly detail?: string;
  /** The path of the request that failed. */
  readonly instance?: string;
  /** For a {@link WRITE_REFUSED_TYPE} problem: the refused changes. */
  readonly refused?: readonly RefusedChangeView[];
  /** For a refused save of a head that drops layers in use: every layer that has to stay, at least one. */
  readonly usedLayers?: readonly UsedLayerView[];
}

/**
 * Who changed something, as the server names a person.
 *
 * @category Document
 */
export interface UserReferenceView {
  /** The login name. */
  readonly username: string;
  /** The name people see. */
  readonly displayName: string;
  /**
   * The agent that made the change for the person, absent when the person made it themselves; a conflict note then
   * names both, such as "Aiko (via Claude)".
   */
  readonly agent?: AgentReference;
}

/**
 * What state items of a document are in, in the five words every module's progress shares.
 *
 * @remarks
 * - `MISSING`: nothing exists yet.
 * - `IN_PROGRESS`: started, but not finished or not yet confirmed.
 * - `ATTENTION`: was finished, but something around it changed.
 * - `PROBLEM`: breaks a rule of the module.
 * - `DONE`: nothing is left to do.
 *
 * The set may grow; show an unknown state like `ATTENTION`.
 *
 * @category Document
 */
export type ProgressState = "MISSING" | "IN_PROGRESS" | "ATTENTION" | "PROBLEM" | "DONE";

/**
 * One measure of a document's progress, as its module reports it, such as one language of a text table or one layer of a map.
 *
 * @remarks
 * A facet of kind `LANGUAGE` names a language by its BCP 47 tag; any other kind is a plain name. A facet with nothing
 * to do (`total` of 0) counts as complete. A module that counts by state adds {@link ProgressFacetView.breakdown};
 * one that does not leaves it out, and only `done` and `total` are known.
 *
 * @category Document
 */
export interface ProgressFacetView {
  /** Whether {@link ProgressFacetView.id} is a language tag or a plain name. */
  readonly kind: "LANGUAGE" | "PLAIN";
  /** The language tag or the name of the facet. */
  readonly id: string;
  /** How many of the items are done. */
  readonly done: number;
  /** How many items there are. */
  readonly total: number;
  /**
   * How many items are in each state; states with no item are left out.
   *
   * @remarks
   * Absent when the module reports no breakdown. When present, the counts add up to `total` and `DONE` equals `done`.
   */
  readonly breakdown?: Readonly<Partial<Record<ProgressState, number>>>;
}

/**
 * A document's summary as the server sends it with every read and save.
 *
 * @category Document
 */
export interface DocumentSummaryView {
  /** The document id. */
  readonly id: string;
  /** The id of the module that owns the document type. */
  readonly module: string;
  /** The document type's name within the module. */
  readonly type: string;
  /** The name users see. */
  readonly name: string;
  /** The version to send with the next save; it grows with every stored change. */
  readonly version: number;
  /** The data version the content is stored in. */
  readonly dataVersion: number;
  /** When the document was last changed, as an ISO 8601 instant. */
  readonly updatedAt: string;
  /**
   * Who made the last change, `null` when it is not known; the notices about replaced changes name this person.
   */
  readonly updatedBy: UserReferenceView | null;
  /**
   * The id the saving client gave the save that produced this version, when it gave one; a store recognizes its own
   * save by it when the save's answer was lost.
   *
   * @defaultValue absent: the version was not produced by a save with an id (a rename, a move, a save without one)
   */
  readonly saveId?: string | null;
  /** How far the document is, as its module reports it; empty when the module reports nothing. */
  readonly progress: readonly ProgressFacetView[];
  /**
   * What is left to do in the document, as counts of the work queues its type declares.
   *
   * @remarks
   * Only counts above 0 are listed; an empty list means nothing is open, or the type reports no work.
   */
  readonly work: readonly WorkCountView[];
  /**
   * The folder the document sits in; `null` at the top of the project.
   *
   * @remarks
   * The server always sends it. It is optional so a summary a test or a fake host makes up may leave it out, which
   * reads as the top. Modules never need it: they show the `location` of the documents `useModuleDocuments` returns.
   */
  readonly folder?: string | null;
  /**
   * Where the document sits, for people: its folders from the top down, joined by ` › `; empty at the top.
   *
   * @remarks
   * Display only, never parsed. Optional for the same reason as {@link DocumentSummaryView.folder}.
   */
  readonly location?: string;
}

/**
 * How much of one work queue is open in a document, in the whole document or in one part of it.
 *
 * @remarks
 * A module names its queues in its Java declaration; the server counts them whenever the document is saved. A scope
 * of kind `LANGUAGE` names a language by its BCP 47 tag, for example the Japanese voice lines still to record; a
 * `PLAIN` scope is a name such as a map region.
 *
 * @example
 * ```ts
 * const toPlace = summary.work.find((count) => count.queue === "unplaced-spawns" && count.scope === undefined);
 * ```
 */
export interface WorkCountView {
  /** The id of the queue, as the document type declares it. */
  readonly queue: string;
  /** The part of the document the count is for; absent for the whole document. */
  readonly scope?: {
    /** Whether `id` is a language tag or a plain name; treat an unknown kind like `PLAIN`. */
    readonly kind: "LANGUAGE" | "PLAIN";
    /** The language tag or the name. */
    readonly id: string;
  };
  /** How many items are open; at least 1. */
  readonly count: number;
}

/**
 * A document as one read or save returns it.
 */
export interface DocumentRead {
  /** The summary at the time of the read. */
  readonly summary: DocumentSummaryView;
  /**
   * The content in the server's canonical form, in the summary's data version; for a document stored in parts read
   * with its head alone, `{ head, parts: {} }`.
   */
  readonly content: unknown;
  /**
   * `head` when the document is stored in parts and `content` holds its head alone: the parts exist and are read with
   * `useDocumentParts`, `useGrid` and `useObjectSet`. Absent when the content is whole.
   */
  readonly parts?: "head";
}

/**
 * A refused request, as the host reports it to the store.
 */
export interface ProblemResult {
  /** Marks the result as a problem. */
  readonly kind: "problem";
  /** Why the request was refused. */
  readonly problem: ProblemKind;
  /** The HTTP status, `0` for `network`. */
  readonly status: number;
  /** The server's detail, or the host's sentence for `network`. */
  readonly message: string;
  /**
   * How long the server asked to wait before the next attempt, from its `Retry-After` header, in milliseconds; absent
   * when it named no time.
   */
  readonly retryAfterMs?: number;
  /**
   * The parts whose revision was outdated, for a `version-conflict` of a save of parts: their keys, and `@head` for
   * the head; absent for every other problem.
   */
  readonly conflicts?: readonly string[];
  /** For `write-refused`: the changes the server refused, at least one; absent for every other problem. */
  readonly refused?: readonly RefusedChangeView[];
  /**
   * For a `rejected` save whose head drops layers in use: every layer that has to stay, at least one; absent for every
   * other problem. The parts store puts these layers back and saves the rest.
   */
  readonly usedLayers?: readonly UsedLayerView[];
}

/**
 * The outcome of saving a document's content.
 */
export type SaveResult =
  | {
      /** The server stored the content. */
      readonly kind: "saved";
      /** The stored document, with its new version and the canonical content. */
      readonly read: DocumentRead;
    }
  | ProblemResult;

/**
 * The outcome of reading a document.
 */
export type ReadResult =
  | {
      /** The server sent the document. */
      readonly kind: "read";
      /** The document. */
      readonly read: DocumentRead;
    }
  | {
      /** The document still has the version the request named in `If-None-Match` (HTTP 304). */
      readonly kind: "unchanged";
    }
  | ProblemResult;

/**
 * The outcome of migrating content to the module's current data version.
 */
export type MigrationResult =
  | {
      /** The server migrated the content. */
      readonly kind: "migrated";
      /** The content in the current data version. */
      readonly content: unknown;
      /** The current data version. */
      readonly dataVersion: number;
    }
  | ProblemResult;

/**
 * The body of `PUT /api/v1/projects/{project}/documents/{document}/content`.
 */
export interface SaveContentRequest {
  /** The whole content. */
  readonly content: unknown;
  /** The version the content was based on; an outdated one is refused with `version-conflict`. */
  readonly version: number;
  /** The data version the content is in; another than the module's current one is refused with `data-version`. */
  readonly dataVersion: number;
  /**
   * Names this save, 1 to 64 characters of `A-Z a-z 0-9 - _`: the server returns it in the summary while the version
   * the save produced is the newest, and answers a repeat of the save until then as saved.
   */
  readonly saveId?: string;
}

/**
 * The body of `POST /api/v1/projects/{project}/documents/{document}/migrations`.
 *
 * @remarks
 * The server runs the module's data fixes on the given content and returns it in the current data version. Nothing is
 * stored; the endpoint exists so that changes made with an older editor survive a module upgrade.
 */
export interface MigrationRequest {
  /** The content to migrate. */
  readonly content: unknown;
  /** The data version the content is in; at most the current one. */
  readonly dataVersion: number;
}

/**
 * The response of `POST /api/v1/projects/{project}/documents/{document}/migrations`.
 */
export interface MigrationResponse {
  /** The migrated content, in the server's canonical form. */
  readonly content: unknown;
  /** The data version of the migrated content, the module's current one. */
  readonly dataVersion: number;
}

/**
 * The prefix of a backup's storage key; the full key is `parison.backup.v1:<username>:<documentId>:<slot>`.
 *
 * @remarks
 * The slot names the tab and the stretch of time in which that tab owned the document, so a tab only ever writes its
 * own slot and never overwrites another tab's backup, or one it offers. A key without a slot, as earlier versions
 * wrote it, is read and offered like any other.
 */
export const BACKUP_KEY_PREFIX = "parison.backup.v1";

/**
 * The local backup of a document's unsaved changes, stored as JSON in the browser per user and document.
 *
 * @remarks
 * Both the base and the local content are kept, because the server keeps no history: restoring merges `mine` into
 * the current document three-way against `base`. A backup in an older data version is migrated by the server first.
 */
export interface DocumentBackup {
  /** The content the local changes were based on: the last content the server acknowledged. */
  readonly base: unknown;
  /** The content with the local changes, without the person's values of open conflicts ({@link DocumentBackup.held}). */
  readonly mine: unknown;
  /** The document version of {@link DocumentBackup.base}. */
  readonly baseVersion: number;
  /** The data version both contents are in. */
  readonly dataVersion: number;
  /** When the backup was written, as an ISO 8601 instant. */
  readonly at: string;
  /**
   * Why the changes were left unsaved when the backup was written last.
   *
   * @defaultValue "crash" when absent, as in backups of earlier versions
   */
  readonly reason?: BackupReason;
  /**
   * How many conflicts were waiting for the person's decision ({@link DocumentBackup.held}); restoring holds them
   * again.
   *
   * @defaultValue 0 when absent
   */
  readonly conflicts?: number;
  /**
   * The conflicts that waited for the person's decision: each place with the person's value (absent when they removed
   * the place) and who saved the other value; for a conflict about the order of an array its key (`null` for a set
   * of plain values); for an element both sides added under one number the key property (`added`); for a value the
   * server refused because the person may not change its place, `refused`. A restore holds them again;
   * {@link DocumentBackup.mine} has the other value at each place.
   *
   * @defaultValue none
   */
  readonly held?: readonly {
    readonly path: JsonPath;
    readonly mine?: unknown;
    readonly by: UserReferenceView | null;
    readonly order?: string | null;
    readonly added?: string;
    readonly refused?: boolean;
  }[];
  /**
   * The saves sent for {@link DocumentBackup.baseVersion} without an answer, the oldest first: each with its save id
   * and its content, absent when that is {@link DocumentBackup.mine}. One of them may be stored by the time of a
   * restore or later; by this the restore knows it from other people's changes, so that a change the person took back
   * while its save was on its way stays taken back.
   *
   * @defaultValue none
   */
  readonly unanswered?: readonly { readonly id: string; readonly content?: unknown }[];
}

/**
 * Why a backup holds changes that were not saved.
 *
 * @remarks
 * - `crash`: the page went away while the changes were unsaved, for example because the browser closed or crashed, or
 *   it was reloaded while offline.
 * - `moduleUpdated`: the module was updated while the changes were unsaved; they wait in the backup for the reload
 *   with the new module, which migrates them on restore.
 * - `otherTab`: another tab of the same user took the document over before the changes could be saved.
 * - `closed`: the document was closed while its changes could not be saved, for example offline.
 */
export type BackupReason = "crash" | "moduleUpdated" | "otherTab" | "closed";

/**
 * The name of the `BroadcastChannel` over which the tabs of one browser agree which tab owns a document.
 */
export const DOCUMENT_CHANNEL = "parison-documents";

/**
 * A message on {@link DOCUMENT_CHANNEL}.
 *
 * @remarks
 * One tab at a time owns a document's unsaved changes; the others show the document read-only (`otherTab`). The
 * owner holds a lease that it renews with a `heartbeat` every `DOCUMENT_TIMING.heartbeatMs`; a lease not renewed for
 * `DOCUMENT_TIMING.leaseMs` has lapsed, for example because the owning tab crashed, and the next tab that needs the
 * document claims it.
 *
 * - `claim`: the sending tab takes the document over. The previous owner saves once, writes its backup, stops
 *   editing and answers with `release`.
 * - `release`: the sending tab gives the document up, after closing its store or answering a claim.
 * - `saved`: the owner saved, or the person decided there about a backup; other tabs re-read the document.
 * - `heartbeat`: the owner renews its lease.
 * - `hello`: a tab that does not own the document asks who does; the owner answers with a `heartbeat`.
 *
 * A message with another `v` comes from another version of the shell, in a tab that was not reloaded yet; it is
 * ignored, and so is a message of another user, from a tab whose user signed out and another signed in. Where the
 * browser has Web Locks, the lock of the document decides who owns it, and the messages only speed things up.
 */
export interface DocumentChannelMessage {
  /** The format version of the message, 1. */
  readonly v: 1;
  /** What happened. */
  readonly kind: "claim" | "release" | "saved" | "heartbeat" | "hello";
  /** The document it concerns. */
  readonly documentId: string;
  /** The sending tab's id, random per tab and page load. */
  readonly tab: string;
  /** The login name of the user the sending tab's store belongs to. */
  readonly user: string;
  /**
   * When the message was sent, in milliseconds since the epoch. A claim heard a lease later comes from a tab that
   * stopped waiting and owns the document by now.
   *
   * @defaultValue unknown when absent, as from a tab with an earlier version of the shell
   */
  readonly at?: number;
  /**
   * On a `claim`: the sending tab owns the document already, so the previous owner no longer saves.
   *
   * @defaultValue false
   */
  readonly taken?: boolean;
}

/**
 * The timing of a document store, in milliseconds.
 *
 * @remarks
 * The values are part of the contract: the shell's behavior, the guide and tests built on the fake clock rely on
 * them.
 */
export interface DocumentTiming {
  /** The pause after the last change before a save starts; also the pause that ends a run of joined changes. */
  readonly quietMs: number;
  /** The longest time from the first unsaved change to the start of a save, however long the typing goes on. */
  readonly maxDelayMs: number;
  /** The pause after an unacknowledged change before its backup is written. */
  readonly backupMs: number;
  /** The interval of re-reads while a view of the document is visible. */
  readonly refreshMs: number;
  /** The first pause before a retryable failed save is tried again; it doubles with every failure. */
  readonly retryFirstMs: number;
  /** The longest pause between retries. */
  readonly retryMaxMs: number;
  /** The interval at which the owning tab renews its lease on a document. */
  readonly heartbeatMs: number;
  /** How long a lease lasts without a heartbeat. */
  readonly leaseMs: number;
}

/**
 * The timing of every document store.
 *
 * @example
 * ```ts
 * view.document.handle.change((table) => renameKey(table, id, "menu.start"));
 * await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
 * expect(view.host.server.saves).toHaveLength(1);
 * ```
 */
export const DOCUMENT_TIMING: DocumentTiming = Object.freeze({
  quietMs: 800,
  maxDelayMs: 4_000,
  backupMs: 500,
  refreshMs: 30_000,
  retryFirstMs: 1_000,
  retryMaxMs: 30_000,
  heartbeatMs: 2_000,
  leaseMs: 6_000,
});
