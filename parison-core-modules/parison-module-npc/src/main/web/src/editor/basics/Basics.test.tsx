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
 * Walks through a character's basics as a person uses them: a role chosen and undone, the everyday home set and
 * cleared while a conditional home stays, the guide that asks for a missing home, an archetype change declined, and
 * the document name taken over as the display name exactly when nothing names the character yet.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";
import type { ProvidedProps } from "@parison/module-sdk";
import { createFakeHost, fakeService, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import type { CastJson } from "../../service/documents.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";

/** The cast. */
const CAST: CastJson = { roles: [{ key: "baker", name: "Baker" }], activities: [], expressions: [] };

/** The market square. */
const MARKET = { map: { document: "map-town" }, object: "market" };

/** A home for winter nights only. */
const WINTER = { id: "h-winter", when: { flag: "winter" }, at: { map: { document: "map-town" }, object: "inn" } };

/**
 * A stand-in for the map module's location field: one button that picks the market, and, as in the real field, one
 * that clears the place.
 *
 * @param props - the field's properties
 * @returns the field
 */
function FakeLocation(props: ProvidedProps<"core.map/location-field@1">): ReactElement {
  return (
    <>
      <button type="button" aria-label={props.label} disabled={props.disabled} onClick={() => props.onChange(MARKET)}>
        {props.value === null ? "Choose a place" : "Market square"}
      </button>
      {props.value === null || props.disabled === true ? null : (
        <button type="button" onClick={() => props.onChange(null)}>
          Clear {props.label}
        </button>
      )}
    </>
  );
}

/** The map module, offering only the location field. */
const map = defineModule({
  id: "core.map",
  views: [],
  slots: [defineProvidedComponent("core.map/location-field@1")],
  contributions: [provideComponent("core.map/location-field@1", async () => FakeLocation)],
});

/** Translation, with no strings. */
const STRINGS = fakeService("core.translation/strings@1", {
  find: () => Promise.resolve([]),
  ofDocument: () => Promise.resolve({}),
  string: () => Promise.resolve(null),
  subscribe: () => () => undefined,
});

/** How {@link open} sets up the editor. */
interface Setup {
  /** How the person answers a question. */
  readonly confirm?: boolean;
  /** Whether the map module is there, by default yes. */
  readonly maps?: boolean;
  /** Whether Translation is there. */
  readonly translation?: boolean;
  /** The person's role in the project. */
  readonly role?: "EDITOR" | "VIEWER";
  /** The project's cast. */
  readonly cast?: CastJson;
  /** How the image picker answers. */
  readonly pickAsset?: () => { readonly asset: string };
  /** Prepares the server before the editor opens. */
  readonly prepare?: (host: FakeHost) => void;
}

/**
 * Opens Mira in the character editor with the cast and the Villager archetype on the fake server.
 *
 * @param character - Mira's content
 * @param setup - how the editor is set up
 * @returns the view and the host
 */
async function open(character: CharacterJson, setup: Setup = {}) {
  const host: FakeHost = createFakeHost({
    modules: [definition, ...(setup.maps === false ? [] : [map]), ...(setup.translation === true ? [STRINGS] : [])],
    confirm: setup.confirm ?? true,
    role: setup.role ?? "EDITOR",
    ...(setup.pickAsset === undefined ? {} : { pickAsset: setup.pickAsset }),
  });
  host.setExtensions("core.npc/aspects@1", []);
  host.setAction("core.npc.character_text", (input) => ({ key: "mira.name", text: (input as { readonly text: string }).text, linked: false }));
  host.server.add({ id: "cast", module: "core.npc", type: "cast", name: "Cast", content: setup.cast ?? CAST });
  host.server.add({ id: "villager", module: "core.npc", type: "archetype", name: "Villager", content: { key: "villager", values: { homes: [{ id: "h-v", when: { all: [] }, at: MARKET }] } } });
  host.server.add({ id: "mira", module: "core.npc", type: "character", name: "Mira", content: character });
  setup.prepare?.(host);
  const view = await renderView(viewOf("character"), { content: character, module: definition, host, reopen: "mira" });
  return { view, host };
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

/** The rendered view. */
type View = Awaited<ReturnType<typeof open>>["view"];

/**
 * Chooses an option of a select.
 *
 * @param view - the rendered view
 * @param choice - the select's accessible name
 * @param option - the option's accessible name
 */
async function choose(view: View, choice: string, option: string): Promise<void> {
  await view.user.click(await view.findByRole("combobox", { name: choice }));
  await view.user.click(await view.findByRole("option", { name: option }));
}

afterEach(() => cleanup());

describe("the basics", () => {
  test("a role is chosen from the cast and the choice is undone", async () => {
    const { view } = await open({ key: "mira", values: { homes: [WINTER] } });
    await choose(view, "Role", "Baker");
    await waitFor(() => expect((view.content() as CharacterJson).values?.role).toBe("baker"));
    act(() => view.document.handle.history.undo());
    await waitFor(() => expect((view.content() as CharacterJson)).toEqual({ key: "mira", values: { homes: [WINTER] } }));
  });

  test("the everyday home is set and cleared; the winter home stays", async () => {
    const { view } = await open({ key: "mira", values: { homes: [WINTER] } });
    expect(view.queryByRole("heading", { name: "Where does Mira live?" })).toBeNull();
    await view.user.click(await view.findByRole("button", { name: "Lives at" }));
    await waitFor(() => expect((view.content() as CharacterJson).values?.homes).toEqual([WINTER, { id: expect.any(String), when: { all: [] }, at: MARKET }]));
    // The field has its own way to clear: a second button beside it would do the same under another name.
    const clearing = view.getAllByRole("button", { name: /clear/i });
    expect(clearing.map((button) => button.textContent)).toEqual(["Clear Lives at"]);
    await view.user.click(clearing[0] as HTMLElement);
    await waitFor(() => expect((view.content() as CharacterJson).values?.homes).toEqual([WINTER]));
  });

  test("without the map module, a stored home can still be cleared", async () => {
    const everyday = { id: "h-all", when: { all: [] }, at: MARKET };
    const { view } = await open({ key: "mira", values: { homes: [WINTER, everyday] } }, { maps: false });
    expect(await view.findByText(/Homes are places on maps/)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Clear the home" }));
    await waitFor(() => expect((view.content() as CharacterJson).values?.homes).toEqual([WINTER]));
  });

  test("a home the person picks keeps a home someone else added meanwhile", async () => {
    const { view, host } = await open({ key: "mira", values: { homes: [WINTER] } });
    const field = await view.findByRole("button", { name: "Lives at" });
    const summer = { id: "h-summer", when: { flag: "summer" }, at: MARKET };
    // Both happen before the section is drawn again, as when the place picker was open the whole time.
    act(() => {
      view.document.handle.change((content) => ({ ...(content as CharacterJson), values: { homes: [WINTER, summer] } }) as never, { label: "Other" });
      field.click();
    });
    await waitFor(() => expect((view.content() as CharacterJson).values?.homes).toEqual([WINTER, summer, { id: expect.any(String), when: { all: [] }, at: MARKET }]));
    expect(host.confirmations).toEqual([]);
  });

  test("a portrait picked slowly keeps the portrait someone else chose meanwhile", async () => {
    let meanwhile = (): void => undefined;
    const { view, host } = await open(
      { key: "mira", values: { homes: [WINTER], appearance: { look: { sheet: { rig: { rig: { document: "town" } }, sheet: { asset: "sheet-1" }, recolors: {} } }, variants: [] }, portraits: { happy: { asset: "old" } } } },
      {
        cast: { ...CAST, expressions: [{ id: "happy", key: "happy", name: "Happy" }, { id: "angry", key: "angry", name: "Angry" }] },
        pickAsset: () => {
          meanwhile();
          return { asset: "new" };
        },
      },
    );
    meanwhile = () =>
      view.document.handle.change(
        (content) => ({ ...(content as CharacterJson), values: { ...(content as CharacterJson).values, portraits: { happy: { asset: "old" }, angry: { asset: "theirs" } } } }) as never,
        { label: "Other" },
      );
    await view.user.click(await view.findByRole("tab", { name: "Look" }));
    await view.user.click(await view.findByRole("button", { name: "Replace…" }));
    await waitFor(() => expect((view.content() as CharacterJson).values?.portraits).toEqual({ happy: { asset: "new" }, angry: { asset: "theirs" } }));
    await view.user.click(await view.findByRole("button", { name: "Remove picture of Happy" }));
    await waitFor(() => expect((view.content() as CharacterJson).values?.portraits).toEqual({ angry: { asset: "theirs" } }));
    expect(host.confirmations).toEqual([]);
  });

  test("a character without a home is asked where it lives, and the answer is stored", async () => {
    const { view } = await open({ key: "mira" });
    const guide = (await view.findByRole("heading", { name: "Where does Mira live?" })).closest("section");
    if (guide === null) throw new Error("no guide");
    await view.user.click(await within(guide).findByRole("button", { name: "Lives at" }));
    await waitFor(() => expect((view.content() as CharacterJson).values?.homes).toEqual([{ id: expect.any(String), when: { all: [] }, at: MARKET }]));
    await waitFor(() => expect(view.queryByRole("heading", { name: "Where does Mira live?" })).toBeNull());
  });

  test("a home from the archetype needs no guide and is only shown until customized", async () => {
    const { view } = await open({ key: "mira", inherits: { archetype: { document: "villager" } } });
    await waitFor(() => expect((view.getByRole("button", { name: "Lives at" }) as HTMLButtonElement).disabled).toBe(true));
    expect(view.queryByRole("heading", { name: "Where does Mira live?" })).toBeNull();
  });

  test("building on an archetype is stored; dropping it would lose its home, asks, and declining keeps the content", async () => {
    const before: CharacterJson = { key: "mira", values: { homes: [WINTER] } };
    const { view } = await open(before, { confirm: false });
    await choose(view, "Built on", "Villager");
    await waitFor(() => expect((view.content() as CharacterJson).inherits).toEqual({ archetype: { document: "villager" } }));
    await choose(view, "Built on", "No archetype");
    await waitFor(() => expect(view.host.confirmations.length).toBe(1));
    expect((view.content() as CharacterJson)).toEqual({ ...before, inherits: { archetype: { document: "villager" } } });
  });

  test("a person who may only look sees the basics without changing them", async () => {
    const { view } = await open({ key: "mira" }, { role: "VIEWER" });
    await waitFor(() => expect(view.getByRole("combobox", { name: "Role" }).hasAttribute("disabled") || view.getByRole("combobox", { name: "Role" }).getAttribute("data-disabled") !== null).toBe(true));
    expect(view.queryByRole("heading", { name: "Where does Mira live?" })).toBeNull();
  });
});

describe("the display name", () => {
  test("a character without a name takes its document name, once", async () => {
    const { host } = await open({ key: "mira" }, { translation: true });
    await waitFor(() => expect(host.actionRuns("core.npc.character_text")).toEqual([{ character: "mira", slot: "name", text: "Mira", base: "" }]));
  });

  test("a character whose archetypes are still being read, or cannot be read, adopts nothing", async () => {
    let release: () => void = () => undefined;
    const inherits = { archetype: { document: "villager" } };
    const named = { key: "villager", values: { name: { table: { document: "t" }, entry: "e" } } };
    const slow = await open({ key: "mira", inherits }, { translation: true, prepare: (host) => {
      host.server.edit("villager", () => named);
      release = host.server.hold("read");
    } });
    const gone = await open({ key: "mira", inherits: { archetype: { document: "nobody" } } }, { translation: true });
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(slow.host.actionRuns("core.npc.character_text")).toEqual([]);
    release();
    await new Promise((resolve) => setTimeout(resolve, 50));
    for (const { host } of [slow, gone]) expect(host.actionRuns("core.npc.character_text")).toEqual([]);
  });

  test("the sections wait for the archetype before they take a change, and a missing one does not hold them back", async () => {
    let release: () => void = () => undefined;
    const slow = await open({ key: "mira", inherits: { archetype: { document: "villager" } } }, { prepare: (host) => {
      release = host.server.hold("read");
    } });
    expect(slow.view.getByText(/archetype .* is not read yet/iu)).toBeTruthy();
    expect(slow.view.getByRole("combobox", { name: "Role" })).toHaveProperty("disabled", true);
    expect(slow.view.getByRole("button", { name: "Lives at" })).toHaveProperty("disabled", true);
    release();
    await waitFor(() => expect(slow.view.queryByText(/is not read yet/u)).toBeNull());
    cleanup();
    const gone = await open({ key: "mira", inherits: { archetype: { document: "nobody" } } });
    await waitFor(() => expect(gone.view.queryByText(/is not read yet/u)).toBeNull());
    expect(gone.view.getByRole("combobox", { name: "Role" })).toHaveProperty("disabled", false);
  });

  test("an archetype that could not be read holds the sections back until it is read again or another is chosen", async () => {
    const inherits = { archetype: { document: "villager" } };
    const broken = {
      prepare: (host: FakeHost) => {
        // The cast and the archetype are read at the same time; both reads fail.
        for (let read = 0; read < 2; read++) host.server.failNext("read", { problem: "network" });
      },
    };
    const again = await open({ key: "mira", inherits }, { ...broken, translation: true });
    expect(await again.view.findByText(/archetype .* could not be read/iu)).toBeTruthy();
    expect(again.view.getByRole("combobox", { name: "Role" })).toHaveProperty("disabled", true);
    expect(again.view.getByRole("textbox", { name: "Name" })).toHaveProperty("readOnly", true);
    await again.view.user.click(again.view.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(again.view.queryByText(/could not be read/u)).toBeNull());
    await waitFor(() => expect(again.view.getByRole("combobox", { name: "Role" })).toHaveProperty("disabled", false));
    expect(again.view.getByRole("textbox", { name: "Name" })).toHaveProperty("readOnly", false);
    cleanup();
    const other = await open({ key: "mira", inherits }, broken);
    await other.view.findByText(/archetype .* could not be read/iu);
    await choose(other.view, "Built on", "No archetype");
    await waitFor(() => expect(other.view.queryByText(/could not be read/u)).toBeNull());
    await waitFor(() => expect(other.view.getByRole("combobox", { name: "Role" })).toHaveProperty("disabled", false));
  });

  test("a named character, a missing Translation or a person who may only look adopts nothing", async () => {
    const named = await open({ key: "mira", values: { name: { table: { document: "t" }, entry: "e" } } }, { translation: true });
    const bare = await open({ key: "mira" });
    const viewer = await open({ key: "mira" }, { translation: true, role: "VIEWER" });
    await new Promise((resolve) => setTimeout(resolve, 50));
    for (const { host } of [named, bare, viewer]) expect(host.actionRuns("core.npc.character_text")).toEqual([]);
  });
});
