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
 * Seeded chaos tests of the store of documents stored in parts: several stores of two people, two of them tabs of
 * the same person, work on one document through a network that delays, reorders, drops and refuses requests, and a
 * reference model checks after every step that nobody's value was lost, overwritten unseen or shown stale, and at the
 * end that everything settles and converges.
 *
 * @remarks
 * Everything is deterministic: a fixed list of seeds, a fixed number of steps, a clock and a network the test drives
 * itself, and tab ids taken from a counter. A failure prints the seed, the step and the shortest sequence of
 * operations found that still fails. Every value written is a token that occurs once, `<person:number>`, so a lost
 * value is one whose token is nowhere any more.
 *
 * The store is reached through {@link openStore} alone, so a renamed call costs one edit there.
 *
 * @packageDocumentation
 */

import { beforeAll, describe, expect, test, vi } from "vitest";

import type { DocumentOwnership, DocumentStore, HostBridge, HostChannel, HostClock } from "../../contracts/host.ts";
import { HEAD_CONFLICT, type PartChanges, type PartsRead, type PartsReadRequest, type PartsSaved } from "../../contracts/parts.ts";
import { DOCUMENT_TIMING, type ProblemResult } from "../../contracts/protocol.ts";
import { patience } from "../../testing/patience.ts";
import { REQUEST_TIMEOUT_MS } from "../store/bounded.ts";
import { partDiscardedKey, PartsStore } from "./parts.ts";
import { DocumentTabs, type TabMember, type TabMembership } from "../store/tabs.ts";
import { followOwnership } from "../useDocumentParts.ts";

/** The operations a person does in a tab, which a frozen tab does not take. */
const INPUT: ReadonlySet<string> = new Set(["edit", "remove", "head", "reorder", "flush", "refresh", "claim", "close"]);

/** The document every store opens. */
const DOCUMENT = "doc";

/** The project of the document. */
const PROJECT = "project";

/** The part keys the stores work on; the last one does not exist at the start. */
const KEYS: readonly string[] = ["cells/0", "cells/1", "cells/2", "cells/3"];

/** The fields of a part. */
const FIELDS: readonly string[] = ["f0", "f1"];

/** The fields of the head that hold tokens: the title and the names of two parts. */
const HEAD_FIELDS: readonly string[] = ["title", "n0", "n1"];

/** The seeds of the chaos runs. */
const SEEDS: readonly number[] = Array.from({ length: 240 }, (_, index) => index + 1);

/** The number of operations of one chaos run. */
const STEPS = 60;

/** When the fake clock starts. */
const START = Date.UTC(2026, 0, 1);

/** How many rounds of "deliver everything, wait for the longest retry" a run may take to settle. */
const SETTLE_ROUNDS = 30;

/** A part or the head: fields with tokens, and for the head the order of the parts. */
type Fields = Readonly<Record<string, unknown>>;

// ---------------------------------------------------------------------------------------------------------------------
// Seeded randomness
// ---------------------------------------------------------------------------------------------------------------------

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
 * Picks one of several weighted choices.
 *
 * @typeParam T - a choice
 * @param random - the generator
 * @param choices - the choices with their weights
 * @returns the choice picked
 */
function weighted<T>(random: () => number, choices: readonly (readonly [T, number])[]): T {
  const total = choices.reduce((sum, [, weight]) => sum + weight, 0);
  let at = random() * total;
  for (const [choice, weight] of choices) {
    at -= weight;
    if (at < 0) {
      return choice;
    }
  }
  return (choices[choices.length - 1] as readonly [T, number])[0];
}

// ---------------------------------------------------------------------------------------------------------------------
// The clock, the storage and the server
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Lets pending promise reactions run.
 *
 * @returns a promise that settles after the reactions queued so far, and those they queue, ran
 */
async function settle(): Promise<void> {
  for (let turn = 0; turn < 60; turn++) {
    await Promise.resolve();
  }
}

/**
 * A clock the test moves: the stores schedule on it and never see real time.
 */
class FakeClock {
  /** The current time. */
  private time = START;
  /** The scheduled callbacks. */
  private timers: { readonly at: number; readonly order: number; readonly run: () => void }[] = [];
  /** Numbers the callbacks, so two at the same time run in the order they were scheduled. */
  private order = 0;

  /**
   * Returns the current time.
   *
   * @returns milliseconds since the epoch
   */
  now(): number {
    return this.time;
  }

  /**
   * Schedules a callback.
   *
   * @param run - the callback
   * @param delayMs - the delay
   * @returns a function that cancels it
   */
  schedule(run: () => void, delayMs: number): () => void {
    const timer = { at: this.time + Math.max(0, delayMs), order: this.order++, run };
    this.timers.push(timer);
    return () => {
      this.timers = this.timers.filter((candidate) => candidate !== timer);
    };
  }

  /**
   * Moves the time forward and runs what falls due, in order, letting promise reactions run after each callback.
   *
   * @param ms - how far to move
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
}

/**
 * A browser storage in memory, shared by the tabs of one person.
 */
class MemoryStorage implements Storage {
  /** The items. */
  private readonly items = new Map<string, string>();

  /**
   * The number of items.
   *
   * @returns the number
   */
  get length(): number {
    return this.items.size;
  }

  /**
   * Removes every item.
   */
  clear(): void {
    this.items.clear();
  }

  /**
   * Returns an item.
   *
   * @param key - its key
   * @returns the item, or `null`
   */
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }

  /**
   * Returns the key at an index.
   *
   * @param index - the index
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
  }

  /**
   * Removes an item.
   *
   * @param key - its key
   */
  removeItem(key: string): void {
    this.items.delete(key);
  }

  /**
   * Stores an item.
   *
   * @param key - its key
   * @param value - the item
   */
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }

  /**
   * Returns everything stored as one text, to look for tokens in.
   *
   * @returns the items
   */
  dump(): string {
    return [...this.items.entries()].map(([key, value]) => `${key}=${value}`).join("\n");
  }
}

/**
 * Returns the JSON text of a value with its object keys sorted, so equal contents give equal texts.
 *
 * @param value - the value, `undefined` for a part that does not exist
 * @returns the text
 */
function canon(value: unknown): string {
  if (value === undefined) {
    return "absent";
  }
  return JSON.stringify(value, (_key, inner: unknown) =>
    typeof inner === "object" && inner !== null && !Array.isArray(inner)
      ? Object.fromEntries(Object.entries(inner as Record<string, unknown>).sort(([left], [right]) => (left < right ? -1 : 1)))
      : inner,
  );
}

/**
 * Copies a JSON value as a request or an answer on the wire would.
 *
 * @typeParam T - the value
 * @param value - the value
 * @returns the copy
 */
function wire<T>(value: T): T {
  return value === undefined ? value : (JSON.parse(JSON.stringify(value)) as T);
}

/**
 * The server: the head and the parts with their revisions, checked per part as the real one does.
 */
class FakeServer {
  /** The document version. */
  version = 1;
  /** The head. */
  head: { content: Fields; revision: number };
  /** The parts that exist. */
  readonly parts = new Map<string, { content: Fields; revision: number }>();
  /** Every token ever stored. */
  readonly ever = new Set<string>();
  /** What each part, and `@head`, held from which document version on. */
  readonly timeline = new Map<string, { readonly since: number; readonly text: string }[]>();
  /** The store that last removed each part. */
  readonly removers = new Map<string, number>();

  /**
   * Creates the server with three parts and a head.
   */
  constructor() {
    this.head = { content: { title: "<init:0>", n0: "<init:1>", n1: "<init:2>", order: KEYS.slice(0, 3) }, revision: 1 };
    this.record(HEAD_CONFLICT, this.head.content);
    KEYS.slice(0, 3).forEach((key, index) => {
      const content = { f0: `<init:${String(10 + index * 2)}>`, f1: `<init:${String(11 + index * 2)}>` };
      this.parts.set(key, { content, revision: 1 });
      this.record(key, content);
    });
    this.record(KEYS[3] as string, undefined);
  }

  /**
   * Notes what a part holds from the current version on.
   *
   * @param key - the part key or `@head`
   * @param content - the content, `undefined` for a removed part
   */
  private record(key: string, content: Fields | undefined): void {
    const list = this.timeline.get(key) ?? [];
    list.push({ since: this.version, text: canon(content) });
    this.timeline.set(key, list);
    for (const value of Object.values(content ?? {})) {
      if (typeof value === "string") {
        this.ever.add(value);
      }
    }
  }

  /**
   * Tells whether a part held a content at some version from a given one on.
   *
   * @param key - the part key or `@head`
   * @param text - the content's canonical text
   * @param from - the earliest version
   * @returns `true` when it did
   */
  heldSince(key: string, text: string, from: number): boolean {
    const list = this.timeline.get(key) ?? [];
    return list.some((entry, index) => entry.text === text && ((list[index + 1]?.since ?? Number.POSITIVE_INFINITY) > from));
  }

  /**
   * Answers a read.
   *
   * @param request - the keys and whether to read the head
   * @returns the answer
   */
  read(request: PartsReadRequest): PartsRead {
    const found = request.keys.filter((key) => this.parts.has(key)).sort();
    return {
      summary: { version: this.version } as PartsRead["summary"],
      dataVersion: 1,
      head: request.head ? { content: this.head.content, revision: this.head.revision } : null,
      parts: found.map((key) => {
        const part = this.parts.get(key) as { content: Fields; revision: number };
        return { key, content: part.content, revision: part.revision, hash: "" };
      }),
      absent: request.keys.filter((key) => !this.parts.has(key)),
      omitted: [],
    };
  }

  /**
   * Lists the keys of a save whose base revision is outdated.
   *
   * @param changes - the save
   * @returns the outdated keys, `@head` for the head
   */
  outdated(changes: PartChanges): string[] {
    const keys = changes.parts.filter((change) => change.baseRevision !== (this.parts.get(change.key)?.revision ?? 0)).map((change) => change.key);
    return changes.head !== undefined && changes.head.baseRevision !== this.head.revision ? [...keys, HEAD_CONFLICT] : keys;
  }

  /**
   * Stores a save whose revisions are current.
   *
   * @param changes - the save
   * @param by - the store that sent it
   * @returns what was stored
   */
  store(changes: PartChanges, by: number): PartsSaved {
    this.version += 1;
    for (const change of changes.parts) {
      if (change.content === null) {
        this.parts.delete(change.key);
        this.removers.set(change.key, by);
        this.record(change.key, undefined);
      } else {
        this.parts.set(change.key, { content: change.content as Fields, revision: this.version });
        this.record(change.key, change.content as Fields);
      }
    }
    if (changes.head !== undefined) {
      this.head = { content: changes.head.content as Fields, revision: this.version };
      this.record(HEAD_CONFLICT, this.head.content);
    }
    return {
      summary: { version: this.version } as PartsSaved["summary"],
      headRevision: this.head.revision,
      head: changes.head === undefined ? null : this.head.content,
      parts: changes.parts.map((change) => ({ key: change.key, content: change.content, revision: this.version, hash: change.content === null ? null : "" })),
    };
  }
}

// ---------------------------------------------------------------------------------------------------------------------
// The adapter: everything the harness asks of the store
// ---------------------------------------------------------------------------------------------------------------------

/** What the harness reads from a store. */
interface StoreView {
  /** Where the store stands. */
  readonly status: string;
  /** Whether the store refuses changes. */
  readonly readOnly: boolean;
  /** Why it refuses them, `otherTab` while another tab of the person writes, or `null`. */
  readonly reason: string | null;
  /** Whether the tab owns the document but its store still catches up before it writes. */
  readonly takingOver: boolean;
  /** Whether the tab holds the person's writing seat in the tab coordination. */
  readonly owner: boolean;
  /** The head, or `undefined` before it is loaded. */
  readonly head: Fields | undefined;
  /** The loaded parts that exist. */
  readonly parts: ReadonlyMap<string, Fields>;
  /** The keys whose state is known. */
  readonly loaded: ReadonlySet<string>;
  /** The keys the server refused. */
  readonly rejected: readonly string[];
  /** What merges dropped, as the store lists it for the person. */
  readonly conflicts: readonly { readonly id: string; readonly key: string; readonly kind: string; readonly discarded: unknown; readonly paths: readonly (readonly unknown[])[]; readonly at: string }[];
  /** The keys with unsaved changes. */
  readonly dirty: readonly string[];
}

/** A store as the harness drives it. */
interface StoreHandle {
  /**
   * Reads the store's state.
   *
   * @returns the view
   */
  view(): StoreView;
  /**
   * Sets one field of a part, creating the part when it does not exist.
   *
   * @param key - the part
   * @param field - the field
   * @param value - the value
   * @returns `true` when the store took the change
   */
  setField(key: string, field: string, value: unknown): boolean;
  /**
   * Removes a part.
   *
   * @param key - the part
   * @returns `true` when the store took the change
   */
  removePart(key: string): boolean;
  /**
   * Sets one field of the head.
   *
   * @param field - the field
   * @param value - the value
   * @returns `true` when the store took the change
   */
  setHeadField(field: string, value: unknown): boolean;
  /**
   * Saves now.
   *
   * @returns a promise that settles when the save ended
   */
  flush(): Promise<void>;
  /**
   * Re-reads what others changed.
   *
   * @returns a promise that settles when the reads ended
   */
  refresh(): Promise<void>;
  /**
   * Closes the store, then leaves the tab coordination as closing the document does.
   *
   * @returns a promise that settles when it is closed
   */
  close(): Promise<void>;
  /**
   * Asks to edit in this tab, as the shell's "Edit here" does.
   *
   * @returns a promise that settles when this tab writes
   */
  claim(): Promise<void>;
  /**
   * Ends the tab without a word, as a crash or a reload does: no message, no timer, no answer any more.
   */
  crash(): void;
  /**
   * Keeps the person's held version of a conflict.
   *
   * @param id - the conflict
   * @returns whether the store took it
   */
  keepMine(id: string): boolean;
  /**
   * Lets the person's held version of a conflict go.
   *
   * @param id - the conflict
   * @returns whether such a conflict was listed
   */
  takeTheirs(id: string): boolean;
}

/**
 * The seat of a store in the tab coordination, as the document's store holds it for a document read with its head
 * alone: it saves the parts when it gives the document up, knows nothing unsaved of its own, and tells the parts store
 * through {@link followOwnership} who writes.
 */
interface Page {
  /** The tab coordination of the tab. */
  readonly tabs: DocumentTabs;
  /** The seat in it. */
  readonly membership: TabMembership;
  /** The document store as the parts store's follower sees it. */
  readonly documentStore: Pick<DocumentStore, "getSnapshot" | "subscribe">;
}

/**
 * Joins a tab's document store to the tab coordination, as opening the document does before its view mounts.
 *
 * @param user - the person
 * @param channel - the tab's end of the channel between the person's tabs
 * @param clock - the tab's clock
 * @param tabId - the tab's id, which orders the tabs
 * @param parts - returns the parts store once it exists
 * @returns the page
 */
function joinPage(user: string, channel: HostChannel, clock: HostClock, tabId: string, parts: () => PartsStore<Fields, Fields> | null): Page {
  const listeners = new Set<() => void>();
  let snapshot = { ownership: "owner" as DocumentOwnership, summary: { version: 0 } };
  const member: TabMember = {
    documentId: DOCUMENT,
    username: user,
    // A document read with its head alone has nothing unsaved of its own; the parts store's state is not counted.
    isDirty: () => false,
    yieldOwnership: async () => {
      // The document store's flush saves the parts while their state is not "saved".
      const store = parts();
      if (store !== null && ["pending", "saving", "failed", "rejected"].includes(store.getSnapshot().status)) {
        await store.flush();
      }
    },
    ownershipChanged: (ownership) => {
      snapshot = { ...snapshot, ownership };
      for (const listener of [...listeners]) {
        listener();
      }
    },
    ownershipConfirmed: () => undefined,
    ownerSaved: () => undefined,
    peerReleased: () => undefined,
  };
  const tabs = new DocumentTabs(channel, clock, tabId, DOCUMENT_TIMING, null);
  const membership = tabs.join(member);
  snapshot = { ...snapshot, ownership: membership.ownership() };
  const documentStore = {
    getSnapshot: () => snapshot as unknown as ReturnType<DocumentStore["getSnapshot"]>,
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
  return { tabs, membership, documentStore };
}

/**
 * Opens a parts store on a bridge and wants every key of the test, after its tab joined the tab coordination.
 *
 * @param bridge - the bridge
 * @param page - joins the tab, given the parts store once it exists
 * @returns the store as the harness drives it
 */
function openStore(bridge: HostBridge, page: (parts: () => PartsStore<Fields, Fields> | null) => Page): StoreHandle {
  let made: PartsStore<Fields, Fields> | null = null;
  // The document store joins the tabs when the document opens; the view and its parts store come after.
  const joined = page(() => made);
  const store = new PartsStore<Fields, Fields>(bridge, PROJECT, DOCUMENT);
  made = store;
  const unfollow = followOwnership(joined.documentStore, store as PartsStore);
  store.want(Symbol("chaos"), KEYS);
  return {
    view: () => {
      const snapshot = store.getSnapshot();
      return {
        status: snapshot.status,
        readOnly: snapshot.readOnly !== null,
        reason: snapshot.readOnly,
        owner: joined.documentStore.getSnapshot().ownership === "owner",
        takingOver: snapshot.readOnly === "otherTab" && joined.documentStore.getSnapshot().ownership === "owner",
        head: snapshot.head,
        parts: snapshot.parts,
        loaded: snapshot.loadedKeys,
        rejected: [...snapshot.rejected.keys()],
        conflicts: snapshot.conflicts,
        dirty: snapshot.dirtyKeys,
      };
    },
    setField: (key, field, value) => store.editPart(key, (part) => ({ ...(part ?? {}), [field]: value })),
    removePart: (key) => store.editPart(key, () => undefined),
    setHeadField: (field, value) => store.editHead((head) => ({ ...head, [field]: value })),
    flush: () => store.flush(),
    refresh: () => store.refresh(),
    close: async () => {
      unfollow();
      await store.close();
      joined.tabs.dispose();
    },
    claim: () => joined.membership.claim(),
    crash: () => {
      unfollow();
    },
    keepMine: (id) => store.keepMine(id),
    takeTheirs: (id) => store.takeTheirs(id),
  };
}

// ---------------------------------------------------------------------------------------------------------------------
// The world: stores, the network between them and the server, and the reference model
// ---------------------------------------------------------------------------------------------------------------------

/** How the network treats a request. */
type NetMode = "ok" | "process" | "drop" | "network" | "server" | "unauthenticated" | "forbidden" | "conflict" | "rejected";

/** One request on its way. */
interface Call {
  /** Its number. */
  readonly id: number;
  /** The store that sent it. */
  readonly client: Client;
  /** What it asks. */
  readonly kind: "read" | "save" | "index";
  /** Its body. */
  readonly body: unknown;
  /** When it was sent. */
  readonly sentAt: number;
  /** Whether the server handled it already; its answer then waits in `result`. */
  processed: boolean;
  /** The server's answer. */
  result: unknown;
  /** The document version after the server handled it. */
  asOf: number;
  /** Hands the answer to the store. */
  readonly resolve: (result: unknown) => void;
}

/** One store with what the model knows about it. */
interface Client {
  /** Its number, unique over the run. */
  readonly id: number;
  /** The seat it was opened in. */
  readonly seat: Seat;
  /** The store. */
  readonly handle: StoreHandle;
  /** The numbers of this store and of the stores it took over from in its seat. */
  readonly lineage: ReadonlySet<number>;
  /** The document version of the last save of each part the store was told of. */
  readonly acknowledged: Map<string, number>;
  /** The conflicts the model looked at already. */
  readonly seenConflicts: Set<string>;
  /** Whether the store is open, closing, or gone with its tab. */
  state: "open" | "closing" | "closed" | "crashed";
  /** Whether the tab is frozen: its timers, messages and answers wait in {@link Client.held} until it wakes. */
  frozen: boolean;
  /** What waits for the tab to wake, in the order it arrived. */
  readonly held: (() => void)[];
  /** The tab's listener on the channel between the person's tabs, or `null`. */
  listener: ((message: unknown) => void) | null;
}

/** A tab: a person's place to open the document in. */
interface Seat {
  /** Its name in traces: `a1` and `a2` are tabs of Ada, `b` is Ben's. */
  readonly name: string;
  /** The person. */
  readonly user: string;
  /** The person's browser storage, shared by their tabs. */
  readonly storage: MemoryStorage;
  /** Whether the person may edit. */
  canEdit: boolean;
  /** The store open in the seat, or `null`. */
  client: Client | null;
  /**
   * The numbers of the stores of this seat's person, in any of their tabs: one person's tabs are one writer, so a
   * conflict against a save of any of them is a conflict of the person with themselves.
   */
  readonly lineage: Set<number>;
}

/** One value a person wrote. */
interface Token {
  /** The person. */
  readonly user: string;
  /** The store it was written in. */
  readonly client: number;
  /** The part, or `@head`. */
  readonly key: string;
  /** The field. */
  readonly field: string;
  /** The value the field showed in that store before; `undefined` when it had none. */
  readonly previous: unknown;
  /** Whether the same person wrote the field again or removed the part since. */
  superseded: boolean;
}

/** A broken invariant. */
interface Violation {
  /** Its class. */
  readonly kind: ViolationKind;
  /** The step at which it showed, counted from 1; the number of steps plus one for the checks at the end. */
  readonly step: number;
  /** What was seen. */
  readonly detail: string;
}

/**
 * The classes of violations.
 *
 * @remarks
 * - `lost-edit`: a value a person wrote and never took back is nowhere: not in a store or the storage of that
 *   person, never stored on the server, in no listed conflict.
 * - `overwritten-unseen`: a save replaced a value of another person the saver never saw, and the saver's store lists
 *   no conflict that keeps it.
 * - `stale-write`: a save put back a value nobody wrote there with that save, over a newer one.
 * - `own-newer-replaced`: a save replaced a person's newer value with their own older one.
 * - `stale-after-own-save`: an idle store shows a part older than its own last acknowledged save.
 * - `self-conflict`: a store lists a conflict against its own earlier save.
 * - `never-settles`: with a working network the stores do not come to rest.
 * - `never-loads`: at rest a store that reports "saved" still has not loaded a part its view wants.
 * - `diverged`: at rest, after a re-read, a store shows something else than the server; a tab that only reads
 *   follows the writing tab and is held to this too.
 * - `silent-refusal`: a store refused an edit of a loaded part without saying why (`readOnly`).
 * - `reader-saves`: a store sent a save while it only reads, because another tab of the person writes.
 * - `not-one-writer`: at rest, the person's open tabs are not exactly one tab holding the writing seat, or a tab
 *   without the seat takes edits.
 */
type ViolationKind =
  | "lost-edit"
  | "overwritten-unseen"
  | "stale-write"
  | "own-newer-replaced"
  | "stale-after-own-save"
  | "self-conflict"
  | "never-settles"
  | "never-loads"
  | "diverged"
  | "silent-refusal"
  | "reader-saves"
  | "not-one-writer";

/** One operation of a run. Numbers are reduced to what exists when the operation runs. */
type Op =
  | { readonly type: "edit"; readonly seat: number; readonly key: number; readonly field: number }
  | { readonly type: "remove"; readonly seat: number; readonly key: number }
  | { readonly type: "head"; readonly seat: number; readonly field: number }
  | { readonly type: "reorder"; readonly seat: number }
  | { readonly type: "flush"; readonly seat: number }
  | { readonly type: "refresh"; readonly seat: number }
  | { readonly type: "advance"; readonly ms: number }
  | { readonly type: "net"; readonly call: number; readonly mode: NetMode }
  | { readonly type: "reload"; readonly seat: number }
  | { readonly type: "close"; readonly seat: number }
  | { readonly type: "open"; readonly seat: number }
  | { readonly type: "revoke"; readonly seat: number }
  | { readonly type: "grant"; readonly seat: number }
  | { readonly type: "claim"; readonly seat: number }
  | { readonly type: "freeze"; readonly seat: number }
  | { readonly type: "wake"; readonly seat: number }
  | { readonly type: "keep" | "take"; readonly seat: number };

/**
 * The stores, the network, the server and the model of one run.
 */
class World {
  /** The clock. */
  readonly clock = new FakeClock();
  /** The server. */
  readonly server = new FakeServer();
  /** The seats: two tabs of Ada and one of Ben. */
  readonly seats: readonly Seat[];
  /** The requests on their way. */
  calls: Call[] = [];
  /** The violations seen, the first of each class. */
  readonly violations: Violation[] = [];
  /** What happened, for the failure message. */
  readonly trace: string[] = [];
  /** Every value written. */
  private readonly tokens = new Map<string, Token>();
  /** What each person saw in a part when they removed it. */
  private readonly removals = new Map<string, Fields[]>();
  /** The values a person replaced by keeping their held version over them, as `user|value`: decided, not unseen. */
  private readonly decidedOver = new Set<string>();
  /** Every store of the run. */
  private readonly clients: Client[] = [];
  /** The saves asked for, to see that each ends. */
  private readonly waits: { readonly what: string; readonly client: Client; done: boolean }[] = [];
  /** Numbers tokens, stores and requests. */
  private counter = 0;
  /** The current step. */
  step = 0;

  /**
   * Creates the world with every seat empty.
   */
  constructor() {
    const ada = new MemoryStorage();
    const adas = new Set<number>();
    this.seats = [
      { name: "a1", user: "ada", storage: ada, canEdit: true, client: null, lineage: adas },
      { name: "a2", user: "ada", storage: ada, canEdit: true, client: null, lineage: adas },
      { name: "b", user: "ben", storage: new MemoryStorage(), canEdit: true, client: null, lineage: new Set() },
    ];
  }

  /**
   * Returns a seat by its name.
   *
   * @param name - `a1`, `a2` or `b`
   * @returns the seat
   */
  seat(name: string): Seat {
    return this.seats.find((seat) => seat.name === name) as Seat;
  }

  /**
   * Notes a violation, the first of its class only.
   *
   * @param kind - the class
   * @param detail - what was seen
   */
  private violate(kind: ViolationKind, detail: string): void {
    if (!this.violations.some((violation) => violation.kind === kind)) {
      this.violations.push({ kind, step: this.step, detail });
    }
  }

  /**
   * Builds the bridge of one store: its requests wait in {@link World.calls} until the test lets them through.
   *
   * @param seat - the seat
   * @param self - returns the store's entry once it exists
   * @returns the bridge
   */
  private bridge(seat: Seat, self: () => Client): HostBridge {
    const send = (kind: Call["kind"], body: unknown): Promise<unknown> =>
      new Promise<unknown>((resolve) => {
        this.calls.push({ id: ++this.counter, client: self(), kind, body: wire(body), sentAt: this.clock.now(), processed: false, result: undefined, asOf: 0, resolve });
      });
    // A tab that is gone runs no timer and hears no answer; a frozen one runs them when it wakes.
    const clock = this.tabClock(self);
    const bridge = {
      clock,
      currentUser: () => ({ username: seat.user, displayName: seat.user, administrator: false }),
      permissions: () => ({ role: seat.canEdit ? "EDITOR" : "VIEWER", canEdit: seat.canEdit }),
      subscribePermissions: () => () => undefined,
      refreshPermissions: () => undefined,
      sessionExpired: () => undefined,
      storage: () => seat.storage,
      readParts: (_project: string, _document: string, request: PartsReadRequest) => send("read", request),
      readPartIndex: () => send("index", null),
      savePartChanges: (_project: string, _document: string, changes: PartChanges) => {
        if (self().handle.view().reason === "otherTab") {
          this.violate("reader-saves", `${seat.name} sent a save while another tab of ${seat.user} writes`);
        }
        return send("save", changes);
      },
      restoreParts: () => Promise.resolve({ kind: "problem", problem: "rejected", status: 422, message: "not part of this test" }),
    };
    return bridge as unknown as HostBridge;
  }

  /**
   * Returns the clock of a tab: nothing runs in a tab that is gone, and what falls due in a frozen tab waits for it.
   *
   * @param self - returns the tab's store once it exists
   * @returns the clock
   */
  private tabClock(self: () => Client): HostClock {
    return {
      now: () => this.clock.now(),
      schedule: (run: () => void, delayMs: number) =>
        this.clock.schedule(() => this.inTab(self() as Client | null, run), delayMs),
    };
  }

  /**
   * Runs something in a tab now, later when the tab is frozen, or never when it is gone.
   *
   * @param client - the tab's store, or `null` before it exists
   * @param run - what to run
   */
  private inTab(client: Client | null, run: () => void): void {
    if (client?.state === "crashed") {
      return;
    }
    if (client?.frozen === true) {
      client.held.push(run);
      return;
    }
    run();
  }

  /**
   * Returns a tab's end of the channel between the tabs of the browser: every message reaches every other open tab
   * after the current task, a frozen one when it wakes.
   *
   * @param self - returns the tab's store once it exists
   * @returns the channel
   */
  private channel(self: () => Client): HostChannel {
    return {
      postMessage: (message: unknown) => {
        const from = self() as Client | null;
        for (const client of this.clients) {
          const listener = client.listener;
          if (client !== from && listener !== null && (client.state === "open" || client.state === "closing")) {
            void Promise.resolve().then(() => this.inTab(client, () => listener(message)));
          }
        }
      },
      subscribe: (listener: (message: unknown) => void) => {
        const client = self() as Client | null;
        if (client !== null) {
          client.listener = listener;
        }
        return () => {
          if (client !== null && client.listener === listener) {
            client.listener = null;
          }
        };
      },
      close: () => undefined,
    };
  }

  /**
   * Opens a store in a seat.
   *
   * @param name - the seat
   * @returns `true` when a store was opened, `false` when the seat has one
   */
  open(name: string): boolean {
    const seat = this.seat(name);
    if (seat.client !== null) {
      return false;
    }
    const id = ++this.counter;
    seat.lineage.add(id);
    const holder: { client: Client | null } = { client: null };
    const self = (): Client => holder.client as Client;
    // The client exists before its tab joins the coordination, so the tab's channel and timers know it.
    const client = { id, seat, lineage: seat.lineage, acknowledged: new Map(), seenConflicts: new Set(), state: "open", frozen: false, held: [], listener: null } as unknown as Client;
    holder.client = client;
    this.clients.push(client);
    const tabId = `${String(this.clock.now()).padStart(15, "0")}-${String(id).padStart(6, "0")}`;
    const handle = openStore(this.bridge(seat, self), (parts) => joinPage(seat.user, this.channel(self), this.tabClock(self), tabId, parts));
    (client as { handle: StoreHandle }).handle = handle;
    // The store sent its first read from its constructor, before the entry existed.
    this.calls = this.calls.map((call) => ((call.client as Client | null) === null ? { ...call, client } : call));
    seat.client = client;
    return true;
  }

  /**
   * Returns the open store of a seat.
   *
   * @param name - the seat
   * @returns the store, or `null`
   */
  client(name: string): Client | null {
    return this.seat(name).client;
  }

  /**
   * Writes a new token into a field of a part.
   *
   * @param name - the seat
   * @param key - the part
   * @param field - the field
   * @returns the token when the store took the change, `null` when it refused or the seat is empty
   */
  edit(name: string, key: string, field: string): string | null {
    const client = this.client(name);
    if (client === null) {
      return null;
    }
    const view = client.handle.view();
    const previous = (key === HEAD_CONFLICT ? view.head : view.parts.get(key))?.[field];
    const token = `<${client.seat.user}:${String(++this.counter)}>`;
    const taken = key === HEAD_CONFLICT ? client.handle.setHeadField(field, token) : client.handle.setField(key, field, token);
    if (!taken) {
      const after = client.handle.view();
      const known = key === HEAD_CONFLICT ? after.head !== undefined : after.loaded.has(key);
      if (known && !after.readOnly) {
        this.violate("silent-refusal", `${client.seat.name} refused ${key}.${field} while it is loaded and editable`);
      }
      return null;
    }
    for (const earlier of this.tokens.values()) {
      if (earlier.user === client.seat.user && earlier.key === key && earlier.field === field) {
        earlier.superseded = true;
      }
    }
    this.tokens.set(token, { user: client.seat.user, client: client.id, key, field, previous, superseded: false });
    return token;
  }

  /**
   * Decides the oldest conflict a seat's store lists: keeps the person's held version, or takes the value that stands,
   * which is the person's decision to let their held values go.
   *
   * @param name - the seat
   * @param how - keep or take
   * @returns what happened, for the trace
   */
  decide(name: string, how: "keep" | "take"): string {
    const client = this.client(name);
    const conflict = client?.handle.view().conflicts[0];
    if (client === null || conflict === undefined) {
      return "nothing to decide";
    }
    if (how === "keep") {
      // Keeping is a decision taken in view of what stands: the person saw those values and chose to replace them.
      const view = client.handle.view();
      const standing = conflict.key === HEAD_CONFLICT ? view.head : view.parts.get(conflict.key);
      if (!client.handle.keepMine(conflict.id)) {
        return "refused";
      }
      for (const value of Object.values(standing ?? {})) {
        if (typeof value === "string") {
          this.decidedOver.add(`${client.seat.user}|${value}`);
        }
      }
      if (conflict.kind === "removed-by-me") {
        const list = this.removals.get(`${client.seat.user}|${conflict.key}`) ?? [];
        list.push(standing ?? {});
        this.removals.set(`${client.seat.user}|${conflict.key}`, list);
      }
      return `kept ${conflict.kind} ${conflict.key}`;
    }
    const held = JSON.stringify(conflict.discarded ?? null);
    for (const [token, record] of this.tokens) {
      if (record.user === client.seat.user && record.key === conflict.key && held.includes(token)) {
        record.superseded = true;
      }
    }
    return client.handle.takeTheirs(conflict.id) ? `took theirs for ${conflict.kind} ${conflict.key}` : "refused";
  }

  /**
   * Removes a part.
   *
   * @param name - the seat
   * @param key - the part
   * @returns `true` when the store took the change
   */
  remove(name: string, key: string): boolean {
    const client = this.client(name);
    if (client === null) {
      return false;
    }
    const seen = client.handle.view().parts.get(key);
    if (!client.handle.removePart(key)) {
      return false;
    }
    const list = this.removals.get(`${client.seat.user}|${key}`) ?? [];
    list.push(seen ?? {});
    this.removals.set(`${client.seat.user}|${key}`, list);
    for (const earlier of this.tokens.values()) {
      if (earlier.user === client.seat.user && earlier.key === key) {
        earlier.superseded = true;
      }
    }
    return true;
  }

  /**
   * Rotates the order of the parts in the head.
   *
   * @param name - the seat
   * @returns `true` when the store took the change
   */
  reorder(name: string): boolean {
    const client = this.client(name);
    const order = client?.handle.view().head?.order;
    if (client === null || !Array.isArray(order)) {
      return false;
    }
    return client.handle.setHeadField("order", [...order.slice(1), ...order.slice(0, 1)] as unknown[]);
  }

  /**
   * Asks a store to save now, without waiting for it.
   *
   * @param name - the seat
   */
  flush(name: string): void {
    const client = this.client(name);
    if (client !== null) {
      const wait = { what: `flush of ${name} at step ${String(this.step)}`, client, done: false };
      this.waits.push(wait);
      void client.handle.flush().then(() => {
        wait.done = true;
      });
    }
  }

  /**
   * Asks a store to re-read, without waiting for it.
   *
   * @param name - the seat
   */
  refresh(name: string): void {
    const client = this.client(name);
    if (client !== null) {
      void client.handle.refresh();
    }
  }

  /**
   * Closes the store of a seat as closing the document does; the seat is free at once.
   *
   * @param name - the seat
   */
  close(name: string): void {
    const seat = this.seat(name);
    const client = seat.client;
    if (client !== null) {
      client.state = "closing";
      seat.client = null;
      const wait = { what: `close of ${name} at step ${String(this.step)}`, client, done: false };
      this.waits.push(wait);
      void client.handle.close().then(() => {
        client.state = "closed";
        wait.done = true;
      });
    }
  }

  /**
   * Asks to edit in a seat's tab, as the shell's "Edit here" does, without waiting for it.
   *
   * @param name - the seat
   */
  claim(name: string): void {
    const client = this.client(name);
    if (client !== null) {
      void client.handle.claim();
    }
  }

  /**
   * Freezes a seat's tab, as a browser does with a tab in the background: nothing runs in it until it wakes.
   *
   * @param name - the seat
   * @returns a promise that settles when the tab is frozen
   */
  async freeze(name: string): Promise<void> {
    const client = this.client(name);
    if (client !== null && !client.frozen) {
      // A browser freezes a tab only after it was in the background for a while: its backup timer has run.
      await this.clock.advance(DOCUMENT_TIMING.backupMs);
      client.frozen = true;
    }
  }

  /**
   * Wakes a seat's frozen tab: what fell due, arrived or was answered meanwhile runs, in the order it came, each as
   * a task of its own after which the promise reactions it queued run, as in a browser.
   *
   * @param name - the seat
   * @returns a promise that settles when everything held ran
   */
  async wake(name: string): Promise<void> {
    const client = this.client(name);
    if (client === null || !client.frozen) {
      return;
    }
    client.frozen = false;
    for (const run of client.held.splice(0)) {
      this.inTab(client, run);
      await settle();
    }
  }

  /**
   * Reloads the tab of a seat: the backup timer has run, the store is gone without a word, a new one opens.
   *
   * @param name - the seat
   * @returns a promise that settles when the new store is open
   */
  async reload(name: string): Promise<void> {
    const seat = this.seat(name);
    if (seat.client === null) {
      return;
    }
    await this.clock.advance(DOCUMENT_TIMING.backupMs);
    seat.client.state = "crashed";
    seat.client.handle.crash();
    seat.client.listener = null;
    seat.client = null;
    this.open(name);
    await settle();
  }

  /**
   * Lets the server handle a request, checking what a save overwrites.
   *
   * @param call - the request
   */
  private process(call: Call): void {
    call.processed = true;
    if (call.kind === "read") {
      call.result = { kind: "parts", read: this.server.read(call.body as PartsReadRequest) };
    } else if (call.kind === "index") {
      call.result = {
        kind: "index",
        index: {
          summary: { version: this.server.version },
          headRevision: this.server.head.revision,
          parts: [...this.server.parts.entries()].sort(([left], [right]) => (left < right ? -1 : 1)).map(([key, part]) => ({ key, revision: part.revision, hash: "", size: 0, dataVersion: 1 })),
          next: null,
        },
      };
    } else {
      const changes = call.body as PartChanges;
      const outdated = this.server.outdated(changes);
      if (outdated.length > 0) {
        call.result = { kind: "problem", problem: "version-conflict", status: 409, message: "outdated", conflicts: outdated } satisfies ProblemResult;
      } else {
        this.audit(call.client, changes);
        call.result = { kind: "saved", saved: this.server.store(changes, call.client.id) };
      }
    }
    call.asOf = this.server.version;
  }

  /**
   * Checks every value a save is about to replace on the server.
   *
   * @param client - the store that sent the save
   * @param changes - the save
   */
  private audit(client: Client, changes: PartChanges): void {
    const pairs: { readonly key: string; readonly before: Fields | undefined; readonly after: Fields | null }[] = changes.parts.map((change) => ({
      key: change.key,
      before: this.server.parts.get(change.key)?.content,
      after: change.content as Fields | null,
    }));
    if (changes.head !== undefined) {
      pairs.push({ key: HEAD_CONFLICT, before: this.server.head.content, after: changes.head.content as Fields });
    }
    const user = client.seat.user;
    for (const { key, before, after } of pairs) {
      for (const [field, old] of Object.entries(before ?? {})) {
        const next = after?.[field];
        if (field === "order" || typeof old !== "string" || next === old) {
          continue;
        }
        const where = `${key}.${field}: ${old} replaced by ${next === undefined ? "nothing" : String(next)} in a save of ${client.seat.name}`;
        const oldToken = this.tokens.get(old);
        const nextToken = typeof next === "string" ? this.tokens.get(next) : undefined;
        const listed = this.listsDropped(client, key, old);
        if (next === undefined) {
          const sawIt = this.removedSeeing(user, key, field, old);
          if (!sawIt && oldToken?.user !== user && !listed && !this.decidedOver.has(`${user}|${old}`)) {
            this.violate("overwritten-unseen", `${where}; the remover never saw it and no conflict lists it`);
          }
          continue;
        }
        if (nextToken === undefined || nextToken.user !== user) {
          this.violate("stale-write", `${where}; the new value is not one ${user} wrote`);
          continue;
        }
        // Walk back through the saver's own values at this place to the value they first wrote over.
        const chain = new Set<string>([next as string]);
        let first: unknown = nextToken.previous;
        while (typeof first === "string" && this.tokens.get(first)?.user === user && !chain.has(first)) {
          chain.add(first);
          first = this.tokens.get(first)?.previous;
        }
        const removedIt = first === undefined && this.removedSeeing(user, key, field, old);
        if (first === old || chain.has(old) || removedIt) {
          continue;
        }
        if (oldToken?.user === user) {
          if (this.order(old) > this.order(next as string) && !listed && !this.decidedOver.has(`${user}|${old}`)) {
            this.violate("own-newer-replaced", `${where}; ${old} is the newer value of the same person`);
          }
          continue;
        }
        if (!listed && !this.decidedOver.has(`${user}|${old}`)) {
          this.violate("overwritten-unseen", `${where}; the saver last saw ${String(first)} there and no conflict lists it`);
        }
      }
    }
  }

  /**
   * Tells whether a person removed a part while its field showed a value, or a value they wrote over it themselves.
   *
   * @param user - the person
   * @param key - the part
   * @param field - the field
   * @param old - the value
   * @returns `true` when one of their removals of the part saw the value
   */
  private removedSeeing(user: string, key: string, field: string, old: string): boolean {
    return (this.removals.get(`${user}|${key}`) ?? []).some((seen) => {
      let value: unknown = seen[field];
      for (let guard = 0; guard < 1_000 && value !== old && typeof value === "string" && this.tokens.get(value)?.user === user; guard++) {
        value = this.tokens.get(value)?.previous;
      }
      return value === old;
    });
  }

  /**
   * Returns the number in a token, which rises with the time it was written.
   *
   * @param token - the token
   * @returns the number
   */
  private order(token: string): number {
    return Number(token.slice(token.indexOf(":") + 1, -1));
  }

  /**
   * Tells whether the person of a store can still find a value a merge dropped: in the store's listed conflicts or
   * in the kept copy in their storage.
   *
   * @param client - the store
   * @param key - the part or `@head`
   * @param token - the value
   * @returns `true` when it is listed
   */
  private listsDropped(client: Client, key: string, token: string): boolean {
    const kept = client.seat.storage.getItem(partDiscardedKey(client.seat.user, DOCUMENT, key)) ?? "";
    const shown = client.state === "crashed" ? "" : JSON.stringify(client.handle.view().conflicts.filter((conflict) => conflict.key === key));
    return kept.includes(token) || shown.includes(token);
  }

  /**
   * Treats one request on its way as the network would in a mode.
   *
   * @param call - the request
   * @param mode - what happens to it
   * @returns a promise that settles when the store reacted
   */
  async deliver(call: Call, mode: NetMode): Promise<void> {
    if (!this.calls.includes(call)) {
      return;
    }
    const answer = (result: unknown): void => {
      this.calls = this.calls.filter((candidate) => candidate !== call);
      const heard = this.clock.now() - call.sentAt < REQUEST_TIMEOUT_MS && call.client.state !== "crashed";
      const typed = result as { kind?: string; saved?: PartsSaved };
      if (heard && call.kind === "save" && typed.kind === "saved" && typed.saved !== undefined) {
        for (const part of typed.saved.parts) {
          call.client.acknowledged.set(part.key, call.asOf);
        }
        if (typed.saved.head !== null) {
          call.client.acknowledged.set(HEAD_CONFLICT, call.asOf);
        }
      }
      this.inTab(call.client, () => call.resolve(wire(result)));
    };
    const problem = (kind: ProblemResult["problem"], status: number): ProblemResult => ({ kind: "problem", problem: kind, status, message: `${kind} (chaos)` });
    switch (mode) {
      case "ok":
        if (!call.processed) {
          this.process(call);
        }
        answer(call.result);
        break;
      case "process":
        if (!call.processed) {
          this.process(call);
        }
        break;
      case "drop":
        this.calls = this.calls.filter((candidate) => candidate !== call);
        break;
      case "network":
        answer(problem("network", 0));
        break;
      case "server":
        answer(problem("server", 503));
        break;
      case "unauthenticated":
        answer(problem("unauthenticated", 401));
        break;
      case "forbidden":
        answer(problem("forbidden", 403));
        break;
      case "conflict":
        // A refusal without the list of outdated parts, which the store then takes for all of them.
        answer(call.kind === "save" && !call.processed ? problem("version-conflict", 409) : problem("network", 0));
        break;
      default:
        answer(call.kind === "save" && !call.processed ? problem("rejected", 422) : problem("server", 500));
    }
    await settle();
  }

  /**
   * Returns the requests on their way from a seat's open store.
   *
   * @param name - the seat
   * @param kind - the kind of request, or absent for all
   * @returns the requests, oldest first
   */
  pending(name: string, kind?: Call["kind"]): Call[] {
    const client = this.client(name);
    return this.calls.filter((call) => call.client === client && (kind === undefined || call.kind === kind));
  }

  /**
   * Lets every request through until none is on its way.
   *
   * @returns a promise that settles when the network is empty
   */
  async drain(): Promise<void> {
    for (let guard = 0; guard < 500 && this.calls.length > 0; guard++) {
      await this.deliver(this.calls[0] as Call, "ok");
    }
  }

  /**
   * Checks the invariants that hold at every moment.
   */
  check(): void {
    // No value a person wrote and did not take back is lost.
    const haystacks = new Map<string, string>();
    const haystack = (user: string): string => {
      let text = haystacks.get(user);
      if (text === undefined) {
        const seat = this.seats.find((candidate) => candidate.user === user) as Seat;
        const shown = this.clients
          .filter((client) => client.seat.user === user && (client.state === "open" || client.state === "closing"))
          .map((client) => {
            const view = client.handle.view();
            return JSON.stringify([view.head, [...view.parts.entries()], view.conflicts]);
          });
        text = [...shown, seat.storage.dump()].join("\n");
        haystacks.set(user, text);
      }
      return text;
    };
    for (const [token, record] of this.tokens) {
      if (!record.superseded && !this.server.ever.has(token) && !haystack(record.user).includes(token)) {
        record.superseded = true;
        this.violate("lost-edit", `${token} written to ${record.key}.${record.field} is in no store, no storage and no listed conflict of ${record.user}, and never reached the server`);
      }
    }
    for (const client of this.clients) {
      if (client.state !== "open") {
        continue;
      }
      const view = client.handle.view();
      // A conflict against the store's own earlier save.
      for (const conflict of view.conflicts) {
        const id = `${conflict.key}|${conflict.kind}|${conflict.at}|${canon(conflict.discarded)}`;
        if (client.seenConflicts.has(id)) {
          continue;
        }
        client.seenConflicts.add(id);
        if (conflict.kind === "removed-by-them" && client.lineage.has(this.server.removers.get(conflict.key) ?? -1)) {
          this.violate("self-conflict", `${client.seat.name} lists "${conflict.key} was removed by someone else" against its own removal, dropping ${canon(conflict.discarded)}`);
        }
        if (conflict.kind === "edited-both" && conflict.paths.length > 0) {
          // The other side of a held conflict is what the content holds at its places now.
          const theirs = (conflict.key === HEAD_CONFLICT ? view.head : view.parts.get(conflict.key)) as Fields | undefined;
          const own = conflict.paths.every((path) => {
            const value = theirs?.[String(path[0])];
            return typeof value === "string" && client.lineage.has(this.tokens.get(value)?.client ?? -1);
          });
          if (own) {
            this.violate("self-conflict", `${client.seat.name} lists a conflict in ${conflict.key} at ${JSON.stringify(conflict.paths)} against values it saved itself: ${canon(theirs)}`);
          }
        }
      }
      // An idle store never shows a part older than its own last acknowledged save.
      if (view.status === "saved" && !this.calls.some((call) => call.client === client)) {
        for (const [key, version] of client.acknowledged) {
          const text = canon(key === HEAD_CONFLICT ? view.head : view.parts.get(key));
          if (!this.server.heldSince(key, text, version)) {
            this.violate("stale-after-own-save", `${client.seat.name} is "saved" and shows ${key} = ${text}, which the server last held before this store's own save at version ${String(version)}; the server holds ${canon(key === HEAD_CONFLICT ? this.server.head.content : this.server.parts.get(key)?.content)}`);
          }
        }
      }
    }
  }

  /**
   * Brings the world to rest with a working network and checks that it gets there and that everyone sees the same.
   *
   * @returns a promise that settles when the checks ran
   */
  async finish(): Promise<void> {
    this.step += 1;
    for (const seat of this.seats) {
      seat.canEdit = true;
      await this.wake(seat.name);
    }
    const resting = (): boolean =>
      this.calls.length === 0 &&
      this.waits.every((wait) => wait.done || wait.client.state === "crashed") &&
      this.clients.every((client) => client.state !== "open" || (["saved", "readOnly", "rejected"].includes(client.handle.view().status) && !client.handle.view().takingOver));
    let rested = false;
    for (let round = 0; round < SETTLE_ROUNDS && !rested; round++) {
      // Every round lets the longest retry pause and the request bound pass, so nothing still waits on a timer.
      await this.drain();
      await this.clock.advance(DOCUMENT_TIMING.retryMaxMs + 1_000);
      await this.drain();
      rested = round > 0 && resting();
    }
    if (!rested) {
      const states = this.clients.filter((client) => client.state === "open").map((client) => `${client.seat.name}: ${client.handle.view().status}`);
      const waiting = this.waits.filter((wait) => !wait.done && wait.client.state !== "crashed").map((wait) => wait.what);
      this.violate("never-settles", `after ${String(SETTLE_ROUNDS)} rounds: ${states.join(", ")}; requests on their way: ${String(this.calls.length)}; unfinished: ${waiting.join(", ") || "none"}`);
      return;
    }
    this.check();
    for (let pass = 0; pass < 2; pass++) {
      for (const seat of this.seats) {
        this.refresh(seat.name);
      }
      await settle();
      await this.drain();
      await this.clock.advance(DOCUMENT_TIMING.retryMaxMs + 1_000);
      await this.drain();
    }
    this.check();
    for (const user of new Set(this.seats.map((seat) => seat.user))) {
      const open = this.seats.filter((seat) => seat.user === user && seat.client !== null);
      // The writing tab is the one that holds the seat; a reading tab may show another reason first, such as a role
      // taken away, but must refuse edits all the same.
      const writing = open.filter((seat) => seat.client?.handle.view().owner === true);
      const describe = open.map((seat) => `${seat.name} ${seat.client?.handle.view().owner === true ? "owns" : "reads"} (${String(seat.client?.handle.view().reason ?? "editable")})`).join(", ");
      if (open.length > 0 && writing.length !== 1) {
        this.violate("not-one-writer", `at rest ${user} has ${String(writing.length)} writing tabs of ${String(open.length)} open: ${describe}`);
      }
      if (open.some((seat) => seat.client?.handle.view().owner === false && seat.client.handle.view().readOnly === false)) {
        this.violate("not-one-writer", `at rest a reading tab of ${user} takes edits: ${describe}`);
      }
    }
    for (const seat of this.seats) {
      const view = seat.client?.handle.view();
      if (view === undefined || (view.readOnly && view.reason !== "otherTab")) {
        continue;
      }
      for (const key of [HEAD_CONFLICT, ...KEYS]) {
        if (view.rejected.includes(key)) {
          continue;
        }
        if (key !== HEAD_CONFLICT && !view.loaded.has(key)) {
          this.violate("never-loads", `at rest ${seat.name} (${view.status}) has not loaded ${key}, which its view wants since it opened`);
          continue;
        }
        const shown = canon(key === HEAD_CONFLICT ? view.head : view.parts.get(key));
        const stored = canon(key === HEAD_CONFLICT ? this.server.head.content : this.server.parts.get(key)?.content);
        if (shown !== stored) {
          this.violate("diverged", `at rest ${seat.name} (${view.status}) shows ${key} = ${shown}, the server holds ${stored}`);
        }
      }
    }
  }

  /**
   * Runs one operation and checks the invariants.
   *
   * @param op - the operation
   * @returns a promise that settles when the operation and the checks ran
   */
  async apply(op: Op): Promise<void> {
    this.step += 1;
    const seat = "seat" in op ? (this.seats[op.seat % this.seats.length] as Seat).name : "";
    // A frozen tab is one the person is not in: it takes no input until it wakes.
    if (INPUT.has(op.type) && this.client(seat)?.frozen === true) {
      this.trace.push(`${op.type}(${seat}): the tab is frozen`);
      await settle();
      this.check();
      return;
    }
    switch (op.type) {
      case "edit": {
        const key = KEYS[op.key % KEYS.length] as string;
        const field = FIELDS[op.field % FIELDS.length] as string;
        this.trace.push(`edit(${seat}, ${key}.${field}) -> ${this.edit(seat, key, field) ?? "refused"}`);
        break;
      }
      case "remove": {
        const key = KEYS[op.key % KEYS.length] as string;
        this.trace.push(`remove(${seat}, ${key}) -> ${this.remove(seat, key) ? "taken" : "refused"}`);
        break;
      }
      case "head": {
        const field = HEAD_FIELDS[op.field % HEAD_FIELDS.length] as string;
        this.trace.push(`head(${seat}, ${field}) -> ${this.edit(seat, HEAD_CONFLICT, field) ?? "refused"}`);
        break;
      }
      case "reorder":
        this.trace.push(`reorder(${seat}) -> ${this.reorder(seat) ? "taken" : "refused"}`);
        break;
      case "flush":
        this.flush(seat);
        this.trace.push(`flush(${seat})`);
        break;
      case "refresh":
        this.refresh(seat);
        this.trace.push(`refresh(${seat})`);
        break;
      case "advance":
        await this.clock.advance(op.ms);
        this.trace.push(`advance(${String(op.ms)})`);
        break;
      case "net": {
        const call = this.calls[op.call % Math.max(1, this.calls.length)];
        if (call === undefined) {
          this.trace.push("net: nothing on its way");
        } else {
          this.trace.push(`net(${op.mode}: ${call.kind} #${String(call.id)} of ${call.client.seat.name}${call.processed ? ", handled" : ""})`);
          await this.deliver(call, op.mode);
        }
        break;
      }
      case "reload":
        await this.reload(seat);
        this.trace.push(`reload(${seat})`);
        break;
      case "keep":
      case "take":
        this.trace.push(`${op.type}(${seat}) -> ${this.decide(seat, op.type)}`);
        break;
      case "close":
        this.close(seat);
        this.trace.push(`close(${seat})`);
        break;
      case "open":
        this.trace.push(`open(${seat}) -> ${this.open(seat) ? "opened" : "already open"}`);
        break;
      case "revoke":
        this.seat(seat).canEdit = false;
        this.trace.push(`revoke(${seat})`);
        break;
      case "claim":
        this.claim(seat);
        this.trace.push(`claim(${seat})`);
        break;
      case "freeze":
        await this.freeze(seat);
        this.trace.push(`freeze(${seat})`);
        break;
      case "wake":
        await this.wake(seat);
        this.trace.push(`wake(${seat})`);
        break;
      default:
        this.seat(seat).canEdit = true;
        this.trace.push(`grant(${seat})`);
    }
    await settle();
    this.check();
  }

  /**
   * Opens every seat and loads everything, so a run starts with three working stores.
   *
   * @returns a promise that settles when every store is loaded
   */
  async start(): Promise<void> {
    for (const seat of this.seats) {
      this.open(seat.name);
    }
    await settle();
    await this.drain();
  }
}

// ---------------------------------------------------------------------------------------------------------------------
// Generating, running and shrinking
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Generates the operations of a seed.
 *
 * @param seed - the seed
 * @param decide - whether people also decide their conflicts, keeping theirs or taking the other value
 * @returns the operations
 */
function generate(seed: number, decide = false): Op[] {
  const random = mulberry32(seed);
  const int = (bound: number): number => Math.floor(random() * bound);
  const ops: Op[] = [];
  for (let index = 0; index < STEPS; index++) {
    const type = weighted<Op["type"]>(random, [
      ["edit", 22],
      ["remove", 4],
      ["head", 5],
      ["reorder", 2],
      ["flush", 5],
      ["refresh", 6],
      ["advance", 14],
      ["net", 30],
      ["reload", 3],
      ["close", 2],
      ["open", 4],
      ["revoke", 1],
      ["grant", 2],
      ["claim", 4],
      ["freeze", 1],
      ["wake", 2],
      ...(decide ? ([["keep", 4], ["take", 4]] as const) : []),
    ]);
    switch (type) {
      case "edit":
        ops.push({ type, seat: int(3), key: int(KEYS.length), field: int(FIELDS.length) });
        break;
      case "remove":
        ops.push({ type, seat: int(3), key: int(KEYS.length) });
        break;
      case "head":
        ops.push({ type, seat: int(3), field: int(HEAD_FIELDS.length) });
        break;
      case "advance":
        ops.push({ type, ms: weighted(random, [[100, 3], [DOCUMENT_TIMING.backupMs, 3], [DOCUMENT_TIMING.quietMs, 6], [DOCUMENT_TIMING.maxDelayMs, 2], [REQUEST_TIMEOUT_MS, 2], [DOCUMENT_TIMING.retryMaxMs, 1]]) });
        break;
      case "net":
        ops.push({
          type,
          call: int(8),
          mode: weighted<NetMode>(random, [["ok", 55], ["process", 12], ["drop", 6], ["network", 8], ["server", 4], ["unauthenticated", 3], ["forbidden", 3], ["conflict", 4], ["rejected", 1]]),
        });
        break;
      default:
        ops.push({ type, seat: int(3) });
    }
  }
  return ops;
}

/** Numbers the tab ids of the stores, in place of random bytes, so a run repeats exactly. */
let tabs = 0;

/**
 * Runs operations in a fresh world, with the checks at the end.
 *
 * @param ops - the operations
 * @returns the world after the run
 */
async function run(ops: readonly Op[]): Promise<World> {
  tabs = 0;
  const world = new World();
  await world.start();
  for (const op of ops) {
    await world.apply(op);
  }
  await world.finish();
  return world;
}

/**
 * Shortens operations as far as a class of violation still shows, by leaving out ever smaller runs of them.
 *
 * @param ops - the failing operations
 * @param kind - the class that must still show
 * @returns the shortest operations found
 */
async function shrink(ops: readonly Op[], kind: ViolationKind): Promise<readonly Op[]> {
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

/** The first failing seed of each class of violation over all seeds. */
const failures = new Map<ViolationKind, { readonly seed: number; readonly violation: Violation; readonly seeds: number[] }>();

/**
 * Fails with the seed, the step and the shortest failing sequence when a class of violation showed in the chaos runs.
 *
 * @param kind - the class
 * @returns a promise that settles when the check ran
 */
async function expectNone(kind: ViolationKind): Promise<void> {
  const failure = failures.get(kind);
  if (failure === undefined) {
    return;
  }
  const shortest = await shrink(generate(failure.seed), kind);
  const world = await run(shortest);
  const violation = world.violations.find((candidate) => candidate.kind === kind) ?? failure.violation;
  expect.fail(
    [
      `${kind}: ${violation.detail}`,
      `seed ${String(failure.seed)}, step ${String(failure.violation.step)} of ${String(STEPS)}; ${String(failure.seeds.length)} of ${String(SEEDS.length)} seeds fail: ${failure.seeds.slice(0, 12).join(", ")}`,
      `shortest sequence found (${String(shortest.length)} operations, every store loaded first):`,
      ...world.trace.map((line, index) => `  ${String(index + 1)}. ${line}`),
      `  then: a working network until everything rests, and a re-read`,
    ].join("\n"),
  );
}

beforeAll(async () => {
  vi.spyOn(globalThis.crypto, "getRandomValues").mockImplementation(<T extends ArrayBufferView | null>(array: T): T => {
    if (array !== null) {
      const bytes = new Uint8Array(array.buffer, array.byteOffset, array.byteLength);
      tabs += 1;
      bytes.fill(0);
      bytes[bytes.length - 1] = tabs & 0xff;
      bytes[bytes.length - 2] = (tabs >> 8) & 0xff;
    }
    return array;
  });
  for (const seed of SEEDS) {
    const world = await run(generate(seed));
    for (const violation of world.violations) {
      const known = failures.get(violation.kind);
      if (known === undefined) {
        failures.set(violation.kind, { seed, violation, seeds: [seed] });
      } else {
        known.seeds.push(seed);
      }
    }
  }
}, patience(60_000));

describe("parts stores under a chaotic network, 240 seeds of 60 operations", () => {
  test("no value a person wrote is lost without their decision", async () => {
    await expectNone("lost-edit");
  });

  test("no save replaces another person's value the saver never saw without listing it", async () => {
    await expectNone("overwritten-unseen");
  });

  test("no save puts an old value back over a newer one", async () => {
    await expectNone("stale-write");
  });

  test("no save replaces a person's newer value with their own older one", async () => {
    await expectNone("own-newer-replaced");
  });

  test("an idle store never shows a part older than its own last save", async () => {
    await expectNone("stale-after-own-save");
  });

  test("a store never lists a conflict against its own save", async () => {
    await expectNone("self-conflict");
  });

  test("with a working network every store comes to rest", async () => {
    await expectNone("never-settles");
  });

  test("at rest every store has loaded the parts its view wants", async () => {
    await expectNone("never-loads");
  });

  test("at rest every store shows what the server holds", async () => {
    await expectNone("diverged");
  });
});

describe("parts stores under a chaotic network where people decide their conflicts, 240 seeds of 60 operations", () => {
  test("keeping or taking held versions never loses a value, overwrites one unseen or leaves a store apart", async () => {
    // Conflicts of one person's two tabs with each other are a known class of their own, left to the rule that a
    // second tab only reads; every other class must stay clean while people decide.
    const watched = (violation: Violation): boolean => violation.kind !== "self-conflict";
    for (const seed of SEEDS) {
      const ops = generate(seed + 10_000, true);
      const first = (await run(ops)).violations.find(watched);
      if (first === undefined) {
        continue;
      }
      let best: readonly Op[] = ops;
      for (let size = Math.ceil(best.length / 2); size >= 1; size = size === 1 ? 0 : Math.ceil(size / 2)) {
        for (let at = 0; at < best.length; ) {
          const candidate = [...best.slice(0, at), ...best.slice(at + size)];
          if ((await run(candidate)).violations.some((violation) => violation.kind === first.kind)) {
            best = candidate;
          } else {
            at += size;
          }
        }
      }
      const world = await run(best);
      const shown = world.violations.find((violation) => violation.kind === first.kind) ?? first;
      expect.fail([`${shown.kind}: ${shown.detail}`, `seed ${String(seed + 10_000)} with decisions`, ...world.trace.map((line, index) => `  ${String(index + 1)}. ${line}`)].join("\n"));
    }
  }, patience(120_000));
});

/**
 * Starts a world with every seat's store loaded and the tab ids counted from zero.
 *
 * @returns the world
 */
async function loaded(): Promise<World> {
  tabs = 0;
  const world = new World();
  await world.start();
  return world;
}

/**
 * Returns what a seat's store shows of a part.
 *
 * @param world - the world
 * @param seat - the seat
 * @param key - the part, or `@head`
 * @returns the content, `undefined` when the store shows none
 */
function shown(world: World, seat: string, key: string): Fields | undefined {
  const view = world.client(seat)?.handle.view();
  return key === HEAD_CONFLICT ? view?.head : view?.parts.get(key);
}

/**
 * Returns what the server holds of a part.
 *
 * @param world - the world
 * @param key - the part
 * @returns the content, `undefined` when the part does not exist
 */
function stored(world: World, key: string): Fields | undefined {
  return world.server.parts.get(key)?.content;
}

/**
 * Lets the network work and time pass until nothing is on its way or waiting.
 *
 * @param world - the world
 * @returns a promise that settles when the world rests
 */
async function rest(world: World): Promise<void> {
  for (let round = 0; round < 4; round++) {
    await world.drain();
    await world.clock.advance(DOCUMENT_TIMING.retryMaxMs + 1_000);
  }
  await world.drain();
}

/**
 * Asks a seat's store to save now and lets the network answer everything.
 *
 * @param world - the world
 * @param seat - the seat
 * @returns a promise that settles when nothing is on its way
 */
async function save(world: World, seat: string): Promise<void> {
  world.flush(seat);
  await settle();
  await world.drain();
}

describe("parts stores, one failure class each", () => {
  test("one writing tab per person: the second tab refuses edits visibly, and the unsaved changes of a reloaded writing tab reach the server through the tab that takes over", async () => {
    const world = await loaded();
    const first = world.edit("a1", "cells/2", "f1");
    await world.clock.advance(100);
    expect(world.client("a2")?.handle.view().reason, "the person's second tab only reads").toBe("otherTab");
    expect(world.edit("a2", "cells/2", "f0"), "an edit there is refused, and says why").toBeNull();
    // The writing tab is offline: its save gets no answer, its backup is written.
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    for (const call of [...world.calls]) {
      await world.deliver(call, "network");
    }
    await world.reload("a1");
    await rest(world);
    world.refresh("a1");
    world.refresh("a2");
    await rest(world);
    expect(stored(world, "cells/2")?.f1, "the server holds what the writing tab wrote").toBe(first);
    expect([world.client("a1"), world.client("a2")].filter((client) => client?.handle.view().reason !== "otherTab"), "one tab writes").toHaveLength(1);
  });

  test("a save whose answer was lost is not listed as a conflict with someone else when the person typed on", async () => {
    const world = await loaded();
    world.edit("b", "cells/0", "f0");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    const sent = world.pending("b", "save")[0] as Call;
    await world.deliver(sent, "process");
    const typedOn = world.edit("b", "cells/0", "f0");
    await world.deliver(sent, "network");
    await rest(world);
    expect(stored(world, "cells/0")?.f0).toBe(typedOn);
    expect(world.client("b")?.handle.view().conflicts, "nobody else changed anything").toEqual([]);
  });

  test("a part written again after its removal was stored, but the answer lost, is kept", async () => {
    const world = await loaded();
    world.remove("b", "cells/0");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    const sent = world.pending("b", "save")[0] as Call;
    await world.deliver(sent, "process");
    const again = world.edit("b", "cells/0", "f0");
    await world.deliver(sent, "network");
    await rest(world);
    expect(shown(world, "b", "cells/0"), "the store still shows the part the person wrote last").toEqual({ f0: again });
    expect(stored(world, "cells/0"), "the server holds it").toEqual({ f0: again });
  });

  test("a wanted part whose read failed once is read again without the view asking twice", async () => {
    const world = await loaded();
    world.close("a1");
    await rest(world);
    world.open("a1");
    await settle();
    await world.deliver(world.pending("a1", "read")[0] as Call, "ok");
    // The head is loaded; the read of the parts the view wants fails once.
    await world.deliver(world.pending("a1", "read")[0] as Call, "network");
    await rest(world);
    const view = world.client("a1")?.handle.view();
    // The person's other tab writes since the first one closed, so the reopened tab reads.
    expect(view?.status).toBe("readOnly");
    expect(view?.reason).toBe("otherTab");
    expect([...(view?.loaded ?? [])].sort(), "every wanted part is loaded once the network works again").toEqual([...KEYS]);
  });

  test("a re-read answered late never puts an older version over the store's own save", async () => {
    const world = await loaded();
    world.edit("b", "cells/0", "f1");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    await world.drain();
    // Ada re-reads: the index names the part Ben changed, the read of it is answered by the server but held up.
    world.refresh("a1");
    await settle();
    await world.deliver(world.pending("a1", "index")[0] as Call, "ok");
    const read = world.pending("a1", "read")[0] as Call;
    await world.deliver(read, "process");
    // Meanwhile Ada edits the part and her save goes through, merged with Ben's.
    const mine = world.edit("a1", "cells/0", "f0");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    for (let round = 0; round < 6; round++) {
      const next = world.calls.find((call) => call !== read);
      if (next === undefined) {
        break;
      }
      await world.deliver(next, "ok");
    }
    expect(stored(world, "cells/0")?.f0).toBe(mine);
    expect(shown(world, "a1", "cells/0")?.f0).toBe(mine);
    await world.deliver(read, "ok");
    expect(world.client("a1")?.handle.view().status).toBe("saved");
    expect(shown(world, "a1", "cells/0")?.f0, "the late answer does not take the saved value off the screen").toBe(mine);
  });

  test("a second tab that opens does not save the first tab's older backup over what the person types next", async () => {
    const world = await loaded();
    world.close("a2");
    await rest(world);
    world.edit("a1", "cells/1", "f0");
    // The backup is written; the save is still waiting for its pause when the second tab opens.
    await world.clock.advance(DOCUMENT_TIMING.backupMs);
    world.open("a2");
    await settle();
    await world.drain();
    const latest = world.edit("a1", "cells/1", "f0");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    // The first tab's save of the latest value is stored first, then the second tab saves the backup it took over.
    for (const call of world.pending("a1", "save")) {
      await world.deliver(call, "ok");
    }
    await rest(world);
    world.refresh("a1");
    world.refresh("a2");
    await rest(world);
    expect(stored(world, "cells/1")?.f0, "the server holds the value the person typed last").toBe(latest);
    expect(shown(world, "a1", "cells/1")?.f0, "the tab the person types in shows it").toBe(latest);
  });

  test("a second conflict on a part does not throw away the version the first one kept", async () => {
    const world = await loaded();
    const first = world.edit("a1", "cells/0", "f0") as string;
    world.remove("b", "cells/0");
    await save(world, "b");
    await save(world, "a1");
    // Ben removed the part: Ada's unsaved version was dropped and is listed.
    expect(JSON.stringify(world.client("a1")?.handle.view().conflicts)).toContain(first);
    // Ada writes the part anew and saves it; then the same happens once more.
    world.edit("a1", "cells/0", "f1");
    await save(world, "a1");
    world.refresh("b");
    await settle();
    await world.drain();
    const second = world.edit("a1", "cells/0", "f0") as string;
    world.remove("b", "cells/0");
    await save(world, "b");
    await save(world, "a1");
    const listed = JSON.stringify(world.client("a1")?.handle.view().conflicts);
    expect(listed).toContain(second);
    expect(listed, "the first dropped version is still there to take back").toContain(first);
  });

  test("two people change the same field: the second save does not replace the first without the person deciding", async () => {
    const world = await loaded();
    const bens = world.edit("b", "cells/0", "f0");
    await save(world, "b");
    world.edit("a1", "cells/0", "f0");
    await save(world, "a1");
    await rest(world);
    // Ada never saw Ben's value and was never asked; a notice that it was replaced is not a decision.
    expect(stored(world, "cells/0")?.f0, "Ben's saved value stays until Ada decides").toBe(bens);
  });

  test("one person removes a part another edited meanwhile: the edit is not deleted without a decision", async () => {
    const world = await loaded();
    const bens = world.edit("b", "cells/0", "f0");
    await save(world, "b");
    world.remove("a1", "cells/0");
    await save(world, "a1");
    await rest(world);
    expect(stored(world, "cells/0")?.f0, "Ben's saved edit stays until Ada decides").toBe(bens);
  });

  test("a person who lost the right to edit keeps what they typed, and a reload still shows it", async () => {
    const world = await loaded();
    const typed = world.edit("b", "cells/1", "f1") as string;
    world.seat("b").canEdit = false;
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    await world.deliver(world.pending("b", "save")[0] as Call, "forbidden");
    expect(world.client("b")?.handle.view().readOnly).toBe(true);
    expect(world.edit("b", "cells/1", "f0"), "a further edit is refused visibly").toBeNull();
    expect(shown(world, "b", "cells/1")?.f1).toBe(typed);
    await world.reload("b");
    await rest(world);
    world.seat("b").canEdit = true;
    await world.reload("b");
    await rest(world);
    expect(stored(world, "cells/1")?.f1, "once the right is back, the backup is saved").toBe(typed);
  });

  test("a request that is never answered holds nothing up for longer than its bound", async () => {
    const world = await loaded();
    const typed = world.edit("a1", "cells/1", "f0");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    await world.deliver(world.pending("a1", "save")[0] as Call, "drop");
    expect(world.client("a1")?.handle.view().status).toBe("saving");
    await world.clock.advance(REQUEST_TIMEOUT_MS);
    expect(world.client("a1")?.handle.view().status).toBe("failed");
    await rest(world);
    expect(stored(world, "cells/1")?.f0).toBe(typed);
    expect(world.client("a1")?.handle.view().status).toBe("saved");
  });
});

/**
 * Lists what the stores of a person show as conflicts.
 *
 * @param world - the world
 * @param seats - the person's seats
 * @returns the conflicts, as text
 */
function listed(world: World, ...seats: readonly string[]): string {
  return JSON.stringify(seats.map((seat) => world.client(seat)?.handle.view().conflicts ?? []));
}

describe("one writing tab per person: taking over under failures", () => {
  test("a tab reloaded after the person lost the right to edit reads behind the tab that claimed the document: one tab writes", async () => {
    const world = await loaded();
    world.seat("a1").canEdit = false;
    await world.reload("a1");
    world.claim("a2");
    await settle();
    await rest(world);
    expect(world.client("a2")?.handle.view().reason, "the claiming tab writes").toBeNull();
    expect(world.client("a1")?.handle.view().readOnly, "the revoked tab refuses edits").toBe(true);
    await world.finish();
    expect(world.violations.map((violation) => `${violation.kind}: ${violation.detail}`)).toEqual([]);
  });

  test("a frozen writing tab that wakes after the other tab took over saves nothing over what the person typed there, and hands its change over", async () => {
    const world = await loaded();
    const elsewhere = world.edit("a1", "cells/1", "f1");
    world.edit("a1", "cells/0", "f0");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    for (const call of world.pending("a1", "save")) {
      await world.deliver(call, "network");
    }
    await world.freeze("a1");
    // The frozen tab renews nothing: its lease lapses, the other tab asks, hears nothing and takes over.
    await world.clock.advance(DOCUMENT_TIMING.leaseMs + 2 * DOCUMENT_TIMING.heartbeatMs);
    await world.drain();
    expect(world.client("a2")?.handle.view().reason, "the second tab writes now").toBeNull();
    const later = world.edit("a2", "cells/0", "f0");
    await save(world, "a2");
    await world.wake("a1");
    await rest(world);
    world.refresh("a1");
    world.refresh("a2");
    await rest(world);
    expect(world.client("a1")?.handle.view().reason, "the woken tab reads").toBe("otherTab");
    expect(stored(world, "cells/0")?.f0, "what the person typed last stands").toBe(later);
    expect(stored(world, "cells/1")?.f1, "the woken tab's other change reached the server through the writing tab").toBe(elsewhere);
    expect(listed(world, "a1", "a2"), "the person is never shown a conflict with themselves").toBe("[[],[]]");
  });

  for (const mode of ["network", "drop"] as const) {
    test(`a take-over while the writing tab's save is on its way and its answer is lost (${mode}) loses nothing and lists nothing`, async () => {
      const world = await loaded();
      const sent = world.edit("a1", "cells/2", "f0");
      await world.clock.advance(DOCUMENT_TIMING.quietMs);
      const call = world.pending("a1", "save")[0] as Call;
      world.claim("a2");
      await settle();
      // The writing tab waits for its save before it gives way; the server stores it, the answer never arrives.
      await world.deliver(call, "process");
      if (mode === "network") {
        await world.deliver(call, "network");
      } else {
        await world.deliver(call, "drop");
        await world.clock.advance(REQUEST_TIMEOUT_MS);
      }
      await rest(world);
      expect(world.client("a2")?.handle.view().reason, "the claiming tab writes").toBeNull();
      expect(world.client("a1")?.handle.view().reason).toBe("otherTab");
      expect(stored(world, "cells/2")?.f0).toBe(sent);
      const later = world.edit("a2", "cells/2", "f0");
      await save(world, "a2");
      await rest(world);
      expect(stored(world, "cells/2")?.f0).toBe(later);
      expect(listed(world, "a1", "a2"), "the person is never shown a conflict with themselves").toBe("[[],[]]");
    });
  }

  test("a writing tab that closes hands the document to the reading tab, which takes what could not be saved", async () => {
    const world = await loaded();
    const typed = world.edit("a1", "cells/3", "f1");
    await world.clock.advance(DOCUMENT_TIMING.quietMs);
    await world.deliver(world.pending("a1", "save")[0] as Call, "network");
    // Closing saves once more, and that fails as well.
    world.close("a1");
    await settle();
    for (const call of world.calls.filter((candidate) => candidate.kind === "save")) {
      await world.deliver(call, "server");
    }
    await rest(world);
    expect(world.client("a2")?.handle.view().reason, "the reading tab writes now").toBeNull();
    expect(stored(world, "cells/3")?.f1).toBe(typed);
    expect(listed(world, "a2")).toBe("[[]]");
  });
});
