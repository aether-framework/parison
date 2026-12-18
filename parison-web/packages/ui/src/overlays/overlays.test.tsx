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
 * Tests of the kit's tooltip, popover and tabs, and of the portal container every overlay of the kit uses.
 *
 * @packageDocumentation
 */

import { patience } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { Button } from "../controls/button.tsx";
import { MENU_ITEM } from "../lib/classes.ts";
import { Combobox } from "../controls/combobox.tsx";
import { IconButton } from "../controls/icon-button.tsx";
import { Input, Label } from "../controls/input.tsx";
import { ContextMenu, DropdownMenu } from "./menus.tsx";
import { Popover } from "./popover.tsx";
import { PortalContainerProvider } from "./portal.tsx";
import { Select } from "../controls/select.tsx";
import { Tabs } from "../controls/tabs.tsx";
import { Tooltip } from "./tooltip.tsx";

afterEach(() => {
  cleanup();
});

/** How long a test waits for an overlay to appear or go. */
const SETTLE = { timeout: patience(1_000) };

describe("Tooltip", () => {
  test("shows its hint on keyboard focus, describes the control by it and hides on Escape", async () => {
    const user = userEvent.setup();
    render(
      <>
        <button type="button">Before</button>
        <Tooltip content="Only rows with a missing text">
          <Button>Missing only</Button>
        </Tooltip>
      </>,
    );
    await user.tab();
    await user.tab();
    const control = screen.getByRole("button", { name: "Missing only" });
    expect(document.activeElement).toBe(control);
    const hint = await screen.findByRole("tooltip", {}, SETTLE);
    expect(hint.textContent).toBe("Only rows with a missing text");
    expect(document.getElementById(control.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Only rows with a missing text");
    await user.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("tooltip")).toBeNull(), SETTLE);
    expect(document.activeElement).toBe(control);
  });

  test("shows a hint its caller opens, and asks the caller to close it on Escape", async () => {
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    const { rerender } = render(
      <Tooltip content="Access is limited" open onOpenChange={onOpenChange}>
        <span>Lock</span>
      </Tooltip>,
    );
    expect((await screen.findByRole("tooltip", {}, SETTLE)).textContent).toBe("Access is limited");
    await user.keyboard("{Escape}");
    expect(onOpenChange).toHaveBeenCalledWith(false);
    rerender(
      <Tooltip content="Access is limited" open={false} onOpenChange={onOpenChange}>
        <span>Lock</span>
      </Tooltip>,
    );
    await waitFor(() => expect(screen.queryByRole("tooltip")).toBeNull(), SETTLE);
  });

  test("lets an icon button show its label as the kit's tooltip instead of the browser's", async () => {
    const user = userEvent.setup();
    const { rerender } = render(<IconButton label="Add entry" icon={<span />} />);
    expect(screen.getByRole("button", { name: "Add entry" }).getAttribute("title")).toBe("Add entry");
    rerender(<IconButton label="Add entry" icon={<span />} tooltip />);
    const button = screen.getByRole("button", { name: "Add entry" });
    expect(button.hasAttribute("title")).toBe(false);
    await user.tab();
    expect((await screen.findByRole("tooltip", {}, SETTLE)).textContent).toBe("Add entry");
  });
});

describe("Popover", () => {
  test("opens from its trigger, moves the focus in, and gives it back on Escape", async () => {
    const user = userEvent.setup();
    render(
      <Popover.Root>
        <Popover.Trigger asChild>
          <Button variant="outline">Filter</Button>
        </Popover.Trigger>
        <Popover.Content aria-label="Filter" className="w-72">
          <Label htmlFor="key">Key</Label>
          <Input id="key" />
        </Popover.Content>
      </Popover.Root>,
    );
    const trigger = screen.getByRole("button", { name: "Filter" });
    expect(trigger.getAttribute("aria-expanded")).toBe("false");
    await user.click(trigger);
    const pane = screen.getByRole("dialog", { name: "Filter" });
    expect(trigger.getAttribute("aria-expanded")).toBe("true");
    expect(pane.className).toContain("glass-pane-strong");
    expect(pane.className).toContain("w-72");
    await waitFor(() => expect(pane.contains(document.activeElement)).toBe(true), SETTLE);
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).toBeNull();
    await waitFor(() => expect(document.activeElement).toBe(trigger), SETTLE);
  });
});

describe("Tabs", () => {
  test("is a tab list with one stop, moves with the arrow keys and names each panel by its tab", async () => {
    const user = userEvent.setup();
    render(
      <>
        <button type="button">Before</button>
        <Tabs.Root defaultValue="texts">
          <Tabs.List aria-label="Views">
            <Tabs.Trigger value="texts">Texts</Tabs.Trigger>
            <Tabs.Trigger value="history">History</Tabs.Trigger>
            <Tabs.Trigger value="notes" disabled>
              Notes
            </Tabs.Trigger>
          </Tabs.List>
          <Tabs.Content value="texts">All texts</Tabs.Content>
          <Tabs.Content value="history">All changes</Tabs.Content>
        </Tabs.Root>
      </>,
    );
    expect(screen.getByRole("tablist", { name: "Views" })).toBeTruthy();
    await user.tab();
    await user.tab();
    const texts = screen.getByRole("tab", { name: "Texts" });
    expect(document.activeElement).toBe(texts);
    expect(texts.getAttribute("aria-selected")).toBe("true");
    expect(screen.getByRole("tabpanel", { name: "Texts" }).textContent).toBe("All texts");
    await user.keyboard("{ArrowRight}");
    const history = screen.getByRole("tab", { name: "History" });
    expect(document.activeElement).toBe(history);
    expect(history.getAttribute("aria-selected")).toBe("true");
    expect(screen.getByRole("tabpanel", { name: "History" }).textContent).toBe("All changes");
    await user.keyboard("{ArrowRight}");
    expect(document.activeElement).toBe(texts);
    await user.tab();
    expect(document.activeElement).toBe(screen.getByRole("tabpanel", { name: "Texts" }));
  });
});

describe("the menus' parts", () => {
  test("wear every class of the entry material and carry their names", () => {
    render(
      <DropdownMenu.Root open>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Item>Rename</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    const item = screen.getByRole("menuitem", { name: "Rename" });
    for (const name of MENU_ITEM.split(" ")) {
      expect(item.classList.contains(name)).toBe(true);
    }
    expect(DropdownMenu.Item.displayName).toBe("DropdownMenu.Item");
    expect(ContextMenu.SubContent.displayName).toBe("ContextMenu.SubContent");
    expect(Popover.Content.displayName).toBe("Popover.Content");
    expect(Tabs.Trigger.displayName).toBe("Tabs.Trigger");
  });

  test("mount a forced menu with its portal", () => {
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content forceMount hidden>
          <DropdownMenu.Item>Rename</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    expect(document.body.querySelector("[role=menu]")).not.toBeNull();
  });
});

describe("PortalContainerProvider", () => {
  /** The containers the tests created, removed after each test. */
  const containers: HTMLElement[] = [];

  /**
   * Renders a tree below a provider whose container is a fresh element at the end of the body.
   *
   * @param tree - the tree
   * @returns the container
   */
  function renderInto(tree: ReactElement): HTMLElement {
    const container = document.createElement("div");
    document.body.append(container);
    containers.push(container);
    render(<PortalContainerProvider container={container}>{tree}</PortalContainerProvider>);
    return container;
  }

  afterEach(() => {
    cleanup();
    for (const container of containers.splice(0)) {
      container.remove();
    }
  });

  test("receives a menu", () => {
    const container = renderInto(
      <DropdownMenu.Root open>
        <DropdownMenu.Trigger>More</DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Item>Rename</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    expect(container.contains(screen.getByRole("menu"))).toBe(true);
  });

  test("receives a popover", () => {
    const container = renderInto(
      <Popover.Root defaultOpen>
        <Popover.Trigger>Open</Popover.Trigger>
        <Popover.Content aria-label="Pane">Inside</Popover.Content>
      </Popover.Root>,
    );
    expect(container.contains(screen.getByRole("dialog", { name: "Pane" }))).toBe(true);
  });

  test("receives a tooltip", async () => {
    const container = renderInto(
      <Tooltip content="Hint">
        <button type="button">Hinted</button>
      </Tooltip>,
    );
    screen.getByRole("button", { name: "Hinted" }).focus();
    expect(container.contains(await screen.findByRole("tooltip", {}, SETTLE))).toBe(true);
  });

  test("receives a select's list", async () => {
    const container = renderInto(<Select aria-label="Role" value="A" onValueChange={() => undefined} options={[{ value: "A", label: "A" }]} />);
    fireEvent.keyDown(screen.getByRole("combobox", { name: "Role" }), { key: "Enter" });
    await waitFor(() => expect(container.contains(screen.getByRole("listbox", { name: "Role" }))).toBe(true), SETTLE);
  });

  test("receives a combobox's list", async () => {
    const user = userEvent.setup();
    const container = renderInto(
      <Combobox aria-label="Language" value={null} onValueChange={() => undefined} options={[{ value: "de", label: "German" }]} />,
    );
    await user.click(screen.getByRole("combobox", { name: "Language" }));
    expect(container.contains(screen.getByRole("listbox", { name: "Language" }))).toBe(true);
  });
});
