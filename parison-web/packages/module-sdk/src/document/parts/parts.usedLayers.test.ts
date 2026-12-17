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
 * Tests of layers that stay because documents use their objects, against the fake host.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { PART_TAB_HEARTBEAT_MS, PartsStore } from "./parts.ts";
import type { PartsLayerKept } from "./parts.ts";

/** A layer of the test head, or a group of layers. */
interface Layer {
  readonly id: string;
  readonly name?: string;
  readonly layers?: readonly Layer[];
}

/** The head. */
interface Head {
  readonly title: string;
  readonly layers: readonly Layer[];
}

/** What the fake server answers for a layer in use by one document. */
const IN_USE = { inUse: true, documents: [{ id: "mira", module: "npc", type: "character", name: "Mira", location: "" }], hidden: 0, inTrash: false } as const;

/** The stored head the tests start from. */
const HEAD: Head = {
  title: "Town",
  layers: [{ id: "ground" }, { id: "houses", layers: [{ id: "doors", name: "Doors" }, { id: "signs" }] }, { id: "places" }, { id: "sky" }],
};

/**
 * Opens a store of a parted document with layers.
 *
 * @param host - the host
 * @param head - the stored head
 * @param username - the account of the person who opens it; the host's when absent
 * @returns the store, what it told about layers that stayed, and what ends the view that listens
 */
async function open(host: FakeHost, head: Head = HEAD, username?: string): Promise<{ readonly store: PartsStore<Head, never>; readonly kept: PartsLayerKept[][]; readonly leave: () => void }> {
  if (host.server.get("board") === null) {
    host.server.add({ id: "board", module: "acme.board", type: "board", content: { head, parts: {} }, parted: true, version: 3 });
  }
  const own = fakeHostBridge(host);
  const bridge = username === undefined ? own : { ...own, currentUser: () => ({ username, displayName: username, administrator: false }) };
  const store = new PartsStore<Head, never>(bridge, FAKE_PROJECT_ID, "board");
  await host.clock.advance(0);
  await store.started;
  const kept: PartsLayerKept[][] = [];
  const leave = store.onLayersKept((layers) => kept.push([...layers]));
  return { store, kept, leave };
}

/**
 * Returns layers without one of them, at any depth.
 *
 * @param layers - the layers
 * @param id - the layer to leave out
 * @returns the layers
 */
function without(layers: readonly Layer[], id: string): readonly Layer[] {
  return layers.filter((layer) => layer.id !== id).map((layer) => (layer.layers === undefined ? layer : { ...layer, layers: without(layer.layers, id) }));
}

/**
 * Returns the head the server holds.
 *
 * @param host - the host
 * @returns the stored head
 */
function stored(host: FakeHost): Head {
  return (host.server.get("board")?.content as { readonly head: Head }).head;
}

describe("layers documents use", () => {
  test("come back where they were, alone, and the other changes are saved", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    const { store, kept } = await open(host);
    store.editHead((head) => ({ ...head, layers: without(head.layers, "places") }));
    store.editHead((head) => ({ ...head, title: "City", layers: [...without(head.layers, "ground"), { id: "new" }] }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(stored(host), { title: "City", layers: [HEAD.layers[1], { id: "places" }, { id: "sky" }, { id: "new" }] });
    assert.deepEqual(store.getSnapshot().head, stored(host));
    assert.equal(store.getSnapshot().status, "saved");
    assert.deepEqual(kept.map((each) => each.map(({ id, documents }) => [id, documents.map(({ name }) => name)])), [[["places", ["Mira"]]]]);
  });

  test("come back in the group that held them, and what else the group held stays deleted", async () => {
    const host = createFakeHost({ layerUses: { signs: IN_USE } });
    const { store, kept } = await open(host);
    store.editHead((head) => ({ ...head, layers: without(head.layers, "houses") }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(stored(host).layers, [{ id: "ground" }, { id: "houses", layers: [{ id: "signs" }] }, { id: "places" }, { id: "sky" }]);
    assert.deepEqual(kept.flat().map(({ id }) => id), ["signs"]);
  });

  test("come back with the name they got before the deletion, also after a reload", async () => {
    const host = createFakeHost({ layerUses: { doors: IN_USE } });
    const first = await open(host);
    host.server.failNext("parts", { problem: "network" });
    const rename = (layers: readonly Layer[]): readonly Layer[] =>
      layers.map((layer) => (layer.id === "doors" ? { ...layer, name: "Gates" } : layer.layers === undefined ? layer : { ...layer, layers: rename(layer.layers) }));
    first.store.editHead((head) => ({ ...head, layers: rename(head.layers) }));
    first.store.editHead((head) => ({ ...head, layers: without(head.layers, "doors") }));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    void first.store.close();
    await host.clock.advance(0);
    const { store } = await open(host);
    await host.clock.advance(PART_TAB_HEARTBEAT_MS + DOCUMENT_TIMING.maxDelayMs);
    await store.flush();
    assert.deepEqual(stored(host).layers[1], { id: "houses", layers: [{ id: "doors", name: "Gates" }, { id: "signs" }] });
  });

  test("come back beside a layer someone else added meanwhile", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    const { store } = await open(host);
    store.editHead((head) => ({ ...head, layers: without(head.layers, "places") }));
    host.server.editPart("board", "@head", (head) => ({ ...(head as Head), layers: [...(head as Head).layers, { id: "theirs" }] }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(stored(host).layers, [...HEAD.layers, { id: "theirs" }]);
    assert.deepEqual(store.getSnapshot().conflicts, []);
  });

  test("come back from among hundreds that went", async () => {
    const layers = Array.from({ length: 300 }, (_, index) => ({ id: `l${String(index)}` }));
    const host = createFakeHost({ layerUses: { l7: IN_USE, l250: IN_USE } });
    const { store, kept } = await open(host, { title: "Many", layers });
    store.editHead((head) => ({ ...head, layers: [] }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.deepEqual(stored(host).layers, [{ id: "l7" }, { id: "l250" }]);
    assert.equal(kept.length, 1, "one refusal names them all");
  });

  test("are told to whoever listens first", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    host.server.add({ id: "board", module: "acme.board", type: "board", content: { head: HEAD, parts: {} }, parted: true, version: 3 });
    const store = new PartsStore<Head, never>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    await host.clock.advance(0);
    await store.started;
    store.editHead((head) => ({ ...head, layers: without(head.layers, "places") }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const heard: string[] = [];
    store.onLayersKept((layers) => heard.push(...layers.map(({ id }) => id)));
    store.onLayersKept(() => assert.fail("told twice"));
    assert.deepEqual(heard, ["places"]);
  });
});

/**
 * Opens the document, deletes the layer Mira uses and leaves before the server answers.
 *
 * @param host - the host
 */
async function removeAndLeave(host: FakeHost): Promise<void> {
  const { store, leave } = await open(host);
  store.editHead((head) => ({ ...head, layers: without(head.layers, "places") }));
  leave();
  const closing = store.close();
  await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
  await closing;
}

describe("layers that stayed after the person had left", () => {
  test("are told once when they open the document next", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    await removeAndLeave(host);
    assert.deepEqual(stored(host).layers, HEAD.layers, "the server let nothing go");
    const next = await open(host);
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    assert.deepEqual(next.kept.map((each) => each.map(({ id, content, documents }) => [id, content, documents.map(({ name }) => name)])), [[["places", { id: "places" }, ["Mira"]]]]);
    next.leave();
    await next.store.close();
    const later = await open(host);
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    assert.deepEqual(later.kept, [], "they know it by now");
  });

  test("are told to a view that listens before the document is read", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    await removeAndLeave(host);
    const store = new PartsStore<Head, never>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
    const heard: string[] = [];
    store.onLayersKept((layers) => heard.push(...layers.map(({ id }) => id)));
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    assert.deepEqual(heard, ["places"]);
  });

  test("are not told again when they were heard while the document was open", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    const first = await open(host);
    first.store.editHead((head) => ({ ...head, layers: without(head.layers, "places") }));
    await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    assert.equal(first.kept.length, 1);
    first.leave();
    await first.store.close();
    const next = await open(host);
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    assert.deepEqual(next.kept, []);
  });

  test("are not told to another account in the same browser, and still to the person after it", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    await removeAndLeave(host);
    const other = await open(host, HEAD, "nobody");
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    assert.deepEqual(other.kept, []);
    other.leave();
    await other.store.close();
    const { kept } = await open(host);
    assert.deepEqual(kept.flat().map(({ id }) => id), ["places"]);
  });

  test("are not told when the layer is gone by then", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    await removeAndLeave(host);
    host.server.editPart("board", "@head", (head) => ({ ...(head as Head), layers: without((head as Head).layers, "places") }));
    const { kept } = await open(host);
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    assert.deepEqual(kept, []);
  });

  test("do not pile up, and a person who leaves again and again hears of each layer once", async () => {
    const host = createFakeHost({ layerUses: { places: IN_USE } });
    let size = 0;
    for (let round = 0; round < 40; round++) {
      await removeAndLeave(host);
      size = Math.max(size, ...Array.from({ length: host.storage?.length ?? 0 }, (_, index) => host.storage?.getItem(host.storage.key(index) ?? "")?.length ?? 0));
    }
    assert.ok(size < 2000, `${String(size)} characters`);
    const { kept } = await open(host);
    assert.deepEqual(kept.flat().map(({ id }) => id), ["places"]);
  });
});

describe("two tabs of one person", () => {
  test("a new order in one tab keeps the name another tab gave an element before", async () => {
    const host = createFakeHost();
    const first = await open(host);
    const second = await open(host);
    for (let failure = 0; failure < 4; failure++) {
      host.server.failNext("parts", { problem: "network" });
    }
    second.store.editHead((head) => ({ ...head, layers: head.layers.map((layer) => (layer.id === "sky" ? { ...layer, name: "Clouds" } : layer)) }));
    await host.clock.advance(10);
    first.store.editHead((head) => ({ ...head, layers: [head.layers[3] as Layer, ...head.layers.slice(0, 3)] }));
    await host.clock.advance(DOCUMENT_TIMING.backupMs);
    await second.store.close();
    await host.clock.advance(PART_TAB_HEARTBEAT_MS);
    await first.store.flush();
    assert.deepEqual(stored(host).layers, [{ id: "sky", name: "Clouds" }, ...HEAD.layers.slice(0, 3)]);
  });
});
