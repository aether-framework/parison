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
 * Tests of how much an object means as a place a person would pick.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { EMPTY_SCHEMA } from "../model/schema.ts";
import { mapObjectOf } from "../model/objects.ts";
import type { ObjectKindInfo } from "../view/inspector/kinds.ts";
import { familyOfPlace, rankOfPlace, rankOfWords, withoutPrefix, wordsLike } from "./placeRank.ts";

/**
 * Makes a contributed kind.
 *
 * @param name - the kind's name
 * @param tmxType - the class its objects carry
 * @param location - whether it is declared a location
 * @returns the kind
 */
function kind(name: string, tmxType: string, location: boolean): ObjectKindInfo {
  return {
    id: `acme.mod:${name}`,
    contributor: "acme.mod",
    name,
    displayName: { en: name },
    icon: "map-pin",
    shapes: ["point"],
    defaultShape: "point",
    tmxType,
    location,
    schema: EMPTY_SCHEMA,
  };
}

/**
 * Makes an object of a class with a name.
 *
 * @param type - the class, empty for none
 * @param name - the name, empty for none
 * @returns the object
 */
function object(type: string, name: string): ReturnType<typeof mapObjectOf> {
  return mapObjectOf("o1", { x: 0, y: 0, shape: "point", ...(type === "" ? {} : { type }), ...(name === "" ? {} : { name }) });
}

describe("the rank of a place", () => {
  test("a contributed kind decides by its declaration, whatever its words say", () => {
    const kinds = [kind("passage", "world_passage", true), kind("glow", "house_glow", false)];
    assert.equal(rankOfPlace(object("world_passage", "zone 4"), kinds), "place");
    assert.equal(rankOfPlace(object("house_glow", "Bakery"), kinds), "machinery");
  });

  test("a project class names a place by its words", () => {
    assert.equal(rankOfPlace(object("house", "h_12"), []), "place");
    assert.equal(rankOfPlace(object("BuildingEntrance", ""), []), "place");
    assert.equal(rankOfPlace(object("interior_door", ""), []), "place");
    assert.equal(rankOfPlace(object("haus", ""), []), "place");
  });

  test("a word of machinery wins over a word of a place", () => {
    assert.equal(rankOfPlace(object("critter_zone", "Critter zone disk frog 262 231 0"), []), "machinery");
    assert.equal(rankOfPlace(object("critter_home", ""), []), "machinery");
    assert.equal(rankOfPlace(object("house_light", ""), []), "machinery");
    assert.equal(rankOfPlace(object("CollisionBox", "door"), []), "machinery");
  });

  test("an object without a class is judged by its own name, numbers left out", () => {
    assert.equal(rankOfPlace(object("", "Bakery 2"), []), "place");
    assert.equal(rankOfPlace(object("", "trigger_17"), []), "machinery");
    assert.equal(rankOfPlace(object("", "Old Oak"), []), "other");
  });

  test("words that name neither are other, and no words at all are other", () => {
    assert.equal(rankOfWords(["quest", "giver"]), "other");
    assert.equal(rankOfWords([]), "other");
    assert.equal(rankOfPlace(object("", ""), []), "other");
  });

  test("an importer's building names are places, and their family is building", () => {
    for (const name of ["bld_inn", "bld_house_1", "bld_market_inn", "bld_alm_hut", "bldg-Bakery"]) {
      assert.equal(rankOfPlace(object("", name), []), "place", name);
      assert.equal(familyOfPlace(object("", name)), "building", name);
    }
    assert.equal(familyOfPlace(object("", "exit_inn")), "door");
    assert.equal(familyOfPlace(object("", "Market square")), "outdoor");
    assert.equal(familyOfPlace(object("door", "Bakery door")), null);
  });

  test("a plural names the same as its singular, and decoration of an imported map stays out", () => {
    assert.equal(rankOfPlace(object("", "Houses"), []), "place");
    assert.equal(rankOfPlace(object("", "Lights"), []), "machinery");
    assert.equal(rankOfPlace(object("", "rock_1959"), []), "machinery");
    assert.equal(rankOfPlace(object("bird_perch", ""), []), "machinery");
    assert.equal(rankOfPlace(object("frontier", "frontier"), []), "machinery");
    assert.equal(rankOfPlace(object("", "Old well"), []), "other");
  });

  test("the importer's prefix leaves the name, and nothing else does", () => {
    assert.equal(withoutPrefix("bld_inn"), "inn");
    assert.equal(withoutPrefix("BLDG-house 2"), "house 2");
    assert.equal(withoutPrefix("bld"), "bld");
    assert.equal(withoutPrefix("bld_"), "bld_");
    assert.equal(withoutPrefix("building_1"), "building_1");
    assert.equal(withoutPrefix("bold_inn"), "bold_inn");
  });

  test("a search word finds the same place in the other languages, and an unknown word finds nothing more", () => {
    assert.ok(wordsLike("Haus").includes("house"));
    assert.ok(wordsLike("house").includes("haus"));
    assert.ok(wordsLike("部屋").includes("room"));
    assert.deepEqual(wordsLike("oak"), []);
    assert.deepEqual(wordsLike(""), []);
  });

  test("German and Japanese words find the town spots an English map names", () => {
    assert.ok(wordsLike("Markt").includes("market"));
    assert.ok(wordsLike("markt").includes("marketplace"));
    assert.ok(wordsLike("Marktstand").includes("stall"));
    assert.ok(wordsLike("Brunnen").includes("well"));
    assert.ok(wordsLike("Brunnen").includes("fountain"));
    assert.ok(wordsLike("Schmiede").includes("smithy"));
    assert.ok(wordsLike("Bäckerei").includes("bakery"));
    assert.ok(wordsLike("Kirche").includes("church"));
    assert.ok(wordsLike("Schule").includes("school"));
    assert.ok(wordsLike("Taverne").includes("tavern"));
    assert.ok(wordsLike("Steg").includes("dock"));
    assert.ok(wordsLike("Brücke").includes("bridge"));
    assert.ok(wordsLike("Tor").includes("gate"));
    assert.ok(wordsLike("Laden").includes("shop"));
    assert.ok(wordsLike("Bauernhof").includes("farm"));
    assert.ok(wordsLike("井戸").includes("well"));
    assert.ok(wordsLike("市場").includes("market"));
  });

  test("a word with two meanings finds both, and no word is listed twice", () => {
    const stall = wordsLike("Stall");
    assert.ok(stall.includes("booth"));
    assert.ok(stall.includes("stable"));
    assert.equal(new Set(stall).size, stall.length);
  });

  test("market stalls are places; wells and fountains are neither places nor machinery, so a search still finds them", () => {
    assert.equal(rankOfPlace(object("", "market_stall"), []), "place");
    assert.equal(rankOfPlace(object("", "well_old"), []), "other");
    assert.equal(rankOfPlace(object("", "fountain_big"), []), "other");
    assert.equal(rankOfPlace(object("", "lamp_stall"), []), "machinery");
  });

  test("props and trees of an imported map are machinery, not places", () => {
    assert.equal(rankOfPlace(object("", "farm_objects_10_7"), []), "machinery");
    assert.equal(rankOfPlace(object("", "chest_huthaus"), []), "machinery");
    assert.equal(rankOfPlace(object("", "Chest stamp mill"), []), "machinery");
    assert.equal(rankOfPlace(object("", "beech_12"), []), "machinery");
    assert.equal(rankOfPlace(object("", "bld_huthaus"), []), "place");
  });
});
