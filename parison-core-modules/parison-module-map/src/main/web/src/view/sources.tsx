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
 * The components that load a map's layers for the part of the map in view, one per layer, and the tileset documents
 * the map uses, one per tileset.
 *
 * @remarks
 * Each renders nothing. A layer's source re-renders only when the region it should hold loaded changes, which happens
 * when the view crosses a chunk border, not on every frame of a pan: the region is computed from the camera in a
 * store subscription and compared as text.
 *
 * @packageDocumentation
 */

import { useGrid, useModuleDocument, useObjectSet } from "@parison/module-sdk";
import type { GridRegion, LiveRefusal, PaintedOverNotice } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useMemo, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { TILESET } from "../documents.ts";
import { readTileset } from "../model/head.ts";
import type { TilesetJson } from "../model/head.ts";
import { mapObjectsOf } from "../model/objects.ts";
import { markPoints } from "./inspector/classIcons.ts";
import { regionKey } from "./canvas/regions.ts";
import type { LayerPlacement } from "../render/geometry.ts";
import type { LayerContentStore } from "./content.ts";
import type { MapStage } from "./canvas/stage.ts";

/**
 * Returns the region a layer keeps loaded, re-rendering only when it changes.
 *
 * @param stage - the stage
 * @param placement - the layer's offset and parallax
 * @param kind - cells or objects
 * @param subdivision - the cells per tile of a data layer
 * @param whole - whether the layer's cells load whole
 * @param active - whether the layer shows; a hidden one asks for nothing more and keeps what it loaded
 * @returns the region, or `null` before the view has a camera or while the layer is hidden
 */
function useRegion(stage: MapStage, placement: LayerPlacement, kind: "cells" | "objects", subdivision: number, whole: boolean, active: boolean): GridRegion | null {
  const subscribe = useCallback((listener: () => void) => stage.subscribeCamera(listener), [stage]);
  const read = useCallback(() => (active ? regionKey(stage, placement, kind, subdivision, whole) : ""), [stage, placement, kind, subdivision, whole, active]);
  const key = useSyncExternalStore(subscribe, read, read);
  return useMemo(() => {
    if (key === "") {
      return null;
    }
    const [x = 0, y = 0, width = 0, height = 0] = key.split(",").map(Number);
    return { x, y, width, height };
  }, [key]);
}

/** What every layer source takes. */
interface SourceProps {
  /** The stage. */
  readonly stage: MapStage;
  /** Where the content goes. */
  readonly content: LayerContentStore;
  /** The layer. */
  readonly layerId: string;
  /** The layer's offset and parallax, its groups' included. */
  readonly placement: LayerPlacement;
}

/**
 * Loads the cells of a tile layer, or of a data layer at its subdivision, for the region in view or whole.
 *
 * @remarks
 * It stays mounted while its layer is hidden: it then asks for nothing more, and the chunks it loaded stay, so showing
 * the layer again reads nothing it already had.
 *
 * @param props - the stage, the content store, the layer, its placement, its grid kind and subdivision, whether it
 *   loads whole, whether its layer shows, and what happens on a notice's "Show" and on a refused edit, told whether
 *   its cells are kept for the person to decide
 * @returns nothing
 */
export function GridSource(
  props: SourceProps & {
    readonly part: "tiles" | "data";
    readonly subdivision: number;
    readonly whole: boolean;
    readonly active: boolean;
    readonly onShow?: (notice: PaintedOverNotice) => void;
    readonly onRefused?: (layerId: string, reason: string, kept: boolean) => void;
  },
): ReactElement | null {
  const { stage, content, layerId, placement, part, subdivision, whole, active, onShow, onRefused } = props;
  const region = useRegion(stage, placement, "cells", subdivision, whole, active);
  const grid = useGrid({
    part,
    layer: layerId,
    viewport: region,
    ...(onShow === undefined ? {} : { onShow }),
    ...(onRefused === undefined ? {} : { onRefused: (reason: string, refused: LiveRefusal) => onRefused(layerId, reason, refused.kept) }),
  });
  useLayoutEffect(() => {
    content.serveGrid(layerId, grid, grid.status === "loading");
  }, [content, layerId, grid]);
  useEffect(() => () => content.serveGrid(layerId, null, false), [content, layerId]);
  return null;
}

/**
 * Loads the objects of an object layer for the region in view.
 *
 * @remarks
 * A point object whose class `marked` accepts is handed on marked, so the renderer leaves its plain mark out and the
 * view's icon of the class stands for it.
 *
 * @param props - the stage, the content store, the layer and its placement, what happens on a refused edit, and which
 *   classes the view marks with an icon
 * @returns nothing
 */
export function ObjectSource(
  props: SourceProps & {
    readonly onRefused?: (layerId: string, reason: string) => void;
    readonly marked?: (className: string | undefined) => boolean;
  },
): ReactElement | null {
  const { stage, content, layerId, placement, onRefused, marked } = props;
  const region = useRegion(stage, placement, "objects", 1, false, true);
  const set = useObjectSet({
    part: "objects",
    layer: layerId,
    viewport: region,
    ...(onRefused === undefined ? {} : { onRefused: (reason: string) => onRefused(layerId, reason) }),
  });
  const objects = useMemo(() => markPoints(mapObjectsOf(set.objects), marked), [set.objects, marked]);
  useLayoutEffect(() => {
    content.serveObjects(layerId, objects, set.status === "loading", set.objects);
  }, [content, layerId, objects, set.status, set.objects]);
  useEffect(() => () => content.serveObjects(layerId, null, false), [content, layerId]);
  return null;
}

/**
 * Reads a tileset document the map uses and reports its content.
 *
 * @param props - the document and where to report it, with whether it is still read; without a tileset, a document that
 *   is not read any more is missing or unreadable
 * @returns nothing
 */
export function TilesetSource(props: { readonly documentId: string; readonly onTileset: (id: string, tileset: TilesetJson | null, loading: boolean) => void }): ReactElement | null {
  const { documentId, onTileset } = props;
  const state = useModuleDocument(TILESET, documentId);
  const content = state.status === "ready" ? state.document.content : undefined;
  const tileset = useMemo(() => (content === undefined ? null : readTileset(content)), [content]);
  const loading = state.status === "loading";
  useEffect(() => {
    onTileset(documentId, tileset, loading);
  }, [documentId, tileset, loading, onTileset]);
  return null;
}

