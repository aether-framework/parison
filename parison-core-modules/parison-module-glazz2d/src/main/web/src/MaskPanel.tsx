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
 * The collision mask of the chosen tile, in the Map module's tileset editor: the tile enlarged with its solid pixels
 * over it, painted by dragging or with a pixel cursor at the keyboard, and the mask's kind of ground.
 *
 * @remarks
 * A drag that starts on a free pixel paints solid pixels, one that starts on a solid pixel frees them, as a pixel
 * editor does; the whole drag is one step of the person's undo. Space at the pixel cursor switches one pixel. Viewers
 * see the mask without the controls.
 *
 * Every change is made to the mask as it is stored at that moment, which may hold another person's pixels or kind
 * since the panel was drawn, and touches only what the person changed; a change for a mask that is gone does nothing
 * and says so. A kind being typed is never dropped without a word: over a kind another person stored meanwhile it
 * stays in the field until Enter keeps it or Escape takes the other one, and when the mask or the panel goes away it
 * ends in a notice that quotes it. A kind typed and not stored yet counts as unsaved, and is stored as leaving the field
 * would when the page goes away or before a save; one that cannot be stored then stays in the field.
 *
 * @packageDocumentation
 */

import type { TilesetPanelProps } from "@parison-api/core.map";
import { useDraft } from "@parison/module-sdk";
import type { ChangeOutcome } from "@parison/module-sdk";
import { Plus } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { blankMask, isKind, MASK_VERSION, MAX_MASK_SIDE, pixelLine, readMask, solidAt, solidCount, withAll, withPixels } from "./mask.ts";
import type { TileMask } from "./mask.ts";
import { messages } from "./messages.ts";
import "./module.css";

/**
 * Returns the halo under a line of a color: near black under a light color, white under a dark one, whichever stands
 * further from it.
 *
 * @param color - the color, as `#rrggbb`
 * @returns the halo's color
 */
export function haloOf(color: string): string {
  const channel = (offset: number): number => {
    const value = Number.parseInt(color.slice(offset, offset + 2), 16) / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  };
  const light = 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5);
  // Against near black (luminance about 0.004) and against white (1), by the WCAG contrast ratio.
  return (light + 0.05) / 0.054 >= 1.05 / (light + 0.05) ? "#0b0d10" : "#ffffff";
}

/** The widest the enlarged tile is drawn, in CSS pixels. */
const MAX_SIDE = 256;

/** The classes of a quiet action button. */
const ACTION = "inline-flex h-7 items-center rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50";

/**
 * Shows and edits the chosen tile's collision mask.
 *
 * @param props - what the tileset editor hands a panel
 * @returns the panel
 */
export function MaskPanel(props: TilesetPanelProps): ReactElement {
  const t = messages.useT();
  const { tile, canEdit, changePayload, keepDraft, drawTile, collisionColor } = props;
  // A payload of another data version or that is no mask is kept, said and never painted over unasked.
  const readable = props.payload !== null && props.payload.version === MASK_VERSION ? readMask(props.payload.data) : null;
  const unreadable = props.payload !== null && readable === null;
  const stored = readable;
  const width = tile.width;
  const height = tile.height;
  // A mask has at most 256 pixels per side; a larger tile cannot carry one, and the panel says so instead of
  // squeezing the tile into a smaller mask.
  const tooLarge = width > MAX_MASK_SIDE || height > MAX_MASK_SIDE;
  const fits = stored !== null && stored.rows.length === height && stored.rows[0]?.length === width;
  const zoom = Math.max(1, Math.min(16, Math.floor(MAX_SIDE / Math.max(width, height, 1))));
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const createRef = useRef<HTMLButtonElement | null>(null);
  const focusCreate = useRef(false);
  const focusMask = useRef(false);
  const [notice, setNotice] = useState<string | null>(null);
  // A drag keeps the pixels it touched, so it writes only those over the mask as it is when the drag ends: pixels
  // another person painted meanwhile stay.
  const [stroke, setStroke] = useState<{ readonly solid: boolean; readonly mask: TileMask; readonly pixels: readonly (readonly [number, number])[]; readonly last: readonly [number, number] } | null>(null);
  const [cursor, setCursor] = useState<{ readonly x: number; readonly y: number } | null>(null);
  const [drawn, setDrawn] = useState(0);
  // A drag withdrawn with Escape paints nothing more until the button is let go.
  const [withdrawn, setWithdrawn] = useState(false);
  const keysId = useId();
  const kindId = useId();
  // The kind being typed, with the kind it was typed over, and why the document did not take it when it did not.
  const [kindText, setKindText] = useState<{ readonly base: string; readonly text: string; readonly waits?: "locked" | "readOnly" } | null>(null);
  // A typed kind that ended without being stored, kept in sight until the person dismisses it.
  const [lost, setLost] = useState<{ readonly text: string; readonly why: "gone" } | null>(null);
  const shown = stroke?.mask ?? (fits ? stored : null);
  if (kindText !== null && shown === null) {
    // The mask went away under the kind being typed: the field goes with it, the text stays in a notice.
    if (kindText.text !== kindText.base) {
      setLost({ text: kindText.text, why: "gone" });
    }
    setKindText(null);
  }

  /**
   * Changes the mask as it is stored at that moment.
   *
   * @param update - computes the next mask from the stored one (`null` when the tile carries none that this panel
   *   reads and that fits the tile): the mask, `null` to remove it, `same` to leave it, `gone` when what the change is
   *   about is no longer there
   * @param word - what the change is called
   * @returns what became of the change
   */
  const change = (update: (now: TileMask | null, any: boolean) => TileMask | null | "same" | "gone", word: "changed" | "added" | "removed"): ChangeOutcome | "gone" => {
    let next: TileMask | null | "same" | "gone" = "same";
    setNotice(null);
    const outcome = changePayload(
      (current) => {
        const read = current !== null && current.version === MASK_VERSION ? readMask(current.data) : null;
        const now = read !== null && read.rows.length === height && read.rows[0]?.length === width ? read : null;
        next = update(now, current !== null);
        return next === "same" || next === "gone" || next === now ? undefined : next;
      },
      t(`mask.done.${word}`, { id: tile.id }),
    );
    if ((next as TileMask | null | "same" | "gone") === "gone") {
      setNotice(t("mask.gone"));
      return "gone";
    }
    if (outcome === "applied" && next === null) {
      // The mask's controls go with it; the focus goes to "Add a mask", where the person can start again.
      focusCreate.current = true;
    } else if (outcome === "applied" && word === "added") {
      // "Add a mask" goes with the new mask; the focus goes to the mask, where the person paints next.
      focusMask.current = true;
    }
    return outcome;
  };
  // Changes the pixels of the mask that is stored now; without one there is nothing to change.
  const paint = (update: (now: TileMask) => TileMask): void => void change((now) => (now === null ? "gone" : update(now)), "changed");

  // A panel that goes away with a kind typed (another tile chosen) stores it as leaving the field would, and hands
  // what cannot be stored to the editor's list of texts that were not stored.
  // The kind the draft's last flush stored, so the panel going away does not store it a second time.
  const flushedKind = useRef<string | null>(null);
  const leaving = useRef<() => void>(() => undefined);
  useEffect(() => {
    leaving.current = (): void => {
      const mask = fits ? stored : null;
      if (kindText === null || mask === null || kindText.text === kindText.base || kindText.text === mask.kind) {
        return;
      }
      const text = kindText.text;
      if (flushedKind.current === text) {
        // Already stored by the draft's flush as the panel went away.
        return;
      }
      const keep = (why: "moved" | "invalid" | "gone" | "locked" | "readOnly"): void => keepDraft({ message: t(`mask.kindLost.${why}`, { text, value: mask.kind }), text });
      if (!isKind(text)) {
        keep("invalid");
      } else if (kindText.base !== mask.kind) {
        keep("moved");
      } else {
        const outcome = change((now) => (now === null ? "gone" : { kind: text, rows: now.rows }), "changed");
        if (outcome === "gone" || outcome === "locked" || outcome === "readOnly") {
          keep(outcome);
        }
      }
    };
  });
  useEffect(() => () => leaving.current(), []);
  // A kind typed and not stored yet is the person's: never shown as saved, stored when the page goes away. One that is
  // no kind, that was typed over another person's kind, or that the document does not take now stays in the field.
  const heldKind = kindText !== null && shown !== null && kindText.text !== kindText.base && kindText.text !== shown.kind ? kindText : null;
  const heldOver = shown?.kind ?? null;
  useDraft(
    `mask:${kindId}`,
    heldKind === null
      ? null
      : {
          flush: () => {
            flushedKind.current = null;
            const text = heldKind.text;
            if (!isKind(text) || heldKind.base !== heldOver) {
              return false;
            }
            const outcome = change((now) => (now === null ? "gone" : { kind: text, rows: now.rows }), "changed");
            if (outcome === "locked" || outcome === "readOnly") {
              setKindText({ base: heldKind.base, text, waits: outcome });
              return false;
            }
            if (outcome === "gone") {
              return false;
            }
            flushedKind.current = text;
            setKindText(null);
            return true;
          },
        },
  );
  const lostNotice =
    lost === null ? null : (
      <div role="status" className="flex flex-col gap-1.5 rounded-[10px] border border-border bg-muted px-3 py-2 text-ui text-foreground">
        <p className="text-pretty break-words">{t(`mask.kindLost.${lost.why}`, { text: lost.text, value: "" })}</p>
        <div className="flex flex-wrap justify-end gap-1">
          <button type="button" className={ACTION} onClick={() => setLost(null)}>
            {t("mask.dismiss")}
          </button>
          <button type="button" className={ACTION} onClick={() => void globalThis.navigator.clipboard?.writeText(lost.text)}>
            {t("mask.copy")}
          </button>
        </div>
      </div>
    );
  useEffect(() => {
    if (focusCreate.current && createRef.current !== null) {
      focusCreate.current = false;
      createRef.current.focus();
    }
    if (focusMask.current && canvasRef.current !== null) {
      focusMask.current = false;
      // The mask's drawing area, which takes the keys, is the canvas's frame; the canvas itself takes no focus.
      canvasRef.current.closest<HTMLElement>("[role=img]")?.focus();
    }
  });

  useEffect(() => {
    const canvas = canvasRef.current;
    const context = canvas?.getContext("2d") ?? null;
    if (canvas === null || context === null) {
      return;
    }
    const ratio = window.devicePixelRatio || 1;
    canvas.width = Math.round(width * zoom * ratio);
    canvas.height = Math.round(height * zoom * ratio);
    const scale = zoom * ratio;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.setTransform(scale, 0, 0, scale, 0, 0);
    if (!drawTile(context, 0, 0, width, height)) {
      // The image is still loading; draw again shortly, once it has arrived.
      const timer = setTimeout(() => setDrawn((count) => count + 1), 250);
      return () => clearTimeout(timer);
    }
    const style = getComputedStyle(canvas);
    const accent = style.getPropertyValue("--primary").trim() || "#145ec1";
    if (shown !== null) {
      // Solid pixels in the person's collision color: a translucent wash of it, and around the solid area an edge of
      // the color over a halo that stands apart from it, so the mask reads in both themes and on any art.
      const color = /^#[0-9a-f]{6}$/i.test(collisionColor) ? collisionColor : "#ff3048";
      const halo = haloOf(color);
      context.fillStyle = `${color}73`;
      for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
          if (solidAt(shown, x, y)) {
            context.fillRect(x, y, 1, 1);
          }
        }
      }
      // The edge runs where a solid pixel meets an open one or the tile's border.
      context.beginPath();
      const open = (x: number, y: number): boolean => x < 0 || y < 0 || x >= width || y >= height || !solidAt(shown, x, y);
      for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
          if (solidAt(shown, x, y)) {
            if (open(x, y - 1)) {
              context.moveTo(x, y);
              context.lineTo(x + 1, y);
            }
            if (open(x, y + 1)) {
              context.moveTo(x, y + 1);
              context.lineTo(x + 1, y + 1);
            }
            if (open(x - 1, y)) {
              context.moveTo(x, y);
              context.lineTo(x, y + 1);
            }
            if (open(x + 1, y)) {
              context.moveTo(x + 1, y);
              context.lineTo(x + 1, y + 1);
            }
          }
        }
      }
      context.lineCap = "square";
      context.lineWidth = 4 / scale;
      context.strokeStyle = halo;
      context.stroke();
      context.lineWidth = 2 / scale;
      context.strokeStyle = color;
      context.stroke();
    }
    if (zoom >= 6) {
      context.lineWidth = 1 / scale;
      context.strokeStyle = "rgb(128 128 128 / 0.35)";
      context.beginPath();
      for (let x = 1; x < width; x++) {
        context.moveTo(x, 0);
        context.lineTo(x, height);
      }
      for (let y = 1; y < height; y++) {
        context.moveTo(0, y);
        context.lineTo(width, y);
      }
      context.stroke();
    }
    if (cursor !== null && canEdit) {
      context.lineWidth = 2 / scale;
      context.strokeStyle = accent;
      context.strokeRect(cursor.x, cursor.y, 1, 1);
    }
    return undefined;
  }, [shown, width, height, zoom, drawTile, cursor, canEdit, drawn, collisionColor]);

  if (tooLarge) {
    return <p className="text-caption text-text-secondary">{t("mask.tooLarge", { width, height, max: MAX_MASK_SIDE })}</p>;
  }
  if (unreadable && stroke === null) {
    return (
      <div className="flex flex-col gap-2">
        {lostNotice}
        <p className="text-caption text-text-secondary">{t("mask.unreadable", { version: props.payload?.version ?? 0 })}</p>
        {canEdit ? (
          <button type="button" className={`${ACTION} self-start`} onClick={() => void change(() => blankMask("solid", width, height), "changed")}>
            {t("mask.replaceUnreadable")}
          </button>
        ) : null}
      </div>
    );
  }
  if (stored === null && stroke === null) {
    return (
      <div className="flex flex-col gap-2">
        {lostNotice}
        <p className="text-caption text-text-secondary">{t("mask.none")}</p>
        {notice === null ? null : (
          <p role="status" className="text-caption text-foreground">
            {notice}
          </p>
        )}
        {canEdit ? (
          // A mask another person added meanwhile stays as it is.
          <button ref={createRef} type="button" className={`${ACTION} gap-1.5 self-start [&_svg]:size-4`} onClick={() => void change((_, any) => (any ? "same" : blankMask("solid", width, height)), "added")}>
            <Plus aria-hidden />
            {t("mask.create")}
          </button>
        ) : null}
      </div>
    );
  }
  if (!fits && stroke === null) {
    return (
      <div className="flex flex-col gap-2">
        {lostNotice}
        <p className="text-caption text-text-secondary">
          {t("mask.wrongSize", { maskWidth: stored?.rows[0]?.length ?? 0, maskHeight: stored?.rows.length ?? 0, width, height })}
        </p>
        {canEdit ? (
          <button type="button" className={`${ACTION} self-start`} onClick={() => void change(() => blankMask(stored?.kind ?? "solid", width, height), "changed")}>
            {t("mask.replace")}
          </button>
        ) : null}
      </div>
    );
  }
  const mask = shown as TileMask;
  const pixelAt = (clientX: number, clientY: number, target: HTMLElement): readonly [number, number] => {
    const box = target.getBoundingClientRect();
    // A panel drawn scaled (a live demo's card) is measured in layout pixels, as the map's pointer helpers do.
    const scaleX = box.width > 0 && target.offsetWidth > 0 ? target.offsetWidth / box.width : 1;
    const scaleY = box.height > 0 && target.offsetHeight > 0 ? target.offsetHeight / box.height : 1;
    return [Math.floor(((clientX - box.left) * scaleX) / zoom), Math.floor(((clientY - box.top) * scaleY) / zoom)];
  };
  // A draft whose text is still the kind it started from holds nothing of the person's: when the kind moves under it,
  // the field simply shows the new kind.
  const draft = kindText !== null && !(kindText.text === kindText.base && kindText.base !== mask.kind) ? kindText : null;
  const kind = draft?.text ?? mask.kind;
  const kindProblem = isKind(kind) ? null : t("mask.kindProblem");
  // Another person stored another kind while this one was being typed: the typed kind stays, and waits for a decision.
  const moved = draft !== null && draft.base !== mask.kind && draft.text !== mask.kind;
  const commitKind = (decided: boolean): void => {
    if (draft === null) {
      return;
    }
    if (draft.text === mask.kind) {
      setKindText(null);
      return;
    }
    // Leaving the field stores the typing, except over a kind another person stored meanwhile: that waits for Enter
    // (keep mine) or Escape (take theirs), as the line under the field says.
    if (!isKind(draft.text) || (moved && !decided)) {
      return;
    }
    const text = draft.text;
    const outcome = change((now) => (now === null ? "gone" : { kind: text, rows: now.rows }), "changed");
    if (outcome === "locked" || outcome === "readOnly") {
      setKindText({ base: draft.base, text, waits: outcome });
    } else {
      setKindText(null);
      if (outcome === "gone") {
        setLost({ text, why: "gone" });
      }
    }
  };
  const kindLine = kindProblem ?? (moved ? t("mask.kindMoved", { value: mask.kind }) : draft?.waits === undefined ? t("mask.kindHint") : t(`mask.kindWaits.${draft.waits}`));

  return (
    <div className="flex flex-col gap-2">
      {lostNotice}
      <p id={keysId} className="sr-only">
        {t("mask.keys")}
      </p>
      <div
        role="img"
        tabIndex={canEdit ? 0 : undefined}
        aria-label={`${t("mask.canvas", { id: tile.id, solid: solidCount(mask), total: width * height })}${cursor === null ? "" : `. ${t("mask.cursor", { x: cursor.x, y: cursor.y, state: solidAt(mask, cursor.x, cursor.y) ? t("mask.solid") : t("mask.free") })}`}`}
        aria-describedby={canEdit ? keysId : undefined}
        className={`relative self-start rounded-[6px] border border-border bg-muted outline-none focus-visible:ring-2 focus-visible:ring-ring ${canEdit ? "cursor-crosshair touch-none" : ""}`}
        style={{ width: width * zoom, height: height * zoom }}
        onKeyDown={(event) => {
          if (!canEdit) {
            return;
          }
          const moves: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
          const move = moves[event.key];
          const at = cursor ?? { x: 0, y: 0 };
          if (move !== undefined) {
            event.preventDefault();
            setCursor({ x: Math.max(0, Math.min(width - 1, at.x + move[0])), y: Math.max(0, Math.min(height - 1, at.y + move[1])) });
          } else if (event.key === "Escape" && stroke !== null) {
            // Escape withdraws a drag under way; nothing is stored.
            event.preventDefault();
            event.stopPropagation();
            setStroke(null);
            setWithdrawn(true);
            setNotice(t("mask.withdrawn"));
          } else if (event.key === "Escape" && cursor !== null) {
            // Then Escape puts the pixel cursor away.
            event.preventDefault();
            event.stopPropagation();
            setCursor(null);
          } else if (event.key === " ") {
            event.preventDefault();
            setCursor(at);
            // The pixel becomes what the person saw it was not, in the mask as it is stored now.
            const solid = !solidAt(mask, at.x, at.y);
            paint((now) => withPixels(now, [[at.x, at.y]], solid));
          }
        }}
        onPointerDown={(event) => {
          if (!canEdit || event.button !== 0) {
            return;
          }
          event.currentTarget.setPointerCapture?.(event.pointerId);
          event.currentTarget.focus();
          setWithdrawn(false);
          const [x, y] = pixelAt(event.clientX, event.clientY, event.currentTarget);
          // Shift paints solid pixels and Alt frees them, whatever the first pixel is; otherwise the first pixel decides.
          const solid = event.altKey ? false : event.shiftKey ? true : !solidAt(mask, x, y);
          setNotice(null);
          setStroke({ solid, mask: withPixels(mask, [[x, y]], solid), pixels: [[x, y]], last: [x, y] });
        }}
        onPointerMove={(event) => {
          if (stroke !== null && !withdrawn) {
            const [x, y] = pixelAt(event.clientX, event.clientY, event.currentTarget);
            if (x !== stroke.last[0] || y !== stroke.last[1]) {
              // Pointer events come further apart than pixels on a fast drag; the line between them is painted too.
              const line = pixelLine(stroke.last, [x, y]);
              setStroke({ solid: stroke.solid, mask: withPixels(stroke.mask, line, stroke.solid), pixels: [...stroke.pixels, ...line], last: [x, y] });
            }
          }
        }}
        onPointerUp={() => {
          setWithdrawn(false);
          if (stroke !== null) {
            setStroke(null);
            // The pixels go over the mask as it is stored now, which may hold another person's pixels since the press; a
            // mask that was removed under the drag is not brought back.
            const { pixels, solid } = stroke;
            paint((now) => withPixels(now, pixels, solid));
          }
        }}
        onPointerCancel={() => {
          if (stroke !== null) {
            setStroke(null);
            setNotice(t("mask.withdrawn"));
          }
        }}
      >
        <canvas ref={canvasRef} aria-hidden className="block size-full" style={{ imageRendering: "pixelated" }} />
      </div>
      {canEdit ? <p className="text-caption text-text-secondary">{t("mask.caption")}</p> : null}
      {notice === null ? null : (
        <p role="status" className="text-caption text-foreground">
          {notice}
        </p>
      )}
      {canEdit ? (
        <>
          <div className="flex flex-col gap-1">
            <label htmlFor={kindId} className="text-caption text-text-secondary">
              {t("mask.kind")}
            </label>
            <input
              id={kindId}
              value={kind}
              list={`${kindId}-kinds`}
              aria-invalid={kindProblem === null ? undefined : true}
              aria-describedby={`${kindId}-hint`}
              onChange={(event) => setKindText({ base: draft?.base ?? mask.kind, text: event.target.value })}
              onBlur={() => commitKind(false)}
              onKeyDown={(event) => {
                if (event.key === "Enter") {
                  event.preventDefault();
                  commitKind(true);
                } else if (event.key === "Escape" && draft !== null) {
                  // Escape gives the typed kind up and shows the stored one.
                  event.preventDefault();
                  event.stopPropagation();
                  setKindText(null);
                }
              }}
              className="h-7 w-44 rounded-[7px] border border-border bg-background px-2 text-ui text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
            />
            <datalist id={`${kindId}-kinds`}>
              <option value="water" />
              <option value="deck" />
            </datalist>
            <p id={`${kindId}-hint`} role={kindProblem === null && (moved || draft?.waits !== undefined) ? "status" : undefined} className="text-caption text-text-secondary">
              {kindLine}
            </p>
          </div>
          <div className="flex flex-wrap gap-1">
            <button type="button" className={ACTION} onClick={() => paint((now) => withAll(now, "fill"))}>
              {t("mask.fill")}
            </button>
            <button type="button" className={ACTION} onClick={() => paint((now) => withAll(now, "clear"))}>
              {t("mask.clear")}
            </button>
            <button type="button" className={ACTION} onClick={() => paint((now) => withAll(now, "invert"))}>
              {t("mask.invert")}
            </button>
            <button type="button" className={ACTION} onClick={() => void change((_, any) => (any ? null : "same"), "removed")}>
              {t("mask.remove")}
            </button>
          </div>
        </>
      ) : (
        <p className="text-caption text-text-secondary">{`${t("mask.kind")}: ${mask.kind}`}</p>
      )}
    </div>
  );
}
