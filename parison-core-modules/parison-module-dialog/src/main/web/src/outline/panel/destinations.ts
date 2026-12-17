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
 * Where a part can go, and at which parts a conversation can go on.
 *
 * @packageDocumentation
 */

import type { Spot } from "../../edit/edit.ts";
import { siblingBefore } from "../../edit/nodes.ts";
import { isNode, nodeOf, placeOf, samePlace, withInner } from "../../edit/place.ts";
import type { DialogContent, NodeJson } from "../../script/document.ts";
import type { SpeakerName } from "../../script/useSpeakers.ts";
import { isObject } from "../../script/document.ts";
import { outlineOf } from "../rows.ts";
import type { WaysThrough } from "../ways.ts";
import type { Choice } from "./PlacePicker.tsx";

/** What the places are named with. */
export interface Naming {
  /** Finds the ways through a part. */
  readonly ways: WaysThrough;
  /** Names a part. */
  readonly partName: (node: NodeJson) => string;
  /** Names somebody in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Names a way through a part. */
  readonly wayName: (node: NodeJson, outcome: string) => string;
  /** Writes the name of a spot. */
  readonly say: (spot: "behind" | "beginning" | "into", values: { readonly place: string; readonly way: string }) => string;
}

/**
 * Tells a line from the others by who speaks it.
 *
 * @param node - the part
 * @param naming - names the speaker
 * @returns the speaker, or nothing for other parts
 */
function speakerOf(node: NodeJson, naming: Naming): { readonly description?: string } {
  return node.kind === "line" && isObject(node.line) ? { description: naming.nameOf(node.line.speaker).text } : {};
}

/**
 * Returns the parts a conversation can go on at.
 *
 * @param dialog - the conversation
 * @param self - the part that leads there, which is not one of them; absent for a new one
 * @param naming - what the places are named with
 * @returns the ids, in reading order
 */
export function targetsOf(dialog: DialogContent, self: string | undefined, naming: Naming): readonly Choice<string>[] {
  return outlineOf(dialog.nodes, { folded: new Set(), ways: naming.ways }).rows.flatMap((row) =>
    row.is === "part" && row.key === row.node.id && row.node.id !== self ? [{ value: row.node.id, label: naming.partName(row.node), ...speakerOf(row.node, naming) }] : [],
  );
}

/**
 * Returns the spots a part can be moved to: behind every part and into every way that is not in it, and the beginning.
 *
 * @param dialog - the conversation
 * @param id - the part
 * @param naming - what the places are named with
 * @returns the spots, in reading order, without the one it stands at
 */
export function spotsFor(dialog: DialogContent, id: string, naming: Naming): readonly Choice<Spot>[] {
  const { nodes } = dialog;
  const self = nodeOf(nodes, id);
  const inside = withInner(nodes, [id]);
  const before = self === undefined ? undefined : siblingBefore(nodes, self);
  const lost = self !== undefined && placeOf(self) !== undefined && !nodes.some((node) => isNode(node) && node.id === placeOf(self)?.node);
  const { rows } = outlineOf(nodes, { folded: new Set(), ways: naming.ways });
  const held = new Set(rows.flatMap((row) => (row.is === "part" && row.known === "held" ? [row.node.id] : [])));
  const spots: Choice<Spot>[] = [];
  const atTop = self !== undefined && placeOf(self) === undefined;
  if (!atTop || before !== undefined) spots.push({ value: { after: null }, label: naming.say("beginning", { place: "", way: "" }) });
  for (const row of rows) {
    if (row.is === "new" || inside.has(row.node.id)) continue;
    if (row.is === "part") {
      const place = placeOf(row.node);
      if (row.key !== row.node.id || row.node.id === before || (place !== undefined && held.has(place.node) && !(self !== undefined && samePlace(place, placeOf(self))))) continue;
      spots.push({ value: { ...(place === undefined ? {} : { in: place }), after: row.node.id }, label: naming.say("behind", { place: naming.partName(row.node), way: "" }), ...speakerOf(row.node, naming) });
    } else {
      const outcome = row.is === "answer" ? row.answer.id : row.outcome;
      const here = { node: row.node.id, outcome };
      if (held.has(row.node.id) || (!lost && before === undefined && samePlace(here, self === undefined ? undefined : placeOf(self)))) continue;
      spots.push({ value: { in: here, after: null }, label: naming.say("into", { place: naming.partName(row.node), way: naming.wayName(row.node, outcome) }) });
    }
  }
  return spots;
}
