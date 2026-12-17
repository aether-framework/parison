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
 * Tests of what the shell does with files beyond the explorer: drops on the editor's pane and anywhere else, the
 * limits and cancel of uploads, unreadable images, folders in a drop, and how picks are bounded.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { toastStore } from "@parison/ui/shell";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ProjectFile } from "@/api/files";
import "@/i18n/i18n";

const api = vi.hoisted(() => ({ uploadFiles: vi.fn(), replaceFile: vi.fn(), restoreFileRevision: vi.fn() }));

vi.mock("@/api/files", async (original) => ({
  ...(await original<object>()),
  uploadFiles: api.uploadFiles,
  replaceFile: api.replaceFile,
  restoreFileRevision: api.restoreFileRevision,
}));

const { setWriter } = await import("@/api/client");
const { clearResources } = await import("@/data/resource");
const { replaceContent, restoreRevision } = await import("@/files/fileActions");
const { PaneDrop, useWindowDropGuard } = await import("@/files/PaneDrop");
const { registerFileOpener } = await import("@/files/fileOpener");
const { droppedFiles, fileTasks, MAX_FILES_PER_UPLOAD, requestPick, startUpload, unreadableImage } = await import("@/files/fileTasks");

/** A file of the project. */
const SHEET: ProjectFile = {
  id: "sheet",
  name: "forest.png",
  folder: null,
  revision: 2,
  revisions: 2,
  size: 10,
  mediaType: "image/png",
  width: 8,
  height: 8,
  frames: 1,
  durationMs: null,
  updatedAt: "2026-11-27T10:00:00Z",
  version: 5,
  canChange: true,
  usedBy: [],
};

/**
 * Builds the data of a drop from the system.
 *
 * @param files - the files
 * @returns the data
 */
function transfer(files: readonly File[]): unknown {
  return { types: ["Files"], files, items: [], dropEffect: "" };
}

beforeEach(() => {
  for (const mock of Object.values(api)) {
    mock.mockReset();
  }
});

afterEach(() => {
  cleanup();
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
  for (const pick of fileTasks().picks) {
    pick.resolve(null);
  }
});

describe("drops on the editor's pane", () => {
  it("uploads into the folder of what the pane shows, saying so while files rest over it", async () => {
    api.uploadFiles.mockResolvedValue([{ ...SHEET, id: "new", name: "cave.png" }]);
    render(
      <PaneDrop projectId="p1" target={{ kind: "upload", folder: "f-art", where: "Art" }}>
        <p>document</p>
      </PaneDrop>,
    );
    const pane = screen.getByText("document").parentElement as HTMLElement;
    const files = [new File(["x"], "cave.png", { type: "image/png" })];
    fireEvent.dragEnter(pane, { dataTransfer: transfer(files) });
    expect(screen.getAllByText("Drop to upload into Art").length).toBeGreaterThan(0);
    fireEvent.drop(pane, { dataTransfer: transfer(files) });
    await waitFor(() => expect(api.uploadFiles).toHaveBeenCalledTimes(1));
    expect(api.uploadFiles.mock.calls[0]?.slice(0, 3)).toEqual(["p1", files, "f-art"]);
  });

  it("replaces the file a tab shows with one dropped file, and asks for one when more are dropped", async () => {
    api.replaceFile.mockResolvedValue({ ...SHEET, revision: 3, revisions: 3 });
    render(
      <PaneDrop projectId="p1" target={{ kind: "replace", file: SHEET }}>
        <p>file</p>
      </PaneDrop>,
    );
    const pane = screen.getByText("file").parentElement as HTMLElement;
    fireEvent.drop(pane, { dataTransfer: transfer([new File(["a"], "a.png"), new File(["b"], "b.png")]) });
    expect(toastStore.getSnapshot().map((toast) => toast.message)).toContain("Drop one file to replace “forest.png”.");
    const one = new File(["a"], "forest-v3.png", { type: "image/png" });
    fireEvent.drop(pane, { dataTransfer: transfer([one]) });
    await waitFor(() => expect(api.replaceFile).toHaveBeenCalledWith("p1", "sheet", one, 5));
    // The replacement can be taken back from its toast, as a stray drop deserves.
    await waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.action?.label === "Undo")).toBe(true));
    api.restoreFileRevision.mockResolvedValue({ ...SHEET, revision: 4, revisions: 4 });
    act(() => toastStore.getSnapshot().find((toast) => toast.action?.label === "Undo")?.action?.run());
    await waitFor(() => expect(api.restoreFileRevision).toHaveBeenCalledWith("p1", "sheet", 2, 5));
  });

  it("leaves a drag a place took alone, so its copy stands and the drop arrives, and refuses only what nothing took", () => {
    /**
     * The pane with the guard installed, as the shell runs them.
     *
     * @returns the pane
     */
    function Guarded(): ReactElement {
      useWindowDropGuard();
      return (
        <PaneDrop projectId="p1" target={{ kind: "upload", folder: null, where: "the top" }}>
          <p>document</p>
        </PaneDrop>
      );
    }
    render(<Guarded />);
    const dragOver = (target: Element): { readonly event: Event; readonly data: { dropEffect: string } } => {
      const data = { types: ["Files"], files: [], items: [], dropEffect: "" };
      const event = new Event("dragover", { bubbles: true, cancelable: true });
      Object.defineProperty(event, "dataTransfer", { value: data });
      target.dispatchEvent(event);
      return { event, data };
    };
    const taken = dragOver(screen.getByText("document"));
    expect(taken.event.defaultPrevented).toBe(true);
    expect(taken.data.dropEffect).toBe("copy");
    const untaken = dragOver(document.body);
    expect(untaken.event.defaultPrevented).toBe(true);
    expect(untaken.data.dropEffect).toBe("none");
  });

  it("leaves a drop alone that a place inside the pane took, so one drop never reaches two targets", () => {
    render(
      <PaneDrop projectId="p1" target={{ kind: "upload", folder: null, where: "the top" }}>
        <div onDrop={(event) => event.preventDefault()}>module zone</div>
      </PaneDrop>,
    );
    fireEvent.drop(screen.getByText("module zone"), { dataTransfer: transfer([new File(["x"], "a.png")]) });
    expect(api.uploadFiles).not.toHaveBeenCalled();
  });

  it("says on a page without a folder where files go, and takes none", () => {
    render(
      <PaneDrop projectId="p1" target={{ kind: "refused", reason: "Open a document or a file to drop files on it, or drop them on a folder in the explorer." }}>
        <p>settings</p>
      </PaneDrop>,
    );
    const pane = screen.getByText("settings").parentElement as HTMLElement;
    fireEvent.dragEnter(pane, { dataTransfer: transfer([new File(["x"], "a.png")]) });
    expect(screen.getAllByText("Open a document or a file to drop files on it, or drop them on a folder in the explorer.").length).toBeGreaterThan(0);
    fireEvent.drop(pane, { dataTransfer: transfer([new File(["x"], "a.png")]) });
    expect(api.uploadFiles).not.toHaveBeenCalled();
  });

  it("keeps a drop that nothing takes from making the browser open the file", () => {
    /**
     * Installs the guard.
     *
     * @returns nothing visible
     */
    function Guarded(): null {
      useWindowDropGuard();
      return null;
    }
    render(<Guarded />);
    const event = new Event("drop", { bubbles: true, cancelable: true });
    Object.defineProperty(event, "dataTransfer", { value: { types: ["Files"] } });
    window.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
  });
});

describe("uploads", () => {
  it("refuses more files than one upload takes before sending anything", async () => {
    const many = Array.from({ length: MAX_FILES_PER_UPLOAD + 1 }, (_, index) => new File(["x"], `f${index}.png`));
    await expect(startUpload("p1", many, null, "the top")).rejects.toThrow();
    expect(api.uploadFiles).not.toHaveBeenCalled();
    expect(toastStore.getSnapshot()[0]?.message).toBe("2001 files are more than one upload takes, at most 2000. Upload them in parts.");
  });

  it("names the destination while it sends, can be canceled, and then adds nothing", async () => {
    api.uploadFiles.mockImplementation(
      (_project: string, _files: readonly File[], _folder: string | null, _progress: unknown, _name: unknown, signal: AbortSignal) =>
        new Promise((_resolve, reject) => signal.addEventListener("abort", () => reject(new DOMException("aborted", "AbortError")))),
    );
    const running = startUpload("p1", [new File(["x"], "cave.png")], "f-art", "Art");
    expect(fileTasks().uploads[0]?.where).toBe("Art");
    act(() => fileTasks().uploads[0]?.cancel());
    await expect(running).rejects.toThrow();
    expect(fileTasks().uploads).toEqual([]);
    expect(toastStore.getSnapshot()[0]?.message).toBe("The upload to Art was canceled; nothing was added.");
  });

  it("offers to show a single uploaded file where it landed, once the project editor can open it", async () => {
    api.uploadFiles.mockResolvedValue([{ ...SHEET, id: "cave", name: "cave.png" }]);
    const opened: string[] = [];
    const unregister = registerFileOpener((project, file) => opened.push(`${project}/${file}`));
    try {
      await startUpload("p1", [new File(["x"], "cave.png")], "f-art", "Art");
      const toast = toastStore.getSnapshot()[0];
      expect(toast?.message).toBe("Uploaded “cave.png” to Art.");
      act(() => toast?.action?.run());
      expect(opened).toEqual(["p1/cave"]);
    } finally {
      unregister();
    }
    for (const toast of toastStore.getSnapshot()) {
      toastStore.dismiss(toast.id);
    }
    await startUpload("p1", [new File(["x"], "cave.png")], "f-art", "Art");
    expect(toastStore.getSnapshot()[0]?.action).toBeUndefined();
  });

  it("points out a file named as an image that the server kept as a plain file", async () => {
    api.uploadFiles.mockResolvedValue([{ ...SHEET, name: "broken.png", mediaType: "application/octet-stream", width: null, height: null, frames: null, durationMs: null }]);
    await startUpload("p1", [new File(["text"], "broken.png")], null, "the top");
    expect(toastStore.getSnapshot()[0]?.message).toBe("Uploaded “broken.png” to the top. “broken.png” doesn’t read as a PNG image, so it is kept as a plain file.");
    expect(unreadableImage("hero.aseprite", { width: null })).toBeNull();
    expect(unreadableImage("photo.JPG", { width: null })).toBe("JPEG");
    expect(unreadableImage("photo.jpg", { width: 8 })).toBeNull();
  });

  it("leaves folders out of a drop and keeps the files", () => {
    const file = new File(["x"], "a.png");
    const folder = new File([], "Art");
    const items = [
      { kind: "file", webkitGetAsEntry: () => ({ isDirectory: false }), getAsFile: () => file },
      { kind: "file", webkitGetAsEntry: () => ({ isDirectory: true }), getAsFile: () => folder },
    ];
    expect(droppedFiles({ files: [file, folder] as unknown as FileList, items: items as unknown as DataTransferItemList })).toEqual({ files: [file], folders: 1 });
  });
});

describe("a person who leaves", () => {
  /** How a replaced image changed, with a document that uses it. */
  const changed: ProjectFile = { ...SHEET, revision: 3, sizeChange: { width: 8, height: 8, newWidth: 16, newHeight: 16, documents: [] } };
  /** The new content. */
  const picked = new File(["x"], "forest.png");

  beforeEach(() => setWriter("anna"));
  afterEach(() => setWriter(null));

  /** Anna leaves and Ben takes over, as the session does it. */
  const benTakesOver = (): void => {
    setWriter(null);
    clearResources();
    setWriter("ben");
  };

  it("leaves no question to the next person, and nothing of theirs is taken back", async () => {
    api.replaceFile.mockResolvedValue(changed);
    const replacing = replaceContent("p1", SHEET, picked);
    const pick = requestPick("p1", {}, "acme.tiles");
    await waitFor(() => expect(fileTasks().warnings).toHaveLength(1));
    const [question] = fileTasks().warnings;
    benTakesOver();
    expect(fileTasks().warnings).toEqual([]);
    expect(fileTasks().picks).toEqual([]);
    question?.resolve(true);
    await replacing;
    await expect(pick).resolves.toBeNull();
    expect(api.restoreFileRevision).not.toHaveBeenCalled();
    expect(toastStore.getSnapshot()).toEqual([]);
  });

  it("asks nobody when the server answers only after the next person came", async () => {
    let answer: (file: ProjectFile) => void = () => undefined;
    const late = (): Promise<ProjectFile> => new Promise((resolve) => {
      answer = resolve;
    });
    api.replaceFile.mockImplementation(late);
    const replacing = replaceContent("p1", SHEET, picked);
    benTakesOver();
    answer(changed);
    await replacing;
    setWriter("anna");
    api.restoreFileRevision.mockImplementation(late);
    const restoring = restoreRevision("p1", SHEET, 1);
    benTakesOver();
    answer(changed);
    await restoring;
    expect(fileTasks().warnings).toEqual([]);
    expect(toastStore.getSnapshot()).toEqual([]);
  });

  it("takes nothing back from a notice that outlived them", async () => {
    api.replaceFile.mockResolvedValue({ ...SHEET, revision: 3 });
    await replaceContent("p1", SHEET, picked);
    const [notice] = toastStore.getSnapshot();
    benTakesOver();
    notice?.action?.run();
    expect(api.restoreFileRevision).not.toHaveBeenCalled();
    setWriter("anna");
    api.restoreFileRevision.mockResolvedValue({ ...SHEET, revision: 4 });
    notice?.action?.run();
    expect(api.restoreFileRevision, "once they are back it works").toHaveBeenCalledTimes(1);
  });

  it("shows their upload to nobody else, and says nothing about its end", async () => {
    let end: (files: ProjectFile[]) => void = () => undefined;
    api.uploadFiles.mockImplementation(() => new Promise((resolve) => {
      end = resolve;
    }));
    const sent = startUpload("p1", [picked], null, "top");
    benTakesOver();
    expect(fileTasks().uploads).toEqual([]);
    end([SHEET]);
    await sent;
    expect(toastStore.getSnapshot()).toEqual([]);
  });
});

describe("picks", () => {
  it("lets a module have one pick waiting at a time, and withdraws one when its signal aborts", async () => {
    const controller = new AbortController();
    const first = requestPick("p1", {}, "acme.tiles", controller.signal);
    await expect(requestPick("p1", {}, "acme.tiles")).resolves.toBeNull();
    expect(fileTasks().picks).toHaveLength(1);
    controller.abort();
    await expect(first).resolves.toBeNull();
    expect(fileTasks().picks).toHaveLength(0);
  });
});
