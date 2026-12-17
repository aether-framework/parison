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
 * Tests of the dropdown and context menus: their material and their keyboard behavior.
 *
 * @packageDocumentation
 */

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { afterEach, describe, expect, test, vi } from "vitest";

import { MENU_CONTENT, MENU_ITEM } from "../lib/classes.ts";
import { ContextMenu, DropdownMenu } from "./menus.tsx";

afterEach(() => {
  cleanup();
});

describe("DropdownMenu", () => {
  test("opens from the keyboard, moves with the arrow keys, chooses with Enter and returns the focus", async () => {
    const user = userEvent.setup();
    const rename = vi.fn();
    const remove = vi.fn();
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Label>Entry</DropdownMenu.Label>
          <DropdownMenu.Item onSelect={rename}>Rename</DropdownMenu.Item>
          <DropdownMenu.Separator />
          <DropdownMenu.Item onSelect={remove}>Remove</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    const trigger = screen.getByRole("button", { name: "More" });
    trigger.focus();
    await user.keyboard("{Enter}");
    const menu = screen.getByRole("menu");
    expect(menu.className).toContain("glass-pane-strong");
    expect(document.activeElement).toBe(screen.getByRole("menuitem", { name: "Rename" }));
    await user.keyboard("{ArrowDown}");
    expect(document.activeElement).toBe(screen.getByRole("menuitem", { name: "Remove" }));
    await user.keyboard("{Enter}");
    expect(remove).toHaveBeenCalledTimes(1);
    expect(rename).not.toHaveBeenCalled();
    expect(screen.queryByRole("menu")).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  test("closes on Escape without choosing", async () => {
    const user = userEvent.setup();
    const choose = vi.fn();
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Item onSelect={choose}>Rename</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    screen.getByRole("button", { name: "More" }).focus();
    await user.keyboard("{Enter}");
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("menu")).toBeNull();
    expect(choose).not.toHaveBeenCalled();
  });

  test("wears the menu classes and merges the caller's last", () => {
    render(
      <DropdownMenu.Root open>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content className="min-w-64 p-2">
          <DropdownMenu.Item className="text-destructive">Remove</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    const menu = screen.getByRole("menu");
    for (const name of MENU_CONTENT.split(" ").filter((name) => name !== "p-1")) {
      expect(menu.classList.contains(name)).toBe(true);
    }
    expect(menu.classList.contains("p-2")).toBe(true);
    expect(menu.classList.contains("p-1")).toBe(false);
    const item = screen.getByRole("menuitem", { name: "Remove" });
    expect(item.className).toContain(MENU_ITEM.split(" ")[0]);
    expect(item.classList.contains("text-destructive")).toBe(true);
  });

  test("ticks the chosen radio entry and the checked checkbox entry", () => {
    render(
      <DropdownMenu.Root open>
        <DropdownMenu.Trigger>View</DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.CheckboxItem checked>Show notes</DropdownMenu.CheckboxItem>
          <DropdownMenu.RadioGroup value="de">
            <DropdownMenu.RadioItem value="en">English</DropdownMenu.RadioItem>
            <DropdownMenu.RadioItem value="de">German</DropdownMenu.RadioItem>
          </DropdownMenu.RadioGroup>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    expect(screen.getByRole("menuitemcheckbox", { name: "Show notes" }).getAttribute("aria-checked")).toBe("true");
    expect(screen.getByRole("menuitemradio", { name: "German" }).getAttribute("aria-checked")).toBe("true");
    expect(screen.getByRole("menuitemradio", { name: "English" }).getAttribute("aria-checked")).toBe("false");
    expect(screen.getByRole("menuitemradio", { name: "German" }).querySelector("svg")).not.toBeNull();
    expect(screen.getByRole("menuitemradio", { name: "English" }).querySelector("svg")).toBeNull();
  });
});

describe("ContextMenu", () => {
  test("opens on the context menu event and chooses an entry", async () => {
    const user = userEvent.setup();
    const open = vi.fn();
    render(
      <ContextMenu.Root>
        <ContextMenu.Trigger>
          <div>Row</div>
        </ContextMenu.Trigger>
        <ContextMenu.Content>
          <ContextMenu.Item onSelect={open}>Open</ContextMenu.Item>
        </ContextMenu.Content>
      </ContextMenu.Root>,
    );
    fireEvent.contextMenu(screen.getByText("Row"));
    const menu = screen.getByRole("menu");
    expect(menu.className).toContain("glass-pane-strong");
    await user.click(screen.getByRole("menuitem", { name: "Open" }));
    expect(open).toHaveBeenCalledTimes(1);
  });
});
