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
 * The texts a person typed into the lines of one document and that the server does not have for certain.
 *
 * @remarks
 * A typed text is kept in the browser's storage with every keystroke and leaves it only when the server said that it
 * has the text, when the person let go of it, or when the person took it back. One request is on its way at a time, and
 * a text whose fate is unknown is sent again before a newer one, so an answer never belongs to the wrong text.
 *
 * Known limit: the server takes a text over the one the writer saw, and nothing in the request names the request. When
 * an answer takes longer than {@link ANSWER_MS} the text is sent again, and the first copy may still arrive much later.
 * If the row went back to the text the writer saw meanwhile (the person undid their typing, or someone else wrote that
 * text), the late copy is taken as well and the row ends with the older text. The field shows the text the person
 * returned to for up to half a minute and then the row's, without a word. Only a request or revision number in the
 * server's write can close this; the browser part cannot tell the late copy from a new request.
 *
 * Every page keeps its texts under keys of its own, so two tabs never write over each other. What a closed page left
 * is taken over by the next page that has the document open.
 *
 * Nothing here knows React, the host or the table: the clock, the storage and the rows come from outside, which is
 * what lets the tests run it against every order of answers.
 *
 * @packageDocumentation
 */

import type { HostClock } from "@parison/module-sdk";

import type { OwnedRowRef } from "../api.ts";

/** How long a person has to pause before their text is sent, in milliseconds. */
export const PAUSE_MS = 800;

/** How long an answer is waited for before the text is sent again, in milliseconds. */
export const ANSWER_MS = 20_000;

/**
 * The pauses between tries after a failure, in milliseconds. The text is tried that often and no more; it stays kept,
 * and the person's "Try again", the next change of the text and the browser coming back online send it again.
 */
export const RETRY_MS: readonly number[] = [2_000, 10_000, 60_000, 120_000, 300_000, 600_000];

/** How many tries of a refused text are made by themselves; a refusal does not pass by waiting for long. */
const REFUSED_TRIES = 3;

/** How often a page says that it is still open, in milliseconds. */
const BEAT_MS = 30_000;

/** How old the last sign of a page has to be until its texts are taken over; a tab in the background beats slowly. */
export const DEAD_MS = 150_000;

/** How long a stored text is shown although its row still has the old one, in milliseconds. */
const BEHIND_MS = 30_000;

/** The format of the stored texts; a page reads no other one and leaves it where it is. */
const FORMAT = 1;

/** What the keys of typed texts start with. */
const TEXTS = "parison.translation.typed/";

/** What the keys of texts being composed start with. */
const COMPOSING = "parison.translation.composing/";

/** What the keys of open pages start with. */
const PAGES = "parison.translation.page/";

/**
 * Where a text stands.
 *
 * @remarks
 * - `stored`: the server has it, or nothing was typed.
 * - `waiting`: typed and not sent yet, or on its way.
 * - `failed`: the last try did not reach the server or was refused.
 * - `asked`: someone else changed the text meanwhile, so the person decides.
 */
export type TextStage = "stored" | "waiting" | "failed" | "asked";

/**
 * What a field shows of its text. The same object is returned until something about it changes.
 */
export interface TypedText {
  /** The text to show. */
  readonly text: string;
  /** Where it stands. */
  readonly stage: TextStage;
  /** The other person's text while the stage is `asked`, otherwise `null`. */
  readonly other: string | null;
  /**
   * The server's sentence when it refused the text, empty when an answer came that does not say that the server has the
   * text, otherwise `null`; a failure with `null` did not get through.
   */
  readonly refusal: string | null;
}

/**
 * One text as it is written.
 */
export interface WrittenText {
  /** The slot of the document, such as `step.4f.text`. */
  readonly slot: string;
  /** The text. */
  readonly text: string;
  /** The text the person saw when they began to type. */
  readonly shown: string;
  /** The row the text was pasted from, whose translations come along; only present while the text is the pasted one. */
  readonly copyOf?: OwnedRowRef;
}

/**
 * What an outbox reaches the world through.
 */
export interface OutboxLink {
  /** The clock of the page. */
  readonly clock: HostClock;
  /** What the browser keeps for the person, or `null` when it keeps nothing; typed texts then live as long as the page. */
  readonly storage: Storage | null;
  /** Names the project and the document, such as `p1/d1`; texts of another scope are never touched. */
  readonly scope: string;
  /** Names the page; never used twice. */
  readonly page: string;
  /** Tells whether a page is known to have ended, though its mark is still in the storage; by default none is. */
  readonly ended?: (page: string) => boolean;
}

/**
 * An answer came, and it does not say that the server has the text. Whether it has is not known.
 */
export class UnconfirmedText extends Error {
  /**
   * Creates the error.
   */
  constructor() {
    super("The answer does not say that the server has the text.");
    this.name = "UnconfirmedText";
  }
}

/**
 * Sends one text. Resolves when the server has it, and rejects otherwise.
 *
 * @param text - the text
 * @returns a promise that settles with the answer
 */
export type WriteText = (text: WrittenText) => Promise<unknown>;

/**
 * A typed text as the storage keeps it, together with its {@link FORMAT} as `v`.
 */
interface Entry {
  /** The text as last typed. */
  text: string;
  /** The text of the server the typing is based on. */
  base: string;
  /** The texts that were sent and of which nobody knows whether the server has them, oldest first. */
  sent: string[];
  /** The other person's text, while the person has to decide. */
  other: string | null;
  /** What the owning view needs to bring the line back, as it was when the person typed. */
  line: unknown;
  /** The server's last refusal. */
  refusal: string | null;
  /** How many tries failed since the last change. */
  failures: number;
  /** The pasted text and the row it came from, or `null`; it counts only while the text to send is the pasted one. */
  copy: { readonly text: string; readonly from: OwnedRowRef } | null;
}

/**
 * A question about a text someone else changed meanwhile, as {@link TextOutbox.letGo} hands it over.
 */
export interface Question {
  /** The server's text the person's typing was based on. */
  readonly base: string;
  /** The other person's text. */
  readonly other: string;
}

/**
 * The newest text of the server, for a moment after this page stored one: a listing that began earlier may still come.
 */
interface Behind {
  /** The newest text: the stored one, or the one another person put in its place. */
  readonly text: string;
  /** The texts that were there before; a listing with one of them is late. */
  readonly was: ReadonlySet<string>;
  /**
   * Calls off the while after which this is forgotten, so that a text someone really brought back appears; `null` when
   * the slot had no row as the while ended, whose next while begins once a listing has the row.
   */
  readonly stop: (() => void) | null;
}

/**
 * Reads a kept copy, as an earlier page stored it.
 *
 * @param kept - the stored value
 * @returns the copy, or `null` when there is none or it is not one
 */
function copyOf(kept: unknown): Entry["copy"] {
  const value = kept as { readonly text?: unknown; readonly from?: { readonly table?: unknown; readonly entry?: unknown } } | null | undefined;
  const from = value?.from;
  return typeof value?.text === "string" && typeof from?.table === "string" && typeof from.entry === "string"
    ? { text: value.text, from: { table: from.table, entry: from.entry } }
    : null;
}

/**
 * Reads the status of a failed request.
 *
 * @param error - what the request was rejected with
 * @returns the HTTP status, or 0 when the server did not answer
 */
function statusOf(error: unknown): number {
  const status = typeof error === "object" && error !== null ? (error as { readonly status?: unknown }).status : undefined;
  return typeof status === "number" ? status : 0;
}

/**
 * Tells whether a failed request was refused: the server read it and stored nothing.
 *
 * @param status - the HTTP status
 * @returns `true` for a refusal, `false` when the fate of the text is unknown or another try may pass by itself, such as
 *   after the person signed in again
 */
function isRefusal(status: number): boolean {
  return status >= 400 && status < 500 && status !== 401 && status !== 408 && status !== 425 && status !== 429;
}

/**
 * The typed texts of one document on one page.
 */
export class TextOutbox {
  /** The world outside. */
  private readonly link: OutboxLink;
  /** The texts the server does not have for certain, by slot. */
  private readonly entries = new Map<string, Entry>();
  /** The texts of the server as last seen, by slot; `null` until they were read for the first time. */
  private rows: ReadonlyMap<string, string> | null = null;
  /** What is newer than the rows may be, by slot. */
  private readonly behind = new Map<string, Behind>();
  /** What was returned for a slot, until it changes. */
  private readonly views = new Map<string, TypedText>();
  /** Who listens, by slot; `null` hears of every slot. */
  private readonly listeners = new Map<string | null, Set<() => void>>();
  /** The pauses until a text is sent, by slot. */
  private readonly pauses = new Map<string, () => void>();
  /** The slots whose pause is one between failed tries, not the pause after the person's last key. */
  private readonly retries = new Set<string>();
  /** The slots whose text may be sent now. */
  private readonly due = new Set<string>();
  /** Sends a text, or `null` before a view was open that can. */
  private write: WriteText | null = null;
  /** The number of the request on its way, 0 when none is; a later answer to an earlier one changes nothing. */
  private turn = 0;
  /** The number of the last request. */
  private turns = 0;
  /** How often the rows changed; a try that failed after a change goes again at once and does not wait its pause. */
  private moves = 0;
  /**
   * Whether a request is being handed to the view right now. A view that saves its page first asks for every
   * waiting text through the page's save; that is no reason to end their pauses.
   */
  private handingOver = false;
  /** Ends the wait for the open request's answer. */
  private giveUp: (() => void) | null = null;
  /** Ends the next sign of life. */
  private stopBeat: (() => void) | null = null;
  /** The slots whose text the storage refused, so that a reload would lose it. */
  private readonly unkept = new Set<string>();
  /** The texts shown when a composition began in them, by slot. */
  private readonly held = new Map<string, string>();
  /** The unfinished characters of compositions, by slot, with the text shown when they began. */
  private readonly composing = new Map<string, { readonly text: string; readonly shown: string }>();
  /** The items of closed pages whose texts are here but not yet under a key of this page, by slot. */
  private readonly origins = new Map<string, string>();
  /** How many texts of closed pages are in a format this page cannot read. */
  private foreign = 0;
  /** How many of those are in a newer format, which a reload of the page may read. */
  private newer = 0;
  /** Counts the changes, as the snapshot of listeners to every slot. */
  private changes = 0;

  /**
   * Creates the outbox and takes over what closed pages left.
   *
   * @param link - the world outside
   */
  constructor(link: OutboxLink) {
    this.link = link;
    this.beat();
  }

  /**
   * Returns what a field shows.
   *
   * @param slot - the slot
   * @returns the person's own text while it waits, otherwise the server's
   */
  view(slot: string): TypedText {
    const known = this.views.get(slot);
    if (known !== undefined) {
      return known;
    }
    const entry = this.entries.get(slot);
    const view: TypedText =
      entry === undefined
        ? { text: this.stored(slot), stage: "stored", other: null, refusal: null }
        : {
            text: entry.text,
            stage: entry.other !== null ? "asked" : entry.failures > 0 ? "failed" : "waiting",
            other: entry.other,
            refusal: entry.refusal,
          };
    this.views.set(slot, view);
    return view;
  }

  /**
   * Returns a number that changes with every change of any slot.
   *
   * @returns the number
   */
  version(): number {
    return this.changes;
  }

  /**
   * Tells whether the server's texts were read at least once; before that nothing can be typed over.
   *
   * @returns `true` once they were
   */
  ready(): boolean {
    return this.rows !== null;
  }

  /**
   * Lists the slots whose text the server does not have for certain.
   *
   * @returns the slots, in the order they were typed
   */
  waiting(): readonly string[] {
    return [...this.entries.keys()];
  }

  /**
   * Lists the slots the person composes characters in. Those characters are kept in the storage as well, so that the
   * question at sign-out counts them, and they are not sent before they are typed.
   *
   * @returns the slots
   */
  composed(): readonly string[] {
    return [...this.composing.keys()];
  }

  /**
   * Tells whether a reload would keep a waiting text.
   *
   * @param slot - the slot, or every one when absent
   * @returns `false` when the browser's storage is missing or had no room for the text as it is now
   */
  kept(slot?: string): boolean {
    return slot === undefined ? this.unkept.size === 0 : !this.unkept.has(slot);
  }

  /**
   * Counts the texts closed pages left in a format this page cannot read, as after an update of the server. They stay
   * in the storage for a page that can.
   *
   * @returns the number
   */
  unread(): number {
    return this.foreign;
  }

  /**
   * Counts the unreadable texts that a reload of the page may bring back: those of a newer format than this page knows.
   * The others are damaged or very old, and loading the page again changes nothing for them.
   *
   * @returns the number, at most {@link unread}
   */
  reloadable(): number {
    return this.newer;
  }

  /**
   * Returns what was kept with a waiting text to bring its line back.
   *
   * @param slot - the slot
   * @returns the value given with the text, or `null`
   */
  line(slot: string): unknown {
    return this.entries.get(slot)?.line ?? null;
  }

  /**
   * Listens for changes.
   *
   * @param slot - the slot, or `null` for every one
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  subscribe(slot: string | null, listener: () => void): () => void {
    const group = this.listeners.get(slot) ?? new Set();
    this.listeners.set(slot, group);
    group.add(listener);
    return () => {
      group.delete(listener);
    };
  }

  /**
   * Tells whether a text another person changed meanwhile is again the one the person began from, so that they
   * have no words of their own left in it.
   *
   * @param slot - the slot
   * @returns whether the person's text is the one they began from while another text waits beside it
   */
  unchanged(slot: string): boolean {
    const entry = this.entries.get(slot);
    return entry !== undefined && entry.other !== null && entry.text === entry.base;
  }

  /**
   * Takes what the person typed. The text is kept at once and sent after a pause.
   *
   * @param slot - the slot
   * @param text - the text as it is now
   * @param line - what brings the line back when someone deletes it; only asked when a text begins to wait
   */
  type(slot: string, text: string, line: () => unknown = () => null): void {
    const entry = this.entries.get(slot);
    if (entry === undefined) {
      const base = this.stored(slot);
      if (text === base) {
        return;
      }
      this.entries.set(slot, { text, base, sent: [], other: null, line: line(), refusal: null, failures: 0, copy: null });
    } else if (text === entry.text) {
      return;
    } else {
      entry.text = text;
      entry.failures = 0;
      entry.refusal = null;
      if (text === entry.base && entry.sent.length === 0 && entry.other === null) {
        this.settle(slot);
        this.changed(slot);
        return;
      }
    }
    this.keep(slot);
    this.wait(slot, PAUSE_MS);
    this.changed(slot);
  }

  /**
   * Takes a text pasted into a new line and sends it at once, together with the row it was copied from, so that the
   * row's translations come along as long as it still has that text. Typing over it later sends it as typed.
   *
   * @param slot - the slot
   * @param text - the pasted text
   * @param from - the row it was copied from, or `null` when it has none, such as a text that was not stored yet
   * @param line - what brings the line back when someone deletes it
   */
  paste(slot: string, text: string, from: OwnedRowRef | null, line: () => unknown = () => null): void {
    this.type(slot, text, line);
    const entry = this.entries.get(slot);
    if (entry === undefined) {
      return;
    }
    entry.copy = from === null ? null : { text, from: { table: from.table, entry: from.entry } };
    this.keep(slot);
    this.flush(slot);
  }

  /**
   * Leaves a slot alone while the person composes characters in it: nothing is sent, and what the field shows is not
   * replaced. `type` takes the composed text, which then counts as typed over the text shown now.
   *
   * @param slot - the slot
   */
  hold(slot: string): void {
    if (!this.held.has(slot)) {
      this.held.set(slot, this.view(slot).text);
    }
  }

  /**
   * Keeps the unfinished characters of a composition in the storage, where a page that is closed in the middle of it
   * leaves them for the next page. They are not sent and not shown anywhere else.
   *
   * @param slot - the slot
   * @param text - the field's text with the unfinished characters
   */
  compose(slot: string, text: string): void {
    const first = !this.composing.has(slot);
    const shown = this.composing.get(slot)?.shown ?? this.held.get(slot) ?? this.stored(slot);
    this.composing.set(slot, { text, shown });
    this.store(this.keyOf(this.link.page, slot, COMPOSING), JSON.stringify({ v: FORMAT, text, shown }));
    if (first) {
      this.changed(slot);
    }
  }

  /**
   * Ends what {@link hold} began.
   *
   * @param slot - the slot
   */
  release(slot: string): void {
    this.forget(slot);
    if (this.held.delete(slot)) {
      this.changed(slot);
      this.next();
    }
  }

  /**
   * Tries again the texts that never reached the server and wait for no pause any more, as when the person comes back
   * to the page. A refused text waits for a change or the person's own try, and a question for their choice.
   */
  retry(): void {
    for (const [slot, entry] of this.entries) {
      if (entry.failures > 0 && entry.refusal === null && entry.other === null && !this.pauses.has(slot)) {
        this.due.add(slot);
      }
    }
    this.next();
  }

  /**
   * Tells whether a text is being handed to the view right now. What the view does on its way, such as saving its page,
   * is no reason to end what the person is doing in other fields.
   *
   * @returns `true` while a text is being handed over
   */
  handing(): boolean {
    return this.handingOver;
  }

  /**
   * Sends texts without waiting for a pause, as when the person leaves a field or asks for another try.
   *
   * @param slot - the slot, or every waiting one when absent
   */
  flush(slot?: string): void {
    if (this.handingOver) {
      return;
    }
    for (const each of slot === undefined ? this.entries.keys() : [slot]) {
      if (this.entries.has(each)) {
        this.pauses.get(each)?.();
        this.pauses.delete(each);
        this.due.add(each);
      }
    }
    this.next();
  }

  /**
   * Decides a text someone else changed meanwhile; does nothing when the slot has no such question.
   *
   * @param slot - the slot
   * @param choice - `mine` writes the person's text over the other one, `theirs` lets it go
   */
  decide(slot: string, choice: "mine" | "theirs"): void {
    const entry = this.entries.get(slot);
    if (entry === undefined || entry.other === null) {
      return;
    }
    if (choice === "theirs") {
      this.drop(slot);
      return;
    }
    entry.base = entry.other;
    entry.other = null;
    if (entry.text === entry.base) {
      this.settle(slot);
    } else {
      this.keep(slot);
      this.flush(slot);
    }
    this.changed(slot);
  }

  /**
   * Lets go of a waiting text, as the person decided, and of what other pages kept or were composing for its slot: a
   * page that is still open puts its own text back with {@link restore}, and one that crashed can no longer bring an old
   * text up again.
   *
   * @param slot - the slot
   */
  drop(slot: string): void {
    this.held.delete(slot);
    this.forget(slot);
    this.inStorage((storage) => {
      for (const copy of this.copies(storage)) {
        if (copy.slot === slot && copy.page !== this.link.page && readEntry(storage.getItem(copy.key)) !== null) {
          storage.removeItem(copy.key);
        }
      }
      // What another page was composing in the line goes too, or it would come back once that page counts as closed.
      // A page that is still open puts its characters back with restore.
      const prefix = `${COMPOSING}${this.link.scope}/`;
      for (const key of keysOf(storage, prefix)) {
        const rest = key.slice(prefix.length);
        const page = rest.slice(0, rest.indexOf("/"));
        if (page !== this.link.page && rest.slice(page.length + 1) === slot && readEntry(storage.getItem(key), "shown") !== null) {
          storage.removeItem(key);
        }
      }
    });
    if (this.entries.has(slot)) {
      this.settle(slot);
      this.changed(slot);
    }
  }

  /**
   * Lets go of this page's own waiting text, as undo does when it leaves nothing of the person's own to ask about.
   * Unlike {@link drop}, what other pages kept for the slot stays: the person decided nothing about it, and a closed
   * page's text is taken over with the next beat.
   *
   * @param slot - the slot
   * @returns the question the text had, which {@link ask} puts back, or `null` when it had none
   */
  letGo(slot: string): Question | null {
    const entry = this.entries.get(slot);
    const question = entry === undefined || entry.other === null ? null : { base: entry.base, other: entry.other };
    this.held.delete(slot);
    this.forget(slot);
    if (entry !== undefined) {
      this.settle(slot);
      this.changed(slot);
    }
    return question;
  }

  /**
   * Puts a question back that {@link letGo} took, with the person's text, as redo does: the other text is not written
   * over unasked.
   *
   * @param slot - the slot
   * @param text - the person's text
   * @param question - the question as {@link letGo} returned it
   * @param line - what brings the line back when someone deletes it
   */
  ask(slot: string, text: string, question: Question, line: () => unknown = () => null): void {
    this.entries.set(slot, { text, base: question.base, sent: [], other: question.other, line: line(), refusal: null, failures: 0, copy: null });
    this.keep(slot);
    this.changed(slot);
    if (this.rows !== null) {
      const entry = this.entries.get(slot);
      if (entry !== undefined) {
        // The other text may have changed again meanwhile, or be gone.
        this.compare(slot, entry);
      }
    }
  }

  /**
   * Forgets the unfinished characters of a slot, in memory and in the storage.
   *
   * @param slot - the slot
   */
  private forget(slot: string): void {
    if (this.composing.delete(slot)) {
      this.store(this.keyOf(this.link.page, slot, COMPOSING), null);
      this.changed(slot);
    }
  }

  /**
   * Takes the server's texts as they are now.
   *
   * @param rows - the texts by slot; a slot without a row is absent
   */
  setRows(rows: ReadonlyMap<string, string>): void {
    const before = this.rows;
    this.rows = rows;
    for (const [slot, behind] of this.behind) {
      const row = rows.get(slot) ?? "";
      if (row !== behind.text && !behind.was.has(row)) {
        // Another person wrote after this page did. Their text may be followed by a late listing as well.
        this.behind.set(slot, { ...behind, text: row });
        this.changed(slot);
      }
      if (behind.stop === null && rows.has(slot)) {
        // The row is there at last; a listing from before it may still be late.
        this.behind.set(slot, { ...(this.behind.get(slot) ?? behind), stop: this.link.clock.schedule(() => this.ahead(slot), BEHIND_MS) });
      }
    }
    let moved = before === null;
    for (const slot of new Set([...rows.keys(), ...(before?.keys() ?? [])])) {
      if (before?.get(slot) !== rows.get(slot)) {
        moved = true;
        this.changed(slot);
      }
    }
    if (before === null) {
      this.changed(null);
    }
    this.moves += moved ? 1 : 0;
    for (const [slot, entry] of this.entries) {
      if (entry.other !== null) {
        this.compare(slot, entry);
      } else if (entry.failures > 0 && (entry.refusal === null ? moved : !this.compare(slot, entry))) {
        // Whatever refused the text may be gone with this change, such as a table that came out of the trash.
        // A text that did not get through goes again when the rows changed; the same rows again are no news.
        this.due.add(slot);
      }
    }
    this.next();
  }

  /**
   * Connects the view that sends the texts, and sends what waits.
   *
   * @param write - sends a text
   */
  connect(write: WriteText): void {
    this.write = write;
    this.flush();
  }

  /**
   * Says that the page is open, when it was not said or {@link sleep} took it back, as after the browser's back button.
   */
  wake(): void {
    if (this.stopBeat === null) {
      this.beat();
    }
  }

  /**
   * Brings the storage in step with every waiting text and every composition again: for a text there was no room for,
   * and for one whose item another page removed.
   */
  restore(): void {
    for (const slot of this.entries.keys()) {
      const kept = this.kept(slot);
      this.keep(slot);
      if (this.kept(slot) !== kept) {
        this.changed(slot);
      }
    }
    for (const [slot, { text, shown }] of this.composing) {
      this.store(this.keyOf(this.link.page, slot, COMPOSING), JSON.stringify({ v: FORMAT, text, shown }));
    }
  }

  /**
   * Tells whether an item of the browser's storage is a text or a composition of this page.
   *
   * @param key - the item's whole key, with what the host puts in front of it; `null` for the whole storage
   * @returns `true` if it is, so that {@link restore} has something to do when another page removed it
   */
  owns(key: string | null): boolean {
    return key === null || [TEXTS, COMPOSING].some((kind) => key.includes(`/${this.keyOf(this.link.page, "", kind)}`));
  }

  /**
   * Says that the page goes away, so that another page takes the waiting texts over at once. They stay here as well:
   * the same text arriving twice changes nothing.
   */
  sleep(): void {
    this.stopBeat?.();
    this.stopBeat = null;
    this.restore();
    this.store(PAGES + this.link.page, null);
  }

  /**
   * Ends the outbox as a closed page does: what waits stays in the storage for the next page.
   */
  close(): void {
    this.write = null;
    this.turn = 0;
    this.giveUp?.();
    for (const cancel of this.pauses.values()) {
      cancel();
    }
    this.pauses.clear();
    for (const behind of this.behind.values()) {
      behind.stop?.();
    }
    this.behind.clear();
    this.sleep();
  }

  /**
   * Returns the server's text of a slot as the person sees it: it does not change under a composition.
   *
   * @param slot - the slot
   * @returns the text, empty when there is none
   */
  private stored(slot: string): string {
    return this.held.get(slot) ?? this.newest(slot) ?? "";
  }

  /**
   * Returns the newest known text of the server, which is ahead of the row for a moment after it was stored.
   *
   * @param slot - the slot
   * @returns the text, or `undefined` when there is no row
   */
  private newest(slot: string): string | undefined {
    return this.behind.get(slot)?.text ?? this.rows?.get(slot);
  }

  /**
   * Remembers the newest text of the server over late listings, for a while.
   *
   * @param slot - the slot
   * @param text - the newest text
   * @param older - texts it followed
   */
  private lead(slot: string, text: string, older: readonly string[]): void {
    const before = this.behind.get(slot);
    before?.stop?.();
    const was = new Set([...(before?.was ?? []), ...older]);
    was.delete(text);
    this.behind.set(slot, { text, was, stop: this.link.clock.schedule(() => this.ahead(slot), BEHIND_MS) });
  }

  /**
   * Ends the while of {@link lead}: from now on the rows are the truth, also when they go back to an older text.
   *
   * @param slot - the slot
   */
  private ahead(slot: string): void {
    const behind = this.behind.get(slot);
    if (this.rows?.has(slot) !== true) {
      // Without a row the text stays, as its table may only be hidden. The next while begins with the row, since a
      // listing from before it may still be late then.
      if (behind !== undefined) {
        this.behind.set(slot, { ...behind, stop: null });
      }
      return;
    }
    this.behind.delete(slot);
    this.changed(slot);
    this.setRows(this.rows);
  }

  /**
   * Sends the next due text, unless a request is on its way.
   */
  private next(): void {
    const write = this.write;
    if (write === null || this.turn !== 0 || this.rows === null) {
      return;
    }
    for (const slot of this.due) {
      if (this.held.has(slot)) {
        continue;
      }
      this.due.delete(slot);
      const entry = this.entries.get(slot);
      if (entry !== undefined && entry.other === null) {
        this.send(slot, entry, write);
        return;
      }
    }
  }

  /**
   * Sends a text and takes the answer.
   *
   * @param slot - the slot
   * @param entry - its entry
   * @param write - sends it
   */
  private send(slot: string, entry: Entry, write: WriteText): void {
    const turn = ++this.turns;
    this.turn = turn;
    // A text whose fate is unknown goes first: the server says "stored" when it has it already.
    const text = entry.sent.at(-1) ?? entry.text;
    if (!entry.sent.includes(text)) {
      entry.sent.push(text);
    }
    this.keep(slot);
    const answered = (then: () => void): void => {
      if (this.turn !== turn) {
        return;
      }
      this.turn = 0;
      this.giveUp?.();
      this.giveUp = null;
      // The person may have let go of the text, or typed a new one after that, while the request was on its way.
      if (this.entries.get(slot) === entry) {
        then();
        this.changed(slot);
      }
      this.next();
    };
    const moves = this.moves;
    this.giveUp = this.link.clock.schedule(() => answered(() => this.failed(slot, entry, 0, null, this.moves !== moves)), ANSWER_MS);
    const seen = this.newest(slot);
    const copy = entry.copy?.text === text ? { copyOf: entry.copy.from } : {};
    let request: Promise<unknown>;
    this.handingOver = true;
    try {
      request = write({ slot, text, shown: entry.base, ...copy });
    } catch (error: unknown) {
      request = Promise.reject(error instanceof Error ? error : new Error(String(error)));
    } finally {
      this.handingOver = false;
    }
    request.then(
      () => answered(() => this.landed(slot, entry, text, seen)),
      (error: unknown) =>
        answered(() =>
          this.failed(
            slot,
            entry,
            statusOf(error),
            error instanceof UnconfirmedText ? "" : error instanceof Error && isRefusal(statusOf(error)) ? error.message : null,
            this.moves !== moves,
          ),
        ),
    );
  }

  /**
   * Takes the news that the server has a text.
   *
   * @param slot - the slot
   * @param entry - its entry
   * @param text - the text the server has
   * @param seen - the server's newest known text when this one was sent
   */
  private landed(slot: string, entry: Entry, text: string, seen: string | undefined): void {
    const row = this.newest(slot);
    const older = [...(this.behind.has(slot) ? [this.behind.get(slot)?.text ?? ""] : []), seen ?? "", entry.base];
    // The server stores a text only over the one the person saw. A row that became yet another one meanwhile is newer
    // than this answer: someone wrote over the text already.
    const overtaken = row !== seen && row !== undefined && row !== entry.base && row !== text;
    this.lead(slot, overtaken ? row : text, overtaken ? older.filter((each) => each !== row) : [...older, row ?? ""]);
    // A pause between failed tries ends with this answer; the pause after the person's last key goes on.
    const retrying = this.retries.has(slot);
    entry.base = text;
    entry.sent = [];
    entry.failures = 0;
    entry.refusal = null;
    if (entry.text === text) {
      this.settle(slot);
    } else {
      this.keep(slot);
      // The person may still be typing; the pause of their last key sends the rest.
      if (retrying || !this.pauses.has(slot)) {
        this.pauses.get(slot)?.();
        this.pauses.delete(slot);
        this.due.add(slot);
      }
    }
  }

  /**
   * Takes the news that a try failed.
   *
   * @param slot - the slot
   * @param entry - its entry
   * @param status - the HTTP status, 0 when there was no answer
   * @param sentence - the server's sentence, empty for an answer that does not say what became of the text, or `null`
   * @param moved - whether the rows changed while the try was on its way
   */
  private failed(slot: string, entry: Entry, status: number, sentence: string | null, moved: boolean): void {
    if (isRefusal(status)) {
      entry.refusal = sentence;
      if (this.compare(slot, entry)) {
        return;
      }
      // This text was not stored. An earlier try of it would have been found, so nothing is unknown any more.
      entry.sent.pop();
    } else if (sentence !== null) {
      entry.refusal = sentence;
    }
    entry.failures++;
    this.keep(slot);
    const pause = isRefusal(status) && entry.failures > REFUSED_TRIES ? undefined : RETRY_MS[entry.failures - 1];
    if (moved && entry.refusal === null) {
      // The rows changed while the try was on its way, which sends a text that did not get through again: that news
      // must not wait for the long pause of a try that failed for another reason, such as a lost answer. This holds
      // past the last pause as well, as setRows does: news of the rows is no try of the text's own.
      this.due.add(slot);
    } else if (pause !== undefined) {
      this.wait(slot, pause, true);
    }
  }

  /**
   * Compares a refused text with the server's, and asks the person when someone else changed it.
   *
   * @param slot - the slot
   * @param entry - its entry
   * @returns `true` when the comparison explained the refusal
   */
  private compare(slot: string, entry: Entry): boolean {
    const row = this.newest(slot);
    if (row === undefined || this.rows?.has(slot) !== true) {
      // No row is no news: its table may be in the trash or hidden, and nobody emptied the text.
      return false;
    }
    if (row === entry.text) {
      this.settle(slot);
      this.changed(slot);
      return true;
    }
    if (entry.sent.includes(row) || (entry.other !== null && row === entry.base)) {
      // The server has an earlier text of this person, or the other person took theirs back: nothing to decide.
      entry.base = row;
      entry.other = null;
    } else if (row !== entry.base) {
      entry.other = row;
    } else {
      return false;
    }
    entry.sent = [];
    entry.failures = 0;
    entry.refusal = null;
    this.keep(slot);
    this.due.add(slot);
    this.changed(slot);
    return true;
  }

  /**
   * Sends a text after a pause.
   *
   * @param slot - the slot
   * @param pause - the pause in milliseconds
   * @param retry - whether it is a pause between failed tries rather than the one after the person's last key
   */
  private wait(slot: string, pause: number, retry = false): void {
    if (retry) {
      this.retries.add(slot);
    } else {
      this.retries.delete(slot);
    }
    this.pauses.get(slot)?.();
    this.due.delete(slot);
    this.pauses.set(
      slot,
      this.link.clock.schedule(() => this.flush(slot), pause),
    );
  }

  /**
   * Forgets a waiting text.
   *
   * @param slot - the slot
   */
  private settle(slot: string): void {
    this.entries.delete(slot);
    this.pauses.get(slot)?.();
    this.pauses.delete(slot);
    this.due.delete(slot);
    this.keep(slot);
  }

  /**
   * Brings the storage in step with an entry.
   *
   * @param slot - the slot
   */
  private keep(slot: string): void {
    const entry = this.entries.get(slot);
    const stored = this.store(this.keyOf(this.link.page, slot), entry === undefined ? null : JSON.stringify({ v: FORMAT, ...entry }));
    if (entry !== undefined && !stored) {
      this.unkept.add(slot);
      return;
    }
    this.unkept.delete(slot);
    const origin = this.origins.get(slot);
    if (origin !== undefined) {
      this.origins.delete(slot);
      this.store(origin, null);
    }
  }

  /**
   * Writes or removes an item.
   *
   * @param key - the key
   * @param value - the value, or `null` to remove the item
   * @returns whether the storage took it
   */
  private store(key: string, value: string | null): boolean {
    return this.inStorage((storage) => {
      if (value === null) {
        storage.removeItem(key);
      } else {
        storage.setItem(key, value);
      }
    });
  }

  /**
   * Does something in the storage, which may be missing, full or forbidden.
   *
   * @param work - what to do
   * @returns whether it was done
   */
  private inStorage(work: (storage: Storage) => void): boolean {
    try {
      if (this.link.storage !== null) {
        work(this.link.storage);
      }
      return this.link.storage !== null;
    } catch {
      return false;
    }
  }

  /**
   * Finds the stored texts of this person and document, those of every page.
   *
   * @param storage - the storage
   * @returns their keys with the page and the slot
   */
  private copies(storage: Storage): { readonly key: string; readonly page: string; readonly slot: string }[] {
    const prefix = `${TEXTS}${this.link.scope}/`;
    return keysOf(storage, prefix).map((key) => {
      const rest = key.slice(prefix.length);
      const page = rest.slice(0, rest.indexOf("/"));
      return { key, page, slot: rest.slice(page.length + 1) };
    });
  }

  /**
   * Names the item of a text.
   *
   * @param page - the page that typed it
   * @param slot - the slot
   * @param kind - what the key starts with
   * @returns the key
   */
  private keyOf(page: string, slot: string, kind: string = TEXTS): string {
    return `${kind}${this.link.scope}/${page}/${slot}`;
  }

  /**
   * Says that the page is open, takes over what closed pages left, and does both again later.
   */
  private beat(): void {
    this.store(PAGES + this.link.page, String(this.link.clock.now()));
    this.restore();
    this.adopt();
    this.stopBeat = this.link.clock.schedule(() => this.beat(), BEAT_MS);
  }

  /**
   * Takes over the texts closed pages left. A text stays where it is while this page has one of its own for the slot or
   * the person composes in it, and one in a format this page cannot read stays for good.
   */
  private adopt(): void {
    const before = [this.foreign, this.newer];
    this.inStorage((storage) => {
      const now = this.link.clock.now();
      const isClosed = (page: string): boolean => this.link.ended?.(page) === true || now - Number(storage.getItem(PAGES + page) ?? "0") >= DEAD_MS;
      let foreign = 0;
      let newer = 0;
      for (const { key, page, slot } of this.copies(storage)) {
        if (page === this.link.page || !isClosed(page)) {
          continue;
        }
        const entry = readEntry(storage.getItem(key));
        if (entry === null) {
          foreign++;
          newer += isNewer(storage.getItem(key)) ? 1 : 0;
        } else if (!this.entries.has(slot) && !this.held.has(slot)) {
          this.entries.set(slot, entry);
          // A text the storage would not take again stays under its old key until it does.
          this.origins.set(slot, key);
          this.keep(slot);
          this.due.add(slot);
          this.changed(slot);
        }
      }
      this.foreign = foreign;
      this.newer = newer;
      this.adoptCompositions(storage, isClosed);
      // A page that said nothing for that long counts as closed, with its item or without.
      for (const key of keysOf(storage, PAGES)) {
        if (isClosed(key.slice(PAGES.length))) {
          storage.removeItem(key);
        }
      }
    });
    if (this.foreign !== before[0] || this.newer !== before[1]) {
      this.changed(null);
    }
    this.next();
  }

  /**
   * Takes over the characters a closed page was composing, as a text that waits: they were typed as far as that page got.
   *
   * @param storage - the storage
   * @param isClosed - tells whether a page is closed
   */
  private adoptCompositions(storage: Storage, isClosed: (page: string) => boolean): void {
    const prefix = `${COMPOSING}${this.link.scope}/`;
    for (const key of keysOf(storage, prefix)) {
      const rest = key.slice(prefix.length);
      const page = rest.slice(0, rest.indexOf("/"));
      const slot = rest.slice(page.length + 1);
      if (page === this.link.page || !isClosed(page)) {
        continue;
      }
      const stored = storage.getItem(key);
      const entry = readEntry(stored, "shown");
      if (entry === null) {
        // What a newer version of the page wrote waits for that version; only a broken entry goes.
        if (!isNewer(stored)) {
          storage.removeItem(key);
        }
      } else if (!this.entries.has(slot) && !this.held.has(slot) && !this.composing.has(slot)) {
        this.entries.set(slot, entry);
        this.origins.set(slot, key);
        this.keep(slot);
        this.due.add(slot);
        this.changed(slot);
      }
    }
  }

  /**
   * Tells the listeners of a slot.
   *
   * @param slot - the slot, or `null` when every slot changed
   */
  private changed(slot: string | null): void {
    this.changes++;
    if (slot === null) {
      this.views.clear();
    } else {
      this.views.delete(slot);
    }
    const groups = slot === null ? [...this.listeners.values()] : [this.listeners.get(slot), this.listeners.get(null)];
    for (const listener of groups.flatMap((group) => [...(group ?? [])])) {
      listener();
    }
  }
}

/**
 * Tells whether an item is a typed text, which the person is asked about before it is deleted.
 *
 * @param key - the key of the item
 * @returns `true` for a text, `false` for a sign of an open page or a question about a line
 */
export function isTypedText(key: string): boolean {
  return key.startsWith(TEXTS) || key.startsWith(COMPOSING);
}

/**
 * Lists the keys of a storage.
 *
 * @param storage - the storage
 * @param prefix - what the keys start with
 * @returns the keys, which stay the same while items are removed
 */
export function keysOf(storage: Storage, prefix: string): string[] {
  return Array.from({ length: storage.length }, (_, index) => storage.key(index) ?? "").filter((key) => key.startsWith(prefix));
}

/**
 * Tells whether a stored text is in a format newer than this page's, which an updated page can read.
 *
 * @param stored - the stored text
 * @returns `true` if it says a version above {@link FORMAT}
 */
function isNewer(stored: string | null): boolean {
  try {
    const version = (JSON.parse(stored ?? "null") as { readonly v?: unknown } | null)?.v;
    return typeof version === "number" && version > FORMAT;
  } catch {
    return false;
  }
}

/**
 * Reads an entry back from the storage.
 *
 * @param stored - the stored text
 * @param based - the property that holds the text the typing is based on; a composition names it `shown`
 * @returns the entry, ready to be sent, or `null` when it is none of this page's {@link FORMAT}
 */
function readEntry(stored: string | null, based: "base" | "shown" = "base"): Entry | null {
  try {
    const value = JSON.parse(stored ?? "null") as (Partial<Entry> & { readonly shown?: unknown; readonly v?: unknown }) | null;
    const base = based === "shown" ? value?.shown : value?.base;
    if (value?.v !== FORMAT || typeof value.text !== "string" || typeof base !== "string") {
      return null;
    }
    return {
      text: value.text,
      base,
      sent: Array.isArray(value.sent) ? value.sent.filter((each) => typeof each === "string") : [],
      other: typeof value.other === "string" ? value.other : null,
      line: value.line ?? null,
      refusal: null,
      failures: 0,
      copy: copyOf(value.copy),
    };
  } catch {
    return null;
  }
}
