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
 * Test support for the renderer: a recording 2D context that tracks its transform, alpha and clip as a browser does,
 * fake images, a surface factory of fakes, a cell source in memory and a clock the test moves.
 *
 * @packageDocumentation
 */

import type { CellSource } from "./layers/layers.ts";
import type { Context2D, DrawableImage, Surface, SurfaceFactory } from "./surface.ts";

/** A 2D affine matrix `[a, b, c, d, e, f]`, as `setTransform` takes it. */
export type Matrix = readonly [number, number, number, number, number, number];

/** The identity matrix. */
export const IDENTITY: Matrix = [1, 0, 0, 1, 0, 0];

/**
 * Multiplies two matrices: `m` applied after `n` (as `context.transform(n)` on a context at `m`).
 *
 * @param m - the outer matrix
 * @param n - the inner matrix
 * @returns the product
 */
export function multiply(m: Matrix, n: Matrix): Matrix {
  return [
    m[0] * n[0] + m[2] * n[1],
    m[1] * n[0] + m[3] * n[1],
    m[0] * n[2] + m[2] * n[3],
    m[1] * n[2] + m[3] * n[3],
    m[0] * n[4] + m[2] * n[5] + m[4],
    m[1] * n[4] + m[3] * n[5] + m[5],
  ];
}

/**
 * Applies a matrix to a point.
 *
 * @param m - the matrix
 * @param x - the x
 * @param y - the y
 * @returns the point
 */
export function apply(m: Matrix, x: number, y: number): { readonly x: number; readonly y: number } {
  return { x: m[0] * x + m[2] * y + m[4], y: m[1] * x + m[3] * y + m[5] };
}

/** A fake image: a size and a name. */
export interface FakeImage {
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
  /** The name, for assertions. */
  readonly name: string;
}

/**
 * Makes a fake image.
 *
 * @param name - the name
 * @param width - the width
 * @param height - the height
 * @returns the image, typed as a drawable image
 */
export function fakeImage(name: string, width: number, height: number): DrawableImage {
  return { name, width, height } as unknown as DrawableImage;
}

/**
 * Closes a fake image as a browser closes an `ImageBitmap`: its size becomes 0 by 0 and drawing it throws.
 *
 * @param image - the fake image
 */
export function closeImage(image: DrawableImage): void {
  const sized = image as unknown as { width: number; height: number };
  sized.width = 0;
  sized.height = 0;
}

/** A pattern of the fake context. */
export interface FakePattern {
  /** The image. */
  readonly image: unknown;
  /** The repetition. */
  readonly repetition: string;
  /** The transform set on it, or `null`. */
  transform: unknown;
  /**
   * Sets the transform.
   *
   * @param matrix - the matrix
   */
  setTransform(matrix: unknown): void;
}

/** A recorded call. */
export interface Call {
  /** The method. */
  readonly op: string;
  /** Its arguments. */
  readonly args: readonly unknown[];
  /** The transform when it was called. */
  readonly transform: Matrix;
  /** The alpha when it was called. */
  readonly alpha: number;
  /** The composite operation when it was called. */
  readonly composite: string;
  /** The fill style when it was called. */
  readonly fill: string;
  /** The clip rectangles in force, in device pixels, innermost last. */
  readonly clips: readonly { readonly x: number; readonly y: number; readonly width: number; readonly height: number }[];
}

/** The saved state of the fake context. */
interface State {
  /** The transform. */
  transform: Matrix;
  /** The alpha. */
  alpha: number;
  /** The composite operation. */
  composite: string;
  /** The fill style. */
  fill: string;
  /** The clips. */
  clips: { x: number; y: number; width: number; height: number }[];
}

/** A canvas of the fake context. */
export interface FakeCanvas {
  /** The width. */
  width: number;
  /** The height. */
  height: number;
  /** The name, for assertions. */
  readonly name: string;
  /** The context. */
  readonly context: FakeContext;
}

/**
 * A recording 2D context. It keeps the transform, alpha, composite operation, fill style and clip rectangles like a
 * browser, and records every drawing call with them. It draws no pixels.
 */
export class FakeContext {
  /** The recorded calls. */
  readonly calls: Call[] = [];
  /**
   * What each `clearRect` really cleared, in device pixels: the rectangle cut to the clip in force, as a browser
   * clears only inside the clip; `null` when nothing.
   */
  readonly cleared: ({ readonly x: number; readonly y: number; readonly width: number; readonly height: number } | null)[] = [];
  /** The canvas. */
  readonly canvas: FakeCanvas;
  /** The state. */
  private state: State = { transform: IDENTITY, alpha: 1, composite: "source-over", fill: "#000000", clips: [] };
  /** The saved states. */
  private readonly stack: State[] = [];
  /** The rectangles of the current path, in device pixels. */
  private path: { x: number; y: number; width: number; height: number }[] = [];
  /** The stroke style. */
  strokeStyle: string = "#000000";
  /** The line width. */
  lineWidth = 1;
  /** The font. */
  font = "10px sans-serif";
  /** The text alignment. */
  textAlign = "start";
  /** The text baseline. */
  textBaseline = "alphabetic";
  /** The line join. */
  lineJoin = "miter";
  /** The line cap. */
  lineCap = "butt";
  /** Whether images are smoothed. */
  imageSmoothingEnabled = true;

  /**
   * Makes a context and its canvas.
   *
   * @param name - the canvas's name
   * @param width - its width
   * @param height - its height
   */
  constructor(name: string, width: number, height: number) {
    this.canvas = { name, width, height, context: this };
  }

  /**
   * Returns the alpha.
   *
   * @returns the alpha
   */
  get globalAlpha(): number {
    return this.state.alpha;
  }

  /**
   * Sets the alpha.
   *
   * @param value - the alpha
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
    return this.state.composite;
  }

  /**
   * Sets the composite operation.
   *
   * @param value - the operation
   */
  set globalCompositeOperation(value: string) {
    this.state.composite = value;
  }

  /**
   * Returns the fill style.
   *
   * @returns the style
   */
  get fillStyle(): string {
    return this.state.fill;
  }

  /**
   * Sets the fill style.
   *
   * @param value - the style
   */
  set fillStyle(value: string) {
    this.state.fill = value;
  }

  /**
   * Returns the current transform.
   *
   * @returns the matrix
   */
  get transformMatrix(): Matrix {
    return this.state.transform;
  }

  /**
   * Returns how many saved states wait for their `restore`; 0 once every `save` was undone.
   *
   * @returns the number of saved states
   */
  get depth(): number {
    return this.stack.length;
  }

  /**
   * Returns the calls of one method.
   *
   * @param op - the method
   * @returns the calls
   */
  callsOf(op: string): Call[] {
    return this.calls.filter((call) => call.op === op);
  }

  /**
   * Forgets the recorded calls.
   */
  reset(): void {
    this.calls.length = 0;
    this.cleared.length = 0;
  }

  /**
   * Records a call.
   *
   * @param op - the method
   * @param args - the arguments
   */
  private record(op: string, args: readonly unknown[]): void {
    this.calls.push({
      op,
      args,
      transform: this.state.transform,
      alpha: this.state.alpha,
      composite: this.state.composite,
      fill: this.state.fill,
      clips: [...this.state.clips],
    });
  }

  /**
   * Saves the state.
   */
  save(): void {
    this.stack.push({ ...this.state, clips: [...this.state.clips] });
  }

  /**
   * Restores the state.
   */
  restore(): void {
    const state = this.stack.pop();
    if (state !== undefined) {
      this.state = state;
    }
  }

  /**
   * Sets the transform.
   *
   * @param a - a
   * @param b - b
   * @param c - c
   * @param d - d
   * @param e - e
   * @param f - f
   */
  setTransform(a: number, b: number, c: number, d: number, e: number, f: number): void {
    this.state.transform = [a, b, c, d, e, f];
  }

  /**
   * Multiplies the transform.
   *
   * @param a - a
   * @param b - b
   * @param c - c
   * @param d - d
   * @param e - e
   * @param f - f
   */
  transform(a: number, b: number, c: number, d: number, e: number, f: number): void {
    this.state.transform = multiply(this.state.transform, [a, b, c, d, e, f]);
  }

  /**
   * Translates.
   *
   * @param x - across
   * @param y - down
   */
  translate(x: number, y: number): void {
    this.transform(1, 0, 0, 1, x, y);
  }

  /**
   * Scales.
   *
   * @param x - across
   * @param y - down
   */
  scale(x: number, y: number): void {
    this.transform(x, 0, 0, y, 0, 0);
  }

  /**
   * Rotates.
   *
   * @param angle - radians
   */
  rotate(angle: number): void {
    this.transform(Math.cos(angle), Math.sin(angle), -Math.sin(angle), Math.cos(angle), 0, 0);
  }

  /**
   * Starts a path.
   */
  beginPath(): void {
    this.path = [];
    this.record("beginPath", []);
  }

  /**
   * Adds a rectangle to the path.
   *
   * @param x - left
   * @param y - top
   * @param width - width
   * @param height - height
   */
  rect(x: number, y: number, width: number, height: number): void {
    const a = apply(this.state.transform, x, y);
    const b = apply(this.state.transform, x + width, y + height);
    this.path.push({ x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), width: Math.abs(b.x - a.x), height: Math.abs(b.y - a.y) });
    this.record("rect", [x, y, width, height]);
  }

  /**
   * Clips to the path's rectangles.
   */
  clip(): void {
    for (const rect of this.path) {
      this.state.clips.push(rect);
    }
    this.record("clip", []);
  }

  /**
   * Records a method call without effect on the state.
   *
   * @param op - the method
   * @returns a function that records calls of it
   */
  private recorder(op: string): (...args: unknown[]) => void {
    return (...args: unknown[]) => this.record(op, args);
  }

  /**
   * Records `drawImage`, and throws as a browser does for an image that was closed or has no pixels.
   *
   * @param args - the arguments
   * @throws Error named `InvalidStateError` for an image of size 0
   */
  drawImage(...args: unknown[]): void {
    const image = args[0] as { width?: unknown; height?: unknown };
    if (image.width === 0 || image.height === 0) {
      const error = new Error("Failed to execute 'drawImage': The image source is detached");
      error.name = "InvalidStateError";
      throw error;
    }
    this.record("drawImage", args);
  }

  /** Records `fillRect`. */
  readonly fillRect = this.recorder("fillRect");

  /**
   * Records `clearRect` and what it cleared inside the clip.
   *
   * @param x - left
   * @param y - top
   * @param width - width
   * @param height - height
   */
  clearRect(x: number, y: number, width: number, height: number): void {
    this.record("clearRect", [x, y, width, height]);
    const a = apply(this.state.transform, x, y);
    const b = apply(this.state.transform, x + width, y + height);
    let rect: { x: number; y: number; width: number; height: number } | null = {
      x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), width: Math.abs(b.x - a.x), height: Math.abs(b.y - a.y),
    };
    if (this.state.clips.length > 0) {
      // A clip made of several rectangles: what is cleared is the part inside their union, kept here as its bounds.
      const parts = this.state.clips.map((clip) => intersect(rect as { x: number; y: number; width: number; height: number }, clip)).filter((part) => part !== null);
      rect = parts.length === 0 ? null : bounds(parts as { x: number; y: number; width: number; height: number }[]);
    }
    this.cleared.push(rect);
  }

  /**
   * Makes a pattern.
   *
   * @param image - the image
   * @param repetition - the repetition
   * @returns the pattern
   */
  createPattern(image: unknown, repetition: string): FakePattern {
    this.record("createPattern", [image, repetition]);
    return {
      image,
      repetition,
      transform: null,
      setTransform(matrix: unknown): void {
        this.transform = matrix;
      },
    };
  }
  /** Records `fill`. */
  readonly fill = this.recorder("fill");
  /** Records `stroke`. */
  readonly stroke = this.recorder("stroke");
  /** Records `moveTo`. */
  readonly moveTo = this.recorder("moveTo");
  /** Records `lineTo`. */
  readonly lineTo = this.recorder("lineTo");
  /** Records `closePath`. */
  readonly closePath = this.recorder("closePath");
  /** Records `arc`. */
  readonly arc = this.recorder("arc");
  /** Records `ellipse`. */
  readonly ellipse = this.recorder("ellipse");
  /** Records `setLineDash`. */
  readonly setLineDash = this.recorder("setLineDash");
  /** Records `fillText`. */
  readonly fillText = this.recorder("fillText");
  /** Records `strokeText`. */
  readonly strokeText = this.recorder("strokeText");

  /**
   * Measures text: six tenths of the font size per character.
   *
   * @param text - the text
   * @returns the width
   */
  measureText(text: string): { readonly width: number; readonly actualBoundingBoxAscent: number; readonly actualBoundingBoxDescent: number } {
    const size = Number(/(\d+(?:\.\d+)?)px/.exec(this.font)?.[1] ?? 10);
    this.measured++;
    return { width: text.length * size * 0.6, actualBoundingBoxAscent: size * 0.75, actualBoundingBoxDescent: size * 0.25 };
  }

  /** How often text was measured. */
  measured = 0;
}

/**
 * Makes a fake context typed as a real one.
 *
 * @param name - the canvas's name
 * @param width - its width
 * @param height - its height
 * @returns the fake and the same object as a context
 */
export function fakeContext(name: string, width: number, height: number): { readonly fake: FakeContext; readonly context: Context2D } {
  const fake = new FakeContext(name, width, height);
  return { fake, context: fake as unknown as Context2D };
}

/** A surface factory of fakes that keeps what it made. */
export interface FakeSurfaces extends SurfaceFactory {
  /** Every surface made, in order. */
  readonly made: FakeContext[];
  /** Whether the browser refuses every canvas from now on, as when it is out of canvas memory. */
  refuse: boolean;
}

/**
 * Makes a surface factory of fakes. Like a browser, it refuses a canvas above a number of pixels (16.7 million, the
 * limit of Safari) or while `refuse` is set, by `getContext` answering `null`, which the browser factory turns into an
 * error.
 *
 * @param maxPixels - the largest canvas in pixels
 * @returns the factory
 */
export function fakeSurfaces(maxPixels = 16_777_216): FakeSurfaces {
  const made: FakeContext[] = [];
  const factory: FakeSurfaces = {
    made,
    refuse: false,
    create(width: number, height: number): Surface {
      if (factory.refuse || width * height > maxPixels) {
        throw new Error("The browser refused a 2D context, which happens when it runs out of canvas memory");
      }
      const fake = new FakeContext(`surface${made.length}`, width, height);
      made.push(fake);
      return { canvas: fake.canvas as unknown as Surface["canvas"], context: fake as unknown as Context2D };
    },
  };
  return factory;
}

/**
 * Returns the overlap of two rectangles.
 *
 * @param a - one rectangle
 * @param b - the other
 * @returns the overlap, or `null`
 */
function intersect(
  a: { readonly x: number; readonly y: number; readonly width: number; readonly height: number },
  b: { readonly x: number; readonly y: number; readonly width: number; readonly height: number },
): { x: number; y: number; width: number; height: number } | null {
  const x = Math.max(a.x, b.x);
  const y = Math.max(a.y, b.y);
  const x2 = Math.min(a.x + a.width, b.x + b.width);
  const y2 = Math.min(a.y + a.height, b.y + b.height);
  return x2 > x && y2 > y ? { x, y, width: x2 - x, height: y2 - y } : null;
}

/**
 * Returns the bounds of rectangles.
 *
 * @param rects - the rectangles, at least one
 * @returns the bounds
 */
function bounds(rects: readonly { readonly x: number; readonly y: number; readonly width: number; readonly height: number }[]): {
  x: number;
  y: number;
  width: number;
  height: number;
} {
  const x = Math.min(...rects.map((rect) => rect.x));
  const y = Math.min(...rects.map((rect) => rect.y));
  return {
    x,
    y,
    width: Math.max(...rects.map((rect) => rect.x + rect.width)) - x,
    height: Math.max(...rects.map((rect) => rect.y + rect.height)) - y,
  };
}

/** A tile layer's cells in memory, with the notifications a grid view sends. */
export class MemoryCells implements CellSource {
  /** The chunks by key. */
  readonly chunks = new Map<string, Uint32Array>();
  /** The listeners. */
  private readonly listeners = new Set<(chunks: readonly string[]) => void>();

  /**
   * Returns a chunk.
   *
   * @param chunkX - the chunk column
   * @param chunkY - the chunk row
   * @returns the cells, or `null`
   */
  chunk(chunkX: number, chunkY: number): Uint32Array | null {
    return this.chunks.get(`${chunkX},${chunkY}`) ?? null;
  }

  /**
   * Listens for changes.
   *
   * @param listener - the listener
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (chunks: readonly string[]) => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  /**
   * Returns the number of listeners.
   *
   * @returns the number
   */
  get listenerCount(): number {
    return this.listeners.size;
  }

  /**
   * Sets cells without telling the listeners.
   *
   * @param x - the column
   * @param y - the row
   * @param gid - the value
   */
  put(x: number, y: number, gid: number): void {
    const key = `${Math.floor(x / 32)},${Math.floor(y / 32)}`;
    let cells = this.chunks.get(key);
    if (cells === undefined) {
      cells = new Uint32Array(1024);
      this.chunks.set(key, cells);
    }
    cells[(((y % 32) + 32) % 32) * 32 + (((x % 32) + 32) % 32)] = gid >>> 0;
  }

  /**
   * Sets cells and tells the listeners which chunks changed.
   *
   * @param cells - the cells as `[x, y, gid]`
   */
  paint(cells: readonly (readonly [number, number, number])[]): void {
    const changed = new Set<string>();
    for (const [x, y, gid] of cells) {
      this.put(x, y, gid);
      changed.add(`${Math.floor(x / 32)},${Math.floor(y / 32)}`);
    }
    for (const listener of [...this.listeners]) {
      listener([...changed]);
    }
  }
}

/** A clock the test moves. */
export interface FakeClock {
  /** Returns the time. */
  readonly now: () => number;
  /**
   * Moves the time.
   *
   * @param millis - the milliseconds to add
   */
  advance(millis: number): void;
}

/**
 * Makes a clock at a time.
 *
 * @param start - the start time
 * @returns the clock
 */
export function fakeClock(start = 1000): FakeClock {
  let time = start;
  return {
    now: () => time,
    advance(millis: number): void {
      time += millis;
    },
  };
}

/**
 * Returns the device rectangle a `drawImage` call with a destination rectangle covered.
 *
 * @param call - the call
 * @returns the rectangle, rounded to thousandths
 */
export function destination(call: Call): { readonly x: number; readonly y: number; readonly width: number; readonly height: number } {
  const args = call.args as number[];
  const [dx, dy, dw, dh] = args.length >= 9 ? args.slice(5, 9) : args.length >= 5 ? args.slice(1, 5) : [args[1] ?? 0, args[2] ?? 0, 0, 0];
  const a = apply(call.transform, dx ?? 0, dy ?? 0);
  const b = apply(call.transform, (dx ?? 0) + (dw ?? 0), (dy ?? 0) + (dh ?? 0));
  const round = (value: number): number => Math.round(value * 1000) / 1000;
  return { x: round(Math.min(a.x, b.x)), y: round(Math.min(a.y, b.y)), width: round(Math.abs(b.x - a.x)), height: round(Math.abs(b.y - a.y)) };
}
