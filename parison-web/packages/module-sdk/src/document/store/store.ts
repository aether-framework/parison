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
 * The host-owned store of one open document: content, undo, unsaved state, the save loop, re-reads, merges, the
 * review of rejected merges, the backups and the tab ownership.
 *
 * @remarks
 * Internal to the SDK; the shell reaches stores through the registry of `@parison/module-sdk/host`, views through
 * `useDocument`.
 *
 * <h2>Saving</h2>
 * A change schedules a save after `quietMs` of quiet, at the latest `maxDelayMs` after the first unsaved change. One
 * save is in flight at a time; a save that falls due meanwhile runs after it. Saves, reads and the shell's seeds run
 * one after the other, never side by side, so a read never races a save, and the base the local changes rest on only
 * ever moves to a newer version. A refused save with `version-conflict` re-reads, merges and saves again, up to
 * {@link CONFLICT_ATTEMPTS} times in one attempt. A bridge that throws, or that does not answer within
 * {@link REQUEST_TIMEOUT_MS}, counts as a network failure, so no request holds the saves and reads behind it for longer.
 *
 * <h2>Merging</h2>
 * Server content is parsed with the type's `parse` and merged in canonical form (see `merge.ts`). Unsaved changes that
 * meet newer content, whether a save was refused as outdated or a re-read brought it, are merged three ways with the
 * base they started from. Places only one side changed take that side's value. A place both changed differently is a
 * conflict the person decides: the content takes the other value, the person's value is held in a
 * {@link DocumentConflict}, and the rest is saved as usual. The same holds for changes kept while saving is held (in
 * review, read-only, signed out, retrying) and for a restored backup; nothing is decided by which save came first.
 * Every merge whose result differs from both sides is followed by `validate`, also the merges of undo, redo, a
 * restored backup and an acknowledged save; problems hold the store in review until a change clears them,
 * `retryReview` sends again or `takeTheirs` drops the local changes. A `validate` that throws counts as a problem.
 *
 * <h2>Backups</h2>
 * The store writes its backup into its own slot (see `backup.ts`), which changes every time this tab takes the
 * document; offered backups live in other slots and stay until the user restores or discards them.
 *
 * <h2>Failures</h2>
 * Every problem kind of the protocol maps to one save state; see the store's tests for each row.
 *
 * @packageDocumentation
 */

import type { ChangeOutcome, ContentContext, ContentProblem, DocumentConflict, DocumentHandle, JsonPath, ReadOnlyReason, SaveState } from "../../contracts/document.ts";
import type { BackupOffer, DocumentOwnership, DocumentReview, DocumentStore, DocumentStoreSnapshot, HostActivity, HostBridge, KeptDraft, PartsSaveSource } from "../../contracts/host.ts";
import type { DocumentTypeRef } from "../../contracts/module.ts";
import { stableId } from "../../define/ids.ts";
import type {
  BackupReason,
  DocumentBackup,
  DocumentRead,
  DocumentSummaryView,
  DocumentTiming,
  MigrationResult,
  ProblemResult,
  ReadResult,
  SaveResult,
  UserReferenceView,
} from "../../contracts/protocol.ts";
import { bounded } from "./bounded.ts";
import { type BackedUpChanges, backupKey, coveredBy, readBackupAt, readBackups, removeBackupAt, withinLimit, writeBackupAt } from "./backup.ts";
import { deepEqual, diff, isJsonObject, ownValue, samePath, sharedKeyOf, shareStructure, valueAt, withValueAt } from "./diff.ts";
import { merge, placeIn, type IsOneValue, type MatchArray, type MergeConflict } from "./merge.ts";
import { storeText } from "./strings.ts";
import type { DocumentTabs, TabMember, TabMembership } from "./tabs.ts";
import { UndoHistory, type UndoStep } from "./undo.ts";
import { parseHistoryPath } from "../../history/paths.ts";
import { actorName } from "../../collaboration/actors.ts";

/**
 * How many times one save attempt re-reads and merges after `version-conflict` before it reports a failure.
 */
export const CONFLICT_ATTEMPTS = 4;

export { REQUEST_TIMEOUT_MS } from "./bounded.ts";

/**
 * The order in which read-only reasons win when several hold: the first that holds is shown.
 */
const READ_ONLY_ORDER: readonly ReadOnlyReason[] = ["gone", "moduleUnavailable", "moduleUpdated", "role", "otherTab"];

/**
 * The number of backup slots created in this page, so that every slot of every store is unique.
 */
let slotSequence = 0;

/**
 * What a store needs from its registry.
 */
export interface StoreServices {
  /** The shell's bridge. */
  readonly bridge: HostBridge;
  /** The tab coordination of the registry. */
  readonly tabs: DocumentTabs;
  /** Whether another tab can exist, that is, whether the bridge gave a channel. */
  readonly hasChannel: boolean;
  /** The timing. */
  readonly timing: DocumentTiming;
}

/**
 * A backup found when this tab took the document, with its contents and where it is stored.
 */
interface PendingOffer {
  /** The storage key, which the store never writes; restoring or discarding removes it. */
  readonly key: string;
  /** What the snapshot shows. */
  readonly offer: BackupOffer;
  /** The backup itself. */
  readonly backup: DocumentBackup;
}

/**
 * The store of one document.
 *
 * @remarks
 * Not safe to share between registries. Every public method is safe to call at any time, also after `close`, when it
 * does nothing.
 */
export class HostDocumentStore implements DocumentStore, TabMember {
  /** The project of the document. */
  readonly projectId: string;
  /** The document. */
  readonly documentId: string;
  /** The user the store was opened for, whose backups it writes and whose changes it saves. */
  readonly username: string;

  /** The registry's services. */
  private readonly services: StoreServices;
  /** The bridge. */
  private readonly bridge: HostBridge;
  /** The timing. */
  private readonly timing: DocumentTiming;
  /** The document type, or `null`. */
  private type: DocumentTypeRef<unknown> | null;

  /** The last content the server acknowledged, parsed. */
  private base: unknown;
  /** The version of {@link HostDocumentStore.base}; it only ever grows. */
  private baseVersion: number;
  /** The data version of the base and of the content. */
  private readonly dataVersion: number;
  /** The newest summary the server or the shell gave. */
  private summary: DocumentSummaryView;
  /** The content with local changes. */
  private content: unknown;
  /** Whether something is left to save, see {@link HostDocumentStore.recomputeDirty}. */
  private dirty = false;
  /**
   * Whether the document is stored in parts and was read with its head alone. Its content is `{ head, parts: {} }`,
   * which must never be saved whole: that would remove every part. Changes through the store are refused, nothing is
   * ever saved whole (see {@link HostDocumentStore.canSave}, which every save passes), and no backup is written or
   * offered; a view changes such a document through `useDocumentParts`, `useGrid` and `useObjectSet`.
   */
  private readonly partsHeadOnly: boolean;
  /** The undo history. */
  private readonly history: UndoHistory;

  /** The read-only reasons that hold, with the server's detail; `otherTab` comes from the membership. */
  private readonly readOnly = new Map<ReadOnlyReason, string | null>();
  /** Whether the session expired. */
  private signedOut = false;
  /** Whether another user than {@link HostDocumentStore.username} signed in since. */
  private foreignUser = false;
  /** The merge result waiting for review, or `null`. */
  private review: DocumentReview | null = null;
  /** The failure of the last save, or `null`. */
  private failure: { readonly message: string; readonly retryable: boolean } | null = null;
  /** Whether a save is in flight. */
  private saving = false;
  /** Whether local changes were merged with others' since the last acknowledged save. */
  private mergedSinceAck = false;
  /** The number of failed attempts in a row, for the retry pause. */
  private retryCount = 0;
  /** The backups offered, the newest first. */
  private pending: readonly PendingOffer[] = [];
  /** The slot this store writes its backup into while it owns the document. */
  private slot: string;
  /** Why the changes in the own slot are unsaved; it stays until the slot is emptied, so a later write keeps it. */
  private backupReason: BackupReason = "crash";
  /** What this store's own backup was last written from, or `null` while it has written none into its slot. */
  private backedUp: DocumentBackup | null = null;
  /**
   * Whether this tab wrote further changes into its backup, or the same ones on a newer version, after another one had
   * taken the document over: the person may have decided about the earlier ones there.
   */
  private beyondOffered = false;
  /** The backups restored here that this store has neither saved nor backed up itself yet, as restored, by key. */
  private readonly restored = new Map<string, DocumentBackup>();
  /** Whether the user was told that backups do not fit into the storage. */
  private quotaWarned = false;
  /** The latest other person whose change a read brought, for notices. */
  private lastEditor: UserReferenceView | null = null;
  /**
   * The newest version this store saved itself, with whose change its save carried on: the other person merged into it
   * since the save before, or `null` when it merged nobody's change. A removal in such a version is that person's.
   */
  private savedOver: { readonly version: number; readonly editor: UserReferenceView | null } | null = null;
  /** An error thrown by the type's options, shown by the view's error boundary. */
  private faultValue: { readonly error: unknown } | null = null;
  /** The number of mounted views. */
  private views = 0;
  /** Whether the page is hidden. */
  private hidden = false;
  /** Whether the store was closed. */
  private closed = false;
  /** Counts the calls of `close` and their cancellations, so that a close that was overtaken does not close. */
  private closeGeneration = 0;

  /** The end of the chain of saves, reads and seeds. */
  private chain: Promise<void> = Promise.resolve();
  /** The number of tasks queued or running on the chain. */
  private busy = 0;
  /** The save that is queued or in flight, or `null`. */
  private saveTask: Promise<void> | null = null;
  /** Whether a save fell due while one was in flight. */
  private saveAgain = false;
  /** How many restores from the content history were made. */
  private restoreCount = 0;
  /** How many of those restores are on the server, or were dropped with the change that carried them. */
  private settledRestores = 0;
  /** The read that is queued or in flight, or `null`. */
  private readTask: Promise<void> | null = null;

  /** Cancels the quiet timer. */
  private cancelQuiet: (() => void) | null = null;
  /** Cancels the maximum-delay timer. */
  private cancelMax: (() => void) | null = null;
  /** Cancels the backup timer. */
  private cancelBackup: (() => void) | null = null;
  /** Cancels the retry timer. */
  private cancelRetry: (() => void) | null = null;
  /** Cancels the periodic re-read. */
  private cancelRefresh: (() => void) | null = null;
  /** Stops listening for changes announced on the live channel, or `null` while not listening. */
  private stopChanges: (() => void) | null = null;
  /** Cancels the re-read an announced change scheduled, or `null` when none waits. */
  private cancelLiveRead: (() => void) | null = null;
  /**
   * Matches arrays as the document type says, once its options are known.
   *
   * @param path - the place of the array
   * @param sides - the array in the base and on both sides
   * @returns how to match, or `undefined` for the default rule
   */
  private readonly matchArray: MatchArray = (path, sides) => this.type?.options.matchArray?.(path, sides);
  /**
   * Says which objects are one value as the document type does, once its options are known.
   *
   * @param path - the place of the object
   * @param sides - the object on both sides, and what the base has there
   * @returns whether it is one value
   */
  private readonly isOneValue: IsOneValue = (path, sides) => this.type?.options.isOneValue?.(path, sides) === true;
  /** When the first announced change still waiting for its re-read came, or `null` when none waits. */
  private liveWaitingSince: number | null = null;
  /** The open conflicts, in the order they arose. */
  private conflicts: HeldConflict[] = [];
  /** Whether the next save carries a decision against another person's value, which its author is told of. */
  private decisionPending = false;
  /** What this person's acknowledged saves stored, by place, until someone else's save changes it. */
  private readonly ownSaved = new Map<string, { readonly path: JsonPath; readonly value: unknown }>();
  /** Counts the conflicts held, for their ids. */
  private conflictCount = 0;
  /**
   * The latest saves that got no answer (they may still have been stored), each with the id it was sent under and the
   * version it was sent for, so a read that brings one back is taken as its acknowledgement rather than as someone
   * else's change, a read that may contain one is merged with it as an earlier state of the person's own content, and
   * a save sent again with the same content goes under the same id. The save in flight is among them. `open` tells
   * whether a save may still be stored as far as known, that is, whether the server did not refuse it.
   */
  private unanswered: readonly { readonly content: unknown; readonly id: string; readonly version: number; readonly open: boolean }[] = [];
  /** Counts the person's requests to see the conflicts, which the shell answers by showing them. */
  private conflictRequest = 0;
  /** When a change was last refused for a conflict, so that a drag meeting it is told once; `null` before any. */
  private refusedAt: number | null = null;
  /**
   * Counts the reverts that wait for the server's content. While one waits, nothing is taken from the person: what
   * they did in between would be dropped with the rest when the content arrives.
   */
  private reverting = 0;
  /** Cancels the deferred look for backups. */
  private cancelOffer: (() => void) | null = null;

  /** The snapshot listeners. */
  private readonly listeners = new Set<() => void>();
  /** The current snapshot, or `null` when it must be built again. */
  private snapshot: DocumentStoreSnapshot | null = null;
  /** The seat in the tab coordination. */
  private readonly membership: TabMembership;
  /** Ends the subscriptions to the bridge. */
  private readonly unsubscribe: readonly (() => void)[];

  /** How many versions of someone else the content took in; see {@link versionsTakenIn}. */
  private takenIn = 0;
  /** The handle's operations, bound once so that every snapshot's handle has the same functions. */
  private readonly bound: Pick<DocumentHandle<unknown>, "change" | "flush" | "revert" | "hold"> & {
    readonly undo: () => boolean;
    readonly redo: () => boolean;
    readonly record: (step: UndoStep) => void;
  } = {
    change: (update, options) => this.change(update, options?.label ?? null, options?.coalesce ?? null, options?.kind === "restore", options?.decided === true),
    flush: () => this.flush(),
    revert: () => this.revert(),
    hold: (path, mine, seen) => this.holdDraft(path, mine, seen),
    undo: () => this.undo(),
    redo: () => this.redo(),
    record: (step) => {
      this.history.recordStep(step);
      this.emit();
    },
  };

  /**
   * Opens the store of a document from the shell's read of it.
   *
   * @param projectId - the project
   * @param seed - the shell's read
   * @param type - the document type, or `null`
   * @param services - the registry's services
   * @throws Error, or whatever the type's `parse` throws, if the seed cannot be parsed
   */
  constructor(projectId: string, seed: DocumentRead, type: DocumentTypeRef<unknown> | null, services: StoreServices) {
    this.projectId = projectId;
    this.documentId = seed.summary.id;
    this.services = services;
    this.bridge = services.bridge;
    this.timing = services.timing;
    this.username = this.bridge.currentUser().username;
    this.slot = newSlot(services.tabs.tabId);
    this.type = type;
    this.history = new UndoHistory(this.timing.quietMs, this.matchArray, this.isOneValue);
    this.summary = seed.summary;
    this.partsHeadOnly = seed.parts === "head";
    this.baseVersion = seed.summary.version;
    this.dataVersion = seed.summary.dataVersion;
    this.base = this.parseOrThrow(seed.content);
    this.content = this.base;
    if (!this.mayEdit()) {
      this.readOnly.set("role", null);
    }
    this.unsubscribe = [
      this.bridge.subscribePermissions(projectId, () => this.permissionsChanged()),
      this.bridge.subscribeActivity((activity) => this.activity(activity)),
    ];
    this.membership = services.tabs.join(this);
    if (this.membership.ownership() === "owner" && this.membership.settled()) {
      this.findBackups(true);
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // DocumentStore

  /**
   * Returns the document type whose options the store applies, or `null`.
   *
   * @returns the document type whose options the store applies, or `null`
   */
  get documentType(): DocumentTypeRef<unknown> | null {
    return this.type;
  }

  /**
   * Tells whether the document is stored in parts and was read with its head alone.
   *
   * @returns `true` when the content is `{ head, parts: {} }` without the parts, which the store never saves whole
   */
  get headOnly(): boolean {
    return this.partsHeadOnly;
  }

  /**
   * Returns the current snapshot.
   *
   * @returns the snapshot; the same object until something changes
   */
  getSnapshot(): DocumentStoreSnapshot {
    if (this.snapshot === null) {
      this.snapshot = this.buildSnapshot();
    }
    return this.snapshot;
  }

  /**
   * Listens for snapshot changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    const entry = (): void => listener();
    this.listeners.add(entry);
    return () => {
      this.listeners.delete(entry);
    };
  }

  /**
   * Re-reads the document and merges what others changed.
   *
   * @returns a promise that settles when the read and any merge finished
   */
  refresh(): Promise<void> {
    return this.reread();
  }

  /**
   * Re-reads the document and merges what others changed.
   *
   * @remarks
   * Every re-read, whatever asked for it (the timer, the window's focus, an announced save, a summary the shell
   * received), merges what others saved into the person's unsaved edits; where both changed the same place
   * differently, the person decides (see {@link DocumentConflict}).
   *
   * @returns a promise that settles when the read and any merge finished
   */
  private reread(): Promise<void> {
    if (this.closed) {
      return Promise.resolve();
    }
    if (this.readTask !== null) {
      return this.readTask;
    }
    // A role that was taken away may have been given back: nothing else asks while the store cannot save.
    if (this.readOnly.has("role")) {
      this.bridge.refreshPermissions(this.projectId);
    }
    const task = this.exclusive(async () => {
      this.readTask = null;
      if (this.closed) {
        return;
      }
      const gone = this.readOnly.has("gone");
      const result = await this.read(this.baseVersion);
      if (result.kind === "problem") {
        // A document that is still gone is told once, not on every re-read.
        if (!(gone && result.problem === "gone")) {
          this.applyProblem(result, "read");
        }
        return;
      }
      if (gone) {
        // The document is back (taken out of the trash): the store goes on where it stopped.
        this.readOnly.delete("gone");
        if (this.membership.ownership() === "owner") {
          this.findBackups(false);
        }
        this.emit();
        this.scheduleSave();
        this.scheduleBackup();
      }
      if (result.kind === "unchanged") {
        return;
      }
      if (this.mergeRead(result.read)) {
        this.scheduleSave();
      }
    });
    this.readTask = task;
    return task;
  }

  /**
   * Takes a summary the shell received elsewhere; an older one than the store's is ignored.
   *
   * @param summary - the summary
   */
  acceptSummary(summary: DocumentSummaryView): void {
    if (this.closed || summary.id !== this.documentId || !this.adoptSummary(summary)) {
      return;
    }
    this.emit();
    if (summary.version > this.baseVersion) {
      void this.refresh();
    }
  }

  /**
   * Takes the save state of the document's parts store; see {@link DocumentStore.reportPartsSaveState}.
   *
   * @param state - the parts store's state, or `null` when it has nothing unsaved
   * @param source - the reporting parts store; absent, the latest one
   */
  reportPartsSaveState(state: SaveState | null, source?: PartsSaveSource): void {
    if (source !== undefined) {
      // A parts store that closes after a newer one took over must not overwrite the newer one's state.
      if (source.generation < this.partsGeneration) {
        return;
      }
      this.partsGeneration = source.generation;
      this.partsFlush = source.flush;
    }
    const before = this.partsSaveState;
    if (before === state || (before !== null && state !== null && JSON.stringify(before) === JSON.stringify(state))) {
      return;
    }
    this.partsSaveState = state;
    this.emit();
  }

  /** What the parts store reported last, or `null`. */
  private partsSaveState: SaveState | null = null;
  /** The drafts views keep, by place: typing that has not reached the content yet. */
  private readonly drafts = new Map<string, KeptDraft>();

  /**
   * Keeps a draft of a view; see {@link DocumentStore.keepDraft}.
   *
   * @param key - the place
   * @param draft - the draft
   */
  keepDraft(key: string, draft: KeptDraft): void {
    if (this.drafts.get(key) === draft) {
      return;
    }
    const before = this.drafts.size;
    this.drafts.set(key, draft);
    // Only the first draft changes the save state; another one changes nothing a listener shows.
    if (before === 0) {
      this.emit();
    }
  }

  /**
   * Stops keeping a draft; see {@link DocumentStore.dropDraft}.
   *
   * @param key - the place
   * @param draft - the draft to stop keeping, or absent for whatever is kept at the key
   */
  dropDraft(key: string, draft?: KeptDraft): void {
    const kept = this.drafts.get(key);
    if (kept === undefined || (draft !== undefined && kept !== draft)) {
      return;
    }
    this.drafts.delete(key);
    if (this.drafts.size === 0) {
      this.emit();
    }
  }

  /**
   * Returns the draft kept at a place.
   *
   * @param key - the place
   * @returns the draft, or `undefined`
   */
  keptDraft(key: string): KeptDraft | undefined {
    return this.drafts.get(key);
  }

  /**
   * Tells whether any draft is kept.
   *
   * @returns `true` while a view holds typing the content does not have yet
   */
  hasDrafts(): boolean {
    return this.drafts.size > 0;
  }

  /**
   * Asks every kept draft to store its typing; one that stores it is no longer kept. Runs synchronously, so a save,
   * a backup or the page's unload that follows sees the typing in the content.
   */
  flushDrafts(): void {
    if (this.drafts.size === 0) {
      return;
    }
    for (const [key, draft] of [...this.drafts]) {
      let kept: boolean;
      try {
        kept = draft.flush() === false;
      } catch (error: unknown) {
        // A view whose flush throws keeps its typing a draft rather than losing it; the person still sees it.
        console.error(`A draft at ${key} could not be stored`, error);
        kept = true;
      }
      if (!kept && this.drafts.get(key) === draft) {
        this.drafts.delete(key);
      }
    }
    this.emit();
  }
  /** The generation of the parts store that reported last. */
  private partsGeneration = 0;
  /** Saves the parts store's unsaved parts now, or `null` before one reported. */
  private partsFlush: (() => Promise<void>) | null = null;

  /**
   * Resolves a review by taking the server's content.
   */
  takeTheirs(): void {
    if (this.closed || this.review === null) {
      return;
    }
    this.review = null;
    this.mergedSinceAck = false;
    this.content = this.base;
    this.history.endRun();
    this.contentChanged();
  }

  /**
   * Sends the content under review again after checking it.
   */
  retryReview(): void {
    if (this.closed || this.review === null) {
      return;
    }
    const problems = this.validate(this.content);
    if (problems.length > 0) {
      this.review = { problems, rejection: null };
      this.emit();
      return;
    }
    this.review = null;
    this.emit();
    this.trigger();
  }

  /**
   * Takes the document over from the tab that owns it.
   *
   * @returns a promise that settles when this tab owns the document
   */
  claimOwnership(): Promise<void> {
    if (this.closed) {
      return Promise.resolve();
    }
    return this.membership.claim();
  }

  /**
   * Restores the newest offered backup.
   *
   * @remarks
   * The restored changes are written into this store's own backup before the offered copy is removed, so a crash in
   * between loses nothing. When the storage has no room for that, the offered copy stays until the changes are saved.
   *
   * @returns a promise that settles when the backup was merged or refused
   */
  async restoreBackup(): Promise<void> {
    await this.restoreOffer(this.pending[0]);
  }

  /**
   * Restores an offered backup.
   *
   * @param pending - the offer, or `undefined` for none
   * @param unasked - whether nobody asked for it: then it stays offered unless the server still holds the version the
   *   backup's changes began on
   * @returns a promise that settles when the backup was merged or refused
   */
  private async restoreOffer(pending: PendingOffer | undefined, unasked = false): Promise<void> {
    // A store holding a head alone offers no backups, and a whole backup is never merged into one: it would be saved
    // whole. Backups in the storage are left as they are.
    if (this.closed || pending === undefined || this.partsHeadOnly || !this.canEdit() || this.refuseReverting()) {
      return;
    }
    // The tab that wrote the backup may still be open and have written it anew since it was offered.
    const stored = readBackupAt(this.bridge.storage(), pending.key);
    const backup = stored ?? pending.backup;
    let rewritten = false;
    // The storage may hold anything: entries that are not a place are passed over.
    const kept = (Array.isArray(backup.held) ? backup.held : []).filter((entry) => Array.isArray(entry?.path));
    let base: unknown = backup.base;
    let mine: unknown = backup.mine;
    // The person's own version, with their values of the conflicts that waited: only a migration needs it.
    let own: unknown = mine;
    const sent = backup.unanswered ?? [];
    let sentContents: readonly unknown[] = sent.map((save) => (Object.hasOwn(save, "content") ? save.content : mine));
    const migrated = backup.dataVersion < this.dataVersion;
    if (migrated) {
      own = ownVersionOf(backup);
      const results = await Promise.all([base, mine, own, ...sentContents].map((content) => this.migrate(content, backup.dataVersion)));
      const contents: unknown[] = [];
      for (const [index, result] of results.entries()) {
        // Only the person's own content must migrate; what an earlier save held is passed over when it never can.
        if (index >= 3 && result.kind === "problem" && result.problem !== "network" && result.problem !== "server") {
          contents.push(FAULT);
          continue;
        }
        if (result.kind === "problem") {
          this.restoreFailed(result.message);
          return;
        }
        if (result.dataVersion !== this.dataVersion) {
          this.restoreFailed(`data version ${result.dataVersion} instead of ${this.dataVersion}`);
          return;
        }
        contents.push(result.content);
      }
      [base, mine, own, ...sentContents] = contents;
    }
    // The backup meets saved content only: what the person changed since is saved first, so that every place the
    // backup conflicts with holds a saved value, as at any other conflict.
    await this.flush();
    // The backup meets the newest content, read first: what it is merged against must be what the server holds, or a
    // place someone filled meanwhile would look as if it had been removed.
    await this.exclusive(async () => {
      const fresh = await this.read(this.baseVersion);
      if (fresh.kind === "read") {
        this.mergeRead(fresh.read);
      }
      if (this.closed || !this.pending.some((offer) => offer.key === pending.key) || !this.canEdit()) {
        return;
      }
      // The page that wrote the backup may have saved everything in it after all, a save it sent before closing being
      // stored late, and then removed it. Its changes are in the content already; merged again from the backup's
      // older base they would take back what others decided since, unseen. The offer ends.
      const now = readBackupAt(this.bridge.storage(), pending.key);
      if (now === null) {
        this.pending = this.pending.filter((offer) => offer.key !== pending.key);
        this.emit();
        return;
      }
      // Written anew meanwhile, it is restored as it is now.
      rewritten = !deepEqual(now, stored);
      if (rewritten) {
        return;
      }
      // Somebody may have settled on what is saved since, even where it looks the same: then the person decides.
      if (unasked && (fresh.kind === "problem" || this.baseVersion !== backup.baseVersion)) {
        return;
      }
      // A restore is a change like any other: while a conflict waits, it could put the backup's older value in the
      // place of the one the person holds. It is refused until they decide, and the backup stays offered.
      const open = this.conflicts[0];
      if (open !== undefined) {
        this.tellLocked(open, true);
        return;
      }
      // Changes that could not be saved (offline, in review) would meet the backup as if they were someone else's. While
      // the server cannot be read, in content older than what the backup's changes began on, something taken back since
      // would look as if it was settled; what the server holds is taken as it is, also after it was put back.
      if (this.dirty || (fresh.kind === "problem" && this.baseVersion < backup.baseVersion)) {
        this.restoreFailed(this.failure?.message ?? storeText(this.bridge, "failedServer"));
        return;
      }
      const parsedBase = this.parse(base);
      const parsedMine = this.parse(mine);
      const parsedOwn = migrated ? this.parse(own) : parsedMine;
      // A save that cannot be read is passed over: it only helps to recognize what is stored, and the changes matter more.
      const saves = sent
        .map((save, index) => ({ content: this.readable(sentContents[index]), id: save.id, version: backup.baseVersion, open: true }))
        .filter((save) => save.content !== FAULT);
      if (parsedBase === FAULT || parsedMine === FAULT || parsedOwn === FAULT) {
        return;
      }
      this.pending = this.pending.filter((offer) => offer.key !== pending.key);
      const before = this.content;
      // The backup's changes meet the content as a save meets newer content: what both changed, the person decides.
      // A save the earlier page got no answer to may be in that content by now, and is then an earlier state of the
      // person's own content; one that may still arrive is this store's to settle from here on. Where somebody else's
      // save is the only one since, none of them was stored: the same change there is that person's. After several,
      // nothing tells whether one of them was stored.
      // A server that returns no ids names the save by its author and exact content, as at any read, and only as the
      // version right after the backup's: a later one of the same content may be a change from another tab.
      const { saveId, updatedBy, version } = this.summary;
      const settled = typeof saveId === "string"
        ? saves.findIndex((save) => save.id === saveId)
        : updatedBy !== null && this.isSelf(updatedBy) && version === backup.baseVersion + 1 ? saves.findIndex((save) => deepEqual(save.content, this.base)) : -1;
      const contents = saves.map((save) => save.content);
      const result = settled >= 0
        ? this.mergeStates(contents[settled], [...contents.slice(settled + 1), parsedMine], before)
        : this.mergeUnsettled(parsedBase, this.baseVersion <= backup.baseVersion + 1 ? [] : contents, parsedMine, before);
      this.unanswered = [...saves, ...this.unanswered];
      if (result.value !== before) {
        this.content = result.value;
        this.history.record(before, result.value, storeText(this.bridge, "restoreLabel"), null, this.bridge.clock.now());
        this.history.endRun();
        this.mergedSinceAck = true;
        const problems = this.validate(this.content);
        if (problems.length > 0) {
          this.review = { problems, rejection: null };
        }
      }
      // A new conflict names the newest save's author, unless that is this person.
      const editor = this.summary.updatedBy !== null && !this.isSelf(this.summary.updatedBy) ? this.summary.updatedBy : null;
      for (const conflict of result.conflicts) {
        this.holdMerged(conflict, parsedMine, parsedBase, editor);
      }
      // The conflicts the backup kept are held again with who they named. After a migration their places are found
      // again as the places where the person's migrated version differs from the migrated content.
      const waiting = migrated
        ? diff(parsedMine, parsedOwn).map((path) => ({ path, mine: valueAt(parsedOwn, path), by: null, order: undefined, added: undefined, refused: false }))
        : kept.map((entry) => ({ path: entry.path, mine: entry.mine, by: entry.by ?? null, order: entry.order, added: entry.added, refused: entry.refused === true }));
      for (const entry of waiting) {
        const conflict = {
          path: entry.path,
          mine: entry.mine,
          origin: valueAt(parsedBase, entry.path),
          by: entry.by,
          ...(entry.order === undefined ? {} : { order: entry.order }),
          ...(entry.added === undefined ? {} : { added: entry.added }),
          ...(entry.refused ? { refused: true as const } : {}),
        };
        // What the place was in may be gone by now: the conflict is then about the removed thing, as the backup had it.
        if (!this.holdRemoved(conflict, parsedMine, editor)) {
          this.hold(conflict.path, conflict.mine, conflict.origin, conflict.by, conflict.order, conflict.added, parsedOwn, entry.refused);
        }
      }
      this.restored.set(pending.key, now);
      this.contentChanged();
      this.writeBackupNow();
    });
    if (rewritten) {
      await this.restoreOffer(this.pending.find((offer) => offer.key === pending.key), unasked);
    }
  }

  /**
   * Discards the newest offered backup and removes it from the storage.
   *
   * @remarks
   * The tab that wrote it may still be open and have written it anew since it was offered. What it holds beyond the
   * offered changes nobody decided about, so it stays and is offered in its place.
   */
  discardBackup(): void {
    const pending = this.pending[0];
    if (this.closed || pending === undefined) {
      return;
    }
    this.pending = this.pending.slice(1);
    const stored = readBackupAt(this.bridge.storage(), pending.key);
    if (stored === null || coveredBy(stored, pending.backup)) {
      this.endOffered(pending.key);
    } else {
      this.findBackups(false);
    }
    this.emit();
  }

  /**
   * Writes the backup now.
   *
   * @param reason - why the changes are left unsaved; by default the reason given last
   */
  backup(reason?: BackupReason): void {
    if (this.closed) {
      return;
    }
    this.cancelBackup?.();
    this.cancelBackup = null;
    this.writeBackupNow(reason);
  }

  /**
   * Counts a mounted view, which turns on the periodic re-read.
   *
   * @returns a function that counts the view as unmounted and saves; calling it twice does nothing
   */
  attachView(): () => void {
    this.views++;
    this.startRefreshTimer();
    this.listenForChanges();
    let attached = true;
    return () => {
      if (!attached) {
        return;
      }
      attached = false;
      this.views--;
      if (this.views === 0) {
        this.cancelRefresh?.();
        this.cancelRefresh = null;
        this.stopChanges?.();
        this.stopChanges = null;
        this.cancelLiveRead?.();
        this.cancelLiveRead = null;
        this.liveWaitingSince = null;
      }
      void this.flush();
    };
  }

  /**
   * Listens on the live channel, while a view is mounted, for saves and other changes made outside it, and re-reads
   * the document when one is announced; a person then sees another's saved change within moments instead of at the
   * next periodic re-read. A document read with its head alone is left to its parts store, which hears the same
   * announcements for its parts.
   */
  private listenForChanges(): void {
    if (this.closed || this.stopChanges !== null || this.views === 0 || this.partsHeadOnly) {
      return;
    }
    const subscribe = this.bridge.live?.()?.subscribeChanges;
    if (subscribe === undefined) {
      return;
    }
    this.stopChanges = subscribe(this.projectId, this.documentId, () => {
      if (this.closed || this.views === 0) {
        return;
      }
      // Saves announced close together are read once, a typing pause after the last: several people saving in turn
      // cost each viewer one read per pause, not one per save. However often they come, the read waits no longer
      // than a save waits for its first change, so a busy session is still seen within seconds.
      const now = this.bridge.clock.now();
      this.liveWaitingSince ??= now;
      const delay = Math.max(0, Math.min(this.timing.quietMs, this.liveWaitingSince + this.timing.maxDelayMs - now));
      this.cancelLiveRead?.();
      this.cancelLiveRead = this.bridge.clock.schedule(() => {
        this.cancelLiveRead = null;
        this.liveWaitingSince = null;
        if (!this.closed && this.views > 0) {
          void this.reread();
        }
      }, delay);
    });
  }

  /**
   * Returns the error the type's options threw, which `useDocument` rethrows for the view's error boundary.
   *
   * @returns the error holder, or `null`
   */
  fault(): { readonly error: unknown } | null {
    return this.faultValue;
  }

  /**
   * Forgets the fault and re-reads the document.
   *
   * @returns a promise that settles when the re-read finished
   */
  clearFault(): Promise<void> {
    if (this.faultValue !== null) {
      this.faultValue = null;
      this.emit();
    }
    return this.refresh();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // TabMember

  /**
   * Tells whether there are unsaved changes.
   *
   * @returns `true` while changes are unsaved or a conflict waits for the person's decision
   */
  isDirty(): boolean {
    return this.dirty || this.conflicts.length > 0;
  }

  /**
   * Gives the document up to another tab: saves once, backs up what is left and drops the local changes, which the
   * new owner offers as a backup.
   *
   * @remarks
   * When the other tab stopped waiting and owns the document already, nothing more is saved: the person may have
   * restored this tab's backup there and taken it back, and a save from here would bring it back unseen. Only changes
   * the browser cannot keep in a backup are saved even then, because they would be lost otherwise.
   *
   * @returns a promise that settles when the store is ready to turn read-only
   */
  async yieldOwnership(): Promise<void> {
    await this.flush();
    // What the person typed while that save was on its way starts another one. Its answer has to come before the
    // local content is dropped: arriving after, it would meet the dropped content as a change of the person's that
    // takes the saved value back, and the tab would stay behind the server for good.
    while (this.saveTask !== null) {
      await this.saveTask;
    }
    if (this.isDirty()) {
      this.writeBackupNow("otherTab");
    }
    this.clearTimers();
    this.content = this.base;
    // Saves that got no answer are the new owner's to recognize now, through the backup: remembered here, a read that
    // brings one would be merged through it as if the dropped content were a change of the person's that removes it.
    this.unanswered = [];
    this.conflicts = [];
    this.history.clear();
    this.review = null;
    this.failure = null;
    this.mergedSinceAck = false;
    this.pending = [];
    // What was restored and is not saved stays in its backup, for the new owner to offer.
    this.restored.clear();
    this.recomputeDirty();
    this.emit();
  }

  /**
   * Learns that the ownership changed.
   *
   * @param ownership - the new ownership
   */
  ownershipChanged(ownership: DocumentOwnership): void {
    if (this.closed) {
      return;
    }
    if (ownership === "otherTab") {
      this.clearTimers();
      this.cancelOffer?.();
      this.cancelOffer = null;
      // The offers stay in the storage, for the tab that owns the document now.
      this.pending = [];
      this.emit();
      return;
    }
    // A new stretch of ownership writes a new slot, so the backup this tab left when it gave the document up stays
    // offerable and is never overwritten.
    const left = this.backedUp === null || this.beyondOffered ? null : this.ownKey();
    this.beyondOffered = false;
    this.slot = newSlot(this.services.tabs.tabId);
    this.backedUp = null;
    this.backupReason = "crash";
    this.emit();
    void this.refresh();
    this.findBackups(false);
    if (left !== null) {
      // Nobody decided about what this tab had to leave behind, so it goes on where it was, unless something was saved since.
      void this.restoreOffer(this.pending.find((offer) => offer.key === left), true);
    }
    this.scheduleSave();
    this.startRefreshTimer();
  }

  /**
   * Learns that the ownership assumed on opening is confirmed, and looks for backups.
   */
  ownershipConfirmed(): void {
    if (this.closed) {
      return;
    }
    this.findBackups(true);
  }

  /**
   * Learns that the owning tab saved, or that the person decided there about a backup.
   */
  ownerSaved(): void {
    // The changes this tab left behind may be decided about.
    this.emit();
    void this.refresh();
  }

  /**
   * Learns that another tab released the document while this one owns it, and looks for the backup it may have left.
   */
  peerReleased(): void {
    if (!this.closed) {
      this.findBackups(false);
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // What the registry uses beyond the contract

  /**
   * Adopts a document type when the store was opened without one, and parses the content with it.
   *
   * @param type - the type
   */
  adoptType(type: DocumentTypeRef<unknown>): void {
    if (this.type !== null || this.closed) {
      return;
    }
    this.type = type;
    const base = this.parse(this.base);
    const content = this.content === this.base ? base : this.parse(this.content);
    if (base === FAULT || content === FAULT) {
      return;
    }
    this.base = base;
    this.content = content;
    this.recomputeDirty();
    this.emit();
  }

  /**
   * Takes a newer read the shell made, as a re-read would: at once when nothing is in flight, otherwise after the
   * saves and reads before it, and only if it is still newer then.
   *
   * @param read - the shell's read
   */
  acceptSeed(read: DocumentRead): void {
    if (this.closed || read.summary.version <= this.baseVersion) {
      return;
    }
    const apply = (): void => {
      if (this.closed || read.summary.version <= this.baseVersion) {
        return;
      }
      if (this.mergeRead(read)) {
        this.scheduleSave();
      }
    };
    if (this.busy === 0) {
      apply();
    } else {
      void this.exclusive(async () => apply());
    }
  }

  /**
   * Retries after the user signed in again or the shell asks to resume.
   *
   * @remarks
   * When another user signed in, nothing is saved under that user's name: the changes stay in the backup of the user
   * the store was opened for, and the store stays read-only until the shell closes it.
   */
  resume(): void {
    if (this.closed) {
      return;
    }
    if (this.bridge.currentUser().username !== this.username) {
      if (!this.foreignUser) {
        this.writeBackupNow();
        this.foreignUser = true;
        this.clearTimers();
        this.emit();
      }
      return;
    }
    const wasSignedOut = this.signedOut;
    this.signedOut = false;
    if (this.failure !== null) {
      this.cancelRetry?.();
      this.cancelRetry = null;
    }
    this.emit();
    if (wasSignedOut) {
      void this.refresh();
    }
    if (this.dirty) {
      this.trigger();
    }
  }

  /**
   * Keeps a closing store open, because the document was opened again before the close finished.
   */
  cancelClose(): void {
    if (!this.closed) {
      this.closeGeneration++;
    }
  }

  /**
   * Tells whether the store was closed.
   *
   * @returns `true` once `close` finished
   */
  isClosed(): boolean {
    return this.closed;
  }

  /**
   * Saves once and closes the store, unless `cancelClose` or another `close` came in the meantime.
   *
   * @remarks
   * Without the save the store closes at once; the unsaved changes go to the backup as after a failed save.
   *
   * @param save - whether to make the one save attempt first
   * @returns a promise that settles when the store is closed, or the close was overtaken
   */
  async close(save = true): Promise<void> {
    if (this.closed) {
      return;
    }
    const generation = ++this.closeGeneration;
    if (save) {
      await this.flush();
    }
    if (this.closed || generation !== this.closeGeneration) {
      return;
    }
    if (this.isDirty()) {
      this.writeBackupNow("closed");
    }
    this.closed = true;
    this.stopChanges?.();
    this.stopChanges = null;
    this.cancelLiveRead?.();
    this.cancelLiveRead = null;
    this.liveWaitingSince = null;
    this.clearTimers();
    this.cancelRefresh?.();
    this.cancelRefresh = null;
    this.cancelOffer?.();
    this.cancelOffer = null;
    for (const stop of this.unsubscribe) {
      stop();
    }
    this.membership.leave();
    this.emit();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // The handle's operations

  /**
   * Applies a change of a view.
   *
   * @param update - computes the next content
   * @param label - the undo label, or `null`
   * @param coalesce - the joining key, or `null`
   * @param restore - whether the change writes back a value from the content history; it is then saved at once and
   *   labeled as a restore
   * @param decided - whether the change decides against a value another person saved meanwhile; the next save then
   *   carries a decision's id, and whoever's saved value it replaces is told
   * @returns what became of the change; only `applied` changed the content
   */
  private change(update: (current: unknown) => unknown, label: string | null, coalesce: string | null, restore = false, decided = false): ChangeOutcome {
    if (this.partsHeadOnly) {
      // A whole save of the head alone would remove every part; the parts hooks change such a document.
      console.warn(
        `Parison: useDocument().change was called on the document ${this.documentId}, which is stored in parts and was `
          + "opened with its head alone, so the change is ignored. Change the head and parts with useDocumentParts "
          + "(want, change), grid layers with useGrid and object layers with useObjectSet; read the head with "
          + "useDocument().content.head.",
      );
      return "readOnly";
    }
    if (!this.canEdit()) {
      return "readOnly";
    }
    if (this.refuseReverting()) {
      return "readOnly";
    }
    const before = this.content;
    const after = update(before);
    if (after === before) {
      return "unchanged";
    }
    // A conflict locks what it is in until the person decides it: a change that touches it is refused, with why.
    if (this.refuseLocked(before, after)) {
      return "locked";
    }
    this.content = after;
    this.history.record(before, after, label, coalesce, this.bridge.clock.now());
    if (decided) {
      this.decisionPending = true;
    }
    if (restore) {
      this.restoreCount++;
      this.history.endRun();
    }
    this.reviewAfterOwnChange();
    this.contentChanged();
    if (restore && this.cancelRetry === null) {
      this.trigger();
    }
    return "applied";
  }

  /**
   * Undoes the latest own change.
   *
   * @returns `false` when nothing was undone, so the shell says nothing
   */
  private undo(): boolean {
    if (!this.canEdit() || this.refuseReverting()) {
      return false;
    }
    // A step that changed a locked element, or would change one now, is refused and stays to undo after the decision.
    const preview = this.history.previewUndo(this.content);
    if (preview === null || this.refuseLocked(preview.from, preview.to) || this.refuseLocked(this.content, preview.content)) {
      return false;
    }
    const before = this.content;
    const label = this.history.undoLabel;
    const outcome = this.history.undo(before);
    if (outcome === null) {
      return false;
    }
    if (outcome.step !== undefined) {
      return this.stepMoved("undoLeftAlone", label, outcome.step);
    }
    this.skippedNotice("undoSkipped", outcome.skipped);
    // A step that changes nothing (everything it touched was changed by others since) is told as skipped, not as
    // done, and nothing is saved for it.
    if (outcome.content === before || deepEqual(outcome.content, before)) {
      this.emit();
      return false;
    }
    this.applyHistory(outcome.content, outcome.merged);
    return true;
  }

  /**
   * Redoes the latest undone change.
   *
   * @returns `false` when nothing was redone
   */
  private redo(): boolean {
    if (!this.canEdit() || this.refuseReverting()) {
      return false;
    }
    const preview = this.history.previewRedo(this.content);
    if (preview === null || this.refuseLocked(preview.from, preview.to) || this.refuseLocked(this.content, preview.content)) {
      return false;
    }
    const before = this.content;
    const label = this.history.redoLabel;
    const outcome = this.history.redo(before);
    if (outcome === null) {
      return false;
    }
    if (outcome.step !== undefined) {
      return this.stepMoved("redoLeftAlone", label, outcome.step);
    }
    this.skippedNotice("redoSkipped", outcome.skipped);
    // A step that changes nothing (everything it touched was changed by others since) is told as skipped, not as
    // done, and nothing is saved for it.
    if (outcome.content === before || deepEqual(outcome.content, before)) {
      this.emit();
      return false;
    }
    this.applyHistory(outcome.content, outcome.merged);
    return true;
  }

  /**
   * Ends the undo or redo of a step the content does not hold: nothing is to save, and one that was left alone is told.
   *
   * @param key - the text for a step that was left alone; `<key>Unnamed` is the one for a step without a label
   * @param label - the step's label, or `null`
   * @param step - what became of the step
   * @returns whether the step was done
   */
  private stepMoved(key: "undoLeftAlone" | "redoLeftAlone", label: string | null, step: "done" | "leftAlone"): boolean {
    if (step === "leftAlone") {
      const message = label === null ? storeText(this.bridge, `${key}Unnamed`) : storeText(this.bridge, key, { step: label });
      this.bridge.toast({ kind: "info", message });
    }
    this.emit();
    return step === "done";
  }

  /**
   * Takes the content an undo or a redo computed, and checks it when it merged others' changes.
   *
   * @param content - the content the history computed
   * @param merged - whether the content differs from both the entry and the current content
   */
  private applyHistory(content: unknown, merged: boolean): void {
    this.content = content;
    this.reviewAfterOwnChange();
    if (merged && this.review === null) {
      const problems = this.validate(content);
      if (problems.length > 0) {
        this.review = { problems, rejection: null };
        this.cancelSaveTimers();
      }
    }
    this.contentChanged();
    // Another tab may be taking the document over with the backup: what is undone must not come back through it.
    this.writeBackupNow();
  }

  /**
   * Saves now.
   *
   * @returns a promise of the save state after the attempt
   */
  private async flush(): Promise<SaveState> {
    // Typing still held in a field goes into the content first, before anything waits.
    this.flushDrafts();
    while (this.saveTask !== null) {
      await this.saveTask;
    }
    if (this.canSave() && this.dirty) {
      this.cancelRetry?.();
      this.cancelRetry = null;
      await this.startSave();
    }
    // The header's Retry calls this: the parts store's unsaved or failed parts go again too.
    if (this.partsSaveState !== null && this.partsSaveState.status !== "saved" && this.partsFlush !== null) {
      await this.partsFlush();
    }
    return this.saveState();
  }

  /**
   * Drops the local changes and reloads the server's content; a read-only tab, which has no changes, only re-reads.
   *
   * @returns a promise that settles when the server's content is shown
   */
  private async revert(): Promise<void> {
    if (this.closed) {
      return;
    }
    if (this.membership.ownership() !== "owner") {
      await this.refresh();
      return;
    }
    this.clearTimers();
    // From here on the person's changes are given up: nothing more is taken until the server's content is there.
    this.reverting++;
    await this.exclusive(async () => {
      const result = await this.read(null).finally(() => {
        this.reverting--;
      });
      if (result.kind === "read") {
        if (result.read.summary.dataVersion !== this.dataVersion) {
          this.readOnly.set("moduleUpdated", null);
        } else {
          const theirs = this.parse(result.read.content);
          if (theirs !== FAULT && result.read.summary.version >= this.baseVersion) {
            this.base = shareStructure(this.base, theirs);
            this.baseVersion = result.read.summary.version;
            this.adoptSummary(result.read.summary);
          }
        }
      } else if (result.kind === "problem") {
        this.applyProblem(result, "read");
      }
      this.content = this.base;
      this.conflicts = [];
      // A save that got no answer and is stored after all is then the server's content like any other: the person
      // dropped what they had, they did not ask for the older state to be written again.
      this.unanswered = [];
      this.history.clear();
      this.review = null;
      this.failure = null;
      this.retryCount = 0;
      this.mergedSinceAck = false;
      this.recomputeDirty();
      this.removeOwnBackup();
      this.removeRestored();
      this.emit();
    });
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Saving

  /**
   * Runs a task after every earlier save, read and seed.
   *
   * @param task - the task
   * @returns a promise of the task's end; it never rejects
   */
  private exclusive(task: () => Promise<void>): Promise<void> {
    this.busy++;
    const run = this.chain
      .then(task)
      .catch((error: unknown) => {
        this.setFault(error);
      })
      .finally(() => {
        this.busy--;
      });
    this.chain = run;
    return run;
  }

  /**
   * Starts a save, or marks that one more is due when one is in flight.
   */
  private trigger(): void {
    if (this.saveTask !== null) {
      this.saveAgain = true;
      return;
    }
    if (this.canSave() && this.dirty) {
      void this.startSave();
    }
  }

  /**
   * Queues a save.
   *
   * @returns the save's promise
   */
  private startSave(): Promise<void> {
    const task = this.exclusive(() => this.performSave()).finally(() => {
      if (this.saveTask === task) {
        this.saveTask = null;
      }
      if (this.saveAgain) {
        this.saveAgain = false;
        this.trigger();
      }
    });
    this.saveTask = task;
    return task;
  }

  /**
   * Sends the content, and re-reads and merges after a version conflict.
   *
   * @returns a promise that settles when the attempt ended
   */
  private async performSave(): Promise<void> {
    for (let attempt = 0; attempt < CONFLICT_ATTEMPTS; attempt++) {
      if (this.closed || !this.canSave() || !this.dirty || this.leftToNewOwner()) {
        return;
      }
      this.cancelQuiet?.();
      this.cancelQuiet = null;
      this.cancelMax?.();
      this.cancelMax = null;
      this.history.endRun();
      const sent = this.content;
      const version = this.baseVersion;
      const restores = this.restoreCount;
      this.saving = true;
      this.emit();
      let result: SaveResult;
      let saveId = "";
      const earlier = this.unanswered;
      try {
        // The same content sent again goes under the id it had, so the server can answer "stored already".
        // A decision stays one until a save carrying it is stored, also through a merge after a version conflict.
        saveId = earlier.find((save) => save.content === sent)?.id ?? (this.decisionPending ? `${DECISION_SAVE_PREFIX}${newSaveId()}` : newSaveId());
        this.unanswered = [...earlier.filter((save) => save.id !== saveId).slice(-UNANSWERED_LIMIT + 1), { content: sent, id: saveId, version, open: true }];
        result = await this.save(sent, restores > this.settledRestores ? "restore" : undefined, saveId);
      } finally {
        this.saving = false;
      }
      if (result.kind === "saved") {
        if (saveId.startsWith(DECISION_SAVE_PREFIX)) {
          this.decisionPending = false;
        }
        this.settledRestores = Math.max(this.settledRestores, restores);
        this.acceptSaved(sent, result.read);
        return;
      }
      if (result.problem !== "version-conflict") {
        // Whatever came back instead of an answer of the document's own (a timeout, an error of something on the way),
        // the save may have been stored; remembering one that was not costs nothing. One the server refused leaves
        // nothing to save when the person took its changes back, unless it was sent before without an answer.
        const reopened = earlier.some((save) => save.id === saveId && save.open);
        if (result.problem === "write-refused") {
          // A refusal says nothing was stored: the save is no one that may have arrived, unless the same id was sent
          // before without an answer. The decision it carried was not made either, and the next save is no decision.
          if (!reopened) {
            this.unanswered = this.unanswered.filter((save) => save.id !== saveId);
          }
          if (saveId.startsWith(DECISION_SAVE_PREFIX)) {
            this.decisionPending = false;
          }
        } else if (result.problem !== "network" && result.problem !== "server" && !reopened) {
          this.unanswered = this.unanswered.map((save) => (save.id === saveId ? { ...save, open: false } : save));
        }
        this.recomputeDirty();
        this.endBackup();
        this.applyProblem(result, "save");
        return;
      }
      // Refused as outdated, this save is not stored; one sent before under the same id may be.
      this.unanswered = earlier;
      this.recomputeDirty();
      this.endBackup();
      this.saving = true;
      let read: ReadResult;
      try {
        read = await this.read(null);
      } finally {
        this.saving = false;
      }
      if (read.kind === "problem") {
        this.applyProblem(read, "save");
        return;
      }
      if (read.kind === "unchanged" || !this.mergeRead(read.read)) {
        this.emit();
        return;
      }
    }
    this.fail(storeText(this.bridge, "failedServer"), true);
  }

  /**
   * Takes a successful save.
   *
   * @param sent - the content that was sent
   * @param read - the stored document
   */
  private acceptSaved(sent: unknown, read: DocumentRead): void {
    const parsed = this.parse(read.content);
    if (parsed === FAULT) {
      return;
    }
    this.failure = null;
    this.retryCount = 0;
    this.unanswered = [];
    if (read.summary.version < this.baseVersion) {
      // A newer version arrived meanwhile and is the base already; it never moves back.
      this.recomputeDirty();
      this.emit();
      this.scheduleSave();
      return;
    }
    // The server's canonical form equals what was sent in the usual case; keep the sent objects then, so views keep
    // their memoized parts.
    const canonical = deepEqual(parsed, sent) ? sent : shareStructure(sent, parsed);
    this.rememberSaved(this.base, canonical);
    this.base = canonical;
    this.baseVersion = read.summary.version;
    const adopted = this.adoptSummary(read.summary);
    const previous = this.content;
    if (this.content === sent) {
      this.content = canonical;
    } else {
      // Changes made while the save was in flight, carried over onto the server's canonical form.
      const local = this.content;
      // A removal is no stronger than an edit: what was typed inside something the canonical form left out is kept.
      const merged = merge(sent, local, canonical, { prefer: "mine", removalWins: false, matchArray: this.matchArray, isOneValue: this.isOneValue }).value;
      this.content = merged;
      if (merged !== local && merged !== canonical && this.review === null) {
        const problems = this.validate(merged);
        if (problems.length > 0) {
          this.review = { problems, rejection: null };
          this.cancelSaveTimers();
        }
      }
    }
    // The canonical form can leave out what held a conflict's place, such as an object the save emptied. The conflict
    // then moves to that thing, as after a read that removed it, so "Keep mine" can still write the person's value.
    if (this.conflicts.length > 0 && this.content !== previous) {
      const open = this.conflicts;
      this.conflicts = [];
      for (const conflict of open) {
        if (!this.holdRemoved(conflict, previous, conflict.by)) {
          this.conflicts.push(conflict);
        }
      }
    }
    this.savedOver = { version: read.summary.version, editor: this.mergedSinceAck ? this.lastEditor : null };
    this.mergedSinceAck = false;
    this.recomputeDirty();
    if (adopted) {
      this.bridge.documentSaved(read.summary);
    }
    this.membership.announceSaved();
    this.endBackup();
    this.emit();
    this.scheduleSave();
  }

  /**
   * Merges a read whose version moved into the local content.
   *
   * @remarks
   * Unsaved changes are merged three ways with the base they started from. A place both sides changed differently is
   * held as a conflict for the person: the content takes the read's value there, so a save never writes over it unseen,
   * and the person's value waits in the conflict. Open conflicts follow the read: one whose place now holds the
   * person's value ends, the others show what the place holds now.
   *
   * @param read - the read
   * @returns `true` when saving may go on, `false` when the store now waits for review or became read-only
   */
  private mergeRead(read: DocumentRead): boolean {
    if (read.summary.dataVersion !== this.dataVersion) {
      this.dataVersionMoved();
      return false;
    }
    if (read.summary.version <= this.baseVersion) {
      if (this.adoptSummary(read.summary)) {
        this.emit();
      }
      return true;
    }
    const parsed = this.parse(read.content);
    if (parsed === FAULT) {
      return false;
    }
    this.adoptSummary(read.summary);
    const editor = read.summary.updatedBy;
    if (editor !== null && !this.isSelf(editor)) {
      this.lastEditor = editor;
    }
    // A save of this store that got no answer but was stored after all comes back as this person's own version: it is
    // the save's acknowledgement, never a change of someone else to merge against.
    // It is known by the id it was sent under, or, from a server that returns none, by its author and exact content.
    const own = typeof read.summary.saveId === "string"
      ? this.unanswered.find((save) => save.id === read.summary.saveId)
      : editor !== null && this.isSelf(editor) ? this.unanswered.find((save) => deepEqual(save.content, parsed)) : undefined;
    if (own !== undefined) {
      if (own.id.startsWith(DECISION_SAVE_PREFIX)) {
        this.decisionPending = false;
      }
      this.acceptSaved(own.content, read);
      return this.review === null;
    }
    const theirs = shareStructure(this.base, parsed);
    this.noticeReplaced(this.base, theirs, read.summary);
    // A save that got no answer may be part of what the read brought. Its content is therefore merged as what it is, an
    // earlier state of this person's content, and what the person did after it as changes made to that state: a move,
    // a removal or a value typed after such a save is then a change of the person's, never the older side of the
    // save's own content coming back.
    // Only saves sent for the version the store still stands on count: the others were answered by an earlier read.
    const earlier = this.unanswered.filter((save) => save.version === this.baseVersion).map((save) => save.content);
    // No save sent before this read can be stored after it: the version it was sent for is gone.
    this.unanswered = [];
    this.takenIn++;
    if (!this.dirty && earlier.length === 0) {
      this.base = theirs;
      this.baseVersion = read.summary.version;
      const previous = this.content;
      this.content = theirs;
      this.recomputeDirty();
      this.settleConflicts(editor, previous);
      this.emit();
      return true;
    }
    const mine = this.content;
    const before = this.base;
    // From a server that returns no ids, a single version since, by this person, is one of those saves in the server's
    // own form: nothing of anyone else is in it.
    const ownForm = typeof read.summary.saveId !== "string" && editor !== null && this.isSelf(editor) && read.summary.version === this.baseVersion + 1;
    this.base = theirs;
    this.baseVersion = read.summary.version;
    this.content = theirs;
    this.mergedSinceAck = true;
    const merged = ownForm ? this.mergeStates(before, [...earlier, mine], theirs) : this.mergeUnsettled(before, earlier, mine, theirs);
    this.content = merged.value;
    this.recomputeDirty();
    // New conflicts first: one around an open conflict takes the person's value of it in.
    for (const conflict of merged.conflicts) {
      this.holdMerged(conflict, mine, before, editor);
    }
    this.settleConflicts(editor, mine);
    if (this.dirty) {
      const problems = this.validate(this.content);
      if (problems.length > 0) {
        this.review = { problems, rejection: null };
        this.cancelSaveTimers();
        this.emit();
        return false;
      }
    }
    if (this.review !== null && this.review.rejection === null) {
      const problems = this.validate(this.content);
      this.review = problems.length > 0 ? { problems, rejection: null } : null;
    }
    this.endBackup();
    this.emit();
    return this.review === null;
  }

  /**
   * Merges the states the person's content went through, one after the other, into the other side's content.
   *
   * @param base - what the first state began on
   * @param states - the states in order, the person's content last; those before it are saves that may be stored
   * @param theirs - the other side's content
   * @returns the merged content with the other side's value at every conflict, and the conflicts
   */
  private mergeStates(base: unknown, states: readonly unknown[], theirs: unknown): { readonly value: unknown; readonly conflicts: readonly MergeConflict[] } {
    const found: MergeConflict[] = [];
    let value = theirs;
    let from = base;
    for (const state of states) {
      // A removal is no stronger than an edit here: someone who edited inside what the other removed decides as well.
      const result = merge(from, state, value, { prefer: "theirs", removalWins: false, matchArray: this.matchArray, isOneValue: this.isOneValue });
      value = result.value;
      // A place two states conflict at is one place to decide.
      found.push(...result.conflicts.filter((conflict) => !found.some((other) => samePath(other.path, conflict.path) && (other.kind === "order") === (conflict.kind === "order"))));
      from = state;
    }
    if (states.length === 1) {
      return { value, conflicts: found };
    }
    // A conflict's place holds the other side's value and nothing of the person's, whose whole value of the place
    // waits in the conflict: what an earlier state changed there without a conflict is not left behind in the
    // content, where the next read would meet it as a second, older value of the same place.
    for (const conflict of found) {
      if (conflict.kind !== "order") {
        value = putAt(value, conflict.path, valueAt(theirs, conflict.path));
      }
    }
    // The person's value is the one their content has now, whichever state met the other side's change first. A
    // place inside something the person removed since is decided with the removal, which is a conflict of its own.
    return { value, conflicts: found.filter((conflict) => conflict.path.length <= 1 || valueAt(from, conflict.path.slice(0, -1)) !== undefined) };
  }

  /**
   * Merges the person's content into the other side's while nothing tells whether one of their earlier saves is in it.
   *
   * @remarks
   * Where the other side holds what such a save wrote, it may be that save, which the person went on from, or someone
   * else's same change. Where the person took their change back since, the two readings give different contents, so
   * the person decides. Where they went on changing it, their newer value is what they want in either case, and every
   * other place merges without a decision too.
   *
   * @param base - what the person's changes began on
   * @param saves - the contents of the saves that may be stored, the oldest first
   * @param mine - the person's content
   * @param theirs - the other side's content
   * @returns the merged content with the other side's value at every conflict, and the conflicts
   */
  private mergeUnsettled(base: unknown, saves: readonly unknown[], mine: unknown, theirs: unknown): { readonly value: unknown; readonly conflicts: readonly MergeConflict[] } {
    const merged = this.mergeStates(base, [...saves, mine], theirs);
    if (saves.length === 0) {
      return merged;
    }
    let value = merged.value;
    const conflicts = [...merged.conflicts];
    const places: JsonPath[] = [];
    for (const each of diff(this.mergeStates(base, [mine], theirs).value, merged.value)) {
      const whole = this.wholeValuePath(each, base, mine, theirs);
      if (!places.some((place) => samePath(place, whole))) {
        places.push(whole);
      }
    }
    for (const path of places) {
      const [other, written] = [valueAt(theirs, path), valueAt(merged.value, path)];
      // Arrays with keys are listed for their order alone: their elements are places of their own.
      const key = Array.isArray(other) && Array.isArray(written) ? sharedKeyOf([other, written]) : null;
      const same = (left: unknown, right: unknown): boolean => (key === null ? deepEqual(left, right) : sameKeyOrder(left, right, key));
      const decided = merged.conflicts.some((conflict) => conflict.kind !== "order" && (samePath(path, conflict.path) || isInside(path, conflict.path)));
      // Something put back after a removal counts as taken back, also where it was changed since. An order is always
      // asked about: that it differs from the base does not tell which of its elements the person moved.
      const wentOn = key === null && other !== undefined && !same(valueAt(mine, path), valueAt(base, path));
      if (decided || wentOn || same(other, written) || same(other, valueAt(base, path))) {
        continue;
      }
      const last = path.at(-1);
      value = key === null
        ? putAt(value, path, other, typeof last === "object" ? keysOf(valueAt(theirs, path.slice(0, -1)), last.key ?? "id") : undefined)
        : reorderAt(value, path, other, key);
      conflicts.push(key === null ? { path, kind: "edit", winner: "theirs" } : { path, kind: "order", key, winner: "theirs" });
    }
    return { value, conflicts };
  }

  /**
   * Lifts a place to the outermost object the document type calls one value, so that the two readings of a save
   * without an answer are decided for the whole value and never mixed field by field. A document type without
   * `isOneValue` has no such object, and the place stays as it is.
   *
   * @param path - the place
   * @param base - what the person's changes began on
   * @param mine - the person's content
   * @param theirs - the other side's content
   * @returns the place of the outermost whole value that holds it, or the place itself
   */
  private wholeValuePath(path: JsonPath, base: unknown, mine: unknown, theirs: unknown): JsonPath {
    for (let length = 0; length < path.length; length++) {
      const [outer, mineAt, theirsAt] = [path.slice(0, length), valueAt(mine, path.slice(0, length)), valueAt(theirs, path.slice(0, length))];
      if (isJsonObject(mineAt) && isJsonObject(theirsAt) && this.isOneValue(outer, { base: valueAt(base, outer), mine: mineAt, theirs: theirsAt })) {
        return outer;
      }
    }
    return path;
  }

  /**
   * Takes a summary unless the store knows a newer one.
   *
   * @param summary - the summary
   * @returns `true` when it was taken
   */
  private adoptSummary(summary: DocumentSummaryView): boolean {
    if (summary.version < this.summary.version) {
      return false;
    }
    this.summary = summary;
    return true;
  }

  /**
   * Reacts to a refused request.
   *
   * @param problem - the problem
   * @param operation - whether the request was a save or a re-read
   */
  private applyProblem(problem: ProblemResult, operation: "save" | "read"): void {
    switch (problem.problem) {
      case "data-version":
        this.dataVersionMoved();
        return;
      case "migration-failed":
      case "module-missing":
        this.becomeReadOnly("moduleUnavailable", problem.message);
        return;
      case "gone":
        // Nothing can be saved or restored into a document that is gone, so nothing is offered; but it may come back
        // out of the trash, so the person's backups stay where they are and are offered again then. Typing still held
        // in a field joins the content first: a read-only document would refuse it, and it would be on no page.
        if (this.canEdit()) {
          this.flushDrafts();
        }
        this.writeBackupNow();
        this.readOnly.set("gone", problem.message);
        this.cancelSaveTimers();
        this.cancelBackup?.();
        this.cancelBackup = null;
        this.pending = [];
        this.emit();
        return;
      case "forbidden":
        // An expired XSRF token answers 403 too: the changes stay editable and are retried, and only refreshed
        // permissions that no longer allow editing make the store read-only.
        this.bridge.refreshPermissions(this.projectId);
        if (operation === "read") {
          return;
        }
        this.writeBackupNow();
        this.fail(storeText(this.bridge, "failedForbidden"), true, problem.retryAfterMs);
        return;
      case "write-refused":
        if (operation === "read") {
          return;
        }
        this.holdRefused(problem);
        return;
      case "unauthenticated":
        if (!this.signedOut) {
          this.signedOut = true;
          this.cancelSaveTimers();
          this.writeBackupNow();
          this.bridge.sessionExpired();
        }
        this.emit();
        return;
      case "rejected": {
        if (operation === "read") {
          return;
        }
        // What the type's own rules find wrong is shown with its places, so the person can repair it: after a merge,
        // and also when their own changes broke a rule (two equal keys), which only the server's refusal tells.
        const problems = this.validate(this.content);
        if (this.mergedSinceAck || problems.length > 0) {
          this.review = { problems, rejection: problem.message };
          this.cancelSaveTimers();
          this.emit();
        } else {
          this.fail(storeText(this.bridge, "failedRejected", { detail: problem.message }), false);
        }
        return;
      }
      case "version-conflict":
      case "network":
      case "server":
        if (operation === "read") {
          // A failed re-read changes nothing; the next one tries again.
          return;
        }
        this.fail(storeText(this.bridge, problem.problem === "network" ? "failedNetwork" : "failedServer"), true, problem.retryAfterMs);
        return;
    }
  }

  /**
   * Keeps the person's values the server refused to store because a rule narrows who may change their places, and
   * saves the rest again.
   *
   * @remarks
   * Each refused place is held like a conflict marked as refused: the content takes the saved value there, so the
   * next save leaves the place alone, and the person's value waits for their decision, in the backup as well. What
   * the person removed is held whole at the outermost removed place and put back at its position. A
   * refusal that names no place the store can find keeps everything as it is and stops saving: nothing the person
   * typed is dropped either way, and they are told why.
   *
   * @param problem - the `write-refused` problem
   */
  private holdRefused(problem: ProblemResult): void {
    let held = 0;
    for (const change of problem.refused ?? []) {
      if (!("path" in change)) {
        continue;
      }
      let path: JsonPath;
      try {
        path = parseHistoryPath(change.path);
      } catch {
        continue;
      }
      // A place the stored document does not have at all, such as a field of an object the person added, is held
      // whole at the outermost new place: putting "nothing" back field by field would leave an empty object behind,
      // and the next save would store it. The other fields of the same object then find it held already.
      // The same holds for what the person removed: the leaves the server names below a removed cell or row cannot be
      // put back under a parent the content lacks, so the removed thing is held whole.
      while (path.length > 1 && (valueAt(this.base, path.slice(0, -1)) === undefined || valueAt(this.content, path.slice(0, -1)) === undefined)) {
        path = path.slice(0, -1);
      }
      if (this.conflicts.some((conflict) => conflict.refused === true && isInside(path, conflict.path))) {
        continue;
      }
      const mine = valueAt(this.content, path);
      const saved = valueAt(this.base, path);
      if (deepEqual(mine, saved)) {
        continue;
      }
      const before = this.content;
      // An element put back goes to the place it had among the saved ones.
      const last = path.at(-1);
      const content = putAt(before, path, saved, typeof last === "object" ? keysOf(valueAt(this.base, path.slice(0, -1)), last.key ?? "id") : undefined);
      if (!deepEqual(valueAt(content, path), saved)) {
        continue;
      }
      this.content = content;
      const count = this.conflicts.length;
      this.hold(path, mine, saved, null, undefined, undefined, before, true);
      if (this.conflicts.length === count && !this.conflicts.some((conflict) => isInside(path, conflict.path))) {
        // Nothing was held: the place goes back to the person's value rather than losing it.
        this.content = before;
        continue;
      }
      held++;
    }
    if (held === 0) {
      this.fail(storeText(this.bridge, "failedRefused", { detail: problem.message }), false);
      return;
    }
    this.failure = null;
    this.retryCount = 0;
    this.recomputeDirty();
    this.writeBackupNow();
    const first = this.conflicts.find((conflict) => conflict.refused === true);
    this.bridge.toast({
      kind: "info",
      message: storeText(this.bridge, held === 1 ? "refusedHeld" : "refusedHeldMany", {
        count: held - 1,
        place: first === undefined ? "" : this.describe(first.path, this.withConflicts()),
      }),
      action: {
        label: storeText(this.bridge, "showConflicts"),
        run: () => {
          this.conflictRequest++;
          this.emit();
        },
      },
    });
    this.emit();
    this.trigger();
  }

  /**
   * Tells whether the person may change this document by their role and by the rules of its module: a module rule
   * that lets them only read it makes the store read-only, keeping what they typed, like a lowered role.
   *
   * @returns `true` when editing is allowed
   */
  private mayEdit(): boolean {
    if (!this.bridge.permissions(this.projectId).canEdit) {
      return false;
    }
    const access = this.bridge.effectiveAccess?.(this.projectId)?.modules[this.summary.module]?.access;
    return access === undefined || access === "CHANGE";
  }

  /**
   * Returns the values of the module's scopes a change at a place touches, by the type's `scopes` option.
   *
   * @param path - the place
   * @returns the values per scope id, or `null` when the type names none
   */
  scopesAt(path: JsonPath): Readonly<Record<string, readonly string[]>> | null {
    const scopes = this.type?.options.scopes;
    if (scopes === undefined) {
      return null;
    }
    try {
      return scopes(path, this.content);
    } catch {
      // A resolver that fails names nothing: the server's answer decides, and a refusal keeps the value.
      return null;
    }
  }

  /**
   * Names a place of the content for people, in the document type's words.
   *
   * @param path - the place
   * @returns the name, by the type's `describe` for the content as it is now, else the path's segments
   */
  describePlace(path: JsonPath): string {
    return this.describe(path, this.content);
  }

  /**
   * Says what putting a proposed value at a place does, in the document type's words.
   *
   * @param path - the place
   * @param current - what the place holds before the change
   * @param proposed - what the change would put there
   * @returns the type's `describeChange` words, or `undefined` when the type says nothing or fails
   */
  describeEffect(path: JsonPath, current: unknown, proposed: unknown): string | undefined {
    return this.describeChange(path, current, proposed);
  }

  /**
   * Tells whether a change was made by this person themselves, in this or another of their tabs, and not by an agent
   * acting for them: an agent's change is someone else's to this store, so it is merged, held and told like one.
   *
   * @param by - who made the change
   * @returns `true` for the person's own change
   */
  private isSelf(by: UserReferenceView): boolean {
    return by.username === this.username && by.agent === undefined;
  }

  /**
   * Names who made a change for a notice, with the agent where one acted: "Aiko (via Claude)".
   *
   * @param by - who made the change
   * @returns the name in the interface language
   */
  private nameOf(by: UserReferenceView): string {
    return actorName(by, this.bridge.language(), { honorific: true });
  }

  /**
   * Records a failed save and schedules the retry when it is retryable.
   *
   * @param message - why, translated
   * @param retryable - whether the store retries by itself
   * @param minimumMs - the shortest pause the server asked for, or `undefined`
   */
  private fail(message: string, retryable: boolean, minimumMs?: number): void {
    // A save that fails after the person took its changes back has nothing left to save, to retry or to tell.
    if (!this.dirty) {
      this.emit();
      return;
    }
    this.failure = { message, retryable };
    if (retryable) {
      this.scheduleRetry(minimumMs ?? 0);
    }
    this.emit();
  }

  /**
   * Schedules the next retry, with a pause that doubles per failure up to the longest pause, and at least as long as
   * the server asked.
   *
   * @param minimumMs - the shortest pause
   */
  private scheduleRetry(minimumMs: number): void {
    this.retryCount++;
    const delay = Math.max(Math.min(this.timing.retryFirstMs * 2 ** (this.retryCount - 1), this.timing.retryMaxMs), minimumMs);
    this.cancelRetry?.();
    this.cancelRetry = this.scheduleSaving(() => {
      this.cancelRetry = null;
      if (this.readOnly.has("role")) {
        return;
      }
      this.trigger();
    }, delay);
  }

  /**
   * Turns read-only because the module was upgraded, keeping the changes in the backup for the reload.
   */
  private dataVersionMoved(): void {
    this.writeBackupNow("moduleUpdated");
    this.becomeReadOnly("moduleUpdated", null);
  }

  /**
   * Turns read-only for a reason, keeping the changes, also what fields still hold, in the backup.
   *
   * @param reason - the reason
   * @param message - the server's detail, or `null`
   */
  private becomeReadOnly(reason: ReadOnlyReason, message: string | null): void {
    if (this.canEdit()) {
      this.flushDrafts();
    }
    this.writeBackupNow(reason === "moduleUpdated" ? "moduleUpdated" : undefined);
    this.readOnly.set(reason, message);
    this.cancelSaveTimers();
    this.emit();
  }

  /**
   * Follows a change of the permissions.
   */
  private permissionsChanged(): void {
    if (this.closed) {
      return;
    }
    const canEdit = this.mayEdit();
    if (!canEdit && !this.readOnly.has("role")) {
      this.writeBackupNow();
      this.readOnly.set("role", null);
      this.cancelSaveTimers();
      // A change taken back has nothing left to save for someone who may not; only real changes stay backed up.
      this.recomputeDirty();
      this.endBackup();
      this.emit();
    } else if (canEdit && this.readOnly.has("role")) {
      this.readOnly.delete("role");
      this.recomputeDirty();
      this.cancelRetry?.();
      this.cancelRetry = null;
      this.emit();
      this.trigger();
    }
  }

  /**
   * Follows the window's focus and visibility.
   *
   * @param activity - the change
   */
  private activity(activity: HostActivity): void {
    if (this.closed) {
      return;
    }
    if (activity === "focus") {
      void this.refresh();
    } else if (activity === "hidden") {
      // The page may go away: typing still held in a field joins the content before the backup and the save.
      this.flushDrafts();
      this.hidden = true;
      this.cancelRefresh?.();
      this.cancelRefresh = null;
      this.backup();
      void this.flush();
    } else {
      this.hidden = false;
      this.startRefreshTimer();
    }
  }

  /**
   * Starts the periodic re-read while a view is mounted and the page is visible.
   */
  private startRefreshTimer(): void {
    if (this.closed || this.cancelRefresh !== null || this.views === 0 || this.hidden) {
      return;
    }
    const tick = (): void => {
      this.cancelRefresh = null;
      if (this.closed || this.views === 0 || this.hidden) {
        return;
      }
      void this.refresh();
      this.cancelRefresh = this.bridge.clock.schedule(tick, this.timing.refreshMs);
    };
    this.cancelRefresh = this.bridge.clock.schedule(tick, this.timing.refreshMs);
  }

  /**
   * Schedules the save after a change: after the quiet pause, at the latest after the maximum delay.
   */
  private scheduleSave(): void {
    if (!this.dirty) {
      this.cancelSaveTimers();
      return;
    }
    if (!this.canSave() || this.cancelRetry !== null) {
      return;
    }
    this.cancelQuiet?.();
    this.cancelQuiet = this.scheduleSaving(() => {
      this.cancelQuiet = null;
      this.trigger();
    }, this.timing.quietMs);
    if (this.cancelMax === null) {
      this.cancelMax = this.scheduleSaving(() => {
        this.cancelMax = null;
        this.trigger();
      }, this.timing.maxDelayMs);
    }
  }

  /**
   * Schedules what saves. A timer that comes far too late says that the browser had frozen the page: another tab may
   * have taken the document over meanwhile, so the messages that waited are heard first.
   *
   * @param run - what to run
   * @param delayMs - the delay
   * @returns what cancels it
   */
  private scheduleSaving(run: () => void, delayMs: number): () => void {
    const { clock } = this.bridge;
    const due = clock.now() + delayMs;
    let cancel = clock.schedule(() => {
      if (clock.now() - due < this.timing.heartbeatMs) {
        run();
      } else {
        cancel = clock.schedule(run, 0);
      }
    }, delayMs);
    return () => cancel();
  }

  /**
   * Cancels the quiet and maximum-delay timers.
   */
  private cancelSaveTimers(): void {
    this.cancelQuiet?.();
    this.cancelQuiet = null;
    this.cancelMax?.();
    this.cancelMax = null;
  }

  /**
   * Cancels every save, backup and retry timer.
   */
  private clearTimers(): void {
    this.cancelSaveTimers();
    this.cancelBackup?.();
    this.cancelBackup = null;
    this.cancelRetry?.();
    this.cancelRetry = null;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // The bridge, guarded

  /**
   * Reads the document; a bridge that throws counts as a network failure.
   *
   * @param ifNoneMatch - the version the store has, or `null` to always read
   * @returns a promise of the outcome; it never rejects
   */
  private async read(ifNoneMatch: number | null): Promise<ReadResult> {
    try {
      return await bounded(this.bridge.clock, (signal) => this.bridge.readDocument(this.projectId, this.documentId, ifNoneMatch, signal));
    } catch (error: unknown) {
      return thrownProblem(error);
    }
  }

  /**
   * Saves content; a bridge that throws counts as a network failure.
   *
   * @param content - the content
   * @param kind - `restore` when the content carries a restore from the history, otherwise absent
   * @param saveId - the id the save is sent under
   * @returns a promise of the outcome; it never rejects
   */
  private async save(content: unknown, kind: "restore" | undefined, saveId: string): Promise<SaveResult> {
    if (this.partsHeadOnly) {
      // Every whole save passes here; a head alone sent whole would remove every part.
      return { kind: "problem", problem: "rejected", status: 0, message: "a document read with its head alone is never saved whole" };
    }
    try {
      return await bounded(this.bridge.clock, () =>
        this.bridge.saveContent(this.projectId, this.documentId, content, this.baseVersion, this.dataVersion, kind, saveId),
      );
    } catch (error: unknown) {
      return thrownProblem(error);
    }
  }

  /**
   * Has the server migrate content; a bridge that throws counts as a network failure.
   *
   * @param content - the content
   * @param dataVersion - its data version
   * @returns a promise of the outcome; it never rejects
   */
  private async migrate(content: unknown, dataVersion: number): Promise<MigrationResult> {
    try {
      return await bounded(this.bridge.clock, () => this.bridge.migrateContent(this.projectId, this.documentId, content, dataVersion));
    } catch (error: unknown) {
      return thrownProblem(error);
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Backups

  /**
   * Returns the storage key of this store's own backup.
   *
   * @returns the key of the current slot
   */
  private ownKey(): string {
    return backupKey(this.username, this.documentId, this.slot);
  }

  /**
   * Writes the backup of the unsaved changes into this store's slot, when this tab owns them.
   *
   * @param reason - why the changes are unsaved, for the offer after a reload; by default the reason given last
   */
  private writeBackupNow(reason?: BackupReason): void {
    if (this.partsHeadOnly || !this.isDirty() || this.membership === undefined || this.membership.ownership() !== "owner") {
      return;
    }
    if (this.backupTaken()) {
      return;
    }
    if (reason !== undefined) {
      this.backupReason = reason;
    }
    const backup: DocumentBackup = {
      ...this.changes(),
      baseVersion: this.baseVersion,
      dataVersion: this.dataVersion,
      at: new Date(this.bridge.clock.now()).toISOString(),
      reason: this.backupReason,
      ...(this.conflicts.length === 0 ? {} : { conflicts: this.conflicts.length }),
    };
    const unanswered = withinLimit(
      this.unanswered
        .filter((save) => save.open && save.version === this.baseVersion)
        .map((save) => (save.content === this.content ? { id: save.id } : { id: save.id, content: save.content })),
    );
    const whole: DocumentBackup = unanswered.length === 0 ? backup : { ...backup, unanswered };
    const last = this.backedUp;
    this.beyondOffered ||= this.membership.overtaken() && last !== null && (last.baseVersion !== this.baseVersion || !coveredBy(whole, last));
    const written = writeBackupAt(this.bridge.storage(), this.ownKey(), whole);
    this.backedUp = written === "written" ? whole : null;
    if (written === "written") {
      this.removeRestored();
    }
    // Only a full storage is worth telling; a blocked one is as if there were none.
    if (written === "full" && !this.quotaWarned) {
      this.quotaWarned = true;
      this.bridge.toast({ kind: "error", message: storeText(this.bridge, "backupFull", { document: this.summary.name }) });
    }
  }

  /**
   * Returns the person's changes as a backup holds them. The open conflicts are kept beside the content: a restore
   * holds them again, whatever their values.
   *
   * @returns the changes
   */
  private changes(): BackedUpChanges {
    const { base, content: mine } = this;
    if (this.conflicts.length === 0) {
      return { base, mine };
    }
    const held = this.conflicts.map((conflict) => ({
      path: conflict.path,
      mine: conflict.mine,
      by: conflict.by,
      ...(conflict.order === undefined ? {} : { order: conflict.order }),
      ...(conflict.added === undefined ? {} : { added: conflict.added }),
      ...(conflict.refused === true ? { refused: true } : {}),
    }));
    return { base, mine, held };
  }

  /**
   * Leaves the unsaved changes to the tab that took the document over while this one is still giving it up.
   *
   * @returns `true` when another tab owns the document and has the changes as a backup or dealt with them already;
   *   `false` while this tab has to save them itself, also because the browser cannot keep the backup
   */
  private leftToNewOwner(): boolean {
    if (!this.membership.overtaken()) {
      return false;
    }
    if (this.backupTaken()) {
      return true;
    }
    this.writeBackupNow("otherTab");
    return this.backedUp !== null && readBackupAt(this.bridge.storage(), this.ownKey()) !== null;
  }

  /**
   * Tells whether the tab that took the document over has dealt with this store's backup already.
   *
   * @remarks
   * The new owner removes a backup once the person restored or discarded it. Written again with the same changes, it
   * would offer them what they decided about, also when a late answer merged them with a newer version. Anything the
   * person changed here since the backup was written is not in it and is still worth a backup.
   *
   * @returns `true` when another tab owns the document, the backup is gone and held everything that is unsaved here
   */
  private backupTaken(): boolean {
    const last = this.backedUp;
    const storage = this.bridge.storage();
    return (
      last !== null &&
      storage !== null &&
      this.membership.overtaken() &&
      readBackupAt(storage, this.ownKey()) === null &&
      coveredBy(this.changes(), last)
    );
  }

  /**
   * Removes this store's own backup, never one it offers.
   */
  private removeOwnBackup(): void {
    this.backedUp = null;
    this.backupReason = "crash";
    removeBackupAt(this.bridge.storage(), this.ownKey());
  }

  /**
   * Removes this store's own backup once nothing is unsaved: its older content would otherwise be offered after a
   * reload. A tab that gave the document up leaves its backup to the new owner.
   */
  private endBackup(): void {
    if (!this.isDirty() && this.membership.ownership() === "owner") {
      this.cancelBackup?.();
      this.cancelBackup = null;
      this.removeOwnBackup();
      this.removeRestored();
    }
  }

  /**
   * Removes the backups restored here, once their changes are saved, taken back or in this store's own backup. What
   * their tab wrote into one since is offered instead.
   */
  private removeRestored(): void {
    const restored = [...this.restored];
    this.restored.clear();
    for (const [key, backup] of restored) {
      const stored = readBackupAt(this.bridge.storage(), key);
      if (stored !== null && coveredBy(stored, backup)) {
        this.endOffered(key);
      } else if (stored !== null) {
        this.findBackups(false);
      }
    }
  }

  /**
   * Removes a backup the person decided about, and tells the tab that wrote it, which says until then that its changes
   * wait here.
   *
   * @param key - the backup's key
   */
  private endOffered(key: string): void {
    removeBackupAt(this.bridge.storage(), key);
    this.membership.announceSaved();
  }

  /**
   * Schedules the backup after an unacknowledged change, unless one is scheduled already.
   */
  private scheduleBackup(): void {
    if (!this.isDirty() || this.cancelBackup !== null) {
      return;
    }
    this.cancelBackup = this.bridge.clock.schedule(() => {
      this.cancelBackup = null;
      this.writeBackupNow();
    }, this.timing.backupMs);
  }

  /**
   * Looks for backups to offer: every backup of the user for the document but this store's own.
   *
   * @remarks
   * Without Web Locks, a backup written within the lease could still belong to a live tab that owns the document and
   * has not answered yet; on opening, its offer then waits for the lease to pass, and a tab that answers in time makes
   * this tab read-only instead. A backup with nothing in it is removed.
   *
   * @param opening - whether the store is being opened, as opposed to taking the document over
   */
  private findBackups(opening: boolean): void {
    if (this.partsHeadOnly) {
      // The parts hooks keep their own backups per part; a whole backup is neither offered nor removed here.
      return;
    }
    const storage = this.bridge.storage();
    const own = this.ownKey();
    const now = this.bridge.clock.now();
    const wait = opening && this.services.hasChannel && !this.services.tabs.usesLocks;
    // Offers already made are read again: a tab that was still giving the document up may have written more since.
    const offers: PendingOffer[] = [];
    const known = new Set(this.pending.map((pending) => pending.key));
    let waitMs: number | null = null;
    for (const { key, backup } of readBackups(storage, this.username, this.documentId)) {
      if (key === own || backup.dataVersion > this.dataVersion) {
        continue;
      }
      if (known.has(key)) {
        known.delete(key);
      }
      const restored = this.restored.get(key);
      if (restored !== undefined && coveredBy(backup, restored)) {
        continue;
      }
      if (deepEqual(backup.base, backup.mine) && (backup.held === undefined || backup.held.length === 0) && backup.unanswered === undefined) {
        removeBackupAt(storage, key);
        continue;
      }
      const age = now - Date.parse(backup.at);
      if (wait && !(age >= this.timing.leaseMs)) {
        const remaining = this.timing.leaseMs - Math.max(0, age);
        waitMs = waitMs === null ? remaining : Math.max(waitMs, remaining);
        continue;
      }
      offers.push({
        key,
        backup,
        offer: {
          at: backup.at,
          dataVersion: backup.dataVersion,
          needsMigration: backup.dataVersion < this.dataVersion,
          reason: backup.reason ?? "crash",
          conflicts: backup.conflicts ?? 0,
        },
      });
    }
    const fresh = new Set(offers.map((offer) => offer.key));
    // Keep offers whose key was not read again (the storage refused, say), replace the others with what was read.
    const kept = this.pending.filter((pending) => !fresh.has(pending.key) && known.has(pending.key));
    const next = [...kept, ...offers].sort((left, right) => right.offer.at.localeCompare(left.offer.at));
    const changed = next.length !== this.pending.length || next.some((offer, index) => offer.backup !== this.pending[index]?.backup);
    if (changed) {
      this.pending = next;
      this.emit();
    }
    if (waitMs !== null) {
      this.cancelOffer?.();
      this.cancelOffer = this.bridge.clock.schedule(() => {
        this.cancelOffer = null;
        if (!this.closed && this.membership.ownership() === "owner") {
          this.findBackups(false);
        }
      }, waitMs);
    }
  }

  /**
   * Tells the user that a backup could not be restored.
   *
   * @param detail - why
   */
  private restoreFailed(detail: string): void {
    this.bridge.toast({ kind: "error", message: storeText(this.bridge, "restoreFailed", { document: this.summary.name, detail }) });
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Conflicts

  /**
   * Holds a conflict a merge reported, after the content took the merge's result.
   *
   * @remarks
   * A place is found by the keys of the elements on the way to it. Where a key repeats in its array, on either side,
   * it names more than one element, and a value read or written by it could be another element's: the conflict is
   * then held at that array as one place, so the person decides between the two arrays and no value is addressed by
   * an ambiguous key.
   *
   * @param conflict - the merge's conflict
   * @param mine - the person's content that was merged
   * @param base - the content the person's changes began on
   * @param by - who saved the other side, as far as known
   */
  private holdMerged(conflict: MergeConflict, mine: unknown, base: unknown, by: UserReferenceView | null): void {
    const repeated = conflict.path.findIndex((segment, at) => {
      if (typeof segment !== "object") {
        return false;
      }
      const key = segment.key ?? "id";
      return [mine, base, this.content].some((content) => keysOf(valueAt(content, conflict.path.slice(0, at)), key).filter((each) => each === segment.id).length > 1);
    });
    if (repeated >= 0) {
      const path = conflict.path.slice(0, repeated);
      this.hold(path, valueAt(mine, path), valueAt(base, path), by);
      return;
    }
    // The merge's kinds: an order conflict of a keyed array names its key, one of a set of plain values has none;
    // an element both sides added in an array that numbers its elements is kept beside the other on "Keep mine".
    const kind: string = conflict.kind;
    const last = conflict.path.at(-1);
    this.hold(
      conflict.path,
      valueAt(mine, conflict.path),
      valueAt(base, conflict.path),
      by,
      kind === "order" ? (conflict.key ?? null) : undefined,
      kind === "added" && typeof last === "object" ? (last.key ?? "id") : undefined,
      mine,
    );
  }

  /**
   * Holds the person's value of a place that both sides changed differently, until the person decides.
   *
   * @remarks
   * Called after the content took the other value. Conflicts never nest: a place inside one already open joins it (its
   * value goes into the person's version of the outer place), and an outer place takes in the open conflicts inside
   * it, so one decision covers what the person sees as one thing and no held value is lost when they are written into
   * the backup. A conflict already open at the same place stays as it is, beside the new one.
   *
   * @param path - the place
   * @param mine - the person's value, `undefined` when they removed the place; for `order`, the person's array
   * @param origin - what the place held when the person's change began, `undefined` when it did not exist
   * @param by - who saved the other value, as far as known
   * @param order - for a conflict about the order of an array only: the property that keys its elements, or `null`
   *   for a set of plain values, which are their own keys
   * @param added - for an element both sides added under one key in an array that numbers its elements: the key
   *   property; "Keep mine" then adds the person's element beside the other one instead of replacing it
   * @param own - the person's content the value comes from, for the place among its neighbors that an element the
   *   content no longer has comes back to; unknown when omitted
   * @param refused - whether the server refused the person's value because they may not change the place
   */
  private hold(path: JsonPath, mine: unknown, origin: unknown, by: UserReferenceView | null, order?: string | null, added?: string, own?: unknown, refused?: boolean): void {
    const theirs = valueAt(this.content, path);
    if (order === undefined ? deepEqual(theirs, mine) : sameKeyOrder(theirs, mine, order)) {
      return;
    }
    const outer = this.conflicts.find((conflict) => conflict.order === undefined && order === undefined && isInside(path, conflict.path));
    if (outer !== undefined) {
      const joined: HeldConflict = { ...outer, mine: putAt(outer.mine, path.slice(outer.path.length), mine), untouched: false };
      this.conflicts = this.conflicts.map((conflict) => (conflict === outer ? joined : conflict));
      return;
    }
    let value = mine;
    let originValue = origin;
    const inner = order === undefined ? this.conflicts.filter((conflict) => isInside(conflict.path, path)) : [];
    for (const conflict of inner) {
      const rest = conflict.path.slice(path.length);
      value = conflict.order === undefined ? putAt(value, rest, conflict.mine) : reorderAt(value, rest, conflict.mine, conflict.order);
      originValue = putAt(originValue, rest, conflict.origin);
    }
    // A second value of the person's at a place that already has a conflict is a conflict of its own: neither is
    // put in the other's place.
    if (this.conflicts.some((conflict) => samePath(conflict.path, path) && conflict.order === order && deepEqual(conflict.mine, value))) {
      return;
    }
    const last = path.at(-1);
    const neighbors = order === undefined && typeof last === "object" && own !== undefined ? keysOf(valueAt(own, path.slice(0, -1)), last.key ?? "id") : [];
    const held: HeldConflict = {
      id: `conflict-${String(++this.conflictCount)}`,
      path,
      mine: value,
      theirs,
      origin: originValue,
      by,
      ...(order === undefined ? {} : { order }),
      ...(added === undefined ? {} : { added }),
      ...(typeof last === "object" && neighbors.includes(last.id) ? { neighbors } : {}),
      ...(refused === true ? { refused: true } : {}),
    };
    this.conflicts = [...this.conflicts.filter((conflict) => !inner.includes(conflict)), held];
  }

  /**
   * Brings the open conflicts up to date with content a read brought: each shows what its place holds now and who
   * saved it. One whose place came to hold the person's own value is over, since nothing is left to decide; nothing
   * else but the person's decision ends a conflict.
   *
   * @param by - who made the read
   * @param previous - the content before the read
   */
  private settleConflicts(by: UserReferenceView | null, previous: unknown): void {
    if (this.conflicts.length === 0) {
      return;
    }
    const all = this.conflicts;
    this.conflicts = [];
    // A read can bring a second element under a key a conflict's place is found by. The key then names two elements,
    // and the conflict's value would be read from, and written to, whichever comes first. Such conflicts are held at
    // the array instead, as one conflict with the person's version of the whole array, like a merge holds them; it
    // takes in every other conflict inside the array, so the person's version of the array is whole.
    const arrays: JsonPath[] = [];
    for (const conflict of all) {
      const repeated = repeatedAt(this.content, conflict.path);
      const array = conflict.path.slice(0, Math.max(0, repeated));
      if (repeated >= 0 && !arrays.some((known) => samePath(known, array))) {
        arrays.push(array);
      }
    }
    const open = all.filter((conflict) => !arrays.some((array) => isInside(conflict.path, array)));
    for (const array of arrays.sort((left, right) => left.length - right.length)) {
      // Outer places first, so a value written into one never covers the person's value at a place inside it.
      const inside = all.filter((conflict) => isInside(conflict.path, array)).sort((left, right) => left.path.length - right.path.length);
      const mine = inside.reduce((content, conflict) => this.applyConflict(content, conflict), previous);
      const origin = inside.reduce((content, conflict) => (conflict.order === undefined ? putAt(content, conflict.path, conflict.origin) : content), previous);
      this.hold(array, valueAt(mine, array), valueAt(origin, array), by);
    }
    for (const conflict of open) {
      if (this.holdRemoved(conflict, previous, by)) {
        continue;
      }
      const now = valueAt(this.content, conflict.path);
      if (conflict.order === undefined ? deepEqual(now, conflict.mine) : sameKeyOrder(now, conflict.mine, conflict.order)) {
        continue;
      }
      // An element the person only had the keyboard in (`holdDraft` marked it, nothing was typed since) that came back has nothing left to decide.
      if (conflict.untouched === true && conflict.theirs === undefined && now !== undefined && typeof conflict.path.at(-1) === "object") {
        continue;
      }
      this.conflicts.push(deepEqual(now, conflict.theirs) ? conflict : { ...conflict, theirs: now, by });
    }
  }

  /**
   * Moves a conflict whose surroundings were removed (the string of a text, the tile of a field) to the removed thing,
   * with the person's value put into it as it was: the other side deleted it, "Keep mine" brings it back with the
   * person's value, and "Take theirs" leaves it deleted.
   *
   * @param conflict - the conflict, not in the list of open ones
   * @param previous - content that still has the surroundings
   * @param by - who removed them, as far as known
   * @returns `true` when the conflict was held at the removed thing; `false` when its place can still be written
   */
  private holdRemoved(conflict: Omit<HeldConflict, "id" | "theirs">, previous: unknown, by: UserReferenceView | null): boolean {
    const gone = conflict.path.findIndex((_segment, at) => at < conflict.path.length - 1 && valueAt(this.content, conflict.path.slice(0, at + 1)) === undefined);
    if (gone < 0 || conflict.order !== undefined) {
      return false;
    }
    const place = conflict.path.slice(0, gone + 1);
    const before = valueAt(previous, place);
    if (before === undefined) {
      return false;
    }
    const rest = conflict.path.slice(gone + 1);
    // Several conflicts inside one removed thing become one conflict about it, with every held value in it.
    const about = this.conflicts.find((open) => open.order === undefined && open.theirs === undefined && samePath(open.path, place));
    if (about !== undefined) {
      const joined: HeldConflict = { ...about, mine: putAt(about.mine, rest, conflict.mine), origin: putAt(about.origin, rest, conflict.origin), untouched: false };
      this.conflicts = this.conflicts.map((open) => (open === about ? joined : open));
      return true;
    }
    this.hold(place, putAt(before, rest, conflict.mine), putAt(before, rest, conflict.origin), by, undefined, undefined, previous);
    return true;
  }

  /**
   * Refuses a change that touches what an open conflict locks, and tells the person why, with the way to the decision.
   *
   * @remarks
   * A conflict locks the element it is in until the person decides it (see {@link lockOf}); changes anywhere else go
   * on as usual. A change touches a lock when the locked thing is not the same after it: edited inside, removed, given
   * another key, removed with what it is in, or, for an array matched by position, changed anywhere. A conflict about
   * the order of a keyed array locks which elements the array has and their order, not what is inside them. The field
   * at exactly the conflict's place changes the held value instead (see {@link DocumentConflict.setMine}).
   *
   * @param before - the content now
   * @param after - the content the change would make
   * @returns `true` when the change is refused
   */
  private refuseLocked(before: unknown, after: unknown): boolean {
    const hit = this.conflicts.find((conflict) => {
      if (conflict.order !== undefined) {
        return !deepEqual(keysOf(valueAt(before, conflict.path), conflict.order), keysOf(valueAt(after, conflict.path), conflict.order));
      }
      const lock = lockOf(conflict.path);
      return !deepEqual(valueAt(before, lock), valueAt(after, lock));
    });
    if (hit === undefined) {
      return false;
    }
    this.tellLocked(hit, false);
    return true;
  }

  /**
   * Refuses what the person does while a revert waits for the server's content, and tells them: the content that
   * arrives replaces everything, so a change taken now would be dropped unseen.
   *
   * @returns `true` when a revert waits and the action is refused
   */
  private refuseReverting(): boolean {
    if (this.reverting === 0) {
      return false;
    }
    const now = this.bridge.clock.now();
    if (this.refusedAt === null || now - this.refusedAt > REFUSAL_PAUSE_MS) {
      this.bridge.toast({ kind: "info", message: storeText(this.bridge, "discardingFirst") });
    }
    this.refusedAt = now;
    return true;
  }

  /**
   * Tells the person that a conflict must be decided first, with the way to the decision.
   *
   * @param conflict - the conflict that locks what the person wanted to change
   * @param always - whether to say it even right after the last time; a drag or typing that keeps meeting a lock is
   *   told once, not on every move
   */
  private tellLocked(conflict: HeldConflict, always: boolean): void {
    const now = this.bridge.clock.now();
    if (always || this.refusedAt === null || now - this.refusedAt > REFUSAL_PAUSE_MS) {
      this.bridge.toast({
        kind: "info",
        message: storeText(this.bridge, "decideFirst", { place: this.describe(conflict.order === undefined ? lockOf(conflict.path) : conflict.path, this.withConflicts()) }),
        action: {
          label: storeText(this.bridge, "showConflicts"),
          run: () => {
            this.conflictRequest++;
            this.emit();
          },
        },
      });
    }
    this.refusedAt = now;
  }

  /**
   * Holds a value a view kept as a draft while the place's value moved under it; see {@link DocumentHandle.hold}.
   *
   * @param path - the place
   * @param mine - the person's value
   * @param seen - the content the person worked on, for the place among its neighbors a removed element comes back to
   * @returns `true` when the value is held now
   */
  private holdDraft(path: JsonPath, mine: unknown, seen: unknown): boolean {
    if (this.partsHeadOnly || !this.canEdit() || (path.length > 1 && valueAt(this.content, path.slice(0, -1)) === undefined) || this.refuseReverting()) {
      return false;
    }
    const open = this.conflicts.find((conflict) => conflict.order === undefined && samePath(conflict.path, path));
    if (open !== undefined) {
      this.setMine(open.id, mine);
      return true;
    }
    // What the person's own save in another tab removed is no one else's doing: the question names nobody. A save of
    // this store's that merged a colleague's change carries their removal on, so it is still theirs.
    const own = this.summary.updatedBy !== null && this.isSelf(this.summary.updatedBy);
    const carried = own && this.savedOver?.version === this.summary.version ? this.savedOver.editor : null;
    const editor = own ? carried : this.summary.updatedBy !== null ? this.summary.updatedBy : this.lastEditor;
    const before = this.conflicts;
    const origin = valueAt(seen ?? this.content, path);
    this.hold(path, mine, origin, editor, undefined, undefined, seen);
    if (this.conflicts === before) {
      return false;
    }
    this.conflicts = this.conflicts.map((conflict) => (conflict.order === undefined && samePath(conflict.path, path) && !before.includes(conflict) ? { ...conflict, untouched: deepEqual(mine, origin) } : conflict));
    this.scheduleBackup();
    this.emit();
    return true;
  }

  /**
   * Sets the person's held value of a conflict, for the field at exactly its place; the content keeps the other value.
   *
   * @param id - the conflict
   * @param value - the person's new value
   */
  private setMine(id: string, value: unknown): void {
    const conflict = this.conflicts.find((candidate) => candidate.id === id);
    if (conflict === undefined || conflict.order !== undefined || !this.canEdit() || deepEqual(conflict.mine, value) || this.refuseReverting()) {
      return;
    }
    this.conflicts = this.conflicts.map((candidate) => (candidate === conflict ? { ...conflict, mine: value, untouched: false } : candidate));
    this.scheduleBackup();
    this.emit();
  }

  /**
   * Decides a conflict: the only way one ends.
   *
   * @remarks
   * "Keep mine" writes the person's value at the conflict's place as one change of theirs, whatever other conflicts
   * lock around it (it writes nothing but its own place), and the change is saved and can be undone like any other:
   * undoing it puts the other value back, redoing it the person's. A place that cannot be written into (what it is
   * in is gone) keeps its conflict open, so the person's value is not dropped; "Take theirs" still ends it.
   *
   * @param id - the conflict
   * @param choice - `mine` writes the person's value over the other as a change of theirs; `theirs` drops it
   */
  private decide(id: string, choice: "mine" | "theirs"): void {
    const conflict = this.conflicts.find((candidate) => candidate.id === id);
    if (conflict === undefined || this.closed || (choice === "mine" && (this.partsHeadOnly || !this.canEdit())) || this.refuseReverting()) {
      return;
    }
    if (choice === "mine") {
      const before = this.content;
      const written = this.applyConflict(before, conflict);
      const now = valueAt(before, conflict.path);
      if (written === before && !(conflict.order === undefined ? deepEqual(now, conflict.mine) : sameKeyOrder(now, conflict.mine, conflict.order))) {
        return;
      }
      if (written !== before) {
        this.history.endRun();
        this.history.record(before, written, storeText(this.bridge, "keptMineLabel", { place: this.describe(conflict.path, written) }), null, this.bridge.clock.now());
        this.decisionPending = true;
        this.history.endRun();
        this.content = written;
        this.reviewAfterOwnChange();
        // The person's value meets content others changed since they wrote it, as in a merge: what breaks the type's
        // rules is held for review instead of being sent and refused.
        if (this.review === null) {
          const problems = this.validate(written);
          if (problems.length > 0) {
            this.review = { problems, rejection: null };
            this.cancelSaveTimers();
          }
        }
      }
    }
    this.conflicts = this.conflicts.filter((candidate) => candidate !== conflict);
    this.contentChanged();
  }

  /**
   * Remembers, place by place, what an acknowledged save of this person stored, so a later decision of someone else
   * against it can be told.
   *
   * @param before - the content the save was based on
   * @param stored - the content it stored
   */
  private rememberSaved(before: unknown, stored: unknown): void {
    for (const path of diff(before, stored)) {
      this.ownSaved.set(JSON.stringify(path), { path, value: valueAt(stored, path) });
    }
    while (this.ownSaved.size > OWN_SAVED_LIMIT) {
      const oldest = this.ownSaved.keys().next().value;
      if (oldest === undefined) {
        break;
      }
      this.ownSaved.delete(oldest);
    }
  }

  /**
   * Tells the person when the version a read brought is another person's decision that replaced a value this person
   * saved, with an undo, and forgets the person's saved values the version changed.
   *
   * @param before - the content the store stood on
   * @param after - the content the read brought
   * @param summary - the read's summary: who saved it, and the id of that save
   */
  private noticeReplaced(before: unknown, after: unknown, summary: DocumentSummaryView): void {
    if (this.ownSaved.size === 0) {
      return;
    }
    const by = summary.updatedBy;
    // The author is known only of the version that directly follows the one this store stood on: of several versions
    // at once, the newest save's author is not the one who replaced the value.
    const decided = summary.version === this.baseVersion + 1 && typeof summary.saveId === "string" && summary.saveId.startsWith(DECISION_SAVE_PREFIX) && by !== null && !this.isSelf(by);
    for (const [key, saved] of [...this.ownSaved]) {
      const now = valueAt(after, saved.path);
      if (deepEqual(now, saved.value)) {
        continue;
      }
      this.ownSaved.delete(key);
      if (!decided || !deepEqual(valueAt(before, saved.path), saved.value)) {
        continue;
      }
      const place = this.describe(saved.path, after);
      this.bridge.toast({
        kind: "info",
        message: storeText(this.bridge, now === undefined ? "replacedRemoved" : "replaced", { person: this.nameOf(by), place, mine: shortText(saved.value), theirs: shortText(now) }),
        action: { label: storeText(this.bridge, "undo"), run: () => this.putBack(saved.path, saved.value, now) },
      });
    }
  }

  /**
   * Puts a value of this person back over a decision that replaced it, as a change of theirs that can be undone. When
   * the place holds something else than the decision's value by now, a third person changed it after the decision:
   * the value is held as a conflict with that change instead of written over it. A change not yet read here meets
   * the save's version check and is held by the merge the same way.
   *
   * @param path - the place
   * @param mine - the person's value, `undefined` to remove the place
   * @param decided - the value the decision stored there
   */
  private putBack(path: JsonPath, mine: unknown, decided: unknown): void {
    if (this.closed || !this.canEdit()) {
      return;
    }
    const now = valueAt(this.content, path);
    if (deepEqual(now, mine)) {
      return;
    }
    if (!deepEqual(now, decided)) {
      this.hold(path, mine, decided, this.lastEditor);
      this.contentChanged();
      return;
    }
    this.change((current) => putAt(current, path, mine), storeText(this.bridge, "putBackLabel", { place: this.describe(path, this.content) }), null);
  }

  /**
   * Builds the conflicts a snapshot shows.
   *
   * @returns the conflicts, with their names and effects in the interface language
   */
  private conflictViews(): readonly DocumentConflict[] {
    return this.conflicts.map((conflict) => {
      // The other value is what the place holds: it stays true whatever was decided around it since the last read.
      const theirs = valueAt(this.content, conflict.path);
      // For an order conflict the person's side is the elements as they are now, in the person's order.
      const mine = conflict.order === undefined ? conflict.mine : valueAt(this.applyConflict(this.content, conflict), conflict.path);
      const view: DocumentConflict = {
        id: conflict.id,
        path: conflict.path,
        mine,
        theirs,
        by: conflict.by,
        adds: conflict.added !== undefined && theirs !== undefined,
        ...(conflict.refused === true ? { refused: true } : {}),
        place: this.describe(conflict.path, theirs === undefined ? this.withConflicts() : this.content),
        keepMineEffect: this.describeChange(conflict.path, theirs, mine),
        takeTheirsEffect: this.describeChange(conflict.path, mine, theirs),
        keepMine: () => this.decide(conflict.id, "mine"),
        takeTheirs: () => this.decide(conflict.id, "theirs"),
        setMine: (value: unknown) => this.setMine(conflict.id, value),
      };
      ORIGINS.set(view, conflict.origin);
      return view;
    });
  }

  /**
   * Writes the person's side of a conflict into content: the value at its place; for an order conflict only the order
   * of the elements; for an element both sides added under one number, the person's element under a new number
   * beside the other one.
   *
   * @param content - the content
   * @param conflict - the conflict
   * @returns the content with the person's side, or the content itself when its place cannot be reached
   */
  private applyConflict(content: unknown, conflict: HeldConflict): unknown {
    if (conflict.order !== undefined) {
      return reorderAt(content, conflict.path, conflict.mine, conflict.order);
    }
    const last = conflict.path.at(-1);
    if (conflict.added === undefined || typeof last !== "object" || conflict.mine === undefined) {
      return putAt(content, conflict.path, conflict.mine, conflict.neighbors);
    }
    const arrayPath = conflict.path.slice(0, -1);
    const array = valueAt(content, arrayPath);
    if (!Array.isArray(array)) {
      return content;
    }
    const keys = keysOf(array, conflict.added);
    const at = keys.indexOf(last.id);
    // The other element is gone meanwhile: the number is free, and the person's element takes it.
    if (at < 0) {
      return putAt(content, conflict.path, conflict.mine, conflict.neighbors);
    }
    const match = this.matchArray(arrayPath, { base: array, mine: array, theirs: array });
    const renumber = typeof match === "object" ? match.renumber : undefined;
    // An array that no longer numbers its elements has room for one of the two only.
    if (renumber === undefined) {
      return putAt(content, conflict.path, conflict.mine);
    }
    const mine = renumber(conflict.mine, new Set(keys));
    return withValueAt(content, arrayPath, [...array.slice(0, at + 1), mine, ...array.slice(at + 1)]);
  }

  /**
   * Returns the content with the person's value at every open conflict: for the backup, and where a place the other
   * side removed is named.
   *
   * @returns the content
   */
  private withConflicts(): unknown {
    // Outer places first, so a value written into one never covers the person's value at a place inside it.
    const ordered = [...this.conflicts].sort((left, right) => left.path.length - right.path.length);
    return ordered.reduce((content, conflict) => this.applyConflict(content, conflict), this.content);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Notices

  /**
   * Tells the user that an undo or redo skipped places.
   *
   * @param key - `undoSkipped` or `redoSkipped`
   * @param paths - the skipped places
   */
  private skippedNotice(key: "undoSkipped" | "redoSkipped", paths: readonly JsonPath[]): void {
    if (paths.length > 0) {
      const person = this.lastEditor === null ? storeText(this.bridge, "someone") : this.nameOf(this.lastEditor);
      this.lossNotice(key, paths, this.content, person);
    }
  }

  /**
   * Shows one notice for a group of places, naming the first.
   *
   * @param key - the text's key; `<key>Many` names the others by count
   * @param paths - the places, at least one
   * @param content - the content to name the first place in
   * @param person - who caused it
   */
  private lossNotice(key: string, paths: readonly JsonPath[], content: unknown, person: string): void {
    const place = this.describe(paths[0] ?? [], content);
    const message =
      paths.length === 1
        ? storeText(this.bridge, key, { place, person })
        : storeText(this.bridge, `${key}Many`, { place, person, count: paths.length - 1 });
    this.bridge.toast({ kind: "info", message });
  }

  // ---------------------------------------------------------------------------------------------------------------
  // The type's options

  /**
   * Parses server content with the type's `parse`, throwing what it throws.
   *
   * @param content - the content
   * @returns the parsed content
   */
  private parseOrThrow(content: unknown): unknown {
    const parse = this.type?.options.parse;
    return parse === undefined ? content : parse(content);
  }

  /**
   * Parses content the store can do without, leaving its fault as it is.
   *
   * @param content - the content, or {@link FAULT}
   * @returns the parsed content, or {@link FAULT}
   */
  private readable(content: unknown): unknown {
    try {
      return content === FAULT ? FAULT : this.parseOrThrow(content);
    } catch {
      return FAULT;
    }
  }

  /**
   * Parses server content, turning a thrown error into the store's fault; a successful parse ends a fault.
   *
   * @param content - the content
   * @returns the parsed content, or {@link FAULT}
   */
  private parse(content: unknown): unknown {
    try {
      const parsed = this.parseOrThrow(content);
      this.endFault();
      return parsed;
    } catch (error: unknown) {
      this.setFault(error);
      return FAULT;
    }
  }

  /**
   * Checks content with the type's `validate`.
   *
   * @remarks
   * A `validate` that throws becomes the fault, and one problem at the document's root, so that the merged content is
   * held for review rather than saved unchecked.
   *
   * @param content - the content
   * @returns the problems
   */
  private validate(content: unknown): readonly ContentProblem[] {
    const validate = this.type?.options.validate;
    if (validate === undefined) {
      return [];
    }
    try {
      const problems = validate(content, this.contentContext());
      this.endFault();
      return problems;
    } catch (error: unknown) {
      this.setFault(error);
      const detail = error instanceof Error ? error.message : String(error);
      return [{ path: [], message: storeText(this.bridge, "validateFailed", { detail }) }];
    }
  }

  /**
   * Says what writing the person's version over the current one at a place does, as the document type words it.
   *
   * @param path - the place
   * @param current - what it holds now
   * @param mine - what would be put there
   * @returns the words, or `undefined` when the type says nothing or fails
   */
  private describeChange(path: JsonPath, current: unknown, mine: unknown): string | undefined {
    try {
      return this.type?.options.describeChange?.(path, current, mine, { language: this.bridge.language() }, this.withConflicts());
    } catch {
      return undefined;
    }
  }

  /**
   * Names a place with the type's `describe`, or by its path.
   *
   * @param path - the place
   * @param content - the content the place is in
   * @returns the name
   */
  private describe(path: JsonPath, content: unknown): string {
    const describe = this.type?.options.describe;
    if (describe !== undefined) {
      try {
        return describe(path, content, this.contentContext());
      } catch {
        // A failing name must not lose the notice; the path names the place instead.
      }
    }
    if (path.length === 0) {
      return storeText(this.bridge, "root");
    }
    return path.map((segment) => (typeof segment === "object" ? segment.id : String(segment))).join(".");
  }

  /**
   * Returns what `describe` and `validate` learn about the moment.
   *
   * @returns the context
   */
  private contentContext(): ContentContext {
    return { language: this.bridge.language() };
  }

  /**
   * Records an error of the type's options for the view's error boundary.
   *
   * @param error - the error
   */
  private setFault(error: unknown): void {
    this.faultValue = { error };
    this.emit();
  }

  /**
   * Ends the fault after the type's options succeeded.
   */
  private endFault(): void {
    if (this.faultValue !== null) {
      this.faultValue = null;
      this.emit();
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // State

  /**
   * Re-checks a review that holds a rejection of the server after an own change: the change may meet the rejection,
   * so the store sends it again; a rejection that still holds comes back from the server.
   */
  private reviewAfterOwnChange(): void {
    if (this.review !== null && this.review.rejection !== null) {
      const problems = this.validate(this.content);
      this.review = problems.length > 0 ? { problems, rejection: null } : null;
    }
  }

  /**
   * Updates everything that follows a change of the local content.
   */
  private contentChanged(): void {
    const differs = this.recomputeDirty();
    if (this.review !== null && this.review.rejection === null) {
      const problems = this.validate(this.content);
      this.review = problems.length > 0 ? { problems, rejection: null } : null;
    }
    this.endBackup();
    if (!differs && this.conflicts.length === 0 && this.dirty) {
      // A backup written earlier holds what the person just took back, and another tab may be offering it already.
      this.removeOwnBackup();
      this.writeBackupNow();
    }
    this.scheduleSave();
    this.scheduleBackup();
    this.emit();
  }

  /**
   * Recomputes whether something is left to save: the content differs from the base, or from a save that may still be
   * stored, such as a change the person undid while its save was on its way. Saved against the same version, what the
   * person sees then either keeps that save from being stored or finds out that it was. Someone who lost the right to
   * edit cannot save it, so only real differences count then.
   *
   * @returns whether the content differs from the base
   */
  private recomputeDirty(): boolean {
    const differs = this.content !== this.base && !deepEqual(this.content, this.base);
    this.dirty = differs || !this.readOnly.has("role") && this.unanswered.some((save) => save.open && save.version === this.baseVersion && !deepEqual(save.content, this.content));
    if (!this.dirty) {
      // With nothing unsaved there is nothing left to retry or to refuse: a failure of changes that gave way to a
      // newer save, or that the person took back, neither holds the next change nor stays shown.
      this.failure = null;
      this.retryCount = 0;
    }
    if (!differs) {
      // A restore that was undone, reverted or saved leaves nothing for the next save to label.
      this.settledRestores = this.restoreCount;
    }
    return differs;
  }

  /**
   * Tells whether saving may run now.
   *
   * @returns `true` unless the store holds a head alone, is closed, read-only, signed out, opened for another user or
   *   in review
   */
  private canSave(): boolean {
    // A store holding a head alone never saves whole, whatever path made it dirty: the save would remove every part.
    return !this.partsHeadOnly && this.canEdit() && !this.signedOut && this.review === null;
  }

  /**
   * Tells whether changes are accepted.
   *
   * @returns `true` unless the store is closed, read-only or opened for another user than the one signed in
   */
  private canEdit(): boolean {
    return !this.closed && !this.foreignUser && this.readOnlyReason() === null;
  }

  /**
   * Returns the read-only reason that shows, by precedence.
   *
   * @returns the reason, or `null`
   */
  private readOnlyReason(): ReadOnlyReason | null {
    for (const reason of READ_ONLY_ORDER) {
      if (reason === "otherTab" ? this.membership !== undefined && this.membership.ownership() === "otherTab" : this.readOnly.has(reason)) {
        return reason;
      }
    }
    return null;
  }

  /**
   * Derives the save state.
   *
   * @returns the state
   */
  private saveState(): SaveState {
    const reason = this.readOnlyReason();
    if (reason !== null) {
      return { status: "readOnly", reason, message: this.readOnly.get(reason) ?? null };
    }
    if (this.signedOut || this.foreignUser) {
      return { status: "signedOut" };
    }
    if (this.review !== null) {
      return { status: "review" };
    }
    if (this.saving) {
      return { status: "saving" };
    }
    if (this.failure !== null) {
      return { status: "failed", message: this.failure.message, retryable: this.failure.retryable };
    }
    // A document read with its head alone saves through its parts store; its state is the document's.
    if (this.partsSaveState !== null && this.partsSaveState.status !== "saved") {
      return this.partsSaveState;
    }
    return this.dirty || this.drafts.size > 0 ? { status: "pending" } : { status: "saved" };
  }

  /**
   * Builds the snapshot.
   *
   * @returns the snapshot
   */
  private buildSnapshot(): DocumentStoreSnapshot {
    const saveState = this.saveState();
    const handle: DocumentHandle<unknown> = {
      content: this.content,
      canEdit: !this.partsHeadOnly && this.canEdit(),
      dirty: this.dirty,
      saveState,
      conflicts: this.conflictViews(),
      held: this.conflicts.length === 0 ? this.content : this.withConflicts(),
      change: this.bound.change,
      hold: this.bound.hold,
      flush: this.bound.flush,
      revert: this.bound.revert,
      history: {
        canUndo: this.history.canUndo,
        canRedo: this.history.canRedo,
        undoLabel: this.history.undoLabel,
        redoLabel: this.history.redoLabel,
        undo: this.bound.undo,
        redo: this.bound.redo,
        record: this.bound.record,
      },
    };
    TAKEN_IN.set(handle, this.takenIn);
    LAST_EDITORS.set(handle, this.lastEditor);
    return {
      handle,
      summary: this.summary,
      review: this.review,
      backup: this.pending[0]?.offer ?? null,
      backupCount: this.pending.length,
      ownership: this.membership === undefined ? "owner" : this.membership.ownership(),
      changesLeft: this.membership?.ownership() === "otherTab" && this.backedUp !== null && readBackupAt(this.bridge.storage(), this.ownKey()) !== null,
      conflictRequest: this.conflictRequest,
    };
  }

  /**
   * Builds a new snapshot on the next read and tells the listeners.
   */
  private emit(): void {
    this.snapshot = null;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/** How many versions of someone else each handle's content had taken in. */
const TAKEN_IN = new WeakMap<object, number>();

/**
 * Tells how many versions saved by someone else the content of a handle had taken in. What left the content between
 * two handles with the same number was removed or undone by the person; with another number, it can have been removed
 * by someone else.
 *
 * @param handle - the handle
 * @returns the number, only comparable with that of another handle of the same store; 0 for a handle of no store
 */
export function versionsTakenIn(handle: object): number {
  return TAKEN_IN.get(handle) ?? 0;
}

/** What the place of each conflict held when the person's change began. */
const ORIGINS = new WeakMap<DocumentConflict, unknown>();

/**
 * Tells what the place of a conflict held when the person's change began, which shows what in their version is theirs.
 *
 * @param conflict - the conflict, as a handle lists it
 * @returns the value, or `undefined` when the place did not exist
 */
export function originOf(conflict: DocumentConflict): unknown {
  return ORIGINS.get(conflict);
}

/** Who saved the latest version of someone else each handle's store had read. */
const LAST_EDITORS = new WeakMap<object, UserReferenceView | null>();

/**
 * Tells who saved the latest version of someone else that the content of a handle had taken in.
 *
 * @param handle - the handle
 * @returns the person, or `null` while none did or for a handle of no store
 */
export function lastEditorOf(handle: object): UserReferenceView | null {
  return LAST_EDITORS.get(handle) ?? null;
}

/**
 * Tells whether a handle is one a store handed out itself: a copy of it (`{ ...handle }`) is not, and has no count of
 * versions taken in.
 *
 * @param handle - the handle
 * @returns whether the store made it
 */
export function isStoreHandle(handle: object): boolean {
  return TAKEN_IN.has(handle);
}

/**
 * Returns the person's own version a backup keeps: its content with the person's value at every conflict that waited.
 *
 * @param backup - the backup
 * @returns the content of {@link DocumentBackup.mine} with the held values of {@link DocumentBackup.held} written in
 */
export function ownVersionOf(backup: DocumentBackup): unknown {
  // The storage may hold anything: entries that are not a place are passed over.
  return (Array.isArray(backup.held) ? backup.held : [])
    .filter((entry) => Array.isArray(entry?.path))
    .sort((left, right) => left.path.length - right.path.length)
    .reduce((content, entry) => (entry.order === undefined ? putAt(content, entry.path, entry.mine) : reorderAt(content, entry.path, entry.mine, entry.order)), backup.mine);
}

/**
 * Marks content that could not be parsed.
 */
const FAULT: unique symbol = Symbol("fault");

/**
 * Creates a backup slot that no other store, tab or stretch of ownership uses.
 *
 * @param tabId - this tab's id
 * @returns the slot
 */
function newSlot(tabId: string): string {
  slotSequence++;
  return `${tabId}.${slotSequence.toString(36)}`;
}

/**
 * Creates the id a save is sent under: unique among every store's saves, in the characters the server accepts.
 *
 * @returns the id
 */
function newSaveId(): string {
  return stableId();
}

/**
 * Turns an error a bridge threw into the network problem the store retries.
 *
 * @param error - the error
 * @returns the problem
 */
function thrownProblem(error: unknown): ProblemResult {
  return { kind: "problem", problem: "network", status: 0, message: error instanceof Error ? error.message : String(error) };
}

/**
 * A conflict as the store holds it; see {@link DocumentConflict}.
 */
interface HeldConflict {
  /** The id, stable while the conflict is open. */
  readonly id: string;
  /** The place. */
  readonly path: JsonPath;
  /** The person's value, `undefined` when they removed the place. */
  readonly mine: unknown;
  /** What the place holds now, `undefined` when it is removed. */
  readonly theirs: unknown;
  /** What the place held when the person's change began, `undefined` when it did not exist. */
  readonly origin: unknown;
  /** Who saved the other value, as far as known. */
  readonly by: UserReferenceView | null;
  /**
   * For a conflict about the order of an array only: the property that keys its elements, or `null` for a set of
   * plain values, which are their own keys.
   */
  readonly order?: string | null;
  /**
   * For an element both sides added under one key in an array that numbers its elements: the key property. "Keep
   * mine" adds the person's element under a new number beside the other one.
   */
  readonly added?: string;
  /**
   * For a place that is an element of a keyed array: the keys of the person's version of that array, in order, when
   * the conflict was held. Where "Keep mine" brings back an element the content no longer has, it goes among the
   * person's neighbors, not to the end.
   */
  readonly neighbors?: readonly unknown[];
  /** Whether the server refused the person's value because they may not change the place; see {@link DocumentConflict.refused}. */
  readonly refused?: true;
  /** Whether {@link DocumentHandle.hold} held the value as the person's view showed it and nothing was typed since. */
  readonly untouched?: boolean;
}

/**
 * The start of the id of a save that decides against another person's value; whoever's saved value such a save
 * replaces is told. The rest is a UUID, so the id stays within the server's 64 characters.
 */
export const DECISION_SAVE_PREFIX = "keep_";

/** How many places of its own saves a store remembers, to tell a decision against one of them. */
const OWN_SAVED_LIMIT = 512;

/**
 * Puts a value in a few words for a notice: text as it is, anything else as short JSON.
 *
 * @param value - the value, `undefined` for none
 * @returns at most 60 characters
 */
function shortText(value: unknown): string {
  const text = value === undefined ? "" : typeof value === "string" ? value : JSON.stringify(value);
  return text.length > 60 ? `${text.slice(0, 59)}…` : text;
}

/**
 * How many saves without an answer the store remembers, to recognize one that was stored after all. Without an answer
 * for minutes, every edit and every undo in between is a save of its own.
 */
const UNANSWERED_LIMIT = 6;

/**
 * How long a refused change keeps further refusals quiet, so a drag that keeps meeting a locked element says so once.
 */
const REFUSAL_PAUSE_MS = 3000;

/**
 * Returns what a conflict at a place locks: the smallest element with a key of its own that the place is in (a tile,
 * a string, a shape); where the way to the place passes through an array matched by position, that whole array, since
 * a change of its length would move the place (the terrain sets); and the place itself where neither is on the way.
 *
 * @param path - the conflict's place
 * @returns the locked place
 */
function lockOf(path: JsonPath): JsonPath {
  const position = path.findIndex((segment) => typeof segment === "number");
  if (position >= 0) {
    return path.slice(0, position);
  }
  const keyed = path.findLastIndex((segment) => typeof segment === "object");
  return keyed < 0 ? path : path.slice(0, keyed + 1);
}

/**
 * Tells whether a place lies strictly inside another.
 *
 * @param path - the place
 * @param outer - the other place
 * @returns `true` when `outer` is a proper beginning of `path`
 */
function isInside(path: JsonPath, outer: JsonPath): boolean {
  return outer.length < path.length && samePath(path.slice(0, outer.length), outer);
}

/**
 * Finds the first segment of a place that names an element by a key more than one element of its array has.
 *
 * @param content - the content the place is looked up in
 * @param path - the place
 * @returns the segment's position in the path, or `-1` when every key on the way names one element at most
 */
function repeatedAt(content: unknown, path: JsonPath): number {
  return path.findIndex((segment, at) => {
    if (typeof segment !== "object") {
      return false;
    }
    return keysOf(valueAt(content, path.slice(0, at)), segment.key ?? "id").filter((each) => each === segment.id).length > 1;
  });
}

/**
 * Lists the keys of a keyed array in order.
 *
 * @param array - the array, or anything else
 * @param key - the property that keys the elements, or `null` when the elements are plain values, their own keys
 * @returns the keys, empty for a value that is not an array
 */
function keysOf(array: unknown, key: string | null): unknown[] {
  if (!Array.isArray(array)) {
    return [];
  }
  return key === null ? [...(array as unknown[])] : array.map((element: unknown) => (isJsonObject(element) ? ownValue(element, key) : undefined));
}

/**
 * Tells whether two keyed arrays have their common elements in the same order.
 *
 * @param left - one array
 * @param right - the other
 * @param key - the property that keys the elements, or `null` when the elements are plain values, their own keys
 * @returns `true` when the keys both have come in the same order
 */
function sameKeyOrder(left: unknown, right: unknown, key: string | null): boolean {
  const rightKeys = keysOf(right, key);
  const leftKeys = keysOf(left, key);
  const common = leftKeys.filter((each) => rightKeys.includes(each));
  return deepEqual(common, rightKeys.filter((each) => leftKeys.includes(each)));
}

/**
 * Puts the elements of a keyed array into the order of another version of it, keeping the elements themselves.
 *
 * @param content - the content
 * @param path - the place of the array
 * @param order - the version whose order to take
 * @param key - the property that keys the elements, or `null` when the elements are plain values, their own keys
 * @returns the content with the array reordered; elements the order does not know keep their places after the rest
 */
function reorderAt(content: unknown, path: JsonPath, order: unknown, key: string | null): unknown {
  const array = valueAt(content, path);
  if (!Array.isArray(array)) {
    return content;
  }
  const wanted = keysOf(order, key);
  const rank = (element: unknown): number => {
    const at = wanted.indexOf(key === null ? element : isJsonObject(element) ? ownValue(element, key) : undefined);
    return at < 0 ? wanted.length : at;
  };
  const sorted = array.map((element: unknown, index: number) => ({ element, index })).sort((left, right) => rank(left.element) - rank(right.element) || left.index - right.index);
  if (sorted.every((entry, index) => entry.index === index)) {
    return content;
  }
  return path.length === 0 ? sorted.map((entry) => entry.element) : withValueAt(content, path, sorted.map((entry) => entry.element));
}

/**
 * Returns a copy of content with one place set to a value, as {@link withValueAt} does, and also adds or removes an
 * element of a keyed array, which a conflict about an element one side removed needs.
 *
 * @param content - the content
 * @param path - the place
 * @param value - the value, or `undefined` to remove the place
 * @param neighbors - for an element the array does not have: the keys of the version of the array it comes from, in
 *   order, so it goes among its neighbors there (see {@link placeIn}); it goes to the end when omitted
 * @returns the new content, or the content itself when the place cannot be reached
 */
export function putAt(content: unknown, path: JsonPath, value: unknown, neighbors?: readonly unknown[]): unknown {
  const last = path.at(-1);
  if (typeof last === "object") {
    const parentPath = path.slice(0, -1);
    const parent = valueAt(content, parentPath);
    if (Array.isArray(parent)) {
      const key = last.key ?? "id";
      const index = parent.findIndex((element: unknown) => isJsonObject(element) && ownValue(element, key) === last.id);
      if (index < 0 && value === undefined) {
        return content;
      }
      const place = index >= 0 || neighbors === undefined ? parent.length : placeIn(keysOf(parent, key), neighbors, last.id, { last: true });
      const next = value === undefined
        ? parent.filter((_element: unknown, at: number) => at !== index)
        : index < 0
          ? [...parent.slice(0, place), value, ...parent.slice(place)]
          : parent.map((element: unknown, at: number) => (at === index ? value : element));
      return withValueAt(content, parentPath, next);
    }
  }
  return withValueAt(content, path, value);
}
