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
 * The example of the guide to graphs, compiled and run here: the page quotes it word for word.
 *
 * @packageDocumentation
 */

import { readFileSync } from "node:fs";
import path from "node:path";

import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";

// guide:start
import { layoutFlow } from "@parison/module-sdk";
import type { GraphModel } from "@parison/module-sdk";
import { GraphList, GraphView } from "@parison/ui";
import { useMemo } from "react";
import type { ReactElement } from "react";

/** A quest as your document stores it. */
interface Quest {
  readonly id: string;
  readonly title: string;
  readonly giver: string;
  /** The quests this one opens, each with the choice that opens it. */
  readonly opens: readonly { readonly id: string; readonly quest: string; readonly choice: string }[];
}

/**
 * Derives the graph: a pure function of the content, so it has plain tests and nothing to store.
 *
 * @param quests - the quests, in any order
 * @returns the graph
 */
export function questGraph(quests: readonly Quest[]): GraphModel {
  const ordered = [...quests].sort((a, b) => (a.id < b.id ? -1 : 1));
  return {
    nodes: ordered.map((quest) => ({ id: quest.id, label: quest.title, detail: quest.giver, ...(quest.opens.length === 0 ? { note: "Leads nowhere yet" } : {}) })),
    edges: ordered.flatMap((quest) => quest.opens.map((next) => ({ id: next.id, from: quest.id, to: next.quest, kind: "opens", label: next.choice }))),
    groups: [],
    kinds: [{ id: "opens", label: "What opens a quest", forward: "opens", backward: "opened by" }],
  };
}

/**
 * Shows the quests as a picture or as a list.
 *
 * @param props - the quests, which of the two to show, and what opens a quest
 * @returns the graph
 */
export function QuestGraph({ quests, list, onOpen }: { readonly quests: readonly Quest[]; readonly list: boolean; readonly onOpen: (id: string) => void }): ReactElement {
  const model = useMemo(() => questGraph(quests), [quests]);
  const layout = useMemo(() => layoutFlow(model), [model]);
  return list ? <GraphList label="Quests" model={model} layout={layout} onOpen={onOpen} /> : <GraphView label="Quests" model={model} layout={layout} onOpen={onOpen} />;
}
// guide:end

afterEach(cleanup);

/** Two quests, the first of which opens the second. */
const QUESTS: readonly Quest[] = [
  { id: "q2", title: "Light the lamp", giver: "Keeper", opens: [] },
  { id: "q1", title: "Find the oil", giver: "Juno", opens: [{ id: "o1", quest: "q2", choice: "Give him the oil" }] },
];

test("the example of the guide draws its quests and lists them", () => {
  const { rerender } = render(<QuestGraph quests={QUESTS} list={false} onOpen={vi.fn()} />);
  expect(screen.getAllByRole("button").slice(0, 2).map((button) => button.getAttribute("aria-label"))).toEqual(["Find the oil. Juno", "Light the lamp. Keeper. Leads nowhere yet"]);
  rerender(<QuestGraph quests={QUESTS} list onOpen={vi.fn()} />);
  expect(screen.getAllByRole("listitem")[1]?.textContent).toBe("opens Light the lamp (Give him the oil)");
});

test("the guide quotes the example word for word", () => {
  const source = readFileSync(path.join(import.meta.dirname, "graph-guide.test.tsx"), "utf8");
  const example = /\/\/ guide:start\n([\s\S]*?)\/\/ guide:end/.exec(source)?.[1] ?? "";
  const page = readFileSync(path.join(import.meta.dirname, "../../../../../../docs/module-ui/graph.md"), "utf8").replaceAll("\r\n", "\n");
  expect(example.length).toBeGreaterThan(500);
  expect(page).toContain(`\`\`\`tsx\n${example}\`\`\``);
});
