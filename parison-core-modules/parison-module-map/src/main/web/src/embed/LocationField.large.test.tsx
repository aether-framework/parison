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
 * The place picker on a big imported map: thousands of objects, most of them machinery (critter zones, lamps, rocks,
 * collision shapes), a few dozen buildings named the way an importer writes them (`bld_inn`), doors, a contributed
 * location kind, an interior map in its own folder and world chunks. The picker must lead with the places, keep the
 * machinery a step away, find places in the person's words, keep the selection through every change of view, and stay
 * quick.
 *
 * @packageDocumentation
 */

import { contribute, defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { LocationRef } from "../api.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "../view/context.ts";
import { fakeStage } from "../view/fixture.test-support.ts";

/** The big outdoor map. */
const BIG = "019a0000-0000-7000-8000-00000000b001";

/** The inn's interior map, in the interiors folder. */
const INN = "019a0000-0000-7000-8000-00000000b002";

/** A world chunk map, in the world folder. */
const CHUNK = "019a0000-0000-7000-8000-00000000b003";

/** The kind a contributing module declares for its spots. */
const SPOT_KIND = {
  contributor: "acme.npc",
  data: {
    name: "spot",
    displayName: { en: "NPC spot", de: "NPC-Platz", ja: "NPC の位置" },
    icon: "user-round",
    shapes: ["point"],
    defaultShape: "point",
    tmxType: "npc_spot",
    location: true,
    schema: { name: "spot", label: { en: "Spot" }, fields: [] },
  },
};

/** The buildings of the big map, as the importer names them. */
const BUILDINGS = ["bld_inn", "bld_bakery", "bld_chapel", "bld_smithy", ...Array.from({ length: 30 }, (_, index) => `bld_house_${String(index + 1)}`)];

/**
 * A stable object id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function idOf(n: number): string {
  return `019a0000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** The id of `bld_house_3`, the place the field starts on. */
let HOUSE_3 = "";

/** How many objects the big map has. */
let TOTAL = 0;

/**
 * Builds the big map: buildings, doors, NPC spots, critter zones, lamps, rocks, flowers and unnamed collision shapes,
 * spread over many buckets of three object layers.
 *
 * @returns the map's content
 */
function bigMap(): unknown {
  const parts: Record<string, Record<string, unknown>> = {};
  let n = 1;
  const put = (layer: string, object: Record<string, unknown>): string => {
    const id = idOf(n);
    const x = ((n * 97) % 380) * 16 + 8;
    const y = ((n * 61) % 380) * 16 + 8;
    n += 1;
    const key = `objects/${layer}/${String(Math.floor(x / 512))},${String(Math.floor(y / 512))}`;
    parts[key] = { ...(parts[key] ?? {}), [id]: { x, y, tmxId: n, order: String(n).padStart(5, "0"), ...object } };
    return id;
  };
  for (const name of BUILDINGS) {
    const id = put("ysort", { name, width: 64, height: 64 });
    if (name === "bld_house_3") {
      HOUSE_3 = id;
    }
  }
  for (let index = 1; index <= 60; index += 1) {
    put("ysort", { name: `Door ${String(index)}`, type: "door", width: 16, height: 16 });
  }
  for (const name of ["bar_front", "bar_behind", "market_stall", "chapel_bench", "well_side", "pier_end"]) {
    put("spots", { name, type: "npc_spot", shape: "point" });
  }
  for (let index = 0; index < 1500; index += 1) {
    put("ambient", { name: `critter_zone_disk_frog_${String(index)}_${String(index % 7)}_0`, type: "critter_zone", width: 32, height: 32 });
  }
  for (let index = 0; index < 400; index += 1) {
    put("ambient", { name: `lamp_${String(index)}`, type: "lamp", shape: "point" });
  }
  for (let index = 0; index < 1200; index += 1) {
    put("ysort", { name: `rock_${String(index)}`, width: 16, height: 16 });
  }
  for (let index = 0; index < 800; index += 1) {
    put("ysort", { name: index % 2 === 0 ? "primroses" : "crocus_s", width: 16, height: 16 });
  }
  for (let index = 0; index < 1000; index += 1) {
    put("collision", { type: "collision", width: 16, height: 8 });
  }
  TOTAL = n - 1;
  return {
    head: {
      orientation: "orthogonal",
      renderOrder: "right-down",
      width: 400,
      height: 400,
      tileWidth: 16,
      tileHeight: 16,
      infinite: false,
      tilesets: [],
      layers: [
        { id: "ground", kind: "TILES", name: "Background", width: 400, height: 400 },
        { id: "ysort", kind: "OBJECTS", name: "YSort" },
        { id: "spots", kind: "OBJECTS", name: "NPC Spots" },
        { id: "ambient", kind: "OBJECTS", name: "Ambient" },
        { id: "collision", kind: "OBJECTS", name: "Collision" },
      ],
    },
    parts,
  };
}

/**
 * A small interior map with its exit and an NPC spot.
 *
 * @returns the map's content
 */
function innMap(): unknown {
  return {
    head: {
      orientation: "orthogonal",
      renderOrder: "right-down",
      width: 20,
      height: 15,
      tileWidth: 16,
      tileHeight: 16,
      infinite: false,
      tilesets: [],
      layers: [{ id: "poi", kind: "OBJECTS", name: "POI" }],
    },
    parts: {
      "objects/poi/0,0": {
        [idOf(90001)]: { x: 40, y: 200, tmxId: 1, order: "00001", name: "exit_inn", type: "exit", width: 16, height: 16 },
        [idOf(90002)]: { x: 120, y: 80, tmxId: 2, order: "00002", name: "bar_front", type: "npc_spot", shape: "point" },
      },
    },
  };
}

/** The contributor's document type. */
const CAST = documentType<unknown>("acme.cast", "cast");

/**
 * The contributor's view: a home field that starts on `bld_house_3`.
 *
 * @returns the view
 */
function CastView(): ReactElement {
  const [home, setHome] = useState<LocationRef | null>({ map: { document: BIG }, object: HOUSE_3 });
  return (
    <StageEnvironmentContext value={fakeStage({ width: 480, height: 360 })}>
      <ProvidedOutlet slot="core.map/location-field@1" props={{ value: home, onChange: setHome, label: "Lives in" }} absent={<p>No map module</p>} />
      <output aria-label="home">{home === null ? "none" : `${home.map.document}#${home.object}`}</output>
    </StageEnvironmentContext>
  );
}

/** The contributing module. */
const castModule = defineModule({ id: "acme.cast", views: [{ id: "cast", documentType: CAST, load: async () => CastView }], contributions: [contribute("core.map/view-settings@1", "none", { kind: "switch", title: "none", initial: false })] });

/**
 * Renders the cast view with the big map, the inn and a world chunk in the project.
 *
 * @returns the rendered view
 */
async function renderCast(): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({ modules: [definition], extensions: { "core.map/object-kinds@1": [SPOT_KIND] } });
  const view = await renderView(CastView, {
    documentType: CAST,
    content: {},
    module: castModule,
    host,
    projectWork: [
      { id: BIG, module: "core.map", type: "map", name: "Sonnenbach", parted: true, content: bigMap() },
      { id: INN, module: "core.map", type: "map", name: "inn", parted: true, content: innMap(), location: "maps › interiors" },
      { id: CHUNK, module: "core.map", type: "map", name: "sonnenbach_0_0", parted: true, content: innMap(), location: "maps › world" },
    ],
  });
  await view.host.clock.advance(0);
  return view;
}

/**
 * Opens the picker from the field and waits until its places are listed.
 *
 * @param view - the rendered view
 * @returns the list box and the search field
 */
async function openPicker(view: Awaited<ReturnType<typeof renderView>>): Promise<{ readonly list: HTMLElement; readonly search: HTMLElement }> {
  const field = await view.findByRole("group", { name: "Lives in" });
  await waitFor(() => expect(within(field).getByText("House 3")).toBeTruthy(), { timeout: patience(5000) });
  await view.user.click(within(field).getByRole("button", { name: "Change" }));
  const list = await view.findByRole("listbox", { name: "Search places" });
  await waitFor(() => expect(within(list).queryAllByRole("option").length).toBeGreaterThan(0), { timeout: patience(5000) });
  return { list, search: view.getByRole("combobox", { name: "Search places" }) };
}

/**
 * The names of the options a list shows, in order.
 *
 * @param list - the list box
 * @returns the names
 */
function optionNames(list: HTMLElement): string[] {
  return within(list).queryAllByRole("option").map((option) => option.getAttribute("aria-label") ?? "");
}

describe("the place picker on a big imported map", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  test("the fixture is big and mixed", () => {
    bigMap();
    expect(TOTAL).toBeGreaterThanOrEqual(5000);
  });

  test("places lead: buildings, doors and spots come first, machinery and decoration stay out of the first view", async () => {
    const view = await renderCast();
    const { list } = await openPicker(view);
    const groups = within(list).getAllByRole("group").map((group) => group.getAttribute("aria-label"));
    // The map's interiors come first, then the places of the map, by the name people read.
    expect(groups).toEqual(["Interiors", "Buildings", "Door", "NPC spot"]);
    const names = optionNames(list);
    // An importer's prefix is no part of the name people read.
    expect(names).toContain("House 3");
    expect(names).toContain("Bakery");
    expect(names.some((name) => /bld/i.test(name))).toBe(false);
    for (const machine of ["Critter zone", "Lamp", "Rock", "Primroses"]) {
      expect(names.some((name) => name.startsWith(machine))).toBe(false);
    }
    // The technical objects are a click away, counted.
    const more = view.getByRole("button", { name: /technical objects/ });
    expect(more.textContent).toMatch(/3,100/);
    expect(more.getAttribute("aria-pressed")).toBe("false");
    // Decoration without a class is folded as before.
    expect(view.getByRole("button", { name: /Without a class/ }).getAttribute("aria-expanded")).toBe("false");
  });

  test("show all reaches the machinery, and the list stays bounded while the selection stays", async () => {
    const view = await renderCast();
    const { list, search } = await openPicker(view);
    const house = within(list).getByRole("option", { name: "House 3" });
    expect(house.getAttribute("aria-selected")).toBe("true");
    await view.user.click(view.getByRole("button", { name: /technical objects/ }));
    await waitFor(() => expect(within(list).getAllByRole("group").map((group) => group.getAttribute("aria-label"))).toContain("Critter zone"));
    expect(view.getByRole("button", { name: /technical objects/ }).getAttribute("aria-pressed")).toBe("true");
    // Places still lead; the machinery follows them.
    const groups = within(list).getAllByRole("group").map((group) => group.getAttribute("aria-label"));
    expect(groups.indexOf("Buildings")).toBeLessThan(groups.indexOf("Critter zone"));
    // Thousands of rows are never put in the page at once.
    expect(within(list).getAllByRole("option").length).toBeLessThanOrEqual(400);
    expect(view.getByText(/Search to narrow/)).toBeTruthy();
    // The selection is kept.
    expect(within(list).getByRole("option", { name: "House 3" }).getAttribute("aria-selected")).toBe("true");
    expect(search.getAttribute("aria-activedescendant")).toBe(within(list).getByRole("option", { name: "House 3" }).id);
  });

  test("search finds places by name and by the word for their kind, and offers hidden matches", async () => {
    const view = await renderCast();
    const { list, search } = await openPicker(view);
    fireEvent.change(search, { target: { value: "bakery" } });
    await waitFor(() => expect(optionNames(list)).toEqual(["Bakery"]));
    // "building" is no part of any name: the kind's word finds them all.
    fireEvent.change(search, { target: { value: "building" } });
    await waitFor(() => expect(optionNames(list).length).toBe(BUILDINGS.length));
    // The importer's own name finds the place too.
    // A word for a place in another language finds the places named so: the German "Haus" finds the houses.
    fireEvent.change(search, { target: { value: "Haus" } });
    await waitFor(() => expect(optionNames(list)).toContain("House 3"));
    expect(optionNames(list).every((name) => name.startsWith("House "))).toBe(true);
    fireEvent.change(search, { target: { value: "bld_smithy" } });
    await waitFor(() => expect(optionNames(list)).toEqual(["Smithy"]));
    // A match among the technical objects only is offered, not hidden silently.
    fireEvent.change(search, { target: { value: "frog_12_5" } });
    await waitFor(() => expect(view.getByRole("button", { name: /Show 1 technical object/ })).toBeTruthy());
    expect(optionNames(list)).toEqual([]);
    await view.user.click(view.getByRole("button", { name: /Show 1 technical object/ }));
    await waitFor(() => expect(optionNames(list)).toEqual(["Critter zone disk frog 12 5 0"]));
    // Clearing the search brings the places back, the current one still selected.
    fireEvent.change(search, { target: { value: "" } });
    await waitFor(() => expect(within(list).getByRole("option", { name: "House 3" }).getAttribute("aria-selected")).toBe("true"));
  });

  test("a building with an interior names it, and the interior map is a step into its places", async () => {
    const view = await renderCast();
    const { list, search } = await openPicker(view);
    const inn = within(list).getByRole("option", { name: "Inn" });
    expect(inn.textContent).toMatch(/Inside: inn/);
    const interior = within(within(list).getByRole("group", { name: "Interiors" })).getByRole("option", { name: /^inn/ });
    // World chunks are no interiors.
    expect(within(list).queryByRole("option", { name: /sonnenbach_0_0/ })).toBeNull();
    fireEvent.click(interior);
    fireEvent.keyDown(search, { key: "Enter" });
    // The dialog now shows the inn's places; the field keeps its value until a place there is chosen.
    await waitFor(() => expect(optionNames(list)).toContain("Exit inn"));
    expect(view.getByLabelText("home").textContent).toBe(`${BIG}#${HOUSE_3}`);
    fireEvent.change(search, { target: { value: "exit" } });
    await waitFor(() => expect(optionNames(list)).toEqual(["Exit inn"]));
    fireEvent.keyDown(search, { key: "ArrowDown" });
    fireEvent.keyDown(search, { key: "Enter" });
    await waitFor(() => expect(view.getByLabelText("home").textContent).toBe(`${INN}#${idOf(90001)}`));
  });

  test("the picker opens and filters quickly with thousands of objects", async () => {
    const view = await renderCast();
    const field = await view.findByRole("group", { name: "Lives in" });
    await waitFor(() => expect(within(field).getByText("House 3")).toBeTruthy(), { timeout: patience(5000) });
    const opened = performance.now();
    fireEvent.click(within(field).getByRole("button", { name: "Change" }));
    const list = await view.findByRole("listbox", { name: "Search places" });
    await waitFor(() => expect(within(list).queryAllByRole("option").length).toBeGreaterThan(0), { timeout: patience(5000) });
    const openTime = performance.now() - opened;
    const search = view.getByRole("combobox", { name: "Search places" });
    const times: number[] = [];
    for (const query of ["h", "ho", "hou", "house", "house 1"]) {
      const started = performance.now();
      fireEvent.change(search, { target: { value: query } });
      await waitFor(() => expect(optionNames(list).every((name) => name.toLowerCase().includes(query) || name === "")).toBe(true));
      times.push(performance.now() - started);
    }
    // Generous bounds for a slow test machine; the list before the change took seconds on such a map.
    expect(openTime).toBeLessThan(patience(3000));
    expect(Math.max(...times)).toBeLessThan(patience(600));
  });
});
