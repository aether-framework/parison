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
 * How figures read and draw pixels in the browser, and the composed sheets every view of the page shares.
 *
 * @packageDocumentation
 */

import type { PaintImage } from "@parison-api/core.map";

import { argbOf, bytesOf } from "../appearance/studio/model/preview.ts";

import { SpriteCache } from "./model/sprites.ts";
import type { SpriteIo } from "./model/sprites.ts";

/** The composed sheets of every figure on the page, on maps and in other modules' views. */
export const SPRITES = new SpriteCache();

/** The pixels read so far, by bitmap; a bitmap is read once and dropped with it. */
const READ = new WeakMap<ImageBitmap, { readonly words: Uint32Array; readonly width: number }>();

/** Reads and draws pixels through canvases. */
export const CANVAS: SpriteIo<ImageBitmap> = {
  pixels: (bitmap) => {
    const known = READ.get(bitmap);
    if (known !== undefined) return known;
    if (bitmap.width === 0 || bitmap.height === 0) return undefined;
    const canvas = document.createElement("canvas");
    canvas.width = bitmap.width;
    canvas.height = bitmap.height;
    const context = canvas.getContext("2d", { willReadFrequently: true });
    if (context === null) return undefined;
    context.drawImage(bitmap, 0, 0);
    const read = { words: argbOf(context.getImageData(0, 0, bitmap.width, bitmap.height).data), width: bitmap.width };
    READ.set(bitmap, read);
    return read;
  },
  render: (words, width, height): PaintImage => {
    if (typeof ImageData === "undefined" || width === 0 || height === 0) return null;
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext("2d");
    if (context === null) return null;
    context.putImageData(new ImageData(bytesOf(words), width, height), 0, 0);
    return canvas;
  },
};
