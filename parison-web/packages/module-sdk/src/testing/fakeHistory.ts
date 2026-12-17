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
 * The fake server's content history: a journal written from its saves the way the real server writes one.
 *
 * @remarks
 * Internal to the SDK's test host. Every stored change of a document is diffed leaf by leaf with the same rules as
 * the server; a person's edits of one property within ten minutes join into one change, and restores and imports
 * never join. Tests add older or foreign changes with {@link FakeJournal.add}.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../contracts/document.ts";
import type { FakeHistorySeed } from "../contracts/testing.ts";
import type { UserReferenceView } from "../contracts/protocol.ts";
import { historyPath, isWithinPath, leafChanges, parseHistoryPath } from "../history/paths.ts";
import type { ContentChangeKind, ContentRevision, HistoryQuery, HistoryValue, LastChange } from "../history/types.ts";

/** How long a person's edits of one property join into one change: ten minutes, as on the server. */
export const COALESCE_MS = 10 * 60 * 1000;

/**
 * One stored change.
 */
interface StoredChange {
  /** The change's id. */
  readonly id: string;
  /** Its history path. */
  readonly path: string;
  /** Why the property changed. */
  readonly kind: ContentChangeKind;
  /** The document's version after the latest save it covers. */
  revision: number;
  /** The data version the values are in. */
  readonly dataVersion: number;
  /** When the latest save it covers happened, in milliseconds. */
  at: number;
  /** Who made it. */
  readonly user: UserReferenceView | null;
  /** The value before. */
  readonly before: HistoryValue;
  /** The value after. */
  after: HistoryValue;
}

/**
 * Turns one side of a leaf change into a history value.
 *
 * @param present - whether the leaf exists on this side
 * @param value - its value
 * @returns the history value, with a private copy of the value
 */
function sideOf(present: boolean, value: unknown): HistoryValue {
  return present ? { state: "present", value: structuredClone(value) } : { state: "absent" };
}

/**
 * The journal of every document on the fake server.
 */
export class FakeJournal {
  /** The changes per document, oldest first. */
  private readonly changes = new Map<string, StoredChange[]>();
  /** The next change number. */
  private next = 1;

  /**
   * Records a stored change of a document's content.
   *
   * @param documentId - the document
   * @param before - the content before the save; `undefined` for a new document
   * @param after - the content after it
   * @param context - the save's version, data version, time, person and kind
   */
  record(
    documentId: string,
    before: unknown,
    after: unknown,
    context: { readonly revision: number; readonly dataVersion: number; readonly at: number; readonly user: UserReferenceView | null; readonly kind: ContentChangeKind },
  ): void {
    const list = this.listOf(documentId);
    for (const change of leafChanges(before, after)) {
      const previous = this.latestAt(list, change.path);
      if (
        context.kind === "edit"
        && previous !== null
        && previous.kind === "edit"
        && previous.user !== null
        && context.user !== null
        && previous.user.username === context.user.username
        && previous.dataVersion === context.dataVersion
        && context.at - previous.at <= COALESCE_MS
      ) {
        previous.after = sideOf(change.hasAfter, change.after);
        previous.at = context.at;
        previous.revision = context.revision;
        // The joined change moves to the end, where the newest changes are.
        list.splice(list.indexOf(previous), 1);
        list.push(previous);
        continue;
      }
      list.push({
        id: this.nextId(),
        path: change.path,
        kind: context.kind,
        revision: context.revision,
        dataVersion: context.dataVersion,
        at: context.at,
        user: context.user,
        before: sideOf(change.hadBefore, change.before),
        after: sideOf(change.hasAfter, change.after),
      });
    }
  }

  /**
   * Adds a scripted change.
   *
   * @param documentId - the document
   * @param seed - the change
   * @param defaults - the time, version, data version and person the seed leaves out
   */
  add(documentId: string, seed: FakeHistorySeed, defaults: { readonly at: number; readonly revision: number; readonly dataVersion: number; readonly user: UserReferenceView }): void {
    const path = typeof seed.path === "string" ? seed.path : historyPath(seed.path);
    parseHistoryPath(path);
    const side = (key: "before" | "after"): HistoryValue => {
      if (seed.tooLarge === key) {
        return { state: "tooLarge", length: JSON.stringify(seed[key] ?? null).length };
      }
      return sideOf(Object.hasOwn(seed, key), seed[key]);
    };
    this.listOf(documentId).push({
      id: this.nextId(),
      path,
      kind: seed.kind ?? "edit",
      revision: seed.revision ?? defaults.revision,
      dataVersion: seed.dataVersion ?? defaults.dataVersion,
      at: seed.at ?? defaults.at,
      user: seed.by === undefined ? defaults.user : seed.by,
      before: side("before"),
      after: side("after"),
    });
    this.listOf(documentId).sort((left, right) => left.at - right.at || (left.id < right.id ? -1 : 1));
  }

  /**
   * Forgets a deleted document's changes.
   *
   * @param documentId - the document
   */
  remove(documentId: string): void {
    this.changes.delete(documentId);
  }

  /**
   * Reads a page of changes, newest first.
   *
   * @param documentId - the document
   * @param query - the path, cursor, page size, and the person and time span to keep
   * @param currentDataVersion - the document's data version, which decides what can be restored
   * @returns the page
   * @throws RangeError if the cursor names no change of the document
   */
  page(documentId: string, query: HistoryQuery, currentDataVersion: number): readonly ContentRevision[] {
    const since = query.since === undefined ? Number.NEGATIVE_INFINITY : Date.parse(query.since);
    const until = query.until === undefined ? Number.POSITIVE_INFINITY : Date.parse(query.until);
    const newest = [...this.listOf(documentId)]
      .reverse()
      .filter(
        (change) =>
          isWithinPath(change.path, query.path) &&
          (query.by === undefined || change.user?.username === query.by) &&
          (query.agent === undefined || change.user?.agent?.connectionId === query.agent) &&
          change.at > since &&
          change.at <= until,
      );
    let start = 0;
    if (query.before !== undefined) {
      const all = [...this.listOf(documentId)].reverse();
      const cursor = all.findIndex((change) => change.id === query.before);
      if (cursor < 0) {
        throw new RangeError(`The fake server has no change ${query.before} of ${documentId}.`);
      }
      const older = new Set(all.slice(cursor + 1).map((change) => change.id));
      start = newest.findIndex((change) => older.has(change.id));
      if (start < 0) {
        return [];
      }
    }
    return newest.slice(start, start + query.limit).map((change) => this.view(change, currentDataVersion));
  }

  /**
   * Returns the latest change per property under a path.
   *
   * @param documentId - the document
   * @param prefix - the history path
   * @returns the latest change by path
   */
  latest(documentId: string, prefix: string): ReadonlyMap<string, LastChange> {
    const result = new Map<string, LastChange>();
    for (const change of this.listOf(documentId)) {
      if (isWithinPath(change.path, prefix)) {
        result.set(change.path, { user: change.user === null ? null : { ...change.user }, at: new Date(change.at).toISOString() });
      }
    }
    return new Map([...result.entries()].sort(([left], [right]) => (left < right ? -1 : left > right ? 1 : 0)));
  }

  /**
   * Returns every change of a document, newest first.
   *
   * @param documentId - the document
   * @param currentDataVersion - the document's data version
   * @returns the changes
   */
  all(documentId: string, currentDataVersion: number): readonly ContentRevision[] {
    return [...this.listOf(documentId)].reverse().map((change) => this.view(change, currentDataVersion));
  }

  /**
   * Returns the change list of a document, creating it.
   *
   * @param documentId - the document
   * @returns the list, oldest first
   */
  private listOf(documentId: string): StoredChange[] {
    let list = this.changes.get(documentId);
    if (list === undefined) {
      list = [];
      this.changes.set(documentId, list);
    }
    return list;
  }

  /**
   * Returns the newest change of a path.
   *
   * @param list - the changes, oldest first
   * @param path - the path
   * @returns the change, or `null`
   */
  private latestAt(list: readonly StoredChange[], path: string): StoredChange | null {
    for (let index = list.length - 1; index >= 0; index--) {
      const change = list[index] as StoredChange;
      if (change.path === path) {
        return change;
      }
    }
    return null;
  }

  /**
   * Returns a fresh change id that sorts after every earlier one.
   *
   * @returns the id
   */
  private nextId(): string {
    return `change-${String(this.next++).padStart(6, "0")}`;
  }

  /**
   * Turns a stored change into what a read returns.
   *
   * @param change - the change
   * @param currentDataVersion - the document's data version
   * @returns the revision, with private copies of its values
   */
  private view(change: StoredChange, currentDataVersion: number): ContentRevision {
    const segments: JsonPath = parseHistoryPath(change.path);
    return {
      id: change.id,
      path: change.path,
      segments,
      kind: change.kind,
      revision: change.revision,
      dataVersion: change.dataVersion,
      at: new Date(change.at).toISOString(),
      // The agent stays on the revision, as the server names it, so a history filter by agent can offer it.
      user: change.user === null ? null : {
        username: change.user.username,
        displayName: change.user.displayName,
        ...(change.user.agent === undefined ? {} : { agent: change.user.agent }),
      },
      before: structuredClone(change.before),
      after: structuredClone(change.after),
      restorable: change.after.state !== "tooLarge" && change.before.state !== "tooLarge" && change.dataVersion === currentDataVersion,
    };
  }
}
