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
 * Tests of the places modules add through `shell/places@1`, with a fake map module that is not Translation: which
 * places a role sees, and the page that renders one inside the module's scope and boundary.
 *
 * @packageDocumentation
 */

import { contribute, usePlaceContext, type ModuleUiDefinition, type PlaceContribution, type ProjectRole } from "@parison/module-sdk";
import { createSlotRegistry, HostProvider, SHELL_SLOTS, SlotsProvider, type SlotRegistry } from "@parison/module-sdk/host";
import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ModuleInfo, Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { createTestBridge, type TestBridge } from "@/routes/project/places/testBridge";

const state = vi.hoisted(() => ({ registry: null as SlotRegistry | null, bridge: null as unknown }));

vi.mock("@/modules/bridge/host", () => ({ shellContributions: () => ({ slots: state.registry }) }));
vi.mock("@/modules/runtime/runtime", () => ({ moduleRuntime: () => ({ bridge: state.bridge }) }));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () =>
    Promise.resolve([
      { file: "maps.jar", state: "ACTIVE", id: "acme.tilemap", version: "1.0.0", displayName: "Maps", problems: [], icon: "map", documents: [], warnings: [], ui: null, sha256: null, installedAt: null },
    ] satisfies ModuleInfo[]),
}));

const { ModulePlaceScreen, useModulePlaces } = await import("@/routes/project/places/ModulePlace");
const { byModule, SettingsScreen } = await import("@/routes/project/places/Settings");

/** How often the cast place's component rendered, and whether it throws. */
const cast = { throws: false };

/**
 * The cast place of the fake module: shows what its context says.
 *
 * @returns the place
 */
function Cast(): ReactElement {
  const { project, permissions } = usePlaceContext();
  if (cast.throws) {
    throw new Error("broken cast");
  }
  return (
    <p>
      Cast of {project.name} as {permissions.role}
    </p>
  );
}

/**
 * Builds the fake map module's UI definition with a project place and an admin settings page.
 *
 * @returns the definition
 */
function tilemap(): ModuleUiDefinition {
  const places: PlaceContribution[] = [
    { title: "places.cast", purpose: "places.castPurpose", icon: "users", section: "project", load: () => Promise.resolve(Cast) },
    { title: "places.palettes", purpose: "places.palettesPurpose", section: "settings", minimumRole: "ADMIN", load: () => Promise.resolve(Cast) },
  ];
  return {
    id: "acme.tilemap",
    contributions: [contribute("shell/places@1", "cast", places[0] as PlaceContribution), contribute("shell/places@1", "palettes", places[1] as PlaceContribution)],
  } as unknown as ModuleUiDefinition;
}

let test: TestBridge;

beforeEach(() => {
  cast.throws = false;
  test = createTestBridge({
    strings: { "acme.tilemap": { "places.cast": "Cast", "places.castPurpose": "Who appears in the game.", "places.palettes": "Tile palettes", "places.palettesPurpose": "The tiles every map can use." } },
  });
  state.bridge = test.bridge;
  state.registry = createSlotRegistry({ shellSlots: SHELL_SLOTS });
});

afterEach(() => {
  cleanup();
  invalidate("/");
  vi.restoreAllMocks();
});

/**
 * Lists the places a role sees, as the explorer and the settings would.
 *
 * @param props - the project
 * @returns the list
 */
function PlaceList({ project }: { project: Project }): ReactElement {
  const places = useModulePlaces(project);
  return (
    <ul>
      {places.project.map((place) => (
        <li key={place.key} data-section="project">
          {place.label} {place.to}
        </li>
      ))}
      {places.settings.map((place) => (
        <li key={place.key} data-section="settings">
          {place.label} {place.to}
        </li>
      ))}
    </ul>
  );
}

/**
 * Renders the shell's slot registry and a route with the project passed down, as the editor does.
 *
 * @param role - the person's role
 * @param path - the address to open
 * @param element - what the route renders
 */
function show(role: ProjectRole, path: string, element: ReactElement): void {
  const project = { id: "p1", name: "Starely", role, modules: ["acme.tilemap"] } as unknown as Project;
  const router = createMemoryRouter(
    [{ element: <Outlet context={project} />, children: [
        { path: "/projects/:projectId/places/:module/:place", element },
        { path: "/projects/:projectId/settings", element },
        { path: "/list", element: <PlaceList project={project} /> },
      ] }],
    { initialEntries: [path] },
  );
  render(
    <HostProvider bridge={test.bridge}>
      <SlotsProvider registry={state.registry as SlotRegistry}>
        <RouterProvider router={router} />
      </SlotsProvider>
    </HostProvider>,
  );
}

/**
 * Makes the fake map module present in the project.
 */
function loadTilemap(): void {
  act(() => state.registry?.update("p1", [{ id: "acme.tilemap", version: "1.0.0", displayName: "Maps", state: "loaded", definition: tilemap() }]));
}

describe("module places", () => {
  it("lists a module's places for the roles that see them", () => {
    show("EDITOR", "/list", <></>);
    loadTilemap();

    const items = screen.getAllByRole("listitem");
    expect(items.map((item) => item.textContent)).toEqual(["Cast /projects/p1/places/acme.tilemap/cast"]);
    cleanup();

    show("ADMIN", "/list", <></>);
    loadTilemap();
    const admin = screen.getAllByRole("listitem");
    expect(admin.map((item) => [item.dataset["section"], item.textContent])).toEqual([
      ["project", "Cast /projects/p1/places/acme.tilemap/cast"],
      ["settings", "Tile palettes /projects/p1/places/acme.tilemap/palettes"],
    ]);
  });

  it("renders a place with its header inside the module's scope and the place's context", async () => {
    show("EDITOR", "/projects/p1/places/acme.tilemap/cast", <ModulePlaceScreen />);
    loadTilemap();

    expect(await screen.findByText("Cast of Starely as OWNER")).toBeTruthy();
    expect(screen.getByRole("heading", { level: 1, name: "Cast" })).toBeTruthy();
    expect(screen.getByText("Who appears in the game.")).toBeTruthy();
    expect(screen.getByText("Cast of Starely as OWNER").closest(".pm-acme--tilemap")).not.toBeNull();
  });

  it("contains a place that throws, reports it against its module and retries", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    cast.throws = true;
    show("EDITOR", "/projects/p1/places/acme.tilemap/cast", <ModulePlaceScreen />);
    loadTilemap();

    expect(await screen.findByText("Maps could not show this page")).toBeTruthy();
    expect(screen.getByRole("heading", { level: 1, name: "Cast" })).toBeTruthy();
    expect(state.registry?.snapshot().failures.map((failure) => failure.module)).toContain("acme.tilemap");

    cast.throws = false;
    await userEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(await screen.findByText("Cast of Starely as OWNER")).toBeTruthy();
    errors.mockRestore();
  });

  it("does not show a place below its role, and finds none for a module that is not present", () => {
    show("EDITOR", "/projects/p1/places/acme.tilemap/palettes", <ModulePlaceScreen />);
    loadTilemap();
    expect(screen.getByText("This page is not open to your role in this project.")).toBeTruthy();
    cleanup();

    show("OWNER", "/projects/p1/places/acme.npc/cast", <ModulePlaceScreen />);
    loadTilemap();
    expect(screen.getByText("This page does not exist in this project, or its module is turned off here.")).toBeTruthy();
  });

  it("gathers the settings pages on the project's settings page, one group per module, for the roles that see them", async () => {
    show("ADMIN", "/projects/p1/settings", <SettingsScreen />);
    loadTilemap();
    expect(screen.getByRole("heading", { level: 1, name: "Settings" })).toBeTruthy();
    expect(await screen.findByRole("heading", { name: "Maps" })).toBeTruthy();
    const link = screen.getByRole("link", { name: /Tile palettes/u });
    expect(link.getAttribute("href")).toBe("/projects/p1/places/acme.tilemap/palettes");
    expect(link.textContent).toContain("The tiles every map can use.");
    cleanup();

    show("EDITOR", "/projects/p1/settings", <SettingsScreen />);
    loadTilemap();
    expect(screen.getByText("No module in this project has settings.")).toBeTruthy();
    expect(screen.queryByRole("link")).toBeNull();
  });

  it("groups settings pages by module in the order the modules first appear", () => {
    const page = (module: string, place: string) => ({ key: `${module}:${place}`, module, place, label: place, purpose: null, section: "settings" as const, to: place, icon: Cast as never });
    const groups = byModule([page("acme.b", "one"), page("acme.a", "two"), page("acme.b", "three")]);
    expect(groups.map((group) => [group.module, group.pages.map((entry) => entry.place)])).toEqual([
      ["acme.b", ["one", "three"]],
      ["acme.a", ["two"]],
    ]);
  });

  it("waits while the project's modules are still loading", () => {
    show("OWNER", "/projects/p1/places/acme.tilemap/cast", <ModulePlaceScreen />);
    act(() => state.registry?.update("p1", [{ id: "acme.tilemap", version: "1.0.0", displayName: "Maps", state: "loading" }]));

    expect(screen.queryByText(/does not exist/u)).toBeNull();
    expect(screen.getByRole("status")).toBeTruthy();
  });
});
