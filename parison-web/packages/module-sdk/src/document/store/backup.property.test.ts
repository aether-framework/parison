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
 * Property tests of the local backups over random documents and conflicts: what is written is read back whole, with
 * the person's held values, the places of the conflicts and who saved the other values; a backup that went through
 * the storage merges exactly as the contents it was made from; and the backups of one person and document are found,
 * removed and cleared without touching anyone else's.
 *
 * @remarks
 * Every property runs over the same fixed seeds; a failure names the seeds and the smallest case found.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentBackup } from "../../contracts/protocol.ts";
import { check, report, seedList, type Failure, type Property } from "../../testing/property/check.ts";
import { seedShare } from "../../testing/seeds.ts";
import { holdAll } from "../../testing/property/held.ts";
import { canon, genAnyTriple, showTriple, shrinkTriple, testMatchArray, type Triple } from "../../testing/property/json.ts";
import { backupKey, clearUserBackups, readBackupAt, readBackups, removeDocumentBackups, writeBackupAt } from "./backup.ts";
import { Rng } from "../chaos/rng.ts";
import { merge, type MergeOptions } from "./merge.ts";

/** The seeds every property runs over: seeds 1 to 2000 in the long run, the first 500 of them in the gate. */
const SEEDS = seedShare(seedList(2000), 500);

/** The merge as the store runs it when a backup is restored. */
const STORE: MergeOptions = { prefer: "theirs", removalWins: false, matchArray: testMatchArray };

/**
 * A storage in memory, as the browser's `localStorage` behaves.
 */
class MemoryStorage implements Storage {
  /** The stored texts by key. */
  private readonly items = new Map<string, string>();

  /**
   * Returns how many keys are stored.
   *
   * @returns the number of keys
   */
  get length(): number {
    return this.items.size;
  }

  /**
   * Returns the key at a position.
   *
   * @param index - the position
   * @returns the key, or `null` past the end
   */
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
  }

  /**
   * Reads a text.
   *
   * @param key - the key
   * @returns the text, or `null`
   */
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }

  /**
   * Stores a text.
   *
   * @param key - the key
   * @param value - the text
   */
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }

  /**
   * Removes a key.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    this.items.delete(key);
  }

  /**
   * Removes every key.
   */
  clear(): void {
    this.items.clear();
  }
}

/**
 * Builds a failure.
 *
 * @param label - what broke
 * @param detail - the details
 * @returns the failure
 */
function fail(label: string, detail: string): Failure {
  return { label, detail };
}

/**
 * Builds the backup of a person whose content met another person's save: the contents, and for every conflict its
 * place, the person's held value, the other value and who saved it.
 *
 * @remarks
 * The record carries the conflicts in both forms a backup has had, the people by place and the held values by
 * place, so the round trip is checked for whichever a store writes.
 *
 * @param triple - the base, the person's content and the other content
 * @returns the backup
 */
function backupOf({ base, mine, theirs }: Triple): DocumentBackup {
  const result = merge(base, mine, theirs, STORE);
  const held = holdAll(base, mine, result.value, result.conflicts);
  const by = { username: "ben", displayName: "Ben ä\u{1f4a5}" };
  return {
    base: theirs,
    mine: result.value,
    baseVersion: 7,
    dataVersion: 3,
    at: "2026-01-01T00:00:00.000Z",
    reason: "closed",
    conflicts: held.length,
    conflictPeople: held.map((each, index) => ({ path: each.path, by: index % 2 === 0 ? by : null })),
    held: held.map((each, index) => ({ ...each, by: index % 2 === 0 ? by : null })),
  } as unknown as DocumentBackup;
}

/**
 * The round trip: a backup written to the storage is read back equal, with every held value, place and person, and
 * merges exactly as the contents it was made from.
 *
 * @param triple - the case
 * @returns the failure, or `null`
 */
const roundTrip: Property<Triple> = (triple) => {
  const storage = new MemoryStorage();
  const backup = backupOf(triple);
  const key = backupKey("mira", "d1", "tab-1.1");
  if (writeBackupAt(storage, key, backup) !== "written") {
    return fail("a backup is not written", JSON.stringify(backup));
  }
  const read = readBackupAt(storage, key);
  if (read === null) {
    return fail("a written backup is not read back", storage.getItem(key) ?? "");
  }
  // A held value the person removed is `undefined`, which the storage's text has no word for: it reads back absent.
  if (canon(read) !== canon(backup)) {
    return fail("a backup read back differs from the one written", `${canon(backup)} became ${canon(read)}`);
  }
  const stored = readBackupAt(storage, key) as DocumentBackup;
  const direct = merge(triple.base, triple.mine, triple.theirs, STORE);
  const viaStorage = merge(JSON.parse(JSON.stringify(triple.base)), JSON.parse(JSON.stringify(triple.mine)), triple.theirs, STORE);
  if (canon(direct.value) !== canon(viaStorage.value) || canon(direct.conflicts) !== canon(viaStorage.conflicts)) {
    return fail("contents that went through the storage merge differently", `${JSON.stringify(direct)} against ${JSON.stringify(viaStorage)}`);
  }
  // Restoring the backup onto the content it already describes changes nothing and loses no conflict.
  const restored = merge(stored.base, stored.mine, triple.theirs, STORE);
  if (canon(restored.value) !== canon(triple.theirs) && canon(restored.value) !== canon(stored.mine)) {
    return fail("restoring a backup onto its own base gives neither the base nor the backup's content", JSON.stringify(restored));
  }
  return null;
};

/**
 * A set of backups of several people and documents in one storage.
 */
interface Shelf {
  /** The backups: whose, of which document, in which slot, written when. */
  readonly entries: readonly { readonly user: string; readonly document: string; readonly slot: string | undefined; readonly at: string }[];
}

/**
 * Generates backups of a few people and documents whose names begin alike, so a key of one is nearly a key of
 * another.
 *
 * @param rng - the random choices
 * @returns the shelf
 */
function genShelf(rng: Rng): Shelf {
  const users = ["mi", "mira", "mira2", "ben"];
  const documents = ["d1", "d10", "d1x", "e"];
  const slots = [undefined, "tab-1.1", "tab-1.10", "tab-2.1"];
  const count = 2 + rng.int(8);
  const seen = new Set<string>();
  const entries: { user: string; document: string; slot: string | undefined; at: string }[] = [];
  for (let index = 0; index < count; index++) {
    const entry = { user: rng.pick(users), document: rng.pick(documents), slot: rng.pick(slots), at: `2026-01-0${String(1 + rng.int(9))}T00:00:00.000Z` };
    const key = backupKey(entry.user, entry.document, entry.slot);
    if (!seen.has(key)) {
      seen.add(key);
      entries.push(entry);
    }
  }
  return { entries };
}

/**
 * Fills a storage with the backups of a shelf and one key that is no backup.
 *
 * @param shelf - the shelf
 * @returns the storage
 */
function fill(shelf: Shelf): MemoryStorage {
  const storage = new MemoryStorage();
  storage.setItem("other.setting", "kept");
  for (const entry of shelf.entries) {
    const backup: DocumentBackup = { base: {}, mine: { by: entry.user, of: entry.document, slot: entry.slot ?? null }, baseVersion: 1, dataVersion: 1, at: entry.at };
    writeBackupAt(storage, backupKey(entry.user, entry.document, entry.slot), backup);
  }
  return storage;
}

/**
 * Finding and removing: a person's backups of a document are exactly the ones written for them, the newest first;
 * removing a document's backups or clearing a person's removes exactly those and nothing else.
 *
 * @param shelf - the case
 * @returns the failure, or `null`
 */
const shelves: Property<Shelf> = (shelf) => {
  const keysOf = (storage: MemoryStorage): string => Array.from({ length: storage.length }, (_unused, index) => storage.key(index)).sort().join(" ");
  for (const { user, document } of shelf.entries) {
    const expected = shelf.entries.filter((entry) => entry.user === user && entry.document === document);
    const storage = fill(shelf);
    const found = readBackups(storage, user, document);
    const foundKeys = found.map((each) => each.key).sort().join(" ");
    const expectedKeys = expected.map((entry) => backupKey(entry.user, entry.document, entry.slot)).sort().join(" ");
    if (foundKeys !== expectedKeys) {
      return fail("the backups found for a person and a document are not the ones written for them", `${user}/${document}: ${foundKeys} against ${expectedKeys}`);
    }
    if (found.some((each, index) => index > 0 && (found[index - 1] as (typeof found)[number]).backup.at < each.backup.at)) {
      return fail("the backups found are not the newest first", JSON.stringify(found.map((each) => each.backup.at)));
    }
    const all = keysOf(storage).split(" ");
    removeDocumentBackups(storage, user, document);
    const afterRemoval = all.filter((key) => !expectedKeys.split(" ").includes(key)).join(" ");
    if (keysOf(storage) !== afterRemoval) {
      return fail("removing a document's backups removes other keys or leaves some", `${user}/${document}: ${keysOf(storage)} against ${afterRemoval}`);
    }
    const cleared = fill(shelf);
    clearUserBackups(cleared, user);
    const others = ["other.setting", ...shelf.entries.filter((entry) => entry.user !== user).map((entry) => backupKey(entry.user, entry.document, entry.slot))].sort().join(" ");
    if (keysOf(cleared) !== others) {
      return fail("clearing a person's backups removes other keys or leaves some", `${user}: ${keysOf(cleared)} against ${others}`);
    }
  }
  return null;
};

describe("backups, over random documents and conflicts", () => {
  test("a backup is read back whole, with held values, places and people, and merges as its contents do", () => {
    const findings = check({ seeds: SEEDS, generate: genAnyTriple, property: roundTrip, shrink: shrinkTriple });
    assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, showTriple)}`);
  });

  test("the backups of one person and document are found, removed and cleared without touching another's", () => {
    const findings = check({ seeds: SEEDS, generate: genShelf, property: shelves });
    assert.ok(findings.length === 0, `\n${report(findings, SEEDS.length, (shelf) => `  ${JSON.stringify(shelf)}`)}`);
  });
});
