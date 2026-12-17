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
 * Lets two people share one browser, each with two tabs, through sessions that run out, sign-outs with and without
 * discarding, reloads and lost answers, and shows that a text is only ever stored, shown and kept for the one who typed
 * it, and that none is lost unless its author chose so.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { PersonAtWork } from "@parison/module-sdk";
import { createPersonGate, forgetPersonalEntries, openPersonalStorage, waitingPersonalKeys } from "@parison/module-sdk/host";
import type { PersonGate } from "@parison/module-sdk/host";
import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { OwnedTextsSource, OwnedTextsStored, OwnedTextsWrite } from "../api.ts";
import { ANSWER_MS } from "./outbox.ts";
import { Clock, Memory, pause, random, refused, settled } from "./outbox.test-support.ts";
import { sessionOf } from "./session.ts";
import type { OwnedTextsSession } from "./session.ts";

/** The slots of the scene's lines. */
const SLOTS: readonly [string, ...string[]] = ["step.a.text", "step.b.text"];

/** The people who use the browser. */
const NAMES: readonly [string, ...string[]] = ["ada", "ben"];

/** The seeds; each is one run of one browser. */
const SEEDS = seedRange(1, 2000, 1000);

/** A tab with the scene open. */
interface Tab {
  /** Whom the page works for. */
  readonly name: string;
  /** Tells whether they are there; their timers end with it. */
  readonly gate: PersonGate;
  /** The fields' state. */
  readonly session: OwnedTextsSession;
}

/**
 * Returns the error of a request nobody who is signed in made.
 *
 * @returns the error
 */
const nobody = (): Error => Object.assign(new Error("Sign in again."), { status: 401 });

/** A browser, the server and the net between them. */
class Browser {
  /** The clock of every tab. */
  readonly clock = new Clock();
  /** What the tabs share. */
  readonly area = new Memory();
  /** The rows on the server. */
  readonly rows = new Map<string, string>(SLOTS.map((slot) => [slot, `first ${slot}`]));
  /** Every text that was in a row. */
  readonly held = new Set<string>(this.rows.values());
  /** Whose session the browser's cookie names; `null` after it ran out. */
  cookie: string | null = "ada";
  /** The requests and answers on their way. */
  net: (() => void)[] = [];
  /** What each person typed and neither replaced nor let go of. */
  readonly wants = new Map<string, Set<string>>(NAMES.map((name) => [name, new Set()]));
  /** What each person agreed to discard. */
  readonly discarded = new Set<string>();
  /** How often each person signed out. */
  private readonly signOuts = new Map<string, number>();
  /** The random numbers. */
  private readonly pick: (below: number) => number;
  /** The number of the next text. */
  private next = 0;
  /** The tabs. */
  readonly tabs: [Tab, Tab];
  /** How often the interesting things happened. */
  readonly counts = { stored: 0, refused: 0, expired: 0, changed: 0, returned: 0, discarded: 0 };

  /**
   * Opens the scene in two tabs.
   *
   * @param seed - the seed of the run
   */
  constructor(seed: number) {
    this.pick = random(seed);
    this.tabs = [this.open("ada"), this.open("ada")];
  }

  /**
   * Opens the scene for a person.
   *
   * @param name - the person
   * @returns the tab
   */
  private open(name: string): Tab {
    const gate = createPersonGate({
      clock: this.clock,
      lastSignOut: (username) => String(this.signOuts.get(username) ?? 0),
      storage: (username, module, open, options) => openPersonalStorage(this.area, username, module, open, options),
    });
    gate.name(name);
    const host = gate.person();
    const person: PersonAtWork = { ...host, storage: (options) => host.storage("core.translation", options) };
    const session = sessionOf(person, gate.clock, "p", "d");
    const write: OwnedTextsSource["write"] = (typed) => this.request(gate, name, typed);
    session.source = { document: { content: {}, dirty: false, canEdit: true }, write } as unknown as OwnedTextsSource;
    session.outbox.setRows(new Map(this.rows));
    session.outbox.connect((written) => session.write(written));
    return { name, gate, session };
  }

  /**
   * Sends a request as the host does: nothing of a person who is not there leaves the browser, and what leaves it names
   * them.
   *
   * @param gate - the person's gate
   * @param name - the person
   * @param typed - the texts
   * @returns the answer
   */
  private request(gate: PersonGate, name: string, typed: OwnedTextsWrite): Promise<OwnedTextsStored> {
    if (gate.presence() !== "here") {
      return Promise.reject(nobody());
    }
    return new Promise((answer, fail) => {
      this.net.push(() => {
        if (this.cookie !== name) {
          this.counts.refused++;
          this.net.push(() => {
            gate.leave();
            fail(nobody());
          });
          return;
        }
        const [edit] = typed.texts;
        assert.ok(edit !== undefined && typed.document === "d");
        const now = this.rows.get(edit.name);
        if (now !== edit.shown && now !== edit.text) {
          this.net.push(() => fail(refused(`It is "${String(now)}" now.`)));
          return;
        }
        assert.ok(this.held.has(edit.text) || edit.text.startsWith(`${this.cookie} `), `"${edit.text}" is stored under the name of ${this.cookie}`);
        this.rows.set(edit.name, edit.text);
        this.held.add(edit.text);
        this.counts.stored++;
        this.net.push(() => answer({ strings: [{ slot: edit.name, text: edit.text }] }));
      });
    });
  }

  /**
   * Lets a person type over what a field shows.
   *
   * @param tab - the tab
   * @param slot - the slot
   */
  private type({ name, gate, session }: Tab, slot: string): void {
    if (gate.presence() !== "here") {
      return;
    }
    const before = session.outbox.view(slot).text;
    const after = `${name} ${String(++this.next)}`;
    session.outbox.type(slot, after);
    this.wants.get(name)?.delete(before);
    this.wants.get(name)?.add(after);
  }

  /**
   * Signs a person in, in one tab; the other one hears of it with its next request.
   *
   * @param place - which tab
   * @param name - the person
   */
  signIn(place: 0 | 1, name: string): void {
    const tab = this.tabs[place];
    this.cookie = name;
    if (tab.name === name && tab.gate.back()) {
      this.counts.returned++;
      return;
    }
    this.counts.changed += tab.name === name ? 0 : 1;
    tab.gate.close();
    this.tabs[place] = this.open(name);
  }

  /**
   * Signs the person of a tab out, who either stays or discards what still waits.
   *
   * @param place - which tab
   */
  private signOut(place: 0 | 1): void {
    const { name, gate } = this.tabs[place];
    if (gate.presence() !== "here" || this.cookie !== name) {
      return;
    }
    const waiting = waitingPersonalKeys(this.area, name);
    for (const tab of this.tabs) {
      const open = tab.name === name && tab.gate.presence() !== "gone" ? tab.session.outbox.waiting() : [];
      assert.ok(open.every((slot) => waiting.some((key) => key.endsWith(`/${slot}`))), "a text waits and the sign-out does not ask about it");
    }
    if (waiting.length > 0 && this.pick(2) === 0) {
      return;
    }
    const texts = waiting.map((key) => (JSON.parse(this.area.getItem(key) ?? "{}") as { readonly text: string }).text);
    this.cookie = null;
    this.signOuts.set(name, (this.signOuts.get(name) ?? 0) + 1);
    gate.end();
    forgetPersonalEntries(this.area, name, waiting);
    this.tellTabs();
    gate.close();
    for (const text of texts) {
      this.wants.get(name)?.delete(text);
      this.discarded.add(text);
      this.counts.discarded++;
    }
  }

  /**
   * Takes one random step.
   */
  step(): void {
    const place = this.pick(2) === 0 ? 0 : 1;
    const tab = this.tabs[place];
    const slot = SLOTS[this.pick(SLOTS.length)] ?? SLOTS[0];
    switch (this.pick(16)) {
      case 0:
      case 1:
      case 2:
      case 3:
        this.type(tab, slot);
        break;
      case 4:
        tab.session.outbox.flush();
        break;
      case 5:
        this.net.splice(this.pick(this.net.length + 1), 1);
        break;
      case 6:
        this.cookie = null;
        this.counts.expired++;
        break;
      case 7:
        this.signOut(place);
        break;
      case 8:
      case 9:
        if (tab.gate.presence() !== "here") {
          this.signIn(place, this.cookie ?? NAMES[this.pick(2)] ?? "ada");
        }
        break;
      case 10:
        if (tab.gate.presence() === "here") {
          tab.session.outbox.setRows(new Map(this.rows));
        }
        break;
      case 11:
        this.decide(tab, slot);
        break;
      case 12:
        if (this.cookie !== null && this.pick(3) === 0) {
          // A page that crashed: the browser says nothing to it any more.
          tab.gate.close();
          this.tabs[place] = this.open(this.cookie);
        }
        break;
      default:
        this.net.splice(this.pick(this.net.length), 1)[0]?.();
    }
  }

  /**
   * Answers the question of a slot, if there is one.
   *
   * @param tab - the tab
   * @param slot - the slot
   */
  private decide({ name, gate, session: { outbox } }: Tab, slot: string): void {
    const view = outbox.view(slot);
    if (view.stage !== "asked" || gate.presence() !== "here") {
      return;
    }
    if (this.pick(2) === 0) {
      outbox.decide(slot, "mine");
      return;
    }
    // Letting go of a text is for every closed page that kept one for the line.
    const open = this.tabs.filter((tab) => tab.session.outbox !== outbox && tab.name === name).map((tab) => tab.session.outbox.view(slot).text);
    for (const [key, item] of this.area.items) {
      const { text } = JSON.parse(item) as { readonly text?: string };
      if (text !== undefined && key.startsWith(`parison.personal.${name}/`) && key.endsWith(`/${slot}`) && !open.includes(text)) {
        this.wants.get(name)?.delete(text);
      }
    }
    this.wants.get(name)?.delete(view.text);
    outbox.decide(slot, "theirs");
    this.tellTabs();
  }

  /**
   * Tells the open pages that items were deleted, as the browser does.
   */
  private tellTabs(): void {
    for (const { session } of this.tabs) {
      session.outbox.restore();
    }
  }

  /**
   * Checks that every text belongs to its author, wherever it is, and that none is lost or back after it was discarded.
   */
  check(): void {
    for (const { name, gate, session } of this.tabs) {
      if (gate.presence() === "gone") {
        continue;
      }
      for (const slot of SLOTS) {
        const { text } = session.outbox.view(slot);
        assert.ok(text.startsWith(`${name} `) || this.held.has(text), `${name} is shown "${text}"`);
      }
      for (const slot of session.outbox.waiting()) {
        const { text } = session.outbox.view(slot);
        assert.ok(text.startsWith(`${name} `), `"${text}" waits under the name of ${name}`);
        assert.ok(!this.discarded.has(text), `"${text}" was discarded and is back`);
      }
    }
    const kept = new Map<string, string>();
    for (const [key, item] of this.area.items) {
      const { text } = JSON.parse(item) as { readonly text?: string };
      if (text !== undefined) {
        kept.set(text, key);
        assert.ok(key.startsWith(`parison.personal.${text.split(" ")[0] ?? ""}/`), `"${text}" is kept under ${key}`);
        assert.ok(!this.discarded.has(text), `"${text}" was discarded and is still kept`);
      }
    }
    for (const [name, texts] of this.wants) {
      for (const text of texts) {
        assert.ok(this.held.has(text) || kept.has(text), `"${text}" of ${name} is nowhere`);
      }
    }
  }

  /**
   * Signs a person in and lets everything of theirs arrive.
   *
   * @param name - the person
   * @returns a promise that settles when nothing of theirs waits
   */
  async rest(name: string): Promise<void> {
    this.signIn(0, name);
    this.signIn(1, name);
    for (let round = 0; round < 60; round++) {
      while (this.net.length > 0) {
        this.net.shift()?.();
        await settled();
      }
      for (const place of [0, 1] as const) {
        if (this.tabs[place].gate.presence() !== "here") {
          // An answer of the time before the sign-in arrived late.
          this.signIn(place, name);
        }
        const tab = this.tabs[place];
        tab.session.outbox.setRows(new Map(this.rows));
        SLOTS.forEach((slot) => this.decide(tab, slot));
      }
      await this.clock.advance(ANSWER_MS / 2);
      this.check();
      if (this.net.length === 0 && waitingPersonalKeys(this.area, name).length === 0) {
        return;
      }
    }
    assert.fail(`the texts of ${name} never come to rest: ${waitingPersonalKeys(this.area, name).join(", ")}`);
  }
}

test(`every text stays with the person who typed it, ${seedsTitle(SEEDS, 2000)}`, async () => {
  const total = { stored: 0, refused: 0, expired: 0, changed: 0, returned: 0, discarded: 0 };
  for (const seed of SEEDS) {
    const browser = new Browser(seed);
    try {
      for (let turn = 0; turn < 80; turn++) {
        browser.step();
        await browser.clock.advance(pause(turn, seed));
        browser.check();
      }
      for (const name of NAMES) {
        await browser.rest(name);
      }
      for (const [name, texts] of browser.wants) {
        for (const text of texts) {
          assert.ok(browser.held.has(text), `"${text}" of ${name} never reached the table`);
        }
      }
    } catch (error) {
      throw new Error(`Seed ${String(seed)}: ${(error as Error).message}`, { cause: error });
    }
    for (const key of Object.keys(total) as (keyof typeof total)[]) {
      total[key] += browser.counts[key];
    }
  }
  // A run in which nobody ever changes proves nothing.
  assert.ok(Math.min(...Object.values(total)) > SEEDS.length / 4, JSON.stringify(total));
});

test("a text typed while the session ran out is no refused one, and leaves as soon as the person is back", async () => {
  const browser = new Browser(1);
  const [{ gate, session }] = browser.tabs;
  browser.cookie = null;
  session.outbox.type("step.a.text", "ada 1");
  session.outbox.flush();
  for (const run of [...browser.net.splice(0), () => undefined]) {
    run();
    await settled();
    browser.net.splice(0).forEach((answer) => answer());
    await settled();
  }
  assert.equal(gate.presence(), "away");
  assert.deepEqual(session.outbox.view("step.a.text"), { text: "ada 1", stage: "failed", other: null, refusal: null });
  browser.signIn(0, "ada");
  await settled();
  assert.equal(browser.net.length, 1, "it waits for no pause");
});

test("the fields' state ends with the sign-out, and the next one of the same person goes on with what was kept", async () => {
  const browser = new Browser(1);
  const [{ gate, session }] = browser.tabs;
  session.outbox.type("step.a.text", "ada 1");
  gate.end();
  browser.signIn(0, "ada");
  const next = browser.tabs[0].session;
  assert.notEqual(next, session);
  assert.equal(next.outbox.view("step.a.text").text, "ada 1", "the page that ended counts as closed at once");
  await browser.rest("ada");
  assert.equal(browser.rows.get("step.a.text"), "ada 1");
});
