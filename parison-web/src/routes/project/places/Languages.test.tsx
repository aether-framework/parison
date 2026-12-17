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
 * Tests of the languages place: the list with its source, adding a language and the count of documents that took it
 * on, removing one with undo, and the documents that differ.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { LanguageOverview } from "@/api/profile";
import type { Project, Role } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { LanguagesScreen } from "@/routes/project/places/Languages";

const api = vi.hoisted(() => ({
  getLanguages: vi.fn<(projectId: string) => Promise<LanguageOverview>>(),
  setLanguages: vi.fn<(projectId: string, source: string | null, languages: readonly string[], version: number) => Promise<LanguageOverview>>(),
}));

vi.mock("@/api/profile", async (original) => ({ ...(await original<object>()), ...api }));
vi.mock("@/modules/runtime/runtime", () => ({ moduleRuntime: () => ({ bridge: { refreshProjectLanguages: () => undefined } }) }));

/**
 * Builds an overview.
 *
 * @param source - the source language
 * @param languages - every language
 * @param version - the version
 * @param changed - how many documents changed
 * @returns the overview, with one map that lacks Japanese
 */
function overview(source: string | null, languages: string[], version: number, changed = 0): LanguageOverview {
  return {
    languages: { source, languages, version },
    documents: [
      { id: "d1", module: "acme.tilemap", type: "map", name: "Harbor", languages: ["en"], missing: languages.filter((tag) => tag !== "en"), extra: [], problem: null },
    ],
    changed,
  };
}

/**
 * Renders the place inside a router that passes the project down, as the editor does.
 *
 * @param role - the user's role
 */
function show(role: Role = "OWNER"): void {
  const project = { id: "p1", name: "Starely", role, modules: [] } as unknown as Project;
  const router = createMemoryRouter([
    { element: <Outlet context={project} />, children: [{ path: "/", element: <LanguagesScreen /> }, { path: "*", element: <p>elsewhere</p> }] },
  ]);
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  api.getLanguages.mockResolvedValue(overview("en", ["en", "ja"], 1));
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  invalidate("/");
  invalidate("projects/");
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
});

describe("the languages place", () => {
  it("lists the languages with the source marked and the documents that lack one", async () => {
    show();

    const english = (await screen.findByText("English")).closest("li");
    expect(english?.textContent).toContain("Source language");
    expect(within(english as HTMLElement).queryByRole("button", { name: "Remove English" })).toBeNull();
    expect(screen.getByRole("button", { name: "Remove Japanese" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Harbor" }).textContent).toBe("Harbor");
    expect(screen.getByText("Lacks Japanese")).toBeTruthy();
  });

  it("adds a language and says how many documents took it on", async () => {
    api.setLanguages.mockResolvedValue(overview("en", ["en", "ja", "de"], 2, 3));
    show();
    await screen.findByText("English");

    await userEvent.click(screen.getByLabelText("Language"));
    await userEvent.click(await screen.findByRole("option", { name: /German/u }));
    await userEvent.click(screen.getByRole("button", { name: "Add language" }));

    await waitFor(() => expect(api.setLanguages).toHaveBeenCalledWith("p1", "en", ["en", "ja", "de"], 1));
    await waitFor(() => expect(toastStore.getSnapshot().map((toast) => toast.message)).toContain("German was added to 3 documents."));
  });

  it("removes a language and offers to undo it", async () => {
    api.setLanguages.mockResolvedValueOnce(overview("en", ["en"], 2)).mockResolvedValueOnce(overview("en", ["en", "ja"], 3));
    show();

    await userEvent.click(await screen.findByRole("button", { name: "Remove Japanese" }));

    await waitFor(() => expect(api.setLanguages).toHaveBeenCalledWith("p1", "en", ["en"], 1));
    const toast = await waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.action !== undefined);
      expect(found).toBeDefined();
      return found;
    });
    toast?.action?.run();
    await waitFor(() => expect(api.setLanguages).toHaveBeenLastCalledWith("p1", "en", ["en", "ja"], 2));
  });

  it("offers the languages the documents already use when the project names none, as the one filled action", async () => {
    api.getLanguages.mockResolvedValue({
      languages: { source: null, languages: [], version: 4 },
      documents: [
        { id: "d1", module: "acme.lines", type: "script", name: "Intro", languages: ["en", "de", "ja"], missing: [], extra: ["en", "de", "ja"], problem: null },
        { id: "d2", module: "acme.lines", type: "script", name: "Outro", languages: ["en", "ja"], missing: [], extra: ["en", "ja"], problem: null },
        { id: "d3", module: "acme.lines", type: "script", name: "Odd", languages: ["ja", "en"], missing: [], extra: ["ja", "en"], problem: null },
      ],
      changed: 0,
    });
    api.setLanguages.mockResolvedValue(overview("en", ["en", "de", "ja"], 5));
    show();

    const adopt = await screen.findByRole("button", { name: "Use these languages" });
    expect(screen.queryByText("No languages yet.")).toBeNull();
    expect(screen.getByText(/already use/u).textContent).toContain("English, German, and Japanese. Make them the game's languages, with English as the source language");
    expect(adopt.className).toContain("bg-primary");
    expect(screen.getByRole("button", { name: "Add language" }).className).not.toContain("bg-primary");

    await userEvent.click(adopt);
    await waitFor(() => expect(api.setLanguages).toHaveBeenCalledWith("p1", "en", ["en", "de", "ja"], 4));
  });

  it("is read only below admin", async () => {
    show("EDITOR");

    await screen.findByText("English");
    expect(screen.queryByRole("button", { name: "Add language" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Remove Japanese" })).toBeNull();
    expect(screen.getByText("Only admins and owners change the project's languages.")).toBeTruthy();
  });
});
