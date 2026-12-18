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
 * Tests the editor of a conversation as a person uses it: by the keyboard alone, beside a colleague, and when what
 * they may do changes while they work.
 *
 * @packageDocumentation
 */

import type { HistorySource } from "@parison/module-sdk";
import { patience } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { DialogContent, NodeJson } from "./script/document.ts";
import { Characters, openDialog } from "./testing/openDialog.tsx";

/** Two people who talk. */
const CAST: DialogContent["cast"] = [
  { id: "mira", who: { extra: "Mira" } },
  { id: "you", who: { player: true } },
];

/** A line, a choice with two lines in its first answer, and a part of a module that is turned off. */
const NODES: readonly NodeJson[] = [
  { id: "a", kind: "line", line: { speaker: "mira" } },
  { id: "q", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
  { id: "b", kind: "line", line: { speaker: "mira" }, in: { node: "q", outcome: "yes" } },
  { id: "c", kind: "line", line: { speaker: "you" }, in: { node: "q", outcome: "yes" } },
  { id: "z", kind: "line", line: { speaker: "you" } },
  { id: "odd", kind: "contributed", payload: { $payload: "acme.sky:fireworks", version: 7, z: 1, data: { rockets: 12 } }, extra: [1, { b: null }] } as NodeJson,
];

/** What the shell's undo and redo reach. */
const shell: { source: HistorySource | null } = { source: null };

vi.mock(import("@parison/module-sdk"), async (original) => ({ ...(await original()), useHistorySource: (source) => void (shell.source = source) }));

afterEach(() => cleanup());

describe("by the keyboard alone", () => {
  test("an empty conversation has one free row, and Enter writes line after line with alternating speakers", async () => {
    const { view, dialog, focus, at, keys } = await openDialog({ cast: CAST });
    expect(keys()).toEqual(["+"]);
    focus("+");
    await view.user.keyboard("{Enter}{Enter}{Enter}");
    const lines = dialog().nodes;
    expect(lines.map((node) => node.kind)).toEqual(["line", "line", "line"]);
    expect(lines.map((node) => (node.line as { readonly speaker?: string }).speaker)).toEqual(["mira", "you", "mira"]);
    expect(new Set(lines.map((node) => node.id)).size).toBe(3);
    expect(at()).toBe(lines[2]?.id);
  });

  test("the arrows walk, Tab enters an answer and Shift+Tab leaves it", async () => {
    const { view, focus, at, keys } = await openDialog({ cast: CAST, nodes: NODES });
    expect(keys()).toEqual(["a", "q", "q/yes", "b", "c", "q/no", "q/no+", "z", "odd", "+"]);
    focus("a");
    await view.user.keyboard("{ArrowDown}{ArrowDown}");
    expect(at()).toBe("q/yes");
    await view.user.keyboard("{Tab}");
    expect(at()).toBe("b");
    await view.user.keyboard("{Shift>}{Tab}{/Shift}");
    expect(at()).toBe("q/yes");
    await view.user.keyboard("{End}");
    expect(at()).toBe("+");
    await view.user.keyboard("{Home}");
    expect(at()).toBe("a");
  });

  test("the left arrow hides what is inside and says how much, and the right one shows it", async () => {
    const { view, focus, row, keys } = await openDialog({ cast: CAST, nodes: NODES });
    focus("q");
    expect(row("q").getAttribute("aria-expanded")).toBe("true");
    await view.user.keyboard("{ArrowLeft}");
    expect(keys()).toEqual(["a", "q", "z", "odd", "+"]);
    expect(row("q").getAttribute("aria-expanded")).toBe("false");
    expect(row("q").textContent).toContain("2 parts hidden");
    await view.user.keyboard("{ArrowRight}");
    expect(keys()).toContain("b");
  });

  test("a part moves with Alt and the arrows, stays marked, and the move is said", async () => {
    const { view, focus, at, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    focus("z");
    await view.user.keyboard("{Alt>}{ArrowUp}{/Alt}");
    expect(dialog().nodes.filter((node) => node.in === undefined).map((node) => node.id)).toEqual(["a", "z", "q", "odd"]);
    expect(at()).toBe("z");
    expect(view.container.textContent).toContain("now 2 of 5, level 1");
  });

  test("Alt+Enter opens the menu, its first entry adds, and Escape only closes it", async () => {
    const { view, focus, at, ids } = await openDialog({ cast: CAST, nodes: NODES });
    focus("a");
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.findByRole("menu");
    await view.user.keyboard("{Escape}");
    expect(ids()).toEqual(NODES.map((node) => node.id));
    expect(at()).toBe("a");
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.user.click(await view.findByRole("menuitem", { name: "Answers to choose from" }));
    expect(ids()).toHaveLength(NODES.length + 1);
    await vi.waitFor(() => expect(at()).toMatch(/\/.+/), patience(1_000));
  });

  test("a name half typed is gone with Escape and stored with Enter, and the keyboard is back on the row", async () => {
    const { view, focus, at, dialog } = await openDialog({ cast: CAST, nodes: [...NODES, { id: "end", kind: "end" }] });
    focus("end");
    await view.user.keyboard("{F2}");
    const field = await view.findByRole("textbox", { name: "What do you call this part?" });
    expect(document.activeElement).toBe(field);
    await view.user.keyboard("The wr{Escape}");
    expect(at()).toBe("end");
    expect(dialog().nodes.at(-1)?.name).toBeUndefined();
    await view.user.keyboard("{F2}The end{Enter}");
    expect(dialog().nodes.at(-1)?.name).toBe("The end");
    expect(at()).toBe("end");
  });

  test("every row says what it is, where it stands and how deep", async () => {
    const { view, row } = await openDialog({ cast: CAST, nodes: NODES });
    const tree = view.getByRole("tree", { name: "The conversation Document" });
    expect(within(tree).getAllByRole("treeitem").every((each) => ["aria-level", "aria-posinset", "aria-setsize"].every((name) => each.hasAttribute(name)))).toBe(true);
    expect(within(tree).getByRole("treeitem", { name: /^Mira Line 1$/ })).toBe(row("a"));
    expect([row("b").getAttribute("aria-level"), row("b").getAttribute("aria-posinset"), row("b").getAttribute("aria-setsize")]).toEqual(["3", "1", "2"]);
    expect(view.container.querySelectorAll('[role="treeitem"][tabindex="0"]')).toHaveLength(1);
  });
});

describe("removing", () => {
  test("a choice says how many parts go with it, and undo brings back the same ones", async () => {
    const { view, focus, ids, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    focus("q");
    await view.user.keyboard("{Shift>}{F10}{/Shift}");
    await view.user.click(view.getByRole("button", { name: "More" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Remove it with the 2 parts in it" }));
    expect(ids()).toEqual(["a", "z", "odd"]);
    expect(view.container.textContent).toContain("Removed. You are at");
    act(() => void shell.source?.undo());
    expect(dialog().nodes).toEqual(NODES);
    expect(view.container.textContent).not.toContain("Somebody else");
  });

  test("a removal by the keyboard can always be undone, and asks first when parts go with it", async () => {
    const { view, focus, ids, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    focus("b");
    await view.user.keyboard("{Delete}");
    expect(view.host.confirmations).toHaveLength(0);
    expect(view.host.toasts.at(-1)?.action?.label).toBe("Undo");
    act(() => void view.host.toasts.at(-1)?.action?.run());
    expect(dialog().nodes).toEqual(NODES);
    focus("q");
    await view.user.keyboard("{Backspace}");
    expect(view.host.confirmations.at(-1)?.title).toBe("Remove it with the 2 parts in it?");
    expect(ids()).toEqual(["a", "z", "odd"]);
    expect(view.host.toasts.at(-1)?.action?.label).toBe("Undo");
  });

  test("a removal by the keyboard that is not confirmed removes nothing", async () => {
    const { view, focus, dialog } = await openDialog({ cast: CAST, nodes: NODES }, { confirm: false });
    focus("q");
    await view.user.keyboard("{Delete}");
    expect(view.host.confirmations).toHaveLength(1);
    expect(dialog().nodes).toEqual(NODES);
    expect(view.host.toasts).toHaveLength(0);
  });

  test("a choice can go while what is in it stays", async () => {
    const { view, focus, ids, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    focus("q");
    await view.user.click(view.getByRole("button", { name: "More" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Remove it and keep the 2 parts in it" }));
    expect([...ids()].toSorted()).toEqual(["a", "b", "c", "odd", "z"]);
    expect(dialog().nodes.every((node) => node.in === undefined)).toBe(true);
  });

  test("the keyboard goes on from the row that takes the place", async () => {
    const { view, focus, at } = await openDialog({ cast: CAST, nodes: NODES });
    focus("b");
    await view.user.keyboard("{Delete}");
    expect(at()).toBe("c");
    await view.user.keyboard("{Delete}");
    expect(at()).not.toBeNull();
  });
});

describe("without a place", () => {
  const LOST: readonly NodeJson[] = [...NODES, { id: "stray", kind: "line", line: { speaker: "mira" }, in: { node: "q", outcome: "removed" } }];

  test("what nobody reaches is shown, can be brought back, and loses nothing", async () => {
    const { view, dialog, keys } = await openDialog({ cast: CAST, nodes: LOST });
    const loose = view.getByRole("tree", { name: "Without a place" });
    expect(within(loose).getAllByRole("treeitem")).toHaveLength(1);
    await view.user.click(within(loose).getByRole("button", { name: "Bring it back" }));
    expect(view.queryByRole("tree", { name: "Without a place" })).toBeNull();
    expect(dialog().nodes).toHaveLength(LOST.length);
    expect(dialog().nodes.find((node) => node.id === "stray")).toEqual({ id: "stray", kind: "line", line: { speaker: "mira" } });
    expect(keys().at(-2)).toBe("stray");
  });

  test("it can be let go, and nothing else goes", async () => {
    const { view, dialog } = await openDialog({ cast: CAST, nodes: LOST });
    await view.user.click(view.getByRole("button", { name: "Let it go" }));
    expect(dialog().nodes).toEqual(NODES);
  });
});

describe("beside a colleague", () => {
  test("a part they remove under the person is told and can be brought back with the same ids", async () => {
    const { view, focus, at, colleague, dialog, ids } = await openDialog({ cast: CAST, nodes: NODES });
    focus("b");
    await colleague((nodes) => nodes.filter((node) => !["q", "b", "c"].includes(node.id)));
    expect(ids()).toEqual(["a", "z", "odd"]);
    expect(at()).not.toBeNull();
    const told = await view.findByText(/Somebody else removed/);
    expect(told.textContent).toContain("where you were");
    await view.user.click(view.getByRole("button", { name: "Bring it back" }));
    expect(dialog().nodes).toEqual(NODES);
    expect(view.queryByText(/Somebody else removed/)).toBeNull();
  });

  test("a screen reader hears the news itself, without its buttons", async () => {
    const { view, focus, colleague } = await openDialog({ cast: CAST, nodes: NODES });
    focus("b");
    await colleague((nodes) => nodes.filter((node) => !["q", "b", "c"].includes(node.id)));
    await view.findByText(/Somebody else removed/);
    const heard = view.getAllByRole("status").filter((region) => region.textContent?.includes("Somebody else removed") === true);
    expect(heard).toHaveLength(1);
    expect(within(heard[0] as HTMLElement).queryAllByRole("button")).toHaveLength(0);
    expect(heard[0]?.textContent).not.toContain("Bring it back");
  });

  test("a part they remove elsewhere is no news, and the person stays where they are", async () => {
    const { view, focus, at, colleague } = await openDialog({ cast: CAST, nodes: NODES });
    focus("a");
    await colleague((nodes) => nodes.filter((node) => node.id !== "z"));
    expect(at()).toBe("a");
    expect(view.queryByText(/Somebody else removed/)).toBeNull();
  });

  test("a name being typed for a part they remove is kept to copy, and stored nowhere else", async () => {
    const { view, focus, colleague, dialog } = await openDialog({ cast: CAST, nodes: [...NODES, { id: "end", kind: "end" }] });
    focus("end");
    await view.user.keyboard("{F2}Farewell");
    await colleague((nodes) => nodes.filter((node) => node.id !== "end"));
    const kept = await view.findByRole("region", { name: "This name was not used" });
    expect(kept.textContent).toContain("Farewell");
    expect(JSON.stringify(dialog())).not.toContain("Farewell");
    await view.user.click(within(kept).getByRole("button", { name: "Discard" }));
    expect(view.queryByRole("region", { name: "This name was not used" })).toBeNull();
  });

  test("two kept names let go one right after the other are both gone", async () => {
    const { view, focus, colleague } = await openDialog({ cast: CAST, nodes: [...NODES, { id: "end", kind: "end" }, { id: "fin", kind: "end" }] });
    focus("end");
    await view.user.keyboard("{F2}Farewell");
    await colleague((nodes) => nodes.filter((node) => node.id !== "end"));
    await view.findByRole("region", { name: "This name was not used" });
    focus("fin");
    await view.user.keyboard("{F2}Finale");
    await colleague((nodes) => nodes.filter((node) => node.id !== "fin"));
    const kept = await view.findByRole("region", { name: "These names were not used" });
    const buttons = within(kept).getAllByRole("button", { name: "Discard" });
    expect(buttons).toHaveLength(2);
    act(() => {
      for (const button of buttons) button.click();
    });
    expect(view.queryByText("Farewell")).toBeNull();
    expect(view.queryByText("Finale")).toBeNull();
  });

  test("a name being typed never overwrites the one they gave meanwhile", async () => {
    const { view, focus, colleague, dialog } = await openDialog({ cast: CAST, nodes: [...NODES, { id: "end", kind: "end" }] });
    focus("end");
    await view.user.keyboard("{F2}Farewell");
    await colleague((nodes) => nodes.map((node) => (node.id === "end" ? { ...node, name: "The last word" } : node)));
    await view.user.keyboard("{Enter}");
    expect(dialog().nodes.at(-1)?.name).toBe("The last word");
    await view.user.click(await view.findByRole("button", { name: "Use “Farewell”" }));
    expect(dialog().nodes.at(-1)?.name).toBe("Farewell");
  });

  test("a part they move stays under the person, and nothing is told as removed", async () => {
    const { view, focus, at, colleague, ids, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    focus("b");
    await colleague((nodes) => {
      const moved = nodes.find((node) => node.id === "b");
      if (moved === undefined) throw new Error("no part b");
      return [{ id: moved.id, kind: moved.kind, line: moved.line }, ...nodes.filter((node) => node.id !== "b")];
    });
    expect(at()).toBe("b");
    expect(view.queryByText(/Somebody else removed/)).toBeNull();
    await view.user.keyboard("{Enter}");
    expect(ids().slice(0, 1)).toEqual(["b"]);
    expect(ids()).toHaveLength(NODES.length + 1);
    expect(new Set(ids()).size).toBe(NODES.length + 1);
    expect(dialog().nodes.filter((node) => node.in === undefined)).toHaveLength(NODES.filter((node) => node.in === undefined).length + 2);
  });

  test.each([true, false])("removing what they stand in asks first, and only a yes removes it: %s", async (confirm) => {
    const { view, focus, ids } = await openDialog({ cast: CAST, nodes: NODES }, { confirm });
    await act(async () => void view.host.live.join({ displayName: "Ada" }, view.documentId, { module: "core.dialog", state: { selection: { row: "c" } } }));
    focus("q");
    await view.user.click(view.getByRole("button", { name: "More" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Remove it with the 2 parts in it" }));
    expect(view.host.confirmations).toHaveLength(1);
    expect(JSON.stringify(view.host.confirmations[0])).toContain("Ada");
    expect(ids()).toEqual(confirm ? ["a", "z", "odd"] : NODES.map((node) => node.id));
  });

  test("a line they add while the person opens the menu takes nothing away", async () => {
    const { view, focus, colleague, ids } = await openDialog({ cast: CAST, nodes: NODES });
    focus("a");
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    const entry = await view.findByRole("menuitem", { name: "Answers to choose from" });
    await colleague((nodes) => [...nodes, { id: "theirs", kind: "line", line: {} }]);
    await view.user.click(entry);
    expect(ids()).toContain("theirs");
    expect(ids()).toHaveLength(NODES.length + 2);
  });
});

describe("what the person may do changes", () => {
  test("a name being typed survives that they may only read, and is there to copy", async () => {
    const { view, focus, dialog } = await openDialog({ cast: CAST, nodes: [...NODES, { id: "end", kind: "end" }] });
    focus("end");
    await view.user.keyboard("{F2}Farewell");
    act(() => view.host.setRole("VIEWER"));
    expect(view.queryByRole("tree")).toBeNull();
    expect((await view.findByRole("region", { name: "This name was not used" })).textContent).toContain("Farewell");
    expect(JSON.stringify(dialog())).not.toContain("Farewell");
    act(() => view.host.setRole("ADMIN"));
    expect(view.getByRole("tree", { name: "The conversation Document" })).toBeDefined();
    expect(view.container.textContent).toContain("Farewell");
  });

  test("a second tab only reads, and what is done in the first one shows there", async () => {
    const first = await openDialog({ cast: CAST, nodes: NODES });
    const second = await openDialog({}, { beside: first.view });
    expect(within(second.view.container).queryByRole("tree")).toBeNull();
    expect(second.view.container.textContent).toContain("Here you can read the conversation");
    first.focus("a");
    await first.view.user.keyboard("{Enter}");
    expect(first.ids()).toHaveLength(NODES.length + 1);
    await act(async () => {
      await first.view.document.handle.flush();
    });
    await first.view.host.clock.advance(1000);
    expect(second.ids()).toEqual(first.ids());
  });

  test("somebody who may only read sees no button that changes something", async () => {
    const { view } = await openDialog({ cast: CAST, nodes: NODES }, { role: "VIEWER" });
    expect(view.queryByRole("tree")).toBeNull();
    expect(view.queryAllByRole("button")).toEqual([]);
    expect(view.container.textContent).toContain("Here you can read the conversation");
  });
});

describe("what is not known", () => {
  test("a part of a module that is turned off is explained, stays untouched and lets nothing in", async () => {
    const { view, row, focus, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    await view.findByText(/Its module is turned off/);
    expect(row("odd").textContent).toContain("stay as they are");
    focus("odd");
    await view.user.keyboard("{Enter}{Alt>}{ArrowUp}{/Alt}");
    expect(dialog().nodes.find((node) => node.id === "odd")).toEqual(NODES.at(-1));
  });

  test("what the menu offers of other modules is there with them", async () => {
    const { view, focus, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    focus("a");
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.user.click(await view.findByRole("menuitem", { name: "Opens the shop" }));
    const made = dialog().nodes[1];
    expect([made?.kind, (made?.payload as { $payload: string }).$payload]).toEqual(["contributed", "acme.shop:open"]);
    expect(view.container.querySelector(`[data-row="${made?.id ?? ""}/bought"]`)).not.toBeNull();
  });

  test("a speaker whose character is not loaded yet is not said to be gone", async () => {
    const characters = new Characters({ state: "loading" });
    const { row } = await openDialog({ cast: [{ id: "x", who: { character: { document: "d", type: "character" } } }], nodes: [{ id: "a", kind: "line", line: { speaker: "x" } }] }, { characters });
    expect(row("a").textContent).not.toContain("gone");
  });
});

test("where the person was, what they hid, and nothing else, is as they left it", async () => {
  const first = await openDialog({ cast: CAST, nodes: NODES });
  first.focus("q");
  await first.view.user.keyboard("{ArrowLeft}{ArrowDown}");
  expect(first.at()).toBe("z");
  await first.view.host.clock.advance(1000);
  first.view.unmount();
  const again = await openDialog({}, { again: first.view });
  expect(again.keys()).toEqual(["a", "q", "z", "odd", "+"]);
  expect(again.row("z").getAttribute("aria-selected")).toBe("true");
  expect(again.at()).toBeNull();
  expect(again.dialog().nodes).toEqual(NODES);
});
