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
 * Drawing surfaces: the 2D contexts the renderer draws into and the offscreen canvases it keeps chunks on.
 *
 * @remarks
 * The renderer never creates a canvas itself; it asks a {@link SurfaceFactory}. In the browser that is
 * {@link browserSurfaces}, which prefers `OffscreenCanvas`; tests hand in a factory of recording fakes, so the same
 * drawing code runs under Node without a canvas implementation.
 *
 * @packageDocumentation
 */

/** A 2D context of an on-screen or offscreen canvas. */
export type Context2D = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;

/** An image the renderer can draw: a canvas, an offscreen canvas or a decoded bitmap. */
export type DrawableImage = CanvasImageSource;

/** An offscreen canvas and its context. */
export interface Surface {
  /** The canvas, drawn with `drawImage`. */
  readonly canvas: DrawableImage & { width: number; height: number };
  /** Its 2D context. */
  readonly context: Context2D;
}

/** Makes surfaces. */
export interface SurfaceFactory {
  /**
   * Makes a surface, transparent and with an identity transform.
   *
   * @param width - the width in pixels, at least 1
   * @param height - the height in pixels, at least 1
   * @returns the surface
   */
  create(width: number, height: number): Surface;
}

/**
 * Returns the factory of the browser: `OffscreenCanvas` where the browser has it, an unattached `<canvas>` otherwise.
 *
 * @returns the factory
 * @throws Error when neither exists, as under Node
 */
export function browserSurfaces(): SurfaceFactory {
  if (typeof OffscreenCanvas !== "undefined") {
    return {
      create(width: number, height: number): Surface {
        const canvas = new OffscreenCanvas(Math.max(1, width), Math.max(1, height));
        return { canvas, context: requireContext(canvas.getContext("2d")) };
      },
    };
  }
  if (typeof document !== "undefined") {
    return {
      create(width: number, height: number): Surface {
        const canvas = document.createElement("canvas");
        canvas.width = Math.max(1, width);
        canvas.height = Math.max(1, height);
        return { canvas, context: requireContext(canvas.getContext("2d")) };
      },
    };
  }
  throw new Error("This environment has no canvas; pass a SurfaceFactory to the renderer");
}

/**
 * Returns a context, or throws when the browser refused one.
 *
 * @param context - the context `getContext` returned
 * @returns the context
 * @throws Error when it is `null`, which a browser does when it is out of canvas memory
 */
function requireContext(context: Context2D | null): Context2D {
  if (context === null) {
    throw new Error("The browser refused a 2D context, which happens when it runs out of canvas memory");
  }
  return context;
}

/**
 * Returns the width and height of a drawable image in pixels.
 *
 * @param image - the image
 * @returns its size; 0 by 0 for an image whose size cannot be read
 */
export function imageSize(image: DrawableImage): { readonly width: number; readonly height: number } {
  const sized = image as { width?: unknown; height?: unknown; naturalWidth?: unknown; naturalHeight?: unknown };
  const width = typeof sized.naturalWidth === "number" && sized.naturalWidth > 0 ? sized.naturalWidth : sized.width;
  const height = typeof sized.naturalHeight === "number" && sized.naturalHeight > 0 ? sized.naturalHeight : sized.height;
  return {
    width: typeof width === "number" ? width : 0,
    height: typeof height === "number" ? height : 0,
  };
}
