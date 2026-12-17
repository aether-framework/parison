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
 * The object session of one map view: the gestures of the object tools, from a press to the live object operations
 * that are sent, with the preview in between, and the actions on the selection (move by keys, turn, reorder,
 * duplicate, delete, copy, cut and paste).
 *
 * @remarks
 * The session knows object space, not pixels: the view turns the pointer and the keyboard cursor into points of the
 * map's object space through the renderer's geometry, so every orientation is handled where the geometry is. Every
 * tool is an {@link ObjectToolBehavior} in a table the session dispatches to, so a tool another module contributes
 * can take the same place.
 *
 * Every gesture has a form without a drag (WCAG 2.5.7): a click places a point or a tile object; two clicks place a
 * rectangle, an ellipse or a text box; clicks place the points of a polygon, which Enter or a click on its first point
 * closes; Enter at the keyboard cursor does what a click does; the arrow keys move the selection by the snap step; a
 * vertex is moved by clicking it and then where it goes; the selection bar has fields for position, size and turn.
 *
 * Every edit goes through the host as one labeled step, so a move of a selection, a paste or a deletion of several is
 * one undo step with one label. The session is free of React.
 *
 * @packageDocumentation
 */

import type { LiveJson } from "@parison/module-sdk";

import type { WorldPoint } from "../../render/geometry.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { adaptForMap, copyObjects, objectClipboard, pastedObjects } from "./clipboard.ts";
import type { CopiedTile } from "./clipboard.ts";
import { between, byOrder, reorder } from "./order.ts";
import type { ReorderMove } from "./order.ts";
import { ObjectSelection } from "./selection.ts";
import type { ObjectRef } from "./selection.ts";
import {
  dragAngle,
  frameOf,
  frameToObject,
  handlePoint,
  insertVertex,
  middleOf,
  moveVertex,
  newObject,
  RESIZE_HANDLES,
  removeVertex,
  resizable,
  resizeChanges,
  segmentMiddles,
  tidy,
  turnChanges,
  verticesOf,
} from "./shapes.ts";
import type { NewShape, ObjectChanges, ObjectPoint, ObjectSpace, ResizeHandle, SnapMode, TileAlignment } from "./shapes.ts";

/** A tool another module contributes, named `ext:` and the contribution's key. */
export type ContributedTool = `ext:${string}`;

/** The object tools: select and move, the insert tools, and tools other modules contribute. */
export type ObjectTool = BuiltInObjectTool | ContributedTool;

/** The map's own object tools: select and move, and the insert tools. */
export type BuiltInObjectTool = "objects" | NewShape;

/** The map's own object tools in the order of the rail. */
export const OBJECT_TOOLS: readonly BuiltInObjectTool[] = ["objects", "rectangle", "point", "ellipse", "polygon", "polyline", "tile", "text"];

/**
 * The keys of the object tools, Tiled's letters on object layers: S select, R rectangle, I point, C ellipse,
 * P polygon, T tile object, E text; L for the polyline, which Tiled draws with the polygon tool.
 */
export const OBJECT_TOOL_KEYS: Readonly<Record<string, BuiltInObjectTool>> = Object.freeze({
  s: "objects",
  r: "rectangle",
  i: "point",
  c: "ellipse",
  p: "polygon",
  l: "polyline",
  t: "tile",
  e: "text",
});

/**
 * Tells whether a tool is an object tool.
 *
 * @param tool - the tool's name
 * @returns `true` for one of {@link OBJECT_TOOLS} or a contributed tool
 */
export function isObjectTool(tool: string): tool is ObjectTool {
  return (OBJECT_TOOLS as readonly string[]).includes(tool) || isContributedTool(tool);
}

/**
 * Tells whether a tool is one of the map's own object tools.
 *
 * @param tool - the tool's name
 * @returns `true` for one of {@link OBJECT_TOOLS}
 */
export function isBuiltInObjectTool(tool: string): tool is BuiltInObjectTool {
  return (OBJECT_TOOLS as readonly string[]).includes(tool);
}

/**
 * Tells whether a tool is one another module contributes.
 *
 * @param tool - the tool's name
 * @returns `true` for a name starting with `ext:`
 */
export function isContributedTool(tool: string): tool is ContributedTool {
  return tool.startsWith("ext:") && tool.length > 4;
}

/** The modifier keys of a gesture. */
export interface ObjectModifiers {
  /** Shift: adds to the selection; keeps proportions; turns freely. */
  readonly shift: boolean;
  /** Ctrl or ⌘: toggles objects in the selection; frees the position from the snap. */
  readonly ctrl: boolean;
  /** Alt: takes objects away from the selection. */
  readonly alt: boolean;
}

/** No modifier keys. */
export const NO_OBJECT_MODIFIERS: ObjectModifiers = Object.freeze({ shift: false, ctrl: false, alt: false });

/** How a band drawn with the select tool combines with the selection. */
export type BandMode = "replace" | "add" | "subtract" | "toggle";

/**
 * Returns how a band combines, from the keys held when it starts: Alt takes away, Ctrl toggles, Shift adds.
 *
 * @param modifiers - the keys held
 * @returns the mode
 */
export function bandMode(modifiers: ObjectModifiers): BandMode {
  return modifiers.alt ? "subtract" : modifiers.ctrl ? "toggle" : modifiers.shift ? "add" : "replace";
}

/** One edit the session sends: an object of a layer created, changed or deleted. */
export interface ObjectEdit {
  /** The layer. */
  readonly layerId: string;
  /** The object's id. */
  readonly id: string;
  /** What to do. */
  readonly action: "create" | "update" | "delete";
  /** The object for a creation, the changes for an update. */
  readonly value?: ObjectChanges;
}

/** The words the session says, by key under `objects.` in the module's strings. */
export type ObjectWord =
  | "done.placed"
  | "done.moved"
  | "done.resized"
  | "done.turned"
  | "done.reshaped"
  | "done.raised"
  | "done.lowered"
  | "done.top"
  | "done.bottom"
  | "done.duplicated"
  | "done.deleted"
  | "done.cut"
  | "done.pasted"
  | "done.referencesCleared"
  | "refused.tilesetMissing"
  | "refused.tilesetEmbedded"
  | "done.copied"
  | "selected"
  | "selectedNone"
  | "refused.noTile"
  | "refused.noSelection"
  | "refused.nothingCopied"
  | "refused.noRoom"
  | "refused.tooSmall"
  | "refused.lastPoint"
  | "polygon.started"
  | "polygon.point"
  | "corner.started"
  | "vertex.chosen";

/** What the session draws while a gesture is under way, in object space, or a rubber band in map pixels. */
export interface ObjectPreview {
  /** The object being drawn, as it would be stored, or `null`. */
  readonly draft: { readonly layerId: string; readonly object: ObjectChanges } | null;
  /** The points of a polygon or polyline being placed, and the point under the pointer. */
  readonly path: { readonly points: readonly ObjectPoint[]; readonly next: ObjectPoint | null; readonly closed: boolean } | null;
  /** The first corner of a two-click rectangle, ellipse or text box. */
  readonly corner: ObjectPoint | null;
  /** The rubber band, two corners in map pixels. */
  readonly band: { readonly a: WorldPoint; readonly b: WorldPoint } | null;
  /** The objects as they would be after a move, resize or turn still being dragged. */
  readonly ghosts: readonly { readonly layerId: string; readonly object: MapObjectInfo }[];
}

/** No preview. */
const NO_PREVIEW: ObjectPreview = Object.freeze({ draft: null, path: null, corner: null, band: null, ghosts: [] });

/** What the session asks of the view. */
export interface ObjectSessionHost {
  /** Returns the map's object space, or `null` before the map is shown. */
  space(): ObjectSpace | null;
  /**
   * Returns the layer new objects go to, or the sentence why there is none (no object layer chosen, locked, hidden).
   *
   * @returns the layer's id and name, or the refusal
   */
  target(): { readonly layerId: string; readonly name: string } | { readonly refusal: string };
  /**
   * Returns why the objects of a layer cannot be changed.
   *
   * @param layerId - the layer
   * @returns the sentence, or `null` when they can
   */
  lockedWhy(layerId: string): string | null;
  /**
   * Returns the loaded objects of a layer.
   *
   * @param layerId - the layer
   * @returns the objects by id
   */
  objects(layerId: string): ReadonlyMap<string, MapObjectInfo>;
  /**
   * Returns an object as it is stored, every field included.
   *
   * @param layerId - the layer
   * @param id - the object's id
   * @returns the stored object, or `null` when it is not loaded
   */
  stored(layerId: string, id: string): Readonly<Record<string, LiveJson>> | null;
  /**
   * Returns the objects under a point of object space on the shown object layers, the topmost first.
   *
   * @param point - the point
   * @returns the objects
   */
  hits(point: ObjectPoint): readonly ObjectRef[];
  /**
   * Returns the objects of the shown, unlocked object layers whose outline meets a rectangle of map pixels.
   *
   * @param a - one corner
   * @param b - the other
   * @returns the objects
   */
  within(a: WorldPoint, b: WorldPoint): readonly ObjectRef[];
  /**
   * Tells whether two points of object space lie within reach of each other on the screen, as a handle is reached.
   *
   * @param a - one point
   * @param b - the other
   * @returns `true` when they are a few screen pixels apart at most
   */
  near(a: ObjectPoint, b: ObjectPoint): boolean;
  /**
   * Returns the place of the turn handle of a frame: above its top middle, a fixed distance on the screen.
   *
   * @param top - the top middle of the frame in object space
   * @param middle - the middle of the frame in object space
   * @returns the handle's place in object space
   */
  turnHandle(top: ObjectPoint, middle: ObjectPoint): ObjectPoint;
  /** Returns the selection. */
  selection(): ObjectSelection;
  /**
   * Replaces the selection.
   *
   * @param next - the selection
   * @param quiet - whether to say nothing of it, as after a placement that says what it did
   */
  select(next: ObjectSelection, quiet?: boolean): void;
  /** Returns the snap mode. */
  snap(): SnapMode;
  /** Returns how tile objects hang from their anchor on this map. */
  alignment(): TileAlignment;
  /** Returns the tile a tile object takes, from the stamp, with its sprite's size, or `null` without a stamp. */
  tile(): { readonly gid: number; readonly width: number; readonly height: number } | null;
  /** Returns the words of a new text object. */
  text(): string;
  /**
   * Returns the object kind new objects of a shape are placed as: the fields it gives them (its class) and its name.
   *
   * @param shape - the shape being placed
   * @returns the kind's fields and name, or `null` to place a plain object
   */
  kind?(shape: NewShape): { readonly fields: ObjectChanges; readonly name: string } | null;
  /** Returns a new stable id. */
  newId(): string;
  /** Returns the map's document id, for the clipboard. */
  mapId(): string;
  /**
   * Returns the tileset document and the tile's id there for a gid of this map, so a copy can find the tile in
   * another map.
   *
   * @param gid - the gid without flip bits
   * @returns the tile, or `null` when no tileset document holds it (an embedded tileset, an unknown gid)
   */
  tileSource(gid: number): CopiedTile | null;
  /**
   * Returns the gid a tileset document's tile has in this map.
   *
   * @param tileset - the tileset document
   * @param local - the tile's id in the tileset
   * @returns the gid without flip bits, or `null` when the map does not use that tileset
   */
  gidFor(tileset: string, local: number): number | null;

  /**
   * Sends edits as one undo step.
   *
   * @param edits - the edits, in order
   * @param label - the words of the step
   * @param tag - what the edits do, which starts the stroke id (`paste`, `delete`, `cut`)
   */
  edit(edits: readonly ObjectEdit[], label: string, tag?: string): void;
  /**
   * Shows the preview.
   *
   * @param preview - what to draw, or `null` for nothing
   */
  preview(preview: ObjectPreview | null): void;
  /**
   * Returns words.
   *
   * @param key - the words' key
   * @param values - the values to fill in
   * @returns the words in the interface language
   */
  words(key: ObjectWord, values?: Readonly<Record<string, string | number>>): string;
  /**
   * Returns the name of a shape, for the words of a placed object.
   *
   * @param shape - the shape
   * @returns its name
   */
  shapeName(shape: NewShape): string;
  /**
   * Says what happened, in the live region and the status bar.
   *
   * @param text - the words
   */
  say(text: string): void;
  /**
   * Says why something was refused.
   *
   * @param text - the words
   */
  refuse(text: string): void;
}

/** One pointer or keyboard input of a tool, in object space. */
export interface ObjectInput {
  /** The point, snapped as the person set it unless Ctrl frees it. */
  readonly point: ObjectPoint;
  /** The point as the pointer or cursor gave it. */
  readonly raw: ObjectPoint;
  /** The modifier keys. */
  readonly modifiers: ObjectModifiers;
}

/**
 * A tool of the object session. Each method is optional; the session calls it with the input and itself.
 *
 * @remarks
 * Built-in tools implement this interface, so a tool contributed by another module can take the same place in the
 * session's table.
 */
export interface ObjectToolBehavior {
  /** A press of the pointer. */
  press?(input: ObjectInput, session: ObjectSession): void;
  /** A move of the pressed pointer. */
  drag?(input: ObjectInput, session: ObjectSession): void;
  /** The release of the pointer, `moved` telling a drag from a click. */
  release?(input: ObjectInput, moved: boolean, session: ObjectSession): void;
  /** A move of the pointer or the cursor without a press; `null` when it left the map. */
  hover?(input: ObjectInput | null, session: ObjectSession): void;
  /** Enter at the keyboard cursor: what a click does there. */
  apply?(input: ObjectInput, session: ObjectSession): void;
  /** Ends a gesture that takes several clicks, as Enter or a double click does; returns whether there was one. */
  finish?(session: ObjectSession): boolean;
  /** Withdraws a gesture under way; returns whether there was one. */
  cancel?(session: ObjectSession): boolean;
}

/** What the select tool's press started. */
type Grab =
  | { readonly kind: "move"; readonly start: ObjectPoint; readonly origin: ObjectPoint; delta: ObjectPoint }
  | { readonly kind: "resize"; readonly ref: ObjectRef; readonly handle: ResizeHandle; to: ObjectPoint | null }
  | { readonly kind: "turn"; readonly start: ObjectPoint; readonly center: ObjectPoint; angle: number }
  | { readonly kind: "vertex"; readonly ref: ObjectRef; readonly index: number; to: ObjectPoint | null }
  | { readonly kind: "band"; readonly start: WorldPoint; end: WorldPoint; readonly mode: BandMode };

/** What a handle under a point is. */
export type HandleHit =
  | { readonly kind: "resize"; readonly handle: ResizeHandle }
  | { readonly kind: "turn" }
  | { readonly kind: "vertex"; readonly index: number }
  | { readonly kind: "insert"; readonly after: number; readonly point: ObjectPoint };

/** The handles of a selected object, in object space, as the view draws them. */
export interface ObjectHandles {
  /** The resize handles, or none for a point or while vertices are edited. */
  readonly resize: readonly { readonly handle: ResizeHandle; readonly point: ObjectPoint }[];
  /** The turn handle, or `null`. */
  readonly turn: ObjectPoint | null;
  /** The frame's corners, for the outline the handles sit on. */
  readonly frame: readonly ObjectPoint[];
  /** The vertices while they are edited. */
  readonly vertices: readonly ObjectPoint[];
  /** The middles of the segments while vertices are edited, where a new vertex goes. */
  readonly inserts: readonly { readonly after: number; readonly point: ObjectPoint }[];
}

/**
 * The object session of a map view.
 */
export class ObjectSession {
  /** The host. */
  readonly host: ObjectSessionHost;
  /** The tools by name. */
  private readonly tools = new Map<string, ObjectToolBehavior>();
  /** The current tool. */
  private toolName: string = "objects";
  /** Whether a press is held. */
  private pressed = false;
  /** Whether the held press moved past a click. */
  private moved = false;
  /** The select tool's grab, while it drags. */
  grab: Grab | null = null;
  /** The first corner of a two-click box. */
  corner: ObjectPoint | null = null;
  /** Where the pointer or the cursor started a box, unsnapped; the box covers the snap square under it. */
  cornerStart: ObjectPoint | null = null;
  /** The points of a polygon or polyline being placed. */
  path: ObjectPoint[] = [];
  /** The point under the pointer, for the preview of the next point. */
  hoverPoint: ObjectPoint | null = null;
  /** Whether the vertices of the single selected polygon or polyline are edited, rather than its frame. */
  private editingVertices = false;
  /** The vertex chosen for a move by a click on where it goes, or by the arrow keys. */
  private vertexChosen: number | null = null;

  /**
   * Creates the session with the built-in tools.
   *
   * @param host - what the session asks of the view
   */
  constructor(host: ObjectSessionHost) {
    this.host = host;
    this.tools.set("objects", SELECT_TOOL);
    for (const shape of ["rectangle", "ellipse", "text"] as const) {
      this.tools.set(shape, boxTool(shape));
    }
    this.tools.set("point", clickTool("point"));
    this.tools.set("tile", clickTool("tile"));
    this.tools.set("polygon", pathTool("polygon"));
    this.tools.set("polyline", pathTool("polyline"));
  }

  /**
   * Adds a tool, or replaces one of the same name.
   *
   * @param name - the tool's name
   * @param behavior - what it does
   */
  register(name: string, behavior: ObjectToolBehavior): void {
    this.tools.set(name, behavior);
  }

  /**
   * Takes a tool out, as when the module that contributed it is switched off; a gesture of it under way is withdrawn
   * first, and while it stays the chosen tool, input does nothing.
   *
   * @param name - the tool's name
   */
  unregister(name: string): void {
    if (name === this.toolName) {
      this.cancel();
    }
    this.tools.delete(name);
  }

  /**
   * Returns the current tool's name.
   *
   * @returns the name
   */
  get tool(): string {
    return this.toolName;
  }

  /**
   * Chooses a tool, withdrawing a gesture under way.
   *
   * @param name - the tool's name
   */
  setTool(name: string): void {
    if (name === this.toolName) {
      return;
    }
    this.cancel();
    this.toolName = name;
  }

  /**
   * Tells whether the vertices of the selected polygon or polyline are being edited.
   *
   * @returns `true` while they are
   */
  get vertexMode(): boolean {
    return this.editingVertices && this.vertexTarget() !== null;
  }

  /**
   * Returns the vertex chosen for a move.
   *
   * @returns its index, or `null`
   */
  get chosenVertex(): number | null {
    return this.vertexMode ? this.vertexChosen : null;
  }

  /**
   * Switches between editing the frame and the vertices of the single selected polygon or polyline.
   *
   * @param on - whether to edit its vertices
   * @returns whether vertices are edited now
   */
  setVertexMode(on: boolean): boolean {
    this.editingVertices = on && this.vertexTarget() !== null;
    this.vertexChosen = null;
    return this.editingVertices;
  }

  /**
   * Turns a point of the pointer or the cursor into the input of a tool, snapped unless Ctrl frees it.
   *
   * @param point - the point in object space
   * @param modifiers - the modifier keys
   * @returns the input
   */
  input(point: ObjectPoint, modifiers: ObjectModifiers): ObjectInput {
    const space = this.host.space();
    const snapped = space === null || modifiers.ctrl ? point : space.snap(point, this.host.snap());
    return { point: snapped, raw: point, modifiers };
  }

  /**
   * Starts a gesture.
   *
   * @param point - the point in object space
   * @param modifiers - the modifier keys
   */
  press(point: ObjectPoint, modifiers: ObjectModifiers): void {
    this.pressed = true;
    this.moved = false;
    this.behavior()?.press?.(this.input(point, modifiers), this);
  }

  /**
   * Continues a gesture.
   *
   * @param point - the point in object space
   * @param modifiers - the modifier keys
   */
  drag(point: ObjectPoint, modifiers: ObjectModifiers): void {
    if (!this.pressed) {
      this.hover(point, modifiers);
      return;
    }
    this.moved = true;
    this.behavior()?.drag?.(this.input(point, modifiers), this);
  }

  /**
   * Ends a gesture.
   *
   * @param point - the point in object space
   * @param modifiers - the modifier keys
   */
  release(point: ObjectPoint, modifiers: ObjectModifiers): void {
    if (!this.pressed) {
      return;
    }
    this.pressed = false;
    this.behavior()?.release?.(this.input(point, modifiers), this.moved, this);
    this.moved = false;
  }

  /**
   * Follows the pointer or the cursor without a press.
   *
   * @param point - the point in object space, or `null` when it left the map
   * @param modifiers - the modifier keys
   */
  hover(point: ObjectPoint | null, modifiers: ObjectModifiers = NO_OBJECT_MODIFIERS): void {
    this.behavior()?.hover?.(point === null ? null : this.input(point, modifiers), this);
  }

  /**
   * Does at a point what a click does there: Enter at the keyboard cursor.
   *
   * @param point - the point in object space
   * @param modifiers - the modifier keys
   */
  apply(point: ObjectPoint, modifiers: ObjectModifiers): void {
    const behavior = this.behavior();
    const input = this.input(point, modifiers);
    if (behavior?.apply !== undefined) {
      behavior.apply(input, this);
      return;
    }
    behavior?.press?.(input, this);
    behavior?.release?.(input, false, this);
  }

  /**
   * Ends a gesture of several clicks, as Enter or a double click does.
   *
   * @returns whether there was one
   */
  finish(): boolean {
    return this.behavior()?.finish?.(this) ?? false;
  }

  /**
   * Withdraws a gesture under way.
   *
   * @returns whether there was one
   */
  cancel(): boolean {
    const behavior = this.behavior();
    const withdrawn = behavior?.cancel?.(this) ?? false;
    this.pressed = false;
    this.moved = false;
    this.grab = null;
    if (this.vertexChosen !== null) {
      this.vertexChosen = null;
      this.showPreview();
      return true;
    }
    if (!withdrawn && this.editingVertices) {
      this.editingVertices = false;
      this.showPreview();
      return true;
    }
    this.showPreview();
    return withdrawn;
  }

  /**
   * Returns the handles of the single selected object, for drawing and for finding them under the pointer.
   *
   * @returns the handles, or `null` without exactly one selected, changeable object
   */
  handles(): ObjectHandles | null {
    const space = this.host.space();
    const ref = this.host.selection().single();
    if (space === null || ref === null) {
      return null;
    }
    const object = this.host.objects(ref.layerId).get(ref.id);
    if (object === undefined) {
      return null;
    }
    const alignment = this.host.alignment();
    const frame = frameOf(object, space, alignment);
    const box = frame.box;
    const corners = [
      { x: box.x, y: box.y },
      { x: box.x + box.width, y: box.y },
      { x: box.x + box.width, y: box.y + box.height },
      { x: box.x, y: box.y + box.height },
    ].map((corner) => frameToObject(frame, corner, space));
    if (this.vertexMode) {
      return { resize: [], turn: null, frame: corners, vertices: verticesOf(object), inserts: segmentMiddles(object) };
    }
    const top = frameToObject(frame, { x: box.x + box.width / 2, y: box.y }, space);
    const middle = middleOf(object, space, alignment);
    return {
      resize: resizable(object) ? RESIZE_HANDLES.map((handle) => ({ handle, point: frameToObject(frame, handlePoint(box, handle), space) })) : [],
      turn: object.shape === "point" ? null : this.host.turnHandle(top, middle),
      frame: corners,
      vertices: [],
      inserts: [],
    };
  }

  /**
   * Finds the handle under a point.
   *
   * @param point - the point in object space
   * @returns the handle, or `null`
   */
  handleAt(point: ObjectPoint): HandleHit | null {
    const handles = this.handles();
    if (handles === null) {
      return null;
    }
    const vertex = handles.vertices.findIndex((candidate) => this.host.near(candidate, point));
    if (vertex >= 0) {
      return { kind: "vertex", index: vertex };
    }
    const insert = handles.inserts.find((candidate) => this.host.near(candidate.point, point));
    if (insert !== undefined) {
      return { kind: "insert", after: insert.after, point: insert.point };
    }
    if (handles.turn !== null && this.host.near(handles.turn, point)) {
      return { kind: "turn" };
    }
    const resize = handles.resize.find((candidate) => this.host.near(candidate.point, point));
    return resize === undefined ? null : { kind: "resize", handle: resize.handle };
  }

  /**
   * Moves the selection by a number of snap steps, as the arrow keys do; a chosen vertex moves instead while
   * vertices are edited.
   *
   * @param dx - the steps right
   * @param dy - the steps down
   * @param large - whether each step is a whole cell times four (Shift)
   */
  nudge(dx: number, dy: number, large: boolean): void {
    const space = this.host.space();
    if (space === null) {
      return;
    }
    const step = space.step(this.host.snap());
    const factor = large ? 4 : 1;
    const delta = { x: dx * step.x * factor, y: dy * step.y * factor };
    if (this.vertexMode && this.vertexChosen !== null) {
      const ref = this.vertexTarget();
      const object = ref === null ? undefined : this.host.objects(ref.layerId).get(ref.id);
      const at = object === undefined ? undefined : verticesOf(object)[this.vertexChosen];
      if (ref !== null && object !== undefined && at !== undefined) {
        this.sendVertex(ref, moveVertex(object, this.vertexChosen, { x: at.x + delta.x, y: at.y + delta.y }));
      }
      return;
    }
    this.moveSelection(delta);
  }

  /**
   * Moves every selected object by an offset in object space, as one step.
   *
   * @param delta - the offset
   */
  moveSelection(delta: ObjectPoint): void {
    if (delta.x === 0 && delta.y === 0) {
      return;
    }
    const refs = this.changeable();
    if (refs === null) {
      return;
    }
    const edits: ObjectEdit[] = [];
    for (const ref of refs) {
      const object = this.host.objects(ref.layerId).get(ref.id);
      if (object !== undefined) {
        edits.push({ layerId: ref.layerId, id: ref.id, action: "update", value: { x: tidy(object.x + delta.x), y: tidy(object.y + delta.y) } });
      }
    }
    this.send(edits, this.host.words("done.moved", { count: edits.length }));
  }

  /**
   * Sets fields of the single selected object, as the selection bar's fields do: its position, size or turn.
   *
   * @param changes - the fields
   * @param word - what the change is called
   */
  setFields(changes: ObjectChanges, word: "done.moved" | "done.resized" | "done.turned"): void {
    const refs = this.changeable();
    const ref = refs?.length === 1 ? refs[0] : undefined;
    if (ref === undefined) {
      return;
    }
    this.send([{ layerId: ref.layerId, id: ref.id, action: "update", value: changes }], this.host.words(word, { count: 1 }));
  }

  /**
   * Sets fields of one object, whatever is selected, as a form does that was opened for that object: its position,
   * size or turn.
   *
   * @param ref - the object
   * @param changes - the fields
   * @param word - what the change is called
   * @param tag - the stroke tag, `DECISION_TAG` for a value stored over one that changed meanwhile; none by default
   * @returns whether the change was sent; `false` when the object is gone or its layer is locked or hidden, which is
   *   said
   */
  setFieldsOf(ref: ObjectRef, changes: ObjectChanges, word: "done.moved" | "done.resized" | "done.turned", tag?: string): boolean {
    if (this.changeableOf([ref]) === null) {
      return false;
    }
    this.send([{ layerId: ref.layerId, id: ref.id, action: "update", value: changes }], this.host.words(word, { count: 1 }), tag);
    return true;
  }

  /**
   * Gives every selected object a class, as one step, as the kind chosen for a selection does. Objects that already
   * have it are left as they are; a selection of which one lies on a locked or hidden layer is refused and said.
   *
   * @param type - the class, the empty text for none
   * @param label - what the step is called for the number of objects it changes
   */
  setTypeOfSelection(type: string, label: (count: number) => string): void {
    const refs = this.changeable();
    if (refs === null) {
      return;
    }
    const edits: ObjectEdit[] = [];
    for (const ref of refs) {
      const object = this.host.objects(ref.layerId).get(ref.id);
      if (object !== undefined && (object.type ?? "") !== type) {
        edits.push({ layerId: ref.layerId, id: ref.id, action: "update", value: { type } });
      }
    }
    this.send(edits, label(edits.length));
  }

  /**
   * Turns the selection about its middle by an angle, as one step.
   *
   * @param degrees - the angle, clockwise
   */
  turnSelection(degrees: number): void {
    const space = this.host.space();
    const refs = this.changeable();
    if (space === null || refs === null || degrees === 0) {
      return;
    }
    const center = this.selectionMiddle(refs, space);
    const edits = refs.flatMap((ref): ObjectEdit[] => {
      const object = this.host.objects(ref.layerId).get(ref.id);
      return object === undefined ? [] : [{ layerId: ref.layerId, id: ref.id, action: "update", value: turnChanges(object, degrees, center, space) }];
    });
    this.send(edits, this.host.words("done.turned", { count: edits.length }));
  }

  /**
   * Moves the selection in the drawing order of its layers, as one step.
   *
   * @param move - raise, lower, to the top or to the bottom
   */
  reorder(move: ReorderMove): void {
    const refs = this.changeable();
    if (refs === null) {
      return;
    }
    const edits: ObjectEdit[] = [];
    for (const layerId of new Set(refs.map((ref) => ref.layerId))) {
      const ids = new Set(refs.filter((ref) => ref.layerId === layerId).map((ref) => ref.id));
      const keys = reorder(this.host.objects(layerId).values(), ids, move);
      for (const [id, order] of keys) {
        edits.push({ layerId, id, action: "update", value: { order } });
      }
    }
    const word = move === "raise" ? "done.raised" : move === "lower" ? "done.lowered" : move === "top" ? "done.top" : "done.bottom";
    if (edits.length === 0) {
      this.host.say(this.host.words(word, { count: 0 }));
      return;
    }
    this.send(edits, this.host.words(word, { count: refs.length }));
  }

  /**
   * Deletes the selected objects, as one step.
   *
   * @param word - what the deletion is called: a deletion or the second half of a cut
   */
  deleteSelection(word: "done.deleted" | "done.cut" = "done.deleted"): void {
    const refs = this.changeable();
    if (refs === null) {
      return;
    }
    const edits = refs.map((ref): ObjectEdit => ({ layerId: ref.layerId, id: ref.id, action: "delete" }));
    this.host.select(ObjectSelection.EMPTY);
    this.send(edits, this.host.words(word, { count: edits.length }), word === "done.cut" ? "cut" : "delete");
  }

  /**
   * Copies the selected objects to the page's clipboard.
   *
   * @returns whether something was copied
   */
  copy(): boolean {
    const refs = this.host.selection().refs();
    if (refs.length === 0) {
      this.host.refuse(this.host.words("refused.noSelection"));
      return false;
    }
    const ordered = this.inOrder(refs);
    const stored = ordered.map((entry) => entry.stored);
    copyObjects(this.host.mapId(), stored, ordered.map((entry) => entry.ref), (gid) => this.host.tileSource(gid));
    this.host.say(this.host.words("done.copied", { count: stored.length }));
    return stored.length > 0;
  }

  /**
   * Copies the selected objects and deletes them, as one step for the deletion.
   */
  cut(): void {
    if (this.changeable() !== null && this.copy()) {
      this.deleteSelection("done.cut");
    }
  }

  /**
   * Pastes the page's clipboard into the target layer, as one step, and selects the copies: centered on a point when
   * one is given, else where they were copied from, or a cell further when one of the originals is still there in the
   * same map. Pasted into another map, tile objects take the gid of their tile there and object references follow
   * the objects pasted with them or are cleared, as {@link adaptForMap} says; the words say how many were cleared, and
   * a paste whose tiles the target map has no tileset for is refused.
   *
   * @param at - where to put the copy's middle, in object space, or `null`
   */
  paste(at: ObjectPoint | null): void {
    const clipboard = objectClipboard();
    if (clipboard === null) {
      this.host.refuse(this.host.words("refused.nothingCopied"));
      return;
    }
    const target = this.host.target();
    const space = this.host.space();
    if ("refusal" in target) {
      this.host.refuse(target.refusal);
      return;
    }
    if (space === null) {
      return;
    }
    let offset: ObjectPoint;
    if (at !== null) {
      const middle = space.snap({ x: at.x, y: at.y }, this.host.snap());
      const from = space.snap(clipboard.middle, this.host.snap());
      offset = { x: middle.x - from.x, y: middle.y - from.y };
    } else {
      const same = clipboard.mapId === this.host.mapId();
      const originals = same && clipboard.origins.some((origin) => this.host.objects(origin.layerId).has(origin.id));
      offset = originals || (same && clipboard.origins.length === 0) ? { x: space.cell.width, y: space.cell.height } : { x: 0, y: 0 };
    }
    let objects: readonly ObjectChanges[] = pastedObjects(clipboard, offset, this.topKey(target.layerId));
    const ids = objects.map(() => this.host.newId());
    let cleared = 0;
    if (clipboard.mapId !== this.host.mapId()) {
      const adapted = adaptForMap(clipboard, objects, ids, (tileset, local) => this.host.gidFor(tileset, local));
      if ("missingTileset" in adapted) {
        const missing = adapted.missingTileset;
        this.host.refuse(
          missing === null
            ? this.host.words("refused.tilesetEmbedded")
            : this.host.words("refused.tilesetMissing", { tileset: missing.name }),
        );
        return;
      }
      objects = adapted.objects;
      cleared = adapted.cleared;
    }
    this.createAs(target.layerId, objects, ids, "done.pasted", "paste");
    if (cleared > 0) {
      const pasted = this.host.words("done.pasted", { count: objects.length, layer: this.layerName(target.layerId) });
      this.host.say(`${pasted}. ${this.host.words("done.referencesCleared", { count: cleared })}`);
    }
  }

  /**
   * Duplicates the selected objects one cell to the right and down, into their own layers, as one step, and selects
   * the copies.
   */
  duplicate(): void {
    const space = this.host.space();
    const refs = this.changeable();
    if (space === null || refs === null) {
      return;
    }
    const created: ObjectRef[] = [];
    const edits: ObjectEdit[] = [];
    for (const layerId of new Set(refs.map((ref) => ref.layerId))) {
      const stored = this.storedInOrder(refs.filter((ref) => ref.layerId === layerId));
      const clipboard = { mapId: this.host.mapId(), objects: stored.map(stripId), origins: [], tiles: [], middle: { x: 0, y: 0 } };
      for (const object of pastedObjects(clipboard, { x: space.cell.width, y: space.cell.height }, this.topKey(layerId))) {
        const id = this.host.newId();
        created.push({ layerId, id });
        edits.push({ layerId, id, action: "create", value: object });
      }
    }
    this.send(edits, this.host.words("done.duplicated", { count: edits.length }), "paste");
    this.host.select(ObjectSelection.of(created), true);
  }

  /**
   * Chooses the next of the objects stacked under a point, as Enter at the cursor does.
   *
   * @param point - the point in object space
   */
  cycleAt(point: ObjectPoint): void {
    const hits = this.host.hits(point);
    if (hits.length === 0) {
      this.selectOnly(null);
      return;
    }
    const current = this.host.selection().single();
    const index = current === null ? -1 : hits.findIndex((hit) => hit.layerId === current.layerId && hit.id === current.id);
    this.selectOnly(hits[(index + 1) % hits.length] ?? null);
  }

  /**
   * Takes the topmost selected object under a point away from the selection, as Alt and a click does; with none
   * there the selection stays as it is.
   *
   * @param point - the point in object space
   */
  takeAwayAt(point: ObjectPoint): void {
    const selection = this.host.selection();
    const hit = this.host.hits(point).find((ref) => selection.has(ref.layerId, ref.id));
    if (hit !== undefined) {
      this.host.select(selection.without([hit]));
    }
  }

  /**
   * Creates objects in a layer as one step, selects them and says what was done.
   *
   * @param layerId - the layer
   * @param objects - the objects as they are stored
   * @param word - what the creation is called
   * @param tag - what it does, which starts the stroke id
   */
  create(layerId: string, objects: readonly ObjectChanges[], word: ObjectWord, tag?: string): void {
    this.createAs(layerId, objects, objects.map(() => this.host.newId()), word, tag);
  }

  /**
   * Creates objects with stable ids chosen beforehand in a layer as one step, and selects them.
   *
   * @param layerId - the layer
   * @param objects - the objects
   * @param ids - their stable ids, in the same order
   * @param word - the words of the step
   * @param tag - what the edits do, which starts the stroke id
   */
  private createAs(layerId: string, objects: readonly ObjectChanges[], ids: readonly string[], word: ObjectWord, tag?: string): void {
    const created: ObjectRef[] = [];
    const edits = objects.map((object, index): ObjectEdit => {
      const id = ids[index] ?? this.host.newId();
      created.push({ layerId, id });
      return { layerId, id, action: "create", value: object };
    });
    this.send(edits, this.host.words(word, { count: edits.length, layer: this.layerName(layerId) }), tag);
    this.host.select(ObjectSelection.of(created), true);
  }

  /**
   * Places one new object in the target layer and selects it.
   *
   * @param shape - what to place
   * @param points - its corners or points
   */
  place(shape: NewShape, points: readonly ObjectPoint[]): void {
    const target = this.host.target();
    if ("refusal" in target) {
      this.host.refuse(target.refusal);
      return;
    }
    const space = this.host.space();
    const tile = shape === "tile" ? this.host.tile() : null;
    if (shape === "tile" && tile === null) {
      this.host.refuse(this.host.words("refused.noTile"));
      return;
    }
    const drawn = newObject(shape, points, {
      order: between(this.topKey(target.layerId), ""),
      ...(tile === null ? {} : { tile }),
      text: this.host.text(),
      ...(space === null ? {} : { clickSize: { width: space.cell.width * (shape === "text" ? 4 : 1), height: space.cell.height } }),
    });
    if (drawn === null) {
      this.host.refuse(this.host.words("refused.tooSmall"));
      return;
    }
    const kind = this.host.kind?.(shape) ?? null;
    const object = kind === null ? drawn : { ...drawn, ...kind.fields };
    const created = { layerId: target.layerId, id: this.host.newId() };
    this.send([{ ...created, action: "create", value: object }], this.host.words("done.placed", { what: kind?.name ?? this.host.shapeName(shape), layer: target.name }));
    this.host.select(ObjectSelection.of([created]), true);
  }

  /**
   * Selects one object, or nothing, and says so.
   *
   * @param ref - the object, or `null`
   */
  selectOnly(ref: ObjectRef | null): void {
    this.editingVertices = false;
    this.vertexChosen = null;
    this.host.select(ref === null ? ObjectSelection.EMPTY : ObjectSelection.of([ref]));
  }

  /**
   * Shows the preview of the gesture under way: the rubber band, the ghosts of a drag, a corner or a path.
   */
  showPreview(): void {
    const ghosts = this.ghosts();
    const draft = this.draft();
    const band = this.grab?.kind === "band" ? { a: this.grab.start, b: this.grab.end } : null;
    const path = this.path.length > 0 ? { points: [...this.path], next: this.hoverPoint, closed: false } : null;
    const preview: ObjectPreview = { draft, path, corner: this.corner, band, ghosts };
    this.host.preview(draft === null && path === null && this.corner === null && band === null && ghosts.length === 0 ? null : { ...NO_PREVIEW, ...preview });
  }

  /**
   * Sends edits as one step, unless they are empty.
   *
   * @param edits - the edits
   * @param label - the words of the step
   * @param tag - what the edits do
   */
  send(edits: readonly ObjectEdit[], label: string, tag?: string): void {
    if (edits.length === 0) {
      return;
    }
    this.host.edit(edits, label, tag);
    this.host.say(label);
  }

  /**
   * Returns the selected objects when every one may be changed; otherwise says why not and returns `null`.
   *
   * @returns the objects, or `null` when there are none or one lies on a locked or hidden layer
   */
  changeable(): readonly ObjectRef[] | null {
    return this.changeableOf(this.host.selection().refs());
  }

  /**
   * Returns those of some objects that still exist when every one may be changed; otherwise says why not and returns
   * `null`.
   *
   * @param objects - the objects, selected or not
   * @returns the objects, or `null` when none exists or one lies on a locked or hidden layer
   */
  changeableOf(objects: readonly ObjectRef[]): readonly ObjectRef[] | null {
    const refs = objects.filter((ref) => this.host.objects(ref.layerId).has(ref.id));
    if (refs.length === 0) {
      this.host.refuse(this.host.words("refused.noSelection"));
      return null;
    }
    for (const layerId of new Set(refs.map((ref) => ref.layerId))) {
      const why = this.host.lockedWhy(layerId);
      if (why !== null) {
        this.host.refuse(why);
        return null;
      }
    }
    return refs;
  }

  /**
   * Moves, resizes or turns as the grab says, or sends a vertex, at the end of a drag.
   */
  commitGrab(): void {
    const grab = this.grab;
    this.grab = null;
    const space = this.host.space();
    if (grab === null || space === null) {
      this.showPreview();
      return;
    }
    switch (grab.kind) {
      case "move":
        this.moveSelection(grab.delta);
        break;
      case "turn":
        this.turnSelection(grab.angle);
        break;
      case "resize": {
        const object = this.host.objects(grab.ref.layerId).get(grab.ref.id);
        const changes = object === undefined || grab.to === null ? null : resizeChanges(object, grab.handle, grab.to, space, this.host.alignment());
        if (changes !== null && this.changeable() !== null) {
          this.send([{ ...grab.ref, action: "update", value: changes }], this.host.words("done.resized", { count: 1 }));
        }
        break;
      }
      case "vertex": {
        const object = this.host.objects(grab.ref.layerId).get(grab.ref.id);
        if (object !== undefined && grab.to !== null) {
          this.sendVertex(grab.ref, moveVertex(object, grab.index, grab.to));
        }
        break;
      }
      default: {
        const found = this.host.within(grab.start, grab.end);
        const selection = this.host.selection();
        const next =
          grab.mode === "replace"
            ? found.length === 0
              ? ObjectSelection.EMPTY
              : ObjectSelection.of(found)
            : grab.mode === "add"
              ? selection.with(found)
              : grab.mode === "subtract"
                ? selection.without(found)
                : found.reduce((acc, ref) => acc.toggle(ref), selection);
        this.editingVertices = false;
        this.host.select(next);
      }
    }
    this.showPreview();
  }

  /**
   * Chooses a vertex for a move by a click on where it goes or by the arrow keys, and says so.
   *
   * @param index - the vertex
   */
  chooseVertex(index: number): void {
    this.vertexChosen = index;
    this.host.say(this.host.words("vertex.chosen", { number: index + 1 }));
  }

  /**
   * Moves the chosen vertex to a point, as the second click of a single-pointer vertex move.
   *
   * @param point - where it goes
   * @returns whether a vertex was chosen and moved
   */
  placeChosenVertex(point: ObjectPoint): boolean {
    const ref = this.vertexTarget();
    if (!this.vertexMode || this.vertexChosen === null || ref === null) {
      return false;
    }
    const object = this.host.objects(ref.layerId).get(ref.id);
    if (object !== undefined) {
      this.sendVertex(ref, moveVertex(object, this.vertexChosen, point));
    }
    this.vertexChosen = null;
    return true;
  }

  /**
   * Adds a vertex after another, as a click on a segment's middle does.
   *
   * @param after - the vertex the new one follows
   * @param point - where it goes
   */
  addVertex(after: number, point: ObjectPoint): void {
    const ref = this.vertexTarget();
    const object = ref === null ? undefined : this.host.objects(ref.layerId).get(ref.id);
    if (ref !== null && object !== undefined) {
      this.sendVertex(ref, insertVertex(object, after, point));
      this.vertexChosen = after + 1;
    }
  }

  /**
   * Removes the chosen vertex, as Delete does while vertices are edited.
   *
   * @returns whether a vertex was chosen
   */
  removeChosenVertex(): boolean {
    const ref = this.vertexTarget();
    if (!this.vertexMode || this.vertexChosen === null || ref === null) {
      return false;
    }
    const object = this.host.objects(ref.layerId).get(ref.id);
    if (object !== undefined) {
      const changes = removeVertex(object, this.vertexChosen);
      if (changes === null) {
        this.host.refuse(this.host.words("refused.lastPoint"));
        return true;
      }
      this.sendVertex(ref, changes);
    }
    this.vertexChosen = null;
    return true;
  }

  /**
   * Returns the current tool's behavior.
   *
   * @returns the behavior, or `undefined` for an unknown tool
   */
  private behavior(): ObjectToolBehavior | undefined {
    return this.tools.get(this.toolName);
  }

  /**
   * Returns the single selected polygon or polyline, whose vertices can be edited.
   *
   * @returns the object, or `null`
   */
  private vertexTarget(): ObjectRef | null {
    const ref = this.host.selection().single();
    const object = ref === null ? undefined : this.host.objects(ref.layerId).get(ref.id);
    return object !== undefined && (object.shape === "polygon" || object.shape === "polyline") && object.gid === 0 ? ref : null;
  }

  /**
   * Sends the change of a vertex.
   *
   * @param ref - the object
   * @param changes - the changes, or `null` when there are none
   */
  private sendVertex(ref: ObjectRef, changes: ObjectChanges | null): void {
    if (changes === null || this.changeable() === null) {
      return;
    }
    this.send([{ ...ref, action: "update", value: changes }], this.host.words("done.reshaped", { count: 1 }));
  }

  /**
   * Returns the middle of the selection's objects.
   *
   * @param refs - the objects
   * @param space - the object space
   * @returns the middle of their frames' middles
   */
  private selectionMiddle(refs: readonly ObjectRef[], space: ObjectSpace): ObjectPoint {
    const middles = refs.flatMap((ref) => {
      const object = this.host.objects(ref.layerId).get(ref.id);
      return object === undefined ? [] : [middleOf(object, space, this.host.alignment())];
    });
    if (middles.length === 0) {
      return { x: 0, y: 0 };
    }
    const xs = middles.map((point) => point.x);
    const ys = middles.map((point) => point.y);
    return { x: (Math.min(...xs) + Math.max(...xs)) / 2, y: (Math.min(...ys) + Math.max(...ys)) / 2 };
  }

  /**
   * Returns stored objects in drawing order.
   *
   * @param refs - the objects
   * @returns their stored forms, bottom first
   */
  private storedInOrder(refs: readonly ObjectRef[]): Readonly<Record<string, LiveJson>>[] {
    return this.inOrder(refs).map((entry) => entry.stored);
  }

  /**
   * Returns stored objects in drawing order, each with where it lies.
   *
   * @param refs - the objects
   * @returns their places and stored forms, bottom first
   */
  private inOrder(refs: readonly ObjectRef[]): { readonly ref: ObjectRef; readonly stored: Readonly<Record<string, LiveJson>> }[] {
    const shown = refs.flatMap((ref) => {
      const object = this.host.objects(ref.layerId).get(ref.id);
      return object === undefined ? [] : [{ ref, object, id: `${ref.layerId}\n${ref.id}`, order: object.order ?? "" }];
    });
    return byOrder(shown).flatMap((entry) => {
      const stored = this.host.stored(entry.ref.layerId, entry.ref.id);
      return stored === null ? [] : [{ ref: entry.ref, stored }];
    });
  }

  /**
   * Returns the order key of a new object on top of a layer's loaded objects.
   *
   * @param layerId - the layer
   * @returns the key
   */
  nextOrder(layerId: string): string {
    return between(this.topKey(layerId), "");
  }

  /**
   * Returns the order key of a layer's topmost loaded object.
   *
   * @param layerId - the layer
   * @returns the key, empty for an empty layer
   */
  private topKey(layerId: string): string {
    let top = "";
    for (const object of this.host.objects(layerId).values()) {
      if (object.order !== undefined && object.order > top) {
        top = object.order;
      }
    }
    return top;
  }

  /**
   * Returns a layer's name for words.
   *
   * @param layerId - the layer
   * @returns the target's name when it is that layer, else the id
   */
  private layerName(layerId: string): string {
    const target = this.host.target();
    return "refusal" in target || target.layerId !== layerId ? layerId : target.name;
  }

  /**
   * Returns the objects as a drag under way would leave them, for the preview.
   *
   * @returns the ghosts
   */
  private ghosts(): { readonly layerId: string; readonly object: MapObjectInfo }[] {
    const grab = this.grab;
    const space = this.host.space();
    if (grab === null || space === null || grab.kind === "band") {
      return [];
    }
    const result: { layerId: string; object: MapObjectInfo }[] = [];
    const apply = (ref: ObjectRef, changes: ObjectChanges | null): void => {
      const object = this.host.objects(ref.layerId).get(ref.id);
      if (object !== undefined && changes !== null) {
        result.push({ layerId: ref.layerId, object: withChanges(object, changes) });
      }
    };
    switch (grab.kind) {
      case "move":
        for (const ref of this.host.selection().refs()) {
          const object = this.host.objects(ref.layerId).get(ref.id);
          if (object !== undefined) {
            apply(ref, { x: object.x + grab.delta.x, y: object.y + grab.delta.y });
          }
        }
        break;
      case "turn": {
        for (const ref of this.host.selection().refs()) {
          const object = this.host.objects(ref.layerId).get(ref.id);
          if (object !== undefined) {
            apply(ref, turnChanges(object, grab.angle, grab.center, space));
          }
        }
        break;
      }
      case "resize": {
        const object = this.host.objects(grab.ref.layerId).get(grab.ref.id);
        if (object !== undefined && grab.to !== null) {
          apply(grab.ref, resizeChanges(object, grab.handle, grab.to, space, this.host.alignment()));
        }
        break;
      }
      default: {
        const object = this.host.objects(grab.ref.layerId).get(grab.ref.id);
        if (object !== undefined && grab.to !== null) {
          apply(grab.ref, moveVertex(object, grab.index, grab.to));
        }
      }
    }
    return result;
  }

  /**
   * Returns the object a box tool or a path would place now, for the preview.
   *
   * @returns the draft, or `null`
   */
  private draft(): { readonly layerId: string; readonly object: ObjectChanges } | null {
    if (this.corner === null || this.hoverPoint === null) {
      return null;
    }
    const target = this.host.target();
    const shape = this.toolName;
    if ("refusal" in target || (shape !== "rectangle" && shape !== "ellipse" && shape !== "text")) {
      return null;
    }
    const object = newObject(shape, [this.corner, this.hoverPoint], { order: "", text: this.host.text() });
    return object === null ? null : { layerId: target.layerId, object };
  }
}

/**
 * Returns an object with changes laid over it, as the preview draws it.
 *
 * @param object - the object as shown
 * @param changes - the changed fields as they are stored
 * @returns the changed object
 */
export function withChanges(object: MapObjectInfo, changes: ObjectChanges): MapObjectInfo {
  const flat = Array.isArray(changes.points) ? (changes.points as number[]) : null;
  const points = flat === null ? object.points : Array.from({ length: Math.floor(flat.length / 2) }, (_, index) => ({ x: flat[2 * index] ?? 0, y: flat[2 * index + 1] ?? 0 }));
  const num = (key: string, fallback: number): number => (typeof changes[key] === "number" ? (changes[key] as number) : fallback);
  return {
    ...object,
    x: num("x", object.x),
    y: num("y", object.y),
    width: num("width", object.width),
    height: num("height", object.height),
    rotation: num("rotation", object.rotation),
    ...(points === undefined ? {} : { points }),
  };
}

/**
 * Leaves out the Tiled id of a stored object, which a copy gets anew from the server.
 *
 * @param object - the stored object
 * @returns the object without its Tiled id
 */
function stripId(object: Readonly<Record<string, LiveJson>>): ObjectChanges {
  const copy: ObjectChanges = { ...object };
  delete copy.tmxId;
  delete copy.form;
  return copy;
}

/** The select tool: click, Shift or Ctrl and a click, Alt and a click, the rubber band, moving, the handles. */
const SELECT_TOOL: ObjectToolBehavior = {
  press(input, session) {
    const host = session.host;
    const handle = session.handleAt(input.raw);
    const single = host.selection().single();
    if (handle !== null && single !== null) {
      if (handle.kind === "resize") {
        session.grab = { kind: "resize", ref: single, handle: handle.handle, to: null };
      } else if (handle.kind === "turn") {
        const space = host.space();
        const object = host.objects(single.layerId).get(single.id);
        if (space !== null && object !== undefined) {
          session.grab = { kind: "turn", start: input.raw, center: middleOf(object, space, host.alignment()), angle: 0 };
        }
      } else if (handle.kind === "vertex") {
        session.grab = { kind: "vertex", ref: single, index: handle.index, to: null };
      } else {
        session.addVertex(handle.after, handle.point);
      }
      return;
    }
    if (session.vertexMode && session.chosenVertex !== null && session.placeChosenVertex(input.point)) {
      return;
    }
    const hits = host.hits(input.raw);
    const top = hits[0];
    if (top !== undefined && !input.modifiers.alt) {
      const selection = host.selection();
      if (input.modifiers.ctrl) {
        host.select(selection.toggle(top));
        return;
      }
      if (input.modifiers.shift) {
        host.select(selection.with([top]));
      } else if (!selection.has(top.layerId, top.id)) {
        session.selectOnly(top);
      }
      const object = host.objects(top.layerId).get(top.id);
      if (object !== undefined) {
        session.grab = { kind: "move", start: input.raw, origin: { x: object.x, y: object.y }, delta: { x: 0, y: 0 } };
      }
      return;
    }
    // Alt and a drag take the objects in the band away from the selection; Alt and a click without a drag takes the
    // topmost selected object there away and otherwise keeps the selection, so Alt never replaces it.
    const space = host.space();
    if (space !== null) {
      const at = space.toWorld(input.raw);
      session.grab = { kind: "band", start: at, end: at, mode: bandMode(input.modifiers) };
    }
  },
  drag(input, session) {
    const grab = session.grab;
    const space = session.host.space();
    if (grab === null || space === null) {
      return;
    }
    switch (grab.kind) {
      case "move": {
        // The pressed object's position snaps, and the rest of the selection moves with it, as in Tiled.
        const raw = { x: grab.origin.x + input.raw.x - grab.start.x, y: grab.origin.y + input.raw.y - grab.start.y };
        const placed = input.modifiers.ctrl ? raw : space.snap(raw, session.host.snap());
        grab.delta = { x: tidy(placed.x - grab.origin.x), y: tidy(placed.y - grab.origin.y) };
        break;
      }
      case "resize":
        grab.to = input.point;
        break;
      case "turn":
        grab.angle = dragAngle(grab.center, grab.start, input.raw, input.modifiers.shift);
        break;
      case "vertex":
        grab.to = input.point;
        break;
      default:
        grab.end = space.toWorld(input.raw);
    }
    session.showPreview();
  },
  release(input, moved, session) {
    const grab = session.grab;
    if (grab === null) {
      return;
    }
    if (!moved) {
      session.grab = null;
      if (grab.kind === "band" && grab.mode === "subtract") {
        session.takeAwayAt(input.raw);
      } else if (grab.kind === "band" && grab.mode === "replace") {
        session.selectOnly(null);
      } else if (grab.kind === "vertex") {
        session.chooseVertex(grab.index);
      }
      session.showPreview();
      return;
    }
    session.commitGrab();
  },
  apply(input, session) {
    if (session.vertexMode && session.placeChosenVertex(input.point)) {
      return;
    }
    // Enter at the cursor chooses the topmost object there, and the next of stacked ones when pressed again.
    session.cycleAt(input.raw);
  },
  cancel(session) {
    const had = session.grab !== null;
    session.grab = null;
    return had;
  },
};

/**
 * Returns a tool that places a box between two corners: a drag, or two clicks.
 *
 * @param shape - the rectangle, the ellipse or the text box
 * @returns the tool
 */
function boxTool(shape: "rectangle" | "ellipse" | "text"): ObjectToolBehavior {
  // The box covers the snap square the gesture started in and the one under the pointer now, both included, so a
  // pointer low and right inside a cell never moves the box to the next grid line. Ctrl frees it from the snap.
  const cover = (session: ObjectSession, a: ObjectPoint, b: ObjectPoint, free: boolean): readonly [ObjectPoint, ObjectPoint] => {
    const space = session.host.space();
    if (space === null || free) {
      return [{ x: Math.min(a.x, b.x), y: Math.min(a.y, b.y) }, { x: Math.max(a.x, b.x), y: Math.max(a.y, b.y) }];
    }
    return space.cover(a, b, session.host.snap());
  };
  const follow = (input: ObjectInput, session: ObjectSession): void => {
    const start = session.cornerStart;
    if (session.corner === null || start === null) {
      return;
    }
    const [from, to] = cover(session, start, input.raw, input.modifiers.ctrl);
    session.corner = from;
    session.hoverPoint = to;
    session.showPreview();
  };
  return {
    press(input, session) {
      if (session.corner === null) {
        const [from, to] = cover(session, input.raw, input.raw, input.modifiers.ctrl);
        session.cornerStart = input.raw;
        session.corner = from;
        session.hoverPoint = to;
        session.showPreview();
      }
    },
    drag(input, session) {
      follow(input, session);
    },
    release(input, moved, session) {
      const start = session.cornerStart;
      if (session.corner === null || start === null) {
        return;
      }
      const [first] = cover(session, start, start, input.modifiers.ctrl);
      const [here] = cover(session, input.raw, input.raw, input.modifiers.ctrl);
      const same = first.x === here.x && first.y === here.y;
      if (!moved && same) {
        // The first click of two: the box ends where the second click goes.
        session.host.say(session.host.words("corner.started"));
        return;
      }
      const [from, to] = cover(session, start, input.raw, input.modifiers.ctrl);
      session.corner = null;
      session.cornerStart = null;
      session.hoverPoint = null;
      session.showPreview();
      session.place(shape, [from, to]);
    },
    hover(input, session) {
      if (input === null) {
        return;
      }
      follow(input, session);
    },
    apply(input, session) {
      // Enter at the keyboard cursor gives the middle of a cell: the box covers the cells from the first press to the
      // second, both included, as a rectangle of cells is painted.
      if (session.corner === null) {
        session.corner = input.raw;
        session.cornerStart = input.raw;
        session.hoverPoint = input.raw;
        session.showPreview();
        session.host.say(session.host.words("corner.started"));
        return;
      }
      const corner = session.cornerStart ?? session.corner;
      session.corner = null;
      session.cornerStart = null;
      session.hoverPoint = null;
      session.showPreview();
      const space = session.host.space();
      const half = space === null ? { x: 0, y: 0 } : { x: space.cell.width / 2, y: space.cell.height / 2 };
      const snap = (point: ObjectPoint): ObjectPoint => (space === null || input.modifiers.ctrl ? point : space.snap(point, session.host.snap()));
      const from = snap({ x: Math.min(corner.x, input.raw.x) - half.x, y: Math.min(corner.y, input.raw.y) - half.y });
      const to = snap({ x: Math.max(corner.x, input.raw.x) + half.x, y: Math.max(corner.y, input.raw.y) + half.y });
      session.place(shape, [from, to]);
    },
    finish(session) {
      if (session.corner === null) {
        return false;
      }
      const corner = session.corner;
      session.corner = null;
      session.showPreview();
      session.place(shape, [corner, corner]);
      return true;
    },
    cancel(session) {
      const had = session.corner !== null;
      session.corner = null;
      session.cornerStart = null;
      return had;
    },
  };
}

/**
 * Returns a tool that places an object with one click.
 *
 * @param shape - the point or the tile object
 * @returns the tool
 */
function clickTool(shape: "point" | "tile"): ObjectToolBehavior {
  // A point snaps to the nearest grid corner, as a position does. A tile object sits on the cell under the pointer:
  // on an orthogonal map its bottom-left corner, Tiled's origin of a tile object, is that cell's.
  const at = (input: ObjectInput, session: ObjectSession): ObjectPoint => {
    const space = session.host.space();
    if (shape !== "tile" || space === null || input.modifiers.ctrl || space.geometry.orientation !== "orthogonal") {
      return input.point;
    }
    const [from, to] = space.cover(input.raw, input.raw, session.host.snap());
    return { x: from.x, y: to.y };
  };
  return {
    release(input, _moved, session) {
      session.place(shape, [at(input, session)]);
    },
    apply(input, session) {
      session.place(shape, [at(input, session)]);
    },
  };
}

/**
 * Returns a tool that places the points of a polygon or a polyline, one per click.
 *
 * @param shape - the polygon or the polyline
 * @returns the tool
 */
function pathTool(shape: "polygon" | "polyline"): ObjectToolBehavior {
  const add = (input: ObjectInput, session: ObjectSession): void => {
    const first = session.path[0];
    // The first point is hit by the pointer, or by a click that snaps onto it.
    const onFirst = first !== undefined && (session.host.near(first, input.raw) || (first.x === input.point.x && first.y === input.point.y));
    if (shape === "polygon" && onFirst && session.path.length >= 3) {
      finishPath(shape, session);
      return;
    }
    const last = session.path[session.path.length - 1];
    if (last !== undefined && last.x === input.point.x && last.y === input.point.y) {
      // A second click on the last point, as a double click gives, ends a path that can end.
      finishPath(shape, session);
      return;
    }
    session.path.push(input.point);
    session.host.say(session.host.words(session.path.length === 1 ? "polygon.started" : "polygon.point", { count: session.path.length }));
    session.showPreview();
  };
  return {
    release(input, _moved, session) {
      add(input, session);
    },
    apply(input, session) {
      add(input, session);
    },
    hover(input, session) {
      session.hoverPoint = input?.point ?? null;
      if (session.path.length > 0) {
        session.showPreview();
      }
    },
    finish(session) {
      if (session.path.length === 0) {
        return false;
      }
      finishPath(shape, session);
      return true;
    },
    cancel(session) {
      const had = session.path.length > 0;
      session.path = [];
      return had;
    },
  };
}

/**
 * Places the polygon or polyline whose points were clicked, or says it needs more.
 *
 * @param shape - the polygon or the polyline
 * @param session - the session
 */
function finishPath(shape: "polygon" | "polyline", session: ObjectSession): void {
  const points = session.path;
  if (points.length < (shape === "polygon" ? 3 : 2)) {
    session.host.refuse(session.host.words("refused.tooSmall"));
    return;
  }
  session.path = [];
  session.hoverPoint = null;
  session.showPreview();
  session.place(shape, points);
}
