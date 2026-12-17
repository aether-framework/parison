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
 * Tests of the dialog that deletes a folder: it names the files a folder holds beside its documents and
 * subfolders, both in what it holds and in what "Delete everything" takes along.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { Folder, FolderContents } from "@/api/folders";
import "@/i18n/i18n";

const state = vi.hoisted(() => ({ contents: { documents: 0, folders: 0, files: 0 } as FolderContents }));

vi.mock("@/api/folders", async (original) => ({
  ...(await original<object>()),
  getFolderContents: () => Promise.resolve(state.contents),
}));

const { DeleteFolderDialog } = await import("@/editor/explorer/FolderDialogs");

const ART: Folder = { id: "f-art", parent: null, name: "Art", version: 1, viewRestricted: false, changeRestricted: false, canChange: true };

/**
 * Opens the dialog for the folder "Art".
 *
 * @param onConfirm - receives the chosen mode
 */
function show(onConfirm: (mode: string) => void = () => undefined): void {
  render(
    <DeleteFolderDialog
      projectId="p1"
      projectName="Starely"
      folder={ART}
      folders={[ART]}
      onConfirm={(mode) => onConfirm(mode)}
      onClose={() => undefined}
      onReturnFocus={() => false}
    />,
  );
}

afterEach(() => {
  cleanup();
});

describe("deleting a folder", () => {
  it("names the files it holds, and that deleting everything takes them along", async () => {
    state.contents = { documents: 2, folders: 1, files: 3 };
    const user = userEvent.setup();
    const confirmed = vi.fn();
    show(confirmed);

    expect(await screen.findByText("It holds 2 documents, 1 folder, and 3 files. You can undo this right after, from the notice that follows.")).toBeTruthy();
    expect(screen.getByText("Deleted with the folder: 2 documents and 3 files.")).toBeTruthy();
    await user.click(screen.getByRole("radio", { name: /Delete everything/ }));
    await user.click(screen.getByRole("button", { name: "Delete everything" }));
    expect(confirmed).toHaveBeenCalledWith("EVERYTHING");
  });

  it("does not call a folder empty that holds only a file", async () => {
    state.contents = { documents: 0, folders: 0, files: 1 };
    show();

    expect(await screen.findByText("It holds 1 file. You can undo this right after, from the notice that follows.")).toBeTruthy();
    expect(screen.getByText("Deleted with the folder: 1 file.")).toBeTruthy();
    expect(screen.queryByText(/It is empty/)).toBeNull();
  });
});
