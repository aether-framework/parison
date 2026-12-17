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
 * Test support: reads the grid and the first tile layer of a TMX file of the module's corpus, enough to draw it. The
 * module's real reader lives on the server; this one serves the renderer's tests only.
 *
 * @packageDocumentation
 */

import { readFileSync } from "node:fs";
import { gunzipSync, inflateSync } from "node:zlib";

import type { GridShape, Orientation, RenderOrder } from "./orientation.ts";

/** What the tests need of a TMX file. */
export interface CorpusMap {
  /** The grid. */
  readonly shape: GridShape;
  /** The first tile layer's cells by `x,y`. */
  readonly cells: ReadonlyMap<string, number>;
  /** The first tileset's tile size and offset, when it is embedded; the map's cell size otherwise. */
  readonly tileset: { readonly tileWidth: number; readonly tileHeight: number; readonly offsetX: number; readonly offsetY: number };
}

/**
 * Returns an attribute of an element's start tag.
 *
 * @param tag - the start tag
 * @param name - the attribute
 * @returns its value, or `undefined`
 */
function attribute(tag: string, name: string): string | undefined {
  return new RegExp(`\\s${name}="([^"]*)"`).exec(tag)?.[1];
}

/**
 * Decodes the gids of a `<data>` or `<chunk>` body.
 *
 * @param body - the body
 * @param encoding - the encoding, or `undefined` for XML tiles
 * @param compression - the compression, or `undefined`
 * @returns the gids, row by row
 */
function decode(body: string, encoding: string | undefined, compression: string | undefined): number[] {
  if (encoding === "csv") {
    return body.split(",").map((value) => value.trim()).filter((value) => value !== "").map((value) => Number(value) >>> 0);
  }
  if (encoding === "base64") {
    let bytes = Buffer.from(body.trim(), "base64");
    if (compression === "zlib") {
      bytes = inflateSync(bytes);
    } else if (compression === "gzip") {
      bytes = gunzipSync(bytes);
    }
    const gids: number[] = [];
    for (let offset = 0; offset + 4 <= bytes.length; offset += 4) {
      gids.push(bytes.readUInt32LE(offset));
    }
    return gids;
  }
  return [...body.matchAll(/<tile(\s[^>]*)?\/>/g)].map((match) => Number(attribute(match[0], "gid") ?? "0") >>> 0);
}

/**
 * Reads a corpus map.
 *
 * @param path - the TMX file
 * @returns the map
 */
export function readCorpusMap(path: string): CorpusMap {
  const text = readFileSync(path, "utf8");
  const mapTag = /<map\s[^>]*>/.exec(text)?.[0] ?? "";
  const number = (tag: string, name: string, fallback = 0): number => Number(attribute(tag, name) ?? fallback);
  const shape: GridShape = {
    width: number(mapTag, "width"),
    height: number(mapTag, "height"),
    tileWidth: number(mapTag, "tilewidth"),
    tileHeight: number(mapTag, "tileheight"),
    orientation: (attribute(mapTag, "orientation") ?? "orthogonal") as Orientation,
    renderOrder: (attribute(mapTag, "renderorder") ?? "right-down") as RenderOrder,
    staggerAxis: (attribute(mapTag, "staggeraxis") ?? "y") as "x" | "y",
    staggerIndex: (attribute(mapTag, "staggerindex") ?? "odd") as "odd" | "even",
    hexSideLength: number(mapTag, "hexsidelength"),
    infinite: attribute(mapTag, "infinite") === "1",
  };
  const tilesetTag = /<tileset\s[^>]*>/.exec(text)?.[0] ?? "";
  const embedded = attribute(tilesetTag, "tilewidth") !== undefined;
  const offsetTag = embedded ? /<tileoffset\s[^>]*>/.exec(text)?.[0] ?? "" : "";
  const tileset = {
    tileWidth: embedded ? number(tilesetTag, "tilewidth") : shape.tileWidth,
    tileHeight: embedded ? number(tilesetTag, "tileheight") : shape.tileHeight,
    offsetX: number(offsetTag, "x"),
    offsetY: number(offsetTag, "y"),
  };
  const layer = /<layer\s[^>]*>([\s\S]*?)<\/layer>/.exec(text);
  const cells = new Map<string, number>();
  const layerTag = layer?.[0] ?? "";
  const dataTag = /<data[^>]*>/.exec(layerTag)?.[0] ?? "";
  const encoding = attribute(dataTag, "encoding");
  const compression = attribute(dataTag, "compression");
  const chunks = [...layerTag.matchAll(/<chunk\s[^>]*>([\s\S]*?)<\/chunk>/g)];
  const put = (gids: readonly number[], x0: number, y0: number, width: number): void => {
    gids.forEach((gid, index) => {
      if (gid !== 0) {
        cells.set(`${x0 + (index % width)},${y0 + Math.floor(index / width)}`, gid);
      }
    });
  };
  if (chunks.length > 0) {
    for (const chunk of chunks) {
      const tag = /<chunk\s[^>]*>/.exec(chunk[0])?.[0] ?? "";
      put(decode(chunk[1] ?? "", encoding, compression), number(tag, "x"), number(tag, "y"), number(tag, "width"));
    }
  } else {
    const body = /<data[^>]*>([\s\S]*?)<\/data>/.exec(layerTag)?.[1] ?? "";
    put(decode(body, encoding, compression), 0, 0, shape.width);
  }
  return { shape, cells, tileset };
}
