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
 * Tests of Server → Templates: uploaded and shipped templates, the problems of a template that cannot be used, a
 * refused upload that is read again once fixed, turning a template off, and deleting an uploaded one.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ManagedTemplate, TemplateUpload } from "@/api/folderTemplates";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { ServerTemplatesScreen } from "@/routes/server/Templates";

const api = vi.hoisted(() => ({
  calls: [] as string[],
  templates: [] as unknown[],
  uploads: [] as unknown[],
}));

vi.mock("@/api/folderTemplates", async (original) => ({
  ...(await original<object>()),
  getManagedTemplates: () => Promise.resolve(api.templates),
  uploadTemplate: (source: string) => {
    api.calls.push(`upload ${source.split("\n")[0] ?? ""}`);
    return Promise.resolve(api.uploads.shift());
  },
  setTemplateEnabled: (id: string, enabled: boolean, version: number | null) => {
    api.calls.push(`switch ${id} ${enabled} ${version}`);
    return Promise.resolve(api.templates[0]);
  },
  deleteTemplate: (id: string) => {
    api.calls.push(`delete ${id}`);
    return Promise.resolve();
  },
}));

/** An uploaded template that can be used. */
const CHAPTERS: ManagedTemplate = {
  id: "0b6d",
  origin: "SERVER",
  module: null,
  file: null,
  template: {
    id: "0b6d",
    origin: "SERVER",
    module: null,
    name: { text: "By chapter", translations: { de: "Nach Kapiteln" } },
    description: { text: "A folder per chapter", translations: {} },
    folders: [{ name: { text: "Chapters", translations: {} }, modules: [], folders: [] }],
    folderCount: 1,
    suggestedModules: [],
  },
  problems: [],
  enabled: true,
  updatedAt: "2026-11-28T10:00:00Z",
  updatedBy: "Erik",
  version: 2,
  source: "name: By chapter\n",
};

/** A shipped template with a problem. */
const BROKEN: ManagedTemplate = {
  id: "acme.maps:broken",
  origin: "MODULE",
  module: { id: "acme.maps", name: { text: "Maps", translations: {} } },
  file: "broken",
  template: null,
  problems: [{ line: 3, column: 11, path: "/folders/0/name", kind: "module-id", arguments: { id: "Maps" }, message: "\"Maps\" is no module id", excerpt: "    modules: [Maps]" }],
  enabled: true,
  updatedAt: null,
  updatedBy: null,
  version: null,
  source: null,
};

/** A refused upload. */
const REFUSED: TemplateUpload = {
  template: null,
  problems: [{ line: 2, column: 1, path: "/folder", kind: "unknown-field", arguments: { field: "folder", allowed: "format, name", suggestion: "folders" }, message: "unknown", excerpt: "folder:" }],
};

/**
 * Renders the page.
 */
function show(): void {
  render(<RouterProvider router={createMemoryRouter([{ path: "/server/templates", element: <ServerTemplatesScreen /> }], { initialEntries: ["/server/templates"] })} />);
}

/**
 * Returns the hidden input of template files.
 *
 * @returns the input
 */
function templateInput(): HTMLInputElement {
  return document.querySelector<HTMLInputElement>('input[accept*=".yaml"]') as HTMLInputElement;
}

beforeEach(() => {
  api.calls = [];
  api.templates = [CHAPTERS, BROKEN];
  api.uploads = [];
});

afterEach(() => {
  cleanup();
  clearResources();
});

describe("the templates of the server", () => {
  it("lists uploaded and shipped templates, and a shipped one's problem with its line, column and file", async () => {
    show();

    expect(await screen.findByText("By chapter")).toBeTruthy();
    expect(screen.getByText("Changed by Erik, " + "", { exact: false })).toBeTruthy();
    expect(screen.getByRole("heading", { name: /From modules/ })).toBeTruthy();
    expect(screen.getByText("From Maps")).toBeTruthy();
    expect(screen.getByText("broken.yaml can't be used yet: 1 problem")).toBeTruthy();
    expect(screen.getByText("Line 3, column 11")).toBeTruthy();
    expect(screen.getByText(/"Maps" isn't a module id/)).toBeTruthy();
    // Only a usable template can be offered, and only an uploaded one deleted.
    expect(screen.getAllByRole("button", { name: /^Stop offering/ })).toHaveLength(1);
    expect(screen.getAllByRole("button", { name: /^Delete/ })).toHaveLength(1);
    expect(screen.getByText(/yaml-language-server: \$schema=.*\/api\/v1\/schemas\/folder-template\.schema\.json/)).toBeTruthy();
  });

  it("keeps a refused upload with its problems and sends the fixed file", async () => {
    api.uploads = [REFUSED, { template: CHAPTERS, problems: [] }];
    const user = userEvent.setup();
    show();
    await screen.findByText("By chapter");

    await user.click(screen.getByRole("button", { name: "Upload template" }));
    await user.upload(templateInput(), new File(["name: X\nfolder:\n"], "chapters.yaml"));
    const alert = await screen.findByRole("alert");
    expect(within(alert).getByText("chapters.yaml can't be used yet: 1 problem")).toBeTruthy();
    expect(within(alert).getByText(/Did you mean folders\?/)).toBeTruthy();

    await user.click(screen.getByRole("button", { name: "Read again" }));
    await waitFor(() => expect(api.calls).toEqual(["upload name: X", "upload name: X"]));
    await waitFor(() => expect(screen.queryByText("chapters.yaml can't be used yet: 1 problem")).toBeNull());
  });

  it("turns a template off with its version, and deletes an uploaded one after asking", async () => {
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole("button", { name: "Stop offering By chapter" }));
    await waitFor(() => expect(api.calls).toContain("switch 0b6d false 2"));

    await user.click(screen.getByRole("button", { name: "Delete By chapter" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText(/Projects that started from it keep their folders/)).toBeTruthy();
    await user.click(within(dialog).getByRole("button", { name: "Delete" }));
    await waitFor(() => expect(api.calls).toContain("delete 0b6d"));
  });
});
