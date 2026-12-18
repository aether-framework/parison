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

import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError } from "@/api/client";
import { legalKeys, type AdminDocument, type AdminVersion, type DraftChange, type LegalSettings } from "@/api/legal";
import { clearResources, invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { LegalAdminScreen } from "@/routes/server/legal/LegalAdmin";
import { LegalDocumentEditor } from "@/routes/server/legal/LegalEditor";
import { followOtherTabs, forgetTexts, keepTextFor } from "@/session/keptText";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  getAdminDocuments: vi.fn(),
  getTemplates: vi.fn(),
  saveDraft: vi.fn(),
  deleteDraft: vi.fn(),
  createDraft: vi.fn(),
  publishDraft: vi.fn(),
  getDocumentAgreements: vi.fn(),
  changeLegalDocument: vi.fn(),
  deleteLegalDocument: vi.fn(),
  getLegalSettings: vi.fn(),
  changeLegalSettings: vi.fn(),
}));

vi.mock("@/api/legal", async (original) => ({ ...(await original<object>()), ...api }));

/** The bound of every wait in these tests. */
const BOUND = { timeout: patience(3000) };

/** The document as the server holds it; a save replaces its draft. */
let server: AdminDocument;

/** Numbers the revisions. */
let count = 0;

/**
 * Makes a draft with an English text.
 *
 * @param body - the text
 * @param change - what differs
 * @returns the draft, with a revision of its own
 */
function draft(body: string, change: Partial<AdminVersion> = {}): AdminVersion {
  count += 1;
  return {
    label: "2026-12", state: "DRAFT", current: false, reagree: true, createdAt: "2026-12-01T00:00:00Z", revision: `r${count}`,
    texts: [{ language: "en", title: "Privacy", summary: "", body, sha256: "a" }], ...change,
  };
}

/**
 * Puts versions on the server.
 *
 * @param versions - the versions, the newest first
 */
function put(...versions: AdminVersion[]): void {
  server = {
    slug: "privacy", kind: "PRIVACY", needsAgreement: true, publicReading: true, position: 0, createdAt: "2026-12-01T00:00:00Z",
    currentLabel: versions.find((one) => one.current)?.label ?? null, versions,
  };
}

/**
 * The refusal of a change that names another revision than the server's.
 *
 * @returns the failure
 */
function stale(): ApiError {
  return new ApiError(409, "Draft changed meanwhile", "Someone else saved.", "urn:parison:problem:legal-draft-stale", { current: server.versions[0] });
}

/**
 * Saves as the server does: only over the revision named.
 *
 * @param _slug - the document's slug
 * @param label - the draft's label
 * @param change - what the request carries
 * @returns the saved draft
 */
function save(_slug: string, label: string, change: DraftChange & { revision?: string }): Promise<AdminVersion> {
  const now = server.versions.find((one) => one.label === label);
  if (now === undefined) return Promise.reject(new ApiError(404, "Not found", null));
  if (now.revision !== change.revision) return Promise.reject(stale());
  const saved = draft("", { label, changeNote: change.changeNote ?? null, texts: (change.texts ?? []).map((text) => ({ ...text, sha256: "b" })) });
  put(saved, ...server.versions.filter((one) => one !== now));
  return Promise.resolve(saved);
}

/**
 * Opens the editor as a person does, with the list behind it.
 *
 * @returns the router
 */
function open(): ReturnType<typeof createMemoryRouter> {
  const router = createMemoryRouter([
    { path: "/server/legal/:slug", element: <LegalDocumentEditor /> },
    { path: "/server/legal", element: <LegalAdminScreen /> },
    { path: "/login", element: <p>sign in</p> },
  ], { initialEntries: ["/server/legal/privacy"] });
  render(<RouterProvider router={router} />);
  return router;
}

/**
 * The English text as typed.
 *
 * @returns its field
 */
async function body(): Promise<HTMLTextAreaElement> {
  return await screen.findByRole<HTMLTextAreaElement>("textbox", { name: "Text" }, BOUND);
}

const SETTINGS: LegalSettings = { gateTokens: true, securityContact: null, fallbackLanguage: "en" };

beforeEach(() => {
  window.sessionStorage.clear();
  clearResources();
  for (const fn of Object.values(api)) fn.mockReset();
  put(draft("First."));
  api.getAdminDocuments.mockImplementation(() => Promise.resolve([server]));
  api.getTemplates.mockResolvedValue([]);
  api.getDocumentAgreements.mockResolvedValue({ slug: "privacy", label: "x", agreed: [], pending: [] });
  api.getLegalSettings.mockResolvedValue(SETTINGS);
  api.saveDraft.mockImplementation(save);
});

afterEach(cleanup);

describe("what is typed into a legal draft", () => {
  it("is not left by a link without a question, and is dropped once the person says so", async () => {
    const router = open();
    await userEvent.type(await body(), " Typed.");
    await userEvent.click(screen.getByRole("link", { name: "All legal documents" }));
    const question = await screen.findByRole("alertdialog", {}, BOUND);
    expect(question.textContent).toContain("Draft 2026-12");
    await userEvent.click(within(question).getByRole("button", { name: "Stay" }));
    expect((await body()).value).toBe("First. Typed.");
    await userEvent.click(screen.getByRole("link", { name: "All legal documents" }));
    await userEvent.click(within(await screen.findByRole("alertdialog", {}, BOUND)).getByRole("button", { name: "Leave without saving" }));
    await screen.findByRole("heading", { name: "Legal documents" }, BOUND);
    await act(() => router.navigate("/server/legal/privacy"));
    expect((await body()).value).toBe("First.");
  });

  it("stays on screen while the document fails to load again, and after it loads", async () => {
    open();
    await userEvent.type(await body(), " Typed.");
    api.getAdminDocuments.mockRejectedValueOnce(new Error("offline"));
    act(() => invalidate(legalKeys.adminDocuments));
    await screen.findByRole("alert", {}, BOUND);
    expect((await body()).value).toBe("First. Typed.");
    await userEvent.click(screen.getByRole("button", { name: /Try again|Retry/ }));
    await vi.waitFor(() => expect(screen.queryByRole("alert")).toBeNull(), BOUND);
    expect((await body()).value).toBe("First. Typed.");
  });

  it("is there again after the session ran out or the page was loaded again", async () => {
    open();
    await userEvent.type(await body(), " Typed.");
    // The shell drops the page and its cache, and opens the page again after the sign-in.
    cleanup();
    clearResources();
    open();
    expect((await body()).value).toBe("First. Typed.");
    expect(screen.getByText(/had not saved/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await vi.waitFor(() => expect(server.versions[0]?.texts[0]?.body).toBe("First. Typed."), BOUND);
    cleanup();
    clearResources();
    open();
    expect((await body()).value).toBe("First. Typed.");
    expect(screen.queryByText(/had not saved/)).toBeNull();
  });

  it("meets another person's text side by side and stays until the person decides", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    put(draft("First. Theirs."));
    const theirs = server.versions[0]?.revision;
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    const both = await screen.findByRole("group", { name: "English: Text" }, BOUND);
    expect(both.textContent).toContain("First. Mine.");
    expect(both.textContent).toContain("First. Theirs.");
    expect((await body()).value).toBe("First. Mine.");
    expect(server.versions[0]?.revision).toBe(theirs);
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Save draft" }).disabled).toBe(true);
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Publish…" }).disabled).toBe(true);
    await userEvent.click(within(both).getByRole("button", { name: "Keep mine" }));
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await vi.waitFor(() => expect(server.versions[0]?.texts[0]?.body).toBe("First. Mine."), BOUND);
  });

  it("keeps what another person wrote in another language when both save", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    put(draft("First.", { texts: [
      { language: "en", title: "Privacy", summary: "", body: "First.", sha256: "a" },
      { language: "de", title: "Datenschutz", summary: "", body: "Erstens.", sha256: "a" },
    ] }));
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await vi.waitFor(() => expect(server.versions[0]?.texts.map((text) => text.body)).toEqual(["First. Mine.", "Erstens."]), BOUND);
  });

  it("is saved once when the answer of a save was lost", async () => {
    open();
    await userEvent.type(await body(), " Typed.");
    api.saveDraft.mockImplementationOnce(async (...call: Parameters<typeof save>) => {
      await save(...call);
      throw new Error("the line broke");
    });
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByRole("alert", {}, BOUND);
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await vi.waitFor(() => expect(screen.queryByText("Unsaved changes")).toBeNull(), BOUND);
    expect(screen.queryByRole("group", { name: "English: Text" })).toBeNull();
    expect(server.versions[0]?.texts[0]?.body).toBe("First. Typed.");
  });

  it("stays when another person publishes the draft, and goes on as the next draft", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    put(draft("First.", { state: "PUBLISHED", current: true, revision: null, publishedAt: "2026-12-02T00:00:00Z" }));
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    const left = await screen.findByRole("region", { name: "Your unsaved text for 2026-12" }, BOUND);
    expect(within(left).getByRole<HTMLTextAreaElement>("textbox", { name: "English: Text" }).value).toBe("First. Mine.");
    api.createDraft.mockImplementation((_slug: string, made: { label: string }) => {
      const next = draft("First.", { label: made.label });
      put(next, ...server.versions);
      return Promise.resolve(next);
    });
    await userEvent.type(within(left).getByRole("textbox", { name: "Version label" }), "2027-01");
    await userEvent.click(within(left).getByRole("button", { name: "Continue as a new draft" }));
    expect((await body()).value).toBe("First. Mine.");
    expect(api.createDraft).toHaveBeenCalledWith("privacy", { label: "2027-01", copyFrom: "2026-12" });
    expect(screen.queryByRole("region", { name: "Your unsaved text for 2026-12" })).toBeNull();
    expect(screen.getByText("Unsaved changes")).toBeTruthy();
  });

  it("stays when another person deletes the draft, until the person discards it", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    put();
    act(() => invalidate(legalKeys.adminDocuments));
    const left = await screen.findByRole("region", { name: "Your unsaved text for 2026-12" }, BOUND);
    await userEvent.click(within(left).getByRole("button", { name: "Discard it" }));
    await userEvent.click(within(await screen.findByRole("alertdialog", {}, BOUND)).getByRole("button", { name: "Discard it" }));
    await vi.waitFor(() => expect(screen.queryByRole("region", { name: "Your unsaved text for 2026-12" })).toBeNull(), BOUND);
  });
});

describe("a legal draft open in two tabs", () => {
  const storageOfTheWindow = Object.getOwnPropertyDescriptor(window, "sessionStorage");

  /**
   * Lets the tab whose page storage is given run; the other one sleeps meanwhile.
   *
   * @param storage - the page storage of the tab that is awake
   */
  function wake(storage: Storage): void {
    Object.defineProperty(window, "sessionStorage", { configurable: true, value: storage });
  }

  /**
   * Lists what a tab keeps.
   *
   * @param storage - the page storage of the tab
   * @returns every stored value as one text
   */
  function contentOf(storage: Storage): string {
    return Array.from({ length: storage.length }, (_, index) => storage.getItem(storage.key(index) ?? "")).join("\n");
  }

  afterEach(() => {
    if (storageOfTheWindow === undefined) {
      Reflect.deleteProperty(window, "sessionStorage");
    } else {
      Object.defineProperty(window, "sessionStorage", storageOfTheWindow);
    }
    window.localStorage.clear();
    keepTextFor("");
  });

  it("is asked about when the person signs out in the other tab, and then stays away from a page still open", async () => {
    const asleep = new Storage();
    const awake = new Storage();
    wake(asleep);
    keepTextFor("mara");
    const left = vi.fn();
    const stop = followOtherTabs(left);
    open();
    await userEvent.type(await body(), " Asleep.");
    expect(contentOf(asleep)).toContain("First. Asleep.");
    const sleeping = await body();

    // The other tab loads the program anew, with a page storage of its own.
    wake(awake);
    vi.resetModules();
    const { LegalDocumentEditor: Editor } = await import("@/routes/server/legal/LegalEditor");
    const other = await import("@/session/keptText");
    other.keepTextFor("mara");
    const router = createMemoryRouter([{ path: "/server/legal/:slug", element: <Editor /> }], { initialEntries: ["/server/legal/privacy"] });
    const second = render(<RouterProvider router={router} />);
    const typed = await within(second.container).findByRole<HTMLTextAreaElement>("textbox", { name: "Text" }, BOUND);
    expect(typed.value).toBe("First.");
    expect(await other.unsavedTextsInAllTabs()).toBe(1);
    second.unmount();
    other.forgetTexts();

    wake(asleep);
    const key = "parison.signOut.mara";
    window.dispatchEvent(Object.assign(new Event("storage"), { key, newValue: window.localStorage.getItem(key), storageArea: window.localStorage }));
    expect(left).toHaveBeenCalledExactlyOnceWith("mara");
    expect(contentOf(asleep)).not.toContain("Asleep.");
    await userEvent.type(sleeping, " More.");
    expect(contentOf(asleep)).not.toContain("More.");
    cleanup();
    stop();
    keepTextFor("ida");
    open();
    expect((await body()).value).toBe("First.");
    forgetTexts();
  });
});

describe("what another person changed in a legal draft", () => {
  /**
   * The draft after another person wrote a German text and a summary.
   *
   * @returns the draft
   */
  const theirs = (): AdminVersion => draft("First.", { texts: [
    { language: "en", title: "Privacy", summary: "New summary.", body: "First.", sha256: "a" },
    { language: "de", title: "Datenschutz", summary: "", body: "Erstens.", sha256: "a" },
  ] });
  /**
   * Finds the button that publishes.
   *
   * @returns the button
   */
  const publish = (): HTMLButtonElement => screen.getByRole<HTMLButtonElement>("button", { name: "Publish…" });

  it("is named field by field, and nothing is published until the person says they saw it", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    put(theirs());
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    const notice = await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    expect(notice.textContent).toContain("English: Summary, German: Title, and German: Text");
    expect(within(screen.getByRole("tab", { name: /German/ })).getByLabelText("changed by someone else")).toBeTruthy();
    expect(publish().disabled).toBe(true);
    // Saving says nothing about having read it.
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await vi.waitFor(() => expect(screen.queryByText("Unsaved changes")).toBeNull(), BOUND);
    expect(screen.getByText(/Someone else saved this draft/)).toBeTruthy();
    expect(publish().disabled).toBe(true);
    expect(screen.getByText(/confirm it above/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Got it" }));
    expect(screen.queryByText(/Someone else saved this draft/)).toBeNull();
    expect(publish().disabled).toBe(false);
  });

  it("names the note field as the change note, not by the words of its label", async () => {
    open();
    await body();
    put(draft("First.", { changeNote: "Another note." }));
    act(() => invalidate(legalKeys.adminDocuments));
    const notice = await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    expect(notice.textContent).toContain("Changed: Change note.");
  });

  it("is still to be seen after the page was loaded again", async () => {
    open();
    await body();
    put(theirs());
    act(() => invalidate(legalKeys.adminDocuments));
    await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    cleanup();
    clearResources();
    open();
    await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    expect(publish().disabled).toBe(true);
  });

  it("closes the question whether to delete the draft, which was about another text", async () => {
    open();
    await body();
    await userEvent.click(screen.getByRole("button", { name: "Delete draft" }));
    await screen.findByRole("alertdialog", {}, BOUND);
    put(theirs());
    act(() => invalidate(legalKeys.adminDocuments));
    await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(api.deleteDraft).not.toHaveBeenCalled();
  });

  it("goes along undecided to the next draft when the draft is published meanwhile", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    put(draft("First. Theirs."));
    await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await screen.findByRole("group", { name: "English: Text" }, BOUND);
    put();
    act(() => invalidate(legalKeys.adminDocuments));
    const left = await screen.findByRole("region", { name: "Your unsaved text for 2026-12" }, BOUND);
    expect(within(left).getByRole<HTMLTextAreaElement>("textbox", { name: "English: Text (saved by someone else)" }).value).toBe("First. Theirs.");
    api.createDraft.mockImplementation((_slug: string, made: { label: string }) => {
      const next = draft("", { label: made.label, texts: [] });
      put(next, ...server.versions);
      return Promise.resolve(next);
    });
    await userEvent.click(within(left).getByRole("button", { name: "Continue as a new draft" }));
    const both = await screen.findByRole("group", { name: "English: Text" }, BOUND);
    expect(both.textContent).toContain("First. Mine.");
    expect(both.textContent).toContain("First. Theirs.");
  });
});

describe("a browser without room", () => {
  it("makes the person save before they leave", async () => {
    open();
    vi.stubGlobal("sessionStorage", { length: 0, key: () => null, getItem: () => null, removeItem: () => undefined, setItem: () => {
      throw new DOMException("full", "QuotaExceededError");
    } });
    try {
      await userEvent.type(await body(), " Mine.");
      expect(screen.getByText(/no room left to keep this text/)).toBeTruthy();
      await userEvent.click(screen.getByRole("button", { name: "Save draft" }));
      await vi.waitFor(() => expect(screen.queryByText(/no room left to keep this text/)).toBeNull(), BOUND);
      expect(server.versions[0]?.texts[0]?.body).toBe("First. Mine.");
    } finally {
      vi.unstubAllGlobals();
    }
  });
});

describe("deleting a legal document", () => {
  it("names the drafts the person saw, and says so when somebody changed them meanwhile", async () => {
    open();
    await body();
    const seen = server.versions[0]?.revision;
    await userEvent.click(screen.getByRole("button", { name: "Delete document" }));
    const question = await screen.findByRole("alertdialog", {}, BOUND);
    expect(question.textContent).toContain("Draft 2026-12 is deleted with it.");
    put(draft("Never read."));
    act(() => invalidate(legalKeys.adminDocuments));
    await vi.waitFor(() => expect(document.querySelector<HTMLTextAreaElement>("textarea")?.value).toBe("Never read."), BOUND);
    api.deleteLegalDocument.mockRejectedValue(new ApiError(409, "Draft changed meanwhile", "", "urn:parison:problem:legal-draft-stale", { currentDocument: server }));
    await userEvent.click(within(question).getByRole("button", { name: "Delete document" }));
    await screen.findByText(/it was not deleted/, {}, BOUND);
    expect(api.deleteLegalDocument.mock.calls).toEqual([["privacy", [seen]]]);
    expect((await body()).value).toBe("Never read.");
  });
});

describe("publishing a legal draft", () => {
  it("shows what is left of the text when the draft is gone by then", async () => {
    open();
    await userEvent.type(await body(), " Mine.");
    await userEvent.click(screen.getByRole("button", { name: "Publish…" }));
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    put();
    await userEvent.click(within(dialog).getByRole("button", { name: "Publish" }));
    const left = await screen.findByRole("region", { name: "Your unsaved text for 2026-12", hidden: true }, BOUND);
    expect(within(left).getByRole<HTMLTextAreaElement>("textbox", { name: "English: Text", hidden: true }).value).toBe("First. Mine.");
  });

  it("names the text the person saw and closes the question when another person saved meanwhile", async () => {
    open();
    await body();
    const seen = server.versions[0]?.revision;
    await userEvent.click(screen.getByRole("button", { name: "Publish…" }));
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    put(draft("Never read."));
    api.publishDraft.mockRejectedValue(stale());
    await userEvent.click(within(dialog).getByRole("button", { name: "Publish" }));
    await screen.findByText(/Someone else saved this draft/, {}, BOUND);
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(api.publishDraft).toHaveBeenCalledTimes(1);
    expect(api.publishDraft.mock.calls[0]?.[2]).toMatchObject({ revision: seen });
    expect((await body()).value).toBe("Never read.");
  });

  it("sends the day it applies from as a day, and says that the day delays nothing", async () => {
    open();
    await body();
    api.publishDraft.mockResolvedValue(draft("First.", { state: "PUBLISHED" }));
    await userEvent.click(screen.getByRole("button", { name: "Publish…" }));
    const dialog = await screen.findByRole("dialog", {}, BOUND);
    expect(dialog.textContent).toContain("does not delay");
    const day = within(dialog).getByLabelText("In effect from");
    await userEvent.type(day, "2027-01-01");
    await userEvent.click(within(dialog).getByRole("button", { name: "Publish" }));
    await vi.waitFor(() => expect(api.publishDraft).toHaveBeenCalledTimes(1), BOUND);
    expect(api.publishDraft.mock.calls[0]?.[2]).toMatchObject({ effectiveAt: "2027-01-01" });
  });

  it("asks who is there when the server wants to know", async () => {
    open();
    await body();
    const ask = new ApiError(403, "Confirm", null, "urn:parison:problem:confirm-identity");
    api.publishDraft.mockRejectedValue(ask);
    api.changeLegalDocument.mockRejectedValue(ask);
    await userEvent.click(screen.getByRole("checkbox", { name: "People agree to it" }));
    expect(await screen.findByRole("dialog", { name: /Confirm/ }, BOUND)).toBeTruthy();
  });
});

describe("the preview of a legal draft", () => {
  it("shows a text too complex to lay out as plain text and says so", async () => {
    put(draft(`${"> ".repeat(5000)}deep`));
    open();
    const preview = await screen.findByRole("region", { name: "Preview" }, BOUND);
    expect(preview.textContent).toContain("too many levels of lists or quotes");
    expect(preview.querySelector("blockquote")).toBeNull();
  });
});

describe("the legal settings", () => {
  it("keep what is typed over a failed and a changed load and over a sign-in, and ask before a link drops it", async () => {
    const router = open();
    await body();
    await act(() => router.navigate("/server/legal"));
    const contact = (): HTMLInputElement => screen.getByRole("textbox", { name: "Security contact of this server" });
    await screen.findByRole("textbox", { name: "Security contact of this server" }, BOUND);
    await userEvent.type(contact(), "security@studio.example");
    api.getLegalSettings.mockRejectedValueOnce(new Error("offline"));
    act(() => invalidate(legalKeys.settings));
    await screen.findByRole("alert", {}, BOUND);
    expect(contact().value).toBe("security@studio.example");
    // Another person switched the tokens meanwhile: that is followed, and not sent back as a change.
    api.getLegalSettings.mockResolvedValue({ ...SETTINGS, gateTokens: false });
    act(() => invalidate(legalKeys.settings));
    const tokens = (): HTMLElement => screen.getByRole("checkbox", { name: "Agents and API tokens need the agreement too" });
    await vi.waitFor(() => expect(tokens().getAttribute("aria-checked") ?? String((tokens() as HTMLInputElement).checked)).toBe("false"), BOUND);
    expect(contact().value).toBe("security@studio.example");
    await act(() => router.navigate("/login"));
    expect(await screen.findByRole("alertdialog", {}, BOUND)).toBeTruthy();
    cleanup();
    clearResources();
    const again = open();
    await body();
    await act(() => again.navigate("/server/legal"));
    await screen.findByRole("textbox", { name: "Security contact of this server" }, BOUND);
    expect(contact().value).toBe("security@studio.example");
    api.changeLegalSettings.mockResolvedValue({ ...SETTINGS, gateTokens: false, securityContact: "security@studio.example" });
    await userEvent.click(screen.getByRole("button", { name: "Save settings" }));
    await vi.waitFor(() => expect(api.changeLegalSettings).toHaveBeenCalledWith({ securityContact: "security@studio.example" }), BOUND);
    await vi.waitFor(() => expect(screen.queryByText("Unsaved changes")).toBeNull(), BOUND);
  });
});
