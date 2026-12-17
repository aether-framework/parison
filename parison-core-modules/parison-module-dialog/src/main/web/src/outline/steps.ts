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
 * One step up or down for a part, and what a person was on when somebody else took it away.
 *
 * @packageDocumentation
 */

import type { Spot } from "../edit/edit.ts";
import { siblingBefore } from "../edit/nodes.ts";
import { nodeOf, nodesIn, placeOf } from "../edit/place.ts";
import type { NodeJson } from "../script/document.ts";
import { answersOf } from "../script/script.ts";

/**
 * Finds the spot one step away from a part: past its neighbor, and at the edge of an answer or a way out of it. So
 * every place can be reached with two keys.
 *
 * @param nodes - the stored nodes
 * @param id - the part
 * @param by - `-1` for up, `1` for down
 * @returns the spot, or `null` when the part is the first or the last of the conversation
 */
export function stepFrom(nodes: readonly NodeJson[], id: string, by: -1 | 1): Spot | null {
  const node = nodeOf(nodes, id);
  if (node === undefined) return null;
  const place = placeOf(node);
  const near = nodesIn(nodes, place);
  const at = near.indexOf(node);
  const next = near[at + by];
  if (next !== undefined) return { in: place, after: by === 1 ? next.id : (near[at - 2]?.id ?? null) };
  const holder = place === undefined ? undefined : nodeOf(nodes, place.node);
  if (holder === undefined) return null;
  return { in: placeOf(holder), after: by === 1 ? holder.id : (siblingBefore(nodes, holder) ?? null) };
}

/** What somebody took away. */
export interface TakenAway {
  /** The outermost part that is gone, or the choice whose answer is gone. */
  readonly node: string;
  /** The answer, when its choice is still there. */
  readonly answer?: string;
}

/**
 * Splits the key of a row into the part and the way.
 *
 * @param key - the key
 * @returns the ids; the way is absent for a part
 */
export function readKey(key: string): TakenAway {
  const [node = "", answer] = key.replace(/\+$/u, "").split("/");
  return answer === undefined ? { node } : { node, answer };
}

/**
 * Finds what was taken away around a row.
 *
 * @param before - the nodes as they were
 * @param after - the nodes now
 * @param key - the key of the row
 * @returns the outermost thing that is gone, or `null` when the row is still there or never was a part
 */
export function takenAway(before: readonly NodeJson[], after: readonly NodeJson[], key: string): TakenAway | null {
  const { node, answer } = readKey(key);
  const there = new Set(after.map((each) => (each as NodeJson | null)?.id));
  const lostAnswer = (id: string, way: string): TakenAway | null => {
    const now = nodeOf(after, id);
    const was = nodeOf(before, id);
    const had = was !== undefined && answersOf(was).some((each) => each.id === way);
    return now !== undefined && had && !answersOf(now).some((each) => each.id === way) ? { node: id, answer: way } : null;
  };
  let found: TakenAway | null = answer === undefined ? null : lostAnswer(node, answer);
  const seen = new Set<string>();
  for (let at = nodeOf(before, node); at !== undefined && !seen.has(at.id); ) {
    seen.add(at.id);
    const place = placeOf(at);
    const gone = !there.has(at.id);
    if (gone) found = { node: at.id };
    if (place === undefined) break;
    if (gone) found = lostAnswer(place.node, place.outcome) ?? found;
    at = nodeOf(before, place.node);
  }
  return found;
}
