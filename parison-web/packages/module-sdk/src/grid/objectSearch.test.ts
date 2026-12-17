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
 * Tests of the object search's matching and the fake server's search over its stored parts.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { createFakeHost } from "../testing/fakeHost.ts";
import { displayNameOf, foldText, nameInWords, objectMatches, searchStoredObjects } from "./objectSearch.ts";

/** The parts of a map the tests search. */
const PARTS: Readonly<Record<string, unknown>> = {
  "objects/walls/0,0": { o2: { name: "Old Well", x: 1, y: 1 }, o1: { name: "Gate", x: 2, y: 2 } },
  "objects/walls/1,0": { o4: { name: "Wishing well", x: 600, y: 1 } },
  "objects/forest.edge/0,0": { o3: { name: "Tree", type: "WELLSPRING", x: 1, y: 1 } },
  "objects/forest/0,0": { o5: { name: "Chest", properties: [{ name: "title", value: "Golden Chest" }, { name: "loot", value: "Key" }], x: 3, y: 3 } },
  "tiles/ground/0,0": { cells: "eJw=" },
};

describe("objectMatches", () => {
  test("names, classes, names in words and display names match folded; other properties and numbers do not", () => {
    const chest = { name: "chest_1", type: "Loot", open: true, x: 10, y: 0, properties: { title: "Golden Chest", note: "rare" } };
    assert.equal(objectMatches(chest, "golden c"), true);
    assert.equal(objectMatches(chest, "LOOT"), true);
    assert.equal(objectMatches(chest, "chest 1"), true);
    assert.equal(objectMatches(chest, "rare"), false);
    assert.equal(objectMatches(chest, "10"), false);
    assert.equal(objectMatches(chest, "true"), false);
    assert.equal(objectMatches({ name: "Brücke", x: 0, y: 0 }, "BRÜ"), true);
    assert.equal(objectMatches({ name: "GROSSE STRASSE", x: 0, y: 0 }, "Straße"), true);
    assert.equal(objectMatches({ name: "東京駅の出口", x: 0, y: 0 }, "東京駅"), true);
    assert.equal(objectMatches({ name: "No anchor" }, "anchor"), false);
  });

  test("reads display names and words as the server does", () => {
    assert.equal(displayNameOf({ label: "L", title: " ", display_name: "D" }), "D");
    assert.equal(displayNameOf([{ name: "displayName", type: "int", value: "7" }, { name: "title", type: "string", value: "T" }]), "T");
    assert.equal(displayNameOf(undefined), null);
    assert.equal(nameInWords("oldWell2Gate"), "old Well2 Gate");
    assert.equal(foldText("STRASSE"), foldText("Straße"));
  });
});

describe("searchStoredObjects", () => {
  test("orders by layer, then by id, projects what a list shows, and cuts at the limit", () => {
    const all = searchStoredObjects(PARTS, { kind: "objects", query: "well" }, 4);
    assert.deepEqual(all.kind === "found" ? all.found.results.map((result) => `${result.layer}:${result.id}`) : null, [
      "forest.edge:o3",
      "walls:o2",
      "walls:o4",
    ]);
    assert.deepEqual(all.kind === "found" ? [all.found.results[0], all.found.version, all.found.skipped] : null, [
      { layer: "forest.edge", id: "o3", name: "Tree", type: "WELLSPRING", displayName: null, x: 1, y: 1 },
      4,
      0,
    ]);
    const cut = searchStoredObjects(PARTS, { kind: "objects", query: "well", limit: 2 });
    assert.deepEqual(cut.kind === "found" ? [cut.found.results.length, cut.found.truncated] : null, [2, true]);
  });

  test("searches only the layers named, none for an empty list, and counts unreadable buckets as skipped", () => {
    const walls = searchStoredObjects(PARTS, { kind: "objects", query: "e", layers: ["walls"] });
    assert.deepEqual(walls.kind === "found" ? walls.found.results.map((result) => result.id) : null, ["o1", "o2", "o4"]);
    const none = searchStoredObjects(PARTS, { kind: "objects", query: "e", layers: [] });
    assert.deepEqual(none.kind === "found" ? none.found.results : null, []);
    const broken = searchStoredObjects({ ...PARTS, "objects/walls/2,0": [1], "objects/walls/3,0": { o9: { name: "well", x: "1", y: 0 } } }, {
      kind: "objects",
      query: "well",
    });
    assert.deepEqual(broken.kind === "found" ? [broken.found.results.length, broken.found.skipped] : null, [3, 2]);
  });

  test("refuses what the server refuses", () => {
    for (const request of [
      { kind: "tiles", query: "x" },
      { kind: "objects", query: "  " },
      { kind: "objects", query: "x".repeat(101) },
      { kind: "objects", query: "x", limit: 0 },
      { kind: "objects", query: "x", limit: 201 },
      { kind: "objects", query: "x", layers: ["no/layer"] },
      { kind: "objects", query: "x", layers: Array.from({ length: 257 }, (_, index) => `l${String(index)}`) },
    ]) {
      const result = searchStoredObjects(PARTS, request);
      assert.equal(result.kind === "problem" ? result.problem : null, "rejected", JSON.stringify(request));
    }
    const longest = searchStoredObjects(PARTS, { kind: "objects", query: "x".repeat(100) });
    assert.equal(longest.kind, "found");
  });
});

describe("the fake server's search", () => {
  test("searches the stored parts of a document with its version, and refuses a whole one", async () => {
    const host = createFakeHost();
    host.server.add({ id: "map", module: "acme.maps", type: "map", content: { head: {}, parts: PARTS }, parted: true });
    host.server.add({ id: "note", module: "acme.maps", type: "note", content: { text: "well" } });
    const found = await host.server.searchObjects("map", { kind: "objects", query: "golden" });
    assert.deepEqual(found.kind === "found" ? found.found.results : null, [
      { layer: "forest", id: "o5", name: "Chest", type: null, displayName: "Golden Chest", x: 3, y: 3 },
    ]);
    assert.equal(found.kind === "found" ? found.found.version : null, host.server.get("map")?.summary.version);
    assert.deepEqual(host.server.searches, [{ documentId: "map", request: { kind: "objects", query: "golden" } }]);
    const whole = await host.server.searchObjects("note", { kind: "objects", query: "well" });
    assert.equal(whole.kind === "problem" ? whole.problem : null, "rejected");
  });
});
