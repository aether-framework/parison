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
 * Tests that an item typed for a gift stays the person's: across sections, over a change stored meanwhile and over an
 * item already listed, until it is stored or the person drops it.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";

import type { GiftJson } from "./model/social.ts";

/** The gifts Mira reacts to. */
const GIFTS: readonly GiftJson[] = [
  { id: "g1", item: "apple", reaction: "LIKE" },
  { id: "g2", item: "bread", reaction: "LOVE" },
];

/**
 * Makes a character with the given gifts.
 *
 * @param gifts - the gifts
 * @returns the character
 */
function withGifts(gifts: readonly GiftJson[]): CharacterJson {
  return { key: "mira", values: { social: { romanceable: false, gifts } } } as unknown as CharacterJson;
}

/**
 * Opens Mira's social section.
 *
 * @param character - what Mira holds
 * @param prepare - adds to the project before she opens
 * @returns the view
 */
async function open(character: CharacterJson = withGifts(GIFTS), prepare: (host: FakeHost) => void = () => undefined) {
  const host = createFakeHost({ modules: [definition], confirm: () => true });
  host.setExtensions("core.npc/aspects@1", []);
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: { roles: [], expressions: [], relationTypes: [], relations: true, social: true } });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: character });
  prepare(host);
  const view = definition.views.find((entry) => entry.id === "character");
  if (view === undefined) throw new Error("no character view");
  const rendered = await renderView(view, { content: character, module: definition, host, reopen: "mira" });
  await rendered.user.click(rendered.getByRole("tab", { name: "Social" }));
  return rendered;
}

/** An open view. */
type View = Awaited<ReturnType<typeof open>>;

/**
 * Reads the items the document holds.
 *
 * @param view - the view
 * @returns the items, in order
 */
function items(view: View): readonly string[] {
  return ((view.document.handle.content as CharacterJson).values?.social as unknown as { readonly gifts: readonly GiftJson[] }).gifts.map((gift) => gift.item);
}

/**
 * Returns the item fields: one per gift, then the one for a new gift.
 *
 * @param view - the view
 * @returns the fields
 */
function fields(view: View): readonly HTMLInputElement[] {
  return view.getAllByRole("textbox", { name: "Item" }) as HTMLInputElement[];
}

/**
 * Goes to another section and comes back.
 *
 * @param view - the view
 */
async function leaveAndReturn(view: View): Promise<void> {
  await view.user.click(view.getByRole("tab", { name: "Profile" }));
  expect(view.document.handle.saveState.status).toBe("pending");
  await view.user.click(view.getByRole("tab", { name: "Social" }));
}

afterEach(() => cleanup());

describe("the gifts", () => {
  test("an item typed for a new gift is there after leaving the section, and is added by its button", async () => {
    const view = await open();
    await view.user.type(fields(view)[2] as HTMLInputElement, "copper ore");
    await leaveAndReturn(view);
    expect(fields(view)[2]?.value).toBe("copper ore");
    await view.user.click(view.getByRole("button", { name: "Add gift" }));
    expect(items(view)).toEqual(["apple", "bread", "copper ore"]);
    expect(fields(view)[3]?.value).toBe("");
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });

  test("a gift renamed to an item already listed keeps the typed text with the reason, also in another section", async () => {
    const view = await open();
    const first = fields(view)[0] as HTMLInputElement;
    await view.user.clear(first);
    await view.user.type(first, "bread{Enter}");
    expect(first.value).toBe("bread");
    expect(view.getByRole("alert").textContent).toBe("bread already has a reaction.");
    expect(items(view)).toEqual(["apple", "bread"]);
    await leaveAndReturn(view);
    expect(fields(view)[0]?.value).toBe("bread");
    expect(view.getByRole("alert").textContent).toBe("bread already has a reaction.");
    await view.user.type(fields(view)[0] as HTMLInputElement, "{Escape}");
    expect(fields(view)[0]?.value).toBe("apple");
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("a refused item never overwrites an item someone stored meanwhile", async () => {
    const view = await open();
    const first = fields(view)[0] as HTMLInputElement;
    await view.user.clear(first);
    await view.user.type(first, "bread");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    const theirs: readonly GiftJson[] = [{ id: "g1", item: "plum", reaction: "LIKE" }, { id: "g2", item: "honey", reaction: "LOVE" }];
    act(() => void view.document.handle.change(() => withGifts(theirs)));
    await leaveAndReturn(view);
    expect(view.getByRole("alert").textContent).toContain("plum");
    await leaveAndReturn(view);
    expect(items(view)).toEqual(["plum", "honey"]);
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect(fields(view)[0]?.value).toBe("plum");
  });

  test("a refused item of a gift that was removed leaves nothing unsaved", async () => {
    const view = await open();
    const first = fields(view)[0] as HTMLInputElement;
    await view.user.clear(first);
    await view.user.type(first, "bread");
    await view.user.click(view.getByRole("tab", { name: "Profile" }));
    act(() => void view.document.handle.change(() => withGifts(GIFTS.slice(1))));
    await act(() => view.document.handle.flush());
    await view.user.click(view.getByRole("tab", { name: "Social" }));
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });

  test("a gift typed before going back to the archetype's values can be dropped", async () => {
    const villager: CharacterJson = { ...withGifts([GIFTS[1] as GiftJson]), key: "villager" };
    const view = await open({ ...withGifts(GIFTS), inherits: { archetype: { document: "villager" } } } as unknown as CharacterJson, (host) => {
      host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
    });
    await view.user.type(fields(view)[2] as HTMLInputElement, "copper ore");
    expect(view.queryByRole("button", { name: "Discard mine" })).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Use Villager's again" }));
    expect(fields(view).map((field) => field.value)).toEqual(["copper ore"]);
    expect(fields(view)[0]?.readOnly).toBe(true);
    expect(view.getByText("This gift was not added. Choose Customize to add it, or discard it.")).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("button", { name: "Discard mine" }));
    expect(view.queryByRole("textbox", { name: "Item" })).toBeNull();
    expect(document.activeElement).toBe(view.getByRole("heading", { name: "Social" }));
    await act(() => view.document.handle.flush());
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
  });

  test("a gift typed before going back to the archetype's values is there to add after customizing", async () => {
    const villager: CharacterJson = { ...withGifts([GIFTS[1] as GiftJson]), key: "villager" };
    const view = await open({ ...withGifts(GIFTS), inherits: { archetype: { document: "villager" } } } as unknown as CharacterJson, (host) => {
      host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
    });
    await view.user.type(fields(view)[2] as HTMLInputElement, "copper ore");
    await view.user.click(view.getByRole("button", { name: "Use Villager's again" }));
    await view.user.click(view.getByRole("button", { name: "Customize" }));
    await view.user.click(view.getByRole("button", { name: "Add gift" }));
    expect(items(view)).toEqual(["bread", "copper ore"]);
  });

  describe("an item typed into a gift that someone else takes away", () => {
    const villager: CharacterJson = { ...withGifts([{ id: "v1", item: "honey", reaction: "LIKE" }]), key: "villager" };

    /**
     * Opens Mira, built on the villager, and types over her first gift without leaving the field.
     *
     * @param text - what is typed
     * @returns the view
     */
    async function typed(text: string): Promise<View> {
      const view = await open({ ...withGifts(GIFTS), inherits: { archetype: { document: "villager" } } } as unknown as CharacterJson, (host) => {
        host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: villager });
      });
      const first = fields(view)[0] as HTMLInputElement;
      await view.user.clear(first);
      await view.user.type(first, text);
      return view;
    }

    /**
     * Changes Mira's values as a colleague elsewhere does, and lets this tab hear of it.
     *
     * @param view - the open character
     * @param values - her values from then on
     */
    async function elsewhere(view: View, values: CharacterJson["values"]): Promise<void> {
      view.host.server.edit(view.documentId, (content) => ({ ...(content as CharacterJson), values }));
      await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
    }

    /**
     * Waits until nothing is unsaved.
     *
     * @param view - the open character
     */
    async function saved(view: View): Promise<void> {
      await act(() => view.document.handle.flush());
      await waitFor(() => expect(view.document.handle.saveState.status).toBe("saved"), { timeout: patience(5000) });
    }

    test("is asked about, and stored only on the person's word", async () => {
      const view = await typed("pear");
      await elsewhere(view, withGifts(GIFTS.slice(1)).values);
      expect((await view.findByRole("alert")).textContent).toBe("The gift apple was removed in the meantime. You had typed pear. Stored, it becomes a new gift.");
      expect(view.document.handle.saveState.status).toBe("pending");
      expect(items(view)).toEqual(["bread"]);
      await leaveAndReturn(view);
      expect((await view.findByRole("alert")).textContent).toContain("pear");
      await view.user.click(view.getByRole("button", { name: "Store mine" }));
      expect(items(view)).toEqual(["bread", "pear"]);
      expect(view.queryByRole("alert")).toBeNull();
      expect(document.activeElement).toBe(view.getByRole("heading", { name: "Social" }));
      await saved(view);
    });

    test("goes when the person discards it", async () => {
      const view = await typed("pear");
      await elsewhere(view, withGifts(GIFTS.slice(1)).values);
      await view.user.click(await view.findByRole("button", { name: "Discard mine" }));
      expect(view.queryByRole("alert")).toBeNull();
      expect(items(view)).toEqual(["bread"]);
      await saved(view);
    });

    test("is asked about when the person was in another section meanwhile", async () => {
      const view = await typed("bread");
      await view.user.click(view.getByRole("tab", { name: "Profile" }));
      await elsewhere(view, withGifts([]).values);
      await view.user.click(view.getByRole("tab", { name: "Social" }));
      expect((await view.findByRole("alert")).textContent).toContain("You had typed bread.");
      expect(view.document.handle.saveState.status).toBe("pending");
    });

    test("waits through the archetype's values, and can be stored once the character has its own again", async () => {
      const view = await typed("pear");
      await elsewhere(view, {});
      expect((await view.findByRole("alert")).textContent).toContain("You had typed pear.");
      expect(view.document.handle.saveState.status).toBe("pending");
      expect(view.queryByRole("button", { name: "Store mine" })).toBeNull();
      await view.user.click(view.getByRole("button", { name: "Customize" }));
      await view.user.click(await view.findByRole("button", { name: "Store mine" }));
      expect(items(view)).toEqual(["honey", "pear"]);
      expect(view.queryByRole("alert")).toBeNull();
      await saved(view);
    });

    test("is not asked about when the person removes the gift or takes the archetype's values", async () => {
      for (const own of ["Remove gift apple", "Use Villager's again"]) {
        const view = await typed("bread{Enter}");
        await view.user.click(view.getAllByRole("button", { name: own })[0] as HTMLElement);
        await waitFor(() => expect(view.queryByRole("textbox", { name: "Item", description: "bread already has a reaction." })).toBeNull());
        expect(view.queryByRole("alert")).toBeNull();
        await saved(view);
        // What a colleague stores later brings nothing back.
        await elsewhere(view, withGifts([{ id: "g9", item: "plum", reaction: "LIKE" }]).values);
        expect(view.queryByRole("alert")).toBeNull();
        cleanup();
      }
    });
  });
});
