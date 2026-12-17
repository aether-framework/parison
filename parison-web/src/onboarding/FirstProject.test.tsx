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
 * Tests of the guided project creation with fake map and cast modules that are not Translation: creating from the
 * name alone, the module cards turning modules on, the language step only when a chosen module works in languages,
 * import as the quieter action, and the first administrator's "Not now".
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import type { ImportNote, ModuleInfo, Project } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { FirstProjectScreen, type FirstProjectState } from "@/onboarding/FirstProject";

const api = vi.hoisted(() => ({
  calls: [] as string[],
  modules: [] as unknown[],
  failEnable: false,
  notes: [] as ImportNote[],
  refuse: null as unknown,
}));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve(api.modules),
  createProject: (name: string, organization?: string) => {
    api.calls.push(`create ${name}${organization === undefined ? "" : ` in ${organization}`}`);
    return Promise.resolve({ id: "p9", name, role: "OWNER", modules: [] } as unknown as Project);
  },
  enableModule: (project: string, module: string) => {
    api.calls.push(`enable ${module} in ${project}`);
    return api.failEnable ? Promise.reject(new Error("The module could not be turned on")) : Promise.resolve();
  },
  importProject: (file: File) => {
    api.calls.push(`import ${file.name}`);
    return api.refuse === null ? Promise.resolve({ id: "p7", name: "Starfall", documents: 1, folders: 1, notes: api.notes }) : Promise.reject(api.refuse);
  },
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getLanguages: () => Promise.resolve({ languages: { source: null, languages: [], version: 3 }, documents: [], changed: 0 }),
  setLanguages: (project: string, source: string, languages: readonly string[], version: number) => {
    api.calls.push(`languages of ${project}: ${source} [${languages.join(", ")}] at ${version}`);
    return Promise.resolve({ languages: { source, languages, version: version + 1 }, documents: [], changed: 0 });
  },
  markWelcomed: () => {
    api.calls.push("welcomed");
    return Promise.resolve({ firstWelcomedAt: "2026-11-28T10:00:00Z" });
  },
}));
vi.mock("@/api/organizations", async (original) => ({ ...(await original<object>()), getOrganizations: () => Promise.resolve([]) }));

/**
 * Builds a module as the server lists it.
 *
 * @param id - the module id
 * @param name - its name
 * @param activities - its activities
 * @returns the module
 */
function moduleInfo(id: string, name: string, activities: readonly object[]): ModuleInfo {
  return {
    file: `${id}.jar`,
    state: "ACTIVE",
    id,
    version: "1.0.0",
    displayName: name,
    description: { text: `What ${name} holds`, translations: {} },
    problems: [],
    icon: "box",
    documents: [],
    warnings: [],
    ui: null,
    sha256: null,
    installedAt: null,
    activities,
  } as unknown as ModuleInfo;
}

/** A map module with a per-language activity. */
const MAPS = moduleInfo("acme.tilemap", "Maps", [
  { id: "paint-maps", displayName: { text: "Paint maps", translations: {} }, areas: ["map"], perLanguage: false },
  { id: "letter-signs", displayName: { text: "Letter signs", translations: {} }, areas: ["map"], perLanguage: true },
]);

/** A cast module whose work is not done in languages. */
const CAST = moduleInfo("acme.npc", "Characters", [{ id: "keep-cast", displayName: { text: "Keep the cast", translations: {} }, areas: ["cast"], perLanguage: false }]);

/**
 * Shows where the flow landed and what it handed on.
 *
 * @returns the page
 */
function Landed(): ReactElement {
  const location = useLocation();
  return <p>{`Landed on ${location.pathname}${location.search} with ${JSON.stringify(location.state ?? null)}`}</p>;
}

/**
 * Renders the page at `/new-project`.
 *
 * @param state - what the page that led here hands on
 * @returns the router
 */
function show(state?: FirstProjectState): ReturnType<typeof createMemoryRouter> {
  const router = createMemoryRouter(
    [
      { path: "/new-project", element: <FirstProjectScreen /> },
      { path: "/new-project/files", element: <Landed /> },
      { path: "/projects/:projectId/welcome", element: <Landed /> },
      { path: "/projects/:projectId", element: <Landed /> },
      { path: "/welcome", element: <Landed /> },
      { path: "/", element: <Landed /> },
    ],
    { initialEntries: [{ pathname: "/new-project", state }] },
  );
  render(<RouterProvider router={router} />);
  return router;
}

beforeEach(() => {
  api.calls = [];
  api.notes = [];
  api.refuse = null;
  api.modules = [MAPS, CAST];
  api.failEnable = false;
});

afterEach(() => {
  cleanup();
  clearResources();
});

describe("the guided project creation", () => {
  it("creates the project from its name alone with Just create it, and lands in it", async () => {
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    await user.click(screen.getByRole("button", { name: "Just create it" }));

    expect(await screen.findByText("Landed on /projects/p9 with null")).toBeTruthy();
    expect(api.calls).toEqual(["create Starfall", "welcomed"]);
  });

  it("asks for a name before anything is created", async () => {
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole("button", { name: "Just create it" }));
    expect(screen.getByText("Give the project a name.")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Continue" }));
    expect(screen.getByLabelText("Project name").getAttribute("aria-invalid")).toBe("true");
    expect(api.calls).toEqual([]);
  });

  it("offers import as a quieter action than Just create it, which is quieter than Continue", async () => {
    show();
    const proceed = await screen.findByRole("button", { name: "Continue" });
    const quick = screen.getByRole("button", { name: "Just create it" });
    const archive = screen.getByRole("button", { name: "Import an archive" });

    expect(proceed.getAttribute("type")).toBe("submit");
    expect(quick.className).toContain("bg-secondary");
    expect(archive.className).not.toContain("bg-secondary");
    expect(archive.className).toContain("text-text-secondary");
  });

  it("imports an archive and lands in the imported project", async () => {
    const user = userEvent.setup();
    show();
    await screen.findByRole("button", { name: "Import an archive" });
    const input = document.querySelector<HTMLInputElement>('input[type="file"]');
    expect(input).not.toBeNull();
    await user.upload(input as HTMLInputElement, new File(["zip"], "starfall.zip", { type: "application/zip" }));

    expect(await screen.findByText("Landed on /projects/p7 with null")).toBeTruthy();
    expect(api.calls).toEqual(["import starfall.zip", "welcomed"]);
  });

  it("takes a ZIP of files from elsewhere to bringing them in, recognized by the problem type alone", async () => {
    api.refuse = new ApiError(422, "Not a Parison archive", "Das Archiv ist kein Parison-Archiv", "urn:parison:problem:not-parison-archive");
    const user = userEvent.setup();
    show();
    await screen.findByRole("button", { name: "Import an archive" });
    await user.upload(document.querySelector<HTMLInputElement>('input[type="file"]') as HTMLInputElement, new File(["zip"], "assets.zip", { type: "application/zip" }));

    expect(await screen.findByText(/^Landed on \/new-project\/files with .*"name":"assets.zip"/)).toBeTruthy();
  });

  it("shows any other refusal of an archive instead of leaving the page, even one that mentions project.json", async () => {
    api.refuse = new ApiError(422, "Unprocessable", "The archive has no project.json; it is not a Parison archive");
    const user = userEvent.setup();
    show();
    await screen.findByRole("button", { name: "Import an archive" });
    await user.upload(document.querySelector<HTMLInputElement>('input[type="file"]') as HTMLInputElement, new File(["zip"], "assets.zip", { type: "application/zip" }));

    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(screen.queryByText(/Landed on/)).toBeNull();
  });

  it("says what an archive import changed, in the reader's words, before the project opens", async () => {
    api.notes = [
      { kind: "access-left-out", text: "The folder \"Review\" keeps its restriction, but …", path: "Review", entry: null, name: null, renamed: null, teams: ["Localization"], people: ["lina"] },
      { kind: "restriction-dropped", text: "The folder \"Secret\" was restricted …", path: "Secret", entry: null, name: null, renamed: null, teams: [], people: [] },
    ];
    const user = userEvent.setup();
    show();
    await screen.findByRole("button", { name: "Import an archive" });
    await user.upload(document.querySelector<HTMLInputElement>('input[type="file"]') as HTMLInputElement, new File(["zip"], "starfall.zip", { type: "application/zip" }));

    expect(await screen.findByText(/The folder “Review” stays restricted, but the team “Localization” and “lina” have no role in this project/)).toBeTruthy();
    expect(screen.getByText(/The folder “Secret” was restricted in the project it came from/)).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Open the project" }));
    expect(await screen.findByText("Landed on /projects/p7 with null")).toBeTruthy();
  });

  it("lists the places an archive breaks the path limits with, in the reader's words", async () => {
    api.refuse = new ApiError(422, "Beyond the path limits", "The archive has 1 place beyond the limits …", "urn:parison:problem:path-limit", {
      places: [{ path: "L1/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13", kind: "too-deep", value: 13, limit: 12 }],
      more: 3,
    });
    const user = userEvent.setup();
    show();
    await screen.findByRole("button", { name: "Import an archive" });
    await user.upload(document.querySelector<HTMLInputElement>('input[type="file"]') as HTMLInputElement, new File(["zip"], "deep.zip", { type: "application/zip" }));

    expect(await screen.findByText("L1/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13")).toBeTruthy();
    expect(screen.getByText("13 folders deep; at most 12")).toBeTruthy();
    expect(screen.getByText("and 3 more")).toBeTruthy();
    expect(screen.queryByText(/The archive has 1 place/)).toBeNull();
  });

  it("turns the chosen modules on, asks the languages for one that works in them, and hands every activity to the onboarding", async () => {
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    expect(screen.getByText("Step 1 of 4")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Continue" }));

    expect(await screen.findByRole("heading", { name: "What will Starfall hold?" })).toBeTruthy();
    expect(screen.getByText("Nothing chosen yet: the project starts empty, and areas can be turned on later.")).toBeTruthy();
    await user.click(screen.getByRole("checkbox", { name: /Maps/ }));
    // A module that works in languages adds the language step.
    expect(screen.getByText("Step 2 of 5")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Continue" }));

    expect(await screen.findByRole("heading", { name: "Which languages does Starfall ship in?" })).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Create project" }));

    // The address says the project was just created and how many steps that took, so a reload keeps both.
    expect(await screen.findByText("Landed on /projects/p9/welcome?created=3 with null")).toBeTruthy();
    expect(api.calls).toEqual(["create Starfall", "enable acme.tilemap in p9", "languages of p9: en [en] at 3"]);
  });

  it("chooses the module a chosen module needs, says so on its card, and turns that one on first", async () => {
    const engine = { ...moduleInfo("acme.engine", "Engine", []), requires: ["acme.tilemap"] } as ModuleInfo;
    api.modules = [engine, MAPS, CAST];
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await screen.findByRole("heading", { name: "What will Starfall hold?" });

    const engineCard = screen.getByRole("checkbox", { name: /Engine/ });
    expect(engineCard.closest("label")?.textContent).toContain("Needs Maps and brings it along.");
    await user.click(engineCard);
    expect((screen.getByRole("checkbox", { name: /^Maps/ }) as HTMLInputElement).checked).toBe(true);
    // Leaving out what a chosen module needs leaves that module out too, so nothing is refused at the end.
    await user.click(screen.getByRole("checkbox", { name: /^Maps/ }));
    expect((engineCard as HTMLInputElement).checked).toBe(false);
    await user.click(engineCard);
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Create project" }));

    expect(await screen.findByText(/^Landed on \/projects\/p9\/welcome/)).toBeTruthy();
    expect(api.calls.slice(0, 3)).toEqual(["create Starfall", "enable acme.tilemap in p9", "enable acme.engine in p9"]);
  });

  it("asks no languages when no chosen module works in them, and goes back without losing the choice", async () => {
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("checkbox", { name: /Characters/ }));
    expect(screen.getByText("Step 2 of 4")).toBeTruthy();

    await user.click(screen.getByRole("button", { name: "Back" }));
    expect((screen.getByLabelText("Project name") as HTMLInputElement).value).toBe("Starfall");
    await user.click(screen.getByRole("button", { name: "Continue" }));
    expect((screen.getByRole("checkbox", { name: /Characters/ }) as HTMLInputElement).checked).toBe(true);

    await user.click(screen.getByRole("button", { name: "Create project" }));
    expect(await screen.findByText("Landed on /projects/p9/welcome?created=2 with null")).toBeTruthy();
    expect(api.calls).toEqual(["create Starfall", "enable acme.npc in p9"]);
  });

  it("goes on with the project it created when trying again after a failure, instead of creating a second one", async () => {
    api.failEnable = true;
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("checkbox", { name: /Characters/ }));
    await user.click(screen.getByRole("button", { name: "Create project" }));
    expect(await screen.findByRole("alert")).toBeTruthy();

    api.failEnable = false;
    await user.click(screen.getByRole("button", { name: "Create project" }));
    expect(await screen.findByText(/Landed on \/projects\/p9\/welcome/)).toBeTruthy();
    expect(api.calls).toEqual(["create Starfall", "enable acme.npc in p9", "enable acme.npc in p9"]);
  });

  it("creates an empty project when nothing is chosen, without an onboarding to follow", async () => {
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Create project" }));

    expect(await screen.findByText("Landed on /projects/p9 with null")).toBeTruthy();
    expect(api.calls).toEqual(["create Starfall", "welcomed"]);
  });

  it("goes straight from the name to creating when no module is installed", async () => {
    api.modules = [];
    const user = userEvent.setup();
    show();
    await user.type(await screen.findByLabelText("Project name"), "Starfall");
    // A single step needs no count.
    expect(screen.queryByText(/^Step \d/)).toBeNull();
    await user.click(screen.getByRole("button", { name: "Create project" }));
    expect(await screen.findByText("Landed on /projects/p9 with null")).toBeTruthy();
  });

  it("welcomes the first administrator, whose Not now leads to the page without a project", async () => {
    const user = userEvent.setup();
    show({ first: true });
    expect(await screen.findByRole("heading", { name: "Set up your first project" })).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Not now" }));

    expect(await screen.findByText("Landed on /welcome with null")).toBeTruthy();
    await waitFor(() => expect(api.calls).toEqual(["welcomed"]));
  });
});
