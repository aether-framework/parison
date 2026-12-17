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
 * Tests of the chunk cache: its byte budget, least-recently-used eviction, the protection of the current frame's
 * images, and freeing every value that leaves.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { ChunkCache } from "./cache.ts";

describe("the chunk cache", () => {
  test("evicts the least recently used values when it goes over its budget, and frees them", () => {
    const freed: string[] = [];
    const cache = new ChunkCache<string>(300, (key) => freed.push(key));
    cache.nextFrame();
    cache.set("a", "A", 100);
    cache.set("b", "B", 100);
    cache.set("c", "C", 100);
    cache.nextFrame();
    assert.equal(cache.get("a"), "A");
    cache.set("d", "D", 100);
    assert.deepEqual(freed, ["b"]);
    assert.deepEqual(cache.keys(), ["c", "a", "d"]);
    assert.equal(cache.bytes, 300);
  });

  test("holds exactly its budget, and one byte more evicts", () => {
    const cache = new ChunkCache<number>(200);
    cache.nextFrame();
    cache.set("a", 1, 100);
    cache.nextFrame();
    cache.set("b", 2, 100);
    assert.equal(cache.size, 2);
    cache.nextFrame();
    cache.set("c", 3, 1);
    assert.deepEqual(cache.keys(), ["b", "c"]);
  });

  test("never evicts what the current frame used, even over its budget", () => {
    const cache = new ChunkCache<number>(100);
    cache.nextFrame();
    cache.set("a", 1, 100);
    cache.set("b", 2, 100);
    cache.set("c", 3, 100);
    assert.equal(cache.size, 3);
    assert.equal(cache.bytes, 300);
    cache.nextFrame();
    cache.get("c");
    cache.set("d", 4, 50);
    assert.deepEqual(cache.keys(), ["c", "d"]);
    assert.equal(cache.bytes, 150);
  });

  test("peek does not make a value recent; get does", () => {
    const cache = new ChunkCache<number>(200);
    cache.nextFrame();
    cache.set("a", 1, 100);
    cache.set("b", 2, 100);
    cache.nextFrame();
    assert.equal(cache.peek("a"), 1);
    cache.set("c", 3, 100);
    assert.deepEqual(cache.keys(), ["b", "c"]);
  });

  test("frees a replaced value, but not when the same value is set again", () => {
    const freed: number[] = [];
    const cache = new ChunkCache<number>(1000, (_key, value) => freed.push(value));
    cache.set("a", 1, 10);
    cache.set("a", 2, 20);
    cache.set("a", 2, 20);
    assert.deepEqual(freed, [1]);
    assert.equal(cache.bytes, 20);
  });

  test("swaps a value in place without freeing it or changing its size", () => {
    const freed: number[] = [];
    const cache = new ChunkCache<number>(1000, (_key, value) => freed.push(value));
    cache.set("a", 1, 10);
    assert.equal(cache.swap("a", 5), true);
    assert.equal(cache.swap("missing", 5), false);
    assert.equal(cache.peek("a"), 5);
    assert.deepEqual(freed, []);
    assert.equal(cache.bytes, 10);
  });

  test("deletes by key and by predicate, freeing each, and clears", () => {
    const freed: string[] = [];
    const cache = new ChunkCache<number>(1000, (key) => freed.push(key));
    cache.set("b:1", 1, 10);
    cache.set("b:2", 2, 10);
    cache.set("o:1", 3, 10);
    assert.equal(cache.delete("b:1"), true);
    assert.equal(cache.delete("b:1"), false);
    assert.equal(cache.deleteWhere((key) => key.startsWith("o:")), 1);
    cache.clear();
    assert.deepEqual(freed, ["b:1", "o:1", "b:2"]);
    assert.equal(cache.bytes, 0);
    assert.equal(cache.has("b:2"), false);
  });
});
