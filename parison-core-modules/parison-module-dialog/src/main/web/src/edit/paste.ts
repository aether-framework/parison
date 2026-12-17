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
 * Copies parts with what lies in them, and puts the copies in again with ids of their own.
 *
 * @packageDocumentation
 */

import { answerSlot, lineSlot } from "../texts/place.ts";
import { isObject } from "../script/document.ts";
import type { NodeJson } from "../script/document.ts";
import { edit, MOST_NODES } from "./edit.ts";
import type { DialogEdit, Spot } from "./edit.ts";
import { heightOf, isNode, placed, placeOf, putAt, refusedAt, withInner } from "./place.ts";

/** Parts that were copied: the outermost one first, then what lies in it, in the conversation's order. */
export interface CopiedParts {
  /** The nodes as they were stored when they were copied. */
  readonly nodes: readonly NodeJson[];
}

/** Copies put in again, with the names of their texts. */
export interface FreshParts {
  /** The nodes with ids of their own; the outermost one first, still naming the place it was copied from. */
  readonly nodes: readonly NodeJson[];
  /** The name of each text of a copied line or answer, by the name of the text it was copied from. */
  readonly slots: ReadonlyMap<string, string>;
}

/**
 * Copies a part with everything that lies in it.
 *
 * @param nodes - the stored nodes
 * @param id - the part
 * @returns the copy; no nodes when the part is gone
 */
export function copyParts(nodes: readonly NodeJson[], id: string): CopiedParts {
  const top = nodes.find((node) => isNode(node) && node.id === id);
  if (top === undefined) return { nodes: [] };
  const inner = withInner(nodes, [id]);
  return { nodes: [top, ...nodes.filter((node) => node !== top && isNode(node) && inner.has(node.id))] };
}

/**
 * Returns the answers of a choice.
 *
 * @param node - the node
 * @returns the answers; none for another kind
 */
function answersOf(node: NodeJson): readonly Readonly<Record<string, unknown>>[] {
  const choice = node.choice;
  if (node.kind !== "choice" || !isObject(choice) || !Array.isArray(choice.answers)) return [];
  return (choice.answers as unknown[]).filter(isObject);
}

/**
 * Gives copied parts ids of their own: every node and every answer. What lies in a copied part lies in its copy, and a
 * jump to a copied part jumps to its copy; a jump to a part that was not copied still goes there.
 *
 * @param copied - the copied parts
 * @param ids - hands out new ids, from `stableId()`
 * @returns the copies and the names of their texts
 */
export function freshParts(copied: CopiedParts, ids: () => string): FreshParts {
  const nodeIds = new Map<string, string>();
  const answerIds = new Map<string, string>();
  for (const node of copied.nodes) {
    nodeIds.set(node.id, ids());
    for (const answer of answersOf(node)) if (typeof answer.id === "string") answerIds.set(`${node.id}/${answer.id}`, ids());
  }
  const slots = new Map<string, string>();
  const nodes = copied.nodes.map((node) => {
    const id = nodeIds.get(node.id) ?? node.id;
    if (node.kind === "line") slots.set(lineSlot(node.id), lineSlot(id));
    const changed: Record<string, unknown> = { ...node, id };
    const place = placeOf(node);
    const holder = place === undefined ? undefined : nodeIds.get(place.node);
    if (place !== undefined && holder !== undefined) {
      changed.in = { node: holder, outcome: answerIds.get(`${place.node}/${place.outcome}`) ?? place.outcome };
    }
    if (node.kind === "jump" && typeof node.target === "string") changed.target = nodeIds.get(node.target) ?? node.target;
    if (node.kind === "choice" && isObject(node.choice)) {
      const answers = answersOf(node).map((answer) => {
        const fresh = typeof answer.id === "string" ? answerIds.get(`${node.id}/${answer.id}`) : undefined;
        if (fresh === undefined || typeof answer.id !== "string") return answer;
        slots.set(answerSlot(node.id, answer.id), answerSlot(id, fresh));
        return { ...answer, id: fresh };
      });
      changed.choice = { ...node.choice, answers };
    }
    return changed as NodeJson;
  });
  return { nodes, slots };
}

/**
 * Puts copies in at a spot, in one step of the undo history. When the place is gone by now, they come last in the
 * conversation, as an added part does.
 *
 * @param fresh - the copies, from {@link freshParts}
 * @param spot - where; absent for the end of the conversation
 * @returns the edit, which marks the outermost copy
 */
export function pasteParts(fresh: FreshParts, spot: Spot = {}): DialogEdit {
  const [top, ...inner] = fresh.nodes;
  return edit({ name: "paste", ...(top === undefined ? {} : { mark: top.id }), count: fresh.nodes.length }, (dialog) => {
    if (top === undefined || dialog.nodes.some((node) => isNode(node) && fresh.nodes.some((each) => each.id === node.id))) return "nothing";
    if (dialog.nodes.length + fresh.nodes.length > MOST_NODES) return "too-many-nodes";
    const refused = refusedAt(dialog.nodes, spot.in, heightOf(fresh.nodes, top.id));
    if (refused !== null && refused !== "gone") return refused;
    const at = refused === "gone" ? {} : spot;
    return { ...dialog, nodes: putAt(dialog.nodes, at, [placed(top, at.in), ...inner]) };
  });
}

