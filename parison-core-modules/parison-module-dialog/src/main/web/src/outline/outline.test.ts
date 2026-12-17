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
 * Tests of the outline: every part stands in it exactly once, whatever is stored, and the place a person is at is
 * never lost.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { NodeKindJson } from "../api.ts";
import { addAnswer, putBackAnswer, removeAnswer } from "../edit/answers.ts";
import { addNode, changeAdded, moveNode, putBack, removeNode } from "../edit/nodes.ts";
import { choicesOf, randomEdit, STRANGE } from "../edit/randomEdit.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { freshNode } from "./fresh.ts";
import { heirOf } from "./here/here.ts";
import { AT_END, outlineOf } from "./rows.ts";
import type { Outline, Row } from "./rows.ts";
import { nextSpeaker, typedSpeaker } from "./speaker.ts";
import { stepFrom, takenAway } from "./steps.ts";
import { waysThrough, withToldWays } from "./ways.ts";

/** Nothing another module adds is known. */
const OFF = waysThrough(() => undefined);

/**
 * Makes a line.
 *
 * @param id - its id
 * @param place - the place as `node/way`, absent for the top
 * @param speaker - who speaks
 * @returns the node
 */
function line(id: string, place?: string, speaker = "mira"): NodeJson {
  const [node, outcome] = place?.split("/") ?? [];
  return { id, kind: "line", line: { speaker }, ...(node === undefined || outcome === undefined ? {} : { in: { node, outcome } }) };
}

/** A conversation with something in every way. */
const DIALOG: DialogContent = {
  key: "bakery",
  cast: [
    { id: "mira", who: { extra: "Mira" } },
    { id: "you", who: { player: true } },
    { id: "tom", who: { extra: "Tom" } },
  ],
  nodes: [
    line("hello"),
    { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }, { id: "leave" }] } },
    line("thanks", "ask/buy"),
    { id: "check", kind: "if", when: { all: [] }, in: { node: "ask", outcome: "buy" } },
    line("rich", "check/then"),
    line("last"),
  ],
};

/**
 * Orders parts.
 *
 * @param nodes - the parts
 * @param folded - the hidden ones
 * @returns the outline
 */
function outline(nodes: readonly NodeJson[], ...folded: readonly string[]): Outline {
  return outlineOf(nodes, { folded: new Set(folded), ways: OFF });
}

/**
 * Writes rows as their keys, each with its level.
 *
 * @param rows - the rows
 * @returns the text
 */
function read(rows: readonly Row[]): string {
  return rows.map((row) => `${String(row.level)}:${row.key}`).join(" ");
}

describe("the rows", () => {
  test("every answer and every way is there, and an empty one offers a place", () => {
    assert.equal(
      read(outline(DIALOG.nodes).rows),
      "1:hello 1:ask 2:ask/buy 3:thanks 3:check 4:check/then 5:rich 4:check/otherwise 5:check/otherwise+ 2:ask/leave 3:ask/leave+ 1:last 1:+",
    );
  });

  test("each row says where it stands among those beside it", () => {
    const { rows } = outline(DIALOG.nodes);
    const standing = (key: string): readonly number[] => rows.filter((row) => row.key === key).map((row) => [row.position, row.size]).flat();
    assert.deepEqual([standing("hello"), standing("last"), standing(AT_END), standing("check"), standing("ask/leave")], [[1, 4], [3, 4], [4, 4], [2, 2], [2, 2]]);
  });

  test("hiding what is inside keeps the numbers of the lines", () => {
    const open = outline(DIALOG.nodes);
    const closed = outline(DIALOG.nodes, "ask");
    assert.equal(read(closed.rows), "1:hello 1:ask 1:last 1:+");
    assert.deepEqual([...closed.numbers], [...open.numbers]);
    assert.equal(closed.numbers.get("last"), 4);
  });

  test("a part without a place stands apart with everything in it", () => {
    const { rows, loose } = outline(DIALOG.nodes.filter((node) => node.id !== "ask"));
    assert.equal(read(rows), "1:hello 1:last 1:+");
    assert.equal(read(loose), "1:thanks 1:check 2:check/then 3:rich 2:check/otherwise 3:check/otherwise+");
    assert.deepEqual(loose.flatMap((row) => (row.is === "part" && row.lost ? [row.node.id] : [])), ["thanks", "check"]);
  });

  test("parts that stand inside each other are not lost", () => {
    const { loose } = outline([line("in", "b/then"), { id: "a", kind: "if", when: {}, in: { node: "b", outcome: "then" } }, { id: "b", kind: "if", when: {}, in: { node: "a", outcome: "then" } }]);
    assert.deepEqual(loose.filter((row) => row.is === "part").map((row) => row.key).toSorted(), ["a", "b", "in"]);
  });

  test("a part of a module that is off shows the ways in use and offers no new one", () => {
    const { rows } = outline([{ id: "shop", ...STRANGE } as NodeJson, line("won", "shop/won")]);
    assert.equal(read(rows), "1:shop 2:shop/won 3:won 1:+");
    assert.equal(rows[0]?.is === "part" ? rows[0].known : "", "held");
  });

  test("a part whose own data decides says that it may have more ways", () => {
    const kind = { type: "acme.shop:haggle", title: {}, sentence: {}, version: 7, container: true, schema: {} } as NodeKindJson;
    const shop = { id: "shop", ...STRANGE } as NodeJson;
    assert.deepEqual(waysThrough(() => kind)(shop, ["won"]), { list: ["won"], known: "own" });
    assert.deepEqual(waysThrough(() => ({ ...kind, outcomes: [{ id: "lost" }, { id: "won" }] }))(shop, ["won", "old"]), { list: ["lost", "won", "old"], known: "all" });
    assert.deepEqual(waysThrough(() => ({ ...kind, container: false }))(shop, []), { list: [], known: "all" });
  });

  test("the ways the server read from a part's own data are all of its ways, with their titles", () => {
    const kind = { type: "acme.shop:haggle", title: {}, sentence: {}, version: 7, container: true, schema: {} } as NodeKindJson;
    const shop = { id: "shop", ...STRANGE } as NodeJson;
    const told = new Map([["shop", { state: "known", ways: [{ outcome: "lost", title: { text: "Lost", translations: { de: "Verloren" } } }, { outcome: "won" }] }]]);
    const kindOf = withToldWays(() => kind, told);
    assert.deepEqual(waysThrough(kindOf)(shop, ["won", "old"]), { list: ["lost", "won", "old"], known: "all" });
    assert.deepEqual(kindOf(shop)?.outcomes, [{ id: "lost", title: { en: "Lost", de: "Verloren" } }, { id: "won" }]);
    const other = { ...shop, id: "other" };
    assert.deepEqual(waysThrough(kindOf)(other, ["won"]), { list: ["won"], known: "own" });
  });

  test("a part whose data the server cannot read, or whose module is off there, is held", () => {
    const kind = { type: "acme.shop:haggle", title: {}, sentence: {}, version: 7, container: true, schema: {} } as NodeKindJson;
    const shop = { id: "shop", ...STRANGE } as NodeJson;
    for (const state of ["module-off", "unreadable", "too-many", "a-code-of-later"]) {
      const kindOf = withToldWays(() => kind, new Map([["shop", { state, ways: [] }]]));
      assert.deepEqual(waysThrough(kindOf)(shop, ["won"]), { list: ["won"], known: "held" }, state);
    }
    const line = { id: "a", kind: "line", line: {} } as NodeJson;
    assert.equal(withToldWays(() => undefined, new Map([["a", { state: "known", ways: [{ outcome: "x" }] }]]))(line), undefined);
  });

  test("whatever is stored, every part is there once and every key is its own", () => {
    for (let seed = 1; seed <= 60; seed += 1) {
      const random = choicesOf(seed);
      let dialog = DIALOG;
      for (let step = 0; step < 40; step += 1) {
        dialog = randomEdit(dialog, random).apply(dialog);
        // Damage: parts whose holder is gone, an id twice, something that is no part.
        const nodes = [...dialog.nodes.filter(() => random.chance(0.95)), ...(random.chance(0.2) ? structuredClone(dialog.nodes.slice(0, 1)) : []), ...(random.chance(0.1) ? [null as unknown as NodeJson] : [])];
        const { rows, loose } = outline(nodes);
        const all = [...rows, ...loose];
        assert.equal(new Set(all.map((row) => row.key)).size, all.length, `seed ${String(seed)}: a key twice`);
        const parts = all.flatMap((row) => (row.is === "part" ? [row.node] : []));
        assert.equal(parts.length, nodes.length, `seed ${String(seed)}: ${String(nodes.length)} parts, ${String(parts.length)} shown`);
        assert.deepEqual(new Set(parts), new Set(nodes));
      }
    }
  });

  test("two thousand parts are read once each", () => {
    const nodes = Array.from({ length: 2_000 }, (_, index) => (index === 0 ? { id: "n0", kind: "if", when: {} } : line(`n${String(index)}`, index % 2 === 0 ? "n0/then" : undefined)) as NodeJson);
    let reads = 0;
    const watched = nodes.map((node) => new Proxy(node, { get: (target, field) => (field === "in" && (reads += 1), Reflect.get(target, field) as unknown) }));
    outline(watched);
    assert.ok(reads <= 4 * nodes.length, `${String(reads)} reads`);
  });
});

describe("where a person goes on", () => {
  test("the row after a removed one is next, then the one before, then the holder", () => {
    const before = outline(DIALOG.nodes).rows;
    const without = (id: string): readonly Row[] => outline(removeNode(id).apply(DIALOG).nodes).rows;
    assert.equal(heirOf(before, without("hello"), "hello"), "ask");
    assert.equal(heirOf(before, without("ask"), "ask"), "last");
    assert.equal(heirOf(before, without("last"), "last"), AT_END);
    assert.equal(heirOf(before, without("check"), "check"), "thanks");
    assert.equal(heirOf(before, outline(DIALOG.nodes, "ask").rows, "rich"), "ask");
  });

  test("a free place that is filled leads to what was put there", () => {
    const before = outline(DIALOG.nodes).rows;
    const after = outline(addNode(line("new"), { in: { node: "ask", outcome: "leave" } }).apply(DIALOG).nodes).rows;
    assert.equal(heirOf(before, after, "ask/leave+"), "new");
  });
});

describe("one step and what was taken away", () => {
  test("a part steps past its neighbor and out of its way", () => {
    assert.deepEqual(stepFrom(DIALOG.nodes, "last", -1), { in: undefined, after: "hello" });
    assert.deepEqual(stepFrom(DIALOG.nodes, "thanks", 1), { in: { node: "ask", outcome: "buy" }, after: "check" });
    assert.deepEqual(stepFrom(DIALOG.nodes, "thanks", -1), { in: undefined, after: "hello" });
    assert.deepEqual(stepFrom(DIALOG.nodes, "rich", 1), { in: { node: "ask", outcome: "buy" }, after: "check" });
    assert.equal(stepFrom(DIALOG.nodes, "hello", -1), null);
    assert.equal(stepFrom(DIALOG.nodes, "last", 1), null);
  });

  test("the outermost part that is gone is named, and an answer when its choice is still there", () => {
    const after = (edit: { readonly apply: (dialog: DialogContent) => DialogContent }): readonly NodeJson[] => edit.apply(DIALOG).nodes;
    assert.deepEqual(takenAway(DIALOG.nodes, after(removeNode("ask")), "rich"), { node: "ask" });
    assert.deepEqual(takenAway(DIALOG.nodes, after(removeNode("check")), "check/otherwise+"), { node: "check" });
    assert.deepEqual(takenAway(DIALOG.nodes, after(removeAnswer("ask", "buy")), "rich"), { node: "ask", answer: "buy" });
    assert.deepEqual(takenAway(DIALOG.nodes, after(removeAnswer("ask", "leave")), "ask/leave"), { node: "ask", answer: "leave" });
    assert.equal(takenAway(DIALOG.nodes, after(removeNode("last")), "rich"), null);
    assert.equal(takenAway(DIALOG.nodes, after(moveNode("rich", {})), "rich"), null);
    assert.equal(takenAway(DIALOG.nodes, DIALOG.nodes, AT_END), null);
  });
});

describe("who speaks", () => {
  test("two people alternate", () => {
    const dialog = { ...DIALOG, nodes: [line("a", undefined, "mira"), line("b", undefined, "tom"), line("c", undefined, "mira")] };
    assert.equal(nextSpeaker(dialog, {}), "tom");
    assert.equal(nextSpeaker(dialog, { after: "b" }), "mira");
  });

  test("after one voice comes the next of the cast, and the first begins", () => {
    assert.equal(nextSpeaker({ ...DIALOG, nodes: [line("a")] }, {}), "you");
    assert.equal(nextSpeaker({ ...DIALOG, nodes: [] }, {}), "mira");
    assert.equal(nextSpeaker({ key: "", cast: [], nodes: [line("a")] }, {}), undefined);
  });

  test("inside an answer somebody replies to the player", () => {
    assert.equal(nextSpeaker(DIALOG, { in: { node: "ask", outcome: "leave" } }), "mira");
  });

  test("a name before a colon is the speaker", () => {
    const cast = [{ id: "mira", name: "Mira" }, { id: "x", name: "ミラ" }];
    assert.deepEqual(typedSpeaker("mira:  Hi: there", cast), { speaker: "mira", words: "Hi: there" });
    assert.deepEqual(typedSpeaker("ミラ:おはよう", cast), { speaker: "x", words: "おはよう" });
    assert.equal(typedSpeaker("Note: it rains", cast), null);
    assert.equal(typedSpeaker(": hm", cast), null);
  });
});

describe("new parts and parts that come back", () => {
  test("a new choice has two answers with their own ids", () => {
    let made = 0;
    const node = freshNode({ is: "choice" }, () => `id${String((made += 1))}`);
    assert.deepEqual(node, { id: "id1", kind: "choice", choice: { answers: [{ id: "id2" }, { id: "id3" }] } });
  });

  test("what a colleague removed comes back to its place with everything in it", () => {
    const without = removeNode("ask").apply(DIALOG);
    assert.deepEqual(putBack(DIALOG.nodes, "ask").apply(without), DIALOG);
    const edited = addNode(line("late"), {}).apply(without);
    assert.equal(read(outline(putBack(DIALOG.nodes, "ask").apply(edited).nodes).rows).includes("1:last 1:late 1:+"), true);
    assert.equal(putBack(DIALOG.nodes, "ask").refused(DIALOG), "nothing");
  });

  test("it comes last when its place is gone, and what a colleague saved from it stays where they put it", () => {
    const saved = removeNode("ask").apply(moveNode("rich", {}).apply(DIALOG));
    const back = putBack(DIALOG.nodes, "check").apply(saved);
    assert.equal(read(outline(back.nodes).rows), "1:hello 1:last 1:rich 1:check 2:check/then 3:check/then+ 2:check/otherwise 3:check/otherwise+ 1:+");
  });

  test("an answer comes back with its place and what stood in it", () => {
    const without = removeAnswer("ask", "buy").apply(DIALOG);
    assert.deepEqual(read(outline(putBackAnswer(DIALOG.nodes, "ask", "buy").apply(without).nodes).rows), read(outline(DIALOG.nodes).rows));
    const full = Array.from({ length: 7 }, (_, index) => addAnswer("ask", { id: `x${String(index)}` })).reduce((now, each) => each.apply(now), without);
    assert.equal(putBackAnswer(DIALOG.nodes, "ask", "buy").refused(full), "too-many-answers");
  });

  test("the data of another module's part changes as it is stored now", () => {
    const dialog = { ...DIALOG, nodes: [{ id: "shop", ...STRANGE } as NodeJson] };
    const change = changeAdded("shop", "acme.shop:haggle", (data) => ({ ...(data as object), rounds: 5 }), "rounds");
    assert.deepEqual(change.apply(dialog).nodes[0]?.payload, { version: 7, $payload: "acme.shop:haggle", data: { rounds: 5, "": 0, answers: [{ id: "x" }] } });
    assert.equal(changeAdded("shop", "acme.shop:other", () => ({}), "x").refused(dialog), "gone");
  });
});
