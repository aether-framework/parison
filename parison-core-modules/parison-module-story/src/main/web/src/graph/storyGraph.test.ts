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
 * Tests of the graph a story turns into: the same for any load order, every moment in it once, the list saying what
 * the picture draws, and filters that never hold a person to something that is gone.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { describeGraph, layoutTimeline } from "@parison/module-sdk";
import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { assertCatalogs } from "../testing/catalogs.ts";
import { randomStory } from "../testing/stories.ts";

import { GRAPH_CATALOGS, graphMessages } from "./messages.ts";
import { readStory, type StoryReading } from "./reading.ts";
import { momentsFor, NO_FILTER, NO_THREAD, presentFilter, type Rows, storyGraph, type Words } from "./storyGraph.ts";

/**
 * Translates into English, outside a component.
 *
 * @param key - the string
 * @param values - what fills it
 * @returns the words
 */
const t = ((key: Parameters<Words>[0], values?: Record<string, string | number>) => graphMessages.translate(key, values as never, "en")) as Words;

/**
 * Builds the graph of a reading.
 *
 * @param reading - the story as read
 * @param rows - what the rows stand for
 * @returns the graph
 */
const graphOf = (reading: StoryReading, rows: Rows = "threads") => storyGraph(reading, rows, (slot) => `Part ${slot}`, t);

/**
 * Reads a small story, with Juno and the lamp flag known.
 *
 * @param points - the moments by their title, in order
 * @param flags - the flags the world knows; the lamp flag by default
 * @returns the reading
 */
function small(points: Readonly<Record<string, { readonly threads?: readonly string[]; readonly people?: readonly string[]; readonly sets?: readonly string[]; readonly needs?: readonly string[]; readonly slotId?: string }>>, flags: Parameters<typeof readStory>[3]["flags"] = new Map([["w#lamp", { key: "lamp_lit", start: false }]])): StoryReading {
  const use = (meaning: "sets" | "needs") => (flag: string) => ({ id: `${meaning}-${flag}`, flag: { world: { document: "w" }, flag }, meaning });
  return readStory(
    { id: "story", name: "Story", content: { ...EMPTY_STORY, threads: ["light", "stranger"].map((id) => ({ id, name: id, color: id === "light" ? "ochre" : "from-a-newer-version", question: "" })) } },
    Object.entries(points).map(([title, { threads = [], people = [], sets = [], needs = [], slotId = "" }], index) => ({
      id: title,
      name: title,
      content: { ...EMPTY_POINT, title, rank: String.fromCharCode(65 + index), slotId, threads: threads.map((id) => ({ id })), people: people.map((id) => ({ id, character: { character: { document: id } } })), flags: [...sets.map(use("sets")), ...needs.map(use("needs"))] },
    })),
    [],
    { characters: new Map([["juno", "Juno"]]), flags },
  );
}

test("the strings of the graph are there in every language", () => assertCatalogs(GRAPH_CATALOGS));

const SEEDS = seedRange(1, 400, 60);

test(`any load order gives the same picture, and the list says what it draws, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const { story, points, arcs, surroundings } = randomStory(seed);
    for (const rows of ["threads", "people"] as const) {
      const model = graphOf(readStory(story, points, arcs, surroundings), rows);
      const layout = layoutTimeline(model);
      const turned = graphOf(readStory(story, [...points].reverse(), [...arcs].reverse(), surroundings), rows);
      assert.deepEqual(turned, model, `seed ${String(seed)}`);
      assert.deepEqual(layoutTimeline(turned), layout, `seed ${String(seed)}`);
      const ids = points.map((point) => point.id).sort();
      const list = describeGraph(model);
      assert.deepEqual([...layout.nodes.keys()].sort(), ids, `seed ${String(seed)}: the picture`);
      assert.deepEqual(list.map((entry) => entry.node.id).sort(), ids, `seed ${String(seed)}: the list`);
      const edges = model.edges.map((edge) => edge.id).sort();
      assert.equal(new Set(edges).size, edges.length, `seed ${String(seed)}: an edge twice`);
      assert.deepEqual(layout.routes.map((route) => route.edge).sort(), edges, `seed ${String(seed)}: the lines`);
      assert.deepEqual(list.flatMap((entry) => entry.leads.map((connection) => connection.edge.id)).sort(), edges, `seed ${String(seed)}: the sentences`);
      const jumps = new Map(describeGraph(model, undefined, layout).flatMap((entry) => entry.leads.map((connection) => [connection.edge.id, connection.back] as const)));
      for (const route of layout.routes) assert.equal(jumps.get(route.edge), route.back, `seed ${String(seed)}: the direction of ${route.edge}`);
    }
  }
});

test(`every moment that sets or needs a flag hangs on it if it can, and not every pair, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const { story, points, arcs, surroundings } = randomStory(seed);
    const reading = readStory(story, points, arcs, surroundings);
    const edges = graphOf(reading).edges.filter((edge) => edge.kind === "opens");
    for (const flag of reading.flags) {
      const own = edges.filter((edge) => edge.id.startsWith(`flag:${flag.id}:`));
      assert.ok(own.length <= flag.setBy.length + flag.neededBy.length, `seed ${String(seed)}`);
      for (const edge of own) assert.ok(flag.setBy.includes(edge.from) && flag.neededBy.includes(edge.to), `seed ${String(seed)}`);
      const at = (id: string): number => reading.moments.findIndex((moment) => moment.id === id);
      for (const needs of flag.neededBy) assert.equal(own.some((edge) => edge.to === needs), flag.setBy.some((sets) => sets !== needs && (at(sets) < at(needs) || (!flag.start && flag.presence === "found"))), `seed ${String(seed)}: ${needs} needs ${flag.id}`);
    }
  }
});

test("a thread visits its moments in order and says where it is quiet for long", () => {
  const { edges } = graphOf(small({ a: { threads: ["light"] }, b: {}, c: {}, d: {}, e: {}, f: {}, g: { threads: ["light"] }, h: { threads: ["light"] } }));
  assert.deepEqual(edges.map(({ from, to, lane, label }) => [from, to, lane, label]), [["a", "g", "row:light", "quiet for 5 moments"], ["g", "h", "row:light", undefined]]);
});

test("a moment says who is in it and what is loose, and only one with no thread and no part is quiet", () => {
  const { nodes, groups } = graphOf(small({ "": { people: ["juno"], threads: ["light"] }, b: { needs: ["lamp"] }, c: { threads: ["stranger"] } }));
  assert.deepEqual(nodes.map(({ label, detail, note, quiet, section }) => ({ label, detail, note, quiet, section })), [
    { label: "A moment without words yet", detail: "Juno", note: undefined, quiet: undefined, section: undefined },
    { label: "b", detail: undefined, note: "Needs “lamp_lit”, which no other moment you can see sets", quiet: true, section: undefined },
    { label: "c", detail: undefined, note: undefined, quiet: undefined, section: undefined },
  ]);
  assert.deepEqual(groups.filter((group) => group.color !== undefined).map((group) => group.color), ["var(--story-line-ochre)", "var(--story-line-stone)"]);
});

test("filters keep what fits all of them, and forget what is no longer there", () => {
  const reading = small({ a: { threads: ["light"], people: ["juno"], sets: ["lamp"] }, b: { threads: ["light"], needs: ["lamp"] }, c: { people: ["juno"] } });
  const kept = (filter: Partial<typeof NO_FILTER>) => { const found = momentsFor(reading, { ...NO_FILTER, ...filter }); return found && [...found].join(""); };
  assert.equal(kept({}), undefined);
  assert.equal(kept({ thread: "light" }), "ab");
  assert.equal(kept({ thread: "light", person: "juno" }), "a");
  assert.equal(kept({ thread: NO_THREAD }), "c");
  assert.equal(kept({ flag: "w#lamp" }), "ab");
  assert.equal(kept({ thread: NO_THREAD, flag: "w#lamp" }), "");
  assert.equal(kept({ thread: "stranger", person: "gone", flag: "gone" }), undefined);
  assert.deepEqual(presentFilter(reading, { thread: "gone", person: "juno", flag: null }), { thread: null, person: "juno", flag: null });
});

test("a flag that is on from the start has no line from a moment that sets it later", () => {
  const reading = small({ a: { needs: ["lamp"] }, b: { sets: ["lamp"] } });
  const start = { ...reading, flags: reading.flags.map((flag) => ({ ...flag, start: true })) };
  assert.deepEqual(graphOf(reading).edges.filter((edge) => edge.kind === "opens").map((edge) => [edge.from, edge.to]), [["b", "a"]]);
  assert.deepEqual(graphOf(start).edges.filter((edge) => edge.kind === "opens"), []);
});

test("a flag that cannot be found has no line from a later setter, and its sentences say so", () => {
  for (const known of [new Map(), null]) {
    const lost = small({ a: { needs: ["lamp"] }, b: { sets: ["lamp"] } }, known);
    assert.deepEqual(graphOf(lost).edges.filter((edge) => edge.kind === "opens"), [], String(known));
  }
  const words = { en: /cannot be found/, de: /nicht zu finden/, ja: /見つからない/ } as const;
  for (const language of ["en", "de", "ja"] as const) assert.match(graphMessages.translate("graph.loose.flagGone", undefined as never, language), words[language]);
});

test("a flag only the moment itself sets gets a note on that moment", () => {
  const { nodes } = graphOf(small({ a: { needs: ["lamp"], sets: ["lamp"] }, b: {} }));
  assert.match(nodes.find((node) => node.id === "a")?.note ?? "", /lamp_lit/);
  assert.equal(nodes.find((node) => node.id === "b")?.note, undefined);
});

test("a moment in several threads carries them all as colored names, and one in a single thread carries none: its row says it", () => {
  const { nodes } = graphOf(small({ a: { threads: ["light", "stranger"] }, b: { threads: ["light"] }, c: { threads: ["stranger"] } }));
  assert.deepEqual(nodes.find((node) => node.id === "a")?.marks, { label: "Threads", items: [{ label: "light", color: "var(--story-line-ochre)" }, { label: "stranger", color: "var(--story-line-stone)" }] });
  assert.equal(nodes.find((node) => node.id === "a")?.detail, undefined);
  assert.equal(nodes.find((node) => node.id === "b")?.marks, undefined);
  assert.equal(nodes.find((node) => node.id === "c")?.marks, undefined);
  const people = graphOf(small({ a: { threads: ["light", "stranger"] }, b: { threads: ["light"] } }), "people");
  assert.equal(people.nodes.find((node) => node.id === "a")?.marks, undefined);
});

test("the row of moments in no thread is there only while a moment is in it", () => {
  const rows = (reading: StoryReading, kind: Rows = "threads") => { const model = graphOf(reading, kind); return layoutTimeline(model).lanes.map((lane) => model.groups.find((group) => group.id === lane.group)?.label); };
  assert.deepEqual(rows(small({ a: { threads: ["light"] }, b: { threads: ["stranger"] } })), ["light", "stranger"]);
  assert.deepEqual(rows(small({ a: { threads: ["light"] }, b: {} })), ["light", "In no thread yet"]);
  assert.deepEqual(rows(small({ a: { people: ["juno"] }, b: { people: ["juno"] } }), "people"), ["Juno"]);
});
