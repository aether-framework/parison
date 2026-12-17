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
 * Tests of the editor's tab row: it marks unsaved and failed saves, names the preview tab and keeps every tab
 * reachable when they do not fit. The explorer's tree has its own tests in `ProjectTree.test.tsx`.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Users } from "lucide-react";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import { EditorTabs, type OpenTab } from "@/editor/tabs/EditorTabs";

afterEach(() => {
  cleanup();
});

/**
 * Builds open tabs of the map module.
 *
 * @param count - how many
 * @returns the tabs
 */
function tabs(count: number): OpenTab[] {
  return Array.from({ length: count }, (_, index) => ({
    id: `d${index}`,
    to: `/projects/p1/documents/d${index}`,
    label: `Region ${index + 1}`,
    icon: Users,
    color: "var(--identity-1)",
    path: `Sonnenbach › Maps › Region ${index + 1}`,
    mark: index === 1 ? ("unsaved" as const) : index === 2 ? ("failed" as const) : null,
  }));
}

describe("the tab row", () => {
  it("names unsaved and failed saves, and closes a tab with Delete", async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <MemoryRouter>
        <EditorTabs tabs={tabs(3)} activeId="d0" onClose={onClose} onKeep={() => undefined} />
      </MemoryRouter>,
    );
    expect(screen.getByRole("tab", { name: /Region 2.*unsaved changes/ })).toBeTruthy();
    expect(screen.getByRole("tab", { name: /Region 3.*not saved/ })).toBeTruthy();
    act(() => screen.getByRole("tab", { name: /Region 1/ }).focus());
    await user.keyboard("{ArrowRight}{Delete}");
    expect(onClose).toHaveBeenCalledWith(["d1"], true);
  });

  it("says which tab is the preview, and keeps it on a double click or on Enter while it is in front", async () => {
    const user = userEvent.setup();
    const onKeep = vi.fn();
    const row: OpenTab[] = [
      ...tabs(1),
      { id: "place:members", to: "/projects/p1/members", label: "Members", icon: Users, path: "Sonnenbach › Members", mark: null, preview: true },
    ];
    const { rerender } = render(
      <MemoryRouter>
        <EditorTabs tabs={row} activeId="d0" onClose={() => undefined} onKeep={onKeep} />
      </MemoryRouter>,
    );
    const members = screen.getByRole("tab", { name: /Members.*preview, the next place you open replaces it/ });
    expect(members.getAttribute("aria-keyshortcuts")).toBe("Delete Enter Shift+F10");
    expect(members.querySelector(".italic")?.textContent).toBe("Members");
    expect(screen.getByRole("tab", { name: /Region 1/ }).querySelector(".italic")).toBeNull();
    await user.dblClick(members);
    expect(onKeep).toHaveBeenCalledWith("place:members");
    onKeep.mockClear();
    act(() => members.focus());
    await user.keyboard("{Enter}");
    expect(onKeep).not.toHaveBeenCalled();
    rerender(
      <MemoryRouter>
        <EditorTabs tabs={row} activeId="place:members" onClose={() => undefined} onKeep={onKeep} />
      </MemoryRouter>,
    );
    act(() => screen.getByRole("tab", { name: /Members/ }).focus());
    await user.keyboard("{Enter}");
    expect(onKeep).toHaveBeenCalledWith("place:members");
  });

  it("keeps nine tabs at 1280 pixels reachable through the list of all tabs", async () => {
    const user = userEvent.setup();
    // happy-dom lays nothing out: give every tab its narrowest width and the row the width of a 1280 pixel window's editor.
    const widths = vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockImplementation(function (this: HTMLElement) {
      return this.getAttribute("role") === "presentation" ? 112 : 0;
    });
    const lefts = vi.spyOn(HTMLElement.prototype, "offsetLeft", "get").mockImplementation(function (this: HTMLElement) {
      return this.parentElement === null ? 0 : Array.from(this.parentElement.children).indexOf(this) * 112;
    });
    const client = vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockImplementation(function (this: HTMLElement) {
      return this.getAttribute("role") === "tablist" ? 900 : 0;
    });
    try {
      render(
        <MemoryRouter>
          <EditorTabs tabs={tabs(9)} activeId="d0" onClose={() => undefined} onKeep={() => undefined} />
        </MemoryRouter>,
      );
      const more = await screen.findByRole("button", { name: /All open tabs, 1 more/ });
      await user.click(more);
      const items = await screen.findAllByRole("menuitemradio");
      expect(items).toHaveLength(9);
      expect(items[8]?.textContent).toContain("Region 9");
    } finally {
      widths.mockRestore();
      lefts.mockRestore();
      client.mockRestore();
    }
  });
});
