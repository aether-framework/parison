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
 * Tests of bringing files into a new project with a fake server that plans as the real one does for a small layout:
 * the conflict that waits for a choice, the unknown file kept by a tick, the name taken from the zipped folder, the
 * import, and a Parison archive steered to the archive import.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { LayoutItem, LayoutPreview } from "@/api/importFiles";
import type { ImportNote, ModuleInfo } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { ImportFilesScreen, type ImportFilesState } from "@/onboarding/ImportFiles";

const api = vi.hoisted(() => ({
  calls: [] as string[],
  archive: false,
  deep: false,
  notes: [] as ImportNote[],
  hold: null as Promise<void> | null,
}));

/** The claim keys of the fake modules. */
const TABLE = "core.translation:table:csv";
const CAST = "acme.npc:cast:csv";

/**
 * Plans the fake layout with the person's choices, as the server would.
 *
 * @param choices - the choices by path
 * @returns the preview
 */
function plan(choices: Readonly<Record<string, string>>): LayoutPreview {
  const lines = choices["lines.csv"] ?? null;
  const logo = choices["Art/logo.png"] ?? "skip";
  const items: LayoutItem[] = [
    { path: "Art/logo.png", directory: false, size: 4, folder: "Art", name: "logo.png", claims: [], choice: logo, status: "unknown", problem: null },
    {
      path: "Sonnenbach/Signposts.csv", directory: false, size: 20, folder: "Sonnenbach", name: "Signposts",
      claims: [{ key: TABLE, module: "core.translation", type: "table", format: "csv" }], choice: TABLE, status: "recognized", problem: null,
    },
    {
      path: "lines.csv", directory: false, size: 30, folder: "", name: "lines",
      claims: [{ key: CAST, module: "acme.npc", type: "cast", format: "csv" }, { key: TABLE, module: "core.translation", type: "table", format: "csv" }],
      choice: lines, status: lines === null ? "conflict" : "recognized", problem: null,
    },
  ];
  return {
    kind: api.archive ? "parison-archive" : "layout",
    suggestedName: "starely",
    folders: logo === "keep" ? ["Art", "Sonnenbach"] : ["Sonnenbach"],
    items,
    skipped: [],
    systemFiles: 2,
    problem: api.deep ? "The archive has 1 place beyond the limits on exported paths" : null,
    problemType: api.deep ? "urn:parison:problem:path-limit" : null,
    problemPlaces: api.deep ? [{ path: "a/b/c/d/e/f/g/h/i/j/k/l/m", kind: "too-deep", value: 13, limit: 12 }] : [],
    counts: { documents: lines === null ? 1 : 2, kept: logo === "keep" ? 1 : 0, skipped: logo === "keep" ? 0 : 1, conflicts: lines === null ? 1 : 0 },
  };
}

vi.mock("@/api/importFiles", async (original) => ({
  ...(await original<object>()),
  previewFiles: (_files: Blob, choices: Readonly<Record<string, string>>) => {
    api.calls.push(`preview ${JSON.stringify(choices)}`);
    return Promise.resolve(plan(choices));
  },
  importFiles: (_files: Blob, choices: Readonly<Record<string, string>>, name: string) => {
    api.calls.push(`import ${name} ${JSON.stringify(choices)}`);
    return Promise.resolve({ id: "p5", name, documents: 2, folders: 1, keptFiles: 1, notes: api.notes });
  },
}));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve([module("core.translation", "Translation", "table", "Translation table"), module("acme.npc", "Characters", "cast", "Cast")]),
  importProject: (file: File) => {
    api.calls.push(`archive ${file.name}`);
    const result = { id: "p7", name: "Starfall", documents: 2, notes: api.notes };
    return api.hold === null ? Promise.resolve(result) : api.hold.then(() => result);
  },
}));

/**
 * Builds a module with one document type and a CSV format.
 *
 * @param id - the module id
 * @param name - its name
 * @param type - its document type
 * @param typeLabel - the type's name
 * @returns the module
 */
function module(id: string, name: string, type: string, typeLabel: string): ModuleInfo {
  return {
    file: `${id}.jar`,
    state: "ACTIVE",
    id,
    displayName: name,
    documents: [{ name: type, dataVersion: 1, formats: ["csv"], displayName: { text: typeLabel, translations: {} },
      formatDetails: [{ name: "csv", displayName: { text: "CSV (one table)", translations: {} }, description: null }] }],
  } as unknown as ModuleInfo;
}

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
 * Renders the screen with a ZIP already chosen.
 */
function show(): void {
  const state: ImportFilesState = { file: new File([new Uint8Array([80, 75, 5, 6])], "starely.zip", { type: "application/zip" }) };
  const router = createMemoryRouter(
    [
      { path: "/new-project/files", element: <ImportFilesScreen /> },
      { path: "/projects/:projectId", element: <Landed /> },
    ],
    { initialEntries: [{ pathname: "/new-project/files", state }] },
  );
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  api.calls = [];
  api.archive = false;
  api.deep = false;
  api.notes = [];
  api.hold = null;
});

afterEach(() => {
  cleanup();
  clearResources();
});

describe("bringing files into a new project", () => {
  it("asks first about the file two areas can read and creates nothing until it is chosen", async () => {
    show();

    expect(await screen.findByRole("heading", { name: "Who takes these?" })).toBeTruthy();
    expect((screen.getByLabelText("Project name") as HTMLInputElement).value).toBe("starely");
    expect(screen.getByText("1 document comes in. 1 folder appears. 1 is left out.")).toBeTruthy();
    expect((screen.getByRole("button", { name: "Create project" }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText("2 files your system added on their own were left out.")).toBeTruthy();
  });

  it("takes the chosen area, keeps the ticked file, and creates the project with those choices", async () => {
    const user = userEvent.setup();
    show();

    await user.click(await screen.findByRole("combobox", { name: "What becomes of lines" }));
    await user.click(await screen.findByRole("option", { name: "Cast, CSV (one table)" }));
    await waitFor(() => expect(screen.queryByRole("heading", { name: "Who takes these?" })).toBeNull());
    await user.click(screen.getByRole("checkbox", { name: "Keep logo.png as it is" }));
    await waitFor(() => expect((screen.getByRole("checkbox", { name: "Keep logo.png as it is" }) as HTMLElement).getAttribute("aria-checked")).toBe("true"));
    await user.click(screen.getByRole("button", { name: "Create project" }));

    expect(await screen.findByText("Landed on /projects/p5")).toBeTruthy();
    expect(api.calls.at(-1)).toBe(`import starely {"lines.csv":"${CAST}","Art/logo.png":"keep"}`);
    expect(toastStore.getSnapshot().some((toast) => toast.message === "starely is ready")).toBe(true);
  });

  it("offers a Parison archive to the archive import", async () => {
    api.archive = true;
    const user = userEvent.setup();
    show();

    await user.click(await screen.findByRole("button", { name: "Import the archive" }));

    expect(await screen.findByText("Landed on /projects/p7")).toBeTruthy();
    expect(api.calls).toContain("archive starely.zip");
  });

  it("says what the import of an archive changed before the project opens", async () => {
    api.archive = true;
    api.notes = [{ kind: "restriction-dropped", text: "The folder \"Secret\" was restricted …", path: "Secret", entry: null, name: null, renamed: null, teams: [], people: [] }];
    const user = userEvent.setup();
    show();

    await user.click(await screen.findByRole("button", { name: "Import the archive" }));

    expect(await screen.findByRole("heading", { name: "Starfall is ready" })).toBeTruthy();
    expect(screen.getByText(/The folder “Secret” was restricted in the project it came from/)).toBeTruthy();
    expect(screen.queryByText(/as the preview showed/)).toBeNull();
    await user.click(screen.getByRole("button", { name: "Open the project" }));
    expect(await screen.findByText("Landed on /projects/p7")).toBeTruthy();
  });

  it("offers no way back while an archive is being imported", async () => {
    api.archive = true;
    let arrive = (): void => undefined;
    api.hold = new Promise((resolve) => (arrive = resolve));
    const user = userEvent.setup();
    show();

    const back = (await screen.findByRole("button", { name: "Back" })) as HTMLButtonElement;
    expect(back.disabled).toBe(false);
    await user.click(screen.getByRole("button", { name: "Import the archive" }));
    expect(back.disabled).toBe(true);
    await user.click(back);
    expect(screen.getByRole("button", { name: "Import the archive" })).toBeTruthy();

    arrive();
    expect(await screen.findByText("Landed on /projects/p7")).toBeTruthy();
  });

  it("says in the reader's words what the import changed before the project opens", async () => {
    api.notes = [{ kind: "numbered", text: "The archive has two entries named \"lines\"…", path: "Sonnenbach", entry: "document", name: "lines", renamed: "lines (2)", teams: [], people: [] }];
    const user = userEvent.setup();
    show();

    await user.click(await screen.findByRole("combobox", { name: "What becomes of lines" }));
    await user.click(await screen.findByRole("option", { name: "Cast, CSV (one table)" }));
    await waitFor(() => expect(screen.queryByRole("heading", { name: "Who takes these?" })).toBeNull());
    await user.click(screen.getByRole("button", { name: "Create project" }));

    expect(await screen.findByText("Two documents were named “lines” in “Sonnenbach”; the one that came later is now called “lines (2)”.")).toBeTruthy();
    expect(screen.queryByText(/The archive has two entries/)).toBeNull();
    // What the preview said it leaves out is said once more.
    expect(screen.getByText("1 file was left out, as the preview showed.")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Open the project" }));
    expect(await screen.findByText("Landed on /projects/p5")).toBeTruthy();
  });

  it("lists each place beyond the path limits with the limit it breaks", async () => {
    api.deep = true;
    show();

    expect(await screen.findByText("a/b/c/d/e/f/g/h/i/j/k/l/m")).toBeTruthy();
    expect(screen.getByText("13 folders deep; at most 12")).toBeTruthy();
    expect(screen.getByText("Some paths would not unpack on Windows")).toBeTruthy();
    expect(screen.queryByText(/beyond the limits on exported paths/)).toBeNull();
  });
});
