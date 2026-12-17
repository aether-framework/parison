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
 * Tests that a person signing in on a browser does not inherit the work of the person before.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { beforeEach, describe, it } from "node:test";

import { adoptWorkspace } from "./personalStorage.ts";

/**
 * A browser's local storage, kept in a map.
 */
class MemoryStorage {
  /** The entries. */
  readonly entries = new Map<string, string>();

  /**
   * The number of entries.
   *
   * @returns the count
   */
  get length(): number {
    return this.entries.size;
  }

  /**
   * The key at a position.
   *
   * @param index - the position
   * @returns the key, or `null` past the end
   */
  key(index: number): string | null {
    return [...this.entries.keys()][index] ?? null;
  }

  /**
   * Reads an entry.
   *
   * @param key - the key
   * @returns the value, or `null`
   */
  getItem(key: string): string | null {
    return this.entries.get(key) ?? null;
  }

  /**
   * Writes an entry.
   *
   * @param key - the key
   * @param value - the value
   */
  setItem(key: string, value: string): void {
    this.entries.set(key, value);
  }

  /**
   * Removes an entry.
   *
   * @param key - the key
   */
  removeItem(key: string): void {
    this.entries.delete(key);
  }
}

let storage = new MemoryStorage();

beforeEach(() => {
  storage = new MemoryStorage();
  (globalThis as { window?: unknown }).window = { localStorage: storage };
});

describe("the browser's work in the projects", () => {
  it("forgets the tabs, the preview tab, the pinned tabs and the open folders of the person before, and keeps everything else", () => {
    adoptWorkspace("erik");
    storage.setItem("parison.tabs.p1", "[\"d1\"]");
    storage.setItem("parison.previewTab.p1", "d1");
    storage.setItem("parison.pinnedTabs.p1", "[\"d1\"]");
    storage.setItem("parison.tree.collapsed.p1", "{}");
    storage.setItem("parison.theme", "dark");

    adoptWorkspace("mara");

    assert.deepEqual([...storage.entries.keys()].sort(), ["parison.theme", "parison.workspaceOwner"]);
    assert.equal(storage.getItem("parison.workspaceOwner"), "mara");
  });

  it("keeps them for the same person signing in again", () => {
    adoptWorkspace("erik");
    storage.setItem("parison.tabs.p1", "[\"d1\"]");

    adoptWorkspace("erik");

    assert.equal(storage.getItem("parison.tabs.p1"), "[\"d1\"]");
  });

  it("forgets what a browser kept before it knew whose it was", () => {
    storage.setItem("parison.tabs.p1", "[\"d1\"]");

    adoptWorkspace("aiko");

    assert.equal(storage.getItem("parison.tabs.p1"), null);
  });
});
