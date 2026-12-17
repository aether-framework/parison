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
 * The layout of a flow: what follows what, from a beginning to its ends, as a dialog reads.
 *
 * @packageDocumentation
 */

import { largest } from "./extremes.ts";
import { layoutLevel } from "./level.ts";
import type { Extent, Level, LevelGaps, LevelLink, Unit } from "./level.ts";
import { backEdges, presentEdges } from "./links.ts";
import type { GraphBox, GraphEdge, GraphFrame, GraphLabel, GraphLayout, GraphModel, GraphNode, GraphPoint, GraphRoute } from "./model.ts";
import { arrowPath, cornerPath, curvePath, LABEL_HEIGHT, labelWidth } from "./path.ts";

/**
 * The choices of a flow.
 *
 * @category Graph
 */
export interface FlowOptions {
  /** The direction in which it reads; `down` without one. */
  readonly direction?: "down" | "right";
  /** The width of a node; 200 without one. */
  readonly nodeWidth?: number;
  /** The height of a node; 76 without one. */
  readonly nodeHeight?: number;
  /** The ids of the groups that are folded into one rectangle. */
  readonly collapsed?: ReadonlySet<string>;
}

/** The room above the things of a frame, with its name in it. */
const FRAME_HEAD = 40;

/** The room on the other sides of a frame. */
const FRAME_PAD = 20;

/** The distance between two lines that jump back beside each other. */
const BACK_STEP = 14;

/** The distances between nodes. */
const GAPS: LevelGaps = { across: 28, along: 52 };

/** The groups of a graph as they lie in each other. */
interface Nesting {
  /** The groups around each node that is there, outer ones first. */
  readonly around: ReadonlyMap<string, readonly string[]>;
  /** What lies in a group, `""` for the whole picture: nodes as `n:id` and groups as `g:id`, in reading order. */
  readonly inside: ReadonlyMap<string, readonly string[]>;
}

/**
 * Reads which groups lie around each node. A parent that is missing or lies in its own child is left out.
 *
 * @param model - the graph
 * @returns the nesting
 */
function nestingOf(model: GraphModel): Nesting {
  const groups = new Map(model.groups.map((group) => [group.id, group] as const));
  const around = new Map<string, readonly string[]>();
  const inside = new Map<string, Set<string>>([["", new Set()]]);
  for (const node of model.nodes) {
    const chain: string[] = [];
    for (let group = groups.get(node.group ?? ""); group !== undefined && !chain.includes(group.id); group = groups.get(group.parent ?? "")) chain.unshift(group.id);
    around.set(node.id, chain);
    let outer = "";
    for (const id of chain) {
      (inside.get(outer) ?? new Set()).add(`g:${id}`);
      if (!inside.has(id)) inside.set(id, new Set());
      outer = id;
    }
    inside.get(outer)?.add(`n:${node.id}`);
  }
  return { around, inside: new Map([...inside].map(([id, things]) => [id, [...things]] as const)) };
}

/**
 * Places a graph that flows from a beginning to its ends, such as a dialog.
 *
 * @remarks
 * Each node stands after everything that leads to it. Edges that would lead back run around the nodes and carry the
 * name of the node they go to. Several edges between two nodes run side by side, each with its own label. Groups are
 * frames, and may lie in frames; {@link FlowOptions.collapsed | a folded one} is a single rectangle that all its edges
 * end at. Nodes without any edge stand in rows after the rest.
 *
 * The layout keeps its shape: a new last branch only moves its neighbors apart. It is a pure function of its arguments
 * and takes a few milliseconds for 500 nodes, so a view computes it again whenever the model changes.
 *
 * @param model - the graph
 * @param options - the direction and the sizes
 * @returns every node, edge and frame with its place
 * @category Graph
 */
export function layoutFlow(model: GraphModel, options: FlowOptions = {}): GraphLayout {
  const { direction = "down", nodeWidth = 200, nodeHeight = 76, collapsed = new Set<string>() } = options;
  const down = direction === "down";
  const { around, inside } = nestingOf(model);
  const names = new Map(model.nodes.map((node) => [node.id, node] as const));
  const jumps = backEdges(model);
  const edges = presentEdges(model);
  /**
   * Turns a size on the screen into one across and along the flow.
   *
   * @param width - the width
   * @param height - the height
   * @returns the size
   */
  const turned = (width: number, height: number): Extent => (down ? { across: width, along: height } : { across: height, along: width });
  /**
   * Returns what stands for a node: itself, or the outermost folded group around it.
   *
   * @param id - the id of the node
   * @returns the groups around it up to there, and the thing itself
   */
  const chainOf = (id: string): readonly string[] => {
    const chain = around.get(id) ?? [];
    const folded = chain.findIndex((group) => collapsed.has(group));
    return folded < 0 ? [...chain.map((group) => `g:${group}`), `n:${id}`] : chain.slice(0, folded + 1).map((group) => `g:${group}`);
  };
  const jumpsBack = new Set<string>();
  const drawn: { readonly edge: GraphEdge; readonly from: string; readonly to: string }[] = [];
  const links = new Map<string, LevelLink[]>();
  for (const edge of edges) {
    const [from, to] = [chainOf(edge.from), chainOf(edge.to)];
    const [source, target] = [from.at(-1) ?? "", to.at(-1) ?? ""];
    if (source === target && source.startsWith("g:")) continue;
    drawn.push({ edge, from: source, to: target });
    if (jumps.has(edge.id)) {
      jumpsBack.add(edge.id);
      continue;
    }
    const depth = from.findIndex((thing, index) => thing !== to[index]);
    const level = depth === 0 ? "" : (from[depth - 1] ?? "").slice(2);
    const link = { id: edge.id, from: from[depth] ?? "", to: to[depth] ?? "", label: edge.label === undefined || edge.label === "" ? null : turned(labelWidth(edge.label), LABEL_HEIGHT) };
    links.set(level, [...(links.get(level) ?? []), link]);
  }

  const levels = new Map<string, Level>();
  const before = turned(FRAME_PAD, FRAME_HEAD);
  const after = turned(FRAME_PAD, FRAME_PAD);
  /**
   * Places the inside of a group before the group itself, so that its size is known.
   *
   * @param group - the id of the group, `""` for the whole picture
   * @returns the size of what is in it
   */
  const place = (group: string): Extent => {
    const units = (inside.get(group) ?? []).map((thing): Unit => {
      const id = thing.slice(2);
      if (thing.startsWith("n:") || collapsed.has(id)) return { id: thing, ...turned(nodeWidth, nodeHeight) };
      const size = place(id);
      return { id: thing, across: size.across + before.across + after.across, along: size.along + before.along + after.along };
    });
    const level = layoutLevel(units, links.get(group) ?? [], GAPS);
    for (const id of level.back) jumpsBack.add(id);
    levels.set(group, level);
    return level;
  };
  const whole = place("");

  /** Everything with its rectangle, in `across` and `along`; frames stand before what lies in them. */
  const boxes = new Map<string, Extent & { readonly size: Extent }>();
  const ways = new Map<string, { points: readonly Extent[]; label: Extent | null }>();
  /**
   * Moves the inside of a group to where the group lies.
   *
   * @param group - the id of the group
   * @param corner - where its inside begins
   */
  const settle = (group: string, corner: Extent): void => {
    const level = levels.get(group);
    const move = (extent: Extent): Extent => ({ across: extent.across + corner.across, along: extent.along + corner.along });
    for (const [id, route] of level?.routes ?? []) ways.set(id, { points: route.points.map(move), label: route.label === null ? null : move(route.label) });
    for (const thing of inside.get(group) ?? []) {
      const found = move(level?.places.get(thing) ?? { across: 0, along: 0 });
      const own = levels.get(thing.slice(2));
      const open = thing.startsWith("g:") && own !== undefined;
      boxes.set(thing, { ...found, size: open ? { across: own.across + before.across + after.across, along: own.along + before.along + after.along } : turned(nodeWidth, nodeHeight) });
      if (open) settle(thing.slice(2), { across: found.across + before.across, along: found.along + before.along });
    }
  };
  settle("", { across: 0, along: 0 });
  return drawFlow({ model, names, down, boxes, ways, drawn, jumpsBack, collapsed, whole });
}

/** A flow whose things have their places, ready to be drawn. */
interface PlacedFlow {
  /** The graph. */
  readonly model: GraphModel;
  /** The nodes by their ids. */
  readonly names: ReadonlyMap<string, GraphNode>;
  /** Whether it reads down. */
  readonly down: boolean;
  /** The rectangles of everything. */
  readonly boxes: ReadonlyMap<string, Extent & { readonly size: Extent }>;
  /** The ways of the edges that run with the flow. */
  readonly ways: ReadonlyMap<string, { readonly points: readonly Extent[]; readonly label: Extent | null }>;
  /** The edges to draw with the things they connect. */
  readonly drawn: readonly { readonly edge: GraphEdge; readonly from: string; readonly to: string }[];
  /** The edges that run around the things. */
  readonly jumpsBack: ReadonlySet<string>;
  /** The folded groups. */
  readonly collapsed: ReadonlySet<string>;
  /** The room of the whole picture without the edges that jump back. */
  readonly whole: Extent;
}

/**
 * Draws the lines of a flow, the ones that jump back around everything they pass.
 *
 * @param flow - the placed flow
 * @returns the layout
 */
function drawFlow({ model, names, down, boxes, ways, drawn, jumpsBack, collapsed, whole }: PlacedFlow): GraphLayout {
  const point = (extent: Extent): GraphPoint => (down ? { x: extent.across, y: extent.along } : { x: extent.along, y: extent.across });
  const rectangle = (corner: Extent, size: Extent): GraphBox => ({ ...point(corner), width: down ? size.across : size.along, height: down ? size.along : size.across });
  const solid = [...boxes].filter(([id]) => id.startsWith("n:") || collapsed.has(id.slice(2))).map(([, box]) => box);
  const lines: { readonly from: number; readonly to: number; readonly across: number }[] = [];
  let { across, along } = whole;
  /**
   * Leads an edge back around the things between its two ends.
   *
   * @param edge - the edge
   * @param source - where it begins
   * @param target - where it ends
   * @returns its route
   */
  const around = (edge: GraphEdge, source: Extent & { readonly size: Extent }, target: Extent & { readonly size: Extent }): GraphRoute => {
    const itself = source === target;
    const start = source.along + source.size.along * (itself ? 0.75 : 0.6);
    const end = target.along + target.size.along * (itself ? 0.25 : 0.4);
    const [low, high] = [Math.min(start, end), Math.max(start, end)];
    let line = largest(solid.filter((box) => box.along <= high && box.along + box.size.along >= low).map((box) => box.across + box.size.across), source.across + source.size.across) + 22;
    while (lines.some((other) => Math.abs(other.across - line) < BACK_STEP && other.from <= high + 4 && other.to >= low - 4)) line += BACK_STEP;
    lines.push({ from: low, to: high, across: line });
    const points = [{ across: source.across + source.size.across, along: start }, { across: line, along: start }, { across: line, along: end }, { across: target.across + target.size.across, along: end }].map(point);
    const name = names.get(edge.to)?.label ?? "";
    const text = edge.label === undefined || edge.label === "" ? name : `${edge.label} · ${name}`;
    const size = down ? { across: labelWidth(text) + 16, along: LABEL_HEIGHT } : { across: LABEL_HEIGHT, along: labelWidth(text) + 16 };
    const corner = { across: line + 6, along: Math.max(0, start - size.along) };
    across = Math.max(across, corner.across + size.across);
    along = Math.max(along, corner.along + size.along);
    const tip = points.at(-1) ?? { x: 0, y: 0 };
    return { edge: edge.id, path: cornerPath(points), arrow: arrowPath(tip, down ? "left" : "up"), label: { ...rectangle(corner, size), text }, back: true };
  };
  const routes = drawn.flatMap(({ edge, from, to }): GraphRoute[] => {
    const [source, target, way] = [boxes.get(from), boxes.get(to), ways.get(edge.id)];
    if (source === undefined || target === undefined) return [];
    if (jumpsBack.has(edge.id) || way === undefined) return [around(edge, source, target)];
    const [first, last] = [way.points[0], way.points.at(-1)];
    const begin = { across: source.across + source.size.across / 2, along: source.along + source.size.along };
    const finish = { across: target.across + target.size.across / 2, along: target.along };
    // An edge into or out of a frame goes on inside it, to the node itself.
    const points = [...(first !== undefined && begin.along < first.along ? [begin] : []), ...way.points, ...(last !== undefined && finish.along > last.along ? [finish] : [])].map(point);
    const text = edge.label ?? "";
    const size = down ? { across: labelWidth(text), along: LABEL_HEIGHT } : { across: LABEL_HEIGHT, along: labelWidth(text) };
    const label: GraphLabel | null = way.label === null ? null : { ...rectangle({ across: way.label.across - size.across / 2, along: way.label.along - size.along / 2 }, size), text };
    return [{ edge: edge.id, path: curvePath(points, down ? "down" : "right"), arrow: arrowPath(points.at(-1) ?? { x: 0, y: 0 }, down ? "down" : "right"), label, back: false }];
  });
  const nodes = new Map<string, GraphBox>();
  const frames: GraphFrame[] = [];
  for (const [id, box] of boxes) {
    if (id.startsWith("n:")) nodes.set(id.slice(2), rectangle(box, box.size));
    else frames.push({ group: id.slice(2), box: rectangle(box, box.size), collapsed: collapsed.has(id.slice(2)) });
  }
  const size = point({ across, along });
  return { width: size.x, height: size.y, nodes: new Map(model.nodes.flatMap((node) => { const box = nodes.get(node.id); return box === undefined ? [] : [[node.id, box] as const]; })), routes, frames, lanes: [], sections: [] };
}
