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
 * The map view (`core.map:map`): the map drawn by the renderer, with its layers, tilesets, places and an inspector
 * docked beside it, a status bar under it, and the view's own settings above it.
 *
 * @remarks
 * The document opens with its head alone. The view reads the chunks and object buckets of the visible layers for the
 * part of the map in view, through one grid or object set hook per layer, and the tileset documents the map uses; the
 * tileset images arrive through one `useAssetBitmaps` call. Nothing is ever read whole, so Starely's master map of
 * thirty megabytes opens with the few chunks of its first view.
 *
 * Showing, hiding and dimming layers, the active layer, the chosen variants, the chunk grid and the camera are the
 * person's own view, kept while the document is open; the layers, their opacity, the variants and the comment pins are
 * also kept per person and map, so a reload and another device open the map as it was left. Saved views are kept per
 * person. The tool rail holds the tools that only look, and is where the painting tools go.
 *
 * @packageDocumentation
 */

import { mayChange, useDocumentParts, useEditorContext, useEffectiveAccess, useLanguage, usePermissions, usePreference, useSuggestions, useTheme, useViewIntent, useViewState } from "@parison/module-sdk";
import type { DocumentParts } from "@parison/module-sdk";
import { Loading } from "@parison/ui";
import { useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { readHead, walkLayers } from "../model/head.ts";
import type { FileRef, MapHeadJson, TilesetJson } from "../model/head.ts";
import { atlasTilesetsOf, gridShapeOf, imageFilesOf, layerOpacity, NO_SETTINGS, renderMapOf } from "../model/scene.ts";
import type { LayerContent, LayerSettings } from "../model/scene.ts";
import { messages } from "../messages.ts";
import { MapGeometry } from "../render/orientation.ts";
import type { Camera } from "../render/geometry.ts";
import type { VariantSelection } from "../render/layers/tiles.ts";
import { useLayerLocks } from "../edit/locks.ts";
import { neighborOf, useLayerActions } from "../edit/layers.ts";
import { findLayer } from "../edit/layerOps.ts";
import { LatePaintingNotice } from "./layers/latePainting.tsx";
import { LayerHoldsContext, useLayerHolds } from "./layers/layerHolds.tsx";
import { EditingContext, useEditing } from "../edit/useEditing.ts";
import { MapExtensionsContext, useMapExtensionsHost } from "../extend/useMapExtensions.tsx";
import { MapCommentsContext, useMapCommentsHost } from "../comments/useMapComments.tsx";
import { useImages } from "./images.ts";
import { LayerContentStore } from "./content.ts";
import { MapViewContext, StageEnvironmentContext } from "./context.ts";
import { ConflictNotice } from "./inspector/objectConflicts.tsx";
import { MapWriterContext } from "./inspector/writer.ts";
import type { MapSelection, MapViewState } from "./context.ts";
import { shownLayers } from "./inspector/describe.ts";
import { useObjectKinds } from "./inspector/kinds.ts";
import { MapDock } from "./MapDock.tsx";
import { ObjectPick, ObjectPickContext } from "./canvas/objectPick.ts";
import { MapCanvas } from "./canvas/MapCanvas.tsx";
import { chunkGridOverlay, dataLayersOverlay, kindIconsOverlay } from "./canvas/overlays.ts";
import type { DataLayerDrawing, KindMark } from "./canvas/overlays.ts";
import { kindOfClass } from "./inspector/kinds.ts";
import { iconPaths } from "./layers/mapIcons.ts";
import { classIconOf } from "./inspector/classIcons.ts";
import { objectSpaceOf } from "../edit/objects/shapes.ts";
import { displayNameOf, humanize } from "../model/objects.ts";
import { localized } from "../model/schema.ts";
import { GridSource, ObjectSource, TilesetSource } from "./sources.tsx";
import { BROWSER_STAGE, MapStage } from "./canvas/stage.ts";
import { placementsOf, wholeLayers } from "./canvas/regions.ts";
import { cameraOf, useRememberedPlace } from "./places/rememberedPlace.ts";
import { StatusBar } from "./StatusBar.tsx";
import { ViewBar } from "./ViewBar.tsx";
import { applyRemembered, rememberedOf, UNTOUCHED_VIEW, useRememberedView } from "./places/rememberedView.ts";
import { hiddenSettings, layerKindsOf, NO_LAYER_KINDS } from "./layers/layerKinds.ts";
import type { LayerKinds } from "./layers/layerKinds.ts";
import type { SoloState } from "./places/rememberedView.ts";
import { preferences } from "../preferences.ts";
import { MODULE_ID } from "../documents.ts";
import { useGhostLayer } from "../suggestions/useGhostLayer.ts";
import { SuggestionReviewContext, useSuggestionReviewState } from "../suggestions/useSuggestionReview.ts";
import { proposesCell } from "../suggestions/review.ts";
import type { RememberedView } from "../preferences.ts";
import "../module.css";

/**
 * The map view: reads the head, then shows the map.
 *
 * @returns the view
 */
export function MapView(): ReactElement {
  const t = messages.useT();
  const parts = useDocumentParts<unknown, never>();
  const head = useMemo(() => (parts.head === undefined ? undefined : readHead(parts.head)), [parts.head]);
  if (head === undefined) {
    return (
      <div className="flex min-h-0 flex-1 flex-col" aria-label={t("map.loading")} aria-busy="true">
        <Loading pane />
      </div>
    );
  }
  if (head === null) {
    return (
      <div className="flex min-h-0 flex-1 flex-col items-start gap-2 px-6 py-8">
        <p className="max-w-[60ch] text-ui text-text-secondary">{t("map.notMap")}</p>
      </div>
    );
  }
  return <MapEditor head={head} parts={parts} />;
}

/** The width below which the view lays its panel out as a bottom sheet, in CSS pixels. */
const NARROW = 768;

/**
 * Returns whether the window is narrow, following its changes.
 *
 * @returns `true` below {@link NARROW} pixels
 */
function useNarrow(): boolean {
  const query = `(max-width: ${String(NARROW - 1)}px)`;
  const subscribe = useCallback(
    (listener: () => void) => {
      if (typeof window.matchMedia !== "function") {
        return () => undefined;
      }
      const list = window.matchMedia(query);
      list.addEventListener("change", listener);
      return () => list.removeEventListener("change", listener);
    },
    [query],
  );
  const read = useCallback(() => typeof window.matchMedia === "function" && window.matchMedia(query).matches, [query]);
  return useSyncExternalStore(subscribe, read, read);
}

/** The chunk grid's setting: off, or on with a block size. */
export interface ChunkGridSetting {
  /** Whether it shows. */
  readonly on: boolean;
  /** The block's columns and rows. */
  readonly size: number;
}

/**
 * The map with its panels, once the head is read.
 *
 * @param props - the head, and the document in parts it was read from
 * @returns the editor
 */
function MapEditor({ head, parts }: { readonly head: MapHeadJson; readonly parts: DocumentParts<unknown, never> }): ReactElement {
  const t = messages.useT();
  const { document } = useEditorContext();
  const theme = useTheme();
  const permissions = usePermissions();
  // Whether the person may change this map: their role must allow editing, and the project's rule for them in the
  // Map module must not narrow it to reading.
  const access = useEffectiveAccess();
  const mayChangeMap = mayChange(access, permissions.canEdit, MODULE_ID, null);
  const mayChangeLayer = useCallback((layerId: string) => {
    void layerId;
    return mayChangeMap;
  }, [mayChangeMap]);
  const narrow = useNarrow();
  // The slim face leads with places and folds layers of objects and data away: for those who may only look, by
  // default, and for anyone who chooses it.
  const [simpleChoice, setSimple] = useViewState<boolean | null>("simple", null);
  const simple = simpleChoice ?? !mayChangeMap;
  const env = useContext(StageEnvironmentContext) ?? BROWSER_STAGE;
  const [stage] = useState(() => new MapStage(env));
  const [content] = useState(() => new LayerContentStore());
  const [pick] = useState(() => new ObjectPick());
  useEffect(() => {
    stage.hold();
    return () => stage.release();
  }, [stage]);

  const [settings, setSettingsState] = useViewState<LayerSettings>("layers", NO_SETTINGS);
  const [activeLayer, setActiveLayer] = useViewState<string | null>("activeLayer", null);
  const [highlight, setHighlight] = useViewState("highlight", false);
  const [chosen, setChosen] = useViewState<Readonly<Record<string, string>>>("variants", {});
  const [selection, select] = useViewState<MapSelection | null>("selection", null);
  const [grid, setGrid] = useViewState<ChunkGridSetting>("chunkGrid", { on: false, size: head.chunkWidth > 0 ? head.chunkWidth : 32 });
  const [camera, setCamera] = useViewState<Camera | null>("camera", null);
  // A view that opens without a camera of its own opens fresh: where the person left the map comes back.
  const [fresh] = useState(() => camera === null);
  const [place] = usePreference(preferences.place);
  const [tilesets, setTilesets] = useState<ReadonlyMap<string, TilesetJson>>(new Map());

  const setSettings = useCallback((update: (current: LayerSettings) => LayerSettings) => setSettingsState(update), [setSettingsState]);
  const onTileset = useCallback((id: string, tileset: TilesetJson | null) => {
    setTilesets((current) => {
      if (tileset === null ? !current.has(id) : current.get(id) === tileset) {
        return current;
      }
      const next = new Map(current);
      if (tileset === null) {
        next.delete(id);
      } else {
        next.set(id, tileset);
      }
      return next;
    });
  }, []);

  // The variants: the chosen value per dimension, each dimension's base where none is chosen.
  const variants = useMemo<VariantSelection>(() => {
    const out = new Map<string, string>();
    for (const dimension of head.variants) {
      out.set(dimension.id, chosen[dimension.id] ?? dimension.base);
    }
    return out;
  }, [head.variants, chosen]);
  const bases = useMemo<VariantSelection>(() => new Map(head.variants.map((dimension) => [dimension.id, dimension.base])), [head.variants]);
  const shown = useMemo(() => shownLayers(head, settings, variants), [head, settings, variants]);
  const placements = useMemo(() => placementsOf(head), [head]);
  // The shown tile and data layers load whole within one budget for the map, the topmost first.
  const whole = useMemo(
    () =>
      wholeLayers(
        head,
        walkLayers(head.layers)
          .map((entry) => entry.layer)
          .filter((layer) => (layer.kind === "tiles" || layer.kind === "data") && shown.has(layer.id))
          .reverse()
          .map((layer) => ({ id: layer.id, subdivision: layer.kind === "data" ? (layer.spec?.subdivision ?? 1) : 1 })),
      ),
    [head, shown],
  );
  const layers = useMemo(() => walkLayers(head.layers).map((entry) => entry.layer), [head.layers]);

  // The images of every tileset, tile and image layer, read in one go; the renderer gets them in a layout effect.
  const files = useMemo(() => imageFilesOf(head, tilesets), [head, tilesets]);
  const images = useImages(files);
  const image = useCallback((ref: FileRef | null) => (ref === null ? null : images(ref)), [images]);
  // What the scene is built from: the loaded cells and objects, and this render's images.
  const scene = useMemo<LayerContent>(
    () => ({ cells: (layerId) => content.cells(layerId), objects: (layerId) => content.objects(layerId), image }),
    [content, image],
  );

  const version = useSyncExternalStore(content.subscribe, content.version, content.version);
  const renderMap = useMemo(() => {
    void version;
    return renderMapOf(head, scene, settings);
  }, [head, scene, settings, version]);
  const atlas = useMemo(() => atlasTilesetsOf(head, tilesets, scene), [head, tilesets, scene]);

  useLayoutEffect(() => {
    stage.setScene(renderMap, atlas, { reducedMotion: theme.reducedMotion });
  }, [stage, renderMap, atlas, theme.reducedMotion]);
  useLayoutEffect(() => {
    stage.setTilesets(atlas);
  }, [stage, atlas]);
  useEffect(() => {
    stage.setVariants(variants, bases);
  }, [stage, variants, bases]);
  useEffect(() => {
    stage.setHighlight(highlight ? activeLayer : null);
  }, [stage, highlight, activeLayer]);
  useEffect(() => {
    stage.setDark(theme.scheme === "dark");
  }, [stage, theme.scheme]);
  useEffect(() => {
    stage.startAt(camera ?? cameraOf(place) ?? "open");
    // The camera this view kept is only where it starts.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stage]);
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | null = null;
    const stop = stage.subscribeCamera((next) => {
      if (timer !== null) {
        clearTimeout(timer);
      }
      timer = setTimeout(() => setCamera(next), 300);
    });
    return () => {
      stop();
      if (timer !== null) {
        clearTimeout(timer);
      }
    };
  }, [stage, setCamera]);

  // The chunk grid and the data layers are drawn by the renderer's painter, baked with the map.
  const geometry = useMemo(() => new MapGeometry(gridShapeOf(head)), [head]);
  useEffect(() => {
    if (!grid.on || geometry === null) {
      return undefined;
    }
    return stage.setOverlay(chunkGridOverlay(geometry, { width: grid.size, height: grid.size }, { chunk: (x, y) => t("grid.chunk", { x, y }) }));
  }, [stage, geometry, grid, t]);
  const dataLayers = useMemo<DataLayerDrawing[]>(
    () =>
      layers
        .filter((layer) => layer.kind === "data" && layer.spec !== null && shown.has(layer.id))
        .map((layer) => ({
          id: layer.id,
          name: layer.name,
          grid: content.cells(layer.id),
          subdivision: layer.spec?.subdivision ?? 1,
          legend: layer.spec?.legend ?? [],
          opacity: layerOpacity(layer, settings),
        })),
    [layers, shown, content, settings],
  );
  useEffect(() => {
    if (dataLayers.length === 0 || geometry === null) {
      return undefined;
    }
    return stage.setOverlay(
      dataLayersOverlay(geometry, dataLayers, { cell: (layer, value) => t("data.cell", { layer, value }), unnamed: (value) => t("data.unnamed", { value }) }),
    );
  }, [stage, geometry, dataLayers, t]);

  // A link to an object, such as a location field's "Show on map", selects it and brings it into view once the view
  // has its size.
  const intent = useViewIntent();
  const appliedIntent = useRef<object | null>(null);
  useEffect(() => {
    const id = intent?.object;
    const layerId = intent?.layer;
    const x = Number(intent?.x);
    const y = Number(intent?.y);
    if (intent === null || appliedIntent.current === intent || typeof id !== "string" || typeof layerId !== "string" || !Number.isFinite(x) || !Number.isFinite(y)) {
      return undefined;
    }
    const apply = (): boolean => {
      if (stage.viewSize.width <= 0 || stage.camera === null) {
        return false;
      }
      appliedIntent.current = intent;
      const world = objectSpaceOf(geometry).toWorld({ x, y });
      const placement = placements.get(layerId);
      const at = { x: world.x + (placement?.offsetX ?? 0), y: world.y + (placement?.offsetY ?? 0) };
      select({ kind: "object", layerId, id, cell: geometry.cellAt(at) });
      stage.centerOn(at, Math.max(stage.camera.zoom, 1));
      return true;
    };
    if (apply()) {
      return undefined;
    }
    const stop = stage.subscribeCamera(() => {
      if (apply()) {
        stop();
      }
    });
    return stop;
  }, [intent, stage, geometry, placements, select]);

  // Point objects with a class show its icon instead of a plain circle: a contributed kind's own icon, else one read
  // from the class's name. The painter draws them like any overlay; the renderer leaves their circles out.
  const kinds = useObjectKinds();
  const language = useLanguage();
  const markedClass = useCallback((className: string | undefined): boolean => classIconOf(kinds, className) !== null, [kinds]);
  const kindMarks = useMemo<KindMark[]>(() => {
    void version;
    const space = objectSpaceOf(geometry);
    const marks: KindMark[] = [];
    for (const layer of layers) {
      if (layer.kind !== "objects" || !shown.has(layer.id)) {
        continue;
      }
      const placement = placements.get(layer.id);
      for (const object of content.objects(layer.id).values()) {
        const icon = object.shape === "point" && object.gid === 0 && object.visible ? classIconOf(kinds, object.type) : null;
        if (icon === null) {
          continue;
        }
        const kind = kindOfClass(kinds, object.type);
        const world = space.toWorld(object);
        const kindName = kind === undefined ? humanize(object.type ?? "") : (localized(kind.displayName, language) ?? kind.name);
        const name = displayNameOf(object);
        marks.push({
          at: { x: world.x + (placement?.offsetX ?? 0), y: world.y + (placement?.offsetY ?? 0) },
          paths: iconPaths(icon),
          description: name === null ? kindName : `${kindName}: ${name}`,
        });
      }
    }
    return marks;
  }, [kinds, geometry, layers, shown, placements, content, language, version]);
  useEffect(() => {
    if (kindMarks.length === 0) {
      return undefined;
    }
    return stage.setOverlay(kindIconsOverlay(kindMarks));
  }, [stage, kindMarks]);

  // The layers themselves are managed here as in Tiled, written into the map's head for everyone; the lock decides
  // whether a layer can be painted.
  // What a layer action did, said to screen readers; emptied first, so the same words are said again.
  const [layerWords, setLayerWords] = useState("");
  const announce = useCallback((words: string) => {
    setLayerWords("");
    queueMicrotask(() => setLayerWords(words));
  }, []);
  const holdsRef = useRef<{ readonly removedHere: (ids: readonly string[]) => void; readonly restoredHere: (ids: readonly string[]) => void } | null>(null);
  const layerActions = useLayerActions(parts, document.id, {
    canEdit: mayChangeMap && !simple,
    activeLayer,
    setActiveLayer,
    announce,
    onRemoved: (ids) => holdsRef.current?.removedHere(ids),
    onRestored: (ids) => holdsRef.current?.restoredHere(ids),
  });
  const holds = useLayerHolds({ head: parts.head, actions: layerActions, content, documentId: document.id });
  useEffect(() => {
    holdsRef.current = holds;
  }, [holds]);
  // The active layer someone else deleted gives way to its neighbor, as the person's own deletion does.
  const lastHead = useRef(parts.head);
  useEffect(() => {
    const before = lastHead.current;
    lastHead.current = parts.head;
    if (activeLayer !== null && findLayer(parts.head, activeLayer) === null && findLayer(before, activeLayer) !== null) {
      let next = neighborOf(before, activeLayer);
      while (next !== null && findLayer(parts.head, next) === null) {
        next = findLayer(before, next)?.place.parent ?? null;
      }
      setActiveLayer(next);
    }
  }, [parts.head, activeLayer, setActiveLayer]);
  const [inspectedLayer, inspectLayer] = useViewState<string | null>("inspectedLayer", null);
  // What agents proposed for the map, drawn see-through over each layer while the person shows suggestions.
  const [suggestionsShown, setSuggestionsShown] = useViewState("suggestionsShown", true);
  const suggestionsView = useSuggestions(document.id);
  const suggested = useMemo(() => [...suggestionsView.open, ...suggestionsView.stale], [suggestionsView.open, suggestionsView.stale]);
  const ghosts = useGhostLayer({
    stage,
    documentId: document.id,
    head,
    geometry,
    content,
    tilesets: atlas,
    suggestions: suggested,
    shown: suggestionsShown,
    t,
    language,
  });
  const { lockLayer, pending: lockPending } = useLayerLocks(parts, head, layerActions);
  const state = useMemo<MapViewState>(
    () => ({
      documentId: document.id,
      name: document.name,
      head,
      geometry,
      tilesets,
      content,
      image,
      stage,
      settings,
      setSettings,
      shown,
      variants,
      activeLayer,
      setActiveLayer,
      selection,
      select,
      lockLayer,
      lockPending,
      layerActions,
      inspectedLayer,
      inspectLayer,
      kinds,
      mayChangeLayer,
      ghosts,
    }),
    [document.id, document.name, head, geometry, tilesets, content, image, stage, settings, setSettings, shown, variants, activeLayer, setActiveLayer, selection, select, lockLayer, lockPending, layerActions, inspectedLayer, inspectLayer, kinds, mayChangeLayer, ghosts],
  );
  // A second tab of the person only reads until the person edits there; then the tools come back.
  const { writer, editHere } = parts;
  const mapWriter = useMemo(() => ({ writer, editHere }), [writer, editHere]);
  const editing = useEditing(state, mayChangeMap && !simple && writer === "here");
  useRememberedPlace({ stage, head, shown, editing, activeLayer, setActiveLayer, fresh });
  const extensions = useMapExtensionsHost(state, editing);
  // The layers, variants, comment pins and solo the person left the map with come back after a reload and on another
  // device. A comment's view is laid on for a while and never kept; what the person changes on top of it is.
  const [stored, store] = usePreference(preferences.view);
  const [commentsShown, setCommentsShown] = useViewState("commentsShown", true);
  const [solo, setSolo] = useViewState<SoloState | null>("solo", null);
  const [hiddenMarkers, setHiddenMarkers] = useViewState<readonly string[] | null>("hiddenMarkers", null);
  const remembered = useMemo(
    () => rememberedOf(head, settings, chosen, commentsShown, solo, hiddenMarkers, suggestionsShown),
    [head, settings, chosen, commentsShown, solo, hiddenMarkers, suggestionsShown],
  );
  const resolveView = useCallback(
    (view: RememberedView) => {
      const laid = applyRemembered(head, view);
      return rememberedOf(head, laid.settings, laid.variants, view.comments, laid.solo, laid.markers, view.suggestions);
    },
    [head],
  );
  const setView = useCallback(
    (view: RememberedView) => {
      const laid = applyRemembered(head, view);
      setSettingsState(laid.settings);
      setChosen(laid.variants);
      setCommentsShown(view.comments);
      setSuggestionsShown(view.suggestions);
      setSolo(laid.solo);
      setHiddenMarkers(laid.markers);
    },
    [head, setSettingsState, setChosen, setCommentsShown, setSuggestionsShown, setSolo, setHiddenMarkers],
  );

  // Which object layers are markers and which draw the map with tile objects, from the objects as they load; a layer
  // not yet seen is neither, so "Hide markers" never hides it. While markers are hidden, a layer first seen to be one
  // while it shows is hidden as well.
  const [layerKinds, setLayerKinds] = useViewState<LayerKinds>("layerKinds", NO_LAYER_KINDS);
  useEffect(() => {
    void version;
    const next = layerKindsOf(layerKinds, layers, (layerId) => content.objects(layerId).values());
    if (next === layerKinds) {
      return;
    }
    setLayerKinds(next);
    const late = hiddenMarkers === null ? [] : next.markers.filter((id) => !layerKinds.markers.includes(id) && shown.has(id) && !hiddenMarkers.includes(id));
    if (hiddenMarkers !== null && late.length > 0) {
      setSettingsState((now) => hiddenSettings(now, layers, late));
      setHiddenMarkers([...hiddenMarkers, ...late]);
    }
  }, [version, layerKinds, layers, content, setLayerKinds, hiddenMarkers, shown, setSettingsState, setHiddenMarkers]);
  const layRef = useRef<((view: RememberedView) => void) | null>(null);
  const storedRef = useRef<RememberedView | null>(stored);
  const commentOptions = useMemo(
    () => ({
      active: editing.tool === "comment",
      showView: (seen: LayerSettings, variants: Readonly<Record<string, string>>) =>
        layRef.current?.(rememberedOf(head, seen, variants, commentsShown, null, null, suggestionsShown)),
      showOwnView: () => layRef.current?.(storedRef.current ?? UNTOUCHED_VIEW),
    }),
    [editing.tool, head, commentsShown, suggestionsShown],
  );
  const comments = useMapCommentsHost(state, commentOptions);
  // The review of what agents proposed: the item looked at is brought into view and marked; N steps on.
  const review = useSuggestionReviewState({
    view: suggestionsView,
    ghosts,
    documentId: document.id,
    head,
    geometry,
    content,
    stage,
    placements,
    shown,
    ghostsShown: suggestionsShown,
    t,
    language,
  });
  // A cell or an object picked on the map that an agent proposed something for opens that proposal for review.
  const reviewFocus = review.focus;
  const reviewItems = review.items;
  const lastPick = useRef<MapSelection | null>(null);
  useEffect(() => {
    if (selection === lastPick.current) {
      return;
    }
    lastPick.current = selection;
    if (selection === null || selection.source === "list" || !suggestionsShown) {
      return;
    }
    const found = selection.kind === "object"
      ? reviewItems.find((item) => item.kind === "object" && item.layerId === selection.layerId && item.ghost.objectId === selection.id)
      : reviewItems.find((item) => item.kind === "cells" && shown.has(item.layerId) && proposesCell(item, selection.cell));
    if (found !== undefined) {
      reviewFocus(found.key);
    }
  }, [selection, reviewItems, reviewFocus, shown, suggestionsShown]);
  const control = useRememberedView({ stored, store, current: remembered, resolve: resolveView, set: setView, holding: comments.back !== null });
  useEffect(() => {
    layRef.current = control.lay;
    storedRef.current = stored;
  }, [control.lay, stored]);

  return (
    <MapViewContext value={state}>
      <LayerHoldsContext value={holds}>
      <MapWriterContext value={mapWriter}>
      <ObjectPickContext value={pick}>
      <EditingContext value={editing}>
      <MapExtensionsContext value={extensions}>
      <MapCommentsContext value={comments}>
      <SuggestionReviewContext value={review}>
      {extensions.sources}
      {[...new Set(head.tilesets.flatMap((use) => (use.document === null || use.embedded !== null ? [] : [use.document])))].map((id) => (
        <TilesetSource key={id} documentId={id} onTileset={onTileset} />
      ))}
      {layers.map((layer) => {
        const placement = placements.get(layer.id) ?? { offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };
        if (layer.kind === "tiles" || layer.kind === "data") {
          // Cells stay loaded while their layer is hidden, so showing it again reads nothing twice.
          return (
            <GridSource
              key={layer.id}
              stage={stage}
              content={content}
              layerId={layer.id}
              placement={placement}
              part={layer.kind}
              subdivision={layer.kind === "data" ? (layer.spec?.subdivision ?? 1) : 1}
              whole={whole.has(layer.id)}
              active={shown.has(layer.id)}
              onShow={editing.showNotice}
              onRefused={editing.onRefused}
            />
          );
        }
        if (!shown.has(layer.id)) {
          return null;
        }
        if (layer.kind === "objects") {
          return <ObjectSource key={layer.id} stage={stage} content={content} layerId={layer.id} placement={placement} onRefused={editing.onRefused} marked={markedClass} />;
        }
        return null;
      })}
      {/* The editor's keys reach the map from everywhere inside this region (see MapCanvas). Positioned, so the hidden
          line that says what happened to a layer stays inside the editor. */}
      <div data-map-editor="" className="relative flex min-h-0 flex-1 flex-col">
        <ViewBar
          variants={head.variants}
          chosen={variants}
          onChoose={(dimension, value) => setChosen((current) => ({ ...current, [dimension]: value }))}
          grid={grid}
          defaultGridSize={head.chunkWidth > 0 ? head.chunkWidth : 0}
          onGrid={setGrid}
          onApplyVariants={(next) => setChosen(next)}
          simple={simple}
          onSimple={setSimple}
        />
        <div className="relative flex min-h-0 flex-1">
          <MapCanvas onToggleGrid={() => setGrid((current) => ({ ...current, on: !current.on }))} />
          <MapDock highlight={highlight} onHighlight={setHighlight} slim={simple} narrow={narrow} />
          <ConflictNotice />
          <LatePaintingNotice />
        </div>
        <StatusBar />
        <p role="status" className="sr-only" data-layer-words="">
          {layerWords}
        </p>
      </div>
      </SuggestionReviewContext>
      </MapCommentsContext>
      </MapExtensionsContext>
      </EditingContext>
      </ObjectPickContext>
      </MapWriterContext>
      </LayerHoldsContext>
    </MapViewContext>
  );
}
