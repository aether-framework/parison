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
 * Tests the character editor as a person uses it: a refused name stays typed with the reason and a way to try again,
 * Esc ends only the edit it is pressed in, and the Look section holds the appearance studio.
 *
 * @packageDocumentation
 */

import type { StringInfo } from "@parison-api/core.translation";
import { createFakeHost, fakeService, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";

/** The table the texts live in. */
const TABLE = "table-1";

/** A character with a name and a description. */
const MIRA: CharacterJson = {
  key: "mira",
  values: {
    name: { table: { document: TABLE }, entry: "name-1" },
    description: { table: { document: TABLE }, entry: "description-1" },
  },
};

/**
 * Makes a translation strings service over a few rows that a test can change.
 *
 * @param rows - the texts by entry id
 * @returns the service and a way to change a row
 */
function strings(rows: Map<string, string>): { readonly service: Parameters<typeof fakeService<"core.translation/strings@1">>[1]; readonly set: (entry: string, text: string) => void } {
  const listeners = new Set<() => void>();
  const info = (entry: string): StringInfo | null => {
    const source = rows.get(entry);
    return source === undefined ? null : ({ table: TABLE, tableName: "Characters", entry, key: entry, sourceLocale: "en", source, status: {} } as StringInfo);
  };
  return {
    service: {
      find: () => Promise.resolve([]),
      ofDocument: () => Promise.resolve({}),
      string: (_table: string, entry: string) => Promise.resolve(info(entry)),
      subscribe: (listener: () => void) => {
        listeners.add(listener);
        return () => listeners.delete(listener);
      },
    },
    set: (entry, text) => {
      rows.set(entry, text);
      for (const listener of listeners) listener();
    },
  };
}

/**
 * Opens Mira in the character editor.
 *
 * @param refuse - whether the text action refuses at first
 * @param role - the person's role in the project
 * @returns the rendered view and its fakes
 */
async function open(refuse: { value: boolean }, role: "EDITOR" | "VIEWER" = "EDITOR") {
  const rows = new Map([
    ["name-1", "Mira"],
    ["description-1", "Bakes bread"],
  ]);
  const translation = strings(rows);
  const host = createFakeHost({ modules: [definition, fakeService("core.translation/strings@1", translation.service)], confirm: true, role });
  host.setAction("core.npc.character_text", (input) => {
    const write = input as { readonly slot: string; readonly text: string };
    if (refuse.value) throw new Error(`Translation refused the text. Your text: "${write.text}"`);
    translation.set(write.slot === "name" ? "name-1" : "description-1", write.text);
    return { key: `mira.${write.slot}`, text: write.text, linked: false };
  });
  host.setAction("core.npc.character_texts_restore", () => ({ texts: 0 }));
  const view = await renderView(viewOf("character"), {
    content: MIRA,
    module: definition,
    host,
  });
  await waitFor(() => expect(view.getByLabelText("Name")).toHaveProperty("value", "Mira"));
  return { view, host, rows };
}

/**
 * Finds one of the module's views.
 *
 * @param id - the view's id
 * @returns the view
 */
function viewOf(id: string) {
  const view = definition.views.find((entry) => entry.id === id);
  if (view === undefined) throw new Error(`no view ${id}`);
  return view;
}

afterEach(() => cleanup());

describe("the character editor", () => {
  test("a refused name stays typed with the reason, and trying again stores it", async () => {
    const refuse = { value: true };
    const { view, host, rows } = await open(refuse);
    const name = view.getByLabelText("Name");
    fireEvent.focus(name);
    fireEvent.change(name, { target: { value: "Mira Brightwater" } });
    fireEvent.blur(name);
    await waitFor(() => expect(view.getByText(/Not saved/u)).toBeTruthy());
    expect(name).toHaveProperty("value", "Mira Brightwater");
    expect(view.getByText(/Your text: "Mira Brightwater"/u)).toBeTruthy();
    expect(rows.get("name-1")).toBe("Mira");
    refuse.value = false;
    fireEvent.click(view.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(rows.get("name-1")).toBe("Mira Brightwater"));
    await waitFor(() => expect(view.queryByText(/Not saved/u)).toBeNull());
    expect(name).toHaveProperty("value", "Mira Brightwater");
    expect(host.actionRuns("core.npc.character_text").length).toBeGreaterThanOrEqual(2);
  });

  test("Esc ends only the edit it is pressed in", async () => {
    const { view, host } = await open({ value: false });
    const description = view.getByLabelText("Description");
    await waitFor(() => expect(description).toHaveProperty("value", "Bakes bread"));
    const name = view.getByLabelText("Name");
    fireEvent.focus(description);
    fireEvent.change(description, { target: { value: "Bakes bread and gossips" } });
    fireEvent.focus(name);
    fireEvent.change(name, { target: { value: "Mi" } });
    const escape = fireEvent.keyDown(name, { key: "Escape" });
    expect(escape).toBe(false);
    expect(name).toHaveProperty("value", "Mira");
    expect(description).toHaveProperty("value", "Bakes bread and gossips");
    expect(host.actionRuns("core.npc.character_text")).toHaveLength(0);
  });

  test("a description typed and left in the field is written when the page goes away", async () => {
    const { view, host, rows } = await open({ value: false });
    const description = view.getByLabelText("Description");
    await waitFor(() => expect(description).toHaveProperty("value", "Bakes bread"));
    fireEvent.focus(description);
    fireEvent.change(description, { target: { value: "Bakes bread at dawn" } });
    expect(host.actionRuns("core.npc.character_text")).toHaveLength(0);
    // F5 with the focus still in the field.
    act(() => host.emitActivity("hidden"));
    await waitFor(() => expect(rows.get("description-1")).toBe("Bakes bread at dawn"));
    expect(localStorage.length === 0 || !Object.keys(localStorage).some((key) => (localStorage.getItem(key) ?? "").includes("Bakes bread at dawn"))).toBe(true);
  });

  test("a name typed and left by switching to another section is written", async () => {
    const { view, rows } = await open({ value: false });
    const name = view.getByLabelText("Name");
    fireEvent.focus(name);
    fireEvent.change(name, { target: { value: "Mira Sunfield" } });
    // The tab is chosen without the field losing focus first, as a keyboard shortcut does.
    const day = view.getByRole("tab", { name: "Day" });
    fireEvent.mouseDown(day);
    fireEvent.click(day);
    await waitFor(() => expect(rows.get("name-1")).toBe("Mira Sunfield"));
  });

  test("the Look section holds the appearance studio", async () => {
    const { view } = await open({ value: false });
    const look = view.getByRole("tab", { name: "Look" });
    fireEvent.mouseDown(look);
    fireEvent.click(look);
    await waitFor(() => expect(view.getByText("Mira has no look yet")).toBeTruthy());
  });

  test("the Day section edits the character's own schedule", async () => {
    const { view } = await open({ value: false });
    await view.user.click(view.getByRole("tab", { name: "Day" }));
    expect(await view.findByRole("heading", { name: "Mira has no schedule yet" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Start a schedule" }));
    await waitFor(() => {
      const schedule = (view.document.handle.content as CharacterJson).values?.schedule as { readonly planSets: readonly { readonly name: string }[] } | undefined;
      expect(schedule?.planSets.map((set) => set.name)).toEqual(["Every day"]);
    });
    expect((view.document.handle.content as CharacterJson).values?.name).toEqual(MIRA.values?.name);
  });

  test("the Day section offers no change to a person who may only look", async () => {
    const { view } = await open({ value: false }, "VIEWER");
    await view.user.click(view.getByRole("tab", { name: "Day" }));
    expect(await view.findByRole("heading", { name: "Mira has no schedule yet" })).toBeTruthy();
    expect(view.queryByRole("button", { name: "Start a schedule" })).toBeNull();
  });

  test("moving to the trash stays a quiet, named icon beside the name", async () => {
    const { view } = await open({ value: false });
    const trash = await view.findByRole("button", { name: "Move to trash" });
    expect(trash.textContent).toBe("");
  });
});
