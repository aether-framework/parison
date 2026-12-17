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
 * Tests of the dialog about documents built on one that is about to be deleted.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import i18n from "i18next";
import { afterEach, describe, expect, it, vi } from "vitest";

import { DOCUMENT_IN_USE, documentsInUse, type DocumentHolder, type HeldDocument } from "@/api/entries";
import { ApiError } from "@/api/client";
import { HeldDocumentsDialog } from "@/editor/explorer/HeldDocuments";
import "@/i18n/i18n";

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage("en");
});

/**
 * Makes a document that is built on another.
 *
 * @param name - its name
 * @param outcome - what would become of it
 * @returns the holder
 */
function holder(name: string, outcome: DocumentHolder["outcome"]): DocumentHolder {
  return { document: { id: name.toLowerCase(), module: "acme.cast", type: "person", name, folder: null, location: "" }, outcome };
}

/**
 * Makes a document that others are built on.
 *
 * @param name - its name
 * @param holders - the documents built on it
 * @param others - whether hidden ones are too
 * @returns the document
 */
function held(name: string, holders: readonly DocumentHolder[], others: boolean = false): HeldDocument {
  return { id: name.toLowerCase(), name, module: "acme.cast", type: "kind", holders, others };
}

describe("HeldDocumentsDialog", () => {
  it("names everyone by what becomes of them, starts on the way back, and confirms each of them once", async () => {
    const user = userEvent.setup();
    const confirmed = vi.fn();
    const mira = holder("Mira", "KEEPS");
    render(
      <HeldDocumentsDialog held={[held("Elder", [mira, holder("Harbor", "LOSES")]), held("Villager", [mira])]} changed={false} onConfirm={confirmed} onOpen={() => undefined} onClose={() => undefined} />,
    );
    const dialog = screen.getByRole("dialog", { name: "2 documents are still in use" });
    const elder = within(dialog).getByRole("region", { name: "Elder" });
    expect(within(within(elder).getByRole("list", { name: /keeps everything it has now/ })).getByRole("button", { name: /Mira/ })).toBeTruthy();
    expect(within(within(elder).getByRole("list", { name: /will show it as missing/ })).getByRole("button", { name: /Harbor/ })).toBeTruthy();
    expect(document.activeElement?.textContent).toBe("Do not delete");
    await user.click(within(dialog).getByRole("button", { name: "Keep values and delete" }));
    expect(confirmed).toHaveBeenCalledTimes(1);
    expect(confirmed).toHaveBeenCalledWith(["mira", "harbor"]);
  });

  it.each([
    ["a document the person may not change", [holder("Mira", "LOCKED")], false, /You may not change this document/],
    ["a hidden document beside a visible one", [holder("Mira", "KEEPS")], true, /Documents you cannot see are built on it too/],
    ["only hidden documents", [], true, /Documents you cannot see are built on it\. Ask/],
  ] as const)("offers no deletion for %s", (_case, holders, others, sentence) => {
    render(<HeldDocumentsDialog held={[held("Elder", holders, others)]} changed={false} onConfirm={() => undefined} onOpen={() => undefined} onClose={() => undefined} />);
    const dialog = screen.getByRole("dialog", { name: "“Elder” is still in use" });
    expect(within(dialog).getByText(sentence)).toBeTruthy();
    expect(within(dialog).queryByRole("button", { name: /delete$/i })?.textContent).toBe("Do not delete");
  });

  it("says when the list is not the one agreed to, and opens a named document after closing", async () => {
    const user = userEvent.setup();
    const calls: string[] = [];
    render(<HeldDocumentsDialog held={[held("Elder", [holder("Mira", "KEEPS")])]} changed onConfirm={() => undefined} onOpen={(id) => calls.push(id)} onClose={() => calls.push("closed")} />);
    expect(screen.getByText(/The list changed since you last saw it/)).toBeTruthy();
    await user.click(screen.getByRole("button", { name: /Mira/ }));
    expect(calls).toEqual(["closed", "mira"]);
  });
});

describe("documentsInUse", () => {
  it("reads the documents of a refusal, and leaves every other failure alone", () => {
    expect(documentsInUse(new ApiError(409, "Document in use", "in use", DOCUMENT_IN_USE, { documents: [held("Elder", [])] }))?.map((each) => each.name)).toEqual(["Elder"]);
    expect(documentsInUse(new ApiError(409, "Document in use", "in use", DOCUMENT_IN_USE, { documents: [] }))).toBeNull();
    expect(documentsInUse(new ApiError(409, "Other", "other", "urn:parison:problem:conflict", { documents: [held("Elder", [])] }))).toBeNull();
    expect(documentsInUse(new Error("offline"))).toBeNull();
  });
});
