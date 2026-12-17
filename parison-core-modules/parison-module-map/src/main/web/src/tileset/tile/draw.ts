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
 * Drawing one tile of a tileset: its part of the sheet, or its own image in a collection.
 *
 * @packageDocumentation
 */

import type { FileRef, TilesetJson } from "../../model/head.ts";

/** Looks up a file's decoded image. */
export type ImageOf = (ref: FileRef | null) => CanvasImageSource | null;

/**
 * Returns a tile's size in pixels: its own image's in a collection, else the tileset's tile size.
 *
 * @param tileset - the tileset
 * @param id - the local id
 * @returns the size
 */
export function tileSize(tileset: TilesetJson, id: number): { readonly width: number; readonly height: number } {
  if (tileset.columns === 0) {
    const image = tileset.tiles.get(id)?.image;
    if (image !== null && image !== undefined && image.width > 0 && image.height > 0) {
      return { width: image.width, height: image.height };
    }
  }
  return { width: tileset.tileWidth, height: tileset.tileHeight };
}

/**
 * Draws a tile into a box, without smoothing.
 *
 * @param context - where to draw
 * @param tileset - the tileset
 * @param id - the local id
 * @param image - looks up decoded images
 * @param x - the box's left edge
 * @param y - the box's top edge
 * @param width - the box's width
 * @param height - the box's height
 * @returns `false` while the image is not loaded
 */
export function drawTile(context: CanvasRenderingContext2D, tileset: TilesetJson, id: number, image: ImageOf, x: number, y: number, width: number, height: number): boolean {
  context.imageSmoothingEnabled = false;
  if (tileset.columns > 0) {
    const sheet = image(tileset.image?.file ?? null);
    if (sheet === null) {
      return false;
    }
    const column = id % tileset.columns;
    const row = Math.floor(id / tileset.columns);
    context.drawImage(
      sheet,
      tileset.margin + column * (tileset.tileWidth + tileset.spacing),
      tileset.margin + row * (tileset.tileHeight + tileset.spacing),
      tileset.tileWidth,
      tileset.tileHeight,
      x,
      y,
      width,
      height,
    );
    return true;
  }
  const own = image(tileset.tiles.get(id)?.image?.file ?? null);
  if (own === null) {
    return false;
  }
  context.drawImage(own, x, y, width, height);
  return true;
}
