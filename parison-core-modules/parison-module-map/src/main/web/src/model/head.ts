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
 * The map's head, the tilesets and the worlds as the server encodes them, read into typed values for the views.
 *
 * @remarks
 * The server's records leave out every default and every empty optional, so each reader here fills them in and
 * tolerates what it does not know: a later data version may add members, and a view must still open. Nothing is
 * changed or written back; the editor of a later package writes through the module's own records on the server.
 *
 * @packageDocumentation
 */

/** A reference to a file of the asset store, as the server stores it. */
export interface FileRef {
  /** The file id. */
  readonly asset: string;
  /** The revision it is pinned to; absent to follow the current one. */
  readonly revision?: number;
}

/** A variant of an image, such as the same sheet in winter. */
export interface ImageVariantJson {
  /** The variant dimension, such as `season`. */
  readonly dimension: string;
  /** The value, such as `winter`. */
  readonly value: string;
  /** The path as written. */
  readonly source: string;
  /** The file, when the path names one. */
  readonly file: FileRef | null;
}

/** An image of a tileset, a tile or an image layer. */
export interface ImageJson {
  /** The path as written. */
  readonly source: string;
  /** The file, when the path names one. */
  readonly file: FileRef | null;
  /** The width the file wrote, or 0. */
  readonly width: number;
  /** The height the file wrote, or 0. */
  readonly height: number;
  /** The variants. */
  readonly variants: readonly ImageVariantJson[];
}

/** A custom property. */
export interface PropertyJson {
  /** The name; empty for a list item. */
  readonly name: string;
  /** Tiled's type: `string` when absent, else `int`, `float`, `bool`, `color`, `file`, `object`, `class` or `list`. */
  readonly type: string;
  /** The project type it is an instance of, empty for none. */
  readonly propertyType: string;
  /** The value as Tiled writes it; empty for classes and lists. */
  readonly value: string;
  /** The members of a class value. */
  readonly members: readonly PropertyJson[];
  /** The items of a list value. */
  readonly items: readonly PropertyJson[];
  /** The file a `file` property names, when its path resolved to one. */
  readonly file: FileRef | null;
  /** The document a `file` property names, when its path resolved to one. */
  readonly document: string | null;
  /** The stable id of the object of the same map an `object` property points at, when known. */
  readonly object: string | null;
}

/** One frame of an animation. */
export interface FrameJson {
  /** The local id of the tile shown. */
  readonly tileId: number;
  /** How long it shows, in milliseconds. */
  readonly duration: number;
}

/** A tile with something of its own. */
export interface TileJson {
  /** The local id. */
  readonly id: number;
  /** The class; empty for none. */
  readonly type: string;
  /** The chance the terrain tools pick it. */
  readonly probability: number;
  /** The part of its own image it shows, if written. */
  readonly rect: { readonly x: number; readonly y: number; readonly width: number; readonly height: number } | null;
  /** The custom properties. */
  readonly properties: readonly PropertyJson[];
  /** Its own image, in an image collection. */
  readonly image: ImageJson | null;
  /** The frames of its animation; empty for a still tile. */
  readonly animation: readonly FrameJson[];
}

/** A tileset, embedded in a map or a document of its own. */
export interface TilesetJson {
  /** The name. */
  readonly name: string;
  /** The class; empty for none. */
  readonly className: string;
  /** The width of a tile, the largest one in a collection. */
  readonly tileWidth: number;
  /** The height of a tile. */
  readonly tileHeight: number;
  /** The pixels between tiles. */
  readonly spacing: number;
  /** The pixels around tiles. */
  readonly margin: number;
  /** The number of tiles. */
  readonly tileCount: number;
  /** The columns of the sheet; 0 for a collection. */
  readonly columns: number;
  /** How tile objects are anchored, if written. */
  readonly objectAlignment: string | null;
  /** `tile` or `grid`, if written. */
  readonly tileRenderSize: string | null;
  /** `stretch` or `preserve-aspect-fit`, if written. */
  readonly fillMode: string | null;
  /** The sheet of an image-based tileset. */
  readonly image: ImageJson | null;
  /** The offset tiles are drawn at. */
  readonly tileOffset: { readonly x: number; readonly y: number };
  /** The custom properties. */
  readonly properties: readonly PropertyJson[];
  /** The tiles that carry something, by local id. */
  readonly tiles: ReadonlyMap<number, TileJson>;
}

/** How a map uses a tileset. */
export interface TilesetUseJson {
  /** The gid of its first tile. */
  readonly firstGid: number;
  /** The path of its file as written; empty when embedded. */
  readonly source: string;
  /** The tileset document the path names, if it names one. */
  readonly document: string | null;
  /** The tileset, when the map embeds it. */
  readonly embedded: TilesetJson | null;
  /** The tiles the map may use, or 0 when not known. */
  readonly tileCount: number;
}

/** The meaning of one value of a data layer. */
export interface LegendEntryJson {
  /** The value, at least 1. */
  readonly value: number;
  /** The name people read. */
  readonly name: string;
  /** The color, `#RRGGBB` or `#AARRGGBB`, if chosen. */
  readonly color: string | null;
}

/** What a data layer's cells mean. */
export interface DataSpecJson {
  /** The bits per cell. */
  readonly bits: number;
  /** The cells per tile along each axis. */
  readonly subdivision: number;
  /** The meaning of values, in the order people see them. */
  readonly legend: readonly LegendEntryJson[];
}

/** The kinds of layers. */
export type LayerKind = "tiles" | "objects" | "image" | "group" | "data";

/** A layer of the map's tree. */
export interface LayerJson {
  /** The stable id. */
  readonly id: string;
  /** The kind. */
  readonly kind: LayerKind;
  /** The name. */
  readonly name: string;
  /** The class; empty for none. */
  readonly className: string;
  /** Whether it shows. */
  readonly visible: boolean;
  /** Whether it is locked against edits. */
  readonly locked: boolean;
  /** Its opacity. */
  readonly opacity: number;
  /** Its tint, as Tiled writes it, if set. */
  readonly tintColor: string | null;
  /** Its offset across. */
  readonly offsetX: number;
  /** Its offset down. */
  readonly offsetY: number;
  /** Its parallax across. */
  readonly parallaxX: number;
  /** Its parallax down. */
  readonly parallaxY: number;
  /** Its blend mode, if not normal. */
  readonly mode: string | null;
  /** The custom properties. */
  readonly properties: readonly PropertyJson[];
  /** An object layer's color, if set. */
  readonly color: string | null;
  /** An object layer's draw order. */
  readonly drawOrder: "topdown" | "index";
  /** An image layer's image. */
  readonly image: ImageJson | null;
  /** Whether an image layer repeats across. */
  readonly repeatX: boolean;
  /** Whether an image layer repeats down. */
  readonly repeatY: boolean;
  /** A group's layers, bottom first. */
  readonly layers: readonly LayerJson[];
  /** A data layer's meaning. */
  readonly spec: DataSpecJson | null;
  /** The variant the layer shows under, if bound to one. */
  readonly variant: { readonly dimension: string; readonly value: string } | null;
}

/** A dimension the map varies along, such as the seasons. */
export interface VariantDimensionJson {
  /** The id, such as `season`. */
  readonly id: string;
  /** The name people read. */
  readonly name: string;
  /** The values in the order people choose them. */
  readonly values: readonly string[];
  /** The value shown when none is chosen. */
  readonly base: string;
}

/** The head of a map. */
export interface MapHeadJson {
  /** The class; empty for none. */
  readonly className: string;
  /** The orientation. */
  readonly orientation: "orthogonal" | "isometric" | "staggered" | "hexagonal";
  /** The render order, if written. */
  readonly renderOrder: "right-down" | "right-up" | "left-down" | "left-up" | null;
  /** The columns. */
  readonly width: number;
  /** The rows. */
  readonly height: number;
  /** The width of a cell. */
  readonly tileWidth: number;
  /** The height of a cell. */
  readonly tileHeight: number;
  /** A hexagon's side length, or 0. */
  readonly hexSideLength: number;
  /** The stagger axis, if written. */
  readonly staggerAxis: "x" | "y" | null;
  /** The stagger index, if written. */
  readonly staggerIndex: "odd" | "even" | null;
  /** The parallax origin across. */
  readonly parallaxOriginX: number;
  /** The parallax origin down. */
  readonly parallaxOriginY: number;
  /** The background color, if set. */
  readonly backgroundColor: string | null;
  /** Whether the map has no fixed size. */
  readonly infinite: boolean;
  /** Tiled's chunk size from the editor settings, or 0 when not written. */
  readonly chunkWidth: number;
  /** Tiled's chunk height, or 0. */
  readonly chunkHeight: number;
  /** The custom properties. */
  readonly properties: readonly PropertyJson[];
  /** The tilesets, in order. */
  readonly tilesets: readonly TilesetUseJson[];
  /** The top layers, bottom first. */
  readonly layers: readonly LayerJson[];
  /** The variant dimensions. */
  readonly variants: readonly VariantDimensionJson[];
}

/** A map placed in a world. */
export interface WorldMapJson {
  /** The path of the map's file as written. */
  readonly fileName: string;
  /** The map document, if the path names one. */
  readonly document: string | null;
  /** The position across, in pixels. */
  readonly x: number;
  /** The position down. */
  readonly y: number;
  /** The width in pixels, or 0 when not written. */
  readonly width: number;
  /** The height, or 0. */
  readonly height: number;
}

/** A world. */
export interface WorldJson {
  /** The maps, in the order written. */
  readonly maps: readonly WorldMapJson[];
}

/** A JSON object, or nothing. */
type Json = Readonly<Record<string, unknown>>;

/**
 * Returns a value as an object.
 *
 * @param value - the value
 * @returns the object, or an empty one
 */
function object(value: unknown): Json {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Json) : {};
}

/**
 * Returns a value as an array.
 *
 * @param value - the value
 * @returns the array, or an empty one
 */
function array(value: unknown): readonly unknown[] {
  return Array.isArray(value) ? value : [];
}

/**
 * Returns a value as a finite number.
 *
 * @param value - the value
 * @param fallback - the number when it is none
 * @returns the number
 */
function number(value: unknown, fallback: number): number {
  return typeof value === "number" && Number.isFinite(value) ? value : fallback;
}

/**
 * Returns a value as a string.
 *
 * @param value - the value
 * @param fallback - the string when it is none
 * @returns the string
 */
function text(value: unknown, fallback = ""): string {
  return typeof value === "string" ? value : fallback;
}

/**
 * Returns a value as a string, or `null` when it is none.
 *
 * @param value - the value
 * @returns the string, or `null`
 */
function optionalText(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}

/**
 * Returns a value as a boolean.
 *
 * @param value - the value
 * @param fallback - the boolean when it is none
 * @returns the boolean
 */
function flag(value: unknown, fallback: boolean): boolean {
  return typeof value === "boolean" ? value : fallback;
}

/**
 * Reads a file reference.
 *
 * @param value - the encoded reference
 * @returns the reference, or `null`
 */
export function readFileRef(value: unknown): FileRef | null {
  const json = object(value);
  if (typeof json.asset !== "string") {
    return null;
  }
  return typeof json.revision === "number" ? { asset: json.asset, revision: json.revision } : { asset: json.asset };
}

/**
 * Reads an image.
 *
 * @param value - the encoded image
 * @returns the image, or `null` when there is none
 */
export function readImage(value: unknown): ImageJson | null {
  if (typeof value !== "object" || value === null) {
    return null;
  }
  const json = object(value);
  return {
    source: text(json.source),
    file: readFileRef(json.file),
    width: number(json.width, 0),
    height: number(json.height, 0),
    variants: array(json.variants).map((entry) => {
      const variant = object(entry);
      return { dimension: text(variant.dimension), value: text(variant.value), source: text(variant.source), file: readFileRef(variant.file) };
    }),
  };
}

/**
 * Reads custom properties.
 *
 * @param value - the encoded list
 * @returns the properties
 */
export function readProperties(value: unknown): PropertyJson[] {
  return array(value).map((entry) => {
    const json = object(entry);
    return {
      name: text(json.name),
      type: text(json.type, "string"),
      propertyType: text(json.propertyType),
      value: text(json.value),
      members: readProperties(json.members),
      items: readProperties(json.items),
      file: readFileRef(json.file),
      document: typeof object(json.document).document === "string" ? (object(json.document).document as string) : null,
      object: typeof json.object === "string" && json.object !== "" ? json.object : null,
    };
  });
}

/**
 * Reads a tile.
 *
 * @param value - the encoded tile
 * @returns the tile
 */
function readTile(value: unknown): TileJson {
  const json = object(value);
  const rect = object(json.rect);
  return {
    id: number(json.id, 0),
    type: text(json.type),
    probability: number(json.probability, 1),
    rect: json.rect === undefined ? null : { x: number(rect.x, 0), y: number(rect.y, 0), width: number(rect.width, 0), height: number(rect.height, 0) },
    properties: readProperties(json.properties),
    image: readImage(json.image),
    animation: array(json.animation).map((entry) => {
      const frame = object(entry);
      return { tileId: number(frame.tileId, 0), duration: number(frame.duration, 100) };
    }),
  };
}

/**
 * Reads a tileset, embedded or the content of a tileset document.
 *
 * @param value - the encoded tileset
 * @returns the tileset
 */
export function readTileset(value: unknown): TilesetJson {
  const json = object(value);
  const offset = object(json.tileOffset);
  const tiles = new Map<number, TileJson>();
  for (const entry of array(json.tiles)) {
    const tile = readTile(entry);
    tiles.set(tile.id, tile);
  }
  return {
    name: text(json.name),
    className: text(json.className),
    tileWidth: Math.max(1, number(json.tileWidth, 1)),
    tileHeight: Math.max(1, number(json.tileHeight, 1)),
    spacing: number(json.spacing, 0),
    margin: number(json.margin, 0),
    tileCount: Math.max(0, number(json.tileCount, 0)),
    columns: Math.max(0, number(json.columns, 0)),
    objectAlignment: optionalText(json.objectAlignment),
    tileRenderSize: optionalText(json.tileRenderSize),
    fillMode: optionalText(json.fillMode),
    image: readImage(json.image),
    tileOffset: { x: number(offset.x, 0), y: number(offset.y, 0) },
    properties: readProperties(json.properties),
    tiles,
  };
}

/** The layer kinds by the server's names. */
const KINDS: Readonly<Record<string, LayerKind>> = { TILES: "tiles", OBJECTS: "objects", IMAGE: "image", GROUP: "group", DATA: "data" };

/**
 * Reads a layer and its children.
 *
 * @param value - the encoded layer
 * @returns the layer, or `null` without an id or with a kind it does not know
 */
function readLayer(value: unknown): LayerJson | null {
  const json = object(value);
  const kind = KINDS[text(json.kind)];
  if (typeof json.id !== "string" || kind === undefined) {
    return null;
  }
  const spec = object(json.spec);
  const variant = object(json.variant);
  return {
    id: json.id,
    kind,
    name: text(json.name),
    className: text(json.className),
    visible: flag(json.visible, true),
    locked: flag(json.locked, false),
    opacity: number(json.opacity, 1),
    tintColor: optionalText(json.tintColor),
    offsetX: number(json.offsetX, 0),
    offsetY: number(json.offsetY, 0),
    parallaxX: number(json.parallaxX, 1),
    parallaxY: number(json.parallaxY, 1),
    mode: optionalText(json.mode),
    properties: readProperties(json.properties),
    color: optionalText(json.color),
    drawOrder: json.drawOrder === "index" ? "index" : "topdown",
    image: readImage(json.image),
    repeatX: flag(json.repeatX, false),
    repeatY: flag(json.repeatY, false),
    layers: array(json.layers).map(readLayer).filter((layer): layer is LayerJson => layer !== null),
    spec:
      json.spec === undefined && kind !== "data"
        ? null
        : {
            bits: number(spec.bits, 1),
            subdivision: Math.max(1, number(spec.subdivision, 1)),
            legend: array(spec.legend).map((entry) => {
              const legend = object(entry);
              return { value: number(legend.value, 1), name: text(legend.name), color: optionalText(legend.color) };
            }),
          },
    variant: typeof variant.dimension === "string" && typeof variant.value === "string" ? { dimension: variant.dimension, value: variant.value } : null,
  };
}

/** The orientations by name. */
const ORIENTATIONS = new Set(["orthogonal", "isometric", "staggered", "hexagonal"]);

/** The render orders by name. */
const RENDER_ORDERS = new Set(["right-down", "right-up", "left-down", "left-up"]);

/**
 * Reads the head of a map.
 *
 * @param value - the encoded head
 * @returns the head, or `null` when the value is no head
 */
export function readHead(value: unknown): MapHeadJson | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  const json = object(value);
  const settings = object(json.editorSettings);
  const orientation = text(json.orientation, "orthogonal");
  const renderOrder = text(json.renderOrder);
  const staggerAxis = json.staggerAxis;
  const staggerIndex = json.staggerIndex;
  return {
    className: text(json.className),
    orientation: (ORIENTATIONS.has(orientation) ? orientation : "orthogonal") as MapHeadJson["orientation"],
    renderOrder: RENDER_ORDERS.has(renderOrder) ? (renderOrder as MapHeadJson["renderOrder"]) : null,
    width: Math.max(0, number(json.width, 0)),
    height: Math.max(0, number(json.height, 0)),
    tileWidth: Math.max(1, number(json.tileWidth, 16)),
    tileHeight: Math.max(1, number(json.tileHeight, 16)),
    hexSideLength: number(json.hexSideLength, 0),
    staggerAxis: staggerAxis === "x" || staggerAxis === "y" ? staggerAxis : null,
    staggerIndex: staggerIndex === "odd" || staggerIndex === "even" ? staggerIndex : null,
    parallaxOriginX: number(json.parallaxOriginX, 0),
    parallaxOriginY: number(json.parallaxOriginY, 0),
    backgroundColor: optionalText(json.backgroundColor),
    infinite: flag(json.infinite, false),
    chunkWidth: number(settings.chunkWidth, 0),
    chunkHeight: number(settings.chunkHeight, 0),
    properties: readProperties(json.properties),
    tilesets: array(json.tilesets).map((entry) => {
      const use = object(entry);
      const document = object(use.tileset);
      return {
        firstGid: Math.max(1, number(use.firstGid, 1)),
        source: text(use.source),
        document: typeof document.document === "string" ? document.document : null,
        embedded: use.embedded === undefined ? null : readTileset(use.embedded),
        tileCount: number(use.tileCount, 0),
      };
    }),
    layers: array(json.layers).map(readLayer).filter((layer): layer is LayerJson => layer !== null),
    variants: array(json.variants).map((entry) => {
      const dimension = object(entry);
      const values = array(dimension.values).filter((item): item is string => typeof item === "string");
      return { id: text(dimension.id), name: text(dimension.name), values, base: text(dimension.base, values[0] ?? "") };
    }),
  };
}

/**
 * Reads a world.
 *
 * @param value - the encoded world
 * @returns the world
 */
export function readWorld(value: unknown): WorldJson {
  const json = object(value);
  return {
    maps: array(json.maps).map((entry) => {
      const map = object(entry);
      const document = object(map.map);
      return {
        fileName: text(map.fileName),
        document: typeof document.document === "string" ? document.document : null,
        x: number(map.x, 0),
        y: number(map.y, 0),
        width: number(map.width, 0),
        height: number(map.height, 0),
      };
    }),
  };
}

/**
 * Lists every layer of a tree with its depth, groups before their layers, in drawing order (bottom first).
 *
 * @param layers - the top layers
 * @returns the layers with their depth and their group's id
 */
export function walkLayers(layers: readonly LayerJson[]): { readonly layer: LayerJson; readonly depth: number; readonly parent: string | null }[] {
  const out: { layer: LayerJson; depth: number; parent: string | null }[] = [];
  const visit = (list: readonly LayerJson[], depth: number, parent: string | null): void => {
    for (const layer of list) {
      out.push({ layer, depth, parent });
      visit(layer.layers, depth + 1, layer.id);
    }
  };
  visit(layers, 0, null);
  return out;
}

/**
 * Returns the tileset use a gid belongs to, as Tiled resolves it: the one with the largest first gid at or below it.
 *
 * @param tilesets - the tilesets in order, first gids rising
 * @param gid - the gid without flip bits
 * @returns the index of the use, or -1
 */
export function tilesetIndexOf(tilesets: readonly TilesetUseJson[], gid: number): number {
  let found = -1;
  for (let index = 0; index < tilesets.length; index++) {
    const use = tilesets[index];
    if (use !== undefined && use.firstGid <= gid) {
      found = index;
    }
  }
  return found;
}
