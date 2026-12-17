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
 * Tests of the dialog box block next to a translation: it says how far the text overflows in the language being
 * written, lists other languages briefly, and shows nothing for a string without an owner or without findings.
 *
 * @packageDocumentation
 */

import { ContributionOutlet } from "@parison/module-sdk";
import type { HostProblems, ListedProblem, ProblemListing } from "@parison/module-sdk";
import { createFakeHost, fakeHostBridge, renderContribution } from "@parison/module-sdk/testing";
import { cleanup } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";

import definition from "../index.ts";
import type { EntryContextLike } from "./slot.ts";

afterEach(cleanup);

/**
 * Creates a host whose problems listing holds the given problems for one document.
 *
 * @param document - the document's id
 * @param problems - its problems as code, message and path
 * @returns the host
 */
function hostWith(document: string, problems: readonly { readonly code: string; readonly message: string; readonly path: string }[]): ReturnType<typeof createFakeHost> {
  const host = createFakeHost();
  const ready: ProblemListing = {
    status: "ready",
    checking: false,
    problems: problems.map((problem) => ({ ...problem, source: "core.glazz2d", severity: "warning", documentId: document }) as unknown as ListedProblem),
  };
  const off: ProblemListing = { status: "off", problems: [], checking: false };
  const listing: HostProblems = {
    state: (_project, id) => (id === document ? ready : off),
    subscribe: () => () => undefined,
    refresh: () => undefined,
  };
    // The fake host lists no problems; its bridge is given a listing the way the shell's bridge offers one.
  Object.assign(fakeHostBridge(host), { problems: () => listing });
  return host;
}

/**
 * Renders the block for a string.
 *
 * @param host - the host
 * @param props - the block's properties
 * @returns the rendered view
 */
async function renderBlock(host: ReturnType<typeof createFakeHost>, props: EntryContextLike): Promise<Awaited<ReturnType<typeof renderContribution>>> {
  return renderContribution(definition, "core.translation/context@1", "box-fit", {
    host,
    render: (block) => <ContributionOutlet contribution={block} load={block.value.load} props={props} fallback="failed" />,
  });
}

const PROBLEMS = [
  { code: "glazz2d-text-overflow", message: "de: Mira's description needs 5 lines, the box holds 3", path: "values.description" },
  { code: "glazz2d-text-overflow", message: "ja: Mira's description needs 4 lines, the box holds 3", path: "values.description" },
  { code: "glazz2d-text-overflow", message: "de: Mira's name needs 2 lines, the box holds 1", path: "values.name" },
];

test("the working language's overflow is said in a sentence, the other languages briefly", async () => {
  const view = await renderBlock(hostWith("c1", PROBLEMS), { entry: { id: "e", key: "npc.mira.description", owner: { document: "c1", slot: "description" } }, language: "de" });
  expect(await view.findByText("Too long for the dialog box in German: it needs 5 lines, the box holds 3.")).toBeTruthy();
  expect(view.getByText("Also too long in Japanese (4 lines, the box holds 3).")).toBeTruthy();
  expect(view.queryByText(/2 lines/)).toBeNull();
});

test("a string without an owner shows nothing, even when its key looks like a character's", async () => {
  const view = await renderBlock(hostWith("c1", PROBLEMS), { entry: { id: "e", key: "npc.mira.description" }, language: "de" });
  await new Promise((resolve) => setTimeout(resolve, 20));
  expect(view.container.textContent).toBe("");
});

test("a text that fits shows nothing", async () => {
  const view = await renderBlock(hostWith("c1", PROBLEMS), { entry: { id: "e", key: "k", owner: { document: "c2", slot: "name" } }, language: "de" });
  await new Promise((resolve) => setTimeout(resolve, 20));
  expect(view.container.textContent).toBe("");
});
