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
 * The hooks of live grids and object sets: a layer of cells or objects loaded for a viewport and edited live.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useRef, useSyncExternalStore } from "react";

import type { DocumentHistory } from "../contracts/document.ts";
import type { DocumentStore, HostBridge } from "../contracts/host.ts";
import type { LiveJson } from "../contracts/live.ts";
import { registerHistorySource } from "../document/store/historySource.ts";
import { useViewScope } from "../host/bridge-helpers.ts";
import { LivePartsModel, type CoveredPainting, type GridCell, type GridRegion, type GridStroke, type LiveObject, type LiveRefusal, type LiveStep, type ObjectConflict, type ObjectEditRequest, type ObjectReplaced, type PaintedOverNotice } from "./model.ts";

export type { CoveredPainting, GridCell, GridRegion, GridStroke, LiveObject, LiveRefusal, LiveStep, ObjectConflict, ObjectEditRequest, ObjectReplaced, PaintedOverNotice } from "./model.ts";

/**
 * Where a live layer stands.
 *
 * @remarks
 * - `loading`: chunks or buckets of the viewport are being read; what is loaded shows already.
 * - `ready`: everything of the viewport is loaded.
 * - `unavailable`: there is no live channel, as in a live demo; edits are shown and refused with the reason `offline`.
 *
 * @category Grid
 */
export type LiveLayerStatus = "loading" | "ready" | "unavailable";

/** A shared model with the number of hooks holding it. */
interface Shared {
  /** The model. */
  readonly model: LivePartsModel;
  /** How many hooks hold it. */
  holders: number;
  /** Withdraws the model's history source from the shell's undo keys. */
  readonly release: () => void;
  /** Stops following which tab of the person writes the document. */
  readonly unfollow: () => void;
}

/** The models by document store. */
const models = new WeakMap<DocumentStore, Shared>();

/** The changes to stored objects that the shared models of one document heard of, with who listens. */
interface ObjectChanges {
  /** How many changes there were; it only rises. */
  count: number;
  /** The listeners. */
  readonly listeners: Set<() => void>;
}

/** The changes to stored objects by document store; they outlive the models, so the count never falls back. */
const objectChanges = new WeakMap<DocumentStore, ObjectChanges>();

/** The changes of no document: none, ever. */
const NO_CHANGES: ObjectChanges = { count: 0, listeners: new Set() };

/**
 * Returns the changes to stored objects of a document, creating the record on first use.
 *
 * @param store - the document's store
 * @returns the record
 */
function objectChangesOf(store: DocumentStore): ObjectChanges {
  let changes = objectChanges.get(store);
  if (changes === undefined) {
    changes = { count: 0, listeners: new Set() };
    objectChanges.set(store, changes);
  }
  return changes;
}

/**
 * Returns how many changes to the stored objects of a document its live model heard of, without opening a live
 * stream: a view whose object layers are live counts every object operation, its own acknowledged ones included, and
 * every change made outside the live channel; a view without them counts none.
 *
 * @param store - the document's store, or `null` for none, which counts nothing
 * @returns the count, which only rises
 */
export function useObjectChanges(store: DocumentStore | null): number {
  const changes = store === null ? NO_CHANGES : objectChangesOf(store);
  const subscribe = useCallback(
    (listener: () => void) => {
      changes.listeners.add(listener);
      return () => {
        changes.listeners.delete(listener);
      };
    },
    [changes],
  );
  const read = useCallback(() => changes.count, [changes]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Keeps a live model refusing every edit while another tab of the person writes the document, as the document's
 * store says through its `ownership`, and taking edits again once this tab writes.
 *
 * @param store - the document's store
 * @param model - the live model of the same document
 * @returns a function that stops following
 */
function followWriter(store: DocumentStore, model: LivePartsModel): () => void {
  if (typeof store.getSnapshot !== "function" || typeof store.subscribe !== "function") {
    return () => undefined;
  }
  const follow = (): void => model.setReading(store.getSnapshot().ownership === "otherTab");
  follow();
  return store.subscribe(follow);
}

/**
 * Returns the shared model of a document, creating it on first use.
 *
 * @param store - the document's store
 * @param bridge - the host bridge
 * @returns the shared model
 */
function sharedModel(store: DocumentStore, bridge: HostBridge): Shared {
  let shared = models.get(store);
  if (shared === undefined) {
    const model = new LivePartsModel(bridge, store.projectId, store.documentId);
    const changes = objectChangesOf(store);
    model.onObjectChange(() => {
      changes.count += 1;
      for (const listener of [...changes.listeners]) {
        listener();
      }
    });
    shared = { model, holders: 0, release: registerHistorySource(store, model), unfollow: followWriter(store, model) };
    models.set(store, shared);
  }
  return shared;
}

/**
 * Holds a shared model while a hook is mounted; the last holder to let go closes it.
 *
 * @param store - the document's store
 * @param shared - the shared model
 * @returns a function that lets go of it
 */
function holdModel(store: DocumentStore, shared: Shared): () => void {
  shared.holders += 1;
  return () => {
    shared.holders -= 1;
    void Promise.resolve().then(() => {
      if (shared.holders === 0 && models.get(store) === shared) {
        models.delete(store);
        shared.unfollow();
        shared.release();
        shared.model.close();
      }
    });
  };
}

/**
 * Returns the shared model of the view's document and the version to render by.
 *
 * @param hook - the hook's name, for the error outside a view
 * @returns the model and its version
 */
function useModel(hook: string): { readonly model: LivePartsModel; readonly version: number } {
  const { scope, bridge } = useViewScope(hook);
  const store = scope.store;
  const holding = useMemo(() => sharedModel(store, bridge), [store, bridge]);
  useEffect(() => holdModel(store, holding), [store, holding]);
  const subscribe = useCallback((listener: () => void) => holding.model.subscribe(listener), [holding]);
  const read = useCallback(() => holding.model.version, [holding]);
  const version = useSyncExternalStore(subscribe, read, read);
  return { model: holding.model, version };
}

/**
 * What {@link useGrid} takes.
 *
 * @category Grid
 */
export interface GridOptions {
  /** The grid kind, as the module's declaration names it. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /**
   * The cells to keep loaded, such as the visible area with a margin; `null` loads nothing. Chunks once loaded stay
   * while the document is open.
   */
  readonly viewport: GridRegion | null;
  /**
   * Shows where someone painted over the person's cells: the action of the quiet notice. Without it, the notice has
   * no "Show" action.
   */
  readonly onShow?: (notice: PaintedOverNotice) => void;
  /**
   * Hears every operation of this layer the server refused, after the edit was taken back from what shows, so the
   * view can say why: the module's rule (`unknown-tile`, `out-of-bounds`, `unknown-layer`, `value-too-large`) or the
   * server's (`busy`, `too-large`, `read-only`, `not-found`, `closed`, and `offline` only without a live channel; with
   * one, an edit made offline waits for the connection however long it is away). Every refusal is told, the same
   * reason twice included, unlike {@link GridView.refused}, which keeps the last. The second argument names the refused cells. A
   * refusal that arrives after the hook let go of its layer, as when the layer was deleted, reaches
   * {@link useLiveRefusals} only.
   */
  readonly onRefused?: (reason: string, refused: LiveRefusal) => void;
}

/**
 * What {@link useGrid} returns.
 *
 * @category Grid
 */
export interface GridView {
  /** Where the layer stands. */
  readonly status: LiveLayerStatus;
  /** Rises with every change of the shown cells of any layer of the document; a dependency for drawing. */
  readonly version: number;
  /** The reason of the last refused edit, such as `out-of-bounds` or `read-only`, or `null`. */
  readonly refused: string | null;
  /**
   * Returns a shown cell.
   *
   * @param x - the column
   * @param y - the row
   * @returns the value, an unsigned 32-bit number; 0 where nothing is set or the chunk is not loaded yet
   */
  get(x: number, y: number): number;
  /**
   * Returns the shown cells of a loaded chunk of 32 by 32 cells, for drawing it whole.
   *
   * @param chunkX - the chunk's column, the cell column divided by 32 rounded down
   * @param chunkY - the chunk's row
   * @returns the cells row by row, which the caller must not change; `null` while the chunk is not loaded
   */
  chunk(chunkX: number, chunkY: number): Uint32Array | null;
  /**
   * Listens for chunks of this layer that changed, for a renderer that repaints only them.
   *
   * @param listener - called with the changed chunk keys `x,y`
   * @returns a function that stops listening
   */
  subscribeChunks(listener: (chunks: readonly string[]) => void): () => void;
  /**
   * Starts a stroke: its cells show at once and go to the others in slices; the whole stroke is one undo step.
   *
   * @param label - the words of the undo step, already translated, such as "Paint stroke"; the shell says them when the
   *   person undoes or redoes the stroke
   * @param tag - what the stroke does, as a lower-case word such as `erase`, `fill`, `paste` or `restore`; the stroke id
   *   starts with it, so the stroke journal and its readers can tell an erasure from a paint (`strokeTagOf`)
   * @returns the stroke; end it on pointer up
   */
  beginStroke(label?: string, tag?: string): GridStroke;
  /**
   * Paints cells as one stroke.
   *
   * @param cells - the cells
   * @param label - the words of the undo step
   */
  paint(cells: readonly GridCell[], label?: string): void;
  /**
   * Fills a rectangle with one value, as one undo step.
   *
   * @param region - the rectangle, at most 512 by 512 cells
   * @param value - the value
   * @param label - the words of the undo step
   * @param tag - what the stroke does, as a lower-case word such as `erase`, `fill`, `paste` or `restore`; the stroke id
   *   starts with it, so the stroke journal and its readers can tell an erasure from a paint (`strokeTagOf`)
   */
  fill(region: GridRegion, value: number, label?: string, tag?: string): void;
  /**
   * Clears a rectangle, as one undo step.
   *
   * @param region - the rectangle, at most 512 by 512 cells
   * @param label - the words of the undo step
   */
  clear(region: GridRegion, label?: string): void;
}

/**
 * Loads one grid layer of the view's document for a viewport and edits it live.
 *
 * @remarks
 * The document is a type stored in parts whose module declares the grid kind. Chunks of 32 by 32 cells are read for
 * the viewport as it moves; the others' edits arrive on the live channel and show at once. The person's own edits show
 * before the server confirms them and are sent as operations; per cell, the later write wins, so two people painting
 * the same cells end with the later stroke. When someone paints over cells the person painted in the last minutes,
 * a quiet notice says so once per stroke, with a "Show" action when `onShow` is given.
 *
 * Every grid and object hook of the document shares one undo history, which answers the shell's undo keys: undo
 * takes back only the person's own steps, and leaves cells alone that someone else painted since.
 *
 * @example
 * ```tsx
 * const ground = useGrid({ part: "tiles", layer: "ground", viewport: { x: 0, y: 0, width: 64, height: 48 } });
 * const onPointerDown = () => { stroke.current = ground.beginStroke(); };
 * const onPointerMove = (x: number, y: number) => stroke.current?.paint([[x, y, selectedTile]]);
 * const onPointerUp = () => { stroke.current?.end(); stroke.current = null; };
 * ```
 *
 * @param options - the layer, the viewport and the notice's action
 * @returns the layer
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useGrid(options: GridOptions): GridView {
  const { model, version } = useModel("useGrid");
  const { part, layer, viewport } = options;
  const holder = useRef(Symbol("useGrid"));
  const show = useRef(options.onShow);
  useEffect(() => {
    show.current = options.onShow;
  });
  const refuse = useRef(options.onRefused);
  useEffect(() => {
    refuse.current = options.onRefused;
  });
  const hasRefuse = options.onRefused !== undefined;
  useEffect(() => {
    if (!hasRefuse) {
      return undefined;
    }
    return model.onRefused((target, reason, refused) => {
      if (target === `${part}/${layer}`) {
        refuse.current?.(reason, refused);
      }
    });
  }, [model, hasRefuse, part, layer]);
  const hasShow = options.onShow !== undefined;
  useEffect(() => {
    const self = holder.current;
    model.setShow(self, hasShow ? (notice) => show.current?.(notice) : null);
    return () => model.setShow(self, null);
  }, [model, hasShow]);
  const regionKey = viewport === null ? "" : `${viewport.x},${viewport.y},${viewport.width},${viewport.height}`;
  useEffect(() => {
    const self = holder.current;
    const [x = 0, y = 0, width = 0, height = 0] = regionKey === "" ? [] : regionKey.split(",").map(Number);
    model.wantGrid(self, part, layer, regionKey === "" ? null : { x, y, width, height });
    return () => model.releaseGrid(self, part, layer);
  }, [model, part, layer, regionKey]);
  const status: LiveLayerStatus = !model.connected ? "unavailable" : model.gridLoading(part, layer) ? "loading" : "ready";
  const refused = model.refused;
  return useMemo(
    () => ({
      status,
      version,
      refused,
      get: (x: number, y: number) => model.cell(part, layer, x, y),
      chunk: (chunkX: number, chunkY: number) => model.chunk(part, layer, chunkX, chunkY),
      subscribeChunks: (listener: (chunks: readonly string[]) => void) =>
        model.subscribeChunks((target, chunks) => {
          if (target === `${part}/${layer}`) {
            listener(chunks);
          }
        }),
      beginStroke: (label?: string, tag?: string) => model.beginStroke(part, layer, label ?? null, tag ?? null),
      paint: (cells: readonly GridCell[], label?: string) => {
        const stroke = model.beginStroke(part, layer, label ?? null);
        stroke.paint(cells);
        stroke.end();
      },
      fill: (region: GridRegion, value: number, label?: string, tag?: string) => model.fill(part, layer, region, value, label ?? null, tag ?? null),
      clear: (region: GridRegion, label?: string) => model.fill(part, layer, region, 0, label ?? null, "erase"),
    }),
    [model, part, layer, status, version, refused],
  );
}

/**
 * What {@link useObjectSet} takes.
 *
 * @category Grid
 */
export interface ObjectSetOptions {
  /** The object kind, as the module's declaration names it. */
  readonly part: string;
  /** The layer. */
  readonly layer: string;
  /** The region to keep loaded, in the objects' units; `null` loads nothing. */
  readonly viewport: GridRegion | null;
  /**
   * Hears every operation of this layer the server refused, after the edit was taken back from what shows, so the
   * view can say why: the module's rule or stamp (`unknown-layer`, `locked`, `in-use` and the like) or the server's
   * (`exists`, `gone`, `invalid`, `busy`, `read-only`, `not-found`, `closed`, and `offline` only without a live
   * channel). Every refusal is told; the
   * second argument names the object the refused edit would have stored.
   */
  readonly onRefused?: (reason: string, refused: LiveRefusal) => void;
}

/**
 * What {@link useObjectSet} returns.
 *
 * @category Grid
 */
export interface ObjectSetView<O extends LiveObject> {
  /** Where the layer stands. */
  readonly status: LiveLayerStatus;
  /** Rises with every change of anything shown of the document. */
  readonly version: number;
  /** The reason of the last refused edit, or `null`. */
  readonly refused: string | null;
  /** The objects of the loaded buckets by id, the person's unconfirmed edits included. */
  readonly objects: ReadonlyMap<string, O>;
  /**
   * Creates an object.
   *
   * @param id - a new stable id, from `stableId()`
   * @param object - the object, its anchor as `x` and `y`
   * @param label - the words of the undo step, already translated, such as "Well placed"
   */
  create(id: string, object: O, label?: string): void;
  /**
   * Changes properties of an object; the later change of a property wins.
   *
   * @param id - the object's id
   * @param changes - the properties to set; `null` removes one
   * @param label - the words of the undo step
   */
  update(id: string, changes: Readonly<Record<string, LiveJson>>, label?: string): void;
  /**
   * Moves an object's anchor, into another bucket if it crosses a bucket line.
   *
   * @param id - the object's id
   * @param x - the new horizontal position
   * @param y - the new vertical position
   * @param label - the words of the undo step
   */
  move(id: string, x: number, y: number, label?: string): void;
  /**
   * Deletes an object.
   *
   * @param id - the object's id
   * @param label - the words of the undo step
   */
  remove(id: string, label?: string): void;
  /**
   * Edits several objects of this layer as one undo step with one label, such as moving a selection or pasting.
   *
   * @example
   * ```ts
   * pins.edit([
   *   { id: well, action: "move", value: { x: 160, y: 62 } },
   *   { id: gate, action: "move", value: { x: 192, y: 80 } },
   * ], "Moved 2 pins");
   * ```
   *
   * @param edits - the edits in order; an update, move or deletion of an object that is not shown is left out
   * @param label - the words of the undo step
   * @param tag - what the edits do, which starts the stroke id the history shows (`paste`, `delete`)
   * @returns how many edits were sent
   */
  edit(edits: readonly Omit<ObjectEditRequest, "part" | "layer">[], label?: string, tag?: string): number;
}

/**
 * Loads one layer of an object set of the view's document for a viewport and edits it live.
 *
 * @remarks
 * Objects are read in buckets of 512 by 512 units around the viewport. Every edit shows at once, goes to the others on
 * the live channel and shares the undo history of {@link useGrid}: undo takes back only properties that still hold the
 * person's own values.
 *
 * @example
 * ```tsx
 * const pins = useObjectSet<Pin>({ part: "pins", layer: "markers", viewport: { x: 0, y: 0, width: 2048, height: 1536 } });
 * pins.create(stableId(), { name: "Well", x: 140, y: 62 });
 * ```
 *
 * @typeParam O - the objects' shape
 * @param options - the layer and the viewport
 * @returns the layer
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useObjectSet<O extends LiveObject = LiveObject>(options: ObjectSetOptions): ObjectSetView<O> {
  const { model, version } = useModel("useObjectSet");
  const { part, layer, viewport } = options;
  const holder = useRef(Symbol("useObjectSet"));
  const refuse = useRef(options.onRefused);
  useEffect(() => {
    refuse.current = options.onRefused;
  });
  const hasRefuse = options.onRefused !== undefined;
  useEffect(() => {
    if (!hasRefuse) {
      return undefined;
    }
    return model.onRefused((target, reason, refused) => {
      if (target === `${part}/${layer}`) {
        refuse.current?.(reason, refused);
      }
    });
  }, [model, hasRefuse, part, layer]);
  const regionKey = viewport === null ? "" : `${viewport.x},${viewport.y},${viewport.width},${viewport.height}`;
  useEffect(() => {
    const self = holder.current;
    const [x = 0, y = 0, width = 0, height = 0] = regionKey === "" ? [] : regionKey.split(",").map(Number);
    model.wantObjects(self, part, layer, regionKey === "" ? null : { x, y, width, height });
    return () => model.releaseObjects(self, part, layer);
  }, [model, part, layer, regionKey]);
  const status: LiveLayerStatus = !model.connected ? "unavailable" : model.objectsLoading(part, layer) ? "loading" : "ready";
  const refused = model.refused;
  const objects = model.objectsOf(part, layer) as ReadonlyMap<string, O>;
  return useMemo(
    () => ({
      status,
      version,
      refused,
      objects,
      create: (id: string, object: O, label?: string) => model.editObject(part, layer, id, "create", object, label ?? null),
      update: (id: string, changes: Readonly<Record<string, LiveJson>>, label?: string) => model.editObject(part, layer, id, "update", changes, label ?? null),
      move: (id: string, x: number, y: number, label?: string) => model.editObject(part, layer, id, "move", { x, y }, label ?? null),
      remove: (id: string, label?: string) => model.editObject(part, layer, id, "delete", null, label ?? null),
      edit: (edits: readonly Omit<ObjectEditRequest, "part" | "layer">[], label?: string, tag?: string) =>
        model.editObjects(edits.map((edit) => ({ ...edit, part, layer })), label ?? null, tag ?? null),
    }),
    [model, part, layer, status, version, refused, objects],
  );
}

/**
 * Returns a function that edits objects of any layers of the view's document as one undo step with one label, for
 * edits that span layers, such as deleting a selection that holds objects of two layers.
 *
 * @remarks
 * The objects must be loaded by a {@link useObjectSet} of their layer for updates, moves and deletions; those that are
 * not shown are left out. Creations need no loaded layer.
 *
 * @example
 * ```ts
 * const edit = useObjectEdits();
 * edit([
 *   { part: "objects", layer: "doors", id: door, action: "delete" },
 *   { part: "objects", layer: "npcs", id: npc, action: "delete" },
 * ], "Deleted 2 objects", "delete");
 * ```
 *
 * @returns the function: it takes the edits, the label and an optional tag, and returns how many edits were sent
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useObjectEdits(): (edits: readonly ObjectEditRequest[], label?: string, tag?: string) => number {
  const { model } = useModel("useObjectEdits");
  return useCallback((edits: readonly ObjectEditRequest[], label?: string, tag?: string) => model.editObjects(edits, label ?? null, tag ?? null), [model]);
}

/**
 * Hears of changes to the view's document made outside the live channel: a save of the head or of parts, a restore,
 * an import. Live grids and object sets read their own chunks again by themselves; a view uses this hook for what it
 * holds besides them, such as re-reading the head when `@head` is named.
 *
 * @example
 * ```tsx
 * const parts = useDocumentParts();
 * useLiveResync((keys) => {
 *   if (keys === null || keys.includes("@head")) void parts.refresh();
 * });
 * ```
 *
 * @param listener - called with the changed keys, the head as `@head`, or `null` when anything may have changed
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useLiveResync(listener: (keys: readonly string[] | null) => void): void {
  const { model } = useModel("useLiveResync");
  const latest = useRef(listener);
  useEffect(() => {
    latest.current = listener;
  });
  useEffect(() => model.onResync((keys) => latest.current(keys)), [model]);
}

/**
 * Hears of every change the live channel brings to the view's document: cells painted and objects changed, by anyone,
 * this person included, and changes made outside the channel. A history list or a counter uses it to refresh.
 *
 * @param listener - called after each change; calls come often while someone paints, so debounce the work
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useLiveChanges(listener: () => void): void {
  const { model } = useModel("useLiveChanges");
  const latest = useRef(listener);
  useEffect(() => {
    latest.current = listener;
  });
  useEffect(() => {
    const stopChunks = model.subscribeChunks(() => latest.current());
    const stopObjects = model.onObjectChange(() => latest.current());
    return () => {
      stopChunks();
      stopObjects();
    };
  }, [model]);
}

/**
 * Returns the undo history the view's live grids and object sets share.
 *
 * @remarks
 * The shell's undo keys act on it already while a grid or object hook is mounted; a view uses this hook for its own
 * undo buttons and their state.
 *
 * @returns the history
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useLiveHistory(): DocumentHistory {
  const { model, version } = useModel("useLiveHistory");
  const canUndo = version >= 0 && model.canUndo;
  const canRedo = version >= 0 && model.canRedo;
  return useMemo(
    () => ({ canUndo, canRedo, undoLabel: model.undoLabel, redoLabel: model.redoLabel, undo: () => model.undo(), redo: () => model.redo() }),
    // The version changes with every step, and with it the labels.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [model, canUndo, canRedo, version],
  );
}

/**
 * Returns a function that records a step of the view's own in the person's undo history of the view's document, in
 * order with the strokes and object edits, so Ctrl/⌘+Z takes back whatever the person did last.
 *
 * @remarks
 * Use it for a change the view makes outside the live channel, such as a change of the document's head: make the
 * change, then record a step whose `revert` takes it back and returns the step that brings it back again. `revert`
 * should leave alone what someone else changed since, as the live edits' undo does.
 *
 * @example
 * ```tsx
 * const record = useLiveSteps();
 * const rename = (name: string): void => {
 *   const before = layer.name;
 *   setName(name);
 *   const step = (from: string, to: string): LiveStep => ({
 *     label: `Renamed ${to}`,
 *     revert: () => (setNameIf(to, from) ? step(to, from) : null),
 *   });
 *   record(step(before, name));
 * };
 * ```
 *
 * @returns the function: it takes the step, already done, and returns `false` when this tab only reads
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useLiveSteps(): (step: LiveStep) => boolean {
  const { model } = useModel("useLiveSteps");
  return useCallback((step: LiveStep) => model.recordStep(step), [model]);
}

/**
 * Hears every live operation of the view's document the server refused, whatever layer it wrote, with what was
 * refused.
 *
 * @remarks
 * The layer hooks' `onRefused` hears only while its layer's hook is mounted; a view that wants to hold what was
 * refused on a layer that went away meanwhile (another person deleted it) listens here.
 *
 * @param listener - called with the target `part/layer`, the reason and the refused cells or object
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useLiveRefusals(listener: (target: string, reason: string, refused: LiveRefusal) => void): void {
  const { model } = useModel("useLiveRefusals");
  const latest = useRef(listener);
  useEffect(() => {
    latest.current = listener;
  });
  useEffect(() => model.onRefused((target, reason, refused) => latest.current(target, reason, refused)), [model]);
}

/**
 * The person's late painting that somebody else's newer painting covers, with the two ways to decide it.
 *
 * @category Grid
 */
export interface CoveredPaintings {
  /** The covered painting by layer; the same array until something changes. */
  readonly paintings: readonly CoveredPainting[];
  /**
   * Paints the person's cells over the newer ones, as one undo step over all the layers given.
   *
   * @param paintings - the paintings to put on top
   * @param label - the words of the undo step
   * @returns `false` when nothing was painted: this tab only reads, or nothing is covered there any more
   */
  readonly putOnTop: (paintings: readonly CoveredPainting[], label?: string) => boolean;
  /**
   * Lets the newer painting stand, and forgets the person's.
   *
   * @param paintings - the paintings to let go
   */
  readonly letGo: (paintings: readonly CoveredPainting[]) => void;
}

/**
 * Returns what the person painted without a connection on cells that somebody else painted before it arrived.
 *
 * @remarks
 * Painting that arrives late never covers newer painting of somebody else: the server leaves those cells, stores the
 * rest, and the person who was offline decides about the cells left. They wait in the browser's storage under the
 * person's name until then, so a reload and the person's other tabs show them, and nobody else does. A view that lets
 * people paint shows them, with a way to their `region`.
 *
 * @example
 * ```tsx
 * function Late(): ReactElement | null {
 *   const { paintings, putOnTop, letGo } = useCoveredPaintings();
 *   const cells = paintings.reduce((sum, painting) => sum + painting.cells, 0);
 *   return cells === 0 ? null : (
 *     <p>
 *       {cells} cells were painted anew while you were offline.
 *       <button onClick={() => putOnTop(paintings)}>Put mine on top</button>
 *       <button onClick={() => letGo(paintings)}>Leave theirs</button>
 *     </p>
 *   );
 * }
 * ```
 *
 * @returns the covered painting and the decisions
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useCoveredPaintings(): CoveredPaintings {
  const { model, version } = useModel("useCoveredPaintings");
  // The model hands out the same array until something changes, so the version is what tells a new list.
  return useMemo(
    () => {
      const targets = (paintings: readonly CoveredPainting[]): string[] => paintings.map(({ part, layer }) => `${part}/${layer}`);
      return {
        paintings: model.covered(),
        putOnTop: (paintings, label) => model.paintCovered(targets(paintings), label ?? null),
        letGo: (paintings) => model.dropCovered(targets(paintings)),
      };
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [model, version],
  );
}

/**
 * The held object edits of the view's document, with the person's two ways to decide each.
 *
 * @category Grid
 */
export interface ObjectConflicts {
  /** The conflicts, oldest first. */
  readonly conflicts: readonly ObjectConflict[];
  /**
   * Stores the person's value of a conflict after all, as a new edit that names what they see now.
   *
   * @param id - the conflict's id
   * @returns `false` when it could not be sent: this tab only reads, or the object is not loaded
   */
  readonly keepMine: (id: string) => boolean;
  /**
   * Drops the person's value of a conflict; the object keeps the other one.
   *
   * @param id - the conflict's id
   * @returns `false` when this tab only reads or there is no such conflict
   */
  readonly takeTheirs: (id: string) => boolean;
}

/**
 * Returns the object edits of the view's document that the server refused over someone else's change, held for the
 * person to decide.
 *
 * @remarks
 * Two people who change the same field of an object, or delete an object the other changes, never write over each
 * other unseen: the later edit is held here, with the person's value and the value the object holds now, until the
 * person keeps theirs or takes the other. Held edits survive a reload of the tab. A view shows each where the field
 * is shown (an inspector) and lists the others; see {@link ObjectConflict} for the kinds.
 *
 * @example
 * ```tsx
 * function Conflicts(): ReactElement {
 *   const { conflicts, keepMine, takeTheirs } = useObjectConflicts();
 *   return (
 *     <ul>
 *       {conflicts.map((conflict) => (
 *         <li key={conflict.id}>
 *           {String(conflict.mine)} / {String(conflict.theirs)}
 *           <button onClick={() => keepMine(conflict.id)}>Keep mine</button>
 *           <button onClick={() => takeTheirs(conflict.id)}>Take theirs</button>
 *         </li>
 *       ))}
 *     </ul>
 *   );
 * }
 * ```
 *
 * @returns the conflicts and the decisions
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useObjectConflicts(): ObjectConflicts {
  const { model, version } = useModel("useObjectConflicts");
  // The model hands out the same array until something changes, so the version is what tells a new list.
  return useMemo(
    () => ({ conflicts: model.conflicts(), keepMine: (id: string) => model.keepMine(id), takeTheirs: (id: string) => model.takeTheirs(id) }),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [model, version],
  );
}

/**
 * Listens for values of the person that another person's decision replaced in the view's document: someone kept
 * their own value over the person's, or stored a typed value over a field that showed the person's value as changed
 * meanwhile.
 *
 * @remarks
 * A view tells the person what was replaced and by whom, and offers {@link ObjectReplaced.undo}, which puts the value
 * back as a new edit; if someone changed the place once more meanwhile, that edit is held as a conflict, never forced.
 * An edit that decides against another value is one whose stroke tag is `DECISION_TAG`, as
 * `useObjectEdits()(edits, label, DECISION_TAG)` sends it.
 *
 * @example
 * ```tsx
 * const toast = useToast();
 * useObjectReplaced((replaced) =>
 *   toast({ kind: "info", message: `${replaced.by.displayName} replaced your value`, action: { label: "Undo", run: () => void replaced.undo() } }),
 * );
 * ```
 *
 * @param listener - called once per replaced place
 * @throws Error if called outside a module view
 * @category Grid
 */
export function useObjectReplaced(listener: (replaced: ObjectReplaced) => void): void {
  const { model } = useModel("useObjectReplaced");
  const latest = useRef(listener);
  useEffect(() => {
    latest.current = listener;
  });
  useEffect(() => model.onReplaced((replaced) => latest.current(replaced)), [model]);
}
