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
 * Tests of the terrain panel's name fields where a name a person is typing meets another person's save that moves or
 * removes the terrain set or the terrain the name was typed for.
 *
 * @remarks
 * Found by driving two people in real browsers. The rules checked:
 *
 * - **a name lands where it was typed**: no terrain set and no terrain other than the one the person typed for ever
 *   takes the typed name;
 * - **typed text is never lost without a word**: the typed name is the name of its own set or terrain, is still in a
 *   field of the panel, or ended with a notice that quotes it.
 *
 * Terrain sets and terrains are told apart here by what does not change in a scenario: a set by the color of its
 * first terrain as seeded, a terrain by its color. The seeded sweep prints its seed and its steps when it fails.
 *
 * @packageDocumentation
 */

import { createFakeHost, DOCUMENT_TIMING, patience, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import { TILESET } from "../../documents.ts";
import definition from "../../index.ts";
import { SHEET } from "../../view/fixture.test-support.ts";
import { addWangColor, addWangSet, removeWangColor, removeWangSet } from "../edits.ts";
import type { Raw } from "../edits.ts";
import { TilesetView } from "../TilesetView.tsx";

/** The color of Grass, the first terrain of the set Ground. */
const GRASS = "#00aa00";
/** The color of Sand, the second terrain of the set Ground. */
const SAND = "#ddcc88";
/** The color of Deep, the first terrain of the set Water. */
const DEEP = "#0000aa";
/** The color of Shallow, the second terrain of the set Water. */
const SHALLOW = "#55aaff";

/** The seeds of the random sequences: 1 to 24 in the long run, the first 4 of them in the gate. */
const SEEDS = seedRange(1, 24, 4);

/**
 * Builds the tileset under test: the sets Ground (Grass, Sand) and Water (Deep, Shallow), in that order.
 *
 * @returns the content
 */
function content(): Raw {
  let next: Raw = {
    name: "Meadow",
    tileWidth: 16,
    tileHeight: 16,
    tileCount: 16,
    columns: 4,
    className: "",
    image: { source: "meadow.png", file: { asset: SHEET }, width: 64, height: 64, variants: [] },
    properties: [],
    wangSets: [],
    tiles: [],
  };
  next = addWangSet(next, "Ground", "corner");
  next = addWangColor(next, 0, "Grass", GRASS);
  next = addWangColor(next, 0, "Sand", SAND);
  next = addWangSet(next, "Water", "corner");
  next = addWangColor(next, 1, "Deep", DEEP);
  next = addWangColor(next, 1, "Shallow", SHALLOW);
  return next;
}

/** The rendered editor. */
type View = Awaited<ReturnType<typeof renderView>>;

/**
 * Renders the tileset editor on the terrain panel, which shows the first set, Ground.
 *
 * @returns the view
 */
async function renderTerrains(): Promise<View> {
  const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(TilesetView, { documentType: TILESET, content: content(), module: definition, host });
  await view.host.clock.advance(0);
  await view.user.click(view.getByRole("radio", { name: "Terrains" }));
  return view;
}

/**
 * Lists the terrain sets of a content.
 *
 * @param stored - the content
 * @returns the sets
 */
function setsOf(stored: unknown): readonly Raw[] {
  return ((stored as Raw).wangSets as readonly Raw[] | undefined) ?? [];
}

/**
 * Lists the terrains of a terrain set.
 *
 * @param set - the set
 * @returns the terrains
 */
function terrainsOf(set: Raw): readonly Raw[] {
  return (set.colors as readonly Raw[] | undefined) ?? [];
}

/**
 * Returns the content the server holds.
 *
 * @param view - the view
 * @returns the content
 */
function stored(view: View): Raw {
  return view.host.server.get(view.documentId)?.content as Raw;
}

/**
 * Returns the name of the terrain set whose terrains include a color, as the server holds it.
 *
 * @param view - the view
 * @param color - the color of one of the set's terrains
 * @returns the name, or `null` when no set has such a terrain
 */
function setNameBy(view: View, color: string): string | null {
  const set = setsOf(stored(view)).find((candidate) => terrainsOf(candidate).some((terrain) => terrain.color === color));
  return set === undefined ? null : String(set.name);
}

/**
 * Returns the name of the terrain with a color, as the server holds it.
 *
 * @param view - the view
 * @param color - the terrain's color
 * @returns the name, or `null` when no terrain has the color
 */
function terrainNameBy(view: View, color: string): string | null {
  const terrain = setsOf(stored(view)).flatMap(terrainsOf).find((candidate) => candidate.color === color);
  return terrain === undefined ? null : String(terrain.name);
}

/**
 * Tells whether a typed text is still somewhere the person can see it: in a field of the panel or in a notice.
 *
 * @param view - the view
 * @param text - the typed text
 * @returns whether it is in sight
 */
function inSight(view: View, text: string): boolean {
  const details = view.getByRole("complementary", { name: "Tile details" });
  const inField = [...details.querySelectorAll("input")].some((input) => input.value === text);
  return inField || (details.textContent ?? "").includes(text) || view.host.toasts.some((toast) => toast.message.includes(text));
}

/**
 * Lets another person save a change and lets the editor read it.
 *
 * @param view - the view
 * @param change - the other person's change
 */
async function theySave(view: View, change: (current: Raw) => Raw): Promise<void> {
  view.host.server.edit(view.documentId, (current) => change(current as Raw));
  await view.host.clock.advance(DOCUMENT_TIMING.refreshMs);
}

/**
 * Presses Enter in a field of the panel when it is still there, and lets the save go out.
 *
 * @param view - the view
 * @param label - the field's label
 */
async function enterIn(view: View, label: string): Promise<void> {
  const details = view.getByRole("complementary", { name: "Tile details" });
  const field = within(details).queryByLabelText(label);
  if (field !== null) {
    fireEvent.keyDown(field, { key: "Enter" });
  }
  await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
}

/**
 * Returns the sets in the other order.
 *
 * @param current - the content
 * @returns the content with the sets swapped
 */
function swapSets(current: Raw): Raw {
  return { ...current, wangSets: [...setsOf(current)].reverse() };
}

/**
 * Creates the seeded generator of the sweep (mulberry32).
 *
 * @param seed - the seed
 * @returns a function that gives the next number from 0 up to, not including, 1
 */
function seeded(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

describe("names typed in the terrain panel while another person changes the terrain sets", () => {
  afterEach(cleanup);

  test("a set name typed for Ground does not rename Water when another person reorders the sets", async () => {
    const view = await renderTerrains();
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.change(within(details).getByLabelText("Name"), { target: { value: "Meadowland" } });
    await theySave(view, swapSets);
    await enterIn(view, "Name");
    expect(setNameBy(view, DEEP), "the set of Deep and Shallow keeps its name").toBe("Water");
    expect(setNameBy(view, GRASS) === "Meadowland" || inSight(view, "Meadowland"), "the typed name is Ground's name or still in sight").toBe(true);
  });

  test("a set name typed for Ground does not rename Water when another person deletes Ground", async () => {
    const view = await renderTerrains();
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.change(within(details).getByLabelText("Name"), { target: { value: "Meadowland" } });
    await theySave(view, (current) => removeWangSet(current, 0));
    await enterIn(view, "Name");
    expect(setNameBy(view, DEEP), "the set of Deep and Shallow keeps its name").toBe("Water");
  });

  test("a terrain name typed for Sand does not rename Shallow when another person reorders the sets", async () => {
    const view = await renderTerrains();
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.change(within(details).getByLabelText("Name of terrain 2"), { target: { value: "Dune" } });
    await theySave(view, swapSets);
    await enterIn(view, "Name of terrain 2");
    expect(terrainNameBy(view, SHALLOW), "the terrain of the other set keeps its name").toBe("Shallow");
    expect(terrainNameBy(view, SAND) === "Dune" || inSight(view, "Dune"), "the typed name is Sand's name or still in sight").toBe(true);
  });

  test("a terrain name typed for Sand is not dropped without a word when another person removes Sand", async () => {
    const view = await renderTerrains();
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.change(within(details).getByLabelText("Name of terrain 2"), { target: { value: "Dune" } });
    await theySave(view, (current) => removeWangColor(current, 0, 2));
    expect(terrainNameBy(view, GRASS), "Grass keeps its name").toBe("Grass");
    expect(terrainNameBy(view, SAND) === "Dune" || inSight(view, "Dune"), "the typed name is in a field or in a notice").toBe(true);
  });

  test("a terrain name typed for Sand stays with Sand when another person removes the terrain before it", async () => {
    const view = await renderTerrains();
    const details = view.getByRole("complementary", { name: "Tile details" });
    fireEvent.change(within(details).getByLabelText("Name of terrain 2"), { target: { value: "Dune" } });
    await theySave(view, (current) => removeWangColor(current, 0, 1));
    await enterIn(view, "Name of terrain 1");
    expect(terrainNameBy(view, SAND) === "Dune" || inSight(view, "Dune"), "the typed name is Sand's name, in a field or in a notice").toBe(true);
    expect(terrainNameBy(view, DEEP), "no terrain of the other set takes the name").toBe("Deep");
  });

  test(`${seedsTitle(SEEDS, 24)}: a typed name never lands on another set or terrain and never goes without a word`, async () => {
    const ofGround = (set: Raw): boolean => terrainsOf(set).some((terrain) => terrain.color === GRASS || terrain.color === SAND);
    const fields = [
      { label: "Name", was: "Ground", ownSet: ofGround, ownTerrain: (): boolean => false },
      { label: "Name of terrain 2", was: "Sand", ownSet: (): boolean => false, ownTerrain: (terrain: Raw): boolean => terrain.color === SAND },
    ] as const;
    const others: readonly (readonly [string, (current: Raw) => Raw])[] = [
      ["swap the sets", swapSets],
      ["delete Ground", (current) => removeWangSet(current, 0)],
      ["delete Water", (current) => removeWangSet(current, 1)],
      ["remove Grass", (current) => removeWangColor(current, 0, 1)],
      ["remove Sand", (current) => removeWangColor(current, 0, 2)],
      ["rename Water", (current) => ({ ...current, wangSets: setsOf(current).map((set, index) => (index === 1 ? { ...set, name: "Lake" } : set)) })],
    ];
    const failures: string[] = [];
    for (const seed of SEEDS) {
      const random = seeded(seed);
      const field = fields[Math.floor(random() * fields.length)] ?? fields[0];
      const other = others[Math.floor(random() * others.length)] ?? others[0];
      if (other === undefined) {
        continue;
      }
      const [said, change] = other;
      const finish = ["Enter", "blur", "nothing"][Math.floor(random() * 3)] ?? "Enter";
      const typed = `Typed${String(seed)}`;
      const view = await renderTerrains();
      const details = view.getByRole("complementary", { name: "Tile details" });
      fireEvent.change(within(details).getByLabelText(field.label), { target: { value: typed } });
      await theySave(view, change);
      const still = within(details).queryByLabelText(field.label);
      if (still !== null && finish === "Enter") {
        fireEvent.keyDown(still, { key: "Enter" });
      } else if (still !== null && finish === "blur") {
        fireEvent.blur(still);
      }
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      const steps = `seed ${String(seed)}: type "${typed}" into "${field.label}" (${field.was}), they ${said}, read, ${finish}`;
      const named = setsOf(stored(view)).filter((set) => set.name === typed);
      const called = setsOf(stored(view)).flatMap(terrainsOf).filter((terrain) => terrain.name === typed);
      const elsewhere = [
        ...named.filter((set) => !field.ownSet(set)).map((set) => `the set of ${String(terrainsOf(set)[0]?.name)}`),
        ...called.filter((terrain) => !field.ownTerrain(terrain)).map((terrain) => `the terrain colored ${String(terrain.color)}`),
      ];
      if (elsewhere.length > 0) {
        failures.push(`${steps}: the name landed on ${elsewhere.join(", ")}`);
      } else if (named.length + called.length === 0 && !inSight(view, typed)) {
        failures.push(`${steps}: the typed name is nowhere (not stored, in no field, in no notice)`);
      }
      cleanup();
    }
    expect(failures, failures.join("\n")).toEqual([]);
  }, patience(60_000));
});
