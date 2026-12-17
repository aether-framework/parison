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
 * The map's stroke history in the dock: who painted, erased, filled, pasted, cut, deleted, undid or restored how many
 * cells on which layer, and when, newest first and updated as strokes arrive; "Show" marks the stroke's cells, and an
 * editor can restore the area as it was before a stroke.
 *
 * @remarks
 * A restore is exact and kind to later work: it reads the stroke's cells by the document versions the journal
 * recorded (never a time), and writes each cell back only where it still holds what the stroke left, so whatever
 * anyone painted since stays. The cells it would write are shown on the map before the person agrees; the restore
 * goes out as a live stroke of its own, tagged `restore`, so it is in the history, reaches everyone at once, gives
 * the people painted over the usual notice, and is undone with Undo.
 *
 * @packageDocumentation
 */

import { strokeTagOf, useConfirm, useLanguage, useLiveChanges, usePermissions, useStrokeHistory, useToast } from "@parison/module-sdk";
import type { LiveStroke, StrokeCellsRefusal } from "@parison/module-sdk";
import { relativeTime } from "@parison/ui";
import { History, RefreshCw } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import type { MapT } from "../messages.ts";
import { walkLayers } from "../model/head.ts";
import type { MapHeadJson } from "../model/head.ts";
import { useMapView } from "../view/context.ts";
import { layerName } from "../view/inspector/describe.ts";
import { lockOf } from "./headEdits.ts";
import { restorePlan } from "./restore.ts";
import { chunkOrder } from "./shapes.ts";
import { showBox, useEditingState } from "./useEditing.ts";

/** How long the list waits after the last live change before it reads the newest page again, in milliseconds. */
const REFRESH_AFTER = 800;

/** How long a restore waits for the chunks of its area to load, in milliseconds. */
const LOAD_WAIT = 4000;

/** The words of each reason a stroke's cells could not be read. */
const REFUSAL_WORDS = {
  "too-old": "edit.history.tooOld",
  "too-large": "edit.history.tooLarge",
  busy: "edit.history.busy",
  none: "edit.history.cannot",
  failed: "edit.history.failed2",
  unavailable: "edit.history.cannot",
} as const satisfies Record<StrokeCellsRefusal, string>;

/**
 * Waits until a condition holds after the layer's chunks changed, or a few seconds passed.
 *
 * @param grid - the layer's cells
 * @param ready - the condition
 * @returns a promise that resolves when the condition holds or the wait ends
 */
function loaded(grid: { subscribeChunks(listener: () => void): () => void }, ready: () => boolean): Promise<void> {
  return new Promise((resolve) => {
    let done = false;
    const finish = (): void => {
      if (!done) {
        done = true;
        stop();
        clearTimeout(timer);
        resolve();
      }
    };
    const stop = grid.subscribeChunks(() => {
      if (ready()) {
        finish();
      }
    });
    const timer = setTimeout(finish, LOAD_WAIT);
  });
}

/** The words a stroke's tag gives it, by tag; strokes without a tag are told by their kind. */
const TAG_WORDS = {
  erase: "erased",
  cut: "cut",
  delete: "deleted",
  fill: "fill",
  paste: "pasted",
  undo: "undone",
  redo: "redone",
  restore: "restored",
} as const;

/**
 * Returns the words of a stroke.
 *
 * @param t - the strings
 * @param head - the map's head, for the layer's name
 * @param stroke - the stroke
 * @returns the sentence, such as "Mira erased 12 cells on Ground"
 */
export function strokeWords(t: MapT, head: MapHeadJson, stroke: LiveStroke): string {
  const layerId = stroke.target.slice(stroke.target.indexOf("/") + 1);
  const layer = walkLayers(head.layers).find((entry) => entry.layer.id === layerId)?.layer;
  const values = {
    person: stroke.user === null || stroke.user.displayName === "" ? (stroke.user?.username ?? t("edit.history.someone")) : stroke.user.displayName,
    count: stroke.count,
    layer: layer === undefined ? layerId : layerName(t, layer),
  };
  const tag = strokeTagOf(stroke.stroke);
  const word = tag !== null && tag in TAG_WORDS ? TAG_WORDS[tag as keyof typeof TAG_WORDS] : null;
  if (word !== null && ["paint", "fill", "clear"].includes(stroke.kind)) {
    return t(`edit.history.${word}`, values);
  }
  switch (stroke.kind) {
    case "paint":
      return t("edit.history.paint", values);
    case "fill":
      return t("edit.history.fill", values);
    case "clear":
      return t("edit.history.erased", values);
    default:
      return t("edit.history.objects", values);
  }
}

/**
 * The history panel.
 *
 * @param props - whether the tab shows, so nothing is read while it is hidden
 * @returns the panel
 */
export function HistoryPanel({ active }: { readonly active: boolean }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { head, stage, content, shown } = useMapView();
  const editing = useEditingState();
  const permissions = usePermissions();
  const history = useStrokeHistory({ enabled: active });
  const confirm = useConfirm();
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);
  const refreshTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const refresh = history.refresh;

  // Strokes arrive live: the newest page is read again shortly after the last change, while the tab shows.
  useLiveChanges(() => {
    if (!active) {
      return;
    }
    if (refreshTimer.current !== null) {
      clearTimeout(refreshTimer.current);
    }
    refreshTimer.current = setTimeout(() => {
      refreshTimer.current = null;
      refresh();
    }, REFRESH_AFTER);
  });
  useEffect(
    () => () => {
      if (refreshTimer.current !== null) {
        clearTimeout(refreshTimer.current);
      }
    },
    [],
  );

  const boxOf = (stroke: LiveStroke): { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number } => ({
    x0: stroke.box.x,
    y0: stroke.box.y,
    x1: stroke.box.x + stroke.box.width - 1,
    y1: stroke.box.y + stroke.box.height - 1,
  });

  const show = async (stroke: LiveStroke): Promise<void> => {
    const cells = await history.cells(stroke.id);
    const marked: { x: number; y: number }[] = [];
    for (let index = 0; "cells" in cells && index + 3 < cells.cells.length; index += 4) {
      marked.push({ x: cells.cells[index] ?? 0, y: cells.cells[index + 1] ?? 0 });
    }
    showBox(stage, boxOf(stroke), marked);
  };

  const restore = async (stroke: LiveStroke, words: string): Promise<void> => {
    setBusy(stroke.id);
    try {
      const found = await history.cells(stroke.id);
      if ("refused" in found) {
        toast({ kind: "error", message: t(REFUSAL_WORDS[found.refused]) });
        return;
      }
      const layerId = found.target.slice(found.target.indexOf("/") + 1);
      const lock = lockOf(head, layerId);
      const name = lock === null ? layerId : layerName(t, lock.layer);
      if (lock === null || !shown.has(layerId) || lock.lockedBy !== null) {
        toast({ kind: "error", message: lock !== null && lock.lockedBy !== null ? t("edit.layer.locked", { layer: name }) : t("edit.layer.hidden", { layer: name }) });
        return;
      }
      const grid = content.cells(layerId);
      const writer = grid.writer();
      // The area comes into view first: its chunks load there, so no cell is judged before its value is known.
      showBox(stage, boxOf(stroke));
      let plan = restorePlan(found.cells, (x, y) => grid.cell(x, y));
      if (plan.unknown > 0) {
        await loaded(grid, () => restorePlan(found.cells, (x, y) => grid.cell(x, y)).unknown === 0);
        plan = restorePlan(found.cells, (x, y) => grid.cell(x, y));
      }
      if (plan.unknown > 0) {
        toast({ kind: "error", message: t("edit.history.notLoaded") });
        return;
      }
      if (plan.back.length === 0 || writer === null) {
        toast({ kind: "info", message: t("edit.history.nothing") });
        return;
      }
      // The cells shown on the map, beside the dialog, before anything is written.
      stage.plate.setPreview({ cells: plan.back, mode: "paint", anchor: null });
      showBox(stage, boxOf(stroke), plan.back.map(([x, y]) => ({ x, y })));
      // The dialog sits in the middle of the view; the area moves to its upper part, so both are seen at once.
      const seen = stage.visibleRect();
      if (seen !== null) {
        stage.centerOn({ x: seen.x + seen.width / 2, y: seen.y + seen.height * 0.8 });
      }
      const agreed = await confirm({
        title: t("edit.history.restoreTitle"),
        description: words,
        consequence:
          plan.kept === 0
            ? t("edit.history.restoreText", { count: plan.back.length })
            : `${t("edit.history.restoreText", { count: plan.back.length })} ${t("edit.history.restoreKept", { count: plan.kept })}`,
        confirmLabel: t("edit.history.restoreConfirm", { count: plan.back.length }),
        // A restore is undone like any stroke, so it is no destructive step.
        destructive: false,
      });
      stage.plate.setPreview(null);
      stage.plate.setFlash(null);
      if (!agreed) {
        return;
      }
      // The same rule as Undo, at the moment of writing: anything painted while the dialog was open stays.
      const now = restorePlan(found.cells, (x, y) => grid.cell(x, y));
      const back = now.back;
      if (back.length === 0) {
        toast({ kind: "info", message: t("edit.history.nothing") });
        return;
      }
      const label = t("edit.done.restored", { count: back.length, layer: name });
      const written = writer.beginStroke(label, "restore");
      written.paint(chunkOrder(back));
      written.end(label);
      editing.announce(label);
      toast({ kind: "success", message: label });
      refresh();
    } finally {
      setBusy(null);
    }
  };

  if (history.status === "unavailable") {
    return <p className="px-3 py-4 text-ui text-text-secondary">{t("edit.history.unavailable")}</p>;
  }
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex items-center gap-2 border-b border-border/70 px-3 py-1.5">
        <History aria-hidden className="size-4 text-text-secondary" />
        <h3 className="min-w-0 flex-1 truncate text-ui font-medium text-foreground">{t("edit.history.label")}</h3>
        <button
          type="button"
          onClick={refresh}
          className="inline-flex h-7 items-center gap-1.5 rounded-[7px] px-1.5 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-3.5"
        >
          <RefreshCw aria-hidden />
          {t("edit.history.refresh")}
        </button>
      </div>
      {history.status === "loading" || history.status === "off" ? (
        <p className="px-3 py-4 text-ui text-text-secondary" aria-busy="true">
          {t("edit.history.loading")}
        </p>
      ) : history.status === "failed" ? (
        <div className="flex flex-col items-start gap-2 px-3 py-4">
          <p className="text-ui text-text-secondary">{t("edit.history.failed")}</p>
          <button type="button" onClick={refresh} className="text-ui text-accent-text underline-offset-2 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
            {t("edit.history.retry")}
          </button>
        </div>
      ) : history.strokes.length === 0 ? (
        <p className="max-w-[48ch] px-3 py-4 text-ui text-text-secondary">{t("edit.history.empty")}</p>
      ) : (
        <ol aria-label={t("edit.history.label")} className="relative min-h-0 flex-1 overflow-y-auto py-1">
          {history.strokes.map((stroke) => {
            const words = strokeWords(t, head, stroke);
            const box = boxOf(stroke);
            const near = t("edit.history.near", { x: Math.round((box.x0 + box.x1) / 2), y: Math.round((box.y0 + box.y1) / 2) });
            const cells = stroke.target.startsWith("tiles/") || stroke.target.startsWith("data/");
            const tag = strokeTagOf(stroke.stroke);
            return (
              <li key={stroke.id} className="flex flex-col gap-1 border-b border-border/40 px-3 py-2 last:border-b-0">
                <p className="text-ui text-foreground">{words}</p>
                <p className="flex flex-wrap items-center gap-x-2 text-caption text-text-secondary">
                  <time dateTime={stroke.at} title={stroke.at}>
                    {relativeTime(stroke.at, language)}
                  </time>
                  {cells ? <span className="figures">{near}</span> : null}
                </p>
                {cells ? (
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      aria-label={t("edit.history.showLabel", { what: words })}
                      onClick={() => void show(stroke)}
                      className="inline-flex h-7 items-center rounded-[7px] px-2 text-caption text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                    >
                      {t("edit.history.show")}
                    </button>
                    {permissions.canEdit && tag !== "restore" ? (
                      <button
                        type="button"
                        aria-label={t("edit.history.restoreLabel", { what: words })}
                        disabled={busy !== null}
                        onClick={() => void restore(stroke, words)}
                        className="inline-flex h-7 items-center rounded-[7px] px-2 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50"
                      >
                        {t("edit.history.restore")}
                      </button>
                    ) : null}
                  </div>
                ) : null}
              </li>
            );
          })}
          {history.hasMore ? (
            <li className="px-3 py-2">
              <button
                type="button"
                disabled={history.loadingMore}
                onClick={history.more}
                className="text-caption text-accent-text underline-offset-2 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50"
              >
                {t("edit.history.more")}
              </button>
            </li>
          ) : null}
        </ol>
      )}
    </div>
  );
}
