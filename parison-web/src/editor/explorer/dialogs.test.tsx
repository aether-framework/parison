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
 * Tests of the dialogs for documents and projects: what they say, and that they do not let the person guess.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import i18n from "i18next";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import "@/i18n/i18n";
import type { DocumentSummary, ModuleInfo, Project } from "@/api/types";
import { NewProject } from "@/components/NewProject";
import { DeleteDocument } from "@/editor/explorer/DeleteDocument";
import { NewDocument } from "@/editor/explorer/NewDocument";

const created = vi.fn();
let refusal: unknown = null;

vi.mock("@/api/parison", async (original) => ({
  ...(await original<typeof import("@/api/parison")>()),
  createDocument: (...args: unknown[]) => {
    created(...args);
    return refusal === null ? Promise.resolve({ summary: { id: "new-1" } }) : Promise.reject(refusal);
  },
  createProject: () => Promise.resolve({ id: "p-new" }),
}));

beforeEach(() => {
  created.mockClear();
  refusal = null;
});
afterEach(async () => {
  cleanup();
  await i18n.changeLanguage("en");
});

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
  modules: ["acme.words"],
};

const words: ModuleInfo = {
  file: "words.jar",
  state: "ACTIVE",
  id: "acme.words",
  version: "1.0.0",
  displayName: "Wordbooks",
  displayNames: { de: "Wörterbücher" },
  problems: [],
  icon: null,
  documents: [
    {
      name: "book",
      dataVersion: 1,
      formats: [],
      displayName: { text: "Wordbook", translations: { de: "Wörterbuch" } },
    },
  ],
  warnings: [],
  ui: null,
  sha256: null,
  installedAt: null,
};

const world: ModuleInfo = {
  ...words,
  file: "world.jar",
  id: "acme.atlas",
  displayName: "World",
  displayNames: { de: "Welt" },
  documents: [
    {
      name: "world",
      dataVersion: 1,
      formats: [],
      displayName: { text: "World", translations: { de: "Welt" } },
      onePerProject: true,
    },
  ],
};

const worldProject: Project = { ...project, modules: ["acme.words", "acme.atlas"] };

const theWorld: DocumentSummary = {
  id: "w1",
  module: "acme.atlas",
  type: "world",
  name: "World",
  dataVersion: 1,
  updatedAt: "2026-01-01T00:00:00Z",
  updatedBy: null,
  version: 1,
  progress: [],
  work: [],
};

/**
 * Builds the refusal the server answers a second document of a type a project holds once with.
 *
 * @param holder - what the refusal names of the document the project has
 * @returns the refusal
 */
function onePerProject(holder: Record<string, unknown>): ApiError {
  return new ApiError(409, "Only one per project", "A project has only one World, and this project has one already.", "urn:parison:problem:one-per-project", {
    type: "urn:parison:problem:one-per-project",
    keysTaken: [{ name: "one per project", ...holder }],
  });
}

/**
 * Builds a document summary.
 *
 * @param progress - what the module reports for it
 * @returns the summary
 */
function summary(progress: DocumentSummary["progress"]): DocumentSummary {
  return {
    id: "d1",
    module: "acme.words",
    type: "book",
    name: "Dialogue Sonnenbach",
    dataVersion: 1,
    updatedAt: "2026-01-01T00:00:00Z",
    updatedBy: null,
    version: 1,
    progress,
    work: [],
  };
}

describe("NewDocument", () => {
  it("says what it creates and where, and keeps the create button enabled", () => {
    render(<NewDocument project={project} modules={[words]} initialModule="acme.words" onClose={() => undefined} onCreated={() => undefined} />);
    const dialog = screen.getByRole("dialog", { name: "New Wordbook" });
    expect(within(dialog).getByText("Added to the top of Sonnenbach.")).toBeTruthy();
    const create = within(dialog).getByRole("button", { name: "Create Wordbook" });
    expect((create as HTMLButtonElement).disabled).toBe(false);
    expect(within(dialog).queryByText(/\.book/)).toBeNull();
  });

  it("puts the cursor in the name and creates what was typed", async () => {
    const onCreated = vi.fn();
    render(<NewDocument project={project} modules={[words]} initialModule="acme.words" onClose={() => undefined} onCreated={onCreated} />);
    const name = screen.getByRole("textbox", { name: "Name" });
    expect(document.activeElement).toBe(name);
    await userEvent.type(name, "Credits{Enter}");
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith("new-1"));
    expect(created).toHaveBeenCalledWith("p1", "acme.words", "book", "Credits", null);
  });

  it("refuses a name that is taken and says so next to the field", async () => {
    render(
      <NewDocument
        project={project}
        modules={[words]}
        documents={[summary([])]}
        initialModule="acme.words"
        onClose={() => undefined}
        onCreated={() => undefined}
      />,
    );
    await userEvent.type(screen.getByRole("textbox", { name: "Name" }), "Dialogue Sonnenbach{Enter}");
    expect(screen.getByText("“Dialogue Sonnenbach” already exists in this folder.")).toBeTruthy();
    expect(created).not.toHaveBeenCalled();
  });

  it("marks a type the project already holds once and opens that document instead of creating one", async () => {
    await i18n.changeLanguage("de");
    const onOpen = vi.fn();
    const onCreated = vi.fn();
    render(
      <NewDocument
        project={worldProject}
        modules={[words, world]}
        documents={[summary([]), theWorld]}
        initialModule=""
        onClose={() => undefined}
        onCreated={onCreated}
        onOpen={onOpen}
      />,
    );
    const area = screen.getByRole("radio", { name: /Welt/ });
    expect(area.closest("label")?.textContent).toContain("Schon da");
    await userEvent.click(area);
    expect(screen.getByText("Welt gibt es nur einmal pro Projekt. In deinem gibt es schon „Welt“.")).toBeTruthy();
    expect(screen.queryByRole("textbox", { name: "Name" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Welt anlegen" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "„Welt“ öffnen" }));
    expect(onOpen).toHaveBeenCalledWith("w1");
    expect(onCreated).not.toHaveBeenCalled();
    expect(created).not.toHaveBeenCalled();
  });

  it("offers the other content areas as before while one area is held", async () => {
    render(
      <NewDocument
        project={worldProject}
        modules={[words, world]}
        documents={[theWorld]}
        initialModule="acme.words"
        onClose={() => undefined}
        onCreated={() => undefined}
        onOpen={() => undefined}
      />,
    );
    expect(screen.getByRole("radio", { name: /Wordbooks/ }).closest("label")?.textContent).not.toContain("Already there");
    await userEvent.type(screen.getByRole("textbox", { name: "Name" }), "Credits{Enter}");
    await waitFor(() => expect(created).toHaveBeenCalledWith("p1", "acme.words", "book", "Credits", null));
  });

  it("words the server's refusal of a second one and offers the document it names", async () => {
    refusal = onePerProject({ document: "w1", documentName: "World", inTrash: false });
    const onOpen = vi.fn();
    render(
      <NewDocument
        project={worldProject}
        modules={[words, world]}
        documents={[]}
        initialModule="acme.atlas"
        onClose={() => undefined}
        onCreated={() => undefined}
        onOpen={onOpen}
      />,
    );
    await userEvent.type(screen.getByRole("textbox", { name: "Name" }), "Second{Enter}");
    expect(await screen.findByText("A project has only one World, and yours has one already: “World”.")).toBeTruthy();
    expect(screen.queryByText(/this project has one already/)).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Open “World”" }));
    expect(onOpen).toHaveBeenCalledWith("w1");
  });

  it("says when the one document is in the trash or out of sight, without a dead open button", async () => {
    refusal = onePerProject({ document: "w1", documentName: "World", inTrash: true });
    render(
      <NewDocument
        project={worldProject}
        modules={[words, world]}
        documents={[]}
        initialModule="acme.atlas"
        onClose={() => undefined}
        onCreated={() => undefined}
        onOpen={() => undefined}
      />,
    );
    await userEvent.type(screen.getByRole("textbox", { name: "Name" }), "Second{Enter}");
    expect(await screen.findByText("A project has only one World, and yours is in the trash: “World”. It keeps its place until the trash is emptied.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Open/ })).toBeNull();
    cleanup();

    refusal = onePerProject({ inTrash: false });
    render(
      <NewDocument
        project={worldProject}
        modules={[words, world]}
        documents={[]}
        initialModule="acme.atlas"
        onClose={() => undefined}
        onCreated={() => undefined}
        onOpen={() => undefined}
      />,
    );
    await userEvent.type(screen.getByRole("textbox", { name: "Name" }), "Second{Enter}");
    expect(await screen.findByText("A project has only one World, and yours has one already, in a place you cannot open.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Open/ })).toBeNull();
  });
});

describe("DeleteDocument", () => {
  it("names what goes in the person's words, says the notice after it undoes it, and shows no file path", () => {
    const facets: DocumentSummary["progress"] = [
      { kind: "LANGUAGE", id: "en", done: 200, total: 212 },
      { kind: "LANGUAGE", id: "de", done: 100, total: 212 },
      { kind: "LANGUAGE", id: "ja", done: 0, total: 212 },
    ];
    render(<DeleteDocument document={summary(facets)} modules={[words]} onConfirm={() => undefined} onClose={() => undefined} onReturnFocus={() => false} />);
    const dialog = screen.getByRole("alertdialog", { name: "Delete “Dialogue Sonnenbach”?" });
    expect(within(dialog).getByText("212 entries in English, German, and Japanese go with it.")).toBeTruthy();
    expect(within(dialog).getByText("Wordbook in Wordbooks. You can undo this right after, from the notice that follows.")).toBeTruthy();
    expect(within(dialog).queryByText(/acme|\.book|\//)).toBeNull();
    expect(within(dialog).getByRole("button", { name: "Delete Dialogue Sonnenbach" })).toBeTruthy();
  });

  it("counts entries without languages, and falls back when the module reports nothing", () => {
    const { rerender } = render(
      <DeleteDocument
        document={summary([{ kind: "PLAIN", id: "all", done: 1, total: 1 }])}
        modules={[words]}
        onConfirm={() => undefined}
        onClose={() => undefined}
        onReturnFocus={() => false}
      />,
    );
    expect(screen.getByText("1 entry goes with it.")).toBeTruthy();
    rerender(<DeleteDocument document={summary([])} modules={undefined} onConfirm={() => undefined} onClose={() => undefined} onReturnFocus={() => false} />);
    expect(screen.getByText("Everything in it goes with it.")).toBeTruthy();
    expect(screen.getByText("You can undo this right after, from the notice that follows.")).toBeTruthy();
  });

  it("starts on Cancel, keeps the document on Cancel and deletes it on confirm", async () => {
    const onConfirm = vi.fn();
    const onClose = vi.fn();
    render(<DeleteDocument document={summary([])} modules={[words]} onConfirm={onConfirm} onClose={onClose} onReturnFocus={() => false} />);
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Cancel" }));
    await userEvent.click(screen.getByRole("button", { name: "Cancel" }));
    expect(onConfirm).not.toHaveBeenCalled();
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("confirms with the document", async () => {
    const onConfirm = vi.fn();
    render(<DeleteDocument document={summary([])} modules={[words]} onConfirm={onConfirm} onClose={() => undefined} onReturnFocus={() => false} />);
    await userEvent.click(screen.getByRole("button", { name: "Delete Dialogue Sonnenbach" }));
    expect(onConfirm).toHaveBeenCalledWith(expect.objectContaining({ id: "d1" }));
  });
});

describe("NewProject", () => {
  it("opens the guided page that creates a project", async () => {
    render(
      <MemoryRouter initialEntries={["/projects/p1"]}>
        <Routes>
          <Route
            path="/projects/p1"
            element={
              <NewProject>
                <button type="button">Add project</button>
              </NewProject>
            }
          />
          <Route path="/new-project" element={<p>Guided page</p>} />
        </Routes>
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Add project" }));
    expect(await screen.findByText("Guided page")).toBeTruthy();
  });
});

