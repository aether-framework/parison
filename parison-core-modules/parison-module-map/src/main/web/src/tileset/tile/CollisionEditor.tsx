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
 * A tile's collision shapes (Tiled's object group of a tile): the tile enlarged with its shapes over it, where a drag
 * draws a rectangle or an ellipse, and the list of shapes with their position and size.
 *
 * @remarks
 * Shapes are kept in the stored form of map objects, in the tile's pixels, so the TSX file gets the `<objectgroup>`
 * Tiled's collision editor writes. Rectangles and ellipses are edited here; points, polygons, lines and other shapes
 * drawn in Tiled are shown, kept and can be removed. Every drag has a form without one: "Cover the whole tile" adds a
 * rectangle the person then sizes in the fields. A drawing covers whole pixels: the one under the pointer where it
 * starts, the one under the pointer where it ends, and all between them.
 *
 * A row belongs to its shape, by the shape's number in the file (`tmxId`), not to its position: when another person
 * removes an earlier shape, the rows of the others stay, with whatever is being typed in them. Every change is made
 * to the shapes as they are stored at that moment and touches one shape only; a change to a shape that is gone does
 * nothing and says so.
 *
 * @packageDocumentation
 */

import { IconButton, Select } from "@parison/ui";
import { Maximize2, Trash2 } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { TilesetJson } from "../../model/head.ts";
import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { capturePointer, pointIn } from "../../view/canvas/pointer.ts";
import type { JsonPath } from "@parison/module-sdk";
import { CommitField, FieldConflictNote, Row } from "../../view/inspector/PropertyForm.tsx";
import type { CommitOutcome } from "../../view/inspector/PropertyForm.tsx";
import { drawTile, tileSize } from "./draw.ts";
import type { ImageOf } from "./draw.ts";
import type { Raw } from "../edits.ts";
import { collisionStyle, paintCollision, paintSelection, selectionCorners } from "./collisionColor.ts";
import { CollisionColorPicker, useCollisionColor } from "./CollisionColorPicker.tsx";
import { useFocusAfterRender } from "../focus.ts";

/** The shapes the editor draws. */
type DrawnShape = "rectangle" | "ellipse";

/** The shapes the editor can size. */
const SIZED: ReadonlySet<string> = new Set(["rectangle", "ellipse"]);

/** The widest the enlarged tile is drawn, in CSS pixels: the panel's width. */
const MAX_SIDE = 320;

/** How far from a corner of the selected shape, in CSS pixels, a press takes the corner to resize the shape. */
const CORNER_REACH = 7;

/** A corner of a shape's box: north-west, north-east, south-west, south-east. */
type Corner = "nw" | "ne" | "sw" | "se";

/** The pixels under the pointer where a gesture started and where it is now. */
interface Span {
  /** The pixel column where it started. */
  readonly x0: number;
  /** The pixel row where it started. */
  readonly y0: number;
  /** The pixel column the pointer is on. */
  readonly x1: number;
  /** The pixel row the pointer is on. */
  readonly y1: number;
  /** Whether the pointer left the pixel it started on. */
  readonly moved: boolean;
}

/**
 * A gesture on the enlarged tile: drawing a new shape, moving the selected one, or resizing it by a corner. Moving and
 * resizing name the shape by its row key and keep the shape as it was when the gesture started.
 */
type Gesture =
  | ({ readonly kind: "draw" } & Span)
  | ({ readonly kind: "move"; readonly key: string; readonly index: number; readonly shape: Raw } & Span)
  | ({ readonly kind: "resize"; readonly key: string; readonly index: number; readonly shape: Raw; readonly corner: Corner } & Span);

/**
 * Reads a number of a stored shape.
 *
 * @param shape - the shape
 * @param key - the field
 * @returns the number, 0 when absent
 */
function num(shape: Raw, key: string): number {
  const value = shape[key];
  return typeof value === "number" && Number.isFinite(value) ? value : 0;
}

/**
 * Returns a stored shape's kind.
 *
 * @param shape - the shape
 * @returns its kind, `rectangle` when the field is absent
 */
export function shapeOf(shape: Raw): string {
  return typeof shape.shape === "string" ? shape.shape : "rectangle";
}

/**
 * Names a shape for people.
 *
 * @param t - the strings
 * @param shape - the shape
 * @returns its kind in words
 */
function shapeWords(t: MapT, shape: Raw): string {
  const kind = shapeOf(shape);
  const known = ["rectangle", "ellipse", "point", "polygon", "polyline", "text", "capsule"] as const;
  return (known as readonly string[]).includes(kind) ? t(`tilesetEdit.collision.shapes.${kind as (typeof known)[number]}`) : kind;
}

/**
 * Traces a stored shape in tile pixels.
 *
 * @param context - the context, scaled to tile pixels
 * @param shape - the shape
 */
function trace(context: CanvasRenderingContext2D, shape: Raw): void {
  const x = num(shape, "x");
  const y = num(shape, "y");
  const width = num(shape, "width");
  const height = num(shape, "height");
  const kind = shapeOf(shape);
  context.beginPath();
  if (kind === "ellipse" || kind === "capsule") {
    context.ellipse(x + width / 2, y + height / 2, Math.max(0.01, width / 2), Math.max(0.01, height / 2), 0, 0, Math.PI * 2);
  } else if (kind === "point") {
    context.arc(x, y, 1, 0, Math.PI * 2);
  } else if (kind === "polygon" || kind === "polyline") {
    const flat = Array.isArray(shape.points) ? shape.points.filter((value): value is number => typeof value === "number") : [];
    for (let index = 0; index + 1 < flat.length; index += 2) {
      const px = x + (flat[index] ?? 0);
      const py = y + (flat[index + 1] ?? 0);
      if (index === 0) {
        context.moveTo(px, py);
      } else {
        context.lineTo(px, py);
      }
    }
    if (kind === "polygon") {
      context.closePath();
    }
  } else {
    context.rect(x, y, width, height);
  }
}

/** The properties of {@link CollisionEditor}. */
export interface CollisionEditorProps {
  /** The tileset. */
  readonly tileset: TilesetJson;
  /** The tile. */
  readonly id: number;
  /** Looks up decoded images. */
  readonly image: ImageOf;
  /** The tile's stored shapes. */
  readonly shapes: readonly Raw[];
  /** Whether the person may change them. */
  readonly canEdit: boolean;
  /**
   * Changes the shapes as one labeled step.
   *
   * @param update - computes the next shapes from the shapes as they are stored at that moment, without modifying
   *   them; returns its argument when nothing changes, and `null` when the shape it is about is gone
   * @param removed - the name of the shape a removal takes away, such as "Rectangle 2", or `null` for any other change
   * @param decided - whether the value is the person's decision against a value another person stored meanwhile,
   *   which that person is told of; `false` when absent
   * @returns what became of the change
   */
  readonly onEdit: (update: (shapes: readonly Raw[]) => readonly Raw[] | null, removed: string | null, decided?: boolean) => CommitOutcome;
}

/**
 * Returns the React key of every shape's row: the shape's number in the file, which stays with the shape when others
 * are removed or added; a shape without one, or with one another shape carries too, is told apart by its position.
 *
 * @param shapes - the shapes
 * @returns the keys, in the shapes' order
 */
function rowKeys(shapes: readonly Raw[]): string[] {
  const seen = new Map<number, number>();
  return shapes.map((shape, index) => {
    if (typeof shape.tmxId !== "number") {
      return `at-${String(index)}`;
    }
    const before = seen.get(shape.tmxId) ?? 0;
    seen.set(shape.tmxId, before + 1);
    return before === 0 ? `id-${String(shape.tmxId)}` : `id-${String(shape.tmxId)}-${String(before)}`;
  });
}

/**
 * Finds a shape a row showed among the shapes as they are stored now.
 *
 * @param now - the stored shapes
 * @param shape - the shape as the row showed it
 * @param index - the position the row showed it at
 * @returns its position now, or -1 when it is gone
 */
function shapeNow(now: readonly Raw[], shape: Raw, index: number): number {
  if (typeof shape.tmxId === "number") {
    return now.findIndex((other) => other.tmxId === shape.tmxId);
  }
  // A shape without a number is the one at its position only while it is still what the row showed.
  return JSON.stringify(now[index]) === JSON.stringify(shape) ? index : -1;
}

/**
 * Edits a tile's collision shapes.
 *
 * @param props - the tile, its shapes and how to store a change
 * @returns the editor
 */
export function CollisionEditor(props: CollisionEditorProps): ReactElement {
  const t = messages.useT();
  const { tileset, id, image, shapes, canEdit, onEdit } = props;
  const keys = rowKeys(shapes);
  const size = tileSize(tileset, id);
  const zoom = Math.max(1, Math.min(16, Math.floor(MAX_SIDE / Math.max(size.width, size.height))));
  const focusAfter = useFocusAfterRender();
  const removeId = (index: number): string => `shape-${String(id)}-${String(index)}-remove`;
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [kind, setKind] = useState<DrawnShape>("rectangle");
  // A gesture in progress, by the pixels under the pointer where it started and where it is now; both belong to it.
  const [draft, setDraft] = useState<Gesture | null>(null);
  // The selected shape, by its row key, so it stays selected when another person adds or removes another shape.
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [cursor, setCursor] = useState<string>("crosshair");
  const selected = selectedKey === null ? -1 : keys.indexOf(selectedKey);
  const kindId = useId();
  const hintId = useId();
  // Says why a gesture did nothing: a drag of no size, a drag withdrawn with Escape.
  const [notice, setNotice] = useState<string | null>(null);
  // The person's collision color, or the one they are moving through in the browser's picker.
  const [storedColor] = useCollisionColor();
  const [preview, setPreview] = useState<string | null>(null);
  const color = preview ?? storedColor;

  useEffect(() => {
    const canvas = canvasRef.current;
    const context = canvas?.getContext("2d") ?? null;
    if (canvas === null || context === null) {
      return;
    }
    const ratio = window.devicePixelRatio || 1;
    canvas.width = Math.round(size.width * zoom * ratio);
    canvas.height = Math.round(size.height * zoom * ratio);
    const scale = zoom * ratio;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.setTransform(scale, 0, 0, scale, 0, 0);
    drawTile(context, tileset, id, image, 0, 0, size.width, size.height);
    const accent = getComputedStyle(canvas).getPropertyValue("--primary").trim() || "#145ec1";
    const pixel = 1 / scale;
    // Shapes are drawn in the person's collision color: a wash, a halo that stands apart from the color and a line of
    // the color, so they read in both themes and on light, dark and busy tile art.
    const style = collisionStyle(color);
    const shown = shownShapes(shapes, keys, draft);
    shown.forEach((shape, index) => {
      trace(context, shape);
      paintCollision(context, style, pixel, { fill: shapeOf(shape) !== "polyline", selected: index === selected });
    });
    // A shape being drawn is a draft, in the accent and dashed, until the button is let go.
    if (draft !== null && draft.kind === "draw") {
      trace(context, { shape: kind, ...areaOf(draft) });
      context.fillStyle = "rgb(255 255 255 / 0.25)";
      context.fill();
      context.lineWidth = 3 * pixel;
      context.strokeStyle = "#ffffff";
      context.stroke();
      context.setLineDash([4 * pixel, 3 * pixel]);
      context.lineWidth = 2 * pixel;
      context.strokeStyle = accent;
      context.stroke();
      context.setLineDash([]);
    }
    // The selected shape carries a black-and-white frame just outside its box, the same in every color, and a handle at
    // each corner where a drag resizes it, as Tiled's do.
    const chosen = selected < 0 ? undefined : shown[selected];
    if (chosen !== undefined) {
      paintSelection(context, boundsOf(chosen), pixel, size, SIZED.has(shapeOf(chosen)));
    }
    // The row keys are derived from the shapes, so the shapes stand for them here.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tileset, id, image, shapes, size.width, size.height, zoom, draft, kind, selected, color]);

  // The pixel under the pointer, wherever inside it the pointer is; a pointer past the edge counts as the edge's pixel.
  const pixelAt = (clientX: number, clientY: number, target: HTMLElement): { x: number; y: number } => {
    const point = pointIn(target, clientX, clientY);
    return {
      x: Math.max(0, Math.min(size.width - 1, Math.floor(point.x / zoom))),
      y: Math.max(0, Math.min(size.height - 1, Math.floor(point.y / zoom))),
    };
  };
  // The topmost shape under a point in tile pixels, by its box; a point counts within a pixel and a half of it.
  const shapeAt = (x: number, y: number): number => {
    for (let index = shapes.length - 1; index >= 0; index--) {
      const shape = shapes[index];
      if (shape !== undefined && boxOf(shape).contains(x, y)) {
        return index;
      }
    }
    return -1;
  };
  // The corner of the selected shape within reach of a point in CSS pixels, or null.
  const cornerAt = (cssX: number, cssY: number): Corner | null => {
    const shape = selected < 0 ? undefined : shapes[selected];
    if (shape === undefined || !SIZED.has(shapeOf(shape))) {
      return null;
    }
    const names: readonly Corner[] = ["nw", "ne", "sw", "se"];
    // The handles stand just outside the shape's box, or at its corner at the tile's edge; a press within reach of
    // either takes the corner.
    const ratio = window.devicePixelRatio || 1;
    const scale = zoom * ratio;
    const handles = selectionCorners(boundsOf(shape), 1 / scale, size);
    const found = cornersOf(shape).findIndex(([cx, cy], index) => {
      const [hx, hy] = handles[index] ?? [cx, cy];
      const near = (x: number, y: number): boolean => Math.abs(x * zoom - cssX) <= CORNER_REACH && Math.abs(y * zoom - cssY) <= CORNER_REACH;
      return near(cx, cy) || near(hx, hy);
    });
    return found < 0 ? null : (names[found] ?? null);
  };
  const nameOf = (index: number): string => {
    const shape = shapes[index];
    return shape === undefined ? "" : t("tilesetEdit.collision.shape", { shape: shapeWords(t, shape), number: index + 1 });
  };
  // Moves a shape by whole pixels, found again among the shapes as they are stored at that moment.
  const moveShape = (shape: Raw, index: number, dx: number, dy: number): void =>
    edit((now) => {
      const at = shapeNow(now, shape, index);
      return at < 0 ? null : now.map((other, position) => (position === at ? { ...other, x: num(other, "x") + dx, y: num(other, "y") + dy } : other));
    }, null);
  const resizeShape = (shape: Raw, index: number, area: { x: number; y: number; width: number; height: number }): void =>
    edit((now) => {
      const at = shapeNow(now, shape, index);
      return at < 0 ? null : now.map((other, position) => (position === at ? { ...other, ...area } : other));
    }, null);

  // A change from a button or a drag that found its shape gone says so here; a field says it itself, with its text.
  const edit = (update: (now: readonly Raw[]) => readonly Raw[] | null, removed: string | null): void => {
    if (onEdit(update, removed) === "gone") {
      setNotice(t("tilesetEdit.notice.gone"));
    }
  };
  // A new shape goes after the shapes stored at that moment. It is numbered and ordered past the shapes shown as
  // well, which hold the person's side of an open conflict, so it never takes the number of a shape still in question.
  const add = (x: number, y: number, width: number, height: number): void =>
    edit((now) => {
      const all = [...now, ...shapes];
      const tmxId = all.reduce((highest, shape) => (typeof shape.tmxId === "number" ? Math.max(highest, shape.tmxId) : highest), 0) + 1;
      return [...now, kind === "rectangle" ? { tmxId, x, y, width, height, order: orderAfter(all) } : { tmxId, x, y, width, height, shape: "ellipse", order: orderAfter(all) }];
    }, null);

  const numberCheck = (text: string): string | null => (text.trim() !== "" && Number.isFinite(Number(text.replace(",", "."))) ? null : t("tilesetEdit.collision.numberProblem"));
  const sizeCheck = (text: string): string | null => numberCheck(text) ?? (Number(text.replace(",", ".")) < 0 ? t("tilesetEdit.collision.sizeProblem") : null);
  const replace = (shape: Raw, index: number, field: string, text: string, decided = false): CommitOutcome =>
    onEdit((now) => {
      const at = shapeNow(now, shape, index);
      const value = Number(text.replace(",", "."));
      if (at < 0) {
        return null;
      }
      return now[at]?.[field] === value ? now : now.map((other, position) => (position === at ? { ...other, [field]: value } : other));
    }, null, decided);
  const removeShape = (shape: Raw, index: number, name: string, fromRow = true): void => {
    // The removed row's button goes away; the focus goes to the shape that takes its place, or to "Cover the whole
    // tile", never to the page. Delete on the enlarged tile keeps the focus there.
    if (fromRow) {
      focusAfter(removeId(index), removeId(index - 1), `shape-${String(id)}-whole`);
    }
    edit((now) => {
      const at = shapeNow(now, shape, index);
      return at < 0 ? null : now.filter((_, position) => position !== at);
    }, name);
  };

  return (
    <div className="flex flex-col gap-2">
      <div
        role="img"
        aria-label={t("tilesetEdit.collision.canvas", { id })}
        aria-describedby={canEdit ? hintId : undefined}
        tabIndex={canEdit ? 0 : undefined}
        className={`relative self-start rounded-[6px] border border-border bg-muted outline-none focus-visible:ring-2 focus-visible:ring-ring ${canEdit ? "touch-none" : ""}`}
        style={{ width: size.width * zoom, height: size.height * zoom, cursor: canEdit ? cursor : undefined }}
        onKeyDown={(event) => {
          if (event.key === "Escape" && draft !== null) {
            event.preventDefault();
            event.stopPropagation();
            setDraft(null);
            setNotice(t("tilesetEdit.collision.withdrawn"));
            return;
          }
          const shape = selected < 0 ? undefined : shapes[selected];
          if (shape === undefined || !canEdit || event.ctrlKey || event.metaKey || event.altKey) {
            return;
          }
          if (event.key === "Escape") {
            event.preventDefault();
            event.stopPropagation();
            setSelectedKey(null);
            setNotice(null);
          } else if (event.key === "Delete" || event.key === "Backspace") {
            event.preventDefault();
            event.stopPropagation();
            setSelectedKey(null);
            removeShape(shape, selected, nameOf(selected), false);
          } else if (event.key.startsWith("Arrow")) {
            event.preventDefault();
            event.stopPropagation();
            const step = event.shiftKey ? 8 : 1;
            const dx = event.key === "ArrowLeft" ? -step : event.key === "ArrowRight" ? step : 0;
            const dy = event.key === "ArrowUp" ? -step : event.key === "ArrowDown" ? step : 0;
            moveShape(shape, selected, dx, dy);
          }
        }}
        onPointerDown={(event) => {
          if (!canEdit || event.button !== 0) {
            return;
          }
          event.currentTarget.focus();
          setNotice(null);
          capturePointer(event.currentTarget, event.pointerId);
          const point = pointIn(event.currentTarget, event.clientX, event.clientY);
          const at = pixelAt(event.clientX, event.clientY, event.currentTarget);
          const span = { x0: at.x, y0: at.y, x1: at.x, y1: at.y, moved: false };
          const corner = cornerAt(point.x, point.y);
          const shape = selected < 0 ? undefined : shapes[selected];
          if (corner !== null && shape !== undefined && selectedKey !== null) {
            setDraft({ kind: "resize", key: selectedKey, index: selected, shape, corner, ...span });
            return;
          }
          const hit = shapeAt(point.x / zoom, point.y / zoom);
          const hitShape = hit < 0 ? undefined : shapes[hit];
          const hitKey = hit < 0 ? undefined : keys[hit];
          if (hitShape !== undefined && hitKey !== undefined) {
            setSelectedKey(hitKey);
            setDraft({ kind: "move", key: hitKey, index: hit, shape: hitShape, ...span });
            return;
          }
          setSelectedKey(null);
          setDraft({ kind: "draw", ...span });
        }}
        onPointerMove={(event) => {
          if (draft !== null) {
            const at = pixelAt(event.clientX, event.clientY, event.currentTarget);
            if (at.x !== draft.x1 || at.y !== draft.y1) {
              setDraft({ ...draft, x1: at.x, y1: at.y, moved: true });
            }
            return;
          }
          if (canEdit) {
            // The pointer says what a press does here: resize at a corner, move on a shape, draw elsewhere.
            const point = pointIn(event.currentTarget, event.clientX, event.clientY);
            const corner = cornerAt(point.x, point.y);
            setCursor(corner === "nw" || corner === "se" ? "nwse-resize" : corner !== null ? "nesw-resize" : shapeAt(point.x / zoom, point.y / zoom) >= 0 ? "move" : "crosshair");
          }
        }}
        onPointerUp={() => {
          if (draft === null) {
            return;
          }
          setDraft(null);
          if (draft.kind === "move") {
            // A click on a shape selects it; a drag moves it by the pixels the pointer crossed.
            if (draft.moved && (draft.x1 !== draft.x0 || draft.y1 !== draft.y0)) {
              moveShape(draft.shape, draft.index, draft.x1 - draft.x0, draft.y1 - draft.y0);
            } else {
              setNotice(t("tilesetEdit.collision.selected", { name: nameOf(draft.index) }));
            }
            return;
          }
          if (draft.kind === "resize") {
            if (draft.moved) {
              resizeShape(draft.shape, draft.index, resizedArea(draft.shape, draft.corner, draft.x1, draft.y1));
            }
            return;
          }
          // A click that never left its pixel draws nothing; a drag covers every pixel from the first to the last.
          if (draft.moved) {
            const area = areaOf(draft);
            add(area.x, area.y, area.width, area.height);
          } else {
            setNotice(t("tilesetEdit.collision.noSize"));
          }
        }}
        onPointerCancel={() => {
          if (draft !== null) {
            setDraft(null);
            setNotice(t("tilesetEdit.collision.withdrawn"));
          }
        }}
      >
        <canvas ref={canvasRef} aria-hidden className="block size-full" style={{ imageRendering: "pixelated" }} />
      </div>
      <CollisionColorPicker onPreview={setPreview} />
      {canEdit ? (
        <p id={hintId} className="max-w-[20rem] text-caption text-pretty text-text-secondary">
          {t("tilesetEdit.collision.hint")}
        </p>
      ) : null}
      {notice === null ? null : (
        <p role="status" className="text-caption text-text-secondary">
          {notice}
        </p>
      )}
      {canEdit ? (
        <div className="flex flex-wrap items-end gap-1.5">
          <span className="flex w-32 flex-col gap-1">
            <label htmlFor={kindId} className="text-caption text-text-secondary">
              {t("tilesetEdit.collision.draw")}
            </label>
            <Select
              id={kindId}
              value={kind}
              options={[
                { value: "rectangle", label: t("tilesetEdit.collision.rectangle") },
                { value: "ellipse", label: t("tilesetEdit.collision.ellipse") },
              ]}
              onValueChange={(next) => setKind(next === "ellipse" ? "ellipse" : "rectangle")}
              className="h-7"
            />
          </span>
          <button
            type="button"
            id={`shape-${String(id)}-whole`}
            onClick={() => add(0, 0, size.width, size.height)}
            className="inline-flex h-7 items-center gap-1.5 rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-4"
          >
            <Maximize2 aria-hidden />
            {t("tilesetEdit.collision.whole")}
          </button>
        </div>
      ) : null}
      {shapes.length === 0 ? <p className="text-caption text-text-secondary">{t("tilesetEdit.collision.none")}</p> : null}
      {canEdit && shapes.some((shape) => SIZED.has(shapeOf(shape))) ? (
        // The fields of every shape share these headings, so the four numbers read as what they are.
        <div aria-hidden className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] gap-2">
          <span />
          <span className="grid grid-cols-4 gap-1 pe-8 text-caption text-text-secondary">
            <span>{t("tilesetEdit.collision.x")}</span>
            <span>{t("tilesetEdit.collision.y")}</span>
            <span>{t("tilesetEdit.collision.width")}</span>
            <span>{t("tilesetEdit.collision.height")}</span>
          </span>
        </div>
      ) : null}
      {shapes.map((shape, index) => {
        const words = shapeWords(t, shape);
        const number = index + 1;
        const name = t("tilesetEdit.collision.shape", { shape: words, number });
        const remove = canEdit ? (
          <IconButton id={removeId(index)} label={t("tilesetEdit.collision.remove", { shape: words, number })} icon={<Trash2 />} tooltip className="size-7 shrink-0" onClick={() => removeShape(shape, index, name)} />
        ) : null;
        if (!SIZED.has(shapeOf(shape)) || !canEdit) {
          return (
            <div key={keys[index]} className="flex items-center gap-1">
              <p className="min-w-0 flex-1 truncate text-ui text-foreground">{SIZED.has(shapeOf(shape)) ? `${name}: ${String(num(shape, "x"))}, ${String(num(shape, "y"))}, ${String(num(shape, "width"))} × ${String(num(shape, "height"))}` : t("tilesetEdit.collision.kept", { shape: words, number })}</p>
              {remove}
            </div>
          );
        }
        // A field's place in the document, where a conflict can sit; its note stands under the row of four fields.
        const placeOf = (key: string): JsonPath | undefined =>
          typeof shape.tmxId === "number" ? ["tiles", { id }, "collision", "objects", { id: shape.tmxId, key: "tmxId" }, key] : undefined;
        const field = (key: "x" | "y" | "width" | "height"): ReactElement => (
          <CommitField
            id={`shape-${String(id)}-${String(index)}-${key}`}
            label={`${name}: ${t(`tilesetEdit.collision.${key}`)}`}
            value={String(num(shape, key))}
            inputMode="decimal"
            figures
            step={1}
            check={key === "width" || key === "height" ? sizeCheck : numberCheck}
            place={placeOf(key)}
            noteId={`shape-${String(id)}-${String(index)}-${key}-conflict`}
            onCommit={(text, decided) => replace(shape, index, key, text, decided)}
          />
        );
        return (
          <Row key={keys[index]} label={name} actions={remove}>
            <span className="flex min-w-0 flex-1 flex-col gap-1">
              <span className="grid min-w-0 grid-cols-4 gap-1">
                {field("x")}
                {field("y")}
                {field("width")}
                {field("height")}
              </span>
              {(["x", "y", "width", "height"] as const).map((key) => (
                <FieldConflictNote key={key} place={placeOf(key)} id={`shape-${String(id)}-${String(index)}-${key}-conflict`} />
              ))}
            </span>
          </Row>
        );
      })}
    </div>
  );
}

/**
 * Returns an order key after every shape's, so a new shape is drawn last, as the order keys of objects are written.
 *
 * @param shapes - the shapes
 * @returns the key
 */
function orderAfter(shapes: readonly Raw[]): string {
  const digits = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
  let highest = -1;
  for (const shape of shapes) {
    const key = typeof shape.order === "string" ? shape.order : "";
    if (key.length === 5) {
      let value = 0;
      for (const digit of key) {
        value = value * 62 + Math.max(0, digits.indexOf(digit));
      }
      highest = Math.max(highest, value);
    }
  }
  let value = highest + 1;
  let key = "";
  for (let place = 0; place < 5; place++) {
    key = (digits[value % 62] ?? "0") + key;
    value = Math.floor(value / 62);
  }
  return key;
}

/**
 * The area a drawing covers: every pixel from the one it started on to the one the pointer is on, both included.
 *
 * @param draft - the pixels where the drawing started and where it is now
 * @returns the area's top left pixel and its size in pixels
 */
function areaOf(draft: { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number }): { x: number; y: number; width: number; height: number } {
  return {
    x: Math.min(draft.x0, draft.x1),
    y: Math.min(draft.y0, draft.y1),
    width: Math.abs(draft.x1 - draft.x0) + 1,
    height: Math.abs(draft.y1 - draft.y0) + 1,
  };
}

/**
 * The box of a shape in tile pixels, and whether a point lies in it.
 *
 * @param shape - the shape
 * @returns its box; a point's box reaches a pixel and a half around it, a polygon's spans its points
 */
function boxOf(shape: Raw): { readonly contains: (x: number, y: number) => boolean } {
  const x = num(shape, "x");
  const y = num(shape, "y");
  const kind = shapeOf(shape);
  if (kind === "point") {
    return { contains: (px, py) => Math.abs(px - x) <= 1.5 && Math.abs(py - y) <= 1.5 };
  }
  if (kind === "polygon" || kind === "polyline") {
    const flat = Array.isArray(shape.points) ? shape.points.filter((value): value is number => typeof value === "number") : [];
    const xs = flat.filter((_, index) => index % 2 === 0).map((value) => x + value);
    const ys = flat.filter((_, index) => index % 2 === 1).map((value) => y + value);
    const [left, right, top, bottom] = [Math.min(...xs, x), Math.max(...xs, x), Math.min(...ys, y), Math.max(...ys, y)];
    return { contains: (px, py) => px >= left - 0.5 && px <= right + 0.5 && py >= top - 0.5 && py <= bottom + 0.5 };
  }
  const width = num(shape, "width");
  const height = num(shape, "height");
  return { contains: (px, py) => px >= x && px <= x + width && py >= y && py <= y + height };
}

/**
 * The box a shape covers in tile pixels, which its selection frame surrounds.
 *
 * @param shape - the shape
 * @returns the box; a point's reaches a pixel around it, a polygon's or a line's spans its points
 */
function boundsOf(shape: Raw): { x: number; y: number; width: number; height: number } {
  const x = num(shape, "x");
  const y = num(shape, "y");
  const kind = shapeOf(shape);
  if (kind === "point") {
    return { x: x - 1, y: y - 1, width: 2, height: 2 };
  }
  if (kind === "polygon" || kind === "polyline") {
    const flat = Array.isArray(shape.points) ? shape.points.filter((value): value is number => typeof value === "number") : [];
    const xs = flat.filter((_, index) => index % 2 === 0).map((value) => x + value);
    const ys = flat.filter((_, index) => index % 2 === 1).map((value) => y + value);
    const left = Math.min(...xs, x);
    const top = Math.min(...ys, y);
    return { x: left, y: top, width: Math.max(...xs, x) - left, height: Math.max(...ys, y) - top };
  }
  return { x, y, width: num(shape, "width"), height: num(shape, "height") };
}

/**
 * The corners of a shape's box in tile pixels: north-west, north-east, south-west, south-east.
 *
 * @param shape - a rectangle or an ellipse
 * @returns the four corners
 */
function cornersOf(shape: Raw): readonly (readonly [number, number])[] {
  const x = num(shape, "x");
  const y = num(shape, "y");
  const right = x + num(shape, "width");
  const bottom = y + num(shape, "height");
  return [[x, y], [right, y], [x, bottom], [right, bottom]];
}

/**
 * The box a shape takes when one corner is dragged to a pixel: the pixel at the opposite corner stays, and the box
 * covers it, the pixel under the pointer and every pixel between them, as a drawing does.
 *
 * @param shape - the shape as the gesture found it
 * @param corner - the corner dragged
 * @param x - the pixel column under the pointer
 * @param y - the pixel row under the pointer
 * @returns the new box
 */
export function resizedArea(shape: Raw, corner: Corner, x: number, y: number): { x: number; y: number; width: number; height: number } {
  const left = Math.floor(num(shape, "x"));
  const top = Math.floor(num(shape, "y"));
  const right = Math.max(left, Math.ceil(num(shape, "x") + num(shape, "width")) - 1);
  const bottom = Math.max(top, Math.ceil(num(shape, "y") + num(shape, "height")) - 1);
  const fixedX = corner === "nw" || corner === "sw" ? right : left;
  const fixedY = corner === "nw" || corner === "ne" ? bottom : top;
  return areaOf({ x0: fixedX, y0: fixedY, x1: x, y1: y });
}

/**
 * The shapes as a gesture in progress shows them: the moved or resized shape where the pointer has it.
 *
 * @param shapes - the stored shapes
 * @param keys - their row keys
 * @param gesture - the gesture, or `null`
 * @returns the shapes to draw
 */
function shownShapes(shapes: readonly Raw[], keys: readonly string[], gesture: Gesture | null): readonly Raw[] {
  if (gesture === null || gesture.kind === "draw" || !gesture.moved) {
    return shapes;
  }
  const at = keys.indexOf(gesture.key);
  if (at < 0) {
    return shapes;
  }
  const changed =
    gesture.kind === "move"
      ? { ...gesture.shape, x: num(gesture.shape, "x") + gesture.x1 - gesture.x0, y: num(gesture.shape, "y") + gesture.y1 - gesture.y0 }
      : { ...gesture.shape, ...resizedArea(gesture.shape, gesture.corner, gesture.x1, gesture.y1) };
  return shapes.map((shape, index) => (index === at ? changed : shape));
}
