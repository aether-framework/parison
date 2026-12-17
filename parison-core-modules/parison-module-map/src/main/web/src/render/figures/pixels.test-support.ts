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
 * A small 2D canvas that really paints, for tests that compare pictures under Node, which has no canvas. It knows what
 * the renderer draws a map with: images under any transform, rectangles, clips, opacity and a few composite operations.
 * Anything else throws, so a picture is never compared without a part of it.
 *
 * @remarks
 * A pixel takes the color of the source pixel its middle lands on; nothing is smoothed and no edge is blended. The
 * middle is moved by a hair to the right and down, in every canvas, so that a middle that lands on an edge always
 * belongs to what begins there, whatever the transform. Colors are kept unrounded.
 *
 * @packageDocumentation
 */

import { apply, IDENTITY, multiply } from "../fake.test-support.ts";
import type { Matrix } from "../fake.test-support.ts";
import type { Context2D, DrawableImage, Surface, SurfaceFactory } from "../surface.ts";

/** A color with its opacity, each channel from 0 to 1 and not multiplied with the opacity. */
export type Color = readonly [number, number, number, number];

/** No color at all. */
export const CLEAR: Color = [0, 0, 0, 0];

/** How far a pixel's middle is moved, so that a middle on an edge belongs to what begins there. */
export const HAIR = 1e-5;

/** A picture that is a function of its pixels. */
export interface Picture {
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
  /**
   * Returns a pixel.
   *
   * @param x - the column
   * @param y - the row
   * @returns the color
   */
  readonly at: (x: number, y: number) => Color;
}

/**
 * Makes a picture the renderer can draw.
 *
 * @param width - the width
 * @param height - the height
 * @param at - returns the color of a pixel
 * @returns the picture and the same object typed as an image
 */
export function picture(width: number, height: number, at: (x: number, y: number) => Color): Picture & DrawableImage {
  return { width, height, at } as unknown as Picture & DrawableImage;
}

/**
 * Lays a color over another as a canvas does.
 *
 * @param below - the color below
 * @param color - the color laid over it
 * @param alpha - an opacity the color is drawn with
 * @param operation - the composite operation
 * @returns the color seen
 * @throws Error for an operation this canvas does not know
 */
export function blend(below: Color, color: Color, alpha = 1, operation = "source-over"): Color {
  const a = color[3] * alpha;
  const b = below[3];
  // How much of the color and of what lies below is seen, as the specification of canvas compositing names them.
  let seen: number;
  let left: number;
  switch (operation) {
    case "source-over":
    case "multiply":
      [seen, left] = [1, 1 - a];
      break;
    case "source-atop":
      [seen, left] = [b, 1 - a];
      break;
    case "source-in":
      [seen, left] = [b, 0];
      break;
    case "source-out":
      [seen, left] = [1 - b, 0];
      break;
    case "destination-over":
      [seen, left] = [1 - b, 1];
      break;
    case "destination-in":
      [seen, left] = [0, a];
      break;
    case "destination-out":
      [seen, left] = [0, 1 - a];
      break;
    case "copy":
      [seen, left] = [1, 0];
      break;
    default:
      throw new Error(`The pixel canvas does not know the operation "${operation}"`);
  }
  const alphaOut = a * seen + b * left;
  if (alphaOut <= 0) {
    return CLEAR;
  }
  const channel = (index: 0 | 1 | 2): number => {
    const mixed = operation === "multiply" ? (1 - b) * color[index] + b * color[index] * below[index] : color[index];
    return (mixed * a * seen + below[index] * b * left) / alphaOut;
  };
  return [channel(0), channel(1), channel(2), alphaOut];
}

/** A rectangle in device pixels or in the space it was drawn in. */
interface Box {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** What `save` keeps. */
interface PixelState {
  /** The transform. */
  transform: Matrix;
  /** The opacity. */
  alpha: number;
  /** The composite operation. */
  operation: string;
  /** The fill color as CSS. */
  fill: string;
  /** The clips, each the union of its rectangles in device pixels. */
  clips: readonly (readonly Box[])[];
}

/** What was painted on a set of canvases. */
export interface Tally {
  /** The images drawn. */
  images: number;
  /** Whether pixels are painted; without, drawing is only counted. */
  readonly paints: boolean;
}

/** The edges around no pixel at all. */
const NOTHING: readonly [number, number, number, number] = [Infinity, Infinity, -Infinity, -Infinity];

/** The operations with which a clear pixel changes nothing. */
const ADDS: readonly string[] = ["source-over", "source-atop", "multiply", "destination-over"];

/** A canvas of the {@link PixelContext}; a new size clears it. */
export class PixelCanvas {
  /** The colors, four numbers per pixel, not multiplied with the opacity. */
  pixels: Float32Array;
  /** The edges around every pixel painted since the canvas was last wholly clear: left, top, right, bottom. */
  used: [number, number, number, number] = [...NOTHING];
  /** The width. */
  private across: number;
  /** The height. */
  private down: number;

  /**
   * Makes a clear canvas.
   *
   * @param width - the width
   * @param height - the height
   */
  constructor(width: number, height: number) {
    this.across = width;
    this.down = height;
    this.pixels = new Float32Array(width * height * 4);
  }

  /**
   * Returns the width.
   *
   * @returns the width
   */
  get width(): number {
    return this.across;
  }

  /**
   * Sets the width and clears the canvas.
   *
   * @param value - the width
   */
  set width(value: number) {
    this.across = value;
    this.pixels = new Float32Array(this.across * this.down * 4);
    this.used = [...NOTHING];
  }

  /**
   * Returns the height.
   *
   * @returns the height
   */
  get height(): number {
    return this.down;
  }

  /**
   * Sets the height and clears the canvas.
   *
   * @param value - the height
   */
  set height(value: number) {
    this.down = value;
    this.pixels = new Float32Array(this.across * this.down * 4);
    this.used = [...NOTHING];
  }

  /** Makes every pixel clear. */
  clear(): void {
    if (this.used[0] === Infinity) {
      return;
    }
    this.pixels = new Float32Array(this.across * this.down * 4);
    this.used = [...NOTHING];
  }

  /**
   * Returns a pixel.
   *
   * @param x - the column
   * @param y - the row
   * @returns the color; clear outside the canvas
   */
  at(x: number, y: number): Color {
    if (x < 0 || y < 0 || x >= this.across || y >= this.down) {
      return CLEAR;
    }
    const index = (y * this.across + x) * 4;
    const p = this.pixels;
    return [p[index] ?? 0, p[index + 1] ?? 0, p[index + 2] ?? 0, p[index + 3] ?? 0];
  }
}

/** A 2D context that paints into a {@link PixelCanvas}. */
export class PixelContext {
  /** The canvas. */
  readonly canvas: PixelCanvas;
  /** Counts what is drawn. */
  private readonly tally: Tally;
  /** The state. */
  private state: PixelState = { transform: IDENTITY, alpha: 1, operation: "source-over", fill: "#000000", clips: [] };
  /** The saved states. */
  private readonly saved: PixelState[] = [];
  /** The rectangles of the current path, in device pixels. */
  private path: Box[] = [];
  /** Whether images are smoothed, which this canvas never does. */
  imageSmoothingEnabled = true;

  /**
   * Makes a context and its canvas.
   *
   * @param width - the width
   * @param height - the height
   * @param tally - counts what is drawn
   */
  constructor(width: number, height: number, tally: Tally = { images: 0, paints: true }) {
    this.canvas = new PixelCanvas(width, height);
    this.tally = tally;
  }

  /**
   * Returns the opacity.
   *
   * @returns the opacity
   */
  get globalAlpha(): number {
    return this.state.alpha;
  }

  /**
   * Sets the opacity.
   *
   * @param value - the opacity
   */
  set globalAlpha(value: number) {
    this.state.alpha = value;
  }

  /**
   * Returns the composite operation.
   *
   * @returns the operation
   */
  get globalCompositeOperation(): string {
    return this.state.operation;
  }

  /**
   * Sets the composite operation.
   *
   * @param value - the operation
   */
  set globalCompositeOperation(value: string) {
    this.state.operation = value;
  }

  /**
   * Returns the fill color.
   *
   * @returns the color as CSS
   */
  get fillStyle(): string {
    return this.state.fill;
  }

  /**
   * Sets the fill color.
   *
   * @param value - the color as CSS
   */
  set fillStyle(value: string) {
    this.state.fill = value;
  }

  /** Saves the state. */
  save(): void {
    this.saved.push({ ...this.state });
  }

  /** Restores the state saved last. */
  restore(): void {
    this.state = this.saved.pop() ?? this.state;
  }

  /**
   * Sets the transform.
   *
   * @param matrix - the six numbers of the matrix
   */
  setTransform(...matrix: [number, number, number, number, number, number]): void {
    this.state.transform = matrix;
  }

  /** Sets the transform to the identity. */
  resetTransform(): void {
    this.state.transform = IDENTITY;
  }

  /**
   * Multiplies the transform.
   *
   * @param matrix - the six numbers of the matrix
   */
  transform(...matrix: [number, number, number, number, number, number]): void {
    this.state.transform = multiply(this.state.transform, matrix);
  }

  /**
   * Moves what is drawn next.
   *
   * @param x - across
   * @param y - down
   */
  translate(x: number, y: number): void {
    this.transform(1, 0, 0, 1, x, y);
  }

  /**
   * Scales what is drawn next.
   *
   * @param x - across
   * @param y - down
   */
  scale(x: number, y: number): void {
    this.transform(x, 0, 0, y, 0, 0);
  }

  /**
   * Turns what is drawn next.
   *
   * @param angle - the angle in radians
   */
  rotate(angle: number): void {
    this.transform(Math.cos(angle), Math.sin(angle), -Math.sin(angle), Math.cos(angle), 0, 0);
  }

  /** Starts a path. */
  beginPath(): void {
    this.path = [];
  }

  /**
   * Adds a rectangle to the path.
   *
   * @param x - the left edge
   * @param y - the top edge
   * @param width - the width
   * @param height - the height
   * @throws Error under a transform that turns, which this canvas cannot clip with
   */
  rect(x: number, y: number, width: number, height: number): void {
    if (this.state.transform[1] !== 0 || this.state.transform[2] !== 0) {
      throw new Error("The pixel canvas does not clip with a turned rectangle");
    }
    this.path.push(this.boundsOf(x, y, width, height));
  }

  /** Cuts what is drawn next to the rectangles of the path. */
  clip(): void {
    this.state.clips = [...this.state.clips, this.path];
  }

  /**
   * Clears a rectangle.
   *
   * @param x - the left edge
   * @param y - the top edge
   * @param width - the width
   * @param height - the height
   */
  clearRect(x: number, y: number, width: number, height: number): void {
    const bounds = this.boundsOf(x, y, width, height);
    const { used } = this.canvas;
    const [, b, c] = this.state.transform;
    if (this.state.clips.length === 0 && b === 0 && c === 0 && bounds.x <= used[0] && bounds.y <= used[1] && bounds.x + bounds.width >= used[2] && bounds.y + bounds.height >= used[3]) {
      this.canvas.clear();
      return;
    }
    // Only what was painted needs clearing.
    this.cover(x, y, width, height, (index) => this.canvas.pixels.fill(0, index, index + 4), used);
  }

  /**
   * Fills a rectangle.
   *
   * @param x - the left edge
   * @param y - the top edge
   * @param width - the width
   * @param height - the height
   */
  fillRect(x: number, y: number, width: number, height: number): void {
    const color = parseColor(this.state.fill);
    this.cover(x, y, width, height, (index) => this.paint(index, color));
  }

  /**
   * Draws an image or a part of it.
   *
   * @param image - a {@link Picture} or a {@link PixelCanvas}
   * @param numbers - the place, the place and size, or the part and the place and size, as a canvas takes them
   * @throws Error for an image without pixels, as a browser does for one that was closed
   */
  drawImage(image: Picture | PixelCanvas, ...numbers: number[]): void {
    if (image.width <= 0 || image.height <= 0 || typeof image.at !== "function") {
      throw new Error("The pixel canvas draws only pictures and canvases of its own that have pixels");
    }
    this.tally.images++;
    const whole = [0, 0, image.width, image.height];
    let [sx = 0, sy = 0, sw = 0, sh = 0, x = 0, y = 0, width = 0, height = 0] =
      numbers.length === 8 ? numbers : numbers.length === 4 ? [...whole, ...numbers] : [...whole, ...numbers, image.width, image.height];
    // A canvas drawn onto itself is drawn as it was before.
    const source = image === this.canvas ? copyOf(this.canvas) : image;
    if (image instanceof PixelCanvas && ADDS.includes(this.state.operation)) {
      // Mostly clear canvases are drawn all the time: the clear margin is left out, which only saves time.
      const [left, top, right, bottom] = image.used;
      const part = [Math.max(sx, left), Math.max(sy, top), Math.min(sx + sw, right), Math.min(sy + sh, bottom)] as const;
      if (part[0] >= part[2] || part[1] >= part[3]) {
        return;
      }
      const [across, down] = [width / sw, height / sh];
      [x, y, width, height] = [x + (part[0] - sx) * across, y + (part[1] - sy) * down, (part[2] - part[0]) * across, (part[3] - part[1]) * down];
      [sx, sy, sw, sh] = [part[0], part[1], part[2] - part[0], part[3] - part[1]];
    }
    this.cover(x, y, width, height, (index, u, v) => {
      this.paint(index, source.at(Math.floor(sx + u * sw), Math.floor(sy + v * sh)));
    });
  }

  /**
   * Returns the bounds of a rectangle in device pixels.
   *
   * @param x - the left edge
   * @param y - the top edge
   * @param width - the width
   * @param height - the height
   * @returns the bounds
   */
  private boundsOf(x: number, y: number, width: number, height: number): Box {
    const corners = [[x, y], [x + width, y], [x, y + height], [x + width, y + height]].map(([cx = 0, cy = 0]) => apply(this.state.transform, cx, cy));
    const left = Math.min(...corners.map((corner) => corner.x));
    const top = Math.min(...corners.map((corner) => corner.y));
    return { x: left, y: top, width: Math.max(...corners.map((corner) => corner.x)) - left, height: Math.max(...corners.map((corner) => corner.y)) - top };
  }

  /**
   * Visits the pixels whose middle lies in a rectangle and in every clip.
   *
   * @param x - the left edge
   * @param y - the top edge
   * @param width - the width
   * @param height - the height
   * @param visit - called with where the pixel's numbers begin and where in the rectangle it lies, as fractions
   * @param within - the edges around the pixels that matter: left, top, right, bottom
   */
  private cover(x: number, y: number, width: number, height: number, visit: (index: number, u: number, v: number) => void, within: readonly number[] = [0, 0, Infinity, Infinity]): void {
    const [first = 0, highest = 0, last = 0, lowest = 0] = within;
    const [a, b, c, d, e, f] = this.state.transform;
    const determinant = a * d - b * c;
    if (!this.tally.paints || determinant === 0 || width === 0 || height === 0) {
      return;
    }
    const bounds = this.boundsOf(x, y, width, height);
    const right = Math.min(this.canvas.width, last, Math.ceil(bounds.x + bounds.width));
    const bottom = Math.min(this.canvas.height, lowest, Math.ceil(bounds.y + bounds.height));
    for (let py = Math.max(0, highest, Math.floor(bounds.y) - 1); py < bottom; py++) {
      for (let px = Math.max(0, first, Math.floor(bounds.x) - 1); px < right; px++) {
        const dx = px + 0.5 + HAIR - e;
        const dy = py + 0.5 + HAIR - f;
        const u = ((d * dx - c * dy) / determinant - x) / width;
        const v = ((a * dy - b * dx) / determinant - y) / height;
        if (u >= 0 && u < 1 && v >= 0 && v < 1 && this.state.clips.every((boxes) => boxes.some((box) => inBox(box, px + 0.5 + HAIR, py + 0.5 + HAIR)))) {
          visit((py * this.canvas.width + px) * 4, u, v);
        }
      }
    }
  }

  /**
   * Paints one pixel with the state's opacity and operation.
   *
   * @param index - where the pixel's numbers begin
   * @param color - the color
   */
  private paint(index: number, color: Color): void {
    const p = this.canvas.pixels;
    if (color[3] === 0 && ADDS.includes(this.state.operation)) {
      return;
    }
    const { used, width } = this.canvas;
    const x = (index / 4) % width;
    const y = Math.floor(index / 4 / width);
    used[0] = Math.min(used[0], x);
    used[1] = Math.min(used[1], y);
    used[2] = Math.max(used[2], x + 1);
    used[3] = Math.max(used[3], y + 1);
    p.set(blend([p[index] ?? 0, p[index + 1] ?? 0, p[index + 2] ?? 0, p[index + 3] ?? 0], color, this.state.alpha, this.state.operation), index);
  }
}

/**
 * Returns whether a point lies in a rectangle.
 *
 * @param box - the rectangle
 * @param x - the point across
 * @param y - the point down
 * @returns `true` when it does
 */
function inBox(box: Box, x: number, y: number): boolean {
  return x >= box.x && x < box.x + box.width && y >= box.y && y < box.y + box.height;
}

/**
 * Copies a canvas.
 *
 * @param canvas - the canvas
 * @returns a canvas with the same pixels
 */
function copyOf(canvas: PixelCanvas): PixelCanvas {
  const copy = new PixelCanvas(canvas.width, canvas.height);
  copy.pixels.set(canvas.pixels);
  copy.used = [...canvas.used];
  return copy;
}

/**
 * Reads the colors the renderer fills with.
 *
 * @param css - `#rrggbb` or `rgb(r g b)`
 * @returns the color
 * @throws Error for any other form
 */
export function parseColor(css: string): Color {
  const hex = /^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(css);
  const numbers = hex !== null ? hex.slice(1).map((part) => Number.parseInt(part, 16)) : /^rgb\(([\d.]+) ([\d.]+) ([\d.]+)\)$/.exec(css)?.slice(1).map(Number);
  if (numbers === undefined) {
    throw new Error(`The pixel canvas does not read the color "${css}"`);
  }
  return [(numbers[0] ?? 0) / 255, (numbers[1] ?? 0) / 255, (numbers[2] ?? 0) / 255, 1];
}

/** Surfaces that really paint. */
export interface PixelSurfaces extends SurfaceFactory {
  /** What was drawn on them and on every view made with {@link PixelSurfaces.view}. */
  readonly tally: Tally;
  /**
   * Makes a canvas to draw a frame on.
   *
   * @param width - the width
   * @param height - the height
   * @returns the context, as it is and typed as a browser's
   */
  readonly view: (width: number, height: number) => { readonly pixels: PixelContext; readonly context: Context2D };
}

/**
 * Makes surfaces that really paint.
 *
 * @param paints - `false` to count only, for tests that look at no pixel
 * @returns the surfaces
 */
export function pixelSurfaces(paints = true): PixelSurfaces {
  const tally: Tally = { images: 0, paints };
  return {
    tally,
    create: (width, height): Surface => {
      const context = new PixelContext(width, height, tally);
      return { canvas: context.canvas as unknown as Surface["canvas"], context: context as unknown as Context2D };
    },
    view: (width, height) => {
      const pixels = new PixelContext(width, height, tally);
      return { pixels, context: pixels as unknown as Context2D };
    },
  };
}
