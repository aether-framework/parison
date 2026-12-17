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
 * The editing session of one map view: the gestures of the painting and selection tools, from a press to the stroke
 * that is sent, with the preview in between.
 *
 * @remarks
 * The session knows cells, not pixels: the view turns the pointer and the keyboard cursor into cells through the
 * renderer's `cellAt`, so every orientation is handled where the geometry is. Every gesture has a form without a drag
 * (WCAG 2.5.7): a click paints one stamp; a click and a second click draw a line, a shape, a circle or a rectangle
 * selection; Enter does what a click does at the keyboard cursor. A drag does the same in one motion.
 *
 * Every edit is bounded before it starts: at most {@link MAX_EDIT_CELLS} cells by any tool or action, a selection of
 * at most as many, and cells whose chunk is not loaded are never written (their value before is unknown, so no undo
 * could put them back). Only cells that change are sent, so the words, the undo step and the stroke journal count
 * the same cells. Each stroke carries a tag (`erase`, `fill`, `paste`, `cut`, `delete`) that starts its id, so the
 * history can say what it did.
 *
 * The session is free of React: it holds the gesture in progress and calls its {@link SessionHost} to show a preview,
 * write cells, change the selection and say what happened.
 *
 * @packageDocumentation
 */

import type { Cell } from "../render/geometry.ts";
import type { ObjectTool } from "./objects/session.ts";
import { fillWithStamp, placeEraser, placeStamp, Plan, planBucket, planShape, sameTileCells } from "./plan.ts";
import type { Brush, EditLayer, PlannedCell, PlanOutcome, ShapeKind } from "./plan.ts";
import { CellSelection, selectionMode } from "./selection.ts";
import type { SelectionMode } from "./selection.ts";
import { bresenham, cellKey, contiguousArea, lineCells, MAX_EDIT_CELLS, rectangleCells } from "./shapes.ts";
import type { AreaProblem } from "./shapes.ts";
import { stampSize, staggerOf } from "./stamp.ts";

/** The tools that change the map or the selection. */
export type EditTool = "stamp" | "eraser" | "bucket" | "shape" | "line" | "circle" | "select" | "wand" | "same";

/** Every tool of the rail: the two that only look, the painting and selection ones, and the object tools. */
export type MapTool = "inspect" | "pan" | "comment" | EditTool | ObjectTool;

/** The keys that choose the editing tools: Tiled's letters, and L and O for the line and the circle. */
export const TOOL_KEYS: Readonly<Record<string, EditTool>> = Object.freeze({
  b: "stamp",
  e: "eraser",
  f: "bucket",
  p: "shape",
  l: "line",
  o: "circle",
  r: "select",
  w: "wand",
  s: "same",
});

/** The tools that paint, as against those that select. */
export const PAINT_TOOLS: ReadonlySet<EditTool> = new Set(["stamp", "eraser", "bucket", "shape", "line", "circle"]);

/** The tools that take two cells: a start and an end. */
export const TWO_STEP_TOOLS: ReadonlySet<EditTool> = new Set(["shape", "line", "circle", "select"]);

/**
 * Tells whether a tool is one of the editing tools.
 *
 * @param tool - the tool
 * @returns `true` for the painting and selection tools
 */
export function isEditTool(tool: MapTool): tool is EditTool {
  return EDIT_TOOLS.has(tool);
}

/** The painting and selection tools. */
const EDIT_TOOLS: ReadonlySet<string> = new Set(["stamp", "eraser", "bucket", "shape", "line", "circle", "select", "wand", "same"]);

/** What a written stroke did, for its words and the tag that starts its id. */
export type StrokeKind = "painted" | "erased" | "filled" | "pasted" | "cut" | "deleted" | "restored";

/** The tag each kind of stroke starts its id with; a plain paint has none. */
export const STROKE_TAGS: Readonly<Record<StrokeKind, string | null>> = Object.freeze({
  painted: null,
  erased: "erase",
  filled: "fill",
  pasted: "paste",
  cut: "cut",
  deleted: "delete",
  restored: "restore",
});

/** Why the session refused an edit before it started. */
export type EditProblem = AreaProblem | "selection-too-large" | "stamp-too-large" | "no-stamp" | "empty-on-layer" | "edgeless";

/** What the preview shows. */
export interface Preview {
  /** The cells with the values they would take; 0 for cells that would be erased. */
  readonly cells: readonly PlannedCell[];
  /** What the gesture does: paint (tiles show), erase, or select (an outline). */
  readonly mode: "paint" | "erase" | "select";
  /** Where a two-step gesture started, marked until it ends. */
  readonly anchor: Cell | null;
}

/** A stroke being written. */
export interface StrokeHandle {
  /**
   * Writes cells as part of the stroke.
   *
   * @param cells - the cells
   */
  paint(cells: readonly PlannedCell[]): void;
  /**
   * Ends the stroke.
   *
   * @param label - the words of its undo step
   */
  end(label: string): void;
}

/** What the session asks of the view. */
export interface SessionHost {
  /**
   * Returns the layer to paint on, or the sentence why there is none (no tile layer chosen, locked, hidden).
   *
   * @returns the layer with its name, or the refusal
   */
  layer(): { readonly layer: EditLayer; readonly name: string } | { readonly refusal: string };
  /** Returns the brush: the stamp, random mode and the tiles' probabilities. */
  brush(): Brush;
  /** Returns the selection. */
  selection(): CellSelection;
  /**
   * Replaces the selection.
   *
   * @param selection - the new selection
   */
  select(selection: CellSelection): void;
  /**
   * Shows a preview, or none.
   *
   * @param preview - the preview, or `null`
   */
  preview(preview: Preview | null): void;
  /**
   * Starts a stroke on the layer.
   *
   * @param label - the words of its undo step, when known at its start
   * @param tag - what the stroke does, which starts its id, or `null` for a plain paint
   * @returns the stroke
   */
  stroke(label: string | null, tag: string | null): StrokeHandle;
  /**
   * Returns the words of a written stroke, for its undo step and the live region.
   *
   * @param kind - what it did
   * @param count - how many cells
   * @param layer - the layer's name
   * @returns the words, such as "Painted 24 tiles on Ground"
   */
  words(kind: StrokeKind, count: number, layer: string): string;
  /**
   * Says what happened, in the live region.
   *
   * @param text - the words
   */
  announce(text: string): void;
  /**
   * Says why a gesture did nothing, where the person looks.
   *
   * @param text - the sentence
   */
  refuse(text: string): void;
  /**
   * Returns the sentence for an edit that was refused before it started.
   *
   * @param problem - what stopped it
   * @returns the sentence
   */
  problem(problem: EditProblem): string;
}

/** The modifier keys of a gesture. */
export interface Modifiers {
  /** Shift. */
  readonly shift: boolean;
  /** Ctrl or ⌘. */
  readonly ctrl: boolean;
  /** Alt (⌥); absent counts as not held. */
  readonly alt?: boolean | undefined;
}

/** No modifier keys. */
export const NO_MODIFIERS: Modifiers = Object.freeze({ shift: false, ctrl: false, alt: false });

/** The shape a two-step tool draws. */
const SHAPES: Readonly<Partial<Record<EditTool, ShapeKind>>> = { line: "line", circle: "circle" };

/** The brush or eraser stroke in progress. */
interface BrushStroke {
  /** The stroke. */
  readonly handle: StrokeHandle;
  /** The cells it changed, packed, for its count. */
  readonly cells: Set<number>;
  /** Where it last was. */
  last: Cell;
  /** The layer, resolved once for the stroke. */
  readonly layer: EditLayer;
  /** The layer's name. */
  readonly name: string;
  /** What it does. */
  readonly kind: StrokeKind;
  /** Cells left out because their chunk is not loaded. */
  unloaded: number;
}

/** A contiguous area found for a fill or wand preview, reused while the pointer stays inside it. */
interface AreaCache {
  /** The value its cells hold. */
  readonly value: number;
  /** Its cells, packed. */
  readonly keys: ReadonlySet<number>;
  /** Its cells. */
  readonly cells: readonly Cell[];
}

/**
 * The gestures of the editing tools in one map view.
 */
export class EditSession {
  /** The view. */
  private readonly host: SessionHost;
  /** The tool. */
  private tool: EditTool = "stamp";
  /** The shape tool's shape: a rectangle or an ellipse. */
  private shapeKind: "rectangle" | "ellipse" = "rectangle";
  /** The brush or eraser stroke in progress. */
  private brushStroke: BrushStroke | null = null;
  /** Where a two-step gesture started, with the selection mode it will use. */
  private anchor: { readonly cell: Cell; readonly mode: SelectionMode; dragged: boolean } | null = null;
  /** Whether the next release of a two-step gesture is its second click. */
  private secondPress = false;
  /** The cell under the pointer or the cursor, for the preview. */
  private hovered: Cell | null = null;
  /** The last area a fill or wand preview found. */
  private area: AreaCache | null = null;

  /**
   * Starts a session.
   *
   * @param host - the view
   */
  constructor(host: SessionHost) {
    this.host = host;
  }

  /**
   * Chooses a tool; a gesture in progress ends, a waiting two-step start is forgotten.
   *
   * @param tool - the tool
   */
  setTool(tool: EditTool): void {
    if (tool !== this.tool) {
      this.finish();
      this.anchor = null;
      this.secondPress = false;
      this.tool = tool;
      this.refreshPreview();
    }
  }

  /**
   * Returns the tool.
   *
   * @returns the tool
   */
  get current(): EditTool {
    return this.tool;
  }

  /**
   * Chooses the shape tool's shape.
   *
   * @param kind - a rectangle or an ellipse
   */
  setShape(kind: "rectangle" | "ellipse"): void {
    this.shapeKind = kind;
    this.refreshPreview();
  }

  /**
   * Returns whether a two-step gesture waits for its second cell.
   *
   * @returns the start cell, or `null`
   */
  get pending(): Cell | null {
    return this.anchor?.cell ?? null;
  }

  /**
   * Forgets what the previews found, after the layer's cells changed.
   */
  invalidate(): void {
    this.area = null;
  }

  /**
   * The pointer or the cursor rests on a cell, or left the map: the preview follows.
   *
   * @param cell - the cell, or `null`
   */
  hover(cell: Cell | null): void {
    this.hovered = cell;
    this.refreshPreview();
  }

  /**
   * Shows the preview again, after the stamp, the selection or the layer changed.
   */
  refreshPreview(): void {
    const cell = this.hovered;
    if (cell === null || this.brushStroke !== null) {
      this.host.preview(this.anchor === null || cell === null ? null : this.previewOf(cell));
      return;
    }
    this.host.preview(this.previewOf(cell));
  }

  /**
   * A press on a cell: a brush or eraser stroke begins, a two-step gesture takes its start.
   *
   * @param cell - the cell
   * @param modifiers - the keys held
   */
  press(cell: Cell, modifiers: Modifiers = NO_MODIFIERS): void {
    this.hovered = cell;
    if (this.tool === "stamp" || this.tool === "eraser") {
      this.beginBrush(cell);
      return;
    }
    if (TWO_STEP_TOOLS.has(this.tool)) {
      if (this.anchor === null) {
        this.anchor = { cell, mode: selectionMode(modifiers), dragged: false };
      }
      this.refreshPreview();
    }
  }

  /**
   * The pressed pointer, or the cursor with Shift held, moved to a cell.
   *
   * @param cell - the cell
   */
  drag(cell: Cell): void {
    const stroke = this.brushStroke;
    if (stroke !== null) {
      // The cells between two pointer events are painted too, along the screen on staggered and hexagonal maps, so a
      // fast stroke has no gaps.
      const square = staggerOf(stroke.layer.geometry.shape) === null;
      const path = square ? bresenham(stroke.last, cell) : lineCells(stroke.layer.geometry, stroke.last, cell);
      for (const step of path.slice(1)) {
        this.paintAt(step);
      }
      stroke.last = cell;
      this.hovered = cell;
      return;
    }
    if (this.anchor !== null) {
      if (this.anchor.cell.x !== cell.x || this.anchor.cell.y !== cell.y) {
        this.anchor.dragged = true;
      }
      this.hover(cell);
    }
  }

  /**
   * The pointer was let go, or a key applied the tool, on a cell: a stroke ends, a fill or a pick happens, a two-step
   * gesture ends when it was dragged or when this was its second press.
   *
   * @param cell - the cell
   * @param modifiers - the keys held
   */
  release(cell: Cell, modifiers: Modifiers = NO_MODIFIERS): void {
    if (this.brushStroke !== null) {
      this.finish();
      return;
    }
    switch (this.tool) {
      case "bucket":
        this.bucket(cell);
        return;
      case "wand":
        this.wand(cell, selectionMode(modifiers));
        return;
      case "same":
        this.sameTile(cell, selectionMode(modifiers));
        return;
      default:
    }
    const anchor = this.anchor;
    if (anchor === null || !TWO_STEP_TOOLS.has(this.tool)) {
      return;
    }
    const sameCell = anchor.cell.x === cell.x && anchor.cell.y === cell.y;
    if (sameCell && !anchor.dragged && !this.secondPress) {
      // The first click of a two-step gesture: wait for the second.
      this.secondPress = true;
      return;
    }
    this.secondPress = false;
    this.anchor = null;
    // Keys held at either end choose how the selection combines; those at the end win.
    const ending = selectionMode(modifiers);
    this.completeTwoStep(anchor.cell, cell, ending === "replace" ? anchor.mode : ending);
    this.refreshPreview();
  }

  /**
   * A pointer gesture was cancelled by the system (palm rejection, a system gesture): a stroke ends as far as it
   * went, a two-step start is forgotten, and nothing new is committed.
   */
  abort(): void {
    this.anchor = null;
    this.secondPress = false;
    this.finish();
    this.refreshPreview();
  }

  /**
   * Applies the tool at the keyboard cursor, as a click there does.
   *
   * @param cell - the cursor's cell
   * @param modifiers - the keys held
   */
  apply(cell: Cell, modifiers: Modifiers = NO_MODIFIERS): void {
    if (TWO_STEP_TOOLS.has(this.tool) && this.anchor !== null) {
      this.secondPress = true;
      this.release(cell, modifiers);
      return;
    }
    this.press(cell, modifiers);
    this.release(cell, modifiers);
  }

  /**
   * Withdraws a gesture in progress: a two-step start is forgotten, a stroke ends as it is.
   *
   * @returns `true` when there was something to withdraw
   */
  cancel(): boolean {
    const had = this.anchor !== null || this.brushStroke !== null;
    this.anchor = null;
    this.secondPress = false;
    this.finish();
    this.refreshPreview();
    return had;
  }

  /**
   * Ends a brush or eraser stroke in progress, saying what it did.
   */
  finish(): void {
    const stroke = this.brushStroke;
    if (stroke === null) {
      return;
    }
    this.brushStroke = null;
    const words = this.host.words(stroke.kind, stroke.cells.size, stroke.name);
    stroke.handle.end(words);
    if (stroke.cells.size > 0) {
      this.host.announce(words);
    } else if (stroke.unloaded > 0) {
      this.host.refuse(this.host.problem("not-loaded"));
    }
    this.area = null;
    this.refreshPreview();
  }

  /**
   * Writes the selected cells as empty, as Delete or Cut does.
   *
   * @param kind - `deleted` or `cut`
   * @returns `true` when something was erased
   */
  eraseSelection(kind: "deleted" | "cut" = "deleted"): boolean {
    const selection = this.host.selection();
    const target = this.target();
    if (target === null || selection.size === 0) {
      return false;
    }
    const plan = new Plan({ layer: target.layer, selection });
    for (const cell of selection.cells()) {
      plan.set(cell.x, cell.y, 0);
    }
    if (plan.unloaded === 0 && plan.changes().length === 0) {
      // The tiles the person sees there lie on other layers: say so, instead of a Delete that does nothing.
      this.host.refuse(this.host.problem("empty-on-layer"));
      return false;
    }
    return this.write(plan, kind, target.name);
  }

  /**
   * Fills the selection with the brush, as Shift+Enter does.
   *
   * @returns `true` when something was written
   */
  fillSelection(): boolean {
    const selection = this.host.selection();
    const target = this.target();
    if (target === null || selection.size === 0) {
      return false;
    }
    const brush = this.host.brush();
    if (stampSize(brush.stamp) === 0) {
      this.host.refuse(this.host.problem("no-stamp"));
      return false;
    }
    const box = selection.box();
    if (box === null) {
      return false;
    }
    const plan = new Plan({ layer: target.layer, selection });
    fillWithStamp(plan, brush, selection.cells(), { x: box.x0, y: box.y0 });
    return this.write(plan, "filled", target.name);
  }

  /**
   * Returns the layer to write to, saying why there is none.
   *
   * @returns the layer and its name, or `null` after the refusal was said
   */
  private target(): { readonly layer: EditLayer; readonly name: string } | null {
    const found = this.host.layer();
    if ("refusal" in found) {
      this.host.refuse(found.refusal);
      return null;
    }
    return found;
  }

  /**
   * Begins a brush or eraser stroke at a cell.
   *
   * @param cell - the cell
   */
  private beginBrush(cell: Cell): void {
    const target = this.target();
    if (target === null) {
      return;
    }
    const brush = this.host.brush();
    if (this.tool === "stamp" && stampSize(brush.stamp) === 0) {
      // Nothing to paint with yet: say so, instead of a click that does nothing.
      this.host.refuse(this.host.problem("no-stamp"));
      return;
    }
    const kind: StrokeKind = this.tool === "eraser" ? "erased" : brush.paste === true ? "pasted" : "painted";
    this.brushStroke = { handle: this.host.stroke(null, STROKE_TAGS[kind]), cells: new Set(), last: cell, layer: target.layer, name: target.name, kind, unloaded: 0 };
    this.host.preview(null);
    this.paintAt(cell);
  }

  /**
   * Paints the stamp, or erases the eraser's square, at a cell of the stroke in progress.
   *
   * @param cell - the cell
   */
  private paintAt(cell: Cell): void {
    const stroke = this.brushStroke;
    if (stroke === null) {
      return;
    }
    const brush = this.host.brush();
    const plan = new Plan({ layer: stroke.layer, selection: this.host.selection() });
    if (stroke.kind === "erased") {
      placeEraser(plan, brush.eraser ?? 1, cell);
    } else {
      placeStamp(plan, brush, cell, staggerOf(stroke.layer.geometry.shape));
    }
    stroke.unloaded += plan.unloaded;
    const cells = plan.changes();
    if (stroke.cells.size + cells.length > MAX_EDIT_CELLS) {
      // A stroke never grows past the bound; it ends here and says so.
      this.host.refuse(this.host.problem("too-large"));
      this.finish();
      return;
    }
    for (const [x, y] of cells) {
      stroke.cells.add(cellKey(x, y));
    }
    if (cells.length > 0) {
      stroke.handle.paint(cells);
    }
  }

  /**
   * Fills the area at a cell.
   *
   * @param cell - the start cell
   */
  private bucket(cell: Cell): void {
    const target = this.target();
    if (target === null) {
      return;
    }
    const brush = this.host.brush();
    if (stampSize(brush.stamp) === 0) {
      this.host.refuse(this.host.problem("no-stamp"));
      return;
    }
    const outcome = planBucket({ layer: target.layer, selection: this.host.selection() }, brush, cell);
    if ("problem" in outcome && outcome.problem === "not-loaded" && target.layer.geometry.shape.infinite === true && this.host.selection().size === 0 && target.layer.read(cell.x, cell.y) === 0) {
      // An empty place of an endless map has no edge to fill up to: say how to fill there instead.
      this.host.refuse(this.host.problem("edgeless"));
      return;
    }
    this.writeOutcome(outcome, "filled", target);
  }

  /**
   * Ends a two-step gesture: draws the shape, line or circle, or selects the rectangle.
   *
   * @param from - its start
   * @param to - its end
   * @param mode - how a selection combines
   */
  private completeTwoStep(from: Cell, to: Cell, mode: SelectionMode): void {
    if (this.tool === "select") {
      if ((Math.abs(to.x - from.x) + 1) * (Math.abs(to.y - from.y) + 1) > MAX_EDIT_CELLS) {
        this.host.refuse(this.host.problem("selection-too-large"));
        return;
      }
      this.select(this.host.selection().combine(rectangleCells(from, to), mode));
      return;
    }
    const target = this.target();
    if (target === null) {
      return;
    }
    const brush = this.host.brush();
    if (stampSize(brush.stamp) === 0) {
      this.host.refuse(this.host.problem("no-stamp"));
      return;
    }
    const kind: ShapeKind = SHAPES[this.tool] ?? this.shapeKind;
    this.writeOutcome(planShape({ layer: target.layer, selection: this.host.selection() }, brush, kind, from, to), kind === "line" || kind === "circle" ? "painted" : "filled", target);
  }

  /**
   * Replaces the selection, unless it would grow past the bound.
   *
   * @param next - the new selection
   */
  private select(next: CellSelection): void {
    if (next.size > MAX_EDIT_CELLS) {
      this.host.refuse(this.host.problem("selection-too-large"));
      return;
    }
    this.host.select(next);
  }

  /**
   * Selects the contiguous area of the same tile at a cell.
   *
   * @param cell - the cell
   * @param mode - how it combines
   */
  private wand(cell: Cell, mode: SelectionMode): void {
    const target = this.target();
    if (target === null) {
      return;
    }
    const area = contiguousArea(cell, target.layer.read, target.layer.neighbors, target.layer.inside);
    if ("problem" in area) {
      this.host.refuse(this.host.problem(area.problem));
      return;
    }
    this.select(this.host.selection().combine(area.cells, mode));
  }

  /**
   * Selects every loaded cell with the tile of a cell.
   *
   * @param cell - the cell
   * @param mode - how it combines
   */
  private sameTile(cell: Cell, mode: SelectionMode): void {
    const target = this.target();
    if (target === null) {
      return;
    }
    const cells = sameTileCells(target.layer, cell);
    if (cells.length > MAX_EDIT_CELLS) {
      this.host.refuse(this.host.problem("selection-too-large"));
      return;
    }
    this.select(this.host.selection().combine(cells, mode));
  }

  /**
   * Writes a plan's cells, or says why there are none.
   *
   * @param outcome - the plan's outcome
   * @param kind - what it does
   * @param target - the layer and its name
   */
  private writeOutcome(outcome: PlanOutcome, kind: StrokeKind, target: { readonly layer: EditLayer; readonly name: string }): void {
    if ("problem" in outcome) {
      this.host.refuse(this.host.problem(outcome.problem));
      return;
    }
    const plan = new Plan({ layer: target.layer, selection: CellSelection.EMPTY });
    for (const [x, y, value] of outcome.cells) {
      plan.set(x, y, value);
    }
    this.write(plan, kind, target.name);
  }

  /**
   * Writes a plan's changing cells as one stroke and one undo step, and says so; refuses the whole edit, before
   * anything is sent, when it is too large or reaches cells that are not loaded.
   *
   * @param plan - the plan
   * @param kind - what it does
   * @param name - the layer's name
   * @returns `true` when something was written
   */
  private write(plan: Plan, kind: StrokeKind, name: string): boolean {
    if (plan.unloaded > 0) {
      this.host.refuse(this.host.problem("not-loaded"));
      return false;
    }
    const cells = plan.changes();
    if (cells.length > MAX_EDIT_CELLS) {
      this.host.refuse(this.host.problem("too-large"));
      return false;
    }
    if (cells.length === 0) {
      return false;
    }
    const words = this.host.words(kind, cells.length, name);
    const handle = this.host.stroke(words, STROKE_TAGS[kind]);
    handle.paint(cells);
    handle.end(words);
    this.host.announce(words);
    this.area = null;
    return true;
  }

  /**
   * Returns the contiguous area at a cell for a preview, reusing the last one while the cell lies inside it.
   *
   * @param layer - the layer
   * @param cell - the cell
   * @returns the area's cells, or `null` when it cannot be found whole
   */
  private areaAt(layer: EditLayer, cell: Cell): readonly Cell[] | null {
    const value = layer.read(cell.x, cell.y);
    const known = this.area;
    if (known !== null && value === known.value && known.keys.has(cellKey(cell.x, cell.y))) {
      return known.cells;
    }
    const area = contiguousArea(cell, layer.read, layer.neighbors, layer.inside);
    if ("problem" in area || value === null) {
      this.area = null;
      return null;
    }
    this.area = { value, keys: new Set(area.cells.map(({ x, y }) => cellKey(x, y))), cells: area.cells };
    return area.cells;
  }

  /**
   * Computes the preview for the cell under the pointer or the cursor.
   *
   * @param cell - the cell
   * @returns the preview, or `null` when the tool shows none
   */
  private previewOf(cell: Cell): Preview | null {
    const found = this.host.layer();
    const anchor = this.anchor?.cell ?? null;
    if (this.tool === "select") {
      const area = anchor === null ? 1 : (Math.abs(cell.x - anchor.x) + 1) * (Math.abs(cell.y - anchor.y) + 1);
      return { cells: area > MAX_EDIT_CELLS ? [] : (anchor === null ? [cell] : rectangleCells(anchor, cell)).map(({ x, y }) => [x, y, 0] as const), mode: "select", anchor };
    }
    if ("refusal" in found) {
      return null;
    }
    const clip = { layer: found.layer, selection: this.host.selection() };
    const brush = { ...this.host.brush(), random: false };
    const stagger = staggerOf(found.layer.geometry.shape);
    switch (this.tool) {
      case "stamp": {
        const plan = new Plan(clip);
        placeStamp(plan, brush, cell, stagger);
        return { cells: plan.list(), mode: "paint", anchor: null };
      }
      case "eraser": {
        const plan = new Plan(clip);
        placeEraser(plan, brush.eraser ?? 1, cell);
        return { cells: plan.list(), mode: "erase", anchor: null };
      }
      case "bucket": {
        if (clip.selection.size > 0 && clip.selection.has(cell.x, cell.y)) {
          const outcome = planBucket(clip, brush, cell);
          return "problem" in outcome ? null : { cells: outcome.cells, mode: "paint", anchor: null };
        }
        const area = this.areaAt(found.layer, cell);
        if (area === null) {
          return null;
        }
        const plan = new Plan(clip);
        fillWithStamp(plan, brush, area, cell);
        return { cells: plan.list(), mode: "paint", anchor: null };
      }
      case "wand": {
        const area = this.areaAt(found.layer, cell);
        return area === null ? null : { cells: area.map(({ x, y }) => [x, y, 0] as const), mode: "select", anchor: null };
      }
      case "same":
        return { cells: [[cell.x, cell.y, 0]], mode: "select", anchor: null };
      default: {
        if (anchor === null) {
          const plan = new Plan(clip);
          placeStamp(plan, brush, cell, stagger);
          return { cells: plan.list(), mode: "paint", anchor: null };
        }
        const kind: ShapeKind = SHAPES[this.tool] ?? this.shapeKind;
        const outcome = planShape(clip, brush, kind, anchor, cell);
        return "problem" in outcome ? { cells: [], mode: "paint", anchor } : { cells: outcome.cells, mode: "paint", anchor };
      }
    }
  }
}
