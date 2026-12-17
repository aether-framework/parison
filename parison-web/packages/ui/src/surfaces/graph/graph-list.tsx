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
 * A graph in words: the same nodes and edges as the picture, to read and to walk with the keyboard.
 *
 * @packageDocumentation
 */

import { describeGraph } from "@parison/module-sdk";
import type { GraphConnection, GraphLayout, GraphModel, GraphNode } from "@parison/module-sdk";
import { CircleAlert } from "lucide-react";
import { useId, useMemo } from "react";
import type { ReactElement, ReactNode } from "react";

import { cn } from "../../lib/cn.ts";
import { FOCUS_RING } from "../../lib/classes.ts";
import { useUiT } from "../../lib/messages.ts";

import { markWords } from "./marks.ts";

/** The properties of {@link GraphList}. */
export interface GraphListProps {
  /** What the list is called. */
  readonly label: string;
  /** The graph. */
  readonly model: GraphModel;
  /** Opens what a node stands for. */
  readonly onOpen: (id: string) => void;
  /** The ids of the nodes a filter keeps; every node without it. */
  readonly shown?: ReadonlySet<string>;
  /**
   * The layout of the picture beside the list. With it the list says "goes back" for exactly the lines the picture
   * draws as jumping back; pass it whenever a `GraphView` stands beside the list.
   */
  readonly layout?: GraphLayout;
  /** The id of the node that is the current one, such as the line of a dialog that is open; it is marked as such. */
  readonly current?: string | null;
  /** More classes for the outer element. */
  readonly className?: string;
}

/**
 * Says in words what a graph shows.
 *
 * @remarks
 * The nodes stand in reading order, under the names of their sections if the graph has any. Each names what it leads
 * to and what leads to it with the words of the edge's kind, the words on the edge and the name of its lane; a name in
 * such a sentence moves the focus to that node's own entry.
 *
 * @example
 * ```tsx
 * <GraphList label={t("graph")} model={model} onOpen={openDocument} />
 * ```
 *
 * @param props - the graph and what opening a node does
 * @returns the list
 */
export function GraphList({ label, model, onOpen, shown, layout, current = null, className }: GraphListProps): ReactElement {
  const t = useUiT();
  const base = useId();
  const entries = useMemo(() => describeGraph(model, shown, layout), [model, shown, layout]);
  const kinds = useMemo(() => new Map(model.kinds.map((kind) => [kind.id, kind] as const)), [model]);
  const groups = useMemo(() => new Map(model.groups.map((group) => [group.id, group.label] as const)), [model]);
  const parts = useMemo(() => {
    const bySection = new Map<string, typeof entries[number][]>();
    for (const entry of entries) {
      const section = entry.node.section ?? "";
      bySection.set(section, [...(bySection.get(section) ?? []), entry]);
    }
    return [...bySection];
  }, [entries]);
  /**
   * Returns the id of the button of a node.
   *
   * @param id - the id of the node
   * @returns the id in the page
   */
  const buttonId = (id: string): string => `${base}-${id}`;
  /**
   * Says one connection.
   *
   * @param connection - the connection
   * @param leads - whether it leaves the node whose entry this is
   * @returns the sentence
   */
  const sentence = ({ edge, node, back }: GraphConnection, leads: boolean): ReactNode => {
    const kind = kinds.get(edge.kind);
    const words = leads ? kind?.forward : kind?.backward;
    const more = [edge.label, groups.get(edge.lane ?? ""), back ? t("graphBack") : undefined].filter((word) => word !== undefined && word !== "");
    return (
      <li key={`${leads ? "to" : "from"}:${edge.id}`} className="text-ui text-text-secondary">
        {words}{" "}
        <button
          type="button"
          aria-label={t("graphGoTo", { name: node.label })}
          className={cn("rounded-[4px] text-start text-foreground underline decoration-border underline-offset-4 hover:decoration-foreground", FOCUS_RING)}
          onClick={() => document.getElementById(buttonId(node.id))?.focus()}
        >
          {node.label}
        </button>
        {more.length > 0 && ` (${more.join(" · ")})`}
      </li>
    );
  };
  if (entries.length === 0) return <p className={cn("p-4 text-ui text-text-secondary", className)}>{t("graphEmpty")}</p>;
  return (
    <section aria-label={label} className={cn("flex min-w-0 flex-col gap-8 p-4", className)}>
      {parts.map(([section, list]) => {
        const name = groups.get(section);
        return (
          <div key={section} className="flex min-w-0 flex-col gap-3">
            {name !== undefined && <h3 className="text-heading text-foreground">{name}</h3>}
            <ol className="flex min-w-0 flex-col gap-4">
              {list.map(({ node, leads, comes }) => (
                <li key={node.id} data-entry={node.id} className="flex min-w-0 max-w-[70ch] flex-col items-start gap-1">
                  <button id={buttonId(node.id)} type="button" aria-current={node.id === current ? "true" : undefined} onClick={() => onOpen(node.id)} className={cn("rounded-[6px] text-start text-ui font-medium text-foreground underline-offset-4 hover:underline aria-[current]:underline", FOCUS_RING)}>
                    {node.label}
                  </button>
                  <NodeLines node={node} />
                  {leads.length + comes.length > 0 && (
                    <ul className="flex flex-col gap-0.5">
                      {comes.map((connection) => sentence(connection, false))}
                      {leads.map((connection) => sentence(connection, true))}
                    </ul>
                  )}
                </li>
              ))}
            </ol>
          </div>
        );
      })}
    </section>
  );
}

/**
 * Shows what the picture says on a node below its name.
 *
 * @param props - the node
 * @returns the lines; nothing without any
 */
function NodeLines({ node }: { readonly node: GraphNode }): ReactElement {
  return (
    <>
      {node.marks !== undefined && <p className="text-ui text-text-secondary">{markWords(node.marks)}</p>}
      {node.detail !== undefined && <p className="text-ui text-text-secondary">{node.detail}</p>}
      {node.note !== undefined && (
        <p className="flex items-start gap-1.5 text-ui text-state-outdated-text">
          <CircleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
          {node.note}
        </p>
      )}
    </>
  );
}
