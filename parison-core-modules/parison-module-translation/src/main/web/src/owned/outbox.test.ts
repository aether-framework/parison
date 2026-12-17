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
 * Tests that a typed text is never lost and never takes another person's, whatever the server and the browser do.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { ANSWER_MS, PAUSE_MS, TextOutbox } from "./outbox.ts";
import type { WrittenText } from "./outbox.ts";
import { Clock, Memory, refused, settled } from "./outbox.test-support.ts";

/** The rows on the server, with the rule of the real one: a text is stored over the text the writer saw. */
class Server {
  /** The rows. */
  readonly rows = new Map<string, string>();
  /** What was asked. */
  readonly asked: WrittenText[] = [];
  /** What happens to the next requests; `ok` when empty. */
  readonly fate: ("ok" | "offline" | "lostAnswer" | "silent" | "no")[] = [];
  write = (typed: WrittenText): Promise<void> => {
    this.asked.push(typed);
    const fate = this.fate.shift() ?? "ok";
    if (fate === "offline") {
      return Promise.reject(refused("Network error", 0));
    }
    if (fate === "no") {
      return Promise.reject(refused("The table is in the trash."));
    }
    const now = this.rows.get(typed.slot) ?? "";
    if (now !== typed.shown && now !== typed.text) {
      return Promise.reject(refused(`Someone changed it to "${now}".`));
    }
    this.rows.set(typed.slot, typed.text);
    return fate === "lostAnswer" ? Promise.reject(refused("Network error", 0)) : fate === "silent" ? new Promise(() => undefined) : Promise.resolve();
  };
}

/**
 * A page with an outbox over a server.
 *
 * @param server - the server
 * @param clock - the clock
 * @param storage - the browser's storage, or `null` without one
 * @param name - the page
 * @param scope - the person, project and document
 * @returns the outbox, and a function that reads the rows
 */
function page(server: Server, clock: Clock, storage: Memory | null, name = "a", scope = "p/d"): { box: TextOutbox; see: () => void } {
  const box = new TextOutbox({ clock, storage, scope, page: name });
  const see = (): void => box.setRows(new Map(server.rows));
  see();
  box.connect(server.write);
  return { box, see };
}

describe("a typed text", () => {
  test("is sent once after a pause, shown meanwhile and after it, and leaves the storage", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const { box, see } = page(server, clock, storage);
    box.type("s", "H");
    box.type("s", "Hi");
    assert.deepEqual(box.view("s"), { text: "Hi", stage: "waiting", other: null, refusal: null });
    await clock.advance(PAUSE_MS - 1);
    assert.equal(server.asked.length, 0);
    await clock.advance(1);
    assert.deepEqual(server.asked, [{ slot: "s", text: "Hi", shown: "" }]);
    assert.deepEqual(box.view("s"), { text: "Hi", stage: "stored", other: null, refusal: null }, "the row lags, the text stays");
    see();
    assert.equal(box.view("s").text, "Hi");
    assert.equal([...storage.items.keys()].filter((key) => key.includes("typed")).length, 0);
  });

  test("goes on from what was stored while the row lags behind", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box } = page(server, clock, new Memory());
    box.type("s", "One");
    box.flush("s");
    await settled();
    box.type("s", "One two");
    box.flush("s");
    await settled();
    assert.equal(server.rows.get("s"), "One two");
    assert.equal(server.asked[1]?.shown, "One");
  });

  test("survives a lost answer, and a newer text follows it", async () => {
    for (const fate of ["lostAnswer", "silent", "offline"] as const) {
      const [server, clock] = [new Server(), new Clock()];
      const { box } = page(server, clock, new Memory());
      server.fate.push(fate);
      box.type("s", "One");
      box.flush("s");
      await settled();
      box.type("s", "Two");
      await clock.advance(ANSWER_MS + 5_000);
      assert.equal(server.rows.get("s"), "Two", fate);
      assert.equal(box.view("s").stage, "stored", fate);
    }
  });

  test("taken back while an answer is missing is taken back on the server too", async () => {
    const [server, clock] = [new Server(), new Clock()];
    server.rows.set("s", "Old");
    const { box } = page(server, clock, new Memory());
    server.fate.push("lostAnswer");
    box.type("s", "New");
    box.flush("s");
    await settled();
    box.type("s", "Old");
    await clock.advance(10_000);
    assert.equal(server.rows.get("s"), "Old");
    assert.deepEqual(box.waiting(), []);
  });

  test("is kept without a connection and arrives when it is back", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box } = page(server, clock, new Memory());
    server.fate.push("offline", "offline", "offline", "offline", "offline");
    box.type("s", "Kept");
    await clock.advance(80_000);
    assert.equal(box.view("s").stage, "failed");
    assert.equal(box.view("s").refusal, null);
    // The pauses grow, so the sixth try of the text comes later than it did with a pause of one minute.
    await clock.advance(600_000);
    assert.equal(server.rows.get("s"), "Kept");
  });

  test("is not sent again at once when the view's write saves the page and so asks for every waiting text", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const box = new TextOutbox({ clock, storage: new Memory(), scope: "p/d", page: "a" });
    box.setRows(new Map());
    // A view that saves its document before the words, and the document's save takes in every held text.
    box.connect((typed) => {
      box.flush();
      return server.write(typed);
    });
    server.fate.push(...Array.from({ length: 200 }, () => "offline" as const));
    box.type("s", "Kept");
    box.type("t", "Also kept");
    await clock.advance(PAUSE_MS);
    await settled();
    assert.equal(server.asked.length, 2, "each text is tried once and then waits for its pause");
    await clock.advance(3_600_000);
    assert.ok(server.asked.length <= 16, `${server.asked.length} tries in an hour`);
    assert.deepEqual(box.waiting().toSorted(), ["s", "t"]);
  });

  test("whose answer is lost is not sent again at once because the rows were listed meanwhile", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const box = new TextOutbox({ clock, storage: new Memory(), scope: "p/d", page: "a" });
    const see = (): void => box.setRows(new Map(server.rows));
    see();
    // The server stores the text, the page lists the rows anew, and only then the lost answer arrives.
    box.connect((typed) => server.write(typed).finally(see));
    server.fate.push(...Array.from({ length: 200 }, () => "lostAnswer" as const));
    box.type("s", "Kept");
    await clock.advance(PAUSE_MS);
    await settled();
    assert.ok(server.asked.length <= 2, `${String(server.asked.length)} tries at once`);
    await clock.advance(3_600_000);
    assert.ok(server.asked.length <= 16, `${String(server.asked.length)} tries in an hour`);
    assert.equal(server.rows.get("s"), "Kept");
  });

  test("whose try is on its way when a colleague's text arrives asks about it, also after many lost answers", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    server.fate.push(...Array.from({ length: 6 }, () => "silent" as const));
    box.type("s", "Mine");
    while (server.asked.length < 6) {
      await clock.advance(ANSWER_MS / 4);
    }
    // The sixth try waits for its answer; meanwhile a colleague writes, and the page lists the rows.
    server.rows.set("s", "Theirs");
    see();
    await clock.advance(ANSWER_MS * 2);
    assert.deepEqual(box.view("s"), { text: "Mine", stage: "asked", other: "Theirs", refusal: null }, "the news is not lost with the try, nor left for the next long pause");
    box.decide("s", "mine");
    await clock.advance(PAUSE_MS);
    assert.equal(server.rows.get("s"), "Mine");
    assert.deepEqual(box.waiting(), []);
  });

  test("that follows one of unknown fate goes as soon as that one is stored, not after the pause of a failed try", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    server.fate.push(...Array.from({ length: 6 }, () => "offline" as const));
    box.type("s", "One");
    box.flush("s");
    await settled();
    box.type("s", "Two");
    while (server.asked.length < 6) {
      await clock.advance(1_000);
    }
    // The page waits long before its next try; meanwhile a colleague writes another line, and the page lists the rows.
    server.rows.set("t", "Ben");
    see();
    await clock.advance(PAUSE_MS);
    assert.deepEqual(
      server.asked.slice(6).map(({ text }) => text),
      ["One", "Two"],
      "the text of unknown fate goes first, and the newer one follows at once",
    );
    assert.equal(server.rows.get("s"), "Two");
    assert.deepEqual(box.waiting(), []);
  });

  test("that never gets through is tried at growing pauses, then left to the person, and is kept", async () => {
    for (const fate of ["offline", "lostAnswer"] as const) {
      const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
      const { box } = page(server, clock, storage);
      server.fate.push(...Array.from({ length: 200 }, () => fate));
      box.type("s", "Kept");
      await clock.advance(3_600_000);
      const tries = server.asked.length;
      assert.ok(tries >= 4 && tries <= 8, `${fate}: ${tries} tries in an hour`);
      await clock.advance(86_400_000);
      assert.equal(server.asked.length, tries, `${fate}: it does not go on for ever`);
      assert.deepEqual(box.waiting(), ["s"]);
      assert.equal(box.view("s").stage, "failed");
      assert.ok([...storage.items].some(([key, item]) => key.includes("typed") && item.includes("Kept")), "the text is kept");
      server.fate.length = 0;
      box.flush("s");
      await settled();
      assert.equal(server.rows.get("s"), "Kept", "a try of the person goes through");
    }
  });

  test("that is typed on while a failed try goes again waits for the pause of the last key", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const box = new TextOutbox({ clock, storage, scope: "p/d", page: "a" });
    box.setRows(new Map(server.rows));
    server.fate.push("offline");
    box.connect((typed) => {
      const sent = server.write(typed);
      if (server.asked.length === 1) {
        // A colleague's text arrives while the first try is on its way.
        server.rows.set("t", "Colleague");
        box.setRows(new Map(server.rows));
      }
      return sent;
    });
    box.type("s", "A");
    box.flush("s");
    box.type("s", "AB");
    await settled();
    assert.deepEqual(server.asked.map((each) => each.text), ["A", "A"], "the person is still typing");
    await clock.advance(PAUSE_MS);
    await settled();
    assert.equal(server.rows.get("s"), "AB");
  });

  test("that never got through goes again when the person comes back to the page, a refused one does not", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const { box } = page(server, clock, storage);
    server.fate.push(...Array.from({ length: 7 }, () => "offline" as const));
    box.type("s", "Kept");
    await clock.advance(86_400_000);
    assert.equal(box.view("s").stage, "failed");
    const tries = server.asked.length;
    box.retry();
    await settled();
    assert.equal(server.asked.length, tries + 1, "coming back tries once");
    assert.equal(server.rows.get("s"), "Kept");
    assert.deepEqual(box.waiting(), []);
    server.fate.push(...Array.from({ length: 10 }, () => "no" as const));
    box.type("t", "No");
    await clock.advance(86_400_000);
    const refused = server.asked.length;
    box.retry();
    await settled();
    assert.equal(server.asked.length, refused, "a refusal waits for a change or the person's try");
  });

  test("that is refused stays with the server's sentence, is not sent for ever, and goes with the next change", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    server.fate.push("no", "no", "no", "no");
    box.type("s", "Kept");
    await clock.advance(1_000_000);
    assert.equal(server.asked.length, 4);
    assert.deepEqual(box.view("s"), { text: "Kept", stage: "failed", other: null, refusal: "The table is in the trash." });
    see();
    await settled();
    assert.equal(server.rows.get("s"), "Kept");
  });

  test("too long for the server does not block the shorter one", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box } = page(server, clock, new Memory());
    server.fate.push("no");
    box.type("s", "Much too long");
    box.flush("s");
    await settled();
    box.type("s", "Short");
    await clock.advance(PAUSE_MS);
    assert.deepEqual(server.asked.map((each) => each.text), ["Much too long", "Short"]);
    assert.equal(server.rows.get("s"), "Short");
  });
});

describe("two people in one line", () => {
  /**
   * Ada and Ben both begin from "Old", and Ben is first.
   *
   * @returns Ada's page
   */
  async function both(): Promise<{ server: Server; clock: Clock; box: TextOutbox; see: () => void }> {
    const [server, clock] = [new Server(), new Clock()];
    server.rows.set("s", "Old");
    const { box, see } = page(server, clock, new Memory());
    box.type("s", "Ada's");
    server.rows.set("s", "Ben's");
    await clock.advance(PAUSE_MS);
    return { server, clock, box, see };
  }

  test("both texts are there until the person decides, and nothing is sent over the other one", async () => {
    const { server, clock, box, see } = await both();
    see();
    assert.deepEqual(box.view("s"), { text: "Ada's", stage: "asked", other: "Ben's", refusal: null });
    const asked = server.asked.length;
    await clock.advance(500_000);
    assert.equal(server.asked.length, asked);
    assert.equal(server.rows.get("s"), "Ben's");
  });

  test("mine replaces the other one", async () => {
    const { server, box, see } = await both();
    see();
    box.decide("s", "mine");
    await settled();
    assert.equal(server.rows.get("s"), "Ada's");
    assert.equal(box.view("s").stage, "stored");
  });

  test("theirs lets go", async () => {
    const { server, box, see } = await both();
    see();
    box.decide("s", "theirs");
    await settled();
    assert.equal(server.rows.get("s"), "Ben's");
    assert.deepEqual(box.view("s"), { text: "Ben's", stage: "stored", other: null, refusal: null });
  });

  test("the question shows the newest text of the other person, and goes when they take it back", async () => {
    const { server, box, see } = await both();
    see();
    server.rows.set("s", "Ben's second");
    see();
    assert.equal(box.view("s").other, "Ben's second");
    server.rows.set("s", "Old");
    see();
    await settled();
    assert.equal(server.rows.get("s"), "Ada's");
  });

  test("an answer that comes after the other person's newer text does not hide it", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, null);
    let answer = (): void => undefined;
    box.connect(({ slot, text }) => {
      server.rows.set(slot, text);
      return new Promise<void>((stored) => {
        answer = stored;
      });
    });
    box.type("s", "mine");
    box.flush("s");
    server.rows.set("s", "theirs");
    see();
    answer();
    await settled();
    assert.equal(box.view("s").text, "theirs");
    assert.deepEqual(box.waiting(), []);
    await clock.advance(ANSWER_MS);
    assert.equal(box.view("s").text, "theirs");
  });
  test("a table that is gone is no text someone emptied", async () => {
    const { server, clock, box } = await both();
    server.fate.push("no", "no", "no", "no", "no");
    box.setRows(new Map());
    await clock.advance(5_000);
    assert.equal(box.view("s").other, null);
    assert.equal(box.view("s").text, "Ada's");
  });
});

describe("pages", () => {
  test("a reload keeps the words and sends them", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    server.fate.push("offline");
    const first = page(server, clock, storage);
    first.box.type("s", "Kept", () => ({ id: "l1" }));
    await clock.advance(PAUSE_MS);
    first.box.close();
    const second = new TextOutbox({ clock, storage, scope: "p/d", page: "b" });
    assert.equal(second.view("s").text, "Kept");
    assert.deepEqual(second.line("s"), { id: "l1" });
    second.setRows(new Map());
    second.connect(server.write);
    await settled();
    assert.equal(server.rows.get("s"), "Kept");
    assert.equal([...storage.items.keys()].filter((key) => key.includes("typed")).length, 0);
  });

  test("two tabs do not touch each other's texts, and a crashed one is taken over", async () => {
    const [clock, storage] = [new Clock(), new Memory()];
    const server = new Server();
    const one = new TextOutbox({ clock, storage, scope: "p/d", page: "a" });
    const two = new TextOutbox({ clock, storage, scope: "p/d", page: "b" });
    one.type("s", "One");
    two.type("s", "Two");
    two.type("t", "Also two");
    await clock.advance(400_000);
    assert.deepEqual([one.view("s").text, two.view("s").text, one.view("t").text], ["One", "Two", ""]);
    two.close();
    await clock.advance(400_000);
    assert.equal(one.view("t").text, "Also two");
    assert.equal(one.view("s").text, "One", "its own text stays, and the other one waits in the storage");
    assert.equal([...storage.items.values()].some((item) => item.includes('"Two"')), true);
    one.setRows(new Map());
    one.connect(server.write);
    await clock.advance(400_000);
    one.setRows(new Map(server.rows));
    assert.deepEqual([one.view("s").text, one.view("s").stage, one.view("s").other], ["Two", "asked", "One"]);
  });

  test("another person, project or document never sees the texts", () => {
    const [clock, storage] = [new Clock(), new Memory()];
    const one = new TextOutbox({ clock, storage, scope: "p/d", page: "a" });
    one.type("s", "Secret");
    one.close();
    for (const scope of ["ben/p/d", "q/d", "p/d2"]) {
      assert.deepEqual(new TextOutbox({ clock, storage, scope, page: scope }).waiting(), []);
    }
  });

  test("pages that crashed leave nothing behind, and an open one keeps its item", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    storage.setItem("parison.translation.page/crashed", String(clock.now()));
    page(server, clock, storage);
    assert.equal(storage.length, 2);
    await clock.advance(200_000);
    assert.equal(storage.length, 1);
    assert.equal(storage.key(0), "parison.translation.page/a");
  });

  test("a full storage is said, and the text still arrives", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const { box } = page(server, clock, storage);
    storage.full = true;
    box.type("s", "Kept");
    assert.equal(box.kept(), false);
    await clock.advance(PAUSE_MS);
    assert.equal(server.rows.get("s"), "Kept");
  });

  test("leaving the document sends what waits", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const box = new TextOutbox({ clock, storage: new Memory(), scope: "p/d", page: "a" });
    box.setRows(new Map());
    box.connect(server.write);
    box.type("s", "One");
    box.type("t", "Two");
    box.flush();
    await settled();
    assert.deepEqual([...server.rows], [["s", "One"], ["t", "Two"]]);
  });
});

describe("a text waiting in the browser", () => {
  test("in a format this page cannot read is neither deleted nor written over, and is said", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const foreign = ['{"v":2,"words":["Hello"]}', '{"text":"Hi","base":""}', "no json"];
    foreign.forEach((item, index) => storage.items.set(`parison.translation.typed/p/d/old${String(index)}/s`, item));
    const { box } = page(server, clock, storage);
    let told = 0;
    box.subscribe(null, () => told++);
    box.type("s", "Mine");
    await clock.advance(400_000);
    assert.equal(server.rows.get("s"), "Mine");
    box.drop("s");
    assert.deepEqual([...storage.items].filter(([key]) => key.includes("typed")).map(([, item]) => item), foreign);
    assert.equal(box.unread(), 3);
    assert.equal(box.reloadable(), 1, "only the text of a newer format may be read after a reload");
    storage.items.set("parison.translation.typed/p/d/old9/t", '{"v":2}');
    told = 0;
    await clock.advance(31_000);
    assert.equal(box.unread(), 4);
    assert.equal(box.reloadable(), 2);
    assert.ok(told > 0, "the listeners hear of it");
  });

  test("is kept or not for each line by itself", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const { box } = page(server, clock, storage);
    server.fate.push(...Array.from({ length: 20 }, () => "offline" as const));
    storage.full = true;
    box.type("a", "A long text");
    storage.full = false;
    box.type("b", "b");
    assert.equal(box.kept("a"), false, "a later line says nothing about this one");
    assert.equal(box.kept("b"), true);
    assert.equal(box.kept(), false);
    await clock.advance(31_000);
    assert.equal(box.kept("a"), true, "there is room again, so the text was stored with the next sign of life");
    assert.ok([...storage.items].some(([key, item]) => key.endsWith("/a") && item.includes("A long text")));
  });

  test("that the storage would not take from a closed page leaves with the text", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const first = page(server, clock, storage, "a").box;
    first.type("s", "Once");
    first.close();
    storage.full = true;
    const { box } = page(server, clock, storage, "b");
    assert.ok([...storage.items.keys()].some((key) => key.endsWith("/a/s")), "it stays under its old key until there is room");
    await settled();
    assert.equal(server.rows.get("s"), "Once");
    storage.full = false;
    assert.deepEqual(box.waiting(), []);
    assert.equal([...storage.items.keys()].filter((key) => key.includes("typed")).length, 0);
  });

  test("that was let go does not come back from a crashed page, and the text of an open one stays", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const crashed = { now: () => clock.now(), schedule: () => () => undefined };
    const dead = new TextOutbox({ clock: crashed, storage, scope: "p/d", page: "dead" });
    dead.type("s", "Older");
    const open = new TextOutbox({ clock, storage, scope: "p/d", page: "open" });
    open.type("s", "Elsewhere");
    const { box } = page(server, clock, storage, "new");
    box.type("s", "Newer");
    box.drop("s");
    await clock.advance(400_000);
    assert.deepEqual(box.waiting(), []);
    assert.equal(server.rows.get("s"), undefined);
    assert.equal(open.view("s").text, "Elsewhere");
    box.drop("s");
    open.sleep();
    assert.ok([...storage.items].some(([key, item]) => key.endsWith("/open/s") && item.includes("Elsewhere")), "a page that goes away leaves its text for the next one");
    box.drop("s");
    open.restore();
    assert.ok([...storage.items.keys()].some((key) => key.endsWith("/open/s")), "an open page puts its text back at once");
  });

  test("that was let go does not come back from what a crashed page was composing", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const crashed = { now: () => clock.now(), schedule: () => () => undefined };
    const dead = new TextOutbox({ clock: crashed, storage, scope: "p/d", page: "dead" });
    dead.hold("s");
    dead.compose("s", "Older");
    const { box } = page(server, clock, storage, "new");
    box.type("s", "Newer");
    box.drop("s");
    await clock.advance(400_000);
    assert.deepEqual(box.waiting(), [], "the person let the line go, with the characters of every page");
    assert.equal(server.rows.get("s"), undefined);
  });

  test("that was let go leaves what an open page is composing in the line, also when that page crashes later", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    let alive = true;
    const mortal = { now: () => clock.now(), schedule: (run: () => void, ms: number) => clock.schedule(() => alive && run(), ms) };
    const open = new TextOutbox({ clock: mortal, storage, scope: "p/d", page: "open" });
    open.hold("s");
    open.compose("s", "Draft in B");
    const { box } = page(server, clock, storage, "new");
    box.type("s", "Newer");
    box.drop("s");
    const key = "parison.translation.composing/p/d/open/s";
    // The browser tells the open page that another one removed its item, with the host's prefix in front of the key.
    if (!storage.items.has(key) && open.owns(`host/${key}`)) {
      open.restore();
    }
    assert.ok(storage.items.get(key)?.includes("Draft in B"), "the open page puts its characters back");
    alive = false;
    await clock.advance(400_000);
    await settled();
    assert.equal(server.rows.get("s"), "Draft in B", "the characters of the page that crashed are taken over");
    assert.deepEqual(box.waiting(), []);
  });
});

describe("the server's text", () => {
  test("does not become an older one again through a late listing", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    const begun: ReadonlyMap<string, string>[] = [];
    for (const text of ["A", "AB", "ABC"]) {
      begun.push(new Map(server.rows));
      box.type("s", text);
      box.flush("s");
      await settled();
    }
    for (const listing of [begun[1], begun[2], undefined, begun[0], begun[2]]) {
      if (listing === undefined) see();
      else box.setRows(listing);
      assert.equal(box.view("s").text, "ABC");
    }
    server.rows.set("s", "Ben");
    see();
    assert.equal(box.view("s").text, "Ben", "another person's text appears at once");
    box.setRows(begun[2] ?? new Map());
    assert.equal(box.view("s").text, "Ben");
    server.rows.set("s", "AB");
    see();
    await clock.advance(31_000);
    assert.equal(box.view("s").text, "AB", "a text someone really took back appears after a while");
  });

  test("of a line that was not listed yet when the text landed is still the truth after a while", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    box.type("s", "A");
    box.flush("s");
    await settled();
    // The listing that has the new line comes only after the page stopped preferring its own text over late ones.
    await clock.advance(31_000);
    see();
    assert.equal(box.view("s").text, "A");
    server.rows.set("s", "");
    see();
    await clock.advance(31_000);
    assert.equal(box.view("s").text, "", "a colleague emptied the line, and the page shows it");
  });

  test("of a line whose row comes long after the text landed does not give way to a late listing at once", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    const late = new Map(server.rows);
    box.type("s", "A");
    box.flush("s");
    await settled();
    // Its table is hidden for a while, so the listings have no row for the line.
    await clock.advance(59_000);
    see();
    await clock.advance(1_500);
    box.setRows(late);
    assert.equal(box.view("s").text, "A", "a listing from before the text is late");
    see();
    await clock.advance(31_000);
    assert.equal(box.view("s").text, "A");
  });

  test("a late listing while a text is on its way hides nothing", async () => {
    const [server, clock] = [new Server(), new Clock()];
    const { box, see } = page(server, clock, new Memory());
    const empty = new Map(server.rows);
    box.type("s", "A");
    box.flush("s");
    await settled();
    see();
    box.type("s", "AB");
    box.flush("s");
    box.setRows(empty);
    await settled();
    assert.deepEqual(box.view("s"), { text: "AB", stage: "stored", other: null, refusal: null });
  });
});

describe("a text being composed", () => {
  test("is not sent and not replaced, and then meets the other person's text as a question", async () => {
    const [server, clock] = [new Server(), new Clock()];
    server.rows.set("s", "Old");
    const { box, see } = page(server, clock, new Memory());
    box.type("s", "Old ka");
    box.hold("s");
    await clock.advance(5_000);
    box.flush("s");
    await settled();
    assert.deepEqual(server.asked, []);
    box.release("s");
    await settled();
    assert.equal(server.rows.get("s"), "Old ka");
    box.hold("s");
    server.rows.set("s", "Ben");
    see();
    assert.equal(box.view("s").text, "Old ka");
    box.type("s", "Old kanji");
    box.release("s");
    box.flush("s");
    await settled();
    assert.equal(server.rows.get("s"), "Ben");
    assert.deepEqual(box.view("s"), { text: "Old kanji", stage: "asked", other: "Ben", refusal: null });
    box.decide("s", "theirs");
    box.hold("s");
    server.rows.set("s", "Ben 2");
    see();
    box.release("s");
    assert.equal(box.view("s").text, "Ben 2", "a composition that changed nothing shows what came meanwhile");
  });

  test("does not take over a closed page's text under the cursor", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const { box } = page(server, clock, storage, "b");
    box.hold("s");
    const closed = new TextOutbox({ clock, storage, scope: "p/d", page: "a" });
    closed.type("s", "Earlier");
    closed.close();
    await clock.advance(31_000);
    assert.deepEqual(box.waiting(), []);
    box.release("s");
    await clock.advance(31_000);
    assert.equal(server.rows.get("s"), "Earlier");
  });

  test("of a page with a newer format waits for that version, and only a broken one goes", async () => {
    const [server, clock, storage] = [new Server(), new Clock(), new Memory()];
    const at = "parison.translation.composing/p/d";
    storage.items.set(`${at}/old1/s`, '{"v":2,"words":["Hello"]}');
    storage.items.set(`${at}/old2/s`, "no json");
    page(server, clock, storage);
    await clock.advance(400_000);
    assert.deepEqual([...storage.items].filter(([key]) => key.startsWith(at)).map(([key]) => key), [`${at}/old1/s`]);
  });
});
