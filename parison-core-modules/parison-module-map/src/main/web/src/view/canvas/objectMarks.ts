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
 * The marks of the object tools on the map's SVG plate: the selected objects with their handles, the shape being
 * drawn, the rubber band, the objects as a drag would leave them, and the others' selections with their names.
 *
 * @remarks
 * Shapes are drawn in the map's own geometry: a point of object space goes through the geometry's object matrix to
 * map pixels and through the layer's offset to the screen, so a selection on an isometric map is a diamond, not a
 * box. The others' selections take the one `live` color with a tag that names them, never color alone.
 *
 * @packageDocumentation
 */

import type { MapObjectInfo } from "../../model/objects.ts";
import type { WorldPoint } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import type { ObjectRef, ObjectSelection } from "../../edit/objects/selection.ts";
import { mapObjectOf } from "../../model/objects.ts";
import type { ObjectHandles, ObjectPreview } from "../../edit/objects/session.ts";
import { frameOf, frameToObject, verticesOf } from "../../edit/objects/shapes.ts";
import type { ObjectPoint, ObjectSpace, TileAlignment } from "../../edit/objects/shapes.ts";

/** The styles of the marks, in the theme's colors. */
const STYLE = {
  halo: "fill:none;stroke:var(--background);stroke-width:5;stroke-linejoin:round",
  selected: "fill:none;stroke:var(--primary);stroke-width:2;stroke-linejoin:round",
  frame: "fill:none;stroke:var(--primary);stroke-opacity:0.55;stroke-width:1;stroke-dasharray:4 3",
  handle: "fill:var(--background);stroke:var(--primary);stroke-width:1.5",
  chosen: "fill:var(--primary);stroke:var(--background);stroke-width:1.5",
  insert: "fill:var(--background);stroke:var(--primary);stroke-opacity:0.7;stroke-width:1",
  ghost: "fill:var(--primary);fill-opacity:0.08;stroke:var(--foreground);stroke-opacity:0.8;stroke-width:1.25;stroke-dasharray:5 3;stroke-linejoin:round",
  draft: "fill:var(--primary);fill-opacity:0.1;stroke:var(--primary);stroke-width:1.5;stroke-dasharray:5 3;stroke-linejoin:round",
  band: "fill:var(--primary);fill-opacity:0.06;stroke:var(--primary);stroke-width:1;stroke-dasharray:4 3",
  peer: "fill:none;stroke:var(--live);stroke-width:2;stroke-linejoin:round;stroke-dasharray:6 3",
  label: "font:500 12px var(--font-sans, system-ui);fill:var(--foreground);paint-order:stroke;stroke:var(--background);stroke-width:4px;stroke-linejoin:round",
} as const;

/** The radius of the ring around a point object, in CSS pixels. */
const POINT_RING = 9;

/** Someone else's selection, as the marks show it. */
export interface PeerSelection {
  /** Tells peers apart: their connection. */
  readonly key: string;
  /** The tag: their name and how many objects they selected. */
  readonly label: string;
  /** The objects they selected. */
  readonly refs: readonly ObjectRef[];
}

/** What {@link objectMarks} draws from. */
export interface ObjectMarksInput {
  /** Places a point of a layer's map pixels on the screen. */
  readonly project: (layerId: string, world: WorldPoint) => { readonly x: number; readonly y: number };
  /** The map's object space. */
  readonly space: ObjectSpace;
  /** How tile objects hang from their anchor. */
  readonly alignment: TileAlignment;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** Finds a loaded object. */
  readonly objects: (layerId: string, id: string) => MapObjectInfo | undefined;
  /** The person's selection. */
  readonly selection: ObjectSelection;
  /** The handles of the single selected object, or `null`. */
  readonly handles: ObjectHandles | null;
  /** The vertex chosen for a move, or `null`. */
  readonly chosenVertex: number | null;
  /** The preview of the gesture under way, or `null`. */
  readonly preview: ObjectPreview | null;
  /** The layer whose offset the preview and the handles take: the active one. */
  readonly previewLayer: string | null;
  /** The others' selections. */
  readonly peers: readonly PeerSelection[];
}

/**
 * Rounds a screen coordinate to a tenth of a pixel, which keeps the markup short.
 *
 * @param value - the coordinate
 * @returns the rounded coordinate
 */
function round(value: number): number {
  return Math.round(value * 10) / 10;
}

/**
 * Escapes text for XML.
 *
 * @param value - the text
 * @returns the escaped text
 */
function escapeXml(value: string): string {
  return value.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

/**
 * Returns the outline of an object in object space, or in map pixels for a tile object, with whether it is closed.
 *
 * @param object - the object
 * @param space - the object space
 * @param alignment - how tile objects hang from their anchor
 * @returns the points in map pixels and whether the outline closes
 */
export function outlineOf(object: MapObjectInfo, space: ObjectSpace, alignment: TileAlignment): { readonly points: readonly WorldPoint[]; readonly closed: boolean } {
  if (object.gid === 0 && (object.shape === "polygon" || object.shape === "polyline")) {
    return { points: verticesOf(object).map((point) => space.toWorld(point)), closed: object.shape === "polygon" };
  }
  const frame = frameOf(object, space, alignment);
  const box = frame.box;
  if (object.gid === 0 && object.shape === "point") {
    const size = space.cell.width / 8;
    const middle = { x: object.x, y: object.y };
    return { points: [{ x: middle.x, y: middle.y - size }, { x: middle.x + size, y: middle.y }, { x: middle.x, y: middle.y + size }, { x: middle.x - size, y: middle.y }].map((point) => space.toWorld(point)), closed: true };
  }
  const local: WorldPoint[] = [];
  if (object.gid === 0 && (object.shape === "ellipse" || object.shape === "capsule")) {
    for (let step = 0; step < 32; step++) {
      const angle = (step / 32) * Math.PI * 2;
      local.push({ x: box.x + box.width / 2 + (Math.cos(angle) * box.width) / 2, y: box.y + box.height / 2 + (Math.sin(angle) * box.height) / 2 });
    }
  } else {
    local.push({ x: box.x, y: box.y }, { x: box.x + box.width, y: box.y }, { x: box.x + box.width, y: box.y + box.height }, { x: box.x, y: box.y + box.height });
  }
  return { points: local.map((point) => space.toWorld(frameToObject(frame, point, space))), closed: true };
}

/**
 * Returns the SVG markup of the object tools' marks.
 *
 * @param input - what to draw and how to place it
 * @returns the markup
 */
export function objectMarks(input: ObjectMarksInput): string {
  const { project, space, alignment, preview, peers } = input;
  const shapes: string[] = [];
  const points = (layerId: string, world: readonly WorldPoint[]): string =>
    world
      .map((point) => {
        const at = project(layerId, point);
        return `${String(round(at.x))},${String(round(at.y))}`;
      })
      .join(" ");
  const outline = (layerId: string, object: MapObjectInfo, style: string): void => {
    if (object.gid === 0 && object.shape === "point") {
      // A point has no size; it is ringed at a size that reads at every zoom.
      const at = project(layerId, space.toWorld(object));
      shapes.push(`<circle cx="${String(round(at.x))}" cy="${String(round(at.y))}" r="${String(POINT_RING)}" style="${style}"/>`);
      return;
    }
    const shape = outlineOf(object, space, alignment);
    shapes.push(`<${shape.closed ? "polygon" : "polyline"} style="${style}" points="${points(layerId, shape.points)}"/>`);
  };
  // The tag of someone's selection goes under the object, since their cursor's tag takes the place above it.
  const tag = (layerId: string, object: MapObjectInfo, text: string): void => {
    const shape = object.gid === 0 && object.shape === "point" ? { points: [space.toWorld(object)] } : outlineOf(object, space, alignment);
    const screen = shape.points.map((point) => project(layerId, point));
    const bottom = screen.reduce((best, point) => (point.y > best.y ? point : best), screen[0] ?? { x: 0, y: 0 });
    const below = object.gid === 0 && object.shape === "point" ? POINT_RING + 14 : 16;
    shapes.push(`<text x="${String(round(bottom.x))}" y="${String(round(bottom.y + below))}" style="${STYLE.label}">${escapeXml(text)}</text>`);
  };

  // The others' selections first, under the person's own.
  for (const peer of peers) {
    let labeled = false;
    for (const ref of peer.refs) {
      const object = input.objects(ref.layerId, ref.id);
      if (object === undefined) {
        continue;
      }
      outline(ref.layerId, object, STYLE.halo);
      outline(ref.layerId, object, STYLE.peer);
      if (!labeled) {
        tag(ref.layerId, object, peer.label);
        labeled = true;
      }
    }
  }

  for (const ref of input.selection.refs()) {
    const object = input.objects(ref.layerId, ref.id);
    if (object !== undefined) {
      outline(ref.layerId, object, STYLE.halo);
      outline(ref.layerId, object, STYLE.selected);
    }
  }

  const layer = input.previewLayer ?? input.selection.refs()[0]?.layerId ?? "";
  if (preview !== null) {
    for (const ghost of preview.ghosts) {
      outline(ghost.layerId, ghost.object, STYLE.ghost);
    }
    if (preview.draft !== null) {
      outline(preview.draft.layerId, mapObjectOf("draft", preview.draft.object), STYLE.draft);
    }
    if (preview.path !== null) {
      const path: ObjectPoint[] = [...preview.path.points, ...(preview.path.next === null ? [] : [preview.path.next])];
      shapes.push(`<polyline style="${STYLE.draft}" points="${points(layer, path.map((point) => space.toWorld(point)))}"/>`);
      preview.path.points.forEach((point, index) => {
        const at = project(layer, space.toWorld(point));
        shapes.push(`<circle cx="${String(round(at.x))}" cy="${String(round(at.y))}" r="${index === 0 ? "5" : "3.5"}" style="${STYLE.handle}"/>`);
      });
    }
    if (preview.corner !== null) {
      const at = project(layer, space.toWorld(preview.corner));
      shapes.push(`<circle cx="${String(round(at.x))}" cy="${String(round(at.y))}" r="4" style="${STYLE.chosen}"/>`);
    }
    if (preview.band !== null) {
      const a = project(layer, preview.band.a);
      const b = project(layer, preview.band.b);
      shapes.push(
        `<rect x="${String(round(Math.min(a.x, b.x)))}" y="${String(round(Math.min(a.y, b.y)))}" width="${String(round(Math.abs(a.x - b.x)))}" height="${String(round(Math.abs(a.y - b.y)))}" style="${STYLE.band}"/>`,
      );
    }
  }

  const handles = input.handles;
  if (handles !== null) {
    const handleLayer = input.selection.single()?.layerId ?? layer;
    const place = (point: ObjectPoint): { x: number; y: number } => project(handleLayer, space.toWorld(point));
    if (handles.frame.length > 0 && (handles.resize.length > 0 || handles.vertices.length > 0)) {
      shapes.push(`<polygon style="${STYLE.frame}" points="${points(handleLayer, handles.frame.map((point) => space.toWorld(point)))}"/>`);
    }
    if (handles.turn !== null && handles.frame.length === 4) {
      const top0 = handles.frame[0] as ObjectPoint;
      const top1 = handles.frame[1] as ObjectPoint;
      const from = place({ x: (top0.x + top1.x) / 2, y: (top0.y + top1.y) / 2 });
      const to = place(handles.turn);
      shapes.push(`<line x1="${String(round(from.x))}" y1="${String(round(from.y))}" x2="${String(round(to.x))}" y2="${String(round(to.y))}" style="${STYLE.frame}"/>`);
      shapes.push(`<circle cx="${String(round(to.x))}" cy="${String(round(to.y))}" r="5" style="${STYLE.handle}"/>`);
    }
    for (const resize of handles.resize) {
      const at = place(resize.point);
      shapes.push(`<rect x="${String(round(at.x - 4))}" y="${String(round(at.y - 4))}" width="8" height="8" rx="1.5" style="${STYLE.handle}"/>`);
    }
    for (const insert of handles.inserts) {
      const at = place(insert.point);
      shapes.push(`<circle cx="${String(round(at.x))}" cy="${String(round(at.y))}" r="3" style="${STYLE.insert}"/>`);
    }
    handles.vertices.forEach((vertex, index) => {
      const at = place(vertex);
      shapes.push(`<rect x="${String(round(at.x - 4.5))}" y="${String(round(at.y - 4.5))}" width="9" height="9" rx="1.5" style="${index === input.chosenVertex ? STYLE.chosen : STYLE.handle}"/>`);
    });
  }
  return shapes.join("");
}
