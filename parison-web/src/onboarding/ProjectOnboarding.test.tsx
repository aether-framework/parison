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
 * Tests of the project onboarding as a person goes through it, with a fake map module that is not Translation: the
 * steps it composes, the keyboard path, "Later", and what it stores.
 *
 * @packageDocumentation
 */

import { contribute, definePreferences, preference, type ModuleUiDefinition } from "@parison/module-sdk";
import { HostProvider } from "@parison/module-sdk/host";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ProjectProfile } from "@/api/profile";
import type { DocumentSummary, ModuleInfo, Project } from "@/api/types";
import { clearResources } from "@/data/resource";
import { forgetAllTurnedOn, keepTurnedOn } from "@/lib/turnedOn";
import "@/i18n/i18n";
import { enteredWithoutAsking } from "@/onboarding/gate";
import { ProjectOnboardingScreen } from "@/onboarding/ProjectOnboarding";
import { createTestBridge } from "@/routes/project/places/testBridge";

const api = vi.hoisted(() => ({
  profile: null as unknown,
  patches: [] as string[],
  updates: [] as unknown[],
  definition: null as unknown,
  bridge: null as unknown,
  project: null as unknown,
  failUpdate: false,
}));

vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getProfile: () => Promise.resolve(api.profile),
  getOnboardingPrefill: () => Promise.resolve({ from: null, activities: [], language: null }),
  markWelcomed: () => Promise.resolve({ firstWelcomedAt: "2026-11-28T10:00:00Z" }),
  patchPreferences: (projectId: string | null, namespace: string, patch: object, module: string) => {
    api.patches.push(`${projectId ?? "person"} ${namespace} ${JSON.stringify(patch)} as ${module}`);
    return Promise.resolve(patch);
  },
  updateProfile: (_projectId: string, change: { activities?: readonly string[]; onboarding?: { asked?: readonly string[]; askedModules?: readonly string[] } }) => {
    if (api.failUpdate) {
      return Promise.reject(new Error("The server is gone"));
    }
    api.updates.push(change);
    // The stored profile says what was asked, as the server's does, so the onboarding knows it is done.
    return Promise.resolve({
      ...(api.profile as ProjectProfile),
      activities: change.activities ?? null,
      onboarding: { completedAt: "2026-11-28T10:00:00Z", asked: change.onboarding?.asked ?? [], askedModules: change.onboarding?.askedModules ?? [] },
    });
  },
}));
vi.mock("@/modules/runtime/sources", async (original) => ({ ...(await original<object>()), readDevSources: () => Promise.resolve(new Map()) }));
vi.mock("@/modules/bridge/host", () => ({ shellContributions: () => ({ slots: null }) }));
vi.mock("@/modules/runtime/runtime", () => ({
  moduleRuntime: () => ({ bridge: api.bridge, loader: { load: () => Promise.resolve({ definition: api.definition }) } }),
}));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: () => Promise.resolve(api.project),
  getModules: () => Promise.resolve([TILEMAP]),
  getDocuments: () => Promise.resolve([{ id: "m1", module: "acme.tilemap", type: "map", name: "Harbor", progress: [], work: [] }] as unknown as DocumentSummary[]),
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
  documents: [{ name: "map", formats: ["json"], queues: [] }],
  warnings: [],
  ui: { entry: "/modules/acme.tilemap/1.0.0-00000000/entry.js", styles: [], sdk: "0.1.0", development: false, documents: {} },
  sha256: null,
  installedAt: null,
  activities: [
    { id: "paint-maps", displayName: { text: "Paint maps", translations: {} }, areas: ["map"], perLanguage: false },
    { id: "letter-signs", displayName: { text: "Letter signs", translations: {} }, areas: ["map"], perLanguage: true },
  ],
} as unknown as ModuleInfo;

/** The fake module's preferences. */
const PREFERENCES = definePreferences("acme.tilemap", { myMaps: preference.documents({ scope: "project", label: "prefs.myMaps" }) });

/** The fake module's browser definition: one question with pin. */
const DEFINITION = {
  id: "acme.tilemap",
  messages: { catalogs: { en: { onboarding: { myMaps: "Which maps are yours?" }, prefs: { myMaps: "My maps" } } } },
  preferences: PREFERENCES,
  contributions: [
    contribute("shell/onboarding@1", "my-maps", {
      kind: "question",
      when: { activities: ["paint-maps"] },
      title: "onboarding.myMaps",
      preference: PREFERENCES.myMaps,
      input: { type: "documents", documentTypes: ["map"], pin: true },
    }),
  ],
} as unknown as ModuleUiDefinition;

/** The project. */
const PROJECT: Project = {
  id: "p1",
  name: "Sonnenbach",
  description: null,
  role: "EDITOR",
  organization: null,
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  updatedBy: null,
  version: 1,
  modules: ["acme.tilemap"],
};

/** A profile that has seen nothing. */
const FRESH: ProjectProfile = {
  activities: null,
  preferences: {},
  resume: null,
  onboarding: { completedAt: null, asked: [], askedModules: [] },
  suggestion: null,
  updatedAt: null,
};

/**
 * Renders the onboarding of the project, with the project's start page to land on.
 *
 * @param languages - the project's languages
 * @param entry - the address the person opens
 * @returns the router
 */
function show(languages: readonly string[] = ["en", "de", "ja"], entry: string | { readonly pathname: string; readonly state: unknown } = "/projects/p1/welcome"): ReturnType<typeof createMemoryRouter> {
  const test = createTestBridge({ languages, role: "EDITOR" });
  const bridge = test.bridge as unknown as Record<string, unknown>;
  const work = Object.freeze({ status: "ready", documents: Object.freeze([]) });
  bridge["projectWork"] = () => work;
  bridge["subscribeProjectWork"] = () => () => undefined;
  bridge["refreshProjectWork"] = () => undefined;
  bridge["rereadPreferences"] = () => undefined;
  api.bridge = bridge;
  const router = createMemoryRouter(
    [
      { path: "/projects/:projectId/welcome", element: <ProjectOnboardingScreen /> },
      { path: "/projects/:projectId", element: <p>Start page</p> },
      { path: "/projects/:projectId/documents/:documentId", element: <p>The linked map</p> },
    ],
    { initialEntries: [entry] },
  );
  render(
    <HostProvider bridge={test.bridge}>
      <RouterProvider router={router} />
    </HostProvider>,
  );
  return router;
}

beforeEach(() => {
  api.profile = FRESH;
  api.patches = [];
  api.updates = [];
  api.definition = DEFINITION;
  api.project = PROJECT;
  api.failUpdate = false;
});

afterEach(() => {
  cleanup();
  clearResources();
  forgetAllTurnedOn();
});

describe("the project onboarding", () => {
  it("tells on every step what the turn-on that opened it created, so nothing it did goes unsaid", async () => {
    const user = userEvent.setup();
    keepTurnedOn("p1", {
      module: "acme.tilemap",
      modules: [{ module: "acme.tilemap" }],
      documents: [
        { id: "m8", module: "acme.tilemap", type: "map", name: "Overworld", folder: null },
        { id: "m9", module: "acme.tilemap", type: "map", name: "Cellar", folder: null },
      ],
    });
    show(["en"], { pathname: "/projects/p1/welcome", state: { from: "/projects/p1/modules" } });
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    const told = screen.getByRole("status");
    expect(told.textContent).toContain("Maps is on.");
    expect(told.textContent).toContain("It created Overworld and Cellar. When you are done here, the Modules page links to them.");
    // The documents open only after the onboarding; the Modules page links them, so here they are only named.
    expect(within(told).queryByRole("link")).toBeNull();

    await user.click(screen.getByRole("checkbox", { name: "Paint maps" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await screen.findByRole("heading", { name: "Which maps are yours?" });
    expect(screen.getByRole("status").textContent).toContain("It created Overworld and Cellar.");
  });

  it("asks what the person does, their language, the module's question, shows the setup, and stores it all at Start", async () => {
    const user = userEvent.setup();
    show();
    const heading = await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await waitFor(() => expect(document.activeElement).toBe(heading));
    expect(screen.getByText("Step 1 of 2")).toBeTruthy();

    await user.click(screen.getByRole("checkbox", { name: "Paint maps" }));
    // Enter on a focused card chooses it, as Space does, and does not move on.
    screen.getByRole("checkbox", { name: "Letter signs" }).focus();
    await user.keyboard("{Enter}");
    expect((screen.getByRole("checkbox", { name: "Letter signs" }) as HTMLInputElement).checked).toBe(true);
    expect(screen.getByRole("heading", { name: "What do you do in Sonnenbach?" })).toBeTruthy();
    // Choosing a per-language activity and one with a question adds their steps to the count.
    expect(screen.getByText("Step 1 of 4")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Continue" }));

    expect(await screen.findByRole("heading", { name: "Which language do you work in?" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Continue" }).hasAttribute("disabled")).toBe(true);
    await user.click(screen.getByRole("radio", { name: /日本語/ }));
    await user.click(screen.getByRole("button", { name: "Continue" }));

    expect(await screen.findByRole("heading", { name: "Which maps are yours?" })).toBeTruthy();
    await user.click(await screen.findByRole("checkbox", { name: /Harbor/ }));
    await user.click(screen.getByRole("button", { name: "Continue" }));

    expect(await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" })).toBeTruthy();
    expect(screen.getByText("Harbor")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Start" }));

    expect(await screen.findByText("Start page")).toBeTruthy();
    expect(api.patches).toEqual(['p1 acme.tilemap {"myMaps":["m1"]} as acme.tilemap', 'p1 shell {"language":"ja","onboardingLater":null,"pins":["m1"]} as shell']);
    expect(api.updates).toEqual([
      {
        activities: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"],
        onboarding: { completed: true, asked: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"], askedModules: ["acme.tilemap"] },
      },
    ]);
  });

  it("ends on the document a shared link opened, once the answers are stored, and stays there", async () => {
    const user = userEvent.setup();
    const router = show(["en"], { pathname: "/projects/p1/welcome", state: { from: "/projects/p1/documents/m1" } });
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("checkbox", { name: "Paint maps" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Start" }));

    expect(await screen.findByText("The linked map")).toBeTruthy();
    // The stored profile no longer needs an onboarding; the page giving way must not take the person elsewhere.
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(router.state.location.pathname).toBe("/projects/p1/documents/m1");
    expect(screen.queryByText("Start page")).toBeNull();
  });

  it("preselects every activity right after the project was created, from the address, so a reload keeps it", async () => {
    show(["en", "de", "ja"], "/projects/p1/welcome?created=2");
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    expect((screen.getByRole("checkbox", { name: "Paint maps" }) as HTMLInputElement).checked).toBe(true);
    expect((screen.getByRole("checkbox", { name: "Letter signs" }) as HTMLInputElement).checked).toBe(true);
    // The count goes on after the steps of creating the project.
    expect(screen.getByText(/^Step 3 of \d+$/)).toBeTruthy();
    cleanup();
    clearResources();

    // The same address, opened again, says the same.
    show(["en", "de", "ja"], "/projects/p1/welcome?created=2");
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    expect((screen.getByRole("checkbox", { name: "Paint maps" }) as HTMLInputElement).checked).toBe(true);
    expect((screen.getByRole("checkbox", { name: "Letter signs" }) as HTMLInputElement).checked).toBe(true);
  });

  it("lets the person leave everything for later on the first step, keeping everything open", async () => {
    const user = userEvent.setup();
    show();
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("button", { name: "Later" }));
    expect(await screen.findByText("Start page")).toBeTruthy();
    expect(api.patches).toEqual(['p1 shell {"onboardingLater":["activities"]} as shell']);
    expect(api.updates).toEqual([{ onboarding: { completed: true, asked: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"], askedModules: [] } }]);
  });

  it("lets the person into the project when leaving for later cannot be stored, and does not ask again this session", async () => {
    const user = userEvent.setup();
    api.failUpdate = true;
    show();
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("button", { name: "Later" }));
    expect(await screen.findByText("Start page")).toBeTruthy();
    expect(enteredWithoutAsking("p1")).toBe(true);
  });

  it("keeps a failed Start on the page with its reason, and the gate lets the person in from then on", async () => {
    const user = userEvent.setup();
    api.failUpdate = true;
    show(["en"]);
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Start" }));
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(screen.queryByText("Start page")).toBeNull();
    expect(enteredWithoutAsking("p1")).toBe(true);
  });

  it("counts a module as asked only when the final choice still shows its step", async () => {
    const user = userEvent.setup();
    show(["en"]);
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("checkbox", { name: "Paint maps" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await screen.findByRole("heading", { name: "Which maps are yours?" });
    await user.click(screen.getByRole("button", { name: "Later" }));
    await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" });
    await user.click(screen.getByRole("button", { name: "Back" }));
    await user.click(screen.getByRole("button", { name: "Back" }));
    await user.click(await screen.findByRole("checkbox", { name: "Paint maps" }));
    await user.click(screen.getByRole("checkbox", { name: "Letter signs" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await user.click(await screen.findByRole("button", { name: "Start" }));

    expect(await screen.findByText("Start page")).toBeTruthy();
    expect(api.updates).toEqual([
      { activities: ["acme.tilemap:letter-signs"], onboarding: { completed: true, asked: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"], askedModules: [] } },
    ]);
    // What was left for later on a step the final choice no longer shows is not asked again either.
    expect(api.patches).toEqual(['p1 shell {"onboardingLater":null} as shell']);
  });

  it("asks a viewer only a reading language and keeps their activities unsaid", async () => {
    const user = userEvent.setup();
    api.project = { ...PROJECT, role: "VIEWER" };
    show(["en", "de"]);
    expect(await screen.findByRole("heading", { name: "Which language do you read Sonnenbach in?" })).toBeTruthy();
    await user.click(screen.getByRole("radio", { name: /Deutsch/ }));
    await user.click(screen.getByRole("button", { name: /Continue|Start/ }));

    expect(await screen.findByText("Start page")).toBeTruthy();
    expect(api.updates).toEqual([{ onboarding: { completed: true, asked: [], askedModules: [] } }]);
    expect(api.patches).toEqual(['p1 shell {"language":"de","onboardingLater":null} as shell']);
  });

  it("lets a person change a suggested language from the preview, the suggestion proposed", async () => {
    const user = userEvent.setup();
    api.profile = { ...FRESH, suggestion: { activities: ["acme.tilemap:letter-signs"], language: "de" } };
    show(["en", "de", "ja"]);
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("button", { name: "That's right" }));
    await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" });
    expect(screen.getByText("Step 2 of 2")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Change: Your language" }));

    expect(await screen.findByRole("heading", { name: "Which language do you work in?" })).toBeTruthy();
    // The language step joins the count; only its mark settles in, the marks already shown stay as they were.
    const count = screen.getByText("Step 2 of 3");
    const marks = [...(count.nextElementSibling?.children ?? [])];
    expect(marks.map((mark) => mark.className.includes("starting:scale-x-0"))).toEqual([false, false, true]);
    expect((screen.getByRole("radio", { name: /Deutsch/ }) as HTMLInputElement).checked).toBe(true);
    await user.click(screen.getByRole("radio", { name: /日本語/ }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" });
    await user.click(screen.getByRole("button", { name: "Start" }));
    await screen.findByText("Start page");
    expect(api.patches).toEqual(['p1 shell {"language":"ja","onboardingLater":null} as shell']);
  });

  it("goes back a step and keeps the choice", async () => {
    const user = userEvent.setup();
    show(["en"]);
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("checkbox", { name: "Paint maps" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await screen.findByRole("heading", { name: "Which maps are yours?" });
    await user.click(screen.getByRole("button", { name: "Back" }));
    expect(await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" })).toBeTruthy();
    expect((screen.getByRole("checkbox", { name: "Paint maps" }) as HTMLInputElement).checked).toBe(true);
  });

  it("sends a person with nothing to be asked on to the project", async () => {
    api.profile = { ...FRESH, onboarding: { completedAt: "2026-11-28T10:00:00Z", asked: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"], askedModules: [] } };
    show();
    expect(await screen.findByText("Start page")).toBeTruthy();
  });

  it("asks only the new activities after a module brought some", async () => {
    api.profile = { ...FRESH, activities: [], onboarding: { completedAt: "2026-11-28T10:00:00Z", asked: ["acme.tilemap:paint-maps"], askedModules: [] } };
    show();
    expect(await screen.findByRole("heading", { name: "New here: Maps" })).toBeTruthy();
    expect(screen.queryByRole("checkbox", { name: "Paint maps" })).toBeNull();
    expect(screen.getByRole("checkbox", { name: "Letter signs" })).toBeTruthy();
  });

  it("answers the language without asking when the project has one besides its source", async () => {
    const user = userEvent.setup();
    show(["en", "ja"]);
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("checkbox", { name: "Letter signs" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    expect(await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" })).toBeTruthy();
    expect(screen.getByText("日本語")).toBeTruthy();
  });

  it("lets a person who goes through it again change their language, proposing the one they have", async () => {
    const user = userEvent.setup();
    api.profile = {
      ...FRESH,
      activities: ["acme.tilemap:letter-signs"],
      preferences: { shell: { language: "de" } },
      onboarding: { completedAt: "2026-11-28T10:00:00Z", asked: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"], askedModules: [] },
    };
    show(["en", "de", "ja"], "/projects/p1/welcome?again");
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("button", { name: "That's right" }));
    await screen.findByRole("heading", { name: "Which language do you work in?" });
    expect((screen.getByRole("radio", { name: /Deutsch/ }) as HTMLInputElement).checked).toBe(true);
    // Nobody translates into the game's source, so it is not offered to a person who works.
    expect(screen.queryByRole("radio", { name: /English/ })).toBeNull();
    await user.click(screen.getByRole("radio", { name: /日本語/ }));
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" });
    await user.click(screen.getByRole("button", { name: "Start" }));
    await screen.findByText("Start page");
    expect(api.patches).toEqual(['p1 shell {"language":"ja","onboardingLater":null} as shell']);
  });

  it("stores the language the answers settle when a person goes through it again, replacing an old one", async () => {
    const user = userEvent.setup();
    api.profile = {
      ...FRESH,
      activities: ["acme.tilemap:letter-signs"],
      preferences: { shell: { language: "ja" } },
      onboarding: { completedAt: "2026-11-28T10:00:00Z", asked: ["acme.tilemap:paint-maps", "acme.tilemap:letter-signs"], askedModules: [] },
    };
    show(["en", "de"], "/projects/p1/welcome?again");
    await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" });
    await user.click(screen.getByRole("button", { name: "That's right" }));
    await screen.findByRole("heading", { name: "This is how Sonnenbach is set up for you" });
    await user.click(screen.getByRole("button", { name: "Start" }));
    await screen.findByText("Start page");
    expect(api.patches).toEqual(['p1 shell {"language":"de","onboardingLater":null} as shell']);
  });
});
