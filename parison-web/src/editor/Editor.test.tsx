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
 * Tests of what the tab menu's entries do to a project's editor: tabs close and their documents with them, the
 * nearest tab comes to the front, unsaved changes are asked about once, pinned tabs stay and are remembered, and a
 * document is shown in the explorer.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { MemoryRouter, Route, Routes, useParams } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import i18n from "@/i18n/i18n";
import type { FolderTree } from "@/api/folders";
import type { DocumentSummary, Project } from "@/api/types";

/** What the mocked server and document stores hold. */
const state = vi.hoisted(() => ({
  documents: [] as unknown[],
  dirty: new Set<string>(),
  saveResult: "saved" as string,
  flushed: [] as string[],
  reverted: [] as string[],
  closed: [] as string[],
  history: [] as string[],
}));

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
  modules: [],
};

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: () => Promise.resolve(project),
  getDocuments: () => Promise.resolve(state.documents),
  getModules: () => Promise.resolve([]),
}));
vi.mock("@/api/folders", async (original) => ({
  ...(await original<object>()),
  getFolders: (): Promise<FolderTree> =>
    Promise.resolve({
      folders: [{ id: "f-maps", parent: null, name: "Maps", version: 1, viewRestricted: false, changeRestricted: false, canChange: true }],
      canChange: true,
      limits: { maxDepth: 12, maxLength: 200, lifted: false, liftedAt: null, liftedBy: null },
    }),
}));
vi.mock("@/routes/project/places/ModulePlace", () => ({ useModulePlaces: () => ({ project: [], settings: [] }) }));
vi.mock("@/modules/bridge/host", () => ({ useDirtyDocuments: (ids: readonly string[]) => new Set(ids.filter((id) => state.dirty.has(id))) }));
vi.mock("@/modules/runtime/runtime", () => {
  const bridge = {
    knowsProject: () => true,
    setRole: () => undefined,
    latestResume: () => null,
    subscribeShortcuts: () => () => undefined,
    shortcuts: () => null,
  };
  /**
   * A document's store as the editor sees it.
   *
   * @param id - the document
   * @returns the store
   */
  const store = (id: string): unknown => ({
    documentId: id,
    subscribe: () => () => undefined,
    getSnapshot: () => ({
      handle: {
        saveState: { status: state.dirty.has(id) ? "pending" : "saved" },
        flush: () => {
          state.flushed.push(id);
          if (state.saveResult === "saved") {
            state.dirty.delete(id);
          }
          return Promise.resolve({ status: state.saveResult });
        },
        conflicts: [],
        held: {},
        revert: () => {
          state.reverted.push(id);
          state.dirty.delete(id);
          return Promise.resolve();
        },
        history: {
          canUndo: true,
          canRedo: true,
          undoLabel: id === "d1" ? "Paint stroke" : null,
          redoLabel: "Moved spawn point",
          // The third document's undo skips everything, so it does nothing.
          undo: () => (id === "d3" ? false : state.history.push(`undo ${id}`) > 0),
          redo: () => state.history.push(`redo ${id}`),
        },
      },
    }),
  });
  return {
    moduleRuntime: () => ({ bridge }),
    findDocument: (id: string) => (state.documents.some((document) => (document as DocumentSummary).id === id) ? store(id) : null),
    closeDocument: (id: string) => {
      state.closed.push(id);
      return Promise.resolve();
    },
    flushDocuments: () => undefined,
    registerDocumentOpener: () => () => undefined,
    registerPlaceOpener: () => () => undefined,
  };
});

const { ProjectEditor } = await import("@/editor/Editor");
const { subscribeReveal } = await import("@/editor/reveal");
const { UnsavedCloseDialog } = await import("@/editor/tabs/UnsavedCloseDialog");

/**
 * Builds a document summary.
 *
 * @param id - the id
 * @param name - the name
 * @param folder - the folder it sits in
 * @returns the summary
 */
function summary(id: string, name: string, folder: string | null = null): DocumentSummary {
  return {
    id,
    name,
    module: "acme.tilemap",
    type: "map",
    dataVersion: 1,
    updatedAt: "2026-11-27T10:00:00Z",
    updatedBy: null,
    version: 1,
    progress: [],
    work: [],
    folder,
    location: folder === null ? "" : "Maps",
  };
}

/**
 * The document screen in the editor's panel.
 *
 * @returns its heading
 */
function DocumentPane(): ReactElement {
  const { documentId } = useParams();
  return <h1 tabIndex={-1}>Document {documentId}</h1>;
}

/**
 * Renders the editor of the project with a document in front.
 *
 * @param at - the document in front
 * @returns the tab row once it shows the tabs
 */
async function renderEditor(at = "d1"): Promise<HTMLElement> {
  render(
    <MemoryRouter initialEntries={[`/projects/p1/documents/${at}`]}>
      <Routes>
        <Route path="/projects/:projectId" element={<ProjectEditor />}>
          <Route index element={<h1 tabIndex={-1}>Start</h1>} />
          <Route path="documents/:documentId" element={<DocumentPane />} />
        </Route>
      </Routes>
    </MemoryRouter>,
  );
  const row = await screen.findByRole("tablist");
  await within(row).findByRole("tab", { name: /Harbor/ });
  return row;
}

/**
 * The names of the tabs, in order.
 *
 * @returns the names
 */
function tabNames(): string[] {
  const row = screen.queryByRole("tablist", { hidden: true });
  // A question about unsaved changes hides the row from assistive technology meanwhile; the tabs are still there.
  return row === null ? [] : within(row).getAllByRole("tab", { hidden: true }).map((tab) => tab.querySelector(".truncate")?.textContent ?? "");
}

/**
 * Chooses an entry of a tab's menu.
 *
 * @param user - the user
 * @param tab - a pattern of the tab's name
 * @param label - the entry's label, exactly
 */
async function choose(user: ReturnType<typeof userEvent.setup>, tab: RegExp, label: string): Promise<void> {
  fireEvent.contextMenu(screen.getByRole("tab", { name: tab }));
  const menu = await screen.findByRole("menu");
  const item = within(menu).getAllByRole("menuitem").find((candidate) => candidate.firstElementChild?.firstElementChild?.textContent === label);
  if (item === undefined) {
    throw new Error(`No entry "${label}"`);
  }
  await user.click(item);
}

beforeEach(() => {
  window.localStorage.clear();
  window.localStorage.setItem("parison.tabs.p1", JSON.stringify(["d1", "d2", "d3"]));
  state.documents = [summary("d1", "Harbor"), summary("d2", "Forest", "f-maps"), summary("d3", "Caves")];
  state.dirty = new Set();
  state.saveResult = "saved";
  state.flushed = [];
  state.reverted = [];
  state.closed = [];
  state.history = [];
});

afterEach(() => {
  cleanup();
});

describe("the tab menu in the editor", () => {
  it("closes the others and their documents, and keeps the tab in front", async () => {
    const user = userEvent.setup();
    await renderEditor();
    await choose(user, /Harbor/, "Close others");
    await waitFor(() => expect(tabNames()).toEqual(["Harbor"]));
    expect(state.closed).toEqual(["d2", "d3"]);
    expect(screen.getByRole("heading", { name: "Document d1" })).toBeTruthy();
    expect(JSON.parse(window.localStorage.getItem("parison.tabs.p1") ?? "[]")).toEqual(["d1"]);
  });

  it("brings the nearest tab to the front when the one in front closes with its neighbors", async () => {
    const user = userEvent.setup();
    await renderEditor("d2");
    await choose(user, /Forest/, "Close to the left");
    await waitFor(() => expect(tabNames()).toEqual(["Forest", "Caves"]));
    await choose(user, /Caves/, "Close to the left");
    expect(await screen.findByRole("heading", { name: "Document d3" })).toBeTruthy();
    expect(tabNames()).toEqual(["Caves"]);
  });

  it("closes the saved tabs without asking, and leaves the unsaved one", async () => {
    const user = userEvent.setup();
    state.dirty.add("d2");
    await renderEditor();
    await choose(user, /Harbor/, "Close saved");
    await waitFor(() => expect(tabNames()).toEqual(["Forest"]));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(await screen.findByRole("heading", { name: "Document d2" })).toBeTruthy();
  });

  it("asks once before closing unsaved work, and Cancel keeps every tab", async () => {
    const user = userEvent.setup();
    state.dirty.add("d2");
    await renderEditor();
    await choose(user, /Harbor/, "Close all");
    const dialog = await screen.findByRole("dialog", { name: "Save “Forest” before closing?" });
    expect(within(within(dialog).getByRole("list", { name: "Documents with unsaved changes" })).getAllByRole("listitem").map((item) => item.textContent)).toEqual(["Forestunsaved changes"]);
    await waitFor(() => expect(document.activeElement).toBe(within(dialog).getByRole("button", { name: "Save and close" })));
    await user.click(within(dialog).getByRole("button", { name: "Cancel" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(tabNames()).toEqual(["Harbor", "Forest", "Caves"]);
    expect(state.closed).toEqual([]);
    expect(state.flushed).toEqual([]);
  });

  it("saves and closes every tab when the save goes through, and the focus lands on the start", async () => {
    const user = userEvent.setup();
    state.dirty.add("d2");
    await renderEditor();
    await choose(user, /Harbor/, "Close all");
    const dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Save and close" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(state.flushed).toEqual(["d2"]);
    expect(tabNames()).toEqual([]);
    expect(state.closed.toSorted()).toEqual(["d1", "d2", "d3"]);
    const start = await screen.findByRole("heading", { name: "Start" });
    await waitFor(() => expect(document.activeElement).toBe(start));
  });

  it("keeps a document whose save fails open and says so; discarding its changes closes it", async () => {
    const user = userEvent.setup();
    state.dirty.add("d2");
    state.saveResult = "failed";
    await renderEditor();
    await choose(user, /Harbor/, "Close all");
    let dialog = await screen.findByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Save and close" }));
    expect(await within(dialog).findByRole("alert")).toHaveProperty("textContent", "“Forest” could not be saved and stays open. Try again, discard its changes, or cancel.");
    expect(tabNames()).toEqual(["Forest"]);
    expect(state.closed.toSorted()).toEqual(["d1", "d3"]);
    dialog = screen.getByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Discard changes" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(state.reverted).toEqual(["d2"]);
    expect(tabNames()).toEqual([]);
  });

  it("asks before Alt+W closes the tab in front with unsaved changes", async () => {
    const user = userEvent.setup();
    state.dirty.add("d1");
    await renderEditor();
    fireEvent.keyDown(document.body, { key: "w", code: "KeyW", altKey: true });
    const dialog = await screen.findByRole("dialog", { name: "Save “Harbor” before closing?" });
    await user.click(within(dialog).getByRole("button", { name: "Discard changes" }));
    await waitFor(() => expect(tabNames()).toEqual(["Forest", "Caves"]));
    expect(await screen.findByRole("heading", { name: "Document d2" })).toBeTruthy();
  });

  it("puts a pinned tab first, remembers it, and keeps it through Close all but pinned", async () => {
    const user = userEvent.setup();
    await renderEditor();
    await choose(user, /Caves/, "Pin tab");
    await waitFor(() => expect(tabNames()).toEqual(["Caves", "Harbor", "Forest"]));
    expect(JSON.parse(window.localStorage.getItem("parison.pinnedTabs.p1") ?? "[]")).toEqual(["d3"]);
    expect(screen.getByRole("tab", { name: /Caves.*pinned/ })).toBeTruthy();
    await choose(user, /Harbor/, "Close all but pinned");
    await waitFor(() => expect(tabNames()).toEqual(["Caves"]));
    expect(await screen.findByRole("heading", { name: "Document d3" })).toBeTruthy();
    await choose(user, /Caves/, "Unpin tab");
    await waitFor(() => expect(window.localStorage.getItem("parison.pinnedTabs.p1")).toBeNull());
  });

  it("shows a document in the explorer: it comes to the front and its row in its folder is asked for", async () => {
    const user = userEvent.setup();
    const requests: unknown[] = [];
    const stop = subscribeReveal((request) => requests.push(request));
    try {
      await renderEditor();
      await choose(user, /Forest/, "Show in explorer");
      expect(requests).toEqual([{ projectId: "p1", folderId: "f-maps", documentId: "d2" }]);
      expect(await screen.findByRole("heading", { name: "Document d2" })).toBeTruthy();
    } finally {
      stop();
    }
  });

  it("copies a document's folder path from the project's folders", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn(() => Promise.resolve());
    const clipboard = vi.spyOn(navigator, "clipboard", "get").mockReturnValue({ writeText } as unknown as Clipboard);
    try {
      await renderEditor();
      await act(async () => {
        await new Promise((resolve) => setTimeout(resolve, 0));
      });
      await choose(user, /Forest/, "Copy folder path");
      await waitFor(() => expect(writeText).toHaveBeenCalledWith("Maps"));
    } finally {
      clipboard.mockRestore();
    }
  });
});

describe("the question about unsaved changes", () => {
  it("answers itself with saving once the changes reached the server while it was open", () => {
    const onSave = vi.fn();
    /**
     * The question with one document.
     *
     * @param props - the document's mark
     * @returns the question
     */
    const Question = ({ mark }: { readonly mark: "unsaved" | null }): ReactElement => (
      <UnsavedCloseDialog
        documents={[{ id: "d2", name: "Forest", mark }]}
        open
        busy={false}
        failed={0}
        onSave={onSave}
        onDiscard={() => undefined}
        onCancel={() => undefined}
        returnFocus={() => null}
      />
    );
    const { rerender } = render(<Question mark="unsaved" />);
    expect(screen.getByRole("dialog", { name: "Save “Forest” before closing?" })).toBeTruthy();
    expect(onSave).not.toHaveBeenCalled();
    rerender(<Question mark={null} />);
    expect(onSave).toHaveBeenCalledTimes(1);
  });

  it("names one document in every language, and counts several", async () => {
    /**
     * The question with the given documents.
     *
     * @param props - the names
     * @returns the question
     */
    const Question = ({ names }: { readonly names: readonly string[] }): ReactElement => (
      <UnsavedCloseDialog
        documents={names.map((name) => ({ id: name, name, mark: "unsaved" as const }))}
        open
        busy={false}
        failed={0}
        onSave={() => undefined}
        onDiscard={() => undefined}
        onCancel={() => undefined}
        returnFocus={() => null}
      />
    );
    try {
      const { rerender } = render(<Question names={["Forest", "Caves"]} />);
      expect(screen.getByRole("dialog", { name: "Save 2 documents before closing?" })).toBeTruthy();
      await act(async () => {
        await i18n.changeLanguage("ja");
      });
      rerender(<Question names={["Forest"]} />);
      expect(screen.getByRole("dialog", { name: "閉じる前に「Forest」を保存しますか？" })).toBeTruthy();
    } finally {
      await act(async () => {
        await i18n.changeLanguage("en");
      });
    }
  });
});

describe("undoing in the editor", () => {
  it("says what an undo or a redo acted on by the change's label, and only that it happened for a change without one", async () => {
    await renderEditor();
    const pane = await screen.findByRole("heading", { name: "Document d1" });
    fireEvent.keyDown(pane, { key: "z", ctrlKey: true });
    expect(state.history).toEqual(["undo d1"]);
    expect(screen.getByText("Undone: Paint stroke")).toBeTruthy();
    fireEvent.keyDown(pane, { key: "y", ctrlKey: true });
    expect(state.history).toEqual(["undo d1", "redo d1"]);
    expect(screen.getByText("Redone: Moved spawn point")).toBeTruthy();
    cleanup();

    await renderEditor("d2");
    fireEvent.keyDown(await screen.findByRole("heading", { name: "Document d2" }), { key: "z", ctrlKey: true });
    expect(screen.getByText("Undone")).toBeTruthy();
    cleanup();

    await renderEditor("d3");
    fireEvent.keyDown(await screen.findByRole("heading", { name: "Document d3" }), { key: "z", ctrlKey: true });
    expect(screen.queryByText("Undone")).toBeNull();
  });
});
