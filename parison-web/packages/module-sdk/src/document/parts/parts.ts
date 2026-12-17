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
 * The store of a document stored in parts: the head and the parts a view asked for, loaded and saved part by part.
 *
 * @remarks
 * Internal to the SDK; views reach it through `useDocumentParts`.
 * @packageDocumentation
 */

import type { JsonPath, ReadOnlyReason } from "../../contracts/document.ts";
import type { UserReferenceView } from "../../contracts/protocol.ts";
import type { HostBridge, HostClock, HostLocks } from "../../contracts/host.ts";
import type { ReferenceUser } from "../../contracts/references.ts";
import { HEAD_CONFLICT, PART_LIMITS, type PartChange, type PartChanges, type PartsRead, type PartsSaved } from "../../contracts/parts.ts";
import { DOCUMENT_TIMING, type ProblemResult, type UsedLayerView } from "../../contracts/protocol.ts";
import { makeRoom } from "../store/backup.ts";
import { bounded } from "../store/bounded.ts";
import { deepEqual, diff, elementKeys, hasKey, isJsonObject, ownValue, setOwnValue, valueAt, withValueAt, type JsonObject } from "../store/diff.ts";
import { merge, placeIn } from "../store/merge.ts";
import { bringBack, elementPaths, noteRemoved, placeAsIn, withoutElsewhere, type RemovedElement } from "./layersBack.ts";
import { marksAfter, marksOf, rejoin } from "./removedMoves.ts";

/**
 * The prefix of the storage key of a part's backup: `parison.parts.v2:<username>:<documentId>:<tab>:<key>`.
 *
 * @remarks
 * `<tab>` is an id of the store that wrote the backup, so two tabs of one person never remove each other's backups.
 */
export const PART_BACKUP_KEY_PREFIX = "parison.parts.v2";

/**
 * The prefix of the storage key under which a store without Web Locks says that it is alive:
 * `parison.parts.tab.v2:<username>:<documentId>:<tab>`, holding the instant of its last sign of life.
 */
export const PART_TAB_KEY_PREFIX = "parison.parts.tab.v2";

/**
 * The prefix of the storage key of the time of the person's last write to a document in any tab:
 * `parison.parts.clock.v2:<username>:<documentId>`, in milliseconds since the epoch.
 */
export const PART_CLOCK_KEY_PREFIX = "parison.parts.clock.v2";

/**
 * The prefix of the storage key that names the store writing a document for a person, the one tab of the person that
 * saves: `parison.parts.writer.v2:<username>:<documentId>`, holding the store's id in the keys of its backups.
 */
export const PART_WRITER_KEY_PREFIX = "parison.parts.writer.v2";

/**
 * The prefix of the storage key of the writes of a person to a document that were saved last, in any tab:
 * `parison.parts.saved.v2:<username>:<documentId>`, a JSON list of {@link SavedWrite}, the oldest first.
 */
const PART_SAVED_KEY_PREFIX = "parison.parts.saved.v2";

/** How many saved writes the tabs of a person share at most; the oldest give way. */
const SAVED_WRITES_LIMIT = 256;

/**
 * How long a notice of layers that stayed waits for a head that shows them, in milliseconds: the head that puts them
 * back is saved just after the notice, so a read can still show the head from before. A notice whose layers no head
 * showed in that time is dropped untold: the layers may be gone for good by then, and a notice that waited on could
 * name a layer that comes back later for another reason. Layers whose save still waits longer than that, offline,
 * come back without a notice.
 */
const KEPT_NOTICE_WAIT_MS = 600_000;

/** How many of them may be what the person still has to be told; the oldest go first. */
const UNTOLD_LIMIT = 64;

/**
 * Reads a stored list of saved writes.
 *
 * @param text - the stored text, or `null`
 * @returns the writes, the oldest first; none when the text is no such list
 */
function savedWritesOf(text: string | null): SavedWrite[] {
  try {
    const kept: unknown = JSON.parse(text ?? "[]");
    return (Array.isArray(kept) ? (kept as Partial<SavedWrite>[]) : []).filter(
      (write): write is SavedWrite => typeof write === "object" && write !== null && Array.isArray(write.path) && typeof write.at === "number",
    );
  } catch {
    return [];
  }
}

/**
 * Tells whether a saved write is something the person still has to be told.
 *
 * @param write - the write
 * @returns `true` for a removal whose outcome is open and for a layer that was kept
 */
function isUntold({ goneAt, kept }: SavedWrite): boolean {
  return goneAt !== undefined || kept !== undefined;
}

/**
 * Removes the backups of a person's unsaved parts from the storage, at the sign-out where they chose to discard them;
 * the backups of other people of the browser stay.
 *
 * @param storage - the storage, or `null`
 * @param username - the person's login name
 */
export function clearPartBackups(storage: Storage | null, username: string): void {
  if (storage === null) {
    return;
  }
  try {
    const prefix = `${PART_BACKUP_KEY_PREFIX}:${username}:`;
    const keys: string[] = [];
    for (let index = 0; index < storage.length; index++) {
      const key = storage.key(index);
      if (key?.startsWith(prefix) === true) {
        keys.push(key);
      }
    }
    for (const key of keys) {
      storage.removeItem(key);
    }
  } catch {
    // A storage that refuses access holds nothing this tab can remove.
  }
}

/**
 * Removes the saved writes of a person and the ids of the conflicts they decided from the storage, at sign-out: they
 * are values the server already holds and questions already answered, not unsaved work, so nothing a person is meant to
 * find again goes with them.
 *
 * @remarks
 * What the person still has to be told stays until they open the document again: which layers they removed came back,
 * and which were kept. Those records name layers and documents, never their content.
 *
 * @param storage - the storage, or `null`
 * @param username - the person's login name
 */
export function clearSavedWrites(storage: Storage | null, username: string): void {
  if (storage === null) {
    return;
  }
  try {
    const prefix = `${PART_SAVED_KEY_PREFIX}:${username}:`;
    const decided = `${PART_DECIDED_KEY_PREFIX}:${username}:`;
    const keys: string[] = [];
    for (let index = 0; index < storage.length; index++) {
      const key = storage.key(index);
      if (key !== null && (key.startsWith(prefix) || key.startsWith(decided))) {
        keys.push(key);
      }
    }
    for (const key of keys) {
      if (key.startsWith(decided)) {
        storage.removeItem(key);
        continue;
      }
      const untold = savedWritesOf(storage.getItem(key)).filter(isUntold);
      if (untold.length === 0) {
        storage.removeItem(key);
      } else {
        storage.setItem(key, JSON.stringify(untold));
      }
    }
  } catch {
    // A storage that refuses access holds nothing this tab can remove.
  }
}

/** How often a store looks for the backups of tabs that are gone and, without Web Locks, renews its sign of life. */
export const PART_TAB_HEARTBEAT_MS = 10_000;

/**
 * How long after its last sign of life a tab without Web Locks counts as gone.
 *
 * @remarks
 * Browsers run the timers of a tab hidden for long as rarely as once a minute, so a live tab can seem gone. That is
 * safe: a store that finds it was silent this long gives up every change whose backup another store took meanwhile.
 */
export const PART_TAB_LEASE_MS = 45_000;

/** How many saves without an answer a store remembers per part, to recognize one of them on the server later. */
export const PART_UNCONFIRMED_LIMIT = 8;

/**
 * The prefix of the storage key of the person's held versions: `parison.parts.held.v3:<username>:<documentId>:<key>`,
 * holding a list of conflicts, oldest first.
 */
export const PART_DISCARDED_KEY_PREFIX = "parison.parts.held.v3";

/**
 * The prefix of the storage key of the conflicts a person decided: `parison.parts.decided.v1:<username>:<documentId>`,
 * holding their ids, oldest first. It tells the person's other tabs, which may still list them.
 */
export const PART_DECIDED_KEY_PREFIX = "parison.parts.decided.v1";

/** How many decided conflicts the storage names per document; the oldest are forgotten first. */
export const PART_DECIDED_LIMIT = 256;

/**
 * The bounds of the backups of unsaved parts in the browser's storage.
 *
 * @remarks
 * Only unsaved parts are backed up, never the whole document, and only as many as fit into these bounds; when more
 * are unsaved, the snapshot's `backupFull` says so.
 */
export const PART_BACKUP_LIMITS: Readonly<{ readonly maxParts: number; readonly maxBytes: number }> = Object.freeze({
  maxParts: 256,
  maxBytes: 2 * 1024 * 1024,
});

/** How many loaded parts a store keeps before it drops clean parts no view wants any more. */
export const PART_CACHE_LIMIT = 4096;

/** How often one save merges conflicting parts and tries again before it gives up until the next change. */
export const PART_CONFLICT_ATTEMPTS = 4;

/** The size of one save request the store aims at, in UTF-8 bytes: half of the server's body limit. */
const SAVE_BUDGET_BYTES = PART_LIMITS.maxBodyBytes / 2;

/** Encodes text as UTF-8 to measure request sizes as the server does. */
const UTF8 = new TextEncoder();

/**
 * Where a parts store stands.
 *
 * @remarks
 * - `loading`: the head is being read, or the person is back in a document they left and what was stored meanwhile is
 *   read first; edits are refused until then, though a head that is known already is shown.
 * - `saved`: everything loaded is on the server.
 * - `pending`: there are unsaved changes; a save starts after a pause.
 * - `saving`: a save is in flight.
 * - `failed`: the last save failed; the store tries again with growing pauses.
 * - `rejected`: the server refused some parts as they are, for example because the module rejects them or they are
 *   too large; `rejected` in the snapshot names them. Those parts stay unsaved and backed up until they are changed
 *   again; every other part is still saved.
 * - `readOnly`: changes are refused; `readOnly` names why.
 *
 * @category Document
 */
export type PartsStatus = "loading" | "saved" | "pending" | "saving" | "failed" | "rejected" | "readOnly";

/**
 * What a parts store holds at one moment.
 *
 * @typeParam H - the head
 * @typeParam P - a part
 * @category Document
 */
export interface PartsSnapshot<H, P> {
  /** Where the store stands. */
  readonly status: PartsStatus;
  /** Why changes are refused, or `null` while they are not. */
  readonly readOnly: ReadOnlyReason | null;
  /** The server's explanation of the last failure, or `null`. */
  readonly message: string | null;
  /** The head with local changes, or `undefined` before it is loaded. */
  readonly head: H | undefined;
  /** The loaded parts that exist, with local changes, by key. */
  readonly parts: ReadonlyMap<string, P>;
  /** Every key whose state is known: loaded parts and parts known not to exist. */
  readonly loadedKeys: ReadonlySet<string>;
  /** The keys of the parts with unsaved changes, sorted; the head is `@head`. */
  readonly dirtyKeys: readonly string[];
  /** Whether unsaved parts exist that did not fit into the backup bounds. */
  readonly backupFull: boolean;
  /** How many unsaved parts the store took over from backups when it opened. */
  readonly restoredFromBackup: number;
  /**
   * The person's changes that met someone else's saved change at the same place, held and not saved, oldest first,
   * until the person decides each with `keepMine` or `takeTheirs`; they are kept in the browser's storage meanwhile.
   */
  readonly conflicts: readonly PartConflict[];
  /** The parts, and `@head`, the server refused, with its explanation; they are not sent again until changed. */
  readonly rejected: ReadonlyMap<string, string>;
}

/**
 * A value of the person's that another person's decision replaced in a part or the head: someone kept their own held
 * version over it.
 *
 * @category Document
 */
export interface PartReplaced {
  /** The part key, or `@head`. */
  readonly key: string;
  /** The place in the part. */
  readonly path: JsonPath;
  /** The person's value that was replaced, `undefined` when it was removed. */
  readonly mine: unknown;
  /** The value that replaced it, `undefined` when the decision removed it. */
  readonly theirs: unknown;
  /** Who decided, as far as the store knows, or `null`. */
  readonly by: UserReferenceView | null;
  /**
   * Puts the person's value back as a change of theirs. When the place holds something else than the decision's value
   * by then, a third person changed it after the decision: the value is held as a conflict instead of saved over that
   * change; one not read yet meets the save's version check and is held the same way.
   *
   * @returns `true` when the change was taken or held, `false` while the store is read-only or the part is not loaded
   */
  undo(): boolean;
}

/**
 * A layer that stayed because documents still use its objects: the person deleted it, the server refused to let it go,
 * and the store put it back.
 *
 * @category Document
 */
export interface PartsLayerKept {
  /** The layer's id. */
  readonly id: string;
  /** The layer as it is in the head again, with what the person had changed in it before they deleted it. */
  readonly content: unknown;
  /** The documents the person sees that use the layer's objects, each once, by name. */
  readonly documents: readonly ReferenceUser[];
}

/**
 * The start of the id of a parts save that decides against another person's value; whoever's value such a save
 * replaces is told.
 */
export const PART_DECISION_PREFIX = "keep_";

/** The start of the id of any other parts save that says what it removed from the head. */
const PART_SAVE_PREFIX = "save_";

/** How many places of its own saves a store remembers, to tell a decision against one of them. */
const OWN_SAVED_LIMIT = 512;

/**
 * A change of the person that met someone else's saved change of the same part, held for the person's decision: the
 * part keeps the saved value, and the person's version waits here, never saved over a value the person did not see.
 *
 * @remarks
 * - `removed-by-them`: someone removed the part while the person changed it; the part stays removed, and `discarded`
 *   is the person's version, which keeping it creates again.
 * - `removed-by-me`: the person removed the part while someone changed it; the part stays with their change, and
 *   keeping the person's choice removes it after all. `discarded` is `undefined`.
 * - `edited-both`: both changed the same places; the part holds the other value there, `discarded` is the person's
 *   version of the whole part and `paths` names the places. Inside a part, one side removing an object or a list the
 *   other changed inside is such a place too.
 *
 * Two tabs of one person that both changed a place are no two people: the later write stands there, and the earlier
 * one is listed the same way, with `discarded` the version that did not stand. So a part removed in one tab and
 * changed later in another tab that still showed it is there again with that change, and the removal is listed.
 *
 * @category Document
 */
export interface PartConflict {
  /** Names the conflict, for `keepMine` and `takeTheirs`. */
  readonly id: string;
  /** The part key, or `@head`. */
  readonly key: string;
  /** How the versions disagreed. */
  readonly kind: "removed-by-them" | "removed-by-me" | "edited-both";
  /** The person's version that was not saved, `undefined` for a removal. */
  readonly discarded: unknown;
  /** The places both changed, for `edited-both`; empty otherwise. */
  readonly paths: readonly JsonPath[];
  /** When the merge happened, as an ISO 8601 instant. */
  readonly at: string;
  /**
   * Whether the server refused the person's version because a rule does not let them change this part (a module or
   * scope rule), rather than someone else having changed it. The part keeps the saved version, nothing of the
   * person's was stored, and `discarded` waits for their decision like any held version: `keepMine` tries it again,
   * which the server refuses again while the rule stands, `takeTheirs` drops it.
   *
   * @defaultValue false
   */
  readonly refused?: boolean;
}

/**
 * One part, or the head, as the store holds it.
 */
interface Entry {
  /** The content the server last acknowledged; `undefined` when the part does not exist there. */
  base: unknown;
  /** The revision of {@link Entry.base}; `0` for a part that does not exist. */
  baseRevision: number;
  /** The content with local changes; `undefined` when the part is removed or does not exist. */
  mine: unknown;
  /**
   * The saves of this part that were sent on {@link Entry.baseRevision} and never answered: the server may hold any
   * one of them, so a version read later is first compared with them.
   */
  unconfirmed: Unconfirmed[];
  /**
   * The document's version in which the server said that the part does not exist, which tells an older version of the
   * part from a newer one; meaningless while {@link Entry.base} exists, as its revision tells then.
   */
  goneAt: number;
  /**
   * When the person last wrote each place of the part in this tab, or in a tab whose backup this store took over, by
   * the JSON text of the place; kept after the save, to order the writes of one person's tabs.
   */
  writes: Map<string, Write>;
  /**
   * For the head: what the person had made of the elements they removed since {@link Entry.base}, by id, so that a
   * layer the server does not let go comes back with it.
   */
  removed: Map<string | number, RemovedElement>;
  /** For the head: the marks of what the last saves of {@link Entry.base} removed, see {@link marksOf}. */
  marks: readonly string[];
}

/**
 * One place of a part the person wrote, and when.
 */
interface Write {
  /** The place. */
  readonly path: JsonPath;
  /** When it was written, in milliseconds since the epoch on the bridge's clock. */
  readonly at: number;
  /** The print of the value written, see {@link printOf}; absent in a backup that does not know it. */
  readonly print?: string;
  /**
   * The print of what the person saw there before they wrote, typing on in one place counting as one write; absent in
   * a backup that does not know it. A write of another tab it does not match is one they did not see.
   */
  readonly over?: string;
  /**
   * When the person began the typing {@link Write.over} names what was there before, in milliseconds since the epoch on
   * the bridge's clock; absent in a backup that does not know it. A write of another tab after it is one they did not
   * see, even where it left the place as it was before that typing, as a removal of what was created in it does.
   */
  readonly from?: number;
}

/**
 * A write that was saved, as the person's tabs share it.
 */
interface SavedWrite extends Write {
  /** The part key, or `@head`. */
  readonly key: string;
  /** For a removal from the head: the first revision of the head without the element. */
  readonly goneAt?: number;
  /** With {@link SavedWrite.goneAt}: the ids of the removed element and of what it held that is gone with it. */
  readonly ids?: readonly (string | number)[];
  /** No write but a refusal nobody heard of: the layers that stayed as documents use them, see {@link PartsLayerKept}. */
  readonly kept?: readonly Pick<PartsLayerKept, "id" | "documents">[];
  /**
   * The document's version after the save that stored the word; absent when unknown. A tab whose base is newer has seen
   * what followed the word, so a later value with the same print is no longer that word.
   */
  readonly stored?: number;
}

/**
 * The content of a save whose answer the store has not seen.
 */
interface Unconfirmed {
  /** The content that was sent; absent when the save removes the part. */
  readonly content?: unknown;
  /** The revision the save was based on; the server stores it only while the part still has that revision. */
  readonly baseRevision: number;
  /** Whether a request with this content ended without an answer, so that the server may hold it; absent otherwise. */
  readonly lost?: boolean;
}

/**
 * A backup of one unsaved part as stored in the browser.
 */
interface PartBackup {
  /** The content the change was based on; absent when the part did not exist. */
  readonly base?: unknown;
  /** The content with the change; absent when the change removes the part. */
  readonly mine?: unknown;
  /** The revision of the base. */
  readonly baseRevision: number;
  /** Without a base: a version of the document in which the part was missing; absent in older backups. */
  readonly goneAt?: number;
  /** The saves of the change that were sent and never answered; absent when there are none. */
  readonly unconfirmed?: readonly Unconfirmed[];
  /** The places where the change differs from its base, with the time each was written; absent in older backups. */
  readonly writes?: readonly Write[];
  /** What the person had made of the elements they removed from the head; absent when there is none. */
  readonly removed?: readonly RemovedElement[];
  /** The data version both contents are in. */
  readonly dataVersion: number;
  /** When the backup was written, as an ISO 8601 instant. */
  readonly at: string;
}

/**
 * Merges one part three-way: what only one side changed is taken, and a place both changed keeps the server's value,
 * the local change being held for the person to decide (see {@link mergePartReport}).
 *
 * @example
 * ```ts
 * mergePart({ a: 1, b: 1 }, { a: 2, b: 1 }, { a: 1, b: 3 }); // { a: 2, b: 3 }
 * mergePart({ a: 1, b: 1 }, { a: 2, b: 1 }, { a: 5, b: 1 }); // { a: 5, b: 1 }: theirs stays, mine is held
 * mergePart({ a: 1 }, undefined, { a: 2 });                  // { a: 2 }: their edit stays, the removal is held
 * ```
 *
 * @param base - the content both sides started from, `undefined` when the part did not exist
 * @param mine - the local content, `undefined` when removed
 * @param theirs - the server's content, `undefined` when removed or not existing
 * @returns the merged content, `undefined` for a removed part
 */
export function mergePart(base: unknown, mine: unknown, theirs: unknown): unknown {
  return mergePartReport(base, mine, theirs).value;
}

/**
 * Merges one part three-way as {@link mergePart} does, and says which of the person's changes it held back.
 *
 * @remarks
 * Nothing someone else saved is replaced or removed by a change of the person who never saw it: where both changed a
 * place, and where one side removed what the other changed (the whole part, or an object or list inside it), the
 * result keeps the server's side and the conflict holds the person's version in `discarded`.
 *
 * @param base - the content both sides started from, `undefined` when the part did not exist
 * @param mine - the local content, `undefined` when removed
 * @param theirs - the server's content, `undefined` when removed or not existing
 * @returns the merged content and the conflict, or `null` when nothing of the person's was held back
 */
export function mergePartReport(
  base: unknown,
  mine: unknown,
  theirs: unknown,
): { readonly value: unknown; readonly conflict: Omit<PartConflict, "id" | "key" | "at"> | null } {
  if (deepEqual(mine, base)) {
    return { value: theirs, conflict: null };
  }
  if (deepEqual(theirs, base) || deepEqual(theirs, mine)) {
    return { value: mine, conflict: null };
  }
  if (theirs === undefined) {
    return { value: undefined, conflict: { kind: "removed-by-them", discarded: mine, paths: [] } };
  }
  if (mine === undefined) {
    return { value: theirs, conflict: { kind: "removed-by-me", discarded: undefined, paths: [] } };
  }
  const merged = merge(base === undefined ? {} : base, mine, theirs, { prefer: "theirs", removalWins: false, followMoves: true });
  return {
    value: merged.value,
    conflict:
      merged.conflicts.length === 0
        ? null
        : { kind: "edited-both", discarded: mine, paths: merged.conflicts.map((conflict) => conflict.path) },
  };
}

/**
 * Returns the storage key of a part's backup.
 *
 * @param username - the user
 * @param documentId - the document
 * @param tab - the id of the store that writes it, without `:`
 * @param key - the part key, or `@head`
 * @returns the key
 */
export function partBackupKey(username: string, documentId: string, tab: string, key: string): string {
  return `${PART_BACKUP_KEY_PREFIX}:${username}:${documentId}:${tab}:${key}`;
}

/**
 * Returns the storage key of the person's held versions of a part.
 *
 * @param username - the user
 * @param documentId - the document
 * @param key - the part key, or `@head`
 * @returns the key
 */
export function partDiscardedKey(username: string, documentId: string, key: string): string {
  return `${PART_DISCARDED_KEY_PREFIX}:${username}:${documentId}:${key}`;
}

/**
 * Returns the storage key under which a store without Web Locks says that it is alive.
 *
 * @param username - the user
 * @param documentId - the document
 * @param tab - the id of the store, without `:`
 * @returns the key
 */
export function partTabKey(username: string, documentId: string, tab: string): string {
  return `${PART_TAB_KEY_PREFIX}:${username}:${documentId}:${tab}`;
}

/**
 * Returns the name of the Web Lock a store holds for as long as it is open.
 *
 * @param username - the user
 * @param documentId - the document
 * @param tab - the id of the store
 * @returns the name
 */
export function partTabLock(username: string, documentId: string, tab: string): string {
  return `parison-parts:${username}:${documentId}:${tab}`;
}

/**
 * Returns the base to merge a server's version against when the server may hold one of the store's own unanswered
 * saves: the known base, with every place replaced by the server's value where that value is one the store sent.
 *
 * @remarks
 * A save whose answer was lost may have been stored. The version read afterwards then starts from that save, not from
 * the base the store still holds, and a three-way merge against the old base would take the store's own earlier
 * values for someone else's changes. A place whose value on the server equals a value the store sent there holds no
 * news for the store, whoever wrote it, so it counts as unchanged; every other place keeps the known base. Objects
 * are compared property by property and lists whose elements have an `id` element by element, everything else as a
 * whole.
 *
 * @example
 * ```ts
 * // The store sent { a: 2 } on base { a: 1 }; the answer was lost, and someone else added b meanwhile.
 * unansweredBase({ a: 1 }, [{ a: 2 }], { a: 2, b: 5 }); // { a: 2 }: a is the store's own, b is news
 * ```
 *
 * @param base - the content the server last acknowledged, `undefined` when the part did not exist
 * @param sent - the contents sent without an answer, `undefined` for a removal
 * @param theirs - the server's content now, `undefined` when the part does not exist
 * @returns the base to merge against
 */
export function unansweredBase(base: unknown, sent: readonly unknown[], theirs: unknown): unknown {
  if (sent.some((content) => deepEqual(content, theirs))) {
    return theirs;
  }
  const lists = sent.filter(isKeyedList);
  if (lists.length > 0 && isKeyedList(theirs) && (base === undefined || isKeyedList(base))) {
    return unansweredList(base ?? [], lists, theirs);
  }
  const objects = sent.filter(isJsonObject);
  if (objects.length === 0 || !isJsonObject(theirs) || (base !== undefined && !isJsonObject(base))) {
    return base;
  }
  const known = base ?? {};
  const result: Record<string, unknown> = {};
  for (const key of new Set([...Object.keys(known), ...Object.keys(theirs)])) {
    const value = unansweredBase(ownValue(known, key), objects.map((content) => ownValue(content, key)), ownValue(theirs, key));
    if (value !== undefined) {
      setOwnValue(result, key, value);
    }
  }
  return base === undefined && Object.keys(result).length === 0 ? undefined : result;
}

/**
 * Returns the base of a list whose elements have an `id`, as {@link unansweredBase} does for each of them.
 *
 * @param base - the list the server last acknowledged
 * @param sent - the lists sent without an answer
 * @param theirs - the server's list now
 * @returns the list to merge against, in the server's order when one of the sent lists has that order, otherwise in
 *   the order of the known base
 */
function unansweredList(base: readonly JsonObject[], sent: readonly (readonly JsonObject[])[], theirs: readonly JsonObject[]): unknown {
  const keyed = (list: readonly JsonObject[]): Map<string, JsonObject> => new Map(elementKeys(list).map((key, index) => [key, list[index] as JsonObject]));
  const known = keyed(base);
  const now = keyed(theirs);
  const own = sent.map(keyed);
  const result = new Map<string, unknown>();
  for (const key of new Set([...known.keys(), ...now.keys()])) {
    const value = unansweredBase(known.get(key), own.map((list) => list.get(key)), now.get(key));
    if (value !== undefined) {
      result.set(key, value);
    }
  }
  const stored = own.find((list) => deepEqual([...list.keys()].filter((key) => now.has(key)), [...now.keys()].filter((key) => list.has(key))));
  const order: string[] = [];
  for (const source of stored === undefined ? [known, now] : [stored, now, known]) {
    const keys = [...source.keys()];
    for (const key of keys) {
      if (result.has(key) && !order.includes(key)) {
        order.splice(placeIn(order, keys, key), 0, key);
      }
    }
  }
  return order.map((key) => result.get(key));
}

/**
 * Tells whether a value is a list whose elements each have an `id` of their own.
 *
 * @param value - the value
 * @returns `true` for such a list, and for an empty one
 */
function isKeyedList(value: unknown): value is readonly JsonObject[] {
  return Array.isArray(value) && hasKey(value, "id");
}

/**
 * Lists the places an edit of a part wrote.
 *
 * @remarks
 * A part that is created counts as written property by property, so two tabs that create the same part with
 * different properties wrote different places; a part that is removed counts as written as a whole.
 *
 * @param before - the content before, `undefined` when the part did not exist
 * @param after - the content after, `undefined` when the part is removed
 * @returns the places
 */
function writtenPlaces(before: unknown, after: unknown): JsonPath[] {
  return diff(before === undefined && isJsonObject(after) ? {} : before, after);
}

/**
 * Tells whether a write of a list says only how its elements are ordered, so that it has no say about a place inside
 * one of them.
 *
 * @param content - the content
 * @param list - the place that was written
 * @param inner - the other place
 * @returns `true` when the first place is a list with ids and the other one lies in one of its elements
 */
function onlyOrders(content: unknown, list: JsonPath, inner: JsonPath): boolean {
  return inner.length > list.length && typeof inner[list.length] === "object" && isKeyedList(valueAt(content, list));
}

/**
 * Tells whether a place is a list with ids in two versions, so that a write of it says how its elements are ordered.
 *
 * @param left - a version
 * @param right - the other version
 * @param path - the place
 * @returns `true` when both versions have such a list there
 */
function placesOrder(left: unknown, right: unknown, path: JsonPath): boolean {
  return isKeyedList(valueAt(left, path)) && isKeyedList(valueAt(right, path));
}

/**
 * Orders the elements of a list as another version of the list has them, and changes nothing in them.
 *
 * @param list - the list
 * @param model - the version whose order counts
 * @returns the same elements in that order; one the other version lacks stays next to its neighbors
 */
function orderedAs(list: unknown, model: unknown): unknown {
  if (!isKeyedList(list) || !isKeyedList(model)) {
    return list;
  }
  const keys = elementKeys(list);
  const byKey = new Map(list.map((element, index) => [keys[index] as string, element]));
  const order: unknown[] = elementKeys(model).filter((key) => byKey.has(key));
  for (const key of keys) {
    if (!order.includes(key)) {
      order.splice(placeIn(order, keys, key), 0, key);
    }
  }
  return order.map((key) => byKey.get(key as string));
}

/**
 * Returns content with one place as another content has it: its order for a place that only orders a keyed list, and
 * its value otherwise.
 *
 * @param from - the content to take the place from
 * @param changed - the content whose difference from `from` tells whether the place only orders a list
 * @param content - the content
 * @param path - the place, not the whole content
 * @returns the content with that place
 */
function placeFrom(from: unknown, changed: unknown, content: unknown, path: JsonPath): unknown {
  return placesOrder(from, changed, path)
    ? withValueAt(content, path, orderedAs(valueAt(content, path), valueAt(from, path)))
    : placeAsIn(from, content ?? {}, path, mergePart);
}

/**
 * Tells whether taking the person's last word would make an element of their own version vanish that nobody removed.
 *
 * @remarks
 * An element the base held and the server no longer holds was removed by the person's last word or by someone else:
 * it may go. Any other element of the person's version is a new one or a move, and it stays.
 *
 * @param base - the content the person started from
 * @param theirs - the server's content
 * @param mine - the person's version
 * @param placed - the person's version with the last word taken
 * @returns `true` when an element of `mine` is missing in `placed` that the base did not hold or the server still holds
 */
function losesElements(base: unknown, theirs: unknown, mine: unknown, placed: unknown): boolean {
  const before = elementPaths(base);
  const server = elementPaths(theirs);
  const after = elementPaths(placed);
  for (const id of elementPaths(mine).keys()) {
    if (!after.has(id) && !(before.has(id) && !server.has(id))) {
      return true;
    }
  }
  return false;
}

/**
 * Returns what the person saw at a place before they wrote there.
 *
 * @param entry - the entry
 * @param path - the place
 * @returns the print of it, see {@link Write.over}; of what the base holds when the write itself was not noted
 */
function seenBefore(entry: Entry, path: JsonPath): string {
  return entry.writes.get(JSON.stringify(path))?.over ?? printOf(valueAt(entry.base, path));
}

/**
 * Finds where a version of the head still has what the person removed as a whole in another tab.
 *
 * @remarks
 * A layer may have left the removed group in this tab before, and what the group held then was removed all the same.
 *
 * @param write - the person's write in the other tab
 * @param entry - the entry whose version it is
 * @param theirs - the server's head, which holds that write
 * @returns the places, an element before what it holds; none when the write removed nothing, or not what the base holds
 */
function removedElsewhere(write: Write, entry: Entry, theirs: unknown): JsonPath[] {
  const removed = valueAt(entry.base, write.path);
  if (write.path.length === 0 || removed === undefined || valueAt(theirs, write.path) !== undefined || write.over !== printOf(removed)) {
    return [];
  }
  const server = elementPaths(theirs);
  const places = elementPaths(entry.mine);
  return [...elementPaths([removed]).keys()].flatMap((id) => (server.has(id) ? [] : [places.get(id) ?? []])).filter((path) => path.length > 0);
}

/**
 * Returns a short text that tells a value from every other, to recognize later a value the person wrote.
 *
 * @param value - the value, `undefined` for a removed place
 * @returns the value's length and a 32-bit FNV-1a hash of its JSON text, never the text itself, because the print is kept in the browser's storage after a clean save
 */
function printOf(value: unknown): string {
  const text = value === undefined ? "" : JSON.stringify(value);
  let hash = 0x811c9dc5;
  for (let index = 0; index < text.length; index++) {
    hash = Math.imul(hash ^ text.charCodeAt(index), 0x01000193);
  }
  return `${String(text.length)}:${(hash >>> 0).toString(16)}`;
}

/**
 * Returns content with one place set to a value, as `withValueAt` does, and with an element of a keyed list added
 * again at the list's end when someone removed it meanwhile.
 *
 * @param content - the content
 * @param path - the place
 * @param value - the value, `undefined` to remove the place
 * @returns the new content
 */
function placeValue(content: unknown, path: JsonPath, value: unknown): unknown {
  const last = path.at(-1);
  if (value !== undefined && typeof last === "object" && valueAt(content, path) === undefined) {
    const list = valueAt(content, path.slice(0, -1));
    if (Array.isArray(list)) {
      return withValueAt(content, path.slice(0, -1), [...(list as unknown[]), value]);
    }
  }
  return withValueAt(content, path, value);
}

/**
 * Finds the elements of a list of the head that the person had somewhere else.
 *
 * @param held - the person's version
 * @param list - the list as the head has it; anything but a keyed list has none
 * @param path - where the list is in the person's version
 * @returns where the person had them
 */
function movedOut(held: unknown, list: unknown, path: JsonPath): readonly JsonPath[] {
  if (!Array.isArray(list) || !hasKey(list, "id")) {
    return [];
  }
  const kept = elementPaths(held);
  const place = JSON.stringify(path);
  return (list as JsonObject[]).flatMap((each) => {
    const own = kept.get(each["id"] as string | number);
    return own === undefined || JSON.stringify(own.slice(0, -1)) === place ? [] : [own];
  });
}

/**
 * Returns the head with the elements of a list of the person's version back in it, wherever they lie by now, so that
 * putting the list back leaves none of them in two places.
 *
 * @param held - the person's version
 * @param head - the head
 * @param path - the place in the person's version; anything but a keyed list changes nothing
 * @param at - the same place in the head
 * @returns the head
 */
function gathered(held: unknown, head: unknown, path: JsonPath, at: JsonPath): unknown {
  const list = valueAt(held, path);
  if (!Array.isArray(list) || !hasKey(list, "id")) {
    return head;
  }
  const place = JSON.stringify(at);
  return (list as JsonObject[]).reduce<unknown>((tree, each) => {
    const id = each["id"] as string | number;
    const there = elementPaths(tree).get(id);
    return there === undefined || JSON.stringify(there.slice(0, -1)) === place ? tree : placeAsIn(held, tree, [...path, { id }], mergePart);
  }, head);
}

/**
 * Returns the head with one place as the person's held version has it, wherever the element it belongs to is by now.
 *
 * @remarks
 * An element that was moved keeps its new place and takes the value there. One that is gone comes back with what it is
 * in, or there would be nothing to put the value into and keeping it would do nothing. Where the place is all that
 * differs, the place is what the person keeps: the element goes back there, and one that somebody else put into a list
 * goes back to where the person had it instead of vanishing with the list.
 *
 * @param held - the person's version
 * @param head - the head
 * @param path - the place in the person's version
 * @returns the head with the person's value
 */
function keepInTree(held: unknown, head: unknown, path: JsonPath): unknown {
  const value = valueAt(held, path);
  const end = path.findLastIndex((segment) => typeof segment === "object") + 1;
  const element = path[end - 1];
  if (value === undefined || typeof element !== "object") {
    const moved = movedOut(held, valueAt(head, path), path);
    if (moved.length > 0) {
      return moved.reduce<unknown>((tree, own) => placeAsIn(held, tree, own, mergePart), head);
    }
    // An element the person removed may lie elsewhere by now; their removal means the element, not the place.
    const there = end === path.length && typeof element === "object" && !elementPaths(held).has(element.id) ? elementPaths(head).get(element.id) : undefined;
    const tree = gathered(held, head, path, path);
    return placeValue(tree, valueAt(tree, path) === undefined ? (there ?? path) : path, value);
  }
  const isThere = valueAt(head, path.slice(0, end)) !== undefined;
  const at = isThere ? path.slice(0, end) : elementPaths(head).get(element.id);
  if (at === undefined) {
    return bringBack(held, head, [element.id], new Map(), mergePart).value;
  }
  if (end === path.length && !isThere && deepEqual(valueAt(head, at), value)) {
    return placeAsIn(held, head, path, mergePart);
  }
  const place = [...at, ...path.slice(end)];
  const moved = movedOut(held, valueAt(head, place), path);
  if (moved.length > 0) {
    return moved.reduce<unknown>((tree, own) => placeAsIn(held, tree, own, mergePart), head);
  }
  return end === path.length ? placeValue(head, place, withoutElsewhere(value, head, at)) : placeValue(gathered(held, head, path, place), place, value);
}

/**
 * Finds what the person removed from the head and a merge kept, because someone else moved something into it or it
 * elsewhere. Without a word about it their removal would be gone unnoticed.
 *
 * @param base - the version both started from
 * @param mine - the person's version
 * @param merged - what the merge made of it
 * @param told - the places a conflict names already
 * @returns where those elements are in the merged version, without what lies inside another one of them
 */
function cameBack(base: unknown, mine: unknown, merged: unknown, told: readonly JsonPath[]): readonly JsonPath[] {
  const before = elementPaths(base);
  const now = elementPaths(mine);
  const places: JsonPath[] = [];
  for (const [id, path] of elementPaths(merged)) {
    if (before.has(id) && !now.has(id) && ![...told, ...places].some((each) => holds(each, path))) {
      places.push(path);
    }
  }
  return places;
}

/**
 * Takes out of a merged head what somebody else removed while the person only took an unanswered move of it back.
 *
 * @remarks
 * A save that moved an element lacks it in its old list, as a version does from which somebody removed it. Such a
 * save never removes the element from the whole head, though, so one that is gone there was removed by somebody else.
 *
 * @param entry - the entry of the head, which looks like its base
 * @param merged - the merged head
 * @param theirs - the server's head
 * @returns the merged head without those elements
 */
function withoutRemoved(entry: Pick<Entry, "base" | "unconfirmed">, merged: unknown, theirs: unknown): unknown {
  const stored = elementPaths(theirs);
  const sent = entry.unconfirmed.map((save) => elementPaths(save.content));
  let value = merged;
  for (const id of elementPaths(entry.base).keys()) {
    const path = elementPaths(value).get(id);
    if (path === undefined || stored.has(id) || sent.length === 0 || !sent.every((paths) => paths.has(id))) {
      continue;
    }
    if (![...elementPaths(valueAt(value, path)).keys()].some((inner) => stored.has(inner))) {
      value = withValueAt(value, path, undefined);
    }
  }
  return value;
}

/**
 * Forgets that saves of an entry ended without an answer, once the server answered a later one.
 *
 * @param entry - the entry
 */
function answered(entry: Entry): void {
  entry.unconfirmed = entry.unconfirmed.map((save) => {
    const { lost, ...rest } = save;
    return lost === true ? rest : save;
  });
}

/**
 * Tells whether a place is another one, or the other one lies in it.
 *
 * @param outer - the place
 * @param inner - the other place
 * @returns `true` when it holds the other place
 */
function holds(outer: JsonPath, inner: JsonPath): boolean {
  return outer.length <= inner.length && overlaps(outer, inner);
}

/**
 * Tells whether one place lies in the other or both are the same.
 *
 * @param left - a place
 * @param right - another place
 * @returns `true` when one path starts with the other
 */
function overlaps(left: JsonPath, right: JsonPath): boolean {
  const shared = Math.min(left.length, right.length);
  for (let index = 0; index < shared; index++) {
    if (JSON.stringify(left[index]) !== JSON.stringify(right[index])) {
      return false;
    }
  }
  return true;
}

/**
 * Returns a random id of a store, for the keys of its backups.
 *
 * @returns sixteen hex digits
 */
function tabId(): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  return [...bytes].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * The stores whose last save is still under way after the person left the document, by the clock of their page and then
 * by person, project and document. Every view gets a bridge of its own; the clock is what all bridges of a page share.
 */
const leaving = new WeakMap<HostClock, Map<string, PartsStore>>();

/**
 * The store of one document stored in parts.
 *
 * @remarks
 * - The head is read when the store starts; parts are read when some owner wants them ({@link PartsStore.want}), in
 *   requests of at most `PART_LIMITS.maxKeysPerRead` keys, again for keys the server omitted.
 * - A change marks its part dirty; saving follows `DOCUMENT_TIMING` (a pause of `quietMs`, at most `maxDelayMs`
 *   after the first change) and sends only dirty parts, in requests of at most `PART_LIMITS.maxPartsPerSave` parts
 *   and half of the server's body limit, measured in UTF-8 bytes.
 * - **The head goes last.** A save of several requests sends the parts first and the head only with the last
 *   request, after every earlier one was stored. While such a save runs, other readers see the parts of the requests
 *   stored so far beside the previous head; a head this store saves never names parts it has not saved yet. When a
 *   request fails, the head is not sent.
 * - A `version-conflict` re-reads the parts it names, merges each three-way with {@link mergePartReport} and saves
 *   again, up to {@link PART_CONFLICT_ATTEMPTS} times. Where both changed a place, or one removed what the other
 *   changed, the part keeps the saved value and the person's version is held: listed in the snapshot's `conflicts`
 *   and kept in the storage under {@link partDiscardedKey} until the person decides it with
 *   {@link PartsStore.keepMine} or {@link PartsStore.takeTheirs}. A part can have several such entries; a later one
 *   never replaces an earlier one.
 * - **A save without an answer may have been stored.** The store remembers what it sent until an answer or a newer
 *   revision settles it, in the backup too, and merges a version it reads later against {@link unansweredBase}: its
 *   own earlier save is never taken for someone else's change, never listed as a conflict, and never undoes what the
 *   person did after it.
 * - A read answered late never replaces a newer base: a part's higher revision wins, and where a revision says
 *   nothing, as for a part that does not exist, a read sent before the store last took a base for the part is
 *   dropped.
 * - A read of wanted parts that fails is tried again with the pauses of a failed save, until the parts are loaded.
 * - A request the server refuses (`rejected`, as for invalid content or a part that is too large) is split until the
 *   refused parts are found; they are listed in the snapshot's `rejected` and set aside until they change, and every
 *   other part is still saved. A part larger than `PART_LIMITS.maxPartBytes` is set aside without being sent.
 * - A head the server refuses because it drops layers whose objects documents use is neither split nor set aside: the
 *   store puts back exactly the layers the server names ({@link PartsStore.onLayersKept}) and saves everything else.
 * - Clean parts no owner wants are dropped once more than {@link PART_CACHE_LIMIT} are loaded.
 * - Unsaved parts are backed up per part in the bridge's storage, within {@link PART_BACKUP_LIMITS}, under a key of
 *   this store, when they change and again before every save.
 * - **A store touches only its own backups and those of tabs that are gone.** Two tabs of one person are two writers
 *   like two people: each saves its own changes and the server merges them part by part. A store proves that it is
 *   alive with the Web Lock {@link partTabLock}, which the browser releases the moment the tab closes, reloads or
 *   crashes; where the bridge has no locks, with an instant under {@link partTabKey} it renews every
 *   {@link PART_TAB_HEARTBEAT_MS} and which counts for {@link PART_TAB_LEASE_MS}. When it starts and at every
 *   heartbeat a store takes over the backups, in its data version, of tabs that are gone: each is merged as the gone
 *   store would have merged it with the server's version, then with this store's own unsaved changes, which win a
 *   place both changed; the backup's version is then listed in `conflicts`, unless the backup was written before
 *   this store opened, so that everything typed here is newer. A backup in another data version is left alone.
 *   Without locks two stores can, in the instant a lease lapses, both take one backup; they then save the same
 *   change twice, which the server merges like any two saves.
 */
export class PartsStore<H = unknown, P = unknown> {
  /** The project. */
  readonly projectId: string;
  /** The document. */
  readonly documentId: string;
  /** The bridge requests go through. */
  private readonly bridge: HostBridge;
  /** The login name backups are stored under. */
  private readonly username: string;
  /** The head, or `null` before it is loaded. */
  private head: Entry | null = null;
  /** The loaded parts by key, absent ones included. */
  private readonly entries = new Map<string, Entry>();
  /** The keys each owner wants. */
  private readonly wanted = new Map<symbol, ReadonlySet<string>>();
  /** The keys being read. */
  private readonly reading = new Set<string>();
  /** The data version of the content. */
  private dataVersion = 0;
  /** The status as far as it is not derived. */
  private state: "loading" | "idle" | "saving" | "failed" = "loading";
  /** Why changes are refused, or `null`. */
  private readOnlyReason: ReadOnlyReason | null = null;
  /** The module whose document this is, known once the head is read; its rules may let the person only read. */
  private moduleId: string | null = null;
  /** Stops following the permissions. */
  private readonly stopPermissions: () => void;
  /**
   * Whether another tab of the person writes the document and this store only reads, see
   * {@link PartsStore.setReading}; `catchingUp` while it turns writer and re-reads first, `returning` while the
   * person is back in the document and what was stored meanwhile is read first, see {@link PartsStore.open}.
   */
  private tabRole: "writing" | "reading" | "catchingUp" | "returning" = "writing";
  /** The person's last return to this store after leaving it, or `null`. */
  private arrival: symbol | null = null;
  /** The last failure's explanation. */
  private lastMessage: string | null = null;
  /** Whether the last backup left parts out. */
  private backupOverflow = false;
  /** How many parts came from backups. */
  private restored = 0;
  /** The backups this store wrote, by part key. */
  private readonly backedUp = new Set<string>();
  /** The id of this store in the keys of its backups; a store that hands its backups over takes a new one. */
  private tab = tabId();
  /** The Web Locks, or `null` when the bridge has none; then a renewed instant in the storage proves this store alive. */
  private readonly locks: HostLocks | null;
  /** Releases the lock that proves this store alive, or `null` while it holds none. */
  private releaseTab: (() => void) | null = null;
  /** Cancels the next attempt to read wanted parts whose read failed, or `null` while none is scheduled. */
  private cancelLoad: (() => void) | null = null;
  /** The pause before the next such attempt. */
  private loadRetryMs = DOCUMENT_TIMING.retryFirstMs;
  /** Cancels the next heartbeat. */
  private cancelHeartbeat: (() => void) | null = null;
  /** When the head was loaded, on the bridge's clock; backups written before are older than anything typed here. */
  private openedAt = 0;
  /** When this store last renewed its sign of life without Web Locks, or `null` before the first time. */
  private lastSign: number | null = null;
  /** Whether the next save carries a decision against another person's value. */
  private decisionPending = false;
  /** What this person's acknowledged saves stored, by part key and place, until someone else's save changes it. */
  private readonly ownSaved = new Map<string, { readonly key: string; readonly path: JsonPath; readonly value: unknown }>();
  /** Those who hear when another person's decision replaced a value this person saved. */
  private readonly replacedListeners = new Set<(replaced: PartReplaced) => void>();
  /** Those who hear when a deleted layer stays because it is in use. */
  private readonly keptListeners = new Set<(layers: readonly PartsLayerKept[]) => void>();
  /** The layers that stayed while nobody listened, such as before the view was there after a reload. */
  private keptUnheard: PartsLayerKept[] = [];
  /** The versions merges dropped, until dismissed. */
  private readonly conflictList: PartConflict[] = [];
  /** The parts and `@head` the server refused, with its explanation. */
  private readonly rejections = new Map<string, string>();
  /** When the first unsaved change was made, or `null`. */
  private firstChangeAt: number | null = null;
  /** Cancels the scheduled save. */
  private cancelSave: (() => void) | null = null;
  /** Ends the pause before the next attempt to read the head at once, while the store waits in it. */
  private startNow: (() => void) | null = null;
  /** Cancels the scheduled backup. */
  private cancelBackup: (() => void) | null = null;
  /** Cancels the question whether a deleted document is back, or `null` when none waits. */
  private cancelReturn: (() => void) | null = null;
  /** The save in flight. */
  private saving: Promise<void> | null = null;
  /** The pause before the next retry. */
  private retryMs = DOCUMENT_TIMING.retryFirstMs;
  /** Whether the store was closed. */
  private closed = false;
  /** The listeners. */
  private readonly listeners = new Set<() => void>();
  /** The snapshot, rebuilt after every change. */
  private snapshot: PartsSnapshot<H, P>;
  /** The request whose answer is awaited, or `null` while none is under way. */
  private sending: SaveBatch | null = null;

  /** The start, settled once the head is loaded. */
  readonly started: Promise<void>;

  /**
   * Stores the typing fields still hold, called right before the store turns read-only because the document was deleted
   * or its module changed, and would refuse it; `null` when nobody holds any. A lost role does not call it: what the
   * person may no longer store stays with the fields, which say so.
   */
  settleDrafts: (() => void) | null = null;

  /** Names the closing that is under way, or `null` while nobody is leaving the document. */
  private departure: symbol | null = null;

  /**
   * Creates the store and starts reading the head.
   *
   * @param bridge - the bridge
   * @param projectId - the project
   * @param documentId - the document
   */
  constructor(bridge: HostBridge, projectId: string, documentId: string) {
    this.bridge = bridge;
    this.projectId = projectId;
    this.documentId = documentId;
    this.username = bridge.currentUser().username;
    let locks: HostLocks | null = null;
    try {
      locks = bridge.locks?.() ?? null;
    } catch {
      // A browser that refuses the locks, as some do in private windows, leaves the instant in the storage.
    }
    this.locks = locks;
    this.stopPermissions = bridge.subscribePermissions(projectId, () => this.permissionsChanged());
    this.holdTab();
    this.snapshot = this.build();
    this.started = this.start();
  }

  /**
   * Returns the current snapshot; the same object until something changes.
   *
   * @returns the snapshot
   */
  getSnapshot(): PartsSnapshot<H, P> {
    return this.snapshot;
  }

  /**
   * Listens for changes of the snapshot.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Sets the keys one owner wants loaded, replacing that owner's earlier wish, and reads the missing ones.
   *
   * @param owner - the owner, one per view or hook
   * @param keys - the keys; an empty list withdraws the owner's wish
   */
  want(owner: symbol, keys: readonly string[]): void {
    if (keys.length === 0) {
      this.wanted.delete(owner);
    } else {
      this.wanted.set(owner, new Set(keys));
    }
    void this.loadMissing();
  }

  /**
   * Changes the head.
   *
   * @param update - computes the new head from the current one
   * @returns `true` when the change was taken, `false` while the head is not loaded or the store is read-only
   */
  editHead(update: (head: H) => H): boolean {
    if (this.head === null || !this.editable()) {
      return false;
    }
    const before = this.head.mine;
    this.head.mine = update(before as H);
    this.wrote(this.head, before);
    this.rejections.delete(HEAD_CONFLICT);
    this.changed();
    return true;
  }

  /**
   * Changes a part, or creates or removes it.
   *
   * @param key - the part key; its state must be loaded
   * @param update - computes the new content from the current one, `undefined` when the part does not exist;
   *   returning `undefined` removes it
   * @returns `true` when the change was taken, `false` while the part is not loaded or the store is read-only
   */
  editPart(key: string, update: (part: P | undefined) => P | undefined): boolean {
    const entry = this.entries.get(key);
    if (entry === undefined || !this.editable()) {
      return false;
    }
    const before = entry.mine;
    entry.mine = update(before as P | undefined);
    this.wrote(entry, before);
    this.rejections.delete(key);
    this.changed();
    return true;
  }

  /**
   * Restores one part, the head alone, or the head and every part as they were at a time, on the server.
   *
   * @remarks
   * The server writes the restored content as a new revision; the store takes it as the new base of every part it
   * names, and the local unsaved changes of those parts are dropped.
   *
   * @param at - the time, an ISO 8601 instant
   * @param key - the part key, `@head` for the head alone, or absent for the head and every part
   * @returns a promise of `true` when the server restored, `false` when it refused; the snapshot's `message` says why
   */
  async restore(at: string, key?: string): Promise<boolean> {
    await this.started;
    if (!this.editable()) {
      return false;
    }
    const result = await bounded(this.bridge.clock, () => this.bridge.restoreParts(this.projectId, this.documentId, key === undefined ? { at } : { at, key }));
    if (result.kind !== "saved") {
      // A refused restore changed nothing and is not tried again by itself.
      if (result.problem === "rejected" || result.problem === "write-refused") {
        this.lastMessage = result.message;
        this.notify();
      } else {
        this.problem(result);
      }
      return false;
    }
    this.adopt(result.saved);
    this.writeBackups();
    this.notify();
    return true;
  }

  /**
   * Saves the person's held version of a conflict after all, over the value that stands now: their values at the
   * conflict's places, their version of a part that is removed by now, or the removal of a part someone changed. It is an
   * ordinary change, saved against what the person sees now, so a value saved by someone after the conflict meets the
   * person's version as a new conflict instead of being written over. A conflict the person decided in another tab
   * meanwhile is settled: it leaves the list and nothing changes.
   *
   * @param id - the conflict's id
   * @returns `true` when the change was taken; `false` while the store is read-only, the part is not loaded, or no
   *   such conflict is listed any more
   */
  keepMine(id: string): boolean {
    // First what another tab took over while this one slept is given up, or the kept value would go with it.
    this.sign();
    this.followDiscarded();
    const conflict = this.conflictList.find((each) => each.id === id);
    const entry = conflict === undefined ? undefined : conflict.key === HEAD_CONFLICT ? this.head : this.entries.get(conflict.key);
    if (conflict === undefined || entry === null || entry === undefined || !this.editable()) {
      return false;
    }
    const before = entry.mine;
    // A part that is gone has no places to put values at: the whole version comes back.
    if (conflict.kind === "edited-both" && entry.mine !== undefined) {
      let next: unknown = entry.mine;
      for (const path of conflict.paths) {
        next = conflict.key === HEAD_CONFLICT ? keepInTree(conflict.discarded, next, path) : placeValue(next, path, valueAt(conflict.discarded, path));
      }
      entry.mine = next;
    } else {
      entry.mine = conflict.discarded;
    }
    this.wrote(entry, before);
    this.rejections.delete(conflict.key);
    // The held version goes for every tab of the person, so their value is in the backup first.
    this.writeBackups();
    // A value that did not fit into the backup is only here until it is saved: another tab goes on listing it.
    this.forgetConflicts([conflict], !this.differs(entry) || this.backedUp.has(conflict.key));
    // Keeping one's own version over a value someone saved is a decision: its author is told.
    this.decisionPending = true;
    this.changed();
    return true;
  }

  /**
   * Listens for values of this person that another person's decision replaced.
   *
   * @param listener - called once per replaced place, with the way to put the person's value back
   * @returns a function that stops listening
   */
  onReplaced(listener: (replaced: PartReplaced) => void): () => void {
    this.replacedListeners.add(listener);
    return () => {
      this.replacedListeners.delete(listener);
    };
  }

  /**
   * Listens for layers the person deleted that stay, because documents use their objects.
   *
   * @remarks
   * The server refuses a save whose head drops such a layer. The store then puts back exactly the layers the server
   * names, where they were and with what the person had changed in them before, keeps every other change, and saves
   * the rest. A layer that stayed while nobody listened is told to the first listener, also when the person had left
   * the document by then and opens it again later in this browser, unless the layer is gone in the meantime. A layer
   * no head shows within ten minutes of the refusal, such as one whose save waits offline that long, is not told.
   *
   * @param listener - called with the layers of one refusal, in their order in the head
   * @returns a function that stops listening
   */
  onLayersKept(listener: (layers: readonly PartsLayerKept[]) => void): () => void {
    this.keptListeners.add(listener);
    this.tellKept();
    return () => {
      this.keptListeners.delete(listener);
    };
  }

  /**
   * Remembers, place by place, what an acknowledged save of this person stored in a part or the head.
   *
   * @param key - the part key, or `@head`
   * @param before - the content the save was based on
   * @param stored - the content it stored, `undefined` for a removed part
   */
  private rememberSaved(key: string, before: unknown, stored: unknown): void {
    for (const path of diff(before, stored)) {
      this.ownSaved.set(JSON.stringify([key, path]), { key, path, value: valueAt(stored, path) });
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
   * Tells the listeners when a read brings another person's decision that replaced a value this person saved, and
   * forgets the person's saved values the read shows changed.
   *
   * @param read - the read
   */
  private noticeRead(read: PartsRead): void {
    if (this.ownSaved.size === 0) {
      return;
    }
    const by = read.summary.updatedBy;
    const versions = new Map<string, { readonly content: unknown; readonly revision: number; readonly saveId?: string | null | undefined }>();
    for (const part of read.parts) {
      versions.set(part.key, part);
    }
    for (const key of read.absent) {
      versions.set(key, { content: undefined, revision: 0 });
    }
    if (read.head !== null) {
      versions.set(HEAD_CONFLICT, read.head);
    }
    for (const [id, saved] of [...this.ownSaved]) {
      const version = versions.get(saved.key);
      const entry = saved.key === HEAD_CONFLICT ? this.head : this.entries.get(saved.key);
      if (version === undefined || (entry !== null && entry !== undefined && this.ageOf(entry, version.content, version.revision, read.summary.version) < 0)) {
        // A read that left before the save was stored says nothing about what came after it.
        continue;
      }
      const now = valueAt(version.content, saved.path);
      if (deepEqual(now, saved.value)) {
        continue;
      }
      this.ownSaved.delete(id);
      const decided = typeof version.saveId === "string" && version.saveId.startsWith(PART_DECISION_PREFIX) && (by?.username !== this.username || by.agent !== undefined);
      if (!decided || entry === null || entry === undefined || !deepEqual(valueAt(entry.base, saved.path), saved.value)) {
        continue;
      }
      const replaced: PartReplaced = {
        key: saved.key,
        path: saved.path,
        mine: saved.value,
        theirs: now,
        by: by ?? null,
        undo: () => this.putBack(saved.key, saved.path, saved.value, now),
      };
      for (const listener of [...this.replacedListeners]) {
        listener(replaced);
      }
    }
  }

  /**
   * Puts a value of this person back over a decision that replaced it; see {@link PartReplaced.undo}.
   *
   * @param key - the part key, or `@head`
   * @param path - the place
   * @param mine - the person's value
   * @param decided - the value the decision stored there
   * @returns `true` when the change was taken or held
   */
  private putBack(key: string, path: JsonPath, mine: unknown, decided: unknown): boolean {
    const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
    if (entry === null || entry === undefined || !this.editable()) {
      return false;
    }
    const now = valueAt(entry.mine, path);
    if (deepEqual(now, mine)) {
      return true;
    }
    if (!deepEqual(now, decided)) {
      // A third change after the decision: held for the person, never saved over.
      this.recordConflict({ key, kind: "edited-both", discarded: placeValue(entry.mine, path, mine), paths: [path], at: new Date(this.bridge.clock.now()).toISOString() });
      this.notify();
      return true;
    }
    const before = entry.mine;
    entry.mine = placeValue(entry.mine, path, mine);
    this.wrote(entry, before);
    this.rejections.delete(key);
    this.changed();
    return true;
  }

  /**
   * Drops the person's held version of a conflict: the value that stands stays, and nothing is saved.
   *
   * @param id - the conflict's id
   * @returns `true` when such a conflict was listed
   */
  takeTheirs(id: string): boolean {
    const conflict = this.conflictList.find((each) => each.id === id);
    if (conflict === undefined) {
      return false;
    }
    this.forgetConflicts([conflict]);
    this.notify();
    return true;
  }

  /**
   * Removes decided conflicts from the list and from the storage, leaving those another tab of the person kept, and
   * tells the person's other tabs that these are decided.
   *
   * @param conflicts - the conflicts
   * @param tell - whether the other tabs learn of the decision and stop listing them
   */
  private forgetConflicts(conflicts: readonly PartConflict[], tell = true): void {
    const ids = new Set(conflicts.map((conflict) => conflict.id));
    if (tell && ids.size > 0) {
      try {
        const decided = [...this.readDecided(), ...ids].slice(-PART_DECIDED_LIMIT);
        this.storage()?.setItem(`${PART_DECIDED_KEY_PREFIX}:${this.username}:${this.documentId}`, JSON.stringify(decided));
      } catch {
        // Another tab then lists them until it is closed, as without storage.
      }
    }
    for (let index = this.conflictList.length - 1; index >= 0; index--) {
      if (ids.has((this.conflictList[index] as PartConflict).id)) {
        this.conflictList.splice(index, 1);
      }
    }
    for (const key of new Set(conflicts.map((conflict) => conflict.key))) {
      this.writeDiscarded(key, this.readDiscarded(key).filter((conflict) => !ids.has(conflict.id)));
    }
  }

  /**
   * Forgets the listed conflicts and the person's versions they held: the values that stand stay, as
   * {@link PartsStore.takeTheirs} does for each.
   *
   * @param keys - the keys whose conflicts to dismiss; every conflict when absent
   */
  dismissConflicts(keys?: readonly string[]): void {
    // Another tab of the person may have kept versions of the same part; only those shown here are dismissed.
    this.forgetConflicts(this.conflictList.filter((conflict) => keys === undefined || keys.includes(conflict.key)));
    this.notify();
  }


  /**
   * Saves every unsaved change now.
   *
   * @returns a promise that settles when the save ended, successfully or not
   */
  async flush(): Promise<void> {
    await this.started;
    this.cancelSave?.();
    this.cancelSave = null;
    await this.save();
  }

  /**
   * Re-reads the clean parts whose revision changed on the server, and the head when it is clean.
   *
   * @returns a promise that settles when the reads ended
   */
  async refresh(): Promise<void> {
    await this.reread();
  }

  /**
   * Asks after a pause whether a deleted document is back out of the trash, and again until it is. Then the store goes
   * on where it stopped: it takes what is stored by now, merged with the person's unsaved changes, and saves those.
   */
  private awaitReturn(): void {
    this.cancelReturn?.();
    this.cancelReturn = this.bridge.clock.schedule(() => {
      this.cancelReturn = null;
      void this.reread(true).then((back) => {
        if (this.closed || this.readOnlyReason !== "gone") {
          return;
        }
        if (!back) {
          this.awaitReturn();
          return;
        }
        this.readOnlyReason = this.mayEdit() ? null : "role";
        this.lastMessage = null;
        if (this.state === "failed" && this.dirtyKeys().length === 0) {
          this.state = "idle";
        }
        this.notify();
        void this.loadMissing();
        if (this.sendableKeys().length > 0) {
          this.scheduleSave(0);
        }
      });
    }, DOCUMENT_TIMING.refreshMs);
  }

  /**
   * Re-reads the parts whose revision changed on the server, and the head when it changed.
   *
   * @param withUnsaved - whether to merge the parts and the head the person changed here as well, which a store that
   *   goes on after being left has to, and which a tab that turns writer has no need of
   * @returns a promise of `true` when every read succeeded
   */
  private async reread(withUnsaved = false): Promise<boolean> {
    await this.started;
    const revisions = new Map<string, number>();
    let after: string | undefined;
    let headRevision: number;
    for (;;) {
      const result = await bounded(this.bridge.clock, (signal) => this.bridge.readPartIndex(this.projectId, this.documentId, after === undefined ? undefined : { after }, signal));
      if (result.kind !== "index") {
        this.problem(result);
        return false;
      }
      headRevision = result.index.headRevision;
      for (const part of result.index.parts) {
        revisions.set(part.key, part.revision);
      }
      if (result.index.next === null) {
        break;
      }
      after = result.index.next;
    }
    const behind = [...this.entries.entries()].filter(([key, entry]) => entry.baseRevision !== (revisions.get(key) ?? 0));
    const stale = behind.filter(([, entry]) => !this.differs(entry)).map(([key]) => key);
    const unsaved = withUnsaved ? behind.filter(([, entry]) => this.differs(entry)).map(([key]) => key) : [];
    const head = this.head !== null && this.head.baseRevision !== headRevision;
    const unsavedHead = head && withUnsaved && this.head !== null && this.differs(this.head);
    if ((await this.readKeys(stale, head && !unsavedHead, false)) !== null) {
      return false;
    }
    return unsaved.length === 0 && !unsavedHead ? true : this.resolve(unsaved, unsavedHead);
  }

  /**
   * Opens a document: goes on with the store the person left in this page while its last save is still under way, and
   * creates one otherwise.
   *
   * @remarks
   * A person who returns right after leaving works on in the store they left, with its unsaved changes and the save
   * whose answer is still to come. A second store beside it would know neither. When another tab of the person wrote
   * the document meanwhile, the left store no longer knows its latest state, so a new one reads it.
   *
   * The returned store takes no edit before it has read what was stored meanwhile and merged it with its unsaved
   * changes, so the person never works on a state that others have moved on from. While that read has not
   * succeeded the status is `loading`; a document that cannot be read then is treated as one that cannot be read at
   * all, with the same message and the same pauses before it tries again, and the unsaved changes stay kept.
   *
   * @param bridge - the bridge
   * @param projectId - the project
   * @param documentId - the document
   * @returns the store
   */
  static open(bridge: HostBridge, projectId: string, documentId: string): PartsStore {
    const stores = leaving.get(bridge.clock);
    const key = JSON.stringify([bridge.currentUser().username, projectId, documentId]);
    const left = stores?.get(key);
    if (left === undefined || left.head === null || left.readOnlyReason !== null || !left.isNamedWriter()) {
      return new PartsStore(bridge, projectId, documentId);
    }
    stores?.delete(key);
    left.departure = null;
    void left.returnTo();
    return left;
  }

  /**
   * Saves once, stops the timers and lets go of the listeners.
   *
   * @remarks
   * When the person returns to the document in this page before that save ends, {@link PartsStore.open} goes on with
   * this store and it is not closed.
   *
   * @returns a promise that settles when the store is closed, or when the save ended after the person returned
   */
  async close(): Promise<void> {
    if (this.closed) {
      return;
    }
    const departure = Symbol("departure");
    this.departure = departure;
    // A store that only reads never saves; what it could not hand over is in its backup.
    if (this.mayStore()) {
      const stores = leaving.get(this.bridge.clock) ?? new Map<string, PartsStore>();
      const key = JSON.stringify([this.username, this.projectId, this.documentId]);
      leaving.set(this.bridge.clock, stores.set(key, this as unknown as PartsStore));
      await this.flush();
      if (this.departure !== departure) {
        // The person came back meanwhile, see PartsStore.open, or left again since.
        return;
      }
      if (stores.get(key) === (this as unknown as PartsStore)) {
        stores.delete(key);
      }
    }
    this.leaveWriterSeat();
    this.writeBackups();
    this.closed = true;
    this.cancelSave?.();
    this.cancelBackup?.();
    this.cancelHeartbeat?.();
    this.cancelLoad?.();
    this.cancelReturn?.();
    // From here on the backups left behind are those of a tab that is gone, for the next store to take over.
    try {
      this.storage()?.removeItem(partTabKey(this.username, this.documentId, this.tab));
    } catch {
      // The instant lapses on its own.
    }
    this.releaseTab?.();
    this.releaseTab = null;
    this.stopPermissions();
    this.listeners.clear();
  }

  /**
   * Reads the head and takes over backups.
   *
   * @returns a promise that settles once the head is loaded or the read failed
   */
  private async start(): Promise<void> {
    if (!this.bridge.permissions(this.projectId).canEdit) {
      this.readOnlyReason = "role";
    }
    let result = await bounded(this.bridge.clock, (signal) => this.bridge.readParts(this.projectId, this.documentId, { keys: [], head: true }, signal));
    while (result.kind !== "parts") {
      this.problem(result);
      // A person who may only read still reads: only a document that is gone or cannot be read ends the attempts.
      if (this.closed || (this.readOnlyReason !== null && this.readOnlyReason !== "role") || result.problem === "rejected") {
        return;
      }
      const wait = Math.max(this.retryMs, result.retryAfterMs ?? 0);
      this.retryMs = Math.min(this.retryMs * 2, DOCUMENT_TIMING.retryMaxMs);
      await new Promise<void>((done) => {
        const cancel = this.bridge.clock.schedule(done, wait);
        this.startNow = () => {
          cancel();
          done();
        };
      });
      this.startNow = null;
      result = await bounded(this.bridge.clock, (signal) => this.bridge.readParts(this.projectId, this.documentId, { keys: [], head: true }, signal));
    }
    this.retryMs = DOCUMENT_TIMING.retryFirstMs;
    this.dataVersion = result.read.dataVersion;
    this.moduleId = result.read.summary.module;
    if (this.readOnlyReason === null && !this.mayEdit()) {
      this.readOnlyReason = "role";
    }
    const head = result.read.head;
    this.head = this.entry(head?.content, head?.revision ?? 0, result.read.summary.version, marksOf(head?.saveId));
    this.state = "idle";
    this.openedAt = this.bridge.clock.now();
    this.takeDiscarded();
    this.notify();
    await this.heartbeat();
    this.tellReturned();
    this.tellKept();
    await this.loadMissing();
  }

  /**
   * Tells whether the person may change the document by their role and by the rules of its module.
   *
   * @returns `true` when editing is allowed
   */
  private mayEdit(): boolean {
    if (!this.bridge.permissions(this.projectId).canEdit) {
      return false;
    }
    const access = this.moduleId === null ? undefined : this.bridge.effectiveAccess?.(this.projectId)?.modules[this.moduleId]?.access;
    return access === undefined || access === "CHANGE";
  }

  /**
   * Follows a change of the permissions: a role or module rule that lets the person only read turns the store
   * read-only in place, keeping every unsaved change in its backup; one that lets them change again takes over the
   * backups a read-only store could not, and saves what waits. What waits out the pause after a failed request is
   * tried at once, since the permissions are told about again when the server lets the person through again.
   */
  private permissionsChanged(): void {
    if (this.closed) {
      return;
    }
    if (this.head === null) {
      this.startNow?.();
      return;
    }
    const may = this.mayEdit();
    if (!may && this.readOnlyReason === null) {
      this.readOnlyReason = "role";
      this.cancelSave?.();
      this.cancelSave = null;
      this.writeBackups();
      this.notify();
    } else if (may && this.readOnlyReason === "role") {
      this.readOnlyReason = null;
      if (this.sendableKeys().length > 0) {
        this.scheduleSave(0);
      }
      this.notify();
      // A store that opened read-only left the person's own backups in the storage: they come back now, before the
      // person can type over the same places without seeing them.
      void this.heartbeat();
    } else if (may && this.state === "failed" && this.cancelSave !== null) {
      this.scheduleSave(0);
    }
    if (this.cancelLoad !== null) {
      this.cancelLoad();
      this.cancelLoad = null;
      void this.loadMissing();
    }
  }

  /**
   * Tells whether changes are taken now.
   *
   * @returns `true` unless the store is read-only or closed
   */
  private editable(): boolean {
    return this.readOnlyReason === null && !this.closed && this.tabRole === "writing";
  }

  /**
   * Tells whether this store is the one of the person's tabs that saves, which it also is while it reads what was
   * stored before the person returned and takes no edit yet.
   *
   * @returns `true` unless another tab writes or this one is only turning writer
   */
  private mayStore(): boolean {
    return this.tabRole === "writing" || this.tabRole === "returning";
  }

  /**
   * Notes the places an edit changed as written now.
   *
   * @param entry - the entry after the edit
   * @param before - its local content before the edit
   */
  private wrote(entry: Entry, before: unknown): void {
    const places = writtenPlaces(before, entry.mine);
    if (places.length === 0) {
      return;
    }
    if (entry === this.head) {
      noteRemoved(entry.removed, entry.base, before, entry.mine);
    }
    const at = this.writeTime();
    for (const path of places) {
      const last = entry.writes.get(JSON.stringify(path));
      const seen = printOf(valueAt(before, path));
      const goesOn = last?.over !== undefined && last.print === seen;
      const over = goesOn ? last.over : seen;
      const from = goesOn ? (last.from ?? last.at) : at;
      entry.writes.set(JSON.stringify(path), { path, at, print: printOf(valueAt(entry.mine, path)), over, from });
    }
  }

  /**
   * Returns the time of a write that is later than every earlier write of the person to this document in any tab.
   *
   * @remarks
   * The time of the last write is kept in the storage the person's tabs share, and a write in the same millisecond,
   * or after the machine's clock was set back, takes the next millisecond. So the writes of one person have one
   * order, whichever tab they were made in. Without storage the clock alone decides.
   *
   * @returns the time, in milliseconds since the epoch
   */
  private writeTime(): number {
    const now = this.bridge.clock.now();
    const storageKey = `${PART_CLOCK_KEY_PREFIX}:${this.username}:${this.documentId}`;
    try {
      const storage = this.storage();
      if (storage === null) {
        return now;
      }
      const last = Number(storage.getItem(storageKey) ?? "");
      const at = Number.isFinite(last) && last >= now ? last + 1 : now;
      storage.setItem(storageKey, String(at));
      return at;
    } catch {
      return now;
    }
  }

  /**
   * Returns when the person last wrote a place of an entry, the places it lies in or the places inside it.
   *
   * @param entry - the entry
   * @param path - the place
   * @param writes - the writes to look through, this tab's when left out
   * @returns the time, or `undefined` when the person wrote nothing there
   */
  private writtenAt(entry: Entry, path: JsonPath, writes: Iterable<Write> = entry.writes.values()): number | undefined {
    let latest: number | undefined;
    for (const write of writes) {
      if (overlaps(write.path, path) && !onlyOrders(entry.mine, write.path, path) && !onlyOrders(entry.mine, path, write.path) && (latest === undefined || write.at > latest)) {
        latest = write.at;
      }
    }
    return latest;
  }

  /**
   * Returns the saved writes of the person's tabs that the server's content of a part or the head still shows.
   *
   * @remarks
   * Content alone does not tell whose word a value is: a value this tab once sent, or started from, may be there
   * because another tab of the person wrote it again later. Only the writes say which word is the person's last.
   *
   * @param key - the part key, or `@head`
   * @param content - the server's content
   * @returns the writes, the oldest first
   */
  private savedWrites(key: string, content: unknown): SavedWrite[] {
    return this.readSavedWrites().filter((write) => write.key === key && printOf(valueAt(content, write.path)) === write.print);
  }

  /**
   * Reads the saved writes the person's tabs share.
   *
   * @returns the writes, the oldest first; none when the storage has none or cannot be read
   */
  private readSavedWrites(): SavedWrite[] {
    try {
      return savedWritesOf(this.storage()?.getItem(`${PART_SAVED_KEY_PREFIX}:${this.username}:${this.documentId}`) ?? null);
    } catch {
      return [];
    }
  }

  /**
   * Shares with the person's other tabs which of their writes a save stored.
   *
   * @remarks
   * A write this tab made after sending the save takes the slot of the one the save carried; the save still stored the
   * earlier word, and the person's other tabs are to know it is theirs.
   *
   * @param saved - the entries the save stored, with the content stored, still on the base it was sent on, and the
   * writes the save carried
   * @param stored - the document's version after the save
   */
  private shareSaved(saved: readonly { readonly key: string; readonly entry: Entry; readonly content: unknown; readonly carried?: readonly Write[] | undefined }[], stored?: number): void {
    const writes = saved.flatMap(({ key, entry, content, carried = [] }) => {
      const shown = [...entry.writes.values(), ...carried].filter(({ path, print }) => !deepEqual(valueAt(entry.base, path), valueAt(content, path)) && printOf(valueAt(content, path)) === print);
      const latest = new Map<string, Write>();
      for (const write of shown) {
        const place = JSON.stringify(write.path);
        if ((latest.get(place)?.at ?? -Infinity) < write.at) {
          latest.set(place, write);
        }
      }
      return [...latest.values()].map((write) => ({ key, ...write, ...(stored === undefined ? {} : { stored }) }));
    });
    if (writes.length === 0) {
      return;
    }
    const isNew = new Set(writes.map(({ key, path }) => JSON.stringify([key, path])));
    this.writeSavedWrites([...this.readSavedWrites().filter(({ key, path, kept }) => kept !== undefined || !isNew.has(JSON.stringify([key, path]))), ...writes]);
  }

  /**
   * Writes the saved writes the person's tabs share, the newest within the limit. What the person still has to be told
   * has room of its own in it, so that going on writing does not push it out.
   *
   * @param writes - the writes, the oldest first
   */
  private writeSavedWrites(writes: readonly SavedWrite[]): void {
    const untold = new Set(writes.filter(isUntold).slice(-UNTOLD_LIMIT));
    const others = new Set(writes.filter((write) => !isUntold(write)).slice(untold.size - SAVED_WRITES_LIMIT));
    try {
      this.storage()?.setItem(`${PART_SAVED_KEY_PREFIX}:${this.username}:${this.documentId}`, JSON.stringify(writes.filter((write) => untold.has(write) || others.has(write))));
    } catch {
      // Without storage no other tab knows of them, and the values alone decide there.
    }
  }

  /**
   * Notes in the storage the person's tabs share which elements the person's removal took out of the stored head, so
   * that they are told should one come back after all.
   *
   * @param entry - the entry of the head, still on the base before
   * @param next - the head the server holds now
   * @param revision - its revision
   */
  private shareGone(entry: Entry, next: unknown, revision: number): void {
    const mine = elementPaths(entry.mine);
    const stored = elementPaths(next);
    const gone: (SavedWrite & { readonly ids: (string | number)[] })[] = [];
    for (const [id, path] of elementPaths(entry.base)) {
      if (mine.has(id) || stored.has(id)) {
        continue;
      }
      const outer = gone.find((each) => holds(each.path, path));
      if (outer === undefined) {
        const write = { path, at: this.writtenAt(entry, path) ?? this.bridge.clock.now(), print: printOf(undefined), over: seenBefore(entry, path) };
        gone.push({ key: HEAD_CONFLICT, ...write, goneAt: revision, ids: [id] });
      } else {
        outer.ids.push(id);
      }
    }
    if (gone.length > 0) {
      const isNew = new Set(gone.map(({ path }) => JSON.stringify(path)));
      this.writeSavedWrites([...this.readSavedWrites().filter(({ key, path }) => key !== HEAD_CONFLICT || !isNew.has(JSON.stringify(path))), ...gone]);
    }
  }

  /**
   * Forgets removals the person takes back themself: there is nothing to tell them about.
   *
   * @param before - the stored head
   * @param after - the head that is about to be stored, or what stands for none
   */
  private forgetGone(before: unknown, after: unknown): void {
    const writes = this.readSavedWrites();
    if (after === NOT_SENT || !writes.some(({ ids }) => ids !== undefined)) {
      return;
    }
    const was = elementPaths(before);
    const own = new Set([...elementPaths(after).keys()].filter((id) => !was.has(id)));
    if (writes.some(({ ids }) => ids?.some((id) => own.has(id)) === true)) {
      this.writeSavedWrites(writes.flatMap((write) => {
        const ids = write.ids?.filter((id) => !own.has(id));
        return ids === undefined ? [write] : ids.length === 0 ? [] : [{ ...write, ids }];
      }));
    }
  }

  /**
   * Lists every element the person removed that is in the stored head again, once: someone else moved something out of
   * it, into it or inside it, and that keeps it.
   *
   * @remarks
   * The removal was saved and what brought the element back came later, so no merge of this store sees the two meet.
   * Only the writing store tells. Keeping one's own version of the conflict removes the element again.
   */
  private tellReturned(): void {
    const head = this.head;
    const writes = head === null || !this.editable() ? [] : this.readSavedWrites();
    const gone = writes.filter(({ goneAt }) => goneAt !== undefined && head !== null && goneAt < head.baseRevision);
    if (head === null || gone.length === 0) {
      return;
    }
    const stored = elementPaths(head.base);
    const now = elementPaths(head.mine);
    const back = gone.filter(({ ids }) => ids?.some((id) => stored.has(id)) === true);
    if (back.length === 0) {
      return;
    }
    this.writeSavedWrites(writes.filter((write) => !back.includes(write)));
    const paths = new Map([...now].filter(([id]) => back.some(({ ids }) => ids?.includes(id) === true)));
    const outer = [...paths.values()].filter((path) => ![...paths.values()].some((each) => each !== path && holds(each, path)));
    if (outer.length > 0) {
      const discarded = outer.reduce<unknown>((content, path) => withValueAt(content, path, undefined), head.mine);
      this.recordConflict({ key: HEAD_CONFLICT, kind: "edited-both", discarded, paths: outer, at: new Date(this.bridge.clock.now()).toISOString() });
      this.notify();
    }
  }

  /**
   * Tells whether an entry has unsaved changes.
   *
   * @remarks
   * An entry that looks like its base again is still unsaved while a save of it got no answer: the server may hold
   * that save, which the person took back here since. Such an entry is sent again as it is. When the server holds the
   * earlier save, the revision differs and the merge makes taking it back a change.
   *
   * @param entry - the entry
   * @returns `true` when its local content differs from its base, or may differ from what the server holds
   */
  private isDirty(entry: Entry): boolean {
    return this.differs(entry) || entry.unconfirmed.some((save) => save.lost === true);
  }

  /**
   * Tells whether the local content of an entry differs from its base.
   *
   * @param entry - the entry
   * @returns `true` when it differs
   */
  private differs(entry: Entry): boolean {
    return entry.mine !== entry.base && !deepEqual(entry.mine, entry.base);
  }

  /**
   * Reacts to a local change: schedules the save and the backup.
   */
  private changed(): void {
    const now = this.bridge.clock.now();
    this.firstChangeAt ??= now;
    this.scheduleSave(Math.max(0, Math.min(DOCUMENT_TIMING.quietMs, this.firstChangeAt + DOCUMENT_TIMING.maxDelayMs - now)));
    this.cancelBackup?.();
    this.cancelBackup = this.bridge.clock.schedule(() => {
      this.cancelBackup = null;
      this.writeBackups();
    }, DOCUMENT_TIMING.backupMs);
    this.notify();
  }

  /**
   * Schedules the save.
   *
   * @param delayMs - the pause before it
   */
  private scheduleSave(delayMs: number): void {
    this.cancelSave?.();
    this.cancelSave = this.bridge.clock.schedule(() => {
      this.cancelSave = null;
      void this.save();
    }, delayMs);
  }

  /**
   * Reads the wanted keys that are neither loaded nor being read, and tries again after a pause when a read failed.
   *
   * @remarks
   * The pauses grow as those of a failed save do, on a timer of their own, which no save cancels; a failure that
   * waiting does not repair, such as a deleted document, ends the attempts.
   *
   * @returns a promise that settles when the reads ended
   */
  private async loadMissing(): Promise<void> {
    if (this.head === null || this.closed) {
      return;
    }
    const missing = [...this.wantedKeys()].filter((key) => !this.entries.has(key) && !this.reading.has(key)).sort();
    if (missing.length === 0) {
      return;
    }
    const failure = await this.readKeys(missing, false, true);
    this.evict();
    if (failure === null) {
      this.loadRetryMs = DOCUMENT_TIMING.retryFirstMs;
      return;
    }
    if (this.closed || this.cancelLoad !== null || FINAL_PROBLEMS.has(failure.problem) || (failure.problem === "forbidden" && this.readOnlyReason === "role")) {
      return;
    }
    const wait = Math.max(this.loadRetryMs, failure.retryAfterMs ?? 0);
    this.loadRetryMs = Math.min(this.loadRetryMs * 2, DOCUMENT_TIMING.retryMaxMs);
    this.cancelLoad = this.bridge.clock.schedule(() => {
      this.cancelLoad = null;
      void this.loadMissing();
    }, wait);
  }

  /**
   * Reads parts, and the head when asked, in requests within the limits, and takes what is clean locally.
   *
   * @param keys - the keys
   * @param head - whether to read the head
   * @param onlyNew - whether to take parts only when they are not loaded yet
   * @returns a promise of the problem that ended the reads early, or of `null`
   */
  private async readKeys(keys: readonly string[], head: boolean, onlyNew: boolean): Promise<ProblemResult | null> {
    let queue = [...keys];
    let withHead = head;
    for (const key of queue) {
      this.reading.add(key);
    }
    try {
      while ((queue.length > 0 || withHead) && !this.closed) {
        const batch = queue.slice(0, PART_LIMITS.maxKeysPerRead);
        queue = queue.slice(batch.length);
        const result = await bounded(this.bridge.clock, (signal) => this.bridge.readParts(this.projectId, this.documentId, { keys: batch, head: withHead }, signal));
        withHead = false;
        if (result.kind !== "parts") {
          this.problem(result);
          return result;
        }
        if (!this.sameDataVersion(result.read)) {
          return null;
        }
        this.take(result.read, onlyNew);
        queue = [...result.read.omitted, ...queue];
        if (result.read.omitted.length === batch.length && batch.length > 0) {
          return null;
        }
      }
      return null;
    } finally {
      for (const key of keys) {
        this.reading.delete(key);
      }
      this.notify();
    }
  }

  /**
   * Takes the parts and the head of a read where nothing local is unsaved.
   *
   * @remarks
   * A version that is not newer than the entry's base is dropped, see {@link PartsStore.ageOf}. A clean entry with
   * saves that were never answered is merged rather than replaced, since the person may have undone such a save
   * locally and the server may hold it.
   *
   * @param read - the read
   * @param onlyNew - whether to take parts only when they are not loaded yet
   */
  private take(read: PartsRead, onlyNew: boolean): void {
    this.noticeRead(read);
    const { version } = read.summary;
    for (const part of read.parts) {
      this.offer(part.key, this.entries.get(part.key), part.content, part.revision, version, onlyNew);
    }
    for (const key of read.absent) {
      this.offer(key, this.entries.get(key), undefined, 0, version, onlyNew);
    }
    if (read.head !== null && this.head !== null) {
      this.offer(HEAD_CONFLICT, this.head, read.head.content, read.head.revision, version, false, marksOf(read.head.saveId));
      this.tellReturned();
      // Layers that stayed in a store the person left before its answer came are told where they are shown now.
      this.tellKept();
    }
  }

  /**
   * Takes one version of a read: as a new entry, or over a clean entry it is newer than.
   *
   * @param key - the part key or `@head`
   * @param entry - the entry, or `undefined` when the part is not loaded
   * @param content - the server's content, `undefined` when the part does not exist
   * @param revision - the server's revision
   * @param version - the document's version it was read in
   * @param onlyNew - whether to take the version only when the part is not loaded yet
   * @param marks - the marks of the head; none for a part
   */
  private offer(key: string, entry: Entry | undefined, content: unknown, revision: number, version: number, onlyNew: boolean, marks: readonly string[] = []): void {
    if (entry === undefined) {
      this.entries.set(key, this.entry(content, revision, version));
    } else if (!onlyNew && !this.differs(entry) && this.ageOf(entry, content, revision, version) > 0) {
      this.mergeInto(key, entry, content, revision, version, marks);
      if (this.isDirty(entry)) {
        // The server holds a save the person undid here since: undoing it is a change again, and is saved.
        this.changed();
      }
    }
  }

  /**
   * Compares the age of a version the server sent with the one an entry's base holds.
   *
   * @remarks
   * Answers arrive in any order, so one can be older than what a later one brought. A revision is the version the
   * document had after the save that stored it, and the document's version only rises. So the revisions order two
   * versions that exist, and a part that does not exist is placed by the version of the document it was missing in.
   *
   * @param entry - the entry
   * @param content - the content the server sent, `undefined` when the part does not exist
   * @param revision - its revision
   * @param version - the document's version in the same answer
   * @returns a positive number when the server's version is newer than the base, a negative one when it is older, `0`
   *   when both are the same
   */
  private ageOf(entry: Entry, content: unknown, revision: number, version: number): number {
    if (content === undefined) {
      return entry.base === undefined ? version - entry.goneAt : version < entry.baseRevision ? -1 : 1;
    }
    return entry.base === undefined ? (revision > entry.goneAt ? 1 : -1) : revision - entry.baseRevision;
  }

  /**
   * Creates the entry of a part, or of the head, as the server holds it.
   *
   * @param content - the content, `undefined` when the part does not exist
   * @param revision - its revision
   * @param version - the document's version in the same answer
   * @param marks - the marks of the head; none for a part
   * @returns the entry, clean
   */
  private entry(content: unknown, revision: number, version: number, marks: readonly string[] = []): Entry {
    return { base: content, baseRevision: revision, mine: content, unconfirmed: [], goneAt: version, writes: new Map(), removed: new Map(), marks };
  }

  /**
   * Checks the data version of a read; another one makes the store read-only.
   *
   * @param read - the read
   * @returns `true` when the read is in the store's data version
   */
  private sameDataVersion(read: PartsRead): boolean {
    if (read.dataVersion === this.dataVersion) {
      return true;
    }
    if (this.editable()) {
      this.settleDrafts?.();
    }
    this.readOnlyReason = "moduleUpdated";
    this.writeBackups();
    this.notify();
    return false;
  }

  /**
   * Returns every key some owner wants.
   *
   * @returns the keys
   */
  private wantedKeys(): Set<string> {
    const keys = new Set<string>();
    for (const owned of this.wanted.values()) {
      for (const key of owned) {
        keys.add(key);
      }
    }
    return keys;
  }

  /**
   * Drops clean parts no owner wants while more than {@link PART_CACHE_LIMIT} are loaded, oldest first.
   */
  private evict(): void {
    if (this.entries.size <= PART_CACHE_LIMIT) {
      return;
    }
    const wanted = this.wantedKeys();
    for (const [key, entry] of this.entries) {
      if (this.entries.size <= PART_CACHE_LIMIT) {
        break;
      }
      if (!wanted.has(key) && !this.isDirty(entry)) {
        this.entries.delete(key);
      }
    }
    this.notify();
  }

  /**
   * Saves the unsaved changes, merging and saving again on conflicts.
   *
   * @returns a promise that settles when the save ended
   */
  private save(): Promise<void> {
    if (this.saving !== null) {
      return this.saving.then(() => (this.dirtyKeys().length > 0 && this.state === "idle" ? this.save() : undefined));
    }
    if (this.readOnlyReason !== null || this.closed || !this.mayStore() || this.head === null) {
      return Promise.resolve();
    }
    this.saving = this.saveAttempts().finally(() => {
      this.saving = null;
      this.notify();
    });
    return this.saving;
  }

  /**
   * Runs the requests of one save: the part requests first, the head with the last one.
   *
   * @returns a promise that settles when the save ended
   */
  private async saveAttempts(): Promise<void> {
    this.firstChangeAt = null;
    this.sign();
    if (!(await this.holdsWriterSeat())) {
      return;
    }
    for (let attempt = 0; attempt < PART_CONFLICT_ATTEMPTS; attempt++) {
      this.giveWayToLaterWords();
      // What only takes an unanswered save back goes last, so a conflict it meets holds no new change up.
      const batches = [...this.batches(true), ...this.batches(false)];
      if (batches.length === 0) {
        this.state = "idle";
        this.notify();
        return;
      }
      this.state = "saving";
      for (const batch of batches) {
        this.remember(batch);
      }
      // What is about to be sent is in the backup first, so a store that takes the backup over recognizes the save.
      this.writeBackups();
      this.notify();
      let conflicted = false;
      for (const batch of batches) {
        if (!this.mayStore()) {
          // The store turned reading meanwhile: what is not sent yet is handed over instead.
          this.state = "idle";
          return;
        }
        const outcome = await this.send(batch);
        if (outcome === "conflict") {
          conflicted = true;
          break;
        }
        if (outcome === "stop") {
          return;
        }
      }
      if (!conflicted) {
        this.state = "idle";
        this.retryMs = DOCUMENT_TIMING.retryFirstMs;
        if (this.rejections.size === 0) {
          this.lastMessage = null;
        }
        this.writeBackups();
        if (this.sendableKeys().length > 0) {
          this.firstChangeAt = this.bridge.clock.now();
          this.scheduleSave(DOCUMENT_TIMING.quietMs);
        }
        return;
      }
    }
    this.state = "failed";
    this.retry(null);
  }

  /**
   * Sends one request; a refused request is split until the refused parts are found and set aside.
   *
   * @param batch - the request
   * @returns `ok` when it was stored or its refused parts were set aside, `conflict` after a version conflict was
   *   merged, `stop` when the save cannot go on
   */
  private async send(batch: SaveBatch): Promise<"ok" | "conflict" | "stop"> {
    // A decision travels under an id of its own, new for every attempt, until a save carrying it is stored; so does
    // what a save removed from the head, see marksOf.
    const decided = this.decisionPending;
    const marks = batch.changes.head === undefined || this.head === null ? [] : marksAfter(this.head.base, this.head.marks, batch.headSent);
    const saveId = marks.length > 0
      ? `${decided ? PART_DECISION_PREFIX : PART_SAVE_PREFIX}${tabId()}_${marks.join("")}`
      : decided ? `${PART_DECISION_PREFIX}${tabId()}${tabId()}` : undefined;
    const changes: PartChanges = saveId === undefined ? batch.changes : { ...batch.changes, saveId };
    this.forgetGone(this.head?.base, batch.headSent);
    this.sending = batch;
    const result = await bounded(this.bridge.clock, () => this.bridge.savePartChanges(this.projectId, this.documentId, changes)).finally(() => {
      this.sending = null;
    });
    if (result.kind === "saved") {
      if (decided) {
        this.decisionPending = false;
      }
      this.acknowledge(batch, result.saved, marks);
      return "ok";
    }
    if (result.problem === "version-conflict") {
      const keys = result.conflicts ?? [
        ...batch.changes.parts.map((change) => change.key),
        ...(batch.changes.head === undefined ? [] : [HEAD_CONFLICT]),
      ];
      await this.resolve(keys.filter((key) => key !== HEAD_CONFLICT), keys.includes(HEAD_CONFLICT), true);
      return "conflict";
    }
    if (result.problem === "write-refused") {
      return this.holdRefused(batch, result);
    }
    if (result.problem !== "rejected") {
      this.noteLost(batch);
      this.problem(result);
      return "stop";
    }
    if (result.usedLayers !== undefined && this.keepUsedLayers(batch, result.usedLayers)) {
      return "conflict";
    }
    const pieces = split(batch);
    if (pieces === null) {
      const key = batch.changes.parts[0]?.key ?? HEAD_CONFLICT;
      const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
      if (entry !== null && entry !== undefined && !this.differs(entry)) {
        // The server does not take its own version back: nothing here waits to be stored.
        answered(entry);
        return "ok";
      }
      this.rejections.set(key, result.message);
      this.lastMessage = result.message;
      this.notify();
      return "ok";
    }
    for (const piece of pieces) {
      const outcome = await this.send(piece);
      if (outcome !== "ok") {
        return outcome;
      }
    }
    return "ok";
  }

  /**
   * Keeps the person's versions of the parts the server refused because a rule does not let them change those parts,
   * and lets the save go on with the rest.
   *
   * @remarks
   * Each refused part (or the head) of the request keeps the saved version, and the person's version is held as a
   * conflict marked as refused, in the browser's storage like every held version, until they decide. A refusal is per
   * part: a refused object makes its whole part wait. A refusal that names no part of the request sets the request's
   * parts aside as refused by the server, unsaved and backed up, so nothing is sent again or lost until they change.
   *
   * @param batch - the refused request
   * @param result - the `write-refused` problem
   * @returns `conflict`, so the save sends the rest again
   */
  private holdRefused(batch: SaveBatch, result: ProblemResult): "ok" | "conflict" {
    this.lastMessage = result.message;
    const keys = new Set<string>();
    for (const change of result.refused ?? []) {
      // The server names a refused part by its key and a refused leaf of the head by its path below `/head`.
      const key = "part" in change ? change.part : change.path === HEAD_PATH || change.path.startsWith(`${HEAD_PATH}/`) ? HEAD_CONFLICT : null;
      if (key !== null && (batch.sent.has(key) || (key === HEAD_CONFLICT && batch.headSent !== NOT_SENT))) {
        keys.add(key);
      }
    }
    let held = 0;
    for (const key of keys) {
      const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
      if (entry === null || entry === undefined || !this.isDirty(entry)) {
        continue;
      }
      if (!this.differs(entry)) {
        // Only an unanswered save was to be taken back, which the person may not do any more.
        answered(entry);
        held++;
        continue;
      }
      const mine = entry.mine;
      const base = entry.base;
      const kind = mine === undefined ? "removed-by-me" : base === undefined ? "removed-by-them" : "edited-both";
      this.recordConflict({
        key,
        kind,
        discarded: mine,
        paths: kind === "edited-both" ? writtenPlaces(base, mine) : [],
        at: new Date(this.bridge.clock.now()).toISOString(),
        refused: true,
      });
      // Nothing of the refused save was stored: it is no unanswered save the server might still hold.
      const sent = key === HEAD_CONFLICT ? batch.headSent : batch.sent.get(key);
      entry.unconfirmed = entry.unconfirmed.filter((save) => !deepEqual(save.content, sent));
      entry.mine = base;
      entry.writes.clear();
      this.rejections.delete(key);
      held++;
    }
    if (held === 0) {
      for (const key of batch.sent.keys()) {
        this.rejections.set(key, result.message);
      }
      if (batch.headSent !== NOT_SENT) {
        this.rejections.set(HEAD_CONFLICT, result.message);
      }
      this.notify();
      return "ok";
    }
    this.writeBackups();
    this.notify();
    return "conflict";
  }

  /**
   * Puts the layers back that the server does not let go because documents use their objects.
   *
   * @remarks
   * Only the named layers come back, into the head as it is now: what the person changed since the refused save, and
   * every other change in it, stays and is saved with the next request.
   *
   * @param batch - the refused request
   * @param used - the layers the server named
   * @returns `true` when the head differs from the refused one now, so that saving again makes sense
   */
  private keepUsedLayers(batch: SaveBatch, used: readonly UsedLayerView[]): boolean {
    const head = this.head;
    if (head === null || batch.headSent === NOT_SENT) {
      return false;
    }
    const documents = new Map<string | number, ReferenceUser[]>();
    for (const { layer, documents: users } of used) {
      const known = documents.get(layer) ?? [];
      documents.set(layer, [...known, ...users.filter((user) => !known.some((each) => each.id === user.id))]);
    }
    const { value, back } = bringBack(head.base, head.mine, [...documents.keys()], head.removed, mergePart);
    if (deepEqual(value, batch.headSent)) {
      return false;
    }
    // Nothing of the refused request was stored: it is no unanswered save the server might still hold.
    head.unconfirmed = head.unconfirmed.filter((save) => !deepEqual(save.content, batch.headSent));
    head.mine = value;
    for (const { id } of back) {
      head.removed.delete(id);
    }
    this.writeBackups();
    const kept = back.map(({ id, content }) => ({ id: String(id), content, documents: documents.get(id) ?? [] }));
    if (kept.length > 0 && this.keptListeners.size === 0) {
      // The person may have left already, and this store ends with them.
      const ids = new Set(kept.map(({ id }) => id));
      const notice = { key: HEAD_CONFLICT, path: [], at: this.bridge.clock.now(), kept: kept.map(({ id, documents: users }) => ({ id, documents: users })) };
      this.writeSavedWrites([...this.readSavedWrites().filter((write) => write.kept?.some(({ id }) => ids.has(id)) !== true), notice]);
      this.keptUnheard = [...this.keptUnheard.filter(({ id }) => !ids.has(id)), ...kept];
    }
    this.notify();
    if (kept.length > 0) {
      for (const listener of [...this.keptListeners]) {
        listener(kept);
      }
    }
    return true;
  }

  /**
   * Tells those who listen, once the head is read, which layers stayed while nobody did: in this store, or in one the
   * person left before the answer came.
   *
   * @remarks
   * A notice of the person's other stores waits a while for a head that shows its layers, since the head that puts
   * them back is saved after it; the reads of every open store look for it again.
   */
  private tellKept(): void {
    if (this.head === null || this.keptListeners.size === 0) {
      return;
    }
    const head = this.head.mine;
    const paths = elementPaths(head);
    const told = new Map(this.keptUnheard.map((layer) => [layer.id, layer]));
    this.keptUnheard = [];
    const writes = this.readSavedWrites();
    for (const { id, documents } of writes.flatMap(({ kept }) => kept ?? [])) {
      const path = paths.get(id);
      if (path !== undefined && !told.has(id)) {
        told.set(id, { id, content: valueAt(head, path), documents });
      }
    }
    // A layer this head does not show yet may come with the next read, for a while; one gone since is not told.
    const now = this.bridge.clock.now();
    let isChanged = false;
    const left = writes.flatMap((write) => {
      if (write.kept === undefined) {
        return [write];
      }
      const kept = write.kept.filter(({ id }) => !told.has(id));
      const waits = kept.length > 0 && now - write.at < KEPT_NOTICE_WAIT_MS;
      isChanged ||= !waits || kept.length !== write.kept.length;
      return waits ? [{ ...write, kept }] : [];
    });
    if (isChanged) {
      this.writeSavedWrites(left);
    }
    if (told.size > 0) {
      for (const listener of [...this.keptListeners]) {
        listener([...told.values()]);
      }
    }
  }

  /**
   * Splits the unsaved changes into requests within the limits, the head in the last one.
   *
   * @param differing - whether to send what differs from its base, or what only takes an unanswered save back
   * @returns the requests with the values they send
   */
  private batches(differing: boolean): SaveBatch[] {
    const batches: SaveBatch[] = [];
    let parts: PartChange[] = [];
    let sent = new Map<string, unknown>();
    let words = new Map<string, readonly Write[]>();
    let gone = new Map<string, number>();
    let bytes = 0;
    const flush = (): void => {
      batches.push({ changes: { dataVersion: this.dataVersion, parts }, sent, words, gone, headSent: NOT_SENT });
      parts = [];
      sent = new Map();
      words = new Map();
      gone = new Map();
      bytes = 0;
    };
    for (const key of this.sendableKeys()) {
      if (key === HEAD_CONFLICT) {
        continue;
      }
      const entry = this.entries.get(key) as Entry;
      if (this.differs(entry) !== differing) {
        continue;
      }
      const size = sizeOf(entry.mine);
      if (entry.mine !== undefined && size > PART_LIMITS.maxPartBytes) {
        this.rejections.set(key, `The part ${key} has ${size} bytes; a part has at most ${PART_LIMITS.maxPartBytes}.`);
        continue;
      }
      const changeSize = size + sizeOf(key) + 64;
      if (parts.length >= PART_LIMITS.maxPartsPerSave || (parts.length > 0 && bytes + changeSize > SAVE_BUDGET_BYTES)) {
        flush();
      }
      parts.push({ key, content: entry.mine === undefined ? null : entry.mine, baseRevision: entry.baseRevision });
      sent.set(key, entry.mine);
      words.set(key, [...entry.writes.values()]);
      gone.set(key, entry.goneAt);
      bytes += changeSize;
    }
    let head: PartChanges["head"];
    if (this.head !== null && this.isDirty(this.head) && this.differs(this.head) === differing && !this.rejections.has(HEAD_CONFLICT)) {
      const size = sizeOf(this.head.mine);
      if (size > SAVE_BUDGET_BYTES) {
        this.rejections.set(HEAD_CONFLICT, `The head has ${size} bytes; a head has at most ${SAVE_BUDGET_BYTES}.`);
      } else {
        head = { content: this.head.mine, baseRevision: this.head.baseRevision };
        if (parts.length > 0 && bytes + size > SAVE_BUDGET_BYTES) {
          flush();
        }
      }
    }
    if (parts.length > 0 || head !== undefined) {
      batches.push({
        changes: { dataVersion: this.dataVersion, ...(head === undefined ? {} : { head }), parts },
        sent,
        words,
        gone,
        headSent: head === undefined ? NOT_SENT : head.content,
      });
    }
    return batches;
  }

  /**
   * Returns the keys with unsaved changes that are not set aside as refused, sorted, the head as `@head`.
   *
   * @returns the keys
   */
  private sendableKeys(): string[] {
    return this.dirtyKeys().filter((key) => !this.rejections.has(key));
  }

  /**
   * Takes what a save stored as the new base, keeping changes made while it was in flight.
   *
   * @remarks
   * The answer may come after a read that shows a later version already; what it stored is settled then.
   *
   * @param batch - the request
   * @param saved - what the server stored
   * @param marks - the marks the save carried
   */
  private acknowledge(batch: SaveBatch, { summary: { version }, headRevision, head, parts }: PartsSaved, marks: readonly string[]): void {
    this.shareSaved([
      ...(this.head !== null && batch.headSent !== NOT_SENT ? [{ key: HEAD_CONFLICT, entry: this.head, content: head }] : []),
      ...parts.flatMap(({ key, content }) => {
        const entry = this.entries.get(key);
        return entry === undefined ? [] : [{ key, entry, content: content ?? undefined, carried: batch.words.get(key) }];
      }),
    ], version);
    if (this.head !== null && batch.headSent !== NOT_SENT && headRevision >= this.head.baseRevision) {
      const wasSent = deepEqual(this.head.mine, batch.headSent);
      this.rememberSaved(HEAD_CONFLICT, this.head.base, head);
      this.shareGone(this.head, head, headRevision);
      this.rebase(this.head, head, headRevision, version, marks);
      answered(this.head);
      if (wasSent) {
        this.head.mine = head;
      }
    }
    for (const part of parts) {
      const entry = this.entries.get(part.key);
      const content = part.content ?? undefined;
      if (entry === undefined || this.ageOf(entry, content, part.revision, version) < 0) {
        continue;
      }
      const wasSent = deepEqual(entry.mine, batch.sent.get(part.key));
      // A save that makes a part is stored on revision 0 even after the store read another version meanwhile: a clean
      // entry then shows only what others wrote, none of it the person's change, and it takes what this save stored.
      // A read that found no part again, as when the save was sent, is told by the version it was read at; unless the
      // person wrote since the save was sent, such as removing the part, which is their own word.
      const sentOn = batch.changes.parts.find((each) => each.key === part.key)?.baseRevision;
      const goneOn = batch.gone.get(part.key);
      const carried = batch.words.get(part.key) ?? [];
      // Only a write that still holds in what the person has counts: one a read merge has set aside, such as a nested edit
      // a colleague's make took the place of, is listed for them and no longer their word, so it is no write since.
      const wroteSince = [...entry.writes.values()].some(
        (write) => write.print === printOf(valueAt(entry.mine, write.path)) && !carried.some((each) => each.at === write.at && deepEqual(each.path, write.path)),
      );
      const isRead = sentOn !== entry.baseRevision || (entry.base === undefined && goneOn !== undefined && goneOn !== entry.goneAt && !wroteSince);
      const isOverRead = sentOn !== undefined && isRead && !this.differs(entry);
      const made = entry.base === undefined && content !== undefined;
      this.rememberSaved(part.key, entry.base, content);
      this.rebase(entry, content, content === undefined ? 0 : part.revision, version, []);
      answered(entry);
      if (wasSent || isOverRead) {
        entry.mine = entry.base;
      }
      if (isOverRead) {
        // A version of the person's that this save stored after all is no longer theirs to take back.
        this.forgetConflicts(this.conflictList.filter((conflict) => conflict.key === part.key && content !== undefined && deepEqual(conflict.discarded, content)));
      }
      if (made) {
        this.giveWayToLaterRemoval(part.key, entry, batch.sent.get(part.key));
      }
    }
    this.tellReturned();
    this.notify();
  }

  /**
   * Takes what a restore stored as the new base and the new local content of every part it names.
   *
   * @param saved - what the server stored
   */
  private adopt(saved: PartsSaved): void {
    if (saved.head !== null && saved.head !== undefined && this.head !== null) {
      this.forgetGone(this.head.base, saved.head);
      this.head = this.entry(saved.head, saved.headRevision, saved.summary.version);
      this.rejections.delete(HEAD_CONFLICT);
    }
    for (const part of saved.parts) {
      const content = part.content === null ? undefined : part.content;
      this.entries.set(part.key, this.entry(content, part.content === null ? 0 : part.revision, saved.summary.version));
      this.rejections.delete(part.key);
    }
  }

  /**
   * Re-reads conflicting parts and merges each with the local change, recording what a merge dropped.
   *
   * @remarks
   * While the person returns to a left store, such a read can run beside a save and be answered after it. What is no
   * newer than the base is dropped, or it would count as someone else's change of what was just saved.
   *
   * After a refused save an older version is taken as well, while the base is still the one held when the read was
   * sent: the server read after it had told that base, so its versions went back, as when it was restored from a
   * backup. A base taken since the read was sent may be newer than the read, and the ages decide again.
   *
   * @param keys - the conflicting part keys
   * @param head - whether the head conflicts
   * @param refused - whether the server just refused a save of them
   * @returns a promise of `true` when every part was merged, `false` when a read failed
   */
  private async resolve(keys: readonly string[], head: boolean, refused = false): Promise<boolean> {
    let queue = [...keys];
    let withHead = head;
    while (queue.length > 0 || withHead) {
      const batch = queue.slice(0, PART_LIMITS.maxKeysPerRead);
      queue = queue.slice(batch.length);
      const held = new Map([...batch.map((key) => this.entries.get(key)), this.head].flatMap((entry) => (entry === undefined || entry === null ? [] : [[entry, { ...entry }]])));
      const isNews = (entry: Entry, content: unknown, revision: number, version: number): boolean => {
        const age = this.ageOf(entry, content, revision, version);
        const before = held.get(entry);
        const isHeld = before !== undefined && before.base === entry.base && before.baseRevision === entry.baseRevision && before.goneAt === entry.goneAt;
        return age > 0 || (refused && isHeld && (age < 0 || !deepEqual(content, entry.base)));
      };
      const result = await bounded(this.bridge.clock, (signal) => this.bridge.readParts(this.projectId, this.documentId, { keys: batch, head: withHead }, signal));
      withHead = false;
      if (result.kind !== "parts") {
        this.problem(result);
        return false;
      }
      if (!this.sameDataVersion(result.read)) {
        return false;
      }
      this.noticeRead(result.read);
      const { head: headRead, summary: { version } } = result.read;
      const theirs = new Map<string, { readonly content: unknown; readonly revision: number }>();
      for (const part of result.read.parts) {
        theirs.set(part.key, part);
      }
      for (const key of result.read.absent) {
        theirs.set(key, { content: undefined, revision: 0 });
      }
      for (const [key, server] of theirs) {
        const entry = this.entries.get(key);
        if (entry !== undefined && isNews(entry, server.content, server.revision, version)) {
          this.mergeInto(key, entry, server.content, server.revision, version, []);
        }
      }
      if (headRead !== null && this.head !== null && isNews(this.head, headRead.content, headRead.revision, version)) {
        this.mergeInto(HEAD_CONFLICT, this.head, headRead.content, headRead.revision, version, marksOf(headRead.saveId));
      }
      queue = [...result.read.omitted, ...queue];
    }
    this.tellReturned();
    this.notify();
    return true;
  }

  /**
   * Merges the server's version into an entry: the server's value stays where both changed a place, and the person's
   * version is held as a conflict. A value the person wrote in another tab later than here is their last word and
   * stands; what they wrote here is held as well when they did not see it there.
   *
   * @param key - the part key or `@head`
   * @param entry - the entry
   * @param theirs - the server's content, `undefined` when the part does not exist
   * @param revision - the server's revision
   * @param version - the document's version in the same answer
   * @param marks - the marks of the server's head; none for a part
   */
  private mergeInto(key: string, entry: Entry, theirs: unknown, revision: number, version: number, marks: readonly string[]): void {
    const typed = entry.mine;
    const unseen: JsonPath[] = [];
    const taken: JsonPath[] = [];
    for (const write of this.savedWrites(key, theirs)) {
      const here = [...entry.writes.values()].filter(({ path }) => overlaps(path, write.path));
      this.giveWay(entry, theirs, write, unseen);
      const gone = key === HEAD_CONFLICT && here.length === 0 ? removedElsewhere(write, entry, theirs) : [];
      const isLater = [...entry.writes.values()].every(({ path, at }) => at < write.at || !gone.some((place) => overlaps(path, place)));
      const without = gone.reduce<unknown>((content, path) => withValueAt(content, path, undefined), entry.mine);
      if (isLater && gone.some((path) => !deepEqual(valueAt(entry.base, path), valueAt(entry.mine, path))) && !losesElements(entry.base, theirs, entry.mine, without)) {
        taken.push(...gone.filter((path) => !gone.some((outer) => outer !== path && holds(outer, path))));
        entry.mine = without;
      }
    }
    const base =
      entry.unconfirmed.length === 0
        ? entry.base
        : unansweredBase(entry.base, entry.unconfirmed.map((save) => save.content), theirs);
    // Without a lost answer none of this store's saves is in the server's version, so a move in one is still to be saved.
    const lost = entry.unconfirmed.some((save) => save.lost === true);
    const sides = key === HEAD_CONFLICT && theirs !== undefined && this.differs(entry) ? rejoin(lost ? base : entry.base, entry.mine, theirs, marks, mergePart) : { mine: entry.mine, theirs, held: [] };
    const merged = mergePartReport(base, sides.mine, sides.theirs);
    const value = key === HEAD_CONFLICT && !this.differs(entry) ? withoutRemoved(entry, merged.value, theirs) : merged.value;
    const listedPaths = merged.conflict?.paths ?? [];
    // A layer that stays in a list others filled is named itself: it may move on before the person decides.
    const elsewhere = key === HEAD_CONFLICT ? listedPaths.flatMap((path) => movedOut(entry.mine, valueAt(value, path), path)) : [];
    const back = key === HEAD_CONFLICT ? cameBack(entry.base, entry.mine, value, listedPaths) : [];
    const overruled = unseen.length === 0 ? null : mergePartReport(base, typed, theirs).conflict;
    const dropped = (overruled?.paths ?? []).filter((path) => unseen.some((each) => overlaps(each, path)) && !listedPaths.some((each) => deepEqual(each, path)));
    dropped.push(...taken);
    // A word the person saved in another tab before this tab wrote over its place may be stored only now: the merge
    // keeps it, as it keeps any value they wrote earlier, and lists what this tab wrote later. A word stored before the
    // version this tab already holds was followed by something the tab saw: the same print now is someone else's value.
    const isSeenOver = (write: SavedWrite): boolean =>
      write.stored !== undefined && (entry.base === undefined ? entry.goneAt : entry.baseRevision) > write.stored;
    if (theirs !== undefined) {
      dropped.push(...this.savedWrites(key, theirs)
        .filter((write) => !isSeenOver(write) && [...entry.writes.values()].some(({ path, at }) => at > write.at && holds(path, write.path)))
        .map(({ path }) => path)
        .filter((path) => !deepEqual(valueAt(entry.mine, path), valueAt(theirs, path)) && !deepEqual(valueAt(base, path), valueAt(theirs, path)))
        .filter((path) => ![...listedPaths, ...dropped].some((each) => overlaps(each, path))));
    }
    // A value the person took back equals the base, yet what somebody wrote or removed there may have followed it.
    const isOwn = (path: JsonPath): boolean =>
      [typed, ...entry.unconfirmed.map(({ content }) => content)].some((content) => deepEqual(valueAt(content, path), valueAt(theirs, path))) ||
      (theirs !== undefined && this.savedWrites(key, theirs).some((write) => overlaps(write.path, path)));
    const undone = key === HEAD_CONFLICT || typed === undefined || entry.unconfirmed.some(({ content }) => content === undefined)
      ? []
      : [...entry.writes.values()].filter(({ path }) => deepEqual(valueAt(typed, path), valueAt(entry.base, path)) && entry.unconfirmed.some(({ content }) => !deepEqual(valueAt(content, path), valueAt(typed, path))) && !isOwn(path));
    const isUndone = undone.length > 0;
    if (theirs !== undefined) {
      dropped.push(...undone.map(({ path }) => path).filter((path) => !listedPaths.some((each) => deepEqual(each, path))));
    }
    // A removal the person saved later in another tab takes the whole part: what this tab wrote, unseen there, is listed.
    if (isUndone || merged.conflict !== null || back.length > 0 || sides.held.length > 0 || dropped.length > 0 || overruled?.kind === "removed-by-me" || overruled?.kind === "removed-by-them") {
      const conflict = merged.conflict ?? overruled ?? { kind: isUndone && theirs === undefined ? ("removed-by-them" as const) : ("edited-both" as const), paths: [] };
      this.recordConflict({ key, kind: conflict.kind, discarded: unseen.length + taken.length === 0 ? entry.mine : typed, paths: [...listedPaths, ...dropped, ...elsewhere, ...back, ...sides.held], at: new Date(this.bridge.clock.now()).toISOString() });
    }
    if (key === HEAD_CONFLICT) {
      this.shareGone(entry, theirs, revision);
    }
    if (key !== HEAD_CONFLICT) {
      this.shareShown(key, entry, typed, theirs);
    }
    entry.mine = value;
    this.rebase(entry, theirs, revision, version, marks);
  }

  /**
   * Gives way to a later word the person wrote in another tab and saved: what this tab wrote at that place, all of it
   * earlier, takes the saved value.
   *
   * @param entry - the entry, whose local content changes
   * @param theirs - the server's content, which shows the saved word; `undefined` when the part does not exist
   * @param write - the saved word
   * @param unseen - receives the place when the person had not seen there what this tab held
   */
  private giveWay(entry: Entry, theirs: unknown, write: SavedWrite, unseen: JsonPath[]): void {
    const here = [...entry.writes.values()].filter(({ path }) => overlaps(path, write.path));
    // A word inside a place this tab moved or removed whole does not take that back; the merge decides there.
    if (here.length > 0 && here.every(({ path, at }) => at < write.at && holds(write.path, path))) {
      const placed = write.path.length === 0 || entry.mine === undefined ? theirs : placeFrom(theirs, entry.mine, entry.mine, write.path);
      // The person's last word may remove what they made elsewhere, but never an element only this tab knows of.
      if (!losesElements(entry.base, theirs, entry.mine, placed)) {
        if (write.over !== printOf(valueAt(entry.mine, write.path))) {
          unseen.push(write.path);
        }
        entry.mine = placed;
      }
    }
  }

  /**
   * Gives way, after a save that made a part, to a removal of the whole part the person saved in another tab after
   * every word that save carried.
   *
   * @remarks
   * A part that does not exist has the revision `0`, so a save that makes it is stored even when it arrives after the
   * person removed the part in another tab: the removal is their last word, and it is sent again. Where this tab wrote
   * the part after that removal, the part stays and the removal is listed, so the person can still take it back.
   *
   * @param key - the part key
   * @param entry - the entry, already on what the save stored
   * @param sent - the content the save carried
   */
  private giveWayToLaterRemoval(key: string, entry: Entry, sent: unknown): void {
    const carried = [...entry.writes.values()].filter(({ path, print }) => print === printOf(valueAt(sent, path))).map(({ at }) => at);
    if (carried.length === 0) {
      return;
    }
    const after = Math.max(...carried);
    const gone = printOf(undefined);
    const removal = this.readSavedWrites().filter((word) => word.key === key && word.path.length === 0 && word.print === gone && word.at > after).at(-1);
    if (removal === undefined || entry.mine === undefined) {
      return;
    }
    const typed = entry.mine;
    const unseen: JsonPath[] = [];
    this.giveWay(entry, undefined, removal, unseen);
    const at = new Date(this.bridge.clock.now()).toISOString();
    if (entry.mine !== undefined) {
      this.recordConflict({ key, kind: "removed-by-me", discarded: undefined, paths: [], at });
    } else if (unseen.length > 0) {
      this.recordConflict({ key, kind: "removed-by-them", discarded: typed, paths: [], at });
    }
  }

  /**
   * Gives way, before a save, to the later words of the person's other tabs on parts the server does not hold.
   *
   * @remarks
   * A part that does not exist has the revision `0` however often it was removed, so a save that creates it is stored
   * even when the person removed it again in another tab after this one wrote it. Only the words the tabs share tell
   * that removal, and the value this tab held is listed when the person had not seen the removal here.
   */
  private giveWayToLaterWords(): void {
    for (const [key, entry] of this.entries) {
      if (entry.base !== undefined || entry.mine === undefined || !this.differs(entry)) {
        continue;
      }
      const typed = entry.mine;
      const unseen: JsonPath[] = [];
      for (const write of this.savedWrites(key, undefined)) {
        this.giveWay(entry, undefined, write, unseen);
      }
      if (unseen.length > 0) {
        // A part that is still there lost only places: they are listed, so keeping them puts back only those.
        const removed = entry.mine === undefined;
        this.recordConflict({ key, kind: removed ? "removed-by-them" : "edited-both", discarded: typed, paths: removed ? [] : unseen, at: new Date(this.bridge.clock.now()).toISOString() });
      }
      if (entry.mine !== typed) {
        this.notify();
      }
    }
  }

  /**
   * Shares with the person's other tabs the words of this tab on a part the server shows already, though this tab never
   * saved them: someone, often another tab of the person, stored the same value first.
   *
   * @remarks
   * Such a word is still the person's word, and the latest at its place: a tab that wrote there earlier and saves later
   * gives way to it as to a saved one. A shared word that is newer at the same place stays.
   *
   * @param key - the part key
   * @param entry - the entry, still on the base before the server's content
   * @param typed - the local content before the merge
   * @param theirs - the server's content
   */
  private shareShown(key: string, entry: Entry, typed: unknown, theirs: unknown): void {
    const shown = [...entry.writes.values()].filter(({ path, print }) =>
      print === printOf(valueAt(typed, path)) && print === printOf(valueAt(theirs, path)) && !deepEqual(valueAt(entry.base, path), valueAt(theirs, path)));
    if (shown.length === 0) {
      return;
    }
    const writes = this.readSavedWrites();
    const placeOf = (write: { readonly key: string; readonly path: JsonPath }): string => JSON.stringify([write.key, write.path]);
    const added = shown.map((write) => ({ key, ...write })).filter((write) => !writes.some((each) => each.kept === undefined && placeOf(each) === placeOf(write) && each.at >= write.at));
    if (added.length > 0) {
      const isNew = new Set(added.map(placeOf));
      this.writeSavedWrites([...writes.filter((write) => write.kept !== undefined || !isNew.has(placeOf(write))), ...added]);
    }
  }

  /**
   * Sets the base of an entry to what the server holds, and forgets the unanswered saves this settles.
   *
   * @remarks
   * The server stores a save only while the part still has the revision the save was based on, so a save sent on
   * another revision than the new one can never be stored any more; one sent on the same revision still can.
   *
   * @param entry - the entry
   * @param content - the server's content, `undefined` when the part does not exist
   * @param revision - the server's revision
   * @param version - the document's version in the same answer
   * @param marks - the marks of the server's head; none for a part
   */
  private rebase(entry: Entry, content: unknown, revision: number, version: number, marks: readonly string[]): void {
    entry.marks = marks;
    entry.base = content;
    entry.baseRevision = revision;
    const sent = entry.unconfirmed.map((save) => save.content);
    entry.unconfirmed = entry.unconfirmed.filter((save) => save.baseRevision === revision);
    entry.goneAt = version;
    if (entry.removed.size > 0) {
      const stored = elementPaths(content);
      const places = sent.map((each) => ({ content: each, paths: elementPaths(each) }));
      for (const [id, element] of [...entry.removed]) {
        const path = stored.get(id);
        if (path === undefined) {
          // An element the server does not hold any more is gone: nothing brings it back.
          entry.removed.delete(id);
          continue;
        }
        // The person's changes of it go on from the element as it is stored now.
        const theirs = valueAt(content, path);
        const own = places.flatMap((each) => (each.paths.has(id) ? [valueAt(each.content, each.paths.get(id) as JsonPath)] : []));
        entry.removed.set(id, { id, base: theirs, mine: mergePart(unansweredBase(element.base, own, theirs), element.mine, theirs) });
      }
    }
  }

  /**
   * Remembers what a request is about to send, until its answer or a newer revision settles it.
   *
   * @param batch - the request
   */
  private remember(batch: SaveBatch): void {
    const note = (entry: Entry | null | undefined, content: unknown): void => {
      if (entry === null || entry === undefined) {
        return;
      }
      const known = entry.unconfirmed.some((save) => save.baseRevision === entry.baseRevision && deepEqual(save.content, content));
      if (!known) {
        entry.unconfirmed = [...entry.unconfirmed, { ...(content === undefined ? {} : { content }), baseRevision: entry.baseRevision }].slice(-PART_UNCONFIRMED_LIMIT);
      }
    };
    for (const [key, content] of batch.sent) {
      note(this.entries.get(key), content);
    }
    if (batch.headSent !== NOT_SENT) {
      note(this.head, batch.headSent);
    }
  }

  /**
   * Notes that a request ended without an answer, so that the server may hold what it sent.
   *
   * @param batch - the request
   */
  private noteLost(batch: SaveBatch): void {
    const note = (entry: Entry | null | undefined, content: unknown): void => {
      if (entry !== null && entry !== undefined) {
        entry.unconfirmed = entry.unconfirmed.map((save) => (save.baseRevision === entry.baseRevision && deepEqual(save.content, content) ? { ...save, lost: true } : save));
      }
    };
    for (const [key, content] of batch.sent) {
      note(this.entries.get(key), content);
    }
    if (batch.headSent !== NOT_SENT) {
      note(this.head, batch.headSent);
    }
  }

  /**
   * Lists a conflict and keeps the version it dropped in the storage.
   *
   * @param conflict - the conflict
   */
  private recordConflict(conflict: Omit<PartConflict, "id">): void {
    const listed: PartConflict = { id: tabId(), ...conflict };
    this.conflictList.push(listed);
    // Read first: another tab of the person may have kept versions of the same part meanwhile.
    this.writeDiscarded(conflict.key, [...this.readDiscarded(conflict.key), listed]);
  }

  /**
   * Reads the kept versions of one part from the storage.
   *
   * @param key - the part key or `@head`
   * @returns the conflicts, oldest first; none when the storage has none or cannot be read
   */
  private readDiscarded(key: string): PartConflict[] {
    let kept: unknown;
    try {
      kept = JSON.parse(this.storage()?.getItem(partDiscardedKey(this.username, this.documentId, key)) ?? "null");
    } catch {
      return [];
    }
    // A single conflict is what an earlier version of the store kept per part.
    return (Array.isArray(kept) ? (kept as unknown[]) : [kept]).filter(
      (conflict): conflict is PartConflict =>
        typeof conflict === "object" && conflict !== null && typeof (conflict as PartConflict).at === "string" && typeof (conflict as PartConflict).id === "string",
    );
  }

  /**
   * Writes the kept versions of one part to the storage, or removes the item when none is left.
   *
   * @param key - the part key or `@head`
   * @param conflicts - the conflicts, oldest first
   */
  private writeDiscarded(key: string, conflicts: readonly PartConflict[]): void {
    const storageKey = partDiscardedKey(this.username, this.documentId, key);
    try {
      if (conflicts.length === 0) {
        this.storage()?.removeItem(storageKey);
      } else {
        this.storage()?.setItem(storageKey, JSON.stringify(conflicts));
      }
    } catch {
      // Without storage the conflicts are still listed in the snapshot for the session.
    }
  }

  /**
   * Reads which conflicts of the document the person decided, in any tab.
   *
   * @returns the ids; none when the storage has none or cannot be read
   */
  private readDecided(): Set<string> {
    try {
      const ids: unknown = JSON.parse(this.storage()?.getItem(`${PART_DECIDED_KEY_PREFIX}:${this.username}:${this.documentId}`) ?? "null");
      return new Set(Array.isArray(ids) ? (ids as unknown[]).filter((id): id is string => typeof id === "string") : []);
    } catch {
      return new Set();
    }
  }

  /**
   * Follows what the person's other tabs did with held versions, and tells the listeners when the list changed.
   */
  private followDiscarded(): void {
    const before = this.conflictList.map((conflict) => conflict.id).join();
    this.takeDiscarded();
    if (this.conflictList.map((conflict) => conflict.id).join() !== before) {
      this.notify();
    }
  }

  /**
   * Takes over the person's held versions from the storage, as another store of the person left them, and drops the
   * listed ones they decided in another tab.
   *
   * @remarks
   * Only a recorded decision drops one: a version that is merely missing in the storage, because it did not fit or
   * the storage was cleared, stays listed. One that is listed here already stays as it is.
   */
  private takeDiscarded(): void {
    const storage = this.storage();
    if (storage === null) {
      return;
    }
    const decided = this.readDecided();
    const open = this.conflictList.filter((conflict) => !decided.has(conflict.id));
    this.conflictList.splice(0, this.conflictList.length, ...open);
    const listed = new Set(open.map((conflict) => conflict.id));
    const prefix = partDiscardedKey(this.username, this.documentId, "");
    for (const storageKey of this.keysWith(storage, prefix)) {
      const key = storageKey.slice(prefix.length);
      const kept = this.readDiscarded(key);
      if (kept.length === 0) {
        this.writeDiscarded(key, kept);
      }
      // A held version waits for the person however long it takes: it ends only by their decision.
      this.conflictList.push(...kept.filter((conflict) => !listed.has(conflict.id) && !decided.has(conflict.id)));
    }
    this.conflictList.sort((left, right) => (left.at < right.at ? -1 : left.at > right.at ? 1 : 0));
  }

  /**
   * Handles a refused request.
   *
   * @param result - the problem
   */
  private problem(result: ProblemResult): void {
    if (FINAL_PROBLEMS.has(result.problem) && result.problem !== "rejected") {
      if (this.editable()) {
        this.settleDrafts?.();
      }
    }
    this.lastMessage = result.message;
    switch (result.problem) {
      case "data-version":
        this.readOnlyReason = "moduleUpdated";
        this.writeBackups();
        break;
      case "migration-failed":
      case "module-missing":
        this.readOnlyReason = "moduleUnavailable";
        this.writeBackups();
        break;
      case "gone":
        // It may come back out of the trash: the person's changes stay in their backup for then.
        this.readOnlyReason = "gone";
        this.writeBackups();
        if (this.head !== null) {
          this.awaitReturn();
        }
        break;
      case "rejected":
        break;
      case "unauthenticated":
        this.bridge.sessionExpired();
        this.retry(result);
        break;
      case "forbidden":
        this.bridge.refreshPermissions(this.projectId);
        if (this.mayEdit()) {
          this.retry(result);
        } else {
          this.readOnlyReason = "role";
        }
        break;
      default:
        this.retry(result);
    }
    this.notify();
  }

  /**
   * Retries the save after a growing pause, and never sooner than the server asked.
   *
   * @param result - the problem, or `null` after conflicts that kept recurring
   */
  private retry(result: ProblemResult | null): void {
    if (this.state !== "loading") {
      this.state = "failed";
    }
    if (this.tabRole === "returning" && this.cancelSave !== null) {
      // The reads after a return are tried again on their own; those that fail never put the waiting save off.
      return;
    }
    const wait = Math.max(this.retryMs, result?.retryAfterMs ?? 0);
    this.retryMs = Math.min(this.retryMs * 2, DOCUMENT_TIMING.retryMaxMs);
    if (this.head !== null) {
      this.scheduleSave(wait);
    }
  }

  /**
   * Returns the keys with unsaved changes, sorted, the head as `@head`.
   *
   * @returns the keys
   */
  private dirtyKeys(): string[] {
    const keys = [...this.entries.entries()].filter(([, entry]) => this.isDirty(entry)).map(([key]) => key).sort();
    return this.head !== null && this.isDirty(this.head) ? [HEAD_CONFLICT, ...keys] : keys;
  }

  /**
   * Returns the keys whose content in the request under way is no longer what the person left there.
   *
   * @remarks
   * Such an entry may look like its base again, so it counts as saved until the answer comes. Should the page end
   * before that, only a backup still knows that the person took back what the server is about to store.
   *
   * @returns the keys, the head as `@head`
   */
  private takenBackKeys(): string[] {
    const batch = this.sending;
    if (batch === null) {
      return [];
    }
    const keys = [...batch.sent].filter(([key, content]) => {
      const entry = this.entries.get(key);
      return entry !== undefined && !deepEqual(entry.mine, content);
    }).map(([key]) => key);
    return this.head !== null && batch.headSent !== NOT_SENT && !deepEqual(this.head.mine, batch.headSent) ? [HEAD_CONFLICT, ...keys] : keys;
  }

  /**
   * Tells whether an entry looks like its base, so that at most an unanswered save of it is to be taken back.
   *
   * @param entry - the entry, or nothing when the part is not loaded
   * @returns `true` when it has no change of its own
   */
  private looksSaved(entry: Entry | null | undefined): boolean {
    return entry === null || entry === undefined || !this.differs(entry);
  }

  /**
   * Writes the backups of the unsaved parts within the bounds under this store's key and removes this store's
   * backups of saved parts; backups of other tabs are never removed here.
   */
  private writeBackups(): void {
    const storage = this.storage();
    if (storage === null || this.closed) {
      return;
    }
    // A held-back timer may run this first after a long silence: what another store took meanwhile is not written back.
    this.sign();
    const keep = new Set<string>();
    const now = this.bridge.clock.now();
    let bytes = 0;
    let overflow = false;
    let full = false;
    // New changes first: what only takes an unanswered save back must not push one of them out of the limits.
    const unsaved = [...new Set([...this.dirtyKeys(), ...this.takenBackKeys()])].map((key) => ({ key, entry: key === HEAD_CONFLICT ? this.head : this.entries.get(key) }));
    for (const { key, entry } of unsaved.sort((a, b) => Number(this.looksSaved(a.entry)) - Number(this.looksSaved(b.entry)))) {
      if (entry === null || entry === undefined) {
        continue;
      }
      // What looks like its base again was written all the same, where a save without an answer holds another value.
      const places = this.differs(entry) ? writtenPlaces(entry.base, entry.mine) : entry.unconfirmed.flatMap((save) => writtenPlaces(save.content, entry.mine));
      const backup: PartBackup = {
        ...(entry.base === undefined ? {} : { base: entry.base }),
        ...(entry.mine === undefined ? {} : { mine: entry.mine }),
        baseRevision: entry.baseRevision,
        ...(entry.base === undefined ? { goneAt: entry.goneAt } : {}),
        ...(entry.unconfirmed.length === 0 ? {} : { unconfirmed: entry.unconfirmed }),
        ...(entry.removed.size === 0 ? {} : { removed: [...entry.removed.values()] }),
        writes: places.map((path) => {
          const from = entry.writes.get(JSON.stringify(path))?.from;
          return { path, at: this.writtenAt(entry, path) ?? now, print: printOf(valueAt(entry.mine, path)), over: seenBefore(entry, path), ...(from === undefined ? {} : { from }) };
        }),
        dataVersion: this.dataVersion,
        at: new Date(now).toISOString(),
      };
      const text = JSON.stringify(backup);
      const size = UTF8.encode(text).length;
      if (keep.size >= PART_BACKUP_LIMITS.maxParts || bytes + size > PART_BACKUP_LIMITS.maxBytes) {
        overflow = true;
        continue;
      }
      const write = (): boolean => {
        try {
          storage.setItem(partBackupKey(this.username, this.documentId, this.tab, key), text);
          return true;
        } catch {
          return false;
        }
      };
      if (write() || (!full && makeRoom(storage, write))) {
        keep.add(key);
        bytes += size;
      } else {
        // Nothing is left to give way for the other parts either.
        full = true;
        overflow = true;
      }
    }
    for (const key of this.backedUp) {
      if (!keep.has(key)) {
        try {
          storage.removeItem(partBackupKey(this.username, this.documentId, this.tab, key));
        } catch {
          // A storage that refuses the removal keeps a backup the next start finds clean and drops.
        }
      }
    }
    this.backedUp.clear();
    for (const key of keep) {
      this.backedUp.add(key);
    }
    if (this.backupOverflow !== overflow) {
      this.backupOverflow = overflow;
      this.notify();
    }
  }

  /**
   * Proves this store alive for as long as it is open: holds its Web Lock, which the browser releases with the tab.
   *
   * @remarks
   * The lock is requested before the store writes anything, so no other store ever finds a backup of this one
   * without it. Without locks the heartbeat's instant in the storage stands in.
   */
  private holdTab(): void {
    if (this.locks === null) {
      return;
    }
    const held = new Promise<void>((release) => {
      this.releaseTab = release;
    });
    try {
      this.locks.request(partTabLock(this.username, this.documentId, this.tab), {}, () => held).catch(() => undefined);
    } catch {
      // Without the lock this store counts as gone to others: its backups are then taken over early, never lost.
    }
  }

  /**
   * Renews this store's sign of life, follows what other tabs did with held versions, takes over the backups of tabs
   * that are gone, and schedules the next heartbeat.
   *
   * @returns a promise that settles when the backups found now were taken over
   */
  private async heartbeat(): Promise<void> {
    this.cancelHeartbeat?.();
    this.cancelHeartbeat = null;
    if (this.closed) {
      return;
    }
    this.cancelHeartbeat = this.bridge.clock.schedule(() => {
      this.cancelHeartbeat = null;
      void this.heartbeat();
    }, PART_TAB_HEARTBEAT_MS);
    const storage = this.storage();
    if (storage === null) {
      return;
    }
    this.sign();
    this.followDiscarded();
    await this.takeBackups(storage);
  }

  /**
   * Renews this store's sign of life without Web Locks, after giving up what another store took while it was silent.
   *
   * @remarks
   * A tab whose timers the browser held back for longer than {@link PART_TAB_LEASE_MS} seemed gone, and another
   * store may have taken its backups over. Such a change now belongs to that store, which saves it or keeps it in its
   * own backup; saving it from here too would put an older value over what the person typed there since. So this
   * store drops every unsaved change whose backup is no longer in the storage and re-reads. It runs before every
   * heartbeat, every save and every backup.
   */
  private sign(): void {
    const storage = this.storage();
    if (this.locks !== null || storage === null || this.closed) {
      return;
    }
    const now = this.bridge.clock.now();
    let given = false;
    if (this.lastSign !== null && now - this.lastSign >= PART_TAB_LEASE_MS) {
      for (const key of [...this.backedUp]) {
        const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
        let kept = true;
        try {
          kept = storage.getItem(partBackupKey(this.username, this.documentId, this.tab, key)) !== null;
        } catch {
          // A storage that cannot be read says nothing; the change stays here.
        }
        if (!kept && entry !== null && entry !== undefined) {
          entry.mine = entry.base;
          entry.unconfirmed = [];
          this.backedUp.delete(key);
          given = true;
        }
      }
    }
    this.lastSign = now;
    try {
      storage.setItem(partTabKey(this.username, this.documentId, this.tab), new Date(now).toISOString());
    } catch {
      // Without its instant this store counts as gone to others: its backups are taken over early, never lost.
    }
    if (given) {
      this.notify();
      void this.refresh();
    }
  }

  /**
   * Takes over the backups of every tab of this user and document that is gone.
   *
   * @remarks
   * With Web Locks a tab is gone when its lock is free, and this store holds that lock while it takes the backups
   * over, so no second store takes them too. Without locks a tab is gone when it left no instant or its instant is
   * older than {@link PART_TAB_LEASE_MS}. The tabs are taken in the order they last wrote a backup, the earliest
   * first, so the result does not hang on their random ids.
   *
   * @param storage - the storage
   * @returns a promise that settles when every tab was looked at
   */
  private async takeBackups(storage: Storage): Promise<void> {
    if (!this.editable() || this.head === null) {
      return;
    }
    const backups = `${PART_BACKUP_KEY_PREFIX}:${this.username}:${this.documentId}:`;
    const signs = partTabKey(this.username, this.documentId, "");
    const tabs = new Set<string>();
    // When each tab last wrote a backup. A tab that handed over twice left two ids; taking the earlier one first
    // replays the person's words in their order, as random ids would not.
    const lastAt = new Map<string, number>();
    for (const storageKey of this.keysWith(storage, backups)) {
      const colon = storageKey.indexOf(":", backups.length);
      if (colon > backups.length) {
        const tab = storageKey.slice(backups.length, colon);
        tabs.add(tab);
        let at = Number.NaN;
        try {
          at = Date.parse((JSON.parse(storage.getItem(storageKey) ?? "null") as { readonly at?: unknown } | null)?.at as string);
        } catch {
          // A backup that cannot be read is skipped by the takeover as well.
        }
        if (!Number.isNaN(at)) {
          lastAt.set(tab, Math.max(lastAt.get(tab) ?? at, at));
        }
      }
    }
    for (const storageKey of this.keysWith(storage, signs)) {
      tabs.add(storageKey.slice(signs.length));
    }
    tabs.delete(this.tab);
    let taken = 0;
    const order = (tab: string): number => lastAt.get(tab) ?? Number.POSITIVE_INFINITY;
    for (const tab of [...tabs].sort((left, right) => order(left) - order(right) || (left < right ? -1 : left > right ? 1 : 0))) {
      if (this.locks === null) {
        if (this.lapsed(storage, tab)) {
          taken += this.takeTab(storage, tab);
        }
        continue;
      }
      try {
        await this.locks.request(partTabLock(this.username, this.documentId, tab), { ifAvailable: true }, (lock) => {
          if (lock !== null) {
            taken += this.takeTab(storage, tab);
          }
          return Promise.resolve();
        });
      } catch {
        // A lock that cannot be asked for says nothing; the tab's backups wait for the next heartbeat.
      }
    }
    if (taken > 0) {
      this.restored += taken;
      this.changed();
    }
  }

  /**
   * Tells whether a tab without Web Locks is gone.
   *
   * @param storage - the storage
   * @param tab - the tab's id
   * @returns `true` when the tab left no instant, or one older than {@link PART_TAB_LEASE_MS}
   */
  private lapsed(storage: Storage, tab: string): boolean {
    let seen: number;
    try {
      seen = Date.parse(storage.getItem(partTabKey(this.username, this.documentId, tab)) ?? "");
    } catch {
      return false;
    }
    return Number.isNaN(seen) || this.bridge.clock.now() - seen >= PART_TAB_LEASE_MS;
  }

  /**
   * Takes over the backups of one tab that is gone and removes them, and its instant, from the storage.
   *
   * @remarks
   * A backup leaves the storage only once its change is saved or in this store's own backup; one that did not fit
   * stays where it is and is merged again at the next heartbeat, which changes nothing a second time.
   *
   * @param storage - the storage
   * @param tab - the tab's id
   * @returns how many backups were taken over
   */
  private takeTab(storage: Storage, tab: string): number {
    if (!this.editable() || this.head === null) {
      return 0;
    }
    const prefix = `${PART_BACKUP_KEY_PREFIX}:${this.username}:${this.documentId}:${tab}:`;
    const taken: { readonly key: string; readonly storageKey: string }[] = [];
    let left = false;
    for (const storageKey of this.keysWith(storage, prefix)) {
      let backup: PartBackup | null;
      try {
        backup = JSON.parse(storage.getItem(storageKey) ?? "null") as PartBackup | null;
      } catch {
        backup = null;
      }
      if (typeof backup !== "object" || backup === null || typeof backup.baseRevision !== "number") {
        continue;
      }
      if (backup.dataVersion !== this.dataVersion) {
        left = true;
        continue;
      }
      const key = storageKey.slice(prefix.length);
      this.takeBackup(key, backup);
      taken.push({ key, storageKey });
    }
    if (taken.length > 0) {
      this.writeBackups();
    }
    for (const { key, storageKey } of taken) {
      const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
      if (entry !== undefined && entry !== null && this.isDirty(entry) && !this.backedUp.has(key)) {
        left = true;
        continue;
      }
      try {
        storage.removeItem(storageKey);
      } catch {
        // The next heartbeat finds it again; merging it a second time changes nothing.
      }
    }
    if (!left) {
      try {
        storage.removeItem(partTabKey(this.username, this.documentId, tab));
      } catch {
        // An instant without backups costs a look at every heartbeat and nothing else.
      }
    }
    return taken.length;
  }

  /**
   * Merges the backup of a tab that is gone into this store.
   *
   * @remarks
   * 1. **One person, two tabs: the later word stands.** Where the backup and this store both wrote a place, the
   *    times of the two writes decide, without a conflict: nobody else's value is involved, and the person typed over
   *    their own. This holds for what this store saved already as for what it has not. Only a value of several things,
   *    such as the cells of a chunk, that the other tab wrote over without having seen it is listed. Two writes in the
   *    same millisecond have no order: this store's stands and the backup's version is listed.
   * 2. The backup is then brought to this store's base as its own store would have done on a conflict: merged
   *    three-way with the server's version, its change winning, a dropped version of someone else listed. When this
   *    store's base is the older of the two, this store's entry is brought to the backup's base instead.
   * 3. Unsaved changes of this store in places the backup did not write stay as they are.
   *
   * An element the backup moved into a group this store removed later goes back to where it was: this store showed it
   * there when the person removed the group, so the removal never meant it.
   *
   * A backup without the times of its writes, as an earlier version of the store wrote it, counts as written when it
   * was stored.
   *
   * @param key - the part key or `@head`
   * @param backup - the backup
   */
  private takeBackup(key: string, backup: PartBackup): void {
    // Their answers went to a page that is gone: this store never learns whether the server holds them.
    const unconfirmed = (Array.isArray(backup.unconfirmed) ? backup.unconfirmed : [])
      .filter((save) => typeof save === "object" && save !== null && typeof save.baseRevision === "number")
      .map((save) => ({ ...save, lost: true }));
    const stored = Date.parse(backup.at);
    const writes: Write[] = Array.isArray(backup.writes)
      ? backup.writes.filter((write) => typeof write === "object" && write !== null && Array.isArray(write.path) && typeof write.at === "number")
      : writtenPlaces(backup.base, backup.mine).map((path) => ({ path, at: Number.isNaN(stored) ? 0 : stored }));
    const theirs: Entry = {
      base: backup.base,
      baseRevision: backup.baseRevision,
      mine: backup.mine,
      unconfirmed,
      goneAt: backup.goneAt ?? -1,
      writes: new Map(writes.map((write) => [JSON.stringify(write.path), write])),
      marks: [],
      removed: new Map((Array.isArray(backup.removed) ? (backup.removed as RemovedElement[]).filter((each) => isJsonObject(each)) : []).map((each) => [each.id, each])),
    };
    const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
    if (entry === null || entry === undefined) {
      this.entries.set(key, theirs);
      return;
    }
    if (key === HEAD_CONFLICT) {
      // What the backup changed in an element this store removed later comes back with it, should it have to stay.
      noteRemoved(theirs.removed, theirs.base, theirs.mine, entry.mine);
    }
    // 1. The places both wrote: the later write stands.
    const later: Write[] = [];
    const overwritten: JsonPath[] = [];
    const elsewhere = this.savedWrites(key, entry.base);
    const wordHere = (write: Write): number | undefined =>
      this.writtenAt(entry, write.path, [...entry.writes.values(), ...elsewhere.filter((saved) => saved.at > write.at && holds(saved.path, write.path))]);
    const undone = key === HEAD_CONFLICT ? leftBehind(backup, writes, (write) => (wordHere(write) ?? -1) >= write.at) : new Set<Write>();
    // The later word was the last one without the person having known of this one. A plain value typed again is no
    // loss, a text of cells is.
    const words = [...entry.writes.values(), ...elsewhere];
    const isUnseen = (write: Write, at: number): boolean =>
      words.some((word) => word.at === at && overlaps(word.path, write.path) &&
        (word.path.length !== write.path.length || isOpaque(valueAt(backup.mine, write.path)) || isOpaque(valueAt(entry.mine, write.path))) &&
        word.over !== undefined && (word.over !== printOf(valueAt(backup.mine, word.path)) || (word.from ?? word.at) < write.at)) ||
      // Whoever made a removed part again wrote all of it; whoever did not know that it was removed wrote some of it.
      (backup.mine === undefined && isJsonObject(entry.base) && Object.keys(entry.base).some((name) => !words.some((word) => word.at > write.at && holds(word.path, [name]))));
    // A word at that instant on the place or around it that holds the same as the backup there. Inside a part, an
    // element the backup moved away is missing at its old place as well: only the whole part counts as gone.
    const saidSame = (write: Write, at: number, shown: boolean): boolean =>
      words.some((word) =>
        word.at === at && holds(word.path, write.path) && word.print !== undefined && word.print === printOf(valueAt(backup.mine, word.path)) &&
        (!shown || word.print === printOf(valueAt(entry.base, word.path))) &&
        (word.path.length === 0 || valueAt(backup.mine, word.path) !== undefined));
    // The same word, while the server still shows it: a colleague who wrote over it later is not overruled by the backup.
    const saidAgain = (write: Write, at: number): boolean => saidSame(write, at, true);
    for (const write of writes) {
      const here = undone.has(write) ? Number.POSITIVE_INFINITY : wordHere(write);
      if (here === undefined) {
        continue;
      }
      if (here > write.at && Number.isFinite(here) && saidAgain(write, here)) {
        // The later word holds there what the backup holds: it overrules nothing. Going back to the backup's base
        // instead would bring back what may only be there because a save of this backup arrived late.
        theirs.writes.set(JSON.stringify(write.path), { ...write, at: here });
        continue;
      }
      if (here >= write.at) {
        // A later word that said what the backup says knew of it, whoever wrote over it since: nothing is to be listed.
        if ((here === write.at || (isUnseen(write, here) && !saidSame(write, here, false))) && !deepEqual(valueAt(backup.mine, write.path), valueAt(entry.mine, write.path))) {
          const kind = backup.mine === undefined ? "removed-by-me" : "edited-both";
          this.recordConflict({ key, kind, discarded: here === write.at ? theirs.mine : backup.mine, paths: kind === "edited-both" ? [write.path] : [], at: new Date(this.bridge.clock.now()).toISOString() });
        }
        const takeBack = (content: unknown): unknown => placeFrom(theirs.base, theirs.mine, content, write.path);
        theirs.mine = write.path.length === 0 ? theirs.base : takeBack(theirs.mine);
        // The backup's sends at the place are void as well: otherwise its own unanswered value would count as the
        // server's news, and the base it went back to as a change of its own, written over that value. A send of the
        // whole part, such as its removal, goes back to the base as a whole.
        theirs.unconfirmed = theirs.unconfirmed.map((save) =>
          write.path.length === 0 ? { ...save, content: theirs.base } : save.content === undefined ? save : { ...save, content: takeBack(save.content) });
        theirs.writes.delete(JSON.stringify(write.path));
      } else {
        later.push(write);
        const saved = valueAt(entry.base, write.path);
        const mine = valueAt(entry.mine, write.path);
        // The other tab wrote over what this one holds unsaved, such as cells painted while their save hangs, unseen.
        if (write.over !== undefined && write.over !== printOf(mine) && isOpaque(mine) && !deepEqual(mine, saved) &&
            !deepEqual(mine, valueAt(backup.mine, write.path)) && !placesOrder(theirs.base, entry.mine, write.path)) {
          overwritten.push(write.path);
        }
        if (write.path.length > 0 && entry.writes.get(JSON.stringify(write.path))?.print === printOf(saved)) {
          // The server still holds there what this store wrote: the person's own earlier word, not someone else's.
          theirs.unconfirmed.push({ content: withValueAt(theirs.base ?? {}, write.path, saved), baseRevision: theirs.baseRevision });
        }
      }
    }
    // A part the backup made, whose every written place a later word took back, is not made: no remains of it stay.
    if (theirs.base === undefined && writes.length > 0 && theirs.writes.size === 0) {
      theirs.mine = undefined;
    }
    if (overwritten.length > 0) {
      const kind = backup.mine === undefined ? "removed-by-me" : "edited-both";
      this.recordConflict({ key, kind, discarded: entry.mine, paths: kind === "edited-both" ? overwritten : [], at: new Date(this.bridge.clock.now()).toISOString() });
    }
    // 2. The backup against the server's version.
    if (theirs.baseRevision !== entry.baseRevision && this.ageOf(entry, theirs.base, theirs.baseRevision, theirs.goneAt) > 0) {
      this.mergeInto(key, entry, theirs.base, theirs.baseRevision, theirs.base === undefined ? theirs.goneAt : theirs.baseRevision, theirs.marks);
    } else if (theirs.baseRevision !== entry.baseRevision) {
      this.mergeInto(key, theirs, entry.base, entry.baseRevision, entry.goneAt, entry.marks);
    }
    for (const [id, element] of theirs.removed) {
      if (!entry.removed.has(id)) {
        entry.removed.set(id, element);
      }
    }
    entry.unconfirmed = [...entry.unconfirmed, ...unconfirmed.filter((save) => save.baseRevision === entry.baseRevision)].slice(-PART_UNCONFIRMED_LIMIT);
    this.rejections.delete(key);
    // 3. This store's own unsaved changes.
    const own = entry.mine;
    if (!this.differs(entry) || (entry.mine === undefined && later.length > 0)) {
      entry.mine = theirs.mine;
    } else if (!deepEqual(theirs.mine, entry.base) && !deepEqual(theirs.mine, entry.mine)) {
      const at = new Date(this.bridge.clock.now()).toISOString();
      // A place with unsaved changes here and no time for them: listed, unless the backup is older than this store.
      const listed = Number.isNaN(stored) || stored >= this.openedAt;
      if (theirs.mine === undefined || entry.mine === undefined) {
        if (theirs.mine !== undefined && listed) {
          this.recordConflict({ key, kind: "removed-by-me", discarded: theirs.mine, paths: [], at });
        }
      } else {
        const merged = merge(entry.base === undefined ? {} : entry.base, entry.mine, theirs.mine, { prefer: "mine", followMoves: true });
        const paths = merged.conflicts.map((conflict) => conflict.path).filter((path) => !later.some((write) => overlaps(write.path, path)));
        entry.mine = merged.value;
        if (paths.length > 0 && listed) {
          this.recordConflict({ key, kind: "edited-both", discarded: theirs.mine, paths, at });
        }
      }
      for (const write of later) {
        const value = valueAt(theirs.mine, write.path);
        entry.mine = write.path.length === 0
          ? theirs.mine
          : withValueAt(entry.mine ?? {}, write.path, placesOrder(theirs.base, entry.mine, write.path) ? orderedAs(valueAt(entry.mine, write.path), value) : value);
      }
    }
    if (key === HEAD_CONFLICT) {
      // Likewise what this store changed in an element the backup removed later.
      const gone = new Map<string | number, RemovedElement>();
      noteRemoved(gone, entry.base, own, entry.mine);
      for (const [id, element] of gone) {
        if (!entry.removed.has(id)) {
          entry.removed.set(id, element);
        }
      }
    }
    for (const [text, write] of theirs.writes) {
      const known = entry.writes.get(text);
      if (known === undefined || known.at < write.at) {
        entry.writes.set(text, write);
      }
    }
  }

  /**
   * Lists the storage keys that start with a prefix.
   *
   * @param storage - the storage
   * @param prefix - the prefix
   * @returns the keys
   */
  private keysWith(storage: Storage, prefix: string): string[] {
    const keys: string[] = [];
    try {
      for (let index = 0; index < storage.length; index++) {
        const key = storage.key(index);
        if (key?.startsWith(prefix) === true) {
          keys.push(key);
        }
      }
    } catch {
      return [];
    }
    return keys;
  }

  /**
   * Returns the bridge's storage, or `null` when it has none or refuses access.
   *
   * @returns the storage
   */
  private storage(): Storage | null {
    try {
      return this.bridge.storage();
    } catch {
      return null;
    }
  }

  // -------------------------------------------------------------------------------------------------------------
  // One writing tab per person

  /**
   * Makes this store the person's reading tab of the document, or its writing tab again.
   *
   * @remarks
   * Of the tabs in which one person has a document open, one writes and the others only read, as the document's tab
   * coordination decides; `useDocumentParts` calls this whenever that decision changes.
   *
   * - **To reading.** Every edit is refused from the first moment (`readOnly` is `otherTab`), and no save starts. A
   *   save already on its way is waited for. Then every unsaved change goes into the backup and leaves this store, and
   *   the store takes a new id: the backups under the old one belong to a store that is gone by the usual rule (its
   *   Web Lock is let go, its instant removed), so the writing tab takes them over at once when it turns writer, or
   *   at its next heartbeat. What does not fit into the storage stays here, unsaved, until this store writes again.
   * - **To writing.** The store re-reads first, still refusing edits, so it builds on everything the previous writer
   *   saved and never takes the person's own saved value for someone else's; a re-read that fails is tried again
   *   with the pauses of a failed save until one succeeds. Then the store takes over the backups that were handed
   *   over and saves them.
   *
   * A reading store still follows the writer: `refresh` and the reads of wanted parts work as before. A store the
   * person just returned to (see {@link PartsStore.open}) is the writing one already; it goes on reading what was
   * stored meanwhile, which covers its unsaved changes too, and turns writing on its own.
   *
   * @param reading - `true` for a reading tab, `false` for the writing tab
   * @returns a promise that settles when the change is complete
   */
  async setReading(reading: boolean): Promise<void> {
    if (this.closed) {
      return;
    }
    if (reading) {
      if (this.tabRole === "reading") {
        return;
      }
      this.tabRole = "reading";
      this.cancelSave?.();
      this.cancelSave = null;
      this.cancelBackup?.();
      this.cancelBackup = null;
      this.firstChangeAt = null;
      this.notify();
      if (this.saving !== null) {
        // The answer may take long, and the page can end before it.
        this.writeBackups();
        await this.saving.catch(() => undefined);
        if (this.closed || this.tabRole !== "reading") {
          return;
        }
      }
      // Without a save on its way this happens at once, before the tab coordination tells the other tab to write.
      this.handOver();
      return;
    }
    if (this.mayStore()) {
      return;
    }
    this.tabRole = "catchingUp";
    this.notify();
    let pause: number = DOCUMENT_TIMING.retryFirstMs;
    while (!(await this.reread()) && this.readOnlyReason === null) {
      if (this.closed || this.tabRole !== "catchingUp") {
        return;
      }
      await new Promise<void>((done) => {
        this.bridge.clock.schedule(done, pause);
      });
      pause = Math.min(pause * 2, DOCUMENT_TIMING.retryMaxMs);
      if (this.closed || this.tabRole !== "catchingUp") {
        return;
      }
    }
    if (this.closed || this.tabRole !== "catchingUp") {
      return;
    }
    this.tabRole = "writing";
    this.takeWriterSeat();
    // What the other tab set aside waits for a decision where the person works now.
    this.takeDiscarded();
    this.notify();
    await this.heartbeat();
    this.tellReturned();
    if (!this.closed && this.tabRole === "writing" && this.cancelSave === null && this.saving === null) {
      if (this.sendableKeys().length > 0) {
        // Changes that stayed here while the store read, as they did not fit into the backup, are saved now.
        this.changed();
      } else if (this.state === "failed") {
        // A re-read that failed while the store read scheduled an attempt that found nothing to do then.
        this.scheduleSave(0);
      }
    }
  }

  /**
   * Reads what the others stored while this store was left, merges it with every unsaved change, and only then lets
   * the person edit again.
   *
   * @remarks
   * What the person left unsaved is saved meanwhile as ever, so it reaches the server even when no read succeeds.
   *
   * @returns a promise that settles once the store writes again, or ended, or was left and returned to once more
   */
  private async returnTo(): Promise<void> {
    const arrival = Symbol("arrival");
    this.arrival = arrival;
    this.tabRole = "returning";
    this.notify();
    const isOver = (): boolean => this.closed || this.tabRole !== "returning" || this.arrival !== arrival;
    let pause: number = DOCUMENT_TIMING.retryFirstMs;
    while (!(await this.reread(true))) {
      if (isOver() || (this.readOnlyReason !== null && this.readOnlyReason !== "role")) {
        return;
      }
      await new Promise<void>((done) => {
        this.bridge.clock.schedule(done, pause);
      });
      pause = Math.min(pause * 2, DOCUMENT_TIMING.retryMaxMs);
      if (isOver()) {
        return;
      }
    }
    if (isOver()) {
      return;
    }
    this.tabRole = "writing";
    this.takeDiscarded();
    this.notify();
    this.tellReturned();
    if (this.saving === null && this.sendableKeys().length > 0) {
      this.changed();
    }
  }

  /**
   * Hands every unsaved change over to the writing tab through the backup, and takes a new id.
   */
  private handOver(): void {
    const storage = this.storage();
    this.leaveWriterSeat();
    this.writeBackups();
    if (storage === null) {
      return;
    }
    for (const key of this.backedUp) {
      const entry = key === HEAD_CONFLICT ? this.head : this.entries.get(key);
      if (entry !== null && entry !== undefined) {
        entry.mine = entry.base;
        entry.unconfirmed = [];
        entry.removed.clear();
      }
    }
    // The order of this store's writes and its saves without an answer are in the backups now; the next writer's
    // writes are all later. A reading store takes what it reads as it is, so it never comes to a change of its own.
    for (const entry of [this.head, ...this.entries.values()]) {
      if (entry !== null && !this.isDirty(entry)) {
        entry.writes.clear();
        entry.unconfirmed = [];
      }
    }
    const old = this.tab;
    const release = this.releaseTab;
    this.releaseTab = null;
    this.backedUp.clear();
    this.tab = tabId();
    this.lastSign = null;
    this.holdTab();
    this.sign();
    try {
      storage.removeItem(partTabKey(this.username, this.documentId, old));
    } catch {
      // The old instant lapses on its own; the backups wait until then.
    }
    release?.();
    this.notify();
  }

  /**
   * Tells whether this store may save now, as the person's writing tab, and records it as the writer when it may.
   *
   * @remarks
   * The tab coordination decides which tab writes, but a tab the browser froze learns that it gave way only when it
   * runs again, and its timers may run before the message does. So the writing store is named in the storage the
   * person's tabs share, and a store that finds another live store named there saves nothing: it hands its unsaved
   * changes over to that store through the backup, as a store that turns reading does, and the writing store merges
   * them by the time the person wrote each place. A named store that is gone, by its Web Lock or its instant, counts
   * for nothing.
   *
   * @returns a promise of `true` when this store may save
   */
  private async holdsWriterSeat(): Promise<boolean> {
    const storage = this.storage();
    if (storage === null) {
      return true;
    }
    const key = `${PART_WRITER_KEY_PREFIX}:${this.username}:${this.documentId}`;
    let named: string | null;
    try {
      named = storage.getItem(key);
    } catch {
      return true;
    }
    if (named !== null && named !== this.tab && (await this.alive(storage, named))) {
      // Another tab writes since this one went silent: what is unsaved here goes to it, which orders it by the time
      // the person wrote it against what they typed there since.
      this.handOver();
      this.state = "idle";
      if (this.sendableKeys().length > 0) {
        this.scheduleSave(PART_TAB_HEARTBEAT_MS);
      }
      this.notify();
      return false;
    }
    if (named !== this.tab) {
      this.takeWriterSeat();
    }
    return true;
  }

  /**
   * Tells whether no other tab of the person wrote the document since this store last saved.
   *
   * @returns `true` while this store is the one named as the writer, or when there is no storage to name one in
   */
  private isNamedWriter(): boolean {
    try {
      const storage = this.storage();
      return storage === null || storage.getItem(`${PART_WRITER_KEY_PREFIX}:${this.username}:${this.documentId}`) === this.tab;
    } catch {
      return true;
    }
  }

  /**
   * Names this store as the person's writing tab of the document.
   */
  private takeWriterSeat(): void {
    try {
      this.storage()?.setItem(`${PART_WRITER_KEY_PREFIX}:${this.username}:${this.documentId}`, this.tab);
    } catch {
      // Without the name a frozen tab is held back by its document's tab coordination alone.
    }
  }

  /**
   * Removes this store's name as the person's writing tab, when it is named.
   */
  private leaveWriterSeat(): void {
    const key = `${PART_WRITER_KEY_PREFIX}:${this.username}:${this.documentId}`;
    try {
      const storage = this.storage();
      if (storage?.getItem(key) === this.tab) {
        storage.removeItem(key);
      }
    } catch {
      // A name left behind counts for nothing once this store is gone.
    }
  }

  /**
   * Tells whether the store with an id is alive: holds its Web Lock, or renewed its instant within the lease.
   *
   * @param storage - the storage
   * @param tab - the store's id
   * @returns a promise of `true` while it is alive
   */
  private async alive(storage: Storage, tab: string): Promise<boolean> {
    if (this.locks === null) {
      return !this.lapsed(storage, tab);
    }
    let free = false;
    try {
      await this.locks.request(partTabLock(this.username, this.documentId, tab), { ifAvailable: true }, (lock) => {
        free = lock !== null;
        return Promise.resolve();
      });
    } catch {
      return true;
    }
    return !free;
  }

  /**
   * Rebuilds the snapshot and tells the listeners.
   */
  private notify(): void {
    this.snapshot = this.build();
    for (const listener of [...this.listeners]) {
      listener();
    }
  }

  /**
   * Builds a snapshot of the current state.
   *
   * @returns the snapshot
   */
  private build(): PartsSnapshot<H, P> {
    const parts = new Map<string, P>();
    for (const [key, entry] of [...this.entries.entries()].sort(([left], [right]) => (left < right ? -1 : left > right ? 1 : 0))) {
      if (entry.mine !== undefined) {
        parts.set(key, entry.mine as P);
      }
    }
    const dirtyKeys = this.head === null && this.entries.size === 0 ? [] : this.dirtyKeys();
    return {
      status: this.status(dirtyKeys.length > 0),
      readOnly: this.readOnlyReason ?? (this.mayStore() ? null : "otherTab"),
      message: this.lastMessage,
      head: this.head?.mine as H | undefined,
      parts,
      loadedKeys: new Set(this.entries.keys()),
      dirtyKeys,
      backupFull: this.backupOverflow,
      restoredFromBackup: this.restored,
      conflicts: [...this.conflictList],
      rejected: new Map(this.rejections),
    };
  }

  /**
   * Derives the status.
   *
   * @param dirty - whether changes are unsaved
   * @returns the status
   */
  private status(dirty: boolean): PartsStatus {
    if (this.readOnlyReason !== null || !this.mayStore()) {
      return "readOnly";
    }
    if (this.tabRole === "returning") {
      return "loading";
    }
    switch (this.state) {
      case "loading":
        return "loading";
      case "saving":
        return "saving";
      case "failed":
        return "failed";
      default:
        if (this.rejections.size > 0) {
          return "rejected";
        }
        return dirty ? "pending" : "saved";
    }
  }
}

/**
 * Finds the half of a move that has to be taken back because its other half was: an element that a backup moved to a
 * place this store wrote later would otherwise be gone from both places.
 *
 * @param backup - the backup
 * @param writes - its writes
 * @param isOverruled - tells whether a later word stands at the place of a write
 * @returns the writes that took an element from its old place, for every element whose new place is overruled
 */
function leftBehind(backup: PartBackup, writes: readonly Write[], isOverruled: (write: Write) => boolean): Set<Write> {
  const before = elementPaths(backup.base);
  const arrivals = writes.filter((write) => valueAt(backup.base, write.path) === undefined && isOverruled(write));
  const left = new Set<string>();
  for (const [id, path] of arrivals.length === 0 ? [] : elementPaths(backup.mine)) {
    const old = before.get(id);
    if (old !== undefined && arrivals.some((write) => holds(write.path, path))) {
      left.add(JSON.stringify(old));
    }
  }
  return new Set(writes.filter((write) => left.has(JSON.stringify(write.path)) && valueAt(backup.mine, write.path) === undefined));
}

/** The length from which a text counts as holding more than one word; the cells of a grid chunk are never shorter. */
const OPAQUE_TEXT = 24;

/**
 * Tells whether a value holds several things a person did at once, such as the cells of a grid chunk in one text.
 *
 * @remarks
 * A later name replaces an earlier one, and nobody misses that. A later text of cells also drops strokes the person
 * made beside the new ones.
 *
 * @param value - the value
 * @returns whether overwriting it may lose more than the value the person meant to replace
 */
function isOpaque(value: unknown): boolean {
  return typeof value === "string" ? value.length >= OPAQUE_TEXT : typeof value === "object" && value !== null;
}

/** The problems of a read that waiting does not repair. */
const FINAL_PROBLEMS: ReadonlySet<ProblemResult["problem"]> = new Set(["gone", "data-version", "migration-failed", "module-missing", "rejected"]);

/** The path a refusal names the head of a document in parts by, in the document's whole form. */
const HEAD_PATH = "/head";

/** Marks a request that does not send the head. */
const NOT_SENT: unique symbol = Symbol("not sent");

/**
 * One save request and the local values it sends.
 */
interface SaveBatch {
  /** The request body. */
  readonly changes: PartChanges;
  /** The local content of each sent part when it was sent; `undefined` for a removal. */
  readonly sent: ReadonlyMap<string, unknown>;
  /**
   * The writes of each sent part when it was sent: a write the tab makes later at the same place takes its slot in the
   * entry, though the save still carries the earlier one.
   */
  readonly words: ReadonlyMap<string, readonly Write[]>;
  /**
   * The {@link Entry.goneAt} of each sent part when it was sent: a read since then that found no part again, at the
   * same revision 0 as before, moves it on.
   */
  readonly gone: ReadonlyMap<string, number>;
  /** The head when it was sent, or {@link NOT_SENT}. */
  readonly headSent: unknown;
}

/**
 * Measures the size of a value in a request as the server does.
 *
 * @param value - the value
 * @returns the length of its JSON text in UTF-8 bytes, 4 for `undefined`
 */
function sizeOf(value: unknown): number {
  const text = value === undefined ? undefined : JSON.stringify(value);
  return text === undefined ? 4 : UTF8.encode(text).length;
}

/**
 * Splits a refused request into smaller ones: halves of its parts, and the head on its own last.
 *
 * @param batch - the request
 * @returns the smaller requests, or `null` for a request of one part or of the head alone
 */
function split(batch: SaveBatch): SaveBatch[] | null {
  const parts = batch.changes.parts;
  const head = batch.changes.head;
  if (parts.length + (head === undefined ? 0 : 1) <= 1) {
    return null;
  }
  const pieces: SaveBatch[] = [];
  const part = (slice: readonly PartChange[]): SaveBatch => ({
    changes: { dataVersion: batch.changes.dataVersion, parts: slice },
    sent: new Map(slice.map((change) => [change.key, batch.sent.get(change.key)])),
    words: new Map(slice.flatMap((change) => {
      const carried = batch.words.get(change.key);
      return carried === undefined ? [] : [[change.key, carried] as const];
    })),
    gone: new Map(slice.flatMap((change) => {
      const at = batch.gone.get(change.key);
      return at === undefined ? [] : [[change.key, at] as const];
    })),
    headSent: NOT_SENT,
  });
  if (parts.length > 1) {
    const middle = Math.ceil(parts.length / 2);
    pieces.push(part(parts.slice(0, middle)), part(parts.slice(middle)));
  } else if (parts.length === 1) {
    pieces.push(part(parts));
  }
  if (head !== undefined) {
    pieces.push({ changes: { dataVersion: batch.changes.dataVersion, head, parts: [] }, sent: new Map(), words: new Map(), gone: new Map(), headSent: batch.headSent });
  }
  return pieces;
}
