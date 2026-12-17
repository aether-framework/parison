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
 * Tests of the icons classes give point objects.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { EMPTY_SCHEMA } from "../../model/schema.ts";
import { mapObjectOf } from "../../model/objects.ts";
import { hitsObject } from "../../render/layers/objects.ts";
import { TileAtlas } from "../../render/layers/tiles.ts";
import { classIconOf, classWords, DEFAULT_CLASS_ICON, markPoints } from "./classIcons.ts";
import type { ObjectKindInfo } from "./kinds.ts";
import { isMapIconName } from "../layers/mapIcons.ts";

/** A kind another module contributes for the class `npc_spot`. */
const SPOT: ObjectKindInfo = {
  id: "acme.npc:spot",
  contributor: "acme.npc",
  name: "spot",
  displayName: { en: "NPC spot" },
  icon: "castle",
  shapes: ["point"],
  defaultShape: "point",
  tmxType: "npc_spot",
  location: true,
  schema: EMPTY_SCHEMA,
};

describe("class icons", () => {
  test("Starely's classes read as what they are, from the words of their names", () => {
    assert.equal(classIconOf([], "npc_spot"), "user");
    assert.equal(classIconOf([], "bird_perch"), "tree-pine");
    assert.equal(classIconOf([], "forage_spot"), "sprout");
    assert.equal(classIconOf([], "fire"), "flame");
    assert.equal(classIconOf([], "LampPost"), "lamp");
    assert.equal(classIconOf([], "poi"), "flag");
    assert.equal(classIconOf([], "Doors"), "door-open");
  });

  test("a contributed kind decides for its class, and a name of nothing known shows a pin", () => {
    assert.equal(classIconOf([SPOT], "npc_spot"), "castle");
    assert.equal(classIconOf([{ ...SPOT, icon: "no-such-icon" }], "npc_spot"), DEFAULT_CLASS_ICON);
    assert.equal(classIconOf([], "thing"), DEFAULT_CLASS_ICON);
  });

  test("an object without a class keeps its plain mark", () => {
    assert.equal(classIconOf([], ""), null);
    assert.equal(classIconOf([], "  "), null);
    assert.equal(classIconOf([], undefined), null);
  });

  test("words split at separators and case changes, and plurals fold to known singulars", () => {
    assert.deepEqual(classWords("quest-giverNPC.v2"), ["quest", "giver", "npc", "v2"]);
    assert.deepEqual(classWords("Trees"), ["tree"]);
    assert.deepEqual(classWords("glass"), ["glass"]);
  });

  test("every icon a word names is one the map can draw", () => {
    for (const name of ["npc", "door", "lamp", "fire", "tree", "forage", "chest", "coin", "sign", "trigger", "sound", "water"]) {
      const icon = classIconOf([], name);
      assert.ok(icon !== null && isMapIconName(icon), name);
    }
  });

  test("points with a marked class are handed on marked, and still hit where they are", () => {
    const objects = new Map([
      ["a", mapObjectOf("a", { x: 10, y: 10, shape: "point", type: "npc_spot" })],
      ["b", mapObjectOf("b", { x: 20, y: 20, shape: "point" })],
      ["c", mapObjectOf("c", { x: 30, y: 30, width: 8, height: 8, type: "npc_spot" })],
    ]);
    const marked = markPoints(objects, (className) => classIconOf([], className) !== null);
    assert.equal(marked.get("a")?.marked, true);
    assert.equal(marked.get("b")?.marked, undefined);
    assert.equal(marked.get("c")?.marked, undefined);
    const point = marked.get("a");
    assert.ok(point !== undefined && hitsObject(point, { x: 12, y: 10 }, new TileAtlas([], 16, 16), 1));
    assert.equal(markPoints(objects, undefined), objects);
    assert.equal(markPoints(objects, () => false), objects);
  });
});
