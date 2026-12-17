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
 * Comments drawn on the map through its painter: the marks and pins of the threads, baked with the map, and the marks
 * a person is drawing and the thread they look at, drawn on every frame.
 *
 * @remarks
 * Open threads take progress cyan, the color of what needs someone's look; the thread a person looks at and the marks
 * they draw take cobalt, "you, here", while the other threads step back. Resolved threads, when the person asks for
 * them, are a quiet dashed ink outline. Every stroke runs on a halo of the paper color, so it keeps its contrast on
 * any tile in both themes; arrowheads and marks of a single cell also carry an icon of a fixed screen size, so they stay
 * readable at an overview zoom. The overlay is drawn in front of the map's object icons. Every item carries words for
 * the keyboard cursor.
 *
 * @packageDocumentation
 */

import type { ChunkRect, WorldPoint, WorldRect } from "../render/geometry.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { MapPainter, PaintColor } from "../render/painter.ts";
import { blockOutline } from "../view/canvas/overlays.ts";
import type { StageOverlay } from "../view/canvas/stage.ts";
import type { DraftPending } from "./draft.ts";
import { pinPoint, worldBounds } from "./region.ts";
import type { CommentRegion, RegionMark, RegionPoint } from "./region.ts";

/** The paths of the pin's icon, Lucide's `message-square-text`, in a 24 by 24 box. */
export const PIN_ICON: readonly string[] = Object.freeze([
  "M22 17a2 2 0 0 1-2 2H6.828a2 2 0 0 0-1.414.586l-2.202 2.202A.71.71 0 0 1 2 21.286V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2z",
  "M7 11h10",
  "M7 15h6",
  "M7 7h8",
]);

/** A thread as the overlay draws it. */
export interface DrawnThread {
  /** The thread id. */
  readonly id: string;
  /** Where it points. */
  readonly region: CommentRegion;
  /** Whether it is resolved. */
  readonly resolved: boolean;
  /** What it is, in words: who wrote what. */
  readonly description: string;
}

/**
 * How far a thread's drawing may reach beyond its marks' shapes, in world pixels: half a stroke and its halo at the
 * smallest zoom people review at, a pin's radius, and a sketch's width. A tile records every thread this near, and the
 * renderer clips each tile's drawing to the tile, so nothing is cut at a tile's edge and nothing is drawn twice.
 */
export const MARK_REACH = 128;

/** The screen size of an arrowhead, in CSS pixels. */
const HEAD_SIZE = 18;

/** The screen size of the marker of a mark of one cell, in CSS pixels. */
const SPOT_SIZE = 12;

/** How much the paper veil over the view hides of the other threads while one is looked at. */
const VEIL = 0.45;

/** The marker of a small mark: a square, in a 24 by 24 box. */
const SPOT_ICON: readonly string[] = Object.freeze(["M6 6h12v12H6z"]);

/**
 * Turns a stored point into a world point.
 *
 * @param point - `[x, y]`
 * @returns the point
 */
function at(point: RegionPoint): WorldPoint {
  return { x: point[0], y: point[1] };
}

/**
 * Makes an arrowhead icon pointing along an angle, its tip in the middle of the icon's box.
 *
 * @param angle - the arrow's direction, in radians
 * @returns the paths
 */
export function arrowHead(angle: number): readonly string[] {
  const parts: string[] = [];
  for (const side of [-1, 1]) {
    const turn = angle + Math.PI + (side * Math.PI) / 6;
    const x = 12 + Math.cos(turn) * 10;
    const y = 12 + Math.sin(turn) * 10;
    parts.push(`M12 12L${x.toFixed(2)} ${y.toFixed(2)}`);
  }
  return [parts.join("")];
}

/**
 * Tells whether a mark covers at most one cell, which at an overview zoom shrinks to a dot.
 *
 * @param mark - the mark
 * @returns whether it is that small
 */
function small(mark: RegionMark): boolean {
  return (mark.kind === "rect" && mark.width === 1 && mark.height === 1) || (mark.kind === "cells" && mark.cells.length === 1) || mark.kind === "pin";
}

/** How a mark is drawn. */
interface MarkLook {
  /** Its color, for all but sketches, which keep their own ink. */
  readonly color: PaintColor;
  /** The words of the thread. */
  readonly description: string;
  /** Whether it is the thread the person looks at, or marks they draw. */
  readonly strong: boolean;
  /** How much it steps back, from 0 to 1; 1 by default. */
  readonly fade?: number;
}

/**
 * Draws one mark: a halo of the paper color under its stroke, its wash and stroke, and for an arrow or a mark of one
 * cell an icon of a fixed screen size.
 *
 * @param painter - the painter
 * @param geometry - the map's geometry
 * @param mark - the mark
 * @param look - its color, words, strength and fade
 */
export function drawMark(painter: MapPainter, geometry: MapGeometry, mark: RegionMark, look: MarkLook): void {
  const { color, description, strong } = look;
  const fade = look.fade ?? 1;
  // A resolved thread is quiet: an ink outline, no wash.
  const quiet = color === "ink";
  const width = quiet ? 1 : strong ? 2.5 : 1.5;
  const halo = { stroke: "paper" as const, lineWidth: width + 3, opacity: 0.85 * fade, description };
  // The wash is faint and the outline solid: one style's opacity would fade both.
  const wash = quiet ? null : { fill: color, opacity: (strong ? 0.22 : 0.14) * fade, description };
  const fill = quiet ? { stroke: color, opacity: 0.6 * fade, lineWidth: width, dashed: true, description } : { stroke: color, opacity: fade, lineWidth: width, description };
  const line = { stroke: color, lineWidth: strong ? 3 : 2, opacity: fade, description };
  switch (mark.kind) {
    case "rect": {
      const outline = blockOutline(geometry, mark.x, mark.y, mark.x + mark.width - 1, mark.y + mark.height - 1);
      painter.polygon(outline, halo);
      if (wash !== null) {
        painter.polygon(outline, wash);
      }
      painter.polygon(outline, fill);
      break;
    }
    case "cells":
      for (const [x, y] of mark.cells) {
        painter.cell(x, y, halo);
      }
      for (const [x, y] of mark.cells) {
        if (wash !== null) {
          painter.cell(x, y, wash);
        }
        painter.cell(x, y, fill);
      }
      break;
    case "pin":
      painter.circle(at(mark.at), 4, { ...halo, fill: "paper" });
      painter.circle(at(mark.at), 4, wash === null ? fill : { ...fill, fill: color });
      break;
    case "lasso":
      if (mark.points.length >= 3) {
        painter.polygon(mark.points.map(at), halo);
        if (wash !== null) {
          painter.polygon(mark.points.map(at), wash);
        }
        painter.polygon(mark.points.map(at), { ...fill, dashed: !strong });
      }
      break;
    case "arrow": {
      const from = at(mark.from);
      const to = at(mark.to);
      painter.path([from, to], { ...halo, lineWidth: line.lineWidth + 3 });
      painter.path([from, to], line);
      painter.icon({ paths: arrowHead(Math.atan2(to.y - from.y, to.x - from.x)) }, to, { size: strong ? HEAD_SIZE + 4 : HEAD_SIZE, color, description });
      break;
    }
    case "sketch":
      if (mark.points.length >= 2) {
        const points = mark.points.map(at);
        // The sketch keeps the person's ink; the thread looked at gets a cobalt edge under it.
        painter.path(points, { stroke: strong ? "accent" : "paper", lineWidth: mark.width + (strong ? 5 : 3), opacity: 0.85 * fade, description });
        painter.path(points, { stroke: { css: mark.color }, lineWidth: mark.width, opacity: fade, description });
      } else if (mark.points[0] !== undefined) {
        painter.circle(at(mark.points[0]), mark.width, { fill: { css: mark.color }, stroke: strong ? "accent" : "paper", lineWidth: 2, opacity: fade, description });
      }
      break;
  }
  if (small(mark) && mark.kind !== "pin") {
    const box = worldBounds([mark], geometry);
    if (box !== null) {
      painter.icon({ paths: SPOT_ICON }, { x: box.x + box.width / 2, y: box.y + box.height / 2 }, { size: SPOT_SIZE, color, description });
    }
  }
}

/**
 * Tells whether two world rectangles meet.
 *
 * @param a - one
 * @param b - the other
 * @returns `true` when they overlap or touch
 */
function meets(a: WorldRect, b: WorldRect): boolean {
  return a.x <= b.x + b.width && b.x <= a.x + a.width && a.y <= b.y + b.height && b.y <= a.y + a.height;
}

/**
 * Widens a rectangle on every side.
 *
 * @param rect - the rectangle
 * @param by - how far, in world pixels
 * @returns the wider rectangle
 */
function padded(rect: WorldRect, by: number): WorldRect {
  return { x: rect.x - by, y: rect.y - by, width: rect.width + 2 * by, height: rect.height + 2 * by };
}

/**
 * Makes the overlay of the threads: their marks and a pin at each, baked with the map, in front of the object icons.
 *
 * @param geometry - the map's geometry
 * @param threads - the threads to draw
 * @returns the overlay
 */
export function threadsOverlay(geometry: MapGeometry, threads: readonly DrawnThread[]): StageOverlay {
  const placed = threads.flatMap((thread) => {
    const box = worldBounds(thread.region.marks, geometry);
    const pin = pinPoint(thread.region, geometry);
    return box === null || pin === null ? [] : [{ thread, box: padded(box, MARK_REACH), pin }];
  });
  return {
    id: "core.map.comments",
    front: true,
    drawChunk(painter: MapPainter, tile: ChunkRect): void {
      for (const { thread, box, pin } of placed) {
        const color: PaintColor = thread.resolved ? "ink" : "progress";
        if (meets(box, tile)) {
          for (const mark of thread.region.marks) {
            drawMark(painter, geometry, mark, { color, description: thread.description, strong: false });
          }
        }
        // Icons keep their screen size and are not clipped, so each is recorded by the tile its point lies in.
        if (pin.x >= tile.x && pin.x < tile.x + tile.width && pin.y >= tile.y && pin.y < tile.y + tile.height) {
          painter.icon({ paths: PIN_ICON }, pin, { size: 18, color, description: thread.description });
        }
      }
    },
  };
}

/** What the live overlay draws on every frame. */
export interface LiveMarks {
  /** The marks drawn so far. */
  readonly marks: readonly RegionMark[];
  /** The gesture in progress. */
  readonly pending: DraftPending | null;
  /** The color of a sketch in progress. */
  readonly color: string;
  /** The thread the person looks at, or `null`. */
  readonly focused: DrawnThread | null;
}

/**
 * Makes the overlay of what the person draws and looks at, drawn on every frame in front of the object icons.
 *
 * @param geometry - the map's geometry
 * @param read - returns what to draw now
 * @param words - what the marks are, in words
 * @returns the overlay
 */
export function liveMarksOverlay(geometry: MapGeometry, read: () => LiveMarks, words: { readonly draft: string }): StageOverlay {
  const draft = { color: "accent" as const, description: words.draft, strong: true };
  return {
    id: "core.map.comment-draft",
    front: true,
    drawLive(painter: MapPainter, view: WorldRect): void {
      const now = read();
      if (now.focused !== null) {
        // A veil of the paper color steps the map and the other threads back; the thread looked at comes on top.
        painter.rect(view, { fill: "paper", opacity: VEIL, description: now.focused.description });
        const look = { color: "accent" as const, description: now.focused.description, strong: true };
        for (const mark of now.focused.region.marks) {
          drawMark(painter, geometry, mark, look);
        }
        const pin = pinPoint(now.focused.region, geometry);
        if (pin !== null) {
          painter.icon({ paths: PIN_ICON }, pin, { size: 24, color: "accent", description: now.focused.description });
        }
      }
      for (const mark of now.marks) {
        drawMark(painter, geometry, mark, draft);
      }
      const pending = now.pending;
      if (pending === null) {
        return;
      }
      switch (pending.kind) {
        case "rect": {
          const x0 = Math.min(pending.anchor.x, pending.to.x);
          const y0 = Math.min(pending.anchor.y, pending.to.y);
          const width = Math.abs(pending.to.x - pending.anchor.x) + 1;
          const height = Math.abs(pending.to.y - pending.anchor.y) + 1;
          drawMark(painter, geometry, { kind: "rect", x: x0, y: y0, width, height }, draft);
          break;
        }
        case "cells":
          drawMark(painter, geometry, { kind: "cells", cells: pending.cells }, draft);
          break;
        case "lasso":
          if (pending.points.length >= 2) {
            painter.path(pending.points.map(at), { stroke: "paper", lineWidth: 5, opacity: 0.85, description: words.draft });
            painter.path(pending.points.map(at), { stroke: "accent", lineWidth: 2, dashed: true, description: words.draft });
          } else if (pending.points[0] !== undefined) {
            painter.circle(at(pending.points[0]), 3, { fill: "accent", stroke: "paper", lineWidth: 2, description: words.draft });
          }
          break;
        case "arrow":
          drawMark(painter, geometry, { kind: "arrow", from: pending.from, to: pending.to }, draft);
          break;
        case "sketch":
          drawMark(painter, geometry, { kind: "sketch", points: pending.points, color: now.color, width: 3 }, draft);
          break;
      }
    },
  };
}
