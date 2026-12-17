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
 * Two people type, compose, take back, leave fields, reload, crash and decide at random, over a net that loses, delays
 * and repeats and in a browser whose storage fills up: every typed text is in the table, in its field or in the
 * browser, or was let go by its author, and none that was let go comes back.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { ANSWER_MS, TextOutbox } from "./outbox.ts";
import type { WrittenText } from "./outbox.ts";
import { Clock, Memory, pause, random, refused, settled } from "./outbox.test-support.ts";

/** The slots of the scene's lines. */
const SLOTS: readonly [string, ...string[]] = ["step.a.text", "step.b.text", "step.c.text"];

/** The slots of new lines, which have no row until someone types into them. */
const NEW: readonly string[] = ["step.new.text", "step.newer.text"];

/** The slots of every line. */
const LINES: readonly [string, ...string[]] = [...SLOTS, ...NEW];

/** How long after a delayed copy changed a row the pages may still show an older text, in milliseconds. */
const LATE_MS = 2 * ANSWER_MS;

/** The seeds; each is one run of two people. */
const SEEDS = seedRange(1, 2000, 1000);

/** A person at the scene. */
interface Person {
  /** Their name. */
  readonly name: string;
  /** Their browser's storage, which outlives a reload. */
  readonly storage: Memory;
  /** The page. */
  page: Page;
  /** What they typed and neither took back nor let go of, by slot. */
  readonly wants: Map<string, string>;
  /** What they typed over, by slot, newest last. */
  readonly steps: { readonly slot: string; readonly before: string; readonly after: string }[];
  /** What they let go of and did not type again, by slot and text. */
  readonly gone: Set<string>;
}

/** An open page of a person. */
interface Page {
  /** Its outbox. */
  readonly box: TextOutbox;
  /** Whether it is open; a crashed one does and hears nothing more. */
  alive: boolean;
  /** The newest write to the table that a listing this page took contained. */
  listed: number;
  /** What the person composes, or `null`. */
  composing: { readonly slot: string; readonly shown: string } | null;
  /** The texts this page knows to be stored, by slot, newest last. */
  readonly stored: Map<string, string[]>;
}

/** A scene, its table and the net between them and two people. */
class World {
  /** The clock of both pages. */
  readonly clock = new Clock();
  /** The rows. */
  readonly rows = new Map<string, string>(SLOTS.map((slot) => [slot, `first ${slot}`]));
  /** Every text that was in a row, by slot and text. */
  readonly held = new Set<string>();
  /** The requests and answers on their way. */
  net: (() => void)[] = [];
  /** The people. */
  readonly people: readonly [Person, Person];
  /** The random numbers. */
  private readonly pick: (below: number) => number;
  /** The number of the next text and page. */
  private next = 0;
  /** When a copy that was delayed last changed a row, by slot. */
  private readonly lateAt = new Map<string, number>();
  /** The number of the last write to the table; each listing is as new as the last write it contains. */
  private version = 0;
  /** The number of the last write to each slot's row. */
  private readonly changedAt = new Map<string, number>();
  /** The place of the last writing of every text, by slot and text. */
  private readonly written = new Map<string, number>();
  /**
   * How many texts were stored, taken back, decided, composed and left by a crash, how many found no room, and how many
   * first texts of a new line came second.
   */
  readonly counts = { stored: 0, undone: 0, decided: 0, composed: 0, crashed: 0, unkept: 0, met: 0 };

  /**
   * Opens the scene for two people.
   *
   * @param seed - the seed of the run
   */
  constructor(seed: number) {
    this.pick = random(seed);
    const person = (name: string): Person => {
      const storage = new Memory();
      return { name, storage, page: this.page(name, storage), wants: new Map(), steps: [], gone: new Set() };
    };
    this.people = [person("ada"), person("ben")];
  }

  /**
   * Opens a page.
   *
   * @param name - the person
   * @param storage - their storage
   * @returns the page
   */
  private page(name: string, storage: Memory): Page {
    const clock = {
      now: () => this.clock.now(),
      schedule: (run: () => void, ms: number) => this.clock.schedule(() => (page.alive ? run() : undefined), ms),
    };
    const box = new TextOutbox({ clock, storage, scope: `${name}/p/d`, page: `page-${++this.next}` });
    const page: Page = { box, alive: true, composing: null, stored: new Map(), listed: this.version };
    box.setRows(new Map(this.rows));
    box.connect((typed) => {
      assert.notEqual(page.composing?.slot, typed.slot, "a text is sent while it is being composed");
      const sentAt = this.clock.now();
      return new Promise<void>((stored, failed) =>
        this.net.push(() =>
          this.take(
            typed,
            this.clock.now() - sentAt > ANSWER_MS,
            () => {
              if (page.alive) {
                page.stored.set(typed.slot, [...(page.stored.get(typed.slot) ?? []), typed.text]);
                stored();
              }
            },
            (error) => (page.alive ? failed(error) : undefined),
          ),
        ),
      );
    });
    return page;
  }

  /**
   * Takes a request as the server does: a text that is not the one the person saw is never written over.
   *
   * @param typed - the request
   * @param late - whether the request was sent longer ago than the page waits for its answer, so that the page has sent
   *   the same text again and this is the first copy arriving
   * @param stored - takes the good answer
   * @param failed - takes the bad one
   */
  private take({ slot, text, shown }: WrittenText, late: boolean, stored: () => void, failed: (error: Error) => void): void {
    const now = this.rows.get(slot);
    if ((now ?? "") !== shown && now !== text) {
      this.counts.met += NEW.includes(slot) && shown === "" ? 1 : 0;
      this.net.push(() => failed(refused(`It is "${String(now)}" now.`)));
      return;
    }
    if (late && now !== text) {
      // The server cannot tell a copy that was delayed from a new request when the row went back to the text it shows:
      // nobody can know that the row changed, so no page is held to show the text of this write for a while.
      this.lateAt.set(slot, this.clock.now());
    }
    this.rows.set(slot, text);
    this.changedAt.set(slot, ++this.version);
    this.held.add(`${slot} ${text}`);
    this.written.set(`${slot} ${text}`, ++this.next);
    this.counts.stored++;
    this.net.push(stored);
    for (const person of this.people) {
      this.list(person, this.pick(2) === 0);
    }
  }

  /**
   * Lets a page hear of the rows at some time: as they are then, or as they are now when the listing begins early.
   *
   * @param person - whose page
   * @param early - whether the listing reads the rows now and arrives later
   */
  private list(person: Person, early: boolean): void {
    const rows = early ? new Map(this.rows) : null;
    const asOf = this.version;
    this.net.push(() => {
      person.page.listed = Math.max(person.page.listed, rows === null ? this.version : asOf);
      person.page.box.setRows(rows ?? new Map(this.rows));
    });
  }

  /**
   * Takes what a person typed into a field.
   *
   * @param person - the person
   * @param slot - the slot
   * @param after - the text
   */
  private type(person: Person, slot: string, after: string): void {
    const before = person.page.box.view(slot).text;
    person.page.box.type(slot, after);
    person.wants.set(slot, after);
    person.gone.delete(`${slot} ${after}`);
    person.steps.push({ slot, before, after });
  }

  /**
   * Ends what a person composes, as leaving the field does.
   *
   * @param person - the person
   */
  private compose(person: Person): void {
    const composing = person.page.composing;
    if (composing !== null) {
      this.type(person, composing.slot, `${person.name} composed ${++this.next}`);
      person.page.composing = null;
      person.page.box.release(composing.slot);
      this.counts.composed++;
    }
  }

  /**
   * Ends a page and opens the next one. A text the person was told would not survive is let go with it.
   *
   * @param person - the person
   * @param crash - whether the page ends without a word
   */
  private reopen(person: Person, crash: boolean): void {
    const { page } = person;
    if (crash) {
      this.counts.crashed += page.box.waiting().length;
    } else {
      this.compose(person);
      page.box.close();
    }
    page.alive = false;
    page.box.waiting().filter((slot) => !page.box.kept(slot)).forEach((slot) => person.wants.delete(slot));
    person.page = this.page(person.name, person.storage);
    person.steps.length = 0;
  }

  /**
   * Takes one random step.
   *
   * @param calm - whether the net only delivers
   */
  step(calm = false): void {
    const [ada, ben] = this.people;
    const person = this.pick(2) === 0 ? ada : ben;
    const slot = LINES[this.pick(LINES.length)] ?? LINES[0];
    switch (calm ? 12 : this.pick(17)) {
      case 0:
      case 1:
      case 2:
        this.compose(person);
        this.type(person, slot, `${person.name} ${++this.next}`);
        break;
      case 3: {
        this.compose(person);
        const step = person.steps.pop();
        if (step !== undefined && person.page.box.view(step.slot).text === step.after) {
          person.page.box.type(step.slot, step.before);
          person.wants.delete(step.slot);
          person.gone.delete(`${step.slot} ${step.before}`);
          this.counts.undone++;
        }
        break;
      }
      case 4:
        person.page.box.flush(slot);
        break;
      case 5:
        this.net.splice(this.pick(this.net.length + 1), 1);
        break;
      case 6:
        this.reopen(person, this.pick(2) === 0);
        break;
      case 7:
        this.decide(person, slot);
        break;
      case 8:
        this.compose(person);
        person.page.box.hold(slot);
        person.page.composing = { slot, shown: person.page.box.view(slot).text };
        person.page.box.compose(slot, `${person.page.composing.shown}~`);
        break;
      case 9:
        this.compose(person);
        break;
      case 10:
        person.storage.full = this.pick(3) === 0;
        break;
      case 11:
        this.list(person, true);
        break;
      default:
        this.net.splice(this.pick(this.net.length), 1)[0]?.();
    }
  }

  /**
   * Answers the question of a slot, if there is one.
   *
   * @param person - the person
   * @param slot - the slot
   */
  decide(person: Person, slot: string): void {
    const { box } = person.page;
    if (box.view(slot).stage !== "asked") {
      return;
    }
    this.compose(person);
    this.counts.decided++;
    const choice = this.pick(2) === 0 ? "mine" : "theirs";
    const waited = box.view(slot).text;
    box.decide(slot, choice);
    if (choice === "theirs") {
      for (const text of [waited, person.wants.get(slot) ?? waited]) {
        person.gone.add(`${slot} ${text}`);
      }
      person.wants.delete(slot);
    }
  }

  /**
   * Checks that every text a person wants is in their field, in their browser or was in its row, that what is said about
   * the browser is true, and that no older text comes back.
   */
  check(): void {
    for (const { name, page, storage, wants, gone } of this.people) {
      const { box } = page;
      const kept = [...storage.items].filter(([key]) => key.includes(".typed/"));
      const inBrowser = (slot: string, text: string): boolean =>
        kept.some(([key, item]) => key.endsWith(`/${slot}`) && (JSON.parse(item) as { readonly text: string }).text === text);
      for (const [slot, text] of wants) {
        const waits = box.waiting().includes(slot) && box.view(slot).text === text;
        assert.ok(waits || inBrowser(slot, text) || this.held.has(`${slot} ${text}`), `"${text}" of ${name} in ${slot} is nowhere`);
      }
      for (const slot of box.waiting()) {
        const { text } = box.view(slot);
        this.counts.unkept += box.kept(slot) ? 0 : 1;
        assert.ok(!box.kept(slot) || inBrowser(slot, text), `"${text}" of ${name} in ${slot} is said to be kept and is not`);
        assert.ok(!gone.has(`${slot} ${text}`), `"${text}" of ${name} in ${slot} was let go and is back`);
      }
      if (page.composing !== null) {
        assert.equal(box.view(page.composing.slot).text, page.composing.shown, `the text under the cursor of ${name} was replaced`);
      }
      for (const [slot, texts] of page.stored) {
        const { text, stage } = box.view(slot);
        const last = texts.at(-1) ?? "";
        const age = (each: string): number => this.written.get(`${slot} ${each}`) ?? 0;
        // Until a listing as new as the last write to the row arrived, the page cannot know the row: a listing may be
        // on its way for any time, as nothing in this net times out a listing.
        const unlisted = page.listed < (this.changedAt.get(slot) ?? 0);
        const late = unlisted || this.clock.now() - (this.lateAt.get(slot) ?? Number.NEGATIVE_INFINITY) <= LATE_MS;
        assert.ok(late || stage !== "stored" || !texts.includes(text) || age(text) >= age(last), `${name} sees "${text}" again in ${slot}, after "${last}"`);
      }
    }
  }

  /**
   * Heals the net, answers every question and lets everything arrive.
   *
   * @returns a promise that settles when nothing waits
   */
  async rest(): Promise<void> {
    for (const person of this.people) {
      this.compose(person);
      person.storage.full = false;
    }
    let quiet = 0;
    for (let round = 0; round < 120; round++) {
      while (this.net.length > 0) {
        this.step(true);
        await settled();
      }
      for (const person of this.people) {
        person.page.box.setRows(new Map(this.rows));
        LINES.forEach((slot) => this.decide(person, slot));
      }
      // Less than the outbox waits for an answer: the healed net answers in time.
      await this.clock.advance(ANSWER_MS / 2);
      this.check();
      const left = this.people.some(({ storage }) => [...storage.items.keys()].some((key) => key.includes(".typed/")));
      // What a page stored a moment ago is shown over the rows for half a minute; after it the rows are the truth.
      quiet = !left && this.net.length === 0 && this.people.every(({ page }) => page.box.waiting().length === 0) ? quiet + 1 : 0;
      if (quiet > 4) {
        return;
      }
    }
    const open = this.people.flatMap(({ name, page: { box } }) => box.waiting().map((slot) => `${name} ${slot} ${JSON.stringify(box.view(slot))}`));
    assert.fail(`the texts never come to rest: ${open.join(", ")}, rows ${JSON.stringify([...this.rows])}`);
  }
}

test(`every typed text is in the table, in its field, in the browser or let go, ${seedsTitle(SEEDS, 2000)}`, async () => {
  const total = { stored: 0, undone: 0, decided: 0, composed: 0, crashed: 0, unkept: 0, met: 0 };
  for (const seed of SEEDS) {
    const world = new World(seed);
    try {
      for (let turn = 0; turn < 60; turn++) {
        world.step();
        await world.clock.advance(pause(turn, seed));
        world.check();
      }
      await world.rest();
      world.check();
      for (const { name, page, wants } of world.people) {
        for (const slot of LINES) {
          assert.equal(page.box.view(slot).text, world.rows.get(slot) ?? "", `${name} sees another text than the table has in ${slot}`);
        }
        wants.clear();
      }
    } catch (error) {
      throw new Error(`Seed ${String(seed)}: ${(error as Error).message}`, { cause: error });
    }
    for (const key of Object.keys(total) as (keyof typeof total)[]) {
      total[key] += world.counts[key];
    }
  }
  // A run in which nothing meets proves nothing.
  assert.ok(Math.min(...Object.values(total)) > SEEDS.length / 4, JSON.stringify(total));
});
