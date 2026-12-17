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
 * Tests of the start page with two module sketches that are not Translation: a map module and a voice module that
 * records lines per language. The page continues where a view left off in the module's words, lists the person's
 * queues by module, opens each document on its work, says when nothing is open, and tells who else changed what.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import i18next from "i18next";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ModuleInfo, Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";

const state = vi.hoisted(() => ({
  focus: null as string | null,
  activities: null as string[] | null,
  documents: [] as unknown[],
  resume: null as unknown,
  sessionResume: null as unknown,
  opened: [] as [string, unknown][],
  changesFail: false,
  tree: [] as unknown[],
  revealed: [] as string[],
  modules: null as unknown[] | null,
  members: [{ username: "erik" }, { username: "lina" }] as unknown[],
}));

/** The map module sketch: queues without languages, two activities. */
const TILEMAP = {
  file: "tilemap.jar",
  state: "ACTIVE",
  id: "acme.tilemap",
  version: "1.0.0",
  displayName: "Maps",
  displayNames: { de: "Karten" },
  problems: [],
  icon: "map",
  documents: [
    {
      name: "map",
      dataVersion: 1,
      formats: [],
      queues: [
        { id: "empty-regions", name: { text: "Empty regions", translations: {} }, state: "MISSING", activities: ["paint-maps"] },
        { id: "unplaced-spawns", name: { text: "Unplaced spawn points", translations: {} }, state: "PROBLEM", activities: ["place-objects"] },
      ],
    },
  ],
  warnings: [],
  activities: [
    { id: "paint-maps", displayName: { text: "Paint maps", translations: {} }, areas: ["map"], perLanguage: false },
    { id: "place-objects", displayName: { text: "Place objects", translations: {} }, areas: ["map"], perLanguage: false },
  ],
  ui: null,
  installedAt: null,
} as unknown as ModuleInfo;

/** The voice module sketch: lines to record, per language. */
const VOICE = {
  ...TILEMAP,
  file: "voice.jar",
  id: "acme.voice",
  displayName: "Voice",
  displayNames: {},
  icon: "mic",
  documents: [
    {
      name: "script",
      dataVersion: 1,
      formats: [],
      queues: [{ id: "to-record", name: { text: "Lines to record", translations: {} }, state: "MISSING", activities: ["record"] }],
    },
  ],
  activities: [{ id: "record", displayName: { text: "Record lines", translations: {} }, areas: ["script"], perLanguage: true }],
} as unknown as ModuleInfo;

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve(state.modules ?? [TILEMAP, VOICE]),
  getRecentDocuments: () => Promise.resolve([]),
  getMembers: () => Promise.resolve(state.members),
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getProfile: () =>
    Promise.resolve({
      activities: state.activities,
      preferences: {},
      resume: state.resume,
      onboarding: { completedAt: null, asked: [], askedModules: [] },
      suggestion: null,
      updatedAt: null,
    }),
}));
vi.mock("@/api/visits", async (original) => ({
  ...(await original<object>()),
  recordVisit: () => Promise.resolve({ previousVisitAt: "2026-11-26T10:00:00Z", startedAt: "2026-11-27T10:00:00Z" }),
  getChangesSince: () =>
    state.changesFail ? Promise.reject(new Error("offline")) : Promise.resolve({
      since: "2026-11-26T10:00:00Z",
      entries: [
        { documentId: "cave", user: { username: "mara", displayName: "Mara Lindqvist", colorIndex: 1 }, changes: 4, latestAt: "2026-11-27T09:00:00Z" },
        { documentId: "deleted", user: { username: "mara", displayName: "Mara Lindqvist", colorIndex: 1 }, changes: 1, latestAt: "2026-11-27T08:00:00Z" },
      ],
      tree: state.tree,
    }),
}));
vi.mock("@/editor/reveal", () => ({ requestReveal: (projectId: string, folderId: string) => state.revealed.push(`${projectId}/${folderId}`) }));
vi.mock("@/modules/runtime/runtime", () => ({
  moduleRuntime: () => ({
    bridge: {
      openDocument: (id: string, intent: unknown) => state.opened.push([id, intent]),
      translate: (module: string, key: string, values: Record<string, unknown> | undefined) =>
        module === "acme.voice" && key === "resume.line" ? `Line ${String(values?.["line"])} of ${String(values?.["total"])} to record` : key,
      refreshProjectWork: () => undefined,
      refreshProjectLanguages: () => undefined,
      latestResume: () => state.sessionResume,
    },
  }),
}));
vi.mock("@/modules/bridge/host", () => ({ useDirtyDocuments: () => new Set() }));
vi.mock("@/routes/project/places/ModulePlace", () => ({ moduleText: () => null, useModulePlaces: () => ({ project: [], settings: [] }) }));
vi.mock("@parison/module-sdk", async (original) => ({
  ...(await original<object>()),
  useWorkingLanguage: () => [state.focus, () => undefined],
  useProjectWork: () => ({ status: "ready", documents: state.documents, refresh: () => undefined }),
}));

const { StartView } = await import("@/editor/start/StartView");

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
  modules: ["acme.tilemap", "acme.voice"],
};

/**
 * Builds a document summary.
 *
 * @param fields - the fields that differ
 * @returns the summary
 */
function summary(fields: Record<string, unknown> & { id: string; module: string; type: string }): unknown {
  return {
    name: fields.id.charAt(0).toUpperCase() + fields.id.slice(1),
    version: 1,
    dataVersion: 1,
    updatedAt: "2026-11-27T09:00:00Z",
    updatedBy: null,
    progress: [],
    work: [],
    ...fields,
  };
}

const DOCUMENTS = [
  summary({ id: "cave", module: "acme.tilemap", type: "map", work: [{ queue: "empty-regions", count: 3 }, { queue: "unplaced-spawns", count: 1 }] }),
  summary({ id: "grove", module: "acme.tilemap", type: "map", work: [{ queue: "empty-regions", count: 9 }] }),
  summary({
    id: "harbor",
    module: "acme.voice",
    type: "script",
    progress: [{ kind: "LANGUAGE", id: "ja", done: 4, total: 10, breakdown: { DONE: 4, MISSING: 6 } }],
    work: [{ queue: "to-record", scope: { kind: "LANGUAGE", id: "ja" }, count: 6 }, { queue: "to-record", scope: { kind: "LANGUAGE", id: "fr" }, count: 2 }],
  }),
];

beforeEach(async () => {
  state.focus = null;
  state.activities = null;
  state.documents = DOCUMENTS;
  state.resume = null;
  state.sessionResume = null;
  state.opened = [];
  state.changesFail = false;
  state.tree = [];
  state.revealed = [];
  state.modules = null;
  state.members = [{ username: "erik" }, { username: "lina" }];
  for (const key of ["/api/v1/me/recent-documents", "/api/v1/modules", "/api/v1/projects/p1/me/profile", "/api/v1/projects/p1/changes", "/api/v1/projects/p1/members"]) {
    invalidate(key);
  }
  await i18next.changeLanguage("en");
});

afterEach(cleanup);

describe("StartView", () => {
  it("continues where a view left off, in the module's words, with the page's one filled button", async () => {
    state.resume = { module: "acme.voice", document: "harbor", label: { key: "resume.line", values: { line: 37, total: 155 } }, intent: { queue: "to-record", line: "l37" }, at: null };
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const section = (await screen.findByRole("heading", { name: "Where you left off" })).closest("section") as HTMLElement;
    expect(await within(section).findByText("Line 37 of 155 to record")).toBeTruthy();
    expect(within(section).getByText("Harbor")).toBeTruthy();
    await userEvent.click(within(section).getByRole("button", { name: "Continue in Harbor" }));
    expect(state.opened).toEqual([["harbor", { queue: "to-record", line: "l37" }]]);
    expect(document.querySelectorAll("button.bg-primary")).toHaveLength(1);
  });

  it("continues at the point a view reported in this session before the server's profile has it", async () => {
    state.resume = { module: "acme.voice", document: "harbor", label: { key: "resume.line", values: { line: 37, total: 155 } }, intent: { line: "l37" }, at: null };
    state.sessionResume = { module: "acme.voice", document: "harbor", label: { key: "resume.line", values: { line: 41, total: 155 } }, intent: { line: "l41" } };
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const section = (await screen.findByRole("heading", { name: "Where you left off" })).closest("section") as HTMLElement;
    expect(await within(section).findByText("Line 41 of 155 to record")).toBeTruthy();
    await userEvent.click(within(section).getByRole("button", { name: "Continue in Harbor" }));
    expect(state.opened).toEqual([["harbor", { line: "l41" }]]);
  });

  it("asks a person who has not said what they do, as the page's one filled action when there is nowhere to continue", async () => {
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const section = (await screen.findByRole("heading", { name: "What do you do in Sonnenbach?" })).closest("section") as HTMLElement;
    const link = within(section).getByRole("link", { name: "Choose what I do" });
    expect(link.getAttribute("href")).toBe("/projects/p1/welcome?again");
    expect(link.className).toContain("bg-primary");
    expect(document.querySelectorAll(".bg-primary")).toHaveLength(1);
  });

  it("offers the first document of a project that holds none, without calling anything done", async () => {
    state.activities = ["acme.tilemap:paint-maps"];
    state.documents = [];
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByText("Sonnenbach holds no documents yet.")).toBeTruthy();
    const create = screen.getByRole("button", { name: "Create the first document" });
    expect(create.className).toContain("bg-primary");
    expect(document.querySelectorAll(".bg-primary")).toHaveLength(1);
    expect(screen.queryByText("Nothing open for you.")).toBeNull();
  });

  it("asks whoever leads a project without areas what it holds", async () => {
    state.documents = [];
    render(<StartView project={{ ...project, modules: [] }} />, { wrapper: MemoryRouter });
    expect(await screen.findByText("Sonnenbach holds no documents yet.")).toBeTruthy();
    const choose = screen.getByRole("link", { name: "Choose what Sonnenbach holds" });
    expect(choose.getAttribute("href")).toBe("/projects/p1/modules");
    expect(screen.queryByRole("button", { name: "Create the first document" })).toBeNull();
  });

  it("points whoever leads a project they are alone in to inviting the team, and only them", async () => {
    state.activities = ["acme.tilemap:paint-maps"];
    state.members = [{ username: "erik" }];
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const invite = await screen.findByRole("link", { name: "Invite your team" });
    expect(invite.getAttribute("href")).toBe("/projects/p1/members");
    expect(invite.className).not.toContain("bg-primary");
    cleanup();
    invalidate("/api/v1/projects/p1/members");

    render(<StartView project={{ ...project, role: "EDITOR" }} />, { wrapper: MemoryRouter });
    await screen.findByRole("heading", { name: "Sonnenbach" });
    expect(screen.queryByRole("link", { name: "Invite your team" })).toBeNull();
    cleanup();

    state.members = [{ username: "erik" }, { username: "lina" }];
    invalidate("/api/v1/projects/p1/members");
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    await screen.findByRole("heading", { name: "Sonnenbach" });
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(screen.queryByRole("link", { name: "Invite your team" })).toBeNull();
  });

  it("does not ask once the person chose what they do", async () => {
    state.activities = ["acme.tilemap:paint-maps"];
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByRole("heading", { name: "Your work" })).toBeTruthy();
    expect(screen.queryByRole("heading", { name: "What do you do in Sonnenbach?" })).toBeNull();
  });

  it("lists the person's work by module and queue, and opens each document on its work", async () => {
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByRole("heading", { name: "Open work" })).toBeTruthy();
    const maps = await screen.findByRole("group", { name: "Maps" });
    const totals = within(maps).getAllByRole("listitem").slice(0, 2).map((item) => item.textContent);
    expect(totals).toEqual(["12Empty regions", "1Unplaced spawn points"]);
    const rows = within(maps).getAllByRole("button", { name: /^Open (Grove|Cave)$/ });
    expect(rows.map((row) => row.getAttribute("aria-label"))).toEqual(["Open Grove", "Open Cave"]);
    expect(document.getElementById(rows[1]?.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Empty regions3Unplaced spawn points1");
    await userEvent.click(within(maps).getByRole("button", { name: "Open Cave" }));
    expect(state.opened).toEqual([["cave", { queue: "empty-regions" }]]);
    const voice = screen.getByRole("group", { name: "Voice" });
    expect(within(voice).getAllByRole("listitem")[0]?.textContent).toBe("8Lines to record");
    expect(screen.queryByText(/acme\./)).toBeNull();
  });

  it("counts the language focus and names it in the heading", async () => {
    state.focus = "ja";
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const mine = (await screen.findByRole("heading", { name: "Your work in Japanese" })).closest("section") as HTMLElement;
    const voice = await within(mine).findByRole("group", { name: "Voice" });
    expect(within(voice).getAllByRole("listitem")[0]?.textContent).toBe("6Lines to record");
  });

  it("puts the queues of activities the person did not choose under other work, closed", async () => {
    state.activities = ["acme.tilemap:place-objects"];
    render(<StartView project={{ ...project, role: "EDITOR" }} />, { wrapper: MemoryRouter });
    expect(await screen.findByRole("heading", { name: "Your work" })).toBeTruthy();
    const maps = await screen.findByRole("group", { name: "Maps" });
    expect(within(maps).queryByText("Empty regions")).toBeNull();
    const other = screen.getByRole("button", { name: "Other work" });
    expect(other.getAttribute("aria-expanded")).toBe("false");
    await userEvent.click(other);
    expect(screen.getAllByText("Empty regions").length).toBeGreaterThan(0);
    expect(screen.queryByRole("heading", { name: "Team" })).toBeNull();
  });

  it("shows an owner their own work first and the team's open work, in every language, under Team", async () => {
    state.activities = ["acme.tilemap:place-objects"];
    state.focus = "ja";
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const mine = (await screen.findByRole("heading", { name: "Your work in Japanese" })).closest("section") as HTMLElement;
    expect(within(mine).queryByText("Empty regions")).toBeNull();
    expect(screen.queryByRole("button", { name: "Other work" })).toBeNull();
    const team = (await screen.findByRole("heading", { name: "Team" })).closest("section") as HTMLElement;
    expect(mine.compareDocumentPosition(team) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const maps = within(team).getByRole("group", { name: "Maps" });
    expect(within(maps).getAllByRole("listitem").slice(0, 2).map((item) => item.textContent)).toEqual(["12Empty regions", "1Unplaced spawn points"]);
    const voice = within(team).getByRole("group", { name: "Voice" });
    expect(within(voice).getAllByRole("listitem")[0]?.textContent).toBe("8Lines to record");
    await userEvent.click(within(maps).getByRole("button", { name: "Open Grove" }));
    expect(state.opened).toEqual([["grove", { queue: "empty-regions" }]]);
  });

  it("leaves out a Team section that would repeat the owner's own list", async () => {
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByRole("heading", { name: "Open work" })).toBeTruthy();
    expect(screen.queryByRole("heading", { name: "Team" })).toBeNull();
  });

  it("shows a queue exclusive to an activity only to a person who chose it, nowhere for everybody else", async () => {
    state.documents = [summary({ id: "cave", module: "acme.tilemap", type: "map", work: [{ queue: "unnamed", count: 5 }, { queue: "empty-regions", count: 2 }] })];
    const exclusive = (info: ModuleInfo): ModuleInfo => ({
      ...info,
      documents: info.documents.map((type) => ({
        ...type,
        queues: [...(type.queues ?? []), { id: "unnamed", name: { text: "Regions to name", translations: {} }, state: "MISSING", activities: ["place-objects"], exclusive: true }],
      })),
    });
    state.modules = [exclusive(TILEMAP), VOICE];
    state.activities = ["acme.tilemap:paint-maps"];
    const { unmount } = render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findAllByText("Empty regions")).not.toHaveLength(0);
    expect(screen.queryByText("Regions to name")).toBeNull();
    unmount();
    invalidate("/api/v1/projects/p1/me/profile");
    state.activities = ["acme.tilemap:place-objects"];
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findAllByText("Regions to name")).not.toHaveLength(0);
  });

  it("shows a viewer how far each document is, with no open work and nowhere to continue", async () => {
    state.resume = { module: "acme.voice", document: "harbor", label: { key: "resume.line", values: { line: 37, total: 155 } }, intent: {}, at: null };
    state.documents = [
      ...DOCUMENTS,
      summary({ id: "dock", module: "acme.voice", type: "script", progress: [{ kind: "LANGUAGE", id: "ja", done: 5, total: 5 }, { kind: "LANGUAGE", id: "fr", done: 5, total: 5 }] }),
    ];
    render(<StartView project={{ ...project, role: "VIEWER" }} />, { wrapper: MemoryRouter });
    const section = (await screen.findByRole("heading", { name: "Where the project stands" })).closest("section") as HTMLElement;
    const voice = within(section).getByRole("group", { name: "Voice" });
    expect(within(voice).getByText("1 of 2 complete")).toBeTruthy();
    const rows = within(voice).getAllByRole("button");
    expect(rows.map((row) => row.getAttribute("aria-label"))).toEqual(["Open Harbor", "Open Dock"]);
    expect(document.getElementById(rows[0]?.getAttribute("aria-describedby") ?? "")?.textContent).toBe("40% done");
    expect(document.getElementById(rows[1]?.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Complete");
    await userEvent.click(rows[0] as HTMLElement);
    expect(state.opened).toEqual([["harbor", null]]);
    expect(screen.queryByRole("heading", { name: "Where you left off" })).toBeNull();
    expect(screen.queryByRole("heading", { name: /work/i })).toBeNull();
    expect(screen.queryByRole("heading", { name: "What do you do in Sonnenbach?" })).toBeNull();
    expect(document.querySelectorAll(".bg-primary")).toHaveLength(0);
    // Maps report no progress, so they have nothing to show here.
    expect(within(section).queryByRole("group", { name: "Maps" })).toBeNull();
  });

  it("says in one line when nothing is open", async () => {
    state.focus = "de";
    state.documents = [summary({ id: "harbor", module: "acme.voice", type: "script", progress: [{ kind: "LANGUAGE", id: "de", done: 3, total: 3 }] })];
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByText("Nothing open in German.")).toBeTruthy();
  });

  it("tells who else changed which document since the last visit, and opens it on their changes since then", async () => {
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const row = await screen.findByRole("button", { name: /Mara Lindqvist changed Cave/ });
    expect(screen.getAllByRole("button", { name: /Mara Lindqvist changed/ })).toHaveLength(1);
    await userEvent.click(row);
    expect(state.opened).toEqual([["cave", { historyBy: "mara", historySince: "2026-11-26T10:00:00Z" }]]);
    await waitFor(() => expect(screen.getByRole("heading", { name: /^Since your last visit \(.+\)$/ })).toBeTruthy());
  });

  it("tells what others changed in the tree, never naming a place the reader does not see", async () => {
    const anna = { username: "anna", displayName: "Anna Berg" };
    const base = { project: { id: "p1", name: "Sonnenbach" }, user: anna };
    const moved = (id: string, at: string): Record<string, unknown> => ({
      ...base,
      id: `m-${id}-${at}`,
      kind: "MOVED",
      at,
      document: { id, name: id.charAt(0).toUpperCase() + id.slice(1), deleted: false },
      module: "acme.tilemap",
      type: "map",
      from: { folder: null, location: "", hidden: false },
      to: { folder: "f-ch", location: "Chapters", hidden: false },
    });
    state.tree = [
      moved("cave", "2026-11-27T09:30:00Z"),
      moved("grove", "2026-11-27T09:29:00Z"),
      { ...base, id: "c1", kind: "FOLDER_CREATED", at: "2026-11-27T09:20:00Z", document: null, module: null, type: null, folder: { id: "f-ch", name: "Chapters", deleted: false } },
      { ...base, id: "c2", kind: "FOLDER_DELETED", at: "2026-11-27T09:10:00Z", document: null, module: null, type: null, folder: { id: "f-old", name: "Old", deleted: true } },
      { ...moved("harbor", "2026-11-27T09:05:00Z"), to: { folder: null, location: "", hidden: true } },
    ];
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    const many = await screen.findByRole("button", { name: /Anna Berg moved 2 documents to Chapters/ });
    await userEvent.click(many);
    expect(state.revealed).toEqual(["p1/f-ch"]);
    await userEvent.click(screen.getByRole("button", { name: /Anna Berg created the folder “Chapters”/ }));
    expect(state.revealed).toEqual(["p1/f-ch", "p1/f-ch"]);
    expect(screen.getByText("Anna Berg deleted the folder “Old”").closest("button")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: /^Anna Berg moved “Harbor”/ }));
    expect(state.opened).toEqual([["harbor", null]]);
  });

  it("says when the changes of others could not be read, and reads them again on retry", async () => {
    state.changesFail = true;
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByText("What others changed could not be read.")).toBeTruthy();
    state.changesFail = false;
    await userEvent.click(screen.getByRole("button", { name: /try again|retry/i }));
    expect(await screen.findByRole("button", { name: /Mara Lindqvist changed Cave/ })).toBeTruthy();
  });

  it("speaks German and Japanese", async () => {
    await i18next.changeLanguage("de");
    const { unmount } = render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByRole("group", { name: "Karten" })).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Offene Arbeit" })).toBeTruthy();
    unmount();
    await i18next.changeLanguage("ja");
    render(<StartView project={project} />, { wrapper: MemoryRouter });
    expect(await screen.findByRole("heading", { name: "未完了の作業" })).toBeTruthy();
    expect(await screen.findByRole("button", { name: /^Mara LindqvistさんがCaveを変更しました/ })).toBeTruthy();
  });
});
