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
 * The contract between the shell and the SDK: the bridge the shell implements, the document stores the SDK keeps for
 * it, and the properties of the components that connect the two.
 *
 * @remarks
 * Only the shell and the SDK's test host use these types. A module never sees the bridge or a store directly; it
 * reaches them through the SDK's hooks.
 *
 * @packageDocumentation
 */

import type { ReactNode } from "react";

import type {
  CurrentUser,
  EditorContext,
  Permissions,
  PersonActivitiesState,
  PreferenceValues,
  ProjectLanguagesState,
  ProjectWork,
  ResumePoint,
  ShellPlace,
  ThemeState,
  UiLanguage,
  ViewIntent,
  ViewShortcutGroup,
  WorkingLanguage,
} from "./context.ts";
import type { HostAssets } from "./assets.ts";
import type { DescribedContribution } from "./extensions.ts";
import type { ReferenceUsesAnswer } from "./references.ts";
import type { HostComments } from "./comments.ts";
import type { EffectiveAccessView } from "./permissions.ts";
import type { HostSuggestions } from "./suggestions.ts";
import type { HostProblems } from "../context/problems.ts";
import type { ContentProblem, DocumentHandle, JsonPath, SaveState } from "./document.ts";
import type { ConfirmRequest, Toast } from "./feedback.ts";
import type { LiveHost } from "./live.ts";
import type { CatalogsByLanguage, MessageValues } from "./messages.ts";
import type { HostPerson } from "./person.ts";
import type { DocumentTypeRef, ModuleUiDefinition } from "./module.ts";
import type {
  ObjectSearchOutcome,
  ObjectSearchRequest,
  PartChanges,
  PartIndexPage,
  PartIndexResult,
  PartsReadRequest,
  PartsReadResult,
  PartsRestoreRequest,
  PartsSaveResult,
} from "./parts.ts";
import type { BackupReason, DocumentRead, DocumentSummaryView, MigrationResult, ReadResult, SaveResult } from "./protocol.ts";
import type { ResolvedService } from "./services.ts";
import type { ModulePresence, ResolvedContribution, SlotDefinition } from "./slots.ts";
import type { ContentChangeKind, ContentRevision, HistoryQuery, HistoryRetention, LastChange, LiveStroke, StrokeCells, StrokeQuery } from "../history/types.ts";

/**
 * Time as the store sees it: the current instant and timers.
 *
 * @remarks
 * The store never reads `Date.now()` or calls `setTimeout` itself, so tests drive it with a fake clock.
 *
 * @category Context
 */
export interface HostClock {
  /**
   * Returns the current instant.
   *
   * @returns milliseconds since the epoch
   */
  now(): number;
  /**
   * Runs a callback once after a delay.
   *
   * @param callback - what to run
   * @param delayMs - the delay in milliseconds, at least 0
   * @returns a function that cancels the timer; calling it after the callback ran does nothing
   */
  schedule(callback: () => void, delayMs: number): () => void;
}

/**
 * A channel between the browser tabs of the same origin, as `BroadcastChannel` provides one.
 *
 * @remarks
 * The store uses it so that only one tab at a time owns a document's unsaved changes.
 */
export interface HostChannel {
  /**
   * Sends a message to every other tab listening on the channel; the sending tab does not receive it.
   *
   * @param message - a structured-cloneable value
   */
  postMessage(message: unknown): void;
  /**
   * Listens for messages from other tabs.
   *
   * @param listener - called with each message
   * @returns a function that stops listening
   */
  subscribe(listener: (message: unknown) => void): () => void;
  /**
   * Closes the channel; afterwards it neither sends nor receives.
   */
  close(): void;
}

/**
 * The options of a lock request, the part of the Web Locks API's `LockOptions` the store uses.
 */
export interface HostLockOptions {
  /** Grant the lock only if it is free at once; otherwise the callback runs with `null`. */
  readonly ifAvailable?: boolean;
  /** Take the lock away from its holder, whose request then rejects with an `AbortError`. */
  readonly steal?: boolean;
  /** Withdraws a request that is still waiting; the request then rejects with an `AbortError`. */
  readonly signal?: AbortSignal;
}

/**
 * Locks shared by the browser tabs of the same origin, as the Web Locks API (`navigator.locks`) provides them.
 *
 * @remarks
 * The store holds an exclusive lock per user and document while its tab owns the document's unsaved changes, so two
 * tabs can never both own one, whatever messages get lost and however much the browser throttles a hidden tab. The
 * browser releases the locks of a tab that closes or crashes, which hands the document to a waiting tab at once.
 * `navigator.locks` satisfies this interface as it is.
 */
export interface HostLocks {
  /**
   * Requests an exclusive lock and holds it until the promise the callback returns settles.
   *
   * @param name - the lock's name
   * @param options - whether to wait, to give up at once, or to steal the lock
   * @param callback - called with the lock once it is granted, or with `null` for `ifAvailable` when it is taken
   * @returns a promise that settles with the callback's promise, or rejects when the request was withdrawn or the
   *   lock was stolen
   */
  request(name: string, options: HostLockOptions, callback: (lock: object | null) => Promise<void>): Promise<void>;
}

/**
 * What the user did with the window that matters for saving and re-reading.
 *
 * @remarks
 * - `focus`: the window regained focus; stores re-read their documents and the host refreshes permissions.
 * - `hidden`: the page became hidden; stores save at once.
 * - `visible`: the page became visible again; stores resume their periodic re-reads.
 *
 * Without locks, a tab takes a document over from a tab whose lease lapsed only while it is visible, because browsers
 * throttle the timers of hidden tabs so much that their leases seem to lapse; the owning tab renews its lease at once
 * on every visibility change.
 */
export type HostActivity = "focus" | "hidden" | "visible";

/**
 * Everything the SDK needs from the shell, implemented by the shell and by the SDK's test host.
 *
 * @remarks
 * The bridge is the only way SDK code reaches the shell: the shell's stores, its data layer, its API client and its
 * router stay private. Every method may be called at any time after the bridge was handed to the host provider; the
 * subscription methods return a function that ends the subscription, and calling it twice does nothing.
 *
 * Document requests never throw: every refusal, network failure included, resolves to a `problem` result.
 */
export interface HostBridge {
  /** The SDK version of the shell, the `SDK_VERSION` its bundle contains. */
  readonly sdkVersion: string;
  /** The clock of the stores. */
  readonly clock: HostClock;
  /**
   * Returns the signed-in user.
   *
   * @remarks
   * `useCurrentUser` reads it once per bridge, so a shell in which another user signs in hands the provider a new
   * bridge and opens the documents again in a new registry. The stores keep the user they were opened for.
   *
   * @returns the user
   */
  currentUser(): CurrentUser;
  /**
   * Returns the signed-in user's permissions in a project, as last known.
   *
   * @param projectId - the project
   * @returns the permissions
   */
  permissions(projectId: string): Permissions;
  /**
   * Listens for changes of the permissions in a project.
   *
   * @remarks
   * The listener may be told without a change as well: after the server refused every request of the person for a
   * reason other than their role and lets them through again, what waits is tried again at once.
   *
   * @param projectId - the project
   * @param listener - called after the permissions changed
   * @returns a function that stops listening
   */
  subscribePermissions(projectId: string, listener: () => void): () => void;
  /**
   * Asks the shell to load the permissions in a project again, for example after a 403.
   *
   * @param projectId - the project
   */
  refreshPermissions(projectId: string): void;
  /**
   * Returns the signed-in user's effective access in a project: the role, narrowed per module and per module scope.
   *
   * @remarks
   * Optional, and `null` while the shell does not know it: callers then go by the role of
   * {@link HostBridge.permissions} alone, which never forbids more than the server. The listeners of
   * {@link HostBridge.subscribePermissions} are told when it changes, and {@link HostBridge.refreshPermissions} reads it
   * again together with the role.
   *
   * @param projectId - the project
   * @returns the access, or `null` when unknown
   */
  effectiveAccess?(projectId: string): EffectiveAccessView | null;
  /**
   * Returns the language the user works in within a project.
   *
   * @param projectId - the project
   * @returns the language's BCP 47 tag, or `null` when the user has not chosen one
   */
  workingLanguage(projectId: string): WorkingLanguage;
  /**
   * Listens for changes of the working language in a project, including those made in another tab.
   *
   * @param projectId - the project
   * @param listener - called after the working language changed
   * @returns a function that stops listening
   */
  subscribeWorkingLanguage(projectId: string, listener: () => void): () => void;
  /**
   * Sets the language the user works in within a project and remembers it in the user's profile for the project.
   *
   * @remarks
   * The working language is the shell's preference `language`; the bridge writes it as the shell, whichever module's
   * view calls this.
   *
   * @param projectId - the project
   * @param language - the language's BCP 47 tag, or `null` to forget the choice
   */
  setWorkingLanguage(projectId: string, language: WorkingLanguage): void;
  /**
   * Returns the stored preferences of one namespace.
   *
   * @remarks
   * The same object is returned until something changes. Before the first read from the server finishes, the bridge
   * returns what it cached in the browser, or an empty object.
   *
   * @param projectId - the project, `null` for the preferences that apply in every project, or a document's scope from
   *   `documentPreferenceScope`
   * @param namespace - the module id, or `shell`
   * @returns the values by key
   */
  preferences(projectId: string | null, namespace: string): PreferenceValues;
  /**
   * Listens for changes of the preferences of a scope, including those made in another tab or on another device, which
   * arrive when the window regains focus; the first listener starts the first read.
   *
   * @param projectId - the project, `null` for the preferences that apply in every project, or a document's scope from
   *   `documentPreferenceScope`
   * @param listener - called after a namespace of the scope changed
   * @returns a function that stops listening
   */
  subscribePreferences(projectId: string | null, listener: () => void): () => void;
  /**
   * Changes one preference; the bridge applies it at once and writes it to the server shortly after.
   *
   * @param projectId - the project, `null` for the preferences that apply in every project, or a document's scope from
   *   `documentPreferenceScope`
   * @param namespace - the module id, or `shell`
   * @param key - the preference's key
   * @param value - the new JSON value, or `undefined` to remove the stored value
   * @param module - the module that writes, or `null` when the shell writes on the person's behalf
   */
  setPreference(projectId: string | null, namespace: string, key: string, value: unknown, module: string | null): void;
  /**
   * Returns what the latest opening of a document asked its view to show.
   *
   * @param documentId - the document
   * @returns the intent, a new object for every opening, or `null` when the document was opened plainly
   */
  viewIntent(documentId: string): ViewIntent | null;
  /**
   * Listens for new openings of a document.
   *
   * @param documentId - the document
   * @param listener - called after each opening
   * @returns a function that stops listening
   */
  subscribeViewIntent(documentId: string, listener: () => void): () => void;
  /**
   * Opens a document of the current project in the shell, optionally on a piece of work.
   *
   * @param documentId - the document
   * @param intent - what the view should show, or `null` to open it plainly
   */
  openDocument(documentId: string, intent: ViewIntent | null): void;
  /**
   * Opens a page of the shell in the current project, such as its Languages page.
   *
   * @param place - the page
   */
  openPlace(place: ShellPlace): void;
  /**
   * Tells the shell where the person is in a view, for "Continue" on the start page.
   *
   * @remarks
   * The shell keeps the latest point per project in the person's profile and writes it at most every ten seconds.
   * `null` reports that the view has nothing to come back to; the shell then keeps the point it had.
   *
   * @param projectId - the project
   * @param documentId - the document the view shows
   * @param module - the module whose view reports it
   * @param point - the point, or `null`
   */
  reportResumePoint(projectId: string, documentId: string, module: string, point: ResumePoint | null): void;
  /**
   * Tells the shell which keyboard shortcuts a view offers now, for the shortcut sheet the person opens with `?`.
   *
   * @param documentId - the document the view shows
   * @param module - the module whose view reports them
   * @param groups - the shortcuts by group, or `null` when the view is gone
   */
  reportShortcuts(documentId: string, module: string, groups: readonly ViewShortcutGroup[] | null): void;
  /**
   * Returns the activities the signed-in person chose in a project, as far as they are known.
   *
   * @param projectId - the project
   * @returns the state; the same object until it changes
   */
  personActivities(projectId: string): PersonActivitiesState;
  /**
   * Listens for changes of the person's activities in a project, such as a new choice on "How I work here"; the
   * first listener starts the first read.
   *
   * @param projectId - the project
   * @param listener - called after the activities changed
   * @returns a function that stops listening
   */
  subscribePersonActivities(projectId: string, listener: () => void): () => void;
  /**
   * Returns the languages of a project as far as they are known.
   *
   * @param projectId - the project
   * @returns the state; the same object until it changes
   */
  projectLanguages(projectId: string): ProjectLanguagesState;
  /**
   * Listens for changes of a project's languages; the first listener starts the first read.
   *
   * @param projectId - the project
   * @param listener - called after the languages changed
   * @returns a function that stops listening
   */
  subscribeProjectLanguages(projectId: string, listener: () => void): () => void;
  /**
   * Returns what is known about the documents of a project and their progress.
   *
   * @remarks
   * The same object is returned until something changes, so a subscribed view does not re-render without cause.
   *
   * @param projectId - the project
   * @returns the project's work; `loading` with no documents before the first read
   */
  projectWork(projectId: string): ProjectWork;
  /**
   * Listens for changes of the project's work; the first listener starts the first read.
   *
   * @param projectId - the project
   * @param listener - called after the work changed
   * @returns a function that stops listening
   */
  subscribeProjectWork(projectId: string, listener: () => void): () => void;
  /**
   * Asks the shell to read the documents of a project again.
   *
   * @param projectId - the project
   */
  refreshProjectWork(projectId: string): void;
  /**
   * Returns the interface language.
   *
   * @returns the language
   */
  language(): UiLanguage;
  /**
   * Listens for changes of the interface language.
   *
   * @param listener - called after the language changed
   * @returns a function that stops listening
   */
  subscribeLanguage(listener: () => void): () => void;
  /**
   * Returns the look the user asked for.
   *
   * @returns the theme
   */
  theme(): ThemeState;
  /**
   * Listens for changes of the theme.
   *
   * @param listener - called after the theme changed
   * @returns a function that stops listening
   */
  subscribeTheme(listener: () => void): () => void;
  /**
   * Listens for focus and visibility changes of the window.
   *
   * @param listener - called with each change
   * @returns a function that stops listening
   */
  subscribeActivity(listener: (activity: HostActivity) => void): () => void;
  /**
   * Shows a toast.
   *
   * @param toast - the toast
   */
  toast(toast: Toast): void;
  /**
   * Asks the user a yes-or-no question in a modal dialog.
   *
   * @param request - the question
   * @returns a promise of `true` when the user confirmed, `false` when they canceled or dismissed the dialog
   */
  confirm(request: ConfirmRequest): Promise<boolean>;
  /**
   * Registers catalogs under a namespace; registering a namespace again replaces its catalogs.
   *
   * @param namespace - the namespace, a module id or a package namespace such as `parison.ui`
   * @param catalogs - the catalogs per language
   */
  registerMessages(namespace: string, catalogs: CatalogsByLanguage): void;
  /**
   * Translates a key of a registered namespace, falling back to English.
   *
   * @remarks
   * Runs outside React too; the store's `describe` and `validate` calls reach it through `Messages.translate`.
   *
   * @param namespace - the namespace
   * @param key - the key, levels joined with dots
   * @param values - the values to interpolate; `count` selects the plural form
   * @param language - the language to translate into; by default the interface language
   * @returns the text, or the key itself when neither the language nor English has it
   */
  translate(namespace: string, key: string, values?: MessageValues, language?: UiLanguage): string;
  /**
   * Tells whether catalogs are registered under a namespace.
   *
   * @param namespace - the namespace
   * @returns `true` once {@link HostBridge.registerMessages} was called for it
   */
  hasMessages(namespace: string): boolean;
  /**
   * Reads a document without recording that the user opened it.
   *
   * @remarks
   * A document of a type stored in parts is always read with its head alone: the read's content is
   * `{ head, parts: {} }` and {@link DocumentRead.parts} is `"head"`. Its parts are never part of this read, however
   * few there are; read them with {@link HostBridge.readParts}. Every other document is read whole.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param ifNoneMatch - the version the caller has; the result is `unchanged` while the document still has it, and
   *   `null` always reads
   * @param signal - aborts the request; an aborted read resolves to a `network` problem with status 0, and the store
   *   ignores the outcome of every read it aborted itself
   * @returns a promise of the outcome
   */
  readDocument(projectId: string, documentId: string, ifNoneMatch: number | null, signal?: AbortSignal): Promise<ReadResult>;
  /**
   * Saves a document's whole content.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param content - the content
   * @param version - the version the content is based on
   * @param dataVersion - the data version the content is in
   * @param kind - why the content changes, for the content history: `restore` when the save carries a value written
   *   back from the history; an `edit` when absent
   * @param saveId - names this save's content, 1 to 64 characters of `A-Z a-z 0-9 - _`: the server keeps it with the
   *   version the save produces and returns it in the summary, and answers a repeat of the save, while that version
   *   is still the newest, as saved instead of as a version conflict
   * @returns a promise of the outcome
   */
  saveContent(
    projectId: string,
    documentId: string,
    content: unknown,
    version: number,
    dataVersion: number,
    kind?: ContentChangeKind,
    saveId?: string,
  ): Promise<SaveResult>;
  /**
   * Reads one page of a document's content history, newest first.
   *
   * @remarks
   * A page shorter than the query's limit is the last one. A change that a later save continued moves to that save's
   * time, so a caller that pages while someone edits may meet an id again and keeps the newest copy.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param query - the path prefix, the cursor and the page size
   * @param signal - aborts the request
   * @returns a promise of the changes, newest first; it rejects when they cannot be read
   */
  readHistory(projectId: string, documentId: string, query: HistoryQuery, signal?: AbortSignal): Promise<readonly ContentRevision[]>;
  /**
   * Reads who changed each property under a path last, and when.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param prefix - the history path below which to look; the empty string for the whole content
   * @param signal - aborts the request
   * @returns a promise of the latest change by history path; properties without a change are missing; it rejects
   *   when they cannot be read
   */
  readLastChanges(projectId: string, documentId: string, prefix: string, signal?: AbortSignal): Promise<ReadonlyMap<string, LastChange>>;
  /**
   * Reads how long the server keeps the content history, for the line under a history that says so.
   *
   * @remarks
   * The value is fixed for a run of the server, so callers ask once per bridge and keep the answer.
   *
   * @returns a promise of the retention, or of `null` when the server does not say; it never rejects
   */
  readHistoryRetention(): Promise<HistoryRetention | null>;
  /**
   * Has the server migrate content to the document type's current data version, without storing anything.
   *
   * @param projectId - the project
   * @param documentId - the document whose type's data fixes apply
   * @param content - the content to migrate
   * @param dataVersion - the data version the content is in
   * @returns a promise of the outcome
   */
  migrateContent(projectId: string, documentId: string, content: unknown, dataVersion: number): Promise<MigrationResult>;
  /**
   * Reads one page of the index of a document stored in parts: each part's key, revision, hash, size and data
   * version, sorted by key.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param page - where the page starts and how long it is; the first page of the server's length when absent
   * @param signal - aborts the request; an aborted read resolves to a `network` problem
   * @returns a promise of the outcome; its `next` names the key to continue after, `null` on the last page; a
   *   document whose type is not stored in parts is `rejected`
   */
  readPartIndex(projectId: string, documentId: string, page?: PartIndexPage, signal?: AbortSignal): Promise<PartIndexResult>;
  /**
   * Reads the head and some parts of a document stored in parts, migrated to the current data version.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the keys, at most `PART_LIMITS.maxKeysPerRead`, and whether to read the head
   * @param signal - aborts the request; an aborted read resolves to a `network` problem
   * @returns a promise of the outcome
   */
  readParts(projectId: string, documentId: string, request: PartsReadRequest, signal?: AbortSignal): Promise<PartsReadResult>;
  /**
   * Saves changed parts and, optionally, the head of a document stored in parts, all or nothing.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param changes - the changes with the revisions they are based on
   * @param kind - why the content changes, for the content history; an `edit` when absent
   * @returns a promise of the outcome; an outdated revision is a `version-conflict` whose `conflicts` names the parts
   */
  savePartChanges(projectId: string, documentId: string, changes: PartChanges, kind?: ContentChangeKind): Promise<PartsSaveResult>;
  /**
   * Restores one part, the head alone, or the head and every part of a document stored in parts as they were at a
   * time.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the time and, optionally, the part key or `@head`
   * @returns a promise of the outcome, shaped like a save's; the restored head is in `head`, every restored part in
   *   `parts`
   */
  restoreParts(projectId: string, documentId: string, request: PartsRestoreRequest): Promise<PartsSaveResult>;
  /**
   * Searches the objects of one object kind of a document stored in parts, in every bucket the server stores.
   *
   * @remarks
   * Reading the document is enough, as for {@link HostBridge.readParts}. The results come by layer id and then by
   * object id, at most the request's limit, with `truncated` saying whether more matched, the document `version` the
   * answer was computed at and the number of `skipped` buckets the server could not read. A person who searches more
   * often than `OBJECT_SEARCH_LIMITS.perSecond` a second beyond `OBJECT_SEARCH_LIMITS.burst` is refused.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param request - the kind, the query, the layers and the limit
   * @param signal - aborts the request; an aborted search resolves to a `network` problem
   * @returns a promise of the outcome; a kind that is no object kind of the type, a blank or too long query, or a
   *   document whose type is not stored in parts is `rejected`, and a search over the person's budget a `server`
   *   problem with the time to wait
   */
  searchObjects(projectId: string, documentId: string, request: ObjectSearchRequest, signal?: AbortSignal): Promise<ObjectSearchOutcome>;
  /**
   * Reads a page of the stroke journal of a document edited live: one entry per stroke, newest first.
   *
   * @remarks
   * Optional, like {@link HostBridge.live}: a host without it has no stroke history, and `useStrokeHistory` says so.
   * Reading the document is enough.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param query - the page
   * @param signal - aborts the request
   * @returns a promise of the strokes, newest first; it rejects when the server refuses or cannot be reached
   */
  readStrokes?(projectId: string, documentId: string, query: StrokeQuery, signal?: AbortSignal): Promise<readonly LiveStroke[]>;
  /**
   * Reads the cells a grid stroke changed, before and after it, for a restore that writes back only those cells.
   *
   * @remarks
   * Optional, like {@link HostBridge.readStrokes}. The answer is bounded to 64 chunks; a stroke that changed objects,
   * or one journaled before the server kept its boundary, is refused.
   *
   * @param projectId - the project
   * @param documentId - the document
   * @param strokeId - the journal entry's id
   * @param signal - aborts the request
   * @returns a promise of the cells; it rejects when the server refuses or cannot be reached
   */
  readStrokeCells?(projectId: string, documentId: string, strokeId: string, signal?: AbortSignal): Promise<StrokeCells>;
  /**
   * Tells the shell that a document was saved, so it can update its own caches (tree, header, tabs, progress).
   *
   * @param summary - the summary the save returned, progress included
   */
  documentSaved(summary: DocumentSummaryView): void;
  /**
   * Tells the shell that the session expired during a document request, so it can ask the user to sign in again.
   *
   * @remarks
   * After the user signed in, the shell calls {@link DocumentStoreRegistry.resume}.
   */
  sessionExpired(): void;
  /**
   * Returns the storage for backups.
   *
   * @remarks
   * A write can fail because the storage's quota is used up. The store catches that, keeps working without the
   * backup, tells the user once per document in an error toast that unsaved changes are not backed up, and tries again
   * with the next backup.
   *
   * @returns the browser's local storage, or `null` when it is unavailable; then there are no backups and no error
   */
  storage(): Storage | null;
  /**
   * Opens a channel between the tabs of this origin.
   *
   * @param name - the channel's name
   * @returns the channel, or `null` when the browser has none; then every tab acts as the only one
   */
  channel(name: string): HostChannel | null;
  /**
   * Returns the locks shared by the tabs of this origin.
   *
   * @remarks
   * Optional: without it, or when it returns `null`, the tabs agree on ownership with leases over the channel alone,
   * which a lost message or a throttled hidden tab can confuse. The shell returns `navigator.locks` where the browser
   * has it.
   *
   * @returns the locks, or `null` when the browser has none
   */
  locks?(): HostLocks | null;
  /**
   * Returns the live channel: presence and the stream of operations per document.
   *
   * @remarks
   * Optional: without it, or when it returns `null`, views see the status `unavailable`, nobody else, and operations
   * that are rejected with the reason `offline`. A live demo has none.
   *
   * @returns the channel, or `null` when the host has none
   */
  live?(): LiveHost | null;
  /**
   * Returns the project's files: the list the person sees, their bytes, their uses, and the shell's picker, upload
   * and replacement.
   *
   * @remarks
   * Optional: without it, or when it returns `null`, every reference reads as `not-available`, a pick answers `null`,
   * and an upload or a replacement rejects with the reason `failed`.
   *
   * @returns the files, or `null` when the host has none
   */
  assets?(): HostAssets | null;
  /**
   * Reads what the modules enabled in a project contribute on the server to a described extension point.
   *
   * @remarks
   * Optional: a host without it has no described points, and `useDescribedContributions` answers `ready` with no
   * items. Every member of the project may read it.
   *
   * @param projectId - the project
   * @param pointId - the point, `<owner>/<name>@<major>`, such as `core.map/object-kinds@1`
   * @param signal - aborts the request
   * @returns a promise of the contributions, ordered by contributor id, or of `null` when no installed, active module
   *   declares a described point of this id; it rejects when the server cannot be reached or refuses otherwise
   */
  readExtensions?(projectId: string, pointId: string, signal?: AbortSignal): Promise<readonly DescribedContribution[] | null>;
  /**
   * Reads which documents the person sees refer to a target of a declared reference kind.
   *
   * @remarks
   * Optional: a host without it has no reference index, and `useReferenceUses` answers `failed`.
   *
   * @param projectId - the project
   * @param kind - the reference kind, such as `core.map/location`; 1 to 255 characters, not blank
   * @param target - the target as the kind's codec writes it, such as `<map id>#<object id>`; 1 to 255 characters,
   *   not blank
   * @param signal - aborts the request
   * @returns a promise of the uses, or of `null` when no installed module declares the kind; it rejects when the
   *   server cannot be reached or refuses otherwise
   */
  readReferenceUses?(projectId: string, kind: string, target: string, signal?: AbortSignal): Promise<ReferenceUsesAnswer | null>;
  /**
   * Reads which documents the person sees use the objects of some layers of a document, as the server judges it when
   * the layers are deleted: references the layers' own objects hold do not count.
   *
   * @remarks
   * Optional: a host without it has no reference index, and the reader of `useLayerUses` answers `null`.
   *
   * @param projectId - the project
   * @param documentId - the document, of a type that stores its content in parts
   * @param kind - the name of the object kind, such as `objects`
   * @param layers - the layer ids, 1 to `LAYER_USES_MAX`
   * @returns a promise of the uses; it rejects when the server cannot be reached or refuses
   */
  readLayerUses?(projectId: string, documentId: string, kind: string, layers: readonly string[]): Promise<ReferenceUsesAnswer>;
  /**
   * Runs an action of a module on the server as the signed-in person and resolves with its output.
   *
   * @remarks
   * Optional: a host without it runs no actions, and `useAction` rejects every run. The server runs the action with
   * the person's rights and stores its changes all or nothing, under the person.
   *
   * @param projectId - the project
   * @param actionId - the action's id, `<module>.<name>`
   * @param version - the version of input and output the caller was built against
   * @param input - the input, as JSON
   * @returns a promise of the output, as JSON; it rejects with an `Error` carrying the server's sentence when the server
   *   refuses the run, the action fails or the server cannot be reached
   */
  runAction?(projectId: string, actionId: string, version: number, input: unknown): Promise<unknown>;
  /**
   * Returns the comments of the project's documents.
   *
   * @remarks
   * Optional: without it, or when it returns `null`, `useComments` answers `unavailable`, as in a live demo.
   *
   * @returns the comments, or `null` when the host has none
   */
  comments?(): HostComments | null;
  /**
   * Returns the suggestions agents left on the project's documents.
   *
   * @remarks
   * Optional: without it, or when it returns `null`, `useSuggestions` answers with no suggestions and status `off`.
   *
   * @returns the suggestions, or `null` when the host has none
   */
  suggestions?(): HostSuggestions | null;
  /**
   * Returns the problems the server lists for the project's documents, as the person sees them.
   *
   * @remarks
   * Optional: without it, or when it returns `null`, `useProblems` answers with no problems and status `off`.
   *
   * @returns the problem lists, or `null` when the host has none
   */
  problems?(): HostProblems | null;
  /**
   * Returns the person the host works for, with their presence and what modules keep for them in the browser.
   *
   * @remarks
   * Optional: without it, `usePerson` names the current user, who is always here, and the browser keeps nothing.
   *
   * @returns the person; the same object for as long as they work in this page
   */
  person?(): HostPerson;
}


/**
 * A backup of unsaved changes the store found when this tab took the document: on opening it, or on taking it over
 * from another tab.
 *
 * @remarks
 * Every backup of the user for the document is offered, the newest first, one at a time: restoring or discarding one
 * offers the next. An offered backup stays in the storage until the user restores or discards it, also across reloads
 * and closing the document, whatever the store backs up meanwhile.
 *
 * Only a backup in the document's data version or an older one is offered; an older one is migrated by the server
 * when it is restored. A backup in a newer data version than the document's, left by a newer module that was since
 * replaced by an older one, is not offered and stays in the storage untouched, until the document reaches that data
 * version again or the user logs out.
 */
export interface BackupOffer {
  /** When the backup was written, as an ISO 8601 instant. */
  readonly at: string;
  /** The data version of the backup. */
  readonly dataVersion: number;
  /** Whether restoring needs the server to migrate the backup first, because the document's data version moved. */
  readonly needsMigration: boolean;
  /**
   * Why the changes were left unsaved; the shell restores a `moduleUpdated` backup without asking after the reload it
   * started itself for the new module version.
   */
  readonly reason: BackupReason;
  /** How many conflicts waiting for a decision the backup holds; restoring shows them as conflicts again. */
  readonly conflicts: number;
}

/**
 * A merge result waiting for the user's review.
 *
 * @remarks
 * The review ends in one of three ways: {@link DocumentStore.takeTheirs}; a change after which the module's `validate`
 * finds no problems, when the review holds only such problems; or {@link DocumentStore.retryReview}, which sends the
 * content again, for example after the user fixed what the server rejected.
 */
export interface DocumentReview {
  /** The problems the module's `validate` found, empty when only the server rejected the content. */
  readonly problems: readonly ContentProblem[];
  /** The server's reason when it rejected the merged content with 422, otherwise `null`. */
  readonly rejection: string | null;
}

/**
 * Whether this tab owns a document's unsaved changes.
 *
 * @remarks
 * - `owner`: this tab edits the document.
 * - `otherTab`: another tab owns the document; this tab shows it read-only, with the save state `readOnly` and the
 *   reason `otherTab`, until that tab saved or closed, or until {@link DocumentStore.claimOwnership}.
 */
export type DocumentOwnership = "owner" | "otherTab";

/**
 * A parts store as it reports its save state to the document's store.
 */
export interface PartsSaveSource {
  /** Rises with every parts store made for a document; a report from an older store than the last one is ignored. */
  readonly generation: number;
  /**
   * Saves the store's unsaved parts now.
   *
   * @returns a promise that settles when the save ended
   */
  readonly flush: () => Promise<void>;
}

/**
 * Everything the shell shows about one document store, as one immutable snapshot.
 *
 * @remarks
 * The shell sees the content as `unknown`: it never needs its shape. Only `useDocument` narrows it, to the type of
 * the view's {@link DocumentTypeRef}, whose `parse` the store applied.
 */
export interface DocumentStoreSnapshot {
  /** The handle views receive. */
  readonly handle: DocumentHandle<unknown>;
  /** The latest summary the server sent. */
  readonly summary: DocumentSummaryView;
  /** The merge result waiting for review, or `null`. */
  readonly review: DocumentReview | null;
  /**
   * The newest backup found when this tab took the document that the user has neither restored nor discarded, or
   * `null`.
   */
  readonly backup: BackupOffer | null;
  /** How many backups are offered, {@link DocumentStoreSnapshot.backup} included; 0 when none is. */
  readonly backupCount: number;
  /** Whether this tab owns the unsaved changes. */
  readonly ownership: DocumentOwnership;
  /**
   * Whether this tab gave the document up with unsaved changes that nobody has decided about yet: they wait as a
   * backup, which the tab that owns the document offers.
   */
  readonly changesLeft: boolean;
  /**
   * Counts the person's requests to see the open conflicts, such as the button of a notice that refused a change
   * because a conflict locks what it touched; the shell shows the conflicts whenever it grows.
   */
  readonly conflictRequest: number;
}

/**
 * The host-owned state of one open document: its content, undo history, unsaved state, save loop and backup.
 *
 * @remarks
 * Every view of the document shares the store. It outlives its views: unmounting a view loses nothing, and the shell
 * closes the store when the document's tab closes. The snapshot is stable between changes, so it can feed
 * `useSyncExternalStore` directly.
 */
export interface DocumentStore {
  /** The project of the document. */
  readonly projectId: string;
  /** The document. */
  readonly documentId: string;
  /**
   * The document type whose options the store applies, or `null` when it was opened without one; then the content
   * stays the server's JSON, places are named by their paths, and nothing is validated.
   */
  readonly documentType: DocumentTypeRef<unknown> | null;
  /**
   * Whether the document is stored in parts and was read with its head alone ({@link DocumentRead.parts} `"head"`).
   *
   * @remarks
   * Its content is `{ head, parts: {} }`. Such a store never saves whole, writes and offers no backup, refuses
   * `change` with a console warning, and its handle's `canEdit` is `false`; the parts hooks change the document. A
   * caller that seeds a store again from its snapshot passes `parts: "head"` along when this is `true`.
   */
  readonly headOnly: boolean;
  /**
   * Returns the current snapshot; the same object until something changes.
   *
   * @returns the snapshot
   */
  getSnapshot(): DocumentStoreSnapshot;
  /**
   * Listens for changes of the snapshot.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
  /**
   * Re-reads the document now and merges what others changed.
   *
   * @returns a promise that settles when the read and any merge finished; it never rejects
   */
  refresh(): Promise<void>;
  /**
   * Takes a summary of the document the shell received elsewhere, for example from a rename.
   *
   * @remarks
   * The name shows at once. A summary whose version is newer than the store's makes the store re-read and merge, as
   * for any change by someone else, before its next save; a summary that is not newer changes nothing else.
   *
   * @param summary - the summary
   */
  acceptSummary(summary: DocumentSummaryView): void;
  /**
   * Takes the save state of the document's parts store, for a document read with its head alone: while the parts
   * store has unsaved changes, is saving, or failed or was refused, the handle's `saveState` says so instead of
   * "saved", so the shell's header never claims a save the server did not confirm.
   *
   * @remarks
   * Optional, so stores of hosts that know nothing of parts stay valid; `useDocumentParts` reports through it.
   *
   * A report names its parts store: the store with the higher generation wins, so a store that closes while a newer
   * one already took over never overwrites the newer one's state; and the handle's `flush`, which the header's Retry
   * calls, saves that store's parts as well.
   *
   * @param state - the parts store's state, or `null` once everything is saved or the parts store closed
   * @param source - the reporting parts store, by its generation and how it saves now; absent, the latest one
   */
  reportPartsSaveState?(state: SaveState | null, source?: PartsSaveSource): void;
  /**
   * Resolves a review by taking the server's content and dropping the local changes that conflicted; does nothing
   * without a review.
   */
  takeTheirs(): void;
  /**
   * Sends the content under review again, for when the user changed it to meet the server's rejection; does nothing
   * without a review.
   *
   * @remarks
   * The module's `validate` runs first: with problems, the review stays with them, and nothing is sent.
   */
  retryReview(): void;
  /**
   * Takes the document over from the tab that owns it; resolves at once when this tab owns it already.
   *
   * @remarks
   * The other tab saves once, writes its backup, turns read-only and releases the document. If it does not answer
   * within `DOCUMENT_TIMING.leaseMs`, its lease counts as lapsed. Either way this tab owns the document afterwards,
   * re-reads it, and offers what the other tab could not save as a backup.
   *
   * @returns a promise that settles when this tab owns the document; it never rejects
   */
  claimOwnership(): Promise<void>;
  /**
   * Restores the offered backup by merging it into the current content, migrating it first when needed.
   *
   * @returns a promise that settles when the backup was merged or refused; it never rejects
   */
  restoreBackup(): Promise<void>;
  /**
   * Discards the offered backup and removes it from the storage; the next one, if any, is offered then. When the tab
   * that wrote it is still open and has put newer changes in its place, those stay and are offered next.
   */
  discardBackup(): void;
  /**
   * Writes the backup of the unsaved changes now instead of after the usual pause; does nothing when nothing is
   * unsaved.
   *
   * @param reason - why the changes are left unsaved, which decides what the shell does with the backup after the
   *   next load; without it the reason given last is kept, `crash` when none was
   */
  backup(reason?: BackupReason): void;
  /**
   * Counts a mounted view of the document, which turns on the periodic re-read while the page is visible.
   *
   * @remarks
   * `useDocument` calls it; the shell does not.
   *
   * @returns a function that counts the view as unmounted and saves; calling it twice does nothing
   */
  attachView(): () => void;
  /**
   * Returns the error the document type's `parse` or `validate` threw, which `useDocument` throws for the view's error
   * boundary.
   *
   * @remarks
   * The fault ends when a later parse and check succeed, or with {@link DocumentStore.clearFault}.
   *
   * @returns the error, or `null` while there is none
   */
  fault(): { readonly error: unknown } | null;
  /**
   * Forgets the fault and re-reads the document, for the error boundary's retry: call it before the boundary renders
   * the view again. Content that still fails to parse brings the fault back.
   *
   * @returns a promise that settles when the re-read finished; it never rejects
   */
  clearFault(): Promise<void>;
  /**
   * Returns the values of the module's scopes a change at a place of the content touches, as the document type's
   * `scopes` option names them for the content as it is now.
   *
   * @param path - the place
   * @returns the values per scope id, or `null` when the type names none
   */
  scopesAt?(path: JsonPath): Readonly<Record<string, readonly string[]>> | null;
  /**
   * Names a place of the content for people, as the document type's `describe` option names it for the content as it
   * is now, such as `menu.start · Deutsch`; the shell's review of suggestions says with it where each one changes.
   *
   * @remarks
   * Optional, so stores of hosts written before it stay valid. Without a `describe` option, or when it throws, the
   * place is named by its path.
   *
   * @param path - the place
   * @returns the name, already translated
   */
  describePlace?(path: JsonPath): string;
  /**
   * Says what putting a proposed value at a place does, as the document type's `describeChange` option words it, such
   * as "adds the plan “Market day” with a stop at 09:00"; the shell's review of suggestions shows it in place of the
   * bare values.
   *
   * @remarks
   * Optional, so stores of hosts written before it stay valid. Without a `describeChange` option, or when it returns
   * nothing or throws, the answer is `undefined` and the review shows the values.
   *
   * @param path - the place
   * @param current - what the place holds before the change, `undefined` where it is not there
   * @param proposed - what the change would put there, `undefined` where it removes the place
   * @returns the effect, starting with a verb in the interface language, or `undefined`
   */
  describeEffect?(path: JsonPath, current: unknown, proposed: unknown): string | undefined;
  /**
   * Keeps a draft of a view at a place: typing that has not reached the document yet. While any draft is kept, the
   * save state is `pending`, never `saved`, and the registry counts the store as unsaved, so the shell asks before the
   * page is reloaded or closed.
   *
   * @remarks
   * Optional, so stores of hosts written before it stay valid. Views keep drafts through `useDraft`; a draft kept
   * again at the same key replaces the one before.
   *
   * @param key - the place the draft is for, unique within the document
   * @param draft - the draft
   */
  keepDraft?(key: string, draft: KeptDraft): void;
  /**
   * Stops keeping a draft, once its typing reached the document or the person dropped it.
   *
   * @remarks
   * Optional, like {@link DocumentStore.keepDraft}.
   *
   * @param key - the place
   * @param draft - the draft to stop keeping; another draft kept at the key meanwhile stays. Absent, whatever is kept
   *   at the key goes
   */
  dropDraft?(key: string, draft?: KeptDraft): void;
  /**
   * Returns the draft kept at a place, such as the text a field could not store before it was unmounted.
   *
   * @param key - the place
   * @returns the draft, or `undefined`
   */
  keptDraft?(key: string): KeptDraft | undefined;
  /**
   * Tells whether any draft is kept.
   *
   * @returns `true` while a view holds typing the document does not have yet
   */
  hasDrafts?(): boolean;
  /**
   * Asks every kept draft to store its typing now; a draft whose flush stores it is no longer kept.
   *
   * @remarks
   * The store calls this itself before every save, when the page is hidden and when the document closes; the shell
   * calls it before the page unloads.
   */
  flushDrafts?(): void;
}

/**
 * Typing a view holds that has not reached its document yet, as {@link DocumentStore.keepDraft} keeps it.
 */
export interface KeptDraft {
  /**
   * Stores the typing now, through the view's normal edit path.
   *
   * @returns `false` when the typing is no value and stays a draft, such as a half-typed time; anything else when it
   *   was stored or sent
   */
  readonly flush: () => unknown;
  /**
   * The typed text, so a field that is mounted again shows it; absent for a draft that lives elsewhere.
   */
  readonly text?: string;
}

/**
 * The options of {@link DocumentStoreRegistry.close}.
 */
export interface DocumentCloseOptions {
  /**
   * Whether to make one save attempt before closing; `true` by default. `false` closes at once and leaves the
   * unsaved changes in the backup.
   */
  readonly save?: boolean;
}

/**
 * The shell's collection of document stores, one per open document.
 *
 * @example
 * ```ts
 * const registry = createDocumentStoreRegistry(bridge);
 * const view = definition.views.find((candidate) => candidate.documentType.name === read.summary.type);
 * const store = registry.open(projectId, read, view?.documentType ?? null);
 * ```
 */
export interface DocumentStoreRegistry {
  /**
   * Opens the store of a document, seeded from the shell's own read of it, and claims the document for this tab.
   *
   * @remarks
   * When the document is open already, the open store is returned: a seed with a newer version than the store's is
   * merged like a re-read, after a save or read in flight, an older or equal one is ignored, and a type is adopted
   * when the store has none yet. A store that is still closing is kept open instead and returned. Another tab that
   * owns the document makes the store start as `otherTab`.
   *
   * @param projectId - the project
   * @param seed - the shell's read of the document, so the store does not read it again
   * @param documentType - the type of the view about to mount, whose options the store applies, or `null` when no view
   *   of the module is available
   * @returns the store
   * @throws Error if the type's `module` and `name` differ from the seed's
   */
  open(projectId: string, seed: DocumentRead, documentType: DocumentTypeRef<unknown> | null): DocumentStore;
  /**
   * Finds the open store of a document.
   *
   * @param documentId - the document
   * @returns the store, or `null` when the document is not open
   */
  find(documentId: string): DocumentStore | null;
  /**
   * Saves a document's changes and closes its store; does nothing when the document is not open.
   *
   * @remarks
   * It makes one save attempt and does not wait for retries; offline, read-only or signed out, it closes at once.
   * With `save: false` it makes none and closes at once, for when a save cannot succeed any more, such as after the
   * user signed out at the server. Closing releases the document to other tabs and frees the view state of the
   * document's views. Opening the document again before the save finished keeps the store open: the promise then
   * settles without closing it.
   *
   * @example
   * ```ts
   * await signOutAtServer();
   * await Promise.all(openIds.map((id) => registry.close(id, { save: false })));
   * registry.clearBackups(username);
   * ```
   *
   * @param documentId - the document
   * @param options - whether to save first; by default it does
   * @returns a promise that settles when the store is closed or was opened again; unsaved changes that were not
   *   saved stay in the backup
   */
  close(documentId: string, options?: DocumentCloseOptions): Promise<void>;
  /**
   * Returns the stores with unsaved changes, for the shell's `beforeunload` question and the tab marks.
   *
   * @returns the stores, in the order they were opened
   */
  dirtyStores(): readonly DocumentStore[];
  /**
   * Writes the backup of every store with unsaved changes now, before a reload or after the server changed.
   *
   * @remarks
   * The reason travels with each backup. The shell passes `moduleUpdated` before the reload it starts for an update,
   * so the backups are restored without asking afterwards; a backup for any other reason is offered to the user.
   *
   * @param reason - why the changes are left unsaved; without it each store keeps the reason it gave last
   */
  backupAll(reason?: BackupReason): void;
  /**
   * Retries every store that stopped for an expired session or a failed save, after the user signed in again.
   *
   * @remarks
   * A store opened for another user than the one now signed in stays read-only with its changes in that user's
   * backup; the shell closes such stores and opens them again for the new user.
   */
  resume(): void;
  /**
   * Removes every backup of a user from the storage, at logout.
   *
   * @param username - the user's login name
   */
  clearBackups(username: string): void;
}

/**
 * The properties of `HostProvider`.
 */
export interface HostProviderProps {
  /** The shell's bridge. */
  readonly bridge: HostBridge;
  /** The shell, which renders module views somewhere below. */
  readonly children?: ReactNode;
}

/**
 * The properties of `ViewScope`.
 */
export interface ViewScopeProps {
  /** The id of the module whose view is mounted; the namespace of its strings. */
  readonly moduleId: string;
  /** The id of the mounted view; view state is kept per document and view. */
  readonly viewId: string;
  /** The project and document the view is for. */
  readonly context: EditorContext;
  /** The store of the document, opened with the view's document type. */
  readonly store: DocumentStore;
  /** The view. */
  readonly children?: ReactNode;
}

/**
 * Where a module stands in the slot registry of the project at hand.
 *
 * @remarks
 * `none` is a module without a UI, which is present but declares no slots and contributes nothing; `loading` and
 * `failed` are modules whose UI is not (yet) loaded in this browser, which are not present, so their contributions
 * are absent and contributions to their slots stay inert.
 */
export type RegistryModuleState = "loading" | "loaded" | "failed" | "none";

/**
 * One module enabled in the project, as the host feeds it to the slot registry.
 */
export interface RegistryModule {
  /** The module id. */
  readonly id: string;
  /** The module's version, as the server reports it. */
  readonly version: string;
  /** The module's name as people read it. */
  readonly displayName: string;
  /** Where its UI stands. */
  readonly state: RegistryModuleState;
  /** The definition its entry exported, when `state` is `loaded`. */
  readonly definition?: ModuleUiDefinition;
  /** Why its UI failed, when `state` is `failed`. */
  readonly error?: unknown;
}

/**
 * Why the registry refused a contribution.
 *
 * @remarks
 * - `unknownSlot`: the slot's owner is present and declares no slot of that name.
 * - `unsupportedMajor`: the owner declares the slot, but not in the major the contribution was written for.
 * - `internal`: the slot accepts contributions only from its owner.
 * - `cardinality`: the slot takes one contribution, and another one came first by order.
 * - `duplicate`: the module contributes twice under the same id to the same slot.
 * - `invalid`: the contribution is malformed, such as a slot id that is not one.
 */
export type ContributionRefusalReason = "unknownSlot" | "unsupportedMajor" | "internal" | "cardinality" | "duplicate" | "invalid";

/**
 * A contribution the registry refused, with the facts needed to explain it to a person.
 */
export interface RefusedContribution {
  /** The contribution's key, `<contributing module>:<id>`. */
  readonly key: string;
  /** The slot id the contribution named, as given. */
  readonly slot: string;
  /** The contributing module. */
  readonly module: ModulePresence;
  /** Why it was refused. */
  readonly reason: ContributionRefusalReason;
  /** The slot's owner, when it is a present module; `null` for the shell and for malformed contributions. */
  readonly owner: ModulePresence | null;
  /** The majors the owner offers of the slot's name, for `unsupportedMajor`; otherwise empty. */
  readonly offered: readonly number[];
  /** The refusal as one English sentence, for logs and technical details. */
  readonly detail: string;
}

/**
 * One failure of a contribution: its component threw or could not be loaded, or the host's call into it failed.
 */
export interface ContributionFailure {
  /** The contribution's key. */
  readonly key: string;
  /** The slot id. */
  readonly slot: string;
  /** The id of the contributing module the failure is attributed to. */
  readonly module: string;
  /** What was thrown. */
  readonly error: unknown;
  /** When it happened, in milliseconds since the epoch, by the registry's clock. */
  readonly at: number;
}

/**
 * The state of the slot registry at one moment; a new snapshot is made whenever anything changes.
 */
export interface SlotRegistrySnapshot {
  /** The project whose modules the registry holds, or `null` while no project is open. */
  readonly projectId: string | null;
  /** Whether every enabled module's UI has settled: loaded, failed, or without a UI. */
  readonly settled: boolean;
  /**
   * Every module enabled in the project, as `<id>@<version>`, whatever its UI's state, sorted.
   *
   * @remarks
   * The same array for as long as the enabled modules and their versions stay the same, so a module's UI that
   * finishes loading leaves it alone; the SDK reads server answers that depend on the project's modules again when it
   * changes.
   */
  readonly enabledModules: readonly string[];
  /**
   * Returns a module's presence.
   *
   * @param moduleId - the module id
   * @returns the presence when the module is present, otherwise `null`; the same object as long as it does not change
   */
  presence(moduleId: string): ModulePresence | null;
  /**
   * Returns the accepted contributions to a slot from present modules, in order.
   *
   * @param slot - the slot id
   * @returns the contributions, empty when there are none; the same array as long as they do not change
   */
  contributions(slot: string): readonly ResolvedContribution<unknown>[];
  /**
   * Returns a service a present module provides, unless it was switched off after failing again and again.
   *
   * @param id - the service id
   * @returns the service and its provider, or `null`; the same object as long as it does not change
   */
  service(id: string): ResolvedService | null;
  /** Every refused contribution, in the order the modules and their contributions were listed. */
  readonly refused: readonly RefusedContribution[];
  /** The contributions switched off for the session, each as its key, a space and its slot. */
  readonly switchedOff: readonly string[];
  /** The recent failures, oldest first; at most the last 50. */
  readonly failures: readonly ContributionFailure[];
  /** The enabled modules whose UI failed to load, with the reason. */
  readonly failedModules: readonly { readonly id: string; readonly error: unknown }[];
}

/**
 * The slot registry: resolves which contributions reach which slot in the project at hand, and switches off
 * contributions that keep failing.
 *
 * @remarks
 * The host feeds it the modules enabled in the project with `update`, every time one of them changes state; the
 * registry resolves from scratch on every update, so the order in which modules load never matters. It never runs
 * contribution code itself.
 */
export interface SlotRegistry {
  /**
   * Replaces the project and its enabled modules.
   *
   * @param projectId - the project, or `null` when none is open
   * @param modules - the modules enabled in the project, in any order; modules not listed are absent
   */
  update(projectId: string | null, modules: readonly RegistryModule[]): void;
  /**
   * Returns the current snapshot.
   *
   * @returns the snapshot; the same object until something changes
   */
  snapshot(): SlotRegistrySnapshot;
  /**
   * Subscribes to changes of the snapshot.
   *
   * @param listener - called after each change
   * @returns a function that ends the subscription
   */
  subscribe(listener: () => void): () => void;
  /**
   * Records a failure of a contribution against its module; the fifth within a minute switches the contribution off
   * for the session.
   *
   * @param contribution - the contribution, as the snapshot returned it
   * @param error - what was thrown
   */
  report(contribution: Pick<ResolvedContribution<unknown>, "key" | "slot" | "module">, error: unknown): void;
}

/**
 * How a slot registry is made.
 */
export interface SlotRegistryOptions {
  /**
   * The shell's own slots, owned by `shell`.
   *
   * @defaultValue none
   */
  readonly shellSlots?: readonly SlotDefinition[];
  /**
   * The clock for failures and the circuit breaker, in milliseconds since the epoch.
   *
   * @defaultValue `Date.now`
   */
  readonly now?: () => number;
  /**
   * Called for every failure reported, after it was recorded.
   *
   * @param failure - the failure
   */
  readonly onFailure?: (failure: ContributionFailure) => void;
  /**
   * Called once when a contribution is switched off for the session.
   *
   * @param failure - the failure that switched it off
   */
  readonly onSwitchedOff?: (failure: ContributionFailure) => void;
}

/**
 * The properties of `SlotsProvider`.
 */
export interface SlotsProviderProps {
  /** The registry the SDK's slot hooks below read. */
  readonly registry: SlotRegistry;
  /** The shell, which renders slots somewhere below. */
  readonly children?: ReactNode;
}
