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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { HostActivity } from "@parison/module-sdk/host";

import type { SystemInfo } from "../../api/types.ts";

import {
  createUpdateWatcher,
  type ServerUpdate,
  FOCUS_CHECK_INTERVAL_MS,
  markUpdateReload,
  RELOAD_MARK_KEY,
  RELOAD_MARK_TTL_MS,
  takeUpdateReload,
  UPDATE_CHECK_INTERVAL_MS,
} from "./updates.ts";

/**
 * Lets pending promise callbacks run.
 *
 * @returns a promise that settles after them
 */
function settle(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

/**
 * Describes a server run: a boot id, optionally with another version or module fingerprint.
 *
 * @param bootId - the run's boot id
 * @param version - the server's version
 * @param modulesHash - the fingerprint of its modules
 * @returns the description
 */
function system(bootId: string, version = "0.1.0", modulesHash = "m1"): SystemInfo {
  return { name: "Parison", version, bootId, modulesHash, history: { retentionDays: 365, maxEntriesPerPath: 200 } };
}

/**
 * Creates a watcher over scripted server descriptions, a manual clock and a manual window.
 *
 * @param ids - the answers, in order: a boot id of version 0.1.0 with modules `m1`, a full description, or `null` for
 *   a failed read; the last one repeats
 * @param baseline - the boot id or description read when the page loaded, if the test passes one
 * @returns the watcher and its controls
 */
function watcherWith(ids: (string | SystemInfo | null)[], baseline?: Promise<string | SystemInfo | null>) {
  const timers: { at: number; run: () => void; canceled: boolean }[] = [];
  let now = 0;
  let reads = 0;
  let changes = 0;
  let reconnects = 0;
  const updates: ServerUpdate[] = [];
  const listeners = new Set<(activity: HostActivity) => void>();
  const toSystem = (value: string | SystemInfo | null | undefined): SystemInfo | null =>
    value === null || value === undefined ? null : typeof value === "string" ? system(value) : value;
  const watcher = createUpdateWatcher({
    ...(baseline === undefined ? {} : { baseline: baseline.then(toSystem) }),
    readSystem: async () => {
      const answer = toSystem(ids[Math.min(reads, ids.length - 1)]);
      reads += 1;
      return answer;
    },
    onReconnected: () => {
      reconnects += 1;
    },
    clock: {
      now: () => now,
      schedule: (run, delay) => {
        const timer = { at: now + delay, run, canceled: false };
        timers.push(timer);
        return () => {
          timer.canceled = true;
        };
      },
    },
    activity: (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    onUpdated: (update) => {
      changes += 1;
      updates.push(update);
    },
  });
  return {
    watcher,
    reads: () => reads,
    changes: () => changes,
    updates: () => updates,
    reconnects: () => reconnects,
    listening: () => listeners.size,
    focus: () => listeners.forEach((listener) => listener("focus")),
    hide: () => listeners.forEach((listener) => listener("hidden")),
    advance: async (ms: number) => {
      now += ms;
      for (const timer of [...timers]) {
        if (!timer.canceled && timer.at <= now) {
          timer.canceled = true;
          timer.run();
          await settle();
        }
      }
    },
    pendingTimers: () => timers.filter((timer) => !timer.canceled).length,
  };
}

describe("update watcher", () => {
  it("takes the first reading as the baseline and stays quiet while it holds", async () => {
    const harness = watcherWith(["boot-1"]);
    await settle();
    assert.equal(harness.reads(), 1);
    await harness.advance(FOCUS_CHECK_INTERVAL_MS);
    harness.focus();
    await settle();
    await harness.advance(UPDATE_CHECK_INTERVAL_MS);
    assert.equal(harness.reads(), 3);
    assert.equal(harness.changes(), 0);
    assert.equal(harness.watcher.changed(), false);
  });

  it("asks every five minutes, not earlier", async () => {
    const harness = watcherWith(["boot-1"]);
    await settle();
    await harness.advance(UPDATE_CHECK_INTERVAL_MS - 1);
    assert.equal(harness.reads(), 1);
    await harness.advance(1);
    assert.equal(harness.reads(), 2);
    await harness.advance(UPDATE_CHECK_INTERVAL_MS);
    assert.equal(harness.reads(), 3);
  });

  it("says nothing about a restart with the same version and modules, and keeps watching", async () => {
    const harness = watcherWith(["boot-1", "boot-2", "boot-3", system("boot-3", "0.2.0")]);
    await settle();
    await harness.watcher.check();
    await harness.watcher.check();
    assert.equal(harness.changes(), 0, "two restarts are no update");
    assert.equal(harness.watcher.changed(), false);
    assert.equal(harness.reconnects(), 0, "a restart nobody noticed is not told");
    assert.equal(harness.listening(), 1);
    await harness.watcher.check();
    assert.equal(harness.changes(), 1, "an update after the restarts is still seen");
  });

  it("says it reconnected after a restart only when a read failed while the server was away", async () => {
    const harness = watcherWith(["boot-1", null, null, "boot-2", null, "boot-2"]);
    await settle();
    await harness.watcher.check();
    await harness.watcher.check();
    assert.equal(harness.reconnects(), 0);
    await harness.watcher.check();
    assert.equal(harness.reconnects(), 1);
    await harness.watcher.check();
    await harness.watcher.check();
    assert.equal(harness.reconnects(), 1, "a failed read on the same run is no restart");
    assert.equal(harness.changes(), 0);
  });

  it("reports a new version once, on focus, and stops watching", async () => {
    const harness = watcherWith(["boot-1", system("boot-2", "0.2.0")]);
    await settle();
    await harness.advance(FOCUS_CHECK_INTERVAL_MS);
    harness.hide();
    await settle();
    assert.equal(harness.reads(), 1, "hiding the page asks nothing");
    harness.focus();
    await settle();
    assert.equal(harness.changes(), 1);
    assert.deepEqual(harness.updates(), [{ version: "0.2.0", versionChanged: true }]);
    assert.equal(harness.watcher.changed(), true);
    assert.equal(harness.listening(), 0);
    assert.equal(harness.pendingTimers(), 0);
    harness.focus();
    await harness.watcher.check();
    assert.equal(harness.changes(), 1);
  });

  it("reports a module upgrade under the same version, with or without a restart", async () => {
    const restarted = watcherWith(["boot-1", system("boot-2", "0.1.0", "m2")]);
    await settle();
    await restarted.watcher.check();
    assert.deepEqual(restarted.updates(), [{ version: "0.1.0", versionChanged: false }]);
    const live = watcherWith(["boot-1", system("boot-1", "0.1.0", "m2")]);
    await settle();
    await live.watcher.check();
    assert.equal(live.changes(), 1, "a module added without a restart");
  });

  it("reports an update found by an explicit check after a failed load", async () => {
    const harness = watcherWith(["boot-1", system("boot-2", "0.2.0")]);
    await settle();
    await harness.watcher.check();
    assert.equal(harness.changes(), 1);
  });

  it("does not count a server that cannot be reached as a new one", async () => {
    const harness = watcherWith([null, "boot-1", null, "boot-1"]);
    await settle();
    await harness.watcher.check();
    await harness.watcher.check();
    await harness.watcher.check();
    assert.equal(harness.changes(), 0);
    assert.equal(harness.reconnects(), 0);
  });

  it("asks on focus at most once per interval, while explicit checks always ask", async () => {
    const harness = watcherWith(["boot-1"]);
    await settle();
    harness.focus();
    await settle();
    assert.equal(harness.reads(), 1, "the start just asked");
    await harness.advance(FOCUS_CHECK_INTERVAL_MS - 1);
    harness.focus();
    await settle();
    assert.equal(harness.reads(), 1);
    await harness.advance(1);
    harness.focus();
    harness.focus();
    await settle();
    assert.equal(harness.reads(), 2);
    await harness.watcher.check();
    assert.equal(harness.reads(), 3);
  });

  it("compares the first read with the reading taken when the page loaded", async () => {
    const harness = watcherWith([system("boot-2", "0.2.0")], Promise.resolve("boot-1"));
    await settle();
    assert.equal(harness.changes(), 1, "the server was updated before the watcher started");
    const restarted = watcherWith(["boot-2"], Promise.resolve("boot-1"));
    await settle();
    assert.equal(restarted.changes(), 0, "a restart before the watcher started is no update");
  });

  it("takes the first read as the baseline when the read at load failed", async () => {
    const harness = watcherWith([system("boot-2", "0.2.0")], Promise.resolve(null));
    await settle();
    await harness.watcher.check();
    assert.equal(harness.changes(), 0);
  });

  it("stops on request", async () => {
    const harness = watcherWith(["boot-1", system("boot-2", "0.2.0")]);
    await settle();
    harness.watcher.stop();
    await harness.watcher.check();
    await harness.advance(UPDATE_CHECK_INTERVAL_MS);
    assert.equal(harness.changes(), 0);
    assert.equal(harness.reads(), 1);
  });
});

/**
 * A storage in memory.
 *
 * @returns the storage
 */
function memoryStorage(): Storage {
  const items = new Map<string, string>();
  return {
    get length() {
      return items.size;
    },
    clear: () => items.clear(),
    getItem: (key) => items.get(key) ?? null,
    key: (index) => [...items.keys()][index] ?? null,
    removeItem: (key) => {
      items.delete(key);
    },
    setItem: (key, value) => {
      items.set(key, value);
    },
  };
}

describe("reload mark", () => {
  it("is taken once within its time to live", () => {
    const storage = memoryStorage();
    markUpdateReload(storage, 1_000);
    assert.equal(storage.getItem(RELOAD_MARK_KEY), "1000");
    assert.equal(takeUpdateReload(storage, 1_000 + RELOAD_MARK_TTL_MS), true);
    assert.equal(takeUpdateReload(storage, 1_000 + RELOAD_MARK_TTL_MS), false);
  });

  it("is ignored when stale or from the future, and removed either way", () => {
    const storage = memoryStorage();
    markUpdateReload(storage, 1_000);
    assert.equal(takeUpdateReload(storage, 1_001 + RELOAD_MARK_TTL_MS), false);
    assert.equal(storage.getItem(RELOAD_MARK_KEY), null);
    markUpdateReload(storage, 5_000);
    assert.equal(takeUpdateReload(storage, 4_000), false);
  });

  it("does nothing without storage", () => {
    markUpdateReload(null, 0);
    assert.equal(takeUpdateReload(null, 0), false);
  });
});
