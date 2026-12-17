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
 * Tests of changes to stored custom properties: values set at a place, created where missing, references, removal and
 * additions, with what the browser does not know kept.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { propertyAt, storedProperties, withAdded, withoutAt, withValueAt } from "./properties.ts";
import type { StoredProperty } from "./properties.ts";

/** A stored list with a kept form, a class value and a list. */
const STORED: readonly StoredProperty[] = [
  { name: "face", propertyType: "Facing", value: "down", form: { order: ["name", "value"] } },
  { name: "where", type: "class", propertyType: "Point", members: [{ name: "x", type: "float", value: "0.5" }] },
  { name: "kinds", type: "list", items: [{ name: "", value: "rock" }, { name: "", value: "tree" }] },
];

describe("stored properties", () => {
  test("a place is found by names and item indexes", () => {
    assert.equal(propertyAt(STORED, ["where", "x"])?.value, "0.5");
    assert.equal(propertyAt(STORED, ["kinds", 1])?.value, "tree");
    assert.equal(propertyAt(STORED, ["where", "y"]), undefined);
    assert.equal(propertyAt(STORED, []), undefined);
    assert.deepEqual(storedProperties("nope"), []);
    assert.deepEqual(storedProperties([1, null, { name: "a" }]), [{ name: "a" }]);
  });

  test("setting a value keeps what the browser does not know of the property", () => {
    const next = withValueAt(STORED, ["face"], { value: "up" }, [{ type: "string", propertyType: "Facing" }]);
    assert.deepEqual(next[0], { name: "face", propertyType: "Facing", value: "up", form: { order: ["name", "value"] } });
    assert.equal(next[1], STORED[1]);
    assert.equal(STORED[0]?.value, "down");
  });

  test("setting a member of a class value that is not set adds the class value first", () => {
    const next = withValueAt([], ["spawn", "where", "x"], { value: "4" }, [{ type: "class", propertyType: "Spawn" }, { type: "class", propertyType: "Point" }, { type: "float" }]);
    assert.deepEqual(next, [
      { name: "spawn", type: "class", propertyType: "Spawn", members: [{ name: "where", type: "class", propertyType: "Point", members: [{ name: "x", type: "float", value: "4" }] }] },
    ]);
  });

  test("a list item is set by its index", () => {
    const next = withValueAt(STORED, ["kinds", 0], { value: "moss" }, [{ type: "list" }, { type: "string" }]);
    assert.deepEqual(propertyAt(next, ["kinds", 0]), { name: "", value: "moss" });
    assert.deepEqual(propertyAt(next, ["kinds", 1]), { name: "", value: "tree" });
  });

  test("an object reference carries the target's stable id beside its Tiled id, and can point at none", () => {
    const picked = withValueAt([], ["door"], { value: "7", object: "019a-door" }, [{ type: "object" }]);
    assert.deepEqual(picked, [{ name: "door", type: "object", value: "7", object: "019a-door" }]);
    const cleared = withValueAt(picked, ["door"], { value: "0", object: null }, [{ type: "object" }]);
    assert.deepEqual(cleared, [{ name: "door", type: "object", value: "0" }]);
  });

  test("a file reference names a file or a document, never both", () => {
    const file = withValueAt([{ name: "sprite", type: "file", value: "a.tmx", document: { document: "d1" } }], ["sprite"], { value: "lamp.png", file: { asset: "f1" } }, [{ type: "file" }]);
    assert.deepEqual(file, [{ name: "sprite", type: "file", value: "lamp.png", file: { asset: "f1" } }]);
    const document = withValueAt(file, ["sprite"], { value: "b.tmx", document: "d2" }, [{ type: "file" }]);
    assert.deepEqual(document, [{ name: "sprite", type: "file", value: "b.tmx", document: { document: "d2" } }]);
  });

  test("a property is taken away at any depth, and a missing place changes nothing", () => {
    assert.deepEqual(withoutAt(STORED, ["face"]).map((entry) => entry.name), ["where", "kinds"]);
    assert.deepEqual(propertyAt(withoutAt(STORED, ["where", "x"]), ["where"])?.members, []);
    assert.deepEqual(withoutAt(STORED, ["nowhere"]), [...STORED]);
  });

  test("a property is added at the end of the list, of a class value's members, or of a list's items", () => {
    assert.deepEqual(withAdded(STORED, [], "seed", { type: "int" }, "7").at(-1), { name: "seed", type: "int", value: "7" });
    assert.deepEqual(propertyAt(withAdded(STORED, ["where"], "y", { type: "float" }, "1"), ["where", "y"]), { name: "y", type: "float", value: "1" });
    assert.deepEqual(propertyAt(withAdded(STORED, ["kinds"], "", { type: "string" }, "moss"), ["kinds", 2]), { name: "", value: "moss" });
    assert.deepEqual(withAdded(STORED, ["nowhere"], "a", { type: "string" }, ""), [...STORED]);
  });
});
