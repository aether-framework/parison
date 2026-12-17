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
 * The edges of a graph read as the shape they give it: which of them jump back, and what each node is connected with.
 *
 * @packageDocumentation
 */

import type { GraphEdge, GraphLayout, GraphModel, GraphNode } from "./model.ts";

/** A connection between two things by their ids. */
export interface Link {
  /** Its id. */
  readonly id: string;
  /** Where it begins. */
  readonly from: string;
  /** Where it ends. */
  readonly to: string;
}

/**
 * One connection of a node, as the list says it.
 *
 * @category Graph
 */
export interface GraphConnection {
  /** The edge. */
  readonly edge: GraphEdge;
  /** The node at its other end; the node itself for an edge to itself. */
  readonly node: GraphNode;
  /** Whether the edge jumps back, so that the words say "goes back to". */
  readonly back: boolean;
}

/**
 * A node with everything it is connected with.
 *
 * @category Graph
 */
export interface GraphDescription {
  /** The node. */
  readonly node: GraphNode;
  /** The edges that leave it, in the order of the model. */
  readonly leads: readonly GraphConnection[];
  /** The edges that reach it, in the order of the model. */
  readonly comes: readonly GraphConnection[];
}

/**
 * Groups links by the thing they leave or reach.
 *
 * @param links - the links
 * @param end - which end to group by
 * @returns the links of each thing, in their order
 */
export function linksBy<T extends Link>(links: readonly T[], end: "from" | "to"): ReadonlyMap<string, readonly T[]> {
  const groups = new Map<string, T[]>();
  for (const link of links) {
    const group = groups.get(link[end]);
    if (group === undefined) groups.set(link[end], [link]);
    else group.push(link);
  }
  return groups;
}

/**
 * Walks from the beginnings along the links and finds those that lead back to something on the way.
 *
 * @param ids - the things in reading order; what nothing leads to is a beginning, and in a circle its first thing
 * @param links - the links between them
 * @returns the ids of the links that jump back, and the things so that every other link leads to a later one
 */
export function walkLinks(ids: readonly string[], links: readonly Link[]): { readonly back: ReadonlySet<string>; readonly order: readonly string[] } {
  const out = linksBy(links, "from");
  const reached = new Set(links.filter((link) => link.from !== link.to).map((link) => link.to));
  const state = new Map<string, "open" | "done">();
  const back = new Set<string>();
  const finished: string[] = [];
  for (const start of [...ids.filter((id) => !reached.has(id)), ...ids]) {
    if (state.has(start)) continue;
    state.set(start, "open");
    const path = [{ id: start, next: 0 }];
    for (let step = path.at(-1); step !== undefined; step = path.at(-1)) {
      const link = out.get(step.id)?.[step.next];
      if (link === undefined) {
        state.set(step.id, "done");
        finished.push(step.id);
        path.pop();
        continue;
      }
      step.next++;
      const seen = state.get(link.to);
      if (seen === "open") back.add(link.id);
      else if (seen === undefined) {
        state.set(link.to, "open");
        path.push({ id: link.to, next: 0 });
      }
    }
  }
  return { back, order: finished.reverse() };
}

/**
 * Returns the edges whose two nodes are both there.
 *
 * @param model - the graph
 * @returns the edges, in their order
 */
export function presentEdges(model: GraphModel): readonly GraphEdge[] {
  const ids = new Set(model.nodes.map((node) => node.id));
  return model.edges.filter((edge) => ids.has(edge.from) && ids.has(edge.to));
}

/**
 * Finds the edges that jump back: following the others from the beginning never reaches the same node twice.
 *
 * @param model - the graph
 * @returns the ids of the edges that jump back, an edge from a node to itself among them
 * @category Graph
 */
export function backEdges(model: GraphModel): ReadonlySet<string> {
  return walkLinks(model.nodes.map((node) => node.id), presentEdges(model)).back;
}

/**
 * Says in reading order what each node is connected with: the list that stands beside the picture.
 *
 * @remarks
 * The list names every node and every edge the picture shows. An edge is told at both of its ends, as what its first
 * node leads to and what its second one comes from.
 *
 * @param model - the graph
 * @param shown - the ids of the nodes to name, as the picture has them after a filter; every node without it
 * @param layout - the places of the picture: an edge then jumps back exactly where the picture draws it so, which is the
 *   reading order on a timeline and the folds of nested groups in a flow; without it a walk along the edges decides
 * @returns one entry for each shown node, with its connections to shown nodes
 * @category Graph
 */
export function describeGraph(model: GraphModel, shown?: ReadonlySet<string>, layout?: GraphLayout): readonly GraphDescription[] {
  const nodes = new Map(model.nodes.filter((node) => shown === undefined || shown.has(node.id)).map((node) => [node.id, node] as const));
  const walked = backEdges(model);
  const drawn = new Map((layout?.routes ?? []).map((route) => [route.edge, route.back] as const));
  const back = { has: (id: string): boolean => drawn.get(id) ?? walked.has(id) };
  const edges = model.edges.filter((edge) => nodes.has(edge.from) && nodes.has(edge.to));
  const [out, into] = [linksBy(edges, "from"), linksBy(edges, "to")];
  /**
   * Turns edges into connections.
   *
   * @param list - the edges
   * @param end - the end at which the other node is
   * @returns the connections
   */
  const connections = (list: readonly GraphEdge[] | undefined, end: "from" | "to"): GraphConnection[] =>
    (list ?? []).flatMap((edge) => {
      const node = nodes.get(edge[end]);
      return node === undefined ? [] : [{ edge, node, back: back.has(edge.id) }];
    });
  return [...nodes.values()].map((node) => ({ node, leads: connections(out.get(node.id), "to"), comes: connections(into.get(node.id), "from") }));
}
