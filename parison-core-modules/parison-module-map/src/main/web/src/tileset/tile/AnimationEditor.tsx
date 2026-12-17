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
 * A tile's animation: the preview that plays it, and for editors the list of its frames with their tiles and
 * durations.
 *
 * @remarks
 * The preview plays unless the person asked for reduced motion; then it starts paused on its first frame, and the play
 * control starts it. The control is always there, so moving content never plays without a way to stop it. Frames are
 * added at the end, one after the last frame's tile, or by clicking tiles in the sheet while "Add frames from the
 * sheet" is on, as Tiled's animation editor takes tiles dragged from the tileset.
 *
 * Frames have no id in Tiled's file, so a row belongs to its frame by the tile the frame shows and its place among
 * the frames that show the same tile: when another person removes an earlier frame, the rows of the others stay, with
 * whatever is being typed in them. Every change is made to the frames as they are stored at that moment and touches
 * one frame only; a change to a frame that is gone does nothing and says so.
 *
 * @packageDocumentation
 */

import { useTheme } from "@parison/module-sdk";
import { IconButton } from "@parison/ui";
import { ArrowDown, ArrowUp, Pause, Play, Plus, SquareMousePointer, Trash2 } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { TilesetJson } from "../../model/head.ts";
import { messages } from "../../messages.ts";
import { CommitField, FieldConflictNote } from "../../view/inspector/PropertyForm.tsx";
import type { CommitOutcome } from "../../view/inspector/PropertyForm.tsx";
import { useFocusAfterRender } from "../focus.ts";
import { drawTile } from "./draw.ts";
import type { ImageOf } from "./draw.ts";
import { frameAt } from "../edits.ts";
import type { RawFrame } from "../edits.ts";

/** How long a new first frame shows, in milliseconds; Tiled's default. */
const DEFAULT_DURATION = 100;

/**
 * Previews a tile's animation: its frames in turn at their durations, paused at the start under reduced motion, with
 * the play and pause control always beside it.
 *
 * @param props - the tileset, the tile and its images
 * @returns the preview, or nothing for a still tile
 */
export function AnimationPreview(props: { readonly tileset: TilesetJson; readonly id: number; readonly image: ImageOf }): ReactElement | null {
  const t = messages.useT();
  const theme = useTheme();
  const { tileset, id, image } = props;
  const frames = useMemo(() => tileset.tiles.get(id)?.animation ?? [], [tileset, id]);
  const [playing, setPlaying] = useState(!theme.reducedMotion);
  const [index, setIndex] = useState(0);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    if (!playing || frames.length < 2) {
      return undefined;
    }
    const frame = frames[index % frames.length];
    const timer = setTimeout(() => setIndex((current) => (current + 1) % frames.length), Math.max(16, frame?.duration ?? 100));
    return () => clearTimeout(timer);
  }, [playing, index, frames]);

  const frame = frames[index % Math.max(1, frames.length)];
  useEffect(() => {
    const canvas = canvasRef.current;
    const context = canvas?.getContext("2d") ?? null;
    if (canvas === null || context === null || frame === undefined) {
      return;
    }
    const size = 96;
    canvas.width = size;
    canvas.height = size;
    context.clearRect(0, 0, size, size);
    const fit = Math.max(1, Math.floor(size / Math.max(tileset.tileWidth, tileset.tileHeight)));
    const w = tileset.tileWidth * fit;
    const h = tileset.tileHeight * fit;
    drawTile(context, tileset, frame.tileId, image, (size - w) / 2, (size - h) / 2, w, h);
  }, [frame, tileset, image]);

  if (frames.length === 0 || frame === undefined) {
    return null;
  }
  const total = frames.reduce((sum, entry) => sum + entry.duration, 0);
  return (
    <div className="flex items-center gap-3">
      <canvas ref={canvasRef} aria-hidden className="size-24 rounded-[6px] border border-border bg-muted" style={{ imageRendering: "pixelated" }} />
      <div className="flex min-w-0 flex-col gap-1">
        <button
          type="button"
          aria-label={playing ? t("tileset.pause") : t("tileset.play")}
          title={playing ? t("tileset.pause") : t("tileset.play")}
          onClick={() => setPlaying(!playing)}
          className="inline-flex h-8 items-center gap-1.5 self-start rounded-[8px] border border-border px-2.5 text-ui whitespace-nowrap text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
        >
          {playing ? <Pause aria-hidden className="size-4" /> : <Play aria-hidden className="size-4" />}
          <span aria-hidden>{playing ? t("tileset.pauseShort") : t("tileset.playShort")}</span>
        </button>
        <p className="text-caption text-text-secondary">{t("tileset.frames", { count: frames.length, duration: total })}</p>
        <p className="figures text-caption text-text-secondary">{t("tileset.frame", { number: (index % frames.length) + 1, id: frame.tileId, duration: frame.duration })}</p>
      </div>
    </div>
  );
}

/**
 * A small picture of one frame's tile.
 *
 * @param props - the tileset, the tile and its images
 * @returns the picture
 */
function FrameTile(props: { readonly tileset: TilesetJson; readonly id: number; readonly image: ImageOf }): ReactElement {
  const ref = useRef<HTMLCanvasElement | null>(null);
  const { tileset, id, image } = props;
  useEffect(() => {
    const canvas = ref.current;
    const context = canvas?.getContext("2d") ?? null;
    if (canvas === null || context === null) {
      return;
    }
    canvas.width = 28;
    canvas.height = 28;
    context.clearRect(0, 0, 28, 28);
    drawTile(context, tileset, id, image, 0, 0, 28, 28);
  }, [tileset, id, image]);
  return <canvas ref={ref} aria-hidden className="size-7 shrink-0 rounded-[4px] border border-border bg-muted" style={{ imageRendering: "pixelated" }} />;
}

/** The properties of {@link AnimationEditor}. */
export interface AnimationEditorProps {
  /** The tileset. */
  readonly tileset: TilesetJson;
  /** The tile whose animation is edited. */
  readonly id: number;
  /** Looks up decoded images. */
  readonly image: ImageOf;
  /** The largest local id a frame may show. */
  readonly maxTile: number;
  /**
   * Tells whether a tile exists: every id up to `maxTile` in a sheet, only the tiles with an image in a collection.
   *
   * @param id - the local id
   * @returns whether a frame may show it
   */
  readonly exists: (id: number) => boolean;
  /** Whether clicks in the sheet add frames now. */
  readonly picking: boolean;
  /**
   * Turns adding frames from the sheet on or off.
   *
   * @param on - whether it is on
   */
  readonly onPicking: (on: boolean) => void;
  /**
   * Changes the frames as one labeled step.
   *
   * @param update - computes the next frames from the frames as they are stored at that moment, without modifying
   *   them; returns its argument when nothing changes, and `null` when the frame it is about is gone
   * @param removed - the number of the frame a removal takes away, from 1, or `null` for any other change
   * @param decided - whether the value is the person's decision against a value another person stored meanwhile,
   *   which that person is told of; `false` when absent
   * @returns what became of the change
   */
  readonly onEdit: (update: (frames: readonly RawFrame[]) => readonly RawFrame[] | null, removed: number | null, decided?: boolean) => CommitOutcome;
}

/**
 * Edits a tile's animation: the preview, then every frame with its tile and duration, moved and removed with
 * buttons, and the ways to add frames.
 *
 * @param props - the tileset, the tile, its images and how to store a change
 * @returns the editor
 */
export function AnimationEditor(props: AnimationEditorProps): ReactElement {
  const t = messages.useT();
  const { tileset, id, image, maxTile, exists, picking, onPicking, onEdit } = props;
  const frames: readonly RawFrame[] = tileset.tiles.get(id)?.animation ?? [];
  const focusAfter = useFocusAfterRender();
  const [said, setSaid] = useState<string | null>(null);
  const buttonId = (index: number, which: string): string => `frame-${String(id)}-${String(index)}-${which}`;
  // What each frame is recognized by: its place among the frames that show the same tile.
  const nths = frames.map((frame, index) => frames.slice(0, index).filter((other) => other.tileId === frame.tileId).length);
  // A change from a button that found its frame gone says so here; a field says it itself, with its text.
  const edit = (update: (now: readonly RawFrame[]) => readonly RawFrame[] | null, removed: number | null): boolean => {
    const outcome = onEdit(update, removed);
    if (outcome === "gone") {
      setSaid(t("tilesetEdit.notice.gone"));
    }
    return outcome === "applied";
  };
  const replace = (index: number, change: Partial<RawFrame>, decided = false): CommitOutcome => {
    const shown = frames[index];
    const nth = nths[index] ?? 0;
    return onEdit((now) => {
      const at = shown === undefined ? -1 : frameAt(now, shown.tileId, nth);
      const old = now[at];
      if (old === undefined) {
        return null;
      }
      const next = { ...old, ...change };
      return next.tileId === old.tileId && next.duration === old.duration ? now : now.map((entry, position) => (position === at ? next : entry));
    }, null, decided);
  };
  const move = (index: number, by: number): void => {
    const shown = frames[index];
    const nth = nths[index] ?? 0;
    let landed = -1;
    let count = 0;
    const moved = edit((now) => {
      const at = shown === undefined ? -1 : frameAt(now, shown.tileId, nth);
      if (at < 0) {
        return null;
      }
      const to = at + by;
      if (to < 0 || to >= now.length) {
        return now;
      }
      const next = [...now];
      const [taken] = next.splice(at, 1);
      next.splice(to, 0, taken as RawFrame);
      landed = to;
      count = next.length;
      return next;
    }, null);
    if (moved && landed >= 0) {
      // The focus follows the frame, so pressing again moves the same frame further.
      focusAfter(buttonId(landed, by < 0 ? "up" : "down"), buttonId(landed, by < 0 ? "down" : "up"));
      setSaid(t("tilesetEdit.animation.moved", { number: landed + 1, count }));
    }
  };
  const remove = (index: number): void => {
    const shown = frames[index];
    const nth = nths[index] ?? 0;
    focusAfter(buttonId(index, "remove"), buttonId(index - 1, "remove"), `frame-${String(id)}-add`);
    setSaid(null);
    edit((now) => {
      const at = shown === undefined ? -1 : frameAt(now, shown.tileId, nth);
      return at < 0 ? null : now.filter((_, position) => position !== at);
    }, index + 1);
  };
  // The next frame shows the next tile that exists after the last one; in a collection ids can have gaps.
  const nextTile = (after: number): number => {
    for (let candidate = after + 1; candidate <= maxTile; candidate++) {
      if (exists(candidate)) {
        return candidate;
      }
    }
    return after;
  };
  // A new frame goes after the frames stored at that moment, and continues from the last of those.
  const add = (): void =>
    void edit((now) => {
      const last = now.at(-1);
      return [...now, { tileId: last === undefined ? id : nextTile(last.tileId), duration: last?.duration ?? DEFAULT_DURATION }];
    }, null);
  const tileCheck = (text: string): string | null => {
    const value = Number(text);
    return Number.isInteger(value) && value >= 0 && value <= maxTile && exists(value) ? null : t("tilesetEdit.animation.tileProblem", { max: maxTile });
  };
  const durationCheck = (text: string): string | null => {
    const value = Number(text);
    return text.trim() !== "" && Number.isInteger(value) && value >= 0 ? null : t("tilesetEdit.animation.durationProblem");
  };
  return (
    <div className="flex flex-col gap-2">
      {frames.length === 0 ? <p className="text-caption text-text-secondary">{t("tilesetEdit.animation.none")}</p> : <AnimationPreview key={id} tileset={tileset} id={id} image={image} />}
      {/* The frames are one value: a conflict of the animation is said once, above them. */}
      {frames.length === 0 ? null : <FieldConflictNote place={["tiles", { id }, "animation", 0, "duration"]} id={`frames-${String(id)}-conflict`} />}
      {frames.length === 0 ? null : (
        <ol className="flex flex-col gap-1" aria-label={t("tilesetEdit.animation.heading")}>
          {/* The columns' headings, so the two numbers of a frame read as what they are. */}
          <li aria-hidden className="flex items-end gap-1.5 text-caption text-text-secondary">
            <span className="w-5 shrink-0" />
            <span className="w-7 shrink-0" />
            <span className="w-16 shrink-0">{t("tilesetEdit.animation.tileColumn")}</span>
            <span className="min-w-0 flex-1">{t("tilesetEdit.animation.durationColumn")}</span>
          </li>
          {frames.map((frame, index) => {
            const number = index + 1;
            return (
              // A row belongs to its frame, by the tile it shows and its place among the frames showing that tile: when
              // frames move or an earlier one is removed, a row's field never shows another frame's value. The
              // duration is not part of the key, so storing a new one keeps the row, and the focus in it.
              <li key={`${String(frame.tileId)}:${String(nths[index] ?? 0)}`} className="flex items-start gap-1.5">
                <span className="figures w-5 shrink-0 pt-1.5 text-end text-caption text-text-secondary">{number}</span>
                <FrameTile tileset={tileset} id={frame.tileId} image={image} />
                <span className="w-16 shrink-0">
                  <CommitField
                    id={`frame-${String(id)}-${String(index)}-tile`}
                    label={t("tilesetEdit.animation.tile", { number })}
                    value={String(frame.tileId)}
                    inputMode="numeric"
                    figures
                    step={1}
                    check={tileCheck}
                    place={["tiles", { id }, "animation", index, "tileId"]}
                    noteId={`frames-${String(id)}-conflict`}
                    onCommit={(text, decided) => replace(index, { tileId: Number(text) }, decided)}
                  />
                </span>
                <span className="flex min-w-0 flex-1 items-start gap-1">
                  <CommitField
                    id={`frame-${String(id)}-${String(index)}-duration`}
                    label={t("tilesetEdit.animation.duration", { number })}
                    value={String(frame.duration)}
                    inputMode="numeric"
                    figures
                    step={10}
                    check={durationCheck}
                    place={["tiles", { id }, "animation", index, "duration"]}
                    noteId={`frames-${String(id)}-conflict`}
                    onCommit={(text, decided) => replace(index, { duration: Number(text) }, decided)}
                  />
                  <span className="flex h-7 shrink-0 items-center text-caption text-text-secondary">{t("tilesetEdit.animation.ms")}</span>
                </span>
                <IconButton id={buttonId(index, "up")} label={t("tilesetEdit.animation.up", { number })} icon={<ArrowUp />} tooltip className="size-7 shrink-0" disabled={index === 0} onClick={() => move(index, -1)} />
                <IconButton id={buttonId(index, "down")} label={t("tilesetEdit.animation.down", { number })} icon={<ArrowDown />} tooltip className="size-7 shrink-0" disabled={index === frames.length - 1} onClick={() => move(index, 1)} />
                <IconButton id={buttonId(index, "remove")} label={t("tilesetEdit.animation.remove", { number })} icon={<Trash2 />} tooltip className="size-7 shrink-0" onClick={() => remove(index)} />
              </li>
            );
          })}
        </ol>
      )}
      <div className="flex flex-wrap gap-1">
        <button
          type="button"
          id={`frame-${String(id)}-add`}
          onClick={add}
          className="inline-flex h-7 items-center gap-1.5 rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-4"
        >
          <Plus aria-hidden />
          {t("tilesetEdit.animation.add")}
        </button>
        <button
          type="button"
          aria-pressed={picking}
          onClick={() => onPicking(!picking)}
          className="inline-flex h-7 items-center gap-1.5 rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-pressed:bg-muted aria-pressed:text-foreground [&_svg]:size-4"
        >
          <SquareMousePointer aria-hidden />
          {picking ? t("tilesetEdit.animation.done") : t("tilesetEdit.animation.fromSheet")}
        </button>
      </div>
      <p role="status" className={said === null ? "sr-only" : "text-caption text-text-secondary"}>
        {said ?? ""}
      </p>
      {picking ? (
        <p className="text-caption text-text-secondary" role="status">
          {t("tilesetEdit.animation.fromSheetOn")}
        </p>
      ) : null}
    </div>
  );
}
