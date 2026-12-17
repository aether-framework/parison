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
 * Tests of the fake host: its clock, its server, its records, its translations and its peers.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostChannel } from "../contracts/host.ts";
import { createFakeHost, fakeHostBridge } from "./fakeHost.ts";

describe("the fake clock", () => {
  test("runs due timers in order, ties in scheduling order, and timers scheduled while advancing", async () => {
    const host = createFakeHost({ now: 1_000 });
    const runs: string[] = [];
    host.clock.schedule(() => runs.push("b"), 20);
    host.clock.schedule(() => runs.push("a"), 10);
    host.clock.schedule(() => {
      runs.push("c");
      host.clock.schedule(() => runs.push("d"), 5);
    }, 20);
    const cancel = host.clock.schedule(() => runs.push("never"), 15);
    cancel();
    cancel();
    await host.clock.advance(24);
    assert.deepEqual(runs, ["a", "b", "c"]);
    assert.equal(host.clock.now(), 1_024);
    await host.clock.advance(1);
    assert.deepEqual(runs, ["a", "b", "c", "d"]);
    assert.equal(host.clock.pending(), 0);
  });

  test("lets promises settle after each timer", async () => {
    const host = createFakeHost();
    const runs: string[] = [];
    host.clock.schedule(() => {
      void Promise.resolve()
        .then(() => Promise.resolve())
        .then(() => runs.push("settled"));
    }, 10);
    host.clock.schedule(() => runs.push("second"), 10);
    await host.clock.advance(10);
    assert.deepEqual(runs, ["settled", "second"]);
  });

  test("runAll stops a timer that reschedules itself forever", async () => {
    const host = createFakeHost();
    const tick = (): void => {
      host.clock.schedule(tick, 1);
    };
    tick();
    await assert.rejects(host.clock.runAll(), /runAll stopped after 10000 timers/);
  });
});

describe("the fake server", () => {
  test("refuses outdated versions and other data versions, and raises the version per stored change", async () => {
    const host = createFakeHost();
    const bridge = fakeHostBridge(host);
    host.server.add({ id: "d1", module: "acme.notes", type: "note", content: { a: 1 } });
    const saved = await bridge.saveContent("p", "d1", { a: 2 }, 0, 1);
    assert.equal(saved.kind, "saved");
    assert.equal(saved.kind === "saved" ? saved.read.summary.version : -1, 1);
    assert.equal(saved.kind === "saved" ? saved.read.summary.updatedBy?.displayName : null, "Mira");
    const outdated = await bridge.saveContent("p", "d1", { a: 3 }, 0, 1);
    assert.deepEqual(outdated.kind === "problem" ? [outdated.problem, outdated.status] : null, ["version-conflict", 409]);
    const other = await bridge.saveContent("p", "d1", { a: 3 }, 1, 2);
    assert.deepEqual(other.kind === "problem" ? other.problem : null, "data-version");
    assert.deepEqual(
      host.server.saves.map((save) => save.problem),
      [null, "version-conflict", "data-version"],
    );
  });

  test("answers unchanged for the current version and counts every read", async () => {
    const host = createFakeHost();
    const bridge = fakeHostBridge(host);
    host.server.add({ id: "d1", module: "acme.notes", type: "note", content: {} });
    assert.equal((await bridge.readDocument("p", "d1", 0)).kind, "unchanged");
    assert.equal((await bridge.readDocument("p", "d1", null)).kind, "read");
    host.server.edit("d1", () => ({ b: 1 }));
    assert.equal((await bridge.readDocument("p", "d1", 0)).kind, "read");
    assert.equal(host.server.readCount, 3);
  });

  test("answers scripted problems with their default status, in order", async () => {
    const host = createFakeHost();
    const bridge = fakeHostBridge(host);
    host.server.add({ id: "d1", module: "acme.notes", type: "note", content: {} });
    host.server.failNext("read", { problem: "forbidden" });
    host.server.failNext("read", { problem: "server", status: 503, message: "Down" });
    assert.deepEqual(await bridge.readDocument("p", "d1", null), {
      kind: "problem",
      problem: "forbidden",
      status: 403,
      message: "The fake server answered forbidden.",
    });
    assert.deepEqual(await bridge.readDocument("p", "d1", null), { kind: "problem", problem: "server", status: 503, message: "Down" });
    host.server.remove("d1");
    const gone = await bridge.readDocument("p", "d1", null);
    assert.deepEqual(gone.kind === "problem" ? [gone.problem, gone.status] : null, ["gone", 404]);
  });

  test("holds requests until released and answers them against the state then", async () => {
    const host = createFakeHost();
    const bridge = fakeHostBridge(host);
    host.server.add({ id: "d1", module: "acme.notes", type: "note", content: {} });
    const release = host.server.hold("save");
    const pending = bridge.saveContent("p", "d1", { a: 1 }, 0, 1);
    await host.clock.advance(0);
    assert.equal(host.server.saves.length, 0);
    host.server.edit("d1", () => ({ b: 1 }));
    release();
    release();
    const result = await pending;
    assert.equal(result.kind === "problem" ? result.problem : null, "version-conflict");
  });

  test("migrates content with the upgrade's migration", async () => {
    const host = createFakeHost();
    const bridge = fakeHostBridge(host);
    host.server.add({ id: "d1", module: "acme.notes", type: "note", content: { n: 1 } });
    const upgraded = host.server.upgrade("d1", 2, (content) => ({ ...(content as object), migrated: true }));
    assert.deepEqual(upgraded.content, { n: 1, migrated: true });
    assert.deepEqual(await bridge.migrateContent("p", "d1", { n: 5 }, 1), { kind: "migrated", content: { n: 5, migrated: true }, dataVersion: 2 });
    assert.throws(() => host.server.upgrade("d1", 2, (content) => content), /not higher/);
  });

  test("keeps its content apart from what callers hold", () => {
    const host = createFakeHost();
    const content = { list: [1] };
    host.server.add({ id: "d1", module: "acme.notes", type: "note", content });
    content.list.push(2);
    assert.deepEqual(host.server.get("d1")?.content, { list: [1] });
    assert.throws(() => host.server.add({ id: "d1", module: "acme.notes", type: "note", content }), /has a document d1 already/);
    assert.equal(host.server.get("nope"), null);
  });
});

describe("the fake host", () => {
  test("records toasts, confirmations, saved summaries, permission refreshes and expired sessions", async () => {
    const host = createFakeHost({ confirm: (request) => request.destructive !== true });
    const bridge = fakeHostBridge(host);
    bridge.toast({ message: "Hi" });
    assert.equal(await bridge.confirm({ title: "Go?", confirmLabel: "Go" }), true);
    assert.equal(await bridge.confirm({ title: "Delete?", confirmLabel: "Delete", destructive: true }), false);
    bridge.refreshPermissions("p1");
    bridge.sessionExpired();
    assert.deepEqual(host.toasts, [{ message: "Hi" }]);
    assert.equal(host.confirmations.length, 2);
    assert.deepEqual(host.permissionRefreshes, ["p1"]);
    assert.equal(host.sessionExpiredCount, 1);
  });

  test("notifies permission, language and theme listeners", () => {
    const host = createFakeHost({ role: "VIEWER" });
    const bridge = fakeHostBridge(host);
    const seen: string[] = [];
    bridge.subscribePermissions("p", () => seen.push(bridge.permissions("p").role));
    const stop = bridge.subscribeLanguage(() => seen.push(bridge.language()));
    bridge.subscribeTheme(() => seen.push(bridge.theme().scheme));
    assert.equal(bridge.permissions("p").canEdit, false);
    host.setRole("ADMIN");
    host.setLanguage("ja");
    stop();
    host.setLanguage("de");
    host.setTheme({ scheme: "dark" });
    assert.deepEqual(seen, ["ADMIN", "ja", "dark"]);
  });

  test("translates registered catalogs with placeholders, plurals and the English fallback", () => {
    const host = createFakeHost({ language: "de" });
    const bridge = fakeHostBridge(host);
    bridge.registerMessages("acme.notes", {
      en: { hello: "Hello {{name}}", items_one: "{{count}} item", items_other: "{{count}} items", nested: { deep: "Deep" } },
      de: { hello: "Hallo {{name}}", items_one: "{{count}} Eintrag", items_other: "{{count}} Einträge" },
    });
    assert.equal(bridge.hasMessages("acme.notes"), true);
    assert.equal(bridge.translate("acme.notes", "hello", { name: "Ada" }), "Hallo Ada");
    assert.equal(bridge.translate("acme.notes", "items", { count: 1 }), "1 Eintrag");
    assert.equal(bridge.translate("acme.notes", "items", { count: 3 }, "en"), "3 items");
    assert.equal(bridge.translate("acme.notes", "nested.deep"), "Deep");
    assert.equal(bridge.translate("acme.notes", "missing"), "missing");
    assert.equal(bridge.translate("other", "hello"), "hello");
  });

  test("shares server, clock, storage and channel with a peer, and keeps its own records", async () => {
    const first = createFakeHost({ storage: "memory" });
    const second = createFakeHost({ peer: first, language: "ja" });
    assert.equal(second.server, first.server);
    assert.equal(second.clock, first.clock);
    assert.equal(second.storage, first.storage);
    const received: unknown[] = [];
    requireChannel(fakeHostBridge(second).channel("c")).subscribe((message) => received.push(message));
    const own: unknown[] = [];
    const sender = requireChannel(fakeHostBridge(first).channel("c"));
    sender.subscribe((message) => own.push(message));
    sender.postMessage({ hello: 1 });
    await first.clock.advance(0);
    assert.deepEqual(received, [{ hello: 1 }]);
    assert.deepEqual(own, []);
    fakeHostBridge(first).toast({ message: "only first" });
    assert.equal(second.toasts.length, 0);
    assert.equal(fakeHostBridge(second).language(), "ja");
    assert.equal(fakeHostBridge(second).currentUser().username, "mira");
  });

  test("has no storage when asked for none, and refuses a host it did not make", () => {
    assert.equal(createFakeHost({ storage: "none" }).storage, null);
    assert.throws(() => fakeHostBridge({} as never), /not made by createFakeHost/);
  });

  test("runPending runs what is due now, and a periodic timer once", async () => {
    const host = createFakeHost();
    const clock = host.clock;
    const runs: string[] = [];
    const tick = (): void => {
      runs.push("tick");
      clock.schedule(tick, 30_000);
    };
    clock.schedule(tick, 30_000);
    clock.schedule(() => {
      runs.push("save");
      clock.schedule(() => runs.push("after save"), 10);
    }, 800);
    await clock.runPending();
    assert.deepEqual(runs, ["save", "after save", "tick"]);
    assert.equal(clock.pending(), 1);
  });

  test("canonicalizes stored content, as a server with its own rules does", async () => {
    const host = createFakeHost({ canonicalize: (content) => ({ ...(content as object), canonical: true }) });
    host.server.add({ id: "d1", module: "a.b", type: "t", content: { x: 1 } });
    const result = await fakeHostBridge(host).saveContent("p", "d1", { x: 2 }, 0, 1);
    assert.equal(result.kind, "saved");
    assert.deepEqual(result.kind === "saved" ? result.read.content : null, { x: 2, canonical: true });
    assert.deepEqual(host.server.edit("d1", (content) => content).content, { x: 2, canonical: true });
  });

  test("loses the messages a tab is told to lose", async () => {
    const first = createFakeHost({ loseMessage: (message) => (message as { readonly lost?: boolean }).lost === true });
    const second = createFakeHost({ peer: first });
    const received: unknown[] = [];
    requireChannel(fakeHostBridge(second).channel("c")).subscribe((message) => received.push(message));
    const sender = requireChannel(fakeHostBridge(first).channel("c"));
    sender.postMessage({ lost: true });
    sender.postMessage({ lost: false });
    await first.clock.advance(0);
    assert.deepEqual(received, [{ lost: false }]);
  });

  test("skews a tab's clock and throttles its timers", async () => {
    const shared = createFakeHost();
    const hidden = createFakeHost({ peer: shared, clockSkewMs: 5_000, timerThrottleMs: 60_000 });
    const clock = fakeHostBridge(hidden).clock;
    assert.equal(clock.now(), shared.clock.now() + 5_000);
    let ran = false;
    clock.schedule(() => {
      ran = true;
    }, 100);
    await shared.clock.advance(59_999);
    assert.equal(ran, false);
    await shared.clock.advance(1);
    assert.equal(ran, true);
  });

  test("grants Web Locks in order, refuses or steals them on request, and withdraws a waiting request", async () => {
    const host = createFakeHost();
    const locks = fakeHostBridge(host).locks?.();
    assert.ok(locks !== null && locks !== undefined);
    assert.equal(fakeHostBridge(createFakeHost({ locks: "none" })).locks?.(), null);
    const log: string[] = [];
    let releaseFirst: () => void = () => undefined;
    const first = locks.request("l", {}, (lock) => {
      log.push(`first ${lock === null ? "refused" : "granted"}`);
      return new Promise<void>((resolve) => {
        releaseFirst = resolve;
      });
    });
    await host.clock.advance(0);
    await locks.request("l", { ifAvailable: true }, async (lock) => {
      log.push(`second ${lock === null ? "refused" : "granted"}`);
    });
    const controller = new AbortController();
    const withdrawn = locks.request("l", { signal: controller.signal }, async () => {
      log.push("withdrawn granted");
    });
    controller.abort();
    await assert.rejects(withdrawn, { name: "AbortError" });
    const thief = locks.request("l", { steal: true }, async () => {
      log.push("thief granted");
    });
    await assert.rejects(first, { name: "AbortError" });
    await thief;
    releaseFirst();
    await host.clock.advance(0);
    assert.deepEqual(log, ["first granted", "second refused", "thief granted"]);
  });
});

/**
 * Returns a channel the fake host always provides.
 *
 * @param channel - the channel, or `null`
 * @returns the channel
 */
function requireChannel(channel: HostChannel | null): HostChannel {
  assert.ok(channel !== null, "the fake host provides a channel");
  return channel;
}

describe("the fake live server", () => {
  test("answers a repeated object edit with the object as it is now, and repeated cells with their first answer", async () => {
    const host = createFakeHost();
    host.server.add({
      id: "d1",
      module: "map",
      type: "map",
      content: { head: {}, parts: { "spawns/objects/0/0": { "spawn-1": { x: 1, y: 1, name: "Gate" } } } },
      parted: true,
    });
    const live = fakeHostBridge(host).live?.();
    assert.ok(live !== null && live !== undefined);
    const stream = live.openStream("p1", "d1", () => undefined);
    const place = { part: "spawns", layer: "objects", id: "spawn-1" };
    const rename = (id: string, name: string): ReturnType<typeof stream.send> =>
      stream.send("objects.update", { ...place, stroke: id, changes: { name } }, id);
    const paint = (): ReturnType<typeof stream.send> =>
      stream.send("grid.set", { part: "tiles", layer: "ground", stroke: "paint", cells: [0, 0, 1] }, "paint");
    const told = async (answer: ReturnType<typeof stream.send>): Promise<unknown> => {
      const ack = await answer;
      assert.ok(ack.status === "accepted", JSON.stringify(ack));
      assert.equal(ack.repeated, true);
      return ack.data;
    };
    const painted = await paint();
    assert.equal((await rename("first", "North gate")).status, "accepted");
    assert.equal((await rename("second", "South gate")).status, "accepted");
    assert.deepEqual(await told(rename("first", "North gate")), { object: { x: 1, y: 1, name: "South gate" } });
    assert.equal((await stream.send("objects.delete", { ...place, stroke: "gone" }, "gone")).status, "accepted");
    assert.deepEqual(await told(rename("first", "North gate")), { object: null });
    assert.deepEqual(await told(paint()), painted.status === "accepted" ? painted.data : null);
    stream.close();
  });
});
