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
 * Tests of the explorer's tree with a map module sketch and a cast module sketch, neither of them Translation: the
 * team's folders with documents of both modules mixed inside, the lenses, markers that count only the person's work,
 * creating, renaming, moving by keyboard, by dialog and by dragging, deleting a folder with undo, access per folder,
 * pins, the WAI-ARIA tree pattern, selecting several rows and acting on all of them, the hint on a folder's lock, and
 * uploading files by dropping them or through the folder's menu.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { toastStore } from "@parison/ui/shell";
import { Users } from "lucide-react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import { DOCUMENT_IN_USE } from "@/api/entries";
import { FILE_IN_USE } from "@/api/files";
import type { Folder, FolderTree } from "@/api/folders";
import type { DocumentSummary, ModuleInfo, Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import i18n from "@/i18n/i18n";
import { patience } from "@parison/module-sdk/testing";

const state = vi.hoisted(() => ({
  focus: null as string | null,
  activities: null as string[] | null,
  documents: [] as unknown[],
  folders: [] as unknown[],
  files: [] as unknown[],
  confirm: true,
  preferences: {} as Record<string, unknown>,
  listeners: new Set<() => void>(),
  inbox: { status: "ready", suggestions: [] as { readonly status: string }[] },
  problems: [] as { readonly documentId: string; readonly documentName: string; readonly severity: string }[],
}));

const api = vi.hoisted(() => ({
  changeDocument: vi.fn(),
  changeFolder: vi.fn(),
  createFolder: vi.fn(),
  deleteFolder: vi.fn(),
  undoFolderDeletion: vi.fn(),
  getFolderContents: vi.fn(),
  getFolderAccess: vi.fn(),
  setFolderAccess: vi.fn(),
  changeFile: vi.fn(),
  deleteFile: vi.fn(),
  replaceFile: vi.fn(),
  restoreFileRevision: vi.fn(),
  getFileUses: vi.fn(),
  uploadFiles: vi.fn(),
  moveEntries: vi.fn(),
  deleteEntries: vi.fn(),
  undoEntryDeletion: vi.fn(),
}));

/** The map module sketch: one document type with queues, and two activities. */
const TILEMAP: ModuleInfo = {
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
      displayName: { text: "Map", translations: {} },
      queues: [
        { id: "unplaced-spawns", name: { text: "Unplaced spawn points", translations: {} }, state: "PROBLEM", activities: ["place-objects"] },
        { id: "empty-regions", name: { text: "Empty regions", translations: {} }, state: "MISSING", activities: ["paint-maps"] },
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

/** A second module sketch, a cast of characters, with a queue no activity owns. */
const CAST: ModuleInfo = {
  ...TILEMAP,
  file: "cast.jar",
  id: "acme.cast",
  displayName: "Cast",
  displayNames: {},
  icon: "users",
  documents: [{ name: "character", dataVersion: 1, formats: [], queues: [{ id: "unvoiced", name: { text: "Unvoiced lines", translations: {} }, state: "MISSING", activities: [] }] }],
  activities: [{ id: "manage-cast", displayName: { text: "Manage the cast", translations: {} }, areas: ["character"], perLanguage: false }],
} as unknown as ModuleInfo;

/** A module whose one document per project the server creates and names. */
const BILLING: ModuleInfo = {
  ...CAST,
  file: "billing.jar",
  id: "acme.billing",
  displayName: "Billing",
  documents: [{ name: "cast_list", dataVersion: 1, formats: [], queues: [], onePerProject: true, displayName: { text: "Cast list", translations: { de: "Besetzung" } } }],
  activities: [],
} as unknown as ModuleInfo;

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getDocuments: () => Promise.resolve(state.documents),
  getModules: () => Promise.resolve([TILEMAP, CAST, BILLING]),
}));
vi.mock("@/api/folders", async (original) => ({
  ...(await original<object>()),
  getFolders: (): Promise<FolderTree> =>
    Promise.resolve({ folders: state.folders as Folder[], canChange: true, limits: { maxDepth: 12, maxLength: 200, lifted: false, liftedAt: null, liftedBy: null } }),
  ...api,
}));
vi.mock("@/api/entries", async (original) => ({
  ...(await original<object>()),
  moveEntries: api.moveEntries,
  deleteEntries: api.deleteEntries,
  undoEntryDeletion: api.undoEntryDeletion,
}));
vi.mock("@/api/files", async (original) => ({
  ...(await original<object>()),
  getFiles: () => Promise.resolve(state.files),
  changeFile: api.changeFile,
  deleteFile: api.deleteFile,
  replaceFile: api.replaceFile,
  restoreFileRevision: api.restoreFileRevision,
  getFileUses: api.getFileUses,
  uploadFiles: api.uploadFiles,
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getProfile: () =>
    Promise.resolve({ activities: state.activities, preferences: {}, resume: null, onboarding: { completedAt: null, asked: [], askedModules: [] }, suggestion: null, updatedAt: null }),
}));
vi.mock("@/api/organizations", async (original) => ({
  ...(await original<object>()),
  getProjectTeams: () => Promise.resolve({ organization: { slug: "acme", name: "Acme" }, teams: [{ team: { id: "t1", name: "Localization" }, role: "EDITOR", members: [] }], available: [] }),
}));
vi.mock("@/api/visits", async (original) => ({
  ...(await original<object>()),
  recordVisit: () => Promise.resolve({ previousVisitAt: "2026-11-26T10:00:00Z", startedAt: "2026-11-27T10:00:00Z" }),
  getChangesSince: () =>
    Promise.resolve({
      since: "2026-11-26T10:00:00Z",
      entries: [{ documentId: "cave", user: { username: "mara", displayName: "Mara Lindqvist", colorIndex: 1 }, changes: 4, latestAt: "2026-11-27T09:00:00Z" }],
    }),
}));
vi.mock("@/modules/bridge/host", () => ({ useDirtyDocuments: (ids: readonly string[]) => new Set(ids.filter((id) => id === "grove")) }));
vi.mock("@/modules/runtime/runtime", () => {
  const bridge = {
    refreshProjectWork: () => undefined,
    refreshProjectLanguages: () => undefined,
    confirm: () => Promise.resolve(state.confirm),
    preferences: () => state.preferences,
    subscribePreferences: (_project: string, listener: () => void) => {
      state.listeners.add(listener);
      return () => state.listeners.delete(listener);
    },
    setPreference: (_project: string, _namespace: string, key: string, value: unknown) => {
      state.preferences = { ...state.preferences, [key]: value };
      for (const listener of state.listeners) {
        listener();
      }
    },
  };
  // The project's suggestions: none wait, so the places list no inbox.
  const inbox = { state: () => state.inbox, subscribe: () => () => undefined };
  // The project's problems: none by default, so nothing needs attention.
  // One snapshot per list, as a store keeps it, so the tree reads the same answer until the list changes.
  let shown: { readonly list: unknown; readonly snapshot: unknown } | null = null;
  const problems = {
    state: () => {
      if (shown?.list !== state.problems) {
        shown = { list: state.problems, snapshot: { status: "ready", problems: state.problems, checking: false } };
      }
      return shown.snapshot;
    },
    subscribe: () => () => undefined,
  };
  return { moduleRuntime: () => ({ bridge }), suggestionInbox: () => inbox, problemLists: () => problems, findDocument: () => null };
});
vi.mock("@/routes/project/places/ModulePlace", () => ({
  useModulePlaces: () => ({
    project: [{ key: "acme.cast:roster", module: "acme.cast", place: "roster", label: "Roster", section: "project", to: "/projects/p1/places/acme.cast/roster", icon: Users }],
    settings: [],
  }),
}));
vi.mock("@parison/module-sdk", async (original) => ({
  ...(await original<object>()),
  useWorkingLanguage: () => [state.focus, () => undefined],
}));

const { ProjectTree } = await import("@/editor/explorer/ProjectTree");
const { requestReveal } = await import("@/editor/reveal");

const project: Project = {
  id: "p1",
  name: "Starely",
  description: null,
  role: "OWNER",
  organization: null,
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  updatedBy: null,
  version: 1,
  modules: ["acme.tilemap", "acme.cast"],
};

/**
 * Builds a folder.
 *
 * @param id - the id
 * @param name - the name
 * @param parent - the folder it sits in
 * @param fields - what else differs
 * @returns the folder
 */
function folder(id: string, name: string, parent: string | null = null, fields: Partial<Folder> = {}): Folder {
  return { id, parent, name, version: 1, viewRestricted: false, changeRestricted: false, canChange: true, ...fields };
}

/**
 * Builds a document summary of the map module.
 *
 * @param fields - the fields that differ
 * @returns the summary
 */
function map(fields: Partial<DocumentSummary> & Pick<DocumentSummary, "id" | "name">): DocumentSummary {
  return {
    module: "acme.tilemap",
    type: "map",
    dataVersion: 1,
    updatedAt: "2026-11-27T10:00:00Z",
    updatedBy: null,
    version: 1,
    progress: [],
    work: [],
    folder: null,
    location: "",
    ...fields,
  };
}

/**
 * Shows the address the page is at.
 *
 * @returns the path
 */
function LocationProbe(): ReactElement {
  return <output data-testid="location">{useLocation().pathname}</output>;
}

/**
 * Renders the tree of the project.
 *
 * @param shown - the project as the person sees it, by default as its owner
 * @param at - the address the page is at, by default the project's start
 * @returns the tree element once it shows its rows
 */
async function renderTree(shown: Project = project, at = "/projects/p1"): Promise<HTMLElement> {
  render(
    <MemoryRouter initialEntries={[at]}>
      <Routes>
        <Route path="/projects/:projectId/*" element={<ProjectTree project={shown} />} />
      </Routes>
    </MemoryRouter>,
  );
  const tree = await screen.findByRole("tree");
  await within(tree).findAllByRole("treeitem");
  return tree;
}

/**
 * The names of the visible rows, in order.
 *
 * @param tree - the tree
 * @returns the row texts
 */
function rowNames(tree: HTMLElement): string[] {
  return within(tree)
    .getAllByRole("treeitem")
    .map((row) => row.querySelector("[data-name]")?.textContent ?? "");
}

/**
 * Finds the visible row with a name, or nothing.
 *
 * @param tree - the tree
 * @param name - the row's name, exactly
 * @returns the row, or `null`
 */
function queryItem(tree: HTMLElement, name: string): HTMLElement | null {
  return within(tree).queryAllByRole("treeitem").find((row) => row.querySelector("[data-name]")?.textContent === name) ?? null;
}

/**
 * Finds the visible row with a name.
 *
 * @param tree - the tree
 * @param name - the row's name, exactly
 * @returns the row
 * @throws Error when no row has the name
 */
function item(tree: HTMLElement, name: string): HTMLElement {
  const row = queryItem(tree, name);
  if (row === null) {
    throw new Error(`No row is called "${name}"; the rows are ${rowNames(tree).join(", ")}.`);
  }
  return row;
}

beforeEach(() => {
  window.localStorage.clear();
  state.focus = null;
  state.activities = null;
  state.preferences = {};
  state.files = [];
  state.confirm = true;
  state.listeners.clear();
  for (const mock of Object.values(api)) {
    mock.mockReset();
  }
  state.folders = [folder("f-son", "Sonnenbach"), folder("f-shared", "Shared"), folder("f-caves", "Caves", "f-son")];
  state.documents = [
    map({ id: "cave", name: "Cave", folder: "f-son", location: "Sonnenbach", work: [{ queue: "unplaced-spawns", count: 1 }, { queue: "empty-regions", count: 9 }] }),
    map({ id: "grove", name: "Grove", progress: [{ kind: "PLAIN", id: "Grove", done: 4, total: 4 }] }),
    { ...map({ id: "hero", name: "Hero", folder: "f-shared", location: "Shared", work: [{ queue: "unvoiced", count: 3 }] }), module: "acme.cast", type: "character" },
  ];
});

afterEach(() => {
  cleanup();
  invalidate("");
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
});

describe("the folder tree", () => {
  it("shows the team's folders first, then documents, each sorted by name, as a WAI-ARIA tree", async () => {
    const tree = await renderTree();
    expect(rowNames(tree)).toEqual(["Shared", "Hero", "Sonnenbach", "Caves", "Cave", "Grove"]);
    const rows = within(tree).getAllByRole("treeitem");
    expect(rows.map((row) => row.getAttribute("aria-level"))).toEqual(["1", "2", "1", "2", "2", "1"]);
    expect(rows.filter((row) => row.tabIndex === 0)).toHaveLength(1);
    expect(tree.textContent).not.toMatch(/\.map|\.character|acme\./);
    // An empty folder has no expander.
    expect(item(tree, "Caves").getAttribute("aria-expanded")).toBeNull();
  });

  it("leaves ? to the key sheet while a row has the focus, and still jumps to a row by its first letter", async () => {
    const tree = await renderTree();
    const row = item(tree, "Shared");
    row.focus();
    const question = new KeyboardEvent("keydown", { key: "?", bubbles: true, cancelable: true });
    row.dispatchEvent(question);
    expect(question.defaultPrevented).toBe(false);
    expect(document.activeElement).toBe(row);
    const letter = new KeyboardEvent("keydown", { key: "g", bubbles: true, cancelable: true });
    row.dispatchEvent(letter);
    expect(letter.defaultPrevented).toBe(true);
  });

  it("marks a document with its most urgent work, and shows who changed it and what is unsaved here", async () => {
    const tree = await renderTree();
    const cave = item(tree, "Cave");
    expect(within(cave).getByRole("img", { name: /Unplaced spawn points.*1/ })).toBeTruthy();
    expect(await within(cave).findByRole("img", { name: /Mara Lindqvist/ })).toBeTruthy();
    const grove = item(tree, "Grove");
    expect(within(grove).getByRole("img", { name: "Done" })).toBeTruthy();
    expect(within(grove).getByRole("img", { name: "Unsaved changes in this browser" })).toBeTruthy();
  });

  it("shows a viewer how far each document is, never open work", async () => {
    state.documents = [map({ id: "cave", name: "Cave", work: [{ queue: "empty-regions", count: 9 }], progress: [{ kind: "PLAIN", id: "Cave", done: 1, total: 4 }] })];
    const tree = await renderTree({ ...project, role: "VIEWER" });
    const cave = item(tree, "Cave");
    expect(within(cave).getByRole("img", { name: "25% done" }).textContent).toBe("25%");
    expect(cave.textContent).not.toMatch(/9|Empty regions/);
  });

  it("opens with My work for someone whose activities leave out a type, and counts what a folder leaves out", async () => {
    state.activities = ["acme.tilemap:paint-maps"];
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toEqual(["Sonnenbach", "Cave", "Grove", "1 other document"]));
    expect(screen.getByRole("button", { name: "Show: My work" })).toBeTruthy();
    // Only the chosen activity's queue counts.
    expect(within(item(tree, "Cave")).getByRole("img", { name: /Empty regions.*9/ })).toBeTruthy();
    await userEvent.click(within(tree).getByRole("treeitem", { name: /1 other document/ }));
    await waitFor(() => expect(rowNames(tree)).toContain("Hero"));
    expect(state.preferences["explorerLens"]).toBe("everything");
  });

  it("counts only the person's work in Everything, and starts the folders without it closed", async () => {
    state.activities = ["acme.tilemap:paint-maps"];
    state.preferences = { explorerLens: "everything" };
    const tree = await renderTree();
    await waitFor(() => expect(item(tree, "Shared").getAttribute("aria-expanded")).toBe("false"));
    expect(item(tree, "Sonnenbach").getAttribute("aria-expanded")).toBe("true");
    // The cast's open work is no work of this person's: the closed folder carries no marker.
    expect(within(item(tree, "Shared")).queryByRole("img")).toBeNull();
  });

  it("offers the grouping by type as a lens, with where each document is", async () => {
    state.preferences = { explorerLens: "type" };
    const tree = await renderTree();
    expect(rowNames(tree)).toEqual(["Maps", "CaveSonnenbach", "Grove", "Cast", "HeroShared"]);
  });

  it("does not offer My work to someone whose work is everything", async () => {
    const user = userEvent.setup();
    await renderTree();
    await user.click(screen.getByRole("button", { name: "Show: Everything" }));
    const items = await screen.findAllByRole("menuitemradio");
    expect(items.map((item) => item.textContent)).toEqual([expect.stringMatching(/^Everything/), expect.stringMatching(/^By type/)]);
  });

  it("moves through the rows with the arrow keys and closes a folder with ArrowLeft", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    const sonnenbach = item(tree, "Sonnenbach");
    act(() => sonnenbach.focus());
    await user.keyboard("{ArrowDown}");
    expect(document.activeElement?.textContent).toContain("Caves");
    await user.keyboard("{ArrowLeft}{ArrowLeft}");
    expect(sonnenbach.getAttribute("aria-expanded")).toBe("false");
    expect(queryItem(tree, "Cave")).toBeNull();
  });
});

describe("changing the tree", () => {
  it("moves a document with cut and paste, and undoes the move from the toast", async () => {
    const user = userEvent.setup();
    api.changeDocument.mockImplementation((_p: string, id: string, change: { folder: string | null }, version: number) =>
      Promise.resolve({ ...(state.documents.find((document) => (document as DocumentSummary).id === id) as DocumentSummary), folder: change.folder, version: version + 1 }),
    );
    const tree = await renderTree();
    act(() => item(tree, "Grove").focus());
    await user.keyboard("{Control>}x{/Control}");
    // Said to assistive technology, and shown to everyone who sees the tree.
    expect(screen.getAllByText(/“Grove” is ready to move/)).toHaveLength(2);
    expect(document.querySelector("[data-cut-note]")?.textContent).toMatch(/press Ctrl\+V to move it there/);
    act(() => item(tree, "Shared").focus());
    await user.keyboard("{Control>}v{/Control}");
    await waitFor(() => expect(api.changeDocument).toHaveBeenCalledWith("p1", "grove", { folder: "f-shared" }, 1));
    const toast = await vi.waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.message === "Moved “Grove” to Shared.");
      expect(found).toBeTruthy();
      return found;
    }, patience(1_000));
    toast?.action?.run();
    await waitFor(() => expect(api.changeDocument).toHaveBeenLastCalledWith("p1", "grove", { folder: null }, 2));
  });

  it("refuses to move a folder into a folder inside it, before asking the server", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    act(() => item(tree, "Sonnenbach").focus());
    await user.keyboard("{Control>}x{/Control}");
    act(() => item(tree, "Caves").focus());
    await user.keyboard("{Control>}v{/Control}");
    // Shown, and said to assistive technology.
    expect(await screen.findAllByText("“Sonnenbach” cannot go into itself or into a folder inside it.")).toHaveLength(2);
    expect(api.changeFolder).not.toHaveBeenCalled();
    // What was cut stays cut for another place; Escape lets go of it and of the refusal.
    expect(document.querySelector("[data-cut-note]")).not.toBeNull();
    await user.keyboard("{Escape}");
    expect(document.querySelector("[data-cut-note]")).toBeNull();
    expect(screen.queryAllByText("“Sonnenbach” cannot go into itself or into a folder inside it.")).toHaveLength(0);
  });

  it("keeps a folder cut after a refused paste, so it goes where the person pastes next", async () => {
    const user = userEvent.setup();
    api.changeFolder.mockResolvedValue(folder("f-son", "Sonnenbach", "f-shared", { version: 2 }));
    const tree = await renderTree();
    act(() => item(tree, "Sonnenbach").focus());
    await user.keyboard("{Control>}x{/Control}");
    act(() => item(tree, "Caves").focus());
    await user.keyboard("{Control>}v{/Control}");
    act(() => item(tree, "Shared").focus());
    await user.keyboard("{Control>}v{/Control}");
    await waitFor(() => expect(api.changeFolder).toHaveBeenCalledWith("p1", "f-son", { parent: "f-shared" }, 1));
  });

  it("says on the row and to assistive technology why a place cannot take a dragged folder, and forgets it when the drag ends", async () => {
    const tree = await renderTree();
    const dataTransfer = { effectAllowed: "", dropEffect: "", setData: vi.fn(), getData: vi.fn() };
    const live = document.querySelector("p.sr-only[aria-live='polite']");
    fireEvent.dragStart(item(tree, "Sonnenbach"), { dataTransfer });
    expect(live?.textContent).toBe("Moving “Sonnenbach”. Drop it onto a folder.");
    fireEvent.dragOver(item(tree, "Caves"), { dataTransfer });
    expect(within(item(tree, "Caves")).getByText("Not here")).toBeTruthy();
    expect(live?.textContent).toBe("“Sonnenbach” cannot go into itself or into a folder inside it.");
    fireEvent.dragOver(item(tree, "Shared"), { dataTransfer });
    expect(document.querySelector("[data-refused-drop]")).toBeNull();
    fireEvent.dragEnd(item(tree, "Sonnenbach"), { dataTransfer });
    expect(live?.textContent).toBe("");
    expect(api.changeFolder).not.toHaveBeenCalled();
  });

  it("moves a folder through the Move to dialog", async () => {
    const user = userEvent.setup();
    api.changeFolder.mockResolvedValue(folder("f-caves", "Caves", "f-shared", { version: 2 }));
    const tree = await renderTree();
    fireEvent.contextMenu(item(tree, "Caves"));
    await user.click(await screen.findByRole("menuitem", { name: "Move to…" }));
    const dialog = await screen.findByRole("dialog", { name: "Move “Caves”" });
    expect((within(dialog).getByRole("radio", { name: /Sonnenbach/ }) as HTMLInputElement).disabled).toBe(true);
    expect(within(dialog).getByText("It is here now")).toBeTruthy();
    await user.click(within(dialog).getByRole("radio", { name: /Shared/ }));
    await user.click(within(dialog).getByRole("button", { name: "Move here" }));
    await waitFor(() => expect(api.changeFolder).toHaveBeenCalledWith("p1", "f-caves", { parent: "f-shared" }, 1));
  });

  it("says once why a folder cannot go into itself, and only where each folder inside it lies", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    fireEvent.contextMenu(item(tree, "Sonnenbach"));
    await user.click(await screen.findByRole("menuitem", { name: "Move to…" }));
    const dialog = await screen.findByRole("dialog", { name: "Move “Sonnenbach”" });
    expect(within(dialog).getAllByText("“Sonnenbach” cannot go into itself or into a folder inside it.")).toHaveLength(1);
    expect(within(dialog).getByText("Inside “Sonnenbach”")).toBeTruthy();
    expect((within(dialog).getByRole("radio", { name: /Caves/ }) as HTMLInputElement).disabled).toBe(true);
  });

  it("moves a document by dragging it onto a folder", async () => {
    api.changeDocument.mockResolvedValue(map({ id: "grove", name: "Grove", folder: "f-son", version: 2 }));
    const tree = await renderTree();
    const dataTransfer = { effectAllowed: "", dropEffect: "", setData: vi.fn(), getData: vi.fn() };
    fireEvent.dragStart(item(tree, "Grove"), { dataTransfer });
    const target = item(tree, "Sonnenbach");
    fireEvent.dragOver(target, { dataTransfer });
    fireEvent.drop(target, { dataTransfer });
    await waitFor(() => expect(api.changeDocument).toHaveBeenCalledWith("p1", "grove", { folder: "f-son" }, 1));
  });

  it("names a new folder in place and refuses a name taken there in any case", async () => {
    const user = userEvent.setup();
    api.createFolder.mockResolvedValue(folder("f-new", "Harbor"));
    const tree = await renderTree();
    await user.click(screen.getByRole("button", { name: "New folder" }));
    const field = await within(tree).findByRole("textbox", { name: "Folder name" });
    await user.type(field, "sonnenbach");
    expect(screen.getByRole("alert").textContent).toBe("“sonnenbach” already exists in this folder.");
    await user.clear(field);
    await user.type(field, "Har/bor");
    expect(screen.getByRole("alert").textContent).toMatch(/cannot contain \/ or \\/);
    await user.clear(field);
    await user.type(field, "Harbor{Enter}");
    await waitFor(() => expect(api.createFolder).toHaveBeenCalledWith("p1", null, "Harbor"));
  });

  it("deletes a folder keeping what is inside by default, and undoes it", async () => {
    const user = userEvent.setup();
    api.getFolderContents.mockResolvedValue({ documents: 1, folders: 1 });
    api.deleteFolder.mockResolvedValue({ deletion: "del-1", mode: "KEEP", documents: 1, folders: 1, renamed: [], notListed: 0 });
    api.undoFolderDeletion.mockResolvedValue({
      folder: folder("f-son", "Sonnenbach"),
      documents: 1,
      renamed: false,
      kept: [
        { id: "d-1", entry: "document", name: "Harbor", why: "RENAMED" },
        { id: "d-2", entry: "document", name: "Tiles", why: "MOVED" },
      ],
      notListed: 2,
    });
    const tree = await renderTree();
    act(() => item(tree, "Sonnenbach").focus());
    await user.keyboard("{Delete}");
    const dialog = await screen.findByRole("dialog", { name: "Delete the folder “Sonnenbach”?" });
    expect(await within(dialog).findByText("It holds 1 document and 1 folder. You can undo this right after, from the notice that follows.")).toBeTruthy();
    expect((within(dialog).getByRole("radio", { name: /Keep what is inside/ }) as HTMLInputElement).checked).toBe(true);
    await user.click(within(dialog).getByRole("radio", { name: /Delete everything/ }));
    expect(within(dialog).getByText("1 document is deleted with the folder.")).toBeTruthy();
    await user.click(within(dialog).getByRole("radio", { name: /Keep what is inside/ }));
    await user.click(within(dialog).getByRole("button", { name: "Delete the folder" }));
    await waitFor(() => expect(api.deleteFolder).toHaveBeenCalledWith("p1", "f-son", "KEEP", 1, false));
    const toast = await vi.waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.message.startsWith("Deleted the folder “Sonnenbach”"));
      expect(found).toBeTruthy();
      return found;
    }, patience(1_000));
    toast?.action?.run();
    await waitFor(() => expect(api.undoFolderDeletion).toHaveBeenCalledWith("p1", "del-1"));
    // What was changed since the deletion stays, and the notice says so; what the person can't see is only counted.
    await vi.waitFor(() =>
      expect(
        toastStore
          .getSnapshot()
          .some(
            (entry) =>
              entry.message ===
              "“Sonnenbach” is back. 1 item renamed since keeps its new name. 1 item moved elsewhere since stays there. 2 more items changed since aren't shown, because you can't see them or they're gone.",
          ),
      ).toBe(true),
      patience(1_000),
    );
  });

  it("deletes a document with Delete, keeps the focus on the row that takes its place, and Ctrl+Z brings it back", async () => {
    const user = userEvent.setup();
    api.deleteEntries.mockResolvedValue({ deletion: "del-7", folders: 0, documents: 1, files: 0 });
    api.undoEntryDeletion.mockResolvedValue({ folders: 0, documents: 1, files: 0, renamed: 0, kept: 0 });
    const tree = await renderTree();
    act(() => item(tree, "Cave").focus());
    await user.keyboard("{Delete}");
    const dialog = await screen.findByRole("alertdialog", { name: "Delete “Cave”?" });
    expect(dialog.textContent).toContain("You can undo this right after, from the notice that follows.");
    await user.click(within(dialog).getByRole("button", { name: /^Delete/ }));
    await waitFor(() => expect(api.deleteEntries).toHaveBeenCalled());
    await waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.message === "Deleted “Cave”." && toast.action?.label === "Undo")).toBe(true));
    await waitFor(() => expect(document.activeElement?.getAttribute("role")).toBe("treeitem"));

    await user.keyboard("{Control>}z{/Control}");
    await waitFor(() => expect(api.undoEntryDeletion).toHaveBeenCalledWith("p1", "del-7"));
    // The notice it took back is gone; a second Ctrl+Z says there is nothing left to undo, never nothing at all.
    expect(toastStore.getSnapshot().some((toast) => toast.action?.label === "Undo")).toBe(false);
    await user.keyboard("{Control>}z{/Control}");
    expect(api.undoEntryDeletion).toHaveBeenCalledTimes(1);
    expect(toastStore.getSnapshot().some((toast) => toast.message.startsWith("Nothing in the tree to undo"))).toBe(true);
  });

  it("shows a document the server named in the person's language, and leaves its stored name alone when a rename changes nothing", async () => {
    const user = userEvent.setup();
    state.documents = [...state.documents, { ...map({ id: "list", name: "Cast list" }), module: "acme.billing", type: "cast_list" }];
    await i18n.changeLanguage("de");
    try {
      const tree = await renderTree();
      await waitFor(() => expect(rowNames(tree)).toContain("Besetzung"));
      expect(rowNames(tree)).not.toContain("Cast list");
      act(() => item(tree, "Besetzung").focus());
      await user.keyboard("{F2}");
      const field = within(tree).getByRole<HTMLInputElement>("textbox");
      expect(field.value).toBe("Besetzung");
      await user.type(field, "{Enter}");
      await waitFor(() => expect(within(tree).queryByRole("textbox")).toBeNull());
      expect(api.changeDocument).not.toHaveBeenCalled();
    } finally {
      await i18n.changeLanguage("en");
    }
  });

  it("says a name taken on the server in plain words", async () => {
    const user = userEvent.setup();
    api.changeFolder.mockRejectedValue(Object.assign(new Error("Conflict"), { status: 409, type: "urn:parison:problem:name-taken" }));
    const tree = await renderTree();
    act(() => item(tree, "Shared").focus());
    await user.keyboard("{F2}");
    const field = within(tree).getByRole("textbox", { name: "New name" });
    await user.clear(field);
    await user.type(field, "Common{Enter}");
    expect(await screen.findByText(/Something in that folder already has this name/)).toBeTruthy();
  });

  it("lists the places a change beyond the path limits would break, with what to do", async () => {
    const user = userEvent.setup();
    api.changeFolder.mockRejectedValue(
      new ApiError(422, "Beyond the path limits", "The change has 1 place beyond the limits", "urn:parison:problem:path-limit", {
        places: [{ path: "Common/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13", kind: "too-deep", value: 13, limit: 12 }],
        more: 2,
      }),
    );
    const tree = await renderTree();
    act(() => item(tree, "Shared").focus());
    await user.keyboard("{F2}");
    const field = within(tree).getByRole("textbox", { name: "New name" });
    await user.clear(field);
    await user.type(field, "Common{Enter}");
    expect(await screen.findByText("Common/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13")).toBeTruthy();
    expect(screen.getByText("13 folders deep; at most 12")).toBeTruthy();
    expect(screen.getByText("and 2 more")).toBeTruthy();
    expect(screen.getByText(/Move it higher up or shorten a name/)).toBeTruthy();
    expect(screen.queryByText(/The change has 1 place/)).toBeNull();
  });

  it("offers access per folder to owners and administrators only, and marks a narrowed folder", async () => {
    state.folders = [folder("f-son", "Sonnenbach", null, { viewRestricted: true })];
    const tree = await renderTree();
    const row = item(tree, "Sonnenbach");
    expect(row.getAttribute("aria-describedby")).not.toBeNull();
    expect(document.getElementById(row.getAttribute("aria-describedby") ?? "")?.textContent).toContain("Only some people see this folder");
    fireEvent.contextMenu(row);
    expect(await screen.findByRole("menuitem", { name: "Who can see and change…" })).toBeTruthy();
  });

  it("offers no access per folder to editors", async () => {
    state.folders = [folder("f-son", "Sonnenbach")];
    const editorTree = await renderTree({ ...project, role: "EDITOR" });
    fireEvent.contextMenu(item(editorTree, "Sonnenbach"));
    await screen.findByRole("menuitem", { name: /^Rename/ });
    expect(screen.queryByRole("menuitem", { name: "Who can see and change…" })).toBeNull();
  });

  it("offers no changes in a folder the person may not change", async () => {
    state.folders = [folder("f-son", "Sonnenbach", null, { canChange: false, changeRestricted: true })];
    const tree = await renderTree({ ...project, role: "EDITOR" });
    fireEvent.contextMenu(item(tree, "Cave"));
    await screen.findByRole("menuitem", { name: "Open" });
    expect(screen.queryByRole("menuitem", { name: /^Rename/ })).toBeNull();
    expect(screen.queryByRole("menuitem", { name: /^Delete/ })).toBeNull();
  });

  it("pins a document from its menu and lists it above the tree with where it is", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    fireEvent.contextMenu(item(tree, "Cave"));
    await user.click(await screen.findByRole("menuitem", { name: "Pin" }));
    const pinned = await screen.findByRole("region", { name: "Pinned" });
    expect(within(pinned).getByRole("button").textContent).toBe("CaveSonnenbach");
    expect(state.preferences["pins"]).toEqual(["cave"]);
  });

  it("gives back the name typed for an entry that someone else deletes meanwhile", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    const shown = (): string => toastStore.getSnapshot().map((toast) => toast.message).join("\n");
    act(() => item(tree, "Grove").focus());
    await user.keyboard("{F2}");
    const field = within(tree).getByRole("textbox", { name: "New name" });
    await user.clear(field);
    await user.type(field, "Moon grove");
    state.documents = (state.documents as DocumentSummary[]).filter((document) => document.id !== "grove");
    act(() => invalidate(""));
    await waitFor(() => expect(shown()).toContain("Moon grove"));
    expect(within(tree).queryByRole("textbox")).toBeNull();

    // The row is gone for good: another one can be renamed at once, and a name nobody changed says nothing.
    const before = toastStore.getSnapshot().length;
    act(() => item(tree, "Caves").focus());
    await user.keyboard("{F2}");
    state.folders = (state.folders as Folder[]).filter((entry) => entry.id !== "f-caves");
    act(() => invalidate(""));
    await waitFor(() => expect(queryItem(tree, "Caves")).toBeNull());
    expect(toastStore.getSnapshot()).toHaveLength(before);
    expect(api.changeDocument).not.toHaveBeenCalled();
  });

  it("gives back the name of a new folder when someone else deletes the folder it goes into", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    act(() => item(tree, "Caves").focus());
    await user.click(item(tree, "Caves"));
    await user.click(screen.getByRole("button", { name: "New folder in Caves" }));
    await user.type(await within(tree).findByRole("textbox", { name: "New folder in Caves" }), "Deep halls");
    state.folders = (state.folders as Folder[]).filter((entry) => entry.id !== "f-caves");
    act(() => invalidate(""));
    await waitFor(() => expect(toastStore.getSnapshot().map((toast) => toast.message).join("\n")).toContain("Deep halls"));
    expect(within(tree).queryByRole("textbox")).toBeNull();
    expect(api.createFolder).not.toHaveBeenCalled();
  });

  it("gives back the new name when its document was deleted before the name was stored", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    api.changeDocument.mockRejectedValue(new ApiError(404, "Not Found", null));
    act(() => item(tree, "Grove").focus());
    await user.keyboard("{F2}");
    const field = within(tree).getByRole("textbox", { name: "New name" });
    await user.clear(field);
    await user.type(field, "Moon grove{Enter}");
    await waitFor(() => expect(toastStore.getSnapshot().map((toast) => toast.message).join("\n")).toContain("Moon grove"));
  });

  it("lists files among the documents, renames them in place and deletes them after asking", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: "f-son", size: 18311, revision: 1, revisions: 1, mediaType: "application/octet-stream", width: null, height: null, frames: null, durationMs: null, updatedAt: "2026-11-27T10:00:00Z", version: 3, canChange: true, usedBy: [] }];
    api.changeFile.mockResolvedValue({ id: "logo", name: "Logo.png", folder: "f-son", size: 18311, revision: 1, revisions: 1, mediaType: "application/octet-stream", width: null, height: null, frames: null, durationMs: null, updatedAt: "2026-11-27T10:00:00Z", version: 4, canChange: true, usedBy: [] });
    api.deleteFile.mockResolvedValue(undefined);
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toEqual(["Shared", "Hero", "Sonnenbach", "Caves", "Banner.png", "Cave", "Grove"]));
    const row = item(tree, "Banner.png");
    expect(document.getElementById(row.getAttribute("aria-describedby") ?? "")?.textContent).toContain("18.3 kB");
    fireEvent.contextMenu(row);
    expect(await screen.findByRole("menuitem", { name: "Download" })).toBeTruthy();
    // A file opens in its own tab; it has no revisions yet to list.
    expect(screen.getByRole("menuitem", { name: "Open" })).toBeTruthy();
    expect(screen.queryByRole("menuitem", { name: "Revisions…" })).toBeNull();
    expect(screen.queryByRole("menuitem", { name: "Pin" })).toBeNull();
    await user.keyboard("{Escape}");
    act(() => item(tree, "Banner.png").focus());
    await user.keyboard("{F2}");
    const field = within(tree).getByRole("textbox", { name: "New name" });
    await user.clear(field);
    await user.type(field, "Logo.png{Enter}");
    await waitFor(() => expect(api.changeFile).toHaveBeenCalledWith("p1", "logo", { name: "Logo.png" }, 3));
    api.deleteEntries.mockResolvedValue({ deletion: "del-1", folders: 0, documents: 0, files: 1 });
    act(() => item(tree, "Banner.png").focus());
    await user.keyboard("{Delete}");
    // A file goes to the trash like every other entry, with undo.
    await waitFor(() => expect(api.deleteEntries).toHaveBeenCalledWith("p1", [{ entry: "file", id: "logo", version: 3 }], false));
    await waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.action?.label === "Undo")).toBe(true));
  });

  it("shows an image file with its preview and revisions, and replaces it with a picked file", async () => {
    const user = userEvent.setup();
    const sprite = { id: "sprite", name: "hero.png", folder: null, size: 404, revision: 3, revisions: 3, mediaType: "image/png", width: 16, height: 32, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 2, canChange: true, usedBy: [] };
    const panorama = { ...sprite, id: "pano", name: "north.jpg", mediaType: "image/jpeg", width: 4096, height: 512, revision: 1, revisions: 1 };
    state.files = [sprite, panorama];
    api.replaceFile.mockResolvedValue({ ...sprite, revision: 4, revisions: 4, version: 3 });
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toContain("hero.png"));
    const row = item(tree, "hero.png");
    const thumb = row.querySelector("img[data-thumb]");
    expect(thumb?.getAttribute("src")).toBe("/api/v1/projects/p1/assets/sprite/revisions/3/preview?size=64");
    expect(thumb?.getAttribute("alt")).toBe("");
    expect(thumb?.className).toContain("[image-rendering:pixelated]");
    expect(item(tree, "north.jpg").querySelector("img[data-thumb]")?.className).not.toContain("pixelated");
    expect(row.querySelector("[data-revisions]")?.textContent).toBe("3 revisions");
    expect(item(tree, "north.jpg").querySelector("[data-revisions]")).toBeNull();
    const description = document.getElementById(row.getAttribute("aria-describedby") ?? "")?.textContent ?? "";
    expect(description).toContain("Image, 16 × 32 pixels, 404 bytes");
    expect(description).toContain("3 revisions");
    fireEvent.error(thumb as Element);
    await waitFor(() => expect(item(tree, "hero.png").querySelector("img[data-thumb]")).toBeNull());

    fireEvent.contextMenu(item(tree, "hero.png"));
    const picker = document.querySelector<HTMLInputElement>("input[data-replace-picker]");
    const click = vi.spyOn(picker as HTMLInputElement, "click").mockImplementation(() => undefined);
    await user.click(await screen.findByRole("menuitem", { name: "Replace…" }));
    expect(click).toHaveBeenCalled();
    const picked = new File([new Uint8Array([1, 2, 3])], "hero-v4.png", { type: "image/png" });
    fireEvent.change(picker as HTMLInputElement, { target: { files: [picked] } });
    await waitFor(() => expect(api.replaceFile).toHaveBeenCalledWith("p1", "sprite", picked, 2));
  });

  it("lists where a file is used from its menu, and says so plainly when only hidden documents use it", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: null, size: 10, revision: 1, revisions: 1, mediaType: "image/png", width: 8, height: 8, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 0, canChange: true, usedBy: ["grove"] }];
    api.getFileUses.mockResolvedValueOnce({ inUse: true, documents: [{ id: "grove", module: "acme.tilemap", type: "map", name: "Grove", folder: "f-son", location: "Sonnenbach" }], inTrash: false });
    api.getFileUses.mockResolvedValueOnce({ inUse: true, documents: [], inTrash: false });
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toContain("Banner.png"));
    fireEvent.contextMenu(item(tree, "Banner.png"));
    await user.click(await screen.findByRole("menuitem", { name: "Where used…" }));
    const dialog = await screen.findByRole("dialog", { name: "Where “Banner.png” is used" });
    expect(await within(dialog).findByText("This document uses the file:")).toBeTruthy();
    const grove = within(dialog).getByRole("button", { name: /Grove/ });
    expect(grove.textContent).toBe("GroveSonnenbach");
    await user.keyboard("{Escape}");
    fireEvent.contextMenu(item(tree, "Banner.png"));
    await user.click(await screen.findByRole("menuitem", { name: "Where used…" }));
    const hidden = await screen.findByRole("dialog", { name: "Where “Banner.png” is used" });
    expect(await within(hidden).findByText("Only documents you cannot see use this file.")).toBeTruthy();
    expect(within(hidden).queryByRole("list")).toBeNull();
  });

  it("shows first which documents use a file before deleting it, and lets an owner delete it anyway", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: null, size: 10, revision: 1, revisions: 1, mediaType: "image/png", width: 8, height: 8, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 3, canChange: true, usedBy: ["grove"] }];
    api.deleteEntries.mockResolvedValueOnce({ deletion: "del-1", folders: 0, documents: 0, files: 1 });
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toContain("Banner.png"));
    act(() => item(tree, "Banner.png").focus());
    await user.keyboard("{Delete}");
    const dialog = await screen.findByRole("dialog", { name: "“Banner.png” is still in use" });
    expect(within(dialog).getByRole("button", { name: /Grove/ })).toBeTruthy();
    expect(within(dialog).getByText("If you delete it anyway, these documents show the file as not available.")).toBeTruthy();
    expect(document.activeElement?.textContent).toBe("Keep");
    expect(api.deleteEntries).not.toHaveBeenCalled();
    await user.click(within(dialog).getByRole("button", { name: "Delete anyway" }));
    await waitFor(() => expect(api.deleteEntries).toHaveBeenLastCalledWith("p1", [{ entry: "file", id: "logo", version: 3 }], true));
  });

  it("leaves the question of uses to the server when the documents that use a file are not known here", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: null, size: 10, revision: 1, revisions: 1, mediaType: "image/png", width: 8, height: 8, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 3, canChange: true, usedBy: ["not-listed-yet"] }];
    api.deleteEntries.mockRejectedValueOnce(new ApiError(409, "File in use", "in use", FILE_IN_USE, { files: [{ id: "logo", name: "Banner.png", documents: [{ id: "grove", module: "acme.tilemap", type: "map", name: "Grove", folder: "f-son", location: "Sonnenbach" }], inTrash: false }] }));
    const tree = await renderTree({ ...project, role: "EDITOR" });
    await waitFor(() => expect(rowNames(tree)).toContain("Banner.png"));
    act(() => item(tree, "Banner.png").focus());
    await user.keyboard("{Delete}");
    // No sentence about hidden documents from a list that does not know them: the server's answer names them.
    const dialog = await screen.findByRole("dialog", { name: "“Banner.png” is still in use" });
    expect(within(dialog).getByRole("button", { name: /Grove/ })).toBeTruthy();
    expect(api.deleteEntries).toHaveBeenCalledTimes(1);
  });

  it("closes the tab of a file that is deleted while it is open", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: null, size: 10, revision: 1, revisions: 1, mediaType: "image/png", width: 8, height: 8, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 3, canChange: true, usedBy: [] }];
    api.deleteEntries.mockResolvedValue({ deletion: "del-1", folders: 0, documents: 0, files: 1 });
    render(
      <MemoryRouter initialEntries={["/projects/p1/files/logo"]}>
        <Routes>
          <Route path="/projects/:projectId/*" element={<ProjectTree project={project} />} />
        </Routes>
        <LocationProbe />
      </MemoryRouter>,
    );
    const tree = await screen.findByRole("tree");
    await waitFor(() => expect(rowNames(tree)).toContain("Banner.png"));
    act(() => item(tree, "Banner.png").focus());
    await user.keyboard("{Delete}");
    await waitFor(() => expect(screen.getByTestId("location").textContent).toBe("/projects/p1"));
  });

  it("offers no forced deletion to an editor, and says in one sentence when only hidden documents use the file", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: null, size: 10, revision: 1, revisions: 1, mediaType: "image/png", width: 8, height: 8, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 3, canChange: true, usedBy: [] }];
    api.deleteEntries.mockRejectedValueOnce(new ApiError(409, "File in use", "in use", FILE_IN_USE, { files: [{ id: "logo", name: "Banner.png", documents: [], inTrash: false }] }));
    const tree = await renderTree({ ...project, role: "EDITOR" });
    await waitFor(() => expect(rowNames(tree)).toContain("Banner.png"));
    act(() => item(tree, "Banner.png").focus());
    await user.keyboard("{Delete}");
    const dialog = await screen.findByRole("dialog", { name: "“Banner.png” is still in use" });
    expect(within(dialog).getByText("Documents you cannot see use this file, so it was not deleted. Ask an owner or administrator of the project.")).toBeTruthy();
    expect(within(dialog).queryByText(/Take it out of them first/)).toBeNull();
    expect(within(dialog).queryByRole("button", { name: "Delete anyway" })).toBeNull();
    await user.click(within(dialog).getByRole("button", { name: "Keep" }));
    expect(api.deleteEntries).toHaveBeenCalledTimes(1);
  });

  it("warns after a replacement changed the size of an image documents show, and can undo it", async () => {
    const user = userEvent.setup();
    const sheet = { id: "sheet", name: "forest.png", folder: null, size: 404, revision: 1, revisions: 1, mediaType: "image/png", width: 256, height: 256, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 0, canChange: true, usedBy: ["grove"] };
    state.files = [sheet];
    api.replaceFile.mockResolvedValue({ ...sheet, revision: 2, revisions: 2, version: 1, width: 512, sizeChange: { width: 256, height: 256, newWidth: 512, newHeight: 256, documents: [{ id: "grove", module: "acme.tilemap", type: "map", name: "Grove", folder: "f-son", location: "Sonnenbach" }] } });
    api.restoreFileRevision.mockResolvedValue({ ...sheet, revision: 3, revisions: 3, version: 2 });
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toContain("forest.png"));
    fireEvent.contextMenu(item(tree, "forest.png"));
    const picker = document.querySelector<HTMLInputElement>("input[data-replace-picker]");
    vi.spyOn(picker as HTMLInputElement, "click").mockImplementation(() => undefined);
    await user.click(await screen.findByRole("menuitem", { name: "Replace…" }));
    fireEvent.change(picker as HTMLInputElement, { target: { files: [new File([new Uint8Array([1])], "forest-wide.png", { type: "image/png" })] } });
    const dialog = await screen.findByRole("dialog", { name: "“forest.png” changed its size" });
    expect(within(dialog).getByText("It was 256 × 256 pixels and is 512 × 256 pixels now. Check the document that uses it; what it takes from the image may no longer fit.")).toBeTruthy();
    expect(document.activeElement?.textContent).toBe("Keep new image");
    await user.click(within(dialog).getByRole("button", { name: "Undo replacement" }));
    await waitFor(() => expect(api.restoreFileRevision).toHaveBeenCalledWith("p1", "sheet", 1, 1));
  });

  it("refuses a file's name for a new folder beside it", async () => {
    state.files = [{ id: "logo", name: "Art", folder: null, size: 10, revision: 1, revisions: 1, mediaType: "application/octet-stream", width: null, height: null, frames: null, durationMs: null, updatedAt: "2026-11-27T10:00:00Z", version: 0, canChange: true, usedBy: [] }];
    const user = userEvent.setup();
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toContain("Art"));
    await user.click(screen.getByRole("button", { name: "New folder" }));
    const field = await within(tree).findByRole("textbox", { name: "Folder name" });
    await user.type(field, "art");
    expect(screen.getByRole("alert").textContent).toBe("“art” already exists in this folder.");
  });

  it("keeps a turned-off module's document where it is, marked read only", async () => {
    const tree = await renderTree({ ...project, modules: ["acme.tilemap"] });
    const hero = item(tree, "Hero");
    expect(hero.textContent).toContain("read only");
    expect(document.getElementById(hero.getAttribute("aria-describedby") ?? "")?.textContent).toContain("Cast is turned off in this project");
    expect(within(hero).queryByRole("img", { name: /Unvoiced/ })).toBeNull();
  });

  it("shows the open document in My work even when it is not the person's work", async () => {
    state.activities = ["acme.tilemap:paint-maps"];
    const tree = await renderTree(project, "/projects/p1/documents/hero");
    await waitFor(() => expect(rowNames(tree)).toContain("Hero"));
    expect(item(tree, "Hero").getAttribute("aria-current")).toBe("page");
  });

  it("shows a folder the path bar asks for, opening the folders above it, also in My work", async () => {
    state.activities = ["acme.cast:manage-cast"];
    state.folders = [folder("f-son", "Sonnenbach"), folder("f-shared", "Shared"), folder("f-caves", "Caves", "f-son")];
    const tree = await renderTree();
    await waitFor(() => expect(rowNames(tree)).toEqual(["Shared", "Hero", "2 other documents"]));
    act(() => requestReveal("p1", "f-caves"));
    await waitFor(() => expect(document.activeElement).toBe(item(tree, "Caves")));
    expect(item(tree, "Sonnenbach").getAttribute("aria-expanded")).toBe("true");
  });

  it("shows a document a tab asks for, opening the folders on the way and focusing and selecting its row", async () => {
    const user = userEvent.setup();
    state.folders = [folder("f-son", "Sonnenbach"), folder("f-caves", "Caves", "f-son")];
    state.documents = [map({ id: "deep", name: "Deep", folder: "f-caves", location: "Sonnenbach › Caves" }), map({ id: "grove", name: "Grove" })];
    const tree = await renderTree();
    await user.click(screen.getByRole("button", { name: "Collapse all" }));
    await waitFor(() => expect(queryItem(tree, "Deep")).toBeNull());
    act(() => requestReveal("p1", "f-caves", "deep"));
    await waitFor(() => expect(document.activeElement).toBe(item(tree, "Deep")));
    expect(item(tree, "Sonnenbach").getAttribute("aria-expanded")).toBe("true");
    expect(item(tree, "Caves").getAttribute("aria-expanded")).toBe("true");
    expect(selectedNames(tree)).toEqual(["Deep"]);
    act(() => requestReveal("p1", null, "grove"));
    await waitFor(() => expect(document.activeElement).toBe(item(tree, "Grove")));
  });

  it("lists the project's places apart, the settings for its owner", async () => {
    await renderTree();
    const places = screen.getByRole("region", { name: "Project" });
    expect(within(places).getAllByRole("link").map((link) => link.textContent)).toEqual(["Modules", "Members", "Languages", "Export", "Roster", "Settings"]);
  });

  it("lists the suggestions first while agents' changes wait, with how many can be accepted", async () => {
    state.inbox = { status: "ready", suggestions: [{ status: "OPEN" }, { status: "OPEN" }, { status: "STALE" }] };
    try {
      await renderTree();
      const places = screen.getByRole("region", { name: "Project" });
      const link = within(places).getAllByRole("link")[0];
      expect(link?.getAttribute("href")).toBe("/projects/p1/suggestions");
      expect(link?.textContent).toBe("Suggestions22 waiting");
      expect(within(link as HTMLElement).getByText("2 waiting").className).toContain("sr-only");
    } finally {
      state.inbox = { status: "ready", suggestions: [] };
    }
  });

  it("marks a document that needs attention with its gravest problem, and lists the place while errors or warnings wait", async () => {
    state.problems = [
      { documentId: "cave", documentName: "Cave", severity: "warning" },
      { documentId: "cave", documentName: "Cave", severity: "error" },
      { documentId: "grove", documentName: "Grove", severity: "info" },
    ];
    try {
      const tree = await renderTree();
      expect(within(item(tree, "Cave")).getByRole("img", { name: "Needs attention: 1 error, 1 warning" })).toBeTruthy();
      // A note alone asks nothing urgent: no mark.
      expect(within(item(tree, "Grove")).queryByRole("img", { name: /Needs attention/ })).toBeNull();
      const places = screen.getByRole("region", { name: "Project" });
      const link = within(places).getAllByRole("link")[0];
      expect(link?.getAttribute("href")).toBe("/projects/p1/problems");
      expect(link?.textContent).toBe("Needs attention22 problems");
    } finally {
      state.problems = [];
    }
  });
});

/**
 * Reads which rows are selected, in the order shown.
 *
 * @param tree - the tree
 * @returns the names of the selected rows
 */
function selectedNames(tree: HTMLElement): string[] {
  // An open menu hides the tree from assistive technology; the selection is still read.
  return within(tree)
    .getAllByRole("treeitem", { hidden: true })
    .filter((row) => row.getAttribute("aria-selected") === "true")
    .map((row) => row.querySelector("[data-name]")?.textContent ?? "");
}

/**
 * Reads what the live region last said.
 *
 * @returns its text
 */
function spoken(): string {
  return document.querySelector("p.sr-only[aria-live='polite']")?.textContent ?? "";
}

/**
 * Answers a move of several as the server would: every entry in its new folder, one version on.
 *
 * @param _project - the project
 * @param moves - the moves
 * @returns the answer
 */
function movedAnswer(_project: string, moves: readonly { entry: string; id: string; version: number; folder: string | null }[]): Promise<unknown> {
  return Promise.resolve({
    moved: moves.map((move) => {
      const found = [...(state.documents as DocumentSummary[]), ...(state.folders as Folder[])].find((entry) => entry.id === move.id) as { name: string; folder?: string | null; parent?: string | null };
      return { entry: move.entry, id: move.id, folder: move.folder, from: found.folder ?? found.parent ?? null, name: found.name, version: move.version + 1 };
    }),
  });
}

describe("selecting several rows", () => {
  it("toggles rows with Ctrl+click, says the count, and marks the tree as multi-select", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    expect(tree.getAttribute("aria-multiselectable")).toBe("true");
    await user.click(item(tree, "Grove"));
    expect(selectedNames(tree)).toEqual(["Grove"]);
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Hero"));
    await user.keyboard("{/Control}");
    expect(selectedNames(tree)).toEqual(["Hero", "Grove"]);
    expect(spoken()).toBe("2 selected");
    expect(document.querySelector("[data-selection-bar]")?.textContent).toContain("2 selected");
    await user.keyboard("{Meta>}");
    await user.click(item(tree, "Grove"));
    await user.keyboard("{/Meta}");
    expect(selectedNames(tree)).toEqual(["Hero"]);
    expect(document.querySelector("[data-selection-bar]")).toBeNull();
  });

  it("selects a range in the order shown with Shift+click, without opening anything", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    await user.click(item(tree, "Hero"));
    await user.keyboard("{Shift>}");
    await user.click(item(tree, "Cave"));
    await user.keyboard("{/Shift}");
    expect(selectedNames(tree)).toEqual(["Hero", "Sonnenbach", "Caves", "Cave"]);
    expect(item(tree, "Cave").getAttribute("aria-current")).toBeNull();
    // A plain click selects one row again.
    await user.click(item(tree, "Shared"));
    expect(selectedNames(tree)).toEqual(["Shared"]);
    expect(spoken()).toBe("1 selected");
  });

  it("extends with Shift+Arrow, moves without changing it with Ctrl+Arrow, toggles with Ctrl+Space, selects all and clears", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    act(() => item(tree, "Hero").focus());
    await user.keyboard("{Shift>}{ArrowDown}{ArrowDown}{/Shift}");
    expect(selectedNames(tree)).toEqual(["Hero", "Sonnenbach", "Caves"]);
    expect(spoken()).toBe("3 selected");
    await user.keyboard("{Shift>}{ArrowUp}{/Shift}");
    expect(selectedNames(tree)).toEqual(["Hero", "Sonnenbach"]);
    await user.keyboard("{ArrowDown}{ArrowDown}");
    expect(selectedNames(tree)).toEqual(["Cave"]);
    await user.keyboard("{Control>}{ArrowDown}{/Control}");
    expect(document.activeElement).toBe(item(tree, "Grove"));
    expect(selectedNames(tree)).toEqual(["Cave"]);
    await user.keyboard("{Control>} {/Control}");
    expect(selectedNames(tree)).toEqual(["Cave", "Grove"]);
    await user.keyboard("{Control>}a{/Control}");
    expect(selectedNames(tree)).toEqual(["Shared", "Hero", "Sonnenbach", "Caves", "Cave", "Grove"]);
    expect(spoken()).toBe("6 selected");
    await user.keyboard("{Escape}");
    expect(selectedNames(tree)).toEqual([]);
    expect(spoken()).toBe("Selection cleared.");
    expect(document.activeElement).toBe(item(tree, "Grove"));
  });

  it("selects the document open in the editor", async () => {
    const tree = await renderTree(project, "/projects/p1/documents/cave");
    expect(selectedNames(tree)).toEqual(["Cave"]);
    expect(item(tree, "Cave").getAttribute("aria-current")).toBe("page");
  });

  it("cuts the selection and pastes it into a folder as one move, undone in one step", async () => {
    const user = userEvent.setup();
    api.moveEntries.mockImplementation(movedAnswer);
    const tree = await renderTree();
    await user.click(item(tree, "Hero"));
    await user.keyboard("{Control>}{ArrowDown}{ArrowDown}{ArrowDown}{ArrowDown} {/Control}");
    expect(selectedNames(tree)).toEqual(["Hero", "Grove"]);
    await user.keyboard("{Control>}x{/Control}");
    expect(document.querySelector("[data-cut-note]")?.textContent).toMatch(/^2 items are ready to move/);
    act(() => item(tree, "Sonnenbach").focus());
    await user.keyboard("{Control>}v{/Control}");
    await waitFor(() =>
      expect(api.moveEntries).toHaveBeenCalledWith("p1", [
        { entry: "document", id: "hero", version: 1, folder: "f-son" },
        { entry: "document", id: "grove", version: 1, folder: "f-son" },
      ]),
    );
    expect(api.changeDocument).not.toHaveBeenCalled();
    const toast = await vi.waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.message === "Moved 2 items to Sonnenbach.");
      expect(found).toBeTruthy();
      return found;
    }, patience(1_000));
    toast?.action?.run();
    await waitFor(() =>
      expect(api.moveEntries).toHaveBeenLastCalledWith("p1", [
        { entry: "document", id: "hero", version: 2, folder: "f-shared" },
        { entry: "document", id: "grove", version: 2, folder: null },
      ]),
    );
  });

  it("checks every entry before a move and names each problem, moving nothing", async () => {
    const user = userEvent.setup();
    state.documents = [...state.documents, map({ id: "cave-top", name: "cave" })];
    state.folders = [...(state.folders as Folder[]), folder("f-locked", "Locked", null, { canChange: false })];
    const tree = await renderTree();
    await user.click(item(tree, "Cave"));
    await user.keyboard("{Control>}{ArrowDown} {/Control}");
    expect(selectedNames(tree)).toEqual(["Cave", "cave"]);
    await user.keyboard("{Control>}x{/Control}");
    act(() => item(tree, "Shared").focus());
    await user.keyboard("{Control>}v{/Control}");
    expect(await screen.findAllByText("Two of the things you move are called “Cave”, and names in Shared must differ.")).toHaveLength(2);
    act(() => item(tree, "Locked").focus());
    await user.keyboard("{Control>}v{/Control}");
    expect(await screen.findAllByText("You cannot change Locked.")).toHaveLength(2);
    expect(api.moveEntries).not.toHaveBeenCalled();
  });

  it("names the entry the server refused in a move of several", async () => {
    const user = userEvent.setup();
    api.moveEntries.mockRejectedValue(new ApiError(409, "Name taken", "taken", "urn:parison:problem:name-taken", { entry: "document", id: "grove" }));
    const tree = await renderTree();
    await user.click(item(tree, "Grove"));
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Hero"));
    await user.keyboard("{/Control}");
    const dataTransfer = { effectAllowed: "", dropEffect: "", setData: vi.fn(), getData: vi.fn() };
    fireEvent.dragStart(item(tree, "Grove"), { dataTransfer });
    expect(spoken()).toBe("Moving 2 items. Drop them onto a folder.");
    expect(item(tree, "Hero").className).toContain("opacity-55");
    fireEvent.dragOver(item(tree, "Caves"), { dataTransfer });
    fireEvent.drop(item(tree, "Caves"), { dataTransfer });
    await waitFor(() => expect(api.moveEntries).toHaveBeenCalledWith("p1", [expect.objectContaining({ id: "grove", folder: "f-caves" }), expect.objectContaining({ id: "hero", folder: "f-caves" })]));
    expect(await screen.findByText(/^“Grove”: Something in that folder already has this name/)).toBeTruthy();
  });

  it("moves the selection through the Move to dialog", async () => {
    const user = userEvent.setup();
    api.moveEntries.mockImplementation(movedAnswer);
    const tree = await renderTree();
    await user.click(item(tree, "Caves"));
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Grove"));
    await user.keyboard("{/Control}");
    fireEvent.contextMenu(item(tree, "Grove"));
    await user.click(await screen.findByRole("menuitem", { name: "Move to…" }));
    const dialog = await screen.findByRole("dialog", { name: "Move 2 items" });
    expect((within(dialog).getByRole("radio", { name: /Caves/ }) as HTMLInputElement).disabled).toBe(true);
    await user.click(within(dialog).getByRole("radio", { name: /Shared/ }));
    await user.click(within(dialog).getByRole("button", { name: "Move here" }));
    await waitFor(() =>
      expect(api.moveEntries).toHaveBeenCalledWith("p1", [
        { entry: "folder", id: "f-caves", version: 1, folder: "f-shared" },
        { entry: "document", id: "grove", version: 1, folder: "f-shared" },
      ]),
    );
  });

  it("deletes folders, documents and files in one dialog with their counts, and undoes all of it", async () => {
    const user = userEvent.setup();
    state.files = [{ id: "logo", name: "Banner.png", folder: null, size: 18311, revision: 1, revisions: 1, mediaType: "application/octet-stream", width: null, height: null, frames: null, durationMs: null, updatedAt: "2026-11-27T10:00:00Z", version: 3, canChange: true, usedBy: [] }];
    api.getFolderContents.mockResolvedValue({ documents: 1, folders: 1, files: 0 });
    api.deleteEntries.mockResolvedValue({ deletion: "del-9", folders: 2, documents: 2, files: 1 });
    api.undoEntryDeletion.mockResolvedValue({ folders: 2, documents: 2, files: 1, renamed: 1, kept: 0 });
    const tree = await renderTree();
    await waitFor(() => expect(queryItem(tree, "Banner.png")).not.toBeNull());
    await user.click(item(tree, "Grove"));
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Cave"));
    await user.click(item(tree, "Banner.png"));
    await user.click(item(tree, "Sonnenbach"));
    await user.keyboard("{/Control}");
    act(() => item(tree, "Grove").focus());
    await user.keyboard("{Delete}");
    // Cave sits in Sonnenbach and goes with it, so it is not counted twice.
    const dialog = await screen.findByRole("dialog", { name: "Delete 3 items?" });
    expect(await within(dialog).findByText("This deletes “Grove”, “Banner.png”, and “Sonnenbach” with everything inside: 2 folders, 2 documents, and 1 file in all. You can undo this right after, from the notice that follows.")).toBeTruthy();
    expect(document.activeElement?.textContent).toBe("Cancel");
    await user.click(within(dialog).getByRole("button", { name: "Delete 3 items" }));
    await waitFor(() =>
      expect(api.deleteEntries).toHaveBeenCalledWith("p1", [
        { entry: "document", id: "grove", version: 1 },
        { entry: "file", id: "logo", version: 3 },
        { entry: "folder", id: "f-son", version: 1 },
      ], false),
    );
    const toast = await vi.waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.message === "Deleted 2 folders, 2 documents, and 1 file.");
      expect(found).toBeTruthy();
      return found;
    }, patience(1_000));
    toast?.action?.run();
    await waitFor(() => expect(api.undoEntryDeletion).toHaveBeenCalledWith("p1", "del-9"));
    await vi.waitFor(() =>
      expect(toastStore.getSnapshot().some((entry) => entry.message === "Back again: 2 folders, 2 documents, and 1 file. 1 item took a number so its name stays unique.")).toBe(true),
      patience(1_000),
    );
  });

  it("names who is built on a document before it goes, asks again about a newcomer, and tells what an undo took over", async () => {
    const user = userEvent.setup();
    const refusal = (...names: readonly string[]): ApiError =>
      new ApiError(409, "Document in use", "in use", DOCUMENT_IN_USE, {
        documents: [{ id: "cave", name: "Cave", module: "acme.tilemap", type: "map", others: false, holders: names.map((name) => ({ outcome: "KEEPS", document: { id: name.toLowerCase(), module: "acme.cast", type: "character", name, folder: null, location: "" } })) }],
      });
    api.deleteEntries.mockRejectedValueOnce(refusal("Mira")).mockRejectedValueOnce(refusal("Mira", "Tom")).mockResolvedValueOnce({ deletion: "del-8", folders: 0, documents: 1, files: 0 });
    api.undoEntryDeletion.mockResolvedValue({ folders: 0, documents: 1, files: 0, renamed: 0, kept: 1 });
    const tree = await renderTree();
    act(() => item(tree, "Cave").focus());
    await user.keyboard("{Delete}");
    await user.click(within(await screen.findByRole("alertdialog", { name: "Delete “Cave”?" })).getByRole("button", { name: /^Delete/ }));
    const first = await screen.findByRole("dialog", { name: "“Cave” is still in use" });
    expect(within(first).getByRole("button", { name: /Mira/ })).toBeTruthy();
    expect(toastStore.getSnapshot().some((toast) => toast.message === "Deleted “Cave”.")).toBe(false);
    await user.click(within(first).getByRole("button", { name: "Keep values and delete" }));
    const entry = [{ entry: "document", id: "cave", version: 1 }];
    await waitFor(() => expect(api.deleteEntries).toHaveBeenLastCalledWith("p1", entry, false, ["mira"]));
    const again = await screen.findByRole("dialog", { name: "“Cave” is still in use" });
    expect(await within(again).findByText(/The list changed since you last saw it/)).toBeTruthy();
    await user.click(within(again).getByRole("button", { name: "Keep values and delete" }));
    await waitFor(() => expect(api.deleteEntries).toHaveBeenLastCalledWith("p1", entry, false, ["mira", "tom"]));
    const toast = await vi.waitFor(() => {
      const found = toastStore.getSnapshot().find((each) => each.message === "Deleted “Cave”.");
      expect(found).toBeTruthy();
      return found;
    }, patience(1_000));
    toast?.action?.run();
    await vi.waitFor(() =>
      expect(toastStore.getSnapshot().some((each) => each.message === "“Cave” is back. 1 document was built on something deleted since, so what it was given is now its own.")).toBe(true),
      patience(1_000),
    );
  });

  it("keeps the document and returns to its row when the person decides against it", async () => {
    const user = userEvent.setup();
    api.deleteEntries.mockRejectedValueOnce(new ApiError(409, "Document in use", "in use", DOCUMENT_IN_USE, { documents: [{ id: "cave", name: "Cave", module: "acme.tilemap", type: "map", others: true, holders: [] }] }));
    const tree = await renderTree();
    act(() => item(tree, "Cave").focus());
    await user.keyboard("{Delete}");
    await user.click(within(await screen.findByRole("alertdialog", { name: "Delete “Cave”?" })).getByRole("button", { name: /^Delete/ }));
    await user.click(within(await screen.findByRole("dialog", { name: "“Cave” is still in use" })).getByRole("button", { name: "Do not delete" }));
    await waitFor(() => expect(document.activeElement?.textContent).toContain("Cave"));
    expect(api.deleteEntries).toHaveBeenCalledTimes(1);
  });

  it("deletes a folder once the person agreed to what becomes of those built on what it holds", async () => {
    const user = userEvent.setup();
    api.getFolderContents.mockResolvedValue({ documents: 1, folders: 1, files: 0 });
    api.deleteFolder.mockRejectedValueOnce(new ApiError(409, "Document in use", "in use", DOCUMENT_IN_USE, {
      documents: [{ id: "cave", name: "Cave", module: "acme.tilemap", type: "map", others: false, holders: [{ outcome: "KEEPS", document: { id: "mira", module: "acme.cast", type: "character", name: "Mira", folder: null, location: "" } }] }],
    }));
    api.deleteEntries.mockResolvedValueOnce({ deletion: "del-8", folders: 1, documents: 1, files: 0 });
    const tree = await renderTree();
    act(() => item(tree, "Sonnenbach").focus());
    await user.keyboard("{Delete}");
    const dialog = await screen.findByRole("dialog", { name: /Sonnenbach/ });
    await user.click(within(dialog).getByRole("radio", { name: /Delete everything/ }));
    await user.click(within(dialog).getByRole("button", { name: /^Delete/ }));
    await user.click(within(await screen.findByRole("dialog", { name: "“Cave” is still in use" })).getByRole("button", { name: "Keep values and delete" }));
    await waitFor(() => expect(api.deleteEntries).toHaveBeenCalledWith("p1", [{ entry: "folder", id: "f-son", version: 1 }], false, ["mira"]));
  });

  it("pins and unpins the selected documents together from a selected row's menu", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    await user.click(item(tree, "Grove"));
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Cave"));
    await user.click(item(tree, "Caves"));
    await user.keyboard("{/Control}");
    fireEvent.contextMenu(item(tree, "Cave"));
    await user.click(await screen.findByRole("menuitem", { name: "Pin 2 documents" }));
    expect(state.preferences["pins"]).toEqual(["grove", "cave"]);
    fireEvent.contextMenu(item(tree, "Cave"));
    expect(await screen.findByRole("menuitem", { name: /^Delete 3 items…/ })).toBeTruthy();
    await user.click(await screen.findByRole("menuitem", { name: "Unpin 2 documents" }));
    expect(state.preferences["pins"]).toEqual([]);
  });

  it("makes a row outside the selection the selection when its menu opens", async () => {
    const user = userEvent.setup();
    const tree = await renderTree();
    await user.click(item(tree, "Grove"));
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Cave"));
    await user.keyboard("{/Control}");
    fireEvent.contextMenu(item(tree, "Hero"));
    expect(await screen.findByRole("menuitem", { name: "Pin" })).toBeTruthy();
    await user.keyboard("{Escape}");
    expect(selectedNames(tree)).toEqual(["Hero"]);
  });

  it("offers a viewer no change of the selection, only pins", async () => {
    const user = userEvent.setup();
    const tree = await renderTree({ ...project, role: "VIEWER" });
    await user.click(item(tree, "Grove"));
    await user.keyboard("{Control>}");
    await user.click(item(tree, "Cave"));
    await user.keyboard("{/Control}");
    fireEvent.contextMenu(item(tree, "Cave"));
    expect(await screen.findByRole("menuitem", { name: "Pin 2 documents" })).toBeTruthy();
    expect(screen.queryByRole("menuitem", { name: "Move to…" })).toBeNull();
    expect(screen.queryByRole("menuitem", { name: /^Delete/ })).toBeNull();
  });
});

describe("a folder's lock", () => {
  const restrictedTree = (): void => {
    state.folders = [
      folder("f-son", "Sonnenbach", null, { viewRestricted: true }),
      folder("f-caves", "Caves", "f-son", { changeRestricted: true, canChange: false }),
      folder("f-shared", "Shared"),
    ];
  };

  /**
   * Reads the hint that shows, if any.
   *
   * @returns its text, or `null`
   */
  const hint = (): string | null => document.querySelector("[data-access-hint]")?.textContent ?? null;

  it("tells someone who may not read the rules only that access is limited and that they are included", async () => {
    const user = userEvent.setup();
    restrictedTree();
    const tree = await renderTree({ ...project, role: "EDITOR" });
    const lock = item(tree, "Caves").querySelector<HTMLElement>("[data-access-lock]");
    expect(lock).not.toBeNull();
    await user.click(lock as HTMLElement);
    await waitFor(() => expect(hint()).not.toBeNull());
    expect(hint()).toContain("Access is limited");
    expect(hint()).toContain("You can read it but not change it.");
    expect(hint()).toContain("“Sonnenbach” above limits it too.");
    expect(hint()).not.toMatch(/Localization|Mara|team/);
    expect(api.getFolderAccess).not.toHaveBeenCalled();
    // The tap did not open or close the folder, and a second tap closes the hint.
    expect(item(tree, "Sonnenbach").getAttribute("aria-expanded")).toBe("true");
    await user.click(lock as HTMLElement);
    await waitFor(() => expect(hint()).toBeNull());
    const row = item(tree, "Sonnenbach");
    expect(document.getElementById(row.getAttribute("aria-describedby") ?? "")?.textContent).toContain("You are among those who can see it.");
    expect(document.getElementById(row.getAttribute("aria-describedby") ?? "")?.textContent).toContain("You can change what is in it too.");
  });

  it("opens on keyboard focus, closes on Escape without moving the focus, and closes when the focus leaves", async () => {
    const user = userEvent.setup();
    restrictedTree();
    const tree = await renderTree({ ...project, role: "EDITOR" });
    act(() => item(tree, "Hero").focus());
    await user.keyboard("{ArrowDown}");
    expect(document.activeElement).toBe(item(tree, "Sonnenbach"));
    await waitFor(() => expect(hint()).toContain("You are among those who can see it."));
    await user.keyboard("{Escape}");
    await waitFor(() => expect(hint()).toBeNull());
    expect(document.activeElement).toBe(item(tree, "Sonnenbach"));
    expect(selectedNames(tree)).toEqual(["Sonnenbach"]);
    await user.keyboard("{ArrowDown}");
    await waitFor(() => expect(hint()).toContain("You can read it but not change it."));
    await user.keyboard("{ArrowDown}");
    await waitFor(() => expect(hint()).toBeNull());
  });

  it("does not open on a pointer focus of the row", async () => {
    const user = userEvent.setup();
    restrictedTree();
    const tree = await renderTree({ ...project, role: "EDITOR" });
    await user.click(item(tree, "Sonnenbach"));
    expect(hint()).toBeNull();
  });

  it("lists teams and people for owners and administrators, with the rules of the folders above named as such", async () => {
    const user = userEvent.setup();
    restrictedTree();
    const sonnenbach = state.folders[0] as Folder;
    const caves = state.folders[1] as Folder;
    api.getFolderAccess.mockImplementation((_project: string, id: string) =>
      Promise.resolve(
        id === "f-caves"
          ? {
              folder: caves,
              view: { restricted: false, teams: [], people: [] },
              change: { restricted: true, teams: [{ id: "t1", name: "Localization" }], people: [{ username: "mara", displayName: "Mara Lindqvist" }] },
              inherited: [sonnenbach],
            }
          : { folder: sonnenbach, view: { restricted: true, teams: [], people: [] }, change: { restricted: false, teams: [], people: [] }, inherited: [] },
      ),
    );
    const tree = await renderTree();
    await user.click(item(tree, "Caves").querySelector<HTMLElement>("[data-access-lock]") as HTMLElement);
    await waitFor(() => expect(hint()).toContain("Localization (team) and Mara Lindqvist"));
    expect(hint()).toContain("Who can see itEveryone in the project");
    await waitFor(() => expect(hint()).toContain("Limited from above too“Sonnenbach”Who can see itOnly owners and administrators"));
    expect(hint()).toContain("Owners and administrators always can.");
  });
});

describe("uploading files", () => {
  /**
   * Builds the answer of an upload.
   *
   * @param name - the file's name
   * @param folderId - the folder
   * @returns the file
   */
  function uploaded(name: string, folderId: string | null): unknown {
    return { id: `u-${name}`, name, folder: folderId, size: 4, revision: 1, revisions: 1, mediaType: "image/png", width: 2, height: 2, frames: 1, updatedAt: "2026-11-27T10:00:00Z", version: 0, canChange: true, usedBy: [] };
  }

  it("uploads files dropped from the system onto a folder into that folder, marking it while they rest there", async () => {
    api.uploadFiles.mockImplementation((_project: string, files: readonly File[], folderId: string | null) => Promise.resolve(files.map((file) => uploaded(file.name, folderId))));
    const tree = await renderTree();
    const files = [new File(["a"], "forest.png", { type: "image/png" }), new File(["b"], "cave.png", { type: "image/png" })];
    const dataTransfer = { types: ["Files"], files, dropEffect: "" };
    fireEvent.dragOver(item(tree, "Caves"), { dataTransfer });
    expect(item(tree, "Caves").className.split(" ")).toContain("ring-inset");
    expect(screen.getByText("Drop to upload into Caves")).toBeTruthy();
    fireEvent.drop(item(tree, "Caves"), { dataTransfer });

    await waitFor(() => expect(api.uploadFiles).toHaveBeenCalledTimes(1));
    expect(api.uploadFiles.mock.calls[0]?.slice(0, 3)).toEqual(["p1", files, "f-caves"]);
    await waitFor(() => expect(toastStore.getSnapshot().map((toast) => toast.message)).toContain("Uploaded 2 files to Caves."));
  });

  it("refuses a drop on a folder the person may not change, saying why, and uploads nothing", async () => {
    state.folders = [folder("f-son", "Sonnenbach", null, { canChange: false, changeRestricted: true })];
    const tree = await renderTree({ ...project, role: "EDITOR" });
    const dataTransfer = { types: ["Files"], files: [new File(["a"], "a.png")], dropEffect: "" };
    fireEvent.dragOver(item(tree, "Cave"), { dataTransfer });
    expect(item(tree, "Sonnenbach").className.split(" ")).not.toContain("ring-inset");
    expect(screen.getByText("You cannot add files to Sonnenbach")).toBeTruthy();
    fireEvent.drop(item(tree, "Cave"), { dataTransfer });
    expect(api.uploadFiles).not.toHaveBeenCalled();
  });

  it("uploads through the folder's menu without dragging, and names the refused file when the server refuses one", async () => {
    api.uploadFiles.mockRejectedValue(new ApiError(422, "Unprocessable", null, "urn:parison:problem:image-invalid", { file: "broken.png" }));
    const tree = await renderTree();
    fireEvent.contextMenu(item(tree, "Shared"));
    const command = await screen.findByRole("menuitem", { name: "Upload files here…" });
    const input = document.querySelector<HTMLInputElement>("input[data-upload-picker]");
    const click = vi.spyOn(input as HTMLInputElement, "click").mockImplementation(() => undefined);
    fireEvent.click(command);
    await waitFor(() => expect(click).toHaveBeenCalled());
    const picked = [new File(["a"], "ok.png"), new File(["b"], "broken.png")];
    fireEvent.change(input as HTMLInputElement, { target: { files: picked } });

    await waitFor(() => expect(api.uploadFiles).toHaveBeenCalledTimes(1));
    expect(api.uploadFiles.mock.calls[0]?.slice(0, 3)).toEqual(["p1", picked, "f-shared"]);
    await waitFor(() =>
      expect(toastStore.getSnapshot().map((toast) => toast.message)).toContain(
        "“broken.png” was not uploaded, so nothing was added. The image cannot be read. Save it again from the program that made it.",
      ),
    );
  });
});
