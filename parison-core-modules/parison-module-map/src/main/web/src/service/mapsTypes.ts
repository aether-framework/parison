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
 * The types of the maps a project offers other modules' code in the browser: the answers of the service
 * `core.map/maps@1`, and the small values the map's other contracts share.
 *
 * @remarks
 * Types only, so the Map module's types package can carry them; the service itself is in `maps.ts`.
 *
 * @packageDocumentation
 */

export {};

/** How a map's cells are laid out, as Tiled names it. */
export type MapOrientation = "orthogonal" | "isometric" | "staggered" | "hexagonal";

/** What a layer holds. */
export type MapLayerKind = "tiles" | "objects" | "image" | "group" | "data";

/** One layer of a map, as {@link MapSummary} lists it. */
export interface MapLayerSummary {
  /** The layer's stable id, which never changes. */
  readonly id: string;
  /** The layer's name. */
  readonly name: string;
  /** What the layer holds. */
  readonly kind: MapLayerKind;
}

/** What another module learns about one map: its document, its grid and its layers. */
export interface MapSummary {
  /** The map document's id. */
  readonly id: string;
  /** The document's name. */
  readonly name: string;
  /** The orientation. */
  readonly orientation: MapOrientation;
  /** The columns; meaningless for an infinite map. */
  readonly width: number;
  /** The rows; meaningless for an infinite map. */
  readonly height: number;
  /** The width of a grid cell in pixels. */
  readonly tileWidth: number;
  /** The height of a grid cell in pixels. */
  readonly tileHeight: number;
  /** Whether the map has no fixed size. */
  readonly infinite: boolean;
  /** The layers, each group before its layers, in drawing order from the bottom. */
  readonly layers: readonly MapLayerSummary[];
  /**
   * The map's own properties by name, each value as the text Tiled writes; a class or list property has an empty
   * text. An engine module reads its map settings here, such as the colors of the time of day.
   */
  readonly properties: Readonly<Record<string, string>>;
}

/** A cell of a map's grid, by column and row as Tiled numbers them for the map's orientation. */
export interface CellPoint {
  /** The column; negative on an infinite map left of its origin. */
  readonly x: number;
  /** The row; negative on an infinite map above its origin. */
  readonly y: number;
}

/** A rectangle of cells: its first column and row and its size in cells. */
export interface CellRect {
  /** The first column, an integer. */
  readonly x: number;
  /** The first row, an integer. */
  readonly y: number;
  /** The columns, an integer of at least 1. */
  readonly width: number;
  /** The rows, an integer of at least 1. */
  readonly height: number;
}

/** A reference to a file of the project, as a property of the `file` type may hold it. */
export interface MapFileRef {
  /** The file id. */
  readonly asset: string;
  /** The revision it is pinned to; absent to follow the current one. */
  readonly revision?: number;
}

/** A custom property of an object, as Tiled defines it. */
export interface MapProperty {
  /** The name; empty for an item of a list. */
  readonly name: string;
  /** Tiled's type: `string`, `int`, `float`, `bool`, `color`, `file`, `object`, `class` or `list`. */
  readonly type: string;
  /** The project type the value is an instance of, or `null` for none. */
  readonly propertyType: string | null;
  /** The value as Tiled writes it; empty for classes and lists. */
  readonly value: string;
  /** The members of a class value. */
  readonly members: readonly MapProperty[];
  /** The items of a list value. */
  readonly items: readonly MapProperty[];
  /** The file a `file` property names in the project, or `null`. */
  readonly file: MapFileRef | null;
  /** The id of the document a property names, or `null`. */
  readonly document: string | null;
}

/** The text of a text object and how it is set. */
export interface MapText {
  /** The text. */
  readonly text: string;
  /** The font family, or `null` for Tiled's default. */
  readonly fontFamily: string | null;
  /** The size in pixels, or `null` for Tiled's default of 16. */
  readonly pixelSize: number | null;
  /** Whether the text wraps within the object's width. */
  readonly wrap: boolean;
  /** The color as Tiled writes it, `#AARRGGBB` or `#RRGGBB`, or `null` for black. */
  readonly color: string | null;
  /** Whether it is bold. */
  readonly bold: boolean;
  /** Whether it is italic. */
  readonly italic: boolean;
  /** Whether it is underlined. */
  readonly underline: boolean;
  /** Whether it is struck out. */
  readonly strikeout: boolean;
  /** Whether kerning is used. */
  readonly kerning: boolean;
  /** The horizontal alignment, `left`, `center`, `right` or `justify`, or `null` for left. */
  readonly hAlign: string | null;
  /** The vertical alignment, `top`, `center` or `bottom`, or `null` for top. */
  readonly vAlign: string | null;
}

/** The shape of an object. */
export type MapObjectShape = "rectangle" | "ellipse" | "point" | "polygon" | "polyline" | "text" | "capsule";

/**
 * One object of an object layer, as stored, with Tiled's defaults filled in.
 *
 * @remarks
 * Positions and sizes are in pixels; on an isometric map Tiled measures the position along the grid's axes, in
 * multiples of the tile height. The data other modules keep on an object is not part of the browser's answer, since a
 * browser service does not know which module asks; a module reads its own through the server's service.
 */
export interface MapObject {
  /** The horizontal position. */
  readonly x: number;
  /** The vertical position. */
  readonly y: number;
  /** The id Tiled gives the object, unique in its map; 0 for an object Tiled has not numbered. */
  readonly tmxId: number;
  /** The object's place in its layer, compared as text. */
  readonly order: string;
  /** The name; empty for none. */
  readonly name: string;
  /** The class, which Tiled writes as `type` or `class`; empty for none. */
  readonly type: string;
  /** The shape. */
  readonly shape: MapObjectShape;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
  /** The rotation in degrees, clockwise around the position. */
  readonly rotation: number;
  /** The tile of a tile object with its flip bits, as an unsigned 32-bit number; 0 for none. */
  readonly gid: number;
  /** Whether the object is shown. */
  readonly visible: boolean;
  /** The opacity from 0 to 1. */
  readonly opacity: number;
  /** The path of the template the object is an instance of, as written, or `null` for none. */
  readonly template: string | null;
  /** The points of a polygon or polyline, relative to the position. */
  readonly points: readonly { readonly x: number; readonly y: number }[];
  /** The text of a text object, or `null`. */
  readonly text: MapText | null;
  /** The custom properties, in order. */
  readonly properties: readonly MapProperty[];
}

/**
 * The cells of one tile or data layer in an area.
 *
 * @remarks
 * A tile layer's cell is a Tiled gid with its flip bits, a data layer's the value it holds; 0 is empty. The cell at
 * column `x` and row `y` is `values[(y - area.y) * area.width + (x - area.x)]`. Each answer has arrays of its own.
 */
export interface MapCells {
  /** The layer's stable id. */
  readonly layer: string;
  /** The layer's kind. */
  readonly kind: "tiles" | "data";
  /** The area. */
  readonly area: CellRect;
  /** The cells row by row, as unsigned 32-bit values. */
  readonly values: Uint32Array;
}

/** An object of an area. */
export interface PlacedObject {
  /** The stable id of its object layer. */
  readonly layer: string;
  /** Its stable id, unique in its layer. */
  readonly id: string;
  /** The object. */
  readonly object: MapObject;
  /** The cell under its position, for the map's orientation. */
  readonly cell: CellPoint;
}

/** An area of a map: the cells of its tile and data layers and the objects whose position lies in it. */
export interface MapRegion {
  /** The map document's id. */
  readonly map: string;
  /** The area. */
  readonly area: CellRect;
  /** The tile and data layers, in the map's order from the bottom, those inside groups included. */
  readonly layers: readonly MapCells[];
  /**
   * The objects whose position's cell lies in the area, by layer in the map's order, then in the order the layer
   * keeps them (their order key, then their id).
   */
  readonly objects: readonly PlacedObject[];
}

/**
 * The maps of a project as another module's code reads them in the browser: the service `core.map/maps@1`, version
 * 1.1.
 *
 * @remarks
 * Every answer covers only the maps the person signed in may see; a map in a hidden folder is answered exactly as one
 * that does not exist. A question the service cannot answer, such as an area that is too large or a cell given in
 * fractions, answers `null` rather than failing, since a failure would be blamed on the Map module. Ask again after
 * `subscribe` says the project's documents changed.
 *
 * The browser's service answers from a map's head and from the chunks and buckets a question touches, never from a
 * whole map. It offers which maps there are, one cell, and an area's cells and objects. Locations, walkability,
 * routes and problems need whole maps or what other modules contribute in Java; the server's service answers them.
 *
 * @example
 * ```ts
 * const maps = useService("core.map/maps@1", "^1.1");
 * useEffect(() => {
 *   if (maps === null) return;
 *   let live = true;
 *   const read = (): void => void maps.region(mapId, { x: 0, y: 0, width: 16, height: 16 }).then((region) => {
 *     if (live && region !== null) setDoors(region.objects.filter((placed) => placed.object.type === "door"));
 *   });
 *   read();
 *   const stop = maps.subscribe(read);
 *   return () => { live = false; stop(); };
 * }, [maps, mapId]);
 * ```
 */
export interface Maps {
  /**
   * Returns every map of the project the person may see.
   *
   * @returns the maps, sorted by name, then by id
   */
  readonly maps: () => Promise<readonly MapSummary[]>;
  /**
   * Returns one map.
   *
   * @param id - the map document's id
   * @returns the map, or `null` if there is none with this id or the person may not see it
   */
  readonly map: (id: string) => Promise<MapSummary | null>;
  /**
   * Returns one cell of a tile or data layer.
   *
   * @param map - the map document's id
   * @param layer - the layer's stable id
   * @param x - the column, an integer
   * @param y - the row, an integer
   * @returns the cell as an unsigned 32-bit value, 0 for an empty cell; `null` if the map does not exist, the person
   *   may not see it, it has no tile or data layer of this id, or a coordinate is no integer of 32 bits
   */
  readonly cell: (map: string, layer: string, x: number, y: number) => Promise<number | null>;
  /**
   * Returns an area of a map: the cells of its tile and data layers and the objects whose position lies in it.
   *
   * @remarks
   * The area is read in as few requests as the chunks and buckets it touches allow; a change saved while they are
   * read may show in some of them and not in others.
   *
   * @param map - the map document's id
   * @param area - the area, at most 1,048,576 cells
   * @returns the region, or `null` if the map does not exist, the person may not see it, the area is no rectangle of
   *   whole cells, holds more than 1,048,576 cells, or touches more than 65,536
   *   chunks and buckets
   */
  readonly region: (map: string, area: CellRect) => Promise<MapRegion | null>;
  /**
   * Listens for changes of the project's documents, maps included.
   *
   * @param listener - called after a document was added, changed or removed
   * @returns a function that stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

/**
 * A location: an object of a map, as a module stores it in its own documents.
 *
 * @remarks
 * The JSON form of the server's `LocationRef`, so a module stores the value as it is and its Java side reads it with
 * `LocationRef.CODEC`; the server's reference index then lists the module's document under "Used in" of the object,
 * and refuses to delete an object other documents point at. A location is an object with a name, or of a kind whose
 * declaration says it is one.
 *
 * @example
 * ```ts
 * const door: LocationRef = { map: { document: "019a…" }, object: "019b…" };
 * ```
 */
export interface LocationRef {
  /** The map document. */
  readonly map: {
    /** The map document's id. */
    readonly document: string;
  };
  /** The object's stable id. */
  readonly object: string;
}

/** The value of a contributed view setting: on or off for a switch, the chosen value for a choice. */
export type MapSettingValue = boolean | string;
