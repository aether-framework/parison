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
 * Which browser tab owns a document's unsaved changes, agreed with Web Locks where the browser has them and over the
 * document channel otherwise.
 *
 * @remarks
 * Internal to the SDK. One tab at a time owns a document per user; the others show it read-only. Messages name their
 * user, and a tab ignores the messages of another user.
 *
 * <h2>With Web Locks</h2>
 * The owner holds the exclusive lock `parison-document:<user>:<document>`. A tab that opens the document asks for the
 * lock without waiting: it owns the document at once in the meantime, since a tab that just opened it has no changes,
 * and gives way when the lock is taken. A read-only tab waits for the lock, so the browser hands it the document the
 * moment the owner closes, crashes or gives it up; no lease, no heartbeat and no hidden tab's throttled timer is
 * involved. `claimOwnership` sends a `claim`; the owner saves once, writes its backup, releases the lock and answers
 * with `release`, on which the claimant takes the lock. Without an answer within `leaseMs` the claimant steals the
 * lock; the old owner then gives the document up without saving and leaves its changes as a backup.
 *
 * <h2>Without Web Locks</h2>
 * - A tab that opens a document while it knows of no live lease owns it at once and announces itself with a
 *   `heartbeat`; a tab that knows of one opens it read-only and says `hello`. An owner answers both with a `heartbeat`;
 *   a newcomer that owns the document only since a moment and has no changes then gives way, unless it is the older
 *   tab of two that opened the document within `heartbeatMs` of each other.
 * - The owner renews its lease with a `heartbeat` every `heartbeatMs` for as long as it owns the document, whether or
 *   not it knows of another tab, and at once whenever its page turns hidden or visible. A tab whose announcement was
 *   lost therefore still hears of the owner, and the owner of it, with the next heartbeat.
 * - A visible read-only tab that heard no heartbeat for `leaseMs` says `hello` and takes the document over with a
 *   `claim` only if no answer comes within `heartbeatMs`. A hidden tab waits until it is visible: browsers throttle
 *   the timers of hidden tabs, so leases seem to lapse there, but they deliver messages at once, which the probe uses.
 * - `claimOwnership` sends a `claim`; the owner saves once, writes its backup, turns read-only and answers with
 *   `release`. Without an answer within `leaseMs`, the lease counts as lapsed; an owner that hears of the takeover
 *   while it is still giving the document up starts no further save and leaves its changes as a backup. Every
 *   takeover is announced with a `claim` that says so, which tells it from the claim of a further tab, and a tab that gives a document up counts the new owner's lease from that moment.
 * - Closing the document sends `release`; a tab that showed it read-only takes it over.
 *
 * Should two tabs both believe they own a document, because they opened it at the same moment or a message was lost,
 * a tab with unsaved changes or a claim keeps it over one without, and otherwise the tab that started first. A tab
 * that took the document over keeps it against an owner that has not claimed it since, such as a tab the browser froze
 * and woke: that one finds the takeover's claim among its messages and gives way.
 *
 * A claim says when it was sent: one that is older than the lease when it is heard, because the browser had frozen the
 * page, comes from a tab that stopped waiting, so nothing is saved on it any more.
 *
 * In both modes, after every save the owner sends `saved`, and the other tabs re-read; a tab that gives a document up
 * with unsaved changes saves them and writes its backup first, and the owner looks for that backup again when it hears
 * the `release`.
 *
 * @packageDocumentation
 */

import type { DocumentOwnership, HostChannel, HostClock, HostLocks } from "../../contracts/host.ts";
import { DOCUMENT_TIMING, type DocumentChannelMessage, type DocumentTiming } from "../../contracts/protocol.ts";

/**
 * What the tab coordination needs from a document store.
 */
export interface TabMember {
  /** The document. */
  readonly documentId: string;
  /** The login name of the user the store belongs to. */
  readonly username: string;
  /**
   * Tells whether the store has unsaved changes.
   *
   * @returns `true` while changes are unsaved
   */
  isDirty(): boolean;
  /**
   * Gives the document up to another tab: saves once and writes the backup of what could not be saved.
   *
   * @returns a promise that settles when the store is ready to turn read-only; it never rejects
   */
  yieldOwnership(): Promise<void>;
  /**
   * Learns that the ownership changed.
   *
   * @param ownership - the new ownership
   */
  ownershipChanged(ownership: DocumentOwnership): void;
  /**
   * Learns that the ownership this tab assumed on joining is confirmed.
   */
  ownershipConfirmed(): void;
  /**
   * Learns that the owning tab saved the document.
   */
  ownerSaved(): void;
  /**
   * Learns, while this tab owns the document, that another tab released it, possibly with a backup of what it could
   * not save.
   */
  peerReleased(): void;
}

/**
 * A store's seat in the tab coordination.
 */
export interface TabMembership {
  /**
   * Returns whether this tab owns the document now.
   *
   * @returns the ownership
   */
  ownership(): DocumentOwnership;
  /**
   * Tells whether the ownership is decided: always without Web Locks, and once the lock answered with them.
   *
   * @returns `true` when the ownership is decided
   */
  settled(): boolean;
  /**
   * Tells whether another tab took the document over while this one is still giving it up, because this tab did not
   * answer in time; from then on only the other tab may save.
   *
   * @returns `true` from the takeover until this tab turned read-only
   */
  overtaken(): boolean;
  /**
   * Takes the document over from the owning tab.
   *
   * @returns a promise that settles when this tab owns the document; it never rejects
   */
  claim(): Promise<void>;
  /**
   * Tells the other tabs that this tab saved the document, or that the person decided here about a backup one of them
   * left; does nothing unless this tab owns it.
   */
  announceSaved(): void;
  /**
   * Leaves the coordination, releasing the document when this tab owns it; calling it twice does nothing.
   */
  leave(): void;
}

/**
 * The live lease of a document as this tab last heard of it, without Web Locks.
 */
interface Lease {
  /** The owning tab. */
  readonly tab: string;
  /** When the lease was last renewed, on the store's clock. */
  readonly seen: number;
}

/**
 * The state of one joined document.
 */
interface Seat {
  /** The store. */
  readonly member: TabMember;
  /** The key of the document's lease and lock: the user and the document. */
  readonly key: string;
  /** Whether this tab owns the document. */
  ownership: DocumentOwnership;
  /** Whether the ownership is decided. */
  settled: boolean;
  /** When this tab became the owner. */
  ownedSince: number;
  /** Whether this tab became the owner by a claim rather than by opening the document first. */
  claimed: boolean;
  /** When this tab last sent a claim, or `null`. */
  claimSentAt: number | null;
  /** The tabs whose claim this tab heard, with the instant it heard the last one. */
  readonly claimsHeard: Map<string, number>;
  /** The tabs this tab kept the document against as silent owners, with the instant it first did. */
  readonly overruled: Map<string, number>;
  /** The tabs whose heartbeat this tab answered, with the instant of the answer. */
  readonly answered: Map<string, number>;
  /** Whether the store is busy giving the document up. */
  yielding: boolean;
  /** Whether another tab owns the document already while the store is busy giving it up. */
  overtaken: boolean;
  /** Cancels the next heartbeat, or `null`. */
  cancelHeartbeat: (() => void) | null;
  /** Cancels the next lapse check or probe, or `null`. */
  cancelLapse: (() => void) | null;
  /** The pending `claimOwnership`, or `null`. */
  pendingClaim: { readonly resolve: () => void; readonly cancel: () => void } | null;
  /** Releases the held lock, or `null` while this tab holds none. */
  releaseLock: (() => void) | null;
  /** Withdraws the waiting lock request, or `null`. */
  waitAbort: AbortController | null;
  /** Counts the lock requests, so that the answer to an outdated one is ignored. */
  lockGeneration: number;
  /** Whether the store left. */
  left: boolean;
}

/**
 * The message kinds of the document channel.
 */
const KINDS: ReadonlySet<string> = new Set(["claim", "release", "saved", "heartbeat", "hello"]);

/**
 * The number of tab ids created in this page, which orders the ids of registries created at the same instant.
 */
let tabSequence = 0;

/**
 * Creates a tab id that is unique per tab and page load and sorts in the order the tabs started.
 *
 * @remarks
 * The id starts with the instant and a sequence number, so comparing two ids as strings tells which tab is older;
 * the older tab keeps a document when two tabs opened it at the same moment.
 *
 * @param now - the current instant, in milliseconds since the epoch
 * @returns the id
 */
export function randomTabId(now: number): string {
  tabSequence++;
  const crypto = globalThis.crypto;
  const random =
    crypto !== undefined && typeof crypto.randomUUID === "function" ? crypto.randomUUID() : Math.random().toString(36).slice(2);
  const instant = Math.max(0, Math.floor(now)).toString(36).padStart(11, "0");
  return `${instant}-${tabSequence.toString(36).padStart(6, "0")}-${random}`;
}

/**
 * The tab coordination of one document store registry.
 */
export class DocumentTabs {
  /** This tab's id. */
  readonly tabId: string;
  /** The channel, or `null` when the browser has none. */
  private readonly channel: HostChannel | null;
  /** The store clock. */
  private readonly clock: HostClock;
  /** The timing. */
  private readonly timing: DocumentTiming;
  /** The Web Locks, or `null` when the browser has none; then leases over the channel decide. */
  private readonly locks: HostLocks | null;
  /** The leases this tab heard of, by user and document, open here or not. */
  private readonly leases = new Map<string, Lease>();
  /** The joined documents. */
  private readonly seats = new Map<string, Seat>();
  /** Whether the page is visible. */
  private visible = true;
  /** Stops listening on the channel. */
  private readonly unsubscribe: () => void;

  /**
   * Starts listening on the channel.
   *
   * @param channel - the channel, or `null`
   * @param clock - the store clock
   * @param tabId - this tab's id
   * @param timing - the heartbeat and lease timing
   * @param locks - the Web Locks, or `null`
   */
  constructor(
    channel: HostChannel | null,
    clock: HostClock,
    tabId: string = randomTabId(clock.now()),
    timing: DocumentTiming = DOCUMENT_TIMING,
    locks: HostLocks | null = null,
  ) {
    this.channel = channel;
    this.clock = clock;
    this.tabId = tabId;
    this.timing = timing;
    this.locks = locks;
    this.unsubscribe = channel === null ? () => undefined : channel.subscribe((message) => this.receive(message));
  }

  /**
   * Tells whether Web Locks decide the ownership.
   *
   * @returns `true` with Web Locks
   */
  get usesLocks(): boolean {
    return this.locks !== null;
  }

  /**
   * Joins a document: owns it, or shows it read-only when another tab owns it.
   *
   * @param member - the store
   * @returns the store's seat
   * @throws Error if the document is joined already
   */
  join(member: TabMember): TabMembership {
    const documentId = member.documentId;
    if (this.seats.has(documentId)) {
      throw new Error(`The document ${documentId} has a store in this tab already.`);
    }
    const key = seatKey(member.username, documentId);
    const lease = this.locks === null ? this.liveLease(key) : null;
    const seat: Seat = {
      member,
      key,
      ownership: lease === null ? "owner" : "otherTab",
      settled: this.locks === null,
      ownedSince: this.clock.now(),
      claimed: false,
      claimSentAt: null,
      claimsHeard: new Map(),
      overruled: new Map(),
      answered: new Map(),
      yielding: false,
      overtaken: false,
      cancelHeartbeat: null,
      cancelLapse: null,
      pendingClaim: null,
      releaseLock: null,
      waitAbort: null,
      lockGeneration: 0,
      left: false,
    };
    this.seats.set(documentId, seat);
    if (this.locks !== null) {
      this.requestLock(seat, "ifAvailable");
    } else {
      // Every joining tab announces itself, and an owner keeps announcing itself from then on: a tab that believes
      // it is alone may have a peer whose only message was lost, and nothing but the next heartbeat repairs that.
      this.post(seat.ownership === "owner" ? "heartbeat" : "hello", seat);
      if (seat.ownership === "otherTab") {
        this.scheduleLapse(seat);
      } else {
        this.startHeartbeat(seat);
      }
    }
    return {
      ownership: () => seat.ownership,
      settled: () => seat.settled,
      overtaken: () => seat.overtaken,
      claim: () => this.claim(seat),
      announceSaved: () => {
        if (!seat.left && seat.ownership === "owner") {
          this.post("saved", seat);
        }
      },
      leave: () => this.leave(seat),
    };
  }

  /**
   * Follows the page's visibility: an owner renews its lease at once, and a visible read-only tab checks the lease.
   *
   * @param visible - whether the page is visible now
   */
  setVisible(visible: boolean): void {
    this.visible = visible;
    if (this.locks !== null) {
      return;
    }
    for (const seat of this.seats.values()) {
      if (seat.ownership === "owner" && !seat.yielding) {
        this.post("heartbeat", seat);
      } else if (seat.ownership === "otherTab" && visible) {
        this.scheduleLapse(seat);
      }
    }
  }

  /**
   * Stops listening and leaves every document.
   */
  dispose(): void {
    for (const seat of [...this.seats.values()]) {
      this.leave(seat);
    }
    this.unsubscribe();
  }

  /**
   * Returns the live lease of another tab on a document.
   *
   * @param key - the user and the document
   * @returns the lease, or `null` when none is known or it lapsed
   */
  private liveLease(key: string): Lease | null {
    const lease = this.leases.get(key);
    if (lease === undefined || lease.tab === this.tabId || this.clock.now() - lease.seen >= this.timing.leaseMs) {
      return null;
    }
    return lease;
  }

  /**
   * Handles a message from another tab.
   *
   * @param raw - the message as received
   */
  private receive(raw: unknown): void {
    if (!isMessage(raw) || raw.tab === this.tabId) {
      return;
    }
    const key = seatKey(raw.user, raw.documentId);
    const found = this.seats.get(raw.documentId);
    const seat = found !== undefined && found.key === key ? found : undefined;
    if (this.locks !== null) {
      this.receiveWithLocks(raw, seat);
      return;
    }
    switch (raw.kind) {
      case "heartbeat":
        this.leases.set(key, { tab: raw.tab, seen: this.clock.now() });
        if (seat !== undefined) {
          this.heardHeartbeat(seat, raw.tab);
        }
        return;
      case "hello":
        if (seat !== undefined) {
          if (seat.ownership === "owner" && !seat.yielding) {
            this.post("heartbeat", seat);
            this.startHeartbeat(seat);
          }
        }
        return;
      case "claim":
        this.leases.set(key, { tab: raw.tab, seen: this.clock.now() });
        if (seat !== undefined) {
          seat.claimsHeard.set(raw.tab, this.clock.now());
          this.heardClaim(seat, raw);
        }
        return;
      case "release":
        if (this.leases.get(key)?.tab === raw.tab) {
          this.leases.delete(key);
        }
        if (seat !== undefined) {
          if (seat.ownership === "otherTab" && !seat.yielding) {
            this.takeOver(seat);
          } else {
            this.startHeartbeat(seat);
            seat.member.peerReleased();
          }
        }
        return;
      case "saved":
        if (seat !== undefined && seat.ownership === "otherTab") {
          seat.member.ownerSaved();
        }
        return;
    }
  }

  /**
   * Handles a message for a document while Web Locks decide the ownership.
   *
   * @param message - the message
   * @param seat - the document's seat, or `undefined` when it is not joined here
   */
  private receiveWithLocks(message: DocumentChannelMessage, seat: Seat | undefined): void {
    if (seat === undefined) {
      return;
    }
    switch (message.kind) {
      case "claim":
        if (seat.ownership === "owner" && seat.releaseLock !== null && !seat.yielding) {
          void this.yieldTo(seat, this.isTakenOver(message));
        }
        return;
      case "release":
        if (seat.ownership === "owner") {
          seat.member.peerReleased();
        } else if (seat.pendingClaim !== null) {
          // The owner gave way to this tab's claim; another waiting tab must not get the lock first.
          this.requestLock(seat, "steal");
        }
        return;
      case "saved":
        if (seat.ownership === "otherTab") {
          seat.member.ownerSaved();
        }
        return;
      default:
        return;
    }
  }

  /**
   * Handles a heartbeat for a joined document, without Web Locks.
   *
   * @param seat - the document's seat
   * @param tab - the sending tab
   */
  private heardHeartbeat(seat: Seat, tab: string): void {
    if (seat.ownership === "otherTab") {
      this.scheduleLapse(seat);
      return;
    }
    if (seat.yielding) {
      return;
    }
    const now = this.clock.now();
    const dirty = seat.member.isDirty();
    const fresh = !seat.claimed && !dirty && now - seat.ownedSince < this.timing.heartbeatMs;
    const answeredAt = seat.answered.get(tab);
    const insisted = answeredAt !== undefined && now - answeredAt < this.timing.leaseMs;
    let keep: boolean;
    if (fresh) {
      // Opened a moment ago with no changes: the older tab keeps the document.
      keep = this.tabId < tab;
    } else if (!insisted) {
      // An owner answers a newcomer's announcement.
      keep = true;
    } else if (seat.claimed && (seat.claimsHeard.get(tab) ?? -Infinity) < seat.ownedSince && now - (seat.overruled.get(tab) ?? now) < this.timing.leaseMs) {
      // The other tab insists without having claimed the document since this tab took it over: it is an owner that
      // was silent, such as a frozen tab that woke, and gives way once it reads the claim waiting for it. Should it
      // not within a lease, as when that claim was lost, the rule below decides.
      seat.overruled.set(tab, seat.overruled.get(tab) ?? now);
      keep = true;
    } else {
      // The other tab insists on owning the document too: changes and claims count first, then the older tab.
      keep = (seat.claimed || dirty) && this.tabId < tab;
    }
    if (keep) {
      seat.answered.set(tab, now);
      this.post("heartbeat", seat);
      this.startHeartbeat(seat);
    } else if (dirty) {
      void this.yieldTo(seat);
    } else {
      this.becomeOtherTab(seat);
    }
  }

  /**
   * Handles a claim for a joined document, without Web Locks.
   *
   * @param seat - the document's seat
   * @param claim - the claim
   */
  private heardClaim(seat: Seat, claim: DocumentChannelMessage): void {
    if (seat.ownership === "otherTab") {
      this.scheduleLapse(seat);
      return;
    }
    if (seat.yielding) {
      // The claimant may have stopped waiting and own the document now; one that only asks for it changes nothing.
      seat.overtaken ||= this.isTakenOver(claim);
      return;
    }
    const now = this.clock.now();
    if (seat.claimSentAt !== null && now - seat.claimSentAt < this.timing.heartbeatMs && this.tabId < claim.tab) {
      // Both tabs claimed at the same moment; the smaller id keeps the document.
      this.post("heartbeat", seat);
      return;
    }
    void this.yieldTo(seat, this.isTakenOver(claim));
  }

  /**
   * Tells whether the sender of a claim owns the document already: it says so, or it stopped waiting for an answer
   * before this tab heard it, as when the browser had frozen this tab.
   *
   * @param claim - the claim
   * @returns `true` when only the other tab may save from now on
   */
  private isTakenOver(claim: DocumentChannelMessage): boolean {
    return claim.taken === true || (typeof claim.at === "number" && this.clock.now() - claim.at >= this.timing.leaseMs);
  }

  /**
   * Gives a document up: lets the store save and back up, turns read-only and releases. Without Web Locks the document
   * comes back at once when the tab it was for is gone by then.
   *
   * @param seat - the document's seat
   * @param overtaken - whether another tab owns the document already
   * @returns a promise that settles when the document is released
   */
  private async yieldTo(seat: Seat, overtaken = false): Promise<void> {
    seat.yielding = true;
    seat.overtaken ||= overtaken;
    this.stopHeartbeat(seat);
    await seat.member.yieldOwnership();
    seat.yielding = false;
    seat.overtaken = false;
    if (seat.left) {
      return;
    }
    // The new owner's lease counts from now: it may have taken the document over while this tab was still saving.
    const lease = this.leases.get(seat.key);
    if (lease !== undefined) {
      this.leases.set(seat.key, { tab: lease.tab, seen: this.clock.now() });
    }
    this.becomeOtherTab(seat);
    if (this.locks === null && lease === undefined) {
      // Whoever took the document over closed it in the meantime.
      this.takeOver(seat);
      return;
    }
    this.post("release", seat);
  }

  /**
   * Shows a document read-only because another tab owns it.
   *
   * @param seat - the document's seat
   */
  private becomeOtherTab(seat: Seat): void {
    this.stopHeartbeat(seat);
    seat.ownership = "otherTab";
    seat.settled = true;
    seat.claimed = false;
    const release = seat.releaseLock;
    seat.releaseLock = null;
    release?.();
    if (this.locks !== null) {
      this.requestLock(seat, "wait");
    } else {
      this.scheduleLapse(seat);
    }
    seat.member.ownershipChanged("otherTab");
  }

  /**
   * Takes a document over after its owner released it, its lease lapsed, or this tab got its lock.
   *
   * @param seat - the document's seat
   */
  private takeOver(seat: Seat): void {
    if (seat.left || seat.ownership === "owner") {
      return;
    }
    seat.cancelLapse?.();
    seat.cancelLapse = null;
    seat.ownership = "owner";
    seat.settled = true;
    seat.claimed = true;
    seat.ownedSince = this.clock.now();
    if (this.locks === null) {
      this.leases.delete(seat.key);
      // Tell every other tab who owns the document now, also the one that may still be giving it up.
      seat.claimSentAt = this.clock.now();
      this.post("claim", seat, true);
      this.startHeartbeat(seat);
    }
    const pending = seat.pendingClaim;
    seat.pendingClaim = null;
    pending?.cancel();
    seat.member.ownershipChanged("owner");
    pending?.resolve();
  }

  /**
   * Claims a document for `claimOwnership`.
   *
   * @param seat - the document's seat
   * @returns a promise that settles when this tab owns the document
   */
  private claim(seat: Seat): Promise<void> {
    if (seat.left || seat.ownership === "owner") {
      return Promise.resolve();
    }
    if (seat.pendingClaim !== null) {
      const earlier = seat.pendingClaim;
      return new Promise((resolve) => {
        seat.pendingClaim = {
          resolve: () => {
            earlier.resolve();
            resolve();
          },
          cancel: earlier.cancel,
        };
      });
    }
    return new Promise((resolve) => {
      const timeout = (): void => {
        if (this.locks !== null) {
          // The owner did not answer in time: take the lock from it, and it gives the document up as if asked.
          this.requestLock(seat, "steal");
        } else {
          this.takeOver(seat);
        }
      };
      const cancel = this.clock.schedule(timeout, this.timing.leaseMs);
      seat.pendingClaim = { resolve, cancel };
      seat.claimSentAt = this.clock.now();
      this.post("claim", seat);
    });
  }

  /**
   * Leaves a document.
   *
   * @param seat - the document's seat
   */
  private leave(seat: Seat): void {
    if (seat.left) {
      return;
    }
    seat.left = true;
    this.stopHeartbeat(seat);
    seat.cancelLapse?.();
    seat.cancelLapse = null;
    const pending = seat.pendingClaim;
    seat.pendingClaim = null;
    pending?.cancel();
    pending?.resolve();
    seat.waitAbort?.abort();
    seat.waitAbort = null;
    const release = seat.releaseLock;
    seat.releaseLock = null;
    release?.();
    this.seats.delete(seat.member.documentId);
    if (seat.ownership === "owner") {
      this.post("release", seat);
    }
  }

  /**
   * Requests the document's lock.
   *
   * @remarks
   * `ifAvailable` decides a fresh seat: owner when the lock is free, read-only otherwise. `wait` queues a read-only
   * seat for the lock, which the browser grants when the owner lets go. `steal` takes it from the owner, whose
   * request then rejects, which makes that tab give the document up.
   *
   * @param seat - the document's seat
   * @param mode - how to request it
   */
  private requestLock(seat: Seat, mode: "ifAvailable" | "wait" | "steal"): void {
    const locks = this.locks;
    if (locks === null || seat.left) {
      return;
    }
    seat.waitAbort?.abort();
    seat.waitAbort = null;
    const generation = ++seat.lockGeneration;
    const controller = mode === "wait" ? new AbortController() : null;
    seat.waitAbort = controller;
    let granted = false;
    const options = mode === "wait" ? { signal: controller?.signal } : mode === "steal" ? { steal: true } : { ifAvailable: true };
    locks
      .request(`parison-document:${seat.key}`, options, (lock) => {
        if (lock === null) {
          this.lockRefused(seat, generation);
          return Promise.resolve();
        }
        granted = true;
        return new Promise<void>((release) => this.lockGranted(seat, generation, release));
      })
      .catch(() => {
        // Withdrawn while waiting, which needs nothing, or stolen while held.
        if (granted) {
          this.lockLost(seat, generation);
        }
      });
  }

  /**
   * Takes a granted lock: confirms a fresh seat's ownership, or takes the document over.
   *
   * @param seat - the document's seat
   * @param generation - the request's number
   * @param release - lets the lock go
   */
  private lockGranted(seat: Seat, generation: number, release: () => void): void {
    if (seat.left || generation !== seat.lockGeneration || seat.releaseLock !== null) {
      release();
      return;
    }
    seat.releaseLock = release;
    seat.waitAbort = null;
    if (!seat.settled) {
      seat.settled = true;
      seat.member.ownershipConfirmed();
      return;
    }
    this.takeOver(seat);
  }

  /**
   * Gives way after the lock turned out to be taken when the document was opened.
   *
   * @param seat - the document's seat
   * @param generation - the request's number
   */
  private lockRefused(seat: Seat, generation: number): void {
    if (seat.left || generation !== seat.lockGeneration || seat.ownership !== "owner") {
      return;
    }
    if (seat.member.isDirty()) {
      void this.yieldTo(seat);
    } else {
      this.becomeOtherTab(seat);
    }
  }

  /**
   * Gives the document up after another tab stole its lock.
   *
   * @param seat - the document's seat
   * @param generation - the request's number
   */
  private lockLost(seat: Seat, generation: number): void {
    if (seat.left || generation !== seat.lockGeneration) {
      return;
    }
    seat.releaseLock = null;
    if (seat.ownership !== "owner") {
      return;
    }
    if (seat.yielding) {
      seat.overtaken = true;
      return;
    }
    void this.yieldTo(seat, true);
  }

  /**
   * Starts renewing the lease, whether or not another tab is known to be there; never with Web Locks.
   *
   * @param seat - the document's seat
   */
  private startHeartbeat(seat: Seat): void {
    if (
      this.locks !== null ||
      seat.left ||
      seat.ownership !== "owner" ||
      seat.cancelHeartbeat !== null ||
      this.channel === null
    ) {
      return;
    }
    const beat = (): void => {
      seat.cancelHeartbeat = null;
      if (seat.left || seat.ownership !== "owner") {
        return;
      }
      this.post("heartbeat", seat);
      seat.cancelHeartbeat = this.clock.schedule(beat, this.timing.heartbeatMs);
    };
    seat.cancelHeartbeat = this.clock.schedule(beat, this.timing.heartbeatMs);
  }

  /**
   * Stops renewing the lease.
   *
   * @param seat - the document's seat
   */
  private stopHeartbeat(seat: Seat): void {
    seat.cancelHeartbeat?.();
    seat.cancelHeartbeat = null;
  }

  /**
   * Schedules the check whether the owner's lease lapsed, without Web Locks.
   *
   * @remarks
   * A lapsed lease is checked once more with a `hello` the owner answers at once if it is alive, and only while the
   * page is visible; a hidden tab checks again when it becomes visible.
   *
   * @param seat - the document's seat
   */
  private scheduleLapse(seat: Seat): void {
    seat.cancelLapse?.();
    seat.cancelLapse = null;
    if (this.locks !== null) {
      return;
    }
    const lease = this.leases.get(seat.key);
    const seen = lease?.seen ?? this.clock.now();
    const due = Math.max(0, seen + this.timing.leaseMs - this.clock.now());
    seat.cancelLapse = this.clock.schedule(() => {
      seat.cancelLapse = null;
      if (seat.left || seat.ownership === "owner") {
        return;
      }
      if (this.liveLease(seat.key) !== null) {
        this.scheduleLapse(seat);
        return;
      }
      if (!this.visible) {
        return;
      }
      // Ask before taking over: an owner in a throttled background tab answers messages at once.
      this.post("hello", seat);
      seat.cancelLapse = this.clock.schedule(() => {
        seat.cancelLapse = null;
        if (!seat.left && seat.ownership === "otherTab" && this.visible && this.liveLease(seat.key) === null) {
          this.takeOver(seat);
        }
      }, this.timing.heartbeatMs);
    }, due);
  }

  /**
   * Sends a message about a document.
   *
   * @param kind - the message kind
   * @param seat - the document's seat
   * @param taken - whether a claim says that this tab owns the document already
   */
  private post(kind: DocumentChannelMessage["kind"], seat: Seat, taken = false): void {
    if (this.channel === null) {
      return;
    }
    const message: DocumentChannelMessage = { v: 1, kind, documentId: seat.member.documentId, tab: this.tabId, user: seat.member.username, at: this.clock.now(), ...(taken ? { taken } : {}) };
    try {
      this.channel.postMessage(message);
    } catch {
      // A closed channel delivers nothing; the other tabs then rely on the lock or the lease running out.
    }
  }
}

/**
 * Returns the key of a document's lease and lock: the user and the document.
 *
 * @param username - the user's login name
 * @param documentId - the document
 * @returns the key
 */
function seatKey(username: string, documentId: string): string {
  return `${username}:${documentId}`;
}

/**
 * Tells whether a received value is a message of this protocol version.
 *
 * @param value - the received value
 * @returns `true` for a well-formed message with `v` 1
 */
function isMessage(value: unknown): value is DocumentChannelMessage {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    candidate["v"] === 1 &&
    typeof candidate["kind"] === "string" &&
    KINDS.has(candidate["kind"]) &&
    typeof candidate["documentId"] === "string" &&
    typeof candidate["tab"] === "string" &&
    typeof candidate["user"] === "string"
  );
}
