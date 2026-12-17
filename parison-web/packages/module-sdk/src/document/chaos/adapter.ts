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
 * The one place where the chaos tests touch a document store: everything they read from it and do to it.
 *
 * @remarks
 * Test-only. The store's surface for conflicts is still moving; a renamed call or a new return value is one edit
 * here. The adapter accepts both a `change` that returns nothing (every change the store took counts as applied) and
 * one that returns its outcome, among them `locked` for an edit refused because a conflict waits at its place.
 *
 * @packageDocumentation
 */

import type { DocumentHandle, JsonPath, SaveState } from "../../contracts/document.ts";
import type { DocumentStore } from "../../contracts/host.ts";
import type { DocumentBackup } from "../../contracts/protocol.ts";

/**
 * What became of an edit: `applied` when the store took it, otherwise refused in a way the person can see
 * (`readOnly`: the document cannot be edited now; `locked`: a conflict at its place must be decided first) or
 * `unchanged` when the edit changed nothing.
 */
export type ChangeOutcome = "applied" | "unchanged" | "locked" | "readOnly";

/**
 * An edit as the store ran it.
 */
export interface ChangeReport {
  /** What became of the edit. */
  readonly outcome: ChangeOutcome;
  /** The content the store handed to the update, or `undefined` when it did not run it. */
  readonly given: unknown;
  /** What the update returned, or `undefined` when it did not run. */
  readonly result: unknown;
}

/**
 * An open conflict as the tests see it.
 */
export interface ConflictReport {
  /** The conflict's id. */
  readonly id: string;
  /** The place. */
  readonly path: JsonPath;
  /** The person's value. */
  readonly mine: unknown;
  /** The other value. */
  readonly theirs: unknown;
}

/**
 * Lists the versions of the content a backup keeps for its person: the content with their unsaved changes, and
 * beside it every value of theirs that waited at a conflict, with the place it belongs to.
 *
 * @param backup - the backup as stored
 * @returns the content, and the person's values of open conflicts by place; an order kept for a keyed array is left
 *   out, as it holds no value
 */
export function backupValues(backup: DocumentBackup): { readonly content: unknown; readonly held: readonly { readonly path: JsonPath; readonly mine: unknown }[] } {
  const held = Array.isArray(backup.held) ? backup.held : [];
  return { content: backup.mine, held: held.filter((each) => each.order === undefined).map((each) => ({ path: each.path, mine: each.mine })) };
}

/**
 * A document store as the chaos tests use it.
 */
export class StoreAdapter {
  /** The store. */
  readonly store: DocumentStore;

  /**
   * Wraps a store.
   *
   * @param store - the store
   */
  constructor(store: DocumentStore) {
    this.store = store;
  }

  /**
   * Returns the current handle.
   *
   * @returns the handle of the current snapshot
   */
  private handle(): DocumentHandle<unknown> {
    return this.store.getSnapshot().handle;
  }

  /**
   * Returns the content that is saved.
   *
   * @returns the content
   */
  content(): unknown {
    return this.handle().content;
  }

  /**
   * Returns the person's own version: the content with their value at every open conflict.
   *
   * @returns the person's version
   */
  held(): unknown {
    return this.handle().held;
  }

  /**
   * Lists the open conflicts.
   *
   * @returns the conflicts, in the store's order
   */
  conflicts(): readonly ConflictReport[] {
    return this.handle().conflicts.map((conflict) => ({ id: conflict.id, path: conflict.path, mine: conflict.mine, theirs: conflict.theirs }));
  }

  /**
   * Returns where saving stands.
   *
   * @returns the save state
   */
  saveState(): SaveState {
    return this.handle().saveState;
  }

  /**
   * Tells whether the store accepts edits now.
   *
   * @returns `true` unless it is read-only
   */
  canEdit(): boolean {
    return this.handle().canEdit;
  }

  /**
   * Tells whether the tab holds something unsaved.
   *
   * @returns `true` while it does
   */
  dirty(): boolean {
    return this.handle().dirty;
  }

  /**
   * Tells whether nothing of the person's waits anywhere: nothing unsaved, no conflict, no review, no offered backup.
   *
   * @returns `true` when the store is at rest
   */
  quiet(): boolean {
    const snapshot = this.store.getSnapshot();
    return snapshot.handle.saveState.status === "saved" && !snapshot.handle.dirty && snapshot.handle.conflicts.length === 0 && snapshot.review === null && snapshot.backupCount === 0;
  }

  /**
   * Describes the store's state, for a failure message.
   *
   * @returns the save state, the dirty flag and the counts of conflicts and backups
   */
  describe(): string {
    const snapshot = this.store.getSnapshot();
    return `${JSON.stringify(snapshot.handle.saveState)} dirty=${String(snapshot.handle.dirty)} conflicts=${String(snapshot.handle.conflicts.length)} review=${String(snapshot.review !== null)} backups=${String(snapshot.backupCount)}`;
  }

  /**
   * Tells how many backups are offered.
   *
   * @returns the number of offers
   */
  backupCount(): number {
    return this.store.getSnapshot().backupCount;
  }

  /**
   * Returns the version of the server's content the store has read.
   *
   * @returns the version of the newest summary the store knows
   */
  version(): number {
    return this.store.getSnapshot().summary.version;
  }

  /**
   * Tells whether this tab owns the document's unsaved changes.
   *
   * @returns `false` while another tab of the person owns them and this one is read-only
   */
  owns(): boolean {
    return this.store.getSnapshot().ownership === "owner";
  }

  /**
   * Starts taking the document over from the person's other tab.
   *
   * @returns a promise that settles when this tab owns the document
   */
  claim(): Promise<void> {
    return this.store.claimOwnership();
  }

  /**
   * Returns the backup the person is offered, as the store read it when it made the offer; the storage may hold a newer
   * one under the same key by now. The contract tells only when it was written, so this looks into the store.
   *
   * @returns the backup, or `null` when none is offered
   */
  offered(): DocumentBackup | null {
    const { pending } = this.store as unknown as { readonly pending: readonly { readonly backup: DocumentBackup }[] };
    return pending[0]?.backup ?? null;
  }

  /**
   * Discards the newest offered backup.
   */
  discardBackup(): void {
    this.store.discardBackup();
  }

  /**
   * Tells whether a merge result waits for review.
   *
   * @returns `true` while the store is in review
   */
  inReview(): boolean {
    return this.store.getSnapshot().review !== null;
  }

  /**
   * Returns the error the document type's options threw, if any.
   *
   * @returns the error as text, or `null`
   */
  fault(): string | null {
    const fault = this.store.fault();
    return fault === null ? null : fault.error instanceof Error ? (fault.error.stack ?? fault.error.message) : String(fault.error);
  }

  /**
   * Makes an edit.
   *
   * @param update - computes the next content from the one the store hands it
   * @param restore - whether the edit writes back a value from the content history, which is saved at once
   * @returns what the store handed in, what came back and what became of the edit
   */
  change(update: (current: unknown) => unknown, restore = false): ChangeReport {
    let ran = false;
    let given: unknown;
    let result: unknown;
    const returned: unknown = this.handle().change(
      (current) => {
        ran = true;
        given = current;
        result = update(current);
        return result;
      },
      restore ? { kind: "restore", label: "Restore" } : undefined,
    );
    if (typeof returned === "string") {
      return { outcome: returned as ChangeOutcome, given, result };
    }
    return { outcome: !ran ? "readOnly" : result === given ? "unchanged" : "applied", given, result };
  }

  /**
   * Undoes the latest change.
   *
   * @returns `false` when the store says nothing was undone
   */
  undo(): boolean {
    return (this.handle().history.undo() as unknown) !== false;
  }

  /**
   * Redoes the latest undone change.
   *
   * @returns `false` when the store says nothing was redone
   */
  redo(): boolean {
    return (this.handle().history.redo() as unknown) !== false;
  }

  /**
   * Decides a conflict.
   *
   * @param id - the conflict
   * @param choice - `mine` keeps the person's value, `theirs` takes the other
   */
  decide(id: string, choice: "mine" | "theirs"): void {
    const conflict = this.handle().conflicts.find((candidate) => candidate.id === id);
    if (choice === "mine") {
      conflict?.keepMine();
    } else {
      conflict?.takeTheirs();
    }
  }

  /**
   * Types into the field at a conflict's place: changes the person's held value, never the content.
   *
   * @param id - the conflict
   * @param value - the new value of the person
   * @returns `false` when the store has no such conflict or cannot set a held value
   */
  setMine(id: string, value: unknown): boolean {
    const conflict = this.handle().conflicts.find((candidate) => candidate.id === id) as { readonly setMine?: (next: unknown) => void } | undefined;
    if (conflict?.setMine === undefined) {
      return false;
    }
    conflict.setMine(value);
    return true;
  }

  /**
   * Starts a save without waiting for it.
   */
  flush(): void {
    void this.handle().flush();
  }

  /**
   * Starts a re-read without waiting for it.
   */
  refresh(): void {
    void this.store.refresh();
  }

  /**
   * Starts restoring the newest offered backup without waiting for it.
   */
  restoreBackup(): void {
    void this.store.restoreBackup();
  }

  /**
   * Tells whether the last save was refused for good, so that only the person can go on: by changing the content or
   * by discarding their changes.
   *
   * @returns `true` while the save state is a failure the store does not retry
   */
  refused(): boolean {
    const state = this.saveState();
    return state.status === "failed" && !state.retryable;
  }

  /**
   * Starts discarding every unsaved change and reloading the server's content.
   *
   * @returns a promise that settles when the server's content is shown
   */
  revert(): Promise<void> {
    return this.handle().revert();
  }

  /**
   * Ends a review by taking the server's content, which drops the person's unsaved changes.
   */
  reviewTakeTheirs(): void {
    this.store.takeTheirs();
  }

  /**
   * Sends the content under review again.
   */
  reviewRetry(): void {
    this.store.retryReview();
  }
}
