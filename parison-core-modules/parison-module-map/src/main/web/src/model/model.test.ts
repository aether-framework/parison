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
 * Tests of reading the server's map, tileset and world records, and of building the renderer's scene from them.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import type { CellSource, RenderObject } from "../render/layers/layers.ts";
import type { DrawableImage } from "../render/surface.ts";
import { readHead, readTileset, readWorld, tilesetIndexOf, walkLayers } from "./head.ts";
import type { FileRef } from "./head.ts";
import { cssColor, mapObjectOf, mapObjectsOf } from "./objects.ts";
import { atlasTilesetsOf, imageFilesOf, imageFilesOfTileset, renderMapOf } from "./scene.ts";
import type { LayerContent } from "./scene.ts";
import { tileOf, tilesetName } from "./tiles.ts";

/**
 * Reads a golden fixture of the module's Java tests: the records exactly as the server stores them.
 *
 * @param name - the file name
 * @returns the parsed JSON
 */
function golden(name: string): Record<string, unknown> {
  return JSON.parse(readFileSync(new URL(`../../../../test/resources/golden/${name}`, import.meta.url), "utf8")) as Record<string, unknown>;
}

/** A content source with no cells, no objects and images named by their file. */
const EMPTY_CONTENT: LayerContent = {
  cells: (): CellSource => ({ chunk: () => null, subscribeChunks: () => () => undefined }),
  objects: (): ReadonlyMap<string, RenderObject> => new Map(),
  image: (ref: FileRef | null): DrawableImage | null => (ref === null ? null : ({ width: 1, height: 1, name: ref.asset } as unknown as DrawableImage)),
};

describe("reading the head", () => {
  const head = readHead(golden("map-v1.json").head);

  test("fills every default the server leaves out and keeps what it wrote", () => {
    assert.ok(head !== null);
    assert.equal(head.orientation, "isometric");
    assert.equal(head.renderOrder, "right-down");
    assert.equal(head.width, 4);
    assert.equal(head.tileWidth, 32);
    assert.equal(head.staggerAxis, null);
    assert.equal(head.backgroundColor, null);
    assert.equal(head.tilesets.length, 1);
    assert.equal(head.tilesets[0]?.embedded?.name, "dungeon");
    assert.equal(head.tilesets[0]?.embedded?.image?.file?.asset, "019a0000-0000-7000-8000-000000000020");
    assert.equal(head.tilesets[0]?.embedded?.tiles.get(0)?.animation.length, 2);
    assert.deepEqual(head.tilesets[0]?.embedded?.tileOffset, { x: 0, y: 8 });
  });

  test("reads the layer tree with its kinds, groups and defaults", () => {
    assert.ok(head !== null);
    const layers = walkLayers(head.layers);
    assert.deepEqual(
      layers.map((entry) => [entry.layer.name, entry.layer.kind, entry.depth]),
      [
        ["Ground", "group", 0],
        ["Floor", "tiles", 1],
        ["Sky", "image", 1],
        ["Things", "objects", 0],
        ["Empty", "objects", 0],
      ],
    );
    const group = layers[0]?.layer;
    assert.equal(group?.locked, true);
    assert.equal(group?.opacity, 0.8);
    assert.equal(group?.tintColor, "#ffc0c0c0");
    assert.equal(layers[1]?.layer.mode, "multiply");
    assert.equal(layers[1]?.parent, group?.id);
    assert.equal(layers[3]?.layer.drawOrder, "index");
    assert.equal(layers[4]?.layer.drawOrder, "topdown");
    assert.equal(layers[4]?.layer.visible, true);
  });

  test("reads nested properties with their types", () => {
    assert.ok(head !== null);
    const spawn = head.properties.find((property) => property.name === "spawn");
    assert.equal(spawn?.type, "class");
    assert.equal(spawn?.members[1]?.members[0]?.value, "1.5");
    assert.equal(head.properties.find((property) => property.name === "mood")?.type, "string");
    assert.equal(head.properties.find((property) => property.name === "loot")?.items.length, 3);
  });

  test("refuses what is no head, and tolerates members it does not know", () => {
    assert.equal(readHead(null), null);
    assert.equal(readHead([1, 2]), null);
    const tolerant = readHead({ width: 2, height: 3, layers: [{ id: "a", kind: "SOMETHING_NEW" }, { kind: "TILES" }, { id: "b", kind: "DATA" }], later: true });
    assert.ok(tolerant !== null);
    assert.equal(tolerant.layers.length, 1);
    assert.equal(tolerant.layers[0]?.kind, "data");
    assert.deepEqual(tolerant.layers[0]?.spec, { bits: 1, subdivision: 1, legend: [] });
    assert.equal(tolerant.tileWidth, 16);
  });
});

describe("tilesets and worlds", () => {
  test("a tileset document reads with its collection tiles", () => {
    const tileset = readTileset(golden("tileset-v1.json"));
    assert.equal(tileset.columns, 0);
    assert.equal(tileset.tiles.get(0)?.rect?.width, 32);
    assert.equal(tileset.tiles.get(3)?.properties[0]?.value, "2.50");
    assert.equal(tileset.tileRenderSize, "grid");
    assert.deepEqual(
      imageFilesOfTileset(tileset).map((ref) => ref.asset),
      ["019a0000-0000-7000-8000-000000000022", "b9646549-fcab-3710-838c-f6244588b7ea"],
    );
  });

  test("a world reads its maps with their documents and places", () => {
    const world = readWorld(golden("world-v1.json"));
    assert.deepEqual(world.maps, [
      { fileName: "isometric.tmx", document: "019a0000-0000-7000-8000-000000000011", x: -256, y: 128.5, width: 0, height: 0 },
    ]);
  });
});

describe("tiles by gid", () => {
  test("resolve as Tiled does: the tileset with the largest first gid at or below", () => {
    const head = readHead({
      tilesets: [
        { firstGid: 1, source: "../ground.tsx", tileset: { document: "g" }, tileCount: 4 },
        { firstGid: 5, source: "trees.tsx", tileCount: 0 },
      ],
    });
    assert.ok(head !== null);
    assert.equal(tilesetIndexOf(head.tilesets, 4), 0);
    assert.equal(tilesetIndexOf(head.tilesets, 9), 1);
    const ground = readTileset({ name: "Ground", tileWidth: 16, tileHeight: 16, tileCount: 4, columns: 2, tiles: [{ id: 3, type: "Grass" }] });
    const tile = tileOf(head, new Map([["g", ground]]), (0x80000000 | 4) >>> 0);
    assert.equal(tile?.localId, 3);
    assert.equal(tile?.tile?.type, "Grass");
    assert.equal(tile?.flippedX, true);
    assert.equal(tile?.tilesetName, "Ground");
    assert.equal(tileOf(head, new Map(), 6)?.tilesetName, "trees");
    assert.equal(tileOf(head, new Map(), 0), null);
    assert.equal(tilesetName(head.tilesets[0] ?? (null as never), null), "ground");
  });
});

describe("the scene", () => {
  const head = readHead(golden("map-v1.json").head);

  test("flattens groups as Tiled does and lays the view's settings over the map's", () => {
    assert.ok(head !== null);
    const map = renderMapOf(head, EMPTY_CONTENT);
    assert.equal(map.orientation, "isometric");
    assert.deepEqual(
      map.layers.map((layer) => [layer.kind, layer.opacity, layer.offsetX, layer.parallaxX]),
      [
        ["tiles", 0.8, 4, 0.5],
        ["image", 0.8, -12, 0.5],
        ["objects", 1, 0, 1],
        ["objects", 1, 0, 1],
      ],
    );
    const floor = head.layers[0]?.layers[0];
    assert.ok(floor !== undefined);
    const hidden = renderMapOf(head, EMPTY_CONTENT, { visible: new Map([[floor.id, false]]), opacity: new Map([[head.layers[0]?.id ?? "", 0.5]]) });
    assert.equal(hidden.layers[0]?.visible, false);
    assert.equal(hidden.layers[1]?.opacity, 0.5);
    const things = map.layers[2];
    assert.equal(things?.kind === "objects" ? things.color : undefined, "#0000ffff");
  });

  test("builds the tilesets, standing in for those not loaded yet", () => {
    const stub = readHead({ tileWidth: 16, tileHeight: 16, tilesets: [{ firstGid: 1, source: "a.tsx", tileset: { document: "a" }, tileCount: 9 }] });
    assert.ok(stub !== null);
    const [waiting] = atlasTilesetsOf(stub, new Map(), EMPTY_CONTENT);
    assert.equal(waiting?.tileCount, 9);
    assert.equal(waiting?.image.base, null);
    assert.ok(head !== null);
    const [dungeon] = atlasTilesetsOf(head, new Map(), EMPTY_CONTENT);
    assert.equal(dungeon?.columns, 2);
    assert.equal(dungeon?.spacing, 1);
    assert.equal(dungeon?.objectAlignment, "bottom");
    assert.equal((dungeon?.image.base as unknown as { name: string }).name, "019a0000-0000-7000-8000-000000000020");
    assert.equal(dungeon?.tiles.get(0)?.animation?.length, 2);
  });

  test("lists every image file once", () => {
    assert.ok(head !== null);
    assert.deepEqual(
      imageFilesOf(head, new Map()).map((ref) => ref.asset),
      ["019a0000-0000-7000-8000-000000000020", "019a0000-0000-7000-8000-000000000021"],
    );
  });
});

describe("objects", () => {
  const bucket = golden("map-v1.json").parts as Record<string, Record<string, object>>;
  const objects = bucket["objects/01a230f9-7634-7d96-9f86-a4d9553803da/0,0"] ?? {};

  test("turn into what the renderer draws, with every default filled in", () => {
    const door = mapObjectOf("door", objects["01a230f9-7634-7203-8430-110d199cbaad"] ?? {});
    assert.equal(door.shape, "rectangle");
    assert.equal(door.name, "door");
    assert.equal(door.type, "Door");
    assert.equal(door.rotation, 45);
    assert.equal(door.visible, true);
    const polygon = mapObjectOf("p", objects["01a230f9-7634-7a3e-ba0a-441bbb93fae4"] ?? {});
    assert.deepEqual(polygon.points, [{ x: 0, y: 0 }, { x: 32, y: 0 }, { x: 32, y: 32 }]);
    const tile = mapObjectOf("t", objects["01a230f9-7635-7524-8c97-9b497c7e3958"] ?? {});
    assert.equal(tile.gid, 3221225474);
    assert.equal(tile.visible, false);
    const sign = mapObjectOf("s", objects["01a230f9-7635-7c89-ab59-36d0e8e614ce"] ?? {});
    assert.equal(sign.text?.color, "#102030ff");
    assert.equal(sign.text?.hAlign, "center");
  });

  test("keep their identity while the stored value is the same", () => {
    const first = mapObjectsOf(new Map(Object.entries(objects)));
    const second = mapObjectsOf(new Map(Object.entries(objects)));
    for (const [id, object] of first) {
      assert.equal(second.get(id), object);
    }
  });

  test("colors as Tiled writes them become CSS", () => {
    assert.equal(cssColor("#80ff0000"), "#ff000080");
    assert.equal(cssColor("#a0b0c0"), "#a0b0c0");
    assert.equal(cssColor("red"), "red");
  });
});
