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
 * A save the server refuses where the person added a whole object the stored document does not have, such as the
 * first text of a language: the refused place is held whole, as the person's object, and nothing partial is saved.
 *
 * @remarks
 * The server refuses such a change leaf by leaf (`/entries/{e1}/texts/de/text`, `/draft`). Putting the stored
 * "nothing" back leaf by leaf would leave an empty object behind, which the type's parser rejects once it is stored.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, test } from "node:test";

import type { DocumentHandle } from "../../contracts/document.ts";
import type { DocumentStore, DocumentStoreRegistry } from "../../contracts/host.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";

/** A text with its marks. */
interface Text {
  readonly text: string;
  readonly draft?: true;
}

/** The table: texts per language, every text an object with its text. */
interface Table {
  readonly entries: readonly { readonly id: string; readonly texts: Readonly<Record<string, Text>> }[];
}

/**
 * Reads a table, refusing a text object without its text, as a real module's parser does.
 *
 * @param content - the stored content
 * @returns the table
 */
function parse(content: unknown): Table {
  const table = content as Table;
  for (const entry of table.entries) {
    for (const [language, text] of Object.entries(entry.texts)) {
      if (typeof text.text !== "string") {
        throw new TypeError(`entries.${entry.id}.texts.${language} is not a text object`);
      }
    }
  }
  return table;
}

/** The document type. */
const TABLE = documentType<Table>("acme.strings", "table", { parse });

/** The stored content: one string with English only. */
const INITIAL: Table = { entries: [{ id: "e1", texts: { en: { text: "Start" } } }, { id: "e2", texts: { en: { text: "Quit" }, de: { text: "Beenden" } } }] };

/** The rejections nobody handled while a test ran. */
let unhandled: unknown[] = [];

/**
 * Remembers a rejection nobody handled.
 *
 * @param reason - the rejection
 */
function remember(reason: unknown): void {
  unhandled.push(reason);
}

beforeEach(() => {
  unhandled = [];
  process.on("unhandledRejection", remember);
});

afterEach(() => {
  process.off("unhandledRejection", remember);
});

/**
 * Opens the table for Mira, whom the server refuses every German change.
 *
 * @returns the host, the store and its registry
 */
function open(): { readonly host: FakeHost; readonly store: DocumentStore; readonly registry: DocumentStoreRegistry } {
  const host = createFakeHost({ user: { username: "mira", displayName: "Mira" } });
  host.server.add({ id: "d1", module: "acme.strings", type: "table", name: "Strings", content: INITIAL });
  host.server.restrict("d1", (path) => path.includes("/texts/de/"));
  const registry = createDocumentStoreRegistry(fakeHostBridge(host));
  const read = host.server.get("d1");
  assert.ok(read !== null);
  const store = registry.open("project-1", read, TABLE as never);
  store.attachView();
  return { host, store, registry };
}

/**
 * Returns the store's handle.
 *
 * @param store - the store
 * @returns the handle
 */
function handleOf(store: DocumentStore): DocumentHandle<Table> {
  return store.getSnapshot().handle as DocumentHandle<Table>;
}

/**
 * Adds a German text to a string, with the other change of the same save.
 *
 * @param store - the store
 */
function addGerman(store: DocumentStore): void {
  handleOf(store).change((table) => ({
    entries: table.entries.map((entry) =>
      entry.id === "e1" ? { ...entry, texts: { ...entry.texts, de: { text: "Starten", draft: true as const } } } : { ...entry, texts: { ...entry.texts, en: { text: "Leave" } } },
    ),
  }));
}

/**
 * Lets the store save and answer.
 *
 * @param host - the host
 */
async function settle(host: FakeHost): Promise<void> {
  for (let round = 0; round < 3; round++) {
    await host.clock.advance(DOCUMENT_TIMING.quietMs);
  }
}

describe("a refused save that added a whole object", () => {
  test("holds the person's object whole, saves the rest with nothing partial, and never throws", async () => {
    const { host, store } = open();
    addGerman(store);
    await settle(host);
    await handleOf(store).flush();
    assert.deepEqual(unhandled, []);
    const stored = host.server.get("d1")?.content as Table;
    assert.deepEqual(stored.entries[0]?.texts, { en: { text: "Start" } }, "no empty German object was stored");
    assert.deepEqual(stored.entries[1]?.texts.en, { text: "Leave" }, "the rest was saved");
    const handle = handleOf(store);
    assert.equal(handle.saveState.status, "saved");
    assert.deepEqual(handle.content.entries[0]?.texts, { en: { text: "Start" } });
    assert.equal(handle.conflicts.length, 1);
    const held = handle.conflicts[0];
    assert.equal(held?.refused, true);
    assert.deepEqual(held?.path, ["entries", { id: "e1" }, "texts", "de"]);
    assert.deepEqual(held?.mine, { text: "Starten", draft: true });
    assert.equal(held?.theirs, undefined);
  });

  test("“Try mine again” once the rule is lifted stores the object whole", async () => {
    const { host, store } = open();
    addGerman(store);
    await settle(host);
    host.server.restrict("d1", null);
    handleOf(store).conflicts[0]?.keepMine();
    await settle(host);
    await handleOf(store).flush();
    assert.deepEqual(unhandled, []);
    assert.deepEqual((host.server.get("d1")?.content as Table).entries[0]?.texts.de, { text: "Starten", draft: true });
    assert.equal(handleOf(store).conflicts.length, 0);
  });

  test("“Use the saved one” drops it and leaves no empty object", async () => {
    const { host, store } = open();
    addGerman(store);
    await settle(host);
    handleOf(store).conflicts[0]?.takeTheirs();
    await settle(host);
    await handleOf(store).flush();
    assert.deepEqual(unhandled, []);
    assert.deepEqual(handleOf(store).content.entries[0]?.texts, { en: { text: "Start" } });
    assert.deepEqual((host.server.get("d1")?.content as Table).entries[0]?.texts, { en: { text: "Start" } });
  });

  test("a whole new string is held as the string", async () => {
    const { host, store } = open();
    host.server.restrict("d1", (path) => path.startsWith("/entries/{e3}"));
    handleOf(store).change((table) => ({ entries: [...table.entries, { id: "e3", texts: { en: { text: "Load" } } }] }));
    await settle(host);
    await handleOf(store).flush();
    assert.deepEqual(unhandled, []);
    assert.equal((host.server.get("d1")?.content as Table).entries.length, 2);
    const held = handleOf(store).conflicts;
    assert.equal(held.length, 1);
    assert.deepEqual(held[0]?.path, ["entries", { id: "e3" }]);
    assert.deepEqual(held[0]?.mine, { id: "e3", texts: { en: { text: "Load" } } });
  });
});
