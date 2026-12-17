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
 * Tests the inherited sections as a person uses them: data of a module that is not installed survives every edit,
 * giving back an own value asks first and keeps it when the person declines, and a relation entered on the other
 * character is changed there, once, with its note.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../../index.ts";
import type { CharacterJson } from "../model/inheritance.ts";

/** The cast: two kinds of relation that are each other's inverse, and social values switched on. */
const CAST = {
  roles: [],
  expressions: [],
  relationTypes: [
    { key: "parent", name: "Parent", inverse: "child" },
    { key: "child", name: "Child", inverse: "parent" },
    { key: "friend", name: "Friend", inverse: "friend" },
  ],
  relations: true,
  social: true,
};

/** The data a module that is not installed keeps on a character. */
const LEGACY = { $payload: "old.mod:legacy", version: 3, data: { mood: "grumpy", weights: [1, 2, 3] } };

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

/**
 * Opens a character with the cast, an archetype and further characters on the fake server.
 *
 * @param character - the opened character
 * @param others - further characters by id, with their names
 * @param answer - how confirmations are answered; changed by the test
 * @returns the view and the host
 */
async function open(character: CharacterJson, others: readonly { readonly id: string; readonly name: string; readonly content: CharacterJson }[], answer: { value: boolean }) {
  const host: FakeHost = createFakeHost({ modules: [definition], confirm: () => answer.value });
  host.setExtensions("core.npc/aspects@1", []);
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: CAST });
  host.server.add({
    id: "villager",
    module: "core.npc",
    type: "archetype",
    name: "Villager",
    content: { key: "villager", values: { social: { romanceable: false, gifts: [{ id: "g1", item: "bread", reaction: "LOVE" }] } } },
  });
  for (const other of others) host.server.add({ id: other.id, module: "core.npc", type: "character", name: other.name, content: other.content });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: character });
  const view = await renderView(viewOf("character"), { content: character, module: definition, host, reopen: "mira" });
  return { view, host };
}

/**
 * Reads a stored document's content from the fake server.
 *
 * @param host - the host
 * @param id - the document's id
 * @returns its content
 */
function stored(host: FakeHost, id: string): CharacterJson {
  const read = host.server.get(id);
  if (read === null) throw new Error(`no document ${id}`);
  return read.content as CharacterJson;
}

afterEach(() => cleanup());

describe("the inherited sections", () => {
  test("data of a module that is not installed is shown as kept and survives other edits", async () => {
    const answer = { value: true };
    const { view } = await open({ key: "mira", values: { social: { romanceable: false, gifts: [] } }, aspects: [LEGACY] }, [], answer);
    await view.user.click(view.getByRole("tab", { name: "Modules" }));
    expect(await view.findByText(/Kept while its module is switched off/u)).toBeTruthy();
    expect(view.queryByRole("button", { name: "Remove" })).toBeNull();
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    await view.user.click(await view.findByLabelText("The player can court Mira"));
    await waitFor(() => expect((view.document.handle.content as CharacterJson).values?.social).toEqual({ romanceable: true, gifts: [] }));
    expect((view.document.handle.content as CharacterJson).aspects).toEqual([LEGACY]);
  });

  test("giving back an own value asks first, and declining keeps it", async () => {
    const answer = { value: false };
    const own = { romanceable: true, gifts: [{ id: "g9", item: "flowers", reaction: "LIKE" }] };
    const { view, host } = await open({ key: "mira", inherits: { archetype: { document: "villager" } }, values: { social: own } }, [], answer);
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    const back = await view.findByRole("button", { name: "Use Villager's again" });
    expect(view.getByText(/Own value, replaces what Villager has/u)).toBeTruthy();
    await view.user.click(back);
    await waitFor(() => expect(host.confirmations).toHaveLength(1));
    expect(host.confirmations[0]?.description).toContain("flowers");
    expect((view.document.handle.content as CharacterJson).values?.social).toEqual(own);
    answer.value = true;
    await view.user.click(view.getByRole("button", { name: "Use Villager's again" }));
    await waitFor(() => expect((view.document.handle.content as CharacterJson).values?.social).toBeUndefined());
    expect(await view.findByRole("button", { name: "Customize" })).toBeTruthy();
    expect(view.getByText("bread")).toBeTruthy();
  });

  test("customizing copies the inherited value without asking", async () => {
    const answer = { value: false };
    const { view, host } = await open({ key: "mira", inherits: { archetype: { document: "villager" } }, values: {} }, [], answer);
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    expect(await view.findByRole("button", { name: "Inherited from Villager" })).toBeTruthy();
    expect(view.queryByRole("button", { name: "Add gift" })).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Customize" }));
    await waitFor(() =>
      expect((view.document.handle.content as CharacterJson).values?.social).toEqual({ romanceable: false, gifts: [{ id: "g1", item: "bread", reaction: "LOVE" }] }),
    );
    expect(host.confirmations).toHaveLength(0);
    expect(await view.findByRole("button", { name: "Add gift" })).toBeTruthy();
  });

  test("a relation entered on the other character is changed there, once, with its note", async () => {
    const answer = { value: true };
    const tom: CharacterJson = {
      key: "tom",
      values: { relations: [{ id: "r1", other: { character: { document: "mira" } }, kind: "parent", note: "Taught her to fish" }] },
    };
    const { view, host } = await open({ key: "mira", values: {} }, [{ id: "tom", name: "Tom", content: tom }], answer);
    await view.user.click(view.getByRole("tab", { name: "Relations" }));
    expect(await view.findByText("Entered on Tom")).toBeTruthy();
    const note = view.getByLabelText("Note about Tom");
    expect(note).toHaveProperty("value", "Taught her to fish");
    fireEvent.change(note, { target: { value: "Taught her to fish and to sail" } });
    fireEvent.blur(note);
    await waitFor(() => {
      const relations = stored(host, "tom").values?.relations as readonly { readonly id: string; readonly kind: string; readonly note: string }[];
      expect(relations).toEqual([{ id: "r1", other: { character: { document: "mira" } }, kind: "parent", note: "Taught her to fish and to sail" }]);
    });
    expect((view.document.handle.content as CharacterJson).values?.relations).toBeUndefined();
  });

  test("a note typed and left without leaving the field is not shown as saved and is written when the page goes away", async () => {
    const answer = { value: true };
    const mira: CharacterJson = { key: "mira", values: { relations: [{ id: "r1", other: { character: { document: "tom" } }, kind: "friend", note: "Fishing" }] } };
    const { view } = await open(mira, [{ id: "tom", name: "Tom", content: { key: "tom", values: {} } }], answer);
    await view.user.click(view.getByRole("tab", { name: "Relations" }));
    const note = await view.findByLabelText("Note about Tom");
    fireEvent.change(note, { target: { value: "Fishing and sailing" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    const relations = (view.document.handle.content as CharacterJson).values?.relations as readonly { readonly note: string }[];
    expect(relations[0]?.note).toBe("Fishing and sailing");
  });

  test("a note typed and left by switching to another section is written", async () => {
    const answer = { value: true };
    const mira: CharacterJson = { key: "mira", values: { relations: [{ id: "r1", other: { character: { document: "tom" } }, kind: "friend", note: "Fishing" }] } };
    const { view } = await open(mira, [{ id: "tom", name: "Tom", content: { key: "tom", values: {} } }], answer);
    await view.user.click(view.getByRole("tab", { name: "Relations" }));
    const note = await view.findByLabelText("Note about Tom");
    fireEvent.change(note, { target: { value: "Fishing and sailing" } });
    act(() => view.unmount());
    const relations = (view.document.handle.content as CharacterJson).values?.relations as readonly { readonly note: string }[];
    expect(relations[0]?.note).toBe("Fishing and sailing");
  });
});
