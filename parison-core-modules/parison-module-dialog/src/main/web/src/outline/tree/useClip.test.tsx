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

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";
import type { OwnedNewText, OwnedTexts, OwnedTextsProps } from "@parison-api/core.translation";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { useEffect } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { NodeJson } from "../../script/document.ts";
import { openDialog } from "../../testing/openDialog.tsx";
import { CLIP_TYPE } from "../clip.ts";
import { lastCopied } from "./useClipActions.ts";

/** What the fake keeper of typed texts was asked to begin. */
const begun: OwnedNewText[][] = [];

/** The texts the fake keeper shows: one stored with its row, one typed and not stored yet. */
const TEXTS: Readonly<Record<string, { text: string; row: { table: string; entry: string } | null }>> = {
  "n.ask.a.buy": { text: "Buy bread", row: { table: "t1", entry: "e2" } },
  "n.thanks": { text: "Thank you", row: { table: "t1", entry: "e1" } },
  "n.typed": { text: "Typed just now", row: null },
};

/** The fake keeper's texts. */
const SHOWN: OwnedTexts = {
  read: (slot) => (TEXTS[slot] === undefined ? null : { text: TEXTS[slot].text, stage: "stored", other: null, refusal: null }) as ReturnType<OwnedTexts["read"]>,
  rowOf: (slot) => TEXTS[slot]?.row ?? null,
  subscribe: () => () => undefined,
  begin: (texts) => {
    begun.push([...texts]);
  },
  retry: () => undefined,
};

/**
 * A keeper of typed texts that hands its fake texts to the conversation.
 *
 * @param props - what the conversation hands it
 * @returns nothing to draw
 */
function Keeper({ onTexts }: OwnedTextsProps): null {
  useEffect(() => onTexts?.(SHOWN), [onTexts]);
  return null;
}

const TRANSLATION = defineModule({
  id: "core.translation",
  views: [],
  slots: [defineProvidedComponent("core.translation/owned-texts@1")],
  contributions: [provideComponent("core.translation/owned-texts@1", async () => Keeper)],
});

const NODES: readonly NodeJson[] = [
  { id: "ask", kind: "choice", choice: { answers: [{ id: "buy" }] } },
  { id: "thanks", kind: "line", line: {}, in: { node: "ask", outcome: "buy" } },
  { id: "typed", kind: "line", line: {}, in: { node: "ask", outcome: "buy" } },
  { id: "last", kind: "line", line: {} },
];

/** A clipboard as the browser hands it to copy and paste. */
interface Board {
  /**
   * Puts a value on it.
   *
   * @param type - the type
   * @param value - the value
   */
  readonly setData: (type: string, value: string) => void;
  /**
   * Reads a value.
   *
   * @param type - the type
   * @returns the value; empty when there is none
   */
  readonly getData: (type: string) => string;
}

/**
 * Makes an empty clipboard. Its functions are its own fields, because the testing library copies only those onto the
 * event's clipboard.
 *
 * @returns the clipboard
 */
function newBoard(): Board {
  const held = new Map<string, string>();
  return { setData: (type, value) => void held.set(type, value), getData: (type) => held.get(type) ?? "" };
}

afterEach(() => {
  cleanup();
  begun.length = 0;
  lastCopied.clip = null;
});

describe("copy and paste in the outline", () => {
  test("a copied choice pastes below a row with ids of its own, and its texts begin with the rows they came from", async () => {
    const opened = await openDialog({ cast: [], nodes: NODES }, { modules: [TRANSLATION] });
    const board = newBoard();
    await waitFor(() => {
      act(() => void fireEvent.copy(opened.row("ask"), { clipboardData: board }));
      expect(board.getData("text/plain")).not.toBe("");
    });
    expect(board.getData("text/plain")).toBe("Buy bread\nThank you\nTyped just now");
    act(() => void fireEvent.paste(opened.row("last"), { clipboardData: board }));
    act(() => void fireEvent.paste(opened.row("last"), { clipboardData: board }));
    const nodes = opened.dialog().nodes;
    expect(nodes).toHaveLength(NODES.length + 6);
    expect(new Set(nodes.map((node) => node.id)).size).toBe(nodes.length);
    expect(nodes.slice(0, NODES.length)).toEqual(NODES);
    expect(begun).toHaveLength(2);
    const [first] = begun;
    expect(first?.map((text) => [text.text, text.copyOf])).toEqual([
      ["Buy bread", { table: "t1", entry: "e2" }],
      ["Thank you", { table: "t1", entry: "e1" }],
      ["Typed just now", null],
    ]);
    expect(first?.every((text) => !text.slot.includes("ask") && !text.slot.includes("thanks"))).toBe(true);
    expect(first?.[1]?.label).toBe("A pasted line");
  });

  test("parts copied in another project bring their words and not their translations", async () => {
    const opened = await openDialog({ cast: [], nodes: NODES }, { modules: [TRANSLATION] });
    const board = newBoard();
    await waitFor(() => {
      act(() => void fireEvent.copy(opened.row("thanks"), { clipboardData: board }));
      expect(board.getData("text/plain")).not.toBe("");
    });
    board.setData(CLIP_TYPE, JSON.stringify({ ...JSON.parse(board.getData(CLIP_TYPE)), project: "elsewhere" }));
    act(() => void fireEvent.paste(opened.row("last"), { clipboardData: board }));
    expect(opened.dialog().nodes).toHaveLength(NODES.length + 1);
    expect(begun[0]?.map((text) => [text.text, text.copyOf])).toEqual([["Thank you", null]]);
  });

  test("text from elsewhere on the clipboard pastes nothing into the outline", async () => {
    const opened = await openDialog({ cast: [], nodes: NODES }, { modules: [TRANSLATION] });
    const board = newBoard();
    board.setData("text/plain", "Hello");
    board.setData(CLIP_TYPE, "{\"format\":\"something else\"}");
    act(() => void fireEvent.paste(opened.row("last"), { clipboardData: board }));
    expect(opened.dialog().nodes).toEqual(NODES);
    expect(begun).toHaveLength(0);
  });

  test("a part with words another module keeps is not copied, and the person is told why", async () => {
    const added: NodeJson = { id: "gift", kind: "contributed", payload: { $payload: "acme:give", version: 1, data: {} }, in: { node: "ask", outcome: "buy" } };
    const opened = await openDialog({ cast: [], nodes: [...NODES, added] }, { modules: [TRANSLATION] });
    const board = newBoard();
    await waitFor(() => {
      act(() => void fireEvent.copy(opened.row("ask"), { clipboardData: board }));
      expect(opened.view.host.toasts.at(-1)?.message).toContain("nothing was copied");
    });
    expect(board.getData(CLIP_TYPE)).toBe("");
    expect(board.getData("text/plain")).toBe("");
  });

  test("the menu of a row copies a part and pastes it below another row, where no keys are at hand", async () => {
    const opened = await openDialog({ cast: [], nodes: NODES }, { modules: [TRANSLATION] });
    const { view } = opened;
    opened.focus("thanks");
    await view.user.click(within(opened.row("thanks")).getByRole("button", { name: "More" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Copy" }));
    expect(view.host.toasts.at(-1)?.message).toContain("is copied");
    opened.focus("last");
    await view.user.click(within(opened.row("last")).getByRole("button", { name: "More" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Paste below" }));
    expect(opened.dialog().nodes).toHaveLength(NODES.length + 1);
    expect(begun[0]?.map((text) => [text.text, text.copyOf])).toEqual([["Thank you", { table: "t1", entry: "e1" }]]);
  });

  test("paste below with nothing copied says how to copy and changes nothing", async () => {
    const opened = await openDialog({ cast: [], nodes: NODES }, { modules: [TRANSLATION] });
    const { view } = opened;
    opened.focus("last");
    await view.user.click(within(opened.row("last")).getByRole("button", { name: "More" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Paste below" }));
    await waitFor(() => expect(view.host.toasts.at(-1)?.message).toContain("Nothing is copied yet"));
    expect(opened.dialog().nodes).toEqual(NODES);
  });

  test("the keys to copy and paste are listed with the others", async () => {
    const { view } = await openDialog({ cast: [], nodes: NODES });
    await waitFor(() =>
      expect(view.host.shortcutsOf(view.documentId)?.some((group) => group.shortcuts.some((each) => each.keys === "Ctrl+C / Ctrl+V" && each.action === "Copy it, paste below it"))).toBe(true),
    );
  });
});
