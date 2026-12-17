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
 * The lines of a graph and the words on them.
 *
 * @packageDocumentation
 */

import type { GraphEdge, GraphGroup, GraphKind, GraphRoute } from "@parison/module-sdk";
import { memo } from "react";
import type { ReactElement } from "react";

import { cn } from "../../lib/cn.ts";

/** An edge with everything that decides how it is drawn. */
export interface GraphLine {
  /** The edge. */
  readonly edge: GraphEdge;
  /** Where it runs. */
  readonly route: GraphRoute;
  /** What it means; `undefined` for a kind the graph does not name. */
  readonly kind: GraphKind | undefined;
  /** The color of its lane; `undefined` without one. */
  readonly color: string | undefined;
}

/** The dashes of each line style. */
const DASHES = { solid: undefined, dashed: "6 5", dotted: "1.5 5" } as const;

/**
 * Returns the color a line is drawn in: its lane's, or a quiet one that the text stands out from.
 *
 * @param color - the color of its lane
 * @param active - whether one of its nodes is under the pointer or has the focus
 * @returns the CSS color
 */
function inkOf(color: string | undefined, active: boolean): string {
  return color ?? (active ? "var(--foreground)" : "var(--muted-foreground)");
}

/** The properties of {@link GraphLines}. */
export interface GraphLinesProps {
  /** The lines, in the order they are drawn. */
  readonly lines: readonly GraphLine[];
  /** Whether they are drawn strongly, because they belong to the node the person looks at. */
  readonly active?: boolean;
}

/**
 * Draws lines. They are a picture only: the list beside the graph says the same in words.
 *
 * @param props - the properties
 * @returns the lines of an SVG
 */
export const GraphLines = memo(function GraphLines({ lines, active = false }: GraphLinesProps): ReactElement {
  return (
    <>
      {lines.map(({ edge, route, kind, color }) => {
        const ink = inkOf(color, active);
        const width = (color === undefined ? 1.25 : 2.25) + (active ? 0.75 : 0);
        return (
          <g key={edge.id} className="forced-colors:[color:CanvasText]" style={{ color: ink }}>
            <path d={route.path} fill="none" stroke="currentColor" strokeWidth={width} strokeLinecap="round" strokeDasharray={DASHES[kind?.line ?? "solid"]} />
            {kind?.arrow !== false && <path d={route.arrow} fill="currentColor" />}
          </g>
        );
      })}
    </>
  );
});

/** The properties of {@link GraphWords}. */
export interface GraphWordsProps extends GraphLinesProps {
  /** The sign of an edge that jumps back. */
  readonly backMark: ReactElement;
}

/**
 * Writes the words on lines, each in the room the layout kept free for it. What does not fit is cut here and whole in
 * the list.
 *
 * @param props - the properties
 * @returns the words
 */
export const GraphWords = memo(function GraphWords({ lines, active = false, backMark }: GraphWordsProps): ReactElement {
  return (
    <>
      {lines.map(({ edge, route, kind }) => {
        const label = route.label;
        if (label === null || (!active && kind?.labels === "active")) return null;
        return (
          <span
            key={edge.id}
            title={label.text}
            className={cn(
              "absolute flex items-center justify-center gap-1 rounded-[6px] bg-glass-solid px-1.5 text-caption [&_svg]:size-3 [&_svg]:shrink-0",
              active ? "text-foreground" : "text-text-secondary",
            )}
            style={{ left: label.x, top: label.y, width: label.width, height: label.height }}
          >
            {route.back && backMark}
            <span className="truncate">{label.text}</span>
          </span>
        );
      })}
    </>
  );
});

/**
 * Says what the lines mean, with a piece of each.
 *
 * @param props - the kinds the graph uses
 * @returns the legend
 */
export function GraphLegend({ kinds }: { readonly kinds: readonly GraphKind[] }): ReactElement {
  return (
    <ul className="flex min-w-0 flex-wrap items-center gap-x-4 gap-y-1">
      {kinds.map((kind) => (
        <li key={kind.id} className="flex items-center gap-2 text-caption text-text-secondary">
          <svg width="26" height="8" aria-hidden className="shrink-0 text-muted-foreground">
            <path d="M1 4H25" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeDasharray={DASHES[kind.line ?? "solid"]} />
          </svg>
          {kind.label}
        </li>
      ))}
    </ul>
  );
}

/** A group with its color, for the names of rows. */
export type ColoredGroup = Pick<GraphGroup, "label" | "color">;

/**
 * Shows the name of a row, with a piece of its line if it has a color.
 *
 * @param props - the group
 * @returns the name
 */
export function LaneName({ group }: { readonly group: ColoredGroup }): ReactElement {
  return (
    <>
      {group.color !== undefined && <span className="h-[3px] w-4 shrink-0 rounded-full forced-colors:bg-[CanvasText]" style={{ backgroundColor: group.color }} />}
      <span className="truncate">{group.label}</span>
    </>
  );
}
