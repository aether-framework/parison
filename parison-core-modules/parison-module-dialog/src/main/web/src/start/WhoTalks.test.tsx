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
 * Tests how a conversation begins.
 *
 * @packageDocumentation
 */

import type { HistorySource } from "@parison/module-sdk";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { character, Characters, MIRA, openDialog } from "../testing/openDialog.tsx";

/** Nothing stored yet. */
const EMPTY = { key: "", cast: [], nodes: [] };

/** What the shell's undo and redo reach. */
const shell: { source: HistorySource | null } = { source: null };

vi.mock(import("@parison/module-sdk"), async (original) => ({ ...(await original()), useHistorySource: (source) => void (shell.source = source) }));

afterEach(() => cleanup());

describe("the first question", () => {
  test("nothing is stored before the person starts; then those chosen talk and the first line waits", async () => {
    const { view, dialog, at } = await openDialog(EMPTY);
    expect(view.getByRole("heading", { name: "Who talks?" })).toBeDefined();
    expect(view.container.textContent).toContain("The player is always there");
    await view.user.click(view.getByRole("button", { name: "Mira" }));
    await view.user.type(view.getByRole("textbox", { name: "Someone without a character page" }), "Guard{Enter}Cook");
    expect(dialog()).toEqual(EMPTY);
    expect(view.container.textContent).toContain("Mira says the first line.");
    await view.user.click(view.getByRole("button", { name: "Start" }));
    const { cast, nodes, key } = dialog();
    expect(cast.map(({ who }) => who)).toEqual([{ character: { document: MIRA, type: "character" } }, { extra: "Guard" }, { extra: "Cook" }, { player: true }]);
    expect(nodes).toEqual([{ id: expect.any(String), kind: "line", line: { speaker: cast[0]?.id } }]);
    expect(key).not.toBe("");
    expect(at()).toBe(nodes[0]?.id);
  });

  test("it can be skipped, and one undo is back at the question", async () => {
    const { view, dialog } = await openDialog(EMPTY);
    await view.user.click(view.getByRole("button", { name: "Start" }));
    expect(dialog().cast.map(({ who }) => who)).toEqual([{ player: true }]);
    expect(dialog().nodes).toHaveLength(1);
    act(() => void shell.source?.undo());
    expect(view.getByRole("heading", { name: "Who talks?" })).toBeDefined();
    expect(view.container.textContent).not.toContain("Somebody else");
  });

  test.each([
    ["loading", { state: "loading" } as const, "are being loaded"],
    ["failed", { state: "failed", error: new Error("offline"), retry: () => undefined } as never, "could not be loaded"],
    ["none", { state: "ready", value: [] } as const, "has no characters yet"],
  ])("characters that are %s are told apart", async (_name, now, words) => {
    const { view } = await openDialog(EMPTY, { characters: new Characters(now) });
    expect(view.container.textContent).toContain(words);
    expect(view.getByRole("button", { name: "Start" })).toBeDefined();
  });

  test("a Characters module that is turned off is not a project without characters", async () => {
    const { view } = await openDialog(EMPTY, { characters: null });
    expect(view.container.textContent).toContain("The Characters module is turned off");
  });

  test("a choice holds while the characters are loaded again", async () => {
    const characters = new Characters({ state: "ready", value: [character(MIRA, "Mira")] });
    const { view, dialog } = await openDialog(EMPTY, { characters });
    await view.user.click(view.getByRole("button", { name: "Mira" }));
    act(() => characters.set({ state: "loading" }));
    await view.user.click(view.getByRole("button", { name: "Start" }));
    expect(dialog().cast).toHaveLength(2);
  });
});

describe("what was chosen is not lost", () => {
  test("a role lowered and given back finds the choices as they were", async () => {
    const { view, dialog } = await openDialog(EMPTY);
    await view.user.click(view.getByRole("button", { name: "Mira" }));
    await view.user.type(view.getByRole("textbox", { name: "Someone without a character page" }), "Guard");
    act(() => view.host.setRole("VIEWER"));
    expect(view.container.textContent).toContain("Guard");
    act(() => view.host.setRole("ADMIN"));
    expect(view.getByRole("button", { name: "Mira" }).getAttribute("aria-pressed")).toBe("true");
    expect(view.container.textContent).toContain("Guard");
    expect(dialog()).toEqual(EMPTY);
  });

  test("a colleague who begins first is not overwritten, and the choices can join", async () => {
    const { view, dialog } = await openDialog(EMPTY);
    await view.user.click(view.getByRole("button", { name: "Mira" }));
    await view.user.type(view.getByRole("textbox", { name: "Someone without a character page" }), "Guard");
    const theirs = { key: "theirs", cast: [{ id: "t", who: { extra: "Tom" } }], nodes: [{ id: "n", kind: "line", line: { speaker: "t" } }] };
    await act(async () => {
      view.host.server.edit(view.documentId, () => theirs);
    });
    await view.document.refresh();
    expect(dialog()).toEqual(theirs);
    expect((await view.findByText(/Meanwhile somebody else started/)).textContent).toContain("Mira, Guard");
    await view.user.click(view.getByRole("button", { name: "Add them" }));
    expect(dialog().nodes).toEqual(theirs.nodes);
    expect(dialog().cast.map(({ who }) => who)).toEqual([{ extra: "Tom" }, { character: { document: MIRA, type: "character" } }, { extra: "Guard" }, { player: true }]);
    expect(view.queryByText(/Meanwhile somebody else started/)).toBeNull();
  });
});
