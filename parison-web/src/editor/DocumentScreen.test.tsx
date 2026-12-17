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
 * Tests that a document's screen is an editor's frame that stays put: the header never scrolls away, and the module's
 * view gets its own box below it that is the only place where anything taller than the pane scrolls.
 *
 * @remarks
 * The test environment lays nothing out, so the frame is read from the classes it is made of: which boxes may not
 * shrink, which ones clip and which one scrolls.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { DocumentSummary, Project } from "@/api/types";

const project: Project = {
  id: "p1",
  name: "Sonnenbach",
  description: null,
  role: "OWNER",
  organization: null,
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  updatedBy: null,
  version: 1,
  modules: ["acme.tilemap"],
};

const summary: DocumentSummary = {
  id: "d1",
  name: "Harbor",
  module: "acme.tilemap",
  type: "map",
  dataVersion: 1,
  updatedAt: "2026-11-27T10:00:00Z",
  updatedBy: null,
  version: 1,
  progress: [],
  work: [],
} as unknown as DocumentSummary;

const installed: unknown[] = [];

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getDocument: () => Promise.resolve({ summary, content: {} }),
  getDocuments: () => Promise.resolve([summary]),
  getModules: () => Promise.resolve(installed),
}));
vi.mock("@/editor/Editor", () => ({ useEditorProject: () => project, useForgetTab: () => () => undefined }));
vi.mock("@/editor/presence", () => ({ DocumentPresence: () => null }));
vi.mock("@/session/session", () => ({ useUser: () => ({ username: "erik", displayName: "Erik", administrator: true }) }));
vi.mock("@/modules/bridge/host", () => ({ useOpenStore: () => null, useStoreSnapshot: () => null }));
vi.mock("@/modules/bridge/notices", () => ({ useModuleSource: () => ({ source: { id: "acme.tilemap", entry: "x.js" } }) }));
vi.mock("@/modules/view/ModuleDocumentView", () => ({ ModuleDocumentView: () => <div data-testid="module-view">the module's editor</div> }));

const { DocumentScreen } = await import("@/editor/DocumentScreen");

afterEach(() => {
  cleanup();
});

/**
 * Returns whether one of an element's classes matches.
 *
 * @param element - the element
 * @param pattern - the pattern for one class
 * @returns whether one matches
 */
function has(element: Element, pattern: RegExp): boolean {
  return [...element.classList].some((name) => pattern.test(name));
}

describe("the frame of a document's screen", () => {
  it("keeps the header in place and gives the module's view the only box that scrolls", async () => {
    render(
      <MemoryRouter initialEntries={["/projects/p1/documents/d1"]}>
        <Routes>
          <Route path="/projects/:projectId/documents/:documentId" element={<DocumentScreen />} />
        </Routes>
      </MemoryRouter>,
    );
    const view = await screen.findByTestId("module-view");
    const header = screen.getByRole("heading", { level: 1, name: "Harbor" }).closest("header");
    const frame = header?.parentElement;
    if (header === null || frame === null || frame === undefined) {
      throw new Error("the screen has no header in a frame");
    }
    // The frame fills the pane and is no scroll box: neither the wheel nor focus can move it.
    expect(frame.classList).toContain("min-h-0");
    expect(frame.classList).toContain("flex-1");
    expect(frame.classList).toContain("overflow-clip");
    // The header keeps its height whatever the view below it needs.
    expect(header.classList).toContain("shrink-0");
    // The view sits in a box of its own below the header: it takes the rest, may shrink to it, and scrolls what is
    // taller, with what is positioned in it held inside.
    const box = view.closest("[data-document-content]");
    if (box === null) {
      throw new Error("the view has no box of its own");
    }
    expect(box.parentElement).toBe(frame);
    for (const name of ["min-h-0", "flex-1", "overflow-auto", "relative"]) {
      expect(box.classList).toContain(name);
    }
    // Nothing between the frame and the header scrolls.
    expect(has(header, /^overflow-(?:y-)?(?:auto|scroll)$/)).toBe(false);
  });

  it("names the kind of document beside its module only when the two names differ", async () => {
    const type = (name: string, title: string): unknown => ({ name, displayName: { text: title, translations: {} } });
    installed.push({
      id: "acme.tilemap",
      state: "ACTIVE",
      displayName: "Story",
      documents: [type("map", "Story"), type("point", "Story point")],
    });
    render(
      <MemoryRouter initialEntries={["/projects/p1/documents/d1"]}>
        <Routes>
          <Route path="/projects/:projectId/documents/:documentId" element={<DocumentScreen />} />
        </Routes>
      </MemoryRouter>,
    );
    await screen.findByTestId("module-view");
    const line = (await screen.findByText("Story")).closest("p");
    expect(line?.textContent).not.toMatch(/^Story · Story/);
  });
});
