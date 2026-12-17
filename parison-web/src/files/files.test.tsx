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
 * Tests of the shell's work with files: a file's tab with its zoom, revisions, comparison and restore; the picker a
 * module opens, through the shell's side of the SDK; and the zoom arithmetic.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { toastStore } from "@parison/ui/shell";
import { MemoryRouter, Outlet, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { downloadName, type ProjectFile } from "@/api/files";
import type { Folder } from "@/api/folders";
import type { Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";

const state = vi.hoisted(() => ({
  files: [] as unknown[],
  folders: [] as unknown[],
  revisions: [] as unknown[],
}));

const api = vi.hoisted(() => ({
  restoreFileRevision: vi.fn(),
  replaceFile: vi.fn(),
  getFileUses: vi.fn(),
  uploadFiles: vi.fn(),
}));

vi.mock("@/api/files", async (original) => ({
  ...(await original<object>()),
  getFiles: () => Promise.resolve(state.files),
  getFileRevisions: () => Promise.resolve(state.revisions),
  getFileUses: api.getFileUses,
  restoreFileRevision: api.restoreFileRevision,
  replaceFile: api.replaceFile,
  uploadFiles: api.uploadFiles,
}));
vi.mock("@/api/folders", async (original) => ({
  ...(await original<object>()),
  getFolders: () => Promise.resolve({ folders: state.folders, canChange: true, limits: { maxDepth: 12, maxLength: 200, lifted: false, liftedAt: null, liftedBy: null } }),
}));

const { FileScreen } = await import("@/files/FileScreen");
const { FileTasksHost } = await import("@/files/FileTasksHost");
const { fitZoom, nextZoom } = await import("@/files/ImageStage");
const { createShellAssets } = await import("@/modules/bridge/assets");

const project = { id: "p1", name: "Starely", role: "EDITOR" } as Project;

/**
 * Builds a file.
 *
 * @param fields - what differs
 * @returns the file
 */
function file(fields: Partial<ProjectFile> & Pick<ProjectFile, "id" | "name">): ProjectFile {
  return {
    folder: null,
    revision: 1,
    revisions: 1,
    size: 2048,
    mediaType: "image/png",
    width: 32,
    height: 16,
    frames: 1,
    durationMs: null,
    updatedAt: "2026-11-27T10:00:00Z",
    version: 3,
    canChange: true,
    usedBy: [],
    ...fields,
  };
}

/**
 * Builds a revision.
 *
 * @param number - its number
 * @param current - whether it is current
 * @param width - its width
 * @returns the revision
 */
function revision(number: number, current: boolean, width = 32): unknown {
  return {
    number,
    current,
    size: 2048,
    mediaType: "image/png",
    width,
    height: 16,
    frames: 1,
    durationMs: null,
    originalName: `sheet-${number}.png`,
    createdAt: "2026-11-27T10:00:00Z",
    createdBy: { username: "mira", displayName: "Mira" },
  };
}

/**
 * Renders a file's tab at its address.
 *
 * @param path - the address
 */
function renderFile(path: string): void {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route element={<Outlet context={project} />}>
          <Route path="/projects/:projectId/files/:fileId" element={<FileScreen />} />
          <Route path="/projects/:projectId/documents/:documentId" element={<p>document open</p>} />
        </Route>
      </Routes>
      <FileTasksHost />
    </MemoryRouter>,
  );
}

beforeEach(() => {
  state.files = [];
  state.folders = [{ id: "f-art", parent: null, name: "Art", version: 1, viewRestricted: false, changeRestricted: false, canChange: true } satisfies Folder];
  state.revisions = [];
  for (const mock of Object.values(api)) {
    mock.mockReset();
  }
  api.getFileUses.mockResolvedValue({ inUse: true, documents: [{ id: "m1", module: "core.map", type: "map", name: "Harbor", folder: null, location: "" }], inTrash: false });
});

afterEach(() => {
  cleanup();
  invalidate("");
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
});

describe("zoom", () => {
  it("fits a large image below 1 and enlarges a small one by a whole factor, up to 16", () => {
    expect(fitZoom(2048, 1024, 800, 600)).toBe(0.390625);
    expect(fitZoom(16, 16, 400, 300)).toBe(16);
    expect(fitZoom(100, 100, 250, 230)).toBe(2);
    expect(fitZoom(16, 16, 0, 0)).toBe(1);
  });

  it("steps through the zoom levels and stops at the ends", () => {
    expect(nextZoom(1, 1)).toBe(2);
    expect(nextZoom(0.390625, 1)).toBe(0.5);
    expect(nextZoom(0.390625, -1)).toBe(0.25);
    expect(nextZoom(32, 1)).toBe(32);
    expect(nextZoom(0.125, -1)).toBe(0.125);
  });
});

describe("the name a revision is saved under", () => {
  it("gets the ending of what the revision is, and keeps every usual ending of a sound", () => {
    expect(downloadName("waltz.wav", "audio/ogg")).toBe("waltz.ogg");
    expect(downloadName("waltz.opus", "audio/ogg")).toBe("waltz.opus");
    expect(downloadName("photo.jpeg", "image/jpeg")).toBe("photo.jpeg");
    expect(downloadName("waltz", "audio/mpeg")).toBe("waltz.mp3");
  });
});

describe("a file's tab", () => {
  it("shows an image with its details, zooms from the keyboard with sharp pixels, and lists where it is used", async () => {
    state.files = [file({ id: "sheet", name: "forest.png", folder: "f-art" })];
    state.revisions = [revision(1, true)];
    renderFile("/projects/p1/files/sheet");

    const stage = await screen.findByRole("group", { name: /^forest\.png at / });
    const image = within(stage).getByRole("img", { name: "Revision 1, current" });
    expect(screen.getByRole("heading", { name: "forest.png" })).toBeTruthy();
    const details = screen.getByRole("heading", { name: "Details" }).parentElement as HTMLElement;
    expect(within(details).getByText("Art")).toBeTruthy();
    expect(within(details).getByText("32 × 16 pixels")).toBeTruthy();
    expect(within(details).getByText("PNG image")).toBeTruthy();

    act(() => stage.focus());
    fireEvent.keyDown(stage, { key: "1" });
    expect(image.style.width).toBe("32px");
    expect(image.style.imageRendering).toBe("auto");
    fireEvent.keyDown(stage, { key: "+" });
    expect(image.style.width).toBe("64px");
    expect(image.style.imageRendering).toBe("pixelated");

    expect(await screen.findByRole("button", { name: /Harbor/ })).toBeTruthy();
  });

  it("compares two revisions side by side and under a swipe that the keyboard moves", async () => {
    const user = userEvent.setup();
    state.files = [file({ id: "sheet", name: "forest.png", revision: 2, revisions: 2, width: 48 })];
    state.revisions = [revision(2, true, 48), revision(1, false)];
    renderFile("/projects/p1/files/sheet");

    await user.click(await screen.findByRole("button", { name: "Compare revision 1 with the current one" }));
    const stage = screen.getByRole("group", { name: /^forest\.png at / });
    expect(within(stage).getAllByRole("img").map((image) => image.getAttribute("alt"))).toEqual(["Revision 1", "Revision 2, current"]);
    expect(within(stage).getByText("Revision 1")).toBeTruthy();

    await user.click(screen.getByRole("button", { name: "Swipe", pressed: false }));
    const slider = screen.getByRole("slider", { name: "Swipe between the revisions" });
    expect(slider.getAttribute("aria-valuetext")).toBe("50 % Revision 1, the rest Revision 2, current");
    fireEvent.change(slider, { target: { value: "20" } });
    expect(slider.getAttribute("aria-valuetext")).toBe("20 % Revision 1, the rest Revision 2, current");

    await user.click(screen.getByRole("button", { name: "End comparison" }));
    expect(within(screen.getByRole("group", { name: /^forest\.png at / })).getAllByRole("img")).toHaveLength(1);
  });

  it("makes an earlier revision current again and offers to take it back when used images change size", async () => {
    const user = userEvent.setup();
    state.files = [file({ id: "sheet", name: "forest.png", revision: 2, revisions: 2, width: 48 })];
    state.revisions = [revision(2, true, 48), revision(1, false)];
    const restored = file({ id: "sheet", name: "forest.png", revision: 3, revisions: 3, version: 4 });
    api.restoreFileRevision.mockResolvedValueOnce({
      ...restored,
      sizeChange: { width: 48, height: 16, newWidth: 32, newHeight: 16, documents: [{ id: "m1", module: "core.map", type: "map", name: "Harbor", folder: null, location: "" }] },
    });
    api.restoreFileRevision.mockResolvedValueOnce(file({ id: "sheet", name: "forest.png", revision: 4, revisions: 4 }));
    renderFile("/projects/p1/files/sheet");

    await user.click(await screen.findByRole("button", { name: "Make revision 1 current" }));
    const dialog = await screen.findByRole("dialog", { name: "Revision 1 has another size" });
    expect(toastStore.getSnapshot()).toEqual([]);
    await user.click(within(dialog).getByRole("button", { name: "Go back to revision 2" }));

    await waitFor(() => expect(api.restoreFileRevision).toHaveBeenCalledTimes(2));
    expect(api.restoreFileRevision.mock.calls).toEqual([
      ["p1", "sheet", 1, 3],
      ["p1", "sheet", 2, 4],
    ]);
  });

  it("offers a file that is no image for download, and says a missing or hidden file does not exist", async () => {
    state.files = [file({ id: "notes", name: "notes.svg", mediaType: "application/octet-stream", width: null, height: null, frames: null })];
    state.revisions = [revision(1, true)];
    renderFile("/projects/p1/files/notes");
    expect(await screen.findByText("SVG files are offered as downloads. Parison keeps them with their revisions and exports them as they are.")).toBeTruthy();
    expect(screen.getAllByRole("link", { name: "Download" })[0]?.getAttribute("href")).toBe("/api/v1/projects/p1/assets/notes/revisions/1/content");
    cleanup();

    renderFile("/projects/p1/files/hidden");
    expect(await screen.findByText("This file does not exist, or you cannot see it.")).toBeTruthy();
  });

  it("plays a sound where it stands, an earlier revision too, and tells its length", async () => {
    const user = userEvent.setup();
    const sound = { mediaType: "audio/ogg", width: null, height: null, frames: null };
    state.files = [file({ id: "waltz", name: "waltz.ogg", revision: 2, revisions: 2, ...sound, durationMs: 92_000 })];
    state.revisions = [
      { ...(revision(2, true) as object), ...sound, durationMs: 92_000 },
      { ...(revision(1, false) as object), ...sound, durationMs: 8_000 },
    ];
    renderFile("/projects/p1/files/waltz");
    const stage = await screen.findByRole("region", { name: "Sound" });
    expect(within(stage).getByText("0:00 / 1:32")).toBeTruthy();
    expect(document.querySelector("audio")?.getAttribute("src")).toBe("/api/v1/projects/p1/assets/waltz/revisions/2/content");
    const details = screen.getByRole("heading", { name: "Details" }).parentElement as HTMLElement;
    expect(within(details).getByText("1:32")).toBeTruthy();
    expect(within(details).getByText("Sound (Ogg)")).toBeTruthy();

    await user.click(await screen.findByRole("button", { name: "Show Revision 1" }));
    expect(within(stage).getByText("Showing revision 1 of 2.")).toBeTruthy();
    expect(within(stage).getByText("0:00 / 0:08")).toBeTruthy();
    expect(document.querySelector("audio")?.getAttribute("src")).toBe("/api/v1/projects/p1/assets/waltz/revisions/1/content");
  });
});

describe("the picker a module opens", () => {
  it("offers sounds with their length when the module asks for one, and keeps images visible but unchoosable", async () => {
    const user = userEvent.setup();
    state.files = [file({ id: "logo", name: "logo.png" }), file({ id: "waltz", name: "waltz.ogg", mediaType: "audio/ogg", width: null, height: null, frames: null, durationMs: 92_000 })];
    const assets = createShellAssets();
    renderFile("/projects/p1/files/logo");
    let picked: Promise<unknown> = Promise.resolve();
    act(() => {
      picked = assets.pick("p1", { kind: "sound" }, "acme.songs");
    });
    const dialog = await screen.findByRole("dialog", { name: "Choose a sound" });
    const option = within(dialog).getByRole("option", { name: /waltz/ });
    expect(option.textContent).toMatch(/^waltz\.ogg1:32 · /);
    expect(within(dialog).getByRole("option", { name: /logo/ }).textContent).toBe("logo.pngNot a sound that can be played");
    await user.click(option);
    await user.click(within(dialog).getByRole("button", { name: "Choose “waltz.ogg”" }));
    await expect(picked).resolves.toEqual({ asset: "waltz" });
  });

  it("shows folders and files, keeps what the module does not take visible but unchoosable, and answers with the chosen file", async () => {
    const user = userEvent.setup();
    state.files = [
      file({ id: "logo", name: "logo.png" }),
      file({ id: "notes", name: "notes.aseprite", mediaType: "application/octet-stream", width: null, height: null }),
      file({ id: "sheet", name: "forest.png", folder: "f-art", width: 256, height: 128 }),
    ];
    const assets = createShellAssets();
    renderFile("/projects/p1/files/logo");
    let picked: Promise<unknown> = Promise.resolve();
    act(() => {
      picked = assets.pick("p1", { kind: "image", title: "Choose the tileset's image" }, "acme.tiles");
    });

    const dialog = await screen.findByRole("dialog", { name: "Choose the tileset's image" });
    const list = within(dialog).getByRole("listbox", { name: "Files in Project" });
    expect(within(list).getAllByRole("option").map((option) => option.textContent)).toEqual(["ArtFolder", "logo.png32 × 16 px", "notes.asepriteNot an image"]);
    expect(within(list).getByRole("option", { name: /notes/ }).getAttribute("aria-disabled")).toBe("true");
    await user.click(within(list).getByRole("option", { name: /notes/ }));
    expect((within(dialog).getByRole("button", { name: "Choose" }) as HTMLButtonElement).disabled).toBe(true);

    await user.dblClick(within(list).getByRole("option", { name: /Art/ }));
    const inArt = within(dialog).getByRole("listbox", { name: "Files in Art" });
    await user.click(within(inArt).getByRole("option", { name: /forest\.png/ }));
    await user.click(within(dialog).getByRole("button", { name: "Choose “forest.png”" }));

    await expect(picked).resolves.toEqual({ asset: "sheet" });
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("searches the whole project, naming each file's folder, and answers null when canceled", async () => {
    const user = userEvent.setup();
    state.files = [file({ id: "sheet", name: "forest.png", folder: "f-art" }), file({ id: "logo", name: "logo.png" })];
    const assets = createShellAssets();
    renderFile("/projects/p1/files/logo");
    let picked: Promise<unknown> = Promise.resolve();
    act(() => {
      picked = assets.pick("p1", {}, "acme.tiles");
    });
    const dialog = await screen.findByRole("dialog", { name: "Choose an image" });
    await user.type(within(dialog).getByRole("searchbox", { name: "Search files" }), "for");
    expect(within(dialog).getByText("1 file matches “for”.")).toBeTruthy();
    expect(within(dialog).getAllByRole("option").map((option) => option.textContent)).toEqual(["forest.png32 × 16 pxArt"]);
    await user.click(within(dialog).getByRole("button", { name: "Cancel" }));
    await expect(picked).resolves.toBeNull();
  });
});
