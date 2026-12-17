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
 * The rows of the outline: every part of a conversation, every answer and every way once, in reading order.
 *
 * @packageDocumentation
 */

import type { AnswerJson } from "../api.ts";
import type { Inside } from "../edit/edit.ts";
import { isNode, placeOf } from "../edit/place.ts";
import type { NodeJson } from "../script/document.ts";
import { answersOf } from "../script/script.ts";
import type { WaysThrough } from "./ways.ts";

/** Where a row stands in the tree. */
interface Standing {
  /** The key: the same row keeps it, whatever happens around it. */
  readonly key: string;
  /** How deep it stands, from 1. */
  readonly level: number;
  /** Its place among the rows beside it, from 1. */
  readonly position: number;
  /** How many rows stand beside each other there. */
  readonly size: number;
}

/** The row of a part. */
export interface PartRow extends Standing {
  /** That the row is a part. */
  readonly is: "part";
  /** The part. */
  readonly node: NodeJson;
  /** Which part of its kind it is, from 1. */
  readonly number: number;
  /** How many ways lead through it. */
  readonly ways: number;
  /** What is known of its ways. */
  readonly known: "all" | "own" | "held";
  /** Whether what is inside is hidden. */
  readonly folded: boolean;
  /** Whether nobody reaches it, and it is the outermost of those that hang together. */
  readonly lost: boolean;
}

/** The row of an answer. */
export interface AnswerRow extends Standing {
  /** That the row is an answer. */
  readonly is: "answer";
  /** The choice. */
  readonly node: NodeJson;
  /** The answer. */
  readonly answer: AnswerJson;
  /** Which answer of the choice it is, from 1. */
  readonly number: number;
  /** How many answers the choice has. */
  readonly of: number;
}

/** The row that names a way through a part, such as "otherwise". */
export interface WayRow extends Standing {
  /** That the row is a way. */
  readonly is: "way";
  /** The part. */
  readonly node: NodeJson;
  /** The id of the way. */
  readonly outcome: string;
}

/** The row at which something new begins: the end of the conversation, or a way with nothing in it. */
export interface NewRow extends Standing {
  /** That the row is a free place. */
  readonly is: "new";
  /** The place; absent for the end of the conversation. */
  readonly place?: Inside;
}

/** A row of the outline. */
export type Row = PartRow | AnswerRow | WayRow | NewRow;

/** The outline of a conversation. */
export interface Outline {
  /** The rows of the conversation, without those that are hidden. */
  readonly rows: readonly Row[];
  /** The rows nobody reaches, because what they stood in is gone. */
  readonly loose: readonly Row[];
  /** Every part in reading order, also the hidden ones, with its number among its kind. */
  readonly numbers: ReadonlyMap<string, number>;
}

/** What {@link outlineOf} needs beside the parts. */
export interface OutlineOptions {
  /** The ids of the parts whose inside is hidden. */
  readonly folded: ReadonlySet<string>;
  /** Finds the ways through a part. */
  readonly ways: WaysThrough;
}

/**
 * Returns the key of the row of an answer or a way.
 *
 * @param node - the id of the part
 * @param outcome - the id of the way
 * @returns the key
 */
export function keyOfWay(node: string, outcome: string): string {
  return `${node}/${outcome}`;
}

/** The key of the row at the end of the conversation. */
export const AT_END = "+";

/**
 * Orders the parts of a conversation as an outline.
 *
 * @remarks
 * It reads every part once, whatever is stored. A part that stands in a way that is gone, or inside itself, is among
 * the loose ones together with what stands in it, so nothing is ever missing from the two lists.
 *
 * @param nodes - the parts as they are stored
 * @param options - what is hidden, and the ways
 * @returns the outline
 */
export function outlineOf(nodes: readonly NodeJson[], options: OutlineOptions): Outline {
  const top: NodeJson[] = [];
  const inside = new Map<string, Map<string, NodeJson[]>>();
  const held: NodeJson[] = [];
  const known = new Set<string>();
  for (const node of nodes) {
    if (!isNode(node)) {
      top.push(node);
      continue;
    }
    known.add(node.id);
    const place = placeOf(node);
    if (place === undefined) {
      top.push(node);
      continue;
    }
    held.push(node);
    const ways = inside.get(place.node) ?? new Map<string, NodeJson[]>();
    inside.set(place.node, ways);
    const list = ways.get(place.outcome);
    if (list === undefined) ways.set(place.outcome, [node]);
    else list.push(node);
  }

  const shown = new Set<NodeJson>();
  const taken = new Set<string>();
  const counts = new Map<string, number>();
  const numbers = new Map<string, number>();
  const waysIn = new Map<string, ReadonlySet<string>>();

  const read = (roots: readonly NodeJson[], lost: boolean): readonly Row[] => {
    const rows: Row[] = [];
    /** What is still to do, the next last: a stack, so that no depth is too deep. */
    const open: (() => void)[] = [];
    const part = (node: NodeJson, level: number, position: number, size: number, hidden: boolean): void => {
      if (shown.has(node)) return;
      shown.add(node);
      const kind = isNode(node) ? node.kind : "";
      const number = (counts.get(kind) ?? 0) + 1;
      counts.set(kind, number);
      const id = isNode(node) ? node.id : "?";
      // Damaged conversations can have an id twice; only the first is the one that edits mean.
      const again = taken.has(id) || !isNode(node);
      const key = again ? `${id}~${String(shown.size)}` : id;
      taken.add(id);
      if (!again) numbers.set(id, number);
      const stand = { key, level, position, size };
      if (again) {
        if (!hidden) rows.push({ is: "part", ...stand, node, number, ways: 0, known: "all", folded: false, lost: lost && level === 1 });
        return;
      }
      const there = inside.get(id);
      const ways = options.ways(node, [...(there?.keys() ?? [])]);
      waysIn.set(id, new Set(ways.list));
      const folded = options.folded.has(id) && ways.list.length > 0;
      if (!hidden) rows.push({ is: "part", ...stand, node, number, ways: ways.list.length, known: ways.known, folded, lost: lost && level === 1 });
      const away = hidden || folded;
      const answers = new Map(answersOf(node).map((answer) => [answer.id, answer] as const));
      ways.list.forEach((outcome, at) => {
        const holds = { key: keyOfWay(id, outcome), level: level + 1, position: at + 1, size: ways.list.length };
        open.push(() => {
          const answer = answers.get(outcome);
          if (!away) rows.push(answer === undefined ? { is: "way", ...holds, node, outcome } : { is: "answer", ...holds, node, answer, number: at + 1, of: ways.list.length });
          const list = there?.get(outcome) ?? [];
          if (list.length === 0 && !away && ways.known !== "held") rows.push({ is: "new", key: `${holds.key}+`, level: level + 2, position: 1, size: 1, place: { node: id, outcome } });
          later(list, level + 2, away, 0);
        });
      });
      // The last put is the first done, so the ways just put go in from the back.
      open.push(...open.splice(open.length - ways.list.length, ways.list.length).reverse());
    };
    const later = (list: readonly NodeJson[], level: number, hidden: boolean, more: number): void => {
      for (let at = list.length - 1; at >= 0; at--) {
        const node = list[at];
        if (node !== undefined) open.push(() => part(node, level, at + 1, list.length + more, hidden));
      }
    };
    later(roots, 1, false, lost ? 0 : 1);
    for (let next = open.pop(); next !== undefined; next = open.pop()) next();
    if (!lost) rows.push({ is: "new", key: AT_END, level: 1, position: roots.length + 1, size: roots.length + 1 });
    return rows;
  };

  const rows = read(top, false);
  // The outermost first: what stands in them follows them.
  const roots = held.filter((node) => {
    const place = placeOf(node);
    return !shown.has(node) && place !== undefined && (!known.has(place.node) || (waysIn.has(place.node) && waysIn.get(place.node)?.has(place.outcome) !== true));
  });
  const loose = [...read(roots, true)];
  // Their own ways are known only now; whatever is left stands in a way that is gone there, or inside itself.
  const byId = new Map(held.map((node) => [isNode(node) ? node.id : "", node] as const));
  for (const node of held) {
    if (shown.has(node)) continue;
    const passed = new Set<NodeJson>();
    let outermost = node;
    while (!passed.has(outermost)) {
      passed.add(outermost);
      const above = byId.get(placeOf(outermost)?.node ?? "");
      if (above === undefined || shown.has(above)) break;
      outermost = above;
    }
    loose.push(...read([outermost], true), ...(shown.has(node) ? [] : read([node], true)));
  }
  return { rows, loose: standingTogether(loose), numbers };
}

/**
 * Counts the outermost loose rows anew, after they were read in several goes.
 *
 * @param rows - the rows
 * @returns the rows
 */
function standingTogether(rows: readonly Row[]): readonly Row[] {
  const size = rows.filter((row) => row.level === 1).length;
  let position = 0;
  return rows.map((row) => (row.level === 1 ? { ...row, position: ++position, size } : row));
}

/**
 * Tells whether two rows are drawn the same.
 *
 * @param left - the row before
 * @param right - the row now
 * @returns whether nothing that is drawn changed
 */
export function sameRow(left: Row, right: Row): boolean {
  const before = left as unknown as Readonly<Record<string, unknown>>;
  const after = right as unknown as Readonly<Record<string, unknown>>;
  const fields = Object.keys(after);
  return fields.length === Object.keys(before).length && fields.every((field) => field === "place" || before[field] === after[field]);
}

/**
 * Returns the id of the part a row belongs to.
 *
 * @param row - the row
 * @returns the id, or `null` for the end of the conversation
 */
export function partOf(row: Row): string | null {
  return row.is === "new" ? (row.place?.node ?? null) : row.node.id;
}
