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
 * History sources: a view's own undo history that answers the shell's undo keys in place of the document store's.
 *
 * @packageDocumentation
 */

import { useEffect, useRef } from "react";

import type { DocumentHistory } from "../../contracts/document.ts";
import type { DocumentStore } from "../../contracts/host.ts";
import { useViewScope } from "../../host/bridge-helpers.ts";

/**
 * A view's own undo history, such as the strokes of a live grid.
 *
 * @remarks
 * The shell reads `canUndo` and `canRedo` when it asks, and calls `undo` and `redo` for Ctrl/⌘+Z, Shift+Ctrl/⌘+Z and
 * Ctrl+Y on the document's panel. The values may change between calls; the shell holds no copy.
 *
 * @category History
 */
export type HistorySource = DocumentHistory;

/** The registered sources per document store, newest last; shared through the global symbol registry. */
const SOURCES_KEY = Symbol.for("parison.sdk.historySources");

/**
 * Returns the table of registered sources, creating it once per page.
 *
 * @returns the sources per document store
 */
function sources(): WeakMap<DocumentStore, HistorySource[]> {
  const holder = globalThis as unknown as Record<symbol, WeakMap<DocumentStore, HistorySource[]> | undefined>;
  let table = holder[SOURCES_KEY];
  if (table === undefined) {
    table = new WeakMap();
    holder[SOURCES_KEY] = table;
  }
  return table;
}

/**
 * Registers a history source for a document until the returned function is called.
 *
 * @param store - the document's store
 * @param source - the source
 * @returns a function that withdraws the source; calling it twice does nothing
 */
export function registerHistorySource(store: DocumentStore, source: HistorySource): () => void {
  const table = sources();
  const list = table.get(store) ?? [];
  list.push(source);
  table.set(store, list);
  let active = true;
  return () => {
    if (!active) {
      return;
    }
    active = false;
    const index = list.indexOf(source);
    if (index >= 0) {
      list.splice(index, 1);
    }
  };
}

/**
 * Returns the history the shell's undo keys act on for a document: the newest registered source, or `null` when the
 * document store's own history applies.
 *
 * @param store - the document's store
 * @returns the source, or `null`
 */
export function activeHistorySource(store: DocumentStore): HistorySource | null {
  const list = sources().get(store);
  return list === undefined || list.length === 0 ? null : (list[list.length - 1] ?? null);
}

/**
 * Returns the history an undo or a redo of the shell acts on: the view's own while it has a step in that direction,
 * else the document store's, so edits made through the store in the same view stay undoable.
 *
 * @param store - the document's store
 * @param own - the store's own history
 * @param redo - whether the shell redoes
 * @returns the history to act on
 */
export function historyToUse(store: DocumentStore, own: DocumentHistory, redo: boolean): DocumentHistory {
  const source = activeHistorySource(store);
  return source !== null && (redo ? source.canRedo : source.canUndo) ? source : own;
}

/**
 * Lets the view's own history answer the shell's undo keys while the component is mounted.
 *
 * @remarks
 * Without it the shell's Ctrl/⌘+Z undoes the document store's changes, which a view that edits through its own
 * channel, such as live operations, never makes. While the source has nothing to undo or redo, the keys fall back to
 * the store's history. The latest source is always the one called, so it may be a new object
 * on each render. Give it `undoLabel` and `redoLabel`, the words of the step an undo or a redo acts on, and the shell says
 * them when the person undoes or redoes. Pass `null` to register nothing. When several mounted views register one, the one registered last
 * answers. The live grid and object set hooks register their shared history themselves.
 *
 * @example
 * ```tsx
 * const history = useMyCanvasHistory();
 * useHistorySource({ canUndo: history.canUndo, canRedo: history.canRedo, undoLabel: history.nextLabel, undo: history.undo, redo: history.redo });
 * ```
 *
 * @param source - the history, or `null`
 * @throws Error if called outside a module view
 * @category History
 */
export function useHistorySource(source: HistorySource | null): void {
  const { scope } = useViewScope("useHistorySource");
  const latest = useRef(source);
  useEffect(() => {
    latest.current = source;
  });
  const present = source !== null;
  useEffect(() => {
    if (!present) {
      return undefined;
    }
    return registerHistorySource(scope.store, {
      get canUndo() {
        return latest.current?.canUndo ?? false;
      },
      get canRedo() {
        return latest.current?.canRedo ?? false;
      },
      get undoLabel() {
        return latest.current?.undoLabel ?? null;
      },
      get redoLabel() {
        return latest.current?.redoLabel ?? null;
      },
      undo: () => latest.current?.undo() ?? false,
      redo: () => latest.current?.redo() ?? false,
    });
  }, [scope.store, present]);
}
