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
 * The editing state of a map view: the tool, the stamp, random mode, the selection and the clipboard, the session
 * that turns gestures into strokes, the words for what happened, and the others' brushes on the map.
 *
 * @remarks
 * Painting goes through the grid hooks of the layers (`beginStroke().paint().end()`), so every stroke is shown at
 * once, sent in slices, recorded in the stroke journal and undone per person by the shell's keys, with its words
 * ("Painted 24 tiles on Ground") as the undo step's label. The layer painted is the active one; a layer that is not a
 * tile layer, is hidden, is locked (itself or a group around it) or is still loading refuses with a sentence that
 * says what to do.
 *
 * @packageDocumentation
 */

import { useLiveHistory, usePresence, useToast, useViewState } from "@parison/module-sdk";
import type { DocumentHistory, GridCell, PaintedOverNotice } from "@parison/module-sdk";
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";

import { messages } from "../messages.ts";
import type { MapT } from "../messages.ts";
import { walkLayers } from "../model/head.ts";
import type { MapHeadJson, TilesetJson } from "../model/head.ts";
import { tileOf } from "../model/tiles.ts";
import { CHUNK_CELLS } from "../render/geometry.ts";
import type { Cell } from "../render/geometry.ts";
import { layerName, tileWords } from "../view/inspector/describe.ts";
import type { MapViewState } from "../view/context.ts";
import type { PeerMark } from "../view/canvas/stage.ts";
import { lockOf } from "./headEdits.ts";
import { isBuiltInObjectTool, isContributedTool, isObjectTool } from "./objects/session.ts";
import { useObjectEditing } from "./objects/useObjectEditing.ts";
import type { ObjectEditingState } from "./objects/useObjectEditing.ts";
import type { Brush, EditLayer } from "./plan.ts";
import { CellSelection } from "./selection.ts";
import { EditSession, isEditTool, PAINT_TOOLS } from "./session.ts";
import type { EditProblem, MapTool, Preview, StrokeKind } from "./session.ts";
import { chunkOrder, MAX_EDIT_CELLS, MAX_STAMP_CELLS, Neighbors } from "./shapes.ts";
import { flipStamp, NO_STAMP, plainGid, singleStamp, stampSize, staggerOf, turnStamp } from "./stamp.ts";
import type { Stamp } from "./stamp.ts";

/**
 * Returns the sentence for an edit refused before it started.
 *
 * @param t - the strings
 * @param problem - what stopped it
 * @returns the sentence
 */
export function problemWords(t: MapT, problem: EditProblem): string {
  switch (problem) {
    case "too-large":
      return t("edit.area.tooLarge");
    case "selection-too-large":
      return t("edit.area.selectionTooLarge");
    case "stamp-too-large":
      return t("edit.area.stampTooLarge");
    case "no-stamp":
      return t("edit.area.noStamp");
    case "empty-on-layer":
      return t("edit.area.emptyOnLayer");
    case "edgeless":
      return t("edit.area.edgeless");
    default:
      return t("edit.area.notLoaded");
  }
}

/** How long a refusal stays in the status bar, in milliseconds. */
const REFUSAL_SHOWS = 5000;

/** How long the same refusal of the server is told only once, in milliseconds. */
const REFUSAL_QUIET = 3000;

/** How often presence is sent at most, in milliseconds. */
const PRESENCE_EVERY = 100;

/**
 * What a person on the map tells the others: where they are, how they paint, and what they selected.
 *
 * @remarks
 * The server passes on the presence fields `cursor`, `selection` and `viewport` only, so the tool, the layer and the
 * brush travel inside `cursor`, and the selected objects inside `selection`.
 */
export interface MapPresence {
  /** The cell under the pointer or the cursor, with the tool, the layer painted on and the brush's size in cells. */
  readonly cursor?: {
    readonly x: number;
    readonly y: number;
    readonly tool?: string;
    readonly layer?: string;
    readonly brush?: { readonly width: number; readonly height: number };
  };
  /** The objects they selected, by layer. */
  readonly selection?: { readonly objects?: Readonly<Record<string, readonly string[]>> };
  /** Other fields of the presence state. */
  readonly [key: string]: unknown;
}

/** The editing state, shared by the canvas, the rail, the dock and the status bar. */
export interface EditingState {
  /** Whether the person edits here: they may, and the simple view is off. */
  readonly enabled: boolean;
  /** Whether the active layer is an object layer, so the rail offers the object tools. */
  readonly objectLayer: boolean;
  /** The object tools' state: the selected objects, the snap mode, the session. */
  readonly objects: ObjectEditingState;
  /** The tool. */
  readonly tool: MapTool;
  /**
   * Chooses a tool.
   *
   * @param tool - the tool
   */
  readonly setTool: (tool: MapTool) => void;
  /** The session of gestures. */
  readonly session: EditSession;
  /** The stamp. */
  readonly stamp: Stamp;
  /**
   * Takes a stamp and chooses the stamp brush, unless a painting tool is chosen already.
   *
   * @param stamp - the stamp
   * @param paste - whether it is a copy being pasted, so its strokes are told as pastes
   */
  readonly setStamp: (stamp: Stamp, paste?: boolean) => void;
  /** Words for the stamp: its tile, or its size. */
  readonly stampWords: string;
  /** Whether random mode is on. */
  readonly random: boolean;
  /** Switches random mode. */
  readonly toggleRandom: () => void;
  /** The shape tool's shape. */
  readonly shape: "rectangle" | "ellipse";
  /**
   * Chooses the shape tool's shape.
   *
   * @param shape - the shape
   */
  readonly setShape: (shape: "rectangle" | "ellipse") => void;
  /** The selection. */
  readonly selection: CellSelection;
  /** Whether something was copied. */
  readonly canPaste: boolean;
  /** The last thing done, for the live region. */
  readonly announcement: string;
  /** The last refusal, for the status bar, or `null`. */
  readonly refusal: string | null;
  /** The last refusal alone, without the words of an undo or redo, for the note at the pointer, or `null`. */
  readonly refused: string | null;
  /** The layer painted on, or why none can be. */
  readonly target: { readonly name: string; readonly problem: string | null } | null;
  /** The person's own undo history of live edits, for the bar's buttons. */
  readonly history: DocumentHistory;
  /** The eraser's side in cells, 1 by default. */
  readonly eraser: number;
  /**
   * Sets the eraser's side.
   *
   * @param size - 1 to 8 cells
   */
  readonly setEraser: (size: number) => void;
  /** Whether the next click on the map takes the tile there as the stamp. */
  readonly picking: boolean;
  /** Switches the one-click picker, the pointer's way to pick without a modifier key. */
  readonly togglePicking: () => void;
  /** The size of what was copied, or `null` when nothing was. */
  readonly clipboardSize: { readonly width: number; readonly height: number } | null;
  /** Which input the person used last on the map, so the hints speak of keys or of clicks. */
  readonly input: "pointer" | "keyboard";
  /**
   * Notes which input the person used last.
   *
   * @param input - the pointer or the keyboard
   */
  readonly setInput: (input: "pointer" | "keyboard") => void;
  /**
   * Makes the topmost shown, unlocked tile layer with a tile at a cell the active one, when the active layer cannot be
   * painted, and says so; the press that asked paints nothing, so nothing lands where the person did not look.
   *
   * @param cell - the cell pressed
   * @returns `true` when the active layer changed
   */
  readonly adoptLayerAt: (cell: Cell) => boolean;
  /**
   * Mirrors the stamp.
   *
   * @param horizontal - left to right, or top to bottom
   */
  readonly flip: (horizontal: boolean) => void;
  /**
   * Turns the stamp.
   *
   * @param right - clockwise, or counter-clockwise
   */
  readonly turn: (right: boolean) => void;
  /** Copies the selection of the active layer as the clipboard and the stamp. */
  readonly copy: () => void;
  /** Copies the selection and erases it. */
  readonly cut: () => void;
  /** Takes the clipboard as the stamp and chooses the stamp brush. */
  readonly paste: () => void;
  /** Erases the selected cells. */
  readonly deleteSelection: () => void;
  /** Fills the selection with the stamp. */
  readonly fillSelection: () => void;
  /** Clears the selection. */
  readonly clearSelection: () => void;
  /**
   * Selects every cell of the active tile layer, as Ctrl+A does: the whole map when it is finite, every cell that holds
   * a tile and is loaded when it is infinite; says why when there is no layer to select on or the area is too large.
   */
  readonly selectAll: () => void;
  /**
   * Takes the tile under a cell as the stamp: of the active layer, or of the topmost shown tile layer that holds one.
   *
   * @param cell - the cell
   */
  readonly pickAt: (cell: Cell) => void;
  /**
   * Tells the others where the pointer or the cursor is.
   *
   * @param cell - the cell, or `null` when it left the map
   */
  readonly publishCursor: (cell: Cell | null) => void;
  /**
   * Shows where someone painted over the person's cells, from a notice's "Show".
   *
   * @param notice - the notice
   */
  readonly showNotice: (notice: Pick<PaintedOverNotice, "region">) => void;
  /**
   * Says why the server refused an edit of a layer. Cells the model keeps for the person to decide are not said here:
   * the model says how many it keeps, and the notice of kept painting offers the decision.
   *
   * @param layerId - the layer
   * @param reason - the server's reason
   * @param kept - whether the refused cells are kept for the person to decide; `false` when absent
   */
  readonly onRefused: (layerId: string, reason: string, kept?: boolean) => void;
  /**
   * Says something in the live region.
   *
   * @param text - the words
   */
  readonly announce: (text: string) => void;
  /**
   * Says on screen, in the status bar for a few seconds and in the live region, why something the person asked for did
   * not happen, such as a tool key that has no tool here.
   *
   * @param text - the words
   */
  readonly refuse: (text: string) => void;
}

/** The editing context; `null` outside a map view. */
export const EditingContext = createContext<EditingState | null>(null);

/**
 * Returns the editing state of the surrounding map view.
 *
 * @returns the state
 * @throws Error outside a map view
 */
export function useEditingState(): EditingState {
  const state = useContext(EditingContext);
  if (state === null) {
    throw new Error("useEditingState needs a surrounding map view.");
  }
  return state;
}

/**
 * Returns the probability of a tile, from its tileset; 1 where none is set.
 *
 * @param head - the map's head
 * @param tilesets - the loaded tilesets
 * @param gid - the gid without flags
 * @returns the probability
 */
export function probabilityOf(head: MapHeadJson, tilesets: ReadonlyMap<string, TilesetJson>, gid: number): number {
  const tile = tileOf(head, tilesets, gid);
  return tile?.tile?.probability ?? 1;
}

/**
 * Returns the sentence for a refusal of the server.
 *
 * @param t - the strings
 * @param reason - the reason
 * @param layer - the layer's name
 * @returns the sentence
 */
export function refusalWords(t: MapT, reason: string, layer: string): string {
  switch (reason) {
    case "unknown-tile":
      return t("edit.refused.unknownTile", { layer });
    case "out-of-bounds":
      return t("edit.refused.outOfBounds", { layer });
    case "busy":
      return t("edit.refused.busy");
    case "too-large":
      return t("edit.refused.tooLarge");
    case "locked":
      return t("edit.refused.locked", { layer });
    case "read-only":
    case "not-found":
      return t("edit.refused.readOnly");
    case "offline":
    case "closed":
      return t("edit.refused.offline");
    default:
      return t("edit.refused.other", { reason });
  }
}

/**
 * Makes the editing state of a map view.
 *
 * @param view - the view's shared state
 * @param enabled - whether the person edits here
 * @returns the state
 */
export function useEditing(view: MapViewState, enabled: boolean): EditingState {
  const t = messages.useT();
  const toast = useToast();
  const { head, content, stage, shown, activeLayer, setActiveLayer, tilesets, geometry, mayChangeLayer } = view;
  const [tool, setToolState] = useViewState<MapTool>("tool", "inspect");
  const [stamp, setStampState] = useState<Stamp>(NO_STAMP);
  const [random, setRandom] = useState(false);
  const [shape, setShapeState] = useState<"rectangle" | "ellipse">("rectangle");
  const [selection, setSelection] = useState<CellSelection>(CellSelection.EMPTY);
  const [clipboard, setClipboard] = useState<Stamp | null>(null);
  const [eraser, setEraserState] = useState(1);
  const [pasting, setPasting] = useState(false);
  const [picking, setPicking] = useState(false);
  const [lastStep, setLastStep] = useState<string | null>(null);
  const [input, setInputState] = useState<"pointer" | "keyboard">("pointer");
  const setInput = useCallback((next: "pointer" | "keyboard") => setInputState((current) => (current === next ? current : next)), []);
  const [announcement, setAnnouncement] = useState("");
  // A refusal belongs to the tool it was said for; with another tool, that tool's own words take its place.
  const [refused, setRefused] = useState<{ readonly text: string; readonly tool: MapTool } | null>(null);
  const toolNow = useRef(tool);
  useEffect(() => {
    toolNow.current = tool;
  });
  const setRefusal = useCallback((text: string | null) => setRefused(text === null ? null : { text, tool: toolNow.current }), []);
  const refusal = refused !== null && refused.tool === tool ? refused.text : null;
  const refusalTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const lastServerRefusal = useRef<{ readonly reason: string; readonly at: number } | null>(null);

  // The session reads the latest of everything through this ref, so it is made once.
  const latest = useRef({ head, content, shown, activeLayer, tilesets, geometry, stamp, random, selection, t, eraser, pasting, mayChangeLayer });
  useEffect(() => {
    latest.current = { head, content, shown, activeLayer, tilesets, geometry, stamp, random, selection, t, eraser, pasting, mayChangeLayer };
  });

  const announce = useCallback((text: string) => {
    // The region is emptied first, so the same words said twice are heard twice.
    setAnnouncement("");
    queueMicrotask(() => setAnnouncement(text));
  }, []);

  const refuse = useCallback(
    (text: string) => {
      setRefusal(text);
      announce(text);
      if (refusalTimer.current !== null) {
        clearTimeout(refusalTimer.current);
      }
      refusalTimer.current = setTimeout(() => setRefusal(null), REFUSAL_SHOWS);
    },
    [announce, setRefusal],
  );
  useEffect(
    () => () => {
      if (refusalTimer.current !== null) {
        clearTimeout(refusalTimer.current);
      }
    },
    [],
  );

  /** The layer to paint, or why there is none. */
  const resolveLayer = useCallback(() => resolveTarget(latest.current, stage), [stage]);

  const words = useCallback((kind: StrokeKind, count: number, layer: string): string => latest.current.t(`edit.done.${kind}`, { count, layer }), []);

  // The session is made once; its host reads the latest state through the ref only when a gesture calls it, from an
  // event handler or an effect, never while rendering.
  const [session] = useState(
    // eslint-disable-next-line react-hooks/refs
    () =>
      new EditSession({
        layer: () => resolveLayer(),
        brush: (): Brush => {
          const now = latest.current;
          return {
            stamp: now.stamp,
            random: now.random,
            probability: (gid) => probabilityOf(now.head, now.tilesets, gid),
            random01: Math.random,
            eraser: now.eraser,
            paste: now.pasting,
          };
        },
        selection: () => latest.current.selection,
        select: (next) => {
          latest.current = { ...latest.current, selection: next };
          setSelection(next);
          stage.plate.setSelection(next);
          const say = latest.current.t;
          announce(next.size === 0 ? say("edit.selection.none") : say("edit.selection.count", { count: next.size }));
        },
        preview: (preview: Preview | null) => stage.plate.setPreview(preview),
        stroke: (label, tag) => {
          const target = resolveLayer();
          const writer = "refusal" in target ? null : latest.current.content.cells(target.id).writer();
          const stroke = writer?.beginStroke(label ?? undefined, tag ?? undefined) ?? null;
          return {
            paint: (cells) => stroke?.paint(chunkOrder(cells as readonly GridCell[])),
            end: (text) => stroke?.end(text),
          };
        },
        words,
        // A stroke that went through ends the refusal before it, so its words never hide that it worked.
        announce: (text: string) => {
          setRefusal(null);
          announce(text);
        },
        refuse,
        problem: (problem: EditProblem) => problemWords(latest.current.t, problem),
      }),
  );

  // A painting tool with no active tile layer makes the topmost tile layer that shows and is not locked active.
  useEffect(() => {
    if (!enabled || !isEditTool(tool) || activeLayer !== null) {
      return;
    }
    const tiles = walkLayers(head.layers)
      .map((entry) => entry.layer)
      .reverse()
      .filter((layer) => layer.kind === "tiles" && shown.has(layer.id));
    // Where every tile layer is locked, as in maps saved from Tiled with their layers locked, the topmost one is
    // chosen anyway, so the bar says it is locked and offers to unlock it.
    const at = stage.status().hover ?? stage.status().cursor;
    const under = at === null ? undefined : tiles.find((layer) => (content.cells(layer.id).cell(at.x, at.y) ?? 0) !== 0);
    const candidate = under ?? tiles.find((layer) => lockOf(head, layer.id)?.lockedBy === null) ?? tiles[0];
    if (candidate !== undefined) {
      setActiveLayer(candidate.id);
    }
  }, [enabled, tool, activeLayer, head, shown, setActiveLayer, stage, content]);

  const setTool = useCallback(
    (next: MapTool) => {
      setToolState(next);
      if (isEditTool(next)) {
        session.setTool(next);
      } else {
        session.cancel();
        stage.plate.setPreview(null);
      }
    },
    [session, stage, setToolState],
  );

  // Off the editing tools when editing is off, such as after switching to the simple view; a tool kept from before
  // the view was opened again reaches the session.
  useEffect(() => {
    if (!enabled && (isEditTool(tool) || isObjectTool(tool))) {
      setTool("inspect");
    } else if (isEditTool(tool) && session.current !== tool) {
      session.setTool(tool);
    }
  }, [enabled, tool, setTool, session]);

  useEffect(() => {
    session.refreshPreview();
  }, [session, stamp, random, activeLayer, shown, selection, shape]);

  const setStamp = useCallback(
    (next: Stamp, paste = false) => {
      latest.current = { ...latest.current, stamp: next, pasting: paste };
      setStampState(next);
      setPasting(paste);
      // A tile picked answers "pick a tile first".
      setRefusal(null);
      if (enabled && (!isEditTool(tool) || !PAINT_TOOLS.has(tool) || tool === "eraser")) {
        setTool("stamp");
      }
    },
    [enabled, tool, setTool, setRefusal],
  );

  const stampWords = useMemo(() => {
    if (stampSize(stamp) === 0) {
      return t("edit.stamp.none");
    }
    if (stamp.width === 1 && stamp.height === 1) {
      const tile = tileOf(head, tilesets, stamp.cells[0] ?? 0);
      return tile === null ? t("edit.stamp.cells", { width: 1, height: 1 }) : tileWords(t, tile);
    }
    return t("edit.stamp.cells", { width: stamp.width, height: stamp.height });
  }, [stamp, head, tilesets, t]);

  const hexagonal = head.orientation === "hexagonal";
  const stagger = useMemo(() => staggerOf({ orientation: head.orientation, ...(head.staggerAxis === null ? {} : { staggerAxis: head.staggerAxis }), ...(head.staggerIndex === null ? {} : { staggerIndex: head.staggerIndex }) }), [head.orientation, head.staggerAxis, head.staggerIndex]);
  const flip = useCallback(
    (horizontal: boolean) => {
      if (stampSize(latest.current.stamp) > 0) {
        const next = flipStamp(latest.current.stamp, horizontal, hexagonal, stagger);
        latest.current = { ...latest.current, stamp: next };
        setStampState(next);
        announce(latest.current.t(horizontal ? "edit.stamp.flippedX" : "edit.stamp.flippedY"));
      }
    },
    [hexagonal, stagger, announce],
  );
  const turn = useCallback(
    (right: boolean) => {
      if (stampSize(latest.current.stamp) > 0) {
        const next = turnStamp(latest.current.stamp, right, hexagonal, stagger);
        latest.current = { ...latest.current, stamp: next };
        setStampState(next);
        announce(latest.current.t(right ? "edit.stamp.turnedRight" : "edit.stamp.turnedLeft"));
      }
    },
    [hexagonal, stagger, announce],
  );

  const copy = useCallback((): Stamp | null => {
    const target = resolveLayer();
    const now = latest.current;
    if ("refusal" in target) {
      refuse(target.refusal);
      return null;
    }
    if (now.selection.size === 0) {
      refuse(now.t("edit.selection.empty"));
      return null;
    }
    const box = now.selection.box();
    if (box !== null && (box.x1 - box.x0 + 1) * (box.y1 - box.y0 + 1) > MAX_STAMP_CELLS) {
      refuse(problemWords(now.t, "stamp-too-large"));
      return null;
    }
    const taken = now.selection.copy(target.layer.read);
    if (taken === null || box === null) {
      refuse(now.t("edit.area.notLoaded"));
      return null;
    }
    // A copy on a staggered map remembers the parity of its first row or column, so a paste keeps its shape.
    const copied: Stamp = stagger === null ? taken : { ...taken, parity: (stagger.axis === "y" ? box.y0 : box.x0) & 1 };
    setClipboard(copied);
    announce(now.t("edit.copied", { count: now.selection.size }));
    return copied;
  }, [resolveLayer, refuse, announce, stagger]);

  const select = useCallback(
    (next: CellSelection) => {
      latest.current = { ...latest.current, selection: next };
      setSelection(next);
      stage.plate.setSelection(next);
    },
    [stage],
  );

  const actions = useMemo(
    () => ({
      copy: () => {
        copy();
      },
      cut: () => {
        if (copy() !== null) {
          session.eraseSelection("cut");
        }
      },
      paste: () => {
        if (clipboard === null) {
          refuse(latest.current.t("edit.pasteNothing"));
          return;
        }
        // As in Tiled: the copy becomes the stamp and the selection goes, so the paste lands wherever it is put.
        select(CellSelection.EMPTY);
        setStamp(clipboard, true);
        setTool("stamp");
        announce(latest.current.t("edit.pasteReady", { width: clipboard.width, height: clipboard.height }));
      },
      deleteSelection: () => {
        if (latest.current.selection.size === 0) {
          refuse(latest.current.t("edit.selection.empty"));
          return;
        }
        session.eraseSelection("deleted");
      },
      fillSelection: () => {
        if (latest.current.selection.size === 0) {
          refuse(latest.current.t("edit.selection.empty"));
          return;
        }
        session.fillSelection();
      },
      selectAll: () => {
        const target = resolveLayer();
        if ("refusal" in target) {
          refuse(target.refusal);
          return;
        }
        const now = latest.current;
        const cells: Cell[] = [];
        if (now.head.infinite) {
          target.layer.forEachLoaded((x, y) => {
            cells.push({ x, y });
          });
        } else if (now.head.width * now.head.height <= MAX_EDIT_CELLS) {
          for (let y = 0; y < now.head.height; y++) {
            for (let x = 0; x < now.head.width; x++) {
              cells.push({ x, y });
            }
          }
        }
        if (cells.length > MAX_EDIT_CELLS || (!now.head.infinite && now.head.width * now.head.height > MAX_EDIT_CELLS)) {
          refuse(problemWords(now.t, "selection-too-large"));
          return;
        }
        const next = CellSelection.of(cells);
        select(next);
        announce(next.size === 0 ? now.t("edit.selection.none") : now.t("edit.selection.count", { count: next.size }));
      },
      clearSelection: () => {
        if (latest.current.selection.size > 0) {
          select(CellSelection.EMPTY);
          announce(latest.current.t("edit.selection.none"));
        }
      },
    }),
    [copy, session, clipboard, setStamp, setTool, announce, refuse, select, resolveLayer],
  );

  const pickAt = useCallback(
    (cell: Cell) => {
      const now = latest.current;
      const order = walkLayers(now.head.layers).map((entry) => entry.layer).filter((layer) => layer.kind === "tiles" && now.shown.has(layer.id));
      setPicking(false);
      // The tile the person sees: the topmost shown layer that holds one there. As an eyedropper does, taking it keeps
      // the layer the person paints on; only with none chosen yet does that layer become the one painted.
      for (const layer of order.reverse()) {
        const value = now.content.cells(layer.id).cell(cell.x, cell.y);
        if (value !== null && value !== 0) {
          if (now.activeLayer === null) {
            setActiveLayer(layer.id);
          }
          setStamp(singleStamp(value));
          const tile = tileOf(now.head, now.tilesets, value);
          announce(now.t("edit.picked", { tile: tile === null ? String(plainGid(value)) : tileWords(now.t, tile), layer: layerName(now.t, layer) }));
          return;
        }
      }
      refuse(now.t("edit.pickedNothing"));
    },
    [setStamp, announce, refuse, setActiveLayer],
  );

  // A press on the map while the active layer cannot be painted: the layer the person sees there is taken instead.
  const adoptLayerAt = useCallback(
    (cell: Cell): boolean => {
      const now = latest.current;
      const active = now.activeLayer === null ? null : lockOf(now.head, now.activeLayer);
      if (active === null || (active.lockedBy === null && now.shown.has(active.layer.id))) {
        return false;
      }
      const order = walkLayers(now.head.layers)
        .map((entry) => entry.layer)
        .filter((layer) => layer.kind === "tiles" && now.shown.has(layer.id))
        .reverse();
      const under = order.find((layer) => lockOf(now.head, layer.id)?.lockedBy === null && (now.content.cells(layer.id).cell(cell.x, cell.y) ?? 0) !== 0);
      if (under === undefined || under.id === active.layer.id) {
        return false;
      }
      setActiveLayer(under.id);
      announce(now.t("edit.layer.adopted", { layer: layerName(now.t, under), was: layerName(now.t, active.layer) }));
      return true;
    },
    [announce, setActiveLayer],
  );

  // Presence: where the person is and how they paint, at most ten times a second; the others are drawn on the plate.
  const presence = usePresence<MapPresence>();
  const publish = presence.publish;
  const pendingCursor = useRef<{ cell: Cell | null; timer: ReturnType<typeof setTimeout> | null }>({ cell: null, timer: null });
  const toolRef = useRef(tool);
  useEffect(() => {
    toolRef.current = tool;
  });
  const publishCursor = useCallback(
    (cell: Cell | null) => {
      const pending = pendingCursor.current;
      pending.cell = cell;
      if (pending.timer !== null) {
        return;
      }
      pending.timer = setTimeout(() => {
        pending.timer = null;
        const now = latest.current;
        const at = pending.cell;
        const editing = isEditTool(toolRef.current) || isObjectTool(toolRef.current);
        publish({
          cursor:
            at === null
              ? undefined
              : {
                  x: at.x,
                  y: at.y,
                  ...(editing ? { tool: toolRef.current } : {}),
                  ...(editing && now.activeLayer !== null ? { layer: now.activeLayer } : {}),
                  ...(editing && stampSize(now.stamp) > 0 && isEditTool(toolRef.current) ? { brush: { width: now.stamp.width, height: now.stamp.height } } : {}),
                },
        });
      }, PRESENCE_EVERY);
    },
    [publish],
  );
  useEffect(
    () => () => {
      if (pendingCursor.current.timer !== null) {
        clearTimeout(pendingCursor.current.timer);
      }
    },
    [],
  );
  const peers = useMemo<PeerMark[]>(() => {
    const names = new Map(walkLayers(head.layers).map((entry) => [entry.layer.id, layerName(t, entry.layer)]));
    return presence.others.flatMap((peer) => {
      const state = peer.state;
      const at = state?.cursor;
      if (state === null || at === undefined || typeof at.x !== "number" || typeof at.y !== "number") {
        return [];
      }
      const name = peer.person.displayName === "" ? peer.person.username : peer.person.displayName;
      const toolWord = typeof at.tool === "string" && isToolName(at.tool)
        ? t(`edit.tools.${at.tool}`)
        : typeof at.tool === "string" && isBuiltInObjectTool(at.tool)
          ? t(`objectEdit.tools.${at.tool}`)
          : null;
      const layer = typeof at.layer === "string" ? names.get(at.layer) : undefined;
      const label = toolWord === null ? name : layer === undefined ? `${name} · ${toolWord}` : `${name} · ${toolWord} · ${layer}`;
      const brush = at.brush !== undefined && typeof at.brush.width === "number" && typeof at.brush.height === "number" ? at.brush : { width: 1, height: 1 };
      return [{ key: peer.connection, label, cell: { x: at.x, y: at.y }, footprint: brush }];
    });
  }, [presence.others, head.layers, t]);
  useEffect(() => {
    stage.setPeers(peers);
  }, [stage, peers]);

  // The object tools: their selection, shared with the others, and their marks.
  const share = useCallback((objects: Readonly<Record<string, readonly string[]>> | undefined) => publish({ selection: objects === undefined ? undefined : { objects } }), [publish]);
  const stampTile = stamp.width === 1 && stamp.height === 1 ? (stamp.cells[0] ?? null) : null;
  const objects = useObjectEditing({ view, enabled, tool, stampTile, announce, refuse, others: presence.others, share });
  const activeKind = activeLayer === null ? null : (walkLayers(head.layers).find((entry) => entry.layer.id === activeLayer)?.layer.kind ?? null);
  const objectLayer = activeKind === "objects";
  // As in Tiled, the tools follow the kind of the active layer: choosing an object layer while painting takes the
  // object selection tool, and choosing a tile layer while an object tool is on takes the stamp brush.
  const lastKind = useRef(activeKind);
  useEffect(() => {
    if (lastKind.current === activeKind) {
      return;
    }
    lastKind.current = activeKind;
    if (!enabled) {
      return;
    }
    if (activeKind === "objects" && isEditTool(tool)) {
      setTool("objects");
    } else if (activeKind === "tiles" && isObjectTool(tool) && !isContributedTool(tool)) {
      setTool("stamp");
    }
  }, [activeKind, enabled, tool, setTool]);

  const showNotice = useCallback(
    (notice: Pick<PaintedOverNotice, "region">) => {
      const box = { x0: notice.region.x, y0: notice.region.y, x1: notice.region.x + notice.region.width - 1, y1: notice.region.y + notice.region.height - 1 };
      showBox(stage, box);
    },
    [stage],
  );

  // The object tools say their own refusals (a deletion of an object in use, a lock set meanwhile); the hook that
  // knows them comes later in this function, so its answer is read through a ref.
  const objectRefusal = useRef<(layerId: string, reason: string) => string | null>(() => null);
  const onRefused = useCallback(
    (layerId: string, reason: string, kept = false) => {
      if (kept) {
        return;
      }
      const now = Date.now();
      const last = lastServerRefusal.current;
      if (last !== null && last.reason === reason && now - last.at < REFUSAL_QUIET) {
        return;
      }
      lastServerRefusal.current = { reason, at: now };
      const layer = walkLayers(latest.current.head.layers).find((entry) => entry.layer.id === layerId)?.layer;
      const text = objectRefusal.current(layerId, reason) ?? refusalWords(latest.current.t, reason, layer === undefined ? layerId : layerName(latest.current.t, layer));
      // The notice says it once, aloud too; a second copy at the pointer would only repeat it.
      toast({ kind: "error", message: text });
    },
    [toast],
  );

  // Computed on every render: the layer's grid hook comes and goes with its loading, which re-renders the view.
  const found = enabled && activeLayer !== null ? resolveTarget({ head, content, shown, activeLayer, geometry, t, mayChangeLayer }, stage) : null;
  const activeEntry = activeLayer === null ? undefined : walkLayers(head.layers).find((entry) => entry.layer.id === activeLayer)?.layer;
  const targetName = activeEntry === undefined ? activeLayer : layerName(t, activeEntry);
  const targetProblem = found === null || !("refusal" in found) ? null : found.refusal;
  const hasTarget = found !== null;
  const target = useMemo(() => (!hasTarget || targetName === null ? null : { name: targetName, problem: targetProblem }), [hasTarget, targetName, targetProblem]);

  // The layer's cells changed (a stroke, someone else's, a reload): previews that searched them search again.
  useEffect(() => {
    if (activeLayer === null) {
      return undefined;
    }
    return content.cells(activeLayer).subscribeChunks(() => session.invalidate());
  }, [content, activeLayer, session]);

  // Undo and redo, as buttons beside the keys; a step taken by the keys is said in the status line for a moment.
  const history = useLiveHistory();
  const before = useRef({ undo: history.undoLabel ?? null, redo: history.redoLabel ?? null });
  useEffect(() => {
    const was = before.current;
    const undo = history.undoLabel ?? null;
    const redo = history.redoLabel ?? null;
    if (redo !== null && redo === was.undo && redo !== was.redo) {
      setLastStep(t("edit.undone", { what: redo }));
      announce(t("edit.undone", { what: redo }));
    } else if (undo !== null && undo === was.redo && undo !== was.undo) {
      setLastStep(t("edit.redone", { what: undo }));
      announce(t("edit.redone", { what: undo }));
    }
    before.current = { undo, redo };
  }, [history.undoLabel, history.redoLabel, t, announce]);
  useEffect(() => {
    if (lastStep === null) {
      return undefined;
    }
    const timer = setTimeout(() => setLastStep(null), REFUSAL_SHOWS);
    return () => clearTimeout(timer);
  }, [lastStep]);

  const setEraser = useCallback((size: number) => setEraserState(Math.max(1, Math.min(8, Math.round(size)))), []);
  const togglePicking = useCallback(() => setPicking((value) => !value), []);

  const toggleRandom = useCallback(() => {
    const next = !latest.current.random;
    latest.current = { ...latest.current, random: next };
    setRandom(next);
    announce(latest.current.t(next ? "edit.randomOn" : "edit.randomOff"));
  }, [announce]);

  const setShape = useCallback(
    (next: "rectangle" | "ellipse") => {
      setShapeState(next);
      session.setShape(next);
    },
    [session],
  );

  useEffect(() => {
    objectRefusal.current = objects.refusalOf;
  }, [objects.refusalOf]);

  return useMemo<EditingState>(
    () => ({
      enabled,
      objectLayer,
      objects,
      tool,
      setTool,
      session,
      stamp,
      setStamp,
      stampWords,
      random,
      toggleRandom,
      shape,
      setShape,
      selection,
      canPaste: clipboard !== null,
      announcement,
      refusal: refusal ?? lastStep,
      refused: refusal,
      target,
      history,
      eraser,
      setEraser,
      picking,
      togglePicking,
      clipboardSize: clipboard === null ? null : { width: clipboard.width, height: clipboard.height },
      input,
      setInput,
      adoptLayerAt,
      flip,
      turn,
      ...actions,
      pickAt,
      publishCursor,
      showNotice,
      onRefused,
      announce,
      refuse,
    }),
    [enabled, objectLayer, objects, tool, setTool, session, stamp, setStamp, stampWords, random, toggleRandom, announce, shape, setShape, selection, clipboard, announcement, refusal, lastStep, target, history, eraser, setEraser, picking, togglePicking, input, setInput, adoptLayerAt, flip, turn, actions, pickAt, publishCursor, showNotice, onRefused, refuse],
  );
}

/** What {@link resolveTarget} reads. */
interface TargetInputs {
  /** The map's head. */
  readonly head: MapHeadJson;
  /** The loaded content. */
  readonly content: MapViewState["content"];
  /** The layers that show. */
  readonly shown: ReadonlySet<string>;
  /** The active layer. */
  readonly activeLayer: string | null;
  /** The map's geometry. */
  readonly geometry: MapViewState["geometry"];
  /** The strings. */
  readonly t: MapT;
  /** Whether the person may change a layer, by the access their role and the project's rules give them. */
  readonly mayChangeLayer: (layerId: string) => boolean;
}

/**
 * Finds the layer a tool paints on: the active one, when it is a tile layer that shows, is not locked, may be changed
 * by the person and is loaded.
 *
 * @param now - the head, the content, what shows, the active layer, the geometry and the strings
 * @param stage - the stage, for the chunks in view on an infinite map
 * @returns the layer with its name and id, or the sentence why none can be painted
 */
function resolveTarget(now: TargetInputs, stage: MapViewState["stage"]): { readonly layer: EditLayer; readonly name: string; readonly id: string } | { readonly refusal: string } {
  const words = now.t;
  if (now.activeLayer === null) {
    return { refusal: words("edit.layer.none") };
  }
  const found = lockOf(now.head, now.activeLayer);
  if (found === null) {
    return { refusal: words("edit.layer.none") };
  }
  const name = layerName(words, found.layer);
  if (found.layer.kind !== "tiles") {
    return { refusal: words("edit.layer.notTiles", { layer: name }) };
  }
  if (!now.shown.has(found.layer.id)) {
    return { refusal: words("edit.layer.hidden", { layer: name }) };
  }
  if (found.lockedBy !== null) {
    return {
      refusal: found.lockedBy === found.layer ? words("edit.layer.locked", { layer: name }) : words("edit.layer.groupLocked", { layer: name, group: layerName(words, found.lockedBy) }),
    };
  }
  if (!now.mayChangeLayer(found.layer.id)) {
    return { refusal: words("access.readOnlyLayer", { layer: name }) };
  }
  const grid = now.content.cells(found.layer.id);
  if (grid.writer() === null) {
    return { refusal: words("edit.layer.loading", { layer: name }) };
  }
  const mapHead = now.head;
  const finite = !mapHead.infinite;
  const layer: EditLayer = {
    geometry: now.geometry,
    neighbors: neighborsOf(now.geometry),
    read: (x, y) => grid.cell(x, y),
    inside: (x, y) => (finite ? x >= 0 && y >= 0 && x < mapHead.width && y < mapHead.height : Math.abs(x) < 2 ** 24 && Math.abs(y) < 2 ** 24),
    forEachLoaded: (visit) => {
      const range = finite
        ? { x0: 0, y0: 0, x1: Math.ceil(mapHead.width / CHUNK_CELLS) - 1, y1: Math.ceil(mapHead.height / CHUNK_CELLS) - 1 }
        : visibleChunks(stage);
      for (let cy = range.y0; cy <= range.y1; cy++) {
        for (let cx = range.x0; cx <= range.x1; cx++) {
          const cells = grid.chunk(cx, cy);
          if (cells === null) {
            continue;
          }
          cells.forEach((value, index) => {
            if (value !== 0) {
              visit(cx * CHUNK_CELLS + (index % CHUNK_CELLS), cy * CHUNK_CELLS + Math.floor(index / CHUNK_CELLS), value);
            }
          });
        }
      }
    },
  };
  return { layer, name, id: found.layer.id };
}

/** The tool names a peer may report. */
const TOOL_NAMES: ReadonlySet<string> = new Set(["stamp", "eraser", "bucket", "shape", "line", "circle", "select", "wand", "same"]);

/**
 * Tells whether a peer's tool is one this view has words for.
 *
 * @param name - the tool's name
 * @returns `true` for a known editing tool
 */
function isToolName(name: string): name is "stamp" | "eraser" | "bucket" | "shape" | "line" | "circle" | "select" | "wand" | "same" {
  return TOOL_NAMES.has(name);
}

/** The neighbors of each geometry, made once. */
const neighborCache = new WeakMap<object, Neighbors>();

/**
 * Returns the neighbors of a geometry, made once per geometry.
 *
 * @param geometry - the geometry
 * @returns the neighbors
 */
function neighborsOf(geometry: MapViewState["geometry"]): Neighbors {
  let found = neighborCache.get(geometry);
  if (found === undefined) {
    found = new Neighbors(geometry);
    neighborCache.set(geometry, found);
  }
  return found;
}

/**
 * Returns the chunks the view shows on an infinite map, for the same-tile selection.
 *
 * @param stage - the stage
 * @returns the chunk range, at most 64 chunks a side around the view
 */
function visibleChunks(stage: MapViewState["stage"]): { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number } {
  const rect = stage.visibleRect();
  const geometry = stage.mapGeometry;
  if (rect === null || geometry === null) {
    return { x0: 0, y0: 0, x1: -1, y1: -1 };
  }
  const cells = geometry.cellRange(rect);
  const x0 = Math.floor(cells.x0 / CHUNK_CELLS);
  const y0 = Math.floor(cells.y0 / CHUNK_CELLS);
  return { x0, y0, x1: Math.min(x0 + 63, Math.floor(cells.x1 / CHUNK_CELLS)), y1: Math.min(y0 + 63, Math.floor(cells.y1 / CHUNK_CELLS)) };
}

/**
 * Moves the view to a box of cells, zoomed in far enough to see it, and marks it, and the cells in it when known, until
 * the pointer moves.
 *
 * @param stage - the stage
 * @param box - the box
 * @param cells - the cells to mark
 */
export function showBox(stage: MapViewState["stage"], box: { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number }, cells: readonly Cell[] = []): void {
  const geometry = stage.mapGeometry;
  if (geometry === null) {
    return;
  }
  const a = geometry.cellRect(box.x0, box.y0);
  const b = geometry.cellRect(box.x1, box.y1);
  const x0 = Math.min(a.x, b.x);
  const y0 = Math.min(a.y, b.y);
  stage.frame({ x: x0, y: y0, width: Math.max(a.x + a.width, b.x + b.width) - x0, height: Math.max(a.y + a.height, b.y + b.height) - y0 });
  stage.plate.setFlash(box, cells);
}
