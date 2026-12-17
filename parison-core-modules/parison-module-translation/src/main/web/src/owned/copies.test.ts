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
 * Tests that a pasted text arrives whole and brings the translations of the row it was copied from only while it is
 * still that text, whatever the server, the net and the browser do.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { ANSWER_MS, DEAD_MS, PAUSE_MS, TextOutbox } from "./outbox.ts";
import type { WrittenText } from "./outbox.ts";
import { Clock, Memory, random, refused, settled } from "./outbox.test-support.ts";

/** The row the texts are copied from. */
const FROM = { table: "t1", entry: "e1" };

/** The rows on the server, with the rule of the real one, and the row each text took its translations from. */
class Server {
  /** The rows. */
  readonly rows = new Map<string, string>();
  /** The row whose translations each slot took along with its text. */
  readonly copied = new Map<string, string>();
  /** What was asked. */
  readonly asked: WrittenText[] = [];
  /** Whether the net is down. */
  offline = false;
  /** Whether the next answer is lost though the text is stored. */
  loseNext = false;
  write = (typed: WrittenText): Promise<void> => {
    this.asked.push(typed);
    if (this.offline) {
      return Promise.reject(refused("Network error", 0));
    }
    const now = this.rows.get(typed.slot) ?? "";
    if (now !== typed.shown && now !== typed.text) {
      return Promise.reject(refused(`Someone changed it to "${now}".`));
    }
    this.rows.set(typed.slot, typed.text);
    if (typed.copyOf === undefined) {
      this.copied.delete(typed.slot);
    } else {
      this.copied.set(typed.slot, `${typed.copyOf.table}/${typed.copyOf.entry}:${typed.text}`);
    }
    if (this.loseNext) {
      this.loseNext = false;
      return Promise.reject(refused("Network error", 0));
    }
    return Promise.resolve();
  };
}

/** An open page: its outbox, and what ends it without a word. */
interface Page {
  /** The outbox. */
  readonly box: TextOutbox;
  /** Ends the page as a crash does: nothing it scheduled runs, and nothing it sends arrives. */
  readonly crash: () => void;
}

/**
 * Opens a page with an outbox over a server.
 *
 * @param server - the server
 * @param clock - the clock
 * @param storage - the browser's storage
 * @param name - the page
 * @returns the page
 */
function open(server: Server, clock: Clock, storage: Memory, name: string): Page {
  let alive = true;
  const own = {
    now: () => clock.now(),
    schedule: (run: () => void, ms: number) =>
      clock.schedule(() => {
        if (alive) run();
      }, ms),
  };
  const box = new TextOutbox({ clock: own, storage, scope: "p/d", page: name });
  box.setRows(new Map(server.rows));
  box.connect(async (typed) => (alive ? server.write(typed) : new Promise(() => undefined)));
  return { box, crash: () => (alive = false) };
}

describe("a pasted text", () => {
  test("is sent at once, with the row it was copied from", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box } = open(server, clock, new Memory(), "a");
    box.paste("s", "Who wrote this?", FROM);
    assert.equal(box.view("s").text, "Who wrote this?");
    await settled();
    assert.deepEqual(server.asked, [{ slot: "s", text: "Who wrote this?", shown: "", copyOf: FROM }]);
    assert.equal(box.view("s").stage, "stored");
  });

  test("typed over before it is sent goes without the translations of another text", async () => {
    const [server, clock] = [new Server(), new Clock()];
    server.offline = true;
    const { box } = open(server, clock, new Memory(), "a");
    box.paste("s", "Who wrote this?", FROM);
    await settled();
    box.type("s", "Who wrote that?");
    server.offline = false;
    box.flush("s");
    await settled();
    await clock.advance(PAUSE_MS);
    assert.equal(server.rows.get("s"), "Who wrote that?");
    assert.equal(server.copied.has("s"), false, "translations of another text never come along");
  });

  test("kept over a reload is sent whole, with its row", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    server.offline = true;
    const first = open(server, clock, storage, "a");
    first.box.paste("s", "Kept", FROM);
    await settled();
    first.box.close();
    server.offline = false;
    open(server, clock, storage, "b");
    await settled();
    assert.equal(server.rows.get("s"), "Kept");
    assert.equal(server.copied.get("s"), "t1/e1:Kept");
  });

  test("a hundred lines pasted offline all arrive after a crash", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    server.offline = true;
    const first = open(server, clock, storage, "a");
    for (let line = 0; line < 100; line++) {
      first.box.paste(`step.${String(line)}.text`, `Line ${String(line)}`, { table: "t1", entry: `e${String(line)}` });
    }
    await clock.advance(ANSWER_MS);
    // The page crashes: it neither closes nor beats any more.
    first.crash();
    await clock.advance(DEAD_MS + 1_000);
    server.offline = false;
    const { box: second } = open(server, clock, storage, "b");
    second.flush();
    for (let turn = 0; turn < 400 && second.waiting().length > 0; turn++) {
      await clock.advance(1_000);
    }
    for (let line = 0; line < 100; line++) {
      assert.equal(server.rows.get(`step.${String(line)}.text`), `Line ${String(line)}`);
      assert.equal(server.copied.get(`step.${String(line)}.text`), `t1/e${String(line)}:Line ${String(line)}`);
    }
  });
});

describe("a text undo lets go of", () => {
  test("leaves what a closed page kept for the slot, and the next beat takes it over", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    server.rows.set("s", "Hello");
    server.offline = true;
    const closed = open(server, clock, storage, "b");
    closed.box.type("s", "Hello from the train");
    await clock.advance(PAUSE_MS);
    closed.crash();
    server.offline = false;
    const { box } = open(server, clock, storage, "a");
    server.rows.set("s", "Hello Ben");
    box.type("s", "Hello you");
    await clock.advance(PAUSE_MS);
    box.setRows(new Map(server.rows));
    assert.equal(box.view("s").stage, "asked");
    box.type("s", "Hello");
    const question = box.letGo("s");
    assert.deepEqual(question, { base: "Hello", other: "Hello Ben" });
    assert.equal(box.view("s").text, "Hello Ben");
    await clock.advance(DEAD_MS + 30_000);
    box.setRows(new Map(server.rows));
    await settled();
    assert.equal(box.view("s").text, "Hello from the train", "the closed page's words are never gone unseen");
    assert.equal(box.view("s").other, "Hello Ben");
  });

  test("comes back as the question it was", async () => {
    const [server, clock] = [new Server(), new Clock()];
    server.rows.set("s", "Hello");
    const { box } = open(server, clock, new Memory(), "a");
    server.rows.set("s", "Hello Ben");
    box.type("s", "Hello you");
    await clock.advance(PAUSE_MS);
    box.setRows(new Map(server.rows));
    box.type("s", "Hello");
    const question = box.letGo("s");
    assert.ok(question !== null);
    box.ask("s", "Hello you", question);
    assert.deepEqual(box.view("s"), { text: "Hello you", stage: "asked", other: "Hello Ben", refusal: null });
    await clock.advance(ANSWER_MS);
    assert.equal(server.rows.get("s"), "Hello Ben", "nothing is written over the other text unasked");
  });
});

/** The seeds; each is one run of pastes, typing, reloads, crashes and a net that fails. */
const SEEDS = seedRange(1, 600, 300);

/** The slots of the new lines. */
const SLOTS: readonly string[] = ["step.a.text", "step.b.text", "step.c.text", "step.d.text"];

test(`a pasted or typed text lands whole and never takes another text's translations, ${seedsTitle(SEEDS, 600)}`, async () => {
  const total = { pasted: 0, typed: 0, reloaded: 0, crashed: 0, lost: 0 };
  for (const seed of SEEDS) {
    const [server, clock, storage, next] = [new Server(), new Clock(), new Memory(), random(seed)];
    let pages = 0;
    let page = open(server, clock, storage, `p${String(pages)}`);
    // What the person wants in each slot, and whether it was pasted as it is.
    const wants = new Map<string, { readonly text: string; readonly pasted: boolean }>();
    try {
      for (let turn = 0; turn < 40; turn++) {
        const slot = SLOTS[next(SLOTS.length)] ?? "";
        const { box } = page;
        const roll = next(10);
        if (roll < 3) {
          const text = `paste ${String(seed)}-${String(turn)}`;
          box.paste(slot, text, { table: "t1", entry: `${slot}-${String(turn)}` });
          wants.set(slot, { text, pasted: true });
          total.pasted++;
        } else if (roll < 6) {
          const text = `${box.view(slot).text}+${String(turn)}`;
          box.type(slot, text);
          wants.set(slot, { text, pasted: false });
          total.typed++;
        } else if (roll === 6) {
          server.offline = !server.offline;
        } else if (roll === 7) {
          server.loseNext = true;
          total.lost++;
        } else if (roll === 8) {
          page.box.close();
          page = open(server, clock, storage, `p${String(++pages)}`);
          total.reloaded++;
        } else {
          page.crash();
          await clock.advance(DEAD_MS + 1_000);
          page = open(server, clock, storage, `p${String(++pages)}`);
          total.crashed++;
        }
        await clock.advance(next(3) === 0 ? ANSWER_MS + 1 : PAUSE_MS);
        page.box.setRows(new Map(server.rows));
        for (const [each, want] of wants) {
          assert.equal(page.box.view(each).text, want.text, `the page shows another text than was typed in ${each}`);
        }
      }
      server.offline = false;
      const { box } = page;
      box.flush();
      for (let turn = 0; turn < 200 && box.waiting().length > 0; turn++) {
        await clock.advance(10_000);
        box.setRows(new Map(server.rows));
      }
      for (const [slot, want] of wants) {
        assert.equal(server.rows.get(slot), want.text, `the server lacks the text of ${slot}`);
        const copied = server.copied.get(slot);
        if (copied !== undefined) {
          assert.ok(copied.endsWith(`:${want.text}`), `${slot} took the translations of another text: ${copied}`);
        }
      }
      for (const typed of server.asked) {
        if (typed.copyOf !== undefined) {
          assert.ok(typed.text.startsWith("paste "), `a typed text was sent as a copy: ${typed.text}`);
        }
      }
    } catch (error) {
      throw new Error(`Seed ${String(seed)}: ${(error as Error).message}`, { cause: error });
    }
  }
  assert.ok(Math.min(...Object.values(total)) > SEEDS.length / 4, JSON.stringify(total));
});
