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
 * Lines between the things of a graph, as SVG paths, and the room for the words on them.
 *
 * @packageDocumentation
 */

import type { GraphPoint } from "./model.ts";

/** The way a line runs or an arrow points. */
export type Heading = "right" | "down" | "left" | "up";

/** How far an arrow reaches back from its tip. */
const ARROW_LENGTH = 7;

/** How far an arrow reaches to each side. */
const ARROW_HALF = 4;

/** The height of a label on an edge. */
export const LABEL_HEIGHT = 20;

/** The most room a label takes; longer ones are cut, and the list has them whole. */
const LABEL_WIDTH = 176;

/**
 * Writes a number for a path, short and the same on every machine.
 *
 * @param value - the number
 * @returns the number with at most one decimal
 */
function digits(value: number): string {
  return String(Math.round(value * 10) / 10);
}

/**
 * Writes a point for a path.
 *
 * @param point - the point
 * @returns its two numbers
 */
function at(point: GraphPoint): string {
  return `${digits(point.x)} ${digits(point.y)}`;
}

/**
 * Draws a soft line through points that follow each other in one direction: straight where two of them are level, an S
 * where they are not.
 *
 * @param points - the points, at least one
 * @param heading - the direction in which they follow each other
 * @returns the `d` attribute
 */
export function curvePath(points: readonly GraphPoint[], heading: "right" | "down"): string {
  return points.map((to, index) => {
    const from = points[index - 1];
    if (from === undefined) return `M${at(to)}`;
    if (heading === "right" ? from.y === to.y : from.x === to.x) return `L${at(to)}`;
    const middle = { x: (from.x + to.x) / 2, y: (from.y + to.y) / 2 };
    const [first, second] = heading === "right"
      ? [{ x: middle.x, y: from.y }, { x: middle.x, y: to.y }]
      : [{ x: from.x, y: middle.y }, { x: to.x, y: middle.y }];
    return `C${at(first)} ${at(second)} ${at(to)}`;
  }).join("");
}

/**
 * Draws a line of straight pieces with rounded corners.
 *
 * @param points - the points, at least one; each piece runs along one axis
 * @param radius - the radius of a corner, less where a piece is too short for it
 * @returns the `d` attribute
 */
export function cornerPath(points: readonly GraphPoint[], radius = 10): string {
  return points.map((point, index) => {
    const [before, after] = [points[index - 1], points[index + 1]];
    if (before === undefined) return `M${at(point)}`;
    if (after === undefined) return `L${at(point)}`;
    const [come, go] = [Math.hypot(point.x - before.x, point.y - before.y), Math.hypot(after.x - point.x, after.y - point.y)];
    const bend = Math.min(radius, come / 2, go / 2);
    if (bend < 1) return `L${at(point)}`;
    /**
     * Steps from the corner toward one of its neighbors.
     *
     * @param to - the neighbor
     * @param length - how far away it is
     * @returns the point where the corner begins or ends
     */
    const toward = (to: GraphPoint, length: number): GraphPoint => ({ x: point.x + ((to.x - point.x) * bend) / length, y: point.y + ((to.y - point.y) * bend) / length });
    return `L${at(toward(before, come))}Q${at(point)} ${at(toward(after, go))}`;
  }).join("");
}

/**
 * Draws the arrow at the end of a line.
 *
 * @param tip - where the line ends
 * @param heading - where it points
 * @returns the `d` attribute of a closed shape
 */
export function arrowPath(tip: GraphPoint, heading: Heading): string {
  const back = { right: [-1, 0], left: [1, 0], down: [0, -1], up: [0, 1] }[heading] as [number, number];
  const base = { x: tip.x + back[0] * ARROW_LENGTH, y: tip.y + back[1] * ARROW_LENGTH };
  const side = { x: back[1] * ARROW_HALF, y: back[0] * ARROW_HALF };
  return `M${at(tip)}L${at({ x: base.x + side.x, y: base.y + side.y })}L${at({ x: base.x - side.x, y: base.y - side.y })}Z`;
}

/**
 * Estimates the room a label takes, without a browser to measure it: the same on every machine.
 *
 * @param text - the words
 * @returns the width in pixels
 */
export function labelWidth(text: string): number {
  let width = 18;
  // Letters beyond U+2E80 are the wide ones of Chinese, Japanese and Korean.
  for (const letter of text) width += (letter.codePointAt(0) ?? 0) > 0x2e80 ? 12 : 7.4;
  return Math.min(LABEL_WIDTH, Math.ceil(width));
}
