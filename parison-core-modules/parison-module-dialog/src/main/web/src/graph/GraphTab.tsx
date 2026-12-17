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
 * The graph of a conversation: how its parts follow each other and where it branches, as a picture or as a list with
 * the same content, beside what the checks found.
 *
 * @packageDocumentation
 */

import { layoutFlow, parseHistoryPath, useEditorContext, useLanguage, usePreference, useProblems } from "@parison/module-sdk";
import type { ListedProblem } from "@parison/module-sdk";
import { Button, cn, GraphList, GraphView } from "@parison/ui";
import { useMemo } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { useHere } from "../outline/here/here.ts";
import { AT_END } from "../outline/rows.ts";
import type { DialogPlace } from "../outline/tools.ts";
import { wayName } from "../outline/tree/telling.ts";
import { isObject } from "../script/document.ts";
import { Checks } from "./Checks.tsx";
import { dialogGraph, END, LOOSE } from "./dialogGraph.ts";
import type { GraphWords } from "./dialogGraph.ts";
import { graphMessages } from "./messages.ts";
import { graphPreferences } from "./preferences.ts";

/**
 * Finds the part a problem is about from where it points in the document.
 *
 * @param problem - the problem
 * @returns the id of the part, or `undefined` when it points elsewhere
 */
export function partOfProblem(problem: Pick<ListedProblem, "path">): string | undefined {
  try {
    const [list, element] = parseHistoryPath(problem.path);
    return list === "nodes" && typeof element === "object" ? String(element.id) : undefined;
  } catch {
    return undefined;
  }
}

/**
 * Finds the part a row of the outline belongs to, so the picture marks where the person is.
 *
 * @param at - the key of the row, or `null`
 * @param has - whether the graph has a part
 * @returns the id in the graph, or `null`
 */
export function partOfRow(at: string | null, has: (id: string) => boolean): string | null {
  if (at === null) return null;
  if (at === AT_END) return has(END) ? END : null;
  if (has(at)) return at;
  const part = at.split("/")[0] ?? "";
  return has(part) ? part : null;
}

/**
 * Shows the graph of a conversation with its checks.
 *
 * @remarks
 * Opening a part in the picture or the list goes to its row, the same row the outline marks, so switching back to the
 * outline finds the person where they were. Folding a group folds the part in the outline too. Whether the person
 * likes the picture or the list is kept for them; where they left the picture is kept for each conversation.
 *
 * @param place - the conversation and what can be done with it
 * @returns the tab
 */
export function GraphTab(place: DialogPlace): ReactElement {
  const t = graphMessages.useT();
  const said = messages.useT();
  const language = useLanguage();
  const listing = useProblems(useEditorContext().document.id);
  const [shape, setShape] = usePreference(graphPreferences.graphShape);
  const [camera, setCamera] = usePreference(graphPreferences.graphView);
  const at = useHere(place.tools.here, (state) => state.at);
  const { dialog, ways, kindOf, partName, nameOf, outline, tools } = place;

  const notes = useMemo(() => {
    const found = new Map<string, ListedProblem[]>();
    for (const problem of listing.problems) {
      const part = partOfProblem(problem);
      if (part !== undefined) found.set(part, [...(found.get(part) ?? []), problem]);
    }
    return new Map([...found].map(([part, list]) => [part, list.length === 1 ? (list[0]?.message ?? "") : t("graph.problems", { count: list.length })]));
  }, [listing.problems, t]);

  const model = useMemo(() => {
    const words: GraphWords = {
      next: { label: t("graph.next"), forward: t("graph.then"), backward: t("graph.after") },
      branch: { label: t("graph.branch"), forward: t("graph.leadsTo"), backward: t("graph.comesFrom") },
      jump: { label: t("graph.jump"), forward: t("graph.jumpsTo"), backward: t("graph.jumpedFrom") },
      end: t("graph.end"), loose: t("graph.loose"), gone: t("graph.gone"), unreached: t("graph.unreached"), astray: t("graph.astray"),
    };
    return dialogGraph(dialog, {
      ways, notes, words,
      part: partName,
      way: (node, outcome) => wayName(node, outcome, { t: said, language, kindOf }),
      detail: (node) => (node.kind === "line" && isObject(node) && typeof node.speaker === "string" ? nameOf(node.speaker).text : node.kind === "call" ? t("graph.calls") : undefined),
    });
  }, [dialog, ways, notes, partName, said, language, kindOf, nameOf, t]);

  const collapsed = useMemo(() => new Set(outline.rows.flatMap((row) => (row.is === "part" && row.folded ? [row.node.id] : []))), [outline]);
  const layout = useMemo(() => layoutFlow(model, { collapsed }), [model, collapsed]);
  const ids = useMemo(() => new Set(model.nodes.map((node) => node.id)), [model]);
  const current = partOfRow(at, (id) => ids.has(id));
  const open = (id: string): void => tools.go(id === END ? AT_END : id);
  const fold = (group: string): void => {
    if (group !== LOOSE) tools.fold(group, !collapsed.has(group));
  };

  const parts = model.nodes.filter((node) => node.id !== END).length;
  const picture = parts > 0 && shape !== "list";
  const body = parts === 0
    ? <p className="max-w-prose p-6 text-ui text-pretty text-text-secondary">{t("graph.empty")}</p>
    : shape === "list"
      ? <GraphList label={t("graph.label")} model={model} layout={layout} current={current} onOpen={open} className="px-4 py-3" />
      : <GraphView label={t("graph.label")} model={model} layout={layout} current={current} onOpen={open} onFold={fold} camera={camera} onCamera={setCamera} className="min-h-0 flex-1" />;

  return (
    <div className="flex flex-col">
      <div className="flex shrink-0 flex-wrap items-center gap-x-4 gap-y-2 border-b border-border px-4 py-2">
        <p className="text-ui text-text-secondary">{t("graph.count", { count: parts })}</p>
        <div role="group" aria-label={t("graph.shape")} className="ms-auto flex gap-1">
          {(["picture", "list"] as const).map((option) => (
            <Button key={option} size="sm" variant={option === shape ? "secondary" : "ghost"} aria-pressed={option === shape} onClick={() => setShape(option)}>{t(`graph.${option}`)}</Button>
          ))}
        </div>
      </div>
      <div className={cn("flex flex-col lg:flex-row", picture && "lg:h-[clamp(24rem,70vh,56rem)]")}>
        <div className={cn("flex min-w-0 flex-1 flex-col", picture && "h-[clamp(24rem,70vh,56rem)] lg:h-auto")}>{body}</div>
        <Checks listing={listing} partOf={partOfProblem} onShow={open} className="shrink-0 border-t border-border lg:w-80 lg:border-s lg:border-t-0" />
      </div>
    </div>
  );
}
