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
 * Two people with one document of the story open at the same time, each with the platform's own document store, and the
 * watch that no text either of them wrote disappears without a step that meant it.
 *
 * @remarks
 * Every text is a token nobody else writes (`t17`). A token may only go when the person who could read it wrote over
 * it, removed what it was in, or chose the other version. Until then it has to be somewhere a person finds it: on the
 * server, or on the screen of one of the two.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";

import type { DocumentHandle, DocumentTypeRef, JsonPath } from "@parison/module-sdk";
import { createDocumentStoreRegistry } from "@parison/module-sdk/host";
import type { DocumentStore, DocumentStoreRegistry } from "@parison/module-sdk/host";
import { createFakeHost, DOCUMENT_TIMING, fakeHostBridge } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";

import { typeText } from "../service/place.ts";
import { choicesOf } from "./random.ts";
import type { Choices } from "./random.ts";

/** The document both have open. */
const DOCUMENT = "d1";

/** For how long a person who keeps meeting an open choice is not told about it again. */
const REFUSAL_PAUSE_MS = 3_000;

/** One of the two people. */
export interface Person<T> {
  /** The name colleagues read. */
  readonly name: string;
  /** The person's browser. */
  readonly host: FakeHost;
  /** The tab the document is open in; another one after it was closed and opened again. */
  tab: Tab;
  /** Whether the person's browser reaches the server. */
  online: boolean;
  /** The tokens of other people's texts the person brought back, which their undo may take away again. */
  readonly broughtBack: Set<string>;
  /** How many messages the person was told, and when the last one came. */
  heard: { readonly count: number; readonly at: number };
  /** Reads the document as the person's screen has it now. */
  readonly handle: () => DocumentHandle<T>;
}

/** An open tab. */
interface Tab {
  /** What opened the document. */
  readonly registry: DocumentStoreRegistry;
  /** The store of the document. */
  readonly store: DocumentStore;
}

/**
 * Finds the tokens in a value.
 *
 * @param value - any value
 * @returns the tokens
 */
function tokensIn(value: unknown): ReadonlySet<string> {
  // A line break is written as \n, whose n would hide the token after it.
  return new Set(JSON.stringify(value ?? null).replaceAll("\\n", " ").match(/\bt\d+\b/gu) ?? []);
}

/** Two people and their document. */
export class TwoPeople<T> {
  /** The run's choices. */
  readonly choices: Choices;
  /** Mira, whose browser runs the server. */
  readonly mira: Person<T>;
  /** Ada. */
  readonly ada: Person<T>;
  /** What happened so far, for a failure. */
  private readonly log: string[] = [];
  /** The tokens nobody has given up. */
  private readonly alive = new Set<string>();
  /** Who gave each text up. */
  private readonly givers = new Map<string, Set<string>>();
  /** The tokens the server stored at any time. */
  private readonly stored = new Set<string>();
  /** Who wrote each token. */
  private readonly authors = new Map<string, string>();
  /** The tokens their own author wrote over or removed. */
  private readonly reworded = new Set<string>();
  /** The tokens another person than their author wrote over or removed after they were saved. */
  private readonly writtenOver = new Set<string>();
  /** How many tokens there are. */
  private tokens = 0;
  /** The seed, for a failure. */
  private readonly seed: number;
  /** What a field does with what is typed. */
  private readonly typing: typeof typeText;
  /** Opens the document in a browser. */
  private readonly open: (host: FakeHost) => Tab;

  /**
   * Opens a document for both.
   *
   * @param seed - the seed of the choices
   * @param type - the document's type
   * @param content - what it says
   * @param typing - what a field does with what is typed; what the module's field does, unless a test plants a fault
   */
  constructor(seed: number, type: DocumentTypeRef<T>, content: T, typing: typeof typeText = typeText) {
    this.seed = seed;
    this.typing = typing;
    this.choices = choicesOf(seed);
    const host = createFakeHost({ user: { username: "mira", displayName: "Mira" } });
    host.server.add({ id: DOCUMENT, module: type.module, type: type.name, name: "Story", content });
    this.open = (browser) => {
      const registry = createDocumentStoreRegistry(fakeHostBridge(browser));
      return { registry, store: registry.open("project-1", browser.server.opened(DOCUMENT), type as DocumentTypeRef<unknown>) };
    };
    for (const token of tokensIn(content)) this.alive.add(token);
    this.mira = this.person("Mira", host);
    this.ada = this.person("Ada", createFakeHost({ peer: host, user: { username: "ada", displayName: "Ada" } }));
  }

  /**
   * Both people.
   *
   * @returns Mira and Ada
   */
  get people(): readonly Person<T>[] {
    return [this.mira, this.ada];
  }

  /**
   * The content the server holds.
   *
   * @returns the saved document
   */
  get saved(): T {
    return this.mira.host.server.get(DOCUMENT)?.content as T;
  }

  /**
   * Returns a text nobody has written yet.
   *
   * @returns the token
   */
  token(): string {
    this.tokens += 1;
    return `t${String(this.tokens)}`;
  }

  /**
   * Types into a text as the module's text field does, which keeps it in the document or in the person's version while
   * a choice is open. Whatever is typed has to be kept or the person has to be told that it was not.
   *
   * @param person - who types
   * @param path - where the text is
   * @param before - what the field shows
   * @param write - writes the text
   * @param seen - the content the field showed last; what the person has now, unless it is told
   */
  type(person: Person<T>, path: JsonPath, before: string, write: (content: T, text: string) => T, seen: T = person.handle().held): void {
    const token = this.token();
    const told = person.host.toasts.length;
    const what = `types ${token} at ${JSON.stringify(path)}`;
    if (this.typing(person.handle(), { path, seen, write }, token, {})) this.note(person, what, tokensIn(before), token);
    else this.told(person, what, told);
  }

  /**
   * Changes the document and watches what the change may take away.
   *
   * @param person - who changes it
   * @param what - the change, for a failure
   * @param update - the change
   * @param gives - the values the person means to give up; none for a change that only adds or moves
   * @param adds - the token it adds
   */
  change(person: Person<T>, what: string, update: (content: T) => T, gives: readonly unknown[] = [], adds?: string): void {
    const told = person.host.toasts.length;
    const outcome = person.handle().change(update);
    this.hear(person);
    if (outcome === "applied") this.note(person, what, tokensIn(gives), adds);
    else if (adds === undefined) this.log.push(`${person.name} ${what}: ${outcome}`);
    else this.told(person, what, told);
  }

  /**
   * Requires that a person whose text was not taken was told so.
   *
   * @param person - who wrote it
   * @param what - the step
   * @param before - how many messages they had seen before
   * @throws AssertionError if no message came
   */
  private told(person: Person<T>, what: string, before: number): void {
    this.log.push(`${person.name} ${what}: not taken`);
    this.hear(person);
    // Who keeps meeting the same open choice is told once, and again after a pause.
    const toldJustNow = person.heard.count > before || person.host.clock.now() - person.heard.at <= REFUSAL_PAUSE_MS;
    assert.ok(!person.handle().canEdit || toldJustNow, this.report("a typed text was not taken and nobody was told"));
  }

  /**
   * Remembers when a person was last told something.
   *
   * @param person - the person
   */
  private hear(person: Person<T>): void {
    const count = person.host.toasts.length;
    if (count > person.heard.count) person.heard = { count, at: person.host.clock.now() };
  }

  /**
   * Decides the first of a person's open choices.
   *
   * @param person - who decides
   * @param mine - whether their own version stays
   */
  decide(person: Person<T>, mine: boolean): void {
    const conflict = person.handle().conflicts[0];
    if (conflict === undefined) return;
    const other = person === this.mira ? this.ada : this.mira;
    // What the person's own newest save removed is no one else's doing: the question then names nobody.
    const newest = person.tab.store.getSnapshot().summary.updatedBy;
    const ownSave = conflict.by === null && newest !== null && newest.displayName === person.name;
    if (!ownSave) assert.equal(conflict.by?.displayName, other.name, this.report(`${person.name} is told whose version it is`));
    assert.notEqual(conflict.place.trim(), "", this.report("the place has a name"));
    if (mine) {
      for (const token of tokensIn(conflict.mine)) person.broughtBack.add(token);
      conflict.keepMine();
    }
    else conflict.takeTheirs();
    this.hear(person);
    const kept = tokensIn(mine ? conflict.mine : conflict.theirs);
    const given = [...tokensIn(mine ? conflict.theirs : conflict.mine)].filter((token) => !kept.has(token));
    this.note(person, `${mine ? "keeps theirs, not" : "takes"} the version of ${other.name} at ${conflict.place}`, new Set(given));
  }

  /**
   * Saves what a person has, as the pause after typing does, and checks that nothing is gone.
   *
   * @param person - whose changes are saved
   * @returns a promise that settles after the save
   */
  async save(person: Person<T>): Promise<void> {
    this.log.push(`${person.name} is saved${person.online ? "" : ", but nothing reaches the server"}`);
    if (!person.online && person.handle().dirty) person.host.server.failNext("save", { problem: "network" });
    const saving = person.handle().flush();
    await person.host.clock.advance(0);
    await saving;
    this.check();
  }

  /**
   * Brings a person what the other one saved.
   *
   * @param person - who reads
   * @returns a promise that settles after the read
   */
  async read(person: Person<T>): Promise<void> {
    if (!person.online) return;
    this.log.push(`${person.name} reads`);
    const reading = person.tab.store.refresh();
    await person.host.clock.advance(0);
    await reading;
    this.check();
  }

  /**
   * Cuts a person's browser off from the server, or connects it again.
   *
   * @param person - whose browser
   */
  connect(person: Person<T>): void {
    person.online = !person.online;
    this.log.push(`${person.name} is ${person.online ? "online" : "offline"}`);
  }

  /**
   * Undoes or redoes a person's latest step. Undoing takes away only what they wrote or brought back themselves.
   *
   * @param person - who does it
   * @param step - which of both
   */
  travel(person: Person<T>, step: "undo" | "redo"): void {
    const before = tokensIn(person.handle().held);
    person.handle().history[step]();
    this.hear(person);
    const after = tokensIn(person.handle().held);
    const lost = [...before].filter((token) => !after.has(token));
    if (step === "undo") {
      const others = lost.filter((token) => this.authors.get(token) !== person.name && !person.broughtBack.has(token));
      assert.deepEqual(others, [], this.report(`${person.name} undoes their own step and takes away something of somebody else`));
    }
    for (const token of after) {
      if (before.has(token)) continue;
      person.broughtBack.add(token);
      // What a colleague gave up meanwhile stays given up: this screen only had not heard of it yet.
      this.givers.get(token)?.delete(person.name);
      if ((this.givers.get(token)?.size ?? 0) === 0) this.alive.add(token);
    }
    this.note(person, `${step}es`, new Set(lost));
  }

  /**
   * Closes a person's tab, as a reload does, and opens the document again with what their browser kept.
   *
   * @param person - whose tab
   * @param saves - whether the tab still saves when it closes
   * @returns a promise that settles when the document is open again
   */
  async reopen(person: Person<T>, saves: boolean): Promise<void> {
    this.log.push(`${person.name} closes the document ${saves ? "and saves it" : "without saving"} and opens it again`);
    if (saves && !person.online && person.handle().dirty) person.host.server.failNext("save", { problem: "network" });
    const closing = person.tab.registry.close(DOCUMENT, { save: saves });
    await person.host.clock.advance(0);
    await closing;
    person.tab = this.open(person.host);
    await person.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    if (person.tab.store.getSnapshot().backup !== null) await person.tab.store.restoreBackup();
    this.check();
  }

  /**
   * Decides everything that is open, saves both and reads both, until both see what the server holds.
   *
   * @returns a promise that settles when both agree
   * @throws AssertionError if they never agree, or if the server lacks a text nobody gave up
   */
  async settle(): Promise<void> {
    for (const person of this.people) person.online = true;
    for (let round = 0; round < 12; round += 1) {
      for (const person of this.people) {
        while (person.handle().conflicts.length > 0) this.decide(person, this.choices.chance(0.5));
        await this.save(person);
        await this.read(person);
      }
      if (this.people.every((person) => !person.handle().dirty && person.handle().conflicts.length === 0 && JSON.stringify(person.handle().content) === JSON.stringify(this.saved))) break;
    }
    for (const person of this.people) assert.deepEqual(person.handle().content, this.saved, this.report(`${person.name} sees what is saved`));
    const saved = tokensIn(this.saved);
    assert.deepEqual([...this.alive].filter((token) => !saved.has(token)), [], this.report("every text nobody gave up is saved"));
    const history = tokensIn(this.mira.host.server.history(DOCUMENT));
    assert.deepEqual([...this.writtenOver].filter((token) => !this.reworded.has(token) && !history.has(token) && !saved.has(token)), [], this.report("every saved text of somebody else that was written over is in the history, unless it was brought back"));
  }

  /**
   * Describes the run for a failure.
   *
   * @param message - what is wrong
   * @returns the message, the seed, the steps and both screens
   */
  report(message: string): string {
    const screens = this.people.map((person) => `${person.name}: ${JSON.stringify(person.handle().content)} open: ${JSON.stringify(person.handle().conflicts.map((conflict) => [conflict.path, conflict.mine, conflict.theirs]))}`);
    return [message, `seed ${String(this.seed)}`, ...this.log, `server: ${JSON.stringify(this.saved)}`, ...screens].join("\n");
  }

  /**
   * Opens the document in a person's browser.
   *
   * @param name - the person
   * @param host - their browser
   * @returns the person
   */
  private person(name: string, host: FakeHost): Person<T> {
    const person: Person<T> = { name, host, tab: this.open(host), online: true, broughtBack: new Set(), heard: { count: 0, at: Number.NEGATIVE_INFINITY }, handle: () => person.tab.store.getSnapshot().handle as DocumentHandle<T> };
    return person;
  }

  /**
   * Notes a step, what it gave up and what it added, and checks that nothing else is gone.
   *
   * @param person - who did it
   * @param what - the step
   * @param gives - the tokens it gave up
   * @param adds - the token it added
   */
  private note(person: Person<T>, what: string, gives: ReadonlySet<string>, adds?: string): void {
    this.log.push(`${person.name} ${what}`);
    for (const token of gives) {
      this.alive.delete(token);
      this.givers.set(token, (this.givers.get(token) ?? new Set()).add(person.name));
      // The history joins what one person writes within minutes, so their own first wording need not be in it.
      if (this.authors.get(token) === person.name) this.reworded.add(token);
      else if (this.stored.has(token)) this.writtenOver.add(token);
    }
    if (adds !== undefined) {
      this.alive.add(adds);
      this.authors.set(adds, person.name);
    }
    this.check();
  }

  /**
   * Checks that every text nobody gave up is on the server or on a screen.
   *
   * @throws AssertionError if one is gone
   */
  private check(): void {
    const saved = tokensIn(this.saved);
    for (const token of saved) this.stored.add(token);
    const found = new Set(saved);
    for (const person of this.people) {
      const handle = person.handle();
      for (const token of tokensIn([handle.content, handle.held, handle.conflicts.map((conflict) => [conflict.mine, conflict.theirs])])) found.add(token);
    }
    assert.deepEqual([...this.alive].filter((token) => !found.has(token)), [], this.report("a text is gone that nobody gave up"));
  }
}
