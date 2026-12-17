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
 * The graph of a conversation: which part follows which, derived from what is stored and never stored itself.
 *
 * @packageDocumentation
 */

import type { GraphEdge, GraphGroup, GraphKind, GraphModel, GraphNode } from "@parison/module-sdk";

import { isNode, placeOf } from "../edit/place.ts";
import { outlineOf } from "../outline/rows.ts";
import type { WaysThrough } from "../outline/ways.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";

/** The id of the node every way leads to that runs off the end of the conversation; never the id of a part. */
export const END = "$end";

/** The id of the group of the parts that lost their place; never the id of a part. */
export const LOOSE = "$loose";

/** What an edge kind is called and how the list reads it, in the person's language. */
export type KindWords = Pick<GraphKind, "label" | "forward" | "backward">;

/** The words of the graph that do not come from the conversation, in the person's language. */
export interface GraphWords {
  /** One part after the other. */
  readonly next: KindWords;
  /** A way through a part, such as an answer, to what stands first in it. */
  readonly branch: KindWords;
  /** A jump to another line. */
  readonly jump: KindWords;
  /** The name of the end of the conversation. */
  readonly end: string;
  /** The name of the group of the parts that lost their place. */
  readonly loose: string;
  /** The note of a jump whose line is gone. */
  readonly gone: string;
  /** The note of a part nothing leads to from the first part. */
  readonly unreached: string;
  /** The note of a part whose place is gone. */
  readonly astray: string;
}

/** What {@link dialogGraph} needs beside the conversation. */
export interface DialogGraphOptions {
  /** Finds the ways through a part. */
  readonly ways: WaysThrough;
  /** Names a part. */
  readonly part: (node: NodeJson) => string;
  /** Names a way through a part, such as "Answer 2". */
  readonly way: (node: NodeJson, outcome: string) => string;
  /** Says one more short thing about a part, such as who speaks; `undefined` for nothing. */
  readonly detail: (node: NodeJson) => string | undefined;
  /** What asks for attention at a part, such as the problem a check found there, by the id of the part. */
  readonly notes: ReadonlyMap<string, string>;
  /** The other words. */
  readonly words: GraphWords;
}

/** Where a part lies: the parts beside it in its way, and its place among them. */
interface Lying {
  /** The ids of the parts of its way, in order. */
  readonly beside: readonly string[];
  /** Its index there. */
  readonly at: number;
  /** The id of the part that holds the way, if any. */
  readonly holder?: string;
}

/**
 * Derives the graph of a conversation.
 *
 * @remarks
 * The nodes are the parts in the order of the outline, those without a place last, so the picture, its list and the
 * outline read the same. A part goes on to the part after it; a way through a part, such as an answer, leads to what
 * stands first in it, and an empty way to what comes after the part. What runs off the end of the conversation leads
 * to {@link END}, which is there only when something leads to it. A part nothing leads to from the first part is drawn
 * calmly, and so is everything without a place; both say so in their note, so the list says it too. The function is
 * pure: the same conversation always gives the same graph, and nothing of it is changed.
 *
 * @param dialog - the conversation
 * @param options - the names, the ways and the notes
 * @returns the graph
 */
export function dialogGraph(dialog: DialogContent, options: DialogGraphOptions): GraphModel {
  const outline = outlineOf(dialog.nodes, { folded: new Set(), ways: options.ways });
  const placed = new Set<string>();
  const order: NodeJson[] = [];
  for (const [list, isPlaced] of [[outline.rows, true], [outline.loose, false]] as const) {
    for (const row of list) {
      if (row.is !== "part" || !isNode(row.node) || row.key !== row.node.id) continue;
      order.push(row.node);
      if (isPlaced) placed.add(row.node.id);
    }
  }
  const byId = new Map(order.map((node) => [node.id, node] as const));
  const used = new Map<string, string[]>();
  for (const node of order) {
    const place = placeOf(node);
    if (place !== undefined) used.set(place.node, [...new Set([...(used.get(place.node) ?? []), place.outcome])]);
  }
  const ways = new Map(order.map((node) => [node.id, options.ways(node, used.get(node.id) ?? []).list] as const));
  const inside = new Map<string, string[]>();
  const lying = new Map<string, Lying>();
  const top: string[] = [];
  for (const node of order) {
    const place = placeOf(node);
    const holds = place !== undefined && byId.has(place.node) && ways.get(place.node)?.includes(place.outcome) === true;
    const key = place === undefined ? "" : `${holds ? "" : "?"}${place.node}/${place.outcome}`;
    const beside = key === "" ? top : (inside.get(key) ?? []);
    if (key !== "") inside.set(key, beside);
    lying.set(node.id, { beside, at: beside.length, ...(holds ? { holder: place.node } : {}) });
    beside.push(node.id);
  }

  const after = (id: string): string | null => {
    const passed = new Set<string>();
    for (let at: string | undefined = id; at !== undefined && !passed.has(at); ) {
      passed.add(at);
      const here = lying.get(at);
      if (here === undefined) return null;
      const next = here.beside[here.at + 1];
      if (next !== undefined) return next;
      if (here.holder === undefined) return placed.has(at) ? END : null;
      at = here.holder;
    }
    return null;
  };

  const edges: GraphEdge[] = [];
  const add = (from: string, to: string | null, kind: string, way?: string, label?: string): void => {
    if (to !== null) edges.push({ id: `${from}/${way ?? ">"}`, from, to, kind, ...(label === undefined ? {} : { label }) });
  };
  const gone = new Set<string>();
  for (const node of order) {
    const through = ways.get(node.id) ?? [];
    if (node.kind === "end") continue;
    if (node.kind === "jump") {
      const target = typeof node.target === "string" && byId.has(node.target) ? node.target : null;
      if (target === null) gone.add(node.id);
      add(node.id, target, "jump");
      continue;
    }
    for (const way of through) add(node.id, inside.get(`${node.id}/${way}`)?.[0] ?? after(node.id), "branch", `:${way}`, options.way(node, way));
    if (through.length === 0 || node.kind === "contributed") add(node.id, after(node.id), "next");
  }

  const reached = new Set<string>();
  const leaving = new Map<string, string[]>();
  for (const edge of edges) leaving.set(edge.from, [...(leaving.get(edge.from) ?? []), edge.to]);
  const open = top.length === 0 ? [] : [top[0] as string];
  for (let id = open.pop(); id !== undefined; id = open.pop()) {
    if (reached.has(id)) continue;
    reached.add(id);
    open.push(...(leaving.get(id) ?? []));
  }

  const members = new Set<string>();
  const groupOf = (node: NodeJson): string | undefined => lying.get(node.id)?.holder ?? (placed.has(node.id) ? undefined : LOOSE);
  const nodes: GraphNode[] = order.map((node) => {
    const group = groupOf(node);
    if (group !== undefined) members.add(group);
    const detail = options.detail(node);
    const note = options.notes.get(node.id) ?? (gone.has(node.id) ? options.words.gone : !placed.has(node.id) ? options.words.astray : reached.has(node.id) ? undefined : options.words.unreached);
    return {
      id: node.id,
      label: options.part(node),
      ...(detail === undefined ? {} : { detail }),
      ...(note === undefined ? {} : { note }),
      ...(group === undefined ? {} : { group }),
      ...(reached.has(node.id) ? {} : { quiet: true }),
    };
  });
  if (edges.some((edge) => edge.to === END)) nodes.push({ id: END, label: options.words.end, ...(reached.has(END) ? {} : { quiet: true }) });

  const groups: GraphGroup[] = [];
  if (members.has(LOOSE)) groups.push({ id: LOOSE, label: options.words.loose });
  for (const node of order) {
    if (!members.has(node.id)) continue;
    const parent = groupOf(node);
    groups.push({ id: node.id, label: options.part(node), ...(parent === undefined ? {} : { parent }) });
  }
  const { next, branch, jump } = options.words;
  const kinds: GraphKind[] = [
    { id: "next", ...next },
    { id: "branch", ...branch, labels: "always" },
    { id: "jump", ...jump, line: "dashed", labels: "always" },
  ];
  return { nodes, edges, groups, kinds };
}
