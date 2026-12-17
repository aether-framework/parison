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
 * The shapes of the SDK's test support: an in-memory host with a fake clock and a scripted server, and the result of
 * rendering a view against it.
 *
 * @packageDocumentation
 */

import type { RenderResult } from "@testing-library/react";
import type { UserEvent } from "@testing-library/user-event";
import type { ReactNode } from "react";

import type {
  CurrentUser,
  PreferenceScope,
  PreferenceValues,
  ProjectLanguages,
  ProjectRole,
  ResumePoint,
  ShellPlace,
  ThemeState,
  UiLanguage,
  ViewIntent,
  ViewShortcutGroup,
  WorkingLanguage,
} from "./context.ts";
import type { AssetErrorReason, AssetInfo, AssetRef, AssetUser, PickAssetOptions } from "./assets.ts";
import type { CommentThreadData, NewCommentRequest } from "./comments.ts";
import type { DocumentHandle, JsonPath } from "./document.ts";
import type { ConfirmRequest, Toast } from "./feedback.ts";
import type { DescribedContribution } from "./extensions.ts";
import type { ContributionFailure, DocumentReview, HostActivity, RefusedContribution } from "./host.ts";
import type { PersonPresence } from "./person.ts";
import type { ReferenceUsesAnswer } from "./references.ts";
import type { LiveJson, LivePerson, LiveStatus, PresenceState } from "./live.ts";
import type { DocumentTypeRef, ModuleUiDefinition } from "./module.ts";
import type { ObjectSearchOutcome, ObjectSearchRequest, PartChanges } from "./parts.ts";
import type { AgentReference } from "./agents.ts";
import type { EffectiveAccessView } from "./permissions.ts";
import type { Suggestion, SuggestionAcceptance } from "./suggestions.ts";
import type { DocumentRead, DocumentSummaryView, ProblemKind, ProgressFacetView, UserReferenceView, WorkCountView } from "./protocol.ts";
import type { ResolvedContribution, SlotId, SlotTypes } from "./slots.ts";
import type { ContentChangeKind, ContentRevision, HistoryRetention } from "../history/types.ts";

/**
 * A clock that moves only when a test moves it.
 *
 * @remarks
 * Timers run in the order they are due, ties in the order they were scheduled. A timer scheduled by a running timer
 * runs in the same advance if it falls due within it. The store's timing is `DOCUMENT_TIMING`.
 */
export interface FakeClock {
  /**
   * Returns the clock's current instant.
   *
   * @returns milliseconds since the epoch
   */
  now(): number;
  /**
   * Runs a callback once after a delay of the fake clock.
   *
   * @param callback - what to run
   * @param delayMs - the delay in milliseconds, at least 0
   * @returns a function that cancels the timer; calling it after the callback ran does nothing
   */
  schedule(callback: () => void, delayMs: number): () => void;
  /**
   * Moves the clock forward and runs every timer that falls due, letting pending promises settle after each one.
   *
   * @param ms - how far to move, in milliseconds, at least 0
   * @returns a promise that settles when every due timer ran
   */
  advance(ms: number): Promise<void>;
  /**
   * Runs every scheduled timer, including those they schedule, until none is left, moving the clock to each.
   *
   * @remarks
   * Stops with an `Error` after 10,000 timers, which only a timer that reschedules itself forever reaches.
   *
   * @returns a promise that settles when no timer is left
   */
  runAll(): Promise<void>;
  /**
   * Runs the timers scheduled now, and those they schedule that fall due no later than the last of them, moving the
   * clock to each; for a mounted view, whose periodic re-read reschedules itself forever.
   *
   * @remarks
   * A periodic timer runs once at most, because its next run falls due after the last timer that was pending.
   *
   * @example
   * ```ts
   * view.document.handle.change(rename);
   * await view.host.clock.runPending(); // the save and the backup ran, the next re-read waits
   * ```
   *
   * @returns a promise that settles when those timers ran
   */
  runPending(): Promise<void>;
  /**
   * Returns the number of timers waiting to run.
   *
   * @returns the count
   */
  pending(): number;
}

/**
 * A document the fake server starts with.
 */
export interface FakeDocumentSeed {
  /**
   * The document id.
   *
   * @defaultValue a fresh id
   */
  readonly id?: string;
  /** The id of the module that owns the document type. */
  readonly module: string;
  /** The document type's name within the module. */
  readonly type: string;
  /**
   * The name users see.
   *
   * @defaultValue "Document"
   */
  readonly name?: string;
  /** The content, stored as given. */
  readonly content: unknown;
  /**
   * The version.
   *
   * @defaultValue 0, the version of a new document on the real server
   */
  readonly version?: number;
  /**
   * The data version.
   *
   * @defaultValue 1
   */
  readonly dataVersion?: number;
  /**
   * The progress the summary reports.
   *
   * @defaultValue no facets
   */
  readonly progress?: readonly ProgressFacetView[];
  /**
   * The folder the document sits in, for a view that puts new files next to it; give `location` to match.
   *
   * @defaultValue `null`, the top of the project
   */
  readonly folder?: string | null;
  /**
   * Where the document sits in the project, for people, as the server words it: its folders joined by ` › `.
   *
   * @defaultValue "", the top of the project
   */
  readonly location?: string;
  /**
   * What is left to do in the document, as the server counts it from the type's work queues, for views that list the
   * project's work through `useProjectWork`.
   *
   * @defaultValue nothing open
   */
  readonly work?: readonly WorkCountView[];
  /**
   * Whether the document is stored in parts, as a type declared so on the real server.
   *
   * @remarks
   * The content of such a document is its whole form, `{ head, parts: { "<key>": <part> } }`. Every part and the head
   * start with the document's version as their revision, and the part requests of the host work on it.
   *
   * @defaultValue false
   */
  readonly parted?: boolean;
}

/**
 * The fake server's operations that a test can make fail or hold; `history` covers both history reads, `parts` the
 * part index, part reads and part saves.
 */
export type FakeOperation = "read" | "save" | "migrate" | "history" | "parts";

/**
 * An object search the fake server received.
 */
export interface FakeObjectSearch {
  /** The document. */
  readonly documentId: string;
  /** The search sent. */
  readonly request: ObjectSearchRequest;
}

/**
 * A save of parts the fake server received.
 */
export interface FakePartSave {
  /** The document. */
  readonly documentId: string;
  /** The changes sent. */
  readonly changes: PartChanges;
  /** The clock's time when the server handled the save. */
  readonly at: number;
  /** The kind of the problem the server answered with, or `null` when it stored the changes. */
  readonly problem: ProblemKind | null;
}

/**
 * A change a test puts into the fake server's content history, such as an older edit or one from an earlier data
 * version.
 *
 * @example
 * ```ts
 * host.server.addHistory(id, {
 *   path: ["entries", { id: "fire" }, "texts", "ja", "text"],
 *   before: "火を灯せ！",
 *   after: "灯火を上げろ！",
 *   by: { username: "aiko", displayName: "Aiko Tanaka" },
 *   at: Date.parse("2026-11-26T14:02:00Z"),
 * });
 * ```
 */
export interface FakeHistorySeed {
  /** The property, as segments or as a history path. */
  readonly path: JsonPath | string;
  /** The value before; leave the key out for a property that did not exist. */
  readonly before?: unknown;
  /** The value after; leave the key out for a property that was removed. */
  readonly after?: unknown;
  /** Marks one side as too large to keep, as the server does above 16 KiB. */
  readonly tooLarge?: "before" | "after";
  /** Who made the change; `null` for a deleted account. Ada, the fake server's other user, by default, as for `edit`. */
  readonly by?: UserReferenceView | null;
  /** When, in the clock's milliseconds; the clock's time by default. */
  readonly at?: number;
  /** Why; `edit` by default. */
  readonly kind?: ContentChangeKind;
  /** The data version of the values; the document's by default. An older one cannot be restored. */
  readonly dataVersion?: number;
  /** The document version after the change; the document's by default. */
  readonly revision?: number;
}

/**
 * A failure the fake server answers one request with.
 */
export interface ScriptedProblem {
  /** The kind of failure. */
  readonly problem: ProblemKind;
  /**
   * The HTTP status.
   *
   * @defaultValue the status that belongs to the kind: 409, 422, 401, 403, 404, 0 for `network`, 500 for `server`
   */
  readonly status?: number;
  /**
   * The detail.
   *
   * @defaultValue a fixed English sentence naming the kind
   */
  readonly message?: string;
  /**
   * The pause the server asks for, as a `Retry-After` header would.
   *
   * @defaultValue none
   */
  readonly retryAfterMs?: number;
}

/**
 * A save the fake server received.
 */
export interface FakeSave {
  /** The document. */
  readonly documentId: string;
  /** The content sent. */
  readonly content: unknown;
  /** The version sent. */
  readonly version: number;
  /** The data version sent. */
  readonly dataVersion: number;
  /** The clock's time when the server handled the save. */
  readonly at: number;
  /** The kind of the problem the server answered with, or `null` when it stored the content. */
  readonly problem: ProblemKind | null;
  /** Why the content changed, as the save named it: `restore` for a restore from the history, else `edit`. */
  readonly kind: ContentChangeKind;
}

/**
 * The in-memory server behind a fake host.
 *
 * @remarks
 * It behaves like the real one: a save with an outdated version is refused with `version-conflict`, content in
 * another data version with `data-version`, a read naming the current version is `unchanged`, and every stored change
 * raises the version by one. Content is stored as given, unless the host's `canonicalize` option turns it into a
 * canonical form first, as the real server does with its own rules.
 */
export interface FakeServer {
  /**
   * Adds a document.
   *
   * @param seed - the document
   * @returns the document as a read returns it
   * @throws Error if a document with the id exists
   */
  add(seed: FakeDocumentSeed): DocumentRead;
  /**
   * Returns a document as a read would, without counting as a read.
   *
   * @param documentId - the document
   * @returns the document, or `null` when there is none
   */
  get(documentId: string): DocumentRead | null;
  /**
   * Returns a document as the shell opens it, without counting as a read: whole, or, for a document stored in parts,
   * with its head alone (`{ head, parts: {} }` and `parts: "head"`), as the server answers the shell.
   *
   * @param documentId - the document
   * @returns the document as opened
   * @throws Error if the document does not exist
   */
  opened(documentId: string): DocumentRead;
  /**
   * Changes a document as another user would: the content is replaced and the version raised.
   *
   * @param documentId - the document
   * @param update - computes the new content from the stored one
   * @param by - who made the change
   * @returns the changed document
   * @throws Error if the document does not exist
   */
  edit(documentId: string, update: (content: unknown) => unknown, by?: UserReferenceView): DocumentRead;
  /**
   * Returns the summaries of every document, as the project's document list would; the source of `useProjectWork`.
   *
   * @remarks
   * The fake server holds the documents of one project. Documents added with a progress show up in the work of every
   * project id a view asks for.
   *
   * @returns the summaries, in the order the documents were added
   */
  list(): readonly DocumentSummaryView[];
  /**
   * Replaces the progress a document reports, as its module would after a change; views that follow
   * `useProjectWork` re-render.
   *
   * @param documentId - the document
   * @param progress - the facets
   * @throws Error if the document does not exist
   */
  setProgress(documentId: string, progress: readonly ProgressFacetView[]): void;
  /**
   * Deletes a document; later requests for it answer `gone`.
   *
   * @param documentId - the document
   */
  remove(documentId: string): void;
  /**
   * Upgrades the document type as a module upgrade would: the document is migrated to a new data version, and
   * content in the old one is refused from then on.
   *
   * @param documentId - the document
   * @param dataVersion - the new data version, higher than the current one
   * @param migrate - turns content of an older data version into the new one; also used by migration requests
   * @returns the migrated document
   * @throws Error if the document does not exist or the data version is not higher
   */
  upgrade(documentId: string, dataVersion: number, migrate: (content: unknown, fromDataVersion: number) => unknown): DocumentRead;
  /**
   * Makes the next request of an operation fail; several calls queue up in order.
   *
   * @param operation - the operation
   * @param problem - the failure
   */
  failNext(operation: FakeOperation, problem: ScriptedProblem): void;
  /**
   * Sets which places of a document a writer may not change, as the server's write guard does for module and scope
   * rules, or lifts the rule with `null`.
   *
   * @remarks
   * A whole save that changes a refused leaf is refused whole with `write-refused`, naming every refused leaf by its
   * history path; nothing is stored. Changes made with {@link FakeServer.edit} are not checked.
   *
   * @example
   * ```ts
   * // Mira may change only the Japanese texts.
   * host.server.restrict("d1", (path, by) => by.username === "mira" && !path.includes("/texts/ja/"));
   * ```
   *
   * @param documentId - the document
   * @param refuse - tells for a leaf's history path and the writer whether the change is refused, or `null`
   */
  restrict(documentId: string, refuse: ((path: string, by: UserReferenceView) => boolean) | null): void;
  /**
   * Sets which parts of a document stored in parts a writer may not change, as the server's write guard does for
   * module rules, or lifts the rule with `null`.
   *
   * @remarks
   * A save of parts that changes a refused part (or the head, `@head`) is refused whole with `write-refused`, naming
   * every refused part; nothing is stored. Changes made with {@link FakeServer.editPart} and live operations are not
   * checked.
   *
   * @param documentId - the document
   * @param refuse - tells for a part key and the writer whether the change is refused, or `null`
   */
  restrictParts(documentId: string, refuse: ((key: string, by: UserReferenceView) => boolean) | null): void;
  /**
   * Holds every request of an operation that arrives from now on, as a slow network would, until the returned
   * function is called.
   *
   * @remarks
   * Held requests reach the server when released, in the order they arrived, and are answered against the server's
   * state at that moment; a {@link FakeServer.failNext} applies to them then. Releasing twice does nothing.
   *
   * @example
   * ```ts
   * const release = view.host.server.hold("save");
   * await view.user.type(field, "a");
   * await view.host.clock.advance(DOCUMENT_TIMING.quietMs); // the save is in flight
   * await view.user.type(field, "b");                       // a change while saving
   * release();
   * ```
   *
   * @param operation - the operation
   * @returns a function that releases the held requests and stops holding
   */
  hold(operation: FakeOperation): () => void;
  /**
   * Returns a document's content history, newest first, as the server would journal it.
   *
   * @remarks
   * Every stored change is journaled leaf by leaf: saves of the host's user, {@link FakeServer.edit}s and upgrades
   * alike, with the clock's time. A person's edits of one property within ten minutes join into one change, as on the
   * server; restores never join.
   *
   * @param documentId - the document
   * @returns the changes, newest first; empty for a document without any
   */
  history(documentId: string): readonly ContentRevision[];
  /**
   * Adds a change to a document's content history without changing the content.
   *
   * @param documentId - the document
   * @param seed - the change
   * @throws Error if the document does not exist; SyntaxError if the path is malformed
   */
  addHistory(documentId: string, seed: FakeHistorySeed): void;
  /**
   * Changes one part of a document stored in parts as another user would, raising the document's version and making
   * it the part's revision.
   *
   * @example
   * ```ts
   * host.server.editPart("map-1", "cells/0,0", (cells) => ({ values: [7] }));
   * ```
   *
   * @param documentId - the document, added with `parted: true`
   * @param key - the part's key, or `@head` to change the head
   * @param update - computes the part's new content from the current one (`undefined` when it does not exist);
   *   returning `undefined` removes the part
   * @param by - who changed it; Ada by default
   * @param saveId - the id of that person's save, such as a `keep_…` id for a decision against another value; none by
   *   default
   * @throws Error if the document does not exist or is not stored in parts
   */
  editPart(documentId: string, key: string, update: (content: unknown) => unknown, by?: UserReferenceView, saveId?: string): void;
  /**
   * Makes the server refuse every save that names a part, with a `rejected` 422, as a module refuses invalid content.
   *
   * @param key - the part key, or `@head` to refuse every save that changes the head
   */
  refusePart(key: string): void;
  /**
   * Sets the size at which a read of parts stops and lists the rest as `omitted`, the server's 8 MiB by default.
   *
   * @param bytes - the budget in UTF-8 bytes
   */
  setReadBudget(bytes: number): void;
  /** Every save of parts the server handled, in order. */
  readonly partSaves: readonly FakePartSave[];
  /** Every object search the server received, in order, refused ones included. */
  readonly searches: readonly FakeObjectSearch[];
  /**
   * Searches the objects of a document stored in parts as the server does: the same matching, order, limit, checks
   * and `truncated`, over the parts the fake holds.
   *
   * @remarks
   * The fake knows no declaration of the type's kinds: a kind counts as an object kind unless one of its parts is a
   * grid chunk, so a grid kind is refused as the server refuses it. It matches, orders and projects as the server
   * does, answers the document's version and counts unreadable buckets as `skipped`; it applies no budget. Failures
   * scripted for `parts` apply.
   *
   * @param documentId - the document
   * @param request - the search
   * @param signal - aborts the request; an aborted search is a `network` problem
   * @returns a promise of the outcome
   */
  searchObjects(documentId: string, request: ObjectSearchRequest, signal?: AbortSignal): Promise<ObjectSearchOutcome>;
  /** Every save the server handled, in order. */
  readonly saves: readonly FakeSave[];
  /** How many reads were handled, `unchanged` answers included. */
  readonly readCount: number;
}

/**
 * The options of `createFakeHost`.
 */
export interface FakeHostOptions {
  /**
   * The signed-in user.
   *
   * @defaultValue `mira`, "Mira", not an administrator
   */
  readonly user?: Partial<CurrentUser>;
  /**
   * The user's role in every project.
   *
   * @defaultValue "EDITOR"
   */
  readonly role?: ProjectRole;
  /**
   * The interface language.
   *
   * @defaultValue "en"
   */
  readonly language?: UiLanguage;
  /**
   * The theme.
   *
   * @defaultValue light, no reduced motion, no reduced transparency
   */
  readonly theme?: Partial<ThemeState>;
  /**
   * The language the user works in, as `useWorkingLanguage` reports it in every project; with a `peer`, the peer's.
   *
   * @defaultValue `null`, no choice yet
   */
  readonly workingLanguage?: WorkingLanguage;
  /**
   * The stored preferences: `project` for those of the project, `person` for those of every project, each by
   * namespace.
   *
   * @defaultValue none stored
   */
  readonly preferences?: {
    /** The project's preferences by namespace. */
    readonly project?: Readonly<Record<string, PreferenceValues>>;
    /** The preferences of every project by namespace. */
    readonly person?: Readonly<Record<string, PreferenceValues>>;
  };
  /**
   * The project's languages, as `useProjectLanguages` reports them.
   *
   * @defaultValue no languages
   */
  readonly projectLanguages?: ProjectLanguages;
  /**
   * The activities the person chose in the project, each `<module id>:<activity id>`, as `usePersonActivities`
   * reports them; `null` for a person who has not chosen.
   *
   * @defaultValue `null`
   */
  readonly personActivities?: readonly string[] | null;
  /**
   * The clock's start, in milliseconds since the epoch; ignored with a `peer`, whose clock is shared.
   *
   * @defaultValue 1_767_225_600_000 (2026-01-01T00:00:00Z)
   */
  readonly now?: number;
  /**
   * Whether the browser keeps anything: an in-memory storage, one of the test's own such as `localStorage`, or none as
   * in a browser that blocks it; ignored with a `peer`, whose storage is shared.
   *
   * @defaultValue "memory"
   */
  readonly storage?: Storage | "memory" | "none";
  /**
   * How confirmations are answered: always the same, or computed per request.
   *
   * @defaultValue true
   */
  readonly confirm?: boolean | ((request: ConfirmRequest) => boolean);
  /**
   * Another fake host to act as a second browser tab of the same user: the new host shares its server, clock,
   * storage and tab channel, and has toasts, confirmations, language and theme of its own.
   *
   * @remarks
   * Tests of tab ownership render one view against each host and watch the `otherTab` state move between them.
   *
   * @defaultValue a host of its own, the only tab
   */
  readonly peer?: FakeHost;
  /**
   * Turns every content the server stores, by a save, an edit or an upgrade, into the server's canonical form, which
   * reads and saves then return; for example a function that drops empty strings. Ignored with a `peer`, whose server
   * is shared.
   *
   * @defaultValue content is stored as given
   */
  readonly canonicalize?: (content: unknown) => unknown;
  /**
   * Whether the tabs have Web Locks: an in-memory lock manager shared with every peer, or none, as in a browser
   * without them, where the tabs agree by leases over the channel alone. Ignored with a `peer`, whose locks are shared.
   *
   * @defaultValue "memory"
   */
  readonly locks?: "memory" | "none";
  /**
   * Decides which messages this tab sends on the tab channel get lost; a lost message reaches no other tab.
   *
   * @defaultValue no message is lost
   */
  readonly loseMessage?: (message: unknown) => boolean;
  /**
   * How far this tab's clock is ahead of the shared clock, in milliseconds; negative when it is behind. Only the
   * instant the bridge reports moves; timers fall due on the shared clock.
   *
   * @defaultValue 0
   */
  readonly clockSkewMs?: number;
  /**
   * The shortest delay of this tab's timers, as a browser enforces it for a hidden tab: a timer scheduled sooner runs
   * after this delay instead. Read at every schedule, so a function can follow the tab's visibility.
   *
   * @defaultValue no throttling
   */
  readonly timerThrottleMs?: number | (() => number);
  /**
   * The modules installed in the project, whose slots and contributions the host's slot registry resolves; the
   * shell's own slots are always offered.
   *
   * @defaultValue none
   */
  readonly modules?: readonly FakeModule[];
  /**
   * How long the server keeps the content history, as `useHistoryRetention` reports it; `null` for a server that does
   * not say.
   *
   * @defaultValue 365 days and 200 changes per property, the server's defaults
   */
  readonly historyRetention?: HistoryRetention | null;
  /**
   * The project's files, as the person sees them.
   *
   * @defaultValue none
   */
  readonly assets?: readonly FakeAssetSeed[];
  /**
   * How the shell's file picker answers: a fixed reference, `null` for "canceled", or a function of what the view
   * asked; change it later with {@link FakeAssets.answerPicks}.
   *
   * @defaultValue `null`, as if the person canceled
   */
  readonly pickAsset?: AssetRef | null | ((options: PickAssetOptions) => AssetRef | null);
  /**
   * The described extension points the fake server knows, by point id, with what modules contribute to each, as
   * `useDescribedContributions` reads them; change them later with {@link FakeHost.setExtensions}.
   *
   * @remarks
   * The fake answers the items ordered by contributor id, as the server does. A point that is not listed answers as
   * one no installed module declares (`unknown-point`); `"failing"` makes every read of the point fail.
   *
   * @example
   * ```ts
   * const host = createFakeHost({
   *   extensions: { "core.map/object-kinds@1": [{ contributor: "acme.npc", data: { id: "acme.npc:spot", name: "Spot" } }] },
   * });
   * ```
   *
   * @defaultValue none: every point is unknown
   */
  readonly extensions?: Readonly<Record<string, FakeExtensionAnswer>>;
  /**
   * The reference kinds modules declare, each with the uses of its targets by target, as `useReferenceUses` reads
   * them; change them later with {@link FakeHost.setReferences}.
   *
   * @remarks
   * A target a declared kind does not list is unused. A kind that is not listed answers as one no installed module
   * declares (`unknown-kind`); `"failing"` makes every read of the kind fail.
   *
   * @example
   * ```ts
   * const host = createFakeHost({
   *   references: {
   *     "core.map/location": {
   *       "map-1#door": { inUse: true, documents: [{ id: "q1", module: "acme.quest", type: "quest", name: "Bakery", location: "" }], inTrash: false },
   *     },
   *   },
   * });
   * ```
   *
   * @defaultValue none: every kind is unknown
   */
  readonly references?: Readonly<Record<string, FakeReferenceAnswer>>;
  /**
   * The uses of the objects of layers, by layer id, as the reader of `useLayerUses` answers them; several layers
   * answer with their documents together. A layer that is not listed is unused; `"failing"` makes every read fail.
   *
   * @remarks
   * As the server, the fake refuses a save of a document stored in parts whose head drops a listed layer in use, and
   * names the layer; see `onLayersKept` of `useDocumentParts`. Hosts that share a server share the uses. Change them
   * later with {@link FakeHost.setLayerUses}.
   *
   * @defaultValue none: every layer is unused
   */
  readonly layerUses?: FakeReferenceAnswer;
}

/**
 * What the fake server answers for one described extension point: the contributions, or `"failing"` for a read that
 * fails.
 */
export type FakeExtensionAnswer = readonly DescribedContribution[] | "failing";

/**
 * What the fake server answers for one declared reference kind: the uses by target, or `"failing"` for a read that
 * fails.
 */
export type FakeReferenceAnswer = Readonly<Record<string, ReferenceUsesAnswer>> | "failing";

/**
 * Plays the end of a person's session in a fake host. While the person is not here, the host runs no action of theirs.
 *
 * @remarks
 * {@link createFakeBrowser} plays several people and tabs on one browser with it.
 */
export interface FakePerson {
  /** The login name. */
  readonly username: string;
  /**
   * Tells whether the person is at the browser.
   *
   * @returns the presence, as `usePerson` reports it
   */
  presence(): PersonPresence;
  /** Ends the session: the person is away until they come back. */
  leave(): void;
  /**
   * Signs the same person in again.
   *
   * @returns `false` when they signed out meanwhile in a peer, so that a page needs a new host
   */
  comeBack(): boolean;
  /**
   * Counts the texts modules keep for the person that the server does not have.
   *
   * @returns how many the sign-out asks about
   */
  waiting(): number;
  /**
   * Signs the person out, here and in every peer of theirs, and deletes what modules keep for them.
   */
  signOut(): void;
  /** Closes the page: no timer of the host fires any more. */
  close(): void;
}

/**
 * How the fake server runs one action: it receives the input as JSON and returns the output, or throws an `Error`
 * whose message is the server's sentence, as a refusal or a failure the action reports.
 */
export type FakeActionAnswer = (input: unknown) => unknown;

/**
 * A file the fake host holds.
 *
 * @remarks
 * The fake holds no real pixels: an image's bitmaps are stand-ins with the seed's width and height (a preview scaled
 * to fit its size) and a `close` that records being called, so a view's code that draws them runs unchanged. Give
 * `bytes` only where the view reads the file's bytes.
 */
export interface FakeAssetSeed {
  /**
   * The file id.
   *
   * @defaultValue a new id
   */
  readonly id?: string;
  /** The name with its extension, such as `forest.png`. */
  readonly name: string;
  /**
   * The folder id, or `null` at the top.
   *
   * @defaultValue `null`
   */
  readonly folder?: string | null;
  /**
   * The folder names from the top down, joined by " › ".
   *
   * @defaultValue empty, the top
   */
  readonly location?: string;
  /**
   * What the bytes are.
   *
   * @defaultValue `image/png` when `width` is given, `audio/ogg` when `durationMs` is, else `application/octet-stream`
   */
  readonly mediaType?: string;
  /** The image's width in pixels; leave out for a file that is no image. */
  readonly width?: number;
  /** The image's height in pixels; leave out for a file that is no image. */
  readonly height?: number;
  /** The sound's length in milliseconds; leave out for a file that is no sound. */
  readonly durationMs?: number;
  /**
   * The number of revisions the file already has; the current one is the last.
   *
   * @defaultValue `1`
   */
  readonly revisions?: number;
  /**
   * The bytes of the current revision.
   *
   * @defaultValue one zero byte per pixel, or none for a file that is no image
   */
  readonly bytes?: Uint8Array;
  /**
   * Whether `bytes` are a real image that the browser decodes for its bitmaps, where `createImageBitmap` exists, as a
   * live demo needs to show real pixels; elsewhere, as in tests, the bitmaps stay stand-ins.
   *
   * @defaultValue `false`
   */
  readonly decode?: boolean;
  /**
   * Whether the person may replace, rename, move and delete it.
   *
   * @defaultValue `true` unless the role is `VIEWER`
   */
  readonly canChange?: boolean;
  /**
   * The documents the person sees that use it.
   *
   * @defaultValue none
   */
  readonly usedBy?: readonly AssetUser[];
}

/**
 * An upload the fake host received.
 */
export interface FakeAssetUpload {
  /** The names of the files, in order. */
  readonly names: readonly string[];
  /** The folder, or `null` for the top. */
  readonly folder: string | null;
  /** The module that asked. */
  readonly module: string;
  /** The reason it was refused, or `null` when it went through. */
  readonly refused: AssetErrorReason | null;
}

/** Someone else in the fake host, who writes comments a test sends on their behalf. */
export interface FakeCommenter {
  /** The login name. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
}

/**
 * The comments of the fake host's documents, and what views did with them.
 *
 * @remarks
 * Comments of the signed-in user come from the views; a test adds those of someone else with {@link FakeComments.post}
 * and changes their state with {@link FakeComments.resolveAs}, and every view that shows the document hears of it as
 * it would on the live channel.
 *
 * @example
 * ```ts
 * const host = createFakeHost();
 * const view = await renderView(mapEditor, { content, host });
 * host.comments.post("doc-1", { username: "aiko", displayName: "Aiko" }, { body: "The bridge is one tile short." });
 * expect(await view.findByText("The bridge is one tile short.")).toBeTruthy();
 * ```
 */
export interface FakeComments {
  /** Every change a view asked for, in order: the action and the document. */
  readonly requests: readonly { readonly action: "create" | "reply" | "resolve" | "reopen" | "edit" | "remove" | "attach"; readonly documentId: string }[];
  /**
   * Returns the threads of a document as the server would answer them.
   *
   * @param documentId - the document
   * @returns the threads, open ones first
   */
  threads(documentId: string): readonly CommentThreadData[];
  /**
   * Starts a thread as someone else, and announces it.
   *
   * @param documentId - the document
   * @param author - who writes it
   * @param comment - what it says and where it points
   * @returns the new thread
   */
  post(documentId: string, author: FakeCommenter, comment: NewCommentRequest): CommentThreadData;
  /**
   * Resolves or reopens a thread as someone else, and announces it.
   *
   * @param documentId - the document
   * @param threadId - the thread
   * @param author - who does it
   * @param resolved - `true` to resolve, `false` to reopen
   * @throws Error if the document has no such thread
   */
  resolveAs(documentId: string, threadId: string, author: FakeCommenter, resolved: boolean): void;
  /**
   * Deletes a comment as someone else, and announces it. As on the server, a thread goes with its last comment, and a
   * thread with replies goes on without the text of its first one.
   *
   * @param documentId - the document
   * @param threadId - the thread
   * @param commentId - the comment
   * @param author - who deletes it
   * @throws Error if the document has no such thread or the thread no such comment
   */
  removeAs(documentId: string, threadId: string, commentId: string, author: FakeCommenter): void;
  /**
   * Makes the next request of a view fail, as a refusal of the server would.
   *
   * @param message - the reason the promise rejects with
   */
  failNext(message: string): void;
}

/**
 * The project's files in the fake host, and what views did with them.
 *
 * @example
 * ```ts
 * const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 256, height: 128 }] });
 * host.assets.answerPicks({ asset: "sheet" });
 * const view = await renderView(tilesetEditor, { content, host });
 * await view.user.click(view.getByRole("button", { name: "Choose image" }));
 * expect(host.assets.picks).toHaveLength(1);
 * ```
 */
export interface FakeAssets {
  /** Every pick a view asked for, in order, with the module that asked. */
  readonly picks: readonly { readonly options: PickAssetOptions; readonly module: string }[];
  /** Every upload, in order. */
  readonly uploads: readonly FakeAssetUpload[];
  /** Every batch read, in order: how many files it asked for and the preview size. */
  readonly batches: readonly { readonly count: number; readonly preview: number | null }[];
  /** How many reads asked for one file on its own. */
  readonly singleReads: number;
  /** How many of the bitmaps handed out were closed. */
  readonly closedBitmaps: number;
  /** The ids of the files whose size warning the shell showed after a replacement, in order. */
  readonly sizeWarnings: readonly string[];
  /**
   * Adds a file, as an upload by someone else would; views that show the files follow.
   *
   * @param seed - the file
   * @returns the file as views see it
   */
  add(seed: FakeAssetSeed): AssetInfo;
  /**
   * Replaces a file's content with a new revision, as someone else would.
   *
   * @param id - the file id
   * @param change - the new size, length, media type or bytes; a field left out keeps its value
   * @returns the file as it is now
   * @throws Error if no such file exists
   */
  replace(id: string, change: Pick<FakeAssetSeed, "width" | "height" | "durationMs" | "mediaType" | "bytes">): AssetInfo;
  /**
   * Deletes a file, or hides it from the person, which views see the same way.
   *
   * @param id - the file id
   */
  remove(id: string): void;
  /**
   * Sets the documents the person sees that use a file, and whether hidden or deleted documents use it.
   *
   * @param id - the file id
   * @param documents - the documents
   * @param hidden - whether documents the person does not see use it too
   * @param inTrash - whether a deleted document that an undo may bring back uses it
   */
  setUses(id: string, documents: readonly AssetUser[], hidden?: boolean, inTrash?: boolean): void;
  /**
   * Sets how the picker answers from now on.
   *
   * @param answer - a reference, `null` for "canceled", or a function of the options
   */
  answerPicks(answer: AssetRef | null | ((options: PickAssetOptions) => AssetRef | null)): void;
  /**
   * Makes the next upload or replacement fail with a reason, as the server would refuse it.
   *
   * @param reason - the reason
   */
  refuseNext(reason: AssetErrorReason): void;
  /**
   * Makes the size warning after a replacement answer "take it back" (`true`) or "keep it" (`false`).
   *
   * @param undo - the answer
   */
  answerSizeWarnings(undo: boolean): void;
  /**
   * Makes the next reads of a file fail, as a lost connection would.
   *
   * @param id - the file id
   */
  failReads(id: string): void;
  /**
   * Makes a file to upload or replace with that the fake reads as an image of a size, as the server would sniff it.
   *
   * @param name - the file name
   * @param width - the width in pixels
   * @param height - the height in pixels
   * @param type - the media type
   * @returns the file
   */
  imageFile(name: string, width: number, height: number, type?: string): File;
  /**
   * Makes a file to upload or replace with that the fake reads as a sound of a length, as the server would sniff it.
   *
   * @param name - the file name
   * @param durationMs - the length in milliseconds
   * @param type - the media type
   * @returns the file
   */
  soundFile(name: string, durationMs: number, type?: string): File;
  /**
   * Makes the list of files unreadable, or readable again, as a lost and a restored connection would.
   *
   * @param failed - whether it cannot be read
   */
  failList(failed: boolean): void;
  /** How often a view asked for the list again after it could not be read. */
  readonly refreshes: number;
}

/**
 * A preference change the fake host recorded.
 */
export interface FakePreferenceWrite {
  /** `project` for the project's preferences, `person` for those of every project, `document` for one document's. */
  readonly scope: PreferenceScope;
  /** The document, for the `document` scope. */
  readonly documentId?: string;
  /** The namespace written. */
  readonly namespace: string;
  /** The key written. */
  readonly key: string;
  /** The new value, `undefined` for a removal. */
  readonly value: unknown;
  /** The module that wrote, `null` for the shell. */
  readonly module: string | null;
}

/**
 * A resume point a view reported to the fake host.
 */
export interface FakeResumeReport {
  /** The document the view shows. */
  readonly documentId: string;
  /** The module whose view reported it. */
  readonly module: string;
  /** The point, `null` when the view has nothing to come back to. */
  readonly point: ResumePoint | null;
}

/**
 * An in-memory host for tests: a fake clock and a fake server, plus a record of everything the shell was asked to
 * do.
 *
 * @example
 * ```ts
 * const host = createFakeHost({ role: "VIEWER" });
 * host.server.add({ id: "d1", module: "acme.tilemap", type: "map", content: emptyMap });
 * host.server.failNext("save", { problem: "network" });
 * const view = await renderView(mapEditor, { content: emptyMap, host });
 * ```
 */
export interface FakeHost {
  /**
   * The live channel: other people on a document, this host's own presence and operations, and the connection's
   * state. Shared with a peer, which is another connection of the same user.
   */
  readonly live: FakeLive;
  /** The person the host works for, who can leave the browser; a peer has its own. */
  readonly person: FakePerson;
  /** The clock, shared with a peer. */
  readonly clock: FakeClock;
  /** The server, shared with a peer. */
  readonly server: FakeServer;
  /** Every toast shown, in order. */
  readonly toasts: readonly Toast[];
  /** Every confirmation asked, in order. */
  readonly confirmations: readonly ConfirmRequest[];
  /** The backup storage, shared with a peer, or `null` without one. */
  readonly storage: Storage | null;
  /** How often the session was reported expired. */
  readonly sessionExpiredCount: number;
  /** Every summary the shell was told a save returned, in order. */
  readonly savedSummaries: readonly DocumentSummaryView[];
  /** The project of every permission refresh the shell was asked for, in order. */
  readonly permissionRefreshes: readonly string[];
  /** The project of every read of the project's documents the views asked for, in order. */
  readonly projectWorkRefreshes: readonly string[];
  /** The language the user works in, `null` when not chosen; the same in every project of the fake host. */
  readonly workingLanguage: WorkingLanguage;
  /** Every preference a view or the test changed, in order, with the module that wrote it. */
  readonly preferenceWrites: readonly FakePreferenceWrite[];
  /** Every resume point a view reported, in order, `null` ones included. */
  readonly resumePoints: readonly FakeResumeReport[];
  /** Every document a view asked the shell to open, in order. */
  readonly openedDocuments: readonly { readonly documentId: string; readonly intent: ViewIntent | null }[];
  /** Every page of the shell a view asked to open, in order. */
  readonly openedPlaces: readonly ShellPlace[];
  /** The project's files, and what views did with them. */
  readonly assets: FakeAssets;
  /** The comments of the documents, and what views did with them. */
  readonly comments: FakeComments;
  /** The suggestions agents left on the documents, and what views decided. */
  readonly suggestions: FakeSuggestions;
  /** The point id of every read of described contributions the views made, in order. */
  readonly extensionReads: readonly string[];
  /** The kind and target of every read of reference uses the views made, in order. */
  readonly referenceReads: readonly { readonly kind: string; readonly target: string }[];
  /**
   * Changes what the fake server answers for a described extension point.
   *
   * @remarks
   * Reads already answered stay as they are: the SDK keeps the answer for the page and reads it again only when the
   * project's modules change, as with {@link FakeHost.setModuleEnabled}, or after a failed read.
   *
   * @param pointId - the point id
   * @param answer - the contributions, `"failing"`, or `null` for a point no installed module declares
   */
  setExtensions(pointId: string, answer: FakeExtensionAnswer | null): void;
  /**
   * Changes what the fake server answers for a reference kind; components read it when they mount or their target
   * changes.
   *
   * @param kind - the reference kind
   * @param answer - the uses by target, `"failing"`, or `null` for a kind no installed module declares
   */
  setReferences(kind: string, answer: FakeReferenceAnswer | null): void;
  /**
   * Changes which documents use the objects of layers, as when a colleague picks a place on a layer while the person
   * is deleting it; a save that drops a layer in use is refused.
   *
   * @param answer - the uses by layer id, replacing all earlier ones, or `"failing"` for reads that fail
   */
  setLayerUses(answer: FakeReferenceAnswer): void;
  /**
   * Changes how the fake server runs an action; `useAction` calls it when a component runs the action.
   *
   * @remarks
   * Input and output cross the fake wire as JSON, as they cross the real one. An action without an answer is refused
   * as one the project's modules do not offer.
   *
   * @param actionId - the action's id, `<module>.<name>`
   * @param answer - how the server runs it, or `null` for an action no module offers
   */
  setAction(actionId: string, answer: FakeActionAnswer | null): void;
  /**
   * Returns the inputs the fake server received for an action, oldest first.
   *
   * @param actionId - the action's id
   * @returns the inputs as JSON
   */
  actionRuns(actionId: string): readonly unknown[];
  /**
   * Returns the stored preferences of one namespace.
   *
   * @param scope - `project` for the project's, `person` for those of every project, `document` for one document's
   * @param namespace - the module id, or `shell`
   * @param documentId - the document, for the `document` scope
   * @returns the values by key; empty when none are stored
   * @throws Error if the scope is `document` and no document is given
   */
  preferences(scope: PreferenceScope, namespace: string, documentId?: string): PreferenceValues;
  /**
   * Stores preferences as another tab or device would, and notifies the views that follow them.
   *
   * @param scope - `project`, `person` or `document`
   * @param namespace - the module id, or `shell`
   * @param values - the namespace's new values, replacing the old ones
   * @param documentId - the document, for the `document` scope
   * @throws Error if the scope is `document` and no document is given
   */
  setPreferences(scope: PreferenceScope, namespace: string, values: PreferenceValues, documentId?: string): void;
  /**
   * Opens a document of the project as the shell would, for example from the start page, so a mounted view of it
   * reads the intent with `useViewIntent`.
   *
   * @param documentId - the document
   * @param intent - what to open it on, or `null` to open it plainly
   */
  openDocument(documentId: string, intent: ViewIntent | null): void;
  /**
   * Changes the project's languages, as an admin would in the project's settings; views that follow them re-render.
   *
   * @param languages - the new languages
   */
  setProjectLanguages(languages: ProjectLanguages): void;
  /**
   * Changes the activities the person chose, as they would on "How I work here"; views that follow them re-render.
   *
   * @param activities - each `<module id>:<activity id>`, or `null` for no choice
   */
  setPersonActivities(activities: readonly string[] | null): void;
  /**
   * Returns the shortcuts a view of a document reported last, as the shell's shortcut sheet would list them.
   *
   * @param documentId - the document
   * @returns the groups, or `null` when no view reports any
   */
  shortcutsOf(documentId: string): readonly ViewShortcutGroup[] | null;
  /**
   * Changes the user's role and notifies permission listeners.
   *
   * @param role - the new role
   */
  setRole(role: ProjectRole): void;
  /**
   * Sets the user's effective access in the project, narrowed per module and scope, and notifies permission
   * listeners; `null` makes the host not know it, so the role alone counts.
   *
   * @example
   * ```ts
   * // A translator who may change only Japanese.
   * host.setEffectiveAccess({ role: "EDITOR", modules: { "parison.translation": { access: "CHANGE", scopes: { language: ["ja"] } } } });
   * ```
   *
   * @param access - the access, or `null`
   */
  setEffectiveAccess(access: EffectiveAccessView | null): void;
  /**
   * Changes the interface language and notifies language listeners.
   *
   * @param language - the new language
   */
  setLanguage(language: UiLanguage): void;
  /**
   * Changes the working language as the user would in the shell; views that follow it re-render.
   *
   * @param language - the BCP 47 tag, or `null` for no choice
   */
  setWorkingLanguage(language: WorkingLanguage): void;
  /**
   * Changes the theme and notifies theme listeners.
   *
   * @param theme - the parts to change
   */
  setTheme(theme: Partial<ThemeState>): void;
  /**
   * Reports a focus or visibility change to activity listeners.
   *
   * @param activity - the change
   */
  emitActivity(activity: HostActivity): void;
  /** The contributions the host's slot registry refused, with their reasons, in the order they were listed. */
  readonly refusedContributions: readonly RefusedContribution[];
  /** Every failure reported against a contribution, oldest first; at most the last 50. */
  readonly contributionFailures: readonly ContributionFailure[];
  /** The contributions switched off for the session, each as its key, a space and its slot. */
  readonly switchedOffContributions: readonly string[];
  /**
   * Installs a module in the project and enables it, or replaces the module of the same id; slots and contributions
   * resolve again at once.
   *
   * @param module - the definition, or a seed with its version, name, state and whether it is enabled
   */
  addModule(module: FakeModule): void;
  /**
   * Turns a module on or off in the project, as a project owner would; its contributions appear or disappear at once.
   *
   * @param moduleId - the module id
   * @param enabled - whether it is enabled
   * @throws Error if no module of that id was added
   */
  setModuleEnabled(moduleId: string, enabled: boolean): void;
  /**
   * Changes where a module's UI stands, to test what a slot shows while a contributor is still loading or after it
   * failed.
   *
   * @param moduleId - the module id
   * @param state - `loaded`, `loading` or `failed`
   * @throws Error if no module of that id was added
   */
  setModuleState(moduleId: string, state: FakeModuleState): void;
}

/**
 * The fake host's live channel, as a test drives it.
 *
 * @remarks
 * Everything happens at once and in order: a peer's move reaches the views before `move` returns, and an operation is
 * answered in the next microtask. A host and its peers are separate connections of the same user, so each sees the
 * others as peers on a document.
 *
 * @example
 * ```ts
 * const host = createFakeHost();
 * const ada = host.live.join({ displayName: "Ada" }, "d1", { module: "acme.table", state: { cursor: { row: "r1" } } });
 * const view = await renderView(tableEditor, { content, host });
 * expect(view.getByText("Ada")).toBeTruthy();
 * ada.leave();
 * ```
 */
export interface FakeLive {
  /** The state of this host's connection; `online` at first. */
  readonly status: LiveStatus;
  /**
   * Drops or restores this host's connection: `offline` empties the peers its views see and queues their operations,
   * `online` sends the queued operations and shows the peers again.
   *
   * @param status - the new state
   */
  setStatus(status: "online" | "offline"): void;
  /**
   * Lets another person open a document, as a peer every view of the document sees.
   *
   * @param person - the person
   * @param documentId - the document
   * @param options - the module whose view the person has open and where they are
   * @returns the peer, to move and to leave
   */
  join(person: FakeLivePersonSeed, documentId: string, options?: FakePeerOptions): FakeLivePeer;
  /**
   * Returns what this host's views published on a document; each module keeps its own state.
   *
   * @param documentId - the document
   * @param module - the module, or the first that published when absent
   * @returns the module and state, or `null` when nothing is published
   */
  published(documentId: string, module?: string): { readonly module: string; readonly state: PresenceState } | null;
  /**
   * Returns the operations this host sent on a document, in the order sent, with their answers.
   *
   * @param documentId - the document
   * @returns the operations
   */
  sent(documentId: string): readonly FakeLiveOp[];
  /**
   * Rejects the next operation any connection of this host or its peers sends, instead of accepting it.
   *
   * @param reason - the reason the sender is given
   */
  rejectNext(reason: string): void;
  /**
   * Tells the streams of this host on a document that operations were missed, as after a server restart, or that
   * parts changed outside the live channel.
   *
   * @param documentId - the document
   * @param keys - the parts that changed; without them anything may have
   */
  resync(documentId: string, keys?: readonly string[]): void;
}

/**
 * A person for {@link FakeLive.join}.
 */
export interface FakeLivePersonSeed {
  /** The name others see. */
  readonly displayName: string;
  /**
   * The login name.
   *
   * @defaultValue the display name in lower case, without spaces
   */
  readonly username?: string;
  /**
   * The account id.
   *
   * @defaultValue `user-` and the login name
   */
  readonly id?: string;
  /**
   * The agent that joins for the person: the peer then is the agent, with the agent's connection id as its
   * `participant`, while `id`, `username` and `displayName` stay the person's.
   *
   * @example
   * ```ts
   * view.host.live.join({ displayName: "Mira", agent: { connectionId: "c-1", name: "Gärtner", ownParticipant: true, personId: "user-mira", personName: "Mira" } }, documentId);
   * ```
   *
   * @defaultValue none: the person themselves
   */
  readonly agent?: AgentReference;
}

/**
 * Where a joining peer is.
 */
export interface FakePeerOptions {
  /**
   * The module whose view the peer has open.
   *
   * @defaultValue `null`, a peer who published nothing yet
   */
  readonly module?: string;
  /**
   * Where the peer is.
   *
   * @defaultValue `null`
   */
  readonly state?: PresenceState | null;
}

/**
 * Another person's connection on a document in the fake host.
 */
export interface FakeLivePeer {
  /** The connection's id. */
  readonly connection: string;
  /** The person. */
  readonly person: LivePerson;
  /**
   * Publishes where the peer is now in a module; each module keeps its own state.
   *
   * @param state - the state, or `null` to withdraw the module's state
   * @param module - the module that publishes; defaults to the one given before
   * @throws Error if no module was ever given
   */
  move(state: PresenceState | null, module?: string): void;
  /**
   * Makes an operation as this peer; every other connection on the document hears it.
   *
   * @param kind - the operation's kind
   * @param data - the operation's content
   * @returns the sequence number the operation got
   */
  send(kind: string, data: LiveJson): number;
  /** Closes the document, as closing the tab does; leaving twice does nothing. */
  leave(): void;
}

/**
 * An operation the fake host's views sent.
 */
export interface FakeLiveOp {
  /** The operation's id. */
  readonly id: string;
  /** The kind. */
  readonly kind: string;
  /** The content. */
  readonly data: LiveJson;
  /** The sequence number it got, or `null` while it waits or after it was rejected. */
  readonly seq: number | null;
  /** The reason it was rejected, or `null`. */
  readonly rejected: string | null;
}

/**
 * Where a fake module's UI stands: loaded, still loading, or failed to load.
 */
export type FakeModuleState = "loaded" | "loading" | "failed";

/**
 * A module installed in the fake host's project, with the facts the slot registry needs.
 */
export interface FakeModuleSeed {
  /** The module's UI definition. */
  readonly definition: ModuleUiDefinition;
  /**
   * The module's version.
   *
   * @defaultValue "1.0.0"
   */
  readonly version?: string;
  /**
   * The module's name as people read it.
   *
   * @defaultValue the module id
   */
  readonly displayName?: string;
  /**
   * Whether the module is enabled in the project.
   *
   * @defaultValue true
   */
  readonly enabled?: boolean;
  /**
   * Where its UI stands.
   *
   * @defaultValue "loaded"
   */
  readonly state?: FakeModuleState;
}

/**
 * A module for the fake host: a bare definition, which is loaded, enabled, version `1.0.0` and named by its id, or a
 * seed that says otherwise.
 */
export type FakeModule = ModuleUiDefinition | FakeModuleSeed;

/**
 * The options of `renderView` for a view definition.
 *
 * @typeParam T - the content of the document
 */
export interface RenderViewOptions<T> {
  /**
   * The document's content; it is parsed with the type's `parse` like the server's content.
   */
  readonly content: T;
  /**
   * The module definition whose strings to register; without it, a module's strings are read directly from their
   * catalogs, as `Messages.translate` does without a host.
   *
   * @defaultValue no module
   */
  readonly module?: ModuleUiDefinition;
  /**
   * The user's role.
   *
   * @defaultValue "EDITOR"
   */
  readonly role?: ProjectRole;
  /**
   * The interface language.
   *
   * @defaultValue "en"
   */
  readonly language?: UiLanguage;
  /**
   * The language the user works in; with a `host`, set on it.
   *
   * @defaultValue the host's, `null` for a new one
   */
  readonly workingLanguage?: WorkingLanguage;
  /**
   * What the view is opened on, as `useViewIntent` reports it.
   *
   * @defaultValue `null`, opened plainly
   */
  readonly intent?: ViewIntent;
  /**
   * Whether the document is stored in parts, for a view that uses `useDocumentParts`; the content is then the whole
   * form `{ head, parts: { "<key>": <part> } }`.
   *
   * @defaultValue false
   */
  readonly parted?: boolean;
  /**
   * Further documents of the project, whose progress `useProjectWork` reports beside the rendered one; added to the
   * host's server.
   *
   * @defaultValue none
   */
  readonly projectWork?: readonly FakeDocumentSeed[];
  /**
   * The host to render against, for tests that script it before rendering or that render a second tab.
   *
   * @defaultValue a new fake host with the role and language given here
   */
  readonly host?: FakeHost;
  /**
   * The document's data version.
   *
   * @defaultValue 1
   */
  readonly dataVersion?: number;
  /**
   * A document already on the host's fake server to open again instead of adding a new one, as a reload of the page
   * or a second device does: the view mounts afresh, with nothing of the earlier view's state but what the host
   * keeps, such as the person's preferences of the document. `content`, `dataVersion` and `parted` are then ignored.
   *
   * @example
   * ```tsx
   * const first = await renderView(MapView, { documentType: MAP, content, host });
   * // ... hide a layer, then reload:
   * first.unmount();
   * const again = await renderView(MapView, { documentType: MAP, content, host, reopen: first.documentId });
   * ```
   *
   * @defaultValue a new document with `content`
   */
  readonly reopen?: string;
  /**
   * Whether to render the view inside React's `StrictMode`, which mounts it twice and runs its effects twice, as the
   * shell's development build does; a view that works under it does not depend on mounting once.
   *
   * @defaultValue false
   */
  readonly strictMode?: boolean;
  /**
   * Further modules present in the project, such as contributors to the view's slots; added to the host. The
   * rendered module, when `module` is given, is added too unless the host has it already.
   *
   * @defaultValue none
   */
  readonly modules?: readonly FakeModule[];
}

/**
 * The options of `renderContribution`.
 *
 * @typeParam K - the slot id
 */
export interface RenderContributionOptions<K extends SlotId> {
  /**
   * Renders the contribution as the slot's owner would, usually with `ContributionOutlet`.
   *
   * @param contribution - the resolved contribution
   * @returns what the owner renders for it
   */
  readonly render: (contribution: ResolvedContribution<SlotTypes[K]>) => ReactNode;
  /**
   * The project the contribution renders in: its documents and languages, added to the host. The contribution's
   * `useModuleDocuments` and `useModuleDocument` find their project without being told, as in the shell.
   *
   * @defaultValue a project without documents, with the host's languages
   */
  readonly project?: RenderProject;
  /**
   * Further modules present in the project, such as the slot's owner; added to the host. Without the owner, the host
   * stands in for it and offers the slot itself.
   *
   * @defaultValue none
   */
  readonly modules?: readonly FakeModule[];
  /**
   * The host to render against.
   *
   * @defaultValue a new fake host with the role and language given here
   */
  readonly host?: FakeHost;
  /**
   * The user's role.
   *
   * @defaultValue "EDITOR"
   */
  readonly role?: ProjectRole;
  /**
   * The interface language.
   *
   * @defaultValue "en"
   */
  readonly language?: UiLanguage;
  /**
   * Whether to render inside React's `StrictMode`.
   *
   * @defaultValue false
   */
  readonly strictMode?: boolean;
}

/**
 * The project a contribution renders in with `renderContribution`.
 *
 * @example
 * ```ts
 * const project: RenderProject = {
 *   documents: [{ id: CAST_ID, module: "acme.npc", type: "cast", name: "Sonnenbach", content: { characters: [] } }],
 *   languages: { source: "en", languages: ["en", "de"] },
 * };
 * ```
 */
export interface RenderProject {
  /**
   * The documents in the project, of any module; added to the host's server, so the contribution reads and changes
   * its own module's with `useModuleDocuments` and `useModuleDocument`, and `server` shows its saves.
   *
   * @defaultValue none
   */
  readonly documents?: readonly FakeDocumentSeed[];
  /**
   * The project's languages, as `useProjectLanguages` reports them.
   *
   * @defaultValue the host's, none for a new one
   */
  readonly languages?: ProjectLanguages;
  /**
   * The language the person works in, as `useWorkingLanguage` reports it.
   *
   * @defaultValue the host's, `null` for a new one
   */
  readonly workingLanguage?: WorkingLanguage;
}

/**
 * A rendered contribution: Testing Library's result plus the host, the contribution and a user-event instance.
 *
 * @typeParam K - the slot id
 */
export interface RenderContributionResult<K extends SlotId> extends RenderResult {
  /** The host the contribution runs against. */
  readonly host: FakeHost;
  /** The contribution as the slot's owner received it. */
  readonly contribution: ResolvedContribution<SlotTypes[K]>;
  /** A user-event instance bound to the fake clock. */
  readonly user: UserEvent;
}

/**
 * The options of `renderView` for a bare component, which names no document type of its own.
 *
 * @typeParam T - the content of the document
 */
export interface RenderComponentOptions<T> extends RenderViewOptions<T> {
  /** The document type the component edits. */
  readonly documentType: DocumentTypeRef<T>;
}

/**
 * The document of a rendered view, as a test inspects and drives it.
 *
 * @typeParam T - the content of the document
 */
export interface ViewTestDocument<T> {
  /** The handle the view currently has; read it again after each step, because every change makes a new one. */
  readonly handle: DocumentHandle<T>;
  /** The merge result waiting for the user's review, or `null`. */
  readonly review: DocumentReview | null;
  /**
   * Re-reads the document now, as a window focus would, and merges what the fake server holds.
   *
   * @returns a promise that settles when the read and any merge finished
   */
  refresh(): Promise<void>;
}

/**
 * A rendered view: Testing Library's result plus the host, the document and a user-event instance.
 *
 * @typeParam T - the content of the document
 */
export interface RenderViewResult<T> extends RenderResult {
  /** The host the view runs against. */
  readonly host: FakeHost;
  /** The id of the document on the host's server. */
  readonly documentId: string;
  /** The document. */
  readonly document: ViewTestDocument<T>;
  /** A user-event instance bound to the fake clock, for typing and clicking. */
  readonly user: UserEvent;
  /**
   * Returns the document's current content, local changes included; short for `document.handle.content`.
   *
   * @returns the content
   */
  content(): T;
}

/**
 * The fake host's suggestions, the test's side.
 *
 * @example
 * ```ts
 * view.host.suggestions.add(pathSuggestionFixture("/entries/{e1}/texts/ja/text", "", "こんにちは", { id: "s1", documentId: view.documentId }));
 * await view.user.click(screen.getByRole("button", { name: "Accept" }));
 * expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "accept" }]);
 * ```
 */
export interface FakeSuggestions {
  /**
   * Adds a suggestion, or replaces one with the same id, as an agent's call does; views showing its document update.
   *
   * @param suggestion - the suggestion
   */
  add(suggestion: Suggestion): void;
  /**
   * Marks a suggestion stale, as a change of its base does on the server.
   *
   * @param id - the suggestion
   */
  markStale(id: string): void;
  /**
   * Scripts the answer to the next accept of one suggestion; by default an open suggestion is accepted.
   *
   * @param id - the suggestion
   * @param answer - the answer; `stale` also marks it stale
   */
  answerNextAccept(id: string, answer: SuggestionAcceptance): void;
  /**
   * Returns every suggestion, decided ones included, in the order they were added.
   *
   * @returns the suggestions
   */
  list(): readonly Suggestion[];
  /**
   * Returns the accepts and rejects views made, in order.
   *
   * @returns the decisions
   */
  decisions(): readonly { readonly id: string; readonly decision: "accept" | "reject" }[];
}
