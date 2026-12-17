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
 * Puts a map's ghost layers on its stage: one overlay per layer that has suggestions, drawn anew only when that
 * layer's suggestions change.
 *
 * @packageDocumentation
 */

import { useEffect, useMemo, useRef } from "react";

import { actorName } from "@parison/module-sdk";
import type { Suggestion } from "@parison/module-sdk";

import type { MapT } from "../messages.ts";
import type { LayerJson, MapHeadJson } from "../model/head.ts";
import { walkLayers } from "../model/head.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { AtlasTileset, VariantImage } from "../render/layers/tiles.ts";
import type { MapStage } from "../view/canvas/stage.ts";
import type { LayerContentStore } from "../view/content.ts";
import { layerName } from "../view/inspector/describe.ts";
import { mapGhostsOf, NO_GHOSTS } from "./ghosts.ts";
import type { GhostStatus, LayerGhosts, MapGhosts, ObjectGhost } from "./ghosts.ts";
import { ghostOverlay } from "./ghostOverlay.ts";
import type { GhostLayerInfo, GhostObjectSource, GhostWords } from "./ghostOverlay.ts";

/** What the ghost layers are made from. */
export interface GhostLayerOptions {
  /** The stage to draw on. */
  readonly stage: MapStage;
  /** The map's document id; suggestions of other documents are left out. */
  readonly documentId: string;
  /** The map's head. */
  readonly head: MapHeadJson;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The loaded cells and objects. */
  readonly content: LayerContentStore;
  /** The tilesets, for how far a tile may reach beyond its cell. */
  readonly tilesets: readonly AtlasTileset<VariantImage>[];
  /** The open and outdated suggestions of the map, oldest first, from `useSuggestions` or a test's fixtures. */
  readonly suggestions: readonly Suggestion[];
  /** Whether the person shows suggestions; while not, no ghost is drawn. */
  readonly shown: boolean;
  /** The strings. */
  readonly t: MapT;
  /** The interface language, for the names of agents. */
  readonly language: string;
}

/**
 * Returns how far any tile of the tilesets reaches beyond its cell, in world pixels.
 *
 * @param tilesets - the tilesets
 * @param geometry - the map's geometry
 * @returns the reach, at least 0
 */
export function tileReach(tilesets: readonly AtlasTileset<VariantImage>[], geometry: MapGeometry): number {
  let reach = 0;
  for (const tileset of tilesets) {
    const over = Math.max(tileset.tileWidth - geometry.cellWidth, tileset.tileHeight - geometry.cellHeight, 0);
    reach = Math.max(reach, over + Math.abs(tileset.offsetX) + Math.abs(tileset.offsetY));
  }
  return reach;
}

/**
 * Returns the layer a ghost overlay draws for, or `null` for one that has no ghosts: a group, an image layer, or a
 * layer the map no longer has.
 *
 * @param layer - the layer
 * @param t - the strings
 * @returns the layer's drawing details, or `null`
 */
function ghostLayerOf(layer: LayerJson | undefined, t: MapT): GhostLayerInfo | null {
  if (layer === undefined || (layer.kind !== "tiles" && layer.kind !== "data" && layer.kind !== "objects")) {
    return null;
  }
  return {
    id: layer.id,
    name: layerName(t, layer),
    kind: layer.kind,
    subdivision: layer.kind === "data" ? (layer.spec?.subdivision ?? 1) : 1,
    legend: layer.kind === "data" ? (layer.spec?.legend ?? []) : [],
  };
}

/**
 * Makes the ghost layer's words for one layer.
 *
 * @param t - the strings
 * @param language - the interface language
 * @param layer - the layer's name
 * @returns the words
 */
export function ghostWordsOf(t: MapT, language: string, layer: string): GhostWords {
  const opKey = (ghost: ObjectGhost): "create" | "update" | "move" | "delete" =>
    ghost.op === "objects.create" ? "create" : ghost.op === "objects.update" ? "update" : ghost.op === "objects.move" ? "move" : "delete";
  return {
    agent: (agent) => actorName({ displayName: agent.personName, agent: { name: agent.name, ownParticipant: agent.ownParticipant } }, language),
    badge: (agent, status: GhostStatus) => (status === "OPEN" ? t("suggestions.badge", { agent }) : t("suggestions.badgeOutdated", { agent })),
    cells: (agent, status, count) =>
      status === "OPEN" ? t("suggestions.cells", { agent, layer, count }) : t("suggestions.cellsOutdated", { agent, layer, count }),
    cleared: (agent) => t("suggestions.cleared", { agent, layer }),
    data: (agent, value) => t("suggestions.data", { agent, layer, value }),
    object: (agent, ghost, object) =>
      ghost.status === "OPEN" ? t(`suggestions.object.${opKey(ghost)}`, { agent, layer, object }) : t("suggestions.objectOutdated", { agent, layer, object }),
    unnamedObject: t("suggestions.unnamedObject"),
  };
}

/**
 * Draws a map's suggestions as ghost layers on its stage, and returns them by layer for the layers panel.
 *
 * @remarks
 * Each layer with suggestions gets its own overlay, which moves and hides with the layer. A layer's overlay is made
 * anew only when its suggestions, the map's grid, the layer itself, the tilesets' reach or the language change, so a
 * suggestion arriving on one layer does not redraw the others. Hidden suggestions take every overlay away; the
 * returned ghosts still count them, so the panel can say how many there are.
 *
 * @param options - the stage, the map, its suggestions and whether they show
 * @returns the ghosts
 */
export function useGhostLayer(options: GhostLayerOptions): MapGhosts {
  const { stage, documentId, head, geometry, content, tilesets, suggestions, shown, t, language } = options;
  const ghosts = useMemo(() => (suggestions.length === 0 ? NO_GHOSTS : mapGhostsOf(suggestions, documentId)), [suggestions, documentId]);
  const reach = useMemo(() => tileReach(tilesets, geometry), [tilesets, geometry]);
  const layers = useMemo(() => new Map(walkLayers(head.layers).map((entry) => [entry.layer.id, entry.layer])), [head.layers]);
  // The overlays on the stage, by layer, with what each was made from.
  const placed = useRef(new Map<string, { readonly key: string; readonly remove: () => void }>());

  useEffect(() => {
    const now = placed.current;
    const wanted = new Map<string, { readonly key: string; readonly ghosts: LayerGhosts; readonly info: GhostLayerInfo }>();
    if (shown) {
      for (const [layerId, layerGhosts] of ghosts.layers) {
        const info = ghostLayerOf(layers.get(layerId), t);
        if (info === null) {
          continue;
        }
        wanted.set(layerId, { key: `${layerGhosts.signature}\u0000${JSON.stringify(info)}`, ghosts: layerGhosts, info });
      }
    }
    for (const [layerId, entry] of [...now]) {
      if (wanted.get(layerId)?.key !== entry.key) {
        entry.remove();
        now.delete(layerId);
      }
    }
    for (const [layerId, want] of wanted) {
      if (now.has(layerId)) {
        continue;
      }
      const objects: GhostObjectSource | undefined =
        want.info.kind === "objects"
          ? {
              objects: () => content.objects(layerId),
              subscribe: (listener) => {
                let seen = content.objects(layerId);
                return content.subscribe(() => {
                  const next = content.objects(layerId);
                  if (next !== seen) {
                    seen = next;
                    listener();
                  }
                });
              },
            }
          : undefined;
      const overlay = ghostOverlay({
        geometry,
        layer: want.info,
        ghosts: want.ghosts,
        words: ghostWordsOf(t, language, want.info.name),
        reach,
        ...(objects === undefined ? {} : { objects }),
      });
      now.set(layerId, { key: want.key, remove: stage.setOverlay(overlay) });
    }
  }, [ghosts, shown, layers, t, stage, geometry, content, reach, language]);

  // Everything made with another grid, reach or language is made anew; on unmount every overlay goes.
  useEffect(() => {
    const now = placed.current;
    return () => {
      for (const entry of now.values()) {
        entry.remove();
      }
      now.clear();
    };
  }, [stage, geometry, reach, language, t]);

  return ghosts;
}
