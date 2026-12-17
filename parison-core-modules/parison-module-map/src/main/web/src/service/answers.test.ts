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
 * Tests of the answers of the browser's `core.map/maps@1` over a context that holds maps in parts: summaries, cells,
 * regions with their objects on orthogonal and isometric maps, the bounds, and reads the server cuts short.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { encodeGridChunk, GRID_CHUNK_CELLS } from "@parison/module-sdk";
import type { DocumentTypeRef, PartsRead, PartsReadRequest, ServiceContext, ServiceDocument } from "@parison/module-sdk";

import { cellOf, mapObjectOf, mapOf, mapsOf, regionOf } from "./answers.ts";
import { MAX_REGION_CELLS } from "./maps.ts";

/** A map as the stub server holds it. */
interface StoredMap {
  /** The document's name. */
  readonly name: string;
  /** The head as stored. */
  readonly head: unknown;
  /** The parts by key. */
  readonly parts: Readonly<Record<string, unknown>>;
}

/**
 * Encodes a chunk of 32 by 32 cells as the server stores it.
 *
 * @param cells - the values by index (`y * 32 + x`)
 * @returns the stored chunk
 */
function chunk(cells: Readonly<Record<number, number>>): { readonly cells: string } {
  const values = new Uint32Array(GRID_CHUNK_CELLS);
  for (const [index, value] of Object.entries(cells)) {
    values[Number(index)] = value;
  }
  return { cells: encodeGridChunk(values) ?? "" };
}

/**
 * Makes a context over stored maps that records its reads of parts.
 *
 * @param maps - the maps the person sees, by id
 * @param perRead - the most parts one read returns; the rest are listed as omitted
 * @returns the context and its reads
 */
function contextOf(maps: Readonly<Record<string, StoredMap>>, perRead = Infinity): { readonly context: ServiceContext; readonly reads: PartsReadRequest[] } {
  const reads: PartsReadRequest[] = [];
  const context: ServiceContext = {
    projectId: "p1",
    moduleId: "core.map",
    documents: async <T>(type: DocumentTypeRef<T>): Promise<readonly ServiceDocument<T>[]> =>
      type.module !== "core.map" || type.name !== "map"
        ? []
        : Object.entries(maps)
            .map(([id, map]) => ({ id, name: map.name, content: { head: map.head, parts: {} } as T }))
            .sort((left, right) => (left.name < right.name ? -1 : left.name > right.name ? 1 : 0)),
    subscribe: () => () => undefined,
    // The answers about maps read no files.
    assets: { bitmap: () => ({ state: "missing" }), sound: () => ({ state: "missing" }), subscribe: () => () => undefined },
    parts: async (type: DocumentTypeRef<unknown>, documentId: string, request: PartsReadRequest): Promise<PartsRead | null> => {
      reads.push(request);
      const map = maps[documentId];
      if (map === undefined || type.name !== "map") {
        return null;
      }
      const present = request.keys.filter((key) => Object.hasOwn(map.parts, key));
      const chosen = present.slice(0, perRead);
      return {
        summary: {
          id: documentId, module: "core.map", type: "map", name: map.name, version: 3, dataVersion: 1, updatedAt: "2026-12-01T00:00:00Z",
          updatedBy: null, progress: [], work: [], folder: null, location: "",
        } as unknown as PartsRead["summary"],
        dataVersion: 1,
        head: request.head ? { content: map.head, revision: 1 } : null,
        parts: chosen.map((key) => ({ key, content: map.parts[key], revision: 1, hash: "h" })),
        absent: request.keys.filter((key) => !Object.hasOwn(map.parts, key)),
        omitted: present.slice(perRead),
      };
    },
  };
  return { context, reads };
}

/** An orthogonal map of 40 by 40 cells of 16 pixels: a group of tiles, a data layer, a place layer and an image. */
const MEADOW: StoredMap = {
  name: "Meadow",
  head: {
    orientation: "orthogonal",
    width: 40,
    height: 40,
    tileWidth: 16,
    tileHeight: 16,
    layers: [
      { id: "terrain", kind: "GROUP", name: "Terrain", layers: [{ id: "ground", kind: "TILES", name: "Ground" }] },
      { id: "walk", kind: "DATA", name: "Walkable" },
      { id: "places", kind: "OBJECTS", name: "Places" },
      { id: "sky", kind: "IMAGE", name: "Sky" },
    ],
  },
  parts: {
    "tiles/ground/0,0": chunk({ [2 * 32 + 2]: 3, [31 * 32 + 31]: 9 }),
    "tiles/ground/1,0": chunk({ [0]: 7, [2 * 32]: 7 }),
    "data/walk/0,0": chunk({ [2 * 32 + 2]: 1 }),
    "objects/places/0,0": {
      d2: { x: 40, y: 40, order: "00001", name: "Well", properties: [{ name: "depth", type: "int", value: "3" }] },
      d1: { x: 33, y: 33, order: "00000", name: "Door", type: "door", width: 16, height: 16 },
      far: { x: 300, y: 300, order: "00002", name: "Tower" },
    },
  },
};

/** An isometric map of 10 by 10 cells of 64 by 32 pixels with one object layer. */
const ISLE: StoredMap = {
  name: "Isle",
  head: {
    orientation: "isometric",
    width: 10,
    height: 10,
    tileWidth: 64,
    tileHeight: 32,
    layers: [{ id: "spots", kind: "OBJECTS", name: "Spots" }],
  },
  parts: {
    // Tiled measures isometric objects along the axes, 32 per cell: (97, 64) lies on column 3, row 2.
    "objects/spots/0,0": { s1: { x: 97, y: 64, order: "a", name: "Spring" }, s2: { x: 10, y: 10, order: "b", name: "Shore" } },
  },
};

describe("maps and map", () => {
  test("summarize each map the person sees from its head, groups before their layers", async () => {
    const { context } = contextOf({ m2: MEADOW, m1: ISLE });
    const maps = await mapsOf(context);
    assert.deepEqual(maps.map((map) => map.name), ["Isle", "Meadow"]);
    assert.deepEqual(maps[1], {
      id: "m2",
      name: "Meadow",
      orientation: "orthogonal",
      width: 40,
      height: 40,
      tileWidth: 16,
      tileHeight: 16,
      infinite: false,
      layers: [
        { id: "terrain", name: "Terrain", kind: "group" },
        { id: "ground", name: "Ground", kind: "tiles" },
        { id: "walk", name: "Walkable", kind: "data" },
        { id: "places", name: "Places", kind: "objects" },
        { id: "sky", name: "Sky", kind: "image" },
      ],
      properties: {},
    });
  });

  test("reads one map's head without a part, and answers null for a map the person cannot read", async () => {
    const { context, reads } = contextOf({ m1: ISLE });
    assert.equal((await mapOf(context, "m1"))?.orientation, "isometric");
    assert.equal(await mapOf(context, "gone"), null);
    assert.deepEqual(reads[0], { keys: [], head: true });
  });
});

describe("cell", () => {
  test("reads a cell of a tile layer in a group and of a data layer from the one chunk that holds it", async () => {
    const { context, reads } = contextOf({ m: MEADOW });
    assert.equal(await cellOf(context, "m", "ground", 2, 2), 3);
    assert.equal(await cellOf(context, "m", "ground", 32, 0), 7);
    assert.equal(await cellOf(context, "m", "walk", 2, 2), 1);
    assert.equal(await cellOf(context, "m", "ground", 5, 5), 0);
    assert.equal(await cellOf(context, "m", "ground", -1, -1), 0);
    assert.deepEqual(reads[1], { keys: ["tiles/ground/1,0", "data/ground/1,0"], head: true });
    assert.equal(reads.length, 5);
  });

  test("answers null for a layer without cells, an unknown layer or map, and a coordinate that is no 32-bit integer", async () => {
    const { context, reads } = contextOf({ m: MEADOW });
    for (const layer of ["terrain", "places", "sky", "nothing"]) {
      assert.equal(await cellOf(context, "m", layer, 0, 0), null, layer);
    }
    assert.equal(await cellOf(context, "gone", "ground", 0, 0), null);
    const before = reads.length;
    assert.equal(await cellOf(context, "m", "ground", 0.5, 0), null);
    assert.equal(await cellOf(context, "m", "ground", 0, 2 ** 31), null);
    assert.equal(await cellOf(context, "m", "no/layer", 0, 0), null);
    assert.equal(reads.length, before, "nothing is read for a question that cannot be asked");
  });
});

describe("region", () => {
  test("answers the cells of every tile and data layer and the objects whose cell lies in the area, in the layer's order", async () => {
    const { context } = contextOf({ m: MEADOW });
    const region = await regionOf(context, "m", { x: 2, y: 2, width: 31, height: 2 });
    assert.ok(region !== null);
    assert.deepEqual(region.layers.map((cells) => [cells.layer, cells.kind]), [["ground", "tiles"], ["walk", "data"]]);
    const ground = region.layers[0];
    assert.ok(ground !== undefined);
    assert.equal(ground.values.length, 62);
    assert.equal(ground.values[0], 3);
    assert.equal(ground.values[30], 7, "the cell 32,2 comes from the next chunk");
    assert.equal(ground.values[31], 0);
    assert.deepEqual(region.objects.map((placed) => [placed.id, placed.cell.x, placed.cell.y]), [["d1", 2, 2], ["d2", 2, 2]]);
    assert.deepEqual(region.objects[1]?.object.properties, [
      { name: "depth", type: "int", propertyType: null, value: "3", members: [], items: [], file: null, document: null },
    ]);
    assert.equal(region.objects[0]?.object.type, "door");
    assert.equal(region.objects[0]?.object.shape, "rectangle");
  });

  test("places objects of an isometric map by the cell along the grid's axes", async () => {
    const { context } = contextOf({ i: ISLE });
    const region = await regionOf(context, "i", { x: 3, y: 2, width: 1, height: 1 });
    assert.deepEqual(region?.objects.map((placed) => [placed.id, placed.cell.x, placed.cell.y]), [["s1", 3, 2]]);
    const shore = await regionOf(context, "i", { x: 0, y: 0, width: 1, height: 1 });
    assert.deepEqual(shore?.objects.map((placed) => placed.object.name), ["Shore"]);
  });

  test("places objects of a staggered map by the cell whose outline holds them", async () => {
    const town: StoredMap = {
      name: "Town",
      head: { orientation: "staggered", staggerAxis: "y", staggerIndex: "odd", width: 8, height: 8, tileWidth: 32, tileHeight: 16, layers: [{ id: "spots", kind: "OBJECTS", name: "Spots" }] },
      // Row 1 is shifted right by half a cell: the center of cell 1,1 lies at 64,16.
      parts: { "objects/spots/0,0": { inn: { x: 64, y: 16, order: "a", name: "Inn" }, gate: { x: 16, y: 8, order: "b", name: "Gate" } } },
    };
    const { context } = contextOf({ t: town });
    const region = await regionOf(context, "t", { x: 1, y: 1, width: 1, height: 1 });
    assert.deepEqual(region?.objects.map((placed) => [placed.id, placed.cell.x, placed.cell.y]), [["inn", 1, 1]]);
  });

  test("asks again for the parts a read left out", async () => {
    const { context, reads } = contextOf({ m: MEADOW }, 1);
    const region = await regionOf(context, "m", { x: 0, y: 0, width: 40, height: 40 });
    assert.equal(region?.layers[0]?.values[0 * 40 + 32], 7);
    assert.equal(region?.layers[1]?.values[2 * 40 + 2], 1);
    assert.deepEqual(region?.objects.map((placed) => placed.id), ["d1", "d2", "far"]);
    assert.ok(reads.length > 2, "the omitted parts were read in further requests");
  });

  test("reads a large area in requests of at most 2,048 keys", async () => {
    const { context, reads } = contextOf({ m: MEADOW });
    const region = await regionOf(context, "m", { x: 0, y: 0, width: 1024, height: 1024 });
    assert.equal(region?.layers[0]?.values.length, MAX_REGION_CELLS);
    assert.ok(reads.slice(1).every((read) => read.keys.length <= 2048));
    assert.equal(reads.slice(1).reduce((sum, read) => sum + read.keys.length, 0), 2 * 32 * 32 + 32 * 32);
  });

  test("answers null for an area that is too large, no rectangle of whole cells, or touches too many parts, and for a hidden map", async () => {
    const { context } = contextOf({ m: MEADOW });
    assert.equal(await regionOf(context, "m", { x: 0, y: 0, width: 1025, height: 1024 }), null);
    assert.equal(await regionOf(context, "m", { x: 0, y: 0, width: 0, height: 4 }), null);
    assert.equal(await regionOf(context, "m", { x: 0.5, y: 0, width: 2, height: 2 }), null);
    assert.equal(await regionOf(context, "m", { x: 2 ** 31 - 2, y: 0, width: 4, height: 1 }), null);
    assert.equal(await regionOf(context, "m", { x: 0, y: 0, width: 1, height: MAX_REGION_CELLS }), null);
    assert.equal(await regionOf(context, "gone", { x: 0, y: 0, width: 1, height: 1 }), null);
  });
});

describe("objects", () => {
  test("fill in Tiled's defaults and read points, text and references in properties", () => {
    const object = mapObjectOf({
      x: 1,
      y: 2,
      shape: "polygon",
      points: [0, 0, 4, 0, 4, 4],
      text: { text: "Hi", bold: true, kerning: false },
      properties: [{ name: "art", type: "file", file: { asset: "f1", revision: 2 } }, { name: "quest", type: "object", document: { document: "q1" } }],
    });
    assert.deepEqual(object.points, [{ x: 0, y: 0 }, { x: 4, y: 0 }, { x: 4, y: 4 }]);
    assert.equal(object.visible, true);
    assert.equal(object.opacity, 1);
    assert.equal(object.template, null);
    assert.equal(object.text?.bold, true);
    assert.equal(object.text?.kerning, false);
    assert.equal(object.text?.wrap, false);
    assert.deepEqual(object.properties.map((property) => [property.file, property.document]), [[{ asset: "f1", revision: 2 }, null], [null, "q1"]]);
  });
});
