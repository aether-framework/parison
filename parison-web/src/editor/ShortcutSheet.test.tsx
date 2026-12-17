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
 * Tests of the shortcut sheet: `?` opens it with the shell's keys and the view's, a text field keeps `?`, and
 * Alt+Shift+C continues where the person left off.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import i18next from "i18next";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { clearResources, setResource } from "@/data/resource";
import "@/i18n/i18n";

const state = vi.hoisted(() => ({
  shortcuts: null as unknown,
  listeners: new Set<() => void>(),
  resume: null as unknown,
  opened: [] as [string, unknown][],
}));

vi.mock("@/modules/runtime/runtime", () => ({
  moduleRuntime: () => ({
    bridge: {
      openDocument: (id: string, intent: unknown) => state.opened.push([id, intent]),
      latestResume: () => state.resume,
      shortcuts: () => state.shortcuts,
      subscribeShortcuts: (listener: () => void) => {
        state.listeners.add(listener);
        return () => state.listeners.delete(listener);
      },
    },
  }),
}));

const { openShortcutSheet, ShortcutSheet } = await import("@/editor/ShortcutSheet");

/**
 * Renders the sheet in a project, with a field to type into and the project's start page.
 */
function show(): void {
  render(
    <MemoryRouter initialEntries={["/projects/p1/documents/d1"]}>
      <Routes>
        <Route
          path="/projects/p1/documents/d1"
          element={
            <>
              <label>
                Name
                <input />
              </label>
              <ShortcutSheet projectId="p1" documentId="d1" />
            </>
          }
        />
        <Route path="/projects/p1" element={<p>Start page</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

beforeEach(async () => {
  await i18next.changeLanguage("en");
  state.shortcuts = null;
  state.resume = null;
  state.opened = [];
  clearResources();
});

afterEach(() => {
  cleanup();
});

describe("the shortcut sheet", () => {
  it("opens with ?, lists the shell's keys and the view's, and closes with Escape", async () => {
    state.shortcuts = [{ title: "Grid", shortcuts: [{ keys: "F8", action: "Next string with work" }] }];
    show();
    await userEvent.keyboard("?");
    const sheet = screen.getByRole("dialog", { name: "Keyboard shortcuts" });
    expect(within(sheet).getByRole("region", { name: "Everywhere in the project" })).toBeTruthy();
    expect(within(sheet).getByText("Continue where you left off")).toBeTruthy();
    expect(within(sheet).getByText("Alt+Shift+C")).toBeTruthy();
    expect(within(sheet).getByText("Show or hide the explorer")).toBeTruthy();
    expect(within(sheet).getByText(/^(Ctrl|⌘)\+B$/)).toBeTruthy();
    expect(within(sheet).getByRole("region", { name: "Grid" })).toBeTruthy();
    expect(within(sheet).getByText("Next string with work")).toBeTruthy();
    const tabs = within(sheet).getByRole("region", { name: "In the tab row" });
    expect(within(tabs).getByText("Close the tab in front").nextElementSibling?.textContent).toBe("Alt+W");
    expect(within(tabs).getByText("Close the focused tab").nextElementSibling?.textContent).toBe("Del");
    expect(within(tabs).getByText("Open the tab's menu").nextElementSibling?.textContent).toBe("Shift+F10");
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("gives the focus back to where it was when Escape closes it, so the next key works there", async () => {
    show();
    const field = screen.getByRole("textbox", { name: "Name" }) as HTMLInputElement;
    const outside = document.createElement("div");
    outside.tabIndex = 0;
    outside.setAttribute("aria-label", "Map");
    document.body.append(outside);
    outside.focus();
    await userEvent.keyboard("?");
    expect(screen.getByRole("dialog", { name: "Keyboard shortcuts" })).toBeTruthy();
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).toBeNull();
    await waitFor(() => expect(document.activeElement).toBe(outside));
    outside.remove();
    expect(field.value).toBe("");
  });

  it("opens from a control such as the account menu, for people who do not know ? yet", async () => {
    show();
    act(() => openShortcutSheet());
    expect(await screen.findByRole("dialog", { name: "Keyboard shortcuts" })).toBeTruthy();
  });

  it("leaves ? to a text field", async () => {
    show();
    await userEvent.click(screen.getByRole("textbox", { name: "Name" }));
    await userEvent.keyboard("?");
    expect(screen.queryByRole("dialog")).toBeNull();
    expect((screen.getByRole("textbox", { name: "Name" }) as HTMLInputElement).value).toBe("?");
  });

  it("speaks German", async () => {
    await i18next.changeLanguage("de");
    show();
    await userEvent.keyboard("?");
    expect(screen.getByRole("dialog", { name: "Tastenkürzel" })).toBeTruthy();
    expect(screen.getByText("Alt+Umschalt+C")).toBeTruthy();
    // German keyboards print Strg, Entf and Umschalt.
    expect(screen.getByText("Strg+S")).toBeTruthy();
    expect(screen.getAllByText("Entf")).toHaveLength(2);
    expect(screen.getByText("Umschalt+F10")).toBeTruthy();
  });
});

describe("continue", () => {
  it("opens the place the person's view reported last", async () => {
    state.resume = { module: "acme.voice", document: "d7", label: { key: "x" }, intent: { line: "3" } };
    show();
    await userEvent.keyboard("{Alt>}{Shift>}C{/Shift}{/Alt}");
    expect(state.opened).toEqual([["d7", { line: "3" }]]);
  });

  it("uses the stored point, and shows the start page for a document that is gone or without any", async () => {
    act(() => {
      setResource("/api/v1/projects/p1/me/profile", { resume: { module: "acme.voice", document: "gone", label: { key: "x" }, intent: {} } });
      setResource("/api/v1/projects/p1/documents", [{ id: "d1" }]);
    });
    show();
    await userEvent.keyboard("{Alt>}{Shift>}C{/Shift}{/Alt}");
    expect(state.opened).toEqual([]);
    expect(screen.getByText("Start page")).toBeTruthy();
  });
});
