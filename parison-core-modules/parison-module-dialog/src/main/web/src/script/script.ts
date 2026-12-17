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
 * Turns the flat list of a conversation's nodes into a script: rows in the order a person reads them, each with how
 * deep it stands.
 *
 * @packageDocumentation
 */

import type { AnswerJson, ChoiceJson } from "../api.ts";
import type { NodeJson } from "./document.ts";

/** A row that shows a node. */
export interface NodeRow {
  /** That the row shows a node. */
  readonly type: "node";
  /** The key, unique in the script. */
  readonly key: string;
  /** How many ways the row stands inside, from 0. */
  readonly depth: number;
  /** The node. */
  readonly node: NodeJson;
  /** Which line or choice of the conversation it is, from 1; the place among nodes of its kind for every other. */
  readonly number: number;
}

/** A row that shows an answer of the choice above it. */
export interface AnswerRow {
  /** That the row shows an answer. */
  readonly type: "answer";
  /** The key, unique in the script. */
  readonly key: string;
  /** How many ways the row stands inside, from 0. */
  readonly depth: number;
  /** The id of the choice. */
  readonly choice: string;
  /** The answer. */
  readonly answer: AnswerJson;
  /** Which answer of the choice it is, from 1. */
  readonly number: number;
}

/** A row that names the way the rows below it stand in. */
export interface WayRow {
  /** That the row names a way. */
  readonly type: "way";
  /** The key, unique in the script. */
  readonly key: string;
  /** How many ways the row stands inside, from 0. */
  readonly depth: number;
  /** The way: a condition that holds, one that does not, or a way of a node this version cannot name. */
  readonly way: "then" | "otherwise" | "inside";
  /** The node the way leads through. */
  readonly node: NodeJson;
  /** The id of the way. */
  readonly outcome: string;
}

/** A row of a script. */
export type ScriptRow = NodeRow | AnswerRow | WayRow;

/** A conversation as a script. */
export interface Script {
  /** The rows the conversation consists of. */
  readonly rows: readonly ScriptRow[];
  /** The rows of nodes that belong to a way that is not there, so nobody reaches them. */
  readonly loose: readonly ScriptRow[];
}

/**
 * Returns the answers of a choice that can be read.
 *
 * @param node - the node
 * @returns the answers; none for any other kind of node
 */
export function answersOf(node: NodeJson): readonly AnswerJson[] {
  const answers = node.kind === "choice" ? (node.choice as ChoiceJson | null | undefined)?.answers : undefined;
  if (!Array.isArray(answers)) return [];
  const named = (answers as readonly AnswerJson[]).filter((answer) => typeof answer?.id === "string");
  const uses = new Map<string, number>();
  for (const answer of named) uses.set(answer.id, (uses.get(answer.id) ?? 0) + 1);
  return named.filter((answer) => uses.get(answer.id) === 1);
}

/**
 * Orders a conversation's nodes as a script.
 *
 * @remarks
 * Every node comes exactly once, whatever is stored: a node whose way is gone, or that stands inside itself, is among
 * the loose ones. The depth of a conversation does not limit it.
 *
 * @param nodes - the nodes as they are stored
 * @param outcomesOf - returns the ways of a node of another module in the order that module names them; ways it leaves
 * out come after them
 * @returns the script
 */
export function scriptOf(nodes: readonly NodeJson[], outcomesOf: (node: NodeJson) => readonly string[] = () => []): Script {
  const top: NodeJson[] = [];
  const inside = new Map<string, Map<string, NodeJson[]>>();
  for (const node of nodes) {
    if (node.in === undefined || node.in === null) {
      top.push(node);
      continue;
    }
    const ways = inside.get(node.in.node) ?? new Map<string, NodeJson[]>();
    inside.set(node.in.node, ways);
    const list = ways.get(node.in.outcome);
    if (list === undefined) ways.set(node.in.outcome, [node]);
    else list.push(node);
  }
  const shown = new Set<NodeJson>();
  const numbers = new Map<string, number>();
  const read = (roots: readonly NodeJson[]): ScriptRow[] => {
    const rows: ScriptRow[] = [];
    // A stack and not a recursion: how deep a conversation goes is up to the people who write it.
    const open: (ScriptRow | { readonly type: "open"; readonly node: NodeJson; readonly depth: number })[] = [];
    const put = (list: readonly NodeJson[], depth: number): typeof open => list.map((node) => ({ type: "open", node, depth }));
    open.push(...put(roots, 0).reverse());
    for (let next = open.pop(); next !== undefined; next = open.pop()) {
      if (next.type !== "open") {
        rows.push(next);
        continue;
      }
      const { node, depth } = next;
      if (shown.has(node)) continue;
      shown.add(node);
      const number = (numbers.get(node.kind) ?? 0) + 1;
      numbers.set(node.kind, number);
      const key = `${node.id}:${shown.size}`;
      rows.push({ type: "node", key, depth, node, number });
      const ways = new Map([...(inside.get(node.id) ?? [])].map(([way, list]) => [way, list.filter((each) => !shown.has(each))] as const).filter(([, list]) => list.length > 0));
      const below: typeof open = [];
      if (node.kind === "choice") {
        answersOf(node).forEach((answer, at) => {
          below.push({ type: "answer", key: `${key}:${at}`, depth: depth + 1, choice: node.id, answer, number: at + 1 });
          below.push(...put(ways.get(answer.id) ?? [], depth + 2));
        });
      } else if (node.kind === "if") {
        for (const way of ["then", "otherwise"] as const) {
          const list = ways.get(way);
          if (list !== undefined) below.push({ type: "way", key: `${key}:${way}`, depth: depth + 1, way, node, outcome: way }, ...put(list, depth + 2));
        }
      } else if (ways.size > 0 && !HOLDS_NOTHING.has(node.kind)) {
        const named = outcomesOf(node).filter((way) => ways.has(way));
        for (const way of new Set([...named, ...ways.keys()])) {
          below.push({ type: "way", key: `${key}:${way}`, depth: depth + 1, way: "inside", node, outcome: way }, ...put(ways.get(way) ?? [], depth + 2));
        }
      }
      for (const row of below.reverse()) open.push(row);
    }
    return rows;
  };
  const rows = read(top);
  const ids = new Set(nodes.map((node) => node.id));
  const reached = new Set([...shown].map((node) => node.id));
  // First those whose way is gone, so that what stands inside them follows them; then whatever is left, which are
  // nodes that stand inside themselves.
  const loose = read(nodes.filter((node) => !shown.has(node) && node.in !== undefined && node.in !== null && (!ids.has(node.in.node) || reached.has(node.in.node))));
  for (const node of nodes) if (!shown.has(node)) loose.push(...read([node]));
  return { rows, loose };
}

/** The kinds of nodes nothing can stand inside. */
const HOLDS_NOTHING: ReadonlySet<string> = new Set(["line", "change", "jump", "call", "end"]);
