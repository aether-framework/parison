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
 * The spatial index of an object layer: which objects touch which chunk, for baking a chunk's objects and for finding
 * the objects under a point without looking at the others.
 *
 * @packageDocumentation
 */

import { IMAGE_SIZE } from "./geometry.ts";
import type { WorldPoint, WorldRect } from "./geometry.ts";

/** The objects of an image tile with their edges, for looking through many of them quickly. */
interface Listed {
  /** The ids. */
  readonly ids: readonly string[];
  /** The left, top, right and lower edge of each id in turn, in world pixels. */
  readonly edges: Float64Array;
}

/** An object whose bounds touch more image tiles than this is listed once, as touching every tile. */
const MAX_TILES_PER_OBJECT = 4096;

/**
 * Objects by the image tiles their bounds touch. An object is listed in every tile its bounds overlap, so a tile's
 * list is exactly the objects that may draw into it, and a point's tile lists every object that may lie under it.
 * Nothing is clamped: objects of an infinite map lie anywhere. An object larger than 4,096 tiles is listed as touching
 * every tile.
 */
export class ObjectIndex {
  /** The ids by image tile, the key `x,y`. */
  private readonly chunks = new Map<string, Set<string>>();
  /** The ids of objects too large to list per tile. */
  private readonly everywhere = new Set<string>();
  /** The bounds by id. */
  private readonly bounds = new Map<string, WorldRect>();
  /** What {@link ObjectIndex.reaching} looks through, by image tile key, made when a tile is first asked for. */
  private readonly listed = new Map<string, Listed>();

  /**
   * Returns the number of objects.
   *
   * @returns the number of objects
   */
  get size(): number {
    return this.bounds.size;
  }

  /**
   * Returns the bounds an object was indexed with.
   *
   * @param id - the object's id
   * @returns the bounds, or `undefined` when it is not indexed
   */
  boundsOf(id: string): WorldRect | undefined {
    return this.bounds.get(id);
  }

  /**
   * Indexes an object, or moves it to new bounds.
   *
   * @param id - the object's id
   * @param bounds - its bounds in world pixels
   */
  set(id: string, bounds: WorldRect): void {
    this.remove(id);
    this.bounds.set(id, bounds);
    const keys = this.keysOf(bounds);
    if (keys === null) {
      this.everywhere.add(id);
      this.listed.clear();
      return;
    }
    for (const key of keys) {
      this.listed.delete(key);
      let ids = this.chunks.get(key);
      if (ids === undefined) {
        ids = new Set();
        this.chunks.set(key, ids);
      }
      ids.add(id);
    }
  }

  /**
   * Removes an object.
   *
   * @param id - the object's id
   * @returns its bounds, or `undefined` when it was not indexed
   */
  remove(id: string): WorldRect | undefined {
    const bounds = this.bounds.get(id);
    if (bounds === undefined) {
      return undefined;
    }
    this.bounds.delete(id);
    if (this.everywhere.delete(id)) {
      this.listed.clear();
      return bounds;
    }
    for (const key of this.keysOf(bounds) ?? []) {
      this.listed.delete(key);
      const ids = this.chunks.get(key);
      ids?.delete(id);
      if (ids?.size === 0) {
        this.chunks.delete(key);
      }
    }
    return bounds;
  }

  /**
   * Returns the objects touching an image tile.
   *
   * @param chunkX - the tile's column
   * @param chunkY - the tile's row
   * @returns their ids, in no particular order
   */
  inChunk(chunkX: number, chunkY: number): ReadonlySet<string> {
    const listed = this.chunks.get(`${chunkX},${chunkY}`) ?? EMPTY;
    if (this.everywhere.size === 0) {
      return listed;
    }
    return new Set([...listed, ...this.everywhere]);
  }

  /**
   * Returns the objects whose bounds hold a point, widened by a tolerance.
   *
   * @param point - the world point
   * @param tolerance - how far outside the bounds still counts, in world pixels
   * @returns their ids, in no particular order
   */
  near(point: WorldPoint, tolerance: number): string[] {
    const area = { x: point.x - tolerance, y: point.y - tolerance, width: 2 * tolerance, height: 2 * tolerance };
    const found = new Set<string>();
    for (const key of this.keysOf(area) ?? []) {
      for (const id of [...(this.chunks.get(key) ?? EMPTY), ...this.everywhere]) {
        const bounds = this.bounds.get(id);
        if (
          bounds !== undefined
          && point.x >= bounds.x - tolerance
          && point.x <= bounds.x + bounds.width + tolerance
          && point.y >= bounds.y - tolerance
          && point.y <= bounds.y + bounds.height + tolerance
        ) {
          found.add(id);
        }
      }
    }
    return [...found];
  }

  /**
   * Returns the objects that overlap a rectangle and whose lower edge lies below a line, such as the trees in front of
   * a figure.
   *
   * @remarks
   * This is asked for every figure in every frame, so it reads plain numbers kept per image tile and touches no object.
   *
   * @param rect - the rectangle in world pixels
   * @param line - the height the lower edge must lie below, in world pixels
   * @param inset - by how much the indexed bounds are wider than the objects on every side
   * @returns their ids, in no particular order
   */
  reaching(rect: WorldRect, line: number, inset: number): string[] {
    const keys = this.keysOf(rect);
    const found: string[] = [];
    const left = rect.x + inset;
    const right = rect.x + rect.width - inset;
    const lower = rect.y + rect.height - inset;
    const lowest = Math.max(line, rect.y) + inset;
    for (const key of keys ?? this.chunks.keys()) {
      const { ids, edges } = this.listedAt(key);
      for (let index = 0, at = 0; index < ids.length; index++, at += 4) {
        if ((edges[at + 3] ?? 0) > lowest && (edges[at] ?? 0) < right && (edges[at + 2] ?? 0) > left && (edges[at + 1] ?? 0) < lower) {
          found.push(ids[index] ?? "");
        }
      }
    }
    return keys?.length === 1 ? found : [...new Set(found)];
  }

  /**
   * Returns the objects of an image tile with their edges, listed once until one of them changes.
   *
   * @param key - the tile's key
   * @returns the list
   */
  private listedAt(key: string): Listed {
    let listed = this.listed.get(key);
    if (listed === undefined) {
      const ids = [...(this.chunks.get(key) ?? EMPTY), ...this.everywhere];
      const edges = new Float64Array(ids.length * 4);
      for (const [index, id] of ids.entries()) {
        const bounds = this.bounds.get(id);
        if (bounds !== undefined) {
          edges.set([bounds.x, bounds.y, bounds.x + bounds.width, bounds.y + bounds.height], index * 4);
        }
      }
      listed = { ids, edges };
      this.listed.set(key, listed);
    }
    return listed;
  }

  /**
   * Returns the image tile keys a rectangle touches.
   *
   * @param rect - the rectangle
   * @returns the keys, or `null` when there are more than 4,096
   */
  keysOf(rect: WorldRect): string[] | null {
    const x0 = Math.floor(rect.x / IMAGE_SIZE);
    const y0 = Math.floor(rect.y / IMAGE_SIZE);
    const x1 = Math.floor((rect.x + rect.width) / IMAGE_SIZE);
    const y1 = Math.floor((rect.y + rect.height) / IMAGE_SIZE);
    if (!Number.isFinite(x0 + y0 + x1 + y1) || (x1 - x0 + 1) * (y1 - y0 + 1) > MAX_TILES_PER_OBJECT) {
      return null;
    }
    const keys: string[] = [];
    for (let y = y0; y <= y1; y++) {
      for (let x = x0; x <= x1; x++) {
        keys.push(`${x},${y}`);
      }
    }
    return keys;
  }
}

/** The empty set of ids. */
const EMPTY: ReadonlySet<string> = new Set();
