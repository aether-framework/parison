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
 * Tests that the project's problems name their documents the way every other list does.
 *
 * @packageDocumentation
 */

import type { ListedProblem } from "@parison/module-sdk";
import { cleanup, render } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { getDocuments, getModules } from "@/api/parison";
import type { DocumentSummary, ModuleInfo } from "@/api/types";
import { clearResources } from "@/data/resource";
import { ProjectProblemGroups } from "@/editor/problems/ProblemList";
import i18n from "@/i18n/i18n";

vi.mock("@/api/parison", async (original) => ({ ...(await original<typeof import("@/api/parison")>()), getDocuments: vi.fn(), getModules: vi.fn() }));

/** A module with texts, and the one that makes a table of them and names it after itself. */
const MODULES = [
  { id: "acme.texts", displayName: "Texts", documents: [{ name: "table", namedAfterModules: true }] },
  { id: "acme.people", displayName: "People", displayNames: { de: "Leute" }, documents: [] },
] as unknown as ModuleInfo[];

/**
 * Creates a problem of a document.
 *
 * @param documentId - the document
 * @param documentName - its stored name
 * @returns the problem
 */
function problem(documentId: string, documentName: string): ListedProblem {
  return { source: "acme", code: "gap", severity: "warning", message: `A gap in ${documentId}`, documentId, documentName, part: null, path: "", fixes: [], documentVersion: 1, computedAt: null };
}

beforeEach(() => {
  clearResources();
  vi.mocked(getModules).mockResolvedValue(MODULES);
  vi.mocked(getDocuments).mockResolvedValue(
    ["t1", "t2"].map((id) => ({ id, module: "acme.texts", type: "table", name: id === "t1" ? "People" : "Harbor" })) as unknown as DocumentSummary[],
  );
});

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage("en");
});

describe("the project's problems", () => {
  it("name a document a module made in the person's language, and any other by its own name", async () => {
    await i18n.changeLanguage("de");
    const view = render(
      <MemoryRouter>
        <ProjectProblemGroups projectId="p1" problems={[problem("t1", "People"), problem("t2", "Harbor"), problem("t3", "People")]} />
      </MemoryRouter>,
    );
    await view.findByRole("link", { name: "Leute" });
    expect(view.getAllByRole("link").map((link) => link.textContent)).toEqual(["Leute", "Harbor", "People"]);
  });
});
