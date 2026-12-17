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
 * Tests of changes a person takes back while the save of them has no answer: whatever becomes of that save, the
 * server ends up with what the person sees, and the store comes to rest.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { AgentReference } from "../../contracts/agents.ts";
import type { DocumentHandle } from "../../contracts/document.ts";
import type { DocumentStore, HostBridge } from "../../contracts/host.ts";
import { BACKUP_KEY_PREFIX, DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { DocumentBackup, UserReferenceView } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { LiveOutbox } from "../../grid/outbox.ts";
import { PART_BACKUP_KEY_PREFIX, PartsStore } from "../parts/parts.ts";
import { clearUserBackups } from "./backup.ts";
import { REQUEST_TIMEOUT_MS } from "./store.ts";

/** A step of the test document. */
interface Step {
  /** The step's id. */
  readonly id: string;
  /** Its text. */
  readonly text: string;
  /** Its note, if it has one. */
  readonly note?: string;
}

/** The test document. */
interface Scene {
  /** The title. */
  readonly title: string;
  /** The steps. */
  readonly steps: readonly Step[];
}

/** The content every test starts with. */
const INITIAL: Scene = { title: "Scene", steps: [{ id: "s1", text: "One" }, { id: "s2", text: "Two", note: "Slow" }, { id: "s3", text: "Three" }] };

/** The test document type. */
const SCENE = documentType<Scene>("acme.notes", "scene", {});

/** One page that has the document open. */
interface Page {
  /** The store. */
  readonly store: DocumentStore;
  /** Returns the current handle. */
  handle(): DocumentHandle<Scene>;
  /** Writes the backup and ends the page: no answer and no timer reaches it any more. */
  leave(): void;
}

/**
 * Creates a host with the document.
 *
 * @returns the host
 */
function createHost(): FakeHost {
  const host = createFakeHost();
  host.server.add({ id: "d1", module: "acme.notes", type: "scene", content: INITIAL });
  return host;
}

/**
 * Opens the document as a page load does.
 *
 * @param host - the host
 * @param alone - whether the page's tab channel and locks reach no earlier page, as after that page went away
 * @param read - the document as the page read it
 * @param ids - whether the page's saves carry an id, which the server keeps; without, its reads name no save, as a
 *   server that keeps no ids answers
 * @returns the page
 */
async function openPage(host: FakeHost, alone = true, read = host.server.get("d1"), ids = true): Promise<Page> {
  const isolated = fakeHostBridge(createFakeHost());
  const shared = fakeHostBridge(host);
  let left = false;
  const answer = <T>(request: Promise<T>): Promise<T> => request.then((result) => (left ? new Promise<T>(() => undefined) : result));
  const bridge: HostBridge = {
    ...shared,
    ...(alone ? { channel: (name: string) => isolated.channel(name), locks: () => isolated.locks?.() ?? null } : {}),
    clock: { now: () => shared.clock.now(), schedule: (run, delay) => shared.clock.schedule(() => (left ? undefined : run()), delay) },
    readDocument: (...args) => answer(shared.readDocument(...args)),
    saveContent: (projectId, documentId, content, version, dataVersion, kind, saveId) =>
      answer(shared.saveContent(projectId, documentId, content, version, dataVersion, kind, ids ? saveId : undefined)),
  };
  assert.ok(read !== null);
  const store = createDocumentStoreRegistry(bridge).open("project-1", read, SCENE as never);
  await host.clock.advance(0);
  return {
    store,
    handle: () => store.getSnapshot().handle as DocumentHandle<Scene>,
    leave: () => {
      store.backup();
      left = true;
    },
  };
}

/**
 * Returns the update that removes a step.
 *
 * @param id - the step
 * @returns the update
 */
function remove(id: string): (scene: Scene) => Scene {
  return (scene) => ({ ...scene, steps: scene.steps.filter((step) => step.id !== id) });
}

/**
 * Returns the update that writes a step's text.
 *
 * @param id - the step
 * @param text - the text
 * @returns the update
 */
function write(id: string, text: string): (scene: Scene) => Scene {
  return (scene) => ({ ...scene, steps: scene.steps.map((step) => (step.id === id ? { ...step, text } : step)) });
}

/**
 * Returns the content the server holds.
 *
 * @param host - the host
 * @returns the content
 */
function stored(host: FakeHost): Scene {
  return host.server.get("d1")?.content as Scene;
}

/**
 * Counts the person's backups.
 *
 * @param host - the host
 * @returns how many keys of the storage are backups
 */
function backups(host: FakeHost): number {
  const storage = host.storage;
  return Array.from({ length: storage?.length ?? 0 }, (_, index) => storage?.key(index) ?? "").filter((key) => key.startsWith(BACKUP_KEY_PREFIX)).length;
}

/**
 * Lets everything come to rest and checks that the page shows what the server holds, with nothing left over.
 *
 * @param host - the host
 * @param page - the page
 * @param expected - the content both must have
 */
async function restsWith(host: FakeHost, page: Page, expected: Scene): Promise<void> {
  await host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.retryMaxMs * 4);
  await page.store.refresh();
  await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 2);
  assert.deepEqual(page.handle().content, expected);
  assert.deepEqual(stored(host), expected);
  assert.deepEqual(page.handle().saveState, { status: "saved" });
  assert.equal(page.handle().dirty, false);
  assert.deepEqual(page.handle().conflicts, []);
  assert.equal(backups(host), 0);
}

/**
 * Removes the first step and starts the save of that, which waits until the returned function is called.
 *
 * @param host - the host
 * @param page - the page
 * @returns lets the server have the save
 */
async function removeAndSave(host: FakeHost, page: Page): Promise<() => void> {
  const release = host.server.hold("save");
  page.handle().change(remove("s1"));
  void page.handle().flush();
  await host.clock.advance(0);
  assert.equal(page.handle().saveState.status, "saving");
  return release;
}

/** What a person does on a page. */
type Action = (page: Page) => void;

/**
 * Returns the ways to have the old value back.
 *
 * @returns each way with what it is called
 */
function waysBack(): readonly (readonly [string, Action])[] {
  return [
    ["undone", (page) => void page.handle().history.undo()],
    ["put back by hand", (page) => void page.handle().change((scene) => ({ ...scene, steps: [{ id: "s1", text: "One" }, ...scene.steps] }))],
    ["undone, redone and undone", (page) => {
      page.handle().history.undo();
      page.handle().history.redo();
      page.handle().history.undo();
    }],
  ];
}

/** Another person, who saves from outside the pages of a test. */
const ADA: UserReferenceView = { username: "ada", displayName: "Ada" };

/** The person the pages belong to, as the server names a change they made from another tab. */
const MIRA: UserReferenceView = { username: "mira", displayName: "Mira" };

/** An agent the person connected, which changes the document for them. */
const CLAUDE: AgentReference = { connectionId: "c-claude", name: "Claude", ownParticipant: false, personId: "u-mira", personName: "Mira" };

/**
 * Stores a change of another person.
 *
 * @param host - the host
 * @param update - the change
 */
function adaSaves(host: FakeHost, update: (scene: Scene) => Scene): void {
  host.server.edit("d1", update as (content: unknown) => unknown, ADA);
}

/**
 * Returns the keys of the storage that are backups.
 *
 * @param host - the host
 * @returns the keys
 */
function backupKeys(host: FakeHost): string[] {
  return Array.from({ length: host.storage?.length ?? 0 }, (_, index) => host.storage?.key(index) ?? "").filter((key) => key.startsWith(BACKUP_KEY_PREFIX));
}

/**
 * Moves the first step behind the others.
 *
 * @param scene - the scene
 * @returns the scene with the step last
 */
function firstLast(scene: Scene): Scene {
  return { ...scene, steps: [...scene.steps.slice(1), ...scene.steps.slice(0, 1)] };
}

/**
 * Lets a storage hold a number of characters only.
 *
 * @param storage - the storage
 * @param limit - the characters of all values together
 */
function limitStorage(storage: Storage, limit: number): void {
  const setItem = storage.setItem.bind(storage);
  storage.setItem = (key, value) => {
    let used = value.length;
    for (let index = 0; index < storage.length; index++) {
      const other = storage.key(index);
      used += other === null || other === key ? 0 : (storage.getItem(other)?.length ?? 0);
    }
    if (used > limit) {
      throw Object.assign(new Error("full"), { name: "QuotaExceededError" });
    }
    setItem(key, value);
  };
}

describe("a change taken back while its save has no answer", () => {
  for (const [way, takeBack] of waysBack()) {
    for (const when of ["before the new page opens", "after the new page opened", "after the backup was restored"] as const) {
      test(`${way}, then a reload; the save is stored ${when}`, async () => {
        const host = createHost();
        const first = await openPage(host);
        const release = await removeAndSave(host, first);
        takeBack(first);
        assert.equal(first.handle().dirty, true, "leaving the page warns");
        first.leave();
        assert.equal(backups(host), 1);
        if (when === "before the new page opens") {
          release();
          await Promise.resolve();
        }
        const second = await openPage(host);
        if (when === "after the new page opened") {
          release();
          await Promise.resolve();
        }
        assert.notEqual(second.store.getSnapshot().backup, null);
        await second.store.restoreBackup();
        release();
        await restsWith(host, second, INITIAL);
      });
    }

    test(`${way}, and the page gives up on the save, which is stored later`, async () => {
      const host = createHost();
      const page = await openPage(host);
      const release = await removeAndSave(host, page);
      takeBack(page);
      await host.clock.advance(REQUEST_TIMEOUT_MS);
      assert.equal(page.handle().dirty, true);
      release();
      await restsWith(host, page, INITIAL);
    });

    test(`${way}, and the answer arrives`, async () => {
      const host = createHost();
      const page = await openPage(host);
      const release = await removeAndSave(host, page);
      takeBack(page);
      release();
      await restsWith(host, page, INITIAL);
    });
  }

  test("undone, then a reload after the save was stored, on a server that keeps no ids", async () => {
    // Nothing but its author and its content tells the new page that the stored version is the save the undo took back.
    const host = createHost();
    const first = await openPage(host, true, host.server.get("d1"), false);
    const release = await removeAndSave(host, first);
    first.handle().history.undo();
    first.leave();
    release();
    await Promise.resolve();
    const second = await openPage(host, true, host.server.get("d1"), false);
    assert.deepEqual(stored(host), remove("s1")(INITIAL));
    await second.store.restoreBackup();
    await restsWith(host, second, INITIAL);
  });

  test("undone while the page gives up on the save, which is stored later, on a server that keeps no ids", async () => {
    // The late save is stored first; the next save is lost on its way, and the read that follows meets the late save,
    // which nothing but its author and content names as the person's own.
    const host = createHost();
    const page = await openPage(host, true, host.server.get("d1"), false);
    const release = await removeAndSave(host, page);
    page.handle().history.undo();
    await host.clock.advance(REQUEST_TIMEOUT_MS);
    release();
    await host.clock.advance(0);
    assert.ok((host.server.get("d1")?.summary.version ?? 0) >= 1, "the save the page gave up on is stored");
    host.server.failNext("save", { problem: "network" });
    page.handle().change(write("s3", "Edited"));
    await page.handle().flush();
    await restsWith(host, page, write("s3", "Edited")(INITIAL));
  });

  for (const [who, by, later] of [
    ["another tab of the person, after a change of theirs in between", MIRA, true],
    ["an agent for the person", { ...MIRA, agent: CLAUDE }, false],
  ] as const) {
    test(`own save lost, identical content stored without an id by ${who}, then a restore keeps it or holds a conflict`, async () => {
      // The undone save is refused; what is stored only looks like it. Taking it for the save would put the step back
      // silently over a deletion somebody else made on purpose.
      const host = createHost();
      const first = await openPage(host);
      const release = await removeAndSave(host, first);
      first.handle().history.undo();
      first.leave();
      if (later) {
        host.server.edit("d1", write("s3", "Edited") as (content: unknown) => unknown, MIRA);
        host.server.edit("d1", (() => remove("s1")(INITIAL)) as (content: unknown) => unknown, MIRA);
      } else {
        host.server.edit("d1", remove("s1") as (content: unknown) => unknown, by);
      }
      release();
      await Promise.resolve();
      assert.deepEqual(stored(host), remove("s1")(INITIAL));
      const second = await openPage(host);
      await second.store.restoreBackup();
      await host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.retryMaxMs * 4);
      const held = second.handle().conflicts.length > 0;
      assert.ok(held || !stored(host).steps.some((step) => step.id === "s1"), "the step is put back silently over the stored deletion");
      if (!held) {
        assert.deepEqual(second.handle().content, stored(host));
      }
    });
  }

  test("undone and followed by an edit elsewhere, then a reload after the save was stored", async () => {
    const host = createHost();
    const first = await openPage(host);
    const release = await removeAndSave(host, first);
    first.handle().history.undo();
    first.handle().change(write("s3", "Edited"));
    first.leave();
    release();
    await Promise.resolve();
    const second = await openPage(host);
    await second.store.restoreBackup();
    await restsWith(host, second, write("s3", "Edited")(INITIAL));
  });

  test("a redo whose content a lost save of the undo contradicts is stored", async () => {
    const host = createHost();
    const page = await openPage(host);
    page.handle().change(remove("s1"));
    await page.handle().flush();
    const release = host.server.hold("save");
    page.handle().history.undo();
    void page.handle().flush();
    await host.clock.advance(0);
    page.handle().history.redo();
    page.leave();
    release();
    await Promise.resolve();
    const second = await openPage(host);
    await second.store.restoreBackup();
    await restsWith(host, second, remove("s1")(INITIAL));
  });

  for (const later of [false, true]) {
    test(`restored changes are undone before the page read the late save${later ? ", which is all the backup held" : ""}`, async () => {
      const host = createHost();
      const first = await openPage(host);
      const release = await removeAndSave(host, first);
      if (!later) {
        first.handle().change(write("s3", "Edited"));
      }
      first.leave();
      const second = await openPage(host);
      await second.store.restoreBackup();
      second.handle().history.undo();
      assert.equal(second.handle().dirty, true);
      release();
      await restsWith(host, second, INITIAL);
    });
  }
});

describe("a change taken back comes to rest", () => {
  test("a refused save leaves nothing to save once its change is undone, whichever comes first", async () => {
    for (const undoFirst of [true, false]) {
      const host = createHost();
      const page = await openPage(host);
      host.server.failNext("save", { problem: "rejected" });
      const release = await removeAndSave(host, page);
      if (undoFirst) {
        page.handle().history.undo();
        page.store.backup();
      }
      release();
      await host.clock.advance(0);
      if (!undoFirst) {
        page.handle().history.undo();
      }
      assert.deepEqual([page.handle().dirty, page.handle().saveState.status, backups(host)], [false, "saved", 0]);
      await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 2);
      assert.equal(host.server.saves.length, 1, "nothing was sent again");
    }
  });

  test("offline, the undo stays unsaved and backed up until the network is back, and is saved once", async () => {
    const host = createHost();
    const page = await openPage(host);
    for (let count = 0; count < 4; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    page.handle().change(remove("s1"));
    await page.handle().flush();
    page.handle().history.undo();
    await page.handle().flush();
    assert.equal(page.handle().dirty, true);
    await restsWith(host, page, INITIAL);
    assert.equal(host.server.saves.filter((save) => save.problem === null).length, 1);
  });

  test("a colleague's newer value at the same place is never written over", async () => {
    const host = createHost();
    const page = await openPage(host);
    for (let count = 0; count < 2; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    page.handle().change(write("s1", "Mine"));
    await page.handle().flush();
    page.handle().history.undo();
    host.server.edit("d1", write("s1", "Ada's") as (content: unknown) => unknown, { username: "ada", displayName: "Ada" } as never);
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 4);
    assert.equal(stored(host).steps[0]?.text, "Ada's");
    assert.deepEqual(page.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs]), [["One", "Ada's"]]);
  });

  test("the person's other tab takes the document over and restores what they saw", async () => {
    const host = createHost();
    const first = await openPage(host, false);
    const second = await openPage(host, false);
    for (let count = 0; count < 2; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    const release = await removeAndSave(host, first);
    first.handle().history.undo();
    const claimed = second.store.claimOwnership();
    release();
    await host.clock.advance(DOCUMENT_TIMING.leaseMs * 4);
    await claimed;
    assert.equal(second.store.getSnapshot().ownership, "owner");
    assert.equal(first.handle().dirty, false);
    if (second.store.getSnapshot().backup !== null) {
      await second.store.restoreBackup();
    }
    await restsWith(host, second, INITIAL);
  });

  test("a colleague's newer version ends the save's chance and the backup written before the undo", async () => {
    const host = createHost();
    const page = await openPage(host);
    const release = await removeAndSave(host, page);
    page.store.backup();
    page.handle().history.undo();
    host.server.edit("d1", write("s3", "Ada's") as (content: unknown) => unknown, { username: "ada", displayName: "Ada" } as never);
    const read = host.server.hold("read");
    release();
    await host.clock.advance(0);
    assert.deepEqual([page.handle().dirty, backups(host)], [false, 0]);
    read();
    await restsWith(host, page, write("s3", "Ada's")(INITIAL));
  });

  test("a removal restored from a backup never brings back what a colleague took out of the removed thing", async () => {
    const host = createHost();
    const first = await openPage(host);
    host.server.hold("save");
    first.handle().change(remove("s2"));
    void first.handle().flush();
    await host.clock.advance(0);
    first.leave();
    host.server.edit("d1", ((scene: Scene) => ({ ...scene, steps: scene.steps.map((step) => (step.id === "s2" ? { id: "s2", text: "Ada's" } : step)) })) as (content: unknown) => unknown, { username: "ada", displayName: "Ada" } as never);
    const second = await openPage(host);
    await second.store.restoreBackup();
    assert.deepEqual(second.handle().conflicts.map((conflict) => [conflict.mine, conflict.theirs]), [[undefined, { id: "s2", text: "Ada's" }]]);
    assert.deepEqual(stored(host).steps[1], { id: "s2", text: "Ada's" });
  });

  test("a backup newer than the content that could be read waits until that can be read", async () => {
    const host = createHost();
    const older = host.server.get("d1");
    host.server.edit("d1", remove("s3") as (content: unknown) => unknown, { username: "ada", displayName: "Ada" } as never);
    const first = await openPage(host);
    const release = await removeAndSave(host, first);
    first.handle().history.undo();
    first.leave();
    release();
    await host.clock.advance(0);
    const second = await openPage(host, true, older);
    host.server.failNext("read", { problem: "network" });
    await second.store.restoreBackup();
    assert.equal(backups(host), 1);
    await second.store.restoreBackup();
    await restsWith(host, second, remove("s3")(INITIAL));
  });

  test("what is taken back in a tab that lost the document is not brought back by the backup the new tab offers", async () => {
    const host = createHost();
    const old = await openPage(host, false);
    const release = await removeAndSave(host, old);
    const next = await openPage(host, false);
    old.store.backup();
    void next.store.claimOwnership();
    await host.clock.advance(DOCUMENT_TIMING.leaseMs + 1000);
    assert.equal(next.handle().canEdit, true);
    old.handle().history.undo();
    await next.store.restoreBackup();
    release();
    await host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.retryMaxMs);
    await restsWith(host, next, INITIAL);
  });

  test("what is taken back while the tab hands the document over stays so, though the new tab cannot read at first", async () => {
    const host = createHost();
    const old = await openPage(host, false);
    const older = host.server.get("d1");
    const release = await removeAndSave(host, old);
    old.handle().history.undo();
    release();
    await host.clock.advance(0);
    old.leave();
    const next = await openPage(host, true, older);
    host.server.failNext("read", { problem: "network" });
    await next.store.restoreBackup();
    await next.store.restoreBackup();
    await restsWith(host, next, INITIAL);
  });

  test("what is taken back in the old tab while the new one restores is restored as taken back", async () => {
    const host = createHost();
    const old = await openPage(host, false);
    const release = await removeAndSave(host, old);
    const next = await openPage(host, false);
    old.store.backup();
    void next.store.claimOwnership();
    await host.clock.advance(DOCUMENT_TIMING.leaseMs + 1000);
    const read = host.server.hold("read");
    const restored = next.store.restoreBackup();
    await host.clock.advance(0);
    old.handle().history.undo();
    read();
    await restored;
    release();
    await restsWith(host, next, INITIAL);
  });

  test("a colleague's removal of what the person kept in the end is not taken back by a restore", async () => {
    const host = createHost();
    const first = await openPage(host);
    const release = await removeAndSave(host, first);
    first.handle().history.undo();
    first.leave();
    host.server.edit("d1", remove("s1") as (content: unknown) => unknown, { username: "ada", displayName: "Ada" } as never);
    release();
    await host.clock.advance(0);
    const second = await openPage(host);
    await second.store.restoreBackup();
    await restsWith(host, second, remove("s1")(INITIAL));
  });

  test("a save stored after several later ones went unanswered is still known", async () => {
    const host = createHost();
    const page = await openPage(host);
    const release = await removeAndSave(host, page);
    page.handle().history.undo();
    for (const text of ["A", "B", "C"]) {
      await host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.retryMaxMs);
      page.handle().change(write("s3", text));
    }
    await host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.retryMaxMs);
    release();
    await restsWith(host, page, write("s3", "C")(INITIAL));
  });

  test("signing out clears the backup", async () => {
    const host = createHost();
    const page = await openPage(host);
    await removeAndSave(host, page);
    page.handle().history.undo();
    page.store.backup();
    clearUserBackups(host.storage, "mira");
    assert.equal(backups(host), 0);
  });

  test("a storage too small for the saves on their way still keeps the changes", async () => {
    const host = createHost();
    const page = await openPage(host);
    await removeAndSave(host, page);
    page.handle().change(write("s3", "Edited"));
    const storage = host.storage as Storage;
    const setItem = storage.setItem.bind(storage);
    storage.setItem = (key, value) => {
      if (value.includes("unanswered")) {
        throw Object.assign(new Error("full"), { name: "QuotaExceededError" });
      }
      setItem(key, value);
    };
    page.store.backup();
    assert.equal(backups(host), 1);
    assert.deepEqual(host.toasts, []);
  });
});

describe("a change taken back meets what others saved", () => {
  for (const [what, update] of [["removed", remove("s1")], ["moved", firstLast]] as const) {
    test(`a step a colleague ${what} before saving again is not put back unseen by a restore`, async () => {
      const host = createHost();
      const first = await openPage(host);
      host.server.failNext("save", { problem: "network" });
      first.handle().change(remove("s1"));
      await first.handle().flush();
      first.handle().history.undo();
      first.leave();
      adaSaves(host, update);
      adaSaves(host, write("s3", "Ada's"));
      const second = await openPage(host);
      await second.store.restoreBackup();
      await host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
      const theirs = write("s3", "Ada's")(update(INITIAL));
      assert.deepEqual(stored(host), theirs);
      assert.equal(second.handle().conflicts.length, 1, "the person decides");
      second.handle().conflicts[0]?.keepMine();
      await restsWith(host, second, write("s3", "Ada's")(INITIAL));
    });

    test(`a step a colleague ${what} is not put back unseen by the page that took its own change back`, async () => {
      const host = createHost();
      const page = await openPage(host);
      for (let count = 0; count < 2; count++) {
        host.server.failNext("save", { problem: "network" });
      }
      page.handle().change(remove("s1"));
      await page.handle().flush();
      page.handle().history.undo();
      adaSaves(host, update);
      await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 4);
      assert.deepEqual(stored(host), update(INITIAL));
      assert.equal(page.handle().conflicts.length, 1, "the person decides");
    });
  }

  test("what nobody else touched needs no decision, though others saved several times", async () => {
    const host = createHost();
    const first = await openPage(host);
    host.server.failNext("save", { problem: "network" });
    first.handle().change(remove("s1"));
    await first.handle().flush();
    first.handle().history.undo();
    first.handle().change(write("s2", "Mine"));
    first.leave();
    adaSaves(host, write("s3", "Ada's"));
    adaSaves(host, (scene) => ({ ...scene, title: "Ada's" }));
    const second = await openPage(host);
    await second.store.restoreBackup();
    await restsWith(host, second, { ...write("s2", "Mine")(write("s3", "Ada's")(INITIAL)), title: "Ada's" });
  });

  test("a backup is restored after the server was put back to an older state", async () => {
    const host = createHost();
    for (const text of ["1", "2", "3"]) {
      adaSaves(host, write("s3", text));
    }
    const first = await openPage(host);
    first.handle().change(write("s2", "Mine"));
    first.leave();
    const key = backupKeys(host)[0] as string;
    const older = createHost();
    older.storage?.setItem(key, host.storage?.getItem(key) as string);
    const second = await openPage(older);
    await second.store.restoreBackup();
    await restsWith(older, second, write("s2", "Mine")(INITIAL));
  });

  test("an undo is in the backup at once, for another tab that takes the document over", async () => {
    const host = createHost();
    const page = await openPage(host);
    await removeAndSave(host, page);
    page.handle().change(write("s3", "Edited"));
    page.store.backup();
    page.handle().history.undo();
    const key = backupKeys(host)[0] as string;
    const backup = JSON.parse(host.storage?.getItem(key) as string) as DocumentBackup;
    assert.deepEqual(backup.mine, remove("s1")(INITIAL));
  });

  test("losing the right to edit settles a change taken back, and getting it back saves it", async () => {
    const host = createHost();
    const page = await openPage(host);
    const release = await removeAndSave(host, page);
    page.handle().history.undo();
    await host.clock.advance(REQUEST_TIMEOUT_MS);
    host.setRole("VIEWER");
    assert.deepEqual([page.handle().dirty, backups(host)], [false, 0]);
    host.setRole("EDITOR");
    release();
    await restsWith(host, page, INITIAL);
  });

  test("losing the right to edit keeps real changes and their backup", async () => {
    const host = createHost();
    const page = await openPage(host);
    await removeAndSave(host, page);
    page.handle().history.undo();
    page.handle().change(write("s2", "Mine"));
    host.setRole("VIEWER");
    await host.clock.advance(REQUEST_TIMEOUT_MS * 2);
    assert.deepEqual([page.handle().dirty, backups(host), page.handle().content.steps[1]?.text], [true, 1, "Mine"]);
  });

  test("a tab that gave the document up keeps the backup it left, also when the right to edit is lost", async () => {
    const host = createHost();
    const first = await openPage(host, false);
    const peer = createFakeHost({ peer: host });
    const second = await openPage(peer, false, host.server.get("d1"));
    for (let count = 0; count < 4; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    first.handle().change(write("s2", "Mine"));
    const claimed = second.store.claimOwnership();
    await host.clock.advance(DOCUMENT_TIMING.leaseMs * 4);
    await claimed;
    assert.deepEqual([backups(host), second.store.getSnapshot().backup === null], [1, false]);
    host.setRole("VIEWER");
    peer.setRole("VIEWER");
    assert.equal(backups(host), 1);
    host.setRole("EDITOR");
    peer.setRole("EDITOR");
    await second.store.restoreBackup();
    assert.equal(second.handle().content.steps[1]?.text, "Mine");
  });

  test("an undo is in the backup at once, also without a save on its way", async () => {
    const host = createHost();
    const page = await openPage(host);
    page.handle().change(write("s2", "Mine"));
    await host.clock.advance(0);
    page.handle().change(remove("s3"));
    page.store.backup();
    page.handle().history.undo();
    const backup = JSON.parse(host.storage?.getItem(backupKeys(host)[0] as string) as string) as DocumentBackup;
    assert.deepEqual(backup.mine, write("s2", "Mine")(INITIAL));
  });

  for (const reload of [false, true]) {
    test(`typing on after a save without an answer needs no decision${reload ? " after a reload" : ""}, though a colleague changed another place`, async () => {
      const host = createHost();
      const first = await openPage(host);
      const release = host.server.hold("save");
      first.handle().change(write("s2", "Hel"));
      void first.handle().flush();
      await host.clock.advance(REQUEST_TIMEOUT_MS);
      release();
      await host.clock.advance(0);
      first.handle().change(write("s2", "Hello"));
      if (reload) {
        first.leave();
      }
      adaSaves(host, write("s3", "Ada's"));
      const page = reload ? await openPage(host) : first;
      await page.store.restoreBackup();
      await restsWith(host, page, write("s2", "Hello")(write("s3", "Ada's")(INITIAL)));
    });
  }

  test("an order a colleague made after a move that was taken back is decided, not turned back unseen", async () => {
    const host = createHost();
    const first = await openPage(host);
    for (let count = 0; count < 2; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    const ordered = (...ids: readonly string[]) => (scene: Scene): Scene => ({ ...scene, steps: ids.flatMap((id) => scene.steps.filter((step) => step.id === id)) });
    first.handle().change(ordered("s1", "s3", "s2"));
    await first.handle().flush();
    first.handle().change((scene) => ordered("s4", "s2", "s1", "s3")({ ...scene, steps: [...scene.steps, { id: "s4", text: "Four" }] }));
    await first.handle().flush();
    first.handle().change(ordered("s4", "s1", "s3", "s2"));
    first.leave();
    adaSaves(host, remove("s3"));
    adaSaves(host, ordered("s2", "s1"));
    const page = await openPage(host);
    await page.store.restoreBackup();
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 4);
    const ids = stored(host).steps.map((step) => step.id);
    assert.ok(page.handle().conflicts.length === 1 || ids.indexOf("s2") < ids.indexOf("s1"), ids.join());
  });

  test("a step put back and edited is not put back unseen where a colleague removed it", async () => {
    const host = createHost();
    const page = await openPage(host);
    for (let count = 0; count < 2; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    page.handle().change(remove("s1"));
    await page.handle().flush();
    page.handle().history.undo();
    page.handle().change(write("s1", "Mine"));
    adaSaves(host, remove("s1"));
    await host.clock.advance(DOCUMENT_TIMING.retryMaxMs * 4);
    assert.deepEqual(stored(host), remove("s1")(INITIAL));
    assert.equal(page.handle().conflicts.length, 1, "the person decides");
  });
});

describe("the saves without an answer in a backup", () => {
  for (const odd of [null, "x", [null], [{}], [{ id: 5 }], [{ id: "a", content: 5 }, "b"]]) {
    test(`${JSON.stringify(odd)} in their place is ignored and the rest restored`, async () => {
      const host = createHost();
      const first = await openPage(host);
      first.handle().change(write("s2", "Mine"));
      first.leave();
      const key = backupKeys(host)[0] as string;
      const backup = JSON.parse(host.storage?.getItem(key) as string) as Record<string, unknown>;
      host.storage?.setItem(key, JSON.stringify({ ...backup, unanswered: odd }));
      adaSaves(host, write("s3", "Ada's"));
      adaSaves(host, write("s3", "Ada's again"));
      const second = await openPage(host);
      await second.store.restoreBackup();
      await restsWith(host, second, write("s2", "Mine")(write("s3", "Ada's again")(INITIAL)));
    });
  }

  test("they stay small beside a large document, the newest kept", async () => {
    const host = createHost();
    const page = await openPage(host);
    for (let count = 0; count < 5; count++) {
      host.server.failNext("save", { problem: "network" });
    }
    for (let count = 0; count < 5; count++) {
      page.handle().change(write("s3", String(count).repeat(200_000)));
      await page.handle().flush();
    }
    page.handle().change(write("s3", "Last"));
    page.store.backup();
    const text = host.storage?.getItem(backupKeys(host)[0] as string) as string;
    assert.ok(text.length <= 1_000_000, String(text.length));
    const saves = (JSON.parse(text) as DocumentBackup).unanswered ?? [];
    assert.equal((saves.at(-1)?.content as Scene).steps[2]?.text[0], "4");
  });

  test("they give way to the changes of another document before its backup finds no room", async () => {
    const host = createHost();
    host.server.add({ id: "d2", module: "acme.notes", type: "scene", content: INITIAL });
    const page = await openPage(host);
    host.server.failNext("save", { problem: "network" });
    page.handle().change(write("s3", "x".repeat(10_000)));
    await page.handle().flush();
    page.handle().change(write("s3", "Mine"));
    page.store.backup();
    limitStorage(host.storage as Storage, 15_000);
    const other = await openPage(host, true, host.server.get("d2"));
    other.handle().change(write("s3", "y".repeat(10_000)));
    other.store.backup();
    const found = backupKeys(host).map((key) => JSON.parse(host.storage?.getItem(key) as string) as DocumentBackup);
    assert.deepEqual(found.map((backup) => (backup.mine as Scene).steps[2]?.text[0]).sort(), ["M", "y"]);
    assert.deepEqual(host.toasts, []);
  });

  for (const what of ["part", "live operation"]) {
    test(`they give way to a ${what} before it finds no room`, async () => {
      const host = createHost();
      host.server.add({ id: "board", module: "acme.board", type: "board", content: { head: {}, parts: { p1: { text: "one" } } }, parted: true });
      const page = await openPage(host);
      host.server.failNext("save", { problem: "network" });
      page.handle().change(write("s3", "x".repeat(10_000)));
      await page.handle().flush();
      page.handle().change(write("s3", "Mine"));
      page.store.backup();
      const storage = host.storage as Storage;
      limitStorage(storage, 15_000);
      if (what === "part") {
        const parts = PartsStore.open(fakeHostBridge(host), "project-1", "board");
        await host.clock.advance(0);
        parts.want(Symbol("view"), ["p1"]);
        await host.clock.advance(0);
        parts.editPart("p1", () => ({ text: "y".repeat(10_000) }));
        await host.clock.advance(DOCUMENT_TIMING.backupMs);
        assert.ok(Array.from({ length: storage.length }, (_, index) => storage.key(index) ?? "").some((key) => key.startsWith(`${PART_BACKUP_KEY_PREFIX}:`)));
      } else {
        const outbox = new LiveOutbox({ storage: () => storage, locks: null, clock: host.clock, username: "mira", documentId: "grid" });
        assert.notEqual(outbox.put({ kind: "grid.set", data: "y".repeat(10_000) }), null);
        outbox.close();
      }
      const backup = JSON.parse(storage.getItem(backupKeys(host)[0] as string) as string) as DocumentBackup;
      assert.deepEqual([(backup.mine as Scene).steps[2]?.text, backup.unanswered], ["Mine", undefined]);
    });
  }

  for (const removed of [false, true]) {
    test(`making room brings back nothing of a backup another tab ${removed ? "removed" : "wrote"} at that moment`, async () => {
      const host = createHost();
      host.server.add({ id: "d2", module: "acme.notes", type: "scene", content: INITIAL });
      const storage = host.storage as Storage;
      const page = await openPage(host);
      host.server.failNext("save", { problem: "network" });
      page.handle().change(write("s3", "x".repeat(10_000)));
      await page.handle().flush();
      page.handle().change(write("s3", "Mine"));
      page.store.backup();
      const key = backupKeys(host)[0] as string;
      const other = await openPage(host, true, host.server.get("d2"));
      limitStorage(storage, 15_000);
      const getItem = storage.getItem.bind(storage);
      const newer = getItem(key)?.replaceAll("Mine", "Newer") ?? "";
      let raced = false;
      // The other tab acts right after the backup was read to find what can give way.
      storage.getItem = (asked) => {
        const text = getItem(asked);
        if (asked === key && !raced && new Error().stack?.includes("readBackupAt") === true) {
          raced = true;
          if (removed) {
            storage.removeItem(key);
          } else {
            storage.setItem(key, newer);
          }
        }
        return text;
      };
      other.handle().change(write("s3", "y".repeat(10_000)));
      other.store.backup();
      assert.ok(raced);
      const left = getItem(key);
      assert.equal(left === null ? null : ((JSON.parse(left) as DocumentBackup).mine as Scene).steps[2]?.text, removed ? null : "Newer");
    });
  }
});
