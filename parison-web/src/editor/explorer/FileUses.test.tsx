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
 * Tests the dialogs about where files are used: the wording of size changes in English and German, the names of
 * the lists of a refusal, and the refusals that name no file.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import i18n from "i18next";
import { afterEach, describe, expect, it } from "vitest";

import { ApiError } from "@/api/client";
import { FILE_IN_USE, filesInUse } from "@/api/files";
import { FileInUseDialog, sizeText } from "@/editor/explorer/FileUses";
import "@/i18n/i18n";

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage("en");
});

describe("sizeText", () => {
  it("words a new size, a file that became an image and one that stopped being one", async () => {
    await i18n.changeLanguage("de");
    const de = i18n.t.bind(i18n);
    expect(sizeText({ width: 256, height: 256, newWidth: 512, newHeight: 256 }, de)).toBe("Sie war 256 × 256 Pixel groß und ist jetzt 512 × 256 Pixel groß.");
    expect(sizeText({ width: null, height: null, newWidth: 64, newHeight: 64 }, de)).toBe("Sie ist jetzt ein Bild mit 64 × 64 Pixel.");
    expect(sizeText({ width: 64, height: 64, newWidth: null, newHeight: null }, de)).toBe("Sie ist kein Bild mehr; vorher war sie 64 × 64 Pixel groß.");
    await i18n.changeLanguage("en");
    expect(sizeText({ width: null, height: null, newWidth: 64, newHeight: 64 }, i18n.t.bind(i18n))).toBe("It is an image of 64 × 64 pixels now.");
  });
});

describe("FileInUseDialog", () => {
  it("names each file's list after the file, and says when a deleted document uses one", () => {
    const grove = { id: "grove", module: "acme.tilemap", type: "map", name: "Grove", folder: null, location: "" };
    render(
      <FileInUseDialog
        files={[
          { id: "a", name: "a.png", documents: [grove], inTrash: true },
          { id: "b", name: "b.png", documents: [grove], inTrash: false },
        ]}
        canForce={false}
        onForce={() => undefined}
        onOpen={() => undefined}
        onClose={() => undefined}
      />,
    );
    expect(screen.getByRole("list", { name: "Documents that use “a.png”" })).toBeTruthy();
    expect(screen.getByRole("list", { name: "Documents that use “b.png”" })).toBeTruthy();
    expect(screen.getAllByText("A deleted document that an undo can still bring back uses it too.")).toHaveLength(1);
  });
});

describe("filesInUse", () => {
  it("reads the files of a refusal, and leaves a refusal that names none to the generic message", () => {
    const named = new ApiError(409, "File in use", "in use", FILE_IN_USE, { files: [{ id: "a", name: "a.png", documents: [], inTrash: false }] });
    expect(filesInUse(named)?.map((file) => file.name)).toEqual(["a.png"]);
    expect(filesInUse(new ApiError(409, "File in use", "in use", FILE_IN_USE, { files: [] }))).toBeNull();
    expect(filesInUse(new ApiError(409, "File in use", "in use", FILE_IN_USE, undefined))).toBeNull();
    expect(filesInUse(new Error("other"))).toBeNull();
  });
});
