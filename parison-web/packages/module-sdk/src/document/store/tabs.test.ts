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
 * Tests of the tab coordination over the document channel: announcing, answering, releasing, claiming, a lapsed
 * lease and messages of another protocol version.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { DocumentOwnership, HostChannel } from "../../contracts/host.ts";
import { DOCUMENT_CHANNEL, DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { DocumentTabs, randomTabId, type TabMember } from "./tabs.ts";

/**
 * A member that records what the coordination tells it.
 */
class Member implements TabMember {
  readonly changes: DocumentOwnership[] = [];
  yields = 0;
  saved = 0;
  confirmed = 0;
  released = 0;
  dirty = false;
  /** Holds `yieldOwnership` until the test lets it go, as a slow save would; `null` yields at once. */
  yieldGate: Promise<void> | null = null;
  readonly documentId: string;
  readonly username: string;

  constructor(documentId: string, username = "mira") {
    this.documentId = documentId;
    this.username = username;
  }

  isDirty(): boolean {
    return this.dirty;
  }

  async yieldOwnership(): Promise<void> {
    this.yields++;
    if (this.yieldGate !== null) {
      await this.yieldGate;
    }
    this.dirty = false;
  }

  ownershipConfirmed(): void {
    this.confirmed++;
  }

  peerReleased(): void {
    this.released++;
  }

  ownershipChanged(ownership: DocumentOwnership): void {
    this.changes.push(ownership);
  }

  ownerSaved(): void {
    this.saved++;
  }
}

/**
 * Creates two tabs on one channel.
 *
 * @returns the clock and the coordinations of the first and the second tab
 */
function twoTabs() {
  const first = createFakeHost();
  const second = createFakeHost({ peer: first });
  const clock = first.clock;
  const a = new DocumentTabs(fakeHostBridge(first).channel(DOCUMENT_CHANNEL), clock, "a");
  const b = new DocumentTabs(fakeHostBridge(second).channel(DOCUMENT_CHANNEL), clock, "b");
  return { clock, a, b, channel: requireChannel(fakeHostBridge(first).channel(DOCUMENT_CHANNEL)) };
}

/**
 * Creates two tabs on one channel that share Web Locks.
 *
 * @param options - what the first tab's host should lose
 * @returns the clock and the coordinations of the first and the second tab
 */
function twoLockedTabs(options: { readonly loseMessage?: (message: unknown) => boolean } = {}) {
  const first = createFakeHost(options);
  const second = createFakeHost({ peer: first });
  const clock = first.clock;
  const locks = fakeHostBridge(first).locks?.() ?? null;
  assert.ok(locks !== null);
  const a = new DocumentTabs(fakeHostBridge(first).channel(DOCUMENT_CHANNEL), clock, "a", DOCUMENT_TIMING, locks);
  const b = new DocumentTabs(fakeHostBridge(second).channel(DOCUMENT_CHANNEL), clock, "b", DOCUMENT_TIMING, locks);
  return { clock, a, b };
}

describe("DocumentTabs", () => {
  test("owns a document at once without a channel", () => {
    const host = createFakeHost();
    const tabs = new DocumentTabs(null, host.clock);
    assert.equal(tabs.join(new Member("d1")).ownership(), "owner");
    assert.equal(host.clock.pending(), 0);
  });

  test("a tab that is alone schedules its next heartbeat and nothing else", async () => {
    // A lone owner cannot know that it is alone: a newcomer's only message may have been lost, so it keeps renewing.
    const { clock, a } = twoTabs();
    a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.leaseMs * 3);
    assert.equal(clock.pending(), 1);
  });

  test("makes a newcomer read-only while another tab owns the document", async () => {
    const { clock, a, b } = twoTabs();
    const owner = a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const newcomer = new Member("d1");
    const seat = b.join(newcomer);
    await clock.advance(0);
    assert.equal(owner.ownership(), "owner");
    assert.equal(seat.ownership(), "otherTab");
    assert.deepEqual(newcomer.changes, []);
  });

  test("keeps the older tab the owner when both opened at the same moment", async () => {
    const { clock, a, b } = twoTabs();
    const older = a.join(new Member("d1"));
    const younger = b.join(new Member("d1"));
    await clock.advance(0);
    assert.equal(older.ownership(), "owner");
    assert.equal(younger.ownership(), "otherTab");
  });

  test("keeps a lease alive with heartbeats once a second tab is there", async () => {
    const { clock, a, b } = twoTabs();
    a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const seat = b.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.leaseMs * 4);
    assert.equal(seat.ownership(), "otherTab");
  });

  test("hands the document to the read-only tab when the owner leaves", async () => {
    const { clock, a, b } = twoTabs();
    const owner = a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const member = new Member("d1");
    const seat = b.join(member);
    await clock.advance(0);
    owner.leave();
    await clock.advance(0);
    assert.equal(seat.ownership(), "owner");
    assert.deepEqual(member.changes, ["owner"]);
  });

  test("takes the document over when the owner stops renewing its lease", async () => {
    const { clock, a, b } = twoTabs();
    a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const member = new Member("d1");
    const seat = b.join(member);
    await clock.advance(DOCUMENT_TIMING.leaseMs);
    assert.equal(seat.ownership(), "otherTab");
    // The owner crashes: its channel goes silent without a release.
    (a as unknown as { channel: { close(): void } }).channel.close();
    await clock.advance(DOCUMENT_TIMING.leaseMs - 1);
    assert.equal(seat.ownership(), "otherTab");
    await clock.advance(DOCUMENT_TIMING.heartbeatMs + 1);
    assert.equal(seat.ownership(), "owner");
    assert.deepEqual(member.changes, ["owner"]);
  });

  test("claims a document: the owner yields, releases, and the claimant owns it", async () => {
    const { clock, a, b } = twoTabs();
    const ownerMember = new Member("d1");
    const owner = a.join(ownerMember);
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const claimant = new Member("d1");
    const seat = b.join(claimant);
    await clock.advance(0);
    ownerMember.dirty = true;
    let claimed = false;
    void seat.claim().then(() => {
      claimed = true;
    });
    await clock.advance(0);
    assert.equal(claimed, true);
    assert.equal(ownerMember.yields, 1);
    assert.equal(owner.ownership(), "otherTab");
    assert.equal(seat.ownership(), "owner");
  });

  test("owns the document after a claim nobody answers within the lease", async () => {
    const { clock, a, b } = twoTabs();
    a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const seat = b.join(new Member("d1"));
    await clock.advance(0);
    (a as unknown as { unsubscribe(): void }).unsubscribe();
    let claimed = false;
    void seat.claim().then(() => {
      claimed = true;
    });
    await clock.advance(DOCUMENT_TIMING.leaseMs - 1);
    assert.equal(claimed, false);
    await clock.advance(1);
    assert.equal(claimed, true);
    assert.equal(seat.ownership(), "owner");
  });

  test("tells the read-only tab when the owner saved", async () => {
    const { clock, a, b } = twoTabs();
    const owner = a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const reader = new Member("d1");
    b.join(reader);
    await clock.advance(0);
    owner.announceSaved();
    await clock.advance(0);
    assert.equal(reader.saved, 1);
  });

  test("ignores messages of another version and malformed ones", async () => {
    const { clock, b, channel } = twoTabs();
    channel.postMessage({ v: 2, kind: "heartbeat", documentId: "d1", tab: "z", user: "mira" });
    channel.postMessage({ v: 1, kind: "takeover", documentId: "d1", tab: "z", user: "mira" });
    channel.postMessage({ v: 1, kind: "heartbeat", documentId: "d1", tab: "z" });
    channel.postMessage("hello");
    await clock.advance(0);
    assert.equal(b.join(new Member("d1")).ownership(), "owner");
  });

  test("refuses to join a document twice", () => {
    const host = createFakeHost();
    const tabs = new DocumentTabs(null, host.clock);
    tabs.join(new Member("d1"));
    assert.throws(() => tabs.join(new Member("d1")), /has a store in this tab already/);
  });

  test("creates ids that sort by start", () => {
    const earlier = randomTabId(1_000);
    const later = randomTabId(1_000);
    const muchLater = randomTabId(2_000_000_000_000);
    assert.ok(earlier < later);
    assert.ok(later < muchLater);
  });

  test("keeps a claim that took longer than the lease: the old owner does not take the document back", async () => {
    const { clock, a, b } = twoTabs();
    const ownerMember = new Member("d1");
    const owner = a.join(ownerMember);
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const claimant = new Member("d1");
    const seat = b.join(claimant);
    await clock.advance(0);
    let finishYield: () => void = () => undefined;
    ownerMember.yieldGate = new Promise((resolve) => {
      finishYield = resolve;
    });
    const claimed = seat.claim();
    await clock.advance(DOCUMENT_TIMING.leaseMs);
    await claimed;
    assert.equal(seat.ownership(), "owner");
    await clock.advance(3_000);
    finishYield();
    await clock.advance(DOCUMENT_TIMING.leaseMs * 3);
    assert.equal(owner.ownership(), "otherTab");
    assert.equal(seat.ownership(), "owner");
    // The new owner heard the late release and looked for the backup it may have brought.
    assert.equal(claimant.released, 1);
  });

  test("a tab that took the document over keeps it when the frozen owner wakes, and the woken one gives way", async () => {
    const first = createFakeHost();
    const second = createFakeHost({ peer: first });
    const clock = first.clock;
    // The first tab's page is frozen for a while: its timers and messages wait until it wakes, in the order they came.
    let frozen = false;
    const held: (() => void)[] = [];
    const inTab = (run: () => void): void => {
      if (frozen) {
        held.push(run);
      } else {
        run();
      }
    };
    const channel = requireChannel(fakeHostBridge(first).channel(DOCUMENT_CHANNEL));
    const frozenChannel: HostChannel = {
      postMessage: (message) => channel.postMessage(message),
      subscribe: (listener) => channel.subscribe((message) => inTab(() => listener(message))),
      close: () => channel.close(),
    };
    const frozenClock = { now: () => clock.now(), schedule: (run: () => void, delayMs: number) => clock.schedule(() => inTab(run), delayMs) };
    const a = new DocumentTabs(frozenChannel, frozenClock, "a");
    const b = new DocumentTabs(fakeHostBridge(second).channel(DOCUMENT_CHANNEL), clock, "b");
    const asleep = new Member("d1");
    const taker = new Member("d1");
    const owner = a.join(asleep);
    await clock.advance(0);
    const seat = b.join(taker);
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    assert.equal(seat.ownership(), "otherTab");
    frozen = true;
    await clock.advance(DOCUMENT_TIMING.leaseMs + 2 * DOCUMENT_TIMING.heartbeatMs);
    assert.equal(seat.ownership(), "owner", "the lease lapsed and the visible tab took over");
    frozen = false;
    for (const run of held.splice(0)) {
      run();
    }
    await clock.advance(DOCUMENT_TIMING.leaseMs * 3);
    assert.equal(owner.ownership(), "otherTab", "the woken tab read the claim and gave way");
    assert.equal(seat.ownership(), "owner");
    assert.deepEqual(taker.changes, ["owner"], "the tab that took over never gave the document back");
  });

  test("a hidden read-only tab never takes over by lapse, and a visible one asks first", async () => {
    const first = createFakeHost();
    // The owner's page is hidden: the browser runs its timers once a minute at most.
    const throttled = createFakeHost({ peer: first, timerThrottleMs: 60_000 });
    const second = createFakeHost({ peer: first });
    const clock = first.clock;
    const a = new DocumentTabs(fakeHostBridge(throttled).channel(DOCUMENT_CHANNEL), fakeHostBridge(throttled).clock, "a");
    const b = new DocumentTabs(fakeHostBridge(second).channel(DOCUMENT_CHANNEL), clock, "b");
    const owner = a.join(new Member("d1"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const seat = b.join(new Member("d1"));
    await clock.advance(0);
    b.setVisible(false);
    await clock.advance(5 * 60_000);
    assert.equal(owner.ownership(), "owner");
    assert.equal(seat.ownership(), "otherTab");
    // Visible again, it finds the lease lapsed, but the owner answers its hello at once.
    b.setVisible(true);
    await clock.advance(5 * 60_000);
    assert.equal(owner.ownership(), "owner");
    assert.equal(seat.ownership(), "otherTab");
  });

  test("ignores the messages of another user", async () => {
    const { clock, a, b } = twoTabs();
    const mira = a.join(new Member("d1", "mira"));
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const ada = b.join(new Member("d1", "ada"));
    await clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(mira.ownership(), "owner");
    assert.equal(ada.ownership(), "owner");
  });
});

describe("DocumentTabs with Web Locks", () => {
  test("decides the owner by the lock, with no timer at all", async () => {
    const { clock, a, b } = twoLockedTabs();
    const ownerMember = new Member("d1");
    const owner = a.join(ownerMember);
    assert.equal(owner.settled(), false);
    await clock.advance(0);
    assert.equal(owner.settled(), true);
    assert.equal(ownerMember.confirmed, 1);
    const newcomer = new Member("d1");
    const seat = b.join(newcomer);
    assert.equal(seat.ownership(), "owner");
    await clock.advance(0);
    assert.equal(seat.ownership(), "otherTab");
    assert.equal(owner.ownership(), "owner");
    await clock.advance(DOCUMENT_TIMING.leaseMs * 10);
    assert.equal(clock.pending(), 0);
    assert.equal(seat.ownership(), "otherTab");
  });

  test("hands the document over when the owner goes, even when its messages are lost", async () => {
    const { clock, a, b } = twoLockedTabs({ loseMessage: () => true });
    const owner = a.join(new Member("d1"));
    await clock.advance(0);
    const member = new Member("d1");
    const seat = b.join(member);
    await clock.advance(0);
    assert.equal(seat.ownership(), "otherTab");
    owner.leave();
    await clock.advance(0);
    assert.equal(seat.ownership(), "owner");
    assert.deepEqual(member.changes, ["otherTab", "owner"]);
  });

  test("claims a document: the owner yields and releases the lock, and the claimant owns it", async () => {
    const { clock, a, b } = twoLockedTabs();
    const ownerMember = new Member("d1");
    const owner = a.join(ownerMember);
    await clock.advance(0);
    const seat = b.join(new Member("d1"));
    await clock.advance(0);
    ownerMember.dirty = true;
    const claimed = seat.claim();
    await clock.advance(0);
    await claimed;
    assert.equal(ownerMember.yields, 1);
    assert.equal(owner.ownership(), "otherTab");
    assert.equal(seat.ownership(), "owner");
  });

  test("steals the lock from an owner that does not answer a claim, which then gives the document up", async () => {
    const { clock, a, b } = twoLockedTabs({ loseMessage: () => true });
    const ownerMember = new Member("d1");
    const owner = a.join(ownerMember);
    await clock.advance(0);
    const seat = b.join(new Member("d1"));
    await clock.advance(0);
    // The owner's messages are lost, and so is nothing else: the claim reaches it, but make it deaf as well.
    (a as unknown as { unsubscribe(): void }).unsubscribe();
    ownerMember.dirty = true;
    const claimed = seat.claim();
    await clock.advance(DOCUMENT_TIMING.leaseMs - 1);
    assert.equal(seat.ownership(), "otherTab");
    await clock.advance(1);
    await claimed;
    assert.equal(seat.ownership(), "owner");
    assert.equal(ownerMember.yields, 1);
    assert.equal(owner.ownership(), "otherTab");
  });

  test("a newcomer with changes made before the lock answered saves them by yielding", async () => {
    const { clock, a, b } = twoLockedTabs();
    a.join(new Member("d1"));
    await clock.advance(0);
    const hasty = new Member("d1");
    const seat = b.join(hasty);
    hasty.dirty = true;
    await clock.advance(0);
    assert.equal(hasty.yields, 1);
    assert.equal(seat.ownership(), "otherTab");
  });
});

/**
 * Returns a channel the fake host always provides.
 *
 * @param channel - the channel, or `null`
 * @returns the channel
 */
function requireChannel(channel: HostChannel | null): HostChannel {
  assert.ok(channel !== null, "the fake host provides a channel");
  return channel;
}
