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
 * Tests the gate that holds back what runs for a person who left, and what modules keep for a person.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { createPersonGate } from "./personGate.ts";
import { forgetPersonalEntries, openPersonalStorage, waitingPersonalKeys } from "./personalStorage.ts";

/**
 * Creates a storage like the browser's.
 *
 * @returns the empty storage
 */
function memoryStorage(): Storage {
  const entries = new Map<string, string>();
  return {
    get length() {
      return entries.size;
    },
    key: (index: number) => [...entries.keys()][index] ?? null,
    getItem: (key: string) => entries.get(key) ?? null,
    setItem: (key: string, value: string) => void entries.set(key, value),
    removeItem: (key: string) => void entries.delete(key),
    clear: () => entries.clear(),
  };
}

/**
 * Creates a clock whose timers fire when told.
 *
 * @returns the clock and what fires every waiting timer
 */
function manualClock() {
  const timers = new Set<() => void>();
  return {
    clock: {
      now: () => 0,
      schedule(callback: () => void) {
        timers.add(callback);
        return () => void timers.delete(callback);
      },
    },
    waiting: () => timers.size,
    fire() {
      for (const timer of [...timers]) {
        timers.delete(timer);
        timer();
      }
    },
  };
}

describe("the gate of a person", () => {
  it("lets the same person go on after their session ran out, and tells who listens", () => {
    const gate = createPersonGate(manualClock());
    gate.name("anna");
    const heard: string[] = [];
    const stop = gate.person().subscribe(() => heard.push(gate.presence()));
    gate.leave();
    gate.leave();
    assert.equal(gate.back(), true);
    stop();
    gate.leave();
    assert.deepEqual(heard, ["away", "here"]);
  });

  it("stays closed once the person signed out or somebody else was named", () => {
    for (const leave of [(gate: ReturnType<typeof createPersonGate>) => gate.end(), (gate: ReturnType<typeof createPersonGate>) => gate.name("ben")]) {
      const gate = createPersonGate(manualClock());
      gate.name("anna");
      leave(gate);
      assert.equal(gate.back(), false);
      gate.leave();
      gate.name("anna");
      assert.equal(gate.presence(), "gone");
      assert.equal(gate.person().username, "anna");
    }
  });

  it("notices a sign-out in another tab by itself", () => {
    let signOut: string | null = "first";
    const gate = createPersonGate({ ...manualClock(), lastSignOut: (username) => (username === "anna" ? signOut : "other") });
    gate.name("anna");
    assert.equal(gate.presence(), "here");
    signOut = "second";
    assert.equal(gate.person().presence(), "gone");
    assert.equal(gate.back(), false);
  });

  it("fires no timer any more once it is closed, and takes none", () => {
    const time = manualClock();
    const gate = createPersonGate(time);
    const fired: string[] = [];
    gate.clock.schedule(() => fired.push("early"), 1);
    time.fire();
    gate.clock.schedule(() => fired.push("late"), 1);
    gate.close();
    gate.clock.schedule(() => fired.push("later"), 1);
    assert.equal(time.waiting(), 0);
    assert.deepEqual(fired, ["early"]);
  });
});

describe("what modules keep for a person", () => {
  it("is read by the same person and module only", () => {
    const area = memoryStorage();
    const open = () => true;
    openPersonalStorage(area, "anna", "core.story", open).setItem("a", "hers");
    openPersonalStorage(area, "anna/waiting", "core.story", open).setItem("a", "another's");
    openPersonalStorage(area, "anna", "core.npc", open).setItem("a", "of the other module");
    assert.equal(openPersonalStorage(area, "ben", "core.story", open).length, 0);
    const own = openPersonalStorage(area, "anna", "core.story", open);
    assert.equal(own.length, 1);
    assert.equal(own.key(0), "a");
    assert.equal(own.getItem("a"), "hers");
    own.clear();
    assert.equal(area.length, 2);
  });

  it("counts what waits, and discards exactly what was asked about and every note", () => {
    const area = memoryStorage();
    const kept = openPersonalStorage(area, "anna", "core.story", () => true, { waits: (key) => !key.startsWith("page/") });
    kept.setItem("text/1", "asked about");
    kept.setItem("page/1", "a note");
    openPersonalStorage(area, "ben", "core.story", () => true).setItem("text/1", "Ben's");
    const asked = waitingPersonalKeys(area, "anna");
    assert.equal(asked.length, 1);
    kept.setItem("text/2", "began to wait later");
    forgetPersonalEntries(area, "anna", asked);
    assert.deepEqual([kept.length, kept.getItem("text/2")], [1, "began to wait later"]);
    assert.equal(waitingPersonalKeys(area, "ben").length, 1);
    assert.deepEqual(waitingPersonalKeys(null, "anna"), []);
  });

  it("lists the browser's keys once for who reads every entry, and sees each change", async () => {
    const area = memoryStorage();
    const read: number[] = [];
    const key = area.key.bind(area);
    area.key = (index) => {
      read.push(index);
      return key(index);
    };
    const open = () => true;
    const own = openPersonalStorage(area, "anna", "core.story", open);
    const twin = openPersonalStorage(area, "anna", "core.story", open);
    const list = () => Array.from({ length: own.length }, (_, index) => own.key(index));
    for (let index = 0; index < 50; index += 1) {
      own.setItem(`text/${String(index)}`, "waits");
    }
    assert.equal(list().length, 50);
    assert.ok(read.length <= 200, `${String(read.length)} keys read for 50 entries`);
    twin.removeItem("text/0");
    twin.setItem("text/new", "waits");
    assert.deepEqual([list().includes("text/0"), list().includes("text/new")], [false, true]);
    // Another tab replaces one text by another, so the number of entries stays the same.
    const [full] = waitingPersonalKeys(area, "anna");
    await Promise.resolve();
    area.removeItem(full ?? "");
    area.setItem(`${(full ?? "").replace(/text\/.*$/, "")}text/of-the-other-tab`, "waits");
    assert.ok(list().includes("text/of-the-other-tab"));
    own.clear();
    assert.equal(own.length, 0);
  });

  it("shows and takes nothing once the person is gone", () => {
    const area = memoryStorage();
    const gate = createPersonGate({
      ...manualClock(),
      storage: (username, module, open, options) => openPersonalStorage(area, username, module, open, options),
    });
    assert.equal(gate.person().storage("core.story"), null);
    gate.name("anna");
    const kept = gate.person().storage("core.story");
    kept?.setItem("a", "waits");
    gate.leave();
    assert.equal(kept?.getItem("a"), "waits");
    gate.end();
    assert.equal(kept?.getItem("a"), null);
    assert.equal(kept?.length, 0);
    assert.throws(() => kept?.setItem("b", "late"), { name: "InvalidStateError" });
    assert.equal(waitingPersonalKeys(area, "anna").length, 1);
    kept?.removeItem("a");
    kept?.clear();
    const asked = waitingPersonalKeys(area, "anna");
    assert.equal(asked.length, 1, "a late answer takes no text that is kept by now");
    forgetPersonalEntries(area, "anna", asked);
    assert.deepEqual(waitingPersonalKeys(area, "anna"), [], "what the person agreed to discard goes");
  });
});
