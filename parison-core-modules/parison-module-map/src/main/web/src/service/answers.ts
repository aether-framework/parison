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
 * The answers of the browser's `core.map/maps@1`: computed from map heads and from the chunks and buckets a question
 * touches, read through the service's context.
 *
 * @remarks
 * Loaded when another module first asks the service, so the module's entry stays small.
 *
 * @packageDocumentation
 */

import { decodeGridChunk, GRID_CHUNK_SIZE, gridChunkKey, isLayerId, OBJECT_BUCKET_SIZE, objectBucketKey, PART_LIMITS } from "@parison/module-sdk";
import type { PartRead, ServiceContext } from "@parison/module-sdk";

import { MAP } from "../documents.ts";
import { readHead, walkLayers } from "../model/head.ts";
import type { LayerJson, MapHeadJson } from "../model/head.ts";
import { gridShapeOf } from "../model/scene.ts";
import { applyAffine, MapGeometry } from "../render/orientation.ts";
import {
  MAX_REGION_CELLS,
  MAX_REGION_PARTS,
  type CellPoint,
  type CellRect,
  type MapCells,
  type MapFileRef,
  type MapObject,
  type MapObjectShape,
  type MapProperty,
  type MapRegion,
  type MapSummary,
  type MapText,
  type PlacedObject,
} from "./maps.ts";

/** The part name of tile layers' chunks. */
const TILES = "tiles";

/** The part name of data layers' chunks. */
const DATA = "data";

/** The part name of object layers' buckets. */
const OBJECTS = "objects";

/** The smallest and largest value of a 32-bit cell coordinate. */
const INT_MIN = -(2 ** 31);

/** The largest value of a 32-bit cell coordinate. */
const INT_MAX = 2 ** 31 - 1;

/** The largest chunk or bucket coordinate a part key can carry: eight digits. */
const KEY_COORDINATE_MAX = 99_999_999;

/** How many reads of parts one answer runs at once. */
const PARALLEL_READS = 4;

/** The shapes by the names the server writes. */
const SHAPES: ReadonlySet<string> = new Set(["rectangle", "ellipse", "point", "polygon", "polyline", "text", "capsule"]);

/** A JSON object. */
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
 * Returns a value as a string, or `null` when it is none.
 *
 * @param value - the value
 * @returns the string, or `null`
 */
function optionalText(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}

/**
 * Tells whether a number is an integer cell coordinate of 32 bits.
 *
 * @param value - the number
 * @returns `true` for an integer from -2^31 to 2^31 - 1
 */
function isCoordinate(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= INT_MIN && value <= INT_MAX;
}

/**
 * Returns the chunk of a cell coordinate.
 *
 * @param coordinate - a column or row
 * @returns the chunk's column or row
 */
function chunkOf(coordinate: number): number {
  return Math.floor(coordinate / GRID_CHUNK_SIZE);
}

/**
 * Returns the index of a cell within its chunk.
 *
 * @param x - the column
 * @param y - the row
 * @returns the index, row by row
 */
function indexInChunk(x: number, y: number): number {
  const column = ((x % GRID_CHUNK_SIZE) + GRID_CHUNK_SIZE) % GRID_CHUNK_SIZE;
  const row = ((y % GRID_CHUNK_SIZE) + GRID_CHUNK_SIZE) % GRID_CHUNK_SIZE;
  return row * GRID_CHUNK_SIZE + column;
}

/**
 * Turns a map's head into its summary.
 *
 * @param id - the map document's id
 * @param name - the document's name
 * @param head - the head
 * @returns the summary
 */
export function summaryOf(id: string, name: string, head: MapHeadJson): MapSummary {
  return Object.freeze({
    id,
    name,
    orientation: head.orientation,
    width: head.width,
    height: head.height,
    tileWidth: head.tileWidth,
    tileHeight: head.tileHeight,
    infinite: head.infinite,
    layers: Object.freeze(walkLayers(head.layers).map(({ layer }) => Object.freeze({ id: layer.id, name: layer.name, kind: layer.kind }))),
    properties: Object.freeze(Object.fromEntries(head.properties.map((property) => [property.name, property.value]))),
  });
}

/**
 * Reads a map's head and its summary's name, without any part.
 *
 * @param context - the service's context
 * @param map - the map document's id
 * @returns the name and the head, or `null` when the map cannot be read
 * @throws Error, as a rejected promise, when the read fails or the head is no map head
 */
async function headOf(context: ServiceContext, map: string): Promise<{ readonly name: string; readonly head: MapHeadJson } | null> {
  if (typeof map !== "string" || map === "") {
    return null;
  }
  const read = await context.parts(MAP, map, { keys: [], head: true });
  if (read === null) {
    return null;
  }
  const head = readHead(read.head?.content);
  if (head === null) {
    throw new Error(`The head of map ${map} is no map head`);
  }
  return { name: read.summary.name, head };
}

/**
 * Lists the maps the person sees.
 *
 * @param context - the service's context
 * @returns the maps, sorted by name, then by id
 */
export async function mapsOf(context: ServiceContext): Promise<readonly MapSummary[]> {
  const documents = await context.documents(MAP);
  const maps: MapSummary[] = [];
  for (const document of documents) {
    const head = readHead(object(document.content).head);
    if (head !== null) {
      maps.push(summaryOf(document.id, document.name, head));
    }
  }
  return Object.freeze(maps);
}

/**
 * Describes one map.
 *
 * @param context - the service's context
 * @param id - the map document's id
 * @returns the map, or `null` when the person cannot read it
 */
export async function mapOf(context: ServiceContext, id: string): Promise<MapSummary | null> {
  const found = await headOf(context, id);
  return found === null ? null : summaryOf(id, found.name, found.head);
}

/**
 * Reads parts of a map, in as few requests as the keys allow, asking again for those a read left out.
 *
 * @param context - the service's context
 * @param map - the map document's id
 * @param keys - the keys
 * @returns the parts that exist, by key, or `null` when the map cannot be read
 * @throws Error, as a rejected promise, when a read fails or makes no progress
 */
async function partsOf(context: ServiceContext, map: string, keys: readonly string[]): Promise<Map<string, PartRead> | null> {
  const found = new Map<string, PartRead>();
  const pending: string[][] = [];
  for (let start = 0; start < keys.length; start += PART_LIMITS.maxKeysPerRead) {
    pending.push(keys.slice(start, start + PART_LIMITS.maxKeysPerRead));
  }
  let missing = false;
  const work = async (): Promise<void> => {
    for (let batch = pending.shift(); batch !== undefined && !missing; batch = pending.shift()) {
      const read = await context.parts(MAP, map, { keys: batch, head: false });
      if (read === null) {
        missing = true;
        return;
      }
      for (const part of read.parts) {
        found.set(part.key, part);
      }
      if (read.omitted.length > 0) {
        if (read.parts.length === 0 && read.absent.length === 0) {
          throw new Error(`A read of map ${map} returned none of ${read.omitted.length} parts`);
        }
        pending.push([...read.omitted]);
      }
    }
  };
  await Promise.all(Array.from({ length: Math.min(PARALLEL_READS, pending.length) }, work));
  return missing ? null : found;
}

/**
 * Reads one cell of a tile or data layer.
 *
 * @param context - the service's context
 * @param map - the map document's id
 * @param layer - the layer's stable id
 * @param x - the column
 * @param y - the row
 * @returns the cell, or `null` when it cannot be answered
 */
export async function cellOf(context: ServiceContext, map: string, layer: string, x: number, y: number): Promise<number | null> {
  if (typeof map !== "string" || map === "" || typeof layer !== "string" || !isLayerId(layer) || !isCoordinate(x) || !isCoordinate(y)) {
    return null;
  }
  const keys = [gridChunkKey(TILES, layer, chunkOf(x), chunkOf(y)), gridChunkKey(DATA, layer, chunkOf(x), chunkOf(y))];
  const read = await context.parts(MAP, map, { keys, head: true });
  if (read === null) {
    return null;
  }
  const head = readHead(read.head?.content);
  if (head === null) {
    throw new Error(`The head of map ${map} is no map head`);
  }
  const kind = walkLayers(head.layers).find((entry) => entry.layer.id === layer)?.layer.kind;
  if (kind !== "tiles" && kind !== "data") {
    return null;
  }
  const key = kind === "tiles" ? keys[0] : keys[1];
  let part = read.parts.find((entry) => entry.key === key);
  if (part === undefined && key !== undefined && read.omitted.includes(key)) {
    part = (await partsOf(context, map, [key]))?.get(key);
  }
  return part === undefined ? 0 : (decodeGridChunk(String(object(part.content).cells)).at(indexInChunk(x, y)) ?? 0);
}

/**
 * Tells whether a value is an area the service answers: integer coordinates, a size of at least one cell, within
 * 32-bit coordinates and {@link MAX_REGION_CELLS}.
 *
 * @param area - the value
 * @returns `true` for such an area
 */
function isArea(area: unknown): area is CellRect {
  const rect = object(area);
  return isCoordinate(rect.x) && isCoordinate(rect.y) && isCoordinate(rect.width) && isCoordinate(rect.height)
    && rect.width >= 1 && rect.height >= 1
    && rect.x + rect.width - 1 <= INT_MAX && rect.y + rect.height - 1 <= INT_MAX
    && rect.width * rect.height <= MAX_REGION_CELLS;
}

/**
 * Returns the range of object buckets that can hold an object whose position's cell lies in an area.
 *
 * @param geometry - the map's geometry
 * @param area - the area
 * @returns the inclusive range of bucket columns and rows
 */
function bucketRange(geometry: MapGeometry, area: CellRect): { readonly x0: number; readonly y0: number; readonly x1: number; readonly y1: number } {
  if (geometry.orientation === "orthogonal" || geometry.orientation === "isometric") {
    // An object lies on a cell of the area exactly when its position lies in the area's rectangle, right and bottom
    // edges excluded. Tiled measures an isometric map's objects along the grid's axes, a cell height per cell.
    const width = geometry.orientation === "isometric" ? geometry.cellHeight : geometry.cellWidth;
    const height = geometry.cellHeight;
    return {
      x0: Math.floor((area.x * width) / OBJECT_BUCKET_SIZE),
      y0: Math.floor((area.y * height) / OBJECT_BUCKET_SIZE),
      x1: Math.ceil(((area.x + area.width) * width) / OBJECT_BUCKET_SIZE) - 1,
      y1: Math.ceil(((area.y + area.height) * height) / OBJECT_BUCKET_SIZE) - 1,
    };
  }
  // A staggered or hexagonal cell's outline reaches into its neighbors' rectangles; one cell around covers it.
  const first = geometry.cellOrigin(area.x - 1, area.y - 1);
  const last = geometry.cellRect(area.x + area.width, area.y + area.height);
  return {
    x0: Math.floor(first.x / OBJECT_BUCKET_SIZE),
    y0: Math.floor(first.y / OBJECT_BUCKET_SIZE),
    x1: Math.floor((last.x + last.width) / OBJECT_BUCKET_SIZE),
    y1: Math.floor((last.y + last.height) / OBJECT_BUCKET_SIZE),
  };
}

/**
 * Reads a file reference.
 *
 * @param value - the encoded reference
 * @returns the reference, or `null`
 */
function fileRefOf(value: unknown): MapFileRef | null {
  const json = object(value);
  if (typeof json.asset !== "string") {
    return null;
  }
  return Object.freeze(typeof json.revision === "number" ? { asset: json.asset, revision: json.revision } : { asset: json.asset });
}

/**
 * Reads custom properties as stored.
 *
 * @param value - the encoded list
 * @returns the properties
 */
function propertiesOf(value: unknown): readonly MapProperty[] {
  if (!Array.isArray(value)) {
    return Object.freeze([]);
  }
  return Object.freeze(value.map((entry: unknown): MapProperty => {
    const json = object(entry);
    const document = object(json.document).document;
    return Object.freeze({
      name: typeof json.name === "string" ? json.name : "",
      type: typeof json.type === "string" ? json.type : "string",
      propertyType: optionalText(json.propertyType),
      value: typeof json.value === "string" ? json.value : "",
      members: propertiesOf(json.members),
      items: propertiesOf(json.items),
      file: fileRefOf(json.file),
      document: typeof document === "string" ? document : null,
    });
  }));
}

/**
 * Reads the text of a text object as stored.
 *
 * @param value - the encoded text
 * @returns the text, or `null` when there is none
 */
function textOf(value: unknown): MapText | null {
  if (typeof value !== "object" || value === null) {
    return null;
  }
  const json = object(value);
  const pixelSize = json.pixelSize;
  return Object.freeze({
    text: typeof json.text === "string" ? json.text : "",
    fontFamily: optionalText(json.fontFamily),
    pixelSize: typeof pixelSize === "number" && Number.isFinite(pixelSize) ? pixelSize : null,
    wrap: json.wrap === true,
    color: optionalText(json.color),
    bold: json.bold === true,
    italic: json.italic === true,
    underline: json.underline === true,
    strikeout: json.strikeout === true,
    kerning: json.kerning !== false,
    hAlign: optionalText(json.hAlign),
    vAlign: optionalText(json.vAlign),
  });
}

/**
 * Reads an object as its bucket stores it, filling in Tiled's defaults.
 *
 * @param stored - the stored object
 * @returns the object
 */
export function mapObjectOf(stored: unknown): MapObject {
  const json = object(stored);
  const flat = Array.isArray(json.points) ? json.points.filter((value): value is number => typeof value === "number") : [];
  const points: { readonly x: number; readonly y: number }[] = [];
  for (let index = 0; index + 1 < flat.length; index += 2) {
    points.push(Object.freeze({ x: flat[index] as number, y: flat[index + 1] as number }));
  }
  const shape = typeof json.shape === "string" && SHAPES.has(json.shape) ? (json.shape as MapObjectShape) : "rectangle";
  return Object.freeze({
    x: number(json.x, 0),
    y: number(json.y, 0),
    tmxId: number(json.tmxId, 0),
    order: typeof json.order === "string" ? json.order : "",
    name: typeof json.name === "string" ? json.name : "",
    type: typeof json.type === "string" ? json.type : "",
    shape,
    width: number(json.width, 0),
    height: number(json.height, 0),
    rotation: number(json.rotation, 0),
    gid: number(json.gid, 0) >>> 0,
    visible: json.visible !== false,
    opacity: number(json.opacity, 1),
    template: optionalText(json.template),
    points: Object.freeze(points),
    text: textOf(json.text),
    properties: propertiesOf(json.properties),
  });
}

/**
 * Compares two placed objects of one layer by the order the layer keeps them in.
 *
 * @param left - one object
 * @param right - the other
 * @returns a negative number, zero or a positive number
 */
function byLayerOrder(left: PlacedObject, right: PlacedObject): number {
  if (left.object.order !== right.object.order) {
    return left.object.order < right.object.order ? -1 : 1;
  }
  return left.id < right.id ? -1 : left.id > right.id ? 1 : 0;
}

/**
 * Reads an area of a map.
 *
 * @param context - the service's context
 * @param map - the map document's id
 * @param area - the area
 * @returns the region, or `null` when it cannot be answered
 */
export async function regionOf(context: ServiceContext, map: string, area: CellRect): Promise<MapRegion | null> {
  if (!isArea(area)) {
    return null;
  }
  const rect: CellRect = Object.freeze({ x: area.x, y: area.y, width: area.width, height: area.height });
  const found = await headOf(context, map);
  if (found === null) {
    return null;
  }
  const layers = walkLayers(found.head.layers).map((entry) => entry.layer);
  const grids = layers.filter((layer): layer is LayerJson & { readonly kind: "tiles" | "data" } => layer.kind === "tiles" || layer.kind === "data");
  const objectLayers = layers.filter((layer) => layer.kind === "objects");
  const geometry = new MapGeometry(gridShapeOf(found.head));
  const cx0 = chunkOf(rect.x);
  const cy0 = chunkOf(rect.y);
  const cx1 = chunkOf(rect.x + rect.width - 1);
  const cy1 = chunkOf(rect.y + rect.height - 1);
  const buckets = bucketRange(geometry, rect);
  const bx0 = Math.max(buckets.x0, -KEY_COORDINATE_MAX);
  const by0 = Math.max(buckets.y0, -KEY_COORDINATE_MAX);
  const bx1 = Math.min(buckets.x1, KEY_COORDINATE_MAX);
  const by1 = Math.min(buckets.y1, KEY_COORDINATE_MAX);
  const chunkCount = (cx1 - cx0 + 1) * (cy1 - cy0 + 1) * grids.length;
  const bucketCount = bx1 < bx0 || by1 < by0 ? 0 : (bx1 - bx0 + 1) * (by1 - by0 + 1) * objectLayers.length;
  if (chunkCount + bucketCount > MAX_REGION_PARTS) {
    return null;
  }
  const keys: string[] = [];
  for (const layer of grids) {
    for (let cy = cy0; cy <= cy1; cy++) {
      for (let cx = cx0; cx <= cx1; cx++) {
        keys.push(gridChunkKey(layer.kind, layer.id, cx, cy));
      }
    }
  }
  if (bucketCount > 0) {
    for (const layer of objectLayers) {
      for (let by = by0; by <= by1; by++) {
        for (let bx = bx0; bx <= bx1; bx++) {
          keys.push(objectBucketKey(OBJECTS, layer.id, bx, by));
        }
      }
    }
  }
  const parts = await partsOf(context, map, keys);
  if (parts === null) {
    return null;
  }
  const cells: MapCells[] = grids.map((layer) => {
    const values = new Uint32Array(rect.width * rect.height);
    for (let cy = cy0; cy <= cy1; cy++) {
      for (let cx = cx0; cx <= cx1; cx++) {
        const part = parts.get(gridChunkKey(layer.kind, layer.id, cx, cy));
        if (part === undefined) {
          continue;
        }
        const chunk = decodeGridChunk(String(object(part.content).cells));
        const fromX = Math.max(rect.x, cx * GRID_CHUNK_SIZE);
        const toX = Math.min(rect.x + rect.width, (cx + 1) * GRID_CHUNK_SIZE);
        const fromY = Math.max(rect.y, cy * GRID_CHUNK_SIZE);
        const toY = Math.min(rect.y + rect.height, (cy + 1) * GRID_CHUNK_SIZE);
        for (let y = fromY; y < toY; y++) {
          const row = (y - rect.y) * rect.width;
          for (let x = fromX; x < toX; x++) {
            values[row + (x - rect.x)] = chunk[indexInChunk(x, y)] ?? 0;
          }
        }
      }
    }
    return Object.freeze({ layer: layer.id, kind: layer.kind, area: rect, values });
  });
  const matrix = geometry.objectMatrix();
  const objects: PlacedObject[] = [];
  if (bucketCount > 0) {
    for (const layer of objectLayers) {
      const placed: PlacedObject[] = [];
      for (let by = by0; by <= by1; by++) {
        for (let bx = bx0; bx <= bx1; bx++) {
          const part = parts.get(objectBucketKey(OBJECTS, layer.id, bx, by));
          for (const [id, stored] of Object.entries(object(part?.content))) {
            const mapObject = mapObjectOf(stored);
            const cell = geometry.cellAt(applyAffine(matrix, { x: mapObject.x, y: mapObject.y }));
            if (cell.x >= rect.x && cell.y >= rect.y && cell.x < rect.x + rect.width && cell.y < rect.y + rect.height) {
              const at: CellPoint = Object.freeze({ x: cell.x, y: cell.y });
              placed.push(Object.freeze({ layer: layer.id, id, object: mapObject, cell: at }));
            }
          }
        }
      }
      objects.push(...placed.sort(byLayerOrder));
    }
  }
  return Object.freeze({ map, area: rect, layers: Object.freeze(cells), objects: Object.freeze(objects) });
}
