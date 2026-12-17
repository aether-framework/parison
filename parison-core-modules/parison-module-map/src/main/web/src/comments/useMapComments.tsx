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
 * Comments on the map view: the threads of the map, drawn through the painter, the marks a person draws with the
 * comment tool, and "show as it was".
 *
 * @remarks
 * One hook keeps it all, so the canvas, the bar above it and the panel in the dock share one draft and one list. The
 * canvas hands the comment tool's input here; everything else in the view stays as it is, the right button included,
 * which moves the map with this tool as with every other.
 *
 * @packageDocumentation
 */

import { actorName, COMMENT_MAX_IMAGES, useComments, useLanguage, useViewState } from "@parison/module-sdk";
import type { CommentsView, CommentThread } from "@parison/module-sdk";
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";

import { messages } from "../messages.ts";
import type { MapT } from "../messages.ts";
import { walkLayers } from "../model/head.ts";
import type { LayerSettings } from "../model/scene.ts";
import type { Cell } from "../render/geometry.ts";
import { zoomPercent } from "../view/canvas/camera.ts";
import type { MapViewState } from "../view/context.ts";
import { CommentDraft } from "./draft.ts";
import type { DraftOutcome, DraftPoint } from "./draft.ts";
import { liveMarksOverlay, threadsOverlay } from "./overlay.ts";
import type { DrawnThread } from "./overlay.ts";
import { blockOutline } from "../view/canvas/overlays.ts";
import { cellBounds, nearPath, pinPoint, readRegion, regionHits, REGION, worldBounds } from "./region.ts";
import type { CommentRegion, RegionMark, RegionView } from "./region.ts";

/** How far a pointer moves before a press counts as a drag, in CSS pixels; the canvas uses the same. */
const DRAG_SLOP = 4;

/** The longest text a pin's words and the live region quote from a comment. */
const QUOTE = 120;

/** How near a click must come to a pin, in CSS pixels. */
const PIN_REACH = 14;

/** How near a click must come to a line of a mark, in CSS pixels. */
const LINE_REACH = 8;

/** What "show as it was" could not bring back, said at the thread. */
export interface RestoreNote {
  /** The thread it is about. */
  readonly thread: string;
  /** What could not be brought back, in words; empty when everything was. */
  readonly missing: readonly string[];
}

/** A thread the panel brings into view and moves the focus to. */
export interface Revealed {
  /** The thread. */
  readonly id: string;
  /** Tells one request apart from the next for the same thread. */
  readonly at: number;
}

/** What the person wants to post. */
export interface CommentPost {
  /** The text. */
  readonly body: string;
  /** Whether a picture of the view goes along. */
  readonly attachView: boolean;
  /** Images the person chose. */
  readonly files: readonly File[];
}

/** Comments on the map view, shared by the canvas, the bar and the panel. */
export interface MapComments {
  /** The threads of the map, and the actions on them. */
  readonly view: CommentsView<CommentRegion>;
  /** Whether the person may write. */
  readonly canComment: boolean;
  /** The marks being drawn. */
  readonly draft: CommentDraft;
  /** Whether the composer is open. */
  readonly composing: boolean;
  /**
   * Opens or closes the composer.
   *
   * @param open - whether it is open
   */
  readonly setComposing: (open: boolean) => void;
  /**
   * Tells whether the composer holds text. Leaving the comment tool keeps the marks of a comment with text, and drops
   * those of a comment nobody wrote yet: Escape cancels, and marks must never join the next comment unseen.
   *
   * @param written - whether the composer holds text other than spaces
   */
  readonly setWritten: (written: boolean) => void;
  /** The thread the person looks at, or `null`. */
  readonly focused: string | null;
  /**
   * Looks at a thread: draws it in cobalt.
   *
   * @param threadId - the thread, or `null`
   */
  readonly focus: (threadId: string | null) => void;
  /**
   * Whether the map is stepped back behind the thread looked at: a veil over the map, the thread drawn on top. It shows
   * while a thread with marks is looked at, and goes with Escape, another tool, a press on the map elsewhere, and the
   * comments panel closing.
   */
  readonly veiled: boolean;
  /**
   * Stops looking at a thread, so the map shows whole again.
   *
   * @returns whether a thread was looked at
   */
  readonly unfocus: () => boolean;
  /** Whether the threads show on the map. */
  readonly showOnMap: boolean;
  /**
   * Shows or hides the threads on the map.
   *
   * @param show - whether they show
   */
  readonly setShowOnMap: (show: boolean) => void;
  /** Whether resolved threads show on the map too. */
  readonly showResolved: boolean;
  /**
   * Shows or hides resolved threads on the map.
   *
   * @param show - whether they show
   */
  readonly setShowResolved: (show: boolean) => void;
  /**
   * Brings a thread's marks into view and looks at it.
   *
   * @param thread - the thread
   */
  readonly show: (thread: CommentThread<CommentRegion>) => void;
  /**
   * Brings back the camera, the layers and the variants a thread was written in, as far as the map still has them.
   *
   * @param thread - the thread
   */
  readonly showAsItWas: (thread: CommentThread<CommentRegion>) => void;
  /** What the last "show as it was" could not bring back, or `null`. */
  readonly restoreNote: RestoreNote | null;
  /** Brings back the view from before the last "show as it was", or `null` when there is none to go back to. */
  readonly back: (() => void) | null;
  /**
   * Opens a thread: looks at it, opens the dock on the comments, and has the panel bring it into view and focus it.
   *
   * @param threadId - the thread
   */
  readonly open: (threadId: string) => void;
  /** The thread the panel should bring into view and focus, or `null`. */
  readonly revealed: Revealed | null;
  /**
   * Finds the thread at a point of the canvas: its pin, or, when asked, the outline or stroke of a mark it draws. The
   * inside of a box, of cells or of an outlined area does not count, so a cell under a comment stays a cell to
   * inspect.
   *
   * @param point - where, in CSS pixels of the canvas
   * @param regions - whether the outlines and strokes of the marks count, not only the pins
   * @returns the thread's id, or `null`
   */
  readonly threadAt: (point: { readonly x: number; readonly y: number }, regions: boolean) => string | null;
  /**
   * Finds the thread whose marks cover a cell, for the keyboard, unless it is the thread looked at already: then the
   * cell is the cell, so a second Enter inspects it.
   *
   * @param cell - the cell
   * @returns the thread's id, or `null`
   */
  readonly threadAtCell: (cell: Cell) => string | null;
  /**
   * Says where a thread is: the layer it was written on, and its marks counted by kind.
   *
   * @param region - the thread's region
   * @returns the words, such as "Ground · 2 boxes"
   */
  readonly placeOf: (region: CommentRegion) => string;
  /**
   * Says what view a thread was written in: its variants and zoom.
   *
   * @param region - the thread's region
   * @returns the words, such as "Season winter · 200 %", or `null` without a stored view
   */
  readonly seenIn: (region: CommentRegion) => string | null;
  /**
   * Posts the draft with its marks, the layer and the view.
   *
   * @param post - the text and images
   * @returns the new thread
   */
  readonly post: (post: CommentPost) => Promise<CommentThread<CommentRegion>>;
  /**
   * Says what marks are, in words.
   *
   * @param marks - the marks
   * @returns the words, such as "9 by 24 cells from 0, 180, an arrow"
   */
  readonly describeMarks: (marks: readonly RegionMark[]) => string;
  /** What the live region says about others' comments. */
  readonly announcement: string;
  /**
   * Hands a press of the comment tool here.
   *
   * @param point - where, in CSS pixels of the canvas
   * @param event - the pointer
   * @returns whether it was the comment tool's
   */
  readonly pointerDown: (point: { readonly x: number; readonly y: number }, event: { readonly pointerId: number; readonly button: number; readonly shiftKey: boolean }) => boolean;
  /**
   * Hands a pointer move here.
   *
   * @param point - where
   * @param pointerId - the pointer
   * @returns whether a press of the comment tool follows it
   */
  readonly pointerMove: (point: { readonly x: number; readonly y: number }, pointerId: number) => boolean;
  /**
   * Hands a release here.
   *
   * @param point - where
   * @param pointerId - the pointer
   * @returns what it drew, or `null` when it was no press of the comment tool
   */
  readonly pointerUp: (point: { readonly x: number; readonly y: number }, pointerId: number) => DraftOutcome | null;
  /** Ends a press without drawing, as a cancelled touch does. */
  readonly pointerCancel: () => void;
  /** Ends a press that turned into a pinch: a drag in progress is dropped, the marks and a shape in progress stay. */
  readonly pointerAbort: () => void;
  /**
   * Does a step at a cell from the keyboard.
   *
   * @param cell - the keyboard cursor's cell
   * @param shift - whether Shift is held
   * @returns what it drew
   */
  readonly tapCell: (cell: Cell, shift: boolean) => DraftOutcome;
  /**
   * Says what a step drew, in the live region of the canvas.
   *
   * @param outcome - what it drew
   * @returns the words, empty for nothing
   */
  readonly saidOf: (outcome: DraftOutcome) => string;
}

/** The comments of the map view, for the canvas, the bar and the panel. */
export const MapCommentsContext = createContext<MapComments | null>(null);

/**
 * Returns the comments of the map view.
 *
 * @returns the comments, or `null` outside a map view
 */
export function useMapComments(): MapComments | null {
  return useContext(MapCommentsContext);
}

/**
 * Cuts a comment to a quote.
 *
 * @param text - the text
 * @returns the first line, at most {@link QUOTE} characters
 */
export function quote(text: string): string {
  const line = text.split(/\r\n|\r|\n/u)[0] ?? "";
  return line.length > QUOTE ? `${line.slice(0, QUOTE - 1)}…` : line;
}

/**
 * Says what marks are, in words.
 *
 * @param t - the translate function
 * @param marks - the marks
 * @returns the words
 */
export function describeMarks(t: MapT, marks: readonly RegionMark[]): string {
  if (marks.length > 2) {
    // Many marks read as counts by kind, in the order the kinds first appear: "4 boxes, 2 sketches".
    const counts = new Map<RegionMark["kind"], number>();
    for (const mark of marks) {
      counts.set(mark.kind, (counts.get(mark.kind) ?? 0) + 1);
    }
    return [...counts].map(([kind, count]) => t(`comments.describe.many.${kind}`, { count })).join(", ");
  }
  return marks
    .map((mark) => {
      switch (mark.kind) {
        case "rect":
          return mark.width === 1 && mark.height === 1 ? t("comments.describe.cell", { x: mark.x, y: mark.y }) : t("comments.describe.rect", { width: mark.width, height: mark.height, x: mark.x, y: mark.y });
        case "cells":
          return t("comments.describe.cells", { count: mark.cells.length });
        case "lasso":
          return t("comments.describe.lasso");
        case "arrow":
          return t("comments.describe.arrow");
        case "sketch":
          return t("comments.describe.sketch");
        case "pin":
          return t("comments.describe.pin");
      }
    })
    .join(", ");
}

/**
 * Counts marks by kind, in words, without places: "2 boxes, 1 arrow".
 *
 * @param t - the translate function
 * @param marks - the marks
 * @returns the words
 */
export function countMarks(t: MapT, marks: readonly RegionMark[]): string {
  const counts = new Map<RegionMark["kind"], number>();
  for (const mark of marks) {
    counts.set(mark.kind, (counts.get(mark.kind) ?? 0) + 1);
  }
  return [...counts].map(([kind, count]) => t(`comments.describe.many.${kind}`, { count })).join(", ");
}

/**
 * Lists the ids of the layers that a variant chooses, themselves or through a group above them.
 *
 * @param layers - the map's top layers
 * @returns the ids
 */
function variantBound(layers: MapViewState["head"]["layers"]): ReadonlySet<string> {
  const bound = new Set<string>();
  for (const { layer, parent } of walkLayers(layers)) {
    if (layer.variant !== null || (parent !== null && bound.has(parent))) {
      bound.add(layer.id);
    }
  }
  return bound;
}

/** What the comments of a map view are given besides the view's state. */
export interface MapCommentsOptions {
  /** Whether the comment tool is the active one. */
  readonly active: boolean;
  /**
   * Shows the map with these layer settings and variants for a while, without keeping them as the person's own view.
   *
   * @param settings - the layer settings
   * @param variants - the chosen variants
   */
  readonly showView: (settings: LayerSettings, variants: Readonly<Record<string, string>>) => void;
  /** Brings back the person's own view of the map: the one they keep, with what they changed since. */
  readonly showOwnView: () => void;
}

/**
 * Keeps the comments of a map view.
 *
 * @param state - the map view's state
 * @param options - the comment tool's state, and how a comment's view is shown and the person's own brought back
 * @returns the comments
 */
export function useMapCommentsHost(state: MapViewState, options: MapCommentsOptions): MapComments {
  const t = messages.useT();
  const language = useLanguage();
  const view = useComments<CommentRegion>(state.documentId, { anchor: REGION });
  const [draft] = useState(() => new CommentDraft());
  const [composing, setComposing] = useState(false);
  const [focused, focus] = useViewState<string | null>("commentFocus", null);
  const [showOnMap, setShowOnMap] = useViewState("commentsShown", true);
  const [showResolved, setShowResolved] = useViewState("commentsResolvedShown", false);
  // The press of the comment tool in progress; a drag starts only past the slop, so a click stays a tap.
  const press = useRef<{ readonly id: number; readonly x: number; readonly y: number; readonly start: DraftPoint; readonly shift: boolean; started: boolean } | null>(null);
  const { stage, geometry } = state;
  const [revealed, setRevealed] = useState<Revealed | null>(null);
  const [restoreNote, setRestoreNote] = useState<RestoreNote | null>(null);
  // Where the person looked before the first "show as it was", when the map had a camera then.
  const [before, setBefore] = useState<{ readonly at: { readonly x: number; readonly y: number; readonly zoom: number } | null } | null>(null);
  const [, setTab] = useViewState<string | null>("dockTab", null);
  const [, setDockOpen] = useViewState<boolean | null>("dockOpen", null);
  // Images already uploaded for a post that failed afterwards, so a retry does not upload them again.
  const uploaded = useRef(new WeakMap<Blob, string>());

  // The threads the overlay draws: their regions read, with words for the keyboard cursor.
  const drawn = useMemo<DrawnThread[]>(
    () =>
      view.threads.flatMap((thread) => {
        const region = thread.anchor === null ? null : readRegion(thread.anchor);
        if (region === null) {
          return [];
        }
        const first = thread.comments[0];
        const name = first !== undefined && first.author !== null ? actorName(first.author, language) : t("comments.thread.formerMember");
        return [{ id: thread.id, region, resolved: thread.resolved, description: t("comments.describe.thread", { name, text: quote(first?.body ?? "") }) }];
      }),
    [view.threads, t, language],
  );
  const shown = useMemo(() => drawn.filter((thread) => showOnMap && (!thread.resolved || showResolved)), [drawn, showOnMap, showResolved]);
  const focusedThread = useMemo(() => drawn.find((thread) => thread.id === focused) ?? null, [drawn, focused]);
  const veiled = focusedThread !== null;
  const unfocus = useCallback((): boolean => {
    if (focused === null) {
      return false;
    }
    focus(null);
    return true;
  }, [focus, focused]);
  // The baked threads do not depend on the thread looked at, so moving through the list re-bakes no tile; the live
  // drawing steps the rest back and draws that thread on top.
  useEffect(() => {
    if (shown.length === 0) {
      return undefined;
    }
    return stage.setOverlay(threadsOverlay(geometry, shown));
  }, [stage, geometry, shown]);
  useEffect(
    () =>
      stage.setOverlay(
        liveMarksOverlay(geometry, () => ({ marks: draft.marks, pending: draft.pending, color: draft.color, focused: focusedThread }), { draft: t("comments.describe.draft") }),
      ),
    [stage, geometry, draft, focusedThread, t],
  );
  // The live overlay reads the draft on every frame; a change asks for one. The view itself does not render for it:
  // the bar and the composer, which show the draft, listen on their own.
  useEffect(() => draft.subscribe(() => stage.request()), [draft, stage]);
  useEffect(() => {
    stage.request();
  }, [stage, focusedThread]);
  // Whether the composer holds text; read when the tool is left, so a keystroke renders nothing here.
  const written = useRef(false);
  const setWritten = useCallback((value: boolean) => {
    written.current = value;
  }, []);
  // Leaving the tool ends a gesture in progress. A comment with text keeps its marks for when the tool comes back; marks
  // without a word are cancelled with the tool, and an empty composer closes with them.
  useEffect(() => {
    if (!options.active) {
      draft.cancel();
      if (!written.current) {
        draft.clear();
        setComposing(false);
      }
    }
  }, [options.active, draft]);

  const at = useCallback(
    (point: { readonly x: number; readonly y: number }): DraftPoint | null => {
      const cell = stage.cellAt(point);
      const world = stage.layerPointAt(point, "");
      return cell === null || world === null ? null : { cell, world };
    },
    [stage],
  );
  const pointerDown = useCallback(
    (point: { readonly x: number; readonly y: number }, event: { readonly pointerId: number; readonly button: number; readonly shiftKey: boolean }): boolean => {
      if (!options.active || !view.canComment || event.button !== 0) {
        return false;
      }
      const start = at(point);
      if (start === null) {
        return false;
      }
      press.current = { id: event.pointerId, x: point.x, y: point.y, start, shift: event.shiftKey, started: false };
      return true;
    },
    [options.active, view.canComment, at],
  );
  const pointerMove = useCallback(
    (point: { readonly x: number; readonly y: number }, pointerId: number): boolean => {
      const here = at(point);
      const pressed = press.current;
      if (pressed === null || pressed.id !== pointerId) {
        if (options.active && here !== null) {
          draft.hover(here);
        }
        return false;
      }
      if (here === null) {
        return true;
      }
      if (!pressed.started && Math.hypot(point.x - pressed.x, point.y - pressed.y) >= DRAG_SLOP) {
        pressed.started = true;
        draft.press(pressed.start, pressed.shift);
      }
      if (pressed.started) {
        draft.drag(here);
      }
      return true;
    },
    [at, options.active, draft],
  );
  const pointerUp = useCallback(
    (point: { readonly x: number; readonly y: number }, pointerId: number): DraftOutcome | null => {
      const pressed = press.current;
      if (pressed === null || pressed.id !== pointerId) {
        return null;
      }
      press.current = null;
      const here = at(point) ?? pressed.start;
      return pressed.started ? draft.release(here) : draft.tap(pressed.start, pressed.shift);
    },
    [at, draft],
  );
  const pointerCancel = useCallback(() => {
    press.current = null;
    draft.cancel();
  }, [draft]);
  const pointerAbort = useCallback(() => {
    const pressed = press.current;
    press.current = null;
    if (pressed?.started === true) {
      draft.cancel();
    }
  }, [draft]);
  const tapCell = useCallback(
    (cell: Cell, shift: boolean): DraftOutcome => {
      const rect = geometry.cellRect(cell.x, cell.y);
      return draft.tap({ cell, world: { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 } }, shift);
    },
    [geometry, draft],
  );
  const saidOf = useCallback(
    (outcome: DraftOutcome): string => {
      if (outcome === "none") {
        return "";
      }
      const marks = draft.marks;
      return outcome === "added" || outcome === "extended" ? `${t(`comments.said.${outcome}`)} ${describeMarks(t, marks.slice(-1))}` : t(`comments.said.${outcome}`);
    },
    [draft, t],
  );

  const show = useCallback(
    (thread: CommentThread<CommentRegion>) => {
      focus(thread.id);
      const region = thread.anchor === null ? null : readRegion(thread.anchor);
      const box = region === null ? null : worldBounds(region.marks, geometry);
      if (box !== null) {
        stage.frame({ x: box.x, y: box.y, width: Math.max(box.width, 1), height: Math.max(box.height, 1) });
      }
    },
    [focus, geometry, stage],
  );
  const { settings } = state;
  const head = state.head;
  const showAsItWas = useCallback(
    (thread: CommentThread<CommentRegion>) => {
      focus(thread.id);
      const region = thread.anchor === null ? null : readRegion(thread.anchor);
      const was = region?.view;
      if (was === undefined) {
        show(thread);
        return;
      }
      const camera = stage.camera;
      const rect = stage.visibleRect();
      // Where the person looked is kept from the first "show as it was", until they go back; their layers and variants
      // stay kept as their own view, which the comment's view never replaces.
      setBefore(
        (current) =>
          current ?? { at: camera !== null && rect !== null ? { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2, zoom: camera.zoom } : null },
      );
      const missing: string[] = [];
      // Only values the map still declares come back; a value or a dimension it lost is said, not set.
      const chosen: Record<string, string> = {};
      for (const [id, value] of Object.entries(was.variants)) {
        const dimension = head.variants.find((each) => each.id === id);
        if (dimension !== undefined && dimension.values.includes(value)) {
          chosen[id] = value;
        } else {
          missing.push(t("comments.asItWas.variantGone", { dimension: dimension?.name ?? id, value }));
        }
      }
      const variants = { ...Object.fromEntries(state.variants), ...chosen };
      let next = settings;
      if (was.layers.length > 0) {
        const entries = walkLayers(head.layers);
        const known = new Set(entries.map((entry) => entry.layer.id));
        const visible = new Set(was.layers.filter((layer) => known.has(layer)));
        if (visible.size === 0) {
          // None of the layers it was seen with is left: hiding every layer would show an empty map.
          missing.push(t("comments.asItWas.layersGone"));
        } else {
          // Layers a variant chooses follow the variants, not a setting of the person's.
          const bound = variantBound(head.layers);
          const shown = new Map(settings.visible);
          for (const { layer } of entries) {
            if (bound.has(layer.id)) {
              continue;
            }
            const wanted = visible.has(layer.id);
            if (wanted === layer.visible) {
              shown.delete(layer.id);
            } else {
              shown.set(layer.id, wanted);
            }
          }
          next = { ...settings, visible: shown };
        }
      }
      options.showView(next, variants);
      setRestoreNote({ thread: thread.id, missing });
      stage.centerOn({ x: was.x, y: was.y }, was.zoom);
    },
    [focus, head, options, settings, show, stage, state.variants, t],
  );
  const back = useMemo(() => {
    if (before === null) {
      return null;
    }
    return (): void => {
      options.showOwnView();
      if (before.at !== null) {
        stage.centerOn({ x: before.at.x, y: before.at.y }, before.at.zoom);
      }
      setBefore(null);
      setRestoreNote(null);
    };
  }, [before, options, stage]);

  const open = useCallback(
    (threadId: string) => {
      focus(threadId);
      setTab("comments");
      setDockOpen(true);
      setRevealed({ id: threadId, at: Date.now() });
    },
    [focus, setTab, setDockOpen],
  );
  const outlineHits = useCallback(
    (region: CommentRegion, world: { readonly x: number; readonly y: number }, reach: number): boolean =>
      region.marks.some((mark) => {
        switch (mark.kind) {
          case "rect":
            return nearPath(blockOutline(geometry, mark.x, mark.y, mark.x + mark.width - 1, mark.y + mark.height - 1), world, reach, true);
          case "cells":
            return mark.cells.some(([x, y]) => nearPath(geometry.cellPolygon(x, y), world, reach, true));
          case "lasso":
            return nearPath(mark.points.map(([x, y]) => ({ x, y })), world, reach, true);
          default:
            return regionHits({ marks: [mark] }, null, world, reach);
        }
      }),
    [geometry],
  );
  const threadAt = useCallback(
    (point: { readonly x: number; readonly y: number }, regions: boolean): string | null => {
      const zoom = stage.camera?.zoom ?? 1;
      let best: { readonly id: string; readonly distance: number } | null = null;
      for (const thread of shown) {
        const pin = pinPoint(thread.region, geometry);
        const screen = pin === null ? null : stage.screenOfLayer(pin, "");
        if (screen !== null) {
          const distance = Math.hypot(screen.x - point.x, screen.y - point.y);
          if (distance <= PIN_REACH && (best === null || distance < best.distance)) {
            best = { id: thread.id, distance };
          }
        }
      }
      if (best !== null || !regions) {
        return best?.id ?? null;
      }
      const world = stage.layerPointAt(point, "");
      if (world === null) {
        return null;
      }
      // Of the outlines near the point, the smallest region's is meant, so a small mark inside a large one stays
      // reachable.
      let found: { readonly id: string; readonly area: number } | null = null;
      for (const thread of shown) {
        if (outlineHits(thread.region, world, LINE_REACH / zoom)) {
          const box = worldBounds(thread.region.marks, geometry);
          const area = box === null ? 0 : box.width * box.height;
          if (found === null || area < found.area) {
            found = { id: thread.id, area };
          }
        }
      }
      return found?.id ?? null;
    },
    [stage, shown, geometry, outlineHits],
  );
  const threadAtCell = useCallback(
    (cell: Cell): string | null => {
      const rect = geometry.cellRect(cell.x, cell.y);
      const world = { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 };
      const covers = (thread: DrawnThread): boolean => regionHits(thread.region, cell, world, Math.max(rect.width, rect.height) / 2);
      if (shown.some((thread) => thread.id === focused && covers(thread))) {
        return null;
      }
      let found: { readonly id: string; readonly area: number } | null = null;
      for (const thread of shown) {
        if (covers(thread)) {
          const box = worldBounds(thread.region.marks, geometry);
          const area = box === null ? 0 : box.width * box.height;
          if (found === null || area < found.area) {
            found = { id: thread.id, area };
          }
        }
      }
      return found?.id ?? null;
    },
    [shown, geometry, focused],
  );
  const layerNames = useMemo(() => new Map(walkLayers(head.layers).map((entry) => [entry.layer.id, entry.layer.name])), [head.layers]);
  const placeOf = useCallback(
    (region: CommentRegion): string => {
      const layer = region.layer === undefined ? undefined : layerNames.get(region.layer);
      const counted = countMarks(t, region.marks);
      return layer === undefined ? counted : t("comments.thread.place", { layer, marks: counted });
    },
    [layerNames, t],
  );
  const seenIn = useCallback(
    (region: CommentRegion): string | null => {
      const was = region.view;
      if (was === undefined) {
        return null;
      }
      const parts = Object.entries(was.variants).map(([id, value]) => `${head.variants.find((each) => each.id === id)?.name ?? id} ${value}`);
      parts.push(t("comments.thread.zoom", { percent: zoomPercent(was.zoom) }));
      return t("comments.thread.seenIn", { what: parts.join(" · ") });
    },
    [head.variants, t],
  );

  const currentView = useCallback((): RegionView | undefined => {
    const rect = stage.visibleRect();
    const camera = stage.camera;
    if (rect === null || camera === null) {
      return undefined;
    }
    return {
      x: Math.round((rect.x + rect.width / 2) * 10) / 10,
      y: Math.round((rect.y + rect.height / 2) * 10) / 10,
      zoom: Math.min(64, Math.max(1 / 64, camera.zoom)),
      variants: Object.fromEntries(state.variants),
      layers: [...state.shown],
    };
  }, [stage, state.variants, state.shown]);

  const { attach, create } = view;
  const post = useCallback(
    async (input: CommentPost): Promise<CommentThread<CommentRegion>> => {
      const marks = draft.marks;
      const picture = input.attachView && marks.length > 0;
      if (input.files.length + (picture ? 1 : 0) > COMMENT_MAX_IMAGES) {
        throw new Error(t("comments.composer.tooManyImages", { max: COMMENT_MAX_IMAGES }));
      }
      const images: { readonly asset: string }[] = [];
      const upload = async (file: Blob, name: string): Promise<string> => {
        const known = uploaded.current.get(file);
        if (known !== undefined) {
          return known;
        }
        const asset = (await attach(file, name)).asset;
        uploaded.current.set(file, asset);
        return asset;
      };
      if (picture) {
        const taken = await capture(stage);
        if (taken !== null) {
          images.push({ asset: await upload(taken, `${state.name} comment.png`) });
        }
      }
      for (const file of input.files) {
        images.push({ asset: await upload(file, file.name) });
      }
      const was = currentView();
      const bounds = cellBounds(marks, geometry);
      const region: CommentRegion | null =
        marks.length === 0
          ? null
          : {
              marks,
              ...(state.activeLayer === null ? {} : { layer: state.activeLayer }),
              ...(bounds === undefined ? {} : { bounds }),
              ...(was === undefined ? {} : { view: was }),
            };
      const thread = await create({ body: input.body, anchor: region, images });
      // Marks drawn while the post was on its way stay for the next comment.
      draft.discard(marks);
      setComposing(false);
      open(thread.id);
      return thread;
    },
    [draft, stage, attach, create, state.name, state.activeLayer, currentView, geometry, open, t],
  );

  // Others' new comments, replies and changes of state are said in the canvas's live region.
  const lastChange = view.lastChange;
  const announcement = useMemo(() => {
    if (lastChange === null) {
      return "";
    }
    const name = lastChange.by.displayName;
    if (lastChange.change === "created") {
      const thread = view.threads.find((each) => each.id === lastChange.thread);
      return t("comments.live.created", { name, text: quote(thread?.comments[0]?.body ?? "") });
    }
    return lastChange.change === "replied" || lastChange.change === "resolved" || lastChange.change === "reopened" ? t(`comments.live.${lastChange.change}`, { name }) : "";
  }, [lastChange, view.threads, t]);

  const describe = useCallback((marks: readonly RegionMark[]) => describeMarks(t, marks), [t]);

  return useMemo(
    () => ({
      view,
      canComment: view.canComment,
      draft,
      composing,
      setComposing,
      setWritten,
      focused,
      focus,
      veiled,
      unfocus,
      showOnMap,
      setShowOnMap,
      showResolved,
      setShowResolved,
      show,
      showAsItWas,
      restoreNote,
      back,
      open,
      revealed,
      threadAt,
      threadAtCell,
      placeOf,
      seenIn,
      post,
      describeMarks: describe,
      announcement,
      pointerDown,
      pointerMove,
      pointerUp,
      pointerCancel,
      pointerAbort,
      tapCell,
      saidOf,
    }),
    [
      view,
      draft,
      composing,
      setWritten,
      focused,
      focus,
      veiled,
      unfocus,
      showOnMap,
      setShowOnMap,
      showResolved,
      setShowResolved,
      show,
      showAsItWas,
      restoreNote,
      back,
      open,
      revealed,
      threadAt,
      threadAtCell,
      placeOf,
      seenIn,
      post,
      describe,
      announcement,
      pointerDown,
      pointerMove,
      pointerUp,
      pointerCancel,
      pointerAbort,
      tapCell,
      saidOf,
    ],
  );
}

/**
 * Takes a picture of the map as the view shows it now, marks included: once a frame drew everything, or after two
 * seconds as far as it is drawn, so a slow view still gets its picture.
 *
 * @param stage - the stage
 * @returns the PNG, or `null` when the canvas gives none
 */
function capture(stage: MapViewState["stage"]): Promise<Blob | null> {
  return new Promise((resolve) => {
    let done = false;
    const finish = (blob: Blob | null): void => {
      if (!done) {
        done = true;
        stop();
        clearTimeout(timer);
        resolve(blob);
      }
    };
    const take = (canvas: HTMLCanvasElement | null): void => {
      if (canvas === null || typeof canvas.toBlob !== "function") {
        finish(null);
        return;
      }
      canvas.toBlob((blob) => finish(blob), "image/png");
    };
    const stop = stage.subscribeComplete(take);
    const timer = setTimeout(() => take(stage.attachedCanvas), 2000);
    stage.request();
  });
}
