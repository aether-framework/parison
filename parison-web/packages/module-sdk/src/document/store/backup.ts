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
 * The local backups of a document's unsaved changes, in the browser's storage, per user, document and slot.
 *
 * @remarks
 * Internal to the SDK. A slot names one tab and one stretch of time in which that tab owned the document; a store
 * writes only its own slot, so it never overwrites another tab's backup, nor one it offers to the user. Every backup
 * of a user for a document is found by its key prefix.
 *
 * Every access is guarded: a storage that throws on reading, as a browser with blocked site data does, behaves as an
 * empty one, and a stored value that is not a valid backup is ignored. Only writing reports a failure, because the
 * store tells the user once when the quota is used up.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../../contracts/document.ts";
import { BACKUP_KEY_PREFIX, type DocumentBackup } from "../../contracts/protocol.ts";
import { deepEqual, diff, samePath, valueAt } from "./diff.ts";

/**
 * How many characters the saves without an answer may take in a backup together, the newest aside.
 */
const SAVES_LIMIT = 500_000;

/**
 * A backup with the key it is stored under.
 */
export interface StoredBackup {
  /** The storage key. */
  readonly key: string;
  /** The backup. */
  readonly backup: DocumentBackup;
}

/**
 * How writing a backup went.
 *
 * @remarks
 * - `written`: stored, or there is no storage at all.
 * - `full`: the storage's quota is used up.
 * - `unavailable`: the storage refuses access, as with blocked site data; there is nothing to tell the user then.
 */
export type BackupWrite = "written" | "full" | "unavailable";

/**
 * Returns the storage key of a backup.
 *
 * @example
 * ```ts
 * backupKey("mira", "d1", "tab-1.2"); // "parison.backup.v1:mira:d1:tab-1.2"
 * backupKey("mira", "d1");            // "parison.backup.v1:mira:d1", the key of earlier versions
 * ```
 *
 * @param username - the user's login name
 * @param documentId - the document
 * @param slot - the slot, or nothing for the key without a slot
 * @returns the key
 */
export function backupKey(username: string, documentId: string, slot?: string): string {
  const key = `${BACKUP_KEY_PREFIX}:${username}:${documentId}`;
  return slot === undefined ? key : `${key}:${slot}`;
}

/**
 * Reads every valid backup of a user for a document, the newest first.
 *
 * @param storage - the storage, or `null`
 * @param username - the user's login name
 * @param documentId - the document
 * @returns the backups with their keys; empty when there is none or the storage cannot be read
 */
export function readBackups(storage: Storage | null, username: string, documentId: string): StoredBackup[] {
  const found: StoredBackup[] = [];
  for (const key of documentKeys(storage, username, documentId)) {
    const backup = readBackupAt(storage, key);
    if (backup !== null) {
      found.push({ key, backup });
    }
  }
  return found.sort((left, right) => right.backup.at.localeCompare(left.backup.at) || left.key.localeCompare(right.key));
}

/**
 * Reads the backup under one key.
 *
 * @param storage - the storage, or `null`
 * @param key - the key
 * @returns the backup, or `null` when there is none, it cannot be read, or it is not a valid backup
 */
export function readBackupAt(storage: Storage | null, key: string): DocumentBackup | null {
  if (storage === null) {
    return null;
  }
  let text: string | null;
  try {
    text = storage.getItem(key);
  } catch {
    return null;
  }
  if (text === null) {
    return null;
  }
  try {
    const value: unknown = JSON.parse(text);
    return isBackup(value) ? withReadableSaves(value) : null;
  } catch {
    return null;
  }
}

/**
 * Tells whether a parsed value has the shape of a backup.
 *
 * @param value - the parsed value
 * @returns `true` for an object with `base`, `mine`, integer versions, a string instant and a known reason or none
 */
function isBackup(value: unknown): value is DocumentBackup {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  const reason = candidate["reason"];
  return (
    Object.hasOwn(candidate, "base") &&
    Object.hasOwn(candidate, "mine") &&
    Number.isInteger(candidate["baseVersion"]) &&
    Number.isInteger(candidate["dataVersion"]) &&
    typeof candidate["at"] === "string" &&
    (reason === undefined || reason === "crash" || reason === "moduleUpdated" || reason === "otherTab" || reason === "closed")
  );
}

/**
 * Leaves out of a backup what is not a save in the place of its saves without an answer: the storage may hold anything.
 *
 * @param backup - the backup as it was read
 * @returns the backup with the saves that have an id and content of the document's shape, or without any when there are none
 */
function withReadableSaves(backup: DocumentBackup): DocumentBackup {
  const { unanswered, ...rest } = backup;
  const kind = (content: unknown): string => (Array.isArray(content) ? "array" : content === null ? "null" : typeof content);
  const isSave = (save: { readonly id?: unknown; readonly content?: unknown } | null): boolean =>
    typeof save?.id === "string" && (!Object.hasOwn(save, "content") || kind(save.content) === kind(backup.mine));
  const saves = Array.isArray(unanswered) ? unanswered.filter(isSave) : [];
  return saves.length === 0 ? rest : { ...rest, unanswered: saves };
}

/**
 * Keeps as many of the newest saves without an answer as a backup has room for, always the newest.
 *
 * @param saves - the saves, the oldest first
 * @returns the newest of them, the oldest first
 */
export function withinLimit(saves: NonNullable<DocumentBackup["unanswered"]>): NonNullable<DocumentBackup["unanswered"]> {
  if (saves.length < 2) {
    return saves;
  }
  let first = saves.length - 1;
  let size = JSON.stringify(saves[first])?.length ?? 0;
  while (first > 0) {
    size += JSON.stringify(saves[first - 1])?.length ?? 0;
    if (size > SAVES_LIMIT) {
      break;
    }
    first--;
  }
  return saves.slice(first);
}

/**
 * Writes a backup.
 *
 * @remarks
 * What people changed matters more than what is known of saves on their way: in a full storage those of other backups
 * give way first, the oldest first, then those of this one. The changes in any backup stay.
 *
 * @param storage - the storage, or `null`
 * @param key - the key, from {@link backupKey}
 * @param backup - the backup
 * @returns how it went
 */
export function writeBackupAt(storage: Storage | null, key: string, backup: DocumentBackup): BackupWrite {
  if (storage === null) {
    return "written";
  }
  let shorter = backup;
  let written = putBackup(storage, key, shorter);
  if (written === "full") {
    makeRoom(storage, () => (written = putBackup(storage, key, backup)) !== "full", key);
  }
  while (written === "full" && shorter.unanswered !== undefined) {
    shorter = withoutOldestSave(shorter);
    written = putBackup(storage, key, shorter);
  }
  return written;
}

/**
 * Makes room in a full storage for what people changed: the saves on their way that backups know of give way, those
 * of the oldest backup first, until a write fits. The changes in every backup stay.
 *
 * @remarks
 * Other tabs write and remove their backups at the same time, so each is read again right before it is written.
 *
 * @param storage - the storage
 * @param write - tries the write that found no room again, and returns whether it needs no more room
 * @param except - the key of a backup to leave alone, if any
 * @returns `true` once the write needs no more room, `false` when there is nothing left to give way
 */
export function makeRoom(storage: Storage, write: () => boolean, except?: string): boolean {
  const others = keysWhere(storage, (other) => other !== except && other.startsWith(`${BACKUP_KEY_PREFIX}:`))
    .map((other) => ({ key: other, backup: readBackupAt(storage, other) }))
    .filter((other): other is StoredBackup => other.backup?.unanswered !== undefined)
    .sort((left, right) => left.backup.at.localeCompare(right.backup.at));
  for (const { key } of others) {
    for (let now = readBackupAt(storage, key); now?.unanswered !== undefined; now = readBackupAt(storage, key)) {
      if (putBackup(storage, key, withoutOldestSave(now)) !== "written") {
        break;
      }
      if (write()) {
        return true;
      }
    }
  }
  return false;
}

/**
 * Leaves the oldest save without an answer out of a backup.
 *
 * @param backup - the backup
 * @returns the backup with one save less, without the field when none is left
 */
function withoutOldestSave(backup: DocumentBackup): DocumentBackup {
  const { unanswered = [], ...rest } = backup;
  return unanswered.length < 2 ? rest : { ...rest, unanswered: unanswered.slice(1) };
}

/**
 * Puts a backup into the storage as it is.
 *
 * @param storage - the storage
 * @param key - the key
 * @param backup - the backup
 * @returns how it went
 */
function putBackup(storage: Storage, key: string, backup: DocumentBackup): BackupWrite {
  let text: string;
  try {
    text = JSON.stringify(backup);
  } catch {
    // Content that does not serialize has nothing to back up; the store saves it or reports the save's failure.
    return "unavailable";
  }
  try {
    storage.setItem(key, text);
    return "written";
  } catch (error: unknown) {
    return isQuotaError(error) ? "full" : "unavailable";
  }
}

/**
 * Tells whether a storage error says that the quota is used up, in the forms the browsers report it.
 *
 * @param error - the error
 * @returns `true` for a quota error
 */
function isQuotaError(error: unknown): boolean {
  if (typeof error !== "object" || error === null) {
    return false;
  }
  const { name, code } = error as { readonly name?: unknown; readonly code?: unknown };
  return name === "QuotaExceededError" || name === "NS_ERROR_DOM_QUOTA_REACHED" || code === 22 || code === 1014;
}

/** What a backup says about the person's changes; when and why it was written does not count. */
export type BackedUpChanges = Pick<DocumentBackup, "base" | "mine" | "held">;

/**
 * Tells whether a decision about a backup also decides about other changes, because it held all of them.
 *
 * @remarks
 * A place counts as decided only where its value now is exactly the one that backup held for it, as a change, at a
 * conflict, or taken back while its save was on its way: once that save is stored after all, the place differs from the
 * saved content, though the backup showed it unchanged. A new element counts with its whole list, because where it
 * stands is no place of its own. Everything else is a change of its own, also when only someone else changed the list
 * around it: offering something twice costs the person a moment, passing over something they never saw costs them
 * their work.
 *
 * @param later - the changes
 * @param decided - the backup the person decided about
 * @returns `true` when every one of the changes was in that backup, with the same value
 */
export function coveredBy(later: BackedUpChanges, decided: BackedUpChanges & Pick<DocumentBackup, "unanswered">): boolean {
  const changes = diff(decided.base, decided.mine);
  const held = heldIn(decided);
  const same = (path: JsonPath): boolean => deepEqual(valueAt(decided.mine, path), valueAt(later.mine, path));
  const changed = (path: JsonPath): boolean => changes.some((change) => samePath(change, path));
  const takenBack = (path: JsonPath): boolean =>
    (decided.unanswered ?? []).some((save) => Object.hasOwn(save, "content") && deepEqual(valueAt(save.content, path), valueAt(later.base, path)));
  return (
    diff(later.base, later.mine).every((path) => {
      if (typeof path.at(-1) === "object" && valueAt(later.base, path) === undefined && !same(path.slice(0, -1))) {
        return false;
      }
      return (same(path) && (changed(path) || takenBack(path))) || held.some((conflict) => samePath(conflict.path, path) && deepEqual(conflict.mine, valueAt(later.mine, path)));
    }) &&
    heldIn(later).every(
      (conflict) =>
        (changed(conflict.path) && deepEqual(valueAt(decided.mine, conflict.path), conflict.mine)) ||
        held.some((other) => samePath(other.path, conflict.path) && deepEqual(other.mine, conflict.mine) && other.order === conflict.order),
    )
  );
}

/**
 * Returns the values that wait at conflicts in a backup; the storage may hold anything, so what is none is left out.
 *
 * @param changes - the backup
 * @returns the conflicts it holds
 */
function heldIn(changes: BackedUpChanges): NonNullable<DocumentBackup["held"]> {
  return (Array.isArray(changes.held) ? changes.held : []).filter((entry) => Array.isArray(entry?.path));
}

/**
 * Removes the backup under one key; does nothing when there is none or the storage refuses.
 *
 * @param storage - the storage, or `null`
 * @param key - the key
 */
export function removeBackupAt(storage: Storage | null, key: string): void {
  if (storage === null) {
    return;
  }
  try {
    storage.removeItem(key);
  } catch {
    // A storage that refuses access holds nothing this tab can remove.
  }
}

/**
 * Removes every backup of a user for a document, for a document that no longer exists.
 *
 * @param storage - the storage, or `null`
 * @param username - the user's login name
 * @param documentId - the document
 */
export function removeDocumentBackups(storage: Storage | null, username: string, documentId: string): void {
  for (const key of documentKeys(storage, username, documentId)) {
    removeBackupAt(storage, key);
  }
}

/**
 * Removes every backup of a user, and leaves everything else in the storage alone.
 *
 * @param storage - the storage, or `null`
 * @param username - the user's login name
 */
export function clearUserBackups(storage: Storage | null, username: string): void {
  const prefix = `${BACKUP_KEY_PREFIX}:${username}:`;
  for (const key of keysWhere(storage, (key) => key.startsWith(prefix))) {
    removeBackupAt(storage, key);
  }
}

/**
 * Lists the keys of every backup of a user for a document: the key without a slot and every slot's key.
 *
 * @param storage - the storage, or `null`
 * @param username - the user's login name
 * @param documentId - the document
 * @returns the keys
 */
function documentKeys(storage: Storage | null, username: string, documentId: string): string[] {
  const exact = backupKey(username, documentId);
  const slotted = `${exact}:`;
  return keysWhere(storage, (key) => key === exact || key.startsWith(slotted));
}

/**
 * Lists the storage keys that match a test.
 *
 * @param storage - the storage, or `null`
 * @param matches - the test
 * @returns the keys; empty when the storage refuses access
 */
function keysWhere(storage: Storage | null, matches: (key: string) => boolean): string[] {
  if (storage === null) {
    return [];
  }
  try {
    const keys: string[] = [];
    for (let index = 0; index < storage.length; index++) {
      const key = storage.key(index);
      if (key !== null && matches(key)) {
        keys.push(key);
      }
    }
    return keys;
  } catch {
    return [];
  }
}
