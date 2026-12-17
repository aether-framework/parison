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
 * Tests that a script shows every node of a conversation exactly once, in reading order, whatever is stored.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { NodeJson } from "./document.ts";
import { scriptOf } from "./script.ts";
import type { ScriptRow } from "./script.ts";

/**
 * Writes rows in short: their depth and what they show.
 *
 * @param rows - the rows
 * @returns one text per row
 */
function short(rows: readonly ScriptRow[]): string[] {
  return rows.map((row) => `${row.depth} ${row.type === "node" ? row.node.id : row.type === "answer" ? `>${row.answer.id}` : row.way}`);
}

const line = (id: string, node?: string, outcome = "then"): NodeJson => ({ id, kind: "line", line: {}, ...(node === undefined ? {} : { in: { node, outcome } }) });

test("answers are followed by what belongs to them, and a condition by its two ways", () => {
  const script = scriptOf([
    { id: "ask", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
    line("after"),
    line("sad", "ask", "no"),
    { id: "check", kind: "if", when: {}, in: { node: "ask", outcome: "yes" } },
    line("other", "check", "otherwise"),
    line("good", "check", "then"),
  ]);

  assert.deepEqual(short(script.rows), ["0 ask", "1 >yes", "2 check", "3 then", "4 good", "3 otherwise", "4 other", "1 >no", "2 sad", "0 after"]);
  assert.deepEqual(script.loose, []);
});

test("nodes whose way is gone, under a line or in a circle are loose and not lost", () => {
  const script = scriptOf([
    line("hello"),
    line("under", "hello"),
    { id: "gone", kind: "if", when: {}, in: { node: "nobody", outcome: "then" } },
    line("inner", "gone"),
    { id: "a", kind: "if", when: {}, in: { node: "b", outcome: "then" } },
    { id: "b", kind: "if", when: {}, in: { node: "a", outcome: "then" } },
  ]);

  assert.deepEqual(short(script.rows), ["0 hello"]);
  assert.deepEqual(short(script.loose), ["0 under", "0 gone", "1 then", "2 inner", "0 a", "1 then", "2 b"]);
});

test("what stands inside a node of another module is shown below it", () => {
  const script = scriptOf([{ id: "toss", kind: "contributed", payload: {} }, line("won", "toss", "heads")]);

  assert.deepEqual(short(script.rows), ["0 toss", "1 inside", "2 won"]);
});

test("the ways of a node of another module stand in the order the module names them, and one it does not name comes last", () => {
  const toss: NodeJson = { id: "toss", kind: "contributed", payload: {} };
  const script = scriptOf([toss, line("old", "toss", "edge"), line("lost", "toss", "tails"), line("won", "toss", "heads")], (node) => (node === toss ? ["heads", "tails", "unused"] : []));

  assert.deepEqual(short(script.rows), ["0 toss", "1 inside", "2 won", "1 inside", "2 lost", "1 inside", "2 old"]);
  assert.deepEqual(script.rows.flatMap((row) => (row.type === "way" ? [row.outcome] : [])), ["heads", "tails", "edge"]);
});

test("a node whose place is null stands at the top, as on the server", () => {
  const script = scriptOf([{ id: "a", kind: "end", in: null }]);

  assert.deepEqual(short(script.rows), ["0 a"]);
  assert.deepEqual(script.loose, []);
});

test("40,000 nodes below one answer are read in a number of steps that grows with the nodes, not with their square", () => {
  const count = 40_000;
  const nodes: NodeJson[] = [{ id: "ask", kind: "choice", choice: { answers: [{ id: "yes" }] } }, ...Array.from({ length: count }, (_, at) => line(`n${at}`, "ask", "yes"))];
  const prototype = Array.prototype as { [Symbol.iterator]: () => ArrayIterator<unknown> };
  const original = prototype[Symbol.iterator];
  let steps = 0;
  // Every copy and every walk of a list goes through its iterator, so this counts the work whatever the machine does.
  prototype[Symbol.iterator] = function* counted(this: unknown[]): ArrayIterator<unknown> {
    for (let at = 0; at < this.length; at += 1) {
      steps += 1;
      if (steps > 20 * count) throw new Error("more than 20 steps for each node");
      yield this[at];
    }
  };
  try {
    assert.equal(scriptOf(nodes).rows.length, count + 2);
  } finally {
    prototype[Symbol.iterator] = original;
  }
  assert.ok(steps > count, "the walks were counted");
});

test("a very deep conversation is read to its end", () => {
  const nodes: NodeJson[] = Array.from({ length: 20_000 }, (_, at) => ({ id: `n${at}`, kind: "if", when: {}, ...(at === 0 ? {} : { in: { node: `n${at - 1}`, outcome: "then" } }) }));

  assert.equal(scriptOf(nodes).rows.filter((row) => row.type === "node").length, 20_000);
});

test("random conversations, broken ones too, show every node exactly once", () => {
  for (let seed = 1; seed <= 300; seed += 1) {
    let state = seed;
    const random = (below: number): number => {
      state = (state * 48_271) % 2_147_483_647;
      return state % below;
    };
    const kinds = ["line", "choice", "if", "contributed", "later", "jump"];
    const count = random(30);
    const nodes: NodeJson[] = Array.from({ length: count }, (_, at) => ({
      id: `n${random(10) === 0 ? 0 : at}`,
      kind: kinds[random(kinds.length)] ?? "line",
      choice: random(5) === 0 ? 7 : { answers: [{ id: "then" }, { id: "b" }] },
      ...(random(3) === 0 ? {} : { in: { node: `n${random(count + 2)}`, outcome: ["then", "otherwise", "b"][random(3)] ?? "b" } }),
    }));

    const script = scriptOf(nodes);

    const shown = [...script.rows, ...script.loose].flatMap((row) => (row.type === "node" ? [row.node] : []));
    assert.equal(shown.length, nodes.length, `seed ${seed}`);
    assert.equal(new Set(shown).size, nodes.length, `seed ${seed}`);
    const keys = [...script.rows, ...script.loose].map((row) => row.key);
    assert.equal(new Set(keys).size, keys.length, `seed ${seed}: the keys are unique`);
  }
});
