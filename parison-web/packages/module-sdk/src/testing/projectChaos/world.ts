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
 * The people, the server and the rules of one project chaos run.
 *
 * @packageDocumentation
 */

import type { DocumentHandle } from "../../contracts/document.ts";
import type { DocumentStoreRegistry, HostBridge } from "../../contracts/host.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { StoreAdapter } from "../../document/chaos/adapter.ts";
import { CHAOS_PROJECT, ChaosServer } from "../../document/chaos/fakeServer.ts";
import { Rng } from "../../document/chaos/rng.ts";
import { ChaosClock, ChaosScheduler, settle } from "../../document/chaos/scheduler.ts";
import { deepEqual } from "../../document/store/diff.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../fakeHost.ts";
import type { ChaosRandom, ProjectChaosFailure, ProjectChaosOptions, ProjectChaosRule, ProjectChaosStep } from "./contract.ts";
import { ChaosTextServer, createTextOutbox, type ChaosTextOutbox, type FollowRow } from "./texts.ts";

/** The id of the document of every run. */
const DOCUMENT = "document-1";

/** The names of the people of a run, in order. */
export const PEOPLE = ["ada", "ben", "cyd"] as const;

/** The most rounds in which everyone is driven to rest. */
const ROUNDS = 10;

/**
 * What a person sees: the content with their own values, and the text of every slot in it.
 */
interface Sight {
  /** The content. */
  readonly content: unknown;
  /** The texts by slot. */
  readonly texts: Readonly<Record<string, string>>;
}

/** How the label of a text in the history starts; a change of the document has another one. */
const TEXT_LABEL = "text ";

/**
 * One person with their current page.
 */
interface Person {
  /** The name, which requests and notifications are held under. */
  readonly name: string;
  /** The host, whose storage outlives a reload. */
  readonly host: FakeHost;
  /** The bridge to the shared server. */
  readonly bridge: HostBridge;
  /** The document stores of the page. */
  registry: DocumentStoreRegistry;
  /** The document's store. */
  store: StoreAdapter;
  /** Unmounts the view of the document. */
  detach: () => void;
  /** The texts. */
  outbox: ChaosTextOutbox;
  /** The labels of what can be undone, edits and texts in one order as the document's history holds them, the latest last. */
  undoable: (string | null)[];
  /** Whether the person's page may not know what became of a save it sent. */
  unsettled: boolean;
  /** Whether every request of the person fails. */
  offline: boolean;
  /** The parts the person added and the ones they removed, by their last act; a part they see again counts as kept. */
  readonly acts: Map<string, "added" | "removed">;
}

/**
 * How things stood at the last rest, as long as at most one person did anything since.
 */
interface Mark {
  /** Who did something since, or `null`. */
  solo: Person | null;
  /** The length of everyone's history. */
  readonly depths: ReadonlyMap<Person, number>;
  /** What everyone saw. */
  readonly sights: ReadonlyMap<Person, Sight>;
  /** What the server held. */
  readonly stored: unknown;
}

/**
 * The people, the server and what must be true, for one run.
 */
export class World {
  /** The broken rule, or `null`. */
  failure: ProjectChaosFailure | null = null;
  /** What happened. */
  readonly stats = { saves: 0, texts: 0, decisions: 0, faults: 0, undone: 0, leftAlone: 0, undoneAll: 0 };
  /** The document and the texts. */
  private readonly options: ProjectChaosOptions<unknown>;
  /** The clock. */
  private readonly clock = new ChaosClock();
  /** Holds every request and notification. */
  private readonly scheduler = new ChaosScheduler();
  /** The server's document. */
  private readonly server: ChaosServer;
  /** The server's texts. */
  private readonly texts: ChaosTextServer;
  /** The people. */
  private readonly people: readonly Person[];
  /** What became of every typed text, by slot and text: typed and not stored yet, in its row, or replaced. */
  private readonly typed = new Map<string, "open" | "stored" | "replaced">();
  /** How things stood at the last rest, or `null` when it cannot be compared with any more. */
  private mark: Mark | null = null;
  /** What the server must hold at the next rest, after everything was undone, or `null`. */
  private expected: { readonly stored: unknown } | null = null;
  /** What was undone all at once and can be done again, or `null`. */
  private undone: { readonly person: Person; readonly count: number; readonly sight: Sight } | null = null;
  /** The next number in the label of a change. */
  private labels = 0;

  /**
   * Opens the document for everyone.
   *
   * @param options - the document and the texts
   * @param follow - what becomes of the rows when the document changes
   */
  constructor(options: ProjectChaosOptions<unknown>, follow: FollowRow) {
    this.options = options;
    const { documentType, initial } = options;
    this.server = new ChaosServer(this.scheduler, this.clock, { id: DOCUMENT, module: documentType.module, type: documentType.name, content: initial });
    this.texts = new ChaosTextServer(this.scheduler, options.slots(initial), follow);
    this.server.onSaved = (save) => {
      this.stats.saves++;
      this.texts.follow(options.slots(save.after));
    };
    this.texts.onWritten = (slot, before, after) => {
      this.stats.texts++;
      this.typed.set(textKey(slot, before), "replaced");
      this.typed.set(textKey(slot, after), "stored");
    };
    for (const row of this.texts.list()) {
      this.typed.set(textKey(row.slot, row.text), "stored");
    }
    this.people = PEOPLE.slice(0, options.people ?? 2).map((name) => {
      const host = createFakeHost({ user: { username: name, displayName: name }, now: this.clock.now() });
      const bridge = this.server.bridgeFor(fakeHostBridge(host));
      const page = this.openPage(name, host, bridge);
      return { name, host, bridge, ...page, unsettled: false, offline: false, acts: new Map() };
    });
  }

  /**
   * Opens a page: the stores start from what the server and the person's storage hold.
   *
   * @param name - the person's name
   * @param host - the person's host
   * @param bridge - the bridge to the server
   * @returns the page's stores, with nothing to undo
   */
  private openPage(name: string, host: FakeHost, bridge: HostBridge): Pick<Person, "registry" | "store" | "detach" | "outbox" | "undoable"> {
    const registry = createDocumentStoreRegistry(bridge);
    const opened = registry.open(CHAOS_PROJECT, this.server.read(), this.options.documentType);
    const link = this.texts.link(name, this.clock, host.storage as Storage);
    return {
      registry,
      store: new StoreAdapter(opened),
      detach: opened.attachView(),
      outbox: this.options.outbox?.(link) ?? createTextOutbox(link),
      undoable: [],
    };
  }

  /**
   * Makes up the next step from what the people see now.
   *
   * @remarks
   * Half of the texts go into the first slot, where people meet.
   *
   * It stays away from one known defect of the document's store: what an undo gives back counts as saved while the
   * page has not heard that the own save it takes back was stored. When that answer never comes, because it is lost,
   * too late, or the page is reloaded, the saved content wins and the undo is gone. The tests of this file spell the
   * ways out. So nobody undoes a change of the document here before their saves are settled.
   *
   * @param rng - the random choices
   * @param number - the number of the step, which makes its edit and its text unlike all others
   * @param only - the one person who does anything, or `null` for everyone
   * @returns the step
   */
  generate(rng: Rng, number: number, only: number | null): ProjectChaosStep {
    const who = only ?? rng.int(this.people.length);
    const person = this.people[who] as Person;
    const slots = this.options.slots(person.store.held());
    const waiting = this.scheduler.pending().length;
    const open = this.open(person).length;
    const everyone = only === null;
    const { history } = handleOf(person);
    // Who works alone stays above the last rest, which everything is compared with in the end.
    const done = only !== null && person.undoable.length <= (this.mark?.depths.get(person) ?? 0);
    const undo = done || (person.unsettled && history.canUndo && !isText(history.undoLabel)) ? 0 : 8;
    const redo = person.unsettled && history.canRedo && !isText(history.redoLabel) ? 0 : 4;
    return rng.weighted<() => ProjectChaosStep>([
      [22, () => ({ t: "edit", who, seed: number })],
      [slots.length > 0 ? 22 : 0, () => ({ t: "type", who, slot: rng.chance(0.5) ? (slots[0] as string) : rng.pick(slots), text: `text ${String(number)}` })],
      [waiting > 0 ? 34 : 0, () => ({ t: "net", action: rng.weighted([[14, "deliver"], [5, "process"], [3, "drop"], [3, "fail"]]), pick: rng.int(waiting) })],
      [10, () => ({ t: "tick", ms: rng.weighted([[2, 100], [6, 800], [2, 5_000], [1, 20_000]]) })],
      [undo, () => ({ t: "undo", who })],
      [redo, () => ({ t: "redo", who })],
      [4, () => ({ t: "flush", who })],
      [open > 0 && everyone ? 10 : 0, () => ({ t: "decide", who, choice: rng.pick(["mine", "theirs"]), pick: rng.int(open) })],
      [everyone ? 3 : 0, () => ({ t: "reload", who })],
      [person.offline ? 8 : 2, () => ({ t: "offline", who, on: !person.offline })],
    ])();
  }

  /**
   * Runs one step and checks the rules.
   *
   * @param step - the step
   * @returns a promise that settles when the immediate effects of the step are over
   */
  async apply(step: ProjectChaosStep): Promise<void> {
    if (step.t === "net") {
      this.net(step.action, step.pick);
    } else if (step.t === "tick") {
      await this.clock.advance(step.ms);
    } else if (step.t === "rest") {
      await this.rest();
      return;
    } else {
      const person = this.people[step.who];
      if (person !== undefined) {
        this.act(person, step);
      }
    }
    await this.observe();
  }

  /**
   * Decides what happens to one waiting request or notification.
   *
   * @param action - what happens
   * @param pick - which one
   */
  private net(action: "deliver" | "process" | "drop" | "fail", pick: number): void {
    const waiting = this.scheduler.pending();
    const delivery = waiting[pick % Math.max(1, waiting.length)];
    if (delivery === undefined) {
      return;
    }
    if (action === "deliver" || (action === "process" && delivery.state === "processed")) {
      this.scheduler.deliver(delivery.id);
    } else if (action === "process") {
      this.scheduler.process(delivery.id);
    } else {
      this.stats.faults++;
      if (action === "drop" || delivery.kind === "notify") {
        this.scheduler.drop(delivery.id);
      } else {
        this.scheduler.fail(delivery.id, "network");
      }
    }
  }

  /**
   * Runs a step of a person.
   *
   * @param person - the person
   * @param step - the step
   */
  private act(person: Person, step: Extract<ProjectChaosStep, { readonly who: number }>): void {
    const { store, outbox } = person;
    if (step.t === "offline") {
      person.offline = step.on;
      if (!step.on) {
        this.reconnect(person);
      }
      return;
    }
    if (step.t === "flush") {
      store.flush();
      return;
    }
    // Who is offered their unsaved changes after a reload takes them back before anything else.
    if (store.backupCount() > 0) {
      return;
    }
    const mark = this.mark;
    if (step.t !== "undoAll" && step.t !== "redoAll") {
      this.undone = null;
      this.expected = null;
      if (mark !== null) {
        mark.solo ??= person;
        if (mark.solo !== person || step.t === "reload" || step.t === "decide") {
          this.mark = null;
        }
      }
    }
    // A decision is about both sides: who keeps a deletion also deletes what someone else put into the deleted part.
    const before = [...this.options.parts(store.held()), ...(step.t === "decide" ? this.options.parts(store.content()) : [])];
    switch (step.t) {
      case "edit": {
        const random = new Rng(Math.imul(step.seed, 0x9e3779b1));
        let ids = 0;
        const chance: ChaosRandom = {
          int: (bound) => random.int(bound),
          chance: (probability) => random.chance(probability),
          pick: (items) => random.pick(items),
          id: () => `n${String(step.seed)}x${String(ids++)}`,
        };
        this.change(person, (content) => this.options.edit(content, chance));
        break;
      }
      case "change":
        this.change(person, step.change);
        break;
      case "type":
        if (this.options.slots(store.held()).includes(step.slot)) {
          this.type(person, step.slot, step.text);
        }
        break;
      case "undo":
      case "redo":
        this.move(person, step.t);
        if (mark !== null && person.undoable.length < (mark.depths.get(person) ?? 0)) {
          this.mark = null;
        }
        break;
      case "undoAll":
        this.undoAll(person);
        break;
      case "redoAll":
        this.redoAll(person);
        break;
      case "decide": {
        const open = this.open(person);
        open[step.pick % Math.max(1, open.length)]?.(step.choice);
        break;
      }
      case "reload":
        person.detach();
        void person.registry.close(DOCUMENT, { save: false });
        outbox.close();
        Object.assign(person, this.openPage(person.name, person.host, person.bridge));
        return;
    }
    const after = new Set(this.options.parts(store.held()));
    for (const part of before) {
      if (!after.has(part)) {
        person.acts.set(part, "removed");
      }
    }
    for (const part of after) {
      if (!before.includes(part)) {
        person.acts.set(part, "added");
      }
    }
  }

  /**
   * Changes the document, which records the change in its history.
   *
   * @param person - the person
   * @param update - the change
   */
  private change(person: Person, update: (content: unknown) => unknown): void {
    const label = `change ${String(this.labels++)}`;
    handleOf(person).change(update, { label });
    if (handleOf(person).history.undoLabel === label) {
      person.undoable.push(label);
    }
  }

  /**
   * Finishes a text and records it in the document's history, as a module does, watching what its undo does to others.
   *
   * @param person - the person
   * @param slot - the slot
   * @param text - the text
   */
  private type(person: Person, slot: string, text: string): void {
    const { outbox } = person;
    const before = outbox.shown(slot);
    if (before === text) {
      return;
    }
    const step = outbox.type(slot, text);
    this.replaced(slot, before, text);
    const watched = (direction: "undo" | "redo", left: string): boolean => {
      const seen = outbox.shown(slot);
      const done = step[direction]();
      const now = outbox.shown(slot);
      if (seen !== left && now !== seen) {
        this.fail("undo-took-others", `${direction} by ${person.name} in ${slot} replaced "${seen}" with "${now}", though the step had left "${left}"`);
      }
      this.replaced(slot, seen, now);
      return done;
    };
    const label = `${TEXT_LABEL}${String(this.labels++)}`;
    handleOf(person).history.record({ label, undo: () => watched("undo", text), redo: () => watched("redo", before) });
    person.undoable.push(label);
  }

  /**
   * Remembers that a person replaced a text they saw.
   *
   * @param slot - the slot
   * @param before - the text they saw
   * @param after - the text they see now
   */
  private replaced(slot: string, before: string, after: string): void {
    if (before === after) {
      return;
    }
    // A text in its row stays there until the server takes the new one; only a waiting one is gone at once.
    if (this.typed.get(textKey(slot, before)) === "open") {
      this.typed.set(textKey(slot, before), "replaced");
    }
    if (this.typed.get(textKey(slot, after)) !== "stored") {
      this.typed.set(textKey(slot, after), "open");
    }
  }

  /**
   * Undoes or redoes one step of the document's history.
   *
   * @param person - the person
   * @param direction - which of the two
   * @returns whether the step was done, `false` when what it touched was left alone, or `null` when there was nothing
   *   to do or an open conflict has to be decided first
   */
  private move(person: Person, direction: "undo" | "redo"): boolean | null {
    const { store, undoable } = person;
    const { canUndo, canRedo, redoLabel } = handleOf(person).history;
    if (store.conflicts().length > 0 || !store.canEdit() || !(direction === "undo" ? canUndo : canRedo)) {
      return null;
    }
    const done = store[direction]();
    if (direction === "undo") {
      undoable.pop();
      this.stats.undone++;
    } else if (done) {
      undoable.push(redoLabel ?? null);
    }
    if (!done) {
      this.stats.leftAlone++;
    }
    return done;
  }

  /**
   * Undoes everything the person did since the last rest and compares, when nobody else did anything.
   *
   * @param person - the person
   */
  private undoAll(person: Person): void {
    const mark = this.mark;
    if (mark === null || (mark.solo !== null && mark.solo !== person)) {
      return;
    }
    const sight = this.sight(person);
    let count = 0;
    while (person.undoable.length > (mark.depths.get(person) ?? 0)) {
      const done = this.move(person, "undo");
      if (done === null) {
        break;
      }
      // A step that had nothing to take back is gone and cannot be done again.
      count += done ? 1 : 0;
    }
    this.stats.undoneAll++;
    this.compare("undoing everything", this.sight(person), mark.sights.get(person));
    this.expected = { stored: mark.stored };
    this.undone = { person, count, sight };
  }

  /**
   * Does again what {@link World.undoAll} took back and compares with what the person saw before.
   *
   * @param person - the person
   */
  private redoAll(person: Person): void {
    const undone = this.undone;
    if (undone === null || undone.person !== person) {
      return;
    }
    this.undone = null;
    this.expected = null;
    for (let count = 0; count < undone.count; count++) {
      this.move(person, "redo");
    }
    this.compare("redoing everything", this.sight(person), undone.sight);
  }

  /**
   * Compares what is there with what must be there after an undo or a redo of everything.
   *
   * @param what - what was done
   * @param found - what is there
   * @param wanted - what must be there
   */
  private compare(what: string, found: unknown, wanted: unknown): void {
    if (!deepEqual(found, wanted)) {
      this.fail("undo-incomplete", `${what} gave ${JSON.stringify(found)} instead of ${JSON.stringify(wanted)}`);
    }
  }

  /**
   * Returns what a person sees.
   *
   * @param person - the person
   * @returns the content with their own values and the text of every slot
   */
  private sight(person: Person): Sight {
    const content = person.store.held();
    return { content, texts: Object.fromEntries(this.options.slots(content).map((slot) => [slot, person.outbox.shown(slot)])) };
  }

  /**
   * Returns what the server holds; a row nobody wrote into counts as none.
   *
   * @returns the content and the rows by slot
   */
  private stored(): unknown {
    const rows = this.texts.list().filter((row) => row.text !== "").map(({ slot, text, aside, translations }) => [slot, { text, aside, translations }] as const);
    return { content: this.server.content, rows: Object.fromEntries(rows) };
  }

  /**
   * Lists what waits for a decision of a person: the conflicts of the document, then the refused texts.
   *
   * @param person - the person
   * @returns a function per decision, which takes it
   */
  private open(person: Person): ((choice: "mine" | "theirs") => void)[] {
    const { store, outbox } = person;
    return [
      ...store.conflicts().map(({ id }) => (choice: "mine" | "theirs"): void => {
        this.stats.decisions++;
        const before = store.content();
        store.decide(id, choice);
        // Keeping one's own value is a change, which the store records by itself.
        if (choice === "mine" && store.content() !== before) {
          person.undoable.push(handleOf(person).history.undoLabel ?? null);
        }
      }),
      ...outbox.waiting().filter((each) => each.refused).map(({ slot }) => (choice: "mine" | "theirs"): void => {
        this.stats.decisions++;
        const before = outbox.shown(slot);
        outbox.decide(slot, choice);
        if (choice === "theirs") {
          // What they see now may be older than the server's row, so it counts as nobody's waiting text.
          this.typed.set(textKey(slot, before), "replaced");
        }
      }),
    ];
  }

  /**
   * Reads everything again after a person came back online, as the live channel does.
   *
   * @param person - the person
   */
  private reconnect(person: Person): void {
    person.store.refresh();
    this.texts.announce(person.name);
  }

  /**
   * Lets the effects of a step settle, fails what people send while they are offline, and checks every rule that
   * holds at any time.
   *
   * @returns a promise that settles after the checks
   */
  private async observe(): Promise<void> {
    await settle();
    for (const person of this.people) {
      if (person.store.backupCount() > 0) {
        person.store.restoreBackup();
      }
    }
    await settle();
    for (const person of this.people.filter((each) => each.offline)) {
      for (const delivery of this.scheduler.pending({ owner: person.name })) {
        this.stats.faults++;
        if (delivery.kind === "notify") {
          this.scheduler.drop(delivery.id);
        } else {
          this.scheduler.fail(delivery.id, "network");
        }
      }
    }
    await settle();
    for (const person of this.people) {
      this.look(person);
    }
    const slots = new Set(this.options.slots(this.server.content));
    for (const row of this.texts.list()) {
      if (row.aside === slots.has(row.slot)) {
        this.fail("row-out-of-step", `the row of ${row.slot} is ${row.aside ? "aside" : "active"} though the stored document has ${row.aside ? "that" : "no such"} slot`);
      }
    }
    const waiting = new Set(this.people.flatMap((person) => person.outbox.waiting().map((each) => textKey(each.slot, each.text))));
    for (const [key, state] of this.typed) {
      const [slot, text] = JSON.parse(key) as [string, string];
      const there = this.texts.row(slot)?.text === text;
      if (text !== "" && !there && (state === "stored" || (state === "open" && !waiting.has(key)))) {
        this.fail("text-lost", `"${text}", typed into ${slot}, is ${state === "stored" ? "gone from its row" : "in no row and in no outbox"}`);
      }
    }
  }

  /**
   * Looks at one person's page: follows changes the store recorded by itself, and what the person sees again.
   *
   * @param person - the person
   */
  private look(person: Person): void {
    if (this.scheduler.pending({ owner: person.name, kind: "save" }).length > 0) {
      person.unsettled = true;
    } else if (person.store.quiet() && deepEqual(person.store.content(), this.server.content)) {
      person.unsettled = false;
    }
    const fault = person.store.fault();
    if (fault !== null) {
      this.fail("fault", fault);
    }
    if (person.store.backupCount() > 0) {
      return;
    }
    const { canUndo, undoLabel } = handleOf(person).history;
    if (canUndo && (undoLabel ?? null) !== (person.undoable.at(-1) ?? null)) {
      // Taking back unsaved changes after a reload is a change of its own.
      person.undoable.push(undoLabel ?? null);
    }
    // Who sees a part again that the server holds too no longer wants it gone, unless their own removal is still on
    // its way, as after a reload that overtook it.
    if (this.scheduler.pending({ owner: person.name }).some((delivery) => delivery.kind !== "notify")) {
      return;
    }
    const stored = new Set(this.options.parts(this.server.content));
    for (const part of this.options.parts(person.store.held())) {
      if (stored.has(part) && person.acts.get(part) === "removed") {
        person.acts.delete(part);
      }
    }
  }

  /**
   * Brings everyone to rest: the network heals, every conflict is decided, everything is saved. Then checks that
   * everyone sees what the server holds and that nothing is lost.
   *
   * @returns a promise that settles when everyone rests or a rule broke
   */
  async rest(): Promise<void> {
    const choices = new Rng(this.labels + 1);
    this.scheduler.auto = true;
    let restless: string | null = "";
    for (let round = 0; round < ROUNDS && restless !== null && this.failure === null; round++) {
      for (const person of this.people) {
        person.offline = false;
        this.reconnect(person);
      }
      await this.pass(8_000);
      this.people.forEach((person, who) => {
        for (let count = 0; count < 100 && this.open(person).length > 0; count++) {
          // "Mine" can meet the next conflict; after a few rounds the other value is taken, which always ends.
          this.act(person, { t: "decide", who, choice: round < 4 && choices.chance(0.5) ? "mine" : "theirs", pick: 0 });
        }
        person.store.flush();
      });
      await this.pass(36_000);
      restless = this.restless();
    }
    this.scheduler.auto = false;
    if (this.failure !== null) {
      return;
    }
    if (restless !== null) {
      this.fail("no-rest", restless);
      return;
    }
    this.checkParts();
    const stored = this.stored();
    if (this.expected !== null) {
      this.compare("undoing everything", stored, this.expected.stored);
    }
    this.mark = {
      solo: null,
      depths: new Map(this.people.map((person) => [person, person.undoable.length])),
      sights: new Map(this.people.map((person) => [person, this.sight(person)])),
      stored,
    };
  }

  /**
   * Checks that no part is there twice and that every missing part was deleted by someone.
   */
  private checkParts(): void {
    const parts = this.options.parts(this.server.content);
    const twice = parts.find((part, index) => parts.indexOf(part) !== index);
    if (twice !== undefined) {
      this.fail("part-twice", `the part ${twice} is in the stored document twice`);
    }
    const there = new Set(parts);
    for (const part of new Set([...this.options.parts(this.options.initial), ...this.people.flatMap((person) => [...person.acts.keys()])])) {
      if (!there.has(part) && !this.people.some((person) => person.acts.get(part) === "removed")) {
        this.fail("part-lost", `the part ${part} is gone though nobody deleted it`);
      }
    }
  }

  /**
   * Delivers everything that waits and lets time pass, delivering in between.
   *
   * @param ms - how much time passes
   * @returns a promise that settles when the time passed
   */
  private async pass(ms: number): Promise<void> {
    for (let passed = 0; passed < ms; passed += 2_000) {
      await this.scheduler.deliverAll();
      await this.clock.advance(2_000);
    }
    await this.scheduler.deliverAll();
    await this.observe();
  }

  /**
   * Tells what keeps someone from resting.
   *
   * @returns the first reason, or `null` when everyone rests and sees what the server holds
   */
  private restless(): string | null {
    for (const person of this.people) {
      if (!person.store.quiet()) {
        return `the document of ${person.name} does not come to rest: ${person.store.describe()}`;
      }
      if (!deepEqual(person.store.content(), this.server.content)) {
        return `${person.name} sees ${JSON.stringify(person.store.content())} where the server holds ${JSON.stringify(this.server.content)}`;
      }
      const waiting = person.outbox.waiting()[0];
      if (waiting !== undefined) {
        return `the text "${waiting.text}" of ${person.name} in ${waiting.slot} is never stored`;
      }
      const wrong = this.options.slots(this.server.content).find((slot) => person.outbox.shown(slot) !== (this.texts.row(slot)?.text ?? ""));
      if (wrong !== undefined) {
        return `${person.name} sees "${person.outbox.shown(wrong)}" in ${wrong} where the server holds "${this.texts.row(wrong)?.text ?? ""}"`;
      }
    }
    return null;
  }

  /**
   * Reports a broken rule; only the first counts.
   *
   * @param rule - the rule
   * @param detail - what was found
   */
  fail(rule: ProjectChaosRule, detail: string): void {
    this.failure ??= { rule, detail };
  }

  /**
   * Closes every page.
   */
  dispose(): void {
    for (const person of this.people) {
      person.detach();
      person.outbox.close();
      void person.registry.close(DOCUMENT, { save: false });
    }
  }
}

/**
 * Names a text in a slot.
 *
 * @param slot - the slot
 * @param text - the text
 * @returns the name
 */
function textKey(slot: string, text: string): string {
  return JSON.stringify([slot, text]);
}

/**
 * Returns whether a step of a history is a text.
 *
 * @param label - the label of the step
 * @returns whether it is
 */
function isText(label: string | null | undefined): boolean {
  return label?.startsWith(TEXT_LABEL) ?? false;
}

/**
 * Returns the current handle of a person's document.
 *
 * @param person - the person
 * @returns the handle
 */
function handleOf(person: Person): DocumentHandle<unknown> {
  return person.store.store.getSnapshot().handle;
}
