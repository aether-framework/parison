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
 * Tests of the side chevron: it points where a menu or popover really opens, also when Radix flips the content away
 * from the window's bottom or right edge, and it keeps that side once the content has closed.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { Direction } from "radix-ui";
import { afterEach, beforeEach, describe, expect, test } from "vitest";

import { Combobox } from "./combobox.tsx";
import { ContextMenu, DropdownMenu } from "../overlays/menus.tsx";
import { Popover } from "../overlays/popover.tsx";
import { Select } from "./select.tsx";
import { SideChevron } from "./side-chevron.tsx";

/** The window the tests lay out in: 800 × 600 px. */
const VIEW = { width: 800, height: 600 } as const;

/** The size every floating content element claims: large enough that it cannot fit below or beside a trigger at an edge. */
const CONTENT = { width: 240, height: 260 } as const;

/** Where each trigger sits, by its `data-place`; elements without one are 0 × 0 at the origin. */
const PLACES: Record<string, { x: number; y: number; width: number; height: number }> = {
  top: { x: 40, y: 20, width: 120, height: 28 },
  bottom: { x: 40, y: VIEW.height - 40, width: 120, height: 28 },
  "bottom-right": { x: VIEW.width - 130, y: VIEW.height - 40, width: 120, height: 28 },
};

/** The real `getBoundingClientRect`, restored after each test. */
const original = HTMLElement.prototype.getBoundingClientRect;

/** The real offset sizes, restored after each test. */
const offsets = {
  width: Object.getOwnPropertyDescriptor(HTMLElement.prototype, "offsetWidth"),
  height: Object.getOwnPropertyDescriptor(HTMLElement.prototype, "offsetHeight"),
};

/**
 * Whether an element is the floating content of a menu or popover, or its wrapper.
 *
 * @param element - the element
 * @returns whether it floats
 */
function floats(element: HTMLElement): boolean {
  return element.matches("[data-radix-popper-content-wrapper], [data-radix-popper-content-wrapper] > *");
}

/**
 * Builds a rectangle.
 *
 * @param x - the left edge
 * @param y - the top edge
 * @param width - the width
 * @param height - the height
 * @returns the rectangle
 */
function rect(x: number, y: number, width: number, height: number): DOMRect {
  return { x, y, width, height, top: y, left: x, right: x + width, bottom: y + height, toJSON: () => ({}) } as DOMRect;
}

beforeEach(() => {
  Object.defineProperty(document.documentElement, "clientWidth", { configurable: true, value: VIEW.width });
  Object.defineProperty(document.documentElement, "clientHeight", { configurable: true, value: VIEW.height });
  Object.defineProperty(window, "innerWidth", { configurable: true, value: VIEW.width });
  Object.defineProperty(window, "innerHeight", { configurable: true, value: VIEW.height });
  // Floating UI measures the content by its offset size; happy-dom lays nothing out, so the content claims its size.
  Object.defineProperty(HTMLElement.prototype, "offsetWidth", {
    configurable: true,
    get(this: HTMLElement): number {
      return floats(this) ? CONTENT.width : 0;
    },
  });
  Object.defineProperty(HTMLElement.prototype, "offsetHeight", {
    configurable: true,
    get(this: HTMLElement): number {
      return floats(this) ? CONTENT.height : 0;
    },
  });
  HTMLElement.prototype.getBoundingClientRect = function (this: HTMLElement): DOMRect {
    const place = this.closest<HTMLElement>("[data-place]")?.dataset.place;
    if (place !== undefined && PLACES[place] !== undefined) {
      const { x, y, width, height } = PLACES[place];
      return rect(x, y, width, height);
    }
    if (floats(this)) {
      return rect(0, 0, CONTENT.width, CONTENT.height);
    }
    // A submenu's entry: inside its menu, at the menu's own far edge.
    const entry = this.closest<HTMLElement>("[data-entry]");
    if (entry !== null) {
      const x = entry.dataset.entry === "right" ? VIEW.width - CONTENT.width - 10 : 20;
      return rect(x, 100, CONTENT.width - 8, 28);
    }
    return rect(0, 0, 0, 0);
  };
});

afterEach(() => {
  cleanup();
  HTMLElement.prototype.getBoundingClientRect = original;
  for (const [name, descriptor] of [["offsetWidth", offsets.width], ["offsetHeight", offsets.height]] as const) {
    if (descriptor === undefined) {
      Reflect.deleteProperty(HTMLElement.prototype, name);
    } else {
      Object.defineProperty(HTMLElement.prototype, name, descriptor);
    }
  }
});

/**
 * The side the chevron inside an element shows.
 *
 * @param element - the element that holds the chevron
 * @returns the chevron's side
 */
function chevronSide(element: HTMLElement): string | null {
  return element.querySelector("svg[data-side]")?.getAttribute("data-side") ?? null;
}

describe("SideChevron", () => {
  test("points to the side asked for outside an overlay, and to the end of the line by default in a submenu", () => {
    render(
      <>
        <span data-testid="plain">
          <SideChevron side="top" />
        </span>
        <span data-testid="end">
          <SideChevron side="end" />
        </span>
        <Direction.Provider dir="rtl">
          <span data-testid="rtl">
            <SideChevron side="end" />
          </span>
        </Direction.Provider>
      </>,
    );
    expect(chevronSide(screen.getByTestId("plain"))).toBe("top");
    expect(chevronSide(screen.getByTestId("end"))).toBe("right");
    expect(chevronSide(screen.getByTestId("rtl"))).toBe("left");
  });

  test("follows a dropdown menu that flips up at the window's bottom edge, and keeps the side once closed", async () => {
    const user = userEvent.setup();
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger data-place="bottom">
          Show
          <SideChevron side="bottom" />
        </DropdownMenu.Trigger>
        <DropdownMenu.Content side="bottom">
          <DropdownMenu.Item>Missing</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    const trigger = screen.getByRole("button", { name: "Show" });
    expect(chevronSide(trigger)).toBe("bottom");
    await user.click(trigger);
    const menu = await screen.findByRole("menu");
    await waitFor(() => expect(menu.getAttribute("data-side")).toBe("top"));
    await waitFor(() => expect(chevronSide(trigger)).toBe("top"));
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("menu")).toBeNull();
    expect(chevronSide(trigger)).toBe("top");
  });

  test("stays down for a menu that has room below", async () => {
    const user = userEvent.setup();
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger data-place="top">
          Show
          <SideChevron />
        </DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Item>Missing</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    const trigger = screen.getByRole("button", { name: "Show" });
    await user.click(trigger);
    const menu = await screen.findByRole("menu");
    await waitFor(() => expect(menu.getAttribute("data-side")).toBe("bottom"));
    expect(chevronSide(trigger)).toBe("bottom");
  });

  test("follows a popover that flips up at the window's bottom edge", async () => {
    const user = userEvent.setup();
    render(
      <Popover.Root>
        <Popover.Trigger data-place="bottom-right">
          Filter
          <SideChevron side="bottom" />
        </Popover.Trigger>
        <Popover.Content aria-label="Filter">Only missing</Popover.Content>
      </Popover.Root>,
    );
    const trigger = screen.getByRole("button", { name: "Filter" });
    await user.click(trigger);
    const pane = await screen.findByRole("dialog", { name: "Filter" });
    await waitFor(() => expect(pane.getAttribute("data-side")).toBe("top"));
    await waitFor(() => expect(chevronSide(trigger)).toBe("top"));
  });

  test("turns a dropdown submenu's arrow to the left when the menu sits against the window's right edge", async () => {
    const user = userEvent.setup();
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger data-place="top">Columns</DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Sub>
            <DropdownMenu.SubTrigger data-entry="right">Languages</DropdownMenu.SubTrigger>
            <DropdownMenu.SubContent>
              <DropdownMenu.Item>Japanese</DropdownMenu.Item>
            </DropdownMenu.SubContent>
          </DropdownMenu.Sub>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    await user.click(screen.getByRole("button", { name: "Columns" }));
    const entry = await screen.findByRole("menuitem", { name: "Languages" });
    expect(chevronSide(entry)).toBe("right");
    entry.focus();
    await user.keyboard("{ArrowRight}");
    const menus = await screen.findAllByRole("menu");
    const sub = menus[menus.length - 1];
    await waitFor(() => expect(sub?.getAttribute("data-side")).toBe("left"));
    await waitFor(() => expect(chevronSide(entry)).toBe("left"));
  });

  test("turns a context submenu's arrow to the left when the menu sits against the window's right edge", async () => {
    render(
      <ContextMenu.Root>
        <ContextMenu.Trigger data-place="bottom-right">Row</ContextMenu.Trigger>
        <ContextMenu.Content>
          <ContextMenu.Sub>
            <ContextMenu.SubTrigger data-entry="right">Move to</ContextMenu.SubTrigger>
            <ContextMenu.SubContent>
              <ContextMenu.Item>Done</ContextMenu.Item>
            </ContextMenu.SubContent>
          </ContextMenu.Sub>
        </ContextMenu.Content>
      </ContextMenu.Root>,
    );
    const row = screen.getByText("Row");
    act(() => {
      row.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, clientX: VIEW.width - 20, clientY: 100 }));
    });
    const entry = await screen.findByRole("menuitem", { name: "Move to" });
    expect(chevronSide(entry)).toBe("right");
    const user = userEvent.setup();
    entry.focus();
    await user.keyboard("{ArrowRight}");
    const menus = await screen.findAllByRole("menu");
    const sub = menus[menus.length - 1];
    await waitFor(() => expect(sub?.getAttribute("data-side")).toBe("left"));
    await waitFor(() => expect(chevronSide(entry)).toBe("left"));
  });

  test("gives the select and the combobox the neutral selector icon, which promises a choice, not a direction", () => {
    render(
      <>
        <Select aria-label="Role" value="" onValueChange={() => undefined} options={[{ value: "EDITOR", label: "Editor" }]} />
        <Combobox aria-label="Language" value={null} onValueChange={() => undefined} options={[{ value: "ja", label: "Japanese" }]} />
      </>,
    );
    const icons = [...document.querySelectorAll("svg")].map((icon) => icon.getAttribute("class") ?? "");
    expect(icons).toHaveLength(2);
    for (const icon of icons) {
      expect(icon).toContain("lucide-chevrons-up-down");
      expect(icon).not.toMatch(/rotate/);
    }
  });

  test("never turns on open: the chevron is swapped, not rotated", async () => {
    const user = userEvent.setup();
    render(
      <DropdownMenu.Root>
        <DropdownMenu.Trigger data-place="top">
          Show
          <SideChevron />
        </DropdownMenu.Trigger>
        <DropdownMenu.Content>
          <DropdownMenu.Item>Missing</DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Root>,
    );
    const trigger = screen.getByRole("button", { name: "Show" });
    await user.click(trigger);
    await screen.findByRole("menu");
    expect(trigger.querySelector("svg")?.getAttribute("class") ?? "").not.toMatch(/rotate/);
  });
});
