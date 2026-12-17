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
 * What the parts of one map view share: the map, its loaded content, the stage, the view's settings and the
 * selection.
 *
 * @packageDocumentation
 */

import { createContext, useContext } from "react";

import type { Cell } from "../render/geometry.ts";
import type { VariantSelection } from "../render/layers/tiles.ts";
import type { MapGeometry } from "../render/orientation.ts";
import type { DrawableImage } from "../render/surface.ts";
import type { FileRef, MapHeadJson, TilesetJson } from "../model/head.ts";
import type { LayerSettings } from "../model/scene.ts";
import type { LayerActions } from "../edit/layers.ts";
import type { LayerContentStore } from "./content.ts";
import type { ObjectKindInfo } from "./inspector/kinds.ts";
import type { MapStage, StageEnvironment } from "./canvas/stage.ts";
import type { MapGhosts } from "../suggestions/ghosts.ts";

/** What is selected on the map. */
export type MapSelection =
  | {
      /** A cell. */
      readonly kind: "cell";
      /** The cell. */
      readonly cell: Cell;
      /** Where it was picked: on the map, or in a list beside it. */
      readonly source?: "map" | "list";
    }
  | {
      /** An object. */
      readonly kind: "object";
      /** Its layer. */
      readonly layerId: string;
      /** Its id. */
      readonly id: string;
      /** The cell it was picked in, for the keyboard cursor. */
      readonly cell: Cell | null;
      /** Where it was picked: on the map, or in a list beside it, whose place is then kept. */
      readonly source?: "map" | "list";
    };

/** The shared state of a map view. */
export interface MapViewState {
  /** The map document's id. */
  readonly documentId: string;
  /** The map's name. */
  readonly name: string;
  /** The map's head. */
  readonly head: MapHeadJson;
  /** The map's geometry. */
  readonly geometry: MapGeometry;
  /** The loaded tileset documents by id. */
  readonly tilesets: ReadonlyMap<string, TilesetJson>;
  /** The loaded content of the layers. */
  readonly content: LayerContentStore;
  /**
   * Returns the decoded image of one of the map's files.
   *
   * @param ref - the file, or `null`
   * @returns the image, or `null` while it loads or when it is missing
   */
  readonly image: (ref: FileRef | null) => DrawableImage | null;
  /** The stage. */
  readonly stage: MapStage;
  /** The view's own layer settings. */
  readonly settings: LayerSettings;
  /**
   * Changes the view's own layer settings.
   *
   * @param update - computes the new settings
   */
  readonly setSettings: (update: (settings: LayerSettings) => LayerSettings) => void;
  /** The layers that show, groups and variants considered. */
  readonly shown: ReadonlySet<string>;
  /** The chosen variants, each dimension's base filled in. */
  readonly variants: VariantSelection;
  /** The active layer, or `null`. */
  readonly activeLayer: string | null;
  /**
   * Makes a layer the active one.
   *
   * @param layerId - the layer, or `null`
   */
  readonly setActiveLayer: (layerId: string | null) => void;
  /** The selection. */
  readonly selection: MapSelection | null;
  /**
   * Selects a cell or an object, or nothing.
   *
   * @param selection - the selection
   */
  readonly select: (selection: MapSelection | null) => void;
  /**
   * Locks or unlocks a layer in the map itself, written into its head for everyone; `null` for those who may not
   * change the map.
   */
  readonly lockLayer: ((layerId: string, locked: boolean) => void) | null;
  /** Whether a lock change waits for the server to confirm it. */
  readonly lockPending: boolean;
  /** Adding, renaming, duplicating, deleting and moving layers, and changing their settings, for everyone. */
  readonly layerActions: LayerActions;
  /** The layer whose properties the inspector shows, or `null`. */
  readonly inspectedLayer: string | null;
  /**
   * Shows a layer's properties in the inspector, or stops showing them.
   *
   * @param layerId - the layer, or `null`
   */
  readonly inspectLayer: (layerId: string | null) => void;
  /** The object kinds the modules enabled in the project contribute. */
  readonly kinds: readonly ObjectKindInfo[];
  /**
   * Returns whether the person may change a layer, by their role and the module's rule for them in the project; the
   * tools refuse a layer they may not change and the layers panel marks it read only.
   */
  readonly mayChangeLayer: (layerId: string) => boolean;
  /** The changes agents proposed for the map, by layer, open and outdated, whether they show or not. */
  readonly ghosts: MapGhosts;
}

/** The context of a map view. */
export const MapViewContext = createContext<MapViewState | null>(null);

/**
 * Returns the shared state of the surrounding map view.
 *
 * @returns the state
 * @throws Error outside a map view
 */
export function useMapView(): MapViewState {
  const state = useContext(MapViewContext);
  if (state === null) {
    throw new Error("useMapView needs a surrounding map view.");
  }
  return state;
}

/** The environment the stage of a map view is made with; tests provide fake surfaces through it. */
export const StageEnvironmentContext = createContext<StageEnvironment | null>(null);
