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
 * Tests of "How I work here" with a fake map module that is not Translation: the page is drawn from the module's
 * declarations alone, writes as the shell, and offers the inviter's suggestion without applying it.
 *
 * @packageDocumentation
 */

import { definePreferences, preference, type ModuleUiDefinition } from "@parison/module-sdk";
import { HostProvider } from "@parison/module-sdk/host";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ProjectProfile } from "@/api/profile";
import type { DocumentSummary, ModuleInfo, Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { createTestBridge, type TestBridge } from "@/routes/project/places/testBridge";

const api = vi.hoisted(() => ({
  getProfile: vi.fn<(projectId: string) => Promise<ProjectProfile>>(),
  updateProfile: vi.fn<(projectId: string, change: { readonly activities?: readonly string[] }) => Promise<ProjectProfile>>(),
  definition: null as unknown,
  bridge: null as unknown,
}));

vi.mock("@/api/profile", async (original) => ({ ...(await original<object>()), getProfile: api.getProfile, updateProfile: api.updateProfile }));
vi.mock("@/modules/runtime/sources", async (original) => ({ ...(await original<object>()), readDevSources: () => Promise.resolve(new Map()) }));
vi.mock("@/modules/bridge/host", () => ({ shellContributions: () => ({ slots: null }) }));
vi.mock("@/modules/runtime/runtime", () => ({
  moduleRuntime: () => ({ bridge: api.bridge, loader: { load: () => Promise.resolve({ definition: api.definition }) } }),
}));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve([TILEMAP]),
  getDocuments: () =>
    Promise.resolve([
      { id: "m1", module: "acme.tilemap", type: "map", name: "Harbor" },
      { id: "m2", module: "acme.tilemap", type: "map", name: "Caves" },
      { id: "q1", module: "acme.quests", type: "quest", name: "Lost cat" },
    ] as unknown as DocumentSummary[]),
}));

/** The fake map module as the server lists it, with two activities. */
const TILEMAP: ModuleInfo = {
  file: "maps.jar",
  state: "ACTIVE",
  id: "acme.tilemap",
  version: "1.0.0",
  displayName: "Maps",
  problems: [],
  icon: "map",
  documents: [],
  warnings: [],
  ui: { entry: "/modules/acme.tilemap/1.0.0-00000000/entry.js", styles: [], sdk: "0.1.0", development: false, documents: {} },
  sha256: null,
  installedAt: null,
  activities: [
    { id: "paint-maps", displayName: { text: "Paint maps", translations: {} }, description: { text: "Lay out levels tile by tile.", translations: {} }, areas: ["map"], perLanguage: false },
    { id: "place-objects", displayName: { text: "Place objects", translations: {} }, areas: ["map"], perLanguage: false },
  ],
} as unknown as ModuleInfo;

/** The fake map module's preferences: every control, one without a label and one the module keeps to itself. */
const PREFERENCES = definePreferences("acme.tilemap", {
  myMaps: preference.documents({ scope: "project", label: "prefs.myMaps", description: "prefs.myMapsHint" }),
  grid: preference.boolean({ scope: "person", label: "prefs.grid" }),
  style: preference.choice(["pixel", "painted"], { scope: "person", label: "prefs.style", labels: { pixel: "prefs.pixel", painted: "prefs.painted" } }),
  signs: preference.language({ scope: "project", label: "prefs.signs" }),
  zoom: preference.json((raw) => (typeof raw === "number" ? raw : undefined), { scope: "person", default: 1, label: "prefs.zoom" }),
  quiet: preference.boolean({ scope: "person" }),
});

/** The fake module's strings. */
const STRINGS = {
  "prefs.myMaps": "My maps",
  "prefs.myMapsHint": "They open first.",
  "prefs.grid": "Show the grid",
  "prefs.style": "Tile style",
  "prefs.pixel": "Pixel art",
  "prefs.painted": "Painted",
  "prefs.signs": "Language of signs",
  "prefs.zoom": "Zoom",
};

/**
 * Builds a profile.
 *
 * @param activities - the chosen activities, or `null`
 * @param suggestion - what the inviter suggested
 * @returns the profile
 */
function profile(activities: readonly string[] | null, suggestion: ProjectProfile["suggestion"] = null): ProjectProfile {
  return { activities, preferences: {}, resume: null, onboarding: { completedAt: null, asked: [], askedModules: [] }, suggestion, updatedAt: null };
}

let test: TestBridge;

beforeEach(() => {
  test = createTestBridge({ strings: { "acme.tilemap": STRINGS }, languages: ["en", "ja"] });
  api.bridge = test.bridge;
  api.definition = { id: "acme.tilemap", preferences: PREFERENCES } as unknown as ModuleUiDefinition;
  api.getProfile.mockResolvedValue(profile(null, { activities: ["acme.tilemap:paint-maps"], language: "ja" }));
  api.updateProfile.mockImplementation((_projectId, change) => Promise.resolve(profile(change.activities ?? null)));
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  invalidate("/");
});

/**
 * Renders the page inside a router that passes the project down, as the editor does.
 */
async function show(): Promise<void> {
  const { HowIWorkScreen } = await import("@/routes/project/places/HowIWork");
  const project = { id: "p1", name: "Starely", role: "EDITOR", modules: ["acme.tilemap"] } as unknown as Project;
  const router = createMemoryRouter([{ element: <Outlet context={project} />, children: [{ path: "/", element: <HowIWorkScreen /> }] }]);
  render(
    <HostProvider bridge={test.bridge}>
      <RouterProvider router={router} />
    </HostProvider>,
  );
  await screen.findByText("Paint maps");
  await screen.findByText("Show the grid");
}

describe("How I work here", () => {
  it("renders every labeled preference of a module from its declarations alone", async () => {
    await show();

    const maps = screen.getByRole("region", { name: "Maps" });
    expect(within(maps).getByRole("group", { name: "My maps" })).toBeTruthy();
    expect(within(maps).getByText("They open first.")).toBeTruthy();
    expect(await within(maps).findByLabelText("Harbor")).toBeTruthy();
    expect(within(maps).getByLabelText("Caves")).toBeTruthy();
    expect(within(maps).queryByLabelText("Lost cat")).toBeNull();
    expect(within(maps).getByLabelText(/Show the grid/u)).toBeTruthy();
    expect(within(maps).getByLabelText(/Tile style/u)).toBeTruthy();
    expect(within(maps).getByLabelText("Language of signs")).toBeTruthy();
    expect(within(maps).queryByText("Zoom")).toBeNull();
    expect(within(maps).queryByText("quiet")).toBeNull();
    expect(within(maps).getAllByText("In all your projects")).toHaveLength(2);
  });

  it("writes preferences as the shell, into the module's namespace and scope", async () => {
    await show();

    await userEvent.click(screen.getByLabelText(/Show the grid/u));
    await userEvent.click(await screen.findByLabelText("Caves"));

    expect(test.writes).toEqual([
      { projectId: null, namespace: "acme.tilemap", key: "grid", value: true, module: null },
      { projectId: "p1", namespace: "acme.tilemap", key: "myMaps", value: ["m2"], module: null },
    ]);
    expect((screen.getByLabelText("Caves") as HTMLButtonElement).getAttribute("aria-checked")).toBe("true");
  });

  it("saves the person's activities and offers the suggestion only while nothing is chosen", async () => {
    await show();

    expect(screen.getByText("You haven’t chosen yet, so everything is open to you.")).toBeTruthy();
    expect(screen.getByText("Suggested when you were added: Paint maps.")).toBeTruthy();
    expect(screen.getByText("Suggested when you were added: Japanese.")).toBeTruthy();
    expect(api.updateProfile).not.toHaveBeenCalled();
    expect(test.focus.get("p1")).toBeUndefined();

    await userEvent.click(screen.getByLabelText("Place objects"));

    await waitFor(() => expect(api.updateProfile).toHaveBeenCalledWith("p1", { activities: ["acme.tilemap:place-objects"] }));
    await waitFor(() => expect(screen.queryByText("Suggested when you were added: Paint maps.")).toBeNull());
    expect((screen.getByLabelText("Place objects") as HTMLButtonElement).getAttribute("aria-checked")).toBe("true");
  });

  it("takes the suggested language only when asked", async () => {
    await show();

    const language = screen.getByRole("region", { name: "My language" });
    await userEvent.click(within(language).getByRole("button", { name: "Take the suggestion" }));

    expect(test.focus.get("p1")).toBe("ja");
    await waitFor(() => expect(screen.queryByText("Suggested when you were added: Japanese.")).toBeNull());
  });

  it("reads a module's words from its own catalogs, by language, base language and English", async () => {
    const { catalogText } = await import("@/routes/project/places/HowIWork");
    const definition = {
      id: "acme.tilemap",
      messages: { catalogs: { en: { prefs: { grid: "Show the grid", only: "English only" } }, de: { prefs: { grid: "Raster zeigen" } } } },
    } as unknown as ModuleUiDefinition;

    expect(catalogText(definition, "prefs.grid", "de-AT")).toBe("Raster zeigen");
    expect(catalogText(definition, "prefs.only", "de")).toBe("English only");
    expect(catalogText(definition, "prefs", "en")).toBeNull();
    expect(catalogText(definition, "prefs.missing", "en")).toBeNull();
    expect(catalogText(definition, undefined, "en")).toBeNull();
  });
});
