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
 * Tests of a tab's menu in the tab row: every entry, the reasons of the unavailable ones, the keyboard and touch ways
 * to open it, Alt+W, and pinned tabs. What closing does to the editor, including the question about unsaved changes,
 * is tested in `Editor.test.tsx`.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Users } from "lucide-react";
import type { ReactElement } from "react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from "vitest";

import "@/i18n/i18n";
import { EditorTabs, type OpenTab } from "@/editor/tabs/EditorTabs";
import i18n from "@/i18n/i18n";

afterEach(async () => {
  cleanup();
  vi.useRealTimers();
  await i18n.changeLanguage("en");
});

beforeEach(() => {
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
});

/**
 * Builds a document's tab.
 *
 * @param index - its number, from 0
 * @param fields - what differs
 * @returns the tab
 */
function documentTab(index: number, fields: Partial<OpenTab> = {}): OpenTab {
  return {
    id: `d${index}`,
    to: `/projects/p1/documents/d${index}`,
    label: `Region ${index + 1}`,
    path: `Sonnenbach › Maps › Region ${index + 1}`,
    mark: null,
    location: "Maps/North",
    ...fields,
  };
}

/** What the row's callbacks were called with. */
interface Calls {
  readonly onClose: Mock<(ids: readonly string[], fromKeyboard: boolean) => void>;
  readonly onKeep: Mock<(id: string) => void>;
  readonly onPin: Mock<(id: string, pin: boolean) => void>;
  readonly onReveal: Mock<(id: string) => void>;
}

/**
 * Renders a tab row with spies for every callback.
 *
 * @param tabs - the tabs
 * @param activeId - the tab in front
 * @returns the spies
 */
function renderRow(tabs: readonly OpenTab[], activeId = tabs[0]?.id): Calls {
  const calls: Calls = { onClose: vi.fn(), onKeep: vi.fn(), onPin: vi.fn(), onReveal: vi.fn() };
  const Row = (): ReactElement => <EditorTabs tabs={tabs} activeId={activeId} {...calls} />;
  render(
    <MemoryRouter>
      <Row />
    </MemoryRouter>,
  );
  return calls;
}

/**
 * Opens the menu of a tab with a right click.
 *
 * @param name - a pattern of the tab's name
 * @returns the open menu
 */
async function openMenu(name: RegExp): Promise<HTMLElement> {
  fireEvent.contextMenu(screen.getByRole("tab", { name }));
  return screen.findByRole("menu");
}

/**
 * Finds an entry of the open menu.
 *
 * @param menu - the menu
 * @param name - the entry's label, exactly
 * @returns the entry
 */
function entry(menu: HTMLElement, name: string): HTMLElement {
  const found = within(menu).getAllByRole("menuitem").find((item) => item.firstElementChild?.firstElementChild?.textContent === name);
  if (found === undefined) {
    throw new Error(`No entry "${name}"`);
  }
  return found;
}

describe("a tab's menu", () => {
  it("closes the tab, the others, those to the left and right, the saved ones and all", async () => {
    const user = userEvent.setup();
    const tabs = [documentTab(0), documentTab(1, { mark: "unsaved" }), documentTab(2), documentTab(3)];
    const { onClose } = renderRow(tabs);
    const choose = async (label: string): Promise<void> => {
      await user.click(entry(await openMenu(/Region 3/), label));
      await waitFor(() => expect(screen.queryByRole("menu")).toBeNull());
    };
    await choose("Close");
    expect(onClose).toHaveBeenLastCalledWith(["d2"], true);
    await choose("Close others");
    expect(onClose).toHaveBeenLastCalledWith(["d0", "d1", "d3"], true);
    await choose("Close to the left");
    expect(onClose).toHaveBeenLastCalledWith(["d0", "d1"], true);
    await choose("Close to the right");
    expect(onClose).toHaveBeenLastCalledWith(["d3"], true);
    await choose("Close saved");
    expect(onClose).toHaveBeenLastCalledWith(["d0", "d2", "d3"], true);
    await choose("Close all");
    expect(onClose).toHaveBeenLastCalledWith(["d0", "d1", "d2", "d3"], true);
  });

  it("keeps an entry that would do nothing in place, unavailable, with its reason, and choosing it does nothing", async () => {
    const user = userEvent.setup();
    const { onClose } = renderRow([documentTab(0, { location: null })]);
    const menu = await openMenu(/Region 1/);
    const reasons: Record<string, string> = {
      "Close others": "There are no other tabs",
      "Close to the left": "This is the first tab",
      "Close to the right": "This is the last tab",
      "Copy folder path": "It sits at the top of the project, in no folder",
    };
    for (const [label, reason] of Object.entries(reasons)) {
      const item = entry(menu, label);
      expect(item.getAttribute("aria-disabled")).toBe("true");
      const description = document.getElementById(item.getAttribute("aria-describedby") ?? "");
      expect(description?.textContent).toBe(reason);
    }
    expect(entry(menu, "Close").getAttribute("aria-disabled")).toBeNull();
    expect(entry(menu, "Close saved").getAttribute("aria-disabled")).toBeNull();
    await user.click(entry(menu, "Close to the left"));
    // The reason shows on the entry a tap or click lands on, also on a touch screen.
    expect(document.activeElement).toBe(entry(menu, "Close to the left"));
    expect(onClose).not.toHaveBeenCalled();
    expect(screen.getByRole("menu")).toBeTruthy();
  });

  it("says why closing several tabs closes nothing when the others are pinned or unsaved", async () => {
    renderRow([documentTab(0, { pinned: true }), documentTab(1, { mark: "failed" })], "d1");
    const menu = await openMenu(/Region 2/);
    const reasonOf = (label: string): string | null | undefined => document.getElementById(entry(menu, label).getAttribute("aria-describedby") ?? "")?.textContent;
    expect(reasonOf("Close others")).toBe("The other tabs are pinned");
    expect(reasonOf("Close to the left")).toBe("The tabs to the left are pinned");
    expect(reasonOf("Close saved")).toBe("Every tab is pinned or has unsaved changes");
    expect(entry(menu, "Close all but pinned").getAttribute("aria-disabled")).toBeNull();
  });

  it("keeps the preview tab, pins and unpins, and shows a document in the explorer", async () => {
    const user = userEvent.setup();
    const place: OpenTab = { id: "place:members", to: "/projects/p1/members", label: "Members", icon: Users, path: "Sonnenbach › Members", mark: null, preview: true };
    const { onKeep, onPin, onReveal } = renderRow([documentTab(0), documentTab(1, { pinned: true }), place]);
    let menu = await openMenu(/Members/);
    expect(within(menu).queryByText("Show in explorer")).toBeNull();
    expect(within(menu).queryByText("Copy name")).toBeNull();
    await user.click(entry(menu, "Keep open"));
    expect(onKeep).toHaveBeenCalledWith("place:members");
    menu = await openMenu(/Region 1/);
    expect(within(menu).queryByText("Keep open")).toBeNull();
    await user.click(entry(menu, "Pin tab"));
    expect(onPin).toHaveBeenLastCalledWith("d0", true);
    menu = await openMenu(/Region 2/);
    await user.click(entry(menu, "Unpin tab"));
    expect(onPin).toHaveBeenLastCalledWith("d1", false);
    menu = await openMenu(/Region 1/);
    await user.click(entry(menu, "Show in explorer"));
    expect(onReveal).toHaveBeenCalledWith("d0");
  });

  it("copies the name, the folder path and the link, and says so", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn(() => Promise.resolve());
    const clipboard = vi.spyOn(navigator, "clipboard", "get").mockReturnValue({ writeText } as unknown as Clipboard);
    try {
      renderRow([documentTab(0)]);
      await user.click(entry(await openMenu(/Region 1/), "Copy name"));
      await waitFor(() => expect(writeText).toHaveBeenLastCalledWith("Region 1"));
      await user.click(entry(await openMenu(/Region 1/), "Copy folder path"));
      await waitFor(() => expect(writeText).toHaveBeenLastCalledWith("Maps/North"));
      await user.click(entry(await openMenu(/Region 1/), "Copy link"));
      await waitFor(() => expect(writeText).toHaveBeenLastCalledWith(`${window.location.origin}/projects/p1/documents/d0`));
      await waitFor(() => expect(toastStore.getSnapshot().map((toast) => toast.message)).toEqual(["Name copied", "Folder path copied", "Link copied"]));
    } finally {
      clipboard.mockRestore();
    }
  });

  it("says when the browser refuses to copy", async () => {
    const user = userEvent.setup();
    const clipboard = vi.spyOn(navigator, "clipboard", "get").mockReturnValue({ writeText: () => Promise.reject(new Error("denied")) } as unknown as Clipboard);
    const command = vi.fn(() => false);
    Object.defineProperty(document, "execCommand", { configurable: true, value: command });
    try {
      renderRow([documentTab(0)]);
      await user.click(entry(await openMenu(/Region 1/), "Copy name"));
      await waitFor(() => expect(toastStore.getSnapshot().map((toast) => [toast.kind, toast.message])).toEqual([["error", "This browser did not allow copying."]]));
      expect(command).toHaveBeenCalledWith("copy");
    } finally {
      clipboard.mockRestore();
      Reflect.deleteProperty(document, "execCommand");
    }
  });

  it("opens from the keyboard with Shift+F10 or the context menu key, focuses its first entry, and gives the focus back", async () => {
    const user = userEvent.setup();
    renderRow([documentTab(0), documentTab(1)]);
    const second = screen.getByRole("tab", { name: /Region 2/ });
    expect(second.getAttribute("aria-keyshortcuts")).toContain("Shift+F10");
    act(() => second.focus());
    await user.keyboard("{Shift>}{F10}{/Shift}");
    const menu = await screen.findByRole("menu", { name: "Region 2" });
    await waitFor(() => expect(document.activeElement).toBe(entry(menu, "Close")));
    await user.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("menu")).toBeNull());
    expect(document.activeElement).toBe(second);
    fireEvent.keyDown(second, { key: "ContextMenu" });
    expect(await screen.findByRole("menu", { name: "Region 2" })).toBeTruthy();
  });

  it("moves the focus to the tab the menu was opened on after closing the others from the keyboard", async () => {
    const user = userEvent.setup();
    const tabs = [documentTab(0), documentTab(1), documentTab(2)];
    const onClose = vi.fn();
    const { rerender } = render(
      <MemoryRouter>
        <EditorTabs tabs={tabs} activeId="d0" onClose={onClose} onKeep={() => undefined} />
      </MemoryRouter>,
    );
    act(() => screen.getByRole("tab", { name: /Region 2/ }).focus());
    await user.keyboard("{Shift>}{F10}{/Shift}");
    const menu = await screen.findByRole("menu");
    await waitFor(() => expect(document.activeElement).toBe(entry(menu, "Close")));
    await user.keyboard("{ArrowDown}{Enter}");
    expect(onClose).toHaveBeenCalledWith(["d0", "d2"], true);
    rerender(
      <MemoryRouter>
        <EditorTabs tabs={[documentTab(1)]} activeId="d1" onClose={onClose} onKeep={() => undefined} />
      </MemoryRouter>,
    );
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("tab", { name: /Region 2/ })));
  });

  it("opens on a long press on a touch screen", async () => {
    vi.useFakeTimers();
    renderRow([documentTab(0)]);
    const wrapper = screen.getByRole("tab", { name: /Region 1/ }).parentElement as HTMLElement;
    fireEvent.pointerDown(wrapper, { pointerType: "touch", clientX: 20, clientY: 10 });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(800);
    });
    vi.useRealTimers();
    expect(await screen.findByRole("menu", { name: "Region 1" })).toBeTruthy();
  });

  it("closes the tab in front with Alt+W, also from the panel", () => {
    const { onClose } = renderRow([documentTab(0), documentTab(1)], "d1");
    fireEvent.keyDown(document.body, { key: "w", code: "KeyW", altKey: true });
    expect(onClose).toHaveBeenCalledWith(["d1"], true);
    onClose.mockClear();
    fireEvent.keyDown(document.body, { key: "w", code: "KeyW", altKey: true, ctrlKey: true });
    expect(onClose).not.toHaveBeenCalled();
  });

  it("marks a pinned tab, and its pin unpins it", async () => {
    const user = userEvent.setup();
    const { onPin, onClose } = renderRow([documentTab(0, { pinned: true }), documentTab(1)]);
    const pinned = screen.getByRole("tab", { name: /Region 1.*pinned/ });
    const slot = pinned.parentElement?.querySelector<HTMLButtonElement>("button[data-slot]");
    expect(slot?.dataset.slot).toBe("unpin");
    expect(slot?.title).toBe("Unpin Region 1");
    await user.click(slot as HTMLButtonElement);
    expect(onPin).toHaveBeenCalledWith("d0", false);
    expect(onClose).not.toHaveBeenCalled();
  });

  it("speaks German and Japanese, with the keyboard's own key names", async () => {
    await i18n.changeLanguage("de");
    renderRow([documentTab(0), documentTab(1)]);
    let menu = await openMenu(/Region 1/);
    expect(entry(menu, "Andere schließen")).toBeTruthy();
    expect(entry(menu, "Links davon schließen").getAttribute("aria-disabled")).toBe("true");
    expect(within(menu).getByText("Alt+W")).toBeTruthy();
    cleanup();
    await i18n.changeLanguage("ja");
    renderRow([documentTab(0), documentTab(1)]);
    menu = await openMenu(/Region 1/);
    expect(entry(menu, "右側のタブを閉じる")).toBeTruthy();
  });
});
