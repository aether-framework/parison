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
 * Scenario tests of the document store and its registry against the fake host: the save loop, every row of the
 * problem table, merges and their notices, review, undo around others' changes, revert, backups across data versions,
 * two tabs, re-reads and a timing measurement on a large document.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test, type TestContext } from "node:test";

import type { ContentProblem, DocumentHandle, JsonPath, SaveState } from "../../contracts/document.ts";
import type { DocumentStore, DocumentStoreRegistry, HostBridge } from "../../contracts/host.ts";
import { BACKUP_KEY_PREFIX, DOCUMENT_TIMING, type DocumentBackup } from "../../contracts/protocol.ts";
import type { FakeHost, FakeHostOptions } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { patience } from "../../testing/patience.ts";
import { backupKey, readBackups } from "./backup.ts";
import { REQUEST_TIMEOUT_MS } from "./store.ts";

/** An entry of the test documents. */
interface Entry {
  readonly id: string;
  readonly key: string;
  readonly text: string;
}

/** The test document. */
interface Table {
  readonly title: string;
  readonly entries: readonly Entry[];
  readonly tags?: readonly string[];
  readonly order?: readonly string[];
  readonly rows?: readonly { readonly v: string }[];
  readonly shapes?: readonly { readonly n: number; readonly x: number }[];
  readonly notes?: readonly { readonly id: string; readonly text: string }[] | null;
}

/**
 * Names a place the way a module would.
 *
 * @param path - the place
 * @param table - the content
 * @returns the name
 */
function describePlace(path: JsonPath, table: Table): string {
  const segment = path[1];
  if (path[0] === "entries" && typeof segment === "object") {
    const entry = table.entries.find((candidate) => candidate.id === segment.id);
    return path.length > 2 ? `${entry?.key ?? segment.id} · ${String(path[2])}` : (entry?.key ?? String(segment.id));
  }
  return path.join(".");
}

/**
 * Finds duplicate keys, the rule a merge of two insertions can break.
 *
 * @param table - the content
 * @returns the problems
 */
function duplicateKeys(table: Table): readonly ContentProblem[] {
  const seen = new Set<string>();
  const problems: ContentProblem[] = [];
  for (const entry of table.entries) {
    if (seen.has(entry.key)) {
      problems.push({ path: ["entries", { id: entry.id }, "key"], message: `Duplicate key ${entry.key}` });
    }
    seen.add(entry.key);
  }
  return problems;
}

/** The test document type. */
const TABLE = documentType<Table>("acme.notes", "table", {
  describe: (path, table) => describePlace(path, table),
  validate: (table) => duplicateKeys(table),
  describeChange: (path, current, mine) => (path[0] === "order" ? `puts ${String(mine)} in place of ${String(current)}` : undefined),
  matchArray: (path) =>
    path.length === 1 && path[0] === "rows"
      ? "index"
      : path.length === 1 && path[0] === "shapes"
        ? { key: "n", renumber: (element, taken) => ({ ...(element as object), n: Math.max(0, ...[...taken].map(Number)) + 1 }) }
        : undefined,
});

/** The project of every test document. */
const PROJECT = "project-1";

/** The content every test starts with. */
const INITIAL: Table = {
  title: "Menu",
  entries: [
    { id: "e1", key: "menu.start", text: "Start" },
    { id: "e2", key: "menu.quit", text: "Quit" },
  ],
};

/**
 * One store against a fake host.
 */
interface Fixture {
  readonly host: FakeHost;
  readonly bridge: HostBridge;
  readonly registry: DocumentStoreRegistry;
  readonly store: DocumentStore;
  readonly id: string;
  handle(): DocumentHandle<Table>;
  state(): SaveState;
  change(update: (table: Table) => Table, options?: { readonly label?: string; readonly coalesce?: string }): void;
}

/**
 * Opens a store for a fresh document.
 *
 * @param options - the host's options
 * @param bridgeOverride - changes to the bridge, such as counting requests
 * @param content - what the document holds
 * @returns the fixture
 */
function open(options: FakeHostOptions = {}, bridgeOverride: (bridge: HostBridge) => HostBridge = (bridge) => bridge, content = INITIAL): Fixture {
  const host = createFakeHost(options);
  const read = host.server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content });
  return attach(host, bridgeOverride(fakeHostBridge(host)), read.summary.id);
}

/**
 * Opens a store for an existing document of a host, as a page load would.
 *
 * @param host - the host
 * @param bridge - the bridge
 * @param id - the document
 * @returns the fixture
 */
function attach(host: FakeHost, bridge: HostBridge, id: string): Fixture {
  const registry = createDocumentStoreRegistry(bridge);
  const read = host.server.get(id);
  assert.ok(read !== null);
  const store = registry.open(PROJECT, read, TABLE as never);
  const handle = (): DocumentHandle<Table> => store.getSnapshot().handle as DocumentHandle<Table>;
  return {
    host,
    bridge,
    registry,
    store,
    id,
    handle,
    state: () => handle().saveState,
    change: (update, changeOptions) => handle().change(update, changeOptions),
  };
}

/**
 * Renames an entry's text.
 *
 * @param id - the entry
 * @param text - the new text
 * @returns the update
 */
function setText(id: string, text: string): (table: Table) => Table {
  return (table) => ({ ...table, entries: table.entries.map((entry) => (entry.id === id ? { ...entry, text } : entry)) });
}

/**
 * Changes the title.
 *
 * @param title - the new title
 * @returns the update
 */
function setTitle(title: string): (table: Table) => Table {
  return (table) => ({ ...table, title });
}

/**
 * Returns the content the fake server holds.
 *
 * @param fixture - the fixture
 * @returns the content
 */
function serverContent(fixture: Fixture): Table {
  return fixture.host.server.get(fixture.id)?.content as Table;
}

describe("saving", () => {
  test("saves after the quiet pause and not before", async () => {
    const fixture = open();
    fixture.change(setTitle("A"));
    assert.deepEqual(fixture.state(), { status: "pending" });
    assert.equal(fixture.handle().dirty, true);
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs - 1);
    assert.equal(fixture.host.server.saves.length, 0);
    await fixture.host.clock.advance(1);
    assert.equal(fixture.host.server.saves.length, 1);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(fixture.handle().dirty, false);
    assert.equal(serverContent(fixture).title, "A");
    assert.equal(fixture.host.savedSummaries.length, 1);
    assert.equal(fixture.host.savedSummaries[0]?.version, 1);
  });

  test("saves at the latest after the maximum delay, however long the typing goes on", async () => {
    const fixture = open();
    for (let step = 0; step < 10; step++) {
      fixture.change(setTitle(`T${step}`));
      await fixture.host.clock.advance(500);
    }
    assert.equal(fixture.host.server.saves.length, 1);
    assert.equal(fixture.host.server.saves[0]?.at, 1_767_225_600_000 + DOCUMENT_TIMING.maxDelayMs);
  });

  test("keeps one save in flight and sends the changes made meanwhile after it", async () => {
    let inFlight = 0;
    let most = 0;
    const fixture = open({}, (bridge) => ({
      ...bridge,
      saveContent: async (...args: Parameters<HostBridge["saveContent"]>) => {
        inFlight++;
        most = Math.max(most, inFlight);
        try {
          return await bridge.saveContent(...args);
        } finally {
          inFlight--;
        }
      },
    }));
    const release = fixture.host.server.hold("save");
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.state(), { status: "saving" });
    fixture.change(setText("e1", "Begin"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(inFlight, 1);
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(most, 1);
    assert.deepEqual(
      fixture.host.server.saves.map((save) => [save.version, (save.content as Table).title, (save.content as Table).entries[0]?.text]),
      [
        [0, "A", "Start"],
        [1, "A", "Begin"],
      ],
    );
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("flush saves at once and resolves to the state after the attempt", async () => {
    const fixture = open();
    assert.deepEqual(await fixture.handle().flush(), { status: "saved" });
    fixture.change(setTitle("A"));
    assert.deepEqual(await fixture.handle().flush(), { status: "saved" });
    assert.equal(fixture.host.server.saves.length, 1);
    fixture.host.server.failNext("save", { problem: "network" });
    fixture.change(setTitle("B"));
    const state = await fixture.handle().flush();
    assert.equal(state.status, "failed");
  });

  test("the parts' save state shows in the header, Retry saves the parts again, and a closing parts store never overwrites a newer one", async () => {
    const fixture = open();
    let flushes = 0;
    const older = { generation: 1, flush: (): Promise<void> => Promise.resolve() };
    const newer = {
      generation: 2,
      flush: (): Promise<void> => {
        flushes += 1;
        return Promise.resolve();
      },
    };
    fixture.store.reportPartsSaveState?.({ status: "failed", message: "network", retryable: true }, older);
    fixture.store.reportPartsSaveState?.({ status: "pending" }, newer);
    fixture.store.reportPartsSaveState?.(null, older);
    assert.equal(fixture.state().status, "pending", "the older store's close leaves the newer store's state");
    fixture.store.reportPartsSaveState?.({ status: "failed", message: "network", retryable: true }, newer);
    assert.equal(fixture.state().status, "failed");
    await fixture.handle().flush();
    assert.equal(flushes, 1, "Retry saves the parts, not only the head");
  });

  test("ignores a change that returns the content itself", () => {
    const fixture = open();
    fixture.change((table) => table);
    assert.equal(fixture.handle().dirty, false);
    assert.equal(fixture.handle().history.canUndo, false);
  });

  test("saves when the page is hidden", async () => {
    const fixture = open();
    fixture.change(setTitle("A"));
    fixture.host.emitActivity("hidden");
    await fixture.host.clock.advance(0);
    assert.equal(fixture.host.server.saves.length, 1);
  });
});

describe("the problem table", () => {
  test("version-conflict: re-reads, merges, and saves again", async () => {
    const fixture = open();
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: [...(content as Table).entries, { id: "e3", key: "menu.load", text: "Load" }] }));
    fixture.change(setTitle("Mira's title"));
    await fixture.handle().flush();
    assert.deepEqual(
      fixture.host.server.saves.map((save) => save.problem),
      ["version-conflict", null],
    );
    const stored = serverContent(fixture);
    assert.equal(stored.title, "Mira's title");
    assert.deepEqual(
      stored.entries.map((entry) => entry.id),
      ["e1", "e2", "e3"],
    );
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.deepEqual(fixture.host.toasts, []);
  });

  test("data-version: no merge, a backup, read-only moduleUpdated", async () => {
    const fixture = open();
    fixture.change(setTitle("Mine"));
    fixture.host.server.upgrade(fixture.id, 2, (content) => ({ ...(content as Table), title: "Migrated" }));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "readOnly", reason: "moduleUpdated", message: null });
    assert.equal(fixture.handle().canEdit, false);
    assert.equal(fixture.handle().content.title, "Mine");
    const [backup] = storedBackups(fixture.host, fixture.id);
    assert.equal(backup?.dataVersion, 1);
    assert.equal(backup?.reason, "moduleUpdated");
    assert.equal((backup?.mine as Table).title, "Mine");
    fixture.change(setTitle("Ignored"));
    assert.equal(fixture.handle().content.title, "Mine");
  });

  test("data-version on a re-read: never merged", async () => {
    const fixture = open();
    fixture.host.server.upgrade(fixture.id, 2, (content) => ({ ...(content as Table), title: "Migrated" }));
    await fixture.store.refresh();
    assert.equal(fixture.state().status, "readOnly");
    assert.equal(fixture.handle().content.title, "Menu");
  });

  test("migration-failed: read-only moduleUnavailable with the server's detail", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "migration-failed", message: "Fix 3 failed" });
    fixture.change(setTitle("A"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "readOnly", reason: "moduleUnavailable", message: "Fix 3 failed" });
    assert.equal(storedBackups(fixture.host, fixture.id).length, 1);
  });

  test("module-missing: read-only moduleUnavailable and a backup", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "module-missing", message: "Not installed" });
    fixture.change(setTitle("A"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "readOnly", reason: "moduleUnavailable", message: "Not installed" });
    assert.equal(storedBackups(fixture.host, fixture.id).length, 1);
  });

  test("422 without a merge: failed, not retried, the local content kept", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "rejected", message: "Key too long" });
    fixture.change(setTitle("A"));
    const state = await fixture.handle().flush();
    assert.deepEqual(state, { status: "failed", message: "The server refused the changes: Key too long", retryable: false });
    assert.equal(fixture.handle().content.title, "A");
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(fixture.host.server.saves.length, 1);
    fixture.change(setTitle("B"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("422 for an own change that breaks a rule of the type: review names the place, and repairing it saves", async () => {
    const fixture = open();
    const setKey = (id: string, key: string) => (table: Table): Table => ({ ...table, entries: table.entries.map((entry) => (entry.id === id ? { ...entry, key } : entry)) });
    fixture.host.server.failNext("save", { problem: "rejected", message: "Duplicate key" });
    fixture.change(setKey("e2", "menu.start"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "review" });
    assert.deepEqual(fixture.store.getSnapshot().review, { problems: [{ path: ["entries", { id: "e2" }, "key"], message: "Duplicate key menu.start" }], rejection: "Duplicate key" });
    fixture.change(setKey("e2", "menu.end"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).entries[1]?.key, "menu.end");
  });

  test("422 after a merge: review with the server's reason, a change sends again, and take theirs", async () => {
    const fixture = open();
    fixture.host.server.edit(fixture.id, setText("e2", "Exit") as (content: unknown) => unknown);
    fixture.host.server.failNext("save", { problem: "version-conflict" });
    fixture.host.server.failNext("save", { problem: "rejected", message: "Rejected after merge" });
    fixture.host.server.failNext("save", { problem: "rejected", message: "Still rejected" });
    fixture.change(setTitle("A"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "review" });
    assert.deepEqual(fixture.store.getSnapshot().review, { problems: [], rejection: "Rejected after merge" });
    // A change may meet the server's reason, so it ends the review and is sent once more; autosave never stays paused.
    fixture.change(setTitle("B"));
    assert.deepEqual(fixture.state(), { status: "pending" });
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.store.getSnapshot().review, { problems: [], rejection: "Still rejected" });
    fixture.store.takeTheirs();
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(fixture.handle().content.title, "Menu");
    assert.equal(fixture.handle().content.entries[1]?.text, "Exit");
  });

  test("401: signed out, kept in memory and backed up, resumed after signing in", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "unauthenticated" });
    fixture.change(setTitle("A"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "signedOut" });
    assert.equal(fixture.handle().canEdit, true);
    assert.equal(fixture.host.sessionExpiredCount, 1);
    assert.equal(storedBackups(fixture.host, fixture.id).length, 1);
    fixture.change(setTitle("B"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.host.server.saves.length, 1);
    fixture.registry.resume();
    await fixture.host.clock.advance(0);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).title, "B");
  });

  test("403 with an expired token: failed and still editable, permissions refreshed, retried", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "forbidden" });
    fixture.change(setTitle("A"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), {
      status: "failed",
      message: "The server didn’t accept the changes. Checking your permissions and trying again shortly.",
      retryable: true,
    });
    assert.equal(fixture.handle().canEdit, true);
    assert.deepEqual(fixture.host.permissionRefreshes, [PROJECT]);
    assert.equal(storedBackups(fixture.host, fixture.id).length, 1);
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryFirstMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).title, "A");
  });

  test("403 with a lowered role: read-only until the role allows editing again", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "forbidden" });
    fixture.change(setTitle("A"));
    await fixture.handle().flush();
    fixture.host.setRole("VIEWER");
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(fixture.state().status, "readOnly");
    assert.equal(fixture.host.server.saves.length, 1);
    fixture.host.setRole("EDITOR");
    await fixture.host.clock.advance(0);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("a VIEWER opens the store read-only", () => {
    const fixture = open({ role: "VIEWER" });
    assert.deepEqual(fixture.state(), { status: "readOnly", reason: "role", message: null });
    fixture.change(setTitle("A"));
    assert.equal(fixture.handle().dirty, false);
  });

  test("a role taken away and given back: the store asks again on its re-reads and becomes editable without a reload", async () => {
    // As the shell's bridge: permissions are loaded when asked for, not pushed.
    let role = true;
    let known = true;
    const listeners = new Set<() => void>();
    const fixture = open({}, (bridge) => ({
      ...bridge,
      permissions: (projectId) => ({ ...bridge.permissions(projectId), canEdit: known }),
      subscribePermissions: (_projectId, listener) => {
        listeners.add(listener);
        return () => listeners.delete(listener);
      },
      refreshPermissions: () => {
        if (known !== role) {
          known = role;
          listeners.forEach((listener) => listener());
        }
      },
    }));
    const detach = fixture.store.attachView();
    fixture.change(setTitle("Mine"));
    role = false;
    fixture.host.server.failNext("save", { problem: "forbidden" });
    await fixture.handle().flush();
    assert.equal(fixture.state().status, "readOnly");
    role = true;
    await fixture.host.clock.advance(DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).title, "Mine");
    detach();
  });

  test("a document taken out of the trash again: the open store notices on its re-reads and saves what was unsaved", async () => {
    const fixture = open();
    const detach = fixture.store.attachView();
    const kept = fixture.host.server.get(fixture.id);
    fixture.change(setTitle("Mine"));
    fixture.host.server.remove(fixture.id);
    await fixture.handle().flush();
    assert.equal(fixture.state().status, "readOnly");
    fixture.host.server.add({ id: fixture.id, module: "acme.notes", type: "table", name: "Strings", content: kept?.content, version: kept?.summary.version });
    await fixture.host.clock.advance(DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).title, "Mine");
    detach();
  });

  test("404: read-only gone, the local content kept visible", async () => {
    const fixture = open();
    fixture.change(setTitle("Mine"));
    fixture.host.server.remove(fixture.id);
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "readOnly", reason: "gone", message: "The fake server answered gone." });
    assert.equal(fixture.handle().content.title, "Mine");
  });

  test("network: failed and retried after 1, 2 and 4 s", async (context: TestContext) => {
    const fixture = open();
    for (let count = 0; count < 3; count++) {
      fixture.host.server.failNext("save", { problem: "network" });
    }
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.state(), {
      status: "failed",
      message: "Couldn’t reach the server. Trying again shortly.",
      retryable: true,
    });
    await fixture.host.clock.advance(1_000 + 2_000 + 4_000);
    const start = 1_767_225_600_000 + DOCUMENT_TIMING.quietMs;
    assert.deepEqual(
      fixture.host.server.saves.map((save) => save.at - start),
      [0, 1_000, 3_000, 7_000],
    );
    assert.deepEqual(fixture.state(), { status: "saved" });
    context.diagnostic("retry pauses 1, 2, 4 s");
  });

  test("5xx: failed and retried, with the pause capped at 30 s", async () => {
    const fixture = open();
    for (let count = 0; count < 7; count++) {
      fixture.host.server.failNext("save", { problem: "server" });
    }
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + 1_000 + 2_000 + 4_000 + 8_000 + 16_000 + 30_000 + 30_000);
    const times = fixture.host.server.saves.map((save) => save.at);
    const pauses = times.slice(1).map((time, index) => time - (times[index] ?? 0));
    assert.deepEqual(pauses, [1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000]);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("a failed re-read changes nothing", async () => {
    const fixture = open();
    fixture.host.server.failNext("read", { problem: "network" });
    await fixture.store.refresh();
    assert.deepEqual(fixture.state(), { status: "saved" });
  });
});

describe("conflicts, decided by the person saving", () => {
  /** Ada, the other person. */
  const ADA = { username: "ada", displayName: "Ada" } as const;
  /** Cleo, a third person. */
  const CLEO = { username: "cleo", displayName: "Cleo" } as const;

  /**
   * Opens Ada's store on the same server as Mira's, as another person's browser.
   *
   * @param fixture - Mira's fixture
   * @returns Ada's fixture
   */
  function asAda(fixture: Fixture): Fixture {
    const host = createFakeHost({ peer: fixture.host, user: ADA });
    return attach(host, fakeHostBridge(host), fixture.id);
  }

  /**
   * Lists the open conflicts as the view sees them, in plain values.
   *
   * @param fixture - the fixture
   * @returns place, mine, theirs and who, per conflict
   */
  function conflictsOf(fixture: Fixture): readonly (readonly unknown[])[] {
    return fixture.handle().conflicts.map((conflict) => [conflict.place, conflict.mine, conflict.theirs, conflict.by?.displayName ?? null]);
  }

  test("both people add to a set: merged and saved without a word", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, tags: ["mine"] }));
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), tags: ["ada"] }), ADA);
    await fixture.handle().flush();
    assert.deepEqual([...(serverContent(fixture).tags ?? [])].sort(), ["ada", "mine"]);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.deepEqual(fixture.host.toasts, []);
  });

  test("different places of one keyed array: both kept without a word", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e2", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.text), ["Mine", "Ada's"]);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.deepEqual(fixture.host.toasts, []);
  });

  test("the same place on a refused save: it keeps Ada's value, mine waits in a conflict, and the rest is saved", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...setText("e1", "Mine")(table), title: "My title" }));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    assert.deepEqual(fixture.host.server.saves.map((save) => save.problem), ["version-conflict", null]);
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's", "nothing Ada saved is written over unseen");
    assert.equal(serverContent(fixture).title, "My title", "everything else is saved");
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's", "Ada"]]);
    assert.deepEqual(fixture.host.toasts, [], "the decision is at the place, not in a notice");
    assert.equal(fixture.handle().dirty, false);
    assert.equal(fixture.registry.dirtyStores().includes(fixture.store), true, "an open conflict counts as unsaved work");
    assert.deepEqual(fixture.registry.dirtyStores(), [fixture.store], "leaving the page warns");
  });

  test("Keep mine saves my value as a change of mine; Ada, whose saved value it replaced, is told (decided rule: the replaced person learns of a decision)", async () => {
    const fixture = open();
    const ada = asAda(fixture);
    ada.change(setText("e1", "Ada's"));
    fixture.change(setText("e1", "Mine"));
    await ada.handle().flush();
    await fixture.handle().flush();
    const conflict = fixture.handle().conflicts[0];
    assert.ok(conflict !== undefined);
    conflict.keepMine();
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.equal(fixture.handle().history.undoLabel, "Keep your version of menu.start · text");
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).entries[0]?.text, "Mine");
    assert.equal(fixture.registry.dirtyStores().includes(fixture.store), false);
    await ada.store.refresh();
    assert.equal(ada.handle().content.entries[0]?.text, "Mine");
    assert.deepEqual(ada.handle().conflicts, []);
    assert.deepEqual(ada.host.toasts.map((toast) => [toast.message, toast.action?.label]), [["Mira replaced your value of menu.start · text: “Ada's” is now “Mine”.", "Undo"]]);
    assert.deepEqual(fixture.host.toasts, []);
  });

  test("the undo of a replaced value is a new change of the replaced person, saved over the value they were shown", async () => {
    const fixture = open();
    const ada = asAda(fixture);
    ada.change(setText("e1", "Ada's"));
    fixture.change(setText("e1", "Mine"));
    await ada.handle().flush();
    await fixture.handle().flush();
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    await ada.store.refresh();
    ada.host.toasts.at(-1)?.action?.run();
    assert.equal(ada.handle().content.entries[0]?.text, "Ada's");
    assert.equal(ada.handle().history.undoLabel, "Put your value of menu.start · text back");
    await ada.handle().flush();
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
    await fixture.store.refresh();
    assert.deepEqual(fixture.host.toasts, [], "an undo is no decision of its own: nobody is told");
  });

  test("the undo of a replaced value after a third change is held, not forced, whether that change was read already or not", async () => {
    for (const seen of [true, false]) {
      const fixture = open();
      const ada = asAda(fixture);
      ada.change(setText("e1", "Ada's"));
      fixture.change(setText("e1", "Mine"));
      await ada.handle().flush();
      await fixture.handle().flush();
      fixture.handle().conflicts[0]?.keepMine();
      await fixture.handle().flush();
      await ada.store.refresh();
      const undo = ada.host.toasts.at(-1)?.action;
      fixture.host.server.edit(fixture.id, (content) => setText("e1", "Cleo's")(content as Table), CLEO);
      if (seen) {
        await ada.store.refresh();
      }
      undo?.run();
      await ada.handle().flush();
      assert.equal(serverContent(fixture).entries[0]?.text, "Cleo's", `Cleo's later value stays (${seen ? "read" : "not read yet"})`);
      assert.deepEqual(conflictsOf(ada).map((conflict) => conflict.slice(0, 3)), [["menu.start · text", "Ada's", "Cleo's"]]);
    }
  });

  test("an ordinary save over my value, made by someone who read it, tells nobody; nor does a merge sent again", async () => {
    const fixture = open();
    const ada = asAda(fixture);
    fixture.change(setText("e1", "Mine"));
    await fixture.handle().flush();
    await ada.store.refresh();
    ada.change(setText("e1", "Ada's"));
    ada.change(setText("e2", "Ada's quit"));
    fixture.change(setText("e2", "My quit"));
    await fixture.handle().flush();
    await ada.handle().flush();
    await fixture.store.refresh();
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
    assert.deepEqual(fixture.host.toasts, []);
  });

  test("a value stored with a decided change over one that changed meanwhile tells the person it replaced", async () => {
    const fixture = open();
    const ada = asAda(fixture);
    ada.change(setText("e1", "Ada's"));
    await ada.handle().flush();
    await fixture.store.refresh();
    fixture.handle().change(setText("e1", "Mine"), { decided: true });
    await fixture.handle().flush();
    await ada.store.refresh();
    assert.deepEqual(ada.host.toasts.map((toast) => toast.message), ["Mira replaced your value of menu.start · text: “Ada's” is now “Mine”."]);
  });

  test("Take theirs drops my value: nothing is saved and nothing is left unsaved", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    const saves = fixture.host.server.saves.length;
    fixture.handle().conflicts[0]?.takeTheirs();
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.host.server.saves.length, saves);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.equal(fixture.registry.dirtyStores().includes(fixture.store), false);
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
  });

  test("a re-read while my change is unsaved holds the same conflict, and the rest of my changes still saves", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...setText("e1", "Mine")(table), title: "My title" }));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.store.refresh();
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's", "Ada"]]);
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).title, "My title");
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
  });

  test("a conflict ends by itself when the place comes to hold my value", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.store.refresh();
    fixture.host.server.edit(fixture.id, setText("e1", "Mine") as (content: unknown) => unknown, ADA);
    await fixture.store.refresh();
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.equal(fixture.registry.dirtyStores().includes(fixture.store), false);
  });

  test("an element Ada removed while I edited it is a conflict; Keep mine brings it back", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.slice(1) }), ADA);
    await fixture.handle().flush();
    assert.deepEqual(fixture.handle().content.entries.map((entry) => entry.id), ["e2"]);
    assert.deepEqual(conflictsOf(fixture), [["menu.start", { id: "e1", key: "menu.start", text: "Mine" }, undefined, "Ada"]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    // Keep mine brings the element back where I had it: before e2.
    assert.deepEqual(serverContent(fixture).entries.map((entry) => [entry.id, entry.text]), [["e1", "Mine"], ["e2", "Quit"]]);
  });

  test("an element Ada removed while I edited it waits in my version at its own place, with my value, before I decide", async () => {
    const fixture = open();
    fixture.change((content) => ({ ...content, entries: [...content.entries, { id: "e3", key: "menu.back", text: "Back" }] }));
    await fixture.handle().flush();
    fixture.change(setText("e2", "Mine"));
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e2") }), ADA);
    await fixture.handle().flush();
    assert.deepEqual(fixture.handle().content.entries.map((entry) => entry.id), ["e1", "e3"]);
    // My version shows the element where I had it, between the stored ones, with my value: a view that numbers the
    // elements finds it at its own number, and the stored element after it keeps its own value.
    assert.deepEqual(fixture.handle().held.entries.map((entry) => [entry.id, entry.text]), [["e1", "Start"], ["e2", "Mine"], ["e3", "Back"]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => [entry.id, entry.text]), [["e1", "Start"], ["e2", "Mine"], ["e3", "Back"]]);
  });

  test("an element I removed that Ada edited is a conflict; Keep mine removes it", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, entries: table.entries.slice(1) }));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.id), ["e1", "e2"], "Ada's edit is not removed unseen");
    assert.deepEqual(conflictsOf(fixture), [["menu.start", undefined, { id: "e1", key: "menu.start", text: "Ada's" }, "Ada"]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.id), ["e2"]);
  });

  test("a place that is one value as a whole says, in the type's words, what each choice does", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, order: ["e2", "e1"] }));
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), order: ["e1", "e2", "e1"] }), ADA);
    await fixture.handle().flush();
    const conflict = fixture.handle().conflicts[0];
    assert.equal(conflict?.keepMineEffect, "puts e2,e1 in place of e1,e2,e1");
    assert.equal(conflict?.takeTheirsEffect, "puts e1,e2,e1 in place of e2,e1");
  });

  test("typing on while another person saves: a conflict only for the place both changed", async () => {
    const fixture = open();
    let text = "";
    let release = fixture.host.server.hold("save");
    for (let key = 0; key < 30; key++) {
      text += "x";
      fixture.change(setText("e1", text), { coalesce: "e1" });
      await fixture.host.clock.advance(100);
      if (key % 3 === 2) {
        release();
        await fixture.host.clock.advance(0);
        release = fixture.host.server.hold("save");
      }
    }
    release();
    fixture.change(setText("e2", "My quit"));
    fixture.host.server.edit(fixture.id, (content) => setText("e1", "Ada's")({ ...(content as Table), title: "Ada's title" }), ADA);
    await fixture.handle().flush();
    assert.deepEqual(conflictsOf(fixture).map((conflict) => conflict[0]), ["menu.start · text"]);
    assert.equal(serverContent(fixture).title, "Ada's title");
    assert.equal(serverContent(fixture).entries[1]?.text, "My quit");
  });

  test("a read that never answers holds no save behind it for longer than the bound", { timeout: patience(10_000) }, async () => {
    const fixture = open();
    const release = fixture.host.server.hold("read");
    void fixture.store.refresh();
    fixture.change(setTitle("Typed meanwhile"));
    await fixture.host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).title, "Typed meanwhile");
    assert.deepEqual(fixture.state(), { status: "saved" });
    release();
  });

  test("a save that never answers is a network failure after the bound, and the retry saves", { timeout: patience(10_000) }, async () => {
    const fixture = open();
    const release = fixture.host.server.hold("save");
    fixture.change(setTitle("Mine"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    assert.equal(fixture.state().status, "failed");
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(serverContent(fixture).title, "Mine");
    assert.deepEqual(fixture.handle().conflicts, [], "a save that landed late meets its own content, not a conflict");
  });

  test("changes held by failing saves meet the newer save when the hold lifts: a conflict, never an overwrite", async () => {
    const fixture = open();
    for (let attempt = 0; attempt < 3; attempt++) {
      fixture.host.server.failNext("save", { problem: "network" });
    }
    fixture.change((table) => ({ ...setText("e1", "Held")(table), title: "Held title" }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.state().status, "failed");
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 4);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
    assert.equal(serverContent(fixture).title, "Held title");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Held", "Ada's", "Ada"]]);
  });

  test("three people: the conflict follows a third person's save, and Keep mine that meets a newer save is a conflict again", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.host.server.edit(fixture.id, setText("e1", "Cleo's") as (content: unknown) => unknown, CLEO);
    await fixture.store.refresh();
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Cleo's", "Cleo"]]);
    fixture.handle().conflicts[0]?.keepMine();
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's again") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's again");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's again", "Ada"]]);
  });

  test("a save that got no answer but was stored after all is its acknowledgement, never a conflict with oneself", async () => {
    const fixture = open();
    const release = fixture.host.server.hold("save");
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    assert.equal(fixture.state().status, "failed");
    fixture.change(setTitle("AB"));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 3);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.equal(serverContent(fixture).title, "AB");
  });

  test("a save stored in the server's own form whose answer was lost is recognized by its id, not taken for someone else's", { timeout: patience(10_000) }, async () => {
    const fixture = open({ canonicalize: (content) => ({ ...(content as Table), title: (content as Table).title.trim() }) });
    const release = fixture.host.server.hold("save");
    fixture.change(setTitle("Mine  "));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    assert.equal(fixture.state().status, "failed");
    fixture.change(setText("e1", "Typed since"));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 3);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.equal(serverContent(fixture).title, "Mine");
    assert.equal(serverContent(fixture).entries[0]?.text, "Typed since");
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("a move made after a save that got no answer but was stored reaches a server that knows no save ids", { timeout: patience(10_000) }, async () => {
    // The server's own form differs from what was sent, in a place the save did not change: the stored save cannot be
    // known by its content.
    const canonicalize = (content: unknown): unknown => ({ ...(content as Table), entries: (content as Table).entries.map((entry) => (entry.id === "e2" ? { ...entry, text: "Quit." } : entry)) });
    const fixture = open({ canonicalize }, withoutSaveIds);
    const release = fixture.host.server.hold("save");
    fixture.change((table) => ({ ...table, title: "Mine", entries: [...table.entries, { id: "e3", key: "menu.load", text: "Load" }] }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    assert.equal(fixture.state().status, "failed");
    fixture.change((table) => ({ ...table, entries: [table.entries[2] as Entry, table.entries[0] as Entry, table.entries[1] as Entry] }));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 3);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.id), ["e3", "e1", "e2"]);
    assert.equal(serverContent(fixture).title, "Mine");
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("what was removed after a save that got no answer but was stored stays removed", { timeout: patience(10_000) }, async () => {
    const canonicalize = (content: unknown): unknown => ({ ...(content as Table), entries: (content as Table).entries.map((entry) => (entry.id === "e2" ? { ...entry, text: "Quit." } : entry)) });
    const fixture = open({ canonicalize }, withoutSaveIds);
    const release = fixture.host.server.hold("save");
    fixture.change((table) => ({ ...table, entries: [...table.entries, { id: "e3", key: "menu.load", text: "Load" }] }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    fixture.change(setText("e1", "Typed since"));
    fixture.change((table) => ({ ...table, entries: table.entries.filter((entry) => entry.id !== "e3") }));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 3);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.deepEqual(serverContent(fixture).entries.map((entry) => [entry.id, entry.text]), [["e1", "Typed since"], ["e2", "Quit."]]);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("a value typed over one that a save without an answer stored in the server's own form is kept for the decision", { timeout: patience(10_000) }, async () => {
    const fixture = open({ canonicalize: (content) => ({ ...(content as Table), title: (content as Table).title.trim() }) }, withoutSaveIds);
    const release = fixture.host.server.hold("save");
    fixture.change(setTitle("Mine  "));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    fixture.change(setTitle("Later"));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 3);
    // Without an id nothing tells the store that "Mine" is its own save in the server's form: the newer value is not
    // written over it unseen, and is not lost either.
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs]), [["Later", "Mine"]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).title, "Later");
  });

  test("a save repeated with the id the document's newest version carries is answered as stored, without a new version", async () => {
    const fixture = open();
    const sent = { ...INITIAL, title: "Once" };
    const first = await fixture.bridge.saveContent(PROJECT, fixture.id, sent, 0, 1, undefined, "save-1");
    const again = await fixture.bridge.saveContent(PROJECT, fixture.id, sent, 0, 1, undefined, "save-1");
    assert.equal(first.kind, "saved");
    assert.deepEqual(again, first);
    assert.equal(fixture.host.server.get(fixture.id)?.summary.version, 1);
    assert.equal(fixture.host.server.get(fixture.id)?.summary.saveId, "save-1");
    fixture.host.server.edit(fixture.id, setTitle("Other") as (content: unknown) => unknown, ADA);
    assert.equal((await fixture.bridge.saveContent(PROJECT, fixture.id, sent, 0, 1, undefined, "save-1")).kind, "problem", "once someone saved on top, the repeat is a version conflict");
  });

  test("Keep mine of an order both changed restores only my order, not the texts the merge took from Ada", async () => {
    const fixture = open();
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: [...(content as Table).entries, { id: "e3", key: "menu.load", text: "Load" }] }), ADA);
    await fixture.store.refresh();
    fixture.change((table) => ({ ...table, entries: [table.entries[2] as Entry, table.entries[0] as Entry, table.entries[1] as Entry] }));
    fixture.host.server.edit(fixture.id, (content) => {
      const table = content as Table;
      return { ...table, entries: [table.entries[1] as Entry, table.entries[0] as Entry, table.entries[2] as Entry].map((entry) => (entry.id === "e2" ? { ...entry, text: "Ada's text" } : entry)) };
    }, ADA);
    await fixture.handle().flush();
    assert.equal(fixture.handle().conflicts.length, 1);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => [entry.id, entry.text]), [["e3", "Load"], ["e1", "Start"], ["e2", "Ada's text"]]);
  });

  test("a conflict locks its string: a change of it is refused with why, and the notice shows the conflicts", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.change((table) => ({ ...table, entries: table.entries.map((entry) => (entry.id === "e1" ? { ...entry, key: "menu.begin" } : entry)) }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).entries[0]?.key, "menu.start");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's", "Ada"]]);
    const notice = fixture.host.toasts.at(-1);
    assert.equal(notice?.message, "Nothing changed: menu.start has an open conflict. Keep your version or take the other one first.");
    const before = fixture.store.getSnapshot().conflictRequest;
    notice?.action?.run();
    assert.equal(fixture.store.getSnapshot().conflictRequest, before + 1);
  });

  test("a change of another string is saved while a conflict locks the first", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.change(setText("e2", "Exit"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.text), ["Ada's", "Exit"]);
    assert.equal(fixture.handle().conflicts.length, 1);
  });

  test("a whole list written back from the person's version is refused when it touches the locked string", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    const held = fixture.handle().held;
    fixture.change(() => ({ ...held, entries: held.entries.map((entry) => (entry.id === "e2" ? { ...entry, text: "Exit" } : entry)) }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.text), ["Ada's", "Quit"], "nothing of the held version is saved unseen");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's", "Ada"]]);
  });

  test("removing a locked string is refused", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.change((table) => ({ ...table, entries: table.entries.filter((entry) => entry.id !== "e1") }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.id), ["e1", "e2"]);
    assert.equal(fixture.handle().conflicts.length, 1);
  });

  test("an undo that would touch a locked string is refused, and the step stays to undo later", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    assert.equal(fixture.handle().history.undo(), false);
    assert.equal(fixture.handle().history.canUndo, true);
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    assert.equal(fixture.handle().conflicts.length, 1);
  });

  test("a positional array is locked whole: removing another row is refused, so nothing shifts under the conflict", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: { ...INITIAL, rows: [{ v: "a" }, { v: "b" }, { v: "c" }] } });
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    fixture.change((table) => ({ ...table, rows: (table.rows ?? []).map((row, index) => (index === 1 ? { v: "MINE" } : row)) }));
    host.server.edit("d1", (content) => ({ ...(content as Table), rows: ((content as Table).rows ?? []).map((row, index) => (index === 1 ? { v: "ADA" } : row)) }), ADA);
    await fixture.handle().flush();
    assert.equal(fixture.handle().conflicts.length, 1);
    fixture.change((table) => ({ ...table, rows: (table.rows ?? []).slice(1) }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(serverContent(fixture).rows?.map((row) => row.v), ["a", "ADA", "c"]);
  });

  test("the field at the conflict's place changes the held value only, also to exactly the other text", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.handle().conflicts[0]?.setMine("Mine, again");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine, again", "Ada's", "Ada"]]);
    assert.equal(fixture.handle().held.entries[0]?.text, "Mine, again");
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
    fixture.handle().conflicts[0]?.setMine("Ada's");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Ada's", "Ada's", "Ada"]], "only a decision ends it");
    fixture.handle().conflicts[0]?.setMine("Mine, again");
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).entries[0]?.text, "Mine, again");
  });

  test("undoing Keep mine puts the other value back and redoing it mine; neither opens the conflict again", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.handle().conflicts[0]?.keepMine();
    assert.equal(fixture.handle().history.undo(), true);
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
    assert.equal(fixture.handle().history.redo(), true);
    assert.deepEqual(fixture.handle().conflicts, []);
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).entries[0]?.text, "Mine");
  });

  test("undoing an earlier edit after Take theirs says that the place changed since", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.handle().conflicts[0]?.takeTheirs();
    assert.equal(fixture.handle().history.undo(), false, "an undo that changed nothing is not reported as done");
    assert.equal(fixture.handle().history.redo(), false, "and leaves nothing to redo that would be reported as done");
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    assert.match(fixture.host.toasts.at(-1)?.message ?? "", /^Couldn’t undo the change to menu\.start · text/);
  });

  test("a held value equal to where the person started survives closing and restoring", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.handle().conflicts[0]?.setMine("Start");
    await fixture.registry.close(fixture.id, { save: false });
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    assert.notEqual(again.store.getSnapshot().backup, null, "the backup is offered");
    await again.store.restoreBackup();
    assert.deepEqual(conflictsOf(again), [["menu.start · text", "Start", "Ada's", "Ada"]]);
  });

  test("a conflict whose string Ada removes moves to the string, and the backup keeps my text in it", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e1") }), ADA);
    await fixture.store.refresh();
    await fixture.registry.close(fixture.id, { save: false });
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await again.store.restoreBackup();
    assert.deepEqual(again.handle().conflicts.map((conflict) => conflict.mine), [{ id: "e1", key: "menu.start", text: "Mine" }]);
  });


  test("a conflict whose string Ada removed meanwhile moves to the string, and Keep mine brings it back with my text", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e1") }), ADA);
    await fixture.store.refresh();
    assert.deepEqual(conflictsOf(fixture), [["menu.start", { id: "e1", key: "menu.start", text: "Mine" }, undefined, "Ada"]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    // Keep mine brings the element back where I had it: before e2.
    assert.deepEqual(serverContent(fixture).entries.map((entry) => [entry.id, entry.text]), [["e1", "Mine"], ["e2", "Quit"]]);
  });






  test("change says what became of it: applied, unchanged, locked or read-only", async () => {
    const fixture = open();
    assert.equal(fixture.handle().change((table) => table), "unchanged");
    assert.equal(fixture.handle().change(setText("e1", "Mine")), "applied");
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    const before = fixture.handle();
    assert.equal(before.change(setText("e1", "Again")), "locked");
    assert.equal(fixture.handle().content, before.content, "a refused change leaves the content as it is");
    assert.equal(fixture.handle().history.undoLabel, before.history.undoLabel);
    assert.equal(fixture.handle().change(setText("e2", "Exit")), "applied");
    const viewer = open({ role: "VIEWER" });
    assert.equal(viewer.handle().change(setTitle("No")), "readOnly");
  });

  test("Keep mine writes its place beside another conflict in the same locked array, and loses neither value", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: { ...INITIAL, rows: [{ v: "a" }, { v: "b" }, { v: "c" }] } });
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    fixture.change((table) => ({ ...table, rows: (table.rows ?? []).map((row, index) => (index === 0 ? row : { v: `MINE ${row.v}` })) }));
    host.server.edit("d1", (content) => ({ ...(content as Table), rows: ((content as Table).rows ?? []).map((row, index) => (index === 0 ? row : { v: `ADA ${row.v}` })) }), ADA);
    await fixture.handle().flush();
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => conflict.mine), ["MINE b", "MINE c"]);
    fixture.handle().conflicts[0]?.keepMine();
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => conflict.mine), ["MINE c"]);
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).rows?.map((row) => row.v), ["a", "MINE b", "ADA c"]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).rows?.map((row) => row.v), ["a", "MINE b", "MINE c"]);
  });

  test("Ada saves the place again while the conflict is open: it shows her newest value and stays the same conflict", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    const id = fixture.handle().conflicts[0]?.id;
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's second") as (content: unknown) => unknown, ADA);
    await fixture.store.refresh();
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's second", "Ada"]]);
    assert.equal(fixture.handle().conflicts[0]?.id, id);
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's second");
  });

  test("a save that gets no answer while a conflict is open leaves the conflict as it is, and the retry saves the rest", { timeout: patience(10_000) }, async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    const release = fixture.host.server.hold("save");
    fixture.change(setTitle("Mine too"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    assert.equal(fixture.state().status, "failed");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's", "Ada"]]);
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(serverContent(fixture).title, "Mine too");
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada's");
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Mine", "Ada's", "Ada"]]);
  });

  test("Keep mine whose save gets no answer but is stored is not a conflict with oneself", { timeout: patience(10_000) }, async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    const release = fixture.host.server.hold("save");
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.equal(serverContent(fixture).entries[0]?.text, "Mine");
    assert.deepEqual(fixture.handle().conflicts, []);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("a string Ada removes between closing and restoring: the restored conflict is about the string, and Keep mine brings it back", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    await fixture.registry.close(fixture.id, { save: false });
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e1") }), ADA);
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await again.store.restoreBackup();
    assert.deepEqual(again.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs]), [[{ id: "e1", key: "menu.start", text: "Mine" }, undefined]]);
    again.handle().conflicts[0]?.keepMine();
    await again.handle().flush();
    // Keep mine brings the element back where I had it: before e2.
    assert.deepEqual(serverContent(again).entries.map((entry) => [entry.id, entry.text]), [["e1", "Mine"], ["e2", "Quit"]]);
  });

  test("a conflict survives a restore across a data version: the person's value is held at its place in the migrated content", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    fixture.handle().conflicts[0]?.setMine("Start");
    await fixture.registry.close(fixture.id, { save: false });
    fixture.host.server.upgrade(fixture.id, 2, (content) => ({ ...(content as Table), title: `${(content as Table).title} v2` }));
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await again.store.restoreBackup();
    assert.deepEqual(again.handle().conflicts.map((conflict) => [conflict.place, conflict.mine, conflict.theirs]), [["menu.start · text", "Start", "Ada's"]]);
    assert.equal(again.handle().content.entries[0]?.text, "Ada's");
  });

  test("an id that repeats: the conflict is held at the array, so the second element's value is neither lost nor written to the first", async () => {
    const twice = { ...INITIAL, entries: [{ id: "e1", key: "a", text: "a" }, { id: "e1", key: "b", text: "b" }] };
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: twice });
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    const second = (text: string) => (content: unknown): Table => ({ ...(content as Table), entries: (content as Table).entries.map((entry, index) => (index === 1 ? { ...entry, text } : entry)) });
    fixture.change(second("Mine"));
    host.server.edit("d1", second("Ada's"), ADA);
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.text), ["a", "Ada's"]);
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.path, (conflict.mine as Entry[]).map((entry) => entry.text)]), [[["entries"], ["a", "Mine"]]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => entry.text), ["a", "Mine"]);
  });

  test("a restore that meets an open conflict is refused until the person decides, and the backup stays offered", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Older"));
    await fixture.registry.close(fixture.id, { save: false });
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    again.change(setText("e1", "Newer"));
    await again.store.restoreBackup();
    assert.deepEqual(conflictsOf(again), [["menu.start · text", "Newer", "Ada's", "Ada"]], "the newer value is still the held one");
    assert.notEqual(again.store.getSnapshot().backup, null, "the backup is still offered");
    assert.match(again.host.toasts.at(-1)?.message ?? "", /^Nothing changed: menu\.start has an open conflict/);
    again.handle().conflicts[0]?.keepMine();
    await again.store.restoreBackup();
    assert.equal(again.store.getSnapshot().backup, null);
    assert.deepEqual(conflictsOf(again), [["menu.start · text", "Older", "Newer", null]]);
  });

  test("two conflicts in one string that Ada then removes become one conflict about the string, with both of my values in it", async () => {
    const fixture = open();
    const both = (text: string, key: string) => (content: unknown): Table => ({ ...(content as Table), entries: (content as Table).entries.map((entry) => (entry.id === "e1" ? { ...entry, text, key } : entry)) });
    fixture.change(both("Mine", "mine.key"));
    fixture.host.server.edit(fixture.id, both("Ada's", "ada.key"), ADA);
    await fixture.handle().flush();
    assert.equal(fixture.handle().conflicts.length, 2);
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e1") }), ADA);
    await fixture.store.refresh();
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs]), [[{ id: "e1", key: "mine.key", text: "Mine" }, undefined]]);
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    // Keep mine brings the string back where I had it: first.
    assert.deepEqual(serverContent(fixture).entries.at(0), { id: "e1", key: "mine.key", text: "Mine" });
  });

  test("a save that fails after the person took the change back leaves nothing failed and nothing to retry", async () => {
    const fixture = open();
    const release = fixture.host.server.hold("save");
    fixture.host.server.failNext("save", { problem: "network" });
    fixture.change(setTitle("Taken back"));
    const saving = fixture.handle().flush();
    await fixture.host.clock.advance(0);
    fixture.handle().history.undo();
    release();
    await saving;
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).title, "Menu");
  });

  test("a refused save is no longer shown as failed once nothing is unsaved", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "rejected", message: "No" });
    fixture.change(setTitle("Refused"));
    await fixture.handle().flush();
    assert.equal(fixture.state().status, "failed");
    fixture.handle().history.undo();
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("Keep mine that breaks a rule of the type is held for review like a merge, not sent to be refused", async () => {
    const fixture = open();
    const setKey = (id: string, key: string) => (content: unknown): Table => ({ ...(content as Table), entries: (content as Table).entries.map((entry) => (entry.id === id ? { ...entry, key } : entry)) });
    fixture.change(setKey("e1", "menu.load"));
    fixture.host.server.edit(fixture.id, (content) => setKey("e2", "menu.load")(setKey("e1", "menu.other")(content)), ADA);
    await fixture.handle().flush();
    assert.equal(fixture.handle().conflicts.length, 1);
    fixture.handle().conflicts[0]?.keepMine();
    assert.deepEqual(fixture.state(), { status: "review" });
    assert.equal(fixture.store.getSnapshot().review?.problems.length, 1);
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).entries[0]?.key, "menu.other", "nothing invalid was sent");
    fixture.change(setKey("e1", "menu.begin"));
    await fixture.handle().flush();
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).entries[0]?.key, "menu.begin");
  });

  test("a view's draft typed against a value that moved since is held as a conflict, and one for a removed string restores it", async () => {
    const fixture = open();
    // Ada saves while this person's text is only in a field of the view: the store has nothing unsaved and takes hers.
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.store.refresh();
    assert.equal(fixture.handle().hold(["entries", { id: "e1" }, "text"], "Ada's"), false, "nothing to hold: the place holds it");
    assert.equal(fixture.handle().hold(["entries", { id: "e1" }, "text"], "Typed"), true);
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Typed", "Ada's", "Ada"]]);
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    assert.equal(fixture.registry.dirtyStores().includes(fixture.store), true);
    // Typing on at the same place changes the held value; it never becomes a second conflict.
    assert.equal(fixture.handle().hold(["entries", { id: "e1" }, "text"], "Typed on"), true);
    assert.deepEqual(conflictsOf(fixture), [["menu.start · text", "Typed on", "Ada's", "Ada"]]);
    // A place whose string is gone cannot be held; the view holds the string itself.
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e2") }), ADA);
    await fixture.store.refresh();
    assert.equal(fixture.handle().hold(["entries", { id: "e2" }, "text"], "Bye"), false);
    assert.equal(fixture.handle().hold(["entries", { id: "e2" }], { id: "e2", key: "menu.quit", text: "Bye" }), true);
    const removed = fixture.handle().conflicts.find((conflict) => conflict.theirs === undefined);
    removed?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).entries.map((entry) => [entry.id, entry.text]), [["e1", "Ada's"], ["e2", "Bye"]]);
    assert.equal(fixture.handle().conflicts.length, 1);
  });

  test("a draft for a string a colleague removed names the colleague, also when the person's own save carried the removal on", async () => {
    const fixture = open();
    const removeE2 = (content: unknown): unknown => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e2") });
    // Ada removes a string while this person changes the title; their save merges her removal and is the newest version.
    fixture.host.server.edit(fixture.id, removeE2, ADA);
    fixture.change(setTitle("Mira's title"));
    await fixture.handle().flush();
    assert.equal(fixture.store.getSnapshot().summary.updatedBy?.username, "mira");
    // A field of the view still had text for the removed string: it is Ada's removal, not the person's own.
    assert.equal(fixture.handle().hold(["entries", { id: "e2" }], { id: "e2", key: "menu.quit", text: "Bye" }), true);
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.theirs, conflict.by?.displayName ?? null]), [[undefined, "Ada"]]);
    // What the person removed in another tab of theirs is no one else's doing: that question names nobody.
    fixture.handle().conflicts[0]?.takeTheirs();
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), entries: (content as Table).entries.filter((entry) => entry.id !== "e1") }), { username: "mira", displayName: "Mira" });
    await fixture.store.refresh();
    assert.equal(fixture.handle().hold(["entries", { id: "e1" }], { id: "e1", key: "menu.start", text: "Hi" }), true);
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.theirs, conflict.by?.displayName ?? null]), [[undefined, null]]);
  });

  test("both add a shape under the same number: a conflict, Keep mine keeps both with mine under a new number, also after a reload", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, shapes: [{ n: 1, x: 10 }] }));
    fixture.host.server.edit(fixture.id, (content) => ({ ...(content as Table), shapes: [{ n: 1, x: 99 }] }), ADA);
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).shapes, [{ n: 1, x: 99 }], "no second copy without a decision");
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs, conflict.adds]), [[{ n: 1, x: 10 }, { n: 1, x: 99 }, true]]);
    await fixture.registry.close(fixture.id, { save: false });
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await again.store.restoreBackup();
    assert.equal(again.handle().conflicts[0]?.adds, true);
    again.handle().conflicts[0]?.keepMine();
    await again.handle().flush();
    assert.deepEqual(serverContent(again).shapes, [{ n: 1, x: 99 }, { n: 2, x: 10 }]);
    assert.deepEqual(again.handle().conflicts, []);
  });

  test("both reorder a set of plain values: Keep mine takes my order and keeps what Ada added to it", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: { ...INITIAL, tags: ["a", "b", "c"] } });
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    fixture.change((table) => ({ ...table, tags: ["b", "a", "c"] }));
    host.server.edit("d1", (content) => ({ ...(content as Table), tags: ["a", "c", "b", "t"] }), ADA);
    await fixture.handle().flush();
    assert.equal(fixture.handle().conflicts.length, 1);
    assert.equal(fixture.handle().change((table) => ({ ...table, tags: [...(table.tags ?? []), "new"] })), "locked", "the set's values and order are locked");
    fixture.handle().conflicts[0]?.keepMine();
    await fixture.handle().flush();
    assert.deepEqual(serverContent(fixture).tags, ["b", "a", "c", "t"]);
  });

  test("a conflict restored from the backup names the person it named before, not the author of the newest save", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    // This person saves something else afterwards: the newest save is their own.
    fixture.change(setTitle("My title"));
    await fixture.handle().flush();
    await fixture.registry.close(fixture.id, { save: false });
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await again.store.restoreBackup();
    assert.deepEqual(again.handle().conflicts.map((conflict) => conflict.by?.displayName ?? null), ["Ada"]);
  });

  test("a restored backup meets what the server holds now, not the older content the store opened with", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    // Saved meanwhile, unseen by this store: a new entry and a text.
    host.server.edit("d1", (content) => ({ ...(content as Table), entries: [...(content as Table).entries, { id: "e3", key: "menu.load", text: "Load" }] }), ADA);
    writeOldBackup(host, {
      base: { ...INITIAL, entries: [...INITIAL.entries, { id: "e3", key: "menu.load", text: "Load" }] },
      mine: { ...INITIAL, entries: [...INITIAL.entries, { id: "e3", key: "menu.load", text: "Laden" }] },
      baseVersion: 1,
      dataVersion: 1,
      at: "2025-12-31T23:00:00.000Z",
    });
    (fixture.store as unknown as { ownershipConfirmed(): void }).ownershipConfirmed();
    await host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await fixture.store.restoreBackup();
    assert.deepEqual(fixture.handle().conflicts, [], "the entry exists: nobody removed it");
    assert.equal(fixture.handle().content.entries[2]?.text, "Laden");
  });

  test("an open conflict survives a reload in the backup, and the restore brings it back as a conflict", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown, ADA);
    await fixture.handle().flush();
    await fixture.registry.close(fixture.id, { save: false });
    const again = attach(fixture.host, fakeHostBridge(fixture.host), fixture.id);
    await fixture.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await again.store.restoreBackup();
    assert.deepEqual(conflictsOf(again).map((conflict) => [conflict[1], conflict[2]]), [["Mine", "Ada's"]]);
    assert.equal(again.handle().content.entries[0]?.text, "Ada's");
  });
});

describe("merging others' changes", () => {
  test("keeps local changes to other places and saves them", async () => {
    const fixture = open();
    fixture.change(setText("e1", "Mine"));
    fixture.host.server.edit(fixture.id, setText("e2", "Ada's") as (content: unknown) => unknown);
    await fixture.store.refresh();
    assert.deepEqual(
      fixture.handle().content.entries.map((entry) => entry.text),
      ["Mine", "Ada's"],
    );
    assert.deepEqual(fixture.state(), { status: "pending" });
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(
      serverContent(fixture).entries.map((entry) => entry.text),
      ["Mine", "Ada's"],
    );
  });

  test("several places both changed are each a conflict of their own", async () => {
    const fixture = open();
    fixture.change((table) => ({ title: "Mine", entries: table.entries.map((entry) => ({ ...entry, text: "Mine" })) }));
    fixture.host.server.edit(fixture.id, (content) => ({
      title: "Ada's",
      entries: (content as Table).entries.map((entry) => ({ ...entry, text: "Ada's" })),
    }));
    await fixture.store.refresh();
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => conflict.place), ["title", "menu.start · text", "menu.quit · text"]);
    assert.deepEqual(fixture.host.toasts, []);
  });

  test("validate after a merge holds the store in review until a change clears the problems", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, entries: [...table.entries, { id: "m1", key: "menu.load", text: "Load" }] }));
    fixture.host.server.edit(fixture.id, (content) => ({
      ...(content as Table),
      entries: [...(content as Table).entries, { id: "a1", key: "menu.load", text: "Laden" }],
    }));
    await fixture.store.refresh();
    assert.deepEqual(fixture.state(), { status: "review" });
    assert.deepEqual(fixture.store.getSnapshot().review?.problems, [
      { path: ["entries", { id: "a1" }, "key"], message: "Duplicate key menu.load" },
    ]);
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.host.server.saves.length, 0, "saving pauses during review");
    fixture.change((table) => ({ ...table, entries: table.entries.map((entry) => (entry.id === "m1" ? { ...entry, key: "menu.load2" } : entry)) }));
    assert.deepEqual(fixture.state(), { status: "pending" });
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(serverContent(fixture).entries.length, 4);
  });

  test("retryReview keeps the review while validate finds problems, and sends when it finds none", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, entries: [...table.entries, { id: "m1", key: "dup", text: "" }] }));
    fixture.host.server.edit(fixture.id, (content) => ({
      ...(content as Table),
      entries: [...(content as Table).entries, { id: "a1", key: "dup", text: "" }],
    }));
    await fixture.store.refresh();
    fixture.store.retryReview();
    assert.deepEqual(fixture.state(), { status: "review" });
    assert.equal(fixture.host.server.saves.length, 0);
  });

  test("re-reads with the version as ETag and takes a 304 without a merge", async () => {
    let unchanged = 0;
    const fixture = open({}, (bridge) => ({
      ...bridge,
      readDocument: async (...args: Parameters<HostBridge["readDocument"]>) => {
        assert.equal(args[2], 0);
        const result = await bridge.readDocument(...args);
        if (result.kind === "unchanged") {
          unchanged++;
        }
        return result;
      },
    }));
    const before = fixture.handle();
    await fixture.store.refresh();
    assert.equal(unchanged, 1);
    assert.equal(fixture.handle(), before);
  });

  test("a re-read keeps the identity of unchanged entries", async () => {
    const fixture = open();
    const first = fixture.handle().content.entries[0];
    fixture.host.server.edit(fixture.id, setText("e2", "Exit") as (content: unknown) => unknown);
    await fixture.store.refresh();
    assert.equal(fixture.handle().content.entries[0], first);
    assert.equal(fixture.handle().content.entries[1]?.text, "Exit");
  });

  test("re-reads on window focus", async () => {
    const fixture = open();
    fixture.host.server.edit(fixture.id, setTitle("Ada's") as (content: unknown) => unknown);
    fixture.host.emitActivity("focus");
    await fixture.host.clock.advance(0);
    assert.equal(fixture.handle().content.title, "Ada's");
  });

  test("acceptSummary shows a rename at once and re-reads when the version is newer", async () => {
    const fixture = open();
    const renamed = fixture.host.server.edit(fixture.id, setTitle("Ada's") as (content: unknown) => unknown);
    fixture.store.acceptSummary({ ...renamed.summary, name: "Renamed" });
    assert.equal(fixture.store.getSnapshot().summary.name, "Renamed");
    await fixture.host.clock.advance(0);
    assert.equal(fixture.handle().content.title, "Ada's");
  });
});

describe("undo", () => {
  test("undoes and redoes own changes; coalesce joins typing", async () => {
    const fixture = open();
    fixture.change(setText("e1", "S"), { coalesce: "text:e1" });
    await fixture.host.clock.advance(100);
    fixture.change(setText("e1", "St"), { coalesce: "text:e1" });
    fixture.change(setTitle("T"));
    fixture.handle().history.undo();
    assert.equal(fixture.handle().content.title, "Menu");
    fixture.handle().history.undo();
    assert.equal(fixture.handle().content.entries[0]?.text, "Start");
    assert.equal(fixture.handle().history.canUndo, false);
    assert.equal(fixture.handle().dirty, false);
    fixture.handle().history.redo();
    assert.equal(fixture.handle().content.entries[0]?.text, "St");
  });

  test("skips a place someone else changed since, tells the user, and rewrites redo", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...setText("e1", "Mine")(table), title: "Mine" }));
    await fixture.handle().flush();
    // Ada changes the text well after the save, on purpose: no conflict, only the undo that meets it says so.
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs + DOCUMENT_TIMING.quietMs + 1_000);
    fixture.host.server.edit(fixture.id, setText("e1", "Ada's") as (content: unknown) => unknown);
    await fixture.store.refresh();
    fixture.handle().history.undo();
    assert.equal(fixture.handle().content.title, "Menu");
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
    assert.deepEqual(fixture.host.toasts, [
      { kind: "info", message: "Couldn’t undo the change to menu.start · text: Ada changed it since." },
    ]);
    fixture.handle().history.redo();
    assert.equal(fixture.handle().content.title, "Mine");
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada's");
  });

  test("while a revert waits for the server's content nothing is taken, and the person is told", { timeout: patience(10_000) }, async () => {
    const fixture = open();
    fixture.change(setTitle("Dropped"));
    fixture.change(setText("e1", "Dropped too"));
    const release = fixture.host.server.hold("read");
    const reverted = fixture.handle().revert();
    await fixture.host.clock.advance(0);
    assert.equal(fixture.handle().change(setTitle("Typed while waiting")), "readOnly");
    assert.equal(fixture.host.toasts.at(-1)?.message, "Nothing changed: your unsaved changes are being discarded. Try again in a moment.");
    assert.equal(fixture.handle().history.undo(), false);
    assert.equal(fixture.handle().history.redo(), false);
    assert.equal(fixture.handle().content.title, "Dropped", "nothing was taken, nothing was undone");
    assert.equal(fixture.host.toasts.length, 1, "told once, not on every try");
    release();
    await reverted;
    assert.deepEqual(fixture.handle().content, INITIAL);
    assert.equal(fixture.handle().change(setTitle("Typed after")), "applied");
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).title, "Typed after");
  });

  test("revert drops the local changes and the history and shows the server's content", async () => {
    const fixture = open();
    fixture.change(setTitle("Mine"));
    fixture.host.server.edit(fixture.id, setText("e2", "Exit") as (content: unknown) => unknown);
    await fixture.handle().revert();
    assert.equal(fixture.handle().content.title, "Menu");
    assert.equal(fixture.handle().content.entries[1]?.text, "Exit");
    assert.equal(fixture.handle().dirty, false);
    assert.equal(fixture.handle().history.canUndo, false);
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.host.server.saves.length, 0);
  });
});

describe("backups", () => {
  test("writes the backup after the pause and clears it after the save", async () => {
    const fixture = open();
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.backupMs - 1);
    assert.deepEqual(storedBackups(fixture.host, fixture.id), []);
    await fixture.host.clock.advance(1);
    assert.deepEqual(storedBackups(fixture.host, fixture.id), [
      {
        base: INITIAL,
        mine: { ...INITIAL, title: "A" },
        baseVersion: 0,
        dataVersion: 1,
        at: "2026-01-01T00:00:00.500Z",
        reason: "crash",
      },
    ]);
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(storedBackups(fixture.host, fixture.id), []);
  });

  test("offers a backup after a reload and restores it by a three-way merge", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    // The previous page left unsaved changes behind; meanwhile Ada changed another place.
    writeOldBackup(host, { base: INITIAL, mine: { ...INITIAL, title: "Mine" }, baseVersion: 0, dataVersion: 1, at: "2025-12-31T23:00:00.000Z" });
    host.server.edit("d1", setText("e2", "Exit") as (content: unknown) => unknown);
    const fixture = attach(host, fakeHostBridge(host), "d1");
    // The lock answers in a moment; until then the store does not know whether another tab owns the backup.
    assert.equal(fixture.store.getSnapshot().backup, null);
    await host.clock.advance(0);
    assert.deepEqual(fixture.store.getSnapshot().backup, { at: "2025-12-31T23:00:00.000Z", dataVersion: 1, needsMigration: false, reason: "crash", conflicts: 0 });
    await fixture.store.restoreBackup();
    assert.equal(fixture.handle().content.title, "Mine");
    assert.equal(fixture.handle().content.entries[1]?.text, "Exit");
    assert.equal(fixture.store.getSnapshot().backup, null);
    assert.equal(fixture.handle().history.canUndo, true);
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(serverContent(fixture).title, "Mine");
    assert.equal(serverContent(fixture).entries[1]?.text, "Exit");
  });

  test("a restore that meets newer changes of the same place holds a conflict instead of writing over them", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    writeOldBackup(host, { base: INITIAL, mine: { ...INITIAL, title: "Mine" }, baseVersion: 0, dataVersion: 1, at: "2025-12-31T23:00:00.000Z" });
    host.server.edit("d1", (content) => ({ ...(content as Table), title: "Ada's title" }));
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    await fixture.store.restoreBackup();
    assert.equal(fixture.handle().content.title, "Ada's title");
    assert.deepEqual(fixture.handle().conflicts.map((conflict) => [conflict.place, conflict.mine, conflict.theirs]), [["title", "Mine", "Ada's title"]]);
    assert.deepEqual(host.toasts, []);
  });

  test("without Web Locks, waits with the offer of a fresh backup for the lease, in case its tab is still alive", async () => {
    const host = createFakeHost({ locks: "none" });
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    writeOldBackup(host, { base: INITIAL, mine: { ...INITIAL, title: "Mine" }, baseVersion: 0, dataVersion: 1, at: new Date(host.clock.now()).toISOString() });
    const fixture = attach(host, fakeHostBridge(host), "d1");
    assert.equal(fixture.store.getSnapshot().backup, null);
    await host.clock.advance(DOCUMENT_TIMING.leaseMs);
    assert.notEqual(fixture.store.getSnapshot().backup, null);
  });

  test("restores a backup across a data version through the server's migration", async () => {
    const first = open();
    first.change(setTitle("Mine"));
    first.host.server.upgrade(first.id, 2, (content) => ({ ...(content as Table), title: `${(content as Table).title} v2` }));
    await first.handle().flush();
    assert.equal(first.state().status, "readOnly");
    // After the reload the new editor opens the migrated document and offers the old backup.
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs + DOCUMENT_TIMING.leaseMs);
    const second = attach(first.host, createSilentBridge(first.host), first.id);
    await first.host.clock.advance(0);
    assert.equal(second.handle().content.title, "Menu v2");
    assert.deepEqual(second.store.getSnapshot().backup?.needsMigration, true);
    assert.deepEqual(second.store.getSnapshot().backup?.reason, "moduleUpdated");
    await second.store.restoreBackup();
    assert.equal(second.handle().content.title, "Mine v2");
    await second.handle().flush();
    const saved = second.host.server.saves.at(-1);
    assert.equal(saved?.dataVersion, 2);
    assert.equal(saved?.problem, null);
  });

  test("refuses a restore whose migration fails and keeps the offer", async () => {
    const first = open();
    first.change(setTitle("Mine"));
    first.host.server.upgrade(first.id, 2, (content) => content);
    await first.handle().flush();
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs + DOCUMENT_TIMING.leaseMs);
    const second = attach(first.host, createSilentBridge(first.host), first.id);
    await first.host.clock.advance(0);
    second.host.server.failNext("migrate", { problem: "server", message: "Boom" });
    await second.store.restoreBackup();
    assert.notEqual(second.store.getSnapshot().backup, null);
    assert.equal(second.host.toasts.at(-1)?.kind, "error");
  });

  test("does not offer a backup of a newer data version and leaves it in the storage", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    const key = backupKey("mira", "d1");
    const newer: DocumentBackup = { base: INITIAL, mine: { ...INITIAL, title: "X" }, baseVersion: 0, dataVersion: 3, at: "2025-01-01T00:00:00.000Z" };
    host.storage?.setItem(key, JSON.stringify(newer));
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    assert.equal(fixture.store.getSnapshot().backup, null);
    assert.notEqual(host.storage?.getItem(key), null);
  });

  test("discards an offer", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    const key = backupKey("mira", "d1");
    host.storage?.setItem(key, JSON.stringify({ base: INITIAL, mine: { ...INITIAL, title: "X" }, baseVersion: 0, dataVersion: 1, at: "2025-01-01T00:00:00.000Z" }));
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    assert.notEqual(fixture.store.getSnapshot().backup, null);
    fixture.store.discardBackup();
    assert.equal(fixture.store.getSnapshot().backup, null);
    assert.equal(host.storage?.getItem(key), null);
  });

  test("tells the user once when the storage is full and keeps working", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content: INITIAL });
    const bridge = fakeHostBridge(host);
    const full = {
      getItem: () => null,
      setItem: () => {
        throw new DOMException("full", "QuotaExceededError");
      },
      removeItem: () => undefined,
      key: () => null,
      length: 0,
      clear: () => undefined,
    } as unknown as Storage;
    host.server.failNext("save", { problem: "network" });
    host.server.failNext("save", { problem: "network" });
    const fixture = attach(host, { ...bridge, storage: () => full }, "d1");
    fixture.change(setTitle("A"));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    fixture.change(setTitle("B"));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.deepEqual(
      host.toasts.filter((toast) => toast.kind === "error").map((toast) => toast.message),
      ["Unsaved changes to “Strings” aren’t backed up in this browser: its storage is full."],
    );
    await host.clock.advance(DOCUMENT_TIMING.quietMs + 3_000);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("works without a storage", async () => {
    const fixture = open({ storage: "none" });
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(fixture.host.storage, null);
  });

  test("clearBackups removes every backup of the user and nothing else", () => {
    const fixture = open();
    const storage = fixture.host.storage;
    storage?.setItem(`${BACKUP_KEY_PREFIX}:mira:a`, "{}");
    storage?.setItem(`${BACKUP_KEY_PREFIX}:mira:b`, "{}");
    storage?.setItem(`${BACKUP_KEY_PREFIX}:miranda:a`, "{}");
    storage?.setItem("other", "x");
    fixture.registry.clearBackups("mira");
    assert.equal(storage?.getItem(`${BACKUP_KEY_PREFIX}:mira:a`), null);
    assert.equal(storage?.getItem(`${BACKUP_KEY_PREFIX}:mira:b`), null);
    assert.equal(storage?.getItem(`${BACKUP_KEY_PREFIX}:miranda:a`), "{}");
    assert.equal(storage?.getItem("other"), "x");
  });
});

for (const locks of ["memory", "none"] as const) describe(`two tabs, ${locks === "memory" ? "with Web Locks" : "with leases"}`, () => {
  /**
   * Opens the document in a first tab and, a moment later, in a second.
   *
   * @returns both fixtures
   */
  async function twoTabs(): Promise<{ readonly first: Fixture; readonly second: Fixture }> {
    const first = open({ locks });
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host });
    const second = attach(peer, fakeHostBridge(peer), first.id);
    await first.host.clock.advance(0);
    return { first, second };
  }

  test("a second tab opens read-only while the first owns the document", async () => {
    const { first, second } = await twoTabs();
    assert.equal(first.store.getSnapshot().ownership, "owner");
    assert.equal(second.store.getSnapshot().ownership, "otherTab");
    assert.deepEqual(second.state(), { status: "readOnly", reason: "otherTab", message: null });
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 3);
    assert.equal(second.store.getSnapshot().ownership, "otherTab");
  });

  test("the read-only tab re-reads when the owner saved", async () => {
    const { first, second } = await twoTabs();
    first.change(setTitle("A"));
    await first.handle().flush();
    await first.host.clock.advance(0);
    assert.equal(second.handle().content.title, "A");
  });

  test("claimOwnership: the owner saves once, turns read-only, and the claimant owns the document", async () => {
    const { first, second } = await twoTabs();
    first.change(setTitle("A"));
    const claimed = second.store.claimOwnership();
    await first.host.clock.advance(0);
    await claimed;
    assert.equal(second.store.getSnapshot().ownership, "owner");
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(serverContent(first).title, "A");
    await first.host.clock.advance(0);
    assert.equal(second.handle().content.title, "A");
    second.change(setTitle("B"));
    await second.handle().flush();
    assert.equal(serverContent(second).title, "B");
  });

  test("a claim makes the owner back up what it could not save, and the claimant offers it", async () => {
    const { first, second } = await twoTabs();
    first.host.server.failNext("save", { problem: "network" });
    first.change(setTitle("Unsaved"));
    const claimed = second.store.claimOwnership();
    await first.host.clock.advance(0);
    await claimed;
    assert.equal(first.handle().dirty, false);
    assert.notEqual(second.store.getSnapshot().backup, null);
    await second.store.restoreBackup();
    assert.equal(second.handle().content.title, "Unsaved");
  });

  test("closing the owner releases the document to the other tab", async () => {
    const { first, second } = await twoTabs();
    await first.registry.close(first.id);
    await first.host.clock.advance(0);
    assert.equal(second.store.getSnapshot().ownership, "owner");
    assert.equal(second.handle().canEdit, true);
  });

  test("a claim whose answer takes longer than the lease keeps the claimant the owner and offers the late backup", async () => {
    const { first, second } = await twoTabs();
    first.change(setTitle("first's work"));
    const release = first.host.server.hold("save");
    const claimed = second.store.claimOwnership();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await claimed;
    await first.host.clock.advance(3_000);
    first.host.server.failNext("save", { problem: "network" });
    release();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(second.store.getSnapshot().ownership, "owner");
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(second.store.getSnapshot().backup?.reason, "otherTab");
    // The claimant's own saves leave the offered backup alone.
    second.change(setTitle("second's work"));
    await first.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(second).title, "second's work");
    await second.store.restoreBackup();
    // The backup's title meets the claimant's own newer one: the person decides which stays.
    assert.equal(second.handle().content.title, "second's work");
    assert.deepEqual(second.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs]), [["first's work", "second's work"]]);
    second.handle().conflicts[0]?.keepMine();
    assert.equal(second.handle().content.title, "first's work");
  });

  /**
   * Opens the document in two tabs, types a title in the first one, lets its next read stay without an answer, and
   * takes the document over in the second tab, which stops waiting for the first one after the lease.
   *
   * @param storage - the first tab's browser storage, made from the shared one, or `null` for none
   * @param content - what the document holds before
   * @param typed - what the person does in the first tab instead of typing a title
   * @returns both fixtures, and what answers the first tab's read
   */
  async function takenOverFromWaitingTab(storage: (shared: Storage) => Storage | null = (shared) => shared, content = INITIAL, typed = setTitle("typed in the first tab")): Promise<{ readonly first: Fixture; readonly second: Fixture; readonly answer: () => void }> {
    let waiting: Promise<void> | null = null;
    let answer = (): void => undefined;
    const first = open({ locks }, (bridge) => ({
      ...bridge,
      storage: () => {
        const shared = bridge.storage();
        return shared === null ? null : storage(shared);
      },
      readDocument: async (...request: Parameters<HostBridge["readDocument"]>) => {
        await waiting;
        return bridge.readDocument(...request);
      },
    }), content);
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host });
    const second = attach(peer, fakeHostBridge(peer), first.id);
    await first.host.clock.advance(0);
    waiting = new Promise((resolve) => {
      answer = resolve;
    });
    void first.store.refresh();
    first.change(typed);
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    const claimed = second.store.claimOwnership();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await claimed;
    assert.equal(second.store.getSnapshot().ownership, "owner");
    return { first, second, answer };
  }

  test("a tab whose document was taken over while it waited for the server does not save what was undone since", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    await second.store.restoreBackup();
    assert.equal(second.handle().content.title, "typed in the first tab");
    second.handle().history.undo();
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(serverContent(first).title, INITIAL.title);
    assert.equal(second.handle().content.title, INITIAL.title);
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(first.handle().content.title, INITIAL.title);
    assert.equal(second.store.getSnapshot().backup, null, "what the person restored and undid is not offered again");
  });

  test("a tab whose document was taken over while it waited for the server leaves what nobody restored as a backup", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(serverContent(first).title, INITIAL.title);
    await second.store.restoreBackup();
    assert.equal(second.handle().content.title, "typed in the first tab");
  });

  test("a tab whose document was taken over while it waited saves what its browser cannot keep in a backup", async () => {
    const { first, answer } = await takenOverFromWaitingTab(() => null);
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(serverContent(first).title, "typed in the first tab");
  });

  test("what is typed in the old tab after its backup was restored in the new one is offered there", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    await second.store.restoreBackup();
    second.handle().history.undo();
    first.change(setText("e1", "typed later"));
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(serverContent(first).title, INITIAL.title);
    assert.notEqual(second.store.getSnapshot().backup, null);
    await second.store.restoreBackup();
    assert.equal(second.handle().content.entries[0]?.text, "typed later");
  });

  /**
   * Answers the first tab's read, lets it finish giving the document up, and discards every backup offered from then
   * on, telling what they held.
   *
   * @param tabs - the fixtures, and what answers the first tab's read
   * @returns the title and the first entry's text of every backup offered, in the order they were discarded
   */
  async function offeredAfterwards({ first, second, answer }: Awaited<ReturnType<typeof takenOverFromWaitingTab>>): Promise<[string, string][]> {
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(first.handle().content.title, serverContent(first).title, "the old tab shows what is saved");
    const offered: [string, string][] = [];
    while (second.store.getSnapshot().backup !== null) {
      const kept = readBackups(first.host.storage, first.bridge.currentUser().username, first.id)
        .map((stored) => stored.backup)
        .sort((left, right) => right.at.localeCompare(left.at))[0]?.mine as Table;
      offered.push([kept.title, kept.entries[0]?.text ?? ""]);
      assert.ok(offered.length < 5, "a discarded backup does not come back");
      second.store.discardBackup();
    }
    return offered;
  }

  test("a backup discarded in the new tab is neither saved nor offered again by the old one", async () => {
    const tabs = await takenOverFromWaitingTab();
    tabs.second.store.discardBackup();
    assert.equal(tabs.second.store.getSnapshot().backup, null);
    assert.deepEqual(await offeredAfterwards(tabs), []);
    assert.equal(serverContent(tabs.first).title, INITIAL.title);
  });

  for (const wait of [0, DOCUMENT_TIMING.backupMs]) {
    const when = wait === 0 ? "right before" : "a while before";

    test(`what is typed in the old tab ${when} its offered backup is discarded is offered again`, async () => {
      const tabs = await takenOverFromWaitingTab();
      tabs.first.change(setText("e1", "typed beyond"));
      await tabs.first.host.clock.advance(wait);
      tabs.second.store.discardBackup();
      assert.deepEqual(await offeredAfterwards(tabs), [["typed in the first tab", "typed beyond"]]);
    });
  }

  for (const wait of [0, DOCUMENT_TIMING.backupMs]) {
    test(`what is typed in the old tab after its backup was discarded is offered, ${wait === 0 ? "also at the last moment" : "once the old tab backed it up"}`, async () => {
      const tabs = await takenOverFromWaitingTab();
      tabs.second.store.discardBackup();
      tabs.first.change(setText("e1", "typed beyond"));
      await tabs.first.host.clock.advance(wait);
      assert.deepEqual(await offeredAfterwards(tabs), [["typed in the first tab", "typed beyond"]]);
      assert.equal(serverContent(tabs.first).entries[0]?.text, "Start");
    });
  }

  test("a discard meets only the backup that was offered, not the newer one the old tab put in its place", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    first.change(setText("e1", "typed beyond"));
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    second.store.discardBackup();
    assert.notEqual(second.store.getSnapshot().backup, null, "the newer backup is offered in its place at once");
    // The old tab is gone for good: only its backup still holds what was typed.
    await first.registry.close(first.id, { save: false });
    await second.store.restoreBackup();
    assert.equal(second.handle().content.entries[0]?.text, "typed beyond");
    answer();
  });

  test("a backup written again with the same content is discarded with the one that was offered", async () => {
    const tabs = await takenOverFromWaitingTab();
    await tabs.first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    tabs.first.store.backup();
    tabs.second.store.discardBackup();
    assert.equal(tabs.second.store.getSnapshot().backup, null);
    assert.deepEqual(await offeredAfterwards(tabs), []);
  });

  test("a second discard covers what the old tab typed beyond the first one", async () => {
    const tabs = await takenOverFromWaitingTab();
    tabs.first.change(setText("e1", "typed beyond"));
    await tabs.first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    tabs.second.store.discardBackup();
    tabs.second.store.discardBackup();
    assert.equal(tabs.second.store.getSnapshot().backup, null);
    assert.deepEqual(await offeredAfterwards(tabs), []);
  });

  test("what the old tab typed beyond a discarded backup is saved when its browser keeps no further one", async () => {
    let full = false;
    const tabs = await takenOverFromWaitingTab((storage) => new Proxy(storage, {
      get: (target, name) => {
        if (name === "setItem" && full) {
          return () => {
            throw Object.assign(new Error("full"), { name: "QuotaExceededError" });
          };
        }
        const value: unknown = Reflect.get(target, name, target);
        return typeof value === "function" ? (value.bind(target) as unknown) : value;
      },
    }));
    tabs.second.store.discardBackup();
    full = true;
    tabs.first.change(setText("e1", "typed beyond"));
    assert.deepEqual(await offeredAfterwards(tabs), []);
    assert.equal(serverContent(tabs.first).entries[0]?.text, "typed beyond");
  });

  test("a discard in one document leaves the other document of the same two tabs alone", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    const other = first.host.server.add({ id: "d2", module: "acme.notes", type: "table", name: "More", content: INITIAL });
    const open2 = (tab: Fixture): DocumentStore => tab.registry.open(PROJECT, other, TABLE as never);
    const old = open2(first);
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const next = open2(second);
    await first.host.clock.advance(0);
    void old.refresh();
    (old.getSnapshot().handle as DocumentHandle<Table>).change(setTitle("typed in the other document"));
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    const claimed = next.claimOwnership();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    await claimed;
    assert.equal(next.getSnapshot().ownership, "owner");
    second.store.discardBackup();
    assert.notEqual(next.getSnapshot().backup, null);
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(old.getSnapshot().ownership, "otherTab");
    assert.equal(second.store.getSnapshot().backup, null);
    assert.equal(serverContent(first).title, INITIAL.title);
    await next.restoreBackup();
    assert.equal((next.getSnapshot().handle as DocumentHandle<Table>).content.title, "typed in the other document");
  });

  test("a restore into a full storage keeps the old tab's copy until the server has the changes", async () => {
    const { first, answer, second } = await takenOverFromWaitingTab();
    const { storage } = first.host;
    assert.ok(storage !== null);
    const write = storage.setItem.bind(storage);
    storage.setItem = () => {
      throw Object.assign(new Error("full"), { name: "QuotaExceededError" });
    };
    const copies = (): number => readBackups(storage, first.bridge.currentUser().username, first.id).length;
    await second.store.restoreBackup();
    assert.equal(second.handle().content.title, "typed in the first tab");
    assert.equal(second.store.getSnapshot().backup, null, "what was restored is not offered again");
    assert.equal(copies(), 1, "until then the old tab's copy is the only one that survives a crash");
    await second.handle().flush();
    assert.equal(serverContent(second).title, "typed in the first tab");
    assert.equal(copies(), 0);
    storage.setItem = write;
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(second.store.getSnapshot().backup, null);
    assert.equal(copies(), 0);
  });

  test("a restore into a full storage that is taken back ends the old tab's copy", async () => {
    const { first, answer, second } = await takenOverFromWaitingTab();
    const { storage } = first.host;
    assert.ok(storage !== null);
    storage.setItem = () => {
      throw Object.assign(new Error("full"), { name: "QuotaExceededError" });
    };
    const copies = (): number => readBackups(storage, first.bridge.currentUser().username, first.id).length;
    await second.store.restoreBackup();
    assert.equal(copies(), 1);
    second.handle().history.undo();
    assert.equal(copies(), 0);
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(serverContent(first).title, INITIAL.title);
    assert.equal(second.store.getSnapshot().backup, null);
  });

  for (const decide of ["discarded", "restored and undone"] as const) {
    test(`a backup ${decide} stays decided when the old tab's late answer brings a newer version`, async () => {
      const { first, answer, second } = await takenOverFromWaitingTab();
      if (decide === "discarded") {
        second.store.discardBackup();
      } else {
        await second.store.restoreBackup();
        second.handle().history.undo();
      }
      second.change(setText("e1", "saved in the second tab"));
      await second.handle().flush();
      answer();
      await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
      assert.equal(second.store.getSnapshot().backup, null, "what the person decided about is not offered again");
      assert.equal(serverContent(first).title, INITIAL.title);
      assert.equal(first.handle().content.entries[0]?.text, "saved in the second tab");
    });

    test(`a backup ${decide} stays decided when the second tab saved another value there`, async () => {
      const { first, answer, second } = await takenOverFromWaitingTab();
      if (decide === "discarded") {
        second.store.discardBackup();
      } else {
        await second.store.restoreBackup();
        second.handle().history.undo();
      }
      second.change(setTitle("decided in the second tab"));
      await second.handle().flush();
      answer();
      await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
      assert.equal(second.store.getSnapshot().backup, null);
      assert.equal(serverContent(first).title, "decided in the second tab");
    });

    test(`what is typed after a backup was ${decide} is offered also when a late answer brings a newer version`, async () => {
      const { first, answer, second } = await takenOverFromWaitingTab();
      if (decide === "discarded") {
        second.store.discardBackup();
      } else {
        await second.store.restoreBackup();
        second.handle().history.undo();
      }
      second.change(setText("e1", "saved in the second tab"));
      await second.handle().flush();
      first.change(setTitle("typed in the first tab, and on"));
      answer();
      await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
      await second.store.restoreBackup();
      assert.equal(second.handle().content.title, "typed in the first tab, and on");
      assert.equal(second.handle().content.entries[0]?.text, "saved in the second tab");
    });
  }

  /**
   * Opens the document in a tab whose page can be frozen: its timers, messages and lost locks then wait, and arrive
   * one after the other, in the order they came, when it wakes.
   *
   * @returns the tab, and what freezes and wakes its page
   */
  function openFreezable(): { readonly first: Fixture; readonly freeze: () => void; readonly wake: () => Promise<void> } {
    let frozen = false;
    const held: (() => void)[] = [];
    const inTab = (run: () => void): void => {
      if (frozen) {
        held.push(run);
      } else {
        run();
      }
    };
    const first = open({ locks }, (bridge) => {
      const shared = bridge.locks?.() ?? null;
      return {
        ...bridge,
        clock: { now: () => bridge.clock.now(), schedule: (run, delayMs) => bridge.clock.schedule(() => inTab(run), delayMs) },
        channel: (name) => {
          const channel = bridge.channel(name);
          return channel === null ? null : { postMessage: (message) => channel.postMessage(message), subscribe: (listener) => channel.subscribe((message) => inTab(() => listener(message))), close: () => channel.close() };
        },
        locks: () =>
          shared === null
            ? null
            : {
                request: (name, options, callback) =>
                  new Promise((resolve, reject) => {
                    shared.request(name, options, callback).then(() => inTab(resolve), (error: unknown) => inTab(() => reject(error as Error)));
                  }),
              },
      };
    });
    return {
      first,
      freeze: () => (frozen = true),
      wake: async () => {
        frozen = false;
        for (const run of held.splice(0)) {
          run();
          await new Promise((resolve) => setImmediate(resolve));
        }
      },
    };
  }

  for (const when of ["before its save", "while its save was due", "after its save failed"] as const) {
    test(`a tab frozen ${when} does not save over what was decided in the tab that took over`, async () => {
      const { first, freeze, wake } = openFreezable();
      const { clock } = first.host;
      await clock.advance(DOCUMENT_TIMING.heartbeatMs);
      const peer = createFakeHost({ peer: first.host });
      const second = attach(peer, fakeHostBridge(peer), first.id);
      await clock.advance(0);
      if (when === "after its save failed") {
        first.host.server.failNext("save", { problem: "network" });
      }
      first.change(setTitle("typed in the first tab"));
      await clock.advance(when === "after its save failed" ? DOCUMENT_TIMING.quietMs : DOCUMENT_TIMING.backupMs);
      freeze();
      if (when === "while its save was due") {
        await clock.advance(DOCUMENT_TIMING.quietMs);
      }
      const claimed = second.store.claimOwnership();
      await clock.advance(DOCUMENT_TIMING.leaseMs);
      await claimed;
      await second.store.restoreBackup();
      assert.equal(second.handle().content.title, "typed in the first tab");
      second.handle().history.undo();
      await wake();
      await clock.advance(DOCUMENT_TIMING.leaseMs * 2);
      assert.equal(serverContent(first).title, INITIAL.title);
      assert.equal(second.store.getSnapshot().ownership, "owner");
      assert.equal(first.store.getSnapshot().ownership, "otherTab");
      assert.equal(second.store.getSnapshot().backup, null);
    });
  }

  test("a tab that wakes after its document was taken over leaves what nobody decided about as a backup", async () => {
    const { first, freeze, wake } = openFreezable();
    const { clock } = first.host;
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host });
    const second = attach(peer, fakeHostBridge(peer), first.id);
    await clock.advance(0);
    first.change(setTitle("typed in the first tab"));
    freeze();
    const claimed = second.store.claimOwnership();
    await clock.advance(DOCUMENT_TIMING.leaseMs);
    await claimed;
    assert.equal(second.store.getSnapshot().backup, null, "the frozen tab wrote none");
    await wake();
    await clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    await second.store.restoreBackup();
    assert.equal(second.handle().content.title, "typed in the first tab");
  });

  test("a claim of a third tab does not stop the old one from saving while it gives the document up in time", async () => {
    let waiting: Promise<void> | null = null;
    let answer = (): void => undefined;
    const first = open({ locks }, (bridge) => ({
      ...bridge,
      readDocument: async (...request: Parameters<HostBridge["readDocument"]>) => {
        await waiting;
        return bridge.readDocument(...request);
      },
    }));
    const { clock } = first.host;
    await clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const join = async (): Promise<Fixture> => {
      const peer = createFakeHost({ peer: first.host });
      const tab = attach(peer, fakeHostBridge(peer), first.id);
      await clock.advance(1);
      return tab;
    };
    const [second, third] = [await join(), await join()];
    waiting = new Promise((resolve) => {
      answer = resolve;
    });
    void first.store.refresh();
    first.change(setTitle("typed in the first tab"));
    void second.store.claimOwnership();
    await clock.advance(DOCUMENT_TIMING.leaseMs / 4);
    void third.store.claimOwnership();
    await clock.advance(DOCUMENT_TIMING.leaseMs / 4);
    answer();
    await clock.advance(DOCUMENT_TIMING.leaseMs * 3);
    assert.equal(serverContent(first).title, "typed in the first tab");
    assert.equal([first, second, third].filter((tab) => tab.store.getSnapshot().ownership === "owner").length, 1);
  });

  for (const when of ["while the old one still gives the document up", "after the old one gave the document up"] as const) {
    test(`when the new tab closes ${when}, the old one goes on with its changes and saves them`, async () => {
      const { first, second, answer } = await takenOverFromWaitingTab();
      if (when === "after the old one gave the document up") {
        answer();
        await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
        assert.equal(first.store.getSnapshot().ownership, "otherTab");
      }
      const copies = (): number => readBackups(first.host.storage, first.bridge.currentUser().username, first.id).length;
      assert.equal(copies(), 1);
      await second.registry.close(second.id);
      answer();
      await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
      assert.equal(first.store.getSnapshot().ownership, "owner", "nobody else has the document");
      assert.equal(first.handle().content.title, "typed in the first tab");
      assert.equal(serverContent(first).title, "typed in the first tab");
      assert.equal(first.store.getSnapshot().backup, null);
      assert.equal(copies(), 0);
    });
  }

  test("when the new tab closes after a decision, the old one only offers what it held beyond it", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    first.change(setText("e1", "typed later"));
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    second.store.discardBackup();
    await second.registry.close(second.id);
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    assert.equal(first.store.getSnapshot().ownership, "owner");
    assert.equal(serverContent(first).title, INITIAL.title, "what the person discarded is not saved unasked");
    assert.notEqual(first.store.getSnapshot().backup, null);
    await first.store.restoreBackup();
    assert.equal(first.handle().content.entries[0]?.text, "typed later");
  });

  test("when both tabs close after a takeover, what was typed is offered at the next opening", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    await second.registry.close(second.id);
    await first.registry.close(first.id, { save: false });
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 3);
    const next = attach(first.host, fakeHostBridge(first.host), first.id);
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs);
    if (serverContent(first).title !== "typed in the first tab") {
      await next.store.restoreBackup();
    }
    assert.equal(next.handle().content.title, "typed in the first tab");
  });

  test("a tab that gave the document up says that its changes wait in the other one, until they are decided about", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    assert.equal(first.store.getSnapshot().changesLeft, false, "still giving the document up");
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(first.store.getSnapshot().changesLeft, true);
    assert.equal(second.store.getSnapshot().changesLeft, false);
    await second.store.restoreBackup();
    await second.handle().flush();
    await first.host.clock.advance(0);
    assert.equal(first.store.getSnapshot().changesLeft, false, "they are saved now");
  });

  for (const [before, notes] of [["absent", undefined], ["null", null], ["ambiguous", [{ id: "n1", text: "a" }, { id: "n1", text: "b" }]]] as const) {
    for (const decide of ["discarded", "restored and undone"] as const) {
      test(`what is typed into a list that was ${before} after its backup was ${decide} is offered again`, async () => {
        const later = [{ id: "n1", text: "one, reworded" }, { id: "n2", text: "two" }];
        const content: Table = notes === undefined ? INITIAL : { ...INITIAL, notes };
        const { first, second, answer } = await takenOverFromWaitingTab(undefined, content, (table) => ({ ...table, notes: [{ id: "n1", text: "one" }] }));
        if (decide === "discarded") {
          second.store.discardBackup();
        } else {
          await second.store.restoreBackup();
          second.handle().history.undo();
        }
        first.change((table) => ({ ...table, notes: later }));
        answer();
        await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
        assert.equal(first.store.getSnapshot().ownership, "otherTab");
        assert.notEqual(second.store.getSnapshot().backup, null, "nobody saw what was typed later");
        await second.store.restoreBackup();
        assert.deepEqual(second.handle().content.notes, later);
      });
    }
  }

  for (const back of ["when the new tab closes", "when the person goes on editing there"] as const) {
    for (const decided of [false, true]) {
      test(`${back}, the old tab ${decided ? "asks before it puts its changes over what was saved meanwhile" : "goes on by itself while nothing was saved meanwhile"}`, async () => {
        const { first, second, answer } = await takenOverFromWaitingTab();
        answer();
        await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
        if (decided) {
          // The title ends as it was, so that nothing but the version tells that somebody settled on it.
          for (const title of ["another title", INITIAL.title]) {
            second.change(setTitle(title));
            await second.handle().flush();
          }
        }
        if (back === "when the new tab closes") {
          await second.registry.close(second.id);
        } else {
          await first.store.claimOwnership();
        }
        await first.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
        assert.equal(first.store.getSnapshot().ownership, "owner");
        assert.equal(serverContent(first).title, decided ? INITIAL.title : "typed in the first tab");
        assert.equal(first.store.getSnapshot().backup === null, !decided);
        if (decided) {
          await first.store.restoreBackup();
          assert.equal(first.handle().content.title, "typed in the first tab", "the person decided");
        }
      });
    }
  }

  test("the old tab asks before it puts its changes over what it heard of late", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    for (const title of ["another title", INITIAL.title]) {
      second.change(setTitle(title));
      await second.handle().flush();
    }
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    await second.registry.close(second.id);
    await first.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(first.store.getSnapshot().ownership, "owner");
    assert.equal(serverContent(first).title, INITIAL.title);
    assert.notEqual(first.store.getSnapshot().backup, null);
  });

  test("the old tab asks before it goes on while the server cannot be read", async () => {
    const { first, second, answer } = await takenOverFromWaitingTab();
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    first.host.server.failNext("read", { problem: "network" });
    first.host.server.failNext("read", { problem: "network" });
    await second.registry.close(second.id);
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    assert.equal(first.store.getSnapshot().ownership, "owner");
    assert.equal(first.handle().content.title, INITIAL.title);
    assert.notEqual(first.store.getSnapshot().backup, null);
  });

  test("a restore into a full storage that is reverted ends the old tab's copy", async () => {
    const { first, answer, second } = await takenOverFromWaitingTab();
    const { storage } = first.host;
    assert.ok(storage !== null);
    storage.setItem = () => {
      throw Object.assign(new Error("full"), { name: "QuotaExceededError" });
    };
    const copies = (): number => readBackups(storage, first.bridge.currentUser().username, first.id).length;
    await second.store.restoreBackup();
    assert.equal(copies(), 1);
    await second.handle().revert();
    assert.equal(second.handle().content.title, INITIAL.title);
    assert.equal(copies(), 0);
    answer();
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    await second.registry.close(second.id);
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(first.store.getSnapshot().ownership, "owner");
    assert.equal(serverContent(first).title, INITIAL.title, "what the person reverted is not saved unasked");
    assert.equal(first.store.getSnapshot().backup, null);
  });

  for (const decide of ["discards them", "restores them", "restores and undoes them"] as const) {
    test(`a tab stops saying that its changes wait once the person ${decide} in the other one`, async () => {
      const { first, second, answer } = await takenOverFromWaitingTab();
      answer();
      await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
      assert.equal(first.store.getSnapshot().changesLeft, true);
      let told = 0;
      first.store.subscribe(() => told++);
      if (decide === "discards them") {
        second.store.discardBackup();
      } else {
        await second.store.restoreBackup();
        if (decide === "restores and undoes them") {
          second.handle().history.undo();
        }
      }
      await first.host.clock.advance(0);
      assert.equal(first.store.getSnapshot().changesLeft, false);
      assert.ok(told > 0, "what shows it hears of it");
      assert.equal(serverContent(first).title, INITIAL.title, "without a save");
    });
  }

  test("a tab that saved everything before it gave the document up left no changes", async () => {
    const first = open({ locks });
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host });
    const second = attach(peer, fakeHostBridge(peer), first.id);
    await first.host.clock.advance(0);
    first.change(setTitle("typed in the first tab"));
    await second.store.claimOwnership();
    assert.equal(first.store.getSnapshot().ownership, "otherTab");
    assert.equal(first.store.getSnapshot().changesLeft, false);
  });

  test("ignores another user's tab", async () => {
    const first = open({ locks });
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host, user: { username: "ada", displayName: "Ada" } });
    const second = attach(peer, fakeHostBridge(peer), first.id);
    await first.host.clock.advance(DOCUMENT_TIMING.leaseMs * 2);
    assert.equal(first.store.getSnapshot().ownership, "owner");
    assert.equal(second.store.getSnapshot().ownership, "owner");
  });
});

describe("tabs without a channel and without locks", () => {
  test("both own the document, and one tab's save never removes the other's backup", async () => {
    const first = open({ locks: "none" }, (bridge) => ({ ...bridge, channel: () => null }));
    const peer = createFakeHost({ peer: first.host });
    const second = attach(peer, { ...fakeHostBridge(peer), channel: () => null }, first.id);
    assert.equal(second.store.getSnapshot().ownership, "owner");
    first.host.server.failNext("save", { problem: "network" });
    first.change(setTitle("first offline"));
    await first.host.clock.advance(DOCUMENT_TIMING.quietMs);
    second.change(setText("e1", "second saved"));
    await first.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(serverContent(second).entries[0]?.text, "second saved");
    assert.equal(storedBackups(first.host, first.id).length, 1);
  });
});

describe("the registry", () => {
  test("returns the open store, takes a newer seed and refuses a type of another document", async () => {
    const fixture = open();
    const read = fixture.host.server.edit(fixture.id, setTitle("Ada's") as (content: unknown) => unknown);
    assert.equal(fixture.registry.open(PROJECT, read, TABLE as never), fixture.store);
    assert.equal(fixture.handle().content.title, "Ada's");
    const other = documentType("acme.notes", "other");
    assert.throws(() => fixture.registry.open(PROJECT, read, other as never), /is of type acme\.notes\/table/);
    assert.equal(fixture.registry.find(fixture.id), fixture.store);
    assert.equal(fixture.registry.find("nope"), null);
  });

  test("lists dirty stores, backs them up and closes with one save", async () => {
    const fixture = open();
    fixture.change(setTitle("A"));
    assert.deepEqual(fixture.registry.dirtyStores(), [fixture.store]);
    fixture.registry.backupAll();
    assert.equal(storedBackups(fixture.host, fixture.id).length, 1);
    await fixture.registry.close(fixture.id);
    assert.equal(serverContent(fixture).title, "A");
    assert.equal(fixture.registry.find(fixture.id), null);
    assert.deepEqual(fixture.registry.dirtyStores(), []);
    await fixture.registry.close(fixture.id);
  });

  test("backs up with the reason given, and keeps the reason given last without one", () => {
    const fixture = open();
    fixture.change(setTitle("A"));
    fixture.registry.backupAll();
    assert.equal(storedBackups(fixture.host, fixture.id)[0]?.reason, "crash");
    fixture.registry.backupAll("moduleUpdated");
    assert.equal(storedBackups(fixture.host, fixture.id)[0]?.reason, "moduleUpdated");
    fixture.registry.backupAll();
    assert.equal(storedBackups(fixture.host, fixture.id)[0]?.reason, "moduleUpdated");
  });

  test("closes without a save when asked to, keeping the changes in the backup", async () => {
    let saves = 0;
    const fixture = open({}, (bridge) => ({
      ...bridge,
      saveContent: (...args: Parameters<HostBridge["saveContent"]>) => {
        saves++;
        return bridge.saveContent(...args);
      },
    }));
    fixture.change(setTitle("A"));
    await fixture.registry.close(fixture.id, { save: false });
    assert.equal(saves, 0);
    assert.equal(serverContent(fixture).title, INITIAL.title);
    assert.equal(fixture.registry.find(fixture.id), null);
    assert.deepEqual((storedBackups(fixture.host, fixture.id)[0]?.mine as Table | undefined)?.title, "A");
  });

  test("closes at once when offline and keeps the backup", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "network" });
    fixture.change(setTitle("A"));
    await fixture.registry.close(fixture.id);
    assert.equal(storedBackups(fixture.host, fixture.id).length, 1);
  });

  test("opens a store without a type with the JSON as it is and adopts a type later", () => {
    const host = createFakeHost();
    const read = host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    const registry = createDocumentStoreRegistry(fakeHostBridge(host));
    const store = registry.open(PROJECT, read, null);
    assert.equal(store.documentType, null);
    assert.deepEqual(store.getSnapshot().handle.content, INITIAL);
    registry.open(PROJECT, read, TABLE as never);
    assert.equal(store.documentType, TABLE);
  });

  test("throws what parse throws for the seed", () => {
    const host = createFakeHost();
    const read = host.server.add({ id: "d1", module: "acme.notes", type: "broken", content: {} });
    const broken = documentType("acme.notes", "broken", {
      parse: () => {
        throw new Error("bad content");
      },
    });
    const registry = createDocumentStoreRegistry(fakeHostBridge(host));
    assert.throws(() => registry.open(PROJECT, read, broken as never), /bad content/);
  });
});

describe("no step loses data", () => {
  /**
   * Opens a store whose bridge holds the answer of the first save back until the test lets it through, while the
   * server has stored the content already.
   *
   * @returns the fixture and the function that lets the answer through
   */
  function openWithSlowAnswer(): { readonly fixture: Fixture; readonly answer: () => void } {
    let answer: () => void = () => undefined;
    let holding = true;
    const fixture = open({}, (bridge) => ({
      ...bridge,
      saveContent: async (...args: Parameters<HostBridge["saveContent"]>) => {
        const result = await bridge.saveContent(...args);
        if (holding) {
          holding = false;
          await new Promise<void>((resolve) => {
            answer = resolve;
          });
        }
        return result;
      },
    }));
    return { fixture, answer: () => answer() };
  }

  test("a newer seed during a save never lowers the base version", async () => {
    const { fixture, answer } = openWithSlowAnswer();
    fixture.change(setTitle("Mine"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs); // stored as version 1, the answer pending
    const adas = fixture.host.server.edit(fixture.id, setText("e1", "Ada") as (content: unknown) => unknown); // version 2
    fixture.registry.open(PROJECT, adas, TABLE as never);
    answer();
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.store.getSnapshot().summary.version, 2);
    assert.equal(fixture.handle().dirty, false);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(fixture.host.server.saves.length, 1, "no further save, and no conflict");
    assert.equal(fixture.handle().content.title, "Mine");
    assert.equal(fixture.handle().content.entries[0]?.text, "Ada");
    const versions = fixture.host.savedSummaries.map((summary) => summary.version);
    assert.deepEqual(versions, [...versions].sort((left, right) => left - right), "the shell never hears of an older version after a newer one");
  });

  test("a newer seed during a save never brings back a value another user replaced since", async () => {
    const { fixture, answer } = openWithSlowAnswer();
    fixture.change(setTitle("Mine"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    const typo = fixture.host.server.edit(fixture.id, setText("e1", "Ada typo") as (content: unknown) => unknown);
    fixture.registry.open(PROJECT, typo, TABLE as never);
    answer();
    await fixture.host.clock.advance(0);
    fixture.host.server.edit(fixture.id, setText("e1", "Ada fixed") as (content: unknown) => unknown);
    fixture.change(setTitle("Mine 2"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).entries[0]?.text, "Ada fixed");
    assert.equal(serverContent(fixture).title, "Mine 2");
  });

  test("opening a document again while its close still saves keeps the store, and nothing typed after is lost", async () => {
    const fixture = open();
    fixture.change(setTitle("before close"));
    const release = fixture.host.server.hold("save");
    const closing = fixture.registry.close(fixture.id);
    await fixture.host.clock.advance(0);
    const read = fixture.host.server.get(fixture.id);
    assert.ok(read !== null);
    const again = fixture.registry.open(PROJECT, read, TABLE as never);
    release();
    await closing;
    assert.equal(again.getSnapshot().handle.canEdit, true);
    again.getSnapshot().handle.change(setTitle("typed after reopen") as (content: unknown) => unknown);
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).title, "typed after reopen");
    assert.equal(fixture.registry.find(fixture.id), again);
  });

  test("a closed store shows that it can no longer be edited", async () => {
    const fixture = open();
    const store = fixture.store;
    await fixture.registry.close(fixture.id);
    assert.equal(store.getSnapshot().handle.canEdit, false);
  });

  test("an offered backup survives the store's own backups, saves and reloads until the user decides", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content: INITIAL });
    // The first page never reaches the server again: it is offline, and then it crashes.
    const offline: HostBridge = {
      ...createSilentBridge(host),
      saveContent: () => Promise.resolve({ kind: "problem", problem: "network", status: 0, message: "offline" }),
    };
    const first = attach(host, offline, "d1");
    first.change(setText("e1", "yesterday's work"));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    // A reload offers the backup.
    const second = attach(host, createSilentBridge(host), "d1");
    await host.clock.advance(DOCUMENT_TIMING.leaseMs);
    assert.notEqual(second.store.getSnapshot().backup, null);
    // A quick fix before answering the banner: backed up while offline, then saved.
    host.server.failNext("save", { problem: "network" });
    second.change(setTitle("quick fix"));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    await host.clock.advance(DOCUMENT_TIMING.retryFirstMs);
    assert.equal(serverContent(second).title, "quick fix");
    assert.notEqual(second.store.getSnapshot().backup, null);
    // Closing and reloading still offer it.
    await second.registry.close("d1");
    const third = attach(host, createSilentBridge(host), "d1");
    await host.clock.advance(DOCUMENT_TIMING.leaseMs);
    assert.equal(third.store.getSnapshot().backup?.reason, "crash");
    await third.store.restoreBackup();
    assert.equal(third.handle().content.entries[0]?.text, "yesterday's work");
    assert.equal(third.handle().content.title, "quick fix");
    await third.handle().flush();
    assert.deepEqual(storedBackups(host, "d1"), []);
  });

  test("offers every backup of the user for the document, the newest first", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    writeOldBackup(host, { base: INITIAL, mine: { ...INITIAL, title: "Older" }, baseVersion: 0, dataVersion: 1, at: "2025-12-30T00:00:00.000Z" });
    host.storage?.setItem(
      backupKey("mira", "d1", "tab-x.1"),
      JSON.stringify({ base: INITIAL, mine: setText("e2", "Newer")(INITIAL), baseVersion: 0, dataVersion: 1, at: "2025-12-31T00:00:00.000Z", reason: "otherTab" }),
    );
    const fixture = attach(host, fakeHostBridge(host), "d1");
    await host.clock.advance(0);
    assert.equal(fixture.store.getSnapshot().backupCount, 2);
    assert.deepEqual(fixture.store.getSnapshot().backup, { at: "2025-12-31T00:00:00.000Z", dataVersion: 1, needsMigration: false, reason: "otherTab", conflicts: 0 });
    await fixture.store.restoreBackup();
    assert.equal(fixture.store.getSnapshot().backup?.at, "2025-12-30T00:00:00.000Z");
    fixture.store.discardBackup();
    assert.equal(fixture.store.getSnapshot().backup, null);
    assert.equal(fixture.handle().content.entries[1]?.text, "Newer");
    assert.equal(fixture.handle().content.title, "Menu");
  });

  test("undo merged with others' changes is checked like any merge", async () => {
    const fixture = open();
    fixture.change((table) => ({ ...table, entries: table.entries.map((entry) => (entry.id === "e1" ? { ...entry, key: "menu.load" } : entry)) }));
    await fixture.handle().flush();
    fixture.host.server.edit(fixture.id, (content) => ({
      ...(content as Table),
      entries: [...(content as Table).entries, { id: "e3", key: "menu.start", text: "Ada's" }],
    }));
    await fixture.store.refresh();
    fixture.handle().history.undo();
    assert.deepEqual(fixture.state(), { status: "review" });
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(duplicateKeys(serverContent(fixture)), []);
  });

  test("a read-only tab's revert leaves the owner's backup alone", async () => {
    const first = open();
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host });
    const second = attach(peer, fakeHostBridge(peer), first.id);
    await first.host.clock.advance(0);
    assert.equal(second.store.getSnapshot().ownership, "otherTab");
    first.host.server.failNext("save", { problem: "network" });
    first.change(setTitle("Unsaved"));
    await first.host.clock.advance(DOCUMENT_TIMING.backupMs);
    assert.equal(storedBackups(first.host, first.id).length, 1);
    await second.handle().revert();
    assert.equal(storedBackups(first.host, first.id).length, 1);
  });

  test("a 403 from an expired token keeps every keystroke and saves it on the retry", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "forbidden" });
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(fixture.state().status, "failed");
    assert.equal(fixture.handle().canEdit, true);
    assert.deepEqual(fixture.host.permissionRefreshes, [PROJECT]);
    fixture.change(setTitle("AB"));
    assert.equal(fixture.handle().content.title, "AB");
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryFirstMs + DOCUMENT_TIMING.quietMs);
    assert.equal(serverContent(fixture).title, "AB");
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("resuming as another user keeps the changes in the first user's backup and saves nothing", async () => {
    let user = { username: "mira", displayName: "Mira", administrator: false };
    const fixture = open({}, (bridge) => ({ ...bridge, currentUser: () => user }));
    fixture.host.server.failNext("save", { problem: "unauthenticated" });
    fixture.change(setTitle("Mira's"));
    await fixture.handle().flush();
    user = { username: "ada", displayName: "Ada", administrator: false };
    fixture.registry.resume();
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.host.server.saves.length, 1);
    assert.equal(fixture.handle().canEdit, false);
    assert.equal(storedBackups(fixture.host, fixture.id, "mira").length, 1);
    assert.equal(storedBackups(fixture.host, fixture.id, "ada").length, 0);
  });

  test("a bridge that throws is a failure that is retried, not a store stuck in pending", async () => {
    let throwing = 1;
    const fixture = open({}, (bridge) => ({
      ...bridge,
      saveContent: (...args: Parameters<HostBridge["saveContent"]>) => {
        if (throwing > 0) {
          throwing--;
          throw new TypeError("fetch failed");
        }
        return bridge.saveContent(...args);
      },
    }));
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.equal(fixture.state().status, "failed");
    await fixture.host.clock.advance(DOCUMENT_TIMING.retryFirstMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.equal(fixture.store.fault(), null);
  });
});

describe("a document read with its head alone", () => {
  /** The whole form of the board the tests open. */
  const BOARD = { head: { title: "Board" }, parts: { "cells/a": { values: [1] } } };

  /**
   * Opens a board stored in parts as the shell opens it: with its head alone.
   *
   * @param host - the host holding the board as `d1`
   * @returns the store
   */
  function openHead(host: FakeHost): DocumentStore {
    return createDocumentStoreRegistry(fakeHostBridge(host)).open(PROJECT, host.server.opened("d1"), null);
  }

  test("refuses change with a warning that names the parts hooks, shows canEdit false, and never saves", async (context: TestContext) => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: BOARD, parted: true });
    const warn = context.mock.method(console, "warn", () => undefined);
    const store = openHead(host);
    assert.equal(store.headOnly, true);
    assert.equal(store.getSnapshot().handle.canEdit, false);
    assert.equal(store.getSnapshot().handle.saveState.status, "saved");
    store.getSnapshot().handle.change(() => ({ head: { title: "Lost" }, parts: {} }));
    assert.match(String(warn.mock.calls[0]?.arguments[0]), /useDocumentParts[\s\S]*useGrid[\s\S]*useObjectSet/);
    assert.equal(store.getSnapshot().handle.dirty, false);
    await store.getSnapshot().handle.flush();
    store.getSnapshot().handle.history.undo();
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(host.server.saves.length, 0);
    assert.deepEqual(host.server.get("d1")?.content, BOARD);
  });

  test("a newer read merged in is never saved whole either", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: BOARD, parted: true });
    const store = openHead(host);
    host.server.edit("d1", (content) => ({ ...(content as typeof BOARD), head: { title: "Theirs" } }));
    await store.refresh();
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(host.server.saves.length, 0);
    assert.equal(host.server.partSaves.length, 0);
  });

  test("neither offers nor restores a whole backup, writes none, and leaves the old one in the storage", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: BOARD, parted: true });
    writeOldBackup(host, { base: { head: { title: "Board" }, parts: {} }, mine: { head: { title: "Mine" }, parts: {} }, baseVersion: 0, dataVersion: 1, at: "2025-12-31T23:00:00.000Z" });
    const store = openHead(host);
    await host.clock.advance(0);
    assert.equal(store.getSnapshot().backup, null);
    await store.restoreBackup();
    store.backup("closed");
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(host.server.saves.length, 0);
    assert.deepEqual(storedBackups(host, "d1").map((backup) => backup.mine), [{ head: { title: "Mine" }, parts: {} }]);
  });
});

describe("recovering", () => {
  /** A type whose parse refuses content without a title. */
  const STRICT = documentType<Table>("acme.notes", "table", {
    parse: (content) => {
      if (typeof (content as Partial<Table>).title !== "string") {
        throw new Error("no title");
      }
      return content as Table;
    },
  });

  test("a fault ends when a later read parses, and clearFault reads again", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    const read = host.server.get("d1");
    assert.ok(read !== null);
    const store = createDocumentStoreRegistry(fakeHostBridge(host)).open(PROJECT, read, STRICT as never);
    host.server.edit("d1", () => ({ entries: [] }));
    await store.refresh();
    assert.equal((store.fault()?.error as Error).message, "no title");
    host.server.edit("d1", () => ({ ...INITIAL, title: "Fixed" }));
    await store.clearFault();
    assert.equal(store.fault(), null);
    assert.equal((store.getSnapshot().handle.content as Table).title, "Fixed");
  });

  test("a validate that throws holds merged content for review instead of saving it unchecked", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", content: INITIAL });
    const read = host.server.get("d1");
    assert.ok(read !== null);
    const throwing = documentType<Table>("acme.notes", "table", {
      validate: () => {
        throw new Error("checker broke");
      },
    });
    const store = createDocumentStoreRegistry(fakeHostBridge(host)).open(PROJECT, read, throwing as never);
    store.getSnapshot().handle.change(setTitle("Mine") as (content: unknown) => unknown);
    host.server.edit("d1", setText("e1", "Ada") as (content: unknown) => unknown);
    await store.refresh();
    assert.equal(store.getSnapshot().handle.saveState.status, "review");
    assert.match(store.getSnapshot().review?.problems[0]?.message ?? "", /checker broke/);
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(host.server.saves.length, 0);
  });

  test("waits as long as the server asks before retrying", async () => {
    const fixture = open();
    fixture.host.server.failNext("save", { problem: "server", status: 429, retryAfterMs: 10_000 });
    fixture.change(setTitle("A"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs + 9_999);
    assert.equal(fixture.host.server.saves.length, 1);
    await fixture.host.clock.advance(1);
    assert.equal(fixture.host.server.saves.length, 2);
    assert.deepEqual(fixture.state(), { status: "saved" });
  });

  test("a document that is gone keeps its backups, and offers them again when it is back", async () => {
    const fixture = open();
    const detach = fixture.store.attachView();
    const kept = fixture.host.server.get(fixture.id);
    writeOldBackup(fixture.host, { base: INITIAL, mine: { ...INITIAL, title: "Old" }, baseVersion: 0, dataVersion: 1, at: "2025-01-01T00:00:00.000Z" });
    fixture.change(setText("e1", "Mine"));
    await fixture.host.clock.advance(DOCUMENT_TIMING.backupMs);
    fixture.host.server.remove(fixture.id);
    await fixture.handle().flush();
    assert.equal(fixture.state().status, "readOnly");
    assert.equal(storedBackups(fixture.host, fixture.id).length, 2, "a document can come back out of the trash: nothing of the person's is thrown away");
    assert.equal(fixture.store.getSnapshot().backup, null, "nothing is offered for a document that is gone");
    fixture.host.server.add({ id: fixture.id, module: "acme.notes", type: "table", name: "Strings", content: kept?.content, version: kept?.summary.version });
    await fixture.host.clock.advance(DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs);
    assert.equal(serverContent(fixture).entries[0]?.text, "Mine");
    assert.notEqual(fixture.store.getSnapshot().backup, null, "the older backup is offered again");
    await fixture.store.restoreBackup();
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).title, "Old");
    detach();
  });

  test("a blocked storage is no reason for an error", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "table", name: "Strings", content: INITIAL });
    const blocked = {
      getItem: () => null,
      setItem: () => {
        throw new DOMException("blocked", "SecurityError");
      },
      removeItem: () => undefined,
      key: () => null,
      length: 0,
      clear: () => undefined,
    } as unknown as Storage;
    host.server.failNext("save", { problem: "network" });
    const fixture = attach(host, { ...fakeHostBridge(host), storage: () => blocked }, "d1");
    fixture.change(setTitle("A"));
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(host.toasts.filter((toast) => toast.kind === "error"), []);
  });

  test("keeps the server's canonical form after a save, with typing during the save, and undo works on it", async () => {
    const dropEmpty = (content: unknown): unknown => {
      const table = content as Table;
      return { ...table, entries: table.entries.map((entry) => (entry.text === "" ? { id: entry.id, key: entry.key } : entry)) };
    };
    const fixture = open({ canonicalize: dropEmpty });
    const release = fixture.host.server.hold("save");
    fixture.change(setText("e1", ""));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    fixture.change(setTitle("Typed meanwhile"));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    assert.deepEqual(fixture.state(), { status: "saved" });
    assert.deepEqual(fixture.handle().content.entries[0], { id: "e1", key: "menu.start" });
    assert.equal(fixture.handle().content.title, "Typed meanwhile");
    const saves = fixture.host.server.saves.length;
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(fixture.host.server.saves.length, saves, "the canonical form does not look like a change");
    fixture.handle().history.undo();
    assert.equal(fixture.handle().content.title, "Menu");
    await fixture.handle().flush();
    assert.equal(serverContent(fixture).title, "Menu");
  });

  test("what was typed during a save inside something the server's own form of the save left out is kept", async () => {
    const dropTags = (content: unknown): unknown => {
      const { tags, ...rest } = content as Table;
      return tags === undefined || tags.length > 1 ? content : rest;
    };
    const fixture = open({ canonicalize: dropTags });
    const release = fixture.host.server.hold("save");
    fixture.change((table) => ({ ...table, tags: ["one"] }));
    await fixture.host.clock.advance(DOCUMENT_TIMING.quietMs);
    fixture.change((table) => ({ ...table, tags: ["one", "typed"] }));
    release();
    await fixture.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(fixture.handle().content.tags, ["one", "typed"]);
    assert.deepEqual(serverContent(fixture).tags, ["one", "typed"]);
  });
});

describe("performance", () => {
  /** How many times more entries the large document has than the small one its cost is compared with. */
  const SCALE = 32;
  /**
   * How much longer a step may take on the large document than on the small one: five times the growth in size.
   * Linear work grows about 32-fold, and a heavily loaded machine stretches the large side by up to about three times
   * more; a quadratic step grows about 1,000-fold and fails.
   */
  const MAX_GROWTH = 5 * SCALE;

  test("a 5,000-entry document: keystrokes, saves and a re-read with a merge grow no faster than it", async (context: TestContext) => {
    const small = performanceFixture(Math.round(5_000 / SCALE));
    const large = performanceFixture(5_000);

    const tooSteep: string[] = [];
    const measure = async (label: string, step: (each: PerformanceFixture) => Promise<unknown> | unknown): Promise<void> => {
      const { growth, fastest } = await growthBetween(() => step(small), () => step(large));
      context.diagnostic(`${label}: ${fastest.toFixed(3)} ms at 5,000 entries, ${growth.toFixed(1)}× the time at ${small.size}`);
      if (growth > MAX_GROWTH) {
        tooSteep.push(`${label} grows ${growth.toFixed(1)}×`);
      }
    };
    // A keystroke changes one entry and runs the store's bookkeeping.
    await measure("a keystroke", (each) => {
      each.typed++;
      each.fixture.change(setText("e1", `typed ${each.typed}`), { coalesce: "text:e1" });
    });
    // A save round trip against the fake server copies, parses and compares the content canonically.
    await measure("a save", async (each) => {
      each.typed++;
      each.fixture.change(setText("e2", `saved ${each.typed}`));
      await each.fixture.handle().flush();
    });
    // A re-read merges fresh content from the server with a change of this page three ways.
    await measure("a re-read with a merge", async (each) => {
      each.typed++;
      each.fixture.change(setText("e10", `mine ${each.typed}`));
      each.fixture.host.server.edit("big", (content) => ({
        ...(content as Table),
        entries: (content as Table).entries.map((entry) =>
          (entry.id === each.theirs ? { ...entry, text: `Ada's ${each.typed}` } : entry)),
      }));
      await each.fixture.store.refresh();
    });

    assert.equal(large.fixture.handle().content.entries[4000]?.text, `Ada's ${large.typed}`);
    assert.equal(large.fixture.handle().content.entries[10]?.text, `mine ${large.typed}`);
    assert.deepEqual(tooSteep, [], `${SCALE} times the entries may cost at most ${MAX_GROWTH} times the time`);
  });
});

/** A document for the performance test, with the count of the changes made to it so far. */
interface PerformanceFixture {
  /** The open document. */
  readonly fixture: Fixture;
  /** The number of entries. */
  readonly size: number;
  /** The id of the entry the server changes, four fifths of the way down. */
  readonly theirs: string;
  /** How many changes the test has made, which keeps the text of every change new. */
  typed: number;
}

/**
 * Makes a bridge behave like a server that knows no save ids: none is sent, so no version carries one.
 *
 * @param bridge - the bridge of the fake host
 * @returns the bridge without save ids
 */
function withoutSaveIds(bridge: HostBridge): HostBridge {
  return {
    ...bridge,
    saveContent: (projectId, documentId, content, version, dataVersion, kind) => bridge.saveContent(projectId, documentId, content, version, dataVersion, kind),
  };
}

/**
 * Opens a document of a given size on a fresh fake host.
 *
 * @param size - the number of entries
 * @returns the document
 */
function performanceFixture(size: number): PerformanceFixture {
  const entries: Entry[] = [];
  for (let index = 0; index < size; index++) {
    entries.push({ id: `e${index}`, key: `key.${index}`, text: `Text number ${index}` });
  }
  const host = createFakeHost();
  host.server.add({ id: "big", module: "acme.notes", type: "table", content: { title: "Big", entries } });
  return { fixture: attach(host, fakeHostBridge(host), "big"), size, theirs: `e${Math.floor(size * 0.8)}`, typed: 0 };
}

/**
 * Measures how much longer a step on a large document takes than the same step on a small one.
 *
 * @remarks
 * The two sides are compared with each other rather than with a fixed time, so a slower machine or other processes on
 * it, which stretch both sides alike, do not change the result. Both sides repeat their step until a batch lasts
 * equally long (at least three milliseconds, and longer than one step on the large side), so a batch on either side is
 * as likely to be interrupted. The rounds alternate which side goes first, and each side keeps its fastest batch:
 * load only ever adds time, so the fastest batch is the least disturbed one. Quick steps get twenty-one rounds; slow
 * ones stop after seven once a quarter of a second has passed.
 *
 * @param cheaper - the step on the small document
 * @param dearer - the step on the large document
 * @returns the ratio of the large side's fastest time per step to the small side's, and the large side's fastest time
 *   per step in milliseconds
 */
async function growthBetween(
  cheaper: () => Promise<unknown> | unknown,
  dearer: () => Promise<unknown> | unknown,
): Promise<{ growth: number; fastest: number }> {
  const batch = async (step: () => Promise<unknown> | unknown, runs: number): Promise<number> => {
    const start = performance.now();
    for (let index = 0; index < runs; index++) {
      await step();
    }
    return (performance.now() - start) / runs;
  };
  await cheaper();
  await dearer();
  const span = Math.max(3, 1.2 * (await batch(dearer, 1)));
  const runsFor = async (step: () => Promise<unknown> | unknown): Promise<number> => {
    let runs = 1;
    let each = await batch(step, runs);
    while (runs < 65_536 && each * runs < span / 4) {
      runs *= 2;
      each = await batch(step, runs);
    }
    return Math.max(1, Math.round(span / each));
  };
  const cheaperRuns = await runsFor(cheaper);
  const dearerRuns = await runsFor(dearer);
  let fastestCheaper = Infinity;
  let fastest = Infinity;
  const begin = performance.now();
  for (let round = 0; round < 21 && (round < 7 || performance.now() - begin < 250); round++) {
    if (round % 2 === 0) {
      fastestCheaper = Math.min(fastestCheaper, await batch(cheaper, cheaperRuns));
      fastest = Math.min(fastest, await batch(dearer, dearerRuns));
    } else {
      fastest = Math.min(fastest, await batch(dearer, dearerRuns));
      fastestCheaper = Math.min(fastestCheaper, await batch(cheaper, cheaperRuns));
    }
  }
  return { growth: fastest / fastestCheaper, fastest };
}

/**
 * Returns the bridge of a host as a reloaded page gets it, whose tab channel and locks reach none of the earlier
 * page's registries, as after a crash.
 *
 * @param host - the host
 * @returns the bridge
 */
function createSilentBridge(host: FakeHost): HostBridge {
  const isolated = fakeHostBridge(createFakeHost());
  return { ...fakeHostBridge(host), channel: (name: string) => isolated.channel(name), locks: () => isolated.locks?.() ?? null };
}

/**
 * Returns every backup of a user for a document in the storage, the oldest first.
 *
 * @param host - the host
 * @param id - the document
 * @param username - the user
 * @returns the backups
 */
function storedBackups(host: FakeHost, id: string, username = "mira"): DocumentBackup[] {
  const storage = host.storage;
  const backups: DocumentBackup[] = [];
  if (storage === null) {
    return backups;
  }
  const exact = backupKey(username, id);
  for (let index = 0; index < storage.length; index++) {
    const key = storage.key(index);
    if (key !== null && (key === exact || key.startsWith(`${exact}:`))) {
      backups.push(JSON.parse(storage.getItem(key) ?? "null") as DocumentBackup);
    }
  }
  return backups.sort((left, right) => left.at.localeCompare(right.at));
}

/**
 * Stores a backup as an earlier page left it.
 *
 * @param host - the host
 * @param backup - the backup of the document `d1`
 */
function writeOldBackup(host: FakeHost, backup: DocumentBackup): void {
  host.storage?.setItem(backupKey("mira", "d1"), JSON.stringify(backup));
}
