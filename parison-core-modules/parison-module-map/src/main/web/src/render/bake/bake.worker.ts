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
 * The worker that bakes chunks off the main thread, into an `OffscreenCanvas`, and hands them back as transferred
 * `ImageBitmap`s. It runs the same baking code as the main thread.
 *
 * @packageDocumentation
 */

import { bakeChunk, chunkImageSize, scratchFrom } from "./bake.ts";
import { bakeLayersOf } from "./bakery.ts";
import type { FromWorker, ToWorker } from "./bakery.ts";
import type { Surface } from "../surface.ts";
import { TileAtlas } from "../layers/tiles.ts";

/** The worker's global scope, as far as it is used. */
interface WorkerScope {
  /** Receives the renderer's messages. */
  onmessage: ((event: MessageEvent<ToWorker>) => void) | null;
  /**
   * Answers the renderer.
   *
   * @param message - the answer
   * @param transfer - the objects whose ownership moves with it
   */
  postMessage(message: FromWorker, transfer: Transferable[]): void;
}

/** The worker's scope. */
const scope = self as unknown as WorkerScope;

/**
 * Makes an offscreen surface.
 *
 * @param width - the width
 * @param height - the height
 * @returns the surface
 * @throws Error when the browser refuses a context
 */
function surface(width: number, height: number): Surface {
  const canvas = new OffscreenCanvas(Math.max(1, width), Math.max(1, height));
  const context = canvas.getContext("2d");
  if (context === null) {
    throw new Error("The worker got no 2D context");
  }
  return { canvas, context };
}

/** The scratch surfaces of layers with an opacity or a tint. */
const scratch = scratchFrom(surface);

/** The current atlas, or `null` before the first. */
let atlas: TileAtlas | null = null;

/** The bitmaps of the current atlas, which the worker owns and closes when the next arrives. */
let bitmaps: ImageBitmap[] = [];

scope.onmessage = (event: MessageEvent<ToWorker>): void => {
  const message = event.data;
  if (message.type === "atlas") {
    for (const bitmap of bitmaps) {
      bitmap.close();
    }
    bitmaps = [];
    for (const tileset of message.tilesets) {
      if (tileset.image !== null) {
        bitmaps.push(tileset.image);
      }
      for (const tile of tileset.tiles.values()) {
        if (tile.image !== undefined && tile.image !== null) {
          bitmaps.push(tile.image);
        }
      }
    }
    atlas = new TileAtlas(message.tilesets, message.tileWidth, message.tileHeight, message.version, message.defaultAlignment);
    return;
  }
  try {
    if (atlas === null || atlas.version !== message.version) {
      throw new Error(`The worker has no atlas of version ${message.version}`);
    }
    const start = performance.now();
    const size = chunkImageSize(message.level);
    const target = surface(size.width, size.height);
    bakeChunk(target, scratch, atlas, {
      shape: message.shape,
      imageX: message.imageX,
      imageY: message.imageY,
      level: message.level,
      skipAnimated: message.skipAnimated,
      layers: bakeLayersOf(message.layers),
    });
    const bitmap = (target.canvas as OffscreenCanvas).transferToImageBitmap();
    scope.postMessage({ type: "baked", id: message.id, bitmap, millis: performance.now() - start }, [bitmap]);
  } catch (error) {
    scope.postMessage({ type: "failed", id: message.id, message: error instanceof Error ? error.message : String(error) }, []);
  }
};
