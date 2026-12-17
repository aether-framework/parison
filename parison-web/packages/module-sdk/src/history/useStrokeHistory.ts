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
 * The stroke journal of a document edited live, read page by page.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useState } from "react";

import { useViewScope } from "../host/bridge-helpers.ts";
import type { LiveStroke, StrokeCells, StrokeCellsRefusal } from "./types.ts";

/**
 * What {@link useStrokeHistory} gives.
 *
 * @category History
 */
export interface StrokeHistoryView {
  /**
   * Whether there is an answer: `loading` while the first page is on its way, `ready` once it is there, `failed` when
   * it could not be read (`refresh` tries again), `unavailable` on a host without a stroke journal, `off` while the
   * hook is not enabled.
   */
  readonly status: "loading" | "ready" | "failed" | "unavailable" | "off";
  /** The strokes read so far, newest first. */
  readonly strokes: readonly LiveStroke[];
  /** Whether an older page may follow. */
  readonly hasMore: boolean;
  /** Whether an older page is being read. */
  readonly loadingMore: boolean;
  /** Reads the next older page. */
  readonly more: () => void;
  /** Reads the newest page again, replacing what was read; the strokes shown stay until it arrives. */
  readonly refresh: () => void;
  /**
   * Reads the cells a grid stroke changed, before and after it.
   *
   * @param strokeId - the stroke's journal entry id
   * @returns a promise of the cells, or of the reason they could not be read
   */
  readonly cells: (strokeId: string) => Promise<StrokeCells | { readonly refused: StrokeCellsRefusal }>;
}

/**
 * Reads the stroke journal of the view's document: who painted, filled, cleared or changed objects, where and when,
 * newest first.
 *
 * @remarks
 * The first page is read when the hook is enabled and again on `refresh`; nothing is read while it is off, so a panel
 * that is not shown costs nothing. A host without a stroke journal reports `unavailable`.
 *
 * @example
 * ```tsx
 * const history = useStrokeHistory({ enabled: panelOpen });
 * history.strokes.map((stroke) => <li key={stroke.id}>{stroke.user?.displayName} · {stroke.count}</li>);
 * ```
 *
 * @param options - whether it reads, and the page size (1 to 1000, 50 by default)
 * @returns the view of the journal
 * @category History
 */
export function useStrokeHistory(options: { readonly enabled?: boolean; readonly pageSize?: number } = {}): StrokeHistoryView {
  const { scope, bridge } = useViewScope("useStrokeHistory");
  const projectId = scope.context.project.id;
  const documentId = scope.context.document.id;
  const enabled = options.enabled ?? true;
  const pageSize = Math.max(1, Math.min(1000, Math.floor(options.pageSize ?? 50)));
  const available = typeof bridge.readStrokes === "function";
  const [state, setState] = useState<{ readonly key: string; readonly strokes: readonly LiveStroke[]; readonly hasMore: boolean; readonly failed: boolean } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [cursor, setCursor] = useState<string | null>(null);
  const key = `${projectId}/${documentId}`;

  useEffect(() => {
    if (!enabled || !available) {
      return undefined;
    }
    const controller = new AbortController();
    bridge.readStrokes?.(projectId, documentId, { limit: pageSize }, controller.signal).then(
      (strokes) => {
        if (!controller.signal.aborted) {
          setState({ key, strokes, hasMore: strokes.length >= pageSize, failed: false });
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setState((current) => (current !== null && current.key === key ? { ...current, failed: true } : { key, strokes: [], hasMore: false, failed: true }));
        }
      },
    );
    return () => controller.abort();
  }, [bridge, projectId, documentId, key, enabled, available, pageSize, attempt]);

  useEffect(() => {
    if (cursor === null || !available) {
      return undefined;
    }
    const controller = new AbortController();
    bridge.readStrokes?.(projectId, documentId, { limit: pageSize, before: cursor }, controller.signal).then(
      (older) => {
        if (!controller.signal.aborted) {
          setState((current) =>
            current === null || current.key !== key ? current : { ...current, strokes: [...current.strokes, ...older.filter((stroke) => !current.strokes.some((known) => known.id === stroke.id))], hasMore: older.length >= pageSize },
          );
          setCursor(null);
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setCursor(null);
        }
      },
    );
    return () => controller.abort();
  }, [bridge, projectId, documentId, key, cursor, available, pageSize]);

  const current = state !== null && state.key === key ? state : null;
  const more = useCallback(() => {
    const last = current?.strokes.at(-1);
    if (last !== undefined && current?.hasMore === true) {
      setCursor(last.id);
    }
  }, [current]);
  const refresh = useCallback(() => setAttempt((count) => count + 1), []);
  const cells = useCallback(
    async (strokeId: string): Promise<StrokeCells | { readonly refused: StrokeCellsRefusal }> => {
      if (typeof bridge.readStrokeCells !== "function") {
        return { refused: "unavailable" };
      }
      try {
        return await bridge.readStrokeCells(projectId, documentId, strokeId);
      } catch (error) {
        const status = typeof error === "object" && error !== null && "status" in error ? (error as { readonly status: unknown }).status : null;
        const refused: StrokeCellsRefusal = status === 410 ? "too-old" : status === 422 ? "too-large" : status === 429 ? "busy" : status === 409 ? "none" : "failed";
        return { refused };
      }
    },
    [bridge, projectId, documentId],
  );
  return useMemo(() => {
    const status: StrokeHistoryView["status"] = !available
      ? "unavailable"
      : !enabled
        ? "off"
        : current === null
          ? "loading"
          : current.failed && current.strokes.length === 0
            ? "failed"
            : "ready";
    return { status, strokes: current?.strokes ?? [], hasMore: current?.hasMore ?? false, loadingMore: cursor !== null, more, refresh, cells };
  }, [available, enabled, current, cursor, more, refresh, cells]);
}
