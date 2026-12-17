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
 * Tests of a server restored from an older backup while somebody has the document open, or unsaved work of it in the
 * browser: the document's versions go back, and what the store knows is newer than everything the server says.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge } from "../../contracts/host.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { PartsStore } from "./parts.ts";

/** A part: one text that changes as a whole, and a list. */
interface Part {
  readonly label: string;
  readonly values: readonly number[];
}

/** The head of the document. */
interface Head {
  readonly title: string;
}

/** A store of such a document. */
type Store = PartsStore<Head, Part>;

/** The part every test is about. */
const KEY = "cells/0";

/** The version the document has before the restore. */
const BEFORE = 10;

/** The version the backup of the server holds. */
const RESTORED = 3;

/** Long enough for every save that is due and every pause after a failed one. */
const LONG_MS = 10 * DOCUMENT_TIMING.retryMaxMs;

/**
 * Makes a part with a text of its own.
 *
 * @param label - the text
 * @returns the part
 */
function labeled(label: string): Part {
  return { label, values: [0] };
}

/** A document on a server that can be restored, and Ada's and Ben's access to it. */
interface Scene {
  /** Puts the document back to a version, with a text in the part or, with `null`, without the part. */
  readonly restore: (version: number, label: string | null) => void;
  /** Opens the document in a new tab of Ada's. */
  readonly open: () => Promise<Store>;
  /** Ends a tab as a crash of the browser does: its backups stay, and nothing more is sent. */
  readonly crash: (store: Store) => void;
  /** Lets time pass, and everything that is due happen. */
  readonly tick: (ms?: number) => Promise<void>;
  /** Returns the part the server holds, `undefined` without it. */
  readonly stored: () => Part | undefined;
  /** Returns the title the server holds. */
  readonly title: () => string;
  /** Saves the part as Ben, over what the server holds. */
  readonly ben: (content: Part) => Promise<void>;
  /** What happens once after the server refused a save and before the store reads again. */
  readonly refused: { next?: (() => Promise<void>) | undefined };
  /** What the answers of the next reads of parts wait for, after the server read. */
  readonly reads: Promise<void>[];
}

/**
 * Puts a document on a server.
 *
 * @returns the scene
 */
function setUp(): Scene {
  const host = createFakeHost();
  const real = fakeHostBridge(host);
  const refused: Scene["refused"] = {};
  const reads: Promise<void>[] = [];
  const bridge: HostBridge = {
    ...real,
    savePartChanges: async (...request) => {
      const result = await real.savePartChanges(...request);
      if (result.kind === "problem" && result.problem === "version-conflict") {
        const { next } = refused;
        refused.next = undefined;
        await next?.();
      }
      return result;
    },
    readParts: async (...request) => {
      const wait = reads.shift();
      const result = await real.readParts(...request);
      await wait;
      return result;
    },
  };
  const restore = (version: number, label: string | null): void => {
    (host.server as unknown as { readonly documents: Map<string, unknown> }).documents.delete("board");
    const parts = label === null ? {} : { [KEY]: labeled(label) };
    host.server.add({ id: "board", module: "acme.board", type: "board", content: { head: { title: "Board" }, parts }, parted: true, version });
  };
  restore(BEFORE, "v0");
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
  const open = async (): Promise<Store> => {
    const store = new PartsStore(bridge, FAKE_PROJECT_ID, "board") as Store;
    await tick();
    store.want(Symbol("view"), [KEY]);
    await tick(100);
    return store;
  };
  const crash = (store: Store): void => {
    const page = store as unknown as Record<"writeBackups" | "cancelSave" | "cancelBackup" | "cancelHeartbeat" | "releaseTab", (() => void) | null> & { closed: boolean };
    page.writeBackups?.();
    page.closed = true;
    page.cancelSave?.();
    page.cancelBackup?.();
    page.cancelHeartbeat?.();
    page.releaseTab?.();
  };
  const content = (): { readonly head: Head; readonly parts: Readonly<Record<string, Part>> } => host.server.get("board")?.content as never;
  const ben = async (part: Part): Promise<void> => {
    const read = await real.readPartIndex(FAKE_PROJECT_ID, "board");
    assert.ok(read.kind === "index");
    const baseRevision = read.index.parts.find(({ key }) => key === KEY)?.revision ?? 0;
    const result = await real.savePartChanges(FAKE_PROJECT_ID, "board", { dataVersion: 1, parts: [{ key: KEY, content: part, baseRevision }] });
    assert.equal(result.kind, "saved", JSON.stringify(result));
  };
  return { restore, open, crash, tick, stored: () => content().parts[KEY], title: () => content().head.title, ben, refused, reads };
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
 * Returns the texts a store lists as set aside.
 *
 * @param store - the store
 * @returns the texts
 */
function listed(store: Store): (string | undefined)[] {
  return store.getSnapshot().conflicts.map((conflict) => (conflict.discarded as Part | undefined)?.label);
}

describe("a server restored from an older backup", () => {
  test("stores an edit of a tab that stayed open", async () => {
    const { restore, open, tick, stored } = setUp();
    const store = await open();
    restore(RESTORED, "v0");
    assert.equal(store.editPart(KEY, () => labeled("ada")), true);
    await tick(LONG_MS);
    assert.equal(stored()?.label, "ada");
    assert.equal(store.getSnapshot().status, "saved");
    assert.deepEqual(listed(store), []);
  });

  test("stores an edit of the head of a tab that stayed open", async () => {
    const { restore, open, tick, title } = setUp();
    const store = await open();
    restore(RESTORED, "v0");
    assert.equal(store.editHead(() => ({ title: "Ada's" })), true);
    await tick(LONG_MS);
    assert.equal(title(), "Ada's");
    assert.deepEqual(listed(store), []);
  });

  test("stores or lists the unsaved work of a closed tab in the tab opened next", async () => {
    const { restore, open, crash, tick, stored } = setUp();
    const first = await open();
    first.editPart(KEY, () => labeled("ada"));
    crash(first);
    restore(RESTORED, "old");
    await tick(LONG_MS);
    const second = await open();
    await tick(LONG_MS);
    assert.ok(stored()?.label === "ada" || listed(second).includes("ada"), "Ada's work is nowhere");
    second.editPart(KEY, (part) => ({ ...(part as Part), values: [5] }));
    await tick(LONG_MS);
    assert.deepEqual(stored()?.values, [5], "she works on");
  });

  test("lists an edit of a part the backup does not hold, and stores the part when she makes it again", async () => {
    const { restore, open, tick, stored } = setUp();
    const store = await open();
    restore(RESTORED, null);
    store.editPart(KEY, () => labeled("ada"));
    await tick(LONG_MS);
    assert.ok(stored()?.label === "ada" || listed(store).includes("ada"), "Ada's work is nowhere");
    store.editPart(KEY, () => labeled("again"));
    await tick(LONG_MS);
    assert.equal(stored()?.label, "again");
  });

  test("stores a part made again that was gone before and is missing in the backup too", async () => {
    const { restore, open, tick, stored } = setUp();
    restore(BEFORE, null);
    const store = await open();
    restore(RESTORED, null);
    store.editPart(KEY, () => labeled("ada"));
    await tick(LONG_MS);
    store.editPart(KEY, () => labeled("ada again"));
    await tick(LONG_MS);
    assert.equal(stored()?.label, "ada again");
    assert.deepEqual(listed(store), []);
  });

  test("shows a part that was gone before and is in the backup, and lists the one made in its place", async () => {
    const { restore, open, tick, stored } = setUp();
    restore(BEFORE, null);
    const store = await open();
    restore(RESTORED, "old");
    store.editPart(KEY, () => labeled("ada"));
    await tick(LONG_MS);
    assert.ok(stored()?.label === "ada" || listed(store).includes("ada"), "Ada's work is nowhere");
    assert.equal(shown(store), stored()?.label);
  });

  for (const { name, saves } of [
    { name: "just below", saves: BEFORE - RESTORED - 1 },
    { name: "beyond", saves: BEFORE - RESTORED + 2 },
  ]) {
    test(`keeps both people's work when the versions are ${name} the old number before her next save`, async () => {
      const { restore, open, tick, stored, ben } = setUp();
      const store = await open();
      restore(RESTORED, "v0");
      for (let save = 1; save <= saves; save++) {
        await ben({ label: "v0", values: [save] });
      }
      store.editPart(KEY, (part) => ({ ...(part as Part), label: "ada" }));
      await tick(LONG_MS);
      assert.deepEqual(stored(), { label: "ada", values: [saves] });
      assert.deepEqual(listed(store), []);
    });
  }

  test("keeps both people's work when the versions reach the old number between the refusal and the read", async () => {
    const { restore, open, tick, stored, ben, refused } = setUp();
    const store = await open();
    restore(BEFORE - 1, "v0");
    refused.next = () => ben({ label: "v0", values: [7] });
    store.editPart(KEY, (part) => ({ ...(part as Part), label: "ada" }));
    await tick(LONG_MS);
    assert.deepEqual(stored(), { label: "ada", values: [7] });
    assert.deepEqual(listed(store), []);
  });
});

describe("the read that follows a refused save", () => {
  test("is dropped when a later read was answered before it", async () => {
    const { open, tick, stored, ben, refused, reads } = setUp();
    const store = await open();
    let go: () => void = () => undefined;
    store.editPart(KEY, (part) => ({ ...(part as Part), label: "ada" }));
    await ben({ label: "v0", values: [1] });
    let isRefused = false;
    refused.next = async () => {
      isRefused = true;
      reads.push(new Promise<void>((resolve) => {
        go = resolve;
      }));
    };
    await tick(DOCUMENT_TIMING.quietMs);
    assert.deepEqual([isRefused, reads.length], [true, 0], "the save was refused, and the read after it waits for its answer");
    await ben({ label: "v0", values: [2] });
    const again = (store as unknown as { readonly reread: (withUnsaved: boolean) => Promise<boolean> }).reread(true);
    await tick();
    assert.equal(await again, true);
    assert.deepEqual(store.getSnapshot().parts.get(KEY), { label: "ada", values: [2] });
    const seen = new Set<string>();
    store.subscribe(() => seen.add(JSON.stringify(store.getSnapshot().parts.get(KEY))));
    go();
    await tick();
    assert.deepEqual([...seen], [JSON.stringify({ label: "ada", values: [2] })], "the older answer is never shown");
    await tick(LONG_MS);
    assert.deepEqual(stored(), { label: "ada", values: [2] });
    assert.deepEqual(listed(store), []);
  });
});
