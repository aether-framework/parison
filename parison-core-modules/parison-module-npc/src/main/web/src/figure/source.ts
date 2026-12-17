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
 * The documents figures are made of, read so that a missing document, one that cannot be read and a lost connection
 * stay three different answers.
 *
 * @remarks
 * A service's context leaves out every document it could not read, without saying which. So a document that is asked
 * for and left out, or that was there before, is asked about on its own: only the server's word that it is gone makes
 * it missing. What was read before stays while a later read fails.
 *
 * @packageDocumentation
 */

import { HostProblemError } from "@parison/module-sdk";
import type { DocumentTypeRef, Loadable, ServiceContext, ServiceDocument } from "@parison/module-sdk";

/** Content as it was read: parsed, or `null` when it could not be. */
export interface Parsed<T> {
  /** The content, or `null` for damaged content. */
  readonly content: T | null;
}

/** A document as last read; the same object until its name or content changes. */
export interface Stored<T> {
  /** The document's id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** Its content. */
  readonly content: T;
  /** A key that names this content: another after each change. */
  readonly key: string;
}

/** A document's entry. */
interface Entry<T> {
  /** What its name and content were read from, to tell a change. */
  readonly text: string;
  /** Where the document stands. */
  readonly state: Loadable<Stored<T>>;
}

/** What the server says of one document. */
type Word = "gone" | "there" | "unknown";

/** On its way. */
export const LOADING: Loadable<never> = Object.freeze({ state: "loading" });

/** Not there, or hidden. */
export const MISSING: Loadable<never> = Object.freeze({ state: "missing" });

/** There, but nothing this page can show. */
export const UNREADABLE: Loadable<never> = Object.freeze({ state: "unreadable" });

/** An id no document has, asked for to learn whether an empty project is empty or out of reach. */
const NOBODY = "00000000-0000-0000-0000-000000000000";

/**
 * Tells whether a failure says that a document exists but cannot be shown: it was rejected, or is of a version or a
 * state this page cannot show.
 *
 * @param error - what a read rejected with
 * @returns whether the error is such a problem
 */
function isThere(error: unknown): error is HostProblemError {
  return error instanceof HostProblemError
    && (error.problem === "rejected" || error.problem === "data-version" || error.problem === "migration-failed" || error.problem === "module-missing");
}

/** The documents of one type. */
export class DocumentSource<T> {
  /** The service's context. */
  private readonly context: ServiceContext;

  /** The type, with a parser that keeps damaged documents apart from missing ones. */
  private readonly type: DocumentTypeRef<Parsed<T>>;

  /** Called after something changed. */
  private readonly changed: () => void;

  /** The least time between two reads of every document, in milliseconds. */
  private readonly rest: number;

  /** When every document was last read. */
  private readAt = 0;

  /** Whether a later read is planned. */
  private planned = false;

  /** Whether every document is being read. */
  private reading = false;

  /** The documents that were read, in their order. */
  private entries = new Map<string, Entry<T>>();

  /** What became of the documents that were asked for and are not among the entries. */
  private readonly absent = new Map<string, Loadable<never>>();

  /** The document the last read was refused for as unreadable, when that is the reason it failed. */
  private refused: string | null = null;

  /** Where the first read stands. */
  private first: "idle" | "loading" | "ready" | "failed" = "idle";

  /** The absent documents to ask the server about. */
  private readonly questions = new Set<string>();

  /** Whether everything is to be read again. */
  private due = false;

  /** Whether a read is running. */
  private running = false;

  /** Counts the contents, for their keys. */
  private contents = 0;

  /** The list as last answered. */
  private listed: Loadable<readonly Stored<T>[]> | null = null;

  /**
   * Makes a source that reads nothing until it is asked.
   *
   * @param context - the service's context
   * @param type - the type, whose parser must not throw
   * @param changed - called after something changed
   * @param rest - the least time between two reads of every document, in milliseconds
   */
  constructor(context: ServiceContext, type: DocumentTypeRef<Parsed<T>>, changed: () => void, rest: number) {
    this.context = context;
    this.type = type;
    this.changed = changed;
    this.rest = rest;
  }

  /**
   * Returns the documents that could be read.
   *
   * @returns the documents by name; ready and empty only when the server was in reach
   */
  list(): Loadable<readonly Stored<T>[]> {
    const pending = this.start();
    if (pending !== null) return pending;
    this.listed ??= Object.freeze({
      state: "ready",
      value: Object.freeze([...this.entries.values()].flatMap((entry) => (entry.state.state === "ready" ? [entry.state.value] : []))),
    });
    return this.listed;
  }

  /**
   * Returns one document.
   *
   * @param id - the document's id
   * @returns the document, or what became of it
   */
  get(id: string): Loadable<Stored<T>> {
    const pending = this.start();
    // A document the server said is there but cannot be shown is told even while the rest was not read.
    if (pending !== null) return this.absent.get(id) === UNREADABLE ? UNREADABLE : pending;
    const known = this.entries.get(id)?.state ?? this.absent.get(id);
    if (known !== undefined) return known;
    this.absent.set(id, LOADING);
    this.questions.add(id);
    void this.run();
    return LOADING;
  }

  /**
   * Reads everything again after a change, if anything was asked for before; what is known stays until the answer is
   * there. Many changes in a row are read together.
   */
  refresh(): void {
    if (this.first === "idle" || this.planned) return;
    const wait = this.readAt + this.rest - Date.now();
    if (wait <= 0) {
      this.again();
      return;
    }
    this.planned = true;
    setTimeout(() => {
      this.planned = false;
      this.again();
    }, wait);
  }

  /** Reads everything again at once, unless that is under way: changes may have gone unheard. */
  catchUp(): void {
    if (this.first !== "idle" && !this.reading && !this.due) this.again();
  }

  /** Marks everything to be read and starts. */
  private again(): void {
    this.due = true;
    void this.run();
  }

  /**
   * Starts the first read when there was none.
   *
   * @returns where the first read stands, or `null` once it is done
   */
  private start(): Loadable<never> | null {
    if (this.first === "idle") {
      this.first = "loading";
      this.again();
    }
    if (this.first === "ready") return null;
    return this.first === "failed" ? this.failed : LOADING;
  }

  /** The answer after the first read failed. */
  private readonly failed: Loadable<never> = Object.freeze({
    state: "failed",
    retry: () => {
      if (this.first !== "failed") return;
      this.first = "loading";
      this.again();
      this.changed();
    },
  });

  /** Works off what is to be read and asked, one round after the other. */
  private async run(): Promise<void> {
    if (this.running) return;
    this.running = true;
    // Everything asked for in one go is worked off together.
    await Promise.resolve();
    while (this.due || this.questions.size > 0) {
      if (this.due) {
        this.due = false;
        this.readAt = Date.now();
        this.reading = true;
        const read = await this.readAll();
        this.reading = false;
        if (!read) continue;
      }
      await this.settle();
    }
    this.running = false;
  }

  /**
   * Reads every document.
   *
   * @returns whether the project could be read
   */
  private async readAll(): Promise<boolean> {
    const found = await this.read();
    if (found === null && this.refused !== null) {
      // The rest of the project could not be listed, but this one is there and cannot be shown.
      this.entries.delete(this.refused);
      this.absent.set(this.refused, UNREADABLE);
      this.listed = null;
      // Only this document is known; the rest was not read, so a first read has failed and is not ready and empty.
      if (this.first === "loading") this.first = "failed";
      this.changed();
      return this.first === "ready";
    }
    const empty = found !== null && found.length === 0 && this.entries.size === 0;
    if (found === null || (empty && (await this.ask(NOBODY)) === "unknown")) {
      if (this.first === "loading") {
        this.first = "failed";
        this.changed();
      }
      return this.first === "ready";
    }
    const there = new Set(found.map((document) => document.id));
    for (const id of [...this.entries.keys(), ...this.absent.keys()]) {
      if (!there.has(id)) this.questions.add(id);
    }
    if (this.take(found) || this.first !== "ready") {
      this.first = "ready";
      this.changed();
    }
    return true;
  }

  /** Finds out what became of the documents in question. */
  private async settle(): Promise<void> {
    const ids = [...this.questions];
    this.questions.clear();
    if (ids.length === 0) return;
    const words = new Map(await Promise.all(ids.map(async (id) => [id, await this.ask(id)] as const)));
    // One that is there may have been added, or left out by a lost connection, so it gets a second read.
    const second = [...words.values()].includes("there") ? await this.read() : [];
    const again = new Set((second ?? []).map((document) => document.id));
    let changed = second !== null && this.take(second);
    for (const [id, word] of words) {
      if (again.has(id)) continue;
      const known = this.entries.has(id);
      if (word === "unknown" || (word === "there" && second === null)) {
        // Nothing new is known, so what was known before stays, except that one that is there is not missing.
        const before = this.absent.get(id)?.state;
        if (known || before === "failed" || before === "unreadable" || (before === "missing" && word === "unknown")) continue;
        this.absent.set(id, this.unknown(id));
      } else {
        const state = word === "gone" ? MISSING : UNREADABLE;
        if (!known && this.absent.get(id) === state) continue;
        this.entries.delete(id);
        this.absent.set(id, state);
      }
      changed = true;
    }
    if (changed) {
      this.listed = null;
      this.changed();
    }
  }

  /**
   * Makes the answer for a document nothing is known about.
   *
   * @param id - the document's id
   * @returns the answer, whose retry asks the server again
   */
  private unknown(id: string): Loadable<never> {
    const state: Loadable<never> = Object.freeze({
      state: "failed",
      retry: () => {
        if (this.absent.get(id) !== state) return;
        this.absent.set(id, LOADING);
        this.questions.add(id);
        void this.run();
        this.changed();
      },
    });
    return state;
  }

  /**
   * Takes over documents as read, keeping the objects of those that did not change.
   *
   * @param found - the documents
   * @returns whether anything changed
   */
  private take(found: readonly ServiceDocument<Parsed<T>>[]): boolean {
    const next = new Map<string, Entry<T>>();
    let changed = false;
    for (const { id, name, content } of found) {
      const text = JSON.stringify([name, content.content]);
      const before = this.entries.get(id);
      changed ||= before?.text !== text;
      next.set(id, before?.text === text ? before : { text, state: content.content === null ? UNREADABLE : this.stored(id, name, content.content) });
      this.absent.delete(id);
    }
    for (const [id, entry] of this.entries) {
      if (!next.has(id)) next.set(id, entry);
    }
    this.entries = next;
    if (changed) this.listed = null;
    return changed;
  }

  /**
   * Makes the answer for a document that was read.
   *
   * @param id - its id
   * @param name - its name
   * @param content - its content
   * @returns the answer
   */
  private stored(id: string, name: string, content: T): Loadable<Stored<T>> {
    this.contents += 1;
    return Object.freeze({ state: "ready", value: Object.freeze({ id, name, content, key: `${id}#${String(this.contents)}` }) });
  }

  /**
   * Reads the documents the context can give.
   *
   * @returns the documents, or `null` when the project could not be read
   */
  private async read(): Promise<readonly ServiceDocument<Parsed<T>>[] | null> {
    this.refused = null;
    try {
      return await this.context.documents(this.type);
    } catch (error) {
      // The service rejects a whole read for one document it could not read; one the server says is there but cannot be
      // shown (a newer version) is named by the error, and is no lost connection.
      this.refused = isThere(error) && error.documentId !== undefined ? error.documentId : null;
      return null;
    }
  }

  /**
   * Asks the server about one document.
   *
   * @param id - the document's id
   * @returns whether it is gone, there, or nothing is known
   */
  private async ask(id: string): Promise<Word> {
    try {
      return (await this.context.parts(this.type, id, { keys: [], head: true })) === null ? "gone" : "there";
    } catch (error) {
      return isThere(error) ? "there" : "unknown";
    }
  }
}
