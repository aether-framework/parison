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
 * Reads the parts of the map in an embedded stage's view and says which revision of the map they show.
 *
 * @packageDocumentation
 */

import { useModuleParts } from "@parison/module-sdk";
import { useCallback, useLayoutEffect, useMemo, useState, useSyncExternalStore } from "react";

import { MAP } from "../../documents.ts";
import { walkLayers } from "../../model/head.ts";
import type { LayerJson } from "../../model/head.ts";
import { placementsOf, regionKey } from "../../view/canvas/regions.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import { LayerContentStore } from "../../view/content.ts";
import { StagePartsLoader } from "../partsLoader.ts";
import type { PartsProgress, PartWant } from "../partsLoader.ts";
import { lookOf } from "./state.ts";
import type { StageRevision } from "./useStageHead.ts";
import type { StageAsked } from "./useStageState.ts";

/** The cells of a chunk along each side. */
const CHUNK = 32;

/** The object units of a bucket along each side. */
const BUCKET = 512;

/** What an embedded stage has read of its map. */
export interface StageParts {
  /** The content of the shown revision's layers. */
  readonly content: LayerContentStore;
  /** A number that changes with the content. */
  readonly contentVersion: number;
  /** The revision the stage shows. */
  readonly shown: StageRevision;
  /** The revision being read to take its place; the shown one while nothing newer is read. */
  readonly incoming: StageRevision;
  /** How far the parts in view are. */
  readonly progress: PartsProgress;
  /**
   * Returns how far the parts in view are at this moment, also between two renders.
   *
   * @returns the progress
   */
  readonly progressNow: () => PartsProgress;
}

/** A layer whose content is read in parts. */
type PartedLayer = LayerJson & {
  /** Its kind. */
  readonly kind: "tiles" | "data" | "objects";
};

/**
 * Tells whether a layer's content is read in parts.
 *
 * @param layer - the layer
 * @returns `true` when it is
 */
function isParted(layer: LayerJson): layer is PartedLayer {
  return layer.kind === "tiles" || layer.kind === "data" || layer.kind === "objects";
}

/**
 * Names the parts of a layer in the stage's view.
 *
 * @param stage - the stage
 * @param layer - the layer
 * @param placements - where each layer is drawn
 * @returns the parts, or `null` before the stage has a view
 */
function wantOf(stage: MapStage, layer: PartedLayer, placements: ReturnType<typeof placementsOf>): PartWant | null {
  const placement = placements.get(layer.id) ?? { offsetX: 0, offsetY: 0, parallaxX: 1, parallaxY: 1 };
  const subdivision = layer.kind === "data" ? (layer.spec?.subdivision ?? 1) : 1;
  const key = regionKey(stage, placement, layer.kind === "objects" ? "objects" : "cells", subdivision);
  if (key === "") {
    return null;
  }
  const [x = 0, y = 0, width = 0, height = 0] = key.split(",").map(Number);
  const unit = layer.kind === "objects" ? BUCKET : CHUNK;
  return {
    part: layer.kind,
    layerId: layer.id,
    area: { x0: Math.floor(x / unit), y0: Math.floor(y / unit), x1: Math.floor((x + width) / unit) - 1, y1: Math.floor((y + height) / unit) - 1 },
  };
}

/**
 * Reads what a stage shows of a map: only the parts in view of the layers that show, again whenever the view moves, and all of them again when
 * the map changed, behind the picture.
 *
 * @param stage - the stage
 * @param mapId - the map, the same for as long as the component lives
 * @param revision - the newest revision of the map
 * @param asked - what the embedder asks for
 * @returns what was read
 */
export function useStageParts(stage: MapStage, mapId: string, revision: StageRevision, asked: StageAsked): StageParts {
  const { read } = useModuleParts(MAP);
  const [content] = useState(() => new LayerContentStore());
  const [loader] = useState(() => new StagePartsLoader<StageRevision>(read, mapId, content, revision));
  // Before the first area is asked for: strict mode ends the loader and mounts it again.
  useLayoutEffect(() => {
    loader.resume();
    return () => loader.end();
  }, [loader]);
  useLayoutEffect(() => {
    loader.refresh(revision);
  }, [loader, revision]);
  const { shown, incoming, progress } = useSyncExternalStore(loader.subscribe, loader.state);
  const contentVersion = useSyncExternalStore(content.subscribe, content.version);

  const head = incoming.head;
  const placements = useMemo(() => placementsOf(head), [head]);
  // Before the frame of another state is drawn, so that what is known of its parts is never that of the state before.
  useLayoutEffect(() => {
    const { shown: shows } = lookOf(head, asked.layers, asked.state);
    const parted = walkLayers(head.layers)
      .map((entry) => entry.layer)
      .filter((layer) => shows.has(layer.id))
      .filter(isParted);
    const load = (): void => {
      const wants = parted.map((layer) => wantOf(stage, layer, placements)).filter((want) => want !== null);
      if (wants.length === parted.length) {
        loader.want(incoming, wants);
      }
    };
    load();
    return stage.subscribeCamera(load);
  }, [stage, loader, incoming, head, asked, placements]);
  const progressNow = useCallback(() => loader.state().progress, [loader]);
  return { content, contentVersion, shown, incoming, progress, progressNow };
}
