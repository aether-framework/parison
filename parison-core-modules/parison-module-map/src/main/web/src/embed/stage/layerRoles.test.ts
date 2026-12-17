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
 * Tests of finding the layers whose role says that figures are sorted among their objects.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { LayerJson } from "../../model/head.ts";
import { readLayerRole, sortedLayersOf } from "./layerRoles.ts";
import type { LayerRoleInfo } from "./layerRoles.ts";

/**
 * Makes a layer.
 *
 * @param id - the id
 * @param fields - fields to change
 * @returns the layer
 */
function layer(id: string, fields: Partial<LayerJson> = {}): LayerJson {
  return {
    id, kind: "objects", name: id, className: "", visible: true, locked: false, opacity: 1, tintColor: null, offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1,
    mode: null, properties: [], color: null, drawOrder: "topdown", image: null, repeatX: false, repeatY: false, layers: [], spec: null, variant: null, ...fields,
  };
}

/** A role that sorts figures, for layers named "ysort". */
const SORTED: LayerRoleInfo = { id: "acme.game:ysort", names: ["ysort"], layerKinds: ["objects"], sorted: true };

/** A role that does not, for layers named "spawns". */
const FLAT: LayerRoleInfo = { id: "acme.game:spawns", names: ["spawns"], layerKinds: ["objects"], sorted: false };

describe("a described role", () => {
  test("is read with its id, names in lower case and depth", () => {
    assert.deepEqual(readLayerRole({ contributor: "acme.game", data: { name: "ysort", names: ["YSort"], layerKinds: ["objects"], figures: "sorted" } }), SORTED);
    assert.equal(readLayerRole({ contributor: "acme.game", data: { name: "spawns", names: [], layerKinds: ["objects"] } })?.sorted, false);
  });

  test("is left out when it has no name, and read without what is malformed in it", () => {
    for (const data of [null, undefined, 7, "ysort", [], {}, { name: "" }, { name: 4 }]) {
      assert.equal(readLayerRole({ contributor: "acme.game", data }), null);
    }
    assert.deepEqual(readLayerRole({ contributor: "a.b", data: { name: "x", names: [1, "Y", null], layerKinds: "objects", figures: true } }), { id: "a.b:x", names: ["y"], layerKinds: [], sorted: false });
  });
});

describe("the layers figures are sorted in", () => {
  test("are found by name, however it is written, and by class", () => {
    assert.deepEqual(sortedLayersOf([layer("a", { name: " YSort " }), layer("b", { name: "Trees", className: "acme.game:ysort" }), layer("c")], [FLAT, SORTED]), ["a", "b"]);
  });

  test("take the class before the name", () => {
    assert.deepEqual(sortedLayersOf([layer("a", { name: "ysort", className: "acme.game:spawns" })], [FLAT, SORTED]), []);
    // A class that is no role's says nothing, so the name counts.
    assert.deepEqual(sortedLayersOf([layer("a", { name: "ysort", className: "Decoration" })], [FLAT, SORTED]), ["a"]);
  });

  test("are object layers only, those in groups at any depth included", () => {
    const layers = [
      layer("tiles", { kind: "tiles", name: "ysort" }),
      layer("group", { kind: "group", name: "ysort", layers: [layer("inner", { kind: "group", layers: [layer("deep", { name: "ysort" })] })] }),
    ];
    assert.deepEqual(sortedLayersOf(layers, [SORTED]), ["deep"]);
  });

  test("are none without roles", () => {
    assert.deepEqual(sortedLayersOf([layer("a", { name: "ysort" })], []), []);
  });
});
