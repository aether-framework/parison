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
 * One level of a flow: things in layers, each below what leads to it, with room kept free for the lines between them.
 *
 * @remarks
 * A level measures `along` the direction of the flow and `across` it, so one algorithm serves both directions.
 *
 * Every thing hangs under the first of its sources in the layer before it, and a thing's branches stand next to each
 * other in the order of its links. Nothing is ever swapped to save a crossing. That is what keeps the shape: a new
 * last branch only moves things apart, it never reorders them.
 *
 * @packageDocumentation
 */

import { largest, smallest } from "./extremes.ts";
import { linksBy, walkLinks } from "./links.ts";
import type { Link } from "./links.ts";

/** A place or a size on a level. */
export interface Extent {
  /** Across the direction of the flow. */
  readonly across: number;
  /** Along the direction of the flow. */
  readonly along: number;
}

/** A thing to place: a node, or a group with everything in it. */
export interface Unit extends Extent {
  /** Its id, unique on its level. */
  readonly id: string;
}

/** A link between two things of a level. */
export interface LevelLink extends Link {
  /** The room its label takes; `null` without a label. */
  readonly label: Extent | null;
}

/** The distances of a level. */
export interface LevelGaps {
  /** Between two things side by side. */
  readonly across: number;
  /** Between two layers without labels. */
  readonly along: number;
}

/** The way of a link: the points it runs through and the middle of its label. */
export interface LevelRoute {
  /** The points, first the end at the source. */
  readonly points: readonly Extent[];
  /** The middle of the label; `null` without one. */
  readonly label: Extent | null;
}

/** A level with everything in its place; it begins at 0 in both directions. */
export interface Level extends Extent {
  /** The corner of every thing nearest to 0. */
  readonly places: ReadonlyMap<string, Extent>;
  /** The ways of the links that run with the flow. */
  readonly routes: ReadonlyMap<string, LevelRoute>;
  /** The links that jump back; they are drawn around the things. */
  readonly back: ReadonlySet<string>;
}

/** Something that takes room in a layer: a thing, or a link passing through. */
interface Item {
  /** The thing it is; `null` for a link passing through. */
  readonly unit: Unit | null;
  /** Its layer. */
  readonly layer: number;
  /** The room it takes across. */
  readonly across: number;
  /** What hangs under it, in order. */
  readonly below: Item[];
  /** Its middle, first against the item it hangs under, then on the level. */
  middle: number;
}

/** The room a link takes where it passes a layer. */
const PASSING = 20;

/** The most distance between two lines that leave or reach the same side of a thing. */
const PORTS = 28;

/** The part of a gap in which lines turn, before the labels and after them. */
const TURN = 34;

/** The distance between two rows of labels. */
const LABEL_GAP = 6;

/**
 * Finds the layer of every thing: one after the last of those that lead to it.
 *
 * @param order - the things so that every link leads to a later one
 * @param into - the links that reach each thing
 * @returns the layers, counted from 0
 */
function layersOf(order: readonly string[], into: ReadonlyMap<string, readonly Link[]>): ReadonlyMap<string, number> {
  const layers = new Map<string, number>();
  for (const id of order) layers.set(id, largest((into.get(id) ?? []).map((link) => (layers.get(link.from) ?? 0) + 1), 0));
  return layers;
}

/** The edges of things that hang under one another, layer by layer, the deepest layer first. */
interface Outline {
  /** The edge nearest to 0 of each layer, without {@link Outline.by}. */
  readonly left: number[];
  /** The other edge of each layer, without {@link Outline.by}. */
  readonly right: number[];
  /** How far all of it was moved. */
  by: number;
}

/**
 * Joins the outlines of two neighbors into the deeper one, so that a long chain costs no more than its length.
 *
 * @param first - the outline nearer to 0, changed
 * @param second - the outline after it, changed
 * @returns the outline of both, one of the two
 */
function joinOutlines(first: Outline, second: Outline): Outline {
  const [deep, flat, side] = first.left.length >= second.left.length ? [first, second, "right"] as const : [second, first, "left"] as const;
  const skip = deep.left.length - flat.left.length;
  flat[side].forEach((edge, layer) => { deep[side][skip + layer] = edge + flat.by - deep.by; });
  return deep;
}

/**
 * Places items that hang under one another: each in the middle above its own, neighbors as close as the gap allows.
 *
 * @param layers - the items of each layer
 * @param roots - the items nothing is above, in order
 * @param gap - the least room between two neighbors
 */
function spread(layers: readonly (readonly Item[])[], roots: readonly Item[], gap: number): void {
  /** The outline of everything under an item and itself, from its middle. */
  const outlines = new Map<Item, Outline>();
  /**
   * Puts items next to each other, about the middle of the first and the last one.
   *
   * @param items - the items, in order
   * @returns the outline of them together
   */
  const beside = (items: readonly Item[]): Outline => {
    let all: Outline | null = null;
    for (const item of items) {
      const own = outlines.get(item) ?? { left: [], right: [], by: 0 };
      let shift = all === null ? 0 : -Infinity;
      for (let up = 1; all !== null && up <= Math.min(all.right.length, own.left.length); up++) {
        shift = Math.max(shift, (all.right.at(-up) ?? 0) + all.by + gap - (own.left.at(-up) ?? 0) - own.by);
      }
      item.middle = shift;
      own.by += shift;
      all = all === null ? own : joinOutlines(all, own);
    }
    all ??= { left: [], right: [], by: 0 };
    const middle = ((items[0]?.middle ?? 0) + (items.at(-1)?.middle ?? 0)) / 2;
    for (const item of items) item.middle -= middle;
    all.by -= middle;
    return all;
  };
  for (const layer of [...layers].reverse()) {
    for (const item of layer) {
      const outline = beside(item.below);
      outline.left.push(-item.across / 2 - outline.by);
      outline.right.push(item.across / 2 - outline.by);
      outlines.set(item, outline);
    }
  }
  const whole = beside(roots);
  const start = -smallest(whole.left.map((left) => left + whole.by), 0);
  for (const root of roots) root.middle += start;
  for (const layer of layers) {
    for (const item of layer) for (const child of item.below) child.middle += item.middle;
  }
}

/**
 * Spreads the ends of lines over one side of a thing, in the order of where they go.
 *
 * @param links - the links at that side
 * @param middle - the middle of the thing
 * @param across - its room
 * @param toward - where the other end of a link lies
 * @returns the place of each link's end
 */
function ports(links: readonly LevelLink[], middle: number, across: number, toward: (link: LevelLink) => number): ReadonlyMap<string, number> {
  const sorted = links.map((link, index) => ({ id: link.id, index, to: toward(link) })).sort((a, b) => a.to - b.to || a.index - b.index);
  const step = Math.min(PORTS, Math.max(0, across - 24) / Math.max(1, sorted.length - 1));
  return new Map(sorted.map((link, index) => [link.id, middle + (index - (sorted.length - 1) / 2) * step] as const));
}

/**
 * Gives the labels between two layers rows in which none covers another.
 *
 * @param labels - the labels with their middles
 * @returns the row of each label, and the depth of each row
 */
function labelRows(labels: readonly { readonly id: string; readonly middle: number; readonly size: Extent }[]): { readonly rows: ReadonlyMap<string, number>; readonly depths: readonly number[] } {
  const ends: number[] = [];
  const depths: number[] = [];
  const rows = new Map<string, number>();
  for (const { id, middle, size } of [...labels].sort((a, b) => a.middle - b.middle)) {
    const free = ends.findIndex((end) => end + LABEL_GAP <= middle - size.across / 2);
    const row = free < 0 ? ends.length : free;
    ends[row] = middle + size.across / 2;
    depths[row] = Math.max(depths[row] ?? 0, size.along);
    rows.set(id, row);
  }
  return { rows, depths };
}

/**
 * Moves a level across, so that a label wider than what stands under it begins on the level too.
 *
 * @param places - the places, changed
 * @param routes - the ways, changed
 * @param by - how far
 */
function shift(places: Map<string, Extent>, routes: Map<string, LevelRoute>, by: number): void {
  const move = (extent: Extent): Extent => ({ across: extent.across + by, along: extent.along });
  for (const [id, place] of places) places.set(id, move(place));
  for (const [id, route] of routes) routes.set(id, { points: route.points.map(move), label: route.label === null ? null : move(route.label) });
}

/**
 * Places what no link reaches or leaves: in rows after everything else.
 *
 * @param units - the loose things
 * @param from - where they begin along the flow
 * @param room - how much room the rows may take across
 * @param gaps - the distances
 * @param places - takes their places
 * @returns the room the level takes with them
 */
function placeLoose(units: readonly Unit[], from: number, room: number, gaps: LevelGaps, places: Map<string, Extent>): Extent {
  let [across, along, deepest, widest] = [0, from, 0, 0];
  for (const unit of units) {
    if (across > 0 && across + unit.across > room) [across, along, deepest] = [0, along + deepest + gaps.across, 0];
    places.set(unit.id, { across, along });
    across += unit.across + gaps.across;
    widest = Math.max(widest, across - gaps.across);
    deepest = Math.max(deepest, unit.along);
  }
  return { across: widest, along: along + deepest };
}

/**
 * Places the things of one level and leads the links between them.
 *
 * @param units - the things, in reading order
 * @param links - the links between them
 * @param gaps - the distances
 * @returns the level
 */
export function layoutLevel(units: readonly Unit[], links: readonly LevelLink[], gaps: LevelGaps): Level {
  const byId = new Map(units.map((unit) => [unit.id, unit] as const));
  const { back, order } = walkLinks([...byId.keys()], links);
  const forward = links.filter((link) => !back.has(link.id));
  const [out, into] = [linksBy(forward, "from"), linksBy(forward, "to")];
  const linked = new Set(links.filter((link) => link.from !== link.to).flatMap((link) => [link.from, link.to]));
  const layerOf = layersOf(order, into);
  const layers: Item[][] = [];
  /**
   * Puts an item into its layer.
   *
   * @param item - the item
   * @returns the item
   */
  const add = (item: Item): Item => {
    (layers[item.layer] ??= []).push(item);
    return item;
  };
  const items = new Map<string, Item>();
  for (const unit of byId.values()) {
    if (linked.has(unit.id)) items.set(unit.id, add({ unit, layer: layerOf.get(unit.id) ?? 0, across: unit.across, below: [], middle: 0 }));
  }
  // Each thing hangs under its first source in the layer before; a longer link hangs free under its source.
  const hung = new Set<Item>();
  const passing = new Map<string, Item[]>();
  for (const [id, item] of items) {
    for (const link of out.get(id) ?? []) {
      const target = items.get(link.to);
      if (target === undefined) continue;
      if (target.layer === item.layer + 1) {
        if (!hung.has(target)) item.below.push(target);
        hung.add(target);
        continue;
      }
      const way: Item[] = [];
      let above = item;
      for (let layer = item.layer + 1; layer < target.layer; layer++) {
        const across = layer === item.layer + 1 ? Math.max(PASSING, link.label?.across ?? 0) : PASSING;
        const pass = add({ unit: null, layer, across, below: [], middle: 0 });
        above.below.push(pass);
        way.push(pass);
        above = pass;
      }
      passing.set(link.id, way);
    }
  }
  spread(layers, [...items.values()].filter((item) => item.layer === 0), gaps.across);

  /**
   * Says where a link lies right before or after one of its ends.
   *
   * @param link - the link
   * @param end - the end
   * @returns the middle of what is there
   */
  const beside = (link: LevelLink, end: "from" | "to"): number => {
    const way = passing.get(link.id);
    return (end === "from" ? way?.[0] : way?.at(-1))?.middle ?? items.get(link[end === "from" ? "to" : "from"])?.middle ?? 0;
  };
  const leaves = new Map<string, number>();
  const arrives = new Map<string, number>();
  for (const [id, item] of items) {
    for (const [link, port] of ports(out.get(id) ?? [], item.middle, item.across, (link) => beside(link, "from"))) leaves.set(link, port);
    for (const [link, port] of ports(into.get(id) ?? [], item.middle, item.across, (link) => beside(link, "to"))) arrives.set(link, port);
  }

  const begins: number[] = [];
  const depths = layers.map((layer) => largest(layer.map((item) => item.unit?.along ?? 0), 0));
  const labels = new Map<string, Extent>();
  const turns: number[] = [];
  let along = 0;
  for (const [index, layer] of layers.entries()) {
    begins.push(along);
    const own = layer.flatMap((item) => (item.unit === null ? [] : out.get(item.unit.id) ?? []));
    const named = own.flatMap((link) => (link.label === null ? [] : [{ id: link.id, size: link.label, middle: passing.get(link.id)?.[0]?.middle ?? arrives.get(link.id) ?? 0 }]));
    const { rows, depths: rowDepths } = labelRows(named);
    const top = along + (depths[index] ?? 0) + TURN;
    const tops = rowDepths.map((_depth, row) => top + rowDepths.slice(0, row).reduce((sum, depth) => sum + depth + LABEL_GAP, 0));
    for (const { id, middle } of named) {
      const row = rows.get(id) ?? 0;
      labels.set(id, { across: middle, along: (tops[row] ?? top) + (rowDepths[row] ?? 0) / 2 });
    }
    turns.push(named.length === 0 ? Infinity : top);
    const deep = named.length === 0 ? gaps.along : TURN + rowDepths.reduce((sum, depth) => sum + depth + LABEL_GAP, 0) + gaps.across / 2;
    along += (depths[index] ?? 0) + Math.max(gaps.along, deep);
  }

  const places = new Map<string, Extent>();
  for (const [id, item] of items) places.set(id, { across: item.middle - item.across / 2, along: begins[item.layer] ?? 0 });
  const routes = new Map<string, LevelRoute>();
  for (const link of forward) {
    const [source, target] = [items.get(link.from), items.get(link.to)];
    if (source === undefined || target === undefined) continue;
    const end = arrives.get(link.id) ?? target.middle;
    const points: Extent[] = [{ across: leaves.get(link.id) ?? source.middle, along: (begins[source.layer] ?? 0) + (source.unit?.along ?? 0) }];
    let layer = source.layer;
    for (const pass of [...(passing.get(link.id) ?? []), null]) {
      const across = pass?.middle ?? end;
      const turn = turns[layer] ?? Infinity;
      // Beside the labels of a gap the line runs straight, so that each label lies on its own line.
      if (turn !== Infinity) points.push({ across, along: turn - 4 });
      layer++;
      points.push({ across, along: begins[layer] ?? 0 });
      if (pass !== null) points.push({ across, along: (begins[layer] ?? 0) + (depths[layer] ?? 0) });
    }
    routes.set(link.id, { points, label: labels.get(link.id) ?? null });
  }

  const sizes = new Map(forward.map((link) => [link.id, link.label?.across ?? 0] as const));
  const ends = [...labels].map(([id, label]) => ({ middle: label.across, half: (sizes.get(id) ?? 0) / 2 }));
  const first = -smallest(ends.map((label) => label.middle - label.half), 0);
  if (first > 0) shift(places, routes, first);
  const widest = first + largest([...layers.flat().map((item) => item.middle + item.across / 2), ...ends.map((label) => label.middle + label.half)], 0);
  const loose = [...byId.values()].filter((unit) => !linked.has(unit.id));
  const ended = layers.length === 0 ? 0 : (begins.at(-1) ?? 0) + (depths.at(-1) ?? 0);
  if (loose.length === 0) return { places, routes, back, across: widest, along: ended };
  const room = largest(loose.map((unit) => unit.across)) * 4 + gaps.across * 3;
  const rest = placeLoose(loose, ended === 0 ? 0 : ended + gaps.along, Math.max(widest, room), gaps, places);
  return { places, routes, back, across: Math.max(widest, rest.across), along: rest.along };
}
