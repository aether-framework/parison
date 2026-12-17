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
 * What the fields of one open document share: the typed texts, the lines they belong to, and the one undo order.
 *
 * @remarks
 * The fields and the questions about deleted lines are separate components in the embedding view. They meet here, by
 * the person, the project and the document, so a module author passes the document once and not to every field.
 *
 * @packageDocumentation
 */

import type { HostClock, JsonPath, PersonAtWork } from "@parison/module-sdk";

import type { OwnedRowRef, OwnedTexts, OwnedTextsSource, OwnedTextsStored } from "../api.ts";
import { missingPlace, rememberLine } from "./lines.ts";
import type { LineMemory } from "./lines.ts";
import { isTypedText, TextOutbox, UnconfirmedText } from "./outbox.ts";
import type { Question, WrittenText } from "./outbox.ts";
import { KeptQuestions } from "./questions.ts";
import { rowsOf, sourceTexts } from "./rows.ts";
import type { OwnedRow } from "./rows.ts";
import { textOf } from "../table.ts";
import type { TranslationTable } from "../table.ts";

/** How long after a person left a field its line still counts as being written in, in milliseconds. */
const GRACE_MS = 2_000;

/** How long the tables count as just read when a person enters a line, in milliseconds. */
const LOOKED_MS = 3_000;

/**
 * The line of a text a person wrote in.
 */
export interface WrittenLine {
  /** The line's place. */
  readonly place: JsonPath;
  /** The name of the field, as the person reads it. */
  readonly label: string;
  /** The line as it was, once it is kept with a waiting text. */
  readonly memory: LineMemory | null;
}

/**
 * A line that was deleted while the person wrote in it.
 */
export interface LostLine extends WrittenLine {
  /** The slot of the text. */
  readonly slot: string;
  /** Whether the cursor was in the field, so that it goes on in the question. */
  readonly typing: boolean;
  /** Where the cursor was in the text, or `null`. */
  readonly caret: number | null;
  /** Whether the document had unsaved changes then, so that the person may have deleted the line themselves. */
  readonly unsure: boolean;
  /** Whether those unsaved changes began with the deletion, which only happens to the one who deletes. */
  readonly began: boolean;
}

/**
 * A field the person is in or just left.
 */
interface Visit extends WrittenLine {
  /** When they left it, or `null` while they are in it. */
  left: number | null;
  /** Whether the field went away with the cursor in it. */
  vanished: boolean;
  /** Where the cursor was last. */
  caret: number | null;
}

/**
 * The shared state of one document's fields on one page.
 */
export class OwnedTextsSession {
  /** The typed texts. */
  readonly outbox: TextOutbox;
  /** The rows of the document as last read. */
  rows: ReadonlyMap<string, OwnedRow> = new Map();
  /** The document and its write function, from the embedding view; `null` until that view rendered `owned-texts`. */
  source: OwnedTextsSource | null = null;
  /** The document's id. */
  private readonly documentId: string;
  /** The clock of the page. */
  private readonly clock: HostClock;
  /** The fields the person is in or just left, by slot. */
  private readonly visits = new Map<string, Visit>();
  /** The deleted lines that wait for an answer, by slot. */
  private readonly lost: Map<string, LostLine>;
  /** The same lines as the browser keeps them, so that a reload asks again. */
  private readonly questions: KeptQuestions;
  /** The lines whose deletion was answered or was the person's own, until they are back. */
  private readonly answered = new Set<string>();
  /** The words typed before the texts were loaded, by slot, with the text they began from and their line. */
  private readonly early = new Map<string, { readonly from: string; readonly text: string; readonly line: Omit<WrittenLine, "memory"> }>();
  /** The last content in which each written line was there. */
  private readonly contents = new Map<string, unknown>();
  /** The slot whose field takes the cursor when it appears, with the cursor's place. */
  private focus: { readonly slot: string; readonly caret: number | null } | null = null;
  /** Whether the document had unsaved changes at the last {@link update}. */
  private dirty = false;
  /** Reads the list of tables again, or `null` while no view is there. */
  private reread: (() => void) | null = null;
  /** When the list was last asked for. */
  private looked = Number.NEGATIVE_INFINITY;
  /** The answer of {@link lostLines} until it changes. */
  private list: readonly LostLine[] = [];
  /** What takes over unfinished characters when the page is left, one for each field that composes. */
  private readonly leaving = new Set<() => void>();
  /** Who listens to the document, its rights and the deleted lines. */
  private readonly listeners = new Set<() => void>();
  /** The ids of the tables, by their content as last taken. */
  private tableIds: ReadonlyMap<TranslationTable, string> = new Map();

  /**
   * Creates the state.
   *
   * @param clock - the clock of the page
   * @param documentId - the document's id
   * @param outbox - the typed texts
   * @param questions - the questions an earlier page left open
   */
  constructor(clock: HostClock, documentId: string, outbox: TextOutbox, questions: KeptQuestions) {
    this.documentId = documentId;
    this.clock = clock;
    this.outbox = outbox;
    this.questions = questions;
    this.lost = questions.read();
    this.list = [...this.lost.values()];
  }

  /**
   * Listens for a changed document, changed rights and lines that were deleted or answered.
   *
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  };

  /**
   * Registers what takes over the unfinished characters of a field when the page is left, so that they are typed and
   * kept like any other text.
   *
   * @param end - ends the field's composition and types its text
   * @returns a function that unregisters it
   */
  onLeaving(end: () => void): () => void {
    this.leaving.add(end);
    return () => {
      this.leaving.delete(end);
    };
  }

  /**
   * Types what is being composed in every field, as before the page goes away.
   */
  endCompositions(): void {
    for (const end of [...this.leaving]) {
      end();
    }
  }

  /**
   * Returns the deleted lines that wait for an answer.
   *
   * @returns the lines; the same list until it changes
   */
  readonly lostLines = (): readonly LostLine[] => this.list;

  /**
   * Tells whether texts can be written now.
   *
   * @returns `true` when the embedding view is there and the person may change the document
   */
  readonly canEdit = (): boolean => this.source?.document.canEdit === true;

  /**
   * Sends a text with the write function the view gave last.
   *
   * @param written - the text
   * @returns a promise that rejects when the server does not have it, or when the answer does not say so
   */
  async write({ slot, text, shown, copyOf }: WrittenText): Promise<void> {
    if (this.source === null) {
      throw new Error("No view is open that could send the text.");
    }
    try {
      const answer: unknown = await this.source.write({ document: this.documentId, texts: [{ name: slot, text, shown, ...(copyOf === undefined ? {} : { copyOf }) }] });
      if (!confirms(answer, slot, text)) {
        console.error(`The write function given to core.translation/owned-texts@1 answered without the text of "${slot}". Return the result of OwnedText.write from the action.`);
        throw new UnconfirmedText();
      }
    } catch (error) {
      // A colleague may have written this text meanwhile: with their row here, the person sees both and decides.
      this.look();
      throw error;
    }
  }

  /**
   * Takes the document as it is now, and finds lines that were deleted under the person's hands.
   *
   * @param source - the document and its write function
   */
  update(source: OwnedTextsSource): void {
    this.source = source;
    const { content, dirty } = source.document;
    for (const slot of new Set([...this.visits.keys(), ...this.outbox.waiting(), ...this.lost.keys(), ...this.answered])) {
      const line = this.lineOf(slot);
      if (line === null) {
        continue;
      }
      const waiting = this.outbox.waiting().includes(slot);
      if (missingPlace(content, line.place) === null) {
        if (this.visits.has(slot) && !waiting && !this.isWritten(slot)) {
          this.visits.delete(slot);
          this.contents.delete(slot);
          continue;
        }
        this.contents.set(slot, content);
        this.lost.delete(slot);
        this.answered.delete(slot);
      } else if (!this.lost.has(slot) && (!this.answered.has(slot) || this.outbox.view(slot).other !== null) && (waiting || this.isWritten(slot))) {
        // A line whose deletion was answered is asked about again when another text came to wait for a choice since.
        this.answered.delete(slot);
        const visit = this.visits.get(slot);
        const before = this.contents.get(slot);
        this.lost.set(slot, {
          slot,
          place: line.place,
          label: line.label,
          memory: (before === undefined ? null : rememberLine(before, line.place)) ?? line.memory,
          typing: visit !== undefined && (visit.left === null || visit.vanished),
          caret: visit?.caret ?? null,
          unsure: dirty,
          began: dirty && !this.dirty,
        });
        this.visits.delete(slot);
      }
    }
    this.dirty = dirty;
    this.changed();
  }

  /**
   * Connects what reads the list of tables again. Nothing tells this page that a colleague wrote into a table, so it
   * asks: when the person enters a line, when the server refuses a text, and now and then.
   *
   * @param look - reads the list again
   */
  follow(look: () => void): void {
    this.reread = look;
  }

  /**
   * Reads the list of tables again, so that texts of other people appear.
   */
  look(): void {
    this.looked = this.clock.now();
    this.reread?.();
  }

  /** The texts as the embedding view reads and adds them without a field. */
  readonly texts: OwnedTexts = {
    read: (slot) => (this.outbox.ready() ? this.outbox.view(slot) : null),
    rowOf: (slot) => this.rowOf(slot),
    subscribe: (listener) => {
      const [texts, rest] = [this.outbox.subscribe(null, listener), this.subscribe(listener)];
      return () => {
        texts();
        rest();
      };
    },
    begin: (texts) => {
      for (const { slot, text, place, label, copyOf } of texts) {
        this.outbox.paste(slot, text, copyOf ?? null, (): WrittenLine => ({ place, label, memory: rememberLine(this.source?.document.content, place) }));
      }
    },
    retry: () => this.outbox.flush(),
  };

  /**
   * Names the row of a slot while it has the text shown.
   *
   * @param slot - the slot
   * @returns the row, or `null` when there is none, its table has no known id or another text is shown
   */
  private rowOf(slot: string): OwnedRowRef | null {
    const row = this.rows.get(slot);
    const table = row === undefined ? undefined : this.tableIds.get(row.table);
    if (row === undefined || table === undefined || !this.outbox.ready()) {
      return null;
    }
    return this.outbox.view(slot).text === (textOf(row.entry, row.table.sourceLocale) ?? "") ? { table, entry: row.entry.id } : null;
  }

  /**
   * Takes the tables of the project as they are now.
   *
   * @param tables - every table the person sees
   * @param ids - the id of each table, so that a row can be named for a copy; without it no row is named
   */
  setTables(tables: readonly TranslationTable[], ids: ReadonlyMap<TranslationTable, string> = new Map()): void {
    this.tableIds = ids;
    const ready = this.outbox.ready();
    this.rows = rowsOf(tables, this.documentId);
    this.outbox.setRows(sourceTexts(this.rows));
    if (!ready) {
      this.handOver();
      this.changed();
    }
  }

  /**
   * Notes that the cursor is in a field.
   *
   * @param slot - the slot
   * @param place - the line's place
   * @param label - the field's name
   * @param caret - where the cursor is
   */
  enter(slot: string, place: JsonPath, label: string, caret: number | null): void {
    const fresh = this.visits.get(slot)?.left !== null;
    this.visits.set(slot, { place, label, memory: null, left: null, vanished: false, caret });
    this.contents.set(slot, this.source?.document.content);
    if (fresh && this.clock.now() - this.looked > LOOKED_MS) {
      this.look();
    }
  }

  /**
   * Notes that the person left a field, or that the field went away under them.
   *
   * @param slot - the slot
   * @param vanished - whether the field went away
   */
  leave(slot: string, vanished: boolean): void {
    const visit = this.visits.get(slot);
    if (visit !== undefined && visit.left === null) {
      visit.left = this.clock.now();
      visit.vanished = vanished;
    }
  }

  /**
   * Takes what the person typed in a field and keeps the line with it.
   *
   * @param slot - the slot
   * @param text - the text
   * @param line - the line's place and the field's name
   * @param caret - where the cursor is
   */
  type(slot: string, text: string, line: Omit<WrittenLine, "memory">, caret: number | null): void {
    this.enter(slot, line.place, line.label, caret);
    if (!this.outbox.ready()) {
      // Nobody knows yet which text the server has: the words wait here, beside the text they began from.
      const from = this.early.get(slot)?.from ?? this.outbox.view(slot).text;
      if (text === from) {
        this.early.delete(slot);
      } else {
        this.early.set(slot, { from, text, line });
      }
      this.changed();
      return;
    }
    this.outbox.type(slot, text, (): WrittenLine => ({ ...line, memory: rememberLine(this.source?.document.content, line.place) }));
  }

  /**
   * Returns the words typed into a field before the texts were loaded.
   *
   * @param slot - the slot
   * @returns the words, `undefined` when none wait
   */
  readonly earlyText = (slot: string): string | undefined => this.early.get(slot)?.text;

  /**
   * Tells whether words typed before the texts were loaded wait for them.
   *
   * @returns `true` while some do
   */
  readonly waitsEarly = (): boolean => this.early.size > 0;

  /**
   * Hands the words typed before the texts were loaded to the outbox: as typed where the stored text is still the one
   * they began from, and as a question beside the other text where someone changed it.
   */
  private handOver(): void {
    const early = [...this.early];
    this.early.clear();
    for (const [slot, { from, text, line }] of early) {
      const now = this.outbox.view(slot).text;
      const kept = (): WrittenLine => ({ ...line, memory: rememberLine(this.source?.document.content, line.place) });
      if (now === from) {
        this.outbox.type(slot, text, kept);
      } else if (text !== now) {
        this.outbox.ask(slot, text, { base: from, other: now }, kept);
      }
    }
  }

  /**
   * Records a finished piece of typing with the document's own changes, so that undo takes both back in one order.
   *
   * @param slot - the slot
   * @param place - the line's place
   * @param before - the text before the typing
   * @param label - what the step is called
   */
  record(slot: string, place: JsonPath, before: string, label: string): void {
    const after = this.outbox.view(slot).text;
    if (after === before || !this.canEdit()) {
      return;
    }
    // The question undo let go of, so that redo brings the person's words back with it.
    let asked: Question | null = null;
    const swap = (from: string, to: string): boolean => {
      const view = this.outbox.view(slot);
      if (missingPlace(this.source?.document.content, place) !== null) {
        return false;
      }
      const line = (): WrittenLine => ({ place, label, memory: rememberLine(this.source?.document.content, place) });
      if (asked !== null && view.stage === "stored" && view.text === asked.other) {
        this.outbox.ask(slot, to, asked, line);
        asked = null;
        return true;
      }
      if (view.text !== from) {
        return false;
      }
      asked = null;
      this.outbox.type(slot, to, line);
      if (this.outbox.unchanged(slot)) {
        // Nothing of the person's own is left to ask about: the other text stands, and what other pages kept stays.
        asked = this.outbox.letGo(slot);
      }
      this.outbox.flush(slot);
      return true;
    };
    this.source?.document.history.record({ label, undo: () => swap(after, before), redo: () => swap(before, after) });
  }

  /**
   * Asks for the cursor in a field that is not there yet.
   *
   * @param slot - the slot
   * @param caret - where the cursor goes, or `null` for the end
   */
  focusNext(slot: string, caret: number | null): void {
    this.focus = { slot, caret };
  }

  /**
   * Hands a field the cursor that was asked for it, once.
   *
   * @param slot - the field's slot
   * @returns where the cursor goes, or `null` when nobody asked
   */
  takeFocus(slot: string): { readonly caret: number | null } | null {
    const focus = this.focus?.slot === slot ? this.focus : null;
    this.focus = focus === null ? this.focus : null;
    return focus;
  }

  /**
   * Ends the question about a deleted line.
   *
   * @param slot - the slot
   * @param letGo - whether the person let go of the text; otherwise it goes on being kept and sent
   */
  answer(slot: string, letGo: boolean): void {
    this.lost.delete(slot);
    this.answered.add(slot);
    if (letGo) {
      this.outbox.drop(slot);
    }
    this.changed();
  }

  /**
   * Returns the line of a slot, from the open field or from what was kept with the text.
   *
   * @param slot - the slot
   * @returns the line, or `null` when nothing is known of it
   */
  private lineOf(slot: string): WrittenLine | null {
    return this.visits.get(slot) ?? this.lost.get(slot) ?? readLine(this.outbox.line(slot));
  }

  /**
   * Tells whether the person is in a field or left it a moment ago.
   *
   * @param slot - the slot
   * @returns `true` if they are
   */
  private isWritten(slot: string): boolean {
    const visit = this.visits.get(slot);
    return visit !== undefined && (visit.left === null || this.clock.now() - visit.left <= GRACE_MS);
  }

  /**
   * Tells the listeners.
   */
  private changed(): void {
    const list = [...this.lost.values()];
    if (list.length !== this.list.length || list.some((line, index) => line !== this.list[index])) {
      this.list = list;
      this.questions.keep(this.lost);
    }
    for (const listener of this.listeners) {
      listener();
    }
  }
}

/**
 * Tells whether an answer says that the server has a text.
 *
 * @param answer - what the view's write function resolved with
 * @param slot - the slot
 * @param text - the text that was sent
 * @returns `true` if the answer has the slot's row with the text; an empty text needs its row as well
 */
function confirms(answer: unknown, slot: string, text: string): boolean {
  const strings = (answer as Partial<OwnedTextsStored> | null | undefined)?.strings;
  if (!Array.isArray(strings)) {
    return false;
  }
  const row = (strings as OwnedTextsStored["strings"]).find((each) => each.slot === slot);
  return row !== undefined && row.text === text;
}

/**
 * Reads back the line kept with a text.
 *
 * @param stored - what the storage had
 * @returns the line, or `null` when it is none
 */
function readLine(stored: unknown): WrittenLine | null {
  const line = stored as Partial<WrittenLine> | null;
  return typeof line === "object" && line !== null && Array.isArray(line.place) && typeof line.label === "string"
    ? { place: line.place, label: line.label, memory: line.memory ?? null }
    : null;
}

/** The open documents of each person at work; another person on this page, or the same one after a sign-out, has others. */
const pages = new WeakMap<PersonAtWork, { readonly name: string; readonly sessions: Map<string, OwnedTextsSession> }>();

/** Counts the pages of this process, so that two that open in one moment differ. */
let opened = 0;

/**
 * The pages that ended with a sign-out here. A person's storage deletes nothing once they are gone, so the mark of their
 * page stays; whoever signs in again as the same person must not wait until it is old.
 */
const ended = new Set<string>();

/**
 * Returns the shared state of a document's fields, the same for every caller on the page.
 *
 * @remarks
 * It stays when the editor is closed: a text on its way is still answered, and one that waits is there when the
 * document is opened again. It ends when the person signs out. What still waits in the browser then is theirs: nobody
 * else sees it, and their next sign-in takes it over.
 *
 * @param person - the person, in whose part of the browser's storage the texts wait
 * @param clock - the clock of the page
 * @param projectId - the project
 * @param documentId - the document
 * @returns the shared state
 */
export function sessionOf(person: PersonAtWork, clock: HostClock, projectId: string, documentId: string): OwnedTextsSession {
  let page = pages.get(person);
  if (page === undefined) {
    page = { name: `${clock.now().toString(36)}-${(++opened).toString(36)}-${Math.random().toString(36).slice(2)}`, sessions: new Map() };
    pages.set(person, page);
  }
  const scope = [projectId, documentId].map(encodeURIComponent).join("/");
  const open = page.sessions.get(scope);
  if (open !== undefined) {
    return open;
  }
  const storage = person.storage({ waits: isTypedText });
  const { name } = page;
  const outbox = new TextOutbox({ clock, storage, scope, page: name, ended: (other) => ended.has(other) });
  const session = new OwnedTextsSession(clock, documentId, outbox, new KeptQuestions(storage, scope));
  page.sessions.set(scope, session);
  person.subscribe(() => {
    if (person.presence() === "gone") {
      session.endCompositions();
      outbox.close();
      ended.add(name);
    } else if (person.presence() === "here") {
      outbox.flush();
    }
  });
  // Another tab of this person let go of its text and took this page's with it, which it cannot tell from a crashed one.
  // Here and not in a view, so that it holds while the editor is closed.
  (globalThis.addEventListener as typeof globalThis.addEventListener | undefined)?.("storage", (event: StorageEvent) => {
    if (event.newValue === null && person.presence() !== "gone" && outbox.owns(event.key)) {
      outbox.restore();
    }
  });
  return session;
}
