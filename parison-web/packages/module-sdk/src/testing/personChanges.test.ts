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
 * Tests the play of people who take turns at one browser: a careful sender passes, and a careless one is caught.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { HostBridge } from "../contracts/host.ts";
import type { FakeHost } from "../contracts/testing.ts";

import { createFakeBrowser } from "./fakeBrowser.ts";
import { fakeHostBridge } from "./fakeHost.ts";
import { playPersonChanges, type PersonSender } from "./personChanges.ts";
import { seedRange, seedsTitle } from "./seeds.ts";

const SEEDS = seedRange(1, 600, 40);

/** The action that stores a note. */
const ADD = "acme.notes.add";

/** How long the sender pauses before it sends again. */
const AGAIN_MS = 15_000;

/** The running senders, by what stands for their page. */
let running = new WeakMap<object, () => void>();

/**
 * Opens a sender that keeps its texts in a storage and sends them until the server has them, as a module does.
 *
 * @param bridge - the page's bridge
 * @param storage - where the texts are kept
 * @param page - what the one sender of a page hangs on
 * @returns the sender
 */
function openNotes(bridge: HostBridge, storage: Storage, page: object): PersonSender {
  const keys = (): string[] => Array.from({ length: storage.length }, (_, index) => storage.key(index) ?? "").filter((key) => key.startsWith("note:"));
  let send = running.get(page);
  if (send === undefined) {
    let stop: (() => void) | null = null;
    let busy = false;
    const work = async (): Promise<void> => {
      stop?.();
      stop = null;
      if (busy) {
        return;
      }
      busy = true;
      for (const key of keys()) {
        try {
          await bridge.runAction?.("p1", ADD, 1, { words: key.slice(5) });
          storage.removeItem(key);
        } catch {
          break;
        }
      }
      busy = false;
      if (keys().length > 0) {
        stop = bridge.clock.schedule(() => void work(), AGAIN_MS);
      }
    };
    send = () => void work();
    running.set(page, send);
  }
  const start = send;
  start();
  return {
    write(words) {
      storage.setItem(`note:${words}`, "");
      start();
    },
    shown: () => keys().map((key) => key.slice(5)),
    close: () => undefined,
  };
}

/**
 * Plays one run against a sender.
 *
 * @param seed - the seed
 * @param tabs - how many tabs
 * @param open - starts the sender
 * @returns what went wrong
 */
const play = (seed: number, tabs: 1 | 2, open: (host: FakeHost) => PersonSender): Promise<readonly string[]> => {
  running = new WeakMap();
  return playPersonChanges({ seed, tabs, action: ADD, wordsOf: (input) => [(input as { readonly words: string }).words], open });
};

describe("people who take turns at one browser", () => {
  for (const tabs of [1, 2] as const) {
    it(`find everything with a sender that keeps texts per person, in ${tabs} tab(s) ${seedsTitle(SEEDS, 600)}`, async () => {
      for (const seed of SEEDS) {
        assert.deepEqual(await play(seed, tabs, (host) => {
          const bridge = fakeHostBridge(host);
          const person = bridge.person?.();
          const storage = person?.storage("acme.notes");
          assert.ok(person !== undefined && storage !== null && storage !== undefined);
          return openNotes(bridge, storage, person);
        }), []);
      }
    });
  }

  it("catches a sender that keeps the texts of everybody in one place", async () => {
    const found: string[] = [];
    for (const seed of seedRange(1, 30, 30)) {
      const storages = new WeakMap<object, Storage>();
      found.push(...await play(seed, 2, (host) => {
        const storage = host.storage as Storage;
        storages.set(host, storage);
        return openNotes(fakeHostBridge(host), storage, host);
      }));
    }
    assert.ok(found.some((line) => line.includes("is stored under")) || found.some((line) => line.includes("is shown to")));
  });
});

describe("a browser that several people use", () => {
  it("goes on with the same host after an ended session, and with a new one after a sign-out", () => {
    const browser = createFakeBrowser();
    const tab = browser.openTab();
    const anna = tab.signIn("anna");
    browser.expireSession();
    anna.person.leave();
    assert.equal(tab.host, null);
    assert.equal(tab.signIn("anna"), anna);
    assert.equal(tab.signOut(), true);
    assert.equal(browser.session, null);
    assert.notEqual(tab.signIn("anna"), anna);
  });

  it("refuses the action of somebody who is no longer signed in, and ends every tab with the sign-out", async () => {
    const browser = createFakeBrowser({ prepare: (host) => host.setAction(ADD, () => "stored") });
    const [one, two] = [browser.openTab(), browser.openTab()];
    const anna = one.signIn("anna");
    const other = two.signIn("anna");
    two.signIn("ben");
    assert.equal(other.person.presence(), "gone");
    await assert.rejects(Promise.resolve(fakeHostBridge(anna).runAction?.("p1", ADD, 1, {})), { status: 401 });
    assert.equal(anna.person.presence(), "away");
    one.signIn("anna");
    const again = two.signIn("anna");
    const kept = fakeHostBridge(again).person?.().storage("acme.notes", { lifetime: "tab" });
    kept?.setItem("a", "waits");
    assert.equal(one.signOut(), false);
    assert.equal(one.signOut({ discard: true }), true);
    assert.equal(again.person.presence(), "gone");
    assert.equal(fakeHostBridge(two.signIn("anna")).person?.().storage("acme.notes", { lifetime: "tab" })?.length, 0);
  });
});
