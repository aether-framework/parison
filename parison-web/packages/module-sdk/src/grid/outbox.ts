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
 * The outbox of a live model's grid operations in the browser's storage: every painted slice the server has not
 * acknowledged yet, so a page that goes away while offline leaves the person's painting to the next page of the person,
 * which sends it.
 *
 * @packageDocumentation
 */

import type { HostClock, HostLocks } from "../contracts/host.ts";
import type { LiveJson } from "../contracts/live.ts";
import { makeRoom } from "../document/store/backup.ts";

/**
 * The prefix of the storage keys of the operations a page has not seen acknowledged:
 * `parison.live.outbox.v1:<username>:<documentId>:<page>:<number>`.
 */
export const OUTBOX_KEY_PREFIX = "parison.live.outbox.v1";

/**
 * The prefix of the storage key under which a page renews the instant it was last alive, where the browser has no Web
 * Locks: `parison.live.page.v1:<username>:<documentId>:<page>`. It is also the name of the page's Web Lock.
 */
export const OUTBOX_PAGE_PREFIX = "parison.live.page.v1";

/** How often a page with stored operations renews its instant where the browser has no Web Locks, in milliseconds. */
export const OUTBOX_HEARTBEAT_MS = 10_000;

/** How old a page's instant must be before the page counts as gone, where the browser has no Web Locks. */
export const OUTBOX_LEASE_MS = 45_000;

/** An operation as the outbox keeps it. */
export interface OutboxOp {
  /** The operation's id, which it keeps on every resend; absent where an older version stored it. */
  readonly id?: string;
  /** The operation's kind, such as `grid.set`. */
  readonly kind: string;
  /** Its payload. */
  readonly data: LiveJson;
  /** When the person made it, by the page's clock, if known. */
  readonly made?: number;
  /** For an undo or a redo not sent yet, the id of the stroke it takes back and waits for; the next page waits too. */
  readonly reverts?: string;
  /** For an edit of an object, the object as the person saw it before, so the next page can offer what is refused. */
  readonly before?: Readonly<Record<string, LiveJson>>;
}

/** An operation as it is stored. */
interface StoredOp extends OutboxOp {
  /** Its place in the order the page sent operations in. */
  readonly order: number;
}

/**
 * What the outbox needs from its surroundings.
 */
export interface OutboxOptions {
  /** Returns the browser's storage, or `null` without one. */
  readonly storage: () => Storage | null;
  /** The tabs' locks, or `null` where the browser has none. */
  readonly locks: HostLocks | null;
  /** The clock of the heartbeat. */
  readonly clock: HostClock;
  /** The signed-in person's username. */
  readonly username: string;
  /** The document. */
  readonly documentId: string;
}

/** What {@link LiveOutbox.takeOrphans} hands over. */
export interface Orphans {
  /** The operations of the pages that are gone, oldest first. */
  readonly ops: readonly OutboxOp[];
  /**
   * Whether another page left operations but does not count as gone yet, where there are no locks: ask again after
   * {@link OUTBOX_LEASE_MS}.
   */
  readonly later: boolean;
}

/**
 * Creates a page id: 16 hexadecimal digits.
 *
 * @returns the id
 */
function pageId(): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  return [...bytes].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * Tells whether a parsed value is a stored operation.
 *
 * @param value - the value
 * @returns `true` when it has a kind, a payload and an order
 */
function isStoredOp(value: unknown): value is StoredOp {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const record = value as Readonly<Record<string, unknown>>;
  return typeof record.kind === "string" && "data" in record && typeof record.order === "number";
}

/**
 * The outbox of one page's live model for one document.
 *
 * @remarks
 * - Each operation is its own storage entry, written when it is sent and removed once the server answered it, so a
 *   long time of painting offline costs one write per slice, never a rewrite of all of them.
 * - The page holds a Web Lock named after it for as long as it is open; the browser releases it the moment the page
 *   closes, reloads or crashes. Where the browser has no locks, a page with stored operations renews an instant every
 *   {@link OUTBOX_HEARTBEAT_MS} instead, and counts as gone once it is {@link OUTBOX_LEASE_MS} old; only then, and only
 *   while it has stored operations, does the outbox keep a timer.
 * - {@link LiveOutbox.takeOrphans} hands over, in the order they were sent, the operations of every page of the person
 *   and document that is gone, and removes them from the storage. With locks the hand-over runs while holding the gone
 *   page's lock, so two pages never take the same operations.
 * - A storage that is full or refuses writes keeps the operations in the page only; {@link LiveOutbox.put} says so.
 */
export class LiveOutbox {
  /** What the outbox needs. */
  private readonly options: OutboxOptions;
  /** This page's id. */
  private readonly page: string;
  /** The prefix of every entry of this person and document. */
  private readonly prefix: string;
  /** The prefix of every page instant, and of every page lock, of this person and document. */
  private readonly pages: string;
  /** The order of the next operation. */
  private next = 0;
  /** Releases this page's lock, or `null` without one. */
  private release: (() => void) | null = null;
  /** Cancels the next heartbeat, or `null` while none is due. */
  private heartbeat: (() => void) | null = null;
  /** The storage keys of this page's operations still stored. */
  private readonly own = new Set<string>();
  /** Whether the outbox was closed. */
  private closed = false;

  /**
   * Creates the outbox and takes this page's lock where there are locks.
   *
   * @param options - what the outbox needs
   */
  constructor(options: OutboxOptions) {
    this.options = options;
    this.page = pageId();
    this.prefix = `${OUTBOX_KEY_PREFIX}:${options.username}:${options.documentId}:`;
    this.pages = `${OUTBOX_PAGE_PREFIX}:${options.username}:${options.documentId}:`;
    // The order counts on from the clock, so a later page's operations never sort before an earlier page's.
    this.next = Math.max(0, Math.floor(options.clock.now())) * 1000;
    if (options.locks !== null) {
      let held: () => void = () => undefined;
      const until = new Promise<void>((resolve) => {
        held = resolve;
      });
      this.release = held;
      options.locks.request(`${this.pages}${this.page}`, {}, () => until).catch(() => undefined);
    }
  }

  /**
   * Stores an operation; after {@link LiveOutbox.close} as well, for the next page.
   *
   * @param op - the operation
   * @returns its storage key, or `null` when the storage could not keep it
   */
  put(op: OutboxOp): string | null {
    const storage = this.storage();
    if (storage === null) {
      return null;
    }
    const key = `${this.prefix}${this.page}:${String(this.next)}`;
    const stored: StoredOp = { ...op, order: this.next };
    this.next += 1;
    const write = (): boolean => {
      try {
        storage.setItem(key, JSON.stringify(stored));
        return true;
      } catch {
        return false;
      }
    };
    if (!write() && !makeRoom(storage, write)) {
      return null;
    }
    this.own.add(key);
    if (this.options.locks === null && this.heartbeat === null && !this.closed) {
      this.beat();
    }
    return key;
  }

  /**
   * Removes an operation the server answered.
   *
   * @param key - its storage key, from {@link LiveOutbox.put}
   */
  remove(key: string): void {
    try {
      this.storage()?.removeItem(key);
    } catch {
      // An entry left behind is sent again by a next page, which the server knows by its id.
    }
    this.own.delete(key);
    if (this.own.size === 0 && this.heartbeat !== null) {
      this.heartbeat();
      this.heartbeat = null;
      this.forgetInstant();
    }
  }

  /**
   * Hands over the operations of the pages of this person and document that are gone, oldest first, and removes them
   * from the storage.
   *
   * @returns a promise of the operations, and whether to ask again later
   */
  async takeOrphans(): Promise<Orphans> {
    const storage = this.storage();
    if (storage === null || this.closed) {
      return { ops: [], later: false };
    }
    const others = new Set<string>();
    for (const key of this.keysWith(storage, this.prefix)) {
      const page = key.slice(this.prefix.length).split(":")[0] ?? "";
      if (page !== "" && page !== this.page) {
        others.add(page);
      }
    }
    const taken: StoredOp[] = [];
    let later = false;
    for (const page of [...others].sort()) {
      const locks = this.options.locks;
      if (locks === null) {
        if (this.lapsed(storage, page)) {
          taken.push(...this.takePage(storage, page));
        } else {
          later = true;
        }
        continue;
      }
      try {
        await locks.request(`${this.pages}${page}`, { ifAvailable: true }, (lock) => {
          if (lock !== null) {
            taken.push(...this.takePage(storage, page));
          }
          return Promise.resolve();
        });
      } catch {
        // A lock that cannot be asked for says nothing; the page's operations wait for the next page.
      }
    }
    const ops = taken.sort((left, right) => left.order - right.order).map((op): OutboxOp => ({ ...(typeof op.id === "string" ? { id: op.id } : {}), kind: op.kind, data: op.data, ...(typeof op.made === "number" ? { made: op.made } : {}), ...(typeof op.reverts === "string" ? { reverts: op.reverts } : {}), ...(typeof op.before === "object" && op.before !== null ? { before: op.before } : {}) }));
    return { ops, later };
  }

  /**
   * Releases this page's lock and stops the heartbeat; the operations stay stored for the next page.
   */
  close(): void {
    if (this.closed) {
      return;
    }
    this.closed = true;
    this.heartbeat?.();
    this.heartbeat = null;
    this.release?.();
    this.release = null;
    this.forgetInstant();
  }

  /**
   * Removes this page's instant, so its operations count as left at once.
   */
  private forgetInstant(): void {
    try {
      this.storage()?.removeItem(`${this.pages}${this.page}`);
    } catch {
      // An instant left behind lapses on its own.
    }
  }

  /**
   * Renews this page's instant and schedules the next heartbeat; only where there are no locks, while the page has
   * stored operations.
   */
  private beat(): void {
    if (this.closed) {
      return;
    }
    try {
      this.storage()?.setItem(`${this.pages}${this.page}`, String(this.options.clock.now()));
    } catch {
      // Without the instant the page may seem gone to another page, which then sends its operations as well: the
      // server knows them by their ids.
    }
    this.heartbeat = this.options.clock.schedule(() => this.beat(), OUTBOX_HEARTBEAT_MS);
  }

  /**
   * Tells whether a page without locks is gone.
   *
   * @param storage - the storage
   * @param page - the page's id
   * @returns `true` when it left no instant, or one older than {@link OUTBOX_LEASE_MS}
   */
  private lapsed(storage: Storage, page: string): boolean {
    let seen: number;
    try {
      seen = Number(storage.getItem(`${this.pages}${page}`) ?? "NaN");
    } catch {
      return false;
    }
    return Number.isNaN(seen) || this.options.clock.now() - seen >= OUTBOX_LEASE_MS;
  }

  /**
   * Takes the operations of one gone page out of the storage.
   *
   * @param storage - the storage
   * @param page - the page's id
   * @returns its operations, unsorted
   */
  private takePage(storage: Storage, page: string): StoredOp[] {
    const taken: StoredOp[] = [];
    for (const key of this.keysWith(storage, `${this.prefix}${page}:`)) {
      try {
        const parsed: unknown = JSON.parse(storage.getItem(key) ?? "null");
        if (isStoredOp(parsed)) {
          taken.push(parsed);
        }
        storage.removeItem(key);
      } catch {
        // An entry that cannot be read is left; it is no operation this model could send.
      }
    }
    try {
      storage.removeItem(`${this.pages}${page}`);
    } catch {
      // An instant left behind lapses on its own.
    }
    return taken;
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
        if (key !== null && key.startsWith(prefix)) {
          keys.push(key);
        }
      }
    } catch {
      // A storage that cannot be listed hands nothing over.
    }
    return keys;
  }

  /**
   * Returns the storage.
   *
   * @returns the storage, or `null` when there is none or it cannot be reached
   */
  private storage(): Storage | null {
    try {
      return this.options.storage();
    } catch {
      return null;
    }
  }
}
