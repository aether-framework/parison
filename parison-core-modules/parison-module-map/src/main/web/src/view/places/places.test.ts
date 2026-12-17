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
 * Tests of the places a search finds, brought up to date with what the view has loaded.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { ObjectSearchHit } from "@parison/module-sdk";

import type { WorldRect } from "../../render/geometry.ts";
import { mapObjectOf } from "../../model/objects.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { checkPlace, mergePlaces, placeMatches } from "./places.ts";
import type { LoadedPlaces } from "./places.ts";

/**
 * Makes a server entry.
 *
 * @param id - the object's id
 * @param name - its name
 * @param x - its x
 * @param y - its y
 * @param layer - its layer
 * @returns the entry
 */
function hit(id: string, name: string, x: number, y: number, layer = "places"): ObjectSearchHit {
  return { layer, id, name, type: null, displayName: null, x, y };
}

/**
 * Makes a loaded object.
 *
 * @param id - its id
 * @param name - its name
 * @param x - its x
 * @param y - its y
 * @returns the object
 */
function loaded(id: string, name: string, x: number, y: number): MapObjectInfo {
  return mapObjectOf(id, { name, x, y, shape: "point" });
}

/**
 * Makes a view with one shown layer.
 *
 * @param objects - the loaded objects of the layer `places`
 * @param area - the area surely loaded
 * @returns the view
 */
function viewOf(objects: readonly MapObjectInfo[], area: WorldRect | null): LoadedPlaces {
  const map = new Map(objects.map((object) => [object.id, object]));
  return { shown: new Set(["places"]), objects: (layer) => (layer === "places" ? map : new Map()), loaded: () => area };
}

const AREA = { x: 0, y: 0, width: 1024, height: 1024 };

describe("found places", () => {
  test("show a loaded object as the view has it: moved, renamed away, or deleted", () => {
    const hits = [hit("1", "tower", 10, 10), hit("2", "old_tower", 20, 20), hit("3", "tower_gate", 30, 30), hit("4", "far_tower", 5000, 5000)];
    const view = viewOf([loaded("1", "tower", 700, 700), loaded("2", "barn", 20, 20)], AREA);
    const places = mergePlaces(hits, "tower", view);
    assert.deepEqual(
      places.map((place) => [place.object.id, place.object.x]),
      [
        ["1", 700],
        ["4", 5000],
      ],
    );
  });

  test("add a loaded object renamed to match before it was saved", () => {
    const places = mergePlaces([], "boss door", viewOf([loaded("9", "boss_door", 1, 1)], AREA));
    assert.deepEqual(
      places.map((place) => place.object.id),
      ["9"],
    );
  });

  test("leave out hidden layers, the server searching them all", () => {
    assert.equal(mergePlaces([hit("1", "tower", 10, 10, "hidden")], "tower", viewOf([], null)).length, 0);
  });

  test("match umlauts and Japanese as the server folds them", () => {
    assert.ok(placeMatches(loaded("1", "Große_Straße", 0, 0), "GROSSE STRASSE"));
    assert.ok(placeMatches(loaded("3", "Mühle", 0, 0), "MÜH"));
    assert.ok(placeMatches(loaded("2", "東の塔", 0, 0), "塔"));
  });

  test("are checked again when chosen: here, gone, or not yet known", () => {
    const place = { layer: "places", object: loaded("4", "far_tower", 5000, 5000) };
    assert.equal(checkPlace(place, viewOf([place.object], AREA), false), "here");
    assert.equal(checkPlace(place, viewOf([], { x: 4800, y: 4800, width: 400, height: 400 }), false), "gone");
    assert.equal(checkPlace(place, viewOf([], { x: 4800, y: 4800, width: 400, height: 400 }), true), "unsure");
    assert.equal(checkPlace(place, viewOf([], AREA), false), "unsure");
  });
});
