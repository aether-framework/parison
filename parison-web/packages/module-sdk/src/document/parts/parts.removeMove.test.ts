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
 * Tests of one person removing a group or a layer while another one moves a layer out of it, into it or inside it:
 * the content stays, the move stands, and the person who removed it is told, whoever saves first.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge } from "../../contracts/host.ts";
import type { FakeHost } from "../../contracts/testing.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { clearSavedWrites, PartsStore } from "./parts.ts";

/** A layer of the test head, or a group of layers. */
interface Layer {
  readonly id: string;
  readonly name?: string;
  readonly layers?: readonly Layer[];
}

/** The head. */
interface Head {
  readonly title?: string;
  readonly layers: readonly Layer[];
}

/** The store the tests open. */
type Store = PartsStore<Head, unknown>;

/** The stored head the tests start from. */
const HEAD: Head = {
  layers: [
    { id: "ground" },
    { id: "houses", name: "Houses", layers: [{ id: "doors", name: "Doors" }, { id: "signs" }, { id: "yard", layers: [{ id: "well" }] }] },
    { id: "sky" },
    { id: "places" },
  ],
};

/**
 * Finds a layer at any depth.
 *
 * @param layers - the layers
 * @param id - the layer's id
 * @returns the layer, or `undefined` when there is none
 */
function find(layers: readonly Layer[], id: string): Layer | undefined {
  for (const layer of layers) {
    const found = layer.id === id ? layer : find(layer.layers ?? [], id);
    if (found !== undefined) {
      return found;
    }
  }
  return undefined;
}

/**
 * Returns a head without one of its layers, at any depth.
 *
 * @param head - the head
 * @param id - the layer's id
 * @returns the new head
 */
function without(head: Head, id: string): Head {
  const strip = (layers: readonly Layer[]): readonly Layer[] =>
    layers.filter((layer) => layer.id !== id).map((layer) => (layer.layers === undefined ? layer : { ...layer, layers: strip(layer.layers) }));
  return { ...head, layers: strip(head.layers) };
}

/**
 * Returns a head with one layer moved to the end of a group or of the top.
 *
 * @param head - the head
 * @param id - the layer's id
 * @param into - the group's id, or `null` for the top
 * @returns the new head
 */
function moved(head: Head, id: string, into: string | null): Head {
  const layer = find(head.layers, id) as Layer;
  const rest = without(head, id);
  const put = (layers: readonly Layer[]): readonly Layer[] =>
    layers.map((each) => (each.id === into ? { ...each, layers: [...(each.layers ?? []), layer] } : each.layers === undefined ? each : { ...each, layers: put(each.layers) }));
  return { ...rest, layers: into === null ? [...rest.layers, layer] : put(rest.layers) };
}

/**
 * Returns a head with another name for one layer.
 *
 * @param head - the head
 * @param id - the layer's id
 * @param name - the name
 * @returns the new head
 */
function named(head: Head, id: string, name: string): Head {
  const rename = (layers: readonly Layer[]): readonly Layer[] =>
    layers.map((each) => ({ ...each, ...(each.id === id ? { name } : {}), ...(each.layers === undefined ? {} : { layers: rename(each.layers) }) }));
  return { ...head, layers: rename(head.layers) };
}

/** The two people at one document: Mira removes, Ada moves. */
interface Two {
  readonly mira: FakeHost;
  readonly ada: FakeHost;
  readonly remover: Store;
  readonly mover: Store;
  /** The stored head. */
  readonly stored: () => Head;
}

/**
 * Opens a store of the board.
 *
 * @param host - the person's page
 * @param bridge - the bridge, the page's own by default
 * @returns the store, started
 */
async function open(host: FakeHost, bridge: HostBridge = fakeHostBridge(host)): Promise<Store> {
  const store: Store = new PartsStore<Head, unknown>(bridge, FAKE_PROJECT_ID, "board");
  await host.clock.advance(0);
  await store.started;
  return store;
}

/**
 * Opens the board for both people.
 *
 * @param bridgeOf - makes the bridge of the person who removes, their page's own by default
 * @returns the two people
 */
async function two(bridgeOf: (host: FakeHost) => HostBridge = fakeHostBridge): Promise<Two> {
  const mira = createFakeHost();
  const ada = createFakeHost({ peer: mira, user: { username: "ada", displayName: "Ada" } });
  mira.server.add({ id: "board", module: "acme.board", type: "board", content: { head: HEAD, parts: {} }, parted: true, version: 3 });
  const stored = (): Head => (mira.server.get("board")?.content as { readonly head: Head }).head;
  return { mira, ada, remover: await open(mira, bridgeOf(mira)), mover: await open(ada), stored };
}

/**
 * Checks that the person who removed a layer is told once that it is back, and that removing it again holds.
 *
 * @param people - the two people
 * @param store - the store of the person who removed it
 * @param ids - the layer they removed, and what it held that is elsewhere now
 */
async function toldAndRemovedAgain(people: Two, store: Store, ids: readonly string[]): Promise<void> {
  const conflicts = store.getSnapshot().conflicts;
  assert.equal(conflicts.length, 1, "told once");
  assert.deepEqual(conflicts[0]?.paths.map((path) => path.at(-1)), ids.map((id) => ({ id })), "about what they removed");
  assert.equal(store.keepMine(conflicts[0]?.id ?? ""), true);
  await store.flush();
  await people.mover.refresh();
  await people.mover.flush();
  await store.refresh();
  assert.deepEqual(ids.filter((id) => find(people.stored().layers, id) !== undefined), [], "removed again, and it stays removed");
  assert.equal(store.getSnapshot().conflicts.length, 0);
  assert.equal(people.mover.getSnapshot().conflicts.length, 0);
}

/** What the two do, and the head both orders end with. */
const CASES: readonly { readonly name: string; readonly remove: string; readonly told: readonly string[]; readonly move: (head: Head) => Head; readonly result: Head }[] = [
  { name: "out of it", remove: "houses", told: ["houses", "doors"], move: (head) => moved(head, "doors", null), result: moved(HEAD, "doors", null) },
  { name: "into it", remove: "houses", told: ["houses"], move: (head) => moved(head, "sky", "houses"), result: moved(HEAD, "sky", "houses") },
  { name: "inside it", remove: "houses", told: ["houses"], move: (head) => moved(head, "doors", "yard"), result: moved(HEAD, "doors", "yard") },
  { name: "into a group in it", remove: "houses", told: ["houses"], move: (head) => moved(head, "sky", "yard"), result: moved(HEAD, "sky", "yard") },
  { name: "out of a group in it", remove: "houses", told: ["houses", "well"], move: (head) => moved(head, "well", null), result: moved(HEAD, "well", null) },
  { name: "itself elsewhere", remove: "doors", told: ["doors"], move: (head) => moved(head, "doors", "yard"), result: moved(HEAD, "doors", "yard") },
];

for (const { name, remove, told, move, result } of CASES) {
  describe(`one removes "${remove}" while the other moves a layer ${name}`, () => {
    test("the removal is saved first: everything comes back with the move, and the remover is told", async () => {
      const people = await two();
      people.remover.editHead((head) => without(head, remove));
      people.mover.editHead(move);
      await people.remover.flush();
      await people.mover.flush();
      assert.deepEqual(people.stored(), result);
      assert.equal(people.mover.getSnapshot().conflicts.length, 0, "the move stands");
      await people.remover.refresh();
      await toldAndRemovedAgain(people, people.remover, told);
    });

    test("the move is saved first: everything stays with the move, and the remover is told", async () => {
      const people = await two();
      people.remover.editHead((head) => without(head, remove));
      people.mover.editHead(move);
      await people.mover.flush();
      await people.remover.flush();
      assert.deepEqual(people.stored(), result);
      await people.remover.refresh();
      await toldAndRemovedAgain(people, people.remover, told);
    });

    for (const signsOut of [false, true]) {
      test(`the remover left${signsOut ? " and signed out" : ""} before the move was saved: told when they open the document next`, async () => {
        const people = await two();
        people.remover.editHead((head) => without(head, remove));
        people.mover.editHead(move);
        await people.remover.close();
        if (signsOut) {
          clearSavedWrites(people.mira.storage as Storage, "mira");
        }
        await people.mover.flush();
        assert.deepEqual(people.stored(), result);
        const next = await open(people.mira);
        await toldAndRemovedAgain(people, next, told);
        await next.close();
        const later = await open(people.mira);
        assert.equal(later.getSnapshot().conflicts.length, 0, "not told a second time");
      });
    }

    test("the answer to the removal got lost: the same", async () => {
      let lose = true;
      const people = await two((host) => {
        const bridge = fakeHostBridge(host);
        return new Proxy(bridge, {
          get: (target, property): unknown =>
            property !== "savePartChanges"
              ? Reflect.get(target, property)
              : async (...request: Parameters<HostBridge["savePartChanges"]>): ReturnType<HostBridge["savePartChanges"]> => {
                  const answer = await target.savePartChanges(...request);
                  return lose ? { kind: "problem", problem: "network", status: 0, message: "offline" } : answer;
                },
        });
      });
      people.remover.editHead((head) => without(head, remove));
      people.mover.editHead(move);
      await people.remover.flush().catch(() => undefined);
      lose = false;
      await people.mover.flush();
      await people.remover.flush();
      await people.remover.refresh();
      assert.deepEqual(people.stored(), result);
      await toldAndRemovedAgain(people, people.remover, told);
    });

    test("another tab of the remover tells them when the one that saved it is gone", async () => {
      const people = await two();
      const second: Store = new PartsStore<Head, unknown>(fakeHostBridge(people.mira), FAKE_PROJECT_ID, "board");
      await second.setReading(true);
      await second.started;
      people.remover.editHead((head) => without(head, remove));
      people.mover.editHead(move);
      await people.remover.flush();
      await people.remover.setReading(true);
      await people.mover.flush();
      await second.setReading(false);
      await toldAndRemovedAgain(people, second, told);
    });
  });
}

describe("removals nobody else touched", () => {
  test("a removal holds while another person moves layers elsewhere", async () => {
    for (const first of ["remover", "mover"] as const) {
      const people = await two();
      people.remover.editHead((head) => without(head, "houses"));
      people.mover.editHead((head) => moved(head, "sky", null));
      await people[first].flush();
      await people[first === "remover" ? "mover" : "remover"].flush();
      await people.remover.refresh();
      assert.equal(find(people.stored().layers, "houses"), undefined);
      assert.deepEqual(people.remover.getSnapshot().conflicts, []);
    }
  });

  test("only what the move touched comes back, with the values saved last", async () => {
    const people = await two();
    people.remover.editHead((head) => ({ ...head, title: "Town" }));
    await people.remover.flush();
    await people.mover.refresh();
    people.remover.editHead((head) => without(without(head, "houses"), "places"));
    people.mover.editHead((head) => moved(head, "doors", null));
    await people.remover.flush();
    await people.mover.flush();
    assert.deepEqual(people.stored(), without(moved({ title: "Town", ...HEAD }, "doors", null), "places"));
  });

  test("a move made on an older state than the removed one never brings old values back: it is listed instead", async () => {
    const people = await two();
    people.mover.editHead((head) => moved(head, "doors", null));
    people.remover.editHead((head) => named(head, "signs", "Newest"));
    await people.remover.flush();
    people.remover.editHead((head) => without(head, "houses"));
    await people.remover.flush();
    await people.mover.flush();
    assert.equal(JSON.stringify(people.stored()).includes('"houses"'), false);
    const conflict = people.mover.getSnapshot().conflicts[0];
    assert.deepEqual(conflict?.paths.map((path) => path.at(-1)), [{ id: "doors" }], "the move that did not stand");
    assert.equal(people.mover.keepMine(conflict.id), true);
    await people.mover.flush();
    assert.deepEqual(find(people.stored().layers, "doors"), { id: "doors", name: "Doors" }, "until the person keeps it");
  });

  test("taking the removal back after the move brought it back never loses the old place unseen", async () => {
    const people = await two();
    people.remover.editHead((head) => without(head, "sky"));
    people.mover.editHead((head) => moved(head, "sky", "houses"));
    await people.remover.flush();
    await people.mover.flush();
    people.remover.editHead(() => HEAD);
    await people.remover.flush();
    await people.remover.refresh();
    assert.deepEqual(people.stored(), moved(HEAD, "sky", "houses"), "the move stands");
    const conflicts = people.remover.getSnapshot().conflicts;
    assert.equal(conflicts.length, 1, "the place that did not stand is listed");
    assert.equal(people.remover.keepMine(conflicts[0]?.id ?? ""), true);
    await people.remover.flush();
    assert.deepEqual(people.stored(), HEAD, "and can be kept");
  });

  test("keeping the old place of a layer never deletes the others of the group it was moved into", async () => {
    const people = await two();
    people.remover.editHead((head) => without(head, "houses"));
    people.remover.editHead((head) => without(head, "sky"));
    people.mover.editHead((head) => moved(head, "sky", "yard"));
    await people.remover.flush();
    await people.mover.flush();
    people.remover.editHead(() => without(HEAD, "houses"));
    await people.remover.flush();
    const conflict = people.remover.getSnapshot().conflicts.find(({ discarded }) => find((discarded as Head).layers, "sky") !== undefined);
    assert.equal(people.remover.keepMine(conflict?.id ?? ""), true);
    await people.remover.flush();
    assert.equal(people.stored().layers.some(({ id }) => id === "sky"), true, "the layer is where the person put it back");
    for (const id of ["houses", "doors", "signs", "yard", "well"]) {
      assert.notEqual(find(people.stored().layers, id), undefined, `${id} stays`);
    }
  });

  test("keeping the old list of a group never leaves a layer there twice that was moved out of it since", async () => {
    const people = await two();
    people.remover.editHead((head) => without(head, "houses"));
    await people.remover.flush();
    people.mover.editHead((head) => moved(head, "doors", "yard"));
    await people.mover.flush();
    people.remover.editHead(() => HEAD);
    await people.remover.flush();
    assert.equal(people.remover.getSnapshot().conflicts.length, 1, "the place that did not stand is listed");
    people.mover.editHead((head) => moved(moved(head, "doors", null), "well", "houses"));
    await people.mover.flush();
    await people.remover.refresh();
    const conflict = people.remover.getSnapshot().conflicts[0];
    assert.equal(people.remover.keepMine(conflict?.id ?? ""), true);
    await people.remover.flush();
    const ids = [...JSON.stringify(people.stored()).matchAll(/"id":"(\w+)"/g)].map(([, id]) => id).sort();
    assert.deepEqual(ids, ["doors", "ground", "houses", "places", "signs", "sky", "well", "yard"], "each layer is there once");
    assert.deepEqual(people.stored(), HEAD, "and everything is where the person had it");
  });

  for (const isEarly of [true, false]) {
    test(`a person who left twice while the save of their removal hung is told, its answer comes ${isEarly ? "before" : "after"} they can write again`, async () => {
      let answers = (): void => undefined;
      const held = new Promise<void>((resolve) => {
        answers = resolve;
      });
      let reads = (): void => undefined;
      let reading = Promise.resolve();
      const mira = createFakeHost();
      const ada = createFakeHost({ peer: mira, user: { username: "ada", displayName: "Ada" } });
      mira.server.add({ id: "board", module: "acme.board", type: "board", content: { head: HEAD, parts: {} }, parted: true, version: 3 });
      const real = fakeHostBridge(mira);
      const bridge: HostBridge = {
        ...real,
        readParts: async (...request) => {
          const result = await real.readParts(...request);
          await reading;
          return result;
        },
        savePartChanges: async (...request) => {
          const answer = await real.savePartChanges(...request);
          await held;
          return answer;
        },
      };
      const again = async (): Promise<Store> => {
        const store = PartsStore.open(bridge, FAKE_PROJECT_ID, "board") as unknown as Store;
        await mira.clock.advance(0);
        return store;
      };
      const remover = await again();
      const mover = await open(ada);
      mover.editHead((head) => moved(head, "doors", null));
      remover.editHead((head) => without(head, "houses"));
      void remover.close();
      await mira.clock.advance(0);
      assert.equal(await again(), remover, "goes on with the store that still saves");
      void remover.close();
      await mover.flush();
      assert.equal(remover.getSnapshot().conflicts.length, 0);
      if (isEarly) {
        reading = new Promise((resolve) => {
          reads = resolve;
        });
      }
      await again();
      answers();
      await mira.clock.advance(0);
      reads();
      await mira.clock.advance(100);
      const conflicts = remover.getSnapshot().conflicts;
      assert.deepEqual(conflicts.flatMap(({ paths }) => paths.map((path) => path.at(-1))), [{ id: "houses" }, { id: "doors" }], "told that it is back");
      await remover.close();
    });
  }

  test("a later change of the head does not hide which values were saved last", async () => {
    const people = await two();
    people.mover.editHead((head) => moved(head, "doors", null));
    people.remover.editHead((head) => without(head, "houses"));
    await people.remover.flush();
    people.remover.editHead((head) => ({ ...head, title: "Town" }));
    await people.remover.flush();
    await people.mover.flush();
    assert.deepEqual(people.stored(), { title: "Town", ...moved(HEAD, "doors", null) });
  });
});
