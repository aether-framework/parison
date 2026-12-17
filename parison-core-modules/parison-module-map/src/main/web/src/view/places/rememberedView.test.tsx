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
 * Tests of the view a person keeps of a map: it survives a reload, follows another device while untouched and adds to
 * it when changed, quick switches hide markers and show what the person hid, solo comes back after a reload, and what
 * the map lost since is ignored.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../../documents.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../fixture.test-support.ts";
import { MapView } from "../MapView.tsx";

/**
 * The map view with fake canvases.
 *
 * @returns the view
 */
function TestedMap(): ReactElement {
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <MapView />
    </StageEnvironmentContext>
  );
}

/**
 * The fixture with more object layers: trees drawn as tile objects, lanterns the map itself hides, and spots in a group.
 */
const RICH_CONTENT = {
  head: {
    ...MAP_CONTENT.head,
    layers: [
      ...MAP_CONTENT.head.layers,
      { id: "trees", kind: "OBJECTS", name: "Trees" },
      { id: "lanterns", kind: "OBJECTS", name: "Lanterns", visible: false },
      { id: "markers", kind: "GROUP", name: "Markers", layers: [{ id: "spots", kind: "OBJECTS", name: "Spots" }] },
    ],
  },
  parts: {
    ...MAP_CONTENT.parts,
    "objects/trees/0,0": {
      "019a0000-0000-7000-8000-0000000000e1": { x: 48, y: 64, tmxId: 4, order: "00003", gid: 3, width: 16, height: 16 },
    },
    "objects/lanterns/0,0": {
      "019a0000-0000-7000-8000-0000000000e2": { x: 64, y: 64, tmxId: 5, order: "00004", name: "Lantern" },
    },
    "objects/spots/0,0": {
      "019a0000-0000-7000-8000-0000000000e3": { x: 80, y: 80, tmxId: 6, order: "00005", name: "Spot", point: true },
    },
  },
};

/**
 * Renders the map view over the fixture, or opens a map of the host again as a reload does.
 *
 * @param host - the host
 * @param reopen - the map to open again, or `undefined` for a new one
 * @param content - the map, the fixture's by default
 * @returns the rendered view
 */
async function renderMap(host: FakeHost, reopen?: string, content: unknown = MAP_CONTENT): Promise<Awaited<ReturnType<typeof renderView>>> {
  const view = await renderView(TestedMap, { documentType: MAP, content, parted: true, module: definition, host, ...(reopen === undefined ? {} : { reopen }) });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  await view.user.click(view.getByRole("tab", { name: "Layers" }));
  return view;
}

/**
 * Returns a new host with the fixture's tileset image.
 *
 * @returns the host
 */
function newHost(): FakeHost {
  return createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
}

/**
 * Returns whether a layer's eye says it shows.
 *
 * @param view - the rendered view
 * @param name - the layer's name
 * @returns `true` when it shows
 */
function shows(view: Awaited<ReturnType<typeof renderView>>, name: string): boolean {
  return view.getByRole("button", { name: `${name} visible` }).getAttribute("aria-pressed") === "true";
}

describe("the view a person keeps of a map", () => {
  afterEach(cleanup);

  test("hidden layers, the season and the comment pins stay as they were left after a reload", async () => {
    const host = newHost();
    const first = await renderMap(host);
    await first.user.click(first.getByRole("button", { name: "Places visible" }));
    await first.user.click(first.getByRole("button", { name: "Walkable visible" }));
    await first.user.click(first.getByRole("combobox", { name: "Season" }));
    await first.user.click(await first.findByRole("option", { name: "winter" }));
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", first.documentId).view).toEqual({
      visible: { places: false, walk: false },
      opacity: {},
      variants: { season: "winter" },
      comments: true,
      suggestions: true,
      solo: null,
      markers: null,
    });
    first.unmount();

    const again = await renderMap(host, first.documentId);
    await waitFor(() => expect(shows(again, "Places")).toBe(false));
    expect(shows(again, "Walkable")).toBe(false);
    expect(shows(again, "Ground")).toBe(true);
    expect(again.getByRole("combobox", { name: "Season" }).textContent).toContain("winter");
  });

  test("hide markers leaves tile objects and hidden layers alone; show markers and show all bring back only what the person hid", async () => {
    const host = newHost();
    const view = await renderMap(host, undefined, RICH_CONTENT);
    await waitFor(() => expect(view.getByRole("button", { name: "Hide markers" })).toBeTruthy());
    await view.user.click(view.getByRole("button", { name: "Hide markers" }));
    expect(shows(view, "Places")).toBe(false);
    expect(shows(view, "Spots")).toBe(false);
    expect(shows(view, "Trees")).toBe(true);
    expect(shows(view, "Lanterns")).toBe(false);
    await view.user.click(view.getByRole("button", { name: "Show markers" }));
    expect(shows(view, "Places")).toBe(true);
    expect(shows(view, "Spots")).toBe(true);
    expect(shows(view, "Lanterns")).toBe(false);

    await view.user.click(view.getByRole("button", { name: "Ground visible" }));
    await view.user.click(view.getByRole("button", { name: "Markers visible" }));
    expect(shows(view, "Markers")).toBe(false);
    await view.user.click(view.getByRole("button", { name: "Show all" }));
    for (const name of ["Terrain", "Ground", "Walkable", "Places", "Trees", "Markers", "Spots"]) {
      expect(shows(view, name)).toBe(true);
    }
    expect(shows(view, "Lanterns")).toBe(false);
    expect((view.getByRole("button", { name: "Show all" }) as HTMLButtonElement).disabled).toBe(true);
  });

  test("hide markers never hides a layer before its objects say what it holds, so trees not yet loaded stay", async () => {
    // The trees lie far from the view, in a bucket the view never loads: nothing says yet what the layer holds.
    const { "objects/trees/0,0": near, ...parts } = RICH_CONTENT.parts;
    const content = { ...RICH_CONTENT, parts: { ...parts, "objects/trees/30,30": near } };
    const view = await renderMap(newHost(), undefined, content);
    await waitFor(() => expect((view.getByRole("button", { name: "Hide markers" }) as HTMLButtonElement).disabled).toBe(false));
    await view.user.click(view.getByRole("button", { name: "Hide markers" }));
    expect(shows(view, "Places")).toBe(false);
    expect(shows(view, "Spots")).toBe(false);
    expect(shows(view, "Trees")).toBe(true);
  });

  test("show markers brings back only what hide markers hid, never a marker the person hid before", async () => {
    const view = await renderMap(newHost(), undefined, RICH_CONTENT);
    await view.user.click(view.getByRole("button", { name: "Spots visible" }));
    await waitFor(() => expect((view.getByRole("button", { name: "Hide markers" }) as HTMLButtonElement).disabled).toBe(false));
    await view.user.click(view.getByRole("button", { name: "Hide markers" }));
    expect(shows(view, "Places")).toBe(false);
    await view.user.click(view.getByRole("button", { name: "Show markers" }));
    expect(shows(view, "Places")).toBe(true);
    expect(shows(view, "Spots")).toBe(false);
  });

  test("after a change, the view still follows what is kept, as after a change the server refused", async () => {
    const host = newHost();
    const view = await renderMap(host);
    await view.user.click(view.getByRole("button", { name: "Places visible" }));
    await host.clock.advance(1000);
    act(() => host.setPreferences("document", "core.map", { view: { visible: { walk: false }, opacity: {}, variants: {}, comments: true } }, view.documentId));
    await waitFor(() => expect(shows(view, "Walkable")).toBe(false));
    expect(shows(view, "Places")).toBe(true);
  });

  test("markers inside a hidden group count as hidden, and markers the switch hid stay hidden after a reload", async () => {
    const host = newHost();
    const first = await renderMap(host, undefined, RICH_CONTENT);
    await first.user.click(first.getByRole("button", { name: "Markers visible" }));
    await waitFor(() => expect((first.getByRole("button", { name: "Hide markers" }) as HTMLButtonElement).disabled).toBe(false));
    await first.user.click(first.getByRole("button", { name: "Hide markers" }));
    expect(shows(first, "Places")).toBe(false);
    expect(first.getByRole("button", { name: "Show markers" }).getAttribute("aria-pressed")).toBe("true");
    await host.clock.advance(1000);
    first.unmount();

    const again = await renderMap(host, first.documentId, RICH_CONTENT);
    await waitFor(() => expect(shows(again, "Places")).toBe(false));
    expect(shows(again, "Markers")).toBe(false);
    expect(again.getByRole("button", { name: "Show markers" }).getAttribute("aria-pressed")).toBe("true");
    await again.user.click(again.getByRole("button", { name: "Show markers" }));
    expect(shows(again, "Places")).toBe(true);
    expect(shows(again, "Markers")).toBe(false);
  });

  test("solo survives a reload, and Alt and a click again bring back the view from before it", async () => {
    const host = newHost();
    const first = await renderMap(host);
    await first.user.click(first.getByRole("button", { name: "Walkable visible" }));
    fireEvent.click(first.getByRole("button", { name: "Ground visible" }), { altKey: true });
    for (const name of ["Snow", "Walkable", "Places"]) {
      expect(shows(first, name)).toBe(false);
    }
    await host.clock.advance(1000);
    first.unmount();

    const again = await renderMap(host, first.documentId);
    await waitFor(() => expect(shows(again, "Places")).toBe(false));
    fireEvent.click(again.getByRole("button", { name: "Ground visible" }), { altKey: true });
    expect(shows(again, "Places")).toBe(true);
    expect(shows(again, "Walkable")).toBe(false);
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", first.documentId).view).toEqual({
      visible: { walk: false },
      opacity: {},
      variants: {},
      comments: true,
      suggestions: true,
      solo: null,
      markers: null,
    });
  });

  test("while untouched, the view follows the kept view as it arrives or changes on another device", async () => {
    const host = newHost();
    const view = await renderMap(host);
    act(() => host.setPreferences("document", "core.map", { view: { visible: { places: false }, opacity: {}, variants: {}, comments: true } }, view.documentId));
    await waitFor(() => expect(shows(view, "Places")).toBe(false));
    act(() => host.setPreferences("document", "core.map", { view: { visible: { walk: false }, opacity: {}, variants: {}, comments: true } }, view.documentId));
    await waitFor(() => expect(shows(view, "Walkable")).toBe(false));
    expect(shows(view, "Places")).toBe(true);
    expect(host.preferenceWrites).toEqual([]);
  });

  test("a change adds to what another device kept since, instead of replacing it", async () => {
    const host = newHost();
    const view = await renderMap(host);
    await view.user.click(view.getByRole("button", { name: "Places visible" }));
    await host.clock.advance(1000);
    act(() => host.setPreferences("document", "core.map", { view: { visible: { places: false, walk: false }, opacity: {}, variants: {}, comments: true } }, view.documentId));
    await view.user.click(view.getByRole("button", { name: "Ground visible" }));
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", view.documentId).view).toEqual({
      visible: { places: false, walk: false, ground: false },
      opacity: {},
      variants: {},
      comments: true,
      suggestions: true,
      solo: null,
      markers: null,
    });
  });

  test("a remembered layer or season the map lost is ignored, and a layer it never named keeps the map's setting", async () => {
    const host = newHost();
    host.setPreferences(
      "document",
      "core.map",
      { view: { visible: { gone: false, places: false }, opacity: { "also-gone": 0.5 }, variants: { season: "autumn", weather: "rain" }, comments: true } },
      "document-1",
    );
    const view = await renderMap(host);
    expect(view.documentId).toBe("document-1");
    await waitFor(() => expect(shows(view, "Places")).toBe(false));
    expect(shows(view, "Walkable")).toBe(true);
    expect(view.getByRole("combobox", { name: "Season" }).textContent).toContain("summer");

    await view.user.click(view.getByRole("button", { name: "Walkable visible" }));
    await host.clock.advance(1000);
    expect(host.preferences("document", "core.map", view.documentId).view).toEqual({
      visible: { places: false, walk: false },
      opacity: {},
      variants: {},
      comments: true,
      suggestions: true,
      solo: null,
      markers: null,
    });
  });
});
