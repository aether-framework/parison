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
 * The geometry of marking terrains on a tile: which corner or edge a point of the tile names, and the shapes the
 * marks are drawn as.
 *
 * @remarks
 * Places are the indexes of Tiled's wang id: 0 the top edge, then clockwise, odd indexes corners. A corner set marks
 * the four quarters of a tile, an edge set the four triangles toward its edges, and a mixed set a three by three grid
 * whose corners and edge middles are the places and whose middle names none.
 *
 * @packageDocumentation
 */

import { placesOf } from "../edits.ts";
import type { WangSetType } from "../edits.ts";

/**
 * Returns the place of a tile a point names for a kind of terrain set.
 *
 * @param type - the kind of set
 * @param x - where across the tile, 0 to 1
 * @param y - where down the tile, 0 to 1
 * @returns the place's index in a wang id, or `null` for the middle of a mixed set's tile
 */
export function placeAt(type: WangSetType, x: number, y: number): number | null {
  const left = x < 0.5;
  const top = y < 0.5;
  if (type === "corner") {
    return top ? (left ? 7 : 1) : left ? 5 : 3;
  }
  if (type === "edge") {
    const side = Math.min(x, 1 - x);
    if (y <= side) {
      return 0;
    }
    if (1 - y <= side) {
      return 4;
    }
    return left ? 6 : 2;
  }
  const column = x < 1 / 3 ? 0 : x < 2 / 3 ? 1 : 2;
  const row = y < 1 / 3 ? 0 : y < 2 / 3 ? 1 : 2;
  const grid: readonly (readonly (number | null)[])[] = [
    [7, 0, 1],
    [6, null, 2],
    [5, 4, 3],
  ];
  return grid[row]?.[column] ?? null;
}

/**
 * Returns the marks of a whole tile with one terrain: every place of the set's kind.
 *
 * @param type - the kind of set
 * @param color - the terrain, or 0 to clear
 * @returns the eight terrains
 */
export function wholeTile(type: WangSetType, color: number): number[] {
  const places = placesOf(type);
  return [0, 1, 2, 3, 4, 5, 6, 7].map((place) => (places.includes(place) ? color : 0));
}

/**
 * Traces the shape of one place of a tile, in a unit tile from (0, 0) to (1, 1), as the palette and the patterns draw
 * its mark.
 *
 * @param path - receives the shape
 * @param type - the kind of set
 * @param place - the place's index in a wang id
 */
export function tracePlace(path: { moveTo(x: number, y: number): void; lineTo(x: number, y: number): void; closePath(): void }, type: WangSetType, place: number): void {
  const polygon = (points: readonly (readonly [number, number])[]): void => {
    points.forEach(([x, y], index) => (index === 0 ? path.moveTo(x, y) : path.lineTo(x, y)));
    path.closePath();
  };
  const third = 1 / 3;
  if (type === "corner") {
    const quarters: Readonly<Record<number, readonly (readonly [number, number])[]>> = {
      7: [[0, 0], [0.5, 0], [0.5, 0.5], [0, 0.5]],
      1: [[0.5, 0], [1, 0], [1, 0.5], [0.5, 0.5]],
      3: [[0.5, 0.5], [1, 0.5], [1, 1], [0.5, 1]],
      5: [[0, 0.5], [0.5, 0.5], [0.5, 1], [0, 1]],
    };
    polygon(quarters[place] ?? []);
    return;
  }
  if (type === "edge") {
    const triangles: Readonly<Record<number, readonly (readonly [number, number])[]>> = {
      0: [[0, 0], [1, 0], [0.5, 0.5]],
      2: [[1, 0], [1, 1], [0.5, 0.5]],
      4: [[1, 1], [0, 1], [0.5, 0.5]],
      6: [[0, 1], [0, 0], [0.5, 0.5]],
    };
    polygon(triangles[place] ?? []);
    return;
  }
  const cells: Readonly<Record<number, readonly [number, number]>> = { 7: [0, 0], 0: [1, 0], 1: [2, 0], 2: [2, 1], 3: [2, 2], 4: [1, 2], 5: [0, 2], 6: [0, 1] };
  const cell = cells[place];
  if (cell !== undefined) {
    const [column, row] = cell;
    polygon([
      [column * third, row * third],
      [(column + 1) * third, row * third],
      [(column + 1) * third, (row + 1) * third],
      [column * third, (row + 1) * third],
    ]);
  }
}

/**
 * Returns the places of a kind of set in reading order, top left first, as people scan a tile.
 *
 * @param type - the kind of set
 * @returns the places' indexes in a wang id
 */
export function placesInReadingOrder(type: WangSetType): readonly number[] {
  return type === "corner" ? [7, 1, 5, 3] : type === "edge" ? [0, 6, 2, 4] : [7, 0, 1, 6, 2, 5, 4, 3];
}

/**
 * Draws the terrains marked on a tile: each marked place filled with its terrain's color, half see-through so the
 * tile stays visible, and outlined.
 *
 * @param context - the context, with the transform of the palette
 * @param box - the tile's place, in the context's units
 * @param type - the kind of set
 * @param ids - the eight terrains of the tile
 * @param colors - the color of each terrain, from terrain 1
 * @param lineWidth - the outline's width in the context's units
 */
export function drawMarks(
  context: CanvasRenderingContext2D,
  box: { readonly x: number; readonly y: number; readonly width: number; readonly height: number },
  type: WangSetType,
  ids: readonly number[],
  colors: readonly string[],
  lineWidth: number,
): void {
  for (const place of placesOf(type)) {
    const color = colors[(ids[place] ?? 0) - 1];
    if (color === undefined) {
      continue;
    }
    context.save();
    context.translate(box.x, box.y);
    context.scale(box.width, box.height);
    context.beginPath();
    tracePlace(context, type, place);
    context.restore();
    context.globalAlpha = 0.35;
    context.fillStyle = color;
    context.fill();
    context.globalAlpha = 1;
    context.lineWidth = lineWidth;
    context.strokeStyle = color;
    context.stroke();
  }
}

/**
 * Turns Tiled's color text (`#rrggbb` or `#aarrggbb`) into one the canvas and CSS take.
 *
 * @param color - the color as stored
 * @returns the color, or a neutral gray for text that is no color
 */
export function terrainColor(color: unknown): string {
  if (typeof color !== "string") {
    return "#808080";
  }
  if (/^#[0-9a-fA-F]{6}$/.test(color)) {
    return color;
  }
  if (/^#[0-9a-fA-F]{8}$/.test(color)) {
    return `#${color.slice(3)}`;
  }
  return "#808080";
}

/**
 * Which terrain of a set a choice or a drag's mark means, kept apart from its number: removing or adding a terrain
 * renumbers the ones after it, while the person still means the same terrain.
 *
 * @remarks
 * Terrains have no identity in Tiled's file, so the key remembers what made the terrain recognizable when it was
 * taken: its name and color, how many terrains the set had, and whether its look was unique. A key that cannot be
 * told apart from another terrain any more is not followed; see {@link findTerrain}.
 */
export interface TerrainKey {
  /** The terrain's number when the key was taken, from 1. */
  readonly number: number;
  /** Its name when the key was taken. */
  readonly name: string;
  /** Its color when the key was taken, as a CSS color. */
  readonly color: string;
  /** How many terrains the set had when the key was taken. */
  readonly size: number;
  /** Whether another terrain of the set had the same name and color when the key was taken. */
  readonly twin: boolean;
  /** Whether no other terrain of the set had its color when the key was taken. */
  readonly uniqueColor: boolean;
  /** Whether no other terrain of the set had its name when the key was taken. */
  readonly uniqueName: boolean;
}

/** The terrains of a set as the keys see them: names and colors, from terrain 1. */
type TerrainLooks = { readonly names: readonly string[]; readonly colors: readonly string[] };

/**
 * Takes the key of a terrain of a set.
 *
 * @param set - the set's terrain names and colors, from terrain 1
 * @param number - the terrain's number, from 1
 * @returns the key, or `null` when the set has no such terrain
 */
export function terrainKeyOf(set: TerrainLooks, number: number): TerrainKey | null {
  const name = set.names[number - 1];
  const color = set.colors[number - 1];
  if (name === undefined || color === undefined) {
    return null;
  }
  const others = set.names.map((_, index) => index).filter((index) => index !== number - 1);
  return {
    number,
    name,
    color,
    size: set.names.length,
    twin: others.some((index) => set.names[index] === name && set.colors[index] === color),
    uniqueColor: !others.some((index) => set.colors[index] === color),
    uniqueName: !others.some((index) => set.names[index] === name),
  };
}

/**
 * Takes the key of a terrain about to be added to a set, before the set holds it.
 *
 * @param set - the set's terrain names and colors before the terrain is added
 * @param name - the new terrain's name
 * @param color - its color, as a CSS color
 * @returns the key
 */
export function newTerrainKey(set: TerrainLooks, name: string, color: string): TerrainKey {
  return terrainKeyOf({ names: [...set.names, name], colors: [...set.colors, color] }, set.names.length + 1) as TerrainKey;
}

/**
 * Finds the terrain a key means in a set as it is now.
 *
 * @remarks
 * - A set with as many terrains as when the key was taken, and the key's name and color at its number, still has it.
 * - Otherwise the one terrain with the key's name and color is it, wherever removals or additions moved it. A key
 *   that had a twin (another terrain with the same name and color), or that now matches several terrains, cannot be
 *   told apart and is not followed.
 * - In a set of the same size, a terrain at the key's number that kept either its name or its color was renamed or
 *   recolored in place.
 * - A terrain that moved and was then renamed or recolored is followed only by a color, or else a name, that was
 *   unique when the key was taken and is unique now.
 * - Anything else means the terrain is gone; a drag drops its marks then and says so, rather than marking a terrain
 *   the person did not choose.
 *
 * @param set - the set's terrain names and colors, from terrain 1
 * @param key - the key
 * @returns the terrain's number now, from 1, or `null` when it is gone or cannot be told apart
 */
export function findTerrain(set: TerrainLooks, key: TerrainKey): number | null {
  const at = key.number - 1;
  const sameSize = set.names.length === key.size;
  if (sameSize && set.names[at] === key.name && set.colors[at] === key.color) {
    return key.number;
  }
  const indices = set.names.map((_, index) => index);
  const exact = indices.filter((index) => set.names[index] === key.name && set.colors[index] === key.color);
  if (exact.length > 0) {
    return key.twin || exact.length > 1 ? null : (exact[0] as number) + 1;
  }
  if (sameSize && at < set.names.length && (set.names[at] === key.name || set.colors[at] === key.color)) {
    return key.number;
  }
  if (key.uniqueColor) {
    const byColor = indices.filter((index) => set.colors[index] === key.color);
    if (byColor.length === 1) {
      return (byColor[0] as number) + 1;
    }
  }
  if (key.uniqueName) {
    const byName = indices.filter((index) => set.names[index] === key.name);
    if (byName.length === 1) {
      return (byName[0] as number) + 1;
    }
  }
  return null;
}
