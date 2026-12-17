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
 * Builds what the renderer draws from the map's head: the layers with their cells and objects, the tilesets with
 * their images, and the file references whose images the view loads.
 *
 * @remarks
 * The view's own settings (a layer hidden or dimmed only for this person) are laid over the map's values here, so the
 * renderer never learns the difference between the two. Data layers are not drawn by the renderer; the view draws them
 * as an overlay in their legend's colors.
 *
 * @packageDocumentation
 */

import { flattenLayers } from "../render/layers/layers.ts";
import type { CellSource, GroupLayer, RenderLayer, RenderMap, RenderObject } from "../render/layers/layers.ts";
import type { AtlasTile, AtlasTileset, ObjectAlignment, VariantImage } from "../render/layers/tiles.ts";
import type { GridShape } from "../render/orientation.ts";
import type { DrawableImage } from "../render/surface.ts";
import type { FileRef, ImageJson, LayerJson, MapHeadJson, TilesetJson } from "./head.ts";
import { cssColor } from "./objects.ts";

/** Where the layers' content comes from. */
export interface LayerContent {
  /**
   * Returns the cells of a tile layer: the same object for the same layer, which follows the loaded chunks.
   *
   * @param layerId - the layer
   * @returns its cells
   */
  cells(layerId: string): CellSource;
  /**
   * Returns the loaded objects of an object layer.
   *
   * @param layerId - the layer
   * @returns its objects by id
   */
  objects(layerId: string): ReadonlyMap<string, RenderObject>;
  /**
   * Returns the decoded image of a file, or `null` while it loads or when it is missing.
   *
   * @param ref - the file
   * @returns the image
   */
  image(ref: FileRef | null): DrawableImage | null;
}

/** The view's own settings of a layer, laid over the map's: for this person and this view only. */
export interface LayerSettings {
  /** Layers shown or hidden here, by id; a layer not named keeps the map's visibility. */
  readonly visible: ReadonlyMap<string, boolean>;
  /** Layers with another opacity here, by id; a layer not named keeps the map's opacity. */
  readonly opacity: ReadonlyMap<string, number>;
}

/** No settings of the view's own. */
export const NO_SETTINGS: LayerSettings = Object.freeze({ visible: new Map(), opacity: new Map() });

/** The alignments the renderer knows. */
const ALIGNMENTS: ReadonlySet<string> = new Set(["topleft", "top", "topright", "left", "center", "right", "bottomleft", "bottom", "bottomright"]);

/**
 * Returns whether a layer shows, the view's setting laid over the map's.
 *
 * @param layer - the layer
 * @param settings - the view's settings
 * @returns `true` when it shows
 */
export function layerVisible(layer: LayerJson, settings: LayerSettings): boolean {
  return settings.visible.get(layer.id) ?? layer.visible;
}

/**
 * Returns a layer's opacity, the view's setting laid over the map's.
 *
 * @param layer - the layer
 * @param settings - the view's settings
 * @returns the opacity from 0 to 1
 */
export function layerOpacity(layer: LayerJson, settings: LayerSettings): number {
  return settings.opacity.get(layer.id) ?? layer.opacity;
}

/**
 * Returns an image with its variants as the renderer takes it.
 *
 * @param image - the image, or `null`
 * @param content - where images come from
 * @returns the variant image
 */
function variantImage(image: ImageJson | null, content: LayerContent): VariantImage {
  if (image === null) {
    return { base: null };
  }
  return {
    base: content.image(image.file),
    variants: image.variants.map((variant) => ({ dimension: variant.dimension, value: variant.value, image: content.image(variant.file) })),
  };
}

/**
 * Builds one layer and its children for the renderer.
 *
 * @param layer - the layer
 * @param content - where content comes from
 * @param settings - the view's settings
 * @returns the layer, or `null` for a data layer, which the renderer does not draw
 */
function renderLayer(layer: LayerJson, content: LayerContent, settings: LayerSettings): RenderLayer | GroupLayer | null {
  const base = {
    id: layer.id,
    visible: layerVisible(layer, settings),
    opacity: layerOpacity(layer, settings),
    tint: layer.tintColor,
    offsetX: layer.offsetX,
    offsetY: layer.offsetY,
    parallaxX: layer.parallaxX,
    parallaxY: layer.parallaxY,
    ...(layer.variant === null ? {} : { variant: layer.variant }),
    ...(layer.mode === null ? {} : { blendMode: layer.mode }),
  };
  switch (layer.kind) {
    case "tiles":
      return { ...base, kind: "tiles", cells: content.cells(layer.id) };
    case "objects":
      return {
        ...base,
        kind: "objects",
        objects: content.objects(layer.id),
        drawOrder: layer.drawOrder,
        color: layer.color === null ? null : cssColor(layer.color),
      };
    case "image":
      return { ...base, kind: "image", image: variantImage(layer.image, content), repeatX: layer.repeatX, repeatY: layer.repeatY };
    case "group":
      return {
        ...base,
        kind: "group",
        layers: layer.layers.map((child) => renderLayer(child, content, settings)).filter((child): child is RenderLayer | GroupLayer => child !== null),
      };
    default:
      return null;
  }
}

/**
 * Builds the map the renderer draws.
 *
 * @param head - the map's head
 * @param content - where the layers' content comes from
 * @param settings - the view's own layer settings
 * @returns the render map
 */
export function renderMapOf(head: MapHeadJson, content: LayerContent, settings: LayerSettings = NO_SETTINGS): RenderMap {
  const layers = head.layers.map((layer) => renderLayer(layer, content, settings)).filter((layer): layer is RenderLayer | GroupLayer => layer !== null);
  return {
    ...gridShapeOf(head),
    parallaxOriginX: head.parallaxOriginX,
    parallaxOriginY: head.parallaxOriginY,
    backgroundColor: head.backgroundColor === null ? null : cssColor(head.backgroundColor),
    layers: flattenLayers(layers),
  };
}

/**
 * Returns the grid of a map as the renderer's geometry takes it.
 *
 * @param head - the map's head
 * @returns the grid
 */
export function gridShapeOf(head: MapHeadJson): GridShape {
  return {
    width: head.width,
    height: head.height,
    tileWidth: head.tileWidth,
    tileHeight: head.tileHeight,
    orientation: head.orientation,
    ...(head.renderOrder === null ? {} : { renderOrder: head.renderOrder }),
    ...(head.staggerAxis === null ? {} : { staggerAxis: head.staggerAxis }),
    ...(head.staggerIndex === null ? {} : { staggerIndex: head.staggerIndex }),
    hexSideLength: head.hexSideLength,
    infinite: head.infinite,
  };
}

/**
 * Returns the tileset a map uses at an index: embedded, or the document's when it is loaded.
 *
 * @param embedded - the embedded tileset, or `null`
 * @param document - the tileset document's content, or `undefined` while it loads
 * @returns the tileset, or `null` when it is not known yet or names nothing
 */
export function tilesetOfUse(embedded: TilesetJson | null, document: TilesetJson | undefined): TilesetJson | null {
  return embedded ?? document ?? null;
}

/**
 * Builds the tilesets the renderer draws with. A tileset that is not loaded yet, or that names no document, stands in
 * with the map's cell size and no image, so its gids keep their place and draw as placeholders.
 *
 * @param head - the map's head
 * @param tilesets - the tileset documents by id
 * @param content - where images come from
 * @returns the tilesets, in the map's order
 */
export function atlasTilesetsOf(head: MapHeadJson, tilesets: ReadonlyMap<string, TilesetJson>, content: LayerContent): AtlasTileset<VariantImage>[] {
  return head.tilesets.map((use) => {
    const tileset = tilesetOfUse(use.embedded, use.document === null ? undefined : tilesets.get(use.document));
    if (tileset === null) {
      return {
        firstGid: use.firstGid,
        tileWidth: head.tileWidth,
        tileHeight: head.tileHeight,
        columns: 1,
        tileCount: use.tileCount,
        margin: 0,
        spacing: 0,
        image: { base: null },
        offsetX: 0,
        offsetY: 0,
        tiles: new Map(),
      };
    }
    const tiles = new Map<number, AtlasTile<VariantImage>>();
    for (const [id, tile] of tileset.tiles) {
      if (tile.image === null && tile.rect === null && tile.animation.length === 0) {
        continue;
      }
      tiles.set(id, {
        ...(tile.image === null ? {} : { image: variantImage(tile.image, content) }),
        ...(tile.rect === null ? {} : { rect: tile.rect }),
        ...(tile.animation.length === 0 ? {} : { animation: tile.animation }),
      });
    }
    return {
      firstGid: use.firstGid,
      tileWidth: tileset.tileWidth,
      tileHeight: tileset.tileHeight,
      columns: tileset.columns,
      tileCount: tileset.tileCount,
      margin: tileset.margin,
      spacing: tileset.spacing,
      image: variantImage(tileset.image, content),
      offsetX: tileset.tileOffset.x,
      offsetY: tileset.tileOffset.y,
      ...(tileset.tileRenderSize === "grid" || tileset.tileRenderSize === "tile" ? { renderSize: tileset.tileRenderSize } : {}),
      ...(tileset.fillMode === "stretch" || tileset.fillMode === "preserve-aspect-fit" ? { fillMode: tileset.fillMode } : {}),
      ...(tileset.objectAlignment !== null && ALIGNMENTS.has(tileset.objectAlignment)
        ?{ objectAlignment: tileset.objectAlignment as ObjectAlignment }
        : {}),
      tiles,
    };
  });
}

/**
 * Adds the file of an image and of its variants to a list.
 *
 * @param image - the image, or `null`
 * @param out - the list
 */
function addImage(image: ImageJson | null, out: FileRef[]): void {
  if (image === null) {
    return;
  }
  if (image.file !== null) {
    out.push(image.file);
  }
  for (const variant of image.variants) {
    if (variant.file !== null) {
      out.push(variant.file);
    }
  }
}

/**
 * Returns a key that names a file reference by value.
 *
 * @param ref - the reference
 * @returns the key
 */
export function fileKey(ref: FileRef): string {
  return ref.revision === undefined ? ref.asset : `${ref.asset}@${String(ref.revision)}`;
}

/**
 * Lists every file whose image the map draws: tileset sheets, the images of collection tiles, image layers and every
 * variant of them, each once.
 *
 * @param head - the map's head
 * @param tilesets - the tileset documents by id
 * @returns the references, each file and revision once
 */
export function imageFilesOf(head: MapHeadJson, tilesets: ReadonlyMap<string, TilesetJson>): FileRef[] {
  const all: FileRef[] = [];
  for (const use of head.tilesets) {
    const tileset = tilesetOfUse(use.embedded, use.document === null ? undefined : tilesets.get(use.document));
    if (tileset === null) {
      continue;
    }
    addImage(tileset.image, all);
    for (const tile of tileset.tiles.values()) {
      addImage(tile.image, all);
    }
  }
  const visit = (layers: readonly LayerJson[]): void => {
    for (const layer of layers) {
      addImage(layer.image, all);
      visit(layer.layers);
    }
  };
  visit(head.layers);
  return unique(all);
}

/**
 * Lists the files whose images a tileset shows: its sheet, its tiles' images, and their variants, each once.
 *
 * @param tileset - the tileset
 * @returns the references
 */
export function imageFilesOfTileset(tileset: TilesetJson): FileRef[] {
  const all: FileRef[] = [];
  addImage(tileset.image, all);
  for (const tile of tileset.tiles.values()) {
    addImage(tile.image, all);
  }
  return unique(all);
}

/**
 * Keeps each file and revision once.
 *
 * @param all - the references
 * @returns the references without repeats, in their first order
 */
function unique(all: readonly FileRef[]): FileRef[] {
  const seen = new Set<string>();
  return all.filter((ref) => {
    const key = fileKey(ref);
    if (seen.has(key)) {
      return false;
    }
    seen.add(key);
    return true;
  });
}
