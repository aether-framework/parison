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
 * Hands the shown revision of a map to an embedded stage: its layers, tilesets, images and variants.
 *
 * @packageDocumentation
 */

import { useTheme } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useMemo, useState } from "react";

import type { FileRef, MapHeadJson, TilesetJson } from "../../model/head.ts";
import { atlasTilesetsOf, fileKey, gridShapeOf, imageFilesOf, renderMapOf } from "../../model/scene.ts";
import type { LayerContent } from "../../model/scene.ts";
import type { RenderMap } from "../../render/layers/layers.ts";
import { MapGeometry } from "../../render/orientation.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import { useImageLookup } from "../../view/images.ts";
import type { StageLook } from "./state.ts";
import type { StageParts } from "./useStageParts.ts";

/** What a stage draws of its map. */
export interface StageScene {
  /** The map as it is drawn. */
  readonly renderMap: RenderMap;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The tileset documents the map uses, to be kept loaded. */
  readonly tilesetIds: readonly string[];
  /**
   * Takes a loaded tileset document.
   *
   * @param id - the document
   * @param tileset - the tileset, or `null` while there is none
   * @param loading - whether it is still read
   */
  readonly onTileset: (id: string, tileset: TilesetJson | null, loading: boolean) => void;
  /** Whether every tileset and image that will come is there. */
  readonly ready: boolean;
}

/**
 * Names the tileset documents a map uses.
 *
 * @param head - the map's head
 * @returns their ids
 */
function tilesetDocuments(head: MapHeadJson): string[] {
  return head.tilesets.flatMap((use) => (use.document === null || use.embedded !== null ? [] : [use.document]));
}

/**
 * Draws the shown revision of a map on a stage. What the revision being read needs beside it, its tilesets and images,
 * is loaded ahead, so it is there when that revision is shown.
 *
 * @param stage - the stage
 * @param parts - what was read of the map
 * @param look - the layers and variants to show
 * @returns the scene
 */
export function useStageScene(stage: MapStage, parts: StageParts, look: StageLook): StageScene {
  const theme = useTheme();
  const { content, contentVersion } = parts;
  const head = parts.shown.head;
  const incoming = parts.incoming.head;
  const [tilesets, setTilesets] = useState<ReadonlyMap<string, TilesetJson>>(new Map());
  const [answered, setAnswered] = useState<ReadonlySet<string>>(new Set());
  const onTileset = useCallback((id: string, tileset: TilesetJson | null, loading: boolean) => {
    setAnswered((current) => {
      if (current.has(id) !== loading) {
        return current;
      }
      const next = new Set(current);
      if (loading) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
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
  const tilesetIds = useMemo(() => [...new Set([...tilesetDocuments(head), ...tilesetDocuments(incoming)])], [head, incoming]);
  const files = useMemo(() => {
    const shown = imageFilesOf(head, tilesets);
    return head === incoming ? shown : [...new Map([...shown, ...imageFilesOf(incoming, tilesets)].map((ref) => [fileKey(ref), ref])).values()];
  }, [head, incoming, tilesets]);
  const { image: images, loading } = useImageLookup(files);
  const image = useCallback((ref: FileRef | null) => (ref === null ? null : images(ref)), [images]);
  const scene = useMemo<LayerContent>(() => ({ cells: (layerId) => content.cells(layerId), objects: (layerId) => content.objects(layerId), image }), [content, image]);
  const { settings, chosen } = look;
  const renderMap = useMemo(() => {
    void contentVersion;
    return renderMapOf(head, scene, settings);
  }, [head, scene, settings, contentVersion]);
  const atlas = useMemo(() => atlasTilesetsOf(head, tilesets, scene), [head, tilesets, scene]);
  useLayoutEffect(() => {
    // Before the scene: a layer bound to a value shows in the first frame already.
    stage.setVariants(chosen, new Map(head.variants.map((dimension) => [dimension.id, dimension.base])));
  }, [stage, chosen, head.variants]);
  useLayoutEffect(() => {
    stage.setScene(renderMap, atlas, { reducedMotion: theme.reducedMotion });
  }, [stage, renderMap, atlas, theme.reducedMotion]);
  useEffect(() => {
    stage.setDark(theme.scheme === "dark");
  }, [stage, theme.scheme]);
  const geometry = useMemo(() => new MapGeometry(gridShapeOf(head)), [head]);
  const ready = !loading && tilesetIds.every((id) => answered.has(id));
  return { renderMap, geometry, tilesetIds, onTileset, ready };
}
