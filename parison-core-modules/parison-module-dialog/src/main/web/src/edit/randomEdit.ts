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
 * Edits of a person who is in the middle of writing, picked at random, for tests.
 *
 * @packageDocumentation
 */

import type { ChaosRandom } from "@parison/module-sdk/testing";

import type { DialogContent, NodeJson } from "../script/document.ts";
import { answersOf } from "../script/script.ts";
import { addAnswer, changeAnswer, moveAnswer, removeAnswer } from "./answers.ts";
import { addToCast, removeFromCast } from "./cast.ts";
import { joined } from "./edit.ts";
import type { DialogEdit, Inside, Spot } from "./edit.ts";
import { addNode, changeNode, changeSpeaker, dissolveNode, moveNode, removeNode } from "./nodes.ts";
import { nodesIn, waysOf } from "./place.ts";

/** What a node of a module nobody knows stores, with fields and an order a careless copy would lose. */
export const STRANGE: Omit<NodeJson, "id"> = {
  z: [1, { b: null, a: "ß" }],
  kind: "contributed",
  payload: { version: 7, $payload: "acme.shop:haggle", data: { rounds: 3, "": 0, answers: [{ id: "x" }] } },
};

/**
 * Picks an edit.
 *
 * @param dialog - the conversation
 * @param random - the choices
 * @returns the edit
 */
export function randomEdit(dialog: DialogContent, random: ChaosRandom): DialogEdit {
  const { cast, nodes } = dialog;
  const places: readonly (Inside | undefined)[] = [undefined, ...nodes.flatMap((node) => (waysOf(node) ?? ["won"]).map((outcome) => ({ node: node.id, outcome })))];
  const place = random.pick(places);
  const near = nodesIn(nodes, place);
  const spot: Spot = { in: place, ...(random.chance(0.3) ? {} : { after: near.length === 0 || random.chance(0.2) ? null : random.pick(near).id }) };
  const speaker = cast.length === 0 || random.chance(0.2) ? undefined : random.pick(cast).id;
  const bodies: readonly Omit<NodeJson, "id">[] = [
    { kind: "line", line: speaker === undefined ? {} : { speaker } },
    { kind: "choice", choice: { answers: [{ id: random.id() }, { id: random.id() }] } },
    { kind: "if", when: { all: [] } },
    STRANGE,
  ];
  const added = addNode({ id: random.id(), ...random.pick(bodies) } as NodeJson, spot);
  if (nodes.length < 3) return added;
  const { id } = random.pick(nodes);
  const choices = nodes.filter((node) => answersOf(node).length > 0);
  const choice = choices.length === 0 ? undefined : random.pick(choices);
  const answer = choice === undefined ? "" : random.pick(answersOf(choice)).id;
  switch (random.int(13)) {
    case 0:
      return removeNode(id);
    case 1:
      return dissolveNode(id, ["then", "otherwise"]);
    case 2:
    case 3:
    case 4:
      return moveNode(id, spot);
    case 5:
      return changeNode(id, "name", `name ${String(random.int(9))}`, "name");
    case 6:
      return changeSpeaker(id, speaker);
    case 7:
      return choice === undefined ? added : addAnswer(choice.id, { id: random.id() }, answer);
    case 8:
      return choice === undefined ? added : random.chance(0.5) ? removeAnswer(choice.id, answer) : moveAnswer(choice.id, answer, random.chance(0.5) ? 1 : -1);
    case 9:
      return choice === undefined ? added : changeAnswer(choice.id, answer, "once", random.chance(0.5) ? true : undefined);
    case 10: {
      const member = { id: random.id(), who: { extra: `voice ${String(random.int(9))}` } };
      return joined([addToCast(member), added]);
    }
    case 11:
      return cast.length < 2 ? added : removeFromCast(random.pick(cast).id);
    default:
      return added;
  }
}

/**
 * Makes choices that are the same for the same seed.
 *
 * @param seed - the seed
 * @returns the choices
 */
export function choicesOf(seed: number): ChaosRandom {
  let state = seed | 0;
  let made = 0;
  const next = (): number => {
    state = (state + 0x6d2b79f5) | 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 2 ** 32;
  };
  return {
    int: (bound) => Math.floor(next() * bound),
    chance: (probability) => next() < probability,
    pick: (items) => items[Math.floor(next() * items.length)] as (typeof items)[number],
    id: () => `s${String(seed)}n${String((made += 1))}`,
  };
}
