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
 * The object editing state of a map view: the object session with its host, the selected objects, the snap mode, the
 * preview and the marks on the map, and the others' selections.
 *
 * @remarks
 * Every edit goes through the SDK's live object operations as one labeled undo step (`useObjectEdits`), so moving a
 * selection, a paste or deleting several objects is one step the shell's undo takes back with its words. The
 * selection is a small, typed value ({@link ObjectSelection}: object ids per layer) that other parts of the view, such
 * as an inspector, read and write through {@link ObjectEditingState.selection} and {@link ObjectEditingState.select}.
 *
 * @packageDocumentation
 */

import { stableId, useLanguage, useObjectEdits, useViewState } from "@parison/module-sdk";
import type { LiveJson } from "@parison/module-sdk";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { walkLayers } from "../../model/head.ts";
import { localized } from "../../model/schema.ts";
import { tileOf } from "../../model/tiles.ts";
import type { WorldPoint } from "../../render/geometry.ts";
import { layerName } from "../../view/inspector/describe.ts";
import type { MapViewState } from "../../view/context.ts";
import { objectMarks } from "../../view/canvas/objectMarks.ts";
import type { PeerSelection } from "../../view/canvas/objectMarks.ts";
import { objectOutline } from "../../view/canvas/stage.ts";
import { lockOf } from "../headEdits.ts";
import { objectClipboard } from "./clipboard.ts";
import type { ReorderMove } from "./order.ts";
import { ObjectSelection } from "./selection.ts";
import type { ObjectRef } from "./selection.ts";
import { isObjectTool, ObjectSession } from "./session.ts";
import type { ObjectEdit, ObjectPreview, ObjectSessionHost, ObjectWord } from "./session.ts";
import { objectSpaceOf } from "./shapes.ts";
import type { ObjectPoint, ObjectSpace, SnapMode, TileAlignment } from "./shapes.ts";

/** How close to a handle the pointer must come, in CSS pixels. */
const HANDLE_REACH = 7;

/** How far above an object its turn handle sits, in CSS pixels. */
const TURN_HANDLE_GAP = 22;

/** The most object ids of one person's selection the others are told of. */
const SHARED_SELECTION = 32;

/** What a person on the map tells the others of their object selection, in the presence field `selection`. */
export interface ObjectPresence {
  /** The selection. */
  readonly selection?: {
    /** The selected objects by layer, at most {@link SHARED_SELECTION} in all. */
    readonly objects?: Readonly<Record<string, readonly string[]>>;
  };
}

/** Someone else on the map, as far as their object selection goes. */
export interface ObjectPeer {
  /** Their connection. */
  readonly connection: string;
  /** Who they are. */
  readonly person: { readonly username: string; readonly displayName: string };
  /** What they tell, or `null`. */
  readonly state: ObjectPresence | null;
}

/** The object editing state, shared by the canvas, the rail, the bar, the status bar and later an inspector. */
export interface ObjectEditingState {
  /** The session of gestures. */
  readonly session: ObjectSession;
  /** The selected objects, by layer. */
  readonly selection: ObjectSelection;
  /**
   * Replaces the selection; the view's inspector follows a single selected object.
   *
   * @param next - the selection
   * @param quiet - whether to say nothing of it
   */
  readonly select: (next: ObjectSelection, quiet?: boolean) => void;
  /** The snap mode. */
  readonly snap: SnapMode;
  /**
   * Chooses the snap mode.
   *
   * @param mode - cells, half cells or pixels
   */
  readonly setSnap: (mode: SnapMode) => void;
  /** Whether the vertices of the selected polygon or polyline are edited. */
  readonly vertexMode: boolean;
  /**
   * Switches the editing of vertices.
   *
   * @param on - whether to edit them
   */
  readonly setVertexMode: (on: boolean) => void;
  /** The preview of the gesture under way, or `null`. */
  readonly preview: ObjectPreview | null;
  /** The layer new objects go to, or why none can be. */
  readonly target: { readonly name: string; readonly problem: string | null } | null;
  /** Whether something was copied in this page. */
  readonly canPaste: boolean;
  /** The map's object space, or `null` before the map is shown. */
  readonly space: ObjectSpace | null;
  /** The id of the object kind the insert tools place objects as, or `null` for plain objects. */
  readonly kind: string | null;
  /**
   * Chooses the object kind the insert tools place objects as.
   *
   * @param kind - the kind's id, or `null` for plain objects
   */
  readonly setKind: (kind: string | null) => void;
  /**
   * Says why the server refused an object edit.
   *
   * @param layerId - the layer
   * @param reason - the server's reason
   * @returns the sentence, or `null` for a reason the painting refusals tell
   */
  readonly refusalOf: (layerId: string, reason: string) => string | null;
  /**
   * Moves the selection in the drawing order.
   *
   * @param move - raise, lower, to the top or to the bottom
   */
  readonly reorder: (move: ReorderMove) => void;
  /**
   * Turns a point of a layer's map pixels into object space; the canvas uses it for the pointer.
   *
   * @param world - the point in map pixels
   * @returns the point in object space, or `null` before the map is shown
   */
  readonly toObject: (world: WorldPoint) => ObjectPoint | null;
}

/** What {@link useObjectEditing} takes from the editing state around it. */
export interface ObjectEditingInputs {
  /** The view's shared state. */
  readonly view: MapViewState;
  /** Whether the person edits here. */
  readonly enabled: boolean;
  /** The current tool's name. */
  readonly tool: string;
  /** The stamp's tile, with flip bits, when the stamp is one tile; else `null`. */
  readonly stampTile: number | null;
  /**
   * Says something in the live region and the status bar.
   *
   * @param text - the words
   */
  readonly announce: (text: string) => void;
  /**
   * Says why something was refused.
   *
   * @param text - the words
   */
  readonly refuse: (text: string) => void;
  /** The others on the map, with what they tell. */
  readonly others: readonly ObjectPeer[];
  /**
   * Tells the others of the person's selection.
   *
   * @param objects - the selected ids by layer, or `undefined` for none
   */
  readonly share: (objects: Readonly<Record<string, readonly string[]>> | undefined) => void;
}

/**
 * Returns why the objects of a layer cannot be changed.
 *
 * @param view - the view's state
 * @param t - the strings
 * @param layerId - the layer
 * @returns the sentence, or `null` when they can
 */
export function objectLayerProblem(view: Pick<MapViewState, "head" | "shown" | "mayChangeLayer">, t: MapT, layerId: string | null): string | null {
  if (layerId === null) {
    return t("objectEdit.layer.none");
  }
  const found = lockOf(view.head, layerId);
  if (found === null) {
    return t("objectEdit.layer.none");
  }
  const name = layerName(t, found.layer);
  if (found.layer.kind !== "objects") {
    return t("objectEdit.layer.notObjects", { layer: name });
  }
  if (!view.shown.has(layerId)) {
    return t("objectEdit.layer.hidden", { layer: name });
  }
  if (found.lockedBy !== null) {
    return found.lockedBy === found.layer
      ? t("objectEdit.layer.locked", { layer: name })
      : t("objectEdit.layer.groupLocked", { layer: name, group: layerName(t, found.lockedBy) });
  }
  if (!view.mayChangeLayer(layerId)) {
    return t("access.readOnlyLayer", { layer: name });
  }
  return null;
}

/**
 * Makes the object editing state of a map view.
 *
 * @param inputs - the view, whether the person edits, the tool, the stamp's tile, how to speak, and the others
 * @returns the state
 */
export function useObjectEditing(inputs: ObjectEditingInputs): ObjectEditingState {
  const t = messages.useT();
  const { view, enabled, tool, stampTile, announce, refuse, others, share } = inputs;
  const { head, content, stage, geometry, shown, activeLayer, tilesets, mayChangeLayer } = view;
  const [snap, setSnapState] = useViewState<SnapMode>("objectSnap", "cell");
  const [kind, setKind] = useViewState<string | null>("objectKind", null);
  const language = useLanguage();
  const [selection, setSelection] = useState<ObjectSelection>(ObjectSelection.EMPTY);
  const [preview, setPreview] = useState<ObjectPreview | null>(null);
  const [vertexMode, setVertexModeState] = useState(false);
  const [canPaste, setCanPaste] = useState(objectClipboard() !== null);
  const edit = useObjectEdits();
  const space = useMemo(() => objectSpaceOf(geometry), [geometry]);
  const alignment: TileAlignment = geometry.defaultObjectAlignment() === "bottom" ? "bottom" : "bottomleft";

  // The session reads the latest of everything through this ref, so it is made once.
  const latest = useRef({ head, content, stage, shown, activeLayer, tilesets, space, alignment, snap, selection, stampTile, t, view, edit, announce, refuse, kind, language, mayChangeLayer });
  // Set while the object selection itself takes the view's single selection away (more than one object is selected),
  // so the view following it is not read as the person leaving the objects.
  const clearingView = useRef(false);
  useEffect(() => {
    latest.current = { head, content, stage, shown, activeLayer, tilesets, space, alignment, snap, selection, stampTile, t, view, edit, announce, refuse, kind, language, mayChangeLayer };
  });

  const select = useCallback(
    (next: ObjectSelection, quiet = false) => {
      const now = latest.current;
      if (next.equals(now.selection)) {
        return;
      }
      latest.current = { ...now, selection: next };
      setSelection(next);
      const single = next.single();
      if (single !== null) {
        const object = now.content.objects(single.layerId).get(single.id);
        const anchor = object === undefined ? null : now.space.toWorld(object);
        // An object just created is not loaded yet: the cell under the pointer, or the cursor, is where it went.
        const status = now.stage.status();
        const cell = anchor === null ? (status.hover ?? status.cursor ?? { x: 0, y: 0 }) : now.view.geometry.cellAt(anchor);
        now.view.select({ kind: "object", layerId: single.layerId, id: single.id, cell });
      } else if (now.view.selection?.kind === "object") {
        clearingView.current = true;
        now.view.select(null);
      }
      if (!quiet) {
        now.announce(next.size === 0 ? now.t("objectEdit.selectedNone") : now.t("objectEdit.selected", { count: next.size }));
      }
    },
    [],
  );

  // The view's single selection (the inspector, the places list, a click with the look tools) is the object selection
  // when it names an object, so both stay one. When it turns to a cell or to nothing (Escape, the inspector's x, a
  // click where no object is), the objects it marked on the map go with it: nothing stays outlined that the person
  // no longer has selected.
  const viewSelection = view.selection;
  useEffect(() => {
    if (viewSelection?.kind === "object") {
      if (!latest.current.selection.has(viewSelection.layerId, viewSelection.id)) {
        const next = ObjectSelection.of([{ layerId: viewSelection.layerId, id: viewSelection.id }]);
        latest.current = { ...latest.current, selection: next };
        setSelection(next);
      }
      return;
    }
    if (clearingView.current) {
      clearingView.current = false;
      return;
    }
    if (latest.current.selection.size > 0) {
      latest.current = { ...latest.current, selection: ObjectSelection.EMPTY };
      setSelection(ObjectSelection.EMPTY);
    }
  }, [viewSelection]);

  const [session] = useState(
    // eslint-disable-next-line react-hooks/refs
    () => new ObjectSession(makeHost(latest, select, setPreview, setCanPaste)),
  );

  useEffect(() => {
    if (isObjectTool(tool)) {
      session.setTool(tool);
    } else {
      session.cancel();
    }
  }, [session, tool]);

  // Objects that left the map (deleted by someone, unloaded) leave the selection.
  const version = content.version();
  useEffect(() => {
    const now = latest.current;
    const kept = now.selection.filter((ref) => content.objects(ref.layerId).has(ref.id));
    if (kept !== now.selection) {
      latest.current = { ...now, selection: kept };
      setSelection(kept);
    }
    // The view's selection follows a single object that moved, so the keyboard cursor stays with it.
    const single = kept.single();
    const shown = now.view.selection;
    const object = single === null ? undefined : content.objects(single.layerId).get(single.id);
    if (single !== null && object !== undefined && shown?.kind === "object" && shown.id === single.id) {
      const cell = now.view.geometry.cellAt(now.space.toWorld(object));
      if (shown.cell === null || cell.x !== shown.cell.x || cell.y !== shown.cell.y) {
        now.view.select({ ...shown, cell });
      }
    }
  }, [content, version]);

  // The others learn of the person's selection, at most a bounded number of ids.
  useEffect(() => {
    if (!enabled || selection.size === 0) {
      share(undefined);
      return;
    }
    const shared: Record<string, string[]> = {};
    let count = 0;
    for (const ref of selection.refs()) {
      if (count >= SHARED_SELECTION) {
        break;
      }
      (shared[ref.layerId] ??= []).push(ref.id);
      count++;
    }
    share(shared);
  }, [selection, enabled, share]);

  const peers = useMemo<PeerSelection[]>(
    () =>
      others.flatMap((peer) => {
        const objects = peer.state?.selection?.objects;
        if (objects === undefined || typeof objects !== "object") {
          return [];
        }
        const refs: ObjectRef[] = [];
        for (const [layerId, ids] of Object.entries(objects)) {
          if (Array.isArray(ids)) {
            for (const id of ids.slice(0, SHARED_SELECTION)) {
              if (typeof id === "string") {
                refs.push({ layerId, id });
              }
            }
          }
        }
        const name = peer.person.displayName === "" ? peer.person.username : peer.person.displayName;
        return refs.length === 0 ? [] : [{ key: peer.connection, label: t("objectEdit.peer", { name, count: refs.length }), refs }];
      }),
    [others, t],
  );

  // The marks: the selection with its handles, the preview, and the others' selections, drawn with the map's marks.
  useEffect(() => {
    const editingObjects = enabled && isObjectTool(tool);
    stage.setObjectMarks((project) =>
      objectMarks({
        project,
        space,
        alignment,
        geometry,
        objects: (layerId, id) => content.objects(layerId).get(id),
        selection: enabled ? selection : ObjectSelection.EMPTY,
        handles: editingObjects ? session.handles() : null,
        chosenVertex: session.chosenVertex,
        preview: editingObjects ? preview : null,
        previewLayer: activeLayer,
        peers,
      }),
    );
  }, [stage, space, alignment, geometry, content, selection, session, preview, peers, enabled, tool, activeLayer, version, vertexMode]);
  useEffect(() => () => stage.setObjectMarks(null), [stage]);

  const setSnap = useCallback(
    (mode: SnapMode) => {
      setSnapState(mode);
      announce(t(`objectEdit.bar.${mode}`));
    },
    [setSnapState, announce, t],
  );

  const setVertexMode = useCallback(
    (on: boolean) => {
      setVertexModeState(session.setVertexMode(on));
    },
    [session],
  );
  // Vertex editing ends with the selection it belonged to: the session knows whether its polygon is still selected.
  const editingVertices = vertexMode && session.vertexMode;

  const reorder = useCallback((move: ReorderMove) => session.reorder(move), [session]);

  const refusalOf = useCallback(
    (layerId: string, reason: string): string | null => {
      const layer = walkLayers(latest.current.head.layers).find((entry) => entry.layer.id === layerId)?.layer;
      if (layer?.kind !== "objects") {
        return null;
      }
      const name = layerName(latest.current.t, layer);
      switch (reason) {
        case "in-use":
          return latest.current.t("objectEdit.refused.inUse");
        case "locked":
          return latest.current.t("objectEdit.refused.locked", { layer: name });
        case "gone":
          return latest.current.t("objectEdit.refused.gone");
        case "exists":
          return latest.current.t("objectEdit.refused.exists");
        default:
          return null;
      }
    },
    [],
  );

  const problem = enabled ? objectLayerProblem({ head, shown, mayChangeLayer }, t, activeLayer) : null;
  const activeEntry = activeLayer === null ? undefined : walkLayers(head.layers).find((entry) => entry.layer.id === activeLayer)?.layer;
  const targetName = activeEntry === undefined ? null : layerName(t, activeEntry);
  const target = useMemo(() => (targetName === null ? null : { name: targetName, problem }), [targetName, problem]);
  const toObject = useCallback((world: WorldPoint) => space.toObject(world), [space]);

  return useMemo<ObjectEditingState>(
    () => ({ session, selection, select, snap, setSnap, vertexMode: editingVertices, setVertexMode, preview, target, canPaste, space, refusalOf, reorder, toObject, kind, setKind }),
    [session, selection, select, snap, setSnap, editingVertices, setVertexMode, preview, target, canPaste, space, refusalOf, reorder, toObject, kind, setKind],
  );
}

/** The latest state the host reads. */
interface Latest {
  readonly head: MapViewState["head"];
  readonly content: MapViewState["content"];
  readonly stage: MapViewState["stage"];
  readonly shown: ReadonlySet<string>;
  readonly activeLayer: string | null;
  readonly tilesets: MapViewState["tilesets"];
  readonly space: ObjectSpace;
  readonly alignment: TileAlignment;
  readonly snap: SnapMode;
  readonly selection: ObjectSelection;
  readonly stampTile: number | null;
  readonly t: MapT;
  readonly view: MapViewState;
  readonly edit: ReturnType<typeof useObjectEdits>;
  readonly announce: (text: string) => void;
  readonly refuse: (text: string) => void;
  readonly kind: string | null;
  readonly language: string;
  /** Whether the person may change a layer. */
  readonly mayChangeLayer: (layerId: string) => boolean;
}

/**
 * Makes the session's host over the view's latest state.
 *
 * @param latest - the latest state
 * @param select - replaces the selection, quietly when asked
 * @param setPreview - shows the preview
 * @param setCanPaste - notes that something was copied
 * @returns the host
 */
function makeHost(
  latest: { readonly current: Latest },
  select: (next: ObjectSelection, quiet?: boolean) => void,
  setPreview: (preview: ObjectPreview | null) => void,
  setCanPaste: (can: boolean) => void,
): ObjectSessionHost {
  /**
   * Returns the layer whose offset places object points on the screen: the active one.
   *
   * @returns the layer's id, empty without an active layer
   */
  const layer = (): string => latest.current.activeLayer ?? "";
  const screen = (point: ObjectPoint): { x: number; y: number } | null => {
    const now = latest.current;
    return now.stage.screenOfLayer(now.space.toWorld(point), layer());
  };
  const editable = (layerId: string): boolean => objectLayerProblem(latest.current, latest.current.t, layerId) === null;
  return {
    space: () => latest.current.space,
    target: () => {
      const now = latest.current;
      const problem = objectLayerProblem(now, now.t, now.activeLayer);
      if (problem !== null || now.activeLayer === null) {
        return { refusal: problem ?? now.t("objectEdit.layer.none") };
      }
      const found = lockOf(now.head, now.activeLayer);
      return { layerId: now.activeLayer, name: found === null ? now.activeLayer : layerName(now.t, found.layer) };
    },
    lockedWhy: (layerId) => objectLayerProblem(latest.current, latest.current.t, layerId),
    objects: (layerId) => latest.current.content.objects(layerId),
    stored: (layerId, id) => (latest.current.content.stored(layerId, id) as Readonly<Record<string, LiveJson>> | undefined) ?? null,
    hits: (point) => {
      const at = screen(point);
      if (at === null) {
        return [];
      }
      return latest.current.stage
        .objectsAt(at)
        .filter((hit) => editable(hit.layerId))
        .map((hit) => ({ layerId: hit.layerId, id: hit.object.id }));
    },
    within: (a, b) => {
      const now = latest.current;
      const sa = now.stage.screenOfLayer(a, layer());
      const sb = now.stage.screenOfLayer(b, layer());
      if (sa === null || sb === null) {
        return [];
      }
      const x0 = Math.min(sa.x, sb.x);
      const x1 = Math.max(sa.x, sb.x);
      const y0 = Math.min(sa.y, sb.y);
      const y1 = Math.max(sa.y, sb.y);
      const found: ObjectRef[] = [];
      for (const entry of walkLayers(now.head.layers)) {
        const layerId = entry.layer.id;
        if (entry.layer.kind !== "objects" || !editable(layerId)) {
          continue;
        }
        for (const object of now.content.objects(layerId).values()) {
          if (!object.visible) {
            continue;
          }
          const corners = objectOutline(now.view.geometry, object).map((point) => now.stage.screenOfLayer(point, layerId) ?? { x: Infinity, y: Infinity });
          const xs = corners.map((point) => point.x);
          const ys = corners.map((point) => point.y);
          if (Math.min(...xs) <= x1 && Math.max(...xs) >= x0 && Math.min(...ys) <= y1 && Math.max(...ys) >= y0) {
            found.push({ layerId, id: object.id });
          }
        }
      }
      return found;
    },
    near: (a, b) => {
      const sa = screen(a);
      const sb = screen(b);
      return sa !== null && sb !== null && Math.hypot(sa.x - sb.x, sa.y - sb.y) <= HANDLE_REACH;
    },
    turnHandle: (top, middle) => {
      const now = latest.current;
      const st = screen(top);
      const sm = screen(middle);
      if (st === null || sm === null) {
        return top;
      }
      const dx = st.x - sm.x;
      const dy = st.y - sm.y;
      const length = Math.hypot(dx, dy);
      const ux = length === 0 ? 0 : dx / length;
      const uy = length === 0 ? -1 : dy / length;
      const handle = { x: st.x + ux * TURN_HANDLE_GAP, y: st.y + uy * TURN_HANDLE_GAP };
      const world = now.stage.layerPointAt(handle, layer());
      return world === null ? top : now.space.toObject(world);
    },
    selection: () => latest.current.selection,
    select,
    snap: () => latest.current.snap,
    alignment: () => latest.current.alignment,
    tile: () => {
      const now = latest.current;
      const value = now.stampTile;
      if (value === null || value === 0) {
        return null;
      }
      const tile = tileOf(now.head, now.tilesets, value);
      const image = tile?.tile?.image ?? null;
      const width = image !== null && image.width > 0 ? image.width : (tile?.tileset?.tileWidth ?? now.view.geometry.cellWidth);
      const height = image !== null && image.height > 0 ? image.height : (tile?.tileset?.tileHeight ?? now.view.geometry.cellHeight);
      return { gid: value, width, height };
    },
    text: () => latest.current.t("objectEdit.text"),
    kind: (shape) => {
      const now = latest.current;
      const chosen = now.kind === null ? undefined : now.view.kinds.find((candidate) => candidate.id === now.kind);
      if (chosen === undefined || shape === "tile" || !(chosen.shapes as readonly string[]).includes(shape)) {
        return null;
      }
      return { fields: { type: chosen.tmxType }, name: localized(chosen.displayName, now.language) ?? chosen.name };
    },
    newId: () => stableId(),
    mapId: () => latest.current.view.documentId,
    tileSource: (gid) => {
      const now = latest.current;
      const tile = tileOf(now.head, now.tilesets, gid);
      if (tile === null || tile.use.document === null) {
        return null;
      }
      return { tileset: tile.use.document, local: tile.localId, name: tile.tilesetName };
    },
    gidFor: (tileset, local) => {
      const use = latest.current.head.tilesets.find((entry) => entry.document === tileset);
      return use === undefined ? null : use.firstGid + local;
    },
    edit: (edits: readonly ObjectEdit[], label: string, tag?: string) => {
      latest.current.edit(
        edits.map((entry) => ({ part: "objects", layer: entry.layerId, id: entry.id, action: entry.action, ...(entry.value === undefined ? {} : { value: entry.value }) })),
        label,
        tag,
      );
    },
    preview: setPreview,
    words: (key: ObjectWord, values) => translate(latest.current.t, `objectEdit.${key}`, values),
    shapeName: (shape) => latest.current.t(`objectEdit.shapes.${shape}`),
    say: (text) => {
      latest.current.announce(text);
      setCanPaste(objectClipboard() !== null);
    },
    refuse: (text) => latest.current.refuse(text),
  };
}

/**
 * Translates a key put together at run time from the words the session names, which the strings' types cannot follow
 * through the template; every {@link ObjectWord} has its strings under `objectEdit.` in every language.
 *
 * @param t - the strings
 * @param key - the full key
 * @param values - the values to fill in
 * @returns the words
 */
function translate(t: MapT, key: string, values?: Readonly<Record<string, string | number>>): string {
  return (t as unknown as (key: string, values?: Readonly<Record<string, string | number>>) => string)(key, values);
}
