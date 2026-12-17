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
 * Adding, changing, moving and removing the nodes of a conversation.
 *
 * @packageDocumentation
 */

import { isObject } from "../script/document.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { edit, MOST_NODES } from "./edit.ts";
import type { DialogEdit, EditName, Spot } from "./edit.ts";
import { heightOf, isGone, isNode, nodeOf, nodesIn, placed, placeOf, putAt, refusedAt, samePlace, withInner } from "./place.ts";
import { withField } from "./stored.ts";

/**
 * Returns a conversation with one node replaced.
 *
 * @param dialog - the conversation
 * @param node - the node as it is stored
 * @param changed - what comes in its place
 * @returns the conversation, the same object when the node is the same
 */
export function replaced(dialog: DialogContent, node: NodeJson, changed: NodeJson): DialogContent {
  return changed === node ? dialog : { ...dialog, nodes: dialog.nodes.map((each) => (each === node ? changed : each)) };
}

/**
 * Adds a node. When the place it was meant for is gone by now, it comes last in the conversation: what somebody wrote
 * never lands where nobody sees it.
 *
 * @param node - the node with a new id, from `stableId()`
 * @param spot - where; absent for the end of the conversation
 * @param name - what the undo history calls it
 * @returns the edit, which marks the node
 */
export function addNode(node: NodeJson, spot: Spot = {}, name: EditName = "add"): DialogEdit {
  return edit({ name, mark: node.id }, (dialog) => {
    if (nodeOf(dialog.nodes, node.id) !== undefined) return "nothing";
    if (dialog.nodes.length >= MOST_NODES) return "too-many-nodes";
    const refused = refusedAt(dialog.nodes, spot.in, 0);
    if (refused !== null && refused !== "gone") return refused;
    const at = refused === "gone" ? {} : spot;
    return { ...dialog, nodes: putAt(dialog.nodes, at, [placed(node, at.in)]) };
  });
}

/**
 * Changes one field of a node, such as its condition, its changes or its name. Every other field stays, also one this
 * version does not know.
 *
 * @param id - the node
 * @param field - the name of the field
 * @param value - the value; `undefined` takes the field away
 * @param name - what the undo history calls it
 * @returns the edit; changes of the same field that follow one another are undone together
 */
export function changeNode(id: string, field: string, value: unknown, name: EditName = "change"): DialogEdit {
  return edit({ name, coalesce: `${id}.${field}` }, (dialog) => {
    const node = nodeOf(dialog.nodes, id);
    return node === undefined ? "gone" : replaced(dialog, node, withField(node, field, value));
  });
}

/**
 * Gives a line to another speaker. A face belongs to a character, so it goes when the speaker changes.
 *
 * @param id - the line
 * @param speaker - the id of the cast member; `undefined` for the narrator
 * @returns the edit
 */
export function changeSpeaker(id: string, speaker: string | undefined): DialogEdit {
  return edit({ name: "speaker" }, (dialog) => {
    const node = nodeOf(dialog.nodes, id);
    if (node?.kind !== "line") return "gone";
    const line = isObject(node.line) ? node.line : {};
    if (line.speaker === speaker) return "nothing";
    return replaced(dialog, node, { ...node, line: withField(withField(line, "speaker", speaker), "expression", undefined) });
  });
}

/**
 * Chooses the face a speaker makes at a line.
 *
 * @param id - the line
 * @param speaker - the speaker the face belongs to; when the line has another one by now, nothing happens
 * @param expression - the face, or `undefined` for none
 * @returns the edit
 */
export function changeExpression(id: string, speaker: string, expression: unknown): DialogEdit {
  return edit({ name: "change" }, (dialog) => {
    const node = nodeOf(dialog.nodes, id);
    if (node?.kind !== "line" || !isObject(node.line) || node.line.speaker !== speaker) return "gone";
    const line = withField(node.line, "expression", expression);
    return line === node.line ? "nothing" : replaced(dialog, node, { ...node, line });
  });
}

/**
 * Changes the data of a node another module added. The data is changed as it is stored at that moment, so a field a
 * colleague changed meanwhile stays.
 *
 * @param id - the node
 * @param type - the type the data was shown for; when the node holds another one by now, nothing happens
 * @param change - makes the new data from the stored
 * @param field - the changed field; changes of the same field that follow one another are undone together
 * @returns the edit
 */
export function changeAdded(id: string, type: string, change: (data: unknown) => unknown, field: string): DialogEdit {
  return edit({ name: "change", coalesce: `${id}.payload.${field}` }, (dialog) => {
    const node = nodeOf(dialog.nodes, id);
    if (node === undefined || !isObject(node.payload) || node.payload.$payload !== type) return "gone";
    return replaced(dialog, node, { ...node, payload: withField(node.payload, "data", change(node.payload.data)) });
  });
}

/**
 * Puts back nodes somebody removed, as they were.
 *
 * @param before - the nodes as they were stored before
 * @param id - the node; what stood in it comes back with it
 * @returns the edit: the node stands behind the nearest one that stood before it, or at the end of the conversation
 *   when the place it stood in is gone
 */
export function putBack(before: readonly NodeJson[], id: string): DialogEdit {
  return edit({ name: "bringBack", mark: id }, (dialog) => {
    const { nodes } = dialog;
    const root = nodeOf(before, id);
    if (root === undefined) return "nothing";
    const held = withInner(before, [id]);
    if (nodeOf(nodes, id) !== undefined) {
      // The node itself is there, and somebody took what lay in it: each missing part goes back where it lay.
      const missing = before.filter((node) => isNode(node) && held.has(node.id) && node.id !== id && nodeOf(nodes, node.id) === undefined);
      if (missing.length === 0) return "nothing";
      if (nodes.length + missing.length > MOST_NODES) return "too-many-nodes";
      let list = nodes;
      for (const node of missing) {
        const place = placeOf(node);
        if (isGone(list, place) || refusedAt(list, place, 0) !== null) continue;
        const siblings = nodesIn(before, place);
        const there = siblings.slice(0, siblings.indexOf(node)).findLast((each) => nodesIn(list, place).some((now) => now.id === each.id));
        list = putAt(list, { in: place, after: there?.id ?? null }, [node]);
      }
      return list === nodes ? "nothing" : { ...dialog, nodes: list };
    }
    const back = before.filter((node) => isNode(node) && held.has(node.id) && nodeOf(nodes, node.id) === undefined);
    if (nodes.length + back.length > MOST_NODES) return "too-many-nodes";
    const place = placeOf(root);
    const refused = refusedAt(nodes, place, heightOf(before, id));
    if (refused !== null && refused !== "gone") return refused;
    const spot = refused === "gone" ? undefined : place;
    const siblings = nodesIn(before, place);
    const there = siblings.slice(0, siblings.indexOf(root)).findLast((node) => nodesIn(nodes, place).some((each) => each.id === node.id));
    const after = refused === "gone" ? {} : { after: there?.id ?? null };
    return { ...dialog, nodes: putAt(nodes, { in: spot, ...after }, back.map((node) => (node === root ? placed(node, spot) : node))) };
  });
}

/**
 * Moves a node to another spot, with everything that lies in it.
 *
 * @param id - the node
 * @param spot - where
 * @param name - `bringBack` for a node that had no place
 * @returns the edit, which marks the node
 */
export function moveNode(id: string, spot: Spot, name: EditName = "move"): DialogEdit {
  return edit({ name, mark: id }, (dialog) => {
    const { nodes } = dialog;
    const node = nodeOf(nodes, id);
    if (node === undefined) return "gone";
    const moved = withInner(nodes, [id]);
    if (spot.in !== undefined && moved.has(spot.in.node)) return "into-itself";
    const refused = refusedAt(nodes, spot.in, heightOf(nodes, id));
    if (refused !== null) return refused;
    // One that stands inside itself frees only itself: the node around it keeps its place in this one.
    const taken = nodes.filter((each) => isNode(each) && moved.has(each.id)).map((each) => (each === node ? placed(each, spot.in) : each));
    const rest = nodes.filter((each) => !isNode(each) || !moved.has(each.id));
    const after = spot.after === id ? (siblingBefore(nodes, node) ?? null) : spot.after;
    const list = putAt(rest, { in: spot.in, ...(after === undefined ? {} : { after }) }, taken);
    return list.every((each, index) => each === nodes[index]) ? "nothing" : { ...dialog, nodes: list };
  });
}

/**
 * Finds the node before another in the same place.
 *
 * @param nodes - the stored nodes
 * @param node - the node
 * @returns the id, or `undefined` for the first one
 */
export function siblingBefore(nodes: readonly NodeJson[], node: NodeJson): string | undefined {
  const siblings = nodesIn(nodes, placeOf(node));
  return siblings[siblings.indexOf(node) - 1]?.id;
}

/**
 * Removes a node with everything that lies in it.
 *
 * @param id - the node
 * @returns the edit; its count is for the undo history only when the caller knows it
 */
export function removeNode(id: string): DialogEdit {
  return edit({ name: "remove" }, (dialog) => {
    if (nodeOf(dialog.nodes, id) === undefined) return "gone";
    const gone = withInner(dialog.nodes, [id]);
    return { ...dialog, nodes: dialog.nodes.filter((node) => !isNode(node) || !gone.has(node.id)) };
  });
}

/**
 * Removes a node and keeps what lies in it: the nodes of its ways take its place, one way after the other.
 *
 * @param id - the node
 * @param ways - the ways in the order people see them; nodes in any other way follow
 * @returns the edit, which marks the first node that was in it
 */
export function dissolveNode(id: string, ways: readonly string[]): DialogEdit {
  return edit({ name: "dissolve" }, (dialog) => {
    const { nodes } = dialog;
    const holder = nodeOf(nodes, id);
    if (holder === undefined) return "gone";
    const all = withInner(nodes, [id]);
    const place = placeOf(holder);
    // Around a node that stands inside itself there is nothing to take its place in.
    if (place !== undefined && all.has(place.node)) return "into-itself";
    const rank = (node: NodeJson): number => {
      const at = ways.indexOf(placeOf(node)?.outcome ?? "");
      return at === -1 ? ways.length : at;
    };
    // What lies in a way that is gone is shown under the block nowhere, so it does not move into the block's place.
    const roots = nodes.filter((node) => isNode(node) && placeOf(node)?.node === id && !isGone(nodes, placeOf(node))).toSorted((left, right) => rank(left) - rank(right));
    const taken = roots.flatMap((root) => {
      const held = withInner(nodes, [root.id]);
      return nodes.filter((node) => isNode(node) && held.has(node.id)).map((node) => (node === root ? placed(node, place) : node));
    });
    const rest = nodes.filter((node) => !isNode(node) || !all.has(node.id));
    return { ...dialog, nodes: putAt(rest, { in: place, after: siblingBefore(nodes, holder) ?? null }, taken) };
  });
}

/**
 * Returns the spot right behind a node, in the same place.
 *
 * @param nodes - the stored nodes
 * @param id - the node
 * @returns the spot; the end of the conversation when the node is gone
 */
export function behind(nodes: readonly NodeJson[], id: string): Spot {
  const node = nodeOf(nodes, id);
  return node === undefined ? {} : { in: placeOf(node), after: id };
}

/**
 * Tells whether a spot and a node's present place are the same spot, so that moving it there would do nothing.
 *
 * @param nodes - the stored nodes
 * @param id - the node
 * @param spot - the spot
 * @returns whether the node already stands there
 */
export function standsAt(nodes: readonly NodeJson[], id: string, spot: Spot): boolean {
  const node = nodeOf(nodes, id);
  if (node === undefined || !samePlace(placeOf(node), spot.in)) return false;
  return spot.after === undefined ? nodesIn(nodes, spot.in).at(-1) === node : spot.after === id || (siblingBefore(nodes, node) ?? null) === spot.after;
}
