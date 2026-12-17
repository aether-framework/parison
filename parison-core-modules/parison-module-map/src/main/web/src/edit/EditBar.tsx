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
 * The bar of painting options over the map while a painting or selection tool is chosen: undo and redo, the layer
 * painted on, the stamp and how it is laid, the eraser's size, the shape, and what can be done with the selection.
 *
 * @remarks
 * The bar is one row of a fixed height that scrolls sideways when it holds more than fits (on a narrow window it ends
 * before the button that opens the dock), so a notice or a selection never moves the map under the pointer. Everything here has a key as well (the labels name it), and
 * everything a key does is here as well, so the pointer, touch and the keyboard reach the same things. When the active
 * layer cannot be painted, the bar says so in a few words, with the one action that fixes it.
 *
 * @packageDocumentation
 */

import { IconButton } from "@parison/ui";
import { ClipboardPaste, Copy, Dices, FlipHorizontal2, FlipVertical2, LockOpen, Minus, PaintBucket, Pipette, Plus, Redo2, RotateCcw, RotateCw, Scissors, Trash2, Undo2, X } from "lucide-react";
import { useEffect, useRef } from "react";
import type { ReactElement, ReactNode } from "react";

import { messages } from "../messages.ts";
import { useMapView } from "../view/context.ts";
import { layerName } from "../view/inspector/describe.ts";
import { lockOf } from "./headEdits.ts";
import { ObjectBar } from "./objects/ObjectBar.tsx";
import { isObjectTool } from "./objects/session.ts";
import { PAINT_TOOLS } from "./session.ts";
import type { EditTool } from "./session.ts";
import type { Stamp } from "./stamp.ts";
import { useEditingState } from "./useEditing.ts";

/**
 * A toggle with an icon and a short word, for the bar's on-and-off options.
 *
 * @param props - the label, the hint, the icon, whether it is on, and what a press does
 * @returns the toggle
 */
function Toggle(props: { readonly label: string; readonly hint: string; readonly icon: ReactNode; readonly pressed: boolean; readonly onPress: () => void }): ReactElement {
  return (
    <button
      type="button"
      aria-pressed={props.pressed}
      title={props.hint}
      onClick={props.onPress}
      className="inline-flex h-7 shrink-0 items-center gap-1.5 rounded-[7px] px-2 text-caption whitespace-nowrap text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-pressed:bg-glass-selected aria-pressed:text-foreground [&_svg]:size-3.5"
    >
      <span aria-hidden className="contents">
        {props.icon}
      </span>
      {props.label}
    </button>
  );
}

/**
 * A thin rule between the bar's groups.
 *
 * @returns the rule
 */
function Rule(): ReactElement {
  return <span aria-hidden className="mx-1 h-4 w-px shrink-0 bg-border" />;
}

/**
 * A small picture of the stamp: its tiles as the map draws them, at most a few cells across.
 *
 * @param props - the stamp, and its words for the accessible name
 * @returns the swatch
 */
function StampSwatch({ stamp, label }: { readonly stamp: Stamp; readonly label: string }): ReactElement {
  const { stage } = useMapView();
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  useEffect(() => {
    const canvas = canvasRef.current;
    if (canvas !== null) {
      stage.plate.drawStamp(canvas, stamp, 24);
    }
  }, [stage, stamp]);
  return <canvas ref={canvasRef} role="img" aria-label={label} title={label} className="block h-6 shrink-0 rounded-[4px] border border-border bg-muted" style={{ imageRendering: "pixelated" }} />;
}

/**
 * The bar of painting options.
 *
 * @returns the bar, or nothing while a tool that only looks is chosen
 */
export function EditBar(): ReactElement | null {
  const t = messages.useT();
  const editing = useEditingState();
  const { head, activeLayer, lockLayer, lockPending } = useMapView();
  if (!editing.enabled || editing.tool === "inspect" || editing.tool === "pan" || editing.tool === "comment") {
    return null;
  }
  if (isObjectTool(editing.tool)) {
    return <ObjectBar />;
  }
  const tool: EditTool = editing.tool;
  const painting = PAINT_TOOLS.has(tool);
  const target = editing.target;
  const lock = activeLayer === null ? null : lockOf(head, activeLayer);
  const lockedBy = lock?.lockedBy ?? null;
  const selected = editing.selection.size;
  const { history } = editing;

  return (
    <div
      role="toolbar"
      aria-label={t("edit.bar.label")}
      className="flex h-10 shrink-0 flex-nowrap items-center gap-1 overflow-x-auto overflow-y-hidden border-b border-border/70 bg-card px-2 [scrollbar-width:thin] max-md:me-14"
    >
      <IconButton
        label={history.canUndo ? t("edit.bar.undoWith", { what: history.undoLabel ?? t("edit.bar.undo") }) : t("edit.bar.nothingToUndo")}
        icon={<Undo2 />}
        tooltip
        disabled={!history.canUndo}
        onClick={() => history.undo()}
      />
      <IconButton
        label={history.canRedo ? t("edit.bar.redoWith", { what: history.redoLabel ?? t("edit.bar.redo") }) : t("edit.bar.nothingToRedo")}
        icon={<Redo2 />}
        tooltip
        disabled={!history.canRedo}
        onClick={() => history.redo()}
      />
      <Rule />
      {lockedBy !== null && lockLayer !== null ? (
        <>
          <span className="shrink-0 px-1 text-caption whitespace-nowrap text-foreground" data-problem="">
            {t("edit.bar.locked", { layer: layerName(t, lockedBy) })}
          </span>
          <button
            type="button"
            disabled={lockPending}
            title={t("edit.lock.hint")}
            onClick={() => lockLayer(lockedBy.id, false)}
            className="inline-flex h-7 shrink-0 items-center gap-1.5 rounded-[7px] px-2 text-caption whitespace-nowrap text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-70 [&_svg]:size-3.5"
          >
            <LockOpen aria-hidden />
            {lockPending ? t("edit.lock.saving") : t("edit.bar.unlockEveryone")}
          </button>
        </>
      ) : (
        <span className="shrink-0 px-1 text-caption whitespace-nowrap" title={target?.problem ?? t("edit.bar.layerHint")}>
          {target === null ? (
            <span className="text-text-secondary">{t("edit.layer.none")}</span>
          ) : target.problem === null ? (
            <span className="text-foreground">{tool === "select" || tool === "wand" || tool === "same" ? t("edit.bar.selectLayer", { layer: target.name }) : t("edit.bar.layer", { layer: target.name })}</span>
          ) : (
            <span className="text-foreground" data-problem="">
              {target.problem}
            </span>
          )}
        </span>
      )}
      {tool === "eraser" ? (
        <>
          <Rule />
          <span className="shrink-0 px-1 text-caption text-text-secondary">{t("edit.bar.eraser")}</span>
          <IconButton label={t("edit.bar.smaller")} icon={<Minus />} tooltip disabled={editing.eraser <= 1} onClick={() => editing.setEraser(editing.eraser - 1)} />
          <span className="figures shrink-0 text-caption text-foreground" aria-live="polite">
            {t("edit.bar.eraserSize", { size: editing.eraser })}
          </span>
          <IconButton label={t("edit.bar.larger")} icon={<Plus />} tooltip disabled={editing.eraser >= 8} onClick={() => editing.setEraser(editing.eraser + 1)} />
        </>
      ) : null}
      {painting && tool !== "eraser" ? (
        <>
          <Rule />
          <span className="shrink-0 px-1 text-caption text-text-secondary">{t("edit.bar.stamp")}</span>
          {editing.stamp.width > 0 ? <StampSwatch stamp={editing.stamp} label={editing.stampWords} /> : <span className="shrink-0 text-caption whitespace-nowrap text-text-secondary">{editing.stampWords}</span>}
          <Toggle label={`${t("edit.bar.random")} (D)`} hint={t("edit.bar.randomHint")} icon={<Dices />} pressed={editing.random} onPress={editing.toggleRandom} />
          <IconButton label={t("edit.bar.flipX")} icon={<FlipHorizontal2 />} tooltip onClick={() => editing.flip(true)} />
          <IconButton label={t("edit.bar.flipY")} icon={<FlipVertical2 />} tooltip onClick={() => editing.flip(false)} />
          <IconButton label={t("edit.bar.turnLeft")} icon={<RotateCcw />} tooltip onClick={() => editing.turn(false)} />
          <IconButton label={t("edit.bar.turnRight")} icon={<RotateCw />} tooltip onClick={() => editing.turn(true)} />
          <IconButton
            label={t("edit.bar.pick")}
            icon={<Pipette />}
            tooltip
            aria-pressed={editing.picking}
            className="aria-pressed:bg-glass-selected aria-pressed:text-foreground"
            onClick={editing.togglePicking}
          />
        </>
      ) : null}
      {tool === "shape" ? (
        <>
          <Rule />
          <div role="radiogroup" aria-label={t("edit.bar.shape")} className="inline-flex shrink-0 items-center gap-0.5">
            {(["rectangle", "ellipse"] as const).map((kind) => (
              <button
                key={kind}
                type="button"
                role="radio"
                aria-checked={editing.shape === kind}
                onClick={() => editing.setShape(kind)}
                className="inline-flex h-7 items-center rounded-[7px] px-2 text-caption whitespace-nowrap text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-checked:bg-glass-selected aria-checked:text-foreground"
              >
                {t(`edit.bar.${kind}`)}
              </button>
            ))}
          </div>
        </>
      ) : null}
      {selected > 0 || editing.canPaste ? (
        <>
          <Rule />
          {selected > 0 ? (
            <>
              <span className="figures shrink-0 px-1 text-caption whitespace-nowrap text-foreground">{t("edit.bar.selection", { count: selected })}</span>
              <IconButton label={`${t("edit.bar.copy")} (Ctrl+C)`} icon={<Copy />} tooltip onClick={editing.copy} />
              <IconButton label={`${t("edit.bar.cut")} (Ctrl+X)`} icon={<Scissors />} tooltip onClick={editing.cut} />
            </>
          ) : null}
          {editing.canPaste ? <IconButton label={`${t("edit.bar.paste")} (Ctrl+V)`} icon={<ClipboardPaste />} tooltip onClick={editing.paste} /> : null}
          {selected > 0 ? (
            <>
              <IconButton label={`${t("edit.bar.fill")} (Shift+Enter)`} icon={<PaintBucket />} tooltip onClick={editing.fillSelection} />
              <IconButton label={`${t("edit.bar.delete")} (Delete)`} icon={<Trash2 />} tooltip onClick={editing.deleteSelection} />
              <IconButton label={`${t("edit.bar.clear")} (Escape)`} icon={<X />} tooltip onClick={editing.clearSelection} />
            </>
          ) : null}
        </>
      ) : null}
    </div>
  );
}
