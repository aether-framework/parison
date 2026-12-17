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
 * The texts of a document in a project chaos run: the rows another document keeps for it on the fake server, the
 * requests that write them, and the outbox that holds what a person typed until the server has it.
 *
 * @remarks
 * A module that writes texts through a store of its own hands that store to the `outbox` option of `createProjectChaos`; a
 * module without one is run with `createTextOutbox`, which is also the example of a store that keeps every
 * rule.
 *
 * @packageDocumentation
 */

import type { HostClock } from "../../contracts/host.ts";
import type { ChaosScheduler } from "../../document/chaos/scheduler.ts";
import type { UndoStep } from "../../document/store/undo.ts";

/**
 * A text the server keeps for a document.
 *
 * @category Project chaos
 */
export interface ChaosTextRow {
  /** The slot of the document the text belongs to, such as `line.s1`. */
  readonly slot: string;
  /** The text. */
  readonly text: string;
  /** The number of times the text was written; it never repeats, also when an older text comes back. */
  readonly revision: number;
  /** Whether the stored document has no such slot, so that the text is kept but used nowhere. */
  readonly aside: boolean;
  /** The translations by language. Nothing a run does changes them, so a lost one is a fault. */
  readonly translations: Readonly<Record<string, string>>;
}

/**
 * The server's answer to a written text.
 *
 * @remarks
 * - `stored`: the row holds the text.
 * - `changed`: someone else wrote the text since the revision the person saw; nothing was stored.
 * - `failed`: the request failed on its way. Whether the server stored the text is not known.
 *
 * @category Project chaos
 */
export type ChaosTextAnswer =
  | { readonly kind: "stored" | "changed"; readonly row: ChaosTextRow }
  | { readonly kind: "failed" };

/**
 * What an outbox reaches the server and the browser through. One link lives as long as one page.
 *
 * @category Project chaos
 */
export interface ChaosTextLink {
  /** The clock of the run; timers on the real clock never fire in it. */
  readonly clock: HostClock;
  /** The person's storage, which outlives a reload. */
  readonly storage: Storage;
  /**
   * Sends a text. The answer may come late, after the answer to a later request, or never.
   *
   * @param slot - the slot
   * @param text - the text
   * @param revision - the revision the person's text is based on, 0 when they saw no row
   * @returns a promise of the answer; it stays open when the request or its answer was lost
   */
  write(slot: string, text: string, revision: number): Promise<ChaosTextAnswer>;
  /**
   * Follows the rows: calls the listener at once with the rows of the page load and after changes, possibly late and
   * out of order.
   *
   * @param listener - receives every row
   * @returns a function that ends the subscription
   */
  watch(listener: (rows: readonly ChaosTextRow[]) => void): () => void;
}

/**
 * A text a person typed that the server does not have for certain.
 *
 * @category Project chaos
 */
export interface ChaosWaitingText {
  /** The slot. */
  readonly slot: string;
  /** The text as last typed. */
  readonly text: string;
  /** Whether someone else's text came first, so that the person has to decide. */
  readonly refused: boolean;
}

/**
 * The store a module keeps a person's typed texts in.
 *
 * @category Project chaos
 */
export interface ChaosTextOutbox {
  /**
   * Returns what the person sees in a slot.
   *
   * @param slot - the slot
   * @returns their own text while it waits, otherwise the server's, empty when there is none
   */
  shown(slot: string): string;
  /**
   * Takes a finished text.
   *
   * @param slot - the slot
   * @param text - the text
   * @returns the step that takes the typing back and does it again, leaving a text alone that changed since
   */
  type(slot: string, text: string): UndoStep;
  /**
   * Lists what is typed and not stored for certain, refused texts included.
   *
   * @returns the waiting texts
   */
  waiting(): readonly ChaosWaitingText[];
  /**
   * Decides a refused text; does nothing when the slot has none.
   *
   * @param slot - the slot
   * @param choice - `mine` writes the person's text over the other one, `theirs` drops it
   */
  decide(slot: string, choice: "mine" | "theirs"): void;
  /**
   * Ends the outbox as a closed page does: timers stop, and answers that come later change nothing.
   */
  close(): void;
}

/** How long the outbox waits after a failed request before it sends the text again. */
const RETRY_MS = 5_000;

/** How long the outbox waits for an answer before it sends the text again. */
const ANSWER_MS = 15_000;

/** The key the outbox keeps its texts under in the person's storage. */
const STORAGE_KEY = "parison.chaos.texts";

/**
 * A waiting text as the storage keeps it.
 */
interface Entry {
  /** The text as last typed. */
  text: string;
  /** The revision the text is based on. */
  revision: number;
  /** The text of the last request whose answer is not known, or `null` when none is open. */
  sent: string | null;
  /** Whether the person typed after that request was sent, even if it was the same text again. */
  newer: boolean;
  /** Whether the server refused the text because someone else's came first. */
  refused: boolean;
}

/**
 * Makes an outbox that loses nothing: typed texts are kept in the storage until the server answered, sent again when
 * no answer comes, and held for a decision when someone else wrote first.
 *
 * @remarks
 * One request per slot is on its way at a time. A text typed meanwhile waits until the fate of the earlier one is
 * known, so a late answer never belongs to the wrong text.
 *
 * @example
 * ```ts
 * const chaos = createProjectChaos({ ...options, outbox: createTextOutbox });
 * ```
 *
 * @param link - the server and the storage
 * @returns the outbox, with the texts an earlier page left
 * @category Project chaos
 */
export function createTextOutbox(link: ChaosTextLink): ChaosTextOutbox {
  const rows = new Map<string, ChaosTextRow>();
  const entries = new Map<string, Entry>(JSON.parse(link.storage.getItem(STORAGE_KEY) ?? "[]") as [string, Entry][]);
  // The number of the open request or retry pause per slot; an answer with another number comes too late.
  const turns = new Map<string, number>();
  const timers = new Map<string, () => void>();
  let turn = 0;
  let closed = false;

  const keep = (): void => link.storage.setItem(STORAGE_KEY, JSON.stringify([...entries]));
  const know = (row: ChaosTextRow): void => {
    if (row.revision >= (rows.get(row.slot)?.revision ?? 0)) {
      rows.set(row.slot, row);
    }
  };
  const shown = (slot: string): string => entries.get(slot)?.text ?? rows.get(slot)?.text ?? "";
  const rest = (slot: string): void => {
    timers.get(slot)?.();
    timers.delete(slot);
    turns.delete(slot);
  };

  const send = (slot: string): void => {
    const entry = entries.get(slot);
    if (closed || entry === undefined || entry.refused || turns.has(slot)) {
      return;
    }
    const mine = ++turn;
    turns.set(slot, mine);
    // A text whose fate is unknown goes first: the server answers "stored" when it has it already.
    const text = entry.sent ?? entry.text;
    entry.newer &&= entry.sent !== null;
    entry.sent = text;
    keep();
    const again = (): void => {
      rest(slot);
      send(slot);
    };
    timers.set(slot, link.clock.schedule(again, ANSWER_MS));
    void link.write(slot, text, entry.revision).then((answer) => {
      if (closed || turns.get(slot) !== mine) {
        return;
      }
      timers.get(slot)?.();
      if (answer.kind === "failed") {
        timers.set(slot, link.clock.schedule(again, RETRY_MS));
        return;
      }
      rest(slot);
      know(answer.row);
      entry.sent = null;
      // Someone else may have written between the two, so a text typed again after it was sent is sent again too.
      if (answer.row.text === entry.text && !entry.newer) {
        entries.delete(slot);
      } else if (answer.kind === "stored") {
        entry.revision = answer.row.revision;
      } else {
        entry.refused = true;
      }
      keep();
      send(slot);
    });
  };

  const type = (slot: string, text: string): UndoStep => {
    const before = shown(slot);
    const entry = entries.get(slot);
    if (text !== before) {
      if (entry === undefined) {
        entries.set(slot, { text, revision: rows.get(slot)?.revision ?? 0, sent: null, newer: false, refused: false });
      } else {
        entry.text = text;
        entry.newer = true;
      }
      keep();
      send(slot);
    }
    const swap = (from: string, to: string): boolean => {
      if (shown(slot) !== from) {
        return false;
      }
      type(slot, to);
      return true;
    };
    return { label: "Type text", undo: () => swap(text, before), redo: () => swap(before, text) };
  };

  const unwatch = link.watch((received) => {
    for (const row of received) {
      know(row);
    }
  });
  for (const slot of entries.keys()) {
    send(slot);
  }

  return {
    shown,
    type,
    waiting: () => [...entries].map(([slot, entry]) => ({ slot, text: entry.text, refused: entry.refused })),
    decide: (slot, choice) => {
      const entry = entries.get(slot);
      if (entry === undefined || !entry.refused) {
        return;
      }
      if (choice === "theirs") {
        entries.delete(slot);
      } else {
        entry.refused = false;
        entry.revision = rows.get(slot)?.revision ?? 0;
      }
      keep();
      send(slot);
    },
    close: () => {
      closed = true;
      unwatch();
      for (const cancel of timers.values()) {
        cancel();
      }
    },
  };
}

/**
 * Decides what becomes of a row when the document it belongs to was stored.
 *
 * @param row - the row
 * @param slots - the slots the stored document has
 * @returns the row as it is kept, or `null` to delete it
 */
export type FollowRow = (row: ChaosTextRow, slots: ReadonlySet<string>) => ChaosTextRow | null;

/**
 * Keeps a row in step with its document: it is aside exactly while the document has no such slot, and it is never
 * deleted.
 *
 * @param row - the row
 * @param slots - the slots the stored document has
 * @returns the row
 */
export const followRow: FollowRow = (row, slots) => (row.aside === !slots.has(row.slot) ? row : { ...row, aside: !slots.has(row.slot) });

/**
 * The server's rows of one document.
 */
export class ChaosTextServer {
  /** Called after a text was stored, with the text it replaced. */
  onWritten: ((slot: string, before: string, after: string) => void) | null = null;
  /** Holds every request and notification. */
  private readonly scheduler: ChaosScheduler;
  /** What becomes of the rows when the document changes. */
  private readonly followRow: FollowRow;
  /** The rows by slot. */
  private rows = new Map<string, ChaosTextRow>();
  /** The slots of the stored document. */
  private slots: ReadonlySet<string>;
  /** Who follows the rows. */
  private listeners: { readonly owner: string; readonly listener: (rows: readonly ChaosTextRow[]) => void }[] = [];

  /**
   * Creates the rows of a document: every slot has a text and a translation.
   *
   * @param scheduler - holds every request and notification
   * @param slots - the slots of the first content
   * @param follow - what becomes of the rows when the document changes
   */
  constructor(scheduler: ChaosScheduler, slots: readonly string[], follow: FollowRow) {
    this.scheduler = scheduler;
    this.followRow = follow;
    this.slots = new Set(slots);
    for (const slot of this.slots) {
      this.rows.set(slot, { slot, text: `first ${slot}`, revision: 1, aside: false, translations: { de: `zuerst ${slot}` } });
    }
  }

  /**
   * Lists the rows.
   *
   * @returns the rows, in the order they were made
   */
  list(): readonly ChaosTextRow[] {
    return [...this.rows.values()];
  }

  /**
   * Returns the row of a slot.
   *
   * @param slot - the slot
   * @returns the row, or `undefined`
   */
  row(slot: string): ChaosTextRow | undefined {
    return this.rows.get(slot);
  }

  /**
   * Brings the rows in step with the document, as the last part of the transaction that stored it.
   *
   * @param slots - the slots the stored document has
   */
  follow(slots: readonly string[]): void {
    this.slots = new Set(slots);
    const followed = this.list().flatMap((row) => this.followRow(row, this.slots) ?? []);
    const changed = followed.length !== this.rows.size || followed.some((row) => row !== this.rows.get(row.slot));
    this.rows = new Map(followed.map((row) => [row.slot, row]));
    if (changed) {
      this.announce();
    }
  }

  /**
   * Sends every listener the rows as they are when the notification arrives at the server's end.
   *
   * @param owner - narrows to one person, as after they come back online
   */
  announce(owner?: string): void {
    for (const each of this.listeners) {
      if (owner === undefined || each.owner === owner) {
        void this.scheduler.submit({ kind: "notify", owner: each.owner, process: () => this.list() }).then((rows) => each.listener(rows));
      }
    }
  }

  /**
   * Makes the link of one page.
   *
   * @param owner - the person
   * @param clock - the clock of the run
   * @param storage - the person's storage
   * @returns the link
   */
  link(owner: string, clock: HostClock, storage: Storage): ChaosTextLink {
    return {
      clock,
      storage,
      write: (slot, text, revision) =>
        this.scheduler.submit<ChaosTextAnswer>({ kind: "text", owner, process: () => this.write(slot, text, revision), fail: () => ({ kind: "failed" }) }),
      watch: (listener) => {
        const entry = { owner, listener };
        this.listeners.push(entry);
        listener(this.list());
        return () => {
          this.listeners = this.listeners.filter((each) => each !== entry);
        };
      },
    };
  }

  /**
   * Stores a text when nobody wrote since the revision it is based on.
   *
   * @param slot - the slot; a row is made when there is none, aside while the document has no such slot
   * @param text - the text
   * @param revision - the revision the text is based on
   * @returns the answer
   */
  private write(slot: string, text: string, revision: number): ChaosTextAnswer {
    const row = this.rows.get(slot);
    if (row !== undefined && row.text === text) {
      return { kind: "stored", row };
    }
    if (row !== undefined && row.revision !== revision) {
      return { kind: "changed", row };
    }
    const written: ChaosTextRow = { slot, translations: {}, ...row, text, revision: (row?.revision ?? 0) + 1, aside: !this.slots.has(slot) };
    this.rows.set(slot, written);
    this.onWritten?.(slot, row?.text ?? "", text);
    this.announce();
    return { kind: "stored", row: written };
  }
}
