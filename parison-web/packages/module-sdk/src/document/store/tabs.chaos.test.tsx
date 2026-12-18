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
 * Seeded chaos tests of the tab coordination without Web Locks: three tabs of one person open, close, crash, hide,
 * claim and edit one document over a channel that delays, reorders between senders and loses messages.
 *
 * @remarks
 * Checked after every step: a tab with unsaved changes is never turned read-only without having been asked to save
 * them first. Checked at rest, with a working channel and every tab visible: exactly one of the tabs that are still
 * there owns the document, and every claim has ended. A failure prints the seed, the step and the shortest sequence
 * found that still fails.
 *
 * @packageDocumentation
 */

import { beforeAll, describe, expect, test } from "vitest";

import type { DocumentOwnership, HostChannel } from "../../contracts/host.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import { patience } from "../../testing/patience.ts";
import { DocumentTabs, type TabMember, type TabMembership } from "./tabs.ts";

/** The seeds of the chaos runs. */
const SEEDS: readonly number[] = Array.from({ length: 300 }, (_, index) => index + 1);

/** The number of operations of one run. */
const STEPS = 60;

/** The number of tabs. */
const TABS = 3;

/**
 * Returns a seeded generator of numbers in `[0, 1)` (mulberry32).
 *
 * @param seed - the seed
 * @returns the generator
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Lets pending promise reactions run.
 *
 * @returns a promise that settles after the reactions queued so far, and those they queue, ran
 */
async function settle(): Promise<void> {
  for (let turn = 0; turn < 30; turn++) {
    await Promise.resolve();
  }
}

/** One operation of a run. */
type Op =
  | { readonly type: "join" | "leave" | "crash" | "claim" | "dirty" | "hide" | "show"; readonly tab: number }
  | { readonly type: "deliver" | "lose"; readonly message: number }
  | { readonly type: "advance"; readonly ms: number };

/** A broken invariant. */
interface Violation {
  /** Its class: `read-only-unsaved`, `owners-at-rest` or `claim-hangs`. */
  readonly kind: string;
  /** The step at which it showed. */
  readonly step: number;
  /** What was seen. */
  readonly detail: string;
}

/** One tab with its store's seat. */
interface Tab {
  /** Its name. */
  readonly name: string;
  /** The coordination, or `null` while the tab is closed or crashed. */
  tabs: DocumentTabs | null;
  /** The store's seat. */
  seat: TabMembership | null;
  /** Whether the store has unsaved changes. */
  dirty: boolean;
  /** Whether the store was asked to save since it last had unsaved changes. */
  asked: boolean;
  /** Whether the tab is gone without a word; its timers and its listener are dead. */
  crashed: boolean;
  /** The listener of its channel. */
  listener: ((message: unknown) => void) | null;
  /** The claims that have not ended. */
  claims: number;
  /** Ends this opening of the tab: its timers and its channel are dead from then on. */
  end: () => void;
}

/**
 * Three tabs on one channel and one clock.
 */
class TabWorld {
  /** The time. */
  private time = Date.UTC(2026, 0, 1);
  /** The scheduled callbacks. */
  private timers: { readonly at: number; readonly order: number; readonly run: () => void }[] = [];
  /** Numbers timers and messages. */
  private order = 0;
  /** The messages on their way, each to one tab. */
  queue: { readonly from: Tab; readonly to: Tab; readonly message: unknown; readonly order: number }[] = [];
  /** The tabs. */
  readonly all: Tab[] = Array.from({ length: TABS }, (_, index) => ({ name: `t${String(index + 1)}`, tabs: null, seat: null, dirty: false, asked: false, crashed: false, listener: null, claims: 0, end: () => undefined }));
  /** The violations, the first of each class. */
  readonly violations: Violation[] = [];
  /** What happened. */
  readonly trace: string[] = [];
  /** The current step. */
  step = 0;

  /**
   * Notes a violation, the first of its class only.
   *
   * @param kind - the class
   * @param detail - what was seen
   */
  private violate(kind: string, detail: string): void {
    if (!this.violations.some((violation) => violation.kind === kind)) {
      this.violations.push({ kind, step: this.step, detail });
    }
  }

  /**
   * Moves the time forward and runs what falls due.
   *
   * @param ms - how far
   * @returns a promise that settles when everything due ran
   */
  async advance(ms: number): Promise<void> {
    const target = this.time + ms;
    for (let guard = 0; guard < 10_000; guard++) {
      const due = this.timers.filter((timer) => timer.at <= target).sort((left, right) => left.at - right.at || left.order - right.order)[0];
      if (due === undefined) {
        break;
      }
      this.timers = this.timers.filter((timer) => timer !== due);
      this.time = Math.max(this.time, due.at);
      due.run();
      await settle();
    }
    this.time = target;
    await settle();
  }

  /**
   * Opens the document in a tab.
   *
   * @param tab - the tab
   */
  join(tab: Tab): void {
    if (tab.tabs !== null) {
      return;
    }
    tab.crashed = false;
    tab.dirty = false;
    tab.claims = 0;
    // This opening of the tab: once the tab crashed or closed, its timers and its channel stay dead for good.
    const life = { over: false };
    tab.end = () => {
      life.over = true;
    };
    const alive = (): boolean => !life.over;
    const channel: HostChannel = {
      postMessage: (message) => {
        if (alive()) {
          for (const other of this.all) {
            if (other !== tab && other.listener !== null) {
              this.queue.push({ from: tab, to: other, message: JSON.parse(JSON.stringify(message)) as unknown, order: this.order++ });
            }
          }
        }
      },
      subscribe: (listener) => {
        tab.listener = listener;
        return () => {
          tab.listener = null;
        };
      },
      close: () => undefined,
    };
    const clock = {
      now: () => this.time,
      schedule: (run: () => void, delayMs: number) => {
        const timer = {
          at: this.time + Math.max(0, delayMs),
          order: this.order++,
          run: () => {
            if (alive()) {
              run();
            }
          },
        };
        this.timers.push(timer);
        return () => {
          this.timers = this.timers.filter((candidate) => candidate !== timer);
        };
      },
    };
    const member: TabMember = {
      documentId: "doc",
      username: "ada",
      isDirty: () => tab.dirty,
      yieldOwnership: async () => {
        tab.asked = true;
        await Promise.resolve();
        tab.dirty = false;
      },
      ownershipChanged: (ownership: DocumentOwnership) => {
        if (ownership === "otherTab" && tab.dirty && !tab.asked) {
          this.violate("read-only-unsaved", `${tab.name} was turned read-only with unsaved changes and was never asked to save them`);
        }
      },
      ownershipConfirmed: () => undefined,
      ownerSaved: () => undefined,
      peerReleased: () => undefined,
    };
    tab.tabs = new DocumentTabs(channel, clock, `${String(this.time)}-${tab.name}-${String(this.order++)}`);
    tab.seat = tab.tabs.join(member);
  }

  /**
   * Runs one operation and the check that holds at every moment.
   *
   * @param op - the operation
   * @returns a promise that settles when it ran
   */
  async apply(op: Op): Promise<void> {
    this.step += 1;
    if (op.type === "advance") {
      await this.advance(op.ms);
      this.trace.push(`advance(${String(op.ms)})`);
    } else if ("message" in op) {
      // Messages of one tab to another arrive in the order they were sent; between pairs any order is possible.
      const heads = this.queue.filter((entry) => !this.queue.some((earlier) => earlier.from === entry.from && earlier.to === entry.to && earlier.order < entry.order));
      const entry = heads[op.message % Math.max(1, heads.length)];
      if (entry === undefined) {
        this.trace.push(`${op.type}: nothing on its way`);
      } else {
        this.queue = this.queue.filter((candidate) => candidate !== entry);
        const kind = (entry.message as { kind?: string }).kind ?? "?";
        this.trace.push(`${op.type}(${kind} ${entry.from.name} -> ${entry.to.name})`);
        if (op.type === "deliver" && !entry.to.crashed) {
          entry.to.listener?.(entry.message);
        }
      }
    } else {
      const tab = this.all[op.tab % TABS] as Tab;
      let outcome = "";
      switch (op.type) {
        case "join":
          outcome = tab.tabs === null ? "" : " (open already)";
          this.join(tab);
          break;
        case "leave":
          tab.tabs?.dispose();
          tab.end();
          tab.claims = 0;
          tab.tabs = null;
          tab.seat = null;
          tab.listener = null;
          break;
        case "crash":
          if (tab.tabs !== null) {
            tab.crashed = true;
            tab.end();
            tab.claims = 0;
            tab.tabs = null;
            tab.seat = null;
            tab.listener = null;
          }
          break;
        case "claim":
          if (tab.seat !== null) {
            const seat = tab.seat;
            tab.claims += 1;
            void seat.claim().then(() => {
              if (tab.seat === seat) {
                tab.claims -= 1;
              }
            });
          }
          break;
        case "dirty":
          if (tab.seat?.ownership() === "owner") {
            tab.dirty = true;
            tab.asked = false;
          } else {
            outcome = " (read-only, refused)";
          }
          break;
        case "hide":
          tab.tabs?.setVisible(false);
          break;
        default:
          tab.tabs?.setVisible(true);
      }
      this.trace.push(`${op.type}(${tab.name})${outcome}`);
    }
    await settle();
  }

  /**
   * Brings the tabs to rest with a working channel and every tab visible, and checks who owns the document.
   *
   * @returns a promise that settles when the checks ran
   */
  async finish(): Promise<void> {
    this.step += 1;
    for (const tab of this.all) {
      tab.tabs?.setVisible(true);
    }
    for (let round = 0; round < 20; round++) {
      for (let guard = 0; guard < 500 && this.queue.length > 0; guard++) {
        const entry = this.queue.shift();
        if (entry !== undefined && !entry.to.crashed) {
          entry.to.listener?.(entry.message);
        }
        await settle();
      }
      await this.advance(DOCUMENT_TIMING.heartbeatMs);
    }
    const open = this.all.filter((tab) => tab.seat !== null);
    const owners = open.filter((tab) => tab.seat?.ownership() === "owner");
    if (open.length > 0 && owners.length !== 1) {
      this.violate("owners-at-rest", `at rest, ${String(20 * DOCUMENT_TIMING.heartbeatMs)} ms of a working channel later, ${owners.length === 0 ? "no tab" : owners.map((tab) => tab.name).join(" and ")} owns the document; open: ${open.map((tab) => `${tab.name}=${String(tab.seat?.ownership())}`).join(", ")}`);
    }
    const hanging = open.filter((tab) => tab.claims > 0);
    if (hanging.length > 0) {
      this.violate("claim-hangs", `the claim of ${hanging.map((tab) => tab.name).join(", ")} has not ended at rest`);
    }
  }
}

/**
 * Generates the operations of a seed.
 *
 * @param seed - the seed
 * @returns the operations
 */
function generate(seed: number): Op[] {
  const random = mulberry32(seed);
  const int = (bound: number): number => Math.floor(random() * bound);
  const choices: readonly (readonly [Op["type"], number])[] = [["join", 10], ["leave", 5], ["crash", 3], ["claim", 8], ["dirty", 10], ["hide", 4], ["show", 4], ["deliver", 34], ["lose", 3], ["advance", 19]];
  const total = choices.reduce((sum, [, weight]) => sum + weight, 0);
  const ops: Op[] = [];
  for (let index = 0; index < STEPS; index++) {
    let at = random() * total;
    const type = (choices.find(([, weight]) => (at -= weight) < 0) ?? choices[0])?.[0] as Op["type"];
    if (type === "advance") {
      ops.push({ type, ms: [0, 100, DOCUMENT_TIMING.heartbeatMs, DOCUMENT_TIMING.leaseMs, DOCUMENT_TIMING.leaseMs * 2][int(5)] as number });
    } else if (type === "deliver" || type === "lose") {
      ops.push({ type, message: int(6) });
    } else {
      ops.push({ type, tab: int(TABS) });
    }
  }
  return ops;
}

/**
 * Runs operations in a fresh world, with the checks at the end.
 *
 * @param ops - the operations
 * @returns the world after the run
 */
async function run(ops: readonly Op[]): Promise<TabWorld> {
  const world = new TabWorld();
  for (const op of ops) {
    await world.apply(op);
  }
  await world.finish();
  return world;
}

/**
 * Shortens operations as far as a class of violation still shows.
 *
 * @param ops - the failing operations
 * @param kind - the class that must still show
 * @returns the shortest operations found
 */
async function shrink(ops: readonly Op[], kind: string): Promise<readonly Op[]> {
  let best = ops;
  let budget = 400;
  for (let size = Math.ceil(best.length / 2); size >= 1 && budget > 0; size = size === 1 ? 0 : Math.ceil(size / 2)) {
    for (let at = 0; at < best.length && budget > 0; ) {
      const candidate = [...best.slice(0, at), ...best.slice(at + size)];
      budget -= 1;
      if ((await run(candidate)).violations.some((violation) => violation.kind === kind)) {
        best = candidate;
      } else {
        at += size;
      }
    }
  }
  return best;
}

/** The failing seeds of each class of violation. */
const failures = new Map<string, number[]>();

/**
 * Fails with the seed and the shortest failing sequence when a class of violation showed in the chaos runs.
 *
 * @param kind - the class
 * @returns a promise that settles when the check ran
 */
async function expectNone(kind: string): Promise<void> {
  const seeds = failures.get(kind);
  if (seeds === undefined) {
    return;
  }
  const seed = seeds[0] as number;
  const shortest = await shrink(generate(seed), kind);
  const world = await run(shortest);
  const violation = world.violations.find((candidate) => candidate.kind === kind);
  expect.fail(
    [
      `${kind}: ${violation?.detail ?? ""}`,
      `seed ${String(seed)}; ${String(seeds.length)} of ${String(SEEDS.length)} seeds fail: ${seeds.slice(0, 12).join(", ")}`,
      `shortest sequence found (${String(shortest.length)} operations):`,
      ...world.trace.map((line, index) => `  ${String(index + 1)}. ${line}`),
      "  then: every tab visible, a working channel, twenty heartbeats",
    ].join("\n"),
  );
}

beforeAll(async () => {
  for (const seed of SEEDS) {
    for (const violation of (await run(generate(seed))).violations) {
      failures.set(violation.kind, [...(failures.get(violation.kind) ?? []), seed]);
    }
  }
}, patience(60_000));

describe("three tabs of one person on one document, 300 seeds of 60 operations, without Web Locks", () => {
  test("a tab with unsaved changes is asked to save them before it turns read-only", async () => {
    await expectNone("read-only-unsaved");
  });

  test("at rest exactly one open tab owns the document", async () => {
    await expectNone("owners-at-rest");
  });

  test("every claim ends", async () => {
    await expectNone("claim-hangs");
  });
});

describe("tabs, one failure class each", () => {
  test("two tabs that open one after the other end with one owner although the newcomer's first message was lost", async () => {
    const world = new TabWorld();
    await world.apply({ type: "join", tab: 0 });
    await world.apply({ type: "join", tab: 1 });
    await world.apply({ type: "lose", message: 0 });
    await world.finish();
    const owners = world.all.filter((tab) => tab.seat?.ownership() === "owner").map((tab) => tab.name);
    expect(owners, "one tab owns the document, the other shows it read-only").toHaveLength(1);
  });
});
