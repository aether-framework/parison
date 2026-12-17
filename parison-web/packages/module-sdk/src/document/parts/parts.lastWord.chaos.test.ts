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
 * Checks the one promise the store for documents stored in parts makes to everyone who edits: the last thing a person
 * did to each place of the document is either stored, or it is listed to them in a version they can take it back from,
 * or it was stored and someone else changed it later. And nothing a person did not do is stored in their name, above
 * all not by an old backup.
 *
 * A seeded script drives two people with several tabs each through edits, undo and redo, lost and late answers,
 * refused parts, rules, layers in use, sign-outs, frozen and killed pages, a day away and returns to the same page.
 * What each person did last is written down as they do it, without asking the store. At the end everything works again,
 * every tab is opened afresh, and each last word is looked for on the server and in the listed versions, which are
 * taken back for real.
 *
 * One case has a rule of its own, see {@link Removals}: when one person removes a group or layer while another moves a
 * layer out of it, into it or inside it, the content survives.
 *
 * Scripts of a second kind are about answers that arrive late and out of order, about tabs of one person that write the
 * same part before they saw each other, and about parts that are removed and created again. There each part has one text
 * that holds several cells and changes as a whole, as a map's chunk has it: a person means one cell and writes them all.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { pathToFileURL } from "node:url";

import type { HostBridge } from "../../contracts/host.ts";
import type { PartChanges, PartsReadRequest } from "../../contracts/parts.ts";
import { seedRange, seedsTitle } from "../../testing/seeds.ts";
import { type PartConflict, PartsStore, type PartsLayerKept } from "./parts.ts";

/** How many seeds the long run takes. */
const SEED_COUNT = 600;

/** The seeds of this run. */
const SEEDS = seedRange(1, SEED_COUNT, 60);

/** The key under which the head is listed. */
const HEAD_KEY = "@head";

/** The keys of the parts. */
const KEYS = ["p1", "p2", "p3", "p4", "p5"] as const;

/** The layers the scripts pick from. */
const LAYERS = ["a", "b", "c", "d", "e", "f", "g", "h"] as const;

/** A layer of the head, or a group of layers. */
interface Layer {
  id: string;
  name: string;
  visible: boolean;
  layers?: Layer[];
}

/** The head. */
interface Head {
  title: string;
  layers: Layer[];
}

/** One step of a thing; its id repeats in other things. */
interface Step {
  id: number;
  t: string;
}

/** A thing in a part. */
interface Thing {
  id: string;
  name: string;
  steps: Step[];
}

/** A part. */
interface Part {
  a?: string;
  b?: string;
  bad?: string;
  /** The text of several cells, separated by commas; absent while all of them are empty. The store knows of no cells. */
  cells?: string;
  objects: Thing[];
}

/** The head or a part. */
type Content = Head | Part;

/** One stored content. */
interface Stored {
  readonly content: Content;
  readonly revision: number;
  /** The id of the save that wrote it, if it had one. */
  readonly saveId?: string | null;
}

/** What the server holds. */
interface State {
  readonly head: Stored;
  readonly parts: ReadonlyMap<string, Stored>;
}

/** What a person did to one place. */
interface Word {
  /** The place. */
  readonly atom: string;
  /** What they made of it; `undefined` when they removed it. */
  readonly value: string | undefined;
  /** What they saw there before. */
  readonly prev?: string | undefined;
  /** When, in the order of everything that happened. */
  readonly seq: number;
  /**
   * Whether they gave it up: it was gone with a part they removed or created again, and then they took what others made
   * of that; or they took the other version of a place where a version of theirs was listed.
   */
  isGiven?: boolean;
}

/**
 * Tells whether a person saw a value at a place before they wrote a word there.
 *
 * @remarks
 * What they saw is what their word replaced, or, where that was a value of their own that was never stored, what the
 * word before it replaced: a part removed, made again and then edited replaced nothing else than its absence.
 *
 * @param person - the person
 * @param word - their word
 * @param value - the value in question
 * @param events - the changes stored so far
 * @returns `true` when they saw it
 */
function sawBefore(person: Person, word: Word, value: string | undefined, events: readonly StoredChange[]): boolean {
  let at = word;
  for (;;) {
    if (at.prev === value) {
      return true;
    }
    const earlier = person.words.filter((each) => each.atom === word.atom && each.seq < at.seq).at(-1);
    const isStored = (each: Word): boolean => events.some((event) => event.atom === word.atom && event.by === person.user && event.to === each.value && event.seq > each.seq);
    if (earlier === undefined || earlier.value !== at.prev || isStored(earlier)) {
      return false;
    }
    at = earlier;
  }
}

/** A change of one place on the server. */
interface StoredChange {
  readonly atom: string;
  readonly from: string | undefined;
  readonly to: string | undefined;
  readonly by: string;
  readonly seq: number;
}

/** One edit, to undo and redo it. */
interface Edit {
  readonly key: string;
  readonly before: Content;
  readonly after: Content;
}

/**
 * How a page's network behaves; `before` and `after` hold a save back before or after the server takes it, `lateReads`
 * the answer of a read and `lateAll` every answer.
 */
type Net = "ok" | "offline" | "lose" | "before" | "after" | "beforeAll" | "lateReads" | "lateAll";

/** One operation of a script; `a`, `b` and `c` pick what it touches. */
interface Op {
  readonly who: number;
  readonly pg: number;
  readonly a: number;
  readonly b: number;
  readonly c: number;
  readonly t: string;
  readonly m?: Net;
  readonly ms: number;
}

/** The store under test. */
type Store = PartsStore<Head, Part>;

/** Opens the document's store in a page. */
type Opens = (bridge: HostBridge) => Store;

/**
 * Tells how a page opens the document with one version of the store.
 *
 * @remarks
 * A version that knows returning to a store that is still closing is opened the way that takes the person back to it.
 *
 * @param version - the store's class
 * @returns what opens it
 */
function opensWith(version: typeof PartsStore): Opens {
  const returning = version as unknown as { readonly open?: (bridge: HostBridge, projectId: string, documentId: string) => Store };
  return (bridge) => returning.open?.(bridge, "project", "board") ?? (new version(bridge, "project", "board") as unknown as Store);
}

/** Opens the store this package ships. */
const OURS = opensWith(PartsStore);

/** One browser page. */
interface Page {
  readonly person: Person;
  readonly bridge: HostBridge;
  net: Net;
  dead: boolean;
  frozen: boolean;
  leads: boolean;
  store: Store | null;
  stop: (() => void) | null;
  /** The callbacks that came due while the page was frozen. */
  late: (() => void)[];
  /** The requests on their way when the page dies. */
  readonly sent: (() => void)[];
  /** Every store the page ever had. */
  readonly all: Set<Store>;
}

/** One person with their browser. */
interface Person {
  readonly user: string;
  readonly storage: MemoryStorage;
  readonly locks: PageLocks;
  readonly pages: Page[];
  words: Word[];
  readonly undo: Edit[];
  redo: Edit[];
  /** The groups, or `-` for the top, in which they put layers into another order. */
  readonly ordered: Set<string>;
  /** When they last removed or created each part as a whole. */
  readonly remade: Map<string, number>;
  signedOut: boolean;
}

/** What one run found. */
interface Outcome {
  /** The broken promises. */
  readonly violations: readonly string[];
  /** The script in words. */
  readonly log: readonly string[];
  /** The last words one listed version alone brings back, when only that one was taken. */
  readonly alone: ReadonlySet<string>;
}

/**
 * Copies a JSON value.
 *
 * @param value - the value
 * @returns the copy
 */
function clone<T>(value: T): T {
  return value === undefined ? value : (JSON.parse(JSON.stringify(value)) as T);
}

/**
 * Creates a source of numbers that is the same for the same seed.
 *
 * @param seed - the seed
 * @returns returns the next number, from 0 up to but not including 1
 */
function random(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

/** Lets every promise that is ready run; the number of rounds is fixed, so it always ends. */
async function settle(): Promise<void> {
  for (let round = 0; round < 40; round++) {
    await Promise.resolve();
  }
}

/** A clock that only moves when the test says so. */
class ManualClock {
  private time = Date.UTC(2026, 0, 1);
  private timers: { readonly at: number; readonly order: number; readonly run: () => void }[] = [];
  private order = 0;

  /**
   * Returns the time.
   *
   * @returns the time in milliseconds
   */
  now(): number {
    return this.time;
  }

  /**
   * Schedules a callback.
   *
   * @param run - the callback
   * @param delay - the delay in milliseconds
   * @returns cancels it
   */
  schedule(run: () => void, delay: number): () => void {
    const timer = { at: this.time + Math.max(0, delay), order: this.order++, run };
    this.timers.push(timer);
    return () => {
      this.timers = this.timers.filter((each) => each !== timer);
    };
  }

  /**
   * Moves the time on and runs what comes due, each at its time.
   *
   * @param ms - how far
   */
  async advance(ms: number): Promise<void> {
    const to = this.time + ms;
    for (let guard = 0; guard < 20_000; guard++) {
      const due = this.timers.filter((each) => each.at <= to).sort((one, other) => one.at - other.at || one.order - other.order)[0];
      if (due === undefined) {
        this.time = to;
        await settle();
        return;
      }
      this.timers = this.timers.filter((each) => each !== due);
      this.time = Math.max(this.time, due.at);
      due.run();
      await settle();
    }
    throw new Error("The timers never come to rest.");
  }

  /**
   * Lets a long time pass in which every timer runs once, as in a computer that slept.
   *
   * @param ms - how long
   * @returns a promise that settles once what was due has run
   */
  async jump(ms: number): Promise<void> {
    this.time += ms;
    await this.advance(0);
  }
}

/** The storage all pages of a person share. */
class MemoryStorage implements Storage {
  private readonly items = new Map<string, string>();

  /**
   * Counts the items.
   *
   * @returns how many there are
   */
  get length(): number {
    return this.items.size;
  }

  /**
   * Returns a key.
   *
   * @param index - its position
   * @returns the key, or `null`
   */
  key(index: number): string | null {
    return [...this.items.keys()][index] ?? null;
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
   * Stores an item.
   *
   * @param key - its key
   * @param value - the item
   */
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }

  /**
   * Removes an item.
   *
   * @param key - its key
   */
  removeItem(key: string): void {
    this.items.delete(key);
  }

  /** Removes every item. */
  clear(): void {
    this.items.clear();
  }
}

/** The locks all pages of a person share; a page that ends gives its locks back. */
class PageLocks {
  private readonly held = new Map<string, { readonly page: () => Page; readonly free: () => void }>();
  private readonly waiting = new Map<string, (() => void)[]>();

  /**
   * Returns the locks as one page sees them.
   *
   * @param page - returns the page
   * @returns the locks
   */
  forPage(page: () => Page): object {
    return {
      request: async (name: string, options: { readonly ifAvailable?: boolean }, run: (lock: object | null) => Promise<void>): Promise<void> => {
        while (this.held.has(name)) {
          if (options.ifAvailable === true) {
            return run(null);
          }
          await new Promise<void>((resolve) => this.waiting.set(name, [...(this.waiting.get(name) ?? []), resolve]));
        }
        const hold = {
          page,
          free: (): void => {
            if (this.held.get(name) === hold) {
              this.held.delete(name);
              const next = this.waiting.get(name) ?? [];
              this.waiting.delete(name);
              next.forEach((resolve) => resolve());
            }
          },
        };
        this.held.set(name, hold);
        try {
          return await run({ name });
        } finally {
          hold.free();
        }
      },
    };
  }

  /**
   * Frees the locks of a page that ended.
   *
   * @param page - the page
   */
  end(page: Page): void {
    [...this.held.values()].filter((each) => each.page() === page).forEach((each) => each.free());
  }
}

/**
 * Creates the first head.
 *
 * @returns the head
 */
function firstHead(): Head {
  const layer = (id: string, layers?: Layer[]): Layer => ({ id, name: `${id}0`, visible: true, ...(layers === undefined ? {} : { layers }) });
  return { title: "t0", layers: [layer("a"), layer("g", [layer("b"), layer("h", [layer("c"), layer("d")])]), layer("e"), layer("f")] };
}

/**
 * Creates the first content of a part.
 *
 * @returns the part
 */
function firstPart(): Part {
  return {
    a: "a0",
    b: "b0",
    objects: [
      { id: "o1", name: "n0", steps: [{ id: 1, t: "x" }, { id: 2, t: "y" }] },
      { id: "o2", name: "m0", steps: [{ id: 1, t: "z" }] },
    ],
  };
}

/** What a cell holds while nobody wrote in it. */
const EMPTY_CELL = "0";

/** What follows the cells in their text, so that it is as long as the text of a map chunk. */
const CELL_TAIL = ",".padEnd(32, "0");

/**
 * Reads the cells of a part.
 *
 * @param part - the part
 * @returns the cells, three of them
 */
function cellsOf(part: Part): string[] {
  return part.cells === undefined ? [EMPTY_CELL, EMPTY_CELL, EMPTY_CELL] : part.cells.split(",").slice(0, 3);
}

/**
 * Takes a content apart into its places: where each layer lies, its name and its visibility, each field, thing and step.
 *
 * @param key - the part's key, or `@head`
 * @param content - the content
 * @param out - receives the places
 * @returns the value of each place
 */
function atomsOf(key: string, content: Content | null | undefined, out = new Map<string, string>()): Map<string, string> {
  if (content === undefined || content === null) {
    return out;
  }
  if ("layers" in content) {
    out.set(`${HEAD_KEY}|title`, content.title);
    const walk = (layers: readonly Layer[], holder: string): void => {
      for (const layer of layers) {
        if (out.has(`${HEAD_KEY}|p:${layer.id}`)) {
          out.set(`${HEAD_KEY}|TWICE:${layer.id}`, "1");
        }
        out.set(`${HEAD_KEY}|p:${layer.id}`, holder);
        out.set(`${HEAD_KEY}|n:${layer.id}`, layer.name);
        out.set(`${HEAD_KEY}|v:${layer.id}`, String(layer.visible));
        walk(layer.layers ?? [], layer.id);
      }
    };
    walk(content.layers, "-");
    return out;
  }
  for (const field of ["a", "b", "bad"] as const) {
    const value = content[field];
    if (value !== undefined) {
      out.set(`${key}|${field}`, value);
    }
  }
  for (const [index, cell] of cellsOf(content).entries()) {
    if (cell !== EMPTY_CELL) {
      out.set(`${key}|c:${index}`, cell);
    }
  }
  const { objects }: { readonly objects?: Thing[] } = content;
  if (objects === undefined) {
    // Only its remains came back: no module could read it.
    out.set(`${key}|HOLLOW:part`, "1");
  }
  for (const thing of objects ?? []) {
    if (out.has(`${key}|o:${thing.id}`)) {
      out.set(`${key}|TWICE:${thing.id}`, "1");
    }
    out.set(`${key}|o:${thing.id}`, "1");
    out.set(`${key}|on:${thing.id}`, thing.name);
    const { steps }: { readonly steps?: Thing["steps"] } = thing;
    if (steps === undefined) {
      // Only its remains came back: no module could read it.
      out.set(`${key}|HOLLOW:${thing.id}`, "1");
    }
    for (const step of steps ?? []) {
      out.set(`${key}|s:${thing.id}/${step.id}`, step.t);
    }
  }
  return out;
}

/**
 * Takes everything the server holds apart into its places.
 *
 * @param state - what the server holds
 * @returns the value of each place
 */
function wholeOf(state: State): Map<string, string> {
  const out = atomsOf(HEAD_KEY, state.head.content);
  for (const [key, part] of state.parts) {
    atomsOf(key, part.content, out);
  }
  return out;
}

/** Where a layer lies. */
interface Found {
  readonly layer: Layer;
  readonly list: Layer[];
  readonly index: number;
  readonly holder: string | null;
}

/**
 * Finds a layer.
 *
 * @param layers - where to look
 * @param id - its id
 * @param holder - the group the layers lie in
 * @returns the layer and its place, or `null`
 */
function find(layers: Layer[], id: string, holder: string | null = null): Found | null {
  for (const [index, layer] of layers.entries()) {
    const found = layer.id === id ? { layer, list: layers, index, holder } : find(layer.layers ?? [], id, layer.id);
    if (found !== null) {
      return found;
    }
  }
  return null;
}

/**
 * Says whether a layer is another one or holds it.
 *
 * @param layer - the layer
 * @param id - the other one's id
 * @returns `true` when it does
 */
function holds(layer: Layer, id: string): boolean {
  return layer.id === id || (layer.layers ?? []).some((each) => holds(each, id));
}

/**
 * Puts a layer into a group, or to the top when the group is not there.
 *
 * @param head - the head, changed in place
 * @param holder - the group, or `null` for the top
 * @param index - the position
 * @param layer - the layer
 */
function insert(head: Head, holder: string | null, index: number, layer: Layer): void {
  const group = holder === null ? undefined : find(head.layers, holder)?.layer;
  const list = group === undefined ? head.layers : (group.layers ??= []);
  list.splice(Math.min(index, list.length), 0, layer);
}

/**
 * Takes one edit back where its value still stands, as the modules' undo does.
 *
 * @param now - the content, changed in place
 * @param from - the content after the edit
 * @param to - the content before it
 * @returns the content
 */
function revert(now: Content, from: Content, to: Content): Content {
  if ("layers" in now && "layers" in from && "layers" in to) {
    return revertHead(now, from, to);
  }
  return revertPart(now as Part, from as Part, to as Part);
}

/**
 * Takes one edit of a part back, as {@link revert} says.
 *
 * @param now - the part, changed in place
 * @param from - the part after the edit
 * @param to - the part before it
 * @returns the part
 */
function revertPart(now: Part, from: Part, to: Part): Part {
  for (const field of ["a", "b", "bad"] as const) {
    if (from[field] !== to[field] && now[field] === from[field]) {
      if (to[field] === undefined) {
        Reflect.deleteProperty(now, field);
      } else {
        now[field] = to[field];
      }
    }
  }
  if (from.cells !== to.cells) {
    const [was, is] = [cellsOf(from), cellsOf(to)];
    now.cells = cellsOf(now).map((cell, index) => (was[index] !== is[index] && cell === was[index] ? (is[index] as string) : cell)).join(",") + CELL_TAIL;
  }
  for (const before of to.objects) {
    const current = now.objects.find((each) => each.id === before.id);
    const after = from.objects.find((each) => each.id === before.id);
    if (after === undefined) {
      if (current === undefined) {
        now.objects.push(clone(before));
      }
      continue;
    }
    if (current === undefined) {
      continue;
    }
    if (after.name !== before.name && current.name === after.name) {
      current.name = before.name;
    }
    for (const step of before.steps) {
      const stepAfter = after.steps.find((each) => each.id === step.id);
      const stepNow = current.steps.find((each) => each.id === step.id);
      if (stepAfter === undefined) {
        if (stepNow === undefined) {
          current.steps.push(clone(step));
        }
      } else if (stepNow !== undefined && stepAfter.t !== step.t && stepNow.t === stepAfter.t) {
        stepNow.t = step.t;
      }
    }
    current.steps = current.steps.filter((step) => before.steps.some((each) => each.id === step.id) || !after.steps.some((each) => each.id === step.id));
  }
  now.objects = now.objects.filter((thing) => to.objects.some((each) => each.id === thing.id) || !from.objects.some((each) => each.id === thing.id));
  return now;
}

/**
 * Takes one edit of the head back, as {@link revert} says.
 *
 * @param now - the head, changed in place
 * @param from - the head after the edit
 * @param to - the head before it
 * @returns the head
 */
function revertHead(now: Head, from: Head, to: Head): Head {
  if (from.title !== to.title && now.title === from.title) {
    now.title = to.title;
  }
  const withoutPresent = (layer: Layer): Layer => {
    const { layers, ...own } = layer;
    return layers === undefined ? own : { ...own, layers: layers.filter((each) => find(now.layers, each.id) === null).map(withoutPresent) };
  };
  const restore = (layers: readonly Layer[], holder: string | null): void => {
    for (const [index, layer] of layers.entries()) {
      const after = find(from.layers, layer.id);
      const current = find(now.layers, layer.id);
      if (after === null) {
        if (current === null) {
          insert(now, holder, index, withoutPresent(clone(layer)));
        }
        continue;
      }
      if (current !== null) {
        if (after.layer.name !== layer.name && current.layer.name === after.layer.name) {
          current.layer.name = layer.name;
        }
        if (after.layer.visible !== layer.visible && current.layer.visible === after.layer.visible) {
          current.layer.visible = layer.visible;
        }
        const reachable = holder === null || (!holds(current.layer, holder) && find(now.layers, holder) !== null);
        if (after.holder !== holder && current.holder === after.holder && reachable) {
          current.list.splice(current.index, 1);
          insert(now, holder, index, current.layer);
        }
      }
      restore(layer.layers ?? [], layer.id);
    }
  };
  restore(to.layers, null);
  const drop = (layers: readonly Layer[]): void => {
    for (const layer of layers) {
      if (find(to.layers, layer.id) === null) {
        const current = find(now.layers, layer.id);
        if (current !== null && (current.layer.layers ?? []).length === 0) {
          current.list.splice(current.index, 1);
        }
      }
      drop(layer.layers ?? []);
    }
  };
  drop(from.layers);
  return now;
}

/** A group or layer that somebody removed from the stored head, with everything that was in it. */
interface Removal {
  /** The outermost removed layer. */
  readonly root: string;
  /** Who removed it. */
  readonly by: Person;
  /** When it was removed; the same for everything one save removed. */
  readonly seq: number;
  /** The head as it was last saved before. */
  readonly before: Head;
  /** The places of that head. */
  readonly values: ReadonlyMap<string, string>;
  /** What lay under {@link Removal.root}, itself included, whether it was removed with it or moved out by that save. */
  readonly inside: ReadonlySet<string>;
  /** What of it was removed. */
  readonly ids: readonly string[];
  /** When it came back because somebody had moved something; `null` while it has not. */
  returnedAt: number | null;
  /** Whether the person who removed it was told that it came back. */
  isTold: boolean;
}

/**
 * The rule for one person removing a group or layer while another moves something out of it, into it or inside it: the
 * content survives.
 *
 * @remarks
 * A save may give back what somebody else removed only if all of this holds, judged by what happened and never by what
 * the store says:
 *
 * 1. The person who saves moved a layer out of the removed group or layer, into it or inside it, or moved the removed
 *    one itself, and that step was not stored before the removal. One step gives the same layer back only once.
 * 2. What comes back is the whole removed content, in its old place, with every value as it was last saved before the
 *    removal, apart from what the person who saves did to it themselves. Nothing else that was removed comes back.
 * 3. Whoever removed it is told in their list of versions, at the latest when they open the document again.
 * 4. What is removed again after that stays removed, as no step is left that could give it back.
 *
 * Everything else that comes back or changes breaks the promise of the script as before.
 */
class Removals {
  private readonly all: Removal[] = [];
  /** The steps that gave something back, each with the layer it gave back. */
  private readonly spent = new Set<string>();

  /**
   * Notes what a save removed.
   *
   * @param by - who saved
   * @param before - the head before
   * @param after - the head after
   * @param seq - when
   */
  note(by: Person, before: Head, after: Head, seq: number): void {
    const values = atomsOf(HEAD_KEY, before);
    const walk = (layers: readonly Layer[]): void => {
      for (const layer of layers) {
        if (find(after.layers, layer.id) !== null) {
          walk(layer.layers ?? []);
          continue;
        }
        const inside = new Set(idsIn(layer));
        const ids = [...inside].filter((id) => find(after.layers, id) === null);
        this.all.push({ root: layer.id, by, seq, before: clone(before), values, inside, ids, returnedAt: null, isTold: false });
      }
    };
    walk(before.layers);
  }

  /**
   * Finds the places a save may change because it gives back what somebody else removed.
   *
   * @param person - who saves
   * @param before - the head before
   * @param after - the head after
   * @param events - the changes stored before
   * @param now - when
   * @returns the places, and what is wrong with content that came back
   */
  allowed(person: Person, before: Head, after: Head, events: readonly StoredChange[], now: number): { readonly atoms: ReadonlySet<string>; readonly faults: readonly string[] } {
    const atoms = new Set<string>();
    const faults: string[] = [];
    const last = new Map<string, Removal>();
    for (const removal of this.all) {
      removal.ids.forEach((id) => last.set(id, removal));
    }
    for (const removal of new Set(last.values())) {
      const { root, by, ids } = removal;
      if (by === person || find(before.layers, root) !== null || find(after.layers, root) === null || last.get(root) !== removal) {
        continue;
      }
      const step = person.words.find((word) => !this.spent.has(`${word.seq} ${root}`) && isUnsavedMove(person, word, removal, events));
      if (step === undefined) {
        continue;
      }
      this.spent.add(`${step.seq} ${root}`);
      removal.returnedAt = now;
      const is = atomsOf(HEAD_KEY, after);
      for (const id of ids.filter((each) => last.get(each) === removal && find(before.layers, each) === null)) {
        for (const atom of ["p", "n", "v"].map((place) => `${HEAD_KEY}|${place}:${id}`)) {
          const value = is.get(atom);
          const word = lastWord(person, atom);
          const newest = events.filter((each) => each.atom === atom && each.seq < removal.seq).at(-1);
          const isTheirs = word !== undefined && word.value === value && (newest === undefined || newest.by === person.user || word.seq > newest.seq || word.prev === removal.values.get(atom));
          if (isTheirs || value === removal.values.get(atom)) {
            atoms.add(atom);
          } else if (value === undefined && (word === undefined || word.value !== undefined)) {
            faults.push(`partial: ${atom} stays away although ${root} came back by ${person.user}`);
          }
        }
        const isBackInPlace = is.get(`${HEAD_KEY}|p:${id}`) === removal.values.get(`${HEAD_KEY}|p:${id}`);
        if (isBackInPlace && !isInOrder(removal.before, after, id) && !person.ordered.has(removal.values.get(`${HEAD_KEY}|p:${id}`) ?? "-")) {
          faults.push(`misplaced: ${id} came back by ${person.user} between other layers than before`);
        }
      }
    }
    return { atoms, faults };
  }

  /**
   * Notes what a person sees in their list of versions.
   *
   * @param person - the person
   * @param store - the store that lists them
   */
  see(person: Person, store: Store): void {
    const waiting = this.all.filter((each) => each.by === person && each.returnedAt !== null && !each.isTold);
    if (waiting.length === 0) {
      return;
    }
    const { conflicts, head } = store.getSnapshot();
    for (const removal of waiting) {
      removal.isTold = conflicts.some((each) => each.key === HEAD_KEY && isAbout(each, head ?? undefined, `${HEAD_KEY}|p:${removal.root}`));
    }
  }

  /**
   * Finds who was never told that something they removed is there again.
   *
   * @param head - the head at the end
   * @returns what is wrong
   */
  untold(head: Head): string[] {
    const newest = new Map(this.all.map((removal) => [removal.root, removal]));
    return [...newest.values()]
      .filter(({ root, by, returnedAt, isTold }) => returnedAt !== null && !isTold && find(head.layers, root) !== null && isStillRemovedBy(by, root))
      .map(({ root, by }) => `untold: ${by.user} ${root} is back and nobody told them`);
  }
}

/**
 * Says whether the last thing a person did to a layer was to remove it.
 *
 * @param person - the person
 * @param id - the layer's id
 * @returns `true` when it was
 */
function isStillRemovedBy(person: Person, id: string): boolean {
  const word = lastWord(person, `${HEAD_KEY}|p:${id}`);
  return word !== undefined && word.value === undefined;
}

/**
 * Returns the ids of a layer and of everything in it.
 *
 * @param layer - the layer
 * @returns the ids
 */
function idsIn(layer: Layer): string[] {
  return [layer.id, ...(layer.layers ?? []).flatMap(idsIn)];
}

/**
 * Says whether a word is a move out of what somebody removed, into it or inside it that still stands and was not
 * stored before the removal.
 *
 * @param person - who moved
 * @param word - what they did
 * @param removal - the removal
 * @param events - the changes the server stored
 * @returns `true` when it is
 */
function isUnsavedMove(person: Person, word: Word, removal: Removal, events: readonly StoredChange[]): boolean {
  if (!word.atom.startsWith(`${HEAD_KEY}|p:`) || word.value === undefined || word.prev === undefined || word.prev === word.value || lastWord(person, word.atom) !== word) {
    return false;
  }
  const touches = [word.atom.slice(HEAD_KEY.length + 3), word.prev, word.value].some((id) => removal.inside.has(id));
  return touches && !events.some((each) => each.atom === word.atom && each.by === person.user && each.to === word.value && each.seq > word.seq && each.seq < removal.seq);
}

/**
 * Says whether a layer lies between the same others as before, as far as those are still there in their old order.
 *
 * @param before - the head before
 * @param after - the head after
 * @param id - the layer's id
 * @returns `false` when it lies elsewhere
 */
function isInOrder(before: Head, after: Head, id: string): boolean {
  const was = (find(before.layers, id)?.list ?? []).map((layer) => layer.id);
  const is = (find(after.layers, id)?.list ?? []).map((layer) => layer.id);
  const common = (list: readonly string[], other: readonly string[], isWith: boolean): string => list.filter((each) => other.includes(each) && (isWith || each !== id)).join(" ");
  return common(was, is, false) !== common(is, was, false) || common(was, is, true) === common(is, was, true);
}

/** A request of a page. */
interface Request {
  readonly page: Page;
  readonly kind: "index" | "read" | "save";
  readonly body: unknown;
  /** The answer, once the server took the request. */
  result: unknown;
  done: boolean;
}

/** The server and everyone in front of it, with what each person did last. */
class World {
  readonly clock = new ManualClock();
  readonly used = new Set<string>();
  readonly rules = new Set<string>();
  readonly log: string[] = [];
  readonly people: readonly [Person, Person];
  violations: string[] = [];
  /** The changes the server stored, in order. */
  readonly events: StoredChange[] = [];
  /** What is held back by the network until somebody lets it go. */
  pending: (() => void)[] = [];
  /** Whether the server takes everything now, as at the end of a run. */
  lenient = false;
  state: State = { head: { content: firstHead(), revision: 1 }, parts: new Map(KEYS.map((key) => [key, { content: firstPart(), revision: 1 }])) };
  /** What was removed from the head, and what of it came back. */
  readonly removals = new Removals();
  private sequence = 0;
  private version = 1;
  private texts = 0;
  private lastSaver = "ada";
  /** For each store, the newest change it showed of each place. */
  private readonly newest = new Map<Store, Map<string, number>>();
  private readonly opens: Opens;

  /**
   * Creates the world with two people who have no page yet.
   *
   * @param opens - opens the document's store in a page
   */
  constructor(opens: Opens) {
    this.opens = opens;
    const person = (user: string): Person => ({ user, storage: new MemoryStorage(), locks: new PageLocks(), pages: [], words: [], undo: [], redo: [], ordered: new Set(), remade: new Map(), signedOut: false });
    this.people = [person("ada"), person("ben")];
  }

  /**
   * Counts what happened.
   *
   * @returns the next number
   */
  next(): number {
    return ++this.sequence;
  }

  /**
   * Makes a text nobody wrote yet.
   *
   * @returns the text
   */
  text(): string {
    return `T${++this.texts}`;
  }

  /**
   * Opens a browser page.
   *
   * @param person - whose
   * @returns the page
   */
  page(person: Person): Page {
    const page: Page = { person, bridge: this.bridge(person, () => page), net: "ok", dead: false, frozen: false, leads: false, store: null, stop: null, late: [], sent: [], all: new Set() };
    person.pages.push(page);
    return page;
  }

  /**
   * Creates the bridge of a page.
   *
   * @param person - whose page it is
   * @param pageOf - returns the page
   * @returns the bridge
   */
  private bridge(person: Person, pageOf: () => Page): HostBridge {
    const call = (kind: Request["kind"], body: unknown): Promise<unknown> => new Promise((resolve) => this.send(pageOf(), kind, body, resolve));
    return {
      clock: {
        now: () => this.clock.now(),
        schedule: (run: () => void, delay: number) =>
          this.clock.schedule(() => {
            const page = pageOf();
            if (page.frozen && !page.dead) {
              page.late.push(run);
            } else if (!page.dead) {
              run();
            }
          }, delay),
      },
      currentUser: () => ({ username: person.user, displayName: person.user, administrator: false }),
      permissions: () => ({ role: "EDITOR", canEdit: true }),
      subscribePermissions: () => () => undefined,
      refreshPermissions: () => undefined,
      sessionExpired: () => undefined,
      storage: () => person.storage,
      locks: () => person.locks.forPage(pageOf),
      readPartIndex: () => call("index", null),
      readParts: (_project: string, _document: string, request: PartsReadRequest) => call("read", request),
      savePartChanges: (_project: string, _document: string, changes: PartChanges) => call("save", changes),
    } as unknown as HostBridge;
  }

  /**
   * Sends a request over the network of its page.
   *
   * @param page - the page
   * @param kind - what it asks
   * @param body - the request
   * @param resolve - receives the answer, unless it gets lost with the page
   */
  private send(page: Page, kind: Request["kind"], body: unknown, resolve: (answer: unknown) => void): void {
    if (page.dead) {
      return;
    }
    const request: Request = { page, kind, body: clone(body), result: undefined, done: false };
    const answer = (value: unknown): void => {
      if (!page.dead) {
        resolve(clone(value));
      }
    };
    const soon = (value: () => unknown): void => void Promise.resolve().then(() => answer(value()));
    const unreachable = { kind: "problem", problem: "network", status: 0, message: "offline" };
    if (page.person.signedOut) {
      soon(() => ({ kind: "problem", problem: "unauthenticated", status: 401, message: "signed out" }));
    } else if (page.net === "offline") {
      soon(() => unreachable);
    } else if (page.net === "lose" && kind === "save") {
      this.process(request);
      soon(() => unreachable);
    } else if ((page.net === "before" && kind === "save") || page.net === "beforeAll") {
      this.pending.push(() => {
        this.process(request);
        answer(request.result);
      });
      // It arrives at the latest when its page ends or shortly before the browser gives up on it.
      page.sent.push(() => this.process(request));
      this.clock.schedule(() => this.process(request), 19_000);
    } else if ((page.net === "after" && kind === "save") || (page.net === "lateReads" && kind !== "save") || page.net === "lateAll") {
      this.process(request);
      this.pending.push(() => answer(request.result));
    } else {
      this.process(request);
      soon(() => request.result);
    }
  }

  /**
   * Lets the server take a request, once.
   *
   * @param request - the request
   */
  private process(request: Request): void {
    if (request.done) {
      return;
    }
    request.done = true;
    if (request.kind === "index") {
      const parts = [...this.state.parts].map(([key, { revision }]) => ({ key, revision })).sort((one, other) => (one.key < other.key ? -1 : 1));
      request.result = { kind: "index", index: { summary: this.summary(), headRevision: this.state.head.revision, parts, next: null } };
    } else if (request.kind === "read") {
      const { keys, head } = request.body as PartsReadRequest;
      const parts = keys.flatMap((key) => {
        const part = this.state.parts.get(key);
        return part === undefined ? [] : [{ key, content: part.content, revision: part.revision, saveId: part.saveId ?? null }];
      });
      const absent = keys.filter((key) => !this.state.parts.has(key));
      request.result = clone({ kind: "parts", read: { summary: this.summary(), dataVersion: 1, head: head ? { saveId: null, ...this.state.head } : null, parts, absent, omitted: [] } });
    } else {
      request.result = clone(this.save(request.page.person, request.body as PartChanges));
    }
  }

  /**
   * Saves changes as the server does: the contents are checked first, then the rules, the revisions and the layers in
   * use; all or nothing.
   *
   * @param person - who saves
   * @param changes - the changes
   * @returns the answer
   */
  private save(person: Person, changes: PartChanges): unknown {
    const problem = (name: string, status: number, more: object = {}): object => ({ kind: "problem", problem: name, status, message: name, ...more });
    if (!this.lenient && changes.parts.some((part) => (part.content as Part | null | undefined)?.bad === "yes")) {
      return problem("rejected", 422);
    }
    const refused = person.user === "ben" && !this.lenient ? changes.parts.map((part) => part.key).filter((key) => this.rules.has(key)) : [];
    if (refused.length > 0) {
      return problem("write-refused", 403, { refused: refused.map((part) => ({ part, objectId: null })) });
    }
    const conflicts = [
      ...(changes.head !== undefined && changes.head.baseRevision !== this.state.head.revision ? [HEAD_KEY] : []),
      ...changes.parts.filter((part) => part.baseRevision !== (this.state.parts.get(part.key)?.revision ?? 0)).map((part) => part.key),
    ];
    if (conflicts.length > 0) {
      return problem("version-conflict", 409, { conflicts });
    }
    if (changes.head !== undefined) {
      const now = atomsOf(HEAD_KEY, changes.head.content as Head);
      const gone = [...atomsOf(HEAD_KEY, this.state.head.content).keys()]
        .filter((atom) => atom.startsWith(`${HEAD_KEY}|p:`) && !now.has(atom))
        .map((atom) => atom.slice(HEAD_KEY.length + 3))
        .filter((id) => this.used.has(id));
      if (gone.length > 0) {
        return problem("rejected", 409, { usedLayers: gone.map((layer) => ({ kind: "objects", layer, documents: [{ id: `d${layer}`, module: "m", type: "t", name: "U", location: "" }] })) });
      }
    }
    this.store(person, changes);
    const parts = changes.parts.map(({ key, content }) => ({ key, content: content ?? null, revision: (content ?? null) === null ? 0 : this.version }));
    return { kind: "saved", saved: { summary: this.summary(), headRevision: this.state.head.revision, head: changes.head === undefined ? null : this.state.head.content, parts } };
  }

  /**
   * Stores changes, and checks that each of them is something the person did and nothing they overwrite unseen.
   *
   * @param person - who saves
   * @param changes - the changes
   */
  private store(person: Person, changes: PartChanges): void {
    const before = wholeOf(this.state);
    const headBefore = this.state.head.content as Head;
    const saveId = changes.saveId ?? null;
    this.version++;
    this.lastSaver = person.user;
    const parts = new Map(this.state.parts);
    for (const { key, content } of changes.parts) {
      if (content === null || content === undefined) {
        parts.delete(key);
      } else {
        parts.set(key, { content: clone(content as Part), revision: this.version, saveId });
      }
    }
    const head = changes.head === undefined ? this.state.head : { content: clone(changes.head.content as Head), revision: this.version, saveId };
    this.state = { head, parts };
    const after = wholeOf(this.state);
    const returned = this.removals.allowed(person, headBefore, head.content as Head, this.events, this.next());
    this.violations.push(...returned.faults);
    this.removals.note(person, headBefore, head.content as Head, this.next());
    for (const atom of new Set([...before.keys(), ...after.keys()])) {
      const from = before.get(atom);
      const to = after.get(atom);
      if (from === to) {
        continue;
      }
      const seq = this.next();
      if (atom.includes("TWICE") && to !== undefined) {
        this.violations.push(`twice: ${atom} by ${person.user}`);
      }
      const word = person.words.filter((each) => each.atom === atom && each.value === to).at(-1);
      const latest = this.events.filter((each) => each.atom === atom).at(-1);
      if (returned.atoms.has(atom)) {
        // Somebody moved a layer out of what was removed, into it or inside it: the content survives.
      } else if (word === undefined && atom.includes("|c:") && latest?.by === person.user) {
        // Their other tab wrote the whole text without having seen this cell: at the end it has to be listed to them.
      } else if (word === undefined) {
        this.violations.push(`untouched: ${atom} ${from} -> ${to} by ${person.user}, who did not do that`);
      } else if (latest !== undefined && latest.by !== person.user && word.seq < latest.seq && !sawBefore(person, word, from, this.events)) {
        this.violations.push(`blind: ${atom} ${from} -> ${to} by ${person.user}, who never saw ${from}`);
      }
      this.events.push({ atom, from, to, by: person.user, seq });
    }
  }

  /**
   * Describes the document.
   *
   * @returns the summary
   */
  private summary(): object {
    return { module: "acme.board", version: this.version, updatedBy: { username: this.lastSaver, displayName: this.lastSaver } };
  }

  /**
   * Returns the page a person writes in.
   *
   * @param person - the person
   * @returns the page, if any
   */
  leader(person: Person): Page | undefined {
    return person.pages.find((page) => !page.dead && page.store !== null && page.leads);
  }

  /**
   * Opens the document in a page; it writes when no other page of the person does.
   *
   * @param page - the page
   */
  async open(page: Page): Promise<void> {
    if (page.store !== null || page.dead) {
      return;
    }
    const store = this.opens(page.bridge);
    const reads = this.leader(page.person) !== undefined;
    page.store = store;
    page.all.add(store);
    if (reads) {
      void store.setReading(true);
    } else {
      page.leads = true;
      // A store that writes already stays as it is; one the person comes back to may have been reading.
      void store.setReading(false);
    }
    store.want(Symbol("view"), KEYS);
    const stops = [
      store.onLayersKept((kept) => this.told(page.person, kept, store)),
      store.subscribe(() => {
        if (!page.dead) {
          this.removals.see(page.person, store);
          this.look(page.person, store);
        }
      }),
    ];
    page.stop = () => stops.forEach((stop) => stop());
    this.removals.see(page.person, store);
    await settle();
  }

  /**
   * Notes that a person was told which layers stay although they deleted them: their deletion is answered.
   *
   * @remarks
   * The notice names a group with what it holds, and the groups a layer lies in stay with it. Where such a layer lay
   * before is still the person's word, so it has to come back there, with one exception: a group that they deleted
   * after it and that does not stay cannot hold it.
   *
   * @param person - the person
   * @param kept - the layers of the notice
   * @param store - the store that told it
   */
  private told(person: Person, kept: readonly PartsLayerKept[], store: Store): void {
    const ids = new Set(kept.map((layer) => layer.id));
    const head = store.getSnapshot().head;
    const collect = (layers: readonly Layer[], inside: boolean): boolean =>
      layers.map((layer) => {
        const named = kept.some((each) => each.id === layer.id);
        const holdsOne = collect(layer.layers ?? [], inside || named);
        if (inside || named || holdsOne) {
          ids.add(layer.id);
        }
        return named || holdsOne;
      }).some(Boolean);
    collect(head?.layers ?? [], false);
    const deleted = (id: string): boolean => {
      const word = lastWord(person, `${HEAD_KEY}|p:${id}`);
      return word !== undefined && word.value === undefined;
    };
    for (const id of ids) {
      for (const place of ["p", "n", "v"]) {
        const atom = `${HEAD_KEY}|${place}:${id}`;
        const last = lastWord(person, atom);
        if (last !== undefined && last.value === undefined) {
          const isMoot = (word: Word): boolean => word.value === undefined || (place === "p" && !ids.has(word.value) && deleted(word.value));
          person.words = person.words.filter((word) => word.atom !== atom || !isMoot(word));
        }
      }
    }
  }

  /**
   * Lets another page of a person write when none does.
   *
   * @param person - the person
   */
  private passOn(person: Person): void {
    const next = this.leader(person) === undefined ? person.pages.find((page) => !page.dead && page.store !== null) : undefined;
    if (next !== undefined) {
      next.leads = true;
      void next.store?.setReading(false);
    }
  }

  /**
   * Leaves the document in a page that stays open.
   *
   * @param page - the page
   */
  async leave(page: Page): Promise<void> {
    const store = page.store;
    if (store === null) {
      return;
    }
    page.stop?.();
    page.store = null;
    page.leads = false;
    void store.close();
    await settle();
    this.passOn(page.person);
  }

  /**
   * Ends a page at once; what it sent still arrives.
   *
   * @param page - the page
   */
  async kill(page: Page): Promise<void> {
    if (page.dead) {
      return;
    }
    page.sent.forEach((arrive) => arrive());
    page.dead = true;
    page.store = null;
    page.leads = false;
    page.person.locks.end(page);
    await settle();
    this.passOn(page.person);
  }

  /**
   * Lets a frozen page run again.
   *
   * @param page - the page
   */
  async thaw(page: Page): Promise<void> {
    page.frozen = false;
    const late = page.late;
    page.late = [];
    await runAll(late);
  }

  /** Lets everything go that the network holds back. */
  async release(): Promise<void> {
    const held = this.pending;
    this.pending = [];
    await runAll(held);
  }

  /**
   * Lets one held request or answer through, whatever was held before it.
   *
   * @param share - which one, from 0 for the oldest up to but not including 1
   */
  async releaseOne(share: number): Promise<void> {
    await runAll(this.pending.splice(Math.floor(share * this.pending.length), 1));
  }

  /**
   * Notes when a store that has nothing left to save goes back to an older value of a part than it showed before.
   *
   * @param person - whose store it is
   * @param store - the store
   */
  private look(person: Person, store: Store): void {
    if (store.getSnapshot().status !== "saved") {
      return;
    }
    const seen = this.newest.get(store) ?? new Map<string, number>();
    this.newest.set(store, seen);
    for (const key of KEYS) {
      const part = shownIn(store, key);
      const shown = atomsOf(key, part);
      for (const atom of part === undefined ? [] : new Set(this.events.map((each) => each.atom).filter((each) => each.startsWith(`${key}|`)))) {
        const value = shown.get(atom);
        const stored = this.events.filter((each) => each.atom === atom && each.to === value).at(-1)?.seq ?? 0;
        const before = seen.get(atom) ?? 0;
        const isWritten = person.words.some((word) => word.atom === atom && word.value === value && word.seq > before);
        if (stored < before && !isWritten) {
          this.violations.push(`older: ${person.user} ${atom} shows ${value} again`);
        }
        seen.set(atom, Math.max(stored, before));
      }
    }
  }

  /**
   * Removes a part as a whole, or creates it where there is none.
   *
   * @param page - the page the person writes in; nothing happens without one
   * @param key - the part's key
   */
  toggle(page: Page | undefined, key: string): void {
    const store = page?.store;
    if (page === undefined || store === null || store === undefined) {
      return;
    }
    const before = clone(shownIn(store, key));
    const after: Part | undefined = before === undefined ? { a: this.text(), objects: [] } : undefined;
    if (store.editPart(key, () => after)) {
      this.log.push(`  ${page.person.user}, page ${page.person.pages.indexOf(page)}: whole ${this.note(page.person, key, before, after, true).join(" ")}`);
      page.person.remade.set(key, this.next());
      // Whoever removes the whole part gives up what they wrote in it and no longer saw there.
      const given = new Set(page.person.words.map(({ atom }) => atom).filter((atom) => after === undefined && atom.startsWith(`${key}|`)));
      for (const atom of given) {
        if (lastWord(page.person, atom)?.value !== undefined) {
          page.person.words.push({ atom, value: undefined, seq: this.next() });
        }
      }
    }
  }

  /**
   * Edits a content in a page and writes down what the person did.
   *
   * @param page - the page
   * @param key - the part's key, or `@head`
   * @param change - changes a copy of the content
   * @param kind - the name of the edit; an undo or a redo is not undone itself
   */
  edit(page: Page | undefined, key: string, change: (content: Content) => Content, kind: "edit" | "undo" | "redo" = "edit"): void {
    const store = page?.store;
    const before = store === null || store === undefined ? undefined : shownIn(store, key);
    if (page === undefined || store === null || store === undefined || before === undefined) {
      return;
    }
    const after = change(clone(before));
    if (JSON.stringify(after) === JSON.stringify(before) || !(key === HEAD_KEY ? store.editHead(() => after as Head) : store.editPart(key, () => after as Part))) {
      return;
    }
    const person = page.person;
    if ("layers" in before && "layers" in after) {
      const layers = [...atomsOf(HEAD_KEY, after).keys()].filter((atom) => atom.startsWith(`${HEAD_KEY}|p:`)).map((atom) => atom.slice(HEAD_KEY.length + 3));
      for (const id of layers.filter((each) => !isInOrder(before, after, each))) {
        person.ordered.add(find(after.layers, id)?.holder ?? "-");
      }
    }
    const changed = this.note(person, key, before, after, true);
    if (kind === "edit") {
      person.undo.push({ key, before: clone(before), after });
      person.redo = [];
    }
    this.log.push(`  ${person.user}, page ${person.pages.indexOf(page)}: ${kind} ${changed.join(" ")}`);
  }

  /**
   * Writes down what a person did to each place of a content.
   *
   * @param person - the person
   * @param key - the part's key, or `@head`
   * @param before - the content before
   * @param after - the content after
   * @param saw - whether they saw what was there before
   * @returns the changes in words
   */
  note(person: Person, key: string, before: Content | undefined, after: Content | undefined, saw: boolean): string[] {
    const was = atomsOf(key, before);
    const is = atomsOf(key, after);
    const changed = [...new Set([...was.keys(), ...is.keys()])].filter((atom) => was.get(atom) !== is.get(atom));
    for (const atom of changed) {
      person.words.push({ atom, value: is.get(atom), seq: this.next(), ...(saw ? { prev: was.get(atom) } : {}) });
    }
    return changed.map((atom) => `${atom}:${was.get(atom)}:${is.get(atom)}`);
  }
}

/**
 * Runs callbacks one after the other.
 *
 * @param callbacks - the callbacks
 */
async function runAll(callbacks: readonly (() => void)[]): Promise<void> {
  for (const callback of callbacks) {
    callback();
    await settle();
  }
}

/**
 * Returns what a person did last to a place.
 *
 * @param person - the person
 * @param atom - the place
 * @returns their last word on it, if any
 */
function lastWord(person: Person, atom: string): Word | undefined {
  return person.words.filter((word) => word.atom === atom).at(-1);
}

/**
 * Returns a content as a store shows it.
 *
 * @param store - the store
 * @param key - the part's key, or `@head`
 * @returns the content, if it is there
 */
function shownIn(store: Store, key: string): Content | undefined {
  const snapshot = store.getSnapshot();
  return (key === HEAD_KEY ? snapshot.head : snapshot.parts.get(key)) ?? undefined;
}

/** What a person does in a light script, and in one that fills many parts. */
const EDITS = {
  mixed: ["rename", "show", "show", "title", "add", "move", "move", "remove", "remove", "remove", "field", "step", "thing", "dropStep", "addThing", "dropThing"],
  parts: ["field", "field", "field", "step", "thing", "rename"],
} as const;

/** What else happens, each with the share of the script up to which it is picked. */
const EVENTS: readonly (readonly [string, number])[] = [
  ["undo", 0.54],
  ["redo", 0.57],
  ["net", 0.67],
  ["release", 0.71],
  ["back", 0.76],
  ["leave", 0.79],
  ["kill", 0.83],
  ["tab", 0.88],
  ["take", 0.91],
  ["freeze", 0.93],
  ["sign", 0.945],
  ["use", 0.96],
  ["rule", 0.967],
  ["bad", 0.985],
  ["day", 0.99],
  ["refresh", 0.995],
  ["decide", 1],
];

/** The networks a script picks from. */
const NETS: readonly Net[] = ["ok", "ok", "ok", "offline", "lose", "before", "after", "beforeAll"];

/** The pauses a script picks from, in milliseconds. */
const PAUSES = [0, 0, 100, 600, 900, 900, 2500, 6000, 12_000, 25_000] as const;

/** What only a person in front of a running page does. */
const NEEDS_A_PERSON = new Set<string>([...EDITS.mixed, "undo", "redo", "bad", "decide", "back", "leave", "refresh"]);

/**
 * Writes the script of a seed.
 *
 * @param seed - the seed
 * @returns the operations
 */
function scriptOf(seed: number): Op[] {
  const next = random(seed);
  const pick = <T>(list: readonly T[]): T => list[Math.floor(next() * list.length)] as T;
  const alone = next() < 0.35;
  const edits: readonly string[] = next() < 0.3 ? EDITS.parts : EDITS.mixed;
  return Array.from({ length: 10 + Math.floor(next() * 22) }, () => {
    const who = alone ? 0 : next() < 0.72 ? 0 : 1;
    const kind = next();
    const op = { who, pg: Math.floor(next() * 2), a: next(), b: next(), c: next() };
    const t = kind < 0.44 ? pick(edits) : (EVENTS.find(([, share]) => kind < share)?.[0] ?? "decide");
    return { ...op, t, ...(t === "net" ? { m: pick(NETS) } : {}), ms: pick(PAUSES) };
  });
}

/** What an operation of a step in the scripts about late answers is: who does it, 0 or 1, what, and how long after it. */
type Beat = readonly [who: 0 | 1, t: string, ms: number, m?: Net];

/** How long a store takes until it sends what was written. */
const SENT = 900;

/**
 * The steps the scripts about late answers are put together from: what one person does in a row, or the other one
 * between two of their steps. What an answer waits for is decided by the steps after it.
 */
const LATE_STEPS: readonly (readonly Beat[])[] = [
  [[0, "net", 0, "before"], [0, "edit", SENT]],
  [[0, "net", 0, "after"], [0, "edit", SENT]],
  [[0, "net", 0, "before"], [0, "whole", SENT]],
  [[0, "net", 0, "after"], [0, "whole", SENT]],
  [[0, "edit", 0]],
  [[0, "edit", SENT]],
  [[0, "undo", 0]],
  [[0, "undo", SENT]],
  [[0, "whole", SENT]],
  [[0, "net", 0, "ok"]],
  [[0, "net", 0, "ok"], [0, "back", 100]],
  [[0, "net", 0, "lateReads"], [0, "back", 100]],
  [[0, "net", 0, "lateReads"], [0, "refresh", 100]],
  [[0, "back", 100]],
  [[0, "tab", 100]],
  [[0, "take", 0], [0, "edit", 100]],
  [[0, "take", SENT]],
  [[1, "edit", SENT]],
  [[1, "edit", SENT]],
  [[1, "whole", SENT]],
  [[1, "whole", SENT], [1, "whole", SENT]],
  [[0, "one", 100]],
  [[0, "one", 100]],
  [[0, "one", SENT]],
  [[0, "release", SENT]],
  [[0, "decide", SENT]],
];

/**
 * Writes the script of a seed about answers that arrive late: few parts, so that the same one is written again and
 * again, by one person in two tabs or by two.
 *
 * @param seed - the seed
 * @returns the operations
 */
function lateScriptOf(seed: number): Op[] {
  const next = random(seed ^ 0x2545f491);
  const pick = <T>(list: readonly T[]): T => list[Math.floor(next() * list.length)] as T;
  const alone = next() < 0.2;
  const parts = next() < 0.8 ? 1 : 2;
  // Each script leaves some steps out, so that it takes the others often enough for them to meet.
  const some = LATE_STEPS.filter(() => next() < 0.5);
  const steps = some.length === 0 ? LATE_STEPS : some;
  return Array.from({ length: 12 + Math.floor(next() * 20) }, () => pick(steps)).flatMap((step) =>
    step.map(([who, what, ms, m]) => {
      const t = what === "edit" ? pick(["cell", "cell", "cell", "field", "step"]) : what;
      return { who: alone ? 0 : who, pg: Math.floor(next() * 2), a: (next() * parts) / KEYS.length, b: next(), c: next(), t, ...(m === undefined ? {} : { m }), ms };
    }),
  );
}

/**
 * Edits a layer, a part or the title as an operation says.
 *
 * @param world - the world
 * @param page - the page the person writes in
 * @param op - the operation
 * @returns `false` when the operation is no edit
 */
function edit(world: World, page: Page | undefined, op: Op): boolean {
  const id = LAYERS[Math.floor(op.a * LAYERS.length)] as string;
  const part = KEYS[Math.floor(op.a * KEYS.length)] as string;
  const thingId = op.b < 0.5 ? "o1" : "o2";
  const stepId = 1 + Math.floor(op.c * 3);
  const inHead = (change: (head: Head, found: Found | null) => void): true => {
    world.edit(page, HEAD_KEY, (content) => {
      change(content as Head, find((content as Head).layers, id));
      return content;
    });
    return true;
  };
  const inPart = (change: (part: Part, thing: Thing | undefined) => void): true => {
    world.edit(page, part, (content) => {
      // A part that was removed and created again beside this may have lost its list.
      change(content as Part, ((content as { readonly objects?: Thing[] }).objects ?? []).find((each) => each.id === thingId));
      return content;
    });
    return true;
  };
  switch (op.t) {
    case "rename":
      return inHead((_head, found) => {
        if (found !== null) {
          found.layer.name = world.text();
        }
      });
    case "show":
      return inHead((_head, found) => {
        if (found !== null) {
          found.layer.visible = !found.layer.visible;
        }
      });
    case "title":
      return inHead((head) => {
        head.title = world.text();
      });
    case "add":
      return inHead((head) => {
        const name = world.text();
        insert(head, op.b < 0.5 ? (op.c < 0.5 ? "g" : "h") : null, Math.floor(op.a * 4), { id: `N${name}`, name, visible: true });
      });
    case "move":
      return inHead((head, found) => {
        const holder = [null, "g", "h"][Math.floor(op.b * 3)] ?? null;
        if (found !== null && (holder === null || (!holds(found.layer, holder) && find(head.layers, holder) !== null))) {
          found.list.splice(found.index, 1);
          insert(head, holder, Math.floor(op.c * 4), found.layer);
        }
      });
    case "remove":
      return inHead((_head, found) => void found?.list.splice(found.index, 1));
    case "field":
      return inPart((content) => {
        content[op.b < 0.7 ? "a" : "b"] = world.text();
      });
    case "cell":
      return inPart((content) => {
        content.cells = cellsOf(content).with(Math.floor(op.b * 3), world.text()).join(",") + CELL_TAIL;
      });
    case "whole":
      world.toggle(page, part);
      return true;
    case "thing":
      return inPart((_content, thing) => {
        if (thing !== undefined) {
          thing.name = world.text();
        }
      });
    case "step":
      return inPart((_content, thing) => {
        const step = thing?.steps.find((each) => each.id === stepId);
        if (step !== undefined) {
          step.t = world.text();
        } else {
          thing?.steps.push({ id: stepId, t: world.text() });
        }
      });
    case "dropStep":
      return inPart((_content, thing) => {
        if (thing !== undefined) {
          thing.steps = thing.steps.filter((each) => each.id !== stepId);
        }
      });
    case "addThing":
      return inPart((content) => {
        const name = world.text();
        content.objects.push({ id: `O${name}`, name, steps: [{ id: 1, t: name }] });
      });
    case "dropThing":
      return inPart((content) => {
        content.objects = content.objects.filter((each) => each.id !== thingId);
      });
    case "bad":
      return inPart((content) => {
        if (content.bad === undefined) {
          content.bad = "yes";
        } else {
          delete content.bad;
        }
      });
    default:
      return false;
  }
}

/**
 * Says whether a listed version is about a place: what it does not name was merged, and dismissing the version does
 * not give it up.
 *
 * @param conflict - the version
 * @param shown - the content as it is shown
 * @param atom - the place
 * @returns `true` when it is
 */
function isAbout(conflict: PartConflict, shown: Content | undefined, atom: string): boolean {
  if (conflict.key !== HEAD_KEY || conflict.paths.length === 0) {
    return true;
  }
  if (!/\|[pnv]:/.test(atom)) {
    return conflict.paths.some((path) => path[0] === "title");
  }
  const id = atom.slice(HEAD_KEY.length + 3);
  const isInside = (content: unknown, group: string): boolean => {
    const found = find((content as Head | undefined)?.layers ?? [], group);
    return found !== null && holds(found.layer, id);
  };
  return conflict.paths.some((path) => {
    const element = path.filter((segment) => typeof segment === "object").at(-1);
    return element === undefined || isInside(conflict.discarded, String(element.id)) || isInside(shown, String(element.id)) || element.id === id;
  });
}

/**
 * Says whether one of a person's open tabs lists a word of theirs, the tab that writes or one that only reads.
 *
 * @param person - the person
 * @param word - the word
 * @returns `true` when one does
 */
function isListedInAnyTab(person: Person, word: Word): boolean {
  const key = word.atom.slice(0, word.atom.indexOf("|"));
  return person.pages.some(({ store }) =>
    store?.getSnapshot().conflicts.some(
      (conflict) => conflict.key === key && isAbout(conflict, shownIn(store, key), word.atom) && atomsOf(key, conflict.discarded as Content | undefined).get(word.atom) === word.value,
    ),
  );
}

/**
 * Takes a listed version back and checks what that did at once: no layer or object is there twice or lacks a part of
 * itself, and nothing that
 * was gone returns without the value the person kept.
 *
 * @param person - the person
 * @param store - the store that lists the version
 * @param conflict - the version
 * @returns whether the store took it, and what was wrong
 */
function press(person: Person, store: Store, conflict: PartConflict): readonly [boolean, readonly string[]] {
  const was = atomsOf(conflict.key, clone(shownIn(store, conflict.key)));
  const isTaken = store.keepMine(conflict.id);
  const is = atomsOf(conflict.key, shownIn(store, conflict.key));
  const faults = [...is.keys()].filter((atom) => /\|(TWICE|HOLLOW):/.test(atom) && !was.has(atom)).map((atom) => `broken: ${person.user} ${atom} by keeping their version`);
  const returned = [...is.keys()].filter((atom) => atom.startsWith(`${HEAD_KEY}|p:`) && !was.has(atom));
  if (conflict.key !== HEAD_KEY || returned.length === 0) {
    return [isTaken, faults];
  }
  const kept = atomsOf(conflict.key, conflict.discarded as Content | undefined);
  for (const path of conflict.paths) {
    const last = path.at(-1);
    const element = typeof last === "object" ? last : path.at(-2);
    if (typeof element !== "object") {
      continue;
    }
    const marks = typeof last === "object" ? ["n", "v"] : [last === "name" ? "n" : "v"];
    for (const atom of marks.map((mark) => `${HEAD_KEY}|${mark}:${element.id}`).filter((each) => kept.has(each) && is.get(each) !== kept.get(each))) {
      faults.push(`unkept: ${person.user} ${atom} is ${is.get(atom)}, kept was ${kept.get(atom)}, and ${returned.join(" ")} returned`);
    }
  }
  return [isTaken, faults];
}

/**
 * Lets a person decide about the first version listed to them.
 *
 * @param world - the world
 * @param page - the page
 * @param keeps - whether they take their version back
 */
function decide(world: World, page: Page | undefined, keeps: boolean): void {
  const store = page?.store;
  const conflict = store?.getSnapshot().conflicts[0];
  if (page === undefined || store === null || store === undefined || conflict === undefined) {
    return;
  }
  const { person } = page;
  const before = clone(shownIn(store, conflict.key));
  if (keeps) {
    const [isTaken, faults] = press(person, store, conflict);
    world.violations.push(...faults);
    if (isTaken) {
      world.note(person, conflict.key, before, shownIn(store, conflict.key), false);
    }
    return;
  }
  store.takeTheirs(conflict.id);
  const given = atomsOf(conflict.key, conflict.discarded as Content | undefined);
  const shown = atomsOf(conflict.key, before);
  // What is shown as they wanted it is not given up with the version. What is given up is no word of theirs any more,
  // and neither is what they had there before it: they took what the store shows instead, so nothing of theirs is at
  // stake there until they write it again.
  const isGivenUp = ({ atom, value }: Word): boolean => atom.startsWith(`${conflict.key}|`) && given.get(atom) === value && shown.get(atom) !== value && isAbout(conflict, before, atom);
  const givenUp = new Set(person.words.filter(isGivenUp).map(({ atom }) => atom));
  person.words = person.words.filter((word) => !isGivenUp(word));
  for (const atom of givenUp) {
    person.words.push({ atom, value: shown.get(atom), seq: world.next(), isGiven: true });
  }
  // Theirs stands: what they had made of the part before they last removed or created it was gone by then already.
  const remade = conflict.kind === "removed-by-them" && before === undefined ? Number.POSITIVE_INFINITY : (person.remade.get(conflict.key) ?? 0);
  const isGone = ({ atom }: Word): boolean => atom.startsWith(`${conflict.key}|`) && (conflict.kind !== "edited-both" || (given.get(atom) !== shown.get(atom) && isAbout(conflict, before, atom)));
  person.words.filter((word) => word.seq < remade && isGone(word)).forEach((word) => (word.isGiven = true));
}

/**
 * Lets one operation of a script happen.
 *
 * @param world - the world
 * @param op - the operation
 * @returns a promise that settles once it has happened
 */
async function apply(world: World, op: Op): Promise<void> {
  const person = world.people[op.who === 0 ? 0 : 1];
  const living = (): Page[] => person.pages.filter((page) => !page.dead);
  const page = world.leader(person) ?? living()[0];
  // Unsaved parts that no longer fit into the backup are told at once and keep the header at "not saved" until they
  // are saved: the person keeps the tab open until then, online or not.
  const isFull = (each: Page): boolean => [...each.all].some((store) => store.getSnapshot().backupFull);
  const stays = (each: Page): boolean => isFull(each);
  if (page?.frozen === true && NEEDS_A_PERSON.has(op.t)) {
    await world.thaw(page);
  }
  world.log.push(`${op.t} ${person.user} ${op.m ?? ""} +${op.ms}`);
  if (edit(world, page, op)) {
    return;
  }
  switch (op.t) {
    case "undo":
    case "redo": {
      const [from, to] = op.t === "undo" ? [person.undo, person.redo] : [person.redo, person.undo];
      const step = page === undefined ? undefined : from.pop();
      if (step !== undefined) {
        const [was, is] = op.t === "undo" ? [step.after, step.before] : [step.before, step.after];
        world.edit(page, step.key, (content) => revert(content, was, is), op.t);
        to.push(step);
      }
      return;
    }
    case "net": {
      const pages = living();
      const chosen = pages[op.pg % Math.max(1, pages.length)];
      if (chosen !== undefined) {
        chosen.net = op.m ?? "ok";
      }
      return;
    }
    case "release":
      return world.release();
    case "one":
      return world.releaseOne(op.b);
    case "back":
      if (page !== undefined && !stays(page) && !(isFull(page) && page.net !== "ok" && op.b < 0.5)) {
        await world.leave(page);
        await world.clock.advance(Math.floor(op.c * 300));
        await world.open(page);
        page.leads ||= world.leader(person) === undefined;
      }
      return;
    case "leave":
      return page === undefined || stays(page) ? undefined : world.leave(page);
    case "kill":
      if (page !== undefined) {
        // A page that dies within half a second of an edit has not written its backup yet.
        await world.clock.advance(600);
        if (!isFull(page)) {
          await world.kill(page);
        }
        if (!living().some((each) => each.store !== null)) {
          await world.open(world.page(person));
        }
      }
      return;
    case "tab": {
      const empty = living().find((each) => each.store === null);
      if (living().length < 3 && (empty === undefined || op.b >= 0.5)) {
        await world.open(world.page(person));
      } else if (empty !== undefined) {
        await world.open(empty);
      }
      return;
    }
    case "take":
      takeOver(world, person);
      return;
    case "freeze":
      if (page?.frozen === true) {
        await world.thaw(page);
      } else if (page !== undefined) {
        await world.clock.advance(600);
        page.frozen = true;
      }
      return;
    case "sign":
      person.signedOut = !person.signedOut;
      return;
    case "use":
      toggle(world.used, LAYERS[Math.floor(op.a * LAYERS.length)] as string);
      return;
    case "rule":
      toggle(world.rules, KEYS[Math.floor(op.a * KEYS.length)] as string);
      return;
    case "day":
      return world.clock.jump(86_400_000);
    case "refresh":
      void page?.store?.refresh();
      return;
    default:
      decide(world, page, op.b < 0.6);
  }
}

/**
 * Adds a value to a set, or removes it when it is there.
 *
 * @param set - the set
 * @param value - the value
 */
function toggle(set: Set<string>, value: string): void {
  if (!set.delete(value)) {
    set.add(value);
  }
}

/**
 * Lets another tab of a person take the writing over.
 *
 * @param world - the world
 * @param person - the person
 */
function takeOver(world: World, person: Person): void {
  const next = person.pages.find((page) => !page.dead && page.store !== null && !page.leads);
  const former = world.leader(person);
  if (next === undefined) {
    return;
  }
  if (former !== undefined) {
    former.leads = false;
    const giveUp = (): void => {
      if (former.store !== null && !former.leads) {
        void former.store.setReading(true);
      }
    };
    // A frozen page hears of it when it runs again.
    if (former.frozen) {
      former.late.push(giveUp);
    } else {
      giveUp();
    }
  }
  next.leads = true;
  void next.store?.setReading(false);
}

/** A last word that is not what the server holds. */
interface OpenWord {
  readonly person: Person;
  readonly word: Word;
  readonly stored: string | undefined;
}

/**
 * Finds the last words that are neither stored nor were stored and changed by someone else later.
 *
 * @param world - the world
 * @param person - whose words
 * @returns the words
 */
function openWords(world: World, person: Person): OpenWord[] {
  const stored = wholeOf(world.state);
  const last = new Map(person.words.map((word) => [word.atom, word]));
  return [...last.values()].flatMap((word) => {
    const now = stored.get(word.atom);
    if (now === word.value || word.isGiven === true || (word.value === undefined && /\|[nv]:/.test(word.atom))) {
      // The name and the visibility of a deleted layer are gone with it: the layer itself says so.
      return [];
    }
    const changes = world.events.filter((each) => each.atom === word.atom);
    const isUndoOfNothing = person.words.some(
      (each) => each.atom === word.atom && each.prev === word.value && !changes.some((change) => change.by === person.user && change.seq > each.seq),
    );
    if (isUndoOfNothing) {
      // They took their own change back before any of it was stored: nothing of theirs is at stake here.
      return [];
    }
    const earlier = changes.filter((each) => each.seq < word.seq).at(-1);
    let stood = (earlier === undefined ? (changes[0] === undefined ? now : changes[0].from) : earlier.to) === word.value;
    let end: StoredChange | null = null;
    for (const change of changes.filter((each) => each.seq > word.seq)) {
      if (change.to === word.value) {
        stood = true;
        end = null;
      } else if (change.from === word.value) {
        end = change;
      }
    }
    return stood && end !== null && end.by !== person.user ? [] : [{ person, word, stored: now }];
  });
}

/**
 * Runs a script and checks every last word at its end.
 *
 * @param seed - the seed the ids of the stores come from
 * @param ops - the script
 * @param only - the position of the one listed version to take back at the end; every version when absent
 * @param opens - opens the document's store in a page
 * @param reopens - whether everyone closes all their tabs and opens the document afresh before the end is judged;
 *   otherwise the tabs stay open, and only a person without one opens the document
 * @returns what it found
 */
async function play(seed: number, ops: readonly Op[], only?: number, opens: Opens = OURS, reopens = true): Promise<Outcome> {
  const ids = random(seed ^ 0x5bd1e995);
  const original = crypto.getRandomValues.bind(crypto);
  crypto.getRandomValues = <T extends ArrayBufferView | null>(array: T): T => {
    const bytes = array as unknown as Uint8Array;
    bytes.forEach((_, index) => (bytes[index] = Math.floor(ids() * 256)));
    return array;
  };
  try {
    const world = new World(opens);
    for (const person of world.people) {
      await world.open(world.page(person));
    }
    await world.clock.advance(100);
    for (const op of ops) {
      await apply(world, op);
      await settle();
      const person = world.people[op.who === 0 ? 0 : 1];
      const living = person.pages.filter((page) => !page.dead);
      if (!living.some((page) => page.store !== null) && op.a < 0.6) {
        await world.open(living[0] ?? world.page(person));
      }
      await world.clock.advance(op.ms);
    }
    return await conclude(world, seed, ops, only, opens, reopens);
  } finally {
    crypto.getRandomValues = original;
  }
}

/**
 * Lets everything work again, has everyone look at the document and looks for each last word.
 *
 * @param world - the world
 * @param seed - the seed
 * @param ops - the script
 * @param only - the position of the one version to take back, as in {@link play}
 * @param opens - opens the document's store in a page
 * @param reopens - whether everyone opens the document afresh first, as in {@link play}
 * @returns what it found
 */
async function conclude(world: World, seed: number, ops: readonly Op[], only: number | undefined, opens: Opens, reopens: boolean): Promise<Outcome> {
  const { people, clock } = world;
  world.lenient = true;
  for (const person of people) {
    person.signedOut = false;
    for (const page of person.pages) {
      page.net = "ok";
      if (page.frozen) {
        await world.thaw(page);
      }
    }
  }
  await world.release();
  await clock.advance(70_000);
  for (const person of reopens ? people : []) {
    for (const page of person.pages) {
      await world.leave(page);
    }
    await clock.advance(30_000);
    for (const page of person.pages) {
      await world.kill(page);
    }
    await clock.advance(50_000);
  }
  const fresh = new Map<Person, Store>();
  for (const round of [0, 1]) {
    for (const person of people) {
      if (round === 0) {
        const page = (reopens ? undefined : world.leader(person)) ?? world.page(person);
        if (page.store === null) {
          await world.open(page);
        }
        fresh.set(person, page.store as unknown as Store);
      }
      await clock.advance(35_000);
      void fresh.get(person)?.refresh();
      await clock.advance(35_000);
    }
  }
  const sorted = (atoms: Map<string, string>): string => JSON.stringify([...atoms].sort());
  // A part the server refused stays in a tab that is open: it is shown there and named as not saved.
  const refused = new Map<Person, Map<string, string>>();
  for (const [person, store] of fresh) {
    const shown = atomsOf(HEAD_KEY, shownIn(store, HEAD_KEY));
    KEYS.forEach((key) => atomsOf(key, shownIn(store, key), shown));
    const { status, rejected } = store.getSnapshot();
    const isRefused = ([atom]: readonly [string, string]): boolean => !reopens && status === "rejected" && [...rejected.keys()].some((key) => atom.startsWith(`${key}|`));
    refused.set(person, new Map([...shown].filter(isRefused)));
    const others = (atoms: Map<string, string>): Map<string, string> => new Map([...atoms].filter((entry) => !isRefused(entry)));
    if (sorted(others(shown)) !== sorted(others(wholeOf(world.state))) || (status !== "saved" && refused.get(person)?.size === 0)) {
      world.violations.push(`end: ${person.user} does not see what is stored, status ${status}`);
    }
  }
  for (const [person, store] of fresh) {
    const others = person.pages.flatMap((page) => (page.store === null || page.store === store ? [] : [page.store]));
    [store, ...others].forEach((each) => world.removals.see(person, each));
  }
  world.violations.push(...world.removals.untold(world.state.head.content as Head));
  const alone = new Set<string>();
  const open = people.map((person) => openWords(world, person));
  for (const [index, person] of people.entries()) {
    const { status, rejected } = (fresh.get(person) as Store).getSnapshot();
    const isNamed = ({ word }: OpenWord): boolean =>
      !reopens &&
      ((status === "rejected" && rejected.has(word.atom.slice(0, word.atom.indexOf("|"))) && refused.get(person)?.get(word.atom) === word.value) || isListedInAnyTab(person, word));
    const words = (open[index] ?? []).filter((each) => !isNamed(each));
    if (words.length > 0) {
      await takeBack(world, person, fresh.get(person) as Store, words, alone, only, (position) => play(seed, ops, position, opens, reopens));
    }
  }
  return { violations: [...new Set(world.violations)], log: world.log, alone };
}

/**
 * Takes the versions listed to a person back, for real, and checks that each open word is stored then.
 *
 * @remarks
 * Where two versions contain one place, taking both back leaves only one of them. So a word that is not there
 * afterwards is looked for once more with each version taken back alone.
 *
 * @param world - the world
 * @param person - the person
 * @param store - their store
 * @param words - the open words
 * @param alone - receives the words the one version brought back
 * @param only - the position of the one version to take back, as in {@link play}
 * @param again - runs the script once more and takes one version back
 */
async function takeBack(
  world: World,
  person: Person,
  store: Store,
  words: readonly OpenWord[],
  alone: Set<string>,
  only: number | undefined,
  again: (position: number) => Promise<Outcome>,
): Promise<void> {
  const listed = [...store.getSnapshot().conflicts];
  const before = world.state;
  const violations = world.violations;
  // What the check itself presses is no edit of the person, so what it stores counts for nothing.
  world.violations = [];
  const pressed: string[] = [];
  for (const [position, conflict] of listed.entries()) {
    if (only === undefined || only === position) {
      pressed.push(...press(person, store, conflict)[1]);
    }
  }
  await world.clock.advance(20_000);
  world.violations = violations;
  violations.push(...pressed);
  const stored = wholeOf(world.state);
  for (const { word, stored: was } of words) {
    const name = `${person.user} ${word.atom}`;
    // A notice that a layer stays answers the word as well.
    let isKept = stored.get(word.atom) === word.value || !person.words.includes(word);
    if (only !== undefined) {
      if (isKept) {
        alone.add(name);
      }
      continue;
    }
    for (let position = 0; position < listed.length && !isKept; position++) {
      isKept = (await again(position)).alone.has(name);
    }
    if (!isKept) {
      violations.push(`lost: ${name} should be ${word.value}, is ${was}, and no listed version brings it back`);
    }
  }
  world.state = before;
}

/**
 * Reads a short script, one operation per entry: what happens, who does it in which of their tabs, the three choices
 * in thousandths and the pause after it in milliseconds.
 *
 * @param lines - the operations, for example `"net:lose 01 349 160 921 900"`
 * @returns the script
 */
function readScript(lines: readonly string[]): Op[] {
  return lines.map((line) => {
    const [what = "", where = "", a, b, c, ms] = line.split(" ");
    const [t = "", m] = what.split(":");
    const share = (text: string | undefined): number => Number(text) / 1000;
    return { who: Number(where[0]), pg: Number(where[1]), a: share(a), b: share(b), c: share(c), t, ...(m === undefined ? {} : { m: m as Net }), ms: Number(ms) };
  });
}

/** Scripts an earlier failure was found with, made as short as they go, with the seed the ids of the tabs come from. */
const FOUND: readonly { readonly seed: number; readonly what: string; readonly script: readonly string[] }[] = [
  {
    seed: 13597,
    what: "a change undone in a second tab while its save is under way stays undone",
    script: [
      "tab 00 11 830 431 0",
      "net:lose 01 787 824 664 0",
      "net:before 00 734 994 45 0",
      "thing 01 64 349 100 25000",
      "back 01 552 303 374 0",
      "undo 00 254 329 753 0",
      "net:offline 00 196 807 121 0",
      "tab 01 570 969 573 900",
      "take 01 277 296 91 0",
    ],
  },
  {
    seed: 24245,
    what: "an object undone and redone across two tabs stays",
    script: [
      "addThing 01 402 944 208 0",
      "net:beforeAll 00 402 411 831 0",
      "back 00 695 354 747 0",
      "tab 00 84 502 228 0",
      "undo 00 647 565 570 0",
      "back 00 445 186 702 0",
      "redo 00 333 133 316 0",
      "leave 01 469 67 582 0",
      "back 00 48 512 62 0",
    ],
  },
  {
    seed: 27744,
    what: "a group restored after a save without it keeps its place when the next tab takes over",
    script: [
      "net:before 01 881 380 122 0",
      "remove 01 899 953 894 0",
      "freeze 00 370 922 259 900",
      "undo 01 502 235 187 0",
      "step 00 702 294 298 2500",
      "rename 00 266 556 254 0",
      "tab 01 55 948 726 0",
      "take 00 557 870 406 0",
      "addThing 00 528 504 132 12000",
      "show 00 466 116 578 6000",
    ],
  },
  {
    seed: 30804,
    what: "a title typed before leaving and returning twice survives the end of the page",
    script: [
      "net:after 01 133 174 117 0",
      "addThing 01 229 376 446 0",
      "tab 00 8 722 923 900",
      "title 01 680 559 206 0",
      "back 01 624 690 94 0",
      "back 00 132 369 646 0",
      "kill 01 251 880 852 0",
    ],
  },
  {
    seed: 30936,
    what: "a group deleted during a lost save and a layer added to it in the next tab: the deletion is listed",
    script: [
      "rename 00 814 783 735 0",
      "net:before 00 21 470 305 0",
      "tab 00 229 252 96 25000",
      "undo 00 654 489 28 0",
      "remove 01 916 105 284 0",
      "leave 01 148 742 992 0",
      "add 00 170 275 989 900",
      "release 00 743 927 546 12000",
      "decide 01 167 844 43 0",
    ],
  },
  {
    seed: 31441,
    what: "an undo, a redo and an undo in three visits end undone",
    script: [
      "field 01 243 56 777 900",
      "net:after 00 750 682 914 0",
      "tab 00 424 704 627 0",
      "undo 01 806 163 458 900",
      "field 01 878 313 93 0",
      "back 01 943 22 30 0",
      "undo 00 339 899 485 0",
      "redo 01 569 180 254 0",
      "back 01 306 850 754 0",
      "undo 00 43 357 320 0",
    ],
  },
  {
    seed: 45900,
    what: "a group that came back, with a layer deleted from it in the next tab: the layer stays deleted or is listed",
    script: [
      "net:beforeAll 01 657 363 12 0",
      "add 01 988 759 494 25000",
      "tab 01 109 164 964 900",
      "dropThing 00 539 273 137 600",
      "net:ok 01 582 19 356 6000",
      "dropStep 00 279 947 601 100",
      "undo 00 286 200 519 600",
      "remove 01 982 640 274 25000",
      "undo 00 360 528 932 600",
      "take 01 865 801 191 2500",
      "remove 00 330 734 128 2500",
      "back 01 111 879 16 0",
    ],
  },
  {
    seed: 72260,
    what: "a name undone while its save is under way, before the page ends",
    script: [
      "net:before 00 369 870 788 0",
      "rename 00 515 671 177 900",
      "undo 01 816 831 673 0",
      "kill 01 694 138 191 0",
    ],
  },
  {
    seed: 72379,
    what: "a field undone after its save got no answer, before the person leaves and returns",
    script: [
      "field 00 484 835 895 0",
      "net:lose 01 537 405 986 900",
      "undo 01 367 796 249 0",
      "back 00 392 495 88 0",
    ],
  },
  {
    seed: 72953,
    what: "a step undone after its save was stored without an answer, before the page ends",
    script: [
      "net:after 00 726 107 626 0",
      "step 01 604 954 655 900",
      "undo 01 969 940 641 0",
      "back 00 593 480 475 25000",
    ],
  },
  {
    seed: 24246,
    what: "an object redone in a second tab stays when the first tab's save is answered after its undo",
    script: [
      "net:before 00 402 411 831 0",
      "addThing 01 402 944 208 900",
      "tab 00 84 502 228 0",
      "undo 00 647 565 570 0",
      "back 00 445 186 702 0",
      "redo 00 333 133 316 0",
      "leave 01 469 67 582 0",
      "back 00 48 512 62 0",
    ],
  },
  {
    seed: 74717,
    what: "a field undone in a second tab stays undone when the first tab returns during its save",
    script: [
      "field 01 33 236 293 0",
      "net:before 00 453 461 328 25000",
      "tab 01 484 335 735 0",
      "back 01 879 228 155 0",
      "undo 00 395 412 87 0",
      "back 01 836 577 411 0",
    ],
  },
  {
    seed: 981462,
    what: "a step removed and brought back stays, and the step with the same id in another object too, when a backup is merged",
    script: [
      "dropStep 00 351 224 106 0",
      "freeze 00 322 797 808 0",
      "kill 00 272 363 289 900",
      "undo 00 614 839 895 900",
      "kill 01 567 211 377 0",
    ],
  },
  {
    seed: 74091,
    what: "a layer moved right after leaving and returning during the save of its removal",
    script: [
      "remove 01 847 254 564 0",
      "net:before 01 678 818 684 0",
      "leave 00 83 751 438 0",
      "move 00 417 50 615 0",
    ],
  },
  {
    seed: 73492,
    what: "an object named right after leaving and returning during the save of its removal",
    script: [
      "dropThing 00 124 481 150 0",
      "net:before 01 450 513 102 0",
      "back 01 648 266 309 0",
      "thing 00 21 31 667 0",
      "net:before 00 592 351 943 25000",
    ],
  },
  {
    seed: 75558,
    what: "an object removed right after leaving and returning during the save of a removed layer",
    script: [
      "net:before 00 284 538 151 0",
      "remove 01 915 565 466 0",
      "leave 01 197 884 315 0",
      "dropThing 00 853 504 960 900",
      "step 00 997 759 912 0",
    ],
  },
  {
    seed: 13005946,
    what: "a group removed in a second tab while the first one had moved it and a layer out of it without being seen",
    script: [
      "net:after 01 208 476 691 600",
      "dropStep 01 305 351 299 900",
      "tab 00 528 163 590 0",
      "move 01 444 124 424 6000",
      "move 01 961 116 117 600",
      "take 00 69 370 684 900",
      "remove 00 930 882 850 6000",
    ],
  },
  {
    seed: 860,
    what: "a stroke that a left tab could not save is listed when another tab painted the same chunk without having seen it",
    script: [
      "net:before 01 215 978 155 0",
      "cell 01 357 256 285 900",
      "back 01 341 689 195 100",
      "cell 01 92 511 468 900",
      "tab 01 237 295 695 100",
      "back 01 136 541 918 100",
      "cell 01 67 696 232 900",
    ],
  },
  {
    seed: 1248,
    what: "a stroke taken back in a left tab is listed when another tab painted the same chunk without having seen that",
    script: [
      "net:after 00 161 191 548 0",
      "cell 00 57 407 411 900",
      "tab 01 157 636 983 100",
      "undo 01 194 997 638 0",
      "net:lateReads 00 158 784 990 0",
      "back 00 76 743 362 100",
      "net:after 01 37 107 285 0",
      "step 00 68 630 369 900",
      "cell 00 64 294 65 900",
      "net:lateReads 01 172 673 511 0",
      "back 00 190 142 200 100",
      "take 01 59 8 700 0",
    ],
  },
  {
    seed: 112,
    what: "a removal that another tab takes over from a backup is not taken for older than a part that was missing before",
    script: [
      "whole 01 236 362 967 900",
      "net:before 00 106 493 751 0",
      "whole 00 281 387 865 900",
      "tab 01 59 768 996 0",
      "whole 00 242 892 31 0",
      "back 00 239 327 815 0",
    ],
  },
  {
    seed: 204919,
    what: "a cell painted while its save hangs is listed when a second tab wrote the same text without having seen it",
    script: [
      "tab 00 0 0 0 100",
      "net:before 00 0 0 0 0",
      "cell 00 0 0 0 900",
      "take 01 0 0 0 100",
      "cell 01 0 900 0 0",
      "take 00 0 0 0 0",
    ],
  },
];

describe("the last word in scripts that once lost one", () => {
  for (const { seed, what, script } of FOUND) {
    test(what, async () => {
      const { violations, log } = await play(seed, readScript(script));
      assert.deepEqual(violations, [], log.join("\n"));
    });
  }
});

/**
 * Opens a store whose saves of one person reach the server with another head than the store made.
 *
 * @param user - whose saves
 * @param change - changes a head that is about to be stored, in place
 * @returns what opens it
 */
function changing(user: string, change: (head: Head) => void): Opens {
  return (bridge) => {
    if (bridge.currentUser()?.username !== user) {
      return OURS(bridge);
    }
    const savePartChanges: HostBridge["savePartChanges"] = (project, document, changes, kind) => {
      if (changes.head === undefined) {
        return bridge.savePartChanges(project, document, changes, kind);
      }
      const content = clone(changes.head.content as Head);
      change(content);
      return bridge.savePartChanges(project, document, { ...changes, head: { ...changes.head, content } }, kind);
    };
    return OURS({ ...bridge, savePartChanges });
  };
}

/**
 * Opens a store that never lists a version of the head to one person.
 *
 * @param user - the person
 * @returns what opens it
 */
function silentFor(user: string): Opens {
  return (bridge) => {
    const store = OURS(bridge);
    if (bridge.currentUser()?.username === user) {
      const read = store.getSnapshot.bind(store);
      store.getSnapshot = () => {
        const snapshot = read();
        return { ...snapshot, conflicts: snapshot.conflicts.filter(({ key }) => key !== HEAD_KEY) };
      };
    }
    return store;
  };
}

describe("what may come back after somebody removed it, judged by the script and not by the store", () => {
  /** Ben removes the group `g`, with `b` and the group `h` of `c` and `d` in it, and it is stored. */
  const REMOVED = "remove 10 800 0 0 900";
  /** Ada, who has not read that, moves `a` into `h`. */
  const MOVED = "move 00 50 900 0 6000";
  /** Ben reads what is stored and removes `g` again. */
  const AGAIN = ["refresh 10 0 0 0 100", "remove 10 800 0 0 25000"];
  const first = firstHead();
  const group = find(first.layers, "g")?.layer as Layer;

  /**
   * Plays a short script and checks that the model names a fault.
   *
   * @param script - the script
   * @param opens - the faulty store
   * @param fault - what the model has to say
   */
  const finds = async (script: readonly string[], opens: Opens, fault: RegExp): Promise<void> => {
    const { violations, log } = await play(1, readScript(script), undefined, opens);
    assert.ok(violations.some((each) => fault.test(each)), [...violations, "in:", ...log].join("\n"));
  };

  test("accepts the whole group in its old place for a move into it, and its removal afterwards", async () => {
    for (const [times, script] of [[REMOVED, MOVED], [REMOVED, MOVED, ...AGAIN]].entries()) {
      const { violations, log } = await play(1, readScript(script));
      assert.deepEqual(violations, [], log.join("\n"));
      assert.equal(log.filter((line) => line.includes("edit @head|p:g:-:undefined")).length, times + 1, "removed that often");
    }
  });

  test("refuses another removed layer that comes back with it", async () => {
    const withF = changing("ada", (head) => void (find(head.layers, "f") ?? head.layers.push(clone(find(first.layers, "f")?.layer as Layer))));
    await finds(["remove 10 700 0 0 900", REMOVED, MOVED], withF, /^untouched: @head\|p:f /);
  });

  test("refuses a group that comes back without a layer it had", async () => {
    const withoutD = changing("ada", (head) => {
      const found = find(head.layers, "d");
      found?.list.splice(found.index, 1);
    });
    await finds([REMOVED, MOVED], withoutD, /^partial: @head\|p:d /);
  });

  test("refuses a value that is not the one saved last", async () => {
    const stale = changing("ada", (head) => {
      const found = find(head.layers, "c");
      if (found !== null) {
        found.layer.name = "stale";
      }
    });
    await finds([REMOVED, MOVED], stale, /^untouched: @head\|n:c /);
  });

  test("refuses a group that comes back at another place", async () => {
    const atTheEnd = changing("ada", (head) => {
      const found = find(head.layers, "g");
      if (found !== null) {
        head.layers.push(...found.list.splice(found.index, 1));
      }
    });
    await finds([REMOVED, MOVED], atTheEnd, /^misplaced: g /);
  });

  test("refuses a group that comes back although nobody moved anything in it", async () => {
    const always = changing("ada", (head) => void (find(head.layers, "g") ?? head.layers.splice(1, 0, clone(group))));
    await finds([REMOVED, "title 00 0 0 0 6000"], always, /^untouched: @head\|p:g /);
  });

  test("refuses a group that comes back a second time for the same move", async () => {
    const always = changing("ada", (head) => {
      if (find(head.layers, "g") === null) {
        head.layers.splice(1, 0, clone(group));
      }
    });
    await finds([REMOVED, MOVED, ...AGAIN, "title 00 0 0 0 6000"], always, /^untouched: @head\|p:g /);
  });

  test("refuses a store that does not tell the person who removed it", async () => {
    await finds([REMOVED, MOVED], silentFor("ben"), /^untold: ben g /);
  });
});

/**
 * The seeds with late answers in which a word is still lost, and what loses it. They run like every other, those
 * beyond the seeds of the run too, and report what they lose; a seed leaves the list with the fix that closes it.
 */
const LATE_OPEN: ReadonlyMap<number, string> = new Map<number, string>([]);

/**
 * The seeds with late answers beyond the seeds of the run that once lost a word, and how; every run takes them.
 *
 * @remarks
 * In the last one the person removes a part in one tab and then types in its text of cells in another tab that still
 * shows the part: that text is their later word and stands, cells they had removed with the part included, and the
 * removal is listed, so they can take it back.
 */
const LATE_ONCE_OPEN: ReadonlyMap<number, string> = new Map([
  [336, "a part removed again in a second tab, where the server had none already, left no word of that for the first tab"],
  [427, "a part removed again in a second tab, where the server had none already, left no word of that for the first tab"],
  [101077, "a part removed again in a second tab, where the server had none already, came back from the first tab's backup"],
  [102173, "a text of cells typed in a tab that had not seen the part removed in another one took the removed cells back unlisted"],
  [545857, "a part made in a tab and removed later in another one came back from the first tab's backup as an empty part"],
  [2117240, "a backup of a removal took back to the part its own late save had made again, over a later removal elsewhere"],
  [4195443, "a save that made a part arrived after the person removed the part in another tab and made it again"],
  [39985, "the check counted a part removed, made again and edited as written over something its maker never saw"],
  [141201, "a save held up until after the person removed the part in another tab gave way to the removal unlisted"],
  [3948911, "a save held up while its tab wrote over it came in after another tab made the part again, its text kept unlisted"],
  [37168590, "a held save that made a part was stored after the tab read a colleague's part, and saved the colleague's text as hers"],
  [4003074, "a removal's unanswered save, taken over by a tab that made the part later, brought the removed part's content back as hers"],
]);

/**
 * The seeds of the long run in which a word is still lost, and why. They run like every other and report what they
 * lose; they only do not fail the run until the store keeps that too. A seed leaves the list with the fix that closes
 * it, and none is ever added.
 *
 * Known beside them, and not run here: with at most 2 parts in a save and 3 in the backups, script 86889 lost a change
 * of a part, because taking an unanswered save back failed as well, its longer pause delayed that change, and the
 * person left with one unsaved part more than the backups hold. That is the bound of the backups, `backupFull`, which
 * the person is now told at once and which keeps the header at "not saved", so they stay, and with those limits the
 * script keeps every word. The bounds are fixed in the store, so it does not run here; with the limits of a real
 * store 256 small unsaved parts reach them, or two or three large ones (a part holds up to 1 MiB, the backups 2 MiB),
 * or a browser storage that is full.
 */
const OPEN: ReadonlyMap<number, string> = new Map<number, string>([]);

/** The seeds beyond the seeds of the run that once lost a word, and how; every run takes them. */
const ONCE_OPEN: ReadonlyMap<number, string> = new Map([
  [184457, "layers that stayed in a tab the person had left before its refused save was answered were never told in the tab still open"],
  [471169, "a step added to one object took the place of another person's step of the same number in another object"],
]);

for (const reopens of [true, false]) {
  const end = reopens ? "every tab opened afresh at the end" : "the tabs left open at the end";
  describe(`each person's last word on every place, two people with several tabs, ${end}, ${seedsTitle(SEEDS, SEED_COUNT)}`, () => {
    for (const seed of new Set([...SEEDS, ...ONCE_OPEN.keys()])) {
      test(`seed ${seed} keeps or lists all of it and stores nothing nobody did`, { todo: OPEN.get(seed) ?? false }, async () => {
        const { violations, log } = await play(seed, scriptOf(seed), undefined, OURS, reopens);
        assert.deepEqual(violations, [], log.join("\n"));
      });
    }
  });
}

for (const reopens of [true, false]) {
  const end = reopens ? "every tab opened afresh at the end" : "the tabs left open at the end";
  describe(`each person's last word when answers arrive late and tabs write before they saw each other, ${end}, ${seedsTitle(SEEDS, SEED_COUNT)}`, () => {
    for (const seed of new Set([...SEEDS, ...LATE_OPEN.keys(), ...LATE_ONCE_OPEN.keys()])) {
      test(`seed ${seed} keeps or lists all of it and shows nothing older again`, { todo: LATE_OPEN.get(seed) ?? false }, async () => {
        const { violations, log } = await play(seed, lateScriptOf(seed), undefined, OURS, reopens);
        assert.deepEqual(violations, [], log.join("\n"));
      });
    }
  });
}

/**
 * The file of another version of this store to compare with, in a checkout of its own, and the seeds to compare, for
 * example `PARISON_LAST_WORD_BASE=/work/main/parison-web/packages/module-sdk/src/document/parts/parts.ts` and
 * `PARISON_LAST_WORD_SEEDS=1-4000`. Without the file nothing is compared.
 */
const { PARISON_LAST_WORD_BASE: BASE = "", PARISON_LAST_WORD_SEEDS: COMPARED = `1-${SEED_COUNT}` } = process.env;

/**
 * Names the places a script lost, whatever was typed there.
 *
 * @param violations - what a run found
 * @returns the places
 */
function placesOf(violations: readonly string[]): Set<string> {
  return new Set(violations.map((violation) => violation.split(" ").slice(0, 4).join(" ").replace(/T\d+/g, "T")));
}

describe("compared with another version of the store", { skip: BASE === "" ? "no other version named" : false }, () => {
  test(`no script of the seeds ${COMPARED} loses a place the other version keeps`, async (context) => {
    const { PartsStore: other } = (await import(pathToFileURL(BASE).href)) as { readonly PartsStore: typeof PartsStore };
    const theirs = opensWith(other);
    const [from = 1, to = from] = COMPARED.split("-").map(Number);
    const lost = { ours: 0, theirs: 0, places: 0, theirPlaces: 0 };
    const worse: string[] = [];
    for (let seed = from; seed <= to; seed++) {
      const ops = scriptOf(seed);
      const before = placesOf((await play(seed, ops, undefined, theirs)).violations);
      const now = placesOf((await play(seed, ops)).violations);
      lost.ours += now.size > 0 ? 1 : 0;
      lost.theirs += before.size > 0 ? 1 : 0;
      lost.places += now.size;
      lost.theirPlaces += before.size;
      const added = [...now].filter((place) => !before.has(place));
      if (added.length > 0) {
        worse.push(`seed ${seed}: ${added.join("; ")}`);
      }
    }
    context.diagnostic(`${to - from + 1} seeds; other version: ${lost.theirs} seeds, ${lost.theirPlaces} places; this one: ${lost.ours} seeds, ${lost.places} places`);
    assert.deepEqual(worse, []);
  });
});
