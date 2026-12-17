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
 * The graph model: what a picture of connected things shows, before anybody decides where it lies on the screen.
 *
 * @remarks
 * A module derives a {@link GraphModel} from its documents and never stores it. The model is plain data without React,
 * so deriving it is a pure function with ordinary tests. A layout ({@link layoutFlow} or {@link layoutTimeline}) gives
 * the nodes their places, `GraphView` of `@parison/ui` draws them, and {@link describeGraph} says the same in words.
 *
 * The order of `nodes` is the reading order: of the list, of the keyboard, and wherever a layout has to choose. Sort
 * the nodes by something the content decides before you build the model, never by the order documents were loaded in;
 * then the same content always gives the same picture.
 *
 * @packageDocumentation
 */

/**
 * One name with its color, drawn as a dot and the name on a node, so that it is told apart without color alone.
 *
 * @category Graph
 */
export interface GraphMark {
  /** What it is called, in the person's language. */
  readonly label: string;
  /** A CSS color for its dot; a neutral one without. */
  readonly color?: string;
}

/**
 * A few names a node carries, such as the threads of a moment. The node shows the first two and says how many more
 * there are; the accessible name and the list carry all of them.
 *
 * @category Graph
 */
export interface GraphMarks {
  /** What the names are, said before them in words: "Threads". */
  readonly label: string;
  /** The names. */
  readonly items: readonly GraphMark[];
}

/**
 * One thing in a graph, such as a moment of a story or a line of a dialog.
 *
 * @category Graph
 */
export interface GraphNode {
  /** Its id, unique among the nodes; use a stable one such as a document id. */
  readonly id: string;
  /** What it is called, in the person's language. */
  readonly label: string;
  /** One short line that says more about it, such as who is there. */
  readonly detail?: string;
  /** Names it carries, shown as colored dots with their names on its own line above {@link GraphNode.detail}. */
  readonly marks?: GraphMarks;
  /** One short line that asks for attention, such as "nobody sets this flag"; drawn with an icon. */
  readonly note?: string;
  /** The innermost group it belongs to in a {@link layoutFlow | flow}; groups may lie in groups. */
  readonly group?: string;
  /** The group whose row it lies in on a {@link layoutTimeline | timeline}. */
  readonly lane?: string;
  /** The group whose stretch of time it belongs to on a {@link layoutTimeline | timeline}. */
  readonly section?: string;
  /** Whether it is drawn calmly, because nothing holds it yet. */
  readonly quiet?: boolean;
}

/**
 * One connection between two nodes; two nodes may have several, and a node may be connected to itself.
 *
 * @category Graph
 */
export interface GraphEdge {
  /** Its id, unique among the edges. */
  readonly id: string;
  /** The node it leaves. */
  readonly from: string;
  /** The node it reaches. */
  readonly to: string;
  /** What it means: the id of a {@link GraphKind}. */
  readonly kind: string;
  /** What is written on it, such as the answer that leads there. */
  readonly label?: string;
  /** The lane it follows between its two nodes on a timeline; the lane of `from` without one. */
  readonly lane?: string;
}

/**
 * Nodes that belong together: a block of a dialog, a thread or a part of a story.
 *
 * @category Graph
 */
export interface GraphGroup {
  /** Its id, unique among the groups. */
  readonly id: string;
  /** What it is called. */
  readonly label: string;
  /** The group it lies in, for a flow. */
  readonly parent?: string;
  /**
   * A CSS color for its line and its mark, such as `var(--my-thread)`. It only helps to tell groups apart whose names
   * are written beside them; never let it say something that no word says.
   */
  readonly color?: string;
}

/**
 * What an edge means, in a line style and in words.
 *
 * @category Graph
 */
export interface GraphKind {
  /** Its id, unique among the kinds. */
  readonly id: string;
  /** What the legend calls it, such as "what one moment sets and another needs". */
  readonly label: string;
  /** The words of the list before the node it reaches, such as "then". */
  readonly forward: string;
  /** The words of the list before the node it comes from, such as "after". */
  readonly backward: string;
  /** How its line is drawn; `solid` without one. Kinds shown together need different lines. */
  readonly line?: "solid" | "dashed" | "dotted";
  /** Whether the line ends in an arrow; `true` without one. Leave it out where the direction is plain anyway. */
  readonly arrow?: boolean;
  /** When the labels of its edges are drawn: `always`, or only while one of the two nodes is `active`. */
  readonly labels?: "always" | "active";
}

/**
 * A whole graph. An edge that names a missing node, and a group that names a missing parent, are left out of it.
 *
 * @category Graph
 */
export interface GraphModel {
  /** The nodes in reading order. */
  readonly nodes: readonly GraphNode[];
  /** The edges; the edges of one node are read in this order. */
  readonly edges: readonly GraphEdge[];
  /** The groups, in the order their rows and stretches follow each other. */
  readonly groups: readonly GraphGroup[];
  /** What the edges mean, in the order the legend names them. */
  readonly kinds: readonly GraphKind[];
}

/**
 * A point of a laid out graph, in pixels at zoom 1.
 *
 * @category Graph
 */
export interface GraphPoint {
  /** The distance from the left edge. */
  readonly x: number;
  /** The distance from the top edge. */
  readonly y: number;
}

/**
 * A rectangle of a laid out graph.
 *
 * @category Graph
 */
export interface GraphBox extends GraphPoint {
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/**
 * The words on an edge and the room kept free for them.
 *
 * @category Graph
 */
export interface GraphLabel extends GraphBox {
  /** The words: the label of the edge, and for an edge that jumps back the name of the node it goes to. */
  readonly text: string;
}

/**
 * Where one edge runs.
 *
 * @category Graph
 */
export interface GraphRoute {
  /** The id of the edge. */
  readonly edge: string;
  /** The line, as the `d` attribute of an SVG path. */
  readonly path: string;
  /** The arrow at its end, as the `d` attribute of an SVG path. */
  readonly arrow: string;
  /** Its words; `null` when there are none or no room for them. */
  readonly label: GraphLabel | null;
  /** Whether it runs against the direction of the picture. */
  readonly back: boolean;
}

/**
 * Where one group lies.
 *
 * @category Graph
 */
export interface GraphFrame {
  /** The id of the group. */
  readonly group: string;
  /** Its rectangle. */
  readonly box: GraphBox;
  /** Whether its nodes are folded away into the rectangle. */
  readonly collapsed: boolean;
}

/**
 * A graph with a place for everything it shows.
 *
 * @category Graph
 */
export interface GraphLayout {
  /** The width of the whole picture. */
  readonly width: number;
  /** The height of the whole picture. */
  readonly height: number;
  /** The rectangle of every node that is not folded away, by its id. */
  readonly nodes: ReadonlyMap<string, GraphBox>;
  /** The routes of the edges that are drawn, in the order of the model. */
  readonly routes: readonly GraphRoute[];
  /** The frames of a flow, outer ones first. */
  readonly frames: readonly GraphFrame[];
  /** The rows of a timeline, from top to bottom. */
  readonly lanes: readonly GraphFrame[];
  /** The stretches of a timeline, from left to right. */
  readonly sections: readonly GraphFrame[];
}
