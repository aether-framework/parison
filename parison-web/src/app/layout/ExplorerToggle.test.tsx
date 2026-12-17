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
 * Tests of hiding the explorer beside the editor: the button in its head and the one that shows it again, Ctrl+B
 * wherever the focus is, the choice kept across a reload and forgotten for the next person, the focus never left in
 * the hidden pane, a key a view took left alone, and the sheet of a narrow screen opened by the same key.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import { SIDEBAR_HIDDEN_KEY } from "@/editor/sidebar";
import { AppLayout } from "@/app/layout/AppLayout";
import { adoptWorkspace } from "@/session/personalStorage";

const screenSize = vi.hoisted(() => ({ wide: true }));

vi.mock("@/editor/hooks", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/editor/hooks")>()),
  useMediaQuery: (query: string) => (query.includes("min-width") ? screenSize.wide : false),
}));

vi.mock("@/session/session", () => ({
  useSession: () => ({
    state: { kind: "user", user: { username: "mara", displayName: "Mara", administrator: false } },
    reload: () => undefined,
    logOut: () => Promise.resolve(true),
  }),
}));

vi.mock("@/onboarding/gate", () => ({ useOnboardingGate: () => "enter" }));

vi.mock("@/news/gate", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/news/gate")>()),
  useNewsGate: () => "enter",
}));

vi.mock("@/modules/bridge/host", () => ({ ModuleHost: ({ children }: { children: unknown }) => children }));
vi.mock("@/modules/bridge/notices", () => ({ FrameNotices: () => null }));
vi.mock("@/routes/server/AccessEndingNotices", () => ({ AccessEndingNotices: () => null }));
vi.mock("@/routes/account/security/SecondFactorNotice", () => ({ SecondFactorNotice: () => null }));
vi.mock("@/editor/explorer/ProjectSwitcher", () => ({ ProjectSwitcher: () => <button type="button">Switch project</button> }));

/**
 * The frame with a document that has a field of its own, as a reload shows it.
 *
 * @returns what was rendered
 */
function renderFrame(): ReturnType<typeof render> {
  return render(
    <MemoryRouter initialEntries={["/work"]}>
      <Routes>
        <Route element={<AppLayout />}>
          <Route path="/work" element={<input aria-label="Cell" />} />
        </Route>
      </Routes>
    </MemoryRouter>,
  );
}

/**
 * The explorer pane.
 *
 * @returns the pane
 */
function explorer(): HTMLElement {
  const pane = document.getElementById("explorer");
  if (pane === null) {
    throw new Error("the explorer is not mounted");
  }
  return pane;
}

/**
 * Presses Ctrl+B on the focused element.
 */
function pressCtrlB(): void {
  fireEvent.keyDown(document.activeElement ?? document.body, { key: "b", code: "KeyB", ctrlKey: true });
}

/**
 * Lets the explorer's motion end.
 */
async function settle(): Promise<void> {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 200));
  });
}

beforeEach(() => {
  screenSize.wide = true;
  window.localStorage.clear();
  adoptWorkspace("mara");
});

afterEach(cleanup);

describe("hiding the explorer", () => {
  it("hides it with the button in its head, gives the document the width and hands the focus to the button that shows it", async () => {
    renderFrame();
    const hide = screen.getByRole("button", { name: "Hide the explorer" });
    expect(hide.getAttribute("aria-expanded")).toBe("true");
    expect(hide.getAttribute("aria-controls")).toBe("explorer");
    expect(hide.getAttribute("aria-keyshortcuts")).toBe("Control+B");
    expect(screen.queryByRole("separator")).not.toBeNull();

    await userEvent.click(hide);

    const show = screen.getByRole("button", { name: "Show the explorer" });
    expect(show.getAttribute("aria-expanded")).toBe("false");
    expect(document.activeElement).toBe(show);
    expect(explorer().hasAttribute("inert")).toBe(true);
    // The splitter goes at once, so the document has the width at once.
    expect(screen.queryByRole("separator")).toBeNull();
    await settle();
    expect(explorer().hidden).toBe(true);

    await userEvent.click(show);

    expect(explorer().hidden).toBe(false);
    expect(explorer().hasAttribute("inert")).toBe(false);
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Hide the explorer" }));
  });

  it("toggles with Ctrl+B in the document and leaves the focus in the document", async () => {
    renderFrame();
    const cell = screen.getByRole("textbox", { name: "Cell" });
    cell.focus();

    pressCtrlB();
    await settle();

    expect(explorer().hidden).toBe(true);
    expect(document.activeElement).toBe(cell);

    pressCtrlB();

    expect(explorer().hidden).toBe(false);
    expect(document.activeElement).toBe(cell);
  });

  it("moves the focus out of the explorer when Ctrl+B hides it while the focus is inside", async () => {
    renderFrame();
    screen.getByRole("button", { name: "Switch project" }).focus();

    pressCtrlB();
    await settle();

    expect(explorer().hidden).toBe(true);
    expect(explorer().contains(document.activeElement)).toBe(false);
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Show the explorer" }));
  });

  it("keeps the explorer hidden across a reload, and forgets it for the next person on the browser", () => {
    const first = renderFrame();
    pressCtrlB();
    expect(window.localStorage.getItem(SIDEBAR_HIDDEN_KEY)).toBe("true");
    first.unmount();

    renderFrame();
    expect(explorer().hidden).toBe(true);
    expect(screen.getByRole("button", { name: "Show the explorer" })).toBeTruthy();
    cleanup();

    adoptWorkspace("jonas");
    renderFrame();
    expect(explorer().hidden).toBe(false);
  });

  it("leaves Ctrl+B to a view that took it, and to Ctrl+Shift+B of the browser", () => {
    renderFrame();
    const cell = screen.getByRole("textbox", { name: "Cell" });
    cell.addEventListener("keydown", (event) => event.preventDefault());

    fireEvent.keyDown(cell, { key: "b", code: "KeyB", ctrlKey: true });
    fireEvent.keyDown(document.body, { key: "B", code: "KeyB", ctrlKey: true, shiftKey: true });

    expect(explorer().hidden).toBe(false);
    expect(window.localStorage.getItem(SIDEBAR_HIDDEN_KEY)).toBeNull();
  });

  it("opens and closes the sheet of a narrow screen with Ctrl+B", async () => {
    screenSize.wide = false;
    renderFrame();
    expect(screen.queryByRole("dialog")).toBeNull();

    pressCtrlB();
    expect(await screen.findByRole("dialog")).toBeTruthy();

    pressCtrlB();
    await settle();
    expect(screen.queryByRole("dialog")).toBeNull();
  });

});
