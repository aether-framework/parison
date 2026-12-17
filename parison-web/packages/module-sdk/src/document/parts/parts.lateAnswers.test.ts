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
 * Tests of answers that arrive late: a read, or the answer of a save, that says less than what the store holds by then,
 * and a second tab of one person that had not seen what the first one wrote.
 *
 * A part has one text as a whole, as a map's chunk keeps its cells in one, and a second field somebody else changes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge } from "../../contracts/host.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { REQUEST_TIMEOUT_MS } from "../store/bounded.ts";
import { PART_TAB_HEARTBEAT_MS, partBackupKey, PartsStore } from "./parts.ts";

/** A part: one text that changes as a whole, and a list. */
interface Part {
  readonly label: string;
  readonly values: readonly number[];
}

/** A store of such parts. */
type Store = PartsStore<{ readonly title: string }, Part>;

/** The part every test is about. */
const KEY = "cells/0";

/** The part as it is at the start. */
const START: Part = { label: "v0", values: [0] };

/**
 * Makes a part with a text of its own.
 *
 * @param label - the text
 * @returns the part
 */
function labeled(label: string): Part {
  return { label, values: [0] };
}

/** Something a request waits for. */
interface Gate {
  /** Settles once the gate is open. */
  readonly wait: Promise<void>;
  /** Opens the gate. */
  readonly go: () => void;
}

/**
 * Makes a gate that is shut.
 *
 * @returns the gate
 */
function gate(): Gate {
  let go: () => void = () => undefined;
  const wait = new Promise<void>((resolve) => {
    go = resolve;
  });
  return { wait, go };
}

/** What the next requests of Ada's page wait for, each taken by the one request it holds up. */
interface Held {
  /** Holds a save up before it reaches the server. */
  save?: Gate | undefined;
  /** Holds the answer of a save up after the server stored it. */
  saveAnswer?: Gate | undefined;
  /** Holds the answer of a read up after the server read. */
  readAnswer?: Gate | undefined;
}

/** A document on a server, Ada who has it open, and Ben. */
interface Scene {
  /** Ada's page. */
  readonly bridge: HostBridge;
  /** Ada's store. */
  readonly store: Store;
  /** What her next requests wait for. */
  readonly held: Held;
  /** Makes another tab of hers, whose requests are never held up. */
  readonly tab: () => Store;
  /** Lets time pass, and everything that is due happen. */
  readonly tick: (ms?: number) => Promise<void>;
  /** Returns the text the server holds, `undefined` without the part. */
  readonly stored: () => string | undefined;
  /** Saves the part as Ben, over what the server holds; `null` removes it. */
  readonly ben: (content: Part | null) => Promise<void>;
  /** Returns the instant of the page's clock. */
  readonly now: () => number;
}

/**
 * Opens the document in Ada's page.
 *
 * @returns the scene
 */
async function setUp(): Promise<Scene> {
  const host = createFakeHost();
  const real = fakeHostBridge(host);
  host.server.add({ id: "board", module: "acme.board", type: "board", content: { head: { title: "Board" }, parts: { [KEY]: START } }, parted: true, version: 3 });
  const held: Held = {};
  const bridge: HostBridge = {
    ...real,
    savePartChanges: async (...request) => {
      const { save, saveAnswer } = held;
      held.save = undefined;
      held.saveAnswer = undefined;
      await save?.wait;
      const result = await real.savePartChanges(...request);
      await saveAnswer?.wait;
      return result;
    },
    readParts: async (...request) => {
      const { readAnswer } = held;
      held.readAnswer = undefined;
      const result = await real.readParts(...request);
      await readAnswer?.wait;
      return result;
    },
  };
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 8; round++) {
      await host.clock.advance(0);
    }
  };
  const tick = async (ms = 0): Promise<void> => {
    await settle();
    await host.clock.advance(ms);
    await settle();
  };
  const tab = (): Store => new PartsStore(real, FAKE_PROJECT_ID, "board");
  const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
  await tick();
  store.want(Symbol("view"), [KEY]);
  await tick(100);
  const stored = (): string | undefined => (host.server.get("board")?.content as { readonly parts: Readonly<Record<string, Part>> }).parts[KEY]?.label;
  const ben = async (content: Part | null): Promise<void> => {
    const read = await real.readPartIndex(FAKE_PROJECT_ID, "board");
    assert.ok(read.kind === "index");
    const baseRevision = read.index.parts.find((part) => part.key === KEY)?.revision ?? 0;
    const result = await real.savePartChanges(FAKE_PROJECT_ID, "board", { dataVersion: 1, parts: [{ key: KEY, content, baseRevision }] });
    assert.equal(result.kind, "saved", JSON.stringify(result));
  };
  return { bridge, store, held, tab, tick, stored, ben, now: () => host.clock.now() };
}

/** The print of a place that holds nothing, as the tabs share it. */
const GONE_PRINT = "0:811c9dc5";

/**
 * Shares a word of the person's other tab that removed the whole part and was saved.
 *
 * @param bridge - Ada's page
 * @param at - when she removed it
 */
function removedElsewhere(bridge: HostBridge, at: number): void {
  const storage = bridge.storage();
  assert.ok(storage !== null);
  const savedKey = `parison.parts.saved.v2:${bridge.currentUser().username}:board`;
  const saved = JSON.parse(storage.getItem(savedKey) ?? "[]") as unknown[];
  saved.push({ key: KEY, path: [], at, print: GONE_PRINT, over: "1:deadbeef" });
  storage.setItem(savedKey, JSON.stringify(saved));
}

/**
 * Returns the text a store shows.
 *
 * @param store - the store
 * @returns the text, `undefined` without the part
 */
function shown(store: Store): string | undefined {
  return store.getSnapshot().parts.get(KEY)?.label;
}

/**
 * Returns the texts some stores list as set aside.
 *
 * @param stores - the stores
 * @returns the texts
 */
function listed(stores: readonly Store[]): (string | undefined)[] {
  return stores.flatMap((store) => store.getSnapshot().conflicts.map((conflict) => (conflict.discarded as Part | undefined)?.label));
}

describe("a read that is answered after a later save was stored", () => {
  test("what a returned store saved stays in view", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    store.editPart(KEY, () => labeled("ada"));
    const save = gate();
    held.save = save;
    const closing = store.close();
    await tick();
    await ben({ label: "v0", values: [7] });
    const read = gate();
    held.readAnswer = read;
    const back = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    assert.equal(back, store);
    await tick();
    save.go();
    await tick(5000);
    assert.equal(stored(), "ada");
    read.go();
    await tick(100);
    assert.equal(shown(back), "ada", "what she sees is what is stored");
    await closing;
  });

  test("an edit made after the second return is saved", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    store.editPart(KEY, () => labeled("ada"));
    const save = gate();
    held.save = save;
    void store.close();
    await tick();
    await ben({ label: "v0", values: [7] });
    const read = gate();
    held.readAnswer = read;
    const one = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    await tick();
    void one.close();
    await tick();
    const two = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    await tick(50);
    assert.equal(two, one);
    save.go();
    await tick(5000);
    assert.equal(stored(), "ada");
    assert.equal(two.editPart(KEY, (part) => ({ ...(part as Part), label: "v0" })), true, "she can edit");
    read.go();
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "v0", "her last word is stored");
  });
});

describe("a removal that is answered late", () => {
  test("a part another person made again and removed again stays removed", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    store.editPart(KEY, () => undefined);
    const answer = gate();
    held.saveAnswer = answer;
    void store.close();
    await tick(50);
    assert.equal(stored(), undefined);
    await ben({ label: "ben", values: [1] });
    const back = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    await tick(50);
    await ben(null);
    answer.go();
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), undefined, "Ben's removal stands");
    void back.refresh();
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(shown(back), undefined);
  });
});

describe("two tabs of one person change one text as a whole, the second without having seen the first", () => {
  test("the stroke that does not stand is listed when the first tab's save hangs", async () => {
    const { store: first, held, tab, tick } = await setUp();
    const second = tab();
    await tick();
    await second.setReading(true);
    second.want(Symbol("view"), [KEY]);
    await tick(100);
    const save = gate();
    held.save = save;
    first.editPart(KEY, () => labeled("1....."));
    await tick(2000);
    void first.setReading(true);
    void second.setReading(false);
    await tick(300);
    assert.equal(second.editPart(KEY, () => labeled(".....2")), true);
    await tick(8000);
    save.go();
    await tick(120_000);
    assert.ok(listed([first, second]).includes("1....."), "the first tab's stroke is gone and nowhere listed");
  });
});

describe("a tab whose save hangs takes over what a second tab wrote without having seen it", () => {
  const FIRST = labeled("first".padEnd(32, "0"));
  const SECOND = labeled("second".padEnd(32, "0"));

  /**
   * Paints in the first tab while its save hangs, changes the part in the second, and works in the first again.
   *
   * @param scene - the scene
   * @param change - what the second tab makes of the part
   */
  async function across({ store, held, tab, tick }: Scene, change: () => Part | undefined): Promise<void> {
    const second = tab();
    await second.started;
    await second.setReading(true);
    second.want(Symbol("second"), [KEY]);
    await tick();
    const hanging = gate();
    held.save = hanging;
    assert.equal(store.editPart(KEY, () => FIRST), true);
    await tick(2000);
    const reading = store.setReading(true);
    await tick();
    await second.setReading(false);
    assert.equal(second.getSnapshot().parts.get(KEY)?.label, START.label, "the second tab has not seen the stroke");
    assert.equal(second.editPart(KEY, change), true);
    const returned = store.setReading(false);
    await second.setReading(true);
    hanging.go();
    await tick(60_000);
    await Promise.all([reading, returned]);
  }

  test("the first stroke is listed, and kept it comes back", async () => {
    const scene = await setUp();
    await across(scene, () => SECOND);
    assert.equal(scene.stored(), SECOND.label);
    const listed = scene.store.getSnapshot().conflicts;
    assert.deepEqual(listed.map(({ kind, discarded }) => [kind, (discarded as Part).label]), [["edited-both", FIRST.label]]);
    assert.equal(scene.store.keepMine(listed[0]?.id ?? ""), true);
    await scene.tick(60_000);
    assert.equal(scene.stored(), FIRST.label);
  });

  test("the first stroke is listed when the second tab removed the part", async () => {
    const scene = await setUp();
    await across(scene, () => undefined);
    assert.equal(scene.stored(), undefined);
    assert.deepEqual(scene.store.getSnapshot().conflicts.map(({ kind, discarded }) => [kind, (discarded as Part).label]), [["removed-by-me", FIRST.label]]);
  });

  test("nothing is listed when both tabs painted the same", async () => {
    const scene = await setUp();
    await across(scene, () => FIRST);
    assert.equal(scene.stored(), FIRST.label);
    assert.deepEqual(scene.store.getSnapshot().conflicts, []);
  });
});

describe("a value taken back while the save of it is not answered yet", () => {
  for (const { name, content, kind } of [
    { name: "writes there", content: labeled("ben"), kind: "edited-both" },
    { name: "removes the part", content: null, kind: "removed-by-them" },
  ] as const) {
    test(`is listed when somebody ${name} meanwhile`, async () => {
      const { store, held, tick, stored, ben } = await setUp();
      held.saveAnswer = gate();
      store.editPart(KEY, () => labeled("ada"));
      await tick(DOCUMENT_TIMING.quietMs);
      assert.equal(stored(), "ada");
      store.editPart(KEY, () => labeled("v0"));
      await ben(content);
      void store.refresh();
      await tick(100);
      assert.equal(shown(store), content?.label, "Ben's word stands");
      assert.deepEqual(store.getSnapshot().conflicts.map((conflict) => [conflict.kind, (conflict.discarded as Part).label]), [[kind, "v0"]]);
    });
  }
});

describe("a version held of a part that is gone by now", () => {
  test("comes back whole when the person keeps it", async () => {
    const { store, tick, stored, ben } = await setUp();
    await ben(labeled("ben"));
    store.editPart(KEY, () => labeled("ada"));
    await tick(DOCUMENT_TIMING.retryMaxMs);
    const [conflict] = store.getSnapshot().conflicts;
    assert.equal(conflict?.kind, "edited-both");
    await ben(null);
    void store.refresh();
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(shown(store), undefined);
    assert.equal(store.keepMine(conflict.id), true);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "ada");
  });
});

describe("a new part that gives way to a later removal of one of its places, saved in another tab", () => {
  test("is listed as the place, and keeping it does not take back what the person wrote after", async () => {
    const host = createFakeHost();
    const real = fakeHostBridge(host);
    host.server.add({ id: "board", module: "acme.board", type: "board", content: { head: { title: "Board" }, parts: { other: { label: "o" } } }, parted: true, version: 3 });
    let offline = false;
    const bridge: HostBridge = {
      ...real,
      savePartChanges: async (...request) => (offline ? ({ kind: "problem", problem: "network", status: 0, message: "offline" } as never) : real.savePartChanges(...request)),
    };
    const tick = async (ms = 0): Promise<void> => {
      for (let round = 0; round < 8; round++) {
        await host.clock.advance(0);
      }
      await host.clock.advance(ms);
      for (let round = 0; round < 8; round++) {
        await host.clock.advance(0);
      }
    };
    const stored = (): Record<string, unknown> | undefined => (host.server.get("board")?.content as { parts: Record<string, Record<string, unknown>> }).parts[KEY];
    const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as PartsStore<unknown, Record<string, unknown>>;
    await tick();
    store.want(Symbol("view"), [KEY]);
    await tick(100);
    offline = true;
    assert.equal(store.editPart(KEY, () => ({ label: "x", note: "n" })), true);
    await tick(1000);
    assert.equal(stored(), undefined, "the save of the new part failed");
    // The person's other tab removed the note later, without having seen it, and saved that: the tabs share the word.
    const storage = real.storage();
    assert.ok(storage !== null);
    const savedKey = `parison.parts.saved.v2:${real.currentUser().username}:board`;
    const saved = JSON.parse(storage.getItem(savedKey) ?? "[]") as unknown[];
    saved.push({ key: KEY, path: ["note"], at: 9e15, print: "0:811c9dc5", over: "1:deadbeef" });
    storage.setItem(savedKey, JSON.stringify(saved));
    offline = false;
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.deepEqual(stored(), { label: "x" }, "the later removal stands");
    assert.deepEqual(
      store.getSnapshot().conflicts.map((conflict) => [conflict.kind, conflict.paths]),
      [["edited-both", [["note"]]]],
      "the part still exists, so only the note is listed",
    );
    assert.equal(store.editPart(KEY, (part) => ({ ...part, label: "y" })), true);
    await tick(2000);
    assert.deepEqual(stored(), { label: "y" });
    const [conflict] = store.getSnapshot().conflicts;
    assert.ok(conflict !== undefined);
    assert.equal(store.keepMine(conflict.id), true);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.deepEqual(stored(), { label: "y", note: "n" }, "the note comes back and the later label stays");
  });
});

describe("a save that makes a part and arrives after the person removed the part in another tab", () => {
  /**
   * Makes the part in Ada's page while its save hangs, and removes it in her other tab meanwhile.
   *
   * @param scene - the scene
   * @param later - what Ada changes in the page after the removal, before the save arrives
   */
  async function lateMade({ bridge, store, held, tick, stored, ben, now }: Scene, later?: (part: Part) => Part): Promise<void> {
    await ben(null);
    void store.refresh();
    await tick(100);
    assert.equal(shown(store), undefined);
    const save = gate();
    held.save = save;
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    removedElsewhere(bridge, now());
    await tick(100);
    if (later !== undefined) {
      assert.equal(store.editPart(KEY, (part) => later(part as Part)), true);
    }
    save.go();
    await tick(100);
    assert.notEqual(stored(), undefined, "the late save made the part again");
    await tick(DOCUMENT_TIMING.retryMaxMs);
  }

  test("is taken back: the later removal stands, and what the page held is listed", async () => {
    const scene = await setUp();
    await lateMade(scene);
    assert.equal(scene.stored(), undefined, "the removal is the person's last word");
    assert.equal(shown(scene.store), undefined);
    assert.deepEqual(scene.store.getSnapshot().conflicts.map(({ kind, discarded }) => [kind, (discarded as Part | undefined)?.label]), [["removed-by-them", "ada"]]);
  });

  test("stays when the page changed it after the removal, and the removal is listed to take back", async () => {
    const scene = await setUp();
    await lateMade(scene, (part) => ({ ...part, values: [5] }));
    assert.deepEqual(scene.store.getSnapshot().parts.get(KEY), { label: "ada", values: [5] }, "the later change stays");
    const listed = scene.store.getSnapshot().conflicts;
    assert.deepEqual(listed.map(({ kind, discarded }) => [kind, discarded]), [["removed-by-me", undefined]]);
    assert.equal(scene.store.keepMine(listed[0]?.id ?? ""), true);
    await scene.tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(scene.stored(), undefined, "kept, the removal stands");
  });
});

describe("a backup of a removal whose own earlier save made the part again after the person removed it elsewhere", () => {
  test("is taken over as the removal", async () => {
    const { bridge, store, tick, stored, ben, now } = await setUp();
    await ben(null);
    void store.refresh();
    await tick(100);
    assert.equal(shown(store), undefined);
    const removedHere = now() - 3000;
    // The gone tab removed the part, the other tab made it again and removed it later; the gone tab's earlier save,
    // held by the network, made the part once more when the tab ended, and the tab got the answer.
    removedElsewhere(bridge, now() - 2000);
    await ben(labeled("ada"));
    const read = await bridge.readPartIndex(FAKE_PROJECT_ID, "board");
    assert.ok(read.kind === "index");
    const revision = read.index.parts.find((part) => part.key === KEY)?.revision ?? 0;
    const storage = bridge.storage();
    assert.ok(storage !== null);
    const backup = {
      base: labeled("ada"),
      baseRevision: revision,
      writes: [{ path: [], at: removedHere, print: GONE_PRINT, over: "1:deadbeef", from: removedHere }],
      dataVersion: 1,
      at: new Date(now() - 1000).toISOString(),
    };
    storage.setItem(partBackupKey(bridge.currentUser().username, "board", "gonetab", KEY), JSON.stringify(backup));
    await tick(PART_TAB_HEARTBEAT_MS);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), undefined, "the person's last word is the removal");
    assert.equal(shown(store), undefined);
  });
});

/**
 * Returns the print of a value as the tabs share it.
 *
 * @param value - the value, `undefined` for nothing
 * @returns the print
 */
function printOf(value: unknown): string {
  const text = value === undefined ? "" : JSON.stringify(value);
  let hash = 0x811c9dc5;
  for (let index = 0; index < text.length; index++) {
    hash = Math.imul(hash ^ text.charCodeAt(index), 0x01000193);
  }
  return `${String(text.length)}:${(hash >>> 0).toString(16)}`;
}

describe("a backup that wrote a text the page wrote again later and saved, before a colleague changed it", () => {
  // A long text is told by its print alone, a short one by its value.
  for (const [length, one, colleague] of [
    ["short", "one", "ben"],
    ["long", "one-one-one-one-one-one-one-one", "ben-ben-ben-ben-ben-ben-ben-ben"],
  ] as const) {
    for (const onNewerBase of [false, true]) {
      test(`keeps the colleague's newer text and lists nothing, a ${length} text, the backup ${onNewerBase ? "on the colleague's version" : "on the old version"}`, async () => {
        const { bridge, store, tick, stored, ben, now } = await setUp();
        const first = await bridge.readPartIndex(FAKE_PROJECT_ID, "board");
        assert.ok(first.kind === "index");
        const oldRevision = first.index.parts.find((part) => part.key === KEY)?.revision ?? 0;
        await tick(10000);
        // The gone tab wrote the text first; this page wrote it again later and saved it; Ben wrote his after both.
        const goneWrote = now() - 5000;
        store.editPart(KEY, (part) => ({ ...(part as Part), label: one }));
        await tick(DOCUMENT_TIMING.quietMs + 100);
        assert.equal(stored(), one);
        await tick(1000);
        await ben(labeled(colleague));
        void store.refresh();
        await tick(100);
        assert.equal(shown(store), colleague);
        const read = await bridge.readPartIndex(FAKE_PROJECT_ID, "board");
        assert.ok(read.kind === "index");
        const revision = read.index.parts.find((part) => part.key === KEY)?.revision ?? 0;
        const storage = bridge.storage();
        assert.ok(storage !== null);
        const backup = {
          base: onNewerBase ? labeled(colleague) : START,
          baseRevision: onNewerBase ? revision : oldRevision,
          mine: labeled(one),
          writes: [{ path: ["label"], at: goneWrote, print: printOf(one), over: printOf("v0"), from: goneWrote }],
          dataVersion: 1,
          at: new Date(now() - 1000).toISOString(),
        };
        storage.setItem(partBackupKey(bridge.currentUser().username, "board", "gonetab", KEY), JSON.stringify(backup));
        await tick(PART_TAB_HEARTBEAT_MS);
        await tick(DOCUMENT_TIMING.retryMaxMs);
        assert.equal(stored(), colleague, "the colleague's later text stays");
        assert.equal(shown(store), colleague);
        assert.deepEqual(listed([store]), [], "the backup's text is older than the page's own later word: nothing to list");
      });
    }
  }
});

/**
 * Runs a test with the first random ids of stores given, so that the order of their ids is known.
 *
 * @param ids - the next ids, sixteen hex digits each, used in turn before random ones
 * @param run - the test
 * @returns a promise that settles when the test is done
 */
async function withIds(ids: readonly string[], run: () => Promise<void>): Promise<void> {
  const real = crypto.getRandomValues.bind(crypto);
  const next = [...ids];
  const given = <T extends ArrayBufferView | null>(array: T): T => {
    const bytes = array as unknown as Uint8Array<ArrayBuffer>;
    const id = bytes.length === 8 ? next.shift() : undefined;
    if (id === undefined) {
      real(bytes);
      return array;
    }
    for (let index = 0; index < 8; index++) {
      bytes[index] = Number.parseInt(id.slice(index * 2, index * 2 + 2), 16);
    }
    return array;
  };
  Object.defineProperty(crypto, "getRandomValues", { value: given, configurable: true, writable: true });
  try {
    await run();
  } finally {
    Object.defineProperty(crypto, "getRandomValues", { value: real, configurable: true, writable: true });
  }
}

describe("a reading tab that removed a part and then wrote into it again, both handed to the writing tab", () => {
  // The ids of Ada's page, the reading tab, and the reading tab after each hand-over: the backup of the removal and
  // the backup of the later write sort either way.
  for (const [order, ids] of [
    ["the removal's backup sorts first", ["1000000000000000", "2000000000000000", "3000000000000000", "4000000000000000"]],
    ["the later write's backup sorts first", ["1000000000000000", "3000000000000000", "2000000000000000", "4000000000000000"]],
  ] as const) {
    test(`keeps the later write and lists nothing when ${order}`, () =>
      withIds(ids, async () => {
        const { store, held, tab, tick, stored, ben } = await setUp();
        await ben(null);
        void store.refresh();
        await tick(100);
        const answer = gate();
        held.saveAnswer = answer;
        store.editPart(KEY, () => labeled("ada"));
        await tick(DOCUMENT_TIMING.quietMs + 100);
        assert.equal(stored(), "ada");
        const reading = tab();
        reading.want(Symbol("view"), [KEY]);
        await tick(100);
        assert.equal(reading.editPart(KEY, () => undefined as unknown as Part), true);
        await tick(DOCUMENT_TIMING.quietMs + 100);
        await tick(1000);
        assert.equal(reading.editPart(KEY, () => labeled("again")), true);
        await tick(DOCUMENT_TIMING.quietMs + 100);
        answer.go();
        await tick(100);
        await tick(DOCUMENT_TIMING.retryMaxMs);
        await tick(DOCUMENT_TIMING.retryMaxMs);
        assert.equal(stored(), "again", "the person's last word stands");
        assert.equal(shown(store), "again");
        assert.deepEqual(store.getSnapshot().conflicts.map((conflict) => conflict.kind), [], "the takeover takes the backups in the order the person wrote them");
      }));
  }
});

describe("a save of a change that arrives after the person removed the part in another tab, without having seen the change", () => {
  test("gives way to the removal and lists the change", async () => {
    const { bridge, store, held, tick, stored, ben, now } = await setUp();
    const save = gate();
    held.save = save;
    assert.equal(store.editPart(KEY, (part) => ({ ...(part as Part), label: "ada" })), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    // The other tab showed the part without the change, and the person removed it there; that removal was saved.
    await ben(null);
    removedElsewhere(bridge, now());
    await tick(100);
    save.go();
    await tick(100);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), undefined, "the removal is the person's last word");
    assert.equal(shown(store), undefined);
    assert.deepEqual(listed([store]), ["ada"], "the change the removal never saw is listed");
    const [conflict] = store.getSnapshot().conflicts;
    assert.equal(conflict?.kind, "removed-by-them");
    assert.equal(store.keepMine(conflict?.id ?? ""), true);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "ada", "kept, the change comes back");
  });
});

describe("a save that hangs while its tab removes the part, and another tab takes over and makes the part again", () => {
  test("the text the made part no longer holds is listed, and kept it goes", async () => {
    const { store, held, tab, tick, stored } = await setUp();
    const second = tab();
    await second.started;
    await second.setReading(true);
    second.want(Symbol("second"), [KEY]);
    await tick();
    const hanging = gate();
    held.save = hanging;
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    // Written again while the save hangs: the tab's write at the place is no longer the one the save carries.
    assert.equal(store.editPart(KEY, () => labeled("ada again")), true);
    await tick(1000);
    assert.equal(store.editPart(KEY, () => undefined as unknown as Part), true);
    await tick(1000);
    void store.setReading(true);
    await tick();
    await second.setReading(false);
    assert.equal(second.getSnapshot().parts.get(KEY)?.label, START.label, "the second tab has not seen the text");
    // The second tab removes the part as well and makes it again, with the old text and a new value: that text is the
    // person's last word.
    assert.equal(second.editPart(KEY, () => undefined as unknown as Part), true);
    await tick(DOCUMENT_TIMING.quietMs / 2);
    assert.equal(second.editPart(KEY, () => ({ label: START.label, values: [1] })), true);
    hanging.go();
    await tick(DOCUMENT_TIMING.retryMaxMs);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.deepEqual(listed([second]), [START.label], "the text written over the late one is listed");
    const [conflict] = second.getSnapshot().conflicts;
    assert.deepEqual(store.getSnapshot().conflicts.map((each) => each.id), [conflict?.id], "the first tab shows the same version, not one of its own");
    assert.equal(second.keepMine(conflict?.id ?? ""), true);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), START.label, "kept, the person's last word stands");
  });
});

describe("a save that makes a part, held up while a colleague makes it too, then stored after the colleague removed it", () => {
  test("shows what it stored and saves nothing of the colleague's as the person's", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    await ben(null);
    void store.refresh();
    await tick(100);
    const save = gate();
    held.save = save;
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    await ben(labeled("ben"));
    // The person leaves and comes back while the save is under way: the store reads Ben's part and lists hers.
    void store.close();
    await tick();
    const again = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    assert.equal(again, store, "the person goes on in the store they left");
    await tick(100);
    assert.equal(shown(again), "ben");
    assert.deepEqual(listed([again]), ["ada"]);
    await ben(null);
    save.go();
    await tick(100);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "ada", "her late save made the part again where Ben had removed his");
    assert.equal(shown(again), "ada");
    assert.notEqual(again.getSnapshot().status, "pending", "Ben's text, which the store only showed, is no change of hers");
  });
});

describe("a colleague's value that has the text of a word the person saved before the colleague wrote over it", () => {
  test("is the colleague's: nothing the person typed back to what they saw is listed over it", async () => {
    const { store, tick, stored, ben } = await setUp();
    assert.equal(store.editPart(KEY, (part) => ({ ...(part as Part), label: "red" })), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    assert.equal(stored(), "red");
    await tick(1000);
    await ben(labeled("blue"));
    void store.refresh();
    await tick(100);
    assert.equal(shown(store), "blue");
    await tick(1000);
    // Typed and typed back: the place holds what the person saw, and the tab has nothing to save.
    assert.equal(store.editPart(KEY, (part) => ({ ...(part as Part), label: "green" })), true);
    assert.equal(store.editPart(KEY, (part) => ({ ...(part as Part), label: "blue" })), true);
    await tick(10);
    await ben(labeled("red"));
    void store.refresh();
    await tick(100);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "red");
    assert.equal(shown(store), "red");
    assert.deepEqual(listed([store]), [], "the person's old red was written over before; Ben's red is his own word");
  });
});

describe("a tab that made a part a colleague removed takes over the backup of a removal whose save is not answered", () => {
  test("the part stays as the person made it, without what the removal took away", async () => {
    const { bridge, store, held, tick, stored, ben, now } = await setUp();
    // A second tab of the page, whose saves hang as well.
    const second = new PartsStore(bridge, FAKE_PROJECT_ID, "board") as Store;
    await second.started;
    await second.setReading(true);
    second.want(Symbol("second"), [KEY]);
    await tick();
    held.save = gate();
    assert.equal(store.editPart(KEY, () => undefined as unknown as Part), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    const sentAt = now();
    await ben(null);
    // The page is left while the save hangs; the second tab writes meanwhile and reads Ben's removal.
    const closed = store.close();
    await tick();
    await second.setReading(false);
    await tick(100);
    assert.equal(shown(second), undefined, "the second tab read Ben's removal");
    // Made again without the list the removed part held, and its save hangs: nothing of the old part is the person's.
    const made = { label: "ada" } as unknown as Part;
    const making = gate();
    held.save = making;
    await tick(sentAt + REQUEST_TIMEOUT_MS - 300 - now());
    assert.equal(second.editPart(KEY, () => made), true);
    // The left page gives up waiting for the answer and leaves its backup to the second tab.
    await tick(400);
    await closed;
    await tick(PART_TAB_HEARTBEAT_MS);
    making.go();
    await tick(DOCUMENT_TIMING.retryMaxMs);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "ada");
    assert.deepEqual(second.getSnapshot().parts.get(KEY), made, "the removed part's list does not come back");
  });
});

describe("a save that makes a part, held up while a colleague makes it and removes it again, both read by the page", () => {
  test("shows what it stored and saves no removal of the colleague's as the person's", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    await ben(null);
    void store.refresh();
    await tick(100);
    const save = gate();
    held.save = save;
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    await ben(labeled("ben"));
    void store.close();
    await tick();
    const again = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    assert.equal(again, store, "the person goes on in the store they left");
    await tick(100);
    assert.equal(shown(again), "ben");
    // Ben removes his part, and the page reads that before its save goes: it is back at no part, as when it sent.
    await ben(null);
    void again.refresh();
    await tick(100);
    assert.equal(shown(again), undefined);
    let saves = 0;
    const counted = bridge.savePartChanges;
    bridge.savePartChanges = async (...request) => {
      saves++;
      return counted(...request);
    };
    save.go();
    await tick(100);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "ada", "her late save made the part again where Ben had removed his");
    assert.equal(shown(again), "ada");
    assert.equal(saves, 0, "Ben's removal, which the page only read, is no change of hers");
    assert.deepEqual(listed([again]), [], "what was listed as hers is stored, nothing is left to take back");
  });
});

describe("a save that makes a part, held up while the person removes a colleague's part and the colleague removes it too", () => {
  test("the person's removal stands", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    await ben(null);
    void store.refresh();
    await tick(100);
    const save = gate();
    held.save = save;
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    await ben(labeled("ben"));
    const back = async (): Promise<Store> => {
      void store.close();
      await tick();
      const again = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
      assert.equal(again, store, "the person goes on in the store they left");
      await tick(100);
      return again;
    };
    const again = await back();
    assert.equal(shown(again), "ben");
    // The person removes the part as it shows now, after her save was sent; Ben removes it as well, and she reads that.
    assert.equal(again.editPart(KEY, () => undefined as unknown as Part), true);
    await ben(null);
    await back();
    save.go();
    await tick(100);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), undefined, "her removal came after her late save");
    assert.equal(shown(again), undefined);
  });
});

describe("a save that makes a part, held up while a nested edit is set aside by a colleague's make and the colleague removes it", () => {
  test("stores the made part and saves no removal as the person's, listing the set aside edit", async () => {
    const { bridge, store, held, tick, stored, ben } = await setUp();
    await ben(null);
    void store.refresh();
    await tick(100);
    const save = gate();
    held.save = save;
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(DOCUMENT_TIMING.quietMs + 100);
    let saves = 0;
    const counted = bridge.savePartChanges;
    bridge.savePartChanges = async (...request) => {
      saves++;
      return counted(...request);
    };
    assert.equal(store.editPart(KEY, (part) => ({ ...(part as Part), label: "ada2" })), true);
    await tick(50);
    await ben(labeled("ben"));
    void store.close();
    await tick();
    const again = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as Store;
    await tick(100);
    assert.equal(shown(again), "ben");
    await ben(null);
    void again.refresh();
    await tick(100);
    save.go();
    await tick(100);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    await tick(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(stored(), "ada", "her late save made the part where Ben had removed his");
    assert.equal(shown(again), "ada");
    assert.equal(saves, 0, "Ben's removal, which the page only read, is no change of hers");
    assert.deepEqual(listed([again]), ["ada2"], "her later word stays listed so it can be recovered");
  });
});
