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
 * The ghost layer: what agents proposed for a layer, drawn see-through above it through the renderer's painter, as an
 * overlay of that layer.
 *
 * @remarks
 * Proposed tiles are drawn at reduced opacity where and as large as the layer would draw them, each tool call's area
 * gets one outline and a badge naming the agent and the person it acts for, and proposed objects are drawn as outlines
 * where they would stand. Open suggestions are outlined in the color of work waiting for review; outdated ones, which
 * can no longer be accepted, are fainter, dashed and in the color of a changed basis, with their own icon and word.
 *
 * The overlay belongs to its layer (`MapOverlay.layer`): it moves with the layer's offset and parallax and shows only
 * while the layer shows. It is baked per image tile like every static overlay, so a frame costs no more with ghosts
 * than with any other overlay, and it is never drawn into the layer's own images.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "@parison/module-sdk";

import { IMAGE_SIZE } from "../render/geometry.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { ChunkRect, MapPainter, ShapeStyle, WorldPoint, WorldRect } from "../render/paintTypes.ts";
import type { LegendEntryJson } from "../model/head.ts";
import { mapObjectOf } from "../model/objects.ts";
import type { MapObjectInfo } from "../model/objects.ts";
import { objectSpaceOf } from "../edit/objects/shapes.ts";
import type { StageOverlay } from "../view/canvas/stage.ts";
import type { CellGhost, CellGhostGroup, GhostStatus, LayerGhosts, ObjectGhost } from "./ghosts.ts";
import { outlineOf } from "./outline.ts";
import type { OutlineGrid } from "./outline.ts";

/** The id prefix of ghost overlays; the layer's id follows. */
export const GHOST_OVERLAY_PREFIX = "core.map.suggestions:";

/** The opacity of a proposed tile of an open suggestion: clearly there, clearly not yet the map. */
export const OPEN_TILE_OPACITY = 0.6;

/** The opacity of a proposed tile of an outdated suggestion. */
export const STALE_TILE_OPACITY = 0.3;

/** Lucide's `bot`, the mark of an agent's proposal. */
export const AGENT_ICON: readonly string[] = [
  "M12 8V4H8",
  "M6 8h12a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z",
  "M2 14h2",
  "M20 14h2",
  "M15 13v2",
  "M9 13v2",
];

/** Lucide's `history`, the mark of an outdated state. */
export const OUTDATED_ICON: readonly string[] = ["M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5", "M12 7v5l4 2"];

/** The layer a ghost overlay draws for. */
export interface GhostLayerInfo {
  /** The layer's id. */
  readonly id: string;
  /** Its name, as people read it. */
  readonly name: string;
  /** Its kind; image and group layers have no ghosts. */
  readonly kind: "tiles" | "data" | "objects";
  /** For a data layer, its cells per tile along each axis; 1 otherwise. */
  readonly subdivision: number;
  /** For a data layer, what its values mean. */
  readonly legend: readonly LegendEntryJson[];
}

/** What the ghost layer says, in the reader's language. */
export interface GhostWords {
  /**
   * Names an agent with the person it acts for.
   *
   * @param agent - the agent
   * @returns the name
   */
  readonly agent: (agent: AgentReference) => string;
  /**
   * The badge of a proposal on the map.
   *
   * @param agent - the agent's name
   * @param status - open or outdated
   * @returns the words
   */
  readonly badge: (agent: string, status: GhostStatus) => string;
  /**
   * Describes a group of proposed cells.
   *
   * @param agent - the agent's name
   * @param status - open or outdated
   * @param count - the cells
   * @returns the words
   */
  readonly cells: (agent: string, status: GhostStatus, count: number) => string;
  /**
   * Describes a cell proposed to be cleared.
   *
   * @param agent - the agent's name
   * @returns the words
   */
  readonly cleared: (agent: string) => string;
  /**
   * Describes a proposed value of a data layer's cell.
   *
   * @param agent - the agent's name
   * @param value - the value's name
   * @returns the words
   */
  readonly data: (agent: string, value: string) => string;
  /**
   * Describes a proposed object.
   *
   * @param agent - the agent's name
   * @param ghost - the proposal
   * @param object - the object's name
   * @returns the words
   */
  readonly object: (agent: string, ghost: ObjectGhost, object: string) => string;
  /** The name of an object without one. */
  readonly unnamedObject: string;
}

/** The objects of an object layer as they are now, for proposals to change, move or remove one. */
export interface GhostObjectSource {
  /**
   * Returns the layer's loaded objects.
   *
   * @returns the objects by id
   */
  readonly objects: () => ReadonlyMap<string, MapObjectInfo>;
  /**
   * Listens for changes of the loaded objects.
   *
   * @param listener - called after a change
   * @returns a function that stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

/** What a ghost overlay is made from. */
export interface GhostOverlayOptions {
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The layer. */
  readonly layer: GhostLayerInfo;
  /** Its ghosts. */
  readonly ghosts: LayerGhosts;
  /** The words. */
  readonly words: GhostWords;
  /**
   * How far a tile may reach beyond its cell, in world pixels, from the tilesets' tile sizes and offsets; the cells
   * near an image tile within it are drawn there too, as the layer's own images do.
   */
  readonly reach: number;
  /** The layer's objects, for an object layer. */
  readonly objects?: GhostObjectSource;
}

/** A cell to draw, with its group. */
interface PlacedCell {
  /** The group. */
  readonly group: number;
  /** The cell. */
  readonly cell: CellGhost;
}

/** The outline and badge of a group, worked out once. */
interface GroupShape {
  /** The loops of the outline. */
  readonly loops: readonly WorldPoint[][];
  /** Their bounds. */
  readonly bounds: WorldRect;
  /** Where the badge's icon stands: the outline's top left corner. */
  readonly corner: WorldPoint;
  /** What the group is, in words. */
  readonly description: string;
  /** The badge's words. */
  readonly badge: string;
}

/**
 * Returns whether a point lies in an image tile.
 *
 * @param tile - the image tile
 * @param point - the point
 * @returns `true` when the tile holds the point
 */
function holds(tile: WorldRect, point: WorldPoint): boolean {
  return point.x >= tile.x && point.x < tile.x + tile.width && point.y >= tile.y && point.y < tile.y + tile.height;
}

/**
 * Returns whether two rectangles meet, edges included.
 *
 * @param a - one
 * @param b - the other
 * @returns `true` when they meet
 */
function meets(a: WorldRect, b: WorldRect): boolean {
  return a.x <= b.x + b.width && b.x <= a.x + a.width && a.y <= b.y + b.height && b.y <= a.y + a.height;
}

/**
 * Returns the bounds of points.
 *
 * @param points - the points, at least one
 * @returns the bounds
 */
function boundsOf(points: readonly WorldPoint[]): WorldRect {
  let x0 = Infinity;
  let y0 = Infinity;
  let x1 = -Infinity;
  let y1 = -Infinity;
  for (const point of points) {
    x0 = Math.min(x0, point.x);
    y0 = Math.min(y0, point.y);
    x1 = Math.max(x1, point.x);
    y1 = Math.max(y1, point.y);
  }
  return { x: x0, y: y0, width: x1 - x0, height: y1 - y0 };
}

/**
 * Returns the outline styles of a status: a halo of paper under the line, so it reads over any tile.
 *
 * @param status - open or outdated
 * @param description - the words
 * @returns the halo and the line
 */
function outlineStyles(status: GhostStatus, description: string): readonly [ShapeStyle, ShapeStyle] {
  return status === "OPEN"
    ? [
        { stroke: "paper", lineWidth: 4, opacity: 0.7, description },
        { stroke: "progress", lineWidth: 2, description },
      ]
    : [
        { stroke: "paper", lineWidth: 4, opacity: 0.6, description },
        { stroke: "outdated", lineWidth: 2, dashed: true, description },
      ];
}

/**
 * Makes the cell shapes of a layer: the map's cells, or the finer cells of a subdivided data layer on an orthogonal
 * map.
 *
 * @param geometry - the map's geometry
 * @param subdivision - the cells per tile along each axis
 * @returns the grid, or `null` for a subdivided layer on a map that is not orthogonal, which has no ghosts drawn
 */
export function ghostGrid(geometry: MapGeometry, subdivision: number): (OutlineGrid & { readonly rect: (x: number, y: number) => WorldRect }) | null {
  if (subdivision === 1) {
    return {
      corners: (x, y) => {
        if (geometry.orientation === "orthogonal") {
          const rect = geometry.cellRect(x, y);
          return [
            { x: rect.x, y: rect.y },
            { x: rect.x + rect.width, y: rect.y },
            { x: rect.x + rect.width, y: rect.y + rect.height },
            { x: rect.x, y: rect.y + rect.height },
          ];
        }
        return geometry.cellPolygon(x, y);
      },
      cellAt: (point) => geometry.cellAt(point),
      square: geometry.orientation === "orthogonal",
      rect: (x, y) => geometry.cellRect(x, y),
    };
  }
  if (geometry.orientation !== "orthogonal" || !(subdivision > 1)) {
    return null;
  }
  const width = geometry.cellWidth / subdivision;
  const height = geometry.cellHeight / subdivision;
  const rect = (x: number, y: number): WorldRect => ({ x: x * width, y: y * height, width, height });
  return {
    corners: (x, y) => {
      const r = rect(x, y);
      return [
        { x: r.x, y: r.y },
        { x: r.x + r.width, y: r.y },
        { x: r.x + r.width, y: r.y + r.height },
        { x: r.x, y: r.y + r.height },
      ];
    },
    cellAt: (point) => ({ x: Math.floor(point.x / width), y: Math.floor(point.y / height) }),
    square: true,
    rect,
  };
}

/**
 * Makes the ghost overlay of one layer.
 *
 * @param options - the geometry, the layer, its ghosts, the words, the tiles' reach and the layer's objects
 * @returns the overlay, to be set on the stage
 */
export function ghostOverlay(options: GhostOverlayOptions): StageOverlay {
  const { geometry, layer, ghosts, words } = options;
  const reach = Math.max(0, options.reach);
  const grid = layer.kind === "objects" ? null : ghostGrid(geometry, layer.subdivision);
  const groups: readonly CellGhostGroup[] = grid === null ? [] : ghosts.cells;
  // The cells by the image tiles they reach into, so a tile looks only at its own.
  const buckets = new Map<string, PlacedCell[]>();
  if (grid !== null) {
    groups.forEach((group, index) => {
      for (const cell of group.cells) {
        const rect = grid.rect(cell.x, cell.y);
        const x0 = Math.floor((rect.x - reach) / IMAGE_SIZE);
        const y0 = Math.floor((rect.y - reach) / IMAGE_SIZE);
        const x1 = Math.floor((rect.x + rect.width + reach) / IMAGE_SIZE);
        const y1 = Math.floor((rect.y + rect.height + reach) / IMAGE_SIZE);
        for (let iy = y0; iy <= y1; iy++) {
          for (let ix = x0; ix <= x1; ix++) {
            const key = `${ix},${iy}`;
            const list = buckets.get(key) ?? [];
            list.push({ group: index, cell });
            buckets.set(key, list);
          }
        }
      }
    });
  }
  // Outlines are worked out when first drawn, once.
  let shapes: GroupShape[] | null = null;
  const shapesOf = (): GroupShape[] => {
    if (shapes !== null || grid === null) {
      return shapes ?? [];
    }
    shapes = groups.map((group) => {
      const loops = outlineOf(grid, group.cells);
      const points = loops.flat();
      const bounds = points.length === 0 ? { x: 0, y: 0, width: 0, height: 0 } : boundsOf(points);
      let corner = points[0] ?? { x: 0, y: 0 };
      for (const point of points) {
        if (point.y < corner.y || (point.y === corner.y && point.x < corner.x)) {
          corner = point;
        }
      }
      const agent = words.agent(group.agent);
      return { loops, bounds, corner, description: words.cells(agent, group.status, group.cells.length), badge: words.badge(agent, group.status) };
    });
    return shapes;
  };
  const valueName = (value: number): string => {
    const entry = layer.legend.find((candidate) => candidate.value === value);
    return entry === undefined || entry.name === "" ? String(value) : entry.name;
  };
  const space = objectSpaceOf(geometry);

  return {
    id: `${GHOST_OVERLAY_PREFIX}${layer.id}`,
    layer: layer.id,
    pending: true,
    drawChunk(painter: MapPainter, tile: ChunkRect): void {
      if (grid !== null && groups.length > 0) {
        const placed = buckets.get(`${tile.chunkX},${tile.chunkY}`) ?? [];
        const all = shapesOf();
        for (const { group: index, cell } of placed) {
          const group = groups[index] as CellGhostGroup;
          const shape = all[index] as GroupShape;
          const opacity = group.status === "OPEN" ? OPEN_TILE_OPACITY : STALE_TILE_OPACITY;
          if (cell.value === 0) {
            // A cleared cell shows as paper over the tile that would go.
            const description = words.cleared(words.agent(group.agent));
            drawCell(painter, grid, layer, cell, { fill: "paper", opacity: opacity * 0.75, description });
          } else if (layer.kind === "data") {
            const color = layer.legend.find((entry) => entry.value === cell.value)?.color;
            const description = words.data(words.agent(group.agent), valueName(cell.value));
            drawCell(painter, grid, layer, cell, { fill: color === null || color === undefined ? "progress" : { css: cssOf(color) }, opacity: opacity * 0.75, description });
          } else {
            painter.tile(cell.x, cell.y, cell.value, { opacity, description: shape.description });
          }
        }
        all.forEach((shape, index) => {
          const group = groups[index] as CellGhostGroup;
          if (shape.loops.length === 0 || !meets(shape.bounds, { x: tile.x - 4, y: tile.y - 4, width: tile.width + 8, height: tile.height + 8 })) {
            return;
          }
          const [halo, line] = outlineStyles(group.status, shape.description);
          for (const loop of shape.loops) {
            if (loop.length >= 3) {
              painter.polygon(loop, halo);
              painter.polygon(loop, line);
            }
          }
          // The badge belongs to the one image tile its corner lies in.
          if (holds(tile, shape.corner)) {
            painter.icon({ paths: group.status === "OPEN" ? AGENT_ICON : OUTDATED_ICON }, shape.corner, {
              size: 16,
              color: group.status === "OPEN" ? "progress" : "outdated",
              description: shape.description,
            });
            painter.label(shape.badge, { x: shape.bounds.x + shape.bounds.width / 2, y: shape.bounds.y }, { description: shape.description, priority: 2, minZoom: 0.125 });
          }
        });
      }
      if (layer.kind === "objects" && ghosts.objects.length > 0) {
        const current = options.objects?.objects() ?? new Map<string, MapObjectInfo>();
        for (const ghost of ghosts.objects) {
          drawObjectGhost(painter, tile, ghost, current.get(ghost.objectId) ?? null, space.toWorld, words, geometry);
        }
      }
    },
    subscribe:
      layer.kind === "objects" && options.objects !== undefined && ghosts.objects.some((ghost) => ghost.op !== "objects.create")
        ? (changed) => (options.objects as GhostObjectSource).subscribe(() => changed("all"))
        : undefined,
  };
}

/**
 * Turns a stored color, `#RRGGBB` or `#AARRGGBB`, into CSS.
 *
 * @param color - the color
 * @returns the CSS color
 */
function cssOf(color: string): string {
  return /^#[0-9a-fA-F]{8}$/.test(color) ? `#${color.slice(3)}${color.slice(1, 3)}` : color;
}

/**
 * Draws a cell of a ghost's layer as a filled shape.
 *
 * @param painter - the painter
 * @param grid - the layer's cells
 * @param layer - the layer
 * @param cell - the cell
 * @param style - the fill and words
 */
function drawCell(painter: MapPainter, grid: OutlineGrid, layer: GhostLayerInfo, cell: CellGhost, style: ShapeStyle): void {
  if (layer.subdivision === 1) {
    painter.cell(cell.x, cell.y, style);
  } else {
    painter.polygon(grid.corners(cell.x, cell.y), style);
  }
}

/** The points of an ellipse's outline. */
const ELLIPSE_STEPS = 24;

/**
 * Returns the outline of an object in object space: its corners, its points, or its ellipse; `null` for a point.
 *
 * @param object - the object
 * @param cell - the size of a cell, for a tile object without a size
 * @returns the corners, or `null`
 */
function objectCorners(object: MapObjectInfo, cell: { readonly width: number; readonly height: number }): { readonly x: number; readonly y: number }[] | null {
  const turn = (point: { readonly x: number; readonly y: number }): { x: number; y: number } => {
    if (object.rotation === 0) {
      return { x: point.x, y: point.y };
    }
    const radians = (object.rotation * Math.PI) / 180;
    const dx = point.x - object.x;
    const dy = point.y - object.y;
    return { x: object.x + dx * Math.cos(radians) - dy * Math.sin(radians), y: object.y + dx * Math.sin(radians) + dy * Math.cos(radians) };
  };
  if (object.shape === "point") {
    return null;
  }
  if ((object.shape === "polygon" || object.shape === "polyline") && object.points !== undefined && object.points.length >= 2) {
    return object.points.map((point) => turn({ x: object.x + point.x, y: object.y + point.y }));
  }
  if (object.gid !== 0) {
    const width = object.width > 0 ? object.width : cell.width;
    const height = object.height > 0 ? object.height : cell.height;
    return [
      { x: object.x, y: object.y - height },
      { x: object.x + width, y: object.y - height },
      { x: object.x + width, y: object.y },
      { x: object.x, y: object.y },
    ].map(turn);
  }
  if (object.shape === "ellipse") {
    const out: { x: number; y: number }[] = [];
    for (let step = 0; step < ELLIPSE_STEPS; step++) {
      const angle = (step / ELLIPSE_STEPS) * Math.PI * 2;
      out.push(turn({ x: object.x + object.width / 2 + (Math.cos(angle) * object.width) / 2, y: object.y + object.height / 2 + (Math.sin(angle) * object.height) / 2 }));
    }
    return out;
  }
  return [
    { x: object.x, y: object.y },
    { x: object.x + object.width, y: object.y },
    { x: object.x + object.width, y: object.y + object.height },
    { x: object.x, y: object.y + object.height },
  ].map(turn);
}

/**
 * Turns a loaded object back into the stored form its fields were read from, so changed fields can be laid over it.
 *
 * @param object - the object
 * @returns the stored form
 */
function storedOf(object: MapObjectInfo): Record<string, unknown> {
  const { points, ...rest } = object;
  return points === undefined ? { ...rest } : { ...rest, points: points.flatMap((point) => [point.x, point.y]) };
}

/**
 * Draws a proposed object: where it would stand, outlined; a removal crossed out; a move with a line from where it
 * stands now.
 *
 * @param painter - the painter
 * @param tile - the image tile being recorded
 * @param ghost - the proposal
 * @param current - the object as it is now, or `null` for one not loaded or gone
 * @param toWorld - maps object space to world pixels
 * @param words - the words
 * @param geometry - the map's geometry
 */
function drawObjectGhost(
  painter: MapPainter,
  tile: ChunkRect,
  ghost: ObjectGhost,
  current: MapObjectInfo | null,
  toWorld: (point: { readonly x: number; readonly y: number }) => WorldPoint,
  words: GhostWords,
  geometry: MapGeometry,
): void {
  let proposed: MapObjectInfo | null;
  if (ghost.op === "objects.create") {
    proposed = mapObjectOf(ghost.objectId, { ...ghost.fields });
  } else if (current === null) {
    return;
  } else if (ghost.op === "objects.delete") {
    proposed = current;
  } else {
    proposed = mapObjectOf(ghost.objectId, { ...storedOf(current), ...ghost.fields });
  }
  const agent = words.agent(ghost.agent);
  const name = proposed.name ?? current?.name ?? words.unnamedObject;
  const description = words.object(agent, ghost, name);
  const cell = { width: geometry.cellWidth, height: geometry.cellHeight };
  const corners = objectCorners(proposed, cell);
  const anchor = toWorld(proposed);
  const outline = corners === null ? null : corners.map(toWorld);
  const pointRadius = Math.max(4, Math.min(cell.width, cell.height) / 4);
  const bounds = outline === null ? { x: anchor.x - pointRadius, y: anchor.y - pointRadius, width: pointRadius * 2, height: pointRadius * 2 } : boundsOf(outline);
  const from = current === null ? null : toWorld(current);
  const area = { x: tile.x - 8, y: tile.y - 8, width: tile.width + 16, height: tile.height + 16 };
  const moved = ghost.op !== "objects.create" && ghost.op !== "objects.delete" && from !== null && (from.x !== anchor.x || from.y !== anchor.y);
  const pathBounds = moved && from !== null ? boundsOf([from, anchor]) : null;
  if (!meets(bounds, area) && (pathBounds === null || !meets(pathBounds, area))) {
    return;
  }
  const [halo, line] = outlineStyles(ghost.status, description);
  const opacity = ghost.status === "OPEN" ? OPEN_TILE_OPACITY : STALE_TILE_OPACITY;
  if (moved && from !== null) {
    painter.path([from, anchor], { stroke: ghost.status === "OPEN" ? "progress" : "outdated", lineWidth: 1.5, dashed: true, description });
  }
  if (proposed.gid !== 0 && ghost.op !== "objects.delete") {
    painter.sprite(proposed.gid, anchor, {
      ...(proposed.width > 0 ? { width: proposed.width } : {}),
      ...(proposed.height > 0 ? { height: proposed.height } : {}),
      opacity,
      description,
    });
  }
  if (outline === null) {
    painter.circle(anchor, pointRadius, { ...halo, fill: "paper", opacity: 0.5 });
    painter.circle(anchor, pointRadius, line);
  } else if (proposed.shape === "polyline") {
    painter.path(outline, halo);
    painter.path(outline, line);
  } else if (outline.length >= 3) {
    painter.polygon(outline, { ...halo, fill: ghost.status === "OPEN" ? "progress" : "outdated", opacity: 0.12 });
    painter.polygon(outline, halo);
    painter.polygon(outline, line);
  }
  if (ghost.op === "objects.delete") {
    // A removal is crossed out, so it reads as "goes" rather than "comes".
    painter.path([{ x: bounds.x, y: bounds.y }, { x: bounds.x + bounds.width, y: bounds.y + bounds.height }], line);
    painter.path([{ x: bounds.x + bounds.width, y: bounds.y }, { x: bounds.x, y: bounds.y + bounds.height }], line);
  }
  const corner = { x: bounds.x, y: bounds.y };
  if (holds(tile, corner)) {
    painter.icon({ paths: ghost.status === "OPEN" ? AGENT_ICON : OUTDATED_ICON }, corner, {
      size: 16,
      color: ghost.status === "OPEN" ? "progress" : "outdated",
      description,
    });
  }
}
