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

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LEGAL_PUBLISH_INVALID_TYPE } from "@parison/module-sdk/host";

import { ApiError } from "@/api/client";
import type { AdminDocument, AdminVersion } from "@/api/legal";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { LegalDocumentEditor } from "@/routes/server/legal/LegalEditor";
import { publishErrorsOf } from "@/routes/server/legal/publishProblems";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  getAdminDocuments: vi.fn(),
  getTemplates: vi.fn(),
  saveDraft: vi.fn(),
  publishDraft: vi.fn(),
  getDocumentAgreements: vi.fn(),
  getDocumentAgreementsCsv: vi.fn(),
  changeLegalDocument: vi.fn(),
}));

vi.mock("@/api/legal", async (original) => ({ ...(await original<object>()), ...api }));

/** The bound of every wait in these tests. */
const BOUND = { timeout: patience(2000) };

function version(change: Partial<AdminVersion>): AdminVersion {
  return {
    label: "2026-12",
    state: "DRAFT",
    current: false,
    revision: "r1",
    reagree: true,
    effectiveAt: null,
    changeNote: null,
    createdAt: "2026-12-01T00:00:00Z",
    publishedAt: null,
    texts: [{ language: "en", title: "Privacy policy", summary: "", body: "We keep [[company]] data.", sha256: "a".repeat(64) }],
    ...change,
  };
}

function document(versions: AdminVersion[], change: Partial<AdminDocument> = {}): AdminDocument {
  return {
    slug: "privacy",
    kind: "PRIVACY",
    needsAgreement: true,
    publicReading: true,
    position: 0,
    currentLabel: versions.find((one) => one.current)?.label ?? null,
    createdAt: "2026-12-01T00:00:00Z",
    versions,
    ...change,
  };
}

const PUBLISHED = version({ label: "2026-11", state: "PUBLISHED", current: true, publishedAt: "2026-11-02T00:00:00Z" });

function show(): void {
  const router = createMemoryRouter([
    { path: "/server/legal/:slug", element: <LegalDocumentEditor /> },
    { path: "/server/legal", element: <p>list</p> },
  ], { initialEntries: ["/server/legal/privacy"] });
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  clearResources();
  window.sessionStorage.clear();
  for (const fn of Object.values(api)) fn.mockReset();
  api.getTemplates.mockResolvedValue([]);
  api.getDocumentAgreements.mockResolvedValue({ slug: "privacy", label: "2026-11", agreed: [], pending: [] });
});

afterEach(cleanup);

describe("publishing a legal document", () => {
  it("names every reason a publish was refused, by language, in the dialog, on the tabs and at the field", async () => {
    api.getAdminDocuments.mockResolvedValue([document([version({})])]);
    api.publishDraft.mockRejectedValue(new ApiError(422, "Cannot publish", "The draft is not ready.", LEGAL_PUBLISH_INVALID_TYPE, {
      errors: [
        { code: "UNRESOLVED_PLACEHOLDER", language: "en", message: "The text in en still holds the placeholder [[company]]" },
        { code: "FALLBACK_LANGUAGE_MISSING", language: "de", message: "The version needs a text in de, the language shown when a reader's is missing" },
        { code: "SOMETHING_NEW", message: "A reason this page does not know yet." },
      ],
    }));
    show();
    await userEvent.click(await screen.findByRole("button", { name: "Publish…" }, BOUND));
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    // Nothing was published before, so nobody could agree again: the question is not asked.
    expect(within(dialog).queryByRole("checkbox", { name: "Ask everyone to agree again" })).toBeNull();
    await userEvent.click(within(dialog).getByRole("button", { name: "Publish" }));
    const alert = await within(dialog).findByRole("alert", {}, BOUND);
    expect(alert.textContent).toContain("This version cannot be published yet");
    // Reasons read in the page's language and name languages by name, never by code; an unknown one keeps the server's words.
    expect(alert.textContent).toContain("English: Fill in [[company]] or remove it.");
    expect(alert.textContent).toContain("German: This is the fallback language, so it needs a text.");
    expect(alert.textContent).toContain("A reason this page does not know yet.");
    expect(alert.textContent).not.toMatch(/\b(en|de)\b/);
    expect(screen.getByRole("dialog")).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
    const english = screen.getByRole("tab", { name: /English/ });
    expect(within(english).getByLabelText("needs attention")).toBeTruthy();
    expect(within(screen.getByRole("tab", { name: /German/ })).getByLabelText("needs attention")).toBeTruthy();
    const body = screen.getByRole("textbox", { name: "Text" });
    expect(body.getAttribute("aria-invalid")).toBe("true");
    expect(document_(body.getAttribute("aria-describedby")).textContent).toContain("Fill in [[company]] or remove it.");
    expect(api.publishDraft).toHaveBeenCalledWith("privacy", "2026-12", { revision: "r1", reagree: true, makeCurrent: true });
    // Editing the language clears its reasons and only its reasons.
    await userEvent.type(body, " Example Ltd.");
    expect(within(english).queryByLabelText("needs attention")).toBeNull();
    expect(within(screen.getByRole("tab", { name: /German/ })).getByLabelText("needs attention")).toBeTruthy();
  });

  it("asks everyone to agree again by default once an earlier version exists, and lets the operator choose not to", async () => {
    api.getAdminDocuments.mockResolvedValue([document([version({}), PUBLISHED])]);
    api.publishDraft.mockResolvedValue(version({ state: "PUBLISHED" }));
    show();
    await userEvent.click(await screen.findByRole("button", { name: "Publish…" }, BOUND));
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    const reagree = within(dialog).getByRole("checkbox", { name: "Ask everyone to agree again" });
    expect(reagree.getAttribute("aria-checked") ?? String((reagree as HTMLInputElement).checked)).toBe("true");
    expect(dialog.textContent).toContain("has to agree to it");
    await userEvent.click(reagree);
    expect(dialog.textContent).toContain("keep their agreement");
    await userEvent.click(within(dialog).getByRole("button", { name: "Publish" }));
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), BOUND);
    expect(api.publishDraft).toHaveBeenCalledWith("privacy", "2026-12", { revision: "r1", reagree: false, makeCurrent: true });
  });

  it("saves changed texts before publishing them", async () => {
    api.getAdminDocuments.mockResolvedValue([document([version({})])]);
    api.saveDraft.mockResolvedValue(version({}));
    api.publishDraft.mockResolvedValue(version({ state: "PUBLISHED" }));
    show();
    const title = await screen.findByRole("textbox", { name: "Title" }, BOUND);
    await userEvent.clear(title);
    await userEvent.type(title, "How we keep data");
    await userEvent.click(screen.getByRole("button", { name: "Publish…" }));
    await userEvent.click(within(await screen.findByRole("dialog", {}, BOUND)).getByRole("button", { name: "Publish" }));
    await vi.waitFor(() => expect(api.publishDraft).toHaveBeenCalled(), BOUND);
    expect(api.saveDraft).toHaveBeenCalledWith("privacy", "2026-12", {
      revision: "r1",
      changeNote: "",
      texts: [{ language: "en", title: "How we keep data", summary: "", body: "We keep [[company]] data." }],
    });
    expect(api.saveDraft.mock.invocationCallOrder[0]).toBeLessThan(api.publishDraft.mock.invocationCallOrder[0] ?? 0);
  });

  it("refuses to save a language that has text but no title, and names it", async () => {
    api.getAdminDocuments.mockResolvedValue([document([version({})])]);
    show();
    await userEvent.click(await screen.findByRole("tab", { name: /German/ }, BOUND));
    await userEvent.type(screen.getByRole("textbox", { name: "Text" }), "Wir speichern Daten.");
    expect(screen.getByText("Give German a title before saving.")).toBeTruthy();
    expect((screen.getByRole("button", { name: "Save draft" }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("button", { name: "Publish…" }) as HTMLButtonElement).disabled).toBe(true);
    expect(api.saveDraft).not.toHaveBeenCalled();
  });

  it("previews the text without letting markup through", async () => {
    api.getAdminDocuments.mockResolvedValue([document([version({ texts: [{ language: "en", title: "T", summary: "", body: "# Heading\n\n<script>alert(1)</script>", sha256: "a" }] })])]);
    show();
    const preview = await screen.findByRole("region", { name: "Preview" }, BOUND);
    expect(within(preview).getByRole("heading", { name: "Heading" })).toBeTruthy();
    expect(preview.querySelector("script")).toBeNull();
    expect(preview.textContent).toContain("<script>alert(1)</script>");
  });

  it("says everyone was asked again only for versions that had one before them", async () => {
    const second = version({ label: "2026-12", state: "PUBLISHED", current: true, publishedAt: "2026-12-02T00:00:00Z" });
    api.getAdminDocuments.mockResolvedValue([document([second, { ...PUBLISHED, current: false }])]);
    show();
    const asked = await screen.findAllByText(/everyone was asked again/, {}, BOUND);
    expect(asked).toHaveLength(1);
    expect(asked[0]?.textContent).toContain("December");
  });

  it("shows who has not agreed yet and offers the list as CSV", async () => {
    api.getAdminDocuments.mockResolvedValue([document([PUBLISHED])]);
    api.getDocumentAgreements.mockResolvedValue({
      slug: "privacy",
      label: "2026-11",
      agreed: [{ username: "aiko", displayName: "Aiko", label: "2026-11", language: "en", sha256: "a", acceptedAt: "2026-11-03T00:00:00Z" }],
      pending: [{ username: "ben", displayName: "Ben" }],
    });
    api.getDocumentAgreementsCsv.mockResolvedValue("username,label\naiko,2026-11\n");
    const created = vi.fn(() => "blob:agreements");
    const revoked = vi.fn();
    const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => undefined);
    vi.stubGlobal("URL", Object.assign(URL, { createObjectURL: created, revokeObjectURL: revoked }));
    show();
    await screen.findByText("1 of 2 people agreed.", {}, BOUND);
    expect(screen.getByText("Aiko")).toBeTruthy();
    await userEvent.click(screen.getByRole("checkbox", { name: "Only people who have not agreed yet" }));
    expect(screen.queryByText("Aiko")).toBeNull();
    expect(screen.getByText("Ben")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Download as CSV" }));
    await vi.waitFor(() => expect(click).toHaveBeenCalledTimes(1), BOUND);
    expect(api.getDocumentAgreementsCsv).toHaveBeenCalledWith("privacy", "2026-11");
    expect(created).toHaveBeenCalledTimes(1);
    click.mockRestore();
    vi.unstubAllGlobals();
  });
});

describe("reading a refusal", () => {
  it("reads only the publish refusal and keeps reasons that carry a message", () => {
    const refusal = new ApiError(422, "x", null, LEGAL_PUBLISH_INVALID_TYPE, { errors: [{ code: "NO_TEXT", message: "No text." }, { code: "BAD" }, "junk"] });
    expect(publishErrorsOf(refusal)).toEqual([{ code: "NO_TEXT", message: "No text." }]);
    expect(publishErrorsOf(new ApiError(422, "x", null, "urn:other"))).toBeNull();
    expect(publishErrorsOf(new ApiError(409, "x", null, LEGAL_PUBLISH_INVALID_TYPE))).toBeNull();
    expect(publishErrorsOf(new ApiError(422, "x", null, LEGAL_PUBLISH_INVALID_TYPE, {}))).toEqual([]);
    expect(publishErrorsOf(new Error("x"))).toBeNull();
  });
});

/**
 * Finds the element an `aria-describedby` names.
 *
 * @param id - the id
 * @returns the element
 */
function document_(id: string | null): HTMLElement {
  const found = id === null ? null : globalThis.document.getElementById(id);
  if (found === null) throw new Error(`no element ${String(id)}`);
  return found;
}
