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
 * Tests the cast's editors in the cast view: making a character with its name, and keeping the roles and activities,
 * where nothing goes without a question, a refused key changes nothing and every edit can be undone.
 *
 * @packageDocumentation
 */

import { createFakeHost, fakeService, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import { useTextEdits } from "../../editor/profile/textStore.ts";
import type { CastJson } from "../../service/documents.ts";

/** The cast. */
const CAST: CastJson = {
  roles: [{ key: "baker", name: "Baker" }],
  activities: [{ id: "act-bake", key: "bake", name: "Baking" }],
  expressions: [],
};

/** Translation, with no strings. */
const STRINGS = fakeService("core.translation/strings@1", {
  find: () => Promise.resolve([]),
  ofDocument: () => Promise.resolve({}),
  string: () => Promise.resolve(null),
  subscribe: () => () => undefined,
});

/** A baker who also bakes at one stop of its day. */
const MIRA = {
  id: "c-mira",
  module: "core.npc",
  type: "character",
  name: "Mira",
  content: { key: "mira", values: { role: "baker", plan: { stops: [{ id: "s1", activity: { cast: { document: "cast" }, activity: "act-bake" } }] } } },
};

/** An archetype that names those built on it. */
const VILLAGER = {
  id: "a-villager",
  module: "core.npc",
  type: "archetype",
  name: "Villager",
  content: { key: "villager", values: { name: { table: { document: "t" }, entry: "villager" } } },
};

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
 * Opens the cast view.
 *
 * @param confirm - how the person answers a question
 * @param setup - whether Translation is there, and the project's other documents
 * @returns the rendered view
 */
async function open(confirm: boolean, setup: { readonly translation?: boolean; readonly work?: readonly (typeof MIRA | typeof VILLAGER)[] } = {}) {
  const host = createFakeHost({ modules: setup.translation === false ? [definition] : [definition, STRINGS], confirm });
  return renderView(viewOf("cast"), { content: CAST, module: definition, host, projectWork: setup.work ?? [MIRA] });
}

afterEach(() => cleanup());

describe("making a character", () => {
  test("creates it, writes the typed name as its name and opens it", async () => {
    const view = await open(true);
    view.host.setAction("core.npc.character_create", () => ({ id: "c-new", key: "tom" }));
    view.host.setAction("core.npc.character_text", () => ({ text: "Tom" }));
    await view.user.click(await waitFor(() => view.getByRole("button", { name: "New character" })));
    await view.user.type(view.getByRole("textbox", { name: "Name" }), "Tom");
    await view.user.click(view.getByRole("button", { name: "Create" }));
    await waitFor(() => expect(view.host.openedDocuments.map((entry) => entry.documentId)).toContain("c-new"));
    expect(view.host.actionRuns("core.npc.character_create")).toEqual([expect.objectContaining({ name: "Tom" })]);
    expect(view.host.actionRuns("core.npc.character_text")).toEqual([expect.objectContaining({ character: "c-new", slot: "name", text: "Tom" })]);
  });

  test("keeps the typed name with the reason and a retry when it could not be written", async () => {
    const view = await open(true);
    view.host.setAction("core.npc.character_create", () => {
      view.host.server.add({ id: "c-new", module: "core.npc", type: "character", name: "Tom", content: { key: "tom" } });
      return { id: "c-new", key: "tom" };
    });
    let refuse = true;
    view.host.setAction("core.npc.character_texts_restore", () => ({ texts: 0 }));
    view.host.setAction("core.npc.character_text", () => {
      if (refuse) throw new Error("The server is busy.");
      return { key: "tom.name", text: "Tom", linked: true };
    });
    await view.user.click(await waitFor(() => view.getByRole("button", { name: "New character" })));
    await view.user.type(view.getByRole("textbox", { name: "Name" }), "Tom");
    await view.user.click(view.getByRole("button", { name: "Create" }));
    await waitFor(() => expect(view.host.openedDocuments.map((entry) => entry.documentId)).toContain("c-new"));
    const editor = await renderView(viewOf("character"), { content: { key: "tom" }, module: definition, host: view.host, reopen: "c-new" });
    expect((await editor.findAllByText(/The server is busy/u)).length).toBeGreaterThan(0);
    refuse = false;
    await editor.user.click(editor.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(view.host.actionRuns("core.npc.character_text")).toHaveLength(2));
    await waitFor(() => expect(editor.queryByRole("button", { name: "Try again" })).toBeNull());
  });

  test("keeps the typed name when Translation is away and the archetype's name would stand in its place", async () => {
    const view = await open(true, { translation: false, work: [VILLAGER] });
    let made = 0;
    view.host.setAction("core.npc.character_create", () => ({ id: `c-away-${String(++made)}`, key: "tom" }));
    const make = async (archetype: string | null): Promise<void> => {
      await view.user.click(await waitFor(() => view.getByRole("button", { name: "New character" })));
      await view.user.type(view.getByRole("textbox", { name: "Name" }), "Tom");
      if (archetype !== null) {
        await view.user.click(await view.findByRole("combobox", { name: "Built on" }));
        await view.user.click(await view.findByRole("option", { name: archetype }));
      }
      await view.user.click(view.getByRole("button", { name: "Create" }));
      await waitFor(() => expect(view.host.openedDocuments.map((entry) => entry.documentId)).toContain(`c-away-${String(made)}`));
    };
    await make("Villager");
    await make(null);
    expect(view.host.actionRuns("core.npc.character_text")).toEqual([]);
    const seen: { texts?: ReturnType<typeof useTextEdits> } = {};
    const Texts = (): null => {
      seen.texts = useTextEdits();
      return null;
    };
    await renderView(Texts, { documentType: viewOf("cast").documentType, content: CAST, module: definition, host: view.host });
    const texts = seen.texts;
    expect(texts?.field("c-away-1", "name")).toMatchObject({ draft: "Tom", refusal: expect.stringContaining("Translation") });
    // Without a name to inherit, the document's own name shows the typed one.
    expect(texts?.field("c-away-2", "name").draft).toBeNull();
    // Signing out asks about the name, and discarding it keeps it from the person's next page.
    expect(view.host.person.waiting()).toBe(1);
    act(() => view.host.person.signOut());
    const again = createFakeHost({ modules: [definition], peer: view.host });
    await renderView(Texts, { documentType: viewOf("cast").documentType, content: CAST, module: definition, host: again });
    expect(seen.texts).not.toBe(texts);
    expect(seen.texts?.field("c-away-1", "name").draft).toBeNull();
  });

  test("asks for the name instead of creating a nameless character", async () => {
    const view = await open(true);
    view.host.setAction("core.npc.character_create", () => ({ id: "c-new", key: "entry" }));
    await view.user.click(await waitFor(() => view.getByRole("button", { name: "New character" })));
    await view.user.type(view.getByRole("textbox", { name: "Name" }), "   ");
    await view.user.click(view.getByRole("button", { name: "Create" }));
    expect(view.getByRole("alert").textContent).toContain("Give it a name first.");
    expect(view.host.actionRuns("core.npc.character_create")).toEqual([]);
  });
});

describe("roles and activities", () => {
  test("a role is added, renamed and both edits undone", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await view.user.type(view.getByRole("textbox", { name: "Name of the new role" }), "Town guard");
    await view.user.click(view.getByRole("button", { name: "Add role" }));
    await waitFor(() => expect((view.content() as CastJson).roles).toEqual([...(CAST.roles ?? []), { key: "town_guard", name: "Town guard" }]));
    const name = view.getByRole("textbox", { name: "Name of the role Baker" });
    await view.user.clear(name);
    await view.user.type(name, "Master baker{Enter}");
    await waitFor(() => expect((view.content() as CastJson).roles?.[0]).toEqual({ key: "baker", name: "Master baker" }));
    act(() => view.document.handle.history.undo());
    act(() => view.document.handle.history.undo());
    await waitFor(() => expect((view.content() as CastJson)).toEqual(CAST));
  });

  test("removing a role someone plays asks first; declining keeps everything", async () => {
    const view = await open(false);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await waitFor(() => expect(view.getByText("1 character")).toBeTruthy());
    await view.user.click(view.getByRole("button", { name: "Remove role Baker" }));
    await waitFor(() => expect(view.host.confirmations.length).toBe(1));
    expect((view.content() as CastJson)).toEqual(CAST);
  });

  test("a key that is not a key is refused with a reason and changes nothing", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    const key = view.getByRole("textbox", { name: "Export key of Baking" });
    await view.user.clear(key);
    await view.user.type(key, "Bake Bread{Enter}");
    await waitFor(() => expect(view.getByRole("alert").textContent).toContain("A key starts with a lower-case letter"));
    expect((view.content() as CastJson)).toEqual(CAST);
  });

  test("an activity used at a stop asks before it goes, and goes when the person agrees", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await view.user.click(view.getByRole("button", { name: "Remove activity Baking" }));
    await waitFor(() => expect((view.content() as CastJson).activities).toEqual([]));
    expect(view.host.confirmations.length).toBe(1);
    act(() => view.document.handle.history.undo());
    await waitFor(() => expect((view.content() as CastJson)).toEqual(CAST));
  });

  test("after adding a role, focus is on the new role's name", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await view.user.type(view.getByRole("textbox", { name: "Name of the new role" }), "Town guard{Enter}");
    await waitFor(() => expect(document.activeElement).toBe(view.getByRole("textbox", { name: "Name of the role Town guard" })));
  });

  test("adding a role with no name says so and keeps focus in the name", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await view.user.click(view.getByRole("button", { name: "Add role" }));
    await waitFor(() => expect(view.getByRole("alert").textContent).toBe("Give it a name first."));
    expect(document.activeElement).toBe(view.getByRole("textbox", { name: "Name of the new role" }));
    expect((view.content() as CastJson)).toEqual(CAST);
  });

  test("after adding an activity, focus is on the new activity's name", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await view.user.type(view.getByRole("textbox", { name: "Name of the new activity" }), "Selling{Enter}");
    await waitFor(() => expect(document.activeElement).toBe(view.getByRole("textbox", { name: "Name of the activity Selling" })));
  });

  test("a field that cannot be saved yet survives switching tabs, and the tab says it is not saved", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Fields" })));
    await view.user.click(view.getByRole("button", { name: "Add a field" }));
    await view.user.type(view.getByRole("textbox", { name: "Name of the new field" }), "Temper");
    await view.user.click(view.getByRole("tab", { name: /Characters/ }));
    await waitFor(() => expect(view.getByRole("tab", { name: /Fields/ }).textContent).toContain("1 not saved"));
    await view.user.click(view.getByRole("tab", { name: /Fields/ }));
    expect((view.getByRole("textbox", { name: "Name of the new field" }) as HTMLInputElement).value).toBe("Temper");
  });

  test("the fields tab asks its question", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Fields" })));
    expect(view.getByRole("heading", { level: 2 }).textContent).toMatch(/\?$/u);
  });
});

describe("what is typed in the cast", () => {
  test("a name for a new role and a refused key are there after another tab", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    await view.user.type(view.getByRole("textbox", { name: "Name of the new role" }), "Smith");
    const key = view.getByRole("textbox", { name: "Export key of Baking" });
    await view.user.clear(key);
    await view.user.type(key, "Not a key{Enter}");
    const reason = view.getByRole("alert").textContent;
    await view.user.click(view.getByRole("tab", { name: /Characters/ }));
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("tab", { name: "Roles and activities" }));
    expect(view.getByRole("textbox", { name: "Name of the new role" })).toHaveProperty("value", "Smith");
    expect(view.getByRole("textbox", { name: "Export key of Baking" })).toHaveProperty("value", "Not a key");
    expect(view.getByRole("alert").textContent).toBe(reason);
  });

  test("a refused key never overwrites the key someone stored meanwhile", async () => {
    const view = await open(true);
    await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
    const key = view.getByRole("textbox", { name: "Export key of Baking" });
    await view.user.clear(key);
    await view.user.type(key, "taken");
    act(() => void view.document.handle.change((content) => ({ ...(content as CastJson), activities: [{ id: "act-bake", key: "knead", name: "Baking" }] })));
    await view.user.tab();
    await act(() => view.document.handle.flush());
    expect((view.document.handle.content as CastJson).activities?.[0]?.key).toBe("knead");
    expect(view.getByRole("alert").textContent).toContain("knead");
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    expect((view.document.handle.content as CastJson).activities?.[0]?.key).toBe("taken");
  });
});

describe("a role or activity someone else removes while it is typed in", () => {
  const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;
  const FIELDS = [
    { what: "a role's name", field: "Name of the role Baker", stored: (cast: CastJson) => cast.roles?.map((role) => role.name) },
    { what: "an activity's name", field: "Name of the activity Baking", stored: (cast: CastJson) => cast.activities?.map((activity) => activity.name) },
    { what: "an activity's key", field: "Export key of Baking", stored: (cast: CastJson) => cast.activities?.map((activity) => activity.key) },
  ];

  for (const { what, field, stored } of FIELDS) {
    for (const keep of [true, false]) {
      test(`${what} stays with the typed text, and is ${keep ? "kept" : "let go"} when the person says so`, async () => {
        const view = await open(true);
        await view.user.click(await waitFor(() => view.getByRole("tab", { name: "Roles and activities" })));
        const input = view.getByLabelText(field) as HTMLInputElement;
        const before = input.value;
        await view.user.type(input, "xy");
        view.host.server.edit(view.documentId, (content) => ({ ...(content as CastJson), roles: [], activities: [] }), JONA);
        await view.document.refresh();
        await view.user.type(input, "z");
        expect(input.isConnected).toBe(true);
        expect(input.value).toBe(`${before}xyz`);
        expect(view.getByText(/Jona deleted this/)).toBeTruthy();
        await view.user.click(view.getByRole("button", { name: keep ? "Keep it with my text" : "Leave it deleted" }));
        await act(async () => void (await view.document.handle.flush()));
        expect(stored(view.document.handle.content as CastJson)).toEqual(keep ? [`${before}xyz`] : []);
      });
    }
  }
});
