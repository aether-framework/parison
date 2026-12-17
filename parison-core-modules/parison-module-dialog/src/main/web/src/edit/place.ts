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
 * Where nodes lie in a conversation, read from the stored list.
 *
 * @packageDocumentation
 */

import { isObject } from "../script/document.ts";
import type { NodeJson } from "../script/document.ts";
import { answersOf } from "../script/script.ts";
import { MOST_DEPTH } from "./edit.ts";
import type { Inside, Refusal, Spot } from "./edit.ts";
import { without } from "./stored.ts";

/** The kinds of nodes nothing can stand inside. */
const HOLDS_NOTHING: ReadonlySet<unknown> = new Set(["line", "change", "jump", "call", "end"]);

/** A place no node offers, for one whose stored place cannot be read. */
const NOWHERE: Inside = { node: "", outcome: "" };

/**
 * Tells whether an element of the stored list is a node that can be named.
 *
 * @param node - the element
 * @returns whether it has an id
 */
export function isNode(node: unknown): node is NodeJson {
  return isObject(node) && typeof node.id === "string";
}

/**
 * Finds a node.
 *
 * @param nodes - the stored nodes
 * @param id - its id
 * @returns the node, or `undefined`
 */
export function nodeOf(nodes: readonly NodeJson[], id: string): NodeJson | undefined {
  return nodes.find((node) => isNode(node) && node.id === id);
}

/**
 * Returns where a node lies.
 *
 * @param node - the node
 * @returns the place; `undefined` at the top of the conversation
 */
export function placeOf(node: NodeJson): Inside | undefined {
  const place: unknown = node.in;
  if (place === undefined || place === null) return undefined;
  return isObject(place) && typeof place.node === "string" && typeof place.outcome === "string" ? (place as unknown as Inside) : NOWHERE;
}

/**
 * Returns the ways through a node.
 *
 * @param node - the node
 * @returns the ids of its ways in order, none when nothing can stand inside it, or `null` when only the module that
 * added the node knows
 */
export function waysOf(node: NodeJson): readonly string[] | null {
  if (node.kind === "choice") return answersOf(node).map((answer) => answer.id);
  if (node.kind === "if") return ["then", "otherwise"];
  return HOLDS_NOTHING.has(node.kind) ? [] : null;
}

/**
 * Tells whether two places are the same.
 *
 * @param left - the one
 * @param right - the other
 * @returns whether it is the same way through the same node, or the top of the conversation for both
 */
export function samePlace(left: Inside | undefined, right: Inside | undefined): boolean {
  return left?.node === right?.node && left?.outcome === right?.outcome;
}

/**
 * Returns the nodes that lie directly in a place, in order.
 *
 * @param nodes - the stored nodes
 * @param place - the place; `undefined` for the top of the conversation
 * @returns the nodes
 */
export function nodesIn(nodes: readonly NodeJson[], place: Inside | undefined): readonly NodeJson[] {
  return nodes.filter((node) => isNode(node) && samePlace(placeOf(node), place));
}

/**
 * Returns nodes with everything that lies in them. A node in a way that is gone, such as an answer somebody deleted
 * while a colleague added a node to it, is shown nowhere under its holder and does not belong to it.
 *
 * @param nodes - the stored nodes
 * @param ids - the nodes
 * @returns the ids of all of them
 */
export function withInner(nodes: readonly NodeJson[], ids: Iterable<string>): ReadonlySet<string> {
  const all = new Set(ids);
  const inner = new Map<string, string[]>();
  const holders = new Map<string, NodeJson>();
  for (const node of nodes) if (isNode(node)) holders.set(node.id, node);
  for (const node of nodes) {
    const place = isNode(node) ? placeOf(node) : undefined;
    if (place === undefined) continue;
    const holder = holders.get(place.node);
    if (holder === undefined || waysOf(holder)?.includes(place.outcome) === false) continue;
    const list = inner.get(place.node);
    if (list === undefined) inner.set(place.node, [node.id]);
    else list.push(node.id);
  }
  // A set that grows while it is walked hands out what was added, each id once.
  for (const id of all) for (const each of inner.get(id) ?? []) all.add(each);
  return all;
}

/**
 * Returns how many nodes lie around a place.
 *
 * @param nodes - the stored nodes
 * @param place - the place
 * @returns the number, 0 for the top of the conversation
 */
export function depthOf(nodes: readonly NodeJson[], place: Inside | undefined): number {
  const seen = new Set<string>();
  for (let at = place; at !== undefined && !seen.has(at.node); ) {
    seen.add(at.node);
    const holder = nodeOf(nodes, at.node);
    at = holder === undefined ? undefined : placeOf(holder);
  }
  return seen.size;
}

/**
 * Returns how many levels lie below a node.
 *
 * @param nodes - the stored nodes
 * @param id - the node
 * @returns the number, 0 when nothing lies in it
 */
export function heightOf(nodes: readonly NodeJson[], id: string): number {
  const seen = new Set([id]);
  for (let level = new Set([id]), height = 0; ; height += 1) {
    const next = new Set<string>();
    for (const node of nodes) {
      const place = isNode(node) && !seen.has(node.id) ? placeOf(node) : undefined;
      if (place !== undefined && level.has(place.node)) next.add(node.id);
    }
    if (next.size === 0) return height;
    for (const each of next) seen.add(each);
    level = next;
  }
}

/**
 * Tells whether a place is no longer there: its node, or the way through it, such as an answer somebody deleted.
 *
 * @param nodes - the nodes
 * @param place - the place; `undefined` for the top of the conversation
 * @returns whether it is gone; the ways of a node only its module knows count as there
 */
export function isGone(nodes: readonly NodeJson[], place: Inside | undefined): boolean {
  if (place === undefined) return false;
  const holder = nodeOf(nodes, place.node);
  return holder === undefined || waysOf(holder)?.includes(place.outcome) === false;
}

/**
 * Tells whether nodes can lie in a place.
 *
 * @param nodes - the stored nodes
 * @param place - the place
 * @param height - how many levels lie below the node that comes there
 * @returns why not, or `null`
 */
export function refusedAt(nodes: readonly NodeJson[], place: Inside | undefined, height: number): Refusal | null {
  if (isGone(nodes, place)) return "gone";
  return depthOf(nodes, place) + height > MOST_DEPTH ? "too-deep" : null;
}

/**
 * Puts nodes into the stored list so that they come right after the spot's neighbor, behind everything that lies in it.
 * No other node changes.
 *
 * @param nodes - the stored nodes, without the ones put in
 * @param spot - the spot; when its neighbor is gone, the nodes come last in the place
 * @param added - the nodes, the outermost ones already naming the place
 * @returns the new list
 */
export function putAt(nodes: readonly NodeJson[], spot: Spot, added: readonly NodeJson[]): readonly NodeJson[] {
  const siblings = nodesIn(nodes, spot.in);
  const known = spot.after === undefined ? siblings.length - 1 : spot.after === null ? -1 : siblings.findIndex((node) => node.id === spot.after);
  const before = spot.after !== null && known === -1 ? siblings.length - 1 : known;
  const previous = siblings[before];
  const next = siblings[before + 1];
  const behind = (id: string): number => {
    const held = withInner(nodes, [id]);
    return nodes.findLastIndex((node) => isNode(node) && held.has(node.id)) + 1;
  };
  let index = next === undefined ? nodes.length : nodes.indexOf(next);
  if (previous !== undefined) index = Math.min(index, behind(previous.id));
  else if (next === undefined && spot.in !== undefined) index = behind(spot.in.node);
  return [...nodes.slice(0, index), ...added, ...nodes.slice(index)];
}

/**
 * Returns a node with another place.
 *
 * @param node - the node
 * @param place - the place; `undefined` for the top of the conversation
 * @returns the same node when it lies there already
 */
export function placed(node: NodeJson, place: Inside | undefined): NodeJson {
  if (samePlace(placeOf(node), place)) return node;
  const rest = without(node, "in");
  return (place === undefined ? rest : { ...rest, in: { node: place.node, outcome: place.outcome } }) as unknown as NodeJson;
}
