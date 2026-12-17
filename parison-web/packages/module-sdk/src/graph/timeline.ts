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
 * The layout of a timeline: what happens after what, in rows that go on side by side, as the threads of a story do.
 *
 * @packageDocumentation
 */

import { linksBy, presentEdges } from "./links.ts";
import type { GraphBox, GraphEdge, GraphFrame, GraphGroup, GraphLabel, GraphLayout, GraphModel, GraphPoint, GraphRoute } from "./model.ts";
import { arrowPath, cornerPath, curvePath, LABEL_HEIGHT, labelWidth } from "./path.ts";

/**
 * The choices of a timeline.
 *
 * @category Graph
 */
export interface TimelineOptions {
  /** The width of a node; 184 without one. */
  readonly nodeWidth?: number;
  /** The height of a node; 80 without one. */
  readonly nodeHeight?: number;
}

/** The room above the first row, with the names of the sections in it. */
const HEAD = 36;

/** The room in a row above its nodes, with its name in it. */
const ROW_HEAD = 44;

/** The room in a row below its nodes, where edges without a lane run. */
const ROW_FOOT = 34;

/** The distance between two columns, where lines turn. */
const COLUMN_GAP = 56;

/** The room on each side of a section. */
const SECTION_PAD = 12;

/** How far the ends of two lines on the same side of a node are apart. */
const PORT_STEP = 12;

/** The distance between two lines below a row. */
const TRACK_STEP = 6;

/** How many lines below a row have a track of their own. */
const TRACKS = 4;

/** A node with its place in the order of things. */
interface Stop {
  /** Its rectangle. */
  readonly box: GraphBox;
  /** Its column, counted from 0. */
  readonly column: number;
  /** Its row, counted from 0. */
  readonly row: number;
}

/**
 * Lists the groups that are in use, in the order of the model, and nothing last if a node names none. A lane is also in
 * use when only an edge names it: its line then has a row, and so a name, of its own.
 *
 * @param model - the graph
 * @param key - which group of a node to read
 * @returns the ids, `""` for nothing
 */
function usedGroups(model: GraphModel, key: "lane" | "section"): readonly string[] {
  const known = new Set(model.groups.map((group) => group.id));
  const used = new Set(model.nodes.map((node) => (node[key] !== undefined && known.has(node[key]) ? node[key] : "")));
  if (key === "lane") for (const { lane } of presentEdges(model)) if (lane !== undefined && known.has(lane)) used.add(lane);
  return [...model.groups.map((group: GraphGroup) => group.id).filter((id) => used.has(id)), ...(used.has("") ? [""] : [])];
}

/**
 * Gives lines below one row tracks in which they do not cover each other, as long as there are free ones.
 *
 * @param tracks - the ends of the lines that are in the tracks already, changed
 * @param from - where the line begins
 * @param to - where it ends
 * @returns the track, counted from 0
 */
function trackFor(tracks: { readonly from: number; readonly to: number; readonly track: number }[], from: number, to: number): number {
  const [left, right] = [Math.min(from, to), Math.max(from, to)];
  const taken = new Set(tracks.filter((line) => line.from < right && line.to > left).map((line) => line.track));
  const free = Array.from({ length: TRACKS }, (_unused, index) => index).find((index) => !taken.has(index)) ?? tracks.length % TRACKS;
  tracks.push({ from: left, to: right, track: free });
  return free;
}

/**
 * Places a graph on a timeline, such as the moments of a story in their threads.
 *
 * @remarks
 * The order of the nodes is the order in time. A node stands to the right of every earlier one in its row, and never to
 * the left of an earlier one in another row. A node also stands to the right of every node that an edge with a lane
 * leads from, with or without a lane, so such a line never turns back, and nothing in one column follows anything else in
 * it. An edge turns back exactly when its target stands in the same column as its source or left of it. An empty stretch
 * in a row is a stretch in which the others went on without it.
 *
 * An edge with a {@link GraphEdge.lane | lane} follows the row of that lane and only leaves it right before and after a
 * node in another row, so a line shows where its thread meets another one. A lane that only edges name has an empty row
 * for its line. Give it only to edges between nodes that
 * follow each other in that lane. An edge without a lane runs below the row of its source.
 *
 * The layout keeps its shape: a new node keeps the order of all others and moves each by at most one column.
 *
 * @param model - the graph; the nodes of one section follow each other
 * @param options - the sizes
 * @returns every node, edge, row and section with its place
 * @category Graph
 */
export function layoutTimeline(model: GraphModel, options: TimelineOptions = {}): GraphLayout {
  const { nodeWidth = 184, nodeHeight = 80 } = options;
  const lanes = usedGroups(model, "lane");
  const sections = usedGroups(model, "section");
  const rowOf = new Map(lanes.map((id, index) => [id, index] as const));
  const sectionOf = new Map(sections.map((id, index) => [id, index] as const));
  const place = (id: string | undefined, of: ReadonlyMap<string, number>): number => of.get(id ?? "") ?? of.get("") ?? 0;
  const ordered = model.nodes.map((node) => ({ node, row: place(node.lane, rowOf), section: place(node.section, sectionOf) })).sort((a, b) => a.section - b.section);

  const rowHeight = ROW_HEAD + nodeHeight + ROW_FOOT;
  const centerOf = (row: number): number => HEAD + row * rowHeight + ROW_HEAD + nodeHeight / 2;
  const lastOfRow = new Map<number, number>();
  const stops = new Map<string, Stop>();
  const before = linksBy(presentEdges(model), "to");
  const cells: { readonly id: string; readonly row: number; readonly column: number }[] = [];
  const opens: number[] = [];
  const columnOf = new Map<string, number>();
  let [column, section] = [-1, -1];
  for (const entry of ordered) {
    const follows = (before.get(entry.node.id) ?? []).some((edge) => columnOf.get(edge.from) === column);
    if (entry.section !== section || follows || (lastOfRow.get(entry.row) ?? -1) >= column) {
      [column, section] = [column + 1, entry.section];
      opens[column] = entry.section;
    }
    lastOfRow.set(entry.row, column);
    columnOf.set(entry.node.id, column);
    cells.push({ id: entry.node.id, row: entry.row, column });
  }

  // A line with words between two neighboring columns needs a gap in which the words fit beside its turns.
  const gaps: number[] = [];
  for (const edge of presentEdges(model)) {
    const [from, to] = [columnOf.get(edge.from), columnOf.get(edge.to)];
    if ((edge.label ?? "") === "" || from === undefined || to !== from + 1) continue;
    // A line of a lane runs level between its turns; one without a lane runs below and spans the gap plus 8.
    const own = edge.lane !== undefined && rowOf.has(edge.lane);
    gaps[to] = Math.max(gaps[to] ?? COLUMN_GAP, own ? COLUMN_GAP * 2 + labelWidth(edge.label ?? "") + 8 : labelWidth(edge.label ?? ""));
  }
  const spans: { from: number; to: number }[] = [];
  let left = SECTION_PAD;
  const lefts: number[] = [];
  for (const [index, opened] of opens.entries()) {
    if (index > 0) left += nodeWidth + (gaps[index] ?? COLUMN_GAP);
    if (index > 0 && opened !== opens[index - 1]) left += SECTION_PAD;
    if (index === 0 || opened !== opens[index - 1]) spans[opened] = { from: left - SECTION_PAD, to: 0 };
    lefts[index] = left;
    const span = spans[opened];
    if (span !== undefined) span.to = left + nodeWidth + COLUMN_GAP - SECTION_PAD;
  }
  for (const cell of cells) stops.set(cell.id, { column: cell.column, row: cell.row, box: { x: lefts[cell.column] ?? 0, y: centerOf(cell.row) - nodeHeight / 2, width: nodeWidth, height: nodeHeight } });
  const width = stops.size === 0 ? 0 : (lefts.at(-1) ?? 0) + nodeWidth + SECTION_PAD;
  const height = stops.size === 0 ? 0 : HEAD + lanes.length * rowHeight;
  const last = spans.at(-1);
  if (last !== undefined) last.to = width;

  const edges = presentEdges(model);
  const [leaves, arrives] = [portsOf(edges, "from", stops, rowOf), portsOf(edges, "to", stops, rowOf)];
  const tracks = new Map<number, { readonly from: number; readonly to: number; readonly track: number }[]>();
  const routes = edges.flatMap((edge): GraphRoute[] => {
    const [source, target] = [stops.get(edge.from), stops.get(edge.to)];
    if (source === undefined || target === undefined) return [];
    const ahead = target.column > source.column;
    const start = { x: source.box.x + nodeWidth, y: source.box.y + nodeHeight / 2 + (leaves.get(edge.id) ?? 0) };
    const end = { x: ahead ? target.box.x : target.box.x + nodeWidth, y: target.box.y + nodeHeight / 2 + (arrives.get(edge.id) ?? 0) };
    const row = edge.lane === undefined ? undefined : rowOf.get(edge.lane);
    if (ahead && row !== undefined) {
      const [from, to] = [start.x + COLUMN_GAP, end.x - COLUMN_GAP];
      const y = centerOf(row);
      const points = to > from ? [start, { x: from, y }, { x: to, y }, end] : [start, end];
      return [{ edge: edge.id, path: curvePath(points, "right"), arrow: arrowPath(end, "right"), label: to > from ? labelOn(edge, from, to, y) : null, back: false }];
    }
    const lines = tracks.get(source.row) ?? [];
    tracks.set(source.row, lines);
    const side = ahead ? -1 : 1;
    const track = trackFor(lines, start.x, end.x);
    const below = source.box.y + nodeHeight + 10 + track * TRACK_STEP;
    const [out, into] = [start.x - 22 - track * TRACK_STEP, end.x + side * (14 + track * TRACK_STEP)];
    const points: readonly GraphPoint[] = [{ x: out, y: source.box.y + nodeHeight }, { x: out, y: below }, { x: into, y: below }, { x: into, y: end.y }, end];
    return [{ edge: edge.id, path: cornerPath(points, 8), arrow: arrowPath(end, ahead ? "right" : "left"), label: labelOn(edge, Math.min(out, into), Math.max(out, into), below), back: !ahead }];
  });
  const frame = (group: string, box: GraphBox): GraphFrame => ({ group, box, collapsed: false });
  return {
    width,
    height,
    nodes: new Map(model.nodes.flatMap((node) => { const stop = stops.get(node.id); return stop === undefined ? [] : [[node.id, stop.box] as const]; })),
    routes,
    frames: [],
    lanes: lanes.map((id, row) => frame(id, { x: 0, y: HEAD + row * rowHeight, width, height: rowHeight })),
    sections: sections.map((id, index) => frame(id, { x: spans[index]?.from ?? 0, y: 0, width: (spans[index]?.to ?? 0) - (spans[index]?.from ?? 0), height })),
  };
}

/**
 * Puts the words of an edge in the middle of a level stretch.
 *
 * @param edge - the edge
 * @param from - where the stretch begins
 * @param to - where it ends
 * @param y - how far down it lies
 * @returns the label; `null` without words, or when they do not fit
 */
function labelOn(edge: GraphEdge, from: number, to: number, y: number): GraphLabel | null {
  const text = edge.label ?? "";
  const width = labelWidth(text);
  return text === "" || to - from < width + 8 ? null : { x: (from + to - width) / 2, y: y - LABEL_HEIGHT / 2, width, height: LABEL_HEIGHT, text };
}

/**
 * Says how far from the middle of a node its lines begin or end: the line of its own row in the middle, those of rows
 * above and below on their side, and those without a lane at the bottom.
 *
 * @param edges - the edges
 * @param end - which end to read
 * @param stops - the nodes with their places
 * @param rowOf - the row of each lane
 * @returns the distance for each edge, down positive
 */
function portsOf(edges: readonly GraphEdge[], end: "from" | "to", stops: ReadonlyMap<string, Stop>, rowOf: ReadonlyMap<string, number>): ReadonlyMap<string, number> {
  const ports = new Map<string, number>();
  for (const [id, own] of linksBy(edges, end)) {
    const stop = stops.get(id);
    if (stop === undefined) continue;
    const most = stop.box.height / 2 - 12;
    const free = own.filter((edge) => edge.lane === undefined || !rowOf.has(edge.lane));
    const rows = [...new Set(own.flatMap((edge) => rowOf.get(edge.lane ?? "") ?? []))].sort((a, b) => a - b);
    const [above, under] = [rows.filter((row) => row < stop.row).reverse(), rows.filter((row) => row > stop.row)];
    for (const edge of own) {
      const row = edge.lane === undefined ? undefined : rowOf.get(edge.lane);
      const steps = row === undefined ? under.length + 1 + free.indexOf(edge) : row < stop.row ? -1 - above.indexOf(row) : 1 + under.indexOf(row);
      ports.set(edge.id, row === stop.row ? 0 : Math.max(-most, Math.min(most, steps * PORT_STEP)));
    }
  }
  return ports;
}
