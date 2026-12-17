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
 * A tile's collision mask as the engine keeps it, the payload `core.glazz2d:mask` in version 1: a kind of ground and
 * one row of `#` (solid) and `.` (free) per pixel row of the tile.
 *
 * @remarks
 * The functions are pure and return new masks. They keep what the server's codec accepts: a kind of 1 to 64 lower-case
 * letters, digits, `_` and `-`, and 1 to 256 rows of one length from 1 to 256.
 *
 * @packageDocumentation
 */

/** The payload type of a tile's collision mask. */
export const MASK_PAYLOAD = "core.glazz2d:mask";

/** The data version masks are written in. */
export const MASK_VERSION = 1;

/** The largest side of a mask, in pixels. */
export const MAX_MASK_SIDE = 256;

/** A mask. */
export interface TileMask {
  /** The kind of ground, such as `water` or `deck`. */
  readonly kind: string;
  /** The rows, top to bottom, `#` for a solid pixel and `.` for a free one. */
  readonly rows: readonly string[];
}

/** The kinds the engine itself names; a game may use others. */
export const ENGINE_KINDS: readonly string[] = ["water", "deck"];

/** The pattern of a kind. */
const KIND = /^[a-z0-9_-]{1,64}$/;

/**
 * Tells whether a text is a valid kind.
 *
 * @param kind - the text
 * @returns whether it is
 */
export function isKind(kind: string): boolean {
  return KIND.test(kind);
}

/**
 * Reads a stored mask.
 *
 * @param data - the payload's data
 * @returns the mask, or `null` for data that is no mask
 */
export function readMask(data: unknown): TileMask | null {
  if (typeof data !== "object" || data === null) {
    return null;
  }
  const { kind, rows } = data as { readonly kind?: unknown; readonly rows?: unknown };
  if (typeof kind !== "string" || !Array.isArray(rows) || rows.length === 0 || rows.length > MAX_MASK_SIDE) {
    return null;
  }
  const width = typeof rows[0] === "string" ? rows[0].length : 0;
  if (width < 1 || width > MAX_MASK_SIDE || !rows.every((row) => typeof row === "string" && row.length === width && /^[#.]+$/.test(row))) {
    return null;
  }
  return { kind, rows: rows as string[] };
}

/**
 * Returns a mask with every pixel free.
 *
 * @param kind - the kind
 * @param width - the width, 1 to 256
 * @param height - the height, 1 to 256
 * @returns the mask
 * @throws RangeError if a side is outside 1 to 256
 */
export function blankMask(kind: string, width: number, height: number): TileMask {
  if (!Number.isInteger(width) || !Number.isInteger(height) || width < 1 || height < 1 || width > MAX_MASK_SIDE || height > MAX_MASK_SIDE) {
    throw new RangeError(`A mask is 1 to ${MAX_MASK_SIDE} pixels on each side, not ${width} × ${height}`);
  }
  return { kind, rows: Array.from({ length: height }, () => ".".repeat(width)) };
}

/**
 * Tells whether a pixel is solid.
 *
 * @param mask - the mask
 * @param x - the column
 * @param y - the row
 * @returns whether it is solid; `false` outside the mask
 */
export function solidAt(mask: TileMask, x: number, y: number): boolean {
  return mask.rows[y]?.charAt(x) === "#";
}

/**
 * Sets pixels solid or free.
 *
 * @param mask - the mask
 * @param pixels - the pixels, as `[x, y]`; those outside the mask are left out
 * @param solid - whether they become solid
 * @returns the new mask, or `mask` itself when nothing changed
 */
export function withPixels(mask: TileMask, pixels: readonly (readonly [number, number])[], solid: boolean): TileMask {
  const rows = mask.rows.map((row) => [...row]);
  let changed = false;
  const mark = solid ? "#" : ".";
  for (const [x, y] of pixels) {
    const row = rows[y];
    if (row !== undefined && x >= 0 && x < row.length && row[x] !== mark) {
      row[x] = mark;
      changed = true;
    }
  }
  return changed ? { kind: mask.kind, rows: rows.map((row) => row.join("")) } : mask;
}

/**
 * Sets every pixel solid, free, or to its opposite.
 *
 * @param mask - the mask
 * @param how - `fill`, `clear` or `invert`
 * @returns the new mask
 */
export function withAll(mask: TileMask, how: "fill" | "clear" | "invert"): TileMask {
  return {
    kind: mask.kind,
    rows: mask.rows.map((row) => [...row].map((pixel) => (how === "fill" ? "#" : how === "clear" ? "." : pixel === "#" ? "." : "#")).join("")),
  };
}

/**
 * Counts the solid pixels.
 *
 * @param mask - the mask
 * @returns the count
 */
export function solidCount(mask: TileMask): number {
  let count = 0;
  for (const row of mask.rows) {
    for (const pixel of row) {
      if (pixel === "#") {
        count++;
      }
    }
  }
  return count;
}

/**
 * Returns the pixels of the line between two pixels, both ends included, as Bresenham's algorithm walks it.
 *
 * @param from - the first pixel
 * @param to - the last pixel
 * @returns the pixels, in order
 */
export function pixelLine(from: readonly [number, number], to: readonly [number, number]): [number, number][] {
  const pixels: [number, number][] = [];
  let [x, y] = from;
  const [x1, y1] = to;
  const dx = Math.abs(x1 - x);
  const dy = -Math.abs(y1 - y);
  const sx = x < x1 ? 1 : -1;
  const sy = y < y1 ? 1 : -1;
  let error = dx + dy;
  for (;;) {
    pixels.push([x, y]);
    if (x === x1 && y === y1) {
      return pixels;
    }
    const twice = 2 * error;
    if (twice >= dy) {
      error += dy;
      x += sx;
    }
    if (twice <= dx) {
      error += dx;
      y += sy;
    }
  }
}
