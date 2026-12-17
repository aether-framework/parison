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
 * The map's canvas with its tool rail, its minimap plate and the words for people who cannot see it.
 *
 * @remarks
 * The canvas region is one focusable element, an application in ARIA's terms, so the keys inside it belong to the map
 * and Tab leaves it for the panels. The arrow keys move a keyboard cursor over the cells, the camera follows it, and a
 * polite live region says what the cell holds after the cursor rests. Pointer and keyboard reach the same things:
 * clicking a cell or Enter on it selects it, dragging or Space and dragging moves the map, the wheel and a pinch zoom
 * about the pointer, the keys zoom about the cursor. A click on a comment's pin, or on the outline or stroke of its marks
 * where no object is, and Enter on a cell a comment covers open that comment in the dock; Enter again inspects the
 * cell. With the comment tool, a click on a pin opens the comment.
 *
 * Those who may edit get the painting and selection tools in the rail, by Tiled's letters. With one of them, a press,
 * a drag or Enter at the cursor paints or selects through the editing session; Shift and the arrows paint along the
 * cursor's way, or stretch a selection; I takes the tile at the cursor as the stamp, as Alt and a click does.
 *
 * @packageDocumentation
 */

import { usePermissions, useShortcuts } from "@parison/module-sdk";
import { IconButton } from "@parison/ui";
import { Circle, Eraser, Grid2x2Check, Hand, Image as ImageIcon, MapPin, MessageSquarePlus, MousePointer2, MousePointerClick, PaintBucket, PanelsTopLeft, Pentagon, RectangleHorizontal, Shapes, Slash, Spline, SquareDashed, Stamp as StampIcon, Type, WandSparkles } from "lucide-react";
import { useCallback, useEffect, useId, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, PointerEvent as ReactPointerEvent, ReactElement, ReactNode } from "react";

import { messages } from "../../messages.ts";
import { CommentBar } from "../../comments/CommentBar.tsx";
import { useMapComments } from "../../comments/useMapComments.tsx";
import { useSuggestionReview } from "../../suggestions/useSuggestionReview.ts";
import { SuggestionBar } from "../../suggestions/SuggestionsPanel.tsx";
import { EditBar } from "../../edit/EditBar.tsx";
import { CellSelection } from "../../edit/selection.ts";
import { isBuiltInObjectTool, isContributedTool, isObjectTool, OBJECT_TOOL_KEYS, OBJECT_TOOLS } from "../../edit/objects/session.ts";
import { useMapExtensions } from "../../extend/useMapExtensions.tsx";
import { MapIcon } from "../layers/mapIcons.ts";
import type { ContributedTool, ObjectModifiers } from "../../edit/objects/session.ts";
import type { ObjectPoint } from "../../edit/objects/shapes.ts";
import { isEditTool, NO_MODIFIERS, PAINT_TOOLS, TOOL_KEYS, TWO_STEP_TOOLS } from "../../edit/session.ts";
import type { MapTool, Modifiers } from "../../edit/session.ts";
import { MAX_STAMP_CELLS, rectangleCells } from "../../edit/shapes.ts";
import { staggerOf } from "../../edit/stamp.ts";
import { useEditingState } from "../../edit/useEditing.ts";
import type { Cell } from "../../render/geometry.ts";
import type { ObjectHit } from "../../render/renderer.ts";
import { panBy, wheelStep, wheelZoom, zoomAbout } from "./camera.ts";
import { useMapView } from "../context.ts";
import type { MapSelection } from "../context.ts";
import { FirstHint } from "../FirstHint.tsx";
import { PointerNote, ToolTipContent } from "../toolHelp.tsx";
import { useMapWriter } from "../inspector/writer.ts";
import { closeEscapeLayer, isEditorKey, isTextField, isTypingTarget, useEditorKeys } from "../keyRouting.ts";
import { layerKey } from "../../edit/layerKeys.ts";
import { cellContent, describeCell, objectWords } from "../inspector/describe.ts";
import { Minimap } from "./Minimap.tsx";
import { useObjectPick } from "./objectPick.ts";
import { capturePointer, pointIn } from "./pointer.ts";
import { sameCell } from "./stage.ts";
import { ObjectSelection } from "../../edit/objects/selection.ts";

/** The tools that only look. */
export type LookTool = "inspect" | "pan";

/** How far a pointer moves before a press counts as a drag, in CSS pixels. */
const DRAG_SLOP = 4;

/** How long the keyboard cursor rests before the live region says what is there, in milliseconds. */
const ANNOUNCE_AFTER = 250;

/** The icons of the rail's tools. */
const TOOL_ICONS: Readonly<Record<MapTool, ReactNode>> = {
  inspect: <MousePointer2 />,
  pan: <Hand />,
  comment: <MessageSquarePlus />,
  stamp: <StampIcon />,
  eraser: <Eraser />,
  bucket: <PaintBucket />,
  shape: <Shapes />,
  line: <Slash />,
  circle: <Circle />,
  select: <SquareDashed />,
  wand: <WandSparkles />,
  same: <Grid2x2Check />,
  objects: <MousePointerClick />,
  rectangle: <RectangleHorizontal />,
  point: <MapPin />,
  ellipse: <Circle />,
  polygon: <Pentagon />,
  polyline: <Spline />,
  tile: <ImageIcon />,
  text: <Type />,
};

/** The keys of the rail's tools, as their labels name them. */
const TOOL_LETTERS: Readonly<Partial<Record<MapTool, string>>> = {
  inspect: "V",
  pan: "H",
  comment: "M",
  ...Object.fromEntries(Object.entries(TOOL_KEYS).map(([key, tool]) => [tool, key.toUpperCase()])),
  ...Object.fromEntries(Object.entries(OBJECT_TOOL_KEYS).map(([key, tool]) => [tool, key.toUpperCase()])),
};

/**
 * Reads the modifier keys of an event for the object tools, ⌘ counting as Ctrl.
 *
 * @param event - the event
 * @returns the modifiers
 */
function objectModifiersOf(event: { readonly shiftKey: boolean; readonly ctrlKey: boolean; readonly metaKey: boolean; readonly altKey: boolean }): ObjectModifiers {
  return { shift: event.shiftKey, ctrl: event.ctrlKey || event.metaKey, alt: event.altKey };
}

/**
 * Reads the modifier keys of an event, ⌘ counting as Ctrl.
 *
 * @param event - the event
 * @returns the modifiers
 */
function modifiersOf(event: { readonly shiftKey: boolean; readonly ctrlKey: boolean; readonly metaKey: boolean; readonly altKey?: boolean }): Modifiers {
  return { shift: event.shiftKey, ctrl: event.ctrlKey || event.metaKey, alt: event.altKey === true };
}

/**
 * The map's canvas region with its tool rail and overview.
 *
 * @param props - what K does: toggle the chunk grid
 * @returns the region
 */
export function MapCanvas({ onToggleGrid }: { readonly onToggleGrid: () => void }): ReactElement {
  const t = messages.useT();
  const view = useMapView();
  const extensions = useMapExtensions();
  const comments = useMapComments();
  const review = useSuggestionReview();
  const editing = useEditingState();
  // N and Shift+N step through the suggestions, unless a tool another module contributes took the letter.
  const reviewKeys = review !== null && review.items.length > 0 && !(editing.enabled && extensions?.toolOfKey("n") !== undefined);
  const permissions = usePermissions();
  const { writer, editHere } = useMapWriter();
  const { stage, head, tilesets, content, shown, selection, select, activeLayer } = view;
  const { tool, setTool, session } = editing;
  const pick = useObjectPick();
  const subscribePick = useCallback((listener: () => void) => pick?.subscribe(listener) ?? (() => undefined), [pick]);
  const readPick = useCallback(() => pick?.label() ?? null, [pick]);
  const picking = useSyncExternalStore(subscribePick, readPick, readPick);
  const editTool = editing.enabled && isEditTool(tool);
  const objectTool = editing.enabled && isObjectTool(tool);
  const objectSession = editing.objects.session;
  // The last point of the map the pointer was over, in object space, for a paste at the pointer.
  const lastObjectPoint = useRef<ObjectPoint | null>(null);
  const boxRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const plateRef = useRef<HTMLCanvasElement | null>(null);
  const marksRef = useRef<SVGSVGElement | null>(null);
  const [announcement, setAnnouncement] = useState("");
  const space = useRef(false);
  const drag = useRef<{ id: number; x: number; y: number; moved: boolean; pan: boolean; edit: boolean; capture: Cell | null; last: Cell | null; object?: boolean } | null>(null);
  const pointers = useRef(new Map<number, { x: number; y: number }>());
  const pinch = useRef<{ distance: number; zoom: number } | null>(null);
  // A press of the comment tool on a comment's pin, which opens that comment when it is let go.
  const pinPress = useRef<{ readonly id: number; readonly thread: string } | null>(null);
  const hoverFrame = useRef<number | null>(null);
  const announceTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  // Shift and the arrows: a stroke or a selection follows the cursor until Shift is let go.
  const keyStroke = useRef(false);
  // While Escape from a panel is answered: it takes its steps back but leaves the tool as it is.
  const keepTool = useRef(false);
  // Ctrl+A pressed while no layer was active: it selects everything once the selecting tool has made one active.
  const selectAllPending = useRef(false);
  const selectAllNow = editing.selectAll;
  useEffect(() => {
    if (selectAllPending.current && activeLayer !== null) {
      selectAllPending.current = false;
      // After the editing state above this view has taken the new layer in its own effects.
      queueMicrotask(selectAllNow);
    }
  }, [activeLayer, selectAllNow]);
  const railRef = useRef<HTMLDivElement | null>(null);

  const keysId = useId();

  // The map takes the focus when it opens, so its keys work at once, unless the person is already somewhere.
  useEffect(() => {
    const active = document.activeElement;
    if (active === null || active === document.body) {
      boxRef.current?.focus({ preventScroll: true });
    }
  }, []);

  // The shell's sheet of keys lists the map's, and the painting keys for those who paint.
  const shortcuts = useMemo(
    () => [
      {
        title: t("keys.title"),
        shortcuts: [
          { keys: "←↑→↓", action: t("keys.cursor") },
          { keys: "Ctrl+←↑→↓", action: t("keys.chunk") },
          { keys: "Enter", action: t("keys.select") },
          { keys: "Escape", action: t("keys.clear") },
          { keys: "I", action: t("keys.read") },
          { keys: "+ / −", action: t("keys.zoom") },
          { keys: "0 / Ctrl+0 / Shift+1", action: t("keys.fit") },
          { keys: "1 / Ctrl+1 / Shift+0", action: t("keys.actual") },
          { keys: "Ctrl+= / Ctrl+−", action: t("keys.zoom") },
          { keys: "Ctrl+A / Ctrl+Shift+A", action: t("keys.selectAll") },
          { keys: "K", action: t("keys.grid") },
          { keys: "A", action: t("keys.animations") },
          { keys: "V", action: t("keys.inspect") },
          { keys: "H", action: t("keys.pan") },
          { keys: "Space", action: t("keys.spacePan") },
        ],
      },
      ...(editing.enabled
        ? [
            {
              title: t("edit.keys.title"),
              shortcuts: [
                { keys: "B E F P L O R W S", action: t("edit.keys.tools") },
                { keys: "Enter", action: t("edit.keys.apply") },
                { keys: "Shift+←↑→↓", action: t("edit.keys.extend") },
                { keys: "I / Alt+Click", action: t("edit.keys.pick") },
                { keys: "X / Y", action: t("edit.keys.flip") },
                { keys: "Z / Shift+Z", action: t("edit.keys.turn") },
                { keys: "D", action: t("edit.keys.random") },
                { keys: "Ctrl+C / X / V", action: t("edit.keys.clipboard") },
                { keys: "Delete", action: t("edit.keys.delete") },
                { keys: "Escape", action: t("edit.keys.cancel") },
              ],
            },
            {
              title: t("objectEdit.keys.title"),
              shortcuts: [
                { keys: "S R I C P L T E", action: t("objectEdit.keys.tools") },
                { keys: "Enter", action: t("objectEdit.keys.apply") },
                { keys: "←↑→↓ / Shift+←↑→↓", action: t("objectEdit.keys.move") },
                { keys: "Z / Shift+Z", action: t("objectEdit.keys.turn") },
                { keys: "Page Up / Page Down / Home / End", action: t("objectEdit.keys.order") },
                { keys: "Ctrl+D", action: t("objectEdit.keys.duplicate") },
                { keys: "Ctrl+C / X / V", action: t("objectEdit.keys.clipboard") },
                { keys: "Delete", action: t("objectEdit.keys.delete") },
                { keys: "F2", action: t("objectEdit.bar.pointsHint") },
                { keys: "Enter", action: t("objectEdit.keys.cycle") },
                { keys: "Alt+Click", action: t("objectEdit.keys.takeAway") },
                { keys: "Ctrl+Drag", action: t("objectEdit.keys.free") },
                { keys: "Escape", action: t("objectEdit.keys.cancel") },
              ],
            },
          ]
        : []),
      ...(view.layerActions.canEdit
        ? [
            {
              title: t("layerEdit.keysTitle"),
              shortcuts: [
                { keys: "Ctrl+Shift+N / Alt+Shift+N", action: t("layerEdit.keysNew") },
                { keys: "Ctrl+Shift+D", action: t("layerEdit.keysDuplicate") },
                { keys: "Ctrl+Shift+↑ / ↓", action: t("layerEdit.keysRaise") },
                { keys: "F2", action: t("layerEdit.keysRename") },
                { keys: "Delete", action: t("layerEdit.keysDelete") },
              ],
            },
          ]
        : []),
      ...(comments?.canComment === true
        ? [
            {
              title: t("comments.keys.title"),
              shortcuts: [
                // A tool another module contributes on M keeps the letter, so the sheet names it there only.
                ...(editing.enabled && extensions?.toolOfKey("m") !== undefined ? [] : [{ keys: "M", action: t("comments.keys.tool") }]),
                { keys: "Enter", action: t("comments.keys.mark") },
                { keys: "Shift+Enter", action: t("comments.keys.stretch") },
                { keys: "Ctrl+Enter", action: t("comments.keys.close") },
                { keys: "Backspace", action: t("comments.keys.undo") },
              ],
            },
          ]
        : []),
      ...(reviewKeys
        ? [
            {
              title: t("review.keysTitle"),
              shortcuts: [
                { keys: "N", action: t("review.keyNext") },
                { keys: "Shift+N", action: t("review.keyPrevious") },
              ],
            },
          ]
        : []),
      ...(editing.enabled && extensions !== null && extensions.tools.some((entry) => entry.letter !== null && !entry.failed)
        ? [
            {
              title: t("extend.tools.group"),
              shortcuts: extensions.tools.flatMap((entry) => (entry.letter === null || entry.failed ? [] : [{ keys: entry.letter, action: entry.title }])),
            },
          ]
        : []),
    ],
    [t, editing.enabled, extensions, comments?.canComment, view.layerActions.canEdit, reviewKeys],
  );
  // The sheet names the keys as the keyboards of the person's language print them, as the shell's own keys do.
  const named = useMemo(() => {
    const apple = typeof navigator !== "undefined" && /Mac|iPhone|iPad/u.test(navigator.platform);
    const words: readonly (readonly [RegExp, string])[] = [
      [/\bPage Up\b/gu, t("keys.names.pageUp")],
      [/\bPage Down\b/gu, t("keys.names.pageDown")],
      [/\bCtrl\b/gu, apple ? "⌘" : t("keys.names.ctrl")],
      [/\bShift\b/gu, t("keys.names.shift")],
      [/\bAlt\b/gu, apple ? "⌥" : t("keys.names.alt")],
      [/\bDelete\b/gu, t("keys.names.delete")],
      [/\bSpace\b/gu, t("keys.names.space")],
      [/\bClick\b/gu, t("keys.names.click")],
      [/\bDrag\b/gu, t("keys.names.drag")],
      [/\bHome\b/gu, t("keys.names.home")],
      [/\bEnd\b/gu, t("keys.names.end")],
    ];
    const name = (keys: string): string => words.reduce((text, [pattern, word]) => text.replace(pattern, word), keys);
    return shortcuts.map((group) => ({ ...group, shortcuts: group.shortcuts.map((shortcut) => ({ ...shortcut, keys: name(shortcut.keys) })) }));
  }, [shortcuts, t]);
  useShortcuts(named);

  // The comment tool belongs to those who may comment; a role that lost it goes back to looking.
  const canComment = comments?.canComment === true;
  const commentLetterTaken = editing.enabled && extensions?.toolOfKey("m") !== undefined;
  useEffect(() => {
    if (tool === "comment" && !canComment) {
      setTool("inspect");
    }
  }, [tool, canComment, setTool]);
  // Another tool ends the look at a comment, as it ends any other selection's hold on the map: the person goes to work.
  const toolBefore = useRef(tool);
  useEffect(() => {
    if (toolBefore.current !== tool) {
      toolBefore.current = tool;
      comments?.unfocus();
    }
  }, [tool, comments]);


  useEffect(() => {
    stage.attach(canvasRef.current, marksRef.current, plateRef.current);
    return () => stage.attach(null, null, null);
  }, [stage]);
  useEffect(() => {
    stage.setHoverMark(!editTool);
  }, [stage, editTool]);
  useEffect(() => {
    stage.setWords({ cursor: t("describe.cursor"), hover: t("describe.hover"), selected: t("describe.selectedMark") });
  }, [stage, t]);

  // The canvas follows its box; the stage sizes the canvas in device pixels.
  useEffect(() => {
    const box = boxRef.current;
    if (box === null) {
      return undefined;
    }
    const measure = (): void => {
      const size = stage.measure(box);
      // The corner on the page in the same layout pixels as the size, also in a view shown scaled.
      const rect = box.getBoundingClientRect();
      const scale = rect.width > 0 && size.width > 0 ? size.width / rect.width : 1;
      stage.resize(size, window.devicePixelRatio || 1, { x: rect.left * scale, y: rect.top * scale });
    };
    measure();
    if (typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const observer = new ResizeObserver(measure);
    observer.observe(box);
    return () => observer.disconnect();
  }, [stage]);

  // The selected object is outlined; a selection that names an object no longer loaded is outlined no more.
  const selectedObject = selection?.kind === "object" ? content.objects(selection.layerId).get(selection.id) ?? null : null;
  useEffect(() => {
    stage.setSelected(selection?.kind === "object" && selectedObject !== null ? { layerId: selection.layerId, object: selectedObject } : null);
  }, [stage, selection, selectedObject]);
  useEffect(() => {
    const cell = selection?.kind === "cell" ? selection.cell : selection?.cell ?? null;
    if (cell !== null && !sameCell(cell, stage.status().cursor)) {
      stage.setCursor(cell);
    }
  }, [stage, selection]);

  const describe = useCallback(
    (cell: Cell | null, full: boolean): string => {
      if (cell === null) {
        return describeCell(t, null, null, full);
      }
      const hits = stage.objectsInCell(cell);
      const found = cellContent(head, tilesets, cell, (id) => content.cells(id), shown, hits, (layerId, id) => content.objects(layerId).get(id));
      const words = describeCell(t, found, cell, full);
      // What overlays of other modules show there is read out after the map's own content.
      const rect = view.geometry.cellRect(cell.x, cell.y);
      const shownByOverlays = extensions?.wordsAt({ x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 }) ?? [];
      return shownByOverlays.length === 0 ? words : `${words} ${shownByOverlays.join(". ")}.`;
    },
    [t, stage, head, tilesets, content, shown, view.geometry, extensions],
  );

  const announce = useCallback((text: string, now: boolean) => {
    if (announceTimer.current !== null) {
      clearTimeout(announceTimer.current);
    }
    // The region is emptied first, so the same words asked for again (I on the same cell) are said again.
    setAnnouncement("");
    announceTimer.current = setTimeout(() => setAnnouncement(text), now ? 30 : ANNOUNCE_AFTER);
  }, []);
  useEffect(() => () => {
    if (announceTimer.current !== null) {
      clearTimeout(announceTimer.current);
    }
  }, []);

  /**
   * Selects what lies at a cell: the topmost object at its middle when there is one, cycling through stacked objects
   * on repeated choices, and the cell otherwise.
   */
  const chooseAt = useCallback(
    (cell: Cell, hits: readonly ObjectHit[]): MapSelection => {
      if (hits.length === 0) {
        return { kind: "cell", cell };
      }
      const current = selection?.kind === "object" ? hits.findIndex((hit) => hit.layerId === selection.layerId && hit.object.id === selection.id) : -1;
      const next = hits[(current + 1) % hits.length] ?? hits[0];
      return next === undefined ? { kind: "cell", cell } : { kind: "object", layerId: next.layerId, id: next.object.id, cell };
    },
    [selection],
  );

  const announceSelection = useCallback(
    (chosen: MapSelection) => {
      if (chosen.kind === "object") {
        const object = content.objects(chosen.layerId).get(chosen.id);
        if (object !== undefined) {
          announce(t("describe.selected", { name: objectWords(t, object) }), true);
          return;
        }
      }
      announce(describe(chosen.cell, false), true);
    },
    [announce, content, describe, t],
  );

  /** Keeps a cell on a finite map. */
  const clampCell = useCallback(
    (cell: Cell): Cell => (head.infinite ? cell : { x: Math.max(0, Math.min(head.width - 1, cell.x)), y: Math.max(0, Math.min(head.height - 1, cell.y)) }),
    [head],
  );

  const moveCursor = useCallback(
    (cell: Cell) => {
      if (stage.mapGeometry === null) {
        return;
      }
      const next = clampCell(cell);
      stage.setCursor(next);
      if (editTool) {
        if (keyStroke.current) {
          session.drag(next);
        } else {
          session.hover(next);
        }
        editing.publishCursor(next);
      }
      announce(describe(next, false), false);
    },
    [stage, clampCell, editTool, session, editing, announce, describe],
  );

  /**
   * Takes everything selected off the map in one step, whatever its kind: the cells of a tile selection, the selected
   * objects, and the cell or object the look tools picked with the inspector that shows it. A click can mark several of
   * these at once (Inspect on a cell an object stands on marks the cell and the object), and one Escape takes back what
   * one click marked. The box a click left goes with them; a keyboard cursor stays, for the arrows to go on from.
   *
   * @returns whether anything was selected
   */
  const clearSelections = (): boolean => {
    // A comment looked at steps the map back behind a veil; the same Escape lets the map show whole again.
    const looked = comments?.unfocus() === true;
    const cells = editing.enabled && editing.selection.size > 0;
    const objects = editing.enabled && editing.objects.selection.size > 0;
    if (!cells && !objects && selection === null) {
      return looked;
    }
    if (cells) {
      editing.clearSelection();
    }
    if (objects) {
      editing.objects.select(ObjectSelection.EMPTY);
    }
    select(null);
    if (editing.input === "pointer") {
      stage.setCursor(null);
    }
    return true;
  };

  /** The cursor, or the cell in the middle of the view when there is none yet. */
  const cursorOrMiddle = useCallback((): Cell | null => {
    const cursor = stage.status().cursor;
    if (cursor !== null) {
      return cursor;
    }
    const size = stage.viewSize;
    return stage.cellAt({ x: size.width / 2, y: size.height / 2 }) ?? (head.infinite ? { x: 0, y: 0 } : null);
  }, [stage, head.infinite]);

  /**
   * Returns the point of object space under a screen point, in the active layer's place.
   *
   * @param point - the point in CSS pixels
   * @returns the point, or `null` before the map is shown
   */
  const objectPointAt = (point: { readonly x: number; readonly y: number }): ObjectPoint | null => {
    const world = stage.layerPointAt(point, activeLayer ?? "");
    return world === null ? null : editing.objects.toObject(world);
  };

  /**
   * Returns the middle of the keyboard cursor's cell in object space.
   *
   * @returns the point, or `null` without a cursor
   */
  const cursorObjectPoint = (): ObjectPoint | null => {
    const cell = cursorOrMiddle();
    const geometry = stage.mapGeometry;
    if (cell === null || geometry === null) {
      return null;
    }
    const rect = geometry.cellRect(cell.x, cell.y);
    return editing.objects.toObject({ x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 });
  };

  /**
   * Answers the comment tool's keys and M; returns whether the key was one.
   *
   * @param event - the key
   * @returns `true` when it was handled
   */
  const onCommentKey = (event: ReactKeyboardEvent<HTMLDivElement>): boolean => {
    if (comments === null || !canComment || event.altKey || event.metaKey) {
      return false;
    }
    const key = event.key;
    // A tool another module contributes on M keeps its letter, as contributed tools keep theirs before the map's own.
    if ((key === "m" || key === "M") && !event.ctrlKey && !event.shiftKey && !commentLetterTaken) {
      event.preventDefault();
      setTool(tool === "comment" ? "inspect" : "comment");
      announce(tool === "comment" ? t("tools.inspect") : t("comments.said.tool"), true);
      return true;
    }
    if (tool !== "comment") {
      return false;
    }
    const draft = comments.draft;
    switch (key) {
      case "Enter": {
        event.preventDefault();
        if (event.ctrlKey) {
          const closed = draft.finish();
          announce(comments.saidOf(closed), true);
          return true;
        }
        const cell = cursorOrMiddle();
        if (cell !== null) {
          stage.setCursor(cell);
          announce(comments.saidOf(comments.tapCell(cell, event.shiftKey)), true);
        }
        return true;
      }
      case "Backspace":
      case "Delete":
        event.preventDefault();
        announce(comments.saidOf(draft.undo()), true);
        return true;
      case "Escape":
        if (draft.cancel()) {
          event.preventDefault();
          return true;
        }
        return false;
      default:
        return false;
    }
  };

  /**
   * Answers the keys of the object tools; returns whether the key was one.
   *
   * @param event - the key
   * @returns `true` when it was handled
   */
  const onObjectKey = (event: ReactKeyboardEvent<HTMLDivElement>): boolean => {
    const key = event.key;
    const ctrl = event.ctrlKey || event.metaKey;
    const lower = key.length === 1 ? key.toLowerCase() : key;
    const objects = editing.objects;
    if (ctrl && !event.altKey) {
      if (!objectTool || !["c", "x", "v", "d"].includes(lower)) {
        return false;
      }
      event.preventDefault();
      if (lower === "c") {
        objectSession.copy();
      } else if (lower === "x") {
        objectSession.cut();
      } else if (lower === "v") {
        objectSession.paste(editing.input === "keyboard" ? cursorObjectPoint() : lastObjectPoint.current);
      } else {
        objectSession.duplicate();
      }
      return true;
    }
    if (event.altKey || event.metaKey) {
      return false;
    }
    const chosen = OBJECT_TOOL_KEYS[lower];
    // I picks the point tool only from an object tool: with a look tool it reads the cell, as everywhere else.
    if (chosen !== undefined && !event.shiftKey && editing.objectLayer && (lower !== "i" || objectTool)) {
      event.preventDefault();
      setTool(chosen);
      announce(t(`objectEdit.tools.${chosen}`), true);
      return true;
    }
    if (!objectTool) {
      return false;
    }
    const selected = objects.selection.size > 0;
    const arrows: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    const arrow = arrows[key];
    if (arrow !== undefined && (selected || objectSession.chosenVertex !== null)) {
      event.preventDefault();
      objectSession.nudge(arrow[0], arrow[1], event.shiftKey);
      return true;
    }
    switch (key) {
      case "Delete":
      case "Backspace":
        event.preventDefault();
        if (!objectSession.removeChosenVertex()) {
          objectSession.deleteSelection();
        }
        return true;
      case "Enter": {
        const at = cursorObjectPoint();
        if (at !== null) {
          event.preventDefault();
          objectSession.apply(at, objectModifiersOf(event));
        }
        return true;
      }
      case "F2":
        event.preventDefault();
        objects.setVertexMode(!objects.vertexMode);
        return true;
      case "Escape":
        if (objectSession.cancel()) {
          event.preventDefault();
          return true;
        }
        if (clearSelections()) {
          event.preventDefault();
          return true;
        }
        return false;
      case "PageUp":
      case "PageDown":
      case "Home":
      case "End":
        if (!selected) {
          return false;
        }
        event.preventDefault();
        objects.reorder(key === "PageUp" ? "raise" : key === "PageDown" ? "lower" : key === "Home" ? "top" : "bottom");
        return true;
      default:
    }
    if (lower === "z" && selected) {
      event.preventDefault();
      objectSession.turnSelection(event.shiftKey ? -90 : 90);
      return true;
    }
    return false;
  };

  /**
   * Answers the editing keys; returns whether the key was one.
   *
   * @param event - the key
   * @returns `true` when it was handled
   */
  const onEditKey = (event: ReactKeyboardEvent<HTMLDivElement>): boolean => {
    if (!event.ctrlKey && !event.metaKey && !event.altKey && !event.shiftKey && event.key.length === 1) {
      const contributed = extensions?.toolOfKey(event.key.toLowerCase());
      if (contributed !== undefined) {
        event.preventDefault();
        setTool(contributed);
        return true;
      }
    }
    if (editing.objectLayer || objectTool) {
      const handled = onObjectKey(event);
      // A contributed tool on a tile layer leaves the painting keys to the painting tools.
      if (handled || editing.objectLayer) {
        return handled;
      }
    }
    const key = event.key;
    const ctrl = event.ctrlKey || event.metaKey;
    if (ctrl && !event.altKey) {
      const lower = key.toLowerCase();
      if (lower === "c" || lower === "x" || lower === "v") {
        event.preventDefault();
        if (lower === "c") {
          editing.copy();
        } else if (lower === "x") {
          editing.cut();
        } else {
          editing.paste();
        }
        return true;
      }
      return false;
    }
    if (event.altKey || event.metaKey) {
      return false;
    }
    const lower = key.length === 1 ? key.toLowerCase() : key;
    const chosen = TOOL_KEYS[lower];
    if (chosen !== undefined && !event.shiftKey) {
      event.preventDefault();
      setTool(chosen);
      announce(t(`edit.tools.${chosen}`), true);
      return true;
    }
    if (!editTool) {
      return false;
    }
    switch (lower) {
      case "x":
      case "y":
        event.preventDefault();
        editing.flip(lower === "x");
        return true;
      case "z":
        event.preventDefault();
        editing.turn(!event.shiftKey);
        return true;
      case "d":
        event.preventDefault();
        editing.toggleRandom();
        return true;
      case "i": {
        if (!(isEditTool(tool) && PAINT_TOOLS.has(tool))) {
          return false;
        }
        const cell = cursorOrMiddle();
        if (cell !== null) {
          event.preventDefault();
          editing.pickAt(cell);
        }
        return true;
      }
      case "Delete":
      case "Backspace":
        event.preventDefault();
        editing.deleteSelection();
        return true;
      case "Enter": {
        const cell = cursorOrMiddle();
        if (cell === null) {
          return true;
        }
        event.preventDefault();
        if (event.shiftKey && editing.selection.size > 0) {
          editing.fillSelection();
          return true;
        }
        stage.setCursor(cell);
        session.apply(cell, modifiersOf(event));
        return true;
      }
      case "Escape":
        if (editing.picking) {
          event.preventDefault();
          editing.togglePicking();
          return true;
        }
        if (session.cancel()) {
          event.preventDefault();
          return true;
        }
        if (clearSelections()) {
          event.preventDefault();
          return true;
        }
        return false;
      default:
    }
    const arrows: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    const arrow = arrows[key];
    if (arrow !== undefined && event.shiftKey && (tool === "stamp" || tool === "eraser" || TWO_STEP_TOOLS.has(tool))) {
      // Shift and an arrow: paint along the way, or stretch a selection or a shape from where the cursor was.
      const from = cursorOrMiddle();
      if (from === null) {
        return true;
      }
      event.preventDefault();
      if (!keyStroke.current) {
        keyStroke.current = true;
        if (session.pending === null) {
          session.press(from, NO_MODIFIERS);
        }
      }
      moveCursor({ x: from.x + arrow[0], y: from.y + arrow[1] });
      return true;
    }
    return false;
  };

  /**
   * Says why a tool's letter chose nothing here, instead of nothing: a painting tool on an object layer, an object
   * tool on a tile layer, any tool in a tab that only shows the map or in Simple view.
   *
   * @param lower - the key, in lower case
   * @returns `true` when the key was a tool's letter and was explained
   */
  const explainToolKey = (lower: string): boolean => {
    const tileTool = TOOL_KEYS[lower];
    const objectToolOfKey = OBJECT_TOOL_KEYS[lower];
    // I reads the cell and the view's own letters do what they do, whatever the layer.
    if ((tileTool === undefined && objectToolOfKey === undefined) || lower === "i" || extensions?.toolOfKey(lower) !== undefined) {
      return false;
    }
    const key = lower.toUpperCase();
    if (!editing.enabled) {
      if (!permissions.canEdit) {
        return false;
      }
      if (writer === "opening") {
        editing.refuse(t("map.loading"));
        return true;
      }
      editing.refuse(writer === "here" ? t("edit.keyNotHere.simple", { key }) : t("edit.keyNotHere.otherTab", { key }));
      return true;
    }
    if (editing.objectLayer && tileTool !== undefined && objectToolOfKey === undefined) {
      editing.refuse(t("edit.keyNotHere.tileTool", { key, tool: t(`edit.tools.${tileTool}`) }));
      return true;
    }
    if (!editing.objectLayer && objectToolOfKey !== undefined && tileTool === undefined) {
      editing.refuse(t("edit.keyNotHere.objectTool", { key, tool: t(`objectEdit.tools.${objectToolOfKey}`) }));
      return true;
    }
    return false;
  };

  /**
   * Answers the shortcuts people bring from other editors: Ctrl or Cmd with A selects everything on the active layer
   * (with Shift nothing), with 0 fits the map, with 1 shows it at its actual size, with = or + and - zooms; Shift and 1
   * fits and Shift and 0 shows the actual size, as in Figma. The browser never selects the page's text or zooms the page
   * for them while the map has the keys.
   *
   * @param event - the key
   * @returns `true` when it was one
   */
  const onViewShortcut = (event: ReactKeyboardEvent<HTMLDivElement>): boolean => {
    const key = event.key;
    const code = event.code;
    if ((event.ctrlKey || event.metaKey) && !event.altKey) {
      if (key === "a" || key === "A") {
        event.preventDefault();
        if (event.shiftKey) {
          editing.clearSelection();
          if (editing.objects.selection.size > 0) {
            editing.objects.select(ObjectSelection.EMPTY);
          }
          return true;
        }
        if (!editing.enabled) {
          return true;
        }
        // A look tool gives way to the one that selects, so the selection shows with its count, Delete and Clear.
        if (editing.objectLayer && activeLayer !== null) {
          if (!isObjectTool(tool)) {
            setTool("objects");
          }
          editing.objects.select(ObjectSelection.of([...content.objects(activeLayer).keys()].map((id) => ({ layerId: activeLayer, id }))));
          return true;
        }
        if (!isEditTool(tool)) {
          setTool("select");
        }
        if (activeLayer === null) {
          // The selecting tool makes a tile layer active first; everything on it is selected once it is.
          selectAllPending.current = true;
          return true;
        }
        editing.selectAll();
        return true;
      }
      if (event.shiftKey) {
        return false;
      }
      if (key === "0" || code === "Digit0" || code === "Numpad0") {
        event.preventDefault();
        stage.fit();
        return true;
      }
      if (key === "1" || code === "Digit1" || code === "Numpad1") {
        event.preventDefault();
        stage.zoomTo(1);
        return true;
      }
      if (key === "=" || key === "+" || code === "Equal" || code === "NumpadAdd") {
        event.preventDefault();
        stage.zoomStep(1);
        return true;
      }
      if (key === "-" || code === "Minus" || code === "NumpadSubtract") {
        event.preventDefault();
        stage.zoomStep(-1);
        return true;
      }
      return false;
    }
    if (event.shiftKey && !event.altKey && (code === "Digit1" || code === "Digit0")) {
      event.preventDefault();
      if (code === "Digit1") {
        stage.fit();
      } else {
        stage.zoomTo(1);
      }
      return true;
    }
    return false;
  };

  const onKeyDown = (event: ReactKeyboardEvent<HTMLDivElement>): void => {
    editing.setInput("keyboard");
    // Tiled's layer keys, before the arrows move the cursor.
    if (view.layerActions.canEdit && layerKey(event, view.layerActions, activeLayer)) {
      event.preventDefault();
      return;
    }
    // Escape closes what is open over the map first, such as a card of hints, before it takes anything back.
    if (event.key === "Escape" && !event.ctrlKey && !event.metaKey && !event.altKey && closeEscapeLayer()) {
      event.preventDefault();
      return;
    }
    if (picking !== null && (event.key === "Enter" || event.key === "Escape")) {
      // A field of the inspector waits for an object: Enter answers with the object at the cursor, Escape takes it back.
      event.preventDefault();
      if (event.key === "Escape") {
        pick?.cancel();
        return;
      }
      const cell = cursorOrMiddle();
      const chosen = cell === null ? null : chooseAt(cell, stage.objectsInCell(cell));
      if (chosen?.kind === "object") {
        pick?.finish({ layerId: chosen.layerId, id: chosen.id });
      } else {
        announce(t("objectInspector.pick.none"), true);
      }
      return;
    }
    if (picking === null && reviewKeys && (event.key === "n" || event.key === "N") && !event.ctrlKey && !event.metaKey && !event.altKey) {
      event.preventDefault();
      review?.step(event.shiftKey ? -1 : 1);
      return;
    }
    if (picking === null && onCommentKey(event)) {
      return;
    }
    // While a field waits for an object, the keys move the cursor over the map rather than edit.
    if (picking === null && editing.enabled && onEditKey(event)) {
      return;
    }
    if (picking === null && !event.ctrlKey && !event.metaKey && !event.altKey && !event.shiftKey && event.key.length === 1 && explainToolKey(event.key.toLowerCase())) {
      event.preventDefault();
      return;
    }
    if (onViewShortcut(event)) {
      return;
    }
    if (event.altKey || event.metaKey) {
      return;
    }
    const key = event.key;
    const step = event.ctrlKey ? 32 : 1;
    const arrows: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    const arrow = arrows[key];
    if (arrow !== undefined) {
      event.preventDefault();
      const from = stage.status().cursor;
      const base = from ?? cursorOrMiddle();
      if (base !== null) {
        moveCursor(from === null ? base : { x: base.x + arrow[0] * step, y: base.y + arrow[1] * step });
      }
      return;
    }
    if (event.ctrlKey) {
      return;
    }
    switch (key) {
      case "Home":
      case "End": {
        const base = cursorOrMiddle();
        if (base !== null && !head.infinite) {
          event.preventDefault();
          moveCursor({ x: key === "Home" ? 0 : head.width - 1, y: base.y });
        }
        return;
      }
      case "Enter": {
        const cell = cursorOrMiddle();
        if (cell !== null) {
          event.preventDefault();
          stage.setCursor(cell);
          const objects = stage.objectsInCell(cell);
          // Enter on a cell a comment covers, where no object is, opens the comment; once it is open, Enter inspects.
          const thread = objects.length === 0 && comments !== null ? comments.threadAtCell(cell) : null;
          if (thread !== null) {
            comments?.open(thread);
            return;
          }
          const chosen = chooseAt(cell, objects);
          select(chosen);
          announceSelection(chosen);
        }
        return;
      }
      case "Escape": {
        // Escape goes one step back at a time: the gesture under way and the selection went first, then the tool
        // gives way to the one that selects, as in Tiled and Figma.
        if (clearSelections()) {
          event.preventDefault();
          return;
        }
        const home: MapTool = editing.enabled && editing.objectLayer ? "objects" : "inspect";
        if (tool !== home && tool !== "inspect" && !keepTool.current) {
          event.preventDefault();
          setTool(home);
          announce(home === "objects" ? t("objectEdit.tools.objects") : t("tools.inspect"), true);
        }
        return;
      }
      case "i":
      case "I":
        event.preventDefault();
        announce(describe(cursorOrMiddle(), true), true);
        return;
      case "+":
      case "=":
        event.preventDefault();
        stage.zoomStep(1);
        return;
      case "-":
        event.preventDefault();
        stage.zoomStep(-1);
        return;
      case "0":
        event.preventDefault();
        stage.fit();
        return;
      case "1":
        event.preventDefault();
        stage.zoomTo(1);
        return;
      case "k":
      case "K":
        event.preventDefault();
        onToggleGrid();
        return;
      case "a":
      case "A":
        event.preventDefault();
        stage.setPlaying(!stage.status().playing);
        return;
      case "h":
      case "H":
        event.preventDefault();
        setTool(tool === "pan" ? "inspect" : "pan");
        return;
      case "v":
      case "V":
        event.preventDefault();
        setTool("inspect");
        announce(t("tools.inspect"), true);
        return;
      case " ":
        event.preventDefault();
        space.current = true;
        return;
      default:
    }
  };

  // The map's keys work wherever the focus is in the editor: the rail, the dock, the inspector, the bars, and the page
  // when a dialog closed and the focus fell to it. A control keeps the keys it answers itself, a field its typing.
  useEditorKeys(
    () => boxRef.current?.closest<HTMLElement>("[data-map-editor]") ?? boxRef.current,
    (event, origin) => {
      const target = event.target;
      if (target instanceof Node && boxRef.current?.contains(target) === true) {
        return;
      }
      // Tiled's layer keys work from the dock and the bars as well, never while a field takes the typing.
      if (!isTypingTarget(target) && view.layerActions.canEdit && layerKey(event, view.layerActions, activeLayer)) {
        event.preventDefault();
        return;
      }
      if (event.key === "Escape" && isTextField(target)) {
        // A field with nothing to take back hands the keys back to the map, and what is selected stays selected, so
        // the next key moves, deletes or chooses a tool rather than typing.
        event.preventDefault();
        boxRef.current?.focus({ preventScroll: true });
        return;
      }
      // Escape in a panel takes back what is under way or selected, but keeps the tool: the person who took a tile
      // in the dock and presses Escape wants back to the map with it. The rail and the page go the whole way.
      const fromPanel = event.key === "Escape" && origin === "inside" && !(target instanceof Node && railRef.current?.contains(target) === true);
      const selectAll = (event.ctrlKey || event.metaKey) && !event.altKey && (event.key === "a" || event.key === "A") && !isTypingTarget(target);
      if (origin === "page" || isEditorKey(event) || selectAll) {
        keepTool.current = fromPanel;
        try {
          onKeyDown(event as unknown as ReactKeyboardEvent<HTMLDivElement>);
        } finally {
          keepTool.current = false;
        }
      }
      if (fromPanel) {
        // The one key back from the dock to the map.
        event.preventDefault();
        boxRef.current?.focus({ preventScroll: true });
      }
    },
  );

  const onKeyUp = (event: ReactKeyboardEvent<HTMLDivElement>): void => {
    if (event.key === " ") {
      space.current = false;
    }
    if (event.key === "Shift" && keyStroke.current) {
      keyStroke.current = false;
      const cell = stage.status().cursor;
      if (cell !== null) {
        if (session.pending !== null) {
          // A selection or a shape stretched with Shift ends where the cursor stands.
          session.apply(cell, NO_MODIFIERS);
        } else {
          session.release(cell, NO_MODIFIERS);
        }
      }
    }
  };

  const local = (event: { clientX: number; clientY: number }): { x: number; y: number } => {
    const box = boxRef.current;
    return box === null ? { x: event.clientX, y: event.clientY } : pointIn(box, event.clientX, event.clientY);
  };

  const onPointerDown = (event: ReactPointerEvent<HTMLDivElement>): void => {
    // Text the page had selected (a Ctrl+A elsewhere) would turn the next drag into the browser's drag of that text.
    globalThis.getSelection?.()?.removeAllRanges();
    const point = local(event);
    if (picking !== null && event.button === 0) {
      // The click answers the field that waits for an object, and leaves the map's selection alone.
      const top = stage.objectsAt(point)[0];
      if (top === undefined) {
        announce(t("objectInspector.pick.none"), true);
      } else {
        pick?.finish({ layerId: top.layerId, id: top.object.id });
      }
      return;
    }
    pointers.current.set(event.pointerId, point);
    capturePointer(event.currentTarget, event.pointerId);
    if (pointers.current.size === 2) {
      const [a, b] = [...pointers.current.values()];
      if (a !== undefined && b !== undefined) {
        pinch.current = { distance: Math.hypot(a.x - b.x, a.y - b.y), zoom: stage.camera?.zoom ?? 1 };
      }
      // A second finger turns a stroke into a pinch: the stroke ends where it was, and a comment's press draws nothing.
      if (drag.current?.edit === true && drag.current.last !== null) {
        session.release(drag.current.last, NO_MODIFIERS);
      }
      drag.current = null;
      comments?.pointerAbort();
      pinPress.current = null;
      return;
    }
    // A press of the left button on the map ends the look at a comment, whatever the tool: the map shows whole again
    // under the click. A click on a comment's pin opens it again when the button is let go.
    if (event.button === 0 && !space.current && tool !== "pan") {
      comments?.unfocus();
    }
    // With the comment tool, a click on a pin opens its comment instead of marking the cell under it.
    if (tool === "comment" && comments !== null && !space.current && event.button === 0 && pointers.current.size === 1) {
      const thread = comments.threadAt(point, false);
      if (thread !== null) {
        pinPress.current = { id: event.pointerId, thread };
        drag.current = null;
        return;
      }
    }
    // The comment tool takes the left button only; the right one still moves the map below.
    if (tool === "comment" && comments !== null && !space.current && comments.pointerDown(point, event)) {
      drag.current = null;
      return;
    }
    const cell = stage.cellAt(point);
    // Shift and a right drag take a block of the layer as the stamp; a right drag alone moves the map, with any tool.
    const capture = editTool && cell !== null && event.button === 2 && event.shiftKey && tool === "stamp";
    const pan = !capture && (event.button === 1 || event.button === 2 || space.current || tool === "pan");
    if (objectTool && !pan && event.button === 0) {
      const at = objectPointAt(point);
      if (at === null) {
        drag.current = null;
        return;
      }
      drag.current = { id: event.pointerId, x: point.x, y: point.y, moved: false, pan: false, edit: true, capture: null, last: cell, object: true };
      objectSession.press(at, objectModifiersOf(event));
      return;
    }
    if (capture) {
      drag.current = { id: event.pointerId, x: point.x, y: point.y, moved: false, pan: false, edit: false, capture: cell, last: cell };
      return;
    }
    if (editTool && !pan && event.button === 0) {
      if (cell === null) {
        drag.current = null;
        return;
      }
      if (editing.picking || (event.altKey && isEditTool(tool) && PAINT_TOOLS.has(tool))) {
        editing.pickAt(cell);
        drag.current = null;
        return;
      }
      if (isEditTool(tool) && PAINT_TOOLS.has(tool) && editing.adoptLayerAt(cell)) {
        drag.current = null;
        return;
      }
      drag.current = { id: event.pointerId, x: point.x, y: point.y, moved: false, pan: false, edit: true, capture: null, last: cell };
      session.press(cell, modifiersOf(event));
      return;
    }
    if (event.button === 0 || event.button === 1 || event.button === 2) {
      drag.current = { id: event.pointerId, x: point.x, y: point.y, moved: false, pan, edit: false, capture: null, last: null };
      if (event.button !== 0) {
        event.preventDefault();
      }
    }
  };

  const onPointerMove = (event: ReactPointerEvent<HTMLDivElement>): void => {
    const point = local(event);
    if (pointers.current.has(event.pointerId)) {
      pointers.current.set(event.pointerId, point);
    }
    const pinching = pinch.current;
    if (pinching !== null && pointers.current.size === 2) {
      const [a, b] = [...pointers.current.values()];
      const camera = stage.camera;
      if (a !== undefined && b !== undefined && camera !== null && pinching.distance > 0) {
        const distance = Math.hypot(a.x - b.x, a.y - b.y);
        stage.setCamera(zoomAbout(camera, (pinching.zoom * distance) / pinching.distance, { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }));
      }
      return;
    }
    if (comments !== null && tool === "comment" && comments.pointerMove(point, event.pointerId)) {
      return;
    }
    const pressed = drag.current;
    if (pressed !== null && pressed.id === event.pointerId && pressed.object === true) {
      const at = objectPointAt(point);
      if (at !== null && (pressed.moved || Math.hypot(point.x - pressed.x, point.y - pressed.y) >= DRAG_SLOP)) {
        pressed.moved = true;
        lastObjectPoint.current = at;
        objectSession.drag(at, objectModifiersOf(event));
        const cell = stage.cellAt(point);
        if (cell !== null && !sameCell(cell, pressed.last)) {
          pressed.last = cell;
          editing.publishCursor(cell);
        }
      }
      return;
    }
    if (pressed !== null && pressed.id === event.pointerId) {
      if (pressed.edit || pressed.capture !== null) {
        const cell = stage.cellAt(point);
        if (cell !== null && !sameCell(cell, pressed.last)) {
          pressed.last = cell;
          stage.setHover(cell);
          if (pressed.edit) {
            session.drag(cell);
          } else if (pressed.capture !== null) {
            const area = (Math.abs(cell.x - pressed.capture.x) + 1) * (Math.abs(cell.y - pressed.capture.y) + 1);
            stage.plate.setPreview({ cells: area > MAX_STAMP_CELLS ? [] : rectangleCells(pressed.capture, cell).map(({ x, y }) => [x, y, 0] as const), mode: "select", anchor: pressed.capture });
          }
          editing.publishCursor(cell);
        }
        return;
      }
      const dx = point.x - pressed.x;
      const dy = point.y - pressed.y;
      if (!pressed.moved && Math.hypot(dx, dy) >= DRAG_SLOP) {
        pressed.moved = true;
        pressed.pan = true;
      }
      if (pressed.moved && pressed.pan) {
        const camera = stage.camera;
        if (camera !== null) {
          stage.setCamera(panBy(camera, dx, dy));
        }
        pressed.x = point.x;
        pressed.y = point.y;
      }
      return;
    }
    if (stage.plate.flashing) {
      stage.plate.setFlash(null);
    }
    editing.setInput("pointer");
    if (hoverFrame.current === null) {
      hoverFrame.current = requestAnimationFrame(() => {
        hoverFrame.current = null;
        const cell = stage.cellAt(point);
        stage.setHover(cell);
        if (editTool) {
          session.hover(cell);
          editing.publishCursor(cell);
          return;
        }
        if (objectTool) {
          const at = objectPointAt(point);
          lastObjectPoint.current = at;
          if (at !== null) {
            objectSession.hover(at);
          }
          editing.publishCursor(cell);
          if (tool !== "objects") {
            stage.setHoveredObject(null);
            return;
          }
        }
        const top = stage.objectsAt(point)[0];
        const info = top === undefined ? undefined : content.objects(top.layerId).get(top.object.id);
        stage.setHoveredObject(info === undefined ? null : { object: info, label: objectWords(t, info) });
      });
    }
  };

  const onPointerUp = (event: ReactPointerEvent<HTMLDivElement>): void => {
    const point = local(event);
    pointers.current.delete(event.pointerId);
    if (pointers.current.size < 2) {
      pinch.current = null;
    }
    const pinned = pinPress.current;
    if (pinned !== null && pinned.id === event.pointerId) {
      pinPress.current = null;
      comments?.open(pinned.thread);
      return;
    }
    const drawn = comments === null ? null : comments.pointerUp(point, event.pointerId);
    if (drawn !== null) {
      announce(comments?.saidOf(drawn) ?? "", true);
      return;
    }
    const pressed = drag.current;
    drag.current = null;
    if (pressed !== null && pressed.id === event.pointerId && pressed.object === true) {
      const at = objectPointAt(point);
      if (at !== null) {
        objectSession.release(at, objectModifiersOf(event));
      }
      return;
    }
    if (pressed !== null && pressed.id === event.pointerId && pressed.capture !== null) {
      const end = stage.cellAt(point) ?? pressed.last ?? pressed.capture;
      captureStamp(pressed.capture, end);
      return;
    }
    if (pressed !== null && pressed.id === event.pointerId && pressed.edit) {
      const cell = stage.cellAt(point) ?? pressed.last;
      if (cell !== null) {
        session.release(cell, modifiersOf(event));
      }
      return;
    }
    if (pressed === null || pressed.id !== event.pointerId || pressed.moved || pressed.pan || event.button !== 0) {
      return;
    }
    const cell = stage.cellAt(point);
    const objects = stage.objectsAt(point);
    // A click on a comment's pin, or on the outline of its marks where no object is, opens the comment; the inside of
    // a mark stays the cell to inspect.
    const thread = tool === "inspect" && comments !== null ? comments.threadAt(point, objects.length === 0) : null;
    if (thread !== null) {
      comments?.open(thread);
      return;
    }
    if (cell === null) {
      select(null);
      return;
    }
    stage.setCursor(cell);
    const chosen = chooseAt(cell, objects);
    select(chosen);
    announceSelection(chosen);
  };

  /**
   * Takes a block of the active layer as the stamp.
   *
   * @param from - one corner
   * @param to - the other
   */
  const captureStamp = (from: Cell, to: Cell): void => {
    stage.plate.setPreview(null);
    if (activeLayer === null) {
      return;
    }
    if ((Math.abs(to.x - from.x) + 1) * (Math.abs(to.y - from.y) + 1) > MAX_STAMP_CELLS) {
      editing.announce(t("edit.area.stampTooLarge"));
      return;
    }
    const grid = content.cells(activeLayer);
    const block = CellSelection.of(rectangleCells(from, to)).copy((x, y) => grid.cell(x, y));
    if (block !== null) {
      // A block taken from a staggered map remembers the parity of its first row or column.
      const stagger = staggerOf({ orientation: head.orientation, ...(head.staggerAxis === null ? {} : { staggerAxis: head.staggerAxis }) });
      editing.setStamp(stagger === null ? block : { ...block, parity: (stagger.axis === "y" ? Math.min(from.y, to.y) : Math.min(from.x, to.x)) & 1 });
      editing.announce(t("edit.stamp.cells", { width: block.width, height: block.height }));
    }
  };

  // The wheel zooms about the pointer, a pinch on a touchpad too; a sideways swipe moves the map.
  useEffect(() => {
    const box = boxRef.current;
    if (box === null) {
      return undefined;
    }
    const onWheel = (event: WheelEvent): void => {
      event.preventDefault();
      const camera = stage.camera;
      if (camera === null) {
        return;
      }
      const rect = box.getBoundingClientRect();
      const at = pointIn(box, event.clientX, event.clientY);
      // Shift and the wheel move the map sideways, where the browser does not turn the wheel itself.
      const sideways = event.shiftKey && !event.ctrlKey && event.deltaX === 0 && event.deltaY !== 0;
      const step = wheelStep(sideways ? { deltaX: event.deltaY, deltaY: 0, deltaMode: event.deltaMode, ctrlKey: false } : event, rect.height);
      stage.setCamera(step.kind === "pan" ? panBy(camera, step.dx, step.dy) : zoomAbout(camera, wheelZoom(camera.zoom, step.delta), at));
    };
    box.addEventListener("wheel", onWheel, { passive: false });
    return () => box.removeEventListener("wheel", onWheel);
  }, [stage]);

  useEffect(() => () => {
    if (hoverFrame.current !== null) {
      cancelAnimationFrame(hoverFrame.current);
    }
  }, []);

  // The rail: the tools that only look, then for those who edit the painting tools and the selection tools.
  // Tools other modules contribute follow in a group of their own, for those who edit.
  const contributedTools = extensions?.tools;
  const groups = useMemo(() => {
    const look: MapTool[] = canComment ? ["inspect", "pan", "comment"] : ["inspect", "pan"];
    const contributed = editing.enabled && contributedTools !== undefined && contributedTools.length > 0 ? [{ label: t("extend.tools.group"), tools: contributedTools.map((entry) => entry.name) as MapTool[] }] : [];
    if (editing.enabled && editing.objectLayer) {
      return [
        { label: t("edit.rail.look"), tools: look },
        { label: t("objectEdit.rail"), tools: [...OBJECT_TOOLS] as MapTool[] },
        ...contributed,
      ];
    }
    return editing.enabled
      ? [
          { label: t("edit.rail.look"), tools: look },
          { label: t("edit.rail.paint"), tools: ["stamp", "eraser", "bucket", "shape", "line", "circle"] as MapTool[] },
          { label: t("edit.rail.select"), tools: ["select", "wand", "same"] as MapTool[] },
          ...contributed,
        ]
      : [{ label: t("edit.rail.look"), tools: look }];
  }, [editing.enabled, editing.objectLayer, contributedTools, t, canComment]);
  // A built-in tool's name and key, which its label and its tooltip both show.
  const toolName = (entry: Exclude<MapTool, ContributedTool>): string =>
    entry === "inspect" ? t("tools.inspect") : entry === "pan" ? t("tools.pan") : entry === "comment" ? t("comments.tool") : isBuiltInObjectTool(entry) ? t(`objectEdit.tools.${entry}`) : t(`edit.tools.${entry}`);
  const toolLetter = (entry: Exclude<MapTool, ContributedTool>): string | undefined => (entry === "comment" && commentLetterTaken ? undefined : TOOL_LETTERS[entry]);
  const toolLabel = (entry: MapTool): string => {
    if (isContributedTool(entry)) {
      const contributed = extensions?.tools.find((each) => each.name === entry);
      if (contributed === undefined) {
        return entry;
      }
      if (contributed.failed) {
        return t("extend.tools.failedLabel", { tool: contributed.title });
      }
      return contributed.letter === null ? contributed.title : `${contributed.title} (${contributed.letter})`;
    }
    const name = toolName(entry);
    const letter = toolLetter(entry);
    return letter === undefined ? name : `${name} (${letter})`;
  };
  const toolIcon = (entry: MapTool): ReactNode => {
    if (isContributedTool(entry)) {
      return <MapIcon name={extensions?.tools.find((each) => each.name === entry)?.icon ?? "map-pin"} />;
    }
    return TOOL_ICONS[entry];
  };

  return (
    <div className="flex min-h-0 min-w-0 flex-1">
      {/* The rail holds the tools that only look; the painting tools join it for those who may edit. */}
      <div
        ref={railRef}
        role="toolbar"
        aria-label={t("tools.label")}
        aria-orientation="vertical"
        data-editing={editing.enabled ? "" : undefined}
        className="relative flex w-10 shrink-0 flex-col items-center gap-1 overflow-y-auto border-e border-border/70 py-2"
      >
        {groups.map((group, index) => (
          <div key={group.label} role="group" aria-label={group.label} className="flex flex-col items-center gap-1">
            {index === 0 ? null : <span aria-hidden className="my-1 h-px w-5 shrink-0 bg-border" />}
            {group.tools.map((entry) => (
              <IconButton
                key={entry}
                label={toolLabel(entry)}
                icon={toolIcon(entry)}
                tooltip
                tooltipSide="right"
                {...(isContributedTool(entry) ? {} : { tooltipContent: <ToolTipContent tool={entry} name={toolName(entry)} letter={toolLetter(entry)} /> })}
                disabled={isContributedTool(entry) && extensions?.tools.find((each) => each.name === entry)?.failed === true}
                aria-pressed={tool === entry}
                className="aria-pressed:bg-glass-selected aria-pressed:text-foreground"
                onClick={(event) => {
                  setTool(entry);
                  // A pointer click hands the keys back to the map, as Tiled's toolbar does; a key press keeps them here.
                  if (event.detail > 0) {
                    boxRef.current?.focus({ preventScroll: true });
                  }
                }}
              />
            ))}
          </div>
        ))}
        {/* In a tab that only reads, the editing tools give way to the one step that brings them back. */}
        {writer === "here" || writer === "opening" ? null : (
          <div role="group" aria-label={t("tools.editHere")} className="flex flex-col items-center gap-1">
            <span aria-hidden className="my-1 h-px w-5 shrink-0 bg-border" />
            <IconButton
              label={writer === "takingOver" ? t("tools.takingOver") : t("tools.editHereHint")}
              icon={<PanelsTopLeft aria-hidden />}
              tooltip
              disabled={writer === "takingOver"}
              data-edit-here=""
              onClick={() => void editHere()}
            />
          </div>
        )}
      </div>
      <div className="flex min-h-0 min-w-0 flex-1 flex-col">
        <EditBar />
        <CommentBar
          active={tool === "comment"}
          onLeave={() => {
            const home: MapTool = editing.enabled && editing.objectLayer ? "objects" : "inspect";
            setTool(home);
            announce(home === "objects" ? t("objectEdit.tools.objects") : t("tools.inspect"), true);
            boxRef.current?.focus({ preventScroll: true });
          }}
        />
        <div className="relative min-h-0 min-w-0 flex-1 overflow-hidden bg-muted">
          <SuggestionBar />
          <div
            ref={boxRef}
            role="application"
            aria-roledescription={t("map.roleDescription")}
            aria-label={view.name}
            aria-describedby={keysId}
            data-veiled={comments?.veiled === true ? "" : undefined}
            tabIndex={0}
            onKeyDown={onKeyDown}
            onKeyUp={onKeyUp}
            onBlur={() => {
              space.current = false;
              if (keyStroke.current) {
                keyStroke.current = false;
                session.finish();
              }
            }}
            onContextMenu={(event) => {
              // The right button moves the map, so the browser's menu never opens over it.
              event.preventDefault();
            }}
            onPointerDown={onPointerDown}
            onPointerMove={onPointerMove}
            onPointerUp={onPointerUp}
            onPointerCancel={(event) => {
              // A cancelled touch (palm rejection, a system gesture) commits nothing: a stroke ends as far as it went.
              pointers.current.delete(event.pointerId);
              pinch.current = null;
              comments?.pointerCancel();
              if (drag.current?.object === true) {
                objectSession.cancel();
              } else if (drag.current?.edit === true) {
                session.abort();
              }
              drag.current = null;
              stage.plate.setPreview(null);
            }}
            onPointerLeave={() => {
              if (hoverFrame.current !== null) {
                cancelAnimationFrame(hoverFrame.current);
                hoverFrame.current = null;
              }
              stage.setHover(null);
              stage.setHoveredObject(null);
              if (editTool && drag.current === null) {
                session.hover(null);
                editing.publishCursor(null);
              }
            }}
            className="absolute inset-0 touch-none outline-none select-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
            style={{ cursor: picking !== null ? "pointer" : tool === "pan" ? "grab" : editTool || tool === "comment" || (objectTool && tool !== "objects") ? "crosshair" : "default" }}
            onDoubleClick={(event) => {
              if (!objectTool) {
                return;
              }
              // A double click ends a polygon or a line, or opens the points of the shape under it for editing.
              if (!objectSession.finish() && tool === "objects") {
                const at = objectPointAt(local(event));
                const single = editing.objects.selection.single();
                if (at !== null && single !== null && objectSession.handleAt(at) === null) {
                  editing.objects.setVertexMode(true);
                }
              }
            }}
          >
            <canvas ref={canvasRef} aria-hidden className="absolute inset-0 block size-full" />
            <canvas ref={plateRef} aria-hidden className="pointer-events-none absolute inset-0 block size-full" />
            <svg ref={marksRef} aria-hidden className="pointer-events-none absolute inset-0 size-full overflow-visible" />
          </div>
          {picking === null ? null : (
            <div className="pointer-events-none absolute inset-x-0 top-3 flex justify-center px-3">
              <p
                role="status"
                className="pointer-events-auto inline-flex max-w-full items-center gap-2 rounded-[12px] border border-border bg-card py-1 ps-3 pe-1 text-ui text-foreground shadow-[0_18px_40px_-24px_rgb(0_0_0/0.55)]"
              >
                <MousePointerClick aria-hidden className="size-4 shrink-0 text-accent-text" />
                <span className="min-w-0 truncate">{t("objectInspector.pick.waiting", { field: picking })}</span>
                <button
                  type="button"
                  onClick={() => pick?.cancel()}
                  className="inline-flex h-7 shrink-0 items-center rounded-[7px] px-2 text-caption text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {t("objectInspector.pick.cancel")}
                </button>
              </p>
            </div>
          )}
          <Minimap />
          <PointerNote box={boxRef} tool={tool} refused={editing.refused} />
          <FirstHint />
          <p id={keysId} className="sr-only">
            {/* Only the keys of the active layer's kind: the same letters choose other tools on object and tile layers. */}
            {editing.enabled ? `${t("map.keys")}${t("map.keysJoin")}${editing.objectLayer ? t("objectEdit.mapKeys") : t("edit.mapKeys")}` : t("map.keys")}
          </p>
          <div aria-live="polite" aria-atomic="true" className="sr-only">
            {announcement}
          </div>
          <div aria-live="polite" aria-atomic="true" className="sr-only" data-edit-announcement="">
            {editing.announcement}
          </div>
          <div aria-live="polite" aria-atomic="true" className="sr-only" data-comment-announcement="">
            {comments?.announcement}
          </div>
        </div>
      </div>
    </div>
  );
}
