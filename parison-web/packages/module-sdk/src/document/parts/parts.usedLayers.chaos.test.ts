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
 * Seeded model test of layers the server does not let go because documents use their objects: two people rename, note,
 * add, move, delete and bring back layers, offline or not, while other documents start and stop using layers and the
 * network drops, repeats and reorders; the tabs reload with changes waiting.
 *
 * @remarks
 * The server is the model's: it stores a head whole, refuses an outdated one and one that drops a layer in use, and
 * names the layers. What has to hold:
 *
 * - A refusal changes the person's head by exactly the named layers (and the groups they lie in), at that moment.
 * - No save takes away a layer its sender did not delete.
 * - A layer in use never leaves the stored head.
 * - At the end everyone shows the stored head, every layer carries the last name Ada gave and the last note Ben gave,
 *   and it lacks exactly the layers somebody deleted; whoever deleted a layer that is there was told why, unless the
 *   other person worked in it at the same time, which keeps it by the merge.
 *
 * Everything is deterministic: a fixed list of seeds and a clock the test drives. A failure prints the seed and its
 * operations.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge, HostClock, HostLocks } from "../../contracts/host.ts";
import { HEAD_CONFLICT, type PartChanges, type PartsReadRequest } from "../../contracts/parts.ts";
import { DOCUMENT_TIMING, type ProblemResult } from "../../contracts/protocol.ts";
import type { ReferenceUser } from "../../contracts/references.ts";
import { patience } from "../../testing/patience.ts";
import { seedRange, seedsTitle } from "../../testing/seeds.ts";
import { REQUEST_TIMEOUT_MS } from "../store/bounded.ts";
import { PartsStore, type PartsLayerKept } from "./parts.ts";

/** How many seeds the long run takes. */
const SEED_COUNT = 600;

/** The seeds of the runs: 1 to {@link SEED_COUNT} in the long run, the first 60 of them in the gate. */
const SEEDS = seedRange(1, SEED_COUNT, 60);

/** The operations of one run. */
const STEPS = 60;

/** A stored layer. Ada alone gives names and Ben alone notes, so the last word on each is known. */
interface Layer {
  readonly id: string;
  readonly name: string;
  readonly note: string;
  readonly layers?: readonly Layer[];
}

/** A head with its tree of layers, and a property that has nothing to do with them. */
interface Head {
  readonly title: string;
  readonly layers: readonly Layer[];
}

/**
 * Returns a seeded generator of numbers in [0, 1).
 *
 * @param seed - the seed
 * @returns the generator
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

/** Lets promise reactions run. */
async function settle(): Promise<void> {
  for (let turn = 0; turn < 40; turn++) {
    await Promise.resolve();
  }
}

/** A clock the test moves. */
class FakeClock implements HostClock {
  private time = Date.UTC(2026, 0, 1);
  private timers: { readonly at: number; readonly order: number; readonly run: () => void }[] = [];
  private order = 0;

  /**
   * Returns the time.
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
      this.timers = this.timers.filter((each) => each !== timer);
    };
  }

  /**
   * Moves the time and runs what falls due.
   *
   * @param ms - how far
   */
  async advance(ms: number): Promise<void> {
    const target = this.time + ms;
    for (let guard = 0; guard < 5000; guard++) {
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

/** A browser storage in memory. */
class MemoryStorage {
  private readonly items = new Map<string, string>();
  get length(): number {
    return this.items.size;
  }
  /**
   * Returns a key by index.
   *
   * @param index - the index
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
  }
  /**
   * Reads an item.
   *
   * @param key - the key
   * @returns the value, or `null`
   */
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  /**
   * Writes an item.
   *
   * @param key - the key
   * @param value - the value
   */
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }
  /**
   * Removes an item.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    this.items.delete(key);
  }
  /** Removes everything. */
  clear(): void {
    this.items.clear();
  }
}

/** Web Locks of one browser: a lock is held until its request settles or its tab ends; who waits gets it then. */
class Locks {
  private readonly held = new Map<string, () => void>();
  private readonly waiting = new Map<string, (() => void)[]>();

  /**
   * Requests a lock, only ever as the parts store does.
   *
   * @param name - the lock
   * @param options - whether a taken lock answers `null` at once
   * @param run - runs while the lock is held
   * @returns what `run` returns
   */
  async request<T>(name: string, options: { readonly ifAvailable?: boolean }, run: (lock: unknown) => Promise<T>): Promise<T> {
    while (this.held.has(name)) {
      if (options.ifAvailable === true) {
        return run(null);
      }
      await new Promise<void>((resolve) => this.waiting.set(name, [...(this.waiting.get(name) ?? []), resolve]));
    }
    const letGo = (): void => {
      if (this.held.get(name) === letGo) {
        this.held.delete(name);
        const waiting = this.waiting.get(name) ?? [];
        this.waiting.delete(name);
        waiting.forEach((resolve) => {
          resolve();
        });
      }
    };
    this.held.set(name, letGo);
    try {
      return await run({ name });
    } finally {
      letGo();
    }
  }

  /** Lets every lock go, as the browser does when a tab ends; a person has one tab here. */
  release(): void {
    [...this.held.values()].forEach((letGo) => {
      letGo();
    });
  }
}

/**
 * Lists every layer of a tree with the group it lies in, groups before what they hold.
 *
 * @param layers - the tree
 * @param parent - the group the layers lie in
 * @returns the layers
 */
function flat(layers: readonly Layer[], parent: string | null = null): { readonly layer: Layer; readonly parent: string | null }[] {
  return layers.flatMap((layer) => [{ layer, parent }, ...flat(layer.layers ?? [], layer.id)]);
}

/**
 * Changes one layer of a tree.
 *
 * @param layers - the tree
 * @param id - the layer
 * @param change - the change; `null` removes it
 * @returns the new tree
 */
function mapLayer(layers: readonly Layer[], id: string, change: (layer: Layer) => Layer | null): Layer[] {
  return layers.flatMap((layer) => {
    if (layer.id === id) {
      const next = change(layer);
      return next === null ? [] : [next];
    }
    return [layer.layers === undefined ? layer : { ...layer, layers: mapLayer(layer.layers, id, change) }];
  });
}

/**
 * Puts a layer into a group, or the map.
 *
 * @param layers - the tree
 * @param parent - the group, or `null`
 * @param index - the index
 * @param layer - the layer
 * @returns the new tree
 */
function insertInto(layers: readonly Layer[], parent: string | null, index: number, layer: Layer): Layer[] {
  if (parent !== null) {
    return mapLayer(layers, parent, (group) => ({ ...group, layers: insertInto(group.layers ?? [], null, index, layer) }));
  }
  const at = Math.min(index, layers.length);
  return [...layers.slice(0, at), layer, ...layers.slice(at)];
}

/**
 * Writes a value with sorted properties, to compare two.
 *
 * @param value - the value
 * @returns the text
 */
function canonical(value: unknown): string {
  return JSON.stringify(value, (_key, each: unknown) =>
    typeof each === "object" && each !== null && !Array.isArray(each) ? Object.fromEntries(Object.entries(each).sort(([left], [right]) => (left < right ? -1 : 1))) : each) ?? "";
}

/**
 * Returns a document that uses a layer.
 *
 * @param layer - the layer
 * @returns the document
 */
function userOf(layer: string): ReferenceUser {
  return { id: `doc-${layer}`, module: "acme.npc", type: "npc", name: `Uses ${layer}`, location: "" };
}

/** One operation of a run. */
type Op =
  | { readonly type: "edit" | "add" | "remove" | "move" | "undo"; readonly who: number; readonly pick: number; readonly where: number }
  | { readonly type: "title" | "reload" | "reopen" | "flush" | "refresh"; readonly who: number }
  | { readonly type: "use" | "release"; readonly pick: number }
  | { readonly type: "net"; readonly mode: "ok" | "drop" | "network" | "process" }
  | { readonly type: "advance"; readonly ms: number };

/** One person with their browser and what the model knows of them. */
interface Person {
  readonly user: string;
  readonly storage: MemoryStorage;
  readonly locks: Locks;
  store: PartsStore<Head, never>;
  /** Everything the person ever deleted, brought back or not: a save on its way may still carry it. */
  readonly tried: Set<string>;
  /** The stores of tabs that were reloaded. */
  readonly gone: Set<PartsStore<Head, never>>;
  /** The layers the person deleted and did not bring back. */
  readonly deleted: Set<string>;
  /** What the person deleted, to bring it back. */
  readonly bin: { readonly layer: Layer; readonly parent: string | null }[];
  /** The layers the person wrote in, put something into or took something out of, with the groups around them and what they held. */
  readonly touched: Set<string>;
  /** The layers the person was told about: they stay, because they are in use or someone changed them. */
  readonly told: Set<string>;
  /** The layers in places held for the person that took the saved version: a deletion of them may not stand. */
  readonly letGo: Set<string>;
  /** The last word of the person on each layer: Ada's name, Ben's note. */
  readonly word: Map<string, string>;
  /** The person's words on layers they deleted: they count again when the layer stays or comes back. */
  readonly wordGone: Map<string, string>;
}

/** One request on its way. */
interface Call {
  readonly person: Person;
  /** The store that asked; an answer for a store that is gone goes nowhere. */
  readonly store: () => PartsStore<Head, never>;
  readonly kind: "read" | "save" | "index";
  readonly body: unknown;
  readonly resolve: (result: unknown) => void;
  /** When it was made: an answer after the store's bound is ignored. */
  readonly at: number;
  processed: boolean;
  result: unknown;
}

/** The server, the network, two people and the model of one run. */
class World {
  readonly clock = new FakeClock();
  head: { content: Head; revision: number } = {
    content: {
      title: "t0",
      layers: [
        { id: "a", name: "a0", note: "" },
        { id: "g", name: "g0", note: "", layers: [{ id: "b", name: "b0", note: "" }, { id: "h", name: "h0", note: "", layers: [{ id: "c", name: "c0", note: "" }, { id: "d", name: "d0", note: "" }] }] },
        { id: "e", name: "e0", note: "" },
        { id: "f", name: "f0", note: "" },
      ],
    },
    revision: 1,
  };
  readonly used = new Set<string>();
  /** Every layer that was ever stored. */
  readonly ever = new Set<string>(flat(this.head.content.layers).map(({ layer }) => layer.id));
  calls: Call[] = [];
  readonly people: Person[];
  readonly violations: string[] = [];
  /** Layers one person deleted and the other brought back at the same time: both ends are right. */
  readonly either = new Set<string>();
  refusals = 0;
  private counter = 0;

  /** Opens a tab for each person. */
  constructor() {
    this.people = ["ada", "ben"].map((user) => {
      const person = { user, storage: new MemoryStorage(), locks: new Locks(), gone: new Set(), tried: new Set<string>(), touched: new Set<string>(), deleted: new Set<string>(), bin: [], told: new Set<string>(), letGo: new Set<string>(), word: new Map<string, string>(), wordGone: new Map<string, string>() } as unknown as Person;
      person.store = this.open(person);
      return person;
    });
  }

  /**
   * Opens a tab.
   *
   * @param person - whose
   * @returns its store
   */
  private open(person: Person): PartsStore<Head, never> {
    const holder: { store: PartsStore<Head, never> | null } = { store: null };
    const send = (kind: Call["kind"], body: unknown): Promise<unknown> =>
      new Promise((resolve) => {
        this.calls.push({ person, store: () => holder.store as PartsStore<Head, never>, kind, body: JSON.parse(JSON.stringify(body)) as unknown, resolve, at: this.clock.now(), processed: false, result: undefined });
      });
    // The timers of a tab end with it.
    const clock: HostClock = {
      now: () => this.clock.now(),
      schedule: (action, delayMs) =>
        this.clock.schedule(() => {
          if (holder.store === null || !person.gone.has(holder.store)) {
            action();
          }
        }, delayMs),
    };
    const bridge = {
      clock,
      currentUser: () => ({ username: person.user, displayName: person.user, administrator: false }),
      permissions: () => ({ role: "EDITOR", canEdit: true }),
      subscribePermissions: () => () => undefined,
      refreshPermissions: () => undefined,
      sessionExpired: () => undefined,
      storage: () => person.storage,
      locks: () => person.locks as unknown as HostLocks,
      readParts: (_project: string, _document: string, request: PartsReadRequest) => send("read", request),
      readPartIndex: () => send("index", null),
      savePartChanges: (_project: string, _document: string, changes: PartChanges) => send("save", changes),
      restoreParts: () => Promise.resolve({ kind: "problem", problem: "rejected", status: 422, message: "not here" }),
    } as unknown as HostBridge;
    const store = new PartsStore<Head, never>(bridge, "project", "map");
    holder.store = store;
    store.onLayersKept((layers) => this.kept(person, store, layers));
    return store;
  }

  /**
   * Notes the layers a person is told about.
   *
   * @param person - the person
   * @param store - the store that tells
   * @param layers - the layers that stayed
   */
  private kept(person: Person, store: PartsStore<Head, never>, layers: readonly PartsLayerKept[]): void {
    for (const { id, documents, content } of layers) {
      if (store === person.store && !person.deleted.has(id) && !person.told.has(id) && !this.either.has(id)) {
        this.violations.push(`told-wrongly: ${person.user} hears that ${id} stays and did not delete it`);
      }
      if (documents.length === 0 || (content as Layer).id !== id) {
        this.violations.push(`told-nothing: ${person.user} hears no reason for ${id}`);
      }
      person.told.add(id);
      if (store !== person.store) {
        // A closed tab hears it, but its backup may ask again once nothing uses the layer any more.
        this.either.add(id);
      }
      this.regain(person, id);
    }
    // The groups that hold them are back as well: they carry what the person is told about.
    for (const { layer } of flat((store.getSnapshot().head as Head).layers)) {
      if (flat(layer.layers ?? []).some((inner) => layers.some(({ id }) => id === inner.layer.id))) {
        person.deleted.delete(layer.id);
        if (store !== person.store) {
          this.either.add(layer.id);
        }
      }
    }
  }

  /**
   * Notes that a person works in a layer: what they deleted around it before, in a tab that is closed and whose
   * backup is not taken yet, no longer stands against that later word.
   *
   * @param person - the person
   * @param all - the layers the person sees
   * @param id - the layer
   */
  private workedIn(person: Person, all: readonly { readonly layer: Layer }[], id: string): void {
    for (const { layer } of all) {
      const inside = flat([layer]).map((each) => each.layer.id);
      if (inside.includes(id) && person.deleted.has(layer.id)) {
        for (const each of inside) {
          person.deleted.delete(each);
          this.either.add(each);
        }
      }
    }
  }

  /**
   * Notes that a layer a person deleted is in their head again, with their word on it.
   *
   * @param person - the person
   * @param id - the layer
   */
  private regain(person: Person, id: string): void {
    person.deleted.delete(id);
    const word = person.wordGone.get(id);
    if (word !== undefined) {
      person.word.set(id, word);
      person.wordGone.delete(id);
    }
  }

  /**
   * Hands the oldest request to the server and, unless dropped, its answer to the store.
   *
   * @param mode - what the network does
   */
  async deliver(mode: "ok" | "drop" | "network" | "process"): Promise<void> {
    const call = this.calls[0];
    if (call === undefined) {
      return;
    }
    this.calls = this.calls.slice(1);
    if (call.person.gone.has(call.store())) {
      // The tab that asked is gone: the request may still reach the server, its answer reaches nobody.
      if (mode !== "network" && !call.processed) {
        this.process(call);
      }
      return;
    }
    if (mode === "process" || mode === "drop") {
      if (!call.processed) {
        this.process(call);
      }
      if (mode === "process") {
        // The answer comes later: it moves to the end.
        this.calls.push(call);
      } else {
        call.resolve({ kind: "problem", problem: "network", status: 0, message: "lost" } satisfies ProblemResult);
      }
      await settle();
      return;
    }
    if (mode === "network" && !call.processed) {
      call.resolve({ kind: "problem", problem: "network", status: 0, message: "offline" } satisfies ProblemResult);
      await settle();
      return;
    }
    if (!call.processed) {
      this.process(call);
    }
    const result = JSON.parse(JSON.stringify(call.result)) as { readonly usedLayers?: readonly { readonly layer: string }[] };
    const store = call.store();
    const before = store.getSnapshot().head;
    const live = store === call.person.store && this.clock.now() - call.at < REQUEST_TIMEOUT_MS;
    call.resolve(result);
    await settle();
    if (live && before !== undefined && result.usedLayers !== undefined) {
      this.refusals++;
      this.checkRefusal(call.person, before, store.getSnapshot().head as Head, result.usedLayers.map(({ layer }) => layer));
    }
  }

  /**
   * Checks that a refusal brought back the named layers and changed nothing else.
   *
   * @param person - whose save was refused
   * @param before - their head before the answer
   * @param after - their head after it
   * @param named - the layers the server named
   */
  private checkRefusal(person: Person, before: Head, after: Head, named: readonly string[]): void {
    const was = new Set(flat(before.layers).map(({ layer }) => layer.id));
    const now = flat(after.layers);
    const missing = named.filter((id) => !now.some(({ layer }) => layer.id === id));
    if (missing.length > 0) {
      this.violations.push(`not-back: ${person.user}'s head lacks ${missing.join(",")} after the refusal`);
    }
    const untold = named.filter((id) => !was.has(id) && !person.told.has(id));
    if (untold.length > 0) {
      this.violations.push(`untold: ${person.user} does not hear why ${untold.join(",")} stays`);
    }
    // Taking out what came back gives the head from before again: nothing else moved or changed.
    let rest: Layer[] = [...after.layers];
    const back = now.filter(({ layer }) => !was.has(layer.id)).map(({ layer }) => layer);
    for (const layer of back) {
      const inside = flat([layer]).map((each) => each.layer.id);
      if (!inside.some((id) => named.includes(id)) && !now.some((each) => named.includes(each.layer.id) && flat([each.layer]).some((inner) => inner.layer.id === layer.id))) {
        this.violations.push(`unnamed-back: ${layer.id} came back to ${person.user} and nobody named it`);
      }
      rest = mapLayer(rest, layer.id, () => null);
    }
    if (canonical({ ...after, layers: rest }) !== canonical(before)) {
      this.violations.push(`changed-more: the refusal turned ${canonical(before)} into ${canonical(after)}`);
    }
  }

  /**
   * Handles a request as the real server does.
   *
   * @param call - the request
   */
  private process(call: Call): void {
    call.processed = true;
    if (call.kind === "index") {
      call.result = { kind: "index", index: { summary: {}, headRevision: this.head.revision, parts: [], next: null } };
      return;
    }
    if (call.kind === "read") {
      const request = call.body as PartsReadRequest;
      call.result = { kind: "parts", read: { summary: {}, dataVersion: 1, head: request.head ? { content: this.head.content, revision: this.head.revision } : null, parts: [], absent: request.keys, omitted: [] } };
      return;
    }
    const { head } = call.body as PartChanges;
    if (head === undefined) {
      call.result = { kind: "saved", saved: { summary: {}, headRevision: this.head.revision, head: null, parts: [] } };
      return;
    }
    if (head.baseRevision !== this.head.revision) {
      call.result = { kind: "problem", problem: "version-conflict", status: 409, message: "outdated", conflicts: [HEAD_CONFLICT] } satisfies ProblemResult;
      return;
    }
    const next = head.content as Head;
    const ids = flat(next.layers).map(({ layer }) => layer.id);
    if (new Set(ids).size !== ids.length) {
      this.violations.push(`twice: ${call.person.user} saved ${ids.join(",")}`);
    }
    const gone = flat(this.head.content.layers).map(({ layer }) => layer.id).filter((id) => !ids.includes(id));
    const used = gone.filter((id) => this.used.has(id));
    if (used.length > 0) {
      call.result = { kind: "problem", problem: "rejected", status: 409, message: "in use", usedLayers: used.map((layer) => ({ kind: "objects", layer, documents: [userOf(layer)] })) } satisfies ProblemResult;
      return;
    }
    for (const id of gone) {
      if (!call.person.tried.has(id)) {
        this.violations.push(`lost-layer: ${call.person.user}'s save dropped ${id}, which they never deleted`);
      }
    }
    ids.forEach((id) => this.ever.add(id));
    this.head = { content: next, revision: this.head.revision + 1 };
    call.result = { kind: "saved", saved: { summary: {}, headRevision: this.head.revision, head: next, parts: [] } };
  }

  /**
   * Runs one operation.
   *
   * @param op - the operation
   */
  async apply(op: Op): Promise<void> {
    switch (op.type) {
      case "net":
        await this.deliver(op.mode);
        return;
      case "advance":
        await this.clock.advance(op.ms);
        return;
      case "use": {
        // Only an object that is stored can be used, and a group holds none.
        const stored = flat(this.head.content.layers).filter(({ layer }) => layer.layers === undefined);
        this.used.add((stored[op.pick % Math.max(1, stored.length)] ?? { layer: { id: "none" } }).layer.id);
        return;
      }
      case "release":
        this.used.delete([...this.used][op.pick % Math.max(1, this.used.size)] ?? "");
        return;
      case "flush":
        void (this.people[op.who] as Person).store.flush();
        await settle();
        return;
      case "refresh":
        void (this.people[op.who] as Person).store.refresh();
        await settle();
        return;
      case "reload":
      case "reopen":
        await this.reload(this.people[op.who] as Person, op.type === "reload");
        return;
      default:
        this.edit(op);
    }
  }

  /**
   * Opens the document anew, with whatever waits in the browser's storage.
   *
   * @param person - the person
   * @param gone - whether the tab was reloaded, so that no answer reaches it any more; otherwise the person went to
   *   another page of it and back
   */
  async reload(person: Person, gone: boolean): Promise<void> {
    // A deletion on its way that the person undid meanwhile may still arrive, and nothing is left to undo it there.
    for (const call of this.calls.filter((each) => each.person === person && each.kind === "save")) {
      const sent = new Set(flat(((call.body as PartChanges).head?.content as Head | undefined)?.layers ?? []).map(({ layer }) => layer.id));
      for (const { layer } of flat(person.store.getSnapshot().head?.layers ?? [])) {
        if (sent.size > 0 && !sent.has(layer.id) && person.tried.has(layer.id)) {
          this.either.add(layer.id);
        }
      }
    }
    if (gone) {
      // The backup timer has run; the store ends without a word, and its request may still arrive.
      await this.clock.advance(DOCUMENT_TIMING.backupMs);
      person.gone.add(person.store);
      person.locks.release();
    } else {
      void person.store.close();
    }
    await settle();
    person.store = this.open(person);
    await settle();
  }

  /**
   * Makes one change in a person's head.
   *
   * @param op - the change
   */
  private edit(op: Extract<Op, { readonly who: number }>): void {
    const person = this.people[op.who] as Person;
    const head = person.store.getSnapshot().head;
    if (head === undefined || person.store.getSnapshot().readOnly !== null) {
      return;
    }
    const count = ++this.counter;
    if (op.type === "title") {
      if (op.who === 0) {
        person.store.editHead((current) => ({ ...current, title: `t${String(count)}` }));
      }
      return;
    }
    if (!("pick" in op)) {
      return;
    }
    const all = flat(head.layers);
    const chosen = all[op.pick % Math.max(1, all.length)];
    const groups = all.filter(({ layer }) => layer.layers !== undefined).map(({ layer }) => layer.id);
    const parent = op.where % (groups.length + 1) === 0 ? null : (groups[(op.where % (groups.length + 1)) - 1] ?? null);
    const touch = (...roots: readonly (string | null | undefined)[]): void => {
      for (const { layer } of all) {
        const inside = flat([layer]).map((each) => each.layer.id);
        if (roots.some((root) => root !== null && root !== undefined && inside.includes(root))) {
          inside.forEach((id) => person.touched.add(id));
        }
      }
    };
    const write = (layers: readonly Layer[]): boolean => person.store.editHead((current) => ({ ...current, layers }));
    switch (op.type) {
      case "edit":
        if (chosen !== undefined) {
          touch(chosen.layer.id);
          this.workedIn(person, all, chosen.layer.id);
          const word = `${person.user}${String(count)}`;
          write(mapLayer(head.layers, chosen.layer.id, (layer) => ({ ...layer, [op.who === 0 ? "name" : "note"]: word })));
          person.word.set(chosen.layer.id, word);
        }
        return;
      case "add":
        touch(parent);
        write(insertInto(head.layers, parent, op.where, { id: `L${String(count)}`, name: "", note: "", ...(op.where % 3 === 0 ? { layers: [] } : {}) }));
        return;
      case "move":
        if (chosen !== undefined && !flat([chosen.layer]).some(({ layer }) => layer.id === parent)) {
          touch(chosen.layer.id, parent);
          this.workedIn(person, all, chosen.layer.id);
          write(insertInto(mapLayer(head.layers, chosen.layer.id, () => null), parent, op.where, chosen.layer));
        }
        return;
      case "remove":
        if (chosen !== undefined) {
          touch(chosen.layer.id);
          write(mapLayer(head.layers, chosen.layer.id, () => null));
          person.bin.push(chosen);
          for (const { layer } of flat([chosen.layer])) {
            person.deleted.add(layer.id);
            person.tried.add(layer.id);
            const word = person.word.get(layer.id);
            if (word !== undefined) {
              person.wordGone.set(layer.id, word);
              person.word.delete(layer.id);
            } else {
              // The other person's work kept it once, as they had it: an earlier word on it went with the first deletion.
              person.wordGone.delete(layer.id);
            }
            person.told.delete(layer.id);
            person.letGo.delete(layer.id);
          }
        }
        return;
      case "undo": {
        const last = person.bin.at(-1);
        // As an undo of a deletion: the layer comes back as it was, unless any of it is there already.
        if (last !== undefined && !flat([last.layer]).some(({ layer }) => all.some((each) => each.layer.id === layer.id))) {
          person.bin.pop();
          touch(last.parent);
          write(insertInto(head.layers, last.parent !== null && groups.includes(last.parent) ? last.parent : null, op.where, last.layer));
          for (const { layer } of flat([last.layer])) {
            for (const each of this.people) {
              if (each !== person && each.deleted.has(layer.id)) {
                each.deleted.delete(layer.id);
                this.either.add(layer.id);
              }
              if (each === person) {
                this.regain(each, layer.id);
              }
              // It comes back as this person saw it last, without what the other one wrote meanwhile.
              if ((each.user === "ada" ? layer.name : layer.note) !== each.word.get(layer.id)) {
                each.word.delete(layer.id);
              }
            }
          }
        }
        return;
      }
      default:
    }
  }

  /** Takes the other side of everything held, as a person who lets the saved version stand. */
  private settleHeld(): void {
    for (const person of this.people) {
      for (const conflict of person.store.getSnapshot().conflicts) {
        // The person sees what is held there and lets it go: what they wrote, or that they deleted it.
        const places = new Set(conflict.paths.flat().flatMap((segment) => (typeof segment === "object" ? [segment.id] : [])));
        for (const { layer } of flat((person.store.getSnapshot().head as Head).layers).filter((each) => places.has(each.layer.id)).flatMap((each) => flat([each.layer]))) {
          person.letGo.add(layer.id);
        }
        for (const [id, word] of [...person.word]) {
          if (canonical(conflict.discarded).includes(`"${word}"`)) {
            person.word.delete(id);
          }
        }
        person.store.takeTheirs(conflict.id);
      }
    }
  }

  /** Lets everything through and reads again until all is quiet. */
  async rest(): Promise<void> {
    for (let round = 0; round < 10; round++) {
      for (let guard = 0; guard < 200 && this.calls.length > 0; guard++) {
        await this.deliver("ok");
      }
      this.settleHeld();
      for (const person of this.people) {
        void person.store.flush();
      }
      await this.clock.advance(20_000);
      for (const person of this.people) {
        void person.store.refresh();
      }
      await settle();
    }
    for (let guard = 0; guard < 200 && this.calls.length > 0; guard++) {
      await this.deliver("ok");
    }
  }

  /** Checks at rest that the stored head is what both people made of it. */
  checkRest(): void {
    const stored = new Map(flat(this.head.content.layers).map(({ layer }) => [layer.id, layer]));
    for (const person of this.people) {
      const snapshot = person.store.getSnapshot();
      if (snapshot.status !== "saved" || canonical(snapshot.head) !== canonical(this.head.content)) {
        this.violations.push(`diverged: ${person.user} (${snapshot.status}, ${snapshot.message ?? ""}) shows ${canonical(snapshot.head)}, stored is ${canonical(this.head.content)}`);
      }
      for (const [id, word] of person.word) {
        const layer = stored.get(id);
        const value = person.user === "ada" ? layer?.name : layer?.note;
        if (layer !== undefined && value !== word) {
          this.violations.push(`lost-word: ${person.user} last wrote ${word} on ${id}, stored is ${String(value)}`);
        }
      }
      const other = this.people.find((each) => each !== person) as Person;
      for (const id of person.deleted) {
        // What the other person worked in at the same time stays by the merge, with all it holds.
        const layer = stored.get(id);
        if (layer !== undefined && !person.letGo.has(id) && ![...stored.values()].some((each) => other.touched.has(each.id) && flat([each]).some((inner) => inner.layer.id === id))) {
          this.violations.push(`came-back: ${id} is stored though ${person.user} deleted it and heard nothing`);
        }
      }
    }
    for (const id of this.ever) {
      if (!stored.has(id) && !this.either.has(id) && !this.people.some((person) => person.deleted.has(id))) {
        this.violations.push(`lost-layer: ${id} is gone and nobody deleted it`);
      }
    }
  }
}

/**
 * Makes the operations of one seed.
 *
 * @param seed - the seed
 * @returns the operations
 */
function generate(seed: number): Op[] {
  const random = mulberry32(seed);
  const int = (bound: number): number => Math.floor(random() * bound);
  // Some runs are mostly offline, so many changes wait for one save.
  const online = random() < 0.5 ? 0.3 : 0.1;
  const ops: Op[] = [{ type: "use", pick: int(20) }, { type: "use", pick: int(20) }];
  for (let step = 0; step < STEPS; step++) {
    const roll = random();
    const who = int(2);
    if (roll < online) {
      ops.push({ type: "net", mode: (["ok", "ok", "ok", "drop", "network", "process"] as const)[int(6)] ?? "ok" });
    } else if (roll < online + 0.08) {
      ops.push({ type: "advance", ms: [100, 1000, 5000, 20_000][int(4)] ?? 1000 });
    } else {
      const weights = ["edit", "edit", "edit", "add", "remove", "remove", "remove", "move", "undo", "title", "use", "use", "release", "reload", "reopen", "flush", "refresh"] as const;
      const type = weights[int(weights.length)] ?? "edit";
      if (type === "use" || type === "release") {
        ops.push({ type, pick: int(20) });
      } else if (type === "title" || type === "reload" || type === "reopen" || type === "flush" || type === "refresh") {
        ops.push({ type, who });
      } else {
        ops.push({ type, who, pick: int(20), where: int(8) });
      }
    }
  }
  return ops;
}

/**
 * Opens a world with both heads loaded.
 *
 * @returns the world
 */
async function loaded(): Promise<World> {
  const world = new World();
  await world.clock.advance(0);
  for (let guard = 0; guard < 20 && world.calls.length > 0; guard++) {
    await world.deliver("ok");
  }
  return world;
}

/**
 * Runs operations and returns what broke.
 *
 * @param ops - the operations
 * @returns the world after everything came to rest
 */
async function run(ops: readonly Op[]): Promise<World> {
  const world = await loaded();
  for (const op of ops) {
    await world.apply(op);
  }
  await world.rest();
  world.checkRest();
  return world;
}

/**
 * Drops operations a failure does not need.
 *
 * @param ops - the failing operations
 * @returns a short list that still fails
 */
async function shrink(ops: readonly Op[]): Promise<readonly Op[]> {
  let current = ops;
  for (let size = Math.ceil(current.length / 2); size >= 1; size = size === 1 ? 0 : Math.ceil(size / 2)) {
    for (let start = 0; start < current.length;) {
      const candidate = [...current.slice(0, start), ...current.slice(start + size)];
      if ((await run(candidate)).violations.length > 0) {
        current = candidate;
      } else {
        start += size;
      }
    }
  }
  return current;
}

describe(`layers in use in a head two people edit, ${seedsTitle(SEEDS, SEED_COUNT)}`, () => {
  test("a refused deletion brings back the named layers alone, and the stored head is what both made of it", { timeout: patience(240_000) }, async () => {
    const failures: string[] = [];
    let refusals = 0;
    for (const seed of SEEDS) {
      const world = await run(generate(seed));
      refusals += world.refusals;
      if (world.violations.length > 0) {
        const ops = failures.length < 3 ? await shrink(generate(seed)) : [];
        const found = ops.length === 0 ? world : await run(ops);
        failures.push(`seed ${String(seed)}: ${found.violations.slice(0, 2).join(" | ")}\n  ops: ${JSON.stringify(ops)}`);
      }
    }
    assert.deepEqual(failures.slice(0, 3), [], `${String(failures.length)} of ${String(SEEDS.length)} seeds`);
    assert.ok(refusals > SEEDS.length / 2, `the runs hold refusals, ${String(refusals)}`);
  });
});
