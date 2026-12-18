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
 * Tests of the graph: the flow of a dialog and the timeline of a story keep their shape, cover nothing, and the words
 * beside them name the same nodes and edges. Random graphs have circles, several edges between two nodes, edges from a
 * node to itself, and groups in groups.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { patience } from "../testing/patience.ts";
import { seedRange, seedsTitle } from "../testing/seeds.ts";

import { layoutFlow } from "./flow.ts";
import { backEdges, describeGraph } from "./links.ts";
import type { GraphBox, GraphEdge, GraphGroup, GraphLayout, GraphModel, GraphNode } from "./model.ts";
import { layoutTimeline } from "./timeline.ts";

/** The seeds of the random graphs. */
const SEEDS = seedRange(1, 400, 80);

/** A source of random whole numbers below a bound. */
type Below = (bound: number) => number;

/**
 * Starts the random numbers of a seed.
 *
 * @param seed - the seed
 * @returns the numbers
 */
function belowOf(seed: number): Below {
  let state = (seed * 0x9e3779b1) >>> 0;
  return (bound) => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), state | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return Math.floor((((mixed ^ (mixed >>> 14)) >>> 0) / 0x1_0000_0000) * bound);
  };
}

/** What every edge of these tests may mean. */
const KINDS = [{ id: "next", label: "what follows", forward: "leads to", backward: "comes from" }] as const;

/**
 * Builds a graph like a dialog: mostly a tree, with meetings, jumps back, double edges and some loose nodes.
 *
 * @param below - the random numbers
 * @param size - how many nodes
 * @param grouped - whether nodes lie in groups, some of them in groups themselves
 * @returns the graph
 */
function dialog(below: Below, size: number, grouped = false): GraphModel {
  const groups: GraphGroup[] = grouped ? Array.from({ length: 5 }, (_unused, index) => ({ id: `g${index}`, label: `Block ${index}`, ...(index > 2 ? { parent: `g${index - 3}` } : {}) })) : [];
  const nodes: GraphNode[] = Array.from({ length: size }, (_unused, index) => ({ id: `n${index}`, label: `Line ${index}`, ...(grouped && below(3) > 0 ? { group: `g${below(5)}` } : {}) }));
  const edges: GraphEdge[] = [];
  const join = (from: number, to: number): void => {
    edges.push({ id: `e${edges.length}`, from: `n${from}`, to: `n${to}`, kind: "next", ...(below(2) === 0 ? { label: `Answer ${edges.length}` } : {}) });
  };
  for (let index = 1; index < size; index++) {
    if (below(12) === 0) continue;
    const from = Math.max(0, index - 1 - below(Math.min(index, 6)));
    join(from, index);
    if (below(8) === 0) join(from, index);
  }
  for (let count = 0; count < size / 6; count++) join(below(size), below(size));
  return { nodes, edges, groups, kinds: KINDS };
}

/**
 * Builds a graph like a story: nodes in order, in lanes and sections, each lane a chain.
 *
 * @param below - the random numbers
 * @param size - how many nodes
 * @returns the graph
 */
function story(below: Below, size: number): GraphModel {
  const lanes = Array.from({ length: 4 }, (_unused, index) => ({ id: `t${index}`, label: `Thread ${index}` }));
  const parts = Array.from({ length: 5 }, (_unused, index) => ({ id: `s${index}`, label: `Part ${index}` }));
  const nodes: GraphNode[] = [];
  const edges: GraphEdge[] = [];
  const last = new Map<string, string>();
  for (let index = 0; index < size; index++) {
    const id = `n${index}`;
    const own = lanes.filter(() => below(3) === 0).map((lane) => lane.id);
    nodes.push({ id, label: id, section: `s${Math.floor((index * 5) / size)}`, ...(own[0] === undefined ? {} : { lane: own[0] }) });
    for (const lane of own) {
      const before = last.get(lane);
      if (before !== undefined) edges.push({ id: `${lane}:${id}`, from: before, to: id, kind: "next", lane });
      last.set(lane, id);
    }
    if (index > 0 && below(5) === 0) edges.push({ id: `f:${id}`, from: `n${below(index)}`, to: id, kind: "next", label: "a flag" });
  }
  return { nodes, edges, groups: [...lanes, ...parts], kinds: KINDS };
}

/**
 * Says whether two rectangles cover each other.
 *
 * @param a - the first
 * @param b - the second
 * @returns whether they do
 */
function overlap(a: GraphBox, b: GraphBox): boolean {
  return a.x < b.x + b.width - 0.01 && b.x < a.x + a.width - 0.01 && a.y < b.y + b.height - 0.01 && b.y < a.y + a.height - 0.01;
}

/**
 * Asserts that a layout is drawable: every node once, nothing covers another, everything inside the picture.
 *
 * @param model - the graph
 * @param layout - its layout
 * @param about - what a failure names
 */
function assertSound(model: GraphModel, layout: GraphLayout, about: string): void {
  const boxes = [...layout.nodes];
  for (const [index, [id, box]] of boxes.entries()) {
    assert.ok(box.x >= -0.01 && box.y >= -0.01 && box.x + box.width <= layout.width + 0.01 && box.y + box.height <= layout.height + 0.01, `${about}: ${id} lies in the picture`);
    for (const [other, its] of boxes.slice(index + 1)) assert.ok(!overlap(box, its), `${about}: ${id} covers ${other}`);
  }
  for (const route of layout.routes) {
    assert.match(route.path, /^M[-\d. LCQ]+$/, `${about}: ${route.edge}`);
    assert.match(route.arrow, /^M[-\d. LZ]+$/, `${about}: ${route.edge}`);
    if (route.label !== null && !route.back) {
      assert.ok(route.label.x >= -0.01 && route.label.x + route.label.width <= layout.width + 0.01, `${about}: the label of ${route.edge} lies in the picture`);
    }
  }
  assert.equal(new Set(layout.routes.map((route) => route.edge)).size, layout.routes.length);
  assert.ok(model.edges.length >= layout.routes.length);
}

/**
 * Orders two numbers, the same for a difference too small to see.
 *
 * @param a - the first
 * @param b - the second
 * @returns -1, 0 or 1
 */
const order = (a: number, b: number): number => (Math.abs(a - b) < 0.01 ? 0 : Math.sign(a - b));

describe("a flow", () => {
  test(`shows every node and edge, and nothing covers another, ${seedsTitle(SEEDS, 400)}`, () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const model = dialog(below, 2 + below(40), seed % 2 === 0);
      for (const direction of ["down", "right"] as const) {
        const layout = layoutFlow(model, { direction });
        assertSound(model, layout, `seed ${seed} ${direction}`);
        assert.deepEqual([...layout.nodes.keys()], model.nodes.map((node) => node.id));
        assert.deepEqual(layout.routes.map((route) => route.edge), model.edges.map((edge) => edge.id));
      }
    }
  });

  test("no label covers another or a node on the edges that run with the flow", () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const layout = layoutFlow(dialog(below, 2 + below(40)));
      const labels = layout.routes.flatMap((route) => (route.label === null || route.back ? [] : [route.label]));
      for (const [index, label] of labels.entries()) {
        for (const other of labels.slice(index + 1)) assert.ok(!overlap(label, other), `seed ${seed}: "${label.text}" covers "${other.text}"`);
        for (const [id, box] of layout.nodes) assert.ok(!overlap(label, box), `seed ${seed}: "${label.text}" covers ${id}`);
      }
    }
  });

  test("every edge runs down, except the ones that jump back", () => {
    for (const seed of SEEDS) {
      const model = dialog(belowOf(seed), 30);
      const layout = layoutFlow(model);
      const back = backEdges(model);
      for (const edge of model.edges) {
        const [from, to] = [layout.nodes.get(edge.from), layout.nodes.get(edge.to)];
        assert.ok(from !== undefined && to !== undefined);
        assert.equal(to.y > from.y, !back.has(edge.id), `seed ${seed}: ${edge.id}`);
      }
    }
  });

  test("keeps its shape when a new last branch is added", () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const model = dialog(below, 4 + below(40));
      const linked = model.edges.filter((edge) => edge.from !== edge.to);
      if (linked.length === 0) continue;
      const from = linked[below(linked.length)]?.from ?? "";
      const before = layoutFlow(model);
      const after = layoutFlow({ ...model, nodes: [...model.nodes, { id: "new", label: "New" }], edges: [...model.edges, { id: "enew", from, to: "new", kind: "next", label: "New" }] });
      const ids = [...new Set(linked.flatMap((edge) => [edge.from, edge.to]))];
      for (const a of ids) {
        for (const b of ids) {
          const [a1, b1, a2, b2] = [before.nodes.get(a), before.nodes.get(b), after.nodes.get(a), after.nodes.get(b)];
          assert.ok(a1 !== undefined && b1 !== undefined && a2 !== undefined && b2 !== undefined);
          assert.equal(order(a2.y, b2.y), order(a1.y, b1.y), `seed ${seed}: ${a} and ${b} keep their layers`);
          if (order(a1.y, b1.y) === 0) assert.equal(order(a2.x, b2.x), order(a1.x, b1.x), `seed ${seed}: ${a} and ${b} keep their order`);
        }
      }
    }
  });

  test("keeps the members of a group in its frame and everybody else out of it", () => {
    for (const seed of SEEDS) {
      const model = dialog(belowOf(seed), 30, true);
      const layout = layoutFlow(model);
      const parents = new Map(model.groups.map((group) => [group.id, group.parent] as const));
      for (const frame of layout.frames) {
        for (const node of model.nodes) {
          let group = node.group;
          while (group !== undefined && group !== frame.group) group = parents.get(group);
          const box = layout.nodes.get(node.id);
          assert.ok(box !== undefined);
          assert.equal(overlap(box, frame.box), group === frame.group, `seed ${seed}: ${node.id} and ${frame.group}`);
        }
      }
    }
  });

  test("a folded group is one rectangle that its edges end at", () => {
    const model: GraphModel = {
      nodes: [{ id: "a", label: "A" }, { id: "b", label: "B", group: "g" }, { id: "c", label: "C", group: "g" }, { id: "d", label: "D" }],
      edges: [{ id: "ab", from: "a", to: "b", kind: "next" }, { id: "bc", from: "b", to: "c", kind: "next" }, { id: "cd", from: "c", to: "d", kind: "next" }],
      groups: [{ id: "g", label: "Block" }],
      kinds: KINDS,
    };
    const layout = layoutFlow(model, { collapsed: new Set(["g"]) });
    assert.deepEqual([...layout.nodes.keys()], ["a", "d"]);
    assert.deepEqual(layout.routes.map((route) => route.edge), ["ab", "cd"]);
    assert.deepEqual(layout.frames.map((frame) => [frame.group, frame.collapsed]), [["g", true]]);
  });

  test("leaves out edges to missing nodes and groups in a circle", () => {
    const layout = layoutFlow({
      nodes: [{ id: "a", label: "A", group: "g" }, { id: "b", label: "B", group: "gone" }],
      edges: [{ id: "x", from: "a", to: "gone", kind: "next" }, { id: "ab", from: "a", to: "b", kind: "next" }],
      groups: [{ id: "g", label: "G", parent: "h" }, { id: "h", label: "H", parent: "g" }],
      kinds: KINDS,
    });
    assert.deepEqual(layout.routes.map((route) => route.edge), ["ab"]);
    assert.equal(layout.nodes.size, 2);
    assert.deepEqual(layoutFlow({ nodes: [], edges: [], groups: [], kinds: [] }).width, 0);
  });

  test("a chain of 500 and a dialog of 500 nodes take less than 100 ms", () => {
    const chain: GraphModel = { ...dialog(belowOf(1), 500), edges: Array.from({ length: 499 }, (_unused, index) => ({ id: `e${index}`, from: `n${index}`, to: `n${index + 1}`, kind: "next" })) };
    for (const [name, model] of [["chain", chain], ["dialog", dialog(belowOf(7), 500)], ["blocks", dialog(belowOf(8), 500, true)]] as const) {
      assert.ok(fastest(() => layoutFlow(model)) < patience(100), name);
    }
  });
});

/**
 * Measures the fastest of five runs, so that a busy machine does not decide.
 *
 * @param run - what to measure
 * @returns the time in milliseconds
 */
function fastest(run: () => unknown): number {
  return Math.min(...Array.from({ length: 5 }, () => {
    const start = performance.now();
    run();
    return performance.now() - start;
  }));
}

describe("a timeline", () => {
  test(`keeps the order in time and covers nothing, ${seedsTitle(SEEDS, 400)}`, () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const model = story(below, 1 + below(60));
      const layout = layoutTimeline(model);
      assertSound(model, layout, `seed ${seed}`);
      assert.deepEqual(layout.routes.map((route) => route.edge), model.edges.map((edge) => edge.id));
      for (const { id, from, to, lane } of model.edges) {
        if (lane !== undefined) assert.ok((layout.nodes.get(from)?.x ?? 0) < (layout.nodes.get(to)?.x ?? 0), `seed ${seed}: ${id} leads to the right`);
      }
      let x = 0;
      for (const node of model.nodes) {
        const box = layout.nodes.get(node.id);
        assert.ok(box !== undefined && box.x >= x, `seed ${seed}: ${node.id} is not left of what came before`);
        x = box.x;
        for (const [key, frames] of [["lane", layout.lanes], ["section", layout.sections]] as const) {
          const frame = frames.find((candidate) => candidate.group === (node[key] ?? ""));
          assert.ok(frame !== undefined && overlap(frame.box, box) && box.x >= frame.box.x && box.y >= frame.box.y, `seed ${seed}: ${node.id} lies in its ${key}`);
        }
      }
    }
  });

  test("a new node keeps the order of the others and moves none by more than one column", () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const model = story(below, 2 + below(50));
      const at = below(model.nodes.length);
      const twin = model.nodes[at];
      assert.ok(twin !== undefined);
      const [before, after] = [layoutTimeline(model), layoutTimeline({ ...model, nodes: model.nodes.toSpliced(at, 0, { ...twin, id: "new" }) })];
      const columns = (layout: GraphLayout): Map<string, number> => {
        const steps = [...new Set([...layout.nodes.values()].map((box) => box.x))].sort((a, b) => a - b);
        return new Map([...layout.nodes].map(([id, box]) => [id, steps.indexOf(box.x)] as const));
      };
      const [old, now] = [columns(before), columns(after)];
      for (const [id, column] of old) {
        const moved = (now.get(id) ?? 0) - column;
        assert.ok(moved === 0 || moved === 1, `seed ${seed}: ${id} moved by ${moved}`);
        assert.equal(after.nodes.get(id)?.y, before.nodes.get(id)?.y);
      }
    }
  });

  test("a line follows its own row and leaves it only beside a node in another one", () => {
    const layout = layoutTimeline({
      nodes: [{ id: "a", label: "A", lane: "two" }, { id: "x", label: "X", lane: "one" }, { id: "y", label: "Y", lane: "one" }, { id: "b", label: "B", lane: "one" }],
      edges: [{ id: "ab", from: "a", to: "b", kind: "next", lane: "two", label: "quiet" }],
      groups: [{ id: "one", label: "One" }, { id: "two", label: "Two" }],
      kinds: KINDS,
    });
    const [route] = layout.routes;
    const a = layout.nodes.get("a");
    assert.ok(route !== undefined && a !== undefined && route.label !== null);
    assert.equal(route.label.y + route.label.height / 2, a.y + a.height / 2, "the words lie on the stretch in its own row");
    assert.equal(route.back, false);
  });

  test("a line without a lane between neighboring columns gets room for its name", () => {
    const layout = layoutTimeline({
      nodes: [{ id: "a", label: "A", lane: "one" }, { id: "b", label: "B", lane: "one" }],
      edges: [{ id: "flag", from: "a", to: "b", kind: "next", label: "lighthouse_lamp_lit" }],
      groups: [{ id: "one", label: "One" }],
      kinds: KINDS,
    });
    const [route] = layout.routes;
    assert.ok(route !== undefined && route.label !== null, "the name is drawn");
  });

  test("a lane that only edges name has a row with nothing but its line", () => {
    const layout = layoutTimeline({
      nodes: ["a", "x", "y", "b"].map((id) => ({ id, label: id, lane: "one" })),
      edges: [{ id: "ab", from: "a", to: "b", kind: "next", lane: "two", label: "quiet" }, { id: "gone", from: "a", to: "nowhere", kind: "next", lane: "three" }],
      groups: [{ id: "one", label: "One" }, { id: "two", label: "Two" }, { id: "three", label: "Three" }],
      kinds: KINDS,
    });
    assert.deepEqual(layout.lanes.map((lane) => lane.group), ["one", "two"]);
    const [label, box] = [layout.routes[0]?.label, layout.lanes[1]?.box];
    assert.ok(label != null && box !== undefined && label.y > box.y && label.y + label.height < box.y + box.height);
  });

  test("an edge to something earlier runs back", () => {
    const layout = layoutTimeline({ nodes: [{ id: "a", label: "A" }, { id: "b", label: "B" }], edges: [{ id: "ba", from: "b", to: "a", kind: "next" }], groups: [], kinds: KINDS });
    assert.deepEqual(layout.routes.map((route) => route.back), [true]);
  });

  test("200 nodes take less than 100 ms", () => {
    const model = story(belowOf(3), 200);
    assert.ok(fastest(() => layoutTimeline(model)) < patience(100));
  });
});

describe("the words", () => {
  test(`name every node once and every edge at both ends, ${seedsTitle(SEEDS, 400)}`, () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const model = seed % 2 === 0 ? dialog(below, 2 + below(40)) : story(below, 2 + below(40));
      const layout = seed % 2 === 0 ? layoutFlow(model) : layoutTimeline(model);
      const words = describeGraph(model);
      assert.deepEqual(words.map((entry) => entry.node.id), [...layout.nodes.keys()]);
      const drawn = layout.routes.map((route) => route.edge).sort();
      assert.deepEqual(words.flatMap((entry) => entry.leads.map((connection) => connection.edge.id)).sort(), drawn);
      assert.deepEqual(words.flatMap((entry) => entry.comes.map((connection) => connection.edge.id)).sort(), drawn);
      if (seed % 2 === 0) {
        const back = words.flatMap((entry) => entry.leads.filter((connection) => connection.back).map((connection) => connection.edge.id)).sort();
        assert.deepEqual(back, layout.routes.filter((route) => route.back).map((route) => route.edge).sort());
      }
    }
  });

  test("leave out what a filter hides, with its edges", () => {
    const model = story(belowOf(5), 30);
    const shown = new Set(["n1", "n2", "n3", "n4", "n5"]);
    const words = describeGraph(model, shown);
    assert.deepEqual(words.map((entry) => entry.node.id), [...shown]);
    for (const entry of words) for (const connection of [...entry.leads, ...entry.comes]) assert.ok(shown.has(connection.node.id));
  });

  test("following the edges that do not jump back never reaches the same node twice", () => {
    for (const seed of SEEDS) {
      const model = dialog(belowOf(seed), 30);
      const back = backEdges(model);
      const forward = model.edges.filter((edge) => !back.has(edge.id));
      const left = new Set(model.nodes.map((node) => node.id));
      for (let before = -1; before !== left.size;) {
        before = left.size;
        for (const id of left) if (!forward.some((edge) => edge.to === id && left.has(edge.from))) left.delete(id);
      }
      assert.equal(left.size, 0, `seed ${seed}`);
    }
  });
});

describe("a very large graph", () => {
  test("lays out a dialog of 2,000 lines in which each of 500 may also jump to the last", () => {
    const nodes: GraphNode[] = Array.from({ length: 2000 }, (_unused, index) => ({ id: `n${index}`, label: `Line ${index}` }));
    const edges: GraphEdge[] = nodes.slice(1).map((node, index) => ({ id: `c${index}`, from: `n${index}`, to: node.id, kind: "next" }));
    for (let index = 0; index < 500; index++) edges.push({ id: `j${index}`, from: `n${index}`, to: "n1999", kind: "next" });
    const model: GraphModel = { nodes, edges, groups: [], kinds: KINDS };
    assert.equal(layoutFlow(model).nodes.size, 2000);
    assert.equal(layoutFlow(model, { direction: "right" }).nodes.size, 2000);
  });

  test("lays out 2,000 moments in 200 rows", () => {
    const groups = Array.from({ length: 200 }, (_unused, index) => ({ id: `t${index}`, label: `Thread ${index}` }));
    const nodes: GraphNode[] = Array.from({ length: 2000 }, (_unused, index) => ({ id: `n${index}`, label: `Moment ${index}`, lane: `t${index % 200}` }));
    const layout = layoutTimeline({ nodes, edges: [], groups, kinds: KINDS });
    assert.equal(layout.nodes.size, 2000);
    assert.equal(layout.lanes.length, 200);
  });
});

describe("the direction of a line", () => {
  test("a line to a moment of another row opens a new column, and neither picture nor words call it back", () => {
    const model: GraphModel = {
      nodes: [{ id: "a", label: "A", lane: "x" }, { id: "b", label: "B", lane: "y" }],
      edges: [{ id: "f", from: "a", to: "b", kind: "next" }],
      groups: [{ id: "x", label: "X" }, { id: "y", label: "Y" }],
      kinds: KINDS,
    };
    const layout = layoutTimeline(model);
    assert.ok((layout.nodes.get("b")?.x ?? 0) > (layout.nodes.get("a")?.x ?? 0));
    assert.equal(layout.routes[0]?.back, false);
    assert.equal(describeGraph(model, undefined, layout)[0]?.leads[0]?.back, false);
  });

  test("the words follow the reading order of a timeline, not a walk along the edges", () => {
    const model: GraphModel = {
      nodes: [{ id: "a", label: "A", lane: "x" }, { id: "b", label: "B", lane: "x" }, { id: "c", label: "C", lane: "x" }],
      edges: [
        { id: "ab", from: "a", to: "b", kind: "next", lane: "x" },
        { id: "fa", from: "b", to: "a", kind: "next" },
        { id: "bc", from: "b", to: "c", kind: "next" },
        { id: "cb", from: "c", to: "b", kind: "next" },
      ],
      groups: [{ id: "x", label: "X" }],
      kinds: KINDS,
    };
    const layout = layoutTimeline(model);
    const words = new Map(describeGraph(model, undefined, layout).flatMap((entry) => entry.leads.map((connection) => [connection.edge.id, connection.back] as const)));
    for (const route of layout.routes) assert.equal(words.get(route.edge), route.back, route.edge);
    assert.equal(words.get("ab"), false);
    assert.equal(words.get("fa"), true);
  });

  test("nested blocks that jump back are told as jumps back", () => {
    const model: GraphModel = {
      nodes: [{ id: "a", label: "A", group: "g1" }, { id: "b", label: "B", group: "g2" }, { id: "c", label: "C", group: "g1" }],
      edges: [{ id: "ab", from: "a", to: "b", kind: "next" }, { id: "bc", from: "b", to: "c", kind: "next" }],
      groups: [{ id: "g1", label: "One" }, { id: "g2", label: "Two" }],
      kinds: KINDS,
    };
    const layout = layoutFlow(model);
    const words = new Map(describeGraph(model, undefined, layout).flatMap((entry) => entry.leads.map((connection) => [connection.edge.id, connection.back] as const)));
    for (const route of layout.routes) assert.equal(words.get(route.edge), route.back, route.edge);
  });
});

describe("picture and words", () => {
  test(`agree on nodes, edges and direction with and without a filter, up to 2,000 nodes, ${seedsTitle(SEEDS, 400)}`, () => {
    for (const seed of SEEDS) {
      const below = belowOf(seed);
      const size = seed % 20 === 0 ? 1000 + below(1001) : 2 + below(60);
      const flow = seed % 2 === 0;
      const model = flow ? dialog(below, size, seed % 4 === 0) : story(below, size);
      const layout = flow ? layoutFlow(model) : layoutTimeline(model);
      const filters = [undefined, new Set(model.nodes.filter(() => below(3) > 0).map((node) => node.id))];
      for (const shown of filters) {
        const words = describeGraph(model, shown, layout);
        const ids = (shown === undefined ? model.nodes : model.nodes.filter((node) => shown.has(node.id))).map((node) => node.id);
        assert.deepEqual(words.map((entry) => entry.node.id), ids, `seed ${seed}`);
        const drawn = layout.routes.filter((route) => shown === undefined || model.edges.some((edge) => edge.id === route.edge && shown.has(edge.from) && shown.has(edge.to)));
        const told = new Map(words.flatMap((entry) => entry.leads.map((connection) => [connection.edge.id, connection.back] as const)));
        assert.deepEqual([...told.keys()].sort(), drawn.map((route) => route.edge).sort(), `seed ${seed}: edges`);
        for (const route of drawn) assert.equal(told.get(route.edge), route.back, `seed ${seed}: direction of ${route.edge}`);
        assert.deepEqual(words.flatMap((entry) => entry.comes.map((connection) => connection.edge.id)).sort(), [...told.keys()].sort(), `seed ${seed}: both ends`);
      }
    }
  });
});

describe("the words on a line of a timeline", () => {
  test("have room when the moments between share one column", () => {
    const groups = [{ id: "x", label: "X" }, { id: "y", label: "Y" }, { id: "z", label: "Z" }];
    const model: GraphModel = {
      nodes: [{ id: "a", label: "A", lane: "x" }, { id: "b", label: "B", lane: "y" }, { id: "c", label: "C", lane: "z" }, { id: "d", label: "D", lane: "x" }],
      edges: [{ id: "ad", from: "a", to: "d", kind: "next", lane: "x", label: "quiet for 2 moments" }],
      groups,
      kinds: KINDS,
    };
    const layout = layoutTimeline(model);
    assert.equal(layout.nodes.get("b")?.x, layout.nodes.get("c")?.x);
    assert.notEqual(layout.routes[0]?.label, null);
  });
});

describe("the room for the name of a row of a timeline", () => {
  test("is deep enough for a name of 18 pixels with clear room below it at 60 percent", () => {
    const model: GraphModel = {
      nodes: [{ id: "a", label: "A", lane: "x" }, { id: "b", label: "B", lane: "y" }],
      edges: [],
      groups: [{ id: "x", label: "X" }, { id: "y", label: "Y" }],
      kinds: KINDS,
    };
    const layout = layoutTimeline(model);
    for (const lane of layout.lanes) {
      const heads = [...layout.nodes.values()].map((box) => box.y - lane.box.y).filter((head) => head >= 0 && head < lane.box.height);
      assert.ok(Math.min(...heads) * 0.6 >= 18 + 8, `the head of ${lane.group} is ${String(Math.min(...heads))}`);
    }
  });
});
