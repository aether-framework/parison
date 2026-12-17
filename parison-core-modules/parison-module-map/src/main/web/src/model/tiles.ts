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
 * Which tile a gid names: its tileset, its local id, its class and properties, and how it is flipped.
 *
 * @packageDocumentation
 */

import { FLIP_DIAGONAL, FLIP_HORIZONTAL, FLIP_VERTICAL, GID_MASK } from "../render/layers/tiles.ts";
import { tilesetIndexOf } from "./head.ts";
import type { MapHeadJson, TileJson, TilesetJson, TilesetUseJson } from "./head.ts";
import { tilesetOfUse } from "./scene.ts";

/** A tile as a cell or a tile object names it. */
export interface TileRef {
  /** The gid without flip bits. */
  readonly gid: number;
  /** How the map uses its tileset. */
  readonly use: TilesetUseJson;
  /** The tileset, or `null` while it is not loaded or when its file is missing. */
  readonly tileset: TilesetJson | null;
  /** The tileset's name, or the file it was read from when it is not loaded. */
  readonly tilesetName: string;
  /** The local id in the tileset. */
  readonly localId: number;
  /** The tile's own data, when it carries any. */
  readonly tile: TileJson | undefined;
  /** Whether it is flipped across. */
  readonly flippedX: boolean;
  /** Whether it is flipped down. */
  readonly flippedY: boolean;
  /** Whether it is flipped along the diagonal. */
  readonly flippedDiagonally: boolean;
}

/**
 * Returns the name a tileset goes by: its own, or its file's name without the folder and extension while it is not
 * loaded.
 *
 * @param use - how the map uses it
 * @param tileset - the tileset, or `null`
 * @returns the name
 */
export function tilesetName(use: TilesetUseJson, tileset: TilesetJson | null): string {
  if (tileset !== null && tileset.name !== "") {
    return tileset.name;
  }
  const file = use.source.split("/").pop() ?? use.source;
  return file.replace(/\.[^.]+$/, "");
}

/**
 * Looks up the tile a gid names.
 *
 * @param head - the map's head
 * @param tilesets - the loaded tileset documents by id
 * @param value - the cell's or object's value, flip bits included
 * @returns the tile, or `null` for an empty cell or a gid no tileset holds
 */
export function tileOf(head: MapHeadJson, tilesets: ReadonlyMap<string, TilesetJson>, value: number): TileRef | null {
  const gid = (value & GID_MASK) >>> 0;
  if (gid === 0) {
    return null;
  }
  const index = tilesetIndexOf(head.tilesets, gid);
  const use = head.tilesets[index];
  if (use === undefined) {
    return null;
  }
  const tileset = tilesetOfUse(use.embedded, use.document === null ? undefined : tilesets.get(use.document));
  const localId = gid - use.firstGid;
  return {
    gid,
    use,
    tileset,
    tilesetName: tilesetName(use, tileset),
    localId,
    tile: tileset?.tiles.get(localId),
    flippedX: (value & FLIP_HORIZONTAL) !== 0,
    flippedY: (value & FLIP_VERTICAL) !== 0,
    flippedDiagonally: (value & FLIP_DIAGONAL) !== 0,
  };
}
