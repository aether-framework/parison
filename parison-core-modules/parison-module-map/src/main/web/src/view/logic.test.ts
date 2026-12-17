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
 * Tests of the map view's logic without a browser: saved views and their bounds, the regions layers load, the layer
 * tree with folded groups and solo, and names for people.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { readHead } from "../model/head.ts";
import { displayNameOf, humanize, mapObjectOf } from "../model/objects.ts";
import { NO_SETTINGS } from "../model/scene.ts";
import { jsonBytes, MAX_MAPS, MAX_VIEWS_BYTES, MAX_VIEWS_PER_MAP, readNamedViews, withViews } from "../preferences.ts";
import type { NamedView } from "../preferences.ts";
import { MapGeometry } from "../render/orientation.ts";
import type { Camera } from "../render/geometry.ts";
import type { RenderMap } from "../render/layers/layers.ts";
import { soloSettings, technicalLayer, treeRows } from "./layers/layerTree.ts";
import { chunkPositions, MAX_BUCKET_SIDE, regionKey, WHOLE_MAP_CHUNKS, wholeLayers } from "./canvas/regions.ts";
import type { MapStage } from "./canvas/stage.ts";

/**
 * Makes a saved view.
 *
 * @param name - its name
 * @returns the view
 */
function view(name: string): NamedView {
  return { name, x: 10, y: 20, zoom: 1, variants: {} };
}

describe("saved views", () => {
  test("are read leniently, dropping what is malformed and bounding what is too much", () => {
    assert.equal(readNamedViews(null), undefined);
    assert.equal(readNamedViews([]), undefined);
    const read = readNamedViews({
      a: [view("one"), { name: 3 }, { name: "far", x: 1e12, y: 0, zoom: 1 }, { name: "nan", x: Number.NaN, y: 0, zoom: 1 }, { name: "deep", x: 0, y: 0, zoom: 900 }],
      empty: [],
      b: "no list",
      c: [{ name: "x".repeat(200), x: 0, y: 0, zoom: 0.5, variants: { season: "winter", odd: 4, ["k".repeat(100)]: "v" } }],
    });
    assert.deepEqual(Object.keys(read ?? {}), ["a", "c"]);
    assert.deepEqual(read?.a?.map((entry) => entry.name), ["one", "deep"]);
    assert.equal(read?.a?.[1]?.zoom, 16);
    assert.equal(read?.c?.[0]?.name.length, 60);
    assert.deepEqual(read?.c?.[0]?.variants, { season: "winter" });
    const many = Object.fromEntries(Array.from({ length: MAX_MAPS + 5 }, (_, index) => [`m${String(index)}`, [view("v")]]));
    assert.equal(Object.keys(readNamedViews(many) ?? {}).length, MAX_MAPS);
    const crowded = readNamedViews({ a: Array.from({ length: MAX_VIEWS_PER_MAP + 3 }, (_, index) => view(String(index))) });
    assert.equal(crowded?.a?.length, MAX_VIEWS_PER_MAP);
  });

  test("a change moves its map last, keeps maps it cannot see, and keeps the whole under its size in UTF-8", () => {
    const all = { hidden: [view("old")], kept: [view("kept")], here: [view("a")] };
    const next = withViews(all, "here", [view("a"), view("b")]);
    assert.deepEqual(Object.keys(next), ["hidden", "kept", "here"]);
    assert.deepEqual(withViews(next, "here", []), { hidden: [view("old")], kept: [view("kept")] });
    // Japanese names take three bytes a character: counted in UTF-16 units they would pass and the server refuse them.
    const japanese: Record<string, NamedView[]> = {};
    for (let map = 0; map < 12; map++) {
      japanese[`m${String(map)}`] = Array.from({ length: MAX_VIEWS_PER_MAP }, () => view("村の広場".repeat(15)));
    }
    const kept = withViews(japanese, "mine", [view("村")]);
    assert.ok(jsonBytes(kept) <= MAX_VIEWS_BYTES, `${String(jsonBytes(kept))} bytes`);
    assert.ok(JSON.stringify(japanese).length < 16_384 && jsonBytes(japanese) > 16_384);
    const big: Record<string, NamedView[]> = {};
    for (let map = 0; map < 30; map++) {
      big[`map-${String(map).padStart(30, "0")}`] = Array.from({ length: MAX_VIEWS_PER_MAP }, (_, index) => ({ ...view("n".repeat(60)), x: index }));
    }
    const bounded = withViews(big, "latest", [view("mine")]);
    assert.ok(jsonBytes(bounded) <= MAX_VIEWS_BYTES);
    assert.deepEqual(Object.keys(bounded).at(-1), "latest");
  });
});

/**
 * Makes a stand-in of the stage that answers what `regionKey` asks.
 *
 * @param map - the map's grid
 * @param camera - the camera
 * @returns the stage
 */
function stageOf(map: Pick<RenderMap, "width" | "height" | "tileWidth" | "tileHeight" | "infinite">, camera: Camera): MapStage {
  const shape: RenderMap = { ...map, parallaxOriginX: 0, parallaxOriginY: 0, backgroundColor: null, layers: [] };
  return { camera, mapGeometry: new MapGeometry(shape), viewSize: { width: 1000, height: 600 }, mapShape: shape } as unknown as MapStage;
}

describe("regions to load", () => {
  const placement = { offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };

  test("a layer chosen to load whole loads its cells whole, whatever the view", () => {
    const stage = stageOf({ width: 720, height: 480, tileWidth: 16, tileHeight: 16 }, { x: 0, y: 0, zoom: 2 });
    assert.equal(regionKey(stage, placement, "cells", 1, true), "0,0,736,480");
    assert.equal(regionKey(stage, placement, "cells", 1, false), "-32,-32,96,96");
  });

  test("the whole-map budget is shared by every shown layer, the topmost first", () => {
    const master = { width: 720, height: 480 };
    const six = Array.from({ length: 6 }, (_, index) => ({ id: `l${String(index)}`, subdivision: 1 }));
    assert.equal(wholeLayers(master, six).size, 6);
    const thirty = Array.from({ length: 30 }, (_, index) => ({ id: `l${String(index)}`, subdivision: 1 }));
    const chosen = wholeLayers(master, thirty);
    assert.equal(chosen.size, Math.floor(WHOLE_MAP_CHUNKS / chunkPositions(master, 1)));
    assert.ok(chosen.has("l0") && !chosen.has("l29"));
    assert.equal(wholeLayers({ width: 10, height: 10, infinite: true }, six).size, 0);
  });

  test("a larger map loads what the view shows, and objects only near the middle when zoomed far out", () => {
    const side = 4096;
    const far = stageOf({ width: side, height: side, tileWidth: 16, tileHeight: 16 }, { x: 0, y: 0, zoom: 1 / 32 });
    const [, , width, height] = regionKey(far, placement, "objects", 1).split(",").map(Number);
    assert.equal(width, MAX_BUCKET_SIDE * 512);
    assert.equal(height, MAX_BUCKET_SIDE * 512);
    const near = stageOf({ width: side, height: side, tileWidth: 16, tileHeight: 16 }, { x: 0, y: 0, zoom: 1 });
    assert.equal(regionKey(near, placement, "cells", 1), "-32,-32,128,128");
  });
});

describe("the layer tree", () => {
  const head = readHead({
    layers: [
      { id: "ground", kind: "TILES", name: "Ground" },
      { id: "town", kind: "GROUP", name: "Town", layers: [{ id: "houses", kind: "TILES", name: "Houses" }, { id: "doors", kind: "OBJECTS", name: "Doors" }] },
      { id: "walk", kind: "DATA", name: "Walk" },
    ],
  });

  test("lists the topmost first, and leaves out what a folded group holds", () => {
    assert.ok(head !== null);
    assert.deepEqual(treeRows(head.layers, new Set()).map((row) => [row.layer.id, row.depth, row.parent]), [
      ["walk", 0, null],
      ["town", 0, null],
      ["doors", 1, "town"],
      ["houses", 1, "town"],
      ["ground", 0, null],
    ]);
    assert.deepEqual(treeRows(head.layers, new Set(["town"])).map((row) => row.layer.id), ["walk", "town", "ground"]);
    assert.deepEqual(treeRows(head.layers, new Set()).filter((row) => technicalLayer(row.layer)).map((row) => row.layer.id), ["walk", "doors"]);
  });

  test("solo shows the layer with its groups and what it holds, and hides the rest", () => {
    assert.ok(head !== null);
    const houses = soloSettings(head.layers, "houses", NO_SETTINGS);
    assert.deepEqual([...houses.visible].sort(), [["doors", false], ["ground", false], ["walk", false]]);
    const town = soloSettings(head.layers, "town", NO_SETTINGS);
    assert.deepEqual([...town.visible].sort(), [["ground", false], ["walk", false]]);
  });
});

describe("names for people", () => {
  test("machine names become words, and a display property wins", () => {
    assert.equal(humanize("chimney_market_inn"), "Chimney market inn");
    assert.equal(humanize("npcSpot-north"), "Npc Spot north");
    assert.equal(humanize("__"), "__");
    const plain = mapObjectOf("a", { x: 0, y: 0, name: "fire_camp" });
    assert.equal(displayNameOf(plain), "Fire camp");
    const titled = mapObjectOf("b", { x: 0, y: 0, name: "poi_7", properties: [{ name: "title", value: "Old mill" }] });
    assert.equal(displayNameOf(titled), "Old mill");
    assert.equal(displayNameOf(mapObjectOf("c", { x: 0, y: 0 })), null);
  });
});
