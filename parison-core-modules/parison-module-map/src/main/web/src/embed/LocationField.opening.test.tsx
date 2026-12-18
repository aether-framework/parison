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
 * Where the place picker opens and how its search answers: on the map of the field's value, else on the map near the
 * field's subject (a character's home, the stop before), else on the map a place was last picked on, else on the first
 * map; Escape takes back a typed search before it closes; and the person's words for a place find it.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { LocationRef } from "../api.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "../view/context.ts";
import { fakeStage } from "../view/fixture.test-support.ts";
import { openingMap } from "./LocationField.tsx";

/** The demo map, first by name, where the picker must not open by habit. */
const BERG = "019a0000-0000-7000-8000-00000000c001";

/** Mira's village, where her home is. */
const SONNENBACH = "019a0000-0000-7000-8000-00000000c002";

/** The market town. */
const WIESENTAL = "019a0000-0000-7000-8000-00000000c003";

/**
 * A stable object id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function idOf(n: number): string {
  return `019a0000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/**
 * A small map with the given named places.
 *
 * @param first - the number of the first object's id
 * @param names - the places' names, as the importer writes them
 * @returns the map's content
 */
function smallMap(first: number, names: readonly string[]): unknown {
  const objects: Record<string, unknown> = {};
  names.forEach((name, index) => {
    objects[idOf(first + index)] = { x: 40 + index * 48, y: 80, tmxId: index + 1, order: String(index + 1).padStart(5, "0"), name, width: 32, height: 32 };
  });
  return {
    head: { orientation: "orthogonal", renderOrder: "right-down", width: 30, height: 20, tileWidth: 16, tileHeight: 16, infinite: false, tilesets: [], layers: [{ id: "poi", kind: "OBJECTS", name: "Places" }] },
    parts: { "objects/poi/0,0": objects },
  };
}

/** The home in Sonnenbach. */
const MIRA_HOUSE = idOf(201);

/** The field's subject document type. */
const CAST = documentType<unknown>("acme.cast", "cast");

/** What the next rendered field starts with. */
let setup: { readonly value: LocationRef | null; readonly nearMaps?: readonly string[] } = { value: null };

/**
 * A view with one place field, set up by {@link setup}.
 *
 * @returns the view
 */
function CastView(): ReactElement {
  const [at, setAt] = useState<LocationRef | null>(setup.value);
  return (
    <StageEnvironmentContext value={fakeStage({ width: 480, height: 360 })}>
      <ProvidedOutlet
        slot="core.map/location-field@1"
        props={{ value: at, onChange: setAt, label: "Stop", ...(setup.nearMaps === undefined ? {} : { nearMaps: setup.nearMaps }) }}
        absent={<p>No map module</p>}
      />
      <output aria-label="at">{at === null ? "none" : `${at.map.document}#${at.object}`}</output>
    </StageEnvironmentContext>
  );
}

/** The module of the view. */
const castModule = defineModule({ id: "acme.cast", views: [{ id: "cast", documentType: CAST, load: async () => CastView }] });

/**
 * Renders the field with three maps in the project, the demo map first by name.
 *
 * @param next - what the field starts with
 * @param town - the market town's content, by default one with a few named places
 * @returns the rendered view
 */
async function renderField(next: typeof setup, town: unknown = smallMap(301, ["market_stall", "well_old", "bld_inn", "lamp_1"])): Promise<Awaited<ReturnType<typeof renderView>>> {
  setup = next;
  const host = createFakeHost({ modules: [definition] });
  const view = await renderView(CastView, {
    documentType: CAST,
    content: {},
    module: castModule,
    host,
    projectWork: [
      { id: BERG, module: "core.map", type: "map", name: "Berg - Demo", parted: true, content: smallMap(101, ["bld_cabin", "bld_mine"]) },
      { id: SONNENBACH, module: "core.map", type: "map", name: "Sonnenbach", parted: true, content: smallMap(201, ["bld_house_mira", "bld_chapel"]) },
      { id: WIESENTAL, module: "core.map", type: "map", name: "Wiesental", parted: true, content: town },
    ],
  });
  await view.host.clock.advance(0);
  return view;
}

/**
 * Opens the picker and waits until it lists places.
 *
 * @param view - the rendered view
 * @returns the dialog, its map choice, its list and its search
 */
async function openPicker(view: Awaited<ReturnType<typeof renderView>>): Promise<{ readonly dialog: HTMLElement; readonly map: HTMLElement; readonly list: HTMLElement; readonly search: HTMLElement }> {
  const field = await view.findByRole("group", { name: "Stop" });
  const opener = await waitFor(() => within(field).getByRole("button", { name: /Choose a place|Change/ }), { timeout: patience(5000) });
  await view.user.click(opener);
  const dialog = await view.findByRole("dialog");
  const list = await within(dialog).findByRole("listbox", { name: "Search places" });
  await waitFor(() => expect(within(list).queryAllByRole("option").length).toBeGreaterThan(0), { timeout: patience(5000) });
  return { dialog, map: within(dialog).getByRole("combobox", { name: "Map" }), list, search: within(dialog).getByRole("combobox", { name: "Search places" }) };
}

describe("where the place picker opens", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("the first candidate the project has wins, else the first map", () => {
    const maps = [{ id: BERG }, { id: SONNENBACH }, { id: WIESENTAL }];
    expect(openingMap([undefined, SONNENBACH, WIESENTAL], maps)).toBe(SONNENBACH);
    expect(openingMap([null, "gone-map", WIESENTAL], maps)).toBe(WIESENTAL);
    expect(openingMap(["gone-map"], maps)).toBe(BERG);
    expect(openingMap([], maps)).toBe(BERG);
    expect(openingMap([SONNENBACH], [])).toBeNull();
  });

  test("a stop of Mira's opens on the map of her home, not on the demo map listed first", async () => {
    const view = await renderField({ value: null, nearMaps: [SONNENBACH] });
    const { map, list } = await openPicker(view);
    expect(map.textContent).toContain("Sonnenbach");
    expect(within(list).queryAllByRole("option").map((option) => option.getAttribute("aria-label"))).toContain("House mira");
  });

  test("the field's own place wins over the near maps", async () => {
    const view = await renderField({ value: { map: { document: SONNENBACH }, object: MIRA_HOUSE }, nearMaps: [WIESENTAL] });
    const { map } = await openPicker(view);
    expect(map.textContent).toContain("Sonnenbach");
  });

  test("with nothing near, the picker opens where a place was last picked, and a pick is remembered", async () => {
    const first = await renderField({ value: null, nearMaps: [WIESENTAL] });
    const { list } = await openPicker(first);
    await first.user.dblClick(within(list).getAllByRole("option")[0] as HTMLElement);
    await waitFor(() => expect(first.getByLabelText("at").textContent).toContain(WIESENTAL), { timeout: patience(5000) });
    cleanup();

    const second = await renderField({ value: null });
    const { map } = await openPicker(second);
    expect(map.textContent).toContain("Wiesental");
  });

  test("with nothing near and nothing picked yet, the picker opens on the first map", async () => {
    const view = await renderField({ value: null });
    const { map } = await openPicker(view);
    expect(map.textContent).toContain("Berg - Demo");
  });
});

describe("what the field says of a place it cannot list", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("an object that lost its name is still there and says so", async () => {
    const view = await renderField({ value: { map: { document: WIESENTAL }, object: idOf(301) } }, smallMap(301, ["", "well_old"]));
    const field = await view.findByRole("group", { name: "Stop" });
    await waitFor(() => expect(field.textContent).toContain("no longer a place"), { timeout: patience(5000) });
    expect(field.textContent).not.toContain("gone");
  });

  test("a deleted object is gone", async () => {
    const view = await renderField({ value: { map: { document: WIESENTAL }, object: idOf(399) } });
    const field = await view.findByRole("group", { name: "Stop" });
    await waitFor(() => expect(field.textContent).toContain("This place is gone from its map"), { timeout: patience(5000) });
  });
});

describe("places the picker lists", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("an object stored in two buckets is one choice, and places of one name on one layer say their cells", async () => {
    const twin = { tmxId: 9, order: "00009", name: "bee_house", width: 32, height: 32 };
    const town = smallMap(301, ["market_stall", "bee_house"]) as { readonly parts: Readonly<Record<string, Readonly<Record<string, unknown>>>> };
    const stored = town.parts["objects/poi/0,0"] ?? {};
    // The same well in two buckets, as a move interrupted half way leaves it, and a second bee house on the layer.
    const parts = { "objects/poi/0,0": { ...stored, [idOf(310)]: { ...twin, name: "well", x: 40, y: 80 } }, "objects/poi/1,0": { [idOf(310)]: { ...twin, name: "well", x: 300, y: 80 }, [idOf(311)]: { ...twin, x: 328, y: 80 } } };
    const view = await renderField({ value: { map: { document: WIESENTAL }, object: idOf(310) } }, { ...town, parts });
    const { list } = await openPicker(view);
    await waitFor(() => expect(within(list).getAllByRole("option").map((option) => `${option.getAttribute("aria-label") ?? ""}: ${option.getAttribute("aria-description") ?? ""}`).sort()).toEqual([
      "Bee house: Cell 20, 5 · Places",
      "Bee house: Cell 5, 5 · Places",
      "Market stall: ",
      "Well: ",
    ]), { timeout: patience(5000) });
    expect(within(list).getAllByRole("option", { selected: true }).length).toBe(1);
  });
});

describe("the place picker's search", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("Escape first takes back the typed search, and a second Escape closes the picker", async () => {
    const view = await renderField({ value: null, nearMaps: [WIESENTAL] });
    const { search } = await openPicker(view);
    await view.user.type(search, "zzz");
    expect(search).toHaveProperty("value", "zzz");
    await view.user.keyboard("{Escape}");
    expect(view.getByRole("dialog")).toBeTruthy();
    expect(view.getByRole("combobox", { name: "Search places" })).toHaveProperty("value", "");
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(view.queryByRole("dialog")).toBeNull(), { timeout: patience(5000) });
    expect(view.getByLabelText("at").textContent).toBe("none");
  });

  test("German words find the market stall and the well", async () => {
    const view = await renderField({ value: null, nearMaps: [WIESENTAL] });
    const { list, search } = await openPicker(view);
    await view.user.type(search, "Markt");
    await waitFor(() => expect(within(list).queryAllByRole("option").map((option) => option.getAttribute("aria-label"))).toContain("Market stall"), { timeout: patience(5000) });
    await view.user.clear(search);
    await view.user.type(search, "Brunnen");
    await waitFor(() => expect(within(list).queryAllByRole("option").map((option) => option.getAttribute("aria-label"))).toContain("Well old"), { timeout: patience(5000) });
  });
});
