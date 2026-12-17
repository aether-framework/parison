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
 * The moments a person wrote down and the server does not have yet, with the one worker that sends them. Both live
 * longer than the view in which they were written.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";

import type { RankChange, StoryPoint } from "../model/points.ts";
import type { PointToCreate } from "../service/actions.ts";
import { textsInMemory } from "../service/keptTexts.ts";
import type { KeptTexts } from "../service/keptTexts.ts";

import { gotStuck, mayBeStored, readMoment, readTyped } from "./keptMoments.ts";
import type { NewMoment, Typed } from "./keptMoments.ts";
import { fateOf, nextBatch } from "./requests.ts";

/** After how long what did not get through is sent again by itself, in milliseconds. */
export const SEND_AGAIN_MS = 15_000;

/** How long a saved moment is shown before the list has it, in milliseconds; a colleague may have deleted it at once. */
const SAVED_MS = 30_000;

/** What the queue needs from the page it is in. */
export interface QueuePort {
  /** Makes moments, all or none. */
  readonly create: (points: readonly PointToCreate[]) => Promise<unknown>;
  /** Gives moments other ranks. */
  readonly order: (places: readonly RankChange[]) => Promise<unknown>;
  /** Reads the list of moments again. */
  readonly refresh: () => void;
  /** Says what went wrong, for a person. */
  readonly describe: (error: unknown) => string;
  /** Does something later; the result stops it. */
  readonly later: (run: () => void, ms: number) => () => void;
}

/** Stands for all the requests of a moment whose answer will never come. */
const LOST = "lost";

/** The key under which {@link Typed} is kept while it holds a text. */
const TYPED = "typed";

/** The key under which {@link Typed} is kept without a text: nothing the person would miss when they sign out. */
export const PLACE = "place";

/**
 * Keeps new moments until the server has each of them.
 *
 * @remarks
 * The browser's storage is the truth: every change reads it first, because another tab of the same person works on the
 * same moments. A moment leaves it when the server has it, or when the person takes a refused one back. Two tabs may
 * send the same moment at once; its id makes that harmless.
 */
export class MomentQueue {
  /** Where the moments are kept; all tabs of the person share it. */
  private readonly kept: KeptTexts;
  /** Where the text in the field is kept; each tab has its own. */
  private readonly field: KeptTexts;
  /** The moments the browser's storage did not take, newer than what it holds of them. */
  private readonly unkept = new Map<string, NewMoment>();
  /** The moments the server has and the list perhaps not yet. */
  private readonly saved = new Map<string, NewMoment>();
  /** The moments that go alone, because a request with others was not taken. */
  private readonly alone = new Set<string>();
  /** The moments that were tried since the person, the clock or the connection last started the worker. */
  private readonly tried = new Set<string>();
  /** Who is told of changes. */
  private readonly listeners = new Set<() => void>();
  /** Who waits for the last moment to be sent. */
  private waiting: (() => void)[] = [];
  /** The page; the latest view's, also after that view is gone. `null` until the first view. */
  private port: QueuePort | null = null;
  /** Whether the worker is sending. */
  private running = false;
  /** Whether the worker was started again while it was sending. */
  private asked = false;
  /** Stops the clock that sends again. */
  private stop: (() => void) | null = null;
  /** What the views show. */
  private shown: readonly NewMoment[] = [];
  /** What is in the field. */
  private now: Typed;

  /**
   * Opens the queue with what an earlier page left.
   *
   * @param kept - where moments are kept, shared by the person's tabs
   * @param field - where the text in the field is kept, for this tab alone
   */
  constructor(kept: KeptTexts = textsInMemory(), field: KeptTexts = textsInMemory()) {
    this.kept = kept;
    this.field = field;
    const typed = field.read();
    this.now = readTyped(typed.get(TYPED) ?? typed.get(PLACE));
    this.shown = this.entries();
  }

  /**
   * Follows the queue and the field.
   *
   * @param listener - is called after every change
   * @returns stops it
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  };

  /**
   * Returns the moments to show beside the list, in the order they were written in.
   *
   * @returns the moments, the same array until one changes
   */
  readonly list = (): readonly NewMoment[] => this.shown;

  /**
   * Returns what the person is writing.
   *
   * @returns the same object until it changes
   */
  readonly typed = (): Typed => this.now;

  /**
   * Keeps what the person is writing.
   *
   * @param change - what is new
   */
  type(change: Partial<Typed>): void {
    this.now = { ...this.now, ...change };
    try {
      const { text, after } = this.now;
      this.field.write(PLACE, text.trim() === "" && (text !== "" || after !== null) ? JSON.stringify(this.now) : null);
      this.field.write(TYPED, text.trim() === "" ? null : JSON.stringify(this.now));
    } catch {
      // The text stays on the screen and the document counts as unsaved; only a reload would lose it.
    }
    this.tell();
  }

  /**
   * Sends through a page from now on, and starts with what is waiting.
   *
   * @param port - the page
   */
  connect(port: QueuePort): void {
    this.port = port;
    this.start();
  }

  /** Sends what is waiting once its person is at the browser again. */
  resume(): void {
    this.start();
  }

  /** Stops for good and holds nothing more, because its person left. What the browser keeps of theirs stays there. */
  leave(): void {
    this.stop?.();
    this.stop = null;
    this.port = null;
    this.unkept.clear();
    this.saved.clear();
    this.now = readTyped(undefined);
    this.changed();
    this.tell();
  }

  /**
   * Takes new moments and sends them.
   *
   * @param written - the moments, all `waiting`
   */
  add(written: readonly NewMoment[]): void {
    for (const entry of written) this.put(entry);
    this.changed();
    this.start();
  }

  /** Sends every moment again that did not get through. */
  retry(): void {
    for (const entry of this.entries()) if (entry.state === "refused") this.put({ ...entry, state: "waiting", reason: "" });
    this.changed();
    this.start();
  }

  /**
   * Puts the sentence of a moment that did not get through back into what the person is writing. One that another tab
   * sends again meanwhile stays.
   *
   * @param id - the moment
   * @param warned - whether the person knows that the story may have it nevertheless; without it such a one stays
   */
  takeBack(id: string, warned: boolean): void {
    const entry = this.entries().find((candidate) => candidate.id === id);
    if (entry === undefined || !gotStuck(entry) || (mayBeStored(entry) && !warned)) {
      this.changed();
      return;
    }
    const { text } = this.now;
    this.type({ text: text.trim() === "" ? entry.title : `${text}\n${entry.title}` });
    this.drop(id);
    this.changed();
    // The list shows whether the story has it.
    if (mayBeStored(entry)) this.port?.refresh();
  }

  /** Looks at what another tab did. */
  sync(): void {
    const before = this.shown;
    this.changed();
    // A moment another tab saved is in the list as soon as that is read again.
    if (before.some((entry) => entry.state !== "saved" && !this.shown.some((other) => other.id === entry.id))) this.port?.refresh();
    if (!this.running && this.stop === null && this.unsaved()) this.sendLater();
  }

  /**
   * Lets go of the moments the list has; an answer that got lost is found this way as well.
   *
   * @param points - the moments of the story
   */
  seen(points: readonly StoryPoint[]): void {
    if (this.shown.length === 0) return;
    const there = new Set(points.map((point) => point.id));
    const found = this.shown.filter((entry) => there.has(entry.id));
    if (found.length === 0) return;
    for (const { id } of found) {
      this.saved.delete(id);
      this.drop(id);
    }
    this.changed();
  }

  /**
   * Tells whether the server lacks a moment.
   *
   * @returns whether one is waiting or refused
   */
  unsaved(): boolean {
    return this.shown.some((entry) => entry.state !== "saved");
  }

  /**
   * Waits until the server has every moment or the person took it back.
   *
   * @returns a promise that settles then
   */
  emptied(): Promise<void> {
    if (!this.unsaved()) return Promise.resolve();
    return new Promise((resolve) => {
      this.waiting.push(resolve);
    });
  }

  /**
   * Reads the moments the server does not have, as the storage has them now.
   *
   * @returns the moments in the order they were written in; ids made later sort later
   */
  private entries(): readonly NewMoment[] {
    const entries = new Map<string, NewMoment>();
    for (const [id, text] of this.kept.read()) {
      const entry = readMoment(id, text);
      if (entry !== null) entries.set(id, entry);
    }
    for (const [id, entry] of this.unkept) entries.set(id, entry);
    return [...entries.values()].sort((one, other) => (one.id < other.id ? -1 : 1));
  }

  /**
   * Keeps a moment.
   *
   * @param entry - the moment
   */
  private put(entry: NewMoment): void {
    const { id, ...rest } = entry;
    try {
      this.kept.write(id, JSON.stringify(rest));
      this.unkept.delete(id);
    } catch {
      this.unkept.set(id, entry);
    }
  }

  /**
   * Forgets a moment.
   *
   * @param id - the moment
   */
  private drop(id: string): void {
    this.unkept.delete(id);
    this.alone.delete(id);
    this.kept.write(id, null);
  }

  /**
   * Changes the moments of a request that another tab has not finished or taken back meanwhile.
   *
   * @param ids - the moments
   * @param change - returns what is new about one
   */
  private note(ids: ReadonlySet<string>, change: (entry: NewMoment) => Partial<NewMoment>): void {
    for (const entry of this.entries()) if (ids.has(entry.id)) this.put({ ...entry, ...change(entry) });
    this.changed();
  }

  /** Works out what the views show, and tells them. */
  private changed(): void {
    const entries = this.entries();
    const there = new Set(entries.map((entry) => entry.id));
    const next = [...entries, ...[...this.saved.values()].filter((entry) => !there.has(entry.id))].sort((one, other) => (one.id < other.id ? -1 : 1));
    if (JSON.stringify(next) === JSON.stringify(this.shown)) return;
    this.shown = next;
    this.tell();
    if (this.unsaved()) return;
    const { waiting } = this;
    this.waiting = [];
    for (const resolve of waiting) resolve();
  }

  /** Tells everybody who follows the queue. */
  private tell(): void {
    for (const listener of [...this.listeners]) listener();
  }

  /** Starts the worker over everything that waits. */
  private start(): void {
    this.tried.clear();
    this.asked = true;
    this.stop?.();
    this.stop = null;
    if (!this.running) void this.work();
  }

  /** Sends what is left after a while. */
  private sendLater(): void {
    this.stop ??= this.port?.later(() => {
      this.stop = null;
      this.start();
    }, SEND_AGAIN_MS) ?? null;
  }

  /**
   * Sends what waits, one request after the other, until everything was tried once or the server is out of reach.
   *
   * @returns a promise that settles then
   */
  private async work(): Promise<void> {
    this.running = true;
    let sent = false;
    let port = this.port;
    for (let batch = nextBatch(this.entries(), this.tried, this.alone); port !== null && batch.length > 0; batch = nextBatch(this.entries(), this.tried, this.alone)) {
      sent = true;
      this.asked = false;
      if (!(await this.send(port, batch)) && !this.asked) break;
      port = this.port;
    }
    this.running = false;
    if (sent) port?.refresh();
    if (this.entries().some((entry) => entry.state === "waiting")) this.sendLater();
  }

  /**
   * Sends one request and notes what became of its moments.
   *
   * @param port - the page
   * @param wanted - the moments
   * @returns whether the server can be reached, so that the next request is worth it
   */
  private async send(port: QueuePort, wanted: readonly NewMoment[]): Promise<boolean> {
    const ids = new Set(wanted.map((entry) => entry.id));
    let batch = wanted;
    const request = stableId();
    try {
      const moved = batch.flatMap((entry) => entry.moved);
      if (moved.length > 0) {
        await port.order(moved);
        // Once is enough: later a colleague may have moved them again.
        this.note(ids, () => ({ moved: [] }));
        // Meanwhile another tab may have made it, or the person took it back.
        batch = this.entries().filter((entry) => ids.has(entry.id) && entry.state === "waiting");
        if (batch.length === 0) return true;
      }
      this.note(ids, ({ open }) => ({ open: [...open, request] }));
      await port.create(batch.map(({ id, title, rank, slotId }) => ({ id, title, rank, ...(slotId === "" ? {} : { slotId }) })));
    } catch (error) {
      const fate = fateOf(error);
      const certain = fate === "invalid" || fate === "refused";
      const unstored = certain || fate === "later";
      this.note(ids, ({ open }) => (open.includes(request) ? { open: [...open.filter((other) => other !== request && other !== LOST), ...(unstored && !open.includes(LOST) ? [] : [LOST])] } : {}));
      if (batch.length > 1 && (fate === "invalid" || fate === "broken")) {
        // One of them may be what the server does not take; the others go in without it.
        for (const id of ids) this.alone.add(id);
        return true;
      }
      for (const id of ids) this.tried.add(id);
      this.note(ids, () => ({ state: certain ? "refused" : "waiting", reason: port.describe(error) }));
      return fate !== "unknown" && fate !== "later";
    }
    const there = this.entries().filter((entry) => ids.has(entry.id));
    for (const entry of there) {
      this.saved.set(entry.id, { ...entry, state: "saved", reason: "" });
      this.drop(entry.id);
    }
    this.changed();
    port.later(() => {
      for (const id of ids) this.saved.delete(id);
      this.changed();
    }, SAVED_MS);
    return true;
  }
}
