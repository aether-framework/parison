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
 * Tests of the map view against the SDK's fake host: opening from the head alone, the keyboard cursor and its words,
 * the panels, the variant switch, the pause control and saved views.
 *
 * @packageDocumentation
 */

import { useDocumentParts } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { type ReactElement, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "./context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "./fixture.test-support.ts";
import { MapView } from "./MapView.tsx";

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
 * The map view with a change of the map's head and a page around it that the person can leave and return to.
 *
 * @returns the page
 */
function LeavableMap(): ReactElement {
  const [open, setOpen] = useState(true);
  return (
    <div>
      {open ? (
        <>
          <HeadChange />
          <TestedMap />
        </>
      ) : null}
      <button type="button" onClick={() => setOpen(!open)}>
        Leave or return
      </button>
    </div>
  );
}

/**
 * Changes the map's background color.
 *
 * @returns the button
 */
function HeadChange(): ReactElement {
  const { editHead } = useDocumentParts<object, never>();
  return (
    <button type="button" onClick={() => editHead((head) => ({ ...head, backgroundColor: "#102030" }))}>
      Change the map
    </button>
  );
}

/**
 * Renders the map view over the fixture.
 *
 * @param options - the language and the host
 * @returns the rendered view
 */
async function renderMap(options: { readonly language?: "en" | "de" | "ja"; readonly host?: FakeHost; readonly strictMode?: boolean; readonly reopen?: string } = {}): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = options.host ?? createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(TestedMap, {
    documentType: MAP,
    content: MAP_CONTENT,
    parted: true,
    module: definition,
    host,
    ...(options.language === undefined ? {} : { language: options.language }),
    ...(options.strictMode === undefined ? {} : { strictMode: options.strictMode }),
    ...(options.reopen === undefined ? {} : { reopen: options.reopen }),
  });
  await view.host.clock.advance(0);
  await within(view.container).findByRole("application");
  return view;
}

/**
 * Moves the keyboard cursor to a cell from the middle of the view, through the keys a person presses.
 *
 * @param map - the map's region
 * @param x - the column
 * @param y - the row
 */
function walkTo(map: HTMLElement, x: number, y: number): void {
  fireEvent.keyDown(map, { key: "ArrowRight" });
  fireEvent.keyDown(map, { key: "Home" });
  for (let row = 20; row > y; row--) {
    fireEvent.keyDown(map, { key: "ArrowUp" });
  }
  for (let column = 0; column < x; column++) {
    fireEvent.keyDown(map, { key: "ArrowRight" });
  }
}

/**
 * Returns the text of the polite live region next to the map.
 *
 * @param view - the rendered view
 * @returns the text
 */
function spoken(view: Awaited<ReturnType<typeof renderView>>): string {
  return view.container.ownerDocument.querySelector("[aria-live='polite'][aria-atomic='true']")?.textContent ?? "";
}

/** The tab coordination's timing, as the SDK's documents use it: a heartbeat every two seconds, a lease of six. */
const TABS = { heartbeatMs: 2_000, leaseMs: 6_000 } as const;

describe("the map view", () => {
  afterEach(cleanup);

  test("opens with the head alone, never reading the map whole, and loads the chunks in view", async () => {
    const view = await renderMap();
    // The document is opened and re-read as its head alone; the parts come through the parts reads.
    expect(view.content()).toEqual({ head: MAP_CONTENT.head, parts: {} });
    const layers = await view.findByRole("tabpanel", { name: "Layers" });
    for (const name of ["Terrain", "Ground", "Snow", "Walkable", "Places"]) {
      // Ground is the active layer from the start, so the panel names it twice: in its row and as the active one.
      expect(within(layers).getAllByText(name).length).toBeGreaterThan(0);
    }
    expect(within(layers).getByText("In winter")).toBeTruthy();
    expect(within(layers).getByText(/Locked in the map/)).toBeTruthy();
    expect(view.getByText("Showing, hiding and opacity change only your view, and the map keeps it for you.")).toBeTruthy();
  });

  test("the keyboard cursor says what a cell holds, from the top layer down, with the objects there", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "i" });
    await waitFor(() => expect(spoken(view)).toBe("Cell 2, 2. Walkable: Blocked. Ground: Grass (Meadow, tile 2). Objects: Bakery door (Door)."));
    expect(view.container.ownerDocument.querySelector("[data-cell]")?.textContent).toBe("2, 2");
  });

  test("keeps its renderer when React mounts the view twice, as strict mode does", async () => {
    const view = await renderMap({ strictMode: true });
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "i" });
    await waitFor(() => expect(spoken(view)).toContain("Objects: Bakery door (Door)."));
  });

  test("Enter selects the object under the cursor, and the inspector shows its fields and properties", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "Enter" });
    await waitFor(() => expect(spoken(view)).toBe("Selected Bakery door (Door)."));
    const inspector = await view.findByRole("tabpanel", { name: "Inspector" });
    expect(within(inspector).getByRole("heading", { name: "Bakery door (Door)" })).toBeTruthy();
    // People who may edit get the form: the property target is a field holding its text.
    expect((within(inspector).getByRole("textbox", { name: "target" }) as HTMLInputElement).value).toBe("Bakery");
    fireEvent.keyDown(map, { key: "Escape" });
    await waitFor(() => expect(within(view.getByRole("tabpanel", { name: "Inspector" })).getByText(/Select a cell or an object/)).toBeTruthy());
  });

  test("the season switch shows the winter layer, and hiding a layer takes it out of the words", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    await view.user.click(view.getByRole("combobox", { name: "Season" }));
    await view.user.click(await view.findByRole("option", { name: "winter" }));
    walkTo(map, 2, 2);
    fireEvent.keyDown(map, { key: "i" });
    await waitFor(() => expect(spoken(view)).toContain("Snow: Meadow tile 3."));
    expect(view.getByRole("treeitem", { name: /^Snow/ })).toBeTruthy();

    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    await view.user.click(view.getByRole("button", { name: "Ground visible" }));
    fireEvent.keyDown(map, { key: "i" });
    await waitFor(() => expect(spoken(view)).not.toContain("Ground:"));
    expect(view.getByRole("button", { name: "Back to the map's settings" })).toBeTruthy();
  });

  test("the places panel lists what is named and counts the unnamed shapes", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Places" }));
    const panel = view.getByRole("tabpanel", { name: "Places" });
    expect(await within(panel).findByRole("button", { name: /Bakery door/ })).toBeTruthy();
    expect(within(panel).getByText("and 1 unnamed shape")).toBeTruthy();
    // Places are grouped by class, each group named and counted, with the class's icon.
    const doors = within(panel).getByRole("region", { name: "Door" });
    expect(within(doors).getByRole("button", { name: /Bakery door/ })).toBeTruthy();
    expect(within(doors).getByRole("heading", { name: /Door/ }).textContent).toContain("1");
    expect(doors.querySelector("svg")).not.toBeNull();
    const entry = within(panel).getByRole("button", { name: /Bakery door/ });
    await view.user.click(entry);
    // The list and the focus stay; the map shows the place and says so.
    expect(view.getByRole("tabpanel", { name: "Places" })).toBe(panel);
    expect(entry.getAttribute("aria-current")).toBe("true");
    expect(entry.ownerDocument.activeElement).toBe(entry);
    expect(await within(panel).findByText("Showing Bakery door on the map")).toBeTruthy();
  });

  test("tile animations play with a pause control, and start paused under reduced motion", async () => {
    const view = await renderMap();
    const pause = view.getByRole("button", { name: "Pause animations" });
    await view.user.click(pause);
    expect(view.getByRole("button", { name: "Play animations" }).textContent).toContain("Play animations");
    cleanup();

    const reduced = createFakeHost({ theme: { reducedMotion: true }, assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const still = await renderMap({ host: reduced });
    expect(still.getByRole("button", { name: "Play animations" })).toBeTruthy();
  });

  test("a saved view keeps where the person looked, for that person only", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("button", { name: "Saved views of this map" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Save this view…" }));
    await view.user.type(await view.findByLabelText("Name"), "Square");
    await view.user.click(view.getByRole("button", { name: "Save view" }));
    await view.host.clock.advance(1000);
    const stored = view.host.preferences("project", "core.map").views as Record<string, { name: string; zoom: number }[]>;
    const saved = Object.values(stored)[0];
    expect(saved?.[0]?.name).toBe("Square");
    expect(saved?.[0]?.zoom).toBeGreaterThan(0);
  });

  test("a second tab of the person only shows the map, says why the tools are missing, and edits after Edit here", async () => {
    const first = await renderMap();
    await first.host.clock.advance(TABS.heartbeatMs);
    const reading = await renderMap({ host: createFakeHost({ peer: first.host }), reopen: first.documentId });
    await reading.host.clock.advance(TABS.heartbeatMs);
    const tab = within(reading.container);
    const rail = tab.getByRole("toolbar", { name: "Tools" });
    expect(within(rail).queryByRole("button", { name: /^Stamp/ }), "no painting tool in the reading tab").toBeNull();
    expect(tab.getByText(/Another tab of this browser is editing this map/)).toBeTruthy();
    const editHere = within(rail).getByRole("button", { name: /^Edit here/ });
    // Reached with the keyboard like every tool of the rail.
    editHere.focus();
    await reading.user.keyboard("{Enter}");
    await reading.host.clock.advance(TABS.leaseMs);
    await reading.host.clock.advance(0);
    expect(within(rail).queryByRole("button", { name: /^Edit here/ }), "the tab writes now").toBeNull();
    expect(within(rail).getByRole("button", { name: /^Stamp/ })).toBeTruthy();
    const firstRail = within(first.container).getByRole("toolbar", { name: "Tools" });
    expect(within(firstRail).getByRole("button", { name: /^Edit here/ }), "the first tab reads and offers to edit there").toBeTruthy();
  });

  test("a person back in a map they just left reads that it opens, not that another tab edits it", async () => {
    const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderView(LeavableMap, { documentType: MAP, content: MAP_CONTENT, parted: true, module: definition, host });
    await host.clock.advance(0);
    await view.findByRole("application");
    const release = host.server.hold("parts");
    await view.user.click(view.getByRole("button", { name: "Change the map" }));
    await view.user.click(view.getByRole("button", { name: "Leave or return" }));
    await host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Leave or return" }));
    await host.clock.advance(0);
    const map = await view.findByRole("application");
    expect(view.getByText("Opening the map…")).toBeTruthy();
    expect(view.queryByText(/other tab|another tab/i)).toBeNull();
    const rail = view.getByRole("toolbar", { name: "Tools" });
    expect(within(rail).queryByRole("button", { name: /^Stamp/ }), "no painting tool before the latest state is read").toBeNull();
    expect(within(rail).queryByRole("button", { name: /^Edit here|other tab/ }), "nothing to take over").toBeNull();
    map.focus();
    await view.user.keyboard("b");
    expect(view.queryByText(/another tab/i), "nor does a tool's key name one").toBeNull();
    release();
    await host.clock.advance(0);
    expect(within(rail).getByRole("button", { name: /^Stamp/ })).toBeTruthy();
  });

  test("a viewer gets the simple view: places first, layers of objects and data folded away", async () => {
    const host = createFakeHost({ role: "VIEWER", assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
    const view = await renderMap({ host });
    const tabs = view.getAllByRole("tab").map((tab) => tab.textContent);
    expect(tabs[0]).toBe("Places");
    expect(view.getByRole("tab", { name: "Places" }).getAttribute("aria-selected")).toBe("true");
    expect(view.getByRole("button", { name: "Simple view" }).getAttribute("aria-pressed")).toBe("true");
    await view.user.click(view.getByRole("tab", { name: "Layers" }));
    expect(view.queryByRole("treeitem", { name: /^Places/ })).toBeNull();
    await view.user.click(view.getByRole("button", { name: "2 more layers of objects or data" }));
    expect(view.getByRole("treeitem", { name: /^Places/ })).toBeTruthy();
  });

  test("the layer tree is one stop of the Tab key, walked with the arrows, with Space, Enter and solo", async () => {
    const view = await renderMap();
    const items = view.getAllByRole("treeitem");
    expect(items.filter((item) => item.tabIndex === 0)).toHaveLength(1);
    const first = items[0] as HTMLElement;
    first.focus();
    fireEvent.keyDown(first, { key: "ArrowDown" });
    const second = view.getAllByRole("treeitem")[1] as HTMLElement;
    expect(second.ownerDocument.activeElement).toBe(second);
    fireEvent.keyDown(second, { key: "Enter" });
    expect(second.getAttribute("aria-selected")).toBe("true");
    fireEvent.keyDown(second, { key: "s" });
    expect(view.getByRole("button", { name: "Show all layers again" })).toBeTruthy();
    expect(view.getByRole("button", { name: "Ground visible" }).getAttribute("aria-pressed")).toBe("false");
    fireEvent.keyDown(second, { key: "s" });
    expect(view.getByRole("button", { name: "Ground visible" }).getAttribute("aria-pressed")).toBe("true");
    const group = view.getByRole("treeitem", { name: /^Terrain/ });
    group.focus();
    fireEvent.keyDown(group, { key: "ArrowLeft" });
    expect(group.getAttribute("aria-expanded")).toBe("false");
    expect(view.queryByRole("treeitem", { name: /^Ground/ })).toBeNull();
  });

  test("searching places asks the server, so a place the view never loaded is found", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("tab", { name: "Places" }));
    const panel = view.getByRole("tabpanel", { name: "Places" });
    expect(within(panel).queryByRole("button", { name: /Far tower/ })).toBeNull();
    await view.user.type(within(panel).getByRole("textbox"), "tower");
    await view.host.clock.advance(1000);
    expect(await within(panel).findByRole("button", { name: /Far tower/ }, { timeout: patience(3000) })).toBeTruthy();
  });

  test("speaks German", async () => {
    const view = await renderMap({ language: "de" });
    expect(await view.findByRole("tab", { name: "Ebenen" })).toBeTruthy();
    expect(view.getByRole("application").getAttribute("aria-roledescription")).toBe("Karte");
    expect(view.getByText("Ein- und Ausblenden und die Deckkraft ändern nur deine Ansicht, und die Karte merkt sie sich für dich.")).toBeTruthy();
  });
});
