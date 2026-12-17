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
 * The loaded content of a map's layers, gathered from one grid or object set hook per layer, and handed to the
 * renderer as stable sources.
 *
 * @remarks
 * The SDK's grid hooks are one per layer, so the view mounts a small source component per layer that reports here. A
 * tile layer's cells reach the renderer through one {@link LayerGrid} per layer that never changes identity: the
 * renderer reads chunks from it and hears through it which chunks changed, so a loaded chunk or someone else's stroke
 * is patched in without the map being rebuilt. Objects are handed over as maps whose unchanged objects keep their
 * identity.
 *
 * @packageDocumentation
 */

import type { GridRegion, GridStroke } from "@parison/module-sdk";

import type { CellSource } from "../render/layers/layers.ts";
import type { MapObjectInfo } from "../model/objects.ts";

/** What writes to a grid layer: the grid hook's strokes and fills. */
export interface GridWriter {
  /**
   * Starts a stroke.
   *
   * @param label - the words of its undo step, when known at its start
   * @param tag - what the stroke does, which starts its id, such as `erase`
   * @returns the stroke
   */
  beginStroke(label?: string, tag?: string): GridStroke;
  /**
   * Fills a rectangle with one value as one step.
   *
   * @param region - the rectangle
   * @param value - the value
   * @param label - the words of the undo step
   */
  fill(region: GridRegion, value: number, label?: string): void;
}

/** What a grid hook gives: chunks and their changes. */
export interface GridLike {
  /**
   * Returns a loaded chunk.
   *
   * @param chunkX - the chunk column
   * @param chunkY - the chunk row
   * @returns the cells, or `null` while not loaded
   */
  chunk(chunkX: number, chunkY: number): Uint32Array | null;
  /**
   * Listens for changed chunks.
   *
   * @param listener - called with the keys `x,y`
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (chunks: readonly string[]) => void): () => void;
}

/** The cells of one layer, as the renderer reads them, following whichever grid hook currently serves the layer. */
export class LayerGrid implements CellSource {
  /** The grid hook's current view. */
  private view: GridLike | null = null;
  /** Ends the subscription to the hook. */
  private stop: (() => void) | null = null;
  /** The renderer's listeners. */
  private readonly listeners = new Set<(chunks: readonly string[]) => void>();
  /** What writes to the layer: the grid hook's view, while it is served. */
  private writerValue: GridWriter | null = null;
  /** Whether this view wrote to the layer since it opened. */
  private wrote = false;

  /**
   * Tells whether this view painted on the layer since it opened, so its deletion by someone else is said.
   *
   * @returns `true` after a stroke or a fill
   */
  wroteHere(): boolean {
    return this.wrote;
  }

  /**
   * Returns what writes to the layer.
   *
   * @returns the grid hook's strokes and fills, or `null` while the layer's hook is not there
   */
  writer(): GridWriter | null {
    return this.writerValue;
  }

  /**
   * Takes the grid hook's current view, or `null` when the layer's hook went away.
   *
   * @param view - the view
   */
  serve(view: (GridLike & Partial<GridWriter>) | null): void {
    const first = this.view === null;
    this.view = view;
    if (view !== null && typeof view.beginStroke === "function" && typeof view.fill === "function") {
      const writer = view as GridWriter;
      this.writerValue = {
        beginStroke: (label, tag) => {
          this.wrote = true;
          return writer.beginStroke(label, tag);
        },
        fill: (region, value, label) => {
          this.wrote = true;
          writer.fill(region, value, label);
        },
      };
    } else {
      this.writerValue = null;
    }
    if (view === null) {
      this.stop?.();
      this.stop = null;
      return;
    }
    if (first) {
      // Every view of one layer listens to the same shared model, so one subscription serves them all.
      this.stop = view.subscribeChunks((chunks) => {
        for (const listener of [...this.listeners]) {
          listener(chunks);
        }
      });
    }
  }

  /**
   * Returns the cells of a chunk.
   *
   * @param chunkX - the chunk column
   * @param chunkY - the chunk row
   * @returns the cells, or `null` while not loaded
   */
  chunk(chunkX: number, chunkY: number): Uint32Array | null {
    return this.view?.chunk(chunkX, chunkY) ?? null;
  }

  /**
   * Returns one cell.
   *
   * @param x - the column
   * @param y - the row
   * @returns the value, or `null` while its chunk is not loaded
   */
  cell(x: number, y: number): number | null {
    const chunk = this.chunk(Math.floor(x / 32), Math.floor(y / 32));
    if (chunk === null) {
      return null;
    }
    return chunk[(((y % 32) + 32) % 32) * 32 + (((x % 32) + 32) % 32)] ?? 0;
  }

  /**
   * Listens for changed chunks.
   *
   * @param listener - called with the keys `x,y`
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (chunks: readonly string[]) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }
}

/**
 * The loaded content of every layer of one map view.
 */
export class LayerContentStore {
  /** The cells by layer. */
  private readonly grids = new Map<string, LayerGrid>();
  /** The loaded objects by layer. */
  private readonly objectMaps = new Map<string, ReadonlyMap<string, MapObjectInfo>>();
  /** The loaded objects by layer as they are stored, every field included, for copies. */
  private readonly storedMaps = new Map<string, ReadonlyMap<string, object>>();
  /** Which layers are still loading. */
  private readonly loading = new Set<string>();
  /** The version, raised when objects or loading change. */
  private count = 0;
  /** The listeners. */
  private readonly listeners = new Set<() => void>();
  /** Whether a change is waiting to be told. */
  private scheduled = false;

  /**
   * Returns the version, raised when objects or loading change.
   *
   * @returns the version
   */
  readonly version = (): number => this.count;

  /**
   * Listens for changes.
   *
   * @param listener - called after changes, at most once per task
   * @returns a function that stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Returns the cells of a tile or data layer.
   *
   * @param layerId - the layer
   * @returns its cells, the same object for the same layer
   */
  cells(layerId: string): LayerGrid {
    let grid = this.grids.get(layerId);
    if (grid === undefined) {
      grid = new LayerGrid();
      this.grids.set(layerId, grid);
    }
    return grid;
  }

  /**
   * Returns the loaded objects of an object layer.
   *
   * @param layerId - the layer
   * @returns the objects by id
   */
  objects(layerId: string): ReadonlyMap<string, MapObjectInfo> {
    return this.objectMaps.get(layerId) ?? EMPTY;
  }

  /**
   * Returns an object as it is stored, every field included, for a copy or a paste.
   *
   * @param layerId - the layer
   * @param id - the object's id
   * @returns the stored object, or `undefined` when it is not loaded
   */
  stored(layerId: string, id: string): object | undefined {
    return this.storedMaps.get(layerId)?.get(id);
  }

  /**
   * Returns whether any layer is still loading.
   *
   * @returns `true` while a layer reads its first content
   */
  isLoading(): boolean {
    return this.loading.size > 0;
  }

  /**
   * Takes a grid hook's view for a layer.
   *
   * @param layerId - the layer
   * @param view - the view, or `null` when the hook went away
   * @param loading - whether the hook still loads
   */
  serveGrid(layerId: string, view: (GridLike & Partial<GridWriter>) | null, loading: boolean): void {
    this.cells(layerId).serve(view);
    this.setLoading(layerId, view !== null && loading);
  }

  /**
   * Takes the loaded objects of a layer.
   *
   * @param layerId - the layer
   * @param objects - the objects, or `null` when the hook went away
   * @param loading - whether the hook still loads
   * @param stored - the objects as they are stored, by id
   */
  serveObjects(layerId: string, objects: ReadonlyMap<string, MapObjectInfo> | null, loading: boolean, stored?: ReadonlyMap<string, object>): void {
    const before = this.objectMaps.get(layerId);
    if (objects === null) {
      this.objectMaps.delete(layerId);
      this.storedMaps.delete(layerId);
    } else {
      this.objectMaps.set(layerId, objects);
      if (stored !== undefined) {
        this.storedMaps.set(layerId, stored);
      }
    }
    const changed = this.setLoading(layerId, objects !== null && loading);
    if (before !== (objects ?? undefined) || changed) {
      this.changed();
    }
  }

  /**
   * Marks a layer as loading or not.
   *
   * @param layerId - the layer
   * @param loading - whether it loads
   * @returns whether that changed
   */
  private setLoading(layerId: string, loading: boolean): boolean {
    if (loading === this.loading.has(layerId)) {
      return false;
    }
    if (loading) {
      this.loading.add(layerId);
    } else {
      this.loading.delete(layerId);
    }
    this.changed();
    return true;
  }

  /**
   * Raises the version and tells the listeners once the current task is done, so a burst of loaded layers rebuilds
   * the map once.
   */
  private changed(): void {
    this.count++;
    if (this.scheduled) {
      return;
    }
    this.scheduled = true;
    queueMicrotask(() => {
      this.scheduled = false;
      for (const listener of [...this.listeners]) {
        listener();
      }
    });
  }
}

/** No objects. */
const EMPTY: ReadonlyMap<string, MapObjectInfo> = new Map();
