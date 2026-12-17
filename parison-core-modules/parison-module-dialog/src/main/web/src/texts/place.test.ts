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

import assert from "node:assert/strict";
import { describe, test } from "node:test";
import type { JsonPath } from "@parison/module-sdk";
import { choicesOf, randomEdit } from "../edit/randomEdit.ts";
import type { DialogContent } from "../script/document.ts";
import { answerSlot, lineSlot, placeOf } from "./place.ts";

/**
 * Follows a place the way the field for owned texts does: names by key, elements of a list by their id.
 *
 * @param content - the content
 * @param place - the place
 * @returns what lies there, or `undefined`
 */
function at(content: unknown, place: JsonPath): unknown {
  let value = content;
  for (const segment of place) {
    if (typeof segment === "object") {
      value = Array.isArray(value) ? value.find((each: unknown) => (each as { id?: unknown } | null)?.id === segment.id) : undefined;
    } else {
      value = (value as Record<string | number, unknown> | null | undefined)?.[segment];
    }
    if (value === undefined) return undefined;
  }
  return value;
}

/** A conversation to change at random. */
const START: DialogContent = {
  key: "bakery",
  cast: [{ id: "mira", who: { extra: "Mira" } }],
  nodes: [
    { id: "hello", kind: "line", line: { speaker: "mira" } },
    { id: "ask", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
  ],
};

describe("the place of a text", () => {
  test("leads to the line or the answer the text belongs to, whatever the conversation went through", () => {
    for (let seed = 1; seed <= 60; seed += 1) {
      const random = choicesOf(seed);
      let dialog = START;
      for (let step = 0; step < 40; step += 1) {
        dialog = randomEdit(dialog, random).apply(dialog);
        for (const node of dialog.nodes) {
          const line = placeOf(lineSlot(node.id));
          assert.notEqual(line, null, `seed ${String(seed)}: no place for ${node.id}`);
          assert.equal(at(dialog, line ?? []), node, `seed ${String(seed)}: the place of ${node.id} leads elsewhere`);
          const answers = (node.choice as { answers?: { id: string }[] } | undefined)?.answers ?? [];
          for (const answer of answers) {
            const place = placeOf(answerSlot(node.id, answer.id)) ?? [];
            assert.equal(at(dialog, place), answer, `seed ${String(seed)}: the place of ${node.id}/${answer.id} leads elsewhere`);
          }
        }
      }
    }
  });

  test("is the node for a line and the answer inside its choice for an answer", () => {
    assert.deepEqual(placeOf("n.hello"), ["nodes", { id: "hello" }]);
    assert.deepEqual(placeOf("n.ask.a.yes"), ["nodes", { id: "ask" }, "choice", "answers", { id: "yes" }]);
  });

  test("is none for a name no line or answer has", () => {
    for (const name of ["", "n.", "hello", "step.hello.text", "n.ask.a.", "n..a.yes", "n.shop.x.price", "n.ask.a.yes.b"]) {
      assert.equal(placeOf(name), null, name);
    }
  });
});
