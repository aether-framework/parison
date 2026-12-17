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
 * Tests of the folder step of the guided project creation: starting empty by default, from a template the server
 * offers, which chooses the modules its folders name, or from the person's own file, whose problems show with line
 * and column until a fixed file is read.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { FolderTemplate, TemplateProblem } from "@/api/folderTemplates";
import type { ModuleInfo, Project } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { FirstProjectScreen } from "@/onboarding/FirstProject";

const api = vi.hoisted(() => ({
  calls: [] as string[],
  templates: [] as unknown[],
}));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve([MAPS]),
  createProject: (name: string) => {
    api.calls.push(`create ${name}`);
    return Promise.resolve({ id: "p9", name, role: "OWNER", modules: [] } as unknown as Project);
  },
  enableModule: (project: string, module: string) => {
    api.calls.push(`enable ${module} in ${project}`);
    return Promise.resolve();
  },
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getLanguages: () => Promise.resolve({ languages: { source: null, languages: [], version: 3 }, documents: [], changed: 0 }),
  setLanguages: () => Promise.resolve({ languages: { source: "en", languages: ["en"], version: 4 }, documents: [], changed: 0 }),
  markWelcomed: () => Promise.resolve({ firstWelcomedAt: "2026-11-28T10:00:00Z" }),
}));
vi.mock("@/api/organizations", async (original) => ({ ...(await original<object>()), getOrganizations: () => Promise.resolve([]) }));
vi.mock("@/api/folderTemplates", async (original) => ({
  ...(await original<object>()),
  getOfferedTemplates: () => Promise.resolve(api.templates),
  checkTemplate: (source: string) => {
    api.calls.push(`check ${source.length}`);
    return Promise.resolve(source.includes("2024") ? { template: null, problems: [NUMBER] } : { template: OWN_TEMPLATE, problems: [] });
  },
  applyTemplate: (project: string, from: { template?: string; source?: string }, language: string) => {
    api.calls.push(`apply ${from.template ?? "own file"} in ${project} (${language})`);
    return Promise.resolve({ folders: 3, problems: [] });
  },
}));

/** A map module that works in no language, so no language step follows. */
const MAPS = {
  file: "maps.jar",
  state: "ACTIVE",
  id: "acme.tilemap",
  version: "1.0.0",
  displayName: "Maps",
  description: { text: "Levels and tiles", translations: {} },
  problems: [],
  icon: "map",
  documents: [],
  warnings: [],
  ui: null,
  sha256: null,
  installedAt: null,
  activities: [],
} as unknown as ModuleInfo;

/** A template the server offers, whose folders name the map module. */
const BY_REGION: FolderTemplate = {
  id: "acme.tilemap:by-region",
  origin: "MODULE",
  module: { id: "acme.tilemap", name: { text: "Maps", translations: {} } },
  name: { text: "By region", translations: { de: "Nach Regionen" } },
  description: { text: "A folder per region", translations: {} },
  folders: [
    { name: { text: "Regions", translations: {} }, modules: [], folders: [{ name: { text: "Harbor", translations: {} }, modules: ["acme.tilemap"], folders: [] }] },
    { name: { text: "Shared", translations: {} }, modules: [], folders: [] },
  ],
  folderCount: 3,
  suggestedModules: ["acme.tilemap", "core.translation"],
};

/** The template of the person's fixed file. */
const OWN_TEMPLATE: FolderTemplate = { ...BY_REGION, id: "", origin: null, module: null, name: { text: "Mine", translations: {} }, suggestedModules: [] };

/** The problem of the person's first file. */
const NUMBER: TemplateProblem = {
  line: 3,
  column: 11,
  path: "/folders/0/name",
  kind: "wrong-type",
  arguments: { expected: "text", found: "number" },
  message: "Expected a text here, but found a number",
  excerpt: "  - name: 2024",
};

/**
 * Shows where the flow landed.
 *
 * @returns the page
 */
function Landed(): ReactElement {
  const location = useLocation();
  return <p>{`Landed on ${location.pathname}`}</p>;
}

/**
 * Renders the page at `/new-project`.
 */
function show(): void {
  const router = createMemoryRouter(
    [
      { path: "/new-project", element: <FirstProjectScreen /> },
      { path: "/projects/:projectId", element: <Landed /> },
      { path: "/projects/:projectId/welcome", element: <Landed /> },
    ],
    { initialEntries: ["/new-project"] },
  );
  render(<RouterProvider router={router} />);
}

/**
 * Names the project and goes on to the folder step.
 *
 * @param user - the user
 */
async function toFolders(user: ReturnType<typeof userEvent.setup>): Promise<void> {
  await user.type(await screen.findByLabelText("Project name"), "Atlas");
  await user.click(screen.getByRole("button", { name: "Continue" }));
  expect(await screen.findByRole("heading", { name: "Which folders should Atlas start with?" })).toBeTruthy();
}

/**
 * Returns the hidden input of template files.
 *
 * @returns the input
 */
function templateInput(): HTMLInputElement {
  const input = document.querySelector<HTMLInputElement>('input[accept*=".yaml"]');
  expect(input).not.toBeNull();
  return input as HTMLInputElement;
}

beforeEach(() => {
  api.calls = [];
  api.templates = [BY_REGION];
});

afterEach(() => {
  cleanup();
  clearResources();
});

describe("the folder step of creating a project", () => {
  it("starts empty by default and creates no folders", async () => {
    const user = userEvent.setup();
    show();
    await toFolders(user);

    expect((screen.getByRole("radio", { name: /Start empty/ }) as HTMLInputElement).checked).toBe(true);
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Create project" }));

    expect(await screen.findByText("Landed on /projects/p9")).toBeTruthy();
    expect(api.calls).toEqual(["create Atlas"]);
  });

  it("shows a template's folders, chooses the installed modules it names, and creates its folders in the interface language", async () => {
    const user = userEvent.setup();
    show();
    await toFolders(user);

    expect(screen.getByText("Harbor")).toBeTruthy();
    await user.click(screen.getByRole("radio", { name: /By region/ }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    expect((await screen.findByRole("checkbox", { name: /Maps/ }) as HTMLInputElement).checked).toBe(true);
    await user.click(screen.getByRole("button", { name: "Create project" }));

    expect(await screen.findByText("Landed on /projects/p9")).toBeTruthy();
    expect(api.calls).toEqual(["create Atlas", "apply acme.tilemap:by-region in p9 (en)", "enable acme.tilemap in p9"]);
  });

  it("reads the person's own file, names its problem with line and column, and goes on once a fixed file is read", async () => {
    const user = userEvent.setup();
    show();
    await toFolders(user);

    await user.click(screen.getByRole("radio", { name: /Your own template file/ }));
    await user.upload(templateInput(), new File(["name: Mine\nfolders:\n  - name: 2024\n"], "mine.yaml", { type: "application/yaml" }));
    expect(await screen.findByText("Line 3, column 11")).toBeTruthy();
    expect(screen.getByText(/Expected a text here, but found a number\. Put it in quotes/)).toBeTruthy();
    expect(screen.getByText("mine.yaml can't be used yet: 1 problem")).toBeTruthy();

    await user.click(screen.getByRole("button", { name: "Continue" }));
    expect(screen.getByRole("heading", { name: "Which folders should Atlas start with?" })).toBeTruthy();

    await user.click(screen.getByRole("button", { name: "Choose another file" }));
    await user.upload(templateInput(), new File(["name: Mine\nfolders:\n  - name: Harbor\n"], "mine.yaml", { type: "application/yaml" }));
    await waitFor(() => expect(screen.queryByText("Line 3, column 11")).toBeNull());
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Create project" }));

    expect(await screen.findByText("Landed on /projects/p9")).toBeTruthy();
    expect(api.calls.filter((call) => !call.startsWith("check"))).toEqual(["create Atlas", "apply own file in p9 (en)"]);
  });

  it("offers a template file on the name step when the server offers no template", async () => {
    api.templates = [];
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Atlas");
    await user.click(screen.getByRole("button", { name: "Start from a template file" }));

    expect(await screen.findByRole("heading", { name: "Which folders should Atlas start with?" })).toBeTruthy();
    expect((screen.getByRole("radio", { name: /Your own template file/ }) as HTMLInputElement).checked).toBe(true);
    await user.click(screen.getByRole("button", { name: "Continue" }));
    expect(screen.getByText("Choose a template file, or start empty.")).toBeTruthy();
  });
});
