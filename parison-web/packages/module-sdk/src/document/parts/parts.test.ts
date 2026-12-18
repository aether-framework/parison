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
 * Tests of the store of documents stored in parts against the fake host.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { isPartKey, partKind, PART_LIMITS } from "../../contracts/parts.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { HostBridge } from "../../contracts/host.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { HEAD_CONFLICT } from "../../contracts/parts.ts";
import { patience } from "../../testing/patience.ts";
import { REQUEST_TIMEOUT_MS } from "../store/bounded.ts";
import {
  mergePart,
  mergePartReport,
  PART_BACKUP_KEY_PREFIX,
  PART_BACKUP_LIMITS,
  PART_TAB_HEARTBEAT_MS,
  PART_TAB_LEASE_MS,
  partDiscardedKey,
  PartsStore,
  unansweredBase,
} from "./parts.ts";
import type { PartReplaced } from "./parts.ts";

/** The prefix of every backup of the test board by the test user. */
const BACKUPS = `${PART_BACKUP_KEY_PREFIX}:mira:board:`;

/**
 * Lists the storage keys of the backups of the test board, optionally of one part.
 *
 * @param host - the host
 * @param key - the part key, or absent for every part
 * @returns the storage keys
 */
function backupKeys(host: FakeHost, key?: string): string[] {
  const keys: string[] = [];
  for (let index = 0; index < (host.storage?.length ?? 0); index++) {
    const storageKey = host.storage?.key(index);
    if (storageKey?.startsWith(BACKUPS) === true && (key === undefined || storageKey.endsWith(`:${key}`))) {
      keys.push(storageKey);
    }
  }
  return keys;
}

/** A part: a few cell values and a label. */
interface Cells {
  readonly values: readonly number[];
  readonly label?: string;
}

/** The head. */
interface Head {
  readonly title: string;
}

/** The owner the tests want parts as. */
const OWNER = Symbol("test");

/**
 * Returns the whole form of a board with the given number of parts.
 *
 * @param count - the number of parts
 * @returns the content
 */
function board(count: number): { readonly head: Head; readonly parts: Record<string, Cells> } {
  const parts: Record<string, Cells> = {};
  for (let index = 0; index < count; index++) {
    parts[`cells/${index}`] = { values: [index] };
  }
  return { head: { title: "Board" }, parts };
}

/**
 * Opens a store of a new parted document on a fake host.
 *
 * @param host - the host
 * @param count - the number of parts
 * @returns the store, started
 */
async function open(host: FakeHost, count: number): Promise<PartsStore<Head, Cells>> {
  host.server.add({ id: "board", module: "acme.board", type: "board", content: board(count), parted: true, version: 3 });
  const store = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
  await host.clock.advance(0);
  await store.started;
  return store;
}

describe("part keys", () => {
  test("accepts kinds with segments and refuses malformed keys", () => {
    assert.equal(isPartKey("grid/layer-1/-3,4"), true);
    assert.equal(isPartKey("objects"), true);
    assert.equal(isPartKey("Grid/0,0"), false);
    assert.equal(isPartKey("grid//0,0"), false);
    assert.equal(isPartKey("grid/a b"), false);
    assert.equal(isPartKey(""), false);
    assert.equal(isPartKey(`g/${"x".repeat(PART_LIMITS.maxKeyLength - 2)}`), true);
    assert.equal(isPartKey(`g/${"x".repeat(PART_LIMITS.maxKeyLength - 1)}`), false);
    assert.equal(partKind("objects/512,0"), "objects");
  });
});

describe("mergePart", () => {
  test("merges per property; where both changed a place, or one removed what the other edited, the saved side stays (decided rule: held, not overwritten)", () => {
    assert.deepEqual(mergePart({ a: 1, b: 1 }, { a: 2, b: 1 }, { a: 1, b: 3 }), { a: 2, b: 3 });
    assert.deepEqual(mergePart({ a: 1 }, { a: 2 }, { a: 3 }), { a: 3 });
    assert.deepEqual(mergePart({ a: 1 }, undefined, { a: 2 }), { a: 2 });
    assert.equal(mergePart({ a: 1 }, { a: 2 }, undefined), undefined);
    assert.deepEqual(mergePart({ o: { x: 1 } }, {}, { o: { x: 2 } }), { o: { x: 2 } }, "a removal inside a part never takes an edit along");
    assert.deepEqual(mergePart(undefined, { a: 1 }, undefined), { a: 1 });
  });
});

describe("loading", () => {
  test("reads the head at start and only the parts that are wanted", async () => {
    const host = createFakeHost();
    const store = await open(host, 1200);
    assert.deepEqual(store.getSnapshot().head, { title: "Board" });
    assert.equal(store.getSnapshot().status, "saved");
    assert.equal(store.getSnapshot().parts.size, 0);
    store.want(OWNER, ["cells/5", "cells/7", "cells/9999"]);
    await host.clock.advance(0);
    const snapshot = store.getSnapshot();
    assert.deepEqual([...snapshot.parts.keys()], ["cells/5", "cells/7"]);
    assert.deepEqual(snapshot.parts.get("cells/7"), { values: [7] });
    assert.equal(snapshot.loadedKeys.has("cells/9999"), true);
    assert.equal(snapshot.parts.has("cells/9999"), false);
  });

  test("splits a large wish into reads within the key limit", async () => {
    const host = createFakeHost();
    const store = await open(host, 3000);
    const before = host.server.readCount;
    store.want(OWNER, Array.from({ length: 3000 }, (_, index) => `cells/${index}`));
    await host.clock.advance(0);
    assert.equal(store.getSnapshot().parts.size, 3000);
    assert.equal(host.server.readCount - before, 2);
  });
});

describe("saving", () => {
  test("sends only the changed part with its base revision after the pause", async () => {
    const host = createFakeHost();
    const store = await open(host, 50);
    store.want(OWNER, ["cells/1", "cells/2"]);
    await host.clock.advance(0);
    assert.equal(store.editPart("cells/1", (cells) => ({ values: [...(cells?.values ?? []), 9] })), true);
    assert.deepEqual(store.getSnapshot().dirtyKeys, ["cells/1"]);
    assert.equal(store.getSnapshot().status, "pending");
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(host.server.partSaves.length, 1);
    assert.deepEqual(host.server.partSaves[0]?.changes, {
      dataVersion: 1,
      parts: [{ key: "cells/1", content: { values: [1, 9] }, baseRevision: 3 }],
    });
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
    assert.equal(store.getSnapshot().status, "saved");
  });

  test("saves the head, a new part and a removal together", async () => {
    const host = createFakeHost();
    const store = await open(host, 3);
    store.want(OWNER, ["cells/0", "cells/new"]);
    await host.clock.advance(0);
    store.editHead((head) => ({ ...head, title: "Renamed" }));
    store.editPart("cells/new", () => ({ values: [42] }));
    store.editPart("cells/0", () => undefined);
    await store.flush();
    const sent = host.server.partSaves[0]?.changes;
    assert.deepEqual(sent?.head, { content: { title: "Renamed" }, baseRevision: 3 });
    assert.deepEqual(sent?.parts, [
      { key: "cells/0", content: null, baseRevision: 3 },
      { key: "cells/new", content: { values: [42] }, baseRevision: 0 },
    ]);
    const whole = host.server.get("board")?.content as { head: Head; parts: Record<string, Cells> };
    assert.deepEqual(whole.head, { title: "Renamed" });
    assert.deepEqual(Object.keys(whole.parts).sort(), ["cells/1", "cells/2", "cells/new"]);
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
  });

  test("merges edits of different parts made by two people", async () => {
    const host = createFakeHost();
    const store = await open(host, 10);
    store.want(OWNER, ["cells/1", "cells/2"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/2", () => ({ values: [200] }));
    store.editPart("cells/1", () => ({ values: [100] }));
    await store.flush();
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [100] });
    assert.deepEqual(whole.parts["cells/2"], { values: [200] });
    assert.equal(host.server.partSaves.filter((save) => save.problem !== null).length, 0);
  });

  test("merges a conflict on the same part per property and saves again", async () => {
    const host = createFakeHost();
    const store = await open(host, 4);
    store.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", (cells) => ({ ...(cells as Cells), label: "theirs" }));
    store.editPart("cells/1", (cells) => ({ ...(cells as Cells), values: [7] }));
    await store.flush();
    assert.deepEqual(
      host.server.partSaves.map((save) => save.problem),
      ["version-conflict", null],
    );
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [7], label: "theirs" });
    assert.deepEqual(store.getSnapshot().parts.get("cells/1"), { values: [7], label: "theirs" });
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
  });

  test("turns read-only when the document is gone", async () => {
    const host = createFakeHost();
    const store = await open(host, 2);
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    host.server.remove("board");
    store.editPart("cells/0", () => ({ values: [1, 2] }));
    await store.flush();
    assert.equal(store.getSnapshot().readOnly, "gone");
    assert.equal(store.editPart("cells/0", () => ({ values: [] })), false);
  });

  test("keeps the unsaved changes of a document in the trash in their backup, and saves them once it is back", async () => {
    const host = createFakeHost();
    const store = await open(host, 2);
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    const kept = host.server.get("board");
    host.server.remove("board");
    store.editPart("cells/0", () => ({ values: [1, 2] }));
    await store.flush();
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(backupKeys(host, "cells/0").length, 1);
    assert.deepEqual(store.getSnapshot().parts.get("cells/0"), { values: [1, 2] });

    host.server.add({ id: "board", module: "acme.board", type: "board", content: kept?.content, parted: true, version: 4 });
    await host.clock.advance(DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs);
    assert.equal(store.getSnapshot().readOnly, null);
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/0"], { values: [1, 2] });
    assert.deepEqual(backupKeys(host, "cells/0"), []);
  });

  test("refuses edits for a viewer", async () => {
    const host = createFakeHost({ role: "VIEWER" });
    const store = await open(host, 2);
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    assert.equal(store.getSnapshot().readOnly, "role");
    assert.equal(store.editPart("cells/0", () => ({ values: [] })), false);
  });

  test("retries after a network failure", async () => {
    const host = createFakeHost();
    const store = await open(host, 2);
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    host.server.failNext("parts", { problem: "network" });
    store.editPart("cells/0", () => ({ values: [5] }));
    await store.flush();
    assert.equal(store.getSnapshot().status, "failed");
    await host.clock.advance(DOCUMENT_TIMING.retryFirstMs);
    assert.equal(store.getSnapshot().status, "saved");
  });

  test("saves what waits out a pause at once when the permissions are told about again", async () => {
    const host = createFakeHost();
    const store = await open(host, 2);
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    for (let attempt = 0; attempt < 5; attempt++) {
      host.server.failNext("parts", { problem: "server" });
    }
    store.editPart("cells/0", () => ({ values: [5] }));
    await store.flush();
    // Four retries later the next pause is 16 seconds long.
    await host.clock.advance(15 * DOCUMENT_TIMING.retryFirstMs);
    assert.equal(store.getSnapshot().status, "failed");
    host.setRole("EDITOR");
    await host.clock.advance(0);
    assert.equal(store.getSnapshot().status, "saved");
    assert.deepEqual((host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/0"], { values: [5] });
  });

  test("a save that never answers is a network failure after the bound, and the retry saves", { timeout: patience(10_000) }, async () => {
    const host = createFakeHost();
    const store = await open(host, 2);
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    const release = host.server.hold("parts");
    store.editPart("cells/0", () => ({ values: [5] }));
    const flushed = store.flush();
    await host.clock.advance(REQUEST_TIMEOUT_MS);
    await flushed;
    assert.equal(store.getSnapshot().status, "failed");
    release();
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(store.getSnapshot().status, "saved");
  });
});

describe("backups", () => {
  test("backs up unsaved parts per part and takes them over in a new store once their tab is gone", async () => {
    const host = createFakeHost();
    const store = await open(host, 5);
    store.want(OWNER, ["cells/3"]);
    await host.clock.advance(0);
    host.server.failNext("parts", { problem: "network" });
    store.editPart("cells/3", () => ({ values: [33] }));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(store.getSnapshot().status, "failed");
    assert.equal(backupKeys(host, "cells/3").length, 1);
    // The tab closes while the server is still unreachable: its backup stays behind.
    host.server.failNext("parts", { problem: "network" });
    await store.close();
    assert.equal(backupKeys(host, "cells/3").length, 1);
    const reopened = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await reopened.started;
    assert.equal(reopened.getSnapshot().restoredFromBackup, 1);
    assert.deepEqual(reopened.getSnapshot().parts.get("cells/3"), { values: [33] });
    await reopened.flush();
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/3"], { values: [33] });
    assert.deepEqual(backupKeys(host, "cells/3"), []);
    void store;
  });

  test("keeps the backups within the bounds and says when parts are left out", async () => {
    const host = createFakeHost();
    const count = PART_BACKUP_LIMITS.maxParts + 10;
    const store = await open(host, count);
    const keys = Array.from({ length: count }, (_, index) => `cells/${index}`);
    store.want(OWNER, keys);
    await host.clock.advance(0);
    host.server.hold("parts");
    for (const key of keys) {
      store.editPart(key, () => ({ values: [-1] }));
    }
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(backupKeys(host).length, PART_BACKUP_LIMITS.maxParts);
    assert.equal(store.getSnapshot().backupFull, true);
  });
});

describe("multi-request saves", () => {
  test("sends the head only with the last request, after the parts", async () => {
    const host = createFakeHost();
    const count = PART_LIMITS.maxPartsPerSave + 76;
    const store = await open(host, count);
    const keys = Array.from({ length: count }, (_, index) => `cells/${index}`);
    store.want(OWNER, keys);
    await host.clock.advance(0);
    for (const key of keys) {
      store.editPart(key, () => ({ values: [-1] }));
    }
    store.editHead(() => ({ title: "Last" }));
    await store.flush();
    const saves = host.server.partSaves;
    assert.equal(saves.length, 2);
    assert.equal(saves[0]?.changes.head, undefined);
    assert.equal(saves[0]?.changes.parts.length, PART_LIMITS.maxPartsPerSave);
    assert.deepEqual(saves[1]?.changes.head?.content, { title: "Last" });
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
  });

  test("does not send the head when a part request fails, and sends it with the retry", async () => {
    const host = createFakeHost();
    const count = PART_LIMITS.maxPartsPerSave + 10;
    const store = await open(host, count);
    const keys = Array.from({ length: count }, (_, index) => `cells/${index}`);
    store.want(OWNER, keys);
    await host.clock.advance(0);
    for (const key of keys) {
      store.editPart(key, () => ({ values: [-2] }));
    }
    store.editHead(() => ({ title: "After" }));
    host.server.failNext("parts", { problem: "network" });
    await store.flush();
    assert.equal(host.server.partSaves.length, 1);
    assert.equal(host.server.partSaves[0]?.changes.head, undefined);
    assert.deepEqual((host.server.get("board")?.content as { head: Head }).head, { title: "Board" });
    await host.clock.advance(DOCUMENT_TIMING.retryFirstMs);
    const last = host.server.partSaves.at(-1);
    assert.deepEqual(last?.changes.head?.content, { title: "After" });
    assert.deepEqual((host.server.get("board")?.content as { head: Head }).head, { title: "After" });
  });

  test("a conflict in a later request merges and saves again, the head still last", async () => {
    const host = createFakeHost();
    const count = PART_LIMITS.maxPartsPerSave + 10;
    const store = await open(host, count);
    const keys = Array.from({ length: count }, (_, index) => `cells/${index}`);
    store.want(OWNER, keys);
    await host.clock.advance(0);
    for (const key of keys) {
      store.editPart(key, (cells) => ({ ...(cells as Cells), values: [-3] }));
    }
    store.editHead(() => ({ title: "Merged" }));
    const late = [...keys].sort().at(-1) as string;
    host.server.editPart("board", late, (cells) => ({ ...(cells as Cells), label: "theirs" }));
    await store.flush();
    const problems = host.server.partSaves.map((save) => save.problem);
    assert.deepEqual(problems, [null, "version-conflict", null]);
    assert.equal(host.server.partSaves[0]?.changes.head, undefined);
    assert.deepEqual(host.server.partSaves[2]?.changes.head?.content, { title: "Merged" });
    const whole = host.server.get("board")?.content as { head: Head; parts: Record<string, Cells> };
    assert.deepEqual(whole.parts[late], { values: [-3], label: "theirs" });
    assert.deepEqual(whole.head, { title: "Merged" });
  });

  test("measures requests in UTF-8 bytes, so text in many bytes per character is split", async () => {
    const host = createFakeHost();
    const count = 10;
    const store = await open(host, count);
    const keys = Array.from({ length: count }, (_, index) => `cells/${index}`);
    store.want(OWNER, keys);
    await host.clock.advance(0);
    const text = "字".repeat(300_000);
    for (const key of keys) {
      store.editPart(key, () => ({ values: [], label: text }));
    }
    await store.flush();
    const saves = host.server.partSaves;
    assert.ok(saves.length >= 2, `expected several requests, got ${saves.length}`);
    for (const save of saves) {
      assert.ok(new TextEncoder().encode(JSON.stringify(save.changes)).length <= PART_LIMITS.maxBodyBytes / 2 + 1024);
      assert.equal(save.problem, null);
    }
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
  });
});

describe("conflicts", () => {
  test("reports and keeps an unsaved edit that someone else's removal dropped", async () => {
    const host = createFakeHost();
    const store = await open(host, 4);
    store.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", () => undefined);
    store.editPart("cells/1", () => ({ values: [11] }));
    await store.flush();
    const conflicts = store.getSnapshot().conflicts;
    assert.equal(conflicts.length, 1);
    assert.equal(conflicts[0]?.key, "cells/1");
    assert.equal(conflicts[0]?.kind, "removed-by-them");
    assert.deepEqual(conflicts[0]?.discarded, { values: [11] });
    assert.equal(store.getSnapshot().parts.has("cells/1"), false);
    assert.equal(typeof host.storage?.getItem(partDiscardedKey("mira", "board", "cells/1")), "string");
    const reopened = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await reopened.started;
    assert.equal(reopened.getSnapshot().conflicts[0]?.kind, "removed-by-them");
    reopened.dismissConflicts(["cells/1"]);
    assert.deepEqual(reopened.getSnapshot().conflicts, []);
    assert.equal(host.storage?.getItem(partDiscardedKey("mira", "board", "cells/1")) ?? "gone", "gone");
  });

  test("holds a local removal of a part someone edited meanwhile, and keeping it removes the part (decided rule: held, not overwritten)", async () => {
    const host = createFakeHost();
    const store = await open(host, 4);
    store.want(OWNER, ["cells/2"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/2", () => ({ values: [22] }));
    store.editPart("cells/2", () => undefined);
    await store.flush();
    const conflict = store.getSnapshot().conflicts[0];
    assert.equal(conflict?.kind, "removed-by-me");
    assert.equal(conflict?.discarded, undefined);
    const stored = (): Record<string, Cells> => (host.server.get("board")?.content as { parts: Record<string, Cells> }).parts;
    assert.deepEqual(stored()["cells/2"], { values: [22] }, "their edit stays until the person decides");
    assert.deepEqual(store.getSnapshot().parts.get("cells/2"), { values: [22] });
    assert.equal(store.keepMine(conflict?.id ?? ""), true);
    await store.flush();
    assert.equal(Object.hasOwn(stored(), "cells/2"), false, "removed once the person decided, having seen the edit");
    assert.deepEqual(store.getSnapshot().conflicts, []);
  });

  test("keeping a name of a layer whose group is gone by now brings the group back with it", async () => {
    interface Tree {
      readonly layers: readonly { readonly id: string; readonly name?: string; readonly layers?: Tree["layers"] }[];
    }
    const tree = (name: string): Tree => ({ layers: [{ id: "ground" }, { id: "houses", layers: [{ id: "doors", name }] }] });
    const host = createFakeHost();
    host.server.add({ id: "town", module: "acme.board", type: "board", content: { head: tree("Doors"), parts: {} }, parted: true, version: 1 });
    const store = new PartsStore<Tree, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "town");
    await store.started;
    host.server.editPart("town", "@head", () => tree("Theirs"));
    store.editHead(() => tree("Mine"));
    await store.flush();
    const conflict = store.getSnapshot().conflicts[0];
    assert.equal(conflict?.kind, "edited-both");
    store.editHead((head) => ({ layers: head.layers.filter(({ id }) => id !== "houses") }));
    await store.flush();
    assert.equal(store.keepMine(conflict.id), true);
    await store.flush();
    assert.deepEqual((host.server.get("town")?.content as { readonly head: Tree }).head, tree("Mine"));
    await store.close();
  });

  describe("keeping a change of a layer that is somewhere else by now", () => {
    interface Named {
      readonly id: string;
      readonly name?: string;
      readonly layers?: readonly Named[];
    }
    interface Tree {
      readonly layers: readonly Named[];
    }
    const windows: Named = { id: "windows" };
    const inHouses = (...layers: readonly Named[]): Tree => ({ layers: [{ id: "ground" }, { id: "outer", layers: [{ id: "houses", layers }] }] });
    const start = inHouses({ id: "doors", name: "Doors" }, windows);
    /**
     * Lets both edit the head, then lets someone else edit it again, and keeps the one version listed.
     *
     * @param theirs - what someone else saves first
     * @param mine - what the person makes of the head meanwhile
     * @param later - what someone else saves before the person decides
     * @returns the head as it is stored in the end
     */
    const keep = async (theirs: Tree, mine: Tree, later: Tree): Promise<Tree> => {
      const host = createFakeHost();
      host.server.add({ id: "town", module: "acme.board", type: "board", content: { head: start, parts: {} }, parted: true, version: 1 });
      const store = new PartsStore<Tree, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "town");
      await store.started;
      host.server.editPart("town", "@head", () => theirs);
      store.editHead(() => mine);
      await store.flush();
      host.server.editPart("town", "@head", () => later);
      await store.refresh();
      const [conflict, ...others] = store.getSnapshot().conflicts;
      assert.ok(conflict !== undefined && others.length === 0, "one version is listed");
      assert.equal(store.keepMine(conflict.id), true);
      await store.flush();
      await store.close();
      return (host.server.get("town")?.content as { readonly head: Tree }).head;
    };

    test("sets the name where the layer is and leaves its deleted group deleted", async () => {
      const stored = await keep(inHouses({ id: "doors", name: "Theirs" }, windows), inHouses({ id: "doors", name: "Mine" }, windows), {
        layers: [{ id: "ground" }, { id: "doors", name: "Theirs" }],
      });
      assert.deepEqual(stored, { layers: [{ id: "ground" }, { id: "doors", name: "Mine" }] });
    });

    for (const { what, later } of [
      { what: "its group is gone", later: [{ id: "ground" }] },
      { what: "its group is still there", later: inHouses(windows).layers },
    ]) {
      test(`stores a layer once that someone deleted and put back at the top, when ${what}`, async () => {
        const stored = await keep(inHouses(windows), inHouses({ id: "doors", name: "Mine" }, windows), { layers: [...later, { id: "doors", name: "Doors" }] });
        assert.deepEqual(stored, { layers: [...later, { id: "doors", name: "Mine" }] });
      });
    }

    test("takes a kept group back without a layer of it that lives elsewhere by now", async () => {
      const doors: Named = { id: "doors", name: "Doors" };
      const outer: Named = { id: "outer", layers: [] };
      const mine: Tree = { layers: [{ id: "ground" }, { ...outer, layers: [{ id: "houses", name: "Mine", layers: [doors, windows] }] }] };
      const stored = await keep({ layers: [{ id: "ground" }, outer] }, mine, { layers: [{ id: "ground" }, outer, windows, { id: "houses", layers: [doors] }] });
      assert.deepEqual(stored, { layers: [{ id: "ground" }, outer, windows, { id: "houses", name: "Mine", layers: [doors] }] });
    });
  });

  test("lists the deletion of a group that stays because someone else moved a layer into it", async () => {
    interface Tree {
      readonly layers: readonly { readonly id: string; readonly layers?: Tree["layers"] }[];
    }
    const before: Tree = { layers: [{ id: "ground" }, { id: "houses", layers: [{ id: "doors" }] }, { id: "sky" }] };
    const theirs: Tree = { layers: [{ id: "ground" }, { id: "houses", layers: [{ id: "doors" }, { id: "sky" }] }] };
    const host = createFakeHost();
    host.server.add({ id: "town", module: "acme.board", type: "board", content: { head: before, parts: {} }, parted: true, version: 1 });
    const stored = (): Tree => (host.server.get("town")?.content as { readonly head: Tree }).head;
    const store = new PartsStore<Tree, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "town");
    await store.started;
    host.server.editPart("town", "@head", () => theirs);
    store.editHead((head) => ({ layers: head.layers.filter(({ id }) => id !== "houses") }));
    await store.flush();
    assert.ok(JSON.stringify(stored()).includes('"sky"'), "what someone else moved is not deleted unseen");
    const conflict = store.getSnapshot().conflicts[0];
    assert.deepEqual(conflict?.paths, [["layers", { id: "houses" }]]);
    assert.equal(store.keepMine(conflict.id), true);
    await store.flush();
    assert.deepEqual(stored(), { layers: [{ id: "ground" }] }, "deleted once the person decided, having seen it");
    await store.close();
  });

  test("reports places both edited, keeping theirs and holding the person's version (decided rule: held, not overwritten)", () => {
    const report = mergePartReport({ label: "a", n: 1 }, { label: "mine", n: 1 }, { label: "theirs", n: 2 });
    assert.deepEqual(report.value, { label: "theirs", n: 2 });
    assert.equal(report.conflict?.kind, "edited-both");
    assert.deepEqual(report.conflict?.discarded, { label: "mine", n: 1 });
    assert.deepEqual(report.conflict?.paths, [["label"]]);
    assert.equal(mergePartReport({ a: 1 }, { a: 2 }, { a: 1 }).conflict, null);
  });

  test("a place both changed keeps the saved value; keep mine saves the person's value over it, and the choice survives a reload until made", async () => {
    const host = createFakeHost();
    const store = await open(host, 4);
    store.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", () => ({ values: [1], label: "theirs" }));
    store.editPart("cells/1", () => ({ values: [1], label: "mine" }));
    await store.flush();
    const stored = (): unknown => (host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"];
    assert.deepEqual(stored(), { values: [1], label: "theirs" }, "the other person's value is not replaced unseen");
    assert.deepEqual(store.getSnapshot().parts.get("cells/1"), { values: [1], label: "theirs" });
    const [conflict] = store.getSnapshot().conflicts;
    assert.equal(conflict?.kind, "edited-both");
    assert.deepEqual(conflict?.discarded, { values: [1], label: "mine" });
    await store.close();
    const reopened = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await reopened.started;
    reopened.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    const [again] = reopened.getSnapshot().conflicts;
    assert.deepEqual(again?.discarded, { values: [1], label: "mine" }, "the held value survives the reload");
    assert.equal(reopened.keepMine(again?.id ?? ""), true);
    await reopened.flush();
    assert.deepEqual(stored(), { values: [1], label: "mine" });
    assert.deepEqual(reopened.getSnapshot().conflicts, []);
    assert.equal(host.storage?.getItem(partDiscardedKey("mira", "board", "cells/1")) ?? "gone", "gone");
  });

  describe("a held version listed in two tabs of the person", () => {
    /**
     * Opens two tabs that both list one held label of `cells/1`, the first of them writing.
     *
     * @returns the host, the tabs, the id of the held version, a reader of the stored label, and a function that
     *   makes the second tab the writing one
     */
    async function twoTabs(): Promise<{
      readonly host: FakeHost;
      readonly first: PartsStore<Head, Cells>;
      readonly second: PartsStore<Head, Cells>;
      readonly id: string;
      readonly label: () => string | undefined;
      readonly turn: () => Promise<void>;
    }> {
      const host = createFakeHost();
      const first = await open(host, 3);
      first.want(OWNER, ["cells/1"]);
      await host.clock.advance(0);
      host.server.editPart("board", "cells/1", () => ({ values: [1], label: "theirs" }));
      first.editPart("cells/1", () => ({ values: [1], label: "mine" }));
      await first.flush();
      const second = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
      await second.started;
      await second.setReading(true);
      second.want(OWNER, ["cells/1"]);
      await host.clock.advance(0);
      const id = first.getSnapshot().conflicts[0]?.id ?? "";
      assert.deepEqual(second.getSnapshot().conflicts.map((each) => each.id), [id], "both tabs list it");
      return {
        host,
        first,
        second,
        id,
        label: () => (host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"]?.label,
        turn: async () => {
          await first.setReading(true);
          await second.setReading(false);
        },
      };
    }

    for (const decision of ["keepMine", "takeTheirs"] as const) {
      test(`decided with ${decision}, it is settled in the other tab and never saved over a later value`, async () => {
        const { host, first, second, id, label, turn } = await twoTabs();
        assert.equal(first[decision](id), true);
        await first.flush();
        host.server.editPart("board", "cells/1", (cells) => ({ ...(cells as Cells), label: "later" }));
        await first.refresh();
        await turn();
        assert.deepEqual(second.getSnapshot().conflicts, [], "nothing is left to decide");
        assert.equal(second.keepMine(id), false);
        await second.flush();
        assert.equal(label(), "later");
      });

      test(`a tab that slept through ${decision} saves nothing when its button is pressed first`, async () => {
        const { host, first, second, id, label, turn } = await twoTabs();
        // The second tab writes and goes to sleep; the first decides without it hearing of anything.
        await turn();
        await first.setReading(false);
        assert.equal(first[decision](id), true);
        await first.flush();
        host.server.editPart("board", "cells/1", (cells) => ({ ...(cells as Cells), label: "later" }));
        assert.equal(second.keepMine(id), false);
        assert.deepEqual(second.getSnapshot().conflicts, [], "the entry leaves the list at once");
        await second.flush();
        assert.equal(label(), "later");
      });
    }

    test("a reading tab that stays open stops listing it at its next heartbeat", async () => {
      const { host, first, second, id } = await twoTabs();
      first.takeTheirs(id);
      await host.clock.advance(PART_TAB_HEARTBEAT_MS);
      assert.deepEqual(second.getSnapshot().conflicts, []);
    });

    for (const how of ["opens the document again", "returns before the last save is answered"] as const) {
      test(`decided, it is not listed again when the person ${how}, also when another tab writes the old list back`, async () => {
        const { host, first, second, id } = await twoTabs();
        const key = partDiscardedKey("mira", "board", "cells/1");
        const old = host.storage?.getItem(key) ?? "";
        assert.ok(old.includes(id), "the storage lists it");
        assert.equal(first.takeTheirs(id), true);
        await second.close();
        const returns = how === "returns before the last save is answered";
        first.editHead(() => ({ title: "Town" }));
        const release = returns ? host.server.hold("parts") : () => undefined;
        const closing = first.close();
        await host.clock.advance(0);
        host.storage?.setItem(key, old);
        const back = PartsStore.open(fakeHostBridge(host), FAKE_PROJECT_ID, "board") as PartsStore<Head, Cells>;
        back.want(OWNER, ["cells/1"]);
        release();
        await host.clock.advance(0);
        await closing;
        await host.clock.advance(PART_TAB_HEARTBEAT_MS);
        assert.equal(back === first, returns);
        assert.deepEqual(back.getSnapshot().conflicts, []);
        await back.close();
      });
    }

    test("set aside by a store that was already left, it is listed in the tab the person works in at its next heartbeat", async () => {
      const { host, first, second, id } = await twoTabs();
      assert.equal(first.takeTheirs(id), true);
      first.editPart("cells/1", () => ({ values: [1], label: "left behind" }));
      const release = host.server.hold("parts");
      const closing = first.close();
      await host.clock.advance(0);
      const turning = second.setReading(false);
      host.server.editPart("board", "cells/1", () => ({ values: [1], label: "stored meanwhile" }));
      release();
      await host.clock.advance(0);
      await Promise.all([closing, turning]);
      await host.clock.advance(PART_TAB_HEARTBEAT_MS);
      const held = second.getSnapshot().conflicts;
      assert.deepEqual(held.map(({ discarded }) => (discarded as Cells).label), ["left behind"]);
      assert.equal(second.keepMine(held[0]?.id ?? ""), true);
      await second.flush();
      assert.equal((host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"]?.label, "left behind");
    });

    test("undecided, it stays in both tabs, also when the storage lost it", async () => {
      const { host, first, second, id, label, turn } = await twoTabs();
      await turn();
      for (const tab of [first, second]) {
        assert.deepEqual(tab.getSnapshot().conflicts.map((each) => each.id), [id]);
      }
      host.storage?.removeItem(partDiscardedKey("mira", "board", "cells/1"));
      await host.clock.advance(PART_TAB_HEARTBEAT_MS);
      assert.equal(second.keepMine(id), true, "only a decision settles it, not a missing item");
      await second.flush();
      assert.equal(label(), "mine");
    });

    test("a new held version at the same place after the decision reaches the other tab, which can keep it", async () => {
      const { host, first, second, id, label, turn } = await twoTabs();
      host.server.editPart("board", "cells/1", (cells) => ({ ...(cells as Cells), label: "third" }));
      assert.equal(first.keepMine(id), true);
      await first.flush();
      const [next] = first.getSnapshot().conflicts;
      assert.notEqual(next?.id ?? id, id, "the third value made a new one");
      await turn();
      assert.deepEqual(second.getSnapshot().conflicts.map((each) => each.id), [next?.id]);
      assert.equal(second.keepMine(next?.id ?? ""), true);
      await second.flush();
      assert.equal(label(), "mine");
    });

    test("kept in a tab that dies before its save, the person's value is taken over by the other tab", async () => {
      const { host, first, second, id, label } = await twoTabs();
      assert.equal(first.keepMine(id), true);
      const backups = backupKeys(host, "cells/1");
      assert.equal(backups.length, 1, "the value is in the backup before the held version is settled");
      host.server.failNext("parts", { problem: "network" });
      await first.close();
      await second.setReading(false);
      await second.flush();
      assert.deepEqual(second.getSnapshot().conflicts, []);
      assert.equal(label(), "mine");
    });

    test("kept while the backup is full and the server is away, it stays listed in the other tab", async () => {
      const { host, first, second, id, label } = await twoTabs();
      const others = Array.from({ length: PART_BACKUP_LIMITS.maxParts }, (_, index) => `a/${index}`);
      first.want(OWNER, ["cells/1", ...others]);
      await host.clock.advance(0);
      host.server.hold("parts");
      for (const key of others) {
        assert.equal(first.editPart(key, () => ({ values: [-1] })), true);
      }
      assert.equal(first.keepMine(id), true);
      assert.equal(first.getSnapshot().backupFull, true);
      assert.deepEqual(backupKeys(host, "cells/1"), [], "the kept value is in no backup");
      await host.clock.advance(PART_TAB_HEARTBEAT_MS);
      assert.equal(label(), "theirs", "nor is it stored");
      assert.deepEqual(second.getSnapshot().conflicts.map((each) => each.id), [id]);
    });

    test("without Web Locks, kept in a tab whose backup another tab took over while it slept, the value is saved", async () => {
      const host = createFakeHost({ locks: "none" });
      let held = 0;
      const throttled = createFakeHost({ peer: host, locks: "none", timerThrottleMs: () => held });
      const silent = await open(throttled, 3);
      silent.want(OWNER, ["cells/1"]);
      await host.clock.advance(0);
      host.server.editPart("board", "cells/1", () => ({ values: [1], label: "theirs" }));
      silent.editPart("cells/1", () => ({ values: [1], label: "mine" }));
      await silent.flush();
      const id = silent.getSnapshot().conflicts[0]?.id ?? "";
      held = 60_000;
      host.server.failNext("parts", { problem: "network" });
      silent.editPart("cells/1", (cells) => ({ ...(cells as Cells), values: [7] }));
      await silent.flush();
      assert.equal(backupKeys(host, "cells/1").length, 1, "the unsaved change is in the backup");
      await host.clock.advance(5_000);
      const other = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
      other.want(OWNER, ["cells/1"]);
      await host.clock.advance(PART_TAB_LEASE_MS + PART_TAB_HEARTBEAT_MS - 1_000);
      assert.equal(other.getSnapshot().restoredFromBackup, 1);
      assert.equal(silent.getSnapshot().status, "failed", "the silent store's timers have not run yet");
      assert.equal(silent.keepMine(id), true);
      held = 0;
      await host.clock.advance(3 * 60_000);
      const stored = (host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"];
      assert.deepEqual(stored, { values: [7], label: "mine" });
    });
  });

  test("take theirs drops the held value and saves nothing", async () => {
    const host = createFakeHost();
    const store = await open(host, 4);
    store.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", () => ({ values: [1], label: "theirs" }));
    store.editPart("cells/1", () => ({ values: [1], label: "mine" }));
    await store.flush();
    const [conflict] = store.getSnapshot().conflicts;
    assert.equal(store.takeTheirs(conflict?.id ?? ""), true);
    assert.equal(store.takeTheirs(conflict?.id ?? ""), false, "decided once");
    await store.flush();
    assert.deepEqual(store.getSnapshot().conflicts, []);
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
    assert.deepEqual((host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"], { values: [1], label: "theirs" });
  });

  test("a decision over a value I saved tells me who replaced what, and undo puts it back as a change of mine", async () => {
    const host = createFakeHost();
    const mira = await open(host, 4);
    mira.want(OWNER, ["cells/1"]);
    const adaHost = createFakeHost({ peer: host, user: { username: "ada", displayName: "Ada", administrator: false } });
    const ada = new PartsStore<Head, Cells>(fakeHostBridge(adaHost), FAKE_PROJECT_ID, "board");
    await ada.started;
    ada.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    const told: PartReplaced[] = [];
    mira.onReplaced((replaced) => told.push(replaced));
    mira.editPart("cells/1", () => ({ values: [1], label: "Mira's" }));
    ada.editPart("cells/1", () => ({ values: [1], label: "Ada's" }));
    await mira.flush();
    await ada.flush();
    const held = ada.getSnapshot().conflicts[0];
    assert.equal(ada.keepMine(held?.id ?? ""), true);
    await ada.flush();
    await mira.refresh();
    assert.deepEqual(told.map((each) => [each.key, each.path, each.mine, each.theirs, each.by?.displayName]), [["cells/1", ["label"], "Mira's", "Ada's", "Ada"]]);
    assert.equal(told[0]?.undo(), true);
    await mira.flush();
    const stored = (): unknown => (host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"];
    assert.deepEqual(stored(), { values: [1], label: "Mira's" });
    const adaTold: PartReplaced[] = [];
    ada.onReplaced((replaced) => adaTold.push(replaced));
    await ada.refresh();
    assert.deepEqual(adaTold, [], "an undo is no decision of its own");
  });

  test("the undo of a replaced value after a third change is held, not forced, read or not", async () => {
    for (const seen of [true, false]) {
      const host = createFakeHost();
      const mira = await open(host, 4);
      mira.want(OWNER, ["cells/1"]);
      const adaHost = createFakeHost({ peer: host, user: { username: "ada", displayName: "Ada", administrator: false } });
      const ada = new PartsStore<Head, Cells>(fakeHostBridge(adaHost), FAKE_PROJECT_ID, "board");
      await ada.started;
      ada.want(OWNER, ["cells/1"]);
      await host.clock.advance(0);
      const told: PartReplaced[] = [];
      mira.onReplaced((replaced) => told.push(replaced));
      mira.editPart("cells/1", () => ({ values: [1], label: "Mira's" }));
      ada.editPart("cells/1", () => ({ values: [1], label: "Ada's" }));
      await mira.flush();
      await ada.flush();
      ada.keepMine(ada.getSnapshot().conflicts[0]?.id ?? "");
      await ada.flush();
      await mira.refresh();
      host.server.editPart("board", "cells/1", () => ({ values: [1], label: "Cleo's" }));
      if (seen) {
        await mira.refresh();
      }
      told[0]?.undo();
      await mira.flush();
      assert.deepEqual((host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"], { values: [1], label: "Cleo's" }, `Cleo's value stays (${seen ? "read" : "not read yet"})`);
      assert.deepEqual(mira.getSnapshot().conflicts.map((each) => (each.discarded as Cells | undefined)?.label), ["Mira's"]);
    }
  });

  test("an ordinary save over my value, and a store's own resend, tell nobody", async () => {
    const host = createFakeHost();
    const mira = await open(host, 4);
    mira.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    const told: PartReplaced[] = [];
    mira.onReplaced((replaced) => told.push(replaced));
    mira.editPart("cells/1", () => ({ values: [1], label: "Mira's" }));
    await mira.flush();
    host.server.editPart("board", "cells/1", () => ({ values: [1], label: "Cleo's" }));
    await mira.refresh();
    assert.equal(told.length, 0);
    assert.equal(host.server.partSaves.every((save) => save.changes.saveId === undefined), true, "no decision, no id");
  });

  test("keep mine of a part someone removed creates it again with the person's version", async () => {
    const host = createFakeHost();
    const store = await open(host, 4);
    store.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", () => undefined);
    store.editPart("cells/1", () => ({ values: [11] }));
    await store.flush();
    const [conflict] = store.getSnapshot().conflicts;
    assert.equal(conflict?.kind, "removed-by-them");
    assert.equal(store.keepMine(conflict?.id ?? ""), true);
    await store.flush();
    assert.deepEqual((host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"], { values: [11] });
  });

  test("keeps a counter the server raised meanwhile when the local change is elsewhere in the head", () => {
    // A map's head: the server stamped two new objects (nextObjectId 7 to 9) while this person locked a layer.
    const base = { nextObjectId: 7, layers: [{ id: "a", locked: false }, { id: "b", locked: false }] };
    const mine = { nextObjectId: 7, layers: [{ id: "a", locked: true }, { id: "b", locked: false }] };
    const theirs = { nextObjectId: 9, layers: [{ id: "a", locked: false }, { id: "b", locked: false }] };
    const report = mergePartReport(base, mine, theirs);
    assert.deepEqual(report.value, { nextObjectId: 9, layers: [{ id: "a", locked: true }, { id: "b", locked: false }] });
    assert.equal(report.conflict, null);
  });
});

describe("refused parts", () => {
  test("sets aside a part the server refuses and saves every other one", async () => {
    const host = createFakeHost();
    const store = await open(host, 5);
    store.want(OWNER, ["cells/1", "cells/2", "cells/3", "cells/4"]);
    await host.clock.advance(0);
    host.server.refusePart("cells/2");
    for (const key of ["cells/1", "cells/2", "cells/3"]) {
      store.editPart(key, () => ({ values: [50] }));
    }
    store.editHead(() => ({ title: "Still saved" }));
    await store.flush();
    const whole = host.server.get("board")?.content as { head: Head; parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [50] });
    assert.deepEqual(whole.parts["cells/2"], { values: [2] });
    assert.deepEqual(whole.parts["cells/3"], { values: [50] });
    assert.deepEqual(whole.head, { title: "Still saved" });
    const snapshot = store.getSnapshot();
    assert.equal(snapshot.status, "rejected");
    assert.deepEqual([...snapshot.rejected.keys()], ["cells/2"]);
    assert.deepEqual(snapshot.dirtyKeys, ["cells/2"]);
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(backupKeys(host, "cells/2").length, 1);
    const before = host.server.partSaves.length;
    store.editPart("cells/4", () => ({ values: [4, 4] }));
    await store.flush();
    const sent = host.server.partSaves.slice(before).flatMap((save) => save.changes.parts.map((change) => change.key));
    assert.deepEqual(sent, ["cells/4"]);
  });

  test("sets aside a part larger than the server takes without sending it", async () => {
    const host = createFakeHost();
    const store = await open(host, 3);
    store.want(OWNER, ["cells/0", "cells/1"]);
    await host.clock.advance(0);
    store.editPart("cells/0", () => ({ values: [], label: "x".repeat(PART_LIMITS.maxPartBytes) }));
    store.editPart("cells/1", () => ({ values: [9] }));
    await store.flush();
    const sent = host.server.partSaves.flatMap((save) => save.changes.parts.map((change) => change.key));
    assert.deepEqual(sent, ["cells/1"]);
    assert.equal(store.getSnapshot().rejected.has("cells/0"), true);
  });
});

describe("reading", () => {
  test("asks again for the parts a read omitted to stay within its budget", async () => {
    const host = createFakeHost();
    const store = await open(host, 10);
    host.server.setReadBudget(40);
    const before = host.server.readCount;
    store.want(OWNER, Array.from({ length: 10 }, (_, index) => `cells/${index}`));
    await host.clock.advance(0);
    assert.equal(store.getSnapshot().parts.size, 10);
    assert.ok(host.server.readCount - before > 1);
  });

  test("pages through the index on a refresh", async () => {
    const host = createFakeHost();
    const store = await open(host, PART_LIMITS.maxIndexPage + 904);
    store.want(OWNER, ["cells/999"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/999", () => ({ values: [-999] }));
    await store.refresh();
    assert.deepEqual(store.getSnapshot().parts.get("cells/999"), { values: [-999] });
  });

  test("the fake index is paged by key", async () => {
    const host = createFakeHost();
    await open(host, 5);
    const bridge = fakeHostBridge(host);
    const first = await bridge.readPartIndex(FAKE_PROJECT_ID, "board", { limit: 2 });
    assert.equal(first.kind, "index");
    if (first.kind === "index") {
      assert.deepEqual(first.index.parts.map((part) => part.key), ["cells/0", "cells/1"]);
      assert.equal(first.index.next, "cells/1");
      const second = await bridge.readPartIndex(FAKE_PROJECT_ID, "board", { after: first.index.next ?? "", limit: 10 });
      assert.equal(second.kind === "index" ? second.index.next : "problem", null);
      assert.equal(second.kind === "index" ? second.index.parts.length : 0, 3);
    }
  });

  test("the fake keeps an unchanged part's revision and the version on a save that changes nothing", async () => {
    const host = createFakeHost();
    await open(host, 2);
    const bridge = fakeHostBridge(host);
    const saved = await bridge.savePartChanges(FAKE_PROJECT_ID, "board", {
      dataVersion: 1,
      parts: [{ key: "cells/0", content: { values: [0] }, baseRevision: 3 }],
    });
    assert.equal(saved.kind, "saved");
    if (saved.kind === "saved") {
      assert.equal(saved.saved.summary.version, 3);
      assert.equal(saved.saved.parts[0]?.revision, 3);
    }
  });
});

describe("tabs", () => {
  test("one writing tab per person: an open writing tab's backup is its own, and the tab that turns writer takes over what the other tab handed over", async () => {
    const host = createFakeHost();
    const first = await open(host, 3);
    // The first tab only reads while the second one writes.
    await first.setReading(true);
    const second = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await second.started;
    for (const store of [first, second]) {
      store.want(OWNER, ["cells/1"]);
    }
    await host.clock.advance(0);
    assert.equal(first.editPart("cells/1", () => ({ values: [9] })), false, "the reading tab refuses the edit");
    assert.equal(first.getSnapshot().readOnly, "otherTab");
    host.server.failNext("parts", { problem: "network" });
    second.editPart("cells/1", () => ({ values: [2, 2] }));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    await second.flush();
    assert.equal(backupKeys(host, "cells/1").length, 1);
    // While the second tab is open its backup is its own: a third tab that opens leaves it alone.
    const third = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await third.started;
    await third.setReading(true);
    assert.equal(third.getSnapshot().restoredFromBackup, 0);
    assert.equal(backupKeys(host, "cells/1").length, 1);
    // The person edits in the first tab instead: the second hands its unsaved change over and the first takes it.
    await second.setReading(true);
    assert.deepEqual(second.getSnapshot().dirtyKeys, [], "the change left the tab that reads now");
    assert.equal(backupKeys(host, "cells/1").length, 1, "it waits in the backup");
    await first.setReading(false);
    assert.equal(first.getSnapshot().readOnly, null);
    assert.equal(first.getSnapshot().restoredFromBackup, 1);
    assert.deepEqual(first.getSnapshot().parts.get("cells/1"), { values: [2, 2] });
    first.editPart("cells/1", () => ({ values: [1, 1] }));
    await first.flush();
    assert.deepEqual(backupKeys(host, "cells/1"), []);
    assert.deepEqual(first.getSnapshot().conflicts, []);
    assert.deepEqual(first.getSnapshot().dirtyKeys, []);
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [1, 1] });
    await second.refresh();
    assert.deepEqual(second.getSnapshot().parts.get("cells/1"), { values: [1, 1] }, "the reading tab follows");
  });

  test("a version the writing tab set aside is listed in the tab that writes next, once, and can be taken back there", async () => {
    const host = createFakeHost();
    const second = await open(host, 4);
    await second.setReading(true);
    const first = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await first.started;
    first.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", () => undefined);
    first.editPart("cells/1", () => ({ values: [11] }));
    await first.flush();
    assert.equal(first.getSnapshot().conflicts.length, 1);
    assert.deepEqual(second.getSnapshot().conflicts, []);
    await first.close();
    await second.setReading(false);
    assert.deepEqual(second.getSnapshot().conflicts, first.getSnapshot().conflicts);
    await second.setReading(true);
    await second.setReading(false);
    const [conflict, ...others] = second.getSnapshot().conflicts;
    assert.deepEqual(others, [], "listed once");
    second.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    assert.equal(second.keepMine(conflict?.id ?? ""), true);
    await second.flush();
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [11] });
  });

  test("a backup of a tab that is gone adds its changes to what an open tab changed elsewhere in the part", async () => {
    const host = createFakeHost();
    const first = await open(host, 3);
    const second = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await second.started;
    for (const store of [first, second]) {
      store.want(OWNER, ["cells/1"]);
    }
    await host.clock.advance(0);
    for (let failure = 0; failure < 4; failure++) {
      host.server.failNext("parts", { problem: "network" });
    }
    second.editPart("cells/1", (cells) => ({ values: cells?.values ?? [], label: "from the second tab" }));
    first.editPart("cells/1", () => ({ values: [5] }));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    await second.close();
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    await first.flush();
    assert.deepEqual(first.getSnapshot().parts.get("cells/1"), { values: [5], label: "from the second tab" });
    assert.deepEqual(first.getSnapshot().conflicts, []);
    const whole = host.server.get("board")?.content as { parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [5], label: "from the second tab" });
    assert.deepEqual(backupKeys(host, "cells/1"), []);
  });

  test("without Web Locks an open tab keeps its backup, and a closed tab's backup is taken over", async () => {
    const host = createFakeHost({ locks: "none" });
    const first = await open(host, 3);
    first.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    host.server.failNext("parts", { problem: "network" });
    first.editPart("cells/1", () => ({ values: [7] }));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(first.getSnapshot().status, "failed");
    const second = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await host.clock.advance(0);
    await second.started;
    // The first tab renews its sign of life, so however long the second waits, the backup is not its to take.
    for (let failure = 0; failure < 20; failure++) {
      host.server.failNext("parts", { problem: "network" });
    }
    await host.clock.advance(PART_TAB_LEASE_MS * 2);
    assert.equal(second.getSnapshot().restoredFromBackup, 0);
    assert.equal(backupKeys(host, "cells/1").length, 1);
  });
});

describe("a tab whose timers were held back", () => {
  test("without Web Locks it gives up the changes another tab took over meanwhile and saves none of them", async () => {
    const first = createFakeHost({ locks: "none" });
    // The page of the first store is hidden for long: the browser runs its timers once a minute at most.
    let held = 0;
    const throttled = createFakeHost({ peer: first, locks: "none", timerThrottleMs: () => held });
    const silent = await open(throttled, 3);
    silent.want(OWNER, ["cells/1"]);
    await first.clock.advance(0);
    held = 60_000;
    first.server.failNext("parts", { problem: "network" });
    silent.editPart("cells/1", () => ({ values: [7] }));
    await silent.flush();
    assert.equal(silent.getSnapshot().status, "failed");
    assert.equal(backupKeys(first, "cells/1").length, 1, "the unsaved change is in the backup");
    await first.clock.advance(5_000);
    // The second store sees the silent one's sign of life lapse and takes the backup over before its timers run.
    const other = new PartsStore<Head, Cells>(fakeHostBridge(first), FAKE_PROJECT_ID, "board");
    other.want(OWNER, ["cells/1"]);
    await first.clock.advance(PART_TAB_LEASE_MS + PART_TAB_HEARTBEAT_MS - 1_000);
    assert.equal(other.getSnapshot().restoredFromBackup, 1);
    assert.equal(silent.getSnapshot().status, "failed", "the silent store's timers have not run yet");
    const whole = (): Cells | undefined => (first.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"];
    assert.deepEqual(whole(), { values: [7] });
    // The person types on in the second tab; then the silent tab's held timers run.
    other.editPart("cells/1", () => ({ values: [8] }));
    await other.flush();
    held = 0;
    await first.clock.advance(2 * 60_000);
    assert.deepEqual(silent.getSnapshot().dirtyKeys, [], "the silent store shows the part clean");
    assert.deepEqual(silent.getSnapshot().conflicts, []);
    assert.deepEqual(whole(), { values: [8] }, "the change it gave up never goes over what the person typed later");
    await silent.refresh();
    assert.deepEqual(silent.getSnapshot().parts.get("cells/1"), { values: [8] });
  });
});

describe("a save without an answer", () => {
  test("the base to merge against takes the store's own sent values for known, place by place", () => {
    // Stored as sent: nothing on the server is news.
    assert.deepEqual(unansweredBase({ a: 1 }, [{ a: 2 }], { a: 2 }), { a: 2 });
    // Stored, then someone else added b: a is the store's own, b is news.
    assert.deepEqual(unansweredBase({ a: 1 }, [{ a: 2 }], { a: 2, b: 5 }), { a: 2 });
    // Not stored, and someone else changed a to another value: the known base stands.
    assert.deepEqual(unansweredBase({ a: 1 }, [{ a: 2 }], { a: 3 }), { a: 1 });
    // A removal that was stored.
    assert.equal(unansweredBase({ a: 1 }, [undefined], undefined), undefined);
    // A part created by the save, then extended by someone else.
    assert.deepEqual(unansweredBase(undefined, [{ a: 2 }], { a: 2, b: 5 }), { a: 2 });
    // Nothing sent matches: a part that did not exist still did not.
    assert.equal(unansweredBase(undefined, [{ a: 2 }], { a: 3 }), undefined);
    // Arrays count as a whole.
    assert.deepEqual(unansweredBase({ list: [1] }, [{ list: [1, 2] }], { list: [1, 2, 3] }), { list: [1] });
  });

  test("takes lists with ids element by element", () => {
    const a = { id: "a", name: "A" };
    const b = { id: "b", name: "B" };
    const c = { id: "c", name: "C" };
    // The save that removed a was stored, then someone else renamed b: only the name is news.
    assert.deepEqual(unansweredBase({ list: [a, b] }, [{ list: [b] }], { list: [{ ...b, name: "B2" }] }), { list: [b] });
    // The save that added c was stored in its place, then someone else removed b: that is news.
    assert.deepEqual(unansweredBase([a, b], [[a, c, b]], [a, c]), [a, c, b]);
    // Nothing was stored: the known base stands, with what the other one added left as news.
    assert.deepEqual(unansweredBase([a, b], [[b]], [a, b, c]), [a, b]);
    // The save's order was stored and an element renamed.
    assert.deepEqual(unansweredBase([a, b, c], [[c, a, b]], [c, { ...a, name: "A2" }, b]), [c, a, b]);
  });

  /**
   * Opens a store whose first save is stored without its answer arriving.
   *
   * @param host - the host
   * @param head - the stored head
   * @returns the store, with the head and the part "cells/0" loaded
   */
  async function openLosingOneAnswer(host: FakeHost, head: unknown): Promise<PartsStore<Record<string, unknown>, Cells>> {
    host.server.add({ id: "board", module: "acme.board", type: "board", content: { ...board(1), head }, parted: true, version: 3 });
    const real = fakeHostBridge(host);
    let isLost = false;
    const store = new PartsStore<Record<string, unknown>, Cells>({
      ...real,
      savePartChanges: async (...request) => {
        const answer = await real.savePartChanges(...request);
        if (isLost) {
          return answer;
        }
        isLost = true;
        return { kind: "problem", problem: "network", status: 0, message: "offline" };
      },
    }, FAKE_PROJECT_ID, "board");
    await host.clock.advance(0);
    await store.started;
    store.want(OWNER, ["cells/0"]);
    await host.clock.advance(0);
    return store;
  }

  /**
   * Returns the content the server holds.
   *
   * @param host - the host
   * @returns the head and the parts
   */
  function storedIn(host: FakeHost): { readonly head: unknown; readonly parts: Readonly<Record<string, Cells>> } {
    return host.server.get("board")?.content as { readonly head: unknown; readonly parts: Readonly<Record<string, Cells>> };
  }

  test("what the person undoes after it is undone on the server, also when they leave at once", async () => {
    const host = createFakeHost();
    const store = await openLosingOneAnswer(host, { title: "Board" });
    store.editHead((head) => ({ ...head, title: "City" }));
    store.editPart("cells/0", () => ({ values: [9] }));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(storedIn(host), { head: { title: "City" }, parts: { "cells/0": { values: [9] } } }, "the server stored the save");
    store.editHead((head) => ({ ...head, title: "Board" }));
    store.editPart("cells/0", () => ({ values: [0] }));
    assert.notEqual(store.getSnapshot().status, "saved");
    await store.close();
    assert.deepEqual(storedIn(host), board(1));
  });

  test("what the person undoes after it is undone in the next visit when the page ends before it can be saved", async () => {
    const host = createFakeHost();
    const store = await openLosingOneAnswer(host, { title: "Board" });
    store.editHead((head) => ({ ...head, title: "City" }));
    store.editPart("cells/0", () => ({ values: [9] }));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    store.editHead((head) => ({ ...head, title: "Board" }));
    store.editPart("cells/0", () => ({ values: [0] }));
    host.server.failNext("parts", { problem: "network" });
    await store.close();
    assert.deepEqual(storedIn(host), { head: { title: "City" }, parts: { "cells/0": { values: [9] } } }, "the undo reached no server yet");
    const next = new PartsStore<Head, Cells>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await next.started;
    await next.flush();
    assert.deepEqual(storedIn(host), board(1));
    assert.deepEqual(next.getSnapshot().conflicts, []);
    await next.close();
    assert.deepEqual(backupKeys(host), []);
  });

  test("a new change is backed up before undone ones when not all of them fit", async () => {
    const host = createFakeHost();
    const store = await open(host, PART_BACKUP_LIMITS.maxParts + 1);
    const keys = Array.from({ length: PART_BACKUP_LIMITS.maxParts + 1 }, (_, index) => `cells/${index}`).sort();
    const last = keys.at(-1) as string;
    store.want(OWNER, keys);
    await host.clock.advance(0);
    const before = new Map(store.getSnapshot().parts);
    host.server.hold("parts");
    for (const key of keys.slice(0, -1)) {
      store.editPart(key, () => ({ values: [-1] }));
    }
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    for (const key of keys.slice(0, -1)) {
      store.editPart(key, () => before.get(key));
    }
    store.editPart(last, () => ({ values: [-2] }));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(backupKeys(host, last).length, 1);
    assert.equal(backupKeys(host).length, PART_BACKUP_LIMITS.maxParts);
    assert.equal(store.getSnapshot().backupFull, true);
  });

  test("undoing a move brings no layer back that somebody else deleted meanwhile", async () => {
    const host = createFakeHost();
    const layers = [{ id: "houses", layers: [{ id: "doors" }] }, { id: "sky" }];
    const store = await openLosingOneAnswer(host, { layers });
    store.editHead((head) => ({ ...head, layers: [{ id: "houses", layers: [{ id: "doors" }, { id: "sky" }] }] }));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    host.server.editPart("board", "@head", () => ({ layers: [layers[0]] }));
    store.editHead((head) => ({ ...head, layers }));
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.deepEqual(storedIn(host).head, { layers: [layers[0]] });
    assert.deepEqual(store.getSnapshot().head, storedIn(host).head);
    await store.close();
  });
});

describe("turning a reading tab while a save is under way", () => {
  test("backs the newest change up at once, before the save is answered", async () => {
    const host = createFakeHost();
    const store = await open(host, 1);
    store.editHead(() => ({ title: "City" }));
    const release = host.server.hold("parts");
    const saving = store.flush();
    await host.clock.advance(0);
    store.editHead(() => ({ title: "Town" }));
    const turning = store.setReading(true);
    const backups = Array.from({ length: host.storage?.length ?? 0 }, (_, index) => host.storage?.key(index) ?? "")
      .filter((key) => key.startsWith(`${PART_BACKUP_KEY_PREFIX}:`) && key.endsWith(HEAD_CONFLICT));
    assert.equal(backups.length, 1);
    assert.deepEqual((JSON.parse(host.storage?.getItem(backups[0] ?? "") ?? "null") as { readonly mine: Head }).mine, { title: "Town" });
    release();
    await host.clock.advance(0);
    await Promise.all([saving, turning]);
    await store.close();
  });
});

describe("the saved writes the tabs of a person share", () => {
  test("a damaged list is replaced, and the list keeps only the latest writes", async () => {
    const host = createFakeHost();
    const store = await open(host, 300);
    for (let index = 0; index < 300; index += 100) {
      store.want(Symbol("view"), Array.from({ length: 100 }, (_, offset) => `cells/${String(index + offset)}`));
    }
    await host.clock.advance(0);
    const storageKey = "parison.parts.saved.v2:mira:board";
    host.storage?.setItem(storageKey, "{damaged");
    for (let index = 0; index < 300; index++) {
      assert.equal(store.editPart(`cells/${String(index)}`, () => ({ values: [index + 1000] })), true);
    }
    await store.flush();
    const shared = JSON.parse(host.storage?.getItem(storageKey) ?? "null") as readonly { readonly key: string }[];
    assert.equal(shared.length, 256);
    assert.equal(new Set(shared.map(({ key }) => key)).size, 256);
    assert.equal(store.getSnapshot().status, "saved");
    await store.close();
  });
});

describe("what the saved writes keep of a value", () => {
  test("never the value itself, however short", async () => {
    const host = createFakeHost();
    const store = await open(host, 2);
    store.want(Symbol("view"), ["cells/0"]);
    await host.clock.advance(0);
    assert.equal(store.editPart("cells/0", () => ({ values: [4242] })), true);
    await store.flush();
    const kept = host.storage?.getItem("parison.parts.saved.v2:mira:board") ?? "";
    assert.notEqual(kept, "");
    assert.equal(kept.includes("4242"), false);
    await store.close();
  });
});

describe("returning to a document left during its last save", () => {
  /** A board left while its save is held. */
  interface Left {
    /** The host. */
    readonly host: FakeHost;
    /** The bridge a view gets that opens the board now. */
    readonly bridge: HostBridge;
    /** The store the person left. */
    readonly former: PartsStore;
    /** Settles when that store is closed, or the person came back to it. */
    readonly closing: Promise<void>;
    /** Lets the save go on to the server, or fail before it. */
    readonly release: (fails?: boolean) => void;
    /** How the store that was left reads which parts changed from now on. */
    readonly reads: Reads;
  }

  /** How reads of the part index go. */
  interface Reads {
    /** Whether they fail. */
    fail: boolean;
    /** What each of them waits for before it reads. */
    wait: Promise<void>;
    /** How many were asked for. */
    count: number;
  }

  /**
   * Holds the reads of the part index.
   *
   * @param reads - the reads
   * @returns a function that lets the reads held by this call go on
   */
  function holdReads(reads: Reads): () => void {
    let go: () => void = () => undefined;
    reads.wait = new Promise((resolve) => {
      go = resolve;
    });
    return go;
  }

  /**
   * Names the board "City" and leaves it while the save is held.
   *
   * @returns the board
   */
  async function leave(): Promise<Left> {
    const host = createFakeHost();
    const real = fakeHostBridge(host);
    let release: Left["release"] = () => undefined;
    const held = new Promise<boolean>((resolve) => {
      release = (fails = false) => {
        resolve(fails);
      };
    });
    let isFirst = true;
    const reads: Reads = { fail: false, wait: Promise.resolve(), count: 0 };
    host.server.add({ id: "board", module: "acme.board", type: "board", content: board(1), parted: true, version: 3 });
    const former = PartsStore.open({
      ...real,
      readPartIndex: async (...request) => {
        reads.count++;
        const { fail, wait } = reads;
        await wait;
        return fail ? { kind: "problem", problem: "network", status: 0, message: "offline" } : real.readPartIndex(...request);
      },
      savePartChanges: async (...request) => {
        if (isFirst) {
          isFirst = false;
          if (await held) {
            return { kind: "problem", problem: "network", status: 0, message: "offline" };
          }
        }
        return real.savePartChanges(...request);
      },
    }, FAKE_PROJECT_ID, "board");
    await host.clock.advance(0);
    former.editHead(() => ({ title: "City" }));
    const closing = former.close();
    await host.clock.advance(0);
    return { host, bridge: { ...real }, former, closing, release, reads };
  }

  /**
   * Returns the stored title.
   *
   * @param host - the host
   * @returns the title
   */
  function titleIn(host: FakeHost): string {
    return (host.server.get("board")?.content as { readonly head: Head }).head.title;
  }

  for (const fails of [false, true]) {
    for (const title of ["Town", "Board"]) {
      test(`${title === "Board" ? "an undo" : "a new change"} is stored when that save ${fails ? "fails" : "is stored"}`, async () => {
        const { host, bridge, release, closing } = await leave();
        const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
        await host.clock.advance(0);
        assert.deepEqual(store.getSnapshot().head, { title: "City" }, "the person sees what they did before they left");
        assert.equal(store.editHead(() => ({ title })), true);
        release(fails);
        await closing;
        await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
        assert.equal(titleIn(host), title);
        assert.deepEqual(store.getSnapshot().conflicts, []);
        await store.close();
      });
    }
  }

  test("a person who leaves once more before that save ends has the store closed then", async () => {
    const { host, bridge, former, closing, release } = await leave();
    const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
    assert.equal(store, former);
    await host.clock.advance(0);
    store.editHead(() => ({ title: "Town" }));
    const again = store.close();
    release();
    await host.clock.advance(0);
    await Promise.all([closing, again]);
    assert.equal(titleIn(host), "Town");
    assert.notEqual(PartsStore.open(bridge, FAKE_PROJECT_ID, "board"), former, "a closed store is never opened again");
  });

  test("a tab coordination that names this tab the writer does not end the wait for a slow read", async () => {
    const { host, bridge, release, closing, reads } = await leave();
    const go = holdReads(reads);
    const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
    void store.setReading(false);
    host.server.edit("board", (content) => ({ ...(content as object), head: { title: "Ben's" } }));
    release(true);
    await host.clock.advance(0);
    assert.equal(store.editHead(() => ({ title: "too early" })), false);
    assert.equal(store.getSnapshot().status, "loading");
    assert.equal(store.getSnapshot().readOnly, null, "no other tab writes the document");
    go();
    await host.clock.advance(0);
    assert.deepEqual(store.getSnapshot().head, { title: "Ben's" });
    assert.deepEqual(store.getSnapshot().conflicts.map((each) => each.discarded), [{ title: "City" }]);
    assert.equal(store.editHead(() => ({ title: "Town" })), true);
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    await closing;
    assert.equal(titleIn(host), "Town");
    await store.close();
  });

  test("reads that fail are tried again, still without an edit, until one succeeds", async () => {
    const { host, bridge, release, closing, reads } = await leave();
    reads.fail = true;
    const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
    void store.setReading(false);
    release(true);
    await host.clock.advance(DOCUMENT_TIMING.retryFirstMs * 2);
    assert.equal(store.getSnapshot().status, "loading");
    assert.equal(store.editHead(() => ({ title: "too early" })), false);
    reads.fail = false;
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(store.editHead(() => ({ title: "Town" })), true);
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    await closing;
    assert.equal(titleIn(host), "Town");
    await store.close();
  });

  for (const fails of [false, true]) {
    test(`what is unsent is stored although no read ever succeeds, when the save under way ${fails ? "fails" : "is stored"}`, async () => {
      const { host, bridge, former, release, closing, reads } = await leave();
      const back = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
      await host.clock.advance(0);
      back.editHead(() => ({ title: "Town" }));
      const again = back.close();
      await host.clock.advance(0);
      reads.fail = true;
      assert.equal(PartsStore.open(bridge, FAKE_PROJECT_ID, "board"), former);
      void former.setReading(false);
      release(fails);
      await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 2);
      await Promise.all([closing, again]);
      assert.equal(former.getSnapshot().status, "loading");
      assert.equal(titleIn(host), "Town");
      assert.deepEqual(former.getSnapshot().dirtyKeys, []);
      await former.close();
    });

    test(`a person who returns and leaves before the read ends has everything stored, when the save under way ${fails ? "fails" : "is stored"}`, async () => {
      const { host, bridge, former, release, closing, reads } = await leave();
      const back = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
      await host.clock.advance(0);
      back.editHead(() => ({ title: "Town" }));
      const again = back.close();
      const go = holdReads(reads);
      assert.equal(PartsStore.open(bridge, FAKE_PROJECT_ID, "board"), former);
      void former.setReading(false);
      const last = former.close();
      release(fails);
      await host.clock.advance(0);
      await Promise.all([closing, again, last]);
      if (fails) {
        // The last attempt was the one that failed: what it could not store waits in the backup of a closed tab.
        const next = PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
        assert.notEqual(next, former);
        await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
        assert.equal(titleIn(host), "Town");
        await next.close();
      } else {
        assert.equal(titleIn(host), "Town");
      }
      go();
      await host.clock.advance(0);
    });
  }

  test("a read begun at an earlier return does not let the person edit after a later one", async () => {
    const { host, bridge, former, release, closing, reads } = await leave();
    const first = holdReads(reads);
    assert.equal(PartsStore.open(bridge, FAKE_PROJECT_ID, "board"), former);
    const again = former.close();
    const second = holdReads(reads);
    assert.equal(PartsStore.open(bridge, FAKE_PROJECT_ID, "board"), former, "the save under way keeps the store");
    first();
    await host.clock.advance(0);
    assert.equal(former.getSnapshot().status, "loading");
    assert.equal(former.editHead(() => ({ title: "too early" })), false);
    second();
    release();
    await host.clock.advance(0);
    assert.equal(former.editHead(() => ({ title: "Town" })), true);
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    await Promise.all([closing, again]);
    assert.equal(titleIn(host), "Town");
    await former.close();
  });

  test("a tab that turns reading while it waits for the read hands its unsaved changes over", async () => {
    const { host, bridge, former, release, closing, reads } = await leave();
    const go = holdReads(reads);
    PartsStore.open(bridge, FAKE_PROJECT_ID, "board");
    const reading = former.setReading(true);
    release(true);
    go();
    await host.clock.advance(0);
    await Promise.all([closing, reading]);
    assert.equal(former.getSnapshot().readOnly, "otherTab");
    const writer = new PartsStore(bridge, FAKE_PROJECT_ID, "board");
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(titleIn(host), "City");
    await Promise.all([writer.close(), former.close()]);
  });

  test("a person who returns sees what another person stored meanwhile, and the late answer does not undo it", async () => {
    const host = createFakeHost();
    const real = fakeHostBridge(host);
    host.server.add({ id: "board", module: "acme.board", type: "board", content: board(2), parted: true, version: 3 });
    let answer: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      answer = resolve;
    });
    let isFirst = true;
    const bridge: HostBridge = {
      ...real,
      savePartChanges: async (...request) => {
        const result = await real.savePartChanges(...request);
        if (isFirst) {
          isFirst = false;
          await held;
        }
        return result;
      },
    };
    const ada = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as PartsStore<Head, Cells>;
    await host.clock.advance(0);
    ada.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    ada.editPart("cells/1", () => ({ values: [1], label: "Ada's" }));
    const closing = ada.close();
    await host.clock.advance(0);
    host.server.editPart("board", "cells/1", () => ({ values: [1], label: "Ben's" }));
    const back = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as PartsStore<Head, Cells>;
    assert.equal(back, ada);
    assert.equal(back.getSnapshot().status, "loading", "no edit before what happened meanwhile is read");
    assert.equal(back.editPart("cells/1", () => ({ values: [1], label: "too early" })), false);
    await host.clock.advance(0);
    answer();
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    await closing;
    const stored = (host.server.get("board")?.content as { parts: Record<string, Cells> }).parts["cells/1"];
    assert.equal(stored?.label, "Ben's");
    assert.equal(back.getSnapshot().parts.get("cells/1")?.label, "Ben's", "the page shows what is stored");
    assert.deepEqual(back.getSnapshot().conflicts.map((each) => (each.discarded as Cells | undefined)?.label), ["Ada's"], "what was set aside is listed");
    await back.close();
  });

  test("another tab, document or project never gets the store that was left", async () => {
    const { host, bridge, former, release, closing } = await leave();
    const others = [
      PartsStore.open(fakeHostBridge(createFakeHost({ peer: host })), FAKE_PROJECT_ID, "board"),
      PartsStore.open(bridge, FAKE_PROJECT_ID, "other"),
      PartsStore.open(bridge, "elsewhere", "board"),
      PartsStore.open({ ...bridge, currentUser: () => ({ username: "noah", displayName: "Noah", administrator: false }) }, FAKE_PROJECT_ID, "board"),
    ];
    assert.equal(others.includes(former), false);
    release();
    await host.clock.advance(0);
    await closing;
    await Promise.all(others.map((store) => store.close()));
  });
});

describe("restore", () => {
  test("restores a part and the head as they were at a time", async () => {
    const host = createFakeHost();
    const store = await open(host, 3);
    store.want(OWNER, ["cells/1"]);
    await host.clock.advance(0);
    const then = new Date(host.clock.now()).toISOString();
    await host.clock.advance(1000);
    store.editPart("cells/1", () => ({ values: [100] }));
    store.editHead(() => ({ title: "Later" }));
    await store.flush();
    assert.equal(await store.restore(then, "cells/1"), true);
    assert.deepEqual(store.getSnapshot().parts.get("cells/1"), { values: [1] });
    assert.deepEqual(store.getSnapshot().head, { title: "Later" });
    assert.equal(await store.restore(then, HEAD_CONFLICT), true);
    assert.deepEqual(store.getSnapshot().head, { title: "Board" });
    const whole = host.server.get("board")?.content as { head: Head; parts: Record<string, Cells> };
    assert.deepEqual(whole.parts["cells/1"], { values: [1] });
    assert.deepEqual(whole.head, { title: "Board" });
    assert.deepEqual(store.getSnapshot().dirtyKeys, []);
  });

  test("reports a refused restore without failing the store", async () => {
    const host = createFakeHost();
    const store = await open(host, 1);
    assert.equal(await store.restore("not a time"), false);
    assert.notEqual(store.getSnapshot().message, null);
    assert.equal(store.getSnapshot().readOnly, null);
  });
});
