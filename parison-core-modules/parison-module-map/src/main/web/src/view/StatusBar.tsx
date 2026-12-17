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
 * The map view's status bar: the cell under the pointer or the cursor with its topmost tile, whether the view is
 * still drawing or animations run slower, the pause control of tile animations, and the zoom.
 *
 * @packageDocumentation
 */

import { IconButton } from "@parison/ui";
import { CircleAlert, Gauge, Maximize, Minus, MousePointer2, PanelsTopLeft, Pause, Play, Plus, SquareDashed } from "lucide-react";
import { useMemo, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { QUALITY_LADDER } from "../render/quality.ts";
import { isBuiltInObjectTool, isContributedTool } from "../edit/objects/session.ts";
import { ContributedStatus, useMapExtensions } from "../extend/useMapExtensions.tsx";
import { isEditTool } from "../edit/session.ts";
import type { EditTool } from "../edit/session.ts";
import { stampSize } from "../edit/stamp.ts";
import { useEditingState } from "../edit/useEditing.ts";
import { useMapComments } from "../comments/useMapComments.tsx";
import { zoomPercent } from "./canvas/camera.ts";
import { useMapView } from "./context.ts";
import { cellContent, layerName, tileWords } from "./inspector/describe.ts";
import { GestureLine } from "./toolHelp.tsx";
import { useMapWriter } from "./inspector/writer.ts";

/** The label of the best quality step, which says nothing to people. */
const BEST_QUALITY = `${String(QUALITY_LADDER[0]?.allowance ?? 3)}ms@${String(QUALITY_LADDER[0]?.stretch ?? 1)}x`;

/** The tools that paint with the stamp, and so need a tile picked first. */
const STAMP_TOOLS: ReadonlySet<EditTool> = new Set<EditTool>(["stamp", "bucket", "shape", "line", "circle"]);

/**
 * The status bar.
 *
 * @returns the bar
 */
export function StatusBar(): ReactElement {
  const t = messages.useT();
  const { stage, head, tilesets, content, shown } = useMapView();
  const status = useSyncExternalStore(stage.subscribe, stage.status, stage.status);
  const cell = status.hover ?? status.cursor;
  const { geometry } = useMapView();
  const extensions = useMapExtensions();
  const overlayWords = useMemo(() => {
    if (cell === null || extensions === null) {
      return null;
    }
    const rect = geometry.cellRect(cell.x, cell.y);
    const words = extensions.wordsAt({ x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 });
    return words.length === 0 ? null : words.join(" · ");
    // The overlays' words change with their data, which redraws the view and this bar with it.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cell, extensions, geometry, status]);
  const top = useMemo(() => {
    if (cell === null) {
      return null;
    }
    const found = cellContent(head, tilesets, cell, (id) => content.cells(id), shown, [], () => undefined);
    const first = found.layers[0];
    if (first === undefined) {
      return t("status.empty");
    }
    return first.kind === "tiles"
      ? t("status.tile", { layer: layerName(t, first.layer), tile: tileWords(t, first.tile) })
      : t("status.tile", { layer: layerName(t, first.layer), tile: first.name ?? t("data.unnamed", { value: first.value }) });
  }, [cell, head, tilesets, content, shown, t]);
  const editing = useEditingState();
  const comments = useMapComments();
  const { writer } = useMapWriter();
  // What the tool does, so nobody has to guess: a gesture in progress or a keyboard user gets a sentence for that
  // moment; otherwise the line names what a click, a drag, each key and the right button do with the tool.
  const objectSession = editing.objects.session;
  const contributedTool = isContributedTool(editing.tool) ? extensions?.tools.find((entry) => entry.name === editing.tool) : undefined;
  const sentence = isContributedTool(editing.tool)
    ? editing.enabled
      ? (extensions?.hint ?? (contributedTool === undefined ? null : t("extend.tools.hint", { tool: contributedTool.title, module: contributedTool.module })))
      : null
    : isBuiltInObjectTool(editing.tool)
      ? !editing.enabled
        ? null
        : objectSession.vertexMode
          ? t("objectEdit.hints.vertices")
          : objectSession.corner !== null
            ? t("objectEdit.hints.corner")
            : objectSession.path.length > 0
              ? t("objectEdit.hints.path")
              : editing.input === "keyboard"
                ? t(`objectEdit.keyHints.${editing.tool}`)
                : null
      : editing.picking
        ? t("edit.hints.picking")
        : editing.session.pending !== null && isEditTool(editing.tool)
          ? editing.input === "keyboard"
            ? t("edit.hints.pendingKeys")
            : t("edit.hints.pending")
          : isEditTool(editing.tool) && STAMP_TOOLS.has(editing.tool) && stampSize(editing.stamp) === 0
            ? t("edit.area.noStamp")
          : editing.input === "keyboard" && isEditTool(editing.tool)
            ? t(`edit.keyHints.${editing.tool}`)
            : null;
  const percent = zoomPercent(status.zoom);
  const slowed = status.quality !== "" && status.quality !== BEST_QUALITY;

  return (
    <div className="flex h-8 shrink-0 items-center gap-3 border-t border-border/70 px-2 text-caption text-text-secondary">
      <div className="flex min-w-0 flex-1 items-center gap-3">
        {cell === null ? null : (
          <span className="inline-flex shrink-0 items-center gap-1.5 text-foreground" title={status.hover === null ? t("status.cursorCell") : t("status.pointerCell")}>
            {status.hover === null ? <SquareDashed aria-hidden className="size-3.5 text-text-secondary" /> : <MousePointer2 aria-hidden className="size-3.5 text-text-secondary" />}
            <span className="sr-only">{status.hover === null ? t("status.cursorCell") : t("status.pointerCell")}: </span>
            <span className="figures" data-cell="">{t("status.cell", { x: cell.x, y: cell.y })}</span>
          </span>
        )}
        {editing.refusal === null && writer === "opening" ? (
          // The editing tools come back on their own once the latest state is read.
          <span className="truncate text-foreground">{t("map.loading")}</span>
        ) : editing.refusal === null && writer !== "here" ? (
          // Why the editing tools are missing in this tab, where the tool's hint would be.
          <span className="inline-flex min-w-0 items-center gap-1.5 text-foreground" data-other-tab="">
            <PanelsTopLeft aria-hidden className="size-3.5 shrink-0 text-text-secondary" />
            <span className="truncate" title={writer === "takingOver" ? t("tools.takingOver") : t("tools.otherTab")}>
              {writer === "takingOver" ? t("tools.takingOver") : t("tools.otherTab")}
            </span>
          </span>
        ) : editing.refusal !== null ? (
          <span className="inline-flex min-w-0 items-center gap-1.5 text-foreground" data-refusal="">
            <CircleAlert aria-hidden className="size-3.5 shrink-0 text-text-secondary" />
            <span className="truncate" title={editing.refusal}>{editing.refusal}</span>
          </span>
        ) : (
          <>
            {overlayWords === null ? (top === null ? null : <span className="hidden max-w-64 min-w-0 shrink truncate xl:inline" title={top}>{top}</span>) : <span className="min-w-0 shrink truncate text-foreground" data-overlay-words="">{overlayWords}</span>}
            <ContributedStatus cell={cell} />
            {sentence === null ? <GestureLine tool={editing.tool} veiled={comments?.veiled === true} /> : <span className="min-w-0 flex-1 truncate" data-hint="" title={sentence}>{sentence}</span>}
          </>
        )}
      </div>
      {status.drawing ? <span className="hidden shrink-0 sm:inline">{t("status.drawing")}</span> : null}
      {/* Quiet at rest: an icon with a short word, its reason on hover, and no stop of the Tab key. */}
      <span
        className={slowed && status.animated ? "hidden shrink-0 items-center gap-1 md:inline-flex" : "sr-only"}
        title={slowed ? t("status.slowedHint") : undefined}
        data-quality={status.quality}
      >
        {slowed && status.animated ? (
          <>
            <Gauge aria-hidden className="size-3.5" />
            {t("status.slowed")}
          </>
        ) : null}
      </span>
      <div className="flex shrink-0 items-center gap-1">
        <button
          type="button"
          onClick={() => stage.setPlaying(!status.playing)}
          className="inline-flex h-7 items-center gap-1.5 rounded-[7px] px-2 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
          title={`${status.playing ? t("status.pause") : t("status.play")} (${t("status.playKey")})`}
        >
          {status.playing ? <Pause aria-hidden className="size-3.5" /> : <Play aria-hidden className="size-3.5" />}
          {status.playing ? t("status.pause") : t("status.play")}
        </button>
        <span aria-hidden className="mx-1 h-4 w-px bg-border" />
        <IconButton label={t("status.zoomOut")} icon={<Minus />} tooltip onClick={() => stage.zoomStep(-1)} />
        <span className="figures w-14 text-center text-foreground" aria-label={t("status.zoomLabel", { percent })}>
          {t("status.zoom", { percent })}
        </span>
        <IconButton label={t("status.zoomIn")} icon={<Plus />} tooltip onClick={() => stage.zoomStep(1)} />
        <button
          type="button"
          aria-label={t("status.actual")}
          title={t("status.actual")}
          onClick={() => stage.zoomTo(1)}
          className="figures inline-flex h-7 min-w-7 items-center justify-center rounded-[7px] px-1 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
        >
          1:1
        </button>
        <IconButton label={t("status.fit")} icon={<Maximize />} tooltip onClick={() => stage.fit()} />
      </div>
    </div>
  );
}
