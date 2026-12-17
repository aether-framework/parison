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
 * The tiles of one tileset drawn as a palette: the sheet of an image-based tileset with its grid, or the images of a
 * collection in a wrapping grid, with a tile cursor for pointer and keyboard.
 *
 * @remarks
 * The palette is a canvas, so a sheet of thousands of tiles costs one image. It is one focusable element whose arrow
 * keys walk the tiles; the tile under the pointer or the cursor is reported to the caller, which shows its details and
 * says them in its live region.
 *
 * @packageDocumentation
 */

import { useEffect, useMemo, useRef } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, ReactElement } from "react";

import type { FileRef, TilesetJson } from "../../model/head.ts";
import { capturePointer, pointIn } from "../canvas/pointer.ts";

/** A tile's place in the palette, in unzoomed pixels. */
export interface PaletteCell {
  /** The tile's local id. */
  readonly id: number;
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** How a palette lays its tiles out. */
export interface PaletteLayout {
  /** The tiles, in id order. */
  readonly cells: readonly PaletteCell[];
  /** The columns, for the arrow keys. */
  readonly columns: number;
  /** The width of everything, unzoomed. */
  readonly width: number;
  /** The height of everything, unzoomed. */
  readonly height: number;
}

/** The gap between the images of a collection, unzoomed. */
const COLLECTION_GAP = 2;

/**
 * Lays a tileset's tiles out: in the sheet's own places for an image-based tileset, in a wrapping grid of equal cells
 * for a collection.
 *
 * @param tileset - the tileset
 * @param availableWidth - the room across, in unzoomed pixels, for a collection's grid
 * @returns the layout
 */
export function paletteLayout(tileset: TilesetJson, availableWidth: number): PaletteLayout {
  const tw = tileset.tileWidth;
  const th = tileset.tileHeight;
  if (tileset.columns > 0) {
    const rows = Math.ceil(tileset.tileCount / tileset.columns);
    const cells: PaletteCell[] = [];
    for (let id = 0; id < tileset.tileCount; id++) {
      const column = id % tileset.columns;
      const row = Math.floor(id / tileset.columns);
      cells.push({ id, x: tileset.margin + column * (tw + tileset.spacing), y: tileset.margin + row * (th + tileset.spacing), width: tw, height: th });
    }
    return {
      cells,
      columns: tileset.columns,
      width: tileset.margin * 2 + tileset.columns * tw + Math.max(0, tileset.columns - 1) * tileset.spacing,
      height: tileset.margin * 2 + rows * th + Math.max(0, rows - 1) * tileset.spacing,
    };
  }
  const ids = [...tileset.tiles.values()].filter((tile) => tile.image !== null).map((tile) => tile.id).sort((a, b) => a - b);
  const columns = Math.max(1, Math.floor((availableWidth + COLLECTION_GAP) / (tw + COLLECTION_GAP)));
  const cells = ids.map((id, index) => ({
    id,
    x: (index % columns) * (tw + COLLECTION_GAP),
    y: Math.floor(index / columns) * (th + COLLECTION_GAP),
    width: tw,
    height: th,
  }));
  const rows = Math.ceil(ids.length / columns);
  return { cells, columns, width: Math.min(ids.length, columns) * (tw + COLLECTION_GAP), height: rows * (th + COLLECTION_GAP) };
}

/** The most tiles a palette marks for live demos, one empty element each. */
const MAX_MARKED_TILES = 64;

/** The longest side a palette's canvas may have, in device pixels, well within every browser's canvas limits. */
export const MAX_PALETTE_SIDE = 8192;

/**
 * Returns the largest zoom at which a tileset's palette fits a canvas of {@link MAX_PALETTE_SIDE} pixels per side.
 *
 * @param tileset - the tileset
 * @param width - the room across a collection wraps in, in CSS pixels
 * @param pixelRatio - the device pixel ratio
 * @returns the largest zoom
 */
export function maxPaletteZoom(tileset: TilesetJson, width: number, pixelRatio: number): number {
  const layout = paletteLayout(tileset, width);
  return MAX_PALETTE_SIDE / (Math.max(1, layout.width, layout.height) * Math.max(1, pixelRatio));
}

/** The properties of {@link TilePalette}. */
export interface TilePaletteProps {
  /** The tileset. */
  readonly tileset: TilesetJson;
  /**
   * Returns the decoded image of a file.
   *
   * @param ref - the file, or `null`
   * @returns the image, or `null`
   */
  readonly image: (ref: FileRef | null) => CanvasImageSource | null;
  /** The zoom. */
  readonly zoom: number;
  /** The room across, in CSS pixels, a collection wraps in. */
  readonly width: number;
  /** The tile under the keyboard cursor, or `null`. */
  readonly cursor: number | null;
  /** The tile under the pointer, or `null`. */
  readonly hover: number | null;
  /**
   * Called when the pointer moves onto a tile or off every tile.
   *
   * @param id - the tile, or `null`
   */
  readonly onHover: (id: number | null) => void;
  /**
   * Called when the cursor moves to a tile, by a click or the arrow keys.
   *
   * @param id - the tile
   * @param how - `key` for the arrow keys alone, `range` when Shift and the arrows stretch a block, `click` for a click
   *   (followed by `onClickTile`) and `mark` for the press of a mark
   */
  readonly onCursor: (id: number, how: "key" | "range" | "click" | "mark") => void;
  /** The palette's accessible name. */
  readonly label: string;
  /**
   * The block of tiles chosen as the stamp, from one corner's tile to the other's, or `null`; shown outlined.
   *
   * @defaultValue `null`
   */
  readonly range?: { readonly from: number; readonly to: number } | null;
  /**
   * Called while a block of tiles is chosen: on a press, as the pointer or Shift and the arrows stretch it, and with
   * `done` when the press ends. Without it, the palette only points at tiles.
   *
   * @param from - the tile the block started at
   * @param to - the tile it reaches to
   * @param done - whether the choice is complete
   * @param byKey - whether Shift and an arrow key stretched the block, whose start the owner may keep as its anchor
   */
  readonly onRange?: (from: number, to: number, done: boolean, byKey?: boolean) => void;
  /** Called on Enter, to take the tile under the cursor or the block as the stamp. */
  readonly onTake?: () => void;
  /** The id of the element that says how the keys work. */
  readonly describedBy?: string;
  /**
   * Draws over a tile after the tiles and the grid, such as the terrains marked on it; called for every tile, in
   * unzoomed pixels, with the context scaled to the zoom.
   *
   * @param context - the palette's context
   * @param cell - the tile's place
   * @param scale - device pixels per unzoomed pixel, for line widths
   */
  readonly decorate?: (context: CanvasRenderingContext2D, cell: PaletteCell, scale: number) => void;
  /**
   * Marks the place of a tile under the pointer instead of choosing tiles: called on a press, while the pressed pointer
   * moves, and on the release. Takes the place of `onRange` while given.
   *
   * @param id - the tile
   * @param x - where across the tile, from 0 at its left edge to 1 at its right
   * @param y - where down the tile, from 0 at its top to 1 at its bottom
   * @param phase - the press, a move while pressed, or the release
   * @param alt - whether Alt is held, which takes marks away instead of adding them
   */
  readonly onMark?: (id: number, x: number, y: number, phase: "press" | "move" | "release", alt: boolean) => void;
  /**
   * Called on Escape, to withdraw what is under way or let go of the chosen tile.
   *
   * @returns whether the key was used, so it goes no further
   */
  readonly onEscape?: () => boolean;
  /**
   * Called when a tile is clicked, after the cursor moved to it; the arrow keys move the cursor without it.
   *
   * @param id - the tile
   * @param modifiers - whether Shift was held, and Ctrl or Cmd, which add a block or one tile to a selection
   */
  readonly onClickTile?: (id: number, modifiers: { readonly shift: boolean; readonly toggle: boolean }) => void;
  /**
   * Called when a marking drag ends without a release the palette can place, such as a cancelled touch or a lost
   * pointer capture; the marks made so far should be withdrawn and the person told.
   */
  readonly onMarkCancel?: () => void;
}

/**
 * Draws a tileset as a palette.
 *
 * @param props - the tileset, its images, the zoom and the cursor
 * @returns the palette
 */
export function TilePalette(props: TilePaletteProps): ReactElement {
  const { tileset, image, width, cursor, hover, onHover, onCursor, onRange, onTake, decorate, onMark, onClickTile, onEscape, onMarkCancel } = props;
  const range = props.range ?? null;
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const pressing = useRef<{ readonly from: number; to: number } | null>(null);
  // Whether the press under way moved to another tile, so the click the browser sends after its release is the drag's.
  const dragged = useRef(false);
  const zoom = Math.min(props.zoom, maxPaletteZoom(tileset, width, window.devicePixelRatio || 1));
  const layout = useMemo(() => paletteLayout(tileset, width / zoom), [tileset, width, zoom]);
  const byId = useMemo(() => new Map(layout.cells.map((cell, index) => [cell.id, index])), [layout]);
  const cssWidth = Math.max(1, Math.round(layout.width * zoom));
  const cssHeight = Math.max(1, Math.round(layout.height * zoom));

  useEffect(() => {
    const canvas = canvasRef.current;
    if (canvas === null) {
      return;
    }
    const ratio = window.devicePixelRatio || 1;
    canvas.width = Math.round(cssWidth * ratio);
    canvas.height = Math.round(cssHeight * ratio);
    const context = canvas.getContext("2d");
    if (context === null) {
      return;
    }
    const scale = zoom * ratio;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.imageSmoothingEnabled = zoom < 1;
    context.setTransform(scale, 0, 0, scale, 0, 0);
    const style = getComputedStyle(canvas);
    const line = style.getPropertyValue("--border").trim() || "rgb(128 128 128 / 0.4)";
    const accent = style.getPropertyValue("--primary").trim() || "#145ec1";
    const ground = style.getPropertyValue("--background").trim() || "#ffffff";
    if (tileset.columns > 0) {
      const sheet = image(tileset.image?.file ?? null);
      if (sheet !== null) {
        context.drawImage(sheet, 0, 0);
      }
    } else {
      for (const cell of layout.cells) {
        const own = image(tileset.tiles.get(cell.id)?.image?.file ?? null);
        if (own !== null) {
          const ownWidth = "width" in own ? Number(own.width) : cell.width;
          const ownHeight = "height" in own ? Number(own.height) : cell.height;
          const fit = Math.min(1, cell.width / Math.max(1, ownWidth), cell.height / Math.max(1, ownHeight));
          context.drawImage(own, cell.x, cell.y + cell.height - ownHeight * fit, ownWidth * fit, ownHeight * fit);
        }
      }
    }
    context.lineWidth = 1 / scale;
    context.strokeStyle = line;
    for (const cell of layout.cells) {
      context.strokeRect(cell.x, cell.y, cell.width, cell.height);
    }
    const outline = (id: number | null, color: string, widthPx: number): void => {
      const index = id === null ? undefined : byId.get(id);
      const cell = index === undefined ? undefined : layout.cells[index];
      if (cell === undefined) {
        return;
      }
      context.lineWidth = (widthPx + 2) / scale;
      context.strokeStyle = ground;
      context.strokeRect(cell.x, cell.y, cell.width, cell.height);
      context.lineWidth = widthPx / scale;
      context.strokeStyle = color;
      context.strokeRect(cell.x, cell.y, cell.width, cell.height);
    };
    if (decorate !== undefined) {
      for (const cell of layout.cells) {
        decorate(context, cell, scale);
      }
    }
    outline(hover, style.getPropertyValue("--foreground").trim() || "#12161d", 1);
    outline(cursor, accent, 2);
    // The block chosen as the stamp: one rectangle around its corner tiles, with a tint.
    const corners = range === null ? [] : [range.from, range.to].map((id) => layout.cells[byId.get(id) ?? -1]).filter((cell) => cell !== undefined);
    const [a, b] = corners;
    if (a !== undefined && b !== undefined) {
      const left = Math.min(a.x, b.x);
      const top = Math.min(a.y, b.y);
      const right = Math.max(a.x + a.width, b.x + b.width);
      const bottom = Math.max(a.y + a.height, b.y + b.height);
      context.globalAlpha = 0.2;
      context.fillStyle = accent;
      context.fillRect(left, top, right - left, bottom - top);
      context.globalAlpha = 1;
      context.lineWidth = 4 / scale;
      context.strokeStyle = ground;
      context.strokeRect(left, top, right - left, bottom - top);
      context.lineWidth = 2 / scale;
      context.strokeStyle = accent;
      context.strokeRect(left, top, right - left, bottom - top);
    }
  }, [tileset, image, layout, byId, zoom, cssWidth, cssHeight, hover, cursor, range, decorate]);

  const cellAt = (clientX: number, clientY: number, target: HTMLElement): { readonly cell: PaletteCell; readonly x: number; readonly y: number } | null => {
    const point = pointIn(target, clientX, clientY);
    const x = point.x / zoom;
    const y = point.y / zoom;
    const cell = layout.cells.find((candidate) => x >= candidate.x && y >= candidate.y && x < candidate.x + candidate.width && y < candidate.y + candidate.height);
    return cell === undefined ? null : { cell, x: (x - cell.x) / cell.width, y: (y - cell.y) / cell.height };
  };
  const tileAt = (clientX: number, clientY: number, target: HTMLElement): number | null => cellAt(clientX, clientY, target)?.cell.id ?? null;
  const marking = useRef(false);
  // The last place a marking drag touched, so a release past the sheet's edge or in a gap still ends the drag there.
  const lastMark = useRef<{ readonly id: number; readonly x: number; readonly y: number } | null>(null);
  const cancelMarking = (): void => {
    if (marking.current) {
      marking.current = false;
      lastMark.current = null;
      onMarkCancel?.();
    }
    // A block being dragged ends with the press: hovering afterwards never stretches it.
    pressing.current = null;
    dragged.current = false;
  };

  const onKeyDown = (event: ReactKeyboardEvent<HTMLDivElement>): void => {
    const moves: Readonly<Record<string, number>> = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -layout.columns, ArrowDown: layout.columns };
    let index = cursor === null ? -1 : (byId.get(cursor) ?? -1);
    if (event.key === "Escape" && onEscape !== undefined) {
      if (onEscape()) {
        event.preventDefault();
        event.stopPropagation();
      }
      return;
    }
    if (event.key === "Enter" && onTake !== undefined) {
      event.preventDefault();
      onTake();
      return;
    }
    const move = moves[event.key];
    if (move !== undefined) {
      index = index < 0 ? 0 : Math.max(0, Math.min(layout.cells.length - 1, index + move));
    } else if (event.key === "Home") {
      index = 0;
    } else if (event.key === "End") {
      index = layout.cells.length - 1;
    } else {
      return;
    }
    event.preventDefault();
    const cell = layout.cells[index];
    if (cell !== undefined) {
      if (onRange !== undefined && event.shiftKey && move !== undefined) {
        // Shift and the arrows stretch a block from the tile the cursor was on.
        onRange(range?.from ?? cursor ?? cell.id, cell.id, true, true);
      }
      onCursor(cell.id, onRange !== undefined && event.shiftKey && move !== undefined ? "range" : "key");
      const canvas = canvasRef.current;
      const scroller = canvas?.closest<HTMLElement>("[data-palette-scroll]");
      if (scroller !== null && scroller !== undefined) {
        const left = cell.x * zoom;
        const top = cell.y * zoom;
        if (left < scroller.scrollLeft || left + cell.width * zoom > scroller.scrollLeft + scroller.clientWidth) {
          scroller.scrollLeft = Math.max(0, left - 16);
        }
        if (top < scroller.scrollTop || top + cell.height * zoom > scroller.scrollTop + scroller.clientHeight) {
          scroller.scrollTop = Math.max(0, top - 16);
        }
      }
    }
  };

  return (
    <div
      role="group"
      tabIndex={0}
      aria-label={props.label}
      aria-describedby={props.describedBy}
      onKeyDown={onKeyDown}
      onPointerDown={(event) => {
        if (onMark !== undefined) {
          const hit = cellAt(event.clientX, event.clientY, event.currentTarget);
          if (hit !== null && event.button === 0) {
            capturePointer(event.currentTarget, event.pointerId);
            marking.current = true;
            lastMark.current = { id: hit.cell.id, x: hit.x, y: hit.y };
            onCursor(hit.cell.id, "mark");
            onMark(hit.cell.id, hit.x, hit.y, "press", event.altKey);
          }
          return;
        }
        const id = tileAt(event.clientX, event.clientY, event.currentTarget);
        // Shift and Ctrl or Cmd make a click that adds to a selection; only a plain press starts a block.
        if (onRange === undefined || id === null || event.button !== 0 || event.shiftKey || event.ctrlKey || event.metaKey) {
          return;
        }
        capturePointer(event.currentTarget, event.pointerId);
        pressing.current = { from: id, to: id };
        dragged.current = false;
        // Where clicks choose tiles, a press starts a block only once the pointer moves to another tile: a plain click
        // is left to the click, which comes after the browser moved the focus, so a field being typed in is left first.
        if (onClickTile === undefined) {
          onRange(id, id, false);
        }
      }}
      onPointerMove={(event) => {
        const hit = cellAt(event.clientX, event.clientY, event.currentTarget);
        const id = hit?.cell.id ?? null;
        onHover(id);
        if (marking.current) {
          if (hit !== null) {
            lastMark.current = { id: hit.cell.id, x: hit.x, y: hit.y };
            onMark?.(hit.cell.id, hit.x, hit.y, "move", event.altKey);
          }
          return;
        }
        const pressed = pressing.current;
        if (pressed !== null && id !== null && id !== pressed.to) {
          pressed.to = id;
          dragged.current = true;
          onRange?.(pressed.from, id, false);
        }
      }}
      onPointerUp={(event) => {
        if (marking.current) {
          marking.current = false;
          const hit = cellAt(event.clientX, event.clientY, event.currentTarget);
          const at = hit === null ? lastMark.current : { id: hit.cell.id, x: hit.x, y: hit.y };
          lastMark.current = null;
          if (at !== null) {
            onMark?.(at.id, at.x, at.y, "release", event.altKey);
          }
          return;
        }
        const pressed = pressing.current;
        pressing.current = null;
        if (pressed !== null && (onClickTile === undefined || dragged.current)) {
          onRange?.(pressed.from, pressed.to, true);
        }
        if (pressed !== null && dragged.current) {
          // The click that follows belongs to the drag and is not passed on, so the cursor goes where the drag ended.
          onCursor(pressed.to, "click");
        }
      }}
      onPointerCancel={cancelMarking}
      onLostPointerCapture={() => {
        // A capture lost before the release (the window lost the pointer) ends the drag without a release; after a
        // release nothing is under way any more, and the drag's mark against the following click stays.
        if (marking.current || pressing.current !== null) {
          cancelMarking();
        }
      }}
      onPointerLeave={() => onHover(null)}
      onClick={(event) => {
        if (dragged.current) {
          // The click the browser sends after a drag's release belongs to the drag, whose block stays chosen.
          dragged.current = false;
          return;
        }
        const id = tileAt(event.clientX, event.clientY, event.currentTarget);
        if (id !== null) {
          onCursor(id, "click");
          onClickTile?.(id, { shift: event.shiftKey, toggle: event.ctrlKey || event.metaKey });
        }
      }}
      // Where a drag chooses a block or marks, a touch drags too, instead of scrolling the sheet.
      className={`relative shrink-0 rounded-[4px] outline-none focus-visible:outline-1 focus-visible:outline-solid focus-visible:outline-offset-4 focus-visible:outline-ring${onRange !== undefined || onMark !== undefined ? " touch-none" : ""}`}
      style={{ width: cssWidth, height: cssHeight }}
    >
      <canvas ref={canvasRef} aria-hidden className="block size-full" style={{ imageRendering: zoom >= 1 ? "pixelated" : "auto" }} />
      {/* A small tileset's tiles are places a live demo can point at; they are empty and take no pointer. */}
      {onRange !== undefined && layout.cells.length <= MAX_MARKED_TILES
        ? layout.cells.map((cell) => (
            <span
              key={cell.id}
              data-demo={`tile:${tileset.name}:${String(cell.id)}`}
              className="pointer-events-none absolute"
              style={{ left: cell.x * zoom, top: cell.y * zoom, width: cell.width * zoom, height: cell.height * zoom }}
            />
          ))
        : null}
    </div>
  );
}
