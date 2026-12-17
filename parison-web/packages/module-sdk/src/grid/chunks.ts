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
 * The stored form of grid chunks and the keys of grid chunks and object buckets, as the server writes them.
 *
 * @packageDocumentation
 */

import { deflateStored, inflate } from "./zlib.ts";

/**
 * The cells per side of a grid chunk.
 *
 * @category Grid
 */
export const GRID_CHUNK_SIZE = 32;

/**
 * The cells of a grid chunk.
 *
 * @category Grid
 */
export const GRID_CHUNK_CELLS = GRID_CHUNK_SIZE * GRID_CHUNK_SIZE;

/**
 * The side of an object bucket, in the units of the objects' anchors.
 *
 * @category Grid
 */
export const OBJECT_BUCKET_SIZE = 512;

/** The bytes of a chunk's cells before compression. */
const RAW_BYTES = GRID_CHUNK_CELLS * 4;

/** What a layer id looks like. */
const LAYER_PATTERN = /^[A-Za-z0-9._:-]{1,64}$/u;

/** What the last segment of a chunk's or bucket's key looks like. */
const COORDINATES = /^(-?\d{1,8}),(-?\d{1,8})$/u;

/**
 * Tells whether a text is a valid layer id.
 *
 * @param layer - the text
 * @returns `true` for 1 to 64 letters, digits, dots, underscores, colons and hyphens
 * @category Grid
 */
export function isLayerId(layer: string): boolean {
  return LAYER_PATTERN.test(layer);
}

/**
 * Decodes the stored text of a grid chunk into its cells.
 *
 * @remarks
 * The text is Base64 of zlib-compressed bytes: the cells row by row, each an unsigned 32-bit little-endian number.
 *
 * @param text - the chunk's `cells` text
 * @returns the 1,024 cells, row by row
 * @throws Error if the text is not Base64, not zlib, or does not hold exactly 4,096 bytes
 * @category Grid
 */
export function decodeGridChunk(text: string): Uint32Array {
  let binary: string;
  try {
    binary = atob(text);
  } catch {
    throw new Error("A grid chunk's cells are not Base64");
  }
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index++) {
    bytes[index] = binary.charCodeAt(index);
  }
  const raw = inflate(bytes, RAW_BYTES);
  if (raw.length !== RAW_BYTES) {
    throw new Error(`A grid chunk's cells hold ${raw.length} bytes, not ${RAW_BYTES}`);
  }
  const view = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
  const cells = new Uint32Array(GRID_CHUNK_CELLS);
  for (let index = 0; index < GRID_CHUNK_CELLS; index++) {
    cells[index] = view.getUint32(index * 4, true);
  }
  return cells;
}

/**
 * Encodes cells into the stored text of a grid chunk.
 *
 * @remarks
 * The text is not compressed; the server stores the chunk compressed in its canonical form, and compares chunks by
 * their cells.
 *
 * @param cells - the 1,024 cells, row by row
 * @returns the text, or `null` when every cell is zero: such a chunk is not stored
 * @throws RangeError if there are not 1,024 cells
 * @category Grid
 */
export function encodeGridChunk(cells: Uint32Array): string | null {
  if (cells.length !== GRID_CHUNK_CELLS) {
    throw new RangeError(`A grid chunk has ${GRID_CHUNK_CELLS} cells, not ${cells.length}`);
  }
  if (cells.every((cell) => cell === 0)) {
    return null;
  }
  const raw = new Uint8Array(RAW_BYTES);
  const view = new DataView(raw.buffer);
  for (let index = 0; index < GRID_CHUNK_CELLS; index++) {
    view.setUint32(index * 4, cells[index] ?? 0, true);
  }
  const zlib = deflateStored(raw);
  let binary = "";
  for (let index = 0; index < zlib.length; index += 0x2000) {
    binary += String.fromCharCode(...zlib.subarray(index, index + 0x2000));
  }
  return btoa(binary);
}

/**
 * Returns the key of a grid chunk.
 *
 * @param part - the grid kind's name
 * @param layer - the layer
 * @param chunkX - the chunk's column
 * @param chunkY - the chunk's row
 * @returns the key `<part>/<layer>/<chunkX>,<chunkY>`
 * @category Grid
 */
export function gridChunkKey(part: string, layer: string, chunkX: number, chunkY: number): string {
  return `${part}/${layer}/${chunkX},${chunkY}`;
}

/**
 * Returns the key of an object bucket.
 *
 * @param part - the object kind's name
 * @param layer - the layer
 * @param bucketX - the bucket's column
 * @param bucketY - the bucket's row
 * @returns the key `<part>/<layer>/<bucketX>,<bucketY>`
 * @category Grid
 */
export function objectBucketKey(part: string, layer: string, bucketX: number, bucketY: number): string {
  return `${part}/${layer}/${bucketX},${bucketY}`;
}

/**
 * Reads the coordinates of a chunk's or bucket's key.
 *
 * @param key - the key
 * @param prefix - the key's expected start, `<part>/<layer>/`
 * @returns the column and row, or `null` when the key is not of that layer
 */
export function coordinatesOf(key: string, prefix: string): readonly [number, number] | null {
  if (!key.startsWith(prefix)) {
    return null;
  }
  const match = COORDINATES.exec(key.slice(prefix.length));
  return match === null ? null : [Number(match[1]), Number(match[2])];
}

/**
 * Returns the chunk of a cell coordinate.
 *
 * @param coordinate - a column or row
 * @returns the chunk's column or row
 */
export function chunkOf(coordinate: number): number {
  return Math.floor(coordinate / GRID_CHUNK_SIZE);
}

/**
 * Returns the index of a cell within its chunk.
 *
 * @param x - the column
 * @param y - the row
 * @returns the index, row by row
 */
export function cellIndex(x: number, y: number): number {
  const column = ((x % GRID_CHUNK_SIZE) + GRID_CHUNK_SIZE) % GRID_CHUNK_SIZE;
  const row = ((y % GRID_CHUNK_SIZE) + GRID_CHUNK_SIZE) % GRID_CHUNK_SIZE;
  return row * GRID_CHUNK_SIZE + column;
}

/**
 * Returns the bucket of an anchor coordinate.
 *
 * @param position - a coordinate of an anchor
 * @returns the bucket's column or row
 */
export function bucketOf(position: number): number {
  return Math.floor(position / OBJECT_BUCKET_SIZE);
}
