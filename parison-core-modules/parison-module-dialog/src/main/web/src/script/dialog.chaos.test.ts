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
 * Tests that people who write one conversation at the same time lose nothing: nodes and cast members are added,
 * deleted and moved, who somebody is and conditions change, requests get lost, pages are reloaded and steps are undone.
 * After every merge the server must accept the conversation, and nothing in it may be what nobody chose.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { documentType } from "@parison/module-sdk";
import type { ContentContext, ContentProblem } from "@parison/module-sdk";
import { createProjectChaos, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import type { ChaosRandom, ProjectChaosOptions, ProjectChaosStep } from "@parison/module-sdk/testing";

import type { ParticipantJson } from "../api.ts";
import { dialogProblems, DIALOG_DOCUMENT, isObject } from "./document.ts";
import type { DialogContent, NodeJson } from "./document.ts";
import { answersOf } from "./script.ts";

/** The seeds of the runs with two people. */
const SEEDS = seedRange(1, 4_000, 500);

/** The fields of a node that belong to its kind. */
const BODY = ["line", "choice", "when", "effects", "target", "scene", "waits", "payload", "song"];

/** What a kind of node of the runs stores beside its place and name. */
const FIELDS: Readonly<Record<string, readonly string[]>> = {
  line: ["line"],
  choice: ["choice"],
  if: ["when"],
  change: ["effects"],
  jump: ["target"],
  call: ["scene", "waits"],
  contributed: ["payload"],
  end: [],
  sing: ["song"],
};

/** The conversation of the runs. */
const INITIAL: DialogContent = {
  key: "festival",
  cast: [
    { id: "mira", who: { character: { document: "mira" } } },
    { id: "you", who: { player: true } },
    { id: "odd", who: {} },
  ],
  nodes: [
    { id: "hello", kind: "line", line: { speaker: "mira", expression: { cast: { document: "mira" }, expression: "smile" } } },
    { id: "ask", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
    { id: "dance", kind: "line", line: { speaker: "mira" }, in: { node: "ask", outcome: "yes" } },
    { id: "check", kind: "if", when: { all: [] } },
    { id: "quiet", kind: "line", line: {}, in: { node: "check", outcome: "otherwise" } },
    { id: "song", kind: "contributed", payload: { $payload: "acme.songs:song", version: 1, data: { title: "Moon", spot: { x: 1, y: 1 } } } },
    { id: "later", kind: "sing", song: { title: "Sun", by: "mira" } },
  ],
};

/**
 * Lists every choice in a conversation that is one value: each as its place and what stands there.
 *
 * @param content - the conversation
 * @returns the choices as texts
 */
function choicesOf(content: DialogContent): readonly string[] {
  return [
    ...content.cast.map((each) => `who of ${each.id}: ${JSON.stringify(each.who)}`),
    ...content.nodes.flatMap((each) => {
      const line = isObject(each.line) ? [`voice of ${each.id}: ${JSON.stringify([each.line.speaker, each.line.expression])}`] : [];
      const payload = isObject(each.payload) && isObject(each.payload.data) ? [`spot of ${each.id}: ${JSON.stringify(each.payload.data.spot)}`] : [];
      return [
        `place of ${each.id}: ${JSON.stringify(each.in)}`,
        ...line,
        ...payload,
        ...["when", "scene", "song", "effects"].map((name) => `${name} of ${each.id}: ${JSON.stringify(each[name])}`),
        ...answersOf(each).map((answer) => `when of ${each.id}/${answer.id}: ${JSON.stringify(answer.when)}`),
      ];
    }),
  ];
}

/**
 * Says what is wrong with a conversation that came out of a merge.
 *
 * @param content - the conversation
 * @param chosen - the choices people made
 * @returns the faults
 */
function faultsOf(content: DialogContent, chosen: ReadonlySet<string>): readonly string[] {
  return [
    ...dialogProblems(content, { language: "en" }).map((problem) => `the server refuses it: ${problem.message}`),
    ...choicesOf(content).filter((choice) => !chosen.has(choice)).map((choice) => `nobody chose the ${choice}`),
    ...content.nodes.flatMap((each) => {
      const [has, needs] = [BODY.filter((name) => name in each), FIELDS[each.kind] ?? []];
      return has.length === needs.length && needs.every((name) => has.includes(name)) ? [] : [`${each.id} is a ${each.kind} with ${has.join(" and ")}`];
    }),
  ];
}

/**
 * Makes a node.
 *
 * @param id - its id
 * @param random - the choices
 * @returns the node, of a random kind
 */
function nodeOf(id: string, random: ChaosRandom): NodeJson {
  return random.pick<NodeJson>([
    { id, kind: "line", line: { speaker: "you" } },
    { id, kind: "choice", choice: { answers: [{ id: random.id() }, { id: random.id() }] } },
    { id, kind: "if", when: { flag: random.id() } },
    { id, kind: "change", effects: [{ set: "flag", flag: random.id(), value: true }] },
    { id, kind: "jump", target: "hello" },
    { id, kind: "call", scene: { document: random.id() }, waits: random.chance(0.5) },
    { id, kind: "contributed", payload: { $payload: "acme.songs:song", version: 1, data: { title: random.id(), spot: { x: 1, y: 1 } } } },
    { id, kind: "end" },
  ]);
}

/**
 * Returns the places a node can be moved to.
 *
 * @param content - the conversation
 * @param moved - the node that moves; it and what lies in it are no places
 * @returns the places, the top first
 */
function placesOf(content: DialogContent, moved?: NodeJson): readonly (NodeJson["in"] | undefined)[] {
  const blocked = withInside(content, moved?.id);
  return [
    undefined,
    ...content.nodes
      .filter((each) => !blocked.has(each.id))
      .flatMap((each) => (each.kind === "if" ? ["then", "otherwise"] : answersOf(each).map((answer) => answer.id)).map((outcome) => ({ node: each.id, outcome }))),
  ];
}

/**
 * Finds a node and everything that lies in it, at any depth.
 *
 * @param content - the conversation
 * @param id - the id of the node, if there is one
 * @returns the ids
 */
function withInside(content: DialogContent, id: string | undefined): ReadonlySet<string> {
  const ids = new Set(id === undefined ? [] : [id]);
  for (let size = -1; size !== ids.size; ) {
    size = ids.size;
    for (const each of content.nodes) if (each.in !== undefined && each.in !== null && ids.has(each.in.node)) ids.add(each.id);
  }
  return ids;
}

/**
 * Makes an edit that changes one node.
 *
 * @param id - the node
 * @param update - the change
 * @returns the edit
 */
function set(id: string, update: (node: NodeJson) => NodeJson): (content: DialogContent) => DialogContent {
  return (content) => ({ ...content, nodes: content.nodes.map((each) => (each.id === id ? update(each) : each)) });
}

/**
 * Puts a node somewhere else.
 *
 * @param node - the node
 * @param place - where it goes; nothing for the top
 * @returns the moved node
 */
function movedTo(node: NodeJson, place: NodeJson["in"] | undefined): NodeJson {
  return Object.fromEntries([...Object.entries(node).filter(([name]) => name !== "in"), ...(place === undefined ? [] : [["in", place]])]) as unknown as NodeJson;
}

/**
 * Gives a node other data without making it another kind.
 *
 * @param node - the node
 * @param random - the choices
 * @returns the changed node
 */
function rewritten(node: NodeJson, random: ChaosRandom): NodeJson {
  const line = node.line;
  const payload = node.payload;
  if (isObject(line)) {
    return random.chance(0.5)
      ? { ...node, line: { speaker: random.pick(["mira", "you", "odd"]) } }
      : { ...node, line: { ...line, expression: { cast: { document: String(line.speaker) }, expression: random.id() } } };
  }
  if (isObject(payload) && isObject(payload.data)) {
    const spot = { x: random.int(9), y: random.int(9) };
    return { ...node, payload: { ...payload, data: { ...payload.data, ...(random.chance(0.5) ? { spot } : { title: random.id() }) } } };
  }
  if (node.kind === "if") return { ...node, when: random.chance(0.5) ? { flag: random.id() } : { variable: random.id(), is: random.int(9) } };
  if (node.kind === "sing") return { ...node, song: { title: random.id(), by: random.id() } };
  if (node.kind !== "choice") return { ...node, name: `name ${random.id()}` };
  const answers = answersOf(node);
  const other = random.chance(0.4)
    ? [...answers, { id: random.id() }]
    : random.chance(0.3)
      ? answers.slice(1)
      : answers.map((answer, at) => (at === 0 ? { ...answer, when: { flag: random.id() } } : answer));
  return { ...node, choice: { answers: other } } as NodeJson;
}

/**
 * Makes the edit of a person who is in the middle of writing.
 *
 * @param content - the conversation
 * @param random - the choices
 * @returns the edited conversation
 */
function edit(content: DialogContent, random: ChaosRandom): DialogContent {
  const chosen = content.nodes.length === 0 ? undefined : random.pick(content.nodes);
  const at = random.int(content.nodes.length + 1);
  const put = (list: readonly NodeJson[], each: NodeJson): DialogContent => ({ ...content, nodes: [...list.slice(0, at), each, ...list.slice(at)] });
  const place = random.pick(placesOf(content, chosen));
  const who = random.pick<ParticipantJson["who"]>([{ character: { document: random.id() } }, { extra: `Guard ${random.id()}` }, { player: true }]);
  const member = content.cast.length === 0 ? undefined : random.pick(content.cast);
  const kind = random.int(12);
  if (kind === 0) return { ...content, cast: [...content.cast, { id: random.id(), who }] };
  if (kind === 1 && member !== undefined) return { ...content, cast: random.chance(0.3) ? content.cast.filter((each) => each !== member) : content.cast.map((each) => (each === member ? { ...each, who } : each)) };
  if (chosen === undefined || kind < 4) return put(content.nodes, movedTo(nodeOf(random.id(), random), random.pick(placesOf(content))));
  switch (kind) {
    case 4: {
      // Deleting a node deletes what lies in it, as a person sees it on the screen.
      const gone = withInside(content, chosen.id);
      return { ...content, nodes: content.nodes.filter((each) => !gone.has(each.id)) };
    }
    case 5:
    case 6:
      return put(content.nodes.filter((each) => each !== chosen), movedTo(chosen, place));
    case 7:
      return put(content.nodes.filter((each) => each !== chosen), movedTo(rewritten(chosen, random), place));
    case 8:
      return set(chosen.id, (each) => movedTo(nodeOf(each.id, random), each.in))(content);
    default:
      return set(chosen.id, (each) => rewritten(each, random))(content);
  }
}

/** What a run is told, with the faults found in it. */
interface Watched {
  /** The document, its edits and its parts. */
  readonly options: ProjectChaosOptions<DialogContent>;
  /** The faults of every conversation that came out of a merge. */
  readonly faults: readonly string[];
  /** How many conversations were looked at. */
  looked(): number;
  /** Adds an edit whose choices somebody made. */
  choose(content: DialogContent): DialogContent;
}

/**
 * Makes a run that looks at every conversation a merge made, before anybody sees it.
 *
 * @param initial - the conversation the people start with
 * @returns the run
 */
function watched(initial: DialogContent = INITIAL): Watched {
  const chosen = new Set(choicesOf(initial));
  const faults: string[] = [];
  let looks = 0;
  const choose = (content: DialogContent): DialogContent => {
    for (const choice of choicesOf(content)) chosen.add(choice);
    return content;
  };
  const look = (content: DialogContent, context: ContentContext): readonly ContentProblem[] => {
    looks += 1;
    faults.push(...faultsOf(content, chosen));
    return dialogProblems(content, context);
  };
  return {
    faults,
    looked: () => looks,
    choose,
    options: {
      documentType: documentType<DialogContent>("core.dialog", "dialog", { ...DIALOG_DOCUMENT.options, validate: look }),
      initial,
      edit: (content, random) => choose(edit(content, random)),
      parts: (content) => [...content.cast.map((each) => `cast/${each.id}`), ...content.nodes.flatMap((each) => [each.id, ...answersOf(each).map((answer) => `${each.id}/${answer.id}`)])],
      slots: (content) => content.nodes.flatMap((each) => [...(each.kind === "line" ? [`n.${each.id}`] : []), ...answersOf(each).map((answer) => `n.${each.id}.a.${answer.id}`)]),
    },
  };
}

/**
 * Runs two edits that meet and returns what both people see once everything is saved.
 *
 * @param mine - the edit of the first person
 * @param theirs - the edit of the second
 * @param initial - the conversation they start with
 * @returns the conversation and how often somebody was asked
 */
async function meet(
  mine: (content: DialogContent) => DialogContent,
  theirs: (content: DialogContent) => DialogContent,
  initial: DialogContent = INITIAL,
): Promise<{ readonly content: DialogContent; readonly decisions: number }> {
  let seen: DialogContent | undefined;
  const run = watched(initial);
  const steps: readonly ProjectChaosStep<DialogContent>[] = [
    { t: "rest" },
    { t: "change", who: 0, change: (content) => run.choose(mine(content)) },
    { t: "change", who: 1, change: (content) => run.choose(theirs(content)) },
    { t: "rest" },
    {
      t: "change",
      who: 0,
      change: (content) => {
        seen = content;
        return content;
      },
    },
  ];
  const result = await createProjectChaos(run.options).replay(steps);
  assert.equal(result.failure, null);
  assert.deepEqual(run.faults, []);
  assert.ok(seen !== undefined);
  return { content: seen, decisions: result.stats.decisions };
}

/**
 * Finds a node.
 *
 * @param content - the conversation
 * @param id - its id
 * @returns the node
 */
function nodeIn(content: DialogContent, id: string): NodeJson {
  const found = content.nodes.find((each) => each.id === id);
  assert.ok(found !== undefined, `${id} is there`);
  return found;
}

describe("people writing one conversation", () => {
  test(`two lose nothing and get nothing nobody chose, ${seedsTitle(SEEDS, 4_000)}`, async () => {
    const totals = new Map<string, number>();
    for (const seed of SEEDS) {
      const run = watched();
      const stats = await createProjectChaos(run.options).check([seed]);
      assert.deepEqual(run.faults.slice(0, 3), [], `seed ${String(seed)}`);
      for (const [what, count] of [...Object.entries(stats), ["looks", run.looked()] as const]) totals.set(what, (totals.get(what) ?? 0) + count);
    }
    for (const [what, count] of totals) assert.ok(count > 0, `no run had any ${what}`);
  });

  test("a line one moves while the other gives it another speaker has both, and nobody is asked", async () => {
    const place = { node: "ask", outcome: "no" };
    const { content, decisions } = await meet(set("hello", (node) => movedTo(node, place)), set("hello", (node) => ({ ...node, line: { speaker: "you" } })));
    assert.deepEqual(nodeIn(content, "hello").in, place);
    assert.deepEqual(nodeIn(content, "hello").line, { speaker: "you" });
    assert.equal(decisions, 0);
  });

  test("a line both move lands where one of them put it, and somebody is asked", async () => {
    const places = [{ node: "ask", outcome: "no" }, { node: "check", outcome: "then" }];
    const { content, decisions } = await meet(set("dance", (node) => movedTo(node, places[0])), set("dance", (node) => movedTo(node, places[1])));
    assert.ok(places.some((place) => JSON.stringify(place) === JSON.stringify(nodeIn(content, "dance").in)));
    assert.ok(decisions > 0);
  });

  test("somebody who both made somebody else is one of the two and not two kinds at once", async () => {
    const becomes = (who: ParticipantJson["who"]) => (content: DialogContent): DialogContent => ({ ...content, cast: content.cast.map((each) => (each.id === "mira" ? { ...each, who } : each)) });
    const { content, decisions } = await meet(becomes({ extra: "Guard" }), becomes({ player: true }));
    assert.ok(['{"extra":"Guard"}', '{"player":true}'].includes(JSON.stringify(content.cast[0]?.who)), JSON.stringify(content.cast[0]));
    assert.ok(decisions > 0);
  });

  test("a condition both rewrite is the one of one of them", async () => {
    const { content, decisions } = await meet(set("check", (node) => ({ ...node, when: { flag: "met" } })), set("check", (node) => ({ ...node, when: { hour: 8 } })));
    assert.ok(['{"flag":"met"}', '{"hour":8}'].includes(JSON.stringify(nodeIn(content, "check").when)));
    assert.ok(decisions > 0);
  });

  test("a node one makes another kind while the other edits it is never of two kinds", async () => {
    const { content, decisions } = await meet(set("hello", (node) => ({ id: node.id, kind: "jump", target: "check" })), set("hello", (node) => ({ ...node, line: { speaker: "you" } })));
    assert.ok(['{"id":"hello","kind":"jump","target":"check"}', '{"id":"hello","kind":"line","line":{"speaker":"you"}}'].includes(JSON.stringify(nodeIn(content, "hello"))), JSON.stringify(nodeIn(content, "hello")));
    assert.ok(decisions > 0);
  });

  test("what one adds to a choice the other deletes is still in the conversation", async () => {
    const { content } = await meet(
      (dialog) => ({ ...dialog, nodes: dialog.nodes.filter((each) => each.id !== "ask" && each.id !== "dance") }),
      (dialog) => ({ ...dialog, nodes: [...dialog.nodes, { id: "late", kind: "line", line: {}, in: { node: "ask", outcome: "no" } }] }),
    );
    nodeIn(content, "late");
  });
});
